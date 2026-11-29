"""Assemblage du dossier de calcul commun aux trois formats de rapport."""

from __future__ import annotations

import datetime as _dt
from dataclasses import dataclass, field
from typing import Dict, List, Optional, Tuple

from ..core import concentration, hydro, orifice, rainfall, simulation
from ..core.model import (
    Bassin,
    LIBELLES_SCENARIOS,
    Projet,
    SCENARIO_DISPERSION,
    SCENARIO_MIXTE,
    SCENARIO_SEUIL,
    SCENARIO_TEMPORISATION,
    debit_infiltration_ls,
)
from . import charts

ORDRE_SCENARIOS = (SCENARIO_TEMPORISATION, SCENARIO_DISPERSION, SCENARIO_MIXTE, SCENARIO_SEUIL)


@dataclass
class Dossier:
    """Toutes les données nécessaires à la production d'un rapport."""

    projet: Projet
    scenario_principal: str
    resultats: Dict[str, hydro.Resultat]
    simulation: Optional[simulation.ResultatSimulation]
    table: Optional[simulation.TableAcceptation]
    orifice: Optional[orifice.ResultatOrifice]
    date: str
    duree_critique_min: float = 0.0
    hauteur_critique_mm: float = 0.0
    #: Réseau complet, quand le projet en décrit un (importé tardivement pour
    #: ne pas créer de dépendance circulaire entre le dossier et le réseau).
    systeme: object = None
    fiches: List = field(default_factory=list)
    simulation_systeme: object = None
    #: Fiche de l'ouvrage que *ce* dossier détaille. Vide : l'ouvrage courant
    #: du système, ou le bassin isolé quand il n'y a pas de réseau.
    fiche: object = None
    #: Identité du bureau d'études (``nom``, ``coordonnees``, ``logo_base64``),
    #: réglage du poste repris en tête du dossier. Vide : rien n'est ajouté.
    bureau: Dict[str, str] = field(default_factory=dict)

    def logo_bureau(self) -> bytes:
        """Octets du logo du bureau d'études, ou vide s'il n'y en a pas de lisible."""
        import base64
        import binascii

        brut = (self.bureau or {}).get("logo_base64") or ""
        if not brut:
            return b""
        try:
            return base64.b64decode(brut, validate=True)
        except (binascii.Error, ValueError):
            return b""

    def lignes_bureau(self) -> List[str]:
        """Nom puis coordonnées du bureau d'études, ligne par ligne."""
        bureau = self.bureau or {}
        lignes = [bureau.get("nom", "").strip()]
        lignes += [l.strip() for l in (bureau.get("coordonnees") or "").splitlines()]
        return [l for l in lignes if l]

    def comparaison_periodes(self) -> List:
        """Ce dossier sous d'autres périodes de retour (voir ``core.comparaison``)."""
        from ..core import comparaison

        if self.systeme is not None and self.ouvrage_courant is not None:
            return comparaison.comparer_systeme(self.systeme, self.ouvrage_courant.id)
        return comparaison.comparer_projet(self.projet, self.scenario_principal)

    @property
    def plan(self):
        """Composition voulue du dossier.

        Portée par le système, donc enregistrée avec le projet. Un dossier
        construit sans système — un essai, un bassin isolé monté à la main —
        prend le plan d'origine : toutes les rubriques, dans l'ordre historique.
        """
        from ..core import rapport as mod_rapport

        plan = getattr(self.systeme, "plan_rapport", None)
        return plan if plan is not None else mod_rapport.plan_par_defaut()

    @property
    def reseau_multiple(self) -> bool:
        """Vrai quand le dossier décrit plus d'un ouvrage ou d'un bassin versant."""
        if self.systeme is None:
            return False
        return len(self.systeme.ouvrages) > 1 or len(self.systeme.bassins_versants) > 1

    @property
    def derniere_ligne_identification(self) -> List[str]:
        """Fin du bandeau d'identification : deux colonnes, titre et valeur.

        Sur un réseau, la composition du projet. Sur un bassin unique, le nom
        de l'ouvrage et celui de son bassin versant — des données saisies, que
        le dossier perdait purement et simplement.
        """
        if self.reseau_multiple:
            return ["Composition du projet",
                    f"{len(self.systeme.bassins_versants)} bassins versants, "
                    f"{len(self.systeme.ouvrages)} bassins d'orage"]
        ouvrage = self.ouvrage_courant
        if ouvrage is None:
            return ["Scénario retenu", LIBELLES_SCENARIOS[self.scenario_principal]]
        versants = self.systeme.versants_de(ouvrage.id) if self.systeme is not None else []
        noms = ", ".join(bv.nom for bv in versants) or "aucun"
        return [ouvrage.nom, f"bassin versant : {noms}"]

    @property
    def ouvrage_courant(self):
        """Ouvrage décrit en détail par le dossier, s'il vient d'un réseau."""
        if self.fiche is not None:
            return self.fiche.ouvrage
        return self.systeme.courant if self.systeme is not None else None

    def par_ouvrage(self) -> List["Dossier"]:
        """Un dossier complet par bassin d'orage du réseau.

        Le rapport ne détaillait que l'ouvrage courant : surfaces, scénarios,
        vérification, table QDF et ajutage ne parlaient que de lui. Il fallait
        changer d'ouvrage dans l'application et régénérer le dossier pour voir
        les autres — autant de documents séparés pour une seule étude.

        Chaque ouvrage a maintenant son chapitre, écrit par le même code : il
        suffit de lui donner son propre dossier. Le réseau, lui, n'est
        redimensionné pour aucun d'eux — fiches et simulation d'ensemble sont
        partagées, elles décrivent le système et non un ouvrage.
        """
        if self.systeme is None or not self.fiches:
            return [self]
        # Le dossier est un instantané : ses chapitres se calculent une fois,
        # même quand on en tire le PDF, le Word et le classeur.
        deja = self.__dict__.get("_chapitres")
        if deja is not None:
            return list(deja)
        dossiers: List["Dossier"] = []
        for fiche in self.fiches:
            sous = construire(fiche.ouvrage.etude, fiche.ouvrage.scenario,
                              avec_simulation=self.simulation is not None
                              or fiche.ouvrage.etude.bassin.volume_total_m3 > 0)
            sous.date = self.date
            sous.systeme = self.systeme
            sous.fiches = self.fiches
            sous.simulation_systeme = self.simulation_systeme
            sous.fiche = fiche
            dossiers.append(sous)
        self.__dict__["_chapitres"] = tuple(dossiers)
        return dossiers

    @property
    def resultat_principal(self) -> hydro.Resultat:
        return self.resultats[self.scenario_principal]

    @property
    def commune(self) -> str:
        return self.projet.commune_nom

    @property
    def libelle_source(self) -> str:
        return self.source_pluie.libelle_source

    @property
    def source_pluie(self) -> rainfall.SourcePluie:
        return rainfall.SourcePluie(
            self.projet.commune_ins, self.projet.periode_retour, self.projet.source_pluie)

    def phrase_minimum(self, valeur, decimales: int, unite: str, libelle: str,
                       autre_organe: str) -> str:
        """Phrase d'un minimum, qui dit pourquoi il vaut zéro.

        Un « 0,0 m² » sous un scénario « infiltration + orifice » se lit « pas
        d'infiltration nécessaire » alors qu'il signifie « l'autre organe
        vidange déjà à lui seul dans le délai ». L'écran le disait ; les
        livrables, eux, annonçaient encore la valeur nue.
        """
        res = self.resultat_principal
        delai = f"{self.projet.temps_vidange_max_h:.0f} h"
        if valeur is None:
            return f"{libelle} : sans objet pour le scénario retenu."
        if valeur <= 0:
            # Le temps du scénario est celui des deux organes ensemble : on ne
            # l'attribue pas à l'un d'eux seul (« l'ajutage seul vidange en
            # 9 h 10 » était faux — 9 h 57 sur le cas d'essai).
            return (f"{libelle} : aucun complément nécessaire — {autre_organe} suffit à "
                    f"vidanger en moins des {delai} admises (vidange du scénario : "
                    f"{res.temps_vidange_hm}).")
        return (f"{libelle} pour un temps de vidange de {delai} : "
                f"{valeur:.{decimales}f} {unite}.")

    @property
    def source_pluies_datee(self) -> str:
        """Source des pluies **et** édition du référentiel GTI.

        La fiche officielle demande de vérifier qu'on travaille sur la dernière
        version parue. Un dossier signé doit donc dire de quelle édition il
        sort, sans quoi personne ne peut refaire ce contrôle après coup.
        """
        return f"{self.libelle_source} · données GTI {rainfall.MILLESIME_GTI}"

    @property
    def titre_table_volumes(self) -> str:
        """Intitulé du tableau des volumes requis, source nommée.

        Le même tableau se remplit depuis Montana ou depuis les tables QDF, et
        les deux diffèrent jusqu'à 5 %. Un lecteur du dossier doit voir laquelle
        a servi sans avoir à retrouver l'onglet d'où il vient.
        """
        return self.source_pluie.titre_tableau_volumes

    # ---- graphiques ----------------------------------------------------
    def graphique_dimensionnement(self) -> charts.Graphique:
        res = self.resultat_principal
        pts = hydro.courbe_volume(self.projet, self.scenario_principal)
        g = charts.Graphique(
            titre="Volume à maîtriser en fonction de la durée de pluie",
            axe_x="Durée de pluie",
            axe_y="Volume [m³]",
            x_log=True,
            series=[charts.Serie("Volume à maîtriser [m³]", pts, charts.BLEU, aire=True)],
            reperes=[charts.Repere(res.volume_m3, f"Volume de dimensionnement {res.volume_m3:.1f} m³", charts.ROUGE)],
        )
        if res.duree_critique_min:
            g.reperes.append(
                charts.Repere(res.duree_critique_min, f"Durée critique {res.duree_critique_hm}",
                              charts.ORANGE, vertical=True)
            )
        return g

    def graphique_simulation(self) -> Optional[charts.Graphique]:
        if not self.simulation or not self.simulation.pas:
            return None
        sim = self.simulation
        pts = [(p.t_min, p.volume_m3) for p in sim.pas]
        g = charts.Graphique(
            titre="Remplissage et vidange du bassin",
            axe_x="Temps [min]",
            axe_y="Volume stocké [m³]",
            series=[charts.Serie("Volume stocké [m³]", pts, charts.BLEU, aire=True)],
        )
        if sim.volume_capacite_m3 > 0:
            g.reperes.append(charts.Repere(sim.volume_capacite_m3,
                                           f"Capacité {sim.volume_capacite_m3:.1f} m³", charts.ROUGE))
        vs = self.projet.bassin.volume_sous_ajutage_m3
        if vs > 0:
            g.reperes.append(charts.Repere(vs, f"Axe de l'ajutage {vs:.1f} m³", charts.VIOLET))
        g.reperes.append(charts.Repere(sim.duree_pluie_min, "Fin de la pluie", charts.GRIS, vertical=True))
        return g

    def graphique_debits(self) -> Optional[charts.Graphique]:
        if not self.simulation or not self.simulation.pas:
            return None
        sim = self.simulation
        return charts.Graphique(
            titre="Débits entrant et sortant",
            axe_x="Temps [min]",
            axe_y="Débit [l/s]",
            series=charts.series_debits(sim, unites=True),
            reperes=[charts.Repere(sim.duree_pluie_min, "Fin de la pluie", charts.GRIS,
                                   vertical=True)],
        )

    def graphique_orifice(self) -> Optional[charts.Graphique]:
        if not self.orifice or not self.orifice.diametre_mm:
            return None
        d = self.orifice.diametre_commercial_mm or self.orifice.diametre_mm
        pts = orifice.courbe_hauteur_debit(d, self.orifice.charge_m, self.orifice.coef_debit)
        return charts.Graphique(
            titre=f"Débit de l'ajutage DN {d:.0f} mm",
            axe_x="Charge [m]",
            axe_y="Débit [l/s]",
            series=[charts.Serie("Q = Cd.A.racine(2gh)", pts, charts.VERT)],
            reperes=[charts.Repere(self.orifice.debit_ls, f"Débit de projet {self.orifice.debit_ls:.2f} l/s",
                                   charts.ROUGE)],
        )


