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

Les courbes sont tracées sans paliers : Q(t) d'un bassin versant est évalué
exactement, charnières comprises (la pointe affichée est la pointe exacte) ;
celles d'un bassin d'orage passent par le milieu de pas de calcul fins, et
gardent verticaux les fronts réels (début et fin de la pluie).
"""

from __future__ import annotations

from dataclasses import dataclass, field
from bisect import bisect_left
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


Points = List[Tuple[float, float]]


def _lire(points: Points, t: float) -> Tuple[float, float]:
    """Valeurs à gauche et à droite de t d'une courbe tracée point par point.

    Deux points au même instant forment une marche verticale : la valeur à
    gauche est celle du premier, la valeur à droite celle du second. Entre deux
    points, la courbe est le segment qui les joint ; hors de la courbe, 0."""
    if not points or t < points[0][0] - 1e-9 or t > points[-1][0] + 1e-9:
        return 0.0, 0.0
    i = bisect_left(points, (t - 1e-9, float("-inf")))
    j = i
    while j < len(points) and points[j][0] <= t + 1e-9:
        j += 1
    if j > i:
        return points[i][1], points[j - 1][1]
    (t0, y0), (t1, y1) = points[i - 1], points[i]
    y = y0 + (y1 - y0) * (t - t0) / (t1 - t0) if t1 > t0 else y1
    return y, y


def _somme_exacte(courbes: Sequence[Points], marches: Sequence[simulation.Apport]) -> Points:
    """Somme exacte de courbes point par point et de débits en paliers.

    Chaque instant où l'une des composantes change d'allure est un sommet de
    la somme ; entre deux sommets, toutes sont affines ou constantes : la
    ligne brisée obtenue est donc la somme exacte, marches comprises."""
    instants = {0.0}
    for c in courbes:
        instants.update(t for t, _ in c)
    for a in marches:
        instants.update(a.bornes())
    sortie: Points = []
    for t in sorted(instants):
        if sortie and t - sortie[-1][0] <= 1e-9:
            continue
        gauche = droite = 0.0
        for c in courbes:
            g, d = _lire(c, t)
            gauche += g
            droite += d
        for a in marches:
            gauche += a.debit_ls(t - 1e-6) if t > 1e-6 else 0.0
            droite += a.debit_ls(t)
        if t == 0.0:
            gauche = 0.0
        sortie.append((t, gauche))
        if abs(droite - gauche) > 1e-9 * max(abs(gauche), abs(droite), 1.0):
            sortie.append((t, droite))
    return sortie


def _alleger(points: Points, tolerance_relative: float = 0.002) -> Points:
    """Retire les points superflus d'un tracé (Ramer-Douglas-Peucker, écart
    vertical), sans jamais toucher au maximum : la courbe reste à moins de
    0,2 % de sa pointe de la courbe complète, et bien plus légère à afficher."""
    if len(points) <= 3:
        return list(points)
    pointe = max(abs(y) for _, y in points)
    if pointe <= 0:
        return [points[0], points[-1]]
    tol = tolerance_relative * pointe
    garder = [False] * len(points)
    garder[0] = garder[-1] = True
    # Le maximum est un sommet imposé : la courbe est simplifiée de part et
    # d'autre, chaque moitié par rapport à des cordes qui y aboutissent.
    sommet = max(range(len(points)), key=lambda k: points[k][1])
    garder[sommet] = True
    # Les sauts verticaux aussi (deux points au même instant) : un ajutage qui
    # s'arrête, un fond qui cesse d'infiltrer. Leur ampleur peut être bien plus
    # petite que la tolérance — 1,6 l/s face à un débordement de 1 000 l/s — et
    # la vidange entière se tassait alors en une seule droite inclinée.
    for k in range(1, len(points)):
        if abs(points[k][0] - points[k - 1][0]) <= 1e-9:
            garder[k] = garder[k - 1] = True
    fixes = [k for k, g in enumerate(garder) if g]
    pile = list(zip(fixes, fixes[1:]))
    while pile:
        i, j = pile.pop()
        (t0, y0), (t1, y1) = points[i], points[j]
        pire, ecart = -1, tol
        for k in range(i + 1, j):
            t, y = points[k]
            ref = y0 + (y1 - y0) * (t - t0) / (t1 - t0) if t1 > t0 else y0
            e = abs(y - ref)
            if e > ecart:
                pire, ecart = k, e
        if pire >= 0:
            garder[pire] = True
            pile += [(i, pire), (pire, j)]
    return [p for p, g in zip(points, garder) if g]


def _milieux(pas: List[simulation.PasSimulation], valeur, fronts=(), bascule=None) -> Points:
    """Une grandeur moyenne sur chaque pas de calcul, tracée en ligne continue.

    La courbe passe par le milieu de chaque pas — les pas sont fins pendant
    l'arrivée de l'eau : elle est lisse — sauf aux ``fronts`` (début et fin de
    la pluie…), où la grandeur saute vraiment : elle y reste verticale. L'aire
    sous la courbe est alors celle des pas, à la largeur près des pas voisins
    de largeurs inégales.

    ``bascule(avant, apres)`` signale un pas au cours duquel l'ouvrage change
    de régime : l'eau atteint l'axe de l'ajutage (ou redescend sous lui), le
    trop-plein entre en service, le bassin se vide. Le saut est vrai, mais il
    tombe entre deux nœuds de calcul : tracé au milieu du pas, il devenait une
    pente de plusieurs minutes. On le place à l'instant où la moyenne du pas se
    partage exactement entre le régime d'avant et celui d'après —
    f·r₁ + (1 − f)·r₂ = moyenne —, ce qui conserve l'aire, donc le volume."""
    if len(pas) < 2:
        return [(0.0, 0.0)]

    def front(t: float) -> bool:
        return any(abs(t - f) <= 1e-9 for f in fronts)

    paires = [(a, b) for a, b in zip(pas, pas[1:]) if b.t_min > a.t_min]
    valeurs = [valeur(a, b) for a, b in paires]
    points: Points = [(pas[0].t_min, 0.0)]
    for i, (avant, apres) in enumerate(paires):
        v = valeurs[i]
        if front(avant.t_min):
            points.append((avant.t_min, v))
        saut = None
        # Chaque nœud porte la moyenne du pas qui s'y achève : le régime du pas
        # précédent se lit sur ``avant``, celui du pas suivant sur le nœud qui
        # le termine. Le pas mixte a une moyenne strictement entre les deux.
        if (bascule is not None and 0 < i < len(paires) - 1
                and bascule(avant, paires[i + 1][1])
                and not front(avant.t_min) and not front(apres.t_min)):
            r1, r2 = valeurs[i - 1], valeurs[i + 1]
            tol = 1e-6 * max(1.0, abs(r1), abs(r2))
            if abs(v - r1) > tol and abs(v - r2) > tol and (v - r1) * (v - r2) < 0:
                f = (v - r2) / (r1 - r2)
                saut = (avant.t_min + f * (apres.t_min - avant.t_min), r1, r2)
        if saut is not None:
            t, r1, r2 = saut
            points += [(t, r1), (t, r2)]
        else:
            points.append(((avant.t_min + apres.t_min) / 2.0, v))
        if front(apres.t_min):
            points.append((apres.t_min, v))
    points.append((pas[-1].t_min, 0.0))
    return _alleger(points)


