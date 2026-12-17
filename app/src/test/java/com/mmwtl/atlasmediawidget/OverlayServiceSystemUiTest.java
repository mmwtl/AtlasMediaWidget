package com.mmwtl.atlasmediawidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.session.PlaybackState;

import android.os.Handler;
import android.os.Looper;
import android.os.Messenger;

import java.util.List;
import java.util.stream.Collectors;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public final class OverlayServiceSystemUiTest {
    private Application app;
    private ServiceController<OverlayService> controller;

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        MediaStateProvider.setCurrentState(SystemUiMediaState.INACTIVE);
        shadowOf(app).setComponentNameAndServiceForBindService(
                new ComponentName(BuildConfig.MEDIA_BRIDGE_PACKAGE,
                        MediaBridgeContract.SERVICE_CLASS),
                new Messenger(new Handler(Looper.getMainLooper())).getBinder());
        controller = Robolectric.buildService(OverlayService.class).create();
    }

    @After public void tearDown() {
        if (controller != null) {
            OverlayService service = controller.get();
            if (OverlayService.current() == service) {
                controller.destroy();
            }
        }
    }

    @Test public void publishesMediaStateAndClearsOnDestroy() {
        OverlayService service = controller.get();
        service.onBridgeState(MediaBridgeClient.State.CONNECTED, "");
        service.onSnapshot(snapshot(MediaSource.Id.RADIO, "com.geely.radio.service",
                "RADIO", "radio:1:106200:Европа Плюс", "Европа Плюс", "106.2 MHz",
                MediaSnapshot.STATE_PLAYING));

        SystemUiMediaState published = MediaStateProvider.currentState();
        assertTrue(published.active);
        assertTrue(published.playing);
        assertEquals("Европа Плюс", published.title);
        assertEquals("106.2 MHz", published.artist);
        assertEquals("FM", published.source);
        assertEquals("", published.packageName);
        assertEquals(2, stateBroadcasts().size());

        controller.destroy();
        assertFalse(MediaStateProvider.currentState().active);
        List<Intent> broadcasts = stateBroadcasts();
        assertEquals(4, broadcasts.size());
        assertFalse(broadcasts.get(2).getBooleanExtra(SystemUiMediaState.KEY_ACTIVE, true));
        assertFalse(broadcasts.get(3).getBooleanExtra(SystemUiMediaState.KEY_ACTIVE, true));
    }

    @Test public void openCommandLaunchesActiveNativeRadioSource() {
        installLauncherActivity("com.tencent.wecarflow");
        OverlayService service = controller.get();
        service.onBridgeState(MediaBridgeClient.State.CONNECTED, "");
        service.onSnapshot(snapshot(MediaSource.Id.RADIO, "com.geely.radio.service",
                "RADIO", "radio:1:106200:Европа Плюс", "Европа Плюс", "106.2 MHz",
                MediaSnapshot.STATE_PLAYING));

        assertEquals("OPEN", service.executeLauncherCommand("OPEN"));

        Intent started = shadowOf(app).getNextStartedActivity();
        assertNotNull(started);
        assertEquals("com.tencent.wecarflow", started.getComponent().getPackageName());
        assertEquals("localradio", started.getStringExtra("jumpView"));
    }

    @Test public void openCommandDroppedWhenBridgeDisconnectedOrUnsupportedSource() {
        OverlayService service = controller.get();
        assertNull(service.executeLauncherCommand("OPEN"));

        service.onBridgeState(MediaBridgeClient.State.CONNECTED, "");
        service.onSnapshot(snapshot(MediaSource.Id.OTHER, "", "", "", "Stream", "",
                PlaybackState.STATE_PLAYING));
        assertNull(service.executeLauncherCommand("OPEN"));
        assertNull(shadowOf(app).getNextStartedActivity());
    }

    private void installLauncherActivity(String packageName) {
        ComponentName component = new ComponentName(packageName, packageName + ".Main");
        var packageManager = shadowOf(app.getPackageManager());
        packageManager.addActivityIfNotPresent(component);
        IntentFilter filter = new IntentFilter(Intent.ACTION_MAIN);
        filter.addCategory(Intent.CATEGORY_LAUNCHER);
        packageManager.addIntentFilterForActivity(component, filter);
    }

    private List<Intent> stateBroadcasts() {
        return shadowOf(app).getBroadcastIntents().stream()
                .filter(intent -> SystemUiMediaState.ACTION_MEDIA_STATE_CHANGED
                        .equals(intent.getAction()))
                .collect(Collectors.toList());
    }

    private static MediaSnapshot snapshot(MediaSource.Id source, String ownerPackage,
            String ownerApp, String mediaId, String title, String artist, int state) {
        return new MediaSnapshot(MediaBridgeContract.VERSION, 1L, 1L, true, 0, "",
                source, "", List.of(), ownerPackage, ownerApp, mediaId, title, artist, "",
                -1L, -1L, 0L, state == MediaSnapshot.STATE_PLAYING ? 1f : 0f,
                state, 0, "", 0, MediaBridgeContract.CAP_PLAY, "", 0);
    }
}
