"""Grands bassins versants : inégale répartition de la pluie et temps de concentration.

La méthode rationnelle suppose que toute la surface d'un bassin versant
ruisselle d'un bloc, à l'intensité du centre de l'orage, dès la première
minute de pluie. Pour un bassin versant étendu, deux corrections s'imposent
(cours ISILL, « Le dimensionnement des collecteurs d'eaux pluviales », §5 et
§8) :

* **le coefficient d'inégale répartition spatiale k** : l'intensité d'une averse
  d'orage décroît quand on s'éloigne de son centre, d'autant plus que le bassin
  est grand. La formule de Gaudin, retenue par le Service Technique Provincial
  de Liège, donne ``k = S^-0,0625`` (S en hectares, k = 1 sous 1 ha). Elle ne
  vaut que pour les averses d'orage : au-delà d'une durée choisie par
  l'utilisateur (60 min par défaut), la pluie est réputée uniforme et k = 1 ;

* **le temps de concentration t_c** : l'eau tombée sur la partie la plus
  éloignée met un temps à rejoindre l'exutoire. Le débit à l'exutoire suit
  alors la surface qui y contribue, fraction ``a(τ)`` de la surface totale
  atteinte au temps τ depuis le début de la pluie. Pour une pluie de durée D
  et d'intensité constante i :

  .. code::

      Q(t) = k · i · S_active · [ a(t − r) − a(t − r − D) ]

  où ``r`` est un **décalage** pur (loi 1) — le trajet dans un tuyau qui relie
  l'aval du bassin versant au bassin d'orage, par exemple — et ``a`` l'une des
  lois de forme :

  ==========================  ====================  ==============================
  loi                         a(u), u = τ/t_c ≤ 1   forme du bassin versant
  ==========================  ====================  ==============================
  aucune (bloc)               1                     ramassé, ou t_c négligeable
  linéaire (loi 2)            u                     rectangulaire, uniforme
  parabolique (loi 3)         u²                    triangle s'élargissant vers
                                                    l'amont (pointe à l'exutoire)
  parabolique, rétrécissement 2u − u²               triangle se rétrécissant vers
                                                    l'amont (base à l'exutoire)
  trapèze                     2ρu + (1 − 2ρ)u²      largeurs b₀ à l'exutoire, b₁ à
                                                    l'amont, ρ = b₀ / (b₀ + b₁)
  ==========================  ====================  ==============================

  Toutes découlent de la méthode des isochrones (temps-surfaces) sous une même
  hypothèse : l'eau progresse à vitesse uniforme le long du bassin versant, de
  sorte que l'isochrone τ est la droite tracée en travers du bassin à la
  distance x = u · L de l'exutoire. La surface contributive est celle comprise
  entre l'exutoire et cette droite ; pour une largeur variant linéairement de
  b₀ à b₁, elle vaut ``b₀·x + (b₁ − b₀)·x² / (2L)``, soit, rapportée à la
  surface totale ``(b₀ + b₁)·L / 2``, la loi du trapèze ci-dessus. Le
  rectangle (ρ = ½) et les deux triangles (ρ = 0 et ρ = 1) en sont des cas
  particuliers ; les lois 2 et 3 du cours sont retrouvées exactement.

  La loi linéaire donne l'hydrogramme trapézoïdal du cours (base D + t_c) ; la
  loi parabolique celui d'un bassin en triangle, pointe à l'aval, dont la
  largeur croît avec la distance à l'exutoire. Le décalage se combine à
  n'importe laquelle.

Le volume ruisselé reste ``k · h · S_active`` : aucune loi ne crée ni ne perd
d'eau, elle ne fait que l'étaler dans le temps. L'hydrogramme est rendu en
paliers dont chacun porte le débit moyen **exact** de son intervalle — la
primitive de ``a`` est connue —, si bien que l'intégrateur du bassin, exact
sur des paliers, conserve les volumes au litre près.
"""

from __future__ import annotations

from functools import lru_cache
from typing import List, NamedTuple, Optional, Tuple

#: Lois de forme de la surface contributive.
LOI_AUCUNE = "aucune"
LOI_LINEAIRE = "lineaire"
LOI_PARABOLIQUE = "parabolique"
LOI_RETRECISSEMENT = "retrecissement"
LOI_TRAPEZE = "trapeze"
#: Lois qui étalent l'hydrogramme (toutes sauf « aucune »).
LOIS_DE_FORME = (LOI_LINEAIRE, LOI_PARABOLIQUE, LOI_RETRECISSEMENT, LOI_TRAPEZE)

LIBELLES_LOIS = {
    LOI_AUCUNE: "Aucune — tout le bassin versant contribue dès le début",
    LOI_LINEAIRE: "Linéaire — bassin rectangulaire uniforme",
    LOI_PARABOLIQUE: "Parabolique — bassin s'élargissant vers l'amont",
    LOI_RETRECISSEMENT: "Parabolique — bassin se rétrécissant vers l'amont",
    LOI_TRAPEZE: "Trapèze — largeurs à l'exutoire et à l'amont encodées",
}

#: Méthode des isochrones, vitesse d'écoulement uniforme le long du bassin : la
#: surface qui contribue au temps τ est celle située à moins de x = (τ/t_c)·L
#: de l'exutoire. Pour un trapèze de largeur b₀ à l'exutoire et b₁ à l'amont,
#: avec u = τ/t_c :
#:     a(u) = [2·b₀·u + (b₁ − b₀)·u²] / (b₀ + b₁) = 2ρ·u + (1 − 2ρ)·u²,
#: où ρ = b₀ / (b₀ + b₁). Rectangle (ρ = ½) : a = u ; triangle pointe à
#: l'exutoire (ρ = 0) : a = u² ; triangle base à l'exutoire (ρ = 1) : a = 2u − u².
RHO_LOIS = {LOI_LINEAIRE: 0.5, LOI_PARABOLIQUE: 0.0, LOI_RETRECISSEMENT: 1.0}