def _drapeaux(r) -> Tuple[bool, bool, bool]:
    """Organes en service pendant un régime : ajutage, trop-plein, fond."""
    return r[4] > 1e-9, r[5] > 1e-9, r[3] > 1e-9


def courbe_par_regimes(regimes, valeur, fronts=()) -> Points:
    """Un débit tracé régime par régime, à partir du journal exact de la simulation.

    Chaque régime a un débit constant. Entre deux régimes, la courbe saute à la
    verticale quand un organe entre en service ou s'arrête (l'eau atteint l'axe
    de l'ajutage, le trop-plein déborde, le bassin se vide) ou à un front de
    l'entrée (début et fin de la pluie, marche de l'apport amont) : ces
    instants sont exacts, ils ne dépendent pas de la grille de calcul. Ailleurs
    — paliers d'un hydrogramme de bassin versant étendu — la courbe joint les
    milieux des paliers et reste lisse."""
    segments: List[List] = []
    for r in regimes:
        if r[1] - r[0] <= 1e-12:
            continue
        v, dr = valeur(r), _drapeaux(r)
        if segments and abs(segments[-1][2] - v) <= 1e-9 and segments[-1][3] == dr:
            segments[-1][1] = r[1]
            segments[-1][4] = r[2]
        else:
            segments.append([r[0], r[1], v, dr, r[2]])
    if not segments:
        return [(0.0, 0.0)]

    def front(t: float) -> bool:
        return any(abs(t - f) <= 1e-6 for f in fronts)

    def verticale(k: int) -> bool:
        """Saut entre le segment k et le suivant ?

        Un organe qui démarre ou s'arrête, un front de l'entrée — ou, à débit
        entrant inchangé, n'importe quel changement : il ne peut venir que d'un
        seuil (ajutage qui, le niveau redescendu à l'axe, ne laisse plus passer
        que l'excédent de l'apport, par exemple)."""
        g, d = segments[k], segments[k + 1]
        return g[3] != d[3] or front(g[1]) or abs(g[4] - d[4]) <= 1e-9

    n = len(segments)
    points: Points = [(segments[0][0], 0.0)]
    for k, (a, b, v, _dr, _qi) in enumerate(segments):
        gauche = k == 0 or verticale(k - 1)
        droite = k == n - 1 or verticale(k)
        if gauche:
            points.append((a, v))
        if not (gauche and droite):
            points.append(((a + b) / 2.0, v))
        if droite:
            points.append((b, v))
    points.append((segments[-1][1], 0.0))
    return _alleger(points)


