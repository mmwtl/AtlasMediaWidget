package com.mmwtl.atlasmediawidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.media.session.PlaybackState;

import java.util.List;

import org.junit.Test;

public final class SystemUiMediaStateTest {
    @Test public void mapsOnlinePlayerSnapshotWithResolvedAppLabel() {
        MediaSnapshot snapshot = snapshot(MediaSource.Id.ONLINE, true,
                "ru.yandex.music", "Яндекс Музыка", "track:1",
                " Группа\nкрови ", " Кино ", "Альбом",
                180_000L, MediaSnapshot.STATE_PLAYING);

        SystemUiMediaState state = SystemUiMediaState.fromSnapshot(
                snapshot, true, pkg -> "Яндекс Музыка", 1_000L);

        assertEquals(1, state.protocolVersion);
        assertTrue(state.active);
        assertTrue(state.playing);
        assertEquals("Группа крови", state.title);
        assertEquals("Кино", state.artist);
        assertEquals("Яндекс Музыка", state.source);
        assertEquals("ru.yandex.music", state.packageName);
        assertEquals(1_000L, state.updatedAt);
    }

    @Test public void mapsPausedOnlinePlayerAsActiveNotPlaying() {
        MediaSnapshot snapshot = snapshot(MediaSource.Id.ONLINE, false,
                "com.aimp.player", "AIMP", "track:2",
                "Intro", "The xx", "",
                127_000L, PlaybackState.STATE_PAUSED);

        SystemUiMediaState state = SystemUiMediaState.fromSnapshot(
                snapshot, true, pkg -> "", 2_000L);

        assertTrue(state.active);
        assertFalse(state.playing);
        assertEquals("Intro", state.title);
        assertEquals("The xx", state.artist);
        assertEquals("AIMP", state.source);
        assertEquals("com.aimp.player", state.packageName);
    }

    @Test public void mapsFmAndAmRadioWithEmptyPackageName() {
        MediaSnapshot fm = snapshot(MediaSource.Id.RADIO, true,
                "com.geely.radio.service", "RADIO", "radio:1:106200:Европа Плюс",
                "Европа Плюс", "106.2 MHz", "",
                -1L, MediaSnapshot.STATE_PLAYING);
        SystemUiMediaState fmState = SystemUiMediaState.fromSnapshot(fm, true, null, 3_000L);
        assertTrue(fmState.active);
        assertTrue(fmState.playing);
        assertEquals("Европа Плюс", fmState.title);
        assertEquals("106.2 MHz", fmState.artist);
        assertEquals("FM", fmState.source);
        assertEquals("", fmState.packageName);

        MediaSnapshot am = snapshot(MediaSource.Id.RADIO, true,
                "com.geely.radio.service", "RADIO", "radio:2:1000:",
                "1000 kHz", "Радио", "",
                -1L, PlaybackState.STATE_PAUSED);
        SystemUiMediaState amState = SystemUiMediaState.fromSnapshot(am, true, null, 3_100L);
        assertTrue(amState.active);
        assertFalse(amState.playing);
        assertEquals("1000 kHz", amState.title);
        assertEquals("Радио", amState.artist);
        assertEquals("AM", amState.source);
        assertEquals("", amState.packageName);

        MediaSnapshot untitledRadio = snapshot(MediaSource.Id.RADIO, true,
                "com.geely.radio.service", "RADIO", "",
                "", "", "",
                -1L, MediaSnapshot.STATE_PLAYING);
        SystemUiMediaState untitledState = SystemUiMediaState.fromSnapshot(
                untitledRadio, true, null, 3_200L);
        assertTrue(untitledState.active);
        assertEquals("Радио", untitledState.title);
        assertEquals("FM", untitledState.source);
        assertEquals("", untitledState.packageName);
    }