NOMS_COURTS_LOIS = {
    LOI_LINEAIRE: "linéaire",
    LOI_PARABOLIQUE: "parabolique (élargissement vers l'amont)",
    LOI_RETRECISSEMENT: "parabolique (rétrécissement vers l'amont)",
    LOI_TRAPEZE: "trapèze",
}


def expression_a(rho: float) -> str:
    """a(u) en clair, coefficients à la française."""
    from ..formats import nombre

    if abs(rho - 0.5) < 1e-9:
        return "a(u) = u"
    if abs(rho) < 1e-9:
        return "a(u) = u²"
    if abs(rho - 1.0) < 1e-9:
        return "a(u) = 2u − u²"
    c1, c2 = 2.0 * rho, 1.0 - 2.0 * rho
    signe = "+" if c2 >= 0 else "−"
    return f"a(u) = {nombre(c1, 3)}·u {signe} {nombre(abs(c2), 3)}·u²"


def rho_trapeze(largeur_exutoire_m: float, largeur_amont_m: float) -> float:
    """ρ = b₀ / (b₀ + b₁) ; un trapèze sans largeur redevient un rectangle."""
    b0, b1 = max(largeur_exutoire_m, 0.0), max(largeur_amont_m, 0.0)
    return b0 / (b0 + b1) if b0 + b1 > 0 else 0.5


def _a(u: float, rho: float) -> float:
    """a(u) pour 0 ≤ u ≤ 1, forme générale du trapèze."""
    return 2.0 * rho * u + (1.0 - 2.0 * rho) * u * u


#: Formules du coefficient d'inégale répartition (cours ISILL, p. 2.16).
K_GAUDIN = "gaudin"
#: Gaudin sur toute la surface drainée au point de rejet du bassin versant :
#: « K : coefficient d'inégale répartition spatiale de pluie correspondant à
#: l'ensemble du bassin » (cours ISILL, §8.6).
K_GAUDIN_RESEAU = "gaudin_reseau"
#: Frühling, que M. Nonclercq préconise avec 0,75 ≤ k ≤ 1.
K_FRUHLING = "fruhling"
K_MANUEL = "manuel"

LIBELLES_K = {
    K_GAUDIN: "Gaudin — ce bassin versant",
    K_GAUDIN_RESEAU: "Gaudin — tout le bassin drainé (ISILL §8.6)",
    K_FRUHLING: "Frühling — longueur L (Nonclercq)",
    K_MANUEL: "Valeur encodée",
}

#: Bornes de Frühling préconisées par M. Nonclercq (cours ISILL, p. 2.16).
K_FRUHLING_MIN = 0.75


def k_fruhling_detail(longueur_m: float, surface_m2: float) -> Tuple[float, float, bool, bool]:
    """Frühling (cours ISILL, p. 2.16) : (k retenu, k brut, allongé ?, borné ?).

    Bassin ramassé : ``k = 1 − 0,005·√L`` ; allongé, c'est-à-dire de largeur
    moyenne S/L au plus égale à L/2 : ``k = 1 − 0,006·√(L/2)`` ; L, longueur du
    bassin versant en m. Le tableau du cours en découle (L = √S pour un bassin
    carré, L = √(2S) pour une largeur L/2…). M. Nonclercq borne k entre 0,75
    et 1.
    """
    L = max(float(longueur_m), 0.0)
    if L <= 0 or surface_m2 <= 0:
        return 1.0, 1.0, False, False
    # Largeur L/2 : la colonne (2) du tableau du cours applique déjà la
    # formule du bassin allongé.
    allonge = surface_m2 / L <= L / 2.0 * (1.0 + 1e-9)
    brut = 1.0 - 0.006 * (L / 2.0) ** 0.5 if allonge else 1.0 - 0.005 * L ** 0.5
    k = min(max(brut, K_FRUHLING_MIN), 1.0)
    return k, brut, allonge, k != brut


def k_fruhling(longueur_m: float, surface_m2: float) -> float:
    return k_fruhling_detail(longueur_m, surface_m2)[0]

#: Durée de pluie au-delà de laquelle k ne s'applique plus, par défaut [min].
DUREE_K_DEFAUT_MIN = 60.0

#: Paliers par rampe de l'hydrogramme. Chacun porte le débit moyen exact de son
#: intervalle : le volume est conservé quel que soit ce nombre ; il ne règle que
#: la finesse avec laquelle la pointe du stockage est suivie.
PALIERS_PAR_RAMPE = 16


def k_gaudin(surface_totale_m2: float) -> float:
    """Coefficient d'inégale répartition de Gaudin, ``k = S^-0,0625`` (S en ha).

    La formule n'est établie que pour S ≥ 1 ha : en dessous, la pluie est
    réputée uniforme sur le bassin et k vaut 1. Contrôle sur le tableau du
    cours : 10 ha → 0,866 ; 50 ha → 0,783.
    """
    hectares = max(surface_totale_m2, 0.0) / 10000.0
    if hectares <= 1.0:
        return 1.0
    return hectares ** -0.0625


def fraction_contributive(loi: str, tau_min: float, tc_min: float,
                          rho: Optional[float] = None) -> float:
    """Part de la surface qui contribue au débit, τ minutes après le début de la pluie."""
    if tau_min <= 0:
        return 0.0
    if loi == LOI_AUCUNE or tc_min <= 0 or tau_min >= tc_min:
        return 1.0
    r = RHO_LOIS.get(loi, 0.5) if rho is None else rho
    return _a(tau_min / tc_min, r)


