"""Audit n° 5 : grands bassins versants contre le cours ISILL et le mémento ASTEE 2017.

Les valeurs attendues viennent des documents eux-mêmes ou d'un calcul écrit
ici : coefficients de Montana recopiés de la fiche GTI, formules fermées du
mémento, tableaux du cours, intégrateur pas à pas indépendant.

Sources :
* ISILL, « Deuxième partie — Le dimensionnement des collecteurs d'eaux
  pluviales » : §5 et tableau p. 2.16 (k de Caquot, Koch-Grisollet, Gaudin,
  Frühling), p. 2.23 (coefficients de ruissellement) ;
* ISILL, « Vitesses moyennes d'écoulement » : §8.3 à §8.6 (bassin uniforme,
  hydrogrammes, réseau de bassins secondaires) ;
* ASTEE, Mémento technique 2017 : §III.6 (méthode des pluies, éq. 9 à 16),
  §III.7.1 (temps de concentration, formule rationnelle, domaine d'emploi).
"""

import math
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))
sys.path.insert(0, str(Path(__file__).resolve().parent))

from bassin.core import concentration as c, hydro, hydrogrammes as hg, reseau  # noqa: E402
from bassin.core.model import SCENARIO_TEMPORISATION, SurfaceIncidente  # noqa: E402
from test_audit_ingenieur import MONTANA, hauteur  # noqa: E402

NAMUR = "92094"


def _systeme(surfaces, q_aj, ins="63013", t=25):
    s = reseau.systeme_neuf()
    s.commune_ins, s.periode_retour = ins, t
    bv = s.bassins_versants[0]
    for x in bv.surfaces:
        x.aire_m2 = 0.0
    for lib, coef, aire in surfaces:
        bv.surfaces.append(SurfaceIncidente(lib, coef, aire))
    s.synchroniser()
    o = s.ouvrages[0]
    o.scenario = SCENARIO_TEMPORISATION
    o.etude.surface_infiltration_m2 = 0.0
    o.etude.fixer_ajutage_absolu(q_aj)
    s.synchroniser()
    return s, bv, o


class TestMementoAstee(unittest.TestCase):
    def test_exemple_de_la_formule_rationnelle(self):
        """§III.7.1.3.1 : Cr = 0,4 ; i = 95 mm/h ; S = 5 ha → 528 l/s."""
        spec = c.Ruissellement("BV", 0.4 * 50000.0)
        self.assertAlmostEqual(spec.debit_ls(95.0, 60.0, 5.0), 528.0, delta=0.5)

    def test_methode_des_pluies_forme_fermee(self):
        """§III.6, éq. 13 et 14 : Tm et Vm d'un débit de fuite constant, et
        Tv_min = Vm/Qf (éq. 15) pour la vidange après la pluie."""
        a1, b1, a2, b2, a3, b3 = MONTANA[(NAMUR, 25)]
        a = a2 / 60.0                            # He = a·d^(1−b) [mm], d en min
        A, Ca, Qf = 4.0, 0.8, 40.0
        Tm = (0.06 * Qf / (10 * Ca * A * a * (1 - b2))) ** (-1 / b2)
        Vm = 0.06 * b2 / (1 - b2) * Tm * Qf
        self.assertTrue(25 <= Tm <= 6000)        # une seule plage de Montana
        _, _, o = _systeme([("voirie", 0.8, 40000.0)], Qf, NAMUR)
        r = hydro.dimensionner(o.etude, SCENARIO_TEMPORISATION)
        self.assertAlmostEqual(r.volume_m3, Vm, delta=Vm * 1e-4)
        self.assertAlmostEqual(r.duree_critique_min, Tm, delta=5.0)      # grille de 5 min
        self.assertAlmostEqual(r.temps_vidange_h, Vm / (0.06 * Qf) / 60.0, delta=0.01)

    def test_duree_critique_au_dela_de_24_h(self):
        """§III.6 : au-delà de 24 h, la méthode peut sous-dimensionner."""
        _, _, o = _systeme([("voirie", 0.9, 20000.0)], 0.5)
        r = hydro.dimensionner(o.etude, SCENARIO_TEMPORISATION)
        self.assertGreater(r.duree_critique_min, 1440)
        self.assertTrue(any("ASTEE" in m and "20 %" in m for m in r.messages))
        _, _, o = _systeme([("voirie", 0.9, 20000.0)], 10.0)
        r = hydro.dimensionner(o.etude, SCENARIO_TEMPORISATION)
        self.assertFalse(any("ASTEE" in m for m in r.messages))

    def test_domaine_de_la_formule_rationnelle(self):
        """§III.7.1.3.1 : « quelques dizaines d'hectares »."""
        s, bv, _ = _systeme([("prairies", 0.2, 600000.0)], 100.0)
        messages = c.avertissements(bv)
        self.assertTrue(any("ASTEE" in m and "60 ha" in m for m in messages), messages)
        self.assertTrue(any(m.startswith("Le bassin versant") or "ASTEE" in m
                            for m in s.anomalies()))
        s, bv, _ = _systeme([("prairies", 0.2, 400000.0)], 100.0)
        self.assertFalse(any("ASTEE" in m for m in c.avertissements(bv)))


