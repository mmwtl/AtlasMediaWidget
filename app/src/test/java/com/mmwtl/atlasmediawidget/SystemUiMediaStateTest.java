package com.mmwtl.atlasmediawidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.media.session.PlaybackState;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.List;
import java.util.Map;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public final class SystemUiMediaStateTest {
    @Test public void mapsOnlinePlayerSnapshotWithProgressSeekAndArtwork() {
        MediaSnapshot snapshot = snapshot(MediaSource.Id.ONLINE, true,
                "ru.yandex.music", "Яндекс Музыка", "track:1",
                " Группа\nкрови ", " Кино ", "Альбом",
                180_000L, 42_500L, 900_000L, MediaSnapshot.STATE_PLAYING,
                MediaBridgeContract.CAP_PLAY | MediaBridgeContract.CAP_SEEK,
                "content://com.mmwtl.atlasmediawidget.fileprovider/media_artwork/cover1.jpg", 3L);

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
        assertEquals(180_000L, state.durationMs);
        assertEquals(42_500L, state.positionMs);
        assertEquals(900_000L, state.positionElapsedMs);
        assertTrue(state.canSeek);
        assertTrue(state.artworkUri.startsWith("content://com.mmwtl.atlasmediawidget.media/artwork/3_"));
        assertTrue(SystemUiMediaState.isValidArtworkToken(
                SystemUiMediaState.artworkTokenFromUri(state.artworkUri)));
    }

    @Test public void mapsPausedOnlinePlayerAsActiveNotPlaying() {
        MediaSnapshot snapshot = snapshot(MediaSource.Id.ONLINE, false,
                "com.aimp.player", "AIMP", "track:2",
                "Intro", "The xx", "",
                127_000L, 15_000L, 50_000L, PlaybackState.STATE_PAUSED,
                MediaBridgeContract.CAP_PLAY, "", 0L);

        SystemUiMediaState state = SystemUiMediaState.fromSnapshot(
                snapshot, true, pkg -> "", 2_000L);

        assertTrue(state.active);
        assertFalse(state.playing);
        assertEquals("Intro", state.title);
        assertEquals("The xx", state.artist);
        assertEquals("AIMP", state.source);
        assertEquals("com.aimp.player", state.packageName);
        assertEquals(127_000L, state.durationMs);
        assertEquals(15_000L, state.positionMs);
        assertEquals(50_000L, state.positionElapsedMs);
        assertFalse(state.canSeek);
        assertEquals("", state.artworkUri);
    }

    @Test public void normalizesUnknownDurationPositionAndCanSeek() {
        // Live stream with CAP_SEEK advertised by player but unknown duration -> canSeek is false.
        MediaSnapshot liveStream = snapshot(MediaSource.Id.ONLINE, true,
                "ru.yandex.music", "Яндекс Музыка", "live:1",
                "Live Radio", "Stream", "",
                0L, 12_000L, 500_000L, MediaSnapshot.STATE_PLAYING,
                MediaBridgeContract.CAP_PLAY | MediaBridgeContract.CAP_SEEK, "", 0L);
        SystemUiMediaState liveState = SystemUiMediaState.fromSnapshot(liveStream, true, null, 100L);
        assertEquals(-1L, liveState.durationMs);
        assertEquals(12_000L, liveState.positionMs);
        assertEquals(500_000L, liveState.positionElapsedMs);
        assertFalse(liveState.canSeek);

        // Position exceeding duration is clamped to duration.
        MediaSnapshot clamped = snapshot(MediaSource.Id.ONLINE, true,
                "com.aimp.player", "AIMP", "track:3",
                "Short", "Artist", "",
                60_000L, 90_000L, 500_000L, MediaSnapshot.STATE_PLAYING,
                MediaBridgeContract.CAP_PLAY | MediaBridgeContract.CAP_SEEK, "", 0L);
        SystemUiMediaState clampedState = SystemUiMediaState.fromSnapshot(clamped, true, null, 101L);
        assertEquals(60_000L, clampedState.durationMs);
        assertEquals(60_000L, clampedState.positionMs);
        assertTrue(clampedState.canSeek);

        // Unknown position forces positionElapsedMs to 0.
        MediaSnapshot noPosition = snapshot(MediaSource.Id.BT, true,
                "com.android.bluetooth", "BT", "bt:2",
                "Track", "Artist", "",
                200_000L, -1L, 500_000L, MediaSnapshot.STATE_PLAYING,
                MediaBridgeContract.CAP_PLAY, "", 0L);
        SystemUiMediaState noPositionState = SystemUiMediaState.fromSnapshot(noPosition, true, null, 102L);
        assertEquals(200_000L, noPositionState.durationMs);
        assertEquals(-1L, noPositionState.positionMs);
        assertEquals(0L, noPositionState.positionElapsedMs);
        assertFalse(noPositionState.canSeek);
    }

    @Test public void mapsFmAndAmRadioWithEmptyPackageNameAndNoSeek() {
        MediaSnapshot fm = snapshot(MediaSource.Id.RADIO, true,
                "com.geely.radio.service", "RADIO", "radio:1:106200:Европа Плюс",
                "Европа Плюс", "106.2 MHz", "",
                -1L, -1L, 0L, MediaSnapshot.STATE_PLAYING,
                MediaBridgeContract.CAP_PLAY,
                "content://com.mmwtl.atlasmediawidget.fileprovider/radio_station_covers/builtin_1.webp", 2L);
        SystemUiMediaState fmState = SystemUiMediaState.fromSnapshot(fm, true, null, 3_000L);
        assertTrue(fmState.active);
        assertTrue(fmState.playing);
        assertEquals("Европа Плюс", fmState.title);
        assertEquals("106.2 MHz", fmState.artist);
        assertEquals("FM", fmState.source);
        assertEquals("", fmState.packageName);
        assertEquals(-1L, fmState.durationMs);
        assertEquals(-1L, fmState.positionMs);
        assertEquals(0L, fmState.positionElapsedMs);
        assertFalse(fmState.canSeek);
        assertTrue(fmState.artworkUri.startsWith("content://com.mmwtl.atlasmediawidget.media/artwork/2_"));

        MediaSnapshot am = snapshot(MediaSource.Id.RADIO, true,
                "com.geely.radio.service", "RADIO", "radio:2:1000:",
                "1000 kHz", "Радио", "",
                -1L, -1L, 0L, PlaybackState.STATE_PAUSED, MediaBridgeContract.CAP_PLAY, "", 0L);
        SystemUiMediaState amState = SystemUiMediaState.fromSnapshot(am, true, null, 3_100L);
        assertTrue(amState.active);
        assertFalse(amState.playing);
        assertEquals("1000 kHz", amState.title);
        assertEquals("Радио", amState.artist);
        assertEquals("AM", amState.source);
        assertEquals("", amState.packageName);
        assertEquals("", amState.artworkUri);

        MediaSnapshot untitledRadio = snapshot(MediaSource.Id.RADIO, true,
                "com.geely.radio.service", "RADIO", "",
                "", "", "",
                -1L, -1L, 0L, MediaSnapshot.STATE_PLAYING, MediaBridgeContract.CAP_PLAY, "", 0L);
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
                354_000L, 10_000L, 50_000L, MediaSnapshot.STATE_PLAYING,
                MediaBridgeContract.CAP_PLAY, "", 0L);
        SystemUiMediaState btState = SystemUiMediaState.fromSnapshot(bt, true, null, 4_000L);
        assertTrue(btState.active);
        assertTrue(btState.playing);
        assertEquals("Bohemian Rhapsody", btState.title);
        assertEquals("Queen", btState.artist);
        assertEquals("Bluetooth", btState.source);
        assertEquals("", btState.packageName);
        assertEquals(354_000L, btState.durationMs);
        assertEquals(10_000L, btState.positionMs);
        assertEquals(50_000L, btState.positionElapsedMs);

        MediaSnapshot usb = snapshot(MediaSource.Id.USB, true,
                "com.geely.usbservice", "USB", "usb:1",
                "Track 01", "", "Road Trip",
                200_000L, 25_000L, 60_000L, MediaSnapshot.STATE_PLAYING,
                MediaBridgeContract.CAP_PLAY | MediaBridgeContract.CAP_SEEK, "", 0L);
        SystemUiMediaState usbState = SystemUiMediaState.fromSnapshot(usb, true, null, 4_100L);
        assertTrue(usbState.active);
        assertEquals("Track 01", usbState.title);
        assertEquals("Road Trip", usbState.artist);
        assertEquals("USB", usbState.source);
        assertEquals("", usbState.packageName);
        assertTrue(usbState.canSeek);
    }

    @Test public void distinguishesNativeCarPlayFromOpenHeadunitPackage() {
        MediaSnapshot carPlay = snapshot(MediaSource.Id.CPAA, true,
                "com.autolink.carplay", "CPAA", "cp:1",
                "Song", "Artist", "",
                120_000L, -1L, 0L, MediaSnapshot.STATE_PLAYING, MediaBridgeContract.CAP_PLAY, "", 0L);
        SystemUiMediaState carPlayState = SystemUiMediaState.fromSnapshot(
                carPlay, true, null, 5_000L);
        assertTrue(carPlayState.active);
        assertEquals("CarPlay / Android Auto", carPlayState.source);
        assertEquals("", carPlayState.packageName);

        MediaSnapshot openHeadunit = snapshot(MediaSource.Id.CPAA, false,
                "com.geely.headunitrevived", "Open Headunit", "aa:1",
                "Song", "Artist", "",
                120_000L, -1L, 0L, MediaSnapshot.STATE_PLAYING, MediaBridgeContract.CAP_PLAY, "", 0L);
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
                180_000L, 10_000L, 50_000L, MediaSnapshot.STATE_PLAYING,
                MediaBridgeContract.CAP_PLAY | MediaBridgeContract.CAP_SEEK,
                "content://com.mmwtl.atlasmediawidget.fileprovider/media_artwork/a.jpg", 1L);

        assertInactive(SystemUiMediaState.fromSnapshot(playing, false, null, 10L), 10L);
        assertInactive(SystemUiMediaState.fromSnapshot(null, true, null, 11L), 11L);

        MediaSnapshot empty = snapshot(MediaSource.Id.ONLINE, true,
                "", "", "",
                "", "", "",
                -1L, -1L, 0L, PlaybackState.STATE_NONE, 0L, "", 0L);
        assertInactive(SystemUiMediaState.fromSnapshot(empty, true, null, 12L), 12L);

        MediaSnapshot radioBackendDown = snapshot(MediaSource.Id.RADIO, false,
                "com.geely.radio.service", "RADIO", "",
                "", "", "",
                -1L, -1L, 0L, PlaybackState.STATE_PLAYING, MediaBridgeContract.CAP_PLAY, "", 0L);
        assertInactive(SystemUiMediaState.fromSnapshot(radioBackendDown, true, null, 13L), 13L);

        MediaSnapshot btBackendDown = snapshot(MediaSource.Id.BT, false,
                "com.android.bluetooth", "BT", "bt:1",
                "Stale", "Artist", "",
                100_000L, 5_000L, 50_000L, PlaybackState.STATE_PAUSED, MediaBridgeContract.CAP_PLAY, "", 0L);
        assertInactive(SystemUiMediaState.fromSnapshot(btBackendDown, true, null, 14L), 14L);
    }

    @Test public void artworkTokenChangesWhenSourceUriOrRevisionChanges() {
        String uriA1 = SystemUiMediaState.artworkUriFor("content://p/a.jpg", 1L);
        String uriA1Repeat = SystemUiMediaState.artworkUriFor("content://p/a.jpg", 1L);
        String uriA2 = SystemUiMediaState.artworkUriFor("content://p/a.jpg", 2L);
        String uriB1 = SystemUiMediaState.artworkUriFor("content://p/b.jpg", 1L);

        assertEquals(uriA1, uriA1Repeat);
        assertNotEquals(uriA1, uriA2);
        assertNotEquals(uriA1, uriB1);
        assertEquals("", SystemUiMediaState.artworkUriFor("", 1L));
        assertEquals("", SystemUiMediaState.artworkUriFor("   ", 2L));

        assertTrue(SystemUiMediaState.isValidArtworkToken("0_0123456789abcdef"));
        assertTrue(SystemUiMediaState.isValidArtworkToken("42_fedcba9876543210"));
        assertFalse(SystemUiMediaState.isValidArtworkToken(null));
        assertFalse(SystemUiMediaState.isValidArtworkToken(""));
        assertFalse(SystemUiMediaState.isValidArtworkToken("../state"));
        assertFalse(SystemUiMediaState.isValidArtworkToken("1_0123456789ABCDEF"));
        assertFalse(SystemUiMediaState.isValidArtworkToken("1_0123456789abcde"));
        assertFalse(SystemUiMediaState.isValidArtworkToken("1_0123456789abcdef/extra"));
    }

    @Test public void deduplicationHandlesMetadataArtworkAndTimelineDiscontinuities() {
        String art1 = SystemUiMediaState.artworkUriFor("content://p/1.jpg", 1L);
        String art2 = SystemUiMediaState.artworkUriFor("content://p/2.jpg", 2L);
        SystemUiMediaState base = new SystemUiMediaState(
                true, true, "Song", "Artist", "AIMP", "com.aimp.player", 1_000L,
                180_000L, 10_000L, 100_000L, true, art1);

        // Normal linear advance + clock advance -> sameContent == true (no broadcast spam).
        SystemUiMediaState normalTick = new SystemUiMediaState(
                true, true, "Song", "Artist", "AIMP", "com.aimp.player", 6_000L,
                180_000L, 15_400L, 105_000L, true, art1);
        assertTrue(base.sameContent(normalTick));

        // Seek jump > 2s -> sameContent == false.
        SystemUiMediaState sought = new SystemUiMediaState(
                true, true, "Song", "Artist", "AIMP", "com.aimp.player", 6_000L,
                180_000L, 60_000L, 105_000L, true, art1);
        assertFalse(base.sameContent(sought));

        // Metadata, duration, canSeek, artwork changes -> sameContent == false.
        assertFalse(base.sameContent(null));
        assertFalse(base.sameContent(SystemUiMediaState.inactive(2_000L)));
        assertFalse(base.sameContent(new SystemUiMediaState(
                true, false, "Song", "Artist", "AIMP", "com.aimp.player", 1_000L,
                180_000L, 10_000L, 100_000L, true, art1)));
        assertFalse(base.sameContent(new SystemUiMediaState(
                true, true, "Other", "Artist", "AIMP", "com.aimp.player", 1_000L,
                180_000L, 10_000L, 100_000L, true, art1)));
        assertFalse(base.sameContent(new SystemUiMediaState(
                true, true, "Song", "Other", "AIMP", "com.aimp.player", 1_000L,
                180_000L, 10_000L, 100_000L, true, art1)));
        assertFalse(base.sameContent(new SystemUiMediaState(
                true, true, "Song", "Artist", "FM", "com.aimp.player", 1_000L,
                180_000L, 10_000L, 100_000L, true, art1)));
        assertFalse(base.sameContent(new SystemUiMediaState(
                true, true, "Song", "Artist", "AIMP", "ru.yandex.music", 1_000L,
                180_000L, 10_000L, 100_000L, true, art1)));
        assertFalse(base.sameContent(new SystemUiMediaState(
                true, true, "Song", "Artist", "AIMP", "com.aimp.player", 1_000L,
                200_000L, 10_000L, 100_000L, true, art1)));
        assertFalse(base.sameContent(new SystemUiMediaState(
                true, true, "Song", "Artist", "AIMP", "com.aimp.player", 1_000L,
                180_000L, 10_000L, 100_000L, false, art1)));
        assertFalse(base.sameContent(new SystemUiMediaState(
                true, true, "Song", "Artist", "AIMP", "com.aimp.player", 1_000L,
                180_000L, 10_000L, 100_000L, true, art2)));

        // Paused: elapsed advance with same position is ignored; seek while paused emits.
        SystemUiMediaState paused = new SystemUiMediaState(
                true, false, "Song", "Artist", "AIMP", "com.aimp.player", 1_000L,
                180_000L, 30_000L, 100_000L, true, art1);
        SystemUiMediaState pausedLater = new SystemUiMediaState(
                true, false, "Song", "Artist", "AIMP", "com.aimp.player", 9_000L,
                180_000L, 30_000L, 120_000L, true, art1);
        SystemUiMediaState pausedSought = new SystemUiMediaState(
                true, false, "Song", "Artist", "AIMP", "com.aimp.player", 9_000L,
                180_000L, 45_000L, 120_000L, true, art1);
        assertTrue(paused.sameContent(pausedLater));
        assertFalse(paused.sameContent(pausedSought));
    }

    @Test public void publishesTheWidgetCatalogWithoutAnIndependentPackageList() {
        for (var entry : PlayerIconStyle.CURATED.entrySet()) {
            SystemUiMediaState state = new SystemUiMediaState(
                    true, false, "Track", "", "Online", entry.getKey(), 1L);
            assertEquals(entry.getValue(), state.columnValue(SystemUiMediaState.KEY_PLAYER_ICON));
            assertEquals(entry.getValue().intValue(), state.toBundle().getInt(SystemUiMediaState.KEY_PLAYER_ICON));
        }
        SystemUiMediaState unknown = new SystemUiMediaState(
                true, false, "Track", "", "Online", "unknown.player", 1L);
        assertEquals(0, unknown.columnValue(SystemUiMediaState.KEY_PLAYER_ICON));
    }

    @Test public void columnValuesMatchProviderContract() {
        String art = SystemUiMediaState.artworkUriFor("content://p/cover.jpg", 4L);
        SystemUiMediaState active = new SystemUiMediaState(
                true, false, "Song", "Artist", "AIMP", "com.aimp.player", 42_000L,
                240_000L, 65_000L, 800_000L, true, art);

        assertEquals(1, active.columnValue(SystemUiMediaState.KEY_PROTOCOL_VERSION));
        assertEquals(1, active.columnValue(SystemUiMediaState.KEY_ACTIVE));
        assertEquals(0, active.columnValue(SystemUiMediaState.KEY_PLAYING));
        assertEquals("Song", active.columnValue(SystemUiMediaState.KEY_TITLE));
        assertEquals("Artist", active.columnValue(SystemUiMediaState.KEY_ARTIST));
        assertEquals("AIMP", active.columnValue(SystemUiMediaState.KEY_SOURCE));
        assertEquals("com.aimp.player", active.columnValue(SystemUiMediaState.KEY_PACKAGE_NAME));
        assertEquals(42_000L, active.columnValue(SystemUiMediaState.KEY_UPDATED_AT));
        assertEquals(240_000L, active.columnValue(SystemUiMediaState.KEY_DURATION_MS));
        assertEquals(65_000L, active.columnValue(SystemUiMediaState.KEY_POSITION_MS));
        assertEquals(800_000L, active.columnValue(SystemUiMediaState.KEY_POSITION_ELAPSED_MS));
        assertEquals(1, active.columnValue(SystemUiMediaState.KEY_CAN_SEEK));
        assertEquals(art, active.columnValue(SystemUiMediaState.KEY_ARTWORK_URI));
        assertEquals("", active.columnValue(SystemUiMediaState.KEY_CUSTOM_ACTIONS));
        assertNull(active.columnValue("unknown"));

        SystemUiMediaState inactive = SystemUiMediaState.inactive(99L);
        assertEquals(0, inactive.columnValue(SystemUiMediaState.KEY_ACTIVE));
        assertEquals(0, inactive.columnValue(SystemUiMediaState.KEY_PLAYING));
        assertEquals(-1L, inactive.columnValue(SystemUiMediaState.KEY_DURATION_MS));
        assertEquals(-1L, inactive.columnValue(SystemUiMediaState.KEY_POSITION_MS));
        assertEquals(0L, inactive.columnValue(SystemUiMediaState.KEY_POSITION_ELAPSED_MS));
        assertEquals(0, inactive.columnValue(SystemUiMediaState.KEY_CAN_SEEK));
        assertEquals("", inactive.columnValue(SystemUiMediaState.KEY_ARTWORK_URI));
        assertEquals("", inactive.columnValue(SystemUiMediaState.KEY_CUSTOM_ACTIONS));
    }

    @Test public void filtersOrdersCapsAndEncodesActiveCustomActions() throws Exception {
        String pkg = "ru.yandex.music";
        MediaCustomAction like = new MediaCustomAction("LIKE", "Нравится", 101, pkg);
        MediaCustomAction dislike = new MediaCustomAction("DISLIKE", "Не нравится", 102, pkg);
        MediaCustomAction shuffle = new MediaCustomAction("SHUFFLE", "Перемешать", 103, pkg);
        MediaCustomAction repeat = new MediaCustomAction("REPEAT", "Повтор", 104, pkg);
        MediaSnapshot online = new MediaSnapshot(MediaBridgeContract.VERSION, 1, 1, true, 0, "",
                MediaSource.Id.ONLINE, "", List.of(), pkg, "Яндекс Музыка", "t1",
                "Song", "Artist", "", 180_000L, 10_000L, 50_000L, 1f,
                MediaSnapshot.STATE_PLAYING, 0, "", 0, MediaBridgeContract.CAP_PLAY, "", 0L,
                List.of(like, dislike, shuffle, repeat));

        // Hide dislike, bind repeat to NEXT arrow, reorder shuffle ahead of like, cap to 2.
        PlayerActionFilter.Rules rules = new PlayerActionFilter.Rules(
                Map.of(pkg, List.of("DISLIKE")),
                Map.of(pkg, List.of("SHUFFLE", "LIKE", "DISLIKE", "REPEAT")),
                Map.of(pkg, List.of("LIKE", "DISLIKE", "SHUFFLE", "REPEAT")),
                Map.of(),
                Map.of(pkg, List.of("REPEAT")));

        SystemUiMediaState state = SystemUiMediaState.fromSnapshot(
                online, true, p -> "Яндекс Музыка", 1_000L, rules, 2);
        JSONArray array = new JSONArray(state.customActionsJson);
        assertEquals(2, array.length());
        JSONObject first = array.getJSONObject(0);
        assertEquals("SHUFFLE", first.getString(SystemUiMediaState.JSON_ACTION));
        assertEquals("Перемешать", first.getString(SystemUiMediaState.JSON_NAME));
        assertEquals(103, first.getInt(SystemUiMediaState.JSON_ICON_RES_ID));
        assertEquals(pkg, first.getString(SystemUiMediaState.JSON_PACKAGE_NAME));
        JSONObject second = array.getJSONObject(1);
        assertEquals("LIKE", second.getString(SystemUiMediaState.JSON_ACTION));
        assertEquals("Нравится", second.getString(SystemUiMediaState.JSON_NAME));
        assertEquals(101, second.getInt(SystemUiMediaState.JSON_ICON_RES_ID));
        assertEquals(pkg, second.getString(SystemUiMediaState.JSON_PACKAGE_NAME));

        // Icon update (e.g. liked heart) must break sameContent deduplication.
        MediaCustomAction liked = new MediaCustomAction("LIKE", "Убрать лайк", 201, pkg);
        MediaSnapshot onlineLiked = new MediaSnapshot(MediaBridgeContract.VERSION, 2, 2, true, 0, "",
                MediaSource.Id.ONLINE, "", List.of(), pkg, "Яндекс Музыка", "t1",
                "Song", "Artist", "", 180_000L, 10_500L, 50_500L, 1f,
                MediaSnapshot.STATE_PLAYING, 0, "", 0, MediaBridgeContract.CAP_PLAY, "", 0L,
                List.of(liked, dislike, shuffle, repeat));
        SystemUiMediaState likedState = SystemUiMediaState.fromSnapshot(
                onlineLiked, true, p -> "Яндекс Музыка", 1_500L, rules, 2);
        assertFalse(state.sameContent(likedState));

        // Zero limit and RADIO suppress custom actions.
        SystemUiMediaState zeroLimit = SystemUiMediaState.fromSnapshot(
                online, true, p -> "Яндекс Музыка", 1_000L, rules, 0);
        assertEquals("", zeroLimit.customActionsJson);

        MediaSnapshot radio = new MediaSnapshot(MediaBridgeContract.VERSION, 1, 1, true, 0, "",
                MediaSource.Id.RADIO, "", List.of(), pkg, "RADIO", "radio:1:106200:FM",
                "FM", "106.2", "", -1L, -1L, 0L, 0f,
                MediaSnapshot.STATE_PLAYING, 0, "", 0, MediaBridgeContract.CAP_PLAY, "", 0L,
                List.of(like));
        SystemUiMediaState radioState = SystemUiMediaState.fromSnapshot(
                radio, true, null, 1_000L, rules, 5);
        assertEquals("", radioState.customActionsJson);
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
        assertEquals(-1L, state.durationMs);
        assertEquals(-1L, state.positionMs);
        assertEquals(0L, state.positionElapsedMs);
        assertFalse(state.canSeek);
        assertEquals("", state.artworkUri);
        assertEquals("", state.customActionsJson);
    }

    private static MediaSnapshot snapshot(MediaSource.Id source, boolean backendConnected,
            String ownerPackage, String ownerApp, String mediaId,
            String title, String artist, String album,
            long duration, long position, long updateElapsedRealtime, int playbackState,
            long capabilities, String artworkUri, long artworkRevision) {
        return new MediaSnapshot(MediaBridgeContract.VERSION, 1, 1, backendConnected, 0, "",
                source, "", List.of(), ownerPackage, ownerApp, mediaId, title, artist, album,
                duration, position, updateElapsedRealtime,
                playbackState == MediaSnapshot.STATE_PLAYING ? 1f : 0f,
                playbackState, 0, "", 0, capabilities, artworkUri, artworkRevision);
    }
}
