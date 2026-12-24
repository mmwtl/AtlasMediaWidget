package com.mmwtl.atlasmediaapi.media.bridge

import android.media.session.PlaybackState
import com.geely.lib.oneosapi.mediacenter.constant.MediaCenterConstant.AudioSource
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat
import com.geely.lib.oneosapi.OneOSApiManager
import com.geely.lib.oneosapi.listener.ServiceConnectionListener
import com.mmwtl.atlasmediaapi.media.session.AndroidBackgroundPlayerStarter
import com.mmwtl.atlasmediaapi.media.session.MediaSessionObserver
import com.mmwtl.atlasmediaapi.settings.AtlasPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

class MediaBackendCoordinator(
    private val context: Context,
    val preferences: AtlasPreferences = AtlasPreferences(context),
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
) {
    companion object {
        internal val OPEN_HEADUNIT_SESSION_STATE_ACTIONS =
            OPEN_HEADUNIT_MEDIA_SESSION_PACKAGES.mapTo(linkedSetOf()) { "$it.SESSION_STATE" }
        const val GRACE_PERIOD_MS = 30_000L
        const val RECONCILE_INTERVAL_MS = 10_000L
        val RECONNECT_DELAYS_MS = listOf(2_000L, 5_000L, 10_000L, 30_000L)
        val DEFAULT_SOURCE_RETRY_DELAYS_MS = listOf(1_000L, 2_000L, 4_000L, 8_000L)
        const val CPAA_SOURCE_LOSS_SETTLE_DELAY_MS = 400L
        val SOURCE_LOSS_RETRY_DELAYS_MS = listOf(1_000L, 2_000L)
        const val OPEN_HEADUNIT_DISCONNECT_FALLBACK_MS = 2_000L
    }

    val stateRepository: MediaStateRepository = MediaStateRepository()
    val artworkRepository: ArtworkRepository = ArtworkRepository(context, scope)
    val radioCatalogRepository: RadioCatalogRepository = RadioCatalogRepository(context)
    val clusterMediaBridge: com.mmwtl.atlasmediaapi.media.cluster.ClusterMediaBridge =
        com.mmwtl.atlasmediaapi.media.cluster.ClusterMediaBridge(context)
    lateinit var carPlayBridge: com.mmwtl.atlasmediaapi.media.carplay.CarPlayNativeBridge
    val stateHub: MediaStateHub = MediaStateHub(
        context = context,
        repository = stateRepository,
        artworkRepository = artworkRepository,
        radioCatalogRepository = radioCatalogRepository,
        clusterMediaBridge = clusterMediaBridge,
        onActiveSourceLost = ::handleActiveSourceLost,
        onOnlineInterrupted = ::checkCallInterruption,
        canStartOnlinePlayer = { preferences.defaultMediaPackage.isNotBlank() },
        onOpenHeadunitSessionVanished = ::scheduleOpenHeadunitDisconnectFallback,
    )
    val sessionObserver: MediaSessionObserver = MediaSessionObserver(context, stateHub)
    val oneOsAdapter: OneOsMediaBridgeAdapter = OneOsMediaBridgeAdapter(
        hub = stateHub,
        scope = scope,
        onOnlineSourceConfirmed = sessionObserver::refreshActiveController,
    )

    init {
        carPlayBridge = com.mmwtl.atlasmediaapi.media.carplay.CarPlayNativeBridge(
            context = context,
            scope = scope,
            artworkRepository = artworkRepository,
            onArtworkUpdated = stateHub::onCarPlayNativeArtwork,
            onNowPlayingUpdated = stateHub::onCarPlayNowPlaying,
            onSessionChanged = stateHub::onCarPlayConnection,
        )
    }

    val commandHost: AndroidMediaCommandHost = AndroidMediaCommandHost(
        context = context,
        apiManager = OneOSApiManager.getInstance(context),
        sessionObserver = sessionObserver,
        preferences = preferences,
        radioCatalogRepository = radioCatalogRepository,
        carPlayBridge = carPlayBridge,
        onUserAction = ::cancelDefaultSourceSwitch,
        stateHub = stateHub,
        oneOsPlayStateGeneration = oneOsAdapter::playStateGeneration,
        backgroundPlayerStarter = AndroidBackgroundPlayerStarter(context),
        displayedMediaPackage = { stateRepository.snapshot().ownerPackage },
        onSourceSwitchFailed = ::resyncMediaState,
    )
    val commandRouter: MediaCommandRouter = MediaCommandRouter(commandHost)
    val demoBackend: DemoMediaBackend = DemoMediaBackend(
        context = context,
        repository = stateRepository,
        artworkRepository = artworkRepository,
        radioCatalogRepository = radioCatalogRepository,
    )
    val settingsController: com.mmwtl.atlasmediaapi.settings.MediaSettingsController =
        com.mmwtl.atlasmediaapi.settings.MediaSettingsController(
            context = context,
            preferences = preferences,
            radioCatalogRepository = radioCatalogRepository,
            clusterMediaBridge = clusterMediaBridge,
            onSettingsChanged = {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        stateHub.refreshRadioState()
                        publishOnlineToCluster(stateRepository.snapshot())
                    }
                    cancelDefaultSourceSwitch()
                }
            },
        )
    val callerAccessPolicy: CallerAccessPolicy = OpenCallerAccessPolicy()
    val commandGate: MediaCommandGate = MediaCommandGate()

    private val apiManager = OneOSApiManager.getInstance(context)
    private val clientCount = AtomicInteger(0)
    private val lastReconcileRealtime = AtomicLong(Long.MIN_VALUE / 2)
    private var onlineClusterJob: Job? = null
    private var graceJob: Job? = null
    private var reconnectJob: Job? = null
    private var mediaCenterRetryJob: Job? = null
    private var defaultSourceJob: Job? = null
    private var callRecoveryJob: Job? = null
    private var activeSourceLossJob: Job? = null
    private var activeLostSource: BridgeAudioSource? = null
    private var openHeadunitDisconnectFallbackJob: Job? = null
    private var openHeadunitReceiverRegistered = false
    private val openHeadunitReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!isBackendStarted || activeBackendIsDemo || intent.action !in OPEN_HEADUNIT_SESSION_STATE_ACTIONS) return
            val state = intent.getStringExtra("state")
            val reason = intent.getStringExtra("reason")
            Timber.i("Open Headunit session state=%s reason=%s action=%s", state, reason, intent.action)
            when (state) {
                "projecting" -> {
                    openHeadunitDisconnectFallbackJob?.cancel()
                    openHeadunitDisconnectFallbackJob = null
                    if (activeLostSource == BridgeAudioSource.ANDROID_AUTO) {
                        activeSourceLossJob?.cancel()
                        activeSourceLossJob = null
                        activeLostSource = null
                    }
                    stateHub.onOpenHeadunitProjecting()
                    scope.launch {
                        if (!isBackendStarted || activeBackendIsDemo) return@launch
                        withContext(Dispatchers.IO) { sessionObserver.refreshActiveController() }
                    }
                }
                "disconnected" -> {
                    openHeadunitDisconnectFallbackJob?.cancel()
                    openHeadunitDisconnectFallbackJob = null
                    val settingsRestart = reason == "settings_restart"
                    if (settingsRestart && activeLostSource == BridgeAudioSource.ANDROID_AUTO) {
                        Timber.i("Cancelling Android Auto source-loss switch: Open Headunit settings restart")
                        activeSourceLossJob?.cancel()
                        activeSourceLossJob = null
                        activeLostSource = null
                    }
                    stateHub.onOpenHeadunitDisconnected(settingsRestart = settingsRestart)
                }
            }
        }
    }
    private var hasAppliedDefaultSource = false
    private var isBackendStarted = false
    private var activeBackendIsDemo = false
    private var connectionGeneration = 0L
    private var oneOsConnected = false

    private val serviceConnectionListener = object : ServiceConnectionListener {
        override fun onServiceBinderUpdated(binderType: Int) {
            // At cold boot OneOS ServiceManager can connect before MediaCenter registers its
            // binder; this callback is the notification that it is now available.
            if (binderType != OneOSApiManager.SERVICE_MEDIA_CENTER) return
            scope.launch {
                Timber.i("OneOS MediaCenter binder updated")
                handleConnectionChanged(true)
            }
        }

        override fun onServiceConnectionChanged(connected: Boolean) {
            scope.launch {
                handleConnectionChanged(connected)
            }
        }
    }

    fun clientRegistered() {
        val count = clientCount.incrementAndGet()
        Timber.i("Client registered. Active clients: %d", count)
        graceJob?.cancel()
        graceJob = null
        if (!isBackendStarted) {
            startBackend()
        }
    }

    fun clientUnregistered() {
        val count = clientCount.decrementAndGet().coerceAtLeast(0)
        Timber.i("Client unregistered. Active clients: %d", count)
        if (count == 0 && isBackendStarted) {
            graceJob?.cancel()
            graceJob = scope.launch {
                delay(GRACE_PERIOD_MS)
                if (clientCount.get() == 0) {
                    Timber.i("Grace period expired with 0 clients. Stopping backend.")
                    stopBackend()
                }
            }
        }
    }

    fun activeClientCount(): Int = clientCount.get()

    fun isBackendRunning(): Boolean = isBackendStarted

    fun isDemoMode(): Boolean = preferences.demoModeEnabled

    fun setDemoMode(enabled: Boolean) {
        if (preferences.demoModeEnabled == enabled) return
        if (isBackendStarted) {
            stopBackend()
            preferences.demoModeEnabled = enabled
            startBackend()
        } else {
            preferences.demoModeEnabled = enabled
        }
    }

    fun startBackend() {
        if (isBackendStarted) return
        isBackendStarted = true
        activeBackendIsDemo = isDemoMode()
        Timber.i("Starting media backend coordinator")
        if (activeBackendIsDemo) {
            Timber.i("Starting synthetic demo media backend")
            demoBackend.start()
            return
        }
        onlineClusterJob = scope.launch(Dispatchers.IO) {
            var lastOwner: String? = null
            stateRepository.snapshots.collect { snapshot ->
                // Connection or selection alone does not establish playback ownership.
                val owner = snapshot.playingOwner()
                if (owner != null && owner != lastOwner &&
                    stateRepository.snapshot().playingOwner() == owner
                ) {
                    runCatching { commandHost.pauseCompetingSources(owner) }
                        .onFailure { Timber.w(it, "Could not pause competing sources") }
                }
                lastOwner = owner
                runCatching { publishOnlineToCluster(snapshot) }.onFailure { Timber.w(it, "Online DIM update failed") }
            }
        }
        stateHub.onBackendConnecting()

        apiManager.registerServiceConnectionListener(serviceConnectionListener)
        apiManager.init()

        openHeadunitReceiverRegistered = runCatching {
            val filter = IntentFilter().apply {
                OPEN_HEADUNIT_SESSION_STATE_ACTIONS.forEach(::addAction)
            }
            ContextCompat.registerReceiver(
                context,
                openHeadunitReceiver,
                filter,
                ContextCompat.RECEIVER_EXPORTED,
            )
        }.onFailure { Timber.w(it, "Could not observe Open Headunit projection state") }.isSuccess
        sessionObserver.start()
        carPlayBridge.start()
        if (preferences.defaultAudioSource == BridgeAudioSource.ONLINE.name) {
            scheduleDefaultSourceSwitch()
        }
    }

    fun stopBackend() {
        if (!isBackendStarted) return
        isBackendStarted = false
        callRecoveryJob?.cancel()
        onlineClusterJob?.cancel()
        onlineClusterJob = null
        clusterMediaBridge.setActiveSource(null)
        Timber.i("Stopping media backend coordinator")
        reconnectJob?.cancel()
        reconnectJob = null
        mediaCenterRetryJob?.cancel()
        mediaCenterRetryJob = null
        defaultSourceJob?.cancel()
        defaultSourceJob = null
        activeSourceLossJob?.cancel()
        activeSourceLossJob = null
        activeLostSource = null
        openHeadunitDisconnectFallbackJob?.cancel()
        openHeadunitDisconnectFallbackJob = null
        hasAppliedDefaultSource = false

        val wasDemoBackend = activeBackendIsDemo
        activeBackendIsDemo = false
        if (wasDemoBackend) {
            demoBackend.stop()
            return
        }

        apiManager.unregisterServiceConnectionListener(serviceConnectionListener)
        oneOsAdapter.detach(notify = true)
        if (openHeadunitReceiverRegistered) {
            runCatching { context.unregisterReceiver(openHeadunitReceiver) }
                .onFailure { Timber.w(it, "Could not unregister Open Headunit projection receiver") }
            openHeadunitReceiverRegistered = false
        }
        stateHub.resetOpenHeadunitProjection()
        sessionObserver.stop()
        carPlayBridge.stop()
        apiManager.release()
    }

    /**
     * Re-reads OneOS and session state at most every [RECONCILE_INTERVAL_MS]. Clients ask for a
     * snapshot only while the card is visible and playing, so this supplements callbacks then.
     */
    fun requestReconcile() {
        val now = android.os.SystemClock.elapsedRealtime()
        val last = lastReconcileRealtime.get()
        if (now - last < RECONCILE_INTERVAL_MS || !lastReconcileRealtime.compareAndSet(last, now)) return
        scope.launch {
            if (!isBackendStarted || activeBackendIsDemo) return@launch
            withContext(Dispatchers.IO) { resyncMediaState() }
        }
    }

    private fun resyncMediaState() {
        runCatching {
            carPlayBridge.refreshSession()
            oneOsAdapter.resync()
            sessionObserver.refreshActiveController()
        }.onFailure { Timber.w(it, "Media state resync failed") }
    }

    private fun publishOnlineToCluster(snapshot: MediaSnapshot) {
        val token = snapshot.artworkUri.substringAfterLast("/").substringBeforeLast(".")
        val file = token.takeIf { it.isNotBlank() }?.let(artworkRepository::getCacheFile)
        clusterMediaBridge.updateOnlinePlayback(snapshot, file)
    }

    private suspend fun handleConnectionChanged(connected: Boolean) {
        if (!isBackendStarted) return
        if (connected) {
            reconnectJob?.cancel()
            reconnectJob = null
            connectionGeneration++
            oneOsConnected = true
            val currentGen = connectionGeneration
            Timber.i("OneOS connected, generation=%d", currentGen)

            val center = withContext(Dispatchers.IO) {
                apiManager.getMediaCenterManager()?.takeIf { it.isAlive }
            }
            if (connectionGeneration != currentGen || !isBackendStarted) return
            if (center == null) {
                stateHub.onBackendDisconnected("OneOS MediaCenter unavailable")
                scheduleMediaCenterRetry(currentGen)
                return
            }
            withContext(Dispatchers.IO) { oneOsAdapter.attach(center) }
            if (connectionGeneration != currentGen || !isBackendStarted) {
                // The backend stopped or OneOS disconnected while attaching; a newer connection
                // attaches again by itself.
                if (!isBackendStarted || !oneOsConnected) {
                    withContext(Dispatchers.IO) { oneOsAdapter.detach(notify = true) }
                }
                return
            }
            if (!hasAppliedDefaultSource && defaultSourceJob?.isActive != true) {
                scheduleDefaultSourceSwitch()
            }
        } else {
            Timber.w("OneOS disconnected")
            connectionGeneration++
            oneOsConnected = false
            mediaCenterRetryJob?.cancel()
            mediaCenterRetryJob = null
            if (preferences.defaultAudioSource != BridgeAudioSource.ONLINE.name) {
                defaultSourceJob?.cancel()
                defaultSourceJob = null
            }
            withContext(Dispatchers.IO) { oneOsAdapter.detach(notify = true) }
            if (clientCount.get() > 0 && isBackendStarted) {
                scheduleReconnect()
            }
        }
    }

    @Volatile
    private var isApplyingDefaultSource = false

    fun scheduleDefaultSourceSwitch() {
        defaultSourceJob?.cancel()
        defaultSourceJob = null

        val targetSourceStr = preferences.defaultAudioSource
        val autoplay = preferences.defaultAudioSourceAutoplayOnStartup
        val targetSource = if (targetSourceStr.isBlank()) {
            null
        } else {
            runCatching { BridgeAudioSource.valueOf(targetSourceStr) }.getOrNull() ?: return
        }
        if (targetSource == BridgeAudioSource.UNKNOWN || targetSource == BridgeAudioSource.OTHER) return
        if (targetSource == null && !autoplay) return

        val delayMs = if (targetSource != null) {
            preferences.defaultAudioSourceDelaySec * 1000L
        } else {
            0L
        }
        val targetDescription = targetSource?.name ?: "current source"
        Timber.i(
            "Scheduling startup media action for %s in %d ms (autoplay=%b)",
            targetDescription,
            delayMs,
            autoplay,
        )

        defaultSourceJob = scope.launch {
            if (delayMs > 0L) {
                delay(delayMs)
            }
            if (!isBackendStarted) return@launch
            // Internet is needed to play, not to select a source: without autoplay nothing waits.
            if (autoplay && preferences.startupWaitForInternet &&
                !awaitStartupInternet(targetDescription)
            ) {
                // The condition was not met; a Bridge reconnect must not start it later.
                hasAppliedDefaultSource = true
                return@launch
            }
            if (!isBackendStarted) return@launch
            var attempt = 0
            while (isBackendStarted && !hasAppliedDefaultSource) {
                isApplyingDefaultSource = true
                val applied = try {
                    Timber.i(
                        "Applying startup media action for %s (autoplay=%b, attempt=%d)",
                        targetDescription,
                        autoplay,
                        attempt + 1,
                    )
                    runAutoplay(autoplay) {
                        withContext(Dispatchers.IO) {
                            commandGate.run(
                                interruptible = true,
                                onPreempted = ::onStartupActionPreempted,
                            ) {
                                if (targetSource != null) {
                                    commandHost.setDefaultSource(
                                        source = targetSource,
                                        autoplay = autoplay,
                                    )
                                } else {
                                    commandHost.autoplayCurrentSource()
                                }
                            }
                        }
                    }
                } finally {
                    isApplyingDefaultSource = false
                }
                if (applied == null) {
                    // Retrying would restart the player against the call's audio focus.
                    hasAppliedDefaultSource = true
                    Timber.i("Startup media action for %s cancelled: a call is active", targetDescription)
                    return@launch
                }
                if (applied) {
                    hasAppliedDefaultSource = true
                    Timber.i("Startup media action for %s applied", targetDescription)
                    return@launch
                }
                val retryDelay = DEFAULT_SOURCE_RETRY_DELAYS_MS.getOrNull(attempt)
                if (retryDelay == null) {
                    Timber.w(
                        "Startup media action for %s was not applied after %d attempts",
                        targetDescription,
                        attempt + 1,
                    )
                    return@launch
                }
                attempt++
                if (!isBackendStarted || hasAppliedDefaultSource) return@launch
                Timber.w(
                    "Startup media action for %s was not applied; retrying in %d ms",
                    targetDescription,
                    retryDelay,
                )
                delay(retryDelay)
            }
        }
    }

    private suspend fun awaitStartupInternet(targetDescription: String): Boolean {
        val timeoutMs = preferences.startupInternetTimeoutSec * 1_000L
        Timber.i("Startup media action for %s waits up to %d ms for ya.ru", targetDescription, timeoutMs)
        val online = StartupInternetGate.await(timeoutMs, hasInternet = InternetAvailability::isReachable)
        if (online) {
            Timber.i("ya.ru responded; continuing startup media action for %s", targetDescription)
        } else {
            Timber.w("Startup media action for %s skipped: no internet within %d ms", targetDescription, timeoutMs)
        }
        return online
    }

    /** Runs an automatic action; with [autoplay] a phone call cancels it and yields null. */
    private suspend fun runAutoplay(autoplay: Boolean, action: suspend () -> Boolean): Boolean? =
        if (autoplay) {
            CallGuard.runUnlessCallActive(
                isCallActive = {
                    CallGuard.callSignal(context)
                        ?.also { Timber.i("Call detected by %s; cancelling automatic playback", it) } != null
                },
                block = action,
            )
        } else {
            action()
        }

    /** A user command replaced the startup action; it must not run again after a reconnect. */
    private fun onStartupActionPreempted() {
        scope.launch {
            Timber.i("Startup media action cancelled by a newer user command")
            hasAppliedDefaultSource = true
        }
    }

    /** Cancels pending startup or source-loss automation as soon as a client sends a command. */
    fun onUserCommandReceived() {
        if (defaultSourceJob?.isActive == true) {
            Timber.i("Cancelling startup default source switch due to incoming user command")
            defaultSourceJob?.cancel()
            defaultSourceJob = null
            hasAppliedDefaultSource = true
        }
        if (activeSourceLossJob?.isActive == true) {
            Timber.i("Cancelling source-loss switch due to incoming user command")
            activeSourceLossJob?.cancel()
            activeSourceLossJob = null
            activeLostSource = null
        }
    }

    fun cancelDefaultSourceSwitch() {
        if (isApplyingDefaultSource) return
        if (defaultSourceJob?.isActive == true) {
            Timber.i("Cancelling pending default source switch due to explicit user action")
            defaultSourceJob?.cancel()
            defaultSourceJob = null
            hasAppliedDefaultSource = true
        }
        if (activeSourceLossJob?.isActive == true) {
            Timber.i("Cancelling pending source-loss switch due to explicit user action")
            activeSourceLossJob?.cancel()
            activeSourceLossJob = null
            activeLostSource = null
        }
    }

    private fun scheduleOpenHeadunitDisconnectFallback() {
        scope.launch {
            if (!isBackendStarted || activeBackendIsDemo) return@launch
            openHeadunitDisconnectFallbackJob?.cancel()
            openHeadunitDisconnectFallbackJob = scope.launch {
                delay(OPEN_HEADUNIT_DISCONNECT_FALLBACK_MS)
                if (isBackendStarted && !activeBackendIsDemo) {
                    stateHub.onOpenHeadunitDisconnectFallback()
                }
            }
        }
    }

    // Called under the hub lock. Never read Telecom or OneOS on the callback thread.
    private fun checkCallInterruption(player: String?) {
        val generation = commandGate.currentGeneration()
        scope.launch {
            if (player == null) {
                callRecoveryJob?.cancel()
                return@launch
            }
            if (!isBackendStarted || callRecoveryJob?.isActive == true) return@launch
            callRecoveryJob = scope.launch(Dispatchers.IO) recovery@{
                val ended = awaitCallEnd(
                    active = { CallGuard.isCallActive(context) },
                    stillCurrent = { commandGate.currentGeneration() == generation },
                )
                if (!ended) return@recovery
                // Allow the phone to release focus and the interrupted session to resume.
                repeat(10) {
                    delay(500)
                    if (generation != commandGate.currentGeneration() || CallGuard.isCallActive(context)) return@recovery
                    if (stateHub.selectedSourceName() != BridgeAudioSource.BT.name) return@repeat
                    if (it == 0) resyncMediaState()
                    if (stateHub.selectedSourceName() != BridgeAudioSource.BT.name) return@recovery
                    if (!resumedAfterCall(player)) return@repeat
                    commandGate.run(interruptible = true, admittedGeneration = generation) {
                        val center = apiManager.getMediaCenterManager()?.takeIf { it.isAlive } ?: return@run
                        val actual = runCatching { center.currentAudioSource }.getOrNull()
                        if (actual == AudioSource.AUDIO_SOURCE_BT && resumedAfterCall(player) &&
                            !CallGuard.isCallActive(context) && generation == commandGate.currentGeneration()
                        ) {
                            Timber.i("Restoring Online after call for %s", player)
                            commandHost.setSource(BridgeAudioSource.ONLINE, null, autoplay = false)
                        }
                        resyncMediaState()
                    }
                    return@recovery
                }
            }
        }
    }

    private fun resumedAfterCall(player: String): Boolean {
        val snapshot = stateRepository.snapshot()
        if (!snapshot.backendConnected || snapshot.audioSource != BridgeAudioSource.BT.name ||
            snapshot.playbackState == PlaybackState.STATE_PLAYING
        ) return false
        val playing = sessionObserver.getActiveControllers().filter {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        }
        return playing.singleOrNull()?.packageName == player
    }

    private fun handleActiveSourceLost(lostSource: BridgeAudioSource, wasPlaying: Boolean) {
        // Loss callbacks arrive on session and Binder threads; job state belongs to the scope.
        scope.launch { switchAfterSourceLoss(lostSource, wasPlaying) }
    }

    private fun switchAfterSourceLoss(lostSource: BridgeAudioSource, wasPlaying: Boolean) {
        // Callbacks still in flight while the backend stops must not switch the head unit.
        if (!isBackendStarted || activeBackendIsDemo) return
        if (!preferences.autoSwitchToDefaultOnSourceLost) return
        val targetSourceStr = preferences.defaultAudioSource
        if (targetSourceStr.isBlank()) return
        val targetSource = runCatching { BridgeAudioSource.valueOf(targetSourceStr) }.getOrNull() ?: return
        if (targetSource == BridgeAudioSource.UNKNOWN || targetSource == BridgeAudioSource.OTHER || targetSource == lostSource) return
        if (activeSourceLossJob?.isActive == true) {
            Timber.i("Ignoring duplicate loss of %s while default source switch is active", lostSource.name)
            return
        }

        val autoplay = preferences.autoSwitchToDefaultAutoplayOnSourceLost && wasPlaying
        val settleDelayMs = when (lostSource) {
            BridgeAudioSource.CPAA, BridgeAudioSource.ANDROID_AUTO -> CPAA_SOURCE_LOSS_SETTLE_DELAY_MS
            else -> 0L
        }
        val admittedAtStart = commandGate.currentGeneration()
        Timber.i(
            "Active source %s lost (wasPlaying=%b), auto-switching to default source %s (autoplay=%b, settleMs=%d)",
            lostSource.name,
            wasPlaying,
            targetSource.name,
            autoplay,
            settleDelayMs,
        )
        val lossJob = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val result = runSourceLossRecovery(
                    settleDelayMs = settleDelayMs,
                    retryDelaysMs = SOURCE_LOSS_RETRY_DELAYS_MS,
                    autoplay = autoplay,
                    isActive = {
                        isBackendStarted &&
                            !activeBackendIsDemo &&
                            commandGate.currentGeneration() == admittedAtStart &&
                            isSourceStillEligibleForLossRecovery(
                                currentSourceName = stateHub.selectedSourceName(),
                                lostSource = lostSource,
                                targetSource = targetSource,
                            )
                    },
                ) { attempt, attemptAutoplay ->
                    val btPlayGenBefore = oneOsAdapter.playStateGeneration(
                        com.geely.lib.oneosapi.mediacenter.constant.MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT,
                    )
                    Timber.i(
                        "Applying source-loss switch %s -> %s (autoplay=%b, attempt=%d, currentSource=%s, btPlayGen=%d)",
                        lostSource.name,
                        targetSource.name,
                        attemptAutoplay,
                        attempt + 1,
                        stateHub.selectedSourceName(),
                        btPlayGenBefore,
                    )
                    val preempted = java.util.concurrent.atomic.AtomicBoolean(false)
                    isApplyingDefaultSource = true
                    val switched = try {
                        runAutoplay(attemptAutoplay) {
                            withContext(Dispatchers.IO) {
                                commandGate.run(
                                    interruptible = true,
                                    onPreempted = { preempted.set(true) },
                                    admittedGeneration = admittedAtStart,
                                ) {
                                    commandHost.setSource(
                                        source = targetSource,
                                        appSource = null,
                                        autoplay = attemptAutoplay,
                                    )
                                }
                            }
                        }
                    } finally {
                        isApplyingDefaultSource = false
                    }
                    val btPlayGenAfter = oneOsAdapter.playStateGeneration(
                        com.geely.lib.oneosapi.mediacenter.constant.MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT,
                    )
                    val outcome = when {
                        preempted.get() -> SourceLossAttemptResult.PREEMPTED
                        switched == null -> SourceLossAttemptResult.CALL_ACTIVE
                        switched -> SourceLossAttemptResult.SUCCEEDED
                        else -> SourceLossAttemptResult.FAILED
                    }
                    Timber.i(
                        "Source-loss attempt %d finished: outcome=%s currentSource=%s target=%s autoplay=%b btPlayGen=%d->%d",
                        attempt + 1,
                        outcome.name,
                        stateHub.selectedSourceName(),
                        targetSource.name,
                        attemptAutoplay,
                        btPlayGenBefore,
                        btPlayGenAfter,
                    )
                    outcome
                }
                when (result) {
                    SourceLossRecoveryResult.SUCCEEDED -> Timber.i(
                        "Default source %s restored after losing %s",
                        targetSource.name,
                        lostSource.name,
                    )
                    SourceLossRecoveryResult.SWITCHED_WITHOUT_AUTOPLAY_FOR_CALL -> Timber.i(
                        "Default source %s selected without autoplay after losing %s: a call is active",
                        targetSource.name,
                        lostSource.name,
                    )
                    SourceLossRecoveryResult.CANCELLED_FOR_CALL -> Timber.i(
                        "Default source switch after losing %s cancelled: a call is active",
                        lostSource.name,
                    )
                    SourceLossRecoveryResult.PREEMPTED -> Timber.i(
                        "Default source switch after losing %s cancelled by a newer user command",
                        lostSource.name,
                    )
                    SourceLossRecoveryResult.EXHAUSTED -> Timber.w(
                        "Default source %s was not restored after losing %s after %d attempts",
                        targetSource.name,
                        lostSource.name,
                        SOURCE_LOSS_RETRY_DELAYS_MS.size + 1,
                    )
                    SourceLossRecoveryResult.ABORTED -> Unit
                }
            } finally {
                isApplyingDefaultSource = false
                if (activeSourceLossJob === coroutineContext[Job]) {
                    activeSourceLossJob = null
                    activeLostSource = null
                }
            }
        }
        activeLostSource = lostSource
        activeSourceLossJob = lossJob
        lossJob.start()
    }

    private fun scheduleMediaCenterRetry(generation: Long) {
        if (mediaCenterRetryJob?.isActive == true) return
        mediaCenterRetryJob = scope.launch {
            for (delayMs in RECONNECT_DELAYS_MS) {
                Timber.i("OneOS MediaCenter unavailable; retrying in %d ms", delayMs)
                delay(delayMs)
                if (!isBackendStarted || connectionGeneration != generation) return@launch
                val alive = withContext(Dispatchers.IO) {
                    apiManager.getMediaCenterManager()?.isAlive == true
                }
                if (!isBackendStarted || connectionGeneration != generation) return@launch
                if (alive) {
                    mediaCenterRetryJob = null
                    handleConnectionChanged(true)
                    return@launch
                }
            }
            Timber.w("OneOS MediaCenter still unavailable after %d retries", RECONNECT_DELAYS_MS.size)
        }
    }

    private fun scheduleReconnect() {
        if (reconnectJob?.isActive == true) return
        reconnectJob = scope.launch {
            var attempt = 0
            while (clientCount.get() > 0 && isBackendStarted) {
                val delayMs = RECONNECT_DELAYS_MS.getOrElse(attempt) { RECONNECT_DELAYS_MS.last() }
                Timber.i("Scheduling OneOS reconnect in %d ms (attempt %d)", delayMs, attempt + 1)
                delay(delayMs)
                if (clientCount.get() > 0 && isBackendStarted) {
                    stateHub.onBackendConnecting()
                    apiManager.init()
                }
                attempt++
            }
        }
    }
}

