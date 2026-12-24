# API officielle de YouTube pour lire et vider les playlists

yt-dlp ne sait pas retirer une vidéo d'une playlist. Sillon passe par l'API YouTube Data v3 et une connexion Google ; yt-dlp ne sert qu'au téléchargement.

## Considered Options

- **Cookies du navigateur et API interne** : aucune configuration, mais fragile et plus risqué pour le compte.

## Consequences

- L'utilisateur crée son propre projet Google Cloud. Il reste en mode test pendant le développement : la connexion expire tous les 7 jours et doit être refaite. Le passage en production est prévu en fin de projet (issue #10).
- Un retrait coûte 50 unités sur 10 000 par jour, soit environ 200 retraits. Au-delà, ils attendent le lendemain.
