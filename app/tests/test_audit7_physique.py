"""Audit n° 7 : le moteur et ses tracés contre un intégrateur indépendant.

``reference_independante.py`` code la physique de zéro (pluie en bloc, bassin
versant linéaire, infiltration, ajutage au-dessus de l'axe, trop-plein, plan
d'eau, routage amont → aval) et l'intègre à pas fin. On y confronte, pour
plusieurs configurations et durées de pluie :

* les volumes maximaux et débordés du moteur ;
* les courbes tracées dans la fenêtre « Débits » d'un bassin d'orage
  (entrée, sortie, remplissage, volume) et à l'exutoire ;
* le graphique des débits de l'onglet Bassin réel (et des rapports).

Défauts qu'il a révélés, corrigés : sauts de régime tracés en pente (fenêtre
« Débits » et Bassin réel), entrée tracée de nœud en nœud, volume coupant les
angles, surverse vers le milieu naturel oubliée à l'exutoire.
Enfin le bilan de masse du réseau : rien ne se perd.
"""

import os
import sys
import unittest

ICI = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(os.path.dirname(ICI), "src"))
sys.path.insert(0, ICI)

from bassin.core import exemple, hydrogrammes as hg, rainfall, reseau, simulation  # noqa: E402
from bassin.core.model import SCENARIO_TEMPORISATION  # noqa: E402
from bassin.reports import charts  # noqa: E402
import reference_independante as ref  # noqa: E402


def _demo():
    s = exemple.systeme_demonstration()
    s.synchroniser()
    return s


def _o(s, mot):
    return next(o for o in s.ouvrages if mot in o.nom)


def configurations():
    cas = [("démo", _demo())]
    s = _demo()
    o = _o(s, "lotissement")
    o.etude.bassin.volume_total_m3 = 30.0
    o.surverse_vers_milieu_naturel = True
    cas.append(("surverse amont vers le milieu naturel", s))
    s = _demo()
    o = _o(s, "lotissement")
    o.etude.bassin.surface_dispersion_m2 = 0.0
    o.scenario = SCENARIO_TEMPORISATION
    cas.append(("amont étanche (plan d'eau)", s))
    s = _demo()
    _o(s, "voirie").etude.bassin.volume_total_m3 = 100.0
    cas.append(("aval qui déborde", s))
    s = _demo()
    bv = s.bassins_versants[0]
    bv.loi_concentration, bv.tc_min = "lineaire", 60.0
    bv.retard_actif, bv.retard_min = True, 12.0
    cas.append(("grand BV linéaire", s))
    for _, s in cas:
        s.synchroniser()
    return cas


def _valeur(points, t):
    for (t0, y0), (t1, y1) in zip(points, points[1:]):
        if t0 <= t <= t1:
            return y1 if t1 == t0 else y0 + (y1 - y0) * (t - t0) / (t1 - t0)
    return points[-1][1] if points and t >= points[-1][0] else 0.0


def ecart_max(points, temps, valeurs, fenetre=1.0):
    """Plus grand écart hors du voisinage (± fenetre) des sauts de la référence."""
    ampleur = max(max((abs(v) for v in valeurs), default=0.0), 1e-6)
    seuil = min(0.02 * ampleur, 0.05)
    sauts = [temps[i] for i in range(1, len(valeurs))
             if abs(valeurs[i] - valeurs[i - 1]) > seuil]
    fin = min(points[-1][0], temps[-1])
    pire = 0.0
    j = 0
    for i in range(0, len(temps), 5):
        t = temps[i]
        if t > fin:
            break
        while j < len(sauts) and sauts[j] < t - fenetre:
            j += 1
        if j < len(sauts) and abs(sauts[j] - t) <= fenetre:
            continue
        pire = max(pire, abs(_valeur(points, t) - valeurs[i]))
    return pire, ampleur


