# Sillon

Application Android et NixOS (Kotlin Multiplatform, Compose) qui récolte des playlists YouTube et complète les métadonnées d'une bibliothèque musicale. Documentation et interface en français.

## Règles

- Une **entrée** n'est retirée d'une **playlist source** que si le **morceau** est **acquis** (voir `GLOSSARY.md`).
- Le **scan** ne modifie jamais un fichier : il produit des **propositions**.
- Aucune clé ni aucun jeton dans le dépôt.
- Les tests n'agissent jamais sur une vraie playlist ni sur une vraie bibliothèque.

## Code

- `coeur` : toute la logique, bibliothèque JVM sans dépendance à Android ni au bureau. `ui` : interface Compose partagée. `bureau` : commande `sillon` et fenêtre. `android` : appli.
- `nix develop` fournit tous les outils (JDK, SDK Android, émulateur).
- Tout vérifier : `./gradlew test :bureau:installDist :android:assembleDebug`
- Publier une version : augmenter `version.txt`, elle sort à la fusion sur `main` (ADR 0011).
- Commande : `bureau/build/install/sillon/bin/sillon`
- Voir chaque écran sans rien lancer : `./gradlew :bureau:test -Pcaptures`, images dans `bureau/build/captures`. Règles visuelles : `DESIGN.md`.
- Émulateur sans fenêtre : `sillon-emulateur`. Si le réseau manque : `adb shell cmd wifi connect-network AndroidWifi open`

## Agent skills

### Issue tracker

Issues GitHub du dépôt `PGII33/Sillon`, via `gh`. See `docs/agents/issue-tracker.md`.

### Triage labels

Les cinq labels par défaut. See `docs/agents/triage-labels.md`.

### Domain docs

Single-context : `GLOSSARY.md` et `docs/adr/` à la racine. See `docs/agents/domain.md`.
