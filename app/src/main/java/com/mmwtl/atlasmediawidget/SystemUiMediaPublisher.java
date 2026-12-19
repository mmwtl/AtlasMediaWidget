package com.mmwtl.atlasmediawidget;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

import java.util.List;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * Publishes deduplicated active media state to {@link MediaStateProvider}, notifies content
 * observers on {@code content://com.mmwtl.atlasmediawidget.media/state}, and pushes explicit
 * broadcasts to {@code com.android.systemui} and {@code com.ecarx.systemui.plugin}.
 */
final class SystemUiMediaPublisher {
    static final List<String> TARGET_PACKAGES = List.of(
            "com.android.systemui",
            "com.ecarx.systemui.plugin"
    );

    private final Context context;
    private final LongSupplier clock;
    private final Function<String, String> appLabelResolver;
    private SystemUiMediaState lastPublished;

    SystemUiMediaPublisher(Context context) {
        this(context, System::currentTimeMillis,
                pkg -> resolveAppLabel(context.getApplicationContext(), pkg));
    }

    SystemUiMediaPublisher(Context context, LongSupplier clock,
            Function<String, String> appLabelResolver) {
        this.context = context.getApplicationContext();
        this.clock = clock;
        this.appLabelResolver = appLabelResolver;
    }

    synchronized boolean publish(MediaSnapshot snapshot, boolean bridgeConnected) {
        return publish(snapshot, bridgeConnected,
                PlayerActionFilter.Rules.NONE, Prefs.DEFAULT_PLAYER_ACTIONS);
    }

    synchronized boolean publish(MediaSnapshot snapshot, boolean bridgeConnected,
            PlayerActionFilter.Rules actionRules, int actionLimit) {
        SystemUiMediaState next = SystemUiMediaState.fromSnapshot(
                snapshot, bridgeConnected, appLabelResolver, clock.getAsLong(),
                actionRules, actionLimit);
        String sourceArtworkUri = snapshot == null ? "" : snapshot.artworkUri;
        return publishState(next, sourceArtworkUri);
    }

    synchronized boolean publishInactive() {
        return publishState(SystemUiMediaState.inactive(clock.getAsLong()), "");
    }

    private boolean publishState(SystemUiMediaState next, String sourceArtworkUri) {
        if (next.active && !next.artworkUri.isEmpty()
                && sourceArtworkUri != null && !sourceArtworkUri.isBlank()) {
            String token = SystemUiMediaState.artworkTokenFromUri(next.artworkUri);
            if (!token.isEmpty()) {
                MediaStateProvider.registerArtwork(token, sourceArtworkUri);
            }
        } else if (!next.active) {
            MediaStateProvider.clearArtwork();
        }
        if (lastPublished != null && lastPublished.sameContent(next)) {
            if (next.active && next.positionMs >= 0L
                    && next.positionElapsedMs > MediaStateProvider.currentState().positionElapsedMs) {
                MediaStateProvider.setCurrentState(next.withUpdatedAt(lastPublished.updatedAt));
            }
            return false;
        }
        lastPublished = next;
        MediaStateProvider.setCurrentState(next);
        notifyAndBroadcast(next);
        return true;
    }

    private void notifyAndBroadcast(SystemUiMediaState state) {
        try {
            context.getContentResolver().notifyChange(MediaStateProvider.contentUri(), null);
        } catch (RuntimeException error) {
            AppLog.warn("Cannot notify media state content observer", error);
        }
        Bundle extras = state.toBundle();
        for (String targetPackage : TARGET_PACKAGES) {
            Intent intent = new Intent(SystemUiMediaState.ACTION_MEDIA_STATE_CHANGED)
                    .setPackage(targetPackage)
                    .putExtras(extras);
            try {
                context.sendBroadcast(intent);
            } catch (RuntimeException error) {
                AppLog.warn("Cannot broadcast media state to " + targetPackage, error);
            }
        }
    }

    private static String resolveAppLabel(Context context, String packageName) {
        PlayerApps.Info info = PlayerApps.get(context, packageName);
        return info != null && info.installed() ? info.label() : "";
    }
}
