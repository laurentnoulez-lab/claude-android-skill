"""Schéma du réseau : description commune à l'écran, au PDF et aux rapports.

Le schéma se lit de gauche à droite, de l'amont vers l'exutoire. Chaque bassin
d'orage occupe une **colonne** déterminée par sa distance à l'exutoire, si bien
qu'un raccordement relie toujours deux colonnes voisines.

Les bassins versants se posent **au-dessus** de l'ouvrage qu'ils alimentent, et
non à côté : les flèches qui les relient sont alors verticales, celles du réseau
horizontales, et les unes ne peuvent plus traverser les autres. C'est ce qui
garantit qu'aucune étiquette n'en recouvre une autre, quelle que soit la taille
du réseau.

.. code::

    colonne 0            colonne 1
    ┌────────┐┌────────┐
    │ BV nord││ BV sud │
    └───┬────┘└────┬───┘
        └────┬─────┘
    ┌────────▼──────┐   ┌───────────┐
    │ BO amont      │──►│  BO aval  │──► exutoire
    └───────────────┘   └───────────┘

Ce module ne dessine rien : il calcule des boîtes, des flèches et leurs
positions. Le PDF les trace au vecteur, l'interface les rend en contrôles Flet,
et les rapports Word et Excel en tirent un arbre indenté.
"""

from __future__ import annotations

from dataclasses import dataclass, field
from typing import Dict, List, Optional, Tuple

from ..core.hydro import formater_duree
from ..formats import duree_h, fr

#: Genres de boîte, pour le style.
VERSANT = "versant"
OUVRAGE = "ouvrage"
EXUTOIRE = "exutoire"

#: Géométrie nominale (unités arbitraires, mises à l'échelle au tracé).
LARGEUR_BOITE = 172.0
LARGEUR_VERSANT = 140.0
#: Hauteur réservée par ligne et pour le titre. Généreuse à dessein : la boîte
#: a une hauteur fixe, et Flet rend ses textes un peu plus haut que leur corps
#: — la dernière ligne passait sous la bordure du bas.
HAUTEUR_LIGNE = 13.5
HAUTEUR_TITRE = 22.0
MARGE_BOITE = 9.0
ESPACE_COLONNE = 66.0
ESPACE_LIGNE = 20.0
ESPACE_VERSANT = 8.0
#: Hauteur de la bande laissée entre les bassins versants et leur ouvrage :
#: c'est là que passent les flèches verticales qui les relient.
BANDE_VERSANTS = 26.0

#: Au-delà, une ligne de boîte serait tronquée à l'affichage : mieux vaut la
#: couper à la source que laisser un texte déborder sur son voisin.
CARACTERES_MAX = 33


@dataclass
class Boite:
    """Un rectangle du schéma : bassin versant, bassin d'orage ou exutoire."""

    cle: str
    genre: str
    titre: str
    lignes: List[str] = field(default_factory=list)
    statut: str = "OK"
    colonne: int = 0
    x: float = 0.0
    y: float = 0.0
    largeur: float = LARGEUR_BOITE
    hauteur: float = 0.0

    @property
    def milieu_y(self) -> float:
        return self.y + self.hauteur / 2.0

    @property
    def droite(self) -> float:
        return self.x + self.largeur

    @property
    def bas(self) -> float:
        return self.y + self.hauteur


@dataclass
class Fleche:
    """Un raccordement, tracé d'une boîte à l'autre."""

    depuis: str
    vers: str
    points: List[Tuple[float, float]] = field(default_factory=list)
    libelle: str = ""
    pointille: bool = False


@dataclass
class Schema:
    titre: str = ""
    sous_titre: str = ""
    boites: List[Boite] = field(default_factory=list)
    fleches: List[Fleche] = field(default_factory=list)
    notes: List[str] = field(default_factory=list)
    largeur: float = 0.0
    hauteur: float = 0.0

    def colonnes(self) -> List[List[Boite]]:
        """Boîtes regroupées par colonne, de l'amont vers l'exutoire."""
        if not self.boites:
            return []
        n = max(b.colonne for b in self.boites) + 1
        groupes: List[List[Boite]] = [[] for _ in range(n)]
        for b in self.boites:
            groupes[b.colonne].append(b)
        return groupes

    def boite(self, cle: str) -> Optional[Boite]:
        for b in self.boites:
            if b.cle == cle:
                return b
        return None

    def ouvrages(self) -> List[Boite]:
        return [b for b in self.boites if b.genre == OUVRAGE]


