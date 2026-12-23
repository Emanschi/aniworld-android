package io.github.emanschi.aniworldandroid.core.player

import io.github.emanschi.aniworldandroid.core.SkipInterval
import io.github.emanschi.aniworldandroid.core.SkipTime
import io.github.emanschi.aniworldandroid.core.SkipType
import io.github.emanschi.aniworldandroid.core.library.CustomSkip

/** Sprungzeiten für Intro/Outro (Gegenstück zur Logik in `PlayerViewModel` unter iOS). */
object SkipLogic {
    const val CUSTOM_INTRO_ID = "custom-op"
    const val CUSTOM_OUTRO_ID = "custom-ed"

    /**
     * Eigene Zeiten ersetzen die mitgelieferten derselben Art; Ergebnis nach Anfang sortiert. Der Player nutzt nur
     * die Intros; am Ende bietet er stattdessen die nächste Folge an.
     */
    fun merge(database: List<SkipTime>, custom: CustomSkip?, duration: Double): List<SkipTime> {
        val result = database.toMutableList()
        if (custom != null) {
            if (custom.hasIntro) {
                result.removeAll { it.skipType.isOpening }
                result += SkipTime(CUSTOM_INTRO_ID, SkipType.Op, SkipInterval(custom.introStart!!, custom.introEnd!!), duration)
            }
            if (custom.hasOutro) {
                result.removeAll { it.skipType.isEnding }
                result += SkipTime(CUSTOM_OUTRO_ID, SkipType.Ed, SkipInterval(custom.outroStart!!, custom.outroEnd!!), duration)
            }
        }
        return result.sortedBy { it.interval.startTime }
    }

    /** Der Abschnitt, in dem `position` gerade liegt. */
    fun active(times: List<SkipTime>, position: Double): SkipTime? =
        times.firstOrNull { position >= it.interval.startTime && position < it.interval.endTime }

    /** Deutscher Fehlertext für den Editor, null wenn gespeichert werden kann. */
    fun validate(introStart: Double?, introEnd: Double?, outroStart: Double?, outroEnd: Double?, duration: Double): String? {
        val introTouched = introStart != null || introEnd != null
        val outroTouched = outroStart != null || outroEnd != null
        if (!introTouched && !outroTouched) return "Lege Intro oder Outro (Anfang und Ende) fest."
        if (introTouched) {
            if (introStart == null || introEnd == null) return "Intro: Anfang und Ende werden benötigt."
            if (introEnd <= introStart) return "Intro: Das Ende muss nach dem Anfang liegen."
            if (duration > 0 && introEnd > duration) return "Intro: Das Ende liegt hinter der Folgenlänge."
        }
        if (outroTouched) {
            if (outroStart == null || outroEnd == null) return "Outro: Anfang und Ende werden benötigt."
            if (outroEnd <= outroStart) return "Outro: Das Ende muss nach dem Anfang liegen."
            if (duration > 0 && outroEnd > duration) return "Outro: Das Ende liegt hinter der Folgenlänge."
        }
        return null
    }
}
