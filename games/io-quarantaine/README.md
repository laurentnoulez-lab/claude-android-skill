# IO : QUARANTAINE

FPS 3D pour smartphone Android, dans l'esprit des jeux de tir des années 90 (rythme rapide, clés de couleur, secrets, boss final), avec un rendu moderne : textures photographiques, éclairage par pixel avec relief et reflets, halo lumineux et post-traitement de type cinéma. Univers, cartes, modèles, sons et musiques sont **originaux et générés par le code** ; les textures de matériaux proviennent de photos libres de droits (CC0).

> Station minière Prométhée, sur Io, lune de Jupiter. Le signal de détresse s'est tu il y a six heures. Vous êtes le seul marine envoyé sur place.

![Écran titre](docs/titre.jpg)

| Secteur 1 – Hangar | Secteur 2 – Raffinerie |
|---|---|
| ![](docs/secteur1.jpg) | ![](docs/secteur2.jpg) |
| **Secteur 3 – Laboratoires xéno** | **Secteur 4 – Cœur du réacteur (boss)** |
| ![](docs/secteur3.jpg) | ![](docs/boss.jpg) |
| **Ennemis** | **Coupure de courant (secteur 3)** |
| ![](docs/ennemis.jpg) | ![](docs/coupure.jpg) |

## Installer sur le téléphone

1. Téléchargez [`release/IO-Quarantaine-v1.3.apk`](release/IO-Quarantaine-v1.3.apk) (≈ 3,1 Mo) sur le téléphone. Elle s'installe par-dessus les versions précédentes en conservant la sauvegarde.
2. Ouvrez le fichier. Android demande d'autoriser l'installation depuis cette source (navigateur ou gestionnaire de fichiers) : acceptez pour cette application uniquement.
3. Lancez **IO : Quarantaine** (mode paysage).

Configuration requise : Android 8.0 (API 26) ou plus récent, OpenGL ES 2.0. Aucune permission sensible : seule la vibration est demandée.

Play Protect peut afficher un avertissement car l'application ne provient pas du Play Store : c'est normal pour une installation manuelle.

## Commandes

