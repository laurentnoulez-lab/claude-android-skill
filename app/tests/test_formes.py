"""Formes de bassin versant (isochrones) et équations de Q(t) par morceaux.

Référence indépendante : le bassin versant est découpé en bandes fines en
travers de son axe ; chaque bande, de largeur variant linéairement de b₀ à
l'exutoire à b₁ à l'amont, envoie sa part de pluie après un trajet à vitesse
uniforme (t_c pour l'extrémité amont). La somme des bandes donne Q(t) sans
rien emprunter au moteur.
"""

import math
import random
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))
sys.path.insert(0, str(Path(__file__).resolve().parent))

from bassin.core import concentration as c, exemple, hydrogrammes as hg, reseau  # noqa: E402
from bassin.core.model import SurfaceIncidente  # noqa: E402


def _q_bandes(b0, b1, tc, r, D, t, n=4000):
    """Q(t)/Q₀ par sommation de bandes : la méthode des isochrones à la main."""
    aires = [b0 + (b1 - b0) * (j + 0.5) / n for j in range(n)]
    total = sum(aires)
    q = 0.0
    for j, a in enumerate(aires):
        trajet = tc * (j + 0.5) / n
        if 0.0 <= t - r - trajet < D:
            q += a
    return q / total


def _spec(rho, tc=30.0, r=0.0, loi=c.LOI_TRAPEZE, aire=10000.0):
    return c.Ruissellement("BV", aire, loi=loi, tc_min=tc, retard_min=r, rho=rho)


class TestIsochrones(unittest.TestCase):
    def test_trapezes_contre_sommation_de_bandes(self):
        h = 30.0
        for b0, b1 in ((1, 1), (0, 1), (1, 0), (50, 150), (150, 50), (20, 400)):
            rho = c.rho_trapeze(b0, b1)
            for D in (10.0, 30.0, 75.0):
                spec = _spec(rho, tc=30.0, r=7.0)
                q0 = h * 10000.0 / (60.0 * D)
                for t in (3.0, 9.0, 15.0, 22.0, 31.0, 37.0, 45.0, 60.0, 80.0, 100.0, 120.0):
                    with self.subTest(b0=b0, b1=b1, D=D, t=t):
                        attendu = _q_bandes(b0, b1, 30.0, 7.0, D, t)
                        self.assertAlmostEqual(spec.debit_ls(h, D, t) / q0, attendu, delta=2e-3)

    def test_cas_particuliers_au_bit_pres(self):
        """Le trapèze retrouve exactement les lois du cours."""
        for loi, (b0, b1) in ((c.LOI_LINEAIRE, (80, 80)), (c.LOI_PARABOLIQUE, (0, 120)),
                              (c.LOI_RETRECISSEMENT, (120, 0))):
            ref = c.Ruissellement("BV", 8000.0, k=0.9, loi=loi, tc_min=25.0, retard_min=4.0,
                                  rho=c.RHO_LOIS[loi])
            trap = ref._replace(loi=c.LOI_TRAPEZE, rho=c.rho_trapeze(b0, b1))
            for D in (10.0, 25.0, 90.0):
                with self.subTest(loi=loi, D=D):
                    self.assertEqual(c.hydrogramme(ref, 20.0, D).segments,
                                     c.hydrogramme(trap, 20.0, D).segments)

    def test_volume_conserve(self):
        for rho in (0.0, 0.2, 0.5, 0.8, 1.0):
            for D in (5.0, 30.0, 200.0):
                spec = _spec(rho, tc=40.0, r=5.0)._replace(k=0.85)
                with self.subTest(rho=rho, D=D):
                    v = c.hydrogramme(spec, 25.0, D).volume_m3
                    k = 0.85 if D <= 60.0 else 1.0          # k limité aux pluies ≤ 60 min
                    self.assertAlmostEqual(v, k * 25.0 * 10000.0 / 1000.0, places=6)
                    pts = spec.courbe(25.0, D, 400)
                    aire = sum((t1 - t0) * (y0 + y1) / 2 for (t0, y0), (t1, y1)
                               in zip(pts, pts[1:])) * 60.0 / 1000.0
                    self.assertAlmostEqual(aire, v, delta=v * 1e-4)

    def test_loi_monotone_et_bornee(self):
        for rho in (0.0, 0.1, 0.5, 0.9, 1.0):
            valeurs = [c.fraction_contributive(c.LOI_TRAPEZE, tau, 30.0, rho)
                       for tau in range(0, 31)]
            self.assertEqual(valeurs[0], 0.0)
            self.assertAlmostEqual(valeurs[-1], 1.0, places=12)
            self.assertTrue(all(b >= a for a, b in zip(valeurs, valeurs[1:])))


