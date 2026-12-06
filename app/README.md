# HydroBassin Pro 4.0 — dimensionnement et simulation de réseaux de bassins d'orage

Application de dimensionnement et de vérification de **réseaux de bassins d'orage** par la
**méthode rationnelle**, à partir des **pluies statistiques du GTI** (Guide Technique
d'Infiltration, Région wallonne) embarquées dans l'application.

Un projet décrit autant de **bassins versants** et de **bassins d'orage** que nécessaire, et
leurs raccordements : chaque bassin versant se déverse dans un seul bassin d'orage, chaque
bassin d'orage dans un autre bassin ou à l'exutoire. Un projet à un seul bassin reste ce
qu'il était.

Livrables : **APK Android** et **installateur Windows**, à partir d'un code unique
(Python + [Flet](https://flet.dev)).

![Icône](src/assets/icon.png)

## Corrections de HydroBassin Pro 4.0.2 (test complet)

Test complet de l'application (prompt `prompts/test_complet_hydrobassin_v4.md`) : 35
configurations × 2 modules, intégrateur de référence indépendant, bilan de masse,
propriétés aléatoires, calculs à la main, 70 dossiers PDF/Word et 70 classeurs Excel
recalculés par LibreOffice.

* **Excel — table QDF** : pour un ouvrage alimenté par un amont (ou gardant de l'eau sous
  l'axe de l'ajutage), la formule de la méthode des pluies sous-estimait le volume requis
  (voirie de l'exemple, 6 h, T = 200 ans : 171,1 m³ au lieu de 209,9 m³). Le classeur reprend
  alors les volumes de l'application (signalés) ; la formule reste là où elle est exacte.
* **Excel — feuille Réseau** : le « récapitulatif recalculé » additionnait volume propre et
  apport amont (un majorant) et en tirait un verdict faux (« NON » pour l'ouvrage minimal de
  la voirie). Chaque module juge désormais avec son propre critère (volume requis simulé en
  Simulation) ; le Dimensionnement montre la part due à l'amont, sans verdict.
* **Excel — précision** : les valeurs reprises de l'application ne sont plus arrondies au
  dixième (un ouvrage de 116,297 m³ était déclaré insuffisant face à « 116,3 »).
* **Excel — validations** : elles refusent désormais réellement une valeur interdite (le
  message d'erreur était désactivé).
* **Dossiers** : arbre du réseau propre au module (plus de « minimum » en Simulation), pas de
  comparaison de scénarios pour un ouvrage existant figé, « Aucun volume nécessaire » au lieu de
  « NON ENCODE » pour un ouvrage minimal nul, ligne « déborde » non répétée, en-tête de
  tableau PDF jamais orphelin et répété après un saut de page.
* **Deux fenêtres** (bureau) : une fenêtre d'arrière-plan ne fait plus basculer le module
  actif de l'autre ; un ouvrage créé dans un module reçoit un identifiant unique sur les deux
  réseaux ; l'Accueil ne change plus le module actif.
* **Accueil** : l'étape « Vérifier le système simulé » ne dépend plus du scénario caché.
* **Thème sombre** : les cartes Dimensionnement / Simulation de la plaquette Projet, les
  tuiles et les textes bleus (contraste d'environ 2,4:1 sur fond sombre) suivent désormais
  la couleur primaire du thème. En Simulation, la composition du dossier signale les
  rubriques propres au dimensionnement.

## Corrections de HydroBassin Pro 4.0.1

* **Simulation — volume requis** : un ouvrage ajouté en Simulation (ajutage seul, par
  exemple) affichait « aucune vidange » et pas de volume requis dans l'étiquette, le schéma
  et les tableaux, alors que la simulation l'avait calculé. Ces affichages lisaient le
  scénario de dimensionnement, caché dans ce module ; ils lisent désormais la simulation de
  l'ouvrage encodé (contrôle à la main : 10 000 m² actifs, ajutage 5 l/s, T = 25 ans →
  532,3 m³ à 9 h 45).
* **Rapidité** : le module Simulation ne calcule plus les minima d'infiltration et
  d'ajutage, qu'il n'affiche pas (trois quarts du temps de chaque recalcul) — environ 3,5 fois
  plus rapide à chaque saisie.
* **Bassin versant ajouté dans un module** : dans l'autre réseau, il se rejette à l'exutoire au
  lieu de n'être raccordé « nulle part » (alerte injustifiée).
* **Logo** : la pastille porte le chiffre 4.
* **Accueil sans mélange des modules** : une tuile commune (surface active), une tuile
  Dimensionnement (volume minimal cumulé) et une tuile Simulation (volume encodé, ouvrages
  suffisants, colorée par la seule simulation) ; deux tableaux distincts, ouvrages minimaux et
  ouvrages encodés, au lieu d'un tableau « Minimal | Encodé / requis ». Les alertes disent de
  quel module elles viennent. Un projet neuf dit par où commencer.
* **Plaquette Projet** : elle dit ce qui est commun aux deux modules, puis montre côte à côte
  ce que font le Dimensionnement et la Simulation (ouvrages, raccordements, alertes), avec un
  bouton pour ouvrir chacun.
* **Téléphone** : titre de la plaquette en entier (« Dimensionnement »), commune et période
  de retour lisibles dans l'entête, « Rétablir » dans le menu ⋮.
* **Vocabulaire** : la sous-plaquette Système de la Simulation parle de « pluie la plus
  défavorable » et d'« ouvrages simulés », plus de « pluie dimensionnante ».

## Nouveautés de HydroBassin Pro 4.0

Le **dimensionnement** et la **simulation** sont deux plaquettes séparées, chacune avec son
propre réseau de bassins d'orage. Les **bassins versants** (surfaces, options des grands
bassins versants) et les **données du projet** (commune, pluie, contraintes du GTI) leur
sont communs et ne s'encodent qu'une fois ; le raccordement de chaque bassin versant se
choisit pour chacun des deux réseaux.

| Plaquette | Sous-plaquettes | Question |
|---|---|---|
| Accueil, Projet, Bassins versants | — | communes aux deux modules |
| **Dimensionnement** | Réseau · Ouvrage · Ajutage · Table QDF | quelles caractéristiques minimales pour que le système fonctionne ? |
| **Simulation** | Réseau · Ouvrage · Système · Table QDF | comment se comporte le système encodé ? |
| Synthèse | — | les deux réseaux côte à côte, et leur rapprochement |
| Pluies GTI, Rapport, Aide | — | dossier de dimensionnement **ou** de simulation |

* **Réseau de dimensionnement** : chaque bassin d'orage est *à dimensionner* (il prend la
  forme de son ouvrage minimal, selon son scénario, calculé de l'amont vers l'aval : un
  ouvrage reçoit ce que restituent ses amonts minimaux) ou *existant figé* (ses
  caractéristiques réelles sont prises telles quelles, débordement compris, et l'aval est
  dimensionné avec lui). Il n'y a plus d'« ouvrage encodé » dans ce module.
* **Réseau de simulation** : les ouvrages tels qu'ils sont (ou seront) construits ; rien n'y
  est dimensionné.
* **« Reprendre le réseau du dimensionnement »** (Simulation) crée un ouvrage encodé par
  ouvrage minimal (volume minimal + 10 %, ou exact) ; **« Reprendre le réseau de la
  simulation »** (Dimensionnement) fait l'inverse. Annulables (Ctrl+Z).
* **Dossiers propres à chaque module** : le dossier de dimensionnement ne parle que
  d'ouvrages minimaux et d'existants figés (bandeau « volume minimal cumulé », tableau
  « V minimal », conclusion par ouvrage minimal) ; le dossier de simulation ne parle que
  du système encodé (bandeau « volume encodé total · ouvrages suffisants », tableau
  « V encodé / V requis / remplissage / statut », pluie la plus défavorable du système
  simulé). Le classeur Excel indique en tête le réseau dont il est issu.
* Fichier de projet version 4 : la clé `systeme` reste le réseau d'ouvrages encodés (lisible
  par la version 3) ; `dimensionnement` s'y ajoute. Un projet de version 3 s'ouvre : il
  devient le réseau de simulation tel quel et le point de départ du dimensionnement.
* Exemple : le bassin de la voirie demande **118,2 m³** en dimensionnement (amont minimal,
  ajutage au fond) contre 116,3 m³ lorsque l'amont était l'ouvrage encodé de 95 m³.

## Nouveautés de HydroBassin Pro 3.0

Options **« grand bassin versant »**, réglées bassin versant par bassin versant (onglet
Bassins versants, volet repliable « Grand bassin versant ») et **toutes désactivées par
défaut** : un projet existant donne exactement les mêmes résultats qu'avec Pro 2.0.

* **Coefficient d'inégale répartition de la pluie k** (cours ISILL, p. 2.16), appliqué
  jusqu'à une durée de pluie choisie (60 min par défaut) :
  * Gaudin k = S^-0,0625 sur la surface du bassin versant (k = 1 jusqu'à 1 ha) ;
  * Gaudin sur **tout le bassin drainé** au point de rejet, ouvrages amont compris —
    « K correspondant à l'ensemble du bassin » (ISILL §8.6) ;
  * Frühling (préconisé par M. Nonclercq) : k = 1 − 0,005·√L (bassin ramassé) ou
    1 − 0,006·√(L/2) (allongé, largeur moyenne S/L ≤ L/2), borné à 0,75 ≤ k ≤ 1 ;
  * valeur encodée.
* **Temps de concentration** — méthode des isochrones, vitesse d'écoulement uniforme
  (u = t / t_c) ; surface contributive a(u) selon la forme du bassin versant :
  * **linéaire** a = u — bassin rectangulaire uniforme ;
  * **parabolique** a = u² — bassin (triangle) qui s'élargit vers l'amont ;
  * **parabolique, rétrécissement** a = 2u − u² — bassin (triangle) qui se rétrécit
    vers l'amont ;
  * **trapèze** a = 2ρ·u + (1 − 2ρ)·u², ρ = b₀ / (b₀ + b₁), largeurs b₀ à l'exutoire et
    b₁ à l'amont encodées, longueur L encodée pour contrôler la surface
    ((b₀ + b₁)/2 · L comparé à la surface encodée, alerte au-delà de 10 %). Les trois
    lois précédentes en sont des cas particuliers (ρ = ½, 0 et 1), retrouvés au bit près.

  Un **décalage** r (bassin versant éloigné, conduite d'amenée : r encodé, ou L / V)
  se combine à n'importe quelle loi. t_c est **forcé** (encodé) ou **calculé** :
  t_c = t_ev + L / V, avec le détail du calcul affiché.
* **Équations de Q(t)** par morceaux, affichées à la demande (bouton « Équations de
  Q(t) » du volet) avec les valeurs du bassin versant : cas D > t_c (montée, palier,
  décrue) et D ≤ t_c (montée, phase intermédiaire, décrue), et pointe d'une pluie
  courte Q₀ · max(a(d), 1 − a(1 − d)), d = D / t_c. Vérifiées contre une sommation
  indépendante par bandes (`tests/test_formes.py`).
* **Débit de pointe maximal** d'un grand bassin versant et **durée de pluie associée**,
  affichés dans sa fenêtre « Débits » (et la courbe de cette pluie tracée d'office) :
  recherche sur toutes les pluies de 10 min et plus, au dixième de minute, de
  Q_max(D) = k · i(D) · S_active · P(D / t_c). Bassin rectangulaire : D = t_c ; triangle
  et loi de Montana i ∝ D^-b : D = 2(1 − b)/(2 − b) · t_c, plus court que t_c (contrôlé
  par les tests).
* Un **schéma** montre, pour les réglages choisis, la forme du bassin versant et
  l'allure de l'hydrogramme qu'il envoie.
* Repères du cours ISILL affichés à la saisie (t_ev ≈ 5 min en urbain, 5 à 15 min en
  semi-urbain ou rural ; V_ev = (1 à 1,5)·C·√p ; vitesse en collecteur 0,6 à 4,5 m/s) et
  avertissements quand k descend sous 0,75 (borne de Nonclercq) ou s'applique au-delà
  des averses d'orage (90 à 120 min). La formule de Gaudin reproduit le tableau du cours.
* **Audit n° 5 — grands bassins versants** (`tests/test_audit_isill_astee.py`) : tableaux
  de Gaudin et de Frühling du cours ISILL, hydrogramme d'un bassin uniforme (§8.3 à §8.5 :
  Q_max = i·k·S·C·min(t_p, t_c)/t_c, base t_p + t_c, pluie déterminante = t_c), réseau de
  bassins secondaires décalés (§8.6), exemple de formule rationnelle et forme fermée de
  la méthode des pluies du mémento ASTEE 2017 (§III.6, éq. 13 à 16), grand bassin rural
  de 80 ha contre un intégrateur indépendant. Avertissements tirés de l'ASTEE : durée
  critique au-delà de 24 h (marge de l'ordre de 20 %), bassin versant au-delà de quelques
  dizaines d'hectares (domaine de la formule rationnelle, vérification « pluie de longue
  durée » du cours ISILL).
* **Audit n° 6 — ingénieur découvrant le logiciel** : deux projets recalculés de façon
  indépendante (bassin isolé à Namur : quatre scénarios, minima, bassin réel, table QDF,
  ajutage ; réseau à Liège avec grand bassin versant) et classeur recalculé sous
  LibreOffice — tous conformes. Corrigés : **dimensionnement (ouvrage minimal) et
  vérification (ouvrage projeté) séparés** à l'écran comme au dossier, statut issu de la
  simulation de l'ouvrage projeté, passerelles qui laissent une réserve réelle de 10 %,
  **ouvrages existants** ; une **saisie refusée** ne laisse plus d'étape intermédiaire dans
  le projet ; la conclusion du dossier vérifie l'ouvrage projeté ; lisibilité en mode sombre
  (`tests/test_ouvrage_encode.py`, `tests/test_saisie.py`, `tests/test_audit6.py`).
* **Audit d'ingénieur** : 54 contrôles calculés à la main (pluies, quatre scénarios,
  minima, ajutage, bassin réel, table QDF, réseau en cascade, grands bassins versants)
  contre la fiche GTI officielle et le cours — écart maximal 0,04 %. Les cas essentiels
  sont rejoués à chaque build (`tests/test_audit_ingenieur.py`).
* Débit d'un bassin versant étendu : Q(t) = k · i · S_active · [a(t − r) − a(t − r − D)].
  Le volume ruisselé reste k · h · S_active ; le volume à stocker est obtenu par
  **intégration pas à pas** de cet hydrogramme (balayage des durées de pluie, affiné
  autour du maximum et de la durée limite de k), validée contre un intégrateur
  indépendant (écart ≤ 0,03 %).
* **Débits en fonction du temps, objet par objet** : un clic sur un bassin versant, un
  bassin d'orage, l'exutoire ou la pointe d'une branche du **schéma du réseau** (onglets
  Réseau et Synthèse), ou le bouton « Débits » de sa carte, ouvre ses courbes. On coche
  les durées de pluie des tableaux QDF ou l'on en ajoute une : chaque durée ajoute sa
  courbe. Bassin versant : débit envoyé au bassin ; bassin d'orage : débit d'entrée, de
  sortie, de remplissage et volume accumulé ; exutoire : débit rejeté. Un tableau donne,
  pour chaque durée, la pluie, le maximum et l'instant où il est atteint. Les courbes
  sont **lisses** : Q(t) d'un bassin versant est évalué exactement (charnières
  comprises, la pointe affichée est la pointe exacte) ; celles d'un bassin d'orage
  passent par des pas de calcul fins et gardent verticaux les fronts réels. Le volume
  accumulé reste celui du moteur, identique à l'écran « Bassin réel ».
* **Synthèse, simulation du système complet** : plusieurs durées de pluie à la fois
  (pastilles des durées QDF, « la plus défavorable », durée libre) ; tableau par durée
  et par ouvrage, une courbe par durée pour le remplissage de chaque ouvrage et pour le
  débit à l'exutoire.
* **Réactivité** : les minima (surface d'infiltration, ajutage), trente fois plus
  coûteux que le volume, sont calculés en arrière-plan ; le volume s'affiche aussitôt
  (« Retenir minimum + 10 % » compris) et les minima suivent (« calcul en cours »). Les
  rapports, eux, les calculent toujours entièrement.
* **Graphiques** : débits entrants (décomposés par bassin versant étendu et par
  ouvrage amont), débits sortants, débordement et volume stocké en fonction du temps —
  à l'écran (Bassin réel), dans les dossiers PDF et Word, et dans le classeur Excel
  (nouvel onglet « Simulation », séries et graphiques natifs).
* Dossiers PDF et Word : section « Bassins versants étendus » (méthode et paramètres
  retenus). Classeur : les volumes concernés viennent du moteur et sont signalés.
* Génération des rapports nettement plus rapide (les chapitres par ouvrage ne sont
  plus recalculés pour chaque format).
* Logo marqué d'une pastille « 3 » pour le distinguer de Pro 2.0 sur le téléphone.
* **Ouvrage étanche à ajutage surélevé** : sans infiltration, le volume sous l'axe de
  l'ajutage ne peut pas se vider ; c'est un plan d'eau permanent. La simulation de
  l'ouvrage construit (bassin réel, table QDF, synthèse, réseau) le prend désormais plein
  au début de la pluie et compte la vidange jusqu'au retour à l'axe, au lieu d'annoncer une
  vidange infinie et un ouvrage « non conforme » (note affichée à l'écran et au dossier).
  Les scénarios de dimensionnement ne changent pas : « dispersion avec temporisation
  au-delà d'un seuil » suppose toujours ce volume infiltré. Vidanges infinies écrites en
  français (« jamais »), plus de « inf h » ; statut « non conforme » en rouge dans le
  dossier (`tests/test_volume_mort.py`).
* **Vidange d'un ouvrage alimenté par un grand bassin versant** : le ruissellement
  arrive encore après la pluie, jusqu'à r + D + t_c ; le temps de vidange se compte donc
  à partir de la fin de son arrivée, **D + max(r + t_c)** sur les bassins versants
  raccordés à l'ouvrage, et non de la fin de la pluie (dimensionnement, minima
  d'infiltration et d'ajutage, simulation, table QDF, contrôle des 48 h). Ce qu'un
  ouvrage amont restitue ensuite reste intégré comme un apport qui ralentit la vidange.
  Libellé « Vidange après la fin du ruissellement » et origine affichés ; vérifié contre
  un réservoir intégré à pas fin (`tests/test_vidange_grands_bassins.py`).
* **Ce que désignent les termes** : le volet « Équations de Q(t) » commence par la
  signification de chaque terme — t, D, h(D), i(D), S_active, k, Q₀, Q(t), r, t_c,
  u = (t − r)/t_c, a(u) (fraction de la surface active à moins de u · t_c de parcours de
  la sortie, avec la forme propre au bassin versant), ρ, d = D/t_c, a(u) − a(u − d) et
  les phases. Même liste dans l'Aide et, en version générale, dans les dossiers PDF et
  Word sous la méthode des grands bassins versants (`concentration.notations`).
* **Dossier d'un projet sans bassin d'orage** (PDF, Word, Excel) : la **pluie qui
  produit le débit maximal à l'exutoire** et ce débit, en tête du dossier et dans un
  chapitre dédié (hauteur, intensité, instant de la pointe, volume ruisselé), la pointe
  propre de chaque bassin versant et sa part dans celle de l'exutoire (leur somme redonne
  la pointe), le graphique des débits de chaque bassin versant pour cette pluie ; dans le
  tableau des débits par durée, cette pluie s'insère à son rang, surlignée (« pointe
  max »), et sa courbe ouvre les hydrogrammes à l'exutoire. Même recherche que l'écran
  de synthèse (toutes les pluies de 10 min et plus, au dixième de minute). Récapitulatif
  de l'onglet Rapport adapté (`tests/test_rapport_sans_ouvrage.py`).
