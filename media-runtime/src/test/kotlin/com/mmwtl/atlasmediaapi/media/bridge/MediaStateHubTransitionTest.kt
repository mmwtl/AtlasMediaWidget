package com.mmwtl.atlasmediaapi.media.bridge

import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.media.session.MediaController
import com.geely.lib.oneosapi.mediacenter.constant.MediaCenterConstant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

@RunWith(RobolectricTestRunner::class)
class MediaStateHubTransitionTest {
    @Test
    fun `spontaneous Bluetooth remembers the playing package and radio cancels it`() {
        val events = mutableListOf<String?>()
        val f = fixture(onInterrupted = { events += it })
        f.repository.update {
            it.copy(backendConnected = true, audioSource = "ONLINE", ownerPackage = "com.example.player",
                playbackState = PlaybackState.STATE_PLAYING)
        }
        f.hub.onSourceChanged(MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT, MediaCenterConstant.AppSource.UNKNOWN)
        assertEquals(listOf("com.example.player"), events)
        f.hub.onSourceChanged(MediaCenterConstant.AudioSource.AUDIO_SOURCE_RADIO, MediaCenterConstant.AppSource.UNKNOWN)
        assertEquals(listOf("com.example.player", null), events)
    }

    @Test
    fun `requested Bluetooth cannot arm call recovery`() {
        val events = mutableListOf<String?>()
        val f = fixture(onInterrupted = { events += it })
        f.repository.update {
            it.copy(backendConnected = true, audioSource = "ONLINE", ownerPackage = "com.example.player",
                playbackState = PlaybackState.STATE_PLAYING)
        }
        f.hub.beginSourceTransition(BridgeAudioSource.BT)
        f.hub.onSourceChanged(MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT, MediaCenterConstant.AppSource.UNKNOWN)
        assertTrue(events.none { it != null })
    }

    @Test
    fun `focus pause before Bluetooth remembers the original player once`() {
        val events = mutableListOf<String?>()
        val f = fixture(onInterrupted = { events += it })
        f.repository.update { it.copy(backendConnected = true, audioSource = "ONLINE") }
        val context = RuntimeEnvironment.getApplication()
        val session = MediaSession(context, "interrupted")
        try {
            val controller = MediaController(context, session.sessionToken)
            shadowOf(controller).setPackageName("com.example.player")
            f.publishTrack(controller, PlaybackState.STATE_PLAYING)
            f.publishTrack(controller, PlaybackState.STATE_PAUSED)
            f.hub.onSourceChanged(MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT, MediaCenterConstant.AppSource.UNKNOWN)
            assertEquals(listOf("com.example.player"), events)
        } finally {
            session.release()
        }
    }

    @Test
    fun `intermediate source callbacks do not replace a pending target`() {
        val fixture = fixture()
        fixture.repository.update {
            it.copy(
                backendConnected = true,
                audioSource = BridgeAudioSource.ONLINE.name,
            )
        }

        fixture.hub.beginSourceTransition(BridgeAudioSource.USB)
        fixture.hub.onSourceChanged(
            MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT,
            MediaCenterConstant.AppSource.UNKNOWN,
        )
        assertEquals(BridgeAudioSource.ONLINE.name, fixture.repository.snapshot().audioSource)

        fixture.hub.onSourceChanged(
            MediaCenterConstant.AudioSource.AUDIO_SOURCE_USB,
            MediaCenterConstant.AppSource.UNKNOWN,
        )
        assertEquals(BridgeAudioSource.USB.name, fixture.repository.snapshot().audioSource)
    }