    @Test public void mapsNativeBtAndUsbWithoutServicePackageNames() {
        MediaSnapshot bt = snapshot(MediaSource.Id.BT, true,
                "com.android.bluetooth", "BT", "bt:1",
                "Bohemian Rhapsody", "Queen", "",
                354_000L, MediaSnapshot.STATE_PLAYING);
        SystemUiMediaState btState = SystemUiMediaState.fromSnapshot(bt, true, null, 4_000L);
        assertTrue(btState.active);
        assertTrue(btState.playing);
        assertEquals("Bohemian Rhapsody", btState.title);
        assertEquals("Queen", btState.artist);
        assertEquals("Bluetooth", btState.source);
        assertEquals("", btState.packageName);

        MediaSnapshot usb = snapshot(MediaSource.Id.USB, true,
                "com.geely.usbservice", "USB", "usb:1",
                "Track 01", "", "Road Trip",
                200_000L, MediaSnapshot.STATE_PLAYING);
        SystemUiMediaState usbState = SystemUiMediaState.fromSnapshot(usb, true, null, 4_100L);
        assertTrue(usbState.active);
        assertEquals("Track 01", usbState.title);
        assertEquals("Road Trip", usbState.artist);
        assertEquals("USB", usbState.source);
        assertEquals("", usbState.packageName);
    }

    @Test public void distinguishesNativeCarPlayFromOpenHeadunitPackage() {
        MediaSnapshot carPlay = snapshot(MediaSource.Id.CPAA, true,
                "com.autolink.carplay", "CPAA", "cp:1",
                "Song", "Artist", "",
                120_000L, MediaSnapshot.STATE_PLAYING);
        SystemUiMediaState carPlayState = SystemUiMediaState.fromSnapshot(
                carPlay, true, null, 5_000L);
        assertTrue(carPlayState.active);
        assertEquals("CarPlay / Android Auto", carPlayState.source);
        assertEquals("", carPlayState.packageName);

        MediaSnapshot openHeadunit = snapshot(MediaSource.Id.CPAA, false,
                "com.geely.headunitrevived", "Open Headunit", "aa:1",
                "Song", "Artist", "",
                120_000L, MediaSnapshot.STATE_PLAYING);
        SystemUiMediaState ohuState = SystemUiMediaState.fromSnapshot(
                openHeadunit, true, pkg -> "Open Headunit", 5_100L);
        assertTrue(ohuState.active);
        assertEquals("Open Headunit", ohuState.source);
        assertEquals("com.geely.headunitrevived", ohuState.packageName);
    }

    @Test public void mapsDisconnectedOrEmptyStateToInactive() {
        MediaSnapshot playing = snapshot(MediaSource.Id.ONLINE, true,
                "ru.yandex.music", "Яндекс Музыка", "1",
                "Song", "Artist", "",
                180_000L, MediaSnapshot.STATE_PLAYING);

        SystemUiMediaState disconnected = SystemUiMediaState.fromSnapshot(playing, false, null, 10L);
        assertInactive(disconnected, 10L);

        SystemUiMediaState missing = SystemUiMediaState.fromSnapshot(null, true, null, 11L);
        assertInactive(missing, 11L);

        MediaSnapshot empty = snapshot(MediaSource.Id.ONLINE, true,
                "", "", "",
                "", "", "",
                -1L, PlaybackState.STATE_NONE);
        assertInactive(SystemUiMediaState.fromSnapshot(empty, true, null, 12L), 12L);

        MediaSnapshot radioBackendDown = snapshot(MediaSource.Id.RADIO, false,
                "com.geely.radio.service", "RADIO", "",
                "", "", "",
                -1L, PlaybackState.STATE_PLAYING);
        assertInactive(SystemUiMediaState.fromSnapshot(radioBackendDown, true, null, 13L), 13L);

        MediaSnapshot btBackendDown = snapshot(MediaSource.Id.BT, false,
                "com.android.bluetooth", "BT", "bt:1",
                "Stale", "Artist", "",
                100_000L, PlaybackState.STATE_PAUSED);
        assertInactive(SystemUiMediaState.fromSnapshot(btBackendDown, true, null, 14L), 14L);
    }

