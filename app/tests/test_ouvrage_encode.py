"""Dimensionnement (ouvrage minimal) et vérification (ouvrage projeté).

Deux questions distinctes, que l'application sépare :

* le dimensionnement donne l'**ouvrage minimal** du scénario : son volume
  minimal ne dépend que des hypothèses du scénario (et des ouvrages amont tels
  qu'ils sont encodés) ;
* la vérification simule l'**ouvrage projeté** tel qu'il est encodé : volume
  requis, remplissage, vidange, statut.

Les passerelles (« Retenir », cascade, « Reprendre le dimensionnement ») donnent
à l'ouvrage projeté le volume qui lui laisse vraiment 10 % de réserve. Un
ouvrage **existant** se vérifie mais ne se redimensionne pas.

Audit n° 6 : un ouvrage de 67 m³ (66,3 m³ minimum, 10 m³ sous l'axe de
l'ajutage) était déclaré « Limite » alors que la simulation le voyait déborder,
et la cascade ne laissait que 7 % de réserve réelle.
"""

import json
import os
import sys
import unittest

ICI = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(os.path.dirname(ICI), "src"))
sys.path.insert(0, ICI)

from bassin.core import exemple, hydro, rainfall, reseau, simulation  # noqa: E402
from bassin.core.model import SCENARIO_SEUIL  # noqa: E402


def _demo():
    s = exemple.systeme_demonstration()
    s.synchroniser()
    return s


def _ouvrage(s, mot):
    return next(o for o in s.ouvrages if mot in o.nom)


def _fiche(s, mot):
    return next(f for f in reseau.dimensionner(s) if mot in f.nom)


def _requis_independant(o):
    """Volume requis par l'ouvrage projeté : balayage complet des durées."""
    etude, bassin = o.etude, o.etude.bassin
    src = rainfall.SourcePluie(etude.commune_ins, etude.periode_retour, etude.source_pluie)
    return max(simulation.volume_requis_m3(etude, bassin, src.hauteur(d), float(d))
               for d in range(5, 2881, 5))


class TestDeuxQuestions(unittest.TestCase):

    def test_le_volume_minimal_est_celui_du_scenario(self):
        s = _demo()
        for f in reseau.dimensionner(s):
            with self.subTest(ouvrage=f.nom):
                res = hydro.dimensionner(f.ouvrage.etude, f.ouvrage.scenario)
                self.assertAlmostEqual(f.volume_minimal_m3, res.volume_m3, places=6)

    def test_l_ouvrage_projete_a_son_propre_volume_requis(self):
        s = _demo()
        for f in reseau.dimensionner(s):
            with self.subTest(ouvrage=f.nom):
                self.assertGreater(f.ouvrage.etude.bassin.volume_sous_ajutage_m3, 0)
                self.assertTrue(f.projete_differe)
                self.assertAlmostEqual(f.volume_requis_projete_m3,
                                       _requis_independant(f.ouvrage), delta=0.05)
                self.assertGreater(f.volume_requis_projete_m3, f.volume_minimal_m3 + 1.0)
                self.assertIn("ouvrage minimal", f.note_ouvrage_projete)
                self.assertIn("sous l'axe de l'ajutage", f.note_ouvrage_projete)
                # Le scénario qui tient compte d'un ajutage surélevé est suggéré.
                self.assertIn("au-delà d'un seuil", f.note_ouvrage_projete)

    def test_la_simulation_de_la_fiche_est_celle_du_bassin_reel(self):
        s = _demo()
        for f in reseau.dimensionner(s):
            with self.subTest(ouvrage=f.nom):
                ref = simulation.simuler_evenement_critique(f.ouvrage.etude,
                                                            f.ouvrage.etude.bassin)
                self.assertAlmostEqual(f.simulation.volume_max_m3, ref.volume_max_m3, places=6)
                self.assertAlmostEqual(f.simulation.temps_vidange_h, ref.temps_vidange_h,
                                       places=6)
                self.assertEqual(f.statut, ref.statut)

    def test_ouvrage_conforme_au_scenario(self):
        s = _demo()
        for o in s.ouvrages:
            o.etude.bassin.volume_sous_ajutage_m3 = 0.0
        s.synchroniser()
        for f in reseau.dimensionner(s):
            with self.subTest(ouvrage=f.nom):
                self.assertFalse(f.projete_differe)
                self.assertEqual(f.note_ouvrage_projete, "")
                self.assertAlmostEqual(f.volume_requis_projete_m3, f.volume_minimal_m3,
                                       delta=0.05)

    def test_scenario_seuil_dimensionne_l_ajutage_sureleve(self):
        s = _demo()
        voirie = _ouvrage(s, "voirie")
        voirie.scenario = SCENARIO_SEUIL
        s.synchroniser()
        f = _fiche(s, "voirie")
        self.assertAlmostEqual(f.volume_minimal_m3, f.volume_requis_projete_m3, delta=0.05)