class TestNotations(unittest.TestCase):
    """Chaque terme des équations est expliqué — a(u), u, d… — et l'explication
    suit le bassin versant : sa forme, son décalage."""

    def _versant(self, loi, retard=0.0):
        s = exemple.systeme_demonstration()
        bv = s.bassins_versants[0]
        bv.loi_concentration, bv.tc_min = loi, 30.0
        if loi == c.LOI_TRAPEZE:
            bv.largeur_exutoire_m, bv.largeur_amont_m, bv.longueur_bv_m = 10.0, 30.0, 100.0
        bv.retard_actif, bv.retard_min = retard > 0, retard
        s.synchroniser()
        return bv

    def test_chaque_terme_est_defini(self):
        communs = ["t", "D", "h(D)", "i(D)", "S_active", "k", "Q₀", "Q(t)"]
        concentration_ = ["t_c", "u = ", "a(u)", "d = D / t_c", "a(u) − a(u − d)", "Phases"]
        for loi in (c.LOI_AUCUNE, c.LOI_LINEAIRE, c.LOI_PARABOLIQUE, c.LOI_RETRECISSEMENT,
                    c.LOI_TRAPEZE):
            for retard in (0.0, 10.0):
                eq = c.equations(self._versant(loi, retard))
                symboles = [sym for sym, _ in eq.notations]
                attendus = (communs + (["r"] if retard else [])
                            + (concentration_ if loi != c.LOI_AUCUNE else [])
                            + (["ρ = b₀ / (b₀ + b₁)"] if loi == c.LOI_TRAPEZE else []))
                for terme in attendus:
                    self.assertTrue(any(sym.startswith(terme) for sym in symboles),
                                    f"{loi}, r = {retard} : « {terme} » non défini")
                if not retard:
                    self.assertNotIn("r", symboles)
                if loi == c.LOI_AUCUNE:
                    self.assertFalse(any(sym.startswith("a(u)") for sym in symboles))
                for _, sens in eq.notations:
                    self.assertGreater(len(sens), 15)

    def test_u_et_a_selon_le_bassin_versant(self):
        sens = dict(c.equations(self._versant(c.LOI_PARABOLIQUE, 8.0)).notations)
        self.assertIn("u = (t − r) / t_c", sens)
        self.assertIn("a(u) = u²", sens["a(u)"])
        self.assertIn("s'élargit vers l'amont", sens["a(u)"])
        self.assertIn("t − r − D et t − r", sens["a(u) − a(u − d)"])
        sens = dict(c.equations(self._versant(c.LOI_LINEAIRE)).notations)
        self.assertIn("u = t / t_c", sens)
        self.assertIn("a(u) = u :", sens["a(u)"])
        self.assertIn("t − D et t", sens["a(u) − a(u − d)"])
        sens = dict(c.equations(self._versant(c.LOI_RETRECISSEMENT)).notations)
        self.assertIn("a(u) = 2u − u²", sens["a(u)"])

    def test_liste_complete_pour_les_rapports(self):
        symboles = [sym for sym, _ in c.notations()]
        for terme in ("r", "t_c", "u = (t − r) / t_c", "a(u)", "ρ = b₀ / (b₀ + b₁)",
                      "d = D / t_c"):
            self.assertIn(terme, symboles)
        sens = dict(c.notations())
        # Sans bassin versant, les trois formes usuelles sont données.
        for forme in ("a = u pour", "a = u² s'il", "a = 2u − u² s'il"):
            self.assertIn(forme, sens["a(u)"])

    def test_ecran_des_equations(self):
        import flet as ft
        from bassin.ui.vues.versants import VueVersants
        from test_ui import _rechercher

        bloc = VueVersants._bloc_equations(self._versant(c.LOI_PARABOLIQUE, 8.0))
        textes = [t.value for t in _rechercher(bloc, ft.Text) if t.value]
        self.assertIn("Ce que désignent les termes", textes)
        spans = [sp.text for t in _rechercher(bloc, ft.Text) for sp in (t.spans or [])]
        for terme in ("a(u)", "u = (t − r) / t_c", "d = D / t_c", "r"):
            self.assertIn(terme, spans)
        # Les termes viennent avant les formules qu'ils expliquent.
        self.assertLess(textes.index("Ce que désignent les termes"),
                        textes.index("Avec les valeurs de ce bassin versant"))


