"""Ouvrage étanche à ajutage surélevé : le volume sous l'axe reste en eau.

Rapport transmis : deux bassins d'orage en « temporisation seule » (étanches,
infiltration nulle) dont l'ajutage est surélevé de 10 et 15 m³. Sous l'axe,
seule l'infiltration vide un ouvrage : celui-ci ne pouvait donc jamais revenir
à vide, et la simulation annonçait une vidange infinie, un statut « non
conforme » et des graphiques étalés sur deux mois — alors que l'ouvrage se vide
normalement jusqu'à l'axe. Ce volume est un plan d'eau permanent : chaque pluie
le trouve plein, et la vidange s'arrête à l'axe.
"""

import math
import os
import sys
import tempfile
import unittest

ICI = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(os.path.dirname(ICI), "src"))
sys.path.insert(0, ICI)

from bassin.core import exemple, hydro, reseau, simulation  # noqa: E402
from bassin.core.model import Bassin, SCENARIO_SEUIL, SCENARIO_TEMPORISATION  # noqa: E402


def reseau_etanche():
    s = exemple.systeme_demonstration()
    lot, voirie = s.bassins_versants
    for bv in (lot, voirie):
        for x in bv.surfaces:
            x.aire_m2 *= 10
        bv.surface_reference_m2 = bv.aire_totale_m2
    lot.k_actif, lot.k_mode, lot.k_duree_max_min = True, "gaudin", 60.0
    lot.loi_concentration = "lineaire"
    lot.tc_calcule, lot.tc_ev_min, lot.tc_longueur_m, lot.tc_vitesse_ms = True, 5.0, 500.0, 1.0
    lot.retard_actif, lot.retard_min = True, 10.0
    voirie.k_actif, voirie.k_mode, voirie.k_duree_max_min = True, "gaudin", 60.0
    voirie.loi_concentration = "parabolique"
    voirie.tc_calcule, voirie.tc_ev_min = True, 5.0
    voirie.tc_longueur_m, voirie.tc_vitesse_ms = 1000.0, 1.0
    voirie.retard_actif, voirie.retard_min = True, 4.0
    for mot, q, v, sous in (("lotissement", 6.0, 1005.1, 10.0), ("voirie", 26.0, 1376.4, 15.0)):
        o = next(o for o in s.ouvrages if mot in o.nom)
        o.scenario = SCENARIO_TEMPORISATION
        o.etude.fixer_ajutage_absolu(q)
        o.etude.bassin = Bassin(volume_total_m3=v, volume_sous_ajutage_m3=sous,
                                surface_dispersion_m2=0.0, debit_ajutage_ls=q)
        if mot == "voirie":
            o.compter_bv_amont_dans_ajutage = True
    s.synchroniser()
    return s


def _ouvrage(s, mot):
    return next(o for o in s.ouvrages if mot in o.nom)


