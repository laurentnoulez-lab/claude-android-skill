"""Rubrique « Aide » : contenu, captures d'écran et exemple chiffré.

L'aide affirme des choses sur le logiciel : quels onglets existent, quelles
valeurs le GTI impose, et — dans le chapitre « Exemple pas à pas » — quels
résultats donne le projet d'exemple. Ces tests recalculent chaque chiffre avec
le moteur : une évolution du calcul qui changerait l'exemple ferait échouer le
test au lieu de laisser l'aide mentir.
"""

import os
import struct
import sys
import unittest

ICI = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.join(os.path.dirname(ICI), "src")
sys.path.insert(0, SRC)
sys.path.insert(0, ICI)

import flet as ft  # noqa: E402

from bassin import aide  # noqa: E402
from bassin.core import (concentration, exemple, hydro, hydrogrammes, orifice,  # noqa: E402
                         rainfall, reseau, simulation)
from bassin.core.model import (SCENARIO_DISPERSION, SCENARIO_MIXTE, SCENARIO_SEUIL,  # noqa: E402
                               SCENARIO_TEMPORISATION, SurfaceIncidente)
from bassin.core.simulation import MARGE_PROPOSEE  # noqa: E402
from bassin.formats import nombre  # noqa: E402

RESSOURCES = os.path.join(SRC, "assets")


def _chapitre(titre: str) -> aide.Chapitre:
    return next(c for c in aide.AIDE if c.titre == titre)


def _texte(chapitre: aide.Chapitre) -> str:
    return "\n".join(r.texte() for r in chapitre.rubriques)


def _rubrique(titre: str) -> aide.Rubrique:
    return next(r for _, r in aide.rubriques() if r.titre == titre)


def _png(chemin: str):
    """(largeur, hauteur) d'un PNG, lue dans son en-tête."""
    with open(chemin, "rb") as f:
        entete = f.read(24)
    assert entete[:8] == b"\x89PNG\r\n\x1a\n", chemin
    return struct.unpack(">II", entete[16:24])


def _voirie(systeme):
    return next(o for o in systeme.ouvrages if "voirie" in o.nom)


def _lotissement(systeme):
    return next(o for o in systeme.ouvrages if "lotissement" in o.nom)


class TestContenu(unittest.TestCase):

    def test_chaque_onglet_cite_existe(self):
        from bassin.ui.vues.accueil import VueAccueil
        from bassin.ui.vues.aide import VueAide
        from test_ui import VUES

        from bassin.ui.vues.module import VueModuleDimensionnement, VueModuleSimulation
        from bassin.ui.vues.synthese_projet import VueSyntheseProjet
        from test_ui import PageFactice
        from bassin.ui.state import EtatApplication

        titres = {v.titre for v in VUES} | {VueAccueil.titre, VueAide.titre,
                                            VueSyntheseProjet.titre}
        # Version 4 : « Plaquette:Sous-plaquette » désigne une sous-plaquette.
        modules = {m.titre: m(PageFactice(), EtatApplication()).libelles
                   for m in (VueModuleDimensionnement, VueModuleSimulation)}
        titres |= set(modules)
        for _, r in aide.rubriques():
            if r.onglet and ":" in r.onglet:
                module, sous = r.onglet.split(":", 1)
                self.assertIn(sous, modules.get(module, []), r.titre)
            elif r.onglet:
                self.assertIn(r.onglet, titres, r.titre)

    def test_genres_de_blocs_connus(self):
        for _, r in aide.rubriques():
            for b in r.blocs:
                self.assertIn(b.genre, {"texte", "liste", "etapes", "formule", "note",
                                        "attention", "image"}, r.titre)

    def test_chaque_source_est_citee(self):
        tout = "\n".join(r.texte() for _, r in aide.rubriques()
                         if r.titre != "Références")
        for cle, _ in aide.REFERENCES:
            self.assertIn(cle.split("-")[0], tout, cle)

    def test_les_valeurs_du_gti_sont_celles_du_moteur(self):
        from bassin.core.model import (DEBIT_FUITE_SPECIFIQUE_MAX_LS_HA,
                                       PERIODE_RETOUR_MINIMALE, TEMPS_VIDANGE_LIMITE_H)

        tout = "\n".join(r.texte() for _, r in aide.rubriques())
        self.assertIn(f"{TEMPS_VIDANGE_LIMITE_H:.0f} h", tout)
        self.assertIn(f"{nombre(DEBIT_FUITE_SPECIFIQUE_MAX_LS_HA, 0)} l/s/ha", tout)
        self.assertIn(f"au moins {PERIODE_RETOUR_MINIMALE} ans", tout)
        self.assertIn(f"volume minimal + {(MARGE_PROPOSEE - 1) * 100:.0f} %", tout)

    def test_recherche_sans_accents_ni_casse(self):
        self.assertEqual(len(aide.chercher("")), len(aide.rubriques()))
        self.assertTrue(aide.chercher("DEBIT de pointe"))
        titres = [r.titre for _, r in aide.chercher("gaudin")]
        self.assertIn("Grands bassins versants", titres)
        self.assertFalse(aide.chercher("xyzzy introuvable"))

    def test_les_legendes_se_cherchent(self):
        """Une capture se retrouve par sa légende, pas par son nom de fichier."""
        trouvees = [r for _, r in aide.chercher("surlignée")]
        self.assertTrue(trouvees)
        self.assertTrue(all(r.images() for r in trouvees))
        self.assertFalse(aide.chercher("pluies_gti.png"))


