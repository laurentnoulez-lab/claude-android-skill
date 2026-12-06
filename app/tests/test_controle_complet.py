"""Contrôle complet (décembre 2026) : défauts trouvés, chacun figé par un test.

Chaque classe décrit le symptôme constaté ; le test échouait avant la correction.
"""

import os
import sys
import unittest

ICI = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(os.path.dirname(ICI), "src"))
sys.path.insert(0, ICI)

from bassin.core import exemple, hydrogrammes as hg, reseau  # noqa: E402


def _valeur(points, t):
    for (t0, y0), (t1, y1) in zip(points, points[1:]):
        if t0 <= t <= t1:
            return y1 if t1 == t0 else y0 + (y1 - y0) * (t - t0) / (t1 - t0)
    return None


def _grand_debordement():
    """Lotissement de 5 ha imperméables sur un bassin de 95 m³ : sous une pluie de
    10 min, le trop-plein débite plus de 1 000 l/s, l'ajutage 1 l/s et le fond
    0,6 l/s."""
    s = exemple.systeme_demonstration()
    bv = s.bassins_versants[0]
    bv.surfaces[7].aire_m2 = 50000.0
    bv.surface_reference_m2 = 50500.0
    s.synchroniser()
    return s, next(o for o in s.ouvrages if "lotissement" in o.nom)


class TestDebitsApresUnGrandDebordement(unittest.TestCase):
    """La fenêtre « Débits » d'un ouvrage qui déborde beaucoup traçait la vidange
    en une seule droite inclinée (simplification à 0,2 % de la pointe de
    débordement, soit plusieurs l/s : les marches de 1,6 l/s disparaissaient) et
    coupait toutes les courbes au moment où le volume atteignait l'axe de
    l'ajutage, avant la vidange par le fond."""

    @classmethod
    def setUpClass(cls):
        cls.s, cls.o = _grand_debordement()
        cls.D = 10.0
        cls.H = hg.ouvrage(cls.s, cls.o.id, [cls.D]).courbes
        sim = reseau.simuler(cls.s, cls.D)
        cls.res = next(r for o, r in sim.resultats if o.id == cls.o.id)

    def _instants(self):
        """Fin de la pluie, arrêt de l'ajutage (axe atteint), retour à vide."""
        regimes = [g for g in self.res.regimes if g[1] - g[0] > 1e-9]
        arret = next(g[0] for g in regimes if g[0] > self.D and g[4] <= 1e-9 and g[3] > 0)
        vide = next(g[0] for g in regimes if g[0] > arret and g[3] <= 1e-9)
        return arret, vide

    def test_le_debordement_est_grand(self):
        self.assertGreater(max(g[5] for g in self.res.regimes), 800.0)

    def test_sortie_en_marches(self):
        arret, vide = self._instants()
        sortie = self.H[hg.SORTIE][0].points
        self.assertAlmostEqual(_valeur(sortie, (self.D + 30 + arret) / 2), 1.6, delta=0.01)
        self.assertAlmostEqual(_valeur(sortie, (arret + vide) / 2), 0.6, delta=0.01)

    def test_remplissage_en_marches(self):
        arret, vide = self._instants()
        remp = self.H[hg.REMPLISSAGE][0].points
        self.assertAlmostEqual(_valeur(remp, (arret + vide) / 2), -0.6, delta=0.01)

    def test_les_courbes_vont_jusqu_au_retour_a_vide(self):
        _, vide = self._instants()
        for cle in (hg.ENTREE, hg.SORTIE, hg.REMPLISSAGE, hg.VOLUME):
            self.assertGreaterEqual(self.H[cle][0].points[-1][0], vide, cle)
        volume = self.H[hg.VOLUME][0].points
        exact = hg.courbe_volume(self.res)
        for t in (vide * 0.8, vide * 0.9, vide * 0.97):
            self.assertAlmostEqual(_valeur(volume, t), _valeur(exact, t), delta=0.2)

    def test_exutoire_en_marches(self):
        """L'aval reçoit le débordement ; à l'exutoire, ses 2,5 + 0,9 l/s de
        vidange restent lisibles."""
        pts = hg.exutoire(self.s, [self.D]).courbes[hg.DEBIT][0].points
        sim = reseau.simuler(self.s, self.D)
        aval = next(r for o, r in sim.resultats if "voirie" in o.nom)
        t = next(g[0] for g in aval.regimes if g[0] > 200 and g[4] > 0) + 5
        self.assertAlmostEqual(_valeur(pts, t), 2.5, delta=0.02)


