"""Rapport PDF du dimensionnement (graphiques vectoriels)."""

from __future__ import annotations

import math
from typing import Dict, List, Optional, Sequence, Tuple

from ..core import hydro, rainfall
from ..core import rapport as mod_rapport
from ..core import reseau as reseau_mod
from ..core.model import LIBELLES_SCENARIOS
from ..formats import duree_h
from . import charts, schema as mod_schema
from .dossier import (Dossier, METHODE_GRANDS_BASSINS, ORDRE_SCENARIOS, notations_grands_bassins,
                      debits_sans_ouvrage, graphique_exutoire, graphique_pointe_exutoire,
                      methode_pointe_exutoire, note_pointes_versants, pointe_sans_ouvrage,
                      pointes_versants_sans_ouvrage, rang_pointe, sans_ouvrage,
                      texte_pointe_exutoire,
                      avertissements_grands_bassins, grands_bassins,
                      LEGENDE_SYNTHESE_RESEAU, etat_ouvrage_encode,
                      phrases_ouvrage_projete, synthese_reseau, synthese_scenarios,
                      synthese_simulation_systeme,
                      synthese_versants)
from .pdf_writer import (
    BLANC,
    BLEU,
    BLEU_PALE,
    GRIS,
    GRIS_CLAIR,
    NOIR,
    ORANGE_PALE,
    Pdf,
    ROUGE,
    ROUGE_PALE,
    VERT_PALE,
    largeur_texte,
    rgb,
)

_COULEURS_STATUT = {"OK": VERT_PALE, "LIMITE": ORANGE_PALE, "DEBORDEMENT": ROUGE_PALE,
                    "NON CONFORME": ROUGE_PALE, "NON ENCODE": GRIS_CLAIR}


def _couleur(c: charts.Couleur):
    return rgb(*c)


def dessiner_graphique(pdf: Pdf, graphique: charts.Graphique, hauteur: float = 190.0) -> None:
    """Trace un graphique vectoriel dans le flux du document."""
    if not graphique.series or not any(s.points for s in graphique.series):
        return
    pdf.besoin(hauteur + 64)
    if graphique.titre:
        pdf.texte(graphique.titre, 9.5, gras=True, apres=3)
    x0 = pdf.marge + 42
    x1 = pdf.largeur - pdf.marge - 8
    y0 = pdf.y + 6
    y1 = y0 + hauteur
    xmin, xmax, ymin, ymax = charts.bornes(graphique)
    cadre = charts.Cadre(int(x0), int(y0), int(x1), int(y1), xmin, xmax, ymin, ymax, graphique.x_log)

    ticks, libelles = charts.graduations_x(graphique, xmin, xmax, 6)
    for v, lib in zip(ticks, libelles):
        x = cadre.px(v)
        pdf.ligne(x, y0, x, y1, GRIS_CLAIR, 0.4)
        pdf._texte_brut(x - largeur_texte(lib, 6.5) / 2, y1 + 9, lib, 6.5, GRIS)
    for v in charts.graduations(ymin, ymax, 5):
        y = cadre.py(v)
        pdf.ligne(x0, y, x1, y, GRIS_CLAIR, 0.4)
        lib = charts.format_nombre(v)
        pdf._texte_brut(x0 - 5 - largeur_texte(lib, 6.5), y + 2.2, lib, 6.5, GRIS)

    for s in graphique.series:
        if not s.aire or len(s.points) < 2:
            continue
        base = cadre.py(max(ymin, 0.0))
        pastel = tuple(min(1.0, v + (1.0 - v) * 0.80) for v in _couleur(s.couleur))
        for (xa, ya), (xb, yb) in zip(s.points, s.points[1:]):
            pxa, pxb = cadre.px(xa), cadre.px(xb)
            pya, pyb = cadre.py(ya), cadre.py(yb)
            haut = min(pya, pyb)
            if pxb > pxa:
                pdf.rectangle(pxa, haut, pxb - pxa + 0.4, max(base - haut, 0.1), pastel)
    for r in graphique.reperes:
        coul = _couleur(r.couleur)
        if r.vertical:
            pdf.ligne(cadre.px(r.valeur), y0, cadre.px(r.valeur), y1, coul, 0.7, pointilles=True)
        else:
            pdf.ligne(x0, cadre.py(r.valeur), x1, cadre.py(r.valeur), coul, 0.7, pointilles=True)
    for s in graphique.series:
        coul = _couleur(s.couleur)
        for p0, p1 in zip(s.points, s.points[1:]):
            pdf.ligne(cadre.px(p0[0]), cadre.py(p0[1]), cadre.px(p1[0]), cadre.py(p1[1]), coul,
                      0.9 if s.epaisseur < 3 else 1.4, s.pointilles)
    pdf.ligne(x0, y0, x0, y1, GRIS, 0.6)
    pdf.ligne(x0, y1, x1, y1, GRIS, 0.6)

    pdf._texte_brut(x0 - 38, y0 - 2, graphique.axe_y, 6.5, GRIS)
    titre_x = charts.intitule_axe_x(graphique.axe_x)
    largeur_axe = largeur_texte(titre_x, 6.5)
    pdf._texte_brut(x1 - largeur_axe, y1 + 20, titre_x, 6.5, GRIS)

    # La légende se replie dès qu'elle atteint le libellé de l'axe : sur la
    # première ligne elle doit lui laisser la place, sur les suivantes elle
    # dispose de toute la largeur.
    x = x0
    y = y1 + 20
    for entree in list(graphique.series) + list(graphique.reperes):
        largeur_entree = 16 + largeur_texte(entree.nom, 6.5)
        limite = (x1 - largeur_axe - 12) if abs(y - (y1 + 20)) < 1e-9 else x1
        if x > x0 and x + largeur_entree > limite:
            x = x0
            y += 9
        coul = _couleur(entree.couleur)
        pdf.rectangle(x, y - 5, 10, 5, coul)
        pdf._texte_brut(x + 13, y, entree.nom, 6.5, GRIS)
        x += largeur_entree
    pdf.y = y + 10


_COULEURS_BOITE = {
    mod_schema.VERSANT: (VERT_PALE, rgb(5, 150, 105)),
    mod_schema.OUVRAGE: (BLEU_PALE, BLEU),
    mod_schema.EXUTOIRE: (GRIS_CLAIR, GRIS),
}

#: En dessous, les étiquettes du schéma deviennent illisibles : on lui préfère
#: alors l'arbre indenté, qui reste exact quelle que soit la taille du réseau.
TAILLE_MINIMALE_SCHEMA = 4.2


