#!/bin/zsh
# Builds the signed app bundle for Google Play. Run it yourself in a terminal: it asks for the upload key's
# password, which is never written down by this script or kept in the repo.
#   ./release.sh
# The first run creates the upload key at ~/.android/ahforever-upload.jks. Back that file up, with its password:
# every later update must be signed with the same key.
set -e
cd "$(dirname "$0")"
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home}"
export AHF_KEYSTORE="$HOME/.android/ahforever-upload.jks"
export AHF_KEY_ALIAS="upload"
if [[ ! -f "$AHF_KEYSTORE" ]]; then
  echo "No upload key yet. Choose a password for a new one (at least 6 characters)."
  read -rs "AHF_KEYSTORE_PASSWORD?Password: "; echo
  read -rs "again?Again: "; echo
  [[ "$AHF_KEYSTORE_PASSWORD" == "$again" ]] || { echo "The two didn't match. Nothing was created."; exit 1; }
  export AHF_KEYSTORE_PASSWORD
  mkdir -p "$HOME/.android"
  "$JAVA_HOME/bin/keytool" -genkeypair -keystore "$AHF_KEYSTORE" -storetype PKCS12 -alias "$AHF_KEY_ALIAS" \
    -keyalg RSA -keysize 2048 -validity 10000 -storepass:env AHF_KEYSTORE_PASSWORD \
    -dname "CN=Tower Mountain Studios, O=Tower Mountain Studios LLC, C=US"
  echo "Created $AHF_KEYSTORE. Back it up, with its password."
else
  read -rs "AHF_KEYSTORE_PASSWORD?Upload key password: "; echo
  export AHF_KEYSTORE_PASSWORD
fi
./gradlew :app:bundleRelease -q
ls -la app/build/outputs/bundle/release/app-release.aab
"$JAVA_HOME/bin/jarsigner" -verify app/build/outputs/bundle/release/app-release.aab | grep -m1 -E "jar verified|unsigned"
