# Regeln für AI-Agents

Diese Regeln gelten für alle Agents (Claude Code, Subagents, andere AI-Tools), die in diesem Repo arbeiten.
Sie kommen vom Repo-Owner (Emanschi) und haben Vorrang vor eigenen Annahmen.

## Öffentliches Repo & private Daten

- Das Repo ist **öffentlich**. Nichts committen, was private Daten enthält: keine privaten E-Mail-Adressen,
  keine absoluten lokalen Pfade (`/home/<name>/…`), keine Rechnernamen, Tokens, Cookies oder Zugangsdaten.
- Nie committen: `local.properties`, Signaturschlüssel (`*.jks`, `*.keystore`), `keystore.properties`,
  `google-services.json`, Build-Ausgaben, IDE- und Agent-Ordner (`.claude/` usw.). Die `.gitignore`
  deckt das ab; vor jedem Commit `git status` prüfen und keine ignorierten Dateien erzwingen (`git add -f`).
- Lokale Notizen, die nicht ins Repo sollen, gehören in `.git/info/exclude`, nicht in die `.gitignore`.
- Test-Fixtures (gespeichertes HTML) vor dem Einchecken auf Cookies, Tokens und Konto-Daten prüfen.

## Git & Push

- Gearbeitet wird auf einem eigenen Feature-Branch, der von `dev` abzweigt, benannt nach Person und
  Thema: `emanschi/<thema>` bzw. `axsel/<thema>` (z. B. `emanschi/serien-parser`). Ein Branch pro
  Aufgabe, kurzlebig halten.
- Nicht direkt auf `dev` oder `main` committen. Feature-Branches kommen per Pull Request nach `dev`;
  vor dem PR `dev` in den Branch mergen und Konflikte dort lösen.
- Fremde Feature-Branches (vom jeweils anderen) nicht ändern, rebasen oder mergen, außer der User sagt es.
- Commits nur **lokal**. Vor jedem `git push` (egal welcher Branch) dem User Bescheid sagen und
  **auf seine ausdrückliche Bestätigung warten**. Eine frühere Freigabe gilt nicht für spätere Pushes.
- Push nur per SSH (`git@github.com:Emanschi/aniworld-android.git`).
- **Mergen und Branches löschen:** Ein Agent darf Pull Requests (z. B. mit `gh pr merge`) mergen und
  bereits gemergte Feature-Branches (lokal und auf GitHub) löschen, aber **jedes Mal erst nach
  ausdrücklicher Bestätigung des Users** für genau diese Aktion. Fremde Branches nur, wenn der User es
  sagt. Merges nach `main` zusätzlich nur laut „Release“ unten.
- Keine Force-Pushes, kein Löschen von Tags oder ungemergten Branches, keine Release-Tags (`v*`) ohne
  Freigabe.
- Commits und Tags nur mit der GitHub-noreply-Adresse der jeweiligen Person, nie mit einer privaten
  E-Mail (`git config user.email` vor dem ersten Commit prüfen): Emanschi
  `176057845+Emanschi@users.noreply.github.com`, Axsel1 `274859569+Axsel1-eins@users.noreply.github.com`.
- `main` enthält den Code des neuesten Releases und wird nur per Merge von `dev` aktualisiert, nachdem
  der User zugestimmt hat. `dev` ist der Entwicklungsstand.

## Build & CI

- **Keine kostenpflichtige Pipeline.** APKs werden **lokal** mit Gradle gebaut und im Emulator oder auf
  dem Gerät getestet. Release-APKs baut der User lokal, signiert sie mit seinem eigenen Schlüssel und
  lädt sie selbst hoch.
- Erlaubt ist höchstens ein GitHub-Actions-Workflow, der Unit-Tests auf `ubuntu-latest` ausführt:
  `.github/workflows/tests.yml` (`:core:test` bei PRs nach `dev`/`main`, Actions auf Commit-SHAs gepinnt).
  Kein macOS-Runner, keine Release- oder APK-Builds in der CI, keine Secrets in der CI.
- **Workflows (`.github/workflows/**`) und Release-Skripte (`scripts/**`) dürfen nur nach vorheriger
  Rückfrage beim User angelegt oder geändert werden.** Das gilt auch für scheinbar kleine Änderungen
  (Trigger, Runner, Action-Versionen, Caching).
- Vor einem Commit mit Code mindestens `./gradlew :core:test` (Kern) bzw. die betroffenen Tests und
  einen Build der App (`./gradlew :app:assembleDebug`) lokal ausführen.

## Release (nur nach Freigabe durch den User)

1. Alles für das Release ist per PR auf `dev`; der oberste Eintrag in
   `app/src/main/assets/patchnotes.json` hat die neue Version.
