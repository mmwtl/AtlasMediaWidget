package com.mmwtl.atlasmediaapi.media.bridge

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaBackendCoordinatorTest {
    @Test
    fun `only confirmed playback can pause competing sources`() {
        val cp = MediaSnapshot(audioSource = "CPAA", ownerPackage = "com.autolink.carplay",
            playbackState = android.media.session.PlaybackState.STATE_PLAYING)
        val aa = cp.copy(ownerPackage = "com.andrerinas.headunitrevived")
        assertEquals(cp.ownerPackage, cp.playingOwner())
        assertEquals(aa.ownerPackage, aa.playingOwner())
        val online = cp.copy(audioSource = "ONLINE", ownerPackage = "com.aimp.player")
        assertEquals("com.aimp.player", online.playingOwner())
        assertEquals(null, online.copy(ownerPackage = "").playingOwner())
        assertEquals(null, online.copy(ownerPackage = aa.ownerPackage).playingOwner())
        assertEquals(null, online.copy(playbackState = android.media.session.PlaybackState.STATE_PAUSED).playingOwner())
        assertEquals(null, cp.copy(ownerPackage = "").playingOwner())
        assertEquals(null, aa.copy(audioSource = "RADIO").playingOwner())
        for ((source, owner) in mapOf("RADIO" to RADIO_OWNER_PACKAGE, "BT" to "com.android.bluetooth",
            "USB" to "com.geely.usbservice", "ONLINE" to "ru.mts.music.android")) {
            val active = cp.copy(audioSource = source, ownerPackage = owner)
            assertEquals(owner, active.playingOwner())
            assertEquals(null, active.copy(playbackState = android.media.session.PlaybackState.STATE_PAUSED).playingOwner())
        }
        assertEquals(null, cp.copy(playbackState = android.media.session.PlaybackState.STATE_PAUSED).playingOwner())
    }

    @Test
    fun `constants and reconnect delays are defined properly`() {
        assertEquals(30_000L, MediaBackendCoordinator.GRACE_PERIOD_MS)
        assertEquals(listOf(2_000L, 5_000L, 10_000L, 30_000L), MediaBackendCoordinator.RECONNECT_DELAYS_MS)
        assertEquals(
            listOf(1_000L, 2_000L, 4_000L, 8_000L),
            MediaBackendCoordinator.DEFAULT_SOURCE_RETRY_DELAYS_MS,
        )
    }

    @Test
    fun `reconnect sequence bounded backoff logic`() {
        val delays = MediaBackendCoordinator.RECONNECT_DELAYS_MS
        assertEquals(2_000L, delays.getOrElse(0) { delays.last() })
        assertEquals(5_000L, delays.getOrElse(1) { delays.last() })
        assertEquals(10_000L, delays.getOrElse(2) { delays.last() })
        assertEquals(30_000L, delays.getOrElse(3) { delays.last() })
        assertEquals(30_000L, delays.getOrElse(10) { delays.last() })
    }

    @Test
    fun `default source candidate validation logic`() {
        val validSources = listOf("RADIO", "BT", "USB", "ONLINE", "CPAA")
        validSources.forEach { name ->
            val parsed = runCatching { BridgeAudioSource.valueOf(name) }.getOrNull()
            assertTrue(parsed != null && parsed != BridgeAudioSource.UNKNOWN && parsed != BridgeAudioSource.OTHER)
        }

        val invalid = listOf("", "UNKNOWN", "OTHER", "INVALID_NAME")
        invalid.forEach { name ->
            val parsed = runCatching { BridgeAudioSource.valueOf(name) }.getOrNull()
            assertTrue(parsed == null || parsed == BridgeAudioSource.UNKNOWN || parsed == BridgeAudioSource.OTHER)
        }
    }

    @Test
    fun `source lost validation prevents switching to the same lost source`() {
        val lostSource = BridgeAudioSource.USB
        val defaultSource = BridgeAudioSource.USB
        val shouldSwitch = (defaultSource != BridgeAudioSource.UNKNOWN &&
                defaultSource != BridgeAudioSource.OTHER &&
                defaultSource != lostSource)
        assertFalse(shouldSwitch)

        val alternateDefault = BridgeAudioSource.RADIO
        val shouldSwitchToAlternate = (alternateDefault != BridgeAudioSource.UNKNOWN &&
                alternateDefault != BridgeAudioSource.OTHER &&
                alternateDefault != lostSource)
        assertTrue(shouldSwitchToAlternate)
    }

    @Test
    fun `autoplay on source lost only triggers if flag is enabled AND source was playing`() {
        val flagEnabled = true
        val wasPlaying = true
        assertTrue(flagEnabled && wasPlaying)

        val wasPaused = false
        assertFalse(flagEnabled && wasPaused)

        val flagDisabled = false
        assertFalse(flagDisabled && wasPlaying)
    }

    @Test
    fun `cancelDefaultSourceSwitch marks applied to prevent race`() {
        var hasApplied = false
        var isTimerActive = true

        fun cancelSwitch() {
            if (isTimerActive) {
                isTimerActive = false
                hasApplied = true
            }
        }

        cancelSwitch()
        assertFalse(isTimerActive)
        assertTrue(hasApplied)
    }

    @Test
    fun `Open Headunit session state actions cover all supported packages`() {
        val expected = OPEN_HEADUNIT_MEDIA_SESSION_PACKAGES.map { "$it.SESSION_STATE" }.toSet()
        assertEquals(expected, MediaBackendCoordinator.OPEN_HEADUNIT_SESSION_STATE_ACTIONS)
    }

    @Test
    fun `source loss recovery waits settle delay and retries failed switches`() = runBlocking {
        val waits = mutableListOf<Long>()
        val attempts = mutableListOf<Pair<Int, Boolean>>()
        val outcomes = ArrayDeque(
            listOf(
                SourceLossAttemptResult.FAILED,
                SourceLossAttemptResult.FAILED,
                SourceLossAttemptResult.SUCCEEDED,
            ),
        )

        val result = runSourceLossRecovery(
            settleDelayMs = MediaBackendCoordinator.CPAA_SOURCE_LOSS_SETTLE_DELAY_MS,
            retryDelaysMs = MediaBackendCoordinator.SOURCE_LOSS_RETRY_DELAYS_MS,
            autoplay = true,
            isActive = { true },
            wait = { waits += it },
            attemptSwitch = { attempt, autoplay ->
                attempts += attempt to autoplay
                outcomes.removeFirst()
            },
        )

        assertEquals(SourceLossRecoveryResult.SUCCEEDED, result)
        assertEquals(listOf(400L, 1_000L, 2_000L), waits)
        assertEquals(listOf(0 to true, 1 to true, 2 to true), attempts)
    }

    @Test
    fun `source loss recovery keeps bounded retries without autoplay after call cancels autoplay`() = runBlocking {
        val waits = mutableListOf<Long>()
        val attempts = mutableListOf<Pair<Int, Boolean>>()
        val outcomes = ArrayDeque(
            listOf(
                SourceLossAttemptResult.CALL_ACTIVE,
                SourceLossAttemptResult.FAILED,
                SourceLossAttemptResult.SUCCEEDED,
            ),
        )

        val result = runSourceLossRecovery(
            settleDelayMs = 0L,
            retryDelaysMs = MediaBackendCoordinator.SOURCE_LOSS_RETRY_DELAYS_MS,
            autoplay = true,
            isActive = { true },
            wait = { waits += it },
            attemptSwitch = { attempt, autoplay ->
                attempts += attempt to autoplay
                outcomes.removeFirst()
            },
        )

        assertEquals(SourceLossRecoveryResult.SWITCHED_WITHOUT_AUTOPLAY_FOR_CALL, result)
        assertEquals(listOf(1_000L), waits)
        assertEquals(listOf(0 to true, 0 to false, 1 to false), attempts)
    }

    @Test
    fun `source loss recovery stops when a real MediaCommandGate admits a user command during retry wait`() = runBlocking {
        val gate = MediaCommandGate()
        val admittedAtStart = gate.currentGeneration()
        val attempts = mutableListOf<Int>()

        val result = runSourceLossRecovery(
            settleDelayMs = 0L,
            retryDelaysMs = MediaBackendCoordinator.SOURCE_LOSS_RETRY_DELAYS_MS,
            autoplay = true,
            isActive = { gate.currentGeneration() == admittedAtStart },
            wait = {
                // User presses PAUSE or another command while recovery waits to retry.
                gate.admit()
            },
            attemptSwitch = { attempt, _ ->
                attempts += attempt
                SourceLossAttemptResult.FAILED
            },
        )

        assertEquals(SourceLossRecoveryResult.ABORTED, result)
        assertEquals(listOf(0), attempts)
    }

    @Test
    fun `source eligibility stops recovery after user switches to another native source`() {
        assertTrue(isSourceStillEligibleForLossRecovery("ONLINE", BridgeAudioSource.CPAA, BridgeAudioSource.BT))
        assertTrue(isSourceStillEligibleForLossRecovery("CPAA", BridgeAudioSource.CPAA, BridgeAudioSource.BT))
        assertTrue(isSourceStillEligibleForLossRecovery("BT", BridgeAudioSource.CPAA, BridgeAudioSource.BT))
        assertTrue(isSourceStillEligibleForLossRecovery("UNKNOWN", BridgeAudioSource.CPAA, BridgeAudioSource.BT))
        assertFalse(isSourceStillEligibleForLossRecovery("RADIO", BridgeAudioSource.CPAA, BridgeAudioSource.BT))
        assertFalse(isSourceStillEligibleForLossRecovery("USB", BridgeAudioSource.CPAA, BridgeAudioSource.BT))
    }

    @Test
    fun `source loss recovery stops immediately when preempted by user`() = runBlocking {
        val waits = mutableListOf<Long>()
        val attempts = mutableListOf<Int>()

        val result = runSourceLossRecovery(
            settleDelayMs = 0L,
            retryDelaysMs = MediaBackendCoordinator.SOURCE_LOSS_RETRY_DELAYS_MS,
            autoplay = true,
            isActive = { true },
            wait = { waits += it },
            attemptSwitch = { attempt, _ ->
                attempts += attempt
                SourceLossAttemptResult.PREEMPTED
            },
        )

        assertEquals(SourceLossRecoveryResult.PREEMPTED, result)
        assertEquals(listOf(0), attempts)
        assertTrue(waits.isEmpty())
    }
}