class TestCaptures(unittest.TestCase):

    def test_chaque_capture_existe_et_reste_legere(self):
        total = 0
        for _, r in aide.rubriques():
            for chemin in r.images():
                fichier = os.path.join(RESSOURCES, chemin)
                self.assertTrue(os.path.isfile(fichier), chemin)
                largeur, hauteur = _png(fichier)
                self.assertLessEqual(largeur, 1100, chemin)
                self.assertGreater(hauteur, 100, chemin)
                taille = os.path.getsize(fichier)
                self.assertLess(taille, 120_000, chemin)
                total += taille
        self.assertLess(total, 1_000_000, "les captures alourdiraient l'application")

    def test_aucune_capture_orpheline(self):
        utilisees = {c for _, r in aide.rubriques() for c in r.images()}
        dossier = os.path.join(RESSOURCES, aide.DOSSIER_IMAGES)
        presentes = {f"{aide.DOSSIER_IMAGES}/{f}" for f in os.listdir(dossier)}
        self.assertEqual(presentes, utilisees)

    def test_chaque_ecran_est_illustre(self):
        for rubrique in _chapitre("Les écrans").rubriques:
            self.assertTrue(rubrique.images(), rubrique.titre)

    def test_chaque_capture_a_une_legende(self):
        for _, r in aide.rubriques():
            for b in r.blocs:
                if b.genre == "image":
                    self.assertGreater(len(b.contenu[1]), 20, b.contenu[0])


