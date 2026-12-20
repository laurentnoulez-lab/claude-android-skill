# Journal des modifications

Format inspiré de « Keep a Changelog » ; versionnement sémantique MAJEUR.MINEUR.CORRECTIF.

## 1.7.0 — 20/12/2026

Mise à jour à installer par-dessus la 1.6.4 : toutes les données sont conservées.

### Ajouté
- **7 nouvelles fiches d'exercices** (84 au total), pour les exercices fournis qui n'en avaient
  pas : Presse à cuisses, Hip thrust, Développé militaire, Face pull, Écarté à la poulie, Mollets
  assis, Marche du fermier. Chacune a un schéma des muscles, la position de départ, l'exécution,
  les points clés et une vidéo YouTube en français (lien vérifié le 20/12/2026).
- Ces fiches ne viennent pas du livre de référence : textes rédigés pour l'application, sans
  référence de page. Les schémas sont produits par le générateur du paquet d'origine.

### Mise à jour sans perte (base v4)
- Le schéma de la base ne change pas. La migration 3 → 4 associe seulement chaque nouvelle fiche
  à l'exercice **du même nom qui n'a encore aucune fiche**.
- Ce que la migration ne fait pas :
  - aucun exercice n'est créé, supprimé ou renommé ;
  - un exercice renommé ou supprimé n'est pas touché ;
  - un exercice dont tu as déjà choisi la fiche la garde ;
  - un exercice dont tu as retiré la fiche n'est pas modifié.
- Une sauvegarde faite avec les versions 1.3.0 à 1.6.4 reçoit le même traitement à la restauration.

### Tests
- Ajout de `MigrationTest` 3 → 4 : associations, choix de l'utilisateur respectés, historique
  intact.
- Ajout d'une restauration d'une sauvegarde v3.
- Contrôle des 84 fiches : schéma, vidéo, cohérence avec la table des exercices.
- Les 35 exercices fournis ont maintenant tous une fiche.

## 1.6.4 — 20/12/2026

Mise à jour à installer par-dessus la 1.6.3 : toutes les données sont conservées.

### Corrigé
- **Proposition de hausse de charge peu pertinente** : quand toutes les séries atteignent le haut
  de la fourchette, l'application ajoutait l'incrément de charge et **ramenait les répétitions au
  minimum de la fourchette** (ex. 120 kg × 15 → 122,5 kg × 8, soit presque la moitié du travail
  perdu). Les répétitions proposées sont maintenant celles qui demandent **le même effort** à la
  nouvelle charge (1RM estimé, formule d'Epley), arrondies à l'inférieur et jamais sous le minimum
  de la fourchette : 120 × 15 → **122,5 × 14** ; 60 × 12 → 62,5 × 10 ; 10 × 12 → 11 × 8.
- Inchangé : premier lest sur un exercice au poids du corps (minimum de la fourchette) ; exercices
  en durée (lest ajouté, durée ramenée au minimum).
- Les propositions déjà calculées pour une séance en cours ne changent pas ; la règle s'applique
  aux séances démarrées après la mise à jour.

### Tests
- `ProgressionAcrossSetsTest` : progressions proposées tour à tour sur toutes les séries de
  travail, hausse de charge sur toutes les séries, échauffements inchangés.

## 1.6.3 — 20/12/2026

Mise à jour à installer par-dessus la 1.6.2 : toutes les données sont conservées.

### Modifié
- **Badges de comparaison : effort perçu (RPE)**. À charge, répétitions (ou durée) et repos
  identiques, un RPE plus faible d'au moins 1 point (au moins une répétition de plus en réserve)
  compte comme **progression**. Un RPE plus élevé n'est pas compté en baisse (estimation moins
  fiable que la performance mesurée). Sans RPE saisi sur les deux séances : comparaison inchangée.
- Règle 1.6.2 (tonnage et repos) confrontée à la littérature professionnelle : maintenue (voir
  PROGRESS.md, « Révision 1.6.3 »).

## 1.6.2 — 20/12/2026

Correctif à installer par-dessus la 1.6.1 : toutes les données sont conservées (aucune
modification de la base de données ; même clé de signature).

