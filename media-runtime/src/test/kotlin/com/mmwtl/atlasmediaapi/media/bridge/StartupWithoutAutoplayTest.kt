package com.mmwtl.atlasmediaapi.media.bridge

import android.content.Context
import android.media.AudioManager
import com.geely.lib.oneosapi.mediacenter.constant.MediaCenterConstant.AppSource
import kotlinx.coroutines.Job
import kotlinx.coroutines.withTimeout
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.ResultReceiver
import android.os.Binder
import android.os.IBinder
import com.geely.lib.oneosapi.OneOSApiManager
import com.geely.lib.oneosapi.mediacenter.IMediaCenter
import com.geely.lib.oneosapi.mediacenter.IMusicManager
import com.geely.lib.oneosapi.mediacenter.constant.MediaCenterConstant.PlayState
import com.geely.lib.oneosapi.mediacenter.IRadioManager
import com.geely.lib.oneosapi.mediacenter.MediaCenterManager
import com.geely.lib.oneosapi.mediacenter.constant.MediaCenterConstant.AudioSource
import com.mmwtl.atlasmediaapi.media.session.MediaSessionObserver
import com.mmwtl.atlasmediaapi.settings.AtlasPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.robolectric.Shadows.shadowOf
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment


@RunWith(RobolectricTestRunner::class)
class StartupWithoutAutoplayTest {
    private val calls = mutableListOf<String>()
    private var source = AudioSource.AUDIO_SOURCE_BT
    private var musicState = PlayState.MUSIC_STATE_PAUSE
    private var switchDuringRead = false
    private var fakeStatus = 0

    @Before
    fun connectFakeMediaCenter() = setMediaCenter(MediaCenterManager(context(), FakeMediaCenter().asBinder()))

    @After
    fun disconnectFakeMediaCenter() = setMediaCenter(null)

    @Test
    fun `radio selected without autoplay is paused explicitly`() = runBlocking {
        assertTrue(host().setDefaultSource(BridgeAudioSource.RADIO, autoplay = false))
        assertEquals(listOf("request RADIO", "pause"), calls)
    }

    @Test
    fun `radio already selected is not requested again`() = runBlocking {
        source = AudioSource.AUDIO_SOURCE_RADIO

        assertTrue(host().setDefaultSource(BridgeAudioSource.RADIO, autoplay = false))
        assertEquals(listOf("pause"), calls)
    }

    @Test
    fun `radio that already plays is left playing`() = runBlocking {
        source = AudioSource.AUDIO_SOURCE_RADIO
        fakeStatus = RADIO_STATUS_PLAYING

        assertTrue(host().setDefaultSource(BridgeAudioSource.RADIO, autoplay = false))
        assertEquals(emptyList<String>(), calls)
    }

    @Test
    fun `autoplay still starts the radio and sends no pause`() = runBlocking {
        assertTrue(host().setDefaultSource(BridgeAudioSource.RADIO, autoplay = true))
        assertTrue("play" in calls)
        assertTrue("pause" !in calls)
    }

    @Test
    fun `idle Bluetooth is paused once and playing USB is untouched`() = runBlocking {
        val host = host()
        assertTrue(host.setDefaultSource(BridgeAudioSource.BT, autoplay = false))
        assertEquals(listOf("pause BT"), calls)
        musicState = PlayState.MUSIC_STATE_PLAY
        assertTrue(host.setDefaultSource(BridgeAudioSource.USB, autoplay = false))
        assertEquals(listOf("pause BT", "request USB"), calls)
    }

    @Test
    fun `USB pause is skipped when source changes during state read`() = runBlocking {
        source = AudioSource.AUDIO_SOURCE_USB
        switchDuringRead = true
        assertTrue(host().setDefaultSource(BridgeAudioSource.USB, autoplay = false))
        assertEquals(AudioSource.AUDIO_SOURCE_BT, source)
        assertTrue(calls.isEmpty())
    }

