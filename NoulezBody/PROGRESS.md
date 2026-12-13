# PROGRESS — NoulezBody

État au 13/12/2026 — version **1.3.0** (versionCode 4, base de données v3).

## 1. Avancement par phase (§ 12 du cahier des charges)

| # | Phase | État | Validation |
|---|---|---|---|
| 1 | Socle : Gradle, thème, logo, icône adaptative, splash, navigation, À propos | ✅ | build + tests |
| 2 | Données : entités Room, DAO, repositories, 35 exercices initiaux (84 avec les fiches depuis 1.3.0), tests DAO | ✅ | `DaoTest`, `MigrationTest` |
| 3 | Registre des exercices (CRUD, recherche, filtres, archivage) | ✅ | build + parcours UI |
| 4 | Entraînements / séances / séries (duplication, glisser-déposer, n séries, appliquer à toutes) | ✅ | build + parcours UI |
| 5 | Séance en cours : saisie, minuteur (service de premier plan, notification, vibration), performances antérieures, récapitulatif | ✅ | parcours UI |
| 6 | Historique, correction a posteriori, calendrier | ✅ | parcours UI (liste) |
| 7 | Moteur de progression + tests + intégration | ✅ | `ProgressionEngineTest` |
| 8 | Suivi corporel : profil, pesées, IMC, écarts | ✅ | `CalculationsTest`, test UI pesée |
| 9 | Statistiques et graphiques (Vico) | ✅ | `CalculationsTest` (statistiques mensuelles) |
| 10 | Accueil (tableau de bord) | ✅ | parcours UI |
| 11 | Réglages, export/import JSON, CSV, Auto Backup | ✅ | `BackupRoundTripTest` |
| 12 | Finitions : états vides, accessibilité, mode sombre, lint | ✅ | `lint` : aucun problème |
| 13 | Release : APK signé, README, CHANGELOG | ✅ | `apksigner verify` |

**Dernière vérification (1.3.0, 13/12/2026)** : `./gradlew test lint assembleRelease`
- **93 tests réussis sur 93**, dont les tests UI de parcours (séance chronométrée, fiches, grande police) ;
- lint : « No issues found » ;
- APK release signé (schéma v2, même certificat) et minifié : 4,8 Mo (dont ≈ 2 Mo de schémas des fiches).

### Critères d'acceptation (§ 13)

| Critère | État |
|---|---|
| Exercice créé une fois, réutilisé dans plusieurs séances et entraînements | ✅ |
| Entraînement complet préparé à l'avance, dupliqué, réordonné par glisser-déposer | ✅ |
| Repos de 60 s par défaut entre séries et entre exercices, modifiables | ✅ (depuis 1.2.0 : repos entre exercices = repos de la dernière série) |
| Performances précédentes visibles ; validation en un tapotement ; minuteur automatique écran éteint | ✅ (service de premier plan ; voir limites § 4) |
| Cibles légèrement supérieures, une variable à la fois, avec justification | ✅ |
| Historique exact après modification ou renommage | ✅ (noms et cibles figés dans la séance réalisée) |
| Date de naissance, sexe, taille, pesées datées ; IMC et écarts | ✅ |
| Graphiques poids, IMC, séances par mois, performances par exercice | ✅ |
| Accueil : date, dernière séance (date et nom), indicateurs clés | ✅ |
| À propos : version, code de version, date de build | ✅ |
| Export puis import à l'identique | ✅ (test d'aller-retour) |
| Mise à jour (nouveau schéma) sans perte de données | ✅ mécanisme en place (schéma exporté, migrations, pas de migration destructive, test). Migration réelle 1 → 2 en 1.2.0, testée sur un jeu de données complet. |
| APK release installé et fonctionnel sur un smartphone réel | ⚠️ **Non vérifiable ici** : pas d'appareil ni d'émulateur (pas de KVM). À contrôler à l'installation. |
| Tests et lint au vert | ✅ |

### Évolution 1.1.0 — partage d'entraînements

Demande : enregistrer un entraînement et le partager avec une autre personne équipée de
l'application, qui peut l'importer.