def dessiner_schema(pdf: Pdf, schema: mod_schema.Schema) -> bool:
    """Trace le schéma du réseau au vecteur. Faux s'il ne tient pas lisiblement.

    La géométrie vient de :mod:`bassin.reports.schema`, la même qu'à l'écran :
    le rapport et l'application montrent le même schéma, aux mêmes places.
    """
    if not schema.boites or schema.largeur <= 0:
        return False
    place = pdf.hauteur - pdf.marge - 40 - pdf.y
    if place < 120:
        pdf.nouvelle_page()
        place = pdf.hauteur - 2 * pdf.marge - 40
    echelle = min(pdf.largeur_utile / schema.largeur, place / max(schema.hauteur, 1.0), 1.0)
    if mod_schema.HAUTEUR_LIGNE * echelle * 0.75 < TAILLE_MINIMALE_SCHEMA:
        return False

    x0 = pdf.marge
    y0 = pdf.y + 4

    def px(x: float) -> float:
        return x0 + x * echelle

    def py(y: float) -> float:
        return y0 + y * echelle

    for fleche in schema.fleches:
        couleur = rgb(217, 119, 6) if fleche.pointille else GRIS
        for (xa, ya), (xb, yb) in zip(fleche.points, fleche.points[1:]):
            pdf.ligne(px(xa), py(ya), px(xb), py(yb), couleur, 0.7, fleche.pointille)
        if fleche.points:
            # Pointe de flèche : deux petits traits à l'arrivée.
            xf, yf = fleche.points[-1]
            pdf.ligne(px(xf), py(yf), px(xf) - 4, py(yf) - 2.4, couleur, 0.7)
            pdf.ligne(px(xf), py(yf), px(xf) - 4, py(yf) + 2.4, couleur, 0.7)

    for boite in schema.boites:
        fond, bord = _COULEURS_BOITE.get(boite.genre, (GRIS_CLAIR, GRIS))
        if boite.genre == mod_schema.OUVRAGE and boite.statut == "DEBORDEMENT":
            fond, bord = ROUGE_PALE, ROUGE
        pdf.rectangle(px(boite.x), py(boite.y), boite.largeur * echelle,
                      boite.hauteur * echelle, fond, bord, 0.5)
        taille_titre = max(mod_schema.HAUTEUR_TITRE * echelle * 0.58, 3.6)
        taille_ligne = max(mod_schema.HAUTEUR_LIGNE * echelle * 0.72, 3.4)
        marge = mod_schema.MARGE_BOITE * echelle
        y = py(boite.y) + marge + taille_titre
        pdf._texte_brut(px(boite.x) + marge, y, boite.titre, taille_titre, bord, True)
        for ligne in boite.lignes:
            y += mod_schema.HAUTEUR_LIGNE * echelle
            pdf._texte_brut(px(boite.x) + marge, y, ligne, taille_ligne, NOIR)

    pdf.y = py(schema.hauteur) + 12
    # Légende : les flèches ne portent pas d'étiquette (elles se gêneraient dès
    # que deux ouvrages se déversent au même endroit), c'est elle qui explique.
    x = pdf.marge
    y = pdf.y
    for libelle, fond, bord, pointille in (
            ("bassin versant", VERT_PALE, rgb(5, 150, 105), False),
            ("bassin d'orage", BLEU_PALE, BLEU, False),
            ("bassin qui surverse", ROUGE_PALE, ROUGE, False),
            ("exutoire", GRIS_CLAIR, GRIS, False),
            ("surverse vers le milieu naturel", None, rgb(217, 119, 6), True)):
        if fond is None:
            pdf.ligne(x, y - 2, x + 12, y - 2, bord, 0.8, True)
        else:
            pdf.rectangle(x, y - 5.5, 12, 6, fond, bord, 0.4)
        pdf._texte_brut(x + 16, y, libelle, 6.5, GRIS)
        x += 22 + largeur_texte(libelle, 6.5)
    pdf.y = y + 10
    return True


def section_reseau(pdf, dossier, L=None, titre=None, sous_titre=None,
                   reseau=False, chapitres=()) -> None:
    """Synthèse du réseau : schéma, ouvrages, bassins versants, simulation."""
    systeme = dossier.systeme
    L = pdf.largeur_utile
    pdf.nouvelle_page()
    titre("Synthèse du réseau")
    schema = mod_schema.construire(systeme, dossier.fiches, dossier.simulation_systeme)
    pdf.texte(schema.sous_titre, 9.0, gras=True, couleur=BLEU)
    if not dessiner_schema(pdf, schema):
        pdf.texte("Le réseau est trop étendu pour être représenté lisiblement sur une page : "
                  "il est décrit ci-dessous sous forme d'arbre.", 8.5, italique=True,
                  couleur=GRIS)
        for ligne in mod_schema.arbre_texte(systeme, dossier.fiches):
            pdf.texte(ligne, 8.0, couleur=NOIR, interligne=1.25, apres=0)
        pdf.espace(8)
    for note in schema.notes:
        pdf.puce(note, 8.5, couleur=GRIS)

    sous_titre("Bassins versants")
    lignes = synthese_versants(dossier)
    colonnes = len(lignes[0]) - 1
    pdf.tableau(lignes, [0.26 * L] + [(0.74 / colonnes) * L] * colonnes, taille=7.5,
                fonds={(len(lignes) - 1, j): BLEU_PALE for j in range(len(lignes[0]))},
                alignements=["left", "left"] + ["right"] * (colonnes - 1))

    sous_titre("Dimensionnement de chaque bassin d'orage")
    pdf.texte("Chaque ouvrage est dimensionné sur ses propres bassins versants et sur ce que "
              "lui restituent les ouvrages amont, tels qu'ils sont encodés. Un ouvrage amont "
              "sous-dimensionné surverse : son trop-plein arrive sans laminage et gonfle le "
              "volume à prévoir en aval.", 8.5, couleur=GRIS)
    lignes = synthese_reseau(dossier)
    fonds: Dict[Tuple[int, int], object] = {}
    for i, fiche in enumerate(dossier.fiches, start=1):
        if not fiche.suffisant and fiche.volume_encode_m3 > 0:
            fonds.update({(i, j): ROUGE_PALE for j in range(len(lignes[0]))})
    colonnes = len(lignes[0]) - 1
    pdf.tableau(lignes, [0.16 * L] + [(0.84 / colonnes) * L] * colonnes, taille=6.5,
                fonds=fonds, alignements=["left"] + ["center"] * colonnes)
    pdf.texte(LEGENDE_SYNTHESE_RESEAU, taille=8, couleur=GRIS)
    for fiche in dossier.fiches:
        if fiche.note_ouvrage_projete:
            pdf.texte(f"{fiche.nom} — {fiche.note_ouvrage_projete}", taille=8, couleur=GRIS)

    sim = dossier.simulation_systeme
    if sim is not None:
        sous_titre("Simulation du système complet")
        pdf.texte(
            f"Averse la plus défavorable pour l'ensemble du réseau : "
            f"{sim.hauteur_mm:.1f} mm en {sim.duree_min:.0f} min, T = {sim.periode_retour} ans. "
            f"Chaque ouvrage a sa propre durée critique ; celle retenue ici est celle qui met "
            f"le plus de volume en jeu.", 8.5, couleur=GRIS)
        lignes = synthese_simulation_systeme(dossier)
        colonnes = len(lignes[0]) - 1
        fonds = {}
        for i, (_ouvrage, res) in enumerate(sim.resultats, start=1):
            fonds.update({(i, j): _COULEURS_STATUT.get(res.statut, GRIS_CLAIR)
                          for j in range(len(lignes[0]))})
        pdf.tableau(lignes, [0.24 * L] + [(0.76 / colonnes) * L] * colonnes, taille=7.5,
                    fonds=fonds, alignements=["left"] + ["center"] * colonnes)
        pdf.encadre(
            f"Volume stocké : {sim.volume_stocke_m3:.1f} m³    |    "
            f"Débordement total : {sim.volume_debordement_m3:.2f} m³    |    "
            f"Vidange la plus longue : {duree_h(sim.temps_vidange_max_h)}",
            fond=ROUGE_PALE if sim.ouvrages_en_debordement else VERT_PALE)
    for anomalie in systeme.anomalies():
        pdf.puce(anomalie, 8.5, couleur=rgb(180, 83, 9))


