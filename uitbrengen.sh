#!/bin/zsh
# Bouwt, test en zet een nieuwe versie op GitHub. Gebruik: ./uitbrengen.sh "Wat er nieuw is"
set -euo pipefail
cd "${0:A:h}"
REPO=JoelonHTML/con-moto
V=$(sed -nE 's/.*versionName = "([^"]+)".*/\1/p' app/build.gradle.kts)
[[ -n "${1:-}" ]] || { echo 'Zeg erbij wat er nieuw is: ./uitbrengen.sh "..."'; exit 1; }
[[ -z "$(git status --porcelain)" ]] || { echo "Er staan nog wijzigingen die niet zijn vastgelegd."; exit 1; }
if gh release view "v$V" --repo $REPO >/dev/null 2>&1; then echo "Versie $V is al uitgebracht. Verhoog versionCode en versionName."; exit 1; fi
./gradlew :app:testDebugUnitTest :app:assembleRelease --parallel --console=plain
UIT=$(mktemp -d); cp app/build/outputs/apk/release/app-release.apk "$UIT/con-moto-$V.apk"
gh release create "v$V" "$UIT/con-moto-$V.apk" --repo $REPO --title "Con Moto $V" --notes "$1"
