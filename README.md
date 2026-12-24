# Sillon

Application Android et NixOS qui :

1. **récolte** les musiques déposées dans des playlists YouTube, puis retire chaque morceau de la playlist une fois le fichier vérifié et rangé ;
2. **scanne** une bibliothèque musicale et propose des métadonnées de remplacement (titre, artiste, album, année, piste, genre, pochette, paroles).

État : la récolte fonctionne sur PC par la commande. Interface, Android et scan de la bibliothèque à venir.

```sh
nix develop
./gradlew :bureau:installDist && bureau/build/install/sillon/bin/sillon --help
./gradlew :android:assembleDebug
```

Identifiants à placer dans `~/.config/sillon/` : `client_secret.json` (client OAuth « Application de bureau » de Google) et `acoustid_key` (clé d'application AcoustID).

```sh
sillon connexion               # compte Google
sillon acoustid                # reconnaissance au son, accord exigé dès le 1er janvier 2027
sillon bibliotheque ~/Musique
sillon playlists && sillon activer <id>
sillon recolter
```

- Vocabulaire : [GLOSSARY.md](GLOSSARY.md)
- Décisions : [docs/adr](docs/adr)
- Spécification et tâches : issues GitHub

Licence : GPL-3.0.
