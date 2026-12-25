# Conseils : likes par l'API YouTube, albums par Deezer

Les vidéos aimées viennent de l'API YouTube (`videos?myRating=like`, 1 unité de quota pour 50), limitées à la musique. Les pistes d'un album viennent de Deezer, déjà utilisé pour les métadonnées. La vidéo de chaque piste est cherchée par yt-dlp : même titre, même artiste, même version et durée à 4 secondes près, chaîne de l'artiste d'abord.

## Considered Options

- **Recherche par l'API YouTube** : 100 unités par recherche sur 10 000 par jour, prises sur les retraits.
- **MusicBrainz pour les pistes** : une requête par seconde, trop lent pour toute une bibliothèque.

## Consequences

- Une piste sans vidéo assez proche est dite introuvable, plutôt que remplacée par une autre version.
- Un album absent de Deezer, un single ou une compilation ne donne aucun conseil.
- Un conseil téléchargé suit le même chemin qu'une récolte (vérification, étiquettes, rangement), sans rien changer sur YouTube.
- Les décisions sont propres à chaque appareil, comme le reste (ADR 0002).
