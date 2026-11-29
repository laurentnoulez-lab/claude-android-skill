"""Débits en fonction du temps, objet par objet du réseau.

Chaque bassin versant et chaque bassin d'orage est vu comme un objet traversé
par l'eau :

* un **bassin versant** envoie un débit à son bassin d'orage — un créneau pour
  une pluie en bloc, un hydrogramme étalé s'il est « grand » (k, t_c,
  décalage) ;
* un **bassin d'orage** reçoit un débit d'entrée, rejette un débit de sortie
  (infiltration + ajutage + surverse), et la différence le remplit : débit de
  remplissage dV/dt et volume accumulé ;
* l'**exutoire** reçoit ce que rejettent les ouvrages terminaux.

Pour chaque durée de pluie demandée — celles des tableaux QDF, ou une durée
libre — on calcule la courbe correspondante, avec la pluie de projet du GTI
(commune, période de retour et source du projet). Les calculs sont ceux du
moteur : rien n'est recalculé autrement qu'à l'écran « Bassin réel ».
"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Dict, List, Optional, Sequence, Tuple

from . import concentration, rainfall, reseau, simulation

VERSANT = "versant"
OUVRAGE = "ouvrage"
EXUTOIRE = "exutoire"
#: Clé de l'exutoire dans le schéma du réseau.
CLE_EXUTOIRE = "__exutoire__"
PREFIXE_VERSANT = "bv:"

#: Durées cochées à l'ouverture [min] : de l'averse d'orage à la pluie longue.
DUREES_PAR_DEFAUT: Tuple[float, ...] = (30.0, 60.0, 120.0, 360.0)

ENTREE, SORTIE, REMPLISSAGE, VOLUME, DEBIT = "entree", "sortie", "remplissage", "volume", "debit"
#: (clé, libellé, unité) des grandeurs affichées pour chaque genre d'objet.
GRANDEURS: Dict[str, Tuple[Tuple[str, str, str], ...]] = {
    VERSANT: ((DEBIT, "Débit envoyé au bassin d'orage", "l/s"),),
    OUVRAGE: ((ENTREE, "Débit d'entrée", "l/s"),
              (SORTIE, "Débit de sortie", "l/s"),
              (REMPLISSAGE, "Débit de remplissage", "l/s"),
              (VOLUME, "Volume accumulé", "m³")),
    EXUTOIRE: ((DEBIT, "Débit rejeté à l'exutoire", "l/s"),),
}

#: Points d'une simulation de bassin : assez pour une courbe nette, sans
#: alourdir le graphique quand plusieurs durées se superposent.
POINTS_SIMULATION = 240


@dataclass
class Courbe:
    """Une grandeur en fonction du temps, pour une durée de pluie."""

    duree_min: float
    hauteur_mm: float
    points: List[Tuple[float, float]] = field(default_factory=list)

    @property
    def maximum(self) -> float:
        return max((y for _, y in self.points), default=0.0)

    @property
    def instant_du_maximum_min(self) -> float:
        meilleur = max(self.points, key=lambda p: p[1], default=(0.0, 0.0))
        return meilleur[0]


@dataclass
class Hydrogrammes:
    """Toutes les courbes d'un objet, grandeur par grandeur."""

    cle: str
    genre: str
    nom: str
    periode_retour: int
    courbes: Dict[str, List[Courbe]] = field(default_factory=dict)
    #: Volume ruisselé ou transité par durée [m³] (bassin versant, exutoire).
    volumes_m3: Dict[float, float] = field(default_factory=dict)


def genre_de(cle: str) -> str:
    if cle == CLE_EXUTOIRE:
        return EXUTOIRE
    return VERSANT if cle.startswith(PREFIXE_VERSANT) else OUVRAGE


def nom_de(systeme: reseau.Systeme, cle: str) -> str:
    genre = genre_de(cle)
    if genre == EXUTOIRE:
        return "Exutoire"
    if genre == VERSANT:
        bv = next((b for b in systeme.bassins_versants
                   if b.id == cle[len(PREFIXE_VERSANT):]), None)
        return bv.nom if bv is not None else "?"
    o = systeme.ouvrage(cle)
    return o.nom if o is not None else "?"


def cle_versant(identifiant: str) -> str:
    return PREFIXE_VERSANT + identifiant


def _paliers(apport: simulation.Apport) -> List[Tuple[float, float]]:
    """Un débit en paliers, tracé tel quel : marches verticales comprises."""
    points: List[Tuple[float, float]] = [(0.0, 0.0)]
    t_prec = 0.0
    for t0, t1, q in apport.segments:
        if t0 > t_prec + 1e-9:
            points += [(t_prec, 0.0), (t0, 0.0)]
        points += [(t0, q), (t1, q)]
        t_prec = t1
    points.append((t_prec, 0.0))
    return points


def _prolonger(courbes: List[Courbe], valeur_finale: Optional[float] = 0.0) -> None:
    """Toutes les courbes d'un graphique s'étendent jusqu'au même instant."""
    fin = max((c.points[-1][0] for c in courbes if c.points), default=0.0)
    fin *= 1.03
    for c in courbes:
        if c.points and c.points[-1][0] < fin:
            y = c.points[-1][1] if valeur_finale is None else valeur_finale
            c.points.append((fin, y))


