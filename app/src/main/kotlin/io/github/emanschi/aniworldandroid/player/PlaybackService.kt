package io.github.emanschi.aniworldandroid.player

import android.content.Context
import android.content.Intent
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * Hält die Wiedergabe am Leben, wenn der Player im Hintergrund läuft (Bildschirm aus, andere App), und
 * zeigt dafür die Medien-Benachrichtigung. Die [MediaSession] gehört dem [PlayerViewModel].
 */
class PlaybackService : MediaSessionService() {
    override fun onCreate() {
        super.onCreate()
        instance = this
        current?.let { addSession(it) }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = current

    /** App aus der Übersicht gewischt: Wiedergabe beenden. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        pauseAllPlayersAndStopSelf()
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    companion object {
        private var instance: PlaybackService? = null
        private var current: MediaSession? = null

        fun attach(context: Context, session: MediaSession) {
            current = session
            val running = instance
            if (running != null) running.addSession(session)
            else context.startService(Intent(context, PlaybackService::class.java))
        }

        fun detach(session: MediaSession) {
            if (current !== session) return
            current = null
            instance?.let {
                it.removeSession(session)
                it.stopSelf()
            }
        }
    }
}
