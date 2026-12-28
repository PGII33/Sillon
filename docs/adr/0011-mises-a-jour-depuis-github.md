# Mises à jour depuis GitHub

Une version sort quand `version.txt` change sur `main` : la CI signe les APK et crée l'étiquette `vX.Y.Z`. L'appli la cherche à l'ouverture puis toutes les 6 heures, la prépare, et l'installe quand rien n'est en cours.

- **NixOS** : l'appli lit les étiquettes avec Git, puis demande à Nix de construire la version. Un lien, `~/.local/share/sillon/version`, la désigne. Le lanceur du paquet démarre celle du lien tant qu'elle est plus récente que celle du système. Le lien s'efface quand le système a rattrapé son retard.
- **Android** : l'appli télécharge l'APK de la dernière version publiée, vérifie son empreinte et le confie à l'installateur. À partir d'Android 12, il s'installe sans question quand on quitte l'appli.

## Considered Options

- **Mettre à jour le flake du système puis `nh os switch`** : demande le mot de passe et applique au passage tout autre changement en attente.
- **Une version à chaque fusion** : pas de numéro à changer, mais 200 Mo d'APK publiés et une compilation sur le PC pour la moindre retouche.
- **Garder le dépôt privé** : il fallait un jeton GitHub sur le téléphone et une clé SSH déverrouillée sur le PC.

## Consequences

- Le dépôt est public : les deux applis lisent les versions sans compte.
- La clé de signature vit dans les secrets GitHub et chez l'utilisateur. La perdre oblige à désinstaller l'appli pour passer à la version suivante.
- Une version de développement n'a pas cette signature : elle ne se met pas à jour, et doit être désinstallée une fois.
- Sur PC, préparer une version la compile : quelques minutes, en fond.
- Le module NixOS (récolte quotidienne) profite de la mise à jour par le lanceur, mais ses propres options ne changent qu'avec le système.
