# Un essai passe par un fichier provisoire, une suppression par une sauvegarde entière

> La partie sur les essais est remplacée par la décision 0010.

Écouter un conseil télécharge son audio dans les données de Sillon, hors de la bibliothèque, puis le joue comme un morceau. Les cinq derniers essais sont gardés pour être réécoutés sans attendre.

Supprimer un doublon met d'abord le fichier entier de côté pendant 90 jours, dans le même historique que les autres modifications. Le journal des récoltes suit l'exemplaire gardé, sinon la récolte reprendrait celui qui a été effacé.

## Considered Options

- **Lire l'adresse que donne yt-dlp, sans fichier** : la lecture partirait un peu plus tôt, mais ces adresses expirent, sont bridées, et demanderaient un second chemin de lecture sur chaque système.
- **Effacer sans sauvegarde** : la place est rendue tout de suite, mais une erreur serait définitive, et une synchronisation la propagerait partout.

## Consequences

- Un essai met quelques secondes à partir.
- La place d'un doublon supprimé n'est rendue qu'après 90 jours.
