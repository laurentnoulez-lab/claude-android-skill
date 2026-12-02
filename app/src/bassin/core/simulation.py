"""Simulation du remplissage / vidange d'un bassin et table QDF d'acceptation."""

from __future__ import annotations

from bisect import bisect_right
from dataclasses import dataclass, field
from functools import lru_cache
from typing import Dict, List, Optional, Sequence, Tuple

from . import rainfall
from .model import Bassin, Projet, TEMPS_VIDANGE_LIMITE_H, debit_infiltration_ls
from .hydro import (debut_vidange_texte, formater_duree, libelle_vidange, precision_vidange,
                    temps_vidange_h, temps_vidange_ouvrage_h, volume_mort_permanent_m3)


@dataclass
class PasSimulation:
    t_min: float
    volume_m3: float
    q_entrant_ls: float
    q_infiltration_ls: float
    q_ajutage_ls: float
    q_debordement_ls: float
    #: Part de l'apport venant du bassin d'orage amont [l/s].
    q_amont_ls: float = 0.0
    #: Débit de chaque composante de :attr:`ResultatSimulation.composantes`
    #: [l/s] — renseigné seulement quand un bassin versant étendu y figure.
    q_composantes: Tuple[float, ...] = ()

    @property
    def q_sortant_ls(self) -> float:
        return self.q_infiltration_ls + self.q_ajutage_ls

    @property
    def q_direct_ls(self) -> float:
        """Ruissellement arrivant directement, sans transiter par le bassin amont."""
        return max(self.q_entrant_ls - self.q_amont_ls, 0.0)


#: Taux de remplissage au-delà duquel l'ouvrage est dit « limite ».
SEUIL_LIMITE = 0.95
#: Marge des volumes proposés par l'application (« Reprendre le
#: dimensionnement », dimensionnement en cascade). Elle doit laisser l'ouvrage
#: proposé sous le seuil « limite » : avec +5 %, il était rempli à 95,2 % et
#: l'application jugeait « limite » le volume qu'elle venait de proposer.
MARGE_PROPOSEE = 1.10


@dataclass
class ResultatSimulation:
    """Sortie d'une simulation d'événement pluvieux sur un bassin."""

    duree_pluie_min: float
    hauteur_pluie_mm: float
    periode_retour: int
    volume_ruissele_m3: float = 0.0
    volume_max_m3: float = 0.0
    volume_capacite_m3: float = 0.0
    volume_debordement_m3: float = 0.0
    t_volume_max_min: float = 0.0
    t_debordement_min: Optional[float] = None
    temps_vidange_h: float = 0.0
    #: Contrainte du projet, portée par le résultat : sans elle, le statut ne
    #: peut pas dire si la vidange est admissible, et seule la vue le savait.
    temps_vidange_max_h: float = TEMPS_VIDANGE_LIMITE_H
    temps_retour_a_vide_min: float = 0.0
    #: Instant d'où se compte la vidange [min] : la fin de la pluie, ou celle de
    #: l'arrivée du ruissellement des bassins versants étendus (D + max(r + t_c)).
    debut_vidange_min: float = 0.0
    #: Volume sous l'axe de l'ajutage qui reste en eau d'une pluie à l'autre
    #: (ouvrage étanche à ajutage surélevé) : la vidange s'arrête à l'axe.
    volume_mort_permanent_m3: float = 0.0
    q_entrant_ls: float = 0.0
    q_infiltration_ls: float = 0.0
    q_ajutage_ls: float = 0.0
    #: Apport du bassin d'orage amont, s'il y en a un.
    volume_amont_m3: float = 0.0
    q_amont_max_ls: float = 0.0
    pas: List[PasSimulation] = field(default_factory=list)
    #: Régimes exacts, découpés aux instants où l'ajutage démarre ou s'arrête,
    #: où l'ouvrage déborde ou se vide : (début, fin [min], débit entrant,
    #: infiltré, ajuté, débordé [l/s], volume en fin de régime [m³]). Les pas
    #: ne portent que des moyennes ; les tracés partent d'ici.
    regimes: List[Tuple[float, float, float, float, float, float, float]] = field(
        default_factory=list)
    #: Hydrogrammes entrants, composante par composante : ruissellement en
    #: bloc, chaque bassin versant étendu par son nom, ouvrages amont. Pour les
    #: graphiques : leur somme est le débit entrant des pas de calcul.
    composantes: List[Tuple[str, "Apport"]] = field(default_factory=list)
    #: Composante par composante, le même débit tracé sans paliers : bloc de
    #: pluie et hydrogrammes exacts des bassins versants étendus ; ``None``
    #: pour l'apport des ouvrages amont, qui reste en paliers.
    courbes_exactes: List[Optional[List[Tuple[float, float]]]] = field(default_factory=list)

    @property
    def volume_entrant_total_m3(self) -> float:
        """Ruissellement propre + restitution du bassin amont."""
        return self.volume_ruissele_m3 + self.volume_amont_m3

    @property
    def avec_grands_bassins(self) -> bool:
        """Vrai quand un bassin versant étendu (k, t_c, décalage) alimente l'ouvrage."""
        return bool(self.pas) and bool(self.pas[-1].q_composantes)

    @property
    def avec_amont(self) -> bool:
        """Vrai quand un bassin d'orage amont alimente cet ouvrage."""
        return self.volume_amont_m3 > 0

    @property
    def t_fin_apport_amont_min(self) -> float:
        """Instant où le bassin amont cesse de déverser [min]."""
        derniers = [p.t_min for p in self.pas if p.q_amont_ls > 1e-9]
        return derniers[-1] if derniers else 0.0

    @property
    def q_amont_apres_pluie_ls(self) -> float:
        """Débit encore restitué par l'amont juste après la fin de l'averse [l/s]."""
        for p in self.pas:
            if p.t_min > self.duree_pluie_min + 1e-9:
                return p.q_amont_ls
        return 0.0

    @property
    def duree_apport_amont_apres_pluie_min(self) -> float:
        """Durée pendant laquelle l'amont déverse encore après l'averse [min]."""
        return max(self.t_fin_apport_amont_min - self.duree_pluie_min, 0.0)

    @property
    def commentaire_amont(self) -> str:
        """Ce que l'apport amont a réellement fait, en une phrase.

        Un bassin amont ne se vide pas forcément après l'averse : si son ajutage
        évacue au fur et à mesure ce que son bassin versant lui apporte, il ne
        stocke rien et son déversement s'arrête avec la pluie. Annoncer
        l'inverse dans tous les cas induirait le lecteur en erreur.
        """
        if not self.avec_amont:
            return ""
        commun = ("Les courbes de débits distinguent le ruissellement direct de cet "
                  "apport.")
        reste = self.duree_apport_amont_apres_pluie_min
        if reste <= 1.0:
            return ("Le bassin amont cesse de déverser en même temps que l'averse : son "
                    "ajutage évacue au fur et à mesure ce que son bassin versant lui "
                    "apporte, il ne stocke donc rien à restituer ensuite. " + commun)
        return (f"Le bassin amont continue de se déverser {formater_duree(reste)} après la "
                f"fin de l'averse, à {self.q_amont_apres_pluie_ls:.3f} l/s : l'ouvrage aval "
                f"peut donc continuer à se remplir alors que la pluie est finie. " + commun)

    @property
    def debordement(self) -> bool:
        return self.volume_debordement_m3 > 1e-6

    @property
    def vidange_apres_ruissellement(self) -> bool:
        """La vidange se compte-t-elle après la fin du ruissellement, plus tard
        que la fin de la pluie ?"""
        return self.debut_vidange_min > self.duree_pluie_min + 1e-6

    @property
    def note_volume_mort(self) -> str:
        """Ce qu'il faut savoir d'un plan d'eau permanent sous l'ajutage."""
        if self.volume_mort_permanent_m3 <= 0:
            return ""
        from ..formats import nombre

        return (f"Ouvrage sans infiltration : les {nombre(self.volume_mort_permanent_m3, 1)} m³ "
                "situés sous l'axe de l'ajutage ne peuvent pas se vider et restent en eau en "
                "permanence. Chaque pluie les trouve pleins (l'ajutage débite dès que l'eau "
                "arrive) et la vidange se compte jusqu'au retour au niveau de l'axe.")

    @property
    def libelle_vidange(self) -> str:
        return libelle_vidange(self.vidange_apres_ruissellement)

    @property
    def precision_vidange(self) -> str:
        return precision_vidange(self.duree_pluie_min, self.debut_vidange_min)

    @property
    def debut_vidange_texte(self) -> str:
        return debut_vidange_texte(self.duree_pluie_min, self.debut_vidange_min)

    @property
    def temps_vidange_h_texte(self) -> str:
        """Temps de vidange après la pluie, en « h mm »."""
        if self.temps_vidange_h == float("inf"):
            return "infini"
        heures = int(self.temps_vidange_h)
        minutes = int(round((self.temps_vidange_h - heures) * 60))
        if minutes == 60:
            heures, minutes = heures + 1, 0
        return f"{heures} h {minutes:02d}"

    @property
    def taux_remplissage(self) -> float:
        """Part de la capacité occupée à la pointe.

        Sans capacité encodée il n'y a pas de taux : renvoyer 0 % laissait
        croire à un ouvrage vide et confortable là où il n'y a pas d'ouvrage.
        """
        if self.volume_capacite_m3 <= 0:
            return float("inf")
        return self.volume_max_m3 / self.volume_capacite_m3

    @property
    def taux_remplissage_texte(self) -> str:
        """Taux de remplissage tel qu'il s'affiche, en pourcent.

        Sans capacité encodée il n'y en a pas : « — », et non « 0 % » — qui
        rassurait à tort — ni « ∞ % », qui ne veut rien dire.
        """
        if self.volume_capacite_m3 <= 0:
            return "—"
        return f"{self.taux_remplissage * 100:.0f}"

    @property
    def vidange_admissible(self) -> bool:
        """L'ouvrage se vide-t-il dans le délai que le projet s'impose ?"""
        return self.temps_vidange_h <= self.temps_vidange_max_h

    @property
    def statut(self) -> str:
        """Ce que vaut l'ouvrage pour cette averse.

        Un ouvrage qui ne se vidange jamais n'est pas « OK » : il stockait
        2 470 m³ définitivement, sous une pastille verte, parce que seule la vue
        contrôlait le délai de vidange. Et un ouvrage sans volume encodé n'a pas
        de statut à donner : il n'existe pas encore.
        """
        if self.volume_capacite_m3 <= 0:
            return "NON ENCODE"
        if self.debordement:
            return "DEBORDEMENT"
        if not self.vidange_admissible:
            return "NON CONFORME"
        if self.taux_remplissage > SEUIL_LIMITE:
            return "LIMITE"
        return "OK"


