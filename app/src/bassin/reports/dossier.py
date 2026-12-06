"""Assemblage du dossier de calcul commun aux trois formats de rapport."""

from __future__ import annotations

import datetime as _dt
from dataclasses import dataclass, field
from typing import Dict, List, Optional, Tuple

from ..core import concentration, hydro, orifice, rainfall, simulation
from ..core.model import (
    LIBELLES_SCENARIOS,
    Projet,
    SCENARIO_DISPERSION,
    SCENARIO_MIXTE,
    SCENARIO_SEUIL,
    SCENARIO_TEMPORISATION,
)
from ..core.hydro import formater_duree
from ..formats import nombre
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
    #: Version 4 : « dimensionnement » (ouvrages minimaux) ou « simulation »
    #: (système encodé) ; vide pour un dossier construit hors module.
    module: str = ""

    #: Rubriques de dimensionnement, sans objet dans un dossier de simulation.
    RUBRIQUES_DIMENSIONNEMENT = ("scenarios", "ajutage")

    @property
    def titre_document(self) -> str:
        if self.module == "simulation":
            return ("Simulation d'un réseau de bassins d'orage" if self.reseau_multiple
                    else "Simulation d'un bassin d'orage")
        return ("Dimensionnement d'un réseau de bassins d'orage" if self.reseau_multiple
                else "Dimensionnement d'un bassin d'orage")

    @property
    def titre_verification(self) -> str:
        if self.module == "dimensionnement":
            return ("Comportement de l'ouvrage existant figé"
                    if getattr(getattr(self.fiche, "ouvrage", None), "existant", False)
                    else "Vérification de l'ouvrage minimal")
        if self.module == "simulation":
            return "Simulation de l'ouvrage"
        return "Vérification de l'ouvrage encodé"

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
        plan = plan if plan is not None else mod_rapport.plan_par_defaut()
        if self.module:
            import copy
            plan = copy.deepcopy(plan)
            for rubrique in plan.rubriques:
                # Un dossier de simulation ne compare pas de scénarios et ne
                # dimensionne pas d'ajutage : ces rubriques n'y ont pas d'objet.
                if self.module == "simulation" and rubrique.cle in self.RUBRIQUES_DIMENSIONNEMENT:
                    rubrique.active = False
                # Un ouvrage existant figé n'est pas dimensionné : ni scénarios ni
                # ajutage à calculer pour lui (le chapitre disait « l'ouvrage
                # projeté (encodé) n'est pas l'ouvrage minimal de ce scénario »).
                if (self.module == "dimensionnement"
                        and getattr(self.ouvrage_courant, "existant", False)
                        and rubrique.cle in self.RUBRIQUES_DIMENSIONNEMENT):
                    rubrique.active = False
                # « Ouvrage encodé » n'a de sens qu'en simulation ; dans un
                # dossier de dimensionnement, c'est l'ouvrage minimal (ou
                # l'existant figé) que la simulation vérifie.
                if rubrique.cle == "verification" and not rubrique.titre:
                    rubrique.titre = ("Vérification par simulation"
                                      if self.module == "dimensionnement"
                                      else "Simulation de l'ouvrage")
        return plan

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
            sous.module = self.module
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
        from ..core import hydrogrammes as hg

        pts = charts.couper([charts.Serie("v", hg.courbe_volume(sim), charts.BLEU)],
                            charts.fenetre_simulation(sim))[0].points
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
            series=charts.couper(charts.series_debits(sim, unites=True),
                                 charts.fenetre_simulation(sim)),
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


_STATUTS_CONCLUSION = {
    "OK": "l'ouvrage encaisse l'averse avec la réserve voulue",
    "LIMITE": "l'ouvrage encaisse l'averse, mais avec moins de 5 % de réserve",
    "DEBORDEMENT": "l'ouvrage DÉBORDE",
    "NON CONFORME": "l'ouvrage ne se vide pas dans le délai imposé (NON CONFORME)",
}


def phrases_ouvrage_projete(dossier: "Dossier") -> List[str]:
    """Ce que la conclusion dit de l'ouvrage **tel qu'il est encodé**.

    Le volume de dimensionnement porte sur un scénario ; l'ouvrage projeté peut
    en différer (volume encodé, volume sous l'axe de l'ajutage, K propre au
    fond). La conclusion n'en disait rien : un lecteur pressé n'apprenait ni
    son remplissage, ni sa vidange, ni la récurrence qu'il encaisse.
    """
    sim, b = dossier.simulation, dossier.projet.bassin
    if sim is None or b.volume_total_m3 <= 0:
        return []
    mort = (f", dont {nombre(b.volume_sous_ajutage_m3, 1)} m³ sous l'axe de l'ajutage"
            if b.volume_sous_ajutage_m3 > 0 and b.debit_ajutage_ls > 0 else "")
    nom = "Ouvrage projeté"
    if dossier.module == "simulation":
        nom = "Ouvrage simulé"
    elif dossier.module == "dimensionnement":
        nom = ("Ouvrage existant figé" if getattr(dossier.ouvrage_courant, "existant", False)
               else "Ouvrage minimal")
    phrase = (f"{nom} : {nombre(b.volume_total_m3, 1)} m³{mort}. À son averse "
              f"critique ({nombre(sim.hauteur_pluie_mm, 1)} mm en "
              f"{formater_duree(sim.duree_pluie_min)}, T = {sim.periode_retour} ans), "
              f"il se remplit à {sim.taux_remplissage_texte} % "
              f"({nombre(sim.volume_max_m3, 1)} m³)")
    if sim.debordement:
        phrase += f" et déborde de {nombre(sim.volume_debordement_m3, 1)} m³"
    phrase += (f" ; vidange : {sim.temps_vidange_h_texte}"
               + (f" ({sim.debut_vidange_texte})" if sim.debut_vidange_texte else "")
               + f" — {_STATUTS_CONCLUSION.get(sim.statut, sim.statut)}.")
    phrases = [phrase]
    if sim.note_volume_mort:
        phrases.append(sim.note_volume_mort)
    if dossier.table is not None:
        rp = dossier.table.periode_retour_max_acceptee()
        phrases.append(
            f"Table QDF : récurrence la plus élevée encaissée sans débordement, toutes durées "
            f"de pluie confondues : T = {rp} ans." if rp is not None else
            "Table QDF : aucune des récurrences testées n'est encaissée sans débordement "
            "pour toutes les durées de pluie.")
    return phrases


