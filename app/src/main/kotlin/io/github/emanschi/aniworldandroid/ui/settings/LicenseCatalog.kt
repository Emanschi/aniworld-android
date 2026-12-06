package io.github.emanschi.aniworldandroid.ui.settings

import android.content.Context

/** Ein Bestandteil, dessen Lizenz einen Hinweis in der App verlangt. Mit `THIRD_PARTY_NOTICES.md` abgleichen. */
data class LicenseItem(
    val name: String,
    val role: String,
    val copyright: String,
    val license: String,
    val url: String,
    /** Lizenztext in `assets/licenses/<textAsset>.txt`. */
    val textAsset: String,
)

/** Inhalt der Ansicht „Lizenzen & rechtliche Hinweise“ (Gegenstück zu `LicenseCatalog` unter iOS). */
object LicenseCatalog {
    const val SOURCE_URL = "https://github.com/Emanschi/aniworld-android"

    private const val AOSP = "Copyright © The Android Open Source Project"
    private const val APACHE = "Apache License 2.0"
    private const val GPL = "GNU General Public License v3.0 oder später"

    val items: List<LicenseItem> = listOf(
        LicenseItem("AniWorld für Android", "Diese App", "Copyright © 2026 Emanschi und Mitwirkende", GPL, SOURCE_URL, "GPL-3.0"),
        LicenseItem(
            "aniworld-cli", "Ursprüngliche Vorlage für Suche, Seiten-Parser, Hoster-Extraktoren und Resolver",
            "Copyright © dxmoc", GPL, "https://github.com/dxmoc/aniworld-cli", "GPL-3.0",
        ),
        LicenseItem(
            "aniworld-ios", "Vorlage für Funktionen, Texte, Kern-Logik und App-Icon; Testdaten",
            "Copyright © Emanschi und Mitwirkende", GPL, "https://github.com/Emanschi/aniworld-ios", "GPL-3.0",
        ),
        LicenseItem("jsoup", "HTML lesen", "Copyright © 2009–2026 Jonathan Hedley", "MIT License", "https://jsoup.org", "jsoup"),
        LicenseItem("OkHttp und Okio", "Netzwerk", "Copyright © Square, Inc.", APACHE, "https://square.github.io/okhttp/", "Apache-2.0"),
        LicenseItem(
            "Public Suffix List", "Domain-Prüfung für Cookies (in OkHttp enthalten)",
            "Copyright © Mozilla Foundation und Mitwirkende", "Mozilla Public License 2.0", "https://publicsuffix.org", "MPL-2.0",
        ),
        LicenseItem(
            "Kotlin, kotlinx.coroutines, kotlinx.serialization", "Sprache, Nebenläufigkeit, JSON",
            "Copyright © JetBrains s.r.o. und Mitwirkende", APACHE, "https://kotlinlang.org", "Apache-2.0",
        ),
        LicenseItem(
            "AndroidX und Jetpack Compose", "Oberfläche, Navigation, Lebenszyklus",
            AOSP, APACHE, "https://developer.android.com/jetpack/androidx", "Apache-2.0",
        ),
        LicenseItem(
            "Material Icons", "Symbole der Oberfläche", "Copyright © Google LLC", APACHE,
            "https://fonts.google.com/icons", "Apache-2.0",
        ),
        LicenseItem("Coil", "Cover laden und zwischenspeichern", "Copyright © Coil Contributors", APACHE, "https://coil-kt.github.io/coil/", "Apache-2.0"),
        LicenseItem(
            "AndroidX Media3 (ExoPlayer)", "Video-Wiedergabe (HLS), Player-Oberfläche, Medien-Benachrichtigung, Downloads",
            AOSP, APACHE, "https://developer.android.com/media/media3", "Apache-2.0",
        ),
        LicenseItem(
            "AndroidX WorkManager", "Hintergrund-Prüfung auf neue Folgen und Updates, Streak-Erinnerungen",
            AOSP, APACHE, "https://developer.android.com/jetpack/androidx/releases/work", "Apache-2.0",
        ),
        LicenseItem(
            "Guava", "Hilfsbibliothek von Media3 und WorkManager (als Abhängigkeit eingebunden)",
            "Copyright © The Guava Authors", APACHE, "https://github.com/google/guava", "Apache-2.0",
        ),
        LicenseItem(
            "AndroidX Glance", "Widgets auf dem Startbildschirm (mit DataStore als Abhängigkeit)",
            AOSP, APACHE, "https://developer.android.com/jetpack/androidx/releases/glance", "Apache-2.0",
        ),
        LicenseItem(
            "Protocol Buffers", "Von Glance intern genutzt (glance-appwidget-external-protobuf)",
            "Copyright © 2008 Google Inc.", "BSD 3-Clause License", "https://github.com/protocolbuffers/protobuf", "Protobuf",
        ),
    )

    fun text(context: Context, item: LicenseItem): String? =
        runCatching { context.assets.open("licenses/${item.textAsset}.txt").bufferedReader().use { it.readText() } }.getOrNull()
}
