package com.mmwtl.atlasmediawidget;

import android.os.Bundle;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Set;
import java.util.function.Function;

/**
 * Pure snapshot of the active media session published to AtlasLauncher's custom SystemUI status
 * bar and media popup ({@code com.android.systemui} and debug preview
 * {@code com.ecarx.systemui.plugin}).
 */
final class SystemUiMediaState {
    static final int PROTOCOL_VERSION = 1;
    static final String ACTION_MEDIA_STATE_CHANGED =
            "com.mmwtl.atlasmediawidget.action.MEDIA_STATE_CHANGED";
    static final String AUTHORITY = "com.mmwtl.atlasmediawidget.media";
    static final String PATH_STATE = "state";
    static final String PATH_ARTWORK = "artwork";
    static final String METHOD_GET_MEDIA_STATE = "getMediaState";

    static final String KEY_PROTOCOL_VERSION = "protocol_version";
    static final String KEY_ACTIVE = "active";
    static final String KEY_PLAYING = "playing";
    static final String KEY_TITLE = "title";
    static final String KEY_ARTIST = "artist";
    static final String KEY_SOURCE = "source";
    static final String KEY_PACKAGE_NAME = "package_name";
    static final String KEY_PLAYER_ICON = "player_icon_res_id";
    static final String KEY_UPDATED_AT = "updated_at";
    static final String KEY_DURATION_MS = "duration_ms";
    static final String KEY_POSITION_MS = "position_ms";
    static final String KEY_POSITION_ELAPSED_MS = "position_elapsed_ms";
    static final String KEY_CAN_SEEK = "can_seek";
    static final String KEY_ARTWORK_URI = "artwork_uri";
    static final String KEY_CUSTOM_ACTIONS = "custom_actions";

    static final String JSON_ACTION = "action";
    static final String JSON_NAME = "name";
    static final String JSON_ICON_RES_ID = "icon_res_id";
    static final String JSON_PACKAGE_NAME = "package_name";

    /**
     * Maximum drift from the linearly extrapolated playing timeline absorbed without re-broadcasting.
     * Matches {@code MediaStateRepository.PROGRESS_JUMP_MS}.
     */
    static final long POSITION_JUMP_THRESHOLD_MS = 2_000L;
    /** Small rounding tolerance while paused; larger jumps (e.g. seek while paused) emit immediately. */
    static final long PAUSED_POSITION_THRESHOLD_MS = 500L;

    static final String[] COLUMNS = {
            KEY_PROTOCOL_VERSION,
            KEY_ACTIVE,
            KEY_PLAYING,
            KEY_TITLE,
            KEY_ARTIST,
            KEY_SOURCE,
            KEY_PACKAGE_NAME,
            KEY_UPDATED_AT,
            KEY_DURATION_MS,
            KEY_POSITION_MS,
            KEY_POSITION_ELAPSED_MS,
            KEY_CAN_SEEK,
            KEY_ARTWORK_URI,
            KEY_CUSTOM_ACTIONS,
            KEY_PLAYER_ICON
    };

    static final SystemUiMediaState INACTIVE = new SystemUiMediaState(
            false, false, "", "", "", "", 0L, -1L, -1L, 0L, false, "", "");

    private static final String ARTWORK_URI_PREFIX =
            "content://" + AUTHORITY + "/" + PATH_ARTWORK + "/";
    private static final int ARTWORK_HASH_HEX_LEN = 16;
    private static final int MAX_ARTWORK_TOKEN_LEN = 40;
    private static final char[] HEX = "0123456789abcdef".toCharArray();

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
    final long durationMs;
    final long positionMs;
    final long positionElapsedMs;
    final boolean canSeek;
    final String artworkUri;
    final String customActionsJson;

    SystemUiMediaState(boolean active, boolean playing, String title, String artist,
            String source, String packageName, long updatedAt) {
        this(active, playing, title, artist, source, packageName, updatedAt,
                -1L, -1L, 0L, false, "", "");
    }