internal enum class SourceLossAttemptResult {
    SUCCEEDED,
    FAILED,
    PREEMPTED,
    CALL_ACTIVE,
}

internal enum class SourceLossRecoveryResult {
    SUCCEEDED,
    SWITCHED_WITHOUT_AUTOPLAY_FOR_CALL,
    CANCELLED_FOR_CALL,
    PREEMPTED,
    EXHAUSTED,
    ABORTED,
}

internal fun MediaSnapshot.playingOwner(): String? {
    if (playbackState != PlaybackState.STATE_PLAYING || ownerPackage.isBlank()) return null
    return when (audioSource) {
        BridgeAudioSource.RADIO.name -> ownerPackage.takeIf { it == RADIO_OWNER_PACKAGE }
        BridgeAudioSource.BT.name -> ownerPackage.takeIf { it == "com.android.bluetooth" }
        BridgeAudioSource.USB.name -> ownerPackage.takeIf { it == "com.geely.usbservice" }
        BridgeAudioSource.CPAA.name -> ownerPackage.takeIf {
            it == CARPLAY_MEDIA_SESSION_PACKAGE || isOpenHeadunitPackage(it)
        }
        BridgeAudioSource.ONLINE.name -> ownerPackage.takeUnless {
            it in CARPLAY_MEDIA_SESSION_PACKAGES || isOpenHeadunitPackage(it)
        }
        else -> null
    }
}

