"""Etat applicatif partage par les vues."""

from __future__ import annotations

import json
import os
import tempfile
import threading
import time
from typing import Callable, Dict, List, Optional, Tuple

from ..core import hydro, orifice, rainfall, reseau, simulation
from ..core.model import (
    Bassin,
    LIBELLES_SCENARIOS,
    Projet,
    SCENARIO_DISPERSION,
    SCENARIO_MIXTE,
    SCENARIO_TEMPORISATION,
)
from ..core.reseau import BassinVersant, Ouvrage, Systeme
from ..reports.dossier import ORDRE_SCENARIOS, Dossier, construire

CLE_STOCKAGE = "hydrobassin.projet"
#: Réglages du poste, hors projet : projets récents, identité du bureau d'études.
CLE_PREFERENCES = "hydrobassin.preferences"

#: Nombre d'états du projet gardés pour Annuler / Rétablir.
PROFONDEUR_HISTORIQUE = 60
#: Des modifications plus rapprochées que cela forment un seul geste : annuler
#: ne doit pas défaire une frappe à la fois.
DELAI_MEME_GESTE_S = 0.9
#: Nombre de projets récents retenus.
NOMBRE_RECENTS = 8

#: Marqueur écrit dans les fichiers de projet, pour reconnaître ce qu'on ouvre.
MARQUE_FICHIER = "HydroBassin"
#: 1 : un seul bassin d'orage (versions 1.x et 2.x). 2 : réseau de bassins.
#: 4 : réseau de dimensionnement et réseau de simulation (version 4.0) ; la clé
#: « systeme » reste le réseau de dimensionnement, lisible par la version 3.
VERSION_FICHIER = 4
EXTENSION_PROJET = "json"

#: Champs communs à tout le système : les modifier sur une étude d'ouvrage
#: n'aurait aucun effet, la synchronisation les réécrirait aussitôt.
#: Au-delà, la recherche des minima de chaque ouvrage (deux dichotomies par
#: bassin, chacune rebalayant les durées) devient trop lente pour se refaire à
#: chaque frappe : elle n'est alors calculée que sur demande.
SEUIL_MINIMA_AUTOMATIQUES = 6

CHAMPS_GLOBAUX = frozenset({
    "commune_ins", "commune_nom", "periode_retour", "source_pluie",
    "coef_securite_infiltration", "temps_vidange_max_h",
    "nom_projet", "auteur", "localisation", "remarques",
})


def _ecriture_possible(chemin: str) -> bool:
    """Vérifie réellement qu'on peut écrire dans ce répertoire."""
    try:
        os.makedirs(chemin, exist_ok=True)
        temoin = os.path.join(chemin, ".hydrobassin_test")
        with open(temoin, "w", encoding="utf-8") as fh:
            fh.write("ok")
        os.remove(temoin)
        return True
    except Exception:
        return False


def repertoires_candidats() -> List[str]:
    """Répertoires de destination possibles, du plus souhaitable au plus sûr."""
    candidats: List[str] = []
    # Android : dossier de téléchargement public, puis stockage applicatif fourni par Flet
    for public in ("/storage/emulated/0/Download", "/sdcard/Download"):
        if os.path.isdir(public):
            candidats.append(os.path.join(public, "HydroBassin"))
    for var in ("FLET_APP_STORAGE_DATA", "FLET_APP_STORAGE_TEMP"):
        base = os.environ.get(var)
        if base:
            candidats.append(os.path.join(base, "rapports"))
    # Bureau
    for base in (os.path.join(os.path.expanduser("~"), "Documents"), os.path.expanduser("~")):
        if os.path.isdir(base):
            candidats.append(os.path.join(base, "HydroBassin"))
    candidats.append(os.path.join(tempfile.gettempdir(), "HydroBassin"))
    vus = []
    for c in candidats:
        if c not in vus:
            vus.append(c)
    return vus


def repertoire_documents() -> str:
    """Premier répertoire réellement accessible en écriture."""
    for chemin in repertoires_candidats():
        if _ecriture_possible(chemin):
            return chemin
    return tempfile.gettempdir()


def destination_utilisable(chemin: str) -> bool:
    """Le chemin renvoyé par le sélecteur du système est-il vraiment ouvrable ?

    Sous Android, le sélecteur renvoie un URI du Storage Access Framework, de la
    forme ``/document/primary:Documents/projet.json``. Ce n'est pas un chemin de
    fichier : Python ne peut ni l'ouvrir ni y copier quoi que ce soit, et
    l'utilisateur ne récoltait qu'un « No such file or directory » alors que son
    projet était bel et bien enregistré ailleurs.

    Le test est direct : peut-on écrire dans le répertoire visé ?
    """
    if not chemin:
        return False
    repertoire = os.path.dirname(chemin)
    if not repertoire:
        return False
    return os.path.isdir(repertoire) and os.access(repertoire, os.W_OK)


def source_utilisable(chemin: str) -> bool:
    """Le fichier désigné par le sélecteur est-il réellement lisible ?"""
    return bool(chemin) and os.path.isfile(chemin) and os.access(chemin, os.R_OK)


def diagnostic_stockage() -> List[Tuple[str, bool]]:
    """(répertoire, accessible en écriture) — affiché en cas de problème."""
    return [(c, _ecriture_possible(c)) for c in repertoires_candidats()]


