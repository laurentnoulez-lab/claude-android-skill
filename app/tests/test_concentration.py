"""Grands bassins versants : inégale répartition (k) et temps de concentration.

Les valeurs attendues ne sont pas relues dans le moteur : elles sont recalculées
ici, soit par une formule fermée, soit par un intégrateur à pas fin écrit à part
— le même raisonnement que le cours, sans rien partager avec le code testé.
"""

import json
import math
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "src"))

from bassin.core import concentration, exemple, hydro, reseau, simulation  # noqa: E402
from bassin.core.model import SCENARIO_TEMPORISATION, SurfaceIncidente  # noqa: E402


def _fraction(loi, tau, tc):
    """Surface contributive a(τ), écrite d'après l'énoncé des trois lois."""
    if tau <= 0:
        return 0.0
    if loi == "aucune" or tc <= 0 or tau >= tc:
        return 1.0
    return tau / tc if loi == "lineaire" else (tau / tc) ** 2


def _pic_reference(q0, D, loi, tc, retard, q_sortie, dt=0.005):
    """Volume maximal stocké [m³] — pas de temps fin, débit de fuite constant."""
    v = vmax = 0.0
    t = 0.0
    while t < retard + D + tc + 1.0:
        m = t + dt / 2
        q = q0 * (_fraction(loi, m - retard, tc) - _fraction(loi, m - retard - D, tc))
        v = max(v + (q - q_sortie) * dt * 60.0 / 1000.0, 0.0)
        vmax = max(vmax, v)
        t += dt
    return vmax


def _systeme_un_versant(aire=60000.0, c=0.6, debit=10.0):
    s = reseau.systeme_neuf()
    bv = s.bassins_versants[0]
    for x in bv.surfaces:
        x.aire_m2 = 0.0
    bv.surfaces.append(SurfaceIncidente("essai", c, aire))
    o = s.ouvrages[0]
    o.scenario = SCENARIO_TEMPORISATION
    o.etude.debit_ajutage_ls = debit
    o.etude.surface_infiltration_m2 = 0.0
    s.synchroniser()
    return s, bv, o


class TestFormules(unittest.TestCase):
    def test_gaudin(self):
        # k = S^-0,0625, S en hectares ; k = 1 jusqu'à 1 ha.
        self.assertEqual(concentration.k_gaudin(5000.0), 1.0)
        self.assertEqual(concentration.k_gaudin(10000.0), 1.0)
        self.assertAlmostEqual(concentration.k_gaudin(100000.0), 10 ** -0.0625, places=12)
        self.assertAlmostEqual(concentration.k_gaudin(1e6), 100 ** -0.0625, places=12)
        self.assertAlmostEqual(concentration.k_gaudin(1e6), 0.7499, places=4)

    def test_fractions(self):
        for loi in ("lineaire", "parabolique"):
            for tau in (-5.0, 0.0, 7.5, 15.0, 29.9, 30.0, 60.0):
                self.assertAlmostEqual(concentration.fraction_contributive(loi, tau, 30.0),
                                       _fraction(loi, tau, 30.0), places=12)

    def test_tc_et_retard_calcules(self):
        # t_c = t_ev + L / V ; 900 m à 1,5 m/s = 10 min.
        self.assertAlmostEqual(concentration.tc_calcule_min(5.0, 900.0, 1.5), 15.0)
        self.assertAlmostEqual(concentration.retard_calcule_min(1200.0, 2.0), 10.0)

    def test_conservation_du_volume(self):
        # Ni la forme ni le décalage ne créent ou ne perdent d'eau :
        # V = k · h · A_pondérée.
        for loi, tc, r in (("aucune", 0, 20), ("lineaire", 45, 0), ("lineaire", 45, 12),
                           ("parabolique", 90, 0), ("parabolique", 120, 30)):
            for D in (10.0, 45.0, 60.0, 61.0, 400.0):
                spec = concentration.Ruissellement("bv", 36000.0, k=0.9, k_duree_max_min=60.0,
                                                   loi=loi, tc_min=tc, retard_min=r)
                k = 0.9 if D <= 60.0 else 1.0
                self.assertAlmostEqual(concentration.volume_m3(spec, 20.0, D),
                                       k * 20.0 / 1000.0 * 36000.0, places=6,
                                       msg=f"{loi} tc={tc} r={r} D={D}")

    def test_k_limite_en_duree(self):
        spec = concentration.Ruissellement("bv", 1.0, k=0.8, k_duree_max_min=60.0)
        self.assertEqual(spec.k_pour(30.0), 0.8)
        self.assertEqual(spec.k_pour(60.0), 0.8)
        self.assertEqual(spec.k_pour(60.5), 1.0)

    def test_sans_option_aucune_specification(self):
        s, bv, _ = _systeme_un_versant()
        self.assertIsNone(concentration.specification(bv))
        # Des valeurs encodées mais non activées ne changent rien.
        bv.tc_min, bv.retard_min, bv.k_manuel = 40.0, 10.0, 0.5
        self.assertIsNone(concentration.specification(bv))
        self.assertFalse(bv.grand_bassin)
        # Une surface inférieure à 1 ha garde k = 1 : rien à faire non plus.
        bv.k_actif = True
        bv.surfaces[-1].aire_m2 = 8000.0
        self.assertIsNone(concentration.specification(bv))