def _primitive(loi: str, tau_min: float, tc_min: float, rho: Optional[float] = None) -> float:
    """∫₀^τ a(s) ds [min] — c'est elle qui donne les débits moyens exacts.

    Pour u = τ/t_c ≤ 1 : t_c · [ρ·u² + (1 − 2ρ)·u³/3] ; au-delà, chaque minute
    ajoute 1 (toute la surface contribue).
    """
    if tau_min <= 0:
        return 0.0
    if loi == LOI_AUCUNE or tc_min <= 0:
        return tau_min
    r = RHO_LOIS.get(loi, 0.5) if rho is None else rho
    u = min(tau_min / tc_min, 1.0)
    base = tc_min * (r * u * u + (1.0 - 2.0 * r) * u ** 3 / 3.0)
    return base + max(tau_min - tc_min, 0.0)


class Ruissellement(NamedTuple):
    """Ce qu'il faut savoir d'un bassin versant pour tracer son hydrogramme.

    Figé et hachable : il sert de clé de cache, comme le nœud du réseau.
    """

    nom: str
    aire_ponderee_m2: float
    #: Coefficient d'inégale répartition (1 si l'option est désactivée).
    k: float = 1.0
    #: Durée de pluie au-delà de laquelle k ne s'applique plus [min].
    k_duree_max_min: float = DUREE_K_DEFAUT_MIN
    loi: str = LOI_AUCUNE
    tc_min: float = 0.0
    #: Décalage pur de l'arrivée de l'eau (loi 1) [min].
    retard_min: float = 0.0
    #: ρ = b₀/(b₀ + b₁) de la forme (voir :data:`RHO_LOIS`) ; ½ par défaut.
    rho: float = 0.5

    def k_pour(self, duree_pluie_min: float) -> float:
        """k ne vaut que pour les averses d'orage, jusqu'à la durée choisie."""
        return self.k if duree_pluie_min <= self.k_duree_max_min + 1e-9 else 1.0

    @property
    def etale(self) -> bool:
        """L'hydrogramme a-t-il des rampes (loi de forme et t_c non nul) ?"""
        return self.loi in LOIS_DE_FORME and self.tc_min > 0

    def debit_ls(self, hauteur_mm: float, duree_pluie_min: float, t_min: float) -> float:
        """Débit exact au temps t [l/s] : Q_max · [a((t − r)/t_c) − a((t − r − D)/t_c)]."""
        if duree_pluie_min <= 0 or hauteur_mm <= 0:
            return 0.0
        q_max = (self.k_pour(duree_pluie_min) * hauteur_mm * self.aire_ponderee_m2
                 / (duree_pluie_min * 60.0))
        tau = t_min - self.retard_min
        if not self.etale:
            return q_max if 0.0 <= tau < duree_pluie_min else 0.0
        return q_max * (fraction_contributive(self.loi, tau, self.tc_min, self.rho)
                        - fraction_contributive(self.loi, tau - duree_pluie_min,
                                                self.tc_min, self.rho))

    def courbe(self, hauteur_mm: float, duree_pluie_min: float,
               par_rampe: int = 48) -> List[Tuple[float, float]]:
        """Q(t) exact, prêt à tracer [(t min, Q l/s)] : sans paliers, charnières
        comprises — la pointe y figure donc exactement. Le bloc de pluie garde
        ses deux fronts verticaux."""
        d = float(duree_pluie_min)
        if d <= 0 or hauteur_mm <= 0 or self.aire_ponderee_m2 <= 0:
            return [(0.0, 0.0)]
        r = max(self.retard_min, 0.0)
        if not self.etale:
            q = self.debit_ls(hauteur_mm, d, r)
            debut = [(0.0, 0.0), (r, 0.0)] if r > 0 else [(0.0, 0.0)]
            return debut + [(r, q), (r + d, q), (r + d, 0.0)]
        points = [(t, self.debit_ls(hauteur_mm, d, t)) for t in self.instants(d, par_rampe)]
        return ([(0.0, 0.0)] if r > 0 else []) + points

    def instants(self, duree_pluie_min: float, par_rampe: int = 48) -> List[float]:
        """Instants où tracer la courbe : charnières, et pas fins sur les rampes."""
        r, d, tc = self.retard_min, duree_pluie_min, (self.tc_min if self.etale else 0.0)
        bornes = sorted({r, r + tc, r + d, r + d + tc})
        sortie: List[float] = [bornes[0]]
        for t0, t1 in zip(bornes, bornes[1:]):
            if t1 - t0 <= 1e-12:
                continue
            milieu = (t0 + t1) / 2.0
            rampe = tc > 0 and ((r < milieu < r + tc) or (r + d < milieu < r + d + tc))
            n = par_rampe if rampe else 1
            sortie += [t0 + (t1 - t0) * i / n for i in range(1, n + 1)]
        return sortie


#: Paliers d'un hydrogramme **affiché** : le débit de pointe lu à l'écran ou
#: dans un tableau doit être exact (écart ≤ 0,25 %), alors que 16 paliers le
#: sous-estimaient de 3 % quand la pluie dure t_c — sans effet sur les volumes.
PALIERS_AFFICHAGE = 200


def hydrogramme(spec: Ruissellement, hauteur_mm: float, duree_pluie_min: float,
                paliers: Optional[int] = None):
    """Hydrogramme d'un bassin versant à l'entrée du bassin d'orage."""
    return _hydrogramme(spec, float(hauteur_mm), float(duree_pluie_min),
                        int(paliers or PALIERS_PAR_RAMPE))


