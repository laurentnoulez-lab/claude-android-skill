# Prompt — Contrôle complet de HydroBassin Pro 3 et finition de l'interface

> À copier tel quel dans une nouvelle conversation Claude Code ouverte sur le dépôt
> `laurentnoulez-lab/claude-android-skill`. Point de départ : commit `bae7b5c`
> (branche `claude/hydrobassin-multi-basin-qt40v6`).

---

## Ta mission

Tu es à la fois ingénieur hydraulicien vérificateur, testeur logiciel et concepteur
d'interface. Tu fais le **contrôle complet** de l'application HydroBassin Pro 3 (code dans
`app/`). Tu **corriges tout défaut trouvé**. Tu rends l'interface **aussi fiable,
pratique et professionnelle que possible**, **sans aucune régression**.

C'est un outil de dimensionnement utilisé par un bureau d'études pour des maîtres
d'ouvrage publics wallons. Une erreur de calcul ou une ambiguïté d'affichage peut conduire
à un ouvrage sous-dimensionné. La fiabilité passe avant tout le reste, la nouveauté
compris.

Commence par lire `app/docs/reprise.md`, `app/docs/methode.md` et `app/README.md`.

---

## 1. Règles à respecter sans exception

1. **Branches**
   - Tu travailles, commites et pousses **uniquement** sur
     `claude/hydrobassin-multi-basin-qt40v6`.
   - Tu ne modifies **jamais** `claude/storm-basin-sizing-app-4v53u1` (version 2.0,
     commit `289a3cf`). C'est mon point de retour.
