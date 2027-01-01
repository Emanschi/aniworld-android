# TODO

> Offene Aufgaben müssen laut `AGENTS.md` zuerst vollständig abgearbeitet werden, bevor andere
> Änderungen vorgenommen werden. Jeder Punkt ist ein eigener kleiner Schritt (eigener Feature-Branch,
> PR nach `dev`). Nach jedem Schritt auf das OK des Users warten.

## Phase 0 – Grundlagen

- [x] **0.1 Repo-Gerüst:** Lizenz, Regeln (`AGENTS.md`, `CONTRIBUTING-AGENTS.md`), README, Hinweise,
  `.gitignore`, TODO.
- [x] **0.2 Entwicklungsumgebung:** Android-SDK (Command-Line-Tools nach `~/Android/Sdk`), Plattform 37,
  Emulator mit AVD `Pixel10_API37`. Soll-Stand und Prüfung in `AGENTS.md` („Entwicklungsumgebung“).
  Ob Gradle mit JDK 27 läuft, zeigt 0.3 (sonst JDK 25 LTS).
- [x] **0.3 Gradle-Gerüst:** Wrapper, `gradle/libs.versions.toml`, Module `:core` (Kotlin/JVM) und
  `:app` (Compose, App-ID `io.github.emanschi.aniworldandroid`), leere App mit dunklem Theme, startet
  im Emulator. Leere `patchnotes.json` (Version `0.1.0`) und Lizenztext-Ordner anlegen.
- [x] **0.4 Signatur:** Release-Signatur über lokale `keystore.properties` (nicht im Repo) vorbereitet,
  Vorlage `keystore.properties.example`, Regeln in `AGENTS.md` („Signatur“). Den echten Schlüssel
  erzeugt und sichert der User selbst vor dem ersten Release.
- [x] **0.5 CI:** `.github/workflows/tests.yml` führt `./gradlew :core:test` bei PRs nach `dev`/`main` auf
  `ubuntu-latest` aus (JDK 25, Actions auf Commit-SHAs gepinnt).

## Phase 1 – Kern nach Kotlin (`:core`, Jsoup statt SwiftSoup)

Je Punkt: Code + die passenden Tests und Fixtures aus `Tests/AniworldKitTests` des iOS-Repos.

- [x] **1.1** Modelle und `AniworldService`-Interface (aus `Models.swift`, `AniworldService.swift`).
  Adressen als `String`, Datum als `java.time.LocalDate`, `series(inGenre:)` heißt `seriesInGenre`.
- [x] **1.2** HTTP-Client aus `HTTPClient.swift`: OkHttp-Transport (Cookies über austauschbaren
  `CookieJar`, User-Agent, Timeouts, Status-Prüfung), Drosselung pro Host, Wiederholung bei 429/5xx und
  Netzfehlern, Cloudflare-/Gate-Erkennung. Das dauerhafte `remember_token` kommt mit 2.9.
- [x] **1.3** Suche-Parser (`/api/search/suggest` und altes Array-Format) mit kotlinx.serialization-json
  und jsoup (Entitäten). Das Serialization-Plugin für `@Serializable`-Modelle (Speichern, Schlüssel
  kompatibel zu den iOS-Sync-Dateien, alte Cover-Links verwerfen) kommt mit 2.2.
- [x] **1.4** Startseiten-Parser (`HomeParser`, neues Design `v2-poster`/`v2-listcard`, Rückfall aufs alte
  Design; bei Reitern nur der aktive).
- [x] **1.5** Serien- und Staffelseiten-Parser inkl. `upcoming`/„Demnächst“-Folgen, FSK, Genres
  (`GenreParser.genreRef` vorgezogen) und Umschreiben alter Adressen (`normalizeLegacyUrl`).
- [x] **1.6** Episoden-Parser (Sprachen, Hoster-Links auf `/r?t=…` bzw. alt `/redirect/<id>`). Das Folgen
  der Weiterleitung selbst gehört zur Stream-Auflösung (1.10).
- [x] **1.7** Genre- und Kalender-Parser: Genre-Liste, Genre-Seiten mit letzter Seitennummer, A–Z-Liste,
  Kalender als JSON (`/api/calendar`) und altes HTML. Das Laden und Zusammenführen aller Seiten
  (mit Zwischenspeicher) kommt mit dem Service in 1.10.
- [x] **1.8** Extraktor VOE (JS-Sprung zum Spiegel-Server, Entschleierung des JSON-Blocks).
- [x] **1.9** Extraktor Vidmoly. Die iOS-App hat derzeit nur VOE und Vidmoly; ein weiterer Hoster ist ein neuer Eintrag in der `ExtractorRegistry`.
- [x] **1.10** Stream-Auflösung (Resolver mit Fallback und Stream-Prüfung) und `AniworldClient` als echte
  Umsetzung von `AniworldService` (inkl. Genre-Paging mit Zwischenspeicher).
