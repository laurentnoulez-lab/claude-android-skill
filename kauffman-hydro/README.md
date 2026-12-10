# Hydro Kauffman — loi de passage Amblève / site Kauffman (Aywaille)

Application Android native, pour un usage personnel. Elle établit la relation entre :

- la cote de l'Amblève à la station SPW **6651 Remouchamps** ;
- le niveau d'eau mesuré sur le terrain, en rive gauche du site Kauffman.

La station **6621 Martinrive** (aval) sert de station de contrôle.

> **Source des données hydrométriques** : SPW – hydrometrie.wallonie.be (service KiWIS).
> Les valeurs récentes peuvent être provisoires. Elles peuvent être corrigées par le SPW par la suite. L'application relit les 7 derniers jours chaque jour, mais **ne corrige jamais une valeur elle-même**.

---

## Sommaire

1. [Fonctions](#1-fonctions)
2. [Compilation](#2-compilation)
3. [Installation sur le téléphone](#3-installation-sur-le-téléphone)
4. [Premier démarrage et configuration](#4-premier-démarrage-et-configuration)
5. [Utilisation](#5-utilisation)
6. [Export Excel](#6-export-excel)
7. [Sauvegarde et restauration](#7-sauvegarde-et-restauration)
8. [Batterie et arrière-plan](#8-batterie-et-arrière-plan)
9. [Tests](#9-tests)
10. [Limites connues et points à confirmer](#10-limites-connues-et-points-à-confirmer)
11. [Organisation du code](#11-organisation-du-code)

---

## 1. Fonctions

| Domaine | Ce que fait l'application |
|---|---|
| Collecte | Toutes les 15 min (réglable), en arrière-plan. Une seule requête groupée pour les deux stations (hauteur 6651, hauteur et débit 6621), avec 1 h de recouvrement. Rattrapage automatique des collectes manquées et de l'historique : 6651 depuis 1974, 6621 sur 60 jours glissants plus les valeurs autour de chaque mesure. |
| Contrôle des données | Les trous, sauts suspects, collectes en échec ou retardées et changements du zéro publié sont **signalés sans être corrigés**. L'écran d'accueil affiche la dernière collecte réussie. |
| Mesures de terrain | Deux modes : **absolu** (altitude DNG lue au GPS de géomètre) ou **relatif** (lecture de la règle + version du zéro de la règle). Date et heure obligatoires et modifiables. Précision, opérateur, photo, position et remarque sont facultatifs. Saisie au cm, virgule ou point. Hors de la plage 120–135 m, une confirmation est demandée. |
| Zéros | Ils sont versionnés, pour la règle comme pour les stations. **Nouveau zéro** : version valable à partir d'une date ; les mesures antérieures gardent leur version. **Correction** : après confirmation explicite, la version erronée est modifiée et seules les mesures liées sont recalculées. Chaque correction est historisée (valeur d'origine, date, motif, mesures touchées). |
| Association | Pour chaque mesure : cote 6651 interpolée, avec un avertissement si les deux valeurs encadrantes sont à plus de 20 min l'une de l'autre ; H et Q à Martinrive ; tendance sur l'heure précédente. Une mesure saisie hors ligne est complétée à la collecte suivante. |
| Aide à la décision | Fenêtre « cote actuelle ± largeur/2 » (0,10 m par défaut). Message « Mesure déjà disponible pour ce niveau » ou « Aucune mesure à ce niveau : allez mesurer ». Notification hors des heures de silence, sans répétition pour une même tranche pendant 12 h. |
| Couverture | Temps passé par tranche de niveau et nombre de mesures par tranche. Les hautes eaux (tranches occupées moins de 1 % du temps) sont mises en évidence. |
| Graphique | Nuage de points : X = cote 6651, Y = cote au site, couleur selon la tendance. Au toucher, le détail du point s'affiche. Droite de régression facultative, avec équation et R². |
| Export Excel | Classeur .xlsx : nuage de points natif avec courbe de tendance linéaire (équation et R² affichés), feuille des mesures, feuille des zéros et corrections, feuille d'informations. |
| Widget | Redimensionnable. Il affiche les dernières valeurs des deux stations, la courbe sur 48 h, l'indicateur « mesure disponible / à mesurer » et un bouton « Nouvelle mesure ». Le toucher ouvre le graphique. Mis à jour à chaque collecte. |
| Sauvegarde | Fichier ZIP complet, vérifié par empreintes SHA-256 à la restauration. Une sauvegarde de sécurité de l'état actuel est faite avant toute restauration. |

**Principes de calcul**

- Les longueurs sont stockées en millimètres entiers. Les instants sont stockés en UTC ; l'affichage est en heure belge (Europe/Brussels).
- L'altitude au site n'est jamais stockée : elle est **toujours recalculée** à partir de la lecture brute et de la version du zéro.
- Pour chaque association, l'application conserve la hauteur station et la version du zéro station utilisée.

---

## 2. Compilation

### Prérequis

Versions avec lesquelles le projet a été compilé et testé :

| Outil | Version |
|---|---|
| JDK | 21 (le code cible Java 17) |
| Gradle | 9.9.3 (fourni par `./gradlew`) |
| Android Gradle Plugin | 9.5.3 ; Kotlin 2.5.0 |
| SDK Android | plateforme `android-37.1` (compileSdk 37.1), build-tools 37.0.0 |
| Android visé | minSdk 26 (Android 8.0), targetSdk 36 |

Dans `local.properties`, indiquez le chemin du SDK (`sdk.dir=/chemin/vers/android-sdk`), ou définissez la variable `ANDROID_HOME`.

### Clé de signature

L'APK de production est signé avec une clé personnelle. Le fichier `keystore.properties` se place à la racine du projet ; il **n'est jamais versionné** (voir `.gitignore`) :

```properties
storeFile=kauffman-hydro.jks
storePassword=…
keyAlias=kauffman-hydro
keyPassword=…
```

> **Conservez la clé (`.jks`) et ses mots de passe en lieu sûr**, par exemple sur une clé USB et dans un gestionnaire de mots de passe.
> Une mise à jour de l'application ne s'installe par-dessus l'ancienne que si elle est signée avec **la même clé**.
> Si la clé est perdue, il faudra désinstaller l'application, ce qui efface ses données. Faites d'abord une sauvegarde (§ 7).

Sans `keystore.properties`, la version release est signée avec la clé de débogage. Elle convient pour un essai, pas pour un usage durable.

### Commandes

```bash
./gradlew :app:assembleRelease   # APK signé : app/build/outputs/apk/release/app-release.apk
./gradlew :app:assembleDebug     # APK de débogage
```

Pour vérifier la signature :

```bash
$ANDROID_HOME/build-tools/37.0.0/apksigner verify --print-certs app/build/outputs/apk/release/app-release.apk
```

---

## 3. Installation sur le téléphone

1. Copiez `app-release.apk` sur le téléphone (câble USB, Drive, e-mail à vous-même…).
2. Ouvrez le fichier. Android demande d'autoriser l'application qui ouvre le fichier (gestionnaire de fichiers, navigateur…) à « installer des applis inconnues ». Acceptez pour cette application seulement.
3. Google Play Protect peut signaler une application « inconnue », parce qu'elle ne vient pas du Play Store. Choisissez d'installer quand même.
4. Pour une mise à jour, installez le nouvel APK par-dessus l'ancien, sans désinstaller. Les données sont conservées.

L'application ne demande ses permissions qu'au moment où elles servent :

| Permission | Quand elle est demandée |
|---|---|
| Notifications | Bouton « Autoriser » sur l'accueil (Android 13 et plus) |
| Position | Bouton « Position » dans le formulaire de mesure |
| Exemption d'optimisation de batterie | Écran *Batterie et arrière-plan* |

La photo passe par l'application Appareil photo du téléphone : aucune permission caméra n'est demandée.

**Confidentialité.**
- Aucun compte, aucun service tiers. Les seules connexions réseau sont les requêtes vers hydrometrie.wallonie.be, avec un identifiant client générique.
- Les mesures, photos et positions restent sur le téléphone, sauf si vous les exportez.
- La sauvegarde automatique Android est désactivée : la sauvegarde par fichier (§ 7) est le seul moyen de conserver les données.

---

## 4. Premier démarrage et configuration

1. **Première collecte** : elle télécharge les 7 derniers jours des deux stations, en quelques secondes. Le rattrapage de l'historique se poursuit ensuite en arrière-plan, par blocs. L'historique de 6651 remonte à 1974 : il faut donc plusieurs passages. L'avancement est visible dans *Stations, collectes, anomalies*.
2. **Zéro de la station 6651** : initialisé avec le zéro publié par le SPW (126,268 m au moment du développement), avec le statut « à confirmer ». Une fois le rattachement au DNG confirmé (auprès du gestionnaire), marquez-le comme confirmé dans *Zéros*. S'il change, créez une nouvelle version.
3. **Zéro de la règle** : nécessaire pour toute mesure en mode relatif. Deux façons de le créer :
   - depuis le formulaire de mesure : mode « Relatif (règle) » › **Créer le zéro de la règle**. La date de validité est pré-remplie avec l'heure de la mesure en cours ; après création, vous revenez au formulaire, la version v1 déjà sélectionnée ;
   - depuis menu ⋮ › *Zéros* › onglet *Règle* › **Créer le zéro de la règle**.

   Champs : altitude DNG du zéro (au mm), date et heure de validité, **motif obligatoire** (ex. « nivellement de la règle »), remarque facultative. Une mesure antérieure à la date de validité ne peut pas utiliser ce zéro : choisissez la date de pose ou de nivellement.
4. **Réglages** (menu ⋮ › Réglages) :

| Réglage | Valeur par défaut |
|---|---|
| Stations principale et aval | 6651 / 6621 |
| Largeur de la fenêtre de décision | 0,10 m |
| Seuil d'avertissement d'interpolation | 20 min |
| Seuil « stable » | < 1 cm/h |
| Saut suspect | 0,20 m en ≤ 15 min |
| Fréquence de collecte | 15 min (minimum imposé par Android) |
| Relecture quotidienne | 7 jours |
| Conservation des données aval | 60 jours (+ autour des mesures) |
| Plage de vraisemblance au site | 120–135 m |
| Heures de silence des notifications | 22:00 – 07:00 |
| Réarmement d'une tranche | 12 h |
| Seuil « hautes eaux » | < 1 % du temps |
| Opérateur par défaut | (vide) |

---

## 5. Utilisation

### Accueil

- Cote actuelle à Remouchamps et sa tendance ; H et Q à Martinrive.
- Âge de la dernière valeur et date de la dernière collecte réussie.
- Courbe sur 48 h, avec la bande de la fenêtre de décision.
- Message d'aide à la décision.
- Bouton « Collecter maintenant ».

### Nouvelle mesure

Elle s'ouvre depuis l'accueil, la liste des mesures, la notification ou le widget.

- **Absolu** : altitude DNG du plan d'eau (m).
- **Relatif** : lecture de la règle (m). La version du zéro valable à la date est choisie automatiquement ; vous pouvez en choisir une autre. Une lecture sous le zéro de la règle se saisit avec le bouton « − ».
- **Heure** : heure belge. Lors du passage à l'heure d'hiver, l'heure entre 02:00 et 03:00 existe deux fois. L'application demande alors laquelle : 1re (heure d'été, UTC+2) ou 2e (heure d'hiver, UTC+1).
- **Plage de vraisemblance** : une altitude hors de 120–135 m demande une confirmation.

### Les autres écrans

- **Mesures** : liste et détail. Le détail affiche l'altitude recalculée, la version du zéro, la cote station interpolée, l'écart entre valeurs encadrantes, l'aval, la tendance et le statut de l'association. Depuis le détail, on peut modifier, recalculer ou supprimer.
- **Graphique** : nuage cote 6651 → cote au site, avec régression facultative et option pour afficher ou masquer les exemples. Toucher un point affiche son détail.
- **Couverture** : tranches de niveau, temps passé et nombre de mesures. Filtres « Sans mesure » et « Hautes eaux ».
- **Zéros** :
  - **Nouveau zéro** : changement réel, valable à partir d'une date.
  - **Corriger** : erreur de saisie. Un aperçu des mesures touchées est affiché, puis une confirmation et un motif sont exigés.
  - Une mesure postérieure déjà liée à une ancienne version n'est rattachée à la nouvelle version que sur votre demande.
- **Stations, collectes, anomalies** : configuration des séries, zéros publiés, historique des collectes, anomalies à examiner et à acquitter.
- **Journal** : toutes les opérations (mesures, zéros, corrections, relectures, exports, sauvegardes, réglages), avec les valeurs avant et après.

### Widget

Appui long sur l'écran d'accueil du téléphone › *Widgets* › *Hydro Kauffman*. Le widget se redimensionne en trois tailles :

- petite : cote de la station principale, tendance et indicateur « mesure disponible / à mesurer » ;
- moyenne : ajoute la ligne aval (cote, débit) et le bouton « Nouvelle mesure » ;
- grande : ajoute la courbe sur 48 h.

Toucher le widget ouvre le graphique.

### Mesures d'exemple

Menu ⋮ › *Export Excel et sauvegarde* › *Créer des exemples*. Elles servent à découvrir l'application.

- Ce sont des mesures **fictives**, marquées « EXEMPLE » partout (opérateur « EXEMPLE »).
- Elles sont exclues de l'aide à la décision, des notifications et de la couverture.
- Elles sont exclues de l'export Excel, sauf si vous choisissez de les inclure.
- Elles se suppriment en une fois : *Supprimer les N exemple(s)*.

---

## 6. Export Excel

Menu ⋮ › *Export Excel et sauvegarde* › *Partager…*, *Dans Téléchargements* ou *Enregistrer sous…*

Le classeur contient les feuilles suivantes :

- **Mesures** : date en heure belge, mode, lecture, version et valeur du zéro, altitude au site, cote et hauteur station, écart d'interpolation, aval (H, Q), tendance, précision, opérateur, remarque, statut.
- **Graphique** : nuage de points natif Excel, avec courbe de tendance linéaire, équation et R² affichés.
- **Données graphique** : les points du nuage.
- **Zéros** : toutes les versions (règle et stations) et l'historique des corrections.
- **Infos** : réglages, date d'export, source des données.

---

## 7. Sauvegarde et restauration

**Sauvegarder** : menu ⋮ › *Export Excel et sauvegarde* › *Sauvegarde complète*. L'archive ZIP contient :

- mesures et photos ;
- versions des zéros et corrections ;
- journal, anomalies, historique des collectes, réglages ;
- en option, les valeurs des stations. Ce fichier est volumineux : l'historique de 6651 depuis 1974 peut compter plusieurs millions de valeurs, soit plusieurs dizaines de Mo (ordre de grandeur estimé, selon le pas de temps publié). Sans lui, l'historique est simplement retéléchargé après une restauration.

> Faites une sauvegarde régulièrement et conservez-la **hors du téléphone** (PC, cloud).

**Restaurer** : *Restaurer depuis un fichier…* La restauration se déroule ainsi :

1. L'archive est vérifiée entièrement (empreintes SHA-256, format, application d'origine), sans rien modifier.
2. Un aperçu s'affiche, puis une confirmation est demandée.
3. L'état actuel est sauvegardé automatiquement dans un fichier de sécurité. Son nom est indiqué dans le journal.
4. Toutes les données sont remplacées.

Une archive altérée ou incomplète est refusée.

---

## 8. Batterie et arrière-plan

### Ce que dit la documentation Android

Source : documentation officielle *Optimize for Doze and App Standby*, https://developer.android.com/training/monitoring-device-state/doze-standby (consultée le 05/12/2026).

- **Doze** s'active quand le téléphone est débranché, immobile et écran éteint depuis un certain temps. Les tâches planifiées sont alors différées jusqu'à des « fenêtres de maintenance », de plus en plus espacées si l'inactivité dure.
- La documentation précise que WorkManager s'appuie sur JobScheduler, et que ces tâches ne s'exécutent pas pendant Doze.
- **App Standby** limite une application que l'on n'a pas ouverte depuis un certain temps. Un téléphone branché sur secteur n'est pas concerné.
- L'exemption directe de l'optimisation de batterie (`REQUEST_IGNORE_BATTERY_OPTIMIZATIONS`) est encadrée par une règle **Google Play** : *« Google Play policies prohibit apps from requesting direct exemption from Power Management features […] unless the core function of the app is adversely affected. »*

### Conséquence pour l'application (interprétation)

- **La nuit, une collecte peut être retardée d'une heure ou plus.** Aucune donnée n'est perdue : la collecte suivante rattrape les valeurs manquées et une anomalie « Collecte retardée » est enregistrée.
- L'application est installée par APK, hors Google Play : la règle Google Play citée ci-dessus ne s'applique pas à cette distribution. Pour cette raison, l'application propose de demander l'exemption, et sa fonction principale (collecte régulière) est bien affectée par Doze. Accorder l'exemption réduit les retards, mais **ne supprime pas Doze**.
- Le mode « Économie d'énergie » du téléphone peut suspendre la collecte tant qu'il est actif.

### Réglages par marque (indicatifs)

Les intitulés changent selon la marque, la version d'Android et la surcouche du fabricant. Les pages officielles des fabricants et le site communautaire dontkillmyapp.com n'ont pas pu être lus depuis l'environnement de développement. Chaque chemin ci-dessous indique donc son origine ; **vérifiez-les sur votre téléphone**.

| Marque | Chemin | Origine |
|---|---|---|
| Toutes (Android d'origine) | Paramètres › Applications › Hydro Kauffman › Batterie (ou *Utilisation de la batterie par l'appli*) › « Sans restriction » | Écran *Informations sur l'application* d'Android ; libellé variable selon la version |
| Google Pixel | *Settings › Apps › See all apps ›* Hydro Kauffman *› App battery usage › Allow background usage* › « Unrestricted » | Aide Pixel (support.google.com/pixelphone), relevée dans les résultats de recherche ; page non lue en entier |
| Samsung (One UI) | *Settings › Battery and device care › Battery › Background usage limits › Never sleeping apps* › ajouter Hydro Kauffman (en français : *Applications jamais en veille* ; selon la version, *Batterie* se trouve directement dans Paramètres) ; et Informations sur l'application › Batterie › « Non restreinte » | Support Samsung (samsung.com/us/support/galaxy-battery/optimization/), relevé dans les résultats de recherche ; page non lue en entier |
| Xiaomi, Redmi, POCO (MIUI / HyperOS) | Informations sur l'application › activer *Démarrage automatique* ; *Économiseur de batterie* › « Aucune restriction » | Non vérifié |
| Huawei, Honor | Paramètres › Batterie › *Lancement d'applications* › Hydro Kauffman : gestion manuelle, tout autoriser | Non vérifié |
| OPPO, Realme, OnePlus | Informations sur l'application › *Utilisation de la batterie* › autoriser l'activité en arrière-plan et le démarrage automatique | Non vérifié |

Pour aller plus loin, consultez dontkillmyapp.com, un site communautaire non officiel avec des fiches par modèle.

**Contrôle simple après réglage** : laissez le téléphone une nuit, puis ouvrez *Stations, collectes, anomalies*. L'écart entre deux collectes réussies et les anomalies « Collecte retardée » montrent ce qu'il en est sur votre appareil.

---

## 9. Tests

```bash
./gradlew :core:test                 # calculs purs : 46 tests
./gradlew :app:testDebugUnitTest     # Robolectric : base, collecte, mesures, zéros, sauvegarde, écrans
```

### Ce qui est couvert

- **Module `core`** :
  - altitude relative et versions de zéro (choix de la version valable, conflits, plan de correction) ;
  - interpolation et avertissement d'écart ;
  - règle de fenêtre ;
  - tendances, couverture, anomalies ;
  - lecture KiWIS ;
  - export Excel (structure du classeur, graphique, tendance linéaire) ;
  - archive de sauvegarde.
- **Application** (service KiWIS **simulé**, données entièrement fictives) :
  - `CollecteTest` : première collecte, rattrapage par blocs, recouvrement, trous signalés une seule fois, échec puis retard.
  - `MesuresZerosTest` : modes absolu et relatif, nouveau zéro sans effet rétroactif, correction limitée aux mesures liées, zéro de station, interpolation, mesure en attente complétée plus tard, exclusion des exemples.
  - `SauvegardeTest` : aller-retour complet, archive altérée refusée, export Excel.
  - `EcransTest` : parcours des 12 écrans, ouverture depuis le raccourci du widget.
  - `ZeroRegleParcoursTest` : première mesure relative sans zéro de règle (création depuis le formulaire, retour, enregistrement) ; motif obligatoire signalé dans la fenêtre de création.

### Options

- `-PsansNatif` : exécute les tests sans le moteur graphique natif de Robolectric. Utile si son archive (≈ 100 Mo) ne peut pas être téléchargée. Les captures d'écran sont alors impossibles.
- `-Pcaptures=/chemin/dossier` : enregistre des captures PNG des écrans (mode natif uniquement).
- `-PdemoReel -Pcaptures=/chemin/dossier` : démonstration (`DemoTest`) avec le service SPW réel (7 derniers jours). Elle crée des mesures d'exemple, exporte le classeur Excel dans le dossier indiqué, puis supprime les exemples. Aucune donnée réelle n'est enregistrée dans le dépôt.

---

## 10. Limites connues et points à confirmer

- **Rattachement du zéro 6651 au DNG** : à confirmer auprès du gestionnaire de la station. La valeur 126,268 m est celle publiée par le SPW. Statut « à confirmer » tant que vous ne l'avez pas validée.
- **Essais sur appareil réel** : le développement a été validé par des tests automatisés (Robolectric) et une compilation release signée, **sans émulateur ni téléphone**. Il reste à éprouver sur votre téléphone :
  - le comportement réel de Doze et des restrictions du fabricant ;
  - l'affichage du widget sur votre lanceur ;
  - la prise de photo et la position GPS.
- La fréquence minimale d'une tâche périodique Android est de 15 min ; une valeur inférieure n'est pas possible.
- Si le SPW modifie le service KiWIS (noms de séries, format), la collecte échoue et une anomalie est signalée. Les mesures déjà saisies ne sont pas touchées.

---

## 11. Organisation du code

```
kauffman-hydro/
├─ core/            Kotlin pur (sans Android) : calculs, KiWIS, Excel, archive de sauvegarde, tests
└─ app/             Application Android
   ├─ data/         Room (entités, DAO), réglages (DataStore), dépôts (stations, mesures, zéros),
   │                services (collecte, export, sauvegarde), client KiWIS (OkHttp)
   ├─ travail/      WorkManager : collecte périodique, rattrapage de l'historique
   ├─ notif/        Notifications « à mesurer »
   ├─ widget/       Widget Glance
   └─ ui/           Écrans Jetpack Compose (Material 3)
```

Architecture : injection manuelle (`Conteneur`), fonctionnement hors ligne d'abord, écrans sur le modèle Route / Écran / ViewModel.