class TestEquations(unittest.TestCase):
    """Les phases annoncées sont bien Q(t), et la pointe est bien le maximum."""

    def _phases(self, rho, tc, r, D, t):
        """Q/Q₀ selon les phases de l'écran, recodées ici."""
        a = lambda u: 0.0 if u <= 0 else 1.0 if u >= 1 else 2 * rho * u + (1 - 2 * rho) * u * u
        u = (t - r) / tc
        if t <= r:
            return 0.0
        if D > tc:
            if t <= r + tc:
                return a(u)
            if t <= r + D:
                return 1.0
            if t <= r + D + tc:
                return 1.0 - a((t - r - D) / tc)
            return 0.0
        d = D / tc
        if t <= r + D:
            return a(u)
        if t <= r + tc:
            return d * (2 * rho + (1 - 2 * rho) * (2 * u - d))
        if t <= r + tc + D:
            return 1.0 - a((t - r - D) / tc)
        return 0.0

    def test_phases_contre_moteur(self):
        alea = random.Random(7)
        for _ in range(300):
            rho, tc = alea.choice((0.0, 0.5, 1.0, alea.random())), alea.uniform(5, 90)
            r, D = alea.choice((0.0, alea.uniform(0, 30))), alea.uniform(2, 200)
            spec = _spec(rho, tc=tc, r=r)
            q0 = 20.0 * 10000.0 / (60.0 * D)
            for _ in range(20):
                t = alea.uniform(0, r + D + tc + 10)
                self.assertAlmostEqual(spec.debit_ls(20.0, D, t) / q0,
                                       self._phases(rho, tc, r, D, t), delta=1e-9)

    def test_pointe_d_une_pluie_courte(self):
        for rho in (0.0, 0.25, 0.5, 0.75, 1.0):
            for d in (0.1, 0.4, 0.7, 1.0, 1.5):
                spec = _spec(rho, tc=40.0, r=3.0)
                D = d * 40.0
                q0 = 20.0 * 10000.0 / (60.0 * D)
                fin = max(spec.debit_ls(20.0, D, 3.0 + 40.0 * 2.6 * i / 20000)
                          for i in range(20001))
                with self.subTest(rho=rho, d=d):
                    self.assertAlmostEqual(c.pointe_relative(rho, d), fin / q0, delta=2e-4)
                    # La courbe tracée contient la pointe exacte.
                    pts = spec.courbe(20.0, D)
                    self.assertAlmostEqual(max(y for _, y in pts) / q0,
                                           c.pointe_relative(rho, d), places=9)

    def test_textes_des_equations(self):
        s = exemple.systeme_demonstration()
        bv = s.bassins_versants[0]
        bv.loi_concentration, bv.tc_min = c.LOI_RETRECISSEMENT, 30.0
        bv.retard_actif, bv.retard_min = True, 10.0
        s.synchroniser()
        eq = c.equations(bv)
        tout = "\n".join(eq.donnees + [" ".join(p) for _, ph, _ in eq.cas for p in ph]
                         + [n for _, _, ns in eq.cas for n in ns] + eq.notes)
        self.assertIn("a(u) = 2u − u²", tout)
        self.assertIn("t_c = 30,0 min", tout)
        self.assertIn("10,0 ≤ t ≤ 40,0 montée Q = Q₀ · a((t − 10,0) / 30,0)", tout)
        self.assertIn("40,0 ≤ t ≤ 10,0 + D palier Q = Q₀", tout)
        self.assertIn("Q = Q₀ · [1 − a((t − 10,0 − D) / 30,0)]", tout)
        self.assertIn("Pointe : Q₀ · a(d) = Q₀ · [2d − d²], atteinte à t = 10,0 + D min.", tout)
        self.assertIn("Q = Q₀ · d · (2 − 2u + d) (décroissant)", tout)
        # Sans loi : un bloc.
        bv.loi_concentration = c.LOI_AUCUNE
        eq = c.equations(bv)
        self.assertEqual(len(eq.cas), 1)
        self.assertIn("Q = Q₀", [p[2] for p in eq.cas[0][1]])

    def test_expressions_de_a(self):
        self.assertEqual(c.expression_a(0.5), "a(u) = u")
        self.assertEqual(c.expression_a(0.0), "a(u) = u²")
        self.assertEqual(c.expression_a(1.0), "a(u) = 2u − u²")
        self.assertEqual(c.expression_a(0.25), "a(u) = 0,500·u + 0,500·u²")
        self.assertEqual(c.expression_a(0.75), "a(u) = 1,500·u − 0,500·u²")


