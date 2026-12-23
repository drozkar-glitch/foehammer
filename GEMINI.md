# FoE Hammer PM (`foehammer`) — Občanka a deník projektu

## 1. Co aplikace dělá
**FoE Hammer PM** (`cz.mares.foehammer`) je mobilní KMP aplikace (Android + iOS) a plovoucí herní asistent pro hru **Forge of Empires (FOE)** zaměřený na přesné výpočty vkladů do všech 49 Velkolepých budov (VB) pro **Měděné úrovně (5 pozic P1–P5)** i **Zlaté úrovně od úr. 101+ (7 pozic P1–P7)**.

- **Plovoucí kladívko nad hrou (Android):** Služba usnadnění (`FoeOverlayService`) + překrytí obrazovky automaticky detekuje spuštěné Forge of Empires, přes Google ML Kit OCR (`ScreenOcrParser`) přečte otevřené okno Velkolepé budovy (název, cílovou úroveň, stav bodů i stávající přispěvatele), spočítá náhozy i jisté podhozy a po klepnutí na částku ji přímo vyplní do vstupního pole ve hře (nebo zkopíruje do schránky).
- **Kalkulačka (`🔨 Cizí VB` & `👑 Moje VB`):** Samostatná kalkulačka náhozů s mým bonusem, detekcí 100% jistých podhozů se ziskem, výpočtem pojištění pozic pro majitele budovy a generátorem zpráv do cechovních vláken (dostupná plnohodnotně na Androidu i iOS).
- **Správa 8 českých světů (`H · B · A · C · D · E · F · G`):** Samostatné profily pro každý server (vlastní Měděný a Zlatý bonus, vlastní poměry pojištění pozic P1–P5/P7, předpona zprávy do vlákna a kopírování nastavení mezi světy).

## 2. Architektura a klíčové soubory (KMP Varianta 2)
Projekt využívá dvoumodulovou architekturu **Varianta 2** kompatibilní se **Stavitelem Aplikací** (JDK `21`, Gradle `9.9.3`, AGP `9.5.3`, Kotlin `2.5.0`, Compose Multiplatform `1.13.0`, `compileSdk 37.2`, `targetSdk 37`, `minSdk 24`, R8 minifikace a 16 KB stránky paměti):

- **Kořenová konfigurace:**
  - `settings.gradle.kts` — `rootProject.name = "foehammer"`, moduly `:composeApp` a `:androidApp`, záložní zrcadla repozitářů pro CI.
  - `build.gradle.kts`, `gradle.properties`, `gradle/wrapper/gradle-wrapper.properties`.
- **Sdílený modul `:composeApp` (`namespace = "cz.mares.foehammer.shared"`):**
  - `composeApp/src/commonMain/kotlin/cz/mares/foehammer/App.kt` — hlavní Material 3 UI (záložky *Kladivo*, *Kalkulačka*, *Světy*), Light/Dark Mode, Edge-to-Edge, copyright `© 2026 Created by Pavel Mareš`.
  - `composeApp/src/commonMain/kotlin/cz/mares/foehammer/HammerCalculator.kt` — výpočetní jádro pro Měděné (5) i Zlaté (7) úrovně, binární vyhledávání jistých podhozů, matematika pojištění pozic a formátování zpráv do vlákna.
  - `composeApp/src/commonMain/kotlin/cz/mares/foehammer/FoeBuildingsData.kt` — katalog 49 Velkolepých budov, ověřené vzorce cen úrovní a normalizace názvů pro vyhledávání i OCR.
  - `composeApp/src/commonMain/kotlin/cz/mares/foehammer/OverlayBridge.kt` — datové modely nastavení (`HammerSettings`, `FoeWorldProfile`), kodek `CFG2`/`W2` a rozhraní `PlatformHammerBridge`.
  - `composeApp/src/commonMain/kotlin/cz/mares/foehammer/Theme.kt` — barevná paleta Light/Dark Mode.
  - `composeApp/src/androidMain/kotlin/cz/mares/foehammer/OverlayBridge.android.kt` — Android implementace `PlatformHammerBridge` (`SharedPreferences`, oprávnění Překrytí/Usnadnění, schránka a synchronizace stavu mezi službou a aktivitou).
  - `composeApp/src/iosMain/kotlin/cz/mares/foehammer/` — `MainViewController.kt` a `OverlayBridge.ios.kt` (`NSUserDefaults`, `UIPasteboard`).