    SystemUiMediaState(boolean active, boolean playing, String title, String artist,
            String source, String packageName, long updatedAt,
            long durationMs, long positionMs, long positionElapsedMs,
            boolean canSeek, String artworkUri) {
        this(active, playing, title, artist, source, packageName, updatedAt,
                durationMs, positionMs, positionElapsedMs, canSeek, artworkUri, "");
    }

    SystemUiMediaState(boolean active, boolean playing, String title, String artist,
            String source, String packageName, long updatedAt,
            long durationMs, long positionMs, long positionElapsedMs,
            boolean canSeek, String artworkUri, String customActionsJson) {
        this.protocolVersion = PROTOCOL_VERSION;
        this.active = active;
        this.playing = active && playing;
        this.title = active ? nonNull(title) : "";
        this.artist = active ? nonNull(artist) : "";
        this.source = active ? nonNull(source) : "";
        this.packageName = active ? nonNull(packageName) : "";
        this.updatedAt = updatedAt;
        long normalizedDuration = active && durationMs > 0L ? durationMs : -1L;
        long normalizedPosition = active && positionMs >= 0L
                ? (normalizedDuration > 0L ? Math.min(positionMs, normalizedDuration) : positionMs)
                : -1L;
        this.durationMs = normalizedDuration;
        this.positionMs = normalizedPosition;
        this.positionElapsedMs = active && normalizedPosition >= 0L && positionElapsedMs > 0L
                ? positionElapsedMs : 0L;
        this.canSeek = active && canSeek && normalizedDuration > 0L;
        this.artworkUri = active ? nonNull(artworkUri) : "";
        this.customActionsJson = active ? nonNull(customActionsJson) : "";
    }

    static SystemUiMediaState inactive(long updatedAt) {
        return new SystemUiMediaState(false, false, "", "", "", "", updatedAt,
                -1L, -1L, 0L, false, "", "");
    }

    static SystemUiMediaState fromSnapshot(MediaSnapshot snapshot, boolean bridgeConnected,
            Function<String, String> appLabelResolver, long updatedAt) {
        return fromSnapshot(snapshot, bridgeConnected, appLabelResolver, updatedAt,
                PlayerActionFilter.Rules.NONE, Prefs.DEFAULT_PLAYER_ACTIONS);
    }

    static SystemUiMediaState fromSnapshot(MediaSnapshot snapshot, boolean bridgeConnected,
            Function<String, String> appLabelResolver, long updatedAt,
            PlayerActionFilter.Rules actionRules, int actionLimit) {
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
        long durationMs = snapshot.duration > 0L ? snapshot.duration : -1L;
        long positionMs = snapshot.position >= 0L ? snapshot.position : -1L;
        long positionElapsedMs = positionMs >= 0L && snapshot.updateElapsedRealtime > 0L
                ? snapshot.updateElapsedRealtime : 0L;
        boolean canSeek = durationMs > 0L && snapshot.supports(MediaBridgeContract.CAP_SEEK);
        String artworkUri = artworkUriFor(snapshot.artworkUri, snapshot.artworkRevision);
        String customActionsJson = encodeCustomActions(
                selectCustomActions(rawSource, snapshot.customActions, actionRules, actionLimit));
        return new SystemUiMediaState(true, playing, title, artist, source, packageName, updatedAt,
                durationMs, positionMs, positionElapsedMs, canSeek, artworkUri, customActionsJson);
    }

    static List<MediaCustomAction> selectCustomActions(MediaSource.Id rawSource,
            List<MediaCustomAction> actions, PlayerActionFilter.Rules rules, int limit) {
        if (rawSource == null || rawSource.displayId() == MediaSource.Id.RADIO
                || actions == null || actions.isEmpty()) {
            return List.of();
        }
        int clampedLimit = Math.max(0, Math.min(Prefs.MAX_PLAYER_ACTIONS, limit));
        if (clampedLimit == 0) return List.of();
        PlayerActionFilter.Rules effectiveRules = rules == null
                ? PlayerActionFilter.Rules.NONE : rules;
        return effectiveRules.choose(actions, clampedLimit);
    }