| Action | Geste |
|---|---|
| Se déplacer | Joystick virtuel : pouce gauche n'importe où sur la moitié gauche |
| Tourner / viser | Glisser le pouce droit sur la moitié droite |
| Tirer | Bouton rouge (on peut le faire glisser pour viser en tirant) |
| Sauter | Bouton flèche à gauche du tir (monter sur les caisses, franchir le soufre) |
| Ascenseur | Restez sur la plate-forme ; elle vient à vous si vous êtes à côté |
| Changer d'arme | Icônes en bas de l'écran, ou petit bouton rond à droite |
| Portes | S'ouvrent à l'approche (certaines exigent une carte d'accès) |
| Passages secrets | Pousser les murs suspects |
| Carte / Pause | Boutons en haut à gauche |
| Retour Android | Pause / retour au menu |

## Contenu

- **3 secteurs + l'antre du boss** : Hangar de quarantaine, Raffinerie de soufre (coulées de soufre en fusion, ciel ouvert avec Jupiter), Laboratoires xéno, Cœur du réacteur.
- **6 armes** : Gantelet à impulsion, Pistolet P-9, Fusil à pompe, Mitrailleuse rotative, Lance-roquettes, Annihilateur.
- **5 ennemis + boss** : Mineur zombie (tir), Rampant (zombie cul-de-jatte, rapide), Gonflé (vomit de l'acide), Colosse (zombie mutant, charge), Drone sentinelle (volant), L'Hôte (roquettes, acide, invocations).
- Barils explosifs (réactions en chaîne), cartes rouge/bleue/jaune, 5 passages secrets, carte automatique.
- **3 difficultés** : Recrue, Soldat, Cauchemar.
- **Options** : sensibilité de visée, axe vertical inversé, visée assistée verticale, vibrations, volumes musique/effets.
- **Sauvegarde** automatique au début de chaque secteur (armes, munitions, santé), records de temps par secteur et difficulté.
- **Audio** : 37 effets synthétisés, 6 musiques générées en temps réel (menu, 3 secteurs, boss, victoire), son stéréo positionnel.

## Nouveautés de la version 1.3

- **Zombies humanoïdes** pour tous les monstres organiques : squelette articulé aux proportions humaines (bassin, colonne, cou, tête, mâchoire, bras, mains à doigts, jambes avec genoux), peau livide veinée avec plaies et coulures de sang, vêtements de mineur déchirés et tachés, casques, côtes apparentes.
- **Animation** : démarche titubante et boiteuse, bras tendus, tête ballante, mâchoire qui claque, coups portés, recul, effondrement des genoux à la mort.
- **Mutilations** : un tir puissant peut arracher un bras (le zombie continue d'avancer), un coup fatal violent peut le décapiter.

![Zombies](docs/zombies.jpg)

## Nouveautés de la version 1.2

- **Saut** et contrôle en l'air ; les caisses deviennent accessibles.
- **Ascenseurs** dans les secteurs 1 à 3, menant à des plates-formes inaccessibles autrement.
- **Embuscades** : prendre certaines cartes d'accès ouvre des failles d'où surgissent des monstres.
- **Coupure de courant** dans le secteur 3 : éclairage rouge de secours, sirène, lampe torche.
- **Ennemis plus crédibles** : ombres portées, liseré lumineux sur la peau, recul à l'impact, respiration, débris de chair, éclaboussures de sang sur les murs, traçantes des tirs.
- **Ambiance** : poussière dans les faisceaux lumineux, jets de vapeur des tuyauteries, balancement de l'arme, amorti à l'atterrissage.

## Graphismes (version 1.1)

- **Textures photo** 512×512 pour murs, sols, plafonds, portes et caisses (métal, béton, roche, caillebotis), combinées à des détails propres au jeu (bandes de danger, écrans, voyants, signalétique « SORTIE »).
- **Éclairage par pixel** : relief des surfaces (normal maps), reflets spéculaires selon la brillance de chaque matériau, lumières statiques pré-calculées avec ombres, 4 lumières dynamiques (tirs, explosions, projectiles), surfaces émissives.
- **Post-traitement** : rendu HDR, halo lumineux (bloom), courbe de tons cinéma (ACES), étalonnage, vignettage et grain.
- **Effets** : fumée éclairée (explosions, roquettes, canons), impacts de balles et traces d'explosion persistants, taches de sang, faisceaux lumineux sous les plafonniers.
- **Modèles** : ennemis aux formes organiques lissées (articulations, peau humide luisante, yeux lumineux), armes en métal réfléchissant, niveau de détail adapté à la distance.

## Compiler

Prérequis : JDK 17+ et le SDK Android (plateforme 35). Indiquer le SDK via `ANDROID_HOME` ou `local.properties` (`sdk.dir=...`).

```bash
./gradlew :core:test            # tests (logique, niveaux, audio, police)
./gradlew :app:assembleRelease  # APK : app/build/outputs/apk/release/app-release.apk
```

Captures d'écran hors écran (Linux avec Mesa) :

```bash
EGL_PLATFORM=surfaceless ./gradlew :desktop:run --args="$PWD/desktop/out"
```

## Architecture

```
core/     Jeu complet en Kotlin pur, indépendant d'Android (testable sur JVM)
  resources/tex/  Textures préparées (couleur, relief + brillance, émissif)
  world/    Cartes ASCII, cellules, portes, lumières
  game/     Simulation : physique, armes, IA (champ de navigation), boss, sauvegarde
  gfx/      Rendu OpenGL ES 2.0 : maillage du décor + éclairage pré-calculé, modèles low-poly, ciel, textures procédurales
  audio/    Synthèse des effets, séquenceur musical, mélangeur
  ui/       HUD, menus, police bitmap 5x8 avec accents
app/      Adaptateur Android : GLSurfaceView, AudioTrack, vibrations, SharedPreferences
desktop/  Banc de test : rendu headless (LWJGL + Mesa) pour captures automatiques
tools/    bake_textures.py (textures), maps.py + check_maps.py (cartes : validation et export vers LevelMaps.kt)
```

Pour régénérer les textures (nécessite Python 3, numpy, Pillow et un accès à dl.polyhaven.org) :

```bash
python3 tools/bake_textures.py
```

Aucune dépendance externe dans l'application (uniquement le SDK Android et la bibliothèque standard Kotlin). Les textures sont décodées par Android (BitmapFactory) au lancement.

## Vérifications effectuées

- 24 tests automatisés : saut, ascenseurs, embuscade et coupure de courant, présence et format des 50 textures embarquées, chargement des 4 cartes, collisions, marches, portes, armes et munitions, IA, sauvegarde, couverture de la police, sons et musiques non silencieux, **pilote automatique qui traverse chaque secteur avec la vraie physique** jusqu'à la sortie (et jusqu'au boss).
- 12 shaders (dont post-traitement) validés avec `glslangValidator` (GLSL ES 1.00, profil des téléphones).
- Captures réelles produites par le moteur via OpenGL ES (Mesa llvmpipe).
- APK signé (schéma v2) et vérifié avec `apksigner`.

**Non vérifié** : le jeu n'a pas pu être exécuté sur un téléphone ou un émulateur Android dans l'environnement de développement (pas d'accélération matérielle disponible). La fluidité réelle (la version 1.1 est nettement plus exigeante pour le processeur graphique, elle vise un téléphone récent), le ressenti des commandes et la latence audio restent à confirmer sur votre appareil.

## Remarques

- `app/debug.keystore` est une clé de signature de développement (mot de passe `android`) versionnée volontairement : elle permet d'installer les versions suivantes par-dessus la précédente sans perdre la sauvegarde. Elle n'a aucune valeur de sécurité et ne doit pas servir à une publication sur le Play Store.
- Le rendu est plafonné à 720 lignes puis agrandi à l'écran, pour rester fluide sur les téléphones modestes.

## Crédits

Textures de matériaux dérivées de photos [Poly Haven](https://polyhaven.com) sous licence **CC0** (domaine public), retravaillées pour le jeu : `metal_plate`, `metal_plate_02`, `cliff_side`, `container_side`, `painted_metal_shutter`, `concrete_floor_worn_001`, `metal_grate_rusty`, `concrete_panels`, `dry_ground_rocks`, `rusty_metal_02` (auteurs : Rob Tuytel, Dimitrios Savva, Amal Kumar, James Ray Cock, Jenelle van Heerden, Dario Barresi, Rico Cilliers, Charlotte Baglioni). Tout le reste (code, cartes, modèles, sons, musique, textures procédurales) est original.