- **Spouštěcí Android modul `:androidApp` (`applicationId = "cz.mares.foehammer"`):**
  - `androidApp/build.gradle.kts` & `androidApp/proguard-rules.pro` — konfigurace Android aplikace, podpis z `ios-keys`, R8 minifikace, zarovnání 16 KB stránek a vyloučení nezarovnaných stub `.so` z ML Kit.
  - `androidApp/src/main/AndroidManifest.xml` & `androidApp/src/main/res/` — manifest, 3D vektorová ikona kladiva bez textu, `strings.xml` a `xml/foe_accessibility_service.xml`.
  - `androidApp/src/main/kotlin/cz/mares/foehammer/MainActivity.kt` — hlavní aktivita se záchytnou diagnostikou pádů a synchronizací při `onResume()`.
  - `androidApp/src/main/kotlin/cz/mares/foehammer/FoeOverlayService.kt` — plovoucí bublina kladívka, herní panel, auto-sken obrazovky a automatické vyplňování FP do hry.
  - `androidApp/src/main/kotlin/cz/mares/foehammer/ScreenOcrParser.kt` — detekce okna VB podle pixelů a parsování screenshotu přes Google ML Kit Text Recognition.
  - `androidApp/src/main/kotlin/cz/mares/foehammer/AppPreviews.kt` — Light & Dark `@Preview` obálky (`412x915 dp`) pro Google Android CLI.
- **iOS obálka `iosApp/`:** `project.yml`, `Info.plist`, `iOSApp.swift`, `ContentView.swift`.

## 3. Poslední hotové změny (prosinec 2026)
- **Migrace na KMP Variantu 2:** Rozdělení na `:composeApp` (knihovna) a `:androidApp` (aplikace), přechod na JDK `21`, Gradle `9.9.3`, AGP `9.5.3`, Kotlin `2.5.0`, Compose `1.13.0` a `compileSdk 37.2`, odstranění `iosX64()`, zapnutí R8 minifikace s `proguard-rules.pro`, 16 KB zarovnání a doplnění `AppPreviews.kt`.
- **Opravy funkčních chyb:**
  - Opraveno slučování cizích vkladů při auto-skenu ve `FoeOverlayService.kt` přes multiset četností místo `.distinct()` (zachová více hráčů se stejným vkladem v budově).
  - Odstraněno zbytečné překreslování otevřeného plovoucího panelu každých 1,35 s beze změny dat (seznam pozic při scrollování neskáče zpět nahoru) a nahrazeno měření výšky `MaxHeightScrollView` bez probliknutí.
  - Doplněna automatická synchronizace nastavení a naučených cen úrovní mezi plovoucím kladívkem a hlavní aplikací po návratu ze hry (`onResume`).
  - Sjednoceny limity `targetLevel` v kalkulačce, uzamčen přepínač Měď/Zlatá u budov bez zlatých úrovní, přepnuty mezisoučty ve `findMaxSafeRemainingForDeposit` / pojištění pozic na `Long` a rozšířena mapa znaků v `normalizeForMatch` pro spolehlivější OCR.

## 4. Plán dalších úprav / TODO
- Rozšiřování předvyplněných vzorců cen úrovní (`verifiedFormula`) u dalších Velkolepých budov podle dat nasbíraných z nových zlatých úrovní ve hře.
- Případné doladění souřadnic automatického klepnutí do pole bodů výzkumu při změnách rozvržení UI v budoucích aktualizacích Forge of Empires.
