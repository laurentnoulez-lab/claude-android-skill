"""Vue « Aide » : mode d'emploi, fonctions et bases théoriques du logiciel.

Le contenu vient de :mod:`bassin.aide`. L'écran le présente en chapitres
dépliables, avec un sommaire et une recherche plein texte (sans casse ni
accents) ; une rubrique qui décrit un onglet propose de l'ouvrir. Les captures
d'écran ne se chargent qu'au dépliage de leur rubrique.
"""

from __future__ import annotations

from pathlib import Path
from typing import Callable, List, Optional

import flet as ft

from ... import aide
from .. import theme
from .base import Vue

#: Filtre « tous les chapitres ».
TOUS = ""
#: Dossier des ressources de l'application (``src/assets``), d'où les captures
#: de l'aide sont servies.
DOSSIER_RESSOURCES = Path(__file__).resolve().parents[3] / "assets"
#: Largeur maximale d'une capture dans le texte de l'aide [px].
LARGEUR_CAPTURE = 820


class VueAide(Vue):
    titre = "Aide"
    icone = ft.Icons.HELP_OUTLINE
    sous_titre = "Mode d'emploi, fonctions et bases théoriques"

    def __init__(self, page, etat):
        super().__init__(page, etat)
        #: Ouvre un onglet par son titre ; posé par la coquille de l'application.
        self.naviguer: Optional[Callable[[str], None]] = None
        self._requete = ""
        self._chapitre = TOUS
        self._liste = ft.Column(spacing=16)
        self._compte = ft.Text("", size=12, color=theme.GRIS, visible=False)
        self._puces = ft.Row(wrap=True, spacing=6, run_spacing=6)

    # ------------------------------------------------------------- blocs
    def _bloc(self, bloc: aide.Bloc) -> ft.Control:
        if bloc.genre == "texte":
            return ft.Text(bloc.contenu, size=13, selectable=True, no_wrap=False)
        if bloc.genre in ("liste", "etapes"):
            lignes = []
            for i, element in enumerate(bloc.contenu, start=1):
                repere = f"{i}." if bloc.genre == "etapes" else "•"
                lignes.append(ft.Row(
                    [ft.Container(ft.Text(repere, size=13, weight=ft.FontWeight.W_700,
                                          color=ft.Colors.PRIMARY), width=22),
                     ft.Text(element, size=13, selectable=True, no_wrap=False, expand=True)],
                    spacing=4, vertical_alignment=ft.CrossAxisAlignment.START))
            return ft.Column(lignes, spacing=5)
        if bloc.genre == "formule":
            lignes = [bloc.contenu] if isinstance(bloc.contenu, str) else list(bloc.contenu)
            return ft.Container(
                ft.Column([ft.Text(x, size=12.5, font_family="monospace", selectable=True,
                                   no_wrap=False) for x in lignes], spacing=3),
                padding=ft.padding.symmetric(8, 12), border_radius=8,
                bgcolor=ft.Colors.with_opacity(0.07, theme.BLEU),
                border=ft.border.only(left=ft.BorderSide(3, theme.BLEU)))
        if bloc.genre == "image":
            return self._capture(*bloc.contenu)
        if bloc.genre == "attention":
            return theme.message(bloc.contenu, "alerte")
        return theme.message(bloc.contenu, "info")

    def _capture(self, chemin: str, legende: str) -> ft.Control:
        """Capture d'écran encadrée et sa légende.

        Réduite (au plus :data:`LARGEUR_CAPTURE` pixels, moins sur un écran
        étroit) pour ne pas se confondre avec l'interface elle-même ; un clic
        l'agrandit. Une capture absente des ressources (installation
        incomplète) laisse sa légende seule plutôt qu'un cadre vide."""
        legende_ = ft.Row(
            [ft.Icon(ft.Icons.PHOTO_CAMERA_OUTLINED, size=14, color=theme.GRIS),
             ft.Text(legende, size=12, italic=True, color=theme.GRIS, no_wrap=False,
                     expand=True)],
            spacing=6, vertical_alignment=ft.CrossAxisAlignment.START)
        if not (DOSSIER_RESSOURCES / chemin).is_file():
            return legende_
        image = ft.Container(
            ft.Image(src=chemin, width=LARGEUR_CAPTURE, fit=ft.ImageFit.CONTAIN,
                     border_radius=6, semantics_label=legende),
            border=ft.border.all(1, ft.Colors.with_opacity(0.35, theme.GRIS)),
            border_radius=8, padding=3, bgcolor=ft.Colors.with_opacity(0.06, theme.GRIS),
            tooltip="Cliquer pour agrandir", ink=True,
            on_click=lambda _: self._agrandir(chemin, legende))
        return ft.Column([image, legende_], spacing=6)

    def _agrandir(self, chemin: str, legende: str) -> None:
        """La capture en pleine largeur, dans une fenêtre."""
        dialogue = ft.AlertDialog(
            title=ft.Text(legende, size=14, no_wrap=False),
            content=ft.Container(
                ft.Column([ft.Image(src=chemin, fit=ft.ImageFit.CONTAIN)],
                          scroll=ft.ScrollMode.AUTO, tight=True),
                width=1100),
            actions=[ft.TextButton("Fermer", on_click=lambda _: self.page.close(dialogue))],
            inset_padding=ft.padding.all(16))
        self.page.open(dialogue)

    def _rubrique(self, rubrique: aide.Rubrique, ouverte: bool) -> ft.Control:
        controles: List[ft.Control] = [self._bloc(b) for b in rubrique.blocs]
        if rubrique.onglet and self.naviguer is not None:
            onglet = rubrique.onglet
            # Version 4 : les anciens onglets vivent dans une sous-plaquette.
            destination = {"Réseau": "Dimensionnement › Réseau",
                           "Ajutage": "Dimensionnement › Ajutage",
                           "Bassin réel": "Simulation › Ouvrage",
                           "Table QDF": "Simulation › Table QDF",
                           "Dimensionnement": "Dimensionnement"}.get(onglet)
            if ":" in onglet:
                destination = onglet.replace(":", " › ")
            libelle = (f"Ouvrir « {destination} »" if destination and destination != onglet
                       else f"Ouvrir l'onglet « {onglet} »")
            controles.append(ft.Row([ft.TextButton(
                libelle, icon=ft.Icons.ARROW_FORWARD,
                on_click=lambda _, o=onglet: self.naviguer(o))]))
        return ft.ExpansionTile(
            title=ft.Text(rubrique.titre, size=14.5, weight=ft.FontWeight.W_600),
            initially_expanded=ouverte,
            controls=[ft.Container(ft.Column(controles, spacing=10),
                                   padding=ft.padding.only(16, 0, 16, 14))],
            tile_padding=ft.padding.symmetric(0, 12),
            shape=ft.RoundedRectangleBorder(radius=8),
        )

    # ------------------------------------------------------------- liste
    def _resultats(self) -> List[ft.Control]:
        trouves = aide.chercher(self._requete)
        if self._chapitre:
            trouves = [(c, r) for c, r in trouves if c.titre == self._chapitre]
        recherche = bool(self._requete.strip())
        if recherche:
            self._compte.value = (f"{len(trouves)} rubrique(s) contenant « "
                                  f"{self._requete.strip()} »" if trouves else
                                  f"Aucune rubrique ne contient « {self._requete.strip()} ».")
        else:
            self._compte.value = ""
        self._compte.visible = bool(self._compte.value)
        blocs: List[ft.Control] = []
        for chapitre in aide.AIDE:
            rubriques = [r for c, r in trouves if c is chapitre]
            if not rubriques:
                continue
            blocs.append(theme.section(
                chapitre.titre,
                ft.Column([self._rubrique(r, recherche) for r in rubriques], spacing=2),
                getattr(ft.Icons, chapitre.icone, ft.Icons.HELP_OUTLINE),
                chapitre.resume))
        return blocs

    def _actualiser(self) -> None:
        self._puces.controls = self._dessiner_puces()
        self._liste.controls = self._resultats()
        for controle in (self._puces, self._compte, self._liste):
            try:
                controle.update()
            except Exception:
                pass

    def _dessiner_puces(self) -> List[ft.Control]:
        def choisir(titre: str) -> None:
            self._chapitre = titre
            self._actualiser()

        puces = [ft.Chip(label=ft.Text("Tout", size=12), selected=self._chapitre == TOUS,
                         on_select=lambda e: choisir(TOUS))]
        for chapitre in aide.AIDE:
            puces.append(ft.Chip(
                label=ft.Text(chapitre.titre, size=12),
                leading=ft.Icon(getattr(ft.Icons, chapitre.icone, ft.Icons.HELP_OUTLINE),
                                size=16),
                selected=self._chapitre == chapitre.titre,
                on_select=lambda e, t=chapitre.titre: choisir(t)))
        return puces

    def construire(self) -> List[ft.Control]:
        def sur_frappe(e: ft.ControlEvent) -> None:
            self._requete = e.control.value or ""
            self._actualiser()

        recherche = ft.TextField(
            value=self._requete, label="Rechercher dans l'aide",
            hint_text="ex. vidange, Gaudin, ajutage, temps de concentration",
            prefix_icon=ft.Icons.SEARCH, dense=True, border_radius=10, on_change=sur_frappe)
        self._puces.controls = self._dessiner_puces()
        self._liste.controls = self._resultats()
        entete = theme.section(
            "Aide de HydroBassin",
            ft.Column([
                ft.Text("Mode d'emploi, écrans, fonctions avancées, et les bases théoriques sur "
                        "lesquelles reposent les calculs, avec leurs sources. Dépliez une "
                        "rubrique, ou cherchez un mot.", size=12.5, color=theme.GRIS,
                        no_wrap=False),
                recherche,
                self._puces,
                self._compte,
            ], spacing=10),
            ft.Icons.HELP_OUTLINE)
        return [entete, self._liste]