def ecrire(dossier: Dossier, chemin: str) -> str:
    """Génère le rapport PDF et renvoie le chemin du fichier.

    Le sommaire annonce des numéros de page qu'on ne connaît qu'une fois le
    document composé — et sa propre hauteur décale tout ce qui le suit. Le
    dossier est donc composé jusqu'à trois fois : sans sommaire pour connaître
    les titres, avec ses lignes pour connaître les pages, puis avec les pages.
    Sans rubrique « Sommaire », une seule passe suffit.
    """
    if sans_ouvrage(dossier):
        return _composer_sans_ouvrage(dossier).enregistrer(chemin)
    if not dossier.plan.active("sommaire"):
        return _composer(dossier, []).enregistrer(chemin)
    titres = _composer(dossier, []).titres
    titres = _composer(dossier, titres).titres
    return _composer(dossier, titres).enregistrer(chemin)


def _notations(pdf: Pdf) -> None:
    """Ce que désigne chaque terme de la méthode des grands bassins versants."""
    pdf.texte("Ce que désignent les termes :", 8.5, gras=True, couleur=GRIS)
    for ligne in notations_grands_bassins():
        pdf.puce(ligne, 8.0, couleur=GRIS)


def _composer_sans_ouvrage(dossier: Dossier) -> Pdf:
    """Projet sans bassin d'orage : un dossier des débits, pas de dimensionnement."""
    from ..core import concentration

    s = dossier.systeme
    pointe = pointe_sans_ouvrage(dossier)
    pdf = Pdf()
    pdf.pied = (f"Débits des bassins versants - {s.commune_nom} - T = {s.periode_retour} ans - "
                f"{s.nom_projet or 'projet sans nom'} - {dossier.date}"
                f" - données GTI {rainfall.MILLESIME_GTI}")
    L = pdf.largeur_utile
    _entete_bureau(pdf, dossier, L)
    pdf.titre("Débits des bassins versants et de l'exutoire")
    pdf.texte("Méthode rationnelle - pluies statistiques du GTI (Région wallonne) - projet "
              "sans bassin d'orage", 9.5, couleur=GRIS)
    pdf.tableau(
        [["Projet", s.nom_projet or "-", "Commune", f"{s.commune_nom} ({s.commune_ins})"],
         ["Localisation", s.localisation or "-", "Période de retour", f"{s.periode_retour} ans"],
         ["Auteur", s.auteur or "-", "Source des pluies", dossier.source_pluies_datee],
         ["Date", dossier.date, "Bassins versants",
          f"{len(s.versants_a_l_exutoire())} raccordé(s) à l'exutoire"]]
        + ([["Pointe à l'exutoire", f"{pointe.debit_ls:.1f} l/s",
             "Pluie la plus défavorable",
             f"{pointe.libelle_duree} · {pointe.hauteur_mm:.1f} mm"]] if pointe else []),
        [0.17 * L, 0.33 * L, 0.20 * L, 0.30 * L], entete=False, taille=8.5,
        fonds={(4, j): BLEU_PALE for j in range(4)} if pointe else None)

    pdf.titre1("1. Bassins versants")
    lignes = synthese_versants(dossier)
    colonnes = len(lignes[0]) - 1
    pdf.tableau(lignes, [0.26 * L] + [(0.74 / colonnes) * L] * colonnes, taille=7.5,
                fonds={(len(lignes) - 1, j): BLEU_PALE for j in range(len(lignes[0]))},
                alignements=["left", "left"] + ["right"] * (colonnes - 1))
    etendus = [(bv.nom, concentration.details(bv)) for bv in s.versants_a_l_exutoire()
               if bv.grand_bassin]
    if etendus:
        pdf.texte(METHODE_GRANDS_BASSINS, 8.5, couleur=GRIS)
        _notations(pdf)
        for nom, lignes_bv in etendus:
            pdf.puce(f"« {nom} » : " + " ; ".join(lignes_bv) + ".", 8.5)

    if pointe is not None:
        pdf.besoin(170)      # le titre et l'encadré ne se séparent pas
        pdf.titre1("2. Débit de pointe maximal à l'exutoire")
        pdf.encadre(texte_pointe_exutoire(pointe), taille=9.5)
        for texte in methode_pointe_exutoire(pointe):
            pdf.texte(texte, 8.5, couleur=GRIS)
        pdf.titre2("Pointe de chaque bassin versant")
        lignes = pointes_versants_sans_ouvrage(dossier)
        pdf.tableau(lignes, [0.26 * L, 0.22 * L, 0.12 * L, 0.16 * L, 0.24 * L], taille=7.5,
                    fonds={(len(lignes) - 1, j): BLEU_PALE for j in range(len(lignes[0]))},
                    alignements=["left", "left", "right", "right", "right"])
        pdf.texte("Q max propre : le plus fort débit que le bassin versant envoie seul, pour "
                  "la pluie la plus défavorable pour lui. Dernière colonne : ce qu'il envoie à "
                  "l'instant de la pointe à l'exutoire ; leur somme est cette pointe.",
                  8.0, couleur=GRIS)
        note = note_pointes_versants(dossier)
        if note:
            pdf.texte(note, 8.0, couleur=GRIS)
        graphique = graphique_pointe_exutoire(dossier)
        if graphique is not None:
            pdf.besoin(230)
            dessiner_graphique(pdf, graphique, 190.0)

    pdf.titre1(f"{3 if pointe else 2}. Débits de pointe selon la durée de pluie")
    pdf.texte("Pour chaque durée, pluie de projet en bloc de hauteur h(D) : un bassin versant "
              "ordinaire envoie Q = h · S_active / D pendant la pluie, un grand bassin versant "
              "son hydrogramme étalé (k, t_c, décalage). L'exutoire reçoit la somme, sans "
              "laminage : les temps de parcours dans les collecteurs sont négligés, sauf "
              "décalage encodé. La ligne surlignée est la pluie la plus défavorable pour "
              "l'exutoire.", 8.5, couleur=GRIS)
    lignes = debits_sans_ouvrage(dossier)
    n = len(lignes[0])
    rang = rang_pointe(lignes)
    pdf.tableau(lignes, [0.16 * L] + [(0.84 / (n - 1)) * L] * (n - 1), taille=7.5,
                fonds={(rang, j): ORANGE_PALE for j in range(n)} if rang else None,
                alignements=["left"] + ["right"] * (n - 1))

    pdf.besoin(300)          # le titre ne reste pas seul en bas de page
    pdf.titre1(f"{4 if pointe else 3}. Hydrogrammes à l'exutoire")
    dessiner_graphique(pdf, graphique_exutoire(dossier), 200.0)
    return pdf


