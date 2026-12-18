package com.mmwtl.atlasmediawidget;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Transport, seek and open commands from AtlasLauncher gestures and custom SystemUI status bar /
 * media popup. Only play/pause, next, previous, open and seek are accepted, so the receiver has
 * no permission. A command runs only on the already running OverlayService and its connected
 * Bridge client; otherwise it is dropped without starting or binding anything. For an ordered
 * broadcast the result data names the command actually sent (PLAY, PAUSE, NEXT, PREVIOUS, OPEN
 * or SEEK_TO); a dropped command leaves it null.
 */
public final class LauncherMediaCommandReceiver extends BroadcastReceiver {
    static final String ACTION_MEDIA_COMMAND = "com.mmwtl.atlasmediawidget.action.MEDIA_COMMAND";
    static final String EXTRA_COMMAND = "command";
    static final String EXTRA_POSITION_MS = "position_ms";

    @Override public void onReceive(Context context, Intent intent) {
        if (intent == null || !ACTION_MEDIA_COMMAND.equals(intent.getAction())) return;
        String command = command(intent.getStringExtra(EXTRA_COMMAND));
        if (command == null) return;
        OverlayService service = OverlayService.current();
        if (service == null) {
            AppLog.info("Launcher media command " + command + " ignored: service not running");
            return;
        }
        String sent;
        if ("SEEK_TO".equals(command)) {
            long positionMs = seekPosition(intent);
            if (positionMs < 0L) {
                AppLog.info("Launcher media command SEEK_TO ignored: missing or invalid position_ms");
                return;
            }
            sent = service.executeLauncherSeek(positionMs);
        } else {
            sent = service.executeLauncherCommand(command);
        }
        if (sent != null && isOrderedBroadcast()) setResultData(sent);
    }

    /** Extracts a non-negative long {@code position_ms} extra, or {@code -1} if missing/invalid. */
    static long seekPosition(Intent intent) {
        if (intent == null || !intent.hasExtra(EXTRA_POSITION_MS)) return -1L;
        long positionMs = intent.getLongExtra(EXTRA_POSITION_MS, -1L);
        return positionMs >= 0L ? positionMs : -1L;
    }

    /** The command reported to the launcher; TOGGLE becomes PAUSE while playing, else PLAY. */
    static String reported(String transport, boolean playing) {
        if ("TOGGLE".equals(transport)) return playing ? "PAUSE" : "PLAY";
        return transport;
    }

    /** Returns the accepted command or null for anything outside the contract. */
    static String command(String value) {
        if (value == null) return null;
        return switch (value) {
            case "PLAY_PAUSE", "NEXT", "PREVIOUS", "OPEN", "SEEK_TO" -> value;
            default -> null;
        };
    }
}
