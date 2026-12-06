# Lizenzen & Drittanbieter-Hinweise

## AniWorld für Android

Copyright © 2026 Emanschi und Mitwirkende

Dieses Programm ist freie Software: Es darf unter den Bedingungen der GNU General Public License,
Version 3 oder (nach Wahl) jeder späteren Version, weitergegeben und/oder verändert werden.
Es wird OHNE JEDE GEWÄHRLEISTUNG bereitgestellt. Vollständiger Text: [LICENSE](LICENSE).

## Verwendete Software und übernommener Code

| Komponente | Verwendung | Copyright | Lizenz | Lizenztext in der App |
|---|---|---|---|---|
| [aniworld-cli](https://github.com/dxmoc/aniworld-cli) | Ursprüngliche Vorlage für Suche, Seiten-Parser, VOE/Vidmoly-Extraktoren, Resolver | © dxmoc | GPL-3.0-or-later | folgt (`app/src/main/assets/licenses/GPL-3.0.txt`) |
| [aniworld-ios](https://github.com/Emanschi/aniworld-ios) | Vorlage für Funktionen, Texte, Kern-Logik und App-Icon (`scripts/make_icon.py`, hier als Vektorgrafik nachgebaut); Test-Fixtures | © Emanschi und Mitwirkende | GPL-3.0-or-later | folgt (`app/src/main/assets/licenses/GPL-3.0.txt`) |

| [Kotlin-Standardbibliothek](https://github.com/JetBrains/kotlin) 2.5.x | Laufzeitbibliothek der Sprache Kotlin | © JetBrains s.r.o. und Kotlin-Mitwirkende | Apache-2.0 | `app/src/main/assets/licenses/Apache-2.0.txt` |
| [AndroidX Core, Activity, Lifecycle, Navigation](https://developer.android.com/jetpack/androidx) | Android-Grundbausteine (`core-ktx`, `activity-compose`), Lebenszyklus/ViewModel, Navigation | © The Android Open Source Project | Apache-2.0 | `app/src/main/assets/licenses/Apache-2.0.txt` |
| [Jetpack Compose](https://developer.android.com/compose) (BOM 2026.12.00, Material 3) | Oberfläche | © The Android Open Source Project | Apache-2.0 | `app/src/main/assets/licenses/Apache-2.0.txt` |
| [Material Icons](https://fonts.google.com/icons) (`material-icons-extended` 1.7.x) | Symbole der Oberfläche | © Google LLC | Apache-2.0 | `app/src/main/assets/licenses/Apache-2.0.txt` |
| [Coil](https://github.com/coil-kt/coil) 3.6.x | Cover laden und zwischenspeichern | © Coil Contributors | Apache-2.0 | `app/src/main/assets/licenses/Apache-2.0.txt` |
| [AndroidX Media3](https://github.com/androidx/media) 1.11.x | Video-Wiedergabe, Medien-Benachrichtigung und Downloads (`media3-exoplayer`, `-exoplayer-hls`, `-ui`, `-session`; `-database`/`-datasource` als Abhängigkeit) | © The Android Open Source Project | Apache-2.0 | `app/src/main/assets/licenses/Apache-2.0.txt` |
| [AndroidX WorkManager](https://developer.android.com/jetpack/androidx/releases/work) 2.12.x | Hintergrund-Prüfung auf neue Folgen und Updates, Streak-Erinnerungen (`work-runtime-ktx`; `androidx.room`/`sqlite` als Abhängigkeit) | © The Android Open Source Project | Apache-2.0 | `app/src/main/assets/licenses/Apache-2.0.txt` |
| [Guava](https://github.com/google/guava) 33.x | Hilfsbibliothek, als Abhängigkeit von Media3 und WorkManager eingebunden (`guava`, `failureaccess`, `listenablefuture`) | © The Guava Authors | Apache-2.0 | `app/src/main/assets/licenses/Apache-2.0.txt` |
| [AndroidX Glance](https://developer.android.com/jetpack/androidx/releases/glance) 1.2.x | Widgets auf dem Startbildschirm (`glance-appwidget`; `glance`, `core-remoteviews`, `datastore` als Abhängigkeit) | © The Android Open Source Project | Apache-2.0 | `app/src/main/assets/licenses/Apache-2.0.txt` |
| [Protocol Buffers](https://github.com/protocolbuffers/protobuf) | Von Glance intern genutzt (`glance-appwidget-external-protobuf`) | © 2008 Google Inc. | BSD-3-Clause | `app/src/main/assets/licenses/Protobuf.txt` |
| [OkHttp](https://github.com/square/okhttp) 5.5.x | HTTP-Client des Kerns | © Square, Inc. | Apache-2.0 | `app/src/main/assets/licenses/Apache-2.0.txt` |
| [Okio](https://github.com/square/okio) 3.x | Ein-/Ausgabe für OkHttp | © Square, Inc. | Apache-2.0 | `app/src/main/assets/licenses/Apache-2.0.txt` |
| [Public Suffix List](https://publicsuffix.org) (in OkHttp enthalten) | Domain-Prüfung für Cookies | © Mozilla Foundation und Mitwirkende | MPL-2.0 | `app/src/main/assets/licenses/MPL-2.0.txt` |
| [kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines) 1.11.x | Nebenläufigkeit (Warten, Abbrechen) | © JetBrains s.r.o. und Mitwirkende | Apache-2.0 | `app/src/main/assets/licenses/Apache-2.0.txt` |
| [kotlinx.serialization](https://github.com/Kotlin/kotlinx.serialization) 1.13.x | JSON lesen (Suche) | © JetBrains s.r.o. und Mitwirkende | Apache-2.0 | `app/src/main/assets/licenses/Apache-2.0.txt` |
| [jsoup](https://jsoup.org) 1.24.x | HTML lesen und Zeichen entschlüsseln | © 2009–2026 Jonathan Hedley | MIT | `app/src/main/assets/licenses/jsoup.txt` |
| [JetBrains Java Annotations](https://github.com/JetBrains/java-annotations) | Annotationen (über OkHttp) | © JetBrains s.r.o. | Apache-2.0 | `app/src/main/assets/licenses/Apache-2.0.txt` |

Nur zum Bauen bzw. Testen, nicht Teil der App: [Gradle](https://gradle.org) inkl. Wrapper (Apache-2.0),
Android Gradle Plugin (Apache-2.0), [JUnit](https://junit.org) 6 (EPL-2.0), kotlinx-coroutines-test und
OkHttp MockWebServer (Apache-2.0).

Weitere Einträge kommen mit der jeweiligen Abhängigkeit dazu.

In der App werden diese Hinweise unter **Einstellungen → Info → Lizenzen & rechtliche Hinweise**
einsehbar sein.

## Haftungsausschluss

Die App hostet, speichert und verbreitet keine Inhalte. Sie ruft ausschließlich öffentlich
erreichbare Seiten von aniworld.to und der dort verlinkten Hoster auf. Keine Verbindung zu
aniworld.to, den Hostern oder Google. Marken gehören ihren jeweiligen Inhabern.
