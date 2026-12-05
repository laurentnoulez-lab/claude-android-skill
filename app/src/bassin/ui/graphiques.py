"""Conversion des graphiques métier en LineChart Flet (rendu interactif)."""

from __future__ import annotations

import math
from typing import List, Optional, Tuple

import flet as ft

from ..core.hydro import formater_duree
from ..reports import charts
from . import theme


def _couleur(c: charts.Couleur) -> str:
    return "#%02X%02X%02X" % c


def _etiquettes_x(g: charts.Graphique, xmin: float, xmax: float, log: bool) -> List[ft.ChartAxisLabel]:
    """Étiquettes d'un axe linéaire, posées par le graphique lui-même.

    Flet ne dessine une étiquette que si sa position tombe exactement sur un
    multiple de son pas (1 par défaut) : les graduations de temps, en minutes
    entières, s'y prêtent. L'axe logarithmique, lui, a sa propre rangée.
    """
    ticks, libelles = charts.graduations_x(g, xmin, xmax, 6)
    return [
        ft.ChartAxisLabel(
            value=v,
            label=ft.Container(ft.Text(texte, size=10, color=theme.GRIS),
                               padding=ft.padding.only(top=6)),
        )
        for v, texte in zip(ticks, libelles)
    ]


def _pas_x(g: charts.Graphique, xmin: float, xmax: float) -> Optional[float]:
    """Pas des graduations, imposé au graphique.

    Sans lui, Flet choisit son propre pas (200, 500…) et n'affiche que les
    étiquettes qui tombent dessus : avec des graduations de temps (240, 480…),
    seule « 0min » restait. Le pas des graduations fait tomber chacune juste.
    """
    ticks, _ = charts.graduations_x(g, xmin, xmax, 6)
    if len(ticks) < 2:
        return None
    return ticks[1] - ticks[0]


def _rangee_log(g: charts.Graphique, xmin: float, xmax: float, marge_gauche: int,
                marge_droite: int) -> ft.Control:
    """Graduations d'un axe logarithmique, sous le graphique.

    Sur un axe en log10, aucune graduation ne tombe sur un multiple exact du pas
    de Flet : seule la première s'affichait (« 10min »), et la courbe du volume
    selon la durée de pluie ne se lisait qu'au survol. Chaque étiquette occupe
    ici une part de la largeur proportionnelle à l'écart logarithmique, ce qui
    la place sous sa graduation quelle que soit la taille de l'écran.
    """
    ticks, libelles = charts.graduations_x(g, 10 ** xmin, 10 ** xmax, 6)
    positions = [math.log10(v) for v in ticks]
    morceaux: List[ft.Control] = []
    depart = int(round((positions[0] - xmin) * 1000)) if positions else 0
    if depart > 0:
        morceaux.append(ft.Container(expand=depart))
    for i, (p, texte) in enumerate(zip(positions, libelles)):
        suivant = positions[i + 1] if i + 1 < len(positions) else xmax
        morceaux.append(ft.Container(
            ft.Container(ft.Text(texte, size=10, color=theme.GRIS, no_wrap=True,
                                 overflow=ft.TextOverflow.VISIBLE),
                         offset=ft.Offset(-0.5, 0)),
            expand=max(int(round((suivant - p) * 1000)), 1),
            alignment=ft.alignment.center_left))
    return ft.Container(ft.Row(morceaux, spacing=0),
                        padding=ft.padding.only(left=marge_gauche, right=marge_droite, top=2))


def _intitule_et_unite(axe_x: str) -> Tuple[str, str]:
    """« Charge [m] » → (« Charge », « m ») ; « Durée de pluie » → (idem, «  »)."""
    intitule, _, reste = axe_x.partition("[")
    return intitule.strip(), reste.rstrip("]").strip()


def _bulle(nom: str, x: float, y: float, axe_x: str, axe_y: str = "") -> str:
    """Info-bulle d'un point : son ordonnée, et l'abscisse qui lui correspond.

    Lire une valeur sur une courbe ne sert à rien sans savoir à quel instant
    elle se produit : le pic de remplissage d'un bassin s'interprète par l'heure
    où il tombe. L'abscisse d'un axe de temps se donne en min, h ou j plutôt
    qu'en minutes brutes, comme partout ailleurs dans l'application.
    """
    intitule, unite = _intitule_et_unite(axe_x)
    if charts.axe_est_temporel(axe_x):
        abscisse = formater_duree(x)
    else:
        abscisse = f"{charts.format_nombre(x)} {unite}".strip()
    # L'unité de l'ordonnée : « 44,00 » seul ne dit pas s'il s'agit de m³ ou de l/s.
    unite_y = _intitule_et_unite(axe_y)[1] if axe_y else ""
    valeur = f"{theme.nombre(y, 2)} {unite_y}".strip()
    return theme.fr(f"{nom} : {valeur} — {intitule} : {abscisse}")