class TestStatutDeLOuvrageProjete(unittest.TestCase):

    def test_statut_et_simulation_du_systeme_concordent(self):
        s = _demo()
        _ouvrage(s, "lotissement").etude.bassin.volume_total_m3 = 67.0
        s.synchroniser()
        fiche = _fiche(s, "lotissement")
        self.assertGreater(67.0, fiche.volume_minimal_m3)     # plus que l'ouvrage minimal…
        self.assertEqual(fiche.statut, "DEBORDEMENT")         # … et pourtant il déborde
        self.assertFalse(fiche.suffisant)
        sim = reseau.simuler_evenement_critique(s)
        res = next(r for o, r in sim.resultats if "lotissement" in o.nom)
        self.assertEqual(res.statut, "DEBORDEMENT")

    def test_ouvrage_non_encode(self):
        s = _demo()
        _ouvrage(s, "lotissement").etude.bassin.volume_total_m3 = 0.0
        s.synchroniser()
        f = _fiche(s, "lotissement")
        self.assertEqual(f.statut, "NON ENCODE")
        self.assertIsNone(f.simulation)
        # Le volume requis se calcule quand même : c'est ce que « Retenir » donnera.
        self.assertIsNotNone(f.volume_requis_ouvrage_m3)

    def test_ouvrage_sans_exutoire(self):
        s = _demo()
        lot = _ouvrage(s, "lotissement")
        lot.etude.bassin.surface_dispersion_m2 = 0.0
        lot.etude.bassin.debit_ajutage_ls = 0.0
        s.synchroniser()
        fiche = _fiche(s, "lotissement")
        self.assertIsNone(fiche.volume_requis_ouvrage_m3)
        self.assertAlmostEqual(fiche.volume_requis_projete_m3, fiche.volume_minimal_m3)


class TestPasserelles(unittest.TestCase):

    def test_cascade_laisse_dix_pour_cent_de_reserve_reelle(self):
        s = _demo()
        reseau.dimensionner_en_cascade(s)
        for f in reseau.dimensionner(s):
            with self.subTest(ouvrage=f.nom):
                self.assertAlmostEqual(f.volume_encode_m3 / f.volume_requis_projete_m3,
                                       simulation.MARGE_PROPOSEE, delta=0.002)
                self.assertEqual(f.statut, "OK")
                self.assertLess(f.simulation.taux_remplissage, 0.915)

    def test_retenir_donne_le_volume_annonce(self):
        s = _demo()
        f = _fiche(s, "voirie")
        self.assertAlmostEqual(f.volume_a_retenir_m3, f.volume_requis_projete_m3)
        self.assertIn("volume requis par l'ouvrage projeté", f.base_retenue_texte)
        self.assertEqual(round(f.volume_a_retenir_m3 * simulation.MARGE_PROPOSEE, 1), 132.7)

    def test_retenir_sans_ecart_part_du_volume_minimal(self):
        s = _demo()
        for o in s.ouvrages:
            o.etude.bassin.volume_sous_ajutage_m3 = 0.0
        s.synchroniser()
        f = _fiche(s, "voirie")
        self.assertIn("volume minimal", f.base_retenue_texte)
        self.assertAlmostEqual(f.volume_a_retenir_m3, f.volume_minimal_m3, delta=0.05)

    def test_reprendre_le_dimensionnement(self):
        from bassin.ui.state import EtatApplication

        etat = EtatApplication()
        etat.systeme = _demo()
        lot = _ouvrage(etat.systeme, "lotissement")
        etat.systeme.ouvrage_courant = lot.id
        etat.invalider()
        etat.reprendre_dimensionnement()
        fiche = _fiche(etat.systeme, "lotissement")
        self.assertAlmostEqual(lot.etude.bassin.volume_total_m3 / fiche.volume_requis_projete_m3,
                               simulation.MARGE_PROPOSEE, delta=0.002)


class TestOuvrageExistant(unittest.TestCase):

    def test_la_cascade_ne_touche_pas_un_ouvrage_existant(self):
        s = _demo()
        lot = _ouvrage(s, "lotissement")
        lot.existant = True
        lot.etude.bassin.volume_total_m3 = 67.0       # existant, trop petit
        avant = (lot.etude.bassin.surface_dispersion_m2, lot.etude.bassin.debit_ajutage_ls)
        retenus = reseau.dimensionner_en_cascade(s)
        r_lot = next(r for r in retenus if r.nom == lot.nom)
        self.assertTrue(r_lot.existant)
        self.assertFalse(r_lot.dimensionne)
        self.assertEqual(lot.etude.bassin.volume_total_m3, 67.0)
        self.assertEqual((lot.etude.bassin.surface_dispersion_m2,
                          lot.etude.bassin.debit_ajutage_ls), avant)
        # L'aval est dimensionné avec l'amont existant tel quel : il reçoit sa
        # surverse, et il lui faut davantage que derrière un amont suffisant.
        f_lot = _fiche(s, "lotissement")
        self.assertEqual(f_lot.statut, "DEBORDEMENT")
        voirie = _fiche(s, "voirie")
        self.assertEqual(voirie.statut, "OK")
        s2 = _demo()
        reseau.dimensionner_en_cascade(s2)
        self.assertGreater(voirie.volume_encode_m3, _fiche(s2, "voirie").volume_encode_m3)

    def test_existant_s_enregistre(self):
        s = _demo()
        _ouvrage(s, "lotissement").existant = True
        relu = reseau.Systeme.from_dict(json.loads(json.dumps(s.to_dict())))
        self.assertTrue(_ouvrage(relu, "lotissement").existant)
        self.assertFalse(_ouvrage(relu, "voirie").existant)

    def test_un_ancien_projet_n_a_pas_d_ouvrage_existant(self):
        s = _demo()
        donnees = s.to_dict()
        for o in donnees["ouvrages"]:
            o.pop("existant", None)
        relu = reseau.Systeme.from_dict(donnees)
        self.assertFalse(any(o.existant for o in relu.ouvrages))


if __name__ == "__main__":
    unittest.main()
