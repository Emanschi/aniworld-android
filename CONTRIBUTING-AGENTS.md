# Aufbau & Zuständigkeiten (für die umsetzenden Agents)

Android-Version von [Emanschi/aniworld-ios](https://github.com/Emanschi/aniworld-ios), ursprünglich
portiert von [dxmoc/aniworld-cli](https://github.com/dxmoc/aniworld-cli) (GPL-3.0). Kotlin, Jetpack
Compose, Material 3 mit eigenem dunklem Theme, **deutsche UI-Texte**. Gebaut und getestet wird lokal
mit Gradle (Emulator oder Gerät).

> Stand: Alle Phasen aus [TODO.md](TODO.md) sind umgesetzt (`:core` in Kotlin/JVM mit JUnit 6, `:app` mit Compose,
> `compileSdk` 37.2, `minSdk` 26). Abweichungen von der Struktur unten hier nachtragen.

Bauen und testen: `./gradlew :core:test :app:assembleDebug`, installieren mit
`adb install -r app/build/outputs/apk/debug/app-debug.apk`. Bytecode-Ziel ist Java 17.

## Module

| Pfad | Bereich | Inhalt | iOS-Vorlage |
|---|---|---|---|
| `core/` | A (Kern) | Reines Kotlin/JVM-Modul ohne Android-Abhängigkeit: HTTP-Client, Parser (Jsoup), Hoster-Extraktoren (VOE, Vidmoly, …), Stream-Auflösung, Modelle, Statistik-Logik. Tests mit HTML-Fixtures unter `core/src/test/resources/fixtures/` | `Sources/AniworldKit/**`, `Tests/AniworldKitTests/**` |
| `app/src/main/kotlin/…/ui/**` | B (UI) | Screens (Start, Suche, Entdecken, Serie, Favoriten, Verlauf, Einstellungen, Statistik), Design-System, Navigation, Vorschau-Daten | `App/Sources/Features/**`, `DesignSystem/**`, `Stats/**` |
| `app/src/main/kotlin/…/player/**`, `…/data/**` | C (Player & Daten) | Media3/ExoPlayer, Wiedergabe-Ablauf, Intro/Outro, Autoplay, Bibliothek, Einstellungen (SharedPreferences), Sync, Downloads, Cast | `App/Sources/Player/**`, `Persistence/**`, `Downloads/**`, `Cast/**` |
| `app/src/main/kotlin/…/notify/**`, `…/widget/**` | C | WorkManager (neue Folgen, Streak-Erinnerung, Downloads), Glance-Widget | `Notifications/**`, `Widgets/**` |
| `.github/**`, `gradle/**`, `*.gradle.kts`, `README.md`, `LICENSE`, `THIRD_PARTY_NOTICES.md`, `scripts/**`, `app/src/main/assets/**` | D (Build & Doku) | Build, Versionskatalog, Doku, Patchnotes, Lizenztexte | `.github/**`, `project.yml`, `App/Resources/**` |

Basis-Package: `io.github.emanschi.aniworldandroid` (Kern: `….core`).

## Schnittstellen (nicht brechen)

- `core` stellt Modelle und ein `AniworldService`-Interface bereit (Gegenstück zu `Models.swift` und
  `AniworldService.swift`). Felder mit Standardwert ergänzen ist in Ordnung, umbenennen oder entfernen
  nicht. Braucht es eine Änderung, im Abschlussbericht vermerken.
- Die UI startet Wiedergabe nur über einen zentralen Wiedergabe-Koordinator (Gegenstück zu
  `PlaybackCoordinator`), nie direkt über ExoPlayer.
- Bibliothek und Einstellungen haben je ein Repository mit fester öffentlicher API; Screens lesen
  Zustand über ViewModels und `StateFlow`, nicht direkt aus der Datenschicht.
- Abhängigkeiten werden manuell verdrahtet (ein App-Container in `Application`), kein DI-Framework,
  solange es nicht nötig ist.

## Ankündigungen

Nachrichten an alle Nutzer ohne App-Update. Nur der Repo-Besitzer schreibt sie und entscheidet darüber. Beide Apps
lesen dieselbe Quelle: offene Issues von `Emanschi` mit dem Label `announcement` im **iOS-Repo**. Ablauf und Format
stehen in der `CONTRIBUTING-AGENTS.md` des iOS-Repos. Was nur eine App betrifft, im Titel kenntlich machen
(„Android: …“). Code: `Announcement.kt`, `AnnouncementCenter.kt`.

## Regeln

- Abhängigkeiten nur mit GPL-kompatibler Lizenz und Pflichtangaben laut [AGENTS.md](AGENTS.md).
  Im Kern nur Jsoup, kotlinx.coroutines und kotlinx.serialization (plus Test-Libraries).
- Versionen zentral in `gradle/libs.versions.toml`.
- Nur die Dateien des eigenen Bereichs ändern, wenn mehrere Agents parallel arbeiten.
- Arbeit auf den eigenen Branch committen, klare Commit-Messages, nicht pushen.