### Modifié
- **Badges « ↑ Progrès / = Maintenu / ↓ En baisse »** (séance en cours, bilan par exercice,
  récapitulatif) : la comparaison avec la dernière fois tient compte du **tonnage** (charge ×
  répétitions) et du **repos pris avant la série**, et plus seulement de la charge puis des
  répétitions. Exemple signalé : 40 kg × 10 après 45 kg × 6, même repos → **progression**
  (400 kg contre 270 kg), et non plus « en baisse ».
  - **Progression** : charge plus lourde ou tonnage plus élevé, à repos égal ou plus court ; ou
    même tonnage avec moins de repos.
  - **Maintenu** : même tonnage et même repos ; ou gain obtenu avec plus de repos ; ou tonnage un
    peu plus faible mais avec moins de repos.
  - **En baisse** : tonnage plus faible sans charge plus lourde ni repos plus court ; ou même
    travail avec plus de repos.
  - Repos = repos mesuré par le minuteur après la série précédente (échauffement compris), sinon
    repos prévu ; écart de 5 s ou moins ignoré. Première série d'un exercice : repos non comparé.
  - Sans charge : répétitions (ou durée) ; lest ajouté ou retiré : la charge prime (poids du corps
    inconnu).
- Les badges déjà affichés dans l'historique sont recalculés avec cette règle (rien n'est stocké).

## 1.6.1 — 19/12/2026

Correctif à installer par-dessus la 1.6.0 : toutes les données sont conservées (aucune
modification de la base de données ; même clé de signature).

