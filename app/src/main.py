"""HydroBassin Pro 4.0 — dimensionnement de réseaux de bassins d'orage.

Méthode rationnelle, pluies statistiques du GTI (Région wallonne). Point
d'entrée de l'application Flet (Windows, Android, web).

Sur le bureau, l'application peut ouvrir une **seconde fenêtre** sur le même
projet, comme la commande « Nouvelle fenêtre » d'un tableur. Les deux fenêtres
partagent un unique état applicatif : c'est pourquoi il vit au niveau du module
et non dans ``main``.
"""

from __future__ import annotations

import os
import sys
import traceback

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import flet as ft  # noqa: E402

from bassin import __app_name__, __date__, __version__  # noqa: E402
from bassin.core import exemple, rainfall  # noqa: E402
from bassin.ui import fenetres, theme  # noqa: E402
from bassin.ui.state import CLE_PREFERENCES, CLE_STOCKAGE, EtatApplication  # noqa: E402
from bassin.ui.vues.accueil import VueAccueil  # noqa: E402
from bassin.ui.vues.aide import VueAide  # noqa: E402
from bassin.ui.vues.module import VueModuleDimensionnement, VueModuleSimulation  # noqa: E402
from bassin.ui.vues.pluies import VuePluies  # noqa: E402
from bassin.ui.vues.projet import VueProjet  # noqa: E402
from bassin.ui.vues.rapport import VueRapport  # noqa: E402
from bassin.ui.vues.synthese_projet import VueSyntheseProjet  # noqa: E402
from bassin.ui.vues.versants import VueVersants  # noqa: E402

#: En dessous de cette largeur, la navigation passe dans un tiroir latéral.
LARGEUR_COMPACTE = 840

#: Projet partagé par toutes les fenêtres du même processus. Une seconde fenêtre
#: ouvre une session Flet de plus, pas une seconde application : les deux doivent
#: montrer et modifier le même projet.
_PARTAGE = {"etat": None, "fenetres": 0}


def etat_partage(charger=None) -> EtatApplication:
    """État applicatif du processus, créé à la première fenêtre.

    ``charger`` n'est appelé que pour la première fenêtre : les suivantes
    reprennent le projet déjà en mémoire, sans relire le stockage.
    """
    if _PARTAGE["etat"] is None:
        etat = EtatApplication()
        # L'application calcule les minima en arrière-plan : l'écran ne fige plus.
        etat.calcul_en_arriere_plan = True
        if charger is not None:
            try:
                charger(etat)
            except Exception:
                pass
        _PARTAGE["etat"] = etat
    return _PARTAGE["etat"]


def reinitialiser_partage() -> None:
    """Repart d'un état neuf — utilisé par les tests."""
    _PARTAGE["etat"] = None
    _PARTAGE["fenetres"] = 0


def trace(etape: str) -> None:
    """Jalons de démarrage, visibles dans la console (journal des captures)."""
    print(f"[HydroBassin] {etape}", flush=True)


#: Pourquoi l'adresse du navigateur a pu être lue, ou non (visible au Diagnostic).
ORIGINE_ADRESSE = {"origine": "non tentée"}


def _adresse_navigateur() -> str:
    """Adresse de la page dans la version web ; chaîne vide ailleurs.

    ``js`` n'existe que sous Pyodide (application web). Selon que le code tourne
    dans la page ou dans un « worker », l'objet global s'appelle ``window``,
    ``self`` ou ``js`` lui-même : les trois sont essayés.
    """
    try:
        import js  # type: ignore[import-not-found]
    except Exception as exc:
        ORIGINE_ADRESSE["origine"] = f"module js absent ({type(exc).__name__})"
        return ""
    echecs = []
    for nom in ("window", "self", None):
        try:
            portee = getattr(js, nom) if nom else js
            lieu = portee.location
            adresse = f"{lieu.pathname}{lieu.hash}"
            ORIGINE_ADRESSE["origine"] = f"js.{nom}.location" if nom else "js.location"
            return adresse
        except Exception as exc:
            echecs.append(f"{nom or 'js'}:{type(exc).__name__}")
    ORIGINE_ADRESSE["origine"] = "js présent mais sans location — " + ", ".join(echecs)
    return ""


