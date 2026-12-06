"""Vue « Rapport » : génération des livrables Excel, Word et PDF."""

from __future__ import annotations

import os
import shutil
import traceback
from typing import List, Optional, Tuple

import flet as ft

from ...core.hydro import formater_duree
from ...core.model import LIBELLES_SCENARIOS
from ...reports import docx_report, pdf_report, xlsx_report
from .. import theme
from ..composants import barre_ouvrage
from ..state import destination_utilisable, diagnostic_stockage, repertoire_documents
from .base import Vue
from .plan_rapport import EditeurPlan

FORMATS = (
    ("xlsx", "Classeur Excel", "Feuilles de calcul vivantes : les formules de la méthode "
                               "rationnelle sont écrites dans le classeur et se recalculent.",
     ft.Icons.TABLE_VIEW),
    ("docx", "Document Word", "Rapport rédigé, tableaux et graphiques, prêt à être complété "
                              "et signé.", ft.Icons.DESCRIPTION),
    ("pdf", "Rapport PDF", "Document final paginé, graphiques vectoriels, prêt à être transmis.",
     ft.Icons.PICTURE_AS_PDF),
)

ECRIVAINS = {"xlsx": xlsx_report.ecrire, "docx": docx_report.ecrire, "pdf": pdf_report.ecrire}


def motif_d_echec(exc: BaseException) -> str:
    """Le motif d'un échec d'écriture, en clair, avec ce qu'il faut faire.

    Le texte Python brut (« PermissionError — [Errno 13] Permission denied »)
    s'affichait tel quel ; c'est pourtant le cas le plus courant sous Windows :
    le rapport précédent est encore ouvert dans Word, Excel ou le lecteur PDF.
    """
    import errno
    if isinstance(exc, PermissionError):
        return ("le fichier est ouvert dans une autre application (Word, Excel, lecteur PDF) "
                "ou le dossier est protégé en écriture : fermez-le, puis relancez la génération.")
    if isinstance(exc, OSError) and exc.errno == errno.ENOSPC:
        return "l'espace disque est insuffisant : libérez de la place, puis relancez."
    if isinstance(exc, OSError) and exc.errno == errno.ENOENT:
        return "le dossier de destination n'existe plus : choisissez-en un autre."
    detail = str(exc).strip()
    return f"erreur inattendue{' (' + detail + ')' if detail else ''}."