if __name__ == "__main__":
    unittest.main()


class TestProprietesPhysiques(unittest.TestCase):
    """Contrôle complet, Phase 1.4 : propriétés que tout dimensionnement doit
    respecter, sur des projets tirés au hasard (graine fixe, rejouable)."""

    COMMUNES = ("63013", "62063", "25072", "92094", "85011", "57081")

    @staticmethod
    def _projet(rng, ins):
        from bassin.core.model import Bassin, Projet
        p = Projet(commune_ins=ins, periode_retour=rng.choice((2, 10, 25, 50, 100)),
                   surfaces=Projet.surfaces_par_defaut(), source_pluie="montana")
        p.surfaces[7].aire_m2 = rng.uniform(200, 40000)
        p.surfaces[1].aire_m2 = rng.uniform(0, 20000)
        p.surface_reference_m2 = p.aire_totale_m2
        p.k_infiltration_ms = rng.choice((0.0, 1e-6, 1e-5, 5e-5))
        p.surface_infiltration_m2 = rng.uniform(0, 300)
        q = rng.uniform(0.2, 20)
        p.bassin = Bassin(volume_total_m3=100.0, surface_dispersion_m2=p.surface_infiltration_m2,
                          debit_ajutage_ls=q)
        p.fixer_ajutage_absolu(q)
        return p

    def _cas(self, n=24):
        import random
        rng = random.Random(20261205)
        from bassin.core import rainfall
        cas = []
        while len(cas) < n:
            ins = rng.choice(self.COMMUNES)
            try:
                rainfall.SourcePluie(ins, 25, "montana").hauteur(60.0)
            except Exception:
                continue
            cas.append(self._projet(rng, ins))
        return cas

    def test_monotonies_et_valeurs_finies(self):
        import copy
        import math
        from bassin.core import hydro
        from bassin.core.model import SCENARIO_MIXTE
        for i, p in enumerate(self._cas()):
            with self.subTest(cas=i, commune=p.commune_ins, T=p.periode_retour):
                r = hydro.dimensionner(p, SCENARIO_MIXTE, avec_minima=False)
                for nom in ("volume_m3", "duree_critique_min", "hauteur_pluie_mm",
                            "debit_sortant_ls", "temps_vidange_h"):
                    v = getattr(r, nom)
                    self.assertFalse(math.isnan(v), nom)
                    self.assertGreaterEqual(v, 0.0, nom)
                # Plus de surface active : volume au moins égal.
                q = copy.deepcopy(p)
                q.surfaces[7].aire_m2 *= 1.3
                self.assertGreaterEqual(hydro.dimensionner(q, SCENARIO_MIXTE, avec_minima=False)
                                        .volume_m3, r.volume_m3 - 1e-9)
                # Plus de débit de fuite : volume au plus égal.
                q = copy.deepcopy(p)
                q.fixer_ajutage_absolu(p.debit_ajutage_ls * 1.5)
                self.assertLessEqual(hydro.dimensionner(q, SCENARIO_MIXTE, avec_minima=False)
                                     .volume_m3, r.volume_m3 + 1e-9)
                # Période de retour plus longue : volume au moins égal.
                if p.periode_retour < 100:
                    q = copy.deepcopy(p)
                    q.periode_retour = 100
                    self.assertGreaterEqual(hydro.dimensionner(q, SCENARIO_MIXTE,
                                                               avec_minima=False).volume_m3,
                                            r.volume_m3 - 1e-9)

    def test_l_aval_ne_recoit_que_ce_que_l_amont_rejette(self):
        """Sur la démonstration et ses variantes de surverse : à chaque instant,
        l'apport amont reçu par l'aval vaut ajutage + surverse de l'amont (sauf
        surverse dirigée vers le milieu naturel)."""
        for vers_milieu in (False, True):
            s = exemple.systeme_demonstration()
            amont = next(o for o in s.ouvrages if "lotissement" in o.nom)
            amont.etude.bassin.volume_total_m3 = 30.0
            amont.surverse_vers_milieu_naturel = vers_milieu
            s.synchroniser()
            for D in (30.0, 240.0):
                sim = reseau.simuler(s, D)
                ra = sim.resultat(amont.id)
                rv = next(r for o, r in sim.resultats if o.id != amont.id)
                rejete = sum((g[1] - g[0]) * (g[4] + (0 if vers_milieu else g[5]))
                             for g in ra.regimes) * 0.06
                with self.subTest(milieu=vers_milieu, D=D):
                    self.assertAlmostEqual(rv.volume_amont_m3, rejete,
                                           delta=0.002 * max(rejete, 1) + 0.01)