def _composer(dossier: Dossier, sommaire) -> Pdf:
    """Compose le document ; ``sommaire`` liste les (titre, page) à annoncer."""
    p = dossier.projet
    res = dossier.resultat_principal
    pdf = Pdf()
    pdf.sommaire = list(sommaire)
    pdf.pied = (("Réseau de bassins d'orage" if dossier.reseau_multiple else "Bassin d'orage")
                + f" - {p.commune_nom} - T = {p.periode_retour} ans - "
                f"{p.nom_projet or 'projet sans nom'} - {dossier.date}"
                f" - données GTI {rainfall.MILLESIME_GTI}")
    L = pdf.largeur_utile

    # Le rapport suit le **plan** : les rubriques retenues, dans leur ordre.
    # Les rubriques d'ouvrage forment le bloc des chapitres, un par bassin,
    # écrit par le même code qu'un dossier à bassin unique.
    chapitres = dossier.par_ouvrage()
    reseau = dossier.reseau_multiple and len(chapitres) > 1
    plan = dossier.plan
    rang = {"n": 0, "sous": 0}

    def titre(texte: str) -> None:
        rang["n"] += 1
        rang["sous"] = 0
        pdf.titre1(f"{rang['n']}. {texte}")

    def sous_titre(texte: str) -> None:
        rang["sous"] += 1
        pdf.titre2(f"{rang['n']}.{rang['sous']} {texte}")

    def sans_numero(texte: str) -> None:
        """Dans un chapitre d'ouvrage, une sous-section devient un intertitre."""
        pdf.titre2(texte)

    def bloc_des_chapitres() -> None:
        for sous in chapitres:
            pdf.nouvelle_page()
            rang["n"] += 1
            rang["sous"] = 0
            pdf.titre1(f"{rang['n']}. {sous.ouvrage_courant.nom}")
            for rubrique in plan.ouvrage_actives():
                ECRIVAINS_OUVRAGE[rubrique.cle](pdf, sous, L, sous_titre, sans_numero)

    index_chapitres = plan.index_des_chapitres()
    for position, rubrique in enumerate(plan.actives()):
        if rubrique.portee == mod_rapport.PORTEE_OUVRAGE:
            if not reseau:
                # Bassin unique : pas de chapitre, chaque rubrique d'ouvrage est
                # une section du document, à la place que le plan lui donne.
                ECRIVAINS_OUVRAGE[rubrique.cle](pdf, dossier, L, titre, sous_titre)
            elif position == index_chapitres:
                bloc_des_chapitres()
            continue
        if rubrique.libre:
            _rubrique_libre(pdf, rubrique, L, titre)
        elif rubrique.cle in ECRIVAINS_DOCUMENT:
            ECRIVAINS_DOCUMENT[rubrique.cle](pdf, dossier, L, titre, sous_titre, reseau,
                                             chapitres)
    return pdf


def _conclusion(pdf, dossier, L, titre, sous_titre, reseau, chapitres):
    """Conclusion du dossier : le réseau entier, ou le bassin isolé."""
    p = dossier.projet
    res = dossier.resultat_principal
    titre("Conclusion")
    if reseau:
        # La conclusion d'un rapport de réseau porte sur le réseau : résumer le
        # seul ouvrage courant laisserait croire que l'étude s'arrête à lui.
        systeme = dossier.systeme
        encode = sum(f.volume_encode_m3 for f in dossier.fiches)
        pdf.texte(
            f"Pour la commune de {p.commune_nom} et une période de retour de "
            f"{p.periode_retour} ans, le réseau compte "
            f"{len(systeme.bassins_versants)} bassins versants totalisant "
            f"{systeme.aire_ponderee_m2:.0f} m² de surface active, et "
            f"{len(systeme.ouvrages)} bassins d'orage."
        )
        pdf.puce(f"Volume de temporisation minimal cumulé : "
                 f"{reseau_mod.volume_minimal_cumule_texte(dossier.fiches)} "
                 f"(encodé : {encode:.1f} m³).")
        fiches = {f.ouvrage.id: f for f in dossier.fiches}
        for sous in chapitres:
            r = sous.resultat_principal
            pdf.puce(f"{sous.ouvrage_courant.nom} : ouvrage minimal {r.volume_m3:.1f} m³ "
                     f"(pluie critique {r.duree_critique_hm}, vidange {r.temps_vidange_hm}, "
                     f"{'conforme' if r.conforme else 'NON CONFORME'})"
                     f"{etat_ouvrage_encode(fiches.get(sous.ouvrage_courant.id))}.")
            if r.surface_infiltration_min_m2 is not None:
                pdf.texte("    " + sous.phrase_minimum(
                    r.surface_infiltration_min_m2, 1, "m²",
                    "Surface d'infiltration minimale", "l'ajutage"), 8.5, couleur=GRIS)
            if r.debit_ajutage_min_ls is not None:
                pdf.texte("    " + sous.phrase_minimum(
                    r.debit_ajutage_min_ls, 3, "l/s",
                    "Débit d'ajutage minimal", "l'infiltration"), 8.5, couleur=GRIS)
        sim = dossier.simulation_systeme
        if sim is not None:
            pdf.puce(f"Simulation d'ensemble : averse la plus défavorable "
                     f"{sim.hauteur_mm:.1f} mm en {sim.duree_min:.0f} min, "
                     f"débordement total {sim.volume_debordement_m3:.2f} m³, "
                     f"vidange la plus longue {duree_h(sim.temps_vidange_max_h)}.")
        anomalies = systeme.anomalies()
        for anomalie in anomalies:
            pdf.puce(anomalie)
    else:
        pdf.texte(
            f"Pour la commune de {p.commune_nom}, une période de retour de {p.periode_retour} ans et une surface "
            f"active de {p.aire_ponderee_m2:.0f} m², le scénario \"{LIBELLES_SCENARIOS[dossier.scenario_principal]}\" "
            f"conduit à un volume de temporisation de {res.volume_m3:.1f} m³, vidange en {res.temps_vidange_hm}."
        )
        if res.surface_infiltration_min_m2 is not None:
            pdf.puce(dossier.phrase_minimum(res.surface_infiltration_min_m2, 1, "m²",
                                            "Surface d'infiltration minimale", "l'ajutage"))
        if res.debit_ajutage_min_ls is not None:
            pdf.puce(dossier.phrase_minimum(res.debit_ajutage_min_ls, 3, "l/s",
                                            "Débit d'ajutage minimal", "l'infiltration"))
        for phrase in phrases_ouvrage_projete(dossier):
            pdf.puce(phrase)
    if p.remarques:
        pdf.titre2("Remarques")
        pdf.texte(p.remarques)


def _signature(pdf, dossier, L, titre, sous_titre, reseau, chapitres):
    """Cartouche de lieu, de date et de signature."""
    pdf.espace(18)
    pdf.texte("Fait à ............................................., le ................................", 9.5)
    pdf.espace(14)
    pdf.texte("Titre et nom : ............................................................................", 9.5)
    pdf.espace(14)
    pdf.texte("Signature :", 9.5)


