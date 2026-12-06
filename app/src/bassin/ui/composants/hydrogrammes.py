"""Fenêtre « Débits en fonction du temps » d'un objet du réseau.

Un clic sur un bassin versant, un bassin d'orage ou l'exutoire — dans le
schéma du réseau, ou sur le bouton « Débits » de sa carte — ouvre cette
fenêtre. On y coche les durées de pluie des tableaux QDF (ou l'on en ajoute
une) : chaque durée ajoute sa courbe, pour comparer l'allure des hydrogrammes.
"""

from __future__ import annotations

from typing import Dict, List, Optional

import flet as ft

from ...core import hydrogrammes as hg
from ...core import rainfall
from ...reports import charts
from .. import graphiques, theme

#: Une couleur par durée, dans l'ordre où elles sont cochées.
PALETTE = (charts.BLEU, charts.ORANGE, charts.VERT, charts.VIOLET, charts.ROUGE,
           (14, 116, 144), (190, 24, 93), (77, 124, 15), (161, 98, 7), (71, 85, 105))

ICONES = {hg.VERSANT: ft.Icons.LANDSCAPE, hg.OUVRAGE: ft.Icons.WATER, hg.EXUTOIRE: ft.Icons.FOREST}
GENRES = {hg.VERSANT: "Bassin versant", hg.OUVRAGE: "Bassin d'orage", hg.EXUTOIRE: "Exutoire"}
EXPLICATIONS = {
    hg.VERSANT: "Débit que ce bassin versant envoie à son bassin d'orage, pour chaque pluie "
                "de projet : un créneau pour une pluie en bloc, une courbe étalée s'il est "
                "réglé en « grand bassin versant ».",
    hg.OUVRAGE: "Entrée : bassins versants et ouvrages amont. Sortie : infiltration + ajutage "
                "+ surverse. Remplissage = entrée − sortie. Volume : eau stockée dans "
                "l'ouvrage encodé.",
    hg.EXUTOIRE: "Débit qui atteint l'exutoire : rejets des bassins d'orage terminaux "
                 "(ajutage et surverse) et ruissellement des bassins versants qui y sont "
                 "raccordés directement.",
}
#: Une durée libre doit rester dans la grille du GTI : de 1 min à 60 jours.
DUREE_LIBRE_MIN, DUREE_LIBRE_MAX = 1.0, 86400.0


def _cadrer(courbes: List[hg.Courbe], volume: bool) -> List[hg.Courbe]:
    """Toutes les courbes sur la même fenêtre de temps, coupée quand tout est fini.

    La simulation d'un bassin court jusqu'à sa vidange — parfois deux jours :
    un débit d'entrée de deux heures s'y tassait contre l'axe. On coupe un peu
    après le dernier instant où une courbe vaut encore quelque chose.
    """
    if not courbes:
        return courbes
    # En valeur absolue : le débit de remplissage est négatif pendant toute la
    # vidange. Seules les valeurs positives comptaient, et la fenêtre se
    # refermait à la fin de la pluie — la vidange disparaissait du graphique.
    sommet = max((abs(y) for c in courbes for _, y in c.points), default=0.0)
    seuil = sommet * 0.005

    def dernier_actif(points) -> float:
        """Dernier instant où |y| dépasse le seuil — sur les segments, pas
        seulement aux sommets d'une polyligne simplifiée (un volume qui
        décroît en ligne droite reste actif jusqu'au bout du segment)."""
        fin_ = 0.0
        for (t0, y0), (t1, y1) in zip(points, points[1:]):
            if abs(y1) > seuil:
                fin_ = max(fin_, t1)
            elif abs(y0) > seuil and t1 > t0:
                # Le segment repasse sous le seuil : instant du croisement.
                fin_ = max(fin_, t0 + (abs(y0) - seuil) / (abs(y0) - abs(y1)) * (t1 - t0))
            elif abs(y0) > seuil:
                fin_ = max(fin_, t0)
        return fin_

    derniers = [dernier_actif(c.points) for c in courbes]
    fin = max(derniers) * 1.10 if max(derniers) > 0 else max(
        (c.points[-1][0] for c in courbes if c.points), default=0.0)
    for c in courbes:
        garde = [(t, y) for t, y in c.points if t <= fin]
        if not garde:
            garde = [(0.0, 0.0)]
        if garde[-1][0] < fin:
            # Valeur à l'instant de coupure, interpolée sur le segment coupé :
            # prendre celle du point suivant faisait tomber un volume à zéro
            # trois heures trop tôt.
            suite = next(((t, y) for t, y in c.points if t > fin), None)
            if suite is None:
                final = garde[-1][1] if volume else 0.0
            else:
                (t0, y0), (t1, y1) = garde[-1], suite
                final = y0 + (y1 - y0) * (fin - t0) / (t1 - t0) if t1 > t0 else y1
            garde.append((fin, final))
        c.points = garde
    return courbes


