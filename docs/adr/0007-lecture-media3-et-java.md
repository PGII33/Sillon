# Écoute : Media3 sur Android, ffmpeg et Java Sound sur PC

L'interface pilote un `Lecteur` commun, avec une version par système. Sur Android, Media3 (ExoPlayer) joue dans un service : la musique continue écran éteint ou appli fermée, avec la notification, l'écran verrouillé, le casque et la pause quand une autre appli prend le son. Sur PC, ffmpeg, déjà requis, décode et Java envoie le son au système.

## Considered Options

- **MediaPlayer d'Android** : aucune dépendance, mais tout ce que Media3 fait autour de la lecture serait à écrire.
- **mpv ou ffplay sur PC** : un programme de plus à fournir pour le même résultat.

## Consequences

- Sur PC, fermer la fenêtre arrête la musique, et les touches multimédia du clavier ne la commandent pas.
- Java Sound passe par ALSA : il faut `services.pipewire.alsa.enable` avec PipeWire.
- Deux morceaux d'un album enchaînés ont une courte coupure entre eux sur PC.
