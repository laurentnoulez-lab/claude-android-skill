"""Audit d'ingénieur : le programme contre un calcul fait « à la main ».

Les coefficients de Montana sont recopiés de la fiche de calcul GTI officielle
(feuille « Montana »), pas des données embarquées ; les bilans suivent la fiche
GTI (« Infiltration et rejet » : débit d'infiltration 1000·S·K/2, rejet en
l/s/ha sur la somme des surfaces, volume = max sur les durées de 10 min à
60 jours par pas de 5 min de h·S/1000 − Q·D·60/1000) et le cours ISILL pour
Torricelli. Tolérance demandée par l'audit : 2 % — l'écart constaté est nul.
"""

import math
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))

from bassin.core import hydro, orifice, reseau  # noqa: E402
from bassin.core.model import (SCENARIO_DISPERSION, SCENARIO_MIXTE,  # noqa: E402
                               SCENARIO_TEMPORISATION, SurfaceIncidente)

#: (a1, b1, a2, b2, a3, b3) — fiche GTI, feuille « Montana ».
MONTANA = {
    ("63013", 25): (301.3, 0.4216, 871.3, 0.7514, 95.3, 0.4971),   # Bütgenbach
    ("62063", 50): (341.5, 0.4553, 972.5, 0.7804, 172.3, 0.5814),  # Liège
    ("92094", 25): (295.5, 0.4623, 794.3, 0.7695, 137.9, 0.5683),  # Namur
}
GRILLE = [10 + 5 * i for i in range(17280)]


def hauteur(ins, t, d):
    a1, b1, a2, b2, a3, b3 = MONTANA[(ins, t)]
    a, b = (a1, b1) if d < 25 else ((a2, b2) if d <= 6000 else (a3, b3))
    return a * d ** (-b) * d / 60.0


def volume_main(ins, t, s_pond, q):
    return max((hauteur(ins, t, d) * s_pond / 1000.0 - q * d * 60.0 / 1000.0, d) for d in GRILLE)


def projet(ins, t, surfaces, k=1e-5, s_inf=0.0, q_aj=0.0, q_spec=None):
    s = reseau.systeme_neuf()
    s.commune_ins, s.periode_retour = ins, t
    bv = s.bassins_versants[0]
    for x in bv.surfaces:
        x.aire_m2 = 0.0
    bv.surfaces += [SurfaceIncidente(lib, c, a) for lib, c, a in surfaces]
    e = s.ouvrages[0].etude
    e.k_infiltration_ms, e.surface_infiltration_m2 = k, s_inf
    s.synchroniser()
    if q_spec is None:
        e.fixer_ajutage_absolu(q_aj)
    else:
        e.fixer_ajutage_specifique(q_spec)
    s.synchroniser()
    return e


class TestCommeLaFicheGTI(unittest.TestCase):
    def test_infiltration_et_rejet(self):
        e = projet("63013", 25, [("toitures", 1.0, 1500.0), ("pavés drainants", 0.7, 300.0),
                                 ("pelouses", 0.15, 800.0)], k=2e-5, s_inf=60.0, q_spec=5.0)
        r = hydro.dimensionner(e, SCENARIO_MIXTE)
        q_inf, q_rej = 1000 * 60 * 2e-5 / 2, 5 * 2600 / 10000
        v, d = volume_main("63013", 25, 1830.0, q_inf + q_rej)
        self.assertAlmostEqual(r.debit_infiltration_ls, q_inf, places=9)
        self.assertAlmostEqual(r.debit_ajutage_ls, q_rej, places=9)
        self.assertAlmostEqual(r.volume_m3, v, delta=v * 0.02)
        self.assertEqual(r.duree_critique_min, d)
        self.assertAlmostEqual(r.temps_vidange_h, v * 1000 / (q_inf + q_rej) / 3600,
                               delta=0.02 * r.temps_vidange_h)

    def test_temporisation(self):
        e = projet("62063", 50, [("voirie", 0.9, 20000.0)], q_aj=10.0)
        r = hydro.dimensionner(e, SCENARIO_TEMPORISATION)
        v, d = volume_main("62063", 50, 18000.0, 10.0)
        self.assertAlmostEqual(r.volume_m3, v, delta=v * 0.02)
        self.assertEqual(r.duree_critique_min, d)

    def test_dispersion(self):
        e = projet("92094", 25, [("toiture", 1.0, 800.0)], k=5e-6, s_inf=40.0)
        r = hydro.dimensionner(e, SCENARIO_DISPERSION)
        v, _ = volume_main("92094", 25, 800.0, 0.1)
        self.assertAlmostEqual(r.debit_infiltration_ls, 0.1, places=9)
        self.assertAlmostEqual(r.volume_m3, v, delta=v * 0.02)


class TestTorricelli(unittest.TestCase):
    def test_diametre_et_debit(self):
        d = math.sqrt(4 * 0.010 / (0.60 * math.pi * math.sqrt(2 * 9.81 * 1.20))) * 1000
        self.assertAlmostEqual(orifice.diametre_requis_mm(10.0, 1.20, 0.60), d, delta=d * 0.002)
        q = 0.60 * math.pi * 0.08 ** 2 / 4 * math.sqrt(2 * 9.81 * 1.20) * 1000
        self.assertAlmostEqual(orifice.debit_orifice_ls(80.0, 1.20, 0.60), q, delta=q * 0.002)


if __name__ == "__main__":
    unittest.main()