    static String encodeCustomActions(List<MediaCustomAction> actions) {
        if (actions == null || actions.isEmpty()) return "";
        JSONArray array = new JSONArray();
        for (MediaCustomAction action : actions) {
            if (action == null || !action.isUsable()) continue;
            JSONObject obj = new JSONObject();
            try {
                obj.put(JSON_ACTION, action.action);
                obj.put(JSON_NAME, action.label());
                obj.put(JSON_ICON_RES_ID, action.iconResId);
                obj.put(JSON_PACKAGE_NAME, action.ownerPackage);
                array.put(obj);
            } catch (JSONException error) {
                throw new IllegalStateException(error);
            }
        }
        return array.length() == 0 ? "" : array.toString();
    }

    SystemUiMediaState withUpdatedAt(long newUpdatedAt) {
        if (newUpdatedAt == updatedAt) return this;
        return new SystemUiMediaState(active, playing, title, artist, source, packageName,
                newUpdatedAt, durationMs, positionMs, positionElapsedMs, canSeek, artworkUri,
                customActionsJson);
    }

    /** Linearly extrapolated playback position at {@code elapsedRealtime} (1x speed while playing). */
    long estimatedPositionAt(long elapsedRealtime) {
        if (!active || positionMs < 0L) return -1L;
        long estimated = positionMs;
        if (playing && positionElapsedMs > 0L && elapsedRealtime > positionElapsedMs) {
            estimated = positionMs + (elapsedRealtime - positionElapsedMs);
        }
        return durationMs > 0L ? Math.min(estimated, durationMs) : estimated;
    }

    /**
     * Deduplication predicate: compares all visible metadata, capabilities, artwork and whether
     * the timeline remains consistent with {@code this} (ignoring {@link #updatedAt} and normal
     * linear playback progression within {@link #POSITION_JUMP_THRESHOLD_MS}).
     */
    boolean sameContent(SystemUiMediaState other) {
        if (other == null) return false;
        if (protocolVersion != other.protocolVersion
                || active != other.active
                || playing != other.playing
                || !title.equals(other.title)
                || !artist.equals(other.artist)
                || !source.equals(other.source)
                || !packageName.equals(other.packageName)
                || durationMs != other.durationMs
                || canSeek != other.canSeek
                || !artworkUri.equals(other.artworkUri)
                || !customActionsJson.equals(other.customActionsJson)) {
            return false;
        }
        if (!active) return true;
        return sameTimeline(other);
    }

    private boolean sameTimeline(SystemUiMediaState next) {
        if (positionMs < 0L && next.positionMs < 0L) return true;
        if (positionMs < 0L || next.positionMs < 0L) return false;
        if (!playing) {
            if (next.positionMs == 0L && positionMs > 0L) return false;
            return Math.abs(next.positionMs - positionMs) <= PAUSED_POSITION_THRESHOLD_MS;
        }
        if (positionElapsedMs <= 0L && next.positionElapsedMs > 0L) return false;
        if (positionElapsedMs > 0L && next.positionElapsedMs <= 0L) {
            return Math.abs(next.positionMs - positionMs) <= POSITION_JUMP_THRESHOLD_MS;
        }
        if (positionElapsedMs <= 0L) {
            return Math.abs(next.positionMs - positionMs) <= POSITION_JUMP_THRESHOLD_MS;
        }
        long expected = next.positionElapsedMs >= positionElapsedMs
                ? estimatedPositionAt(next.positionElapsedMs)
                : positionMs;
        return Math.abs(next.positionMs - expected) <= POSITION_JUMP_THRESHOLD_MS;
    }

    private int playerIconResId() {
        return PlayerIconStyle.CURATED.getOrDefault(packageName, 0);
    }