def _rubrique_libre(pdf, rubrique, L, titre) -> None:
    """Rubrique composée par l'utilisateur : titre, paragraphes, images."""
    titre(rubrique.libelle)
    for bloc in rubrique.blocs:
        if bloc.est_image:
            octets = bloc.image()
            largeur = max(min(bloc.largeur_cm, 18.0), 1.0) * 28.3465   # cm -> points
            if octets and pdf.image(octets, largeur_pt=largeur):
                if bloc.legende:
                    pdf.texte(bloc.legende, 8.5, italique=True, couleur=GRIS, centre=True)
            else:
                # Ne pas laisser un trou muet : le dossier dit ce qui manque.
                pdf.texte("[image non reprise : PNG ou JPEG attendu, en couleurs ou en niveaux de gris]",
                          8.5, italique=True, couleur=ROUGE)
            continue
        if not bloc.texte.strip():
            continue
        couleur = _couleur_texte(bloc.couleur)
        if bloc.genre == mod_rapport.BLOC_INTERTITRE:
            pdf.titre2(bloc.texte)
            continue
        pdf.texte(bloc.texte, 9.5, gras=bloc.gras, italique=bloc.italique,
                  souligne=bloc.souligne, couleur=couleur)


def _couleur_texte(valeur: str):
    """Couleur « #RRGGBB » du plan, ramenée à celle du PDF ; noir par défaut."""
    valeur = (valeur or "").strip().lstrip("#")
    if len(valeur) != 6:
        return NOIR
    try:
        return rgb(int(valeur[0:2], 16), int(valeur[2:4], 16), int(valeur[4:6], 16))
    except ValueError:
        return NOIR


def _section_versants(pdf, dossier, L, titre, sous_titre, reseau=False, chapitres=()):
    """Données générales du projet et tous les bassins versants.

    Sur un réseau, les contraintes (commune, sécurité sur K, vidange maximale)
    valent pour tout le système : les répéter dans chaque chapitre d'ouvrage
    n'apprendrait rien. Les bassins versants, eux, se lisent d'un bloc.
    """
    # Cette rubrique décrit le projet dans son ensemble : elle n'a de sens
    # que sur un réseau, là où un bassin isolé a sa propre section de données.
    if not reseau:
        return
    p = dossier.projet
    systeme = dossier.systeme
    titre("Données d'entrée du projet")

    sous_titre("Contraintes communes à tout le réseau")
    pdf.tableau(
        [["Paramètre", "Valeur", "Unité"],
         ["Commune", f"{p.commune_nom} ({p.commune_ins})", "-"],
         ["Période de retour", f"{p.periode_retour}", "ans"],
         ["Source des pluies", dossier.source_pluies_datee, "-"],
         ["Coefficient de sécurité appliqué à K", f"{p.coef_securite_infiltration:.1f}", "-"],
         ["Temps de vidange maximum admis", f"{p.temps_vidange_max_h:.0f}", "h"]],
        [0.52 * L, 0.30 * L, 0.18 * L], taille=8.5,
        alignements=["left", "right", "center"],
    )

    sous_titre("Bassins versants")
    lignes: List[Sequence] = [["Bassin versant", "Raccordé à", "Surface [m²]",
                               "C moyen", "Surface active [m²]"]]
    for bv in systeme.bassins_versants:
        aval = systeme.ouvrage(bv.bassin_id)
        lignes.append([bv.nom, aval.nom if aval is not None else (
                           "exutoire (direct)" if bv.bassin_id == "__exutoire__"
                           else "non raccordé"),
                       f"{bv.aire_totale_m2:.0f}", f"{bv.coefficient_moyen:.3f}",
                       f"{bv.aire_ponderee_m2:.1f}"])
    lignes.append(["TOTAL", "", f"{systeme.aire_totale_m2:.0f}",
                   f"{systeme.coefficient_moyen:.3f}", f"{systeme.aire_ponderee_m2:.1f}"])
    pdf.tableau(lignes, [0.28 * L, 0.28 * L, 0.14 * L, 0.12 * L, 0.18 * L], taille=8.5,
                fonds={(len(lignes) - 1, j): BLEU_PALE for j in range(5)},
                alignements=["left", "left", "right", "center", "right"])


