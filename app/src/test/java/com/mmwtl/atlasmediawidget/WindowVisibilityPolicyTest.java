package com.mmwtl.atlasmediawidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.view.accessibility.AccessibilityWindowInfo;

import org.junit.Test;

import java.util.List;
import java.util.Set;

public final class WindowVisibilityPolicyTest {
    private static final int WIDTH = 1440;
    private static final int HEIGHT = 1920;
    private static final Set<String> HOME_PACKAGES = Set.of("launcher", "settings");
    private static final Set<String> HOME_COMPONENTS = Set.of(
            "launcher/HomeActivity",
            "settings/FallbackHome"
    );

    @Test
    public void onlyAnUnidentifiedForegroundWindowCanDelayHiding() {
        WindowObservation anonymous = window("", "", true, true, 0, 0, WIDTH, HEIGHT, 4);
        WindowObservation genericJarvis = window("org.jarvis", "android.widget.FrameLayout",
                true, true, 0, 0, WIDTH, HEIGHT, 4);
        WindowObservation settings = window("com.android.settings", "Settings", false, false,
                0, 0, WIDTH, HEIGHT, 3);
        for (WindowObservation unknown : List.of(anonymous, genericJarvis)) {
            assertDecision(WindowVisibilityPolicy.Decision.HOME_HIDDEN,
                    List.of(unknown), null, "", "");
            assertEquals(WindowVisibilityPolicy.Decision.PRESERVE_CURRENT,
                    WindowVisibilityPolicy.evaluate(List.of(unknown), WIDTH, HEIGHT, HOME_PACKAGES,
                            HOME_COMPONENTS, null, "", "", "own", 85, true));
            assertEquals(WindowVisibilityPolicy.Decision.HOME_HIDDEN,
                    WindowVisibilityPolicy.evaluate(List.of(unknown, settings), WIDTH, HEIGHT,
                            HOME_PACKAGES, HOME_COMPONENTS, null, "", "", "own", 85, true));
        }
        assertFalse(WindowVisibilityPolicy.isUnidentifiedWindow(window("org.jarvis",
                "org.jarvis.MainActivity", true, true, 0, 0, WIDTH, HEIGHT, 4)));
        assertFalse(WindowVisibilityPolicy.isUnidentifiedWindow(window("maps",
                "android.widget.FrameLayout", true, true, 0, 0, WIDTH, HEIGHT, 4)));
    }

    @Test
    public void repeatedPollsDoNotRestartTheDelayOrConfirmAnOldSnapshot() {
        WindowHideRecheck recheck = new WindowHideRecheck();
        int[] requests = {0};
        Runnable refresh = () -> requests[0]++;
        assertTrue(recheck.awaitFreshRead(100, 110, refresh));
        assertTrue(recheck.awaitFreshRead(140, 250, refresh));
        assertTrue(recheck.awaitFreshRead(140, 315, refresh));
        assertFalse(recheck.awaitFreshRead(311, 320, refresh));
        assertEquals(1, requests[0]);
        recheck.reset();
        assertTrue(recheck.awaitFreshRead(400, 400, refresh));
        assertFalse(recheck.awaitFreshRead(400, 3000, refresh));
        assertEquals(2, requests[0]);
    }