@lru_cache(maxsize=16384)
def _hydrogramme(spec: Ruissellement, hauteur_mm: float, duree_pluie_min: float,
                 paliers: int = PALIERS_PAR_RAMPE):
    from .simulation import Apport

    if duree_pluie_min <= 0 or hauteur_mm <= 0 or spec.aire_ponderee_m2 <= 0:
        return Apport()
    # Débit du bloc de pluie, comme la méthode rationnelle : volume puis débit.
    q0 = (spec.k_pour(duree_pluie_min) * hauteur_mm * spec.aire_ponderee_m2 / 1000.0
          * 1000.0 / (duree_pluie_min * 60.0))
    r = max(spec.retard_min, 0.0)
    if not spec.etale:
        return Apport([(r, r + duree_pluie_min, q0)])
    tc, d, loi = spec.tc_min, duree_pluie_min, spec.loi

    def cumul(t: float) -> float:
        # Débit cumulé depuis le début de la pluie, en l/s × min.
        return q0 * (_primitive(loi, t - r, tc, spec.rho)
                     - _primitive(loi, t - r - d, tc, spec.rho))

    bornes = sorted({r, r + tc, r + d, r + d + tc})
    instants: List[float] = [bornes[0]]
    for t0, t1 in zip(bornes, bornes[1:]):
        if t1 - t0 <= 1e-12:
            continue
        milieu = (t0 + t1) / 2.0
        rampe = (r < milieu < r + tc) or (r + d < milieu < r + d + tc)
        n = paliers if rampe else 1
        instants += [t0 + (t1 - t0) * i / n for i in range(1, n + 1)]
    segments: List[Tuple[float, float, float]] = []
    for t0, t1 in zip(instants, instants[1:]):
        if t1 - t0 <= 1e-12:
            continue
        q = (cumul(t1) - cumul(t0)) / (t1 - t0)
        if segments and abs(segments[-1][2] - q) <= 1e-12 * max(abs(q), 1.0):
            segments[-1] = (segments[-1][0], t1, q)
        else:
            segments.append((t0, t1, q))
    return Apport(segments)


def volume_m3(spec: Ruissellement, hauteur_mm: float, duree_pluie_min: float) -> float:
    """Volume ruisselé par ce bassin versant : ``k · h · S_active``."""
    return spec.k_pour(duree_pluie_min) * hauteur_mm * spec.aire_ponderee_m2 / 1000.0


def durees_charnieres(specs) -> List[float]:
    """Durées de pluie où le volume à stocker peut changer d'allure.

    k cesse de s'appliquer au-delà de sa durée limite : le volume requis fait
    un saut à cet endroit, et le balayage dégrossi des durées pourrait sauter
    un maximum qui s'y loge. Le temps de concentration marque aussi un
    changement d'allure. Ces durées sont donc toujours examinées au pas fin.
    """
    durees = set()
    for s in specs:
        if s.k < 1.0:
            durees.add(s.k_duree_max_min)
        if s.etale:
            durees.add(s.tc_min)
    return sorted(d for d in durees if d > 0)


#: Demi-largeur, en pas de la grille fine, de l'examen autour d'une durée charnière.
VOISINAGE_CHARNIERE = 3


def indices_a_examiner(durees, pas: int, meilleurs: List[int], charnieres) -> List[int]:
    """Indices de la grille fine à examiner.

    Autour du meilleur point de la grille dégrossie, comme avant ; autour du
    second s'il n'en est pas voisin ; et de part et d'autre de chaque durée
    charnière, où le volume fait un saut — le maximum s'y loge alors au bord
    même de la charnière.
    """
    from bisect import bisect_left

    indices = set()
    dernier = len(durees) - 1
    retenus: List[int] = []
    for i in meilleurs:
        if all(abs(i - j) > pas for j in retenus):
            retenus.append(i)
    for i in retenus:
        indices.update(range(max(0, i - pas), min(dernier, i + pas) + 1))
    for d in charnieres:
        j = bisect_left(durees, d)
        indices.update(range(max(0, j - VOISINAGE_CHARNIERE),
                             min(dernier, j + VOISINAGE_CHARNIERE) + 1))
    return sorted(indices)


def tc_calcule_min(t_ev_min: float, longueur_m: float, vitesse_ms: float) -> float:
    """Temps de concentration ``t_c = t_ev + L / V`` [min] (cours ISILL, §8.4)."""
    trajet = longueur_m / vitesse_ms / 60.0 if vitesse_ms > 0 and longueur_m > 0 else 0.0
    return max(t_ev_min, 0.0) + trajet


def retard_calcule_min(longueur_m: float, vitesse_ms: float) -> float:
    """Décalage dû au trajet dans une conduite : ``L / V`` [min]."""
    if vitesse_ms <= 0 or longueur_m <= 0:
        return 0.0
    return longueur_m / vitesse_ms / 60.0


def vitesse_versant_ms(coefficient: float, pente_pct: float, constante: float = 1.0) -> float:
    """Vitesse d'écoulement sur le versant ``V_ev = cste · C · √p`` [m/s] (cours, §8.4.2).

    La constante est comprise entre 1 et 1,5 ; p est la pente moyenne en %.
    """
    if coefficient <= 0 or pente_pct <= 0:
        return 0.0
    return constante * coefficient * pente_pct ** 0.5


def specification(versant) -> Optional[Ruissellement]:
    """Le bassin versant demande-t-il un hydrogramme propre ? Si oui, lequel.

    ``None`` quand aucune option n'est active : le bassin versant ruisselle
    alors comme avant, d'un bloc — et les calculs restent ceux des versions
    précédentes, au bit près.
    """
    k = versant.k_applique
    loi = versant.loi_concentration if versant.tc_effectif_min > 0 else LOI_AUCUNE
    retard = versant.retard_effectif_min
    if k >= 1.0 and loi == LOI_AUCUNE and retard <= 0:
        return None
    return Ruissellement(
        nom=versant.nom or versant.id,
        aire_ponderee_m2=versant.aire_ponderee_m2,
        k=k,
        k_duree_max_min=max(versant.k_duree_max_min, 0.0),
        loi=loi,
        tc_min=versant.tc_effectif_min if loi != LOI_AUCUNE else 0.0,
        retard_min=retard,
        rho=versant.rho_forme,
    )


