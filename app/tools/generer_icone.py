"""Génère l'icône de l'application (PNG) sans dépendance graphique externe.

    python3 tools/generer_icone.py
"""

from __future__ import annotations

import math
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "src"))

from bassin.reports.charts import Canevas  # noqa: E402

MARINE = (11, 42, 111)
BLEU = (29, 78, 216)
CYAN = (6, 182, 212)
EAU_HAUT = (207, 250, 254)
EAU_BAS = (103, 232, 249)
BLANC = (255, 255, 255)
ORANGE = (234, 88, 12)



def _segment(x: float, y: float, a, b, demi: float) -> bool:
    """Le point (x, y) est-il à moins de ``demi`` du segment [a, b] ?"""
    (ax, ay), (bx, by) = a, b
    dx, dy = bx - ax, by - ay
    t = max(0.0, min(1.0, ((x - ax) * dx + (y - ay) * dy) / (dx * dx + dy * dy)))
    return math.hypot(x - (ax + t * dx), y - (ay + t * dy)) <= demi


def _dans_le_quatre(x: float, y: float) -> bool:
    """Le chiffre 4 de la pastille : une oblique, une barre et un fût.

    HydroBassin Pro 4.0 se distingue ainsi d'un coup d'œil des versions 2.0 et
    3.0 installées à côté. Repère écran : y vers le bas, centré sur la pastille.
    """
    demi = 0.0095
    haut, barre, bas = -0.068, 0.024, 0.070
    gauche, fut, droite = -0.045, 0.018, 0.042
    return (_segment(x, y, (fut, haut), (gauche, barre), demi)
            or _segment(x, y, (gauche, barre), (droite, barre), demi)
            or _segment(x, y, (fut, haut), (fut, bas), demi))


def melange(a, b, f):
    f = max(0.0, min(1.0, f))
    return tuple(int(round(a[i] + (b[i] - a[i]) * f)) for i in range(3))


def _fond(u: float, v: float):
    """Dégradé diagonal marine → bleu → cyan (u, v dans [0, 1])."""
    f = (u + v) / 2.0
    return melange(MARINE, BLEU, f / 0.55) if f < 0.55 else melange(BLEU, CYAN, (f - 0.55) / 0.45)


def _dans_le_carre(u: float, v: float, rayon: float = 0.23) -> bool:
    dx, dy = min(u, 1 - u), min(v, 1 - v)
    if dx < rayon and dy < rayon:
        return (rayon - dx) ** 2 + (rayon - dy) ** 2 <= rayon * rayon
    return True


def _demi_largeur(v: float, haut: float, bas: float, large: float, etroit: float) -> float:
    f = (v - haut) / (bas - haut)
    return large + (etroit - large) * f


def _couleur(u: float, v: float, fond: bool):
    """Couleur du logo au point (u, v), ou ``None`` hors du carré arrondi.

    Le dessin : la coupe d'un bassin d'orage — une cuvette blanche ouverte vers
    le haut —, son plan d'eau ondulé, et la goutte qui y tombe.
    """
    if fond and not _dans_le_carre(u, v):
        return None
    couleur = _fond(u, v) if fond else BLANC

    # Cuvette : trapèze extérieur moins trapèze intérieur, ouverte en haut.
    haut, bas, epaisseur = 0.50, 0.82, 0.052
    if haut <= v <= bas:
        dehors = _demi_largeur(v, haut, bas, 0.365, 0.235)
        dedans = dehors - epaisseur
        ecart = abs(u - 0.5)
        if ecart <= dehors:
            if ecart > dedans or v > bas - epaisseur:
                couleur = BLANC
            else:
                niveau = 0.635 + 0.011 * math.sin(2 * math.pi * (u - 0.5) / 0.21)
                if v >= niveau:
                    couleur = melange(EAU_HAUT, EAU_BAS, (v - niveau) / (bas - niveau))
    # Margelles : la paroi se prolonge à l'horizontale, comme un terrain fini.
    if haut <= v <= haut + epaisseur * 0.85 and 0.365 - epaisseur <= abs(u - 0.5) <= 0.43:
        couleur = BLANC

    # Goutte : un disque et sa pointe, au-dessus du plan d'eau.
    cx, cy, r = 0.5, 0.345, 0.092
    dx, dy = u - cx, v - cy
    if dy >= 0:
        dans = dx * dx + dy * dy <= r * r
    else:
        pointe = 2.05 * r
        dans = -dy <= pointe and abs(dx) <= r * (1 - (-dy / pointe) ** 1.35)
    if dans:
        couleur = BLANC

    # Pastille de version, en haut à droite.
    if fond:
        bx, by, br = 0.735, 0.265, 0.115
        if (u - bx) ** 2 + (v - by) ** 2 <= br * br:
            couleur = ORANGE
            if _dans_le_quatre(u - bx, v - by):
                couleur = BLANC
        elif (u - bx) ** 2 + (v - by) ** 2 <= (br + 0.018) ** 2:
            couleur = BLANC
    return couleur


def dessiner(taille: int, echelle: int = 3, fond: bool = True) -> Canevas:
    """Logo de HydroBassin Pro 4.0, lissé par sur-échantillonnage."""
    sortie = Canevas(taille, taille, BLANC)
    k = echelle * echelle
    n = float(taille * echelle)
    for y in range(taille):
        for x in range(taille):
            r_ = v_ = b_ = 0
            for sy in range(echelle):
                for sx in range(echelle):
                    c = _couleur((x * echelle + sx + 0.5) / n, (y * echelle + sy + 0.5) / n, fond)
                    c = c or BLANC
                    r_ += c[0]
                    v_ += c[1]
                    b_ += c[2]
            sortie.point(x, y, (r_ // k, v_ // k, b_ // k))
    return sortie


def ico(png_256: bytes) -> bytes:
    """Fichier .ico à une image : l'en-tête du format, puis le PNG tel quel."""
    import struct

    entete = struct.pack("<HHH", 0, 1, 1)
    entree = struct.pack("<BBBBHHII", 0, 0, 0, 0, 1, 24, len(png_256), 6 + 16)
    return entete + entree + png_256


def main() -> None:
    base = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "src", "assets")
    os.makedirs(base, exist_ok=True)
    for nom, taille in (("icon.png", 512), ("splash_android.png", 384), ("icon_512.png", 512)):
        chemin = os.path.join(base, nom)
        with open(chemin, "wb") as fh:
            fh.write(dessiner(taille).png())
        print("écrit :", chemin)
    chemin = os.path.join(base, "icon.ico")
    with open(chemin, "wb") as fh:
        fh.write(ico(dessiner(256).png()))
    print("écrit :", chemin)


if __name__ == "__main__":
    main()
