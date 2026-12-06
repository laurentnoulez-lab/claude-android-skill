"""Vue « Accueil » : le tableau de bord du projet.

L'application s'ouvrait sur le formulaire d'identification. Pour qui reprend
une étude, la première question est ailleurs : où en est-elle, que reste-t-il
à encoder, quel bassin pose problème ? Cet écran y répond d'un coup d'œil et
renvoie, d'un clic, à l'étape concernée.

Il ne porte aucun champ de saisie : tout y est recalculé à partir du projet.
"""

from __future__ import annotations

import os
from typing import Callable, List, Optional, Tuple

import flet as ft

from ... import __app_name__, __date__, __version__
from ...core import rainfall, reseau
from ...core.model import LIBELLES_SCENARIOS
from .. import theme
from .base import Vue

#: (libellé de l'étape, section qui la traite).
ETAPES = (
    ("Identifier le projet", "Projet"),
    ("Encoder les surfaces", "Bassins versants"),
    ("Dimensionner les ouvrages", "Dimensionnement"),
    ("Encoder les ouvrages à simuler", "Simulation"),
    ("Vérifier le système simulé", "Simulation"),
    ("Composer le dossier", "Rapport"),
)


class VueAccueil(Vue):
    titre = "Accueil"
    icone = ft.Icons.SPACE_DASHBOARD
    sous_titre = "Tableau de bord du projet"

    def __init__(self, page, etat):
        super().__init__(page, etat)
        #: Ouvre une section par son titre ; posé par la coquille de l'application.
        self.naviguer: Optional[Callable[[str], None]] = None
        #: Actions de la coquille reprises ici : exemple, nouveau projet.
        self.actions: dict = {}

    # ----------------------------------------------------------------- outils
    def _aller(self, section: str):
        def _f(_=None) -> None:
            if self.naviguer is not None:
                self.naviguer(section)
        return _f

    def _fiches(self) -> list:
        """Fiches du réseau de simulation : ouvrages encodés, statut, volume requis."""
        try:
            return list(self.etat.fiches_de(reseau.SIMULATION))
        except Exception:
            return []

    def _fiches_dim(self) -> list:
        """Fiches du réseau de dimensionnement : ouvrages minimaux ou figés."""
        try:
            return list(self.etat.fiches_de(reseau.DIMENSIONNEMENT))
        except Exception:
            return []

    def avancement(self) -> List[Tuple[str, str, bool, str]]:
        """(étape, section, faite ?, précision) — l'état d'avancement du projet."""
        systeme = self.etat.reseau_simulation
        fiches = self._fiches()
        ouvrages = systeme.ouvrages
        identifie = bool((systeme.nom_projet or "").strip())
        surfaces = systeme.aire_ponderee_m2 > 0
        sans_exutoire = []
        for ouvrage in self.etat.reseau_dimensionnement.ouvrages:
            if ouvrage.existant:
                continue
            etude = ouvrage.etude
            infiltre = etude.surface_infiltration_m2 > 0 and etude.k_infiltration_ms > 0
            if not infiltre and etude.debit_ajutage_ls <= 0:
                sans_exutoire.append(ouvrage.nom)
        encodes = [f for f in fiches if f.volume_encode_m3 > 0]
        tous_encodes = bool(fiches) and len(encodes) == len(fiches)
        # Le statut de la simulation suffit (débordement et vidange compris) :
        # la conformité du scénario de dimensionnement, caché dans ce module,
        # n'a pas à s'en mêler.
        conformes = tous_encodes and all(f.statut in ("OK", "LIMITE") for f in fiches)
        if not ouvrages:
            # Projet sans bassin d'orage : sol, ouvrages et vérification n'ont
            # pas d'objet — les débits se lisent à la Synthèse.
            sans_objet = "sans objet : aucun bassin d'orage, rejet direct à l'exutoire"
            return [
                (ETAPES[0][0], ETAPES[0][1], identifie,
                 f"{systeme.nom_projet} · {systeme.commune_nom}" if identifie
                 else "donnez un nom au projet"),
                (ETAPES[1][0], ETAPES[1][1], surfaces,
                 theme.fr(f"{systeme.aire_ponderee_m2:.0f} m² actifs sur "
                          f"{len(systeme.bassins_versants)} bassin(s) versant(s)") if surfaces
                 else "aucune surface encodée"),
                (ETAPES[2][0], ETAPES[2][1], surfaces, sans_objet),
                (ETAPES[3][0], ETAPES[3][1], surfaces, sans_objet),
                ("Lire les débits à l'exutoire", ETAPES[4][1], surfaces,
                 "pointe maximale et pluie la plus défavorable"),
                (ETAPES[5][0], ETAPES[5][1], False, "Excel, Word et PDF"),
            ]
        return [
            (ETAPES[0][0], ETAPES[0][1], identifie,
             f"{systeme.nom_projet} · {systeme.commune_nom}" if identifie
             else "donnez un nom au projet"),
            (ETAPES[1][0], ETAPES[1][1], surfaces,
             theme.fr(f"{systeme.aire_ponderee_m2:.0f} m² actifs sur "
                      f"{len(systeme.bassins_versants)} bassin(s) versant(s)") if surfaces
             else "aucune surface encodée"),
            (ETAPES[2][0], ETAPES[2][1], surfaces and not sans_exutoire,
             "ouvrage minimal défini pour chaque bassin à dimensionner" if not sans_exutoire
             else "sans exutoire : " + ", ".join(sans_exutoire)),
            (ETAPES[3][0], ETAPES[3][1], tous_encodes,
             f"{len(encodes)} ouvrage(s) encodé(s) sur {len(ouvrages)}"),
            (ETAPES[4][0], ETAPES[4][1], conformes,
             "tous les ouvrages tiennent la pluie de projet" if conformes
             else "à vérifier une fois les ouvrages encodés" if not tous_encodes
             else "au moins un ouvrage ne tient pas — voir ci-dessous"),
            (ETAPES[5][0], ETAPES[5][1], False, "Excel, Word et PDF"),
        ]

    # ------------------------------------------------------------------ blocs
    def _bandeau(self) -> ft.Control:
        systeme = self.etat.reseau_simulation
        nom = (systeme.nom_projet or "").strip() or "Projet sans nom"
        return ft.Container(
            content=ft.Row(
                [
                    ft.Image(src="icon.png", width=56, height=56, border_radius=14,
                             fit=ft.ImageFit.COVER),
                    ft.Column(
                        [
                            ft.Text(nom, size=21, weight=ft.FontWeight.W_800,
                                    color=ft.Colors.WHITE, no_wrap=False, max_lines=2,
                                    overflow=ft.TextOverflow.ELLIPSIS),
                            ft.Text(theme.fr(
                                f"{systeme.commune_nom} · période de retour {systeme.periode_retour} ans"
                                f" · pluies GTI {rainfall.MILLESIME_GTI}"),
                                size=12.5, color="#DBEAFE", no_wrap=False),
                            ft.Text(f"{__app_name__} · version {__version__} du {__date__}",
                                    size=11, color="#BFDBFE"),
                        ],
                        spacing=2, expand=True, tight=True,
                    ),
                ],
                spacing=16, vertical_alignment=ft.CrossAxisAlignment.CENTER,
            ),
            padding=ft.padding.symmetric(18, 22),
            border_radius=theme.RAYON + 4,
            gradient=ft.LinearGradient(
                begin=ft.alignment.top_left, end=ft.alignment.bottom_right,
                colors=["#0B2A6F", "#1D4ED8", "#0891B2"]),
        )

    def _tuiles_sans_ouvrage(self) -> ft.Control:
        """Projet sans bassin d'orage : surface, pointe à l'exutoire et sa pluie."""
        from ...core import hydrogrammes as hg

        systeme = self.etat.reseau_simulation
        try:
            pointe, duree = hg.pointe_exutoire(systeme)
            src = rainfall.SourcePluie(systeme.commune_ins, systeme.periode_retour,
                                       systeme.source_pluie)
            hauteur = src.hauteur(duree)
        except Exception:
            pointe, duree, hauteur = 0.0, 0.0, 0.0
        tuiles = [
            theme.tuile(f"{systeme.aire_ponderee_m2:.0f}", "Surface active", "m²",
                        theme.BLEU, ft.Icons.LANDSCAPE,
                        f"{len(systeme.bassins_versants)} bassin(s) versant(s)"),
            theme.tuile("0", "Bassins d'orage", "", ft.Colors.PRIMARY, ft.Icons.WATER,
                        "rejet direct à l'exutoire"),
            theme.tuile(theme.fr(f"{pointe:.1f}") if pointe > 0 else "—",
                        "Pointe maximale à l'exutoire", "l/s", theme.VERT, ft.Icons.FOREST,
                        f"pluie de {hg.libelle_duree_precise(duree)}" if pointe > 0 else ""),
            theme.tuile(theme.fr(f"{hauteur:.1f}") if pointe > 0 else "—",
                        "Pluie la plus défavorable", "mm", theme.BLEU, ft.Icons.WATER_DROP_OUTLINED,
                        f"T = {systeme.periode_retour} ans"),
        ]
        return ft.ResponsiveRow(
            [ft.Container(t, col={"xs": 6, "md": 3}) for t in tuiles],
            spacing=12, run_spacing=12)

    def _projet_vierge(self) -> bool:
        """Projet neuf : aucune surface, aucun ouvrage encodé — rien à résumer."""
        return (self.etat.reseau_simulation.aire_ponderee_m2 <= 0
                and self.etat.reseau_simulation.volume_total_m3 <= 0)

    def _tuiles(self) -> ft.Control:
        """Une tuile commune, puis une par module — jamais un chiffre d'un module
        jugé à l'aune de l'autre (la tuile « volume encodé » virait à l'orange
        quand il était inférieur au volume minimal du Dimensionnement)."""
        systeme = self.etat.reseau_simulation
        dim_reseau = self.etat.reseau_de(reseau.DIMENSIONNEMENT)
        sim_reseau = self.etat.reseau_simulation
        if not (dim_reseau.ouvrages or sim_reseau.ouvrages):
            return self._tuiles_sans_ouvrage()
        vierge = self._projet_vierge()
        # Dimensionnement
        fiches_dim = self._fiches_dim()
        a_dim = [f for f in fiches_dim if not f.ouvrage.existant]
        figes = [f for f in fiches_dim if f.ouvrage.existant]
        defini = bool(a_dim) and all(f.minimum_defini for f in a_dim)
        cumul = sum(f.volume_minimal_m3 for f in a_dim)
        compte_dim = (f"{len(a_dim)} à dimensionner"
                      + (f", {len(figes)} figé(s)" if figes else ""))
        if vierge:
            detail_dim = "encodez d'abord les surfaces"
        elif not a_dim:
            detail_dim = compte_dim
        elif defini:
            detail_dim = compte_dim
        else:
            detail_dim = reseau.motif_sans_minimum(a_dim)
        # Simulation
        fiches_sim = self._fiches()
        encode = sum(f.volume_encode_m3 for f in fiches_sim)
        encodes = [f for f in fiches_sim if f.volume_encode_m3 > 0]
        suffisants = [f for f in encodes if f.suffisant]
        if not fiches_sim:
            detail_sim, couleur_sim = "aucun bassin d'orage", theme.GRIS
        elif not encodes:
            detail_sim, couleur_sim = (f"{len(fiches_sim)} ouvrage(s), aucun encodé",
                                       theme.GRIS)
        else:
            detail_sim = (f"{len(encodes)} ouvrage(s) encodé(s), "
                          + ("tous suffisants" if len(suffisants) == len(encodes)
                             else f"{len(encodes) - len(suffisants)} insuffisant(s)"))
            couleur_sim = theme.VERT if len(suffisants) == len(encodes) else theme.ROUGE
        tuiles = [
            theme.tuile(f"{systeme.aire_ponderee_m2:.0f}", "Surface active", "m²",
                        theme.BLEU, ft.Icons.LANDSCAPE,
                        "aucune surface encodée" if vierge else
                        f"{len(systeme.bassins_versants)} bassin(s) versant(s) · commune "
                        "aux deux modules"),
            theme.tuile(theme.fr(f"{cumul:.1f}") if defini and not vierge else "—",
                        # Couleur du thème : le bleu foncé disparaissait en thème sombre.
                        "Dimensionnement · volume minimal cumulé", "m³", ft.Colors.PRIMARY,
                        ft.Icons.CALCULATE, detail_dim),
            theme.tuile(theme.fr(f"{encode:.1f}") if encode > 0 else "—",
                        "Simulation · volume encodé", "m³", couleur_sim, ft.Icons.SCIENCE,
                        detail_sim),
        ]
        return ft.ResponsiveRow(
            [ft.Container(t, col={"xs": 12, "sm": 4}) for t in tuiles],
            spacing=12, run_spacing=12)

    def _avancement(self) -> ft.Control:
        lignes: List[ft.Control] = []
        etapes = self.avancement()
        suivante = next((i for i, e in enumerate(etapes[:-1]) if not e[2]), len(etapes) - 1)
        for i, (libelle, section, faite, precision) in enumerate(etapes):
            en_cours = (i == suivante)
            if faite:
                icone, couleur = ft.Icons.CHECK_CIRCLE, theme.VERT
            elif en_cours:
                icone, couleur = ft.Icons.RADIO_BUTTON_CHECKED, ft.Colors.PRIMARY
            else:
                icone, couleur = ft.Icons.RADIO_BUTTON_UNCHECKED, theme.GRIS
            lignes.append(ft.Container(
                content=ft.Row(
                    [
                        ft.Icon(icone, color=couleur, size=20),
                        ft.Column(
                            [
                                ft.Text(libelle, size=13.5,
                                        weight=ft.FontWeight.W_700 if en_cours
                                        else ft.FontWeight.W_500),
                                ft.Text(precision, size=11.5, color=theme.GRIS, no_wrap=False),
                            ],
                            spacing=0, expand=True, tight=True,
                        ),
                        ft.Icon(ft.Icons.CHEVRON_RIGHT, color=theme.GRIS, size=20),
                    ],
                    spacing=12, vertical_alignment=ft.CrossAxisAlignment.CENTER,
                ),
                padding=ft.padding.symmetric(9, 12),
                border_radius=10,
                bgcolor=ft.Colors.with_opacity(0.08, theme.BLEU) if en_cours else None,
                ink=True,
                on_click=self._aller(section),
                tooltip=f"Ouvrir « {section} »",
            ))
        return theme.section("Avancement de l'étude", ft.Column(lignes, spacing=2),
                             ft.Icons.CHECKLIST,
                             "Chaque ligne ouvre la section qui traite l'étape")

    def _projet_vierge_bloc(self) -> ft.Control:
        """Ce que l'accueil dit d'un projet neuf, au lieu d'une ligne de tirets."""
        noms = sorted({o.nom for o in self.etat.reseau_simulation.ouvrages}
                      | {o.nom for o in self.etat.reseau_de(reseau.DIMENSIONNEMENT).ouvrages})
        if noms:
            texte = ("Projet neuf : " + ", ".join(f"« {n} »" for n in noms)
                     + (" est créé d'office, vide, dans chaque module. " if len(noms) == 1 else
                        " sont créés d'office, vides, dans chaque module. ")
                     + "Encodez d'abord les surfaces de vos bassins versants ; dimensionnez "
                       "ensuite l'ouvrage (plaquette Dimensionnement) ou encodez-le tel qu'il "
                       "est conçu (plaquette Simulation). Vous pouvez aussi le renommer ou le "
                       "supprimer dans la sous-plaquette « Réseau » de chaque module.")
        else:
            texte = "Projet neuf : encodez d'abord les surfaces de vos bassins versants."
        return theme.section(
            "Bassins d'orage",
            ft.Column([theme.message(texte, "info"),
                       ft.Row([theme.bouton_principal("Encoder les surfaces", ft.Icons.LANDSCAPE,
                                                      self._aller("Bassins versants")),
                               theme.bouton_secondaire("Charger l'exemple", ft.Icons.LIGHTBULB_OUTLINE,
                                                       self._charger_exemple)],
                              wrap=True, spacing=10, run_spacing=10)], spacing=10),
            ft.Icons.WATER, "Rien n'est encore dimensionné ni encodé")

    def _charger_exemple(self, _=None) -> None:
        action = getattr(self, "actions", {}).get("exemple")
        if action is not None:
            action()

    def _ouvrir(self, module: str, sous: str, identifiant: str):
        def _f(_=None) -> None:
            self.etat.choisir_module(module)
            self.etat.choisir_ouvrage(identifiant)
            self._aller(f"{'Dimensionnement' if module == reseau.DIMENSIONNEMENT else 'Simulation'}"
                        f":{sous}")()
        return _f

    def _ouvrages_dimensionnement(self) -> ft.Control:
        """Les ouvrages du réseau de dimensionnement : minimaux ou figés."""
        fiches = self._fiches_dim()
        if not fiches:
            contenu: ft.Control = theme.message(
                "Aucun bassin d'orage dans le réseau de dimensionnement.", "info")
        else:
            lignes = []
            for f in fiches:
                o, res = f.ouvrage, f.resultat
                if o.existant:
                    sim = f.simulation
                    cellules = [o.nom,
                                theme.nombre(o.etude.bassin.volume_total_m3, 1) + " (réel)",
                                sim.temps_vidange_h_texte if sim is not None else "—",
                                "existant figé"]
                else:
                    cellules = [o.nom, f.volume_minimal_texte,
                                res.temps_vidange_hm if f.minimum_defini else "—",
                                LIBELLES_SCENARIOS[o.scenario].split(" (")[0]]
                lignes.append(ft.DataRow(
                    cells=[ft.DataCell(ft.Text(c, size=12.5,
                                               weight=ft.FontWeight.W_600 if k == 0 else None))
                           for k, c in enumerate(cellules)],
                    on_select_changed=self._ouvrir(reseau.DIMENSIONNEMENT, "Ouvrage", o.id)))
            contenu = ft.Column([
                theme.tableau_defilant(ft.DataTable(
                    columns=theme.entete_tableau(["Bassin d'orage", "V minimal [m³]",
                                                  "Vidange", "Scénario ou rôle"]),
                    rows=lignes, column_spacing=14, heading_row_height=38,
                    data_row_max_height=44, show_checkbox_column=False)),
                ft.Text("Ouvrage minimal de chaque bassin d'orage à dimensionner (« — » tant "
                        "qu'il n'a ni infiltration ni ajutage) ; volume réel d'un ouvrage "
                        "existant figé.", size=11, color=theme.GRIS, no_wrap=False),
            ], spacing=6)
        return theme.section("Dimensionnement", contenu, ft.Icons.CALCULATE,
                             "Ouvrages minimaux · un clic ouvre l'ouvrage")

    def _ouvrages_simulation(self) -> ft.Control:
        """Les ouvrages du réseau de simulation : tels qu'ils sont encodés."""
        fiches = self._fiches()
        if not fiches:
            contenu: ft.Control = theme.message(
                "Aucun bassin d'orage dans le réseau de simulation.", "info")
        else:
            lignes = []
            for f in fiches:
                encode = (theme.nombre(f.volume_encode_m3, 1)
                          if f.volume_encode_m3 > 0 else "—")
                requis = (theme.nombre(f.volume_requis_ouvrage_m3, 1)
                          if f.requis_connu else "—")
                lignes.append(ft.DataRow(
                    cells=[
                        ft.DataCell(ft.Text(f.nom, size=12.5, weight=ft.FontWeight.W_600)),
                        ft.DataCell(theme.etiquette_statut(f.statut)),
                        ft.DataCell(ft.Text(encode, size=12.5)),
                        ft.DataCell(ft.Text(requis, size=12.5)),
                    ],
                    on_select_changed=self._ouvrir(reseau.SIMULATION, "Ouvrage", f.ouvrage.id)))
            contenu = ft.Column([
                theme.tableau_defilant(ft.DataTable(
                    columns=theme.entete_tableau(["Bassin d'orage", "État", "V encodé [m³]",
                                                  "V requis [m³]"]),
                    rows=lignes, column_spacing=14, heading_row_height=38,
                    data_row_max_height=44, show_checkbox_column=False)),
                ft.Text("Chaque ouvrage tel qu'il est encodé, sous sa propre averse critique "
                        "(« Non encodé » tant que son volume n'est pas saisi).",
                        size=11, color=theme.GRIS, no_wrap=False),
            ], spacing=6)
        return theme.section("Simulation", contenu, ft.Icons.SCIENCE,
                             "Ouvrages encodés · un clic ouvre l'ouvrage")

    def _alertes(self) -> Optional[ft.Control]:
        messages: List[str] = []
        from ...core.model import valeurs_hors_domaine

        # Chaque alerte dit de quel module elle vient : les deux réseaux ont
        # leurs propres ouvrages et raccordements.
        for module, nom in ((reseau.DIMENSIONNEMENT, "Dimensionnement"),
                            (reseau.SIMULATION, "Simulation")):
            systeme = self.etat.reseau_de(module)
            try:
                messages += [f"{nom} — {a}" for a in systeme.anomalies()]
            except Exception:
                pass
            try:
                for ouvrage in systeme.ouvrages:
                    if module == reseau.DIMENSIONNEMENT and not ouvrage.existant:
                        continue        # ouvrage minimal : calculé, pas encodé
                    messages += [f"{nom} — {ouvrage.nom} — {m}"
                                 for m in valeurs_hors_domaine(ouvrage.etude)]
            except Exception:
                pass
        vus, uniques = set(), []
        for m in messages:
            if m not in vus:
                vus.add(m)
                uniques.append(m)
        if not uniques:
            return None
        return theme.section(
            "Points d'attention",
            ft.Column([theme.message(m, "alerte") for m in uniques[:8]], spacing=8),
            ft.Icons.REPORT_PROBLEM,
            f"{len(uniques)} point(s) relevé(s) par le contrôle du projet")

    def _ouvrir_recent(self, chemin: str):
        def _f(_=None) -> None:
            if not os.path.isfile(chemin):
                self.etat.oublier_recent(chemin)
                self.notifier("Ce fichier n'existe plus à cet endroit : il est retiré de la liste.",
                              "alerte")
                self.maj_resultats()
                return
            try:
                self.etat.importer_fichier(chemin)
            except Exception as exc:
                self.notifier(f"Ouverture impossible : {exc}", "erreur")
                return
            self.notifier(f"Projet ouvert : {os.path.basename(chemin)}", "succes")
            self.maj_resultats()
        return _f

    def _recents(self) -> ft.Control:
        lignes: List[ft.Control] = []
        for recent in self.etat.recents:
            chemin = recent.get("chemin", "")
            lignes.append(ft.Container(
                content=ft.Row(
                    [
                        ft.Icon(ft.Icons.DESCRIPTION_OUTLINED, color=ft.Colors.PRIMARY, size=20),
                        ft.Column(
                            [
                                ft.Text(recent.get("nom") or os.path.basename(chemin), size=13,
                                        weight=ft.FontWeight.W_600, max_lines=1,
                                        overflow=ft.TextOverflow.ELLIPSIS),
                                ft.Text(" · ".join(x for x in (recent.get("commune", ""),
                                                               recent.get("date", ""), chemin) if x),
                                        size=11, color=theme.GRIS, max_lines=1,
                                        overflow=ft.TextOverflow.ELLIPSIS),
                            ],
                            spacing=0, expand=True, tight=True,
                        ),
                    ],
                    spacing=12, vertical_alignment=ft.CrossAxisAlignment.CENTER,
                ),
                padding=ft.padding.symmetric(8, 12), border_radius=10, ink=True,
                on_click=self._ouvrir_recent(chemin), tooltip="Rouvrir ce projet",
            ))
        if not lignes:
            lignes.append(ft.Text(
                "Les projets que vous enregistrez ou ouvrez depuis l'onglet Projet "
                "apparaîtront ici.", size=12, color=theme.GRIS, no_wrap=False))
        boutons = [theme.bouton_secondaire("Ouvrir ou enregistrer…", ft.Icons.FOLDER_OPEN,
                                           self._aller("Projet"))]
        if self.actions.get("exemple"):
            boutons.append(theme.bouton_secondaire("Charger l'exemple", ft.Icons.LIGHTBULB_OUTLINE,
                                                   self.actions["exemple"]))
        if self.actions.get("nouveau"):
            boutons.append(theme.bouton_secondaire("Nouveau projet", ft.Icons.NOTE_ADD_OUTLINED,
                                                   self.actions["nouveau"]))
        return theme.section(
            "Projets récents",
            ft.Column(lignes + [ft.Row(boutons, spacing=8, wrap=True)], spacing=6),
            ft.Icons.HISTORY, "Rouverts d'un clic")

    # ---------------------------------------------------------------- contenu
    def resultats(self) -> List[ft.Control]:
        blocs: List[ft.Control] = [self._bandeau(), self._tuiles()]
        alertes = self._alertes()
        gauche: List[ft.Control] = [self._avancement()]
        droite: List[ft.Control] = []
        if self._projet_vierge():
            droite.append(self._projet_vierge_bloc())
        else:
            droite += [self._ouvrages_dimensionnement(), self._ouvrages_simulation()]
        if alertes is not None:
            droite.append(alertes)
        droite.append(self._recents())
        blocs.append(ft.ResponsiveRow(
            [
                ft.Container(ft.Column(gauche, spacing=16), col={"xs": 12, "lg": 5}),
                ft.Container(ft.Column(droite, spacing=16), col={"xs": 12, "lg": 7}),
            ],
            spacing=16, run_spacing=16,
            vertical_alignment=ft.CrossAxisAlignment.START,
        ))
        return blocs

    def construire(self) -> List[ft.Control]:
        # L'accueil lit chaque réseau explicitement (fiches_de, reseau_de) : il ne
        # change plus le module actif. Il le basculait en Simulation, et une
        # seconde fenêtre ouverte sur l'accueil renvoyait dans ce réseau ce
        # qu'on ajoutait depuis la plaquette Dimensionnement.
        self.zone.controls = self.resultats()
        return [self.zone]
