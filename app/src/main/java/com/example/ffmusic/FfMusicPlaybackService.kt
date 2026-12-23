package com.example.ffmusic

import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.annotation.OptIn
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import com.example.BuildConfig
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Dedicated, independent Media3 [ExoPlayer] + [MediaSession] Foreground Service
 * strictly for FF Music Mode's isolated 50-track database (`naxora_ff_music_db`).
 * Never touches Naxora's regular [com.example.service.MusicPlaybackService].
 *
 * - Plays cached online HTTPS streams or local SAF audio instantly.
 * - Resolves uncached tracks on-demand via [FfOnlineMusicResolver] and caches them in Room.
 * - Pre-warms the next 2 tracks in the background for smooth transitions during gameplay.
 */
class FfMusicPlaybackService : Service(), FfFloatingController.Callbacks {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var exoPlayer: ExoPlayer? = null
    private var mediaSession: MediaSession? = null
    private var floatingController: FfFloatingController? = null
    private var progressJob: Job? = null
    private var resolveJob: Job? = null
    private var prewarmJob: Job? = null
    private var searchJob: Job? = null

    private var currentPrefs = FfPreferencesState()
    private var fullLibrary: List<FfMusicTrack> = FfMusicCatalog.candidateTracks
    private var currentTrackIndex = 0
    private var currentTrackId: String? = null
    private var activeOnlineTrack: FfMusicTrack? = null
    private var isResolvingOnline = false
    private var isSessionActive = false
    private var isOverlayExpanded = false
    private var statusMessage: String? = null
    private var consecutiveFailures = 0
    private val refreshedOnceTrackIds = mutableSetOf<String>()
    private var latestVisionState = FfLiveVisionBus.state.value
    private var hasAutoPromptedVisionThisSession = false
    private var pendingManualSnapAfterVisionStart = false
    private var lastKnownOverlayPermission = true
    private var previewHudUntilMs = 0L