def resultats_par_scenario(projet: Projet, ouvrage, module: str,
                           avec_minima: bool = True) -> Dict[str, hydro.Resultat]:
    """Les quatre scénarios de l'ouvrage étudié.

    Dans le réseau de dimensionnement, le bassin de l'ouvrage est son ouvrage
    minimal, recalculé : son volume sous l'axe vaut 0 hors scénario « seuil ».
    Ce scénario-là se calcule donc avec la donnée de l'ouvrage
    (``v_sous_seuil_m3``) — sans quoi sa carte répétait le scénario mixte.
    """
    import copy

    resultats = {}
    for s in ORDRE_SCENARIOS:
        etude = projet
        if (module == reseau.DIMENSIONNEMENT and s == reseau.SCENARIO_SEUIL
                and ouvrage is not None
                and abs(projet.bassin.volume_sous_ajutage_m3 - ouvrage.v_sous_seuil_m3) > 1e-12):
            etude = copy.copy(projet)
            etude.bassin = copy.copy(projet.bassin)
            etude.bassin.volume_sous_ajutage_m3 = ouvrage.v_sous_seuil_m3
        resultats[s] = hydro.dimensionner(etude, s, avec_minima=avec_minima)
    return resultats


class EtatApplication:
    """Système courant, résultats dérivés et abonnements des vues.

    Le projet n'est plus un bassin isolé mais un :class:`~bassin.core.reseau.Systeme`
    de bassins versants et de bassins d'orage. Les onglets de détail travaillent
    sur l'**ouvrage courant**, dont l'étude est un
    :class:`~bassin.core.model.Projet` complet : le moteur de dimensionnement du
    bassin isolé s'y applique tel quel, apport des ouvrages amont compris.
    """

    def __init__(self) -> None:
        #: Module actif : c'est sur son réseau que portent ``systeme``, les fiches,
        #: les résultats et la simulation. « simulation » par défaut : ce réseau
        #: d'ouvrages encodés est exactement le système des versions 3.
        self.module = reseau.SIMULATION
        self._minimaux_a_jour = False
        self.systeme = reseau.systeme_neuf()
        self._abonnes: List[Callable[[], None]] = []
        self._resultats: Optional[Dict[str, hydro.Resultat]] = None
        self._simulation: Optional[simulation.ResultatSimulation] = None
        self._table: Optional[simulation.TableAcceptation] = None
        self._fiches: Optional[List[reseau.FicheOuvrage]] = None
        self._fiches_minima: Optional[List[reseau.FicheOuvrage]] = None
        self._simulation_systeme: Optional[reseau.SimulationSysteme] = None
        #: L'utilisateur a demandé les minima sur un réseau où ils ne sont pas
        #: calculés d'office.
        self.minima_demandes = False
        #: Calcul des minima en arrière-plan (application) ou sur-le-champ
        #: (tests, scripts). Les minima demandent deux dichotomies par scénario,
        #: chacune rebalayant les durées de pluie : trente fois le coût du volume.
        #: Calculés sur-le-champ, ils figeaient l'écran — plusieurs secondes sur
        #: téléphone après « Retenir », au point de faire croire que rien ne
        #: s'était passé. En arrière-plan, le volume s'affiche aussitôt et les
        #: minima suivent.
        self.calcul_en_arriere_plan = False
        self._generation = 0
        self._resultats_rapides: Optional[Dict[str, hydro.Resultat]] = None
        self._en_cours: Dict[str, threading.Thread] = {}
        self._verrou = threading.Lock()
        self._abonnes_calculs: List[Callable[[], None]] = []
        #: Dossier choisi pour les livrables. Vide : celui de l'application.
        #: Réglage de session, hors du projet enregistré — il décrit le poste,
        #: pas l'étude, et n'aurait aucun sens chez un confrère.
        self.dossier_livrables = ""
        #: Réglages du poste : ``recents`` (liste de projets enregistrés ou
        #: ouverts) et ``bureau`` (nom, coordonnées, logo du bureau d'études).
        #: Ils décrivent l'utilisateur, pas l'étude : ils vivent hors du fichier
        #: de projet et le suivent d'un projet à l'autre.
        self.preferences: Dict = {"recents": [], "bureau": {}}
        #: Appelé quand les réglages changent, pour les écrire sur le poste.
        self.sur_preferences: Optional[Callable[[], None]] = None
        # Annuler / Rétablir : des photographies du projet, la courante en tête.
        self._historique: List[str] = [self._photographie()]
        self._retablir: List[str] = []
        self._dernier_geste = 0.0
        self._en_restauration = False

    # -- deux réseaux (version 4) ------------------------------------------
    @property
    def systeme(self) -> Systeme:
        """Réseau du module actif."""
        return self._reseaux[self.module]

    @systeme.setter
    def systeme(self, systeme: Systeme) -> None:
        """Installe un projet d'une version antérieure (un seul réseau) : il
        devient le réseau de simulation tel quel, et le point de départ du
        réseau de dimensionnement — rien de ce qui était encodé ne se perd."""
        dim = Systeme.from_dict(systeme.to_dict())
        for o in dim.ouvrages:
            if o.v_sous_seuil_m3 <= 0:
                o.v_sous_seuil_m3 = o.etude.bassin.volume_sous_ajutage_m3
        self._reseaux = {reseau.DIMENSIONNEMENT: dim, reseau.SIMULATION: systeme}
        self._minimaux_a_jour = False

    @property
    def reseau_dimensionnement(self) -> Systeme:
        """Réseau de dimensionnement, ouvrages minimaux à jour."""
        self._preparer_dimensionnement()
        return self._reseaux[reseau.DIMENSIONNEMENT]

    def reseau_de(self, module: str) -> Systeme:
        """Réseau d'un module, tel qu'il est (sans recalcul des minimaux)."""
        return self._reseaux[module]

    @property
    def reseau_simulation(self) -> Systeme:
        return self._reseaux[reseau.SIMULATION]

    def choisir_module(self, module: str) -> None:
        """Passe au module « dimensionnement » ou « simulation »."""
        if module not in reseau.MODULES or module == self.module:
            return
        self._synchroniser_communs()
        self.module = module
        self._vider_caches()

    def _preparer_dimensionnement(self) -> None:
        """Ouvrages minimaux du réseau de dimensionnement, recalculés au besoin."""
        if self._minimaux_a_jour:
            return
        self._minimaux_a_jour = True
        try:
            self.derniere_cascade = reseau.appliquer_ouvrages_minimaux(
                self._reseaux[reseau.DIMENSIONNEMENT])
        except Exception:
            self._minimaux_a_jour = False
            raise

    def _preparer(self) -> None:
        if self.module == reseau.DIMENSIONNEMENT:
            self._preparer_dimensionnement()

    def _synchroniser_communs(self) -> None:
        """Recopie, du réseau actif vers l'autre, ce qui leur est commun :
        identification, pluie, contraintes, plan du rapport et contenu des
        bassins versants. Les raccordements, eux, restent propres à chaque
        réseau."""
        import copy

        source = self.systeme
        autre = self._reseaux[reseau.SIMULATION if self.module == reseau.DIMENSIONNEMENT
                              else reseau.DIMENSIONNEMENT]
        for champ in CHAMPS_GLOBAUX:
            setattr(autre, champ, getattr(source, champ))
        anciens = {bv.id: bv for bv in autre.bassins_versants}
        ouvrages_autre = {o.id for o in autre.ouvrages}
        versants = []
        for bv in source.bassins_versants:
            copie = copy.deepcopy(bv)
            ancien = anciens.get(bv.id)
            if ancien is not None:
                copie.bassin_id = ancien.bassin_id
            elif bv.bassin_id not in ouvrages_autre and bv.bassin_id != reseau.VERS_EXUTOIRE:
                # L'ouvrage n'existe pas dans l'autre réseau : le bassin versant
                # s'y rejette à l'exutoire plutôt que nulle part (« raccordé à
                # rien » faisait surgir une alerte dans l'autre module). Il se
                # raccorde ensuite dans la plaquette Bassins versants.
                copie.bassin_id = reseau.VERS_EXUTOIRE
            versants.append(copie)
        autre.bassins_versants = versants

    def raccordement(self, versant_id: str, module: str) -> str:
        """Où se rejette ce bassin versant dans le réseau de ce module."""
        bv = self._reseaux[module].versant(versant_id)
        return bv.bassin_id if bv is not None else ""

    def raccorder(self, versant_id: str, module: str, bassin_id: str) -> None:
        """Raccorde un bassin versant dans le réseau d'un module."""
        self._synchroniser_communs()
        bv = self._reseaux[module].versant(versant_id)
        if bv is not None:
            bv.bassin_id = bassin_id
        self.invalider()

    def reprendre_reseau(self, depuis: str, marge: float = reseau.MARGE_COPIE) -> Systeme:
        """Remplace le réseau de l'autre module par une copie de celui-ci.

        Depuis le dimensionnement : les ouvrages minimaux deviennent des ouvrages
        encodés (× ``marge``). Depuis la simulation : les ouvrages encodés
        deviennent des ouvrages à dimensionner, leurs exutoires pour données.
        """
        self.clore_le_geste()
        self._synchroniser_communs()
        if depuis == reseau.DIMENSIONNEMENT:
            self._preparer_dimensionnement()
            cible = reseau.reseau_de_simulation(self._reseaux[reseau.DIMENSIONNEMENT], marge)
            module_cible = reseau.SIMULATION
        else:
            cible = reseau.reseau_de_dimensionnement(self._reseaux[reseau.SIMULATION],
                                                     self._reseaux[reseau.DIMENSIONNEMENT])
            module_cible = reseau.DIMENSIONNEMENT
        # Le dossier de chaque module garde sa composition.
        cible.plan_rapport = self._reseaux[module_cible].plan_rapport
        self._reseaux[module_cible] = cible
        self.invalider()
        return cible

    # -- abonnements -------------------------------------------------------
    def abonner(self, rappel: Callable[[], None]) -> None:
        self._abonnes.append(rappel)

    def desabonner(self, rappel: Callable[[], None]) -> None:
        """Une fenêtre refermée ne doit plus être rafraîchie."""
        if rappel in self._abonnes:
            self._abonnes.remove(rappel)

    def abonner_calculs(self, rappel: Callable[[], None]) -> None:
        """Rappel quand des résultats calculés en arrière-plan arrivent."""
        self._abonnes_calculs.append(rappel)

    def desabonner_calculs(self, rappel: Callable[[], None]) -> None:
        if rappel in self._abonnes_calculs:
            self._abonnes_calculs.remove(rappel)

    @property
    def minima_en_cours(self) -> bool:
        """Des minima sont-ils en train d'être calculés pour l'état courant ?"""
        return bool(self._en_cours)

    def attendre_calculs(self, delai_s: float = 60.0) -> None:
        """Attend la fin des calculs en arrière-plan (tests, rapports)."""
        fin = time.monotonic() + delai_s
        while self._en_cours and time.monotonic() < fin:
            for fil in list(self._en_cours.values()):
                fil.join(max(fin - time.monotonic(), 0.0))

    #: Délai avant de lancer un calcul en arrière-plan [s] : une saisie en
    #: cours le rendrait aussitôt caduc.
    DELAI_CALCUL_S = 0.6

    def _lancer(self, nom: str) -> None:
        """Calcule en arrière-plan, sur une copie figée du projet, les résultats
        complets (minima compris). Ils ne sont retenus que si le projet n'a pas
        changé entre-temps."""
        with self._verrou:
            if nom in self._en_cours:
                return
            generation = self._generation
            self._preparer()
            donnees = self.systeme.to_dict()
            module = self.module

            def travail() -> None:
                resultat = None
                try:
                    time.sleep(self.DELAI_CALCUL_S)
                    if generation != self._generation:
                        return
                    copie = Systeme.from_dict(donnees)
                    if nom == "resultats":
                        resultat = resultats_par_scenario(copie.courant.etude, copie.courant,
                                                          module)
                        if generation != self._generation:
                            return
                    else:
                        resultat = reseau.dimensionner(copie, avec_minima=True)
                except Exception:
                    resultat = None
                finally:
                    self._livrer(nom, generation, resultat)

            fil = threading.Thread(target=travail, name=f"calcul-{nom}", daemon=True)
            self._en_cours[nom] = fil
        fil.start()

    def _livrer(self, nom: str, generation: int, resultat) -> None:
        with self._verrou:
            if generation != self._generation:
                return
            self._en_cours.pop(nom, None)
            if resultat is None:
                return
            if nom == "resultats":
                self._resultats = resultat
            else:
                # Les fiches désignent les ouvrages vivants, pas ceux de la copie.
                vivants = {o.id: o for o in self.systeme.ouvrages}
                for fiche in resultat:
                    fiche.ouvrage = vivants.get(fiche.ouvrage.id, fiche.ouvrage)
                self._fiches_minima = resultat
        for rappel in list(self._abonnes_calculs):
            try:
                rappel()
            except Exception:
                pass

    def _vider_caches(self) -> None:
        with self._verrou:
            self._generation += 1
            self._en_cours = {}
        self._resultats_rapides = None
        self._resultats = None
        self._simulation = None
        self._table = None
        self._fiches = None
        self._fiches_minima = None
        self._simulation_systeme = None

    def invalider(self) -> None:
        """Remet le système en cohérence, invalide les résultats, prévient les vues."""
        self._vider_caches()
        # Toute modification peut toucher le dimensionnement : une donnée
        # commune, un bassin versant, ou l'ouvrage lui-même.
        self._minimaux_a_jour = False
        self._synchroniser_communs()
        self.systeme.synchroniser()
        self._memoriser()
        for rappel in list(self._abonnes):
            rappel()

    # -- annuler / rétablir ------------------------------------------------
    def _photographie(self) -> str:
        return json.dumps({module: self._reseaux[module].to_dict() for module in reseau.MODULES},
                          ensure_ascii=False, sort_keys=True)

    def _memoriser(self) -> None:
        """Range l'état courant dans l'historique, s'il a changé.

        Appelé à chaque invalidation, donc à chaque frappe : les modifications
        qui se suivent de près remplacent la dernière photographie au lieu de
        s'empiler, pour qu'« Annuler » défasse un geste et non un caractère.
        """
        if self._en_restauration:
            return
        try:
            photo = self._photographie()
        except Exception:
            return
        if photo == self._historique[-1]:
            return
        maintenant = time.monotonic()
        meme_geste = (maintenant - self._dernier_geste) < DELAI_MEME_GESTE_S
        if meme_geste and len(self._historique) > 1 and not self._retablir:
            self._historique[-1] = photo
        else:
            self._historique.append(photo)
            del self._historique[:-PROFONDEUR_HISTORIQUE]
        self._dernier_geste = maintenant
        self._retablir.clear()

    def clore_le_geste(self) -> None:
        """La prochaine modification ouvrira un nouveau pas d'annulation."""
        self._dernier_geste = 0.0

    @property
    def peut_annuler(self) -> bool:
        return len(self._historique) > 1

    @property
    def peut_retablir(self) -> bool:
        return bool(self._retablir)

    def _restaurer(self, photo: str) -> None:
        self._en_restauration = True
        try:
            donnees = json.loads(photo)
            self._reseaux = {module: Systeme.from_dict(donnees[module])
                             for module in reseau.MODULES}
            self._minimaux_a_jour = False
            self.invalider()
        finally:
            self._en_restauration = False
            self._dernier_geste = 0.0

    def annuler(self) -> bool:
        """Revient à l'état précédent du projet. Renvoie si quelque chose a changé."""
        if not self.peut_annuler:
            return False
        self._retablir.append(self._historique.pop())
        self._restaurer(self._historique[-1])
        return True

    def retablir(self) -> bool:
        """Refait ce qui vient d'être annulé."""
        if not self.peut_retablir:
            return False
        photo = self._retablir.pop()
        self._historique.append(photo)
        self._restaurer(photo)
        return True

    # -- réglages du poste -------------------------------------------------
    def _preferences_modifiees(self) -> None:
        if self.sur_preferences is not None:
            try:
                self.sur_preferences()
            except Exception:
                pass

    def charger_preferences(self, donnees) -> None:
        """Relit les réglages enregistrés ; tout ce qui est illisible est ignoré."""
        if not isinstance(donnees, dict):
            return
        recents = [r for r in (donnees.get("recents") or [])
                   if isinstance(r, dict) and isinstance(r.get("chemin"), str) and r["chemin"]]
        self.preferences["recents"] = recents[:NOMBRE_RECENTS]
        bureau = donnees.get("bureau")
        if isinstance(bureau, dict):
            self.preferences["bureau"] = {
                cle: str(bureau.get(cle) or "")
                for cle in ("nom", "coordonnees", "logo_base64")}

    @property
    def recents(self) -> List[Dict]:
        return list(self.preferences.get("recents") or [])

    def noter_recent(self, chemin: str) -> None:
        """Place ce fichier de projet en tête des projets récents."""
        if not chemin:
            return
        import datetime

        entree = {
            "chemin": chemin,
            "nom": self.systeme.nom_projet or os.path.splitext(os.path.basename(chemin))[0],
            "commune": self.systeme.commune_nom,
            "date": datetime.datetime.now().strftime("%d/%m/%Y %H:%M"),
        }
        autres = [r for r in self.recents if r.get("chemin") != chemin]
        self.preferences["recents"] = ([entree] + autres)[:NOMBRE_RECENTS]
        self._preferences_modifiees()

    def oublier_recent(self, chemin: str) -> None:
        self.preferences["recents"] = [r for r in self.recents if r.get("chemin") != chemin]
        self._preferences_modifiees()

    @property
    def bureau(self) -> Dict[str, str]:
        """Identité du bureau d'études : ``nom``, ``coordonnees``, ``logo_base64``."""
        return dict(self.preferences.get("bureau") or {})

    def definir_bureau(self, **champs: str) -> None:
        bureau = self.bureau
        for cle, valeur in champs.items():
            if cle in ("nom", "coordonnees", "logo_base64"):
                bureau[cle] = str(valeur or "")
        self.preferences["bureau"] = bureau
        self._preferences_modifiees()

    # -- ouvrage courant ---------------------------------------------------
    @property
    def ouvrage(self) -> Ouvrage:
        return self.systeme.courant

    @property
    def ouvrages(self) -> List[Ouvrage]:
        return self.systeme.ouvrages

    @property
    def versants(self) -> List[BassinVersant]:
        return self.systeme.bassins_versants

    def choisir_ouvrage(self, identifiant: str) -> None:
        if self.systeme.ouvrage(identifiant) is not None:
            self.systeme.ouvrage_courant = identifiant
            self.invalider()

    @property
    def projet(self) -> Projet:
        """Étude de l'ouvrage courant."""
        return self.systeme.courant.etude

    @projet.setter
    def projet(self, projet: Projet) -> None:
        """Installe une étude de bassin isolé sur l'ouvrage courant.

        Sert à charger un exemple ou à repartir d'un projet construit à la main :
        les surfaces du projet deviennent celles du bassin versant raccordé, et
        ses données générales celles du système.
        """
        systeme = self.systeme
        ouvrage = systeme.courant
        ouvrage.etude = projet
        for champ in CHAMPS_GLOBAUX:
            setattr(systeme, champ, getattr(projet, champ))
        versants = systeme.versants_de(ouvrage.id)
        for en_trop in versants[1:]:
            systeme.bassins_versants.remove(en_trop)
        if versants:
            versant = versants[0]
        else:
            versant = reseau.versant_neuf(systeme, "Bassin versant", ouvrage.id)
            systeme.bassins_versants.append(versant)
        versant.surfaces = projet.surfaces
        versant.surface_reference_m2 = projet.surface_reference_m2
        self.invalider()

    @property
    def scenario_principal(self) -> str:
        return self.systeme.courant.scenario

    @scenario_principal.setter
    def scenario_principal(self, scenario: str) -> None:
        self.systeme.courant.scenario = scenario

    # -- resultats ---------------------------------------------------------
    @property
    def resultats(self) -> Dict[str, hydro.Resultat]:
        self._preparer()
        if self._resultats is not None:
            return self._resultats
        if self.calcul_en_arriere_plan:
            # Volumes tout de suite ; minima en arrière-plan.
            if self._resultats_rapides is None:
                self.systeme.synchroniser()
                self._resultats_rapides = resultats_par_scenario(
                    self.projet, self.ouvrage if self.systeme.ouvrages else None, self.module,
                    avec_minima=False)
            self._lancer("resultats")
            return self._resultats if self._resultats is not None else self._resultats_rapides
        self.systeme.synchroniser()
        self._resultats = resultats_par_scenario(
            self.projet, self.ouvrage if self.systeme.ouvrages else None, self.module)
        return self._resultats

    @property
    def resultats_disponibles(self) -> bool:
        """Vrai si les résultats sont déjà en cache (pas de calcul déclenché)."""
        return self._resultats is not None or self._resultats_rapides is not None

    @property
    def resultat(self) -> hydro.Resultat:
        return self.resultats[self.scenario_principal]

    @property
    def bassin(self) -> Bassin:
        return self.projet.bassin

    @property
    def simulation(self) -> Optional[simulation.ResultatSimulation]:
        self._preparer()
        if self._simulation is None and self.bassin_valide:
            self.systeme.synchroniser()
            self._simulation = simulation.simuler_evenement_critique(self.projet, self.bassin)
        return self._simulation

    @property
    def table_acceptation(self) -> Optional[simulation.TableAcceptation]:
        self._preparer()
        if self._table is None and self.bassin_valide:
            self.systeme.synchroniser()
            self._table = simulation.table_acceptation(self.projet, self.bassin)
        return self._table

    @property
    def bassin_valide(self) -> bool:
        return (bool(self.systeme.ouvrages) and self.bassin.volume_total_m3 > 0
                and self.projet.a_un_apport)

    # -- réseau ------------------------------------------------------------
    @property
    def minima_disponibles(self) -> bool:
        """Les minima par ouvrage sont-ils calculés dans les fiches du réseau ?

        Jamais dans le réseau de simulation : ce module ne dimensionne rien et
        n'affiche aucun minimum. Les calculer y coûtait les trois quarts de
        chaque recalcul (deux dichotomies par ouvrage) — ce qui se sentait sur
        téléphone à chaque saisie."""
        if self.module == reseau.SIMULATION:
            return False
        return (len(self.systeme.ouvrages) <= SEUIL_MINIMA_AUTOMATIQUES
                or self.minima_demandes)

    @property
    def fiches(self) -> List[reseau.FicheOuvrage]:
        """Dimensionnement de chaque ouvrage du réseau, mis en cache.

        Les minima — surface d'infiltration et ajutage — coûtent deux
        dichotomies par ouvrage, chacune rebalayant les durées de pluie. Sur un
        grand réseau cela se compte en secondes : ils ne sont alors calculés que
        si l'utilisateur les demande. Le volume minimal, lui, est toujours là :
        c'est le résultat principal.
        """
        self._preparer()
        if self.minima_disponibles:
            if self._fiches_minima is not None:
                return self._fiches_minima
            if self.calcul_en_arriere_plan:
                if self._fiches is None:
                    self._fiches = reseau.dimensionner(self.systeme, avec_minima=False)
                self._lancer("fiches")
                return self._fiches_minima if self._fiches_minima is not None else self._fiches
            self._fiches_minima = reseau.dimensionner(self.systeme, avec_minima=True)
            return self._fiches_minima
        if self._fiches is None:
            self._fiches = reseau.dimensionner(self.systeme, avec_minima=False)
        return self._fiches

    def fiches_de(self, module: str) -> List[reseau.FicheOuvrage]:
        """Fiches du réseau d'un module, quel que soit le module actif : l'accueil,
        la synthèse et le rapport lisent le volume minimal dans le réseau de
        dimensionnement et l'ouvrage encodé dans celui de simulation."""
        if module == self.module:
            return self.fiches
        cache = getattr(self, "_fiches_autre", None)
        if cache is not None and cache[0] == (self._generation, module):
            return cache[1]
        systeme = (self.reseau_dimensionnement if module == reseau.DIMENSIONNEMENT
                   else self._reseaux[reseau.SIMULATION])
        fiches = reseau.dimensionner(systeme, avec_minima=False)
        self._fiches_autre = ((self._generation, module), fiches)
        return fiches

    def fiche(self, identifiant: str) -> Optional[reseau.FicheOuvrage]:
        for f in self.fiches:
            if f.ouvrage.id == identifiant:
                return f
        return None

    @property
    def simulation_systeme(self) -> Optional[reseau.SimulationSysteme]:
        """Simulation de l'averse la plus défavorable pour tout le réseau."""
        self._preparer()
        if self._simulation_systeme is None and self.systeme.aire_ponderee_m2 > 0:
            self._simulation_systeme = reseau.simuler_evenement_critique(self.systeme)
        return self._simulation_systeme

    @property
    def reseau_multiple(self) -> bool:
        """Vrai dès que le projet décrit plus qu'un bassin versant et un bassin."""
        return len(self.systeme.ouvrages) > 1 or len(self.systeme.bassins_versants) > 1

    def _identifiant_libre(self, ouvrage: Ouvrage) -> None:
        """Un identifiant d'ouvrage unique sur les DEUX réseaux.

        La Synthèse, l'Accueil et la reprise d'un réseau rapprochent les ouvrages
        des deux modules par leur identifiant : deux bassins créés séparément,
        l'un en Dimensionnement, l'autre en Simulation, recevaient tous deux
        « bo2 » et passaient pour le même ouvrage."""
        pris = {o.id for module in reseau.MODULES for o in self._reseaux[module].ouvrages
                if o is not ouvrage}
        if ouvrage.id in pris:
            ouvrage.id = reseau._identifiant("bo", pris)

    def ajouter_ouvrage(self, nom: str = "") -> Ouvrage:
        ouvrage = reseau.ouvrage_neuf(self.systeme, nom)
        self._identifiant_libre(ouvrage)
        # Un nouvel ouvrage hérite du sol et des contraintes de l'ouvrage courant :
        # dans un même projet, le sol change rarement d'un bassin à l'autre.
        modele = self.systeme.courant.etude
        ouvrage.etude.k_infiltration_ms = modele.k_infiltration_ms
        ouvrage.etude.hauteur_charge_m = modele.hauteur_charge_m
        ouvrage.etude.coef_debit_orifice = modele.coef_debit_orifice
        ouvrage.scenario = self.systeme.courant.scenario
        self.systeme.ouvrages.append(ouvrage)
        self.systeme.ouvrage_courant = ouvrage.id
        self.invalider()
        return ouvrage

    def supprimer_ouvrage(self, identifiant: str) -> bool:
        """Retire un ouvrage ; ce qui pointait vers lui est reporté sur son aval."""
        # Le dernier bassin d'orage peut partir : le projet se réduit alors à des
        # bassins versants qui se rejettent directement à l'exutoire.
        ouvrage = self.systeme.ouvrage(identifiant)
        if ouvrage is None:
            return False
        aval = ouvrage.aval_id
        for autre in self.systeme.ouvrages:
            if autre.aval_id == identifiant:
                autre.aval_id = aval
        for versant in self.systeme.bassins_versants:
            if versant.bassin_id == identifiant:
                versant.bassin_id = aval or reseau.VERS_EXUTOIRE
        self.systeme.ouvrages.remove(ouvrage)
        if self.systeme.ouvrage_courant == identifiant:
            self.systeme.ouvrage_courant = (self.systeme.ouvrages[0].id
                                            if self.systeme.ouvrages else "")
        self.invalider()
        return True

    def ajouter_versant(self, nom: str = "", bassin_id: str = "") -> BassinVersant:
        defaut = self.systeme.courant.id if self.systeme.ouvrages else reseau.VERS_EXUTOIRE
        versant = reseau.versant_neuf(self.systeme, nom, bassin_id or defaut)
        self.systeme.bassins_versants.append(versant)
        self.invalider()
        return versant

    def supprimer_versant(self, identifiant: str) -> bool:
        versant = self.systeme.versant(identifiant)
        if versant is None or len(self.systeme.bassins_versants) <= 1:
            return False
        self.systeme.bassins_versants.remove(versant)
        self.invalider()
        return True

    def dupliquer_ouvrage(self, identifiant: str) -> Optional[Ouvrage]:
        """Copie un bassin d'orage et l'ouvre : c'est la variante qu'on va étudier."""
        self.clore_le_geste()
        copie = reseau.dupliquer_ouvrage(self.systeme, identifiant)
        if copie is not None:
            self._identifiant_libre(copie)
            self.systeme.ouvrage_courant = copie.id
            self.invalider()
        return copie

    def dupliquer_versant(self, identifiant: str) -> Optional[BassinVersant]:
        self.clore_le_geste()
        copie = reseau.dupliquer_versant(self.systeme, identifiant)
        if copie is not None:
            self.invalider()
        return copie

    @property
    def orifice(self) -> Optional[orifice.ResultatOrifice]:
        q = self.bassin.debit_ajutage_ls or self.projet.debit_ajutage_ls
        if q <= 0 or self.projet.hauteur_charge_m <= 0:
            return None
        return orifice.dimensionner_orifice(
            q, self.projet.hauteur_charge_m, self.projet.coef_debit_orifice,
            commercial=self.projet.ajutage_diametre_commercial,
            diametre_retenu_mm=self.projet.diametre_ajutage_mm)

    def dossier(self) -> Dossier:
        self._preparer()
        self.systeme.synchroniser()
        dossier = construire(self.projet, self.scenario_principal, systeme=self.systeme)
        dossier.bureau = self.bureau
        dossier.module = self.module
        return dossier

    # -- modifications -----------------------------------------------------
    def definir_commune(self, commune: rainfall.Commune) -> None:
        self.systeme.commune_ins = commune.ins
        self.systeme.commune_nom = commune.nom
        if not commune.a_montana:
            self.systeme.source_pluie = rainfall.SOURCE_QDF
        self.invalider()

    def definir(self, champ: str, valeur) -> None:
        """Modifie une donnée du projet, au bon niveau.

        Les grandeurs communes (commune, récurrence, contraintes, identification)
        appartiennent au système ; les autres à l'ouvrage courant. Les écrire au
        mauvais endroit reviendrait à les perdre à la synchronisation suivante.
        """
        if champ in CHAMPS_GLOBAUX:
            setattr(self.systeme, champ, valeur)
        elif champ == "surface_reference_m2":
            versants = self.systeme.versants_de(self.systeme.courant.id)
            if versants:
                versants[0].surface_reference_m2 = valeur
            else:
                setattr(self.projet, champ, valeur)
        else:
            setattr(self.projet, champ, valeur)
        self.invalider()

    def definir_bassin(self, champ: str, valeur) -> None:
        setattr(self.projet.bassin, champ, valeur)
        self.invalider()

    def reprendre_dimensionnement(self) -> None:
        """Pre-remplit l'ouvrage courant avec le resultat du scenario retenu."""
        res = self.resultat
        b = self.projet.bassin
        # Les exutoires d'abord : le volume requis en dépend.
        b.surface_dispersion_m2 = (
            self.projet.surface_infiltration_m2
            if self.scenario_principal != SCENARIO_TEMPORISATION else 0.0
        )
        # Reprendre le dimensionnement, c'est aussi en reprendre l'hypothèse de
        # sol : le K propre au bassin construit s'efface.
        b.k_infiltration_ms = None
        b.debit_ajutage_ls = (
            self.projet.debit_ajutage_ls if self.scenario_principal != SCENARIO_DISPERSION else 0.0
        )
        volume = res.volume_m3
        q_inf, q_aj = simulation._debits(self.projet, b)
        if q_inf + q_aj > 0:
            # Le volume à prévoir est celui de l'ouvrage tel qu'il restera
            # encodé, à son événement critique : un ouvrage amont qui se déverse
            # ici, ou l'eau gardée sous un ajutage surélevé (que le scénario,
            # ajutage au fond, ignore), en demandent davantage — sinon la réserve
            # réelle tombait sous les 10 % annoncés, voire l'ouvrage proposé
            # débordait en simulation.
            duree, hauteur = simulation.evenement_critique(self.projet, b)
            volume = max(volume, simulation.volume_requis_m3(self.projet, b, hauteur, duree))
        b.volume_total_m3 = round(volume * simulation.MARGE_PROPOSEE, 1)
        self.invalider()

    def dimensionner_le_reseau(self) -> List[Tuple[str, float]]:
        """Propose un volume pour chaque ouvrage, de l'amont vers l'aval."""
        retenus = reseau.dimensionner_en_cascade(self.systeme)
        self.invalider()
        return retenus

    # -- persistance -------------------------------------------------------
    def to_json(self, indente: bool = False) -> str:
        """Projet complet, tel qu'il sera relu — reprise automatique et fichier."""
        self._synchroniser_communs()
        return json.dumps(
            {
                "application": MARQUE_FICHIER,
                "version": VERSION_FICHIER,
                # « systeme » : le réseau d'ouvrages encodés (simulation), celui
                # que lisent les versions 3 ; le dimensionnement s'y ajoute.
                "systeme": self._reseaux[reseau.SIMULATION].to_dict(),
                "dimensionnement": self._reseaux[reseau.DIMENSIONNEMENT].to_dict(),
            },
            ensure_ascii=False,
            indent=2 if indente else None,
        )

    def charger_json(self, texte: str) -> bool:
        """Reprise silencieuse au démarrage : un échec ne doit rien casser."""
        try:
            self.importer_texte(texte)
        except Exception:
            return False
        return True

    def importer_texte(self, texte: str) -> None:
        """Charge un projet, en disant clairement ce qui cloche le cas échéant.

        Les projets enregistrés par les versions à bassin unique restent
        lisibles : leurs surfaces deviennent un bassin versant, leur ouvrage un
        bassin d'orage, et leur bassin amont éventuel un second ouvrage raccordé.
        """
        # Messages en clair : le texte brut de l'analyseur (« Unterminated string
        # starting at: line 137… ») s'affichait tel quel, en anglais.
        try:
            data = json.loads(texte)
        except Exception as exc:
            ligne = getattr(exc, "lineno", None)
            raise ValueError(
                "Ce fichier n'est pas un projet HydroBassin lisible : il est vide, tronqué "
                "ou d'un autre format"
                + (f" (le contenu devient illisible à la ligne {ligne})" if ligne and texte.strip()
                   else "") + ".") from exc
        if not isinstance(data, dict) or ("systeme" not in data and "projet" not in data):
            raise ValueError("Ce fichier ne contient pas de projet HydroBassin.")
        marque = data.get("application")
        if marque not in (None, MARQUE_FICHIER):
            raise ValueError(f"Ce fichier vient d'une autre application ({marque}).")
        dimensionnement = None
        try:
            if "systeme" in data:
                systeme = Systeme.from_dict(data["systeme"])
                if isinstance(data.get("dimensionnement"), dict):
                    dimensionnement = Systeme.from_dict(data["dimensionnement"])
            else:
                projet = Projet.from_dict(data["projet"])
                systeme = reseau.depuis_projet(projet)
                scenario = data.get("scenario", SCENARIO_MIXTE)
                if scenario in LIBELLES_SCENARIOS:
                    systeme.courant.scenario = scenario
        except Exception as exc:
            raise ValueError(
                "Projet illisible : le fichier est endommagé ou a été modifié en dehors de "
                "l'application, et sa structure n'est pas celle d'un projet HydroBassin.") from exc
        for reseau_lu in (systeme, dimensionnement):
            for ouvrage in (reseau_lu.ouvrages if reseau_lu is not None else []):
                if ouvrage.scenario not in LIBELLES_SCENARIOS:
                    ouvrage.scenario = SCENARIO_MIXTE
        self.systeme = systeme
        if dimensionnement is not None:
            self._reseaux[reseau.DIMENSIONNEMENT] = dimensionnement
        self.invalider()

    def exporter_vers(self, chemin: str) -> str:
        """Écrit le projet et renvoie le chemin réellement utilisé."""
        repertoire = os.path.dirname(chemin)
        if repertoire:
            os.makedirs(repertoire, exist_ok=True)
        with open(chemin, "w", encoding="utf-8") as fh:
            fh.write(self.to_json(indente=True))
        self.noter_recent(chemin)
        return chemin

    def importer_fichier(self, chemin: str) -> None:
        try:
            with open(chemin, "r", encoding="utf-8") as fh:
                texte = fh.read()
        except UnicodeDecodeError as exc:
            raise ValueError("Ce fichier n'est pas un projet HydroBassin lisible : il est vide, "
                             "tronqué ou d'un autre format.") from exc
        except OSError as exc:
            raise ValueError(f"Impossible de lire « {os.path.basename(chemin)} » : "
                             f"{exc.strerror or 'accès refusé'}.") from exc
        self.clore_le_geste()
        self.importer_texte(texte)
        self.noter_recent(chemin)

    def nom_fichier_projet(self) -> str:
        return self.nom_fichier(EXTENSION_PROJET)

    def nom_fichier(self, extension: str) -> str:
        base = (self.systeme.nom_projet or f"bassin_{self.systeme.commune_nom}").strip()
        base = "".join(c if c.isalnum() or c in "-_ " else "_" for c in base).replace(" ", "_")
        return os.path.join(repertoire_documents(),
                            f"{base}_T{self.systeme.periode_retour}.{extension}")
