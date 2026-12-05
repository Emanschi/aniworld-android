# Aufbau & Zuständigkeiten (für die umsetzenden Agents)

Android-Version von [Emanschi/aniworld-ios](https://github.com/Emanschi/aniworld-ios), ursprünglich
portiert von [dxmoc/aniworld-cli](https://github.com/dxmoc/aniworld-cli) (GPL-3.0). Kotlin, Jetpack
Compose, Material 3 mit eigenem dunklem Theme, **deutsche UI-Texte**. Gebaut und getestet wird lokal
mit Gradle (Emulator oder Gerät).

> Stand: Das Gradle-Projekt ist noch nicht angelegt. Die Struktur unten ist das Ziel und wird mit den
> Schritten in [TODO.md](TODO.md) aufgebaut. Abweichungen hier nachtragen.

## Module

| Pfad | Bereich | Inhalt | iOS-Vorlage |
|---|---|---|---|
| `core/` | A (Kern) | Reines Kotlin/JVM-Modul ohne Android-Abhängigkeit: HTTP-Client, Parser (Jsoup), Hoster-Extraktoren (VOE, Vidmoly, …), Stream-Auflösung, Modelle, Statistik-Logik. Tests mit HTML-Fixtures unter `core/src/test/resources/fixtures/` | `Sources/AniworldKit/**`, `Tests/AniworldKitTests/**` |
| `app/src/main/kotlin/…/ui/**` | B (UI) | Screens (Start, Suche, Entdecken, Serie, Favoriten, Verlauf, Einstellungen, Statistik), Design-System, Navigation, Vorschau-Daten | `App/Sources/Features/**`, `DesignSystem/**`, `Stats/**` |
| `app/src/main/kotlin/…/player/**`, `…/data/**` | C (Player & Daten) | Media3/ExoPlayer, Wiedergabe-Ablauf, Intro/Outro, Autoplay, Bibliothek, Einstellungen (DataStore), Sync, Downloads, Cast | `App/Sources/Player/**`, `Persistence/**`, `Downloads/**`, `Cast/**` |
| `app/src/main/kotlin/…/work/**`, `…/widget/**` | C | WorkManager (neue Folgen, Streak-Erinnerung, Downloads), Glance-Widget | `Notifications/**`, `Widgets/**` |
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

## Regeln

- Abhängigkeiten nur mit GPL-kompatibler Lizenz und Pflichtangaben laut [AGENTS.md](AGENTS.md).
  Im Kern nur Jsoup, kotlinx.coroutines und kotlinx.serialization (plus Test-Libraries).
- Versionen zentral in `gradle/libs.versions.toml`.
- Nur die Dateien des eigenen Bereichs ändern, wenn mehrere Agents parallel arbeiten.
- Arbeit auf den eigenen Branch committen, klare Commit-Messages, nicht pushen.
