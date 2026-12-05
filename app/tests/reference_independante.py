"""Intégrateur de référence, indépendant du moteur HydroBassin.

Physique codée de zéro, pas de temps fin (Euler explicite, bilans exacts par pas) :
* bassin versant : pluie en bloc d'intensité h/D, ruissellement C·S ; option
  « linéaire » (bassin rectangulaire, a(u) = u) et décalage r ;
* bassin d'orage : infiltration constante tant qu'il y a de l'eau (ou de l'eau qui
  arrive), ajutage à débit constant au-dessus du volume sous l'axe, trop-plein
  au-delà de la capacité ; ouvrage étanche à ajutage surélevé : plan d'eau
  permanent (il démarre plein jusqu'à l'axe) ;
* réseau : un ouvrage amont envoie son ajutage — et sa surverse, sauf vers le
  milieu naturel — à l'ouvrage aval ; ce qu'il infiltre est perdu.
On ne lit du projet que ses données d'entrée.
"""

from dataclasses import dataclass, field
from typing import Dict, List


def _clip(u):
    return 0.0 if u <= 0 else 1.0 if u >= 1 else u


def q_versant(bv, h, D, t):
    """Débit [l/s] d'un bassin versant à l'instant t [min]."""
    s_act = sum(x.coefficient * x.aire_m2 for x in bv.surfaces)
    q0 = h * s_act / 1000.0 / (D * 60.0) * 1000.0
    r = bv.retard_min if bv.retard_actif else 0.0
    loi = bv.loi_concentration
    tc = bv.tc_min if loi != "aucune" else 0.0
    if bv.k_actif:
        raise NotImplementedError("k")
    if tc <= 0:
        return q0 if r <= t < r + D else 0.0
    if loi != "lineaire":
        raise NotImplementedError(loi)
    return q0 * (_clip((t - r) / tc) - _clip((t - r - D) / tc))


@dataclass
class Serie:
    t: List[float] = field(default_factory=list)
    q_in: List[float] = field(default_factory=list)
    q_inf: List[float] = field(default_factory=list)
    q_aj: List[float] = field(default_factory=list)
    q_deb: List[float] = field(default_factory=list)
    v: List[float] = field(default_factory=list)

    @property
    def vmax(self):
        return max(self.v)

    @property
    def v_deborde(self):
        return sum(self.q_deb) * DT * 0.06


DT = 0.02   # min (assez fin pour 1 % près ; 0,01 dans l'audit complet)


def simuler(systeme, D, h, horizon):
    """Séries par ouvrage et débit à l'exutoire."""
    n = int(horizon / DT) + 1
    temps = [i * DT for i in range(n)]
    series: Dict[str, Serie] = {}
    sorties_vers: Dict[str, List[float]] = {}
    exutoire = [0.0] * n
    for bv in systeme.versants_a_l_exutoire():
        for i, t in enumerate(temps):
            exutoire[i] += q_versant(bv, h, D, t + DT / 2)
    for o in systeme.ordre_amont_aval():
        etude, b = o.etude, o.etude.bassin
        k = b.k_infiltration_ms if b.k_propre else etude.k_infiltration_ms
        q_inf = 1000.0 * b.surface_dispersion_m2 * k / etude.coef_securite_infiltration
        q_aj, v_sous, cap = b.debit_ajutage_ls, b.volume_sous_ajutage_m3, b.volume_total_m3
        versants = systeme.versants_de(o.id)
        amonts = [a for a in systeme.ouvrages if a.aval_id == o.id]
        v = min(v_sous, cap) if (q_inf <= 0 and q_aj > 0 and v_sous > 0) else 0.0
        s = Serie()
        rejet = [0.0] * n
        for i, t in enumerate(temps):
            q_in = sum(q_versant(bv, h, D, t + DT / 2) for bv in versants)
            q_in += sum(sorties_vers[a.id][i] for a in amonts)
            dispo = v + q_in * DT * 0.06
            inf = min(q_inf * DT * 0.06, dispo)
            dispo -= inf
            aj = 0.0
            if q_aj > 0 and dispo > v_sous:
                aj = min(q_aj * DT * 0.06, dispo - v_sous)
                dispo -= aj
            deb = 0.0
            if dispo > cap:
                deb = dispo - cap
                dispo = cap
            v = dispo
            f = 1.0 / (DT * 0.06)
            s.t.append(t + DT)
            s.q_in.append(q_in)
            s.q_inf.append(inf * f)
            s.q_aj.append(aj * f)
            s.q_deb.append(deb * f)
            s.v.append(v)
            rejet[i] = aj * f + (0.0 if o.surverse_vers_milieu_naturel else deb * f)
            if not o.aval_id:
                exutoire[i] += aj * f + deb * f
            elif o.surverse_vers_milieu_naturel:
                exutoire[i] += deb * f
        sorties_vers[o.id] = rejet
        series[o.id] = s
    return temps, series, exutoire
