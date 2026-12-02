"""Temps de vidange d'un bassin d'orage alimenté par un grand bassin versant.

Le ruissellement d'un bassin versant étendu (temps de concentration t_c,
décalage r) arrive encore après la pluie, jusqu'à r + D + t_c. La vidange ne
commence vraiment qu'une fois ce ruissellement arrivé : elle se compte à partir
de D + max(r + t_c) sur les bassins versants raccordés à l'ouvrage, et non de la
fin de la pluie. Référence indépendante : un réservoir intégré à pas fin,
alimenté par l'hydrogramme trapézoïdal d'un bassin rectangulaire.
"""

import os
import sys
import unittest

ICI = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(os.path.dirname(ICI), "src"))
sys.path.insert(0, ICI)

from bassin.core import exemple, hydro, reseau, simulation  # noqa: E402
from bassin.core.model import SCENARIO_MIXTE  # noqa: E402


def _reseau(tc=60.0, retard=0.0, tc_voirie=0.0):
    s = exemple.systeme_demonstration()
    lot, voirie = s.bassins_versants
    lot.loi_concentration, lot.tc_min = "lineaire", tc
    lot.retard_actif, lot.retard_min = retard > 0, retard
    if tc_voirie:
        voirie.loi_concentration, voirie.tc_min = "lineaire", tc_voirie
    s.synchroniser()
    return s


def _fiche(systeme, mot):
    return next(f for f in reseau.dimensionner(systeme) if mot in f.ouvrage.nom)


def _reservoir(q0, D, tc, r, qs, dt=0.005):
    """(volume maximal [m³], instant de retour à vide [min]) : intégration à pas fin."""
    def a(u):
        return 0.0 if u <= 0 else 1.0 if u >= 1 else u

    t = v = v_max = 0.0
    while True:
        q_in = q0 * (a((t - r) / tc) - a((t - r - D) / tc))
        v = max(v + (q_in - qs) * dt * 0.06, 0.0)
        v_max = max(v_max, v)
        t += dt
        if t > r + D + 1.0 and v <= 0.0:
            return v_max, t