def _valeur(points: Points, t: float, cote: str = "droite") -> float:
    """Valeur d'une polyligne en t ; à un saut vertical, celle d'avant
    (``gauche``) ou celle d'après (``droite``)."""
    if not points:
        return 0.0
    au_point = [y for x, y in points if abs(x - t) <= 1e-9]
    if au_point:
        return au_point[-1] if cote == "droite" else au_point[0]
    if t < points[0][0] or t > points[-1][0]:
        return 0.0
    for (t0, y0), (t1, y1) in zip(points, points[1:]):
        if t0 < t < t1:
            return y0 + (y1 - y0) * (t - t0) / (t1 - t0)
    return points[-1][1]


def _morceau(points: Points, a: float, b: float, decalage: float = 0.0) -> Points:
    """La polyligne entre a et b (sauts intérieurs compris), moins ``decalage``."""
    morceau = [(a, _valeur(points, a, "droite") - decalage)]
    morceau += [(t, y - decalage) for t, y in points if a + 1e-9 < t < b - 1e-9]
    morceau.append((b, _valeur(points, b, "gauche") - decalage))
    return morceau


def _croisement(points: Points, niveau: float, debut: float, fin: float,
                pres_de: float) -> Optional[float]:
    """Instant, entre ``debut`` et ``fin``, où la polyligne passe ``niveau`` —
    le plus proche de ``pres_de``."""
    instants = []
    for (t0, y0), (t1, y1) in zip(points, points[1:]):
        if t1 < debut - 1e-9 or t0 > fin + 1e-9:
            continue
        if (y0 - niveau) * (y1 - niveau) <= 0 and abs(y1 - y0) > 1e-12:
            t = t0 if abs(t1 - t0) <= 1e-12 else t0 + (niveau - y0) * (t1 - t0) / (y1 - y0)
            if debut - 1e-9 <= t <= fin + 1e-9:
                instants.append(t)
    return min(instants, key=lambda t: abs(t - pres_de)) if instants else None


