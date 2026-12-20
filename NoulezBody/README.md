# NoulezBody

Application Android personnelle, **100 % hors ligne**, pour :

1. **planifier et suivre ses entraînements de musculation** (programmes, séances, séries,
   minuteur de repos, historique, suggestions de progression) ;
2. **suivre son poids et son IMC** (pesées datées, écarts, catégories OMS, graphiques).

Toutes les données restent sur le téléphone : l'application ne demande **pas** l'accès à Internet (les vidéos
de démonstration des fiches s'ouvrent dans YouTube ou le navigateur).

| Éditeur de séance | Séance en cours | Minuteur de repos | Récapitulatif | Historique |
|---|---|---|---|---|
| ![](docs/ecrans/02-editeur-seance.png) | ![](docs/ecrans/03-seance-en-cours.png) | ![](docs/ecrans/04-repos.png) | ![](docs/ecrans/05-recapitulatif.png) | ![](docs/ecrans/06-historique.png) |

*Captures produites automatiquement par les tests UI (petit écran de 320 × 470 dp).*

---

## Fonctionnalités

- **Registre d'exercices** réutilisables (84 fournis sur une nouvelle installation) : recherche
  sans tenir compte des accents, filtres, archivage.
- **84 fiches d'exercices** (une pour chaque exercice fourni) : schéma des muscles sollicités, muscles principaux et secondaires,
  matériel, position de départ, exécution, points clés, et **vidéo de démonstration YouTube**
  (bouton « Voir la vidéo sur YouTube »). Consultables depuis le détail d'un exercice et pendant
  la séance ; chaque exercice peut recevoir, changer ou perdre sa fiche.
- **Entraînements → séances → exercices → séries** préparés à l'avance : poids × répétitions ou
  durée, repos (60 s par défaut), duplication, glisser-déposer.
- **Séance en cours** utilisable d'une main :
  - chrono de séance, **pause / reprise** et **fin** toujours visibles (les pauses sont exclues de la durée) ;
  - validation d'une série d'un tapotement ;
  - minuteur de repos automatique qui fonctionne écran éteint et hors de l'écran de séance
    (notification, vibration, **sonnerie** avec bouton **muet**) ;
  - repos **adaptable série par série** pour la séance du jour ; entre deux exercices, repos de la
    dernière série de l'exercice terminé ;
  - « Dernière fois » affiché sur chaque série et badge ↑ / = / ↓ après validation
    (objectif : progresser ou au moins maintenir) ;
  - **changement d'ordre** des exercices, **remplacement** (même en cours d'exercice), saut, ajout de série ;
  - **ajout d'un exercice** en cours de séance (temps ou motivation en plus), sans modifier
    l'entraînement : séries, charge, répétitions et repos réglés à la main ;
  - **séance libre** (bouton sur l'accueil ou sur le widget) : sans entraînement, exercices,
    séries et repos choisis au fil de la séance ;
  - retour automatique sur l'exercice en cours.
- **Widgets d'écran d'accueil** : « Entraînement » (séances de l'entraînement actif, un appui
  démarre la séance ; bouton « Séance libre ») et « Statistiques » (mois, semaines d'affilée,
  total, dernier poids). Ajout : appui long sur l'écran d'accueil du téléphone → Widgets → NoulezBody.
- **Historique modifiable** : corriger une série, en ajouter une, ajouter ou retirer un exercice,
  modifier nom, date, heure et durée, supprimer la séance.
- **Suggestions de progression** (« double progression ») : une seule variable progresse à la
  fois, toujours avec une justification.
- **Historique** en liste et en calendrier, modifiable après coup.
- **Suivi corporel** : profil, pesées, IMC et catégorie OMS, écarts depuis la mesure précédente.
- **Statistiques** : poids, IMC, séances par mois, performances par exercice, 1RM estimé (Epley).
- **Partage d'entraînements** avec un autre utilisateur de NoulezBody (envoi ou fichier, puis import).
- **Sauvegarde complète** (données et réglages) à s'envoyer ou à enregistrer, et **restauration**
  sur un nouveau téléphone ; export CSV compatible Excel.

Le détail figure dans [CHANGELOG.md](CHANGELOG.md). Les choix techniques et les hypothèses sont
dans [PROGRESS.md](PROGRESS.md).

---

## Installer l'application sur le téléphone

Fichier à installer : `release/NoulezBody-v1.7.0-2026-12-20.apk` (Android 8.0 ou plus récent).

**Mise à jour** : installer simplement le nouvel APK par-dessus l'ancien (sans désinstaller).
Android le propose comme une mise à jour car la clé de signature est la même ; la base de données
est migrée automatiquement et **toutes les données sont conservées**. Par prudence, faire une
sauvegarde (Réglages → *Envoyer une sauvegarde*) avant la mise à jour.

1. Copier l'APK sur le téléphone (câble USB, Google Drive, e-mail à soi-même…).
2. Ouvrir le fichier depuis l'application **Fichiers** (ou depuis l'application qui l'a reçu).
3. Si Android bloque l'installation, autoriser la source quand il le propose :
   **Paramètres → Applications → Accès spécial → Installer des applications inconnues →**
   choisir l'application utilisée (Fichiers, Drive, Chrome…) **→ Autoriser**.
   L'intitulé exact varie selon la marque du téléphone.
4. Revenir au fichier et appuyer sur **Installer**.
5. Play Protect peut afficher « Application non reconnue » : l'application n'est pas publiée sur
   le Play Store. Choisir **Plus de détails → Installer quand même**.
6. Au premier démarrage d'une séance, accepter les **notifications**. Elles servent au minuteur
   de repos quand l'écran est éteint.

> Conseil : après l'installation, retirer l'autorisation « Installer des applications inconnues »
> accordée à l'étape 3.

---

## Partager un entraînement

**Envoyer** :
1. Écran *Entraînements* → menu ⋮ de l'entraînement → **Partager**.
2. Choisir si les charges cibles sont incluses. Les décocher si le destinataire n'a pas le même
   niveau : il recevra les séries, répétitions, durées et repos, et complétera ses charges.
3. Choisir l'action :
   - **Envoyer à quelqu'un** : ouvre la feuille de partage Android (WhatsApp, Signal, e-mail,
     Drive, Bluetooth…) ;
   - **Enregistrer dans un fichier** : enregistre `NoulezBody-<nom>.json` à l'emplacement choisi.