def construire(projet: Projet, scenario_principal: str = SCENARIO_MIXTE,
               avec_simulation: bool = True, systeme=None) -> Dossier:
    """Calcule tout ce qui est nécessaire au rapport.

    ``systeme`` décrit le réseau complet quand le projet en fait partie : le
    rapport y ajoute alors la synthèse du système (schéma, tableau ouvrage par
    ouvrage, simulation d'ensemble), sans rien retirer au dossier de l'ouvrage
    détaillé.
    """
    resultats = {s: hydro.dimensionner(projet, s) for s in ORDRE_SCENARIOS}
    bassin = projet.bassin
    sim = None
    table = None
    duree, hauteur = 0.0, 0.0
    if avec_simulation and bassin.volume_total_m3 > 0 and projet.a_un_apport:
        duree, hauteur = simulation.evenement_critique(projet, bassin)
        sim = simulation.simuler_evenement_critique(projet, bassin)
        table = simulation.table_acceptation(projet, bassin)
    q_ajutage = bassin.debit_ajutage_ls or projet.debit_ajutage_ls
    res_orifice = None
    if q_ajutage > 0 and projet.hauteur_charge_m > 0:
        res_orifice = orifice.dimensionner_orifice(
            q_ajutage, projet.hauteur_charge_m, projet.coef_debit_orifice,
            commercial=projet.ajutage_diametre_commercial,
            diametre_retenu_mm=projet.diametre_ajutage_mm)
    fiches: List = []
    sim_systeme = None
    if systeme is not None and systeme.aire_ponderee_m2 > 0:
        from ..core import reseau as _reseau

        fiches = _reseau.dimensionner(systeme)
        if avec_simulation:
            sim_systeme = _reseau.simuler_evenement_critique(systeme)
    return Dossier(
        projet=projet,
        scenario_principal=scenario_principal,
        resultats=resultats,
        simulation=sim,
        table=table,
        orifice=res_orifice,
        date=_dt.date.today().strftime("%d/%m/%Y"),
        duree_critique_min=duree,
        hauteur_critique_mm=hauteur,
        systeme=systeme,
        fiches=fiches,
        simulation_systeme=sim_systeme,
    )


