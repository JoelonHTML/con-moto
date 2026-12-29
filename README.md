# Con Moto

Eigen bladmuzieklezer voor de Samsung Tab S9 Ultra.

- Programma's en losse stukken, omslaan met tikken, vegen, een bluetoothpedaal of een getrainde knipoog
- Weergaven: pagina, halve pagina, twee pagina's, scrollen, donker
- Aantekeningen met pen, marker en stempels
- Scans verbeteren, zie [ENGINE.md](ENGINE.md)
- Internet wordt alleen gebruikt om nieuwe versies van GitHub op te halen. Bladmuziek, aantekeningen en camerabeelden verlaten de tablet niet; camerabeelden worden nooit bewaard.

## Bouwen
JDK 21 en de Android SDK zijn nodig.

    ./gradlew :app:testDebugUnitTest :app:assembleRelease
    adb install -r app/build/outputs/apk/release/app-release.apk
    adb shell cmd package compile -m speed -f nl.joelnieuwkoop.bladmuziek

Verwijder de app nooit van de tablet om een nieuwe versie te plaatsen: dan gaat de bibliotheek mee weg.

## Uitbrengen
Verhoog `versionCode` en `versionName` in `app/build.gradle.kts`, commit, en draai `./uitbrengen.sh "Wat er nieuw is"`. De app op de tablet vindt de versie daarna zelf. Elke versie moet met dezelfde sleutel ondertekend zijn (`~/.android/debug.keystore`); bewaar daar een kopie van, want zonder die sleutel kan de app nooit meer bijwerken.

Lettertypen: Bricolage Grotesque en Instrument Sans (SIL Open Font License).

Intern heet het pakket nog `nl.joelnieuwkoop.bladmuziek`. Dat blijft zo, anders ziet de tablet het als een andere app en is de bibliotheek leeg.