* **Rubrique « Aide »** (dernier onglet, bouton ? de la barre du haut ou **F1**) : prise
  en main, écran par écran, fonctions avancées, sources et bases théoriques (GTI, cours
  ISILL, mémento ASTEE), avec recherche sans accents et renvoi vers l'onglet décrit.
  Chaque écran est illustré d'une **capture** (cliquer pour l'agrandir), et le chapitre
  **« Exemple pas à pas »** refait à la main les calculs du projet d'exemple : pluie de
  Montana, surfaces actives, volumes des deux bassins (apport amont compris), quatre
  scénarios, ajutage, ouvrage construit, système complet. Deux autres exemples chiffrés :
  la pointe d'un quartier de 6 ha (k de Gaudin, forme parabolique) et un projet sans
  bassin d'orage. Le contenu vit dans `bassin/aide.py` ; `tests/test_aide.py` recalcule
  chaque chiffre avec le moteur, vérifie les onglets cités et la présence des captures
  (`src/assets/aide`, 600 Ko). Le diagnostic reste accessible depuis « À propos ».

## Nouveautés de HydroBassin Pro 2.0

* **Tableau de bord d'accueil** : avancement de l'étude étape par étape, état de chaque
  bassin d'orage, points d'attention, projets récents — chaque ligne ouvre l'écran
  concerné. **Ctrl+H** y revient de partout.
