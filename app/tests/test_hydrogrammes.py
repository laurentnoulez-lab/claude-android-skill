"""Débits en fonction du temps, objet par objet : contrôles à la main.

Bassin versant en bloc : Q = h · S_active / (D · 60) pendant D, et le volume
envoyé vaut h · S_active / 1000. Pour un bassin d'orage, les quatre grandeurs
doivent se tenir entre elles : le remplissage est la dérivée du volume, et
entrée − sortie intégrées donnent le volume accumulé.
"""

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))
sys.path.insert(0, str(Path(__file__).resolve().parent))

from bassin.core import exemple, hydrogrammes as hg, reseau  # noqa: E402
from bassin.core.model import SurfaceIncidente  # noqa: E402
from test_audit_ingenieur import hauteur  # noqa: E402  (Montana recopié de la fiche GTI)


def _integrale(points):
    """Aire sous une courbe en paliers ou linéaire [unité · min]."""
    return sum((t1 - t0) * (y0 + y1) / 2.0 for (t0, y0), (t1, y1) in zip(points, points[1:]))


def _integrale_jusqu_a(points, t_fin):
    """Aire sous une ligne brisée de 0 à t_fin [unité · min]."""
    aire = 0.0
    for (t0, y0), (t1, y1) in zip(points, points[1:]):
        if t0 >= t_fin:
            break
        if t1 > t_fin:
            y1 = y0 + (y1 - y0) * (t_fin - t0) / (t1 - t0)
            t1 = t_fin
        aire += (t1 - t0) * (y0 + y1) / 2.0
    return aire


def _un_versant(aire=6000.0, c=0.9):
    s = reseau.systeme_neuf()
    bv = s.bassins_versants[0]
    for x in bv.surfaces:
        x.aire_m2 = 0.0
    bv.surfaces.append(SurfaceIncidente("voirie", c, aire))
    s.synchroniser()
    return s, bv


class TestVersant(unittest.TestCase):
    def test_creneau_a_la_main(self):
        s, bv = _un_versant()                       # Bütgenbach, T = 25 ans
        res = hg.versant(s, bv.id, [30.0, 120.0])
        for courbe in res.courbes[hg.DEBIT]:
            d = courbe.duree_min
            h = hauteur("63013", 25, d)
            self.assertAlmostEqual(courbe.hauteur_mm, h, places=6)
            self.assertAlmostEqual(courbe.maximum, h * 5400.0 / (d * 60.0), places=6)
            self.assertAlmostEqual(res.volumes_m3[d], h * 5400.0 / 1000.0, places=6)
            # L'aire sous la courbe est le volume : l/s × min × 60 / 1000.
            self.assertAlmostEqual(_integrale(courbe.points) * 60.0 / 1000.0,
                                   res.volumes_m3[d], places=6)

    def test_grand_bassin_versant_etale_sans_perdre_d_eau(self):
        s, bv = _un_versant()
        bv.loi_concentration, bv.tc_min = "lineaire", 40.0
        bv.retard_actif, bv.retard_min = True, 15.0
        s.synchroniser()
        c = hg.versant(s, bv.id, [60.0]).courbes[hg.DEBIT][0]
        h = hauteur("63013", 25, 60.0)
        self.assertLess(c.maximum, h * 5400.0 / 3600.0 + 1e-9)
        self.assertGreaterEqual(c.instant_du_maximum_min, 15.0 + 40.0 - 1e-6)
        self.assertAlmostEqual(_integrale(c.points) * 60.0 / 1000.0, h * 5.4, places=3)