| Élément | Réalisation |
|---|---|
| Format | JSON `noulezbody-program`, `formatVersion` 1 (`data/share/ProgramShareModels.kt`) : plan seul, exercices référencés par nom et décrits dans le fichier |
| Envoi | Menu d'un entraînement → « Partager » → feuille de partage Android (FileProvider, fichier temporaire du cache, lecture seule) ou « Enregistrer dans un fichier » (sélecteur Android) |
| Import | Icône « Importer un entraînement » (sélecteur Android) ou « Ouvrir avec NoulezBody » (intent-filters VIEW / SEND), puis résumé et confirmation |
| Tests | `ProgramShareTest` (7 tests : aller-retour, rapprochement des exercices, conflits de noms, charges exclues, absence de données personnelles, refus des fichiers invalides, nom de fichier) ; `ProgramShareUiTest` (2 tests : feuille de partage, import d'un fichier reçu) |

Hypothèses propres à cette évolution :
1. **Canal de partage** : fichier transmis par une application tierce (messagerie, e-mail,
   Drive…). Pas de serveur ni de lien : l'application reste sans accès Internet, comme l'impose
   le cahier des charges.
2. **Contenu partagé** : le plan uniquement. Pas d'historique, de pesées, de profil, ni de
   charge maximale (réglage personnel). Les **charges cibles** sont incluses par défaut, avec
   une case pour les exclure.
3. **Rapprochement des exercices** : même nom (casse ignorée) **et** même type de mesure → l'exercice
   du registre est réutilisé, sans le modifier. Sinon il est créé, suffixé « (importé) » si le
   nom est pris par un exercice de l'autre type.
4. **Doublon de nom d'entraînement** : l'import n'écrase jamais rien. Le nouvel entraînement est
   suffixé « (importé) », puis « (importé) 2 », etc.
5. **Après import** : l'entraînement s'ouvre. Il devient actif seulement s'il n'y avait aucun
   entraînement actif, comme à la création.
6. **Types de fichiers acceptés** : `application/json`, plus `application/octet-stream` et
   `text/plain` dans le sélecteur, car certaines messageries ne transmettent pas le type JSON.
   Le contenu est de toute façon vérifié (format, version, bornes) ; taille limitée à environ
   1 Mo.

### Évolution 1.2.0 — séance chronométrée, repos, ordre libre, progression, sauvegarde

Demandes de l'utilisateur et réalisation :

| Demande | Réalisation | Test |
|---|---|---|
| Séance chronométrée : pause, reprise, arrêt | Barre chrono + Pause/Reprendre + Terminer ; colonnes `pausedAt`, `pausedTotalMs` ; durée = fin − début − pauses (historique, accueil, récapitulatif) ; en pause, repos figé et contenu masqué | `WorkoutSessionTest`, `WorkoutFeaturesUiTest` |
| Sonnerie de fin de repos + muet | `RestAlert` : 3 bips sur le flux **alarme** (le flux « notifications » utilisé avant est coupé en mode vibreur : cause probable du « j'ai juste vibration ») ; bouton muet (panneau du minuteur, menu de la séance) ; « Tester l'alerte » dans les Réglages | `WorkoutFeaturesUiTest` (muet) ; son : à vérifier sur téléphone |
| Sauvegarde / import des données (changement de téléphone) | Existait (Réglages → Données) mais peu visible : section en tête des Réglages, date de dernière sauvegarde, envoi direct (e-mail, Drive), réglages inclus | `BackupRoundTripTest` (+2 tests) |
| Repos entre exercices = repos de la dernière série de l'exercice précédent | Règle appliquée ; « Repos après l'exercice » retiré de l'éditeur et des Réglages | `WorkoutFeaturesUiTest` (120 s et non 300 s) |
| Remplacer un exercice / ordre différent | Puces « Remplacer » et « Changer l'ordre » sur la page de l'exercice ; remplacement possible après des séries validées ; prochain exercice = suivant restant, avec retour au début | `WorkoutSessionTest`, `WorkoutFeaturesUiTest` |
| Retour sur l'exercice en cours | Colonne `currentExerciseLogId` ; ouverture sur cet exercice (accueil, notification, après pause) ; l'écran suit l'exercice si l'ordre change | idem |
| Compte à rebours qui continue hors de l'écran de séance (sans pause) | Déjà le cas (service de premier plan) ; l'accueil affiche maintenant le temps restant ; la notification rouvre la séance | `WorkoutFeaturesUiTest` |
| « Ensuite : … » tenant compte du nom de la série | Même libellé que la carte (« Série 1 », « Échauff. ») ; avant, l'échauffement décalait la numérotation | `WorkoutFeaturesUiTest` |
| Adapter le repos d'une série en séance sans modifier l'entraînement | Stepper « Repos après la série » ; colonne `restOverrideSec` distincte du repos prévu, donc ignorée par le moteur de progression | `WorkoutSessionTest`, `WorkoutFeaturesUiTest` |
| Voir la dernière séance pendant l'exercice ; objectif progression ou maintien | « Dernière fois : … » par série, badge ↑ / = / ↓, bilan par exercice et objectif dans le récapitulatif | `WorkoutSessionTest` (comparaison) |

**Mise à jour sans perte** : même `applicationId` et même clé de signature, `versionCode` 3 > 2,
migration Room 1 → 2 (`Migrations.MIGRATION_1_2`, quatre `ALTER TABLE … ADD COLUMN`, aucune
donnée modifiée), base toujours construite **sans** migration destructive. Test
`MigrationTest.migration 1 vers 2 conserve toutes les donnees` : base v1 complète (programme,
historique, séance en cours, profil, pesée) relue à l'identique après migration.

Hypothèses propres à cette évolution :
1. **Comparaison avec la dernière séance** : séries de travail validées, appariées dans l'ordre ;
   la charge prime, puis les répétitions (ou la durée), comme dans la logique de progression.
   Ex. 82,5 kg × 6 après 80 kg × 12 = progrès. Une série manquante compte comme « en baisse ».
2. **Pause** : tant que la séance est en pause, on ne peut pas valider de série (contenu masqué) ;
   le repos en cours est figé puis reprend où il en était. Le repos « réellement pris » exclut la pause.
3. **Remplacement après des séries validées** : les séries faites restent à l'exercice d'origine,
   les séries restantes passent au remplaçant, inséré juste après.
4. **Ordre modifié** : uniquement pour la séance en cours ; l'entraînement enregistré ne change pas.
5. **Sonnerie** : volume des alarmes du téléphone, donc audible en mode vibreur ; le mode
   « Ne pas déranger » peut la couper selon le réglage des alarmes du téléphone.
6. **« Arrêter l'entraînement »** : « Terminer » (enregistré, compte pour la progression) ou
   « Abandonner » (conservé comme abandonné), comme avant.

### Évolution 1.3.0 — fiches d'exercices

Demande : « Complète la liste des exercices et ajoute les fiches par exercice. Pour les exercices
déjà créés, ne supprime pas […], associe la fiche d'exercice si elle existe sinon n'associe pas de
fiche d'exercice. » Source : paquet `fiches-exercices` fourni (77 fiches, `exercices.json` v1.0,
schémas SVG/PNG).

| Demande | Réalisation | Test |
|---|---|---|
| Ajouter les fiches | `assets/guides/` : `exercices.json` copié tel quel, 77 schémas PNG convertis en WebP sans perte (≈ 2,3 Mo) ; fiche complète dans le détail d'un exercice et pendant la séance (bouton « Fiche ») | `ExerciseGuideTest` (77 fiches complètes, schémas présents), `ExerciseGuideUiTest` |
| Compléter la liste | Chaque fiche sans exercice associé devient un exercice (49 sur un jeu initial intact ; 84 exercices sur une nouvelle installation) | `MigrationTest` (nouvelle installation, 2 → 3) |
| Ne rien supprimer | Migration 2 → 3 : `ADD COLUMN guideId` puis `UPDATE … WHERE guideId IS NULL` et `INSERT OR IGNORE … WHERE NOT EXISTS` ; aucun `DELETE`, aucun renommage | `MigrationTest` : identifiants, noms, charge max, notes, archivage et historique relus à l'identique |
| Associer si la fiche existe, sinon rien | 1) nom identique à celui d'une fiche (casse ignorée) ; 2) 28 exercices du jeu initial ↔ fiche du même mouvement (tableau ci-dessous) ; sinon `guideId` reste vide | `MigrationTest`, `ExerciseGuideTest` |