#: Statut d'un ouvrage projeté, tel que l'écrit la conclusion.
_STATUTS_FICHE = {"OK": "suffisant", "LIMITE": "suffisant, réserve inférieure à 5 %",
                  "DEBORDEMENT": "INSUFFISANT (débordement)",
                  "NON CONFORME": "vidange trop longue (NON CONFORME)"}


def etat_ouvrage_encode(fiche) -> str:
    """« ; ouvrage projeté 210,0 m³ pour 120,6 m³ requis : suffisant » — ou ``""``.

    C'est la vérification de l'ouvrage projeté (simulation), à distinguer du
    volume minimal du dimensionnement qui la précède dans la même phrase."""
    if fiche is None or fiche.volume_encode_m3 <= 0 or not fiche.minimum_defini:
        return ""
    return (f" ; ouvrage {'existant' if fiche.ouvrage.existant else 'projeté'} "
            f"{nombre(fiche.volume_encode_m3, 1)} m³ pour "
            f"{nombre(fiche.volume_requis_projete_m3, 1)} m³ requis : "
            f"{_STATUTS_FICHE.get(fiche.statut, fiche.statut)}")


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
    "l'intégration de cet hydrogramme, ajouté au ruissellement des autres bassins versants. "
    "Le ruissellement d'un bassin versant étendu arrive encore après la pluie, jusqu'à "
    "r + D + t_c : le temps de vidange de l'ouvrage se compte donc à partir de la fin de "
    "l'arrivée de ce ruissellement, D + max(r + t_c) sur les bassins versants raccordés, et "
    "non de la fin de la pluie.")


def notations_grands_bassins() -> List[str]:
    """Ce que désigne chaque terme de la méthode, une ligne par terme."""
    return [f"{symbole} : {sens}" for symbole, sens in concentration.notations()]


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


#: Marque de la ligne de la pluie la plus défavorable dans le tableau des débits.
MARQUE_POINTE = "pointe max"


@dataclass
class PointeVersant:
    """Pointe propre d'un bassin versant, et sa part dans la pointe à l'exutoire."""

    nom: str
    #: Plus fort débit que ce bassin versant envoie, toutes pluies confondues [l/s].
    debit_max_ls: float
    #: Pluie qui produit ce débit [min] et sa hauteur [mm].
    duree_min: float
    hauteur_mm: float
    #: Pluie la plus courte du GTI : le débit croît encore quand la pluie raccourcit.
    a_la_borne: bool
    #: Débit envoyé à l'instant de la pointe à l'exutoire [l/s].
    debit_a_la_pointe_ls: float


@dataclass
class PointeExutoire:
    """Projet sans bassin d'orage : la pluie qui donne le plus fort débit à
    l'exutoire, ce débit, l'instant où il passe et la part de chaque bassin
    versant."""

    debit_ls: float
    duree_min: float
    hauteur_mm: float
    #: Instant de la pointe, depuis le début de la pluie [min].
    instant_min: float
    #: Volume ruisselé par cette pluie [m³].
    volume_m3: float
    a_la_borne: bool
    versants: List[PointeVersant] = field(default_factory=list)

    @property
    def intensite_mmh(self) -> float:
        return self.hauteur_mm / self.duree_min * 60.0 if self.duree_min > 0 else 0.0

    @property
    def intensite_ls_ha(self) -> float:
        """1 mm/h sur un hectare : 10 m³ par heure, soit 10 000 / 3600 l/s."""
        return self.intensite_mmh * 10000.0 / 3600.0

    @property
    def libelle_duree(self) -> str:
        from ..core import hydrogrammes as hg

        return hg.libelle_duree_precise(self.duree_min)