def details(versant) -> List[str]:
    """Les options « grand bassin versant » d'un bassin versant, en clair.

    Une ligne par option active, avec la valeur retenue et son origine ; une
    liste vide quand le bassin versant ruisselle d'un bloc. Partagé par l'écran,
    les rapports et le classeur, pour qu'ils disent tous la même chose.
    """
    from ..formats import nombre

    lignes: List[str] = []
    if versant.k_actif:
        k = versant.k_applique
        if versant.k_mode == K_MANUEL:
            origine = "valeur encodée"
        elif versant.k_mode == K_FRUHLING:
            _, brut, allonge, borne = k_fruhling_detail(versant.longueur_bv_m,
                                                        versant.aire_totale_m2)
            largeur = (versant.aire_totale_m2 / versant.longueur_bv_m
                       if versant.longueur_bv_m > 0 else 0.0)
            origine = (f"Frühling, L = {nombre(versant.longueur_bv_m, 0)} m, largeur moyenne "
                       f"S/L = {nombre(largeur, 0)} m : bassin "
                       f"{'allongé' if allonge else 'ramassé'}"
                       + (f", {nombre(brut, 3)} ramené à la borne 0,75" if borne else ""))
        else:
            reseau_ = versant.k_mode == K_GAUDIN_RESEAU
            ha = (versant.surface_drainee_m2 if reseau_ else versant.aire_totale_m2) / 1e4
            quoi = "tout le bassin drainé" if reseau_ else "ce bassin versant"
            origine = (f"Gaudin, S = {nombre(ha, 2)} ha ({quoi})" if ha > 1.0
                       else f"Gaudin, S = {nombre(ha, 2)} ha ≤ 1 ha : aucune réduction")
        lignes.append(f"Inégale répartition : k = {nombre(k, 3)} ({origine}), appliqué aux "
                      f"pluies de {nombre(max(versant.k_duree_max_min, 0.0), 0)} min au plus")
    tc = versant.tc_effectif_min
    if tc > 0:
        loi = NOMS_COURTS_LOIS.get(versant.loi_concentration, "linéaire")
        if versant.loi_concentration == LOI_TRAPEZE:
            loi += (f" (b₀ = {nombre(versant.largeur_exutoire_m, 0)} m à l'exutoire, "
                    f"b₁ = {nombre(versant.largeur_amont_m, 0)} m à l'amont)")
        if versant.tc_calcule:
            v = versant.tc_vitesse_ms
            origine = (f"t_ev + L / V = {nombre(versant.tc_ev_min, 1)} + "
                       f"{nombre(versant.tc_longueur_m, 0)} / ({nombre(v, 2)} × 60)")
        else:
            origine = "valeur encodée"
        lignes.append(f"Concentration {loi} : t_c = {nombre(tc, 1)} min ({origine})")
    r = versant.retard_effectif_min
    if r > 0:
        if versant.retard_calcule:
            origine = (f"conduite, L / V = {nombre(versant.retard_longueur_m, 0)} / "
                       f"({nombre(versant.retard_vitesse_ms, 2)} × 60)")
        else:
            origine = "valeur encodée"
        lignes.append(f"Décalage : r = {nombre(r, 1)} min ({origine})")
    return lignes


#: Borne basse de k recommandée par le cours (Nonclercq : 0,75 ≤ k ≤ 1).
K_MINIMUM_RECOMMANDE = 0.75
#: Au-delà, la pluie n'est plus une averse d'orage (cours : 90 à 120 min).
DUREE_ORAGE_MAX_MIN = 120.0


def avertissements(versant) -> List[str]:
    """Réglages admis mais douteux : k (cours ISILL), domaine de la méthode
    (mémento ASTEE), forme du bassin versant."""
    return (avertissements_k(versant) + avertissements_domaine(versant)
            + avertissements_forme(versant))


#: Au-delà, la formule rationnelle sort de son domaine d'emploi habituel :
#: « quelques dizaines d'hectares » (mémento ASTEE 2017, §III.7.1.3.1).
SURFACE_RATIONNELLE_MAX_HA = 50.0


def avertissements_domaine(versant) -> List[str]:
    """Bassin versant au-delà du domaine d'emploi de la formule rationnelle."""
    from ..formats import nombre

    ha = versant.aire_totale_m2 / 1e4
    if ha <= SURFACE_RATIONNELLE_MAX_HA:
        return []
    nom = versant.nom or versant.id
    return [
        f"« {nom} » couvre {nombre(ha, 0)} ha. Le mémento ASTEE 2017 (§III.7.1.3.1) limite en "
        "général la formule rationnelle à quelques dizaines d'hectares : au-delà, elle "
        "surestime les débits. Les options « grand bassin versant » (k, t_c) en corrigent une "
        "partie. Le cours ISILL (§8.6) demande aussi, pour un bassin étendu, de vérifier une "
        "pluie de longue durée (plus de 90 à 120 min) avec les coefficients de ruissellement "
        "« sol gelé ou détrempé » (p. 2.23) et k = 1."]


def avertissements_k(versant) -> List[str]:
    """Réglages de k admis mais contraires aux recommandations du cours ISILL.

    « Deuxième partie — Dimensionnement des collecteurs EP », §5 : le
    coefficient d'inégale répartition ne vaut que pour les averses d'orage
    (durée ≤ 90 à 120 min), et ne doit pas descendre sous 0,75.
    """
    from ..formats import nombre

    nom = versant.nom or versant.id
    messages: List[str] = []
    if versant.k_actif and versant.k_mode == K_FRUHLING and versant.longueur_bv_m <= 0:
        messages.append(f"« {nom} » : la formule de Frühling demande la longueur du bassin "
                        "versant L ; sans elle, k vaut 1.")
    if versant.k_actif:
        k = versant.k_applique
        if k < K_MINIMUM_RECOMMANDE:
            messages.append(
                f"« {nom} » : k = {nombre(k, 3)} est inférieur à 0,75, borne basse recommandée "
                "par le cours ISILL (0,75 ≤ k ≤ 1) : la réduction de pluie est probablement "
                "excessive.")
        if versant.k_duree_max_min > DUREE_ORAGE_MAX_MIN:
            messages.append(
                f"« {nom} » : k est appliqué jusqu'à {nombre(versant.k_duree_max_min, 0)} min. Le "
                "cours ISILL le réserve aux averses d'orage (durée ≤ 90 à 120 min) : les pluies "
                "longues sont uniformes dans l'espace.")
    return messages


