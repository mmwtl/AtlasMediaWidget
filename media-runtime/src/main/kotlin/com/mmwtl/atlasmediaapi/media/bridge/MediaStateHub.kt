package com.mmwtl.atlasmediaapi.media.bridge

import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.net.Uri
import com.geely.lib.oneosapi.mediacenter.bean.Frequency
import com.geely.lib.oneosapi.mediacenter.bean.MediaData
import com.geely.lib.oneosapi.mediacenter.constant.MediaCenterConstant
import com.autolink.carplay.common.data.iap.NowPlayingInfo
import com.mmwtl.atlasmediaapi.R
import com.mmwtl.atlasmediaapi.media.usb.UsbArtworkResolver
import timber.log.Timber
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/** Reduces Android MediaSession and OneOS callbacks into the single public snapshot. */
class MediaStateHub(
    private val context: Context,
    private val repository: MediaStateRepository,
    private val artworkRepository: ArtworkRepository,
    private val radioCatalogRepository: RadioCatalogRepository? = null,
    private val clusterMediaBridge: com.mmwtl.atlasmediaapi.media.cluster.ClusterMediaBridge? = null,
    private val onActiveSourceLost: (lostSource: BridgeAudioSource, wasPlaying: Boolean) -> Unit = { _, _ -> },
    /** Whether PLAY can start the configured Online player after its session is gone. */
    private val canStartOnlinePlayer: () -> Boolean = { false },
    /** Called when an OHU session vanishes while projection is still advertised, to bound the wait for disconnect. */
    private val onOpenHeadunitSessionVanished: () -> Unit = {},
    /** Normalizes track artwork; the repository unless a test observes the requests. */
    private val trackArtworkNormalizer: ArtworkNormalizer = artworkRepository,
    private val onOnlineInterrupted: (String?) -> Unit = {},
) {
    private data class CachedRadioArtwork(
        val mediaId: String,
        val token: String,
        val uri: String,
    )

    private val latestArtworkRequest = AtomicLong()
    // Guarded by mediaCallbackLock: the artwork input last sent for normalization.
    private var artworkRequestKey = ""
    private var artworkRequestBitmap: android.graphics.Bitmap? = null
    private var artworkRequestId = 0L
    private val cachedRadioArtwork = AtomicReference<CachedRadioArtwork?>()
    // Guarded by mediaCallbackLock: the catalog generation the radio artwork was resolved from.
    private var radioCatalogGeneration: Long? = null
    private val onlineSourcePolicy = OnlineMediaSourcePolicy()
    private val cpaaArtworkFallback = CpaaArtworkFallback(repository, artworkRepository)
    private val usbArtworkResolver = UsbArtworkResolver(context)
    private val mediaCallbackLock = Any()
    private data class PendingSourceTransition(
        val generation: Long,
        val target: BridgeAudioSource,
        val displayTarget: BridgeAudioSource = target,
    )

    private var nextSourceTransitionGeneration = 0L
    private var pendingSourceTransition: PendingSourceTransition? = null
    @Volatile private var carPlayConnected = false
    private var nativeAndroidAuto = false
    private var carPlaySessionKnown = false

    fun onProjectionDevice(state: MediaCenterConstant.DeviceState) = synchronized(mediaCallbackLock) {
        nativeAndroidAuto = state == MediaCenterConstant.DeviceState.DEVICE_CPAA_CONNECTED_AA
        onCarPlayConnection(state == MediaCenterConstant.DeviceState.DEVICE_CPAA_CONNECTED_CP)
    }

    fun isCarPlayConfirmed() = carPlayConnected

    fun onAndroidAutoSession(available: Boolean) {
        if (repository.snapshot().sources.any { it.id == BridgeAudioSource.ANDROID_AUTO.name && it.available == available }) return
        repository.update { before ->
            before.copy(sources = before.sources.map {
                if (it.id == BridgeAudioSource.ANDROID_AUTO.name) it.copy(connected = available, available = available)
                else it
            })
        }
    }

    fun onCarPlayConnection(connected: Boolean) = synchronized(mediaCallbackLock) {
        carPlaySessionKnown = true
        if (carPlayConnected == connected || connected && nativeAndroidAuto) return@synchronized
        carPlayConnected = connected
        repository.update { before ->
            val updated = before.copy(sources = before.sources.map {
                if (it.id == BridgeAudioSource.CARPLAY.name) it.copy(connected = connected, available = connected)
                else it
            })
            when {
                before.audioSource != BridgeAudioSource.CPAA.name || isOpenHeadunitPackage(before.ownerPackage) -> updated
                connected -> updated.copy(ownerPackage = CARPLAY_MEDIA_SESSION_PACKAGE)
                else -> updated.withoutMedia().copy(
                    ownerPackage = "", ownerApp = "", artworkUri = "", artworkRevision = updated.artworkRevision + 1,
                )
            }
        }
        if (repository.snapshot().audioSource == BridgeAudioSource.CPAA.name) cpaaArtworkFallback.onBridgeStateChanged()
    }

    private var oneOsCpaaAvailability: Pair<Boolean, Boolean> = false to false
    private val reportedLostSources = mutableSetOf<BridgeAudioSource>()
    private var lastPlayingRealtimeMs: Long = 0L
    // Projection and playback ownership outlive the card's track metadata.
    private var openHeadunitProjecting = false
    private var openHeadunitEnded = false
    private var openHeadunitEndedAtMs: Long? = null
    private var openHeadunitWasPlaying: Boolean? = null
    private var openHeadunitStoppedPlayingAtMs: Long? = null
    private var openHeadunitSpontaneousBtAtMs: Long? = null
    private var lastRadioFrequency: Frequency? = null
    private var lastRadioPlaying: Boolean = false
    private var hasRadioState: Boolean = false

    private fun markPlayingIfActive(isPlaying: Boolean) {
        if (isPlaying) {
            lastPlayingRealtimeMs = android.os.SystemClock.elapsedRealtime()
        }
    }

    fun onBackendConnecting() {
        repository.update {
            it.copy(
                backendConnected = false,
                backendErrorCode = MediaBridgeContract.BackendError.CONNECTING,
                backendErrorMessage = "OneOS MediaCenter connecting",
            )
        }
        cpaaArtworkFallback.onBridgeStateChanged()
    }

    fun onBackendConnected(
        audioSource: MediaCenterConstant.AudioSource,
        appSource: MediaCenterConstant.AppSource,
        availability: Map<BridgeAudioSource, Pair<Boolean, Boolean>>,
    ) {
        synchronized(mediaCallbackLock) {
            onBackendConnectedLocked(audioSource, appSource, availability)
        }
        cpaaArtworkFallback.onBridgeStateChanged()
    }

    private fun onBackendConnectedLocked(
        audioSource: MediaCenterConstant.AudioSource,
        appSource: MediaCenterConstant.AppSource,
        availability: Map<BridgeAudioSource, Pair<Boolean, Boolean>>,
    ) {
        val selected = audioSource.toBridgeSource()
        if (selected == BridgeAudioSource.BT && openHeadunitWasPlaying != null) {
            if (openHeadunitSpontaneousBtAtMs == null) {
                openHeadunitSpontaneousBtAtMs = android.os.SystemClock.elapsedRealtime()
            }
        } else if (selected !in OPEN_HEADUNIT_COMPATIBLE_SOURCES) {
            clearOpenHeadunitPlayback()
        }
        availability[BridgeAudioSource.CPAA]?.let { oneOsCpaaAvailability = it }
        reportedLostSources.remove(selected)
        clusterMediaBridge?.setActiveSource(selected)
        onlineSourcePolicy.onAudioSource(selected)
        val snapshotBefore = repository.snapshot()
        val sourceChanged = snapshotBefore.effectiveOneOsSourceName() != selected.name
        if (sourceChanged) latestArtworkRequest.incrementAndGet()
        repository.update { before ->
            val keepOpenHeadunit = !sourceChanged &&
                selected == BridgeAudioSource.ONLINE &&
                isOpenHeadunitPackage(before.ownerPackage)
            val displaySelected = if (keepOpenHeadunit) BridgeAudioSource.CPAA else selected
            val newArtworkUri = if (sourceChanged) "" else before.artworkUri
            // A source selected while OneOS was away starts without the previous source's track.
            (if (sourceChanged) before.withoutMedia() else before).copy(
                backendConnected = true,
                backendErrorCode = MediaBridgeContract.BackendError.NONE,
                backendErrorMessage = "",
                audioSource = displaySelected.name,
                appSource = appSource.name,
                ownerPackage = if (sourceChanged) ownerPackageFor(selected) else before.ownerPackage,
                ownerApp = if (sourceChanged) ownerLabelFor(selected) else before.ownerApp,
                capabilities = if (sourceChanged) displaySelected.defaultCapabilities() else before.capabilities,
                sources = before.sources.map { source ->
                    val state = availability[runCatching {
                        BridgeAudioSource.valueOf(source.id)
                    }.getOrDefault(BridgeAudioSource.UNKNOWN)]
                    val isOpenHeadunitCpaa = keepOpenHeadunit && source.id == BridgeAudioSource.CPAA.name
                    source.copy(
                        connected = if (isOpenHeadunitCpaa) true else (state?.first ?: source.connected),
                        available = if (isOpenHeadunitCpaa) true else (state?.second ?: source.available),
                        selected = source.id == displaySelected.name,
                    )
                },
                artworkUri = newArtworkUri,
                artworkRevision = if (newArtworkUri != before.artworkUri && (sourceChanged || newArtworkUri.isNotBlank())) {
                    before.artworkRevision + 1L
                } else before.artworkRevision,
            )
        }
    }

    fun onBackendDisconnected(message: String) {
        synchronized(mediaCallbackLock) {
            onOnlineInterrupted(null)
            clusterMediaBridge?.setActiveSource(null)
            carPlaySessionKnown = false
            nativeAndroidAuto = false
            carPlayConnected = false
            oneOsCpaaAvailability = false to false
            val before = repository.snapshot()
            val preserveAndroidOnline = before.effectiveOneOsSourceName() == BridgeAudioSource.ONLINE.name &&
                before.ownerPackage.isNotBlank() &&
                !onlineSourcePolicy.acceptOneOs(BridgeAudioSource.ONLINE, meaningful = true)
            if (!preserveAndroidOnline) {
                latestArtworkRequest.incrementAndGet()
                onlineSourcePolicy.onSessionGone()
            }
            repository.update {
                val base = if (preserveAndroidOnline) it else it.copy(
                    ownerPackage = "",
                    ownerApp = "",
                    mediaId = "",
                    title = "",
                    artist = "",
                    album = "",
                    duration = -1L,
                    position = -1L,
                    updateElapsedRealtime = 0L,
                    speed = 0f,
                    playbackState = PlaybackState.STATE_NONE,
                    playbackErrorCode = 0,
                    playbackErrorMessage = "",
                    playbackActions = 0L,
                    capabilities = MediaCapabilities.SET_SOURCE,
                    artworkUri = "",
                    artworkRevision = if (it.artworkUri.isNotBlank()) it.artworkRevision + 1L else it.artworkRevision,
                )
                base.copy(
                    backendConnected = false,
                    backendErrorCode = MediaBridgeContract.BackendError.ONE_OS_DISCONNECTED,
                    backendErrorMessage = message,
                    sources = it.sources.map { source ->
                        source.copy(
                            connected = false,
                            available = false,
                            selected = preserveAndroidOnline && source.id == base.audioSource,
                        )
                    },
                )
            }
            if (!preserveAndroidOnline) cpaaArtworkFallback.onBridgeStateChanged()
        }
    }

    fun onSourceChanged(
        audioSource: MediaCenterConstant.AudioSource,
        appSource: MediaCenterConstant.AppSource,
    ) {
        synchronized(mediaCallbackLock) {
            val selected = audioSource.toBridgeSource()
            val pending = pendingSourceTransition
            if (pending != null && pending.target != selected) return
            val previous = repository.snapshot()
            if (selected != BridgeAudioSource.ONLINE && (pending != null || selected != BridgeAudioSource.BT)) {
                onOnlineInterrupted(null)
            } else if (selected == BridgeAudioSource.BT &&
                previous.audioSource == BridgeAudioSource.ONLINE.name &&
                previous.playbackState == PlaybackState.STATE_PLAYING && previous.ownerPackage.isNotBlank() &&
                !isOpenHeadunitPackage(previous.ownerPackage)
            ) {
                onOnlineInterrupted(previous.ownerPackage)
            }
            if (pending?.target == selected) pendingSourceTransition = null
            if (selected == BridgeAudioSource.BT && pending == null && openHeadunitWasPlaying != null) {
                // OneOS may jump to BT moments before OHU's disconnect broadcast arrives; keep OHU
                // ownership briefly so disconnect can still trigger BT autoplay if needed.
                if (openHeadunitSpontaneousBtAtMs == null) {
                    openHeadunitSpontaneousBtAtMs = android.os.SystemClock.elapsedRealtime()
                }
            } else if (selected !in OPEN_HEADUNIT_COMPATIBLE_SOURCES) {
                clearOpenHeadunitPlayback()
            }
            reportedLostSources.remove(selected)
            if (pending?.displayTarget == BridgeAudioSource.ANDROID_AUTO) {
                reportedLostSources.remove(BridgeAudioSource.ANDROID_AUTO)
            }
            clusterMediaBridge?.setActiveSource(selected)
            onlineSourcePolicy.onAudioSource(selected)
            repository.update { before ->
                val keepOpenHeadunit = selected == BridgeAudioSource.ONLINE &&
                    pending?.displayTarget != BridgeAudioSource.ONLINE &&
                    isOpenHeadunitPackage(before.ownerPackage)
                val displaySelected = if (keepOpenHeadunit) BridgeAudioSource.CPAA else selected
                val sourceChanged = before.effectiveOneOsSourceName() != selected.name ||
                    before.audioSource != displaySelected.name
                val newArtworkUri = if (sourceChanged) "" else before.artworkUri
                (if (sourceChanged) before.withoutMedia() else before).copy(
                    audioSource = displaySelected.name,
                    appSource = appSource.name,
                    sources = before.sources.map { source ->
                        when (source.id) {
                            BridgeAudioSource.CPAA.name -> source.copy(
                                connected = if (keepOpenHeadunit) true else oneOsCpaaAvailability.first,
                                available = if (keepOpenHeadunit) true else oneOsCpaaAvailability.second,
                                selected = displaySelected == BridgeAudioSource.CPAA,
                            )
                            else -> source.copy(selected = source.id == displaySelected.name)
                        }
                    },
                    ownerPackage = if (sourceChanged) ownerPackageFor(selected) else before.ownerPackage,
                    ownerApp = if (sourceChanged) ownerLabelFor(selected) else before.ownerApp,
                    capabilities = if (sourceChanged) displaySelected.defaultCapabilities() else before.capabilities,
                    artworkUri = newArtworkUri,
                    artworkRevision = if (
                        newArtworkUri != before.artworkUri && (sourceChanged || newArtworkUri.isNotBlank())
                    ) {
                        before.artworkRevision + 1L
                    } else before.artworkRevision,
                )
            }
            cpaaArtworkFallback.onBridgeStateChanged()
            if (repository.snapshot().artworkUri.isBlank()) latestArtworkRequest.incrementAndGet()
            if (selected == BridgeAudioSource.RADIO && hasRadioState) {
                onOneOsRadioStateLocked(lastRadioFrequency, lastRadioPlaying)
            }
        }
    }

    internal fun beginSourceTransition(
        target: BridgeAudioSource,
        displayTarget: BridgeAudioSource = target,
    ): Long =
        synchronized(mediaCallbackLock) {
            nextSourceTransitionGeneration++
            val generation = nextSourceTransitionGeneration
            pendingSourceTransition = PendingSourceTransition(generation, target, displayTarget)
            if (displayTarget != BridgeAudioSource.ANDROID_AUTO) {
                clearOpenHeadunitPlayback()
            } else {
                openHeadunitEnded = false
                openHeadunitEndedAtMs = null
            }
            generation
        }

    internal fun cancelSourceTransition(generation: Long) {
        synchronized(mediaCallbackLock) {
            if (pendingSourceTransition?.generation == generation) {
                pendingSourceTransition = null
            }
        }
    }

    fun onSourceAvailability(
        source: MediaCenterConstant.AudioSource,
        connected: Boolean,
        available: Boolean,
    ) {
        val bridgeSource = source.toBridgeSource()
        if (bridgeSource == BridgeAudioSource.CPAA) {
            synchronized(mediaCallbackLock) {
                oneOsCpaaAvailability = connected to available
            }
        }
        val snapshot = repository.snapshot()
        val openHeadunitActive = bridgeSource == BridgeAudioSource.CPAA &&
            isOpenHeadunitPackage(snapshot.ownerPackage)
        val wasActive = snapshot.audioSource == bridgeSource.name && !openHeadunitActive
        val now = android.os.SystemClock.elapsedRealtime()
        val wasRecentlyPlaying = (now - lastPlayingRealtimeMs) in 0..2500L
        val wasPlaying = (snapshot.playbackState == PlaybackState.STATE_PLAYING) || wasRecentlyPlaying
        val lost = wasActive && (!connected || !available)

        if (connected && available) {
            synchronized(mediaCallbackLock) { reportedLostSources.remove(bridgeSource) }
        }

        repository.update {
            val keepOpenHeadunitCpaa = bridgeSource == BridgeAudioSource.CPAA &&
                isOpenHeadunitPackage(it.ownerPackage)
            it.copy(
                sources = it.sources.map { item ->
                    if (item.id == bridgeSource.name) {
                        item.copy(
                            connected = if (keepOpenHeadunitCpaa) true else connected,
                            available = if (keepOpenHeadunitCpaa) true else available,
                        )
                    } else item
                },
            )
        }

        if (lost && synchronized(mediaCallbackLock) { reportedLostSources.add(bridgeSource) }) {
            onActiveSourceLost(bridgeSource, wasPlaying)
        }
    }

    fun onOneOsError(source: MediaCenterConstant.AudioSource, message: String) {
        repository.update {
            it.copy(
                backendErrorCode = MediaBridgeContract.BackendError.ONE_OS_ERROR,
                backendErrorMessage = "${source.toBridgeSource().name}: $message",
            )
        }
    }

    /**
     * @param metadata the session's metadata, or the recent track of a prepared session.
     * @param state the session's playback state, with play for a prepared session.
     */
    fun onMediaController(
        controller: MediaController?,
        metadata: MediaMetadata? = controller?.metadata,
        state: PlaybackState? = controller?.playbackState,
    ): BridgeAudioSource? {
        var sessionVanishedWaitingForOhu = false
        val fallback = synchronized(mediaCallbackLock) {
            onMediaControllerLocked(
                controller = controller,
                metadata = metadata,
                state = state,
                onWaitingForOpenHeadunitDisconnect = { sessionVanishedWaitingForOhu = true },
            )
        }
        if (sessionVanishedWaitingForOhu) {
            onOpenHeadunitSessionVanished()
        }
        return fallback
    }

    fun selectedSourceName(): String = repository.snapshot().effectiveOneOsSourceName()

    /** Package of the player the card shows; session selection keeps it ahead of other players. */
    fun displayedOwnerPackage(): String = repository.snapshot().ownerPackage

    /**
     * Player sessions remain, but the shown player is gone and none of the others has anything to
     * show. The card is cleared without source-loss handling: a player app is still present.
     */
    fun onPlayerContentGone() {
        synchronized(mediaCallbackLock) {
            if (pendingSourceTransition?.target?.let { it != BridgeAudioSource.ONLINE } == true) return
            val snapshot = repository.snapshot()
            if (snapshot.backendConnected && snapshot.effectiveOneOsSourceName() !in setOf(
                    BridgeAudioSource.ONLINE.name,
                    BridgeAudioSource.UNKNOWN.name,
                    BridgeAudioSource.OTHER.name,
                )
            ) return
            if (snapshot.ownerPackage.isBlank()) return
            onlineSourcePolicy.onSessionGone()
            clearPlayback()
        }
    }

    /**
     * Sessions can no longer be observed (backend stop, notification access lost or denied). The
     * shown Online player cannot be tracked, but it was not reported gone, so its playback is
     * cleared without source-loss handling.
     */
    fun onSessionObservationLost() {
        synchronized(mediaCallbackLock) {
            clearOpenHeadunitPlayback()
            onlineSourcePolicy.onSessionGone()
            val snapshot = repository.snapshot()
            if (snapshot.effectiveOneOsSourceName() == BridgeAudioSource.ONLINE.name &&
                snapshot.ownerPackage.isNotBlank()
            ) {
                clearPlayback()
            }
        }
    }

    internal fun onOpenHeadunitProjecting() {
        synchronized(mediaCallbackLock) {
            openHeadunitProjecting = true
            openHeadunitEnded = false
            openHeadunitEndedAtMs = null
            openHeadunitSpontaneousBtAtMs = null
            reportedLostSources.remove(BridgeAudioSource.ANDROID_AUTO)
        }
    }

    internal fun onOpenHeadunitDisconnected(settingsRestart: Boolean) {
        val lostWasPlaying = synchronized(mediaCallbackLock) {
            val wasProjecting = openHeadunitProjecting
            val wasPlaying = openHeadunitWasPlaying
            if (!wasProjecting && wasPlaying == null) {
                Timber.i(
                    "Ignoring Open Headunit disconnect (settingsRestart=%b): no active projection or playback",
                    settingsRestart,
                )
                return
            }
            val stoppedAtMs = openHeadunitStoppedPlayingAtMs
            val spontaneousBtAtMs = openHeadunitSpontaneousBtAtMs
            clearOpenHeadunitPlayback()
            openHeadunitProjecting = false
            onAndroidAutoSession(false)
            openHeadunitEnded = true
            val now = android.os.SystemClock.elapsedRealtime()
            openHeadunitEndedAtMs = now
            val spontaneousBtExpired = spontaneousBtAtMs != null &&
                (now - spontaneousBtAtMs) !in 0..OPEN_HEADUNIT_RECENT_WINDOW_MS
            val wasRecentlyPlaying = stoppedAtMs != null &&
                (now - stoppedAtMs) in 0..OPEN_HEADUNIT_RECENT_WINDOW_MS
            val effectiveWasPlaying = (wasPlaying == true) || wasRecentlyPlaying
            val shouldReport = !settingsRestart &&
                wasPlaying != null &&
                !spontaneousBtExpired &&
                reportedLostSources.add(BridgeAudioSource.ANDROID_AUTO)
            Timber.i(
                "Open Headunit disconnected: settingsRestart=%b projecting=%b wasPlaying=%s recentlyPlaying=%b spontaneousBtExpired=%b report=%b",
                settingsRestart,
                wasProjecting,
                wasPlaying,
                wasRecentlyPlaying,
                spontaneousBtExpired,
                shouldReport,
            )
            if (shouldReport) effectiveWasPlaying else null
        }
        if (lostWasPlaying != null) {
            onActiveSourceLost(BridgeAudioSource.ANDROID_AUTO, lostWasPlaying)
        }
    }

    /**
     * Fallback when OHU's MediaSession vanished while projection was advertised, yet no
     * `SESSION_STATE("disconnected")` broadcast arrived within the bounded wait window.
     */
    internal fun onOpenHeadunitDisconnectFallback() {
        val shouldDisconnect = synchronized(mediaCallbackLock) {
            openHeadunitProjecting &&
                openHeadunitWasPlaying != null &&
                !isOpenHeadunitPackage(repository.snapshot().ownerPackage)
        }
        if (shouldDisconnect) {
            Timber.w("Open Headunit session vanished without a disconnect broadcast; applying fallback disconnect")
            onOpenHeadunitDisconnected(settingsRestart = false)
        }
    }

    internal fun resetOpenHeadunitProjection() {
        synchronized(mediaCallbackLock) {
            openHeadunitProjecting = false
            openHeadunitEnded = false
            openHeadunitEndedAtMs = null
            clearOpenHeadunitPlayback()
        }
    }

    private fun updateOpenHeadunitPlayback(isPlaying: Boolean) {
        openHeadunitSpontaneousBtAtMs = null
        if (isPlaying) {
            openHeadunitWasPlaying = true
            openHeadunitStoppedPlayingAtMs = null
        } else {
            if (openHeadunitWasPlaying == true) {
                openHeadunitStoppedPlayingAtMs = android.os.SystemClock.elapsedRealtime()
            }
            openHeadunitWasPlaying = false
        }
    }

    private fun clearOpenHeadunitPlayback() {
        openHeadunitWasPlaying = null
        openHeadunitStoppedPlayingAtMs = null
        openHeadunitSpontaneousBtAtMs = null
    }

    private fun onMediaControllerLocked(
        controller: MediaController?,
        metadata: MediaMetadata?,
        state: PlaybackState?,
        onWaitingForOpenHeadunitDisconnect: () -> Unit = {},
    ): BridgeAudioSource? {
        if (controller == null) {
            val snapshot = repository.snapshot()
            val effectiveSource = snapshot.effectiveOneOsSourceName()
            val fallback = onlineSourcePolicy.onSessionGone(effectiveSource.asBridgeAudioSource())
            val wasActiveOnline = effectiveSource == BridgeAudioSource.ONLINE.name
            val hadOwner = snapshot.ownerPackage.isNotBlank()
            val openHeadunitOwned = isOpenHeadunitPackage(snapshot.ownerPackage) ||
                openHeadunitWasPlaying != null
            val lostSource = if (openHeadunitOwned) {
                BridgeAudioSource.ANDROID_AUTO
            } else {
                BridgeAudioSource.ONLINE
            }
            val now = android.os.SystemClock.elapsedRealtime()
            val wasRecentlyPlaying = if (openHeadunitOwned) {
                openHeadunitStoppedPlayingAtMs?.let { (now - it) in 0..OPEN_HEADUNIT_RECENT_WINDOW_MS } == true
            } else {
                (now - lastPlayingRealtimeMs) in 0..2500L
            }
            val wasPlaying = if (openHeadunitOwned && openHeadunitWasPlaying != null) {
                openHeadunitWasPlaying == true || wasRecentlyPlaying
            } else {
                (snapshot.playbackState == PlaybackState.STATE_PLAYING) || wasRecentlyPlaying
            }

            if (wasActiveOnline) {
                clearPlayback()
                // Once OHU has advertised projection, defer to its disconnect event and reason.
                val waitsForOpenHeadunit = lostSource == BridgeAudioSource.ANDROID_AUTO &&
                    (openHeadunitProjecting || openHeadunitEnded)
                if (waitsForOpenHeadunit && openHeadunitProjecting && openHeadunitWasPlaying != null) {
                    onWaitingForOpenHeadunitDisconnect()
                }
                if ((hadOwner || openHeadunitOwned) && !waitsForOpenHeadunit) {
                    if (lostSource == BridgeAudioSource.ANDROID_AUTO) clearOpenHeadunitPlayback()
                    if (reportedLostSources.add(lostSource)) onActiveSourceLost(lostSource, wasPlaying)
                }
            }
            return fallback
        }
        if (pendingSourceTransition?.target?.let { it != BridgeAudioSource.ONLINE } == true) {
            return null
        }
        val ownerPackage = controller.packageName.orEmpty()
        if (openHeadunitEnded && isOpenHeadunitPackage(ownerPackage)) {
            val endedAt = openHeadunitEndedAtMs
            val now = android.os.SystemClock.elapsedRealtime()
            val withinGrace = endedAt != null && (now - endedAt) in 0..OPEN_HEADUNIT_ENDED_GUARD_MS
            if (withinGrace || !metadata.hasPlayerContent(ownerPackage, state)) {
                return null
            }
            // A subsequent projection may publish its session if the `projecting` broadcast was missed.
            openHeadunitEnded = false
            openHeadunitEndedAtMs = null
        }
        if (pendingSourceTransition?.displayTarget == BridgeAudioSource.ONLINE &&
            isOpenHeadunitPackage(ownerPackage)
        ) {
            return null
        }
        val bridgeState = repository.snapshot()
        if (bridgeState.backendConnected &&
            bridgeState.effectiveOneOsSourceName() !in setOf(
                BridgeAudioSource.ONLINE.name,
                BridgeAudioSource.UNKNOWN.name,
                BridgeAudioSource.OTHER.name,
            )
        ) return null

        val title = metadata.text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
            .ifBlank { metadata.text(MediaMetadata.METADATA_KEY_TITLE) }
        val artist = metadata.text(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
            .ifBlank { metadata.text(MediaMetadata.METADATA_KEY_ARTIST) }
        val mediaId = metadata.text(MediaMetadata.METADATA_KEY_MEDIA_ID)
            .ifBlank { stableMediaId(title, artist) }
        val actions = state?.actions ?: 0L
        val meaningful = ownerPackage.isNotBlank() && metadata.hasPlayerContent(ownerPackage, state)
        // Focus loss can pause the session before OneOS announces Bluetooth.
        if (bridgeState.backendConnected && bridgeState.audioSource == BridgeAudioSource.ONLINE.name &&
            bridgeState.ownerPackage == ownerPackage && !isOpenHeadunitPackage(ownerPackage) &&
            bridgeState.playbackState == PlaybackState.STATE_PLAYING &&
            state?.state == PlaybackState.STATE_PAUSED && pendingSourceTransition == null
        ) onOnlineInterrupted(ownerPackage)
        if (!meaningful && ownerPackage.isNotBlank() && ownerPackage == bridgeState.ownerPackage) {
            if (metadata.isOpenHeadunitPlaceholder(ownerPackage, state)) {
                onlineSourcePolicy.onSessionGone()
                clearPlayback()
                return null
            }
            // Players clear metadata between tracks or after stopping; the shown track stays,
            // but its playback state must not keep running.
            repository.update { before ->
                before.copy(
                    position = state?.position ?: -1L,
                    updateElapsedRealtime = state?.lastPositionUpdateTime
                        ?.takeIf { value -> value > 0L }
                        ?: android.os.SystemClock.elapsedRealtime(),
                    speed = state?.playbackSpeed ?: 0f,
                    playbackState = state?.state ?: PlaybackState.STATE_NONE,
                    playbackErrorCode = 0,
                    playbackErrorMessage = state?.errorMessage?.toString().orEmpty(),
                    playbackActions = actions,
                    capabilities = MediaCapabilities.fromPlaybackActions(actions),
                    customActions = state.bridgeCustomActions(ownerPackage),
                )
            }
            val isPlaying = state?.state == PlaybackState.STATE_PLAYING
            if (isOpenHeadunitPackage(ownerPackage) && openHeadunitWasPlaying != null) {
                updateOpenHeadunitPlayback(isPlaying)
            }
            markPlayingIfActive(isPlaying)
            return null
        }
        if (!onlineSourcePolicy.onSession(ownerPackage, meaningful)) return null

        val isOpenHeadunit = isOpenHeadunitPackage(ownerPackage)
        if (isOpenHeadunit) {
            reportedLostSources.remove(BridgeAudioSource.ANDROID_AUTO)
            updateOpenHeadunitPlayback(state?.state == PlaybackState.STATE_PLAYING)
        } else if (PlayerSessionSelector.isPlaying(state?.state)) {
            clearOpenHeadunitPlayback()
        }
        repository.update { before ->
            val sameMedia = before.mediaId == mediaId && before.ownerPackage == ownerPackage
            val targetSource = when {
                isOpenHeadunit -> BridgeAudioSource.CPAA.name
                !bridgeState.backendConnected ||
                    before.effectiveOneOsSourceName() == BridgeAudioSource.UNKNOWN.name ||
                    before.effectiveOneOsSourceName() == BridgeAudioSource.OTHER.name ||
                    before.audioSource == BridgeAudioSource.CPAA.name -> BridgeAudioSource.ONLINE.name
                else -> before.audioSource
            }
            before.copy(
                audioSource = targetSource,
                sources = before.sources.map { source ->
                    when (source.id) {
                        BridgeAudioSource.CPAA.name -> source.copy(
                            connected = if (isOpenHeadunit) true else oneOsCpaaAvailability.first,
                            available = if (isOpenHeadunit) true else oneOsCpaaAvailability.second,
                            selected = targetSource == BridgeAudioSource.CPAA.name,
                        )
                        else -> source.copy(selected = source.id == targetSource)
                    }
                },
                ownerPackage = ownerPackage,
                ownerApp = appLabel(ownerPackage),
                mediaId = mediaId,
                title = title,
                artist = artist,
                album = metadata.text(MediaMetadata.METADATA_KEY_ALBUM),
                duration = metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION)
                    ?.takeIf { value -> value > 0L } ?: -1L,
                position = state?.position ?: -1L,
                updateElapsedRealtime = state?.lastPositionUpdateTime
                    ?.takeIf { value -> value > 0L }
                    ?: android.os.SystemClock.elapsedRealtime(),
                speed = state?.playbackSpeed ?: 0f,
                playbackState = state?.state ?: PlaybackState.STATE_NONE,
                playbackErrorCode = 0,
                playbackErrorMessage = state?.errorMessage?.toString().orEmpty(),
                playbackActions = actions,
                capabilities = MediaCapabilities.fromPlaybackActions(actions),
                artworkUri = if (sameMedia) {
                    before.artworkUri
                } else "",
                artworkRevision = if (!sameMedia && before.artworkUri.isNotBlank()) {
                    before.artworkRevision + 1L
                } else before.artworkRevision,
                customActions = state.bridgeCustomActions(ownerPackage),
            )
        }
        markPlayingIfActive(state?.state == PlaybackState.STATE_PLAYING)

        val bitmap = metadata?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: metadata?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        val sourceUri = metadata.text(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)
            .ifBlank { metadata.text(MediaMetadata.METADATA_KEY_ART_URI) }
            .ifBlank { metadata.text(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI) }
        normalizeArtwork(ownerPackage, mediaId, bitmap, sourceUri)
        return null
    }

    fun onCpaaMediaController(controller: MediaController?) {
        synchronized(mediaCallbackLock) {
            val metadata = controller?.metadata
            cpaaArtworkFallback.onMediaSession(
                controller?.let {
                    SessionArtworkCandidate(
                        packageName = it.packageName.orEmpty(),
                        track = ArtworkTrackIdentity(
                            mediaId = metadata.text(MediaMetadata.METADATA_KEY_MEDIA_ID),
                            title = metadata.text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
                                .ifBlank { metadata.text(MediaMetadata.METADATA_KEY_TITLE) },
                            artist = metadata.text(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE)
                                .ifBlank { metadata.text(MediaMetadata.METADATA_KEY_ARTIST) },
                        ),
                        artwork = metadata.artworkInput(),
                    )
                },
            )
        }
    }

    fun onCarPlayNowPlaying(info: NowPlayingInfo) {
        synchronized(mediaCallbackLock) {
            if (!carPlayConnected && (carPlaySessionKnown || info.mediaItemTitle.isNullOrBlank())) return
            if (!carPlayConnected) onCarPlayConnection(true)
            val snapshot = repository.snapshot()
            if (snapshot.audioSource != BridgeAudioSource.CPAA.name ||
                isOpenHeadunitPackage(snapshot.ownerPackage)
            ) return
            val title = info.mediaItemTitle.orEmpty()
            val artist = info.mediaItemArtist.orEmpty()
            val mediaId = stableMediaId(title, artist)
            val duration = info.mediaItemPlaybackDurationMs.takeIf { it > 0L } ?: -1L
            val position = info.playbackElapsedTimeMs.takeIf { it >= 0L } ?: -1L
            val isPlaying = info.playbackStatus == 1
            val androidState = if (isPlaying) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED
            markPlayingIfActive(isPlaying)
            val changed = title.isNotBlank() && (title != snapshot.title ||
                (artist.isNotBlank() && artist != snapshot.artist))
            repository.update { before ->
                before.copy(
                    ownerPackage = "com.autolink.carplay",
                    ownerApp = BridgeAudioSource.CPAA.name,
                    mediaId = mediaId,
                    title = if (title.isNotBlank()) title else before.title,
                    artist = if (artist.isNotBlank()) artist else before.artist,
                    duration = if (duration > 0L) duration else before.duration,
                    position = if (position >= 0L) position else before.position,
                    updateElapsedRealtime = android.os.SystemClock.elapsedRealtime(),
                    speed = if (isPlaying) 1f else 0f,
                    playbackState = androidState,
                    capabilities = BridgeAudioSource.CPAA.defaultCapabilities(),
                    artworkUri = if (changed) "" else before.artworkUri,
                    artworkRevision = if (changed && before.artworkUri.isNotBlank()) {
                        before.artworkRevision + 1L
                    } else before.artworkRevision,
                )
            }
            if (changed) cpaaArtworkFallback.onNativeTrackChanged()
        }
    }

    fun onCarPlayNativeArtwork(artwork: NormalizedArtwork, nowPlaying: NowPlayingInfo?) {
        synchronized(mediaCallbackLock) {
            if (artwork.uri.isBlank() || !carPlayConnected) return
            val snapshot = repository.snapshot()
            val title = nowPlaying?.mediaItemTitle.orEmpty()
            val artist = nowPlaying?.mediaItemArtist.orEmpty()
            if (snapshot.audioSource == BridgeAudioSource.CPAA.name &&
                snapshot.ownerPackage == "com.autolink.carplay" && snapshot.title.isBlank()
            ) {
                repository.update { it.copy(title = title, artist = it.artist.ifBlank { artist }) }
            }
            cpaaArtworkFallback.onNativeArtwork(title, artist, artwork.uri)
        }
    }

    private fun acceptsNativeCallback(source: MediaCenterConstant.AudioSource): Boolean {
        val snapshot = repository.snapshot()
        return snapshot.audioSource == source.toBridgeSource().name && !isOpenHeadunitPackage(snapshot.ownerPackage)
    }

    fun onOneOsMediaData(source: MediaCenterConstant.AudioSource, data: MediaData?) {
        synchronized(mediaCallbackLock) {
            onOneOsMediaDataLocked(source, data)
        }
    }

    private fun onOneOsMediaDataLocked(source: MediaCenterConstant.AudioSource, data: MediaData?) {
        if (data == null || !acceptsNativeCallback(source)) return
        val meaningful = !data.id.isNullOrBlank() || !data.name.isNullOrBlank() ||
            !data.artist.isNullOrBlank()
        if (!onlineSourcePolicy.acceptOneOs(source.toBridgeSource(), meaningful)) return
        val ownerPackage = nativeOwnerPackage(source)
        val mediaId = data.id?.takeIf(String::isNotBlank)
            ?: stableMediaId(data.name.orEmpty(), data.artist.orEmpty())
        repository.update { before ->
            val effectiveOwner = ownerPackage.ifBlank { before.ownerPackage }
            val sameMedia = before.mediaId == mediaId && before.ownerPackage == effectiveOwner ||
                (source == MediaCenterConstant.AudioSource.AUDIO_SOURCE_CPAA &&
                    !data.name.isNullOrBlank() && before.title == data.name && before.artist == data.artist.orEmpty())
            before.copy(
                ownerPackage = effectiveOwner,
                ownerApp = if (ownerPackage.isNotBlank()) nativeOwnerLabel(source) else before.ownerApp,
                mediaId = mediaId,
                title = data.name.orEmpty(),
                artist = data.artist.orEmpty(),
                album = data.albumName.orEmpty(),
                duration = data.duration.takeIf { value -> value > 0L } ?: -1L,
                // The previous track's position is unknown for this one until the next tick.
                position = if (sameMedia) before.position else -1L,
                updateElapsedRealtime = if (sameMedia) before.updateElapsedRealtime else 0L,
                capabilities = source.toBridgeSource().defaultCapabilities(),
                artworkUri = if (sameMedia) {
                    before.artworkUri
                } else "",
                artworkRevision = if (!sameMedia && before.artworkUri.isNotBlank()) {
                    before.artworkRevision + 1L
                } else before.artworkRevision,
            )
        }
        if (source == MediaCenterConstant.AudioSource.AUDIO_SOURCE_USB) {
            // The MediaStore lookup depends only on the track; repeated callbacks reuse its result.
            val usbKey = listOf(data.uri, data.name, data.artist, data.albumName).joinToString("\u0000")
            if (artworkUpToDate(ownerPackage, mediaId, usbKey)) return
            val artwork = usbArtworkResolver.resolveUsbArtwork(
                uriString = data.uri.orEmpty(),
                title = data.name.orEmpty(),
                artist = data.artist.orEmpty(),
                album = data.albumName.orEmpty(),
            ) ?: ArtworkInput(data.albumCover, if (isAudioFilePath(data.uri)) data.uri.orEmpty() else "")
            normalizeArtwork(ownerPackage, mediaId, artwork.bitmap, artwork.sourceUri, usbKey)
            return
        }
        val artwork = ArtworkInput(data.albumCover, data.albumCoverUri.orEmpty())
        if (source == MediaCenterConstant.AudioSource.AUDIO_SOURCE_CPAA) {
            cpaaArtworkFallback.onOneOsTrack(artwork)
        } else {
            normalizeArtwork(ownerPackage, mediaId, artwork.bitmap, artwork.sourceUri)
        }
    }

    fun onOneOsPlayState(
        source: MediaCenterConstant.AudioSource,
        state: MediaCenterConstant.PlayState,
    ) {
        synchronized(mediaCallbackLock) {
            onOneOsPlayStateLocked(source, state)
        }
    }

    private fun onOneOsPlayStateLocked(
        source: MediaCenterConstant.AudioSource,
        state: MediaCenterConstant.PlayState,
    ) {
        if (!acceptsNativeCallback(source)) return
        if (!onlineSourcePolicy.acceptOneOs(source.toBridgeSource())) return
        val androidState = when (state) {
            MediaCenterConstant.PlayState.MUSIC_STATE_PLAY -> PlaybackState.STATE_PLAYING
            MediaCenterConstant.PlayState.MUSIC_STATE_PAUSE -> PlaybackState.STATE_PAUSED
            MediaCenterConstant.PlayState.MUSIC_STATE_STOP -> PlaybackState.STATE_STOPPED
        }
        markPlayingIfActive(androidState == PlaybackState.STATE_PLAYING)
        repository.update {
            val now = android.os.SystemClock.elapsedRealtime()
            // A repeated state must not move the progress baseline: the stored position is from
            // the last progress tick. A changed state starts from the position reached so far.
            val changed = it.playbackState != androidState
            it.copy(
                playbackState = androidState,
                playbackErrorCode = 0,
                playbackErrorMessage = "",
                speed = if (androidState == PlaybackState.STATE_PLAYING) 1f else 0f,
                position = if (changed) it.positionAt(now) else it.position,
                updateElapsedRealtime = if (changed) now else it.updateElapsedRealtime,
                capabilities = source.toBridgeSource().defaultCapabilities(),
            )
        }
    }

    fun onOneOsProgress(
        source: MediaCenterConstant.AudioSource,
        position: Long,
        duration: Long,
    ) {
        synchronized(mediaCallbackLock) {
            onOneOsProgressLocked(source, position, duration)
        }
    }

    private fun onOneOsProgressLocked(
        source: MediaCenterConstant.AudioSource,
        position: Long,
        duration: Long,
    ) {
        if (!acceptsNativeCallback(source)) return
        if (!onlineSourcePolicy.acceptOneOs(source.toBridgeSource())) return
        val speed = if (repository.snapshot().playbackState == PlaybackState.STATE_PLAYING) 1f else 0f
        repository.updateProgress(position, duration, speed)
    }

    fun onOneOsRadioState(frequency: Frequency?, playing: Boolean) {
        synchronized(mediaCallbackLock) {
            onOneOsRadioStateLocked(frequency, playing)
        }
    }

    private fun onOneOsRadioStateLocked(frequency: Frequency?, playing: Boolean) {
        hasRadioState = true
        if (frequency != null) lastRadioFrequency = frequency
        lastRadioPlaying = playing
        if (repository.snapshot().audioSource != BridgeAudioSource.RADIO.name ||
            !onlineSourcePolicy.acceptOneOs(BridgeAudioSource.RADIO)
        ) return
        markPlayingIfActive(playing)

        val widgetBroadcastEnabled = radioCatalogRepository?.isWidgetBroadcastEnabled == true
        // Another catalog may name or picture the same frequency differently: drop the artwork
        // resolved from the previous one instead of reusing it for the same mediaId.
        val catalogGeneration = radioCatalogRepository?.generation ?: 0L
        val catalogChanged = radioCatalogGeneration.let { it != null && it != catalogGeneration }
        radioCatalogGeneration = catalogGeneration
        if (catalogChanged) cachedRadioArtwork.set(null)
        val catalogStation = frequency?.let { radioCatalogRepository?.lookup(it.frequency) }
        val clusterStation = frequency?.let {
            radioMetadata(
                frequency = it.frequency,
                band = it.band,
                serviceName = resolveRadioServiceName(
                    oneOsServiceName = it.serviceName,
                    catalogServiceName = catalogStation?.name.orEmpty(),
                    catalogBroadcastEnabled = true,
                ),
                ensembleName = it.ensembleName.orEmpty(),
                fallbackTitle = context.getString(R.string.audio_source_radio),
            )
        }
        val widgetStation = if (widgetBroadcastEnabled) {
            clusterStation
        } else {
            frequency?.let {
                radioMetadata(
                    frequency = it.frequency,
                    band = it.band,
                    serviceName = resolveRadioServiceName(
                        oneOsServiceName = it.serviceName,
                        catalogServiceName = catalogStation?.name.orEmpty(),
                        catalogBroadcastEnabled = false,
                    ),
                    ensembleName = it.ensembleName.orEmpty(),
                    fallbackTitle = context.getString(R.string.audio_source_radio),
                )
            }
        }

        val updated = repository.update {
            it.withRadioState(
                station = widgetStation,
                playing = playing,
                elapsedRealtime = android.os.SystemClock.elapsedRealtime(),
                artworkUri = if (widgetBroadcastEnabled && !catalogChanged) null else "",
            )
        }

        val requestId = latestArtworkRequest.incrementAndGet()
        if (clusterStation != null && widgetStation != null && updated.backendConnected &&
            updated.audioSource == BridgeAudioSource.RADIO.name
        ) {
            val clusterBroadcastEnabled = clusterMediaBridge?.isClusterCoversEnabled == true
            val cachedArtwork = cachedRadioArtwork.get()
                ?.takeIf {
                    it.mediaId == clusterStation.mediaId && artworkRepository.getCacheFile(it.token).exists()
                }
                ?: if (
                    widgetBroadcastEnabled &&
                    !catalogChanged &&
                    updated.mediaId == clusterStation.mediaId &&
                    updated.artworkUri.isNotBlank()
                ) {
                    val token = updated.artworkUri.substringAfterLast("/").substringBeforeLast(".")
                    artworkRepository.getCacheFile(token)
                        .takeIf { it.exists() }
                        ?.let {
                            CachedRadioArtwork(clusterStation.mediaId, token, updated.artworkUri)
                                .also(cachedRadioArtwork::set)
                        }
                } else null

            if (!widgetBroadcastEnabled && !clusterBroadcastEnabled) {
                return
            }

            if (cachedArtwork != null) {
                val coverFile = artworkRepository.getCacheFile(cachedArtwork.token).takeIf { it.exists() }
                if (widgetBroadcastEnabled && updated.artworkUri != cachedArtwork.uri) {
                    repository.update {
                        it.withRadioState(
                            widgetStation,
                            playing,
                            android.os.SystemClock.elapsedRealtime(),
                            artworkUri = cachedArtwork.uri,
                        )
                    }
                }
                if (clusterBroadcastEnabled) {
                    clusterMediaBridge?.updateRadioPlayback(
                        frequencyKHz = frequency.frequency,
                        band = frequency.band,
                        stationName = clusterStation.title,
                        isPlaying = playing,
                        coverFile = coverFile,
                        coverUri = android.net.Uri.parse(cachedArtwork.uri),
                    )
                }
            } else if (catalogStation != null && catalogStation.coverFileName.isNotBlank()) {
                var coverTriggered = false
                val stream = runCatching { radioCatalogRepository?.openCoverStream(catalogStation) }.getOrNull()
                if (stream != null) {
                    val bitmap = runCatching {
                        stream.use { s -> android.graphics.BitmapFactory.decodeStream(s) }
                    }.getOrNull()

                    if (bitmap != null) {
                        coverTriggered = true
                        artworkRepository.normalize(ArtworkInput(bitmap = bitmap)) { normalized ->
                            if (latestArtworkRequest.get() == requestId && normalized.uri.isNotBlank()) {
                                cachedRadioArtwork.set(
                                    CachedRadioArtwork(clusterStation.mediaId, normalized.token, normalized.uri),
                                )
                                if (widgetBroadcastEnabled) {
                                    repository.update { before ->
                                        if (
                                            before.audioSource == BridgeAudioSource.RADIO.name &&
                                            before.mediaId == widgetStation.mediaId
                                        ) {
                                            before.withRadioState(
                                                station = widgetStation,
                                                playing = playing,
                                                elapsedRealtime = android.os.SystemClock.elapsedRealtime(),
                                                artworkUri = normalized.uri,
                                            )
                                        } else before
                                    }
                                }
                                val coverFile = artworkRepository.getCacheFile(normalized.token).takeIf { it.exists() }
                                val coverUri = if (normalized.uri.isNotBlank()) android.net.Uri.parse(normalized.uri) else null
                                if (clusterBroadcastEnabled) {
                                    clusterMediaBridge?.updateRadioPlayback(
                                        frequencyKHz = frequency.frequency,
                                        band = frequency.band,
                                        stationName = clusterStation.title,
                                        isPlaying = playing,
                                        coverFile = coverFile,
                                        coverUri = coverUri,
                                    )
                                }
                            }
                        }
                    }
                }
                if (!coverTriggered && clusterBroadcastEnabled) {
                    clusterMediaBridge?.updateRadioPlayback(
                        frequencyKHz = frequency.frequency,
                        band = frequency.band,
                        stationName = clusterStation.title,
                        isPlaying = playing,
                        coverFile = null,
                        coverUri = null,
                    )
                }
            } else if (clusterBroadcastEnabled) {
                clusterMediaBridge?.updateRadioPlayback(
                    frequencyKHz = frequency.frequency,
                    band = frequency.band,
                    stationName = clusterStation.title,
                    isPlaying = playing,
                    coverFile = null,
                    coverUri = null,
                )
            }
        }
    }

    fun refreshRadioState() {
        if (repository.snapshot().audioSource == BridgeAudioSource.RADIO.name) {
            onOneOsRadioState(lastRadioFrequency, lastRadioPlaying)
        }
    }

    private fun clearPlayback() {
        latestArtworkRequest.incrementAndGet()
        val capabilities = if (canStartOnlinePlayer()) {
            MediaCapabilities.SET_SOURCE or MediaCapabilities.PLAY or MediaCapabilities.TOGGLE
        } else {
            MediaCapabilities.SET_SOURCE
        }
        val cpaaStatus = oneOsCpaaAvailability
        repository.update { before ->
            val wasOpenHeadunitCpaa =
                before.audioSource == BridgeAudioSource.CPAA.name &&
                    isOpenHeadunitPackage(before.ownerPackage)
            val fallbackSource = if (wasOpenHeadunitCpaa) {
                if (before.backendConnected) BridgeAudioSource.ONLINE.name else BridgeAudioSource.UNKNOWN.name
            } else {
                before.audioSource
            }
            val updatedSources = if (wasOpenHeadunitCpaa) {
                before.sources.map { source ->
                    when (source.id) {
                        BridgeAudioSource.CPAA.name -> source.copy(
                            connected = cpaaStatus.first,
                            available = cpaaStatus.second,
                            selected = false,
                        )
                        BridgeAudioSource.ONLINE.name -> source.copy(selected = before.backendConnected)
                        else -> source.copy(selected = source.id == fallbackSource)
                    }
                }
            } else {
                before.sources
            }
            before.copy(
                audioSource = fallbackSource,
                ownerPackage = "",
                ownerApp = "",
                mediaId = "",
                title = "",
                artist = "",
                album = "",
                duration = -1L,
                position = -1L,
                updateElapsedRealtime = 0L,
                speed = 0f,
                playbackState = PlaybackState.STATE_NONE,
                playbackErrorCode = 0,
                playbackErrorMessage = "",
                playbackActions = 0L,
                capabilities = capabilities,
                artworkUri = "",
                artworkRevision = if (before.artworkUri.isNotBlank()) {
                    before.artworkRevision + 1L
                } else before.artworkRevision,
                sources = updatedSources,
            )
        }
    }

    /**
     * The same artwork input for the shown track is already published or still normalizing. A
     * [bitmap] must also match the requested pixels: players such as AIMP publish their logo for
     * a new track and replace it with the cover at the same size.
     */
    private fun artworkUpToDate(
        ownerPackage: String,
        mediaId: String,
        inputKey: String,
        bitmap: android.graphics.Bitmap? = null,
    ): Boolean {
        val snapshot = repository.snapshot()
        return snapshot.ownerPackage == ownerPackage && snapshot.mediaId == mediaId &&
            artworkRequestKey == "$ownerPackage\u0000$mediaId\u0000$inputKey" &&
            (bitmap == null || artworkRequestBitmap?.let { it === bitmap || it.sameAs(bitmap) } == true) &&
            (snapshot.artworkUri.isNotBlank() || latestArtworkRequest.get() == artworkRequestId)
    }

    private fun normalizeArtwork(
        ownerPackage: String,
        mediaId: String,
        bitmap: android.graphics.Bitmap?,
        sourceUri: String,
        // Players often publish a track first and its artwork later; the pixels are compared too.
        inputKey: String = "${bitmap?.width}x${bitmap?.height}\u0000$sourceUri",
    ) {
        val input = ArtworkInput(bitmap, sourceUri)
        if (input.bitmap == null && input.sourceUri.isBlank()) return
        if (artworkUpToDate(ownerPackage, mediaId, inputKey, bitmap)) return
        val request = latestArtworkRequest.incrementAndGet()
        artworkRequestKey = "$ownerPackage\u0000$mediaId\u0000$inputKey"
        artworkRequestBitmap = bitmap
        artworkRequestId = request
        trackArtworkNormalizer.normalize(input) { normalized ->
            if (normalized.uri.isBlank()) {
                // A failed read is not a result: the next callback may retry the same input.
                synchronized(mediaCallbackLock) {
                    if (artworkRequestId == request) {
                        artworkRequestKey = ""
                        artworkRequestBitmap = null
                    }
                }
                return@normalize
            }
            if (latestArtworkRequest.get() != request) return@normalize
            val snapshot = repository.snapshot()
            if (snapshot.ownerPackage != ownerPackage || snapshot.mediaId != mediaId) return@normalize
            repository.update {
                val uri = normalized.uri
                if (it.artworkUri == uri) it else it.copy(
                    artworkUri = uri,
                    artworkRevision = it.artworkRevision + 1L,
                )
            }
        }
    }

    private fun appLabel(packageName: String): String = try {
        val info = context.packageManager.getApplicationInfo(packageName, 0)
        context.packageManager.getApplicationLabel(info).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        ""
    }

    private fun stableMediaId(title: String, artist: String): String = MessageDigest
        .getInstance("SHA-256")
        .digest("$title\u0000$artist".toByteArray())
        .take(12)
        .joinToString("") { byte -> "%02x".format(byte) }

    private fun MediaMetadata?.text(key: String): String = this?.getString(key).orEmpty()

    private fun MediaMetadata?.artworkInput(): ArtworkInput = ArtworkInput(
        bitmap = this?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: this?.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: this?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON),
        sourceUri = text(MediaMetadata.METADATA_KEY_ALBUM_ART_URI)
            .ifBlank { text(MediaMetadata.METADATA_KEY_ART_URI) }
            .ifBlank { text(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI) },
    )

    private fun nativeOwnerPackage(source: MediaCenterConstant.AudioSource): String = when (source) {
        MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT -> "com.android.bluetooth"
        MediaCenterConstant.AudioSource.AUDIO_SOURCE_USB -> "com.geely.usbservice"
        MediaCenterConstant.AudioSource.AUDIO_SOURCE_RADIO -> "com.geely.radio.service"
        MediaCenterConstant.AudioSource.AUDIO_SOURCE_CPAA -> ownerPackageFor(BridgeAudioSource.CPAA)
        MediaCenterConstant.AudioSource.AUDIO_SOURCE_YUNTING -> "com.geely.mediacenterservice"
        MediaCenterConstant.AudioSource.AUDIO_SOURCE_ONLINE,
        MediaCenterConstant.AudioSource.AUDIO_SOURCE_OTHER,
        MediaCenterConstant.AudioSource.AUDIO_SOURCE_UNKNOWN -> ""
    }

    private fun nativeOwnerLabel(source: MediaCenterConstant.AudioSource): String =
        source.toBridgeSource().name

    private fun ownerPackageFor(source: BridgeAudioSource): String = when (source) {
        BridgeAudioSource.BT -> "com.android.bluetooth"
        BridgeAudioSource.USB -> "com.geely.usbservice"
        BridgeAudioSource.RADIO -> "com.geely.radio.service"
        BridgeAudioSource.CPAA -> if (carPlayConnected) "com.autolink.carplay" else ""
        BridgeAudioSource.CARPLAY, BridgeAudioSource.ANDROID_AUTO -> ""
        BridgeAudioSource.YUNTING -> "com.geely.mediacenterservice"
        BridgeAudioSource.ONLINE,
        BridgeAudioSource.OTHER,
        BridgeAudioSource.UNKNOWN -> ""
    }

    private fun ownerLabelFor(source: BridgeAudioSource): String =
        if (ownerPackageFor(source).isBlank()) "" else source.name
}

