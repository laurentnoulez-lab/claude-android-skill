"""Version 4.0 : réseau de dimensionnement et réseau de simulation séparés.

Les bassins versants et les données communes sont partagés ; chaque module a ses
ouvrages et ses raccordements. Le réseau de dimensionnement porte, pour chaque
ouvrage non figé, son **ouvrage minimal**, recalculé de l'amont vers l'aval.
"""

import json
import os
import sys
import tempfile
import unittest

ICI = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(os.path.dirname(ICI), "src"))
sys.path.insert(0, ICI)

from bassin.core import exemple, rainfall, reseau  # noqa: E402
from bassin.ui.state import EtatApplication  # noqa: E402
import reference_independante as ref  # noqa: E402


def _etat():
    e = EtatApplication()
    e.systeme = exemple.systeme_demonstration()
    e.invalider()
    return e


def _o(systeme, mot):
    return next(o for o in systeme.ouvrages if mot in o.nom)


class TestCascadeDesOuvragesMinimaux(unittest.TestCase):

    def test_les_ouvrages_prennent_leur_forme_minimale(self):
        e = _etat()
        dim = e.reseau_dimensionnement
        for f in reseau.dimensionner(dim):
            with self.subTest(ouvrage=f.nom):
                b = f.ouvrage.etude.bassin
                self.assertAlmostEqual(b.volume_total_m3, f.volume_minimal_m3, delta=0.01)
                self.assertEqual(b.volume_sous_ajutage_m3, 0.0)   # scénario « mixte »
                self.assertEqual(f.simulation.volume_debordement_m3, 0.0)

    def test_l_aval_est_dimensionne_sur_l_amont_minimal(self):
        """Démo : 116,3 m³ avec l'amont encodé (95 m³, 10 m³ sous l'axe) ;
        118,2 m³ avec l'amont minimal, dont l'ajutage au fond restitue plus tôt."""
        e = _etat()
        e.choisir_module(reseau.SIMULATION)
        v3 = _o(e.systeme, "voirie")
        self.assertAlmostEqual(e.fiche(v3.id).volume_minimal_m3, 116.297, places=2)
        e.choisir_module(reseau.DIMENSIONNEMENT)
        v4 = _o(e.systeme, "voirie")
        self.assertAlmostEqual(e.fiche(v4.id).volume_minimal_m3, 118.231, places=2)

    def test_contre_l_integrateur_de_reference(self):
        """Le volume minimal de chaque ouvrage du réseau de dimensionnement est le
        maximum, sur les durées, du volume stocké par un intégrateur indépendant
        (amont représenté par son ouvrage minimal)."""
        e = _etat()
        dim = e.reseau_dimensionnement
        src = rainfall.SourcePluie(dim.commune_ins, dim.periode_retour, dim.source_pluie)
        for f in reseau.dimensionner(dim, avec_minima=False):
            res = f.resultat
            meilleur = 0.0
            for D in (res.duree_critique_min - 20, res.duree_critique_min,
                      res.duree_critique_min + 20):
                temps, series, _ = ref.simuler(dim, D, src.hauteur(D), D + 900)
                meilleur = max(meilleur, series[f.ouvrage.id].vmax)
                if D == res.duree_critique_min:
                    a_dcrit = series[f.ouvrage.id].vmax
            with self.subTest(ouvrage=f.nom):
                self.assertAlmostEqual(a_dcrit, res.volume_m3, delta=0.003 * res.volume_m3 + 0.05)
                self.assertLessEqual(meilleur, res.volume_m3 * 1.003 + 0.05)

    def test_un_ouvrage_existant_fige_deborde_vers_l_aval(self):
        e = _etat()
        e.choisir_module(reseau.DIMENSIONNEMENT)
        amont = _o(e.systeme, "lotissement")
        amont.existant = True
        amont.etude.bassin.volume_total_m3 = 30.0
        e.invalider()
        fa = e.fiche(amont.id)
        self.assertAlmostEqual(e.systeme.ouvrage(amont.id).etude.bassin.volume_total_m3, 30.0)
        self.assertGreater(fa.simulation.volume_debordement_m3, 0.0)
        aval = e.fiche(_o(e.systeme, "voirie").id)
        self.assertGreater(aval.volume_minimal_m3, 118.231 + 10.0)

    def test_scenario_seuil_garde_son_volume_sous_l_axe(self):
        e = _etat()
        e.choisir_module(reseau.DIMENSIONNEMENT)
        o = _o(e.systeme, "voirie")
        o.scenario = reseau.SCENARIO_SEUIL
        o.v_sous_seuil_m3 = 20.0
        e.invalider()
        e.fiches
        self.assertEqual(e.systeme.ouvrage(o.id).etude.bassin.volume_sous_ajutage_m3, 20.0)
        o.scenario = reseau.SCENARIO_MIXTE
        e.invalider()
        e.fiches
        self.assertEqual(e.systeme.ouvrage(o.id).etude.bassin.volume_sous_ajutage_m3, 0.0)
        self.assertEqual(o.v_sous_seuil_m3, 20.0)      # la donnée reste