def _hauteur(nb_lignes: int) -> float:
    return HAUTEUR_TITRE + nb_lignes * HAUTEUR_LIGNE + 2 * MARGE_BOITE


def rangs(systeme) -> Dict[str, int]:
    """Distance de chaque ouvrage à son exutoire (0 = rejet au milieu naturel).

    C'est ce rang qui garantit qu'un raccordement ne saute jamais de colonne :
    un ouvrage est toujours exactement un rang plus haut que celui qui le reçoit.
    """
    valeurs: Dict[str, int] = {}

    def calculer(identifiant: str, vus: Tuple[str, ...] = ()) -> int:
        if identifiant in valeurs:
            return valeurs[identifiant]
        if identifiant in vus:      # boucle : coupée, elle est signalée ailleurs
            return 0
        aval = systeme.aval(identifiant)
        rang = 0 if aval is None else 1 + calculer(aval.id, vus + (identifiant,))
        valeurs[identifiant] = rang
        return rang

    for o in systeme.ouvrages:
        calculer(o.id)
    return valeurs


def construire(systeme, fiches=None, simulation_systeme=None, mode=None) -> Schema:
    """Construit le schéma du réseau, données de chaque ouvrage comprises."""
    par_id = {f.ouvrage.id: f for f in (fiches or [])}
    distances = rangs(systeme)
    maxi = max(distances.values(), default=0)

    schema = Schema(
        titre="Schéma du réseau",
        sous_titre=(f"{systeme.commune_nom} · pluie de projet T = {systeme.periode_retour} ans · "
                    f"vidange maximale admise {systeme.temps_vidange_max_h:.0f} h"),
    )

    # Une colonne par rang, l'amont à gauche ; l'exutoire occupe la dernière.
    colonnes: Dict[int, List[Boite]] = {}
    for o in systeme.ouvrages:
        colonne = maxi - distances.get(o.id, 0)
        fiche = par_id.get(o.id)
        lignes = _lignes_ouvrage(systeme, o, fiche, simulation_systeme, mode)
        statut = fiche.statut if fiche else "OK"
        if mode == "dimensionnement" and not o.existant and fiche is not None:
            # L'ouvrage minimal est plein par définition : « limite » serait un
            # faux signal. Seul compte qu'il soit défini.
            statut = "OK" if fiche.minimum_defini else "NON CONFORME"
        boite = Boite(cle=o.id, genre=OUVRAGE, titre=o.nom, lignes=lignes,
                      statut=statut, colonne=colonne,
                      hauteur=_hauteur(len(lignes)))
        colonnes.setdefault(colonne, []).append(boite)

    exutoire = Boite(cle="__exutoire__", genre=EXUTOIRE, titre="Exutoire",
                     lignes=["milieu naturel"], colonne=maxi + 1,
                     largeur=LARGEUR_VERSANT, hauteur=_hauteur(1))
    colonnes.setdefault(maxi + 1, []).append(exutoire)

    # Les bassins versants se rangent dans la colonne à gauche de leur ouvrage ;
    # la colonne -1 accueille ceux des ouvrages de tête.
    versants_par_ouvrage: Dict[str, List[Boite]] = {}
    for bv in systeme.bassins_versants:
        cible = systeme.ouvrage(bv.bassin_id)
        lignes = [
            # Même écriture qu'ailleurs (« 2000 m² », pas « 2 000 m² »).
            fr(f"{bv.aire_totale_m2:.0f} m²"),
            fr(f"C moyen {bv.coefficient_moyen:.2f}"),
            fr(f"{bv.aire_ponderee_m2:.0f} m² actifs"),
        ]
        lignes = [_couper(ligne) for ligne in lignes]
        boite = Boite(cle=f"bv:{bv.id}", genre=VERSANT, titre=bv.nom, lignes=lignes,
                      largeur=LARGEUR_VERSANT, hauteur=_hauteur(len(lignes)),
                      statut="OK" if (cible is not None or bv.bassin_id == "__exutoire__")
                      else "DEBORDEMENT")
        versants_par_ouvrage.setdefault(bv.bassin_id, []).append(boite)

    schema.boites = _placer(colonnes, versants_par_ouvrage, schema)
    schema.fleches = _relier(systeme, schema)
    schema.notes = _notes(systeme, fiches, simulation_systeme, mode)
    return schema


