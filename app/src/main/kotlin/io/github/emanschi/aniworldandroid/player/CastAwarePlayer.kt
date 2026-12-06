package io.github.emanschi.aniworldandroid.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import io.github.emanschi.aniworldandroid.cast.CastUiState

/**
 * Player für die Media-Session (Benachrichtigung, Sperrbildschirm): Beim Casten meldet er den Zustand
 * des Fernsehers statt des pausierten lokalen Players und schickt Play/Pause/Spulen an den Fernseher.
 */
@OptIn(UnstableApi::class)
class CastAwarePlayer(
    player: Player,
    private val castState: () -> CastUiState,
    private val onPlay: () -> Unit,
    private val onPause: () -> Unit,
    private val onSeek: (Double) -> Unit,
) : ForwardingPlayer(player) {

    private val listeners = mutableMapOf<Player.Listener, Player.Listener>()
    private var lastPlaying = false
    private var lastBuffering = false
    private var lastActive = false
    private var lastDuration: Double? = null
    private var lastPosition = 0.0
    private var lastPositionAt = 0L

    private val casting get() = castState().isActive

    /** Während des Castens kommen Wiedergabe-Ereignisse des lokalen Players nicht durch. */
    private inner class Filter(private val target: Player.Listener) : Player.Listener by target {
        override fun onIsPlayingChanged(isPlaying: Boolean) { if (!casting) target.onIsPlayingChanged(isPlaying) }
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (!casting) target.onPlayWhenReadyChanged(playWhenReady, reason)
        }
        override fun onPlaybackStateChanged(playbackState: Int) { if (!casting) target.onPlaybackStateChanged(playbackState) }
        override fun onEvents(player: Player, events: Player.Events) { target.onEvents(this@CastAwarePlayer, events) }
    }

    override fun addListener(listener: Player.Listener) {
        val wrapped = Filter(listener)
        listeners[listener] = wrapped
        super.addListener(wrapped)
    }

    override fun removeListener(listener: Player.Listener) {
        listeners.remove(listener)?.let { super.removeListener(it) }
    }

    /** Vom ViewModel bei jedem Cast-Status aufgerufen: Änderungen an die Session melden. */
    fun castStateChanged() {
        val c = castState()
        val active = c.isActive
        val playing = active && c.phase == CastUiState.Phase.Active && !c.isPaused && !c.isBuffering
        val buffering = active && c.isBuffering
        val now = System.currentTimeMillis()
        val expected = lastPosition + if (lastPlaying) (now - lastPositionAt) / 1000.0 else 0.0
        val jumped = active && kotlin.math.abs(c.position - expected) > 3.0
        val changedActive = active != lastActive
        val changed = changedActive || playing != lastPlaying || buffering != lastBuffering || c.duration != lastDuration
        lastActive = active
        lastPlaying = playing
        lastBuffering = buffering
        lastDuration = c.duration
        lastPosition = c.position
        lastPositionAt = now
        if (!changed && !jumped) return
        // Ende des Castens: den echten Zustand des lokalen Players melden.
        val isPlayingNow = if (active) playing else isPlaying
        val events = mutableListOf<Int>()
        for (l in listeners.keys.toList()) {
            if (changed) {
                l.onPlaybackStateChanged(playbackState)
                l.onPlayWhenReadyChanged(playWhenReady, Player.PLAY_WHEN_READY_CHANGE_REASON_REMOTE)
                l.onIsPlayingChanged(isPlayingNow)
            }
            if (jumped || changed) {
                val pos = Player.PositionInfo(null, currentMediaItemIndex, currentMediaItem, null, 0, currentPosition, currentPosition, C.INDEX_UNSET, C.INDEX_UNSET)
                l.onPositionDiscontinuity(pos, pos, Player.DISCONTINUITY_REASON_SEEK)
            }
        }
        if (changed) events += listOf(Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_IS_PLAYING_CHANGED)
        events += Player.EVENT_POSITION_DISCONTINUITY
        val flags = androidx.media3.common.FlagSet.Builder().addAll(*events.toIntArray()).build()
        for (l in listeners.keys.toList()) l.onEvents(this, Player.Events(flags))
    }

    override fun isPlaying(): Boolean {
        val c = castState()
        if (!c.isActive) return super.isPlaying()
        return c.phase == CastUiState.Phase.Active && !c.isPaused && !c.isBuffering
    }

    override fun getPlayWhenReady(): Boolean {
        val c = castState()
        return if (c.isActive) !c.isPaused else super.getPlayWhenReady()
    }

    override fun getPlaybackState(): Int {
        val c = castState()
        if (!c.isActive) return super.getPlaybackState()
        return if (c.isBuffering || c.phase == CastUiState.Phase.Connecting) Player.STATE_BUFFERING else Player.STATE_READY
    }

    override fun getCurrentPosition(): Long =
        castState().takeIf { it.isActive }?.let { (it.position * 1000).toLong() } ?: super.getCurrentPosition()

    override fun getContentPosition(): Long = currentPosition

    override fun getBufferedPosition(): Long = if (casting) currentPosition else super.getBufferedPosition()

    override fun getDuration(): Long {
        val c = castState()
        if (c.isActive) c.duration?.let { return (it * 1000).toLong() }
        return super.getDuration()
    }

    override fun getContentDuration(): Long = duration

    override fun play() = if (casting) onPlay() else super.play()

    override fun pause() = if (casting) onPause() else super.pause()

    override fun setPlayWhenReady(playWhenReady: Boolean) {
        if (casting) { if (playWhenReady) onPlay() else onPause() } else super.setPlayWhenReady(playWhenReady)
    }

    override fun seekTo(positionMs: Long) = if (casting) onSeek(positionMs / 1000.0) else super.seekTo(positionMs)

    override fun seekTo(mediaItemIndex: Int, positionMs: Long) =
        if (casting) onSeek(positionMs / 1000.0) else super.seekTo(mediaItemIndex, positionMs)

    override fun seekBack() = if (casting) onSeek(currentPosition / 1000.0 - 10) else super.seekBack()

    override fun seekForward() = if (casting) onSeek(currentPosition / 1000.0 + 10) else super.seekForward()
}