#: Composantes du débit sortant d'un régime, dans l'ordre du journal.
INFILTRATION, AJUTAGE, TROP_PLEIN = 3, 4, 5


def courbe_exacte(regimes, entree: Points, composantes=(INFILTRATION, AJUTAGE, TROP_PLEIN),
                  remplissage: bool = False) -> Points:
    """Débit sortant (ou de remplissage) exact, appuyé sur l'entrée exacte.

    Deux sortes de régimes :

    * niveau **libre** (le bassin se remplit ou se vide) : chaque organe débite
      un débit constant, le remplissage vaut l'entrée exacte moins ce débit ;
    * niveau **calé** sur un seuil — bassin vide, niveau à l'axe de l'ajutage,
      bassin plein : l'organe du seuil (fond, ajutage, trop-plein) évacue tout
      ce qui arrive, la sortie suit l'entrée exacte et le remplissage est nul.

    Les instants où un niveau libre atteint un seuil viennent du journal de la
    simulation, exacts. Ceux où il s'en décolle dépendent de l'entrée : ils
    sont relus sur l'entrée exacte (le journal ne voit que les paliers d'un
    hydrogramme de bassin versant étendu, et arrondissait l'angle)."""
    segments = []
    for r in regimes:
        if r[1] - r[0] <= 1e-12:
            continue
        sortie = r[3] + r[4] + r[5]
        cale = abs(r[2] - sortie) <= 1e-6 * max(1.0, r[2])
        suit = (TROP_PLEIN if r[5] > 1e-9 else AJUTAGE if r[4] > 1e-9 else INFILTRATION
                ) if cale else None
        cle = (cale, suit, _drapeaux(r)) if cale else (False, round(sortie, 9), _drapeaux(r))
        constantes = {i: r[i] for i in (INFILTRATION, AJUTAGE, TROP_PLEIN)}
        if segments and segments[-1]["cle"] == cle and (
                cale or all(abs(segments[-1]["c"][i] - constantes[i]) <= 1e-9
                            for i in constantes)):
            segments[-1]["b"] = r[1]
        else:
            segments.append({"a": r[0], "b": r[1], "cle": cle, "cale": cale, "suit": suit,
                             "c": constantes})
    if not segments:
        return [(0.0, 0.0)]
    # Un niveau calé qui se décolle : à l'instant où l'entrée exacte franchit
    # le débit du régime libre qui suit.
    for k in range(len(segments) - 1):
        g, d = segments[k], segments[k + 1]
        if g["cale"] and not d["cale"]:
            niveau = sum(d["c"].values())
            t = _croisement(entree, niveau, g["a"], d["b"], g["b"])
            if t is not None and g["a"] < t < d["b"]:
                g["b"] = d["a"] = t
    points: Points = [(segments[0]["a"], 0.0)]
    for seg in segments:
        a, b = seg["a"], seg["b"]
        if b - a <= 1e-12:
            continue
        if remplissage:
            if seg["cale"]:
                points += [(a, 0.0), (b, 0.0)]
            else:
                points += _morceau(entree, a, b, sum(seg["c"].values()))
            continue
        fixe = sum(v for i, v in seg["c"].items() if i in composantes)
        if seg["cale"] and seg["suit"] in composantes:
            autres = sum(v for i, v in seg["c"].items() if i not in composantes)
            points += _morceau(entree, a, b, autres)
        else:
            points += [(a, fixe), (b, fixe)]
    points.append((segments[-1]["b"], 0.0))
    return _alleger(points)


def courbe_volume(res: simulation.ResultatSimulation) -> Points:
    """Volume stocké, exact à chaque changement de régime.

    Les nœuds de calcul seuls coupaient les angles : un bassin qui atteint son
    trop-plein entre deux nœuds était tracé en dessous de sa capacité."""
    if not res.regimes:
        return [(p.t_min, p.volume_m3) for p in res.pas]
    depart = res.pas[0].volume_m3 if res.pas else 0.0
    return [(res.regimes[0][0], depart)] + [(r[1], r[6]) for r in res.regimes]