2. `versionName` und `versionCode` in `app/build.gradle.kts` erhöhen (per PR nach `dev`).
3. `dev` nach `main` mergen.
4. Auf `main` den Tag `vX.Y.Z` setzen und (nach Freigabe) pushen.
5. Der User baut die signierte Release-APK lokal (`./gradlew :app:assembleRelease` →
   `app/build/outputs/apk/release/app-release.apk`) und erstellt das GitHub-Release mit den Patchnotes.
   Tags nicht löschen oder verschieben; Fehler per PR beheben und eine neue Patch-Version taggen.

### Signatur

- Signiert wird mit dem Release-Schlüssel des Users. Gradle liest ihn aus der lokalen
  `keystore.properties` im Repo-Ordner (Vorlage: `keystore.properties.example`). Fehlt die Datei, entsteht
  nur `app-release-unsigned.apk`.
- Keystore, Passwörter und `keystore.properties` kommen nie ins Repo, nie in die CI und nie in Chat,
  Logs oder Commit-Messages. Agents erzeugen, lesen oder ändern den echten Schlüssel nicht.
- Alle Releases müssen mit demselben Schlüssel signiert sein, sonst lassen sich Updates nicht über die
  installierte App installieren. Der Schlüssel muss deshalb gesichert sein (z. B. in einem
  Passwort-Manager).

## Lizenzen & Pflichtangaben (immer!)

- Jede neue Abhängigkeit (Gradle-Library), jeder übernommene oder portierte fremde Code, jede
  Schriftart, jedes Bild/Icon oder sonstige Asset von Dritten braucht **im selben Commit**:
  1. einen Eintrag im Lizenz-Katalog der App (Lizenzen-Ansicht in den Einstellungen; Name, Verwendung,
     Copyright, Lizenz, URL),
  2. den vollständigen Lizenztext in `app/src/main/assets/licenses/<Name>.txt`, wenn die Lizenz die
     Weitergabe des Textes verlangt (z. B. MIT, BSD, Apache-2.0 inkl. NOTICE, GPL),
  3. eine Zeile in `THIRD_PARTY_NOTICES.md`.
- Vorher prüfen, ob die Lizenz mit GPL-3.0 vereinbar ist. Bei Unklarheit oder unbekannter Lizenz:
  nicht einbauen, sondern den User fragen. Proprietäre SDKs (z. B. Google Play Services / Cast SDK)
  vorher mit dem User klären und als solche kennzeichnen.
- Wird etwas entfernt oder die Version gewechselt, Einträge und Copyright-Jahre mit anpassen.
- Die GPL-Hinweise der App (Copyright, Gewährleistungsausschluss, Link zum Quellcode) und der
  Haftungsausschluss in der Lizenzen-Ansicht bleiben immer erhalten.

## Patchnotes (immer!)

- Jede für Nutzer sichtbare Änderung (neue Funktion, Bugfix, geändertes Verhalten) bekommt **im selben
  Commit** einen kurzen Eintrag auf Deutsch in `app/src/main/assets/patchnotes.json`, im obersten Eintrag
  (aktuelle bzw. nächste Version). Gibt es für die nächste Version noch keinen Eintrag, oben einen neuen
  anlegen.
- Kurz und verständlich für Nutzer schreiben (ein Satz pro Punkt), keine Dateinamen oder Interna.
- Rein interne Änderungen (Refactoring, Doku, Tests) brauchen keinen Eintrag.
- Die App zeigt diese Notizen nach jedem Update einmal beim ersten Start als Popup an.
- Solange es noch kein erstes Release gibt, sammeln sich alle Punkte im Eintrag für `0.1.0`.

## Projekt

