package com.mmwtl.atlasmediawidget;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Receives theme change notifications from AtlasLauncher and refreshes widgets and overlay. */
public final class ThemeSyncReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !LauncherThemeSync.ACTION_THEME_CHANGED.equals(intent.getAction())) {
            return;
        }
        LauncherThemeSync.onBroadcast(context, intent);
        Prefs prefs = new Prefs(context);
        if (!prefs.themeSyncLauncher()) {
            return;
        }
        AtlasMediaWidgetProvider.refresh(context);
        if (OverlayService.isRunning() && !prefs.isWidgetMode()) {
            OverlayService.refreshStyle(context);
        }
    }
}