class TestCoursIsill(unittest.TestCase):
    def test_tableau_de_gaudin(self):
        """p. 2.16 : la formule S^-0,0625 et le tableau du cours (arrondis à
        0,01 près, sauf 2 ha : 0,97 au tableau pour 0,958 calculé)."""
        tableau = {1: 1.0, 3: 0.93, 4: 0.92, 5: 0.90, 6: 0.89, 7: 0.88, 8: 0.88, 9: 0.87,
                   10: 0.86, 12: 0.85, 14: 0.85, 16: 0.84, 18: 0.83, 20: 0.83, 25: 0.82,
                   30: 0.81, 40: 0.79, 50: 0.78}
        for ha, k in tableau.items():
            with self.subTest(ha=ha):
                self.assertAlmostEqual(c.k_gaudin(ha * 1e4), k, delta=0.0065)
        self.assertAlmostEqual(c.k_gaudin(2e4), 2 ** -0.0625, places=12)

    def test_tableau_de_fruhling(self):
        """p. 2.16 : bassin ramassé (1) et allongé, largeur L/2 à L/10 (2) à (6)."""
        tableau = {1: (0.95, 0.95, 0.95, 0.94, 0.93, 0.92),
                   10: (0.91, 0.91, 0.90, 0.89, 0.89, 0.87),
                   30: (0.87, 0.88, 0.87, 0.86, 0.85, 0.82),
                   50: (0.86, 0.86, 0.85, 0.84, 0.83, 0.80)}
        for ha, valeurs in tableau.items():
            s = ha * 1e4
            longueurs = [math.sqrt(s)] + [math.sqrt(n * s) for n in (2, 3, 4, 5, 10)]
            for colonne, (L, k) in enumerate(zip(longueurs, valeurs), start=1):
                with self.subTest(ha=ha, colonne=colonne):
                    self.assertAlmostEqual(c.k_fruhling(L, s), k, delta=0.015)
        # Borne de M. Nonclercq : 0,75 ≤ k ≤ 1.
        k, brut, allonge, borne = c.k_fruhling_detail(20000.0, 2e7)
        self.assertTrue(allonge and borne)
        self.assertLess(brut, 0.75)
        self.assertEqual(k, 0.75)

    def test_hydrogramme_d_un_bassin_uniforme(self):
        """§8.3 à §8.5 : Qmax = i·k·S·C·min(tp, tc)/tc, base tp + tc, et la pluie
        de débit maximal dure tc (aussi ASTEE, fig. 19)."""
        s, bv, _ = _systeme([("prairies", 0.5, 300000.0)], 150.0)
        bv.k_actif, bv.k_duree_max_min = True, 120.0
        bv.loi_concentration, bv.tc_min = "lineaire", 40.0
        s.synchroniser()
        k = 30 ** -0.0625
        for D in (20.0, 40.0, 90.0):
            i_ls_ha = hauteur("63013", 25, D) / D * 10000.0 / 60.0
            courbe = hg.versant(s, bv.id, [D]).courbes[hg.DEBIT][0]
            with self.subTest(D=D):
                self.assertAlmostEqual(courbe.maximum,
                                       i_ls_ha * k * 30.0 * 0.5 * min(D, 40.0) / 40.0,
                                       places=6)
                pts = courbe.points
                pos = [j for j, (_, y) in enumerate(pts) if y > 1e-9]
                self.assertAlmostEqual(pts[pos[-1] + 1][0] - pts[pos[0] - 1][0], D + 40.0,
                                       places=6)
        self.assertEqual(hg.pointe_versant(s, bv.id).duree_min, 40.0)

    def test_reseau_de_bassins_secondaires(self):
        """§8.6 : diagrammes juxtaposés, décalés du temps d'écoulement dans le
        collecteur ; le maximum maximorum n'est pas forcément pour le t_c total."""
        s = reseau.systeme_neuf()
        defs = [("I", 80000.0, 0.6, 20.0, 30.0), ("II", 50000.0, 0.7, 15.0, 30.0),
                ("III", 120000.0, 0.4, 25.0, 0.0)]
        s.bassins_versants = []
        for nom, aire, coef, tc, r in defs:
            b = reseau.BassinVersant(id=nom, nom=nom,
                                     surfaces=[SurfaceIncidente("x", coef, aire)],
                                     bassin_id=reseau.VERS_EXUTOIRE)
            b.loi_concentration, b.tc_min = "lineaire", tc
            b.retard_actif, b.retard_min = r > 0, r
            s.bassins_versants.append(b)
        s.ouvrages = []
        s.synchroniser()

        def q(D, t):
            total = 0.0
            for _, aire, coef, tc, r in defs:
                q0 = hauteur("63013", 25, D) * aire * coef / (60 * D)
                u = lambda x: 0.0 if x <= 0 else min(x / tc, 1.0)  # noqa: E731
                total += q0 * (u(t - r) - u(t - r - D))
            return total

        for D in (15.0, 30.0, 60.0):
            attendu = max(q(D, j * 0.01) for j in range(int((D + 70) * 100)))
            self.assertAlmostEqual(hg.exutoire(s, [D]).courbes[hg.DEBIT][0].maximum, attendu,
                                   delta=attendu * 5e-4)
        q_app, d_app = hg.pointe_exutoire(s)
        meilleur = max((max(q(d / 2, j * 0.05) for j in range(int((d / 2 + 70) * 20))), d / 2)
                       for d in range(20, 241))
        self.assertAlmostEqual(q_app, meilleur[0], delta=meilleur[0] * 1e-3)
        self.assertLess(d_app, max(r + tc for *_, tc, r in defs))

    def test_k_sur_tout_le_bassin_draine(self):
        """§8.6 : « K : coefficient d'inégale répartition spatiale de pluie
        correspondant à l'ensemble du bassin »."""
        s = reseau.systeme_neuf()
        amont = s.ouvrages[0]
        aval = reseau.ouvrage_neuf(s, "aval")
        s.ouvrages.append(aval)
        amont.aval_id = aval.id
        s.bassins_versants = [
            reseau.BassinVersant(id="a", nom="a", bassin_id=amont.id,
                                 surfaces=[SurfaceIncidente("x", 0.5, 60000.0)]),
            reseau.BassinVersant(id="b", nom="b", bassin_id=aval.id,
                                 surfaces=[SurfaceIncidente("x", 0.5, 40000.0)]),
            reseau.BassinVersant(id="c", nom="c", bassin_id=aval.id,
                                 surfaces=[SurfaceIncidente("x", 0.5, 20000.0)]),
            reseau.BassinVersant(id="d", nom="d", bassin_id=reseau.VERS_EXUTOIRE,
                                 surfaces=[SurfaceIncidente("x", 0.5, 30000.0)]),
        ]
        for bv in s.bassins_versants:
            bv.k_actif, bv.k_mode = True, c.K_GAUDIN_RESEAU
        s.synchroniser()
        k = {bv.id: bv.k_applique for bv in s.bassins_versants}
        self.assertAlmostEqual(k["a"], 6 ** -0.0625, places=12)          # son ouvrage seul
        self.assertAlmostEqual(k["b"], 12 ** -0.0625, places=12)         # amont compris
        self.assertAlmostEqual(k["c"], 12 ** -0.0625, places=12)
        self.assertAlmostEqual(k["d"], 15 ** -0.0625, places=12)         # tout le réseau
        # Le mode « ce bassin versant » reste le défaut, et plus prudent.
        b = s.bassins_versants[1]
        b.k_mode = c.K_GAUDIN
        s.synchroniser()
        self.assertGreater(b.k_applique, k["b"])
        self.assertTrue(any("tout le bassin drainé" in ligne
                            for ligne in c.details(s.bassins_versants[0])))