class TestOuvrage(unittest.TestCase):
    def setUp(self):
        self.s = exemple.systeme_demonstration()
        self.s.synchroniser()

    def test_grandeurs_coherentes(self):
        for o in self.s.ouvrages:
            res = hg.ouvrage(self.s, o.id, [60.0])
            entree = res.courbes[hg.ENTREE][0].points
            sortie = res.courbes[hg.SORTIE][0].points
            rempl = res.courbes[hg.REMPLISSAGE][0].points
            volume = res.courbes[hg.VOLUME][0].points
            with self.subTest(ouvrage=o.nom):
                # Le volume accumulé est l'intégrale du remplissage, et celle
                # de l'entrée moins la sortie : les courbes sont lisses (tracé
                # exact pour l'entrée, milieux des pas fins pour le reste), on
                # admet donc 0,5 %.
                vmax = max(v for _, v in volume)
                t_max = max(volume, key=lambda p: p[1])[0]
                cumul = _integrale_jusqu_a(rempl, t_max) * 60.0 / 1000.0
                self.assertAlmostEqual(cumul, vmax, delta=vmax * 5e-3 + 1e-6)
                bilan = (_integrale_jusqu_a(entree, t_max)
                         - _integrale_jusqu_a(sortie, t_max)) * 60.0 / 1000.0
                self.assertAlmostEqual(bilan, vmax, delta=vmax * 5e-3 + 1e-6)
                # Toute l'eau qui entre finit par ressortir ou par rester stockée.
                fin = volume[-1]
                entre = _integrale(entree) * 60.0 / 1000.0
                sorti = _integrale_jusqu_a(sortie, fin[0]) * 60.0 / 1000.0
                self.assertAlmostEqual(entre, sorti + fin[1], delta=entre * 5e-3 + 1e-6)

    def test_meme_volume_que_la_simulation_du_reseau(self):
        sim = reseau.simuler(self.s, 120.0, n_points=hg.POINTS_SIMULATION)
        for o, r in sim.resultats:
            vol = hg.ouvrage(self.s, o.id, [120.0]).courbes[hg.VOLUME][0]
            self.assertAlmostEqual(vol.maximum, max(p.volume_m3 for p in r.pas), places=9)

    def test_exutoire_recoit_ce_que_rejettent_les_ouvrages(self):
        res = hg.exutoire(self.s, [60.0])
        c = res.courbes[hg.DEBIT][0]
        self.assertAlmostEqual(_integrale(c.points) * 60.0 / 1000.0, res.volumes_m3[60.0],
                               places=6)
        terminal = self.s.exutoires[0]
        self.assertLessEqual(c.maximum, terminal.etude.bassin.debit_ajutage_ls
                             + 1e3)  # garde-fou : un débit, pas une aberration


class TestLibelles(unittest.TestCase):
    def test_durees(self):
        self.assertEqual(hg.libelle_duree(30), "30 min")
        self.assertEqual(hg.libelle_duree(60), "1 h")
        self.assertEqual(hg.libelle_duree(165), "2 h 45")
        self.assertEqual(hg.libelle_duree(1440), "1 j")
        self.assertEqual(hg.libelle_duree(2160), "36 h")


class TestFenetre(unittest.TestCase):
    def setUp(self):
        from test_ui import PageFactice
        from bassin.ui.state import EtatApplication

        self.page = PageFactice()
        self.etat = EtatApplication()
        self.etat.systeme = exemple.systeme_demonstration()
        self.etat.systeme.synchroniser()
        self.etat.invalider()

    def test_clic_sur_le_schema_et_bouton_des_cartes(self):
        from test_ui import textes
        from bassin.ui.vues.reseau import VueReseau
        from bassin.ui.vues.versants import VueVersants

        for Vue in (VueReseau, VueVersants):
            vue = Vue(self.page, self.etat)
            vue.afficher()
            boutons = [b for b in _parcourir(vue.corps)
                       if getattr(b, "text", None) == "Débits"]
            self.assertTrue(boutons, Vue.__name__)
            avant = len(self.page.ouverts)
            boutons[0].on_click(None)
            self.assertEqual(len(self.page.ouverts), avant + 1)
            self.assertTrue(any("Débits en fonction du temps" in t
                                for t in textes(self.page.ouverts[-1])))

    def test_durees_ajoutees_et_retirees(self):
        from bassin.ui.composants import hydrogrammes

        o = self.etat.systeme.ouvrages[0]
        f = hydrogrammes.ouvrir(self.page, self.etat, o.id)
        avant = len(f.courbes())
        f.champ.value = "45"
        f._ajouter()
        self.assertEqual(len(f.courbes()), avant + 1)
        couleur_1h = f.couleur(60.0)
        f._basculer(20.0)
        self.assertEqual(f.couleur(60.0), couleur_1h, "une couleur ne doit pas changer")
        f._retirer(45.0)
        self.assertNotIn(45.0, f.cochees)
        f.champ.value = "abc"
        f._ajouter()
        self.assertTrue(f.champ.error_text)
        # Les quatre grandeurs du bassin d'orage se parcourent par onglets.
        for i in range(4):
            f._choisir_grandeur(i)
            self.assertTrue(f.courbes())