    Bundle toBundle() {
        Bundle bundle = new Bundle(COLUMNS.length);
        bundle.putInt(KEY_PROTOCOL_VERSION, protocolVersion);
        bundle.putBoolean(KEY_ACTIVE, active);
        bundle.putBoolean(KEY_PLAYING, playing);
        bundle.putString(KEY_TITLE, title);
        bundle.putString(KEY_ARTIST, artist);
        bundle.putString(KEY_SOURCE, source);
        bundle.putString(KEY_PACKAGE_NAME, packageName);
        bundle.putInt(KEY_PLAYER_ICON, playerIconResId());
        bundle.putLong(KEY_UPDATED_AT, updatedAt);
        bundle.putLong(KEY_DURATION_MS, durationMs);
        bundle.putLong(KEY_POSITION_MS, positionMs);
        bundle.putLong(KEY_POSITION_ELAPSED_MS, positionElapsedMs);
        bundle.putBoolean(KEY_CAN_SEEK, canSeek);
        bundle.putString(KEY_ARTWORK_URI, artworkUri);
        bundle.putString(KEY_CUSTOM_ACTIONS, customActionsJson);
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
            case KEY_PLAYER_ICON -> playerIconResId();
            case KEY_UPDATED_AT -> updatedAt;
            case KEY_DURATION_MS -> durationMs;
            case KEY_POSITION_MS -> positionMs;
            case KEY_POSITION_ELAPSED_MS -> positionElapsedMs;
            case KEY_CAN_SEEK -> canSeek ? 1 : 0;
            case KEY_ARTWORK_URI -> artworkUri;
            case KEY_CUSTOM_ACTIONS -> customActionsJson;
            default -> null;
        };
    }

    /**
     * Builds a deterministic, URL-safe artwork token that changes whenever the source artwork URI
     * or its revision changes, and stays identical across repeated snapshots of the same cover.
     */
    static String artworkToken(String sourceArtworkUri, long artworkRevision) {
        if (sourceArtworkUri == null) return "";
        String trimmed = sourceArtworkUri.trim();
        if (trimmed.isEmpty()) return "";
        long rev = Math.max(0L, artworkRevision);
        return rev + "_" + shortSha256Hex(trimmed);
    }

    static String artworkUriFor(String sourceArtworkUri, long artworkRevision) {
        String token = artworkToken(sourceArtworkUri, artworkRevision);
        return token.isEmpty() ? "" : ARTWORK_URI_PREFIX + token;
    }

    static String artworkTokenFromUri(String uri) {
        if (uri == null || !uri.startsWith(ARTWORK_URI_PREFIX)) return "";
        String token = uri.substring(ARTWORK_URI_PREFIX.length());
        return isValidArtworkToken(token) ? token : "";
    }

    /** Validates {@code <digits>_<16 lowercase hex chars>} with no path characters. */
    static boolean isValidArtworkToken(String token) {
        if (token == null) return false;
        int len = token.length();
        if (len < ARTWORK_HASH_HEX_LEN + 2 || len > MAX_ARTWORK_TOKEN_LEN) return false;
        int underscore = token.indexOf('_');
        if (underscore <= 0 || len - underscore - 1 != ARTWORK_HASH_HEX_LEN) return false;
        for (int i = 0; i < underscore; i++) {
            char c = token.charAt(i);
            if (c < '0' || c > '9') return false;
        }
        for (int i = underscore + 1; i < len; i++) {
            char c = token.charAt(i);
            boolean hex = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
            if (!hex) return false;
        }
        return true;
    }

    private static String shortSha256Hex(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            char[] chars = new char[ARTWORK_HASH_HEX_LEN];
            for (int i = 0; i < ARTWORK_HASH_HEX_LEN / 2; i++) {
                int b = digest[i] & 0xFF;
                chars[i * 2] = HEX[b >>> 4];
                chars[i * 2 + 1] = HEX[b & 0x0F];
            }
            return new String(chars);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("SHA-256 unavailable", error);
        }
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
        if (rawSource == MediaSource.Id.CPAA) {
            MediaSource.Id projection = rawSource.projection(snapshot.ownerPackage);
            return projection == MediaSource.Id.CPAA ? "CPAA" : projection.label();
        }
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
            case CPAA, CARPLAY, ANDROID_AUTO -> rawSource.label();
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