    @Test
    fun `idle USB receives one pause`() = runBlocking {
        assertTrue(host().setDefaultSource(BridgeAudioSource.USB, autoplay = false))
        assertEquals(listOf("request USB", "pause USB"), calls)
    }

    @Test
    fun `failed online start leaves even a matching idle session alone`() = runBlocking {
        checkOnline(PlaybackState.STATE_PAUSED, launched = false, expectPause = false)
    }

    @Test
    fun `online pauses only the configured idle session`() = runBlocking {
        checkOnline(PlaybackState.STATE_PAUSED, launched = true, expectPause = true)
    }

    @Test
    fun `online does not interrupt buffering`() = runBlocking {
        checkOnline(PlaybackState.STATE_BUFFERING, launched = true, expectPause = false)
    }

    @Test
    fun `online waits for a late session without sending a generic pause`() = runBlocking {
        checkOnline(PlaybackState.STATE_PAUSED, launched = true, expectPause = true, late = true)
    }

    @Test
    fun `online without a configured package sends no pause`() = runBlocking {
        source = AudioSource.AUDIO_SOURCE_ONLINE
        AtlasPreferences(context()).defaultMediaPackage = ""
        assertTrue(host().setDefaultSource(BridgeAudioSource.ONLINE, autoplay = false))
        assertTrue(calls.isEmpty())
    }

    private suspend fun checkOnline(
        state: Int,
        launched: Boolean,
        expectPause: Boolean,
        late: Boolean = false,
    ) = coroutineScope {
        source = AudioSource.AUDIO_SOURCE_ONLINE
        val pkg = "com.example.player"
        AtlasPreferences(context()).defaultMediaPackage = pkg
        val session = MediaSession(context(), "startup")
        try {
            val controller = MediaController(context(), session.sessionToken)
            shadowOf(controller).setPackageName(pkg)
            shadowOf(controller).setPlaybackState(PlaybackState.Builder().setState(state, 0, 0f).build())
            val host = host { launched }
            @Suppress("UNCHECKED_CAST")
            val active = MediaSessionObserver::class.java.getDeclaredField("activeControllers")
                .apply { isAccessible = true }.get(observer) as MutableList<MediaController>
            if (late) {
                launch {
                    delay(650)
                    active += controller
                }
            } else {
                active += controller
            }
            assertEquals(launched, host.setDefaultSource(BridgeAudioSource.ONLINE, autoplay = false))
            assertEquals(expectPause, shadowOf(controller.transportControls).lastPerformedAction == PlaybackState.ACTION_PAUSE)
            assertTrue(calls.isEmpty())
        } finally {
            session.release()
        }
    }

    @Test
    fun `call ending on idle Bluetooth restores the already playing Online player without Play`() = runBlocking {
        val audio = context().getSystemService(AudioManager::class.java)
        val session = MediaSession(context(), "resumed")
        val job = SupervisorJob()
        try {
            val coordinator = MediaBackendCoordinator(context(), scope = CoroutineScope(job + Dispatchers.Unconfined))
            // Use the fake MediaCenter above without starting the real vendor connection.
            MediaBackendCoordinator::class.java.getDeclaredField("isBackendStarted")
                .apply { isAccessible = true }.setBoolean(coordinator, true)
            val player = MediaController(context(), session.sessionToken)
            shadowOf(player).setPackageName("com.example.player")
            shadowOf(player).setPlaybackState(PlaybackState.Builder().setState(PlaybackState.STATE_PLAYING, 0, 1f).build())
            @Suppress("UNCHECKED_CAST")
            val active = MediaSessionObserver::class.java.getDeclaredField("activeControllers")
                .apply { isAccessible = true }.get(coordinator.sessionObserver) as MutableList<MediaController>
            active += player
            coordinator.stateRepository.update {
                it.copy(backendConnected = true, audioSource = "ONLINE", ownerPackage = player.packageName,
                    playbackState = PlaybackState.STATE_PLAYING)
            }
            audio.mode = AudioManager.MODE_IN_CALL
            coordinator.stateHub.onSourceChanged(AudioSource.AUDIO_SOURCE_BT, AppSource.UNKNOWN)
            val recovery = MediaBackendCoordinator::class.java.getDeclaredField("callRecoveryJob")
                .apply { isAccessible = true }.get(coordinator) as Job
            delay(500)
            assertTrue(calls.isEmpty())
            audio.mode = AudioManager.MODE_NORMAL
            withTimeout(8000) { recovery.join() }
            assertEquals(listOf("request ONLINE"), calls)
            assertEquals("ONLINE", coordinator.stateHub.selectedSourceName())
            assertTrue(shadowOf(player.transportControls).lastPerformedAction != PlaybackState.ACTION_PLAY)
        } finally {
            job.cancel()
            audio.mode = AudioManager.MODE_NORMAL
            session.release()
        }
    }