def _minimum(valeur: Optional[float], decimales: int) -> str:
    """Un minimum, tel que le dossier doit le dire.

    « 0,0 » se lisait comme une valeur calculée ; c'est en réalité que l'autre
    organe vidange déjà seul dans le délai. L'écran le disait, le dossier non.
    """
    if valeur is None:
        return "-"
    if valeur <= 0:
        return "non requis"
    return f"{valeur:.{decimales}f}"


def synthese_scenarios(dossier: Dossier) -> List[List[str]]:
    """Tableau de synthèse (entete + lignes) pour les rapports."""
    lignes = [[
        "Scénario", "Volume [m³]", "dont au-dessus de l'ajutage [m³]", "Durée critique",
        "Pluie [mm]", "Q sortie [l/s]", "Vidange après pluie", "S infiltration min [m²]",
        "Q ajutage min [l/s]",
    ]]
    for s in ORDRE_SCENARIOS:
        r = dossier.resultats[s]
        lignes.append([
            LIBELLES_SCENARIOS[s],
            f"{r.volume_m3:.1f}",
            # Le volume mort sous l'axe est une donnée d'entrée : c'est la part
            # au-dessus qu'il reste à creuser.
            f"{r.volume_au_dessus_ajutage_m3:.1f}" if s == SCENARIO_SEUIL else "—",
            r.duree_critique_hm,
            f"{r.hauteur_pluie_mm:.1f}",
            f"{r.debit_sortant_ls:.2f}",
            r.temps_vidange_hm if r.temps_vidange_h != float("inf") else "-",
            _minimum(r.surface_infiltration_min_m2, 1),
            _minimum(r.debit_ajutage_min_ls, 2),
        ])
    return lignes