* **Annuler / Rétablir** (Ctrl+Z / Ctrl+Y, boutons dans l'entête) sur toutes les
  modifications du projet ; les frappes rapprochées forment un seul geste.
* **Projets récents** rouverts d'un clic, mémorisés sur le poste.
* **Dupliquer** un bassin d'orage ou un bassin versant pour étudier une variante.
* **Comparaison des périodes de retour** (10, 25, 50, 100 ans) dans l'onglet
  Dimensionnement, reprise au dossier si on coche la rubrique.
* Dossier PDF et Word : **sommaire** paginé, **logo et coordonnées du bureau d'études**
  en tête (encodés une fois, pour tous les projets).
* Nouveau logo, version et date affichées dans l'entête, le pied de fenêtre et la
  fenêtre « À propos » (clic sur le logo).

## Ce que fait l'application

| Onglet | Contenu |
|---|---|
| **Projet** | Identification, commune (574 communes, dont les 262 communes wallonnes), période de retour (2 → 200 ans), contraintes du GTI, sauvegarde |
| **Bassins versants** | Autant de bassins versants nommés que nécessaire, chacun avec ses surfaces, ses coefficients de ruissellement du GTI et le bassin d'orage auquel il se raccorde |
| **Réseau** | Les bassins d'orage, leurs raccordements (vers un autre bassin ou l'exutoire), la destination de leur **surverse**, et pour chacun : volume minimal sans surverse, surface d'infiltration minimale, ajutage minimal, temps de vidange. **Dimensionnement en cascade** de l'amont vers l'aval |
| **Dimensionnement** | Pour l'ouvrage choisi : vitesse d'infiltration K (en **m/s**, équivalent mm/h complété tout seul), débit d'ajutage (en **l/s** ou **l/(s·ha)**, au choix), volume sous l'ajutage pour le scénario à orifice surélevé ; comparaison des **4 scénarios** |
| **Bassin** | Encodage de l'ouvrage choisi (volume tampon, volume sous l'ajutage, surface de dispersion, débit d'ajutage) et **simulation** d'une ou plusieurs durées de pluie à la fois |
| **Table QDF** | Tableau récurrences × durées : quelles pluies l'ouvrage encaisse sans déborder |
| **Ajutage** | Dimensionnement de l'orifice (Torricelli), abaque des diamètres commerciaux — le diamètre commercial reste facultatif |
| **Synthèse** | **Schéma du réseau** — bassins versants, bassins d'orage, raccordements, données de chaque ouvrage, pluie dimensionnante, vidange maximale admise — et **simulation du système complet** |
| **Pluies GTI** | Tables QDF en mm et en l/s/ha, coefficients de Montana, courbes IDF |
| **Rapport** | Génération du dossier en **Excel (avec formules vivantes)**, **Word** et **PDF**, synthèse du réseau comprise, avec un **plan que l'on compose** (rubriques, texte, images) |

