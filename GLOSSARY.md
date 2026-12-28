# Sillon

Récupère les musiques déposées dans des playlists YouTube, puis complète les métadonnées d'une bibliothèque musicale. Il permet aussi de l'écouter, et conseille des morceaux qui y manquent.

## Language

### Récolte

**Playlist source**:
Playlist YouTube que l'utilisateur a explicitement désignée pour être vidée au fil des **récoltes**.
_Avoid_: playlist surveillée, liste

**Entrée**:
Présence d'une vidéo dans une **playlist source**. Une même vidéo peut avoir plusieurs entrées.
_Avoid_: élément, item

**Récolte**:
Passage sur les **playlists sources** qui transforme leurs **entrées** en **morceaux**.
_Avoid_: synchronisation, import

**Morceau acquis**:
**Morceau** complet, lisible, de la durée attendue et rangé dans la **bibliothèque**, que ses métadonnées aient été trouvées ou non.
_Avoid_: téléchargé, réussi

**Retrait**:
Suppression d'une **entrée** de sa **playlist source**, permise seulement quand le **morceau** est **acquis**. Un morceau que l'utilisateur reconnaît déjà dans sa **bibliothèque** est acquis.
_Avoid_: suppression (ambigu avec celle d'un fichier)

**Échec définitif**:
Impossibilité durable d'acquérir une **entrée** (vidéo privée, supprimée, bloquée). L'entrée reste dans sa **playlist source**.

### Bibliothèque

**Bibliothèque**:
Dossier de musique choisi par l'utilisateur, où vivent tous ses **morceaux**.
_Avoid_: dossier, collection

**Morceau**:
Fichier audio de la **bibliothèque**, avec ses métadonnées.
_Avoid_: musique, titre (le titre est une métadonnée), vidéo

**Scan**:
Lecture de la **bibliothèque** qui produit des **propositions** sans modifier aucun **morceau**.
_Avoid_: analyse, synchronisation

**Proposition**:
Métadonnées de remplacement suggérées pour un **morceau**, sûres ou douteuses, en attente de validation.
_Avoid_: correction, résultat

**À compléter**:
État d'un **morceau acquis** dont les métadonnées n'ont pas été trouvées.
_Avoid_: incomplet, en erreur

**Doublon**:
**Morceaux** au même titre, au même artiste, dans la même version et de durée proche. On peut en supprimer un, jamais le dernier, ou l'ignorer.
_Avoid_: copie, répétition

**Exclusion**:
Partie de la **bibliothèque** pour laquelle aucune **proposition** n'est jamais faite. Ses **morceaux** s'écoutent comme les autres.

**Catalogue**:
Liste de tous les **morceaux** de la **bibliothèque** avec leurs étiquettes, pour les écouter et savoir ce qui manque. Il ne propose rien.
_Avoid_: index, scan

### Conseils

**Conseil**:
Morceau absent de la **bibliothèque** que Sillon suggère d'acquérir : une **vidéo aimée**, une piste d'un **album entamé**, ou d'une **sortie** d'un artiste présent. L'interface dit « Conseillés ».
_Avoid_: recommandation, proposition (qui porte sur des métadonnées)

**Vidéo aimée**:
Musique que l'utilisateur a likée sur YouTube. Elle est seulement lue : contrairement à une **entrée**, elle n'est jamais retirée. L'interface dit « Likés ».

**Album entamé**:
Album dont la **bibliothèque** contient au moins un **morceau**, mais pas tous.

**Sortie**:
Album, EP ou single publié par un artiste. Pour un artiste, Sillon montre les sorties qui manquent à la **bibliothèque**, sans les singles dont chaque piste figure déjà dans une autre sortie.
_Avoid_: disque, discographie

**Essai**:
Écoute d'un **conseil** sans l'acquérir. Le son se lit en continu depuis YouTube, rien n'est enregistré.
_Avoid_: aperçu, extrait (il est entier)

**Décision**:
Réponse gardée à un **conseil** : ignoré, ou remis à plus tard. Elle vaut pour toutes les vidéos du même morceau et peut être annulée.
