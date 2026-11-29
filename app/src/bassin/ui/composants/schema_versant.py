"""Schémas des options « grand bassin versant » : la forme du bassin versant vue
en plan, avec ses isochrones, et l'allure de l'hydrogramme qu'elle produit.

Un schéma dit en un coup d'œil ce que trois lignes d'explication peinent à
faire comprendre : pourquoi un bassin versant qui s'élargit vers l'amont envoie
son eau plus tard qu'un bassin rectangulaire, et ce que change une conduite
d'amenée. L'hydrogramme est tracé avec les mêmes formules que le moteur.
"""

from __future__ import annotations

from typing import List, Tuple

import flet as ft
import flet.canvas as cv

from ...core import concentration
from .. import theme

LARGEUR_PLAN, LARGEUR_HYDRO, HAUTEUR = 224, 200, 140


def _trait(couleur: str, epaisseur: float = 2.0, plein: bool = False,
           pointilles: bool = False) -> ft.Paint:
    return ft.Paint(color=couleur, stroke_width=epaisseur,
                    style=ft.PaintingStyle.FILL if plein else ft.PaintingStyle.STROKE,
                    stroke_dash_pattern=[4, 4] if pointilles else None)


def _texte(x: float, y: float, texte: str, couleur: str = theme.GRIS,
           taille: float = 10, gras: bool = False) -> cv.Text:
    return cv.Text(x, y, texte, ft.TextStyle(size=taille, color=couleur,
                                             weight=ft.FontWeight.W_700 if gras else None))


def _plan(loi: str, retard: bool) -> List[cv.Shape]:
    """Le bassin versant vu en plan, exutoire à droite."""
    bleu, clair = theme.BLEU, "#93c5fd"
    formes: List[cv.Shape] = []
    sortie_x = 118.0
    if loi == concentration.LOI_LINEAIRE:
        formes.append(cv.Rect(14, 42, 104, 56, border_radius=4, paint=_trait(clair, plein=True)))
        formes.append(cv.Rect(14, 42, 104, 56, border_radius=4, paint=_trait(bleu)))
        for x in (40, 66, 92):
            formes.append(cv.Line(x, 44, x, 96, paint=_trait(bleu, 1, pointilles=True)))
        formes.append(_texte(14, 104, "isochrones également espacées"))
    elif loi == concentration.LOI_PARABOLIQUE:
        # Étroit à l'exutoire, large à l'amont : la surface comprise entre deux
        # isochrones grandit en remontant — d'où une montée en (t/tc)².
        contour = [cv.Path.MoveTo(118, 70), cv.Path.LineTo(14, 22), cv.Path.LineTo(14, 118),
                   cv.Path.Close()]
        formes.append(cv.Path(contour, paint=_trait(clair, plein=True)))
        formes.append(cv.Path(contour, paint=_trait(bleu)))
        for x in (40, 66, 92):
            demi = (118 - x) / 104 * 48
            formes.append(cv.Line(x, 70 - demi, x, 70 + demi,
                                  paint=_trait(bleu, 1, pointilles=True)))
        formes.append(_texte(14, 124, "s'élargit vers l'amont"))
    else:
        formes.append(cv.Oval(52, 44, 66, 52, paint=_trait(clair, plein=True)))
        formes.append(cv.Oval(52, 44, 66, 52, paint=_trait(bleu)))
        formes.append(_texte(46, 104, "ruissellement immédiat"))
    formes.append(_texte(18 if loi != "aucune" else 70, 8, "BV", bleu, 11, True))
    # Exutoire, conduite éventuelle, bassin d'orage.
    if retard:
        formes.append(cv.Line(sortie_x, 70, 196, 70, paint=_trait(theme.ARDOISE, 3)))
        formes.append(_texte(132, 52, "conduite", theme.ARDOISE))
        formes.append(_texte(130, 76, "décalage r", theme.ARDOISE))
        bassin_x = 196.0
    else:
        formes.append(cv.Line(sortie_x, 70, 150, 70, paint=_trait(theme.ARDOISE, 3)))
        bassin_x = 150.0
    formes.append(cv.Rect(bassin_x, 56, 22, 28, border_radius=3,
                          paint=_trait(theme.VERT, plein=True)))
    formes.append(_texte(bassin_x - 4, 88, "bassin", theme.VERT, 10, True))
    return formes


