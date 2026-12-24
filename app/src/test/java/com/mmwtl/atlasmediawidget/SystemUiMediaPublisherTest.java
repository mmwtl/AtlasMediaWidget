package com.mmwtl.atlasmediawidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.Intent;
import android.database.ContentObserver;
import android.media.session.PlaybackState;
import android.net.Uri;

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public final class SystemUiMediaPublisherTest {
    private Application app;
    private AtomicLong clock;

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        clock = new AtomicLong(1_700_000_000_000L);
        MediaStateProvider.setCurrentState(SystemUiMediaState.INACTIVE);
        MediaStateProvider.clearArtwork();
    }

    @Test public void broadcastsToBothTargetsNotifiesObserverAndDeduplicatesLinearProgress() {
        AtomicInteger notifications = new AtomicInteger();
        app.getContentResolver().registerContentObserver(
                MediaStateProvider.contentUri(),
                false,
                new ContentObserver(null) {
                    @Override public void onChange(boolean selfChange, Uri uri) {
                        notifications.incrementAndGet();
                    }
                });

        SystemUiMediaPublisher publisher = new SystemUiMediaPublisher(
                app, clock::get, pkg -> "Яндекс Музыка");

        String sourceCover1 = "content://com.mmwtl.atlasmediawidget.fileprovider/media_artwork/c1.jpg";
        MediaSnapshot playing = snapshot(1L, 1_000L, 100_000L, MediaSource.Id.ONLINE,
                "ru.yandex.music", "Яндекс Музыка", "Группа крови", "Кино",
                MediaSnapshot.STATE_PLAYING,
                MediaBridgeContract.CAP_PLAY | MediaBridgeContract.CAP_SEEK,
                sourceCover1, 1L);
        assertTrue(publisher.publish(playing, true));

        List<Intent> broadcasts = stateBroadcasts();
        assertEquals(2, broadcasts.size());
        assertEquals(Set.of("com.android.systemui", "com.ecarx.systemui.plugin"),
                broadcasts.stream().map(Intent::getPackage).collect(Collectors.toSet()));
        String expectedArtworkUri = SystemUiMediaState.artworkUriFor(sourceCover1, 1L);
        for (Intent intent : broadcasts) {
            assertEquals(1, intent.getIntExtra(SystemUiMediaState.KEY_PROTOCOL_VERSION, -1));
            assertTrue(intent.getBooleanExtra(SystemUiMediaState.KEY_ACTIVE, false));
            assertTrue(intent.getBooleanExtra(SystemUiMediaState.KEY_PLAYING, false));
            assertEquals("Группа крови", intent.getStringExtra(SystemUiMediaState.KEY_TITLE));
            assertEquals("Кино", intent.getStringExtra(SystemUiMediaState.KEY_ARTIST));
            assertEquals("Яндекс Музыка", intent.getStringExtra(SystemUiMediaState.KEY_SOURCE));
            assertEquals("ru.yandex.music",
                    intent.getStringExtra(SystemUiMediaState.KEY_PACKAGE_NAME));
            assertEquals(R.drawable.ic_player_yandexmusic, intent.getIntExtra(SystemUiMediaState.KEY_PLAYER_ICON, 0));
            assertEquals(1_700_000_000_000L,
                    intent.getLongExtra(SystemUiMediaState.KEY_UPDATED_AT, -1L));
            assertEquals(180_000L,
                    intent.getLongExtra(SystemUiMediaState.KEY_DURATION_MS, -99L));
            assertEquals(1_000L,
                    intent.getLongExtra(SystemUiMediaState.KEY_POSITION_MS, -99L));
            assertEquals(100_000L,
                    intent.getLongExtra(SystemUiMediaState.KEY_POSITION_ELAPSED_MS, -99L));
            assertTrue(intent.getBooleanExtra(SystemUiMediaState.KEY_CAN_SEEK, false));
            assertEquals(expectedArtworkUri,
                    intent.getStringExtra(SystemUiMediaState.KEY_ARTWORK_URI));
        }
        assertEquals(1, notifications.get());
        assertTrue(MediaStateProvider.currentState().active);
        assertEquals(1_700_000_000_000L, MediaStateProvider.currentState().updatedAt);

        // Normal linear progress advance must NOT re-broadcast, but refreshes the provider baseline.
        clock.set(1_700_000_005_000L);
        MediaSnapshot sameTrack = snapshot(2L, 6_200L, 105_000L, MediaSource.Id.ONLINE,
                "ru.yandex.music", "Яндекс Музыка", "Группа крови", "Кино",
                MediaSnapshot.STATE_PLAYING,
                MediaBridgeContract.CAP_PLAY | MediaBridgeContract.CAP_SEEK,
                sourceCover1, 1L);
        assertFalse(publisher.publish(sameTrack, true));
        assertEquals(2, stateBroadcasts().size());
        assertEquals(1, notifications.get());
        assertEquals(1_700_000_000_000L, MediaStateProvider.currentState().updatedAt);
        assertEquals(6_200L, MediaStateProvider.currentState().positionMs);
        assertEquals(105_000L, MediaStateProvider.currentState().positionElapsedMs);

        // A seek jump (> 2 s off extrapolated timeline) must emit immediately.
        clock.set(1_700_000_007_000L);
        MediaSnapshot sought = snapshot(3L, 90_000L, 107_000L, MediaSource.Id.ONLINE,
                "ru.yandex.music", "Яндекс Музыка", "Группа крови", "Кино",
                MediaSnapshot.STATE_PLAYING,
                MediaBridgeContract.CAP_PLAY | MediaBridgeContract.CAP_SEEK,
                sourceCover1, 1L);
        assertTrue(publisher.publish(sought, true));
        broadcasts = stateBroadcasts();
        assertEquals(4, broadcasts.size());
        assertEquals(90_000L,
                broadcasts.get(2).getLongExtra(SystemUiMediaState.KEY_POSITION_MS, -1L));
        assertEquals(107_000L,
                broadcasts.get(2).getLongExtra(SystemUiMediaState.KEY_POSITION_ELAPSED_MS, -1L));
        assertEquals(2, notifications.get());

        // Artwork change on the same track must update artwork_uri and emit.
        clock.set(1_700_000_008_000L);
        String sourceCover2 = "content://com.mmwtl.atlasmediawidget.fileprovider/media_artwork/c2.jpg";
        MediaSnapshot newCover = snapshot(4L, 91_000L, 108_000L, MediaSource.Id.ONLINE,
                "ru.yandex.music", "Яндекс Музыка", "Группа крови", "Кино",
                MediaSnapshot.STATE_PLAYING,
                MediaBridgeContract.CAP_PLAY | MediaBridgeContract.CAP_SEEK,
                sourceCover2, 2L);
        assertTrue(publisher.publish(newCover, true));
        broadcasts = stateBroadcasts();
        assertEquals(6, broadcasts.size());
        String secondArtworkUri = broadcasts.get(4).getStringExtra(SystemUiMediaState.KEY_ARTWORK_URI);
        assertNotEquals(expectedArtworkUri, secondArtworkUri);
        assertEquals(SystemUiMediaState.artworkUriFor(sourceCover2, 2L), secondArtworkUri);
        assertEquals(3, notifications.get());

        // Pausing flips playing -> must emit a new pair of broadcasts.
        clock.set(1_700_000_010_000L);
        MediaSnapshot paused = snapshot(5L, 93_000L, 110_000L, MediaSource.Id.ONLINE,
                "ru.yandex.music", "Яндекс Музыка", "Группа крови", "Кино",
                PlaybackState.STATE_PAUSED,
                MediaBridgeContract.CAP_PLAY | MediaBridgeContract.CAP_SEEK,
                sourceCover2, 2L);
        assertTrue(publisher.publish(paused, true));
        broadcasts = stateBroadcasts();
        assertEquals(8, broadcasts.size());
        assertFalse(broadcasts.get(6).getBooleanExtra(SystemUiMediaState.KEY_PLAYING, true));
        assertTrue(broadcasts.get(6).getBooleanExtra(SystemUiMediaState.KEY_ACTIVE, false));
        assertEquals(1_700_000_010_000L,
                broadcasts.get(6).getLongExtra(SystemUiMediaState.KEY_UPDATED_AT, -1L));
        assertEquals(4, notifications.get());
    }

    @Test public void cumulativeDriftBeyondThresholdTriggersReSyncBroadcast() {
        SystemUiMediaPublisher publisher = new SystemUiMediaPublisher(
                app, clock::get, pkg -> "AIMP");

        // Published anchor: pos=10_000 at elapsed=100_000.
        assertTrue(publisher.publish(snapshot(1L, 10_000L, 100_000L, MediaSource.Id.ONLINE,
                "com.aimp.player", "AIMP", "Track", "Artist",
                MediaSnapshot.STATE_PLAYING, MediaBridgeContract.CAP_PLAY, "", 0L), true));
        assertEquals(2, stateBroadcasts().size());

        // Small +1_200 ms drift (under 2_000 ms) -> suppressed.
        assertFalse(publisher.publish(snapshot(2L, 16_200L, 105_000L, MediaSource.Id.ONLINE,
                "com.aimp.player", "AIMP", "Track", "Artist",
                MediaSnapshot.STATE_PLAYING, MediaBridgeContract.CAP_PLAY, "", 0L), true));
        assertEquals(2, stateBroadcasts().size());

        // Another +1_200 ms drift (total +2_400 ms vs lastPublished) -> MUST re-sync!
        assertTrue(publisher.publish(snapshot(3L, 22_400L, 110_000L, MediaSource.Id.ONLINE,
                "com.aimp.player", "AIMP", "Track", "Artist",
                MediaSnapshot.STATE_PLAYING, MediaBridgeContract.CAP_PLAY, "", 0L), true));
        assertEquals(4, stateBroadcasts().size());
        assertEquals(22_400L,
                stateBroadcasts().get(2).getLongExtra(SystemUiMediaState.KEY_POSITION_MS, -1L));
    }

    @Test public void publishInactiveClearsStateAndArtworkOnceAndDeduplicatesRepeat() {
        SystemUiMediaPublisher publisher = new SystemUiMediaPublisher(
                app, clock::get, pkg -> "");
        String cover = "content://com.mmwtl.atlasmediawidget.fileprovider/radio_station_covers/r.webp";
        MediaSnapshot fm = snapshot(1L, -1L, 0L, MediaSource.Id.RADIO,
                "com.geely.radio.service", "RADIO", "Европа Плюс", "106.2 MHz",
                MediaSnapshot.STATE_PLAYING, MediaBridgeContract.CAP_PLAY, cover, 1L);
        assertTrue(publisher.publish(fm, true));
        assertEquals(2, stateBroadcasts().size());
        String token = SystemUiMediaState.artworkToken(cover, 1L);
        assertEquals(cover, SystemUiArtworkStore.lookupSource(token));

        clock.set(1_700_000_020_000L);
        assertTrue(publisher.publishInactive());
        List<Intent> broadcasts = stateBroadcasts();
        assertEquals(4, broadcasts.size());
        Intent inactive = broadcasts.get(2);
        assertFalse(inactive.getBooleanExtra(SystemUiMediaState.KEY_ACTIVE, true));
        assertFalse(inactive.getBooleanExtra(SystemUiMediaState.KEY_PLAYING, true));
        assertEquals("", inactive.getStringExtra(SystemUiMediaState.KEY_TITLE));
        assertEquals("", inactive.getStringExtra(SystemUiMediaState.KEY_ARTIST));
        assertEquals("", inactive.getStringExtra(SystemUiMediaState.KEY_SOURCE));
        assertEquals("", inactive.getStringExtra(SystemUiMediaState.KEY_PACKAGE_NAME));
        assertEquals(1_700_000_020_000L,
                inactive.getLongExtra(SystemUiMediaState.KEY_UPDATED_AT, -1L));
        assertEquals(-1L, inactive.getLongExtra(SystemUiMediaState.KEY_DURATION_MS, 0L));
        assertEquals(-1L, inactive.getLongExtra(SystemUiMediaState.KEY_POSITION_MS, 0L));
        assertEquals(0L, inactive.getLongExtra(SystemUiMediaState.KEY_POSITION_ELAPSED_MS, -1L));
        assertFalse(inactive.getBooleanExtra(SystemUiMediaState.KEY_CAN_SEEK, true));
        assertEquals("", inactive.getStringExtra(SystemUiMediaState.KEY_ARTWORK_URI));
        assertEquals("", inactive.getStringExtra(SystemUiMediaState.KEY_CUSTOM_ACTIONS));
        assertFalse(MediaStateProvider.currentState().active);
        assertEquals(null, SystemUiArtworkStore.lookupSource(token));

        clock.set(1_700_000_030_000L);
        assertFalse(publisher.publishInactive());
        assertEquals(4, stateBroadcasts().size());
    }

    @Test public void broadcastsWhenCustomActionStateChanges() {
        SystemUiMediaPublisher publisher = new SystemUiMediaPublisher(
                app, clock::get, pkg -> "Яндекс Музыка");
        String pkg = "ru.yandex.music";
        MediaSnapshot unliked = new MediaSnapshot(MediaBridgeContract.VERSION, 1L, 1L, true, 0, "",
                MediaSource.Id.ONLINE, "", List.of(), pkg, "Яндекс Музыка", "t1",
                "Song", "Artist", "", 180_000L, 10_000L, 100_000L, 1f,
                MediaSnapshot.STATE_PLAYING, 0, "", 0, MediaBridgeContract.CAP_PLAY, "", 0L,
                List.of(new MediaCustomAction("LIKE", "Нравится", 10, pkg)));
        assertTrue(publisher.publish(unliked, true, PlayerActionFilter.Rules.NONE, 2));
        assertEquals(2, stateBroadcasts().size());

        // Same custom action and normal progress advance -> deduplicated.
        MediaSnapshot same = new MediaSnapshot(MediaBridgeContract.VERSION, 2L, 2L, true, 0, "",
                MediaSource.Id.ONLINE, "", List.of(), pkg, "Яндекс Музыка", "t1",
                "Song", "Artist", "", 180_000L, 11_000L, 101_000L, 1f,
                MediaSnapshot.STATE_PLAYING, 0, "", 0, MediaBridgeContract.CAP_PLAY, "", 0L,
                List.of(new MediaCustomAction("LIKE", "Нравится", 10, pkg)));
        assertFalse(publisher.publish(same, true, PlayerActionFilter.Rules.NONE, 2));
        assertEquals(2, stateBroadcasts().size());

        // Updated icon resource -> immediately broadcast.
        MediaSnapshot liked = new MediaSnapshot(MediaBridgeContract.VERSION, 3L, 3L, true, 0, "",
                MediaSource.Id.ONLINE, "", List.of(), pkg, "Яндекс Музыка", "t1",
                "Song", "Artist", "", 180_000L, 12_000L, 102_000L, 1f,
                MediaSnapshot.STATE_PLAYING, 0, "", 0, MediaBridgeContract.CAP_PLAY, "", 0L,
                List.of(new MediaCustomAction("LIKE", "Нравится", 20, pkg)));
        assertTrue(publisher.publish(liked, true, PlayerActionFilter.Rules.NONE, 2));
        assertEquals(4, stateBroadcasts().size());
        assertEquals(SystemUiMediaState.encodeCustomActions(liked.customActions),
                stateBroadcasts().get(2).getStringExtra(SystemUiMediaState.KEY_CUSTOM_ACTIONS));
    }

    private List<Intent> stateBroadcasts() {
        return shadowOf(app).getBroadcastIntents().stream()
                .filter(intent -> SystemUiMediaState.ACTION_MEDIA_STATE_CHANGED
                        .equals(intent.getAction()))
                .collect(Collectors.toList());
    }

    private static MediaSnapshot snapshot(long generation, long position, long updateElapsedRealtime,
            MediaSource.Id source, String ownerPackage, String ownerApp,
            String title, String artist, int state, long capabilities,
            String artworkUri, long artworkRevision) {
        long duration = source == MediaSource.Id.RADIO ? -1L : 180_000L;
        return new MediaSnapshot(MediaBridgeContract.VERSION, generation, generation, true, 0, "",
                source, "", List.of(), ownerPackage, ownerApp, "id:" + title, title, artist, "",
                duration, position, updateElapsedRealtime,
                state == MediaSnapshot.STATE_PLAYING ? 1f : 0f,
                state, 0, "", 0, capabilities, artworkUri, artworkRevision);
    }
}
