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
   **Remplacé en 1.6.2** (tonnage et repos, voir « Correctif 1.6.2 »).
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

### Évolution 1.7.0 — fiches des exercices fournis qui n'en avaient pas

Demande : « Regarde les exercices sans fiches et complète ».

**Constat.** 7 des 35 exercices du jeu initial n'avaient aucune fiche équivalente dans le paquet
1.3.0. La liste figurait déjà dans `GuideSeedData` :
- Presse à cuisses ;
- Hip thrust ;
- Développé militaire ;
- Face pull ;
- Écarté à la poulie ;
- Mollets assis ;
- Marche du fermier.

Les 77 exercices créés depuis les fiches en ont tous une. Les exercices que l'utilisateur a créés
lui-même ne sont pas visibles depuis le code : il peut leur associer une fiche existante via
« Choisir une fiche ».

**Contenu**
- Fiches 78 à 84, au format du paquet (`exercices.json` passe en version 1.1).
- Textes rédigés pour l'application, sur les consignes techniques usuelles.
- `reference_livre` est à `null` : ces exercices ne sont pas dans l'index du livre, donc l'écran
  n'affiche pas de page.
- Schémas générés par `assets/bodymap_generator.py` du paquet. Le rendu Chromium à ×1,5 donne
  630 × 705 px, puis conversion en WebP sans perte. Contrôle : la fiche 45 regénérée par ce
  procédé est identique à l'originale, à l'anticrénelage près.
- Muscles retenus (interprétation) :

| Fiche | Principaux | Secondaires |
|---|---|---|
| Presse à cuisses | quadriceps, grand fessier | ischio-jambiers, adducteurs |
| Hip thrust | grand fessier | ischio-jambiers, quadriceps, adducteurs |
| Développé militaire | deltoïdes antérieurs | deltoïdes latéraux, triceps, trapèzes |
| Face pull | deltoïdes postérieurs | coiffe des rotateurs, rhomboïdes, trapèzes |
| Écarté à la poulie | pectoraux | deltoïdes antérieurs |
| Mollets assis | mollets (soléaire) | — |
| Marche du fermier | avant-bras, trapèzes | obliques, transverse, lombaires, grand fessier, mollets |

**Vidéos**
- Même méthode qu'en 1.4.0 : recherche YouTube par nom, puis vérification oEmbed (vidéo en ligne,
  titre et chaîne relevés le 20/12/2026).
- Choix fondé sur le titre, vidéos non visionnées.
- Toutes sont en français, avec une correspondance « exacte ».

**Base v4, sans perte**
- Schéma identique ; `4.json` ne diffère de `3.json` que par le numéro de version.
- `MIGRATION_3_4` appelle `GuideSeedData.linkAddedInV4` : la fiche n'est posée que sur un exercice
  de même nom (casse ignorée) **et sans fiche**.
- Les fiches 78 à 84 (`ADDED_IN_V4`) ne créent jamais d'exercice, y compris dans
  `GuideSeedData.apply`. Le chemin 1.2 → 1.7 et une sauvegarde d'avant 1.3.0 ne recréent donc pas
  un exercice supprimé.
- Restauration d'une sauvegarde v3 : même association que la migration.

### Correctif 1.6.4 — répétitions proposées après une hausse de charge

Signalement (capture) : « Cible 120 kg × 15 / Proposé : 122,5 kg × 8 » — « la proposition de
progression n'est pas très pertinente ».

| Constat | Correctif | Test |
|---|---|---|
| Fourchette 8–15, toutes les séries à 15 → +2,5 kg et reps ramenées à 8 (tonnage 1 800 → 980 kg ; 1RM estimé 180 → 155 kg) | `ProgressionEngine.repsAfterLoadIncrease` : reps à effort équivalent, 1RM d'Epley `charge × (1 + reps/30)`, arrondi inférieur, borné à [minimum ; reps − 1] | `ProgressionEngineTest` : cas signalé (→ 122,5 × 14), bornes |

Hypothèses :
1. **Formule d'Epley** (déjà utilisée par l'application pour le 1RM estimé). Sa précision se
   dégrade au-delà de 10 répétitions, mais elle sert ici à comparer deux charges très proches
   (+2 à 10 %), où l'erreur relative est faible. Cohérent avec la recommandation ACSM 2009 de
   +2 à 10 % de charge quand les répétitions dépassent la cible.
2. **Arrondi à l'inférieur** : la proposition reste atteignable.
3. Exercices en durée et premier lest : règle inchangée (pas de formule reconnue équivalente).
4. La limite notée plus haut (le moteur repart des **cibles**, pas des valeurs réalisées) n'est
   pas modifiée ici : en attente de décision.

### Vérification du 20/12/2026 — progressions sur toutes les séries

Question : « les améliorations de charge ne sont pas proposées que sur la première série après
échauffement ». Test `ProgressionAcrossSetsTest` (base de données → démarrage → séries réalisées
→ séance suivante ; 2 échauffements + 4 séries de 40 kg × 10, fourchette 8–12) :
- +1 répétition proposée **une série à la fois**, tour à tour sur les séries 1, 2, 3 puis 4
  (règle « une seule variable à la fois » du moteur) ;
