"""Schémas des options « grand bassin versant » : la forme du bassin versant vue
en plan, avec ses isochrones, et l'allure de l'hydrogramme qu'elle produit.

Un schéma dit en un coup d'œil ce que trois lignes d'explication peinent à
faire comprendre : pourquoi un bassin versant qui s'élargit vers l'amont envoie
son eau plus tard qu'un bassin rectangulaire, et ce que change une conduite
d'amenée. L'hydrogramme est tracé avec les mêmes formules que le moteur.
"""

from __future__ import annotations

from typing import List, Optional, Tuple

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


def _plan(loi: str, retard: bool, rho: float) -> List[cv.Shape]:
    """Le bassin versant vu en plan, exutoire à droite.

    Largeur b₀ à l'exutoire (x = 118), b₁ à l'amont (x = 14), dans le rapport
    ρ = b₀ / (b₀ + b₁) du moteur : rectangle, triangles ou trapèze.
    """
    bleu, clair = theme.BLEU, "#93c5fd"
    formes: List[cv.Shape] = []
    sortie_x, amont_x, axe = 118.0, 14.0, 70.0
    if loi == concentration.LOI_AUCUNE:
        formes.append(cv.Oval(52, 44, 66, 52, paint=_trait(clair, plein=True)))
        formes.append(cv.Oval(52, 44, 66, 52, paint=_trait(bleu)))
        formes.append(_texte(46, 104, "ruissellement immédiat"))
    elif abs(rho - 0.5) < 1e-9:
        formes.append(cv.Rect(14, 42, 104, 56, border_radius=4, paint=_trait(clair, plein=True)))
        formes.append(cv.Rect(14, 42, 104, 56, border_radius=4, paint=_trait(bleu)))
        for x in (40, 66, 92):
            formes.append(cv.Line(x, 44, x, 96, paint=_trait(bleu, 1, pointilles=True)))
        formes.append(_texte(14, 104, "isochrones également espacées"))
    else:
        # Demi-largeurs à l'exutoire et à l'amont, la plus grande valant 48.
        plus_grande = max(rho, 1.0 - rho)
        h0, h1 = 48.0 * rho / plus_grande, 48.0 * (1.0 - rho) / plus_grande
        contour = [cv.Path.MoveTo(sortie_x, axe - h0), cv.Path.LineTo(amont_x, axe - h1),
                   cv.Path.LineTo(amont_x, axe + h1), cv.Path.LineTo(sortie_x, axe + h0),
                   cv.Path.Close()]
        formes.append(cv.Path(contour, paint=_trait(clair, plein=True)))
        formes.append(cv.Path(contour, paint=_trait(bleu)))
        # Isochrones également espacées : la surface comprise entre deux
        # d'entre elles suit la largeur — d'où la courbure de la montée.
        for x in (40, 66, 92):
            demi = h0 + (h1 - h0) * (sortie_x - x) / (sortie_x - amont_x)
            if demi > 0.5:
                formes.append(cv.Line(x, axe - demi, x, axe + demi,
                                      paint=_trait(bleu, 1, pointilles=True)))
        if rho < 0.5:
            legende = "s'élargit vers l'amont"
        else:
            legende = "se rétrécit vers l'amont"
        formes.append(_texte(14, 124, legende))
        if loi == concentration.LOI_TRAPEZE:
            # Largeurs repérées à chaque bout : b₁ à gauche du bord amont, b₀
            # juste en deçà du bord aval (la conduite et ses libellés sont à droite).
            formes.append(_texte(0, axe - 7, "b₁", bleu, 10, True))
            formes.append(_texte(sortie_x - 15, axe - 7, "b₀", theme.ARDOISE, 10, True))
    formes.append(_texte(18 if loi != "aucune" else 70, 8, "BV", bleu, 11, True))
    # Exutoire, conduite éventuelle, bassin d'orage : le tout tient dans le cadre.
    if retard:
        formes.append(cv.Line(sortie_x, axe, 180, axe, paint=_trait(theme.ARDOISE, 3)))
        formes.append(_texte(126, 52, "conduite", theme.ARDOISE))
        formes.append(_texte(124, 76, "décalage r", theme.ARDOISE))
        bassin_x = 180.0
    else:
        formes.append(cv.Line(sortie_x, axe, 150, axe, paint=_trait(theme.ARDOISE, 3)))
        bassin_x = 150.0
    formes.append(cv.Rect(bassin_x, 56, 22, 28, border_radius=3,
                          paint=_trait(theme.VERT, plein=True)))
    formes.append(_texte(bassin_x - 4, 88, "bassin", theme.VERT, 10, True))
    return formes


def _hydrogramme(loi: str, retard: bool, rho: float) -> List[cv.Shape]:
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
        a = (concentration.fraction_contributive(loi, t - r, tc, rho)
             - concentration.fraction_contributive(loi, t - r - duree, tc, rho))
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
        # Fond clair fixe : le dessin (traits ardoise, gris, bleus) est conçu
        # pour lui et restait illisible sur la surface sombre du mode sombre.
        width=largeur + 12, padding=6, border_radius=10, bgcolor="#FFFFFF",
        border=ft.border.all(1, ft.Colors.OUTLINE_VARIANT))


def schema(loi: str, retard: bool, rho: Optional[float] = None) -> ft.Control:
    """Plan du bassin versant et allure de son hydrogramme, côte à côte (ou
    l'un sous l'autre sur un écran étroit)."""
    if rho is None:
        rho = concentration.RHO_LOIS.get(loi, 0.5)
    return ft.Row([_cadre(_plan(loi, retard, rho), LARGEUR_PLAN, "Le bassin versant, vu en plan"),
                   _cadre(_hydrogramme(loi, retard, rho), LARGEUR_HYDRO,
                          "Allure du débit envoyé")],
                  wrap=True, spacing=10, run_spacing=10)