class TestCopiesEntreReseaux(unittest.TestCase):

    def test_simulation_depuis_le_dimensionnement(self):
        e = _etat()
        minimaux = {f.ouvrage.id: f.volume_minimal_m3
                    for f in reseau.dimensionner(e.reseau_dimensionnement)}
        sim = e.reprendre_reseau(reseau.DIMENSIONNEMENT)
        self.assertIs(sim, e.reseau_simulation)
        for o in sim.ouvrages:
            with self.subTest(ouvrage=o.nom):
                v = o.etude.bassin.volume_total_m3
                self.assertGreaterEqual(v, minimaux[o.id] * 1.1 - 1e-9)
                self.assertLess(v, minimaux[o.id] * 1.1 + 0.1 + 1e-9)
                self.assertFalse(o.existant)
        e.choisir_module(reseau.SIMULATION)
        self.assertTrue(all(f.suffisant for f in e.fiches))

    def test_dimensionnement_depuis_la_simulation(self):
        e = _etat()
        e.choisir_module(reseau.DIMENSIONNEMENT)
        o = _o(e.systeme, "voirie")
        o.scenario = reseau.SCENARIO_TEMPORISATION
        o.existant = False
        _o(e.systeme, "lotissement").existant = True
        e.invalider()
        e.choisir_module(reseau.SIMULATION)
        _o(e.systeme, "voirie").etude.bassin.debit_ajutage_ls = 3.0
        e.invalider()
        dim = e.reprendre_reseau(reseau.SIMULATION)
        self.assertEqual(_o(dim, "voirie").scenario, reseau.SCENARIO_TEMPORISATION)
        self.assertTrue(_o(dim, "lotissement").existant)
        self.assertEqual(_o(dim, "voirie").etude.debit_ajutage_ls, 3.0)


class TestDonneesCommunes(unittest.TestCase):

    def test_pluie_et_bassins_versants_partages(self):
        e = _etat()
        e.choisir_module(reseau.DIMENSIONNEMENT)
        e.definir("periode_retour", 50)
        e.systeme.bassins_versants[0].surfaces[7].aire_m2 = 1800.0
        e.invalider()
        e.choisir_module(reseau.SIMULATION)
        self.assertEqual(e.systeme.periode_retour, 50)
        self.assertEqual(e.systeme.bassins_versants[0].surfaces[7].aire_m2, 1800.0)

    def test_raccordements_propres_a_chaque_reseau(self):
        e = _etat()
        bv = e.systeme.bassins_versants[1]
        e.raccorder(bv.id, reseau.DIMENSIONNEMENT, reseau.VERS_EXUTOIRE)
        self.assertEqual(e.raccordement(bv.id, reseau.DIMENSIONNEMENT), reseau.VERS_EXUTOIRE)
        self.assertNotEqual(e.raccordement(bv.id, reseau.SIMULATION), reseau.VERS_EXUTOIRE)
        e.choisir_module(reseau.DIMENSIONNEMENT)
        self.assertEqual(e.systeme.versant(bv.id).bassin_id, reseau.VERS_EXUTOIRE)

    def test_un_bassin_versant_ajoute_existe_dans_les_deux_reseaux(self):
        e = _etat()
        e.choisir_module(reseau.DIMENSIONNEMENT)
        bv = e.ajouter_versant("Parking")
        self.assertIsNotNone(e.reseau_simulation.versant(bv.id))
        self.assertEqual(e.raccordement(bv.id, reseau.SIMULATION), bv.bassin_id)

    def test_versant_ajoute_en_simulation_vers_un_ouvrage_propre(self):
        """Raccordé à un ouvrage qui n'existe qu'en simulation, le bassin versant
        se rejette à l'exutoire dans le réseau de dimensionnement — jamais
        « nulle part », qui y faisait surgir une alerte."""
        e = _etat()
        e.choisir_module(reseau.SIMULATION)
        o = e.ajouter_ouvrage()
        bv = e.ajouter_versant("Gros pet", o.id)
        e.raccorder(bv.id, reseau.SIMULATION, o.id)
        self.assertEqual(e.raccordement(bv.id, reseau.SIMULATION), o.id)
        self.assertEqual(e.raccordement(bv.id, reseau.DIMENSIONNEMENT), reseau.VERS_EXUTOIRE)
        self.assertEqual(e.reseau_dimensionnement.anomalies(), [])


class TestPersistance(unittest.TestCase):

    def test_les_deux_reseaux_se_rechargent(self):
        e = _etat()
        e.reprendre_reseau(reseau.DIMENSIONNEMENT)
        e.choisir_module(reseau.DIMENSIONNEMENT)
        _o(e.systeme, "voirie").scenario = reseau.SCENARIO_TEMPORISATION
        e.invalider()
        chemin = e.exporter_vers(os.path.join(tempfile.mkdtemp(), "p.json"))
        with open(chemin, encoding="utf-8") as fh:
            donnees = json.load(fh)
        self.assertEqual(donnees["version"], 4)
        self.assertIn("dimensionnement", donnees)
        e2 = EtatApplication()
        e2.importer_fichier(chemin)
        self.assertEqual(_o(e2.reseau_dimensionnement, "voirie").scenario,
                         reseau.SCENARIO_TEMPORISATION)
        self.assertEqual([o.etude.bassin.volume_total_m3 for o in e2.reseau_simulation.ouvrages],
                         [o.etude.bassin.volume_total_m3 for o in e.reseau_simulation.ouvrages])

    def test_un_projet_v3_alimente_les_deux_modules(self):
        """Un fichier de la version 3 (un seul réseau) : il devient le réseau de
        simulation tel quel et le point de départ du dimensionnement."""
        e = _etat()
        v3 = json.dumps({"application": "HydroBassin", "version": 2,
                         "systeme": exemple.systeme_demonstration().to_dict()})
        e2 = EtatApplication()
        e2.importer_texte(v3)
        self.assertEqual([o.etude.bassin.volume_total_m3 for o in e2.reseau_simulation.ouvrages],
                         [o.etude.bassin.volume_total_m3 for o in e.reseau_simulation.ouvrages])
        self.assertEqual(len(e2.reseau_dimensionnement.ouvrages), 2)

    def test_annuler_restitue_les_deux_reseaux(self):
        e = _etat()
        avant = e._photographie()
        e.clore_le_geste()
        e.reprendre_reseau(reseau.DIMENSIONNEMENT)
        self.assertNotEqual(e._photographie(), avant)
        e.annuler()
        self.assertEqual(json.loads(e._photographie())["simulation"],
                         json.loads(avant)["simulation"])


