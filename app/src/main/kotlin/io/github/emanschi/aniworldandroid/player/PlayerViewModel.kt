package io.github.emanschi.aniworldandroid.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import android.app.PendingIntent
import android.content.Intent
import android.net.Uri
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.MediaSession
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
import androidx.media3.exoplayer.offline.DownloadRequest
import io.github.emanschi.aniworldandroid.download.DownloadRepository
import io.github.emanschi.aniworldandroid.data.StatsRepository
import io.github.emanschi.aniworldandroid.cast.CastController
import io.github.emanschi.aniworldandroid.cast.CastDiscovery
import io.github.emanschi.aniworldandroid.cast.CastSource
import io.github.emanschi.aniworldandroid.cast.CastStreamProxy
import io.github.emanschi.aniworldandroid.cast.CastUiState
import io.github.emanschi.aniworldandroid.core.stats.WatchSessionRecorder
import io.github.emanschi.aniworldandroid.core.AniworldException
import io.github.emanschi.aniworldandroid.core.AniworldService
import io.github.emanschi.aniworldandroid.core.EpisodeRef
import io.github.emanschi.aniworldandroid.core.HosterLink
import io.github.emanschi.aniworldandroid.core.ResolvedStream
import io.github.emanschi.aniworldandroid.core.SeriesSummary
import io.github.emanschi.aniworldandroid.core.SkipTime
import io.github.emanschi.aniworldandroid.core.StreamLanguage
import io.github.emanschi.aniworldandroid.core.library.CustomSkip
import io.github.emanschi.aniworldandroid.core.player.SkipLogic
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
import java.time.Instant

/** Ein Sprung-Knopf; `segmentId == null` ist der feste Intro-Sprung um die eingestellten Sekunden. */
data class SkipPill(val title: String, val segmentId: String?, val isEnding: Boolean)

/** Was der Player-Bildschirm anzeigt. */
data class PlayerUiState(
    val series: SeriesSummary,
    val episode: EpisodeRef,
    val seasonEpisodes: List<EpisodeRef>,
    /** Ladehinweis („Lade Hoster…“), null sobald das Video bereit ist. */
    val loading: String? = "Lade Hoster…",
    val error: String? = null,
    /** aniworld.to verlangt eine Sicherheitsprüfung (ein Konto-Login hilft). */
    val verificationRequired: Boolean = false,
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
    /** Sprung-Knopf („Intro überspringen“), auch bei ausgeblendeter Bedienung sichtbar. */
    val skipPill: SkipPill? = null,
    /** Eigene Zeiten für diese Folge bzw. Staffel. */
    val customSkip: CustomSkip? = null,
    /** Ein Intro (eigenes oder mitgeliefertes) ist bekannt. */
    val hasKnownIntro: Boolean = false,
    /** Karte „Kein Intro hinterlegt“. */
    val introPromptVisible: Boolean = false,
    /** Countdown bis zur nächsten Folge in Sekunden. */
    val countdown: Int? = null,
    val nextEpisode: EpisodeRef? = null,
    /** Banner „Streak verlängert!“ mit der neuen Streak-Länge. */
    val streakCelebration: Int? = null,
) {
    val hasPrevious: Boolean
        get() {
            val i = seasonEpisodes.indexOfFirst { it.id == episode.id }
            return i > 0 && seasonEpisodes.subList(0, i).any { !it.isUpcoming }
        }
}