**Recevoir** :
- toucher le fichier reçu et choisir **NoulezBody** (« Ouvrir avec ») ;
- ou, dans l'application : écran *Entraînements* → icône **Importer un entraînement** → choisir
  le fichier.

Un résumé s'affiche avant tout enregistrement : nom de l'entraînement, séances, exercices
réutilisés et exercices ajoutés au registre. Après confirmation, l'entraînement importé s'ouvre.

Règles appliquées à l'import :
- **Exercices** : un exercice du registre portant le même nom (casse ignorée) et le même type
  de mesure (répétitions ou durée) est réutilisé. Sinon l'exercice est créé. Si le nom est déjà
  pris par un exercice de l'autre type de mesure, il est créé avec le suffixe « (importé) ».
  Les exercices existants ne sont jamais modifiés.
- **Nom de l'entraînement** : s'il existe déjà, l'entraînement importé reçoit le suffixe
  « (importé) ». Rien n'est remplacé.
- **Contrôle du fichier** : format, version, références et bornes des valeurs. Un fichier
  invalide est refusé, sans aucune écriture.
- **Contenu du fichier** : uniquement le plan. Ni historique, ni pesées, ni profil, ni charge
  maximale personnelle.

> L'expéditeur et le destinataire doivent avoir NoulezBody 1.1.0 ou plus récent. Aucun accès
> Internet n'est nécessaire : l'envoi passe par l'application choisie (messagerie, e-mail…).

---

## Sauvegarder et restaurer les données

| Méthode | Contenu | Quand l'utiliser |
|---|---|---|
| **Sauvegarde complète** (Réglages → *Sauvegarde et changement de téléphone*) | Toutes les données : exercices, entraînements, historique, pesées, profil, réglages | Régulièrement, et **avant tout changement de téléphone** |
| **Sauvegarde automatique Android** | Base de données et réglages, via le compte Google du téléphone | Filet de sécurité, sans intervention |
| **Export CSV** | Historique des séries ou des pesées (Excel : « ; », virgule décimale) | Analyse dans un tableur. **Ne peut pas être réimporté.** |

**Changer de téléphone**

1. Ancien téléphone : Réglages → *Envoyer une sauvegarde (e-mail, Drive…)* et l'envoyer à soi-même
   (ou *Enregistrer une sauvegarde* pour choisir un dossier).
2. Nouveau téléphone : installer NoulezBody (même APK), puis récupérer le fichier (e-mail, Drive…).
3. Réglages → *Restaurer une sauvegarde* → choisir le fichier. L'application affiche le contenu du
   fichier et demande confirmation. **Toutes les données du nouveau téléphone sont alors remplacées.**