### Corrigé
- **Widgets bloqués sur « Chargement… »** (signalé sur téléphone). Trois défauts corrigés :
  - **Version publiée (minifiée)** : l'optimiseur R8 avait fusionné les classes des deux widgets
    (« Entraînement » et « Statistiques ») en une seule ; or Glance identifie chaque widget par le
    nom de sa classe. Règles R8 ajoutées : les classes des widgets ne sont plus fusionnées ni
    renommées (vérifié dans le fichier de correspondance R8 de l'APK).
  - **WorkManager** (moteur qui calcule l'affichage des widgets) : Glance tirait la version 2.7.1
    (2021), conçue pour Room 2.2 et antérieure à Android 14 ; l'application utilise Room 2.8.
    Version récente imposée : **2.12.0**.
  - **Première lecture des données bornée à 3 s et sans exception** : Glance reste sur
    « Chargement… » tant que le contenu n'est pas fourni ; le widget s'affiche désormais toujours,
    puis se met à jour avec les données.
- Après la mise à jour, si un widget reste sur « Chargement… », le retirer de l'écran d'accueil et
  le reposer.

### Tests
- `WidgetPipelineTest` : chaîne complète d'un widget posé (session Glance exécutée par
  WorkManager → vues publiées) pour les deux widgets ; lecture initiale bornée.

### Permissions
- Inchangées par rapport à la 1.6.0 ; toujours **aucun accès Internet**.

## 1.6.0 — 19/12/2026

Mise à jour à installer par-dessus la 1.5.0 : toutes les données sont conservées (aucune
modification de la structure de la base de données ; même clé de signature).

### Ajouté
- **Séance libre** : bouton « Séance libre » sur l'accueil. La séance démarre **sans
  entraînement** et sans exercice ; « Ajouter un exercice » ouvre le registre (recherche, filtres).
  Chaque exercice choisi démarre avec une série (dernière série réalisée sur cet exercice, sinon 10
  répétitions ou 30 s, charge à saisir, repos par défaut des réglages), puis on ajoute les séries
  et on règle charge, répétitions, durée et **repos de chaque série** au fil de la séance.
- Toutes les fonctions de la séance s'appliquent : chrono, pause, minuteur de repos, ordre,
  remplacement, notes, retrait d'un exercice non commencé, suppression d'une série non validée.
- La séance libre terminée apparaît dans l'historique (« Séance libre »), les statistiques et les
  records. **Aucun entraînement n'est créé ni modifié.**
- Une séance libre terminée ou abandonnée **sans aucun exercice** n'est pas enregistrée.
- **Widgets d'écran d'accueil** (appui long sur l'écran d'accueil du téléphone → Widgets →
  NoulezBody) :
  - **Entraînement** : nom de l'entraînement actif et liste de ses séances (nombre d'exercices,
    séance suggérée mise en évidence). **Un appui sur une séance la démarre** dans l'application ;
    bouton **« Séance libre »** ; si une séance est en cours, bandeau « Reprendre » (et c'est elle
    qui s'ouvre, quel que soit le bouton touché).
  - **Statistiques** : séances du mois, semaines d'affilée, total des séances, dernier poids et
    dernière séance ; un appui ouvre l'onglet Statistiques.
  - Mise à jour automatique à chaque changement (séance terminée, entraînement modifié, pesée) et
    toutes les heures (changement de jour ou de mois).
- **Historique — corriger une séance** (écran de détail d'une séance) :
  - crayon : **nom, date, heure de début et durée** ;
  - **« Ajouter une série »** oubliée (copie réalisée de la précédente, à corriger) ;
  - **« Ajouter un exercice »** oublié ; **« Retirer l'exercice »** (avec confirmation) ;
  - toujours disponibles : corriger / supprimer une série (touchez-la), note, **supprimer la
    séance** (corbeille, avec confirmation).

### Permissions
- Toujours **aucun accès Internet**. La bibliothèque des widgets (Jetpack Glance, via WorkManager)
  ajoute `RECEIVE_BOOT_COMPLETED` : relance des mises à jour des widgets après un redémarrage.

### Corrigé
- **Statistiques** : passer de « Par semaine » à « Par mois » (ou changer de période) faisait
  planter l'application. Les libellés de l'histogramme étaient remplacés avant ses barres ; une
  barre sans libellé provoquait une erreur de la bibliothèque de graphiques. Libellés et barres
  sont désormais mis à jour ensemble.
- **Historique — supprimer une séance** : l'écran se fermait avant que la suppression soit
  enregistrée ; selon le moment, la séance pouvait rester dans l'historique. La suppression est
  maintenant terminée avant la fermeture de l'écran.

## 1.5.0 — 19/12/2026

Mise à jour à installer par-dessus la 1.4.0 : toutes les données sont conservées (aucune
modification de la structure de la base de données ; même clé de signature).

### Ajouté
- **Ajouter un exercice pendant la séance** : bouton « Ajouter un exercice » sur la page de
  chaque exercice (et dans le menu ⋮ de la séance), choix dans le registre (recherche, filtres).
  L'exercice est placé **à la fin de la séance** et affiché aussitôt, marqué « Ajouté pendant la
  séance ». **L'entraînement n'est pas modifié** : la prochaine séance du même entraînement ne le
  contient pas.
- L'exercice ajouté démarre avec **une série** : charge et répétitions (ou durée) de la dernière
  série réalisée sur cet exercice, sinon 10 répétitions (30 s pour un exercice en durée) et charge à
  saisir ; repos par défaut des réglages. On complète ensuite à la main : « Ajouter une série »
  (copie de la précédente), steppers de charge / répétitions / durée et **repos de chaque série**.
- **Supprimer une série non validée** d'un exercice ajouté (une série en trop) ; il en reste
  toujours au moins une.
- **Retirer de la séance** (menu ⋮ de l'exercice) un exercice ajouté par erreur, tant qu'aucune de
  ses séries n'est validée. Les exercices prévus par l'entraînement ne peuvent pas être retirés
  (« Passer l'exercice » reste disponible).

### Inchangé
- Les séries validées d'un exercice ajouté comptent comme les autres : historique, statistiques,
  records, et « Dernière fois » lors du prochain ajout ou de la prochaine séance qui le prévoit.

## 1.4.0 — 13/12/2026

Mise à jour à installer par-dessus la 1.3.0 : toutes les données sont conservées (aucune
modification de la base de données ; même clé de signature).

### Ajouté
- **Vidéo de démonstration pour chacune des 77 fiches** : bloc « Vidéo de démonstration » en bas
  de la fiche (titre, chaîne), bouton **« Voir la vidéo sur YouTube »** qui ouvre la vidéo dans
  l'application YouTube ou le navigateur. Mention « en anglais » (7 vidéos) ou « variante
  proche de l'exercice » (12 vidéos) le cas échéant.
- Liens vérifiés le 13/12/2026 (vidéo en ligne, titre et chaîne) ; liste et méthode dans
  PROGRESS.md.

### Inchangé
- L'application ne demande toujours **pas** l'accès à Internet : la vidéo est lue par YouTube ou
  le navigateur (connexion nécessaire à ce moment-là).

## 1.3.0 — 13/12/2026

Mise à jour à installer par-dessus la 1.2.0 : toutes les données sont conservées (migration de la
base de données v2 → v3, testée ; même clé de signature). Aucun exercice existant n'est supprimé,
renommé ou modifié, à l'exception de l'ajout d'un lien vers sa fiche.

### Ajouté
- **77 fiches d'exercices** (paquet fourni) : schéma des muscles sollicités (face et dos, principaux
  et secondaires), groupe musculaire principal, muscles secondaires, matériel, position de départ,
  exécution, points clés et page de référence du livre.
- **Liste des exercices complétée** : chaque fiche sans exercice correspondant devient un nouvel
  exercice (49 sur une installation à jour du jeu initial), dont échauffement et étirements.
- **Exercices existants associés à leur fiche** : par nom identique, ou pour 28 exercices du jeu
  initial, par équivalence de mouvement (ex. « Squat » → « Squat classique », « Tractions » →
  « Traction à la barre fixe »). Sans fiche équivalente, aucune fiche n'est associée (ex.
  « Hip thrust », « Presse à cuisses », « Développé militaire », « Face pull »).
- Fiche visible dans le **détail d'un exercice** (aperçu + « Voir la fiche ») et **pendant la
  séance** (bouton « Fiche » sur la page de l'exercice).
- **Choisir, changer ou retirer la fiche** d'un exercice : dans le détail de l'exercice ou dans sa
  fenêtre de modification (recherche, aperçu avant choix).

### Modifié
- Recherche d'exercices **sans tenir compte des accents** (« elevation » trouve « Élévation »).
- Partage d'un entraînement : la fiche de chaque exercice est transmise (champ ignoré par les
  versions antérieures) ; un fichier 1.2.0 reçoit la fiche du même nom.
- Restauration d'une sauvegarde antérieure à la 1.3.0 : même association et même complément de la
  liste que lors de la mise à jour.

## 1.2.0 — 13/12/2026

Mise à jour à installer par-dessus la 1.1.0 : toutes les données sont conservées (migration de la
base de données v1 → v2 par ajout de colonnes, testée ; même clé de signature).

### Ajouté
- **Séance chronométrée** : chrono de séance visible en permanence, boutons **Pause / Reprendre**
  et **Terminer**. En pause, le chrono et le repos en cours sont figés et le contenu est masqué ;
  la durée enregistrée exclut les pauses. L'accueil indique « En pause ».
- **Sonnerie de fin de repos fiable** (trois bips sur le volume des alarmes, audible en mode
  vibreur) et **bouton muet** dans le panneau du minuteur et dans le menu de la séance.
  « Tester l'alerte de fin de repos » dans les Réglages.
- **Repos adaptable en séance**, série par série (−/+ 15 s ou saisie) : l'entraînement enregistré
  n'est pas modifié et la progression des séances suivantes repart du repos prévu.
- **Changer l'ordre des exercices** pendant la séance (« Changer l'ordre »), pour cette séance
  uniquement ; après la dernière série d'un exercice, l'application propose le prochain exercice
  restant, y compris ceux laissés plus haut.
- **Remplacer un exercice** directement depuis la page de l'exercice (machine occupée), y compris
  après quelques séries : les séries faites restent acquises, la suite passe au nouvel exercice.
- **Progression d'une séance à l'autre** : sur chaque série, rappel « Dernière fois : 80 kg × 8 »
  et, une fois validée, badge « ↑ Progrès », « = Maintenu » ou « ↓ En baisse ». Bilan par exercice
  et objectif « progression ou maintien » dans le récapitulatif de fin de séance.
- **Sauvegarde / changement de téléphone** : section en tête des Réglages, date de la dernière
  sauvegarde, « Envoyer une sauvegarde (e-mail, Drive…) », « Enregistrer une sauvegarde » et
  « Restaurer une sauvegarde ». La sauvegarde inclut désormais les réglages. Les sauvegardes des
  versions 1.0 et 1.1 restent restaurables.
- La notification du minuteur rouvre directement la séance en cours.

### Modifié
- **Repos entre deux exercices** = repos de la **dernière série** de l'exercice terminé (le champ
  « Repos après l'exercice » et le réglage « Entre les exercices » sont retirés).
- On retombe toujours sur l'**exercice en cours** en revenant dans la séance (accueil, notification,
  après une pause) ; auparavant la séance rouvrait sur le premier exercice.
