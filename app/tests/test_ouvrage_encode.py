"""Volume minimal d'un ouvrage tel qu'il est encodé (audit n° 6).

Le scénario de calcul suppose l'ajutage au fond. Un ouvrage encodé avec un
volume sous l'axe de l'ajutage (ou un K propre plus faible, ou des exutoires
plus petits) retient davantage : son statut, « Retenir », la cascade et
« Reprendre le dimensionnement » doivent en tenir compte. Avant correction,
un ouvrage de 67 m³ était déclaré « LIMITE » (minimum 66,3 m³) alors que la
simulation du système le voyait déborder, et la réserve réelle laissée par la
cascade n'était que de 7 % au lieu des 10 % annoncés.
"""

import os
import sys
import unittest

ICI = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(os.path.dirname(ICI), "src"))
sys.path.insert(0, ICI)

from bassin.core import exemple, reseau, simulation  # noqa: E402


def _demo():
    s = exemple.systeme_demonstration()
    s.synchroniser()
    return s


def _ouvrage(s, mot):
    return next(o for o in s.ouvrages if mot in o.nom)


def _requis_independant(o):
    """Volume requis de l'ouvrage encodé : balayage complet des durées."""
    etude, bassin = o.etude, o.etude.bassin
    from bassin.core import rainfall

    src = rainfall.SourcePluie(etude.commune_ins, etude.periode_retour, etude.source_pluie)
    return max(simulation.volume_requis_m3(etude, bassin, src.hauteur(d), float(d))
               for d in range(5, 2881, 5))


class TestVolumeMinimalDeLOuvrageEncode(unittest.TestCase):

    def test_le_volume_sous_l_ajutage_releve_le_minimum(self):
        s = _demo()
        for f in reseau.dimensionner(s):
            with self.subTest(ouvrage=f.nom):
                self.assertGreater(f.ouvrage.etude.bassin.volume_sous_ajutage_m3, 0)
                self.assertGreater(f.volume_minimal_m3, f.resultat.volume_m3 + 1.0)
                self.assertAlmostEqual(f.volume_minimal_m3, _requis_independant(f.ouvrage),
                                       delta=0.05)
                self.assertIn("sous l'axe de l'ajutage", f.note_ouvrage_encode)
                self.assertIn("scénario de calcul", f.note_ouvrage_encode)

    def test_sans_volume_mort_rien_ne_change(self):
        s = _demo()
        for o in s.ouvrages:
            o.etude.bassin.volume_sous_ajutage_m3 = 0.0
        s.synchroniser()
        for f in reseau.dimensionner(s):
            with self.subTest(ouvrage=f.nom):
                self.assertAlmostEqual(f.volume_minimal_m3, f.resultat.volume_m3, places=6)
                self.assertEqual(f.note_ouvrage_encode, "")

    def test_statut_et_simulation_du_systeme_concordent(self):
        s = _demo()
        _ouvrage(s, "lotissement").etude.bassin.volume_total_m3 = 67.0
        s.synchroniser()
        fiche = next(f for f in reseau.dimensionner(s) if "lotissement" in f.nom)
        sim = reseau.simuler_evenement_critique(s)
        res = next(r for o, r in sim.resultats if "lotissement" in o.nom)
        self.assertEqual(res.statut, "DEBORDEMENT")
        self.assertEqual(fiche.statut, "DEBORDEMENT")

    def test_cascade_laisse_dix_pour_cent_de_reserve_reelle(self):
        s = _demo()
        reseau.dimensionner_en_cascade(s)
        for f in reseau.dimensionner(s):
            with self.subTest(ouvrage=f.nom):
                self.assertAlmostEqual(f.volume_encode_m3 / f.volume_minimal_m3,
                                       simulation.MARGE_PROPOSEE, delta=0.002)
        sim = reseau.simuler_evenement_critique(s)
        for o, r in sim.resultats:
            with self.subTest(simulation=o.nom):
                self.assertEqual(r.statut, "OK")
                self.assertLess(r.volume_max_m3 / r.volume_capacite_m3, 0.915)

    def test_reprendre_le_dimensionnement(self):
        from bassin.ui.state import EtatApplication

        etat = EtatApplication()
        etat.systeme = _demo()
        lot = _ouvrage(etat.systeme, "lotissement")
        etat.systeme.ouvrage_courant = lot.id
        etat.invalider()
        etat.reprendre_dimensionnement()
        fiche = next(f for f in reseau.dimensionner(etat.systeme) if "lotissement" in f.nom)
        self.assertAlmostEqual(lot.etude.bassin.volume_total_m3 / fiche.volume_minimal_m3,
                               simulation.MARGE_PROPOSEE, delta=0.002)

    def test_ouvrage_sans_exutoire_garde_le_minimum_du_scenario(self):
        s = _demo()
        lot = _ouvrage(s, "lotissement")
        lot.etude.bassin.surface_dispersion_m2 = 0.0
        lot.etude.bassin.debit_ajutage_ls = 0.0
        s.synchroniser()
        fiche = next(f for f in reseau.dimensionner(s) if "lotissement" in f.nom)
        self.assertIsNone(fiche.volume_requis_ouvrage_m3)
        self.assertAlmostEqual(fiche.volume_minimal_m3, fiche.resultat.volume_m3)


if __name__ == "__main__":
    unittest.main()
