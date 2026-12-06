package io.github.emanschi.aniworldandroid.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import io.github.emanschi.aniworldandroid.core.AniworldException
import io.github.emanschi.aniworldandroid.core.AniworldService
import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.HosterLink
import io.github.emanschi.aniworldandroid.core.ResolvedStream
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.StreamLanguage
import io.github.emanschi.aniworldandroid.data.LibraryRepository
import io.github.emanschi.aniworldandroid.data.SettingsRepository
import io.github.emanschi.aniworldandroid.ui.components.ErrorInfo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Was der Player-Bildschirm anzeigt. */
data class PlayerUiState(
    val series: SeriesSummary,
    val episode: EpisodeRef,
    val seasonEpisodes: List<EpisodeRef>,
    /** Ladehinweis („Lade Hoster…“), null sobald das Video bereit ist. */
    val loading: String? = "Lade Hoster…",
    val error: String? = null,
    val position: Double = 0.0,
    val duration: Double = 0.0,
    val buffered: Double = 0.0,
    val isPlaying: Boolean = false,
    val isBuffering: Boolean = false,
    val rate: Float = 1f,
    val zoomed: Boolean = false,
    val isScrubbing: Boolean = false,
    val languages: List<StreamLanguage> = emptyList(),
    val hosters: List<String> = emptyList(),
    val currentLanguage: StreamLanguage? = null,
    val currentHoster: String? = null,
    val hasNext: Boolean = false,
) {
    val hasPrevious: Boolean
        get() {
            val i = seasonEpisodes.indexOfFirst { it.id == episode.id }
            return i > 0 && seasonEpisodes.subList(0, i).any { !it.isUpcoming }
        }
}