class TestLibellesExacts(unittest.TestCase):
    """L'onglet Projet promettait une durée critique cherchée « minute par
    minute » : le balayage se fait par pas de 5 min (grille de la fiche GTI)."""

    def test_pas_de_balayage_annonce(self):
        from bassin.core import hydro
        from bassin.ui.state import EtatApplication
        from bassin.ui.vues.projet import VueProjet
        from test_ui import PageFactice, textes

        etat = EtatApplication()
        etat.systeme = exemple.systeme_demonstration()
        etat.invalider()
        contenu = " | ".join(t for c in VueProjet(PageFactice(), etat).construire()
                             for t in textes(c))
        self.assertNotIn("minute par minute", contenu)
        self.assertIn(f"par pas de {hydro.PAS_DUREE} min", contenu)


class TestApportAmontSitue(unittest.TestCase):
    """Le même apport amont valait 49,7 m³ dans l'onglet Réseau et 51,5 m³ dans
    l'onglet Bassin réel, sans dire sous quelle pluie : l'un suit la pluie
    critique de l'ouvrage minimal (4 h 15), l'autre la pluie simulée (4 h 50)."""

    def _etat(self):
        from bassin.ui.state import EtatApplication
        etat = EtatApplication()
        etat.systeme = exemple.systeme_demonstration()
        etat.invalider()
        etat.choisir_ouvrage(next(o for o in etat.systeme.ouvrages if "voirie" in o.nom).id)
        return etat

    def test_reseau_nomme_la_pluie(self):
        from bassin.ui.vues.reseau import VueReseau
        from test_ui import PageFactice, textes
        contenu = " | ".join(t for c in VueReseau(PageFactice(), self._etat()).construire()
                             for t in textes(c))
        self.assertIn("49,7 m³ restitués sous la pluie critique de l'ouvrage minimal (4 h 15)",
                      contenu)

    def test_bassin_reel_nomme_la_pluie(self):
        from bassin.ui.vues.bassin import VueBassin
        from test_ui import PageFactice, textes
        vue = VueBassin(PageFactice(), self._etat())
        vue.afficher()
        contenu = " | ".join(textes(vue.corps))
        self.assertIn("51,5 m³ sous la pluie simulée (4 h 50)", contenu)


class TestProjetNeuf(unittest.TestCase):
    """Projet neuf : « sans objet : un ouvrage ne se vide pas » sonnait comme une
    erreur, et « Ouvrages projetés : aucun débordement » (en vert) comme un
    verdict favorable, alors que rien n'était encore encodé."""

    def _contenu(self, vue_cls):
        from bassin.ui.state import EtatApplication
        from test_ui import PageFactice, textes
        etat = EtatApplication()
        etat.systeme = reseau.systeme_neuf()
        etat.invalider()
        return " | ".join(t for c in vue_cls(PageFactice(), etat).construire() for t in textes(c))

    def test_accueil(self):
        from bassin.ui.vues.accueil import VueAccueil
        contenu = self._contenu(VueAccueil)
        self.assertNotIn("ne se vide pas", contenu)
        # 4.0.1 : un projet neuf dit quoi faire d'abord (les surfaces) plutôt
        # que de signaler l'absence d'exutoire d'un ouvrage encore vide.
        self.assertIn("encodez d'abord les surfaces", contenu)
        self.assertIn("Projet neuf", contenu)

    def test_reseau(self):
        from bassin.ui.vues.reseau import VueReseau
        contenu = self._contenu(VueReseau)
        self.assertNotIn("ne se vide pas", contenu)
        self.assertNotIn("aucun débordement", contenu)
        self.assertIn("Ouvrages projetés : aucun volume encodé", contenu)