internal fun isSourceStillEligibleForLossRecovery(
    currentSourceName: String,
    lostSource: BridgeAudioSource,
    targetSource: BridgeAudioSource,
): Boolean {
    val current = runCatching { BridgeAudioSource.valueOf(currentSourceName) }.getOrNull()
        ?: return true
    return current == lostSource ||
        current == targetSource ||
        current == BridgeAudioSource.ONLINE ||
        current == BridgeAudioSource.UNKNOWN ||
        current == BridgeAudioSource.OTHER
}

/**
 * Restores the default source after an active source disconnects.
 *
 * A short settle delay and bounded retries cover USB/Android Auto teardown and Bluetooth A2DP
 * handoff races. When an active phone call cancels automatic playback, recovery switches to
 * non-autoplay mode for the remaining bounded retries so the card still leaves the lost source
 * without fighting the call's audio focus.
 */
internal suspend fun runSourceLossRecovery(
    settleDelayMs: Long,
    retryDelaysMs: List<Long>,
    autoplay: Boolean,
    isActive: () -> Boolean,
    wait: suspend (Long) -> Unit = { delay(it) },
    attemptSwitch: suspend (attempt: Int, autoplay: Boolean) -> SourceLossAttemptResult,
): SourceLossRecoveryResult {
    if (!isActive()) return SourceLossRecoveryResult.ABORTED
    if (settleDelayMs > 0L) {
        wait(settleDelayMs)
        if (!isActive()) return SourceLossRecoveryResult.ABORTED
    }
    var attempt = 0
    var currentAutoplay = autoplay
    var callCancelledAutoplay = false
    while (isActive()) {
        when (attemptSwitch(attempt, currentAutoplay)) {
            SourceLossAttemptResult.SUCCEEDED -> return if (callCancelledAutoplay) {
                SourceLossRecoveryResult.SWITCHED_WITHOUT_AUTOPLAY_FOR_CALL
            } else {
                SourceLossRecoveryResult.SUCCEEDED
            }
            SourceLossAttemptResult.PREEMPTED -> return SourceLossRecoveryResult.PREEMPTED
            SourceLossAttemptResult.CALL_ACTIVE -> {
                callCancelledAutoplay = true
                currentAutoplay = false
                if (!isActive()) return SourceLossRecoveryResult.ABORTED
                when (attemptSwitch(attempt, false)) {
                    SourceLossAttemptResult.SUCCEEDED ->
                        return SourceLossRecoveryResult.SWITCHED_WITHOUT_AUTOPLAY_FOR_CALL
                    SourceLossAttemptResult.PREEMPTED ->
                        return SourceLossRecoveryResult.PREEMPTED
                    SourceLossAttemptResult.FAILED,
                    SourceLossAttemptResult.CALL_ACTIVE -> {
                        val retryDelay = retryDelaysMs.getOrNull(attempt)
                            ?: return SourceLossRecoveryResult.CANCELLED_FOR_CALL
                        attempt++
                        if (!isActive()) return SourceLossRecoveryResult.ABORTED
                        wait(retryDelay)
                    }
                }
            }
            SourceLossAttemptResult.FAILED -> {
                val retryDelay = retryDelaysMs.getOrNull(attempt)
                    ?: return if (callCancelledAutoplay) {
                        SourceLossRecoveryResult.CANCELLED_FOR_CALL
                    } else {
                        SourceLossRecoveryResult.EXHAUSTED
                    }
                attempt++
                if (!isActive()) return SourceLossRecoveryResult.ABORTED
                wait(retryDelay)
            }
        }
    }
    return SourceLossRecoveryResult.ABORTED
}

// Observe only interruptions, never poll Telecom throughout ordinary playback.
internal suspend fun awaitCallEnd(
    active: () -> Boolean,
    stillCurrent: () -> Boolean,
): Boolean {
    if (!active()) {
        delay(CallGuard.CALL_POLL_MS)
        if (!active()) return false
    }
    while (stillCurrent()) {
        delay(1_000)
        if (!active()) return stillCurrent()
    }
    return false
}
