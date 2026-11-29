"""Capture d'écrans de l'application (build web + navigateur sans interface).

    python3 tools/captures_ui.py --racine build/web --sortie captures

Utilisé par le workflow « Captures d'interface » : les images permettent de
vérifier la mise en page réelle sur téléphone et sur ordinateur.
"""

from __future__ import annotations

import argparse
import functools
import http.server
import os
import socketserver
import threading

#: L'application s'ouvre sur l'accueil ; les dix sections suivent, chacune
#: atteinte par son raccourci Ctrl+1 … Ctrl+9 puis Ctrl+0.
VUES = ["Accueil", "Projet", "Bassins versants", "Réseau", "Dimensionnement", "Bassin réel", "Table QDF",
        "Ajutage", "Synthèse", "Pluies GTI", "Rapport"]
FORMATS = {"telephone": (390, 844), "tablette": (820, 1180), "bureau": (1440, 960)}


class _GestionnaireSPA(http.server.SimpleHTTPRequestHandler):
    """Renvoie index.html pour toute route inconnue (routage côté application)."""

    def do_GET(self):  # noqa: N802 - nom imposé par http.server
        chemin = self.translate_path(self.path)
        if not os.path.exists(chemin) or os.path.isdir(chemin) and not os.path.exists(
                os.path.join(chemin, "index.html")):
            self.path = "/index.html"
        return super().do_GET()


def servir(racine: str, port: int) -> socketserver.TCPServer:
    gestionnaire = functools.partial(_GestionnaireSPA, directory=racine)
    socketserver.TCPServer.allow_reuse_address = True
    serveur = socketserver.TCPServer(("127.0.0.1", port), gestionnaire)
    threading.Thread(target=serveur.serve_forever, daemon=True).start()
    return serveur


def defiler_et_capturer(page, sortie: str, nom_format: str, index: int, nom: str,
                        largeur: int, hauteur: int, haut: bytes,
                        journal: list[str]) -> bool:
    """Capture aussi le bas de la page : les débordements y sont fréquents.

    La molette agit là où se trouve le pointeur. Posé à x = 200, il tombait sur
    la barre de navigation du format bureau, qui ne défile pas : neuf des dix
    captures « bas » étaient l'exacte copie de celle du haut, et le bas de ces
    écrans n'a jamais été photographié. Le pointeur est désormais au milieu du
    contenu.

    Renvoie si la page a bougé. Une page qui ne bouge pas n'est pas une faute en
    soi — un écran court tient entièrement dans une grande fenêtre —, c'est
    :func:`anomalies_de_defilement` qui tranche, en confrontant les formats.
    """
    chemin = os.path.join(sortie, f"{nom_format}_{index}_{nom}_bas.png")
    try:
        page.mouse.move(largeur * 0.6, hauteur * 0.6)
        for _ in range(3):
            page.mouse.wheel(0, 900)
            page.wait_for_timeout(600)
        # Le pointeur est au milieu du contenu pour que la molette agisse ; l'y
        # laisser ouvrait une infobulle qui masquait quatre cellules de la table
        # QDF. On le gare dans le coin bas-gauche, sans contrôle, avant le cliché.
        page.mouse.move(6, hauteur - 6)
        page.wait_for_timeout(500)
        bas = page.screenshot(path=chemin)
        for _ in range(4):
            page.mouse.wheel(0, -900)
        page.wait_for_timeout(600)
    except Exception as exc:  # pragma: no cover
        print(f"  ! défilement impossible ({nom_format}/{nom}) : {str(exc)[:80]}")
        journal.append(f"[{nom_format}] {nom} : défilement impossible ({str(exc)[:120]})")
        return False
    return bas != haut


def anomalies_de_defilement(defilements: dict, formats: dict) -> list[str]:
    """Écrans dont la capture du bas ne montre pas le bas.

    Une capture « bas » identique à celle du haut est normale quand l'écran
    tient dans la fenêtre — c'est le cas de quatre écrans dans le format
    tablette, le plus haut des trois. Ce qui ne l'est pas, c'est qu'une **grande**
    fenêtre défile là où une **petite** ne défile pas : le même écran y est
    forcément plus long. C'est la signature du défaut d'origine, où le format
    bureau ne défilait sur aucun écran quand le téléphone défilait sur tous.
    """
    anomalies = []
    for nom in {nom for _f, nom in defilements}:
        for grand, (_l, h_grand) in formats.items():
            if not defilements.get((grand, nom)):
                continue
            for petit, (_l2, h_petit) in formats.items():
                if h_petit < h_grand and not defilements.get((petit, nom), True):
                    anomalies.append(
                        f"[{petit}] {nom} : la capture du bas est identique à celle du "
                        f"haut, alors que le format {grand} — plus haut de "
                        f"{h_grand - h_petit} px — défile sur ce même écran. Le "
                        "défilement n'a pas agi, le bas de cet écran n'est pas vérifié.")
    return sorted(set(anomalies))