def _section_donnees(pdf, dossier, L, titre, sous_titre, reseau=False, chapitres=()):
    """Surfaces, sol et exutoire de l'ouvrage que ce dossier décrit."""
    p = dossier.projet
    res = dossier.resultat_principal
    titre("Données d'entrée")
    versants = dossier.systeme.versants_de(dossier.ouvrage_courant.id) if dossier.systeme else []
    sous_titre("Surfaces raccordées à « " + dossier.ouvrage_courant.nom + " »"
               if dossier.reseau_multiple else "Surfaces incidentes")
    if len(versants) > 1:
        pdf.texte("Ces surfaces se répartissent entre "
                  + ", ".join(f"« {bv.nom} »" for bv in versants) + ".", 8.5, couleur=GRIS)
    lignes: List[Sequence] = [["Type d'occupation du sol", "Coeff. [-]", "Surface [m²]", "Surface pondérée [m²]"]]
    for s in p.surfaces_non_vides():
        lignes.append([s.libelle, f"{s.coefficient:.2f}", f"{s.aire_m2:.0f}", f"{s.aire_ponderee_m2:.1f}"])
    lignes.append(["TOTAL", f"C moyen = {p.coefficient_moyen:.3f}",
                   f"{p.aire_totale_m2:.0f}", f"{p.aire_ponderee_m2:.1f}"])
    pdf.tableau(lignes, [0.50 * L, 0.16 * L, 0.16 * L, 0.18 * L], taille=8.5,
                fonds={(len(lignes) - 1, j): BLEU_PALE for j in range(4)},
                alignements=["left", "center", "right", "right"])
    pdf.texte(f"Surface de référence du projet : {p.surface_reference_m2:.0f} m²", 8.5, couleur=GRIS)
    etendus = grands_bassins(dossier)
    if etendus:
        sous_titre("Bassins versants étendus")
        pdf.texte(METHODE_GRANDS_BASSINS, 8.5, couleur=GRIS)
        _notations(pdf)
        for nom, lignes_bv in etendus:
            pdf.puce(f"« {nom} » : " + " ; ".join(lignes_bv) + ".", 8.5)
        for avis in avertissements_grands_bassins(dossier):
            pdf.puce(avis, 8.5, couleur=ROUGE)

    sous_titre("Sol, exutoire et contraintes")
    pdf.tableau(
        [
            ["Paramètre", "Valeur", "Unité"],
            ["Coefficient d'infiltration K", f"{p.k_infiltration_ms:.2e}", "m/s"],
            ["Coefficient de sécurité appliqué à K", f"{p.coef_securite_infiltration:.1f}", "-"],
            ["Surface d'infiltration du dispositif", f"{p.surface_infiltration_m2:.1f}", "m²"],
            ["Débit d'infiltration Q = 1000 x S x K / coef.", f"{res.debit_infiltration_ls:.3f}", "l/s"],
            ["Débit d'ajutage (orifice calibré)", f"{p.debit_ajutage_ls:.3f}", "l/s"],
            ["Débit de fuite admissible (5 l/s/ha)", f"{p.debit_fuite_admissible_ls:.3f}", "l/s"],
            ["Temps de vidange maximum admis (après la pluie)", f"{p.temps_vidange_max_h:.0f}", "h"],
        ],
        [0.60 * L, 0.22 * L, 0.18 * L], taille=8.5, alignements=["left", "right", "center"],
    )

    # Le bassin amont est une donnée d'entrée : il doit figurer au dossier même
    # si l'ouvrage aval n'est pas encore encodé.
    if p.amont.actif:
        amont = p.amont
        sous_titre("Bassin d'orage amont")
        pdf.texte("Un bassin d'orage situé en amont se déverse dans l'ouvrage étudié. Il "
                  "reçoit la meme pluie de projet sur son propre bassin versant, la tamponne, "
                  "puis la restitue a son débit de fuite - y compris longtemps après l'averse.")
        res_amont = hydro.dimensionner_amont(p)
        lignes_amont = [
            ["Caractéristique", "Valeur", "Unité"],
            ["Surface du bassin versant amont", f"{amont.surface_bv_m2:.0f}", "m²"],
            ["Coefficient de ruissellement moyen", f"{amont.coef_ruissellement:.2f}", "-"],
            ["Surface active amont", f"{amont.aire_ponderee_m2:.0f}", "m²"],
            ["Volume de temporisation amont", f"{amont.volume_temporisation_m3:.1f}", "m³"],
            ["Volume minimal pour éviter son débordement", f"{res_amont.volume_m3:.1f}", "m³"],
            ["Surface de dispersion amont", f"{amont.surface_dispersion_m2:.1f}", "m²"],
            ["Vitesse d'infiltration amont", f"{amont.k_infiltration_ms:.2e}", "m/s"],
            ["Débit d'ajutage amont", f"{amont.debit_ajutage_ls:.3f}", "l/s"],
            ["Débit restitué vers l'ouvrage aval", f"{res_amont.debit_sortant_ls:.3f}", "l/s"],
        ]
        pdf.tableau(lignes_amont, [0.60 * L, 0.22 * L, 0.18 * L], taille=8.5,
                    alignements=["left", "right", "center"])
        if amont.volume_temporisation_m3 + 1e-6 < res_amont.volume_m3:
            pdf.puce("Le bassin amont est sous-dimensionné : son trop-plein arrive sans "
                     "laminage dans l'ouvrage aval.")
        if amont.inclure_bv_dans_ajutage:
            pdf.puce(f"Surface du bassin versant amont comptée dans la surface raccordée : "
                     f"{p.aire_raccordee_m2:.0f} m², débit de fuite admissible "
                     f"{p.debit_fuite_admissible_ls:.3f} l/s.")


def _section_pluie(pdf, dossier, L, titre, sous_titre, reseau=False, chapitres=()):
    """Pluie de projet : commune à tout le réseau, écrite une seule fois."""
    p = dossier.projet
    res = dossier.resultat_principal
    titre("Pluie de projet")
    if rainfall.a_donnees_montana(p.commune_ins) and p.source_pluie == rainfall.SOURCE_MONTANA:
        a1, b1, a2, b2, a3, b3 = rainfall.montana_coeffs(p.commune_ins, p.periode_retour)
        pdf.texte("Formule de Montana : i [mm/h] = a x t[min] ^ (-b)", 9.0)
        pdf.tableau(
            [["Plage de durée", "a", "b"],
             ["t < 25 min", f"{a1:.1f}", f"{b1:.4f}"],
             ["25 min <= t <= 6000 min", f"{a2:.1f}", f"{b2:.4f}"],
             ["t > 6000 min", f"{a3:.1f}", f"{b3:.4f}"]],
            [0.50 * L, 0.25 * L, 0.25 * L], taille=8.5, alignements=["left", "right", "right"],
        )
    else:
        pdf.texte("Hauteurs de pluie issues des tables QDF du GTI (interpolation logarithmique).", 9.0)
    pdf.puce(f"Pluie critique : {res.hauteur_pluie_mm:.1f} mm en {res.duree_critique_hm} "
             f"(intensité {res.intensite_mmh:.1f} mm/h, soit {res.intensite_ls_ha:.1f} l/s/ha).")
    pdf.puce(f"Débit ruisselé de pointe : {res.debit_entrant_ls:.1f} l/s pour une surface active de "
             f"{p.aire_ponderee_m2:.0f} m².")

def _section_scenarios(pdf, dossier, L, titre, sous_titre):
    """Comparaison des scénarios, pour un ouvrage."""
    p = dossier.projet
    res = dossier.resultat_principal
    titre("Comparaison des scénarios")
    pdf.texte("V(t) = h(t) x S_pondérée / 1000 - Q_sortie x t x 60 / 1000 ; le volume retenu est le "
              "maximum sur l'ensemble des durées de pluie.", 8.5, couleur=GRIS)
    synth = synthese_scenarios(dossier)
    fonds: Dict[Tuple[int, int], object] = {}
    for i, s in enumerate(ORDRE_SCENARIOS, start=1):
        if s == dossier.scenario_principal:
            fonds.update({(i, j): BLEU_PALE for j in range(len(synth[0]))})
        elif not dossier.resultats[s].conforme:
            fonds.update({(i, j): ROUGE_PALE for j in range(len(synth[0]))})
    colonnes = len(synth[0]) - 1
    pdf.tableau(synth, [0.26 * L] + [(0.74 / colonnes) * L] * colonnes, taille=7.0, fonds=fonds,
                alignements=["left"] + ["center"] * colonnes)
    dessiner_graphique(pdf, dossier.graphique_dimensionnement(), 170)

    if res.alertes or res.messages:
        sous_titre("Observations")
        for a in res.alertes:
            pdf.puce(a, couleur=rgb(180, 83, 9))
        for m in res.messages:
            pdf.puce(m, couleur=GRIS)



