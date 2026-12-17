{ pkgs, ... }:
{
  languages.java = {
    enable = true;
    jdk.package = pkgs.jdk17;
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
    ndk.enable = false;
    sources.enable = true;
  };
  packages = [ pkgs.apksigcopier pkgs.gradle pkgs.just pkgs.curl pkgs.util-linux ];
  enterShell = ''
    echo "Android SDK: $ANDROID_HOME"
    echo "Run 'just' to list build, run, and test recipes."
  '';
}
