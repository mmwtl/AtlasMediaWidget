package com.mmwtl.atlasmediaapi.media.bridge

import android.content.Context
import android.content.Intent
import android.media.session.MediaController
import android.media.session.PlaybackState
import android.view.KeyEvent
import com.geely.lib.oneosapi.OneOSApiManager
import com.geely.lib.oneosapi.mediacenter.MediaCenterManager
import com.geely.lib.oneosapi.mediacenter.bean.Frequency
import com.geely.lib.oneosapi.mediacenter.constant.MediaCenterConstant
import com.mmwtl.atlasmediaapi.media.carplay.CarPlayNativeBridge
import com.mmwtl.atlasmediaapi.media.session.BackgroundPlayerStarter
import com.mmwtl.atlasmediaapi.media.session.MediaSessionObserver
import com.mmwtl.atlasmediaapi.settings.AtlasPreferences
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import timber.log.Timber
import java.util.concurrent.atomic.AtomicReference

class AndroidMediaCommandHost(
    private val context: Context,
    private val apiManager: OneOSApiManager,
    private val sessionObserver: MediaSessionObserver,
    private val preferences: AtlasPreferences,
    private val radioCatalogRepository: RadioCatalogRepository,
    private val carPlayBridge: CarPlayNativeBridge? = null,
    private val onUserAction: (() -> Unit)? = null,
    private val stateHub: MediaStateHub? = null,
    internal val sessionWaitTimeoutMs: Long = SESSION_WAIT_TIMEOUT_MS,
    internal val sessionPollDelaysMs: List<Long> = SESSION_POLL_DELAYS_MS,
    internal val sourceWaitTimeoutMs: Long = SOURCE_WAIT_TIMEOUT_MS,
    internal val sourcePollDelaysMs: List<Long> = SOURCE_POLL_DELAYS_MS,
    internal val autoplayConfirmDelaysMs: List<Long> = AUTOPLAY_CONFIRM_DELAYS_MS,
    internal val autoplayMediaKeyConfirmDelayMs: Long = AUTOPLAY_MEDIA_KEY_CONFIRM_DELAY_MS,
    internal val backgroundSessionWaitTimeoutMs: Long = BACKGROUND_SESSION_WAIT_TIMEOUT_MS,
    internal val browserSessionWaitTimeoutMs: Long = BROWSER_SESSION_WAIT_TIMEOUT_MS,
    private val backgroundPlayerStarter: BackgroundPlayerStarter? = null,
    private val launchPackage: ((String) -> Boolean)? = null,
    private val displayedMediaPackage: () -> String = { "" },
    private val oneOsPlayStateGeneration: (MediaCenterConstant.AudioSource) -> Long = { 0L },
    /** Re-reads source and media state that callbacks filtered during a failed switch. */
    private val onSourceSwitchFailed: () -> Unit = {},
) : MediaCommandHost {
    companion object {
        private const val MAX_RADIO_STATIONS_PER_LIST = 256
        const val SESSION_WAIT_TIMEOUT_MS = 10_000L
        val SESSION_POLL_DELAYS_MS = listOf(100L, 200L, 400L, 800L, 1_000L)
        const val SOURCE_WAIT_TIMEOUT_MS = 5_000L
        val SOURCE_POLL_DELAYS_MS = listOf(100L, 200L, 400L, 800L, 1_000L)
        val AUTOPLAY_CONFIRM_DELAYS_MS = listOf(300L, 700L, 1_200L)
        const val AUTOPLAY_MEDIA_KEY_CONFIRM_DELAY_MS = 1_000L
        const val BACKGROUND_SESSION_WAIT_TIMEOUT_MS = 3_000L
        // A player that accepted the browser connection is starting; on a cold head unit boot it
        // may still be loading its process and network source when the shorter wait ends.
        const val BROWSER_SESSION_WAIT_TIMEOUT_MS = 8_000L
        // MediaCenter takes audio focus asynchronously after it confirms the source.
        private const val STARTUP_PAUSE_DELAY_MS = 500L
        val SOURCE_STATE_REFRESH_DELAYS_MS = listOf(0L, 200L, 500L, 1_000L)
    }

    private val currentMediaPackageRef = AtomicReference("")
    private val lastOnlineMediaPackageRef = AtomicReference("")

    // Some players (Murglar) keep their service only while a browser client is bound, so the
    // connection that started playback stays open until another background start replaces it.
    private val retainedBrowserConnection = AtomicReference<AutoCloseable?>(null)

    // The browser connection of a player prepared without playback; kept apart so that preparing
    // one player does not release the connection another one plays through.
    private val preparedBrowserConnection = AtomicReference<AutoCloseable?>(null)

    private fun mediaCenter(): MediaCenterManager? =
        apiManager.getMediaCenterManager()?.takeIf { it.isAlive }

    override fun backendAvailable(): Boolean =
        mediaCenter()?.isAlive == true ||
                sessionObserver.getActiveControllers().isNotEmpty() ||
                defaultMediaPackage().isNotBlank()

    override fun blocksMediaCommands(): Boolean =
        isOpenHeadunitPackage(displayedMediaPackage()) ||
            mediaCenter()?.currentAudioSource == MediaCenterConstant.AudioSource.AUDIO_SOURCE_CPAA

    override fun ownedSession(): MediaSessionCommandTarget? {
        val owner = displayedMediaPackage()
        if (isOpenHeadunitPackage(owner)) {
            return sessionObserver.getActiveControllers().firstOrNull { it.packageName == owner }?.let(::sessionTarget)
        }
        if (owner != CARPLAY_MEDIA_SESSION_PACKAGE) return null
        if (mediaCenter()?.currentAudioSource == MediaCenterConstant.AudioSource.AUDIO_SOURCE_CPAA) {
            return carPlayBridge?.let(::CarPlayMediaSessionTarget)
        }
        return null
    }

    override suspend fun executeNative(request: MediaCommandRequest): MediaCommandResult? {
        onUserAction?.invoke()
        val center = mediaCenter() ?: return null
        val source = runCatching { center.currentAudioSource }.getOrNull() ?: return null

        val supportsNative = when (source) {
            MediaCenterConstant.AudioSource.AUDIO_SOURCE_RADIO,
            MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT,
            MediaCenterConstant.AudioSource.AUDIO_SOURCE_USB,
            MediaCenterConstant.AudioSource.AUDIO_SOURCE_CPAA -> true

            MediaCenterConstant.AudioSource.AUDIO_SOURCE_ONLINE,
            MediaCenterConstant.AudioSource.AUDIO_SOURCE_YUNTING ->
                center.musicManagerMap[source]?.isAlive == true && !hasAndroidSession()

            else -> false
        }
        if (!supportsNative) return null

        return runCatching {
            val handled = when (source) {
                MediaCenterConstant.AudioSource.AUDIO_SOURCE_RADIO -> executeRadio(center, request)
                MediaCenterConstant.AudioSource.AUDIO_SOURCE_CPAA -> executeCarPlay(request)
                else -> executeMusicAdapter(center, request)
            }
            if (handled) {
                MediaCommandResult(MediaBridgeContract.Status.OK)
            } else {
                MediaCommandResult(
                    MediaBridgeContract.Status.NOT_SUPPORTED,
                    "native source does not support ${request.command}",
                )
            }
        }.onFailure(Timber::e).getOrElse {
            MediaCommandResult(MediaBridgeContract.Status.FAILED, it.message.orEmpty())
        }
    }
    private fun hasAndroidSession(): Boolean {
        val currentPkg = currentMediaPackage()
        val controllers = sessionObserver.getActiveControllers()
        if (currentPkg.isNotBlank() && controllers.any { it.packageName == currentPkg }) {
            return true
        }
        return controllers.any { it.playbackState?.state == PlaybackState.STATE_PLAYING }
    }

    override fun preferredSession(): MediaSessionCommandTarget? {
        if (isOpenHeadunitPackage(displayedMediaPackage())) return ownedSession()
        if (mediaCenter()?.currentAudioSource == MediaCenterConstant.AudioSource.AUDIO_SOURCE_CPAA) return ownedSession()
        return selectPlayerSession()?.let(::sessionTarget)
    }

    /**
     * Commands follow the card's player rule, including the hold of a shown player that just
     * stopped; an idle player without metadata can still start.
     */
    private fun selectPlayerSession(): MediaController? {
        val sessions = commandControllers()
        val facts = sessions.associateWith {
            it.playerSessionFacts(sessionObserver.metadataOf(it), sessionObserver.playbackStateOf(it))
        }
        val shownPackage = displayedMediaPackage()
        val selected = PlayerSessionSelector.select(
            sessions = sessions,
            facts = facts::getValue,
            displayedPackage = shownPackage,
            rememberedPackage = currentMediaPackage(),
            requireContent = false,
        )
        val shown = sessions.firstOrNull { it.packageName == shownPackage }
        val holdMs = ShownPlayerHold.remainingMs(
            selected = selected?.packageName,
            shown = shown?.packageName,
            shownStoppedPlayingAt = sessionObserver.stoppedPlayingAt(shownPackage),
            now = android.os.SystemClock.elapsedRealtime(),
        )
        return if (holdMs > 0L) shown else selected
    }

    private fun publish(controller: MediaController) {
        stateHub?.onMediaController(
            controller,
            sessionObserver.metadataOf(controller),
            sessionObserver.playbackStateOf(controller),
        )
    }

    /** A prepared session offers play before the player publishes a playback state. */
    private fun sessionTarget(controller: MediaController): MediaSessionCommandTarget =
        AndroidMediaSessionTarget(controller) { sessionObserver.playbackStateOf(controller) }

    override fun sessions(): List<MediaSessionCommandTarget> =
        commandControllers().map(::sessionTarget)

    private fun commandControllers(): List<MediaController> {
        val controllers = sessionObserver.getActiveControllers()
        if (!nativeSourceSelected()) return controllers
        return controllers.filterNot { isOpenHeadunitPackage(it.packageName) || it.packageName in CARPLAY_MEDIA_SESSION_PACKAGES }
    }

    override fun currentVisiblePackage(): String = displayedMediaPackage()

    override fun nativeSourceSelected(): Boolean =
        when (runCatching { mediaCenter()?.currentAudioSource }.getOrNull()) {
            MediaCenterConstant.AudioSource.AUDIO_SOURCE_RADIO,
            MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT,
            MediaCenterConstant.AudioSource.AUDIO_SOURCE_USB -> true
            else -> false
        }

    override fun currentMediaPackage(): String = currentMediaPackageRef.get()

    override fun defaultMediaPackage(): String = preferences.defaultMediaPackage

    override fun setCurrentMediaPackage(packageName: String) {
        currentMediaPackageRef.set(packageName)
        val currentSource = runCatching { mediaCenter()?.currentAudioSource }.getOrNull()
        if (currentSource == null || currentSource == MediaCenterConstant.AudioSource.AUDIO_SOURCE_ONLINE) {
            rememberOnlineMediaPackage(packageName)
        }
    }

    override suspend fun sendFallback(packageName: String, command: MediaCommand): Boolean {
        onUserAction?.invoke()
        val controller = sessionObserver.getActiveControllers().firstOrNull { it.packageName == packageName }
        if (controller != null) {
            val target = sessionTarget(controller)
            return when (command) {
                MediaCommand.PLAY -> target.play()
                MediaCommand.PAUSE -> target.pause()
                MediaCommand.TOGGLE -> target.toggle()
                MediaCommand.NEXT -> target.next()
                MediaCommand.PREVIOUS -> target.previous()
                MediaCommand.SEEK_TO -> false
                MediaCommand.SET_SOURCE -> false
                MediaCommand.TUNE_RADIO -> false
                MediaCommand.CUSTOM_ACTION -> false
            }
        }
        return false
    }

    override suspend fun startDefaultAndPlay(packageName: String): Boolean =
        launchPackageAndMaybePlay(
            packageName = packageName,
            autoplay = true,
            returnHomeAfterLaunch = false,
        )

    suspend fun setDefaultSource(source: BridgeAudioSource, autoplay: Boolean): Boolean =
        setSourceInternal(
            source = source,
            appSource = null,
            autoplay = autoplay,
            launchConfiguredOnlinePackage = true,
        )

    suspend fun autoplayCurrentSource(): Boolean {
        if (blocksMediaCommands()) return ownedSession()?.play() == true
        val request = MediaCommandRequest(
            requestId = "startup-autoplay",
            command = MediaCommand.PLAY,
        )
        executeNative(request)?.let { nativeResult ->
            if (nativeResult.status == MediaBridgeContract.Status.OK) return true
            if (nativeResult.status != MediaBridgeContract.Status.NOT_SUPPORTED) return false
            if (nativeSourceSelected()) return false
        }

        val session = preferredSession()
        if (session != null) {
            return session.play().also { played ->
                if (played) setCurrentMediaPackage(session.packageName)
            }
        }
        return false
    }

    private enum class QuietPrepare {
        /** The player's session, prepared or active, shows a track. */
        TRACK,

        /** The browser connected, but the player published no track (AIMP and VLC on the emulator). */
        NO_TRACK,

        /** No media browser service, or it refused the connection. */
        UNAVAILABLE,
    }

    /**
     * Shows [packageName] with the track it would resume, without playback and without opening its
     * activity: its media browser session (prepared, or the recent root of Android 11 media
     * resumption) joins the observed sessions.
     */
    private suspend fun prepareQuietly(packageName: String): QuietPrepare {
        if (hasTrack(packageName)) {
            Timber.i("%s already shows a track; nothing to prepare", packageName)
            return QuietPrepare.TRACK
        }
        val starter = backgroundPlayerStarter ?: return QuietPrepare.UNAVAILABLE
        // Prepare is not playback, but a player that takes audio focus for it would hit the call.
        val prepared = starter.connectAndPrepare(
            packageName = packageName,
            allowPrepare = !CallGuard.isCallActive(context),
        ) ?: return QuietPrepare.UNAVAILABLE
        preparedBrowserConnection.getAndSet(prepared.connection)?.close()
        rememberOnlineMediaPackage(packageName)
        currentMediaPackageRef.set(packageName)
        sessionObserver.addPreparedSession(prepared.session)
        return if (prepared.session.metadata().hasPlayerContent(packageName) || hasTrack(packageName)) {
            QuietPrepare.TRACK
        } else {
            QuietPrepare.NO_TRACK
        }
    }

    private fun hasTrack(packageName: String): Boolean =
        configuredController(packageName)?.let { controller ->
            sessionObserver.metadataOf(controller).hasPlayerContent(
                controller.packageName,
                sessionObserver.playbackStateOf(controller),
            )
        } == true

    private suspend fun launchPackageAndMaybePlay(
        packageName: String,
        autoplay: Boolean,
        returnHomeAfterLaunch: Boolean,
    ): Boolean {
        onUserAction?.invoke()
        Timber.i("Starting configured media package %s (autoplay=%s)", packageName, autoplay)
        if (autoplay) {
            startInBackgroundAndPlay(packageName)?.let { return it }
        } else {
            // Some players (AIMP, VLC) load their last track only when their activity opens.
            when (prepareQuietly(packageName)) {
                QuietPrepare.TRACK -> return true
                QuietPrepare.NO_TRACK ->
                    Timber.i("%s showed no track in the background; launching its activity", packageName)
                QuietPrepare.UNAVAILABLE ->
                    Timber.i("%s cannot be prepared in the background; launching its activity", packageName)
            }
        }
        val launched = launchPackage?.let { callback ->
            runCatching { callback(packageName) }
                .onFailure { Timber.w(it, "Could not launch configured media package $packageName") }
                .getOrDefault(false)
        } ?: launchConfiguredPackage(packageName)
        if (!launched) return false
        if (!autoplay) {
            if (returnHomeAfterLaunch) returnHomeScreen()
            return true
        }

        val sessionFound = awaitSession(packageName, sessionWaitTimeoutMs)
        val result = if (sessionFound != null) {
            playAndConfirm(packageName, sessionFound)
        } else {
            Timber.w("Configured media package %s did not publish a MediaSession", packageName)
            false
        }
        if (returnHomeAfterLaunch) returnHomeScreen()
        return result
    }

    /**
     * Starts the player through its MediaBrowserService, then its media button receiver, without
     * opening its activity. Returns null when neither path produced a session, so the caller falls
     * back to the launch intent; otherwise returns whether playback was confirmed.
     */
    private suspend fun startInBackgroundAndPlay(packageName: String): Boolean? {
        val starter = backgroundPlayerStarter ?: return null
        starter.connectAndPlay(packageName)?.let { connection ->
            val controller = awaitSession(packageName, browserSessionWaitTimeoutMs)
            if (controller == null) {
                Timber.i("%s accepted its media browser but published no session", packageName)
                connection.close()
            } else {
                Timber.i("Started %s through its media browser", packageName)
                val playing = playAndConfirm(packageName, controller)
                if (playing) {
                    retainedBrowserConnection.getAndSet(connection)?.close()
                } else {
                    connection.close()
                }
                return playing
            }
        }
        if (starter.sendMediaButtonPlay(packageName)) {
            awaitSession(packageName, backgroundSessionWaitTimeoutMs)?.let { controller ->
                Timber.i("Started %s through its media button receiver", packageName)
                return playAndConfirm(packageName, controller)
            }
        }
        Timber.i("%s published no session after background start; launching its activity", packageName)
        return null
    }

    private suspend fun playAndConfirm(
        packageName: String,
        initialController: MediaController,
    ): Boolean {
        var controller = initialController
        if (controller.playbackState?.state == PlaybackState.STATE_PLAYING) {
            setCurrentMediaPackage(packageName)
            publish(controller)
            return true
        }

        autoplayConfirmDelaysMs.forEachIndexed { attempt, confirmDelayMs ->
            runCatching { controller.transportControls.play() }
                .onFailure {
                    Timber.w(it, "Could not request playback from $packageName (attempt ${attempt + 1})")
                }
            delay(confirmDelayMs.coerceAtLeast(1L))
            controller = configuredController(packageName) ?: controller
            if (controller.playbackState?.state == PlaybackState.STATE_PLAYING) {
                setCurrentMediaPackage(packageName)
                publish(controller)
                return true
            }
        }

        runCatching {
            val eventTime = android.os.SystemClock.uptimeMillis()
            val downSent = controller.dispatchMediaButtonEvent(
                KeyEvent(eventTime, eventTime, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY, 0),
            )
            val upSent = controller.dispatchMediaButtonEvent(
                KeyEvent(eventTime, eventTime, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PLAY, 0),
            )
            downSent || upSent
        }.onFailure {
            Timber.w(it, "Could not send MEDIA_PLAY to configured media package $packageName")
        }
        delay(autoplayMediaKeyConfirmDelayMs.coerceAtLeast(1L))
        controller = configuredController(packageName) ?: controller
        if (controller.playbackState?.state == PlaybackState.STATE_PLAYING) {
            setCurrentMediaPackage(packageName)
            publish(controller)
            return true
        }

        Timber.w("Configured media package %s stayed paused after autoplay requests", packageName)
        return false
    }

    private fun configuredController(packageName: String): MediaController? =
        sessionObserver.getActiveControllers().firstOrNull { it.packageName == packageName }

    private fun launchConfiguredPackage(packageName: String): Boolean {
        val launchIntent = context.packageManager.getLaunchIntentForPackage(packageName)
            ?: run {
                Timber.w("No launch intent for configured media package %s", packageName)
                return false
            }
        launchIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        return runCatching { context.startActivity(launchIntent) }
            .onFailure { Timber.w(it, "Could not launch configured media package $packageName") }
            .isSuccess
    }

    private suspend fun awaitSession(packageName: String, timeoutMs: Long): MediaController? =
        withTimeoutOrNull(timeoutMs.coerceAtLeast(1L)) {
            var poll = 0
            while (true) {
                sessionObserver.getActiveControllers()
                    .firstOrNull { it.packageName == packageName }
                    ?.let { return@withTimeoutOrNull it }
                val delayMs = sessionPollDelaysMs
                    .getOrElse(poll) { sessionPollDelaysMs.lastOrNull() ?: 1_000L }
                    .coerceAtLeast(1L)
                delay(delayMs)
                poll++
            }
            null
        }

    private fun returnHomeScreen() {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching { context.startActivity(homeIntent) }
            .onFailure { Timber.w(it, "Could not return to HOME after starting media package") }
    }

    override suspend fun setSource(
        source: BridgeAudioSource,
        appSource: String?,
        autoplay: Boolean,
    ): Boolean = setSourceInternal(
        source = source,
        appSource = appSource,
        autoplay = autoplay,
        launchConfiguredOnlinePackage = false,
    )

    /**
     * A player tile: ONLINE goes to [packageName], which becomes the remembered Online player and
     * starts through the same session, browser, media-key and launch paths as the default player.
     * The player that played before is paused only after the new one confirms playback, so a
     * failed start leaves it playing.
     */
    override suspend fun selectPlayer(packageName: String, autoplay: Boolean): Boolean {
        onUserAction?.invoke()
        if (packageName == context.packageName || !isInstalled(packageName)) {
            Timber.w("Player %s is not installed or not visible", packageName)
            return false
        }
        rememberOnlineMediaPackage(packageName)
        currentMediaPackageRef.set(packageName)
        val center = mediaCenter()
        val onlineSelected = (center == null || runCatching { center.currentAudioSource }
            .getOrNull() == MediaCenterConstant.AudioSource.AUDIO_SOURCE_ONLINE) &&
            !isOpenHeadunitPackage(displayedMediaPackage())
        if (!onlineSelected) {
            // The OneOS ONLINE request without autoplay; the player itself starts below.
            if (!setSource(BridgeAudioSource.ONLINE, appSource = null, autoplay = false)) return false
        } else if (center == null) {
            stateHub?.onSourceChanged(
                MediaCenterConstant.AudioSource.AUDIO_SOURCE_ONLINE,
                MediaCenterConstant.AppSource.UNKNOWN,
            )
        }
        val controller = configuredController(packageName)
        if (!autoplay) {
            // A tile does not open the player's activity: without a track the card stays empty.
            if (controller != null && sessionObserver.metadataOf(controller).hasPlayerContent(
                    controller.packageName,
                    sessionObserver.playbackStateOf(controller),
                )
            ) {
                publish(controller)
            } else if (prepareQuietly(packageName) != QuietPrepare.TRACK) {
                controller?.let(::publish)
            }
            return true
        }
        val playing = if (controller != null) {
            playAndConfirm(packageName, controller)
        } else {
            launchPackageAndMaybePlay(
                packageName = packageName,
                autoplay = true,
                returnHomeAfterLaunch = preferences.minimizeOnlinePlayerAfterAutostart,
            )
        }
        if (playing) pauseOtherPlayers(packageName)
        return playing
    }

    private fun pauseOtherPlayers(packageName: String): List<MediaController> {
        val playing = sessionObserver.getActiveControllers()
            .filter {
                it.packageName != packageName &&
                    it.packageName !in CARPLAY_MEDIA_SESSION_PACKAGES &&
                    !sessionObserver.isNativeBluetoothController(it) &&
                    PlayerSessionSelector.isPlaying(it.playbackState?.state)
            }
        playing.forEach { other ->
            Timber.i("Pausing %s after switching to %s", other.packageName, packageName)
            runCatching { other.transportControls.pause() }.onFailure(Timber::w)
        }
        return playing
    }

    private fun openHeadunitController(): MediaController? {
        val controllers = sessionObserver.getActiveControllers()
            .filter { isOpenHeadunitPackage(it.packageName) }
        return controllers.firstOrNull { controller ->
            val state = sessionObserver.playbackStateOf(controller)
            PlayerSessionSelector.isPlaying(state?.state)
        } ?: controllers.firstOrNull { controller ->
            val state = sessionObserver.playbackStateOf(controller)
            sessionObserver.metadataOf(controller).hasPlayerContent(controller.packageName, state)
        }
    }

    internal fun pauseCompetingSources(owner: String) {
        pauseOtherPlayers(owner)
        // G636 CarPlayService already sends iAP Pause on radio focus gain. A second
        // press before the phone acknowledges the first can restart CarPlay.
        if (owner == RADIO_OWNER_PACKAGE || owner == CARPLAY_MEDIA_SESSION_PACKAGE) return
        if (stateHub?.isCarPlayConfirmed() == true &&
            carPlayBridge?.isPlaying == true && !carPlayBridge.pause()
        ) {
            Timber.w("CarPlay pause was not delivered after %s started", owner)
        }
    }

    private fun pauseOpenHeadunitSessions() {
        sessionObserver.getActiveControllers()
            .filter {
                isOpenHeadunitPackage(it.packageName) &&
                    PlayerSessionSelector.isPlaying(sessionObserver.playbackStateOf(it)?.state)
            }
            .forEach { controller ->
                Timber.i("Pausing Open Headunit session %s after source switch", controller.packageName)
                runCatching { controller.transportControls.pause() }.onFailure(Timber::w)
            }
        if (isOpenHeadunitPackage(currentMediaPackageRef.get())) {
            currentMediaPackageRef.set(
                lastOnlineMediaPackageRef.get().ifBlank { defaultMediaPackage() },
            )
        }
    }

    private fun isInstalled(packageName: String): Boolean =
        runCatching { context.packageManager.getApplicationInfo(packageName, 0) }.isSuccess

    private suspend fun setSourceInternal(
        source: BridgeAudioSource,
        appSource: String?,
        autoplay: Boolean,
        launchConfiguredOnlinePackage: Boolean,
    ): Boolean {
        onUserAction?.invoke()
        if (source == BridgeAudioSource.CARPLAY || source == BridgeAudioSource.CPAA) carPlayBridge?.refreshSession()
        val androidAuto = when (source) {
            BridgeAudioSource.ANDROID_AUTO -> openHeadunitController() ?: return false
            BridgeAudioSource.CARPLAY -> {
                if (stateHub?.isCarPlayConfirmed() != true) return false
                null
            }
            // Legacy defaults can be honoured only when exactly one projection is available.
            BridgeAudioSource.CPAA -> {
                val controller = openHeadunitController()
                if ((controller != null) == (stateHub?.isCarPlayConfirmed() == true)) return false
                controller
            }
            else -> null
        }
        if (source == BridgeAudioSource.ONLINE) {
            pauseOpenHeadunitSessions()
        }
        val center = mediaCenter()
        if (center == null) {
            if (androidAuto != null) {
                setCurrentMediaPackage(androidAuto.packageName)
                publish(androidAuto)
                pauseOtherPlayers(androidAuto.packageName)
                return if (autoplay) {
                    playAndConfirm(androidAuto.packageName, androidAuto)
                } else {
                    true
                }
            }
            if (source != BridgeAudioSource.ONLINE) return false
            Timber.i("OneOS MediaCenter unavailable; applying Android ONLINE source path")
            stateHub?.beginSourceTransition(
                target = BridgeAudioSource.ONLINE,
                displayTarget = BridgeAudioSource.ONLINE,
            )
            stateHub?.onSourceChanged(
                MediaCenterConstant.AudioSource.AUDIO_SOURCE_ONLINE,
                MediaCenterConstant.AppSource.UNKNOWN,
            )
            val configuredOnlinePackage = defaultMediaPackage().takeIf(String::isNotBlank)
            if (launchConfiguredOnlinePackage && configuredOnlinePackage != null) {
                return launchPackageAndMaybePlay(
                    packageName = configuredOnlinePackage,
                    autoplay = autoplay,
                    returnHomeAfterLaunch = preferences.minimizeOnlinePlayerAfterAutostart,
                ).also { launched ->
                    if (launched && !autoplay) {
                        holdPausedAfterStartup(
                            null, MediaCenterConstant.AudioSource.AUDIO_SOURCE_ONLINE, configuredOnlinePackage,
                        )
                    }
                }
            }
            if (!autoplay) {
                val sessionPackage = preferredOnlineSession()?.packageName
                sessionPackage?.let(::configuredController)?.let(::publish)
                return true
            }

            val sessionPackage = preferredOnlineSession()?.packageName
            val controller = sessionPackage?.let(::configuredController)
            if (controller != null) {
                return playAndConfirm(controller.packageName, controller)
            }
            return if (configuredOnlinePackage != null) {
                launchPackageAndMaybePlay(
                    packageName = configuredOnlinePackage,
                    autoplay = true,
                    returnHomeAfterLaunch = preferences.minimizeOnlinePlayerAfterAutostart,
                )
            } else {
                true
            }
        }
        val effectiveBridgeTarget = when {
            androidAuto != null -> BridgeAudioSource.ONLINE
            source == BridgeAudioSource.CARPLAY -> BridgeAudioSource.CPAA
            else -> source
        }
        val oneOsSource = effectiveBridgeTarget.toOneOsSource()
        val oneOsApp = appSource?.let { runCatching { MediaCenterConstant.AppSource.valueOf(it) }.getOrNull() }
            ?: MediaCenterConstant.AppSource.UNKNOWN
        val sourceSwitch = ConfirmedSourceSwitch(
            currentSource = {
                runCatching { center.currentAudioSource.toBridgeSource() }.getOrNull()
            },
            sourceWaitTimeoutMs = sourceWaitTimeoutMs,
            sourcePollDelaysMs = sourcePollDelaysMs,
            autoplayConfirmDelaysMs = autoplayConfirmDelaysMs,
        )
        val transitionGeneration = stateHub?.beginSourceTransition(
            target = effectiveBridgeTarget,
            displayTarget = if (androidAuto != null) BridgeAudioSource.ANDROID_AUTO else source,
        )

        return runCatching {
            rememberOnlineSessionBeforeLeaving(center, oneOsSource)
            // Re-requesting the selected source can take audio focus even without autoplay.
            val startupWithoutAutoplay = launchConfiguredOnlinePackage && !autoplay
            val skipRequest = startupWithoutAutoplay || oneOsSource == MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT
            val sourceConfirmed = if (
                skipRequest && runCatching { center.currentAudioSource }.getOrNull() == oneOsSource
            ) {
                true
            } else {
                sourceSwitch.requestAndConfirm(
                    target = effectiveBridgeTarget,
                    requestTarget = {
                        if (oneOsSource == MediaCenterConstant.AudioSource.AUDIO_SOURCE_ONLINE &&
                            oneOsApp == MediaCenterConstant.AppSource.UNKNOWN
                        ) {
                            center.requestAudioSource(oneOsSource, MediaCenterConstant.AppSource.WECARFLOW)
                        } else if (oneOsApp != MediaCenterConstant.AppSource.UNKNOWN) {
                            center.requestAudioSource(oneOsSource, oneOsApp)
                        } else {
                            center.requestAudioSource(oneOsSource)
                        }
                    },
                )
            }
            if (!sourceConfirmed) {
                Timber.w("OneOS did not confirm source %s within timeout", effectiveBridgeTarget.name)
                return@runCatching false
            }

            // Publish only the confirmed target. Intermediate source callbacks are filtered by
            // MediaStateHub while this transition generation is active.
            stateHub?.onSourceChanged(oneOsSource, oneOsApp)

            if (androidAuto != null) {
                setCurrentMediaPackage(androidAuto.packageName)
                publish(androidAuto)
                pauseOtherPlayers(androidAuto.packageName)
                return@runCatching if (autoplay) {
                    playAndConfirm(androidAuto.packageName, androidAuto)
                } else {
                    true
                }
            }

            val configuredOnlinePackage = if (
                launchConfiguredOnlinePackage &&
                oneOsSource == MediaCenterConstant.AudioSource.AUDIO_SOURCE_ONLINE
            ) {
                defaultMediaPackage().takeIf(String::isNotBlank)
            } else {
                null
            }
            val operationSucceeded = if (configuredOnlinePackage != null) {
                launchPackageAndMaybePlay(
                    packageName = configuredOnlinePackage,
                    autoplay = autoplay,
                    returnHomeAfterLaunch = preferences.minimizeOnlinePlayerAfterAutostart,
                )
            } else if (!autoplay) {
                true
            } else {
                autoplayConfirmedSource(center, sourceSwitch, oneOsSource)
            }
            if (startupWithoutAutoplay && operationSucceeded) {
                holdPausedAfterStartup(center, oneOsSource, configuredOnlinePackage)
            }
            refreshConfirmedSourceState(center, oneOsSource)
            operationSucceeded
        }.onFailure(Timber::e).getOrDefault(false)
            .also { succeeded ->
                if (!succeeded && transitionGeneration != null) {
                    stateHub?.cancelSourceTransition(transitionGeneration)
                    onSourceSwitchFailed()
                }
            }
    }

    /**
     * Startup selected [target] without playback. Tells its player explicitly that it is paused, so
     * the end of a call or a voice assistant phrase (audio focus gain) does not start it. A source
     * that already plays is left alone. CarPlay is controlled by the phone and is not touched.
     */
    private suspend fun holdPausedAfterStartup(
        center: MediaCenterManager?,
        target: MediaCenterConstant.AudioSource,
        onlinePackage: String?,
    ) {
        val online = target == MediaCenterConstant.AudioSource.AUDIO_SOURCE_ONLINE
        if (online && onlinePackage == null) return
        if (target == MediaCenterConstant.AudioSource.AUDIO_SOURCE_CPAA) return

        // Allow a late session or focus callback, but never retry a pause or follow a source change.
        for (attempt in 1..3) {
            delay(STARTUP_PAUSE_DELAY_MS)
            if (center != null && runCatching { center.currentAudioSource }.getOrNull() != target) return
            if (online) {
                val controllers = sessionObserver.getActiveControllers()
                if (controllers.any { PlayerSessionSelector.isPlaying(it.playbackState?.state) }) return
                val controller = controllers.firstOrNull { it.packageName == onlinePackage } ?: continue
                val state = controller.playbackState?.state ?: continue
                if (state != PlaybackState.STATE_PAUSED && state != PlaybackState.STATE_STOPPED) return
                Timber.i("Startup without autoplay: %s pause sent=%b", onlinePackage, sessionTarget(controller).pause())
                return
            }
            if (center == null) return
            if (attempt < 3 && runCatching { center.focusedAudioSource }.getOrNull() != target) continue
            runCatching {
                if (target == MediaCenterConstant.AudioSource.AUDIO_SOURCE_RADIO) {
                    val radio = center.radioManager
                    if (!isRadioPlaying(radio.radioStatus) && center.currentAudioSource == target) {
                        Timber.i("Startup without autoplay: radio pause sent=%b", radio.pause())
                    }
                } else {
                    val player = center.musicManagerMap[target] ?: return
                    if (player.currentPlayState != MediaCenterConstant.PlayState.MUSIC_STATE_PLAY &&
                        center.currentAudioSource == target
                    ) {
                        player.pause()
                        Timber.i("Startup without autoplay: requested pause for %s", target)
                    }
                }
            }.onFailure(Timber::w)
            return
        }
    }

    private suspend fun autoplayConfirmedSource(
        center: MediaCenterManager,
        sourceSwitch: ConfirmedSourceSwitch,
        target: MediaCenterConstant.AudioSource,
    ): Boolean {
        val targetSource = target.toBridgeSource()
        return when (target) {
            MediaCenterConstant.AudioSource.AUDIO_SOURCE_RADIO -> {
                val radio = center.radioManager
                sourceSwitch.playAndConfirm(
                    target = targetSource,
                    sendPlay = {
                        radio.requestAudioSource()
                        delay(300L)
                        radio.play()
                    },
                    isPlaying = { isRadioPlaying(radio.radioStatus) },
                )
            }

            MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT -> sourceSwitch.playAndConfirmWithFallbackAfterUpdate(
                target = targetSource,
                sendPlay = { playBluetooth(center) },
                fallbackSendPlay = { playBluetoothMediaSession(center) },
                playbackGeneration = { oneOsPlayStateGeneration(target) },
                isPlaying = {
                    center.musicAdapterManager.currentPlayState ==
                        MediaCenterConstant.PlayState.MUSIC_STATE_PLAY
                },
            )

            MediaCenterConstant.AudioSource.AUDIO_SOURCE_USB -> sourceSwitch.playAndConfirm(
                target = targetSource,
                sendPlay = { playMusicAdapter(center, target) },
                isPlaying = {
                    center.musicAdapterManager.currentPlayState ==
                        MediaCenterConstant.PlayState.MUSIC_STATE_PLAY
                },
            )

            MediaCenterConstant.AudioSource.AUDIO_SOURCE_CPAA -> {
                if (stateHub?.isCarPlayConfirmed() != true) return false
                // Wait briefly for Online and OHU to pause before starting the iPhone.
                val previous = pauseOtherPlayers(CARPLAY_MEDIA_SESSION_PACKAGE)
                for (waitMs in sourcePollDelaysMs) {
                    if (previous.none { PlayerSessionSelector.isPlaying(it.playbackState?.state) }) break
                    delay(waitMs)
                }
                // G636 may acknowledge iAP Play after the normal retry interval. A second
                // press before that callback can leave the phone paused again.
                val bridge = carPlayBridge ?: return false
                if (center.currentAudioSource != target) return false
                if (!bridge.isPlaying && !bridge.play()) return false
                for (waitMs in autoplayConfirmDelaysMs) {
                    if (bridge.isPlaying) break
                    delay(waitMs)
                    if (center.currentAudioSource != target) return false
                }
                bridge.isPlaying
            }

            MediaCenterConstant.AudioSource.AUDIO_SOURCE_ONLINE -> {
                val sessionPackage = preferredOnlineSession()?.packageName
                val controller = sessionPackage?.let(::configuredController)
                if (controller != null) {
                    playAndConfirm(controller.packageName, controller)
                } else {
                    val defaultPkg = defaultMediaPackage()
                    defaultPkg.isNotBlank() && launchPackageAndMaybePlay(
                        packageName = defaultPkg,
                        autoplay = true,
                        returnHomeAfterLaunch = preferences.minimizeOnlinePlayerAfterAutostart,
                    )
                }
            }

            else -> false
        }
    }

    private fun rememberOnlineSessionBeforeLeaving(
        center: MediaCenterManager,
        targetSource: MediaCenterConstant.AudioSource,
    ) {
        if (targetSource == MediaCenterConstant.AudioSource.AUDIO_SOURCE_ONLINE) return
        val currentSource = runCatching { center.currentAudioSource }.getOrNull()
        if (currentSource != MediaCenterConstant.AudioSource.AUDIO_SOURCE_ONLINE) return

        rememberOnlineMediaPackage(selectPlayerSession()?.packageName.orEmpty())
    }

    internal fun preferredOnlineSession(): MediaSessionCommandTarget? {
        val controllers = sessionObserver.getActiveControllers()
            .filterNot { isOpenHeadunitPackage(it.packageName) }
        val rememberedPackage = lastOnlineMediaPackageRef.get()
        if (rememberedPackage.isNotBlank()) {
            controllers
                .firstOrNull { it.packageName == rememberedPackage }
                ?.let { return sessionTarget(it) }
        }
        val configuredPackage = defaultMediaPackage()
        if (configuredPackage.isNotBlank()) {
            controllers
                .firstOrNull { it.packageName == configuredPackage }
                ?.let { return sessionTarget(it) }
        }
        return null
    }

    private fun rememberOnlineMediaPackage(packageName: String) {
        if (packageName.isNotBlank() && !isOpenHeadunitPackage(packageName)) {
            lastOnlineMediaPackageRef.set(packageName)
        }
    }

    override suspend fun sendCustomAction(action: String, playerPackage: String?): Boolean {
        val displayedPackage = displayedMediaPackage()
        if (playerPackage != null && playerPackage != displayedPackage) return false
        onUserAction?.invoke()
        val publishers = sessionObserver.getActiveControllers().filter { controller ->
            (playerPackage == null || controller.packageName == playerPackage) &&
                controller.playbackState?.customActions.orEmpty().any { it.action == action }
        }
        val controller = publishers.firstOrNull { it.packageName == displayedPackage }
            ?: publishers.firstOrNull { it.packageName == currentMediaPackage() }
            ?: publishers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: publishers.firstOrNull()
            ?: return false
        return runCatching {
            controller.transportControls.sendCustomAction(action, null)
            true
        }.onFailure(Timber::e).getOrDefault(false)
    }

    override suspend fun tuneRadio(target: RadioStationTarget, autoplay: Boolean): Boolean {
        onUserAction?.invoke()
        val center = mediaCenter() ?: return false
        if (!setSource(BridgeAudioSource.RADIO, appSource = null, autoplay = false)) return false

        delay(250L)
        val radio = center.radioManager
        radio.requestAudioSource()
        if (runCatching { radio.band }.getOrNull() != target.band) {
            runCatching { radio.setBandAsync(target.band) }.onFailure(Timber::e)
            delay(150L)
        }
        val tuned = runCatching {
            radio.tuneFrequency(target.toOneOsFrequency()) || radio.setFrequency(target.frequencyKHz)
        }.onFailure(Timber::e).getOrDefault(false)
        if (!tuned) return false
        if (autoplay) {
            delay(150L)
            radio.play()
        }
        return true
    }

    fun radioStationLists(includeFavorites: Boolean): RadioStationLists? {
        val center = mediaCenter() ?: return null
        val radio = center.radioManager.takeIf { it.isAlive } ?: return null
        val favorites = if (includeFavorites) mergeRadioStations(
            runCatching { radio.collectionStationsList }.getOrNull().orEmpty(),
        ).take(MAX_RADIO_STATIONS_PER_LIST) else emptyList()
        val saved = mergeRadioStations(
            buildList {
                addAll(runCatching { radio.scanStationsList }.getOrNull().orEmpty())
                addAll(runCatching { radio.radioStationsNameList }.getOrNull().orEmpty())
            },
        ).take(MAX_RADIO_STATIONS_PER_LIST)

        fun mapStation(frequency: Frequency, favorite: Boolean): RadioStationSnapshot {
            val catalogStation = radioCatalogRepository.lookup(frequency.frequency)
            return frequency.toRadioStationSnapshot(
                catalogStation = catalogStation,
                favorite = favorite,
                artworkUri = catalogStation?.let(radioCatalogRepository::artworkUri).orEmpty(),
            )
        }

        return RadioStationLists(
            saved = saved.map { station ->
                mapStation(station, favorites.any { sameRadioStation(station, it) }).let {
                    if (includeFavorites) it else it.copy(favorite = false)
                }
            },
            favorites = favorites.map { mapStation(it, favorite = true) },
        )
    }

    private fun playBluetooth(center: MediaCenterManager): Boolean {
        if (runCatching { center.currentAudioSource }
                .getOrNull() != MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT
        ) {
            return false
        }
        val adapterResult = runCatching { center.musicAdapterManager.play() }.getOrDefault(0)
        return adapterResult == 1
    }

    private fun playBluetoothMediaSession(center: MediaCenterManager): Boolean {
        if (runCatching { center.currentAudioSource }
                .getOrNull() != MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT
        ) return false

        val btController = sessionObserver.getActiveControllers().firstOrNull { controller ->
            val pkg = controller.packageName?.lowercase(java.util.Locale.ROOT).orEmpty()
            pkg.contains("bluetooth") || pkg.contains("a2dp") || pkg.contains("btservice")
        }
        if (btController != null) {
            return runCatching {
                btController.transportControls.play()
                true
            }.onFailure(Timber::e).getOrDefault(false)
        }
        return false
    }

    private suspend fun refreshConfirmedSourceState(
        center: MediaCenterManager,
        target: MediaCenterConstant.AudioSource,
    ) {
        if (target == MediaCenterConstant.AudioSource.AUDIO_SOURCE_ONLINE) {
            val packageName = preferredOnlineSession()?.packageName ?: return
            configuredController(packageName)?.let(::publish)
            return
        }
        if (target !in setOf(
                MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT,
                MediaCenterConstant.AudioSource.AUDIO_SOURCE_USB,
                MediaCenterConstant.AudioSource.AUDIO_SOURCE_YUNTING,
                MediaCenterConstant.AudioSource.AUDIO_SOURCE_CPAA,
            )
        ) return

        SOURCE_STATE_REFRESH_DELAYS_MS.forEach { refreshDelayMs ->
            if (refreshDelayMs > 0L) delay(refreshDelayMs)
            if (runCatching { center.currentAudioSource }.getOrNull() != target) return
            val adapter = center.musicAdapterManager
            val data = runCatching { adapter.currentMediaData }.getOrNull()
            if (data != null) stateHub?.onOneOsMediaData(target, data)
            runCatching { adapter.currentPlayState }.getOrNull()?.let {
                stateHub?.onOneOsPlayState(target, it)
            }
            val meaningful = data != null && (
                !data.id.isNullOrBlank() || !data.name.isNullOrBlank() || !data.artist.isNullOrBlank()
            )
            if (meaningful) return
        }
    }

    private fun playMusicAdapter(
        center: MediaCenterManager,
        target: MediaCenterConstant.AudioSource,
    ): Boolean {
        if (runCatching { center.currentAudioSource }.getOrNull() != target) return false
        return runCatching { center.musicAdapterManager.play() == 1 }
            .onFailure(Timber::e)
            .getOrDefault(false)
    }

    private fun executeCarPlay(request: MediaCommandRequest): Boolean {
        if (stateHub?.isCarPlayConfirmed() != true) return false
        val bridge = carPlayBridge ?: return false
        return when (request.command) {
            MediaCommand.PLAY -> bridge.play()
            MediaCommand.PAUSE -> bridge.pause()
            MediaCommand.TOGGLE -> bridge.toggle()
            MediaCommand.NEXT -> bridge.next()
            MediaCommand.PREVIOUS -> bridge.previous()
            MediaCommand.SEEK_TO,
            MediaCommand.SET_SOURCE -> false
            MediaCommand.TUNE_RADIO -> false
            MediaCommand.CUSTOM_ACTION -> false
        }
    }

    private fun executeRadio(
        mediaCenter: MediaCenterManager,
        request: MediaCommandRequest,
    ): Boolean {
        val radio = mediaCenter.radioManager
        val status = if (request.command == MediaCommand.TOGGLE) radio.radioStatus else 0
        return when (radioPlaybackAction(request.command, status)) {
            RadioPlaybackAction.PLAY -> {
                radio.requestAudioSource()
                radio.play()
            }

            RadioPlaybackAction.PAUSE -> radio.pause()
            null -> when (request.command) {
                MediaCommand.NEXT -> radio.seekAsync(0)
                MediaCommand.PREVIOUS -> radio.seekAsync(1)
                MediaCommand.SEEK_TO,
                MediaCommand.SET_SOURCE,
                MediaCommand.PLAY,
                MediaCommand.PAUSE,
                MediaCommand.TOGGLE -> false
                MediaCommand.TUNE_RADIO -> false
                MediaCommand.CUSTOM_ACTION -> false
            }
        }
    }

    private fun executeMusicAdapter(
        mediaCenter: MediaCenterManager,
        request: MediaCommandRequest,
    ): Boolean {
        val adapter = mediaCenter.musicAdapterManager
        val result = when (request.command) {
            MediaCommand.PLAY -> adapter.play()
            MediaCommand.PAUSE -> adapter.pause()
            MediaCommand.TOGGLE -> if (
                adapter.currentPlayState == MediaCenterConstant.PlayState.MUSIC_STATE_PLAY
            ) adapter.pause() else adapter.play()

            MediaCommand.NEXT -> adapter.next()
            MediaCommand.PREVIOUS -> adapter.prev()
            MediaCommand.SEEK_TO -> adapter.seekTo(request.position ?: return false)
            MediaCommand.SET_SOURCE -> return false
            MediaCommand.TUNE_RADIO -> return false
            MediaCommand.CUSTOM_ACTION -> return false
        }
        return result == 1
    }
}

