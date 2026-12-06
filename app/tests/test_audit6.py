"""Audit n° 6 : corrections d'interface et de rapports.

Chaque test reprend un constat de l'audit : contraste en mode sombre, pastille
d'un ouvrage non encodé, dossier de destination affiché deux fois (et faux),
accord des messages de refus, conclusion muette sur l'ouvrage projeté,
minimum du classeur resté une formule.
"""

import os
import sys
import tempfile
import unittest

ICI = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(os.path.dirname(ICI), "src"))
sys.path.insert(0, ICI)

import flet as ft  # noqa: E402

from bassin.core import exemple, reseau  # noqa: E402
from bassin.core.model import DOMAINES, SCENARIO_MIXTE, Bassin, Projet  # noqa: E402
from bassin.reports import dossier as mod_dossier  # noqa: E402
from bassin.ui import theme  # noqa: E402


def _projet_a():
    """Namur, T = 25 ans, 4640 m² actifs ; ouvrage de 200 m³ dont 20 sous l'axe."""
    p = Projet(commune_ins="92094", commune_nom="Namur", periode_retour=25,
               surfaces=Projet.surfaces_par_defaut(), nom_projet="Audit A")
    p.surfaces[7].aire_m2 = 3500.0
    p.surfaces[5].aire_m2 = 1200.0
    p.surfaces[1].aire_m2 = 2000.0
    p.surface_reference_m2 = 6700.0
    p.k_infiltration_ms = 5e-6
    p.surface_infiltration_m2 = 150.0
    p.fixer_ajutage_absolu(2.0)
    p.hauteur_charge_m = 1.2
    p.bassin = Bassin(volume_total_m3=200.0, volume_sous_ajutage_m3=20.0,
                      surface_dispersion_m2=150.0, debit_ajutage_ls=2.0)
    return p


class TestModeSombre(unittest.TestCase):

    def test_la_valeur_neutre_d_une_tuile_suit_le_theme(self):
        tuile = theme.tuile("16,2", "Vidange", "h", theme.ARDOISE)
        valeurs = [c for c in _tous(tuile) if isinstance(c, ft.Text) and c.value == "16,2"]
        self.assertEqual(valeurs[0].color, ft.Colors.ON_SURFACE)

    def test_le_bleu_d_une_tuile_suit_le_theme(self):
        # Bleu foncé fixe sur fond sombre : contraste d'environ 2,4:1.
        tuile = theme.tuile("4265", "Surface", "m²", theme.BLEU)
        valeurs = [c for c in _tous(tuile) if isinstance(c, ft.Text) and c.value == "4265"]
        self.assertEqual(valeurs[0].color, ft.Colors.PRIMARY)

    def test_les_autres_couleurs_restent(self):
        tuile = theme.tuile("12", "Débordement", "m³", theme.ROUGE)
        valeurs = [c for c in _tous(tuile) if isinstance(c, ft.Text) and c.value == "12"]
        self.assertEqual(valeurs[0].color, theme.ROUGE)

    def test_aucun_texte_en_bleu_fixe_dans_les_vues(self):
        # Textes et icônes posés sur les surfaces du thème : couleur primaire,
        # lisible en clair comme en sombre.
        import pathlib
        import re
        racine = pathlib.Path(__file__).resolve().parents[1] / "src" / "bassin" / "ui"
        fautifs = [f"{f.name}:{n}" for f in racine.rglob("*.py")
                   for n, ligne in enumerate(f.read_text(encoding="utf-8").splitlines(), 1)
                   if re.search(r"(?<![a-z_])color=theme\.BLEU\b(?!_)", ligne)]
        self.assertEqual(fautifs, [])

    def test_le_croquis_du_bassin_versant_a_un_fond_clair_fixe(self):
        from bassin.ui.composants import schema_versant

        cadre = schema_versant._cadre([], 200, "Le bassin versant, vu en plan")
        self.assertEqual(cadre.bgcolor, "#FFFFFF")


def _tous(controle, profondeur=0):
    if controle is None or profondeur > 30:
        return []
    out = [controle]
    for nom in ("content", "controls"):
        enfant = getattr(controle, nom, None)
        if isinstance(enfant, list):
            for e in enfant:
                out += _tous(e, profondeur + 1)
        elif enfant is not None and hasattr(enfant, "__dict__"):
            out += _tous(enfant, profondeur + 1)
    return out


class TestMessagesDeRefus(unittest.TestCase):

    def test_accord_independant_du_libelle(self):
        self.assertEqual(DOMAINES["surface_dispersion_m2"].ecart(-5),
                         "la valeur ne peut pas être inférieure à 0 m²")
        self.assertEqual(DOMAINES["coefficient"].ecart(2),
                         "la valeur ne peut pas dépasser 1")

    def test_refus_affiche_sous_le_champ(self):
        self.assertEqual(DOMAINES["coefficient"].refus(1.5),
                         "La valeur ne peut pas dépasser 1 (c'est la fraction de la pluie qui "
                         "ruisselle).")
        self.assertIsNone(DOMAINES["coefficient"].refus(0.5))


