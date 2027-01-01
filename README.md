<div align="center">

# AniWorld für Android

**Anime von aniworld.to als native Android-App, mit eigenem Player, Downloads und ohne Account.**

[![Release](https://img.shields.io/github/v/release/Emanschi/aniworld-android?label=Version)](https://github.com/Emanschi/aniworld-android/releases/latest)
![Android 8.0+](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)
![Kotlin](https://img.shields.io/badge/Kotlin-Jetpack%20Compose-7F52FF?logo=kotlin&logoColor=white)
[![Lizenz: GPL-3.0](https://img.shields.io/badge/Lizenz-GPL--3.0-blue)](LICENSE)

</div>

> [!NOTE]
> Inoffizielles Fan-Projekt, nicht mit aniworld.to verbunden. Die App ist die Android-Portierung von
> **[AniWorld für iOS (Emanschi/aniworld-ios)](https://github.com/Emanschi/aniworld-ios)**. Beide
> basieren auf dem Python-Tool [dxmoc/aniworld-cli](https://github.com/dxmoc/aniworld-cli). Danke an die
> Autoren des Originals.

## Installation

1. Die neueste `.apk` unter [Releases](https://github.com/Emanschi/aniworld-android/releases/latest)
   auf dem Handy herunterladen.
2. Die Datei öffnen. Fragt Android nach, die Installation aus dieser Quelle (z. B. Browser oder
   Dateien-App) einmalig erlauben.
3. Updates installierst du genauso über die alte Version. Deine Daten bleiben dabei erhalten. In den
   Einstellungen zeigt die App an, ob es eine neue Version gibt.

Voraussetzung ist Android 8.0 oder neuer. Die App gibt es nicht im Play Store.

> [!IMPORTANT]
> Google verlangt voraussichtlich ab 2027 weltweit, dass sich App-Entwickler registrieren. Für Apps ohne
> Registrierung wie diese musst du die Installation dann einmalig in den Android-Einstellungen freischalten
> („Erweiterter Ablauf“, mit einem Tag Wartezeit). Installierte Versionen laufen weiter.

## Funktionen

- **Entdecken:** Suche, Startseite, Genres und ein Kalender für neue Folgen
- **Player:** Eigener Player (Media3/ExoPlayer) mit Bild im Bild, Intro überspringen, Autoplay und Schlaf-Timer
- **Sprachen und Hoster:** GerDub, GerSub und EngSub; mehrere Hoster mit automatischem Fallback
- **Downloads:** Einzelne Folgen und ganze Staffeln zum Offline-Schauen, auf Wunsch automatisch nachgeladen
- **Chromecast:** Streamen auf den Fernseher, ohne Google-SDK
- **Merken:** Favoriten, Weiterschauen mit Fortschritt, Benachrichtigungen bei neuen Folgen und ein Widget
- **Statistiken:** Streak und Monatsrückblick
- **Ankündigungen:** Hinweise des Entwicklers, z. B. bei Störungen, direkt in der App
- **Sync:** Optional über deinen eigenen Speicher, auch zusammen mit der iOS-App (siehe unten)

**Datenschutz:** Kein Account nötig, keine eigenen Server, kein Tracking.

## Geräte synchronisieren

Die App hat keinen eigenen Server. Favoriten, Verlauf, Fortschritt und Einstellungen gleicht sie über einen
Speicher ab, der dir gehört:

- **WebDAV:** Adresse, Benutzername und App-Passwort deines Online-Speichers eintragen, z. B. Nextcloud. Das
  Passwort liegt verschlüsselt auf dem Handy.
- **Ordner:** ein Ordner auf dem Gerät, den eine andere App abgleicht (z. B. Syncthing), oder ein Cloud-Ordner,
  falls dessen App ihn in der Ordnerauswahl anbietet.
- **Datei:** exportieren und auf dem anderen Gerät importieren. Das geht auch über **Google Drive**, das auf den
  meisten Handys keinen Ordner für andere Apps freigibt.

## Verhältnis zur iOS-App

Die Vorlage für Funktionen und Verhalten ist die
[iOS-App](https://github.com/Emanschi/aniworld-ios). **Neue Funktionen und Bugfixes erscheinen meistens
zuerst dort** und werden danach nach Android übernommen. Ein Android-Update kann deshalb etwas später
kommen.

## Fehler melden

Am einfachsten in der App unter Einstellungen → Fehler melden: Sie öffnet ein
[Issue](https://github.com/Emanschi/aniworld-android/issues) mit App-Version, Gerät und den letzten Schritten.
Du siehst den Bericht vorher und schickst ihn selbst ab. Schreib dazu, wie der Fehler auftritt. Ideen sind dort
auch willkommen. Betrifft ein Fehler auch die iOS-App, gerne zusätzlich dort
[ein Issue anlegen](https://github.com/Emanschi/aniworld-ios/issues).

## Selbst bauen

Voraussetzungen: ein aktuelles JDK, das Android-SDK (Plattform 37) und ein Emulator oder Android-Gerät.
Die genaue Liste steht in [AGENTS.md](AGENTS.md#entwicklungsumgebung-zuerst-prüfen-pflicht).

```bash
./gradlew :core:test :app:assembleDebug
```

## Mitmachen

Entwickelt wird auf `dev`. Änderungen kommen per Pull Request von einem Feature-Branch nach `dev`. Die
Regeln für Mitwirkende (auch für AI-Agents) stehen in [AGENTS.md](AGENTS.md).

## Haftungsausschluss

Die App hostet, speichert und verbreitet keine Inhalte. Sie ruft ausschließlich öffentlich erreichbare
Seiten von aniworld.to und der dort verlinkten Hoster auf. Keine Verbindung zu aniworld.to, den Hostern
oder Google. Marken gehören ihren jeweiligen Inhabern.

## Lizenz

[GPL-3.0](LICENSE). Hinweise zu verwendeter Software in [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
