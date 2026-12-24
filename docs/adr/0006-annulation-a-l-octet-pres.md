# Annuler une retouche rend le fichier à l'octet près

Avant d'écrire dans un morceau, Sillon garde la différence entre l'ancien et le nouveau fichier, sans le son, commun aux deux (quelques dizaines de Ko par morceau). Annuler reconstruit l'original exact et le vérifie.

## Considered Options

- **Garder les anciennes étiquettes et les réécrire** : plus lisible, mais ffmpeg perd certaines étiquettes rares et réécrit les en-têtes. On ne rendrait pas le même fichier.
- **Copier chaque fichier en entier** : sûr, mais double la bibliothèque pendant 90 jours. Reste le repli quand aucun bloc commun n'est trouvé (Opus et Ogg, dont chaque page est réécrite).
