<div align="center">

# AniWorld für Android

**Anime von aniworld.to als native Android-App, mit eigenem Player, Downloads und ohne Account.**

![Status: in Entwicklung](https://img.shields.io/badge/Status-in%20Entwicklung-orange)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)
[![Lizenz: GPL-3.0](https://img.shields.io/badge/Lizenz-GPL--3.0-blue)](LICENSE)

</div>

> [!NOTE]
> Inoffizielles Fan-Projekt, nicht mit aniworld.to verbunden. Android-Version von
> [Emanschi/aniworld-ios](https://github.com/Emanschi/aniworld-ios), beide basieren auf dem Python-Tool
> [dxmoc/aniworld-cli](https://github.com/dxmoc/aniworld-cli). Danke an die Autoren des Originals.

> [!WARNING]
> Die App ist noch im Aufbau, es gibt noch keine Version zum Herunterladen. Den Fortschritt siehst du
> in der [TODO-Liste](https://github.com/Emanschi/aniworld-android/blob/dev/TODO.md) auf dem Branch `dev`.

## Geplante Funktionen

Gleicher Umfang wie die iOS-App, angepasst an Android:

- Suche, Startseite, Entdecken nach Genre, Kalender für neue Folgen
- Eigener Player (Media3/ExoPlayer) mit Intro/Outro überspringen und Autoplay
- GerDub, GerSub, EngSub; mehrere Hoster mit automatischem Fallback
- Downloads für Folgen und ganze Staffeln
- Favoriten, Weiterschauen mit Fortschritt, Benachrichtigung bei neuen Folgen, Widget
- Chromecast
- Statistiken mit Streak und Monatsrückblick
- Optionaler Sync über einen selbst gewählten Ordner (z. B. in Google Drive)

**Datenschutz:** Kein Account nötig, keine eigenen Server, kein Tracking.

## Selbst bauen

Voraussetzungen: ein aktuelles JDK, das Android-SDK (Plattform 37) und ein Emulator oder Android-Gerät.
Die genaue Liste steht in [AGENTS.md](AGENTS.md#entwicklungsumgebung-zuerst-prüfen-pflicht). Das
Gradle-Projekt folgt in Kürze, danach:

```bash
./gradlew :core:test :app:assembleDebug
```

## Mitmachen

Fehler und Ideen gerne als [Issue](https://github.com/Emanschi/aniworld-android/issues). Entwickelt
wird auf `dev`, Änderungen kommen per Pull Request von einem Feature-Branch nach `dev`. Die Regeln für
Mitwirkende (auch für AI-Agents) stehen in [AGENTS.md](AGENTS.md).

## Haftungsausschluss

Die App hostet, speichert und verbreitet keine Inhalte. Sie ruft ausschließlich öffentlich erreichbare
Seiten von aniworld.to und der dort verlinkten Hoster auf. Keine Verbindung zu aniworld.to, den Hostern
oder Google. Marken gehören ihren jeweiligen Inhabern.

## Lizenz

[GPL-3.0](LICENSE). Hinweise zu verwendeter Software in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