class CarPlayMediaSessionTarget(
    private val bridge: CarPlayNativeBridge,
) : MediaSessionCommandTarget {
    override val packageName: String get() = CarPlayNativeBridge.CARPLAY_PACKAGE
    override val lastPositionUpdateTime: Long get() = bridge.lastCoverTimestamp
    override val playbackState: SessionPlaybackState
        get() = if (bridge.isPlaying) SessionPlaybackState.PLAYING else SessionPlaybackState.NOT_PLAYING
    override val capabilities: Long
        get() = MediaCapabilities.BASIC_PLAYBACK or MediaCapabilities.TRACK_NAVIGATION or MediaCapabilities.TOGGLE

    override fun play(): Boolean = bridge.play()
    override fun pause(): Boolean = bridge.pause()
    override fun toggle(): Boolean = bridge.toggle()
    override fun next(): Boolean = bridge.next()
    override fun previous(): Boolean = bridge.previous()
    override fun seekTo(position: Long): Boolean = false
}

fun BridgeAudioSource.toOneOsSource(): MediaCenterConstant.AudioSource = when (this) {
    BridgeAudioSource.USB -> MediaCenterConstant.AudioSource.AUDIO_SOURCE_USB
    BridgeAudioSource.BT -> MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT
    BridgeAudioSource.RADIO -> MediaCenterConstant.AudioSource.AUDIO_SOURCE_RADIO
    BridgeAudioSource.ONLINE -> MediaCenterConstant.AudioSource.AUDIO_SOURCE_ONLINE
    BridgeAudioSource.OTHER -> MediaCenterConstant.AudioSource.AUDIO_SOURCE_OTHER
    BridgeAudioSource.YUNTING -> MediaCenterConstant.AudioSource.AUDIO_SOURCE_YUNTING
    BridgeAudioSource.ANDROID_AUTO -> MediaCenterConstant.AudioSource.AUDIO_SOURCE_ONLINE
    BridgeAudioSource.CARPLAY, BridgeAudioSource.CPAA -> MediaCenterConstant.AudioSource.AUDIO_SOURCE_CPAA
    BridgeAudioSource.UNKNOWN -> MediaCenterConstant.AudioSource.AUDIO_SOURCE_UNKNOWN
}