def avertissements_forme(versant) -> List[str]:
    """Trapèze sans largeurs, ou dont la surface contredit celle encodée."""
    from ..formats import nombre

    nom = versant.nom or versant.id
    messages: List[str] = []
    if versant.loi_concentration == LOI_TRAPEZE:
        b0, b1 = versant.largeur_exutoire_m, versant.largeur_amont_m
        if b0 + b1 <= 0:
            messages.append(
                f"« {nom} » : forme en trapèze sans largeurs encodées — la forme "
                "rectangulaire (a = u) est retenue tant que b₀ et b₁ ne sont pas donnés.")
        elif versant.longueur_bv_m > 0 and versant.aire_totale_m2 > 0:
            s = versant.surface_trapeze_m2
            ecart = s / versant.aire_totale_m2 - 1.0
            if abs(ecart) > ECART_TRAPEZE_MAX:
                messages.append(
                    f"« {nom} » : le trapèze encodé couvre (b₀ + b₁) / 2 · L = "
                    f"{nombre(s, 0)} m², soit un écart de {'+' if ecart > 0 else ''}"
                    f"{nombre(100 * ecart, 0)} % par rapport à la "
                    f"surface totale du bassin versant ({nombre(versant.aire_totale_m2, 0)} "
                    "m²) : vérifiez les largeurs et la longueur.")
    return messages


#: Écart admis entre la surface du trapèze (b₀ + b₁)/2 · L et la surface
#: encodée : au-delà, une largeur ou la longueur est probablement erronée.
ECART_TRAPEZE_MAX = 0.10


class Equations(NamedTuple):
    """Q(t) d'un bassin versant, écrit par morceaux avec ses propres valeurs.

    ``donnees`` : les grandeurs qui entrent dans les formules ; ``cas`` : pour
    chaque cas de durée de pluie, son titre et ses phases (intervalle de
    temps, nom de la phase, expression) ; ``notes`` : pointe et remarques.
    """

    donnees: List[str]
    cas: List[Tuple[str, List[Tuple[str, str, str]], List[str]]]
    notes: List[str]
    #: Ce que désigne chaque terme des formules : (symbole, signification).
    notations: List[Tuple[str, str]] = []


#: Forme de a(u) et ce qu'elle traduit, loi par loi.
_A_SELON_LA_FORME = {
    LOI_LINEAIRE: "Ici, a(u) = u : bassin rectangulaire, de largeur constante — la surface qui "
                  "contribue croît régulièrement.",
    LOI_PARABOLIQUE: "Ici, a(u) = u² : bassin qui s'élargit vers l'amont — peu de surface près "
                     "de la sortie, la montée est d'abord lente.",
    LOI_RETRECISSEMENT: "Ici, a(u) = 2u − u² : bassin qui se rétrécit vers l'amont — beaucoup de "
                        "surface près de la sortie, la montée est d'abord rapide.",
    LOI_TRAPEZE: "Ici, a(u) = 2ρ·u + (1 − 2ρ)·u² : bassin en trapèze, de largeur b₀ à la "
                 "sortie et b₁ à l'amont.",
}