if __name__ == "__main__":
    unittest.main()


# ---------------------------------------------------------------------------
# Interface
# ---------------------------------------------------------------------------
def _textes_de(controles):
    from test_ui import textes
    return " | ".join(t for c in controles for t in textes(c))


class TestPlaquettes(unittest.TestCase):

    def setUp(self):
        from test_ui import PageFactice
        self.page = PageFactice()
        self.etat = _etat()

    def test_dimensionnement_sans_ouvrage_encode(self):
        """Le module Dimensionnement ne parle que d'ouvrages minimaux."""
        from bassin.ui.vues.module import VueModuleDimensionnement
        m = VueModuleDimensionnement(self.page, self.etat)
        self.assertEqual(m.libelles, ["Réseau", "Ouvrage", "Ajutage", "Table QDF"])
        for rang in range(4):
            m.courante = rang
            texte = _textes_de([m.afficher()])
            with self.subTest(sous_plaquette=m.libelles[rang]):
                self.assertEqual(self.etat.module, reseau.DIMENSIONNEMENT)
                for interdit in ("pour l'ouvrage projeté", "Ouvrage projeté", "Reprendre le dimensionnement",
                                 "encodés /"):
                    self.assertNotIn(interdit, texte)
        m.courante = 0
        texte = _textes_de([m.afficher()])
        self.assertIn("Réseau à dimensionner", texte)
        self.assertIn("118,2", texte)
        self.assertIn("Reprendre le réseau de la simulation", texte)

    def test_ouvrage_fige_montre_ses_caracteristiques(self):
        from bassin.ui.vues.module import VueModuleDimensionnement
        self.etat.choisir_module(reseau.DIMENSIONNEMENT)
        o = _o(self.etat.systeme, "lotissement")
        o.existant = True
        self.etat.choisir_ouvrage(o.id)
        m = VueModuleDimensionnement(self.page, self.etat)
        m.courante = 1
        texte = _textes_de([m.afficher()])
        self.assertIn("Ouvrage existant figé — caractéristiques réelles", texte)
        self.assertIs(m._vue, m.vue_existant)

    def test_simulation_sans_dimensionnement(self):
        """Le module Simulation ne parle que d'ouvrages encodés."""
        from bassin.ui.vues.module import VueModuleSimulation
        m = VueModuleSimulation(self.page, self.etat)
        self.assertEqual(m.libelles, ["Réseau", "Ouvrage", "Système", "Table QDF"])
        for rang in range(4):
            m.courante = rang
            texte = _textes_de([m.afficher()])
            with self.subTest(sous_plaquette=m.libelles[rang]):
                self.assertEqual(self.etat.module, reseau.SIMULATION)
                for interdit in ("Volume minimal sans surverse", "minimum du scénario",
                                 "pour l'ouvrage projeté", "Reprendre le dimensionnement",
                                 "Scénario de dimensionnement", "Volume minimal cumulé"):
                    self.assertNotIn(interdit, texte)
        m.courante = 0
        texte = _textes_de([m.afficher()])
        self.assertIn("Réseau simulé", texte)
        self.assertIn("Reprendre le réseau du dimensionnement", texte)

    def test_reprendre_le_reseau_par_le_dialogue(self):
        import flet as ft
        from bassin.ui.vues.reseau import VueReseau
        self.etat.choisir_module(reseau.SIMULATION)
        vue = VueReseau(self.page, self.etat, mode=reseau.SIMULATION)
        vue.afficher()
        vue._reprendre_reseau()
        dialogue = vue.dialogue_reprise
        self.assertIsInstance(dialogue, ft.AlertDialog)
        valider = next(b for b in dialogue.actions if isinstance(b, ft.FilledButton))
        valider.on_click(None)
        volumes = [o.etude.bassin.volume_total_m3 for o in self.etat.reseau_simulation.ouvrages]
        self.assertEqual(sorted(volumes), [73.0, 130.1])

    def test_bassins_versants_deux_raccordements(self):
        import flet as ft
        from bassin.ui.vues.versants import VueVersants
        from test_ui import _rechercher
        vue = VueVersants(self.page, self.etat)
        listes = [d for c in vue.construire() for d in _rechercher(c, ft.Dropdown)
                  if d.label and "se rejette dans" in d.label]
        libelles = {d.label for d in listes}
        self.assertEqual(libelles, {"Dimensionnement : se rejette dans",
                                    "Simulation : se rejette dans"})
        dim = next(d for d in listes if d.label.startswith("Dimensionnement"))
        dim.value = reseau.VERS_EXUTOIRE
        dim.on_change(type("E", (), {"control": dim})())
        bv = self.etat.systeme.bassins_versants[0]
        self.assertEqual(self.etat.raccordement(bv.id, reseau.DIMENSIONNEMENT),
                         reseau.VERS_EXUTOIRE)
        self.assertNotEqual(self.etat.raccordement(bv.id, reseau.SIMULATION),
                            reseau.VERS_EXUTOIRE)

    def test_projet_distingue_les_deux_modules(self):
        """La plaquette Projet dit ce qui est commun et ce que fait chaque module."""
        from bassin.ui.vues.projet import VueProjet
        v = VueProjet(self.page, self.etat)
        allees = []
        v.naviguer = allees.append
        texte = _textes_de([v.afficher()])
        for attendu in ("vaut pour les deux modules", "Commun aux deux modules",
                        "Dimensionnement", "2 bassin(s) d'orage à dimensionner",
                        "Simulation", "2 bassin(s) d'orage encodé(s), 305,0 m³ au total",
                        "Communes au dimensionnement et à la simulation"):
            self.assertIn(attendu, texte)
        from test_ui import _rechercher
        import flet as ft
        boutons = [b for b in _rechercher(v.corps, ft.Control)
                   if getattr(b, "on_click", None) is not None
                   and str(getattr(b, "text", "") or "").startswith("Ouvrir l")]
        for b in boutons:
            b.on_click(None)
        self.assertEqual([b.text for b in boutons],
                         ["Ouvrir le dimensionnement", "Ouvrir la simulation"])
        self.assertEqual(allees, ["Dimensionnement:Réseau", "Simulation:Réseau"])

    def test_cartes_du_projet_suivent_le_theme(self):
        """Un fond clair figé rendait les cartes illisibles en thème sombre."""
        from bassin.ui import theme
        from bassin.ui.vues.projet import VueProjet
        v = VueProjet(self.page, self.etat)
        for module in reseau.MODULES:
            carte = v._carte_module(module)
            self.assertNotIn(carte.bgcolor, (theme.BLEU_CLAIR, theme.GRIS_CLAIR, theme.VERT_CLAIR))

    def test_composition_du_dossier_de_simulation(self):
        """Les rubriques propres au dimensionnement sont signalées comme telles
        dans la composition d'un dossier de simulation, jamais ailleurs."""
        from bassin.ui.vues.rapport import VueRapport
        for module, attendu in ((reseau.SIMULATION, True), (reseau.DIMENSIONNEMENT, False)):
            self.etat.choisir_module(module)
            texte = _textes_de([VueRapport(self.page, self.etat).afficher()])
            with self.subTest(module=module):
                self.assertEqual("(dossier de dimensionnement seulement)" in texte, attendu)

    def test_synthese_des_deux_modules(self):
        from bassin.ui.vues.synthese_projet import VueSyntheseProjet
        texte = _textes_de(VueSyntheseProjet(self.page, self.etat).construire())
        self.assertIn("Dimensionnement — ouvrages minimaux", texte)
        self.assertIn("Simulation — système encodé", texte)
        self.assertIn("Rapprochement", texte)
        self.assertIn("184,5", texte)      # volume minimal cumulé (cascade)
        self.assertIn("305,0", texte)      # volume encodé total

    def test_dossiers_des_deux_modules(self):
        from bassin.reports import docx_report
        rep = tempfile.mkdtemp()
        import zipfile
        for module, titre in ((reseau.DIMENSIONNEMENT, "Dimensionnement d'un réseau"),
                              (reseau.SIMULATION, "Simulation d'un réseau")):
            self.etat.choisir_module(module)
            dos = self.etat.dossier()
            chemin = docx_report.ecrire(dos, os.path.join(rep, f"{module}.docx"))
            import html
            import re
            with zipfile.ZipFile(chemin) as z:
                xml = html.unescape(re.sub(r"<[^>]+>", " ",
                                           z.read("word/document.xml").decode("utf-8")))
            with self.subTest(module=module):
                self.assertIn(titre, xml)
                if module == reseau.SIMULATION:
                    self.assertNotIn("Comparaison des scénarios", xml)
                else:
                    self.assertIn("Vérification de l'ouvrage minimal", xml)
                    self.assertNotIn("ouvrage encodé", xml)