def _lignes_ouvrage(systeme, ouvrage, fiche, simulation_systeme, mode=None) -> List[str]:
    """Les chiffres qui comptent pour cet ouvrage, en quelques lignes.

    ``mode`` (version 4) : « dimensionnement » ne montre que l'ouvrage minimal
    (ou l'ouvrage existant figé), « simulation » que l'ouvrage encodé."""
    etude = ouvrage.etude
    bassin = etude.bassin
    if mode == "dimensionnement" and not ouvrage.existant:
        lignes = []
        if fiche is not None and fiche.minimum_defini:
            lignes.append(fr(f"minimal {fiche.volume_minimal_m3:.1f} m³"))
            lignes.append(fr(f"(pluie {fiche.resultat.duree_critique_hm} · "
                             f"{fiche.resultat.hauteur_pluie_mm:.1f} mm)"))
            lignes.append(fr(f"vidange {fiche.resultat.temps_vidange_hm}"))
        else:
            lignes.append("minimal : sans objet")
        lignes.append(fr(f"Q ajutage {bassin.debit_ajutage_ls:.2f} l/s"))
        q_inf = ouvrage.debit_infiltration_ls()
        if q_inf > 0:
            lignes.append(fr(f"Q infiltration {q_inf:.2f} l/s"))
        if bassin.volume_sous_ajutage_m3 > 0:
            lignes.append(fr(f"dont {bassin.volume_sous_ajutage_m3:.1f} m³ sous l'axe"))
        return [_couper(ligne) for ligne in lignes]
    lignes = [fr(("figé · " if mode == "dimensionnement" else "")
                 + f"Volume {bassin.volume_total_m3:.1f} m³")]
    if fiche is not None and mode is not None:
        if fiche.simulation is not None:
            requis = (fiche.volume_requis_ouvrage_m3 if mode == "simulation"
                      else (fiche.volume_requis_projete_m3 if fiche.minimum_defini else None))
            if requis is not None:
                lignes.append(fr(f"requis {requis:.1f} m³ "
                                 f"({formater_duree(fiche.simulation.duree_pluie_min)})"))
            lignes.append(fr(f"vidange {fiche.simulation.temps_vidange_h_texte}"))
            if fiche.simulation.debordement:
                lignes.append(fr(f"déborde de {fiche.simulation.volume_debordement_m3:.1f} m³"))
    elif fiche is not None:
        # D'abord l'ouvrage projeté (la couleur de la boîte est son statut),
        # puis le dimensionnement qui sert de référence : « minimum », pluie
        # critique et hauteur sont ceux de l'ouvrage minimal du scénario.
        # Chaque pluie critique est accolée au volume qu'elle détermine : sous
        # « requis », une ligne « pluie critique » isolée passait pour celle de
        # l'ouvrage projeté alors qu'elle était celle de l'ouvrage minimal.
        if fiche.projete_differe:
            sim = fiche.simulation
            lignes.append(fr(f"requis {fiche.volume_requis_projete_m3:.1f} m³"
                             + (f" ({formater_duree(sim.duree_pluie_min)})"
                                if sim is not None else "")))
        if fiche.simulation is not None:
            lignes.append(fr(f"vidange {fiche.simulation.temps_vidange_h_texte}"))
        lignes.append(fr(f"minimum {fiche.volume_minimal_m3:.1f} m³") if fiche.minimum_defini
                      else "minimum : sans objet (aucune vidange)")
        if fiche.resultat.duree_critique_min:
            lignes.append(fr(f"(pluie {fiche.resultat.duree_critique_hm} · "
                             f"{fiche.resultat.hauteur_pluie_mm:.1f} mm)"))
        if fiche.simulation is None:
            lignes.append(fr(f"vidange {fiche.resultat.temps_vidange_hm}"))
    lignes.append(fr(f"Q ajutage {bassin.debit_ajutage_ls:.2f} l/s"))
    q_inf = ouvrage.debit_infiltration_ls()
    if q_inf > 0:
        lignes.append(fr(f"Q infiltration {q_inf:.2f} l/s"))
    if bassin.volume_sous_ajutage_m3 > 0:
        lignes.append(fr(f"dont {bassin.volume_sous_ajutage_m3:.1f} m³ sous l'axe"))
    if simulation_systeme is not None:
        res = simulation_systeme.resultat(ouvrage.id)
        if res is not None and res.debordement:
            lignes.append(fr(f"déborde de {res.volume_debordement_m3:.1f} m³"))
    # Une même ligne ne s'écrit qu'une fois : sous sa propre averse et sous celle
    # du système, un ouvrage figé débordait deux fois du même volume.
    vues: set = set()
    lignes = [l for l in lignes if not (l in vues or vues.add(l))]
    return [_couper(ligne) for ligne in lignes]