def pointe_sans_ouvrage(dossier: "Dossier") -> Optional[PointeExutoire]:
    """Pluie la plus défavorable pour l'exutoire d'un projet sans bassin d'orage.

    Même recherche que l'écran de synthèse (:func:`hydrogrammes.pointe_exutoire`) :
    toutes les pluies de 10 min et plus, la pointe de chacune lue sur la somme
    exacte des hydrogrammes des bassins versants. La part de chaque bassin
    versant est lue sur ces mêmes hydrogrammes, à l'instant de la pointe : leur
    somme redonne la pointe. Calculée une fois par dossier.
    """
    from ..core import hydrogrammes as hg
    from ..core import reseau

    deja = dossier.__dict__.get("_pointe_exutoire")
    if deja is not None:
        return deja
    systeme = dossier.systeme
    versants = systeme.versants_a_l_exutoire() if systeme is not None else []
    if not versants:
        return None
    debit, duree = hg.pointe_exutoire(systeme)
    src = rainfall.SourcePluie(systeme.commune_ins, systeme.periode_retour, systeme.source_pluie)
    hauteur = src.hauteur(duree)
    courbes = [reseau.courbe_versant(bv, hauteur, duree, 24) for bv in versants]
    somme = hg._somme_exacte(courbes, [])
    rang = max(range(len(somme)), key=lambda i: somme[i][1])
    instant = somme[rang][0]
    # Une marche verticale porte deux points au même instant : la pointe est
    # l'un des deux, et chaque composante se lit du même côté.
    cote = 0 if rang + 1 < len(somme) and abs(somme[rang + 1][0] - instant) <= 1e-9 else (
        1 if rang > 0 and abs(somme[rang - 1][0] - instant) <= 1e-9 else 0)
    parts = [hg._lire(c, instant)[cote] for c in courbes]
    pointes = []
    for bv, part in zip(versants, parts):
        propre = hg.pointe_versant(systeme, bv.id)
        if propre is not None:
            q, d, h, borne = propre.debit_ls, propre.duree_min, propre.hauteur_mm, propre.a_la_borne
        else:
            q, d = hg.pointe_des_versants(systeme, [bv])
            h, borne = src.hauteur(d), d <= hg.DUREE_POINTE_MIN + 1e-9
        pointes.append(PointeVersant(bv.nom, q, d, h, borne, part))
    sortie = PointeExutoire(
        debit_ls=debit, duree_min=duree, hauteur_mm=hauteur, instant_min=instant,
        volume_m3=reseau.debit_a_l_exutoire_ls(systeme, hauteur, duree).volume_m3,
        a_la_borne=duree <= hg.DUREE_POINTE_MIN + 1e-9, versants=pointes)
    dossier.__dict__["_pointe_exutoire"] = sortie
    return sortie


def texte_pointe_exutoire(p: PointeExutoire) -> str:
    """La phrase du résultat, telle que l'encadré des rapports la donne."""
    from ..formats import nombre

    return (f"Débit de pointe maximal à l'exutoire : {nombre(p.debit_ls, 1)} l/s, pour une "
            f"pluie de {p.libelle_duree} (h = {nombre(p.hauteur_mm, 1)} mm, i = "
            f"{nombre(p.intensite_mmh, 1)} mm/h, soit {nombre(p.intensite_ls_ha, 1)} l/s/ha), "
            f"atteint {_apres(p.instant_min)} après le début de la pluie.")


def _apres(minutes: float) -> str:
    from ..core import hydrogrammes as hg

    return hg.libelle_duree_precise(minutes)


def methode_pointe_exutoire(p: PointeExutoire) -> List[str]:
    """Comment la pluie a été trouvée, et ce qu'il faut en savoir."""
    from ..formats import nombre

    textes = [
        "Toutes les pluies de projet de 10 min et plus ont été examinées (pas de 0,5 min, "
        "affiné au dixième de minute autour du maximum) ; pour chacune, la pointe est lue sur "
        "la somme des hydrogrammes des bassins versants, décalages compris : leurs pointes ne "
        "coïncident pas forcément, et la pluie la plus défavorable pour l'exutoire n'est pas "
        "nécessairement celle de chaque bassin versant. Volume ruisselé par cette pluie : "
        f"{nombre(p.volume_m3, 1)} m³."]
    if p.a_la_borne:
        textes.append(
            "La pointe croît encore quand la pluie raccourcit (bassins versants sans temps de "
            "concentration) : elle est donnée pour la plus courte pluie des tableaux du GTI, "
            "10 min. Un temps de concentration encodé situerait la pluie la plus défavorable.")
    return textes


def pointes_versants_sans_ouvrage(dossier: "Dossier") -> List[List[str]]:
    """Pointe propre de chaque bassin versant, et sa part dans la pointe à l'exutoire."""
    p = pointe_sans_ouvrage(dossier)
    lignes = [["Bassin versant", "Pluie la plus défavorable pour lui", "Pluie [mm]",
               "Q max propre [l/s]", f"Débit lors de la pointe à l'exutoire [l/s]"]]
    if p is None:
        return lignes
    for v in p.versants:
        duree = _libelle(v.duree_min) + (" *" if v.a_la_borne else "")
        lignes.append([v.nom, duree, f"{v.hauteur_mm:.1f}", f"{v.debit_max_ls:.1f}",
                       f"{v.debit_a_la_pointe_ls:.1f}"])
    lignes.append(["Exutoire", _libelle(p.duree_min) + (" *" if p.a_la_borne else ""),
                   f"{p.hauteur_mm:.1f}", f"{p.debit_ls:.1f}",
                   f"{sum(v.debit_a_la_pointe_ls for v in p.versants):.1f}"])
    return lignes


#: Note des pointes données pour la plus courte pluie du GTI.
NOTE_BORNE = ("* Sans temps de concentration, le débit croît quand la pluie raccourcit : la "
              "pointe est donnée pour la plus courte pluie des tableaux du GTI (10 min).")


