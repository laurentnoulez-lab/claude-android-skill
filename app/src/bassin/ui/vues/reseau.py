"""Vue « Réseau » : les bassins d'orage, leurs raccordements et leur dimensionnement.

C'est ici que se déclare la topologie — quel bassin se déverse dans quel autre,
où part la surverse — et que chaque ouvrage est confronté à son volume minimal,
à sa surface d'infiltration minimale et à son ajutage minimal.
"""

from __future__ import annotations

from typing import List

import flet as ft

from ...core.model import LIBELLES_SCENARIOS
from ...reports.dossier import ORDRE_SCENARIOS
from .. import theme
from .. import schema_flet
from ..composants import hydrogrammes
from ...core import hydrogrammes as hg, reseau, simulation
from .base import Vue


#: Une liste déroulante Flet dont la valeur est la chaîne vide n'affiche rien :
#: l'exutoire a donc besoin d'une valeur à lui, distincte de « non renseigné ».
EXUTOIRE_LISTE = "__exutoire__"



def _minimum_court(valeur, decimales: int, calcule: bool = True) -> str:
    """Un minimum dans le tableau : « non requis » plutôt qu'un « 0,0 » trompeur."""
    if not calcule:
        return "calcul…"
    if valeur is None:
        return "—"
    return "non requis" if valeur <= 0 else theme.nombre(valeur, decimales)


def _tuile_minimum(valeur, decimales, libelle, unite, couleur, icone, autre_organe,
                   vidange_max_h, disponible, calcule: bool = True) -> ft.Control:
    """Tuile d'un minimum, comme dans l'onglet Dimensionnement.

    « 0,0 m² pour vidanger en 48 h » se lisait comme une valeur calculée ;
    c'est que l'autre organe vidange déjà seul dans le délai.
    """
    if not disponible:
        return theme.tuile("—", libelle, unite, couleur, icone, "à calculer ci-dessus")
    if not calcule:
        return theme.tuile("…", libelle, unite, couleur, icone, "calcul en cours")
    if valeur is None:
        return theme.tuile("—", libelle, unite, couleur, icone, "sans objet pour ce scénario")
    if valeur <= 0:
        return theme.tuile("—", libelle, unite, couleur, icone,
                           f"{autre_organe} suffit à vidanger en moins de {vidange_max_h:.0f} h")
    return theme.tuile(theme.nombre(valeur, decimales), libelle, unite, couleur, icone,
                       f"pour vidanger en {vidange_max_h:.0f} h")

def _intertitre(texte: str, icone: str, detail: str) -> ft.Control:
    """Titre d'un des deux blocs d'une carte : dimensionnement, ouvrage projeté."""
    return ft.Row(
        [ft.Icon(icone, size=18, color=ft.Colors.PRIMARY),
         ft.Column([ft.Text(texte, size=13.5, weight=ft.FontWeight.W_700),
                    ft.Text(detail, size=11.5, color=theme.GRIS, no_wrap=False)],
                   spacing=0, expand=True, tight=True)],
        spacing=8, vertical_alignment=ft.CrossAxisAlignment.START)


def _bloc_projete(fiche, systeme, mode=None) -> List[ft.Control]:
    """Bloc « ouvrage projeté » d'une carte : sa simulation, pas son dimensionnement.

    Ce que l'onglet Bassin réel montre pour l'ouvrage étudié, ici pour chaque
    ouvrage : l'ouvrage tel qu'il est encodé, soumis à sa propre averse
    critique. Son statut colore la carte et le tableau."""
    from ...core.hydro import formater_duree

    o = fiche.ouvrage
    b = o.etude.bassin
    if mode == reseau.SIMULATION:
        titre, detail = ("Ouvrage simulé", "Tel qu'il est encodé (sous-plaquette « Ouvrage »), "
                         "sous sa propre averse critique.")
    elif mode == reseau.DIMENSIONNEMENT:
        titre, detail = ("Ouvrage existant figé — comportement",
                         "Tel qu'il existe (sous-plaquette « Ouvrage »), sous sa propre averse "
                         "critique ; son débordement éventuel part vers l'aval.")
    else:
        titre = ("Ouvrage existant — vérification" if o.existant
                 else "Ouvrage projeté — vérification")
        detail = "Tel qu'il est encodé (onglet Bassin réel), simulé sous sa propre averse critique."
    blocs: List[ft.Control] = [_intertitre(
        titre, ft.Icons.HOME_WORK if o.existant else ft.Icons.FACT_CHECK, detail)]
    sim = fiche.simulation
    if b.volume_total_m3 <= 0:
        blocs.append(theme.message(
            "Ouvrage pas encore encodé : saisissez son volume dans la sous-plaquette "
            "« Ouvrage », ou reprenez le réseau du dimensionnement." if mode else
            "Ouvrage projeté pas encore encodé : « Retenir » ci-dessous lui donne un volume, "
            "ou encodez-le dans l'onglet Bassin réel.", "info"))
        return blocs
    if sim is None:
        blocs.append(theme.message(
            ("Sans débit de sortie (ajutage ou infiltration) ou sans apport, l'ouvrage ne se "
             "simule pas." if mode else
             "Sans débit de sortie ou sans apport, l'ouvrage projeté ne se simule pas."),
            "info"))
        return blocs
    couleur, _fond = theme.COULEURS_STATUT.get(sim.statut, (theme.GRIS, theme.GRIS_CLAIR))
    mort = (f"dont {theme.nombre(b.volume_sous_ajutage_m3, 1)} m³ sous l'axe de l'ajutage"
            if b.volume_sous_ajutage_m3 > 0 and b.debit_ajutage_ls > 0 else
            "volume tampon total")
    trop_long = sim.temps_vidange_h > systeme.temps_vidange_max_h
    blocs.append(ft.ResponsiveRow(
        [
            ft.Container(theme.tuile(theme.nombre(b.volume_total_m3, 1), "Volume encodé", "m³",
                                     theme.ARDOISE, ft.Icons.STACKED_LINE_CHART, mort),
                         col={"xs": 12, "sm": 6, "md": 3}),
            ft.Container(theme.tuile(
                theme.nombre(fiche.volume_requis_projete_m3, 1), "Volume requis", "m³",
                couleur, ft.Icons.WATER,
                theme.fr(f"pluie critique {formater_duree(sim.duree_pluie_min)} · "
                         f"{sim.hauteur_pluie_mm:.1f} mm")),
                         col={"xs": 12, "sm": 6, "md": 3}),
            ft.Container(theme.tuile(
                sim.taux_remplissage_texte, "Remplissage", "%", couleur, ft.Icons.PERCENT,
                theme.LIBELLES_STATUT.get(sim.statut, sim.statut)
                + (theme.fr(f" · {sim.volume_debordement_m3:.1f} m³ débordés")
                   if sim.debordement else "")),
                         col={"xs": 12, "sm": 6, "md": 3}),
            ft.Container(theme.tuile(
                sim.temps_vidange_h_texte,
                "Vidange de l'ouvrage" if mode else "Vidange de l'ouvrage projeté", "",
                theme.ROUGE if trop_long else theme.ARDOISE, ft.Icons.TIMELAPSE,
                f"maximum admis : {systeme.temps_vidange_max_h:.0f} h"
                + (f" · {sim.debut_vidange_texte}" if sim.debut_vidange_texte else "")),
                         col={"xs": 12, "sm": 6, "md": 3}),
        ],
        spacing=12, run_spacing=12))
    if fiche.note_ouvrage_projete and not mode:
        blocs.append(theme.message(fiche.note_ouvrage_projete, "info"))
    if sim.debordement:
        blocs.append(theme.message(
            theme.fr(f"L'ouvrage {'' if mode else 'projeté '}déborde : "
                     f"{b.volume_total_m3:.1f} m³ encodés pour "
                     f"{fiche.volume_requis_projete_m3:.1f} m³ requis "
                     f"({sim.volume_debordement_m3:.1f} m³ débordés)."), "erreur"))
    return blocs