def main(page: ft.Page) -> None:
    trace("démarrage")
    page.title = f"{__app_name__} — dimensionnement de réseaux de bassins d'orage"
    try:  # sans effet (voire indisponible) sur mobile
        page.window.width = 1280
        page.window.height = 860
        page.window.min_width = 360
        page.window.min_height = 560
    except Exception:
        pass
    # Le stockage client bloque dans la version web (appel synchrone vers le
    # navigateur) : la persistance n'est activée que sur les applications
    # installées (Android, Windows), où elle fonctionne.
    stockage = {"actif": not bool(getattr(page, "web", False))}

    def lire_stockage(cle, defaut=None):
        if not stockage["actif"]:
            return defaut
        try:
            return page.client_storage.get(cle)
        except BaseException:
            stockage["actif"] = False
            return defaut

    def ecrire_stockage(cle, valeur) -> None:
        if not stockage["actif"]:
            return
        try:
            page.client_storage.set(cle, valeur)
        except BaseException:
            stockage["actif"] = False

    sombre = bool(lire_stockage("hydrobassin.sombre") or False)
    theme.appliquer_theme(page, sombre)

    def reprendre(etat: EtatApplication) -> None:
        sauvegarde = lire_stockage(CLE_STOCKAGE)
        if sauvegarde:
            etat.charger_json(sauvegarde)
        # Réglages du poste : projets récents, identité du bureau d'études.
        etat.charger_preferences(lire_stockage(CLE_PREFERENCES))
        etat.sur_preferences = lambda: ecrire_stockage(CLE_PREFERENCES, etat.preferences)

    etat = etat_partage(reprendre)
    _PARTAGE["fenetres"] += 1
    numero = _PARTAGE["fenetres"]
    secondaire = numero > 1
    if secondaire:
        page.title = f"{page.title} — fenêtre {numero}"

    # Version 4 : le dimensionnement et la simulation sont deux plaquettes
    # séparées, chacune avec son réseau et ses sous-plaquettes ; les bassins
    # versants et les données du projet leur sont communs.
    vues = [
        VueProjet(page, etat),
        VueVersants(page, etat),
        VueModuleDimensionnement(page, etat),
        VueModuleSimulation(page, etat),
        VueSyntheseProjet(page, etat),
        VuePluies(page, etat),
        VueRapport(page, etat),
        VueAide(page, etat),
        VueAccueil(page, etat),
    ]
    # L'accueil s'ajoute en fin de liste pour que les sections gardent leur
    # numéro — celui des liens directs « /vue/N » et des raccourcis Ctrl+1 à
    # Ctrl+0 —, mais il vient en tête de la navigation, où on l'attend.
    ACCUEIL = len(vues) - 1
    AIDE = ACCUEIL - 1
    ordre = [ACCUEIL] + list(range(ACCUEIL))
    index = {"courant": ACCUEIL}
    page_prete = {"oui": False}

    zone = ft.Column(spacing=0, scroll=ft.ScrollMode.AUTO, expand=True)
    bascule = ft.AnimatedSwitcher(
        content=ft.Container(), transition=ft.AnimatedSwitcherTransition.FADE,
        duration=180, reverse_duration=90,
        switch_in_curve=ft.AnimationCurve.EASE_OUT, switch_out_curve=ft.AnimationCurve.EASE_IN)
    marge = {"valeur": ft.padding.symmetric(18, 22)}
    #: Écran étroit (téléphone) : l'entête se fait plus court.
    affichage = {"compact": False}

    # ------------------------------------------------------------------ entête
    resume = ft.Text("", size=11.5, color=theme.GRIS, max_lines=1,
                     overflow=ft.TextOverflow.ELLIPSIS)
    titre_page = ft.Text("", size=15, weight=ft.FontWeight.W_700, max_lines=1,
                         overflow=ft.TextOverflow.ELLIPSIS)

    def maj_entete(calculer: bool = True) -> None:
        """Résumé permanent ; `calculer` reste faux pendant la frappe (coût du calcul)."""
        titre_page.value = vues[index["courant"]].titre
        volume = "…"
        systeme = etat.systeme
        if etat.module == "dimensionnement":
            # Plaquette Dimensionnement : l'ouvrage minimal (ou l'existant figé).
            if systeme.ouvrages and etat.ouvrage.existant:
                volume = f"existant figé, {etat.bassin.volume_total_m3:.1f} m³"
            elif calculer or etat.resultats_disponibles:
                volume = (f"volume minimal {etat.resultat.volume_affiche} m³"
                          if etat.resultat.dimensionnable else "volume minimal —")
        elif systeme.ouvrages:
            # Ailleurs : l'ouvrage encodé du réseau de simulation. Jamais le
            # minimal d'un réseau à côté du volume encodé de l'autre.
            volume = (f"{etat.bassin.volume_total_m3:.1f} m³ encodés"
                      if etat.bassin.volume_total_m3 > 0 else "non encodé")
        ouvrages = len(systeme.ouvrages)
        detail = (f"{ouvrages} bassins · " if ouvrages > 1 else "")
        # Virgule décimale, ici comme partout ailleurs : le volume s'y affichait
        # avec un point, seul endroit de l'application à le faire.
        cible = (f"{etat.ouvrage.nom} : {volume}" if ouvrages
                 else "sans bassin d'orage, rejet direct à l'exutoire")
        if affichage["compact"]:
            # Sur téléphone, la ligne unique s'arrêtait à « Bütgenbach · T =… » :
            # deux lignes courtes, la commune et la pluie, puis l'ouvrage.
            resume.value = theme.fr(
                f"{systeme.commune_nom} · T = {systeme.periode_retour} ans\n{cible}")
        else:
            resume.value = theme.fr(
                f"{systeme.commune_nom} · T = {systeme.periode_retour} ans · "
                f"{systeme.aire_ponderee_m2:.0f} m² actifs · {detail}{cible}"
            )

    def enregistrer_en_arriere_plan() -> None:
        try:
            sauvegarder()
            etat_enregistrement.update()
        except Exception:
            trace("enregistrement du projet impossible")
        # Une seconde après la dernière frappe, l'entête retrouve son volume :
        # il restait sur « … » tant qu'on ne changeait pas d'onglet.
        try:
            maj_entete()
            resume.update()
        except Exception:
            trace("entête non recalculé")

    # L'enregistrement ne se faisait qu'au changement d'onglet : une saisie
    # suivie de la fermeture de l'application était perdue, alors que le pied
    # de page annonçait « enregistré automatiquement ». Il suit désormais
    # chaque modification, une seconde après la dernière frappe.
    from bassin.ui.rafraichissement import Rafraichisseur

    enregistreur = Rafraichisseur(enregistrer_en_arriere_plan, delai_s=1.0)

    def entete_apres_saisie() -> None:
        enregistreur.demander()
        maj_entete(calculer=False)
        maj_historique()
        for controle in (titre_page, resume, bouton_annuler, bouton_retablir):
            try:
                controle.update()
            except Exception:
                pass

    etat_enregistrement = ft.Text("", size=11, color=theme.GRIS, max_lines=1,
                                  overflow=ft.TextOverflow.ELLIPSIS)

    def sauvegarder() -> None:
        ecrire_stockage(CLE_STOCKAGE, etat.to_json())
        if stockage["actif"]:
            import datetime

            etat_enregistrement.value = ("Projet enregistré automatiquement à "
                                         + datetime.datetime.now().strftime("%H:%M"))

    def maj_historique() -> None:
        """Les boutons Annuler / Rétablir ne s'allument que s'ils ont quelque chose à faire."""
        bouton_annuler.disabled = not etat.peut_annuler
        bouton_retablir.disabled = not etat.peut_retablir

    def afficher(i: int) -> None:
        index["courant"] = i
        # Une seule vue est à l'écran : les autres ne doivent pas recalculer.
        for j, vue in enumerate(vues):
            if j != i:
                vue.masquer()
        try:
            contenu = vues[i].afficher()
        except Exception:
            # Une page blanche ne dit rien à l'utilisateur : on montre l'erreur.
            contenu = ft.Column(
                [
                    theme.message(
                        f"Impossible d'afficher la section « {vues[i].titre} ». "
                        "Merci de transmettre le détail ci-dessous.", "erreur"),
                    ft.Container(
                        ft.Text(traceback.format_exc(), size=11, selectable=True,
                                font_family="monospace"),
                        padding=12,
                        border_radius=10,
                        bgcolor=ft.Colors.SURFACE_CONTAINER_HIGHEST,
                    ),
                ],
                spacing=12,
            )
        # Le fondu rend le changement de section lisible : l'œil suit ce qui
        # entre au lieu de subir un remplacement sec.
        bascule.content = ft.Container(contenu, padding=marge["valeur"])
        zone.controls = [bascule]
        rail.selected_index = ordre.index(i)
        tiroir.selected_index = ordre.index(i)
        maj_historique()
        # Rien ici ne doit empêcher l'affichage : une erreur de calcul dans le
        # résumé laissait auparavant l'écran entièrement vide, sans message.
        try:
            maj_entete()
        except Exception:
            titre_page.value = vues[i].titre
            resume.value = "résumé indisponible — voir Diagnostic"
            trace(f"résumé en erreur : {traceback.format_exc(limit=1).strip()}")
        if page_prete["oui"]:
            page.update()
        # Changer de section doit montrer le haut de la nouvelle : sans cela, le
        # défilement de la section précédente est conservé et la page s'ouvre au
        # milieu, voire sous un grand vide quand la nouvelle est plus courte.
        try:
            zone.scroll_to(offset=0, duration=0)
        except Exception:
            pass
        # L'enregistrement vient après l'affichage : un stockage lent ou
        # indisponible ne doit jamais retarder le rendu.
        try:
            sauvegarder()
        except Exception:
            trace("enregistrement du projet impossible")

    def ouvrir_menu(_=None) -> None:
        page.open(tiroir)

    def choisir_dans_le_tiroir(e: ft.ControlEvent) -> None:
        page.close(tiroir)
        afficher(ordre[e.control.selected_index])

    def basculer_theme(_=None) -> None:
        clair = page.theme_mode == ft.ThemeMode.LIGHT
        page.theme_mode = ft.ThemeMode.DARK if clair else ft.ThemeMode.LIGHT
        ecrire_stockage("hydrobassin.sombre", clair)
        page.update()

    def annuler(_=None) -> None:
        if etat.annuler():
            afficher(index["courant"])

    def retablir(_=None) -> None:
        if etat.retablir():
            afficher(index["courant"])

    def a_propos(_=None) -> None:
        """Ce qu'est ce programme, sa version et sa date."""
        fenetre = ft.AlertDialog(
            title=ft.Row([ft.Image(src="icon.png", width=40, height=40, border_radius=10),
                          ft.Text(__app_name__, weight=ft.FontWeight.W_800)], spacing=12),
            content=ft.Column(
                [
                    ft.Text(f"Version {__version__} du {__date__}", size=13,
                            weight=ft.FontWeight.W_600),
                    ft.Text("Dimensionnement et vérification de réseaux de bassins d'orage "
                            "par la méthode rationnelle.", size=12.5),
                    ft.Text(f"Pluies statistiques du GTI, édition {rainfall.MILLESIME_GTI} "
                            "(Région wallonne).", size=12.5),
                    ft.Text("Ce programme s'installe à côté des versions précédentes : "
                            "il ne les remplace pas et ne touche pas à leurs projets.",
                            size=12, color=theme.GRIS),
                ],
                tight=True, spacing=8, width=420),
            actions=[
                ft.TextButton("Diagnostic", on_click=lambda _: (page.close(fenetre), diagnostic())),
                ft.FilledButton("Fermer", on_click=lambda _: page.close(fenetre)),
            ],
        )
        page.open(fenetre)

    def charger_exemple(_=None) -> None:
        """Remplit l'application avec un réseau complet, pour la découvrir."""
        etat.clore_le_geste()
        etat.systeme = exemple.systeme_demonstration()
        etat.invalider()
        afficher(index["courant"])

    def reinitialiser(_=None) -> None:
        def confirmer(_=None) -> None:
            etat.clore_le_geste()
            etat.systeme = EtatApplication().systeme
            etat.invalider()
            page.close(dialogue)
            afficher(ACCUEIL)

        dialogue = ft.AlertDialog(
            modal=True,
            title=ft.Text("Nouveau projet"),
            content=ft.Text("Les données encodées seront effacées. Continuer ?"),
            actions=[
                ft.TextButton("Annuler", on_click=lambda _: page.close(dialogue)),
                ft.FilledButton("Effacer", on_click=confirmer),
            ],
        )
        page.open(dialogue)

    def diagnostic(_=None) -> None:
        """Informations utiles pour signaler un problème."""
        from bassin.ui.state import diagnostic_stockage, repertoire_documents

        try:
            communes = rainfall.communes()
            nb_communes = len(communes)
            nb_montana = sum(1 for c in communes if c.a_montana)
            nb_qdf = sum(1 for c in communes if c.a_qdf)
            origine = rainfall.SOURCE_DONNEES["origine"]
        except Exception as exc:
            nb_communes = nb_montana = nb_qdf = 0
            origine = f"ÉCHEC : {exc}"
        lignes = [
            f"{__app_name__} · version {__version__} du {__date__}",
            f"Plateforme : {getattr(page, 'platform', '?')} · largeur {page.width} × hauteur {page.height}",
            f"Python {sys.version.split()[0]} · Flet {getattr(ft, '__version__', '?')}",
            f"Pluies GTI {rainfall.MILLESIME_GTI} : {nb_communes} communes, dont "
            f"{nb_montana} avec coefficients de Montana et {nb_qdf} avec tables QDF "
            f"({origine})",
            f"Vérifier l'édition en vigueur : {rainfall.SOURCE_GTI_URL}",
            f"Dossier des rapports : {repertoire_documents()}",
            f"Fenêtres : {_PARTAGE['fenetres']} ouverte(s) · seconde fenêtre "
            + ("disponible" if fenetres.disponible(page) else "indisponible ici"),
        ]
        lignes += [f"  {'écriture possible' if ok else 'inaccessible'} — {c}"
                   for c, ok in diagnostic_stockage()]
        fenetre = ft.AlertDialog(
            title=ft.Text("Diagnostic"),
            content=ft.Column([ft.Text("\n".join(lignes), size=12, selectable=True)],
                              tight=True, scroll=ft.ScrollMode.AUTO, width=460),
            actions=[ft.TextButton("Fermer", on_click=lambda _: page.close(fenetre))],
        )
        page.open(fenetre)

    def nouvelle_fenetre(_=None) -> None:
        """Seconde fenêtre sur le même projet, comme dans un tableur."""
        raison = fenetres.ouvrir(page)
        if raison:
            page.open(ft.SnackBar(content=ft.Text(raison), behavior=ft.SnackBarBehavior.FLOATING,
                                  duration=5000))
            return
        page.open(ft.SnackBar(
            content=ft.Text("Nouvelle fenêtre ouverte sur le même projet : ce que vous "
                            "modifiez d'un côté se recalcule de l'autre."),
            behavior=ft.SnackBarBehavior.FLOATING, duration=4000))

    def fermer_cette_fenetre(_=None) -> None:
        """Referme une fenêtre supplémentaire sans arrêter l'application."""
        try:
            page.window.destroy()
        except Exception:
            try:
                page.window.close()
            except Exception:
                pass

    bouton_menu = ft.IconButton(ft.Icons.MENU, tooltip="Sections", on_click=ouvrir_menu, visible=False)
    bouton_annuler = ft.IconButton(ft.Icons.UNDO, tooltip="Annuler (Ctrl+Z)", on_click=annuler,
                                   disabled=True)
    bouton_retablir = ft.IconButton(ft.Icons.REDO, tooltip="Rétablir (Ctrl+Y)", on_click=retablir,
                                    disabled=True)
    actions_fenetre = []
    if secondaire:
        actions_fenetre.append(ft.IconButton(
            ft.Icons.CLOSE_FULLSCREEN,
            tooltip="Fermer cette fenêtre (l'application reste ouverte)",
            on_click=fermer_cette_fenetre))
    elif fenetres.disponible(page):
        actions_fenetre.append(ft.IconButton(
            ft.Icons.OPEN_IN_NEW,
            tooltip="Nouvelle fenêtre sur le même projet (Ctrl+N)",
            on_click=nouvelle_fenetre))
    # Actions secondaires : en barre sur un écran large, dans le menu « ⋮ » sur
    # un écran étroit. À 360 px, la barre alignait jusqu'à sept boutons : le
    # titre de la page s'écrasait et « Nouveau projet » et « Thème » sortaient
    # de l'écran, inaccessibles.
    actions_secondaires = actions_fenetre + [
        ft.IconButton(ft.Icons.LIGHTBULB_OUTLINE, tooltip="Charger un exemple (Ctrl+E)",
                      on_click=charger_exemple),
        ft.IconButton(ft.Icons.RESTART_ALT, tooltip="Nouveau projet", on_click=reinitialiser),
        ft.IconButton(ft.Icons.DARK_MODE, tooltip="Thème clair / sombre",
                      on_click=basculer_theme),
    ]
    logo = ft.Container(
        ft.Image(src="icon.png", width=36, height=36, border_radius=9, fit=ft.ImageFit.COVER),
        on_click=a_propos, tooltip=f"À propos de {__app_name__}", border_radius=9,
    )
    bouton_plus = ft.PopupMenuButton(
        icon=ft.Icons.MORE_VERT, tooltip="Plus d'actions", visible=False,
        # Sur téléphone, « Rétablir » passe dans ce menu : le titre de la page
        # (« Dimensionnement ») n'avait plus la place de s'écrire en entier.
        items=[ft.PopupMenuItem(text="Rétablir", icon=ft.Icons.REDO,
                                on_click=lambda e: retablir(e))]
        + [ft.PopupMenuItem(text=b.tooltip, icon=b.icon, on_click=b.on_click)
           for b in actions_secondaires]
        # Le logo cède sa place au titre de la page sur téléphone ; « À propos »,
        # qu'il ouvrait, passe dans ce menu.
        + [ft.PopupMenuItem(text=f"À propos de {__app_name__}", icon=ft.Icons.INFO_OUTLINE,
                            on_click=a_propos)])
    rangee_barre = ft.Row(
            [
                bouton_menu,
                logo,
                ft.Column([titre_page, resume], spacing=0, expand=True, tight=True),
                bouton_annuler,
                bouton_retablir,
                # L'aide prend la place du diagnostic, qui reste accessible par
                # « À propos » (clic sur l'icône) : la barre ne s'allonge pas sur
                # téléphone, où elle est déjà pleine.
                ft.IconButton(ft.Icons.HELP_OUTLINE, tooltip="Aide (F1)",
                              on_click=lambda _: afficher(AIDE)),
                *actions_secondaires,
                bouton_plus,
            ],
            spacing=8,
            vertical_alignment=ft.CrossAxisAlignment.CENTER,
        )
    barre = ft.Container(
        content=rangee_barre,
        padding=ft.padding.symmetric(8, 12),
        bgcolor=ft.Colors.SURFACE,
        border=ft.border.only(bottom=ft.BorderSide(1, ft.Colors.OUTLINE_VARIANT)),
        shadow=ft.BoxShadow(blur_radius=8, spread_radius=-4, offset=ft.Offset(0, 2),
                            color=ft.Colors.with_opacity(0.18, ft.Colors.SHADOW)),
    )

    # Bandeau bas : le programme se nomme, se date, et dit que le projet est à
    # l'abri — trois choses qu'on ne devrait jamais avoir à chercher.
    pied = ft.Container(
        content=ft.Row(
            [
                ft.Text(f"{__app_name__} · version {__version__} du {__date__}", size=11,
                        color=theme.GRIS, max_lines=1, overflow=ft.TextOverflow.ELLIPSIS,
                        expand=True),
                etat_enregistrement,
            ],
            spacing=12,
        ),
        padding=ft.padding.symmetric(5, 14),
        bgcolor=ft.Colors.SURFACE,
        border=ft.border.only(top=ft.BorderSide(1, ft.Colors.OUTLINE_VARIANT)),
    )

    # ------------------------------------------------------------- navigation
    rail = ft.NavigationRail(
        selected_index=0,
        label_type=ft.NavigationRailLabelType.ALL,
        min_width=76,
        min_extended_width=220,
        extended=False,
        group_alignment=-0.9,
        bgcolor=ft.Colors.SURFACE,
        indicator_color=ft.Colors.with_opacity(0.14, theme.BLEU),
        destinations=[
            ft.NavigationRailDestination(icon=vues[i].icone, selected_icon=vues[i].icone,
                                         label=vues[i].titre)
            for i in ordre
        ],
        on_change=lambda e: afficher(ordre[e.control.selected_index]),
    )
    separateur = ft.VerticalDivider(width=1)

    # Sept sections : un tiroir est bien plus lisible qu'une barre basse sur téléphone.
    tiroir = ft.NavigationDrawer(
        selected_index=0,
        on_change=choisir_dans_le_tiroir,
        controls=[
            ft.Container(
                ft.Column(
                    [
                        ft.Row([ft.Image(src="icon.png", width=34, height=34, border_radius=9),
                                ft.Text(__app_name__, size=17, weight=ft.FontWeight.W_800)],
                               spacing=10),
                        ft.Text(f"version {__version__} du {__date__}", size=11, color=theme.GRIS),
                    ],
                    spacing=4,
                ),
                padding=ft.padding.only(20, 22, 20, 8),
            ),
            ft.Divider(height=8),
        ] + [
            ft.NavigationDrawerDestination(icon=vues[i].icone, label=vues[i].titre) for i in ordre
        ],
    )

    corps = ft.Row([rail, separateur, zone], expand=True, spacing=0)

    def sur_mobile() -> bool:
        """Un téléphone garde la navigation par tiroir quelle que soit la largeur."""
        try:
            return page.platform in (ft.PagePlatform.ANDROID, ft.PagePlatform.IOS)
        except Exception:
            return False

    def adapter(_=None) -> None:
        largeur = page.width or 1200
        compact = sur_mobile() or largeur < LARGEUR_COMPACTE
        if compact != affichage["compact"]:
            affichage["compact"] = compact
            resume.max_lines = 2 if compact else 1
            resume.size = 11 if compact else 11.5
            # « Dimensionnement » ne tenait pas entre le menu et les boutons d'un
            # téléphone : « Dimensionn… ».
            titre_page.size = 14 if compact else 15
            try:
                maj_entete(calculer=False)
            except Exception:
                trace("entête non adapté à la largeur")
        bouton_retablir.visible = not compact
        rangee_barre.spacing = 2 if compact else 8
        rail.visible = not compact
        separateur.visible = not compact
        bouton_menu.visible = compact
        bouton_plus.visible = compact
        logo.visible = not compact
        for bouton in actions_secondaires:
            bouton.visible = not compact
        rail.extended = (not compact) and largeur > 1180
        marge["valeur"] = ft.padding.symmetric(10, 10) if compact else ft.padding.symmetric(18, 22)
        if zone.controls and getattr(zone.controls[0], "content", None) is not None:
            zone.controls[0].content.padding = marge["valeur"]
        page.update()

    etat.abonner(entete_apres_saisie)

    def sur_fermeture(_=None) -> None:
        """Désabonne cette fenêtre : l'état partagé survit, ses rappels non."""
        try:
            sauvegarder()
        except Exception:
            pass
        etat.desabonner(entete_apres_saisie)
        for vue in vues:
            etat.desabonner(vue._sur_modification)
            vue.masquer()
        _PARTAGE["fenetres"] = max(_PARTAGE["fenetres"] - 1, 0)

    # Selon la plateforme, Flet prévient d'une fermeture par l'un ou l'autre
    # de ces rappels : les deux sont branchés, le désabonnement est idempotent.
    for attribut in ("on_close", "on_disconnect"):
        try:
            setattr(page, attribut, sur_fermeture)
        except Exception:
            pass
    page.on_resized = adapter
    # Sur téléphone, le contenu passait sous la barre d'état et sous la barre de
    # navigation du système : SafeArea réserve ces zones.
    def vue_demandee() -> int:
        """Section demandée par l'adresse (« /vue/3 »), pour les liens directs.

        La version web de Flet ne transmet pas le chemin de l'URL : ``page.route``
        y vaut toujours « / » et ``on_route_change`` ne se déclenche jamais. Comme
        Python s'exécute dans le navigateur (Pyodide), l'adresse est lue
        directement en second recours ; sur Android et Windows, ce module n'existe
        pas et seul ``page.route`` sert.
        """
        for adresse in (getattr(page, "route", "") or "", _adresse_navigateur()):
            morceaux = adresse.strip("/#").split("/")
            if len(morceaux) >= 2 and morceaux[-2] == "vue":
                try:
                    return max(0, min(ACCUEIL - 1, int(morceaux[-1])))
                except ValueError:
                    continue
        return ACCUEIL

    def sur_changement_de_route(_=None) -> None:
        """Utile là où Flet transmet bien la route (applications installées)."""
        trace(f"route reçue : {getattr(page, 'route', None)!r}")
        demandee = vue_demandee()
        if demandee != index["courant"]:
            afficher(demandee)

    page.on_route_change = sur_changement_de_route

    def sur_touche(e) -> None:
        """Ctrl+1 à Ctrl+9 et Ctrl+0 ouvrent une section, comme dans un navigateur ;
        F1 ouvre l'aide."""
        touche = str(getattr(e, "key", ""))
        if touche == "F1":
            afficher(AIDE)
            return
        if not getattr(e, "ctrl", False):
            return
        if touche.isdigit():
            # Ctrl+0 ouvre la dixième section, comme la touche 0 d'un navigateur.
            rang = 10 if touche == "0" else int(touche)
            if 1 <= rang <= min(ACCUEIL, 10):
                afficher(rang - 1)
        elif touche.upper() == "H":
            afficher(ACCUEIL)
        elif touche.upper() == "Z":
            annuler()
        elif touche.upper() == "Y":
            retablir()
        elif touche.upper() == "E":
            charger_exemple()
        elif touche.upper() == "N" and not secondaire and fenetres.disponible(page):
            nouvelle_fenetre()

    page.on_keyboard_event = sur_touche

    trace(f"contrôles construits · route {getattr(page, 'route', None)!r} · "
          f"adresse {_adresse_navigateur()!r} ({ORIGINE_ADRESSE['origine']})")
    # L'accueil renvoie vers les autres sections et reprend deux actions de l'entête.
    par_titre = {vue.titre: i for i, vue in enumerate(vues)}
    # Les onglets des versions 3 vivent désormais dans une sous-plaquette :
    # l'aide et l'accueil qui les nomment y conduisent.
    sous_plaquettes = {
        "Réseau": ("Dimensionnement", "Réseau"),
        "Ajutage": ("Dimensionnement", "Ajutage"),
        "Bassin réel": ("Simulation", "Ouvrage"),
        "Table QDF": ("Simulation", "Table QDF"),
    }

    def naviguer(titre: str) -> None:
        if ":" in titre:
            module, sous = titre.split(":", 1)
        elif titre in sous_plaquettes:
            module, sous = sous_plaquettes[titre]
        else:
            module, sous = titre, None
        rang = par_titre.get(module, ACCUEIL)
        if sous is not None and hasattr(vues[rang], "choisir") \
                and sous in getattr(vues[rang], "libelles", []):
            vues[rang].courante = vues[rang].libelles.index(sous)
        afficher(rang)

    vues[ACCUEIL].naviguer = naviguer

    def evenement_fenetre(e) -> None:
        """Premier plan d'une fenêtre (bureau) : son module redevient le module
        actif, et ce qui a changé pendant qu'une autre fenêtre avait la main se
        redessine (voir ``Vue._fenetre_au_premier_plan``)."""
        genre = getattr(e, "type", None) or getattr(e, "data", None)
        genre = getattr(genre, "value", genre)
        if genre == "blur":
            page.hb_fenetre_active = False
        elif genre == "focus":
            page.hb_fenetre_active = True
            vue = vues[index["courant"]]
            if getattr(vue, "module", ""):
                etat.choisir_module(vue.module)
            if any(getattr(v, "perimee", False) for v in vues):
                for v in vues:
                    v.perimee = False
                afficher(index["courant"])

    try:
        page.window.on_event = evenement_fenetre
    except Exception:
        trace("événements de fenêtre indisponibles")
    # Pour les essais : les vues de la dernière fenêtre ouverte.
    _PARTAGE["vues"] = vues
    vues[ACCUEIL].actions = {"exemple": charger_exemple, "nouveau": reinitialiser}
    vues[AIDE].naviguer = vues[ACCUEIL].naviguer
    for vue in vues:
        if vue.titre == "Projet":
            vue.naviguer = naviguer
    page.add(ft.SafeArea(ft.Column([barre, corps, pied], expand=True, spacing=0), expand=True))
    page_prete["oui"] = True
    trace("coquille affichée")
    try:
        afficher(vue_demandee())
        adapter()
        trace("première vue affichée")
    except BaseException:
        # Filet de sécurité : une panne au démarrage doit rester lisible à l'écran.
        zone.controls = [
            ft.Container(
                ft.Column(
                    [
                        theme.message("HydroBassin n'a pas pu démarrer normalement. "
                                      "Merci de transmettre le détail ci-dessous.", "erreur"),
                        ft.Text(traceback.format_exc(), size=11, selectable=True,
                                font_family="monospace"),
                    ],
                    spacing=12,
                ),
                padding=16,
            )
        ]
        page.update()


if __name__ == "__main__":
    ft.app(target=main)