### Les quatre scénarios étudiés

1. **Temporisation seule** (sans dispersion) — seul l'orifice calibré évacue.
2. **Dispersion seule** (sans exutoire ajuté) — toute l'eau s'infiltre.
3. **Temporisation et dispersion** — infiltration par le fond **+** orifice calibré.
4. **Dispersion seule avec temporisation au-delà d'un seuil** — orifice surélevé : sous
   l'axe de l'orifice, seule l'infiltration évacue ; au-dessus, l'ajutage s'y ajoute.

Chaque bassin d'orage du réseau a son propre scénario : rien n'oblige un ouvrage infiltrant
en tête de réseau et un ouvrage étanche à l'exutoire à être traités de la même façon.

### Le réseau

* Un **bassin versant** se raccorde à **un seul** bassin d'orage ; un bassin d'orage en
  reçoit autant qu'on veut.
* Un **bassin d'orage** se déverse dans un autre bassin d'orage ou à l'**exutoire**.
* Sa **surverse** part vers le bassin aval, sauf si l'utilisateur coche qu'elle rejoint le
  **milieu naturel** — auquel cas elle quitte le réseau et n'aggrave plus rien en aval.
* Les collecteurs sont supposés véhiculer tout le débit et les **temps de parcours sont
  négligés**, comme dans les versions précédentes.
* Ce que chaque ouvrage **infiltre** est perdu pour l'aval ; ce qu'il restitue par son
  ajutage, et son trop-plein éventuel, arrivent au bassin suivant.

Le **dimensionnement en cascade** calcule de l'amont vers l'aval : un ouvrage amont
correctement dimensionné ne surverse plus, et l'ouvrage aval s'en trouve allégé.

## Deux fenêtres à la fois (Windows)

