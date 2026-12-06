"""Vue « Projet » : identification, commune, récurrence, contraintes, sauvegarde.

Les surfaces ont quitté cet onglet pour celui des **bassins versants** : un
projet peut en compter plusieurs, chacun avec son propre tableau de surfaces et
son propre raccordement. Ce qui reste ici est ce qui vaut pour tout le système.

Version 4 : tout ce qui s'encode ici est **commun** au dimensionnement et à la
simulation ; la composition du projet montre, côte à côte, ce que chacun des
deux modules en fait (ses ouvrages, ses raccordements).
"""

from __future__ import annotations

import os
from typing import List, Optional

import flet as ft

from ...core import rainfall, reseau
from .. import theme
from ..state import (EXTENSION_PROJET, destination_utilisable, repertoire_documents,
                     source_utilisable)
from .base import Vue


class VueProjet(Vue):
    titre = "Projet"
    icone = ft.Icons.FOLDER_OPEN
    sous_titre = "Données communes au dimensionnement et à la simulation"

    def __init__(self, page, etat):
        super().__init__(page, etat)
        #: Fourni par l'application : ouvre une plaquette (« Dimensionnement:Réseau »).
        self.naviguer = None
        self._selecteur_export: Optional[ft.FilePicker] = None
        self._selecteur_import: Optional[ft.FilePicker] = None
        self._dernier_export: str = ""

    # ---------------------------------------------------------------- commune
    def _ouvrir_selecteur_commune(self, e=None) -> None:
        hauteur_ecran = self.page.height or 800
        largeur_ecran = self.page.width or 1000
        resultats = ft.ListView(spacing=2, height=max(200, min(360, hauteur_ecran - 320)))
        champ = ft.TextField(
            label="Rechercher une commune ou un code INS",
            autofocus=True,
            prefix_icon=ft.Icons.SEARCH,
            border_radius=10,
            dense=True,
        )
        filtre_wallonnes = ft.Checkbox(label="Communes wallonnes uniquement", value=True)

        def remplir(_=None) -> None:
            resultats.controls = []
            for commune in rainfall.rechercher_communes(
                champ.value or "", limite=60, wallonnes_seulement=bool(filtre_wallonnes.value)
            ):
                resultats.controls.append(
                    ft.ListTile(
                        title=ft.Text(commune.nom, size=14, weight=ft.FontWeight.W_600),
                        subtitle=ft.Text(
                            f"INS {commune.ins} · "
                            + ("Montana + QDF" if commune.a_montana and commune.a_qdf
                               else ("QDF seul" if commune.a_qdf else "Montana seul")),
                            size=11,
                            color=theme.GRIS,
                        ),
                        leading=ft.Icon(ft.Icons.LOCATION_CITY,
                                        color=ft.Colors.PRIMARY if commune.wallonne else theme.GRIS),
                        selected=commune.ins == self.etat.projet.commune_ins,
                        on_click=lambda _, c=commune: choisir(c),
                        dense=True,
                    )
                )
            try:
                resultats.update()
            except Exception:
                pass  # le dialogue n'est pas encore attaché à la page

        def choisir(commune: rainfall.Commune) -> None:
            self.etat.definir_commune(commune)
            self.page.close(dialogue)
            self.rafraichir()
            self.notifier(f"Commune : {commune.nom}", "succes")

        champ.on_change = remplir
        filtre_wallonnes.on_change = remplir
        dialogue = ft.AlertDialog(
            modal=True,
            title=ft.Text("Choisir la commune"),
            content=ft.Container(
                ft.Column([champ, filtre_wallonnes, resultats], spacing=10, tight=True),
                width=min(460, largeur_ecran - 60),
            ),
            actions=[ft.TextButton("Fermer", on_click=lambda _: self.page.close(dialogue))],
        )
        self.page.open(dialogue)
        remplir()

    # ---------------------------------------------------------------- rendu
    # ---------------------------------------------------- import / export
    def _sur_mobile(self) -> bool:
        try:
            return self.page.platform in (ft.PagePlatform.ANDROID, ft.PagePlatform.IOS)
        except Exception:
            return False

    def _exporter(self, _=None) -> None:
        """Demande la destination, puis n'écrit qu'elle.

        L'ordre compte. Écrire d'abord dans un dossier interne, annoncer
        « enregistré », puis seulement ouvrir le sélecteur, revenait à annoncer
        un succès avant l'arbitrage de l'utilisateur : qui annulait la boîte de
        dialogue avait pourtant un fichier sur le disque, dans un dossier qu'il
        n'avait pas choisi et où les exports s'accumulaient.

        Android fait exception : son sélecteur ne rend qu'un URI du Storage
        Access Framework, que Python ne sait pas ouvrir. Là, écrire dans le
        dossier de l'application est le seul chemin possible, et c'est annoncé
        comme tel.
        """
        if self._sur_mobile():
            self._exporter_dans_le_dossier_interne()
            return
        if self._selecteur_export is None:
            self._selecteur_export = ft.FilePicker(on_result=self._destination_choisie)
            self.page.overlay.append(self._selecteur_export)
            self.page.update()
        try:
            self._selecteur_export.save_file(
                dialog_title="Enregistrer le projet",
                file_name=os.path.basename(self.etat.nom_fichier_projet()),
                allowed_extensions=[EXTENSION_PROJET],
            )
        except Exception:
            # Pas de sélecteur sur cette plateforme : le dossier interne reste
            # la seule destination possible, et on le dit.
            self._exporter_dans_le_dossier_interne()

    def _destination_choisie(self, e: ft.FilePickerResultEvent) -> None:
        """Suite du sélecteur : rien n'a encore été écrit à ce stade."""
        cible = getattr(e, "path", None)
        if not cible:
            return  # annulation : aucun fichier, aucun message de succès
        if not cible.lower().endswith("." + EXTENSION_PROJET):
            cible = f"{cible}.{EXTENSION_PROJET}"
        if not destination_utilisable(cible):
            self.notifier("Cet emplacement n'est pas accessible en écriture directe ; "
                          "le projet est enregistré dans le dossier de l'application.", "alerte")
            self._exporter_dans_le_dossier_interne()
            return
        try:
            chemin = self.etat.exporter_vers(cible)
        except Exception as exc:
            self.notifier(f"Enregistrement impossible : {type(exc).__name__} — {exc}", "erreur")
            return
        self._dernier_export = chemin
        self.rafraichir()
        self.notifier(f"Projet enregistré dans {chemin}", "succes")

    def _exporter_dans_le_dossier_interne(self) -> None:
        """Dernier recours : le dossier de l'application, annoncé sans détour."""
        try:
            chemin = self.etat.exporter_vers(
                os.path.join(repertoire_documents(),
                             os.path.basename(self.etat.nom_fichier_projet())))
        except Exception as exc:
            self.notifier(f"Enregistrement impossible : {type(exc).__name__} — {exc}", "erreur")
            return
        self._dernier_export = chemin
        self.rafraichir()
        self.notifier(f"Projet enregistré : {chemin}", "succes")

    def _importer(self, _=None) -> None:
        if self._selecteur_import is None:
            def _resultat(e: ft.FilePickerResultEvent) -> None:
                fichiers = getattr(e, "files", None) or []
                chemin = getattr(fichiers[0], "path", None) if fichiers else None
                if not chemin:
                    return
                self.charger_fichier(chemin)

            self._selecteur_import = ft.FilePicker(on_result=_resultat)
            self.page.overlay.append(self._selecteur_import)
            self.page.update()
        try:
            self._selecteur_import.pick_files(
                dialog_title="Ouvrir un projet HydroBassin",
                allow_multiple=False,
                allowed_extensions=[EXTENSION_PROJET],
            )
        except Exception as exc:
            self.notifier(f"Le sélecteur de fichiers n'est pas disponible ici ({exc}).", "erreur")

    def charger_fichier(self, chemin: str) -> bool:
        """Charge un projet et reconstruit la vue. Renvoie False en cas d'échec."""
        if not source_utilisable(chemin):
            self.notifier(
                "Ce fichier n'est pas accessible directement. Copiez-le dans le dossier "
                "Téléchargements ou Documents, puis réessayez.", "erreur")
            return False
        try:
            self.etat.importer_fichier(chemin)
        except Exception as exc:
            self.notifier(str(exc), "erreur")
            return False
        self.rafraichir()
        systeme = self.etat.systeme
        self.notifier(
            f"Projet « {systeme.nom_projet or os.path.basename(chemin)} » chargé : "
            f"{len(systeme.bassins_versants)} bassin(s) versant(s), "
            f"{len(systeme.ouvrages)} bassin(s) d'orage.", "succes")
        return True

    def _bloc_sauvegarde(self) -> ft.Control:
        lignes: List[ft.Control] = [
            ft.Text("Un projet exporté se recharge tel quel : bassins versants, bassins "
                    "d'orage, raccordements, sol, ouvrages et scénarios. De quoi reprendre "
                    "une étude sans tout resaisir, ou la transmettre à un collègue. Les "
                    "projets enregistrés par une version antérieure se rechargent aussi.",
                    size=12, color=theme.GRIS),
            ft.Row(
                [
                    theme.bouton_principal("Exporter le projet", ft.Icons.SAVE, self._exporter),
                    theme.bouton_secondaire("Importer un projet", ft.Icons.FOLDER_OPEN,
                                            self._importer),
                ],
                spacing=10,
                wrap=True,
            ),
        ]
        if self._dernier_export:
            lignes.append(ft.Text(f"Dernier enregistrement : {self._dernier_export}",
                                  size=11, color=theme.GRIS, selectable=True))
        return ft.Column(lignes, spacing=12)

    def construire(self) -> List[ft.Control]:
        systeme = self.etat.systeme
        commune = rainfall.commune_par_ins(systeme.commune_ins)

        def maj_texte(champ: str):
            def _f(e: ft.ControlEvent) -> None:
                # L'identification appartient au système : l'écrire sur l'étude
                # d'un ouvrage serait effacé à la synchronisation suivante.
                setattr(systeme, champ, e.control.value)
            return _f

        identification = ft.ResponsiveRow(
            [
                ft.Container(ft.TextField(label="Nom du projet", value=systeme.nom_projet,
                                          dense=True, border_radius=10,
                                          on_change=maj_texte("nom_projet")),
                             col={"xs": 12, "md": 6}),
                ft.Container(ft.TextField(label="Localisation", value=systeme.localisation,
                                          dense=True, border_radius=10,
                                          on_change=maj_texte("localisation")),
                             col={"xs": 12, "md": 6}),
                ft.Container(ft.TextField(label="Auteur du calcul", value=systeme.auteur,
                                          dense=True, border_radius=10,
                                          on_change=maj_texte("auteur")),
                             col={"xs": 12, "md": 6}),
                ft.Container(ft.TextField(label="Remarques", value=systeme.remarques, dense=True,
                                          multiline=True, min_lines=1, max_lines=3,
                                          border_radius=10, on_change=maj_texte("remarques")),
                             col={"xs": 12, "md": 6}),
            ],
            spacing=12,
            run_spacing=12,
        )

        def maj_recurrence(e: ft.ControlEvent) -> None:
            self.etat.definir("periode_retour", int(e.control.value))
            self.rafraichir()

        def maj_source(e: ft.ControlEvent) -> None:
            self.etat.definir("source_pluie", e.control.value)
            self.rafraichir()

        sources = [ft.dropdown.Option(rainfall.SOURCE_MONTANA, "Montana")]
        if commune and commune.a_qdf:
            sources.append(ft.dropdown.Option(rainfall.SOURCE_QDF, "Tables QDF"))
        source_effective = rainfall.SourcePluie(
            systeme.commune_ins, systeme.periode_retour, systeme.source_pluie).source

        pluie = ft.ResponsiveRow(
            [
                ft.Container(
                    ft.Column(
                        [
                            ft.Text("Commune", size=12, color=theme.GRIS,
                                    weight=ft.FontWeight.W_600),
                            ft.Container(
                                content=ft.Row(
                                    [
                                        ft.Icon(ft.Icons.LOCATION_CITY, color=ft.Colors.PRIMARY),
                                        ft.Column(
                                            [
                                                ft.Text(systeme.commune_nom, size=16,
                                                        weight=ft.FontWeight.W_700),
                                                ft.Text(f"INS {systeme.commune_ins}", size=11,
                                                        color=theme.GRIS),
                                            ],
                                            spacing=0,
                                            expand=True,
                                        ),
                                        ft.Icon(ft.Icons.CHEVRON_RIGHT, color=theme.GRIS),
                                    ],
                                    spacing=12,
                                ),
                                on_click=self._ouvrir_selecteur_commune,
                                padding=ft.padding.symmetric(12, 14),
                                border_radius=10,
                                border=ft.border.all(1, ft.Colors.OUTLINE_VARIANT),
                                ink=True,
                            ),
                        ],
                        spacing=6,
                    ),
                    col={"xs": 12, "md": 5},
                ),
                ft.Container(
                    ft.Dropdown(
                        label="Période de retour",
                        value=str(systeme.periode_retour),
                        options=[ft.dropdown.Option(str(rp), f"{rp} ans")
                                 for rp in rainfall.RETURN_PERIODS],
                        on_change=maj_recurrence,
                        dense=True,
                        border_radius=10,
                    ),
                    col={"xs": 6, "md": 3},
                ),
                ft.Container(
                    ft.Dropdown(
                        label="Source des pluies",
                        value=source_effective,
                        options=sources,
                        on_change=maj_source,
                        dense=True,
                        border_radius=10,
                    ),
                    col={"xs": 6, "md": 4},
                ),
            ],
            spacing=12,
            run_spacing=12,
        )

        avertissements: List[ft.Control] = [ft.Text(
            "Montana : i = a · t^(−b), coefficients du GTI sur trois plages de durées — "
            "formule continue : la durée critique est cherchée par pas de 5 min, de 10 min à "
            "60 jours, comme dans la fiche de calcul du GTI. "
            "Tables QDF : hauteurs du GTI pour 19 durées (10 min à 30 j), restituées telles "
            "quelles à ces durées ; entre deux d'entre elles, l'application interpole en "
            "échelle log-log.", size=11.5, color=theme.GRIS, no_wrap=False)]
        if systeme.periode_retour < 25:
            avertissements.append(theme.message(
                "Le GTI recommande une période de retour d'au moins 25 ans pour le "
                "dimensionnement.", "alerte"))
        if commune and not commune.a_montana:
            avertissements.append(theme.message(
                f"{commune.nom} ne dispose pas des coefficients de Montana dans le GTI : "
                "les tables QDF sont utilisées (interpolation logarithmique).", "info"))

        def maj_vidange(v: float) -> None:
            self.etat.definir("temps_vidange_max_h", max(v, 0.0))

        def maj_securite(v: float) -> None:
            self.etat.definir("coef_securite_infiltration", max(v, 1e-9))

        contraintes = ft.ResponsiveRow(
            [
                theme.champ_nombre("Temps de vidange maximum", systeme.temps_vidange_max_h,
                                   maj_vidange, "h",
                                   "après la pluie — grand bassin versant : après la fin du "
                                   "ruissellement · GTI : 48 h",
                                   on_valide=self.maj_resultats,
                                   col={"xs": 12, "sm": 6, "md": 4},
                                   domaine="temps_vidange_max_h"),
                theme.champ_nombre("Coefficient de sécurité sur K",
                                   systeme.coef_securite_infiltration, maj_securite, "—",
                                   "GTI : 2", on_valide=self.maj_resultats,
                                   col={"xs": 12, "sm": 6, "md": 4},
                                   domaine="coef_securite_infiltration"),
            ],
            spacing=12,
            run_spacing=12,
        )

        self.zone.controls = self.resultats()
        return [
            theme.message(
                "Tout ce qui s'encode ici vaut pour les deux modules : identification, "
                "pluie de projet et contraintes du GTI — comme les bassins versants. Les "
                "bassins d'orage et leurs raccordements, eux, sont propres à chaque module : "
                "le Dimensionnement cherche les ouvrages minimaux, la Simulation éprouve les "
                "ouvrages tels qu'ils sont encodés.", "info"),
            theme.section("Identification du projet", identification, ft.Icons.EDIT_DOCUMENT),
            theme.section("Sauvegarde du projet", self._bloc_sauvegarde(), ft.Icons.SAVE_ALT,
                          "Exporter pour reprendre plus tard · importer un projet existant"),
            theme.section("Pluie de projet", ft.Column([pluie] + avertissements, spacing=12),
                          ft.Icons.WATER_DROP_OUTLINED,
                          "Pluies statistiques du GTI (Région wallonne) · commune au "
                          "dimensionnement et à la simulation"),
            theme.section("Contraintes du GTI", ft.Column([contraintes, ft.Text(
                "Dimensionnement : l'ouvrage minimal doit se vider dans ce délai. "
                "Simulation : un ouvrage encodé qui le dépasse est déclaré non conforme. "
                "Le coefficient de sécurité divise la perméabilité K dans les deux modules.",
                size=11.5, color=theme.GRIS, no_wrap=False)], spacing=10), ft.Icons.RULE,
                          "Communes au dimensionnement et à la simulation"),
            theme.section("Composition du projet", self.zone, ft.Icons.ACCOUNT_TREE,
                          "Bassins versants communs · bassins d'orage propres à chaque module"),
        ]

    def _ouvrir(self, cible: str):
        def _f(_=None) -> None:
            if self.naviguer is not None:
                self.naviguer(cible)
        return _f

    def _carte_module(self, module: str) -> ft.Control:
        """Ce que le réseau d'un module fait des données communes : ses ouvrages,
        ses bassins versants raccordés, ses alertes. Rien n'y est recalculé : la
        carte reste instantanée pendant la saisie de la pluie ou des contraintes."""
        systeme = self.etat.reseau_de(module)
        ouvrages = systeme.ouvrages
        raccordes = sum(1 for bv in systeme.bassins_versants
                        if bv.bassin_id and bv.bassin_id != reseau.VERS_EXUTOIRE)
        directs = sum(1 for bv in systeme.bassins_versants
                      if bv.bassin_id == reseau.VERS_EXUTOIRE)
        # Couleurs du thème actif : un fond clair fixe rendait le texte illisible
        # en thème sombre (texte clair sur fond clair).
        if module == reseau.DIMENSIONNEMENT:
            titre, icone, couleur, fond = ("Dimensionnement", ft.Icons.CALCULATE,
                                           ft.Colors.PRIMARY,
                                           ft.Colors.with_opacity(0.10, ft.Colors.PRIMARY))
            figes = sum(1 for o in ouvrages if o.existant)
            lignes = [f"{len(ouvrages) - figes} bassin(s) d'orage à dimensionner"
                      + (f", {figes} existant(s) figé(s)" if figes else "")]
            cible = "Dimensionnement:Réseau"
            bouton = "Ouvrir le dimensionnement"
        else:
            titre, icone, couleur, fond = ("Simulation", ft.Icons.SCIENCE,
                                           ft.Colors.ON_SURFACE,
                                           ft.Colors.with_opacity(0.06, ft.Colors.ON_SURFACE))
            lignes = [f"{len(ouvrages)} bassin(s) d'orage encodé(s), "
                      f"{theme.nombre(systeme.volume_total_m3, 1)} m³ au total"]
            cible = "Simulation:Réseau"
            bouton = "Ouvrir la simulation"
        lignes.append(f"{raccordes} bassin(s) versant(s) raccordé(s) à un ouvrage"
                      + (f", {directs} rejeté(s) directement à l'exutoire" if directs else ""))
        alertes = systeme.anomalies()
        contenu: List[ft.Control] = [
            ft.Row([ft.Icon(icone, color=couleur, size=20),
                    ft.Text(titre, size=14, weight=ft.FontWeight.W_700, color=couleur)],
                   spacing=8),
        ] + [ft.Text(theme.fr(t), size=12.5, no_wrap=False) for t in lignes]
        contenu += [theme.message(a, "alerte") for a in alertes]
        contenu.append(ft.Row([theme.bouton_secondaire(bouton,
                                                       ft.Icons.ARROW_FORWARD,
                                                       self._ouvrir(cible))], wrap=True))
        return ft.Container(
            ft.Column(contenu, spacing=6), bgcolor=fond, border_radius=12, padding=12,
            col={"xs": 12, "md": 6})

    def resultats(self) -> List[ft.Control]:
        systeme = self.etat.systeme
        return [
            ft.Text("Commun aux deux modules", size=13, weight=ft.FontWeight.W_700),
            ft.Row(
                [
                    theme.etiquette(f"{len(systeme.bassins_versants)} bassin(s) versant(s)",
                                    theme.VERT, theme.VERT_CLAIR, ft.Icons.LANDSCAPE),
                    theme.etiquette(
                        f"Surface totale {theme.nombre(systeme.aire_totale_m2, 0)} m²",
                        theme.ARDOISE, theme.GRIS_CLAIR, ft.Icons.CROP_LANDSCAPE),
                    theme.etiquette(
                        f"Surface active {theme.nombre(systeme.aire_ponderee_m2, 1)} m²",
                        theme.GRIS, theme.GRIS_CLAIR, ft.Icons.GRASS),
                    theme.etiquette(
                        f"C moyen {theme.nombre(systeme.coefficient_moyen, 3)}",
                        theme.GRIS, theme.GRIS_CLAIR, ft.Icons.FUNCTIONS),
                ],
                wrap=True, spacing=8, run_spacing=8,
            ),
            ft.ResponsiveRow([self._carte_module(reseau.DIMENSIONNEMENT),
                              self._carte_module(reseau.SIMULATION)],
                             spacing=12, run_spacing=12),
        ]
