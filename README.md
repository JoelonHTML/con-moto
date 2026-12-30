# Con Moto

Eigen bladmuzieklezer, gemaakt voor de Samsung Tab S9 Ultra en bruikbaar op elk tabletformaat vanaf 8 inch.

- Programma's en losse stukken, omslaan met vegen, tikken, een bluetoothpedaal of een getrainde knipoog
- Weergaven: pagina, halve pagina, twee pagina's, scrollen, donker, per stuk onthouden
- Titel, componist en partij van het blad lezen, helemaal op de tablet zelf
- Oefenen per stuk: metronoom (ook stil, met aftellen), stemapparaat, en opnames zoals mp3 met eigen tempo en toonhoogte, herhalen tussen A en B en omslaan met de muziek mee (map `oefenen`)
- Aantekeningen met pen, marker en stempels
- Scans verbeteren, vooraf klaargezet en met instelbare sterkte van de notenbalk, zie [ENGINE.md](ENGINE.md)
- Internet wordt alleen gebruikt om nieuwe versies van GitHub op te halen. Bladmuziek, aantekeningen en camerabeelden verlaten de tablet niet; camerabeelden en het geluid voor het stemapparaat worden nooit bewaard.

## Bouwen
JDK 21 en de Android SDK zijn nodig.

    ./gradlew :app:testDebugUnitTest :app:assembleRelease
    adb install -r app/build/outputs/apk/release/app-release.apk
    adb shell cmd package compile -m speed -f nl.joelnieuwkoop.bladmuziek

Formaten: de app past zich aan het venster aan, niet aan het apparaat (`Format.kt`: `LocalRoom`, `mix`, `Kop`). `FormatenTest` draait de echte app op de Mac in elk formaat,
staand, liggend, gedeeld en met grote letters, keurt elk scherm en zet de beelden in `../proef-formaten/beelden`. Kijk die na bij elke wijziging aan een scherm.

Verwijder de app nooit van de tablet om een nieuwe versie te plaatsen: dan gaat de bibliotheek mee weg.

## Uitbrengen
Verhoog `versionCode` en `versionName` in `app/build.gradle.kts`, commit, en draai `./uitbrengen.sh "Wat er nieuw is"`. De app op de tablet vindt de versie daarna zelf. Elke versie moet met dezelfde sleutel ondertekend zijn (`~/.android/debug.keystore`); bewaar daar een kopie van, want zonder die sleutel kan de app nooit meer bijwerken.

## Andere tablets
Gemaakt op de Tab S9 Ultra, bedoeld voor elke tablet vanaf Android 9 (MediaPipe vraagt dat), 64 en 32 bits. `Device.kt` past geheugen, voorraad bladen en beeldsnelheid aan. Zonder Google-diensten neemt de eigen scanner (map `scan`) het over; die staat ook bij Instellingen, Scans. Zonder pen teken je met je vinger, zonder frontcamera vervalt alleen de knipoog, en een onbekend pedaal leer je aan bij Omslaan. 'Rustig scherm' zet bewegingen uit voor e-inkt.

Lettertypen: Bricolage Grotesque en Instrument Sans (SIL Open Font License).

Intern heet het pakket nog `nl.joelnieuwkoop.bladmuziek`. Dat blijft zo, anders ziet de tablet het als een andere app en is de bibliotheek leeg.