def _changement_de_regime(a: simulation.PasSimulation, b: simulation.PasSimulation) -> bool:
    """L'ouvrage change-t-il de régime entre le pas qui s'achève en ``a`` et
    celui qui s'achève en ``b`` ?

    Ajutage qui entre en service ou s'arrête (niveau à l'axe), trop-plein qui
    déborde ou cesse, fond qui cesse d'infiltrer (bassin vide)."""
    return ((a.q_ajutage_ls > 1e-9) != (b.q_ajutage_ls > 1e-9)
            or (a.q_debordement_ls > 1e-9) != (b.q_debordement_ls > 1e-9)
            or (a.q_infiltration_ls > 1e-9) != (b.q_infiltration_ls > 1e-9))


#: Pas de calcul, au moins, pendant l'arrivée de l'eau dans un bassin d'orage
#: (pluie et apports différés) : de quoi tracer des courbes lisses.
PAS_ACTIFS = 150


def _prolonger(courbes: List[Courbe], valeur_finale: Optional[float] = 0.0,
               fin: Optional[float] = None) -> None:
    """Toutes les courbes d'un graphique s'étendent jusqu'au même instant
    (``fin``, ou la fin de la plus longue, majorée de 3 %)."""
    if fin is None:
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
    sortie = Hydrogrammes(cle_versant(identifiant), VERSANT, bv.nom, src.periode_retour)
    courbes: List[Courbe] = []
    for d in durees:
        h = src.hauteur(d)
        courbes.append(Courbe(d, h, reseau.courbe_versant(bv, h, d)))
        sortie.volumes_m3[d] = reseau.hydrogramme_versant(bv, h, d).volume_m3
    _prolonger(courbes)
    sortie.courbes[DEBIT] = courbes
    return sortie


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
    if o is None:
        sortie.courbes = par_grandeur
        return sortie
    noeud = systeme.noeuds()[o.id]
    for d in durees:
        # Deux simulations : celle du moteur, pour le volume — le même, au
        # dernier chiffre, qu'à l'écran « Bassin réel » —, et une plus fine
        # pour tracer des débits lisses (bassins versants étendus découpés en
        # 200 paliers par rampe, pas fins pendant l'arrivée de l'eau).
        sim = reseau.simuler(systeme, d, periode_retour, n_points=POINTS_SIMULATION)
        res = next((r for ouv, r in sim.resultats if ouv.id == identifiant), None)
        if res is None or not res.pas:
            continue
        h = sim.hauteur_mm
        fine = reseau.simuler(systeme, d, periode_retour, n_points=POINTS_SIMULATION,
                              pas_actifs=PAS_ACTIFS, paliers=concentration.PALIERS_AFFICHAGE)
        res_fin = next((r for ouv, r in fine.resultats if ouv.id == identifiant), res)
        pas = res_fin.pas
        # Entrée exacte, point par point : ruissellement en bloc, bassins
        # versants étendus (sans paliers) et restitution des ouvrages amont.
        bloc = ([(0.0, 0.0), (0.0, res.q_entrant_ls), (float(d), res.q_entrant_ls),
                 (float(d), 0.0)] if res.q_entrant_ls > 0 else [])
        lisses = [bloc] + [s.courbe(h, d) for s in o.etude.ruissellements_differes]
        amont = reseau.apport_amont(noeud, h, d)
        par_grandeur[ENTREE].append(Courbe(d, h, _somme_exacte(
            [c for c in lisses if c], [amont] if amont.segments else [])))
        # Fronts de l'entrée : début et fin de la pluie, marches de l'apport
        # amont. Ils restent verticaux ; ailleurs la courbe passe par le milieu
        # de chaque pas de calcul.
        fronts = {0.0, float(d)} | set(amont.bornes())
        entree = par_grandeur[ENTREE][-1].points
        par_grandeur[SORTIE].append(Courbe(d, h, courbe_exacte(res_fin.regimes, entree)))
        par_grandeur[REMPLISSAGE].append(Courbe(d, h, courbe_exacte(
            res_fin.regimes, entree, remplissage=True)))
        par_grandeur[VOLUME].append(Courbe(d, h, _alleger(courbe_volume(res))))
    _recadrer(par_grandeur)
    # Un même axe des temps pour l'entrée, la sortie, le remplissage et le
    # volume : passer d'un onglet à l'autre ne change pas d'échelle.
    fin = max((c.points[-1][0] for courbes in par_grandeur.values() for c in courbes
               if c.points), default=0.0)
    for cle, courbes in par_grandeur.items():
        _prolonger(courbes, None if cle == VOLUME else 0.0, fin)
    sortie.courbes = par_grandeur
    return sortie


