"""Vue « Synthèse » : schéma du réseau et simulation du système complet.

Un projet à plusieurs bassins ne se lit pas dans un tableau : il faut voir d'un
coup d'œil qui alimente quoi, ce que chaque ouvrage retient, et où part la
surverse. Cette vue réunit le schéma, les grandeurs de chaque ouvrage, la pluie
dimensionnante et le temps de vidange maximal admis, puis la simulation de
l'averse la plus défavorable pour l'ensemble du réseau.
"""

from __future__ import annotations

from typing import List, Optional, Tuple

import flet as ft

from ...core import hydro, hydrogrammes as hg, rainfall, reseau as coeur
from ...reports import charts, schema as schema_module
from ...formats import heures_minutes
from .. import graphiques, schema_flet, theme
from ..schema_flet import indication_clic
from .base import Vue

#: Zooms proposés pour le schéma.
ECHELLES = ((0.8, "Réduit"), (1.0, "Normal"), (1.3, "Agrandi"))

#: Une liste déroulante Flet dont la valeur est la chaîne vide n'affiche rien.


class VueSynthese(Vue):
    titre = "Synthèse"
    icone = ft.Icons.SCHEMA
    sous_titre = "Schéma du réseau et simulation d'ensemble"

    def __init__(self, page, etat):
        super().__init__(page, etat)
        self._echelle = 1.0
        #: Durées de pluie cochées ; ``None`` : la plus défavorable du système.
        self._durees: List[Optional[float]] = [None]
        #: Durées libres ajoutées par l'utilisateur [min].
        self._libres: List[float] = []
        self._recurrence = None

    # ---------------------------------------------------------------- schéma
    def _ouvrir_debits(self, cle: str, sortie: bool = False) -> None:
        from ...core import hydrogrammes as hg
        from ..composants import hydrogrammes

        hydrogrammes.ouvrir(self.page, self.etat, cle,
                            hg.SORTIE if sortie and hg.genre_de(cle) == hg.OUVRAGE else None)

    def _schema(self) -> ft.Control:
        systeme = self.etat.systeme
        schema = schema_module.construire(systeme, self.etat.fiches,
                                          self.etat.simulation_systeme, mode=self.mode)

        def changer_echelle(e: ft.ControlEvent) -> None:
            self._echelle = float(e.control.value)
            self.rafraichir()

        notes = [ft.Text(theme.fr(n), size=12, color=theme.GRIS, no_wrap=False)
                 for n in schema.notes[:2]]
        alertes = [theme.message(a, "alerte") for a in systeme.anomalies()]
        return ft.Column(
            [
                ft.Text(schema.sous_titre, size=12.5, weight=ft.FontWeight.W_600,
                        color=ft.Colors.PRIMARY, no_wrap=False),
                indication_clic(),
                schema_flet.construire(schema, self._echelle, self._ouvrir_debits),
                schema_flet.legende(),
                ft.ResponsiveRow(
                    [theme.selecteur("Taille du schéma", str(self._echelle),
                                     [(str(v), t) for v, t in ECHELLES], changer_echelle,
                                     col={"xs": 12, "sm": 6, "md": 4}, compact=True)],
                ),
            ] + notes + alertes,
            spacing=12,
        )

    # ---------------------------------------------------------- vue d'ensemble
    def _tuiles_sans_ouvrage(self) -> ft.Control:
        """Projet sans bassin d'orage : surface, pointe à l'exutoire, pluie, volume."""
        systeme = self.etat.systeme
        sim = self.etat.simulation_systeme
        pointe, duree = hg.pointe_exutoire(systeme)
        routee = systeme.aire_ponderee_routee_m2
        return ft.ResponsiveRow(
            [
                ft.Container(theme.tuile(
                    theme.nombre(routee, 0), "Surface active du système", "m²",
                    theme.ARDOISE, ft.Icons.LANDSCAPE,
                    f"sur {theme.nombre(systeme.aire_routee_m2, 0)} m² incidents"),
                    col={"xs": 12, "sm": 6, "md": 3}),
                ft.Container(theme.tuile(
                    theme.nombre(pointe, 1), "Pointe maximale à l'exutoire", "l/s",
                    theme.VERT, ft.Icons.FOREST,
                    f"pluie de {hg.libelle_duree_precise(duree)}, la plus défavorable"),
                    col={"xs": 12, "sm": 6, "md": 3}),
                ft.Container(theme.tuile(
                    theme.nombre(sim.hauteur_mm, 1) if sim else "—",
                    "Pluie la plus défavorable", "mm", theme.BLEU,
                    ft.Icons.WATER_DROP_OUTLINED,
                    (f"{hg.libelle_duree_precise(sim.duree_min)} · T = {sim.periode_retour} ans"
                     if sim else "")),
                    col={"xs": 12, "sm": 6, "md": 3}),
                ft.Container(theme.tuile(
                    theme.nombre(sim.volume_ruissele_m3, 1) if sim else "—",
                    "Volume ruisselé", "m³", theme.ARDOISE, ft.Icons.SHOWER,
                    "rejeté à l'exutoire pour cette pluie"),
                    col={"xs": 12, "sm": 6, "md": 3}),
            ],
            spacing=12, run_spacing=12,
        )

    def _tuiles(self) -> ft.Control:
        systeme = self.etat.systeme
        if not systeme.ouvrages:
            return self._tuiles_sans_ouvrage()
        fiches = self.etat.fiches
        sim = self.etat.simulation_systeme
        minimal = sum(f.volume_minimal_m3 for f in fiches)
        # La tuile porte sur l'ouvrage **encodé**, comme le tableau qui la suit et
        # comme l'alerte des 48 h. Elle montrait le maximum des fiches de
        # dimensionnement — 12,5 h — au-dessus d'un tableau qui affichait 16 h 13
        # pour le même réseau : deux « vidanges les plus longues » sur un écran,
        # et rien pour les distinguer. C'est celle de l'ouvrage construit que le
        # maître d'ouvrage doit tenir.
        vidange = sim.temps_vidange_max_h if sim is not None else 0.0
        # Module Simulation : ni « dimensionnante » ni « projetés » — les
        # ouvrages y sont simulés tels qu'ils sont encodés.
        simule = self.mode == "simulation"
        qui = "ouvrages simulés" if simule else "ouvrages projetés"
        # La tuile doit porter sur ce qui est réellement routé : un bassin versant
        # laissé sans raccordement ne ruisselle nulle part, et le compter faisait
        # dire à la tuile 45 000 m² au-dessus d'un volume ruisselé qui n'en
        # concernait que 18 000.
        routee = systeme.aire_ponderee_routee_m2
        orpheline = systeme.aire_ponderee_m2 - routee
        return ft.ResponsiveRow(
            [
                ft.Container(theme.tuile(
                    theme.nombre(routee, 0), "Surface active du système", "m²",
                    theme.ARDOISE, ft.Icons.LANDSCAPE,
                    (f"sur {theme.nombre(systeme.aire_routee_m2, 0)} m² incidents · "
                     f"{theme.nombre(orpheline, 0)} m² non raccordés, non comptés"
                     if orpheline > 0 else
                     f"sur {theme.nombre(systeme.aire_routee_m2, 0)} m² incidents")),
                    col={"xs": 12, "sm": 6, "md": 3}),
                ft.Container(theme.tuile(
                    theme.nombre(systeme.volume_total_m3, 1), "Volume encodé total", "m³",
                    theme.ARDOISE, ft.Icons.WATER,
                    f"{len(systeme.ouvrages)} ouvrage(s) simulé(s)")
                    if self.mode == "simulation" else theme.tuile(
                    theme.nombre(minimal, 1), "Volume minimal cumulé", "m³",
                    # Une grandeur de dimensionnement : la couleur ne juge pas les
                    # ouvrages projetés, que la simulation ci-dessous vérifie.
                    theme.BLEU, ft.Icons.WATER,
                    f"dimensionnement · encodé : {theme.nombre(systeme.volume_total_m3, 1)} m³"),
                    col={"xs": 12, "sm": 6, "md": 3}),
                ft.Container(theme.tuile(
                    theme.nombre(sim.hauteur_mm, 1) if sim else "—",
                    "Pluie la plus défavorable du système" if simule
                    else "Pluie dimensionnante du système", "mm", theme.BLEU,
                    ft.Icons.WATER_DROP_OUTLINED,
                    (f"{qui} · {hydro.formater_duree(sim.duree_min)} · "
                     f"T = {sim.periode_retour} ans" if sim else "")),
                    col={"xs": 12, "sm": 6, "md": 3}),
                ft.Container(theme.tuile(
                    heures_minutes(vidange), "Vidange la plus longue", "",
                    theme.ROUGE if vidange > systeme.temps_vidange_max_h else theme.ARDOISE,
                    ft.Icons.TIMELAPSE,
                    theme.fr(f"{qui} · maximum admis : "
                             f"{systeme.temps_vidange_max_h:.0f} h")),
                    col={"xs": 12, "sm": 6, "md": 3}),
            ],
            spacing=12, run_spacing=12,
        )

    # ------------------------------------------------------------ simulation
    def _simulateur(self) -> ft.Control:
        etat = self.etat
        systeme = etat.systeme
        zone = ft.Column(spacing=12)
        puces = ft.Row(wrap=True, spacing=6, run_spacing=6)

        recurrence = ft.Dropdown(
            label="Période de retour",
            value=str(self._recurrence or systeme.periode_retour),
            options=[ft.dropdown.Option(str(rp), f"{rp} ans")
                     for rp in rainfall.RETURN_PERIODS],
            dense=True, border_radius=10,
        )
        champ = ft.TextField(label="Autre durée", suffix_text="min", dense=True, width=150,
                             border_radius=10, hint_text="ex. 45")

        def rafraichir(controle) -> None:
            try:
                controle.update()
            except Exception:
                pass

        def basculer(d: Optional[float]) -> None:
            if d in self._durees:
                self._durees.remove(d)
            else:
                self._durees.append(d)
            dessiner_puces()

        def retirer(d: float) -> None:
            if d in self._libres:
                self._libres.remove(d)
            if d in self._durees:
                self._durees.remove(d)
            dessiner_puces()

        def ajouter(_=None) -> None:
            valeur = theme.lire_nombre(champ.value or "")
            if valeur is None or not 1.0 <= valeur <= 86400.0:
                champ.error_text = "entre 1 et 86 400 min"
                rafraichir(champ)
                return
            valeur = float(round(valeur, 1))
            champ.error_text, champ.value = None, ""
            if valeur not in self._libres and valeur not in map(float,
                                                                 rainfall.QDF_DURATIONS_MIN):
                self._libres.append(valeur)
            if valeur not in self._durees:
                self._durees.append(valeur)
            rafraichir(champ)
            dessiner_puces()

        champ.on_submit = ajouter

        def dessiner_puces() -> None:
            items: List[Tuple[Optional[float], str, bool]] = [
                (None, "La plus défavorable", False)]
            items += [(float(d), lib, False) for d, lib in zip(rainfall.QDF_DURATIONS_MIN,
                                                             rainfall.QDF_DURATION_LABELS)]
            items += [(d, hg.libelle_duree_precise(d), True) for d in sorted(self._libres)]
            puces.controls = [
                ft.Chip(label=ft.Text(lib, size=12), selected=d in self._durees,
                        show_checkmark=True, on_select=lambda e, d=d: basculer(d),
                        on_delete=(lambda e, d=d: retirer(d)) if libre else None)
                for d, lib, libre in items]
            rafraichir(puces)

        def lancer(_=None) -> None:
            self._recurrence = int(recurrence.value)
            if not self._durees:
                zone.controls = [theme.message(
                    "Cochez au moins une durée de pluie, puis lancez la simulation.", "info")]
                rafraichir(zone)
                return
            try:
                sims = self._simuler(self._durees, self._recurrence)
            except Exception as exc:  # pragma: no cover - filet de sécurité
                zone.controls = [theme.message(f"Simulation impossible : {exc}", "erreur")]
            else:
                zone.controls = (self._resultats_simulation(sims[0][1]) if len(sims) == 1
                                 else self._resultats_multiples(sims))
            rafraichir(zone)

        dessiner_puces()
        if self._durees == [None]:
            sim = etat.simulation_systeme
            if sim is not None:
                zone.controls = self._resultats_simulation(sim)
        else:
            lancer()

        return ft.Column(
            [
                ft.Text("Projet sans bassin d'orage : la durée « la plus défavorable pour "
                        "le système » est celle qui donne la plus forte pointe à l'exutoire."
                        if not systeme.ouvrages else
                        "La durée critique n'est pas la même pour tous les ouvrages : un "
                        "petit bassin versant imperméable culmine en quelques minutes, un "
                        "grand ensemble tamponné en plusieurs heures. La durée « la plus "
                        "défavorable pour le système » est celle qui met le plus de volume "
                        "en jeu, débordement d'abord.", size=12, color=theme.GRIS),
                ft.Text("Durées de pluie — cochez-en une ou plusieurs pour comparer",
                        size=12.5, weight=ft.FontWeight.W_600),
                puces,
                ft.Row([champ, theme.bouton_secondaire("Ajouter la durée", ft.Icons.ADD,
                                                       ajouter)],
                       spacing=10, vertical_alignment=ft.CrossAxisAlignment.START, wrap=True),
                ft.ResponsiveRow(
                    [
                        ft.Container(recurrence, col={"xs": 12, "sm": 6, "md": 4}),
                        ft.Container(theme.bouton_principal("Simuler le système",
                                                            ft.Icons.PLAY_ARROW, lancer),
                                     col={"xs": 12, "sm": 6, "md": 4}),
                    ],
                    spacing=12, run_spacing=12,
                    vertical_alignment=ft.CrossAxisAlignment.CENTER,
                ),
                zone,
            ],
            spacing=12,
        )

    def _simuler(self, durees, periode_retour) -> list:
        """(la plus défavorable ?, simulation) pour chaque durée cochée, la plus
        défavorable d'abord, puis par durée croissante."""
        systeme = self.etat.systeme
        sims = []
        for d in sorted(durees, key=lambda x: (x is not None, x or 0.0)):
            if d is None:
                sims.append((True, coeur.simuler_evenement_critique(systeme, periode_retour)))
            else:
                sims.append((False, coeur.simuler(systeme, d, periode_retour)))
        return sims

    @staticmethod
    def _libelle_sim(critique: bool, sim) -> str:
        return (hg.libelle_duree_precise(sim.duree_min)
                + (" · la plus défavorable" if critique else ""))

    def _resultats_multiples(self, sims) -> List[ft.Control]:
        """Plusieurs durées de pluie : un tableau, et une courbe par durée."""
        from ..composants.hydrogrammes import PALETTE

        systeme = self.etat.systeme
        couleurs = [PALETTE[i % len(PALETTE)] for i in range(len(sims))]
        sans_ouvrage = sims[0][1].sans_ouvrage
        controles: List[ft.Control] = [ft.Row(
            [theme.etiquette(f"T = {sims[0][1].periode_retour} ans", theme.ARDOISE,
                             theme.GRIS_CLAIR, ft.Icons.EVENT_REPEAT),
             theme.etiquette(f"{len(sims)} durées de pluie simulées", theme.BLEU,
                             theme.BLEU_CLAIR, ft.Icons.WATER_DROP_OUTLINED)],
            wrap=True, spacing=8, run_spacing=8)]
        exutoires = [self._courbe_exutoire(sim) for _, sim in sims]
        lignes = []
        if sans_ouvrage:
            entetes = ["Durée de pluie", "Pluie [mm]", "Ruisselé [m³]",
                       "Pointe à l'exutoire [l/s]"]
            for (critique, sim), courbe in zip(sims, exutoires):
                lignes.append([self._libelle_sim(critique, sim),
                               theme.nombre(sim.hauteur_mm, 1),
                               theme.nombre(sim.volume_ruissele_m3, 1),
                               theme.nombre(max((y for _, y in courbe), default=0.0), 1)])
        else:
            entetes = ["Durée de pluie", "Pluie [mm]", "Bassin d'orage", "Pointe [m³]",
                       "Capacité [m³]", "Remplissage [%]", "Débordement [m³]", "Vidange",
                       "Statut"]
            for critique, sim in sims:
                for ouvrage, res in sim.resultats:
                    lignes.append([self._libelle_sim(critique, sim),
                                   theme.nombre(sim.hauteur_mm, 1), ouvrage.nom,
                                   theme.nombre(res.volume_max_m3, 1),
                                   theme.nombre(res.volume_capacite_m3, 1),
                                   res.taux_remplissage_texte,
                                   theme.nombre(res.volume_debordement_m3, 2),
                                   res.temps_vidange_h_texte,
                                   theme.LIBELLES_STATUT.get(res.statut, res.statut)])
        controles.append(theme.tableau_defilant(ft.DataTable(
            columns=theme.entete_tableau(entetes),
            rows=[ft.DataRow(cells=[ft.DataCell(ft.Text(str(v), size=12)) for v in ligne])
                  for ligne in lignes],
            column_spacing=18, heading_row_height=38, data_row_max_height=42,
            divider_thickness=0.4)))
        if not sans_ouvrage:
            debordent = [(critique, sim) for critique, sim in sims if sim.ouvrages_en_debordement]
            if debordent:
                controles.append(theme.message(theme.fr(
                    "Débordement pour " + " ; ".join(
                        f"la pluie de {self._libelle_sim(c, sim)} ("
                        + ", ".join(f"« {o.nom} »" for o in sim.ouvrages_en_debordement)
                        + f", {sim.volume_debordement_m3:.1f} m³)" for c, sim in debordent)
                    + ". L'onglet Réseau propose un dimensionnement en cascade."), "erreur"))
            elif not any(sim.ouvrages_non_encodes for _, sim in sims):
                controles.append(theme.message(
                    "Aucun ouvrage ne déborde pour ces averses.", "succes"))
            longues = [(c, sim) for c, sim in sims
                       if sim.temps_vidange_max_h > systeme.temps_vidange_max_h]
            if longues:
                controles.append(theme.message(theme.fr(
                    f"Vidange au-delà de {systeme.temps_vidange_max_h:.0f} h pour : "
                    + ", ".join(f"la pluie de {self._libelle_sim(c, sim)} "
                                f"({theme.duree_h(sim.temps_vidange_max_h)})"
                                for c, sim in longues) + "."), "alerte"))
            # Un graphique de remplissage par ouvrage, une courbe par durée.
            for ouvrage in systeme.ordre_amont_aval():
                series = []
                for (critique, sim), couleur in zip(sims, couleurs):
                    res = sim.resultat(ouvrage.id)
                    if res is not None and res.pas:
                        series.append(charts.Serie(
                            theme.fr(f"{self._libelle_sim(critique, sim)} · "
                                     f"{sim.hauteur_mm:.1f} mm"),
                            hg.courbe_volume(res), couleur))
                if series:
                    controles.append(graphiques.construire(charts.Graphique(
                        titre=f"Remplissage — {ouvrage.nom}", axe_x="Temps [min]",
                        axe_y="Volume stocké [m³]", series=charts.recadrer(series)), 260))
        series = [charts.Serie(theme.fr(f"{self._libelle_sim(c, sim)} · {sim.hauteur_mm:.1f} mm"),
                               courbe or [(0.0, 0.0)], couleur)
                  for (c, sim), courbe, couleur in zip(sims, exutoires, couleurs)]
        controles.append(graphiques.construire(charts.Graphique(
            titre="Débit rejeté à l'exutoire", axe_x="Temps [min]", axe_y="Débit [l/s]",
            series=series), 240))
        return controles

    def _resultats_simulation(self, sim) -> List[ft.Control]:
        systeme = self.etat.systeme
        exutoire = self._courbe_exutoire(sim)
        if sim.sans_ouvrage:
            return self._resultats_sans_ouvrage(sim, exutoire)
        lignes = []
        for ouvrage, res in sim.resultats:
            couleur, fond = theme.COULEURS_STATUT.get(res.statut, (theme.GRIS, theme.GRIS_CLAIR))
            lignes.append(ft.DataRow(cells=[
                ft.DataCell(ft.Text(ouvrage.nom, size=12, weight=ft.FontWeight.W_600)),
                ft.DataCell(ft.Text(theme.nombre(res.volume_max_m3, 1), size=12)),
                ft.DataCell(ft.Text(theme.nombre(res.volume_capacite_m3, 1), size=12)),
                ft.DataCell(ft.Text(res.taux_remplissage_texte, size=12)),
                ft.DataCell(ft.Text(theme.nombre(res.volume_debordement_m3, 2), size=12,
                                    color=theme.ROUGE if res.debordement else None)),
                ft.DataCell(ft.Text(theme.nombre(res.volume_amont_m3, 1), size=12)),
                ft.DataCell(ft.Text(res.temps_vidange_h_texte, size=12,
                                    color=theme.ROUGE
                                    if res.temps_vidange_h > systeme.temps_vidange_max_h
                                    else None)),
                ft.DataCell(ft.Container(
                    ft.Text(theme.LIBELLES_STATUT.get(res.statut, res.statut), size=11,
                            color=couleur, weight=ft.FontWeight.W_700),
                    bgcolor=fond, padding=ft.padding.symmetric(3, 8), border_radius=8)),
            ]))
        tableau = theme.tableau_defilant(
            ft.DataTable(
                columns=theme.entete_tableau(
                    ["Bassin d'orage", "Pointe [m³]", "Capacité [m³]", "Remplissage [%]",
                     "Débordement [m³]", "Apport amont [m³]", "Vidange", "Statut"]),
                rows=lignes, column_spacing=18, heading_row_height=38,
                data_row_max_height=42, divider_thickness=0.4,
            )
        )
        entete = ft.Row(
            [
                theme.etiquette_statut(sim.statut),
                theme.etiquette(
                    theme.fr(f"Averse : {sim.hauteur_mm:.1f} mm en "
                             f"{hydro.formater_duree(sim.duree_min)}"),
                    theme.BLEU, theme.BLEU_CLAIR, ft.Icons.WATER_DROP_OUTLINED),
                theme.etiquette(f"T = {sim.periode_retour} ans", theme.ARDOISE,
                                theme.GRIS_CLAIR, ft.Icons.EVENT_REPEAT),
                theme.etiquette(
                    theme.fr(f"Ruisselé : {sim.volume_ruissele_m3:.1f} m³"), theme.GRIS,
                    theme.GRIS_CLAIR, ft.Icons.SHOWER),
                theme.etiquette(
                    # Ce sont les pointes de chaque ouvrage, qui ne sont pas
                    # simultanées : ce n'est pas un volume stocké à un instant donné.
                    theme.fr(f"Somme des pointes : {sim.volume_stocke_m3:.1f} m³"), theme.VERT,
                    theme.VERT_CLAIR, ft.Icons.WATER),
            ],
            wrap=True, spacing=8, run_spacing=8,
        )
        avis: List[ft.Control] = []
        # Un ouvrage sans volume ne retient rien : annoncer qu'aucun ne déborde
        # reviendrait à valider un réseau dont il manque une pièce.
        non_encodes = sim.ouvrages_non_encodes
        if non_encodes:
            avis.append(theme.message(
                theme.fr(
                    f"{len(non_encodes)} ouvrage(s) sans volume encodé : "
                    + ", ".join(f"« {o.nom} »" for o in non_encodes)
                    + ". La simulation les traite comme des ouvrages de transit — ce "
                      "qu'ils reçoivent repart vers l'aval sans laminage. Cette synthèse "
                      "ne décrit donc pas encore le réseau projeté."), "erreur"))
        debordent = sim.ouvrages_en_debordement
        if debordent:
            avis.append(theme.message(
                theme.fr(
                    f"{len(debordent)} ouvrage(s) débordent pour cette averse : "
                    + ", ".join(f"« {o.nom} »" for o in debordent)
                    + f", pour un total de {sim.volume_debordement_m3:.1f} m³. "
                      "L'onglet Réseau propose un dimensionnement en cascade."), "erreur"))
        elif not non_encodes:
            avis.append(theme.message(
                "Aucun ouvrage ne déborde pour cette averse.", "succes"))
        if sim.temps_vidange_max_h > systeme.temps_vidange_max_h:
            avis.append(theme.message(
                theme.fr(f"La vidange la plus longue atteint "
                         f"{theme.duree_h(sim.temps_vidange_max_h)}, au-delà du maximum admis "
                         f"de {systeme.temps_vidange_max_h:.0f} h."),
                "alerte"))
        return [entete, tableau] + avis + [
            graphiques.construire(self._graphique_niveaux(sim), 280),
            graphiques.construire(self._graphique_exutoire(sim, exutoire), 220),
        ]

    def _resultats_sans_ouvrage(self, sim, exutoire) -> List[ft.Control]:
        """Sans bassin d'orage : ni stockage ni débordement, seulement des débits."""
        pointe = max((y for _, y in exutoire), default=0.0)
        entete = ft.Row(
            [
                theme.etiquette(
                    theme.fr(f"Averse : {sim.hauteur_mm:.1f} mm en "
                             f"{hg.libelle_duree_precise(sim.duree_min)}"),
                    theme.BLEU, theme.BLEU_CLAIR, ft.Icons.WATER_DROP_OUTLINED),
                theme.etiquette(f"T = {sim.periode_retour} ans", theme.ARDOISE,
                                theme.GRIS_CLAIR, ft.Icons.EVENT_REPEAT),
                theme.etiquette(
                    theme.fr(f"Ruisselé : {sim.volume_ruissele_m3:.1f} m³"), theme.GRIS,
                    theme.GRIS_CLAIR, ft.Icons.SHOWER),
                theme.etiquette(
                    theme.fr(f"Pointe à l'exutoire : {pointe:.1f} l/s"), theme.VERT,
                    theme.VERT_CLAIR, ft.Icons.FOREST),
            ],
            wrap=True, spacing=8, run_spacing=8,
        )
        return [
            entete,
            theme.message("Projet sans bassin d'orage : le ruissellement de chaque bassin "
                          "versant rejoint directement l'exutoire, sans laminage ni "
                          "stockage.", "info"),
            graphiques.construire(self._graphique_exutoire(sim, exutoire), 240),
        ]

    def _fenetre(self, sim) -> float:
        """Fenêtre de temps commune au remplissage des ouvrages et au débit à
        l'exutoire : peu après la fin de toute activité, pas à la fin de la
        simulation (40 h pour un réseau vide après 20 h)."""
        cle = (id(sim), sim.duree_min)
        if getattr(self, "_fenetre_cache", (None, 0.0))[0] != cle:
            series = [charts.Serie(o.nom, hg.courbe_volume(r), charts.BLEU)
                      for o, r in sim.resultats]
            series.append(charts.Serie("q", self._courbe_exutoire(sim), charts.VERT))
            self._fenetre_cache = (cle, charts.fin_d_activite(series))
        return self._fenetre_cache[1]

    def _courbe_exutoire(self, sim) -> List[tuple]:
        """Débit à l'exutoire pour l'averse simulée, tracé sans paliers.

        Même calcul que la fenêtre « Débits » de l'exutoire : hydrogrammes
        exacts des bassins versants directs, rejets des ouvrages terminaux.
        """
        try:
            res = hg.exutoire(self.etat.systeme, [sim.duree_min], sim.periode_retour)
            return list(res.courbes[hg.DEBIT][0].points)
        except Exception:
            return []

    def _graphique_niveaux(self, sim) -> charts.Graphique:
        """Le remplissage de chaque ouvrage sur le même axe de temps."""
        couleurs = (charts.BLEU, charts.VERT, charts.ORANGE, charts.VIOLET, charts.ROUGE,
                    charts.GRIS)
        series = []
        for i, (ouvrage, res) in enumerate(sim.resultats):
            series.append(charts.Serie(ouvrage.nom, hg.courbe_volume(res),
                                       couleurs[i % len(couleurs)]))
        g = charts.Graphique(
            titre="Remplissage des bassins du réseau",
            axe_x="Temps [min]",
            axe_y="Volume stocké [m³]",
            series=charts.couper(series, self._fenetre(sim)),
            reperes=[charts.Repere(sim.duree_min, "Fin de la pluie", charts.GRIS,
                                   vertical=True)],
        )
        return g

    def _graphique_exutoire(self, sim, points=None) -> charts.Graphique:
        """Ce que le réseau rejette réellement au milieu naturel.

        Les points venaient des paliers de calcul, reliés sans repasser par
        zéro : une pente fictive partait de l'origine jusqu'à l'arrivée de
        l'eau, et la courbe montait en escalier. Elle est désormais exacte."""
        if points is None:
            points = self._courbe_exutoire(sim)
        if not points:
            points = [(0.0, 0.0), (sim.duree_min, 0.0)]
        points = charts.couper([charts.Serie("q", list(points), charts.VERT)],
                               self._fenetre(sim))[0].points
        return charts.Graphique(
            titre="Débit rejeté à l'exutoire",
            axe_x="Temps [min]",
            axe_y="Débit [l/s]",
            series=[charts.Serie("Rejet au milieu naturel", points, charts.VERT, aire=True)],
            reperes=[charts.Repere(sim.duree_min, "Fin de la pluie", charts.GRIS,
                                   vertical=True)],
        )

    # --------------------------------------------------------------- rendu
    def resultats(self) -> List[ft.Control]:
        if self.etat.systeme.aire_ponderee_m2 <= 0:
            return [theme.message(
                "Encodez au moins une surface dans l'onglet « Bassins versants » pour "
                "construire la synthèse du réseau.", "info")]
        return [self._tuiles()]

    def construire(self) -> List[ft.Control]:
        self.zone.controls = self.resultats()
        blocs: List[ft.Control] = [
            theme.section("Vue d'ensemble du système", self.zone, ft.Icons.INSIGHTS,
                          "Surfaces, volumes, pluie la plus défavorable et vidange maximale"
                          if self.mode == "simulation" else
                          "Surfaces, volumes, pluie dimensionnante et vidange maximale"),
            theme.section("Schéma du réseau", self._schema(), ft.Icons.SCHEMA,
                          "De l'amont vers l'exutoire · le rapport PDF reprend le même schéma"),
        ]
        if self.etat.systeme.aire_ponderee_m2 > 0:
            blocs.append(theme.section("Simulation du système complet", self._simulateur(),
                                       ft.Icons.SCIENCE,
                                       "Tous les ouvrages pour la même averse"
                                       if self.etat.systeme.ouvrages else
                                       "Tous les bassins versants pour la même averse"))
        return blocs
