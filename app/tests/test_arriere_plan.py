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
        o = etat.systeme.ouvrages[-1]
        o.etude.bassin.volume_total_m3 += 50.0
        etat.invalider()                  # le projet change avant la fin
        etat.fiches                       # nouveau calcul, sur le nouvel état
        etat.attendre_calculs()
        fiche = etat.fiche(o.id)
        self.assertTrue(fiche.resultat.minima_calcules)
        self.assertAlmostEqual(fiche.volume_encode_m3, o.etude.bassin.volume_total_m3)

    def test_mode_direct_inchange(self):
        etat = EtatApplication()
        etat.systeme = exemple.systeme_demonstration()
        etat.invalider()
        self.assertFalse(etat.calcul_en_arriere_plan)
        self.assertTrue(all(f.resultat.minima_calcules for f in etat.fiches))
        self.assertTrue(etat.resultat.minima_calcules)


if __name__ == "__main__":
    unittest.main()