def _source(systeme: reseau.Systeme, periode_retour: Optional[int]) -> rainfall.SourcePluie:
    return rainfall.SourcePluie(systeme.commune_ins, periode_retour or systeme.periode_retour,
                                systeme.source_pluie)


def versant(systeme: reseau.Systeme, identifiant: str, durees: Sequence[float],
            periode_retour: Optional[int] = None) -> Hydrogrammes:
    """Débit envoyé au bassin d'orage par un bassin versant."""
    systeme.synchroniser()
    bv = next(b for b in systeme.bassins_versants if b.id == identifiant)
    src = _source(systeme, periode_retour)
    spec = concentration.specification(bv)
    sortie = Hydrogrammes(cle_versant(identifiant), VERSANT, bv.nom, src.periode_retour)
    courbes: List[Courbe] = []
    for d in durees:
        h = src.hauteur(d)
        if spec is not None:
            apport = concentration.hydrogramme(spec, h, d)
        else:
            q = h * bv.aire_ponderee_m2 / (d * 60.0) if d > 0 else 0.0
            apport = simulation.Apport([(0.0, float(d), q)] if q > 0 else [])
        courbes.append(Courbe(d, h, _paliers(apport)))
        sortie.volumes_m3[d] = apport.volume_m3
    _prolonger(courbes)
    sortie.courbes[DEBIT] = courbes
    return sortie


def _en_paliers(pas: List[simulation.PasSimulation], valeur) -> List[Tuple[float, float]]:
    """Une grandeur moyenne sur chaque pas de calcul, tracée en paliers."""
    points: List[Tuple[float, float]] = []
    for avant, apres in zip(pas, pas[1:]):
        v = valeur(avant, apres)
        points += [(avant.t_min, v), (apres.t_min, v)]
    return points


def ouvrage(systeme: reseau.Systeme, identifiant: str, durees: Sequence[float],
            periode_retour: Optional[int] = None) -> Hydrogrammes:
    """Entrée, sortie, remplissage et volume d'un bassin d'orage.

    Chaque durée est simulée sur tout le réseau, de l'amont vers l'aval : le
    débit d'entrée comprend ce que restituent les ouvrages amont, exactement
    comme dans la simulation du système.
    """
    o = systeme.ouvrage(identifiant)
    sortie = Hydrogrammes(identifiant, OUVRAGE, o.nom if o else "?",
                          periode_retour or systeme.periode_retour)
    par_grandeur: Dict[str, List[Courbe]] = {ENTREE: [], SORTIE: [], REMPLISSAGE: [], VOLUME: []}
    for d in durees:
        sim = reseau.simuler(systeme, d, periode_retour, n_points=POINTS_SIMULATION)
        res = next((r for ouv, r in sim.resultats if ouv.id == identifiant), None)
        if res is None or not res.pas:
            continue
        h = sim.hauteur_mm
        pas = res.pas
        par_grandeur[ENTREE].append(Courbe(d, h, _en_paliers(pas, lambda a, b: b.q_entrant_ls)))
        par_grandeur[SORTIE].append(Courbe(d, h, _en_paliers(
            pas, lambda a, b: b.q_sortant_ls + b.q_debordement_ls)))
        par_grandeur[REMPLISSAGE].append(Courbe(d, h, _en_paliers(
            pas, lambda a, b: ((b.volume_m3 - a.volume_m3) * 1000.0 / ((b.t_min - a.t_min) * 60.0)
                               if b.t_min > a.t_min else 0.0))))
        par_grandeur[VOLUME].append(Courbe(d, h, [(p.t_min, p.volume_m3) for p in pas]))
    for cle, courbes in par_grandeur.items():
        _prolonger(courbes, None if cle == VOLUME else 0.0)
    sortie.courbes = par_grandeur
    return sortie


def exutoire(systeme: reseau.Systeme, durees: Sequence[float],
             periode_retour: Optional[int] = None) -> Hydrogrammes:
    """Débit rejeté au milieu naturel par les ouvrages terminaux."""
    src = _source(systeme, periode_retour)
    sortie = Hydrogrammes(CLE_EXUTOIRE, EXUTOIRE, "Exutoire", src.periode_retour)
    courbes: List[Courbe] = []
    for d in durees:
        h = src.hauteur(d)
        apport = reseau.debit_a_l_exutoire_ls(systeme, h, d)
        courbes.append(Courbe(d, h, _paliers(apport)))
        sortie.volumes_m3[d] = apport.volume_m3
    _prolonger(courbes)
    sortie.courbes[DEBIT] = courbes
    return sortie


def calculer(systeme: reseau.Systeme, cle: str, durees: Sequence[float],
             periode_retour: Optional[int] = None) -> Hydrogrammes:
    genre = genre_de(cle)
    if genre == VERSANT:
        return versant(systeme, cle[len(PREFIXE_VERSANT):], durees, periode_retour)
    if genre == EXUTOIRE:
        return exutoire(systeme, durees, periode_retour)
    return ouvrage(systeme, cle, durees, periode_retour)


def libelle_duree(duree_min: float) -> str:
    """« 30 min », « 2 h », « 2 h 45 », « 1 j » : la durée comme on la dit."""
    m = int(round(duree_min))
    if m < 60:
        return f"{m} min"
    if m < 1440 or m % 1440:
        h, reste = divmod(m, 60)
        return f"{h} h" if reste == 0 else f"{h} h {reste:02d}"
    return f"{m // 1440} j"