class TestPlanDEauPermanent(unittest.TestCase):

    @classmethod
    def setUpClass(cls):
        cls.s = reseau_etanche()
        cls.fiches = {f.ouvrage.id: f for f in reseau.dimensionner(cls.s, avec_minima=False)}

    def test_simulation_de_l_ouvrage(self):
        for mot, fond in (("lotissement", 10.0), ("voirie", 15.0)):
            with self.subTest(ouvrage=mot):
                o = _ouvrage(self.s, mot)
                sim = simulation.simuler_evenement_critique(o.etude, o.etude.bassin)
                self.assertEqual(sim.volume_mort_permanent_m3, fond)
                self.assertTrue(math.isfinite(sim.temps_vidange_h))
                self.assertEqual(sim.statut, "OK")
                # Plan d'eau plein au départ et à l'arrivée.
                self.assertEqual(sim.pas[0].volume_m3, fond)
                self.assertAlmostEqual(sim.pas[-1].volume_m3, fond, places=6)
                # Le graphique s'arrête avec la vidange, pas deux mois plus tard.
                self.assertLess(sim.pas[-1].t_min, 4 * 1440)
                self.assertIn(f"{fond:.1f}".replace(".", ",") + " m³", sim.note_volume_mort)

    def test_accord_avec_le_dimensionnement(self):
        """Au-dessus du plan d'eau, l'ouvrage étanche est un bassin à ajutage au
        fond : le scénario « temporisation seule » le décrit exactement."""
        o = _ouvrage(self.s, "lotissement")
        r = self.fiches[o.id].resultat
        sim = simulation.simuler(o.etude, o.etude.bassin, r.hauteur_pluie_mm,
                                 r.duree_critique_min)
        self.assertAlmostEqual(sim.volume_max_m3, 10.0 + r.volume_m3, delta=0.05)
        self.assertAlmostEqual(sim.temps_vidange_h, r.temps_vidange_h, delta=0.02)

    def test_simulation_du_systeme(self):
        sim = reseau.simuler_evenement_critique(self.s)
        for o, x in sim.resultats:
            with self.subTest(ouvrage=o.nom):
                self.assertTrue(math.isfinite(x.temps_vidange_h))
                self.assertLess(x.temps_vidange_h, 48.0)
                self.assertEqual(x.statut, "OK")
        self.assertEqual(sim.statut, "OK")

    def test_table_qdf(self):
        o = _ouvrage(self.s, "voirie")
        table = simulation.table_acceptation(o.etude, o.etude.bassin) \
            if hasattr(simulation, "table_acceptation") else None
        if table is None:
            self.skipTest("table QDF indisponible")
        for ligne in table.cellules:
            for c in ligne:
                self.assertGreaterEqual(c.volume_requis_m3, 15.0 - 1e-6)
                self.assertTrue(math.isfinite(c.temps_vidange_h))

    def test_un_scenario_a_seuil_sans_infiltration_ne_se_vide_pas(self):
        """Le scénario « dispersion avec temporisation au-delà d'un seuil »
        suppose le volume sous le seuil infiltré : sans infiltration, il ne se
        vide pas, et la recherche des minima ne peut pas s'en contenter."""
        import copy

        etude = copy.deepcopy(_ouvrage(self.s, "lotissement").etude)
        etude.k_infiltration_ms = 0.0
        r = hydro.dimensionner(etude, SCENARIO_SEUIL, avec_minima=False)
        self.assertEqual(r.debit_infiltration_ls, 0.0)
        self.assertEqual(r.temps_vidange_h, float("inf"))
        self.assertEqual(hydro.temps_vidange_ouvrage_h(100.0, 0.0, 2.0, 10.0),
                         90.0 * 1000 / 2.0 / 3600)
        self.assertEqual(hydro.temps_vidange_h(100.0, 0.0, 2.0, 10.0), float("inf"))

    def test_infiltration_presente_rien_ne_change(self):
        self.assertEqual(hydro.volume_mort_permanent_m3(0.6, 10.0), 0.0)
        self.assertEqual(hydro.volume_mort_permanent_m3(0.0, 0.0), 0.0)
        s = exemple.systeme_demonstration()
        s.synchroniser()
        for o in s.ouvrages:
            sim = simulation.simuler_evenement_critique(o.etude, o.etude.bassin)
            self.assertEqual(sim.volume_mort_permanent_m3, 0.0)
            self.assertEqual(sim.pas[0].volume_m3, 0.0)

    def test_rapports(self):
        from bassin.ui.state import EtatApplication
        from bassin.reports import docx_report, pdf_report, xlsx_report
        from test_reports import _texte_word, texte_pdf

        etat = EtatApplication()
        etat.systeme = reseau_etanche()
        etat.invalider()
        d = etat.dossier()
        with tempfile.TemporaryDirectory() as dossier:
            pdf = texte_pdf(pdf_report.ecrire(d, os.path.join(dossier, "d.pdf")))
            pdf = pdf.replace("\\(", "(").replace("\\)", ")")
            word = _texte_word(docx_report.ecrire(d, os.path.join(dossier, "d.docx")))
            xlsx = xlsx_report.ecrire(d, os.path.join(dossier, "d.xlsx"))
            import openpyxl

            valeurs = [c.value for ws in openpyxl.load_workbook(xlsx) for ligne in ws.iter_rows()
                       for c in ligne]
        for texte in (pdf, word):
            self.assertNotIn("inf h", texte)
            self.assertNotIn("jamais (aucun débit", texte)
            self.assertNotIn("NON CONFORME", texte)
            self.assertIn("restent en eau en permanence", texte)
        self.assertFalse(any(isinstance(v, float) and not math.isfinite(v) for v in valeurs))


class TestFormatDesVidangesInfinies(unittest.TestCase):
    """Un ouvrage vraiment sans sortie ne se vide jamais : le rapport le dit en
    français, pas « inf h », et son statut n'est pas peint en vert."""

    def test_aucun_debit_de_sortie(self):
        from bassin.ui.state import EtatApplication
        from bassin.reports import pdf_report
        from test_reports import texte_pdf

        s = exemple.systeme_demonstration()
        o = _ouvrage(s, "lotissement")
        o.etude.k_infiltration_ms = 0.0
        o.etude.fixer_ajutage_absolu(0.0)
        o.etude.bassin = Bassin(volume_total_m3=95.0, volume_sous_ajutage_m3=0.0,
                                surface_dispersion_m2=0.0, debit_ajutage_ls=0.0)
        s.synchroniser()
        etat = EtatApplication()
        etat.systeme = s
        etat.invalider()
        with tempfile.TemporaryDirectory() as dossier:
            texte = texte_pdf(pdf_report.ecrire(etat.dossier(), os.path.join(dossier, "d.pdf")))
        texte = texte.replace("\\(", "(").replace("\\)", ")")
        self.assertNotIn("inf h", texte)
        self.assertIn("jamais (aucun débit de sortie)", texte)


if __name__ == "__main__":
    unittest.main()