class TestInterface(unittest.TestCase):

    def _etat(self):
        from bassin.ui.state import EtatApplication

        etat = EtatApplication()
        etat.systeme = exemple.systeme_demonstration()
        etat.invalider()
        return etat

    def test_pastille_d_un_ouvrage_non_encode(self):
        from bassin.ui.vues.bassin import VueBassin
        from test_ui import PageFactice, textes

        etat = self._etat()
        etat.projet.bassin.volume_total_m3 = 0.0
        etat.invalider()
        vue = VueBassin(PageFactice(), etat)
        contenu = " | ".join(t for c in vue.construire() for t in textes(c))
        self.assertIn("Volume tampon total non encodé (15,0 m³ prévus sous l'ajutage)", contenu)
        self.assertNotIn("0,0 m³ = 15,0 m³", contenu)

    def test_le_dossier_de_destination_n_est_dit_qu_une_fois(self):
        from bassin.ui.vues.rapport import VueRapport
        from test_ui import PageFactice, textes

        etat = self._etat()
        vue = VueRapport(PageFactice(), etat)
        contenu = " | ".join(t for c in vue.construire() for t in textes(c))
        self.assertNotIn("Dossier de destination", contenu)


class TestConclusion(unittest.TestCase):

    def test_bassin_isole_l_ouvrage_projete_est_conclu(self):
        dos = mod_dossier.construire(_projet_a(), SCENARIO_MIXTE)
        phrases = mod_dossier.phrases_ouvrage_projete(dos)
        sim = dos.simulation
        self.assertIn("Ouvrage projeté : 200,0 m³, dont 20,0 m³ sous l'axe de l'ajutage",
                      phrases[0])
        self.assertIn(f"il se remplit à {sim.taux_remplissage_texte} %", phrases[0])
        self.assertIn(sim.temps_vidange_h_texte, phrases[0])
        self.assertIn("moins de 5 % de réserve", phrases[0])   # 96 % : LIMITE
        rp = dos.table.periode_retour_max_acceptee()
        self.assertIn(f"T = {rp} ans", phrases[-1])

    def test_les_rapports_portent_la_conclusion(self):
        from bassin.reports import docx_report, pdf_report
        from test_coherence import _texte_pdf

        dos = mod_dossier.construire(_projet_a(), SCENARIO_MIXTE)
        rep = tempfile.mkdtemp(prefix="hb_audit6_")
        chemin = docx_report.ecrire(dos, os.path.join(rep, "a.docx"))
        import zipfile

        with zipfile.ZipFile(chemin) as z:
            xml = z.read("word/document.xml").decode("utf-8")
        self.assertIn("Ouvrage projeté : 200,0 m³", xml)
        texte = _texte_pdf(pdf_report.ecrire(dos, os.path.join(rep, "a.pdf")))
        self.assertIn("Ouvrage projeté : 200,0 m³", texte)

    def test_reseau_chaque_ouvrage_dit_son_etat(self):
        s = exemple.systeme_demonstration()
        s.synchroniser()
        fiche = next(f for f in reseau.dimensionner(s) if "voirie" in f.nom)
        self.assertEqual(mod_dossier.etat_ouvrage_encode(fiche),
                         " ; ouvrage projeté 210,0 m³ pour 120,6 m³ requis : suffisant")
        fiche.ouvrage.existant = True
        self.assertIn("ouvrage existant 210,0 m³", mod_dossier.etat_ouvrage_encode(fiche))


class TestClasseur(unittest.TestCase):

    def test_le_minimum_reste_celui_des_scenarios(self):
        """Le volume minimal est une grandeur de dimensionnement : la formule de
        la feuille de scénarios, sans rien de l'ouvrage projeté."""
        import openpyxl
        from bassin.reports import xlsx_report

        s = exemple.systeme_demonstration()
        s.synchroniser()
        dos = mod_dossier.construire(s.courant.etude, systeme=s)
        chemin = xlsx_report.ecrire(dos, os.path.join(tempfile.mkdtemp(), "r.xlsx"))
        ws = openpyxl.load_workbook(chemin)["Ouvrages"]
        lot = next(i for i, f in enumerate(dos.fiches, start=5) if "lotissement" in f.nom)
        formule = ws.cell(row=lot, column=17).value
        self.assertTrue(formule.startswith("='Scénarios"), formule)
        self.assertNotIn("MAX", formule)


if __name__ == "__main__":
    unittest.main()
