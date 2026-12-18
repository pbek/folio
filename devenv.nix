{ pkgs, ... }:
{
  languages.java = {
    enable = true;
    jdk.package = pkgs.jdk21;
  };
  android = {
    enable = true;
    platforms.version = [ "36" "37.1" ];
    buildTools.version = [ "36.0.0" "35.0.0" ];
    abis = [ "x86_64" ];
    emulator.enable = true;
    systemImages.enable = true;
    systemImageTypes = [ "google_apis" ];
    googleAPIs.enable = true;
    googleTVAddOns.enable = false;
    ndk = {
      enable = true;
      version = [ "28.2.13676358" ];
    };
    sources.enable = true;
  };
  packages = [
    pkgs.apksigcopier
    pkgs.bitwarden-cli
    pkgs.cmake
    pkgs.curl
    pkgs.gradle
    pkgs.jq
    pkgs.just
    pkgs.ninja
    pkgs.secretspec
    pkgs.unzip
    pkgs.util-linux
  ];
  enterShell = ''
    echo "Android SDK: $ANDROID_HOME"
    echo "Run 'just' to list build, run, and test recipes."
  '';
}
