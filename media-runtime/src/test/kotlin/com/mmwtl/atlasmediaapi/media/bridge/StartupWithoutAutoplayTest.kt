package com.mmwtl.atlasmediaapi.media.bridge

import android.content.Context
import android.os.Binder
import android.os.IBinder
import com.geely.lib.oneosapi.OneOSApiManager
import com.geely.lib.oneosapi.mediacenter.IMediaCenter
import com.geely.lib.oneosapi.mediacenter.IRadioManager
import com.geely.lib.oneosapi.mediacenter.MediaCenterManager
import com.geely.lib.oneosapi.mediacenter.constant.MediaCenterConstant.AudioSource
import com.mmwtl.atlasmediaapi.media.session.MediaSessionObserver
import com.mmwtl.atlasmediaapi.settings.AtlasPreferences
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment

/** Startup with the radio as the default source must leave it explicitly paused. */
@RunWith(RobolectricTestRunner::class)
class StartupWithoutAutoplayTest {
    private val calls = mutableListOf<String>()
    private var source = AudioSource.AUDIO_SOURCE_BT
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

    private fun host(): AndroidMediaCommandHost {
        val hub = MediaStateHub(
            context = context(),
            repository = MediaStateRepository(),
            artworkRepository = ArtworkRepository(
                context(),
                CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
            ),
        )
        return AndroidMediaCommandHost(
            context = context(),
            apiManager = OneOSApiManager.getInstance(context()),
            sessionObserver = MediaSessionObserver(context(), hub),
            preferences = AtlasPreferences(context()),
            radioCatalogRepository = RadioCatalogRepository(context()),
            stateHub = hub,
        )
    }
}
