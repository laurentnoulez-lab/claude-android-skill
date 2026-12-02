"""Graphiques : description commune + rasterisation PNG en Python pur.

Aucune dépendance native (ni matplotlib, ni Pillow) : le PNG est encodé a la
main (zlib + CRC32), ce qui permet d'embarquer les graphiques dans les rapports
DOCX aussi bien sur Windows que sur Android.
"""

from __future__ import annotations

import math
import struct
import zlib
from dataclasses import dataclass, field
from typing import List, Optional, Sequence, Tuple

from ..formats import fr

Couleur = Tuple[int, int, int]

BLEU = (37, 99, 235)
BLEU_CLAIR = (147, 197, 253)
VERT = (5, 150, 105)
ORANGE = (234, 88, 12)
ROUGE = (220, 38, 38)
VIOLET = (124, 58, 237)
GRIS = (100, 116, 139)
GRIS_CLAIR = (226, 232, 240)
NOIR = (15, 23, 42)
BLANC = (255, 255, 255)


@dataclass
class Serie:
    nom: str
    points: List[Tuple[float, float]]
    couleur: Couleur = BLEU
    aire: bool = False
    pointilles: bool = False
    epaisseur: int = 2


@dataclass
class Repere:
    """Ligne de référence horizontale ou verticale."""

    valeur: float
    nom: str
    couleur: Couleur = ROUGE
    vertical: bool = False


@dataclass
class Graphique:
    titre: str = ""
    axe_x: str = ""
    axe_y: str = ""
    series: List[Serie] = field(default_factory=list)
    reperes: List[Repere] = field(default_factory=list)
    x_log: bool = False
    y_min_zero: bool = True


# ---------------------------------------------------------------------------
# Police 5x7 minimale (chiffres et quelques symboles)
# ---------------------------------------------------------------------------
_FONT = {
    "0": ("01110", "10001", "10011", "10101", "11001", "10001", "01110"),
    "1": ("00100", "01100", "00100", "00100", "00100", "00100", "01110"),
    "2": ("01110", "10001", "00001", "00010", "00100", "01000", "11111"),
    "3": ("11111", "00010", "00100", "00010", "00001", "10001", "01110"),
    "4": ("00010", "00110", "01010", "10010", "11111", "00010", "00010"),
    "5": ("11111", "10000", "11110", "00001", "00001", "10001", "01110"),
    "6": ("00110", "01000", "10000", "11110", "10001", "10001", "01110"),
    "7": ("11111", "00001", "00010", "00100", "01000", "01000", "01000"),
    "8": ("01110", "10001", "10001", "01110", "10001", "10001", "01110"),
    "9": ("01110", "10001", "10001", "01111", "00001", "00010", "01100"),
    ".": ("00000", "00000", "00000", "00000", "00000", "01100", "01100"),
    ",": ("00000", "00000", "00000", "00000", "01100", "01100", "01000"),
    "-": ("00000", "00000", "00000", "01110", "00000", "00000", "00000"),
    ":": ("00000", "01100", "01100", "00000", "01100", "01100", "00000"),
    "/": ("00001", "00010", "00010", "00100", "01000", "01000", "10000"),
    "%": ("11001", "11010", "00010", "00100", "01000", "01011", "10011"),
    "h": ("10000", "10000", "10110", "11001", "10001", "10001", "10001"),
    "j": ("00010", "00000", "00110", "00010", "00010", "10010", "01100"),
    "m": ("00000", "00000", "11010", "10101", "10101", "10101", "10101"),
    "i": ("00100", "00000", "01100", "00100", "00100", "00100", "01110"),
    "n": ("00000", "00000", "10110", "11001", "10001", "10001", "10001"),
    " ": ("00000",) * 7,
}