def _recadrer(par_grandeur: Dict[str, List[Courbe]]) -> None:
    """Coupe la traîne où plus rien ne se passe dans l'ouvrage.

    La simulation court bien au-delà du retour à vide (marge de 25 %) : les
    graphiques s'étendaient jusqu'à 40 h pour un ouvrage vide après 20 h, et
    la partie utile s'en trouvait écrasée. Toutes les grandeurs de l'ouvrage
    sont coupées au même instant — la fin de la dernière activité, sur toutes
    les durées de pluie —, pour garder un même axe des temps d'un onglet à
    l'autre. Un ouvrage qui ne se vide jamais (plan d'eau permanent) garde
    toute sa simulation : son volume reste non nul jusqu'au bout."""
    fins: List[float] = []
    seuils: Dict[int, float] = {}
    for cle, courbes in par_grandeur.items():
        for c in courbes:
            pointe = max((abs(y) for _, y in c.points), default=0.0)
            # Le volume est allégé à 0,2 % de sa pointe près : en deçà, c'est
            # du vide.
            seuil = max(1e-9, 0.002 * pointe) if cle == VOLUME else 1e-9
            seuils[id(c)] = seuil
            # Fin d'activité lue sur les segments, pas sur les seuls points : un
            # volume qui décroît en ligne droite de 10 m³ à 0 n'a plus de point
            # actif après son début, et la vidange par le fond était coupée.
            for (t0, y0), (t1, y1) in zip(c.points, c.points[1:]):
                if abs(y1) > seuil:
                    fins.append(t1)
                elif abs(y0) > seuil and t1 > t0:
                    fins.append(t0 + (abs(y0) - seuil) / (abs(y0) - abs(y1)) * (t1 - t0))
            if c.points and abs(c.points[0][1]) > seuil:
                fins.append(c.points[0][0])
    if not fins:
        return
    fin = max(fins)
    for cle, courbes in par_grandeur.items():
        for c in courbes:
            if not c.points or c.points[-1][0] <= fin:
                continue
            gardes = [pt for pt in c.points if pt[0] <= fin]
            suivant = next(pt for pt in c.points if pt[0] > fin)
            if gardes and gardes[-1][0] < fin:
                (t0, y0), (t1, y1) = gardes[-1], suivant
                y = y0 + (y1 - y0) * (fin - t0) / (t1 - t0)
                gardes.append((fin, 0.0 if abs(y) <= seuils[id(c)] else y))
            c.points = gardes


