package com.mmwtl.atlasmediawidget;

import android.os.Bundle;

import java.util.Set;
import java.util.function.Function;

/**
 * Pure snapshot of the active media session published to AtlasLauncher's custom SystemUI status
 * bar ({@code com.android.systemui} and debug preview {@code com.ecarx.systemui.plugin}).
 */
final class SystemUiMediaState {
    static final int PROTOCOL_VERSION = 1;
    static final String ACTION_MEDIA_STATE_CHANGED =
            "com.mmwtl.atlasmediawidget.action.MEDIA_STATE_CHANGED";
    static final String AUTHORITY = "com.mmwtl.atlasmediawidget.media";
    static final String PATH_STATE = "state";
    static final String METHOD_GET_MEDIA_STATE = "getMediaState";

    static final String KEY_PROTOCOL_VERSION = "protocol_version";
    static final String KEY_ACTIVE = "active";
    static final String KEY_PLAYING = "playing";
    static final String KEY_TITLE = "title";
    static final String KEY_ARTIST = "artist";
    static final String KEY_SOURCE = "source";
    static final String KEY_PACKAGE_NAME = "package_name";
    static final String KEY_UPDATED_AT = "updated_at";

    static final String[] COLUMNS = {
            KEY_PROTOCOL_VERSION,
            KEY_ACTIVE,
            KEY_PLAYING,
            KEY_TITLE,
            KEY_ARTIST,
            KEY_SOURCE,
            KEY_PACKAGE_NAME,
            KEY_UPDATED_AT
    };

    static final SystemUiMediaState INACTIVE = new SystemUiMediaState(
            false, false, "", "", "", "", 0L);

    /** Internal OneOS / OEM service owners that are not launchable Android player packages. */
    private static final Set<String> NATIVE_OWNER_PACKAGES = Set.of(
            "com.android.bluetooth",
            "com.geely.usbservice",
            "com.geely.radio.service",
            "com.autolink.carplay",
            "com.geely.mediacenterservice"
    );

    private static final Set<String> RAW_SOURCE_LABELS = Set.of(
            "UNKNOWN", "USB", "BT", "RADIO", "ONLINE", "OTHER", "YUNTING", "CPAA"
    );

    final int protocolVersion;
    final boolean active;
    final boolean playing;
    final String title;
    final String artist;
    final String source;
    final String packageName;
    final long updatedAt;

    SystemUiMediaState(boolean active, boolean playing, String title, String artist,
            String source, String packageName, long updatedAt) {
        this.protocolVersion = PROTOCOL_VERSION;
        this.active = active;
        this.playing = active && playing;
        this.title = active ? nonNull(title) : "";
        this.artist = active ? nonNull(artist) : "";
        this.source = active ? nonNull(source) : "";
        this.packageName = active ? nonNull(packageName) : "";
        this.updatedAt = updatedAt;
    }

    static SystemUiMediaState inactive(long updatedAt) {
        return new SystemUiMediaState(false, false, "", "", "", "", updatedAt);
    }

    static SystemUiMediaState fromSnapshot(MediaSnapshot snapshot, boolean bridgeConnected,
            Function<String, String> appLabelResolver, long updatedAt) {
        if (snapshot == null || !bridgeConnected) return inactive(updatedAt);
        MediaSource.Id rawSource = MediaSource.selectedId(snapshot.audioSource, snapshot.sources);
        boolean hasContent = MediaPresentation.hasContent(rawSource, true,
                snapshot.backendConnected, snapshot.title, snapshot.artist,
                snapshot.album, snapshot.duration);
        if (!hasContent || !MediaPresentation.isBackendAvailable(
                rawSource, snapshot.backendConnected, hasContent)) {
            return inactive(updatedAt);
        }
        String title = clean(MediaPresentation.title(rawSource, snapshot.title));
        String artist = clean(snapshot.artist);
        if (artist.isEmpty()) artist = clean(snapshot.album);
        if (title.isEmpty() && artist.isEmpty()) return inactive(updatedAt);

        boolean playing = PlayPauseActionPolicy.isCurrentlyPlaying(rawSource, snapshot.isPlaying());
        String packageName = resolvePackageName(rawSource, snapshot.ownerPackage);
        String source = resolveSourceLabel(rawSource, snapshot, packageName, appLabelResolver);
        return new SystemUiMediaState(true, playing, title, artist, source, packageName, updatedAt);
    }