class TestTrapezeDansLeProjet(unittest.TestCase):
    def setUp(self):
        self.s = reseau.systeme_neuf()
        self.bv = self.s.bassins_versants[0]
        for x in self.bv.surfaces:
            x.aire_m2 = 0.0
        self.bv.surfaces.append(SurfaceIncidente("voirie", 0.9, 20000.0))
        self.bv.loi_concentration, self.bv.tc_min = c.LOI_TRAPEZE, 30.0
        self.s.synchroniser()

    def test_sans_largeurs_le_rectangle_et_un_avertissement(self):
        self.assertEqual(self.bv.rho_forme, 0.5)
        self.assertTrue(any("sans largeurs" in m for m in c.avertissements(self.bv)))

    def test_controle_de_surface(self):
        self.bv.largeur_exutoire_m, self.bv.largeur_amont_m = 50.0, 150.0
        self.bv.longueur_bv_m = 200.0                       # 20 000 m² : cohérent
        self.assertEqual(c.avertissements(self.bv), [])
        self.assertAlmostEqual(self.bv.rho_forme, 0.25)
        self.bv.longueur_bv_m = 300.0                       # 30 000 m² : +50 %
        messages = c.avertissements(self.bv)
        self.assertTrue(any("+50 %" in m for m in messages), messages)
        self.assertTrue(any("b₀ = 50 m" in ligne for ligne in c.details(self.bv)))

    def test_enregistre_et_relu(self):
        self.bv.largeur_exutoire_m, self.bv.largeur_amont_m = 40.0, 10.0
        self.bv.longueur_bv_m = 800.0
        relu = reseau.Systeme.from_dict(self.s.to_dict()).bassins_versants[0]
        self.assertEqual((relu.loi_concentration, relu.largeur_exutoire_m,
                          relu.largeur_amont_m, relu.longueur_bv_m),
                         (c.LOI_TRAPEZE, 40.0, 10.0, 800.0))
        self.assertAlmostEqual(relu.rho_forme, 0.8)

    def test_courbe_affichee_exacte(self):
        self.bv.largeur_exutoire_m, self.bv.largeur_amont_m = 30.0, 90.0
        self.s.synchroniser()
        courbe = hg.versant(self.s, self.bv.id, [15.0]).courbes[hg.DEBIT][0]
        q0 = courbe.hauteur_mm * self.bv.aire_ponderee_m2 / (60.0 * 15.0)
        self.assertAlmostEqual(courbe.maximum, q0 * c.pointe_relative(0.25, 0.5), places=9)
        self.assertAlmostEqual(courbe.instant_du_maximum_min, 30.0, places=9)