/** Ablauf einer Wiedergabe (Gegenstück zu `PlayerViewModel`, ohne Cast/Downloads/Statistik). */
@OptIn(UnstableApi::class)
class PlayerViewModel(
    context: Context,
    private val service: AniworldService,
    private val library: LibraryRepository,
    private val settings: SettingsRepository,
    private val coordinator: PlaybackCoordinator,
    session: PlaybackSession,
) : ViewModel() {
    val player: ExoPlayer = ExoPlayer.Builder(
        context.applicationContext,
        // Fällt ein Hardware-Decoder aus, den nächsten passenden versuchen.
        DefaultRenderersFactory(context.applicationContext)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector { mime, secure, tunneling ->
                val list = MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
                if (preferSoftwareDecoder) list.sortedBy { if (it.softwareOnly) 0 else 1 } else list
            },
    )
        .setSeekBackIncrementMs(10_000)
        .setSeekForwardIncrementMs(10_000)
        .build()

    private val _state = MutableStateFlow(PlayerUiState(session.series, session.episode, session.seasonEpisodes, currentLanguage = session.language))
    val state = _state.asStateFlow()

    private var hosters: List<HosterLink> = emptyList()
    private var hostersEpisodeId: String? = null
    private var generation = 0
    private var loadJob: Job? = null
    private var triedHosters = mutableSetOf<String>()
    private var autoFallbackUsed = false
    private var readyForSaving = false
    private var pendingStart = 0.0
    private var nextInfo: Pair<EpisodeRef, List<EpisodeRef>>? = null
    private var scrubWasPlaying = false
    private var lastSave = 0L

    /** Nach einem Decoder-Fehler einmal mit Software-Decoder neu versuchen (z. B. fehlerhafte Hardware-Decoder). */
    @Volatile private var preferSoftwareDecoder = false

    private val episode get() = _state.value.episode
    private val series get() = _state.value.series

    init {
        player.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_READY -> onReady()
                    Player.STATE_ENDED -> onEnded()
                }
                _state.update { it.copy(isBuffering = playbackState == Player.STATE_BUFFERING && readyForSaving) }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                _state.update { it.copy(isPlaying = isPlaying) }
                if (!isPlaying) saveProgress()
            }

            override fun onPlayerError(error: PlaybackException) {
                val decoderError = error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED ||
                    error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED
                if (decoderError && !preferSoftwareDecoder) {
                    preferSoftwareDecoder = true
                    player.prepare()
                    player.play()
                    return
                }
                onPlaybackFailure(error.message)
            }
        })
        beginLoad(session.startAt, session.language, emptySet())
        viewModelScope.launch {
            while (isActive) {
                tick()
                delay(500)
            }
        }
    }

    // Laden

    private fun beginLoad(startAt: Double?, language: StreamLanguage?, excluding: Set<String>) {
        loadJob?.cancel()
        generation += 1
        val gen = generation
        player.pause()
        readyForSaving = false
        _state.update { it.copy(loading = "Lade Hoster…", error = null, isBuffering = false) }
        loadJob = viewModelScope.launch { runLoad(gen, startAt, language, excluding) }
    }

    private suspend fun runLoad(gen: Int, startAt: Double?, language: StreamLanguage?, excluding: Set<String>) {
        try {
            if (hostersEpisodeId != episode.id || hosters.isEmpty()) {
                hosters = emptyList()
                val fetched = service.hosters(episode)
                if (gen != generation) return
                hosters = fetched
                hostersEpisodeId = episode.id
            }
            if (hosters.isEmpty()) throw AniworldException.NoPlayableStream()
            val s = settings.current
            val prefs = s.streamPreferences
            val languages = service.availableLanguages(hosters, prefs)
            val chosen = listOf(language, library.preferredLanguage(series.slug)).firstOrNull { it != null && it in languages }
                ?: languages.firstOrNull()
            _state.update {
                it.copy(
                    languages = languages,
                    hosters = hosters.filter { h -> chosen == null || h.language == chosen }.map { h -> h.name }.distinct(),
                    loading = if (s.verifyStreams) "Prüfe Hoster…" else "Löse Stream auf…",
                )
            }
            val stream = service.resolveStream(hosters, chosen, prefs, s.verifyStreams, excluding)
            if (gen != generation) return
            attach(stream, stream.language ?: chosen, startAt ?: savedStartPosition())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (gen != generation || e is AniworldException.Cancelled) return
            val info = ErrorInfo.of(e)
            _state.update { it.copy(loading = null, error = "${info.title}: ${info.message}") }
        }
    }

    private fun savedStartPosition(): Double {
        val p = library.current.progress(episode) ?: return 0.0
        if (p.duration <= 0 || p.watched) return 0.0
        return if (p.position > 5 && p.fraction < 0.95) p.position else 0.0
    }

    private fun attach(stream: ResolvedStream, language: StreamLanguage?, start: Double) {
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(stream.headers)
        stream.headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.let { http.setUserAgent(it.value) }
        val item = MediaItem.Builder()
            .setUri(stream.url)
            .apply { if (stream.url.contains(".m3u8", ignoreCase = true)) setMimeType(MimeTypes.APPLICATION_M3U8) }
            .build()
        pendingStart = start
        _state.update {
            it.copy(
                currentHoster = stream.hoster,
                currentLanguage = language,
                position = start,
                duration = 0.0,
                buffered = 0.0,
                loading = "Starte Wiedergabe…",
            )
        }
        player.setMediaSource(DefaultMediaSourceFactory(http).createMediaSource(item), (start * 1000).toLong())
        player.prepare()
        player.playWhenReady = true
    }

    private fun onReady() {
        if (readyForSaving) return
        readyForSaving = true
        val d = player.duration
        _state.update { it.copy(loading = null, duration = if (d != C.TIME_UNSET && d > 0) d / 1000.0 else 0.0) }
        val key = episode.id
        viewModelScope.launch { prepareNext(key) }
    }

    private fun onEnded() {
        val d = _state.value.duration
        if (d > 0) _state.update { it.copy(position = d) }
        saveProgress(atEnd = true)
    }

    private fun onPlaybackFailure(message: String?) {
        val resume = if (readyForSaving) currentSeconds() else pendingStart
        val hoster = _state.value.currentHoster
        if (!autoFallbackUsed && hoster != null) {
            autoFallbackUsed = true
            triedHosters += hoster
            beginLoad(resume, _state.value.currentLanguage, triedHosters.toSet())
        } else {
            player.pause()
            _state.update {
                it.copy(loading = null, error = message?.let { m -> "Die Wiedergabe ist fehlgeschlagen: $m" } ?: "Die Wiedergabe ist fehlgeschlagen.")
            }
        }
    }

    // Fortschritt

    private fun currentSeconds(): Double = (player.currentPosition.coerceAtLeast(0) / 1000.0)

    private fun tick() {
        if (!readyForSaving || _state.value.isScrubbing) return
        val d = player.duration
        _state.update {
            it.copy(
                position = currentSeconds(),
                duration = if (d != C.TIME_UNSET && d > 0) d / 1000.0 else it.duration,
                buffered = player.bufferedPosition / 1000.0,
            )
        }
        val now = System.currentTimeMillis()
        if (player.isPlaying && now - lastSave > 10_000) saveProgress()
    }

    fun saveProgress(atEnd: Boolean = false) {
        if (!readyForSaving) return
        val d = player.duration
        if (d == C.TIME_UNSET || d <= 0) return
        val dur = d / 1000.0
        val pos = if (atEnd) dur else currentSeconds()
        lastSave = System.currentTimeMillis()
        library.updateProgress(series, episode, _state.value.currentLanguage, minOf(pos, dur), dur)
    }

    // Nächste Folge

    private suspend fun prepareNext(key: String) {
        var episodes = _state.value.seasonEpisodes
        if (episodes.none { it.id == key }) {
            val fetched = runCatching { service.episodes(series.slug, episode.season) }.getOrNull()
            if (key != episode.id) return
            if (fetched != null && fetched.any { it.id == key }) {
                episodes = fetched.sortedBy { it.number }
                _state.update { it.copy(seasonEpisodes = episodes) }
                coordinator.updateEpisode(episode, episodes)
            }
        }
        val result = coordinator.nextEpisode(episode, series, episodes)
        if (key != episode.id) return
        nextInfo = result
        _state.update { it.copy(hasNext = result != null) }
    }

    fun playNext() {
        val (next, episodes) = nextInfo ?: return
        library.setWatched(true, episode, series)
        switchEpisode(next, episodes, 0.0)
    }

    fun playPrevious() {
        val list = _state.value.seasonEpisodes
        val i = list.indexOfFirst { it.id == episode.id }
        if (i <= 0) return
        list.subList(0, i).lastOrNull { !it.isUpcoming }?.let { playEpisode(it) }
    }

    fun playEpisode(target: EpisodeRef) {
        if (target.id == episode.id || target.isUpcoming || _state.value.seasonEpisodes.none { it.id == target.id }) return
        switchEpisode(target, _state.value.seasonEpisodes, null)
    }

    private fun switchEpisode(next: EpisodeRef, episodes: List<EpisodeRef>, startAt: Double?) {
        saveProgress()
        nextInfo = null
        triedHosters.clear()
        autoFallbackUsed = false
        _state.update { it.copy(episode = next, seasonEpisodes = episodes, hasNext = false, position = 0.0, duration = 0.0) }
        coordinator.updateEpisode(next, episodes)
        beginLoad(startAt, _state.value.currentLanguage, emptySet())
    }

    // Bedienung

    fun togglePlayPause() {
        if (player.isPlaying) player.pause()
        else {
            if (player.playbackState == Player.STATE_ENDED) player.seekTo(0)
            player.play()
        }
    }

    fun seekBy(seconds: Double) = seekTo(currentSeconds() + seconds)

    fun seekTo(seconds: Double) {
        val d = _state.value.duration
        val target = if (d > 0) seconds.coerceIn(0.0, d) else maxOf(seconds, 0.0)
        player.seekTo((target * 1000).toLong())
        _state.update { it.copy(position = target) }
    }

    fun beginScrubbing() {
        if (_state.value.isScrubbing) return
        scrubWasPlaying = player.isPlaying
        player.pause()
        _state.update { it.copy(isScrubbing = true) }
    }

    fun scrub(seconds: Double) {
        if (!_state.value.isScrubbing) beginScrubbing()
        _state.update { it.copy(position = seconds) }
    }

    fun endScrubbing() {
        seekTo(_state.value.position)
        _state.update { it.copy(isScrubbing = false) }
        if (scrubWasPlaying) player.play()
    }

    fun setRate(rate: Float) {
        player.playbackParameters = PlaybackParameters(rate)
        _state.update { it.copy(rate = rate) }
    }

    fun toggleZoom() = _state.update { it.copy(zoomed = !it.zoomed) }

    private fun resumePosition() = if (readyForSaving) currentSeconds() else pendingStart

    fun switchLanguage(language: StreamLanguage) {
        if (language == _state.value.currentLanguage) return
        saveProgress()
        library.setPreferredLanguage(language, series.slug)
        triedHosters.clear()
        autoFallbackUsed = false
        beginLoad(resumePosition(), language, emptySet())
    }

    fun switchHoster(name: String) {
        if (name == _state.value.currentHoster) return
        saveProgress()
        val lang = _state.value.currentLanguage
        val others = hosters.filter { lang == null || it.language == lang }.map { it.name }.toMutableSet()
        others.remove(name)
        autoFallbackUsed = false
        beginLoad(resumePosition(), lang, others)
    }

    fun retry() {
        triedHosters.clear()
        autoFallbackUsed = false
        beginLoad(resumePosition(), _state.value.currentLanguage, emptySet())
    }

    fun tryOtherHoster() {
        _state.value.currentHoster?.let { triedHosters += it }
        autoFallbackUsed = false
        beginLoad(resumePosition(), _state.value.currentLanguage, triedHosters.toSet())
    }

    override fun onCleared() {
        saveProgress()
        library.flush()
        player.release()
    }

    companion object {
        val Rates = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
    }
}