class Canevas:
    """Petit canevas RGB avec export PNG."""

    def __init__(self, largeur: int, hauteur: int, fond: Couleur = BLANC):
        self.w = largeur
        self.h = hauteur
        self.px = bytearray(bytes(fond) * (largeur * hauteur))

    def point(self, x: int, y: int, c: Couleur) -> None:
        if not _dessinable(x, y):
            return
        if 0 <= x < self.w and 0 <= y < self.h:
            i = (y * self.w + x) * 3
            self.px[i:i + 3] = bytes(c)

    def disque(self, x: int, y: int, r: int, c: Couleur) -> None:
        if not _dessinable(x, y):
            return
        for dy in range(-r, r + 1):
            for dx in range(-r, r + 1):
                if dx * dx + dy * dy <= r * r:
                    self.point(x + dx, y + dy, c)

    def rectangle(self, x0: int, y0: int, x1: int, y1: int, c: Couleur, plein: bool = True) -> None:
        if not _dessinable(x0, y0, x1, y1):
            return
        x0, x1 = sorted((x0, x1))
        y0, y1 = sorted((y0, y1))
        for y in range(y0, y1 + 1):
            for x in range(x0, x1 + 1):
                if plein or y in (y0, y1) or x in (x0, x1):
                    self.point(x, y, c)

    def ligne(self, x0: float, y0: float, x1: float, y1: float, c: Couleur,
              epaisseur: int = 1, pointilles: bool = False) -> None:
        if not _dessinable(x0, y0, x1, y1):
            return
        x0, y0, x1, y1 = int(round(x0)), int(round(y0)), int(round(x1)), int(round(y1))
        dx, dy = abs(x1 - x0), -abs(y1 - y0)
        sx = 1 if x0 < x1 else -1
        sy = 1 if y0 < y1 else -1
        err = dx + dy
        n = 0
        r = max(epaisseur - 1, 0)
        while True:
            if not pointilles or (n // 4) % 2 == 0:
                if r:
                    self.disque(x0, y0, r, c)
                else:
                    self.point(x0, y0, c)
            if x0 == x1 and y0 == y1:
                break
            e2 = 2 * err
            if e2 >= dy:
                err += dy
                x0 += sx
            if e2 <= dx:
                err += dx
                y0 += sy
            n += 1

    def texte(self, x: int, y: int, texte: str, c: Couleur = NOIR, echelle: int = 1) -> None:
        if not _dessinable(x, y):
            return
        cx = x
        for ch in texte:
            glyphe = _FONT.get(ch)
            if glyphe is None:
                cx += 6 * echelle
                continue
            for gy, ligne in enumerate(glyphe):
                for gx, bit in enumerate(ligne):
                    if bit == "1":
                        for ey in range(echelle):
                            for ex in range(echelle):
                                self.point(cx + gx * echelle + ex, y + gy * echelle + ey, c)
            cx += 6 * echelle

    def largeur_texte(self, texte: str, echelle: int = 1) -> int:
        return len(texte) * 6 * echelle

    def png(self) -> bytes:
        brut = bytearray()
        for y in range(self.h):
            brut.append(0)
            brut.extend(self.px[y * self.w * 3:(y + 1) * self.w * 3])

        def bloc(typ: bytes, data: bytes) -> bytes:
            entete = struct.pack(">I", len(data)) + typ + data
            return entete + struct.pack(">I", zlib.crc32(typ + data) & 0xFFFFFFFF)

        ihdr = struct.pack(">IIBBBBB", self.w, self.h, 8, 2, 0, 0, 0)
        return (b"\x89PNG\r\n\x1a\n" + bloc(b"IHDR", ihdr)
                + bloc(b"IDAT", zlib.compress(bytes(brut), 9)) + bloc(b"IEND", b""))


def _dessinable(*coordonnees: float) -> bool:
    """Ces coordonnées désignent-elles un endroit du dessin ?

    Une grandeur infinie ou indéterminée n'a pas de place sur une image : la
    convertir en pixel lève ``ValueError``, et tout le dossier tombait avec elle.
    Ce qui n'a pas de position ne se dessine pas ; le reste de la figure, ses
    axes et sa légende, restent lisibles, et c'est l'alerte du moteur qui dit à
    l'utilisateur ce qui cloche dans sa saisie.
    """
    return all(isinstance(v, (int, float)) and math.isfinite(v) for v in coordonnees)


# ---------------------------------------------------------------------------
# Echelles et graduations
# ---------------------------------------------------------------------------
def graduations(vmin: float, vmax: float, n: int = 5) -> List[float]:
    """Graduations "rondes" couvrant l'intervalle.

    Un projet relu d'un fichier peut porter une grandeur infinie ou
    indéterminée : l'axe n'a alors pas de graduation, mais le tracé ne doit pas
    faire tomber l'application — le reste de la page, lui, reste lisible.
    """
    if not (math.isfinite(vmin) and math.isfinite(vmax)):
        return [vmin] if math.isfinite(vmin) else []
    if vmax <= vmin:
        return [vmin]
    brut = (vmax - vmin) / max(n, 1)
    magnitude = 10 ** math.floor(math.log10(brut))
    pas = magnitude
    for mult in (1, 2, 2.5, 5, 10):
        pas = magnitude * mult
        if brut <= pas:
            break
    debut = math.floor(vmin / pas) * pas
    out: List[float] = []
    v = debut
    while v <= vmax + pas * 0.001:
        if v >= vmin - pas * 0.001:
            out.append(round(v, 10))
        v += pas
    return out


def series_debits(sim, unites: bool = False) -> List[Serie]:
    """Séries de débits, décomposées quand un bassin amont alimente l'ouvrage.

    Séparer l'apport amont du ruissellement direct rend visible ce que la somme
    masquait : le bassin amont continue de déverser après l'averse, et sa surverse
    éventuelle fait bondir le débit entrant.
    """
    suffixe = " [l/s]" if unites else ""
    exactes = list(getattr(sim, "courbes_exactes", None) or [])
    if getattr(sim, "avec_grands_bassins", False) and len(exactes) == len(sim.composantes):
        # Bassins versants étendus : chaque hydrogramme est tracé exactement,
        # sans les paliers du calcul (même pointe, mêmes volumes) ; le total
        # entrant en est la somme exacte, apport amont compris.
        from ..core.hydrogrammes import _somme_exacte

        palette = [ORANGE, (14, 116, 144), (190, 24, 93), (77, 124, 15), (161, 98, 7),
                   (71, 85, 105)]
        fin = sim.pas[-1].t_min if sim.pas else 0.0
        series = []
        lisses, marches = [], []
        n_bv = 0
        for i, (nom, apport) in enumerate(sim.composantes):
            if nom.startswith("Ruissellement ") and i == 0:
                couleur = BLEU
            elif nom == "Ouvrages amont" and i == len(sim.composantes) - 1 and sim.avec_amont:
                couleur, nom = VIOLET, "Apport du bassin amont"
            else:
                couleur = palette[n_bv % len(palette)]
                n_bv += 1
            courbe = exactes[i]
            if courbe is None:
                marches.append(apport)
                points = [(p.t_min, p.q_composantes[i]) for p in sim.pas]
            else:
                lisses.append(courbe)
                points = _jusqu_a(courbe, fin)
            series.append(Serie(f"{nom}{suffixe}", points, couleur))
        series.append(Serie(f"Total entrant{suffixe}",
                            _jusqu_a(_somme_exacte(lisses, marches), fin), BLEU_CLAIR,
                            pointilles=True))
    elif getattr(sim, "avec_grands_bassins", False):
        # Bassins versants étendus : chaque hydrogramme est tracé pour lui-même,
        # le total entrant en pointillés.
        palette = [ORANGE, (14, 116, 144), (190, 24, 93), (77, 124, 15), (161, 98, 7),
                   (71, 85, 105)]
        series = []
        n_bv = 0
        for i, (nom, _) in enumerate(sim.composantes):
            if nom.startswith("Ruissellement ") and i == 0:
                couleur = BLEU
            elif nom == "Ouvrages amont" and i == len(sim.composantes) - 1 and sim.avec_amont:
                couleur, nom = VIOLET, "Apport du bassin amont"
            else:
                couleur = palette[n_bv % len(palette)]
                n_bv += 1
            series.append(Serie(f"{nom}{suffixe}", [(p.t_min, p.q_composantes[i])
                                                     for p in sim.pas], couleur))
        series.append(Serie(f"Total entrant{suffixe}", [(p.t_min, p.q_entrant_ls)
                                                         for p in sim.pas], BLEU_CLAIR,
                            pointilles=True))
    elif sim.avec_amont and sim.composantes and sim.composantes[-1][0] == "Ouvrages amont":
        # Tracés exacts : le ruissellement direct est un créneau, l'apport amont
        # un escalier dont les marches tombent aux instants où l'ouvrage amont
        # change de régime. Reliés de nœud en nœud, ils devenaient des pentes
        # (6,9 l/s d'écart à la fin de la pluie sur l'exemple).
        from ..core.hydrogrammes import _somme_exacte

        fin = sim.pas[-1].t_min if sim.pas else 0.0
        amont = sim.composantes[-1][1]
        directs = [c for c in exactes[:-1] if c]
        series = [
            Serie(f"Ruissellement direct{suffixe}", _jusqu_a(_somme_exacte(directs, []), fin)
                  if directs else [(0.0, 0.0), (fin, 0.0)], BLEU),
            Serie(f"Apport du bassin amont{suffixe}",
                  _jusqu_a(_somme_exacte([], [amont]), fin), VIOLET),
            Serie(f"Total entrant{suffixe}", _jusqu_a(_somme_exacte(directs, [amont]), fin),
                  BLEU_CLAIR, pointilles=True),
        ]
    elif sim.avec_amont:
        series = [
            Serie(f"Ruissellement direct{suffixe}",
                         [(p.t_min, p.q_direct_ls) for p in sim.pas], BLEU),
            Serie(f"Apport du bassin amont{suffixe}",
                         [(p.t_min, p.q_amont_ls) for p in sim.pas], VIOLET),
            Serie(f"Total entrant{suffixe}",
                         [(p.t_min, p.q_entrant_ls) for p in sim.pas], BLEU_CLAIR,
                         pointilles=True),
        ]
    elif len(exactes) == 1 and exactes[0] is not None and sim.pas:
        # Une pluie en bloc : un créneau, fronts verticaux compris.
        series = [Serie(f"Débit entrant{suffixe}", _jusqu_a(exactes[0], sim.pas[-1].t_min),
                        BLEU)]
    elif sim.pas and len(exactes) == len(sim.composantes) and sim.composantes:
        # Entrée exacte dans tous les autres cas (un apport amont nul, par
        # exemple) : reliée de nœud en nœud, la fin de la pluie devenait une
        # pente de plusieurs minutes.
        from ..core.hydrogrammes import _somme_exacte

        lisses = [c for c in exactes if c]
        marches = [a for (_n, a), c in zip(sim.composantes, exactes) if c is None]
        series = [Serie(f"Débit entrant{suffixe}",
                        _jusqu_a(_somme_exacte(lisses, marches), sim.pas[-1].t_min), BLEU)]
    else:
        series = [Serie(f"Débit entrant{suffixe}",
                               [(p.t_min, p.q_entrant_ls) for p in sim.pas], BLEU)]
    if getattr(sim, "regimes", None):
        # Débits sortants régime par régime : la mise en service de l'ajutage,
        # le débordement et le retour à vide tombent à leur instant exact ; un
        # niveau calé sur un seuil suit l'entrée exacte.
        from ..core import hydrogrammes as hg

        fin = sim.pas[-1].t_min if sim.pas else 0.0
        entree = next((x.points for x in series
                       if x.nom in (f"Total entrant{suffixe}", f"Débit entrant{suffixe}")), None)
        exacte = entree is not None and not (len(entree) == len(sim.pas) and all(
            abs(t - p.t_min) <= 1e-12 for (t, _), p in zip(entree, sim.pas)))
        if exacte:
            sortie = hg.courbe_exacte(sim.regimes, entree, (hg.INFILTRATION, hg.AJUTAGE))
            debord = hg.courbe_exacte(sim.regimes, entree, (hg.TROP_PLEIN,))
        else:
            fronts = {0.0, sim.duree_pluie_min}
            for _nom, apport in sim.composantes:
                fronts.update(apport.bornes())
            sortie = hg.courbe_par_regimes(sim.regimes, lambda r: r[3] + r[4], fronts)
            debord = hg.courbe_par_regimes(sim.regimes, lambda r: r[5], fronts)
        series.append(Serie(f"Débit sortant{suffixe}", _jusqu_a(sortie, fin), VERT))
        series.append(Serie(f"Débordement{suffixe}", _jusqu_a(debord, fin), ROUGE))
        return series
    series.append(Serie(f"Débit sortant{suffixe}",
                               [(p.t_min, p.q_sortant_ls) for p in sim.pas], VERT))
    series.append(Serie(f"Débordement{suffixe}",
                               [(p.t_min, p.q_debordement_ls) for p in sim.pas], ROUGE))
    return series


def fin_d_activite(series: List[Serie], marge: float = 1.10) -> float:
    """Instant de coupure d'un graphique : 110 % du dernier instant où une
    série vaut encore quelque chose (0,5 % de son maximum, en valeur absolue,
    groupe par groupe). 0 si rien ne s'arrête — un plan d'eau permanent."""
    fin = 0.0
    for x in series:
        sommet = max((abs(y) for _, y in x.points), default=0.0)
        if sommet <= 0:
            continue
        seuil = 0.005 * sommet
        for (t0, y0), (t1, y1) in zip(x.points, x.points[1:]):
            if abs(y1) > seuil:
                fin = max(fin, t1)
            elif abs(y0) > seuil and t1 > t0:
                fin = max(fin, t0 + (abs(y0) - seuil) / (abs(y0) - abs(y1)) * (t1 - t0))
    return fin * marge


def couper(series: List[Serie], fin: float) -> List[Serie]:
    """Coupe les séries à l'instant ``fin`` (valeur interpolée à la coupure)."""
    if fin <= 0:
        return series
    for x in series:
        if not x.points or x.points[-1][0] <= fin:
            continue
        garde = [pt for pt in x.points if pt[0] <= fin]
        suite = next(pt for pt in x.points if pt[0] > fin)
        if garde:
            (t0, y0), (t1, y1) = garde[-1], suite
            garde.append((fin, y0 + (y1 - y0) * (fin - t0) / (t1 - t0) if t1 > t0 else y1))
        x.points = garde
    return series


def recadrer(series: List[Serie], marge: float = 1.10) -> List[Serie]:
    """Coupe les séries peu après la fin de toute activité.

    Une simulation court bien au-delà du retour à vide : le graphique d'un
    bassin vide après 20 h s'étendait sur 40 h. Un plan d'eau permanent, qui
    ne revient jamais à zéro, garde toute sa simulation."""
    return couper(series, fin_d_activite(series, marge))


def fenetre_simulation(sim) -> float:
    """Fenêtre commune aux graphiques d'une simulation (volume et débits)."""
    from ..core import hydrogrammes as hg

    return fin_d_activite([Serie("v", hg.courbe_volume(sim), BLEU)] + series_debits(sim))


def _jusqu_a(points, fin: float):
    """Une courbe prolongée à zéro jusqu'à la fin de la simulation."""
    points = list(points)
    if points and points[-1][0] < fin:
        points.append((fin, points[-1][1] if points[-1][1] == 0 else 0.0))
    return points


def format_nombre(v: float) -> str:
    """Graduation d'axe, virgule décimale comprise (la police 5x7 a la virgule)."""
    return fr(_format_nombre(v))


def _format_nombre(v: float) -> str:
    a = abs(v)
    if a >= 100:
        return f"{v:.0f}"
    if a >= 10:
        return f"{v:.0f}" if abs(v - round(v)) < 0.05 else f"{v:.1f}"
    if a >= 1:
        return f"{v:.1f}"
    if a == 0:
        return "0"
    return f"{v:.2f}"


def format_duree_courte(minutes: float, decimale: bool = False) -> str:
    if minutes < 60:
        return f"{minutes:.0f}min"
    chiffres = 1 if decimale else 0
    if minutes < 1440:
        return fr(f"{minutes / 60:.{chiffres}f}") + "h"
    return fr(f"{minutes / 1440:.{chiffres}f}") + "j"


def axe_est_temporel(axe_x: str) -> bool:
    """Dit si l'abscisse porte un temps, et s'étiquette donc en min, h ou j.

    L'accent compte. Faute de le prévoir, le rendu PNG — celui qu'emporte le
    rapport Word — graduait « Durée de pluie » en minutes brutes et superposait
    « 10000 » et « 20000 », là où le PDF écrivait « 17h » et « 1j » sur le même
    graphique. Les trois traceurs posent désormais la question ici.
    """
    return axe_x.lower().startswith(("duree", "durée", "temps"))


#: Pas « ronds » d'un axe de temps linéaire [min] : une graduation tous les
#: 200 min s'affichait « 3h », « 7h », « 10h » — trois heures vingt lue trois
#: heures. Ces pas tombent sur des durées qu'on lit sans calcul.
PAS_TEMPS_MIN = (1, 2, 5, 10, 15, 20, 30, 60, 120, 180, 240, 360, 480, 720, 1440, 2880,
                 4320, 7200, 10080, 14400, 20160, 43200, 86400)
#: Graduations d'un axe de temps logarithmique [min], de la minute aux 60 jours.
REPERES_TEMPS_LOG = (1, 5, 10, 30, 60, 180, 360, 720, 1440, 4320, 10080, 43200, 86400)
#: Les mêmes, allégés quand l'axe en porterait trop pour rester lisible.
REPERES_TEMPS_LOG_ALLEGES = (1, 10, 60, 360, 1440, 10080, 43200)


def intitule_axe_x(axe_x: str) -> str:
    """Titre affiché de l'abscisse. Un axe de temps est gradué en min, h ou j,
    chaque graduation portant son unité : « Temps [min] » sous des graduations
    « 2h », « 4h » se contredisait. L'unité entre crochets tombe donc."""
    if axe_est_temporel(axe_x):
        return axe_x.partition("[")[0].strip()
    return axe_x


def graduations_x(graphique: "Graphique", xmin: float, xmax: float,
                  n: int = 6) -> Tuple[List[float], List[str]]:
    """Graduations et libellés de l'axe des abscisses, pour l'écran comme les rapports.

    Un axe de durée se gradue en durées rondes (30 min, 1 h, 3 h, 1 j…) ;
    les autres en nombres ronds, décades 1-2-5 en échelle logarithmique.
    """
    temps = axe_est_temporel(graphique.axe_x)
    if not (math.isfinite(xmin) and math.isfinite(xmax)):
        return [], []
    if graphique.x_log:
        if temps:
            ticks = [v for v in REPERES_TEMPS_LOG if xmin <= v <= xmax]
            if len(ticks) > 8:
                ticks = [v for v in REPERES_TEMPS_LOG_ALLEGES if xmin <= v <= xmax]
        else:
            ticks = []
            d = 10 ** math.floor(math.log10(max(xmin, 1e-9)))
            while d <= xmax * 10:
                for m in (1, 2, 5):
                    if xmin <= d * m <= xmax:
                        ticks.append(d * m)
                d *= 10
    elif temps and xmax > xmin:
        etendue = xmax - xmin
        pas = next((p for p in PAS_TEMPS_MIN if etendue / p <= n), None)
        if pas is None:
            pas = PAS_TEMPS_MIN[-1] * math.ceil(etendue / n / PAS_TEMPS_MIN[-1])
        v = math.ceil(xmin / pas - 1e-9) * pas
        ticks = []
        while v <= xmax + 1e-9:
            ticks.append(float(v))
            v += pas
    else:
        ticks = graduations(xmin, xmax, n)
    libelles = ([format_duree_exacte(v) for v in ticks] if temps
                else [format_nombre(v) for v in ticks])
    return ticks, libelles


def format_duree_exacte(minutes: float) -> str:
    """Durée d'une graduation, sans arrondi : « 3h », « 1j12h », « 1h30 »."""
    m = int(round(minutes))
    if m < 60:
        return f"{m}min"
    if m < 1440:
        h, reste = divmod(m, 60)
        return f"{h}h" if reste == 0 else f"{h}h{reste:02d}"
    j, reste = divmod(m, 1440)
    if reste == 0:
        return f"{j}j"
    h, mm = divmod(reste, 60)
    return f"{j}j{h}h" if mm == 0 else f"{j}j{h}h{mm:02d}"


def etiquettes_de_temps(valeurs: Sequence[float]) -> List[str]:
    """Étiquette les graduations d'un axe de temps, sans jamais deux fois la même.

    Les graduations d'un axe linéaire tombent rarement sur l'heure ou le jour
    juste. Arrondies à l'entier, deux graduations voisines de la simulation d'un
    réseau — dont l'horizon se compte en jours — portaient toutes deux « 1j ».
    La décimale ne s'ajoute donc qu'en cas de confusion, pour ne pas alourdir
    les axes qui s'en passent.
    """
    courtes = [format_duree_courte(v) for v in valeurs]
    if len(set(courtes)) == len(courtes):
        return courtes
    return [format_duree_courte(v, decimale=True) for v in valeurs]


@dataclass
class Cadre:
    """Zone de trace et transformation coordonnées -> pixels."""

    x0: int
    y0: int
    x1: int
    y1: int
    xmin: float
    xmax: float
    ymin: float
    ymax: float
    x_log: bool = False

    def px(self, x: float) -> float:
        if self.x_log:
            lx = math.log10(max(x, 1e-9))
            lmin = math.log10(max(self.xmin, 1e-9))
            lmax = math.log10(max(self.xmax, 1e-9))
            f = (lx - lmin) / (lmax - lmin) if lmax > lmin else 0.0
        else:
            f = (x - self.xmin) / (self.xmax - self.xmin) if self.xmax > self.xmin else 0.0
        return self.x0 + f * (self.x1 - self.x0)

    def py(self, y: float) -> float:
        f = (y - self.ymin) / (self.ymax - self.ymin) if self.ymax > self.ymin else 0.0
        return self.y1 - f * (self.y1 - self.y0)


def bornes(graphique: Graphique) -> Tuple[float, float, float, float]:
    xs = [x for s in graphique.series for x, _ in s.points]
    ys = [y for s in graphique.series for _, y in s.points]
    ys += [r.valeur for r in graphique.reperes if not r.vertical]
    xs += [r.valeur for r in graphique.reperes if r.vertical]
    if not xs or not ys:
        return 0.0, 1.0, 0.0, 1.0
    xmin, xmax = min(xs), max(xs)
    ymin, ymax = min(ys), max(ys)
    if graphique.y_min_zero:
        ymin = min(ymin, 0.0)
    if ymax <= ymin:
        ymax = ymin + 1.0
    ymax += (ymax - ymin) * 0.08
    if xmax <= xmin:
        xmax = xmin + 1.0
    return xmin, xmax, ymin, ymax


def rendre_png(graphique: Graphique, largeur: int = 900, hauteur: int = 460, echelle_texte: int = 2) -> bytes:
    """Rasterise le graphique et renvoie les octets PNG."""
    c = Canevas(largeur, hauteur)
    marge_g, marge_d, marge_h, marge_b = 70, 24, 26, 48
    xmin, xmax, ymin, ymax = bornes(graphique)
    cadre = Cadre(marge_g, marge_h, largeur - marge_d, hauteur - marge_b, xmin, xmax, ymin, ymax, graphique.x_log)

    ticks_x, libelles_x = graduations_x(graphique, xmin, xmax, 6)
    for v, etiquette in zip(ticks_x, libelles_x):
        x = cadre.px(v)
        c.ligne(x, cadre.y0, x, cadre.y1, GRIS_CLAIR, 1)
        c.texte(int(x) - c.largeur_texte(etiquette, echelle_texte) // 2, cadre.y1 + 8, etiquette, GRIS, echelle_texte)
    for v in graduations(ymin, ymax, 5):
        y = cadre.py(v)
        c.ligne(cadre.x0, y, cadre.x1, y, GRIS_CLAIR, 1)
        etiquette = format_nombre(v)
        c.texte(cadre.x0 - 8 - c.largeur_texte(etiquette, echelle_texte), int(y) - 3 * echelle_texte,
                etiquette, GRIS, echelle_texte)

    for s in graphique.series:
        if not s.points or not s.aire:
            continue
        base = cadre.py(max(ymin, 0.0))
        pastel = tuple(min(255, int(v + (255 - v) * 0.80)) for v in s.couleur)
        for (x0, y0), (x1, y1) in zip(s.points, s.points[1:]):
            px0, px1 = cadre.px(x0), cadre.px(x1)
            py0, py1 = cadre.py(y0), cadre.py(y1)
            col0, col1 = int(math.floor(px0)), int(math.ceil(px1))
            for col in range(col0, col1 + 1):
                f = (col - px0) / (px1 - px0) if px1 > px0 else 0.0
                f = min(max(f, 0.0), 1.0)
                c.ligne(col, py0 + (py1 - py0) * f, col, base, pastel, 1)

    for r in graphique.reperes:
        if r.vertical:
            c.ligne(cadre.px(r.valeur), cadre.y0, cadre.px(r.valeur), cadre.y1, r.couleur, 1, pointilles=True)
        else:
            c.ligne(cadre.x0, cadre.py(r.valeur), cadre.x1, cadre.py(r.valeur), r.couleur, 2, pointilles=True)

    for s in graphique.series:
        for p0, p1 in zip(s.points, s.points[1:]):
            c.ligne(cadre.px(p0[0]), cadre.py(p0[1]), cadre.px(p1[0]), cadre.py(p1[1]),
                    s.couleur, s.epaisseur, s.pointilles)

    c.ligne(cadre.x0, cadre.y0, cadre.x0, cadre.y1, GRIS, 1)
    c.ligne(cadre.x0, cadre.y1, cadre.x1, cadre.y1, GRIS, 1)

    x = cadre.x0
    y = hauteur - 16
    for s in graphique.series:
        c.rectangle(x, y, x + 18, y + 8, s.couleur)
        x += 26
    for r in graphique.reperes:
        c.rectangle(x, y + 2, x + 18, y + 6, r.couleur)
        x += 26
    return c.png()


def legende_texte(graphique: Graphique) -> str:
    """Légende textuelle (les PNG générés ne contiennent que des pastilles)."""
    return " | ".join([s.nom for s in graphique.series] + [r.nom for r in graphique.reperes])