    @OptIn(UnstableApi::class)
    override fun onCreate() {
        super.onCreate()
        FfMusicRuntimeBus.ensureNotificationChannels(this)
        floatingController = FfFloatingController(this, this)

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(10_000, 35_000, 800, 1_600)
            .build()

        val player = ExoPlayer.Builder(this)
            .setLoadControl(loadControl)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .setUsage(C.USAGE_MEDIA)
                    .build(),
                /* handleAudioFocus = */ true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
            .apply {
                volume = currentPrefs.musicVolume
                repeatMode = Player.REPEAT_MODE_OFF
                addListener(object : Player.Listener {
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        if (isPlaying) {
                            consecutiveFailures = 0
                            isResolvingOnline = false
                            statusMessage = null
                        }
                        publishStateAndRefreshUi()
                    }

                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_READY) {
                            consecutiveFailures = 0
                            isResolvingOnline = false
                            statusMessage = null
                            publishStateAndRefreshUi()
                        } else if (playbackState == Player.STATE_ENDED && isSessionActive) {
                            onNext()
                        } else {
                            publishStateAndRefreshUi(includeNotification = false)
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        val failedId = currentTrackId
                        if (activeOnlineTrack == null && failedId != null && refreshedOnceTrackIds.add(failedId)) {
                            val track = fullLibrary.firstOrNull { it.id == failedId }
                            if (track != null && track.localAudioUri.isNullOrBlank()) {
                                statusMessage = "Refreshing online stream…"
                                publishStateAndRefreshUi()
                                scope.launch {
                                    FfMusicDatabase.ensureSeeded(applicationContext).clearCachedStream(failedId)
                                    playTrackAt(currentTrackIndex, forceRefreshOnline = true)
                                }
                                return
                            }
                        }
                        consecutiveFailures++
                        if (consecutiveFailures <= MAX_CONSECUTIVE_FAILURES && fullLibrary.isNotEmpty()) {
                            statusMessage = "Stream error — skipping…"
                            publishStateAndRefreshUi()
                            scope.launch {
                                delay(400L)
                                if (isSessionActive) onNext()
                            }
                        } else {
                            isResolvingOnline = false
                            statusMessage = "Network unavailable — tap Play to retry"
                            publishStateAndRefreshUi()
                        }
                    }
                })
            }

        exoPlayer = player
        mediaSession = MediaSession.Builder(this, player)
            .setId("naxora_ff_music_session")
            .build()

        scope.launch {
            FfMusicDatabase.ensureSeeded(applicationContext)
            FfMusicDatabase.observeLibrary(applicationContext).collectLatest { tracks ->
                fullLibrary = tracks
                if (!isSessionActive) {
                    FfMusicRuntimeBus.update {
                        it.copy(
                            linkedTrackCount = tracks.count { t -> t.isPlayable },
                            totalTrackCount = tracks.size
                        )
                    }
                } else {
                    publishStateAndRefreshUi(includeNotification = false)
                }
            }
        }

        scope.launch {
            runCatching { FfMusicPreferencesStore.ensureAutoProDefaultsIfNeeded(applicationContext) }
            FfMusicPreferencesStore.observe(applicationContext).collectLatest { prefs ->
                currentPrefs = prefs
                exoPlayer?.volume = computeEffectiveVolume(prefs, latestVisionState)
                if (isSessionActive) {
                    publishStateAndRefreshUi(includeNotification = true)
                } else {
                    FfMusicRuntimeBus.update { it.copy(musicVolume = prefs.musicVolume) }
                }
            }
        }

        scope.launch {
            FfLiveVisionBus.fireSnapEvent.collectLatest { event ->
                if (event != null && isSessionActive) {
                    statusMessage = event.second
                    floatingController?.markManualHudPreview(3_500L)
                    publishStateAndRefreshUi(includeNotification = false)
                }
            }
        }

        scope.launch {
            FfLiveVisionBus.state.collectLatest { vision ->
                val wasCombat = latestVisionState.combatActive
                val wasLowHp = latestVisionState.lowHpAlert
                val wasActive = latestVisionState.isActive
                val wasInMatch = latestVisionState.inMatch
                val wasBuy = latestVisionState.inBuyPhase
                val wasSlot = latestVisionState.activeWeaponSlot
                val wasClass = latestVisionState.weaponClass
                val wasScoped = latestVisionState.isScopedIn
                val wasFlank = latestVisionState.flankAlert
                latestVisionState = vision
                if (!wasActive && vision.isActive && pendingManualSnapAfterVisionStart) {
                    pendingManualSnapAfterVisionStart = false
                    scope.launch {
                        delay(350L)
                        if (isSessionActive && FfLiveVisionBus.state.value.isActive) {
                            isOverlayExpanded = false
                            floatingController?.collapseForCleanScan()
                            delay(150L)
                            FfLiveVisionService.requestAutoLocateFireButton(applicationContext, manual = true)
                        }
                    }
                }
                if (wasCombat != vision.combatActive || wasLowHp != vision.lowHpAlert || wasActive != vision.isActive || wasFlank != vision.flankAlert) {
                    exoPlayer?.volume = computeEffectiveVolume(currentPrefs, vision)
                }
                if (isSessionActive &&
                    (wasInMatch != vision.inMatch ||
                        wasActive != vision.isActive ||
                        wasBuy != vision.inBuyPhase ||
                        wasCombat != vision.combatActive ||
                        wasSlot != vision.activeWeaponSlot ||
                        wasClass != vision.weaponClass ||
                        wasScoped != vision.isScopedIn ||
                        wasFlank != vision.flankAlert)
                ) {
                    floatingController?.showOrUpdate(currentPrefs, buildCurrentSnapshot())
                }
            }
        }

        lastKnownOverlayPermission = FfPermissionHelper.hasOverlayPermission(this)
        progressJob = scope.launch {
            while (isActive) {
                if (isSessionActive) {
                    val nowMs = System.currentTimeMillis()
                    val previewExpired = previewHudUntilMs > 0L && nowMs >= previewHudUntilMs
                    if (previewExpired) {
                        previewHudUntilMs = 0L
                        statusMessage = "Overlay self-test finished"
                    }
                    val hasOverlayNow = FfPermissionHelper.hasOverlayPermission(applicationContext)
                    val overlayPermChanged = hasOverlayNow != lastKnownOverlayPermission
                    lastKnownOverlayPermission = hasOverlayNow
                    if (overlayPermChanged && hasOverlayNow &&
                        statusMessage?.contains("Display over other apps", ignoreCase = true) == true
                    ) {
                        statusMessage = null
                    }
                    if (hasOverlayNow &&
                        currentPrefs.autoVisionOnFfLaunch &&
                        !FfLiveVisionBus.state.value.isActive &&
                        !FfLiveVisionBus.consentDeclinedThisSession &&
                        !hasAutoPromptedVisionThisSession &&
                        FfMusicRuntimeBus.snapshot.value.freeFireDetected
                    ) {
                        hasAutoPromptedVisionThisSession = true
                        FfVisionConsentActivity.launch(applicationContext)
                    }
                    val includePos = exoPlayer?.isPlaying == true
                    if (includePos || overlayPermChanged || previewExpired) {
                        publishStateAndRefreshUi(includeNotification = overlayPermChanged)
                    } else {
                        floatingController?.showOrUpdate(currentPrefs, buildCurrentSnapshot())
                    }
                }
                delay(750L)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundWithNotification()

        when (intent?.action) {
            ACTION_START_FF_MUSIC -> {
                val trackId = intent.getStringExtra(EXTRA_TRACK_ID)
                val showOverlayOnly = intent.getBooleanExtra(EXTRA_PREVIEW_OVERLAY_ONLY, false)
                cancelDetectedNotification()
                scope.launch {
                    runCatching { FfMusicPreferencesStore.ensureAutoProDefaultsIfNeeded(applicationContext) }
                    val prefs = FfMusicPreferencesStore.getSnapshot(applicationContext)
                    currentPrefs = prefs
                    fullLibrary = FfMusicDatabase.getLibrary(applicationContext)
                    isSessionActive = true
                    consecutiveFailures = 0
                    refreshedOnceTrackIds.clear()
                    if (prefs.isIconHidden) {
                        currentPrefs = currentPrefs.copy(isIconHidden = false)
                        FfMusicPreferencesStore.setIconHidden(applicationContext, false)
                    }
                    val hasOverlay = FfPermissionHelper.hasOverlayPermission(applicationContext)
                    lastKnownOverlayPermission = hasOverlay
                    if (!showOverlayOnly) {
                        val targetIdx = resolveStartIndex(trackId)
                        playTrackAt(targetIdx, forceRefreshOnline = false)
                        if (!hasOverlay) {
                            statusMessage = "Allow Display over other apps to show N icon & Pro HUD"
                            publishStateAndRefreshUi()
                        } else if (prefs.autoVisionOnFfLaunch &&
                            !FfLiveVisionBus.state.value.isActive &&
                            !FfLiveVisionBus.consentDeclinedThisSession &&
                            FfMusicRuntimeBus.snapshot.value.freeFireDetected &&
                            !hasAutoPromptedVisionThisSession
                        ) {
                            hasAutoPromptedVisionThisSession = true
                            delay(450L)
                            if (isSessionActive && !FfLiveVisionBus.state.value.isActive) {
                                FfVisionConsentActivity.launch(applicationContext)
                            }
                        }
                    } else {
                        statusMessage = if (hasOverlay) {
                            "Floating icon preview"
                        } else {
                            "Allow Display over other apps to show N icon & Pro HUD"
                        }
                        publishStateAndRefreshUi()
                    }
                }
            }
            ACTION_PREVIEW_HUD -> {
                scope.launch {
                    runCatching { FfMusicPreferencesStore.ensureAutoProDefaultsIfNeeded(applicationContext) }
                    val prefs = FfMusicPreferencesStore.getSnapshot(applicationContext)
                    currentPrefs = if (prefs.isIconHidden) {
                        FfMusicPreferencesStore.setIconHidden(applicationContext, false)
                        prefs.copy(isIconHidden = false)
                    } else {
                        prefs
                    }
                    isSessionActive = true
                    previewHudUntilMs = System.currentTimeMillis() + 12_000L
                    val hasOverlay = FfPermissionHelper.hasOverlayPermission(applicationContext)
                    lastKnownOverlayPermission = hasOverlay
                    statusMessage = if (hasOverlay) {
                        "Live Overlay Self-Test active (12s)"
                    } else {
                        "Allow Display over other apps to show N icon & Pro HUD"
                    }
                    publishStateAndRefreshUi()
                }
            }
            ACTION_TOGGLE_PLAY_PAUSE -> onTogglePlayPause()
            ACTION_NEXT -> onNext()
            ACTION_PREV -> onPrevious()
            ACTION_VOL_UP -> onStepVolume(+0.10f)
            ACTION_VOL_DOWN -> onStepVolume(-0.10f)
            ACTION_HIDE_ICON -> onHideRequested()
            ACTION_SHOW_ICON -> {
                scope.launch {
                    currentPrefs = currentPrefs.copy(isIconHidden = false)
                    FfMusicPreferencesStore.setIconHidden(applicationContext, false)
                    if (isSessionActive) publishStateAndRefreshUi()
                }
            }
            ACTION_PLAY_ONLINE_CANDIDATE -> {
                val title = intent.getStringExtra(EXTRA_ONLINE_TITLE).orEmpty()
                val artist = intent.getStringExtra(EXTRA_ONLINE_ARTIST).orEmpty()
                val streamUrl = intent.getStringExtra(EXTRA_ONLINE_STREAM_URL).orEmpty()
                val artworkUrl = intent.getStringExtra(EXTRA_ONLINE_ARTWORK_URL)
                val durationMs = intent.getLongExtra(EXTRA_ONLINE_DURATION_MS, 0L)
                val sourceLabel = intent.getStringExtra(EXTRA_ONLINE_SOURCE_LABEL).orEmpty().ifBlank { "Online" }
                val saveToDb = intent.getBooleanExtra(EXTRA_ONLINE_SAVE_TO_DB, false)
                if (title.isNotBlank() && FfAudioMatcher.isAllowedStreamUrl(streamUrl)) {
                    cancelDetectedNotification()
                    onPlayOnlineCandidate(
                        candidate = FfOnlineCandidate(
                            title = title,
                            artist = artist,
                            streamUrl = streamUrl,
                            artworkUrl = artworkUrl,
                            durationMs = durationMs,
                            sourceLabel = sourceLabel
                        ),
                        saveToDb = saveToDb
                    )
                }
            }
            ACTION_STOP_FF_SESSION -> stopFfSession()
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep active FF gaming playback alive when Naxora is swiped from Recents
        super.onTaskRemoved(rootIntent)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (isSessionActive) {
            floatingController?.showOrUpdate(currentPrefs, buildCurrentSnapshot())
        }
    }

    override fun onDestroy() {
        resolveJob?.cancel()
        prewarmJob?.cancel()
        searchJob?.cancel()
        progressJob?.cancel()
        floatingController?.hide()
        floatingController = null
        mediaSession?.release()
        mediaSession = null
        exoPlayer?.release()
        exoPlayer = null
        isSessionActive = false
        FfMusicRuntimeBus.update {
            it.copy(
                sessionActive = false,
                isPlaying = false,
                isBuffering = false,
                isFloatingVisible = false
            )
        }
        scope.cancel()
        super.onDestroy()
    }

    private fun resolveStartIndex(targetTrackId: String?): Int {
        if (fullLibrary.isEmpty()) return 0
        if (!targetTrackId.isNullOrBlank()) {
            val found = fullLibrary.indexOfFirst { it.id == targetTrackId }
            if (found >= 0) return found
        }
        if (currentPrefs.shuffleEnabled) {
            return fullLibrary.indices.random()
        }
        return currentTrackIndex.coerceIn(0, fullLibrary.lastIndex)
    }

    private fun playTrackAt(index: Int, forceRefreshOnline: Boolean) {
        val list = fullLibrary
        if (list.isEmpty()) return
        val safeIdx = ((index % list.size) + list.size) % list.size
        val target = list[safeIdx]
        activeOnlineTrack = null
        currentTrackIndex = safeIdx
        currentTrackId = target.id

        resolveJob?.cancel()
        resolveJob = scope.launch {
            val needsOnlineLookup = target.localAudioUri.isNullOrBlank() &&
                (forceRefreshOnline || !target.isPlayable)

            if (needsOnlineLookup) {
                isResolvingOnline = true
                statusMessage = "Loading online…"
                publishStateAndRefreshUi()
            }

            val resolved = if (needsOnlineLookup) {
                FfOnlineMusicResolver.resolveAndCache(
                    context = applicationContext,
                    trackId = target.id,
                    forceRefresh = forceRefreshOnline
                ) ?: target
            } else {
                target
            }

            // Ensure session wasn't stopped or switched while resolving
            if (!isSessionActive || currentTrackId != target.id) return@launch

            val uriStr = resolved.playableUri
            if (uriStr.isNullOrBlank()) {
                consecutiveFailures++
                isResolvingOnline = false
                if (consecutiveFailures <= MAX_CONSECUTIVE_FAILURES && list.size > 1) {
                    statusMessage = "Not found online — skipping…"
                    publishStateAndRefreshUi()
                    delay(450L)
                    if (isSessionActive && currentTrackId == target.id) {
                        playTrackAt(nextTrackIndex(), forceRefreshOnline = false)
                    }
                } else {
                    statusMessage = "Online stream unavailable — check internet"
                    publishStateAndRefreshUi()
                }
                return@launch
            }

            val player = exoPlayer ?: return@launch
            val metaBuilder = MediaMetadata.Builder()
                .setTitle(resolved.title)
                .setArtist(resolved.displayArtist)
                .setAlbumTitle("FF Mode • ${resolved.sourceLabel}")
                .setIsPlayable(true)
            resolved.albumArtworkUrl?.takeIf { it.startsWith("https://", ignoreCase = true) }?.let { art ->
                metaBuilder.setArtworkUri(Uri.parse(art))
            }
            val item = MediaItem.Builder()
                .setMediaId(resolved.id)
                .setUri(uriStr)
                .setMediaMetadata(metaBuilder.build())
                .build()

            isResolvingOnline = false
            statusMessage = null
            player.setMediaItem(item)
            player.volume = computeEffectiveVolume(currentPrefs, latestVisionState)
            player.prepare()
            player.play()
            publishStateAndRefreshUi()

            // Pre-warm next 2 tracks silently into Room cache
            prewarmUpcomingTracks(safeIdx)
        }
    }

    private fun prewarmUpcomingTracks(fromIndex: Int) {
        val snapshot = fullLibrary
        if (snapshot.size < 2) return
        prewarmJob?.cancel()
        prewarmJob = scope.launch(Dispatchers.IO) {
            listOf(1, 2).forEach { offset ->
                val idx = (fromIndex + offset) % snapshot.size
                val next = snapshot[idx]
                if (!next.isPlayable) {
                    runCatching {
                        FfOnlineMusicResolver.resolveAndCache(applicationContext, next.id)
                    }
                }
            }
        }
    }

    private fun nextTrackIndex(): Int {
        if (fullLibrary.isEmpty()) return 0
        if (currentPrefs.shuffleEnabled && fullLibrary.size > 1) {
            var pick = fullLibrary.indices.random()
            if (pick == currentTrackIndex) pick = (pick + 1) % fullLibrary.size
            return pick
        }
        val next = currentTrackIndex + 1
        return if (next >= fullLibrary.size) {
            if (currentPrefs.repeatEnabled) 0 else fullLibrary.lastIndex
        } else {
            next
        }
    }

    override fun onTogglePlayPause() {
        val player = exoPlayer ?: return
        if (player.mediaItemCount == 0) {
            scope.launch {
                fullLibrary = FfMusicDatabase.getLibrary(applicationContext)
                isSessionActive = true
                playTrackAt(currentTrackIndex, forceRefreshOnline = false)
            }
            return
        }
        if (player.isPlaying) {
            player.pause()
        } else {
            if (player.playbackState == Player.STATE_IDLE || player.playbackState == Player.STATE_ENDED) {
                player.prepare()
            }
            player.play()
        }
        publishStateAndRefreshUi()
    }

    override fun onPrevious() {
        val player = exoPlayer ?: return
        if (player.currentPosition > 3_500L && player.mediaItemCount > 0) {
            player.seekTo(0L)
            publishStateAndRefreshUi()
            return
        }
        consecutiveFailures = 0
        playTrackAt(currentTrackIndex - 1, forceRefreshOnline = false)
    }

    override fun onNext() {
        consecutiveFailures = 0
        playTrackAt(nextTrackIndex(), forceRefreshOnline = false)
    }

    override fun onVolumeChanged(volume: Float) {
        val clamped = volume.coerceIn(0f, 1f)
        exoPlayer?.volume = clamped
        currentPrefs = currentPrefs.copy(musicVolume = clamped)
        scope.launch { FfMusicPreferencesStore.setMusicVolume(applicationContext, clamped) }
        publishStateAndRefreshUi(includeNotification = false)
    }

    override fun onStepVolume(delta: Float) {
        onVolumeChanged(currentPrefs.musicVolume + delta)
    }

    override fun onHideRequested() {
        scope.launch {
            FfMusicPreferencesStore.setIconHidden(applicationContext, true)
            floatingController?.hide()
            publishStateAndRefreshUi()
        }
    }

    override fun onPositionSaved(xFraction: Float, yFraction: Float) {
        currentPrefs = currentPrefs.copy(iconPosXFraction = xFraction, iconPosYFraction = yFraction)
        scope.launch {
            FfMusicPreferencesStore.setIconPosition(applicationContext, xFraction, yFraction)
        }
    }

    override fun onExpandedChanged(expanded: Boolean) {
        isOverlayExpanded = expanded
        publishStateAndRefreshUi(includeNotification = false)
    }

    private fun applyOptimisticPrefsAndPreview(
        status: String? = null,
        previewMs: Long = 4_000L,
        transform: (FfPreferencesState) -> FfPreferencesState
    ) {
        currentPrefs = transform(currentPrefs)
        if (status != null) {
            statusMessage = status
        }
        floatingController?.markManualHudPreview(previewMs)
        publishStateAndRefreshUi(includeNotification = false)
    }

    override fun onToggleCrosshair() {
        val next = !currentPrefs.crosshairEnabled
        applyOptimisticPrefsAndPreview(if (next) "Crosshair ON" else "Crosshair OFF") {
            it.copy(crosshairEnabled = next)
        }
        scope.launch {
            FfMusicPreferencesStore.setCrosshairEnabled(applicationContext, next)
        }
    }

    override fun onToggleTelemetryHud() {
        val next = !currentPrefs.telemetryHudEnabled
        applyOptimisticPrefsAndPreview(if (next) "FPS/Ping HUD ON" else "FPS/Ping HUD OFF") {
            it.copy(telemetryHudEnabled = next)
        }
        scope.launch {
            FfMusicPreferencesStore.setTelemetryHudEnabled(applicationContext, next)
        }
    }

    override fun onToggleDragArc() {
        val next = !currentPrefs.dragArcGuideEnabled
        applyOptimisticPrefsAndPreview(if (next) "Drag-Arc Guide ON" else "Drag-Arc Guide OFF") {
            it.copy(dragArcGuideEnabled = next)
        }
        scope.launch {
            FfMusicPreferencesStore.setDragArcGuideEnabled(applicationContext, next)
        }
    }

    override fun onToggleDragArcLock() {
        val next = !currentPrefs.dragArcUnlocked
        applyOptimisticPrefsAndPreview(if (next) "Drag green ring onto Fire Btn" else "Fire Ring Locked") {
            it.copy(dragArcUnlocked = next)
        }
        scope.launch {
            FfMusicPreferencesStore.setDragArcUnlocked(applicationContext, next)
        }
    }

    override fun onToggleLiveVision() {
        scope.launch {
            if (FfLiveVisionBus.state.value.isActive) {
                pendingManualSnapAfterVisionStart = false
                FfLiveVisionService.stop(applicationContext)
                statusMessage = "Live Aim Vision OFF"
            } else {
                if (!currentPrefs.dragArcGuideEnabled) {
                    currentPrefs = currentPrefs.copy(dragArcGuideEnabled = true)
                    FfMusicPreferencesStore.setDragArcGuideEnabled(applicationContext, true)
                }
                FfVisionConsentActivity.launch(applicationContext)
                statusMessage = "Confirm Screen Capture prompt…"
            }
            floatingController?.markManualHudPreview(3_500L)
            publishStateAndRefreshUi(includeNotification = false)
        }
    }

    override fun onToggleFootstepFocus() {
        val nextActive = !currentPrefs.footstepFocusActive
        val visionActive = FfLiveVisionBus.state.value.isActive
        val msg = when {
            !nextActive -> "Footstep Focus OFF"
            visionActive -> "Smart Footstep Auto-Duck ON"
            else -> "Footstep Clutch 12%"
        }
        applyOptimisticPrefsAndPreview(msg) {
            it.copy(footstepFocusActive = nextActive)
        }
        scope.launch {
            FfMusicPreferencesStore.toggleFootstepFocus(
                context = applicationContext,
                active = nextActive,
                smartAutoMode = visionActive
            )
            exoPlayer?.volume = computeEffectiveVolume(currentPrefs, latestVisionState)
        }
    }

    private fun computeEffectiveVolume(prefs: FfPreferencesState, vision: FfLiveVisionState): Float {
        if (prefs.footstepFocusActive && vision.isActive) {
            val safeBase = if (prefs.musicVolume > 0.18f) prefs.musicVolume else prefs.savedPreDuckVolume
            return if (vision.combatActive || vision.lowHpAlert || vision.flankAlert != FfRadarAlert.NONE) 0.12f else safeBase.coerceIn(0.20f, 1f)
        }
        return prefs.musicVolume.coerceIn(0f, 1f)
    }

    override fun onCycleEngagementRange() {
        val nextRange = currentPrefs.activeRange.next()
        applyOptimisticPrefsAndPreview("Range: ${nextRange.shortLabel}") {
            it.copy(activeRange = nextRange)
        }
        scope.launch {
            FfMusicPreferencesStore.setActiveRange(applicationContext, nextRange)
        }
    }

    override fun onCyclePlayStyle() {
        val nextStyle = currentPrefs.selectedPlayStyle.next()
        applyOptimisticPrefsAndPreview("${nextStyle.label}: ${nextStyle.cadenceCue}") {
            it.copy(selectedPlayStyle = nextStyle)
        }
        scope.launch {
            FfMusicPreferencesStore.setPlayStyleAndClaw(
                applicationContext,
                nextStyle,
                currentPrefs.selectedClawMode
            )
            recalculateAndSaveProfileWithTuning(
                tuningLevel = currentPrefs.matchTuningLevel,
                playStyleOverride = nextStyle
            )
        }
    }

    override fun onSelectTargetMovement(movement: FfTargetMovement) {
        applyOptimisticPrefsAndPreview("Target: ${movement.shortLabel}") {
            it.copy(targetMovement = movement)
        }
        scope.launch {
            FfMusicPreferencesStore.setTargetMovement(applicationContext, movement)
        }
    }

    override fun onAdjustMatchTuning(deltaStep: Int) {
        val predicted = (currentPrefs.matchTuningLevel + deltaStep).coerceIn(-6, 6)
        applyOptimisticPrefsAndPreview(if (deltaStep > 0) "Chest Fix ($predicted)" else "Over Fix ($predicted)") {
            it.copy(matchTuningLevel = predicted)
        }
        scope.launch {
            val newLevel = FfMusicPreferencesStore.adjustMatchTuningLevel(applicationContext, deltaStep)
            currentPrefs = currentPrefs.copy(matchTuningLevel = newLevel)
            val updated = recalculateAndSaveProfileWithTuning(newLevel)
            statusMessage = if (deltaStep > 0) {
                "Chest Fix: Gen ${updated.general} • RD ${updated.redDot}"
            } else {
                "Over Fix: Gen ${updated.general} • RD ${updated.redDot}"
            }
            floatingController?.markManualHudPreview(4_000L)
            publishStateAndRefreshUi(includeNotification = false)
        }
    }

    override fun onResetMatchTuning() {
        applyOptimisticPrefsAndPreview("Match Tune Reset (0)") {
            it.copy(matchTuningLevel = 0)
        }
        scope.launch {
            FfMusicPreferencesStore.resetMatchTuningLevel(applicationContext)
            val updated = recalculateAndSaveProfileWithTuning(0)
            statusMessage = "Match Tune Reset (Gen ${updated.general})"
            floatingController?.markManualHudPreview(4_000L)
            publishStateAndRefreshUi(includeNotification = false)
        }
    }

    private suspend fun recalculateAndSaveProfileWithTuning(
        tuningLevel: Int,
        playStyleOverride: FfPlayStyle? = null
    ): FfSensitivityProfile {
        val metrics = FfHardwareInspector.readHardwareMetrics(applicationContext)
        val saved = FfSensitivityCalculator.deserializeProfile(currentPrefs.savedSensitivityJson)
        val resolvedStyle = playStyleOverride ?: saved?.playStyle ?: currentPrefs.selectedPlayStyle
        val updated = FfSensitivityCalculator.calculateProfile(
            metrics = metrics,
            swipes = emptyList(),
            playStyle = resolvedStyle,
            clawMode = saved?.clawMode ?: currentPrefs.selectedClawMode,
            activeRange = currentPrefs.activeRange,
            matchTuningLevel = tuningLevel,
            customFireButtonPct = currentPrefs.customFireButtonPct
        )
        FfMusicPreferencesStore.saveSensitivityProfile(applicationContext, updated)
        return updated
    }

    override fun onToggleCooldownHud() {
        val next = !currentPrefs.cooldownHudEnabled
        applyOptimisticPrefsAndPreview(if (next) "Skill Timer ON" else "Skill Timer OFF") {
            it.copy(cooldownHudEnabled = next)
        }
        scope.launch {
            FfMusicPreferencesStore.setCooldownHudEnabled(applicationContext, next)
        }
    }

    override fun onDragArcPositionSaved(xFraction: Float, yFraction: Float) {
        currentPrefs = currentPrefs.copy(
            dragArcXFraction = xFraction.coerceIn(0.05f, 0.95f),
            dragArcYFraction = yFraction.coerceIn(0.20f, 0.92f)
        )
        scope.launch {
            FfMusicPreferencesStore.setDragArcPosition(applicationContext, xFraction, yFraction)
        }
    }

    override fun onAutoLocateFireButton() {
        if (!currentPrefs.dragArcGuideEnabled) {
            currentPrefs = currentPrefs.copy(dragArcGuideEnabled = true)
            scope.launch { FfMusicPreferencesStore.setDragArcGuideEnabled(applicationContext, true) }
        }
        if (!FfLiveVisionBus.state.value.isActive) {
            pendingManualSnapAfterVisionStart = true
            statusMessage = "Allow Screen Capture to auto-find Fire Btn"
            floatingController?.markManualHudPreview(4_000L)
            publishStateAndRefreshUi(includeNotification = false)
            FfVisionConsentActivity.launch(applicationContext)
            return
        }
        statusMessage = "Scanning screen for Fire Button…"
        isOverlayExpanded = false
        floatingController?.collapseForCleanScan()
        floatingController?.markManualHudPreview(4_000L)
        publishStateAndRefreshUi(includeNotification = false)
        scope.launch {
            delay(220L)
            FfLiveVisionService.requestAutoLocateFireButton(applicationContext, manual = true)
        }
    }

    override fun onToggleCombatCleanMode() {
        val next = !currentPrefs.combatCleanMode
        applyOptimisticPrefsAndPreview(if (next) "Clean Combat HUD ON" else "Full HUD Always") {
            it.copy(combatCleanMode = next)
        }
        scope.launch {
            FfMusicPreferencesStore.setCombatCleanMode(applicationContext, next)
        }
    }

    override fun onApplyMatchReportDelta(deltaStep: Int) {
        scope.launch {
            val updated = FfMusicPreferencesStore.applySensitivityDeltaFromReport(
                context = applicationContext,
                generalDelta = deltaStep,
                markReportApplied = true
            )
            currentPrefs = currentPrefs.copy(
                savedSensitivityJson = FfSensitivityCalculator.serializeProfile(updated)
            )
            FfLiveVisionBus.lastMatchReport.value?.let { rep ->
                FfLiveVisionBus.emitMatchReport(
                    rep.copy(
                        currentGeneral = updated.general,
                        currentRedDot = updated.redDot,
                        currentScope2x = updated.scope2x,
                        currentScope4x = updated.scope4x,
                        currentSniperScope = updated.sniperScope,
                        currentFreeLook = updated.freeLook,
                        applied = true
                    )
                )
            }
            statusMessage = "Confirmed Gen ${updated.general} • RD ${updated.redDot}"
            floatingController?.markManualHudPreview(4_000L)
            publishStateAndRefreshUi(includeNotification = false)
        }
    }

    override fun onDismissMatchReport() {
        FfLiveVisionBus.dismissMatchReport()
    }

    override fun onSearchOnline(query: String) {
        val cleaned = query.trim()
        if (cleaned.length < 2) return
        searchJob?.cancel()
        floatingController?.showSearchResults(cleaned, emptyList(), isLoading = true, errorMsg = null)
        searchJob = scope.launch {
            val hits = runCatching {
                FfOnlineMusicResolver.searchOnlinePhonks(cleaned, limit = 10)
            }.getOrElse {
                floatingController?.showSearchResults(
                    query = cleaned,
                    results = emptyList(),
                    isLoading = false,
                    errorMsg = "Network error — check internet"
                )
                return@launch
            }
            floatingController?.showSearchResults(
                query = cleaned,
                results = hits,
                isLoading = false,
                errorMsg = null
            )
        }
    }

    override fun onPlayOnlineCandidate(candidate: FfOnlineCandidate, saveToDb: Boolean) {
        if (!FfAudioMatcher.isAllowedStreamUrl(candidate.streamUrl)) {
            statusMessage = "Stream link not playable"
            publishStateAndRefreshUi()
            return
        }
        resolveJob?.cancel()
        scope.launch {
            val prefs = FfMusicPreferencesStore.getSnapshot(applicationContext)
            currentPrefs = prefs
            isSessionActive = true
            consecutiveFailures = 0
            if (prefs.isIconHidden) {
                FfMusicPreferencesStore.setIconHidden(applicationContext, false)
            }

            val trackToPlay = if (saveToDb) {
                val saved = FfMusicDatabase.saveOnlineCandidate(applicationContext, candidate)
                fullLibrary = FfMusicDatabase.getLibrary(applicationContext)
                currentTrackIndex = fullLibrary.indexOfFirst { it.id == saved.id }.coerceAtLeast(0)
                activeOnlineTrack = null
                currentTrackId = saved.id
                statusMessage = "Saved to FF DB!"
                saved
            } else {
                val temp = FfMusicTrack(
                    id = FfOnlineMusicResolver.buildCustomTrackId(candidate),
                    number = 0,
                    title = candidate.title.trim(),
                    artist = candidate.artist.trim(),
                    category = FfMusicCategory.MORE_GAMING_BEATS,
                    albumArtworkUrl = candidate.artworkUrl,
                    licensedStreamUrl = candidate.streamUrl,
                    isVerified = true,
                    durationMillis = candidate.durationMs,
                    sourceLabel = candidate.sourceLabel
                )
                activeOnlineTrack = temp
                currentTrackId = temp.id
                statusMessage = "Playing from ${candidate.sourceLabel}"
                temp
            }

            val player = exoPlayer ?: return@launch
            val metaBuilder = MediaMetadata.Builder()
                .setTitle(trackToPlay.title)
                .setArtist(trackToPlay.displayArtist)
                .setAlbumTitle("FF Mode • ${candidate.sourceLabel}")
                .setIsPlayable(true)
            trackToPlay.albumArtworkUrl?.takeIf { it.startsWith("https://", ignoreCase = true) }?.let { art ->
                metaBuilder.setArtworkUri(Uri.parse(art))
            }
            val item = MediaItem.Builder()
                .setMediaId(trackToPlay.id)
                .setUri(candidate.streamUrl)
                .setMediaMetadata(metaBuilder.build())
                .build()

            isResolvingOnline = false
            player.setMediaItem(item)
            player.volume = computeEffectiveVolume(currentPrefs, latestVisionState)
            player.prepare()
            player.play()
            publishStateAndRefreshUi()
        }
    }

    private fun stopFfSession() {
        resolveJob?.cancel()
        prewarmJob?.cancel()
        searchJob?.cancel()
        activeOnlineTrack = null
        isSessionActive = false
        isResolvingOnline = false
        hasAutoPromptedVisionThisSession = false
        pendingManualSnapAfterVisionStart = false
        previewHudUntilMs = 0L
        exoPlayer?.pause()
        exoPlayer?.stop()
        floatingController?.hide()
        FfLiveVisionService.stop(applicationContext)
        statusMessage = null
        FfMusicRuntimeBus.update {
            it.copy(
                sessionActive = false,
                isPlaying = false,
                isBuffering = false,
                isFloatingVisible = false,
                statusMessage = null
            )
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun buildCurrentSnapshot(): FfPlaybackSnapshot {
        val player = exoPlayer
        val activeTrack = activeOnlineTrack?.takeIf { it.id == currentTrackId }
            ?: currentTrackId?.let { id -> fullLibrary.firstOrNull { it.id == id } }
            ?: fullLibrary.getOrNull(currentTrackIndex)
        val dur = player?.duration?.takeIf { it > 0L } ?: activeTrack?.durationMillis ?: 0L
        val pos = player?.currentPosition?.coerceAtLeast(0L) ?: 0L
        val hasOverlay = FfPermissionHelper.hasOverlayPermission(this)
        val attachError = floatingController?.getOverlayError()
        val isVisible = isSessionActive && !currentPrefs.isIconHidden && hasOverlay && attachError == null
        return FfPlaybackSnapshot(
            sessionActive = isSessionActive,
            isPlaying = player?.isPlaying == true,
            isBuffering = isResolvingOnline || player?.playbackState == Player.STATE_BUFFERING,
            currentTrack = activeTrack,
            currentPositionMs = if (dur > 0L) pos.coerceAtMost(dur) else pos,
            durationMs = dur,
            musicVolume = currentPrefs.musicVolume,
            isFloatingVisible = isVisible,
            isExpanded = isOverlayExpanded,
            statusMessage = statusMessage,
            linkedTrackCount = fullLibrary.count { it.isPlayable },
            totalTrackCount = fullLibrary.size,
            freeFireDetected = FfMusicRuntimeBus.snapshot.value.freeFireDetected,
            detectedPackage = FfMusicRuntimeBus.snapshot.value.detectedPackage,
            monitorServiceRunning = FfMusicRuntimeBus.snapshot.value.monitorServiceRunning,
            hasOverlayPermission = hasOverlay,
            overlayAttachError = attachError,
            previewHudUntilMs = previewHudUntilMs
        )
    }

    private fun publishStateAndRefreshUi(includeNotification: Boolean = true) {
        val snap = buildCurrentSnapshot()
        FfMusicRuntimeBus.update { snap }
        if (isSessionActive) {
            floatingController?.showOrUpdate(currentPrefs, snap)
            if (includeNotification) updatePlaybackNotification(snap)
        } else {
            floatingController?.hide()
        }
    }

    private fun startForegroundWithNotification() {
        val notif = buildPlaybackNotification(buildCurrentSnapshot())
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    FfMusicRuntimeBus.NOTIF_PLAYBACK_ID,
                    notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                )
            } else {
                startForeground(FfMusicRuntimeBus.NOTIF_PLAYBACK_ID, notif)
            }
        }
    }

    private fun updatePlaybackNotification(snapshot: FfPlaybackSnapshot) {
        if (!FfPermissionHelper.hasNotificationPermission(this)) return
        runCatching {
            NotificationManagerCompat.from(this)
                .notify(FfMusicRuntimeBus.NOTIF_PLAYBACK_ID, buildPlaybackNotification(snapshot))
        }
    }

    private fun buildPlaybackNotification(snapshot: FfPlaybackSnapshot): android.app.Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            putExtra(FfMusicRuntimeBus.EXTRA_OPEN_FF_MUSIC_SETTINGS, true)
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            REQ_OPEN_UI,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = if (!snapshot.hasOverlayPermission) {
            "Action Needed: Allow Overlay"
        } else {
            snapshot.currentTrack?.title ?: "Naxora FF Music"
        }
        val body = when {
            !snapshot.hasOverlayPermission ->
                "Tap Allow Overlay to show the floating N icon & Pro HUD in Free Fire"
            !snapshot.overlayAttachError.isNullOrBlank() ->
                "Overlay blocked: ${snapshot.overlayAttachError}"
            else -> snapshot.statusMessage
                ?: snapshot.currentTrack?.displayArtist
                ?: "${snapshot.totalTrackCount} FF tracks ready"
        }

        val builder = NotificationCompat.Builder(this, FfMusicRuntimeBus.CHANNEL_PLAYBACK_ID)
            .setSmallIcon(R.drawable.ic_music_note)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(openPending)
            .setOngoing(true)
            .setSilent(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(0, "Prev", servicePendingIntent(ACTION_PREV, REQ_PREV))
            .addAction(
                0,
                if (snapshot.isPlaying) "Pause" else "Play",
                servicePendingIntent(ACTION_TOGGLE_PLAY_PAUSE, REQ_TOGGLE)
            )
            .addAction(0, "Next", servicePendingIntent(ACTION_NEXT, REQ_NEXT))

        if (!snapshot.hasOverlayPermission) {
            val allowPi = PendingIntent.getActivity(
                this,
                REQ_ALLOW_OVERLAY,
                FfPermissionHelper.buildOverlayPermissionIntent(this),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "Allow Overlay", allowPi)
        } else if (currentPrefs.isIconHidden) {
            builder.addAction(0, "Show Icon", servicePendingIntent(ACTION_SHOW_ICON, REQ_ICON))
        } else {
            builder.addAction(0, "Stop", servicePendingIntent(ACTION_STOP_FF_SESSION, REQ_STOP))
        }
        return builder.build()
    }

    private fun servicePendingIntent(action: String, reqCode: Int): PendingIntent {
        val intent = Intent(this, FfMusicPlaybackService::class.java).apply {
            this.action = action
        }
        return PendingIntent.getService(
            this,
            reqCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun cancelDetectedNotification() {
        runCatching {
            NotificationManagerCompat.from(this).cancel(FfMusicRuntimeBus.NOTIF_DETECTED_ID)
        }
    }

    companion object {
        const val ACTION_START_FF_MUSIC = "${BuildConfig.APPLICATION_ID}.ffmusic.ACTION_START_FF_MUSIC"
        const val ACTION_TOGGLE_PLAY_PAUSE = "${BuildConfig.APPLICATION_ID}.ffmusic.ACTION_TOGGLE_PLAY_PAUSE"
        const val ACTION_NEXT = "${BuildConfig.APPLICATION_ID}.ffmusic.ACTION_NEXT"
        const val ACTION_PREV = "${BuildConfig.APPLICATION_ID}.ffmusic.ACTION_PREV"
        const val ACTION_VOL_UP = "${BuildConfig.APPLICATION_ID}.ffmusic.ACTION_VOL_UP"
        const val ACTION_VOL_DOWN = "${BuildConfig.APPLICATION_ID}.ffmusic.ACTION_VOL_DOWN"
        const val ACTION_HIDE_ICON = "${BuildConfig.APPLICATION_ID}.ffmusic.ACTION_HIDE_ICON"
        const val ACTION_SHOW_ICON = "${BuildConfig.APPLICATION_ID}.ffmusic.ACTION_SHOW_ICON"
        const val ACTION_STOP_FF_SESSION = "${BuildConfig.APPLICATION_ID}.ffmusic.ACTION_STOP_FF_SESSION"
        const val ACTION_PLAY_ONLINE_CANDIDATE = "${BuildConfig.APPLICATION_ID}.ffmusic.ACTION_PLAY_ONLINE_CANDIDATE"
        const val ACTION_PREVIEW_HUD = "${BuildConfig.APPLICATION_ID}.ffmusic.ACTION_PREVIEW_HUD"
        const val EXTRA_TRACK_ID = "extra_ff_track_id"
        const val EXTRA_PREVIEW_OVERLAY_ONLY = "extra_ff_preview_overlay_only"
        const val EXTRA_ONLINE_TITLE = "extra_ff_online_title"
        const val EXTRA_ONLINE_ARTIST = "extra_ff_online_artist"
        const val EXTRA_ONLINE_STREAM_URL = "extra_ff_online_stream_url"
        const val EXTRA_ONLINE_ARTWORK_URL = "extra_ff_online_artwork_url"
        const val EXTRA_ONLINE_DURATION_MS = "extra_ff_online_duration_ms"
        const val EXTRA_ONLINE_SOURCE_LABEL = "extra_ff_online_source_label"
        const val EXTRA_ONLINE_SAVE_TO_DB = "extra_ff_online_save_to_db"

        private const val MAX_CONSECUTIVE_FAILURES = 5

        private const val REQ_OPEN_UI = 7301
        private const val REQ_PREV = 7302
        private const val REQ_TOGGLE = 7303
        private const val REQ_NEXT = 7304
        private const val REQ_ICON = 7305
        private const val REQ_STOP = 7306
        private const val REQ_ALLOW_OVERLAY = 7307

        fun startMusic(
            context: Context,
            trackId: String? = null,
            previewOverlayOnly: Boolean = false
        ): Boolean {
            return runCatching {
                val intent = Intent(context, FfMusicPlaybackService::class.java).apply {
                    action = ACTION_START_FF_MUSIC
                    trackId?.let { putExtra(EXTRA_TRACK_ID, it) }
                    putExtra(EXTRA_PREVIEW_OVERLAY_ONLY, previewOverlayOnly)
                }
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrElse { err ->
                FfMusicRuntimeBus.update {
                    it.copy(statusMessage = "FF player start blocked: ${err.javaClass.simpleName}")
                }
                false
            }
        }

        fun startPreviewHud(context: Context): Boolean {
            return runCatching {
                val intent = Intent(context, FfMusicPlaybackService::class.java).apply {
                    action = ACTION_PREVIEW_HUD
                }
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrElse { err ->
                FfMusicRuntimeBus.update {
                    it.copy(statusMessage = "Overlay preview blocked: ${err.javaClass.simpleName}")
                }
                false
            }
        }

        fun startOnlineCandidate(
            context: Context,
            candidate: FfOnlineCandidate,
            saveToDb: Boolean = false
        ): Boolean {
            return runCatching {
                val intent = Intent(context, FfMusicPlaybackService::class.java).apply {
                    action = ACTION_PLAY_ONLINE_CANDIDATE
                    putExtra(EXTRA_ONLINE_TITLE, candidate.title)
                    putExtra(EXTRA_ONLINE_ARTIST, candidate.artist)
                    putExtra(EXTRA_ONLINE_STREAM_URL, candidate.streamUrl)
                    candidate.artworkUrl?.let { putExtra(EXTRA_ONLINE_ARTWORK_URL, it) }
                    putExtra(EXTRA_ONLINE_DURATION_MS, candidate.durationMs)
                    putExtra(EXTRA_ONLINE_SOURCE_LABEL, candidate.sourceLabel)
                    putExtra(EXTRA_ONLINE_SAVE_TO_DB, saveToDb)
                }
                ContextCompat.startForegroundService(context, intent)
                true
            }.getOrElse { err ->
                FfMusicRuntimeBus.update {
                    it.copy(statusMessage = "Online stream start blocked: ${err.javaClass.simpleName}")
                }
                false
            }
        }

        fun sendAction(context: Context, action: String) {
            runCatching {
                val intent = Intent(context, FfMusicPlaybackService::class.java).apply {
                    this.action = action
                }
                context.startService(intent)
            }
        }

        fun stopSessionSafely(context: Context) {
            runCatching {
                context.stopService(Intent(context, FfMusicPlaybackService::class.java))
            }
        }
    }
}
