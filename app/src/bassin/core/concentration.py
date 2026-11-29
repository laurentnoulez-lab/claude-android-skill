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

  ========================  ===================  ===============================
  loi                       a(τ) pour τ ≤ t_c    forme du bassin versant
  ========================  ===================  ===============================
  aucune (bloc)             1                    ramassé, ou t_c négligeable
  linéaire (loi 2)          τ / t_c              rectangulaire, uniforme
  parabolique (loi 3)       (τ / t_c)²           s'élargissant vers l'amont
  ========================  ===================  ===============================

  La loi linéaire donne l'hydrogramme trapézoïdal du cours (base D + t_c) ; la
  loi parabolique celui d'un bassin en triangle, pointe à l'aval, dont la
  largeur croît avec la distance à l'exutoire. Le décalage se combine à l'une
  ou l'autre.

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

LIBELLES_LOIS = {
    LOI_AUCUNE: "Aucune — tout le bassin versant contribue dès le début",
    LOI_LINEAIRE: "Linéaire — bassin rectangulaire uniforme",
    LOI_PARABOLIQUE: "Parabolique — bassin s'élargissant vers l'amont",
}

#: Formules du coefficient d'inégale répartition.
K_GAUDIN = "gaudin"
K_MANUEL = "manuel"

LIBELLES_K = {
    K_GAUDIN: "Gaudin  k = S^-0,0625 (S en ha)",
    K_MANUEL: "Valeur encodée",
}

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


def fraction_contributive(loi: str, tau_min: float, tc_min: float) -> float:
    """Part de la surface qui contribue au débit, τ minutes après le début de la pluie."""
    if tau_min <= 0:
        return 0.0
    if loi == LOI_AUCUNE or tc_min <= 0 or tau_min >= tc_min:
        return 1.0
    x = tau_min / tc_min
    return x if loi == LOI_LINEAIRE else x * x


def _primitive(loi: str, tau_min: float, tc_min: float) -> float:
    """∫₀^τ a(s) ds [min] — c'est elle qui donne les débits moyens exacts."""
    if tau_min <= 0:
        return 0.0
    if loi == LOI_AUCUNE or tc_min <= 0:
        return tau_min
    if loi == LOI_LINEAIRE:
        if tau_min <= tc_min:
            return tau_min * tau_min / (2.0 * tc_min)
        return tau_min - tc_min / 2.0
    if tau_min <= tc_min:
        return tau_min ** 3 / (3.0 * tc_min * tc_min)
    return tau_min - 2.0 * tc_min / 3.0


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

    def k_pour(self, duree_pluie_min: float) -> float:
        """k ne vaut que pour les averses d'orage, jusqu'à la durée choisie."""
        return self.k if duree_pluie_min <= self.k_duree_max_min + 1e-9 else 1.0

    @property
    def etale(self) -> bool:
        """L'hydrogramme a-t-il des rampes (loi de forme et t_c non nul) ?"""
        return self.loi in (LOI_LINEAIRE, LOI_PARABOLIQUE) and self.tc_min > 0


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
        return q0 * (_primitive(loi, t - r, tc) - _primitive(loi, t - r - d, tc))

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
        else:
            ha = versant.aire_totale_m2 / 1e4
            origine = (f"Gaudin, S = {nombre(ha, 2)} ha" if ha > 1.0
                       else f"Gaudin, S = {nombre(ha, 2)} ha ≤ 1 ha : aucune réduction")
        lignes.append(f"Inégale répartition : k = {nombre(k, 3)} ({origine}), appliqué aux "
                      f"pluies de {nombre(max(versant.k_duree_max_min, 0.0), 0)} min au plus")
    tc = versant.tc_effectif_min
    if tc > 0:
        loi = "linéaire" if versant.loi_concentration == LOI_LINEAIRE else "parabolique"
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
    """Réglages admis mais contraires aux recommandations du cours ISILL.

    « Deuxième partie — Dimensionnement des collecteurs EP », §5 : le
    coefficient d'inégale répartition ne vaut que pour les averses d'orage
    (durée ≤ 90 à 120 min), et ne doit pas descendre sous 0,75.
    """
    from ..formats import nombre

    nom = versant.nom or versant.id
    messages: List[str] = []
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
