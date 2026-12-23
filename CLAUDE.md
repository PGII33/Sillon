# Sillon

Application Android et NixOS (Kotlin Multiplatform, Compose) qui récolte des playlists YouTube et complète les métadonnées d'une bibliothèque musicale. Documentation et interface en français.

## Règles

- Une **entrée** n'est retirée d'une **playlist source** que si le **morceau** est **acquis** (voir `GLOSSARY.md`).
- Le **scan** ne modifie jamais un fichier : il produit des **propositions**.
- Aucune clé ni aucun jeton dans le dépôt.
- Les tests n'agissent jamais sur une vraie playlist ni sur une vraie bibliothèque.

## Agent skills

### Issue tracker

Issues GitHub du dépôt `PGII33/Sillon`, via `gh`. See `docs/agents/issue-tracker.md`.

### Triage labels

Les cinq labels par défaut. See `docs/agents/triage-labels.md`.

### Domain docs

Single-context : `GLOSSARY.md` et `docs/adr/` à la racine. See `docs/agents/domain.md`.