def exutoire(systeme: reseau.Systeme, durees: Sequence[float],
             periode_retour: Optional[int] = None) -> Hydrogrammes:
    """Débit rejeté au milieu naturel par les ouvrages terminaux."""
    src = _source(systeme, periode_retour)
    sortie = Hydrogrammes(CLE_EXUTOIRE, EXUTOIRE, "Exutoire", src.periode_retour)
    courbes: List[Courbe] = []
    for d in durees:
        h = src.hauteur(d)
        # Ce que rejettent les ouvrages terminaux (en paliers, issus de leur
        # simulation, alimentée par des hydrogrammes fins : la montée suit l'apport
        # sans marches), plus les bassins versants raccordés directement (exacts).
        ouvrages = reseau.sorties_des_ouvrages_terminaux(systeme, h, d,
                                                         concentration.PALIERS_AFFICHAGE)
        directs = [reseau.courbe_versant(bv, h, d) for bv in systeme.versants_a_l_exutoire()]
        courbes.append(Courbe(d, h, _alleger(_somme_exacte(directs, ouvrages), 0.001)))
        sortie.volumes_m3[d] = reseau.debit_a_l_exutoire_ls(systeme, h, d).volume_m3
    _prolonger(courbes)
    sortie.courbes[DEBIT] = courbes
    return sortie


@dataclass
class PointeDeProjet:
    """Le plus fort débit qu'un grand bassin versant puisse envoyer, et la pluie
    qui le produit."""

    debit_ls: float
    duree_min: float
    hauteur_mm: float
    k: float
    tc_min: float
    #: Q_max / Q₀ pour cette pluie : 1 si D ≥ t_c, max(a(d), 1 − a(1 − d)) sinon.
    rapport: float
    #: La pluie retenue est la plus courte du GTI : t_c lui est inférieur.
    a_la_borne: bool = False
    #: La pluie retenue suit de peu la durée limite de k (k n'y vaut plus que 1).
    apres_limite_k: bool = False

    @property
    def intensite_mmh(self) -> float:
        return self.hauteur_mm / self.duree_min * 60.0 if self.duree_min > 0 else 0.0


#: Plus courte pluie examinée [min] : celle des tableaux du GTI.
DUREE_POINTE_MIN = 10.0
#: Résolution de la recherche de la pluie la plus défavorable [min].
PAS_POINTE_MIN = 0.1


def pointe_versant(systeme: reseau.Systeme, identifiant: str,
                   periode_retour: Optional[int] = None) -> Optional[PointeDeProjet]:
    """Débit de pointe maximal d'un bassin versant étendu, toutes pluies confondues.

    Pour une pluie en bloc de durée D, la pointe vaut exactement
    ``Q_max(D) = k(D) · h(D) · S_active / (60 · D) · P(D / t_c)``, avec P = 1 si
    D ≥ t_c et ``P = max(a(d), 1 − a(1 − d))`` sinon (voir
    :func:`concentration.pointe_relative`) ; le décalage ne change que l'instant.
    On cherche D au dixième de minute, de 10 min jusqu'au-delà de t_c et de la
    durée limite de k : au-delà, la pointe vaut k · i(D) · S_active et ne fait
    que décroître. Rectangle : D = t_c, la règle de la méthode rationnelle ;
    les autres formes culminent pour une pluie plus courte que t_c.

    ``None`` sans temps de concentration : le débit d'une pluie en bloc croît
    alors sans fin quand la durée diminue.
    """
    systeme.synchroniser()
    bv = next((b for b in systeme.bassins_versants if b.id == identifiant), None)
    if bv is None:
        return None
    spec = concentration.specification(bv)
    if spec is None or not spec.etale or spec.aire_ponderee_m2 <= 0:
        return None
    src = _source(systeme, periode_retour)
    tc = spec.tc_min

    def pointe(d: float) -> float:
        return (spec.k_pour(d) * src.hauteur(d) * spec.aire_ponderee_m2 / (60.0 * d)
                * concentration.pointe_relative(spec.rho, d / tc))

    fin = max(tc, spec.k_duree_max_min if spec.k < 1.0 else 0.0, DUREE_POINTE_MIN) + 30.0
    n = int(round((fin - DUREE_POINTE_MIN) / PAS_POINTE_MIN))
    meilleur_q, meilleur_d = -1.0, DUREE_POINTE_MIN
    for i in range(n + 1):
        d = round(DUREE_POINTE_MIN + i * PAS_POINTE_MIN, 1)
        q = pointe(d)
        if q > meilleur_q * (1.0 + 1e-12):
            meilleur_q, meilleur_d = q, d
    return PointeDeProjet(
        debit_ls=meilleur_q, duree_min=meilleur_d, hauteur_mm=src.hauteur(meilleur_d),
        k=spec.k_pour(meilleur_d), tc_min=tc,
        rapport=concentration.pointe_relative(spec.rho, meilleur_d / tc),
        a_la_borne=meilleur_d <= DUREE_POINTE_MIN + 1e-9,
        apres_limite_k=(spec.k < 1.0 and spec.k_duree_max_min < meilleur_d
                        <= spec.k_duree_max_min + 1.0))