class TestOrigineDeLaVidange(unittest.TestCase):

    def test_reference_independante(self):
        """Bassin rectangulaire, t_c = 60 min : la vidange part de D + t_c."""
        for retard in (0.0, 12.0):
            with self.subTest(retard=retard):
                f = _fiche(_reseau(60.0, retard), "lotissement")
                r = f.resultat
                self.assertEqual(f.ouvrage.scenario, SCENARIO_MIXTE)
                D = r.duree_critique_min
                q0 = r.hauteur_pluie_mm * f.aire_ponderee_propre_m2 / (60.0 * D)
                v_max, t_vide = _reservoir(q0, D, 60.0, retard, r.debit_sortant_ls)
                self.assertAlmostEqual(r.volume_m3, v_max, delta=0.01)
                self.assertAlmostEqual(r.debut_vidange_min, D + retard + 60.0)
                attendu = (t_vide - (D + retard + 60.0)) / 60.0
                self.assertAlmostEqual(r.temps_vidange_h, attendu, delta=0.005)
                # Comptée depuis la fin de la pluie, elle durait r + t_c de plus.
                self.assertGreater((t_vide - D) / 60.0 - r.temps_vidange_h, (retard + 59.9) / 60)

    def test_plus_long_r_plus_tc(self):
        """Deux bassins versants étendus sur un même ouvrage : le plus lent compte."""
        s = _reseau(20.0, 5.0)
        voirie = s.bassins_versants[1]
        voirie.bassin_id = s.bassins_versants[0].bassin_id
        voirie.loi_concentration, voirie.tc_min = "lineaire", 45.0
        s.synchroniser()
        r = _fiche(s, "lotissement").resultat
        self.assertAlmostEqual(r.debut_vidange_min, r.duree_critique_min + max(5.0 + 20.0, 45.0))

    def test_pluie_en_bloc_inchangee(self):
        """Sans temps de concentration ni décalage : la fin de la pluie, comme avant."""
        s = exemple.systeme_demonstration()
        s.synchroniser()
        for f in reseau.dimensionner(s):
            r = f.resultat
            self.assertEqual(r.debut_vidange_min, 0.0)
            self.assertFalse(r.vidange_apres_ruissellement)
            self.assertEqual(r.libelle_vidange, "Vidange après la pluie")
            self.assertEqual(r.precision_vidange, "")
        lot = _fiche(s, "lotissement").resultat
        self.assertAlmostEqual(lot.temps_vidange_h,
                               hydro.temps_vidange_h(lot.volume_m3, 0.6, 1.0), places=9)

    def test_k_seul_ne_decale_rien(self):
        """Le coefficient k ne retarde pas l'arrivée de l'eau."""
        s = exemple.systeme_demonstration()
        lot = s.bassins_versants[0]
        lot.k_actif, lot.k_mode, lot.k_manuel = True, "manuel", 0.9
        s.synchroniser()
        r = _fiche(s, "lotissement").resultat
        self.assertFalse(r.vidange_apres_ruissellement)

    def test_simulation_et_dimensionnement_comptent_pareil(self):
        s = _reseau(60.0)
        f = _fiche(s, "lotissement")
        etude = f.ouvrage.etude
        r = hydro.dimensionner(etude, SCENARIO_MIXTE)
        from bassin.core.model import Bassin

        # Ouvrage conforme au scénario (ajutage au fond) et assez grand.
        bassin = Bassin(volume_total_m3=500.0, volume_sous_ajutage_m3=0.0,
                        surface_dispersion_m2=etude.bassin.surface_dispersion_m2,
                        debit_ajutage_ls=etude.bassin.debit_ajutage_ls)
        sim = simulation.simuler(etude, bassin, r.hauteur_pluie_mm, r.duree_critique_min)
        self.assertAlmostEqual(sim.debut_vidange_min, r.debut_vidange_min)
        self.assertAlmostEqual(sim.temps_vidange_h, r.temps_vidange_h, delta=0.01)
        self.assertTrue(sim.vidange_apres_ruissellement)
        self.assertEqual(sim.libelle_vidange, "Vidange après la fin du ruissellement")
        self.assertIn("comptée à partir de", sim.precision_vidange)

    def test_apport_amont_ralentit_toujours_la_vidange(self):
        """Ce qu'un ouvrage amont restitue après la pluie n'est pas du
        ruissellement : l'origine reste la fin de la pluie pour l'ouvrage aval
        qui n'a pas de grand bassin versant, et l'apport allonge sa vidange."""
        s = exemple.systeme_demonstration()
        s.synchroniser()
        aval = _fiche(s, "voirie").resultat
        self.assertFalse(aval.vidange_apres_ruissellement)
        self.assertGreater(aval.temps_vidange_h,
                           hydro.temps_vidange_h(aval.volume_m3, 0.9, 2.5) + 0.5)

    def test_minimum_d_ajutage_tient_la_vidange_comptee_ainsi(self):
        s = _reseau(60.0)
        s.temps_vidange_max_h = 12.0
        s.synchroniser()
        f = _fiche(s, "lotissement")
        etude = f.ouvrage.etude
        r = f.resultat
        q_min = r.debit_ajutage_min_ls
        self.assertIsNotNone(q_min)
        self.assertGreater(q_min, 0.0)
        t = hydro._temps_vidange_pour(etude, SCENARIO_MIXTE, etude.bassin.surface_dispersion_m2,
                                      q_min, hydro.serie_projet(etude))
        self.assertLessEqual(t, 12.0 + 1e-6)
        self.assertGreater(t, 11.5)

    def test_message_de_non_conformite_dit_d_ou_se_compte_la_vidange(self):
        s = _reseau(60.0)
        s.temps_vidange_max_h = 5.0
        s.synchroniser()
        r = _fiche(s, "lotissement").resultat
        self.assertFalse(r.conforme)
        message = next(m for m in r.alertes if "Temps de vidange" in m)
        self.assertIn("fin du ruissellement", r.libelle_vidange.lower() + message)
        self.assertIn("comptée à partir de", message)


class TestAffichage(unittest.TestCase):

    def test_tuile_du_reseau(self):
        import flet as ft
        from bassin.ui.state import EtatApplication
        from bassin.ui.vues.reseau import VueReseau
        from test_ui import PageFactice, textes

        etat = EtatApplication()
        etat.systeme = _reseau(60.0)
        etat.systeme.ouvrage_courant = next(o.id for o in etat.systeme.ouvrages
                                            if "lotissement" in o.nom)
        etat.invalider()
        vue = VueReseau(PageFactice(), etat)
        controles = list(vue.construire()) + list(vue.resultats())
        contenu = " | ".join(t for c in controles for t in textes(c))
        # Les tuiles écrivent leur libellé en capitales. La vidange de l'ouvrage
        # minimal (dimensionnement) et celle de l'ouvrage projeté (simulation)
        # disent toutes deux d'où elles se comptent.
        self.assertIn("vidange de l'ouvrage minimal", contenu.lower())
        self.assertIn("après la fin du ruissellement · comptée dès 5 h 05, fin du ruissellement",
                      contenu)
        self.assertIn("vidange de l'ouvrage projeté", contenu.lower())
        del ft


if __name__ == "__main__":
    unittest.main()