Sur le bureau, **Ctrl+N** ou le bouton « Nouvelle fenêtre » ouvre une seconde fenêtre sur le
même projet — comme la commande « Nouvelle fenêtre » d'un tableur. On peut ainsi modifier une
valeur dans un onglet et en voir l'effet dans un autre, côte à côte. La fenêtre
supplémentaire se referme seule, sans arrêter l'application.

Techniquement, Flet fait tourner l'application de bureau derrière un petit serveur local :
la seconde fenêtre est une seconde vue native branchée sur la même session, donc sur le même
projet en mémoire. Sur Android et dans la version web, la fonctionnalité n'a pas de sens et
n'est pas proposée.

## Reprendre le développement ailleurs

[docs/reprise.md](docs/reprise.md) donne le point de départ pour poursuivre ce projet dans
une autre session : commit de référence, carte du code, invariants à ne pas casser, tests à
lancer avant compilation.

## Méthode de calcul

Voir [docs/methode.md](docs/methode.md) pour le détail (formules, hypothèses, règles du GTI).
En résumé, pour chaque durée de pluie *t* :

```
V_ruisselé(t) = h(t) [mm] × S_pondérée [m²] / 1000            [m³]
V_évacué(t)   = Q_sortie [l/s] × t [min] × 60 / 1000          [m³]
V_à_maîtriser = max( V_ruisselé(t) − V_évacué(t) , 0 )        [m³]
```

Le volume de dimensionnement est le maximum sur l'ensemble des durées (10 min → 60 jours,
pas de 5 min), ce qui donne la **durée de pluie critique**.