class TestDossiersParModule(unittest.TestCase):
    """Chaque dossier ne parle que de son module : pas de volume « encodé » dans
    un dimensionnement, pas d'ouvrage minimal dans une simulation."""

    def _texte_word(self, dos):
        import html
        import re
        import zipfile
        from bassin.reports import docx_report
        chemin = docx_report.ecrire(dos, os.path.join(tempfile.mkdtemp(), "d.docx"))
        with zipfile.ZipFile(chemin) as z:
            return html.unescape(re.sub(r"<[^>]+>", " ",
                                        z.read("word/document.xml").decode("utf-8")))

    def test_dossier_de_dimensionnement(self):
        from bassin.reports import dossier as mod
        e = _etat()
        e.choisir_module(reseau.DIMENSIONNEMENT)
        dos = e.dossier()
        texte, ok = mod.bandeau_reseau(dos)
        self.assertTrue(ok)
        self.assertIn("Volume minimal cumulé : 184.5 m³", texte)
        self.assertNotIn("encodé", texte)
        entete = mod.synthese_reseau(dos)[0]
        self.assertIn("V minimal [m³]", entete)
        self.assertNotIn("V encodé [m³]", entete)
        self.assertEqual(mod.notes_synthese_reseau(dos), [])
        conclusion = " ".join(t for t, _ in mod.conclusion_reseau(dos, dos.par_ouvrage()))
        self.assertIn("ouvrage minimal 118.2 m³", conclusion)
        self.assertNotIn("encodé", conclusion)
        xml = self._texte_word(dos)
        for interdit in ("Volume encodé", "V encodé", "Volume de temporisation encodé",
                         "n'est pas l'ouvrage minimal"):
            self.assertNotIn(interdit, xml)
        self.assertIn("Volume minimal cumulé des ouvrages à dimensionner", xml)
        # Un ouvrage minimal est plein par définition : ni « LIMITE » ni orange.
        statuts = [l[-1] for l in mod.synthese_simulation_systeme(dos)[1:]]
        self.assertEqual(statuts, ["Plein (minimal)"] * 2)
        for o, res in dos.simulation_systeme.resultats:
            self.assertEqual(mod.statut_affiche(dos, o, res), "OK")

    def test_dossier_de_simulation(self):
        from bassin.reports import dossier as mod
        e = _etat()
        e.choisir_module(reseau.SIMULATION)
        dos = e.dossier()
        texte, ok = mod.bandeau_reseau(dos)
        self.assertTrue(ok)
        self.assertIn("Volume encodé total : 305.0 m³", texte)
        self.assertIn("Ouvrages suffisants : 2 sur 2", texte)
        self.assertNotIn("minimal", texte)
        entete = mod.synthese_reseau(dos)[0]
        self.assertNotIn("V minimal [m³]", entete)
        self.assertIn("V requis [m³]", entete)
        self.assertEqual(mod.titre_synthese_reseau(dos), "Simulation de chaque bassin d'orage")
        conclusion = " ".join(t for t, _ in mod.conclusion_reseau(dos, dos.par_ouvrage()))
        self.assertIn("ouvrage encodé 210.0 m³ pour 120.6 m³ requis", conclusion)
        self.assertNotIn("minimal", conclusion)
        self.assertTrue(mod.lignes_pluie_critique(dos)[0].startswith(
            "Pluie la plus défavorable du système simulé"))
        xml = self._texte_word(dos)
        for interdit in ("Volume minimal cumulé", "V minimal", "ouvrage minimal",
                         "Dimensionnement de chaque bassin", "Volume de dimensionnement",
                         "n'est pas l'ouvrage minimal"):
            self.assertNotIn(interdit, xml)
        sous = dos.par_ouvrage()[0]
        texte, _ok = mod.bandeau_ouvrage(sous)
        self.assertTrue(texte.startswith("Ouvrage simulé :"))
        self.assertTrue(mod.phrases_ouvrage_projete(sous)[0].startswith("Ouvrage simulé :"))

    def test_dossier_de_dimensionnement_avec_existant_fige(self):
        from bassin.reports import dossier as mod
        e = _etat()
        e.choisir_module(reseau.DIMENSIONNEMENT)
        amont = _o(e.systeme, "lotissement")
        amont.existant = True
        amont.etude.bassin.volume_total_m3 = 30.0
        e.invalider()
        dos = e.dossier()
        texte, ok = mod.bandeau_reseau(dos)
        self.assertFalse(ok, "l'existant figé déborde : le bandeau le signale")
        self.assertIn("Existant(s) figé(s) : 1 (30.0 m³)", texte)
        fiches = {f.ouvrage.id: f for f in dos.fiches}
        self.assertTrue(mod.ligne_en_alerte(dos, fiches[amont.id]))
        ligne = next(l for l in mod.synthese_reseau(dos)[1:] if l[0] == amont.nom)
        self.assertEqual(ligne[4], "existant figé")
        self.assertEqual(ligne[5], "30.0 (réel)")
        conclusion = [t for t, _ in mod.conclusion_reseau(dos, dos.par_ouvrage())]
        self.assertTrue(any("ouvrage existant figé" in t and "déborde" in t for t in conclusion))
        sous = next(d for d in dos.par_ouvrage() if d.ouvrage_courant.id == amont.id)
        self.assertTrue(mod.bandeau_ouvrage(sous)[0].startswith("Ouvrage existant figé"))

    def test_arbre_du_reseau_par_module(self):
        """L'arbre en texte (Word, Excel) donnait « 210,0 m³ (minimum 116,3 m³) »
        dans un dossier de simulation."""
        from bassin.reports import schema
        e = _etat()
        e.choisir_module(reseau.SIMULATION)
        sim = schema.arbre_texte(e.systeme, e.fiches, "simulation")
        self.assertTrue(any("210,0 m³ encodés (requis 120,6 m³)" in l for l in sim), sim)
        self.assertFalse(any("minimum" in l for l in sim))
        e.choisir_module(reseau.DIMENSIONNEMENT)
        dim = schema.arbre_texte(e.systeme, e.fiches, "dimensionnement")
        self.assertTrue(any("ouvrage minimal 118,2 m³" in l for l in dim), dim)
        self.assertFalse(any("encod" in l or "minimum" in l for l in dim))

    def test_chapitre_d_un_existant_fige(self):
        """Un existant figé du Dimensionnement n'a ni comparaison de scénarios ni
        ajutage à dimensionner dans son chapitre."""
        e = _etat()
        e.choisir_module(reseau.DIMENSIONNEMENT)
        lot = _o(e.systeme, "lotissement")
        lot.existant = True
        e.invalider()
        dos = e.dossier()
        chapitres = {d.ouvrage_courant.id: d for d in dos.par_ouvrage()}
        cles = [r.cle for r in chapitres[lot.id].plan.ouvrage_actives()]
        self.assertNotIn("scenarios", cles)
        self.assertNotIn("ajutage", cles)
        voirie = _o(e.systeme, "voirie")
        self.assertIn("scenarios", [r.cle for r in chapitres[voirie.id].plan.ouvrage_actives()])
        xml = self._texte_word(dos)
        self.assertNotIn("n'est pas l'ouvrage minimal de ce scénario", xml)

    def test_ouvrage_minimal_nul(self):
        """Un ouvrage minimal nul (ses sorties suffisent) n'est ni « non encodé »
        ni un « ouvrage de transit » à encoder."""
        from bassin.reports import dossier as mod
        e = _etat()
        e.choisir_module(reseau.DIMENSIONNEMENT)
        voirie = _o(e.systeme, "voirie")
        for bv in e.systeme.bassins_versants:
            if bv.bassin_id == voirie.id:
                e.raccorder(bv.id, reseau.DIMENSIONNEMENT, reseau.VERS_EXUTOIRE)
        e.invalider()
        e.fiches                        # prépare les ouvrages minimaux
        self.assertEqual(e.systeme.ouvrage(voirie.id).etude.bassin.volume_total_m3, 0.0)
        self.assertEqual(e.systeme.anomalies(), [])
        dos = e.dossier()
        statuts = {l[0]: l[-1] for l in mod.synthese_simulation_systeme(dos)[1:]}
        self.assertEqual(statuts[voirie.nom], "Aucun volume nécessaire")
        xml = self._texte_word(dos)
        self.assertNotIn("NON ENCODE", xml)
        self.assertNotIn("Encodez son volume", xml)

    def test_schema_sans_ligne_en_double(self):
        """La boîte d'un existant figé qui déborde disait deux fois « déborde de
        38,1 m³ » (sa propre averse, puis celle du système)."""
        from bassin.reports import schema
        e = _etat()
        e.choisir_module(reseau.DIMENSIONNEMENT)
        lot = _o(e.systeme, "lotissement")
        lot.existant = True
        lot.etude.bassin.volume_total_m3 = 30.0
        e.invalider()
        sc = schema.construire(e.systeme, e.fiches, e.simulation_systeme, mode="dimensionnement")
        for boite in sc.boites:
            lignes = list(getattr(boite, "lignes", []))
            self.assertEqual(len(lignes), len(set(lignes)), lignes)
        boite = next(b for b in sc.boites if getattr(b, "titre", "") == lot.nom)
        self.assertEqual(sum("déborde" in l for l in boite.lignes), 1)

    def test_tableau_pdf_sans_en_tete_orphelin(self):
        """L'en-tête d'un tableau restait seul en bas de page et ses lignes
        passaient à la page suivante sans en-tête."""
        from bassin.reports.pdf_writer import Pdf
        pdf = Pdf()
        pdf.nouvelle_page()
        pdf.y = pdf.hauteur - pdf.marge - 40         # presque en bas de page
        pdf.tableau([["ENTETE_T", "B"]] + [[f"L{i}", "v"] for i in range(90)], [200, 100])
        pages = [[x for x in page if "ENTETE_T" in str(x)] for page in pdf.pages if page]
        lignes = [[x for x in page if "(L" in str(x)] for page in pdf.pages if page]
        for entetes, corps in zip(pages, lignes):
            if corps:
                self.assertEqual(len(entetes), 1, "chaque page du tableau a son en-tête")
        self.assertGreaterEqual(sum(1 for c in lignes if c), 2)

    def test_classeur_excel_annonce_son_module(self):
        import openpyxl
        from bassin.reports import xlsx_report
        e = _etat()
        for module, mot in ((reseau.DIMENSIONNEMENT, "dimensionnement"),
                            (reseau.SIMULATION, "simulation")):
            e.choisir_module(module)
            chemin = xlsx_report.ecrire(e.dossier(),
                                        os.path.join(tempfile.mkdtemp(), "c.xlsx"))
            ws = openpyxl.load_workbook(chemin)["Projet"]
            with self.subTest(module=module):
                self.assertIn(f"Réseau de {mot}", ws["A3"].value)
                self.assertIn(mot.upper(), ws["A1"].value)