class TestEnteteSurTelephone(unittest.TestCase):
    """À 360 px, l'en-tête alignait jusqu'à sept boutons : le titre de la page
    s'écrasait et « Nouveau projet » et « Thème clair / sombre » sortaient de
    l'écran. En mode compact, ils passent dans le menu « Plus d'actions »."""

    def _page(self, largeur):
        import flet as ft
        import main as application
        from test_ui import PageFactice, _rechercher
        page = PageFactice()
        page.width = largeur
        application.main(page)
        page.on_resized(None)
        boutons = {b.tooltip: b for b in _rechercher(page.controls[0], ft.IconButton)}
        menus = _rechercher(page.controls[0], ft.PopupMenuButton)
        self.page = page
        return boutons, menus

    def test_compact(self):
        boutons, menus = self._page(360)
        for nom in ("Nouveau projet", "Thème clair / sombre", "Charger un exemple (Ctrl+E)"):
            self.assertFalse(boutons[nom].visible, nom)
        plus = [m for m in menus if m.tooltip == "Plus d'actions"]
        self.assertTrue(plus and plus[0].visible)
        libelles = [i.text for i in plus[0].items]
        self.assertIn("Nouveau projet", libelles)
        self.assertIn("Thème clair / sombre", libelles)
        self.assertTrue(all(i.on_click for i in plus[0].items))
        self.assertTrue(any(i.text.startswith("À propos") for i in plus[0].items))
        for nom in ("Annuler (Ctrl+Z)", "Aide (F1)"):
            self.assertNotEqual(boutons[nom].visible, False, nom)
        # 4.0.1 : « Rétablir » passe dans le menu, pour que le titre de la
        # plaquette (« Dimensionnement ») s'écrive en entier.
        self.assertFalse(boutons["Rétablir (Ctrl+Y)"].visible)
        self.assertEqual(libelles[0], "Rétablir")
        # L'entête passe sur deux lignes courtes (commune et pluie, puis
        # l'ouvrage) au lieu d'une ligne coupée à « Bütgenbach · T =… ».
        import flet as ft
        from test_ui import _rechercher
        resumes = [t for t in _rechercher(self.page.controls[0], ft.Text)
                   if t.max_lines == 2 and t.size == 11]
        self.assertEqual(len(resumes), 1)
        self.assertIn("\n", resumes[0].value or "")

    def test_large(self):
        boutons, menus = self._page(1280)
        self.assertTrue(boutons["Thème clair / sombre"].visible)
        self.assertFalse(next(m for m in menus if m.tooltip == "Plus d'actions").visible)


class TestSaisieRobuste(unittest.TestCase):
    """Phase 2 : « 2 000 » collé depuis un tableur (espace insécable) était refusé ;
    « nan » était refusé avec un motif faux (« … (une surface ne peut pas être
    négative) ») ; « 2 000 m² » l'était sans dire quoi corriger."""

    def _saisir(self, texte):
        from test_saisie import _champ, _evt, _taper
        champ, projet = _champ(150.0, "surface_dispersion_m2")
        champ.on_focus(_evt(champ))
        champ.value = ""
        _taper(champ, texte)
        champ.on_blur(_evt(champ))
        return champ, projet["v"]

    def test_espace_insecable(self):
        champ, v = self._saisir("2 000")
        self.assertEqual(v, 2000.0)
        self.assertFalse(champ.error_text)

    def test_valeurs_non_finies(self):
        for texte in ("nan", "inf", "-inf", "1e400"):
            with self.subTest(texte=texte):
                champ, v = self._saisir(texte)
                self.assertEqual(v, 150.0)
                self.assertIn("saisissez un nombre", champ.error_text)
                self.assertNotIn("négative", champ.error_text)

    def test_unite_collee(self):
        from bassin.ui import theme
        champ, v = self._saisir("2 000 m²")
        self.assertEqual(v, 150.0)
        self.assertEqual(champ.error_text, theme.NOMBRE_INVALIDE)
        self.assertIn("sans unité", champ.error_text)


