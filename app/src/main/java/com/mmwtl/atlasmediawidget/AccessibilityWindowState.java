package com.mmwtl.atlasmediawidget;

import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.ComponentName;
import android.content.Context;
import android.view.accessibility.AccessibilityManager;

import java.util.Collections;
import java.util.List;

/** Last immutable snapshot collected by the window-control accessibility service. */
final class AccessibilityWindowState {
    private static volatile Snapshot current = Snapshot.unavailable();

    private AccessibilityWindowState() {
    }

    static Snapshot current() {
        return current;
    }

    static void update(
            List<WindowObservation> windows,
            int displayWidth,
            int displayHeight,
            String eventPackage,
            String eventClass,
            long readStartedAt,
            Runnable requestRecheck
    ) {
        current = new Snapshot(
                true,
                windows == null ? Collections.emptyList() : List.copyOf(windows),
                displayWidth,
                displayHeight,
                value(eventPackage),
                value(eventClass),
                readStartedAt,
                requestRecheck
        );
    }

    static void markUnavailable() {
        current = Snapshot.unavailable();
    }

    static boolean isEnabled(Context context) {
        AccessibilityManager manager = (AccessibilityManager) context.getSystemService(
                Context.ACCESSIBILITY_SERVICE);
        if (manager == null || !manager.isEnabled()) {
            return false;
        }
        ComponentName expected = new ComponentName(context, WindowAccessibilityService.class);
        try {
            List<AccessibilityServiceInfo> services = manager.getEnabledAccessibilityServiceList(
                    AccessibilityServiceInfo.FEEDBACK_ALL_MASK);
            for (AccessibilityServiceInfo service : services) {
                if (service.getResolveInfo() == null
                        || service.getResolveInfo().serviceInfo == null) {
                    continue;
                }
                ComponentName component = new ComponentName(
                        service.getResolveInfo().serviceInfo.packageName,
                        service.getResolveInfo().serviceInfo.name
                );
                if (expected.equals(component)) {
                    return true;
                }
            }
        } catch (RuntimeException error) {
            AppLog.warnRateLimited(
                    "accessibility-status",
                    "Cannot inspect enabled accessibility services",
                    error
            );
        }
        return false;
    }

    private static String value(String text) {
        return text == null ? "" : text;
    }

    static final class Snapshot {
        final boolean available;
        final List<WindowObservation> windows;
        final int displayWidth;
        final int displayHeight;
        final String eventPackage;
        final String eventClass;
        final long updatedAtElapsedRealtime;
        final Runnable requestRecheck;

        Snapshot(
                boolean available,
                List<WindowObservation> windows,
                int displayWidth,
                int displayHeight,
                String eventPackage,
                String eventClass,
                long updatedAtElapsedRealtime,
                Runnable requestRecheck
        ) {
            this.available = available;
            this.windows = windows;
            this.displayWidth = displayWidth;
            this.displayHeight = displayHeight;
            this.eventPackage = eventPackage;
            this.eventClass = eventClass;
            this.updatedAtElapsedRealtime = updatedAtElapsedRealtime;
            this.requestRecheck = requestRecheck;
        }

        static Snapshot unavailable() {
            return new Snapshot(false, Collections.emptyList(), 0, 0, "", "", 0L, null);
        }
    }
}