class TestMoteur(unittest.TestCase):
    def test_pointe_contre_reference(self):
        cas = (("lineaire", 30.0, 0.0), ("parabolique", 30.0, 0.0),
               ("lineaire", 45.0, 15.0), ("parabolique", 90.0, 20.0), ("aucune", 0.0, 30.0))
        for loi, tc, r in cas:
            s, bv, o = _systeme_un_versant()
            bv.loi_concentration, bv.tc_min = loi, tc
            bv.retard_actif, bv.retard_min = r > 0, r
            s.synchroniser()
            for D, h in ((20.0, 14.0), (60.0, 24.0), (180.0, 34.0)):
                moteur = hydro.volume_pointe_amont(o.etude, D, h, 0.0, 10.0, 0.0)
                q0 = h * 36000.0 / (D * 60.0)
                attendu = _pic_reference(q0, D, loi, tc, r, 10.0)
                self.assertAlmostEqual(moteur, attendu, delta=attendu * 1e-3 + 1e-3,
                                       msg=f"{loi} tc={tc} r={r} D={D}")

    def test_loi_lineaire_formule_fermee(self):
        # D ≥ t_c, fuite q < q0 : V = (q0 − q)·D − q·t_c + q²·t_c / q0.
        s, bv, o = _systeme_un_versant()
        bv.loi_concentration, bv.tc_min = "lineaire", 40.0
        s.synchroniser()
        D, h, q = 120.0, 30.0, 25.0
        q0 = h * 36000.0 / (D * 60.0)
        attendu = ((q0 - q) * D - q * 40.0 + q * q * 40.0 / q0) * 60.0 / 1000.0
        self.assertAlmostEqual(hydro.volume_pointe_amont(o.etude, D, h, 0.0, q, 0.0),
                               attendu, delta=attendu * 5e-4)

    def test_decalage_seul_ne_change_pas_un_bassin_isole(self):
        # Un seul bassin versant, décalé : le bassin reçoit la même eau, plus tard.
        s, bv, o = _systeme_un_versant()
        sans = hydro.dimensionner(o.etude, SCENARIO_TEMPORISATION, avec_minima=False)
        bv.retard_actif, bv.retard_min = True, 25.0
        s.synchroniser()
        avec = hydro.dimensionner(o.etude, SCENARIO_TEMPORISATION, avec_minima=False)
        self.assertAlmostEqual(avec.volume_m3, sans.volume_m3, delta=sans.volume_m3 * 1e-6)
        self.assertEqual(avec.grands_bassins, (bv.nom,))
        self.assertEqual(sans.grands_bassins, ())

    def test_k_reduit_le_volume_et_lissage_aussi(self):
        s, bv, o = _systeme_un_versant(aire=200000.0, debit=40.0)
        base = hydro.dimensionner(o.etude, SCENARIO_TEMPORISATION, avec_minima=False).volume_m3
        bv.k_actif, bv.k_duree_max_min = True, 1440.0
        s.synchroniser()
        avec_k = hydro.dimensionner(o.etude, SCENARIO_TEMPORISATION, avec_minima=False).volume_m3
        self.assertLess(avec_k, base)
        bv.loi_concentration, bv.tc_min = "lineaire", 60.0
        s.synchroniser()
        avec_tc = hydro.dimensionner(o.etude, SCENARIO_TEMPORISATION, avec_minima=False).volume_m3
        self.assertLess(avec_tc, avec_k)

    def test_reseau_identique_sans_option(self):
        a = exemple.systeme_demonstration()
        b = exemple.systeme_demonstration()
        for bv in b.bassins_versants:
            bv.tc_min, bv.retard_min, bv.k_manuel, bv.k_duree_max_min = 40.0, 10.0, 0.5, 30.0
            bv.tc_longueur_m, bv.retard_longueur_m = 800.0, 500.0
        va = [(f.ouvrage.nom, f.resultat.volume_m3) for f in reseau.dimensionner(a)]
        vb = [(f.ouvrage.nom, f.resultat.volume_m3) for f in reseau.dimensionner(b)]
        self.assertEqual(va, vb)

    def test_simulation_composantes_et_bilan(self):
        s, bv, o = _systeme_un_versant()
        bv.loi_concentration, bv.tc_min = "parabolique", 30.0
        bv.retard_actif, bv.retard_min = True, 10.0
        s.synchroniser()
        o.etude.bassin.volume_total_m3 = 500.0
        o.etude.bassin.debit_ajutage_ls = 10.0
        res = simulation.simuler(o.etude, o.etude.bassin, 24.0, 60.0)
        noms = [nom for nom, _ in res.composantes]
        self.assertIn(bv.nom, noms)
        self.assertAlmostEqual(res.volume_ruissele_m3, 24.0 / 1000.0 * 36000.0, places=3)
        # Le débit entrant reste nul pendant le décalage.
        self.assertEqual([p.q_entrant_ls for p in res.pas if p.t_min < 10.0 - 1e-9],
                         [0.0] * sum(1 for p in res.pas if p.t_min < 10.0 - 1e-9))