class TestContreLaReference(unittest.TestCase):

    def _durees(self, s):
        return [reseau.duree_critique_systeme(s), 30.0]

    def test_volumes_et_tracés_de_la_fenetre_debits(self):
        for nom, s in configurations():
            src = rainfall.SourcePluie(s.commune_ins, s.periode_retour, s.source_pluie)
            for D in self._durees(s):
                h = src.hauteur(D)
                sim = reseau.simuler(s, D)
                horizon = max(r.pas[-1].t_min for _, r in sim.resultats)
                temps, series, exu = ref.simuler(s, D, h, horizon)
                for o, r in sim.resultats:
                    sr = series[o.id]
                    with self.subTest(cas=nom, D=D, ouvrage=o.nom):
                        self.assertAlmostEqual(r.volume_max_m3, sr.vmax,
                                               delta=0.003 * max(sr.vmax, 1) + 0.03)
                        self.assertAlmostEqual(r.volume_debordement_m3, sr.v_deborde,
                                               delta=0.005 * max(sr.v_deborde, 1) + 0.05)
                        H = hg.ouvrage(s, o.id, [D]).courbes
                        sortie = [a + b + c for a, b, c in zip(sr.q_inf, sr.q_aj, sr.q_deb)]
                        for cle, valeurs, tol in (
                                (hg.ENTREE, sr.q_in, 0.01), (hg.SORTIE, sortie, 0.01),
                                (hg.REMPLISSAGE, [a - b for a, b in zip(sr.q_in, sortie)], 0.01),
                                (hg.VOLUME, sr.v, 0.005)):
                            e, ampleur = ecart_max(H[cle][0].points, temps, valeurs)
                            self.assertLessEqual(e, tol * ampleur + 0.002, f"{cle} : écart {e:.3f}")
                with self.subTest(cas=nom, D=D, objet="exutoire"):
                    pts = hg.exutoire(s, [D]).courbes[hg.DEBIT][0].points
                    e, ampleur = ecart_max(pts, temps, exu)
                    self.assertLessEqual(e, 0.01 * ampleur + 0.002, f"exutoire : écart {e:.3f}")

    def test_graphique_du_bassin_reel(self):
        for nom, s in configurations():
            for o in s.ouvrages:
                sim = simulation.simuler_evenement_critique(o.etude, o.etude.bassin)
                temps, series, _ = ref.simuler(s, sim.duree_pluie_min, sim.hauteur_pluie_mm,
                                               sim.pas[-1].t_min)
                sr = series[o.id]
                par_nom = {x.nom: x.points for x in charts.series_debits(sim)}
                entree = par_nom.get("Total entrant") or par_nom["Débit entrant"]
                with self.subTest(cas=nom, ouvrage=o.nom):
                    for points, valeurs, libelle in (
                            (entree, sr.q_in, "entrée"),
                            (par_nom["Débit sortant"],
                             [a + b for a, b in zip(sr.q_inf, sr.q_aj)], "sortie"),
                            (par_nom["Débordement"], sr.q_deb, "débordement")):
                        e, ampleur = ecart_max(points, temps, valeurs)
                        self.assertLessEqual(e, 0.01 * ampleur + 0.002, f"{libelle} : {e:.3f}")
                    e, ampleur = ecart_max(hg.courbe_volume(sim), temps, sr.v)
                    self.assertLessEqual(e, 0.005 * ampleur + 0.002, f"volume : {e:.3f}")


class TestBilanDeMasse(unittest.TestCase):
    """Pluie tombée = infiltré + rejeté au milieu naturel + resté stocké."""

    def test_rien_ne_se_perd(self):
        for nom, s in configurations():
            src = rainfall.SourcePluie(s.commune_ins, s.periode_retour, s.source_pluie)
            for D in (reseau.duree_critique_systeme(s), 30.0):
                h = src.hauteur(D)
                pluie = sum(h * sum(x.coefficient * x.aire_m2 for x in bv.surfaces) / 1000.0
                            for bv in s.bassins_versants)
                sim = reseau.simuler(s, D)
                infiltre = sum(sum(rg[3] * (rg[1] - rg[0]) * 0.06 for rg in r.regimes)
                               for _, r in sim.resultats)
                stocke = sum(r.regimes[-1][6] for _, r in sim.resultats)
                rejete = reseau.debit_a_l_exutoire_ls(s, h, D).volume_m3
                # Le plan d'eau d'un ouvrage étanche était plein avant la pluie.
                initial = sum(r.volume_mort_permanent_m3 for _, r in sim.resultats)
                with self.subTest(cas=nom, D=D):
                    self.assertAlmostEqual(pluie + initial, infiltre + rejete + stocke,
                                           delta=0.002 * pluie + 0.05)

    def test_la_surverse_vers_le_milieu_naturel_arrive_a_l_exutoire(self):
        s = dict(configurations())["surverse amont vers le milieu naturel"]
        src = rainfall.SourcePluie(s.commune_ins, s.periode_retour, s.source_pluie)
        h = src.hauteur(30.0)
        sim = reseau.simuler(s, 30.0)
        deborde = sim.resultat(_o(s, "lotissement").id).volume_debordement_m3
        self.assertGreater(deborde, 10.0)
        sans = reseau.sorties_des_ouvrages_terminaux(s, h, 30.0)
        self.assertGreater(reseau.debit_a_l_exutoire_ls(s, h, 30.0).volume_m3,
                           sum(a.volume_m3 for a in sans[:1]) + deborde - 0.1)