class TestFichiersAbimes(unittest.TestCase):
    """Phase 2 : un fichier tronqué, vide, binaire ou endommagé était refusé avec
    le texte brut de l'analyseur Python, en anglais."""

    def _refus(self, contenu, binaire=False):
        import tempfile
        from bassin.ui.state import EtatApplication
        chemin = os.path.join(tempfile.mkdtemp(), "p.hbp")
        with open(chemin, "wb" if binaire else "w") as fh:
            fh.write(contenu)
        with self.assertRaises(ValueError) as ctx:
            EtatApplication().importer_fichier(chemin)
        return str(ctx.exception)

    def test_messages_en_clair(self):
        import json
        from bassin.ui.state import EtatApplication
        e = EtatApplication()
        e.systeme = exemple.systeme_demonstration()
        texte = e.to_json(indente=True)
        cas = [(texte[: len(texte) // 2], False), ("", False),
               (b"\x89PNG\r\n\x1a\n\x00\xff\xfe", True),
               (json.dumps({"systeme": {"ouvrages": "abc"}}), False)]
        for contenu, binaire in cas:
            with self.subTest(contenu=contenu[:20]):
                message = self._refus(contenu, binaire)
                self.assertIn("HydroBassin", message)
                for technique in ("Error", "Unterminated", "Expecting", "codec", "line ",
                                  "dictionary"):
                    self.assertNotIn(technique, message)

    def test_aller_retour_au_chiffre_pres(self):
        import tempfile
        from bassin.ui.state import EtatApplication
        e = EtatApplication()
        e.systeme = exemple.systeme_demonstration()
        avant = [(f.nom, f.volume_minimal_m3, f.volume_requis_projete_m3)
                 for f in reseau.dimensionner(e.systeme)]
        chemin = e.exporter_vers(os.path.join(tempfile.mkdtemp(), "p.hbp"))
        e2 = EtatApplication()
        e2.importer_fichier(chemin)
        apres = [(f.nom, f.volume_minimal_m3, f.volume_requis_projete_m3)
                 for f in reseau.dimensionner(e2.systeme)]
        self.assertEqual(avant, apres)


class TestProjetVersion2(unittest.TestCase):
    """Un fichier réellement écrit par la version 2.0 (commit 289a3cf, projet de
    démonstration à bassin unique) se rouvre avec les mêmes résultats."""

    def test_reouverture(self):
        from bassin.ui.state import EtatApplication
        e = EtatApplication()
        e.importer_fichier(os.path.join(ICI, "donnees_projet_v2.json"))
        fiches = reseau.dimensionner(e.systeme)
        self.assertEqual(len(fiches), 1)
        self.assertAlmostEqual(fiches[0].volume_minimal_m3, 66.314, places=3)
        self.assertEqual(fiches[0].resultat.duree_critique_min, 230.0)
        self.assertEqual(e.systeme.anomalies(), [])


class TestEchecDeGeneration(unittest.TestCase):
    """Un rapport resté ouvert dans Word (Windows) faisait afficher
    « PDF : PermissionError — [Errno 13] Permission denied »."""

    def test_motifs_en_clair(self):
        import errno
        from bassin.ui.vues.rapport import motif_d_echec
        m = motif_d_echec(PermissionError(errno.EACCES, "Permission denied", "r.docx"))
        self.assertIn("ouvert dans une autre application", m)
        self.assertNotIn("Errno", m)
        self.assertIn("espace disque", motif_d_echec(OSError(errno.ENOSPC, "No space left")))
        self.assertIn("disque plein", motif_d_echec(OSError("disque plein")))