class TestExemplePasAPas(unittest.TestCase):
    """Chaque chiffre de l'exemple est recalculé par le moteur."""

    @classmethod
    def setUpClass(cls):
        cls.texte = _texte(_chapitre("Exemple pas à pas"))
        cls.tout = "\n".join(r.texte() for _, r in aide.rubriques())
        cls.systeme = exemple.systeme_demonstration()
        cls.systeme.synchroniser()
        cls.fiches = {f.ouvrage.id: f for f in reseau.dimensionner(cls.systeme)}
        # Version 4 : le réseau de dimensionnement (ouvrages minimaux en cascade).
        from bassin.ui.state import EtatApplication
        etat = EtatApplication()
        etat.systeme = exemple.systeme_demonstration()
        etat.invalider()
        cls.dim = etat.reseau_dimensionnement
        cls.fiches_dim = {f.ouvrage.id: f for f in reseau.dimensionner(cls.dim)}
        cls.source = rainfall.SourcePluie("63013", 25, cls.systeme.source_pluie)

    def assertDit(self, attendu: str, texte: str = None):
        self.assertIn(attendu, texte if texte is not None else self.texte)

    def test_pluie_de_projet(self):
        a2, b2 = rainfall.montana_coeffs("63013", 25)[2:4]
        self.assertDit(f"a = {nombre(a2, 1)} et b = {nombre(b2, 4)}")
        h60 = self.source.hauteur(60)
        self.assertDit(f"h(1 h) = {nombre(h60, 1)} mm")
        self.assertDit(f"{nombre(h60 * 10000 / 3600, 1)} l/s/ha")
        self.assertAlmostEqual(a2 * 60 ** -b2, h60, places=6)

    def test_surfaces_actives(self):
        lot, voirie = self.systeme.bassins_versants
        self.assertDit(f"= {nombre(lot.aire_ponderee_m2, 0)} m² actifs")
        self.assertDit(f"= {nombre(voirie.aire_ponderee_m2, 0)} m² actifs")
        total = lot.aire_ponderee_m2 + voirie.aire_ponderee_m2
        self.assertDit(f"Projet : {nombre(total, 0)} m² actifs")

    def test_bassin_du_lotissement(self):
        f = self.fiches[_lotissement(self.systeme).id]
        r = f.resultat
        self.assertEqual(f.ouvrage.scenario, SCENARIO_MIXTE)
        self.assertDit(f"Q_inf = 1000 × 120 × 0,00001 / 2 = {nombre(r.debit_infiltration_ls, 1)} l/s")
        self.assertDit(f"Pluie de {r.duree_critique_hm} ({r.duree_critique_min:.0f} min) : "
                       f"h = {nombre(r.hauteur_pluie_mm, 1)} mm")
        self.assertDit(f"= {nombre(r.volume_m3, 1)} m³")
        self.assertDit(f"= {r.temps_vidange_hm}")
        # Le calcul à la main de l'aide, refait ici.
        v = r.hauteur_pluie_mm * f.aire_ponderee_propre_m2 / 1000 - 1.6 * r.duree_critique_min * 0.06
        self.assertAlmostEqual(v, r.volume_m3, places=6)
        secondes = r.volume_m3 / r.debit_sortant_ls * 1000
        self.assertDit(f"{secondes:,.0f} s".replace(",", " "))
        self.assertDit(f"{nombre(r.volume_m3, 1)} m³ le volume de l'ouvrage minimal")
        self.assertDit(f"Il demande donc {nombre(f.volume_requis_projete_m3, 1)} m³")

    def test_bassin_de_la_voirie(self):
        """Version 4 : le volume minimal se lit dans le réseau de dimensionnement,
        où l'amont est son ouvrage minimal (ajutage au fond, 1,0 l/s d'emblée)."""
        o = _voirie(self.dim)
        f = self.fiches_dim[o.id]
        r = f.resultat
        self.assertDit(f"Pluie de {r.duree_critique_hm} ({r.duree_critique_min:.0f} min) : "
                       f"h = {nombre(r.hauteur_pluie_mm, 1)} mm")
        propre = (r.hauteur_pluie_mm * f.aire_ponderee_propre_m2 / 1000
                  - r.debit_sortant_ls * r.duree_critique_min * 0.06)
        self.assertDit(f"= {nombre(propre, 1)} m³")
        apport = reseau.apport_amont(self.dim.noeuds()[o.id], r.hauteur_pluie_mm,
                                     r.duree_critique_min)
        self.assertEqual(min(a for a, _, q in apport.segments if q > 0), 0.0)
        pendant = sum(q * (min(b, r.duree_critique_min) - a) * 0.06
                      for a, b, q in apport.segments if a < r.duree_critique_min)
        self.assertDit(f"1,0 l/s × {r.duree_critique_min:.0f} min × 0,06 = "
                       f"{nombre(pendant, 1)} m³")
        self.assertAlmostEqual(propre + pendant, r.volume_m3, places=6)
        self.assertDit(f"V = {nombre(propre, 1)} + {nombre(pendant, 1)} = "
                       f"{nombre(r.volume_m3, 1)} m³")
        self.assertDit(f"{nombre(f.volume_minimal_m3, 1)} m³ est le volume de l'ouvrage minimal")
        # Côté simulation : l'ouvrage encodé de la voirie et son volume requis.
        fs = self.fiches[_voirie(self.systeme).id]
        self.assertDit(f"demande {nombre(fs.volume_requis_projete_m3, 1)} m³")
        self.assertDit("au bout de 31 min")

    def test_debit_de_fuite_admissible(self):
        o = _voirie(self.systeme)
        self.assertDit(f"= {nombre(o.etude.debit_fuite_admissible_ls, 1)} l/s")
        o.compter_bv_amont_dans_ajutage = True
        try:
            self.systeme.synchroniser()
            self.assertDit(f"{nombre(o.etude.aire_raccordee_m2, 0)} m² raccordés, soit "
                           f"{nombre(o.etude.debit_fuite_admissible_ls, 1)} l/s admissibles")
        finally:
            o.compter_bv_amont_dans_ajutage = False
            self.systeme.synchroniser()

    def test_quatre_scenarios(self):
        # Version 4 : la comparaison est celle de la plaquette Dimensionnement.
        from bassin.ui.state import resultats_par_scenario
        o = _voirie(self.dim)
        resultats = resultats_par_scenario(o.etude, o, reseau.DIMENSIONNEMENT, avec_minima=False)
        for scenario, debut in ((SCENARIO_TEMPORISATION, "Temporisation seule"),
                                (SCENARIO_DISPERSION, "Dispersion seule"),
                                (SCENARIO_MIXTE, "Temporisation et dispersion"),
                                (SCENARIO_SEUIL, "Dispersion avec temporisation")):
            r = resultats[scenario]
            ligne = next(x for x in _rubrique("Étape 5 — Comparer les scénarios").blocs[1].contenu
                         if x.startswith(debut))
            self.assertIn(f"{nombre(r.volume_m3, 1)} m³", ligne)
            if r.conforme:
                self.assertIn(r.duree_critique_hm, ligne)
            else:
                self.assertIn(f"vidange en {r.temps_vidange_hm}", ligne)
                self.assertIn("non conforme", ligne)

    def test_ajutage(self):
        o = orifice.dimensionner_orifice(2.5, 1.0, 0.60)
        self.assertDit(f"= {nombre(o.section_m2, 6)} m²")
        self.assertDit(f"d = √(4 A / π) = {nombre(o.diametre_mm, 1)} mm")
        self.assertDit(f"{nombre(o.vitesse_ms, 2)} m/s")
        self.assertDit(f"{o.diametre_commercial_mm} mm, délivre "
                       f"{nombre(o.debit_commercial_ls, 3)} l/s")

    def test_ouvrage_construit(self):
        o = _voirie(self.systeme)
        r = simulation.simuler_evenement_critique(o.etude, o.etude.bassin)
        self.assertFalse(r.debordement)
        self.assertDit(f"dure {r.duree_pluie_min:.0f} min ({nombre(r.hauteur_pluie_mm, 1)} mm)")
        self.assertDit(f"au plus {nombre(r.volume_max_m3, 1)} m³ "
                       f"({r.taux_remplissage * 100:.0f} % de remplissage)")
        self.assertDit(f"se vide en {r.temps_vidange_h_texte}")

    def test_table_qdf(self):
        o = _voirie(self.systeme)
        requis = simulation.volume_requis_m3(o.etude, o.etude.bassin, self.source.hauteur(360), 360)
        self.assertDit(f"la pluie de 6 h demande {nombre(requis, 1)} m³", self.tout)
        src200 = rainfall.SourcePluie("63013", 200, self.systeme.source_pluie)
        for d in rainfall.QDF_DURATIONS_MIN:
            self.assertLessEqual(simulation.volume_requis_m3(o.etude, o.etude.bassin,
                                                             src200.hauteur(d), d),
                                 o.etude.bassin.volume_total_m3, d)

    def test_systeme_complet(self):
        critique = reseau.simuler_evenement_critique(self.systeme)
        lot, voirie = (critique.resultat(_lotissement(self.systeme).id),
                       critique.resultat(_voirie(self.systeme).id))
        self.assertDit(f"dure {hydrogrammes.libelle_duree(critique.duree_min)} "
                       f"({nombre(critique.hauteur_mm, 1)} mm) : {nombre(lot.volume_max_m3, 1)} "
                       f"m³ dans le bassin du lotissement, {nombre(voirie.volume_max_m3, 1)} m³")
        for duree, libelle in ((60, "1 h"), (720, "12 h")):
            s = reseau.simuler(self.systeme, duree)
            self.assertEqual(s.statut, "OK")
            self.assertDit(
                f"{libelle} ({nombre(s.hauteur_mm, 1)} mm) : "
                f"{nombre(s.resultat(_lotissement(self.systeme).id).volume_max_m3, 1)} m³ et "
                f"{nombre(s.resultat(_voirie(self.systeme).id).volume_max_m3, 1)} m³.")

    def test_accueil(self):
        # Version 4 : le volume minimal cumulé est celui du Dimensionnement
        # (ouvrages minimaux en cascade), le volume encodé celui de la Simulation.
        minimaux = list(self.fiches_dim.values())
        self.assertTrue(all(f.minimum_defini for f in minimaux))
        cumul = sum(f.volume_minimal_m3 for f in minimaux)
        encode = sum(f.volume_encode_m3 for f in self.fiches.values())
        self.assertDit(f"Dimensionnement : {nombre(cumul, 1)} m³ de volume minimal cumulé ; "
                       f"Simulation : {nombre(encode, 1)} m³ encodés")
        self.assertTrue(all(f.suffisant for f in self.fiches.values()))


