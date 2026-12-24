# Sur Android, les mêmes programmes et la même connexion que sur PC

L'appli Android lance yt-dlp et ffmpeg (fournis par youtubedl-android) avec le code du PC, se connecte à Google avec le même client « Application de bureau » par le navigateur et un port local, et écrit dans le dossier de musique par de vrais chemins. Un seul comportement à tester, et aucun client Google ni empreinte de signature à gérer pour Android.

## Considered Options

- **Client OAuth Android et Play Services** : connexion plus intégrée, mais une dépendance à Google Play et une configuration liée à la clé de signature.
- **Dossier choisi sans l'accès à tous les fichiers** (Storage Access Framework) : moins de droits, mais ni ffmpeg ni yt-dlp ne savent écrire à travers lui, et il est lent sur une grande bibliothèque.
- **fpcalc pour reconnaître les morceaux au son** : aucun binaire ne tourne sur Android. Chromaprint est donc porté en Kotlin, et remplace aussi fpcalc sur PC.

## Consequences

- L'utilisateur accorde « Accès à tous les fichiers ». Google Play refuserait sans doute cette permission : l'appli se distribue par APK.
- Un service visible garde l'appli active pendant la connexion, sinon Android la gèle quand le navigateur passe devant.
- La récolte quotidienne tourne dans une tâche programmée, qu'Android limite à quelques minutes : elle reprend d'un passage à l'autre.
