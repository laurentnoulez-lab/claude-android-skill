"""Dossier d'un projet sans bassin d'orage : la pluie du débit maximal à l'exutoire.

Le dossier donnait les débits de pointe pour neuf durées de pluie des tableaux
du GTI, mais pas la pluie qui produit le plus fort débit à l'exutoire, ni ce
débit : entre deux durées du tableau, il manquait la réponse. Le cas d'essai
reprend le projet qui l'a montré (trois bassins versants rejetés à
l'exutoire, à Bütgenbach, T = 25 ans) : la pluie la plus défavorable y dure
65 min, et donne 1006,3 l/s, plus que les 1000,0 l/s de la pluie d'une heure.
"""

import os
import re
import sys
import tempfile
import unittest

ICI = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(os.path.dirname(ICI), "src"))
sys.path.insert(0, ICI)

from bassin.core import exemple, hydrogrammes as hg, rainfall, reseau  # noqa: E402
from bassin.core.model import SurfaceIncidente  # noqa: E402
from bassin.reports import dossier as mod_dossier  # noqa: E402
from bassin.reports import docx_report, pdf_report, xlsx_report  # noqa: E402
from bassin.ui.state import EtatApplication  # noqa: E402
from test_reports import _texte_word, texte_pdf  # noqa: E402


def trois_bassins_versants() -> reseau.Systeme:
    """Le projet qui a montré le manque : lotissement, voirie et bois à l'exutoire."""
    s = exemple.systeme_demonstration()
    lot, voirie = s.bassins_versants
    for bv in (lot, voirie):
        for x in bv.surfaces:
            x.aire_m2 *= 10
        bv.surface_reference_m2 = bv.aire_totale_m2
    lot.loi_concentration = "lineaire"
    lot.tc_calcule, lot.tc_ev_min, lot.tc_longueur_m, lot.tc_vitesse_ms = True, 3.0, 1000.0, 1.0
    voirie.k_actif, voirie.k_mode, voirie.k_duree_max_min = True, "gaudin", 30.0
    voirie.loi_concentration = "lineaire"
    voirie.tc_calcule, voirie.tc_ev_min = True, 0.0
    voirie.tc_longueur_m, voirie.tc_vitesse_ms = 6000.0, 1.0
    bois = reseau.BassinVersant(id="bv_bois", nom="Bois", surface_reference_m2=250000.0,
                                surfaces=[SurfaceIncidente("Bois", 0.25, 250000.0)])
    bois.k_actif, bois.k_mode, bois.k_duree_max_min = True, "gaudin", 30.0
    bois.loi_concentration, bois.tc_min = "lineaire", 65.0
    s.bassins_versants.append(bois)
    s.ouvrages.clear()
    for bv in s.bassins_versants:
        bv.bassin_id = reseau.VERS_EXUTOIRE
    s.synchroniser()
    return s


def dossier_de(systeme) -> mod_dossier.Dossier:
    etat = EtatApplication()
    etat.systeme = systeme
    etat.invalider()
    return etat.dossier()