def _couper(texte: str) -> str:
    """Tronque une ligne trop longue plutôt que de la laisser déborder."""
    return texte if len(texte) <= CARACTERES_MAX else texte[:CARACTERES_MAX - 1] + "…"


def _placer(colonnes, versants_par_ouvrage, schema: Schema) -> List[Boite]:
    """Donne à chaque boîte sa place, sans recouvrement possible.

    Chaque ouvrage forme une **cellule** : ses bassins versants côte à côte au-
    dessus, lui en dessous, et entre les deux une bande vide où passent les
    flèches verticales. Les cellules d'une même colonne s'empilent, les colonnes
    se suivent de gauche à droite. Une flèche du réseau ne circule alors que
    dans l'espace entre deux colonnes, qui ne contient rien.
    """
    boites: List[Boite] = []
    indices = sorted(colonnes)

    def largeur_cellule(boite: Boite) -> float:
        versants = versants_par_ouvrage.get(boite.cle, [])
        if not versants:
            return boite.largeur
        rangee = (sum(v.largeur for v in versants)
                  + ESPACE_VERSANT * (len(versants) - 1))
        return max(boite.largeur, rangee)

    largeurs = {c: max((largeur_cellule(b) for b in colonnes[c]), default=LARGEUR_BOITE)
                for c in indices}
    x_colonne: Dict[int, float] = {}
    x = 0.0
    for colonne in indices:
        x_colonne[colonne] = x
        x += largeurs[colonne] + ESPACE_COLONNE
    largeur_totale = max(x - ESPACE_COLONNE, 0.0)

    hauteur_totale = 0.0
    for colonne in indices:
        y = 0.0
        for boite in colonnes[colonne]:
            versants = versants_par_ouvrage.get(boite.cle, [])
            hauteur_versants = max((v.hauteur for v in versants), default=0.0)
            decalage = (hauteur_versants + BANDE_VERSANTS) if versants else 0.0
            cellule = largeurs[colonne]
            # Bassins versants côte à côte, centrés sur la cellule.
            rangee = (sum(v.largeur for v in versants)
                      + ESPACE_VERSANT * max(len(versants) - 1, 0))
            x_versant = x_colonne[colonne] + (cellule - rangee) / 2.0
            for versant in versants:
                versant.colonne = colonne
                versant.x = x_versant
                versant.y = y
                x_versant += versant.largeur + ESPACE_VERSANT
                boites.append(versant)
            boite.x = x_colonne[colonne] + (cellule - boite.largeur) / 2.0
            boite.y = y + decalage
            boites.append(boite)
            y += decalage + boite.hauteur + ESPACE_LIGNE
        hauteur_totale = max(hauteur_totale, y - ESPACE_LIGNE)

    # Les bassins versants qui ne mènent nulle part se rangent au bout, sous le
    # réseau : ils sont signalés plutôt que passés sous silence.
    connus = {b.cle for b in boites}
    orphelins = [b for cle, groupe in versants_par_ouvrage.items() if cle not in connus
                 for b in groupe]
    if orphelins:
        x = 0.0
        y = hauteur_totale + ESPACE_LIGNE
        hauteur = 0.0
        for versant in orphelins:
            versant.x = x
            versant.y = y
            versant.colonne = 0
            boites.append(versant)
            x += versant.largeur + ESPACE_VERSANT
            hauteur = max(hauteur, versant.hauteur)
        hauteur_totale = y + hauteur
        largeur_totale = max(largeur_totale, x - ESPACE_VERSANT)

    schema.largeur = largeur_totale
    schema.hauteur = hauteur_totale
    return boites