def _parcourir(controle, profondeur=0):
    if profondeur > 40 or controle is None:
        return
    yield controle
    for attribut in ("controls", "content", "actions", "title"):
        v = getattr(controle, attribut, None)
        if isinstance(v, list):
            for c in v:
                yield from _parcourir(c, profondeur + 1)
        elif v is not None and hasattr(v, "__dict__"):
            yield from _parcourir(v, profondeur + 1)


if __name__ == "__main__":
    unittest.main()


class TestSystemeSansOuvrage(unittest.TestCase):
    """Synthèse d'un projet sans bassin d'orage : pointe, pluie, volume, courbe."""

    def setUp(self):
        self.s = reseau.systeme_neuf()                 # Bütgenbach, T = 25 ans
        bv = self.s.bassins_versants[0]
        for x in bv.surfaces:
            x.aire_m2 = 0.0
        bv.surfaces.append(SurfaceIncidente("prairies", 0.8, 30000.0))      # 24 000 m²
        bv.loi_concentration, bv.tc_min = "lineaire", 30.0
        bv.retard_actif, bv.retard_min = True, 25.0
        b2 = reseau.BassinVersant(id="bv2", nom="aval",
                                  surfaces=[SurfaceIncidente("voirie", 0.9, 5000.0)])
        self.s.bassins_versants.append(b2)
        self.s.synchroniser()
        for o in list(self.s.ouvrages):
            self.s.ouvrages.remove(o)
        bv.bassin_id = b2.bassin_id = reseau.VERS_EXUTOIRE
        self.s.synchroniser()

    def test_pluie_la_plus_defavorable_et_volume(self):
        sim = reseau.simuler_evenement_critique(self.s)
        # Rectangle : la pointe du grand bassin versant culmine pour D = t_c, et
        # domine celle du petit (h(10) · 4 500 / 600).
        self.assertEqual(sim.duree_min, 30.0)
        q_grand = hauteur("63013", 25, 30.0) * 24000.0 / 1800.0
        self.assertGreater(q_grand, hauteur("63013", 25, 10.0) * 4500.0 / 600.0)
        self.assertAlmostEqual(hg.pointe_exutoire(self.s)[0], q_grand, places=6)
        self.assertTrue(sim.sans_ouvrage)
        self.assertAlmostEqual(sim.volume_ruissele_m3,
                               hauteur("63013", 25, 30.0) * 28500.0 / 1000.0, places=6)

    def test_ecran_de_synthese(self):
        from test_ui import PageFactice, textes
        from bassin.ui.state import EtatApplication
        from bassin.ui.vues.synthese import VueSynthese

        etat = EtatApplication()
        etat.systeme = self.s
        etat.invalider()
        vue = VueSynthese(PageFactice(), etat)
        vue.afficher()
        sim = etat.simulation_systeme
        controles = vue._resultats_simulation(sim)
        lus = [t for c in controles for t in textes(c)] + textes(vue.corps)
        self.assertTrue(any("Pointe à l'exutoire" in t for t in lus), lus)
        self.assertTrue(any("pointe maximale à l'exutoire" in t.lower() for t in lus), lus)
        self.assertFalse(any("Somme des pointes" in t for t in lus))
        self.assertFalse(any("Ruisselé : 0,0" in t for t in lus))
        # Courbe de l'exutoire : elle part de zéro, suit le créneau du petit
        # bassin versant (aucune pente fictive depuis l'origine) et culmine à
        # la pointe annoncée.
        g = vue._graphique_exutoire(sim)
        pts = g.series[0].points
        self.assertEqual(pts[0], (0.0, 0.0))
        q2 = hauteur("63013", 25, 30.0) * 4500.0 / 1800.0
        for t in (1.0, 10.0, 20.0):                    # avant l'arrivée du grand BV
            self.assertAlmostEqual(hg._lire(pts, t)[0], q2, places=6)
        self.assertAlmostEqual(max(y for _, y in pts), hg.pointe_exutoire(self.s)[0], places=6)


