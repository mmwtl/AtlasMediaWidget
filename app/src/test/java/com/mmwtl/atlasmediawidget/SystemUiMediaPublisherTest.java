package com.mmwtl.atlasmediawidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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
    }

    @Test public void broadcastsToBothTargetsNotifiesObserverAndDeduplicates() {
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

        MediaSnapshot playing = snapshot(1L, 1_000L, MediaSource.Id.ONLINE,
                "ru.yandex.music", "Яндекс Музыка", "Группа крови", "Кино",
                MediaSnapshot.STATE_PLAYING);
        assertTrue(publisher.publish(playing, true));

        List<Intent> broadcasts = stateBroadcasts();
        assertEquals(2, broadcasts.size());
        assertEquals(Set.of("com.android.systemui", "com.ecarx.systemui.plugin"),
                broadcasts.stream().map(Intent::getPackage).collect(Collectors.toSet()));
        for (Intent intent : broadcasts) {
            assertEquals(1, intent.getIntExtra(SystemUiMediaState.KEY_PROTOCOL_VERSION, -1));
            assertTrue(intent.getBooleanExtra(SystemUiMediaState.KEY_ACTIVE, false));
            assertTrue(intent.getBooleanExtra(SystemUiMediaState.KEY_PLAYING, false));
            assertEquals("Группа крови", intent.getStringExtra(SystemUiMediaState.KEY_TITLE));
            assertEquals("Кино", intent.getStringExtra(SystemUiMediaState.KEY_ARTIST));
            assertEquals("Яндекс Музыка", intent.getStringExtra(SystemUiMediaState.KEY_SOURCE));
            assertEquals("ru.yandex.music",
                    intent.getStringExtra(SystemUiMediaState.KEY_PACKAGE_NAME));
            assertEquals(1_700_000_000_000L,
                    intent.getLongExtra(SystemUiMediaState.KEY_UPDATED_AT, -1L));
        }
        assertEquals(1, notifications.get());
        assertTrue(MediaStateProvider.currentState().active);
        assertEquals(1_700_000_000_000L, MediaStateProvider.currentState().updatedAt);

        // Position/generation/clock advance alone must not re-broadcast.
        clock.set(1_700_000_005_000L);
        MediaSnapshot sameTrack = snapshot(2L, 6_000L, MediaSource.Id.ONLINE,
                "ru.yandex.music", "Яндекс Музыка", "Группа крови", "Кино",
                MediaSnapshot.STATE_PLAYING);
        assertFalse(publisher.publish(sameTrack, true));
        assertEquals(2, stateBroadcasts().size());
        assertEquals(1, notifications.get());
        assertEquals(1_700_000_000_000L, MediaStateProvider.currentState().updatedAt);

        // Pausing flips playing -> must emit a new pair of broadcasts.
        clock.set(1_700_000_010_000L);
        MediaSnapshot paused = snapshot(3L, 6_000L, MediaSource.Id.ONLINE,
                "ru.yandex.music", "Яндекс Музыка", "Группа крови", "Кино",
                PlaybackState.STATE_PAUSED);
        assertTrue(publisher.publish(paused, true));
        broadcasts = stateBroadcasts();
        assertEquals(4, broadcasts.size());
        assertFalse(broadcasts.get(2).getBooleanExtra(SystemUiMediaState.KEY_PLAYING, true));
        assertTrue(broadcasts.get(2).getBooleanExtra(SystemUiMediaState.KEY_ACTIVE, false));
        assertEquals(1_700_000_010_000L,
                broadcasts.get(2).getLongExtra(SystemUiMediaState.KEY_UPDATED_AT, -1L));
        assertEquals(2, notifications.get());
    }

    @Test public void publishInactiveClearsStateOnceAndDeduplicatesRepeat() {
        SystemUiMediaPublisher publisher = new SystemUiMediaPublisher(
                app, clock::get, pkg -> "");
        MediaSnapshot fm = snapshot(1L, -1L, MediaSource.Id.RADIO,
                "com.geely.radio.service", "RADIO", "Европа Плюс", "106.2 MHz",
                MediaSnapshot.STATE_PLAYING);
        assertTrue(publisher.publish(fm, true));
        assertEquals(2, stateBroadcasts().size());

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
        assertFalse(MediaStateProvider.currentState().active);

        clock.set(1_700_000_030_000L);
        assertFalse(publisher.publishInactive());
        assertEquals(4, stateBroadcasts().size());
    }

    private List<Intent> stateBroadcasts() {
        return shadowOf(app).getBroadcastIntents().stream()
                .filter(intent -> SystemUiMediaState.ACTION_MEDIA_STATE_CHANGED
                        .equals(intent.getAction()))
                .collect(Collectors.toList());
    }

    private static MediaSnapshot snapshot(long generation, long position, MediaSource.Id source,
            String ownerPackage, String ownerApp, String title, String artist, int state) {
        return new MediaSnapshot(MediaBridgeContract.VERSION, generation, generation, true, 0, "",
                source, "", List.of(), ownerPackage, ownerApp, "id:" + title, title, artist, "",
                180_000L, position, 0L, state == MediaSnapshot.STATE_PLAYING ? 1f : 0f,
                state, 0, "", 0, MediaBridgeContract.CAP_PLAY, "", 0);
    }
}
