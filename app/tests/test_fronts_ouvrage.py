"""Débits d'un bassin d'orage en fonction du temps : sauts de régime exacts.

Exemple « Lotissement Les Sources », bassin de la voirie, pluie de 4 h 15
(57,6 mm). Bilan de masse fait à la main :

* ruissellement de la voirie : 57,6 × 2690 / 1000 / (255 × 60) = 10,12 l/s ;
* le bassin se remplit à 10,12 − 0,9 (infiltration) = 9,22 l/s ;
* ses 15 m³ sous l'axe sont pleins à 15 000 / 9,22 = 1626 s = 27,1 min :
  l'ajutage (2,5 l/s) entre en service, le remplissage tombe à 6,72 l/s ;
* l'ajutage du lotissement amont débite 1,0 l/s dès que ses 10 m³ sous l'axe
  sont pleins, à 31,3 min : le remplissage remonte à 7,72 l/s.

Le « creux » de 6,72 l/s entre 27,1 et 31,3 min est donc réel. Il était tracé
en pente sur un pas de calcul (de 22 à 30 min) : le saut tombait entre deux
nœuds et la courbe passait par le milieu du pas.
"""

import os
import sys
import unittest

ICI = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(os.path.dirname(ICI), "src"))

from bassin.core import exemple, hydrogrammes as hg, rainfall, reseau  # noqa: E402

D = 255.0


def _systeme():
    s = exemple.systeme_demonstration()
    s.synchroniser()
    return s


def _ouvrage(s, mot):
    return next(o for o in s.ouvrages if mot in o.nom)


def _sauts(points):
    """Instants où la courbe est verticale : (t, avant, après)."""
    return [(t0, y0, y1) for (t0, y0), (t1, y1) in zip(points, points[1:])
            if abs(t1 - t0) < 1e-9 and abs(y1 - y0) > 1e-6]


class TestRemplissageDeLaVoirie(unittest.TestCase):

    @classmethod
    def setUpClass(cls):
        s = _systeme()
        cls.h = rainfall.SourcePluie(s.commune_ins, s.periode_retour,
                                     s.source_pluie).hauteur(D)
        cls.courbes = hg.ouvrage(s, _ouvrage(s, "voirie").id, [D]).courbes
        q = cls.h * 2690 / 1000 / (D * 60) * 1000
        q_lot = cls.h * 1575 / 1000 / (D * 60) * 1000
        cls.r1 = q - 0.9                      # avant l'ajutage
        cls.r2 = q - 0.9 - 2.5                # ajutage de la voirie en service
        cls.r3 = q + 1.0 - 0.9 - 2.5          # + ajutage du lotissement
        cls.t_voirie = 15000 / cls.r1 / 60
        cls.t_lotissement = 10000 / (q_lot - 0.6) / 60

    def test_bilan_de_masse_a_la_main(self):
        self.assertAlmostEqual(self.t_voirie, 27.1, delta=0.05)
        self.assertAlmostEqual(self.t_lotissement, 31.3, delta=0.05)

    def test_le_creux_est_reel_et_ses_bords_sont_verticaux(self):
        sauts = _sauts(self.courbes[hg.REMPLISSAGE][0].points)
        debut = next(s for s in sauts if 20 < s[0] < 30)
        self.assertAlmostEqual(debut[0], self.t_voirie, delta=0.05)
        self.assertAlmostEqual(debut[1], self.r1, delta=0.01)
        self.assertAlmostEqual(debut[2], self.r2, delta=0.01)
        fin = next(s for s in sauts if 30 < s[0] < 40)
        self.assertAlmostEqual(fin[0], self.t_lotissement, delta=0.05)
        self.assertAlmostEqual(fin[1], self.r2, delta=0.01)
        self.assertAlmostEqual(fin[2], self.r3, delta=0.01)
        # Plus de point intermédiaire entre les deux régimes.
        for t, y in self.courbes[hg.REMPLISSAGE][0].points:
            if 0 < t < self.t_lotissement:
                self.assertTrue(abs(y - self.r1) < 0.01 or abs(y - self.r2) < 0.01, (t, y))

    def test_le_debit_sortant_saute_a_la_mise_en_service_de_l_ajutage(self):
        sauts = _sauts(self.courbes[hg.SORTIE][0].points)
        t, avant, apres = sauts[1]
        self.assertAlmostEqual(t, self.t_voirie, delta=0.05)
        self.assertAlmostEqual((avant, apres), (0.9, 3.4))

    def test_l_aire_du_remplissage_est_le_volume(self):
        """∫ dV/dt dt jusqu'à la fin de la pluie = volume stocké à cet instant."""
        pts = self.courbes[hg.REMPLISSAGE][0].points
        aire = sum((t1 - t0) * (y0 + y1) / 2 * 0.06
                   for (t0, y0), (t1, y1) in zip(pts, pts[1:]) if t1 <= D)
        volume = next(y for t, y in self.courbes[hg.VOLUME][0].points if abs(t - D) < 1.0)
        self.assertAlmostEqual(aire, volume, delta=0.005 * volume)

    def test_meme_axe_des_temps_et_sans_traine(self):
        fins = {cle: c[0].points[-1][0] for cle, c in self.courbes.items()}
        self.assertEqual(len(set(round(f, 6) for f in fins.values())), 1, fins)
        # L'ouvrage est vide vers 20 h 30 : l'axe ne court plus jusqu'à 40 h.
        self.assertLess(fins[hg.VOLUME], 22 * 60)


