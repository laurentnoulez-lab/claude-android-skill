"""Version 4.0 : réseau de dimensionnement et réseau de simulation séparés.

Les bassins versants et les données communes sont partagés ; chaque module a ses
ouvrages et ses raccordements. Le réseau de dimensionnement porte, pour chaque
ouvrage non figé, son **ouvrage minimal**, recalculé de l'amont vers l'aval.
"""

import json
import os
import sys
import tempfile
import unittest

ICI = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(os.path.dirname(ICI), "src"))
sys.path.insert(0, ICI)

from bassin.core import exemple, rainfall, reseau  # noqa: E402
from bassin.ui.state import EtatApplication  # noqa: E402
import reference_independante as ref  # noqa: E402


def _etat():
    e = EtatApplication()
    e.systeme = exemple.systeme_demonstration()
    e.invalider()
    return e


def _o(systeme, mot):
    return next(o for o in systeme.ouvrages if mot in o.nom)


class TestCascadeDesOuvragesMinimaux(unittest.TestCase):

    def test_les_ouvrages_prennent_leur_forme_minimale(self):
        e = _etat()
        dim = e.reseau_dimensionnement
        for f in reseau.dimensionner(dim):
            with self.subTest(ouvrage=f.nom):
                b = f.ouvrage.etude.bassin
                self.assertAlmostEqual(b.volume_total_m3, f.volume_minimal_m3, delta=0.01)
                self.assertEqual(b.volume_sous_ajutage_m3, 0.0)   # scénario « mixte »
                self.assertEqual(f.simulation.volume_debordement_m3, 0.0)

    def test_l_aval_est_dimensionne_sur_l_amont_minimal(self):
        """Démo : 116,3 m³ avec l'amont encodé (95 m³, 10 m³ sous l'axe) ;
        118,2 m³ avec l'amont minimal, dont l'ajutage au fond restitue plus tôt."""
        e = _etat()
        e.choisir_module(reseau.SIMULATION)
        v3 = _o(e.systeme, "voirie")
        self.assertAlmostEqual(e.fiche(v3.id).volume_minimal_m3, 116.297, places=2)
        e.choisir_module(reseau.DIMENSIONNEMENT)
        v4 = _o(e.systeme, "voirie")
        self.assertAlmostEqual(e.fiche(v4.id).volume_minimal_m3, 118.231, places=2)

    def test_contre_l_integrateur_de_reference(self):
        """Le volume minimal de chaque ouvrage du réseau de dimensionnement est le
        maximum, sur les durées, du volume stocké par un intégrateur indépendant
        (amont représenté par son ouvrage minimal)."""
        e = _etat()
        dim = e.reseau_dimensionnement
        src = rainfall.SourcePluie(dim.commune_ins, dim.periode_retour, dim.source_pluie)
        for f in reseau.dimensionner(dim, avec_minima=False):
            res = f.resultat
            meilleur = 0.0
            for D in (res.duree_critique_min - 20, res.duree_critique_min,
                      res.duree_critique_min + 20):
                temps, series, _ = ref.simuler(dim, D, src.hauteur(D), D + 900)
                meilleur = max(meilleur, series[f.ouvrage.id].vmax)
                if D == res.duree_critique_min:
                    a_dcrit = series[f.ouvrage.id].vmax
            with self.subTest(ouvrage=f.nom):
                self.assertAlmostEqual(a_dcrit, res.volume_m3, delta=0.003 * res.volume_m3 + 0.05)
                self.assertLessEqual(meilleur, res.volume_m3 * 1.003 + 0.05)

    def test_un_ouvrage_existant_fige_deborde_vers_l_aval(self):
        e = _etat()
        e.choisir_module(reseau.DIMENSIONNEMENT)
        amont = _o(e.systeme, "lotissement")
        amont.existant = True
        amont.etude.bassin.volume_total_m3 = 30.0
        e.invalider()
        fa = e.fiche(amont.id)
        self.assertAlmostEqual(e.systeme.ouvrage(amont.id).etude.bassin.volume_total_m3, 30.0)
        self.assertGreater(fa.simulation.volume_debordement_m3, 0.0)
        aval = e.fiche(_o(e.systeme, "voirie").id)
        self.assertGreater(aval.volume_minimal_m3, 118.231 + 10.0)

    def test_scenario_seuil_garde_son_volume_sous_l_axe(self):
        e = _etat()
        e.choisir_module(reseau.DIMENSIONNEMENT)
        o = _o(e.systeme, "voirie")
        o.scenario = reseau.SCENARIO_SEUIL
        o.v_sous_seuil_m3 = 20.0
        e.invalider()
        e.fiches
        self.assertEqual(e.systeme.ouvrage(o.id).etude.bassin.volume_sous_ajutage_m3, 20.0)
        o.scenario = reseau.SCENARIO_MIXTE
        e.invalider()
        e.fiches
        self.assertEqual(e.systeme.ouvrage(o.id).etude.bassin.volume_sous_ajutage_m3, 0.0)
        self.assertEqual(o.v_sous_seuil_m3, 20.0)      # la donnée reste


