package com.mmwtl.atlasmediawidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.robolectric.Shadows.shadowOf;

import android.app.Application;
import android.content.ComponentName;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.session.PlaybackState;

import java.util.List;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public class MediaSourceLauncherTest {
    @Test
    public void onlineWithoutOwnerOpensConfiguredPlayerInsteadOfChooser() {
        Application app = RuntimeEnvironment.getApplication();
        installLauncherActivity(app, "com.example.player");

        assertTrue(new MediaSourceLauncher(app).open(snapshot(""), "com.example.player"));

        Intent started = shadowOf(app).getNextStartedActivity();
        assertEquals("com.example.player", started.getComponent().getPackageName());
    }

    @Test
    public void onlineWithoutOwnerOrConfiguredPlayerOpensChooser() {
        Application app = RuntimeEnvironment.getApplication();

        assertTrue(new MediaSourceLauncher(app).open(snapshot(""), ""));

        Intent started = shadowOf(app).getNextStartedActivity();
        assertTrue(started.getSelector().hasCategory(Intent.CATEGORY_APP_MUSIC));
    }

    @Test
    public void onlyOnlineWithoutOwnerNeedsConfiguredPlayer() {
        assertTrue(MediaSourceLauncher.needsConfiguredPlayer(snapshot("")));
        assertFalse(MediaSourceLauncher.needsConfiguredPlayer(snapshot("com.example.owner")));
    }

    @Test
    public void ambiguousProjectionDoesNotOpenCarPlay() {
        Application app = RuntimeEnvironment.getApplication();
        assertFalse(new MediaSourceLauncher(app).open(snapshot(MediaSource.Id.CPAA, ""), ""));
        assertNull(shadowOf(app).getNextStartedActivity());
    }

    @Test
    public void carPlayRequestsNowPlayingFromService() {
        Application app = RuntimeEnvironment.getApplication();
        String ownerPackage = "com.autolink.carplay.app";
        installLauncherActivity(app, ownerPackage);

        assertTrue(new MediaSourceLauncher(app).open(snapshot(MediaSource.Id.CPAA, ownerPackage), ""));

        Intent request = shadowOf(app).getBroadcastIntents().stream()
                .filter(intent -> "com.autolink.requestUI".equals(intent.getAction()))
                .findFirst().orElseThrow();
        assertEquals("com.autolink.carplay", request.getPackage());
        assertEquals(2, request.getIntExtra("ui", -1));
        assertNull(shadowOf(app).getNextStartedActivity());
    }

    @Test
    public void openHeadunitCpaaLaunchesOpenHeadunitAppInsteadOfCarPlayBroadcast() {
        Application app = RuntimeEnvironment.getApplication();
        String ownerPackage = "com.geely.headunitrevived";
        installLauncherActivity(app, ownerPackage);

        assertTrue(new MediaSourceLauncher(app).open(snapshot(MediaSource.Id.CPAA, ownerPackage), ""));

        Intent started = shadowOf(app).getNextStartedActivity();
        assertEquals(ownerPackage, started.getComponent().getPackageName());
        assertTrue(shadowOf(app).getBroadcastIntents().stream()
                .noneMatch(intent -> "com.autolink.requestUI".equals(intent.getAction())));
    }

    @Test
    public void raisesRunningAndroidAutoWithoutLaunchingSettings() {
        Application app = RuntimeEnvironment.getApplication();
        String pkg = "com.geely.headunitrevived";
        String action = "com.andrerinas.openheadunit.ACTION_RAISE_PROJECTION";
        ComponentName receiver = new ComponentName(pkg, pkg + ".AutomationReceiver");
        var pm = shadowOf(app.getPackageManager());
        pm.addReceiverIfNotPresent(receiver);
        pm.addIntentFilterForReceiver(receiver, new IntentFilter(action));
        assertTrue(new MediaSourceLauncher(app).open(snapshot(MediaSource.Id.CPAA, pkg), ""));
        assertTrue(shadowOf(app).getBroadcastIntents().stream()
                .anyMatch(intent -> action.equals(intent.getAction()) && pkg.equals(intent.getPackage())));
        assertNull(shadowOf(app).getNextStartedActivity());
    }

    private static void installLauncherActivity(Application app, String packageName) {
        ComponentName component = new ComponentName(packageName, packageName + ".Main");
        var packageManager = shadowOf(app.getPackageManager());
        packageManager.addActivityIfNotPresent(component);
        IntentFilter filter = new IntentFilter(Intent.ACTION_MAIN);
        filter.addCategory(Intent.CATEGORY_LAUNCHER);
        packageManager.addIntentFilterForActivity(component, filter);
    }

    private static MediaSnapshot snapshot(String ownerPackage) {
        return snapshot(MediaSource.Id.ONLINE, ownerPackage);
    }

    private static MediaSnapshot snapshot(MediaSource.Id source, String ownerPackage) {
        return new MediaSnapshot(MediaBridgeContract.VERSION, 1, 1, true, 0, "",
                source, "", List.of(), ownerPackage, "", "", "", "", "",
                0L, -1L, 0L, 0, PlaybackState.STATE_NONE, 0, "", 0,
                MediaBridgeContract.CAP_PLAY, "", 0);
    }
}