- « Ensuite : … » reprend exactement le libellé de la carte (« Série 1 », « Échauff. ») : les
  séries d'échauffement ne décalent plus la numérotation.
- Le minuteur de repos continue de tourner quand on quitte l'écran de séance sans pause ; l'accueil
  affiche le temps restant.
- Libellé « Effort (RPE) » au lieu de « RPE (1–10, optionnel) » sur la carte de série.

### Corrigé
- Écran étroit ou grande police : le bouton « Série réalisée » n'est plus écrasé par le bouton RPE ;
  les chiffres du minuteur restent sur une ligne.

## 1.1.0 — 12/12/2026

### Ajouté
- **Partage d'entraînements** entre utilisateurs de NoulezBody. Menu d'un entraînement → « Partager » :
  - « Envoyer à quelqu'un » : feuille de partage Android (WhatsApp, Signal, e-mail, Drive, Bluetooth…) ;
  - « Enregistrer dans un fichier » : choix de l'emplacement sur le téléphone ;
  - option « Inclure mes charges cibles » (décochée : seules les répétitions, durées et repos sont transmis).
- **Import d'un entraînement** :
  - bouton « Importer un entraînement » de l'écran Entraînements ;
  - ou ouverture directe du fichier reçu (« Ouvrir avec NoulezBody »).
  - Un résumé est affiché avant confirmation. Les exercices déjà présents dans le registre sont
    réutilisés, les autres sont ajoutés. L'entraînement importé s'ouvre ensuite.