def _relier(systeme, schema: Schema) -> List[Fleche]:
    """Trace les raccordements : bassins versants (verticaux), réseau (horizontaux).

    Deux flèches du réseau qui aboutissent au même ouvrage empruntent des
    couloirs verticaux distincts : sans cela elles se superposeraient sur toute
    la hauteur qu'elles partagent, et on ne saurait plus laquelle vient d'où.
    """
    fleches: List[Fleche] = []

    for o in systeme.ouvrages:
        arrivee = schema.boite(o.id)
        versants = systeme.versants_de(o.id)
        if arrivee is None:
            continue
        for rang, bv in enumerate(versants):
            depart = schema.boite(f"bv:{bv.id}")
            if depart is None:
                continue
            # Descente verticale, avec un coude si le versant n'est pas à
            # l'aplomb. Chaque versant arrive en un point distinct du bord
            # supérieur : deux flèches ne s'y superposent pas.
            x_depart = depart.x + depart.largeur / 2.0
            x_arrivee = arrivee.x + arrivee.largeur * (rang + 1) / (len(versants) + 1)
            milieu = (depart.bas + arrivee.y) / 2.0
            fleches.append(Fleche(
                depuis=depart.cle, vers=arrivee.cle,
                points=[(x_depart, depart.bas), (x_depart, milieu),
                        (x_arrivee, milieu), (x_arrivee, arrivee.y)]))

    # Bassins versants raccordés directement à l'exutoire : posés au-dessus de
    # lui, ils y descendent comme les autres dans leur ouvrage.
    arrivee = schema.boite("__exutoire__")
    directs = systeme.versants_a_l_exutoire() if arrivee is not None else []
    for rang, bv in enumerate(directs):
        depart = schema.boite(f"bv:{bv.id}")
        if depart is None:
            continue
        x_depart = depart.x + depart.largeur / 2.0
        x_arrivee = arrivee.x + arrivee.largeur * (rang + 1) / (len(directs) + 1)
        milieu = (depart.bas + arrivee.y) / 2.0
        fleches.append(Fleche(
            depuis=depart.cle, vers=arrivee.cle,
            points=[(x_depart, depart.bas), (x_depart, milieu),
                    (x_arrivee, milieu), (x_arrivee, arrivee.y)],
            libelle="ruissellement direct"))

    # Les arrivées sont réparties dans l'espace entre les deux colonnes.
    entrants: Dict[str, List[str]] = {}
    for o in systeme.ouvrages:
        aval = systeme.aval(o.id)
        entrants.setdefault(aval.id if aval is not None else "__exutoire__", []).append(o.id)

    for cible, sources in entrants.items():
        arrivee = schema.boite(cible)
        if arrivee is None:
            continue
        for rang, identifiant in enumerate(sources):
            depart = schema.boite(identifiant)
            o = systeme.ouvrage(identifiant)
            if depart is None or o is None:
                continue
            espace = max(arrivee.x - depart.droite, 4.0)
            milieu = depart.droite + espace * (rang + 1) / (len(sources) + 1)
            y_arrivee = arrivee.y + arrivee.hauteur * (rang + 1) / (len(sources) + 1)
            vers_exutoire = cible == "__exutoire__"
            libelle = ("rejet" if vers_exutoire
                       else ("ajutage · surverse au milieu naturel"
                             if o.surverse_vers_milieu_naturel else "ajutage + surverse"))
            fleches.append(Fleche(
                depuis=depart.cle, vers=arrivee.cle,
                points=[(depart.droite, depart.milieu_y), (milieu, depart.milieu_y),
                        (milieu, y_arrivee), (arrivee.x, y_arrivee)],
                libelle=libelle,
                pointille=(not vers_exutoire) and o.surverse_vers_milieu_naturel))
    return fleches


