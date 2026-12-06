"""Vue « Bassins versants » : plusieurs bassins versants nommés, chacun raccordé
à un bassin d'orage.

Un projet d'infrastructure draine rarement une seule parcelle : une voirie, un
lotissement et un parking peuvent aboutir à des ouvrages différents. Chaque
bassin versant porte donc son propre tableau de surfaces et son coefficient
moyen, et se raccorde à un seul bassin d'orage.
"""

from __future__ import annotations

from typing import List

import flet as ft

from ...core import concentration
from ...core.model import SurfaceIncidente, TYPES_SURFACES
from ...core import reseau
from ...core.reseau import BassinVersant
from .. import theme
from ..composants import hydrogrammes, schema_versant
from ...core import hydrogrammes as hg
from .base import Vue


class VueVersants(Vue):
    titre = "Bassins versants"
    icone = ft.Icons.LANDSCAPE
    sous_titre = "Surfaces et coefficients de ruissellement"

    def __init__(self, page, etat):
        super().__init__(page, etat)
        #: Bassin versant déplié ; les autres restent repliés pour rester lisibles.
        self._ouvert = None
        self._totaux = {}
        #: Bassins versants dont le volet « grand bassin versant » est déplié…
        self._options = set()
        #: … ou replié à la demande alors que des options y sont actives.
        self._replies = set()
        #: Bassins versants dont les équations de Q(t) sont affichées.
        self._equations = set()

    # ------------------------------------------------------------- surfaces
    def _ligne_surface(self, versant: BassinVersant, index: int,
                       surface: SurfaceIncidente) -> ft.Control:
        actifs = ft.Text(theme.nombre(surface.aire_ponderee_m2, 1, "m² actifs"), size=12,
                         color=ft.Colors.PRIMARY, weight=ft.FontWeight.W_600, no_wrap=True)

        def rafraichir_ligne() -> None:
            actifs.value = theme.nombre(surface.aire_ponderee_m2, 1, "m² actifs")
            try:
                actifs.update()
            except Exception:
                pass
            self._maj_totaux(versant)

        def maj_aire(v: float) -> None:
            surface.aire_m2 = max(v, 0.0)
            # Un ajutage encodé en l/(s·ha) se recalcule sur la nouvelle surface.
            self.etat.invalider()
            rafraichir_ligne()

        def maj_coef(v: float) -> None:
            surface.coefficient = max(min(v, 1.5), 0.0)
            self.etat.invalider()
            rafraichir_ligne()

        def supprimer(_=None) -> None:
            versant.surfaces.pop(index)
            self.etat.invalider()
            self.rafraichir()

        personnalisee = index >= len(TYPES_SURFACES)
        libelle: ft.Control
        if personnalisee:
            def maj_libelle(e: ft.ControlEvent) -> None:
                surface.libelle = e.control.value

            libelle = ft.TextField(value=surface.libelle, label="Surface personnalisée",
                                   dense=True, border_radius=10, text_size=13,
                                   on_change=maj_libelle)
        else:
            libelle = ft.Text(surface.libelle, size=13, weight=ft.FontWeight.W_500,
                              no_wrap=False)

        return ft.Container(
            content=ft.ResponsiveRow(
                [
                    ft.Container(libelle, col={"xs": 12, "md": 5},
                                 alignment=ft.alignment.center_left,
                                 padding=ft.padding.only(bottom=2)),
                    ft.Container(
                        theme.champ_nombre("Coefficient", surface.coefficient, maj_coef,
                                           on_valide=rafraichir_ligne, compact=True,
                                           domaine="coefficient"),
                        col={"xs": 5, "md": 2},
                    ),
                    ft.Container(
                        theme.champ_nombre("Surface", surface.aire_m2, maj_aire, "m²",
                                           on_valide=rafraichir_ligne, compact=True,
                                           domaine="aire_m2"),
                        col={"xs": 7, "md": 3},
                    ),
                    ft.Container(
                        ft.Row(
                            [
                                actifs,
                                ft.IconButton(ft.Icons.DELETE_OUTLINE, icon_size=18,
                                              tooltip="Supprimer", on_click=supprimer)
                                if personnalisee else ft.Container(),
                            ],
                            spacing=4,
                            alignment=ft.MainAxisAlignment.END,
                        ),
                        col={"xs": 12, "md": 2},
                        alignment=ft.alignment.center_right,
                    ),
                ],
                vertical_alignment=ft.CrossAxisAlignment.CENTER,
                spacing=8,
                run_spacing=8,
            ),
            padding=ft.padding.symmetric(6, 4),
            border_radius=10,
            bgcolor=ft.Colors.with_opacity(0.55, ft.Colors.SURFACE) if surface.aire_m2 > 0 else None,
        )

    def _texte_totaux(self, versant: BassinVersant) -> str:
        return (f"Surface totale : {theme.nombre(versant.aire_totale_m2, 0)} m²    ·    "
                f"Surface active pondérée : {theme.nombre(versant.aire_ponderee_m2, 1)} m²"
                f"    ·    Coefficient moyen : {theme.nombre(versant.coefficient_moyen, 3)}")

    def _maj_totaux(self, versant: BassinVersant) -> None:
        controle = self._totaux.get(versant.id)
        if controle is None:
            return
        controle.value = self._texte_totaux(versant)
        try:
            controle.update()
        except Exception:
            pass

    # --------------------------------------------------------- un versant
    def _destinations(self, versant) -> str:
        """« vers X (dimensionnement) · vers Y (simulation) », ou une seule fois si
        les deux réseaux le raccordent au même endroit."""
        def nom(module):
            r = self.etat.reseau_de(module)
            cible = self.etat.raccordement(versant.id, module)
            o = r.ouvrage(cible)
            return (o.nom if o else "l'exutoire (direct)" if cible == reseau.VERS_EXUTOIRE
                    else "rien : à raccorder")
        d, s_ = nom(reseau.DIMENSIONNEMENT), nom(reseau.SIMULATION)
        if d == s_:
            return f"vers {d}"
        return f"vers {d} (dimensionnement) · {s_} (simulation)"

    def _carte_versant(self, versant: BassinVersant) -> ft.Control:
        etat = self.etat
        systeme = etat.systeme
        # Sans choix explicite, le premier est déplié : l'écran ne s'ouvre jamais
        # sur une liste entièrement repliée, où l'on ne voit aucune surface.
        premier = systeme.bassins_versants[0].id if systeme.bassins_versants else ""
        ouvert = ((self._ouvert or premier) == versant.id
                  or len(systeme.bassins_versants) == 1)

        # Le nom et la remarque ne changent aucun calcul, mais doivent être
        # enregistrés (et annulables) comme toute autre saisie.
        def maj_nom(e: ft.ControlEvent) -> None:
            versant.nom = e.control.value
            etat.invalider()

        def maj_note(e: ft.ControlEvent) -> None:
            versant.note = e.control.value
            etat.invalider()

        def maj_reference(v: float) -> None:
            versant.surface_reference_m2 = max(v, 0.0)
            etat.invalider()

        def basculer(_=None) -> None:
            self._ouvert = None if ouvert else versant.id
            self.rafraichir()

        def ajouter_surface(_=None) -> None:
            versant.surfaces.append(SurfaceIncidente("Autre surface (à justifier)", 0.8, 0.0))
            etat.invalider()
            self.rafraichir()

        def dupliquer(_=None) -> None:
            copie = etat.dupliquer_versant(versant.id)
            if copie is None:
                return
            self.rafraichir()
            self.notifier(f"« {copie.nom} » créé, avec les mêmes surfaces et le même "
                          "raccordement.", "succes")

        def supprimer(_=None) -> None:
            if not etat.supprimer_versant(versant.id):
                self.notifier("Un projet garde au moins un bassin versant.", "alerte")
                return
            self.rafraichir()

        def liste_raccordement(module: str, libelle: str) -> ft.Control:
            """Raccordement du bassin versant dans le réseau d'un module : les
            bassins versants sont communs, mais chaque réseau a ses ouvrages."""
            reseau_m = etat.reseau_de(module)
            cible = etat.raccordement(versant.id, module)
            raccorde_m = reseau_m.ouvrage(cible) is not None or cible == reseau.VERS_EXUTOIRE

            def changer(e: ft.ControlEvent, m=module) -> None:
                etat.raccorder(versant.id, m, e.control.value)
                self.rafraichir()

            return ft.Container(
                ft.Dropdown(
                    label=libelle,
                    value=cible if raccorde_m else None,
                    options=[ft.dropdown.Option(o.id, o.nom) for o in reseau_m.ouvrages]
                    + [ft.dropdown.Option(reseau.VERS_EXUTOIRE,
                                          "l'exutoire, sans bassin d'orage")],
                    on_change=changer, dense=True, border_radius=10,
                    error_text=None if raccorde_m else "à raccorder"),
                col={"xs": 12, "md": 4})

        entete = ft.ResponsiveRow(
            [
                ft.Container(
                    ft.TextField(label="Nom du bassin versant", value=versant.nom, dense=True,
                                 border_radius=10, on_change=maj_nom),
                    col={"xs": 12, "md": 4},
                ),
                liste_raccordement(reseau.DIMENSIONNEMENT, "Dimensionnement : se rejette dans"),
                liste_raccordement(reseau.SIMULATION, "Simulation : se rejette dans"),
                ft.Container(
                    theme.champ_nombre("Surface de référence", versant.surface_reference_m2,
                                       maj_reference, "m²", "parcelle concernée",
                                       on_valide=self.maj_resultats,
                                       domaine="surface_reference_m2"),
                    col={"xs": 12, "md": 4},
                ),
            ],
            spacing=12,
            run_spacing=12,
        )

        total = ft.Text(self._texte_totaux(versant), size=13, weight=ft.FontWeight.W_700,
                        color=ft.Colors.PRIMARY, no_wrap=False)
        self._totaux[versant.id] = total

        # Sur téléphone, les commandes passent sous le titre plutôt que de le
        # réduire à une colonne de quelques caractères.
        contenu: List[ft.Control] = [
            ft.ResponsiveRow(
                [
                    ft.Container(
                        ft.Row(
                            [
                                ft.Icon(ft.Icons.LANDSCAPE, color=ft.Colors.PRIMARY, size=20),
                                ft.Column(
                                    [
                                        # Le titre suit aussi le nom tapé.
                                        self.texte_derive(
                                            lambda v=versant: v.nom or "Bassin versant sans nom",
                                            size=15, weight=ft.FontWeight.W_700, no_wrap=False),
                                        # Dérivé : il doit suivre la saisie des
                                        # surfaces sans qu'on retrace les champs.
                                        self.texte_derive(
                                            lambda v=versant: theme.fr(
                                                f"{v.aire_totale_m2:.0f} m² · "
                                                f"{v.aire_ponderee_m2:.0f} m² actifs · "
                                                + self._destinations(v)),
                                            size=11.5, color=theme.GRIS, no_wrap=False),
                                    ],
                                    spacing=0, expand=True, tight=True,
                                ),
                            ],
                            spacing=8, vertical_alignment=ft.CrossAxisAlignment.CENTER,
                        ),
                        col={"xs": 12, "md": 9},
                    ),
                    ft.Container(
                        ft.Row(
                            [
                                ft.IconButton(
                                    ft.Icons.EXPAND_LESS if ouvert else ft.Icons.EXPAND_MORE,
                                    tooltip="Replier" if ouvert else "Déplier",
                                    on_click=basculer),
                                hydrogrammes.bouton(self.page, etat,
                                                    hg.cle_versant(versant.id)),
                                ft.IconButton(ft.Icons.CONTENT_COPY,
                                              tooltip="Dupliquer ce bassin versant",
                                              on_click=dupliquer),
                                ft.IconButton(ft.Icons.DELETE_OUTLINE,
                                              tooltip="Supprimer ce bassin versant",
                                              on_click=supprimer),
                            ],
                            spacing=4, alignment=ft.MainAxisAlignment.END,
                            vertical_alignment=ft.CrossAxisAlignment.CENTER,
                        ),
                        col={"xs": 12, "md": 3},
                    ),
                ],
                spacing=8, run_spacing=8,
                vertical_alignment=ft.CrossAxisAlignment.CENTER,
            ),
        ]
        if ouvert:
            contenu += [
                ft.Divider(height=14),
                entete,
                ft.TextField(label="Remarque", value=versant.note, dense=True, border_radius=10,
                             on_change=maj_note),
                ft.Divider(height=14),
                ft.Column([self._ligne_surface(versant, i, s)
                           for i, s in enumerate(versant.surfaces)], spacing=4),
                ft.Row([theme.bouton_secondaire("Ajouter une surface", ft.Icons.ADD,
                                                ajouter_surface)]),
                ft.Divider(height=14),
                total,
                ft.Divider(height=14),
                self._panneau_grand_bassin(versant),
            ]
        return ft.Container(
            content=ft.Column(contenu, spacing=8),
            padding=16,
            border_radius=theme.RAYON,
            bgcolor=ft.Colors.SURFACE_CONTAINER_HIGHEST,
            border=ft.border.all(1, ft.Colors.OUTLINE_VARIANT),
        )

    # ------------------------------------------------- grand bassin versant
    def _panneau_grand_bassin(self, versant: BassinVersant) -> ft.Control:
        """Inégale répartition, temps de concentration et décalage : replié tant
        que l'utilisateur ne l'ouvre pas, et rien n'y est actif par défaut.

        Le panneau se reconstruit seul quand on y change une option : refaire
        tout l'écran à chaque bascule le rendait lent dès quelques bassins
        versants."""
        boite = ft.Container()
        boite.data = ([], [])
        self._remplir_grand_bassin(versant, boite)
        return boite

    def _remplir_grand_bassin(self, versant: BassinVersant, boite: ft.Container) -> None:
        # Les textes et blocs dérivés de l'ancien contenu ne sont plus affichés.
        anciens_d, anciens_b = (set(map(id, x)) for x in boite.data)
        if anciens_d or anciens_b:
            self._derives = [x for x in self._derives if id(x) not in anciens_d]
            self._blocs = [x for x in self._blocs if id(x) not in anciens_b]
        n_d, n_b = len(self._derives), len(self._blocs)
        boite.content = self._contenu_grand_bassin(
            versant, lambda: self._reconstruire_grand_bassin(versant, boite))
        boite.data = (self._derives[n_d:], self._blocs[n_b:])

    def _reconstruire_grand_bassin(self, versant: BassinVersant, boite: ft.Container) -> None:
        self._remplir_grand_bassin(versant, boite)
        self.maj_resultats()

    def _contenu_grand_bassin(self, versant: BassinVersant, reconstruire) -> ft.Control:
        etat = self.etat
        ouvert = (versant.id in self._options
                  or (versant.grand_bassin and versant.id not in self._replies))

        def changer(attribut: str, valeur) -> None:
            setattr(versant, attribut, valeur)
            etat.invalider()
            reconstruire()

        def nombre_(attribut: str, mini: float = 0.0):
            def maj(v: float) -> None:
                setattr(versant, attribut, max(v, mini))
                etat.invalider()
            return maj

        def basculer(_=None) -> None:
            if ouvert:
                self._options.discard(versant.id)
                self._replies.add(versant.id)
            else:
                self._options.add(versant.id)
                self._replies.discard(versant.id)
            reconstruire()

        def resume() -> str:
            lignes = concentration.details(versant)
            return (" · ".join(lignes) if lignes else
                    "Aucune option : le bassin versant ruisselle d'un bloc, comme d'habitude.")

        entete = ft.Row(
            [
                ft.Icon(ft.Icons.TIMELAPSE, color=theme.ORANGE if versant.grand_bassin
                        else theme.GRIS, size=20),
                ft.Column([
                    ft.Text("Grand bassin versant", size=14, weight=ft.FontWeight.W_700),
                    self.texte_derive(resume, size=11.5, color=theme.GRIS, no_wrap=False),
                ], spacing=0, expand=True, tight=True),
                ft.TextButton("Masquer" if ouvert else "Options", on_click=basculer,
                              icon=ft.Icons.EXPAND_LESS if ouvert else ft.Icons.TUNE),
            ],
            spacing=8, vertical_alignment=ft.CrossAxisAlignment.CENTER,
        )
        if not ouvert:
            return entete

        colonne = {"xs": 12, "md": 4}
        # ---- 1. Inégale répartition de la pluie
        bloc_k: List[ft.Control] = [
            ft.Switch(label="Coefficient d'inégale répartition de la pluie k",
                      value=versant.k_actif,
                      on_change=lambda e: changer("k_actif", bool(e.control.value))),
        ]
        if versant.k_actif:
            ligne = [theme.selecteur("Valeur de k", versant.k_mode,
                                     list(concentration.LIBELLES_K.items()),
                                     lambda e: changer("k_mode", e.control.value), col=colonne)]
            if versant.k_mode == concentration.K_MANUEL:
                ligne.append(theme.champ_nombre("k", versant.k_manuel, nombre_("k_manuel"),
                                                "", "0 < k ≤ 1", decimales=3, col=colonne,
                                                on_valide=self.maj_resultats, domaine="k_manuel"))
            else:
                if (versant.k_mode == concentration.K_FRUHLING
                        and versant.loi_concentration != concentration.LOI_TRAPEZE):
                    ligne.append(theme.champ_nombre(
                        "Longueur du bassin versant L", versant.longueur_bv_m,
                        nombre_("longueur_bv_m"), "m", "de l'exutoire au point le plus éloigné",
                        decimales=0, col=colonne, on_valide=self.maj_resultats,
                        domaine="longueur_bv_m"))
                ligne.append(ft.Container(self.texte_derive(
                    lambda: self._texte_k(versant),
                    size=13, weight=ft.FontWeight.W_600, color=ft.Colors.PRIMARY, no_wrap=False),
                    col=colonne, padding=ft.padding.only(top=10)))
            ligne.append(theme.champ_nombre(
                "Appliqué jusqu'à une pluie de", versant.k_duree_max_min,
                nombre_("k_duree_max_min"), "min", "averses d'orage : ≤ 90 à 120 min",
                decimales=0, col=colonne,
                on_valide=self.maj_resultats, domaine="k_duree_max_min"))
            bloc_k.append(ft.ResponsiveRow(ligne, spacing=12, run_spacing=12))

        # ---- 2. Temps de concentration (forme)
        loi = versant.loi_concentration
        bloc_tc: List[ft.Control] = [
            ft.ResponsiveRow([theme.selecteur(
                "Temps de concentration — forme du bassin versant", loi,
                list(concentration.LIBELLES_LOIS.items()),
                lambda e: changer("loi_concentration", e.control.value),
                col={"xs": 12, "md": 8})], spacing=12),
        ]
        if loi != concentration.LOI_AUCUNE:
            bloc_tc.append(self.texte_derive(
                lambda: ("Méthode des isochrones, vitesse d'écoulement uniforme : τ minutes "
                         "après l'arrivée des premières eaux, contribue la surface située à "
                         "moins de (τ / t_c) · L de la sortie du bassin versant (L : sa "
                         "longueur). Loi retenue : "
                         f"{concentration.expression_a(versant.rho_forme)}, où a est la part "
                         "de la surface active qui contribue et u = τ / t_c. Détail des "
                         "termes : « Équations de Q(t) »."),
                size=11.5, color=theme.GRIS, no_wrap=False))
        if loi == concentration.LOI_TRAPEZE:
            bloc_tc.append(ft.ResponsiveRow([
                theme.champ_nombre("Largeur à l'exutoire b₀", versant.largeur_exutoire_m,
                                   nombre_("largeur_exutoire_m"), "m", "en travers, à l'aval",
                                   decimales=0, col=colonne, on_valide=self.maj_resultats,
                                   domaine="largeur_exutoire_m"),
                theme.champ_nombre("Largeur à l'amont b₁", versant.largeur_amont_m,
                                   nombre_("largeur_amont_m"), "m", "en travers, à l'amont",
                                   decimales=0, col=colonne, on_valide=self.maj_resultats,
                                   domaine="largeur_amont_m"),
                theme.champ_nombre("Longueur du bassin versant L", versant.longueur_bv_m,
                                   nombre_("longueur_bv_m"), "m",
                                   "de l'exutoire à l'amont (contrôle)", decimales=0,
                                   col=colonne, on_valide=self.maj_resultats,
                                   domaine="longueur_bv_m"),
            ], spacing=12, run_spacing=12))
            bloc_tc.append(self.texte_derive(lambda: self._texte_trapeze(versant), size=12.5,
                                             weight=ft.FontWeight.W_600, color=ft.Colors.PRIMARY,
                                             no_wrap=False))
            bloc_tc.append(self.bloc_derive(lambda: ft.Column(
                [theme.message(m, "alerte") for m in concentration.avertissements_forme(versant)],
                spacing=6)))
        if loi != concentration.LOI_AUCUNE:
            ligne = [theme.selecteur(
                "Temps de concentration t_c", "calcule" if versant.tc_calcule else "direct",
                [("direct", "Encodé (valeur forcée)"), ("calcule", "Calculé : t_ev + L / V")],
                lambda e: changer("tc_calcule", e.control.value == "calcule"),
                col={"xs": 12, "md": 3} if versant.tc_calcule else colonne)]
            if versant.tc_calcule:
                petit = {"xs": 12, "sm": 4, "md": 3}
                ligne += [
                    theme.champ_nombre("Écoulement sur le versant t_ev", versant.tc_ev_min,
                                       nombre_("tc_ev_min"), "min", "urbain ≈ 5 ; rural 5 à 15",
                                       decimales=1, col=petit,
                                       on_valide=self.maj_resultats, domaine="tc_ev_min"),
                    theme.champ_nombre("Longueur du collecteur L", versant.tc_longueur_m,
                                       nombre_("tc_longueur_m"), "m", "du point le plus éloigné",
                                       decimales=0, col=petit,
                                       on_valide=self.maj_resultats, domaine="tc_longueur_m"),
                    theme.champ_nombre("Vitesse dans le collecteur V", versant.tc_vitesse_ms,
                                       nombre_("tc_vitesse_ms", 1e-3), "m/s",
                                       "0,6 à 4,5 m/s", decimales=2, col=petit,
                                       on_valide=self.maj_resultats, domaine="tc_vitesse_ms"),
                ]
            else:
                ligne.append(theme.champ_nombre("t_c", versant.tc_min, nombre_("tc_min"), "min",
                                                "temps de concentration", decimales=1, col=colonne,
                                                on_valide=self.maj_resultats, domaine="tc_min"))
            bloc_tc.append(ft.ResponsiveRow(ligne, spacing=12, run_spacing=12))
            if versant.tc_calcule:
                bloc_tc.append(ft.Text(
                    "Repères du cours ISILL (Vitesses moyennes d'écoulement, §8.2 et §8.4) : "
                    "t_c = t_ev + t_ec, temps sur le versant plus temps dans le collecteur "
                    "(t_ec = L / V). Averses d'orage : t_ev ≈ 5 min en agglomération urbaine, "
                    "5 à 15 min en semi-urbain ou rural ; terrains non bâtis, cultures, bois : "
                    "V_ev = (1 à 1,5) · C · √p [m/s], p pente en %. Vitesse en collecteur : "
                    "≥ 0,6 m/s (auto-curage), ≤ 4,5 m/s en béton préfabriqué.",
                    size=11.5, color=theme.GRIS))
            bloc_tc.append(self.texte_derive(
                lambda: (theme.fr(f"t_c retenu : {versant.tc_effectif_min:.1f} min")
                         if versant.tc_effectif_min > 0 else
                         "t_c nul : la loi est sans effet tant qu'il n'est pas encodé."),
                size=12.5, weight=ft.FontWeight.W_600, color=ft.Colors.PRIMARY))

        # ---- 3. Décalage dans le temps
        bloc_r: List[ft.Control] = [
            ft.Switch(label="Décaler l'arrivée de l'eau (bassin versant éloigné, conduite "
                            "d'amenée…)", value=versant.retard_actif,
                      on_change=lambda e: changer("retard_actif", bool(e.control.value))),
        ]
        if versant.retard_actif:
            ligne = [theme.selecteur(
                "Décalage r", "calcule" if versant.retard_calcule else "direct",
                [("direct", "Encodé (valeur forcée)"), ("calcule", "Calculé : conduite L / V")],
                lambda e: changer("retard_calcule", e.control.value == "calcule"), col=colonne)]
            if versant.retard_calcule:
                ligne += [
                    theme.champ_nombre("Longueur de la conduite", versant.retard_longueur_m,
                                       nombre_("retard_longueur_m"), "m", "", decimales=0,
                                       col=colonne, on_valide=self.maj_resultats,
                                       domaine="retard_longueur_m"),
                    theme.champ_nombre("Vitesse dans la conduite", versant.retard_vitesse_ms,
                                       nombre_("retard_vitesse_ms", 1e-3), "m/s", "0,6 à 4,5 m/s",
                                       decimales=2, col=colonne, on_valide=self.maj_resultats,
                                       domaine="retard_vitesse_ms"),
                ]
            else:
                ligne.append(theme.champ_nombre("r", versant.retard_min, nombre_("retard_min"),
                                                "min", "décalage", decimales=1, col=colonne,
                                                on_valide=self.maj_resultats,
                                                domaine="retard_min"))
            bloc_r.append(ft.ResponsiveRow(ligne, spacing=12, run_spacing=12))
            bloc_r.append(self.texte_derive(
                lambda: (theme.fr(f"Décalage retenu : {versant.retard_effectif_min:.1f} min")
                         if versant.retard_effectif_min > 0 else
                         "Décalage nul : l'option est sans effet tant qu'il n'est pas encodé."),
                size=12.5, weight=ft.FontWeight.W_600, color=ft.Colors.PRIMARY))

        conseils = self.bloc_derive(lambda: ft.Column(
            [theme.message(m, "alerte") for m in concentration.avertissements_k(versant)]
            + [theme.message(m, "info") for m in concentration.avertissements_domaine(versant)],
            spacing=6))
        # Le schéma suit le choix de l'utilisateur dès qu'il est fait — avant que
        # t_c ou r soient encodés, il montre déjà la forme qu'ils prendront — et
        # les largeurs du trapèze à mesure qu'on les tape.
        dessin = self.bloc_derive(lambda: schema_versant.schema(
            loi, versant.retard_actif, versant.rho_forme))

        voir_equations = versant.id in self._equations

        def basculer_equations(_=None) -> None:
            if voir_equations:
                self._equations.discard(versant.id)
            else:
                self._equations.add(versant.id)
            reconstruire()

        controles: List[ft.Control] = [
            entete,
            ft.Text("Pour les bassins versants de surface importante ou éloignés du bassin "
                    "d'orage. Le volume ruisselé reste k · h · S_active : seule sa "
                    "répartition dans le temps change. Ces options ne concernent que ce "
                    "bassin versant.", size=12, color=theme.GRIS),
            *bloc_k,
            conseils,
            ft.Divider(height=8),
            *bloc_tc,
            ft.Divider(height=8),
            *bloc_r,
            dessin,
            ft.Row([ft.TextButton(
                "Masquer les équations de Q(t)" if voir_equations
                else "Équations de Q(t)",
                icon=ft.Icons.FUNCTIONS, on_click=basculer_equations,
                tooltip="Débit envoyé en fonction du temps, phase par phase")]),
        ]
        if voir_equations:
            controles.append(self.bloc_derive(lambda: self._bloc_equations(versant)))
        return ft.Column(controles, spacing=10)

    def _texte_k(self, versant: BassinVersant) -> str:
        """k retenu et d'où il vient, selon la formule choisie."""
        k = versant.k_applique
        if versant.k_mode == concentration.K_FRUHLING:
            if versant.longueur_bv_m <= 0:
                return "Encodez la longueur L du bassin versant (k = 1 en attendant)."
            _, brut, allonge, borne = concentration.k_fruhling_detail(
                versant.longueur_bv_m, versant.aire_totale_m2)
            formule = "1 − 0,006·√(L/2)" if allonge else "1 − 0,005·√L"
            texte = (f"k = {formule} = {theme.nombre(k, 3)} — bassin "
                     f"{'allongé (largeur moyenne S/L ≤ L/2)' if allonge else 'ramassé'}")
            if borne:
                texte += f" ; {theme.nombre(brut, 3)} ramené à 0,75 (borne de Nonclercq)"
            if versant.loi_concentration == concentration.LOI_TRAPEZE:
                texte += " ; L : longueur encodée pour le trapèze"
            return texte
        if versant.k_mode == concentration.K_GAUDIN_RESEAU:
            point = self.etat.systeme.ouvrage(versant.bassin_id)
            ou = (f"« {point.nom} »" if point is not None else "l'exutoire")
            ha = versant.surface_drainee_m2 / 1e4
            return theme.fr(f"k = S^-0,0625 = {k:.3f} pour S = {ha:.2f} ha : tout le bassin "
                            f"drainé jusqu'à {ou}"
                            + ("" if ha > 1 else " — aucune réduction sous 1 ha"))
        ha = versant.aire_totale_m2 / 1e4
        return theme.fr(f"k = S^-0,0625 = {k:.3f} pour S = {ha:.2f} ha (ce bassin versant)"
                        + ("" if ha > 1 else " : aucune réduction sous 1 ha"))

    @staticmethod
    def _texte_trapeze(versant: BassinVersant) -> str:
        b0, b1 = versant.largeur_exutoire_m, versant.largeur_amont_m
        if b0 + b1 <= 0:
            return ("Encodez les largeurs b₀ et b₁ : sans elles, la forme rectangulaire "
                    "(a = u) est retenue.")
        rho = versant.rho_forme
        texte = (f"ρ = b₀ / (b₀ + b₁) = {theme.nombre(rho, 3)} → "
                 f"{concentration.expression_a(rho)}")
        if versant.longueur_bv_m > 0:
            texte += (f" · contrôle : (b₀ + b₁) / 2 · L = "
                      f"{theme.nombre(versant.surface_trapeze_m2, 0)} m² pour "
                      f"{theme.nombre(versant.aire_totale_m2, 0)} m² encodés")
        return texte

    @staticmethod
    def _bloc_equations(versant: BassinVersant) -> ft.Control:
        """Q(t) par morceaux, avec les valeurs du bassin versant."""
        eq = concentration.equations(versant)

        def phase(intervalle: str, nom: str, expression: str) -> ft.Control:
            spans = []
            if nom:
                spans.append(ft.TextSpan(f"{nom} ", ft.TextStyle(weight=ft.FontWeight.W_700)))
            spans += [ft.TextSpan(f"{intervalle} :  ", ft.TextStyle(color=theme.GRIS)),
                      ft.TextSpan(expression)]
            return ft.Text(spans=spans, size=12.5, selectable=True, no_wrap=False)

        def intertitre(texte: str) -> ft.Control:
            return ft.Text(texte, size=13, weight=ft.FontWeight.W_700, color=ft.Colors.PRIMARY)

        def terme(symbole: str, sens: str) -> ft.Control:
            # En une phrase qui se replie : sur téléphone, une colonne réservée au
            # symbole ne laisserait au sens qu'une bande étroite.
            return ft.Text(spans=[ft.TextSpan(symbole, ft.TextStyle(weight=ft.FontWeight.W_700)),
                                  ft.TextSpan(f" : {sens}")],
                           size=12, selectable=True, no_wrap=False)

        lignes: List[ft.Control] = [
            ft.Text("Pluie de projet en bloc, de durée D et d'intensité constante "
                    "i(D) = h(D) / D ; t en min depuis le début de la pluie. Le débit envoyé "
                    "vaut Q(t) = Q₀ · [a(u) − a(u − d)], fonction définie par morceaux.",
                    size=12.5, no_wrap=False),
            intertitre("Ce que désignent les termes"),
            ft.Container(ft.Column([terme(*t) for t in eq.notations], spacing=5),
                         padding=ft.padding.only(left=8, top=2, bottom=4),
                         border=ft.border.only(left=ft.BorderSide(3, theme.BLEU_CLAIR))),
            intertitre("Avec les valeurs de ce bassin versant"),
            *[ft.Text(d, size=12, color=ft.Colors.ON_SURFACE, selectable=True, no_wrap=False)
              for d in eq.donnees],
        ]
        for titre, phases, notes in eq.cas:
            lignes.append(ft.Text(titre, size=13, weight=ft.FontWeight.W_700,
                                  color=ft.Colors.PRIMARY))
            lignes += [phase(*p) for p in phases]
            lignes += [ft.Text(n, size=12, italic=True, no_wrap=False) for n in notes]
        lignes += [ft.Text(n, size=11.5, color=theme.GRIS, no_wrap=False) for n in eq.notes]
        return ft.Container(ft.Column(lignes, spacing=4), padding=12, border_radius=10,
                            bgcolor=ft.Colors.SURFACE,
                            border=ft.border.all(1, ft.Colors.OUTLINE_VARIANT))

    # ------------------------------------------------------------- rendu
    def _ajouter_versant(self, _=None) -> None:
        versant = self.etat.ajouter_versant()
        self._ouvert = versant.id
        self.rafraichir()
        self.notifier(f"« {versant.nom} » ajouté.", "succes")

    def resultats(self) -> List[ft.Control]:
        systeme = self.etat.systeme
        total = ft.Row(
            [
                theme.etiquette(f"{len(systeme.bassins_versants)} bassin(s) versant(s)",
                                theme.BLEU, theme.BLEU_CLAIR, ft.Icons.LANDSCAPE),
                theme.etiquette(f"Surface totale {theme.nombre(systeme.aire_totale_m2, 0)} m²",
                                theme.ARDOISE, theme.GRIS_CLAIR, ft.Icons.CROP_LANDSCAPE),
                theme.etiquette(
                    f"Surface active {theme.nombre(systeme.aire_ponderee_m2, 1)} m²",
                    theme.VERT, theme.VERT_CLAIR, ft.Icons.GRASS),
                theme.etiquette(f"C moyen {theme.nombre(systeme.coefficient_moyen, 3)}",
                                theme.GRIS, theme.GRIS_CLAIR, ft.Icons.FUNCTIONS),
            ],
            wrap=True, spacing=8, run_spacing=8,
        )
        blocs: List[ft.Control] = [total]
        orphelins = systeme.versants_orphelins()
        if orphelins:
            blocs.append(theme.message(
                "Ces bassins versants ne sont raccordés à aucun bassin d'orage, leur "
                "ruissellement n'est donc compté nulle part : "
                + ", ".join(f"« {bv.nom} »" for bv in orphelins) + ".", "alerte"))
        return blocs

    def construire(self) -> List[ft.Control]:
        self.zone.controls = self.resultats()
        systeme = self.etat.systeme
        cartes = ft.Column([self._carte_versant(bv) for bv in systeme.bassins_versants],
                           spacing=12)
        return [
            theme.section(
                "Bassins versants du projet",
                ft.Column(
                    [
                        ft.Text("Chaque bassin versant porte ses propres surfaces et se "
                                "rejette dans un bassin d'orage, ou directement à l'exutoire "
                                "s'il n'y en a pas. Les bassins versants sont communs au "
                                "dimensionnement et à la simulation ; leur raccordement se "
                                "choisit pour chacun des deux réseaux. Les coefficients de "
                                "ruissellement sont ceux du GTI.", size=12, color=theme.GRIS),
                        self.zone,
                        ft.Row(
                            [
                                theme.bouton_principal("Ajouter un bassin versant", ft.Icons.ADD,
                                                       self._ajouter_versant),
                                theme.bouton_secondaire("Recalculer", ft.Icons.REFRESH,
                                                        lambda _: self.maj_resultats()),
                            ],
                            wrap=True, spacing=10,
                        ),
                    ],
                    spacing=14,
                ),
                ft.Icons.LANDSCAPE,
                "S_pondérée = Σ (coefficient × surface)",
            ),
            cartes,
        ]