- Le fichier partagé (JSON) contient uniquement le plan : séances, exercices, séries, repos,
  fourchettes et notes. Il ne contient ni historique, ni pesées, ni profil, ni charge maximale.

### Corrigé
- **Corps → Profil** : les libellés « Date de naissance », « Sexe » et « Taille » s'affichaient une
  lettre par ligne (constaté sur téléphone avec une grande taille de police). Une ligne par
  donnée désormais. Même correction sur l'écran « À propos ».
- **Statistiques** et **Corps** : les graphiques du poids, de l'IMC et du volume par séance
  n'avaient pas de titre visible (seul TalkBack le lisait). Ils sont maintenant présentés dans
  des cartes titrées.
- **Statistiques** : le sélecteur de période tronquait ses libellés (« 1 », « Tou »…) en grande
  police. Il est remplacé par des puces qui passent à la ligne si nécessaire.

## 1.0.0 — 12/12/2026

Première version.

### Entraînement
- Registre d'exercices réutilisables : création, modification, archivage, recherche et filtres
  (groupe musculaire, matériel). Suppression refusée si l'exercice figure dans l'historique.
- 36 exercices fournis au premier lancement.
- Entraînements composés de séances, d'exercices et de séries (poids × reps ou durée, repos).
  Duplication, glisser-déposer, ajout de n séries identiques, « appliquer à toutes les séries ».
- Repos de 60 s par défaut entre les séries et après chaque exercice, modifiable.
- Séance en cours utilisable d'une main :
  - performances précédentes et records affichés ;
  - validation d'une série d'un tapotement, qui lance seule le minuteur de repos ;
  - minuteur réglable (−15 s, +15 s, Passer) qui continue écran éteint (service de premier plan,
    notification, vibration) ; repos réellement pris enregistré ;
  - ajouter, sauter ou remplacer un exercice ; notes ; écran maintenu allumé.
- Récapitulatif de fin de séance : durée, volume, records battus, comparaison avec la séance
  précédente.
- Historique en liste et en calendrier. Correction a posteriori des séries et des notes.
  L'historique reste exact après un renommage (noms figés au moment de la séance).
- Suggestions de progression (« double progression ») : une seule variable à la fois, avec
  justification. Mode « appliquer automatiquement » ou « affichage seul ».
- 1RM estimé (formule d'Epley).

### Suivi corporel
- Profil : date de naissance, sexe, taille.
- Pesées datées, écarts depuis la mesure précédente, IMC et catégorie OMS (avec avertissement).

### Statistiques et accueil
- Graphiques : poids (avec moyenne mobile), IMC, séances par mois ou par semaine,
  performances par exercice.
- Tableau de bord : date du jour, séance à reprendre ou prochaine séance, dernière séance
  réalisée, poids, indicateurs clés, records récents.

### Données
- Export et import complets au format JSON (sélecteur de fichiers Android).
- Export CSV des séries et des pesées (séparateur « ; », virgule décimale, compatible Excel).
- Sauvegarde automatique Android (Auto Backup) activée.
- Base Room versionnée avec schéma exporté : les mises à jour conservent les données.

### Interface
- Material 3, thème clair, sombre ou système, couleurs dynamiques en option (Android 12+).
- Interface en français, formats belges (jj/mm/aaaa, virgule décimale).
- Cibles tactiles d'au moins 48 dp, libellés TalkBack.
- Écran « À propos » : version, code de version, date de build, journal des modifications.
- Aucune permission Internet.