- Android-Version der iOS-App [Emanschi/aniworld-ios](https://github.com/Emanschi/aniworld-ios),
  beide sind Ports von [dxmoc/aniworld-cli](https://github.com/dxmoc/aniworld-cli). Lizenz GPL-3.0.
- Kotlin + Jetpack Compose, dunkles Design, App-Texte auf Deutsch. App-ID und Basis-Package:
  `io.github.emanschi.aniworldandroid`.
- Das iOS-Repo ist die Vorlage für Funktionen, Verhalten, Texte und Scraper-Logik. Es wird nur gelesen,
  dort nichts ändern (keine Commits, kein Branch-Wechsel, kein Push). Maßgeblich ist der Branch `dev`.
- Favoriten, Weiterschauen-Verlauf und Fortschritt werden lokal gespeichert; Sync über einen per
  Storage Access Framework gewählten Ordner. Die Google-Drive-API mit Google-Login nur nach Rückfrage.
- Verteilung als signierte APK über GitHub-Releases (Sideloading), kein Play Store.
- Aufbau, Zuständigkeiten und feste Schnittstellen stehen in
  [CONTRIBUTING-AGENTS.md](CONTRIBUTING-AGENTS.md).

## Arbeitsweise

- **TODO zuerst (Pflicht):** Solange in [TODO.md](TODO.md) offene Punkte stehen, müssen zuerst alle
  TODO-Punkte vollständig abgearbeitet werden, bevor andere Änderungen gemacht werden.
- **Gemeinsames `TODO.md` auf `dev` (Pflicht):** Das aktuelle [TODO.md](TODO.md) wird auf `dev` geführt.
  Neue Ideen und offene Aufgaben kommen per Feature-Branch und PR ins `TODO.md` auf `dev`. Vor der Arbeit
  immer den aktuellen Stand von `dev` holen. Auf `main` landet es erst mit dem nächsten Release-Merge.
- **Kleine Schritte (Pflicht):** Die Portierung läuft in kleinen, abgeschlossenen Einzelschritten (z. B.
  ein Parser samt Tests, ein Screen). Nach jedem Schritt stoppen und auf das OK des Users warten, damit
  nicht unbemerkt viel Nutzungskontingent verbraucht wird. Keine großen Subagent-Verteilungen ohne
  ausdrückliche Bitte; Dateien gezielt statt komplett lesen.
- **Desktop-Benachrichtigung bei Regeländerungen (Pflicht):** Sobald ein Agent Regeln in `AGENTS.md`
  (oder vergleichbare Agenten-Regeln) selbst ändert/ergänzt **oder bemerkt**, dass sich Regeln seit dem
  letzten Stand geändert haben (z. B. nach `git pull`/`fetch` oder beim Session-Start), muss er den
  jeweiligen User nicht nur im Chat, sondern zusätzlich per Desktop-Benachrichtigung (z. B. `notify-send`)
  informieren.
- Bei Shells mit Start-Banner (z. B. fastfetch) das Banner in Ausgaben ignorieren.

## Entwicklungsumgebung (zuerst prüfen, Pflicht)

Bevor ein Agent Code schreibt, baut oder testet, prüft er auf dem jeweiligen Rechner, ob die Umgebung
unten vollständig ist. Fehlt etwas, wird es **zuerst** installiert, erst danach wird entwickelt.
Installationen, Downloads und Änderungen an Shell-Dateien (z. B. `~/.bashrc`) nur nach Rückfrage beim
User; Lizenzen/Bedingungen bestätigt der User selbst. Wird eine Version hier geändert (z. B. neues
`compileSdk`), die Liste im selben Commit anpassen.

| Teil | Soll-Stand | Prüfen |
|---|---|---|
| JDK | System-OpenJDK (aktuell 27, Gradle 9.9 + AGP 9.5 laufen damit). Nur falls Gradle, AGP oder Kotlin damit nicht laufen: zusätzlich die neueste LTS (`jdk25-openjdk` unter Arch) und Gradle per `org.gradle.java.home` in der **lokalen** `~/.gradle/gradle.properties` darauf zeigen lassen (nie im Repo). | `java -version` |
| Android-SDK | `~/Android/Sdk`, Command-Line-Tools von Google (`commandlinetools-linux_latest.zip` von `dl.google.com`) entpackt nach `~/Android/Sdk/cmdline-tools/latest`. Keine AUR-Pakete. | `ls ~/Android/Sdk` |
| SDK-Pakete | `platform-tools`, `build-tools;37.0.0`, `platforms;android-37.2` (= `compileSdk` 37.2; Gradle installiert fehlende Plattformen selbst nach) | `sdkmanager --list_installed` |
| Emulator | `emulator`, `system-images;android-37.0;google_apis;x86_64`, AVD `Pixel10_API37` (Profil `pixel_10`). Braucht KVM (`/dev/kvm` für den User les- und schreibbar). | `emulator -list-avds` |
| Umgebungsvariablen | `ANDROID_HOME=$HOME/Android/Sdk`; `PATH` um `cmdline-tools/latest/bin`, `platform-tools`, `emulator` erweitert. Alternativ `sdk.dir` in `local.properties` (gitignored). | `echo $ANDROID_HOME`, `adb version` |
| Gerät | Emulator oder Handy mit USB-Debugging | `adb devices` |

Hinweise:
- `sdkmanager` ist inzwischen ein Wrapper der neuen „Android CLI“ (`android sdk`); `--licenses` ist
  nicht mehr nötig. Paketnamen in `--list` erscheinen mit `/`, bei der Installation gehen `;`.
- Der Emulator speichert beim Beenden einen Quickboot-Snapshot (`default_boot`). Für einen frischen
  Start ohne Snapshot: `emulator -avd Pixel10_API37 -no-snapshot-load -no-snapshot-save`.
