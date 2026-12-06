"""Plaquettes « Dimensionnement » et « Simulation » (version 4.0).

Chaque module a son propre réseau de bassins d'orage et ses sous-plaquettes :
réseau, ouvrage, table QDF… Les bassins versants et les données du projet leur
sont communs. Le module délègue l'affichage à des vues ordinaires, placées dans
le mode du module : il ne fait que choisir laquelle montrer et basculer l'état
de l'application sur son réseau.
"""

from __future__ import annotations

from typing import Callable, List, Optional, Sequence, Tuple

import flet as ft

from .. import theme
from .base import Vue

#: (libellé, icône, vue — ou fonction qui choisit la vue selon l'ouvrage étudié)
SousPlaquette = Tuple[str, str, Callable[[], Vue]]


class VueModule(Vue):
    """Plaquette à sous-plaquettes, liée à l'un des deux réseaux."""

    module = ""
    #: Phrase qui dit, en tête de la plaquette, à quoi sert le module.
    objet = ""

    def __init__(self, page, etat, sous_plaquettes: Sequence[SousPlaquette]):
        super().__init__(page, etat)
        self.sous_plaquettes = list(sous_plaquettes)
        self.courante = 0
        self._vue: Optional[Vue] = None

    # -- navigation --------------------------------------------------------
    @property
    def libelles(self) -> List[str]:
        return [libelle for libelle, _, _ in self.sous_plaquettes]

    def vue_courante(self) -> Vue:
        return self.sous_plaquettes[self.courante][2]()

    def choisir(self, libelle_ou_index) -> None:
        """Ouvre une sous-plaquette, par son libellé ou son rang."""
        if isinstance(libelle_ou_index, int):
            rang = libelle_ou_index
        else:
            rang = self.libelles.index(libelle_ou_index)
        self.courante = max(0, min(rang, len(self.sous_plaquettes) - 1))
        if self.affichee:
            self.rafraichir()

    def signature(self) -> tuple:
        etat = self.etat
        ouvrage = etat.ouvrage if etat.systeme.ouvrages else None
        # La sous-plaquette « Ouvrage » change de nature quand l'ouvrage étudié
        # est figé ou ne l'est plus.
        return (self.courante, etat.systeme.ouvrage_courant,
                getattr(ouvrage, "existant", None), len(etat.ouvrages))

    # -- affichage -----------------------------------------------------------
    def _barre(self) -> ft.Control:
        boutons: List[ft.Control] = []
        for rang, (libelle, icone, _) in enumerate(self.sous_plaquettes):
            actif = rang == self.courante
            boutons.append(ft.Container(
                ft.Row([ft.Icon(icone, size=17, color=ft.Colors.WHITE if actif else ft.Colors.PRIMARY),
                        ft.Text(libelle, size=13, weight=ft.FontWeight.W_600,
                                color=ft.Colors.WHITE if actif else None)],
                       spacing=6, tight=True),
                padding=ft.padding.symmetric(8, 14), border_radius=20,
                bgcolor=theme.BLEU if actif else ft.Colors.SURFACE_CONTAINER_HIGHEST,
                border=ft.border.all(1, theme.BLEU if actif else ft.Colors.OUTLINE_VARIANT),
                on_click=lambda _, r=rang: self.choisir(r),
                tooltip=libelle, data=libelle))
        return ft.Column([
            ft.Text(self.objet, size=12, color=theme.GRIS, no_wrap=False),
            ft.Row(boutons, wrap=True, spacing=8, run_spacing=8),
        ], spacing=8)

    def construire(self) -> List[ft.Control]:
        self.etat.choisir_module(self.module)
        if self._vue is not None:
            self._vue.masquer()
        self._vue = self.vue_courante()
        contenu = self._vue.afficher()
        return [self._barre(), contenu]

    def masquer(self) -> None:
        super().masquer()
        if self._vue is not None:
            self._vue.masquer()

    def _sur_modification(self) -> None:
        # La sous-plaquette se recalcule elle-même ; le module ne se reconstruit
        # que si elle doit changer (autre ouvrage, ouvrage figé ou non).
        if not self.affichee:
            return
        if not self._fenetre_au_premier_plan():
            # Une autre fenêtre a la main : ne pas basculer le module commun.
            self.perimee = True
            return
        if self._signature is not None and self._signature != self.signature():
            self.rafraichir()

    def _sur_calcul(self) -> None:
        pass

    def maj_resultats(self) -> None:
        if self._vue is not None:
            self._vue.maj_resultats()


