"""Plaquette « Synthèse » (version 4.0) : le dimensionnement et la simulation,
côte à côte et chacun nommé.

Le dimensionnement donne les ouvrages minimaux ; la simulation, le comportement
du système encodé. Un même ouvrage (même identifiant) peut figurer dans les
deux : le rapprochement final dit si l'ouvrage encodé atteint son minimum.
"""

from __future__ import annotations

from typing import List

import flet as ft

from ...core import hydro, reseau
from ...core.model import LIBELLES_SCENARIOS
from ...formats import heures_minutes
from ...reports import schema as schema_module
from .. import schema_flet, theme
from .base import Vue


def _tableau(entetes, lignes) -> ft.Control:
    return theme.tableau_defilant(ft.DataTable(
        columns=theme.entete_tableau(entetes),
        rows=[ft.DataRow(cells=[c if isinstance(c, ft.DataCell) else
                                ft.DataCell(ft.Text(str(c), size=12)) for c in ligne])
              for ligne in lignes],
        column_spacing=16, heading_row_height=38, data_row_max_height=44,
        divider_thickness=0.4))


class VueSyntheseProjet(Vue):
    titre = "Synthèse"
    icone = ft.Icons.INSIGHTS
    sous_titre = "Dimensionnement et simulation, côte à côte"

    def construire(self) -> List[ft.Control]:
        self.zone.controls = self.resultats()
        return [self.zone]

    # ---------------------------------------------------------- dimensionnement
    def _dimensionnement(self) -> List[ft.Control]:
        dim = self.etat.reseau_dimensionnement
        fiches = self.etat.fiches_de(reseau.DIMENSIONNEMENT)
        a_dim = [f for f in fiches if not f.ouvrage.existant]
        figes = [f for f in fiches if f.ouvrage.existant]
        defini = all(f.minimum_defini for f in a_dim)
        cumul = sum(f.volume_minimal_m3 for f in a_dim)
        vidange = max((f.resultat.temps_vidange_h for f in a_dim if f.minimum_defini),
                      default=0.0)
        tuiles = ft.ResponsiveRow([
            ft.Container(theme.tuile(str(len(a_dim)), "Ouvrages à dimensionner", "",
                                     theme.BLEU, ft.Icons.WATER_DAMAGE,
                                     f"{len(figes)} existant(s) figé(s)" if figes else
                                     "aucun ouvrage figé"),
                         col={"xs": 12, "sm": 6, "md": 4}),
            ft.Container(theme.tuile(theme.nombre(cumul, 1) if defini and a_dim else "—",
                                     "Volume minimal cumulé", "m³", theme.BLEU, ft.Icons.RULE,
                                     "ouvrages minimaux, de l'amont vers l'aval"
                                     if defini else reseau.motif_sans_minimum(a_dim)),
                         col={"xs": 12, "sm": 6, "md": 4}),
            ft.Container(theme.tuile(heures_minutes(vidange) if a_dim else "—",
                                     "Vidange la plus longue", "",
                                     theme.ROUGE if vidange > dim.temps_vidange_max_h
                                     else theme.ARDOISE, ft.Icons.TIMELAPSE,
                                     theme.fr(f"ouvrages minimaux · maximum admis "
                                              f"{dim.temps_vidange_max_h:.0f} h")),
                         col={"xs": 12, "sm": 6, "md": 4}),
        ], spacing=12, run_spacing=12)
        lignes = []
        for f in fiches:
            o, res = f.ouvrage, f.resultat
            if o.existant:
                sim = f.simulation
                lignes.append([o.nom, "existant figé",
                               theme.nombre(o.etude.bassin.volume_total_m3, 1) + " (réel)",
                               "—", sim.temps_vidange_h_texte if sim else "—",
                               theme.fr(f"déborde de {sim.volume_debordement_m3:.1f} m³")
                               if sim is not None and sim.debordement else "pris tel quel"])
            else:
                lignes.append([o.nom, LIBELLES_SCENARIOS[o.scenario].split(" (")[0],
                               f.volume_minimal_texte,
                               res.duree_critique_hm if res.dimensionnable else "—",
                               res.temps_vidange_hm,
                               "conforme" if res.conforme else "vidange trop longue"])
        tableau = _tableau(["Bassin d'orage", "Scénario ou rôle", "V minimal [m³]",
                            "Pluie critique", "Vidange", "Remarque"], lignes)
        schema = schema_module.construire(dim, fiches, mode=reseau.DIMENSIONNEMENT)
        return [theme.section(
            "Dimensionnement — ouvrages minimaux",
            ft.Column([tuiles, tableau, schema_flet.construire(schema, 0.8)], spacing=12),
            ft.Icons.CALCULATE,
            "Caractéristiques minimales pour que le système fonctionne")]

    # ----------------------------------------------------------------- simulation
    def _simulation(self) -> List[ft.Control]:
        sim_reseau = self.etat.reseau_simulation
        fiches = self.etat.fiches_de(reseau.SIMULATION)
        if not sim_reseau.ouvrages:
            return [theme.section("Simulation — système encodé", theme.message(
                "Aucun bassin d'orage dans le réseau de simulation.", "info"),
                ft.Icons.SCIENCE)]
        systeme = reseau.simuler_evenement_critique(sim_reseau) \
            if sim_reseau.aire_ponderee_m2 > 0 else None
        debordants = [f for f in fiches if not f.suffisant and f.volume_encode_m3 > 0]
        tuiles = ft.ResponsiveRow([
            ft.Container(theme.tuile(theme.nombre(sim_reseau.volume_total_m3, 1),
                                     "Volume encodé total", "m³", theme.ARDOISE,
                                     ft.Icons.INVENTORY_2,
                                     f"{len(sim_reseau.ouvrages)} ouvrage(s)"),
                         col={"xs": 12, "sm": 6, "md": 4}),
            ft.Container(theme.tuile(str(len(debordants)), "Ouvrages qui débordent", "",
                                     theme.ROUGE if debordants else theme.VERT,
                                     ft.Icons.FACT_CHECK,
                                     "chacun sous sa propre averse critique"),
                         col={"xs": 12, "sm": 6, "md": 4}),
            ft.Container(theme.tuile(
                theme.nombre(systeme.hauteur_mm, 1) if systeme else "—",
                "Pluie la plus défavorable du système", "mm", theme.BLEU,
                ft.Icons.WATER_DROP_OUTLINED,
                (f"{hydro.formater_duree(systeme.duree_min)} · T = {systeme.periode_retour} ans"
                 if systeme else "")),
                         col={"xs": 12, "sm": 6, "md": 4}),
        ], spacing=12, run_spacing=12)
        lignes = []
        for f in fiches:
            s = f.simulation
            couleur, fond = theme.COULEURS_STATUT.get(f.statut, (theme.GRIS, theme.GRIS_CLAIR))
            lignes.append([
                f.nom,
                ft.DataCell(ft.Container(
                    ft.Text(theme.LIBELLES_STATUT.get(f.statut, f.statut), size=11,
                            color=couleur, weight=ft.FontWeight.W_700),
                    bgcolor=fond, padding=ft.padding.symmetric(3, 8), border_radius=8)),
                theme.nombre(f.volume_encode_m3, 1),
                theme.nombre(f.volume_requis_projete_m3, 1) if f.minimum_defini else "—",
                s.taux_remplissage_texte if s else "—",
                s.temps_vidange_h_texte if s else "—"])
        tableau = _tableau(["Bassin d'orage", "Statut", "V encodé [m³]", "V requis [m³]",
                            "Remplissage [%]", "Vidange"], lignes)
        schema = schema_module.construire(sim_reseau, fiches, mode=reseau.SIMULATION)
        return [theme.section(
            "Simulation — système encodé",
            ft.Column([tuiles, tableau, schema_flet.construire(schema, 0.8)], spacing=12),
            ft.Icons.SCIENCE, "Comportement des ouvrages tels qu'ils sont encodés")]

    # ------------------------------------------------------------ rapprochement
    def _rapprochement(self) -> List[ft.Control]:
        dims = {f.ouvrage.id: f for f in self.etat.fiches_de(reseau.DIMENSIONNEMENT)}
        lignes = []
        for f in self.etat.fiches_de(reseau.SIMULATION):
            d = dims.get(f.ouvrage.id)
            if d is None or d.ouvrage.existant or not d.minimum_defini:
                continue
            ecart = f.volume_encode_m3 - d.volume_minimal_m3
            lignes.append([f.nom, theme.nombre(d.volume_minimal_m3, 1),
                           theme.nombre(f.volume_encode_m3, 1),
                           theme.fr(f"{ecart:+.1f}"),
                           "atteint" if ecart >= -0.05 else "en dessous du minimal"])
        if not lignes:
            return []
        return [theme.section(
            "Rapprochement", ft.Column([
                _tableau(["Bassin d'orage", "Minimal (dimensionnement) [m³]",
                          "Encodé (simulation) [m³]", "Écart [m³]", "Encodé / minimal"],
                         lignes),
                ft.Text("Pour chaque ouvrage présent dans les deux réseaux. Le minimal suppose "
                        "les exutoires du scénario ; l'ouvrage encodé peut en avoir d'autres "
                        "(volume sous l'axe, K propre) : c'est la simulation qui dit s'il tient.",
                        size=11, color=theme.GRIS, no_wrap=False)], spacing=6),
            ft.Icons.COMPARE_ARROWS, "Ouvrage minimal et ouvrage encodé, même identifiant")]

    def resultats(self) -> List[ft.Control]:
        if self.etat.systeme.aire_ponderee_m2 <= 0:
            return [theme.message("Aucune surface encodée : commencez par la plaquette "
                                  "« Bassins versants ».", "info")]
        blocs: List[ft.Control] = []
        for partie in (self._dimensionnement, self._simulation, self._rapprochement):
            try:
                blocs += partie()
            except Exception as exc:     # une partie en panne ne masque pas les autres
                blocs.append(theme.message(f"Section indisponible : {exc}", "erreur"))
        return blocs