private const val OPEN_HEADUNIT_PLACEHOLDER_TITLE = "Android Auto"
private const val OPEN_HEADUNIT_RECENT_WINDOW_MS = 2_500L
private const val OPEN_HEADUNIT_ENDED_GUARD_MS = 3_000L
private val OPEN_HEADUNIT_COMPATIBLE_SOURCES = setOf(
    BridgeAudioSource.ONLINE,
    BridgeAudioSource.UNKNOWN,
    BridgeAudioSource.OTHER,
)

internal fun MediaMetadata?.isOpenHeadunitPlaceholder(
    packageName: String?,
    state: PlaybackState?,
): Boolean {
    if (!isOpenHeadunitPackage(packageName)) return false
    if (PlayerSessionSelector.isPlaying(state?.state)) return false
    fun text(key: String) = this?.getString(key).orEmpty()
    val title = text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        .ifBlank { text(MediaMetadata.METADATA_KEY_TITLE) }
    val mediaId = text(MediaMetadata.METADATA_KEY_MEDIA_ID)
    val album = text(MediaMetadata.METADATA_KEY_ALBUM)
    val duration = this?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
    val hasBitmap = this?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) != null ||
        this?.getBitmap(MediaMetadata.METADATA_KEY_ART) != null ||
        this?.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON) != null
    val hasArtUri = text(MediaMetadata.METADATA_KEY_ALBUM_ART_URI).isNotBlank() ||
        text(MediaMetadata.METADATA_KEY_ART_URI).isNotBlank() ||
        text(MediaMetadata.METADATA_KEY_DISPLAY_ICON_URI).isNotBlank()
    return title.equals(OPEN_HEADUNIT_PLACEHOLDER_TITLE, ignoreCase = true) &&
        mediaId.isBlank() &&
        album.isBlank() &&
        duration <= 0L &&
        !hasBitmap &&
        !hasArtUri
}

