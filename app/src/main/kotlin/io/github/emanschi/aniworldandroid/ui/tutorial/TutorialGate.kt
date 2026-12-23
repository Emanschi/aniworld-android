package io.github.emanschi.aniworldandroid.ui.tutorial

import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Eine Übung des Tutorials. [revision]: mit welchem Stand sie kam. Alle machen einmal das ganze Tutorial, spätere
 * Updates zeigen nur die seitdem neuen Übungen.
 */
enum class TutorialStep(val revision: Int, val title: String, val task: String, val doneText: String) {
    Favorite(
        1, "Favoriten", "Tippe auf das Herz, um dir die Serie zu merken.",
        "Die Serie steht jetzt in deinen Favoriten. Kommt eine neue Folge heraus, siehst du es am Cover.",
    ),
    Download(
        1, "Offline schauen", "Tippe bei Folge 1 auf den Pfeil, um sie herunterzuladen.",
        "Mit dem Haken läuft die Folge auch ohne Internet.",
    ),
    Refill(
        1, "Automatisch nachladen",
        "Schalte das Nachladen ein. Du findest es sonst im Menü der Serie, oder die App fragt dich beim Laden einer Staffel.",
        "Jetzt liegen immer die nächsten Folgen bereit. Gesehene werden gelöscht, neue im WLAN geladen.",
    ),
    Play(
        1, "Folge starten", "Tippe auf „Abspielen“.",
        "Beim nächsten Mal geht es unter „Weiterschauen“ genau dort weiter, wo du aufgehört hast.",
    ),
    Intro(
        1, "Kein Intro mehr", "Das Intro läuft gerade. Tippe auf den weißen Knopf im Bild.",
        "Passt der Sprung bei einer Serie nicht? Im Player legst du über „Intro festlegen“ eigene Zeiten fest.",
    ),
}

/** Merkt sich, welche Übungen schon gemacht (oder übersprungen) wurden. */
class TutorialGate(private val prefs: SharedPreferences) {
    data class Pending(val steps: List<TutorialStep>, val isFirstTime: Boolean)

    private val _pending = MutableStateFlow(initial())

    /** Was gezeigt werden soll, null = nichts. */
    val pending = _pending.asStateFlow()

    private fun initial(): Pending? {
        val seen = prefs.getInt(KEY_SEEN, 0)
        val steps = TutorialStep.entries.filter { it.revision > seen }
        return if (steps.isEmpty()) null else Pending(steps, isFirstTime = seen == 0)
    }

    /** „Tutorial ansehen“ in den Einstellungen: alles noch einmal. */
    fun replay() { _pending.value = Pending(TutorialStep.entries, isFirstTime = true) }

    fun finish() {
        prefs.edit { putInt(KEY_SEEN, TutorialStep.entries.maxOf { it.revision }) }
        _pending.value = null
    }

    private companion object {
        const val KEY_SEEN = "seenRevision"
    }
}