def note_pointes_versants(dossier: "Dossier") -> str:
    p = pointe_sans_ouvrage(dossier)
    if p is None or not (p.a_la_borne or any(v.a_la_borne for v in p.versants)):
        return ""
    return NOTE_BORNE


def _libelle(minutes: float) -> str:
    from ..core import hydrogrammes as hg

    return hg.libelle_duree_precise(minutes)


def debits_sans_ouvrage(dossier: "Dossier") -> List[List[str]]:
    """Débits de pointe de chaque bassin versant et à l'exutoire, durée par durée.

    La pluie la plus défavorable pour l'exutoire s'insère à son rang, marquée
    « pointe max » (voir :func:`rang_pointe`) ; si elle tombe sur une durée du
    tableau, c'est cette ligne qui est marquée."""
    from ..core import hydrogrammes as hg

    systeme = dossier.systeme
    versants = systeme.versants_a_l_exutoire()
    lignes = [["Durée de pluie", "Pluie [mm]"]
              + [f"{bv.nom} : Q max [l/s]" for bv in versants]
              + ["Exutoire : Q max [l/s]", "Exutoire : volume [m³]"]]
    p = pointe_sans_ouvrage(dossier)
    critique = round(p.duree_min, 1) if p is not None else None
    durees = sorted({float(d) for d in DUREES_SANS_OUVRAGE} | ({critique} if critique else set()))
    for d in durees:
        ex = hg.exutoire(systeme, [d])
        c = ex.courbes[hg.DEBIT][0]
        pointes = [hg.versant(systeme, bv.id, [d]).courbes[hg.DEBIT][0].maximum
                   for bv in versants]
        maximum = c.maximum
        libelle = hg.libelle_duree_precise(d)
        if critique is not None and abs(d - critique) < 1e-9:
            libelle += f" · {MARQUE_POINTE}"
            maximum = p.debit_ls        # la pointe exacte, celle de l'encadré
        lignes.append([libelle, f"{c.hauteur_mm:.1f}"]
                      + [f"{q:.1f}" for q in pointes]
                      + [f"{maximum:.1f}", f"{ex.volumes_m3.get(d, 0.0):.1f}"])
    return lignes


def rang_pointe(lignes: List[List[str]]) -> Optional[int]:
    """Rang de la ligne marquée « pointe max » dans le tableau des débits."""
    return next((i for i, l in enumerate(lignes) if i and MARQUE_POINTE in str(l[0])), None)


def graphique_exutoire(dossier: "Dossier") -> charts.Graphique:
    """Hydrogrammes à l'exutoire pour quelques durées de pluie, la plus
    défavorable en tête, en rouge."""
    from ..core import hydrogrammes as hg

    couleurs = (charts.BLEU, charts.ORANGE, charts.VERT, charts.VIOLET)
    p = pointe_sans_ouvrage(dossier)
    durees = [float(d) for d in DUREES_TRACEES_SANS_OUVRAGE
              if p is None or abs(d - p.duree_min) > 1e-9]
    if p is not None:
        durees.insert(0, round(p.duree_min, 1))
    ex = hg.exutoire(dossier.systeme, durees)
    series = []
    for i, c in enumerate(ex.courbes[hg.DEBIT]):
        nom = f"{hg.libelle_duree_precise(c.duree_min)} · {c.hauteur_mm:.1f} mm".replace(".", ",")
        if p is not None and i == 0:
            series.append(charts.Serie(f"{nom} · {MARQUE_POINTE}", c.points, charts.ROUGE,
                                       epaisseur=3))
        else:
            series.append(charts.Serie(nom, c.points, couleurs[(i - (p is not None)) % 4]))
    return charts.Graphique(titre="Débit à l'exutoire selon la durée de pluie",
                            axe_x="Temps [min]", axe_y="Débit [l/s]", series=series)


def graphique_pointe_exutoire(dossier: "Dossier") -> Optional[charts.Graphique]:
    """Pour la pluie la plus défavorable : débit de chaque bassin versant et
    leur somme à l'exutoire — comment les pointes se composent."""
    from ..core import hydrogrammes as hg
    from ..core import reseau

    p = pointe_sans_ouvrage(dossier)
    if p is None:
        return None
    versants = dossier.systeme.versants_a_l_exutoire()
    couleurs = (charts.BLEU, charts.VERT, charts.ORANGE, charts.VIOLET, charts.GRIS)
    courbes = [reseau.courbe_versant(bv, p.hauteur_mm, p.duree_min) for bv in versants]
    series = [charts.Serie(bv.nom, c, couleurs[i % len(couleurs)])
              for i, (bv, c) in enumerate(zip(versants, courbes))]
    series.append(charts.Serie("Exutoire", hg._alleger(hg._somme_exacte(courbes, []), 0.001),
                               charts.ROUGE, epaisseur=3))
    return charts.Graphique(
        titre=f"Pluie la plus défavorable ({p.libelle_duree} · "
              f"{p.hauteur_mm:.1f} mm)".replace(".", ","),
        axe_x="Temps [min]", axe_y="Débit [l/s]", series=series,
        reperes=[charts.Repere(p.instant_min, f"pointe {p.debit_ls:.1f} l/s".replace(".", ","),
                               charts.ROUGE, vertical=True)])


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


