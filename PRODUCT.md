# Product

<!-- impeccable:product-schema 1 -->

## Platform

android

## Users

Une seule personne : l'auteur de Sillon. Elle repère des musiques sur YouTube, les dépose dans une playlist, puis veut les retrouver dans sa bibliothèque, bien nommées et bien étiquetées. Elle connaît déjà le fonctionnement de l'outil et sait créer un projet Google Cloud.

Aucun public secondaire n'est visé, même si le code est sous GPL-3.0.

## Product Purpose

Sillon récolte les playlists sources, range chaque morceau avec ses métadonnées, puis retire son entrée de la playlist. Il scanne aussi la bibliothèque existante et propose des métadonnées, que l'utilisateur valide. Il permet enfin de l'écouter, et conseille des morceaux qui y manquent.

C'est réussi quand la playlist se vide sans qu'aucun morceau ne soit perdu, et quand la bibliothèque se complète sans modification non voulue.

## Positioning

Une entrée n'est retirée que si le morceau est acquis : complet, lisible, de la durée attendue et rangé. Chaque retouche de métadonnées peut être annulée à l'octet près pendant 90 jours.

## Operating Context

- **Android d'abord.** La fenêtre PC (NixOS) reprend la même interface Compose, adaptée à sa largeur. La commande `sillon` couvre les mêmes tâches.
- Le téléphone et le PC travaillent chacun de leur côté, sans serveur. La synchronisation des fichiers revient à un outil externe (MEGA, Syncthing).
- La récolte se lance à la main ou, en option, une fois par jour, sans personne devant l'écran. Le résultat se lit donc souvent après coup.
- La vérification des propositions se fait morceau par morceau, parfois sur de longues listes.

## Capabilities and Constraints

- Cinq onglets : Récolte, Conseillés, Écouter, À vérifier, Bibliothèque. Les réglages s'ouvrent par-dessus.
- Récolte : choix des playlists sources, progression et résultat par entrée, historique des retraits et remise dans la playlist. L'utilisateur est consulté pour un doublon probable ou une vidéo de plus de 15 minutes. Un morceau déjà là peut quitter sa playlist sans être téléchargé.
- Bibliothèque : scan, propositions sûres ou à vérifier (avant / après), réparation des extensions, doublons, rangement, annulation, dossiers ignorés.
- Conseillés : musiques likées sur YouTube et albums entamés, absents de la bibliothèque. Chaque conseil s'écoute sans être gardé, se télécharge, s'ignore ou se remet à plus tard ; un album se complète en une fois ou piste par piste. Les décisions sont gardées et s'annulent. Les likes ne sont jamais modifiés.
- Conseillés : un champ cherche aussi n'importe quelle musique par son nom et n'importe quel album, sur Deezer puis YouTube, pour les écouter ou les télécharger.
- Conseillés : les albums entamés se trient, les plus complets d'abord. Chaque artiste de la bibliothèque montre ses albums, EP et singles manquants.
- Mises à jour : trouvées sur GitHub, préparées en fond, installées quand rien n'est en cours. Se désactivent dans les réglages.
- Écouter : tous les morceaux, recherche, lecture dans l'ordre ou aléatoire, en arrière-plan. Commandes sur l'écran verrouillé et au casque sur Android. Parcours par artiste, album ou genre. Paroles qui suivent la voix quand le morceau en a, y compris pendant un essai.
- Le scan ne modifie jamais un fichier. Une correction d'un champ déjà rempli n'est jamais cochée d'avance. « Tout accepter » écrit quand même tout, après confirmation, et reste annulable. Un doublon n'est supprimé que sur demande, jamais le dernier exemplaire, et reste annulable 90 jours.
- Première utilisation : fichier `client_secret.json`, connexion Google, accès aux fichiers, choix des playlists. Clé AcoustID dans les Réglages.
- Quota YouTube : environ 200 retraits par jour. Au-delà, ils attendent le lendemain.
- Tant que l'application Google est en mode test, la connexion expire tous les 7 jours. L'interface doit le rendre visible et facile à refaire.
- Android 10 ou plus récent, distribué par APK, sans Play Store.
- Kotlin Multiplatform et Compose, Material 3.
- Vocabulaire imposé par `GLOSSARY.md`. Décisions techniques dans `docs/adr/`.
- Hors périmètre : iPhone, Play Store, playlists d'écoute, égaliseur, découpage par chapitres, coordination entre appareils.

## Brand Commitments

- Interface en français, claire ou sombre selon le système ou le choix fait dans les réglages (spécification, issue #1).
- Apparence : version classique d'une application de musique, au niveau de finition de YouTube Music. Choisie le 25 décembre 2026, décrite dans `DESIGN.md`.
- **Non décidé :** le nom Sillon et le ton des textes (tutoiement, phrases courtes) n'ont pas été évoqués. Les garder par défaut, demander avant de les changer.

## Evidence on Hand

- La récolte sur PC a servi sur une vraie playlist : 64 morceaux acquis sur 65.
- Sur Android, l'appli n'a été testée qu'en émulateur. L'essai sur un vrai téléphone reste à faire (issue #22).
- Pas de captures d'écran, de témoignages ni de mesures d'usage dans le dépôt. Ne pas en inventer.

## Product Principles

1. **Ne rien perdre.** Une action destructive attend sa vérification, s'inscrit dans un historique et peut être annulée.
2. **Proposer, ne pas décider.** Sillon agit seul sur ce qui est sûr et inoffensif. Le reste attend un avis.
3. **Dire ce qui s'est passé.** Chaque entrée a un résultat, chaque échec a une raison, et un échec n'arrête pas les autres.
4. **Peu de gestes.** Le cas courant se fait en une action ; l'attention va à ce qui est douteux.
5. **Un seul comportement.** Le téléphone et le PC font la même chose avec les mêmes mots.

## Accessibility & Inclusion

Aucun besoin particulier établi.