class TestEnregistrement(unittest.TestCase):
    def test_aller_retour_json(self):
        s, bv, _ = _systeme_un_versant()
        bv.k_actif, bv.k_mode, bv.k_manuel, bv.k_duree_max_min = True, "manuel", 0.85, 90.0
        bv.loi_concentration, bv.tc_calcule = "parabolique", True
        bv.tc_ev_min, bv.tc_longueur_m, bv.tc_vitesse_ms = 6.0, 1500.0, 1.2
        bv.retard_actif, bv.retard_calcule = True, True
        bv.retard_longueur_m, bv.retard_vitesse_ms = 700.0, 1.4
        relu = reseau.Systeme.from_dict(json.loads(json.dumps(s.to_dict())))
        bv2 = relu.bassins_versants[0]
        for champ in ("k_actif", "k_mode", "k_manuel", "k_duree_max_min", "loi_concentration",
                      "tc_calcule", "tc_ev_min", "tc_longueur_m", "tc_vitesse_ms",
                      "retard_actif", "retard_calcule", "retard_longueur_m",
                      "retard_vitesse_ms"):
            self.assertEqual(getattr(bv2, champ), getattr(bv, champ), champ)
        self.assertEqual(concentration.specification(bv2), concentration.specification(bv))

    def test_ancien_fichier_sans_les_champs(self):
        s, bv, _ = _systeme_un_versant()
        donnees = s.to_dict()
        for v in donnees["bassins_versants"]:
            for champ in list(v):
                if champ.startswith(("k_", "tc_", "retard_", "loi_")):
                    del v[champ]
        relu = reseau.Systeme.from_dict(donnees)
        self.assertFalse(relu.bassins_versants[0].grand_bassin)

    def test_valeur_hors_domaine_signalee(self):
        s, bv, _ = _systeme_un_versant()
        bv.tc_min = -5.0
        self.assertFalse(any("concentration" in m.lower() for m in s.anomalies()))
        bv.loi_concentration = "lineaire"
        self.assertTrue(any("concentration" in m.lower() for m in s.anomalies()))


if __name__ == "__main__":
    unittest.main()


class TestInterface(unittest.TestCase):
    """Le volet « grand bassin versant » se construit dans toutes ses variantes."""

    def setUp(self):
        sys.path.insert(0, str(Path(__file__).resolve().parent))
        from bassin.ui.state import EtatApplication

        self.etat = EtatApplication()
        self.etat.systeme = exemple.systeme_demonstration()
        self.etat.systeme.synchroniser()
        self.etat.invalider()

    def _vue(self):
        import flet.canvas as cv
        from test_ui import PageFactice, textes
        from bassin.ui.vues.versants import VueVersants

        vue = VueVersants(PageFactice(), self.etat)
        vue.afficher()
        return vue, textes(vue.corps), cv

    def test_replie_par_defaut_et_sans_effet(self):
        _, lus, _ = self._vue()
        self.assertTrue(any("Grand bassin versant" in t for t in lus))
        self.assertTrue(any("ruisselle d'un bloc" in t for t in lus))
        self.assertFalse(any("Coefficient d'inégale répartition" in t for t in lus))

    def test_toutes_les_variantes(self):
        bv = self.etat.systeme.bassins_versants[0]
        for k_mode in ("gaudin", "manuel", "gaudin_reseau", "fruhling"):
            for loi in ("aucune", "lineaire", "parabolique"):
                for calcule in (False, True):
                    bv.k_actif, bv.k_mode = True, k_mode
                    bv.loi_concentration, bv.tc_min, bv.tc_calcule = loi, 30.0, calcule
                    bv.tc_longueur_m, bv.longueur_bv_m = 900.0, 400.0
                    bv.retard_actif, bv.retard_calcule, bv.retard_min = True, calcule, 12.0
                    bv.retard_longueur_m = 600.0
                    self.etat.invalider()
                    vue, lus, cv = self._vue()
                    self.assertTrue(any("Inégale répartition : k =" in t for t in lus))
                    self.assertTrue(any("Décalage retenu" in t for t in lus))
                    if loi != "aucune":
                        self.assertTrue(any("t_c retenu" in t for t in lus), (k_mode, loi))

    def test_resume_a_la_francaise(self):
        bv = self.etat.systeme.bassins_versants[0]
        bv.loi_concentration, bv.tc_calcule = "lineaire", True
        bv.tc_ev_min, bv.tc_longueur_m, bv.tc_vitesse_ms = 5.0, 900.0, 1.5
        lignes = concentration.details(bv)
        self.assertEqual(lignes, ["Concentration linéaire : t_c = 15,0 min "
                                  "(t_ev + L / V = 5,0 + 900 / (1,50 × 60))"])