#: Statut de l'ouvrage projeté, tel que l'écrivent les tableaux du dossier.
LIBELLES_STATUT = {"OK": "OK", "LIMITE": "Limite", "DEBORDEMENT": "Débordement",
                   "NON CONFORME": "Non conforme", "NON ENCODE": "Non encodé"}

#: Ce que distinguent les colonnes du tableau de synthèse du réseau.
LEGENDE_SYNTHESE_RESEAU = (
    "Dimensionnement (ouvrage minimal du scénario de chaque ouvrage) : V minimal, pluie "
    "critique, vidange et minima. Ouvrage projeté (tel qu'il est encodé, simulé sous sa "
    "propre averse critique) : V encodé, V requis et statut.")


def synthese_reseau(dossier: Dossier) -> List[List[str]]:
    """Tableau du dimensionnement ouvrage par ouvrage (entête + lignes)."""
    if dossier.systeme is not None and dossier.module == "dimensionnement":
        return _synthese_dimensionnement(dossier)
    if dossier.systeme is not None and dossier.module == "simulation":
        return _synthese_simulation(dossier)
    lignes = [["Bassin d'orage", "Se déverse vers", "S active propre [m²]",
               "S active amont [m²]", "V minimal [m³]", "Pluie critique", "Vidange",
               "S infiltration min [m²]", "Q ajutage min [l/s]", "V encodé [m³]",
               "V requis [m³]", "Statut"]]
    systeme = dossier.systeme
    if systeme is None:
        return lignes
    for fiche in dossier.fiches:
        o = fiche.ouvrage
        aval = systeme.aval(o.id)
        res = fiche.resultat
        vers = aval.nom if aval is not None else "exutoire"
        if aval is not None and o.surverse_vers_milieu_naturel:
            vers += " (surverse : milieu naturel)"
        lignes.append([
            o.nom + (" (existant)" if o.existant else ""),
            vers,
            f"{fiche.aire_ponderee_propre_m2:.0f}",
            f"{fiche.aire_ponderee_amont_m2:.0f}",
            f"{fiche.volume_minimal_m3:.1f}" if fiche.minimum_defini else "—",
            res.duree_critique_hm,
            res.temps_vidange_hm if res.temps_vidange_h != float("inf") else "-",
            _minimum(res.surface_infiltration_min_m2, 1),
            _minimum(res.debit_ajutage_min_ls, 3),
            f"{fiche.volume_encode_m3:.1f}",
            f"{fiche.volume_requis_projete_m3:.1f}" if fiche.minimum_defini else "—",
            LIBELLES_STATUT.get(fiche.statut, fiche.statut),
        ])
    return lignes


#: Ce que distinguent les colonnes du tableau, dossier de dimensionnement (v4).
LEGENDE_SYNTHESE_DIMENSIONNEMENT = (
    "V minimal : volume de l'ouvrage minimal du scénario de chaque ouvrage, calculé de "
    "l'amont vers l'aval. Un ouvrage existant figé est pris tel quel : son volume réel est "
    "simulé sous sa propre averse critique, et ce qu'il restitue (ajutage et surverse) "
    "alimente l'ouvrage aval.")

#: Ce que distinguent les colonnes du tableau, dossier de simulation (v4).
LEGENDE_SYNTHESE_SIMULATION = (
    "Chaque ouvrage est simulé tel qu'il est encodé, sous sa propre averse critique. "
    "V requis : volume que demande l'ouvrage à cette averse, sans limite de capacité. "
    "Statut : OK, Limite (réserve inférieure à 5 %), Débordement, Non conforme (vidange "
    "trop longue).")


def titre_synthese_reseau(dossier: Dossier) -> str:
    """Intertitre du tableau ouvrage par ouvrage, selon le module."""
    return ("Simulation de chaque bassin d'orage" if dossier.module == "simulation"
            else "Dimensionnement de chaque bassin d'orage")


def intro_synthese_reseau(dossier: Dossier) -> str:
    """Phrase qui précède le tableau ouvrage par ouvrage, selon le module."""
    if dossier.module == "dimensionnement":
        return ("Chaque ouvrage est dimensionné sur ses propres bassins versants et sur ce que "
                "lui restituent les ouvrages amont : ouvrages minimaux, ou ouvrages existants "
                "figés pris tels qu'ils sont. Un existant figé trop petit surverse : son "
                "trop-plein arrive sans laminage et gonfle le volume à prévoir en aval.")
    if dossier.module == "simulation":
        return ("Chaque ouvrage est simulé tel qu'il est encodé, sur ses propres bassins "
                "versants et sur ce que lui restituent les ouvrages amont encodés (ajutage et "
                "surverse). Aucun volume n'est ici dimensionné : le tableau dit si le système "
                "tel qu'il est conçu encaisse la pluie de projet.")
    return ("Chaque ouvrage est dimensionné sur ses propres bassins versants et sur ce que "
            "lui restituent les ouvrages amont, tels qu'ils sont encodés. Un ouvrage amont "
            "sous-dimensionné surverse : son trop-plein arrive sans laminage et gonfle le "
            "volume à prévoir en aval.")


def legende_synthese_reseau(dossier: Dossier) -> str:
    return {"dimensionnement": LEGENDE_SYNTHESE_DIMENSIONNEMENT,
            "simulation": LEGENDE_SYNTHESE_SIMULATION}.get(dossier.module,
                                                         LEGENDE_SYNTHESE_RESEAU)