def _section_verification(pdf, dossier, L, titre, sous_titre):
    """Vérification de l'ouvrage encodé : caractéristiques et simulation."""
    if not dossier.simulation:
        return
    p = dossier.projet
    sim = dossier.simulation
    b = p.bassin
    pdf.nouvelle_page()
    titre("Vérification de l'ouvrage encodé")
    pdf.tableau(
        [["Caractéristique", "Valeur", "Unité"],
         ["Volume tampon total (sous l'ajutage + au-dessus)",
          f"{b.volume_total_m3:.1f}", "m³"],
         ["    dont sous l'axe de l'ajutage", f"{b.volume_sous_ajutage_m3:.1f}", "m³"],
         ["    dont au-dessus de l'axe de l'ajutage", f"{b.volume_tampon_m3:.1f}", "m³"],
         ["Surface de dispersion (fond du bassin)", f"{b.surface_dispersion_m2:.1f}", "m²"],
         ["Débit d'infiltration", f"{sim.q_infiltration_ls:.3f}", "l/s"],
         ["Débit d'ajutage", f"{sim.q_ajutage_ls:.3f}", "l/s"]],
        [0.60 * L, 0.22 * L, 0.18 * L], taille=8.5, alignements=["left", "right", "center"],
    )
    amont = p.amont
    if amont.actif:
        sous_titre("Apport du bassin d'orage amont")
        pdf.tableau(
            [["Grandeur", "Valeur", "Unité"],
             ["Volume restitué a l'ouvrage aval", f"{sim.volume_amont_m3:.1f}", "m³"],
             ["Débit de pointe restitué", f"{sim.q_amont_max_ls:.3f}", "l/s"],
             ["Fin du déversement amont", f"{sim.t_fin_apport_amont_min:.0f}", "min"],
             ["Débit restitué après la fin de l'averse",
              f"{sim.q_amont_apres_pluie_ls:.3f}", "l/s"]],
            [0.60 * L, 0.22 * L, 0.18 * L], taille=8.5,
            alignements=["left", "right", "center"],
        )
        pdf.puce(sim.commentaire_amont)
    sous_titre("Événement critique simulé")
    pdf.tableau(
        [["Grandeur", "Valeur", "Grandeur", "Valeur"],
         ["Durée de pluie", f"{sim.duree_pluie_min:.0f} min", "Volume stocké maximum", f"{sim.volume_max_m3:.1f} m³"],
         ["Hauteur de pluie", f"{sim.hauteur_pluie_mm:.1f} mm", "Taux de remplissage", f"{sim.taux_remplissage_texte} %"],
         ["Volume ruisselé", f"{sim.volume_ruissele_m3:.1f} m³", "Volume débordé", f"{sim.volume_debordement_m3:.2f} m³"],
         ["Temps de vidange", duree_h(sim.temps_vidange_h), "Statut", sim.statut]],
        [0.27 * L, 0.23 * L, 0.27 * L, 0.23 * L], taille=8.5,
        fonds={(4, 3): _COULEURS_STATUT.get(sim.statut, GRIS_CLAIR)},
    )
    if sim.note_volume_mort:
        pdf.texte(sim.note_volume_mort, 8.5, couleur=GRIS)
    g = dossier.graphique_simulation()
    if g:
        dessiner_graphique(pdf, g, 165)
    gd = dossier.graphique_debits()
    if gd:
        dessiner_graphique(pdf, gd, 140)



def _section_qdf(pdf, dossier, L, titre, sous_titre):
    """Table des pluies absorbées sans débordement."""
    if not dossier.table:
        return
    table = dossier.table
    pdf.nouvelle_page()
    titre("Pluies absorbées sans débordement")
    pdf.texte(f"{dossier.titre_table_volumes}. Volume requis [m³] par pluie. Vert : absorbe "
              "par l'ouvrage - orange : limite (plus de 95 % de la capacité) - rouge : "
              "débordement.", 8.5, couleur=GRIS)
    entete = ["Durée"] + [f"{rp} ans" for rp in table.periodes_retour]
    lignes = [entete]
    fonds = {}
    for i in range(len(table.durees_min)):
        ligne = [rainfall.QDF_DURATION_LABELS[i]]
        for j in range(len(table.periodes_retour)):
            c = table.cellules[i][j]
            ligne.append(f"{c.volume_requis_m3:.1f}")
            fonds[(i + 1, j + 1)] = _COULEURS_STATUT.get(c.statut, GRIS_CLAIR)
        lignes.append(ligne)
    largeur_col = (L - 0.10 * L) / len(table.periodes_retour)
    pdf.tableau(lignes, [0.10 * L] + [largeur_col] * len(table.periodes_retour), taille=7.0,
                fonds=fonds, alignements=["left"] + ["center"] * len(table.periodes_retour))
    rp_max = table.periode_retour_max_acceptee()
    pdf.encadre(
        f"Période de retour maximale absorbée sans débordement : {rp_max} ans" if rp_max
        else "Le bassin déborde déjà pour la pluie de récurrence 2 ans.",
        fond=VERT_PALE if rp_max else ROUGE_PALE,
    )



def _section_ajutage(pdf, dossier, L, titre, sous_titre):
    """Dimensionnement de l'orifice calibré."""
    if not dossier.orifice:
        return
    o = dossier.orifice
    titre("Dimensionnement de l'ajutage")
    pdf.texte("Orifice en paroi mince - formule de Torricelli : Q = Cd x A x racine(2 g h).", 9.0)
    pdf.tableau(
        [["Grandeur", "Valeur", "Unité"],
         ["Débit d'ajutage visé", f"{o.debit_ls:.3f}", "l/s"],
         ["Charge h (axe de l'orifice -> trop-plein)", f"{o.charge_m:.2f}", "m"],
         ["Coefficient de débit Cd", f"{o.coef_debit:.2f}", "-"],
         ["Section requise", f"{o.section_cm2:.2f}", "cm²"],
         ["Diamètre requis", f"{o.diametre_mm:.1f}", "mm"],
         ["Vitesse dans l'orifice", f"{o.vitesse_ms:.2f}", "m/s"],
         ["Diamètre commercial retenu",
          "-" if o.diametre_commercial_mm is None else f"{o.diametre_commercial_mm:.0f}", "mm"],
         ["Débit réel du diamètre retenu",
          "-" if o.debit_commercial_ls is None else f"{o.debit_commercial_ls:.3f}", "l/s"]],
        [0.60 * L, 0.22 * L, 0.18 * L], taille=8.5, alignements=["left", "right", "center"],
        fonds={(5, 1): BLEU_PALE, (8, 1): VERT_PALE},
    )
    if o.depasse_le_debit_vise:
        # Le diamètre proposé par l'application reste toujours sous le débit de
        # fuite ; un diamètre retenu à la main peut le dépasser. Le dossier le
        # dit : c'est ce débit-là qui sera constaté à la réception.
        pdf.texte(f"Le diamètre retenu laisse passer {o.debit_commercial_ls:.3f} l/s, soit plus "
                  f"que le débit de fuite visé de {o.debit_ls:.3f} l/s. À justifier auprès du "
                  f"gestionnaire, ou à ramener au diamètre immédiatement inférieur.",
                  9.0, couleur=ROUGE)
    go = dossier.graphique_orifice()
    if go:
        dessiner_graphique(pdf, go, 130)



def _section_reseau_plan(pdf, dossier, L, titre, sous_titre, reseau, chapitres):
    """Synthèse du réseau : elle n'a de sens que s'il y a un réseau."""
    if reseau:
        section_reseau(pdf, dossier, L, titre, sous_titre)