- [x] **1.11** Statistik-Logik (WatchStats, Tages-Serie, Zusammenführen mehrerer Geräte, JSON im
  iOS-Format) mit Tests.

## Phase 2 – Grundfunktionen der App

- [x] **2.1** Design-System (Farben, Typografie, Cover-Bild mit Coil, Komponenten) und Navigation
  (untere Leiste wie iOS).
- [x] **2.2** Bibliothek und Einstellungen (Speicherung lokal, SharedPreferences/JSON). Dabei die iOS-Tests für
  alte gespeicherte JSON-Daten (`EpisodeRef` ohne `isUpcoming`, `SeriesDetail` ohne `ageRating`) portieren.
- [x] **2.3** Startseite.
- [x] **2.4** Suche und Entdecken (Genre-Filter, A–Z).
- [x] **2.5** Serienseite (Staffeln, Folgen, Sprachwahl, gesehen-Markierung).
- [x] **2.6** Player-Grundgerüst (Media3/ExoPlayer, HLS, Scrubber, Geschwindigkeit, Vollbild).
- [x] **2.7** Player-Extras: Intro/Outro festlegen und überspringen, Autoplay, Doppeltipp-Spulen,
  Wischgesten, Bild-in-Bild, Hintergrundwiedergabe mit Medien-Benachrichtigung.
- [x] **2.8** Favoriten und Weiterschauen mit Fortschritt.
- [x] **2.9** Optionaler Konto-Login (`remember_token`) gegen das Gate auf `/r`.

## Phase 3 – Erweiterte Funktionen

- [x] **3.1** Downloads (Media3-Download im App-Speicher, ganze Staffel bzw. nur ungesehene Folgen, nur im
  WLAN, gesehene automatisch löschen, offline über die Downloads-Ansicht und die Serienseite abspielbar).
- [x] **3.2** Chromecast wie in der iOS-App: eigener CASTV2-Sender ohne Google-SDK, Googles Standard-Player
  oder der eigene Web-Receiver aus dem iOS-Repo (App-ID in den Einstellungen), Stream-Proxy im WLAN.
- [x] **3.3** Statistik-Ansicht, Streak, Monatsrückblick.
- [x] **3.4** Benachrichtigungen bei neuen Folgen (WorkManager) und Streak-Erinnerung.
- [x] **3.5** Widget mit Glance.
- [x] **3.6** Sync über einen per Storage Access Framework gewählten Ordner (z. B. Google Drive);
  Zusammenführen wie im iOS-Repo. Google-Drive-API erst später und nur nach Rückfrage.
- [x] **3.7** Patchnotes-Popup nach Updates, Update-Hinweis über die GitHub-API mit Installation per
  Knopfdruck (APK aus dem GitHub-Release über den System-Installer), „Fehler melden“-Link,
  Lizenzen-Ansicht (Katalog mit allen Einträgen aus `THIRD_PARTY_NOTICES.md`, Texte aus
  `app/src/main/assets/licenses/`).
- [x] **3.8** App-Icon.

## Version 0.2.0 – Stand der iOS-App 0.6.2

Auf Wunsch des Users alles in einem Update (ein Branch, ein PR).

- [x] **4.1** Sicheres Speichern, tägliche Sicherung, Wiederherstellung bei beschädigten Dateien, Backup-Regeln.
- [x] **4.2** Gesehen-Regel nach wirklich geschauter Zeit, nächste Folge staffelübergreifend, „Alles gesehen“.
- [x] **4.3** Sync über WebDAV, Export und Import als Datei (statt der Google-Drive-API).
- [x] **4.4** Einstellungen und Intro-Dauer mit abgleichen.
- [x] **4.5** Player: Angebot der nächsten Folge, Intro-Dauer, Quelle wählen, Qualität und Hinweis bei mobilen Daten.
- [x] **4.6** Downloads: Nachladen, gezieltes Löschen, Hoster-Wechsel, Cover offline.
- [x] **4.7** Chromecast: neu verbinden, Lautstärketasten.
- [x] **4.8** Startseite, Einstellungsseiten, Fehlerbericht, Tutorial, Markierung neuer Folgen.

Bewusst nicht übernommen, weil es nur iOS betrifft: Sideload-Ablauf-Erinnerung und eigener Download-Ordner
(Android behält die Downloads bei Updates).

## Version 0.2.1

- [x] **5.1** Schlaf-Timer wie in der iOS-App 0.7.0 (nach der Folge oder nach fester Zeit, Standard in den Einstellungen).
- [x] **5.2** Ankündigungen aus derselben Quelle wie die iOS-App.
- [x] **5.3** Update-Installation mit Ausweichwegen, falls Android kein Bestätigungsfenster zeigt (gemeldet für ein älteres
  Lenovo-Tablet, Ursache nicht nachgestellt).