Deux cas sortent de cette formule fermée et sont traités par intégration exacte, pour que
le tableau des scénarios ne puisse pas contredire la vérification de l'ouvrage : l'ajutage
surélevé (tant que le niveau n'atteint pas son axe, seule la dispersion évacue) et
l'**apport des ouvrages amont**, qui varie dans le temps et se poursuit après l'averse.

### Vérification

Le moteur est confronté à **deux modèles de référence indépendants**, écrits à partir de la
physique seule et sans aucun code partagé avec l'application :

* `app/tests/test_reference.py` — un bassin isolé, simulé à très petits pas. Volume à mettre
  en œuvre, temps de vidange, volume stocké, débordement et courbe entière y sont comparés.
  Campagne aléatoire : `HYDROBASSIN_CAMPAGNE_REFERENCE=120`.
* `app/tests/test_reseau.py` — un **réseau** simulé pas à pas, ouvrage par ouvrage. Il
  vérifie aussi qu'un réseau réduit à un ouvrage rend **au dernier bit** ce que rendait le
  moteur du bassin isolé. Campagne aléatoire : `HYDROBASSIN_CAMPAGNE_RESEAU=40`.

## Utilisation en développement

```bash
pip install -r requirements.txt
python src/main.py            # application de bureau
flet run --web src/main.py    # dans le navigateur
python -m unittest discover -s tests -v
python tools/exemple.py --sortie ../rapports_demo   # dossier de démonstration
```

## Construction des livrables

Les binaires sont produits par GitHub Actions (`Actions` → workflow → *Run workflow*) :

| Workflow | Livrable |
|---|---|
| `Build APK Android` | `HydroBassinPro4-4.0.2.apk` |
| `Build Windows` | `HydroBassinPro4-Setup-4.0.2.exe` — installeur Windows (raccourcis menu Démarrer et bureau, désinstallation, installation possible sans droits administrateur) |
| `Captures d'interface` | copies d'écran de chaque onglet en formats téléphone, tablette et bureau (branche `ui-captures`) |

### Chaque version s'installe à côté des précédentes

Les versions sont des programmes distincts, pas des états du même : elles s'installent, se
lancent et se désinstallent séparément, et chacune garde ses propres projets enregistrés.

| | HydroBassin 2.0.0 | HydroBassin+ 3.0.0 | HydroBassin Pro 2.0 | HydroBassin Pro 3.0 | HydroBassin Pro 4.0 |
|---|---|---|---|---|---|
| Nom affiché | HydroBassin | HydroBassin+ | HydroBassin Pro 2.0 | HydroBassin Pro 3.0 | **HydroBassin Pro 4.0** |
| Identifiant Android | `be.hydrobassin.hydrobassin` | `…hydrobassinplus` | `…hydrobassinpro` | `…hydrobassinpro3` | `…hydrobassinpro4` |
| `AppId` Inno Setup | `7B5C1E44-…` | `F6730013-…` | `3C9A41D7-…` | `0B6EDCD4-…` | `FC22B3D3-…` |
| Dossier Windows | `…\HydroBassin` | `…\HydroBassinPlus` | `…\HydroBassinPro` | `…\HydroBassinPro3` | `…\HydroBassinPro4` |
| Code source | branche `claude/storm-basin-sizing-app-4v53u1` | commit `2538ea1` | commit `14d051f` | commit `0fc6d04` | branche `claude/hydrobassin-multi-basin-qt40v6` |

Pour repartir d'une version précédente : `git checkout 2538ea1` (HydroBassin+ 3.0.0),
`git checkout 14d051f` (HydroBassin Pro 2.0) ou `git checkout 0fc6d04` (HydroBassin Pro 3.0,
contrôle complet compris) sur la branche
`claude/hydrobassin-multi-basin-qt40v6` ; HydroBassin 2.0.0 reste intacte sur sa propre
branche.

C'est l'identifiant, et lui seul, qui décide : à identifiant égal, Android propose une mise
à jour et remplace l'application précédente. Un test (`tests/test_version.py`) refuse que
ceux des versions précédentes réapparaissent.

Pour passer un projet de l'une à l'autre : « Exporter le projet » dans l'ancienne, puis
« Importer un projet » dans la nouvelle, qui relit les enregistrements des versions
antérieures.

En local (Flutter 3.29.x requis, installé automatiquement par flet si absent) :

```bash
pip install "flet[all]==0.28.3"
flet build apk        # Android
flet build windows    # Windows (à lancer sur Windows, Visual Studio 2022 requis)

# puis l'installeur (Inno Setup 6) :
iscc /DSourceDir=..\..\build\windows /DExeName=HydroBassin.exe /DMaVersion=4.0.2 \
     /DOutputDir=..\..\..\livrables packaging\windows\hydrobassin.iss
```

## Organisation du code

```
app/
├── src/
│   ├── main.py                  point d'entrée Flet (navigation, thème, persistance)
│   ├── assets/                  icône, écran de démarrage, captures de l'aide (aide/)
│   └── bassin/
│       ├── core/
│       │   ├── rainfall.py      pluies GTI : Montana + tables QDF, 574 communes
│       │   ├── model.py         projet, surfaces, bassin, constantes du GTI
│       │   ├── reseau.py        bassins versants, bassins d'orage, raccordements, routage
│       │   ├── hydro.py         méthode rationnelle, scénarios, minima (dichotomie)
│       │   ├── simulation.py    remplissage / vidange, table QDF d'acceptation
│       │   └── orifice.py       Torricelli, abaque des diamètres
│       ├── data/gti_rainfall.json.gz   données extraites du classeur GTI (193 Ko)
│       ├── reports/
│       │   ├── dossier.py       assemblage du dossier de calcul
│       │   ├── schema.py        géométrie du schéma de réseau (écran et PDF)
│       │   ├── charts.py        graphiques + rasteriseur PNG en Python pur
│       │   ├── xlsx_report.py   classeur Excel avec formules vivantes
│       │   ├── docx_writer.py   générateur DOCX (OOXML) sans dépendance native
│       │   ├── docx_report.py   rapport Word
│       │   ├── pdf_writer.py    générateur PDF sans dépendance native
│       │   └── pdf_report.py    rapport PDF (graphiques vectoriels)
│       ├── formats.py           virgule décimale, partagée écran et rapports
│       ├── aide.py              contenu de la rubrique Aide (chiffres testés contre le moteur)
│       └── ui/                  thème, état, graphiques Flet, fenêtres et 12 vues
├── tests/                       tests unitaires, dont la conformité au GTI
└── tools/                       génération de l'icône et du dossier de démonstration
```

## Sauvegarde des projets

L'onglet **Projet** exporte le projet complet dans un fichier `.json` lisible et le réimporte
tel quel : bassins versants, bassins d'orage, raccordements, sol, ouvrages et scénarios. Le
fichier porte une marque `HydroBassin` et un numéro de version ; un fichier étranger ou
illisible est refusé avec un message, sans toucher au projet ouvert.

Un projet enregistré par une version **2.x** se recharge : ses surfaces deviennent un bassin
versant, son ouvrage un bassin d'orage raccordé à l'exutoire, et son bassin d'orage amont —
s'il en avait un — un second ouvrage raccordé au premier, avec son propre bassin versant.

Sur **Android**, le sélecteur du système ne rend pas un chemin de fichier mais un URI du
*Storage Access Framework* (`/document/primary:Documents/…`), que Python ne sait pas ouvrir :
la copie échouait avec un « No such file or directory » alors que le projet était bel et bien
enregistré. L'application n'ouvre donc plus ce sélecteur sur téléphone — elle écrit dans le
dossier **Téléchargements**, visible de n'importe quel gestionnaire de fichiers, et annonce le
chemin. Sur ordinateur, le sélecteur reste proposé ; une destination qui ne serait pas
réellement accessible est signalée sans faire croire à un échec de l'export.

## Navigation

Rail latéral sur ordinateur, tiroir sur téléphone, et **Ctrl+1 à Ctrl+9** puis **Ctrl+0**
pour passer directement à une section ; **Ctrl+H** ouvre l'accueil et **F1** l'aide. Les onglets de détail (Dimensionnement, Bassin, Table
QDF, Ajutage, Rapport) portent un sélecteur d'ouvrage dès qu'un projet en compte plusieurs.

## Dimensionnement et bassin réel

Les deux onglets ne répondent pas à la même question, et ne partagent pas
obligatoirement leurs hypothèses :

| | Sert à | Données |
|---|---|---|
| **Dimensionnement** | trouver les **valeurs minimales** : volume, surface d'infiltration, ajutage | hypothèse de sol, surfaces raccordées |
| **Bassin réel** | **simuler**, bâtir la **table de protection** et la **synthèse du système** | l'ouvrage tel qu'il sera construit |

Le bouton « reprendre le dimensionnement » pré-remplit le bassin réel — volumes,
surface d'infiltration, ajutage **et vitesse d'infiltration**. Mais rien n'y oblige : un
essai en fond de fouille donne rarement le K supposé au départ, et l'onglet Bassin réel a
donc son propre champ **K**. Vide (ou remis à zéro), il reprend celui du dimensionnement ;
renseigné, c'est lui qui commande la simulation, la table QDF et la synthèse. Sur la
feuille `Ouvrages` du classeur, la colonne « K bassin » vaut `=F` tant qu'on n'y touche
pas.

**Un ouvrage sans bassin versant propre est normal.** Un bassin de finition ne fait
souvent que reprendre l'aval d'un autre : il n'a aucune surface en direct. L'application
exigeait pourtant une surface incidente avant de calculer sa simulation et sa table QDF —
son onglet affichait « Encodez d'abord un bassin » et son chapitre du dossier sortait
amputé. Ce qui compte est qu'**de l'eau lui arrive**, que ce soit par son versant ou par
l'amont.

## Dimensionnement et ouvrage encodé : deux questions

Le dimensionnement suppose des hypothèses ; l'ouvrage encodé peut en différer — un ajutage
surélevé, un sol mesuré en fond de fouille, un ajutage que le scénario ignore. Les deux
« volumes requis » divergent alors légitimement, et l'application **le dit** : elle compare
terme à terme ce que le scénario suppose et ce qui est encodé (débit d'infiltration, débit
d'ajutage, volume mort sous l'ajutage) et énonce l'écart avec ses chiffres. Sans cela, le
bandeau annonçait « 0,0 m³ requis » au-dessus d'une table pleine de volumes.

L'application sépare nettement ces deux questions :

* **Dimensionner — l'ouvrage minimal.** Pour le scénario retenu, le plus petit ouvrage qui
  encaisse la pluie de projet : volume minimal, pluie critique, vidange, surface
  d'infiltration et débit d'ajutage minimaux. Il ne dépend que des hypothèses du scénario —
  et des ouvrages amont tels qu'ils sont encodés.
* **Vérifier — l'ouvrage projeté.** L'ouvrage tel qu'il est encodé (volume, volume sous
  l'axe de l'ajutage, fond, ajutage), simulé sous sa propre averse critique : volume requis,
  remplissage, vidange, débordement. **Les statuts** (OK, Limite, Débordement, Non conforme)
  **portent toujours sur l'ouvrage projeté.**

Chaque carte de l'onglet Réseau montre les deux blocs, et le tableau les deux familles de
colonnes ; quand l'ouvrage projeté demande un autre volume que l'ouvrage minimal, la carte
dit pourquoi. Un ouvrage de 67 m³, au-dessus des 66,3 m³ de l'ouvrage minimal mais gardant
10 m³ sous l'axe de son ajutage, demande 68,1 m³ : il est « Débordement », comme le dit sa
simulation (il était déclaré « Limite »).