    @Test
    public void exactHomeComponentIsVisible() {
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_VISIBLE,
                List.of(window("launcher", "HomeActivity", true, true,
                        0, 0, WIDTH, HEIGHT, 0)),
                activity("launcher", "HomeActivity"),
                "launcher",
                "HomeActivity"
        );
    }

    @Test
    public void focusedFreeformWindowAboveHomeRemainsVisible() {
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_VISIBLE,
                List.of(
                        window("launcher", "HomeActivity", true, false,
                                0, 0, WIDTH, HEIGHT, 0),
                        window("maps", "MapActivity", true, true,
                                180, 300, 1180, 1450, 4)
                ),
                activity("maps", "MapActivity"),
                "maps",
                "MapActivity"
        );
    }

    @Test
    public void fullscreenActivityAboveHomeHidesPanel() {
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_HIDDEN,
                List.of(
                        window("launcher", "HomeActivity", false, false,
                                0, 0, WIDTH, HEIGHT, 0),
                        window("video", "PlayerActivity", true, true,
                                0, 0, WIDTH, HEIGHT, 5)
                ),
                activity("video", "PlayerActivity"),
                "video",
                "PlayerActivity"
        );
    }

    @Test
    public void launcherAllAppsStateHidesPanelWithinSameHomeActivity() {
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_HIDDEN,
                List.of(new WindowObservation(
                        "launcher",
                        "com.android.launcher3.Launcher",
                        AccessibilityWindowInfo.TYPE_APPLICATION,
                        true,
                        true,
                        0,
                        0,
                        0,
                        WIDTH,
                        HEIGHT,
                        true
                )),
                activity("launcher", "com.android.launcher3.Launcher"),
                "launcher",
                "com.android.launcher3.Launcher"
        );
    }

    @Test
    public void inactiveLauncherAppListMarkerDoesNotHideWhenAnotherPackageIsForeground() {
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_VISIBLE,
                List.of(new WindowObservation(
                        "launcher",
                        "com.android.launcher3.Launcher",
                        AccessibilityWindowInfo.TYPE_APPLICATION,
                        false,
                        false,
                        0,
                        0,
                        0,
                        WIDTH,
                        HEIGHT,
                        true
                )),
                activity("other", "OtherActivity"),
                "other",
                "OtherActivity"
        );
    }

    @Test
    public void fallbackHomeComponentIsVisible() {
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_VISIBLE,
                List.of(window("settings", "FallbackHome", true, true,
                        0, 0, WIDTH, HEIGHT, 3)),
                activity("settings", "FallbackHome"),
                "settings",
                "FallbackHome"
        );
    }

    @Test
    public void settingsActivityIsNotMistakenForFallbackHome() {
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_HIDDEN,
                List.of(window("settings", "Settings", true, true,
                        0, 0, WIDTH, HEIGHT, 3)),
                activity("settings", "Settings"),
                "settings",
                "Settings"
        );
    }

    @Test
    public void freeformSettingsAboveRealHomeRemainsVisible() {
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_VISIBLE,
                List.of(
                        window("launcher", "HomeActivity", false, false,
                                0, 0, WIDTH, HEIGHT, 0),
                        window("settings", "Settings", true, true,
                                250, 300, 1100, 1500, 4)
                ),
                activity("settings", "Settings"),
                "settings",
                "Settings"
        );
    }

    @Test
    public void staleFullscreenWindowContributesToApplicationUnion() {
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_HIDDEN,
                List.of(
                        window("launcher", "HomeActivity", false, false,
                                0, 0, WIDTH, HEIGHT, 0),
                        window("video", "PlayerActivity", false, false,
                                0, 0, WIDTH, HEIGHT, 1),
                        window("video", "PlayerActivity", true, true,
                                150, 250, 1290, 1600, 4)
                ),
                activity("video", "PlayerActivity"),
                "video",
                "PlayerActivity"
        );
    }

    @Test
    public void restoredFreeformGsplitHidesPanelWithStaleLauncherEvent() {
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_HIDDEN,
                List.of(
                        window("launcher", "HomeActivity", false, false,
                                0, 0, WIDTH, HEIGHT, 0),
                        window("com.salat.gsplit", "com.salat.gsplit.presentation.MainActivity",
                                true, true, 180, 300, 1180, 1450, 4)
                ),
                activity("launcher", "HomeActivity"),
                "launcher",
                "HomeActivity"
        );
    }

    @Test
    public void staleGsplitUsageDoesNotHideActiveHomeWindow() {
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_VISIBLE,
                List.of(window("launcher", "HomeActivity", true, true,
                        0, 0, WIDTH, HEIGHT, 0)),
                activity("com.salat.gsplit", "com.salat.gsplit.presentation.MainActivity"),
                "",
                ""
        );
    }

    @Test
    public void twoFreeformWindowsHidePanelWhenTheirUnionReachesThreshold() {
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_HIDDEN,
                List.of(
                        window("launcher", "HomeActivity", false, false,
                                0, 0, WIDTH, HEIGHT, 0),
                        window("maps", "MapActivity", true, true,
                                0, 0, WIDTH / 2, HEIGHT, 4),
                        window("music", "MusicActivity", false, false,
                                WIDTH / 2, 0, WIDTH, HEIGHT, 4)
                ),
                activity("maps", "MapActivity"),
                "maps",
                "MapActivity"
        );
    }

    @Test
    public void overlappingFreeformWindowsCountSharedAreaOnlyOnce() {
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_VISIBLE,
                List.of(
                        window("launcher", "HomeActivity", false, false,
                                0, 0, WIDTH, HEIGHT, 0),
                        window("maps", "MapActivity", true, true,
                                0, 0, 864, 1536, 4),
                        window("music", "MusicActivity", false, false,
                                576, 0, WIDTH, 1536, 4)
                ),
                activity("maps", "MapActivity"),
                "maps",
                "MapActivity"
        );
    }

    @Test
    public void configuredThresholdAppliesToCombinedWindowArea() {
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_HIDDEN,
                List.of(
                        window("launcher", "HomeActivity", false, false,
                                0, 0, WIDTH, HEIGHT, 0),
                        window("maps", "MapActivity", true, true,
                                0, 0, 864, 1536, 4),
                        window("music", "MusicActivity", false, false,
                                576, 0, WIDTH, 1536, 4)
                ),
                activity("maps", "MapActivity"),
                "maps",
                "MapActivity",
                80
        );
    }

    @Test
    public void arbitraryFullscreenThirdPartyOverlayHidesPanel() {
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_HIDDEN,
                List.of(
                        window("launcher", "HomeActivity", false, false,
                                0, 0, WIDTH, HEIGHT, 0),
                        new WindowObservation(
                                "third.party.overlay", "Overlay", 3,
                                true, true, 8, 0, 0, WIDTH, HEIGHT)
                ),
                null,
                "third.party.overlay",
                "Overlay"
        );
    }

    @Test
    public void anonymousFullscreenSystemWindowDoesNotHidePanelWithoutPackage() {
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_VISIBLE,
                List.of(
                        window("launcher", "HomeActivity", false, false,
                                0, 0, WIDTH, HEIGHT, 0),
                        new WindowObservation(
                                "", "SystemDialog", AccessibilityWindowInfo.TYPE_SYSTEM,
                                true, true, 8, 0, 0, WIDTH, HEIGHT)
                ),
                null,
                "",
                ""
        );
    }

    @Test
    public void settingsWindowAboveRealHomeHidesPanel() {
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_HIDDEN,
                List.of(
                        window("launcher", "HomeActivity", false, false,
                                0, 0, WIDTH, HEIGHT, 0),
                        window("com.android.settings", "SubSettings", true, true,
                                0, 120, WIDTH, 1680, 4)
                ),
                activity("com.android.settings", "SubSettings"),
                "com.android.settings",
                "SubSettings"
        );
    }

    @Test
    public void permissionControllerDialogAboveRealHomeHidesPanel() {
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_HIDDEN,
                List.of(
                        window("launcher", "HomeActivity", false, false,
                                0, 0, WIDTH, HEIGHT, 0),
                        window("com.android.permissioncontroller", "GrantPermissionsActivity",
                                true, true, 200, 500, 1240, 1400, 4)
                ),
                activity("com.android.permissioncontroller", "GrantPermissionsActivity"),
                "com.android.permissioncontroller",
                "GrantPermissionsActivity"
        );
    }

    @Test
    public void headUnitSpecialPackagesAndLauncherEntryHidePanel() {
        String[] packages = {
                "com.salat.gsplit",
                "com.geely.hvac",
                "com.geely.oneosphone"
        };
        for (String packageName : packages) {
            assertEquals(packageName, WindowVisibilityPolicy.Decision.HOME_HIDDEN,
                    decisionWithForeground(packageName, "Activity"));
        }
        assertEquals(
                WindowVisibilityPolicy.Decision.HOME_HIDDEN,
                decisionWithForeground(
                        "com.salat.gbinder",
                        "com.salat.gbinder.features.launcher.LauncherEntryActivity"
                )
        );
    }

    @Test
    public void jarvisVoiceActivityAboveHomeKeepsPanelVisible() {
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_VISIBLE,
                List.of(
                        window("launcher", "HomeActivity", false, false,
                                0, 0, WIDTH, HEIGHT, 0),
                        window("org.jarvis", "org.jarvis.VoiceActivity", true, true,
                                0, 0, WIDTH, HEIGHT, 5)
                ),
                activity("org.jarvis", "org.jarvis.VoiceActivity"),
                "org.jarvis",
                "org.jarvis.VoiceActivity"
        );
    }

    @Test
    public void jarvisVoiceActivityWithGenericRootClassUsesForegroundDisambiguation() {
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_VISIBLE,
                List.of(
                        window("launcher", "HomeActivity", false, false,
                                0, 0, WIDTH, HEIGHT, 0),
                        window("org.jarvis", "android.widget.FrameLayout", true, true,
                                0, 0, WIDTH, HEIGHT, 5)
                ),
                activity("org.jarvis", "org.jarvis.VoiceActivity"),
                "",
                ""
        );
    }

    @Test
    public void jarvisMainActivityAboveHomeHidesPanel() {
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_HIDDEN,
                List.of(
                        window("launcher", "HomeActivity", false, false,
                                0, 0, WIDTH, HEIGHT, 0),
                        window("org.jarvis", "org.jarvis.MainActivity", true, true,
                                0, 0, WIDTH, HEIGHT, 5)
                ),
                activity("org.jarvis", "org.jarvis.MainActivity"),
                "org.jarvis",
                "org.jarvis.MainActivity"
        );
    }

    @Test
    public void jarvisVoiceActivityAboveFullscreenAppKeepsPanelHidden() {
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_HIDDEN,
                List.of(
                        window("launcher", "HomeActivity", false, false,
                                0, 0, WIDTH, HEIGHT, 0),
                        window("org.jarvis", "android.widget.FrameLayout", false, false,
                                0, 0, WIDTH, HEIGHT, 3),
                        window("org.jarvis", "org.jarvis.VoiceActivity", true, true,
                                0, 0, WIDTH, HEIGHT, 5)
                ),
                activity("org.jarvis", "org.jarvis.VoiceActivity"),
                "org.jarvis",
                "org.jarvis.VoiceActivity"
        );
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_HIDDEN,
                List.of(
                        window("video", "PlayerActivity", false, false,
                                0, 0, WIDTH, HEIGHT, 1),
                        window("org.jarvis", "org.jarvis.VoiceActivity", true, true,
                                0, 0, WIDTH, HEIGHT, 5)
                ),
                activity("org.jarvis", "org.jarvis.VoiceActivity"),
                "org.jarvis",
                "org.jarvis.VoiceActivity"
        );
    }

    @Test
    public void jarvisVoiceActivityAbovePermissionDialogKeepsPanelHidden() {
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_HIDDEN,
                List.of(
                        window("launcher", "HomeActivity", false, false,
                                0, 0, WIDTH, HEIGHT, 0),
                        window("com.android.permissioncontroller", "GrantPermissionsActivity",
                                false, false, 200, 500, 1240, 1400, 4),
                        window("org.jarvis", "org.jarvis.VoiceActivity", true, true,
                                0, 0, WIDTH, HEIGHT, 5)
                ),
                activity("org.jarvis", "org.jarvis.VoiceActivity"),
                "org.jarvis",
                "org.jarvis.VoiceActivity"
        );
    }

    @Test
    public void jarvisVoiceActivityOverLauncherAllAppsKeepsPanelHidden() {
        WindowObservation allApps = new WindowObservation(
                "launcher",
                "com.android.launcher3.Launcher",
                AccessibilityWindowInfo.TYPE_APPLICATION,
                false,
                false,
                0,
                0,
                0,
                WIDTH,
                HEIGHT,
                true
        );
        assertDecision(
                WindowVisibilityPolicy.Decision.HOME_HIDDEN,
                List.of(
                        allApps,
                        window("org.jarvis", "org.jarvis.VoiceActivity", true, true,
                                0, 0, WIDTH, HEIGHT, 5)
                ),
                activity("org.jarvis", "org.jarvis.VoiceActivity"),
                "org.jarvis",
                "org.jarvis.VoiceActivity"
        );
    }

    @Test
    public void jarvisVoiceActivityOccludingUnderlyingWindowsPreservesCurrentVisibility() {
        assertDecision(
                WindowVisibilityPolicy.Decision.PRESERVE_CURRENT,
                List.of(
                        new WindowObservation(
                                "com.android.systemui", "", AccessibilityWindowInfo.TYPE_SYSTEM,
                                false, false, 2, 0, 1864, WIDTH, HEIGHT),
                        new WindowObservation(
                                "com.mmwtl.atlasmediawidget", "", AccessibilityWindowInfo.TYPE_SYSTEM,
                                false, false, 1, 887, 697, 1387, 1197),
                        window("org.jarvis", "org.jarvis.VoiceActivity", true, true,
                                0, 0, WIDTH, HEIGHT, 0)
                ),
                activity("org.jarvis", "org.jarvis.VoiceActivity"),
                "org.jarvis",
                "org.jarvis.VoiceActivity"
        );
    }

    @Test
    public void jarvisPassthroughRulesIdentifyVoiceWindowOnly() {
        assertTrue(HeadUnitWindowRules.isPassthroughWindow("org.jarvis", "org.jarvis.VoiceActivity"));
        assertTrue(HeadUnitWindowRules.isPassthroughWindow("org.jarvis", ".VoiceActivity"));
        assertFalse(HeadUnitWindowRules.isPassthroughWindow("org.jarvis", "org.jarvis.MainActivity"));
        assertEquals("org.jarvis.VoiceActivity",
                HeadUnitWindowRules.passthroughClassForWindow("org.jarvis", "JVoice", false));
        assertEquals("org.jarvis.VoiceActivity",
                HeadUnitWindowRules.passthroughClassForWindow("org.jarvis", "", true));
        assertEquals("",
                HeadUnitWindowRules.passthroughClassForWindow("org.jarvis", "Jarvis", false));
        assertEquals("",
                HeadUnitWindowRules.passthroughClassForWindow("other.app", "JVoice", true));
    }

    private static WindowVisibilityPolicy.Decision decisionWithForeground(
            String packageName,
            String className
    ) {
        return WindowVisibilityPolicy.evaluate(
                List.of(window("launcher", "HomeActivity", false, false,
                        0, 0, WIDTH, HEIGHT, 0)),
                WIDTH,
                HEIGHT,
                HOME_PACKAGES,
                HOME_COMPONENTS,
                activity(packageName, className),
                packageName,
                className,
                "com.mmwtl.atlasmediawidget"
        );
    }

    private static WindowObservation window(
            String packageName,
            String className,
            boolean active,
            boolean focused,
            int left,
            int top,
            int right,
            int bottom,
            int layer
    ) {
        return new WindowObservation(
                packageName,
                className,
                AccessibilityWindowInfo.TYPE_APPLICATION,
                active,
                focused,
                layer,
                left,
                top,
                right,
                bottom
        );
    }

    private static ForegroundEventTracker.VisibleActivity activity(
            String packageName,
            String className
    ) {
        return new ForegroundEventTracker.VisibleActivity(packageName, className, 1L);
    }

    private static void assertDecision(
            WindowVisibilityPolicy.Decision expected,
            List<WindowObservation> windows,
            ForegroundEventTracker.VisibleActivity foreground,
            String eventPackage,
            String eventClass
    ) {
        assertEquals(expected, WindowVisibilityPolicy.evaluate(
                windows,
                WIDTH,
                HEIGHT,
                HOME_PACKAGES,
                HOME_COMPONENTS,
                foreground,
                eventPackage,
                eventClass,
                "com.mmwtl.atlasmediawidget"
        ));
    }

    private static void assertDecision(
            WindowVisibilityPolicy.Decision expected,
            List<WindowObservation> windows,
            ForegroundEventTracker.VisibleActivity foreground,
            String eventPackage,
            String eventClass,
            int thresholdPercent
    ) {
        assertEquals(expected, WindowVisibilityPolicy.evaluate(
                windows,
                WIDTH,
                HEIGHT,
                HOME_PACKAGES,
                HOME_COMPONENTS,
                foreground,
                eventPackage,
                eventClass,
                "com.mmwtl.atlasmediawidget",
                thresholdPercent
        ));
    }
}
