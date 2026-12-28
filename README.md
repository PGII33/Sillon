# Sillon

Application Android et NixOS qui :

1. **récolte** les musiques déposées dans des playlists YouTube, puis retire chaque morceau de la playlist une fois le fichier vérifié et rangé ;
2. **scanne** une bibliothèque musicale et propose des métadonnées de remplacement (titre, artiste, album, année, piste, genre, pochette, paroles) ;
3. **conseille** des morceaux absents : les musiques likées sur YouTube, la suite des albums déjà entamés, et ce qui manque de chaque artiste ;
4. **joue** la bibliothèque, y compris en arrière-plan.

État : tout fonctionne sur PC (fenêtre et commande) et dans l'émulateur Android. L'essai sur un vrai téléphone reste à faire.

```sh
nix develop
./gradlew :bureau:installDist && bureau/build/install/sillon/bin/sillon --help
./gradlew :android:assembleDebug
```

## PC

Sur NixOS, avec ce dépôt en entrée du flake (`sillon.url = "github:PGII33/Sillon"`) :

```nix
imports = [ inputs.sillon.nixosModules.default ];
programs.sillon = {
  enable = true;
  ytDlp = pkgs.unstable.yt-dlp;    # suit les mises à jour du système
  quotidienne.enable = true;       # facultatif : une récolte par jour
};
```

Ou sans rien installer : `nix run .#sillon -- interface`.

`sillon interface` ouvre la fenêtre. Identifiants à importer dans l'appli, ou à placer dans `~/.config/sillon/` : `client_secret.json` (client OAuth « Application de bureau » de Google) et `acoustid_key` (clé d'application AcoustID).

```sh
sillon connexion               # compte Google
sillon acoustid                # reconnaissance au son, accord exigé dès le 1er janvier 2027
sillon bibliotheque ~/Musique
sillon playlists && sillon activer <id>
sillon recolter
sillon exclure <dossier>       # ignoré par le scan
sillon scanner                 # ne modifie aucun fichier
sillon propositions            # avant / après
sillon reparer                 # faux .mp3 et .webm : vraie extension
sillon doublons                # montrés ; se suppriment ou s'ignorent dans la fenêtre
sillon appliquer --sures       # ou --tout, ou sans option : un par un
sillon ranger                  # Artiste/Album/01 Titre, une fois les étiquettes validées
sillon conseils                # likes et albums à compléter, numérotés
sillon conseils --telecharger <n°>   # aussi --ignorer, --plus-tard, --reproposer
sillon annuler                 # rend un fichier à l’octet près, pendant 90 jours
sillon maj                     # aussi --revenir, à la version du système
```

### Mises à jour

L'appli se met à jour seule depuis GitHub, sans mot de passe : voir [la décision 0011](docs/adr/0011-mises-a-jour-depuis-github.md). Pour en publier une, augmenter `version.txt` ; elle sort à la fusion sur `main`.

Une seule fois, créer la clé qui signe les APK et la confier à GitHub. Garder `sillon.jks` et son mot de passe en lieu sûr, hors du dépôt :

```sh
nix develop -c keytool -genkeypair -keystore ~/sillon.jks -alias sillon -keyalg RSA -keysize 4096 -validity 20000 -dname CN=Sillon
base64 -w0 ~/sillon.jks | gh secret set SILLON_CLE
gh secret set SILLON_CLE_MOT_DE_PASSE
```

## Android

Android 10 ou plus récent. Installer `sillon-…-arm64-v8a.apk` depuis la dernière [version publiée](https://github.com/PGII33/Sillon/releases). Les suivantes s'installent seules. `./gradlew :android:assembleDebug` produit une version de développement, qui ne se met pas à jour. L'écran Récolte guide la première utilisation : le même `client_secret.json` que sur PC, la connexion Google, l'accès aux fichiers et le choix des playlists. La clé AcoustID s'ajoute dans les réglages, derrière l'icône en haut à droite.

## Projet

- Vocabulaire : [GLOSSARY.md](GLOSSARY.md)
- Décisions : [docs/adr](docs/adr)
- Interface : [PRODUCT.md](PRODUCT.md) et [DESIGN.md](DESIGN.md)
- Spécification et tâches : issues GitHub

Licence : GPL-3.0.
