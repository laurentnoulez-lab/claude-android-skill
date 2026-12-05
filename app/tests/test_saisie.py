"""Saisie des nombres : une valeur refusée ne laisse rien dans le projet.

Audit n° 6 : la frappe de « -50 » dans la surface d'infiltration passait par
« - », lu comme 0 et écrit dans le projet ; la valeur finale étant refusée, le
projet gardait 0 et les résultats affichaient un ouvrage sans infiltration
alors que l'écran montrait le refus. Même mécanisme pour « 1500 » dans un
coefficient de ruissellement (« 1 » restait appliqué).
"""

import os
import sys
import unittest

ICI = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(os.path.dirname(ICI), "src"))

from bassin.ui import theme  # noqa: E402


def _evt(champ):
    class _Evt:
        control = champ
    return _Evt()


def _taper(champ, texte):
    """Frappe caractère par caractère, comme au clavier."""
    for i in range(1, len(texte) + 1):
        champ.value = texte[:i]
        champ.on_change(_evt(champ))


def _champ(valeur, domaine):
    projet = {"v": valeur}
    champ = theme.champ_nombre("Champ", valeur, lambda v: projet.__setitem__("v", v),
                               domaine=domaine)
    champ.update = lambda: None
    return champ, projet


class TestLecture(unittest.TestCase):

    def test_nombre_commence_n_est_pas_zero(self):
        for texte in ("-", ".", ",", "-.", "-,", "+", "1e", "1e-"):
            with self.subTest(texte=texte):
                self.assertIsNone(theme.lire_nombre(texte))
        self.assertEqual(theme.lire_nombre(""), 0.0)
        self.assertEqual(theme.lire_nombre("  "), 0.0)
        self.assertEqual(theme.lire_nombre("-0,5"), -0.5)
        self.assertEqual(theme.lire_nombre("1 234,5"), 1234.5)


class TestChampSimple(unittest.TestCase):

    def test_valeur_negative_refusee_garde_l_ancienne(self):
        champ, projet = _champ(150.0, "surface_dispersion_m2")
        champ.on_focus(_evt(champ))
        champ.value = ""
        _taper(champ, "-50")
        self.assertEqual(projet["v"], 150.0, "l'étape « - » ne doit pas écrire 0")
        champ.on_blur(_evt(champ))
        self.assertEqual(projet["v"], 150.0)
        self.assertEqual(champ.error_text, "La valeur ne peut pas être inférieure à 0 m² "
                                           "(une surface ne peut pas être négative).")
        self.assertEqual(champ.value, "-50")

    def test_etape_intermediaire_annulee(self):
        champ, projet = _champ(0.6, "coefficient")
        champ.on_focus(_evt(champ))
        champ.value = ""
        _taper(champ, "1500")
        self.assertEqual(projet["v"], 0.6, "« 1 » ne doit pas rester appliqué")
        champ.on_blur(_evt(champ))
        self.assertEqual(projet["v"], 0.6)
        self.assertIsNotNone(champ.error_text)

    def test_correction_apres_refus(self):
        champ, projet = _champ(150.0, "surface_dispersion_m2")
        _taper(champ, "-50")
        champ.on_blur(_evt(champ))
        champ.on_focus(_evt(champ))
        champ.value = ""
        _taper(champ, "80")
        champ.on_blur(_evt(champ))
        self.assertEqual(projet["v"], 80.0)
        self.assertFalse(champ.error_text)
        # La nouvelle valeur devient la référence d'un refus ultérieur.
        champ.on_focus(_evt(champ))
        champ.value = ""
        _taper(champ, "-3")
        champ.on_blur(_evt(champ))
        self.assertEqual(projet["v"], 80.0)

    def test_saisie_valide_ecrite_au_fil_de_la_frappe(self):
        champ, projet = _champ(150.0, "surface_dispersion_m2")
        champ.value = ""
        _taper(champ, "200")
        self.assertEqual(projet["v"], 200.0)
        champ.on_blur(_evt(champ))
        self.assertEqual(projet["v"], 200.0)

    def test_tiret_seul_est_signale(self):
        champ, projet = _champ(150.0, "surface_dispersion_m2")
        champ.value = "-"
        champ.on_change(_evt(champ))
        champ.on_blur(_evt(champ))
        self.assertEqual(champ.error_text, theme.NOMBRE_INVALIDE)
        self.assertEqual(projet["v"], 150.0)

    def test_le_motif_du_refus_n_est_pas_coupe(self):
        champ, _ = _champ(0.0, "surface_dispersion_m2")
        self.assertGreaterEqual(champ.error_max_lines or 1, 2)


class TestChampsConvertis(unittest.TestCase):

    def _k(self, valeur=1e-5):
        projet = {"k": valeur}
        a, b = theme.champs_convertis("K", "m/s", valeur, "soit", "mm/h", 3.6e6,
                                      lambda v: projet.__setitem__("k", v),
                                      domaine="k_infiltration_ms")[:2]
        a.update = b.update = lambda: None
        return a, b, projet

    def test_refus_dans_l_un_retablit_les_deux(self):
        a, b, projet = self._k()
        b.value = ""
        _taper(b, "-36")
        b.on_blur(_evt(b))
        self.assertEqual(projet["k"], 1e-5)
        self.assertAlmostEqual(theme.lire_nombre(a.value), 1e-5)
        self.assertIsNotNone(b.error_text)

    def test_erreur_effacee_quand_le_jumeau_retablit_la_valeur(self):
        a, b, projet = self._k()
        a.value = "abc"
        a.on_blur(_evt(a))
        self.assertEqual(a.error_text, theme.NOMBRE_INVALIDE)
        b.value = ""
        _taper(b, "72")
        b.on_blur(_evt(b))
        self.assertAlmostEqual(projet["k"], 2e-5)
        self.assertAlmostEqual(theme.lire_nombre(a.value), 2e-5)
        self.assertFalse(a.error_text, "le motif du refus ne doit pas rester affiché")

    def test_unite_de_saisie_conservee(self):
        """Avec ``appliquer_b``, un refus dans le second champ y rétablit sa valeur."""
        traces = []
        a, b = theme.champs_convertis("Débit", "l/s", 2.0, "soit", "l/s/ha", 5.0,
                                      lambda v: traces.append(("a", v)),
                                      appliquer_b=lambda v: traces.append(("b", v)),
                                      domaine="debit_ajutage_ls")[:2]
        a.update = b.update = lambda: None
        b.value = ""
        _taper(b, "15")
        self.assertEqual(traces[-1], ("b", 15.0))
        b.value = "-15"
        b.on_change(_evt(b))
        b.on_blur(_evt(b))
        # Rétabli dans l'unité de saisie, à sa valeur d'origine (2 l/s × 5).
        self.assertEqual(traces[-1], ("b", 10.0))
        self.assertTrue(b.error_text)


if __name__ == "__main__":
    unittest.main()