def notations(versant=None) -> List[Tuple[str, str]]:
    """Ce que désigne chaque terme des équations de Q(t) : (symbole, signification).

    Sans bassin versant, la liste complète, pour les rapports et l'aide ; avec
    un bassin versant, celle de ses équations — sans décalage, pas de r ; sans
    loi de concentration, ni t_c, ni u, ni a — et la forme de a(u) qui est la
    sienne.
    """
    loi = LOI_TRAPEZE
    decalage = True
    if versant is not None:
        loi = versant.loi_concentration if versant.tc_effectif_min > 0 else LOI_AUCUNE
        decalage = versant.retard_effectif_min > 0
    termes = [
        ("t", "temps écoulé depuis le début de la pluie [min]."),
        ("D", "durée de la pluie de projet [min]."),
        ("h(D)", "hauteur de pluie tombée pendant D, selon les pluies du GTI de la commune et "
                 "de la période de retour [mm]."),
        ("i(D) = h(D) / D", "intensité moyenne de cette pluie, supposée constante du début à "
                            "la fin (pluie « en bloc »)."),
        ("S_active", "surface active du bassin versant : Σ C · S, chaque surface multipliée par "
                     "son coefficient de ruissellement [m²]."),
        ("k", "coefficient d'inégale répartition de la pluie (k ≤ 1) : sur un grand bassin "
              "versant, une averse d'orage n'arrose pas toute la surface avec la même intensité ; "
              "k réduit l'intensité moyenne (k = 1 : aucune réduction)."),
        ("Q₀ = k · i(D) · S_active", "débit maximal possible pour cette pluie : celui que le "
                                     "bassin versant envoie quand toute sa surface contribue en "
                                     "même temps [l/s]."),
        ("Q(t)", "débit envoyé par le bassin versant à son point de rejet (bassin d'orage ou "
                 "exutoire) à l'instant t [l/s]."),
    ]
    if decalage:
        termes.append(("r", "décalage : temps que met l'eau pour aller de la sortie du bassin "
                            "versant à son point de rejet (bassin éloigné, conduite d'amenée) ; "
                            "rien n'arrive avant t = r [min]."))
    if loi == LOI_AUCUNE:
        termes.append(("Sans temps de concentration", "toute la surface contribue dès que la "
                       "pluie commence : Q = Q₀ pendant toute la pluie"
                       + (", décalée de r." if decalage else ".")))
        return termes
    depuis = "t − r" if decalage else "t"
    termes += [
        ("t_c", "temps de concentration : temps que met l'eau tombée au point le plus éloigné "
                "du bassin versant pour atteindre sa sortie [min]."),
        (f"u = ({depuis}) / t_c" if decalage else "u = t / t_c",
         "temps écoulé depuis que l'eau commence d'arriver, rapporté au temps de concentration "
         "(sans unité). À l'instant u arrive l'eau de toute la partie du bassin versant située "
         "à moins de u · t_c de parcours de la sortie : u = 0, rien encore ; u = 0,5, la partie "
         "à moins de t_c / 2 ; u = 1, tout le bassin versant."),
        ("a(u)", "fraction de la surface active située à moins de u · t_c de parcours de la "
                 "sortie (de 0 à 1) — celle qui contribue au débit à l'instant u si la pluie dure "
                 "encore. L'eau s'écoulant à vitesse uniforme (méthode des isochrones), c'est la "
                 "part de la surface comprise entre la sortie et la distance u · L, L étant la "
                 "longueur du bassin versant ; elle dépend donc de sa forme. "
                 + (_A_SELON_LA_FORME.get(loi, "") if versant is not None else
                    "a = u pour un bassin rectangulaire, a = u² s'il s'élargit vers l'amont, "
                    "a = 2u − u² s'il se rétrécit vers l'amont.")),
    ]
    if loi == LOI_TRAPEZE:
        termes.append(("ρ = b₀ / (b₀ + b₁)", "part de la largeur à la sortie (b₀) dans la somme "
                       "des largeurs à la sortie et à l'amont (b₁) : ρ = ½ pour un rectangle, "
                       "ρ = 0 pour un bassin en pointe à la sortie (a = u²), ρ = 1 pour un "
                       "bassin en pointe à l'amont (a = 2u − u²)."))
    termes += [
        ("d = D / t_c", "durée de la pluie rapportée au temps de concentration (sans unité) : "
                        "si d ≥ 1, la pluie dure assez pour que tout le bassin versant contribue "
                        "à la fois (palier Q₀) ; si d < 1, jamais, et la pointe reste sous Q₀."),
        ("a(u) − a(u − d)", "part de la surface active dont l'eau arrive à l'instant t : il faut "
                            "qu'elle y soit tombée pendant la pluie, donc que son temps de "
                            f"parcours soit compris entre {depuis} − D et {depuis}. Tant que "
                            "u ≤ d, a(u − d) = 0 ; ensuite, on retire la surface dont l'eau est "
                            "déjà toute passée."),
        ("Phases", "montée : la surface qui contribue s'étend ; palier : tout le bassin versant "
                   "contribue, Q = Q₀ ; intermédiaire (pluie plus courte que t_c) : l'eau des "
                   "zones les plus proches a déjà fini d'arriver alors que celle des plus "
                   "éloignées n'arrive pas encore — seule une bande du bassin versant "
                   "contribue ; décrue : la pluie a cessé, la surface qui contribue se "
                   "réduit."),
    ]
    return termes


