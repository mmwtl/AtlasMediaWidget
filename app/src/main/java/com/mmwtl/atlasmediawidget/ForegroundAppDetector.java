package com.mmwtl.atlasmediawidget;

import android.app.AppOpsManager;
import android.app.KeyguardManager;
import android.app.usage.UsageEvents;
import android.app.usage.UsageStats;
import android.app.usage.UsageStatsManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.PowerManager;
import android.os.Process;
import android.os.SystemClock;
import android.os.Trace;
import android.os.UserManager;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class ForegroundAppDetector {
    private static final long FAST_ACCESSIBILITY_SNAPSHOT_MAX_AGE_MS = 2_000L;
    private final Context context;
    private final UsageStatsManager usageStatsManager;
    private final PowerManager powerManager;
    private final KeyguardManager keyguardManager;
    private final UserManager userManager;
    private final Prefs prefs;
    private final Set<String> homePackages = new HashSet<>();
    private final Set<String> homeComponents = new HashSet<>();
    private final ForegroundEventTracker tracker = new ForegroundEventTracker();
    private long lastHomeRefresh;
    private long lastQuery;
    private final WindowHideRecheck hideRecheck = new WindowHideRecheck();
    private Boolean lastDecisiveHomeVisible;

    ForegroundAppDetector(Context context) {
        this.context = context.getApplicationContext();
        usageStatsManager = context.getSystemService(UsageStatsManager.class);
        powerManager = context.getSystemService(PowerManager.class);
        keyguardManager = context.getSystemService(KeyguardManager.class);
        userManager = context.getSystemService(UserManager.class);
        prefs = new Prefs(context);
    }

    static boolean hasUsageAccess(Context context) {
        AppOpsManager appOps = context.getSystemService(AppOpsManager.class);
        return appOps != null && appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.getPackageName()
        ) == AppOpsManager.MODE_ALLOWED;
    }

    boolean isHomeVisible() {
        if (!isDeviceReady()) {
            lastDecisiveHomeVisible = null;
            return false;
        }
        long now = System.currentTimeMillis();
        if (homePackages.isEmpty() || now - lastHomeRefresh > 30_000L) refreshHomePackages();
        // Accessibility snapshots are already collected from the window service and are the
        // authoritative source when they contain a decisive result. Do not put the potentially
        // slow UsageStats Binder query in front of this hot path.
        WindowVisibilityPolicy.Decision decision = evaluateAccessibilitySnapshot();
        Boolean resolved = resolveDecision(decision);
        if (resolved != null) {
            return resolved;
        }

        // UsageStats remains a bounded fallback for OEM frames where the accessibility snapshot
        // is unavailable or cannot disambiguate the active window.
        boolean usageStateAvailable = refreshActivityVisibility();
        decision = evaluateAccessibilitySnapshot();
        resolved = resolveDecision(decision);
        if (resolved != null) {
            return resolved;
        }
        boolean homeVisible = usageStateAvailable && tracker.isAnyPackageVisible(homePackages);
        if (usageStateAvailable && decision != WindowVisibilityPolicy.Decision.PRESERVE_CURRENT) {
            lastDecisiveHomeVisible = homeVisible;
        }
        return homeVisible;
    }

    /**
     * Resolves HOME from a recent Accessibility snapshot without starting a UsageStats query.
     * A null result means that the snapshot is unavailable, stale, or ambiguous.
     */
    Boolean isHomeVisibleFromAccessibility() {
        if (!isDeviceReady()) {
            lastDecisiveHomeVisible = null;
            return Boolean.FALSE;
        }
        AccessibilityWindowState.Snapshot windowState = AccessibilityWindowState.current();
        long snapshotAge = SystemClock.elapsedRealtime() - windowState.updatedAtElapsedRealtime;
        if (!windowState.available
                || windowState.updatedAtElapsedRealtime <= 0L
                || snapshotAge > FAST_ACCESSIBILITY_SNAPSHOT_MAX_AGE_MS) {
            return null;
        }
        long now = System.currentTimeMillis();
        if (homePackages.isEmpty() || now - lastHomeRefresh > 30_000L) {
            refreshHomePackages();
        }
        WindowVisibilityPolicy.Decision decision = evaluateAccessibilitySnapshot(windowState);
        return resolveDecision(decision);
    }

    private Boolean resolveDecision(WindowVisibilityPolicy.Decision decision) {
        if (decision == WindowVisibilityPolicy.Decision.HOME_VISIBLE) {
            lastDecisiveHomeVisible = Boolean.TRUE;
            return Boolean.TRUE;
        }
        if (decision == WindowVisibilityPolicy.Decision.HOME_HIDDEN) {
            lastDecisiveHomeVisible = Boolean.FALSE;
            return Boolean.FALSE;
        }
        if (decision == WindowVisibilityPolicy.Decision.PRESERVE_CURRENT
                && lastDecisiveHomeVisible != null) {
            return lastDecisiveHomeVisible;
        }
        return null;
    }

    private WindowVisibilityPolicy.Decision evaluateAccessibilitySnapshot() {
        AccessibilityWindowState.Snapshot windowState = AccessibilityWindowState.current();
        if (!windowState.available) return WindowVisibilityPolicy.Decision.UNKNOWN;
        return evaluateAccessibilitySnapshot(windowState);
    }

    private WindowVisibilityPolicy.Decision evaluateAccessibilitySnapshot(
            AccessibilityWindowState.Snapshot windowState
    ) {
        WindowVisibilityPolicy.Decision decision = evaluateWindows(windowState, false);
        if (decision == WindowVisibilityPolicy.Decision.HOME_HIDDEN
                && Boolean.TRUE.equals(lastDecisiveHomeVisible)
                && windowState.windows.stream().anyMatch(WindowVisibilityPolicy::isUnidentifiedWindow)) {
            WindowVisibilityPolicy.Decision underlying = evaluateWindows(windowState, true);
            if (underlying == WindowVisibilityPolicy.Decision.HOME_VISIBLE
                    || underlying == WindowVisibilityPolicy.Decision.PRESERVE_CURRENT) {
                if (hideRecheck.awaitFreshRead(windowState.updatedAtElapsedRealtime,
                        SystemClock.elapsedRealtime(), windowState.requestRecheck)) {
                    return WindowVisibilityPolicy.Decision.PRESERVE_CURRENT;
                }
            }
        }
        hideRecheck.reset();
        return decision;
    }

    private WindowVisibilityPolicy.Decision evaluateWindows(
            AccessibilityWindowState.Snapshot windowState,
            boolean ignoreUnidentifiedWindow
    ) {
        return WindowVisibilityPolicy.evaluate(
                windowState.windows,
                windowState.displayWidth,
                windowState.displayHeight,
                homePackages,
                homeComponents,
                tracker.mostRecentVisibleActivity(),
                windowState.eventPackage,
                windowState.eventClass,
                context.getPackageName(),
                prefs.freeformHideThresholdPercent(),
                ignoreUnidentifiedWindow
        );
    }

    boolean isDeviceReady() {
        return powerManager != null && powerManager.isInteractive()
                && (keyguardManager == null || !keyguardManager.isKeyguardLocked())
                && (userManager == null || userManager.isUserUnlocked());
    }

    private boolean refreshActivityVisibility() {
        if (usageStatsManager == null || !hasUsageAccess(context)) {
            return false;
        }
        long now = System.currentTimeMillis();
        boolean initialQuery = lastQuery == 0;
        long queryStarted = SystemClock.elapsedRealtime();
        long begin = ForegroundPollPolicy.queryBegin(now, lastQuery);
        UsageEvents events;
        Trace.beginSection("AtlasForeground.queryEvents");
        try {
            events = usageStatsManager.queryEvents(begin, now);
        } catch (RuntimeException error) {
            AppLog.warnRateLimited("usage-events", "Usage-events query failed", error);
            return false;
        } finally {
            Trace.endSection();
        }
        UsageEvents.Event event = new UsageEvents.Event();
        while (events != null && events.hasNextEvent()) {
            events.getNextEvent(event);
            if (event.getEventType() == UsageEvents.Event.ACTIVITY_RESUMED) {
                tracker.onResumed(
                        event.getTimeStamp(), event.getPackageName(), event.getClassName());
            } else if (event.getEventType() == UsageEvents.Event.ACTIVITY_PAUSED) {
                tracker.onPaused(
                        event.getTimeStamp(), event.getPackageName(), event.getClassName());
            } else if (event.getEventType() == UsageEvents.Event.ACTIVITY_STOPPED) {
                tracker.onStopped(
                        event.getTimeStamp(), event.getPackageName(), event.getClassName());
            } else if (event.getEventType() == UsageEvents.Event.DEVICE_SHUTDOWN
                    || event.getEventType() == UsageEvents.Event.DEVICE_STARTUP) {
                tracker.onReset(event.getTimeStamp());
            }
        }
        lastQuery = now;

        if (!tracker.hasObservedEvent()) {
            List<UsageStats> stats;
            try {
                stats = usageStatsManager.queryUsageStats(
                        UsageStatsManager.INTERVAL_DAILY,
                        now - 24L * 60L * 60L * 1000L,
                        now
                );
            } catch (RuntimeException error) {
                AppLog.warnRateLimited(
                        "usage-stats", "Usage-stats fallback query failed", error);
                return false;
            }
            if (stats != null) {
                for (UsageStats item : stats) {
                    tracker.seed(item.getLastTimeUsed(), item.getPackageName());
                }
            }
        }
        long queryElapsed = SystemClock.elapsedRealtime() - queryStarted;
        if (initialQuery || queryElapsed >= 100L) {
            AppLog.info("Foreground usage query completed in " + queryElapsed + " ms");
        }
        return true;
    }

    private void refreshHomePackages() {
        homePackages.clear();
        homeComponents.clear();
        Intent intent = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        List<ResolveInfo> homes;
        try {
            homes = context.getPackageManager().queryIntentActivities(
                    intent, PackageManager.MATCH_ALL);
        } catch (RuntimeException error) {
            AppLog.warnRateLimited("home-query", "HOME package query failed", error);
            lastHomeRefresh = System.currentTimeMillis();
            return;
        }
        for (ResolveInfo home : homes) {
            if (home.activityInfo != null) {
                String packageName = home.activityInfo.packageName;
                String className = home.activityInfo.name;
                if (isExcludedHome(packageName, className)) {
                    continue;
                }
                homePackages.add(home.activityInfo.packageName);
                homeComponents.add(WindowVisibilityPolicy.componentKey(
                        packageName,
                        className
                ));
            }
        }
        lastHomeRefresh = System.currentTimeMillis();
    }

    private static boolean isExcludedHome(String packageName, String className) {
        return HeadUnitWindowRules.forceHide(packageName, className)
                || "com.android.settings".equals(packageName)
                || (className != null && className.endsWith(".FallbackHome"));
    }
}
