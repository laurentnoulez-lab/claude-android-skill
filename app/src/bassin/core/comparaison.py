"""Comparaison des périodes de retour : le même projet sous d'autres pluies.

Le projet est dimensionné pour une période de retour ; le maître d'ouvrage
demande souvent ce qu'il en coûterait de viser plus haut, ou ce que l'ouvrage
laisse passer au-delà. Le réseau entier est donc recalculé pour quelques
périodes usuelles, sur une **copie** : le projet ouvert n'est jamais touché.
"""

from __future__ import annotations

import copy
from dataclasses import dataclass
from typing import List, Optional, Sequence

from . import hydro, rainfall

#: Périodes de retour confrontées, en années.
PERIODES_COMPAREES = (10, 25, 50, 100)


@dataclass
class LigneComparaison:
    """Ce que demande un ouvrage sous une période de retour donnée."""

    periode_retour: int
    volume_m3: float
    duree_critique_hm: str
    temps_vidange_hm: str
    conforme: bool
    #: Vrai pour la période de retour du projet lui-même.
    de_projet: bool = False
    #: Volume encodé de l'ouvrage, pour dire s'il tient sous cette pluie.
    volume_encode_m3: float = 0.0

    @property
    def tient(self) -> Optional[bool]:
        """L'ouvrage encodé suffit-il ? ``None`` s'il n'est pas encodé."""
        if self.volume_encode_m3 <= 0:
            return None
        return self.volume_encode_m3 + 1e-6 >= self.volume_m3


def periodes(periode_projet: int, disponibles: Sequence[int]) -> List[int]:
    """Périodes comparées : les usuelles, plus celle du projet, si le GTI les donne."""
    voulues = set(PERIODES_COMPAREES) | {int(periode_projet)}
    return sorted(t for t in voulues if t in set(disponibles))


def _disponibles(commune_ins: str) -> List[int]:
    """Récurrences tabulées par le GTI (les mêmes pour toutes les communes)."""
    return list(rainfall.RETURN_PERIODS)


def _ligne(resultat: hydro.Resultat, t: int, periode_projet: int,
           volume_encode: float) -> LigneComparaison:
    return LigneComparaison(
        periode_retour=t,
        volume_m3=resultat.volume_m3,
        # Sans débit de sortie, il n'y a pas de pluie critique : « 60 j » ne
        # serait que le bout de la grille des durées.
        duree_critique_hm=resultat.duree_critique_hm if resultat.dimensionnable else "—",
        temps_vidange_hm=resultat.temps_vidange_hm if resultat.dimensionnable else "—",
        conforme=resultat.conforme,
        de_projet=(t == int(periode_projet)),
        volume_encode_m3=volume_encode,
    )


def comparer_projet(projet, scenario: str) -> List[LigneComparaison]:
    """Bassin isolé : un dimensionnement par période de retour."""
    lignes = []
    for t in periodes(projet.periode_retour, _disponibles(projet.commune_ins)):
        copie = copy.deepcopy(projet)
        copie.periode_retour = t
        res = hydro.dimensionner(copie, scenario, avec_minima=False)
        lignes.append(_ligne(res, t, projet.periode_retour, projet.bassin.volume_total_m3))
    return lignes


def comparer_systeme(systeme, identifiant: str) -> List[LigneComparaison]:
    """Ouvrage d'un réseau : tout le réseau est recalculé sous chaque pluie.

    L'apport des ouvrages amont dépend lui aussi de la pluie : ne changer que
    l'étude de l'ouvrage visé donnerait un volume qui n'existe sous aucune
    averse.
    """
    from . import reseau as mod_reseau

    lignes = []
    for t in periodes(systeme.periode_retour, _disponibles(systeme.commune_ins)):
        copie = copy.deepcopy(systeme)
        copie.periode_retour = t
        for fiche in mod_reseau.dimensionner(copie, avec_minima=False):
            if fiche.ouvrage.id == identifiant:
                lignes.append(_ligne(fiche.resultat, t, systeme.periode_retour,
                                     fiche.volume_encode_m3))
    return lignes
