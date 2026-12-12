# Journal des modifications

Format inspiré de « Keep a Changelog » ; versionnement sémantique MAJEUR.MINEUR.CORRECTIF.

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