class TestCopiesEntreReseaux(unittest.TestCase):

    def test_simulation_depuis_le_dimensionnement(self):
        e = _etat()
        minimaux = {f.ouvrage.id: f.volume_minimal_m3
                    for f in reseau.dimensionner(e.reseau_dimensionnement)}
        sim = e.reprendre_reseau(reseau.DIMENSIONNEMENT)
        self.assertIs(sim, e.reseau_simulation)
        for o in sim.ouvrages:
            with self.subTest(ouvrage=o.nom):
                v = o.etude.bassin.volume_total_m3
                self.assertGreaterEqual(v, minimaux[o.id] * 1.1 - 1e-9)
                self.assertLess(v, minimaux[o.id] * 1.1 + 0.1 + 1e-9)
                self.assertFalse(o.existant)
        e.choisir_module(reseau.SIMULATION)
        self.assertTrue(all(f.suffisant for f in e.fiches))

    def test_dimensionnement_depuis_la_simulation(self):
        e = _etat()
        e.choisir_module(reseau.DIMENSIONNEMENT)
        o = _o(e.systeme, "voirie")
        o.scenario = reseau.SCENARIO_TEMPORISATION
        o.existant = False
        _o(e.systeme, "lotissement").existant = True
        e.invalider()
        e.choisir_module(reseau.SIMULATION)
        _o(e.systeme, "voirie").etude.bassin.debit_ajutage_ls = 3.0
        e.invalider()
        dim = e.reprendre_reseau(reseau.SIMULATION)
        self.assertEqual(_o(dim, "voirie").scenario, reseau.SCENARIO_TEMPORISATION)
        self.assertTrue(_o(dim, "lotissement").existant)
        self.assertEqual(_o(dim, "voirie").etude.debit_ajutage_ls, 3.0)


class TestDonneesCommunes(unittest.TestCase):

    def test_pluie_et_bassins_versants_partages(self):
        e = _etat()
        e.choisir_module(reseau.DIMENSIONNEMENT)
        e.definir("periode_retour", 50)
        e.systeme.bassins_versants[0].surfaces[7].aire_m2 = 1800.0
        e.invalider()
        e.choisir_module(reseau.SIMULATION)
        self.assertEqual(e.systeme.periode_retour, 50)
        self.assertEqual(e.systeme.bassins_versants[0].surfaces[7].aire_m2, 1800.0)

    def test_raccordements_propres_a_chaque_reseau(self):
        e = _etat()
        bv = e.systeme.bassins_versants[1]
        e.raccorder(bv.id, reseau.DIMENSIONNEMENT, reseau.VERS_EXUTOIRE)
        self.assertEqual(e.raccordement(bv.id, reseau.DIMENSIONNEMENT), reseau.VERS_EXUTOIRE)
        self.assertNotEqual(e.raccordement(bv.id, reseau.SIMULATION), reseau.VERS_EXUTOIRE)
        e.choisir_module(reseau.DIMENSIONNEMENT)
        self.assertEqual(e.systeme.versant(bv.id).bassin_id, reseau.VERS_EXUTOIRE)

    def test_un_bassin_versant_ajoute_existe_dans_les_deux_reseaux(self):
        e = _etat()
        e.choisir_module(reseau.DIMENSIONNEMENT)
        bv = e.ajouter_versant("Parking")
        self.assertIsNotNone(e.reseau_simulation.versant(bv.id))
        self.assertEqual(e.raccordement(bv.id, reseau.SIMULATION), bv.bassin_id)


class TestPersistance(unittest.TestCase):

    def test_les_deux_reseaux_se_rechargent(self):
        e = _etat()
        e.reprendre_reseau(reseau.DIMENSIONNEMENT)
        e.choisir_module(reseau.DIMENSIONNEMENT)
        _o(e.systeme, "voirie").scenario = reseau.SCENARIO_TEMPORISATION
        e.invalider()
        chemin = e.exporter_vers(os.path.join(tempfile.mkdtemp(), "p.json"))
        with open(chemin, encoding="utf-8") as fh:
            donnees = json.load(fh)
        self.assertEqual(donnees["version"], 4)
        self.assertIn("dimensionnement", donnees)
        e2 = EtatApplication()
        e2.importer_fichier(chemin)
        self.assertEqual(_o(e2.reseau_dimensionnement, "voirie").scenario,
                         reseau.SCENARIO_TEMPORISATION)
        self.assertEqual([o.etude.bassin.volume_total_m3 for o in e2.reseau_simulation.ouvrages],
                         [o.etude.bassin.volume_total_m3 for o in e.reseau_simulation.ouvrages])

    def test_un_projet_v3_alimente_les_deux_modules(self):
        """Un fichier de la version 3 (un seul réseau) : il devient le réseau de
        simulation tel quel et le point de départ du dimensionnement."""
        e = _etat()
        v3 = json.dumps({"application": "HydroBassin", "version": 2,
                         "systeme": exemple.systeme_demonstration().to_dict()})
        e2 = EtatApplication()
        e2.importer_texte(v3)
        self.assertEqual([o.etude.bassin.volume_total_m3 for o in e2.reseau_simulation.ouvrages],
                         [o.etude.bassin.volume_total_m3 for o in e.reseau_simulation.ouvrages])
        self.assertEqual(len(e2.reseau_dimensionnement.ouvrages), 2)

    def test_annuler_restitue_les_deux_reseaux(self):
        e = _etat()
        avant = e._photographie()
        e.clore_le_geste()
        e.reprendre_reseau(reseau.DIMENSIONNEMENT)
        self.assertNotEqual(e._photographie(), avant)
        e.annuler()
        self.assertEqual(json.loads(e._photographie())["simulation"],
                         json.loads(avant)["simulation"])


if __name__ == "__main__":
    unittest.main()