class AndroidMediaSessionTarget(
    private val controller: MediaController,
    private val state: () -> PlaybackState? = { controller.playbackState },
) : MediaSessionCommandTarget {
    override val packageName: String get() = controller.packageName.orEmpty()
    override val lastPositionUpdateTime: Long
        get() = state()?.lastPositionUpdateTime ?: 0L

    override val playbackState: SessionPlaybackState
        get() = if (PlayerSessionSelector.isPlaying(state()?.state)) {
            SessionPlaybackState.PLAYING
        } else SessionPlaybackState.NOT_PLAYING

    override val capabilities: Long
        get() {
            val actions = state()?.actions ?: 0L
            var caps = MediaCapabilities.fromPlaybackActions(actions)
            if (caps and MediaCapabilities.PLAY != 0L &&
                caps and MediaCapabilities.PAUSE != 0L
            ) {
                caps = caps or MediaCapabilities.TOGGLE
            }
            if (controller.packageName in CARPLAY_MEDIA_SESSION_PACKAGES &&
                (caps and (MediaCapabilities.BASIC_PLAYBACK or MediaCapabilities.TRACK_NAVIGATION) == 0L)
            ) {
                caps = caps or MediaCapabilities.BASIC_PLAYBACK or MediaCapabilities.TRACK_NAVIGATION
            }
            return caps
        }

    override fun play(): Boolean = runCatching {
        if (isIdle(state()?.state) && !isOpenHeadunitPackage(controller.packageName)) {
            // An idle player may have nothing loaded: Media3 ignores play() with an empty playlist
            // but resumes its last queue from a MEDIA_PLAY key, as after a cold start.
            val eventTime = android.os.SystemClock.uptimeMillis()
            val sent = listOf(KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP).map { action ->
                controller.dispatchMediaButtonEvent(
                    KeyEvent(eventTime, eventTime, action, KeyEvent.KEYCODE_MEDIA_PLAY, 0),
                )
            }
            if (sent.any { it }) return@runCatching true
        }
        controller.transportControls.play()
        true
    }.getOrDefault(false)

    private fun isIdle(state: Int?): Boolean = when (state) {
        null,
        PlaybackState.STATE_NONE,
        PlaybackState.STATE_STOPPED,
        PlaybackState.STATE_ERROR -> true
        else -> false
    }

    override fun pause(): Boolean = runCatching {
        controller.transportControls.pause()
        true
    }.getOrDefault(false)

    override fun next(): Boolean = runCatching {
        controller.transportControls.skipToNext()
        true
    }.getOrDefault(false)

    override fun previous(): Boolean = runCatching {
        controller.transportControls.skipToPrevious()
        true
    }.getOrDefault(false)

    override fun seekTo(position: Long): Boolean = runCatching {
        controller.transportControls.seekTo(position)
        true
    }.getOrDefault(false)
}