def equations(versant) -> Equations:
    """Les équations du débit envoyé par un bassin versant, phase par phase.

    Pour une pluie en bloc de durée D, d'intensité i = h/D :
    ``Q(t) = Q₀ · [a((t − r)/t_c) − a((t − r − D)/t_c)]``, ``Q₀ = k · i · S_active``,
    avec a nulle avant 0, égale à 1 après 1. On en tire, sans approximation :

    * D > t_c : montée Q₀·a((t − r)/t_c) de r à r + t_c, palier Q₀ jusqu'à r + D,
      décrue Q₀·[1 − a((t − r − D)/t_c)] jusqu'à r + D + t_c ;
    * D ≤ t_c : montée jusqu'à r + D, phase intermédiaire jusqu'à r + t_c, où
      ``Q = Q₀ · d · [2ρ + (1 − 2ρ)(2u − d)]`` (u = (t − r)/t_c, d = D/t_c) est
      affine en t — constante pour le rectangle —, puis décrue jusqu'à
      r + t_c + D. La pointe est à l'une des bornes de la phase intermédiaire :
      ``Q₀ · max(a(d), 1 − a(1 − d))``.
    """
    from ..formats import nombre

    def n(x: float) -> str:
        return nombre(x, 1)

    k = versant.k_applique
    r = versant.retard_effectif_min
    tc = versant.tc_effectif_min
    loi = versant.loi_concentration if tc > 0 else LOI_AUCUNE
    rho = versant.rho_forme

    donnees = ["Q₀ = k · i(D) · S_active = k · h(D) · S_active / (60 · D)   "
               "[l/s, avec h en mm, S en m², D en min]",
               f"S_active = {nombre(versant.aire_ponderee_m2, 1)} m²"]
    if versant.k_actif and k < 1.0:
        donnees.append(f"k = {nombre(k, 3)} si D ≤ {nombre(max(versant.k_duree_max_min, 0.0), 0)}"
                       " min, k = 1 au-delà")
    else:
        donnees.append("k = 1")
    donnees.append("i(D) = h(D) / D : pluie de projet du GTI (commune, période de retour et "
                   "source du projet), uniforme pendant toute la durée D")
    if r > 0:
        donnees.append(f"r = {n(r)} min (décalage)")

    def plus(base: str, x: float) -> str:
        # « r + D » écrit avec les valeurs : « 10,0 + D », « D » si r = 0.
        return f"{n(x)} + {base}" if x > 0 else base

    t_moins_r = f"(t − {n(r)})" if r > 0 else "t"
    notes: List[str] = []
    if loi == LOI_AUCUNE:
        cas = [("Pluie de durée D (pas de loi de concentration)", [
            (f"{n(r)} ≤ t < {plus('D', r)}", "bloc", "Q = Q₀"),
            ("ailleurs", "", "Q = 0"),
        ], ["Pointe : Q₀, pendant toute la pluie."])]
        notes.append("Volume : V = Q₀ · 60 · D / 1000 = k · h · S_active / 1000 [m³].")
        return Equations(donnees, cas, notes, notations(versant))

    donnees.append(f"t_c = {n(tc)} min ; u = {t_moins_r} / {n(tc)} ; d = D / {n(tc)}")
    donnees.append(f"{expression_a(rho)} pour 0 ≤ u ≤ 1 ; a(u) = 0 si u ≤ 0, a(u) = 1 si u ≥ 1"
                   f" — forme {NOMS_COURTS_LOIS.get(loi, 'linéaire')}"
                   + (f", ρ = {nombre(rho, 3)}" if loi == LOI_TRAPEZE else ""))
    a_t = f"a({t_moins_r} / {n(tc)})"
    a_t_d = (f"a((t − {n(r)} − D) / {n(tc)})" if r > 0 else f"a((t − D) / {n(tc)})")
    decrue = f"Q = Q₀ · [1 − {a_t_d}]"

    long_ = [
        (f"t ≤ {n(r)}", "avant", "Q = 0"),
        (f"{n(r)} ≤ t ≤ {n(r + tc)}", "montée", f"Q = Q₀ · {a_t}"),
        (f"{n(r + tc)} ≤ t ≤ {plus('D', r)}", "palier", "Q = Q₀"),
        (f"{plus('D', r)} ≤ t ≤ {plus('D', r + tc)}", "décrue", decrue),
        (f"t ≥ {plus('D', r + tc)}", "après", "Q = 0"),
    ]
    c2 = 1.0 - 2.0 * rho
    if abs(c2) < 1e-9:
        milieu = "Q = Q₀ · d = Q₀ · D / t_c (constant)"
        pointe = f"Pointe : Q₀ · D / {n(tc)}, constante de {plus('D', r)} à {n(r + tc)} min."
    else:
        signe = "croissant" if c2 > 0 else "décroissant"
        if abs(rho) < 1e-9:
            milieu = f"Q = Q₀ · d · (2u − d) ({signe})"
        elif abs(rho - 1.0) < 1e-9:
            milieu = f"Q = Q₀ · d · (2 − 2u + d) ({signe})"
        else:
            milieu = (f"Q = Q₀ · d · [{nombre(2 * rho, 3)} {'+' if c2 > 0 else '−'} "
                      f"{nombre(abs(c2), 3)} · (2u − d)] ({signe})")
        if c2 > 0:
            pointe = (f"Pointe : Q₀ · [1 − a(1 − d)] = Q₀ · [{expression_pointe(rho)}], "
                      f"atteinte à t = {n(r + tc)} min.")
        else:
            pointe = (f"Pointe : Q₀ · a(d) = Q₀ · [{expression_pointe(rho)}], "
                      f"atteinte à t = {plus('D', r)} min.")
    court = [
        (f"t ≤ {n(r)}", "avant", "Q = 0"),
        (f"{n(r)} ≤ t ≤ {plus('D', r)}", "montée", f"Q = Q₀ · {a_t}"),
        (f"{plus('D', r)} ≤ t ≤ {n(r + tc)}", "intermédiaire",
         f"Q = Q₀ · [{a_t} − {a_t_d}], soit {milieu}"),
        (f"{n(r + tc)} ≤ t ≤ {plus('D', r + tc)}", "décrue", decrue),
        (f"t ≥ {plus('D', r + tc)}", "après", "Q = 0"),
    ]
    cas = [
        (f"Pluie plus longue que t_c (D > {n(tc)} min)", long_,
         [f"Pointe : Q₀, de {n(r + tc)} à {plus('D', r)} min."]),
        (f"Pluie au plus égale à t_c (D ≤ {n(tc)} min)", court, [pointe]),
    ]
    notes.append("Volume : V = Q₀ · 60 · D / 1000 = k · h · S_active / 1000 [m³], quelle que "
                 "soit la forme.")
    notes.append("Le moteur intègre ces fonctions par paliers dont chacun porte le débit moyen "
                 "exact de son intervalle (primitive connue de a) : les volumes sont conservés.")
    return Equations(donnees, cas, notes, notations(versant))


def expression_pointe(rho: float) -> str:
    """Pointe d'une pluie courte (D ≤ t_c), en fraction de Q₀, avec d = D/t_c.

    max(a(d), 1 − a(1 − d)) = 2ρ·d + (1 − 2ρ)·(2d − d²) si ρ ≤ ½, a(d) sinon.
    """
    from ..formats import nombre

    if abs(rho - 0.5) < 1e-9:
        return "d"
    if abs(rho) < 1e-9 or abs(rho - 1.0) < 1e-9:
        return "2d − d²"
    c1, c2 = 2.0 * rho, 1.0 - 2.0 * rho
    if c2 > 0:
        # 2ρd + (1 − 2ρ)(2d − d²) = (2 − 2ρ)·d − (1 − 2ρ)·d²
        return f"{nombre(2 - c1, 3)}·d − {nombre(c2, 3)}·d²"
    return f"{nombre(c1, 3)}·d − {nombre(-c2, 3)}·d²"


def pointe_relative(rho: float, d: float) -> float:
    """Q_max / Q₀ pour une pluie courte (d = D/t_c ≤ 1) ; 1 si d ≥ 1."""
    if d >= 1.0:
        return 1.0
    if d <= 0.0:
        return 0.0
    return max(_a(d, rho), 1.0 - _a(1.0 - d, rho))