2. **Point de retour garanti.** Avant toute modification, tu notes le commit de départ
   (`bae7b5c`, ou le dernier commit de la branche s'il est plus récent). Je dois pouvoir y
   revenir à tout moment. Pas de réécriture d'historique : ni force-push, ni rebase, ni
   amend d'un commit déjà poussé.
3. **Zéro régression.**
   - Tout résultat numérique, texte de rapport ou écran qui change par rapport à l'état
     de référence (§ 2) doit être **justifié** : c'est une correction démontrée, ou une
     amélioration voulue et listée.
   - Un changement inexpliqué est un défaut.
4. **Chaque défaut corrigé reçoit un test permanent** dans `app/tests/`. Ce test doit
   échouer avant la correction et passer après.
5. **Langue et formats**
   - Interface et rapports en français.
   - Virgule décimale.
   - Unités SI explicites.
   - Durées au format « 4 h 15 » partout, jamais « 4,25 h » d'un côté et « 4 h 15 » de
     l'autre.
6. **Sources.**
   - Toute affirmation technique ou réglementaire (pluies GTI, coefficients de
     ruissellement, formule d'orifice, infiltration, temps de vidange admissible, etc.)
     est **vérifiée et sourcée** : document, édition, article ou tableau.
   - Tu n'inventes rien de mémoire. Ce que tu ne peux pas vérifier, tu le dis.
7. **Diamètre commercial de l'ajutage.** Tu ne dis rien à son sujet. C'est voulu que
   l'application n'en tienne pas compte. Aucun avertissement, aucune suggestion.
8. **Dimensionnement et simulation sont deux choses distinctes.** Cette séparation doit
   rester parfaitement claire partout : écrans, schéma, rapports, Excel.
   - L'**ouvrage minimal** est le résultat du dimensionnement pour le scénario choisi.
   - L'**ouvrage projeté** est l'ouvrage encodé, simulé sous sa propre averse critique.
   - Les deux peuvent s'entremêler, par exemple avec des ouvrages existants à vérifier et
     des ouvrages aval à dimensionner.
   - Aucune valeur affichée (volume, durée critique, vidange, statut) ne doit pouvoir
     être attribuée au mauvais ouvrage.
9. **Économie.**
   - Ne t'abonne pas à l'activité de la PR #15 et ne la surveille pas.
   - Pas de boucles d'attente inutiles.
   - Pas de nouvelle PR : la PR #15 existe déjà.
10. **Décisions qui m'appartiennent.**
    - Tout choix qui modifie la **méthode de calcul**, une **hypothèse** ou un
      **résultat de dimensionnement**, tu me le soumets avant de l'appliquer. Indique
      l'impact chiffré sur l'exemple de démonstration.
    - Les corrections de bugs avérés et les améliorations d'interface sans effet sur les
      résultats, tu les fais directement.

---

## 2. Phase 0 — Figer l'état de référence (avant de toucher au code)

Constitue, dans ton scratchpad, un **instantané complet** de l'état de départ. Il servira
de comparaison à la fin.

1. **Suite de tests** : `cd app && python3 -m unittest discover -s tests`. Note le nombre
   de tests et le résultat.
2. **Chiffres de référence** : écris un script qui exporte en JSON, pour un jeu de
   configurations, toutes les grandeurs calculées :
   - surfaces actives ;
   - pour chaque ouvrage : volume minimal, durée critique, hauteur de pluie, débits
     minimaux, vidange ;
   - volumes requis par l'ouvrage projeté, statuts ;
   - débit et pointe à l'exutoire ;
   - simulations multi-durées ;
   - table QDF.

   Le jeu de configurations comprend au moins :
   - l'exemple de démonstration ;
   - un ouvrage unique ;
   - un réseau en série et un réseau en arbre ;
   - un ouvrage existant ;
   - une surverse vers le milieu naturel ;
   - un ajutage surélevé (plan d'eau permanent) ;
   - un ouvrage étanche ;
   - un ouvrage sans ajutage ;
   - un grand bassin versant (k, loi de concentration, décalage) ;
   - un projet sans bassin d'orage ;
   - les différentes périodes de retour.
3. **Rapports** : génère le PDF, le Word et l'Excel de chaque configuration et extrais-en
   le texte (pdftotext, XML du docx, valeurs du classeur recalculé par LibreOffice).
4. **Captures d'écran** : capture **chaque écran**, sections dépliées et dialogues
   compris (débits, équations, aide…), en **thème clair et sombre**, à trois largeurs :
   - **360 px** (téléphone) ;
   - **800 px** (tablette) ;
   - **1280 px** (Windows).

   L'outillage existe : `app/tools/captures_ui.py`, `app/tools/controle_captures.py`, et
   Xvfb + Flet en local.

---

## 3. Phase 1 — Contrôle des calculs

1. **Simulateur de contrôle**
   - Étends `app/tests/reference_independante.py` : un intégrateur à pas fin, écrit sans
     réutiliser le code du moteur.
   - Couvre toutes les configurations de la Phase 0, toutes les lois de concentration
     (aucune, linéaire, parabolique, trapèze, k de Gaudin et manuel) et tous les
     scénarios (temporisation, dispersion, mixte, seuil).
   - Compare volumes maximaux, volumes débordés, et chaque courbe tracée (entrée,
     sortie, remplissage, volume, exutoire).
2. **Bilan de masse** : à chaque palier de débit constant de chaque simulation, la
   variation du volume doit être égale à (entrant − sortant − débordement) × durée. Sur
   l'ensemble du réseau : pluie nette = infiltré + rejeté à l'exutoire + stock final.
3. **Calculs à la main** : refais au moins un cas complet de bout en bout et montre le
   détail.
   - Pluie GTI à la durée critique, recoupée avec la **source officielle** (édition
     2023-11, pour la commune de l'exemple).
   - Débit de fuite admissible.
   - Volume par la méthode des pluies.
   - Ajutage par la formule d'orifice : coefficient, section, diamètre, vitesse.
   - Temps de vidange, avec et sans volume sous l'axe.
4. **Propriétés physiques** (tests de propriété sur des entrées aléatoires bornées) :
   - plus de surface active donne un volume plus grand ou égal ;
   - un débit de fuite plus grand donne un volume plus petit ou égal ;
   - une période de retour plus longue donne un volume plus grand ou égal ;
   - un ouvrage aval ne reçoit jamais plus que ce que l'amont rejette (ajutage +
     surverse non dirigée vers le milieu naturel) ;
   - aucun débit ni volume négatif ;
   - aucun NaN ni infini affiché, sauf la vidange « jamais » assumée.
5. **Données GTI embarquées** : vérifie par échantillonnage (plusieurs communes,
   durées, périodes de retour) que `donnees_gti.json` et les données embarquées
   correspondent à la source officielle. Cite-la.
6. **Cas limites** : surfaces nulles, coefficient 1, débit nul, volume nul, ajutage
   au-dessus du trop-plein, très grands bassins versants (> 100 ha), durées extrêmes
   (5 min, 72 h), réseaux de 10 ouvrages et plus, cycles impossibles dans le réseau.

---

## 4. Phase 2 — Robustesse et fiabilité d'usage

1. **Saisie** : texte dans un champ numérique, point ou virgule, espaces, valeurs
   négatives, nulles ou énormes, copier-coller avec unité (« 2 000 m² »), champ vidé. Il
   faut un **refus clair, sans perte de la valeur précédente** et sans plantage.
2. **Fichiers de projet**
   - Les projets enregistrés par les versions précédentes (2.0 et 3.0 antérieures)
     s'ouvrent sans perte.
   - Un fichier corrompu ou tronqué donne un message compréhensible.
   - Enregistrer puis rouvrir restitue l'identique, au chiffre près.
3. **Annuler / rétablir** et **enregistrement automatique** : sur une séquence d'actions
   variée, l'état revient exactement à l'état d'avant.
4. **Plateformes**
   - Chemins Windows avec accents et espaces.
   - Stockage Android (dossier Documents, permissions).
   - Disque plein, fichier ouvert dans Word pendant la génération.
5. **Performance**
   - Toute action donne un retour visible en moins de 100 ms.
   - Un calcul long affiche un indicateur et ne gèle jamais l'interface.
   - Mesure les temps sur un réseau de 10 ouvrages et sur un téléphone d'entrée de gamme
     simulé (largeur 360 px).

---

## 5. Phase 3 — Cohérence entre écrans et formats

Pour chaque configuration, toute grandeur affichée à plusieurs endroits doit avoir
**la même valeur, le même libellé, la même unité et le même format** :

- en-tête, accueil, réseau, schéma, dimensionnement, bassin réel, table QDF, synthèse,
  rapport ;
- PDF, Word ;
- Excel recalculé, sans erreur de formule et sans valeur figée non signalée.

Établis un **glossaire** des termes : ouvrage minimal, ouvrage projeté, volume requis,
volume encodé, durée critique, vidange, surverse, débordement… Vérifie que chaque terme
est employé partout dans le même sens.

---

## 6. Phase 4 — Interface : fiabilité, praticité, professionnalisme

Fais une **revue écran par écran**, à partir des captures, comme le ferait un ingénieur
qui découvre le logiciel. Ensuite, comme un utilisateur expérimenté qui veut aller vite.

Pour chaque écran :

1. **Clarté** : ce que l'écran calcule, sur quel ouvrage, avec quelles hypothèses. On
   doit le comprendre sans lire l'aide.
2. **Hiérarchie visuelle** : le résultat principal se voit d'abord. Les tuiles, cartes
   et tableaux sont alignés, de hauteurs homogènes, sans texte tronqué ni chevauchement.
3. **Praticité**
   - Nombre de clics pour les tâches courantes : encoder un projet, ajouter un bassin
     versant, retenir un volume, générer le dossier.
   - Ordre de tabulation et raccourcis clavier sur Windows.
   - Cibles tactiles d'au moins 48 dp sur Android.
   - Pas de défilement horizontal à 360 px.
4. **Messages**
   - Chaque alerte dit **quoi**, **pourquoi** et **comment corriger**.
   - Ton neutre et professionnel.
   - Aucun message technique Python visible.
5. **États** : vide (nouveau projet), incomplet, calcul en cours, erreur. Chacun est
   prévu et guidé.
6. **Accessibilité** : contraste conforme à l'**AA des WCAG 2.2**, en thème clair
   **et sombre**. En particulier : textes bleus sur fond sombre, cadres d'information
   clairs dans le thème sombre, schéma du réseau. L'information ne doit pas passer par la
   seule couleur.
7. **Aide** : chaque rubrique correspond à l'écran actuel ; les captures de l'aide sont
   régénérées si l'écran a changé.

Classe tes constats en trois catégories :

- **(A) défaut** : faux, ambigu, illisible, cassé. Tu corriges.
- **(B) amélioration sûre** : sans effet sur les résultats, à faible risque. Tu
  appliques.
- **(C) amélioration structurante** : changement de navigation, nouvel écran, logique
  modifiée. Tu me proposes, avec maquette ou capture avant/après, et tu attends mon
  accord.

---

## 7. Phase 5 — Rapports PDF, Word, Excel

- **Qualité de dossier remis à un maître d'ouvrage public** :
  - page de garde ;
  - sommaire paginé exact ;
  - numérotation des titres, figures et tableaux ;
  - en-têtes et pieds de page ;
  - pas de page quasi vide ni de tableau coupé sans répétition de l'en-tête ;
  - graphiques lisibles en impression noir et blanc.
- **Hypothèses et sources** citées dans le rapport : GTI, méthode, coefficients,
  coefficient de sécurité sur K, temps de vidange admissible.
- **Excel** :
  - formules recalculables ;
  - valeurs issues du moteur signalées comme telles ;
  - feuille « Simulation » conforme au calcul exact ;
  - ouverture sans alerte dans Excel et LibreOffice.
- La composition du dossier (rubriques cochées, ordonnées, ajoutées) est respectée dans
  les trois formats.

---

## 8. Phase 6 — Non-régression

1. Suite complète verte (`python3 -m unittest discover -s tests`), plus tous les
   nouveaux tests.
2. Nouvel export JSON des chiffres de référence, comparé **valeur par valeur** à la
   Phase 0. Chaque écart est rattaché à une correction listée.
3. Nouveaux textes de rapports comparés à la Phase 0 : chaque différence est justifiée.
4. Nouvelles captures comparées aux anciennes, écran par écran, en clair et en sombre,
   aux trois largeurs : aucun recul visuel.
5. Relecture adversariale de ton propre diff avant chaque push.

---

## 9. Phase 7 — Livraison

1. Commits clairs, en français, par thème. Push sur
   `claude/hydrobassin-multi-basin-qt40v6` uniquement.
2. **Workflow « Captures d'interface »**
   - Il échoue depuis plusieurs commits : la construction de la version web de Flet
     casse sur le paquet Dart `web`, qui exige un Dart 3.13.
   - Répare-le, par exemple en épinglant les versions, pour que le filet de contrôle
     visuel refonctionne.
3. **APK Android et installateur Windows**
   - Vérifie qu'ils sont compilés **sur le dernier commit**, avec succès, et donne-moi
     les liens des artefacts téléchargeables.
   - GitHub Actions peut tarder une vingtaine de minutes à démarrer. Tu ne peux pas
     déclencher les workflows à la main (403) : si rien ne part, dis-le-moi plutôt que
     de pousser un commit vide.
4. Mets à jour `app/docs/reprise.md` (état, point de retour, nouveaux tests) et, si
   besoin, `app/README.md`, `app/docs/methode.md` et l'aide intégrée.

---

## 10. Livrable final : rapport en français

Remets-moi un rapport structuré :

1. **Synthèse** en 5 lignes : état de l'application, nombre de défauts trouvés et
   corrigés, ce qui reste à décider.
2. **Tableau des contrôles** : contrôle, méthode, nombre de cas, résultat
   (ex. « 624/624 »).
3. **Défauts corrigés** : gravité (bloquant / majeur / mineur), symptôme, cause,
   correction, test ajouté, fichier:ligne.
4. **Améliorations d'interface appliquées**, avec captures avant/après des plus
   visibles.
5. **Propositions (C)** en attente de ma décision, avec l'impact attendu.
6. **Écarts constatés par rapport à la Phase 0**, chacun justifié.
7. **Points non vérifiés ou non vérifiables**, et pourquoi.
8. **Sources** consultées, avec édition et date.
9. **Liens** vers l'APK et l'installateur Windows compilés sur le dernier commit.

Sois précis et synthétique. Ne déclare rien « vérifié » sans l'avoir effectivement
contrôlé ; si un contrôle n'a pas pu être fait, dis-le.