- quand les 4 séries sont à 12 : **+2,5 kg sur les 4 séries de travail**, répétitions à 8 ;
- échauffements jamais modifiés.

Limite constatée (non corrigée) : le moteur repart des **cibles** de la dernière séance, pas des
valeurs réalisées ; des répétitions ou une charge au-delà de la cible ne sont pas prises en compte.

### Révision 1.6.3 — règle de comparaison confrontée aux sources professionnelles

Demande : « Tu peux aussi te renseigner sur des sites professionnels pour adapter tes
suggestions ». Recherche du 20/12/2026 (résumés et extraits indexés ; textes intégraux de l'ACSM
non accessibles depuis l'environnement de construction).

| Source | Élément retenu (explicite) | Effet dans l'application |
|---|---|---|
| ACSM, *Progression models in resistance training for healthy adults*, MSSE 2009 ; 41(3):687-708 (PubMed 19204579) | Surcharge progressive ; +2 à 10 % de charge quand on dépasse de 1 à 2 répétitions le nombre visé | Cohérent avec la double progression du moteur ; « charge plus lourde = ↑ » conservé |
| ACSM, *Resistance Training Prescription…: An Overview of Reviews*, MSSE 2026 ; 58(4):851-872 (remplace 2009) | Effort suffisant : près de l'échec (≈ 2–3 répétitions en réserve) ; charges basses ou hautes efficaces pour l'hypertrophie si l'effort suffit (résumés secondaires) | Justifie l'usage de l'effort perçu (RPE) |
| Zourdos et al., JSCR 2016 ; Helms et al., Strength Cond J 2016 ; 38(4):42-49 | Échelle RPE fondée sur les répétitions en réserve (RPE 10 = 0 en réserve, RPE 9 = 1…) ; précision moindre loin de l'échec | RPE −1 à performance et repos égaux = ↑ ; RPE +1 non compté en baisse |
| Schoenfeld et al., JSCR 2016 (PubMed 26605807) ; Grgic et al. 2017 ; méta-analyse 2024 | Repos plus longs (> 60–90 s) : gains un peu supérieurs, en partie via un tonnage plus élevé | « Même tonnage avec moins de repos » reste une progression de performance (densité) mais la réduction du repos n'est pas un objectif d'hypertrophie |
| Revue *Physiological Measurement* 2024 (PubMed 39178897) ; revues sur le volume | Tonnage (séries × reps × charge) = mesure du travail externe, ne tient pas compte de la proximité de l'échec | Tonnage conservé, complété par le RPE |

Analyse (interprétation, non issue d'une source) :
1. 1RM estimé (Epley / Brzycki) envisagé comme garde-fou quand la charge baisse : non retenu. Les
   deux formules divergent (30 kg × 20 : 50 kg selon Epley, 63,5 kg selon Brzycki) et leur
   précision se dégrade au-delà de 10 répétitions. Ex. 40 × 10 après 45 × 6 : 53,3 kg contre
   54,0 kg (Epley), 53,3 contre 52,3 (Brzycki), soit une force estimée équivalente.
2. Proposition non mise en œuvre (à valider) : plafonner l'incrément proposé par le moteur à 10 %
   de la charge (ACSM 2009) ; aujourd'hui l'incrément est fixe par matériel (ex. +2 kg sur un
   haltère de 10 kg = +20 %).

### Correctif 1.6.2 — comparaison « dernière fois » : tonnage et repos

Signalement (capture de séance) : « 40kg×10reps n'est pas nécessairement une baisse par rapport à
45kg×6reps. La progression peut passer par un maintien du produit Reps×poids et une réduction du
temps de repos ou par une augmentation du produit Reps×poids pour un même temps de repos ».

| Demande | Réalisation | Test |
|---|---|---|
| Tonnage (reps × poids) en hausse à repos égal = progression | `ProgressComparator.compare` : travail = charge × reps (ou × durée ; reps ou durée seules sans charge) | `WorkoutSessionTest.comparaison tonnage et repos` (40 × 10 après 45 × 6 et 45 × 8 → ↑) |
| Tonnage maintenu avec moins de repos = progression | Repos pris **avant** la série comparé (tolérance 5 s) | Même test (−15 s → ↑ ; −3 s → =) |
| Repos réellement pris | `ProgressComparator.workingPerfs` : repos mesuré après la série précédente (`restTakenSec`), sinon repos prévu ; première série : non comparé | `WorkoutSessionTest.repos avant chaque serie` |
| Cohérence avec le moteur de progression | +charge avec reps ramenées au bas de la fourchette reste « ↑ » (82,5 × 8 après 80 × 12) | Même test |

Hypothèses propres à ce correctif :
1. **Repos de référence** : celui qui précède la série (il conditionne la performance), et non le
   repos affiché sous la série (pris après elle).
2. **Cas mixtes** : gain (charge ou tonnage) obtenu avec plus de repos → « = Maintenu » ; tonnage
   plus faible avec moins de repos → « = Maintenu ». Aucun calcul de « densité » (tonnage / temps)
   n'est fait : il n'existe pas de règle de conversion reconnue entre secondes de repos et kilos.
3. **Charge plus lourde** à repos égal ou plus court → « ↑ » même si le tonnage baisse (double
   progression du moteur : +2,5 kg, répétitions ramenées au minimum de la fourchette).
4. **Lest ajouté ou retiré** (exercice au poids du corps) : tonnages non comparables (poids du corps
   inconnu), la charge prime.
5. Aucune donnée stockée ne change : les badges de l'historique sont recalculés.

### Correctif 1.6.1 — widgets bloqués sur « Chargement… »

Signalement : « Les widgets n'ont pas l'air de fonctionner : ils chargent indéfiniment sans rien
afficher ».

| Constat | Élément vérifié | Correctif | Test / contrôle |
|---|---|---|---|
| R8 avait fusionné `TrainingWidget` et `StatsWidget` en une classe (`dc3`, champ `$r8$classId`) | `mapping.txt` de l'APK 1.6.0 | `-keep class * extends GlanceAppWidget` (et des récepteurs) dans `proguard-rules.pro` | `mapping.txt` 1.6.1 : deux classes distinctes, noms conservés |
| WorkManager résolu en 2.7.1 (dépendance de Glance 1.2.0), compilé pour Room 2.2.5 ; l'application impose Room 2.8.5 | `gradle dependencies`, POM Maven de `work-runtime` 2.7.1 / 2.12.0 | `work-runtime(-ktx)` 2.12.0 explicite (compilé pour Room 2.7.0) | Suite complète ; permissions de l'APK identiques à la 1.6.0 |
| `provideGlance` attendait la base avant `provideContent` : Glance affiche la mise en page de chargement tant que le contenu n'est pas fourni, sans délai maximal avant le premier affichage | Sources de Glance 1.2.0 (`SessionWorker.runSession`) | `loadInitial` : 3 s au plus, valeur par défaut en cas d'erreur ; flux protégés (`safeForWidget`) | `WidgetPipelineTest.premiere lecture bornee et sans exception` |
| — | Chaîne complète (récepteur → session → vues publiées) | — | `WidgetPipelineTest` (2 widgets) |

Limites : aucun émulateur ni téléphone disponible dans l'environnement de construction ; la chaîne
est vérifiée sous Robolectric (build debug, non minifié) et la version publiée par l'examen du
fichier de correspondance R8. La cause exacte sur le téléphone n'a pas pu être observée
(journal système non accessible) : les trois défauts ci-dessus sont corrigés ensemble.

### Évolution 1.6.0 — séance libre ; correction du plantage des statistiques

Demandes : « démarrer une séance libre, c'est-à-dire non liée à un entraînement. L'utilisateur
choisit ses exercices, encode ses séries, repos… en cours de séance » ; « dans statistiques quand
je sélectionne par semaine puis par mois, ça fait planter l'application ».

| Demande | Réalisation | Test |
|---|---|---|
| Démarrer une séance libre | Bouton « Séance libre » sur l'accueil ; `StartWorkoutUseCase.startFree` crée une séance sans entraînement (`programId` et `sessionId` vides) et sans exercice ; une seule séance en cours à la fois (reprise sinon) | `WorkoutFeaturesUiTest.seanceLibre`, `WorkoutSessionTest` |
| Choisir ses exercices en séance | Écran d'accueil de la séance vide avec « Ajouter un exercice » ; ensuite mêmes outils qu'en 1.5.0 (puce et menu ⋮) | Test UI (2 exercices choisis) |
| Encoder séries et repos en séance | « Ajouter une série », steppers, repos par série, suppression d'une série en trop, retrait d'un exercice non commencé | Test UI (série ajoutée, repos +15 s appliqué au minuteur) ; `WorkoutSessionTest` |
| Non liée à un entraînement | Aucune écriture dans `programs`, `training_sessions`, `session_exercises`, `planned_sets` | Comptage des tables avant / après (test UI et test de données) |
| Plantage Statistiques semaine → mois | Cause reproduite : exception Vico « `CartesianValueFormatter.format` returned a blank string » (libellés mensuels lus alors que le graphique contenait encore les barres hebdomadaires). Correctif : libellés stockés dans le modèle du graphique avec les valeurs (`ExtraStore`) ; libellé jamais vide | `StatsUiTest` (échouait avant correctif, passe après) : semaine ↔ mois sur les 5 périodes |
| Widget « Entraînement » avec les séances, appui = ouverture | Glance 1.2.0 (`TrainingWidget`) : entraînement actif, séances (ordre du programme, nombre d'exercices, suggérée), appui → `MainActivity` démarre la séance et l'affiche (`WidgetIntents.startSession`) ; séance en cours → bandeau « Reprendre » | `WidgetTest` (données, contenu, action de chaque séance) ; `WidgetHistoryUiTest.actionsDesWidgets` (séance démarrée et affichée) |
| Le widget lance aussi une séance libre | Bouton « Séance libre » (`WidgetIntents.startFree`) ; si une séance est en cours, elle est reprise | `WidgetTest` ; `WidgetHistoryUiTest.actionsDesWidgets` |
| Widget « Statistiques » | `StatsWidget` : séances du mois, semaines d'affilée, total, dernier poids, dernière séance ; appui → onglet Statistiques | `WidgetTest` (données, contenu, action) ; test UI (onglet ouvert) |
| Mise à jour des widgets | `WidgetUpdater` : suit les données (programmes, historique, séance en cours, pesées) et met les widgets à jour ; `updatePeriodMillis` = 1 h | Non testé de bout en bout (nécessite un écran d'accueil réel) |
| Défaut trouvé lors de la vérification | Suppression d'une séance : l'écran se fermait avant l'écriture et pouvait l'annuler (échec intermittent du test UI). Correctif : suppression terminée (`NonCancellable`) puis fermeture | `WidgetHistoryUiTest` (3 exécutions réussies après correctif) |
| Modifier / supprimer une séance de l'historique | Existant vérifié : corriger / supprimer une série, note, supprimer la séance (confirmation). Ajouté : nom, date, heure, durée ; ajouter une série ; ajouter / retirer un exercice | `HistoryEditTest` (4 tests) ; `WidgetHistoryUiTest.modifierEtSupprimerUneSeanceDeLHistorique` |

Hypothèses propres à cette évolution :
1. **Nom** de la séance : « Séance libre » (historique, accueil, notification).
2. **Point de départ** : bouton sur l'accueil, visible quand aucune séance n'est en cours (avec ou
   sans entraînement actif).
3. **Séance vide** : terminée ou abandonnée sans aucun exercice, elle est supprimée au lieu d'être
   enregistrée (rien à conserver). Avec au moins un exercice, comportement normal.
4. En séance libre, le badge « Ajouté pendant la séance » n'est pas affiché (tous les exercices le
   sont).
5. Pas de suggestion de progression ni de comparaison « séance précédente » au niveau de la séance
   (aucun plan de référence) ; la comparaison par exercice (« Dernière fois ») reste affichée.
6. **Widget, « ouvrir la séance »** : l'appui **démarre** la séance (écran de séance en cours), le
   chemin le plus court pour s'entraîner. Une seule séance en cours à la fois : si une séance est
   déjà en cours, c'est elle qui s'ouvre (message affiché). Une séance démarrée par erreur
   s'abandonne (menu ⋮ → Abandonner).
7. **Widget Entraînement** : entraînement actif = celui des Réglages, sinon le premier non archivé
   (même règle que l'accueil). Plusieurs entraînements ne sont pas affichés.
8. **Couleurs des widgets** : thème Glance par défaut (couleurs dynamiques du téléphone sous
   Android 12+).
10. **Permission ajoutée par une dépendance** : `RECEIVE_BOOT_COMPLETED` (WorkManager, utilisé par
    Glance) ; jugée acceptable (aucun accès réseau). `ACCESS_NETWORK_STATE` reste retirée.
9. **Historique** : une série ou un exercice ajouté depuis l'historique est marqué « réalisé »
   (c'est un oubli de saisie) ; la durée saisie devient la durée effective (pauses remises à
   zéro) ; l'heure des séries est décalée avec l'heure de début.

### Évolution 1.5.0 — ajout d'un exercice en cours de séance

Demande : « possible d'ajouter un exercice en cours de séance (cela ne modifie pas l'entraînement
en tant que tel) […] il sait ajouter un exercice en cours de séance et ajoute alors ensuite les
séries et repos manuellement en cours de séance ».

| Demande | Réalisation | Test |
|---|---|---|
| Ajouter un exercice en séance | Bouton « Ajouter un exercice » sur chaque page d'exercice + menu ⋮ ; choix dans le registre ; exercice placé en fin de séance et affiché | `WorkoutFeaturesUiTest.ajoutExerciceEnSeance`, `WorkoutSessionTest` |
| Sans modifier l'entraînement | `AddExerciseToWorkoutUseCase` : n'écrit que dans la séance (`exercise_logs`, `set_logs`), `sessionExerciseId` vide ; aucune écriture dans `session_exercises` / `planned_sets` | `WorkoutSessionTest` (plan identique avant / après, séance suivante sans l'exercice) ; test UI (plan relu) |
| Séries ajoutées manuellement | Une série de départ ; « Ajouter une série » (existant) ; suppression d'une série non validée en trop | `WorkoutSessionTest`, test UI (3 séries → 2) |
| Repos réglés manuellement | Stepper « Repos après la série » existant, par série ; repos utilisé par le minuteur | Test UI (75 s réglés → minuteur 75 s) |
| Sans perte de données | Aucune migration : réutilise la colonne `sessionExerciseId` (déjà nullable) ; versionCode 6, même clé | Suite complète |

Hypothèses propres à cette évolution :
1. **Position** : l'exercice est ajouté **à la fin** de la séance (cas « du temps en plus ») et
   affiché aussitôt ; « Changer l'ordre » permet de le placer ailleurs.
2. **Valeurs de départ** de la série : dernière série de travail réalisée sur cet exercice (charge,
   répétitions ou durée) ; à défaut 10 répétitions ou 30 s, charge vide ; repos = « repos entre
   séries » des réglages (60 s par défaut). Pas de suggestion de progression (aucun plan de
   référence).
3. **Retrait** possible seulement pour un exercice ajouté sans série validée ; suppression d'une
   série possible seulement si elle n'est pas validée et qu'il en reste une autre. Les exercices du
   plan se « passent » mais ne se retirent pas (comportement antérieur inchangé).
4. Un même exercice peut être ajouté plusieurs fois, y compris s'il figure déjà dans la séance.
5. Repère « exercice ajouté » : `sessionExerciseId` vide. Les séances démarrées depuis un
   entraînement ont toujours ce champ rempli (vérifié dans `StartWorkoutUseCase`) ; il n'existe pas
   d'autre mode de démarrage (en 1.6.0, la séance libre n'a aucun exercice prévu : tous ses
   exercices ont ce champ vide).

### Évolution 1.4.0 — vidéo YouTube par fiche

Demande : « Pour chaque fiche, cherche un lien youtube d'une vidéo descriptive de l'exercice et
ajoute la à la fiche. Quand l'utilisateur clique sur le lien, il visualise alors la vidéo youtube. »

| Demande | Réalisation | Test |
|---|---|---|
| Un lien par fiche | `assets/guides/videos.json` (77 entrées, `exercices.json` inchangé) : URL `https://www.youtube.com/watch?v=…`, titre, chaîne, langue, correspondance | `ExerciseGuideTest` (77 vidéos, URL au bon format, pas de doublon ; liens non YouTube écartés) |
| Clic → vidéo | Bloc « Vidéo de démonstration » en bas de chaque fiche, bouton « Voir la vidéo sur YouTube » : ouverture dans l'application YouTube ou le navigateur (`Intent.ACTION_VIEW`) | `ExerciseGuideUiTest` (clic → intention `VIEW` vers l'URL de la fiche « Développé couché ») |
| Mise à jour sans perte | Aucune modification de la base (données en assets) ; même clé de signature, versionCode 5 | Suite complète (migrations et sauvegardes inchangées) |

**Méthode de sélection (13/12/2026)** :
1. recherche web limitée à youtube.com, par nom d'exercice (en français d'abord) ;
2. vérification de **chaque** lien candidat (284 candidats pour 77 fiches) par l'API publique oEmbed de YouTube
   (`https://www.youtube.com/oembed?url=…`) : vidéo en ligne et intégrable (réponse 200), titre et
   chaîne relevés depuis cette réponse — 7 candidats écartés (404 : vidéo supprimée ; 403 :
   vidéo non intégrable) ;
3. choix d'une vidéo par fiche **d'après son titre et sa chaîne**, sans visionnage : de préférence
   en français, titre nommant l'exercice, démonstration plutôt que séance complète, pas de
   playlist ni de Shorts.

Explicite (relevé par oEmbed) : existence de la vidéo au 13/12/2026, titre exact, nom de la chaîne.
Interprétation : la correspondance entre le contenu de la vidéo et la fiche (« exacte » si le titre
nomme le même exercice, « proche » s'il s'agit d'une variante — 12 cas, signalés dans la fiche).
7 vidéos sont en anglais faute d'équivalent français trouvé (signalé dans la fiche).

| Fiche | Vidéo | Chaîne | Langue | Correspondance |
|---|---|---|---|---|
| Footing | [Apprendre les bases d'une bonne foulée \| Running](https://www.youtube.com/watch?v=sCWCrDwCCVo) | SIKANA Français | fr | exacte |
| Saut à la corde | [TUTO - Comment faire de la corde à sauter ? 👟 \| Decathlon](https://www.youtube.com/watch?v=ahEedkfcsv8) | Decathlon FR | fr | exacte |
| Vélo | [Régler sa POSTURE VÉLO 🚴‍♂️ en 5 ÉTAPES faciles! (6 minutes)](https://www.youtube.com/watch?v=K1QiMfD4p0o) | Physiovélo | fr | proche |
| Rameur | [TECHNIQUE RAMEUR : Les 4 POSITIONS de BASE ! - COMMENT RAMER EFFICACEMENT](https://www.youtube.com/watch?v=GG_z7CnOWMI) | Jack Vanbergen | fr | exacte |
| Étirement du psoas et des ischio-jambiers | [Etirements passifs du psoas et des ischio-jambiers](https://www.youtube.com/watch?v=LxGOjSqBbUM) | Dr chaduteau philippe | fr | exacte |
| Étirement des adducteurs en fente latérale | [ETIREMENT DES ADDUCTEURS](https://www.youtube.com/watch?v=KxmrFdW7kYE) | OSTEO ENTREPRISE | fr | proche |
| Étirement des fessiers, cheville sur le genou | [Etirement des muscles fessiers (debout) \| NEO FORMA](https://www.youtube.com/watch?v=BLwQKIO1npE) | NEO FORMA | fr | proche |
| Étirement des abdominaux | [Apprendre la posture du cobra - Bhujangasana \| Apprendre le Yoga](https://www.youtube.com/watch?v=RGYgiC9319o) | SIKANA Français | fr | exacte |
| Étirement de la hanche et du bas du dos | [ETIREMENT DU DOS : assis, une jambe tendue, une jambe pliée](https://www.youtube.com/watch?v=X7jUfvdm0kA) | KAYOSHI THERAPEUTIQUE | fr | exacte |
| Étirement du quadriceps | [Etirements quadriceps allongé sur le côté](https://www.youtube.com/watch?v=-OolRms3cGE) | Fitbody33 | fr | exacte |
| Étirement de la bandelette ilio-tibiale | [EX075 - Exercice : Etirement de la bandelette ilio-tibiale](https://www.youtube.com/watch?v=wvZoQ45eDFc) | Logiciel d'aide à la rééducation des patients par la vidéo - 19€/mois | fr | exacte |
| Étirement du dos et de l'épaule | [ÉTIREMENT ÉPAULE : Technique Bras Croisé Devant la Poitrine \| Libère les Tensions](https://www.youtube.com/watch?v=mlUh1XQikKM) | Gabriel Augusto | fr | exacte |
| Étirement actif des ischio-jambiers | [FITNESS : ETIREMENT - Ischio Jambier allongé](https://www.youtube.com/watch?v=voGeTLSxhl0) | clement \| Call ton Coach | fr | proche |
| Squat classique | [Comment faire des SQUATS : Technique de base et erreurs à éviter (squat barre haute et barre basse)](https://www.youtube.com/watch?v=Dr41gZwfTfM) | Olymp'Fit | fr | exacte |
| Squat barre devant | [Front Squat Barre : Démonstration du Mouvement (Squat Avant)](https://www.youtube.com/watch?v=RcriFedPIJs) | Your House Fitness | fr | exacte |
| Fente avant | [Comment Faire des Fente Avant](https://www.youtube.com/watch?v=ngQwoow31KY) | Your House Fitness | fr | exacte |
| Fente latérale | [Musculation des cuisses - Fentes latérales](https://www.youtube.com/watch?v=3EvkUQHvFkI) | Toute la musculation ! | fr | exacte |
| Montée sur banc | [Démonstration du mouvement : Le Step Up Exercise (Montée sur banc)](https://www.youtube.com/watch?v=sSOz4NMosWA) | Your House Fitness | fr | exacte |
| Squat sur une jambe | [Exercise Tutorial: Single Leg Box Squat](https://www.youtube.com/watch?v=3HCztPN3aSk) | Travis Tarrant | en | exacte |
| Extension des pieds | [Extension Mollet : Execution, technique, conseils et progression](https://www.youtube.com/watch?v=jevKoGaDpLQ) | 15-Minute Challenge | fr | exacte |
| Abduction de la hanche à la poulie basse | [FESSIERS : Abducteurs à la poulie](https://www.youtube.com/watch?v=pGJkF0147fU) | TeamSuperPhysique | fr | exacte |
| Élévation latérale de la cuisse au sol | [Side-Lying Clamshell](https://www.youtube.com/watch?v=3L0eWjVC7M0) | The BeFit Physio Method | en | exacte |
| Soulevé de terre sur une jambe | [Soulevé de terre à une jambe](https://www.youtube.com/watch?v=ImAxzZvn9y0) | ActionSportPhysio | fr | exacte |
| Développé des jambes pointes extérieures | [Press cuisses Panatta :  Pieds larges](https://www.youtube.com/watch?v=3jaschnF1Zw) | Éric Favre Gym Casablanca | fr | proche |
| Extension des jambes | [Comment bien réaliser le leg extension pour les quadriceps ](https://www.youtube.com/watch?v=axCZk-__AdM) | Nicolas Loi - Personal Trainer | fr | exacte |
| Flexion des jambes à la machine | [SÉANCE - Leg curl : musclez vos ischio-jambiers ! 🏋🏽 I Decathlon](https://www.youtube.com/watch?v=jVyjWSIsv9s) | Decathlon FR | fr | exacte |
| Chaise | [TONIFIER SES CUISSES AVEC LA CHAISE AU MUR](https://www.youtube.com/watch?v=Zy7EdzA2lQ0) | A-moov | fr | exacte |
| Pas de patineur | [Extension de la hanche à la poulie - fessiers](https://www.youtube.com/watch?v=hv_ClyCNr4Q) | Janic Lessard Forcier, naturopathe et kinésiologue | fr | proche |
| Flexion des hanches sur un ballon | [SUPER exercice ABDOS   GAINAGE genoux poitrine avec swiss ball by Bodytime](https://www.youtube.com/watch?v=Hzgjpr6hHhg) | Exercices pour obtenir abs 6 zone française | fr | exacte |
| Extension du buste | [Extension du buste (hyperextension)](https://www.youtube.com/watch?v=Z8kI6kRAlpg) | P4P Français | fr | exacte |
| Soulevé de terre roumain | [Soulevé de terre roumain](https://www.youtube.com/watch?v=yNuBPfE_44E) | Fédération Française Haltérophilie - Musculation | fr | exacte |
| Tirage horizontal avec haltère | [Musculation du dos : Le rowing haltère à 1 bras](https://www.youtube.com/watch?v=VLzDhlGdpS0) | Enzo TV | fr | exacte |
| Tirage horizontal à la barre | [Tutoriel rowing / tirage à la barre buste penché](https://www.youtube.com/watch?v=ogca9EFIOes) | Debo hardtrainer | fr | exacte |
| Soulevé de terre | [Soulevé de terre : préparation et technique](https://www.youtube.com/watch?v=edX0l92SHZA) | Bodyssime Fitness | fr | exacte |
| Traction à la barre fixe | [Comment bien faire des tractions ? Technique, erreurs et variantes](https://www.youtube.com/watch?v=zvPlgGeeeN0) | FizzUp | fr | exacte |
| Traction couché | [Comment Faire une Traction Australienne (Row Inversé au Poids du Corps)](https://www.youtube.com/watch?v=SoQJra2hpMg) | Your House Fitness | fr | exacte |
| Pull-over | [Le pull-over avec haltère](https://www.youtube.com/watch?v=W9iOS5zK-Ag) | Bébé Musclé | fr | exacte |
| Tirage-poitrine à la poulie haute | [Tirage vertical à la poulie 101](https://www.youtube.com/watch?v=KRBVQD6VXfs) | Centre sportif de l'UQAM | fr | exacte |
| Tirage à la poulie basse | [Tirage Poulie Basse : TECHNIQUE + variantes (faire du tirage dos horizontal correctement)](https://www.youtube.com/watch?v=w2Q7LbkhtLI) | Olymp'Fit | fr | exacte |
| Tirage bras tendus à la poulie haute | [TUTORIEL - Pull over à la poulie haute](https://www.youtube.com/watch?v=a82yaj_i9XI) | RBC WORKOUT | fr | exacte |
| Abduction des bras à la poulie haute | [Double Cable Lat Pulldown - An Exercise to Help Grow Lagging Lats](https://www.youtube.com/watch?v=oOico76Y70o) | Jess Howland | en | proche |
| Pompes | [TUTO - Comment bien faire des pompes ? 💪 \| Decathlon](https://www.youtube.com/watch?v=50Yr6Mm78u0) | Decathlon FR | fr | exacte |
| Écarté en appui sur les bras | [How To Do A SLIDER PUSH UP FLY \| Exercise Demonstration Video and Guide](https://www.youtube.com/watch?v=pxKvc2Lc2lc) | Live Lean TV Daily Exercises | en | exacte |
| Écarté incliné | [Ecartés inclinés avec haltères sur banc (pectoraux)](https://www.youtube.com/watch?v=tu3OANQlv9s) | Corse Coaching | fr | exacte |
| Développé couché | [Développé couché à la barre - prise classique](https://www.youtube.com/watch?v=3SYtuwH_eqQ) | frmusqle | fr | exacte |
| Développé incliné | [Musculation des pectoraux - Développé couché incliné barre](https://www.youtube.com/watch?v=4u_cmy1ijDA) | Toute la musculation ! | fr | exacte |
| Répulsion à la machine | [Triceps/Pecs : Machine à Dips assistée](https://www.youtube.com/watch?v=O3cZDwi4dj0) | Heracles Gym XXL Musculation & Coaching | fr | exacte |
| Développé à la machine spécifique | [Pectoraux : Développé assis à la machine convergente](https://www.youtube.com/watch?v=tYC_oyQPgbo) | Olivier_ Zylka.Coaching | fr | exacte |
| Rotation latérale du bras | [Rotateur externe aux haltères allongé  sur le côté](https://www.youtube.com/watch?v=6Wzrj6v8s8U) | JEF SPORT | fr | exacte |
| Élévation latérale buste penché en avant | [Oiseau buste penché avec haltères](https://www.youtube.com/watch?v=mzbY2Vd0Mts) | Maxime Clergeau - Coach transformations physiques | fr | exacte |
| Tirage vertical avec haltères | [Exercice Musculation de Épaules Tirages Menton Haltères](https://www.youtube.com/watch?v=1Sw84D0GAHQ) | GanamaxTV | fr | exacte |
| Haussement d'épaules avec haltères | [Comment Faire le Shrug Haltere](https://www.youtube.com/watch?v=l7ZiJzPRPZY) | Your House Fitness | fr | exacte |
| Développé assis avec haltères | [Exercice de musculation développé épaules haltères](https://www.youtube.com/watch?v=BrS6u7P21EU) | GanamaxTV | fr | exacte |
| Élévation frontale avec haltères | [Élévations frontales haltères - Debout prise pronation](https://www.youtube.com/watch?v=ovzZOV3qw8o) | GooFiit | fr | exacte |
| Élévation antéro-latérale pouce vers le bas | [Scapular Plane Elevation (Scaption) \| UPMC Sports Medicine](https://www.youtube.com/watch?v=JU8FTE-iHmU) | UPMC | en | proche |
| Élévation latérale | [Élévations latérales aux haltères - Épaules](https://www.youtube.com/watch?v=Ch3qSipJtIM) | Cyril-Coach | fr | exacte |
| Extension triceps couché à la barre | [Exercice de musculation des triceps : Extension couché à la barre](https://www.youtube.com/watch?v=AR6T_tlAEBc) | Fitadium | fr | exacte |
| Répulsion en appui sur un banc | [TRICEPS : Dips entre deux bancs](https://www.youtube.com/watch?v=hNAeXXb5IqU) | TeamSuperPhysique | fr | exacte |
| Biceps avec haltères | [Curl biceps avec haltères : la bonne technique](https://www.youtube.com/watch?v=u9gpe8CHfjU) | FizzUp | fr | exacte |
| Biceps « prise marteau » | [Comment faire un Curl Marteau : Technique Correcte pour les Biceps](https://www.youtube.com/watch?v=CsZSbMuqDYw) | Your House Fitness | fr | exacte |
| Flexion des poignets à la barre | [Musculation avant-bras: Flexion poignets avec barre](https://www.youtube.com/watch?v=LiTd7bBBBRc) | P4P Français | fr | exacte |
| Triceps buste penché en avant | [Kickback haltère  - En appui sur banc](https://www.youtube.com/watch?v=16MfFMRp_xE) | GooFiit | fr | exacte |
| Triceps à la poulie haute | [Explication : Extension triceps à poulie haute - MUSCULATION](https://www.youtube.com/watch?v=chga5H9EPe0) | BmD \| Train With Me | fr | exacte |
| Biceps à la barre | [Curl barre debout](https://www.youtube.com/watch?v=Jn-EkoW1djI) | Maxime Clergeau - Coach transformations physiques | fr | exacte |
| Transverses de l'abdomen | [Exercice de réadaptation: Lombaire / tronc / dos (Renforcement transverse de l'abdomen)](https://www.youtube.com/watch?v=yUVL_scHalc) | Physio Atlas | fr | proche |
| Enroulement vertébral | [TUTO - Travailler ses abdos avec le crunch ! 🏋🏽 \| Decathlon](https://www.youtube.com/watch?v=CdDGyI9l0R0) | Decathlon FR | fr | exacte |
| Obliques en rotation | [La minute Exercice : Le coude genou opposé](https://www.youtube.com/watch?v=OR2ZjWen0Vw) | Mon défi sport | fr | proche |
| Flexion latérale du buste sur ballon | [Flexion latérales sur ballon suisse - Guide Musculation](https://www.youtube.com/watch?v=MXQ2TaQLmG4) | GuideMusculation | fr | exacte |
| Abdominaux à la roue | [Roue Abdominale : exercices de progression pour bien faire la roulette pour abdominaux (musculation)](https://www.youtube.com/watch?v=yJ2Or6zX3LM) | Olymp'Fit | fr | exacte |
| Relevé de jambes suspendu | [Relevé de genoux suspendu](https://www.youtube.com/watch?v=pdWxwnby7_0) | Maxime Clergeau - Coach transformations physiques | fr | exacte |
| Relevé de bassin | [Relevé de Bassin](https://www.youtube.com/watch?v=M-xyRI1Q6M8) | FizzUp | fr | exacte |
| Extension jambe et bras opposés | [Superman croisés](https://www.youtube.com/watch?v=ImHR7OJbpUY) | Specifik Performance Gatineau | fr | exacte |
| Planche | [Comment faire le Gainage frontal / planche](https://www.youtube.com/watch?v=QHcdvc1WO2g) | Coach Me App | fr | exacte |
| Planche latérale | [Planche latérale en appui sur le coude](https://www.youtube.com/watch?v=vUBiKWBnjq0) | P4P Français | fr | exacte |
| Planche latérale bras tendus avec haltères | [Pompe en T (3 variantes) : épaules, pectoraux, triceps, gainage et mobilité sans matériel](https://www.youtube.com/watch?v=Qc9wwmz7Vzg) | TeamSuperPhysique | fr | proche |
| Élévation proprioceptive | [How to do a Single Leg Lift and Chop](https://www.youtube.com/watch?v=YGU8ONAmjIE) | National Academy of Sports Medicine (NASM) | en | proche |
| Bûcheron à la poulie haute | [Cable Machine Wood Chop High to Low](https://www.youtube.com/watch?v=3dnnX-KiK3w) | Anthony Mayatt | en | exacte |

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
- **Vidéos des fiches** : contenus de tiers hébergés par YouTube, **non visionnés** (choix d'après
  le titre). Un lien peut cesser de fonctionner (vidéo supprimée ou rendue privée) : la liste est
  figée dans l'APK et sera revérifiée à chaque version. Lecture impossible sans connexion
  Internet ; l'application elle-même ne demande toujours pas l'accès à Internet.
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