class TestPointeExutoire(unittest.TestCase):

    @classmethod
    def setUpClass(cls):
        cls.systeme = trois_bassins_versants()
        cls.dossier = dossier_de(cls.systeme)
        cls.pointe = mod_dossier.pointe_sans_ouvrage(cls.dossier)

    def test_le_projet_est_celui_du_rapport_transmis(self):
        """Les valeurs du rapport transmis sont retrouvées telles quelles."""
        lignes = mod_dossier.debits_sans_ouvrage(self.dossier)
        une_heure = next(l for l in lignes if l[0] == "1 h")
        self.assertEqual(une_heure, ["1 h", "40.2", "175.8", "180.2", "644.0", "1000.0", "4225.5"])

    def test_pluie_la_plus_defavorable(self):
        p = self.pointe
        self.assertEqual((p.debit_ls, p.duree_min), hg.pointe_exutoire(self.systeme))
        self.assertAlmostEqual(p.duree_min, 65.0)
        self.assertGreater(p.debit_ls, 1000.0)
        # À la main : pour D = 65 min, le lotissement (t_c = 19,7 min) et le bois
        # (t_c = 65 min) envoient tout leur débit, la voirie (t_c = 100 min) les
        # 65/100 du sien ; k ne joue plus au-delà de 30 min.
        i = rainfall.SourcePluie("63013", 25).hauteur(65.0) / 65.0 * 60.0    # mm/h
        main = i * (15750.0 + 62500.0 + 26900.0 * 65.0 / 100.0) / 3600.0
        self.assertAlmostEqual(p.debit_ls, main, places=6)
        self.assertAlmostEqual(p.instant_min, 65.0)
        self.assertAlmostEqual(p.intensite_mmh, i, places=9)
        self.assertAlmostEqual(p.volume_m3,
                               p.hauteur_mm * self.systeme.aire_ponderee_m2 / 1000.0, places=6)
        self.assertFalse(p.a_la_borne)

    def test_les_parts_des_bassins_versants_font_la_pointe(self):
        p = self.pointe
        self.assertAlmostEqual(sum(v.debit_a_la_pointe_ls for v in p.versants), p.debit_ls,
                               places=6)
        for v in p.versants:
            self.assertLessEqual(v.debit_a_la_pointe_ls, v.debit_max_ls + 1e-9, v.nom)
            propre = hg.pointe_versant(self.systeme,
                                       next(b.id for b in self.systeme.bassins_versants
                                            if b.nom == v.nom))
            self.assertEqual((v.debit_max_ls, v.duree_min), (propre.debit_ls, propre.duree_min))

    def test_tableau_des_debits(self):
        lignes = mod_dossier.debits_sans_ouvrage(self.dossier)
        rang = mod_dossier.rang_pointe(lignes)
        self.assertIsNotNone(rang)
        self.assertEqual(lignes[rang][0], "1 h 05 · pointe max")
        self.assertEqual(lignes[rang][-2], f"{self.pointe.debit_ls:.1f}")
        self.assertEqual(len(lignes), 1 + len(mod_dossier.DUREES_SANS_OUVRAGE) + 1)
        # À son rang : entre 1 h et 2 h.
        self.assertEqual((lignes[rang - 1][0], lignes[rang + 1][0]), ("1 h", "2 h"))
        # C'est le plus fort débit du tableau.
        self.assertEqual(max(float(l[-2]) for l in lignes[1:]), float(lignes[rang][-2]))

    def test_les_hydrogrammes_tracent_la_pluie_la_plus_defavorable(self):
        g = mod_dossier.graphique_exutoire(self.dossier)
        self.assertIn("pointe max", g.series[0].nom)
        self.assertAlmostEqual(max(y for _, y in g.series[0].points), self.pointe.debit_ls,
                               delta=0.01 * self.pointe.debit_ls)
        self.assertEqual(len(g.series), 1 + len(mod_dossier.DUREES_TRACEES_SANS_OUVRAGE))
        detail = mod_dossier.graphique_pointe_exutoire(self.dossier)
        self.assertEqual([s.nom for s in detail.series],
                         ["Lotissement", "Voirie de desserte", "Bois", "Exutoire"])

    def test_les_trois_rapports_donnent_la_pluie(self):
        p = self.pointe
        attendus = ("Débit de pointe maximal à l'exutoire", "1006,3 l/s", "1 h 05",
                    "pointe max", "41,0 mm")
        with tempfile.TemporaryDirectory() as dossier:
            pdf = pdf_report.ecrire(self.dossier, os.path.join(dossier, "d.pdf"))
            texte = texte_pdf(pdf)
            for a in attendus:
                self.assertIn(a, texte, a)
            self.assertIn("2. Débit de pointe maximal à l'exutoire", texte)
            self.assertIn("4. Hydrogrammes à l'exutoire", texte)

            docx = docx_report.ecrire(self.dossier, os.path.join(dossier, "d.docx"))
            texte = _texte_word(docx)
            for a in attendus:
                self.assertIn(a, texte, a)

            import openpyxl

            xlsx = xlsx_report.ecrire(self.dossier, os.path.join(dossier, "d.xlsx"))
            ws = openpyxl.load_workbook(xlsx).active
            valeurs = {r[0]: r[1] for r in ws.iter_rows(values_only=True) if r[0]}
            self.assertAlmostEqual(valeurs["Débit de pointe maximal à l'exutoire"], p.debit_ls,
                                   places=2)
            self.assertEqual(valeurs["Pluie la plus défavorable : durée"], 65)
            self.assertIn("1 h 05 · pointe max", valeurs)