    private inner class FakeMusic : IMusicManager.Default() {
        private val binder = Binder()
        override fun asBinder(): IBinder = binder
        override fun getCurrentPlayState(source: Int): Int {
            if (switchDuringRead) this@StartupWithoutAutoplayTest.source = AudioSource.AUDIO_SOURCE_BT
            return musicState.ordinal
        }
        override fun pause(source: Int) {
            calls += "pause ${AudioSource.values()[source].name.removePrefix("AUDIO_SOURCE_")}"
        }
        override fun sendCommand(source: Int, app: Int, command: String, args: Bundle?, cb: ResultReceiver?) {
            calls += command
        }
    }

    private inner class FakeRadio : IRadioManager.Default() {
        private val binder = Binder()
        override fun asBinder(): IBinder = binder
        override fun getRadioStatus(): Int = fakeStatus
        override fun play(): Boolean {
            calls += "play"
            fakeStatus = RADIO_STATUS_PLAYING
            return true
        }

        override fun pause(): Boolean {
            calls += "pause"
            fakeStatus = 0
            return true
        }
    }

    private inner class FakeMediaCenter : IMediaCenter.Default() {
        private val binder = Binder().also {
            it.attachInterface(this, "com.geely.lib.oneosapi.mediacenter.IMediaCenter")
        }
        private val radio = FakeRadio()
        private val music = FakeMusic()
        override fun getMusicManager(): IMusicManager = music
        override fun asBinder(): IBinder = binder
        override fun getRadioManager(): IRadioManager = radio
        override fun getCurrentAudioSource(): Int = source.ordinal
        override fun getFocusedAudioSource(): Int = source.ordinal
        override fun requestAudioSource(audioSource: Int, appSource: Int) {
            source = AudioSource.values()[audioSource]
            calls += "request ${source.name.removePrefix("AUDIO_SOURCE_")}"
        }
    }

    private fun context(): Context = RuntimeEnvironment.getApplication()

    private fun setMediaCenter(manager: MediaCenterManager?) {
        OneOSApiManager::class.java.getDeclaredField("mMediaCenterManager")
            .apply { isAccessible = true }
            .set(OneOSApiManager.getInstance(context()), manager)
    }

    private lateinit var observer: MediaSessionObserver

    private fun host(launch: ((String) -> Boolean)? = null): AndroidMediaCommandHost {
        val hub = MediaStateHub(
            context = context(),
            repository = MediaStateRepository(),
            artworkRepository = ArtworkRepository(
                context(),
                CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            ),
        )
        observer = MediaSessionObserver(context(), hub)
        return AndroidMediaCommandHost(
            context = context(),
            apiManager = OneOSApiManager.getInstance(context()),
            sessionObserver = observer,
            launchPackage = launch,
            preferences = AtlasPreferences(context()),
            radioCatalogRepository = RadioCatalogRepository(context()),
            stateHub = hub,
        )
    }
}