def _debits(projet: Projet, bassin: Bassin) -> Tuple[float, float]:
    # Le bassin construit peut avoir sa propre vitesse d'infiltration : la
    # simulation, la table QDF et la synthèse portent sur l'ouvrage réel, pas
    # sur l'hypothèse de dimensionnement.
    k = bassin.k_infiltration_ms if bassin.k_propre else projet.k_infiltration_ms
    q_inf = debit_infiltration_ls(bassin.surface_dispersion_m2, k,
                                  projet.coef_securite_infiltration)
    return q_inf, bassin.debit_ajutage_ls


def volume_necessaire(projet: Projet, bassin: Bassin, hauteur_mm: float, duree_min: float) -> float:
    """Volume de stockage requis (sans limite de capacité) pour une pluie donnée.

    Prend en compte l'ajutage surélevée : sous le volume mort il n'y a que
    l'infiltration.
    """
    q_inf, q_aj = _debits(projet, bassin)
    v_in = hauteur_mm * projet.aire_ponderee_m2 / 1000.0
    if duree_min <= 0 or v_in <= 0:
        return 0.0
    v_sous = bassin.volume_sous_ajutage_m3
    fond = volume_mort_permanent_m3(q_inf, v_sous)
    if fond > 0:
        # Plan d'eau permanent : la pluie le trouve plein, l'ajutage débite d'emblée.
        return fond + max(v_in - q_aj * duree_min * 60.0 / 1000.0, 0.0)
    if v_sous > 0:
        from .hydro import volume_pointe_seuil

        return volume_pointe_seuil(v_in, duree_min, q_inf, q_aj, v_sous)
    v_out = (q_inf + q_aj) * duree_min * 60.0 / 1000.0
    return max(v_in - v_out, 0.0)


TOLERANCE_M3 = 1e-9


def _grille(duree_pluie_min: float, horizon_min: float, n_points: int) -> List[float]:
    """Instants d'échantillonnage, avec un nœud exactement à la fin de l'averse.

    Sans ce nœud, le dernier pas « humide » déverse de la pluie au-delà de
    l'averse : le bassin recevait plus que la pluie de projet et pouvait
    déborder alors que le dimensionnement le disait suffisant.
    """
    n_points = max(n_points, 40)
    fin_pluie = min(duree_pluie_min, horizon_min)
    part = fin_pluie / horizon_min if horizon_min > 0 else 1.0
    n_pluie = max(int(round(n_points * part)), 10)
    n_apres = max(n_points - n_pluie, 10)
    noeuds = [fin_pluie * i / n_pluie for i in range(n_pluie + 1)]
    if horizon_min > fin_pluie:
        reste = horizon_min - fin_pluie
        noeuds += [fin_pluie + reste * i / n_apres for i in range(1, n_apres + 1)]
    return noeuds