class TestGrandBassinRural(unittest.TestCase):
    def test_volume_contre_integrateur_independant(self):
        """80 ha × 0,25 ; Gaudin jusqu'à 120 min ; trapèze ; t_c calculé."""
        s, bv, o = _systeme([("cultures", 0.25, 800000.0)], 160.0, "62063", 50)
        bv.k_actif, bv.k_duree_max_min = True, 120.0
        bv.loi_concentration = c.LOI_TRAPEZE
        bv.largeur_exutoire_m, bv.largeur_amont_m, bv.longueur_bv_m = 200.0, 600.0, 2000.0
        bv.tc_calcule, bv.tc_ev_min, bv.tc_longueur_m, bv.tc_vitesse_ms = (
            True, 15.0, 2500.0, 1.2)
        s.synchroniser()
        k, tc, rho = 80 ** -0.0625, 15 + 2500 / 1.2 / 60, 0.25

        def a(u):
            return 0.0 if u <= 0 else 1.0 if u >= 1 else 2 * rho * u + (1 - 2 * rho) * u * u

        def pic(D, dt=0.1):
            q0 = (k if D <= 120 else 1.0) * hauteur("62063", 50, D) * 200000.0 / (60 * D)
            v = vmax = t = 0.0
            while t < D + tc + 600:
                qe = q0 * (a((t + dt / 2) / tc) - a((t + dt / 2 - D) / tc))
                qs = min(160.0, qe + v * 1000.0 / (dt * 60.0))
                v = max(v + (qe - qs) * dt * 0.06, 0.0)
                vmax = max(vmax, v)
                t += dt
            return vmax

        grossier = max((pic(D), D) for D in range(10, 1500, 20))
        fin = max((pic(D), D) for D in range(grossier[1] - 19, grossier[1] + 20))
        r = hydro.dimensionner(o.etude, SCENARIO_TEMPORISATION)
        self.assertAlmostEqual(r.volume_m3, fin[0], delta=fin[0] * 3e-3)


if __name__ == "__main__":
    unittest.main()