class VueRapport(Vue):
    @property
    def mode(self):
        """Le dossier décrit le réseau du module actif : le sélecteur d'ouvrage
        en suit les pastilles."""
        return self.etat.module

    titre = "Rapport"
    icone = ft.Icons.SUMMARIZE
    sous_titre = "Excel, Word et PDF"

    def __init__(self, page, etat):
        super().__init__(page, etat)
        self.produits: List[str] = []
        self.erreurs: List[str] = []
        self.selecteur_fichier: Optional[ft.FilePicker] = None
        self.selecteur_dossier: Optional[ft.FilePicker] = None
        self.editeur = EditeurPlan(self)

    # ------------------------------------------------------------ génération
    def _generer(self, formats: List[str]) -> None:
        etat = self.etat
        self.erreurs = []
        if etat.systeme.aire_ponderee_m2 <= 0:
            self.erreurs.append("Aucune surface incidente encodée : encodez au moins une surface "
                                "dans l'onglet « Bassins versants » avant de générer un "
                                "rapport.")
            self.maj_resultats()
            return

        try:
            dossier = etat.dossier()
        except Exception as exc:
            self.erreurs.append(f"Erreur de calcul : {motif_d_echec(exc)}")
            self.maj_resultats()
            return

        destination = self.destination()
        produits: List[str] = []
        for fmt in formats:
            chemin = os.path.join(destination, os.path.basename(etat.nom_fichier(fmt)))
            try:
                ECRIVAINS[fmt](dossier, chemin)
                if not os.path.exists(chemin) or os.path.getsize(chemin) == 0:
                    raise OSError("fichier vide après écriture")
                produits.append(chemin)
            except Exception as exc:
                self.erreurs.append(
                    f"{fmt.upper()} : {motif_d_echec(exc)}\n"
                    f"Destination tentée : {chemin}"
                )
                traceback.print_exc()

        self.produits = produits + [c for c in self.produits if c not in produits]
        self.maj_resultats()
        if produits:
            self.notifier(f"{len(produits)} fichier(s) écrit(s) dans {destination}", "succes")
        elif self.erreurs:
            self.notifier("La génération a échoué — voir le détail dans la page.", "erreur")

    # ------------------------------------------------------------ destination
    def destination(self) -> str:
        """Dossier où sont écrits les livrables.

        Trois fichiers sont produits d'un coup : une boîte « Enregistrer sous »
        par fichier serait pénible. Le dossier se choisit donc une fois, et il
        s'affiche — l'utilisateur ne découvrait jusqu'ici sa destination que
        dans le message de succès.
        """
        choisi = getattr(self.etat, "dossier_livrables", "")
        if choisi and os.path.isdir(choisi):
            return choisi
        return repertoire_documents()

    def _choisir_destination(self, _=None) -> None:
        if self.selecteur_dossier is None:
            def _resultat(e: ft.FilePickerResultEvent) -> None:
                chemin = getattr(e, "path", None)
                if not chemin:
                    return                      # annulation : rien ne change
                if not destination_utilisable(os.path.join(chemin, "test")):
                    self.notifier("Ce dossier n'est pas accessible en écriture directe.", "alerte")
                    return
                self.etat.dossier_livrables = chemin
                self.notifier(f"Les livrables seront écrits dans {chemin}", "succes")
                self.rafraichir()

            self.selecteur_dossier = ft.FilePicker(on_result=_resultat)
            self.page.overlay.append(self.selecteur_dossier)
            self.page.update()
        try:
            self.selecteur_dossier.get_directory_path(dialog_title="Dossier des livrables")
        except Exception:
            self.notifier("Le sélecteur de dossiers n'est pas disponible ici ; "
                          f"les livrables restent écrits dans {self.destination()}.", "alerte")

    def _enregistrer_sous(self, chemin: str) -> None:
        """Propose de copier un rapport ailleurs (sélecteur du système)."""
        if self.selecteur_fichier is None:
            def _resultat(e: ft.FilePickerResultEvent) -> None:
                cible = getattr(e, "path", None)
                source = getattr(self.selecteur_fichier, "data", None)
                if not cible or not source:
                    return
                if not destination_utilisable(cible):
                    # Android ne rend qu'un URI de document : le rapport est déjà
                    # écrit, autant dire où plutôt que d'afficher un échec.
                    self.notifier(f"Cet emplacement n'est pas accessible en écriture directe. "
                                  f"Le rapport reste disponible dans {os.path.dirname(source)}.",
                                  "alerte")
                    return
                try:
                    shutil.copyfile(source, cible)
                    self.notifier(f"Copié vers {cible}", "succes")
                except Exception as exc:
                    self.notifier(f"Copie impossible : {exc}", "erreur")

            self.selecteur_fichier = ft.FilePicker(on_result=_resultat)
            self.page.overlay.append(self.selecteur_fichier)
            self.page.update()
        self.selecteur_fichier.data = chemin
        try:
            self.selecteur_fichier.save_file(
                dialog_title="Enregistrer le rapport",
                file_name=os.path.basename(chemin),
                allowed_extensions=[os.path.splitext(chemin)[1].lstrip(".")],
            )
        except Exception as exc:
            self.notifier(f"Le sélecteur de fichiers n'est pas disponible ici ({exc}). "
                          f"Le rapport reste disponible dans {os.path.dirname(chemin)}.", "alerte")

    # ------------------------------------------------------------- résultats
    def resultats(self) -> List[ft.Control]:
        blocs: List[ft.Control] = []
        for message in self.erreurs:
            blocs.append(theme.message(message, "erreur"))
        if self.erreurs:
            lignes = [f"{'accessible' if ok else 'inaccessible'} — {chemin}"
                      for chemin, ok in diagnostic_stockage()]
            blocs.append(theme.message("Répertoires testés :\n" + "\n".join(lignes), "info"))

        blocs.append(ft.Row(
            [
                ft.Icon(ft.Icons.FOLDER_OUTLINED, size=18, color=theme.GRIS),
                ft.Column(
                    [
                        ft.Text("Dossier des livrables", size=11, color=theme.GRIS),
                        ft.Text(self.destination(), size=12, selectable=True, no_wrap=False),
                    ],
                    spacing=0, expand=True,
                ),
                theme.bouton_secondaire("Changer…", ft.Icons.DRIVE_FOLDER_UPLOAD,
                                        self._choisir_destination),
            ],
            spacing=10, vertical_alignment=ft.CrossAxisAlignment.CENTER,
        ))

        if self.produits:
            blocs.append(ft.Text("Fichiers générés", size=13, weight=ft.FontWeight.W_700))
            for chemin in self.produits[:9]:
                taille = os.path.getsize(chemin) // 1024 if os.path.exists(chemin) else 0
                blocs.append(
                    ft.Container(
                        content=ft.Row(
                            [
                                ft.Icon(ft.Icons.INSERT_DRIVE_FILE, size=18, color=theme.VERT),
                                ft.Column(
                                    [
                                        ft.Text(os.path.basename(chemin), size=12.5,
                                                weight=ft.FontWeight.W_600),
                                        ft.Text(f"{chemin} · {taille} Ko", size=11,
                                                color=theme.GRIS, selectable=True),
                                    ],
                                    spacing=0,
                                    expand=True,
                                ),
                                ft.IconButton(ft.Icons.SAVE_ALT, tooltip="Enregistrer sous…",
                                              on_click=lambda _, c=chemin: self._enregistrer_sous(c)),
                            ],
                            spacing=10,
                        ),
                        padding=ft.padding.symmetric(6, 10),
                        border_radius=10,
                        bgcolor=ft.Colors.SURFACE_CONTAINER_HIGHEST,
                    )
                )
        return blocs

    # ------------------------------------------------------- bureau d'études
    #: Au-delà, le logo alourdit chaque dossier sans rien y gagner à l'impression.
    TAILLE_LOGO_MAX = 1024 * 1024

    def ranger_logo(self, chemin: str) -> bool:
        """Contrôle le fichier choisi et l'enregistre comme logo du bureau d'études."""
        import base64

        from ...reports import images as mod_images

        try:
            if os.path.getsize(chemin) > self.TAILLE_LOGO_MAX:
                self.notifier("Logo de plus de 1 Mo : réduisez-le avant de l'ajouter.", "alerte")
                return False
            with open(chemin, "rb") as fh:
                octets = fh.read()
        except OSError as exc:
            self.notifier(f"Lecture impossible : {exc}", "erreur")
            return False
        decrite = mod_images.lire(octets)
        if decrite is None or decrite.canaux not in (1, 3):
            self.notifier("Format non repris : le logo doit être un PNG ou un JPEG en couleurs "
                          "ou en niveaux de gris.", "alerte")
            return False
        self.etat.definir_bureau(logo_base64=base64.b64encode(octets).decode("ascii"))
        return True

    def _choisir_logo(self, _=None) -> None:
        if getattr(self, "_selecteur_logo", None) is None:
            def _resultat(e: ft.FilePickerResultEvent) -> None:
                fichiers = getattr(e, "files", None) or []
                chemin = getattr(fichiers[0], "path", None) if fichiers else None
                if not chemin:
                    return
                if not os.path.exists(chemin):
                    self.notifier("Ce sélecteur ne donne pas accès au fichier choisi ; copiez "
                                  "le logo dans le dossier des livrables et réessayez.", "alerte")
                    return
                if self.ranger_logo(chemin):
                    self.rafraichir()

            self._selecteur_logo = ft.FilePicker(on_result=_resultat)
            self.page.overlay.append(self._selecteur_logo)
            self.page.update()
        try:
            self._selecteur_logo.pick_files(dialog_title="Choisir le logo du bureau d'études",
                                            allow_multiple=False,
                                            allowed_extensions=["png", "jpg", "jpeg"])
        except Exception as exc:
            self.notifier(f"Le sélecteur de fichiers n'est pas disponible ici ({exc}).", "alerte")

    def _section_bureau(self) -> ft.Control:
        """Identité du bureau d'études, reprise en tête du PDF et du Word.

        Réglage du poste, pas du projet : encodé une fois, il suit tous les
        dossiers et ne voyage pas dans le fichier remis à un confrère.
        """
        bureau = self.etat.bureau

        def maj(champ: str):
            def _f(e: ft.ControlEvent) -> None:
                self.etat.definir_bureau(**{champ: e.control.value or ""})
            return _f

        def retirer(_=None) -> None:
            self.etat.definir_bureau(logo_base64="")
            self.rafraichir()

        logo = bureau.get("logo_base64", "")
        apercu: ft.Control
        if logo:
            apercu = ft.Image(src_base64=logo, height=64, fit=ft.ImageFit.CONTAIN)
        else:
            apercu = ft.Container(
                ft.Icon(ft.Icons.BUSINESS, color=theme.GRIS, size=28),
                width=64, height=64, border_radius=12, alignment=ft.alignment.center,
                border=ft.border.all(1, ft.Colors.OUTLINE_VARIANT))
        boutons = [theme.bouton_secondaire("Choisir un logo…", ft.Icons.ADD_PHOTO_ALTERNATE,
                                           self._choisir_logo)]
        if logo:
            boutons.append(theme.bouton_secondaire("Retirer", ft.Icons.DELETE_OUTLINE, retirer))
        contenu = ft.ResponsiveRow(
            [
                ft.Container(
                    ft.Column([apercu, ft.Row(boutons, spacing=8, wrap=True)], spacing=10),
                    col={"xs": 12, "md": 4}),
                ft.Container(
                    ft.Column(
                        [
                            ft.TextField(label="Nom du bureau d'études", value=bureau.get("nom", ""),
                                         dense=True, border_radius=10, on_change=maj("nom")),
                            ft.TextField(label="Coordonnées (une ligne par mention)",
                                         value=bureau.get("coordonnees", ""), multiline=True,
                                         min_lines=2, max_lines=5, dense=True, border_radius=10,
                                         on_change=maj("coordonnees"),
                                         hint_text="Adresse\nTéléphone\nCourriel"),
                        ],
                        spacing=10),
                    col={"xs": 12, "md": 8}),
            ],
            spacing=14, run_spacing=14)
        return theme.section(
            "Bureau d'études", contenu, ft.Icons.BUSINESS,
            "Logo et coordonnées repris en tête du PDF et du Word. Enregistrés sur ce poste, "
            "pour tous vos projets.")

    def _recap_projete(self) -> List[Tuple[str, str]]:
        """Lignes du récapitulatif propres à l'ouvrage projeté (simulé)."""
        etat = self.etat
        nom = {"simulation": "Ouvrage encodé (simulation)",
               "dimensionnement": "Ouvrage existant figé"}.get(etat.module,
                                                               "Ouvrage projeté (encodé)")
        if not etat.bassin_valide:
            return [(nom, "non encodé")]
        lignes = [(nom, theme.nombre(etat.bassin.volume_total_m3, 1, "m³"))]
        try:
            fiche = etat.fiche(etat.ouvrage.id)
        except Exception:
            fiche = None
        sim = getattr(fiche, "simulation", None)
        if fiche is None or sim is None or not fiche.requis_connu:
            return lignes
        lignes.append(("    volume requis (simulation)",
                       theme.nombre(fiche.volume_requis_ouvrage_m3, 1, "m³")
                       + f" · pluie critique {formater_duree(sim.duree_pluie_min)}"))
        lignes.append(("    " + sim.libelle_vidange[:1].lower() + sim.libelle_vidange[1:],
                       sim.temps_vidange_h_texte))
        return lignes

    def _recap_sans_ouvrage(self) -> List[Tuple[str, str]]:
        """Récapitulatif d'un projet sans bassin d'orage : son dossier porte sur
        les débits ; il n'y a ni ouvrage affiché, ni scénario, ni volume."""
        from ...core import hydrogrammes as hg
        from ...core import rainfall

        s = self.etat.systeme
        versants = s.versants_a_l_exutoire()
        lignes = [
            ("Projet", s.nom_projet or "—"),
            ("Commune", f"{s.commune_nom} (INS {s.commune_ins})"),
            ("Période de retour", f"{s.periode_retour} ans"),
            ("Bassins versants", f"{len(s.bassins_versants)}, dont {len(versants)} rejeté(s) "
                                 "à l'exutoire"),
            ("Bassins d'orage", "aucun — rejet direct à l'exutoire"),
            ("Surface active du système", theme.nombre(s.aire_ponderee_m2, 1, "m²")),
            ("Portée du dossier", "débits des bassins versants et de l'exutoire"),
        ]
        if versants:
            debit, duree = hg.pointe_exutoire(s)
            hauteur = rainfall.SourcePluie(s.commune_ins, s.periode_retour,
                                           s.source_pluie).hauteur(duree)
            lignes += [
                ("Pointe maximale à l'exutoire", theme.nombre(debit, 1, "l/s")),
                ("Pluie la plus défavorable",
                 f"{hg.libelle_duree_precise(duree)} · {theme.nombre(hauteur, 1, 'mm')}"),
            ]
        return lignes

    def construire(self) -> List[ft.Control]:
        etat = self.etat
        p = etat.projet
        res = etat.resultat
        self.zone.controls = self.resultats()

        recap = ft.Column(
            [
                ft.ResponsiveRow(
                    [
                        ft.Container(ft.Text(k, size=12.5, color=theme.GRIS),
                                     col={"xs": 6, "md": 4}),
                        ft.Container(ft.Text(v, size=12.5, weight=ft.FontWeight.W_600),
                                     col={"xs": 6, "md": 8}),
                    ]
                )
                for k, v in (self._recap_sans_ouvrage() if not etat.systeme.ouvrages else [
                    ("Projet", etat.systeme.nom_projet or "—"),
                    ("Commune", f"{etat.systeme.commune_nom} (INS {etat.systeme.commune_ins})"),
                    ("Période de retour", f"{etat.systeme.periode_retour} ans"),
                    ("Bassins versants", str(len(etat.systeme.bassins_versants))),
                    ("Bassins d'orage", str(len(etat.systeme.ouvrages))),
                    ("Surface active du système",
                     theme.nombre(etat.systeme.aire_ponderee_m2, 1, "m²")),
                    # Le dossier porte sur l'étude entière : annoncer ici un
                    # « ouvrage détaillé » laissait croire qu'il s'arrête à lui.
                    ("Portée du dossier",
                     f"les {len(etat.systeme.ouvrages)} bassins d'orage, un chapitre chacun"
                     if len(etat.systeme.ouvrages) > 1 else "le bassin d'orage du projet"),
                    ("Ouvrage affiché à l'écran", etat.ouvrage.nom),
                    ("Surface active raccordée", theme.nombre(p.aire_ponderee_m2, 1, "m²")),
                    *([] if etat.module == "simulation" else [
                        ("Scénario de cet ouvrage", LIBELLES_SCENARIOS[etat.scenario_principal])]),
                    # Dimensionnement (ouvrage minimal du scénario) et simulation
                    # (ouvrage projeté) : deux ouvrages, deux jeux de valeurs,
                    # chacun nommé — mêlés sans titre, la vidange de l'un
                    # semblait être celle de l'autre.
                    *([] if etat.module == "simulation" or etat.ouvrage.existant else [
                    ("Ouvrage minimal (dimensionnement)",
                     theme.nombre(res.volume_m3, 1, "m³") if res.dimensionnable
                     else "— (aucun débit de sortie)"),
                    ("    durée critique", res.duree_critique_hm if res.dimensionnable else "—"),
                    ("    " + res.libelle_vidange[:1].lower() + res.libelle_vidange[1:],
                     res.temps_vidange_hm if res.dimensionnable else "—")]),
                    *([] if etat.module == "dimensionnement" and not etat.ouvrage.existant
                      else self._recap_projete()),
                ])
            ],
            spacing=2,
        )

        cartes = ft.ResponsiveRow(
            [
                ft.Container(
                    ft.Column(
                        [
                            ft.Row([ft.Icon(icone, color=ft.Colors.PRIMARY, size=22),
                                    ft.Text(titre, size=14, weight=ft.FontWeight.W_700, expand=True)],
                                   spacing=8),
                            ft.Text(description, size=12, color=theme.GRIS),
                            ft.Container(height=4),
                            theme.bouton_principal("Générer", ft.Icons.DOWNLOAD,
                                                   lambda _, f=cle: self._generer([f])),
                        ],
                        spacing=8,
                    ),
                    padding=16,
                    border_radius=theme.RAYON,
                    bgcolor=ft.Colors.SURFACE_CONTAINER_HIGHEST,
                    border=ft.border.all(1, ft.Colors.OUTLINE_VARIANT),
                    col={"xs": 12, "md": 4},
                )
                for cle, titre, description, icone in FORMATS
            ],
            spacing=12,
            run_spacing=12,
        )

        def choisir_dossier(e: ft.ControlEvent) -> None:
            etat.choisir_module(e.control.value)
            self.rafraichir()

        choix = theme.section(
            "Dossier à produire",
            ft.Column([
                theme.selecteur("Le dossier décrit", etat.module, [
                    ("dimensionnement", "Le dimensionnement — ouvrages minimaux"),
                    ("simulation", "La simulation — système encodé")], choisir_dossier),
                ft.Text("Dimensionnement : chaque bassin d'orage à dimensionner y est décrit "
                        "par son ouvrage minimal (scénarios, ajutage) ; un ouvrage existant "
                        "figé par son comportement. Simulation : les ouvrages tels qu'ils sont "
                        "encodés et leur comportement ; la comparaison des scénarios et le "
                        "dimensionnement de l'ajutage n'y figurent pas.",
                        size=11.5, color=theme.GRIS, no_wrap=False),
            ], spacing=8),
            ft.Icons.DESCRIPTION)
        return [
            choix,
            self.bloc_derive(lambda: barre_ouvrage(self)),
            theme.section("Récapitulatif du dossier", recap, ft.Icons.FACT_CHECK),
            self._section_bureau(),
            theme.section(
                "Composition du dossier",
                self.editeur.carte() if etat.systeme.ouvrages else theme.message(
                    "Projet sans bassin d'orage : le dossier porte sur les débits — bassins "
                    "versants, débit de pointe maximal à l'exutoire et pluie qui le produit, "
                    "pointe de chaque bassin versant, débits durée par durée, hydrogrammes. "
                    "Sa composition est fixe ; celle des dossiers de dimensionnement "
                    "reviendra avec le premier bassin d'orage.", "info"),
                ft.Icons.LIST_ALT,
                "Décochez ce qui ne sert pas à cette étude, ajoutez vos propres rubriques — "
                "texte mis en forme, intertitres, images — et ordonnez l'ensemble. Le plan "
                "s'enregistre avec le projet." if etat.systeme.ouvrages else
                "Dossier des débits d'un projet sans bassin d'orage",
            ),
            theme.section(
                "Générer les livrables",
                ft.Column(
                    [
                        cartes,
                        ft.Row(
                            [theme.bouton_principal("Générer les trois formats", ft.Icons.LIBRARY_ADD,
                                                    lambda _: self._generer(["xlsx", "docx", "pdf"]))],
                        ),
                        # La destination s'affiche dans la zone ci-dessous, avec
                        # « Changer… » : un second rappel montrait toujours le
                        # dossier par défaut, même après en avoir choisi un autre.
                        self.zone,
                    ],
                    spacing=14,
                ),
                ft.Icons.SHARE,
                "Le PDF et le Word suivent la composition ci-dessus ; le classeur Excel "
                "reprend l'étude entière, rubriques décochées comprises." if etat.systeme.ouvrages
                else "Les trois formats donnent la pointe maximale à l'exutoire, la pluie qui "
                     "la produit et les débits durée par durée.",
            ),
        ]