def construire(g: charts.Graphique, hauteur: int = 300) -> ft.Control:
    """Construit un graphique Flet a partir de la description commune."""
    if not any(s.points for s in g.series):
        return ft.Container(
            content=ft.Text("Données insuffisantes pour tracer le graphique.", color=theme.GRIS, size=12),
            padding=20,
        )
    log = g.x_log
    xmin, xmax, ymin, ymax = charts.bornes(g)
    if log:
        xmin, xmax = math.log10(max(xmin, 1e-9)), math.log10(max(xmax, 1e-9))

    def tx(x: float) -> float:
        return math.log10(max(x, 1e-9)) if log else x

    series: List[ft.LineChartData] = []
    for s in g.series:
        if not s.points:
            continue
        series.append(
            ft.LineChartData(
                # Sans info-bulle explicite, Flet affiche la valeur brute, avec un
                # point décimal.
                data_points=[
                    ft.LineChartDataPoint(tx(x), round(y, 3), tooltip=_bulle(s.nom, x, y, g.axe_x,
                                                                          g.axe_y))
                    for x, y in s.points
                ],
                color=_couleur(s.couleur),
                stroke_width=2.2,
                stroke_cap_round=True,
                curved=False,
                dash_pattern=[6, 4] if s.pointilles else None,
                below_line_bgcolor=ft.Colors.with_opacity(0.18, _couleur(s.couleur)) if s.aire else None,
            )
        )
    for r in g.reperes:
        if r.vertical:
            points = [ft.LineChartDataPoint(tx(r.valeur), ymin), ft.LineChartDataPoint(tx(r.valeur), ymax)]
        else:
            points = [ft.LineChartDataPoint(xmin, r.valeur), ft.LineChartDataPoint(xmax, r.valeur)]
        series.append(
            ft.LineChartData(data_points=points, color=_couleur(r.couleur), stroke_width=1.6,
                             dash_pattern=[5, 5], curved=False)
        )

    intervalle_y = None
    graduations_y = charts.graduations(ymin, ymax, 5)
    if len(graduations_y) > 1:
        intervalle_y = graduations_y[1] - graduations_y[0]

    graphique = ft.LineChart(
        data_series=series,
        min_x=xmin,
        max_x=xmax,
        min_y=ymin,
        max_y=ymax,
        expand=True,
        animate=300,
        border=ft.border.only(
            left=ft.BorderSide(1, ft.Colors.OUTLINE_VARIANT),
            bottom=ft.BorderSide(1, ft.Colors.OUTLINE_VARIANT),
        ),
        horizontal_grid_lines=ft.ChartGridLines(
            interval=intervalle_y, color=ft.Colors.OUTLINE_VARIANT, width=1),
        left_axis=ft.ChartAxis(
            labels=[
                ft.ChartAxisLabel(value=v, label=ft.Text(charts.format_nombre(v), size=10, color=theme.GRIS))
                for v in graduations_y
            ],
            labels_size=44,
        ),
        bottom_axis=(ft.ChartAxis(show_labels=False, labels_size=0) if log else
                     ft.ChartAxis(labels=_etiquettes_x(g, xmin, xmax, log), labels_size=34,
                                  labels_interval=_pas_x(g, xmin, xmax))),
        tooltip_bgcolor=ft.Colors.with_opacity(0.9, ft.Colors.INVERSE_SURFACE),
    )

    legende = ft.Row(
        [
            ft.Row(
                [
                    ft.Container(width=14, height=4, bgcolor=_couleur(e.couleur), border_radius=2),
                    ft.Text(e.nom, size=11, color=theme.GRIS),
                ],
                spacing=6,
                tight=True,
            )
            for e in list(g.series) + list(g.reperes)
        ],
        wrap=True,
        spacing=16,
        run_spacing=4,
    )
    entete: List[ft.Control] = []
    if g.titre:
        entete.append(ft.Text(g.titre, size=14, weight=ft.FontWeight.W_700))
    entete.append(
        ft.Row(
            [ft.Text(g.axe_y, size=11, color=theme.GRIS),
             ft.Text(charts.intitule_axe_x(g.axe_x), size=11, color=theme.GRIS)],
            alignment=ft.MainAxisAlignment.SPACE_BETWEEN,
        )
    )
    corps: List[ft.Control] = [ft.Container(graphique, height=hauteur,
                                            padding=ft.padding.only(top=6, right=8))]
    if log:
        corps.append(_rangee_log(g, xmin, xmax, marge_gauche=44, marge_droite=8))
    return ft.Column(entete + corps + [legende], spacing=6)


def image_png(g: charts.Graphique, largeur: int = 900, hauteur: int = 420) -> ft.Control:
    """Rendu PNG (identique aux rapports) - utilisé en repli."""
    import base64

    png = charts.rendre_png(g, largeur, hauteur)
    return ft.Image(src_base64=base64.b64encode(png).decode(), fit=ft.ImageFit.CONTAIN)