#: Méthode des bassins versants étendus, telle que les rapports l'énoncent.
METHODE_GRANDS_BASSINS = (
    "Le ruissellement de ces bassins versants n'arrive pas d'un bloc au bassin d'orage. "
    "Pour la pluie de projet en bloc, de durée D et d'intensité constante i = h / D, leur "
    "débit vaut Q(t) = Q₀ · [a((t − r) / t_c) − a((t − r − D) / t_c)], avec "
    "Q₀ = k · i · S_active, r le décalage d'arrivée (bassin versant éloigné, conduite "
    "d'amenée) et a(u) la part de la surface qui contribue (méthode des isochrones, vitesse "
    "d'écoulement uniforme) : a = 0 pour u ≤ 0, a = 1 pour u ≥ 1 et, entre les deux, "
    "a(u) = 2ρ·u + (1 − 2ρ)·u², avec ρ = b₀ / (b₀ + b₁), b₀ et b₁ étant les largeurs du "
    "bassin versant à l'exutoire et à l'amont : a = u pour un bassin rectangulaire "
    "(ρ = ½), a = u² pour un bassin qui s'élargit vers l'amont (ρ = 0), a = 2u − u² pour "
    "un bassin qui se rétrécit vers l'amont (ρ = 1). "
    "Si D > t_c : montée Q₀ · a((t − r) / t_c) de r à r + t_c, palier Q₀ jusqu'à r + D, "
    "décrue Q₀ · [1 − a((t − r − D) / t_c)] jusqu'à r + D + t_c. Si D ≤ t_c : montée "
    "jusqu'à r + D, phase intermédiaire jusqu'à r + t_c (débit affine en t, constant et "
    "égal à Q₀ · D / t_c pour le bassin rectangulaire), puis décrue jusqu'à r + t_c + D ; "
    "la pointe n'atteint alors que Q₀ · max(a(d), 1 − a(1 − d)), d = D / t_c. Sans loi de "
    "concentration, Q = Q₀ de r à r + D. Le coefficient d'inégale répartition k (Gaudin : "
    "k = S^-0,0625, S surface totale du bassin versant en ha) ne s'applique qu'aux pluies "
    "dont la durée ne dépasse pas la limite indiquée. Le volume ruisselé vaut "
    "k · h · S_active quelle que soit la forme ; le volume à stocker résulte de "
    "l'intégration de cet hydrogramme, ajouté au ruissellement des autres bassins versants.")