class TestPointeDeProjet(unittest.TestCase):
    """Débit de pointe maximal d'un grand bassin versant et pluie qui le produit.

    Référence : balayage écrit ici, au même dixième de minute, avec la pluie
    de Montana recopiée de la fiche GTI (Bütgenbach, T = 25 ans) et la loi
    a(u) recodée — rien n'est emprunté au moteur.
    """

    def setUp(self):
        from test_audit_ingenieur import hauteur

        self.h = lambda d: hauteur("63013", 25, d)
        self.s = reseau.systeme_neuf()
        self.bv = self.s.bassins_versants[0]
        for x in self.bv.surfaces:
            x.aire_m2 = 0.0
        self.bv.surfaces.append(SurfaceIncidente("voirie", 0.9, 20000.0))   # 18 000 m²

    def _reference(self, rho, tc, k=1.0, dk=60.0):
        a = lambda u: 0.0 if u <= 0 else 1.0 if u >= 1 else 2 * rho * u + (1 - 2 * rho) * u * u
        meilleur = (-1.0, 0.0)
        for i in range(int((max(tc, dk) + 60 - 10) * 10) + 1):
            d = round(10 + i / 10, 1)
            p = 1.0 if d >= tc else max(a(d / tc), 1 - a(1 - d / tc))
            q = (k if d <= dk else 1.0) * self.h(d) * 18000.0 / (60 * d) * p
            if q > meilleur[0] * (1 + 1e-12):
                meilleur = (q, d)
        return meilleur

    def _pointe(self, loi, tc, retard=0.0):
        self.bv.loi_concentration, self.bv.tc_min = loi, tc
        self.bv.retard_actif, self.bv.retard_min = retard > 0, retard
        self.s.synchroniser()
        return hg.pointe_versant(self.s, self.bv.id)

    def test_rectangle_pluie_de_duree_tc(self):
        for tc in (15.0, 25.0, 47.5, 90.0):
            p = self._pointe(c.LOI_LINEAIRE, tc, retard=12.0)
            with self.subTest(tc=tc):
                self.assertAlmostEqual(p.duree_min, tc, places=9)
                self.assertAlmostEqual(p.debit_ls, self.h(tc) * 18000.0 / (60 * tc), places=9)
                self.assertEqual(p.rapport, 1.0)

    def test_triangles_contre_balayage_et_formule_fermee(self):
        for loi, rho in ((c.LOI_PARABOLIQUE, 0.0), (c.LOI_RETRECISSEMENT, 1.0)):
            p = self._pointe(loi, 120.0)
            q, d = self._reference(rho, 120.0)
            with self.subTest(loi=loi):
                self.assertAlmostEqual(p.debit_ls, q, places=9)
                self.assertAlmostEqual(p.duree_min, d, places=9)
                # Montana, plage 25 → 6000 min : i ∝ D^-b. Triangle :
                # Q ∝ h(D)·(2 − d)/t_c, maximum pour d = 2(1 − b)/(2 − b).
                b = -(math.log(self.h(60) / 60) - math.log(self.h(30) / 30)) / math.log(2)
                self.assertAlmostEqual(p.duree_min / 120.0, 2 * (1 - b) / (2 - b), delta=0.001)
                self.assertLess(p.duree_min, 120.0)

    def test_trapeze_k_et_borne(self):
        self.bv.largeur_exutoire_m, self.bv.largeur_amont_m = 30.0, 90.0
        self.bv.k_actif, self.bv.k_mode = True, "manuel"
        self.bv.k_manuel, self.bv.k_duree_max_min = 0.8, 40.0
        p = self._pointe(c.LOI_TRAPEZE, 30.0)
        q, d = self._reference(0.25, 30.0, k=0.8, dk=40.0)
        self.assertAlmostEqual(p.debit_ls, q, places=9)
        self.assertAlmostEqual(p.duree_min, d, places=9)
        self.bv.k_actif = False
        p = self._pointe(c.LOI_LINEAIRE, 6.0)
        self.assertTrue(p.a_la_borne)
        self.assertEqual(p.duree_min, 10.0)

    def test_sans_temps_de_concentration(self):
        self.assertIsNone(self._pointe(c.LOI_AUCUNE, 0.0, retard=10.0))

    def test_libelles_au_dixieme(self):
        self.assertEqual(hg.libelle_duree_precise(18.3), "18,3 min")
        self.assertEqual(hg.libelle_duree_precise(25.0), "25 min")
        self.assertEqual(hg.libelle_duree_precise(75.3), "1 h 15,3")
        self.assertEqual(hg.libelle_duree_precise(120.0), "2 h")