def _notes(systeme, fiches, simulation_systeme, mode=None) -> List[str]:
    notes: List[str] = []
    notes.append(fr(f"Surface active totale : {systeme.aire_ponderee_m2:.0f} m² "
                    f"sur {systeme.aire_totale_m2:.0f} m² incidents "
                    f"(C moyen {systeme.coefficient_moyen:.3f})."))
    if mode == "dimensionnement" and systeme.ouvrages:
        # Le réseau de dimensionnement n'a pas de volume « encodé » : ses
        # ouvrages sont calculés, sauf les existants figés, pris tels quels.
        a_dim = [f for f in (fiches or []) if not f.ouvrage.existant]
        figes = [o for o in systeme.ouvrages if o.existant]
        if figes:
            notes.append(fr(f"Ouvrage(s) existant(s) figé(s) : {len(figes)}, "
                            f"{sum(o.etude.bassin.volume_total_m3 for o in figes):.1f} m³ "
                            "pris tels quels."))
        if a_dim:
            sans_vidange = [f.nom for f in a_dim if not f.minimum_defini]
            if sans_vidange:
                notes.append("Volume minimal cumulé : sans objet — "
                             + ", ".join(f"« {n} »" for n in sans_vidange)
                             + " ne se vide pas (ni infiltration ni ajutage).")
            else:
                notes.append(fr(f"Volume minimal cumulé des ouvrages à dimensionner : "
                                f"{sum(f.volume_minimal_m3 for f in a_dim):.1f} m³."))
        fiches = None
    elif mode == "simulation" and systeme.ouvrages:
        notes.append(fr(f"Volume de temporisation encodé : {systeme.volume_total_m3:.1f} m³ "
                        f"sur {len(systeme.ouvrages)} ouvrage(s)."))
        fiches = None
    elif systeme.ouvrages:
        notes.append(fr(f"Volume de temporisation encodé : {systeme.volume_total_m3:.1f} m³ "
                        f"sur {len(systeme.ouvrages)} ouvrage(s)."))
    else:
        notes.append("Aucun bassin d'orage : chaque bassin versant se rejette directement à "
                     "l'exutoire.")
    if fiches:
        sans_vidange = [f.nom for f in fiches if not f.minimum_defini]
        if sans_vidange:
            notes.append("Volume minimal cumulé : sans objet — "
                         + ", ".join(f"« {n} »" for n in sans_vidange)
                         + " ne se vide pas (ni infiltration ni ajutage).")
        else:
            total = sum(f.volume_minimal_m3 for f in fiches)
            notes.append(fr(f"Volume minimal cumulé (dimensionnement, ouvrages minimaux) : "
                            f"{total:.1f} m³."))
    if simulation_systeme is not None:
        notes.append(fr(
            f"Averse la plus défavorable du système : {simulation_systeme.hauteur_mm:.1f} mm "
            f"en {simulation_systeme.duree_min:.0f} min ; vidange la plus longue "
            f"{duree_h(simulation_systeme.temps_vidange_max_h)}."))
    notes.extend(systeme.anomalies())
    return notes


def arbre_texte(systeme, fiches=None, mode=None) -> List[str]:
    """Le même réseau en arbre indenté — pour Word, Excel et le texte brut.

    ``mode`` (version 4) : « dimensionnement » ne parle que d'ouvrages minimaux
    (ou existants figés), « simulation » que d'ouvrages encodés et de leur
    volume requis — jamais du minimum de l'autre module."""
    par_id = {f.ouvrage.id: f for f in (fiches or [])}
    lignes: List[str] = []

    def decrire(ouvrage, profondeur: int) -> None:
        marge = "    " * profondeur
        fiche = par_id.get(ouvrage.id)
        bassin = ouvrage.etude.bassin
        existant = " (existant)" if ouvrage.existant else ""
        if mode == "dimensionnement":
            if ouvrage.existant:
                existant = " (existant figé)"
                detail = f"{bassin.volume_total_m3:.1f} m³ réels"
            elif fiche is not None and not fiche.minimum_defini:
                detail = "ouvrage minimal sans objet (ni infiltration ni ajutage)"
            else:
                detail = f"ouvrage minimal {bassin.volume_total_m3:.1f} m³"
        elif mode == "simulation":
            detail = f"{bassin.volume_total_m3:.1f} m³ encodés"
            if fiche is not None and fiche.requis_connu:
                detail += f" (requis {fiche.volume_requis_ouvrage_m3:.1f} m³)"
            elif bassin.debit_ajutage_ls <= 0 and ouvrage.debit_infiltration_ls() <= 0:
                detail += " (aucune vidange : ni infiltration ni ajutage)"
        else:
            detail = f"{bassin.volume_total_m3:.1f} m³"
            if fiche is not None:
                detail += (f" (minimum {fiche.volume_minimal_m3:.1f} m³)"
                           if fiche.minimum_defini
                           else " (minimum sans objet : aucune vidange)")
        lignes.append(fr(f"{marge}+-- {ouvrage.nom}{existant} : {detail}"))
        for bv in systeme.versants_de(ouvrage.id):
            lignes.append(fr(f"{marge}    |   bassin versant « {bv.nom} » : "
                             f"{bv.aire_totale_m2:.0f} m², C moyen {bv.coefficient_moyen:.2f}, "
                             f"{bv.aire_ponderee_m2:.0f} m² actifs"))
        for amont in systeme.amonts_directs(ouvrage.id):
            decrire(amont, profondeur + 1)

    for terminal in systeme.exutoires:
        lignes.append(fr(f"Exutoire <- {terminal.nom}"))
        decrire(terminal, 0)
    for bv in systeme.versants_orphelins():
        lignes.append(fr(f"(non raccordé) bassin versant « {bv.nom} » : "
                         f"{bv.aire_totale_m2:.0f} m²"))
    return lignes