class TestExemplesAvances(unittest.TestCase):
    """Exemples du chapitre « Fonctions avancées », recalculés eux aussi."""

    def test_quartier_de_6_ha(self):
        s = exemple.systeme_demonstration()
        bv = s.bassins_versants[0]
        for x in bv.surfaces:
            x.aire_m2 = 0.0
        next(x for x in bv.surfaces if x.coefficient == 1.0).aire_m2 = 20000.0
        next(x for x in bv.surfaces if x.coefficient == 0.15).aire_m2 = 40000.0
        bv.k_actif, bv.k_mode = True, concentration.K_GAUDIN
        bv.loi_concentration, bv.tc_min = concentration.LOI_PARABOLIQUE, 25.0
        bv.retard_actif, bv.retard_min = True, 8.0
        s.synchroniser()
        texte = _rubrique("Exemple : débit de pointe d'un quartier de 6 ha").texte()
        self.assertIn(f"soit {nombre(bv.aire_ponderee_m2, 0).replace('26000', '26 000')} m² "
                      "actifs", texte)
        p = hydrogrammes.pointe_versant(s, bv.id)
        self.assertIn(f"= {nombre(concentration.k_gaudin(60000), 3)}", texte)
        self.assertIn(f"Pluie de {nombre(p.duree_min, 1)} min : h = {nombre(p.hauteur_mm, 1)} mm, "
                      f"i = {nombre(p.intensite_mmh, 1)} mm/h", texte)
        self.assertIn(f"= {nombre(p.rapport, 3)}", texte)
        self.assertIn(f"{nombre(p.debit_ls, 1)} l/s pour {nombre(p.duree_min, 1)} min", texte)
        self.assertIn(f"{nombre(p.rapport * 100, 1)} %", texte)
        # Le calcul à la main de l'aide (valeurs arrondies) retombe sur 530 l/s.
        main = 0.894 * 88.5 / 3600 * 26000 * 0.928
        self.assertEqual(round(main), round(p.debit_ls))
        self.assertIn(f"= {round(p.debit_ls)} l/s", texte)

    def test_plateau_et_village_sans_bassin_d_orage(self):
        s = reseau.systeme_neuf()
        s.periode_retour = 50
        plateau = s.bassins_versants[0]
        for x in plateau.surfaces:
            x.aire_m2 = 0.0
        plateau.surfaces.append(SurfaceIncidente("Champs cultivés", 0.25, 120000.0))
        plateau.loi_concentration, plateau.tc_min = concentration.LOI_PARABOLIQUE, 20.0
        plateau.retard_actif, plateau.retard_min = True, 25.0
        village = reseau.BassinVersant(id="bv2", nom="Village", surfaces=[
            SurfaceIncidente("Toitures, routes", 1.0, 6000.0)])
        s.bassins_versants.append(village)
        s.synchroniser()
        s.ouvrages.clear()
        plateau.bassin_id = village.bassin_id = reseau.VERS_EXUTOIRE
        s.synchroniser()
        self.assertEqual(s.commune_nom, "Bütgenbach")
        texte = _rubrique("Projet sans bassin d'orage").texte()
        src = rainfall.SourcePluie(s.commune_ins, 50, s.source_pluie)
        h30 = src.hauteur(30)
        self.assertIn(f"pluie de 30 min ({nombre(h30, 1)} mm)", texte)
        self.assertIn(f"envoie {6000 * h30 / 1800:.0f} l/s", texte)
        courbe = hydrogrammes.exutoire(s, [30.0]).courbes[hydrogrammes.DEBIT][0]
        self.assertIn(f"atteint {nombre(courbe.maximum, 1)} l/s à "
                      f"{courbe.instant_du_maximum_min:.0f} min", texte)
        q, d = hydrogrammes.pointe_exutoire(s)
        self.assertIn(f"{q:.0f} l/s, vient d'une pluie de {nombre(d, 1)} min", texte)