class TestRapports(unittest.TestCase):
    """Les trois rapports décrivent les bassins versants étendus et leurs hydrogrammes."""

    @classmethod
    def setUpClass(cls):
        import tempfile
        from bassin.ui.state import EtatApplication
        from bassin.reports import docx_report, pdf_report, xlsx_report

        etat = EtatApplication()
        etat.systeme = exemple.systeme_demonstration()
        bv = etat.systeme.bassins_versants[0]
        bv.loi_concentration, bv.tc_min = "parabolique", 30.0
        bv.retard_actif, bv.retard_min = True, 10.0
        etat.systeme.synchroniser()
        etat.invalider()
        cls.nom_bv = bv.nom
        cls.dossier = etat.dossier()
        cls.rep = tempfile.mkdtemp()
        cls.pdf = pdf_report.ecrire(cls.dossier, str(Path(cls.rep) / "r.pdf"))
        cls.docx = docx_report.ecrire(cls.dossier, str(Path(cls.rep) / "r.docx"))
        cls.xlsx = xlsx_report.ecrire(cls.dossier, str(Path(cls.rep) / "r.xlsx"))

    def test_word_decrit_la_methode_et_les_options(self):
        import re
        import zipfile

        xml = zipfile.ZipFile(self.docx).read("word/document.xml").decode()
        texte = re.sub("<[^>]+>", "", xml)
        self.assertIn("Bassins versants étendus", texte)
        self.assertIn("Concentration parabolique (élargissement vers l'amont) : t_c = 30,0 min", texte)
        self.assertIn("Décalage : r = 10,0 min", texte)

    def test_classeur_series_et_graphiques(self):
        import openpyxl

        wb = openpyxl.load_workbook(self.xlsx)
        feuilles = [n for n in wb.sheetnames if n.startswith("Simulation")]
        self.assertTrue(feuilles)
        entetes = [[c.value for c in wb[n][4]] for n in feuilles]
        self.assertTrue(any(f"{self.nom_bv} [l/s]" in e for e in entetes))
        for n in feuilles:
            self.assertEqual(len(wb[n]._charts), 2)
        # Le volume de l'ouvrage concerné vient du moteur, et le classeur le dit.
        lignes = [c.value for n in wb.sheetnames if n.startswith("Scénarios")
                  for ligne in wb[n].iter_rows() for c in ligne if isinstance(c.value, str)]
        self.assertTrue(any("hydrogrammes des bassins versants compris" in v for v in lignes))


class TestCours(unittest.TestCase):
    """Valeurs du cours ISILL (« Deuxième partie — Dimensionnement des collecteurs EP »,
    §5, tableau des coefficients d'inégale répartition, colonne Gaudin)."""

    def test_gaudin_reproduit_le_tableau_du_cours(self):
        for s_ha, k_cours in ((5, 0.90), (10, 0.86), (20, 0.83), (30, 0.81), (50, 0.78)):
            self.assertAlmostEqual(concentration.k_gaudin(s_ha * 1e4), k_cours, delta=0.006,
                                   msg=f"S = {s_ha} ha")

    def test_avertissements_du_cours(self):
        s, bv, _ = _systeme_un_versant()
        bv.k_actif = True
        self.assertEqual(concentration.avertissements(bv), [])
        bv.k_mode, bv.k_manuel = "manuel", 0.70           # sous la borne de Nonclercq
        bv.k_duree_max_min = 240.0                          # au-delà d'une averse d'orage
        avis = concentration.avertissements(bv)
        self.assertEqual(len(avis), 2)
        self.assertTrue(any("0,75" in a for a in avis))
        self.assertTrue(any("90 à 120 min" in a for a in avis))
        self.assertTrue(set(avis) <= set(s.anomalies()))
