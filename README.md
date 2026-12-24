# Sillon

Application Android et NixOS qui :

1. **récolte** les musiques déposées dans des playlists YouTube, puis retire chaque morceau de la playlist une fois le fichier vérifié et rangé ;
2. **scanne** une bibliothèque musicale et propose des métadonnées de remplacement (titre, artiste, album, année, piste, genre, pochette, paroles).

État : en développement, pas encore utilisable.

```sh
nix develop
./gradlew :bureau:installDist && bureau/build/install/sillon/bin/sillon --help
./gradlew :android:assembleDebug
```

- Vocabulaire : [GLOSSARY.md](GLOSSARY.md)
- Décisions : [docs/adr](docs/adr)
- Spécification et tâches : issues GitHub

Licence : GPL-3.0.