def _hydrogramme(loi: str, retard: bool) -> List[cv.Shape]:
    """Allure du débit pour une pluie de durée D = 2·t_c (mêmes lois que le moteur)."""
    x0 = 12.0
    largeur, haut, bas = LARGEUR_HYDRO - x0 - 8, 22.0, 116.0
    tc = 1.0 if loi != concentration.LOI_AUCUNE else 0.0
    r = 0.6 if retard else 0.0
    duree = 2.0
    fin = r + duree + max(tc, 0.0) + 0.4
    ex = largeur / fin

    def px(t: float) -> float:
        return x0 + t * ex

    formes: List[cv.Shape] = [
        cv.Line(x0, bas, x0 + largeur, bas, paint=_trait(theme.GRIS, 1)),
        cv.Line(x0, bas, x0, haut - 6, paint=_trait(theme.GRIS, 1)),
        _texte(x0 + 3, haut - 20, "Q", theme.GRIS, 10, True),
        _texte(x0 + largeur - 6, bas + 3, "t", theme.GRIS, 10, True),
        # La pluie, en bloc, part toujours de t = 0.
        cv.Rect(px(0), haut - 2, duree * ex, 6, paint=_trait("#cbd5e1", plein=True)),
        _texte(px(0) + 2, haut + 6, "pluie D", theme.GRIS, 9),
    ]
    points: List[Tuple[float, float]] = []
    n = 80
    for i in range(n + 1):
        t = fin * i / n
        a = (concentration.fraction_contributive(loi, t - r, tc)
             - concentration.fraction_contributive(loi, t - r - duree, tc))
        points.append((px(t), bas - a * (bas - haut - 14)))
    chemin = [cv.Path.MoveTo(*points[0])] + [cv.Path.LineTo(x, y) for x, y in points[1:]]
    formes.append(cv.Path(chemin + [cv.Path.LineTo(points[-1][0], bas),
                                    cv.Path.LineTo(points[0][0], bas), cv.Path.Close()],
                          paint=_trait("#bfdbfe", plein=True)))
    formes.append(cv.Path(chemin, paint=_trait(theme.BLEU, 2)))
    if retard:
        formes.append(cv.Line(px(0), bas + 8, px(r), bas + 8, paint=_trait(theme.ARDOISE, 1.5)))
        formes.append(_texte(px(0), bas + 11, "r", theme.ARDOISE, 9, True))
    if tc:
        formes.append(cv.Line(px(r), bas + 8, px(r + tc), bas + 8, paint=_trait(theme.ORANGE, 1.5)))
        formes.append(_texte(px(r) + 2, bas + 11, "tc", theme.ORANGE, 9, True))
    return formes


def _cadre(formes: List[cv.Shape], largeur: int, legende: str) -> ft.Control:
    return ft.Container(
        ft.Column([ft.Text(legende, size=11, weight=ft.FontWeight.W_600, color=theme.GRIS),
                   cv.Canvas(formes, width=largeur, height=HAUTEUR)], spacing=2, tight=True),
        width=largeur + 12, padding=6, border_radius=10, bgcolor=ft.Colors.SURFACE,
        border=ft.border.all(1, ft.Colors.OUTLINE_VARIANT))


def schema(loi: str, retard: bool) -> ft.Control:
    """Plan du bassin versant et allure de son hydrogramme, côte à côte (ou
    l'un sous l'autre sur un écran étroit)."""
    return ft.Row([_cadre(_plan(loi, retard), LARGEUR_PLAN, "Le bassin versant, vu en plan"),
                   _cadre(_hydrogramme(loi, retard), LARGEUR_HYDRO, "Allure du débit envoyé")],
                  wrap=True, spacing=10, run_spacing=10)