class VueModuleDimensionnement(VueModule):
    titre = "Dimensionnement"
    icone = ft.Icons.CALCULATE
    sous_titre = "Ouvrages minimaux du réseau"
    module = "dimensionnement"
    objet = ("Détermine les caractéristiques minimales pour que le système fonctionne : "
             "chaque bassin d'orage à dimensionner prend la forme de son ouvrage minimal, "
             "de l'amont vers l'aval ; un ouvrage existant figé est pris tel qu'il est.")

    def __init__(self, page, etat):
        from .ajutage import VueAjutage
        from .bassin import VueBassin
        from .dimensionnement import VueDimensionnement
        from .qdf import VueTableQDF
        from .reseau import VueReseau

        self.vue_reseau = VueReseau(page, etat, mode=self.module)
        self.vue_ouvrage = VueDimensionnement(page, etat)
        self.vue_existant = VueBassin(page, etat)
        self.vue_ajutage = VueAjutage(page, etat)
        self.vue_qdf = VueTableQDF(page, etat)
        for vue in (self.vue_ouvrage, self.vue_existant, self.vue_ajutage, self.vue_qdf):
            vue.mode = self.module

        def ouvrage() -> Vue:
            # Un ouvrage figé ne se dimensionne pas : on règle ses
            # caractéristiques réelles et l'on voit son comportement.
            if etat.systeme.ouvrages and etat.ouvrage.existant:
                return self.vue_existant
            return self.vue_ouvrage

        super().__init__(page, etat, [
            ("Réseau", ft.Icons.ACCOUNT_TREE, lambda: self.vue_reseau),
            ("Ouvrage", ft.Icons.ARCHITECTURE, ouvrage),
            ("Ajutage", ft.Icons.RADIO_BUTTON_CHECKED, lambda: self.vue_ajutage),
            ("Table QDF", ft.Icons.TABLE_CHART, lambda: self.vue_qdf),
        ])


class VueModuleSimulation(VueModule):
    titre = "Simulation"
    icone = ft.Icons.SCIENCE
    sous_titre = "Comportement du système encodé"
    module = "simulation"
    objet = ("Simule le système tel qu'il est encodé : chaque ouvrage, le réseau entier et "
             "l'exutoire, pour la pluie de projet ou les pluies de votre choix. Rien n'est "
             "dimensionné ici : faites varier les ouvrages et voyez l'effet.")

    def __init__(self, page, etat):
        from .bassin import VueBassin
        from .qdf import VueTableQDF
        from .reseau import VueReseau
        from .synthese import VueSynthese

        self.vue_reseau = VueReseau(page, etat, mode=self.module)
        self.vue_ouvrage = VueBassin(page, etat)
        self.vue_systeme = VueSynthese(page, etat)
        self.vue_qdf = VueTableQDF(page, etat)
        for vue in (self.vue_ouvrage, self.vue_systeme, self.vue_qdf):
            vue.mode = self.module
        super().__init__(page, etat, [
            ("Réseau", ft.Icons.ACCOUNT_TREE, lambda: self.vue_reseau),
            ("Ouvrage", ft.Icons.HOME_WORK, lambda: self.vue_ouvrage),
            ("Système", ft.Icons.INSIGHTS, lambda: self.vue_systeme),
            ("Table QDF", ft.Icons.TABLE_CHART, lambda: self.vue_qdf),
        ])