class TestSimulationSansScenario(unittest.TestCase):
    """Le module Simulation ne dépend pas du scénario de dimensionnement (caché)."""

    def _projet(self, volume):
        from bassin.core.model import SurfaceIncidente
        e = _etat()
        e.choisir_module(reseau.SIMULATION)
        o = e.ajouter_ouvrage()            # hérite du scénario « mixte »
        o.etude.bassin.volume_total_m3 = volume
        o.etude.bassin.debit_ajutage_ls = 5.0
        bv = e.ajouter_versant("Gros pet", o.id)
        bv.surfaces = [SurfaceIncidente("Toiture", 1.0, 10000.0)]
        e.raccorder(bv.id, reseau.SIMULATION, o.id)
        return e, o

    def test_volume_requis_d_un_ouvrage_a_ajutage_seul(self):
        from bassin.reports import schema
        e, o = self._projet(580.0)
        f = e.fiche(o.id)
        # Le dimensionnement caché (scénario mixte, sans ajutage d'étude) n'a pas
        # de minimum : la simulation, elle, a son volume requis.
        self.assertFalse(f.minimum_defini)
        self.assertTrue(f.requis_connu)
        # Calcul à la main : max sur D de h(D) × 10 000 m² − 5 l/s × D.
        src = rainfall.SourcePluie(e.systeme.commune_ins, e.systeme.periode_retour,
                                   e.systeme.source_pluie)
        main = max(src.hauteur(d) * 10.0 - 5.0 * d * 0.06 for d in range(10, 6000, 5))
        self.assertAlmostEqual(f.volume_requis_ouvrage_m3, main, delta=0.5)
        self.assertEqual(f.statut, "OK")
        lignes = next(b.lignes for b in schema.construire(e.systeme, e.fiches,
                                                          mode="simulation").boites
                      if getattr(b, "titre", "") == o.nom)
        self.assertTrue(any(l.startswith("requis 532") for l in lignes), lignes)

    def test_etiquette_du_selecteur(self):
        from test_ui import PageFactice
        from bassin.ui.vues.module import VueModuleSimulation
        e, o = self._projet(500.0)
        m = VueModuleSimulation(PageFactice(), e)
        m.courante = m.libelles.index("Ouvrage")
        texte = _textes_de([m.afficher()])
        self.assertIn("500,0 m³ encodés / 532,3 m³ requis", texte)
        self.assertNotIn("aucune vidange", texte)


