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
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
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
    private List<Bundle> bridgeCommands;
    private volatile boolean bridgeRegistered;

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        MediaStateProvider.setCurrentState(SystemUiMediaState.INACTIVE);
        MediaStateProvider.clearArtwork();
        bridgeCommands = new CopyOnWriteArrayList<>();
        bridgeRegistered = false;
        Handler fakeBridge = new Handler(Looper.getMainLooper()) {
            @Override public void handleMessage(Message msg) {
                Bundle data = msg.getData();
                if (msg.what == MediaBridgeContract.REGISTER && msg.replyTo != null) {
                    Message reply = Message.obtain(null, MediaBridgeContract.REGISTERED);
                    Bundle payload = new Bundle();
                    payload.putInt(MediaBridgeContract.K_VERSION, MediaBridgeContract.VERSION);
                    payload.putInt(MediaBridgeContract.K_STATUS, MediaBridgeContract.STATUS_OK);
                    payload.putInt(MediaBridgeContract.K_SETTINGS_PROTOCOL_VERSION, 1);
                    reply.setData(payload);
                    try {
                        msg.replyTo.send(reply);
                    } catch (Exception ignored) {
                        // Test handler.
                    }
                } else if (msg.what == MediaBridgeContract.GET_SNAPSHOT) {
                    bridgeRegistered = true;
                } else if (msg.what == MediaBridgeContract.COMMAND && data != null) {
                    bridgeCommands.add(new Bundle(data));
                }
            }
        };
        shadowOf(app).setComponentNameAndServiceForBindService(
                new ComponentName(BuildConfig.MEDIA_BRIDGE_PACKAGE,
                        MediaBridgeContract.SERVICE_CLASS),
                new Messenger(fakeBridge).getBinder());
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
                -1L, -1L, 0L, MediaSnapshot.STATE_PLAYING, MediaBridgeContract.CAP_PLAY, "", 0L));

        SystemUiMediaState published = MediaStateProvider.currentState();
        assertTrue(published.active);
        assertTrue(published.playing);
        assertEquals("Европа Плюс", published.title);
        assertEquals("106.2 MHz", published.artist);
        assertEquals("FM", published.source);
        assertEquals("", published.packageName);
        assertEquals(-1L, published.durationMs);
        assertEquals(-1L, published.positionMs);
        assertEquals(0L, published.positionElapsedMs);
        assertFalse(published.canSeek);
        assertEquals("", published.artworkUri);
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
                -1L, -1L, 0L, MediaSnapshot.STATE_PLAYING, MediaBridgeContract.CAP_PLAY, "", 0L));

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
                -1L, -1L, 0L, PlaybackState.STATE_PLAYING, MediaBridgeContract.CAP_PLAY, "", 0L));
        assertNull(service.executeLauncherCommand("OPEN"));
        assertNull(shadowOf(app).getNextStartedActivity());
    }

    @Test public void seekCommandValidatesCapabilityClampsToDurationAndDropsWhenUnavailable()
            throws Exception {
        OverlayService service = controller.get();
        // Disconnected -> dropped.
        assertNull(service.executeLauncherSeek(30_000L));

        awaitBridgeRegistered();
        // Missing CAP_SEEK -> dropped.
        service.onSnapshot(snapshot(MediaSource.Id.ONLINE, "ru.yandex.music", "Яндекс Музыка",
                "t1", "Song", "Artist", 180_000L, 10_000L, 100_000L,
                MediaSnapshot.STATE_PLAYING, MediaBridgeContract.CAP_PLAY, "", 0L));
        assertNull(service.executeLauncherSeek(30_000L));

        // Unknown duration -> dropped even with CAP_SEEK.
        service.onSnapshot(snapshot(MediaSource.Id.ONLINE, "ru.yandex.music", "Яндекс Музыка",
                "t2", "Live", "Stream", -1L, 10_000L, 100_000L,
                MediaSnapshot.STATE_PLAYING,
                MediaBridgeContract.CAP_PLAY | MediaBridgeContract.CAP_SEEK, "", 0L));
        assertNull(service.executeLauncherSeek(30_000L));

        // Supported track -> accepted; negative rejected; > duration clamped.
        service.onSnapshot(snapshot(MediaSource.Id.ONLINE, "ru.yandex.music", "Яндекс Музыка",
                "t3", "Song", "Artist", 180_000L, 10_000L, 100_000L,
                MediaSnapshot.STATE_PLAYING,
                MediaBridgeContract.CAP_PLAY | MediaBridgeContract.CAP_SEEK, "", 0L));
        assertNull(service.executeLauncherSeek(-1L));
        assertEquals("SEEK_TO", service.executeLauncherSeek(45_000L));
        assertEquals("SEEK_TO", service.executeLauncherSeek(999_999L));

        awaitBridgeCommands(2);
        assertEquals(2, bridgeCommands.size());
        assertEquals("SEEK_TO", bridgeCommands.get(0).getString(MediaBridgeContract.K_COMMAND));
        assertEquals(45_000L, bridgeCommands.get(0).getLong(MediaBridgeContract.K_COMMAND_POSITION));
        assertEquals("SEEK_TO", bridgeCommands.get(1).getString(MediaBridgeContract.K_COMMAND));
        assertEquals(180_000L, bridgeCommands.get(1).getLong(MediaBridgeContract.K_COMMAND_POSITION));
    }

    @Test public void receiverRoutesSeekToRunningServiceAndIgnoresInvalidPayload() throws Exception {
        OverlayService service = controller.get();
        awaitBridgeRegistered();
        service.onSnapshot(snapshot(MediaSource.Id.ONLINE, "ru.yandex.music", "Яндекс Музыка",
                "t1", "Song", "Artist", 180_000L, 10_000L, 100_000L,
                MediaSnapshot.STATE_PLAYING,
                MediaBridgeContract.CAP_PLAY | MediaBridgeContract.CAP_SEEK, "", 0L));

        LauncherMediaCommandReceiver receiver = new LauncherMediaCommandReceiver();
        // Missing / invalid position_ms -> ignored without sending anything to bridge.
        receiver.onReceive(app, new Intent(LauncherMediaCommandReceiver.ACTION_MEDIA_COMMAND)
                .putExtra(LauncherMediaCommandReceiver.EXTRA_COMMAND, "SEEK_TO"));
        receiver.onReceive(app, new Intent(LauncherMediaCommandReceiver.ACTION_MEDIA_COMMAND)
                .putExtra(LauncherMediaCommandReceiver.EXTRA_COMMAND, "SEEK_TO")
                .putExtra(LauncherMediaCommandReceiver.EXTRA_POSITION_MS, -10L));
        // Valid position_ms -> dispatched to OverlayService -> MediaBridgeClient.
        receiver.onReceive(app, new Intent(LauncherMediaCommandReceiver.ACTION_MEDIA_COMMAND)
                .putExtra(LauncherMediaCommandReceiver.EXTRA_COMMAND, "SEEK_TO")
                .putExtra(LauncherMediaCommandReceiver.EXTRA_POSITION_MS, 55_000L));

        awaitBridgeCommands(1);
        assertEquals(1, bridgeCommands.size());
        assertEquals("SEEK_TO", bridgeCommands.get(0).getString(MediaBridgeContract.K_COMMAND));
        assertEquals(55_000L, bridgeCommands.get(0).getLong(MediaBridgeContract.K_COMMAND_POSITION));
    }

    @Test public void publishesSelectedCustomActionsAndRoutesCustomActionCommand() throws Exception {
        OverlayService service = controller.get();
        awaitBridgeRegistered();
        Prefs prefs = new Prefs(app);
        String pkg = "ru.yandex.music";
        prefs.putPlayerActionsCount(2);
        prefs.putPlayerActionRules(pkg,
                List.of("LIKE", "DISLIKE", "SHUFFLE"),
                List.of("DISLIKE"),
                List.of("SHUFFLE", "LIKE", "DISLIKE"));

        List<MediaCustomAction> actions = List.of(
                new MediaCustomAction("LIKE", "Нравится", 11, pkg),
                new MediaCustomAction("DISLIKE", "Не нравится", 12, pkg),
                new MediaCustomAction("SHUFFLE", "Перемешать", 13, pkg));
        service.onSnapshot(new MediaSnapshot(MediaBridgeContract.VERSION, 1L, 1L, true, 0, "",
                MediaSource.Id.ONLINE, "", List.of(), pkg, "Яндекс Музыка", "t1",
                "Song", "Artist", "", 180_000L, 10_000L, 100_000L, 1f,
                MediaSnapshot.STATE_PLAYING, 0, "", 0, MediaBridgeContract.CAP_PLAY, "", 0L,
                actions));

        String publishedJson = MediaStateProvider.currentState().customActionsJson;
        assertEquals(SystemUiMediaState.encodeCustomActions(List.of(actions.get(2), actions.get(0))),
                publishedJson);

        LauncherMediaCommandReceiver receiver = new LauncherMediaCommandReceiver();
        // Wrong owner package guard or unknown action -> ignored.
        receiver.onReceive(app, new Intent(LauncherMediaCommandReceiver.ACTION_MEDIA_COMMAND)
                .putExtra(LauncherMediaCommandReceiver.EXTRA_COMMAND, "CUSTOM_ACTION")
                .putExtra(LauncherMediaCommandReceiver.EXTRA_CUSTOM_ACTION, "LIKE")
                .putExtra(LauncherMediaCommandReceiver.EXTRA_PACKAGE_NAME, "com.other.player"));
        receiver.onReceive(app, new Intent(LauncherMediaCommandReceiver.ACTION_MEDIA_COMMAND)
                .putExtra(LauncherMediaCommandReceiver.EXTRA_COMMAND, "CUSTOM_ACTION")
                .putExtra(LauncherMediaCommandReceiver.EXTRA_CUSTOM_ACTION, "UNKNOWN"));
        // Valid active custom action -> forwarded to bridge with owner package.
        receiver.onReceive(app, new Intent(LauncherMediaCommandReceiver.ACTION_MEDIA_COMMAND)
                .putExtra(LauncherMediaCommandReceiver.EXTRA_COMMAND, "CUSTOM_ACTION")
                .putExtra(LauncherMediaCommandReceiver.EXTRA_CUSTOM_ACTION, "LIKE")
                .putExtra(LauncherMediaCommandReceiver.EXTRA_PACKAGE_NAME, pkg));

        awaitBridgeCommands(1);
        assertEquals(1, bridgeCommands.size());
        assertEquals("CUSTOM_ACTION", bridgeCommands.get(0).getString(MediaBridgeContract.K_COMMAND));
        assertEquals("LIKE", bridgeCommands.get(0).getString(MediaBridgeContract.K_COMMAND_CUSTOM_ACTION));
        assertEquals(pkg, bridgeCommands.get(0).getString(MediaBridgeContract.K_COMMAND_PLAYER_PACKAGE));

        // Updating custom action prefs republishes SystemUI state with the new selection.
        prefs.putPlayerActionsCount(1);
        service.onStartCommand(new Intent(app, OverlayService.class)
                .setAction(OverlayService.ACTION_REFRESH_STYLE), 0, 1);
        assertEquals(SystemUiMediaState.encodeCustomActions(List.of(actions.get(2))),
                MediaStateProvider.currentState().customActionsJson);
    }

    private void awaitBridgeRegistered() throws InterruptedException {
        long deadline = System.nanoTime() + 2_000_000_000L;
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle();
            if (bridgeRegistered) return;
            Thread.sleep(10L);
        }
        assertTrue("Bridge did not register in time", bridgeRegistered);
    }

    private void awaitBridgeCommands(int expectedCount) throws InterruptedException {
        long deadline = System.nanoTime() + 2_000_000_000L;
        while (System.nanoTime() < deadline) {
            shadowOf(Looper.getMainLooper()).idle();
            if (bridgeCommands.size() >= expectedCount) return;
            Thread.sleep(10L);
        }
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
            String ownerApp, String mediaId, String title, String artist,
            long duration, long position, long updateElapsedRealtime, int state,
            long capabilities, String artworkUri, long artworkRevision) {
        return new MediaSnapshot(MediaBridgeContract.VERSION, 1L, 1L, true, 0, "",
                source, "", List.of(), ownerPackage, ownerApp, mediaId, title, artist, "",
                duration, position, updateElapsedRealtime,
                state == MediaSnapshot.STATE_PLAYING ? 1f : 0f,
                state, 0, "", 0, capabilities, artworkUri, artworkRevision);
    }
}