    @Test
    fun `active online session does not replace state during bluetooth transition`() {
        val fixture = fixture()
        fixture.repository.update {
            it.copy(
                backendConnected = true,
                audioSource = BridgeAudioSource.UNKNOWN.name,
            )
        }
        val session = MediaSession(RuntimeEnvironment.getApplication(), "online-during-bt-transition").apply {
            setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, "Online title")
                    .build(),
            )
            setPlaybackState(
                PlaybackState.Builder()
                    .setState(PlaybackState.STATE_PLAYING, 0L, 1f)
                    .build(),
            )
        }

        fixture.hub.beginSourceTransition(BridgeAudioSource.BT)
        fixture.hub.onMediaController(session.controller)

        assertEquals(BridgeAudioSource.UNKNOWN.name, fixture.repository.snapshot().audioSource)
        assertEquals("", fixture.repository.snapshot().title)

        fixture.hub.onSourceChanged(
            MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT,
            MediaCenterConstant.AppSource.UNKNOWN,
        )
        fixture.hub.onMediaController(session.controller)

        assertEquals(BridgeAudioSource.BT.name, fixture.repository.snapshot().audioSource)
        assertEquals("", fixture.repository.snapshot().title)
        session.release()
    }

    @Test
    fun `repeated source loss callback is emitted once until recovery`() {
        val events = mutableListOf<BridgeAudioSource>()
        val fixture = fixture { source, _ -> events += source }
        fixture.repository.update {
            it.copy(
                backendConnected = true,
                audioSource = BridgeAudioSource.BT.name,
                playbackState = PlaybackState.STATE_PLAYING,
            )
        }

        fixture.hub.onSourceAvailability(
            MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT,
            connected = false,
            available = false,
        )
        fixture.hub.onSourceAvailability(
            MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT,
            connected = false,
            available = false,
        )
        assertEquals(listOf(BridgeAudioSource.BT), events)

        fixture.hub.onSourceAvailability(
            MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT,
            connected = true,
            available = true,
        )
        fixture.hub.onSourceAvailability(
            MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT,
            connected = false,
            available = false,
        )
        assertEquals(listOf(BridgeAudioSource.BT, BridgeAudioSource.BT), events)
    }

    @Test
    fun `source callback is accepted only when it matches a known OneOS source`() {
        assertFalse(
            isCurrentSourceCallback(
                MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT,
                MediaCenterConstant.AudioSource.AUDIO_SOURCE_USB,
            ),
        )
        assertTrue(
            isCurrentSourceCallback(
                MediaCenterConstant.AudioSource.AUDIO_SOURCE_USB,
                MediaCenterConstant.AudioSource.AUDIO_SOURCE_USB,
            ),
        )
        assertFalse(
            isCurrentSourceCallback(
                MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT,
                MediaCenterConstant.AudioSource.AUDIO_SOURCE_UNKNOWN,
            ),
        )
    }

    @Test
    fun `late online callback is rejected after unknown resolves to bluetooth`() = runBlocking {
        val actualSources = ArrayDeque(
            listOf(
                MediaCenterConstant.AudioSource.AUDIO_SOURCE_UNKNOWN,
                MediaCenterConstant.AudioSource.AUDIO_SOURCE_UNKNOWN,
                MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT,
            ),
        )
        val waits = mutableListOf<Long>()

        val actualSource = awaitKnownCurrentSource(
            currentSource = { actualSources.removeFirst() },
            pollDelaysMs = listOf(0L, 50L, 100L),
            wait = { waits += it },
        )

        assertEquals(MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT, actualSource)
        assertEquals(listOf(50L, 100L), waits)
    }

    @Test
    fun `manual bluetooth callback is published after actual source confirmation`() = runBlocking {
        val actualSources = ArrayDeque(
            listOf(
                MediaCenterConstant.AudioSource.AUDIO_SOURCE_UNKNOWN,
                MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT,
            ),
        )

        val actualSource = awaitKnownCurrentSource(
            currentSource = { actualSources.removeFirst() },
            pollDelaysMs = listOf(0L, 50L),
            wait = {},
        )

        assertEquals(MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT, actualSource)
    }

    @Test
    fun `Open Headunit loss survives removal of track metadata and emits once per projection`() {
        val losses = mutableListOf<Pair<BridgeAudioSource, Boolean>>()
        val fixture = fixture { source, wasPlaying -> losses += source to wasPlaying }
        withOpenHeadunit(fixture) { controller ->
            fixture.hub.onOpenHeadunitProjecting()
            fixture.publishTrack(controller, PlaybackState.STATE_PLAYING)
            fixture.hub.onPlayerContentGone()
            assertEquals(BridgeAudioSource.ONLINE.name, fixture.repository.snapshot().audioSource)
            fixture.hub.onMediaController(null)
            assertTrue(losses.isEmpty())

            fixture.hub.onOpenHeadunitDisconnected(settingsRestart = false)
            fixture.hub.onOpenHeadunitDisconnected(settingsRestart = false)
            assertEquals(listOf(BridgeAudioSource.ANDROID_AUTO to true), losses)

            fixture.hub.onOpenHeadunitProjecting()
            fixture.publishTrack(controller, PlaybackState.STATE_PAUSED)
            fixture.hub.onOpenHeadunitDisconnected(settingsRestart = false)
            fixture.hub.onMediaController(null)
            assertEquals(listOf(BridgeAudioSource.ANDROID_AUTO to true, BridgeAudioSource.ANDROID_AUTO to false), losses)
        }
    }

    @Test
    fun `Open Headunit settings restart and manual source choice suppress automatic switching`() {
        val losses = mutableListOf<BridgeAudioSource>()
        val fixture = fixture { source, _ -> losses += source }
        withOpenHeadunit(fixture) { controller ->
            fixture.hub.onOpenHeadunitProjecting()
            fixture.publishTrack(controller, PlaybackState.STATE_PLAYING)
            fixture.hub.onOpenHeadunitDisconnected(settingsRestart = true)
            fixture.hub.onMediaController(null)

            fixture.hub.onOpenHeadunitProjecting()
            fixture.publishTrack(controller, PlaybackState.STATE_PLAYING)
            fixture.hub.beginSourceTransition(BridgeAudioSource.RADIO)
            fixture.hub.onOpenHeadunitDisconnected(settingsRestart = false)
            assertTrue(losses.isEmpty())
        }
    }

    @Test
    fun `Open Headunit loss still works when observation starts during projection`() {
        val losses = mutableListOf<Pair<BridgeAudioSource, Boolean>>()
        val fixture = fixture { source, playing -> losses += source to playing }
        withOpenHeadunit(fixture) { controller ->
            fixture.publishTrack(controller, PlaybackState.STATE_PLAYING)
            fixture.hub.onPlayerContentGone()
            fixture.hub.onOpenHeadunitDisconnected(settingsRestart = false)
            assertEquals(listOf(BridgeAudioSource.ANDROID_AUTO to true), losses)
        }
    }

    @Test
    fun `Open Headunit disconnect keeps autoplay across brief teardown pause after long playback but not long pause`() {
        val losses = mutableListOf<Pair<BridgeAudioSource, Boolean>>()
        val fixture = fixture { source, playing -> losses += source to playing }
        withOpenHeadunit(fixture) { controller ->
            fixture.hub.onOpenHeadunitProjecting()
            fixture.publishTrack(controller, PlaybackState.STATE_PLAYING)
            // Continuous playback for 30s without intermediate callbacks, then brief stop on USB pull.
            ShadowSystemClock.advanceBy(Duration.ofSeconds(30))
            fixture.publishTrack(controller, PlaybackState.STATE_STOPPED)
            ShadowSystemClock.advanceBy(Duration.ofMillis(100))
            fixture.hub.onOpenHeadunitDisconnected(settingsRestart = false)

            // Repeated STOPPED callbacks must not extend the 2.5s window.
            fixture.hub.onOpenHeadunitProjecting()
            fixture.publishTrack(controller, PlaybackState.STATE_PLAYING)
            ShadowSystemClock.advanceBy(Duration.ofSeconds(10))
            fixture.publishTrack(controller, PlaybackState.STATE_PAUSED)
            ShadowSystemClock.advanceBy(Duration.ofMillis(2_000))
            fixture.publishTrack(controller, PlaybackState.STATE_STOPPED)
            ShadowSystemClock.advanceBy(Duration.ofMillis(1_000))
            fixture.hub.onOpenHeadunitDisconnected(settingsRestart = false)

            assertEquals(listOf(BridgeAudioSource.ANDROID_AUTO to true, BridgeAudioSource.ANDROID_AUTO to false), losses)
        }
    }

    @Test
    fun `unrelated Open Headunit disconnect does not block later sessions or emit loss`() {
        val losses = mutableListOf<Pair<BridgeAudioSource, Boolean>>()
        val fixture = fixture { source, playing -> losses += source to playing }
        withOpenHeadunit(fixture) { controller ->
            fixture.hub.onOpenHeadunitDisconnected(settingsRestart = false)
            fixture.publishTrack(controller, PlaybackState.STATE_PLAYING)
            assertEquals(BridgeAudioSource.CPAA.name, fixture.repository.snapshot().audioSource)
            assertEquals("A track", fixture.repository.snapshot().title)
            assertTrue(losses.isEmpty())
        }
    }

    @Test
    fun `explicit Android Auto transition re-enables Open Headunit session after prior disconnect`() {
        val fixture = fixture()
        withOpenHeadunit(fixture) { controller ->
            fixture.hub.onOpenHeadunitProjecting()
            fixture.publishTrack(controller, PlaybackState.STATE_PLAYING)
            fixture.hub.onOpenHeadunitDisconnected(settingsRestart = false)
            fixture.hub.onMediaController(null)

            fixture.hub.beginSourceTransition(
                target = BridgeAudioSource.ONLINE,
                displayTarget = BridgeAudioSource.ANDROID_AUTO,
            )
            fixture.hub.onSourceChanged(
                MediaCenterConstant.AudioSource.AUDIO_SOURCE_ONLINE,
                MediaCenterConstant.AppSource.UNKNOWN,
            )
            fixture.publishTrack(controller, PlaybackState.STATE_PLAYING)
            assertEquals(BridgeAudioSource.CPAA.name, fixture.repository.snapshot().audioSource)
            assertEquals("A track", fixture.repository.snapshot().title)
        }
    }

    @Test
    fun `paused background player before Open Headunit disconnect does not suppress loss while playing player does`() {
        val losses = mutableListOf<Pair<BridgeAudioSource, Boolean>>()
        val fixture = fixture { source, playing -> losses += source to playing }
        val context = RuntimeEnvironment.getApplication()
        val otherSession = MediaSession(context, "Other player")
        try {
            val otherController = MediaController(context, otherSession.sessionToken)
            shadowOf(otherController).setPackageName("ru.yandex.music")
            withOpenHeadunit(fixture) { ohuController ->
                fixture.hub.onOpenHeadunitProjecting()
                fixture.publishTrack(ohuController, PlaybackState.STATE_PLAYING)
                // Dormant paused background player takes over before OHU disconnect broadcast arrives.
                fixture.publishTrack(otherController, PlaybackState.STATE_PAUSED)
                fixture.hub.onOpenHeadunitDisconnected(settingsRestart = false)
                assertEquals(listOf(BridgeAudioSource.ANDROID_AUTO to true), losses)

                // Actively playing another player transfers ownership away from OHU.
                fixture.hub.onOpenHeadunitProjecting()
                fixture.publishTrack(ohuController, PlaybackState.STATE_PLAYING)
                fixture.publishTrack(otherController, PlaybackState.STATE_PLAYING)
                fixture.hub.onOpenHeadunitDisconnected(settingsRestart = false)
                assertEquals(listOf(BridgeAudioSource.ANDROID_AUTO to true), losses)
            }
        } finally {
            otherSession.release()
        }
    }

    @Test
    fun `transient unknown OneOS source does not clear Open Headunit ownership`() {
        val losses = mutableListOf<Pair<BridgeAudioSource, Boolean>>()
        val fixture = fixture { source, playing -> losses += source to playing }
        withOpenHeadunit(fixture) { controller ->
            fixture.hub.onOpenHeadunitProjecting()
            fixture.publishTrack(controller, PlaybackState.STATE_PLAYING)
            fixture.hub.onSourceChanged(
                MediaCenterConstant.AudioSource.AUDIO_SOURCE_UNKNOWN,
                MediaCenterConstant.AppSource.UNKNOWN,
            )
            fixture.hub.onOpenHeadunitDisconnected(settingsRestart = false)
            assertEquals(listOf(BridgeAudioSource.ANDROID_AUTO to true), losses)
        }
    }

    @Test
    fun `background paused player vanishing before Open Headunit disconnect does not emit false ONLINE loss`() {
        val losses = mutableListOf<Pair<BridgeAudioSource, Boolean>>()
        val fixture = fixture { source, playing -> losses += source to playing }
        val context = RuntimeEnvironment.getApplication()
        val otherSession = MediaSession(context, "Dormant player")
        try {
            val otherController = MediaController(context, otherSession.sessionToken)
            shadowOf(otherController).setPackageName("ru.yandex.music")
            withOpenHeadunit(fixture) { ohuController ->
                fixture.hub.onOpenHeadunitProjecting()
                fixture.publishTrack(ohuController, PlaybackState.STATE_PLAYING)
                fixture.publishTrack(otherController, PlaybackState.STATE_PAUSED)
                fixture.hub.onMediaController(null)
                assertTrue(losses.isEmpty())

                fixture.hub.onOpenHeadunitDisconnected(settingsRestart = false)
                assertEquals(listOf(BridgeAudioSource.ANDROID_AUTO to true), losses)
            }
        } finally {
            otherSession.release()
        }
    }

    @Test
    fun `spontaneous OneOS switch to BT shortly before OHU disconnect preserves autoplay but expired switch does not`() {
        val losses = mutableListOf<Pair<BridgeAudioSource, Boolean>>()
        val fixture = fixture { source, playing -> losses += source to playing }
        withOpenHeadunit(fixture) { controller ->
            fixture.hub.onOpenHeadunitProjecting()
            fixture.publishTrack(controller, PlaybackState.STATE_PLAYING)
            fixture.hub.onSourceChanged(
                MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT,
                MediaCenterConstant.AppSource.UNKNOWN,
            )
            ShadowSystemClock.advanceBy(Duration.ofMillis(200))
            fixture.hub.onOpenHeadunitDisconnected(settingsRestart = false)
            assertEquals(listOf(BridgeAudioSource.ANDROID_AUTO to true), losses)

            fixture.hub.onSourceChanged(
                MediaCenterConstant.AudioSource.AUDIO_SOURCE_ONLINE,
                MediaCenterConstant.AppSource.UNKNOWN,
            )
            fixture.hub.onOpenHeadunitProjecting()
            fixture.publishTrack(controller, PlaybackState.STATE_PLAYING)
            fixture.hub.onSourceChanged(
                MediaCenterConstant.AudioSource.AUDIO_SOURCE_BT,
                MediaCenterConstant.AppSource.UNKNOWN,
            )
            ShadowSystemClock.advanceBy(Duration.ofSeconds(5))
            fixture.hub.onOpenHeadunitDisconnected(settingsRestart = false)
            assertEquals(listOf(BridgeAudioSource.ANDROID_AUTO to true), losses)
        }
    }

    @Test
    fun `Open Headunit fallback disconnect fires when session vanishes without broadcast and allows later session`() {
        val losses = mutableListOf<Pair<BridgeAudioSource, Boolean>>()
        var vanishedCallbacks = 0
        val fixture = fixture(
            onActiveSourceLost = { source, playing -> losses += source to playing },
            onOpenHeadunitSessionVanished = { vanishedCallbacks++ },
        )
        withOpenHeadunit(fixture) { controller ->
            fixture.hub.onOpenHeadunitProjecting()
            fixture.publishTrack(controller, PlaybackState.STATE_PLAYING)
            fixture.hub.onMediaController(null)
            assertEquals(1, vanishedCallbacks)
            assertTrue(losses.isEmpty())

            fixture.hub.onOpenHeadunitDisconnectFallback()
            assertEquals(listOf(BridgeAudioSource.ANDROID_AUTO to true), losses)

            // Even if the next `projecting` broadcast is missed, a session arriving after the guard window is accepted.
            ShadowSystemClock.advanceBy(Duration.ofSeconds(4))
            fixture.publishTrack(controller, PlaybackState.STATE_PLAYING)
            assertEquals(BridgeAudioSource.CPAA.name, fixture.repository.snapshot().audioSource)
            assertEquals("A track", fixture.repository.snapshot().title)
        }
    }

    @Test
    fun `two connected projections do not replace radio and native callbacks cannot overwrite Android Auto`() {
        val f = fixture()
        withOpenHeadunit(f) { controller ->
            val app = MediaCenterConstant.AppSource.UNKNOWN
            val cpaa = MediaCenterConstant.AudioSource.AUDIO_SOURCE_CPAA
            f.hub.onSourceChanged(MediaCenterConstant.AudioSource.AUDIO_SOURCE_RADIO, app)
            f.hub.onCarPlayConnection(true)
            f.hub.onOpenHeadunitProjecting()
            f.hub.onAndroidAutoSession(true)
            f.publishTrack(controller, PlaybackState.STATE_PAUSED)
            val radio = f.repository.snapshot()
            assertEquals("RADIO", radio.audioSource)
            assertTrue(radio.sources.single { it.id == "CARPLAY" }.available)
            assertTrue(radio.sources.single { it.id == "ANDROID_AUTO" }.available)
            f.hub.onSourceChanged(cpaa, app)
            f.publishTrack(controller, PlaybackState.STATE_PLAYING)
            assertEquals("com.autolink.carplay", f.repository.snapshot().ownerPackage)
            f.hub.onSourceChanged(MediaCenterConstant.AudioSource.AUDIO_SOURCE_ONLINE, app)
            f.publishTrack(controller, PlaybackState.STATE_PAUSED)
            val aa = f.repository.snapshot()
            assertEquals("com.geely.headunitrevived", aa.ownerPackage)
            f.hub.onOneOsProgress(cpaa, 500L, 800L)
            f.hub.onOneOsPlayState(cpaa, MediaCenterConstant.PlayState.MUSIC_STATE_PLAY)
            f.hub.onCarPlayNowPlaying(com.autolink.carplay.common.data.iap.NowPlayingInfo().apply {
                mediaItemTitle = "Other track"
            })
            assertEquals(aa, f.repository.snapshot())
        }
    }

    @Test
    fun `unknown OEM projection does not become CarPlay or a waiting OHU session`() {
        val f = fixture()
        withOpenHeadunit(f) { controller ->
            f.hub.onSourceChanged(MediaCenterConstant.AudioSource.AUDIO_SOURCE_CPAA, MediaCenterConstant.AppSource.UNKNOWN)
            f.publishTrack(controller, PlaybackState.STATE_PAUSED)
            assertEquals("", f.repository.snapshot().ownerPackage)
            f.hub.onProjectionDevice(MediaCenterConstant.DeviceState.DEVICE_CPAA_CONNECTED_AA)
            f.hub.onCarPlayConnection(true)
            assertEquals("", f.repository.snapshot().ownerPackage)
        }
    }

    private fun withOpenHeadunit(fixture: Fixture, block: (MediaController) -> Unit) {
        fixture.hub.onBackendConnected(
            MediaCenterConstant.AudioSource.AUDIO_SOURCE_ONLINE,
            MediaCenterConstant.AppSource.UNKNOWN,
            emptyMap(),
        )
        val context = RuntimeEnvironment.getApplication()
        val session = MediaSession(context, "Open Headunit")
        try {
            val controller = MediaController(context, session.sessionToken)
            shadowOf(controller).setPackageName("com.geely.headunitrevived")
            block(controller)
        } finally {
            session.release()
        }
    }

    private fun Fixture.publishTrack(controller: MediaController, state: Int) {
        val track = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, "A track")
            .build()
        val playback = PlaybackState.Builder()
            .setState(state, 0L, if (state == PlaybackState.STATE_PLAYING) 1f else 0f)
            .build()
        hub.onMediaController(controller, track, playback)
    }

    private data class Fixture(
        val repository: MediaStateRepository,
        val hub: MediaStateHub,
    )

    private fun fixture(
        onInterrupted: (String?) -> Unit = {},
        onOpenHeadunitSessionVanished: () -> Unit = {},
        onActiveSourceLost: (BridgeAudioSource, Boolean) -> Unit = { _, _ -> },
    ): Fixture {
        val context = RuntimeEnvironment.getApplication()
        val repository = MediaStateRepository()
        val hub = MediaStateHub(
            context = context,
            repository = repository,
            artworkRepository = ArtworkRepository(
                context,
                CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            ),
            onActiveSourceLost = onActiveSourceLost,
            onOnlineInterrupted = onInterrupted,
            onOpenHeadunitSessionVanished = onOpenHeadunitSessionVanished,
        )
        return Fixture(repository, hub)
    }
}