    @Test public void deduplicationIgnoresUpdatedAtAndDetectsContentChanges() {
        SystemUiMediaState base = new SystemUiMediaState(
                true, true, "Song", "Artist", "AIMP", "com.aimp.player", 1_000L);
        SystemUiMediaState sameLater = new SystemUiMediaState(
                true, true, "Song", "Artist", "AIMP", "com.aimp.player", 9_999L);

        assertTrue(base.sameContent(sameLater));
        assertFalse(base.sameContent(null));
        assertFalse(base.sameContent(SystemUiMediaState.inactive(2_000L)));
        assertFalse(base.sameContent(new SystemUiMediaState(
                true, false, "Song", "Artist", "AIMP", "com.aimp.player", 1_000L)));
        assertFalse(base.sameContent(new SystemUiMediaState(
                true, true, "Other", "Artist", "AIMP", "com.aimp.player", 1_000L)));
        assertFalse(base.sameContent(new SystemUiMediaState(
                true, true, "Song", "Other", "AIMP", "com.aimp.player", 1_000L)));
        assertFalse(base.sameContent(new SystemUiMediaState(
                true, true, "Song", "Artist", "FM", "com.aimp.player", 1_000L)));
        assertFalse(base.sameContent(new SystemUiMediaState(
                true, true, "Song", "Artist", "AIMP", "ru.yandex.music", 1_000L)));
    }

    @Test public void columnValuesMatchProviderContract() {
        SystemUiMediaState active = new SystemUiMediaState(
                true, false, "Song", "Artist", "FM", "", 42_000L);

        assertEquals(1, active.columnValue(SystemUiMediaState.KEY_PROTOCOL_VERSION));
        assertEquals(1, active.columnValue(SystemUiMediaState.KEY_ACTIVE));
        assertEquals(0, active.columnValue(SystemUiMediaState.KEY_PLAYING));
        assertEquals("Song", active.columnValue(SystemUiMediaState.KEY_TITLE));
        assertEquals("Artist", active.columnValue(SystemUiMediaState.KEY_ARTIST));
        assertEquals("FM", active.columnValue(SystemUiMediaState.KEY_SOURCE));
        assertEquals("", active.columnValue(SystemUiMediaState.KEY_PACKAGE_NAME));
        assertEquals(42_000L, active.columnValue(SystemUiMediaState.KEY_UPDATED_AT));
        assertNull(active.columnValue("unknown"));

        SystemUiMediaState inactive = SystemUiMediaState.inactive(99L);
        assertEquals(0, inactive.columnValue(SystemUiMediaState.KEY_ACTIVE));
        assertEquals(0, inactive.columnValue(SystemUiMediaState.KEY_PLAYING));
    }

    private static void assertInactive(SystemUiMediaState state, long expectedUpdatedAt) {
        assertEquals(1, state.protocolVersion);
        assertFalse(state.active);
        assertFalse(state.playing);
        assertEquals("", state.title);
        assertEquals("", state.artist);
        assertEquals("", state.source);
        assertEquals("", state.packageName);
        assertEquals(expectedUpdatedAt, state.updatedAt);
    }

    private static MediaSnapshot snapshot(MediaSource.Id source, boolean backendConnected,
            String ownerPackage, String ownerApp, String mediaId,
            String title, String artist, String album,
            long duration, int playbackState) {
        return new MediaSnapshot(MediaBridgeContract.VERSION, 1, 1, backendConnected, 0, "",
                source, "", List.of(), ownerPackage, ownerApp, mediaId, title, artist, album,
                duration, -1L, 0L, playbackState == MediaSnapshot.STATE_PLAYING ? 1f : 0f,
                playbackState, 0, "", 0, MediaBridgeContract.CAP_PLAY, "", 0);
    }
}