class TestCasParticuliers(unittest.TestCase):

    def _systeme(self, *versants):
        s = reseau.systeme_neuf()
        s.bassins_versants[:] = list(versants)
        s.ouvrages.clear()
        for bv in s.bassins_versants:
            bv.bassin_id = reseau.VERS_EXUTOIRE
        s.synchroniser()
        return s

    def test_pluie_critique_egale_a_une_duree_du_tableau(self):
        """Bassin rectangulaire de t_c = 60 min : la pluie d'une heure est la plus
        défavorable ; sa ligne est marquée, pas dédoublée."""
        bv = reseau.BassinVersant(id="a", nom="Quartier",
                                  surfaces=[SurfaceIncidente("Toitures", 1.0, 20000.0)])
        bv.loi_concentration, bv.tc_min = "lineaire", 60.0
        d = dossier_de(self._systeme(bv))
        p = mod_dossier.pointe_sans_ouvrage(d)
        self.assertAlmostEqual(p.duree_min, 60.0)
        lignes = mod_dossier.debits_sans_ouvrage(d)
        self.assertEqual(len(lignes), 1 + len(mod_dossier.DUREES_SANS_OUVRAGE))
        self.assertEqual(lignes[mod_dossier.rang_pointe(lignes)][0], "1 h · pointe max")
        self.assertEqual(len(mod_dossier.graphique_exutoire(d).series),
                         len(mod_dossier.DUREES_TRACEES_SANS_OUVRAGE))

    def test_bassin_versant_sans_temps_de_concentration(self):
        """Pluie en bloc : le débit croît quand la pluie raccourcit ; la pointe est
        celle de la plus courte pluie du GTI, et le dossier le dit."""
        village = reseau.BassinVersant(id="v", nom="Village",
                                       surfaces=[SurfaceIncidente("Toitures", 1.0, 6000.0)])
        d = dossier_de(self._systeme(village))
        p = mod_dossier.pointe_sans_ouvrage(d)
        self.assertTrue(p.a_la_borne)
        self.assertAlmostEqual(p.duree_min, 10.0)
        self.assertTrue(p.versants[0].a_la_borne)
        self.assertEqual(mod_dossier.note_pointes_versants(d), mod_dossier.NOTE_BORNE)
        self.assertTrue(any("10 min" in t for t in mod_dossier.methode_pointe_exutoire(p)))
        self.assertIn("10 min *", mod_dossier.pointes_versants_sans_ouvrage(d)[1][1])
        with tempfile.TemporaryDirectory() as dossier:
            texte = texte_pdf(pdf_report.ecrire(d, os.path.join(dossier, "d.pdf")))
        self.assertIn("plus courte pluie des tableaux du GTI", re.sub(r"\s+", " ", texte))

    def test_sans_bassin_versant_rien_ne_change(self):
        d = dossier_de(self._systeme())
        self.assertIsNone(mod_dossier.pointe_sans_ouvrage(d))
        with tempfile.TemporaryDirectory() as dossier:
            texte = texte_pdf(pdf_report.ecrire(d, os.path.join(dossier, "d.pdf")))
        self.assertIn("2. Débits de pointe selon la durée de pluie", texte)
        self.assertNotIn("Débit de pointe maximal", texte)


class TestNotationsDansLesRapports(unittest.TestCase):
    """Les termes de la méthode des grands bassins versants sont expliqués dans
    les dossiers, comme à l'écran."""

    def test_pdf_et_word(self):
        d = dossier_de(trois_bassins_versants())
        with tempfile.TemporaryDirectory() as dossier:
            pdf = re.sub(r"\s+", " ", texte_pdf(pdf_report.ecrire(d, os.path.join(dossier, "d.pdf"))))
            word = _texte_word(docx_report.ecrire(d, os.path.join(dossier, "d.docx")))
        for texte in (pdf, word):
            self.assertIn("Ce que désignent les termes", texte)
            self.assertIn("fraction de la surface active située à moins de u", texte)
            self.assertIn("durée de la pluie rapportée au temps de concentration", texte)

    def test_dossier_d_un_reseau(self):
        s = exemple.systeme_demonstration()
        bv = s.bassins_versants[0]
        bv.loi_concentration, bv.tc_min = "parabolique", 20.0
        s.synchroniser()
        d = dossier_de(s)
        with tempfile.TemporaryDirectory() as dossier:
            pdf = texte_pdf(pdf_report.ecrire(d, os.path.join(dossier, "d.pdf")))
            word = _texte_word(docx_report.ecrire(d, os.path.join(dossier, "d.docx")))
        self.assertIn("Ce que désignent les termes", pdf)
        self.assertIn("Ce que désignent les termes", word)