if __name__ == "__main__":
    unittest.main()


class TestFeuilleSimulationExcel(unittest.TestCase):
    """Audit n° 7 : la feuille « Simulation » reprend les régimes exacts du moteur.

    Deux lignes par régime (début, fin) : le volume y varie linéairement, de
    sorte que (entrant − sortant − débordement) × durée doit redonner, à chaque
    régime, la variation du volume stocké ; et la pointe doit être celle du moteur.
    """

    def test_bilan_de_masse_par_regime(self):
        import os
        import tempfile

        import openpyxl

        from bassin.core import exemple
        from bassin.reports import dossier as mod_dossier, xlsx_report

        s = exemple.systeme_demonstration()
        s.synchroniser()
        s.ouvrage_courant = next(o for o in s.ouvrages if "voirie" in o.nom).id
        dos = mod_dossier.construire(s.courant.etude, systeme=s)
        chemin = xlsx_report.ecrire(dos, os.path.join(tempfile.mkdtemp(), "r.xlsx"))
        wb = openpyxl.load_workbook(chemin)
        feuilles = [w for w in wb if w.title.startswith("Simulation")]
        self.assertTrue(feuilles)
        pointes = []
        for ws in feuilles:
            entetes = [c.value for c in ws[4]]
            col = {nom: i for i, nom in enumerate(entetes)}
            lignes = []
            for row in ws.iter_rows(min_row=5, values_only=True):
                if row[0] is None:
                    break
                lignes.append(row)
            self.assertGreaterEqual(len(lignes), 4, ws.title)
            self.assertEqual(len(lignes) % 2, 0, ws.title)
            v_max = 0.0
            for debut, fin in zip(lignes[0::2], lignes[1::2]):
                with self.subTest(feuille=ws.title, t0=debut[0]):
                    self.assertEqual(debut[1:-1], fin[1:-1])   # débits constants
                    duree_s = (fin[0] - debut[0]) * 60.0
                    entree = debut[col["Débit entrant total [l/s]"]]
                    sortie = debut[col["Débit sortant total [l/s]"]]
                    deb = debut[col["Débordement [l/s]"]]
                    dv = fin[-1] - debut[-1]
                    attendu = (entree - sortie - deb) * duree_s / 1000.0
                    self.assertAlmostEqual(dv, attendu, delta=0.002 + 1e-3 * abs(attendu))
                    v_max = max(v_max, fin[-1])
            # Continuité d'un régime au suivant
            for fin, debut in zip(lignes[1::2], lignes[2::2]):
                self.assertAlmostEqual(fin[0], debut[0], places=3)
                self.assertAlmostEqual(fin[-1], debut[-1], places=3)
            pointes.append(v_max)
        # La pointe de l'ouvrage du rapport figure dans l'une des feuilles.
        self.assertTrue(any(abs(v - dos.simulation.volume_max_m3) <= 0.01 for v in pointes),
                        (pointes, dos.simulation.volume_max_m3))


class TestSchemaPluiesCritiques(unittest.TestCase):
    """Audit n° 7 : dans le schéma du réseau, chaque pluie critique est accolée
    au volume qu'elle détermine (requis de l'ouvrage projeté, ou minimum)."""

    def test_lignes_des_boites(self):
        from bassin.core.hydro import formater_duree
        from bassin.formats import fr
        from bassin.reports import schema

        s = exemple.systeme_demonstration()
        s.synchroniser()
        fiches = reseau.dimensionner(s)
        sc = schema.construire(s, fiches)
        for f in fiches:
            lignes = next(b.lignes for b in sc.boites if b.titre == f.nom)
            with self.subTest(ouvrage=f.nom):
                self.assertFalse(any(l.startswith("pluie critique") for l in lignes), lignes)
                self.assertTrue(f.projete_differe)
                requis = fr(f"requis {f.volume_requis_projete_m3:.1f} m³ "
                            f"({formater_duree(f.simulation.duree_pluie_min)})")
                self.assertIn(requis, lignes)
                i = lignes.index(fr(f"minimum {f.volume_minimal_m3:.1f} m³"))
                self.assertEqual(lignes[i + 1], fr(f"(pluie {f.resultat.duree_critique_hm} · "
                                                   f"{f.resultat.hauteur_pluie_mm:.1f} mm)"))