def _affiner(noeuds: List[float], fin_min: float, pas_min: float) -> List[float]:
    """Redécoupe en pas d'au plus ``pas_min`` les intervalles situés avant
    ``fin_min``, sans déplacer aucun nœud existant."""
    if pas_min <= 0 or not noeuds:
        return noeuds
    sortie = [noeuds[0]]
    for t0, t1 in zip(noeuds, noeuds[1:]):
        if t0 < fin_min - 1e-9 and t1 - t0 > pas_min * (1.0 + 1e-9):
            n = int(-(-(t1 - t0) // pas_min))
            sortie += [t0 + (t1 - t0) * i / n for i in range(1, n)]
        sortie.append(t1)
    return sortie


def _debits_sortants(v: float, q_in_ls: float, q_inf_ls: float, q_aj_ls: float,
                     v_sous: float) -> Tuple[float, float]:
    """Débits (infiltration, ajutage) [l/s] pour un volume stocké donné.

    Au ras d'un seuil, c'est l'eau qui arrive qui tranche : un bassin vide mais
    alimenté évacue déjà par le fond et par l'orifice de fond, et un niveau qui
    atteint l'axe de l'ajutage le met aussitôt en service. Sans cela, un bassin
    parti de zéro n'évacuait rien pendant tout le premier pas de calcul et la
    simulation débordait là où le dimensionnement annonçait la capacité juste.
    """
    if v <= TOLERANCE_M3:
        # Bassin vide : on n'évacue que ce qui arrive, sans jamais passer sous zéro.
        q_inf_eff = min(q_in_ls, q_inf_ls)
        reste = max(q_in_ls - q_inf_eff, 0.0)
        q_aj_eff = min(reste, q_aj_ls) if v_sous <= TOLERANCE_M3 else 0.0
        return q_inf_eff, q_aj_eff
    if v > v_sous + TOLERANCE_M3:
        return q_inf_ls, q_aj_ls
    if abs(v - v_sous) <= TOLERANCE_M3 and q_in_ls > q_inf_ls:
        # Le niveau est sur l'axe de l'orifice : l'ajutage se met en service, mais
        # il ne peut pas évacuer plus que l'apport — sinon le niveau y stagne.
        return q_inf_ls, min(q_aj_ls, q_in_ls - q_inf_ls)
    return q_inf_ls, 0.0


def _avancer(v: float, duree_min: float, q_in_ls: float, q_inf_ls: float, q_aj_ls: float,
             v_sous: float, v_cap: float,
             journal: Optional[List[Tuple[float, float, float, float]]] = None,
             capacite_illimitee: bool = False,
             ) -> Tuple[float, float, float, Optional[float]]:
    """Fait évoluer le volume pendant ``duree_min`` à débit entrant constant.

    Entre deux seuils les débits sont constants, donc le volume varie
    linéairement : l'intervalle est découpé aux instants exacts où l'ajutage
    démarre ou s'arrête, où le bassin se vide et où il atteint le trop-plein.
    Le résultat ne dépend donc pas de la finesse de l'échantillonnage.

    ``capacite_illimitee`` n'a qu'un usage : le **balayage de dimensionnement**,
    qui cherche le volume qu'il faudrait construire et laisse donc le niveau
    monter sans limite. Partout ailleurs la capacité encodée fait foi, et une
    capacité nulle veut dire ce qu'elle dit : **aucun stockage**, l'ouvrage
    n'est qu'un passage. Déduire « illimité » de ``v_cap <= 0`` donnait deux
    lectures contradictoires du même ouvrage — un bassin laissé à 0 m³ stockait
    306 m³ sans jamais déborder, et le restituait à 5 l/s là où le routage du
    réseau en transmettait 90.

    Renvoie (volume final, volume débordé, volume maximal, délai du premier
    débordement).
    """
    illimite = capacite_illimitee
    reste = duree_min
    debord = 0.0
    v_max = v
    t_debord: Optional[float] = None
    ecoule = 0.0
    garde = 0
    while reste > 1e-12 and garde < 64:
        garde += 1
        q_infiltre, q_ajute = _debits_sortants(v, q_in_ls, q_inf_ls, q_aj_ls, v_sous)
        pente = (q_in_ls - q_infiltre - q_ajute) * 60.0 / 1000.0   # m³ par minute
        plein = (not illimite) and v >= v_cap - TOLERANCE_M3
        if plein and pente > 0:
            # Bassin plein : tout l'excédent part au trop-plein.
            debord += pente * reste
            if t_debord is None:
                t_debord = ecoule
            v_max = max(v_max, v)
            if journal is not None:
                journal.append((reste, q_infiltre, q_ajute, pente * 1000.0 / 60.0))
            ecoule += reste
            reste = 0.0
            continue
        if abs(pente) < 1e-15:
            v_max = max(v_max, v)
            if journal is not None:
                journal.append((reste, q_infiltre, q_ajute, 0.0))
            ecoule += reste
            break
        # Prochain seuil franchi par le volume.
        cibles = []
        if pente > 0:
            if v < v_sous - TOLERANCE_M3:
                cibles.append(v_sous)
            if not illimite:
                cibles.append(v_cap)
        else:
            if v > v_sous + TOLERANCE_M3:
                cibles.append(v_sous)
            cibles.append(0.0)
        delais = [(c - v) / pente for c in cibles]
        delais = [d for d in delais if d > 1e-12]
        pas = min([reste] + delais)
        v = v + pente * pas
        if not illimite:
            v = min(v, v_cap)
        v = max(v, 0.0)
        v_max = max(v_max, v)
        if journal is not None:
            journal.append((pas, q_infiltre, q_ajute, 0.0))
        ecoule += pas
        reste -= pas
    return v, debord, v_max, t_debord


@dataclass
class Apport:
    """Hydrogramme entrant supplémentaire, en paliers ``(t_début, t_fin, débit l/s)``."""

    segments: List[Tuple[float, float, float]] = field(default_factory=list)

    def debit_ls(self, t_min: float) -> float:
        # Les paliers sont triés et disjoints : une dichotomie trouve le seul
        # candidat. Le parcours complet ne sert plus qu'en secours — il donnait
        # un coût quadratique aux hydrogrammes à nombreux paliers des bassins
        # versants étendus. La réponse est la même que celle du parcours.
        segments = self.segments
        index = self.__dict__.get("_debuts")
        if index is None or index[0] != len(segments):
            index = (len(segments), [t0 - 1e-9 for t0, _, _ in segments])
            self.__dict__["_debuts"] = index
        i = bisect_right(index[1], t_min) - 1
        if 0 <= i < len(segments):
            t0, t1, q = segments[i]
            if t0 - 1e-9 <= t_min < t1 - 1e-9:
                return q
        for t0, t1, q in segments:
            if t0 - 1e-9 <= t_min < t1 - 1e-9:
                return q
        return 0.0

    @property
    def fin_min(self) -> float:
        return self.segments[-1][1] if self.segments else 0.0

    def bornes(self) -> List[float]:
        return [t0 for t0, _, _ in self.segments] + ([self.fin_min] if self.segments else [])

    @property
    def volume_m3(self) -> float:
        return sum(q * (t1 - t0) * 60.0 / 1000.0 for t0, t1, q in self.segments)


def somme_apports(apports: Sequence[Apport]) -> Apport:
    """Hydrogramme résultant de plusieurs apports simultanés.

    Les réseaux d'amenée sont supposés capables de tout véhiculer et les temps de
    parcours négligés : deux ouvrages amont qui se déversent dans le même bassin
    y arrivent au même instant, et leurs débits s'additionnent palier par palier.
    """
    utiles = [a for a in apports if a.segments]
    if not utiles:
        return Apport()
    if len(utiles) == 1:
        return utiles[0]
    bornes = sorted({b for a in utiles for b in a.bornes()})
    segments: List[Tuple[float, float, float]] = []
    # Un curseur par apport, qui avance avec le temps : la lecture du débit de
    # chaque apport à chaque borne devient linéaire au lieu d'être quadratique.
    # Même règle que :meth:`Apport.debit_ls`, et même ordre de sommation : le
    # résultat est identique au bit près.
    curseurs = [0] * len(utiles)

    def debit(n: int, t: float) -> float:
        paliers = utiles[n].segments
        j = curseurs[n]
        while j < len(paliers) and t >= paliers[j][1] - 1e-9:
            j += 1
        curseurs[n] = j
        if j < len(paliers) and paliers[j][0] - 1e-9 <= t:
            return paliers[j][2]
        return 0.0

    for t0, t1 in zip(bornes, bornes[1:]):
        if t1 - t0 <= 1e-12:
            continue
        q = sum(debit(n, t0) for n in range(len(utiles)))
        if segments and abs(segments[-1][2] - q) < 1e-12 and abs(segments[-1][1] - t0) < 1e-12:
            segments[-1] = (segments[-1][0], t1, q)
        else:
            segments.append((t0, t1, q))
    return Apport(segments)


def _fusionner(segments: List[Tuple[float, float, float]]) -> List[Tuple[float, float, float]]:
    """Paliers consécutifs de même débit fusionnés : moins de nœuds à intégrer."""
    fusionnes: List[Tuple[float, float, float]] = []
    for t0, t1, q in segments:
        if t1 - t0 <= 1e-12:
            continue
        if fusionnes and abs(fusionnes[-1][2] - q) < 1e-12:
            fusionnes[-1] = (fusionnes[-1][0], t1, q)
        else:
            fusionnes.append((t0, t1, q))
    return fusionnes


#: Au-delà, un ouvrage est réputé ne plus rien restituer : sans cette borne, un
#: bassin sans exutoire allongerait l'horizon à l'infini.
HORIZON_MAX_MIN = 30 * 1440.0


def hydrogramme_sortant(q_direct_ls: float, duree_pluie_min: float, apport: Apport,
                        q_inf_ls: float, q_aj_ls: float, v_sous_m3: float, v_cap_m3: float,
                        surverse_vers_aval: bool = True, plan_d_eau: bool = False,
                        surverse_seule: bool = False) -> Apport:
    """Débit restitué vers l'aval par un ouvrage, pendant et après l'averse.

    ``surverse_seule`` ne rend que le trop-plein : c'est ce qu'un ouvrage dont
    la surverse rejoint le milieu naturel y rejette directement.

    L'ouvrage reçoit son ruissellement direct pendant l'averse et, le cas
    échéant, l'apport des ouvrages situés plus haut dans le réseau. Il le
    tamponne, puis restitue :

    * son **débit d'ajutage**, qui part vers l'aval ;
    * son **trop-plein**, s'il est sous-dimensionné — sauf si l'utilisateur a
      déclaré que la surverse rejoint le milieu naturel, auquel cas elle quitte
      le réseau et n'aggrave plus rien en aval ;

    ce qu'il infiltre est perdu pour l'aval dans tous les cas.

    Une capacité nulle ne veut pas dire « illimitée » : sans volume de
    temporisation, l'ouvrage est un simple passage — ce qui arrive repart
    aussitôt, moins ce que son fond infiltre. C'est la convention de
    :func:`_avancer`, qui traite ce cas comme n'importe quel autre ; seul le
    balayage de dimensionnement laisse le niveau monter sans limite, et il le
    demande explicitement.
    """
    bornes = {0.0, max(duree_pluie_min, 0.0)}
    bornes.update(b for b in apport.bornes() if b >= 0.0)
    instants = sorted(bornes)

    def _entrant(t0: float) -> float:
        q = apport.debit_ls(t0)
        if t0 < duree_pluie_min - 1e-9:
            q += q_direct_ls
        return q

    segments: List[Tuple[float, float, float]] = []
    # Sans volume, il n'y a pas de « sous l'axe de l'ajutage » : un volume mort
    # dans un bassin de capacité nulle ne décrit rien.
    if v_cap_m3 <= 0:
        v_sous_m3 = 0.0
    fond = volume_mort_permanent_m3(q_inf_ls, v_sous_m3) if plan_d_eau else 0.0
    if fond > 0:
        # Plan d'eau permanent, déjà plein : l'ajutage débite dès que l'eau arrive.
        return hydrogramme_sortant(q_direct_ls, duree_pluie_min, apport, q_inf_ls, q_aj_ls,
                                   0.0, max(v_cap_m3 - fond, 1e-9), surverse_vers_aval,
                                   surverse_seule=surverse_seule)

    def _rejet(q_aj_eff: float, q_deb: float) -> float:
        if surverse_seule:
            return q_deb
        return q_aj_eff + (q_deb if surverse_vers_aval else 0.0)

    v = 0.0
    t = instants[0] if instants else 0.0
    for t0, t1 in zip(instants, instants[1:]):
        if t1 - t0 <= 1e-12:
            continue
        journal: List[Tuple[float, float, float, float]] = []
        v, _, _, _ = _avancer(v, t1 - t0, _entrant(t0), q_inf_ls, q_aj_ls, v_sous_m3,
                              v_cap_m3, journal)
        for duree, _q_inf_eff, q_aj_eff, q_deb in journal:
            if duree <= 1e-12:
                continue
            segments.append((t, t + duree, _rejet(q_aj_eff, q_deb)))
            t += duree
    # Plus rien n'arrive : l'ouvrage finit de se vider, et continue donc de
    # déverser vers l'aval bien après la pluie. Le temps restant est exact (les
    # débits sont constants d'un seuil à l'autre), il n'y a pas d'horizon à
    # deviner.
    reste = min(temps_vidange_h(v, q_inf_ls, q_aj_ls, v_sous_m3) * 60.0, HORIZON_MAX_MIN)
    if reste > 1e-9:
        journal = []
        _avancer(v, reste, 0.0, q_inf_ls, q_aj_ls, v_sous_m3, v_cap_m3, journal)
        for duree, _q_inf_eff, q_aj_eff, q_deb in journal:
            if duree <= 1e-12:
                continue
            segments.append((t, t + duree, _rejet(q_aj_eff, q_deb)))
            t += duree
    return Apport(_fusionner(segments))


def hydrogramme_amont(projet: Projet, hauteur_mm: float, duree_pluie_min: float) -> Apport:
    """Débit restitué par le bassin d'orage amont pendant et après l'averse.

    Le bassin amont reçoit la même pluie sur son propre bassin versant, la
    tamponne, puis la restitue par son ajutage ; ce qu'il infiltre est perdu
    pour l'aval, ce qu'il déverse au trop-plein s'y ajoute.
    """
    if duree_pluie_min <= 0:
        return Apport()
    fournisseur = projet._fournisseur_apport
    if fournisseur is not None:
        # Réseau de bassins : l'hydrogramme arrive déjà intégré depuis l'amont,
        # sur le même modèle que le bassin amont unique ci-dessous.
        return fournisseur(hauteur_mm, duree_pluie_min)
    amont = projet.amont
    if not amont.actif:
        return Apport()
    return _hydrogramme_amont(
        hauteur_mm, duree_pluie_min, amont.aire_ponderee_m2,
        amont.debit_infiltration_ls(projet.coef_securite_infiltration),
        amont.debit_ajutage_ls, max(amont.volume_temporisation_m3, 0.0))


def ruissellement_differe(projet: Projet, hauteur_mm: float, duree_pluie_min: float) -> Apport:
    """Hydrogrammes des bassins versants étendus de cet ouvrage, additionnés."""
    from . import concentration

    specs = projet.ruissellements_differes
    if not specs or duree_pluie_min <= 0:
        return Apport()
    return _ruissellement_differe(tuple(specs), float(hauteur_mm), float(duree_pluie_min))


@lru_cache(maxsize=8192)
def _ruissellement_differe(specs, hauteur_mm: float, duree_pluie_min: float) -> Apport:
    """Somme mise en cache : le balayage des durées la redemande sans cesse.

    L'``Apport`` renvoyé est partagé entre appelants : il se lit, il ne se
    modifie pas.
    """
    from . import concentration

    return somme_apports([concentration.hydrogramme(s, hauteur_mm, duree_pluie_min)
                          for s in specs])


def hydrogramme_entrant(projet: Projet, hauteur_mm: float, duree_pluie_min: float) -> Apport:
    """Tout ce qui arrive à l'ouvrage hors ruissellement en bloc.

    Apport des ouvrages amont et hydrogrammes des bassins versants étendus.
    Sans bassin versant étendu, c'est exactement :func:`hydrogramme_amont`.
    """
    amont = hydrogramme_amont(projet, hauteur_mm, duree_pluie_min)
    if not projet.ruissellements_differes:
        return amont
    differe = ruissellement_differe(projet, hauteur_mm, duree_pluie_min)
    if not amont.segments:
        return differe
    # Les deux termes sortent de caches : à mêmes objets, même somme. La clé
    # garde une référence aux objets eux-mêmes, si bien qu'un identifiant ne
    # peut pas être réattribué tant que l'entrée existe.
    cle = (id(amont), id(differe))
    trouve = _SOMMES.get(cle)
    if trouve is not None and trouve[0] is amont and trouve[1] is differe:
        return trouve[2]
    if len(_SOMMES) > 8192:
        _SOMMES.clear()
    somme = somme_apports([amont, differe])
    _SOMMES[cle] = (amont, differe, somme)
    return somme


#: Sommes « apport amont + bassins versants étendus » déjà calculées.
_SOMMES: Dict[Tuple[int, int], Tuple["Apport", "Apport", "Apport"]] = {}


def q_direct_ls(projet: Projet, hauteur_mm: float, duree_pluie_min: float) -> float:
    """Débit du ruissellement en bloc pendant l'averse [l/s]."""
    if duree_pluie_min <= 0:
        return 0.0
    return hauteur_mm * projet.aire_ponderee_immediate_m2 / (duree_pluie_min * 60.0)


@lru_cache(maxsize=4096)
def _hydrogramme_amont(hauteur_mm: float, duree_pluie_min: float, s_pond: float,
                       q_inf: float, q_aj: float, v_cap: float) -> Apport:
    """Cœur de calcul, mis en cache : le balayage des durées le redemande souvent
    avec les mêmes paramètres, pour chacun des quatre scénarios.

    L'``Apport`` renvoyé est partagé entre appelants : il se lit, il ne se
    modifie pas.
    """
    v_in = hauteur_mm * s_pond / 1000.0
    if v_in <= 0:
        return Apport()
    q_in = v_in * 1000.0 / (duree_pluie_min * 60.0)
    # Un bassin amont n'est qu'un ouvrage de plus : il se route comme les autres.
    # Sa surverse rejoint toujours l'ouvrage aval — c'est la définition même de
    # ce panneau, antérieur au réseau et à son choix d'exutoire de surverse.
    return hydrogramme_sortant(q_in, duree_pluie_min, Apport(), q_inf, q_aj, 0.0, v_cap,
                               surverse_vers_aval=True)


def _lecteur(apport: Apport):
    """Lecture du débit d'un apport à des instants croissants, par curseur.

    Même règle que :meth:`Apport.debit_ls`, sans recherche : les intégrateurs
    parcourent le temps dans l'ordre.
    """
    paliers = apport.segments
    etat = [0]

    def lire(t: float) -> float:
        j = etat[0]
        while j < len(paliers) and t >= paliers[j][1] - 1e-9:
            j += 1
        etat[0] = j
        if j < len(paliers) and paliers[j][0] - 1e-9 <= t:
            return paliers[j][2]
        return 0.0

    return lire


def pic_volume_debit_constant_m3(q_direct_ls: float, duree_pluie_min: float, apport: Apport,
                                 q_sortie_ls: float) -> float:
    """Volume stocké maximal sous un débit de fuite constant, capacité illimitée.

    Sans ajutage surélevé, le bassin évacue ``q_sortie`` dès qu'il contient de
    l'eau, et au plus ce qui arrive quand il est vide : entre deux paliers
    d'apport, le volume varie linéairement et ne fait que monter ou descendre
    jusqu'à zéro. Le maximum se lit donc aux bornes des paliers — la même
    intégration exacte que :func:`_avancer`, réduite à ce cas, et bien plus
    rapide. Elle sert au balayage des bassins versants étendus, dont les
    hydrogrammes comptent des dizaines de paliers.
    """
    bornes = {0.0, max(duree_pluie_min, 0.0)}
    bornes.update(b for b in apport.bornes() if b >= 0.0)
    instants = sorted(bornes)
    lire = _lecteur(apport)
    sortie = q_sortie_ls * 60.0 / 1000.0          # m³/min
    v = 0.0
    v_max = 0.0
    for t0, t1 in zip(instants, instants[1:]):
        if t1 - t0 <= 1e-12:
            continue
        q_in = lire(t0)
        if t0 < duree_pluie_min - 1e-9:
            q_in += q_direct_ls
        v = v + (q_in * 60.0 / 1000.0 - sortie) * (t1 - t0)
        if v < 0.0:
            v = 0.0
        elif v > v_max:
            v_max = v
    return v_max


def pic_volume_m3(q_direct_ls: float, duree_pluie_min: float, apport: Apport,
                  q_inf_ls: float, q_aj_ls: float, v_sous_m3: float,
                  plan_d_eau: bool = False) -> float:
    """Volume stocké maximal dans un ouvrage de capacité illimitée.

    Version allégée de :func:`simuler` pour le balayage des durées : elle ne
    produit ni grille d'échantillonnage ni chronique, seulement le maximum. Le
    débit entrant est constant par morceaux (ruissellement direct pendant
    l'averse, paliers de l'apport amont) et l'intégration reste exacte, donc le
    résultat est identique à celui de la simulation complète.

    Après le dernier palier d'apport le bassin ne fait plus que se vider : le
    maximum est donc atteint au plus tard à cet instant, inutile d'aller
    au-delà.
    """
    fond = volume_mort_permanent_m3(q_inf_ls, v_sous_m3) if plan_d_eau else 0.0
    if fond > 0:
        return fond + pic_volume_m3(q_direct_ls, duree_pluie_min, apport, q_inf_ls, q_aj_ls, 0.0)
    bornes = {0.0, max(duree_pluie_min, 0.0)}
    bornes.update(b for b in apport.bornes() if b >= 0.0)
    instants = sorted(bornes)
    v = 0.0
    v_max = 0.0
    lire = _lecteur(apport)
    for t0, t1 in zip(instants, instants[1:]):
        if t1 - t0 <= 1e-12:
            continue
        q_in = lire(t0)
        if t0 < duree_pluie_min - 1e-9:
            q_in += q_direct_ls
        # Balayage : on cherche le volume à construire, le niveau monte librement.
        v, _, v_pic, _ = _avancer(v, t1 - t0, q_in, q_inf_ls, q_aj_ls, v_sous_m3, 0.0,
                                  capacite_illimitee=True)
        if v_pic > v_max:
            v_max = v_pic
    return v_max


def fin_du_ruissellement_min(projet: Projet, duree_pluie_min: float) -> float:
    """Instant où le ruissellement des bassins versants de l'ouvrage a fini
    d'arriver [min], depuis le début de la pluie.

    Une pluie en bloc cesse d'alimenter l'ouvrage avec elle : D. Un bassin
    versant étendu continue d'envoyer de l'eau après la pluie, celle des zones
    les plus éloignées, jusqu'à r + D + t_c : la vidange ne commence vraiment
    qu'une fois tout ce ruissellement arrivé, soit D + max(r + t_c) sur les
    bassins versants raccordés à l'ouvrage. Ce qu'un ouvrage amont restitue
    ensuite n'est plus du ruissellement : la vidange en tient compte comme d'un
    apport qui la ralentit.
    """
    prolongement = max((s.retard_min + (s.tc_min if s.etale else 0.0)
                        for s in projet.ruissellements_differes), default=0.0)
    return max(duree_pluie_min, 0.0) + max(prolongement, 0.0)


def pic_et_vidange(q_direct_ls: float, duree_pluie_min: float, apport: Apport,
                   q_inf_ls: float, q_aj_ls: float, v_sous_m3: float,
                   v_cap_m3: float = 0.0,
                   debut_vidange_min: Optional[float] = None,
                   plan_d_eau: bool = False) -> Tuple[float, float]:
    """Volume maximal [m³] et temps de vidange [min].

    Le temps de vidange se mesure de la fin de l'averse au retour à vide — ou,
    quand des bassins versants étendus alimentent l'ouvrage, de la fin de
    l'arrivée de leur ruissellement (``debut_vidange_min``, voir
    :func:`fin_du_ruissellement_min`). Un
    bassin d'orage amont continue d'alimenter l'ouvrage bien après la pluie :
    tant que ce qu'il restitue dépasse ce que le fond infiltre, le niveau ne
    peut pas descendre sous l'axe de l'ajutage et s'y maintient. La formule
    fermée, qui suppose le bassin livré à lui-même, sous-estime alors
    lourdement la vidange.

    Sur chaque palier d'apport les débits sont constants, donc la formule
    fermée s'applique en remplaçant l'infiltration par l'infiltration nette de
    l'apport : l'instant de retour à vide reste exact.

    ``plan_d_eau`` : ouvrage construit (et non scénario de dimensionnement).
    Étanche, à ajutage surélevé, il garde en eau le volume sous l'axe (voir
    :func:`hydro.volume_mort_permanent_m3`) ; la pluie le trouve plein et la
    vidange s'arrête à l'axe. Un scénario « dispersion avec temporisation
    au-delà d'un seuil », lui, suppose ce volume infiltré : sans infiltration,
    il ne se vide pas.
    """
    fond = volume_mort_permanent_m3(q_inf_ls, v_sous_m3) if plan_d_eau else 0.0
    if fond > 0:
        v_max, vidange = pic_et_vidange(q_direct_ls, duree_pluie_min, apport, q_inf_ls, q_aj_ls,
                                        0.0, max(v_cap_m3 - fond, 1e-9) if v_cap_m3 > 0 else 0.0,
                                        debut_vidange_min)
        return v_max + fond, vidange
    bornes = {0.0, max(duree_pluie_min, 0.0)}
    bornes.update(b for b in apport.bornes() if b >= 0.0)
    instants = sorted(bornes)
    v = 0.0
    v_max = 0.0
    t_vide: Optional[float] = None
    for t0, t1 in zip(instants, instants[1:]):
        if t1 - t0 <= 1e-12:
            continue
        q_in = apport.debit_ls(t0)
        if t0 < duree_pluie_min - 1e-9:
            q_in += q_direct_ls
        if t_vide is None and t0 >= duree_pluie_min - 1e-9:
            delai = temps_vidange_h(v, q_inf_ls - q_in, q_aj_ls, v_sous_m3) * 60.0
            if delai <= t1 - t0 + 1e-9:
                t_vide = t0 + delai
        v, _, v_pic, _ = _avancer(v, t1 - t0, q_in, q_inf_ls, q_aj_ls, v_sous_m3, v_cap_m3,
                                  capacite_illimitee=v_cap_m3 <= 0)
        if v_pic > v_max:
            v_max = v_pic
    if t_vide is None:
        # Plus rien n'arrive : le bassin se vide à ses seuls débits de fuite.
        t_vide = instants[-1] + temps_vidange_h(v, q_inf_ls, q_aj_ls, v_sous_m3) * 60.0
    debut = max(duree_pluie_min, debut_vidange_min or 0.0)
    return v_max, max(t_vide - debut, 0.0)


def simuler_evenement_critique(projet: Projet, bassin: Bassin,
                               n_points: int = 400) -> ResultatSimulation:
    """Simule la pluie la plus défavorable pour cet ouvrage, apport amont compris.

    Point d'entrée unique de l'application et des rapports : il garantit que
    l'écran de synthèse, la table QDF et le dossier décrivent le même événement.
    """
    duree, hauteur = evenement_critique(projet, bassin)
    apport = hydrogramme_amont(projet, hauteur, duree)
    return simuler(projet, bassin, hauteur, duree, n_points=n_points, apport=apport)


def volume_requis_m3(projet: Projet, bassin: Bassin, hauteur_mm: float, duree_min: float) -> float:
    """Volume de stockage requis, apport du bassin amont compris.

    Sans bassin amont on garde la formule analytique, immédiate. Avec, le débit
    entrant varie dans le temps : l'intégration exacte tranche, pour que la table
    QDF et la simulation ne puissent pas se contredire.
    """
    if not projet.a_un_hydrogramme:
        return volume_necessaire(projet, bassin, hauteur_mm, duree_min)
    apport = hydrogramme_entrant(projet, hauteur_mm, duree_min)
    if not apport.segments and not projet.ruissellements_differes:
        return volume_necessaire(projet, bassin, hauteur_mm, duree_min)
    q_inf, q_aj = _debits(projet, bassin)
    q_direct = q_direct_ls(projet, hauteur_mm, duree_min)
    return pic_volume_m3(q_direct, duree_min, apport, q_inf, q_aj,
                         bassin.volume_sous_ajutage_m3, plan_d_eau=True)


def simuler(projet: Projet, bassin: Bassin, hauteur_mm: float, duree_pluie_min: float,
            n_points: int = 400, marge_vidange: float = 1.25,
            apport: Optional[Apport] = None,
            debits: Optional[Tuple[float, float]] = None,
            pas_actifs: Optional[int] = None,
            paliers: Optional[int] = None) -> ResultatSimulation:
    """Simulation du remplissage puis de la vidange du bassin.

    Hypothèses : pluie de projet à intensité constante (bloc), infiltration
    constante sur la surface de dispersion tant qu'il reste de l'eau, ajutage à
    débit constant dès que le niveau dépasse l'axe de l'orifice. L'intégration
    est exacte entre les seuils, si bien que le volume maximal coïncide avec le
    volume annoncé par le dimensionnement.

    ``pas_actifs`` découpe en autant de pas au moins la période où l'eau
    arrive (pluie, apports différés), pour un tracé lisse. L'intégration étant
    exacte, les volumes n'en dépendent pas : seule la finesse des courbes change.
    ``paliers`` affine de même les hydrogrammes des bassins versants étendus
    (chaque palier porte le débit moyen exact de son intervalle).
    """
    # ``debits`` permet de balayer un scénario de dimensionnement dont les débits
    # ne sont pas ceux de l'ouvrage encodé.
    q_inf, q_aj = debits if debits is not None else _debits(projet, bassin)
    v_cap = bassin.volume_total_m3
    # Le volume mort se lit tel qu'il est encodé, sans rabotage : le raboter à
    # la capacité posait l'axe de l'orifice pile au trop-plein, où l'ajutage se
    # met en service — alors que le routage du réseau, qui ne rabote pas, le
    # laisse fermé. Une même averse donnait donc deux surverses pour un même
    # ouvrage. ``_controles`` signale cette géométrie impossible.
    # Sans volume encodé, en revanche, il n'y a pas de « sous l'axe » : l'ouvrage
    # est un passage, comme dans le routage du réseau.
    v_sous = bassin.volume_sous_ajutage_m3 if v_cap > 0 else 0.0
    # Ouvrage étanche à ajutage surélevé : le volume sous l'axe reste en eau, la
    # pluie le trouve plein. On intègre au-dessus de ce plan d'eau (ajutage au
    # fond, capacité diminuée d'autant) et l'on rajoute ce volume aux niveaux.
    fond = volume_mort_permanent_m3(q_inf, v_sous) if v_cap > 0 else 0.0
    v_sous_c = 0.0 if fond > 0 else v_sous
    v_cap_c = max(v_cap - fond, 1e-9) if fond > 0 else v_cap

    res = ResultatSimulation(
        duree_pluie_min=duree_pluie_min,
        hauteur_pluie_mm=hauteur_mm,
        periode_retour=projet.periode_retour,
        volume_capacite_m3=v_cap,
        q_infiltration_ls=q_inf,
        q_ajutage_ls=q_aj,
        temps_vidange_max_h=projet.temps_vidange_max_h,
        volume_mort_permanent_m3=fond,
    )
    apport = apport if apport is not None else Apport()
    # Les bassins versants étendus arrivent par leur propre hydrogramme : on les
    # ajoute à l'apport des ouvrages amont, et seule la surface qui ruisselle
    # d'un bloc reste dans le débit direct. Sans eux, rien ne change.
    if paliers is None:
        differes = ruissellement_differe(projet, hauteur_mm, duree_pluie_min)
    else:
        from . import concentration

        differes = somme_apports([concentration.hydrogramme(s, hauteur_mm, duree_pluie_min,
                                                            paliers)
                                  for s in projet.ruissellements_differes])
    amont_seul = apport
    if differes.segments:
        apport = somme_apports([amont_seul, differes])
    v_in_total = hauteur_mm * projet.aire_ponderee_immediate_m2 / 1000.0
    res.volume_ruissele_m3 = v_in_total + differes.volume_m3
    res.volume_amont_m3 = amont_seul.volume_m3
    if duree_pluie_min <= 0:
        return res
    q_in = v_in_total * 1000.0 / (duree_pluie_min * 60.0)   # l/s
    res.q_entrant_ls = q_in
    res.q_amont_max_ls = max((q for _, _, q in amont_seul.segments), default=0.0)
    composantes: List[Tuple[str, Apport]] = []
    exactes: List[Optional[List[Tuple[float, float]]]] = []
    if q_in > 0:
        composantes.append(("Ruissellement en bloc" if differes.segments
                            else "Ruissellement des bassins versants",
                            Apport([(0.0, duree_pluie_min, q_in)])))
        exactes.append([(0.0, 0.0), (0.0, q_in), (duree_pluie_min, q_in),
                        (duree_pluie_min, 0.0)])
    if differes.segments:
        from . import concentration

        for spec in projet.ruissellements_differes:
            composantes.append((spec.nom, concentration.hydrogramme(spec, hauteur_mm,
                                                                    duree_pluie_min, paliers)))
            exactes.append(spec.courbe(hauteur_mm, duree_pluie_min))
    if amont_seul.segments:
        composantes.append(("Ouvrages amont", amont_seul))
        exactes.append(None)
    res.composantes = composantes
    res.courbes_exactes = exactes

    # Horizon : l'averse, puis la vidange estimée. Un ouvrage sans volume ne
    # retient rien : il n'a pas de vidange à attendre.
    v_pointe = (min(volume_necessaire(projet, bassin, hauteur_mm, duree_pluie_min)
                    + apport.volume_m3, v_cap) if v_cap > 0 else 0.0)
    t_vid = temps_vidange_h(max(v_pointe - fond, 0.0), q_inf, q_aj, v_sous_c) * 60.0
    if t_vid == float("inf") or t_vid > 30 * 1440:
        t_vid = 30 * 1440.0
    horizon = duree_pluie_min + max(t_vid * marge_vidange, duree_pluie_min * 0.25) + 1.0
    # L'apport amont peut se prolonger bien au-delà de la vidange propre.
    horizon = max(horizon, apport.fin_min + t_vid * marge_vidange + 1.0)

    noeuds = _grille(duree_pluie_min, horizon, n_points)
    # Les paliers de l'apport amont doivent tomber sur des nœuds, sinon le débit
    # entrant ne serait pas constant sur l'intervalle intégré.
    if apport.segments:
        noeuds = sorted(set(noeuds) | {b for b in apport.bornes() if 0 < b < horizon})
    if pas_actifs:
        fin_active = min(max(duree_pluie_min, apport.fin_min), horizon)
        noeuds = _affiner(noeuds, fin_active, fin_active / pas_actifs)
    v = 0.0
    v_max = 0.0
    t_vmax = 0.0
    v_debord = 0.0
    t_debord: Optional[float] = None
    t_vide: Optional[float] = None
    detail = bool(differes.segments)

    def _detail(t: float) -> Tuple[float, ...]:
        if not detail:
            return ()
        return tuple(a.debit_ls(t) for _, a in composantes)

    pas: List[PasSimulation] = [
        PasSimulation(0.0, fond, q_in + apport.debit_ls(0.0), 0.0, 0.0, 0.0,
                      amont_seul.debit_ls(0.0), _detail(0.0))]
    regimes: List[Tuple[float, float, float, float, float, float, float]] = []

    for t0, t1 in zip(noeuds, noeuds[1:]):
        pluie = t0 < duree_pluie_min - 1e-9
        q_apport = apport.debit_ls(t0)
        q_amont = amont_seul.debit_ls(t0)
        qi = (q_in if pluie else 0.0) + q_apport
        v_avant = v
        # Le journal donne la durée réelle de chaque régime : sans lui, un pas où
        # le bassin se vide afficherait le débit nominal sur toute sa durée, et la
        # courbe des débits ne s'intégrerait pas aux volumes.
        journal: List[Tuple[float, float, float, float]] = []
        v, debord, sommet, delai_debord = _avancer(
            v, t1 - t0, qi, q_inf, q_aj, v_sous_c, v_cap_c, journal)
        v_debord += debord
        if debord > 0 and t_debord is None and delai_debord is not None:
            t_debord = t0 + delai_debord
        if sommet > v_max:
            v_max = sommet
            t_vmax = t1 if v >= v_avant else t0
        duree_pas = t1 - t0
        t_r, v_r = t0, v_avant
        for d, qi_eff, qa, qd in journal:
            if d <= 1e-12:
                continue
            v_r = min(max(v_r + (qi - qi_eff - qa - qd) * d * 0.06, 0.0), v_cap_c)
            regimes.append((t_r, t_r + d, qi, qi_eff, qa, qd, v_r + fond))
            t_r += d
        if duree_pas > 0 and journal:
            q_infiltre = sum(d * qi_eff for d, qi_eff, _, _ in journal) / duree_pas
            q_ajute = sum(d * qa for d, _, qa, _ in journal) / duree_pas
            q_deb = sum(d * qd for d, _, _, qd in journal) / duree_pas
        else:
            q_infiltre, q_ajute = _debits_sortants(max(v_avant, v), qi, q_inf, q_aj, v_sous_c)
            q_deb = 0.0
        if t_vide is None and t1 > duree_pluie_min and v <= 1e-6:
            t_vide = t1
        pas.append(PasSimulation(t1, v + fond, qi, q_infiltre, q_ajute, q_deb, q_amont,
                                 _detail(t0)))

    res.pas = pas
    res.regimes = regimes
    res.volume_max_m3 = v_max + fond
    res.t_volume_max_min = t_vmax
    res.volume_debordement_m3 = v_debord
    res.t_debordement_min = t_debord
    # Le temps de vidange s'obtient par intégration exacte, pas par la formule
    # fermée : un apport amont qui se poursuit après l'averse retarde le retour
    # à vide, et la grille d'échantillonnage ne donnerait qu'un instant arrondi.
    res.debut_vidange_min = fin_du_ruissellement_min(projet, duree_pluie_min)
    _, vidange_min = pic_et_vidange(q_in, duree_pluie_min, apport, q_inf, q_aj, v_sous, v_cap,
                                    res.debut_vidange_min, plan_d_eau=True)
    res.temps_vidange_h = vidange_min / 60.0 if vidange_min != float("inf") else float("inf")
    res.temps_retour_a_vide_min = vidange_min
    return res


# ---------------------------------------------------------------------------
# Table QDF d'acceptation
# ---------------------------------------------------------------------------
@dataclass
class CelluleQDF:
    duree_min: float
    periode_retour: int
    hauteur_mm: float
    volume_requis_m3: float
    capacite_m3: float
    temps_vidange_h: float

    @property
    def taux(self) -> float:
        return self.volume_requis_m3 / self.capacite_m3 if self.capacite_m3 > 0 else float("inf")

    @property
    def accepte(self) -> bool:
        return self.volume_requis_m3 <= self.capacite_m3 + 1e-9

    @property
    def statut(self) -> str:
        if not self.accepte:
            return "DEBORDEMENT"
        if self.taux > SEUIL_LIMITE:
            return "LIMITE"
        return "OK"


@dataclass
class TableAcceptation:
    durees_min: Tuple[float, ...]
    periodes_retour: Tuple[int, ...]
    cellules: List[List[CelluleQDF]]
    source: str
    capacite_m3: float

    def volume_requis_max_m3(self, periode_retour: int) -> float:
        """Volume que l'ouvrage encodé doit encaisser à cette récurrence.

        Le maximum de la colonne, toutes durées de pluie confondues. C'est le
        pendant, pour l'ouvrage **construit**, du volume de dimensionnement —
        et il peut en différer : le dimensionnement raisonne sur un scénario
        (ajutage en fond pour « mixte »), la table sur le bassin tel qu'il est
        encodé, volume mort compris.
        """
        if periode_retour not in self.periodes_retour:
            return 0.0
        j = self.periodes_retour.index(periode_retour)
        return max((self.cellules[i][j].volume_requis_m3
                    for i in range(len(self.durees_min))), default=0.0)

    def periode_retour_max_acceptee(self) -> Optional[int]:
        """Plus grande récurrence entièrement absorbée (toutes durées)."""
        meilleure = None
        for j, rp in enumerate(self.periodes_retour):
            if all(self.cellules[i][j].accepte for i in range(len(self.durees_min))):
                meilleure = rp
        return meilleure

    def durees_critiques(self, periode_retour: int) -> List[float]:
        j = self.periodes_retour.index(periode_retour)
        return [self.durees_min[i] for i in range(len(self.durees_min)) if not self.cellules[i][j].accepte]


def _vidange_cellule(projet: Projet, bassin: Bassin, hauteur_mm: float, duree_min: float,
                     q_inf: float, q_aj: float, volume_stocke_m3: float) -> float:
    """Temps de vidange d'une cellule de la table, apport amont compris."""
    if not projet.a_un_hydrogramme:
        return temps_vidange_ouvrage_h(volume_stocke_m3, q_inf, q_aj,
                                       bassin.volume_sous_ajutage_m3)
    apport = hydrogramme_entrant(projet, hauteur_mm, duree_min)
    q_direct = q_direct_ls(projet, hauteur_mm, duree_min)
    _, vidange = pic_et_vidange(q_direct, duree_min, apport, q_inf, q_aj,
                                bassin.volume_sous_ajutage_m3, bassin.volume_total_m3,
                                fin_du_ruissellement_min(projet, duree_min), plan_d_eau=True)
    return vidange / 60.0 if vidange != float("inf") else float("inf")


def table_acceptation(projet: Projet, bassin: Bassin,
                      durees: Optional[Tuple[float, ...]] = None) -> TableAcceptation:
    """Construit la table QDF : quelles pluies le bassin encaisse sans déborder."""
    durees = durees or tuple(float(d) for d in rainfall.QDF_DURATIONS_MIN)
    rps = rainfall.RETURN_PERIODS
    q_inf, q_aj = _debits(projet, bassin)
    lignes: List[List[CelluleQDF]] = []
    for d in durees:
        ligne: List[CelluleQDF] = []
        for rp in rps:
            src = rainfall.SourcePluie(projet.commune_ins, rp, projet.source_pluie)
            h = src.hauteur(d)
            v = volume_requis_m3(projet, bassin, h, d)
            v_stocke = min(v, bassin.volume_total_m3) if bassin.volume_total_m3 > 0 else v
            ligne.append(
                CelluleQDF(
                    duree_min=d,
                    periode_retour=rp,
                    hauteur_mm=h,
                    volume_requis_m3=v,
                    capacite_m3=bassin.volume_total_m3,
                    temps_vidange_h=_vidange_cellule(projet, bassin, h, d, q_inf, q_aj, v_stocke),
                )
            )
        lignes.append(ligne)
    return TableAcceptation(
        durees_min=tuple(durees),
        periodes_retour=rps,
        cellules=lignes,
        source=projet.source_pluie,
        capacite_m3=bassin.volume_total_m3,
    )


def evenement_critique(projet: Projet, bassin: Bassin, periode_retour: Optional[int] = None) -> Tuple[float, float]:
    """(durée critique [min], hauteur [mm]) maximisant le volume requis."""
    rp = periode_retour or projet.periode_retour
    src = rainfall.SourcePluie(projet.commune_ins, rp, projet.source_pluie)
    from .hydro import DUREE_MAX, DUREE_MIN, PAS_DUREE

    # Comme pour le dimensionnement, le balayage suit la source : les tables QDF
    # ne connaissent que leurs durées normalisées.
    durees = src.durees_de_balayage(DUREE_MIN, DUREE_MAX, PAS_DUREE)

    def requis(t: float) -> float:
        return volume_requis_m3(projet, bassin, src.hauteur(t), t)

    # Avec un bassin amont, chaque durée demande une intégration : un balayage
    # complet de la grille de Montana prendrait plusieurs secondes. On repère
    # d'abord la zone du maximum sur une grille dégrossie, puis on l'affine au
    # pas fin — le volume requis ne présente qu'un maximum en fonction de la
    # durée, la recherche reste donc exacte.
    COARSE = 250
    pas = max(1, len(durees) // COARSE)
    if pas > 1:
        indices = list(range(0, len(durees), pas))
        if indices[-1] != len(durees) - 1:
            indices.append(len(durees) - 1)
        meilleur_i = max(indices, key=lambda i: requis(durees[i]))
        debut = max(0, meilleur_i - pas)
        fin = min(len(durees) - 1, meilleur_i + pas)
        candidates = durees[debut:fin + 1]
    else:
        candidates = durees

    from . import concentration

    charnieres = concentration.durees_charnieres(projet.ruissellements_differes)
    if charnieres and pas > 1:
        # Saut de volume à la durée limite de k : un second maximum peut s'y
        # loger, que l'affinage autour du seul meilleur point manquerait.
        classes = sorted(indices, key=lambda i: requis(durees[i]), reverse=True)
        candidates = [durees[i] for i in concentration.indices_a_examiner(
            durees, pas, classes[:2], charnieres)]

    meilleure = (float(DUREE_MIN), 0.0, -1.0)
    for t in candidates:
        h = src.hauteur(t)
        v = volume_requis_m3(projet, bassin, h, float(t))
        if v > meilleure[2]:
            meilleure = (float(t), h, v)
    return meilleure[0], meilleure[1]
