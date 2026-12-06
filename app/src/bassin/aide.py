"""Contenu de la rubrique « Aide » : mode d'emploi, fonctions, bases théoriques.

Le texte vit ici, hors de l'interface, pour rester relu et testé comme le reste
du programme : un test vérifie que chaque onglet cité existe, que les valeurs
annoncées (période de retour minimale, vidange maximale, débit de fuite…)
sont celles du moteur, et que chaque source citée figure dans la liste des
références.

Chaque chapitre compte des rubriques ; chaque rubrique, des blocs :

* ``texte`` — un paragraphe ;
* ``liste`` — des puces ;
* ``etapes`` — une liste numérotée ;
* ``formule`` — une ligne de calcul, en police à chasse fixe ;
* ``note`` — un encadré d'information ;
* ``attention`` — un encadré d'avertissement ;
* ``image`` — une capture d'écran de l'application et sa légende.

Les captures (dossier ``assets/aide``) montrent le projet d'exemple : le
chapitre « Exemple pas à pas » en refait les calculs à la main, et un test
vérifie que ses chiffres sont ceux que le moteur calcule.

Une rubrique peut désigner l'onglet qu'elle décrit (``onglet``) : l'écran
d'aide propose alors de l'ouvrir.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import List, Optional, Sequence, Tuple, Union

from .core import concentration
from .core.model import (COEF_SECURITE_INFILTRATION, DEBIT_FUITE_SPECIFIQUE_MAX_LS_HA,
                         PERIODE_RETOUR_MINIMALE, POURCENTAGE_SURFACE_INFILTRATION_LIMITE,
                         TEMPS_VIDANGE_LIMITE_H)
from .core.rainfall import MILLESIME_GTI, QDF_DURATIONS_MIN, RETURN_PERIODS
from .core.simulation import MARGE_PROPOSEE
from .formats import nombre

Contenu = Union[str, Sequence[str]]


@dataclass
class Bloc:
    genre: str
    contenu: Contenu


@dataclass
class Rubrique:
    titre: str
    blocs: List[Bloc]
    #: Titre de l'onglet décrit, que l'écran d'aide propose d'ouvrir.
    onglet: Optional[str] = None

    def texte(self) -> str:
        """Tout le texte de la rubrique, pour la recherche."""
        morceaux = [self.titre]
        for b in self.blocs:
            if b.genre == "image":
                morceaux.append(b.contenu[1])
            else:
                morceaux += [b.contenu] if isinstance(b.contenu, str) else list(b.contenu)
        return "\n".join(morceaux)

    def images(self) -> List[str]:
        """Chemins des captures de la rubrique, relatifs au dossier des ressources."""
        return [b.contenu[0] for b in self.blocs if b.genre == "image"]


@dataclass
class Chapitre:
    titre: str
    icone: str
    resume: str
    rubriques: List[Rubrique] = field(default_factory=list)


def _t(x: str) -> Bloc:
    return Bloc("texte", x)


def _l(*x: str) -> Bloc:
    return Bloc("liste", x)


def _e(*x: str) -> Bloc:
    return Bloc("etapes", x)


def _f(*x: str) -> Bloc:
    return Bloc("formule", x)


def _n(x: str) -> Bloc:
    return Bloc("note", x)


def _a(x: str) -> Bloc:
    return Bloc("attention", x)


#: Dossier des captures, dans les ressources de l'application.
DOSSIER_IMAGES = "aide"


def _i(fichier: str, legende: str) -> Bloc:
    """Capture ``assets/aide/<fichier>.png`` et sa légende."""
    return Bloc("image", (f"{DOSSIER_IMAGES}/{fichier}.png", legende))


_T_MIN = PERIODE_RETOUR_MINIMALE
_VIDANGE = f"{TEMPS_VIDANGE_LIMITE_H:.0f} h"
_FUITE = f"{nombre(DEBIT_FUITE_SPECIFIQUE_MAX_LS_HA, 0)} l/s/ha"
_SECU = nombre(COEF_SECURITE_INFILTRATION, 0)
_INF_MAX = f"{POURCENTAGE_SURFACE_INFILTRATION_LIMITE * 100:.0f} %"
_MARGE = f"{(MARGE_PROPOSEE - 1) * 100:.0f} %"
_NB_DUREES = len(QDF_DURATIONS_MIN)
_T_LISTE = ", ".join(str(t) for t in RETURN_PERIODS)

#: Les documents sur lesquels le programme s'appuie, tels que l'aide les cite.
REFERENCES: Tuple[Tuple[str, str], ...] = (
    ("GTI", f"GTI — Région wallonne : coefficients de Montana par commune, tables "
            f"Quantité-Durée-Fréquence (QDF) et fiche de dimensionnement des ouvrages de "
            f"temporisation et d'infiltration. Données embarquées : millésime {MILLESIME_GTI}."),
    ("ISILL-EP", "ISILL, « Deuxième partie — Le dimensionnement des collecteurs d'eaux "
                 "pluviales » (données hydrologiques, coefficient d'inégale répartition "
                 "spatiale des averses d'orage p. 2.16, coefficients de ruissellement "
                 "p. 2.23)."),
    ("ISILL-V", "ISILL, « Vitesses moyennes d'écoulement dans les collecteurs » (§8 : temps de "
                "concentration, hydrogramme d'un bassin uniforme, hydrogramme d'un réseau de "
                "bassins secondaires)."),
    ("ASTEE", "ASTEE, Mémento technique 2017 — Conception et dimensionnement des systèmes de "
              "gestion des eaux pluviales et de collecte des eaux usées (§III.6 méthode des "
              "pluies ; §III.7 temps de concentration, formule rationnelle)."),
    ("Torricelli", "Hydraulique générale : débit d'un orifice en paroi mince "
                   "(loi de Torricelli)."),
)


AIDE: List[Chapitre] = [
    # ------------------------------------------------------------------ 1
    Chapitre(
        "Prendre en main", "ROCKET_LAUNCH",
        "Ce que fait le logiciel, le parcours d'une étude, la saisie et l'enregistrement.",
        [
            Rubrique("HydroBassin en un coup d'œil", [
                _t("HydroBassin dimensionne et simule des bassins d'orage — temporisation, "
                   "infiltration ou les deux — avec les pluies statistiques du GTI (Région "
                   "wallonne). Il traite un ouvrage isolé, un réseau de bassins en cascade, ou "
                   "de simples bassins versants rejetés à l'exutoire dont on veut connaître "
                   "les débits. Le dimensionnement et la simulation ont chacun leur plaquette "
                   "et leur réseau."),
                _l("Volume à mettre en œuvre, durée de pluie critique et temps de vidange, pour "
                   "quatre scénarios d'évacuation.",
                   "Surface d'infiltration et débit d'ajutage minimaux pour respecter la "
                   "vidange maximale admise.",
                   "Simulation de l'ouvrage réellement construit : remplissage, vidange, "
                   "débordement éventuel, pour une ou plusieurs pluies.",
                   "Débits en fonction du temps de chaque bassin versant, bassin d'orage et "
                   "de l'exutoire ; options pour les grands bassins versants (inégale "
                   "répartition de la pluie, temps de concentration, forme, décalage).",
                   "Dossier complet : classeur Excel recalculable, rapport Word et PDF."),
            ]),
            Rubrique("Le parcours d'une étude", [
                _t("Les plaquettes se suivent dans l'ordre d'une étude. L'Accueil montre "
                   "l'avancement et renvoie à l'étape suivante."),
                _e("Projet — nom, commune, période de retour, source des pluies, contraintes "
                   "du GTI.",
                   "Bassins versants — surfaces par type d'occupation du sol (coefficients du "
                   "GTI), options des grands bassins versants, et raccordement de chaque "
                   "bassin versant dans le réseau de dimensionnement et dans celui de "
                   "simulation. Les bassins versants sont communs aux deux.",
                   "Dimensionnement — son propre réseau : bassins d'orage à dimensionner (un "
                   "scénario chacun) ou existants figés ; sous-plaquettes Réseau, Ouvrage, "
                   "Ajutage et Table QDF. Résultat : les ouvrages minimaux.",
                   "Simulation — son propre réseau : les ouvrages tels qu'ils sont encodés ; "
                   "sous-plaquettes Réseau, Ouvrage, Système et Table QDF. Résultat : le "
                   "comportement du système.",
                   "Synthèse — les deux réseaux côte à côte, et leur rapprochement.",
                   "Pluies GTI — les pluies de la commune.",
                   "Rapport — dossier de dimensionnement ou dossier de simulation."),
                _n("Dans une sous-plaquette qui décrit un ouvrage, la barre du haut choisit le "
                   "bassin d'orage étudié."),
            ]),
            Rubrique("Dimensionnement et simulation : deux plaquettes", [
                _t("Depuis la version 4.0, les deux questions ont chacune leur plaquette et "
                   "leur réseau ; seuls les bassins versants et les données du projet sont "
                   "communs."),
                _l("Dimensionnement — quelles caractéristiques minimales pour que le système "
                   "fonctionne ? Chaque bassin d'orage à dimensionner prend la forme de son "
                   "ouvrage minimal (le plus petit volume qui encaisse la pluie de projet sans "
                   "surverse, pour son scénario), calculé de l'amont vers l'aval : un ouvrage "
                   "reçoit ce que restituent ses amonts minimaux. Un ouvrage existant se "
                   "« fige » : ses caractéristiques réelles sont prises telles quelles, "
                   "débordement compris, et l'aval est dimensionné avec lui.",
                   "Simulation — comment se comporte le système encodé ? Chaque ouvrage tel "
                   "qu'il est (volume, volume sous l'axe de l'ajutage, surface et K du fond, "
                   "ajutage), le réseau entier et l'exutoire, pour la pluie de projet ou les "
                   "pluies de votre choix : volume requis, remplissage, vidange, "
                   "débordement, statut (OK, Limite, Débordement, Non conforme)."),
                _t("Passer de l'une à l'autre : « Reprendre le réseau du dimensionnement » "
                   f"(plaquette Simulation) crée un ouvrage encodé par ouvrage minimal "
                   f"(volume minimal + {_MARGE}, ou exact) ; « Reprendre le réseau de la "
                   "simulation » (plaquette Dimensionnement) fait l'inverse, les exutoires "
                   "encodés devenant les données du dimensionnement. Annulable par Ctrl+Z."),
                _a("Le minimal d'un ouvrage dépend de ses amonts : dans la plaquette "
                   "Dimensionnement, ce sont leurs ouvrages minimaux (ou les ouvrages figés), "
                   "jamais des volumes encodés ailleurs."),
            ], onglet="Dimensionnement"),
            Rubrique("Commencer avec l'exemple", [
                _t("Le bouton « Charger l'exemple » de l'Accueil (ou Ctrl+E) remplit "
                   "l'application avec un réseau complet : deux bassins versants, deux bassins "
                   "d'orage en série, rejet au ruisseau. C'est le moyen le plus rapide de voir "
                   "chaque écran rempli. « Nouveau projet » repart d'une page blanche."),
                _n("Le chapitre « Exemple pas à pas » parcourt cet exemple écran par écran et "
                   "en refait les calculs à la main."),
            ], onglet="Accueil"),
            Rubrique("Saisir des valeurs", [
                _l("Virgule ou point sont acceptés ; les espaces aussi (« 12 500 »). La "
                   "notation scientifique fonctionne : 1e-5 ou 0,00001 pour une perméabilité.",
                   "Une valeur hors de son domaine physique (surface négative, coefficient "
                   "supérieur à 1…) est signalée sous le champ ; le résultat est alors déclaré "
                   "non conforme.",
                   "Les résultats se recalculent pendant la frappe. Les minima (surface "
                   "d'infiltration, ajutage) demandent plus de calcul : ils affichent "
                   "« calcul en cours » une à deux secondes, puis leur valeur.",
                   "Les libellés gris sous les champs donnent la plage usuelle ou la "
                   "référence (cours ISILL, GTI) de la grandeur."),
            ]),
            Rubrique("Enregistrer, reprendre, annuler", [
                _l("Le projet s'enregistre tout seul, une seconde après chaque modification "
                   "(pied de page : « Projet enregistré automatiquement à … »). Il est "
                   "retrouvé au prochain lancement.",
                   "Onglet Projet : « Exporter le projet » écrit un fichier .json à conserver "
                   "ou à transmettre ; « Importer un projet » le recharge, y compris ceux des "
                   "versions précédentes.",
                   "Les projets ouverts ou enregistrés apparaissent dans « Projets récents » "
                   "(Accueil).",
                   "Annuler (Ctrl+Z) et Rétablir (Ctrl+Y) : boutons de la barre du haut. Des "
                   "frappes rapprochées forment un seul pas d'annulation."),
            ], onglet="Projet"),
            Rubrique("Raccourcis clavier", [
                _l("Ctrl+1 à Ctrl+7 : Projet, Bassins versants, Dimensionnement, Simulation, "
                   "Synthèse, Pluies GTI, Rapport.",
                   "Ctrl+H : Accueil. F1 : cette Aide.",
                   "Ctrl+Z / Ctrl+Y : annuler / rétablir.",
                   "Ctrl+E : charger l'exemple.",
                   "Ctrl+N : nouvelle fenêtre sur le même projet (version bureau)."),
            ]),
            Rubrique("Sur téléphone", [
                _l("Le menu (☰) en haut à gauche ouvre la liste des plaquettes ; le menu (⋮) "
                   "en haut à droite regroupe l'exemple, le nouveau projet, le thème et « À "
                   "propos ».",
                   "Les tableaux larges défilent horizontalement ; les graphiques affichent "
                   "leurs valeurs au toucher.",
                   "Sur ordinateur, le bouton lune bascule entre thème clair et sombre."),
            ]),
        ],
    ),
    # ------------------------------------------------------------------ exemple
    Chapitre(
        "Exemple pas à pas", "SCHOOL",
        "Le projet d'exemple écran par écran, chaque résultat recalculé à la main.",
        [
            Rubrique("Le projet : Lotissement Les Sources", [
                _t("L'exemple livré avec le logiciel (« Charger l'exemple » ou Ctrl+E) : un "
                   "lotissement à Bütgenbach et sa voirie de desserte, deux bassins d'orage en "
                   "série — celui du lotissement se déverse dans celui de la voirie, qui "
                   "rejette au ruisseau de la Warche. Période de retour : 25 ans."),
                _t("Les chiffres de ce chapitre sont ceux que l'application affiche ; les "
                   "formules permettent de les refaire à la calculatrice."),
                _i("accueil", "Accueil de l'exemple : 4265 m² actifs ; Dimensionnement : 184,5 m³ "
                              "de volume minimal cumulé ; Simulation : 305,0 m³ encodés, les deux "
                              "ouvrages suffisants. Chaque module a son tableau : ouvrages "
                              "minimaux d'un côté, ouvrages encodés (état, volume encodé, volume "
                              "requis) de l'autre."),
            ], onglet="Accueil"),
            Rubrique("Étape 1 — La pluie de projet", [
                _t("Onglet Projet : commune de Bütgenbach, période de retour 25 ans, formule de "
                   "Montana. Pour les durées de 25 à 6000 min, le GTI donne à Bütgenbach "
                   "a = 871,3 et b = 0,7514 :"),
                _f("i(60 min) = 871,3 × 60^(−0,7514) = 40,2 mm/h",
                   "h(1 h) = 40,2 mm      soit 40,2 × 10 000 / 3600 = 111,6 l/s/ha"),
                _t("C'est la valeur de la ligne « 1 h », colonne « 25 ans », de l'onglet "
                   "Pluies GTI."),
                _i("pluies_gti", "Onglet Pluies GTI : coefficients de Montana de Bütgenbach et "
                                 "hauteurs de pluie (mm)."),
            ], onglet="Pluies GTI"),
            Rubrique("Étape 2 — Les surfaces actives", [
                _f("Lotissement : 1500 m² × 1,0 + 500 m² × 0,15 = 1575 m² actifs (C moyen 0,79)",
                   "Voirie de desserte : 2600 m² × 1,0 + 600 m² × 0,15 = 2690 m² actifs "
                   "(C moyen 0,84)",
                   "Projet : 4265 m² actifs sur 5200 m² (C moyen 0,820)"),
                _t("1,0 : toitures, routes, plans d'eau ; 0,15 : prairies, jardins, pelouses — "
                   "coefficients de ruissellement du GTI."),
                _i("bv_surfaces", "Onglet Bassins versants : la surface active se calcule à la "
                                  "frappe, ligne par ligne."),
            ], onglet="Bassins versants"),
            Rubrique("Étape 3 — Le bassin d'orage du lotissement", [
                _t("Scénario « temporisation et dispersion » : le fond infiltre, un orifice "
                   "calibré évacue le reste. Sol : K = 1·10⁻⁵ m/s sur 120 m² ; ajutage 1,0 l/s."),
                _f("Q_inf = 1000 × 120 × 0,00001 / 2 = 0,6 l/s      Q_s = 0,6 + 1,0 = 1,6 l/s",
                   "Pluie de 3 h 50 (230 min) : h = 56,1 mm",
                   "V = 56,1 × 1575 / 1000 − 1,6 × 230 × 0,06 = 88,4 − 22,1 = 66,3 m³",
                   "Vidange : 66,3 m³ / 1,6 l/s = 41 446 s = 11 h 31"),
                _t("Aucune autre durée de pluie ne demande davantage : 3 h 50 est la durée "
                   "critique, et 66,3 m³ le volume de l'ouvrage minimal. L'ouvrage projeté de "
                   "l'exemple fait 95 m³, dont 10 m³ sous l'axe de son ajutage, qui ne "
                   "s'évacuent que par infiltration — le scénario, lui, suppose l'ajutage au "
                   "fond. Il demande donc 68,1 m³, et les encaisse avec de la réserve."),
            ], onglet="Dimensionnement"),
            Rubrique("Étape 4 — Le bassin d'orage de la voirie, en aval", [
                _t("Il reçoit la voirie (2690 m² actifs) et ce que restitue, dans la plaquette "
                   "Dimensionnement, l'ouvrage minimal du lotissement : son ajutage est au "
                   "fond, il débite 1,0 l/s dès que l'eau arrive. Sol : K = 1·10⁻⁵ m/s sur "
                   "180 m² ; ajutage 2,5 l/s."),
                _f("Q_inf = 1000 × 180 × 0,00001 / 2 = 0,9 l/s      Q_s = 0,9 + 2,5 = 3,4 l/s",
                   "Pluie de 4 h 30 (270 min) : h = 58,4 mm",
                   "Voirie : 58,4 × 2690 / 1000 − 3,4 × 270 × 0,06 = 157,1 − 55,1 = 102,0 m³",
                   "Apport amont pendant la pluie : 1,0 l/s × 270 min × 0,06 = 16,2 m³",
                   "V = 102,0 + 16,2 = 118,2 m³"),
                _t("Le bassin amont continue de débiter après l'averse : son apport est intégré "
                   "pas à pas, sans formule fermée. 118,2 m³ est le volume de l'ouvrage minimal "
                   "de la voirie. Dans la plaquette Simulation, l'ouvrage encodé du lotissement "
                   "(95 m³, dont 10 m³ sous l'axe de son ajutage) ne restitue son 1,0 l/s "
                   "qu'au bout de 31 min, et l'ouvrage encodé de la voirie (210 m³, dont 15 m³ "
                   "sous l'axe) demande 120,6 m³ (étape 7)."),
                _a("L'exemple montre aussi un avertissement : l'ajutage de 2,5 l/s dépasse le "
                   "débit de fuite admissible, 5 l/s/ha × 3200 m² raccordés = 1,6 l/s. Soit on "
                   "réduit l'ajutage, soit — si la surface amont doit être comptée, à convenir "
                   "avec le gestionnaire du cours d'eau — on coche « Compter les bassins "
                   "versants situés en amont… » : 5200 m² raccordés, soit 2,6 l/s admissibles."),
            ], onglet="Réseau"),
            Rubrique("Étape 5 — Comparer les scénarios", [
                _t("Pour le bassin de la voirie, la plaquette Dimensionnement (sous-plaquette "
                   "Ouvrage) compare les quatre "
                   "scénarios du GTI :"),
                _l("Temporisation seule (ajutage 2,5 l/s) : 138,1 m³, pluie de 8 h 30.",
                   "Dispersion seule (infiltration 0,9 l/s) : 247,6 m³, vidange en 76 h 24 — "
                   "non conforme, au-delà de 48 h.",
                   "Temporisation et dispersion : 118,2 m³, pluie de 4 h 30 — le scénario "
                   "retenu.",
                   "Dispersion avec temporisation au-delà d'un seuil (15 m³ sous l'axe) : "
                   "122,2 m³, pluie de 5 h."),
                _i("dim_scenarios", "Les quatre scénarios côte à côte ; un clic sur une carte "
                                    "retient le scénario."),
                _i("dim_courbe", "Volume à maîtriser selon la durée de pluie : le maximum, "
                                 "118,2 m³, est atteint pour 4 h 30."),
            ], onglet="Dimensionnement"),
            Rubrique("Étape 6 — L'ajutage", [
                _f("A = Q / (Cd × √(2 g h)) = 0,0025 / (0,60 × √(2 × 9,81 × 1,00)) "
                   "= 0,000941 m²",
                   "d = √(4 A / π) = 34,6 mm      vitesse dans l'orifice : 2,66 m/s"),
                _t("Le diamètre commercial inférieur le plus proche, 30 mm, délivre 1,879 l/s "
                   "sous 1 m de charge. Un clic sur une ligne de l'abaque en choisit un autre."),
                _i("ajutage", "Onglet Ajutage : 34,6 mm théoriques, 30 mm commercial, et le "
                              "détail du calcul sous les tuiles."),
            ], onglet="Ajutage"),
            Rubrique("Étape 7 — Vérifier l'ouvrage projeté", [
                _t("Le bassin de la voirie tel que construit : 210 m³, dont 15 m³ sous l'axe "
                   "de l'ajutage. Sa pluie la plus défavorable dure 290 min (59,5 mm) : il "
                   "stocke au plus 120,6 m³ (57 % de remplissage) et se vide en 16 h 13, sans "
                   "débordement."),
                _n("120,6 m³ plutôt que 118,2 : l'ouvrage encodé n'est pas l'ouvrage minimal "
                   "— 15 m³ sous l'axe de son ajutage, un amont encodé et non minimal. La "
                   "plaquette Synthèse rapproche les deux chiffres ; le statut porte sur "
                   "l'ouvrage simulé."),
                _i("reel_simulation", "Simulation › Ouvrage : simulation de l'événement "
                                      "critique, apport du bassin amont compris."),
                _i("reel_debits", "Débits entrant et sortant : ruissellement direct, apport du "
                                  "bassin amont (qui se poursuit après la pluie), débit sortant."),
            ], onglet="Bassin réel"),
            Rubrique("Étape 8 — Le système complet", [
                _t("La pluie la plus défavorable pour le système dure 4 h 35 (58,7 mm) : "
                   "68,0 m³ dans le bassin du lotissement, 120,6 m³ dans celui de la voirie. "
                   "En cochant aussi 1 h et 12 h :"),
                _l("1 h (40,2 mm) : 58,1 m³ et 100,2 m³.",
                   "12 h (74,5 mm) : 53,0 m³ et 102,1 m³."),
                _t("Aucune de ces pluies ne fait déborder le réseau. Une courbe par durée montre "
                   "le remplissage de chaque ouvrage."),
                _i("synthese_durees", "Simulation › Système : trois durées de pluie simulées "
                                      "sur tout le réseau."),
            ], onglet="Simulation:Système"),
            Rubrique("Étape 9 — Le dossier", [
                _t("Plaquette Rapport : choisissez le dossier — dimensionnement (ouvrages "
                   "minimaux) ou simulation (système encodé) —, renseignez le bureau d'études, "
                   "cochez les rubriques utiles, puis générez le classeur Excel, le rapport "
                   "Word et le PDF. L'exemple produit un chapitre par bassin d'orage."),
            ], onglet="Rapport"),
        ],
    ),
    # ------------------------------------------------------------------ 2
    Chapitre(
        "Les écrans", "VIEW_QUILT",
        "Ce que contient chaque plaquette et ce qu'on y fait.",
        [
            Rubrique("Accueil", [
                _l("Tuiles : surface active (commune aux deux modules), volume minimal cumulé "
                   "(Dimensionnement), volume encodé et nombre d'ouvrages suffisants "
                   "(Simulation) ; sans bassin d'orage : pointe maximale à l'exutoire et pluie "
                   "la plus défavorable.",
                   "Avancement de l'étude : chaque ligne ouvre la plaquette qui la traite.",
                   "Dimensionnement : un tableau des ouvrages minimaux (volume minimal, vidange, "
                   "scénario) ou existants figés.",
                   "Simulation : un tableau des ouvrages encodés — état (OK, limite, "
                   "surverse…), volume encodé, volume requis. Un clic sur une ligne ouvre "
                   "l'ouvrage dans son module.",
                   "Projet neuf : l'accueil dit par où commencer (les surfaces).",
                   "Points d'attention : toutes les incohérences et réserves relevées par le "
                   "contrôle du projet."),
                _i("accueil", "Accueil du projet d'exemple : surface active, bassins d'orage, "
                              "volumes minimal et encodé, avancement de l'étude."),
            ], onglet="Accueil"),
            Rubrique("Projet", [
                _t("Tout ce qui s'encode dans cette plaquette est commun au dimensionnement et "
                   "à la simulation. Sa dernière section, « Composition du projet », montre ce "
                   "qui est commun (bassins versants, surfaces) puis, côte à côte, ce que chaque "
                   "module en fait : ses bassins d'orage, ses raccordements et ses alertes, "
                   "avec un bouton pour l'ouvrir."),
                _l("Identification : nom, localisation, auteur, remarques — repris dans les "
                   "rapports.",
                   "Pluie de projet : commune (recherche par nom), période de retour "
                   f"({_T_LISTE} ans), source des pluies (Montana ou tables QDF).",
                   f"Contraintes du GTI, communes aux deux modules : vidange maximale "
                   f"({_VIDANGE} par défaut) — que l'ouvrage minimal doit respecter en "
                   "dimensionnement et au-delà de laquelle un ouvrage simulé est non conforme —, "
                   f"coefficient de sécurité sur la perméabilité ({_SECU} par défaut).",
                   "Sauvegarde : exporter / importer le projet."),
                _n(f"Le GTI recommande une période de retour d'au moins {_T_MIN} ans pour le "
                   "dimensionnement : en dessous, l'écran le signale."),
                _i("projet_pluie", "Pluie de projet et contraintes du GTI : Bütgenbach, 25 ans, "
                                   "formule de Montana ; vidange en 48 h au plus, coefficient de "
                                   "sécurité 2 sur K."),
            ], onglet="Projet"),
            Rubrique("Bassins versants", [
                _l("Un bassin versant par zone homogène : nom, point de rejet (« Se rejette "
                   "dans » : un bassin d'orage ou directement l'exutoire), surface de "
                   "référence (parcelle concernée).",
                   "Surfaces par type d'occupation du sol, avec les coefficients de "
                   "ruissellement du GTI ; « Ajouter une surface » pour un type libre, à "
                   "justifier.",
                   "Surface totale, surface active Σ C·S et coefficient moyen se mettent à jour "
                   "à la frappe.",
                   "Volet « Grand bassin versant » : options de répartition de la pluie, de "
                   "temps de concentration et de décalage (voir Fonctions avancées).",
                   "Bouton « Débits » : débit envoyé en fonction du temps, pour chaque durée "
                   "de pluie."),
                _i("bv_surfaces", "Bassin versant « Lotissement » : 500 m² de jardins à 0,15 et "
                                  "1500 m² de toitures et voiries à 1,0, soit 1575 m² actifs."),
            ], onglet="Bassins versants"),
            Rubrique("Dimensionnement — Réseau", [
                _l("Ajouter un bassin d'orage ; pour chacun : nom, « Se déverse vers » (un "
                   "autre bassin ou l'exutoire), scénario, surverse vers le milieu naturel, "
                   "« Ouvrage existant figé », remarque.",
                   "Le calcul va de l'amont vers l'aval : chaque ouvrage à dimensionner prend "
                   "la forme de son ouvrage minimal, et c'est lui que reçoit l'aval. Un ouvrage "
                   "figé garde ses caractéristiques réelles (sous-plaquette Ouvrage) et peut "
                   "déborder vers l'aval, qui est dimensionné en conséquence.",
                   "Tableau : scénario ou rôle, volume minimal, pluie critique, vidange, "
                   "surface d'infiltration et débit d'ajutage minimaux.",
                   "« Reprendre le réseau de la simulation » : mêmes ouvrages et raccordements "
                   "que la plaquette Simulation, leurs exutoires encodés pour données.",
                   "Schéma du réseau : un clic sur un bassin versant, un bassin d'orage, "
                   "l'exutoire ou une flèche ouvre ses débits en fonction du temps."),
                _i("dim_reseau", "Réseau à dimensionner de l'exemple : deux ouvrages minimaux "
                                 "en série, 66,3 m³ puis 118,2 m³ — 184,5 m³ cumulés."),
            ], onglet="Réseau"),
            Rubrique("Dimensionnement — Ouvrage", [
                _l("Sol et exutoire de l'ouvrage étudié : perméabilité K (m/s ou mm/h), "
                   "surface d'infiltration, débit d'ajutage (l/s ou l/s/ha), volume sous l'axe "
                   "pour le scénario « dispersion avec temporisation au-delà d'un seuil ».",
                   "Scénarios étudiés : les quatre scénarios du GTI comparés côte à côte ; le "
                   "scénario retenu est détaillé.",
                   "Tuiles de l'ouvrage minimal : volume minimal, durée de pluie critique, "
                   "surface d'infiltration minimale, débit d'ajutage minimal, temps de vidange.",
                   "Pour un ouvrage existant figé, la sous-plaquette montre ses "
                   "caractéristiques réelles et son comportement.",
                   "Comparaison des périodes de retour : le même ouvrage sous d'autres "
                   "périodes de retour."),
                _i("dim_sol", "Sol et exutoire du bassin de la voirie : K = 1·10⁻⁵ m/s, 180 m² "
                              "d'infiltration, ajutage 2,5 l/s ; les débits qui en découlent "
                              "s'affichent dessous."),
            ], onglet="Dimensionnement:Ouvrage"),
            Rubrique("Simulation — Réseau et ouvrage", [
                _l("Réseau : les ouvrages tels qu'ils sont (ou seront) construits ; tableau du "
                   "statut, du volume encodé, du volume requis, du remplissage et de la "
                   "vidange de chacun. « Reprendre le réseau du dimensionnement » crée un "
                   f"ouvrage encodé par ouvrage minimal (volume minimal + {_MARGE}, ou exact).",
                   "Ouvrage : volume total, volume sous l'axe de l'ajutage (volume mort), "
                   "surface et K du fond, ajutage, charge ; simulation sous son averse "
                   "critique : remplissage et vidange, débits entrant, sortant et débordement.",
                   "« Simuler une ou plusieurs pluies » : cochez des durées à comparer."),
                _i("reel_remplissage", "Remplissage et vidange du bassin de la voirie : le "
                                       "volume culmine à la fin de la pluie (trait vertical), "
                                       "puis décroît ; en pointillé, la capacité et l'axe de "
                                       "l'ajutage."),
            ], onglet="Bassin réel"),
            Rubrique("Table QDF", [
                _t(f"Pour les {_NB_DUREES} durées des tableaux du GTI et toutes les périodes de "
                   "retour, la table indique si l'ouvrage encaisse la pluie sans déborder, et "
                   "quel volume elle demande : l'ouvrage minimal dans la plaquette "
                   "Dimensionnement, l'ouvrage encodé dans la plaquette Simulation. Elle situe "
                   "la protection de l'ouvrage au-delà de la seule pluie de projet."),
                _i("qdf", "Table QDF du bassin de la voirie : 210 m³ encaissent toutes les "
                          "pluies jusqu'à 200 ans ; à 25 ans, la pluie de 6 h demande 119,8 m³ "
                          "(vert : absorbé ; orange : plus de 95 % de la capacité)."),
            ], onglet="Table QDF"),
            Rubrique("Ajutage", [
                _t("Diamètre de l'orifice calibré qui délivre le débit d'ajutage retenu sous la "
                   "charge disponible (loi de Torricelli), diamètre commercial le plus proche, "
                   "courbe débit-charge et abaque des diamètres commerciaux. Le coefficient "
                   "de débit se choisit selon le type d'orifice (paroi mince 0,60, ajutage "
                   "cylindrique 0,82…)."),
                _n("Le débit réel d'un orifice varie avec la charge ; le dimensionnement "
                   "retient le débit à la charge maximale, supposé constant — hypothèse de la "
                   "fiche du GTI."),
                _i("ajutage", "2,5 l/s sous 1 m de charge, orifice en paroi mince : 34,6 mm "
                              "théoriques ; le diamètre commercial inférieur, 30 mm, délivre "
                              "1,879 l/s."),
            ], onglet="Ajutage"),
            Rubrique("Synthèse", [
                _l("Dimensionnement — ouvrages minimaux : nombre d'ouvrages à dimensionner et "
                   "figés, volume minimal cumulé, vidange la plus longue, tableau et schéma.",
                   "Simulation — système encodé : volume encodé total, ouvrages qui "
                   "débordent, pluie la plus défavorable du système, tableau et schéma.",
                   "Rapprochement : pour chaque ouvrage présent dans les deux réseaux, volume "
                   "minimal et volume encodé.",
                   "La simulation du système pour plusieurs durées de pluie est dans "
                   "Simulation › Système."),
                _i("synthese_vue", "Synthèse de l'exemple : ouvrages minimaux (184,5 m³ "
                                   "cumulés) puis système encodé (305,0 m³, aucun "
                                   "débordement)."),
            ], onglet="Synthèse"),
            Rubrique("Pluies GTI", [
                _t("Hauteurs de pluie (mm) et intensités (l/s/ha) de la commune pour chaque "
                   "durée et période de retour, selon la source choisie, et courbes "
                   "intensité-durée-fréquence."),
                _i("pluies_gti", "Bütgenbach : les trois jeux de coefficients de Montana et "
                                 "les hauteurs de pluie ; la colonne de la période de retour "
                                 "du projet est surlignée."),
            ], onglet="Pluies GTI"),
            Rubrique("Rapport", [
                _l("Bureau d'études : nom, coordonnées et logo, gardés d'un projet à l'autre.",
                   "Composition du dossier : activer, désactiver ou réordonner les rubriques ; "
                   "ajouter des rubriques libres (texte, intertitres, images).",
                   "Générer les livrables : classeur Excel (formules vivantes : une surface "
                   "ou un coefficient modifié recalcule les volumes), rapport Word, rapport "
                   "PDF ; choix du dossier de destination."),
                _i("rapport", "Bureau d'études et composition du dossier : chaque rubrique "
                              "se coche, se décoche et se déplace."),
            ], onglet="Rapport"),
        ],
    ),
    # ------------------------------------------------------------------ 3
    Chapitre(
        "Fonctions avancées", "TUNE",
        "Grands bassins versants, débits en fonction du temps, réseaux, scénarios.",
        [
            Rubrique("Grands bassins versants", [
                _t("Volet « Grand bassin versant » de chaque bassin versant (onglet Bassins "
                   "versants). Toutes les options sont désactivées par défaut ; elles ne "
                   "concernent que ce bassin versant."),
                _l("Coefficient d'inégale répartition de la pluie k, appliqué aux pluies "
                   "jusqu'à une durée choisie (averses d'orage : 90 à 120 min au plus) : "
                   "Gaudin sur ce bassin versant, Gaudin sur tout le bassin drainé au point "
                   "de rejet, Frühling (longueur L), ou valeur encodée.",
                   "Temps de concentration t_c, encodé ou calculé (t_ev + L / V), et forme du "
                   "bassin versant : linéaire (rectangle), parabolique (s'élargissant ou se "
                   "rétrécissant vers l'amont), trapèze (largeurs b₀ et b₁).",
                   "Décalage r : arrivée de l'eau retardée (bassin éloigné, conduite "
                   "d'amenée), encodé ou calculé (L / V de la conduite).",
                   "Schéma du bassin vu en plan et allure du débit envoyé, mis à jour à la "
                   "saisie.",
                   "« Équations de Q(t) » : ce que désigne chaque terme, puis le débit par "
                   "morceaux (montée, palier ou phase intermédiaire, décrue), avec les valeurs "
                   "du bassin versant.",
                   "Fenêtre « Débits » : débit de pointe maximal et durée de pluie qui le "
                   "produit."),
                _i("grand_options", "Volet « Grand bassin versant » d'un quartier de 6 ha : k de "
                                    "Gaudin (0,894), forme parabolique, t_c = 25 min, décalage "
                                    "8 min."),
                _i("grand_equations", "Plan du bassin, allure du débit envoyé et équations de "
                                      "Q(t) : d'abord ce que désigne chaque terme (a(u), u, d…), "
                                      "puis les formules avec les valeurs du bassin versant."),
            ], onglet="Bassins versants"),
            Rubrique("Exemple : débit de pointe d'un quartier de 6 ha", [
                _t("Quartier à Bütgenbach, T = 25 ans : 2 ha de toitures et voiries (C = 1,0) "
                   "et 4 ha de jardins (C = 0,15), soit 26 000 m² actifs. Options : k de "
                   "Gaudin, forme parabolique (bassin s'élargissant vers l'amont), t_c = 25 min, "
                   "décalage 8 min."),
                _f("k = S^(−0,0625) = 6^(−0,0625) = 0,894",
                   "Pluie de 18,3 min : h = 27,0 mm, i = 88,5 mm/h ; d = 18,3 / 25 = 0,732",
                   "P = max(a(d), 1 − a(1 − d)) = max(0,732² ; 1 − 0,268²) = max(0,536 ; 0,928) "
                   "= 0,928",
                   "Q_max = k · i · S_active · P = 0,894 × 88,5 / 3600 × 26 000 × 0,928 "
                   "= 530 l/s"),
                _t("La fenêtre « Débits » trouve cette pluie en examinant toutes les durées au "
                   "dixième de minute : 530,2 l/s pour 18,3 min. Plus courte que t_c, sa pointe "
                   "n'atteint que 92,8 % de k · i · S_active, mais son intensité, plus forte, "
                   "l'emporte. Pour un bassin rectangulaire, la pluie la plus défavorable "
                   "durerait exactement t_c."),
                _i("grand_debits", "Débits du quartier : pointe maximale et pluie qui la produit "
                                   "en tête ; une courbe par durée cochée."),
            ], onglet="Bassins versants"),
            Rubrique("Débits en fonction du temps", [
                _t("Bouton « Débits » d'une carte, ou clic sur le schéma du réseau. On coche "
                   "les durées de pluie des tableaux QDF ou l'on en ajoute une ; chaque durée "
                   "ajoute sa courbe."),
                _l("Bassin versant : débit envoyé ; tableau des maxima, de leur instant et "
                   "des volumes.",
                   "Bassin d'orage : débit d'entrée, de sortie (infiltration + ajutage + "
                   "surverse), de remplissage (entrée − sortie) et volume accumulé ; la pluie "
                   "critique est cochée d'office.",
                   "Exutoire : rejets des ouvrages terminaux et ruissellement des bassins "
                   "versants qui y sont raccordés directement."),
                _n("Les courbes sont tracées sans paliers : la pointe affichée est la pointe "
                   "exacte, et le volume accumulé est celui de Simulation › Ouvrage."),
            ]),
            Rubrique("Réseau de bassins d'orage", [
                _l("Un bassin versant se rejette dans un bassin d'orage ou à l'exutoire ; un "
                   "bassin d'orage se déverse dans un autre ou à l'exutoire.",
                   "Ce qu'un ouvrage amont restitue — son ajutage et sa surverse ; ce qu'il "
                   "infiltre est perdu pour l'aval — entre dans l'ouvrage aval et se poursuit "
                   "après la pluie : il est intégré pas à pas.",
                   "« La surverse part vers le milieu naturel » : le trop-plein d'un ouvrage "
                   "intermédiaire ne rejoint pas l'aval.",
                   "« Compter les bassins versants situés en amont dans la surface "
                   "raccordée » : la surface amont entre dans le débit de fuite admissible et "
                   "l'ajutage en l/s/ha.",
                   "Les collecteurs sont supposés transporter tout le débit ; les temps de "
                   "parcours se règlent par bassin versant (décalage)."),
            ], onglet="Réseau"),
            Rubrique("Projet sans bassin d'orage", [
                _t("Supprimez tous les bassins d'orage (ou raccordez les bassins versants à "
                   "« l'exutoire, sans bassin d'orage ») : le projet étudie alors les débits. "
                   "La Synthèse, l'Accueil et les rapports donnent la pointe maximale à "
                   "l'exutoire et la pluie qui la produit. Les rapports (PDF, Word, Excel) "
                   "ajoutent la pointe propre de chaque bassin versant et sa part dans celle de "
                   "l'exutoire, les débits de pointe durée par durée — la pluie la plus "
                   "défavorable insérée à son rang et surlignée — et les hydrogrammes à "
                   "l'exutoire, cette pluie en tête."),
                _t("Exemple, T = 50 ans : un plateau agricole de 12 ha (C = 0,25, forme "
                   "parabolique, t_c = 20 min, décalage 25 min) et un village de 6000 m² "
                   "imperméables, rejetés au ruisseau. Pour une pluie de 30 min (39,8 mm), le "
                   "village envoie 133 l/s dès le début de la pluie ; le plateau atteint "
                   "663,8 l/s à 45 min (25 + 20), quand le village a cessé de ruisseler. La "
                   "pointe maximale à l'exutoire, 883 l/s, vient d'une pluie de 14,8 min."),
                _i("sans_reseau", "Projet sans bassin d'orage : les deux bassins versants "
                                  "rejettent directement à l'exutoire."),
                _i("exutoire", "Débits à l'exutoire pour 30 min, 1 h, 2 h et 6 h : maximum, "
                               "instant et volume de chaque pluie."),
            ], onglet="Réseau"),
            Rubrique("Les quatre scénarios", [
                _l("Temporisation seule : l'ouvrage se vide par l'ajutage.",
                   "Dispersion seule : l'ouvrage se vide par infiltration.",
                   "Temporisation et dispersion : infiltration et orifice calibré ensemble.",
                   "Dispersion avec temporisation au-delà d'un seuil : l'ajutage, placé "
                   "au-dessus du fond, n'intervient qu'au-delà du volume mort."),
                _t("Pour chaque scénario, le logiciel donne le volume, la durée critique, la "
                   "vidange et les minima : la plus petite surface d'infiltration ou le plus "
                   "petit débit d'ajutage qui respectent la vidange maximale. « non requis » "
                   "signifie que l'autre organe suffit déjà."),
            ], onglet="Dimensionnement"),
            Rubrique("Seconde fenêtre (bureau)", [
                _t("Ctrl+N ou le bouton de la barre du haut ouvre une seconde fenêtre sur le "
                   "même projet : par exemple les bassins versants d'un côté, la synthèse de "
                   "l'autre. Une modification dans l'une se voit dans l'autre."),
            ]),
        ],
    ),
    # ------------------------------------------------------------------ 4
    Chapitre(
        "Sources et bases théoriques", "MENU_BOOK",
        "Les grands principes de calcul, leurs hypothèses et leurs limites.",
        [
            Rubrique("Pluies de projet (GTI)", [
                _t("Les pluies sont celles du GTI pour la commune et la période de retour "
                   "choisies, au choix :"),
                _l("Montana : intensité i = a · t^(−b), en mm/h pour t en min, avec trois jeux "
                   "de coefficients selon la durée (moins de 25 min, de 25 à 6 000 min, "
                   "au-delà). La formule est continue : la durée critique se cherche minute "
                   "par minute.",
                   f"Tables QDF : hauteurs de pluie pour {_NB_DUREES} durées (10 min à 30 j), "
                   "restituées telles quelles à ces durées et interpolées en échelle log-log "
                   "entre deux d'entre elles."),
                _t("La pluie de projet est une pluie « en bloc » : son intensité moyenne "
                   "i(D) = h(D) / D est constante pendant toute sa durée D. Les durées "
                   "examinées vont de 10 min à 60 jours, par pas de 5 min."),
            ]),
            Rubrique("Surface active", [
                _f("S_active = Σ Cᵢ · Sᵢ        C_moyen = S_active / Σ Sᵢ"),
                _t("Cᵢ est le coefficient de ruissellement de chaque type de surface (GTI). Le "
                   "cours ISILL recommande de fractionner le bassin versant en surfaces "
                   "homogènes (p. 2.22)."),
            ]),
            Rubrique("Méthode des pluies : volume de dimensionnement", [
                _t("Pour chaque durée de pluie D, le volume à stocker est l'écart entre l'eau "
                   "ruisselée et l'eau évacuée pendant D ; le volume de dimensionnement est le "
                   "plus grand de ces écarts, atteint pour la durée critique :"),
                _f("V(D) = h(D) · S_active / 1000 − Q_s · D · 0,06",
                   "V = max sur D de V(D)      (V en m³, h en mm, S en m², Q_s en l/s, D en min)"),
                _t("Q_s est le débit de sortie (infiltration + ajutage). C'est la méthode de la "
                   "fiche du GTI et la « méthode des pluies » du mémento ASTEE (§III.6), dont "
                   "la forme fermée Vm = 0,06 · b/(1 − b) · Tm · Q_f est retrouvée (tests)."),
                _f("Vidange après la pluie : t = V / Q_s"),
                _n("Ouvrage alimenté par un grand bassin versant (temps de concentration t_c, "
                   "décalage r) : son ruissellement arrive encore après la pluie, jusqu'à "
                   "r + D + t_c. La vidange se compte alors à partir de la fin de l'arrivée de ce "
                   "ruissellement, D + max(r + t_c) sur les bassins versants raccordés à "
                   "l'ouvrage, et non de la fin de la pluie ; ce qui arrive encore ensuite (un "
                   "ouvrage amont qui restitue) la ralentit et est intégré pas à pas. L'écran "
                   "l'indique : « Vidange après la fin du ruissellement »."),
                _a("Mémento ASTEE (§III.6) : quand la durée critique dépasse 24 h (débit de "
                   "fuite de l'ordre de 2 l/s/ha ou moins), la méthode des pluies peut "
                   "sous-dimensionner ; une marge de l'ordre de 20 % ou la méthode des volumes "
                   "est conseillée. Le logiciel l'affiche alors."),
            ]),
            Rubrique("Débits de sortie", [
                _f(f"Infiltration : Q_inf = 1000 · S_inf · K / {_SECU}      (l/s ; S_inf en m², "
                   "K en m/s)"),
                _t(f"Le GTI impose un coefficient de sécurité de {_SECU} sur la perméabilité "
                   "mesurée. L'ajutage délivre un débit régulé, supposé constant dès que le "
                   "niveau dépasse son axe ; il s'encode en l/s ou en l/s/ha de surface "
                   "raccordée."),
                _f("Orifice : Q = Cd · A · √(2 · g · h)      (Torricelli ; A section, h charge "
                   "entre l'axe et le trop-plein)"),
            ]),
            Rubrique("Contraintes du GTI vérifiées", [
                _l(f"Période de retour d'au moins {_T_MIN} ans.",
                   f"Vidange en moins de {_VIDANGE} (réglable), comptée après la pluie — après "
                   "la fin du ruissellement, D + max(r + t_c), pour un ouvrage alimenté par un "
                   "grand bassin versant.",
                   f"Débit d'ajutage au plus égal au débit de fuite admissible : {_FUITE} de "
                   "surface raccordée.",
                   f"Surface d'infiltration : au-delà de {_INF_MAX} de la surface de "
                   "référence, le GTI considère le maximum raisonnable atteint (rejet "
                   "complémentaire à prévoir).",
                   "Perméabilité supérieure à 1e-4 m/s : à vérifier par essai in situ."),
            ]),
            Rubrique("Simulation de l'ouvrage", [
                _t("La simulation suit le volume stocké pas à pas : apport de la pluie et des "
                   "ouvrages amont, infiltration tant qu'il reste de l'eau, ajutage au-delà "
                   "de son axe, surverse au-delà de la capacité. L'intégration est exacte "
                   "entre deux changements de régime : le volume maximal coïncide avec celui "
                   "du dimensionnement."),
                _t("Pour un réseau, la durée « la plus défavorable pour le système » est celle "
                   "qui met le plus de volume en jeu, débordement d'abord ; sans bassin "
                   "d'orage, celle qui donne la plus forte pointe à l'exutoire."),
            ]),
            Rubrique("Grands bassins versants : répartition de la pluie", [
                _t("L'intensité d'une averse d'orage décroît en s'éloignant de son centre ; "
                   "on l'affecte d'un coefficient réducteur k ≤ 1, d'autant plus petit que le "
                   "bassin est grand (cours ISILL, p. 2.16). Seules les averses d'orage sont "
                   "concernées : les pluies longues sont uniformes."),
                _f("Gaudin : k = S^(−0,0625)      (S en ha, k = 1 jusqu'à 1 ha)",
                   "Frühling : k = 1 − 0,005 · √L (ramassé) ; 1 − 0,006 · √(L/2) (allongé : "
                   "S/L ≤ L/2)"),
                _l("M. Nonclercq préconise Frühling avec 0,75 ≤ k ≤ 1 ; le Service technique "
                   "provincial de Liège utilise Gaudin.",
                   "Pour un réseau de bassins secondaires, le cours prend k « correspondant à "
                   "l'ensemble du bassin » (ISILL, §8.6) : option « Gaudin — tout le bassin "
                   "drainé ». Gaudin sur le seul bassin versant réduit moins, dans le sens de "
                   "la sécurité.",
                   f"Le logiciel signale k < {nombre(concentration.K_MINIMUM_RECOMMANDE, 2)} "
                   "et une durée d'application de plus de 120 min."),
            ]),
            Rubrique("Grands bassins versants : temps de concentration", [
                _f("t_c = t_ev + L / V"),
                _l("t_ev, écoulement sur le versant : de l'ordre de 5 min en agglomération "
                   "urbaine, 5 à 15 min en semi-urbain ou rural (ISILL, §8.4.2).",
                   "Terrains non bâtis, cultures, bois : V_ev = (1 à 1,5) · C · √p (m/s, p "
                   "pente en %).",
                   "L / V, écoulement dans le collecteur ; vitesse d'au moins 0,6 m/s "
                   "(auto-curage), au plus 4,5 m/s en béton préfabriqué."),
                _t("Le mémento ASTEE (§III.7.1.2) cite aussi la formule de Kirpich pour les "
                   "petits bassins (0,4 à 80 ha) : t_c = 0,01947 · L^0,77 · I^(−0,385) (t_c en "
                   "min, L en m, I en m/m) ; elle peut servir à encoder t_c directement."),
            ]),
            Rubrique("Grands bassins versants : hydrogramme", [
                _t("Méthode des isochrones, vitesse d'écoulement uniforme : τ minutes après "
                   "l'arrivée des premières eaux, contribue la surface située à moins de "
                   "(τ/t_c) · L de la sortie du bassin versant (L : sa longueur). Pour une "
                   "largeur variant de b₀ (à la sortie) à b₁ (à l'amont) :"),
                _f("a(u) = 2ρ · u + (1 − 2ρ) · u²      u = τ / t_c,  ρ = b₀ / (b₀ + b₁)",
                   "rectangle a = u ; s'élargissant a = u² ; se rétrécissant a = 2u − u²",
                   "Q(t) = Q₀ · [a((t − r)/t_c) − a((t − r − D)/t_c)],   Q₀ = k · i(D) · "
                   "S_active"),
                _l("Bassin uniforme (rectangle) : hydrogramme trapézoïdal de base D + t_c, "
                   "pointe Q₀ si D ≥ t_c et Q₀ · D/t_c sinon ; la pluie la plus défavorable "
                   "dure t_c (ISILL §8.3 à §8.5 ; ASTEE, figure 19).",
                   "Autres formes : la pluie la plus défavorable peut être plus courte que t_c "
                   "(logiciel : recherche au dixième de minute).",
                   "Réseau de bassins secondaires : les hydrogrammes, décalés du temps "
                   "d'écoulement, s'additionnent ; le maximum n'est pas forcément atteint pour "
                   "le t_c total (ISILL §8.6).",
                   "Le volume ruisselé reste k · h · S_active : la forme ne fait qu'étaler "
                   "l'eau dans le temps. Le calcul intègre par paliers portant chacun le débit "
                   "moyen exact de son intervalle.",
                   "Le ruissellement finit d'arriver à r + D + t_c : la vidange de l'ouvrage se "
                   "compte à partir de D + max(r + t_c), pas de la fin de la pluie."),
                _t("Ce que désignent les termes (repris, avec les valeurs du bassin versant, "
                   "sous « Équations de Q(t) ») :"),
                _l(*[f"{symbole} : {sens}" for symbole, sens in concentration.notations()]),
            ]),
            Rubrique("Limites et précautions", [
                _l("Formule rationnelle : en général limitée à quelques dizaines d'hectares ; "
                   "au-delà elle surestime les débits (ASTEE §III.7.1.3.1). Le logiciel le "
                   f"signale au-delà de {nombre(concentration.SURFACE_RATIONNELLE_MAX_HA, 0)} "
                   "ha.",
                   "Pour un bassin étendu, le cours ISILL (§8.6) demande de vérifier aussi une "
                   "pluie de longue durée (plus de 90 à 120 min) sur sol gelé ou détrempé, "
                   "avec les coefficients « pluies de longue durée » (p. 2.23) et k = 1. Le "
                   "logiciel utilise un seul coefficient par surface : faites cette "
                   "vérification sur une copie du projet.",
                   "La pluie est en bloc : aucun hyétogramme variable n'est modélisé.",
                   "Les collecteurs sont supposés suffisants ; le laminage dans les conduites "
                   "n'est pas modélisé, seul un décalage pur peut être encodé.",
                   "Les résultats ne valent que pour les données encodées : coefficients, "
                   "perméabilité (essai in situ) et débit de fuite admissible restent de la "
                   "responsabilité de l'auteur de projet."),
            ]),
            Rubrique("Références", [
                _l(*[texte for _, texte in REFERENCES]),
                _n("Les calculs sont contrôlés par une batterie de tests recalculant à la main "
                   "les cas de la fiche du GTI, des cours ISILL et du mémento ASTEE (écarts "
                   "inférieurs à 0,05 %)."),
            ]),
        ],
    ),
]


def rubriques() -> List[Tuple[Chapitre, Rubrique]]:
    return [(c, r) for c in AIDE for r in c.rubriques]


def _sans_accents(texte: str) -> str:
    import unicodedata

    return "".join(ch for ch in unicodedata.normalize("NFD", texte.lower())
                   if unicodedata.category(ch) != "Mn")


def chercher(requete: str) -> List[Tuple[Chapitre, Rubrique]]:
    """Rubriques contenant tous les mots de la requête (sans casse ni accents)."""
    mots = [m for m in _sans_accents(requete).split() if m]
    if not mots:
        return rubriques()
    return [(c, r) for c, r in rubriques()
            if all(m in _sans_accents(r.texte()) for m in mots)]