def capturer(url: str, sortie: str, chemin_navigateur: str | None) -> None:
    from playwright.sync_api import sync_playwright

    os.makedirs(sortie, exist_ok=True)
    journal: list[str] = []
    #: (format, écran) -> la page a-t-elle bougé sous la molette ?
    defilements: dict = {}
    with sync_playwright() as pw:
        options = {"args": ["--no-sandbox"]}
        if chemin_navigateur:
            options["executable_path"] = chemin_navigateur
        navigateur = pw.chromium.launch(**options)
        for nom_format, (largeur, hauteur) in FORMATS.items():
            page = navigateur.new_page(viewport={"width": largeur, "height": hauteur})
            erreurs: list[str] = []
            page.on("pageerror", lambda e: erreurs.append(f"[{nom_format}] pageerror : {str(e)[:400]}"))
            # Tous les messages sont conservés : les jalons de démarrage écrits par
            # l'application (print côté Pyodide) arrivent en type « log » et sont la
            # seule fenêtre sur ce qui se passe dans le navigateur.
            page.on("console", lambda m: erreurs.append(f"[{nom_format}] {m.type} : {m.text[:400]}"))
            page.goto(url, wait_until="load", timeout=90000)
            page.wait_for_timeout(15000)
            # Flutter dessine dans un canvas : sans l'arbre d'accessibilité, aucun
            # texte n'est sélectionnable par Playwright.
            try:
                page.click("flt-semantics-placeholder", force=True, timeout=5000)
                page.wait_for_timeout(2000)
            except Exception as exc:
                print(f"  ! accessibilité non activée ({nom_format}) : {str(exc)[:80]}")
            try:  # le canvas doit avoir le focus pour recevoir les touches
                # Un clic au milieu du bas de l'écran tombait, sur téléphone, sur
                # la carte « Commune » : le sélecteur s'ouvrait et masquait toutes
                # les captures suivantes. Le coin est sans contrôle, et Échap
                # referme ce qui aurait tout de même pu s'ouvrir.
                page.click("body", position={"x": 6, "y": hauteur - 6})
                page.keyboard.press("Escape")
                page.wait_for_timeout(500)
            except Exception:
                pass
            # Un projet complet : sans données, tableaux et graphiques restent
            # remplacés par « encodez d'abord… » et leur mise en page échappe
            # à la vérification.
            page.keyboard.press("Control+e")
            page.wait_for_timeout(4000)
            haut = page.screenshot(path=os.path.join(sortie, f"{nom_format}_0_Accueil.png"))
            defilements[(nom_format, "Accueil")] = defiler_et_capturer(
                page, sortie, nom_format, 0, "Accueil", largeur, hauteur, haut, erreurs)
            # L'application lit elle-même l'adresse du navigateur : Flet ne
            # transmet pas le chemin de l'URL dans la version web, et l'arbre
            # d'accessibilité de Flutter reste vide sans interaction humaine.
            # Le clavier atteint le canvas Flutter à coup sûr, contrairement à
            # l'URL (Flet n'en transmet pas le chemin sur le web) et à l'arbre
            # d'accessibilité (vide sans interaction humaine). Ctrl+1..9 puis
            # Ctrl+0 sont aussi des raccourcis offerts à l'utilisateur.
            for i, vue in enumerate(VUES[1:], start=1):
                nom = vue.replace(" ", "_")
                # La dixième section s'ouvre par Ctrl+0, comme dans un navigateur.
                touche = "0" if i == 10 else str(i)
                try:
                    page.keyboard.press("Escape")   # aucun dialogue ne doit masquer l'écran
                    page.keyboard.press(f"Control+{touche}")
                    page.wait_for_timeout(3000)
                    haut = page.screenshot(
                        path=os.path.join(sortie, f"{nom_format}_{i}_{nom}.png"))
                    defilements[(nom_format, nom)] = defiler_et_capturer(
                        page, sortie, nom_format, i, nom, largeur, hauteur, haut, erreurs)
                except Exception as exc:  # pragma: no cover - dépend du rendu
                    print(f"  ! {nom_format} / {vue} : {str(exc)[:120]}")
                    erreurs.append(f"[{nom_format}] {vue} : {str(exc)[:200]}")
            journal.extend(erreurs)
            if erreurs:
                print(f"  ! {len(erreurs)} message(s) console ({nom_format})")
            page.close()
        navigateur.close()
    for anomalie in anomalies_de_defilement(defilements, FORMATS):
        print("  ! " + anomalie)
        journal.append(anomalie)
    # Le journal est publié avec les captures : indispensable pour diagnostiquer
    # un écran vide sans avoir accès au navigateur.
    with open(os.path.join(sortie, "journal.txt"), "w", encoding="utf-8") as fh:
        fh.write("\n".join(journal) if journal else "aucun message de console")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--racine", default="build/web")
    parser.add_argument("--sortie", default="captures")
    parser.add_argument("--port", type=int, default=8770)
    parser.add_argument("--navigateur", default=os.environ.get("CHEMIN_CHROMIUM"))
    args = parser.parse_args()

    serveur = servir(args.racine, args.port)
    try:
        capturer(f"http://127.0.0.1:{args.port}/", args.sortie, args.navigateur)
    finally:
        serveur.shutdown()
    fichiers = sorted(os.listdir(args.sortie))
    print(f"{len(fichiers)} captures dans {args.sortie}")
    for f in fichiers:
        print(" -", f)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
