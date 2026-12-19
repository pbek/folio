{ lib, pkgs, ... }:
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
  profiles.release.module = {
    android = {
      platforms.version = lib.mkForce [ "37.1" ];
      buildTools.version = lib.mkForce [ "36.0.0" ];
      emulator.enable = lib.mkForce false;
      systemImages.enable = lib.mkForce false;
      googleAPIs.enable = lib.mkForce false;
      sources.enable = lib.mkForce false;
    };
    env.ORG_GRADLE_PROJECT_folioCacheSherpa = "true";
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
