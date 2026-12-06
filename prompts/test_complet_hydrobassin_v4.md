# Prompt — Test complet de HydroBassin Pro 4

> À copier tel quel dans une conversation Claude Code ouverte sur le dépôt
> `laurentnoulez-lab/claude-android-skill`. Point de départ : commit `811dc9b`, ou le
> dernier commit de la branche `claude/hydrobassin-multi-basin-qt40v6` s'il est plus
> récent.

---

## Ta mission

Tu es à la fois **ingénieur hydraulicien vérificateur** et **testeur logiciel**. Tu fais le
**test complet** de HydroBassin Pro 4 (code dans `app/`). Tu couvres :

- les calculs ;
- chaque fonctionnalité de chaque plaquette ;
- les dossiers PDF et Word ;
- les **formules des classeurs Excel générés** ;
- les fichiers de projet ;
- l'interface sur Windows et sur téléphone.

Tu **corriges tout défaut avéré**, tu ajoutes un test permanent pour chacun, et tu me
remets un rapport.

C'est un outil de dimensionnement utilisé par un bureau d'études pour des maîtres
d'ouvrage publics wallons. Une erreur de calcul ou une ambiguïté d'affichage peut conduire
à un ouvrage sous-dimensionné. La **fiabilité passe avant tout**.

Commence par lire ces documents :

- `app/docs/reprise.md` ;
- `app/docs/methode.md` ;
- `app/README.md`, en particulier les sections « Nouveautés 4.0 » et « Corrections 4.0.1 » ;
- `prompts/controle_complet_hydrobassin.md`, le contrôle précédent : son outillage est
  réutilisable.

---

## 1. Règles à respecter sans exception

1. **Branches et points de retour**
   - Tu travailles, commites et pousses **uniquement** sur
     `claude/hydrobassin-multi-basin-qt40v6`.
   - Tu ne modifies **jamais** `claude/storm-basin-sizing-app-4v53u1` (version 2.0).
   - Tu notes le commit de départ. Les points de retour suivants doivent rester
     accessibles : `0fc6d04` (HydroBassin Pro 3.0 contrôlée) et le commit de départ.
   - Pas de réécriture d'historique : ni force-push, ni rebase, ni amend d'un commit déjà
     poussé.
2. **Zéro régression.**
   - Tout chiffre, texte de rapport ou écran qui change doit être **justifié** : c'est une
     correction démontrée, ou une amélioration listée.
   - Un changement inexpliqué est un défaut.
3. **Un test par défaut.** Chaque défaut corrigé reçoit un test permanent dans
   `app/tests/`. Il échoue avant la correction et passe après.
4. **Langue et formats**
   - Français, virgule décimale, unités SI explicites.
   - Durées au format « 4 h 15 », partout.
5. **Sources.**
   - Toute affirmation technique ou réglementaire est vérifiée et sourcée : GTI
     (édition 2023-11), méthode des pluies, formule d'orifice, coefficients,
     infiltration, temps de vidange admissible.
   - Tu n'inventes rien de mémoire. Ce que tu ne peux pas vérifier, tu le dis.
6. **Diamètre commercial de l'ajutage.** Tu n'en dis rien. Il est voulu que
   l'application n'en tienne pas compte.
7. **Dimensionnement et Simulation sont totalement séparés.** C'est le principe de la
   version 4. C'est aussi le point sur lequel j'ai déjà dû revenir deux fois : Simulation
   qui dépendait du scénario caché, et Accueil qui mélangeait les deux modules.
   - **Dimensionnement** : ouvrages minimaux, calculés de l'amont vers l'aval, et
     ouvrages existants **figés**. Aucun volume « encodé » n'y apparaît.
   - **Simulation** : ouvrages tels qu'ils sont encodés. Aucun volume minimal ni scénario
     n'y apparaît, et aucun résultat n'y dépend du scénario de dimensionnement.
   - **Communs aux deux** : projet (identification, pluie, contraintes du GTI) et
     bassins versants. Les **raccordements** sont propres à chaque module.
   - Seule la plaquette **Synthèse** rapproche volontairement les deux modules.
   - Toute valeur d'un module affichée, colorée ou jugée à l'aune de l'autre est un
     défaut, sur n'importe quel écran ou document.
8. **Économie.**
   - Ne t'abonne pas à la PR #15 et ne la surveille pas.
   - Pas de nouvelle PR, pas de boucle d'attente, pas de commit vide pour déclencher
     GitHub Actions.
9. **Décisions qui m'appartiennent.**
   - Tout changement de **méthode de calcul**, d'**hypothèse** ou de **résultat de
     dimensionnement** m'est soumis avant application, avec son impact chiffré sur
     l'exemple.
   - Les bugs avérés et les améliorations sans effet sur les résultats, tu les corriges
     directement.

