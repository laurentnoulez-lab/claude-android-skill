"""Vue « Bassin » : encodage de l'ouvrage et simulation complète."""

from __future__ import annotations

from typing import List

import flet as ft

from ...core import hydro, hydrogrammes as hg, rainfall, simulation
from ...core.model import LIBELLES_SCENARIOS
from ...reports import charts
from .. import graphiques, theme
from ..composants import barre_ouvrage
from .base import Vue


class VueBassin(Vue):
    exige_ouvrage = True
    titre = "Bassin réel"
    icone = ft.Icons.WATER_DAMAGE
    sous_titre = "Ouvrage tel qu'il sera construit · simulation"

    # ------------------------------------------------------------ formulaire
    def _formulaire(self) -> ft.Control:
        p = self.etat.projet
        b = self.etat.bassin

        def maj(champ: str):
            def _f(v: float) -> None:
                setattr(b, champ, v)
                self.etat.invalider()
            return _f

        def maj_charge(v: float) -> None:
            p.hauteur_charge_m = v
            self.etat.invalider()

        def maj_k(v: float) -> None:
            # Zéro (ou champ vidé) rend la main au dimensionnement : reprendre
            # son hypothèse doit rester possible sans être imposé.
            b.k_infiltration_ms = v if v > 0 else None
            self.etat.invalider()

        return ft.ResponsiveRow(
            [
                theme.champ_nombre("Volume tampon total", b.volume_total_m3, maj("volume_total_m3"),
                                   "m³", "jusqu'au trop-plein", on_valide=self.maj_resultats,
                                   col={"xs": 12, "sm": 6, "md": 3},
                                   domaine="volume_total_m3"),
                theme.champ_nombre("Volume sous l'ajutage", b.volume_sous_ajutage_m3,
                                   maj("volume_sous_ajutage_m3"), "m³", "volume mort",
                                   on_valide=self.maj_resultats, col={"xs": 12, "sm": 6, "md": 3},
                                   domaine="volume_sous_ajutage_m3"),
                theme.champ_nombre("Surface d'infiltration", b.surface_dispersion_m2,
                                   maj("surface_dispersion_m2"), "m²",
                                   "fond infiltrant de l'ouvrage construit",
                                   on_valide=self.maj_resultats, col={"xs": 12, "sm": 6, "md": 3},
                                   domaine="surface_dispersion_m2"),
                *theme.champs_convertis(
                    "Débit d'ajutage", "l/s", b.debit_ajutage_ls,
                    "soit", "l/s/ha",
                    (10000.0 / p.aire_raccordee_m2) if p.aire_raccordee_m2 > 0 else None,
                    maj("debit_ajutage_ls"), on_valide=self.maj_resultats,
                    aide_a="orifice calibré",
                    aide_b=f"rapporté aux {p.aire_raccordee_m2:.0f} m² raccordés",
                    indisponible_b="encodez d'abord les surfaces incidentes",
                    decimales_a=3, decimales_b=2, domaine="debit_ajutage_ls",
                    col_a={"xs": 12, "sm": 6, "md": 3}, col_b={"xs": 12, "sm": 6, "md": 3}),
                *theme.champs_convertis(
                    "Vitesse d'infiltration K", "m/s", p.k_bassin_ms,
                    "soit", "mm/h", 3600000.0, maj_k, on_valide=self.maj_resultats,
                    aide_a=("essai en fond de fouille" if b.k_propre else
                            ("K du sol de l'ouvrage · 0 pour y revenir" if self.mode
                             else "repris du dimensionnement · 0 pour y revenir")),
                    aide_b="équivalent, modifiable aussi",
                    decimales_a=8, decimales_b=2, domaine="k_infiltration_ms",
                    col_a={"xs": 12, "sm": 6, "md": 3}, col_b={"xs": 12, "sm": 6, "md": 3}),
                theme.champ_nombre("Charge sur l'ajutage", p.hauteur_charge_m, maj_charge, "m",
                                   "axe de l'orifice → trop-plein", on_valide=self.maj_resultats,
                                   col={"xs": 12, "sm": 6, "md": 3},
                                   domaine="hauteur_charge_m"),
            ],
            spacing=12,
            run_spacing=12,
        )

    def _reprendre(self, _=None) -> None:
        ouvrage = self.etat.ouvrage
        if ouvrage.existant:
            # Un ouvrage existant se vérifie, il ne se redimensionne pas.
            self.notifier(f"« {ouvrage.nom} » est un ouvrage existant : il ne se redimensionne "
                          "pas. Décochez « Ouvrage existant » dans l'onglet Réseau pour le "
                          "reprendre.", "alerte")
            return
        self.etat.reprendre_dimensionnement()
        self.rafraichir()
        self.notifier(theme.fr(
            f"Ouvrage projeté pré-rempli à partir du scénario retenu : "
            f"{self.etat.bassin.volume_total_m3:.1f} m³, exutoires du scénario."), "succes")

    # ------------------------------------------------------------- résultats
    def _ce_qui_manque(self) -> str:
        """Ce qui empêche la simulation, et seulement cela."""
        manque = []
        if self.etat.bassin.volume_total_m3 <= 0:
            manque.append("le volume tampon de l'ouvrage (ou « Reprendre le dimensionnement »)")
        if not self.etat.projet.a_un_apport:
            manque.append("au moins une surface dans l'onglet Bassins versants")
        return "Pour lancer la simulation, encodez " + " et ".join(manque) + "."

    def resultats(self) -> List[ft.Control]:
        p = self.etat.projet
        b = self.etat.bassin
        q_inf = simulation.debit_infiltration_ls(b.surface_dispersion_m2, p.k_bassin_ms,
                                                 p.coef_securite_infiltration)
        # Le bandeau doit rester une addition juste : quand le volume mort dépasse
        # le volume total, « 8,1 = 10,0 + 0,0 » n'est pas une approximation, c'est
        # une contrevérité affichée à l'utilisateur.
        if b.volume_total_m3 <= 0:
            # « 0,0 m³ = 20,0 m³ sous l'ajutage + 0,0 m³ au-dessus » : fausse
            # addition, sur un ouvrage qui n'est pas encore encodé.
            volumes = theme.etiquette(
                "Volume tampon total non encodé"
                + (f" ({theme.nombre(b.volume_sous_ajutage_m3, 1)} m³ prévus sous l'ajutage)"
                   if b.volume_sous_ajutage_m3 > 0 else ""),
                theme.GRIS, theme.GRIS_CLAIR, ft.Icons.STACKED_LINE_CHART)
        elif b.ajutage_au_dessus_du_trop_plein:
            volumes = theme.etiquette(
                f"Volume sous l'ajutage {theme.nombre(b.volume_sous_ajutage_m3, 1)} m³ "
                f"supérieur au volume tampon total {theme.nombre(b.volume_total_m3, 1)} m³ : "
                "orifice au-dessus du trop-plein",
                theme.ROUGE, theme.ROUGE_CLAIR, ft.Icons.ERROR)
        else:
            volumes = theme.etiquette(
                f"Volume tampon total {theme.nombre(b.volume_total_m3, 1)} m³ = "
                f"{theme.nombre(b.volume_sous_ajutage_m3, 1)} m³ sous l'ajutage + "
                f"{theme.nombre(b.volume_tampon_m3, 1)} m³ au-dessus",
                theme.BLEU, theme.BLEU_CLAIR, ft.Icons.STACKED_LINE_CHART)
        entete = ft.Row(
            [
                volumes,
                theme.etiquette(f"Q infiltration = {theme.nombre(q_inf, 3)} l/s", theme.VERT, theme.VERT_CLAIR,
                                ft.Icons.WATER_DROP),
                # Un orifice au-dessus du trop-plein ne débite jamais : l'annoncer
                # dans le débit total contredirait, sur la même ligne, le bandeau
                # rouge qui vient de le dire, et surtout le calcul.
                theme.etiquette(
                    (f"Q total = {theme.nombre(q_inf, 3)} l/s · ajutage hors service"
                     if b.ajutage_au_dessus_du_trop_plein
                     else f"Q total = {theme.nombre(q_inf + b.debit_ajutage_ls, 3)} l/s"),
                    theme.GRIS, theme.GRIS_CLAIR, ft.Icons.CALL_MERGE),
            ],
            wrap=True,
            spacing=8,
            run_spacing=8,
        )

        if not self.etat.bassin_valide:
            return [
                entete,
                theme.message(self._ce_qui_manque(), "info"),
            ]

        sim = self.etat.simulation
        couleur = theme.ROUGE if sim.debordement else (theme.ORANGE if sim.statut == "LIMITE" else theme.VERT)
        tuiles = ft.ResponsiveRow(
            [
                ft.Container(theme.tuile(f"{sim.volume_max_m3:.1f}", "Volume stocké maximum", "m³",
                                         couleur, ft.Icons.WATER), col={"xs": 12, "sm": 6, "md": 3}),
                ft.Container(theme.tuile(sim.taux_remplissage_texte, "Taux de remplissage", "%",
                                         couleur, ft.Icons.PERCENT), col={"xs": 12, "sm": 6, "md": 3}),
                ft.Container(theme.tuile(sim.temps_vidange_h_texte,
                                         sim.libelle_vidange, "",
                                         theme.ARDOISE, ft.Icons.TIMELAPSE,
                                         f"maximum admis : {p.temps_vidange_max_h:.0f} h"
                                         + (f" · {sim.debut_vidange_texte}"
                                            if sim.debut_vidange_texte else "")),
                             col={"xs": 12, "sm": 6, "md": 3}),
                ft.Container(theme.tuile(f"{sim.volume_debordement_m3:.2f}", "Volume débordé", "m³",
                                         theme.ROUGE if sim.debordement else theme.GRIS,
                                         ft.Icons.OUTBOX), col={"xs": 12, "sm": 6, "md": 3}),
            ],
            spacing=12,
            run_spacing=12,
        )

        details = ft.Row(
            [
                theme.etiquette_statut(sim.statut),
                theme.etiquette(theme.fr(f"Pluie critique : {sim.hauteur_pluie_mm:.1f} mm en "
                                         f"{sim.duree_pluie_min:.0f} min"), theme.BLEU, theme.BLEU_CLAIR,
                                ft.Icons.WATER_DROP_OUTLINED),
                theme.etiquette(theme.fr(f"Volume ruisselé : {sim.volume_ruissele_m3:.1f} m³"), theme.GRIS,
                                theme.GRIS_CLAIR, ft.Icons.SHOWER),
                theme.etiquette(f"T = {p.periode_retour} ans", theme.ARDOISE, theme.GRIS_CLAIR,
                                ft.Icons.EVENT_REPEAT),
            ],
            wrap=True,
            spacing=8,
            run_spacing=8,
        )

        avis: List[ft.Control] = []
        amonts = self.etat.systeme.amonts_directs(self.etat.ouvrage.id)
        if amonts:
            avis.append(theme.message(
                theme.fr(
                    "Apport des bassins d'orage amont ("
                    + ", ".join(f"« {o.nom} »" for o in amonts)
                    + f") : {sim.volume_amont_m3:.1f} m³ sous la pluie simulée "
                      f"({hydro.formater_duree(sim.duree_pluie_min)}), pointe "
                      f"{sim.q_amont_max_ls:.2f} l/s. " + sim.commentaire_amont
                      + (" Les raccordements se règlent dans la sous-plaquette « Réseau »."
                         if self.mode else
                         " Les raccordements se règlent dans l'onglet « Réseau ».")), "info"))
        if sim.debordement:
            avis.append(theme.message(
                f"Le bassin déborde de {sim.volume_debordement_m3:.2f} m³ pour la pluie de projet "
                f"({p.periode_retour} ans). Augmentez le volume, la surface de dispersion "
                "ou le débit d'ajutage.", "erreur"))
        elif sim.taux_remplissage > simulation.SEUIL_LIMITE:
            avis.append(theme.message(
                "L'ouvrage est rempli à plus de 95 % : il n'y a pratiquement pas de marge.", "alerte"))
        else:
            avis.append(theme.message(
                f"L'ouvrage absorbe la pluie de projet avec {(1 - sim.taux_remplissage) * 100:.0f} % "
                "de réserve.", "succes"))
        if sim.temps_vidange_h > p.temps_vidange_max_h:
            avis.append(theme.message(
                f"Temps de vidange de {theme.duree_h(sim.temps_vidange_h)} supérieur au "
                f"maximum admis ({p.temps_vidange_max_h:.0f} h)"
                + (f", {sim.precision_vidange}." if sim.vidange_apres_ruissellement else "."),
                "alerte"))
        if sim.note_volume_mort:
            avis.append(theme.message(sim.note_volume_mort, "info"))
        # Le pont avec le dimensionnement : l'ouvrage minimal du scénario, et ce
        # qui en sépare l'ouvrage projeté.
        fiche = self.etat.fiche(self.etat.ouvrage.id)
        if fiche is not None and fiche.minimum_defini and not self.mode:
            if fiche.note_ouvrage_projete:
                avis.append(theme.message(fiche.note_ouvrage_projete, "info"))
            else:
                avis.append(theme.message(
                    theme.fr(f"Ouvrage minimal du dimensionnement (scénario "
                             f"« {LIBELLES_SCENARIOS[self.etat.ouvrage.scenario]} ») : "
                             f"{fiche.volume_minimal_m3:.1f} m³ ; l'ouvrage projeté en suit les "
                             f"hypothèses."), "info"))

        return [
            entete,
            theme.section("Simulation de l'ouvrage" if self.mode else
                          "Simulation de l'ouvrage projeté",
                          ft.Column([details, tuiles] + avis, spacing=14),
                          ft.Icons.SCIENCE,
                          "Tel qu'il est encodé, sous la pluie de projet la plus défavorable "
                          "pour lui (intensité constante)"),
            theme.section("Remplissage et vidange",
                          ft.Column(
                              [
                                  graphiques.construire(self._graphique_niveau(sim), 280),
                                  ft.Divider(height=18),
                                  graphiques.construire(self._graphique_debits(sim), 220),
                              ],
                              spacing=10),
                          ft.Icons.SHOW_CHART),
            theme.section("Simuler une ou plusieurs pluies", self._simulateur_manuel(), ft.Icons.TUNE,
                          "Cochez les durées à comparer, puis lancez la simulation"),
        ]

    def construire(self) -> List[ft.Control]:
        self.zone.controls = self.resultats()
        return [
            self.bloc_derive(lambda: barre_ouvrage(self)),
            theme.section(
                "Ouvrage existant figé — caractéristiques réelles"
                if self.mode == "dimensionnement" else "Caractéristiques de l'ouvrage",
                ft.Column(
                    [
                        self._formulaire(),
                        ft.Row(
                            ([] if self.mode else [
                                theme.bouton_secondaire("Reprendre le dimensionnement",
                                                        ft.Icons.DOWNLOAD_DONE, self._reprendre),
                            ]) + [
                                theme.bouton_secondaire("Recalculer", ft.Icons.REFRESH,
                                                        lambda _: self.maj_resultats()),
                            ],
                            wrap=True,
                            spacing=10,
                        ),
                    ] + ([] if self.mode else [
                        ft.Text("« Reprendre le dimensionnement » donne à l'ouvrage projeté les "
                                "exutoires du scénario retenu et son volume minimal + 10 % "
                                "(davantage si de l'eau reste sous l'axe de l'ajutage).",
                                size=11.5, color=theme.GRIS, no_wrap=False),
                    ]) + [
                    ],
                    spacing=14,
                ),
                ft.Icons.ARCHITECTURE,
                "Bassin, noue, puits perdu, structure alvéolaire…",
            ),
            self.zone,
        ]

    # ------------------------------------------------------------------
    def _graphique_niveau(self, sim) -> charts.Graphique:
        b = self.etat.bassin
        g = charts.Graphique(
            titre="Niveau de remplissage du bassin",
            axe_x="Temps [min]",
            axe_y="Volume stocké [m³]",
            series=charts.couper([charts.Serie("Volume stocké", hg.courbe_volume(sim),
                                 charts.BLEU, aire=True)], charts.fenetre_simulation(sim)),
            reperes=[charts.Repere(b.volume_total_m3, theme.nombre(b.volume_total_m3, 1, "m³ de capacité"), charts.ROUGE)],
        )
        if b.volume_sous_ajutage_m3 > 0:
            g.reperes.append(charts.Repere(b.volume_sous_ajutage_m3,
                                           theme.nombre(b.volume_sous_ajutage_m3, 1, "m³ · axe de l'ajutage"),
                                           charts.VIOLET))
        g.reperes.append(charts.Repere(sim.duree_pluie_min, "Fin de la pluie", charts.GRIS, vertical=True))
        return g

    def _graphique_debits(self, sim) -> charts.Graphique:
        g = charts.Graphique(
            titre="Débits entrant et sortant",
            axe_x="Temps [min]",
            axe_y="Débit [l/s]",
            series=charts.couper(charts.series_debits(sim), charts.fenetre_simulation(sim)),
        )
        g.reperes.append(charts.Repere(sim.duree_pluie_min, "Fin de la pluie", charts.GRIS,
                                       vertical=True))
        return g

    # ----------------------------------------------------- simulation manuelle
    def _durees_choisies(self) -> List[float]:
        """Durées cochées, initialisées sur la plus proche de l'événement critique.

        La durée critique issue du balayage n'est pas forcément tabulée : on
        retient la durée normalisée la plus proche, sans quoi aucune case ne
        serait cochée au premier affichage.
        """
        if getattr(self, "_selection_durees", None) is None:
            depart = self.etat.simulation.duree_pluie_min if self.etat.simulation else 60.0
            proche = min(rainfall.QDF_DURATIONS_MIN, key=lambda d: abs(d - depart))
            self._selection_durees = {float(proche)}
        return sorted(self._selection_durees)

    def _simulateur_manuel(self) -> ft.Control:
        etat = self.etat
        zone = ft.Column(spacing=10)
        choisies = set(self._durees_choisies())

        recurrence = ft.Dropdown(
            label="Période de retour",
            value=str(etat.projet.periode_retour),
            options=[ft.dropdown.Option(str(rp), f"{rp} ans") for rp in rainfall.RETURN_PERIODS],
            dense=True,
            border_radius=10,
        )

        def basculer(duree: float):
            def _f(e: ft.ControlEvent) -> None:
                if e.control.selected:
                    self._selection_durees.add(duree)
                else:
                    self._selection_durees.discard(duree)
            return _f

        puces = ft.Row(
            [
                ft.Chip(
                    label=ft.Text(libelle, size=12),
                    selected=float(duree) in choisies,
                    on_select=basculer(float(duree)),
                    show_checkmark=True,
                )
                for duree, libelle in zip(rainfall.QDF_DURATIONS_MIN, rainfall.QDF_DURATION_LABELS)
            ],
            wrap=True, spacing=6, run_spacing=6,
        )

        def tout(valeur: bool):
            def _f(_=None) -> None:
                self._selection_durees = ({float(d) for d in rainfall.QDF_DURATIONS_MIN}
                                          if valeur else set())
                self.rafraichir()
            return _f

        def lancer(_=None) -> None:
            durees = sorted(self._selection_durees)
            if not durees:
                zone.controls = [theme.message("Cochez au moins une durée de pluie.", "info")]
                try:
                    zone.update()
                except Exception:
                    pass
                return
            rp = int(recurrence.value)
            src = rainfall.SourcePluie(etat.projet.commune_ins, rp, etat.projet.source_pluie)
            resultats = []
            for duree in durees:
                hauteur = src.hauteur(duree)
                apport = simulation.hydrogramme_amont(etat.projet, hauteur, duree)
                resultats.append(
                    (duree, hauteur,
                     simulation.simuler(etat.projet, etat.bassin, hauteur, duree, apport=apport)))
            zone.controls = self._resultats_multiples(resultats)
            try:
                zone.update()
            except Exception:
                pass

        return ft.Column(
            [
                ft.Text("Durées de pluie à simuler", size=12, weight=ft.FontWeight.W_600),
                puces,
                ft.Row(
                    [
                        theme.bouton_secondaire("Tout cocher", ft.Icons.DONE_ALL, tout(True)),
                        theme.bouton_secondaire("Tout décocher", ft.Icons.REMOVE_DONE, tout(False)),
                    ],
                    wrap=True, spacing=8,
                ),
                ft.ResponsiveRow(
                    [
                        ft.Container(recurrence, col={"xs": 12, "sm": 6, "md": 4}),
                        ft.Container(theme.bouton_principal("Simuler", ft.Icons.PLAY_ARROW, lancer),
                                     col={"xs": 12, "sm": 6, "md": 4}),
                    ],
                    spacing=12, run_spacing=12,
                    vertical_alignment=ft.CrossAxisAlignment.CENTER,
                ),
                zone,
            ],
            spacing=12,
        )

    def _resultats_multiples(self, resultats) -> List[ft.Control]:
        """Tableau comparatif des durées simulées, puis courbe de la plus défavorable."""
        lignes = []
        for duree, hauteur, res in resultats:
            couleur, fond = theme.COULEURS_STATUT.get(res.statut, (theme.GRIS, theme.GRIS_CLAIR))
            lignes.append(
                ft.DataRow(cells=[
                    ft.DataCell(ft.Text(hydro.formater_duree(duree), size=12,
                                        weight=ft.FontWeight.W_600)),
                    ft.DataCell(ft.Text(theme.nombre(hauteur, 1), size=12)),
                    ft.DataCell(ft.Text(theme.nombre(res.volume_max_m3, 1), size=12)),
                    ft.DataCell(ft.Text(res.taux_remplissage_texte, size=12)),
                    ft.DataCell(ft.Text(theme.nombre(res.volume_debordement_m3, 2), size=12,
                                        color=theme.ROUGE if res.debordement else None)),
                    ft.DataCell(ft.Text(res.temps_vidange_h_texte, size=12)),
                    ft.DataCell(ft.Container(
                        ft.Text(theme.LIBELLES_STATUT.get(res.statut, res.statut), size=11,
                                color=couleur, weight=ft.FontWeight.W_700),
                        bgcolor=fond, padding=ft.padding.symmetric(3, 8), border_radius=8)),
                ])
            )
        tableau = theme.tableau_defilant(
            ft.DataTable(
                columns=theme.entete_tableau(
                    ["Durée", "Pluie [mm]", "Pointe [m³]", "Remplissage [%]",
                     "Débordement [m³]", "Vidange", "Statut"]),
                rows=lignes,
                column_spacing=18,
                heading_row_height=38,
                data_row_max_height=42,
                divider_thickness=0.4,
            )
        )
        pire = max(resultats, key=lambda r: (r[2].volume_debordement_m3, r[2].volume_max_m3))
        controles: List[ft.Control] = [tableau]
        amont = pire[2].volume_amont_m3
        if amont > 0:
            controles.append(theme.etiquette(
                f"Apport des bassins d'orage amont : {theme.nombre(amont, 1)} m³ "
                f"(pointe {theme.nombre(pire[2].q_amont_max_ls, 2)} l/s)",
                theme.BLEU, theme.BLEU_CLAIR, ft.Icons.MERGE))
        controles.append(ft.Text(
            f"Courbe de la pluie la plus défavorable : {hydro.formater_duree(pire[0])}",
            size=12, weight=ft.FontWeight.W_600))
        controles.append(graphiques.construire(self._graphique_niveau(pire[2]), 240))
        return controles
