# Commande `sillon` et fenêtre. Après un changement de dépendances Gradle, depuis la racine du dépôt :
#   $(nix build --no-link --print-out-paths .#sillon.mitmCache.updateScript) nix/deps.json
{
  lib,
  stdenv,
  stdenvNoCC,
  gradle_9,
  jdk21,
  jre_minimal,
  makeWrapper,
  makeDesktopItem,
  copyDesktopItems,
  yt-dlp,
  ffmpeg-headless,
  deno,
  gitMinimal,
  xdg-utils,
  libsFenetre,
}:

let
  version = lib.fileContents ../version.txt;
  # Même version en un seul nombre, comme versionCode sur Android : le lanceur compare sans programme.
  code = v: lib.foldl (n: p: n * 1000 + lib.toInt p) 0 (lib.splitVersion v);

  # Seulement ce que Sillon utilise (liste donnée par jdeps, plus le chiffrement des connexions HTTPS) : 92 Mo au lieu de 573.
  jre = jre_minimal.override {
    jdk = jdk21;
    modules = [ "java.desktop" "java.instrument" "java.logging" "java.management" "jdk.crypto.ec" "jdk.unsupported" ];
  };

  # À part, pour qu'une mise à jour de yt-dlp ne recompile pas Sillon.
  jars = stdenv.mkDerivation (finalAttrs: {
    pname = "sillon-jars";
    inherit version;

    # Sans l'appli Android ni la documentation : les modifier ne reconstruit rien.
    src = lib.fileset.toSource {
      root = ../.;
      fileset = lib.fileset.intersection (lib.fileset.gitTracked ../.) (
        lib.fileset.unions [
          ../bureau
          ../coeur
          ../ui
          ../gradle/libs.versions.toml
          ../build.gradle.kts
          ../settings.gradle.kts
          ../gradle.properties
          ../version.txt
        ]
      );
    };

    nativeBuildInputs = [ gradle_9 jdk21 ];

    # Des noms de tests sont accentués.
    env.LC_ALL = "C.UTF-8";
    # Le greffon Android de :ui veut un dossier personnel, même pour ne construire que la version PC.
    preConfigure = "export ANDROID_USER_HOME=$(mktemp -d)";

    mitmCache = gradle_9.fetchDeps {
      pkg = finalAttrs.finalPackage;
      data = ./deps.json;
    };

    gradleFlags = [ "-PsansAndroid" "--no-configuration-cache" "-Dorg.gradle.java.home=${jdk21.home}" ];
    gradleBuildTask = ":bureau:installDist";
    gradleCheckTask = ":coeur:test";
    gradleUpdateTask = ":bureau:installDist :coeur:test";
    # Les tests lancent un vrai ffmpeg.
    nativeCheckInputs = [ ffmpeg-headless ];
    doCheck = true;

    installPhase = ''
      runHook preInstall
      cp -r bureau/build/install/sillon/lib $out
      runHook postInstall
    '';
  });
  # Une mise à jour faite depuis l'appli vit dans un lien du dossier de l'utilisateur : elle remplace ce paquet tant qu'elle est plus récente.
  # Entre le yt-dlp du système et celui de la mise à jour, le plus récent sert.
  lanceur = ''
    if [[ "''${SILLON_YT_DLP_VERSION:-}" < "${yt-dlp.version}" ]]; then export SILLON_YT_DLP_VERSION="${yt-dlp.version}" SILLON_YT_DLP="${yt-dlp}/bin"; fi
    maj="''${XDG_DATA_HOME:-''${HOME:-}/.local/share}/sillon/version"
    if [[ -x "$maj/bin/sillon" && -r "$maj/share/sillon/code" ]] && read -r code < "$maj/share/sillon/code" && [[ "$code" -gt ${toString (code version)} ]]; then exec "$maj/bin/sillon" "$@"; fi
    export PATH="$SILLON_YT_DLP:$PATH"
  '';
in
stdenvNoCC.mkDerivation {
  pname = "sillon";
  inherit (jars) version;
  dontUnpack = true;
  nativeBuildInputs = [ makeWrapper copyDesktopItems ];

  desktopItems = [
    (makeDesktopItem {
      name = "sillon";
      desktopName = "Sillon";
      comment = "Récolter ses playlists et compléter les métadonnées de sa musique";
      exec = "sillon interface";
      icon = "sillon";
      categories = [ "AudioVideo" "Audio" ];
      startupWMClass = "sillon-bureau-MainKt";
    })
  ];

  # Sans langue définie, comme dans certaines tâches de fond, Java ne sait pas lire les noms accentués.
  # Mêmes options Java que bureau/build.gradle.kts.
  installPhase = ''
    runHook preInstall
    install -Dm644 ${./sillon.svg} $out/share/icons/hicolor/scalable/apps/sillon.svg
    mkdir -p $out/share/sillon
    echo ${version} > $out/share/sillon/version
    echo ${toString (code version)} > $out/share/sillon/code
    makeWrapper ${lib.getExe jre} $out/bin/sillon \
      --run ${lib.escapeShellArg lanceur} \
      --set SILLON_LANCEUR $out/bin/sillon \
      --add-flags "-XX:+UseSerialGC -XX:TieredStopAtLevel=1 -Xshare:auto -cp '${jars}/*' sillon.bureau.MainKt" \
      --run '[ -n "$LC_ALL$LC_CTYPE$LANG" ] || export LC_CTYPE=C.UTF-8' \
      --prefix PATH : ${lib.makeBinPath [ ffmpeg-headless deno ]} \
      --suffix PATH : ${lib.makeBinPath [ xdg-utils gitMinimal ]} \
      --prefix LD_LIBRARY_PATH : ${lib.makeLibraryPath libsFenetre}
    runHook postInstall
  '';

  passthru = { inherit jars; inherit (jars) mitmCache; };

  meta = {
    description = "Récolte de playlists YouTube et métadonnées musicales";
    homepage = "https://github.com/PGII33/Sillon";
    license = lib.licenses.gpl3Only;
    mainProgram = "sillon";
    platforms = [ "x86_64-linux" ];
    sourceProvenance = with lib.sourceTypes; [ fromSource binaryBytecode ];
  };
}