class TestAccueilV4(unittest.TestCase):
    """L'accueil d'un projet neuf s'explique ; les deux modules y sont comptés."""

    def _texte(self, etat):
        from test_ui import PageFactice
        from bassin.ui.vues.accueil import VueAccueil
        v = VueAccueil(PageFactice(), etat)
        return _textes_de([v.afficher()])

    def test_projet_neuf(self):
        e = EtatApplication()
        texte = self._texte(e)
        self.assertIn("Projet neuf : « Bassin d'orage 1 » est créé d'office", texte)
        self.assertIn("aucune surface encodée", texte)
        self.assertIn("1 ouvrage(s), aucun encodé", texte)
        self.assertIn("Encoder les surfaces", texte)
        self.assertNotIn("Non encodé", texte)

    def test_ouvrage_propre_au_dimensionnement(self):
        e = _etat()
        e.choisir_module(reseau.DIMENSIONNEMENT)
        o = e.ajouter_ouvrage("Bassin du parking")
        e.choisir_module(reseau.SIMULATION)
        texte = self._texte(e)
        self.assertIn("à définir : « Bassin du parking »", texte)
        from test_ui import PageFactice
        from bassin.ui.vues.accueil import VueAccueil
        v = VueAccueil(PageFactice(), e)
        v.afficher()
        self.assertIn("Bassin du parking", _textes_de([v._ouvrages_dimensionnement()]))
        self.assertNotIn("Bassin du parking", _textes_de([v._ouvrages_simulation()]))
        self.assertIsNone(e.reseau_simulation.ouvrage(o.id))

    def test_aucun_melange_des_modules(self):
        """Chaque module a sa tuile et son tableau : le volume minimal n'est plus
        rangé à côté du volume encodé, ni l'un jugé à l'aune de l'autre."""
        from test_ui import PageFactice
        from bassin.ui.vues.accueil import VueAccueil
        e = _etat()
        v = VueAccueil(PageFactice(), e)
        v.afficher()
        dim = _textes_de([v._ouvrages_dimensionnement()])
        sim = _textes_de([v._ouvrages_simulation()])
        self.assertIn("V minimal [m³]", dim)
        self.assertIn("118,2", dim)
        for mot in ("V encodé", "V requis", "210,0", "120,6", "OK"):
            self.assertNotIn(mot, dim)
        self.assertIn("V encodé [m³]", sim)
        self.assertIn("120,6", sim)
        for mot in ("V minimal", "118,2", "66,3", "Minimal"):
            self.assertNotIn(mot, sim)
        texte = self._texte(e)
        self.assertNotIn("Encodé / requis", texte)
        self.assertIn("DIMENSIONNEMENT · VOLUME MINIMAL CUMULÉ", texte)
        self.assertIn("SIMULATION · VOLUME ENCODÉ", texte)
        self.assertIn("2 ouvrage(s) encodé(s), tous suffisants", texte)


