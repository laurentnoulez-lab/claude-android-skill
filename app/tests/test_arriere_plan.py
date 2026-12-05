"""Minima calculés en arrière-plan : volumes immédiats, minima identiques.

Les minima (surface d'infiltration, ajutage) coûtent deux dichotomies par
scénario. L'application les calcule hors du fil de l'interface ; ce qu'elle
finit par afficher doit être exactement ce que donne le calcul direct.
"""

import sys
import threading
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))

from bassin.core import exemple, reseau  # noqa: E402
from bassin.ui.state import EtatApplication  # noqa: E402
from bassin.reports.dossier import ORDRE_SCENARIOS  # noqa: E402
from bassin.core import hydro  # noqa: E402


def _etat():
    etat = EtatApplication()
    etat.systeme = exemple.systeme_demonstration()
    bv = etat.systeme.bassins_versants[0]
    bv.loi_concentration, bv.tc_min = "lineaire", 25.0
    etat.systeme.synchroniser()
    etat.calcul_en_arriere_plan = True
    etat.DELAI_CALCUL_S = 0.0
    # Version 4 : seuls les ouvrages du Dimensionnement ont des minima.
    etat.choisir_module(reseau.DIMENSIONNEMENT)
    etat.invalider()
    return etat


class TestArrierePlan(unittest.TestCase):
    def test_fiches_volumes_puis_minima_identiques(self):
        etat = _etat()
        arrivees = []
        etat.abonner_calculs(lambda: arrivees.append(threading.current_thread().name))
        rapides = etat.fiches
        self.assertTrue(all(not f.resultat.minima_calcules for f in rapides))
        direct = {f.ouvrage.id: f for f in reseau.dimensionner(etat.systeme, avec_minima=True)}
        for f in rapides:
            self.assertEqual(f.volume_minimal_m3, direct[f.ouvrage.id].volume_minimal_m3)
        etat.attendre_calculs()
        self.assertFalse(etat.minima_en_cours)
        completes = etat.fiches
        self.assertEqual(len(arrivees), 1)
        for f in completes:
            d = direct[f.ouvrage.id]
            self.assertTrue(f.resultat.minima_calcules)
            self.assertEqual(f.resultat.surface_infiltration_min_m2,
                             d.resultat.surface_infiltration_min_m2)
            self.assertEqual(f.resultat.debit_ajutage_min_ls, d.resultat.debit_ajutage_min_ls)
            self.assertEqual(f.volume_minimal_m3, d.volume_minimal_m3)
            # Les fiches désignent les ouvrages vivants, pas une copie.
            self.assertIs(f.ouvrage, etat.systeme.ouvrage(f.ouvrage.id))

    def test_resultats_du_scenario_identiques(self):
        etat = _etat()
        # Les cartes des scénarios de l'ouvrage encodé (sous-plaquette Ouvrage de
        # la Simulation) : le scénario « seuil » du Dimensionnement, lui, garde le
        # volume sous l'axe propre à l'ouvrage (test_v4_modules).
        etat.choisir_module(reseau.SIMULATION)
        self.assertFalse(etat.resultat.minima_calcules)
        etat.attendre_calculs()
        for sc in ORDRE_SCENARIOS:
            attendu = hydro.dimensionner(etat.projet, sc)
            obtenu = etat.resultats[sc]
            self.assertTrue(obtenu.minima_calcules)
            self.assertEqual(obtenu.volume_m3, attendu.volume_m3)
            self.assertEqual(obtenu.debit_ajutage_min_ls, attendu.debit_ajutage_min_ls)
            self.assertEqual(obtenu.surface_infiltration_min_m2,
                             attendu.surface_infiltration_min_m2)

    def test_un_calcul_perime_est_ecarte(self):
        etat = _etat()
        etat.DELAI_CALCUL_S = 0.3
        etat.fiches                       # lance un calcul sur l'état actuel
        bv = etat.systeme.bassins_versants[-1]
        bv.surfaces[0].aire_m2 += 800.0
        etat.invalider()                  # le projet change avant la fin
        etat.fiches                       # nouveau calcul, sur le nouvel état
        etat.attendre_calculs()
        direct = {f.ouvrage.id: f for f in reseau.dimensionner(etat.systeme, avec_minima=True)}
        for fiche in etat.fiches:
            self.assertTrue(fiche.resultat.minima_calcules)
            self.assertEqual(fiche.volume_minimal_m3, direct[fiche.ouvrage.id].volume_minimal_m3)
            self.assertEqual(fiche.resultat.debit_ajutage_min_ls,
                             direct[fiche.ouvrage.id].resultat.debit_ajutage_min_ls)

    def test_mode_direct_inchange(self):
        etat = EtatApplication()
        etat.systeme = exemple.systeme_demonstration()
        etat.choisir_module(reseau.DIMENSIONNEMENT)
        etat.invalider()
        self.assertFalse(etat.calcul_en_arriere_plan)
        self.assertTrue(all(f.resultat.minima_calcules for f in etat.fiches))
        self.assertTrue(etat.resultat.minima_calcules)

    def test_la_simulation_ne_calcule_aucun_minimum(self):
        """Le module Simulation n'affiche aucun minimum : il ne les calcule pas,
        ni tout de suite ni en arrière-plan (les trois quarts du recalcul)."""
        etat = EtatApplication()
        etat.systeme = exemple.systeme_demonstration()
        etat.calcul_en_arriere_plan = True
        etat.choisir_module(reseau.SIMULATION)
        etat.invalider()
        fiches = etat.fiches
        self.assertFalse(etat.minima_disponibles)
        self.assertFalse(etat.minima_en_cours)
        self.assertTrue(all(not f.resultat.minima_calcules for f in fiches))
        # Ce que la simulation affiche est intact.
        voirie = next(f for f in fiches if "voirie" in f.nom)
        self.assertAlmostEqual(voirie.volume_requis_ouvrage_m3, 120.6, delta=0.05)
        self.assertEqual(voirie.statut, "OK")


if __name__ == "__main__":
    unittest.main()
