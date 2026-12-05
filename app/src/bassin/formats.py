"""Mise en forme francophone partagée par l'interface et les rapports."""

from __future__ import annotations

import re

_DECIMALE = re.compile(r"(?<=\d)\.(?=\d)")
#: Références documentaires et numéros de version, à ne pas convertir :
#: « §8.6 », « § 8.6 », « p. 2.23 », « III.7.1.3.1 », « 3.0.0 ».
_REFERENCE = re.compile(r"§\s?[IVX]*\.?\d+(?:\.\d+)+|\bp\.\s?\d+\.\d+|\d+(?:\.\d+){2,}")


def fr(texte: str) -> str:
    """Virgule décimale francophone dans un texte déjà formaté.

    Seul un point encadré par deux chiffres est converti : les notations
    scientifiques (1e-5), les puces et la ponctuation restent intactes.
    """
    if "." not in texte:
        return texte
    # Les références ne sont pas des nombres : « §8.6 », « p. 2.23 »,
    # « III.7.1.3.1 », « 3.0.0 » gardent leurs points.
    protege = _REFERENCE.sub(lambda m: m.group(0).replace(".", "\0"), texte)
    return _DECIMALE.sub(",", protege).replace("\0", ".")


def nombre(valeur: float, decimales: int = 1, unite: str = "") -> str:
    """Nombre affiché à la française, avec unité facultative.

    Une grandeur infinie — un bassin sans débit de sortie ne se vidange jamais —
    s'écrivait « inf », qui n'est ni un nombre lisible ni du français.
    """
    valeur = float(valeur)
    if valeur != valeur:
        return "—"
    if valeur in (float("inf"), float("-inf")):
        return "∞" if valeur > 0 else "-∞"
    texte = fr(f"{valeur:.{decimales}f}")
    return f"{texte} {unite}".strip() if unite else texte


def duree_h(heures: float, decimales: int = 1) -> str:
    """Durée en heures, y compris quand il n'y en a pas.

    Un ouvrage sans débit de sortie ne se vidange jamais : le temps de vidange
    vaut alors l'infini. Formaté par ``f"{x:.1f} h"``, il s'affichait « inf h »,
    qui n'est ni du français ni une information.
    """
    valeur = float(heures)
    if valeur == float("inf"):
        return "jamais (aucun débit de sortie)"
    if valeur != valeur:                       # NaN
        return "indéterminé"
    # « 16 h 13 », comme partout ailleurs : « 16,2 h » subsistait dans les
    # info-bulles de la table QDF, la synthèse et les rapports, pour la même
    # vidange qu'un écran voisin écrivait « 16 h 13 ». ``decimales`` reste
    # accepté pour les appels existants.
    return heures_minutes(valeur)


def heures_minutes(heures: float) -> str:
    """Durée en « 16 h 13 », le format des temps de vidange partout à l'écran.

    « 16,2 h » à un endroit et « 16 h 13 » à un autre, pour la même vidange,
    obligeaient le lecteur à convertir pour vérifier qu'il s'agissait bien du
    même chiffre."""
    valeur = float(heures)
    if valeur == float("inf"):
        return "infini"
    if valeur != valeur:                       # NaN
        return "indéterminé"
    h = int(valeur)
    m = int(round((valeur - h) * 60))
    if m == 60:
        h, m = h + 1, 0
    return f"{h} h {m:02d}"