class TestClasseurV4(unittest.TestCase):
    """Classeurs Excel des deux modules : table QDF fidèle à l'application,
    verdicts du critère de chaque module, validations qui refusent vraiment."""

    @staticmethod
    def _classeur(etat, module):
        import openpyxl
        from bassin.reports import xlsx_report
        etat.choisir_module(module)
        chemin = xlsx_report.ecrire(etat.dossier(), os.path.join(tempfile.mkdtemp(), "c.xlsx"))
        return openpyxl.load_workbook(chemin)

    def _feuille_de(self, wb, nom_ouvrage, prefixe):
        k = next(i for i in range(1, 10) if wb["Ouvrages"].cell(row=4 + i, column=1).value
                 == nom_ouvrage)
        return wb[f"{prefixe} {k}"]

    def test_table_qdf_de_l_aval_reprend_l_application(self):
        """Avec un apport amont, la formule de la méthode des pluies sous-estimait le
        volume requis (171,1 m³ au lieu de 209,9 m³ à 6 h, T = 200 ans)."""
        from bassin.core import simulation
        e = _etat()
        wb = self._classeur(e, reseau.SIMULATION)
        voirie = _o(e.systeme, "voirie")
        ws = self._feuille_de(wb, voirie.nom, "Table QDF")
        t = simulation.table_acceptation(voirie.etude, voirie.etude.bassin)
        for i, ligne in enumerate(t.cellules):
            for j, c in enumerate(ligne):
                v = ws.cell(row=22 + i, column=3 + j).value
                self.assertIsInstance(v, (int, float), "valeur de l'application, pas une formule")
                self.assertAlmostEqual(v, c.volume_requis_m3, places=3)

    def test_table_qdf_exacte_reste_en_formules(self):
        """Sans apport amont ni eau sous l'axe, la formule est exacte : elle reste."""
        e = _etat()
        wb = self._classeur(e, reseau.DIMENSIONNEMENT)
        lot = _o(e.systeme, "lotissement")
        ws = self._feuille_de(wb, lot.nom, "Table QDF")
        self.assertTrue(str(ws["C22"].value).startswith("=MAX("))

    def test_verdicts_du_reseau_par_module(self):
        e = _etat()
        dim = self._classeur(e, reseau.DIMENSIONNEMENT)["Réseau"]
        textes = [str(c.value) for row in dim.iter_rows() for c in row if c.value is not None]
        self.assertNotIn("V à mettre en œuvre [m³]", textes)
        self.assertNotIn("Suffisant ?", textes)
        self.assertIn("Part due à l'amont [m³]", textes)
        self.assertIn("ouvrage minimal", textes)
        sim = self._classeur(e, reseau.SIMULATION)["Réseau"]
        textes = [str(c.value) for row in sim.iter_rows() for c in row if c.value is not None]
        self.assertIn("V requis [m³]", textes)
        self.assertNotIn("V minimal [m³]", textes)
        self.assertNotIn("4. Contrôle par formules (bassins versants propres)", textes)
        requis = [c.value for row in sim.iter_rows() for c in row
                  if isinstance(c.value, float) and abs(c.value - 120.6) < 0.1]
        self.assertTrue(requis, "V requis de la voirie (120,6 m³) repris de l'application")

    def test_valeurs_du_moteur_en_pleine_precision(self):
        e = _etat()
        wb = self._classeur(e, reseau.DIMENSIONNEMENT)
        voirie = _o(e.systeme, "voirie")
        ligne = next(r for r in range(5, 10)
                     if wb["Ouvrages"].cell(row=r, column=1).value == voirie.nom)
        v = wb["Ouvrages"].cell(row=ligne, column=17).value
        self.assertIsInstance(v, float)
        self.assertNotEqual(v, round(v, 1), "valeur arrondie au dixième")

    def test_les_validations_refusent(self):
        e = _etat()
        wb = self._classeur(e, reseau.SIMULATION)
        validations = [dv for ws in wb for dv in ws.data_validations.dataValidation]
        self.assertGreater(len(validations), 10)
        for dv in validations:
            self.assertTrue(dv.showErrorMessage, dv.sqref)
            self.assertEqual(dv.errorStyle, "stop")

    def test_classeur_de_dimensionnement_sans_volume_encode(self):
        e = _etat()
        e.choisir_module(reseau.DIMENSIONNEMENT)
        _o(e.systeme, "lotissement").existant = True
        e.invalider()
        wb = self._classeur(e, reseau.DIMENSIONNEMENT)
        textes = " ".join(str(c.value) for ws in wb for row in ws.iter_rows() for c in row
                          if isinstance(c.value, str))
        self.assertNotIn("(encodé) n'est pas l'ouvrage minimal", textes)
        self.assertIn("Ouvrage existant figé : pris tel qu'il existe", textes)


