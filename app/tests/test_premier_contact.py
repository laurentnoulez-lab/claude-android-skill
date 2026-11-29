"""Constats d'un ingénieur qui découvre le logiciel (audit « premier contact »).

Cas d'essai : lotissement à Gembloux (INS 92142), T = 25 ans ; 4 200 m² de
toitures et voiries (C = 1), 5 000 m² de jardins (C = 0,15) ; K = 3·10⁻⁶ m/s
sur 200 m², rejet 5 l/(s·ha) sur 9 200 m². Valeurs à la main (fiche GTI) :
161,8 m³ en 2 h 45 pour le scénario mixte.
"""

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))
sys.path.insert(0, str(Path(__file__).resolve().parent))

import flet as ft  # noqa: E402

from bassin.core import reseau, simulation  # noqa: E402
from bassin.core.model import SCENARIO_MIXTE  # noqa: E402
from bassin.reports import dossier as mod_dossier  # noqa: E402
from bassin.ui.state import EtatApplication  # noqa: E402


def lotissement() -> EtatApplication:
    e = EtatApplication()
    s = e.systeme
    s.commune_ins, s.commune_nom, s.periode_retour = "92142", "Gembloux", 25
    bv = s.bassins_versants[0]
    bv.surface_reference_m2 = 9200.0
    bv.surfaces[1].aire_m2 = 5000.0
    bv.surfaces[7].aire_m2 = 4200.0
    e.invalider()
    p = e.projet
    p.k_infiltration_ms, p.surface_infiltration_m2 = 3e-6, 200.0
    p.fixer_ajutage_specifique(5.0)
    e.scenario_principal = SCENARIO_MIXTE
    e.invalider()
    return e


class TestParcours(unittest.TestCase):
    def test_volume_du_cas_d_essai(self):
        e = lotissement()
        r = e.resultats[SCENARIO_MIXTE]
        self.assertAlmostEqual(r.volume_m3, 161.83, delta=0.05)
        self.assertEqual(r.duree_critique_min, 165)

    def test_le_volume_propose_n_est_pas_juge_limite(self):
        # +5 % donnait un remplissage de 95,2 % : l'application déclarait
        # « limite » l'ouvrage qu'elle venait elle-même de proposer.
        e = lotissement()
        e.reprendre_dimensionnement()
        self.assertEqual(e.simulation.statut, "OK")
        self.assertLess(e.simulation.taux_remplissage, simulation.SEUIL_LIMITE)

    def test_projet_neuf_sans_alerte_de_transit(self):
        e = EtatApplication()
        self.assertFalse(any("ouvrage de transit" in m for m in e.systeme.anomalies()))

    def test_le_reseau_garde_l_alerte_de_transit(self):
        e = lotissement()
        e.ajouter_ouvrage() if hasattr(e, "ajouter_ouvrage") else e.systeme.ouvrages.append(
            reseau.Ouvrage(id="bo2", nom="Bassin 2"))
        e.systeme.synchroniser()
        self.assertTrue(any("ouvrage de transit" in m for m in e.systeme.anomalies()))

    def test_minimum_nul_dit_non_requis_dans_le_dossier(self):
        e = lotissement()
        lignes = mod_dossier.synthese_scenarios(e.dossier())
        mixte = next(l for l in lignes if "Temporisation et dispersion" in l[0])
        self.assertEqual(mixte[7], "non requis")
        self.assertEqual(mixte[8], "1.07")


class TestEcrans(unittest.TestCase):
    @staticmethod
    def _textes(vue):
        from test_ui import textes
        return textes(vue.corps)

    def test_scenario_sans_sortie_explique_ce_qui_manque(self):
        from test_ui import PageFactice
        from bassin.ui.vues.dimensionnement import VueDimensionnement

        e = lotissement()
        e.projet.surface_infiltration_m2 = 0.0
        e.projet.fixer_ajutage_absolu(0.0)
        e.invalider()
        vue = VueDimensionnement(PageFactice(), e)
        vue.afficher()
        lus = self._textes(vue)
        self.assertTrue(any(t.startswith("Aucun débit de sortie") for t in lus))
        self.assertFalse(any("60 j" in t for t in lus), "durée critique absurde affichée")

    def test_orifice_commercial_signale_dans_le_bassin_reel(self):
        from test_ui import PageFactice
        from bassin.ui.vues.bassin import VueBassin

        e = lotissement()
        e.reprendre_dimensionnement()
        vue = VueBassin(PageFactice(), e)
        vue.afficher()
        lus = self._textes(vue)
        # Ø 45 mm sous 1 m : 0,60 × π × 0,045² / 4 × √(2 × 9,81) = 4,227 l/s ; à la main
        # (fiche GTI, Q = 4,227 + 0,300 l/s) : 165,7 m³ requis, < 178 m³ encodés.
        avis = next(t for t in lus if "Ø 45 mm" in t)
        self.assertIn("4,227 l/s", avis)
        self.assertIn("165,7 m³", avis)
        self.assertIn("suffit", avis)

    def test_message_precis_quand_la_simulation_ne_peut_tourner(self):
        from test_ui import PageFactice
        from bassin.ui.vues.bassin import VueBassin

        e = lotissement()
        vue = VueBassin(PageFactice(), e)
        vue.afficher()
        lus = self._textes(vue)
        self.assertTrue(any("volume tampon de l'ouvrage" in t for t in lus))
        self.assertFalse(any("au moins une surface" in t for t in lus),
                         "les surfaces sont encodées : ne pas les réclamer")


if __name__ == "__main__":
    unittest.main()