class TestFenetrePointe(unittest.TestCase):
    def test_la_fenetre_du_bassin_versant_annonce_la_pointe(self):
        from test_ui import PageFactice, textes
        from bassin.ui.state import EtatApplication
        from bassin.ui.composants import hydrogrammes as fen

        etat = EtatApplication()
        etat.systeme = exemple.systeme_demonstration()
        bv = etat.systeme.bassins_versants[0]
        bv.loi_concentration, bv.tc_min = c.LOI_PARABOLIQUE, 25.0
        etat.systeme.synchroniser()
        etat.invalider()
        f = fen.FenetreHydrogrammes(PageFactice(), etat, hg.cle_versant(bv.id))
        lus = textes(f.construire().content)
        p = hg.pointe_versant(etat.systeme, bv.id)
        self.assertIn(p.duree_min, f.cochees)
        self.assertTrue(any(t.endswith("· pointe max") for t in lus), lus)
        self.assertTrue(any("plus courte que t_c" in t for t in lus))
        # La courbe de cette pluie culmine bien au débit annoncé.
        courbe = next(x for x in f.courbes() if x.duree_min == p.duree_min)
        self.assertAlmostEqual(courbe.maximum, p.debit_ls, places=6)
        # Sans t_c : pas de maximum, une explication.
        autre = etat.systeme.bassins_versants[1]
        f = fen.FenetreHydrogrammes(PageFactice(), etat, hg.cle_versant(autre.id))
        lus = textes(f.construire().content)
        self.assertTrue(any("Sans temps de concentration" in t for t in lus))


class TestPanneau(unittest.TestCase):
    """Le volet se reconstruit seul, montre le trapèze et ses équations."""

    def setUp(self):
        from bassin.ui.state import EtatApplication

        self.etat = EtatApplication()
        self.etat.systeme = exemple.systeme_demonstration()
        self.bv = self.etat.systeme.bassins_versants[0]
        self.bv.loi_concentration, self.bv.tc_min = c.LOI_TRAPEZE, 20.0
        self.bv.largeur_exutoire_m, self.bv.largeur_amont_m = 10.0, 30.0
        self.etat.systeme.synchroniser()
        self.etat.invalider()

    def _vue(self):
        from test_ui import PageFactice
        from bassin.ui.vues.versants import VueVersants

        vue = VueVersants(PageFactice(), self.etat)
        vue._ouvert = self.bv.id
        vue.afficher()
        return vue

    def test_trapeze_et_equations(self):
        from test_ui import textes

        vue = self._vue()
        lus = textes(vue.corps)
        self.assertTrue(any("ρ = b₀ / (b₀ + b₁) = 0,250" in t for t in lus), lus)
        self.assertFalse(any("Pluie plus longue que t_c" in t for t in lus))
        vue._equations.add(self.bv.id)
        vue.rafraichir()
        lus = textes(vue.corps)
        self.assertTrue(any("Pluie plus longue que t_c (D > 20,0 min)" in t for t in lus))
        self.assertTrue(any("Pluie au plus égale à t_c (D ≤ 20,0 min)" in t for t in lus))

    def test_reconstruction_partielle_sans_fuite(self):
        import flet as ft

        vue = self._vue()

        def interrupteurs(controle, trouves):
            if isinstance(controle, ft.Switch):
                trouves.append(controle)
            for attribut in ("controls", "content"):
                v = getattr(controle, attribut, None)
                for enfant in (v if isinstance(v, list) else [v] if v is not None else []):
                    if hasattr(enfant, "__dict__"):
                        interrupteurs(enfant, trouves)
            return trouves

        def basculer_k():
            sw = next(x for x in interrupteurs(vue.corps, [])
                      if "inégale répartition" in (x.label or ""))
            sw.on_change(type("E", (), {"control": type("C", (), {"value": not sw.value})()})())

        corps_avant = vue.corps.controls
        basculer_k()
        self.assertTrue(self.bv.k_actif)
        # Seul le volet a changé : l'écran n'a pas été reconstruit.
        self.assertIs(vue.corps.controls, corps_avant)
        n = len(vue._derives), len(vue._blocs)
        for _ in range(4):
            basculer_k()
            basculer_k()
        self.assertEqual((len(vue._derives), len(vue._blocs)), n)


if __name__ == "__main__":
    unittest.main()