Correspondances retenues pour le jeu initial (interprétation : même mouvement, même matériel
principal) :

| Exercice existant | Fiche |
|---|---|
| Squat | Squat classique |
| Fentes aux haltères | Fente avant |
| Leg extension / Leg curl | Extension des jambes / Flexion des jambes à la machine |
| Mollets debout | Extension des pieds |
| Soulevé de terre / Soulevé de terre roumain | mêmes noms |
| Rowing barre / Rowing haltère unilatéral | Tirage horizontal à la barre / avec haltère |
| Tractions | Traction à la barre fixe |
| Tirage vertical à la poulie / Tirage horizontal à la poulie | Tirage-poitrine à la poulie haute / Tirage à la poulie basse |
| Développé couché / Développé incliné aux haltères / Pompes | Développé couché / Développé incliné / Pompes |
| Dips | Répulsion à la machine (barres parallèles) |
| Développé épaules aux haltères / Élévations latérales | Développé assis avec haltères / Élévation latérale |
| Curl biceps à la barre / aux haltères / Curl marteau | Biceps à la barre / avec haltères / « prise marteau » |
| Extension triceps à la poulie / Barre au front | Triceps à la poulie haute / Extension triceps couché à la barre |
| Crunch / Relevés de jambes suspendu | Enroulement vertébral / Relevé de jambes suspendu |
| Gainage (planche) / Gainage latéral / Rameur | Planche / Planche latérale / Rameur |