def grands_bassins(dossier: "Dossier") -> List[Tuple[str, List[str]]]:
    """Bassins versants étendus raccordés à l'ouvrage décrit, avec leurs options."""
    systeme = dossier.systeme
    if systeme is None or dossier.ouvrage_courant is None:
        return []
    return [(bv.nom, concentration.details(bv))
            for bv in systeme.versants_de(dossier.ouvrage_courant.id) if bv.grand_bassin]


def avertissements_grands_bassins(dossier: "Dossier") -> List[str]:
    """Réglages contraires aux recommandations du cours, pour l'ouvrage décrit."""
    systeme = dossier.systeme
    if systeme is None or dossier.ouvrage_courant is None:
        return []
    return [m for bv in systeme.versants_de(dossier.ouvrage_courant.id)
            for m in concentration.avertissements(bv)]


#: Durées de pluie du dossier d'un projet sans bassin d'orage [min].
DUREES_SANS_OUVRAGE = (10, 20, 30, 60, 120, 180, 360, 720, 1440)
#: Celles dont l'hydrogramme à l'exutoire est tracé.
DUREES_TRACEES_SANS_OUVRAGE = (30, 60, 120, 360)


def sans_ouvrage(dossier: "Dossier") -> bool:
    """Le projet ne compte aucun bassin d'orage : le dossier porte sur les débits."""
    return dossier.systeme is not None and not dossier.systeme.ouvrages


def debits_sans_ouvrage(dossier: "Dossier") -> List[List[str]]:
    """Débits de pointe de chaque bassin versant et à l'exutoire, durée par durée."""
    from ..core import hydrogrammes as hg

    systeme = dossier.systeme
    versants = systeme.versants_a_l_exutoire()
    lignes = [["Durée de pluie", "Pluie [mm]"]
              + [f"{bv.nom} : Q max [l/s]" for bv in versants]
              + ["Exutoire : Q max [l/s]", "Exutoire : volume [m³]"]]
    for d in DUREES_SANS_OUVRAGE:
        ex = hg.exutoire(systeme, [float(d)])
        c = ex.courbes[hg.DEBIT][0]
        pointes = [hg.versant(systeme, bv.id, [float(d)]).courbes[hg.DEBIT][0].maximum
                   for bv in versants]
        lignes.append([hg.libelle_duree(d), f"{c.hauteur_mm:.1f}"]
                      + [f"{q:.1f}" for q in pointes]
                      + [f"{c.maximum:.1f}", f"{ex.volumes_m3.get(float(d), 0.0):.1f}"])
    return lignes