def notes_synthese_reseau(dossier: Dossier) -> List[str]:
    """Notes sous le tableau : l'écart entre ouvrage projeté et ouvrage minimal
    n'a de sens que dans un dossier qui montre les deux (hors module)."""
    if dossier.module:
        return []
    return [f"{f.nom} — {f.note_ouvrage_projete}" for f in dossier.fiches
            if f.note_ouvrage_projete]


def ligne_en_alerte(dossier: Dossier, fiche) -> bool:
    """Ligne du tableau à surligner en rouge."""
    if dossier.module == "dimensionnement":
        if fiche.ouvrage.existant:
            return fiche.simulation is not None and fiche.simulation.debordement
        return fiche.minimum_defini and not fiche.resultat.conforme
    return not fiche.suffisant and fiche.volume_encode_m3 > 0


def _vers(systeme, o) -> str:
    aval = systeme.aval(o.id)
    vers = aval.nom if aval is not None else "exutoire"
    if aval is not None and o.surverse_vers_milieu_naturel:
        vers += " (surverse : milieu naturel)"
    return vers


def _synthese_dimensionnement(dossier: Dossier) -> List[List[str]]:
    lignes = [["Bassin d'orage", "Se déverse vers", "S active propre [m²]",
               "S active amont [m²]", "Rôle", "V minimal [m³]", "Pluie critique", "Vidange",
               "S infiltration min [m²]", "Q ajutage min [l/s]"]]
    systeme = dossier.systeme
    for fiche in dossier.fiches:
        o, res = fiche.ouvrage, fiche.resultat
        debut = [o.nom, _vers(systeme, o), f"{fiche.aire_ponderee_propre_m2:.0f}",
                 f"{fiche.aire_ponderee_amont_m2:.0f}"]
        if o.existant:
            sim = fiche.simulation
            lignes.append(debut + [
                "existant figé", f"{o.etude.bassin.volume_total_m3:.1f} (réel)",
                formater_duree(sim.duree_pluie_min) if sim is not None else "—",
                sim.temps_vidange_h_texte if sim is not None else "—",
                "—", "—"])
            continue
        lignes.append(debut + [
            LIBELLES_SCENARIOS[o.scenario].split(" (")[0],
            fiche.volume_minimal_texte,
            res.duree_critique_hm if fiche.minimum_defini else "—",
            res.temps_vidange_hm if res.temps_vidange_h != float("inf") else "-",
            _minimum(res.surface_infiltration_min_m2, 1),
            _minimum(res.debit_ajutage_min_ls, 3)])
    return lignes


def _synthese_simulation(dossier: Dossier) -> List[List[str]]:
    lignes = [["Bassin d'orage", "Se déverse vers", "S active propre [m²]",
               "S active amont [m²]", "V encodé [m³]", "V requis [m³]", "Pluie critique",
               "Remplissage [%]", "Débordement [m³]", "Vidange", "Statut"]]
    systeme = dossier.systeme
    for fiche in dossier.fiches:
        o, sim = fiche.ouvrage, fiche.simulation
        lignes.append([
            o.nom + (" (existant)" if o.existant else ""), _vers(systeme, o),
            f"{fiche.aire_ponderee_propre_m2:.0f}", f"{fiche.aire_ponderee_amont_m2:.0f}",
            f"{fiche.volume_encode_m3:.1f}",
            f"{fiche.volume_requis_ouvrage_m3:.1f}"
            if fiche.volume_requis_ouvrage_m3 is not None else "—",
            formater_duree(sim.duree_pluie_min) if sim is not None else "—",
            sim.taux_remplissage_texte if sim is not None else "—",
            f"{sim.volume_debordement_m3:.1f}" if sim is not None else "—",
            sim.temps_vidange_h_texte if sim is not None else "—",
            LIBELLES_STATUT.get(fiche.statut, fiche.statut)])
    return lignes


def bandeau_reseau(dossier: Dossier) -> Tuple[str, bool]:
    """Encadré d'en-tête d'un dossier de réseau : (texte, tout va bien)."""
    fiches = dossier.fiches
    from ..core import reseau as reseau_mod

    if dossier.module == "simulation":
        avec_sim = [f for f in fiches if f.simulation is not None]
        suffisants = [f for f in fiches if f.suffisant]
        plus_longue = max(avec_sim, key=lambda f: f.simulation.temps_vidange_h, default=None)
        texte = (f"Volume encodé total : {sum(f.volume_encode_m3 for f in fiches):.1f} m³"
                 f"    |    Ouvrages suffisants : {len(suffisants)} sur {len(fiches)}")
        if plus_longue is not None:
            texte += (f"    |    Vidange la plus longue : "
                      f"{plus_longue.simulation.temps_vidange_h_texte}")
        return texte, len(suffisants) == len(fiches)
    if dossier.module == "dimensionnement":
        a_dim = [f for f in fiches if not f.ouvrage.existant]
        figes = [f for f in fiches if f.ouvrage.existant]
        definis = [f for f in a_dim if f.minimum_defini]
        texte = ("Volume minimal cumulé : " + reseau_mod.volume_minimal_cumule_texte(a_dim)
                 if a_dim else "Aucun ouvrage à dimensionner")
        if definis:
            plus_longue = max(definis, key=lambda f: f.resultat.temps_vidange_h)
            texte += (f"    |    Vidange la plus longue des ouvrages minimaux : "
                      f"{plus_longue.resultat.temps_vidange_hm}")
        if figes:
            texte += (f"    |    Existant(s) figé(s) : {len(figes)} "
                      f"({sum(f.ouvrage.etude.bassin.volume_total_m3 for f in figes):.1f} m³)")
        ok = (len(definis) == len(a_dim) and all(f.resultat.conforme for f in definis)
              and not any(ligne_en_alerte(dossier, f) for f in figes))
        return texte, ok
    encode_total = sum(f.volume_encode_m3 for f in fiches)
    plus_longue = max(fiches, key=lambda f: f.resultat.temps_vidange_h)
    return (f"Volume minimal cumulé : {reseau_mod.volume_minimal_cumule_texte(fiches)}"
            "    |    "
            f"Volume encodé : {encode_total:.1f} m³    |    "
            f"Vidange la plus longue des ouvrages minimaux : "
            f"{plus_longue.resultat.temps_vidange_hm}",
            all(f.resultat.conforme for f in fiches))