/** Ablauf einer Wiedergabe (Gegenstück zu `PlayerViewModel`), lokal oder auf einem Chromecast. */
@OptIn(UnstableApi::class)
class PlayerViewModel(
    context: Context,
    private val service: AniworldService,
    private val library: LibraryRepository,
    private val settings: SettingsRepository,
    private val coordinator: PlaybackCoordinator,
    private val downloads: DownloadRepository,
    private val stats: StatsRepository,
    session: PlaybackSession,
    castProxy: CastStreamProxy,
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
        .setAudioAttributes(AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(), true)
        .setHandleAudioBecomingNoisy(true)
        .build()

    /** Chromecast-Sitzung; solange sie läuft, pausiert der lokale Player und die Bedienung geht an den Fernseher. */
    val cast = CastController(context.applicationContext, castProxy)

    /** Für die Media-Session: meldet beim Casten den Zustand des Fernsehers (Sperrbildschirm). */
    private val sessionPlayer = CastAwarePlayer(
        player,
        castState = { cast.state.value },
        onPlay = { cast.play() },
        onPause = { cast.pause() },
        onSeek = { seekTo(it) },
    )

    /** Für Benachrichtigung, Sperrbildschirm und Bild im Bild. */
    private val mediaSession: MediaSession = MediaSession.Builder(context.applicationContext, sessionPlayer)
        .setSessionActivity(
            PendingIntent.getActivity(
                context.applicationContext, 0,
                Intent(context.applicationContext, PlayerActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            ),
        )
        .build()
        .also { PlaybackService.attach(context.applicationContext, it) }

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
    private var countdownJob: Job? = null
    private var skipJob: Job? = null
    private var databaseSkipTimes: List<SkipTime> = emptyList()
    private var skipTimes: List<SkipTime> = emptyList()
    private var skipLookupDone = false
    private var introPromptHandledFor: String? = null
    private val autoSkippedIds = mutableSetOf<String>()
    private val skippedSegmentIds = mutableSetOf<String>()
    private var fixedIntroSkipUsed = false
    private var activeSegment: SkipTime? = null

    private val recorder = WatchSessionRecorder(stats.deviceId, { session, _ -> stats.record(session) }, { stats.streak() })
    private var celebrationJob: Job? = null

    /** Nach einem Decoder-Fehler einmal mit Software-Decoder neu versuchen (z. B. fehlerhafte Hardware-Decoder). */
    @Volatile private var preferSoftwareDecoder = false

    /** Was zuletzt geladen wurde, um es an den Fernseher zu schicken. */
    private var castSource: CastSource? = null
    private val casting get() = cast.isActive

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
        recorder.onStreakExtended = { days -> celebrateStreak(days) }
        cast.onStatus = { _ -> castStatusChanged() }
        cast.onFinished = { onEnded() }
        cast.onEnded = { last -> castDidEnd(last) }
        viewModelScope.launch { cast.state.collect { sessionPlayer.castStateChanged() } }
        beginLoad(session.startAt, session.language, emptySet())
        noteSeriesMeta()
        viewModelScope.launch {
            while (isActive) {
                tick()
                delay(500)
            }
        }
    }

    /** Genres für die Statistik nachladen, wenn die Serienseite noch nie geöffnet war (z. B. Start aus Weiterschauen). */
    private fun noteSeriesMeta() {
        val slug = series.slug
        if (stats.hasSeriesMeta(slug)) return
        viewModelScope.launch {
            runCatching { service.seriesDetail(slug) }.getOrNull()?.let { stats.noteSeries(it) }
        }
    }

    // Laden

    private fun beginLoad(startAt: Double?, language: StreamLanguage?, excluding: Set<String>) {
        loadJob?.cancel()
        generation += 1
        val gen = generation
        player.pause()
        readyForSaving = false
        cancelCountdown()
        skipJob?.cancel()
        databaseSkipTimes = emptyList()
        skipLookupDone = false
        autoSkippedIds.clear()
        activeSegment = null
        recomputeSkipTimes()
        _state.update { it.copy(loading = "Lade Hoster…", error = null, verificationRequired = false, isBuffering = false, introPromptVisible = false) }
        loadJob = viewModelScope.launch { runLoad(gen, startAt, language, excluding) }
    }

    private suspend fun runLoad(gen: Int, startAt: Double?, language: StreamLanguage?, excluding: Set<String>) {
        // Heruntergeladene Folge: direkt aus dem Speicher, ohne Hoster.
        val offline = downloads.completedRecord(episode.id)?.takeIf { OFFLINE_HOSTER !in excluding }
        val offlineRequest = offline?.let { downloads.completedRequest(it.id) }
        if (offline != null && offlineRequest != null && (language == null || offline.language == null || language == offline.language)) {
            loadSkipTimes(gen)
            if (gen != generation) return
            attachOffline(offlineRequest, offline.language, startAt ?: savedStartPosition())
            return
        }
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
            loadSkipTimes(gen)
            attach(stream, stream.language ?: chosen, startAt ?: savedStartPosition())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (gen != generation || e is AniworldException.Cancelled) return
            val info = ErrorInfo.of(e)
            _state.update {
                it.copy(loading = null, error = "${info.title}: ${info.message}", verificationRequired = e is AniworldException.CloudflareChallenge)
            }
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
            .setMediaMetadata(mediaMetadata())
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
        recorder.prepare(WatchSessionRecorder.Context(series, episode, language, stream.hoster, offline = false))
        castSource = CastSource(stream.url, stream.headers, cached = false)
        player.setMediaSource(DefaultMediaSourceFactory(http).createMediaSource(item), (start * 1000).toLong())
        player.prepare()
        // Beim Casten läuft die Folge auf dem Fernseher; lokal bleibt sie nur bereit.
        player.playWhenReady = !casting
        if (casting) sendToCast(start)
    }

    private fun attachOffline(request: DownloadRequest, language: StreamLanguage?, start: Double) {
        val item = request.toMediaItem().buildUpon().setMediaMetadata(mediaMetadata()).build()
        pendingStart = start
        _state.update {
            it.copy(
                languages = listOfNotNull(language),
                hosters = listOf(OFFLINE_HOSTER),
                currentHoster = OFFLINE_HOSTER,
                currentLanguage = language,
                position = start,
                duration = 0.0,
                buffered = 0.0,
                loading = "Starte Wiedergabe…",
            )
        }
        recorder.prepare(WatchSessionRecorder.Context(series, episode, language, OFFLINE_HOSTER, offline = true))
        castSource = CastSource(request.uri.toString(), emptyMap(), cached = true)
        player.setMediaSource(DefaultMediaSourceFactory(downloads.offlineDataSourceFactory).createMediaSource(item), (start * 1000).toLong())
        player.prepare()
        player.playWhenReady = !casting
        if (casting) sendToCast(start)
    }

    private fun onReady() {
        if (readyForSaving) return
        readyForSaving = true
        val d = player.duration
        _state.update { it.copy(loading = null, duration = if (d != C.TIME_UNSET && d > 0) d / 1000.0 else 0.0) }
        recomputeSkipTimes()
        evaluateIntroPrompt()
        val key = episode.id
        viewModelScope.launch { prepareNext(key) }
    }

    private fun onEnded() {
        val d = _state.value.duration
        if (d > 0) _state.update { it.copy(position = d) }
        saveProgress(atEnd = true)
        recorder.markEnded()
        if (!settings.current.autoplayNext) return
        val gen = generation
        viewModelScope.launch {
            if (nextInfo == null) prepareNext(episode.id)
            if (gen == generation && nextInfo != null && _state.value.countdown == null) startCountdown()
        }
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

    private fun currentSeconds(): Double =
        if (casting) cast.state.value.position else player.currentPosition.coerceAtLeast(0) / 1000.0

    /** Länge der Folge in Sekunden (beim Casten vom Fernseher), 0 wenn unbekannt. */
    private fun durationSeconds(): Double {
        if (casting) return cast.state.value.duration ?: _state.value.duration
        val d = player.duration
        return if (d != C.TIME_UNSET && d > 0) d / 1000.0 else 0.0
    }

    private fun tick() {
        if (casting) return castTick()
        val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.div(1000.0) ?: 0.0
        recorder.tick(
            Instant.now(), currentSeconds(), dur,
            isPlaying = readyForSaving && player.isPlaying && !_state.value.isScrubbing,
            rate = player.playbackParameters.speed.toDouble(),
        )
        if (!readyForSaving || _state.value.isScrubbing) return
        val d = player.duration
        _state.update {
            it.copy(
                position = currentSeconds(),
                duration = if (d != C.TIME_UNSET && d > 0) d / 1000.0 else it.duration,
                buffered = player.bufferedPosition / 1000.0,
            )
        }
        updateSkips(_state.value.position)
        val now = System.currentTimeMillis()
        if (player.isPlaying && now - lastSave > 10_000) saveProgress()
    }

    fun saveProgress(atEnd: Boolean = false) {
        if (!readyForSaving) return
        val dur = durationSeconds()
        if (dur <= 0) return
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
        _state.update { it.copy(hasNext = result != null, nextEpisode = result?.first) }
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
        skippedSegmentIds.clear()
        fixedIntroSkipUsed = false
        triedHosters.clear()
        autoFallbackUsed = false
        _state.update { it.copy(episode = next, seasonEpisodes = episodes, hasNext = false, nextEpisode = null, position = 0.0, duration = 0.0) }
        coordinator.updateEpisode(next, episodes)
        beginLoad(startAt, _state.value.currentLanguage, emptySet())
    }

    // Bedienung

    fun togglePlayPause() {
        if (casting) return cast.togglePlayPause()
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
        if (casting) cast.seek(target) else player.seekTo((target * 1000).toLong())
        _state.update { it.copy(position = target) }
    }

    fun beginScrubbing() {
        if (_state.value.isScrubbing) return
        scrubWasPlaying = if (casting) false else player.isPlaying
        if (!casting) player.pause()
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

    // Autoplay

    private fun startCountdown() {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            var remaining = settings.current.autoplayCountdown.coerceAtLeast(1)
            _state.update { it.copy(countdown = remaining, skipPill = null) }
            if (casting) nextInfo?.first?.let { next ->
                val title = next.title.trim().ifEmpty { next.code }
                cast.sendNextUp(title, remaining)
            }
            while (remaining > 0) {
                delay(1000)
                remaining -= 1
                _state.update { it.copy(countdown = remaining) }
            }
            _state.update { it.copy(countdown = null) }
            playNext()
        }
    }

    fun cancelCountdown() {
        countdownJob?.cancel()
        _state.update { it.copy(countdown = null) }
    }

    fun playNextNow() {
        cancelCountdown()
        playNext()
    }

    // Intro & Outro

    private fun loadSkipTimes(gen: Int) {
        val s = series
        val e = episode
        skipJob = viewModelScope.launch {
            val times = runCatching { service.skipTimes(s.title, s.slug, e.season, e.number) }.getOrDefault(emptyList())
            if (gen != generation) return@launch
            databaseSkipTimes = times
            skipLookupDone = true
            recomputeSkipTimes()
            evaluateIntroPrompt()
        }
    }

    private fun recomputeSkipTimes() {
        val custom = library.customSkip(series.slug, episode.season, episode.number)
        skipTimes = SkipLogic.merge(databaseSkipTimes, custom, _state.value.duration)
        val known = settings.current.enableSkipDetection && skipTimes.any { it.skipType.isOpening }
        _state.update { it.copy(customSkip = custom, hasKnownIntro = known) }
    }

    private fun evaluateIntroPrompt() {
        val s = settings.current
        if (!skipLookupDone || !readyForSaving || introPromptHandledFor == episode.id || !s.enableSkipDetection ||
            library.isSkipPromptMuted(series.slug) || _state.value.hasKnownIntro || _state.value.position >= 300
        ) return
        introPromptHandledFor = episode.id
        _state.update { it.copy(introPromptVisible = true) }
    }

    fun dismissIntroPrompt() = _state.update { it.copy(introPromptVisible = false) }

    fun muteIntroPromptForSeries() {
        library.muteSkipPrompt(series.slug)
        dismissIntroPrompt()
    }

    private fun updateSkips(pos: Double) {
        val s = settings.current
        var active = if (s.enableSkipDetection) SkipLogic.active(skipTimes, pos) else null
        if (active != null && active.skipId in skippedSegmentIds) active = null
        activeSegment = active
        if (active != null) {
            val wantsNextOnOutro = active.skipType.isEnding && s.autoNextOnOutro && s.autoplayNext && _state.value.hasNext
            val shouldAuto = (active.skipType.isOpening && s.autoSkipIntro) || (active.skipType.isEnding && s.autoSkipEnding) || wantsNextOnOutro
            if (shouldAuto && active.skipId !in autoSkippedIds) {
                autoSkippedIds += active.skipId
                skippedSegmentIds += active.skipId
                activeSegment = null
                if (wantsNextOnOutro) {
                    if (_state.value.countdown == null) startCountdown()
                } else {
                    recorder.noteSkipped(active.interval.endTime - pos)
                    notifyCastSkip(active.interval.endTime, active.skipType.isEnding)
                    seekTo(active.interval.endTime)
                }
            }
        }
        val st = _state.value
        val seg = activeSegment
        val pill = when {
            st.countdown != null -> null
            seg != null -> SkipPill(seg.skipType.buttonTitle, seg.skipId, seg.skipType.isEnding)
            !fixedIntroSkipUsed && !st.hasKnownIntro && pos < 240 && st.duration > s.introSkipSeconds + 120 ->
                SkipPill("Intro überspringen", null, false)
            else -> null
        }
        if (pill != st.skipPill) _state.update { it.copy(skipPill = pill) }
    }

    /** Vom Sprung-Knopf: aktiven Abschnitt überspringen bzw. festen Intro-Sprung. */
    fun skipActiveOrIntro() {
        val pill = _state.value.skipPill ?: return
        _state.update { it.copy(skipPill = null) }
        val id = pill.segmentId
        if (id == null) {
            fixedIntroSkipUsed = true
            recorder.noteSkipped(settings.current.introSkipSeconds.toDouble())
            notifyCastSkip(currentSeconds() + settings.current.introSkipSeconds, ending = false)
            seekBy(settings.current.introSkipSeconds.toDouble())
            return
        }
        skippedSegmentIds += id
        autoSkippedIds += id
        val target = activeSegment?.takeIf { it.skipId == id }?.interval?.endTime
        activeSegment = null
        if (pill.isEnding && settings.current.autoplayNext && _state.value.hasNext) {
            if (_state.value.countdown == null) startCountdown()
            return
        }
        target?.let {
            recorder.noteSkipped(it - currentSeconds())
            notifyCastSkip(it, pill.isEnding)
            seekTo(it)
        }
    }

    /** Werte für den Editor: eigene Zeiten, sonst die mitgelieferten. */
    fun editorDefaults(): List<Double?> {
        _state.value.customSkip?.let { return listOf(it.introStart, it.introEnd, it.outroStart, it.outroEnd) }
        val op = skipTimes.firstOrNull { it.skipType.isOpening }
        val ed = skipTimes.firstOrNull { it.skipType.isEnding }
        return listOf(op?.interval?.startTime, op?.interval?.endTime, ed?.interval?.startTime, ed?.interval?.endTime)
    }

    fun saveCustomSkip(wholeSeason: Boolean, introStart: Double?, introEnd: Double?, outroStart: Double?, outroEnd: Double?) {
        if (wholeSeason) library.removeCustomSkip(CustomSkip.key(series.slug, episode.season, episode.number))
        library.setCustomSkip(
            CustomSkip(series.slug, episode.season, if (wholeSeason) null else episode.number, introStart, introEnd, outroStart, outroEnd, Instant.now()),
        )
        autoSkippedIds += SkipLogic.CUSTOM_INTRO_ID
        autoSkippedIds += SkipLogic.CUSTOM_OUTRO_ID
        introPromptHandledFor = episode.id
        _state.update { it.copy(introPromptVisible = false) }
        recomputeSkipTimes()
    }

    fun deleteCustomSkip() {
        val current = _state.value.customSkip ?: return
        library.removeCustomSkip(current.key)
        recomputeSkipTimes()
    }

    fun currentPosition(): Double = currentSeconds()

    private fun mediaMetadata(): MediaMetadata {
        val s = _state.value
        val title = s.episode.title.trim()
        return MediaMetadata.Builder()
            .setTitle(if (title.isEmpty()) s.episode.code else "${s.episode.code} · $title")
            .setArtist(s.series.title)
            .setArtworkUri(s.series.coverUrl?.let(Uri::parse))
            .build()
    }

    private fun celebrateStreak(days: Int) {
        _state.update { it.copy(streakCelebration = days) }
        celebrationJob?.cancel()
        celebrationJob = viewModelScope.launch {
            delay(4_500)
            _state.update { it.copy(streakCelebration = null) }
        }
    }

    fun dismissStreakCelebration() {
        celebrationJob?.cancel()
        _state.update { it.copy(streakCelebration = null) }
    }

    // Casten

    fun startCasting(device: CastDiscovery.Device) {
        val source = castSource ?: return
        val start = currentSeconds()
        player.pause()
        cast.begin(device, source, series.title, castSubtitle(), series.coverUrl, start, settings.current.castReceiverAppId)
    }

    fun stopCasting() = cast.stop()

    private fun castSubtitle(): String {
        val ep = episode
        return listOf(ep.code, ep.title.trim()).filter { it.isNotEmpty() }.joinToString(" · ")
    }

    private fun sendToCast(start: Double) {
        val source = castSource ?: return
        cast.load(source, series.title, castSubtitle(), series.coverUrl, start)
    }

    private fun castStatusChanged() {
        val c = cast.state.value
        val durationAppeared = _state.value.duration <= 0 && (c.duration ?: 0.0) > 0
        _state.update {
            it.copy(
                position = if (it.isScrubbing) it.position else c.position,
                duration = c.duration ?: it.duration,
                isPlaying = !c.isPaused && !c.isBuffering,
                isBuffering = c.isBuffering,
            )
        }
        if (durationAppeared) recomputeSkipTimes()
    }

    /** Fortschritt beim Casten, alle 500 ms (Gegenstück zu `tick(fromCast: true)`). */
    private fun castTick() {
        val c = cast.state.value
        val playing = c.phase == CastUiState.Phase.Active && !c.isPaused && !c.isBuffering
        recorder.tick(Instant.now(), c.position, durationSeconds(), isPlaying = readyForSaving && playing && !_state.value.isScrubbing, rate = 1.0)
        if (_state.value.isScrubbing) return
        castStatusChanged()
        updateSkips(c.position)
        val now = System.currentTimeMillis()
        if (playing && now - lastSave > 10_000) saveProgress()
    }

    private fun notifyCastSkip(target: Double, ending: Boolean) {
        if (casting) cast.sendSkip(target, if (ending) "Outro übersprungen" else "Intro übersprungen")
    }

    /** Casten beendet: lokal (pausiert) dort weitermachen, wo der Fernseher war. */
    private fun castDidEnd(last: Double) {
        if (last > 0) player.seekTo((last * 1000).toLong())
        player.pause()
        _state.update { it.copy(position = if (last > 0) last else it.position, isPlaying = false, isBuffering = false) }
        saveProgress()
    }

    override fun onCleared() {
        cast.shutdown()
        recorder.clear()
        stats.flush()
        saveProgress()
        downloads.deleteIfWatched(episode)
        library.flush()
        PlaybackService.detach(mediaSession)
        mediaSession.release()
        player.release()
    }

    companion object {
        val Rates = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        /** Hoster-Name für die Wiedergabe eines Downloads. */
        const val OFFLINE_HOSTER = "Offline"
    }
}
