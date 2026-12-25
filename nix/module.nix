# Module NixOS : la commande, la fenêtre, et une récolte quotidienne en option.
self:
{
  config,
  lib,
  pkgs,
  ...
}:

let
  cfg = config.programs.sillon;
in
{
  options.programs.sillon = {
    enable = lib.mkEnableOption "Sillon, récolte de playlists et métadonnées musicales";

    package = lib.mkOption {
      type = lib.types.package;
      default = self.packages.${pkgs.stdenv.hostPlatform.system}.sillon.override { yt-dlp = cfg.ytDlp; };
      defaultText = lib.literalMD "le paquet de ce flake, avec `ytDlp`";
      description = "Paquet Sillon à installer.";
    };

    ytDlp = lib.mkOption {
      type = lib.types.package;
      default = self.inputs.nixpkgs.legacyPackages.${pkgs.stdenv.hostPlatform.system}.yt-dlp;
      defaultText = lib.literalMD "yt-dlp du nixpkgs verrouillé par Sillon";
      example = lib.literalExpression "pkgs.unstable.yt-dlp";
      description = "YouTube change souvent : prendre un yt-dlp mis à jour avec le système.";
    };

    quotidienne = {
      enable = lib.mkEnableOption "la récolte quotidienne, dans la session de chaque utilisateur qui a choisi des playlists";
      heure = lib.mkOption {
        type = lib.types.str;
        default = "daily";
        example = "18:00";
        description = "Moment de la récolte, au format de `systemd.time(7)`. Rattrapée si le PC était éteint.";
      };
    };
  };

  config = lib.mkIf cfg.enable {
    environment.systemPackages = [ cfg.package ];

    systemd.user = lib.mkIf cfg.quotidienne.enable {
      services.sillon = {
        description = "Récolte quotidienne de Sillon";
        # Rien à faire pour qui n'a pas activé de playlist.
        unitConfig = {
          ConditionFileNotEmpty = "%E/sillon/sources.tsv";
          StartLimitIntervalSec = "6h";
          StartLimitBurst = 4;
        };
        # Seulement après le dernier essai.
        onFailure = [ "sillon-echec.service" ];
        serviceConfig = {
          Type = "oneshot";
          ExecStart = "${lib.getExe cfg.package} recolter";
          # 2 : certaines vidéos n'ont pas pu être acquises, elles restent dans la playlist.
          SuccessExitStatus = 2;
          # Rattrapée à l'ouverture de session, elle peut devancer le réseau.
          Restart = "on-failure";
          RestartSec = "10min";
          Nice = 10;
          IOSchedulingClass = "idle";
        };
      };
      services.sillon-echec = {
        description = "Signale l'échec de la récolte quotidienne";
        serviceConfig.Type = "oneshot";
        script = ''
          ${lib.getExe pkgs.libnotify} -a Sillon -i sillon "La récolte quotidienne a échoué" \
            "Ouvre Sillon et lance une récolte pour voir pourquoi. Souvent, il suffit de reconnecter Google."
        '';
      };
      timers.sillon = {
        wantedBy = [ "timers.target" ];
        timerConfig = {
          OnCalendar = cfg.quotidienne.heure;
          Persistent = true;
          RandomizedDelaySec = "15min";
        };
      };
    };
  };
}