class TestNavigationV4(unittest.TestCase):

    def test_l_aide_ouvre_les_sous_plaquettes(self):
        import main as application
        from test_ui import PageFactice, _rechercher
        import flet as ft
        application.reinitialiser_partage()
        page = PageFactice()
        application.main(page)
        vues = application._PARTAGE["vues"]
        aide = next(v for v in vues if v.titre == "Aide")
        aide.naviguer("Bassin réel")
        titres = [t.value for t in _rechercher(page.controls[0], ft.Text)]
        self.assertIn("Simulation", titres)
        module = next(v for v in vues if v.titre == "Simulation")
        self.assertEqual(module.libelles[module.courante], "Ouvrage")
        aide.naviguer("Ajutage")
        module = next(v for v in vues if v.titre == "Dimensionnement")
        self.assertEqual(module.libelles[module.courante], "Ajutage")
        application.reinitialiser_partage()


class TestScenarioSeuilEnDimensionnement(unittest.TestCase):
    """La carte du scénario « seuil » répétait le scénario mixte : son volume sous
    l'axe était lu dans le bassin de l'ouvrage minimal (0 hors scénario seuil),
    pas dans la donnée de l'ouvrage."""

    def test_le_seuil_suit_la_donnee_de_l_ouvrage(self):
        e = _etat()
        e.choisir_module(reseau.DIMENSIONNEMENT)
        o = _o(e.systeme, "voirie")
        e.choisir_ouvrage(o.id)
        self.assertEqual(o.v_sous_seuil_m3, 15.0)
        r = e.resultats
        self.assertGreater(r[reseau.SCENARIO_SEUIL].volume_m3,
                           r[reseau.SCENARIO_MIXTE].volume_m3 + 1.0)
        self.assertAlmostEqual(r[reseau.SCENARIO_SEUIL].volume_sous_ajutage_m3, 15.0)
