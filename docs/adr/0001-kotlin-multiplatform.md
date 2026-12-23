# Kotlin Multiplatform pour Android, le bureau et la ligne de commande

Un seul code Kotlin (interface en Compose) sert l'application Android, l'interface NixOS et la commande `sillon`. Le temps passe surtout dans le réseau et yt-dlp : un cœur plus rapide y gagnerait peu.

## Considered Options

- **Cœur en Rust et interfaces séparées** : plus léger sur PC, mais des liaisons natives et deux interfaces à maintenir.

## Consequences

- Sur PC, la JVM coûte de la mémoire et ralentit le démarrage de la commande.
- Android utilise youtubedl-android (GPL-3.0), d'où la licence GPL-3.0 de Sillon.
