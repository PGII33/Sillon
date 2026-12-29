# Un essai se lit en continu, sans fichier

Écouter un conseil demande à yt-dlp l'adresse du son, puis le lecteur la lit directement : il ne charge que de quoi commencer, et continue pendant l'écoute. Un saut reprend le chargement à l'endroit voulu. Cela remplace le fichier provisoire de la décision 0009, que l'on attendait en entier.

Environ une adresse sur cinq ne donne que le début du son et refuse le reste, toujours. Avant de s'en servir, on demande donc le dernier octet ; si YouTube refuse, on prend une autre adresse.

## Considered Options

- **Garder le fichier provisoire** : rien à craindre du réseau en cours d'écoute, mais une attente qui s'allonge avec le poids du morceau, sensible en 4G.
- **Lire un fichier pendant qu'il se télécharge** : un saut plus loin que ce qui est arrivé attendrait tout ce qui précède.

## Consequences

- L'attente restante, 2 à 5 s, est celle de yt-dlp, pas du son. Elle est prise à l'avance pour les trois premiers morceaux affichés (recherche et adresse, sans le son) : YouTube reçoit donc des demandes pour des essais qui n'auront pas lieu. Davantage ferait passer pour un robot.
- Sur PC, le son arrivé d'avance est gardé en mémoire, cinq minutes au plus, pour que les à-coups du réseau ne s'entendent pas.
- Une adresse expire après quelques heures et ne vaut que pour la connexion qui l'a demandée. Sur Android, le morceau se charge vite jusqu'au bout, donc changer de réseau le coupe rarement ; sinon, relancer la lecture demande une nouvelle adresse.
- Un essai ne s'écoute pas hors ligne.
