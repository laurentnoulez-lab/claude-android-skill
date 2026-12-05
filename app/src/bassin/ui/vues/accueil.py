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
        systeme = self.etat.systeme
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
        conformes = tous_encodes and all(
            f.statut in ("OK", "LIMITE") and f.resultat.conforme for f in fiches)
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
        systeme = self.etat.systeme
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

        systeme = self.etat.systeme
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
            theme.tuile("0", "Bassins d'orage", "", theme.BLEU_FONCE, ft.Icons.WATER,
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

    def _tuiles(self) -> ft.Control:
        systeme = self.etat.systeme
        fiches = self._fiches()
        a_dim = [f for f in self._fiches_dim() if not f.ouvrage.existant]
        cumul = sum(f.volume_minimal_m3 for f in a_dim)
        defini = all(f.minimum_defini for f in a_dim)
        encode = sum(f.volume_encode_m3 for f in fiches)
        if not systeme.ouvrages:
            return self._tuiles_sans_ouvrage()
        tuiles = [
            theme.tuile(f"{systeme.aire_ponderee_m2:.0f}", "Surface active", "m²",
                        theme.BLEU, ft.Icons.LANDSCAPE,
                        f"{len(systeme.bassins_versants)} bassin(s) versant(s)"),
            theme.tuile(str(len(systeme.ouvrages)), "Bassins d'orage", "",
                        theme.BLEU_FONCE, ft.Icons.WATER,
                        "raccordés en réseau" if len(systeme.ouvrages) > 1 else "ouvrage unique"),
            theme.tuile(theme.fr(f"{cumul:.1f}") if a_dim and defini else "—",
                        "Volume minimal cumulé", "m³", theme.VERT, ft.Icons.STRAIGHTEN,
                        "plaquette Dimensionnement" if defini
                        else reseau.motif_sans_minimum(a_dim)),
            theme.tuile(f"{encode:.1f}" if encode > 0 else "—", "Volume encodé", "m³",
                        theme.VERT if encode + 1e-6 >= cumul and encode > 0 else theme.ORANGE,
                        ft.Icons.INVENTORY_2, "plaquette Simulation"),
        ]
        return ft.ResponsiveRow(
            [ft.Container(t, col={"xs": 6, "md": 3}) for t in tuiles],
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
                icone, couleur = ft.Icons.RADIO_BUTTON_CHECKED, theme.BLEU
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

    def _ouvrages(self) -> Optional[ft.Control]:
        fiches = self._fiches()
        if not fiches:
            return None
        minimaux = {f.ouvrage.id: f for f in self._fiches_dim()}
        lignes = []
        for fiche in fiches:
            res = fiche.resultat
            dim = minimaux.get(fiche.ouvrage.id)
            if dim is None:
                minimal = "—"
            elif dim.ouvrage.existant:
                minimal = "figé"
            else:
                minimal = dim.volume_minimal_texte

            def ouvrir(_=None, identifiant=fiche.ouvrage.id) -> None:
                self.etat.choisir_module(reseau.SIMULATION)
                self.etat.choisir_ouvrage(identifiant)
                self._aller("Bassin réel")()

            requis = (theme.nombre(fiche.volume_requis_projete_m3, 1)
                      if fiche.minimum_defini and res.dimensionnable else "—")
            encode = (theme.nombre(fiche.volume_encode_m3, 1)
                      if fiche.volume_encode_m3 > 0 else "—")
            lignes.append(ft.DataRow(
                cells=[
                    ft.DataCell(ft.Text(fiche.nom, size=12.5, weight=ft.FontWeight.W_600)),
                    ft.DataCell(theme.etiquette_statut(fiche.statut)),
                    ft.DataCell(ft.Text(minimal, size=12.5)),
                    ft.DataCell(ft.Text(f"{encode} / {requis}", size=12.5)),
                ],
                on_select_changed=ouvrir,
            ))
        # Quatre colonnes : à 1 280 px, la sixième était coupée — et c'était
        # justement l'ouvrage encodé.
        tableau = theme.tableau_defilant(ft.DataTable(
            columns=theme.entete_tableau(["Bassin d'orage", "État", "Minimal",
                                          "Encodé / requis"]),
            rows=lignes, column_spacing=18, heading_row_height=38, data_row_max_height=44,
            show_checkbox_column=False,
        ))
        legende = ft.Text(
            "Volumes en m³. Minimal : plaquette Dimensionnement (ouvrage minimal, ou « figé » "
            "pour un ouvrage existant). État, encodé et requis : plaquette Simulation, chaque "
            "ouvrage sous sa propre averse critique.",
            size=11, color=theme.GRIS, no_wrap=False)
        return theme.section("Bassins d'orage", ft.Column([tableau, legende], spacing=6),
                             ft.Icons.WATER, "Un clic sur une ligne ouvre l'ouvrage")

    def _alertes(self) -> Optional[ft.Control]:
        messages: List[str] = []
        try:
            messages += list(self.etat.systeme.anomalies())
        except Exception:
            pass
        try:
            from ...core.model import valeurs_hors_domaine

            for ouvrage in self.etat.systeme.ouvrages:
                messages += [f"{ouvrage.nom} — {m}" for m in valeurs_hors_domaine(ouvrage.etude)]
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
                        ft.Icon(ft.Icons.DESCRIPTION_OUTLINED, color=theme.BLEU, size=20),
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
        ouvrages = self._ouvrages()
        if ouvrages is not None:
            droite.append(ouvrages)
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
        # L'accueil décrit le système encodé ; le dimensionnement s'y lit par
        # ses fiches (volume minimal), jamais en mélangeant les deux réseaux.
        self.etat.choisir_module(reseau.SIMULATION)
        self.zone.controls = self.resultats()
        return [self.zone]
