package com.mmwtl.atlasmediawidget;

import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;

import java.util.Set;

final class MediaSourceLauncher {
    private static final String OEM_MEDIA_PACKAGE = "com.tencent.wecarflow";
    private static final String CARPLAY_SERVICE_PACKAGE = "com.autolink.carplay";
    private static final Set<String> OPEN_HEADUNIT_PACKAGES = Set.of(
            "com.geely.headunitrevived",
            "com.andrerinas.headunitrevived.geely",
            "com.andrerinas.headunitrevived",
            "com.andrerinas.openheadunit"
    );
    private static final int CARPLAY_NOW_PLAYING = 2;
    private static final String OEM_JUMP_VIEW = "jumpView";

    private final Context context;

    MediaSourceLauncher(Context context) {
        this.context = context.getApplicationContext();
    }

    interface OpenCallback {
        void onOpened(boolean opened);
    }

    /**
     * Opens the source. Online without a session owner first asks the bridge for the configured
     * player and falls back to the system music chooser only when none is configured.
     */
    void open(MediaSnapshot snapshot, MediaBridgeClient bridge, OpenCallback callback) {
        if (bridge == null || !needsConfiguredPlayer(snapshot)) {
            callback.onOpened(open(snapshot, ""));
            return;
        }
        bridge.getSettings(new MediaBridgeClient.SettingsCallback() {
            @Override public void onSettings(MediaSettingsSnapshot settings) {
                callback.onOpened(open(snapshot, settings.defaultMediaPackage));
            }

            @Override public void onError(int status, String message) {
                AppLog.warn("Cannot read the configured Online player: " + message, null);
                callback.onOpened(open(snapshot, ""));
            }
        });
    }

    static boolean needsConfiguredPlayer(MediaSnapshot snapshot) {
        return snapshot != null
                && MediaSource.selectedId(snapshot.audioSource, snapshot.sources).displayId()
                        == MediaSource.Id.ONLINE
                && snapshot.ownerPackage.isBlank();
    }

    boolean open(MediaSnapshot snapshot, String configuredOnlinePackage) {
        if (snapshot == null) return false;
        MediaSource.Id source = MediaSource.selectedId(snapshot.audioSource, snapshot.sources)
                .displayId();
        if (!canOpen(source)) return false;
        if (source == MediaSource.Id.ONLINE) {
            if (!snapshot.ownerPackage.isBlank() && launchPackage(snapshot.ownerPackage)) return true;
            if (!configuredOnlinePackage.isBlank() && launchPackage(configuredOnlinePackage)) {
                return true;
            }
            return launchMusicSelector();
        }
        if (source == MediaSource.Id.CPAA) {
            if (isOpenHeadunitPackage(snapshot.ownerPackage)) {
                Intent raise = new Intent("com.andrerinas.openheadunit.ACTION_RAISE_PROJECTION")
                        .setPackage(snapshot.ownerPackage).addFlags(Intent.FLAG_RECEIVER_FOREGROUND);
                if (!context.getPackageManager().queryBroadcastReceivers(raise, 0).isEmpty()) {
                    try {
                        context.sendBroadcast(raise);
                        return true;
                    } catch (SecurityException error) {
                        AppLog.warn("Cannot raise Android Auto", error);
                    }
                }
                return launchPackage(snapshot.ownerPackage);
            }
            if (source.projection(snapshot.ownerPackage) != MediaSource.Id.CARPLAY) return false;
            // CarPlayService opens the requested screen through the active iPhone session.
            Intent request = new Intent("com.autolink.requestUI")
                    .setPackage(CARPLAY_SERVICE_PACKAGE)
                    .putExtra("ui", CARPLAY_NOW_PLAYING);
            try {
                context.sendBroadcast(request);
                return true; // The service opens the screen asynchronously.
            } catch (SecurityException error) {
                AppLog.warn("Cannot request the CarPlay screen", error);
                return false;
            }
        }
        if (source == MediaSource.Id.BT || source == MediaSource.Id.RADIO
                || source == MediaSource.Id.USB) {
            if (launchOemMedia(source)) return true;
            return launchMusicSelector();
        }
        return false;
    }

    static boolean canOpen(MediaSource.Id source) {
        MediaSource.Id display = source.displayId();
        return display == MediaSource.Id.BT || display == MediaSource.Id.RADIO
                || display == MediaSource.Id.USB || display == MediaSource.Id.ONLINE
                || display == MediaSource.Id.CPAA;
    }

    static String oemJumpView(MediaSource.Id source) {
        return switch (source.displayId()) {
            case RADIO -> "localradio";
            case BT -> "bluetooth";
            case USB -> "usb";
            default -> "";
        };
    }

    static boolean isOpenHeadunitPackage(String packageName) {
        return packageName != null && OPEN_HEADUNIT_PACKAGES.contains(packageName);
    }

    private boolean launchMusicSelector() {
        Intent music = Intent.makeMainSelectorActivity(
                Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC);
        music.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return launch(music);
    }

    private boolean launchPackage(String packageName) {
        Intent intent = context.getPackageManager().getLaunchIntentForPackage(packageName);
        if (intent == null) return false;
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        return launch(intent);
    }

    private boolean launchOemMedia(MediaSource.Id source) {
        String jumpView = oemJumpView(source);
        if (jumpView.isBlank()) return false;
        Intent intent = context.getPackageManager().getLaunchIntentForPackage(OEM_MEDIA_PACKAGE);
        if (intent == null) return false;
        intent.putExtra(OEM_JUMP_VIEW, jumpView);
        // Matches SourceBigWidgetProvider -> MediaViewModel.jumpToApp() on the tested firmware.
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        return launch(intent);
    }

    private boolean launch(Intent intent) {
        try {
            context.startActivity(intent);
            return true;
        } catch (ActivityNotFoundException | SecurityException error) {
            AppLog.warn("Cannot open media source", error);
            return false;
        }
    }
}