def bandeau_ouvrage(dossier: Dossier) -> Tuple[str, bool]:
    """Encadré d'en-tête d'un dossier à un seul ouvrage : (texte, tout va bien)."""
    res = dossier.resultat_principal
    if dossier.module == "simulation":
        sim, b = dossier.simulation, dossier.projet.bassin
        if sim is None:
            return (f"Ouvrage simulé : {b.volume_total_m3:.1f} m³    |    non simulé "
                    "(aucun apport ou ouvrage incomplet)", False)
        return (f"Ouvrage simulé : {b.volume_total_m3:.1f} m³    |    "
                f"Remplissage à l'averse critique ({formater_duree(sim.duree_pluie_min)}) : "
                f"{sim.taux_remplissage_texte} %    |    Vidange : {sim.temps_vidange_h_texte}",
                sim.statut in ("OK", "LIMITE"))
    if dossier.module == "dimensionnement" and dossier.ouvrage_courant is not None \
            and dossier.ouvrage_courant.existant:
        sim, b = dossier.simulation, dossier.projet.bassin
        texte = f"Ouvrage existant figé : {b.volume_total_m3:.1f} m³"
        if sim is not None:
            texte += (f"    |    Remplissage à l'averse critique : {sim.taux_remplissage_texte} %"
                      f"    |    Vidange : {sim.temps_vidange_h_texte}")
        return texte, sim is None or not sim.debordement
    return (f"Volume minimal (dimensionnement) : {res.volume_m3:.1f} m³    |    "
            f"Durée de pluie critique : {res.duree_critique_hm}    |    "
            f"{res.libelle_vidange} de l'ouvrage minimal : {res.temps_vidange_hm}",
            res.conforme)


def lignes_pluie_critique(dossier: Dossier) -> Optional[List[str]]:
    """Dossier de simulation : la pluie critique est celle de la simulation, pas
    celle d'un dimensionnement. ``None`` : garder les lignes habituelles."""
    if dossier.module != "simulation":
        return None
    sys_sim = dossier.simulation_systeme
    if sys_sim is not None and dossier.reseau_multiple:
        return [f"Pluie la plus défavorable du système simulé : {sys_sim.hauteur_mm:.1f} mm "
                f"en {formater_duree(sys_sim.duree_min)} (T = {sys_sim.periode_retour} ans)."]
    sim = dossier.simulation
    if sim is None:
        return []
    return [f"Pluie critique de l'ouvrage simulé : {sim.hauteur_pluie_mm:.1f} mm en "
            f"{formater_duree(sim.duree_pluie_min)} (T = {sim.periode_retour} ans)."]


