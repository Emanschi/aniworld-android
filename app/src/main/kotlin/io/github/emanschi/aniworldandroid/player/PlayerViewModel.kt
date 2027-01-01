package io.github.emanschi.aniworldandroid.player

import io.github.emanschi.aniworldandroid.core.player.SleepTimer
import android.os.SystemClock
import io.github.emanschi.aniworldandroid.core.diagnostics.EventLog
import io.github.emanschi.aniworldandroid.core.diagnostics.LogStep
import io.github.emanschi.aniworldandroid.core.library.IntroLength
import io.github.emanschi.aniworldandroid.core.library.EpisodeProgress
import io.github.emanschi.aniworldandroid.data.NetworkStatus
import io.github.emanschi.aniworldandroid.data.StreamQuality
import io.github.emanschi.aniworldandroid.download.OfflineCovers
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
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

/** Ein Sprung-Knopf; `segmentId == null` ist der Sprung um die Intro-Dauer. */
data class SkipPill(val title: String, val segmentId: String?)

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
    /** Laufender Schlaf-Timer. */
    val sleepTimer: SleepTimer? = null,
    /** Sprung-Knopf („Intro überspringen“), auch bei ausgeblendeter Bedienung sichtbar. */
    val skipPill: SkipPill? = null,
    /** Eigene Zeiten für diese Folge bzw. Staffel. */
    val customSkip: CustomSkip? = null,
    /** Eigene Intro-Dauer für diese Folge bzw. Serie. */
    val introLength: IntroLength? = null,
    /** Ein Intro (eigenes oder mitgeliefertes) ist bekannt. */
    val hasKnownIntro: Boolean = false,
    /** Karte „Kein Intro hinterlegt“. */
    val introPromptVisible: Boolean = false,
    /** Countdown bis zur nächsten Folge in Sekunden. */
    val countdown: Int? = null,
    val nextEpisode: EpisodeRef? = null,
    /** Karte „Als Nächstes“ gegen Ende der Folge, noch ohne Countdown. */
    val offersNext: Boolean = false,
    /** Diese Folge liegt fertig heruntergeladen vor. */
    val hasDownload: Boolean = false,
    /** Karte „Du schaust über mobile Daten“; bis zur Antwort steht die Wiedergabe. */
    val mobileDataWarning: Boolean = false,
    /** Banner „Streak verlängert!“ mit der neuen Streak-Länge. */
    val streakCelebration: Int? = null,
) {
    val playsDownload: Boolean get() = currentHoster == PlayerViewModel.OFFLINE_HOSTER

    /** So weit springt „Intro überspringen“ ohne genaue Zeiten. */
    val introSeconds: Int get() = introLength?.seconds ?: IntroLength.STANDARD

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
    private val network: NetworkStatus,
    private val covers: OfflineCovers,
    private val log: EventLog,
    session: PlaybackSession,
    private val castProxy: CastStreamProxy,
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
    val cast = CastController(context.applicationContext, castProxy, log)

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
    private var nextInfo: NextEpisode.Found? = null
    /** Folge, bei der die Karte „Als Nächstes“ weggetippt wurde. */
    private var nextHiddenFor: String? = null
    /** Online streamen, obwohl die Folge heruntergeladen ist (gewählt oder Download kaputt). */
    private var prefersStreaming = false
    private var watchedThisSession = false
    private var controlsVisible = true
    /** Vorbereitet, wartet aber auf die Antwort zu mobilen Daten. */
    private var heldForWarning = false
    /** Seit dem letzten Tick geladene Bytes (von den Lade-Threads). */
    private val loadedBytes = AtomicLong()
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

    private val recorder = WatchSessionRecorder(stats.deviceId, { session, _ -> stats.record(session) }, { stats.streak() }, { stats.exportState().sessions })
    private var celebrationJob: Job? = null

    /** Nach einem Decoder-Fehler einmal mit Software-Decoder neu versuchen (z. B. fehlerhafte Hardware-Decoder). */
    @Volatile private var preferSoftwareDecoder = false

    /** Was zuletzt geladen wurde, um es an den Fernseher zu schicken. */
    private var castSource: CastSource? = null
    private val casting get() = cast.isActive

    private val episode get() = _state.value.episode
    private val series get() = _state.value.series

    private val byteCounter = object : TransferListener {
        override fun onTransferInitializing(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onTransferStart(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onTransferEnd(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean) = Unit
        override fun onBytesTransferred(source: DataSource, dataSpec: DataSpec, isNetwork: Boolean, bytesTransferred: Int) {
            loadedBytes.addAndGet(bytesTransferred.toLong())
        }
    }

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
        castProxy.onUpstreamBytes = { loadedBytes.addAndGet(it.toLong()) }
        viewModelScope.launch {
            combine(network.state, settings.state) { n, s -> n.usesMobileData to (if (n.usesMobileData) s.streamQualityCellular else s.streamQualityWiFi) }
                .distinctUntilChanged()
                .collect { (mobile, quality) ->
                    applyQuality(quality)
                    if (mobile && isStreaming() && !casting && shouldWarn()) showMobileDataWarning()
                }
        }
        viewModelScope.launch {
            downloads.items.collect { _ ->
                val has = downloads.completedRequest(episode.id) != null
                if (has != _state.value.hasDownload) _state.update { it.copy(hasDownload = has) }
            }
        }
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
        heldForWarning = false
        downloads.setPlaying(episode.id)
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
        _state.update { it.copy(loading = "Lade Hoster…", error = null, verificationRequired = false, isBuffering = false, introPromptVisible = false, mobileDataWarning = false, hasDownload = downloads.completedRequest(episode.id) != null) }
        loadJob = viewModelScope.launch { runLoad(gen, startAt, language, excluding) }
    }

    private suspend fun runLoad(gen: Int, startAt: Double?, language: StreamLanguage?, excluding: Set<String>) {
        // Heruntergeladene Folge: direkt aus dem Speicher, ohne Hoster.
        val offline = downloads.completedRecord(episode.id)?.takeIf { !prefersStreaming && OFFLINE_HOSTER !in excluding }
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
            log.addError(LogStep.StreamFailed, e)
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
            .setTransferListener(byteCounter)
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
        log.add(LogStep.StreamStarted, stream.hoster)
        castSource = CastSource(stream.url, stream.headers, cached = false)
        player.setMediaSource(DefaultMediaSourceFactory(http).createMediaSource(item), (start * 1000).toLong())
        // Beim Casten läuft die Folge auf dem Fernseher; lokal bleibt sie nur bereit.
        player.playWhenReady = !casting
        if (network.current.usesMobileData && !casting && shouldWarn()) {
            // Erst nach der Antwort laden, damit bis dahin kein Datenvolumen verbraucht wird.
            heldForWarning = true
            showMobileDataWarning()
        } else {
            player.prepare()
        }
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
        log.add(LogStep.OfflineStarted)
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
        _state.update { it.copy(offersNext = false) }
        if (_state.value.sleepTimer?.mode == SleepTimer.Mode.EndOfEpisode) {
            // „Nach dieser Folge“: keine nächste starten.
            setSleepTimer(null)
            return
        }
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
        if (hoster == OFFLINE_HOSTER) {
            log.addError(LogStep.OfflineFailed, null)
            if (network.current.isOnline) {
                // Datei beschädigt: dieselbe Folge an derselben Stelle online weiterschauen.
                prefersStreaming = true
                beginLoad(resume, _state.value.currentLanguage, emptySet())
                return
            }
        } else {
            log.addError(LogStep.PlaybackFailed, null, hoster)
        }
        if (!autoFallbackUsed && hoster != null && hoster != OFFLINE_HOSTER) {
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
        loadedBytes.getAndSet(0).takeIf { it > 0 }?.let { recorder.addBytes(it, network.current.usesMobileData) }
        if (casting) return castTick()
        val dur = player.duration.takeIf { it != C.TIME_UNSET && it > 0 }?.div(1000.0) ?: 0.0
        recorder.tick(
            Instant.now(), currentSeconds(), dur,
            isPlaying = readyForSaving && player.isPlaying && !_state.value.isScrubbing,
            rate = player.playbackParameters.speed.toDouble(),
        )
        tickSleepTimer(isPlaying = player.isPlaying)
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
        updateNextUp()
        val now = System.currentTimeMillis()
        if (player.isPlaying && now - lastSave > 10_000) saveProgress()
    }

    fun saveProgress(atEnd: Boolean = false) {
        if (!readyForSaving) return
        val dur = durationSeconds()
        if (dur <= 0) return
        val pos = if (atEnd) dur else currentSeconds()
        lastSave = System.currentTimeMillis()
        if (EpisodeProgress.isFinished(pos, dur)) watchedThisSession = true
        library.updateProgress(series, episode, _state.value.currentLanguage, minOf(pos, dur), dur)
    }

    // Nächste Folge

    private suspend fun prepareNext(key: String) {
        var episodes = _state.value.seasonEpisodes
        if (episodes.none { it.id == key }) {
            val fetched = coordinator.seasonEpisodes(series.slug, episode.season)
            if (key != episode.id) return
            if (fetched.any { it.id == key }) {
                episodes = fetched
                _state.update { it.copy(seasonEpisodes = episodes) }
                coordinator.updateEpisode(episode, episodes)
            }
        }
        val result = coordinator.nextEpisode(episode, series, episodes) as? NextEpisode.Found
        if (key != episode.id) return
        nextInfo = result
        _state.update { it.copy(hasNext = result != null, nextEpisode = result?.episode) }
    }

    /** Karte „Als Nächstes“ im letzten Teil der Folge; der Countdown kommt erst am Ende. */
    private fun updateNextUp() {
        val st = _state.value
        val offers = st.hasNext && st.countdown == null && nextHiddenFor != episode.id && EpisodeProgress.offersNext(st.position, st.duration)
        if (offers != st.offersNext) _state.update { it.copy(offersNext = offers) }
    }

    fun hideNextUp() {
        nextHiddenFor = episode.id
        _state.update { it.copy(offersNext = false) }
    }

    /** @param finished die Folge lief bis zum Ende; sonst zählt sie nur als gesehen, wenn das meiste vorbei war. */
    fun playNext(finished: Boolean = false) {
        val next = nextInfo ?: return
        val pos = currentSeconds()
        val dur = _state.value.duration
        saveProgress()
        if (finished || (dur > 0 && (pos / dur >= 0.75 || dur - pos < 240))) {
            library.setWatched(true, episode, series)
            watchedThisSession = true
        }
        switchEpisode(next.episode, next.seasonEpisodes, 0.0, save = false)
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

    private fun switchEpisode(next: EpisodeRef, episodes: List<EpisodeRef>, startAt: Double?, save: Boolean = true) {
        if (save) saveProgress()
        val left = episode
        val finished = watchedThisSession
        watchedThisSession = false
        prefersStreaming = false
        readyForSaving = false
        // Die alte Datei loslassen, bevor sie vielleicht gelöscht wird.
        player.stop()
        nextInfo = null
        skippedSegmentIds.clear()
        fixedIntroSkipUsed = false
        triedHosters.clear()
        autoFallbackUsed = false
        _state.update { it.copy(episode = next, seasonEpisodes = episodes, hasNext = false, nextEpisode = null, offersNext = false, position = 0.0, duration = 0.0) }
        coordinator.updateEpisode(next, episodes)
        beginLoad(startAt, _state.value.currentLanguage, emptySet())
        if (finished) downloads.leftWatched(series, left)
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

    /** Zwischen Download und Online-Stream wechseln, an derselben Stelle. */
    fun playFromDownload(useDownload: Boolean) {
        if (useDownload == _state.value.playsDownload) return
        saveProgress()
        prefersStreaming = !useDownload
        triedHosters.clear()
        autoFallbackUsed = false
        beginLoad(resumePosition(), if (useDownload) null else _state.value.currentLanguage, emptySet())
    }

    fun retry() {
        // Die Liste der Hoster neu holen: Ihre Links laufen ab.
        hosters = emptyList()
        triedHosters.clear()
        autoFallbackUsed = false
        beginLoad(resumePosition(), _state.value.currentLanguage, emptySet())
    }

    fun tryOtherHoster() {
        _state.value.currentHoster?.let { triedHosters += it }
        autoFallbackUsed = false
        beginLoad(resumePosition(), _state.value.currentLanguage, triedHosters.toSet())
    }

    // Mobile Daten

    private fun isStreaming() = _state.value.currentHoster.let { it != null && it != OFFLINE_HOSTER } && _state.value.error == null

    private fun shouldWarn() = settings.current.warnOnCellularStreaming && !warnedThisRun

    private fun applyQuality(quality: StreamQuality) {
        player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
            .setMaxVideoSize(Int.MAX_VALUE, quality.maxHeight)
            .setMaxVideoBitrate(quality.maxBitrate)
            .build()
    }

    private fun showMobileDataWarning() {
        warnedThisRun = true
        if (!heldForWarning) player.pause()
        _state.update { it.copy(mobileDataWarning = true) }
    }

    /** Antwort auf den Hinweis: weiterschauen. */
    fun acceptMobileData(dontAskAgain: Boolean = false) {
        if (dontAskAgain) settings.update { it.copy(warnOnCellularStreaming = false) }
        _state.update { it.copy(mobileDataWarning = false) }
        if (heldForWarning) {
            heldForWarning = false
            player.prepare()
        }
        if (!casting) player.play()
    }

    /** Antwort auf den Hinweis: diese Folge laden, sobald WLAN da ist. */
    fun downloadLaterOnWifi() {
        downloads.download(series, listOf(episode), _state.value.currentLanguage, onlyOnWifi = true)
    }

    // Schlaf-Timer

    /** Der Standard aus den Einstellungen; der Timer läuft erst, wenn der User etwas auswählt. */
    val standardSleepMode: SleepTimer.Mode get() = SleepTimer.mode(settings.current.sleepTimerMinutes)

    /** `null` schaltet ihn aus. */
    fun setSleepTimer(mode: SleepTimer.Mode?) {
        _state.update { it.copy(sleepTimer = mode?.let(::SleepTimer)) }
        player.volume = 1f
        if (mode != null) log.add(LogStep.SleepTimerSet)
    }

    private fun tickSleepTimer(isPlaying: Boolean) {
        val timer = _state.value.sleepTimer?.tick(isPlaying, SystemClock.elapsedRealtime() / 1000.0) ?: return
        if (timer.isUp) {
            if (casting) cast.pause() else player.pause()
            setSleepTimer(null)
            saveProgress()
            return
        }
        _state.update { it.copy(sleepTimer = timer) }
        // Der Fernseher hat seine eigene Lautstärke, die bleibt, wie sie ist.
        if (!casting && player.volume != timer.volume) player.volume = timer.volume
    }

    // Autoplay

    private fun startCountdown() {
        countdownJob?.cancel()
        countdownJob = viewModelScope.launch {
            var remaining = settings.current.autoplayCountdown.coerceAtLeast(1)
            _state.update { it.copy(countdown = remaining, skipPill = null, offersNext = false) }
            if (casting) nextInfo?.episode?.let { next ->
                val title = next.title.trim().ifEmpty { next.code }
                cast.sendNextUp(title, remaining)
            }
            while (remaining > 0) {
                delay(1000)
                remaining -= 1
                _state.update { it.copy(countdown = remaining) }
            }
            _state.update { it.copy(countdown = null) }
            playNext(finished = true)
        }
    }

    fun cancelCountdown() {
        countdownJob?.cancel()
        _state.update { it.copy(countdown = null) }
    }

    fun playNextNow() {
        val atEnd = _state.value.countdown != null
        cancelCountdown()
        playNext(finished = atEnd)
    }

    // Intro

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
        // Am Ende bietet der Player die nächste Folge an, ein eigener Sprung über das Outro ist unnötig.
        skipTimes = SkipLogic.merge(databaseSkipTimes, custom, _state.value.duration).filterNot { it.skipType.isEnding }
        val length = library.introLength(series.slug, episode.season, episode.number)
        val known = settings.current.enableSkipDetection && skipTimes.any { it.skipType.isOpening }
        _state.update { it.copy(customSkip = custom, introLength = length, hasKnownIntro = known) }
    }

    private fun evaluateIntroPrompt() {
        val s = settings.current
        if (!skipLookupDone || !readyForSaving || introPromptHandledFor == episode.id || !s.enableSkipDetection ||
            library.isSkipPromptMuted(series.slug) || _state.value.hasKnownIntro || _state.value.introLength != null || _state.value.position >= 300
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
            if (s.autoSkipIntro && active.skipId !in autoSkippedIds) {
                autoSkippedIds += active.skipId
                skippedSegmentIds += active.skipId
                activeSegment = null
                recorder.noteSkipped(active.interval.endTime - pos)
                notifyCastSkip(active.interval.endTime)
                seekTo(active.interval.endTime)
            }
        }
        val st = _state.value
        val seg = activeSegment
        val pill = when {
            st.countdown != null -> null
            seg != null -> SkipPill(seg.skipType.buttonTitle, seg.skipId)
            // Mit eigener Dauer auch später, solange die Bedienung zu sehen ist (Intro erst nach einer langen Szene).
            s.enableSkipDetection && !fixedIntroSkipUsed && !st.hasKnownIntro && st.duration > st.introSeconds + 120 &&
                (pos < 240 || (st.introLength != null && controlsVisible)) -> SkipPill("Intro überspringen", null)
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
            val seconds = _state.value.introSeconds.toDouble()
            recorder.noteSkipped(seconds)
            notifyCastSkip(currentSeconds() + seconds)
            seekBy(seconds)
            return
        }
        skippedSegmentIds += id
        autoSkippedIds += id
        val target = activeSegment?.takeIf { it.skipId == id }?.interval?.endTime
        activeSegment = null
        target?.let {
            recorder.noteSkipped(it - currentSeconds())
            notifyCastSkip(it)
            seekTo(it)
        }
    }

    /** Werte für den Editor: eigene Zeiten, sonst die mitgelieferten. */
    fun editorDefaults(): List<Double?> {
        _state.value.customSkip?.takeIf { it.hasIntro }?.let { return listOf(it.introStart, it.introEnd) }
        val op = skipTimes.firstOrNull { it.skipType.isOpening }
        return listOf(op?.interval?.startTime, op?.interval?.endTime)
    }

    fun saveCustomSkip(wholeSeason: Boolean, introStart: Double, introEnd: Double) {
        // Früher gespeicherte Outro-Zeiten bleiben erhalten (die iOS-App kennt sie ebenfalls).
        val old = library.current.customSkips.firstOrNull { it.key == CustomSkip.key(series.slug, episode.season, if (wholeSeason) null else episode.number) }
        if (wholeSeason) library.removeCustomSkip(CustomSkip.key(series.slug, episode.season, episode.number))
        library.setCustomSkip(
            CustomSkip(series.slug, episode.season, if (wholeSeason) null else episode.number, introStart, introEnd, old?.outroStart, old?.outroEnd, Instant.now()),
        )
        autoSkippedIds += SkipLogic.CUSTOM_INTRO_ID
        introPromptHandledFor = episode.id
        _state.update { it.copy(introPromptVisible = false) }
        recomputeSkipTimes()
    }

    fun deleteCustomSkip() {
        val current = _state.value.customSkip ?: return
        library.removeCustomSkip(current.key)
        recomputeSkipTimes()
    }

    fun saveIntroLength(seconds: Int, wholeSeries: Boolean) {
        if (wholeSeries) library.removeIntroLength(IntroLength.key(series.slug, episode.season, episode.number))
        library.setIntroLength(
            IntroLength(series.slug, episode.season.takeIf { !wholeSeries }, episode.number.takeIf { !wholeSeries }, seconds, Instant.now()),
        )
        introPromptHandledFor = episode.id
        fixedIntroSkipUsed = false
        _state.update { it.copy(introPromptVisible = false) }
        recomputeSkipTimes()
    }

    fun removeIntroLength() {
        _state.value.introLength?.let { library.removeIntroLength(it.key) }
        recomputeSkipTimes()
    }

    /** Vom Player-Bildschirm; für den Sprung-Knopf mit eigener Dauer. */
    fun setControlsVisible(visible: Boolean) { controlsVisible = visible }

    fun currentPosition(): Double = currentSeconds()

    private fun mediaMetadata(): MediaMetadata {
        val s = _state.value
        val title = s.episode.title.trim()
        return MediaMetadata.Builder()
            .setTitle(if (title.isEmpty()) s.episode.code else "${s.episode.code} · $title")
            .setArtist(s.series.title)
            .setArtworkUri(covers.file(s.series.slug)?.let(Uri::fromFile) ?: s.series.coverUrl?.let(Uri::parse))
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
        recorder.tick(Instant.now(), c.position, durationSeconds(), isPlaying = readyForSaving && playing && !_state.value.isScrubbing, rate = 1.0, remote = true)
        tickSleepTimer(isPlaying = playing)
        if (_state.value.isScrubbing) return
        castStatusChanged()
        updateSkips(c.position)
        updateNextUp()
        val now = System.currentTimeMillis()
        if (playing && now - lastSave > 10_000) saveProgress()
    }

    private fun notifyCastSkip(target: Double) {
        if (casting) cast.sendSkip(target, "Intro übersprungen")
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
        castProxy.onUpstreamBytes = null
        library.flush()
        PlaybackService.detach(mediaSession)
        mediaSession.release()
        player.release()
        downloads.setPlaying(null)
        if (watchedThisSession) downloads.leftWatched(series, episode)
    }

    companion object {
        val Rates = listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f)
        /** Hoster-Name für die Wiedergabe eines Downloads. */
        const val OFFLINE_HOSTER = "Offline"

        /** Der Hinweis zu mobilen Daten kommt höchstens einmal pro App-Start. */
        private var warnedThisRun = false
    }
}