---

## 2. Phase 0 — État de référence

1. **Suite de tests** : lance `cd app && python3 -m unittest discover -s tests`. Note le
   nombre de tests, le résultat et la durée.
2. **Instantané JSON** des grandeurs calculées, dans les **deux modules**, pour un jeu de
   configurations qui comprend au moins :
   - l'exemple de démonstration ;
   - un ouvrage unique ;
   - un réseau en série et un réseau en arbre (au moins 3 ouvrages) ;
   - un ouvrage **existant figé** qui déborde vers l'aval ;
   - un ouvrage en scénario **seuil** (volume sous l'axe) ;
   - une surverse vers le milieu naturel ;
   - un ajutage surélevé (plan d'eau permanent) ;
   - un ouvrage étanche ;
   - un ouvrage sans ajutage ;
   - un grand bassin versant (k de Gaudin et manuel, lois linéaire, parabolique et
     trapèze, décalage) ;
   - un projet sans bassin d'orage ;
   - un projet neuf ;
   - les 12 périodes de retour du GTI ;
   - **mon cas réel** : l'exemple, plus un bassin versant « Gros pet » de 10 000 m² avec
     C = 1, raccordé en Simulation à un « Bassin d'orage 3 » ajouté (500 puis 580 m³,
     ajutage 5 l/s, sans infiltration), qui rejette à l'exutoire.
3. **Dossiers et captures**
   - Pour chaque configuration et **chaque module** : génère le PDF, le Word et l'Excel,
     et extrais-en le texte et les valeurs.
   - Capture chaque écran et sous-plaquette en thème clair et sombre, à 360, 800 et
     1280 px, avec Xvfb et l'application réelle.
   - L'outillage existe déjà : lanceur Flet, `xdotool windowsize`, `import`.

---

## 3. Phase 1 — Calculs

1. **Référence indépendante** : étends `app/tests/reference_independante.py`. C'est un
   intégrateur à pas fin, écrit sans réutiliser le moteur. Compare-le aux résultats de
   l'application sur toutes les configurations, toutes les lois de concentration et tous
   les scénarios :
   - volumes maximaux ;
   - volumes débordés ;
   - chaque courbe tracée (entrée, sortie, remplissage, volume, exutoire).

   Tout écart au-delà de la tolérance est soit **corrigé**, soit **expliqué précisément**
   (cause, ampleur, effet sur les résultats).
2. **Cascade du Dimensionnement**
   - Chaque ouvrage minimal reçoit ce que restituent ses amonts **minimaux** ou **figés**.
   - Un existant figé est pris tel quel, débordement compris.
   - Le scénario seuil garde son volume sous l'axe.
   - Vérifie-le contre la référence indépendante.
3. **Simulation**
   - Le volume requis, le statut, le remplissage et la vidange de chaque ouvrage encodé
     ne dépendent **que** de l'ouvrage encodé et de ses apports.
   - Prouve-le en faisant varier le scénario caché : aucun chiffre de la Simulation ne
     doit bouger.
4. **Bilan de masse** à chaque palier de chaque simulation, puis sur tout le réseau :
   pluie nette = infiltré + rejeté + débordé vers le milieu naturel + stock final.
5. **Calculs à la main**, détaillés, d'au moins trois cas **nouveaux**, différents de
   ceux de l'aide :
   - pluie GTI à la durée critique, recoupée avec la source officielle ;
   - volume par la méthode des pluies ;
   - débit de fuite admissible ;
   - orifice : section, diamètre, vitesse ;
   - temps de vidange, avec et sans volume sous l'axe ;
   - un réseau de deux ouvrages en cascade.
6. **Propriétés** (tests sur des entrées aléatoires bornées) :
   - monotonie selon la surface, le débit de fuite et la période de retour ;
   - un aval ne reçoit jamais plus que ce que l'amont rejette ;
   - aucun débit ni volume négatif ;
   - aucun NaN ni infini affiché, sauf la vidange « jamais » assumée.
7. **Données GTI** : vérifie-les par échantillonnage contre la source officielle (communes,
   durées, périodes de retour). Cite la source.
8. **Cas limites** : valeurs nulles ou énormes, durées extrêmes, plus de 100 ha, réseau
   de 10 ouvrages et plus, cycle impossible, ouvrage qui ne se vide pas, ouvrage qui ne
   reçoit rien.

---

## 4. Phase 2 — Fonctionnalités, plaquette par plaquette

Pour chaque action, vérifie :

- le résultat ;
- la mise à jour de **tous** les écrans concernés ;
- Annuler (Ctrl+Z) et Rétablir ;
- l'enregistrement automatique.

| Plaquette | À tester au minimum |
|---|---|
| Accueil | Tuiles et tableaux par module, avancement, projet neuf, projets récents, chaque lien et chaque clic sur une ligne |
| Projet | Identification, commune (recherche), période de retour, source des pluies, contraintes, export et import, cartes Dimensionnement et Simulation et leurs boutons |
| Bassins versants | Surfaces, coefficients, grands bassins versants (k, lois, décalage, retard), **deux raccordements**, ajout, duplication et suppression ; vérifie qu'un bassin versant ajouté dans un module est correct dans l'autre |
| Dimensionnement | Sous-plaquettes Réseau, Ouvrage, Ajutage et Table QDF ; scénarios ; figer et défiger ; ajout, suppression et duplication d'ouvrage ; minima (y compris calculés en arrière-plan) ; « Reprendre le réseau de la simulation » |
| Simulation | Sous-plaquettes Réseau, Ouvrage, Système et Table QDF ; simulation manuelle de plusieurs pluies ; hydrogrammes ; débit à l'exutoire ; « Reprendre le réseau du dimensionnement » (marge de 10 % et exacte) |
| Synthèse | Les deux modules côte à côte et leur rapprochement |
| Pluies GTI | Tableaux, coefficients, communes sans données de Montana |
| Rapport | Choix du dossier par module, bureau d'études, logo, composition (cocher, ordonner, rubriques libres, images), génération PDF, Word et Excel |
| Aide | Chaque rubrique correspond à l'écran actuel, chaque chiffre est recalculé (`tests/test_aide.py`), chaque lien vers une plaquette fonctionne |

**Robustesse**

- **Saisie** : texte, point ou virgule, espaces insécables, unités collées, négatifs,
  champ vidé. Il faut un refus clair, sans perte de la valeur précédente.
- **Fichiers** :
  - les projets des versions 2, 3 et 4 s'ouvrent ;
  - enregistrer puis rouvrir restitue l'identique, au chiffre près et **dans les deux
    modules** ;
  - un fichier corrompu donne un message clair.
- **Écritures** : chemins avec accents et espaces, disque plein, fichier ouvert dans
  Word.

**Performance**

- Mesure le temps de recalcul par saisie dans chaque module et le temps de construction
  de chaque écran, sur l'exemple et sur un réseau de 10 ouvrages.
- Signale tout calcul inutile, par exemple un résultat calculé mais jamais affiché.
- Aucune saisie ne doit geler l'interface.

---

## 5. Phase 3 — Dossiers PDF et Word

Pour chaque configuration et chaque module :

1. **Cohérence avec l'écran** : chaque chiffre du dossier est identique à celui affiché
   dans l'application. Il a le même libellé, la même unité et le même arrondi.
2. **Séparation des modules**
   - Un dossier de dimensionnement ne contient aucun volume « encodé ».
   - Un dossier de simulation ne contient aucun volume minimal, scénario ni minimum
     d'infiltration ou d'ajutage.
   - Vérifie-le automatiquement par recherche de termes dans le texte extrait.
3. **Qualité de dossier remis à un maître d'ouvrage public** :
   - sommaire paginé exact ;
   - numérotation ;
   - en-têtes et pieds de page ;
   - aucun tableau coupé sans répétition de l'en-tête ;
   - aucune page quasi vide ;
   - graphiques lisibles en noir et blanc ;
   - hypothèses et sources citées.
4. **Composition du dossier** : rubriques cochées, ordonnées ou ajoutées respectées
   dans les deux formats.
5. **Ouverture** : le Word s'ouvre sans alerte, ce que tu contrôles par conversion
   LibreOffice. Le PDF passe un contrôle de structure.

---

## 6. Phase 4 — Classeurs Excel (formules)

C'est un point essentiel. Pour chaque configuration et chaque module :

1. **Recalcul complet** par LibreOffice en mode headless, puis relecture des valeurs
   recalculées, et non des valeurs mises en cache.
2. **Aucune erreur** : aucune cellule `#REF!`, `#DIV/0!`, `#VALUE!`, `#NAME?` ni `#N/A`
   ; aucun nom défini cassé ; aucune référence circulaire.
3. **Valeurs recalculées et moteur** : compare **chaque cellule calculée** du classeur
   (surfaces actives, hauteurs de pluie, volumes par durée, volume de dimensionnement,
   durée critique, débits, vidange, orifice, table QDF…) à la valeur de l'application.
   Les tolérances sont explicites et justifiées.
4. **Formules elles-mêmes**
   - Relis chaque formule type et vérifie qu'elle applique la méthode documentée : GTI
     (Montana par plages, QDF interpolée), méthode des pluies, orifice, vidange, débit de
     fuite.
   - Chaque formule fausse ou fragile est un défaut, par exemple une plage figée qui
     n'englobe pas toutes les durées ou une référence absolue mal placée.
5. **Propagation** : modifie les cellules d'entrée du classeur, puis recalcule.
   - Cellules à modifier : période de retour, surfaces, coefficients, K, coefficient de
     sécurité, ajutage, surface d'infiltration, volume construit.
   - Les résultats du classeur doivent être identiques à ceux de l'application pour les
     mêmes entrées.
   - Les validations de données (listes, bornes) refusent les valeurs interdites.
6. **Valeurs figées signalées** : les valeurs calculées par l'application et non par
   formule (apports amont intégrés pas à pas, simulation) sont **signalées comme telles**
   dans le classeur. Aucune valeur figée n'est présentée comme une formule.
7. **Module d'origine** : l'en-tête du classeur indique son module.
   - Dans un classeur de dimensionnement, rien n'est présenté comme « encodé ».
   - Dans un classeur de simulation, le dimensionnement n'apparaît qu'en rappel
     explicitement signalé.
8. **Ouverture** sans alerte dans LibreOffice. Pour Excel, vérifie la conformité OOXML,
   puisqu'Excel n'est pas disponible ici.

---

## 7. Phase 5 — Interface

Fais une revue écran par écran à partir des captures (360, 800 et 1280 px, clair et
sombre) :

- aucun texte tronqué, chevauché ou coupé ;
- aucun défilement horizontal de la page à 360 px (les tableaux larges défilent dans leur
  cadre) ;
- titres et en-tête lisibles sur téléphone ;
- cibles tactiles d'au moins 48 dp ;
- contraste AA des WCAG 2.2 dans les deux thèmes ;
- information jamais portée par la seule couleur ;
- états vide, incomplet, calcul en cours et erreur prévus et guidés ;
- messages qui disent quoi, pourquoi et comment corriger ;
- aucun message technique Python visible ;
- vocabulaire propre à chaque module : « ouvrage minimal », « pluie critique » en
  Dimensionnement ; « ouvrage encodé », « volume requis », « pluie la plus défavorable »
  en Simulation.

Classe chaque constat :

- **(A) défaut** : tu corriges ;
- **(B) amélioration sûre** : tu appliques ;
- **(C) amélioration structurante** : tu me proposes, avec une capture avant/après, et
  tu attends mon accord.

---

## 8. Phase 6 — Non-régression et livraison

1. Suite complète verte, nouveaux tests compris.
2. Nouvel instantané JSON comparé **valeur par valeur** à la Phase 0. Chaque écart est
   rattaché à une correction listée.
3. Textes des dossiers et valeurs des classeurs comparés à la Phase 0. Chaque différence
   est justifiée.
4. Captures comparées à la Phase 0 : aucun recul visuel.
5. Relecture critique de ton propre diff avant chaque push.
6. Commits en français, par thème. Mets à jour `app/docs/reprise.md`, `app/README.md` et
   l'aide intégrée (captures comprises) si besoin.
7. **Version** : si des corrections sont livrées, incrémente la version (4.0.x) dans tous
   les fichiers contrôlés par `tests/test_version.py`.
8. **Builds**
   - Vérifie par `gh api` que l'APK et l'installateur Windows sont compilés avec succès
     **sur le dernier commit**, et donne-moi les liens des artefacts.
   - Si le workflow « Captures d'interface » échoue encore (paquet Dart `web`), tente de
     le réparer, par exemple en épinglant les versions.

---

## 9. Livrable : rapport en français

1. **Synthèse** en 5 lignes : état de l'application, défauts trouvés et corrigés, ce qui
   reste à décider.
2. **Tableau des contrôles** : contrôle, méthode, nombre de cas, résultat
   (ex. « 617/629, 12 écarts expliqués »).
3. **Défauts corrigés** : gravité (bloquant / majeur / mineur), symptôme, cause,
   correction, test ajouté, `fichier:ligne`.
4. **Excel** : formules vérifiées, écarts trouvés, cellules figées signalées.
5. **Calculs à la main**, détaillés.
6. **Propositions (C)** en attente de ma décision.
7. **Écarts par rapport à la Phase 0**, chacun justifié.
8. **Points non vérifiés ou non vérifiables**, et pourquoi.
9. **Sources** consultées, avec édition et date.
10. **Liens** vers l'APK et l'installateur Windows du dernier commit.

Sois précis et synthétique. Ne déclare rien « vérifié » sans l'avoir effectivement
contrôlé. Si un contrôle n'a pas pu être fait, dis-le.