Sans fiche (aucun équivalent dans le paquet) : Écarté à la poulie, Presse à cuisses (la fiche
« Développé des jambes pointes extérieures » est une variante), Hip thrust (« Relevé de bassin »
est un relevé de bassin abdominal, pas un hip thrust), Mollets assis, Développé militaire (barre
debout ≠ haltères assis), Face pull, Marche du fermier. L'utilisateur peut leur associer une fiche
à la main (détail de l'exercice → « Associer »).

Hypothèses propres à cette évolution :
1. **Classement des nouveaux exercices** (groupe, équipement, mesure, incrément) : interprétation de
   chaque fiche, modifiable. Étirements → groupe « Autre », mesure en durée (sauf l'étirement actif
   des ischio-jambiers, en répétitions) ; échauffement → « Cardio », durée ; Chaise, Planche et
   Planche latérale → durée ; matériel « aucun ou haltères » → poids du corps avec lest possible.
   Incréments : barre/machine/poulie 2,5 kg, haltères 1 kg (comme le jeu initial).
2. **Une fiche peut servir à plusieurs exercices** (ex. « Planche » personnel et « Gainage
   (planche) ») ; elle n'est alors pas ajoutée comme nouvel exercice.
3. Un exercice **renommé** par l'utilisateur n'est associé que si son nouveau nom est celui d'une
   fiche ; la fiche correspondante est alors ajoutée comme nouvel exercice.
4. **Exercices supprimés après la mise à jour** : ils ne sont pas recréés (l'ajout n'a lieu qu'une
   fois : mise à jour, nouvelle installation ou restauration d'une sauvegarde antérieure à 1.3.0).
5. **Schéma** sur fond blanc aussi en thème sombre (couleurs prévues pour un fond clair) ;
   description vocale : muscles principaux et secondaires.
6. **Origine du contenu** (README du paquet) : liste et pages d'après « Musculation – Anatomie et
   mouvements » (P. Manocchia, Broquet) ; explicatifs et schémas originaux. La référence de page et
   une mention « à titre informatif » figurent au bas de chaque fiche.

### Retour terrain (premier test sur téléphone réel, grande police système)

| Défaut | Cause | Correction | Test de non-régression |
|---|---|---|---|
| Profil : libellés affichés une lettre par ligne | Trois paires « libellé – valeur » côte à côte dans une même ligne ; la valeur prenait toute la place | Une ligne par donnée ; le libellé garde au moins la moitié de la largeur (`LabeledValue`) ; idem « À propos » | `LargeFontLayoutTest` (police ×1,3, écran 320 dp) |
| Graphiques sans titre visible (Statistiques, Corps) | Titre utilisé uniquement comme description TalkBack | Cartes titrées | `LargeFontLayoutTest` |
| Sélecteur de période tronqué (Statistiques) | Boutons segmentés de largeur fixe | Puces passant à la ligne | capture `police-statistiques` |

Leçon retenue : les tests d'interface couvraient seulement le parcours critique, à la taille de
police par défaut. `LargeFontLayoutTest` ajoute un contrôle en grande police, avec des captures
des écrans principaux.

## 2. Choix techniques et justifications

| Sujet | Choix | Justification |
|---|---|---|
| Langage, UI | Kotlin 2.4.21, Jetpack Compose (BOM 2026.12.00), Material 3 1.5.0 | Imposés. Kotlin 2.5.0 **écarté** : Hilt 2.61 ne lit pas encore ses métadonnées (kotlin-metadata-jvm ≤ 2.4). |
| Build | AGP 9.5.3 (Kotlin intégré), Gradle 9.9.4, KSP 2.3.15, version catalog | Dernières versions stables. |
| SDK | minSdk 26, compileSdk / targetSdk 37 (minor 2) | Le BOM Compose 2026.12.00 exige compileSdk 37.2. |
| Architecture | MVVM + couches domain / data, `StateFlow`, module unique `:app` | Un seul module suffit pour une application personnelle et allège le build. Les paquets reproduisent les couches. |
| Persistance | Room 2.8.5, schéma exporté (`app/schemas/`), **sans** `fallbackToDestructiveMigration` | Aucune perte silencieuse : une migration manquante fait échouer l'ouverture au lieu d'effacer les données. |
| Réglages | DataStore Preferences 1.3.0 | Recommandé à la place de SharedPreferences. |
| Injection | Hilt 2.61 | Imposé. |
| Navigation | Navigation Compose 2.10.2, routes typées `@Serializable` | Sûreté de typage des arguments. |
| Graphiques | Vico 3.4.0 | Imposé. Bandes de catégories IMC et moyenne mobile dessinées par-dessus. |
| Glisser-déposer | `sh.calvin.reorderable` 3.1.0 | Compose n'offre pas de liste réordonnable native. Bibliothèque stable, sans dépendance réseau. |
| Minuteur | Service de premier plan `specialUse` + `WAKE_LOCK` partiel ; horloge `elapsedRealtime` | Continue écran éteint et n'est pas faussé par un changement d'heure. Type `specialUse` : aucun autre type ne correspond à un minuteur de repos. |
| Sérialisation | kotlinx.serialization 1.13.0 (JSON versionné : `formatVersion` + `dbVersion`) | Imposé. Import refusé si le fichier vient d'une version plus récente. |
| Tests | JUnit 4, Robolectric 4.18.1 (SDK 36), Compose UI Test, Hilt testing | **Aucun émulateur disponible** (pas de KVM) : tous les tests, UI compris, tournent sur la JVM. |
| Release | R8 + réduction des ressources ; règles pour kotlinx.serialization et les entités Room | Hilt, Room et Compose fournissent leurs propres règles. Vérifié dans `mapping.txt` : routes et sérialiseurs conservés. |
| Dépôts Maven | Miroir Google Maven Central en plus de `google()` | Contourne les erreurs HTTP 429 rencontrées pendant le développement. |
| KSP | `ksp.incremental=false` | Contourne l'erreur KSP « Number of loaded files in snapshots differs » sur les sources de test. |
| Permissions | VIBRATE, POST_NOTIFICATIONS, FOREGROUND_SERVICE (+ SPECIAL_USE), WAKE_LOCK | **Pas d'INTERNET.** WAKE_LOCK s'ajoute à la liste du cahier des charges : sans lui, la fin du repos peut être retardée écran éteint. La permission `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` est ajoutée automatiquement par AndroidX Core (récepteurs internes, non exportés). |

## 3. Hypothèses retenues (points non tranchés par le cahier des charges)

1. **Mode « affichage seul » des suggestions** : les cibles du plan restent inchangées. La
   suggestion est affichée à côté (badge « ↑ proposé ») et peut être appliquée d'un geste.
2. **Seules les séances terminées** (`COMPLETED`) comptent pour la progression, les statistiques
   et les records. Les séances abandonnées restent visibles dans l'historique.
3. **Décharge** = un incrément de charge, plafonné à 10 % de la charge (règle « −1 incrément,
   ≤ 10 % »).
4. **Couleurs des écarts** (poids, IMC) **neutres** vis-à-vis de l'objectif : une hausse n'est ni
   « bonne » ni « mauvaise », l'objectif de l'utilisateur n'étant pas connu.
5. **Programme actif** mémorisé dans les réglages (DataStore) plutôt qu'en base.
6. **CSV** : séparateur « ; », virgule décimale, BOM UTF-8. C'est le format qu'Excel ouvre
   directement en configuration belge.
7. **Chronomètre des exercices en durée** : l'arrêter renseigne la durée réalisée ; la série
   reste à valider explicitement.
8. **Prochaine séance** (accueil) : celle qui suit, dans le programme actif, la dernière séance
   terminée de ce programme (ordre cyclique).
9. **IMC des statistiques** : calculé avec la **taille actuelle** du profil (la taille n'est pas
   historisée).
10. **Moyenne mobile** du poids : calculée sur toute la série, puis filtrée selon la période
    affichée. Le début de période n'est ainsi pas faussé.
11. **Démarrer une séance vide** (sans exercice) est refusé, avec un message.
12. **Bornes de saisie** : repos 0–900 s ; incréments 0,25–50 kg ; poids 20–400 kg ;
    taille 50–260 cm.
13. **Après validation de la dernière série d'un exercice**, l'écran passe automatiquement à
    l'exercice suivant, pendant que le repos d'après-exercice démarre.
14. **Navigation de la séance en cours** pilotée par le statut en base : une séance terminée ou
    abandonnée ferme l'écran, même après une recréation de l'activité.
15. **Pesée le même jour** : une seule pesée par date. Une seconde saisie propose de remplacer
    la première.
16. **Libellés de la barre inférieure** : taille de police ajustée automatiquement (8 à 12 sp)
    pour que « Entraînements » reste entier sur les écrans étroits.

## 4. Limites connues

- **Pas de test sur appareil réel ni sur émulateur** dans cet environnement. Points à vérifier en
  priorité à l'installation :
  - minuteur écran éteint et vibration ;
  - notification et demande de permission (Android 13+) ;
  - restauration par Auto Backup.
- **Économiseurs de batterie des constructeurs** (Samsung, Xiaomi, Huawei…) : ils peuvent
  arrêter les services de premier plan. En cas de minuteur interrompu, exclure NoulezBody de
  l'optimisation de batterie.
- **Tests UI Robolectric** : écran par défaut (320 × 470 dp). Aux tailles plus grandes, un
  `AlertDialog` Material 3 contenant un champ texte ne devient jamais « idle » sous Robolectric.
  Le phénomène a été reproduit **hors de l'application** avec un composant minimal : c'est un
  artefact de l'outil, pas un défaut de l'application.
- **Bouton flottant étendu** : le texte de l'`ExtendedFloatingActionButton` n'apparaissait pas
  dans l'arbre d'accessibilité observé en test. Le composant `AddFab` fixe donc explicitement
  libellé, rôle et action. À confirmer avec TalkBack sur appareil.
- **Taille non historisée** : l'IMC passé est recalculé avec la taille actuelle (hypothèse 9).
- **Fiches d'exercices** : affichage contrôlé par captures Robolectric (320 dp, police normale et
  ×1,3), pas encore sur téléphone réel. Le chargement en version minifiée (R8) n'est pas couvert
  par les tests (sérialiseurs conservés d'après `mapping.txt`, comme pour le partage).
- **Sonnerie de fin de repos** : non vérifiable ici (pas de haut-parleur sous Robolectric). À
  contrôler avec Réglages → « Tester l'alerte de fin de repos ».
- **Sauvegarde 1.2 vers une version plus ancienne** : refusée (base v2 plus récente), sans rien
  modifier. Restaurer dans la 1.2 ou plus récente.
- **Très petits écrans en très grande police** (320 dp, ×1,3) : le libellé « Entraînements » de la
  barre inférieure est tronqué, et l'axe des dates des graphiques peut couper le premier
  libellé. Ce cas ne se produit pas sur un écran de 360 dp ou plus.
- **Partage** : l'icône « NoulezBody » dans « Ouvrir avec » dépend de l'application qui a reçu
  le fichier et du type qu'elle annonce. À défaut, utiliser le bouton « Importer un entraînement ».
  Non testé sur appareil réel (même réserve qu'au § 1).
- **Pas de widget ni de synchronisation** entre appareils (hors périmètre, application hors
  ligne).

## 5. Pistes d'amélioration

- Historiser la taille dans les mesures corporelles (IMC passé exact).
- Rappel automatique de sauvegarde (par exemple tous les 30 jours).
- Mesures complémentaires : tour de taille, masse grasse.
- Raccourci d'application ou tuile « Démarrer la prochaine séance ».
- Test instrumenté sur appareil réel (minuteur écran éteint) dès qu'un appareil est disponible.
- Profils de référence (Baseline Profiles) pour accélérer le premier démarrage.