class TestVueAide(unittest.TestCase):

    def _vue(self):
        from bassin.ui.state import EtatApplication
        from bassin.ui.vues.aide import VueAide
        from test_ui import PageFactice

        page = PageFactice()
        vue = VueAide(page, EtatApplication())
        vue.naviguer = lambda onglet: page.ouverts.append(("onglet", onglet))
        return page, vue

    def test_les_captures_s_affichent_et_s_agrandissent(self):
        from test_ui import _rechercher

        page, vue = self._vue()
        controles = vue.construire()
        tuiles = [t for c in controles for t in _rechercher(c, ft.ExpansionTile)]
        self.assertEqual(len(tuiles), len(aide.rubriques()))
        images = [i for t in tuiles for c in t.controls for i in _rechercher(c, ft.Image)]
        attendues = [c for _, r in aide.rubriques() for c in r.images()]
        self.assertEqual([i.src for i in images], attendues)
        cadre = next(c for t in tuiles for x in t.controls for c in _rechercher(x, ft.Container)
                     if c.on_click is not None and isinstance(c.content, ft.Image))
        cadre.on_click(None)
        dialogue = page.ouverts[-1]
        self.assertIsInstance(dialogue, ft.AlertDialog)
        self.assertEqual(_rechercher(dialogue.content, ft.Image)[0].src, cadre.content.src)

    def test_capture_absente_laisse_la_legende(self):
        from test_ui import _rechercher

        _, vue = self._vue()
        controle = vue._capture("aide/absente.png", "Légende d'une capture manquante")
        self.assertFalse(_rechercher(controle, ft.Image))
        self.assertIn("Légende d'une capture manquante",
                      [t.value for t in _rechercher(controle, ft.Text)])

    def test_ouvrir_l_onglet_decrit(self):
        from test_ui import _rechercher

        page, vue = self._vue()
        controles = vue.construire()
        boutons = [b for c in controles for t in _rechercher(c, ft.ExpansionTile)
                   for x in t.controls for b in _rechercher(x, ft.TextButton)
                   if "Ouvrir « Dimensionnement › Ajutage »" in (b.text or "")]
        self.assertTrue(boutons)
        boutons[0].on_click(None)
        self.assertIn(("onglet", "Ajutage"), page.ouverts)

    def test_f1_et_le_bouton_de_la_barre_ouvrent_l_aide(self):
        import main as application
        from test_ui import PageFactice, _rechercher, _Touche

        page = PageFactice()
        application.main(page)

        def textes():
            return [t.value for t in _rechercher(page.controls[0], ft.Text) if t.value]

        self.assertNotIn("Aide de HydroBassin", textes())
        page.on_keyboard_event(_Touche("F1"))
        self.assertIn("Aide de HydroBassin", textes())
        page.on_keyboard_event(_Touche("H", ctrl=True))
        self.assertNotIn("Aide de HydroBassin", textes())
        bouton = next(b for b in _rechercher(page.controls[0], ft.IconButton)
                      if b.tooltip == "Aide (F1)")
        bouton.on_click(None)
        self.assertIn("Aide de HydroBassin", textes())

    def test_filtre_par_chapitre(self):
        from test_ui import _rechercher

        _, vue = self._vue()
        vue.construire()
        vue._chapitre = "Exemple pas à pas"
        vue._actualiser()
        tuiles = [t for c in vue._liste.controls for t in _rechercher(c, ft.ExpansionTile)]
        self.assertEqual(len(tuiles), len(_chapitre("Exemple pas à pas").rubriques))


if __name__ == "__main__":
    unittest.main()