class FenetreHydrogrammes:
    """La fenêtre, son état (durées cochées, grandeur affichée) et ses calculs."""

    def __init__(self, page: ft.Page, etat, cle: str, grandeur: Optional[str] = None):
        self.page = page
        self.etat = etat
        self.cle = cle
        self.genre = hg.genre_de(cle)
        self.grandeurs = hg.GRANDEURS[self.genre]
        cles = [g[0] for g in self.grandeurs]
        self.grandeur = grandeur if grandeur in cles else cles[0]
        self.durees: List[float] = [float(d) for d in rainfall.QDF_DURATIONS_MIN]
        self.cochees: List[float] = [float(d) for d in hg.DUREES_PAR_DEFAUT]
        self.libres: List[float] = []
        self._cache: Dict[float, hg.Hydrogrammes] = {}
        #: Une couleur par durée, gardée tant que la fenêtre est ouverte : la
        #: courbe d'1 h ne change pas de teinte quand on coche une autre durée.
        self._couleurs: Dict[float, tuple] = {}
        critique = self._duree_critique()
        if critique and critique not in self.durees:
            self.libres.append(critique)
            self.cochees.append(critique)
        #: Grand bassin versant : débit de pointe maximal et pluie qui le produit,
        #: dont la courbe est tracée d'office.
        self.pointe = self._pointe()
        if self.pointe is not None:
            d = self.pointe.duree_min
            if d not in self.durees and d not in self.libres:
                self.libres.append(d)
            if d not in self.cochees:
                self.cochees.append(d)
        self.zone = ft.Column(spacing=12)
        self.puces = ft.Row(wrap=True, spacing=6, run_spacing=6)
        self.champ = ft.TextField(label="Autre durée", suffix_text="min", dense=True, width=150,
                                  border_radius=10, hint_text="ex. 45",
                                  on_submit=lambda e: self._ajouter())
        self.dialogue: Optional[ft.AlertDialog] = None

    # ------------------------------------------------------------- données
    def _duree_critique(self) -> Optional[float]:
        """La pluie qui dimensionne l'ouvrage, proposée d'office."""
        if self.genre != hg.OUVRAGE:
            return None
        try:
            fiche = self.etat.fiche(self.cle)
        except Exception:
            return None
        if fiche is None or not fiche.resultat.dimensionnable:
            return None
        return float(fiche.resultat.duree_critique_min) or None

    def _pointe(self) -> Optional[hg.PointeDeProjet]:
        if self.genre != hg.VERSANT:
            return None
        try:
            return hg.pointe_versant(self.etat.systeme, self.cle[len(hg.PREFIXE_VERSANT):])
        except Exception:
            return None

    def _bloc_pointe(self) -> Optional[ft.Control]:
        """Débit de pointe maximal d'un grand bassin versant, et la pluie qui le donne."""
        if self.genre != hg.VERSANT:
            return None
        p = self.pointe
        if p is None:
            return theme.message(
                "Sans temps de concentration, le débit d'une pluie en bloc est d'autant plus "
                "fort que la pluie est courte : son « maximum » ne serait que celui de la plus "
                "courte pluie examinée. La méthode rationnelle retient la pluie de durée t_c — "
                "encodez t_c dans le volet « Grand bassin versant » (onglet Bassins versants) "
                "pour obtenir le débit de pointe maximal et la durée de pluie associée.", "info")
        details = [
            f"h = {theme.nombre(p.hauteur_mm, 1)} mm",
            f"i = {theme.nombre(p.intensite_mmh, 1)} mm/h",
        ]
        if p.k < 1.0:
            details.append(f"k = {theme.nombre(p.k, 3)}")
        lignes: List[ft.Control] = [
            ft.Text(spans=[
                ft.TextSpan("Débit de pointe maximal : ",
                            ft.TextStyle(weight=ft.FontWeight.W_600)),
                ft.TextSpan(f"{theme.nombre(p.debit_ls, 1)} l/s",
                            ft.TextStyle(weight=ft.FontWeight.W_700, color=ft.Colors.PRIMARY)),
                ft.TextSpan(" pour une pluie de ", ft.TextStyle(weight=ft.FontWeight.W_600)),
                ft.TextSpan(hg.libelle_duree_precise(p.duree_min),
                            ft.TextStyle(weight=ft.FontWeight.W_700, color=ft.Colors.PRIMARY)),
                ft.TextSpan(f"  ({', '.join(details)})"),
            ], size=13.5, no_wrap=False),
            ft.Text(theme.fr(
                f"Toutes les pluies de 10 min et plus examinées, au dixième de minute : "
                f"Q_max(D) = k · i(D) · S_active · P, avec P = 1 si D ≥ t_c, sinon "
                f"P = max(a(d), 1 − a(1 − d)), d = D / t_c (t_c = {p.tc_min:.1f} min). "
                f"Le décalage ne change que l'instant de la pointe."),
                size=11.5, color=theme.GRIS, no_wrap=False),
        ]
        if p.a_la_borne:
            remarque = ("t_c est inférieur à 10 min, plus courte pluie des tableaux du GTI : "
                        "la pointe retenue est celle de la pluie de 10 min.")
        elif p.apres_limite_k:
            remarque = ("Cette pluie suit de peu la durée limite de k : k n'y vaut plus que 1, "
                        "d'où une pointe plus forte que pour des pluies un peu plus courtes.")
        elif p.duree_min < p.tc_min - 0.05:
            remarque = theme.fr(
                f"La pluie la plus défavorable est plus courte que t_c : sa pointe n'atteint que "
                f"{100 * p.rapport:.1f} % de k · i · S_active, mais son intensité, plus forte, "
                "l'emporte. Pour un bassin rectangulaire, elle durerait exactement t_c.")
        elif self._rectangle():
            remarque = ("La pluie la plus défavorable dure t_c : c'est la règle de la méthode "
                        "rationnelle pour un bassin rectangulaire.")
        else:
            remarque = ("La pluie la plus défavorable dure t_c : une pluie plus courte, plus "
                        "intense, n'atteindrait qu'une fraction de k · i · S_active, et cette "
                        "perte l'emporterait sur le gain d'intensité.")
        lignes.append(ft.Text(remarque, size=11.5, color=theme.GRIS, no_wrap=False))
        return ft.Container(ft.Column(lignes, spacing=4, tight=True), padding=12,
                            border_radius=10,
                            bgcolor=ft.Colors.with_opacity(0.08, theme.BLEU),
                            border=ft.border.all(1, ft.Colors.OUTLINE_VARIANT))

    def _rectangle(self) -> bool:
        bv = next((b for b in self.etat.systeme.bassins_versants
                   if hg.cle_versant(b.id) == self.cle), None)
        return bv is not None and abs(bv.rho_forme - 0.5) < 1e-9

    def _calcul(self, duree: float) -> Optional[hg.Hydrogrammes]:
        if duree not in self._cache:
            try:
                self._cache[duree] = hg.calculer(self.etat.systeme, self.cle, [duree])
            except Exception:
                return None
        return self._cache[duree]

    def courbes(self) -> List[hg.Courbe]:
        """Les courbes de la grandeur affichée, prolongées jusqu'au même instant."""
        courbes: List[hg.Courbe] = []
        for d in sorted(self.cochees):
            res = self._calcul(d)
            if res is None:
                continue
            for c in res.courbes.get(self.grandeur, []):
                courbes.append(hg.Courbe(c.duree_min, c.hauteur_mm, list(c.points)))
        return _cadrer(courbes, self.grandeur == hg.VOLUME)

    def couleur(self, duree: float) -> tuple:
        if duree not in self._couleurs:
            prises = set(self._couleurs.values())
            libre = next((c for c in PALETTE if c not in prises),
                         PALETTE[len(self._couleurs) % len(PALETTE)])
            self._couleurs[duree] = libre
        return self._couleurs[duree]

    # ------------------------------------------------------------- actions
    def _basculer(self, duree: float) -> None:
        if duree in self.cochees:
            self.cochees.remove(duree)
        else:
            self.cochees.append(duree)
        self.actualiser()

    def _ajouter(self) -> None:
        valeur = theme.lire_nombre(self.champ.value or "")
        if valeur is None or not DUREE_LIBRE_MIN <= valeur <= DUREE_LIBRE_MAX:
            self.champ.error_text = "entre 1 et 86 400 min"
            self._rafraichir(self.champ)
            return
        valeur = float(round(valeur, 1))
        self.champ.error_text = None
        self.champ.value = ""
        if valeur not in self.durees and valeur not in self.libres:
            self.libres.append(valeur)
        if valeur not in self.cochees:
            self.cochees.append(valeur)
        self.actualiser()

    def _retirer(self, duree: float) -> None:
        if duree in self.libres:
            self.libres.remove(duree)
        if duree in self.cochees:
            self.cochees.remove(duree)
        self.actualiser()

    def _choisir_grandeur(self, index: int) -> None:
        self.grandeur = self.grandeurs[index][0]
        self.actualiser()

    # --------------------------------------------------------------- rendu
    def _puces(self) -> List[ft.Control]:
        puces: List[ft.Control] = []
        for d in self.durees + sorted(self.libres):
            libre = d in self.libres
            critique = libre and d == self._duree_critique()
            pointe = self.pointe is not None and d == self.pointe.duree_min
            texte = (hg.libelle_duree_precise(d) + (" · critique" if critique else "")
                     + (" · pointe max" if pointe else ""))
            puces.append(ft.Chip(
                label=ft.Text(texte, size=12),
                selected=d in self.cochees,
                show_checkmark=True,
                on_select=lambda e, d=d: self._basculer(d),
                on_delete=((lambda e, d=d: self._retirer(d))
                           if libre and not critique and not pointe else None),
                tooltip=None,
            ))
        return puces

    def _graphique(self, courbes: List[hg.Courbe]) -> ft.Control:
        if not courbes:
            return theme.message("Cochez au moins une durée de pluie pour afficher les courbes.",
                                 "info")
        libelle, unite = next((g[1], g[2]) for g in self.grandeurs if g[0] == self.grandeur)
        series = []
        for i, c in enumerate(courbes):
            series.append(charts.Serie(
                theme.fr(f"{hg.libelle_duree_precise(c.duree_min)} · {c.hauteur_mm:.1f} mm"),
                c.points, self.couleur(c.duree_min)))
        g = charts.Graphique(titre="", axe_x="Temps [min]", axe_y=f"{libelle} [{unite}]",
                             series=series)
        return graphiques.construire(g, 250)

    def _tableau(self, courbes: List[hg.Courbe]) -> ft.Control:
        if not courbes:
            return ft.Container()
        libelle, unite = next((g[1], g[2]) for g in self.grandeurs if g[0] == self.grandeur)
        entetes = ["Durée de pluie", "Pluie [mm]", f"Maximum [{unite}]", "Atteint après"]
        avec_volume = self.genre in (hg.VERSANT, hg.EXUTOIRE)
        if avec_volume:
            entetes.append("Volume [m³]")
        lignes = []
        for i, c in enumerate(courbes):
            cellules = [
                ft.Row([ft.Container(width=10, height=10, border_radius=5,
                                     bgcolor="#%02X%02X%02X" % self.couleur(c.duree_min)),
                        ft.Text(hg.libelle_duree_precise(c.duree_min)
                                + (" · pointe max" if self.pointe is not None
                                   and c.duree_min == self.pointe.duree_min else ""),
                                size=12.5)], spacing=6),
                ft.Text(theme.nombre(c.hauteur_mm, 1), size=12.5),
                ft.Text(theme.nombre(c.maximum, 1 if unite == "m³" else 2), size=12.5,
                        weight=ft.FontWeight.W_600),
                ft.Text(hg.libelle_duree_precise(c.instant_du_maximum_min)
                        if c.instant_du_maximum_min >= 1 else "dès le début", size=12.5),
            ]
            if avec_volume:
                res = self._calcul(c.duree_min)
                v = res.volumes_m3.get(c.duree_min, 0.0) if res else 0.0
                cellules.append(ft.Text(theme.nombre(v, 1), size=12.5))
            lignes.append(ft.DataRow([ft.DataCell(x) for x in cellules]))
        return theme.tableau_defilant(ft.DataTable(
            columns=theme.entete_tableau(entetes), rows=lignes,
            heading_row_height=34, data_row_min_height=30, data_row_max_height=34,
            column_spacing=18))

    def actualiser(self) -> None:
        self.puces.controls = self._puces()
        courbes = self.courbes()
        controles: List[ft.Control] = []
        if len(self.grandeurs) > 1:
            index = [g[0] for g in self.grandeurs].index(self.grandeur)
            controles.append(ft.Tabs(
                selected_index=index,
                tabs=[ft.Tab(text=g[1]) for g in self.grandeurs],
                on_change=lambda e: self._choisir_grandeur(int(e.control.selected_index)),
                scrollable=True,
            ))
        controles += [self._graphique(courbes), self._tableau(courbes)]
        self.zone.controls = controles
        self._rafraichir(self.dialogue)

    @staticmethod
    def _rafraichir(controle) -> None:
        try:
            if controle is not None:
                controle.update()
        except Exception:
            pass

    def construire(self) -> ft.AlertDialog:
        systeme = self.etat.systeme
        nom = hg.nom_de(systeme, self.cle)
        largeur = (getattr(self.page, "width", None) or 1000) - 40
        entete = ft.Row(
            [ft.Icon(ICONES[self.genre], color=ft.Colors.PRIMARY),
             ft.Column([ft.Text(f"{GENRES[self.genre]} « {nom} »" if self.genre != hg.EXUTOIRE
                                else "Exutoire du réseau", size=17, weight=ft.FontWeight.W_700),
                        ft.Text(theme.fr(f"Débits en fonction du temps · pluies du GTI, "
                                         f"{systeme.commune_nom}, T = {systeme.periode_retour} ans"),
                                size=12, color=theme.GRIS)],
                       spacing=0, tight=True, expand=True)],
            spacing=10)
        pointe = self._bloc_pointe()
        corps = ft.Column(
            [
                ft.Text(EXPLICATIONS[self.genre], size=12, color=theme.GRIS),
                *([pointe] if pointe is not None else []),
                ft.Text("Durées de pluie — cochez-en une ou plusieurs pour comparer les courbes",
                        size=12.5, weight=ft.FontWeight.W_600),
                self.puces,
                ft.Row([self.champ,
                        theme.bouton_secondaire("Ajouter la durée", ft.Icons.ADD,
                                                lambda e: self._ajouter())],
                       spacing=10, vertical_alignment=ft.CrossAxisAlignment.START),
                ft.Divider(height=8),
                self.zone,
            ],
            spacing=10, scroll=ft.ScrollMode.AUTO, tight=True,
        )
        self.dialogue = ft.AlertDialog(
            modal=False,
            title=entete,
            content=ft.Container(corps, width=max(300, min(1000, largeur))),
            actions=[ft.TextButton("Fermer", on_click=lambda e: self.page.close(self.dialogue))],
            inset_padding=ft.padding.symmetric(12, 16),
        )
        self.actualiser()
        return self.dialogue


def ouvrir(page: ft.Page, etat, cle: str, grandeur: Optional[str] = None) -> FenetreHydrogrammes:
    """Ouvre la fenêtre des débits de l'objet désigné par sa clé de schéma."""
    fenetre = FenetreHydrogrammes(page, etat, cle, grandeur)
    page.open(fenetre.construire())
    return fenetre


def bouton(page: ft.Page, etat, cle: str, compact: bool = True) -> ft.Control:
    """Le bouton « Débits » posé sur la carte d'un objet."""
    action = lambda e: ouvrir(page, etat, cle)  # noqa: E731
    if compact:
        return ft.TextButton("Débits", icon=ft.Icons.SHOW_CHART, on_click=action,
                             tooltip="Débits en fonction du temps, pour chaque durée de pluie")
    return theme.bouton_secondaire("Débits en fonction du temps", ft.Icons.SHOW_CHART, action)