/** A session without a title, artist or media ID has nothing the card could show. */
internal fun MediaMetadata?.hasPlayerContent(
    packageName: String? = null,
    state: PlaybackState? = null,
): Boolean {
    if (isOpenHeadunitPlaceholder(packageName, state)) return false
    fun text(key: String) = this?.getString(key).orEmpty()
    return text(MediaMetadata.METADATA_KEY_DISPLAY_TITLE).isNotBlank() ||
        text(MediaMetadata.METADATA_KEY_TITLE).isNotBlank() ||
        text(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE).isNotBlank() ||
        text(MediaMetadata.METADATA_KEY_ARTIST).isNotBlank() ||
        text(MediaMetadata.METADATA_KEY_MEDIA_ID).isNotBlank()
}

internal fun MediaController.playerSessionFacts(
    metadata: MediaMetadata? = this.metadata,
    state: PlaybackState? = playbackState,
): PlayerSessionFacts = PlayerSessionFacts(
    packageName = packageName.orEmpty(),
    playing = PlayerSessionSelector.isPlaying(state?.state),
    hasContent = metadata.hasPlayerContent(packageName, state),
    lastPositionUpdateTime = state?.lastPositionUpdateTime ?: 0L,
)

/** Track and playback fields cleared for a newly selected source until it reports its own. */
private fun MediaSnapshot.withoutMedia(): MediaSnapshot = copy(
    mediaId = "",
    title = "",
    artist = "",
    album = "",
    duration = -1L,
    position = -1L,
    updateElapsedRealtime = 0L,
    speed = 0f,
    playbackState = PlaybackState.STATE_NONE,
    playbackErrorCode = 0,
    playbackErrorMessage = "",
    playbackActions = 0L,
)