Les **passerelles** — « Retenir », « Reprendre le dimensionnement », « Dimensionner en
cascade » — donnent à l'ouvrage projeté le volume minimal + 10 %, ou le volume qu'il requiert
+ 10 % s'il en demande plus : la réserve annoncée est la réserve réelle (elle tombait à 7 %).

Un ouvrage **existant** (case de l'onglet Réseau) se vérifie mais ne se redimensionne pas :
la cascade et « Retenir » le laissent tel qu'il est encodé, et les ouvrages qu'il alimente
sont dimensionnés avec lui tel quel — c'est le cas d'un ouvrage neuf à placer en aval
d'ouvrages existants.

## Le dossier PDF et Word

Le rapport porte sur **l'étude entière**, pas sur le seul ouvrage affiché à l'écran. Dès
que le projet compte plusieurs bassins d'orage, le dossier s'articule ainsi :

| Section | Contenu |
|---|---|
| 1. Données d'entrée du projet | contraintes communes au réseau, puis tous les bassins versants |
| 2. Synthèse du réseau | raccordements, dimensionnement de chaque ouvrage, simulation d'ensemble |
| 3. Pluie de projet | Montana ou QDF : une seule fois, la pluie est commune au réseau |
| 4, 5, … | **un chapitre par bassin d'orage** : surfaces raccordées, scénarios, vérification, table QDF, ajutage |
| dernière | conclusion du réseau : volume cumulé, puis chaque ouvrage avec son volume, sa pluie critique et sa vidange |

Ce qui vaut pour tout le système — commune, période de retour, sécurité sur K, vidange
maximale admise, pluie de projet — n'est écrit qu'une fois ; le répéter dans chaque
chapitre n'apprendrait rien et laisserait croire que ces valeurs diffèrent d'un ouvrage à
l'autre. Sur un projet à bassin unique, le dossier garde sa forme d'origine (données
d'entrée, pluie, scénarios, vérification, table QDF, ajutage, conclusion).

Les deux formats sont écrits par le même découpage et se lisent donc de la même façon ;
seule la synthèse du réseau diffère : le PDF trace le schéma au vecteur, le Word le rend
en arbre indenté, faute d'une police vectorielle dans le rasteur embarqué.

### Composer le plan du dossier

Le tableau ci-dessus est le plan **par défaut** ; l'onglet **Rapport** le laisse composer,
et le PDF comme le Word s'y conforment :

- **décocher** une rubrique la retire des deux dossiers — le classeur Excel, lui, reste
  complet : il sert de note de calcul, non de pièce écrite ;
- les **flèches** changent l'ordre des rubriques, y compris celui des chapitres d'ouvrage
  par rapport aux rubriques communes ;
- **Ajouter une rubrique** crée une rubrique libre, faite de blocs : *paragraphe*,
  *intertitre* ou *image*. Un paragraphe se met en **gras**, en *italique*, en souligné et
  se colore ; une image PNG ou JPEG se choisit sur l'appareil, se dimensionne en centimètres
  et porte une légende. Une rubrique d'origine ne se supprime pas : elle se décoche, sans
  quoi le plan la réintroduirait au chargement suivant.

La mise en forme porte sur le **bloc entier** : un paragraphe mêlant du gras et du romain
s'obtient en écrivant deux blocs. C'est moins souple qu'un traitement de texte, mais tout ce
qui est affiché reste modifiable et rien ne se cache dans un balisage à apprendre.

Le plan voyage avec le projet : il est enregistré dans le fichier `.json`, images comprises.
Un projet enregistré avant cette fonction s'ouvre avec le plan d'origine, et une rubrique
ajoutée plus tard au logiciel apparaît dans un plan ancien, à sa place.

## Le classeur Excel

Le classeur n'est pas un tirage figé : il **recalcule**. Retoucher une surface, un
coefficient de ruissellement, un K ou un débit d'ajutage change les volumes, feuille par
feuille, jusqu'au récapitulatif du réseau.

Le classeur décrit **le projet**, pas l'ouvrage affiché à l'écran. Sa première feuille
annonçait encore « Ouvrage détaillé par ce classeur » et ne montrait que lui : c'était le
classeur mono-bassin qui subsistait sous un classeur de système. Elle porte désormais les
bassins versants du projet, les contraintes communes, et le récapitulatif de tous les
bassins d'orage — chacun renvoyant à sa ligne sur `Ouvrages` et à ses feuilles de calcul.
Des quinze noms définis, il n'en reste que **quatre** : ceux qui valent réellement pour
tout le projet (`Coef_securite`, `T_vidange_max`, `Charge_orifice`, `Cd_orifice`).

**On choisit, on ne tape pas.** La période de retour n'accepte que les douze récurrences du
GTI : elle est une **liste déroulante**. Libre, elle laissait saisir « 35 ans » et chaque
feuille de pluie renvoyait un `#N/A` muet. Les autres cellules de saisie — coefficients de
ruissellement, surfaces, volumes, débits, K — refusent à l'entrée une valeur impossible,
plutôt que de produire un volume absurde trois feuilles plus loin.

| Feuille | Contenu |
|---|---|
| `Projet` | le projet : bassins versants, contraintes communes, récapitulatif des ouvrages |
| `Bassins versants` | chaque surface, son coefficient, sa surface active |
| `Ouvrages` | une ligne par bassin d'orage ; les cellules bleues se modifient |
| `Pluie n` / `Scénarios n` | le balayage des durées et les quatre scénarios, **pour chaque ouvrage** |
| `Réseau` | raccordements, synthèse, et un récapitulatif qui tire ses chiffres des feuilles ci-dessus |
| `Bassin - table QDF`, `Ajutage`, `Pluies statistiques` | vérification de l'ouvrage courant, orifice, données sources |

Les feuilles sont numérotées (`Pluie 1`, `Scénarios 2`) parce qu'Excel plafonne les noms à
31 caractères : « Bassin d'orage de la voirie » s'y tronquerait en un intitulé indistinct
de son voisin. Le nom de l'ouvrage se lit en titre de sa feuille et dans la colonne
« Feuilles de calcul » de la feuille `Ouvrages`.

**Les minima aussi se calculent.** La surface d'infiltration minimale et l'ajutage minimal
sortaient d'une dichotomie du moteur et restaient figés : retoucher K ou le temps de
vidange ne les bougeait pas. Or la condition de vidange s'inverse. Elle s'écrit
`V x 1000 / Q / 3600 <= T`, et en y portant `V = h x S / 1000 - Q x t x 60 / 1000` le débit
sort du maximum :

```
Q >= (h x S / 1000) / (3,6 x T + 0,06 x t)
```

Le débit de sortie minimal est donc le **maximum d'une colonne** — une par durée de pluie,
sur la feuille `Pluie n` — dont on retranche l'organe déjà en place pour obtenir l'autre.
Plus de tâtonnement : diviser K par dix multiplie la surface minimale par dix, ramener la
vidange de 48 à 24 h la fait passer de 109,5 à 184,3 m². Vérifié contre le moteur sur 200
projets tirés au sort : écart maximal **0,1 %**, qui est la tolérance de la dichotomie
elle-même.

**La période de retour commande tout.** Les coefficients de pluie étaient figés sur la
récurrence choisie dans l'application : la cellule la plus regardée du classeur ne servait
à rien. La feuille `Pluies statistiques` porte maintenant les coefficients de Montana des
**douze** périodes de retour, et chaque feuille `Pluie n` y cherche les siens. Passer de 25
à 100 ans sur la feuille `Projet` fait passer le volume de 66,3 à 93,6 m³ — la valeur du
moteur pour T = 100.

**En mode QDF, tout se lit dans la table du GTI.** Les durées balayées y sont exactement
celles du GTI — la table ne connaît que des durées normalisées —, donc chaque ligne se lit
par `INDEX`, sans interpolation : le classeur retombe alors sur le moteur au chiffre près.
La colonne des intensités était auparavant écrite en dur de bout en bout.

**Ce qui se déduit ne se recopie plus.** Une donnée saisie deux fois finit par diverger :
* la **surface active amont** d'un ouvrage est la somme des surfaces propres des ouvrages
  d'amont ;
* le bloc « Surfaces incidentes » de la feuille `Projet` et son K renvoient à
  `Bassins versants` et à `Ouvrages`, où ils sont réellement saisis ;
* le **diamètre commercial retenu** se cherche dans l'abaque — le plus grand diamètre
  inférieur ou égal au diamètre requis, la règle du moteur — et suit donc la charge, le Cd
  et le débit visé.

**Une règle, appliquée partout : ce qui n'est pas une formule porte une couleur.**
Énumérer les exceptions ne marchait pas — il en restait toujours une. Une passe finale
balaie le classeur entier et colore chaque nombre écrit en dur :

| | |
|---|---|
| 🟧 **orange** | valeur en dur : **à vous de la remplir ou de la vérifier**, elle ne se recalcule pas |
| ⬜ **gris** | donnée source : tables du GTI, abaque des diamètres, constante `g`, grille des durées balayées |
| | tout le reste est une formule |

La légende est écrite sur la feuille `Projet`, et un test refuse qu'une cellule figée
apparaisse sans couleur. Sur le réseau de démonstration : **4 287 formules**, **71 cellules
orange** — dont 40 de saisie et 31 valeurs du moteur — et 872 cellules grises. Hors données
sources, le classeur est vivant à **98,4 %**.

**Ce qui reste figé** et pourquoi :

* l'**apport des ouvrages amont**, et tous les minima d'un ouvrage qui en reçoit un : cet
  apport varie dans le temps et se poursuit après l'averse, aucune formule de cellule ne
  sait l'intégrer pas à pas ;
* les minima du **scénario à seuil**, où l'ajutage surélevé ne s'ouvre qu'à un instant qui
  dépend lui-même de l'infiltration — l'inversion ci-dessus n'y tient plus ;
* la **simulation** (pointe, débordement, vidange), pour la même raison ; capacité,
  remplissage et totaux, eux, se recalculent.

La dernière à y être passée était la **vidange la plus longue** du réseau, qui recopiait
un nombre : la colonne des vidanges était du texte (« 16 h 13 »), donc inutilisable par une
formule. Elle porte maintenant une durée — affichage identique — dont la ligne du bas prend
le maximum.

Recalculé cellule par cellule, le classeur retrouve le moteur à **0,02 %** près — l'écart
que laisse sa grille d'une centaine de durées, contre 17 280 dans l'application.

## Saisie

* Les nombres s'affichent à la française (**virgule décimale**), à l'écran comme dans les
  rapports Word et PDF. Le classeur Excel garde des cellules numériques, mises en forme
  par Excel selon la langue du poste.
* La saisie accepte indifféremment `1e-5`, `0,00001` ou `0.00001`. Une valeur fautive
  n'est signalée qu'une fois le champ quitté : taper `1e-5` passe par `1e`, qui n'est pas
  un nombre sans que l'utilisateur ait commis d'erreur.
* Une valeur **refusée** (hors de son domaine physique, ou illisible) ne laisse rien dans
  le projet : la frappe de `-50` passait par `-`, lu comme 0 et appliqué, et le projet
  gardait 0 une fois `-50` refusé. Le projet garde désormais la dernière valeur acceptée,
  et le champ dit pourquoi la saisie est refusée, sans la couper.
* Les résultats se recalculent à la sortie du champ, et à défaut peu après la dernière
  frappe : sous Windows, un clic dans une zone non saisissable ne déclenche pas toujours
  `on_blur`, et l'écran restait alors périmé sans le dire.
* Les champs couplés se complètent dans les deux sens. Pour K (m/s ↔ mm/h) les deux
  cases expriment la même grandeur. Pour l'ajutage, l'unité de saisie décide : encodé
  en **l/(s·ha)** le débit en l/s se calcule seul sur la surface incidente raccordée
  (bassins versants situés en amont compris si la case de l'onglet Réseau est cochée) ;
  encodé en **l/s** il est fixé en valeur absolue et la case l/(s·ha) n'affiche qu'un
  équivalent.
* La conversion reste désactivée tant qu'aucune surface n'est encodée.

Aucune dépendance native n'est utilisée (ni matplotlib, ni Pillow, ni lxml, ni reportlab) :
les graphiques, le DOCX et le PDF sont produits en Python pur, ce qui garantit le
fonctionnement identique sur Windows et sur Android.

## Données

Les pluies proviennent du classeur GTI fourni (feuilles `Montana`, `QDF` et `Listes`) :

* **Montana** — 563 communes belges × 12 périodes de retour × 3 jeux de coefficients
  (`i [mm/h] = a × t[min]^(−b)`, plages `t < 25 min`, `25 → 6000 min`, `t > 6000 min`) ;
* **QDF** — 262 communes wallonnes × 19 durées normalisées (10 min → 30 jours) × 12 périodes
  de retour ;
* 11 communes wallonnes sans coefficients de Montana basculent automatiquement sur les
  tables QDF (interpolation logarithmique).