class TestFenetreDuDialogue(unittest.TestCase):
    """La fenêtre de temps de la fenêtre « Débits » (capture de l'utilisateur :
    la courbe de remplissage s'arrêtait à 4 h 40, sans la vidange)."""

    @classmethod
    def setUpClass(cls):
        from bassin.ui.composants.hydrogrammes import _cadrer

        s = _systeme()
        courbes = hg.ouvrage(s, _ouvrage(s, "voirie").id, [D]).courbes
        cls.cadrees = {cle: _cadrer([hg.Courbe(c.duree_min, c.hauteur_mm, list(c.points))
                                     for c in courbes[cle]], cle == hg.VOLUME)[0].points
                       for cle in courbes}

    def test_le_remplissage_montre_toute_la_vidange(self):
        pts = self.cadrees[hg.REMPLISSAGE]
        self.assertGreater(pts[-1][0], 1227.0)          # vide à 1227,2 min
        self.assertLess(min(y for _, y in pts), -3.3)   # −3,4 l/s après l'amont

    def test_le_volume_n_est_pas_coupe_trop_tot(self):
        pts = self.cadrees[hg.VOLUME]
        self.assertGreater(pts[-1][0], 1227.0)
        # À 17 h le bassin contient encore une dizaine de m³ (vidange à 0,9 l/s
        # depuis 15,0 m³ à 949 min).
        t = 17 * 60.0
        v = next(y0 + (y1 - y0) * (t - t0) / (t1 - t0)
                 for (t0, y0), (t1, y1) in zip(pts, pts[1:]) if t0 <= t <= t1 and t1 > t0)
        self.assertAlmostEqual(v, 15.0 - 0.9 * (t - 949.4) * 0.06, delta=0.1)


class TestOuvrageQuiNeSeVidePas(unittest.TestCase):

    def test_un_plan_d_eau_garde_toute_sa_simulation(self):
        s = _systeme()
        lot = _ouvrage(s, "lotissement")
        lot.etude.bassin.surface_dispersion_m2 = 0.0     # étanche : plan d'eau
        s.synchroniser()
        c = hg.ouvrage(s, lot.id, [D]).courbes[hg.VOLUME][0].points
        self.assertGreater(c[-1][1], 9.0)                # 10 m³ restent sous l'axe


if __name__ == "__main__":
    unittest.main()
