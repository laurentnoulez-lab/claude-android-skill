"""Rendu du schéma de réseau en contrôles Flet.

Le placement vient de :mod:`bassin.reports.schema`, partagé avec le rapport PDF :
l'écran et le document montrent donc rigoureusement le même schéma. Les boîtes
sont posées à leurs coordonnées exactes dans un ``Stack``, ce qui garantit qu'
aucune étiquette n'en chevauche une autre — la géométrie est calculée sans
recouvrement possible, et un test le vérifie.
"""

from __future__ import annotations

from typing import List

import flet as ft

from ..reports import schema as schema_module
from . import theme

#: Épaisseur des traits de raccordement, en pixels.
TRAIT = 1.6

COULEURS = {
    schema_module.OUVRAGE: (theme.BLEU, theme.BLEU_CLAIR),
    schema_module.VERSANT: (theme.VERT, theme.VERT_CLAIR),
    schema_module.EXUTOIRE: (theme.GRIS, theme.GRIS_CLAIR),
}

ICONES = {
    schema_module.OUVRAGE: ft.Icons.WATER_DAMAGE,
    schema_module.VERSANT: ft.Icons.LANDSCAPE,
    schema_module.EXUTOIRE: ft.Icons.FOREST,
}


def _boite(boite: schema_module.Boite, echelle: float, on_clic=None) -> ft.Control:
    couleur, fond = COULEURS.get(boite.genre, (theme.GRIS, theme.GRIS_CLAIR))
    if boite.genre == schema_module.OUVRAGE:
        couleur, fond = theme.COULEURS_STATUT.get(boite.statut, (couleur, fond))
    titre = ft.Row(
        [
            ft.Icon(ICONES.get(boite.genre, ft.Icons.CIRCLE), color=couleur,
                    size=max(10.0, 11 * echelle)),
            ft.Text(boite.titre, size=max(9.0, 10.5 * echelle), weight=ft.FontWeight.W_700,
                    color=couleur, expand=True, max_lines=1,
                    overflow=ft.TextOverflow.ELLIPSIS),
        ],
        spacing=4, vertical_alignment=ft.CrossAxisAlignment.CENTER,
    )
    lignes = [
        ft.Text(ligne, size=max(8.0, 9 * echelle), color=theme.ARDOISE, max_lines=1,
                overflow=ft.TextOverflow.ELLIPSIS)
        for ligne in boite.lignes
    ]
    return ft.Container(
        content=ft.Column([titre] + lignes, spacing=1, tight=True),
        left=boite.x * echelle,
        top=boite.y * echelle,
        width=boite.largeur * echelle,
        height=boite.hauteur * echelle,
        padding=ft.padding.symmetric(4 * echelle, 7 * echelle),
        border_radius=8,
        bgcolor=fond,
        border=ft.border.all(1.4, couleur),
        tooltip=f"{boite.titre}\n" + "\n".join(boite.lignes)
        + ("\n\nCliquez pour voir ses débits en fonction du temps" if on_clic else ""),
        on_click=(lambda e, cle=boite.cle: on_clic(cle)) if on_clic else None,
        ink=bool(on_clic),
    )