def graphique_exutoire(dossier: "Dossier") -> charts.Graphique:
    """Hydrogrammes à l'exutoire pour quelques durées de pluie."""
    from ..core import hydrogrammes as hg

    couleurs = (charts.BLEU, charts.ORANGE, charts.VERT, charts.VIOLET)
    ex = hg.exutoire(dossier.systeme, [float(d) for d in DUREES_TRACEES_SANS_OUVRAGE])
    series = [charts.Serie(f"{hg.libelle_duree(c.duree_min)} · {c.hauteur_mm:.1f} mm".replace(".", ","),
                           c.points, couleurs[i % len(couleurs)])
              for i, c in enumerate(ex.courbes[hg.DEBIT])]
    return charts.Graphique(titre="Débit à l'exutoire selon la durée de pluie",
                            axe_x="Temps [min]", axe_y="Débit [l/s]", series=series)


def synthese_versants(dossier: Dossier) -> List[List[str]]:
    """Tableau des bassins versants du projet (entête + lignes)."""
    lignes = [["Bassin versant", "Raccordé à", "Surface [m²]", "C moyen",
               "Surface active [m²]", "Surface de référence [m²]"]]
    systeme = dossier.systeme
    if systeme is None:
        return lignes
    for bv in systeme.bassins_versants:
        cible = systeme.ouvrage(bv.bassin_id)
        lignes.append([
            bv.nom,
            cible.nom if cible is not None else (
                "exutoire (direct)" if bv.bassin_id == "__exutoire__" else "non raccordé"),
            f"{bv.aire_totale_m2:.0f}",
            f"{bv.coefficient_moyen:.3f}",
            f"{bv.aire_ponderee_m2:.1f}",
            f"{bv.surface_reference_m2:.0f}",
        ])
    lignes.append(["TOTAL", "", f"{systeme.aire_totale_m2:.0f}",
                   f"{systeme.coefficient_moyen:.3f}", f"{systeme.aire_ponderee_m2:.1f}", ""])
    return lignes


def synthese_reseau(dossier: Dossier) -> List[List[str]]:
    """Tableau du dimensionnement ouvrage par ouvrage (entête + lignes)."""
    lignes = [["Bassin d'orage", "Se déverse vers", "Surverse", "S active propre [m²]",
               "S active amont [m²]", "V minimal [m³]", "V encodé [m³]", "Pluie critique",
               "Vidange", "S infiltration min [m²]", "Q ajutage min [l/s]"]]
    systeme = dossier.systeme
    if systeme is None:
        return lignes
    for fiche in dossier.fiches:
        o = fiche.ouvrage
        aval = systeme.aval(o.id)
        res = fiche.resultat
        lignes.append([
            o.nom,
            aval.nom if aval is not None else "exutoire",
            ("milieu naturel" if o.surverse_vers_milieu_naturel or aval is None
             else f"vers {aval.nom}"),
            f"{fiche.aire_ponderee_propre_m2:.0f}",
            f"{fiche.aire_ponderee_amont_m2:.0f}",
            f"{fiche.volume_minimal_m3:.1f}" if fiche.minimum_defini else "—",
            f"{fiche.volume_encode_m3:.1f}",
            res.duree_critique_hm,
            res.temps_vidange_hm if res.temps_vidange_h != float("inf") else "-",
            _minimum(res.surface_infiltration_min_m2, 1),
            _minimum(res.debit_ajutage_min_ls, 3),
        ])
    return lignes


def synthese_simulation_systeme(dossier: Dossier) -> List[List[str]]:
    """Tableau de la simulation d'ensemble (entête + lignes)."""
    lignes = [["Bassin d'orage", "Pointe [m³]", "Capacité [m³]", "Remplissage [%]",
               "Débordement [m³]", "Apport amont [m³]", "Vidange", "Statut"]]
    sim = dossier.simulation_systeme
    if sim is None:
        return lignes
    for ouvrage, res in sim.resultats:
        lignes.append([
            ouvrage.nom,
            f"{res.volume_max_m3:.1f}",
            f"{res.volume_capacite_m3:.1f}",
            res.taux_remplissage_texte,
            f"{res.volume_debordement_m3:.2f}",
            f"{res.volume_amont_m3:.1f}",
            res.temps_vidange_h_texte,
            res.statut,
        ])
    return lignes
