{
  description = "Sillon : récolte de playlists YouTube et métadonnées musicales";

  inputs.nixpkgs.url = "github:NixOS/nixpkgs/nixos-unstable";

  outputs =
    { self, nixpkgs, ... }:
    let
      system = "x86_64-linux";
      pkgs = import nixpkgs {
        inherit system;
        config.allowUnfree = true;
        config.android_sdk.accept_license = true;
      };

      # Même SDK pour construire et pour l'émulateur.
      buildTools = "37.0.0";
      android = pkgs.androidenv.composeAndroidPackages {
        platformVersions = [ "37.2" "35" ];
        buildToolsVersions = [ buildTools ];
        includeEmulator = true;
        includeSystemImages = true;
        systemImageTypes = [ "google_apis" ];
        abiVersions = [ "x86_64" ];
      };
      sdk = "${android.androidsdk}/libexec/android-sdk";

      # Émulateur jetable, sans fenêtre. Ses données vont dans .avd/ (ignoré par git).
      emulateur = pkgs.writeShellApplication {
        name = "sillon-emulateur";
        runtimeInputs = [ android.androidsdk pkgs.jdk21 ];
        text = ''
          export ANDROID_HOME=${sdk} ANDROID_SDK_ROOT=${sdk}
          ANDROID_USER_HOME="$(git rev-parse --show-toplevel)/.avd"
          export ANDROID_USER_HOME ANDROID_AVD_HOME="$ANDROID_USER_HOME/avd"
          mkdir -p "$ANDROID_AVD_HOME"
          if [ ! -d "$ANDROID_AVD_HOME/sillon.avd" ]; then
            echo no | avdmanager create avd -n sillon -k "system-images;android-35;google_apis;x86_64" -d pixel_6
          fi
          exec emulator -avd sillon -no-window -no-audio -no-boot-anim -no-snapshot \
            -gpu swiftshader_indirect -memory 3072 -cores 2 "$@"
        '';
      };

      # Bibliothèques natives dont la fenêtre Compose a besoin.
      libsFenetre = with pkgs; [ libGL fontconfig freetype libx11 libxext libxrender libxtst libxi libxrandr libxcursor stdenv.cc.cc.lib ];
    in
    {
      packages.${system} = rec {
        sillon = pkgs.callPackage ./nix/paquet.nix { inherit libsFenetre; };
        default = sillon;
      };
      nixosModules.default = import ./nix/module.nix self;

      devShells.${system}.default = pkgs.mkShell {
        packages = [ pkgs.jdk21 pkgs.gradle_9 android.androidsdk emulateur pkgs.ffmpeg pkgs.yt-dlp pkgs.deno ];
        LD_LIBRARY_PATH = pkgs.lib.makeLibraryPath libsFenetre;
        ANDROID_HOME = sdk;
        ANDROID_SDK_ROOT = sdk;
        JAVA_HOME = pkgs.jdk21.home;
        # L'aapt2 de Maven ne se lance pas sur NixOS.
        GRADLE_OPTS = "-Dorg.gradle.project.android.aapt2FromMavenOverride=${sdk}/build-tools/${buildTools}/aapt2";
      };
    };
}