def _entete_bureau(pdf, dossier, L) -> None:
    """Logo et coordonnées du bureau d'études, en tête du dossier.

    Le logo se pose à gauche, borné en hauteur ; le nom et les coordonnées
    s'alignent à droite, sur la même bande. Sans réglage, rien n'est écrit et
    le dossier commence comme avant.
    """
    from . import images as mod_images

    lignes = dossier.lignes_bureau()
    logo = dossier.logo_bureau()
    decrit = mod_images.lire(logo) if logo else None
    if not lignes and decrit is None:
        return
    haut = pdf.y
    hauteur_logo = 0.0
    if decrit is not None:
        hauteur_logo = 44.0
        largeur = min(hauteur_logo * decrit.largeur / max(decrit.hauteur, 1), 0.42 * L)
        pdf.y = haut
        if pdf.image(logo, largeur_pt=largeur, centre=False, apres=0.0):
            hauteur_logo = pdf.y - haut
        else:
            hauteur_logo = 0.0
    y = haut + 9
    for i, ligne in enumerate(lignes[:6]):
        gras = (i == 0)
        taille = 9.5 if gras else 8.0
        largeur = largeur_texte(ligne, taille, gras)
        pdf._texte_brut(pdf.marge + L - largeur, y, ligne, taille,
                        NOIR if gras else GRIS, gras)
        y += taille * 1.35
    bas = max(haut + hauteur_logo, y - 4)
    pdf.ligne(pdf.marge, bas + 5, pdf.marge + L, bas + 5, GRIS_CLAIR, 0.8)
    pdf.y = bas + 14


def _sommaire(pdf, dossier, L, titre, sous_titre, reseau, chapitres):
    """Table des matières : chaque titre de premier niveau et sa page."""
    if not pdf.sommaire:
        return
    pdf.titre2("Sommaire")
    for texte, page in pdf.sommaire:
        pdf.besoin(15)
        numero, _, libelle = texte.partition(". ")
        if not libelle:
            numero, libelle = "", texte
        y = pdf.y + 9.5
        # Le numéro et le libellé sont deux chaînes distinctes : relu ligne à
        # ligne, le sommaire ne se confond pas avec les titres qu'il annonce.
        if numero:
            pdf._texte_brut(pdf.marge + 4, y, numero + ".", 9.5, BLEU, True, convertir=False)
        pdf._texte_brut(pdf.marge + 26, y, libelle, 9.5, NOIR, convertir=False)
        folio = str(page)
        fin = pdf.marge + L - largeur_texte(folio, 9.5)
        pdf._texte_brut(fin, y, folio, 9.5, NOIR, convertir=False)
        debut = pdf.marge + 26 + largeur_texte(libelle, 9.5) + 6
        if fin - 6 > debut:
            pdf.ligne(debut, y - 1, fin - 6, y - 1, GRIS, 0.5, pointilles=True)
        pdf.y += 15
    pdf.y += 6


def _section_comparaison(pdf, dossier, L, titre, sous_titre):
    """Le même ouvrage sous d'autres périodes de retour."""
    lignes = dossier.comparaison_periodes()
    if not lignes:
        return
    titre("Comparaison des périodes de retour")
    pdf.texte("Le réseau est recalculé pour chaque période de retour, toutes choses égales "
              "par ailleurs : même sol, mêmes surfaces, mêmes débits de sortie.", 8.5,
              couleur=GRIS)
    encode = lignes[0].volume_encode_m3
    tableau = [["Période de retour", "Volume minimal [m³]", "Pluie critique",
                "Vidange", "Ouvrage encodé"]]
    fonds = {}
    for i, ligne in enumerate(lignes, start=1):
        if ligne.tient is None:
            verdict = "non encodé"
        else:
            verdict = "suffit" if ligne.tient else "insuffisant"
        tableau.append([
            f"{ligne.periode_retour} ans" + (" (projet)" if ligne.de_projet else ""),
            f"{ligne.volume_m3:.1f}", ligne.duree_critique_hm, ligne.temps_vidange_hm, verdict])
        if ligne.de_projet:
            fonds.update({(i, j): BLEU_PALE for j in range(5)})
        if ligne.tient is not None:
            fonds[(i, 4)] = VERT_PALE if ligne.tient else ROUGE_PALE
    pdf.tableau(tableau, [0.26 * L, 0.20 * L, 0.18 * L, 0.16 * L, 0.20 * L], taille=8.5,
                fonds=fonds, alignements=["left", "right", "center", "center", "center"])
    if encode > 0:
        pdf.texte(f"Volume encodé de l'ouvrage : {encode:.1f} m³.", 8.5, couleur=GRIS)


def _identification(pdf, dossier, L, titre, sous_titre, reseau, chapitres):
    """Titre du document, tableau d'identification et bandeau de résultat."""
    p = dossier.projet
    res = dossier.resultat_principal
    _entete_bureau(pdf, dossier, L)
    pdf.titre("Dimensionnement d'un bassin d'orage" if not dossier.reseau_multiple
              else "Dimensionnement d'un réseau de bassins d'orage", 18)
    pdf.texte("Méthode rationnelle - pluies statistiques du GTI (Région wallonne)", 9.5,
              italique=True, couleur=GRIS, apres=10)
    pdf.tableau(
        [
            ["Projet", p.nom_projet or "-", "Commune", f"{p.commune_nom} ({p.commune_ins})"],
            ["Localisation", p.localisation or "-", "Période de retour", f"{p.periode_retour} ans"],
            ["Auteur", p.auteur or "-", "Source des pluies", dossier.source_pluies_datee],
            ["Date", dossier.date] + dossier.derniere_ligne_identification,
        ],
        [0.16 * L, 0.31 * L, 0.20 * L, 0.33 * L],
        entete=False,
        taille=8.5,
        fonds={(i, 0): BLEU_PALE for i in range(5)} | {(i, 2): BLEU_PALE for i in range(5)},
    )
    if dossier.reseau_multiple and dossier.fiches:
        encode_total = sum(f.volume_encode_m3 for f in dossier.fiches)
        plus_longue = max(dossier.fiches, key=lambda f: f.resultat.temps_vidange_h)
        conforme = all(f.resultat.conforme for f in dossier.fiches)
        pdf.encadre(
            f"Volume minimal cumulé : {reseau_mod.volume_minimal_cumule_texte(dossier.fiches)}"
            "    |    "
            f"Volume encodé : {encode_total:.1f} m³    |    "
            f"Vidange la plus longue des ouvrages minimaux : {plus_longue.resultat.temps_vidange_hm}",
            fond=BLEU_PALE if conforme else ROUGE_PALE,
        )
    else:
        pdf.encadre(
            f"Volume minimal (dimensionnement) : {res.volume_m3:.1f} m³    |    "
            f"Durée de pluie critique : {res.duree_critique_hm}    |    "
            f"{res.libelle_vidange} de l'ouvrage minimal : {res.temps_vidange_hm}",
            fond=BLEU_PALE if res.conforme else ROUGE_PALE,
        )


#: Quelle fonction écrit quelle rubrique d'origine.
ECRIVAINS_DOCUMENT = {
    "identification": _identification,
    "sommaire": _sommaire,
    "versants": _section_versants,
    "reseau": _section_reseau_plan,
    "pluie": _section_pluie,
    "conclusion": _conclusion,
    "signature": _signature,
}

ECRIVAINS_OUVRAGE = {
    "donnees": _section_donnees,
    "scenarios": _section_scenarios,
    "comparaison": _section_comparaison,
    "verification": _section_verification,
    "qdf": _section_qdf,
    "ajutage": _section_ajutage,
}