class VueReseau(Vue):
    titre = "Réseau"
    icone = ft.Icons.ACCOUNT_TREE
    sous_titre = "Bassins d'orage et raccordements"

    def __init__(self, page, etat, mode=None):
        super().__init__(page, etat)
        self._ouvert = None
        #: ``None`` (vue d'ensemble des versions 3), « dimensionnement » ou
        #: « simulation » (plaquettes de la version 4).
        self.mode = mode

    @property
    def dim(self) -> bool:
        return self.mode == reseau.DIMENSIONNEMENT

    @property
    def sim(self) -> bool:
        return self.mode == reseau.SIMULATION

    # ---------------------------------------------------------- un ouvrage
    def _carte_ouvrage(self, ouvrage) -> ft.Control:
        etat = self.etat
        systeme = etat.systeme
        # Sans choix explicite, c'est la carte de l'ouvrage étudié qui est
        # dépliée : l'écran ne s'ouvre jamais sur une liste entièrement repliée.
        ouvert = ((self._ouvert or systeme.ouvrage_courant) == ouvrage.id
                  or len(systeme.ouvrages) == 1)
        fiche = etat.fiche(ouvrage.id)

        def maj_nom(e: ft.ControlEvent) -> None:
            ouvrage.nom = e.control.value

        def maj_note(e: ft.ControlEvent) -> None:
            ouvrage.note = e.control.value

        def maj_aval(e: ft.ControlEvent) -> None:
            ouvrage.aval_id = "" if e.control.value == EXUTOIRE_LISTE else (e.control.value or "")
            etat.invalider()
            self.rafraichir()

        def maj_scenario(e: ft.ControlEvent) -> None:
            ouvrage.scenario = e.control.value
            etat.invalider()
            self.rafraichir()

        def basculer_surverse(e: ft.ControlEvent) -> None:
            ouvrage.surverse_vers_milieu_naturel = bool(e.control.value)
            etat.invalider()
            self.rafraichir()

        def basculer_existant(e: ft.ControlEvent) -> None:
            ouvrage.existant = bool(e.control.value)
            etat.invalider()
            self.rafraichir()

        def basculer_bv_amont(e: ft.ControlEvent) -> None:
            ouvrage.compter_bv_amont_dans_ajutage = bool(e.control.value)
            etat.invalider()
            self.rafraichir()

        def basculer(_=None) -> None:
            self._ouvert = None if ouvert else ouvrage.id
            self.rafraichir()

        def etudier(_=None) -> None:
            etat.choisir_ouvrage(ouvrage.id)
            self.rafraichir()
            self.notifier(f"« {ouvrage.nom} » est l'ouvrage étudié dans les autres onglets.",
                          "succes")

        def dupliquer(_=None) -> None:
            copie = etat.dupliquer_ouvrage(ouvrage.id)
            if copie is None:
                return
            self.rafraichir()
            self.notifier(
                f"« {copie.nom} » créé : même sol, même géométrie, même raccordement aval. "
                "Raccordez-lui un bassin versant pour étudier la variante.", "succes")

        def supprimer(_=None) -> None:
            nom = ouvrage.nom
            if not etat.supprimer_ouvrage(ouvrage.id):
                self.notifier("Un projet garde au moins un bassin d'orage.", "alerte")
                return
            self.rafraichir()
            orphelins = etat.systeme.versants_orphelins()
            if orphelins:
                # Supprimer un ouvrage terminal laisse ses bassins versants sans
                # destination : le dire, sinon leur ruissellement disparaît des
                # calculs sans que personne ne s'en aperçoive.
                self.notifier(
                    f"« {nom} » supprimé. À raccorder ailleurs : "
                    + ", ".join(f"« {bv.nom} »" for bv in orphelins) + ".", "alerte")
            elif not etat.systeme.ouvrages:
                self.notifier(f"« {nom} » supprimé. Le projet n'a plus de bassin d'orage : "
                              "ses bassins versants se rejettent directement à l'exutoire "
                              "(Ctrl+Z pour annuler).", "succes")
            else:
                self.notifier(f"« {nom} » supprimé.", "succes")

        def reprendre(_=None) -> None:
            if fiche is None:
                return
            ouvrage.etude.bassin.volume_total_m3 = round(
                fiche.volume_a_retenir_m3 * simulation.MARGE_PROPOSEE, 1)
            etat.invalider()
            self.rafraichir()

        # Un ouvrage ne peut pas se déverser dans lui-même ni dans ce qu'il alimente :
        # les choix qui créeraient une boucle ne sont tout simplement pas proposés.
        interdits = {ouvrage.id} | {a.id for a in systeme.amonts_transitifs(ouvrage.id)}
        options = [ft.dropdown.Option(EXUTOIRE_LISTE, "Exutoire (milieu naturel)")]
        options += [ft.dropdown.Option(o.id, o.nom) for o in systeme.ouvrages
                    if o.id not in interdits]

        raccordement = ft.ResponsiveRow(
            [
                ft.Container(
                    ft.TextField(label="Nom du bassin d'orage", value=ouvrage.nom, dense=True,
                                 border_radius=10, on_change=maj_nom),
                    col={"xs": 12, "md": 4},
                ),
                ft.Container(
                    ft.Dropdown(label="Se déverse vers",
                                value=ouvrage.aval_id or EXUTOIRE_LISTE,
                                options=options, on_change=maj_aval, dense=True,
                                border_radius=10),
                    col={"xs": 12, "md": 4},
                ),
            ] + ([] if self.sim or (self.dim and ouvrage.existant) else [
                theme.selecteur("Scénario de dimensionnement", ouvrage.scenario,
                                [(s, LIBELLES_SCENARIOS[s]) for s in ORDRE_SCENARIOS],
                                maj_scenario, col={"xs": 12, "md": 4}),
            ]) + [
            ],
            spacing=12, run_spacing=12,
        )

        cases: List[ft.Control] = []
        if ouvrage.aval_id:
            cases.append(ft.Row(
                [
                    ft.Checkbox(value=ouvrage.surverse_vers_milieu_naturel,
                                on_change=basculer_surverse, data="surverse"),
                    ft.Text("La surverse (trop-plein) part vers le milieu naturel plutôt que "
                            "vers le bassin aval", size=13, expand=True, no_wrap=False),
                ],
                spacing=8, vertical_alignment=ft.CrossAxisAlignment.CENTER))
        else:
            cases.append(ft.Text(
                "Cet ouvrage rejette à l'exutoire : son ajutage comme sa surverse partent "
                "au milieu naturel.", size=11.5, color=theme.GRIS, no_wrap=False))
        if systeme.amonts_directs(ouvrage.id) and not self.sim:
            cases.append(ft.Row(
                [
                    ft.Checkbox(value=ouvrage.compter_bv_amont_dans_ajutage,
                                on_change=basculer_bv_amont, data="bv_amont"),
                    ft.Text("Compter les bassins versants situés en amont dans la surface "
                            "raccordée (débit de fuite admissible et ajutage en l/(s·ha))",
                            size=13, expand=True, no_wrap=False),
                ],
                spacing=8, vertical_alignment=ft.CrossAxisAlignment.CENTER))
            cases.append(ft.Text(
                theme.fr(f"Surface raccordée retenue : {ouvrage.etude.aire_raccordee_m2:.0f} m² "
                         f"· débit de fuite admissible "
                         f"{ouvrage.etude.debit_fuite_admissible_ls:.3f} l/s"),
                size=11.5, color=theme.GRIS, no_wrap=False))

        # En dernier : les cases de raccordement gardent leur place.
        if self.dim:
            cases.append(ft.Row(
                [
                    ft.Checkbox(value=ouvrage.existant, on_change=basculer_existant,
                                data="existant"),
                    ft.Column(
                        [
                            ft.Text("Ouvrage existant figé : pris tel qu'il est, pas "
                                    "dimensionné", size=13, no_wrap=False),
                            ft.Text("Ses caractéristiques réelles se règlent dans la "
                                    "sous-plaquette « Ouvrage ». Les ouvrages qu'il alimente "
                                    "sont dimensionnés avec lui, débordement compris.",
                                    size=11, color=theme.GRIS, no_wrap=False),
                        ],
                        spacing=0, expand=True, tight=True),
                ],
                spacing=8, vertical_alignment=ft.CrossAxisAlignment.CENTER))
        elif not self.sim:
            cases.append(ft.Row(
            [
                ft.Checkbox(value=ouvrage.existant, on_change=basculer_existant,
                            data="existant"),
                ft.Column(
                    [
                        ft.Text("Ouvrage existant : à vérifier, pas à dimensionner", size=13,
                                no_wrap=False),
                        ft.Text("« Dimensionner en cascade » et « Retenir » le laissent tel "
                                "qu'il est encodé ; les ouvrages qu'il alimente sont "
                                "dimensionnés avec lui tel quel.", size=11, color=theme.GRIS,
                                no_wrap=False),
                    ],
                    spacing=0, expand=True, tight=True),
            ],
            spacing=8, vertical_alignment=ft.CrossAxisAlignment.CENTER))

        def chiffres_de() -> ft.Control:
            # Relu à chaque recalcul : les minima arrivent en arrière-plan.
            fiche = etat.fiche(ouvrage.id)
            if fiche is None:
                return ft.Column([])
            if self.sim or (self.dim and ouvrage.existant):
                return ft.Column(_bloc_projete(fiche, systeme, self.mode), spacing=8)
            res = fiche.resultat
            vidange_minimal = (res.libelle_vidange.replace("Vidange ", "")
                               + (f" · {res.debut_vidange_texte}" if res.debut_vidange_texte
                                  else ""))
            chiffres: List[ft.Control] = [
                _intertitre(
                    "Dimensionnement — ouvrage minimal", ft.Icons.ARCHITECTURE,
                    f"Scénario « {LIBELLES_SCENARIOS[ouvrage.scenario]} » : le plus petit "
                    f"ouvrage qui encaisse la pluie de projet ({systeme.periode_retour} ans) "
                    "sans surverse."),
                ft.ResponsiveRow(
                    [
                        ft.Container(theme.tuile(
                            fiche.volume_minimal_texte,
                            "Volume minimal sans surverse", "m³", theme.BLEU, ft.Icons.WATER,
                            f"pluie critique {res.duree_critique_hm}"
                            if res.dimensionnable else ""),
                            col={"xs": 12, "sm": 6, "md": 3}),
                        ft.Container(_tuile_minimum(
                            res.surface_infiltration_min_m2, 1, "Surface d'infiltration minimale",
                            "m²", theme.VERT, ft.Icons.GRASS, "l'ajutage",
                            systeme.temps_vidange_max_h, etat.minima_disponibles,
                            res.minima_calcules),
                            col={"xs": 12, "sm": 6, "md": 3}),
                        ft.Container(_tuile_minimum(
                            res.debit_ajutage_min_ls, 3, "Débit d'ajutage minimal", "l/s",
                            theme.ORANGE, ft.Icons.TUNE, "l'infiltration",
                            systeme.temps_vidange_max_h, etat.minima_disponibles,
                            res.minima_calcules),
                            col={"xs": 12, "sm": 6, "md": 3}),
                        ft.Container(theme.tuile(
                            res.temps_vidange_hm, "Vidange de l'ouvrage minimal", "",
                            theme.ARDOISE, ft.Icons.TIMELAPSE, vidange_minimal),
                            col={"xs": 12, "sm": 6, "md": 3}),
                    ],
                    spacing=12, run_spacing=12,
                ),
            ]
            if fiche.apport_amont_m3 > 0:
                origine = ("minimaux, ou existants figés tels qu'ils sont" if self.dim
                           else "tels qu'ils sont encodés (existants ou projetés)")
                chiffres.append(theme.message(
                    theme.fr(
                        f"Le dimensionnement intègre l'apport des ouvrages amont ({origine}) : "
                        f"{fiche.apport_amont_m3:.1f} m³ "
                        f"restitués sous la pluie critique de l'ouvrage minimal "
                        f"({fiche.resultat.duree_critique_hm}), pointe "
                        f"{fiche.q_amont_max_ls:.2f} l/s. Cet apport se "
                        f"poursuit après l'averse : il est intégré pas à pas, sans formule "
                        f"fermée."), "info"))
            if not self.dim:
                chiffres += [ft.Divider(height=10)] + _bloc_projete(fiche, systeme)
            return ft.Column(chiffres, spacing=8)

        couleur, fond = theme.COULEURS_STATUT.get(
            fiche.statut if fiche else "OK", (theme.GRIS, theme.GRIS_CLAIR))
        if self.dim and not ouvrage.existant:
            # L'ouvrage minimal est plein par définition : la couleur « limite »
            # serait un faux signal.
            couleur = ft.Colors.PRIMARY
        courant = ouvrage.id == etat.systeme.ouvrage_courant
        # Sur téléphone, quatre commandes à droite du titre ne laissaient au nom
        # qu'une colonne de quelques caractères : ils passent sous le titre.
        contenu: List[ft.Control] = [
            ft.ResponsiveRow(
                [
                    ft.Container(
                        ft.Row(
                            [
                                ft.Icon(ft.Icons.WATER_DAMAGE, color=couleur, size=20),
                                ft.Column(
                                    [
                                        # Titre et résumé suivent la saisie (nom
                                        # tapé, volumes recalculés).
                                        self.texte_derive(
                                            lambda o=ouvrage: o.nom or "Bassin d'orage sans nom",
                                            size=15, weight=ft.FontWeight.W_700, no_wrap=False),
                                        self.texte_derive(
                                            lambda o=ouvrage: self._resume(o), size=11.5,
                                            color=theme.GRIS, no_wrap=False),
                                    ],
                                    spacing=0, expand=True, tight=True,
                                ),
                            ],
                            spacing=8, vertical_alignment=ft.CrossAxisAlignment.CENTER,
                        ),
                        col={"xs": 12, "md": 7},
                    ),
                    ft.Container(
                        ft.Row(
                            [
                                theme.etiquette("étudié" if courant else "étudier",
                                                theme.BLEU if courant else theme.GRIS,
                                                theme.BLEU_CLAIR if courant else theme.GRIS_CLAIR,
                                                ft.Icons.VISIBILITY),
                                hydrogrammes.bouton(self.page, self.etat, ouvrage.id),
                                ft.IconButton(ft.Icons.OPEN_IN_NEW,
                                              tooltip="Étudier cet ouvrage", on_click=etudier),
                                ft.IconButton(
                                    ft.Icons.EXPAND_LESS if ouvert else ft.Icons.EXPAND_MORE,
                                    tooltip="Replier" if ouvert else "Déplier",
                                    on_click=basculer),
                                ft.IconButton(ft.Icons.CONTENT_COPY,
                                              tooltip="Dupliquer cet ouvrage (variante)",
                                              on_click=dupliquer),
                                ft.IconButton(ft.Icons.DELETE_OUTLINE,
                                              tooltip="Supprimer cet ouvrage",
                                              on_click=supprimer),
                            ],
                            spacing=4, alignment=ft.MainAxisAlignment.END, wrap=True,
                            run_spacing=4, vertical_alignment=ft.CrossAxisAlignment.CENTER,
                        ),
                        col={"xs": 12, "md": 5},
                    ),
                ],
                spacing=8, run_spacing=8,
                vertical_alignment=ft.CrossAxisAlignment.CENTER,
            ),
        ]
        if ouvert:
            contenu += [ft.Divider(height=14), raccordement] + cases
            contenu += [
                ft.TextField(label="Remarque", value=ouvrage.note, dense=True, border_radius=10,
                             on_change=maj_note),
                ft.Divider(height=14),
            ] + [self.bloc_derive(chiffres_de)]
            if self.mode:
                pass        # version 4 : ni « Retenir », ni mélange des deux modules
            elif ouvrage.existant:
                contenu.append(theme.etiquette(
                    "Ouvrage existant : vérifié par simulation, jamais redimensionné",
                    theme.ARDOISE, theme.GRIS_CLAIR, ft.Icons.LOCK_OUTLINE))
            elif fiche is not None and fiche.minimum_defini:
                # Un texte extensible dans une rangée qui passe à la ligne ne
                # s'affiche pas (Flet) : la précision va sous le bouton.
                contenu.append(ft.Column(
                    [
                        ft.Row([theme.bouton_secondaire(
                            f"Retenir {theme.nombre(fiche.volume_a_retenir_m3 * simulation.MARGE_PROPOSEE, 1)} m³ "
                            "pour l'ouvrage projeté", ft.Icons.AUTO_FIX_HIGH, reprendre)],
                            wrap=True),
                        ft.Text(theme.fr(f"{fiche.base_retenue_texte} + 10 % de marge"),
                                size=11.5, color=theme.GRIS, no_wrap=False),
                    ],
                    spacing=4))
        return ft.Container(
            content=ft.Column(contenu, spacing=8),
            padding=16,
            border_radius=theme.RAYON,
            bgcolor=ft.Colors.SURFACE_CONTAINER_HIGHEST,
            border=ft.border.all(2 if courant else 1,
                                 theme.BLEU if courant else ft.Colors.OUTLINE_VARIANT),
        )

    def _resume(self, ouvrage) -> str:
        systeme = self.etat.systeme
        aval = systeme.aval(ouvrage.id)
        versants = systeme.versants_de(ouvrage.id)
        amonts = systeme.amonts_directs(ouvrage.id)
        entrees = []
        if versants:
            entrees.append(f"{len(versants)} bassin(s) versant(s)")
        if amonts:
            entrees.append(f"{len(amonts)} bassin(s) amont")
        if self.dim:
            if ouvrage.existant:
                debut = (f"existant figé · {theme.nombre(ouvrage.etude.bassin.volume_total_m3, 1)}"
                         " m³ · ")
            else:
                fiche = self.etat.fiche(ouvrage.id)
                debut = (f"à dimensionner · {LIBELLES_SCENARIOS[ouvrage.scenario].split(' (')[0]}"
                         + (f" · minimal {fiche.volume_minimal_texte} m³" if fiche else "")
                         + " · ")
            return theme.fr(debut + (", ".join(entrees) if entrees else "aucun apport")
                            + " → " + (aval.nom if aval is not None else "exutoire"))
        return theme.fr(
            ("existant · " if ouvrage.existant and not self.sim else "")
            + f"{theme.nombre(ouvrage.etude.bassin.volume_total_m3, 1)} m³ · "
            f"ajutage {theme.nombre(ouvrage.etude.bassin.debit_ajutage_ls, 2)} l/s · "
            + (", ".join(entrees) if entrees else "aucun apport")
            + " → " + (aval.nom if aval is not None else "exutoire"))

    # ------------------------------------------------------------ tableau
    def _tableau(self) -> ft.Control:
        if self.dim:
            return self._tableau_dimensionnement()
        if self.sim:
            return self._tableau_simulation()
        systeme = self.etat.systeme
        lignes = []
        for fiche in self.etat.fiches:
            o = fiche.ouvrage
            aval = systeme.aval(o.id)
            couleur, fond = theme.COULEURS_STATUT.get(fiche.statut, (theme.GRIS, theme.GRIS_CLAIR))
            res = fiche.resultat
            lignes.append(ft.DataRow(cells=[
                ft.DataCell(ft.Text(o.nom + (" (existant)" if o.existant else ""), size=12,
                                    weight=ft.FontWeight.W_600)),
                ft.DataCell(ft.Text(aval.nom if aval is not None else "exutoire", size=12)),
                ft.DataCell(ft.Text(theme.nombre(fiche.aire_ponderee_propre_m2, 0), size=12)),
                ft.DataCell(ft.Text(theme.nombre(fiche.aire_ponderee_amont_m2, 0), size=12)),
                ft.DataCell(ft.Text(fiche.volume_minimal_texte, size=12)),
                ft.DataCell(ft.Text(res.duree_critique_hm if res.dimensionnable else "—", size=12)),
                ft.DataCell(ft.Text(res.temps_vidange_hm, size=12,
                                    color=theme.ROUGE
                                    if res.temps_vidange_h > systeme.temps_vidange_max_h else None)),
                ft.DataCell(ft.Text(_minimum_court(res.surface_infiltration_min_m2, 1,
                                                   res.minima_calcules or not
                                                   self.etat.minima_disponibles), size=12)),
                ft.DataCell(ft.Text(_minimum_court(res.debit_ajutage_min_ls, 3,
                                                   res.minima_calcules or not
                                                   self.etat.minima_disponibles), size=12)),
                ft.DataCell(ft.Text(theme.nombre(fiche.volume_encode_m3, 1), size=12)),
                ft.DataCell(ft.Text(theme.nombre(fiche.volume_requis_projete_m3, 1)
                                    if fiche.minimum_defini else "—", size=12,
                                    weight=ft.FontWeight.W_700 if fiche.projete_differe
                                    else None)),
                ft.DataCell(ft.Container(
                    ft.Text(theme.LIBELLES_STATUT.get(fiche.statut, fiche.statut), size=11,
                            color=couleur, weight=ft.FontWeight.W_700),
                    bgcolor=fond, padding=ft.padding.symmetric(3, 8), border_radius=8)),
            ]))
        tableau = theme.tableau_defilant(
            ft.DataTable(
                columns=theme.entete_tableau(
                    ["Bassin d'orage", "Vers", "S active propre [m²]", "S active amont [m²]",
                     "V minimal [m³]", "Pluie critique", "Vidange", "S infiltration min [m²]",
                     "Q ajutage min [l/s]", "V encodé [m³]", "V requis [m³]", "Statut"]),
                rows=lignes, column_spacing=16, heading_row_height=38,
                data_row_max_height=44, divider_thickness=0.4,
            )
        )
        return ft.Column([tableau, ft.Text(
            "Dimensionnement (ouvrage minimal du scénario) : V minimal, pluie critique, "
            "vidange et minima. Ouvrage projeté (tel qu'il est encodé, simulé sous sa propre "
            "averse critique) : V encodé, V requis et statut.",
            size=11, color=theme.GRIS, no_wrap=False)], spacing=6)

    def _tableau_dimensionnement(self) -> ft.Control:
        systeme = self.etat.systeme
        lignes = []
        for fiche in self.etat.fiches:
            o, res = fiche.ouvrage, fiche.resultat
            aval = systeme.aval(o.id)
            calcules = res.minima_calcules or not self.etat.minima_disponibles
            if o.existant:
                sim = fiche.simulation
                role = "existant figé"
                volume = theme.nombre(o.etude.bassin.volume_total_m3, 1)
                detail = (theme.fr(f"déborde de {sim.volume_debordement_m3:.1f} m³")
                          if sim is not None and sim.debordement else "pris tel quel")
                cellules = [volume, detail, "—", "—", "—", "—"]
            else:
                role = LIBELLES_SCENARIOS[o.scenario].split(" (")[0]
                cellules = [fiche.volume_minimal_texte,
                            res.duree_critique_hm if res.dimensionnable else "—",
                            res.temps_vidange_hm,
                            _minimum_court(res.surface_infiltration_min_m2, 1, calcules),
                            _minimum_court(res.debit_ajutage_min_ls, 3, calcules), ""]
            lignes.append(ft.DataRow(cells=[
                ft.DataCell(ft.Text(o.nom, size=12, weight=ft.FontWeight.W_600)),
                ft.DataCell(ft.Text(aval.nom if aval is not None else "exutoire", size=12)),
                ft.DataCell(ft.Text(role, size=12)),
                ft.DataCell(ft.Text(theme.nombre(fiche.aire_ponderee_propre_m2, 0), size=12)),
                ft.DataCell(ft.Text(theme.nombre(fiche.aire_ponderee_amont_m2, 0), size=12)),
            ] + [ft.DataCell(ft.Text(c, size=12)) for c in cellules[:5]]))
        tableau = theme.tableau_defilant(ft.DataTable(
            columns=theme.entete_tableau(
                ["Bassin d'orage", "Vers", "Scénario ou rôle", "S active propre [m²]",
                 "S active amont [m²]", "V minimal [m³]", "Pluie critique", "Vidange",
                 "S infiltration min [m²]", "Q ajutage min [l/s]"]),
            rows=lignes, column_spacing=16, heading_row_height=38,
            data_row_max_height=44, divider_thickness=0.4))
        return ft.Column([tableau, ft.Text(
            "Ouvrage minimal de chaque bassin d'orage à dimensionner, calculé de l'amont vers "
            "l'aval : chaque ouvrage reçoit ce que restituent ses amonts minimaux ou existants "
            "figés. Pour un ouvrage figé : son volume réel et son comportement.",
            size=11, color=theme.GRIS, no_wrap=False)], spacing=6)

    def _tableau_simulation(self) -> ft.Control:
        systeme = self.etat.systeme
        lignes = []
        for fiche in self.etat.fiches:
            o, sim = fiche.ouvrage, fiche.simulation
            aval = systeme.aval(o.id)
            couleur, fond = theme.COULEURS_STATUT.get(fiche.statut, (theme.GRIS, theme.GRIS_CLAIR))
            lignes.append(ft.DataRow(cells=[
                ft.DataCell(ft.Text(o.nom, size=12, weight=ft.FontWeight.W_600)),
                ft.DataCell(ft.Container(
                    ft.Text(theme.LIBELLES_STATUT.get(fiche.statut, fiche.statut), size=11,
                            color=couleur, weight=ft.FontWeight.W_700),
                    bgcolor=fond, padding=ft.padding.symmetric(3, 8), border_radius=8)),
                ft.DataCell(ft.Text(aval.nom if aval is not None else "exutoire", size=12)),
                ft.DataCell(ft.Text(theme.nombre(fiche.volume_encode_m3, 1), size=12)),
                ft.DataCell(ft.Text(theme.nombre(fiche.volume_requis_ouvrage_m3, 1)
                                    if fiche.requis_connu else "—", size=12)),
                ft.DataCell(ft.Text(sim.taux_remplissage_texte if sim else "—", size=12)),
                ft.DataCell(ft.Text(theme.nombre(sim.volume_debordement_m3, 2) if sim else "—",
                                    size=12)),
                ft.DataCell(ft.Text(sim.temps_vidange_h_texte if sim else "—", size=12,
                                    color=theme.ROUGE if sim and sim.temps_vidange_h
                                    > systeme.temps_vidange_max_h else None)),
                ft.DataCell(ft.Text(theme.nombre(fiche.aire_ponderee_propre_m2, 0), size=12)),
            ]))
        tableau = theme.tableau_defilant(ft.DataTable(
            columns=theme.entete_tableau(
                ["Bassin d'orage", "Statut", "Vers", "V encodé [m³]", "V requis [m³]",
                 "Remplissage [%]", "Débordement [m³]", "Vidange", "S active propre [m²]"]),
            rows=lignes, column_spacing=16, heading_row_height=38,
            data_row_max_height=44, divider_thickness=0.4))
        return ft.Column([tableau, ft.Text(
            "Chaque ouvrage tel qu'il est encodé, sous sa propre averse critique (pluie de "
            "projet) ; V requis : volume qu'il lui faudrait pour ne pas déborder.",
            size=11, color=theme.GRIS, no_wrap=False)], spacing=6)

    def _reprendre_reseau(self, _=None) -> None:
        """Remplace le réseau de ce module par celui de l'autre, après confirmation."""
        depuis = reseau.SIMULATION if self.dim else reseau.DIMENSIONNEMENT
        marge = {"valeur": reseau.MARGE_COPIE}
        if self.dim:
            texte = ("Le réseau de dimensionnement sera remplacé par celui de la plaquette "
                     "Simulation : mêmes ouvrages, mêmes raccordements. Les exutoires encodés "
                     "(infiltration, ajutage) deviennent les données du dimensionnement ; le "
                     "scénario et l'état « figé » des ouvrages déjà présents ici sont conservés.")
            options = None
        else:
            texte = ("Le réseau de simulation sera remplacé par celui de la plaquette "
                     "Dimensionnement : mêmes ouvrages, mêmes raccordements ; chaque ouvrage "
                     "dimensionné devient un ouvrage encodé (volume minimal, exutoires de son "
                     "scénario), chaque ouvrage existant figé est repris tel quel.")

            def choisir(e):
                marge["valeur"] = 1.0 if e.control.value == "0" else reseau.MARGE_COPIE

            options = ft.RadioGroup(
                value="10", on_change=choisir,
                content=ft.Column([ft.Radio(value="10", label="Volume minimal + 10 % (arrondi)"),
                                   ft.Radio(value="0", label="Volume minimal exact")],
                                  spacing=0))

        def valider(_=None):
            self.page.close(dialogue)
            self.etat.reprendre_reseau(depuis, marge["valeur"])
            self.rafraichir()
            self.notifier("Réseau repris : ajustez librement les ouvrages de cette plaquette.",
                          "succes")

        dialogue = ft.AlertDialog(
            modal=True,
            title=ft.Text("Reprendre le réseau de la simulation" if self.dim
                          else "Reprendre le réseau du dimensionnement"),
            content=ft.Column([ft.Text(texte, size=13, no_wrap=False)]
                              + ([options] if options else [])
                              + [ft.Text("Annulable par Ctrl+Z.", size=11.5, color=theme.GRIS)],
                              tight=True, spacing=10, width=460),
            actions=[ft.TextButton("Annuler", on_click=lambda _: self.page.close(dialogue)),
                     ft.FilledButton("Remplacer le réseau", on_click=valider)])
        self.dialogue_reprise = dialogue
        self.page.open(dialogue)

    # ------------------------------------------------------------- actions
    def _ajouter(self, _=None) -> None:
        ouvrage = self.etat.ajouter_ouvrage()
        self._ouvert = ouvrage.id
        self.rafraichir()
        self.notifier(f"« {ouvrage.nom} » ajouté. Raccordez-lui un bassin versant.", "succes")

    def _basculer_minima(self, e: ft.ControlEvent) -> None:
        """Les minima par ouvrage coûtent cher : ils se demandent explicitement."""
        self.etat.minima_demandes = bool(e.control.value)
        self.rafraichir()

    def _dimensionner(self, _=None) -> None:
        retenus = self.etat.dimensionner_le_reseau()
        self.rafraichir()
        traites = [r for r in retenus if r.dimensionne]
        existants = [r for r in retenus if r.existant]
        laisses = [r for r in retenus if not r.dimensionne and not r.existant]
        detail = " · ".join(theme.fr(f"{r.nom} {r.volume_m3:.1f} m³") for r in traites)
        if existants:
            detail += (" — existant(s) conservé(s) : "
                       + ", ".join(f"« {r.nom} »" for r in existants))
        if laisses:
            # Le bouton promet « un volume pour chacun » : taire ceux qu'on n'a
            # pas pu calculer laisserait croire le réseau dimensionné.
            manques = " ; ".join(f"« {r.nom} » : {r.raison}" for r in laisses)
            self.notifier(
                (f"Dimensionné : {detail}. " if traites else "")
                + f"Non dimensionné — {manques}", "alerte")
        else:
            self.notifier(f"Dimensionnement en cascade : {detail}", "succes")

    # --------------------------------------------------------------- rendu
    def resultats(self) -> List[ft.Control]:
        systeme = self.etat.systeme
        if not systeme.ouvrages:
            # Ni volumes ni tableau d'ouvrages : il n'y en a pas.
            return [theme.message(
                f"Aucun bassin d'orage : les {len(systeme.bassins_versants)} bassin(s) "
                "versant(s) se rejettent directement à l'exutoire. Cliquez sur l'exutoire ou "
                "sur un bassin versant du schéma pour voir ses débits.", "info")]
        fiches = self.etat.fiches
        if self.dim:
            return self._resultats_dimensionnement(fiches)
        total_min = sum(f.volume_minimal_m3 for f in fiches)
        defini = all(f.minimum_defini for f in fiches)
        insuffisants = [f for f in fiches if not f.suffisant and f.volume_encode_m3 > 0]
        blocs: List[ft.Control] = [
            ft.Row(
                [
                    theme.etiquette(f"{len(systeme.ouvrages)} bassin(s) d'orage", theme.BLEU,
                                    theme.BLEU_CLAIR, ft.Icons.WATER_DAMAGE),
                    theme.etiquette(
                        f"Volume encodé {theme.nombre(systeme.volume_total_m3, 1)} m³",
                        theme.ARDOISE, theme.GRIS_CLAIR, ft.Icons.STACKED_LINE_CHART),
                ] + ([] if self.sim else [
                    theme.etiquette(f"Volume minimal cumulé {theme.nombre(total_min, 1)} m³"
                                    if defini else
                                    "Volume minimal cumulé " + reseau.motif_sans_minimum(fiches),
                                    theme.BLEU if defini else theme.ROUGE,
                                    theme.BLEU_CLAIR if defini else theme.ROUGE_CLAIR,
                                    ft.Icons.RULE, multiligne=True),
                ]) + [
                    # Le verdict, lui, vient des ouvrages projetés (simulation).
                    # Rien d'encodé : « aucun débordement » en vert passait pour un
                    # verdict favorable sur un projet vide.
                    theme.etiquette(
                        ("Ouvrages" if self.sim else "Ouvrages projetés") + " : aucun volume encodé",
                        theme.GRIS, theme.GRIS_CLAIR,
                        ft.Icons.FACT_CHECK, multiligne=True)
                    if not any(f.volume_encode_m3 > 0 for f in fiches) else
                    theme.etiquette(
                        ("Ouvrages" if self.sim else "Ouvrages projetés")
                        + (" : aucun débordement" if not insuffisants else
                           f" : {len(insuffisants)} débordement(s)"),
                        theme.VERT if not insuffisants else theme.ROUGE,
                        theme.VERT_CLAIR if not insuffisants else theme.ROUGE_CLAIR,
                        ft.Icons.FACT_CHECK, multiligne=True),
                ],
                wrap=True, spacing=8, run_spacing=8,
            ),
        ]
        for anomalie in systeme.anomalies():
            blocs.append(theme.message(anomalie, "alerte"))
        if insuffisants:
            blocs.append(theme.message(
                "Ces ouvrages surversent pour la pluie de projet : "
                + ", ".join(f"« {f.nom} »" for f in insuffisants)
                + (". Ajustez leur volume ou leurs exutoires (sous-plaquette « Ouvrage »), ou "
                   "reprenez le réseau du dimensionnement." if self.sim else
                   ". Le dimensionnement en cascade propose un volume pour chacun."), "erreur"))
        if not self.etat.minima_disponibles and not self.sim:
            blocs.append(ft.Row(
                [
                    ft.Switch(value=self.etat.minima_demandes,
                              on_change=self._basculer_minima),
                    ft.Text("Calculer aussi la surface d'infiltration minimale et l'ajutage "
                            "minimal de chaque ouvrage — deux dichotomies par bassin, le "
                            "recalcul devient nettement plus long sur un réseau de cette "
                            f"taille ({len(systeme.ouvrages)} ouvrages).",
                            size=12.5, expand=True, no_wrap=False),
                ],
                spacing=8, vertical_alignment=ft.CrossAxisAlignment.CENTER))
        blocs.append(self._tableau())
        return blocs

    def _resultats_dimensionnement(self, fiches) -> List[ft.Control]:
        systeme = self.etat.systeme
        figes = [f for f in fiches if f.ouvrage.existant]
        a_dim = [f for f in fiches if not f.ouvrage.existant]
        defini = all(f.minimum_defini for f in a_dim)
        total = sum(f.volume_minimal_m3 for f in a_dim)
        blocs: List[ft.Control] = [ft.Row(
            [
                theme.etiquette(f"{len(a_dim)} à dimensionner"
                                + (f" · {len(figes)} existant(s) figé(s)" if figes else ""),
                                theme.BLEU, theme.BLEU_CLAIR, ft.Icons.WATER_DAMAGE,
                                multiligne=True),
                theme.etiquette(f"Volume minimal cumulé {theme.nombre(total, 1)} m³" if defini
                                else "Volume minimal cumulé " + reseau.motif_sans_minimum(a_dim),
                                theme.BLEU if defini else theme.ROUGE,
                                theme.BLEU_CLAIR if defini else theme.ROUGE_CLAIR,
                                ft.Icons.RULE, multiligne=True),
            ] + [theme.etiquette(f"« {f.nom} » déborde de "
                                 f"{theme.nombre(f.simulation.volume_debordement_m3, 1)} m³ "
                                 "vers l'aval", theme.ORANGE, theme.ORANGE_CLAIR,
                                 ft.Icons.WARNING_AMBER, multiligne=True)
                 for f in figes if f.simulation is not None and f.simulation.debordement],
            wrap=True, spacing=8, run_spacing=8)]
        for anomalie in systeme.anomalies():
            blocs.append(theme.message(anomalie, "alerte"))
        for retenu in getattr(self.etat, "derniere_cascade", []) or []:
            if not retenu.dimensionne and not retenu.existant and retenu.raison:
                blocs.append(theme.message(f"« {retenu.nom} » : {retenu.raison}.", "alerte"))
        if not self.etat.minima_disponibles:
            blocs.append(ft.Row(
                [
                    ft.Switch(value=self.etat.minima_demandes, on_change=self._basculer_minima),
                    ft.Text("Calculer aussi la surface d'infiltration minimale et l'ajutage "
                            "minimal de chaque ouvrage (calcul plus long sur un réseau de "
                            f"{len(systeme.ouvrages)} ouvrages).",
                            size=12.5, expand=True, no_wrap=False),
                ],
                spacing=8, vertical_alignment=ft.CrossAxisAlignment.CENTER))
        blocs.append(self._tableau())
        return blocs

    def _entete(self):
        """Titre, explication et commandes de la section, selon le module."""
        commun = [
            theme.bouton_principal("Ajouter un bassin d'orage", ft.Icons.ADD, self._ajouter),
            theme.bouton_secondaire("Recalculer", ft.Icons.REFRESH,
                                    lambda _: self.maj_resultats()),
            theme.bouton_secondaire("Débit à l'exutoire", ft.Icons.FOREST,
                                    lambda _: hydrogrammes.ouvrir(self.page, self.etat,
                                                                  hg.CLE_EXUTOIRE)),
        ]
        if self.dim:
            return ("Réseau à dimensionner", (
                "Chaque bassin d'orage est soit à dimensionner — il prend la forme de son "
                "ouvrage minimal selon son scénario —, soit existant et figé — il est pris tel "
                "qu'il est. Le calcul va de l'amont vers l'aval : un ouvrage reçoit ce que "
                "restituent ses amonts minimaux, et le débordement éventuel des ouvrages "
                "figés. Les bassins versants se raccordent dans la plaquette « Bassins "
                "versants »."),
                commun + [theme.bouton_secondaire("Reprendre le réseau de la simulation",
                                                  ft.Icons.SYNC_ALT, self._reprendre_reseau)])
        if self.sim:
            return ("Réseau simulé", (
                "Les ouvrages tels qu'ils sont (ou seront) construits : volume, exutoires, "
                "raccordements. Rien n'est dimensionné ici : on observe comment le système se "
                "comporte, et l'on fait varier les ouvrages pour en voir l'effet."),
                commun + [theme.bouton_secondaire("Reprendre le réseau du dimensionnement",
                                                  ft.Icons.SYNC_ALT, self._reprendre_reseau)])
        return ("Dimensionnement du réseau", None, None)

    def construire(self) -> List[ft.Control]:
        self.zone.controls = self.resultats()
        titre, texte, commandes = self._entete()
        if texte is not None:
            return [
                theme.section(titre, ft.Column(
                    [ft.Text(texte, size=12, color=theme.GRIS, no_wrap=False),
                     ft.Row(commandes, wrap=True, spacing=10), self.zone], spacing=14),
                    ft.Icons.ACCOUNT_TREE),
                theme.section(
                    "Schéma du réseau",
                    ft.Column([schema_flet.indication_clic(), self.bloc_derive(self._schema)],
                              spacing=10),
                    ft.Icons.SCHEMA,
                    "Bassins versants, bassins d'orage et exutoire : cliquez pour voir les débits"),
                ft.Column([self._carte_ouvrage(o) for o in self.etat.systeme.ordre_amont_aval()],
                          spacing=12),
            ]
        return [
            theme.section(
                "Dimensionnement du réseau",
                ft.Column(
                    [
                        ft.Text("Un bassin versant se rejette dans un bassin d'orage, ou "
                                "directement à l'exutoire ; un bassin d'orage se déverse dans "
                                "un autre bassin ou à l'exutoire. Un projet peut ne compter "
                                "aucun bassin d'orage : on y étudie alors les débits des "
                                "bassins versants et de l'exutoire. Les collecteurs sont "
                                "supposés véhiculer tout le débit ; les temps de parcours se "
                                "règlent par bassin versant (décalage).",
                                size=12, color=theme.GRIS),
                        ft.Row(
                            [
                                theme.bouton_principal("Ajouter un bassin d'orage", ft.Icons.ADD,
                                                       self._ajouter),
                                theme.bouton_secondaire("Dimensionner en cascade",
                                                        ft.Icons.AUTO_FIX_HIGH,
                                                        self._dimensionner),
                                theme.bouton_secondaire("Recalculer", ft.Icons.REFRESH,
                                                        lambda _: self.maj_resultats()),
                                theme.bouton_secondaire(
                                    "Débit à l'exutoire", ft.Icons.FOREST,
                                    lambda _: hydrogrammes.ouvrir(self.page, self.etat,
                                                                  hg.CLE_EXUTOIRE)),
                            ],
                            wrap=True, spacing=10,
                        ),
                        ft.Text("« Dimensionner en cascade » fixe, de l'amont vers l'aval, "
                                "chaque ouvrage projeté à partir de son dimensionnement : un "
                                "ouvrage amont correctement dimensionné ne surverse plus, et "
                                "l'ouvrage aval s'en trouve allégé. Les exutoires de chaque "
                                "ouvrage sont accordés à son scénario, comme le fait « Reprendre "
                                "le dimensionnement » ; le volume retenu (+ 10 %) tient compte "
                                "de l'eau gardée sous l'axe de l'ajutage. Les ouvrages "
                                "existants ne sont pas modifiés.",
                                size=11.5, color=theme.GRIS),
                        self.zone,
                    ],
                    spacing=14,
                ),
                ft.Icons.ACCOUNT_TREE,
            ),
            theme.section(
                "Schéma du réseau",
                ft.Column([schema_flet.indication_clic(), self.bloc_derive(self._schema)],
                          spacing=10),
                ft.Icons.SCHEMA,
                "Bassins versants, bassins d'orage et exutoire : cliquez pour voir les débits",
            ),
            ft.Column([self._carte_ouvrage(o) for o in self.etat.systeme.ordre_amont_aval()],
                      spacing=12),
        ]

    def _schema(self) -> ft.Control:
        """Le réseau tel qu'il se construit, chaque objet ouvrant ses débits."""
        from ...reports import schema as schema_module

        schema = schema_module.construire(self.etat.systeme, self.etat.fiches,
                                          mode=self.mode)

        def ouvrir(cle: str, sortie: bool = False) -> None:
            hydrogrammes.ouvrir(self.page, self.etat, cle,
                                hg.SORTIE if sortie and hg.genre_de(cle) == hg.OUVRAGE else None)

        return schema_flet.construire(schema, 0.9, ouvrir)