class TestSeriesDebitsLisses(unittest.TestCase):
    def test_grand_bassin_versant_trace_exact(self):
        from bassin.reports import charts

        s = exemple.systeme_demonstration()
        bv = s.bassins_versants[0]
        bv.loi_concentration, bv.tc_min = "parabolique", 25.0
        s.synchroniser()
        sim = reseau.simuler(s, 20.0)
        res = next(r for o, r in sim.resultats if bv.nom in [n for n, _ in r.composantes])
        series = {x.nom: x for x in charts.series_debits(res)}
        courbe = series[bv.nom].points
        # Pointe exacte d'une pluie courte (d = 0,8) : Q₀ · (2d − d²).
        q0 = hauteur("63013", 25, 20.0) * bv.aire_ponderee_m2 / (60.0 * 20.0)
        self.assertAlmostEqual(max(y for _, y in courbe), q0 * (1.6 - 0.64), places=6)
        # Le total entrant est la somme exacte des composantes.
        total = max(y for _, y in series["Total entrant"].points)
        self.assertGreaterEqual(total + 1e-9, max(y for _, y in courbe))


class TestSyntheseMultiDurees(unittest.TestCase):
    """Simulation du système complet pour plusieurs durées de pluie à la fois."""

    def _vue(self, systeme):
        from test_ui import PageFactice
        from bassin.ui.state import EtatApplication
        from bassin.ui.vues.synthese import VueSynthese

        etat = EtatApplication()
        etat.systeme = systeme
        etat.invalider()
        vue = VueSynthese(PageFactice(), etat)
        vue.afficher()
        return vue

    def test_tableau_et_courbes_par_duree(self):
        import flet as ft

        s = exemple.systeme_demonstration()
        vue = self._vue(s)
        sims = vue._simuler([None, 60.0, 120.0], 25)
        self.assertTrue(sims[0][0])                       # la plus défavorable d'abord
        self.assertEqual([x[1].duree_min for x in sims[1:]], [60.0, 120.0])
        controles = vue._resultats_multiples(sims)

        def trouver(c, genre, acc):
            if isinstance(c, genre):
                acc.append(c)
            for a in ("controls", "content"):
                v = getattr(c, a, None)
                for e in (v if isinstance(v, list) else [v] if v is not None else []):
                    if hasattr(e, "__dict__"):
                        trouver(e, genre, acc)
            return acc

        tables = [t for c in controles for t in trouver(c, ft.DataTable, [])]
        self.assertEqual(len(tables[0].rows), 3 * len(s.ouvrages))
        graphes = [g for c in controles for g in trouver(c, ft.LineChart, [])]
        # Un graphique de remplissage par ouvrage, plus celui de l'exutoire.
        self.assertEqual(len(graphes), len(s.ouvrages) + 1)
        # Chaque durée a sa courbe à l'exutoire, au volume rejeté près.
        for (_, sim), serie in zip(sims, graphes[-1].data_series):
            self.assertGreater(len(serie.data_points), 2)

    def test_sans_bassin_d_orage(self):
        s = TestSystemeSansOuvrage()
        s.setUp()
        vue = self._vue(s.s)
        sims = vue._simuler([30.0, 60.0], 25)
        from test_ui import textes
        lus = [t for c in vue._resultats_multiples(sims) for t in textes(c)]
        self.assertTrue(any("2 durées de pluie simulées" in t for t in lus), lus)