La date de la dernière sauvegarde est affichée en tête des Réglages. Les sauvegardes faites avec
les versions 1.0 et 1.1 restent restaurables ; une sauvegarde 1.2 ne peut pas être restaurée dans
une version plus ancienne (message explicite, rien n'est modifié).

Le fichier est d'abord contrôlé (format, version, cohérence des références). En cas d'erreur,
rien n'est modifié.

---

## Compiler le projet

Prérequis :
- JDK 21 ;
- Android SDK avec la plateforme `android-37` (minor 2) et les build-tools récents ;
- un fichier `local.properties` contenant `sdk.dir=…`, ou la variable `ANDROID_HOME`.

Le Gradle Wrapper télécharge Gradle 9.9.4.

```bash
cd NoulezBody
./gradlew test            # tests unitaires, Room et UI (Robolectric, sans émulateur)
./gradlew lint            # analyse Android Lint
./gradlew assembleDebug   # APK de debug : app/build/outputs/apk/debug/
./gradlew assembleRelease # APK signé et minifié, copié dans release/
```

### Signature de la version release

La clé de signature **n'est pas dans le dépôt**. Pour signer, créer à la racine de `NoulezBody/`
un fichier `keystore.properties`, exclu de git par `.gitignore` :

```properties
storeFile=/chemin/absolu/vers/noulezbody-release.jks
storePassword=…
keyAlias=noulezbody
keyPassword=…
```

Sans ce fichier, `assembleRelease` produit un APK release **non signé**, qui ne peut pas être
installé.

> ⚠️ **Sauvegarder le keystore et son mot de passe** (gestionnaire de mots de passe et copie
> hors ligne). Android n'accepte une mise à jour que si elle est signée **avec la même clé**.
> Perdre la clé oblige à désinstaller l'application, ce qui efface ses données : exporter le
> JSON d'abord.

Pour générer une nouvelle clé (seulement en cas de perte définitive) :

```bash
keytool -genkeypair -v -keystore noulezbody-release.jks -storetype PKCS12 \
  -alias noulezbody -keyalg RSA -keysize 4096 -validity 10950
```

---

## Publier une nouvelle version

1. Dans `app/build.gradle.kts`, modifier `appVersionName` (versionnement sémantique
   `MAJEUR.MINEUR.CORRECTIF`) et **incrémenter** `appVersionCode` (entier strictement croissant :
   Android refuse une mise à jour dont le code n'augmente pas).
2. Ajouter une section en tête de `CHANGELOG.md`. Elle sera affichée dans l'application
   (À propos → Journal des modifications).
3. **Si le schéma de la base change** (entités Room) :
   - incrémenter `NoulezDatabase.VERSION` ;
   - écrire la `Migration` correspondante dans `Migrations.kt` ;
   - compiler : le nouveau schéma est exporté dans `app/schemas/` ; le committer ;
   - ajouter un test de migration dans `MigrationTest.kt`.
   
   Aucune migration destructive n'est configurée. Sans migration, l'application refuse
   d'ouvrir la base au lieu d'effacer les données.
4. `./gradlew test lint assembleRelease`. L'APK est écrit dans `release/` sous le nom
   `NoulezBody-v<version>-<date>.apk`.
5. Sur le téléphone, installer le nouvel APK **par-dessus** l'ancien, sans désinstaller. Les
   données sont conservées.

---

## Structure du code

Module unique `:app`, paquet `be.noulez.body` :

| Paquet | Contenu |
|---|---|
| `domain` | Modèles, calculs (IMC, 1RM, volume, statistiques), `ProgressionEngine`, cas d'usage |
| `data` | Room (entités, DAO, migrations, données initiales), DataStore (réglages), repositories, export/import |
| `di` | Modules Hilt |
| `timer` | Service de premier plan du minuteur de repos |
| `ui` | Écrans Compose et ViewModels (MVVM, `StateFlow`), thème, composants, navigation |

Fiches d'exercices : `app/src/main/assets/guides/` (`exercices.json` du paquet fourni, inchangé, et
schémas convertis en WebP sans perte). Table des exercices correspondants et des associations :
`data/db/GuideSeedData.kt`, appliquée à la création de la base, par la migration v2 → v3 et à la
restauration d'une sauvegarde antérieure.

Origine des fiches : liste des exercices et pages de référence d'après « Musculation – Anatomie et
mouvements » (P. Manocchia, éd. Broquet) ; explicatifs et schémas originaux selon le paquet fourni
(non extraits du livre).

Licence : usage personnel.
