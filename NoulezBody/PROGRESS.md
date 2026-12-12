# PROGRESS — NoulezBody

État au 12/12/2026 — version **1.0.0** (versionCode 1).

## 1. Avancement par phase (§ 12 du cahier des charges)

| # | Phase | État | Validation |
|---|---|---|---|
| 1 | Socle : Gradle, thème, logo, icône adaptative, splash, navigation, À propos | ✅ | build + tests |
| 2 | Données : entités Room, DAO, repositories, 36 exercices initiaux, tests DAO | ✅ | `DaoTest`, `MigrationTest` |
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

**Dernière vérification** : `./gradlew test lint assembleRelease`
- **60 tests réussis sur 60**, dont 2 tests UI de parcours ;
- lint : « No issues found » ;
- APK release signé (schéma v2) et minifié : 2,6 Mo.

### Critères d'acceptation (§ 13)

| Critère | État |
|---|---|
| Exercice créé une fois, réutilisé dans plusieurs séances et entraînements | ✅ |
| Entraînement complet préparé à l'avance, dupliqué, réordonné par glisser-déposer | ✅ |
| Repos de 60 s par défaut entre séries et entre exercices, modifiables | ✅ |
| Performances précédentes visibles ; validation en un tapotement ; minuteur automatique écran éteint | ✅ (service de premier plan ; voir limites § 4) |
| Cibles légèrement supérieures, une variable à la fois, avec justification | ✅ |
| Historique exact après modification ou renommage | ✅ (noms et cibles figés dans la séance réalisée) |
| Date de naissance, sexe, taille, pesées datées ; IMC et écarts | ✅ |
| Graphiques poids, IMC, séances par mois, performances par exercice | ✅ |
| Accueil : date, dernière séance (date et nom), indicateurs clés | ✅ |
| À propos : version, code de version, date de build | ✅ |
| Export puis import à l'identique | ✅ (test d'aller-retour) |
| Mise à jour (nouveau schéma) sans perte de données | ✅ mécanisme en place (schéma exporté, migrations, pas de migration destructive, test). Aucune migration réelle à ce jour (v1). |
| APK release installé et fonctionnel sur un smartphone réel | ⚠️ **Non vérifiable ici** : pas d'appareil ni d'émulateur (pas de KVM). À contrôler à l'installation. |
| Tests et lint au vert | ✅ |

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
- **Réglages hors export JSON** : seules les données sont exportées. Les réglages (repos,
  incréments, thème…) sont couverts par Auto Backup.
- **Pas de widget ni de synchronisation** entre appareils (hors périmètre, application hors
  ligne).

## 5. Pistes d'amélioration

- Historiser la taille dans les mesures corporelles (IMC passé exact).
- Inclure les réglages dans l'export JSON (`formatVersion` 2).
- Mesures complémentaires : tour de taille, masse grasse.
- Raccourci d'application ou tuile « Démarrer la prochaine séance ».
- Test instrumenté sur appareil réel (minuteur écran éteint) dès qu'un appareil est disponible.
- Profils de référence (Baseline Profiles) pour accélérer le premier démarrage.
