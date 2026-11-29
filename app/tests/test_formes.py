"""Formes de bassin versant (isochrones) et équations de Q(t) par morceaux.

Référence indépendante : le bassin versant est découpé en bandes fines en
travers de son axe ; chaque bande, de largeur variant linéairement de b₀ à
l'exutoire à b₁ à l'amont, envoie sa part de pluie après un trajet à vitesse
uniforme (t_c pour l'extrémité amont). La somme des bandes donne Q(t) sans
rien emprunter au moteur.
"""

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