def pointe_exutoire(systeme: reseau.Systeme,
                    periode_retour: Optional[int] = None) -> Tuple[float, float]:
    """Projet sans bassin d'orage : plus forte pointe à l'exutoire [l/s] et
    durée de pluie qui la produit [min].

    La pointe d'une durée est lue sur la somme des hydrogrammes exacts des
    bassins versants, charnières comprises (décalages compris : leurs pointes
    ne coïncident pas forcément). Au-delà de la plus longue durée « r + t_c » ou durée limite de
    k, tous les bassins versants envoient ensemble k · i · S_active, qui ne fait
    que décroître : la recherche s'arrête là. Pas de 0,5 min, puis 0,1 min
    autour du meilleur.
    """
    systeme.synchroniser()
    return pointe_des_versants(systeme, systeme.versants_a_l_exutoire(), periode_retour)


def pointe_des_versants(systeme: reseau.Systeme, versants: Sequence[reseau.BassinVersant],
                        periode_retour: Optional[int] = None) -> Tuple[float, float]:
    """Plus forte pointe de la somme des débits de ``versants`` [l/s] et durée
    de pluie qui la produit [min] — voir :func:`pointe_exutoire`, dont c'est le
    calcul. Pour un seul bassin versant sans temps de concentration, le débit
    croît quand la pluie raccourcit : la plus courte pluie du GTI l'emporte."""
    src = _source(systeme, periode_retour)
    if not versants:
        return 0.0, DUREE_POINTE_MIN
    fin = DUREE_POINTE_MIN
    for bv in versants:
        spec = concentration.specification(bv)
        if spec is not None:
            fin = max(fin, spec.retard_min + (spec.tc_min if spec.etale else 0.0),
                      spec.k_duree_max_min if spec.k < 1.0 else 0.0)
    fin += 30.0

    def pointe(d: float) -> float:
        h = src.hauteur(d)
        courbe = _somme_exacte([reseau.courbe_versant(bv, h, d, 24) for bv in versants], [])
        return max(y for _, y in courbe)

    def balayer(debut: float, arret: float, pas: float, meilleur):
        n = int(round((arret - debut) / pas))
        for i in range(n + 1):
            d = round(debut + i * pas, 1)
            if d < DUREE_POINTE_MIN:
                continue
            q = pointe(d)
            if q > meilleur[0] * (1.0 + 1e-12):
                meilleur = (q, d)
        return meilleur

    meilleur = balayer(DUREE_POINTE_MIN, fin, 0.5, (-1.0, DUREE_POINTE_MIN))
    meilleur = balayer(meilleur[1] - 0.5, meilleur[1] + 0.5, PAS_POINTE_MIN, meilleur)
    return meilleur


def libelle_duree_precise(duree_min: float) -> str:
    """Comme :func:`libelle_duree`, mais au dixième de minute : « 17,1 min »,
    « 1 h 15,3 ». Une durée entière s'écrit comme d'habitude."""
    m = round(float(duree_min), 1)
    if abs(m - round(m)) < 0.05:
        return libelle_duree(m)
    if m < 60:
        return f"{m:.1f} min".replace(".", ",")
    h, reste = divmod(m, 60.0)
    return f"{int(h)} h {reste:04.1f}".replace(".", ",")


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