private val AUDIO_EXTENSIONS = setOf(
    "mp3", "flac", "m4a", "aac", "ogg", "wav", "wma", "ape", "opus", "alac",
)

internal fun isAudioFilePath(path: String?): Boolean {
    if (path.isNullOrBlank()) return false
    val clean = runCatching { Uri.decode(path) }.getOrDefault(path)
        .substringBefore('?').substringBefore('#').trim()
    if (clean.startsWith("content://")) return true
    val ext = clean.substringAfterLast('.', "").lowercase(java.util.Locale.ROOT)
    return ext in AUDIO_EXTENSIONS
}

private fun String.asBridgeAudioSource(): BridgeAudioSource? =
    runCatching { BridgeAudioSource.valueOf(this) }.getOrNull()

private fun MediaSnapshot.effectiveOneOsSourceName(): String =
    if (audioSource == BridgeAudioSource.CPAA.name && isOpenHeadunitPackage(ownerPackage)) {
        BridgeAudioSource.ONLINE.name
    } else {
        audioSource
    }

fun MediaCenterConstant.AudioSource.toBridgeSource(): BridgeAudioSource = when (this) {
    MediaCenterConstant.AudioSource.AUDIO_SOURCE_USB -> BridgeAudioSource.USB
    MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT -> BridgeAudioSource.BT
    MediaCenterConstant.AudioSource.AUDIO_SOURCE_RADIO -> BridgeAudioSource.RADIO
    MediaCenterConstant.AudioSource.AUDIO_SOURCE_ONLINE -> BridgeAudioSource.ONLINE
    MediaCenterConstant.AudioSource.AUDIO_SOURCE_OTHER -> BridgeAudioSource.OTHER
    MediaCenterConstant.AudioSource.AUDIO_SOURCE_YUNTING -> BridgeAudioSource.YUNTING
    MediaCenterConstant.AudioSource.AUDIO_SOURCE_CPAA -> BridgeAudioSource.CPAA
    MediaCenterConstant.AudioSource.AUDIO_SOURCE_UNKNOWN -> BridgeAudioSource.UNKNOWN
}