class TestOngletRapport(unittest.TestCase):
    """Le récapitulatif de l'onglet Rapport annonçait « le bassin d'orage du
    projet », un scénario et un volume pour un projet qui n'en a pas."""

    def test_recapitulatif_d_un_projet_sans_bassin_d_orage(self):
        from bassin.ui.vues.rapport import VueRapport
        from test_ui import PageFactice, textes

        etat = EtatApplication()
        etat.systeme = trois_bassins_versants()
        etat.invalider()
        vue = VueRapport(PageFactice(), etat)
        contenu = " | ".join(t for c in vue.construire() for t in textes(c))
        self.assertIn("Pointe maximale à l'exutoire", contenu)
        self.assertIn("1006,3 l/s", contenu)
        self.assertIn("1 h 05 · 41,0 mm", contenu)
        self.assertIn("aucun — rejet direct à l'exutoire", contenu)
        for faux in ("le bassin d'orage du projet", "Scénario de cet ouvrage",
                     "Volume de temporisation", "Ouvrage affiché à l'écran"):
            self.assertNotIn(faux, contenu)

    def test_recapitulatif_d_un_reseau_inchange(self):
        from bassin.ui.vues.rapport import VueRapport
        from test_ui import PageFactice, textes

        etat = EtatApplication()
        etat.systeme = exemple.systeme_demonstration()
        etat.invalider()
        contenu = " | ".join(t for c in VueRapport(PageFactice(), etat).construire()
                             for t in textes(c))
        # Version 4 : le dossier par défaut décrit la simulation, sans scénario.
        self.assertIn("Portée du dossier", contenu)
        self.assertNotIn("Pointe maximale à l'exutoire", contenu)

    def test_recapitulatif_nomme_ouvrage_minimal_et_projete(self):
        """Version 4 : le dossier décrit un module. Dimensionnement : l'ouvrage
        minimal (sans « ouvrage encodé ») ; simulation : l'ouvrage encodé (sans
        minimum ni scénario)."""
        from bassin.core import reseau as mod_reseau
        from bassin.ui.vues.rapport import VueRapport
        from test_ui import PageFactice, textes

        etat = EtatApplication()
        etat.systeme = exemple.systeme_demonstration()
        etat.invalider()
        o = next(o for o in etat.systeme.ouvrages if "voirie" in o.nom)
        etat.choisir_ouvrage(o.id)
        contenu = " | ".join(t for c in VueRapport(PageFactice(), etat).construire()
                             for t in textes(c))
        fiche = etat.fiche(o.id)
        self.assertIn("Ouvrage encodé (simulation) | 210,0 m³", contenu)
        requis = f"{fiche.volume_requis_projete_m3:.1f}".replace(".", ",")
        self.assertIn(f"volume requis (simulation) | {requis} m³", contenu)
        self.assertIn(fiche.simulation.temps_vidange_h_texte, contenu)
        self.assertNotIn("Ouvrage minimal (dimensionnement)", contenu)
        self.assertNotIn("Scénario de cet ouvrage", contenu)

        etat.choisir_module(mod_reseau.DIMENSIONNEMENT)
        etat.choisir_ouvrage(o.id)
        contenu = " | ".join(t for c in VueRapport(PageFactice(), etat).construire()
                             for t in textes(c))
        self.assertIn("Ouvrage minimal (dimensionnement) | 118,2 m³", contenu)
        self.assertNotIn("Ouvrage encodé", contenu)
        self.assertNotIn("Volume de temporisation", contenu)


if __name__ == "__main__":
    unittest.main()