    /** Deduplication predicate: compares all visible state fields and ignores {@link #updatedAt}. */
    boolean sameContent(SystemUiMediaState other) {
        if (other == null) return false;
        return protocolVersion == other.protocolVersion
                && active == other.active
                && playing == other.playing
                && title.equals(other.title)
                && artist.equals(other.artist)
                && source.equals(other.source)
                && packageName.equals(other.packageName);
    }

    Bundle toBundle() {
        Bundle bundle = new Bundle(8);
        bundle.putInt(KEY_PROTOCOL_VERSION, protocolVersion);
        bundle.putBoolean(KEY_ACTIVE, active);
        bundle.putBoolean(KEY_PLAYING, playing);
        bundle.putString(KEY_TITLE, title);
        bundle.putString(KEY_ARTIST, artist);
        bundle.putString(KEY_SOURCE, source);
        bundle.putString(KEY_PACKAGE_NAME, packageName);
        bundle.putLong(KEY_UPDATED_AT, updatedAt);
        return bundle;
    }

    Object columnValue(String column) {
        if (column == null) return null;
        return switch (column) {
            case KEY_PROTOCOL_VERSION -> protocolVersion;
            case KEY_ACTIVE -> active ? 1 : 0;
            case KEY_PLAYING -> playing ? 1 : 0;
            case KEY_TITLE -> title;
            case KEY_ARTIST -> artist;
            case KEY_SOURCE -> source;
            case KEY_PACKAGE_NAME -> packageName;
            case KEY_UPDATED_AT -> updatedAt;
            default -> null;
        };
    }

    private static String resolvePackageName(MediaSource.Id rawSource, String ownerPackage) {
        String pkg = ownerPackage == null ? "" : ownerPackage.trim();
        if (pkg.isEmpty()) return "";
        if (rawSource == MediaSource.Id.RADIO
                || rawSource == MediaSource.Id.BT
                || rawSource == MediaSource.Id.USB
                || rawSource == MediaSource.Id.YUNTING) {
            return "";
        }
        if (rawSource == MediaSource.Id.CPAA) {
            return MediaSourceLauncher.isOpenHeadunitPackage(pkg) ? pkg : "";
        }
        return NATIVE_OWNER_PACKAGES.contains(pkg) ? "" : pkg;
    }

    private static String resolveSourceLabel(MediaSource.Id rawSource, MediaSnapshot snapshot,
            String packageName, Function<String, String> appLabelResolver) {
        if (!packageName.isEmpty()) {
            if (appLabelResolver != null) {
                String resolved = clean(appLabelResolver.apply(packageName));
                if (!resolved.isEmpty() && !resolved.equals(packageName)) return resolved;
            }
            String ownerApp = clean(snapshot.ownerApp);
            if (!ownerApp.isEmpty() && !RAW_SOURCE_LABELS.contains(ownerApp)
                    && !ownerApp.equals(packageName)) {
                return ownerApp;
            }
        }
        return switch (rawSource) {
            case RADIO -> radioBandLabel(snapshot.mediaId);
            case BT -> "Bluetooth";
            case USB -> "USB";
            case YUNTING -> "Yunting";
            case CPAA -> MediaSource.Id.CPAA.label();
            case ONLINE -> {
                String ownerApp = clean(snapshot.ownerApp);
                if (!ownerApp.isEmpty() && !RAW_SOURCE_LABELS.contains(ownerApp)) yield ownerApp;
                yield MediaSource.Id.ONLINE.label();
            }
            case OTHER -> MediaSource.Id.OTHER.label();
            case UNKNOWN -> "";
        };
    }

    private static String radioBandLabel(String mediaId) {
        if (mediaId != null && mediaId.startsWith("radio:")) {
            String[] parts = mediaId.split(":", 4);
            if (parts.length >= 2 && "2".equals(parts[1])) return "AM";
            if (parts.length >= 3) {
                try {
                    int frequency = Integer.parseInt(parts[2]);
                    if ((frequency >= 149 && frequency <= 284)
                            || (frequency >= 500 && frequency <= 1_800)) {
                        return "AM";
                    }
                } catch (NumberFormatException ignored) {
                    // Fall through to FM.
                }
            }
        }
        return "FM";
    }

    private static String clean(String value) {
        return value == null ? "" : value.replaceAll("\\s+", " ").trim();
    }

    private static String nonNull(String value) {
        return value == null ? "" : value;
    }
}