def conclusion_reseau(dossier: Dossier, chapitres) -> List[Tuple[str, bool]]:
    """Puces de la conclusion d'un dossier de réseau : (texte, sous-ligne)."""
    from ..core import reseau as reseau_mod

    fiches = {f.ouvrage.id: f for f in dossier.fiches}
    sortie: List[Tuple[str, bool]] = []
    if dossier.module == "simulation":
        suffisants = [f for f in dossier.fiches if f.suffisant]
        sortie.append((f"Volume de temporisation encodé : "
                       f"{sum(f.volume_encode_m3 for f in dossier.fiches):.1f} m³ ; "
                       f"{len(suffisants)} ouvrage(s) suffisant(s) sur {len(dossier.fiches)}.",
                       False))
        for sous in chapitres:
            fiche = fiches.get(sous.ouvrage_courant.id)
            if fiche is None:
                continue
            sim = fiche.simulation
            if sim is None:
                sortie.append((f"{fiche.nom} : ouvrage encodé {fiche.volume_encode_m3:.1f} m³, "
                               "non simulé (aucun apport ou ouvrage incomplet).", False))
                continue
            requis = (f" pour {fiche.volume_requis_ouvrage_m3:.1f} m³ requis"
                      if fiche.volume_requis_ouvrage_m3 is not None else "")
            texte = (f"{fiche.nom} : ouvrage encodé {fiche.volume_encode_m3:.1f} m³{requis} à "
                     f"son averse critique ({sim.hauteur_pluie_mm:.1f} mm en "
                     f"{formater_duree(sim.duree_pluie_min)}) : remplissage "
                     f"{sim.taux_remplissage_texte} %")
            if sim.debordement:
                texte += f", débordement {sim.volume_debordement_m3:.1f} m³"
            texte += (f", vidange {sim.temps_vidange_h_texte} — "
                      f"{_STATUTS_FICHE.get(fiche.statut, fiche.statut)}.")
            sortie.append((texte, False))
        return sortie
    if dossier.module == "dimensionnement":
        a_dim = [f for f in dossier.fiches if not f.ouvrage.existant]
        if a_dim:
            sortie.append((f"Volume de temporisation minimal cumulé des ouvrages à "
                           f"dimensionner : {reseau_mod.volume_minimal_cumule_texte(a_dim)}.",
                           False))
    else:
        encode = sum(f.volume_encode_m3 for f in dossier.fiches)
        sortie.append((f"Volume de temporisation minimal cumulé : "
                       f"{reseau_mod.volume_minimal_cumule_texte(dossier.fiches)} "
                       f"(encodé : {encode:.1f} m³).", False))
    for sous in chapitres:
        fiche = fiches.get(sous.ouvrage_courant.id)
        if dossier.module == "dimensionnement" and fiche is not None and fiche.ouvrage.existant:
            sim = fiche.simulation
            etat = ("non simulé" if sim is None else
                    f"déborde de {sim.volume_debordement_m3:.1f} m³ vers l'aval"
                    if sim.debordement else
                    f"remplissage {sim.taux_remplissage_texte} % à son averse critique, "
                    f"vidange {sim.temps_vidange_h_texte}")
            sortie.append((f"{fiche.nom} : ouvrage existant figé, "
                           f"{fiche.ouvrage.etude.bassin.volume_total_m3:.1f} m³ pris tels "
                           f"quels ({etat}).", False))
            continue
        r = sous.resultat_principal
        suite = "" if dossier.module else etat_ouvrage_encode(fiche)
        sortie.append((f"{sous.ouvrage_courant.nom} : ouvrage minimal {r.volume_m3:.1f} m³ "
                       f"(pluie critique {r.duree_critique_hm}, vidange {r.temps_vidange_hm}, "
                       f"{'conforme' if r.conforme else 'NON CONFORME'}){suite}.", False))
        if r.surface_infiltration_min_m2 is not None:
            sortie.append(("    " + sous.phrase_minimum(
                r.surface_infiltration_min_m2, 1, "m²",
                "Surface d'infiltration minimale", "l'ajutage"), True))
        if r.debit_ajutage_min_ls is not None:
            sortie.append(("    " + sous.phrase_minimum(
                r.debit_ajutage_min_ls, 3, "l/s",
                "Débit d'ajutage minimal", "l'infiltration"), True))
    return sortie


def phrase_conclusion_ouvrage(dossier: Dossier) -> Optional[str]:
    """Phrase d'ouverture de la conclusion d'un dossier à un ouvrage, ou ``None``
    pour garder celle du dimensionnement (scénario → volume)."""
    p = dossier.projet
    if dossier.module == "simulation":
        return (f"Pour la commune de {p.commune_nom}, une période de retour de "
                f"{p.periode_retour} ans et une surface active de {p.aire_ponderee_m2:.0f} m², "
                f"l'ouvrage encodé est simulé tel qu'il est conçu.")
    if dossier.module == "dimensionnement" and dossier.ouvrage_courant is not None \
            and dossier.ouvrage_courant.existant:
        return (f"Pour la commune de {p.commune_nom}, une période de retour de "
                f"{p.periode_retour} ans et une surface active de {p.aire_ponderee_m2:.0f} m², "
                f"l'ouvrage existant est figé : il est pris tel quel, sans dimensionnement.")
    return None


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
            libelle_statut(dossier, ouvrage, res),
        ])
    return lignes


def minimal_plein(dossier: Dossier, ouvrage, res) -> bool:
    """Ouvrage minimal rempli à ras bord : c'est sa définition, pas une alerte.

    Un ouvrage minimal a exactement le volume que demande sa pluie critique ; la
    simulation le trouve donc « limite » (moins de 5 % de réserve). Dans un
    dossier de dimensionnement, l'orange laisserait croire à un défaut."""
    return (dossier.module == "dimensionnement" and ouvrage is not None
            and not ouvrage.existant and res.statut == "LIMITE")


def libelle_statut(dossier: Dossier, ouvrage, res) -> str:
    """Statut écrit dans les tableaux de simulation."""
    if minimal_plein(dossier, ouvrage, res):
        return "Plein (minimal)"
    if (dossier.module == "dimensionnement" and ouvrage is not None and not ouvrage.existant
            and res.statut == "NON ENCODE"):
        # Ouvrage minimal nul : ses sorties suffisent, aucun volume n'est
        # nécessaire — rien n'est « non encodé » dans ce module.
        return "Aucun volume nécessaire"
    return res.statut


def statut_affiche(dossier: Dossier, ouvrage, res) -> str:
    """Statut qui commande la couleur de la ligne de la simulation d'ensemble."""
    if minimal_plein(dossier, ouvrage, res) or (
            dossier.module == "dimensionnement" and ouvrage is not None
            and not ouvrage.existant and res.statut == "NON ENCODE"):
        return "OK"
    return res.statut