def _segments(fleche: schema_module.Fleche, echelle: float, on_clic=None) -> List[ft.Control]:
    """Une flèche orthogonale, tracée en segments : pas de diagonale à gérer."""
    couleur = theme.GRIS if not fleche.pointille else theme.ORANGE
    controles: List[ft.Control] = []
    for (x0, y0), (x1, y1) in zip(fleche.points, fleche.points[1:]):
        if abs(y1 - y0) < 1e-9 and abs(x1 - x0) < 1e-9:
            continue
        gauche, droite = sorted((x0, x1))
        haut, bas = sorted((y0, y1))
        # Le trait est centré sur son axe et ne dépasse pas ses extrémités :
        # sans cela il mordait d'un demi-pixel sur la boîte qu'il touche.
        vertical = abs(x1 - x0) < 1e-9
        controles.append(ft.Container(
            left=gauche * echelle - (TRAIT / 2 if vertical else 0.0),
            top=haut * echelle - (0.0 if vertical else TRAIT / 2),
            width=TRAIT if vertical else (droite - gauche) * echelle,
            height=(bas - haut) * echelle if vertical else TRAIT,
            bgcolor=couleur,
            opacity=0.55 if fleche.pointille else 0.85,
            border_radius=1,
        ))
    # Pointe de flèche à l'arrivée. Ce que transporte le raccordement se lit en
    # info-bulle : posé sur le schéma, le libellé finissait par chevaucher une
    # boîte dès que le couloir entre deux colonnes était étroit. La légende sous
    # le schéma dit déjà l'essentiel, et le rapport PDF fait de même.
    if fleche.points:
        x, y = fleche.points[-1]
        # La pointe d'une branche ouvre les débits de ce qui s'y écoule : ceux
        # de l'objet d'où elle part (sortie du bassin d'orage amont, débit du
        # bassin versant).
        controles.append(ft.Container(
            content=ft.Icon(ft.Icons.PLAY_ARROW, size=max(9.0, 11 * echelle), color=couleur),
            left=x * echelle - 6 * echelle,
            top=y * echelle - 6 * echelle,
            tooltip=(fleche.libelle or "") + ("\nCliquez pour voir ce débit" if on_clic else ""),
            on_click=(lambda e, cle=fleche.depuis: on_clic(cle, True)) if on_clic else None,
        ))
    return controles


def construire(schema: schema_module.Schema, echelle: float = 1.0, on_clic=None) -> ft.Control:
    """Schéma complet, défilable horizontalement sur écran étroit.

    ``on_clic(cle, sortie=False)`` rend chaque objet cliquable : un bassin
    versant, un bassin d'orage ou l'exutoire ouvre ses débits en fonction du
    temps ; la pointe d'une branche, ceux de l'objet qui s'y déverse.
    """
    if not schema.boites:
        return theme.message("Aucun ouvrage à représenter.", "info")
    controles: List[ft.Control] = []
    for fleche in schema.fleches:
        controles.extend(_segments(fleche, echelle, on_clic))
    for boite in schema.boites:
        controles.append(_boite(boite, echelle, on_clic))
    # Marge à droite et en bas : la pointe de flèche et les ombres débordent un peu.
    plan = ft.Stack(controles,
                    width=schema.largeur * echelle + 16,
                    height=schema.hauteur * echelle + 16)
    return ft.Row([ft.Container(plan, padding=ft.padding.only(4, 4, 12, 12))],
                  scroll=ft.ScrollMode.AUTO,
                  vertical_alignment=ft.CrossAxisAlignment.START)


def legende() -> ft.Control:
    return ft.Row(
        [
            theme.etiquette("Bassin versant", theme.VERT, theme.VERT_CLAIR, ft.Icons.LANDSCAPE),
            theme.etiquette("Bassin d'orage suffisant", theme.VERT, theme.VERT_CLAIR,
                            ft.Icons.WATER_DAMAGE),
            theme.etiquette("Bassin d'orage qui surverse", theme.ROUGE, theme.ROUGE_CLAIR,
                            ft.Icons.WATER_DAMAGE),
            theme.etiquette("Surverse vers le milieu naturel", theme.ORANGE, theme.ORANGE_CLAIR,
                            ft.Icons.CALL_SPLIT),
            theme.etiquette("Exutoire", theme.GRIS, theme.GRIS_CLAIR, ft.Icons.FOREST),
        ],
        wrap=True, spacing=8, run_spacing=8,
    )


def indication_clic() -> ft.Control:
    """La consigne, posée au-dessus du schéma : sans elle, rien ne dit qu'il se clique."""
    return ft.Row(
        [ft.Icon(ft.Icons.TOUCH_APP, size=16, color=ft.Colors.PRIMARY),
         ft.Text("Cliquez sur un bassin versant, un bassin d'orage, l'exutoire ou la pointe "
                 "d'une branche pour voir ses débits en fonction du temps.",
                 size=12, color=ft.Colors.PRIMARY, expand=True)],
        spacing=6, vertical_alignment=ft.CrossAxisAlignment.CENTER)
