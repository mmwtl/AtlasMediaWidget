package com.mmwtl.atlasmediawidget;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.UserManager;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class Prefs {
    private static final String NAME = "atlas_media_widget";
    private static final Object MIGRATION_LOCK = new Object();
    private static volatile boolean credentialMigrationAttempted;
    static final String KEY_SERVICE_ENABLED = "service_enabled";
    static final String KEY_AUTO_START = "auto_start";
    static final String KEY_FREEFORM_HIDE_THRESHOLD_PERCENT = "freeform_hide_threshold_percent";
    static final String KEY_POSITION_X = "position_x";
    static final String KEY_POSITION_Y = "position_y";
    static final String KEY_POSITION_CORNER = "position_corner";
    static final String KEY_POSITION_CONTRACT_VERSION = "position_contract_version";
    static final int POSITION_CONTRACT_VERSION = 1;
    static final String KEY_CARD_STYLE = "card_style";
    static final String KEY_CARD_WIDTH_PX = "card_width_px";
    static final String KEY_CARD_HEIGHT_PX = "card_height_px";
    static final String KEY_APP_UI_SCALE_TENTHS = "app_ui_scale_tenths";
    static final String KEY_RADIO_CITY_FAVORITES = "radio_city_favorites";
    static final String KEY_RADIO_SAVED_NAVIGATION = "radio_saved_navigation";
    static final String KEY_RADIO_FAVORITES_NAVIGATION = "radio_favorites_navigation";
    static final String KEY_RADIO_FAVORITES_COLUMNS = "radio_favorites_columns";
    static final String KEY_RADIO_FAVORITES_ROWS = "radio_favorites_rows";
    static final String KEY_PLAYER_ACTIONS_COUNT = "player_actions_count";
    static final String KEY_HIDDEN_PLAYER_ACTIONS = "hidden_player_actions";
    static final String KEY_PLAYER_ACTION_ORDER = "player_action_order";
    static final String KEY_PLAYER_ACTION_IDS = "player_action_ids";
    private static final String KEY_PLAYER_ACTION_PREVIOUS = "player_action_previous";
    private static final String KEY_PLAYER_ACTION_NEXT = "player_action_next";
    static final String KEY_DRAG_HANDLE_VISIBLE = "drag_handle_visible";
    static final String KEY_STATUS_BAR_MEDIA = "status_bar_media";
    static final String KEY_CARD_OPENS_PLAYER = "card_opens_player";
    static final String KEY_STATUS_BAR_FORMAT = "status_bar_format";
    static final String KEY_SOURCE_TILES = "source_tiles";
    /** Player tiles show one-tone logos instead of the apps' colour icons. */
    static final String KEY_PLAYER_ICONS_MONO = "player_icons_mono";
    /** {@link CardTheme#AUTO}, {@link CardTheme#DAY} or {@link CardTheme#NIGHT}. */
    static final String KEY_WIDGET_THEME = "widget_theme";
    static final String KEY_THEME_SYNC_LAUNCHER = "theme_sync_launcher";
    static final String KEY_COLOR_THEME = "color_theme";
    static final String KEY_COLOR_THEME_SEPARATE = "color_theme_separate_day_night";
    static final String KEY_COLOR_THEME_DAY = "color_theme_day";
    static final String KEY_COLOR_THEME_NIGHT = "color_theme_night";
    static final String KEY_SYNC_OPACITY = "sync_opacity";
    private static final String KEY_LAUNCHER_SYNC_THEME_ID = "launcher_sync_theme_id";
    private static final String KEY_LAUNCHER_SYNC_THEME_ID_DAY = "launcher_sync_theme_id_day";
    private static final String KEY_LAUNCHER_SYNC_THEME_ID_NIGHT = "launcher_sync_theme_id_night";
    private static final String KEY_LAUNCHER_SYNC_THEME_MODE = "launcher_sync_theme_mode";
    private static final String KEY_LAUNCHER_SYNC_WIDGET_OPACITY = "launcher_sync_widget_opacity";
    private static final String KEY_LAUNCHER_SYNC_WIDGET_OPACITY_DAY = "launcher_sync_widget_opacity_day";
    private static final String KEY_LAUNCHER_SYNC_WIDGET_OPACITY_NIGHT = "launcher_sync_widget_opacity_night";
    private static final String KEY_LAUNCHER_SYNC_PALETTE_DAY = "launcher_sync_palette_day";
    private static final String KEY_LAUNCHER_SYNC_PALETTE_NIGHT = "launcher_sync_palette_night";
    private static final String KEY_LAUNCHER_SYNC_KNOWN = "launcher_sync_known";
    private static final String KEY_CARD_WIDTH_PREFIX = "card_width_";
    private static final String KEY_CARD_HEIGHT_PREFIX = "card_height_";
    private static final String KEY_METADATA_PROGRESS_GAP_PREFIX = "metadata_progress_gap_";
    private static final String KEY_CONTROL_HEIGHT_PREFIX = "control_height_";
    private static final String KEY_CONTROL_ICON_SCALE_PREFIX = "control_icon_scale_";
    private static final String KEY_CONTROL_SPREAD_PREFIX = "control_spread_";
    private static final String KEY_CONTROL_BOTTOM_INSET_PREFIX = "control_bottom_inset_";
    private static final String KEY_TOP_INSET_PREFIX = "top_inset_";
    private static final String KEY_CONTENT_INSET_PREFIX = "content_inset_";
    private static final String KEY_TOP_ROW_TEXT_SIZE_PREFIX = "top_row_text_size_";
    private static final String KEY_TITLE_TEXT_SIZE_PREFIX = "title_text_size_";
    private static final String KEY_SUBTITLE_TEXT_SIZE_PREFIX = "subtitle_text_size_";
    private static final String KEY_SUBTITLE_GAP_PREFIX = "subtitle_gap_";
    private static final String KEY_TIME_TEXT_SIZE_PREFIX = "time_text_size_";
    private static final String KEY_PROGRESS_GAP_PREFIX = "progress_gap_";
    private static final String KEY_PROGRESS_THICKNESS_PREFIX = "progress_thickness_";
    private static final String KEY_COVER_DIM_PRESET_PREFIX = "cover_dim_preset_";
    private static final String KEY_THUMBNAIL_SIZE_PREFIX = "thumbnail_size_";
    private static final String KEY_CARD_RADIUS_PREFIX = "card_radius_";
    private static final String KEY_BACKDROP_SOLID_PREFIX = "backdrop_solid_";
    private static final String KEY_BACKDROP_COLOR_PREFIX = "backdrop_color_";
    private static final String KEY_BACKDROP_ALPHA_PREFIX = "backdrop_alpha_";
    private static final String KEY_BACKDROP_OPAQUE_CONTROLS_PREFIX =
            "backdrop_opaque_controls_";
    private static final String KEY_BACKDROP_OPAQUE_TOP_ROW_PREFIX =
            "backdrop_opaque_top_row_";
    private static final String KEY_LEGACY_BACKDROP_SEPARATE_DAY_PREFIX =
            "backdrop_separate_day_";
    private static final String KEY_THEME_COLORS_MIGRATED = "theme_colors_migrated";
    private static final String KEY_NIGHT_PALETTE_MIGRATED = "night_palette_migrated";
    private static final String KEY_BACKDROP_DAY_COLOR_PREFIX = "backdrop_day_color_";
    private static final String KEY_BACKDROP_DAY_ALPHA_PREFIX = "backdrop_day_alpha_";
    private static final String KEY_BACKDROP_ARTWORK_ALPHA_PREFIX = "backdrop_artwork_alpha_";
    private static final String KEY_CONTENT_ALPHA_PREFIX = "content_alpha_";
    private static final String KEY_PALETTE_BACKGROUND_SUFFIX = "_background";
    private static final String KEY_PALETTE_TEXT_SUFFIX = "_text";
    private static final String KEY_PALETTE_ACCENT_SUFFIX = "_accent";
    private static final String KEY_COVER_DIM_PRESET_MIGRATED = "cover_dim_preset_migrated";
    static final int POSITION_UNSET = Integer.MIN_VALUE;
    static final int MIN_CARD_WIDTH_DP = 360;
    static final int MAX_CARD_WIDTH_DP = 900;
    static final int MIN_CARD_HEIGHT_DP = 220;
    static final int MAX_CARD_HEIGHT_DP = 900;
    static final int MIN_CARD_WIDTH_PX = 320;
    static final int MIN_CARD_HEIGHT_PX = 220;
    static final int MIN_METADATA_PROGRESS_GAP_DP = 4;
    static final int MAX_METADATA_PROGRESS_GAP_DP = 40;
    static final int MIN_CONTROL_PANEL_HEIGHT_DP = 64;
    static final int MAX_CONTROL_PANEL_HEIGHT_DP = 150;
    static final int MIN_CONTROL_ICON_SCALE_PERCENT = 60;
    static final int MAX_CONTROL_ICON_SCALE_PERCENT = 140;
    static final int DEFAULT_CONTROL_ICON_SCALE_PERCENT = 100;
    static final int MIN_CONTROL_SPREAD_PERCENT = 18;
    static final int MAX_CONTROL_SPREAD_PERCENT = 44;
    static final int DEFAULT_CONTROL_SPREAD_PERCENT = 33;
    static final int MAX_CONTROL_BOTTOM_INSET_DP = 60;
    static final int MIN_TOP_INSET_DP = 4;
    static final int MAX_TOP_INSET_DP = 36;
    static final int MIN_CONTENT_INSET_DP = 12;
    static final int MAX_CONTENT_INSET_DP = 60;
    static final int MIN_TOP_ROW_TEXT_SIZE_SP = 9;
    static final int MAX_TOP_ROW_TEXT_SIZE_SP = 28;
    static final int MIN_TITLE_TEXT_SIZE_SP = 16;
    static final int MAX_TITLE_TEXT_SIZE_SP = 44;
    static final int MIN_SUBTITLE_TEXT_SIZE_SP = 10;
    static final int MAX_SUBTITLE_TEXT_SIZE_SP = 30;
    static final int MAX_SUBTITLE_GAP_DP = 18;
    static final int MIN_TIME_TEXT_SIZE_SP = 9;
    static final int MAX_TIME_TEXT_SIZE_SP = 24;
    static final int MAX_PROGRESS_GAP_DP = 40;
    static final int MIN_PROGRESS_THICKNESS_DP = 2;
    static final int MAX_PROGRESS_THICKNESS_DP = 16;
    static final int MIN_THUMBNAIL_SIZE_DP = 48;
    static final int MAX_THUMBNAIL_SIZE_DP = 160;
    static final int DEFAULT_THUMBNAIL_SIZE_DP = 76;
    static final int MAX_CARD_RADIUS_DP = 40;
    /** Matches the stock OneOS HOME cards, so the Atlas widgets share one default. */
    static final int DEFAULT_CARD_RADIUS_DP = 24;
    static final int MIN_RADIO_FAVORITES_GRID_COLUMNS = 2;
    static final int MAX_RADIO_FAVORITES_GRID_COLUMNS = 4;
    static final int MIN_RADIO_FAVORITES_GRID_ROWS = 2;
    static final int MAX_RADIO_FAVORITES_GRID_ROWS = 4;
    static final int DEFAULT_RADIO_FAVORITES_GRID_COLUMNS = 2;
    static final int DEFAULT_RADIO_FAVORITES_GRID_ROWS = 2;
    static final int MIN_PLAYER_ACTIONS = 0;
    static final int MAX_PLAYER_ACTIONS = 5;
    static final int DEFAULT_PLAYER_ACTIONS = 2;
    private static final int NO_WIDGET = 0;
    private static final String KEY_PROFILE_PREFIX = "widget_profile_";
    private static final String PROFILE_MARKER = "exists";
    /** Look settings a widget keeps for itself; everything else is shared by the whole app. */
    private static final Set<String> PROFILE_KEYS = Set.of(KEY_CARD_STYLE, KEY_CARD_OPENS_PLAYER,
            KEY_RADIO_FAVORITES_COLUMNS, KEY_RADIO_FAVORITES_ROWS, KEY_PLAYER_ACTIONS_COUNT,
            KEY_WIDGET_THEME, KEY_THEME_SYNC_LAUNCHER, KEY_COLOR_THEME,
            KEY_COLOR_THEME_SEPARATE, KEY_COLOR_THEME_DAY, KEY_COLOR_THEME_NIGHT, KEY_SYNC_OPACITY,
            "day" + KEY_PALETTE_BACKGROUND_SUFFIX, "day" + KEY_PALETTE_TEXT_SUFFIX,
            "day" + KEY_PALETTE_ACCENT_SUFFIX, "night" + KEY_PALETTE_BACKGROUND_SUFFIX,
            "night" + KEY_PALETTE_TEXT_SUFFIX, "night" + KEY_PALETTE_ACCENT_SUFFIX);
    /** Look settings stored per card style, as the prefix followed by the style's number. */
    private static final List<String> PROFILE_STYLE_PREFIXES = List.of(
            KEY_METADATA_PROGRESS_GAP_PREFIX, KEY_CONTROL_HEIGHT_PREFIX,
            KEY_CONTROL_ICON_SCALE_PREFIX, KEY_CONTROL_SPREAD_PREFIX,
            KEY_CONTROL_BOTTOM_INSET_PREFIX, KEY_TOP_INSET_PREFIX, KEY_CONTENT_INSET_PREFIX,
            KEY_TOP_ROW_TEXT_SIZE_PREFIX, KEY_TITLE_TEXT_SIZE_PREFIX,
            KEY_SUBTITLE_TEXT_SIZE_PREFIX, KEY_SUBTITLE_GAP_PREFIX, KEY_TIME_TEXT_SIZE_PREFIX,
            KEY_PROGRESS_GAP_PREFIX, KEY_PROGRESS_THICKNESS_PREFIX, KEY_COVER_DIM_PRESET_PREFIX,
            KEY_THUMBNAIL_SIZE_PREFIX, KEY_CARD_RADIUS_PREFIX, KEY_BACKDROP_SOLID_PREFIX,
            KEY_BACKDROP_COLOR_PREFIX, KEY_BACKDROP_ALPHA_PREFIX,
            KEY_BACKDROP_OPAQUE_CONTROLS_PREFIX, KEY_BACKDROP_OPAQUE_TOP_ROW_PREFIX,
            KEY_BACKDROP_DAY_COLOR_PREFIX, KEY_BACKDROP_DAY_ALPHA_PREFIX,
            KEY_BACKDROP_ARTWORK_ALPHA_PREFIX, KEY_CONTENT_ALPHA_PREFIX);

    private final Context appContext;
    private final SharedPreferences preferences;
    private final int widgetId;

    Prefs(Context context) {
        Context app = context.getApplicationContext();
        appContext = app;
        Context storage = app.createDeviceProtectedStorageContext();
        migrateCredentialPreferencesWhenAvailable(app, storage);
        preferences = storage.getSharedPreferences(NAME, Context.MODE_PRIVATE);
        widgetId = NO_WIDGET;
        migrateCardSizePx();
        // Before this setting existed, the only available gradient was the strongest one.
        // A completely empty store is a new installation and gets the gentler default.
        migrateCoverDimPreset();
        migrateThemeColors();
        migrateNightPalette();
    }

    private Prefs(Prefs base, int widgetId) {
        appContext = base.appContext;
        preferences = base.preferences;
        this.widgetId = widgetId;
    }

    /**
     * The same settings as seen by one widget: its own look once it has a profile, and the shared
     * look (the overlay's, which is also the template for new widgets) until then.
     */
    Prefs forWidget(int id) {
        return new Prefs(this, id);
    }

    /** The shared settings, whichever widget this instance edits. */
    Prefs global() {
        return widgetId == NO_WIDGET ? this : new Prefs(this, NO_WIDGET);
    }

    boolean hasProfile() {
        return widgetId != NO_WIDGET
                && preferences.contains(profilePrefix(widgetId) + PROFILE_MARKER);
    }

    /** Detaches the widget from the template, keeping how it looks right now. */
    void ensureProfile() {
        if (widgetId == NO_WIDGET || hasProfile()) return;
        SharedPreferences.Editor editor = preferences.edit();
        putProfile(editor, widgetId, look());
        editor.apply();
    }

    void removeProfile() {
        if (widgetId == NO_WIDGET) return;
        SharedPreferences.Editor editor = preferences.edit();
        removeProfile(editor, widgetId);
        editor.apply();
    }

    /**
     * Archives the widget profile instead of erasing it immediately so an automatic rebind
     * after pm disable-user / pm enable can restore the widget's look.
     */
    void archiveProfile() {
        if (widgetId == NO_WIDGET || !hasProfile()) return;
        Map<String, Object> saved = look();
        SharedPreferences.Editor editor = preferences.edit();
        removeByPrefix(editor, archivedPrefix(widgetId));
        putWithPrefix(editor, archivedPrefix(widgetId), saved);
        editor.putLong(archivedPrefix(widgetId) + ARCHIVED_AT_SUFFIX, System.currentTimeMillis());
        removeProfile(editor, widgetId);
        pruneArchive(editor, widgetId);
        editor.apply();
    }

    /** A restored widget gets a new id from the launcher and keeps its look (active or archived). */
    void moveProfile(int oldId, int newId) {
        if (oldId == NO_WIDGET || newId == NO_WIDGET || oldId == newId || forWidget(newId).hasProfile()) return;
        Prefs old = forWidget(oldId);
        if (old.hasProfile()) {
            SharedPreferences.Editor editor = preferences.edit();
            putProfile(editor, newId, old.look());
            removeProfile(editor, oldId);
            removeByPrefix(editor, archivedPrefix(oldId));
            editor.apply();
            return;
        }
        String archive = archivedPrefix(oldId);
        if (!preferences.contains(archive + PROFILE_MARKER)) return;
        Map<String, Object> restored = readByPrefix(archive);
        SharedPreferences.Editor editor = preferences.edit();
        putProfile(editor, newId, restored);
        removeByPrefix(editor, archive);
        editor.apply();
    }

    /** Gives the listed widgets a copy of this look; the template and the overlay keep theirs. */
    void copyLookTo(int[] ids) {
        Map<String, Object> values = look();
        SharedPreferences.Editor editor = preferences.edit();
        for (int id : ids) {
            if (id != widgetId) putProfile(editor, id, values);
        }
        editor.apply();
    }

    /** Placed widgets in id order; null stands for a widget still following the template. */
    List<Map<String, Object>> widgetProfiles() {
        List<Map<String, Object>> profiles = new ArrayList<>();
        for (int id : AtlasMediaWidgetProvider.sortedIds(appContext)) {
            Prefs widget = forWidget(id);
            profiles.add(widget.hasProfile() ? widget.look() : null);
        }
        return profiles;
    }

    static boolean isProfileKey(String key) {
        if (PROFILE_KEYS.contains(key)) return true;
        for (String prefix : PROFILE_STYLE_PREFIXES) {
            if (key.length() > prefix.length() && key.startsWith(prefix)
                    && Character.isDigit(key.charAt(prefix.length()))) {
                return true;
            }
        }
        return false;
    }

    private Map<String, Object> look() {
        Map<String, Object> values = new LinkedHashMap<>();
        boolean own = hasProfile();
        String prefix = profilePrefix(widgetId);
        for (Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
            String key = entry.getKey();
            if (!own) {
                if (isProfileKey(key)) values.put(key, entry.getValue());
            } else if (key.startsWith(prefix) && !key.endsWith("_" + PROFILE_MARKER)) {
                values.put(key.substring(prefix.length()), entry.getValue());
            }
        }
        return values;
    }

    private static final String KEY_ARCHIVED_PREFIX = "widget_archived_";
    private static final String ARCHIVED_AT_SUFFIX = "_archived_at";
    private static final int MAX_ARCHIVED_PROFILES = 10;

    private static String profilePrefix(int id) {
        return KEY_PROFILE_PREFIX + id + "_";
    }

    private static String archivedPrefix(int id) {
        return KEY_ARCHIVED_PREFIX + id + "_";
    }

    private void putProfile(SharedPreferences.Editor editor, int id, Map<String, Object> values) {
        removeProfile(editor, id);
        putWithPrefix(editor, profilePrefix(id), values);
    }

    private void putWithPrefix(SharedPreferences.Editor editor, String prefix,
            Map<String, Object> values) {
        for (Map.Entry<String, Object> entry : values.entrySet()) {
            if (entry.getValue() instanceof Integer number) {
                editor.putInt(prefix + entry.getKey(), number);
            } else if (entry.getValue() instanceof Boolean flag) {
                editor.putBoolean(prefix + entry.getKey(), flag);
            } else if (entry.getValue() instanceof String text) {
                editor.putString(prefix + entry.getKey(), text);
            }
        }
        editor.putBoolean(prefix + PROFILE_MARKER, true);
    }

    private Map<String, Object> readByPrefix(String prefix) {
        Map<String, Object> values = new LinkedHashMap<>();
        for (Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
            String key = entry.getKey();
            if (key.startsWith(prefix) && !key.endsWith("_" + PROFILE_MARKER)
                    && !key.endsWith(ARCHIVED_AT_SUFFIX)) {
                values.put(key.substring(prefix.length()), entry.getValue());
            }
        }
        return values;
    }

    private void removeProfile(SharedPreferences.Editor editor, int id) {
        removeByPrefix(editor, profilePrefix(id));
    }

    private void removeByPrefix(SharedPreferences.Editor editor, String prefix) {
        for (String key : preferences.getAll().keySet()) {
            if (key.startsWith(prefix)) editor.remove(key);
        }
    }

    private void pruneArchive(SharedPreferences.Editor editor, int keepId) {
        Map<Integer, Long> timestamps = new LinkedHashMap<>();
        for (Map.Entry<String, ?> entry : preferences.getAll().entrySet()) {
            String key = entry.getKey();
            if (key.startsWith(KEY_ARCHIVED_PREFIX) && key.endsWith(ARCHIVED_AT_SUFFIX)
                    && entry.getValue() instanceof Long ts) {
                String middle = key.substring(KEY_ARCHIVED_PREFIX.length(),
                        key.length() - ARCHIVED_AT_SUFFIX.length());
                if (middle.endsWith("_")) middle = middle.substring(0, middle.length() - 1);
                try {
                    int id = Integer.parseInt(middle);
                    if (id != keepId) timestamps.put(id, ts);
                } catch (NumberFormatException ignored) {
                }
            }
        }
        if (timestamps.size() < MAX_ARCHIVED_PROFILES) return;
        List<Map.Entry<Integer, Long>> entries = new ArrayList<>(timestamps.entrySet());
        entries.sort(Map.Entry.comparingByValue());
        int toDrop = entries.size() - (MAX_ARCHIVED_PROFILES - 1);
        for (int i = 0; i < toDrop; i++) {
            removeByPrefix(editor, archivedPrefix(entries.get(i).getKey()));
        }
    }

    private String readKey(String key) {
        return hasProfile() && isProfileKey(key) ? profilePrefix(widgetId) + key : key;
    }

    private String writeKey(String key) {
        if (widgetId == NO_WIDGET || !isProfileKey(key)) return key;
        ensureProfile();
        return profilePrefix(widgetId) + key;
    }

    private SharedPreferences.Editor edit() {
        return widgetId == NO_WIDGET ? preferences.edit() : new ProfileEditor(preferences.edit());
    }

    /** Writes the look keys of an edited widget to its profile; other keys pass through. */
    private final class ProfileEditor implements SharedPreferences.Editor {
        private final SharedPreferences.Editor editor;

        ProfileEditor(SharedPreferences.Editor editor) {
            this.editor = editor;
        }

        @Override public SharedPreferences.Editor putString(String key, String value) {
            editor.putString(writeKey(key), value);
            return this;
        }

        @Override public SharedPreferences.Editor putStringSet(String key, Set<String> values) {
            editor.putStringSet(writeKey(key), values);
            return this;
        }

        @Override public SharedPreferences.Editor putInt(String key, int value) {
            editor.putInt(writeKey(key), value);
            return this;
        }

        @Override public SharedPreferences.Editor putLong(String key, long value) {
            editor.putLong(writeKey(key), value);
            return this;
        }

        @Override public SharedPreferences.Editor putFloat(String key, float value) {
            editor.putFloat(writeKey(key), value);
            return this;
        }

        @Override public SharedPreferences.Editor putBoolean(String key, boolean value) {
            editor.putBoolean(writeKey(key), value);
            return this;
        }

        @Override public SharedPreferences.Editor remove(String key) {
            editor.remove(writeKey(key));
            return this;
        }

        @Override public SharedPreferences.Editor clear() {
            throw new UnsupportedOperationException();
        }

        @Override public boolean commit() {
            return editor.commit();
        }

        @Override public void apply() {
            editor.apply();
        }
    }

    private static void migrateCredentialPreferencesWhenAvailable(Context credentialContext,
            Context deviceContext) {
        if (credentialMigrationAttempted) return;
        UserManager users = credentialContext.getSystemService(UserManager.class);
        if (users != null && !users.isUserUnlocked()) return;
        synchronized (MIGRATION_LOCK) {
            if (credentialMigrationAttempted) return;
            try {
                deviceContext.moveSharedPreferencesFrom(credentialContext, NAME);
            } catch (RuntimeException error) {
                AppLog.warn("Cannot migrate preferences to Direct Boot storage", error);
            }
            credentialMigrationAttempted = true;
        }
    }

    static final String KEY_DISPLAY_MODE = "display_mode";
    /** Device-local AppWidget IDs confirmed in the setup dialog; not part of backups. */
    private static final String KEY_CONFIGURED_WIDGET_IDS = "configured_widget_ids";

    boolean isWidgetMode() {
        return "widget".equals(getString(KEY_DISPLAY_MODE, "overlay"));
    }

    void setWidgetMode(boolean widget) {
        putString(KEY_DISPLAY_MODE, widget ? "widget" : "overlay");
    }

    boolean isWidgetConfigured(int id) {
        return preferences.getStringSet(KEY_CONFIGURED_WIDGET_IDS, java.util.Set.of())
                .contains(Integer.toString(id));
    }

    void setWidgetsConfigured(int[] ids, boolean configured) {
        java.util.Set<String> stored = new java.util.HashSet<>(preferences.getStringSet(
                KEY_CONFIGURED_WIDGET_IDS, java.util.Set.of()));
        for (int id : ids) {
            if (configured) stored.add(Integer.toString(id));
            else stored.remove(Integer.toString(id));
        }
        preferences.edit().putStringSet(KEY_CONFIGURED_WIDGET_IDS, stored).apply();
    }

    void observe(android.content.SharedPreferences.OnSharedPreferenceChangeListener listener) {
        preferences.registerOnSharedPreferenceChangeListener(listener);
    }

    void unobserve(android.content.SharedPreferences.OnSharedPreferenceChangeListener listener) {
        preferences.unregisterOnSharedPreferenceChangeListener(listener);
    }

    StatusBarScene.Format statusBarFormat() {
        return StatusBarScene.Format.fromPreference(getInt(KEY_STATUS_BAR_FORMAT,
                StatusBarScene.Format.DEFAULT.preferenceValue));
    }

    boolean getBoolean(String key, boolean fallback) {
        return preferences.getBoolean(readKey(key), fallback);
    }

    int freeformHideThresholdPercent() {
        return clamp(getInt(KEY_FREEFORM_HIDE_THRESHOLD_PERCENT,
                WindowVisibilityPolicy.DEFAULT_HIDE_THRESHOLD_PERCENT),
                WindowVisibilityPolicy.MIN_HIDE_THRESHOLD_PERCENT,
                WindowVisibilityPolicy.MAX_HIDE_THRESHOLD_PERCENT);
    }

    int getInt(String key, int fallback) {
        return preferences.getInt(readKey(key), fallback);
    }

    String getString(String key, String fallback) {
        return preferences.getString(readKey(key), fallback);
    }

    void putBoolean(String key, boolean value) {
        edit().putBoolean(key, value).apply();
    }

    void putInt(String key, int value) {
        edit().putInt(key, value).apply();
    }

    void putPosition(OverlayCorner corner, int offsetX, int offsetY) {
        edit()
                .putString(KEY_POSITION_CORNER, corner.preferenceValue)
                .putInt(KEY_POSITION_X, Math.max(0, offsetX))
                .putInt(KEY_POSITION_Y, Math.max(0, offsetY))
                .putInt(KEY_POSITION_CONTRACT_VERSION, POSITION_CONTRACT_VERSION)
                .apply();
    }

    void putString(String key, String value) {
        edit().putString(key, value).apply();
    }

    int cardWidthPx() {
        return Math.max(MIN_CARD_WIDTH_PX, getInt(KEY_CARD_WIDTH_PX,
                Ui.dp(appContext, CardStyle.DEFAULT.defaultWidthDp)));
    }

    int cardHeightPx() {
        return Math.max(MIN_CARD_HEIGHT_PX, getInt(KEY_CARD_HEIGHT_PX,
                Ui.dp(appContext, CardStyle.DEFAULT.defaultHeightDp)));
    }

    void putCardSizePx(int widthPx, int heightPx) {
        edit()
                .putInt(KEY_CARD_WIDTH_PX, Math.max(MIN_CARD_WIDTH_PX, widthPx))
                .putInt(KEY_CARD_HEIGHT_PX, Math.max(MIN_CARD_HEIGHT_PX, heightPx))
                .apply();
    }

    private void migrateCardSizePx() {
        if (preferences.contains(KEY_CARD_WIDTH_PX) && preferences.contains(KEY_CARD_HEIGHT_PX)) {
            return;
        }
        CardStyle style = CardStyle.fromPreference(getInt(KEY_CARD_STYLE,
                CardStyle.DEFAULT.preferenceValue));
        int widthDp = clamp(cardWidthDp(style), MIN_CARD_WIDTH_DP, MAX_CARD_WIDTH_DP);
        int heightDp = clamp(cardHeightDp(style), MIN_CARD_HEIGHT_DP, MAX_CARD_HEIGHT_DP);
        preferences.edit()
                .putInt(KEY_CARD_WIDTH_PX, Ui.dp(appContext, widthDp))
                .putInt(KEY_CARD_HEIGHT_PX, Ui.dp(appContext, heightDp))
                .apply();
    }

    int radioFavoritesColumns() {
        return clamp(getInt(KEY_RADIO_FAVORITES_COLUMNS,
                        DEFAULT_RADIO_FAVORITES_GRID_COLUMNS),
                MIN_RADIO_FAVORITES_GRID_COLUMNS, MAX_RADIO_FAVORITES_GRID_COLUMNS);
    }

    int radioFavoritesRows() {
        return clamp(getInt(KEY_RADIO_FAVORITES_ROWS,
                        DEFAULT_RADIO_FAVORITES_GRID_ROWS),
                MIN_RADIO_FAVORITES_GRID_ROWS, MAX_RADIO_FAVORITES_GRID_ROWS);
    }

    /** Tiles of the card's source chooser, in order; the stock five until the user edits them. */
    List<SourceTile> sourceTiles() {
        return SourceTile.decode(getString(KEY_SOURCE_TILES, null));
    }

    void putSourceTiles(List<SourceTile> tiles) {
        putString(KEY_SOURCE_TILES, SourceTile.encode(tiles));
    }

    /** How many of the active player's own buttons the card shows; 0 hides them. */
    int playerActionsCount() {
        return clamp(getInt(KEY_PLAYER_ACTIONS_COUNT, DEFAULT_PLAYER_ACTIONS),
                MIN_PLAYER_ACTIONS, MAX_PLAYER_ACTIONS);
    }

    void putPlayerActionsCount(int count) {
        edit().putInt(KEY_PLAYER_ACTIONS_COUNT,
                clamp(count, MIN_PLAYER_ACTIONS, MAX_PLAYER_ACTIONS)).apply();
    }

    /** Per-player visibility, order and transport button assignments. */
    PlayerActionFilter.Rules playerActionRules() {
        return new PlayerActionFilter.Rules(
                PlayerActionFilter.decode(getString(KEY_HIDDEN_PLAYER_ACTIONS, null)),
                PlayerActionFilter.decode(getString(KEY_PLAYER_ACTION_ORDER, null)),
                PlayerActionFilter.decode(getString(KEY_PLAYER_ACTION_IDS, null)),
                PlayerActionFilter.decode(getString(KEY_PLAYER_ACTION_PREVIOUS, null), 1),
                PlayerActionFilter.decode(getString(KEY_PLAYER_ACTION_NEXT, null), 1));
    }

    /**
     * Saves one player's rules against the ids it publishes now. Nothing hidden and the player's
     * own order clear the player instead.
     */
    void putPlayerActionRules(String packageName, List<String> published, List<String> hidden,
            List<String> order) {
        savePlayerActionRules(packageName, published, hidden, order, false);
    }

    void resetPlayerActions(String packageName) {
        savePlayerActionRules(packageName, List.of(), List.of(), List.of(), true);
    }

    void putPlayerArrow(PlayerActionFilter.Arrow arrow, String packageName, String id) {
        String key = arrow == PlayerActionFilter.Arrow.PREVIOUS
                ? KEY_PLAYER_ACTION_PREVIOUS : KEY_PLAYER_ACTION_NEXT;
        Map<String, List<String>> bindings = PlayerActionFilter.decode(getString(key, null), 1);
        edit().putString(key, PlayerActionFilter.encode(withPlayer(bindings, packageName,
                id.isEmpty() ? null : List.of(id)))).apply();
    }

    private void savePlayerActionRules(String packageName, List<String> published,
            List<String> hidden, List<String> order, boolean resetArrows) {
        PlayerActionFilter.Rules rules = playerActionRules();
        boolean configured = !hidden.isEmpty() || !order.equals(published);
        SharedPreferences.Editor editor = edit()
                .putString(KEY_HIDDEN_PLAYER_ACTIONS, PlayerActionFilter.encode(
                        withPlayer(rules.hidden, packageName, configured ? hidden : null)))
                .putString(KEY_PLAYER_ACTION_ORDER, PlayerActionFilter.encode(
                        withPlayer(rules.order, packageName, configured ? order : null)))
                .putString(KEY_PLAYER_ACTION_IDS, PlayerActionFilter.encode(
                        withPlayer(rules.published, packageName, configured ? published : null)));
        if (resetArrows) {
            editor.putString(KEY_PLAYER_ACTION_PREVIOUS, PlayerActionFilter.encode(
                    withPlayer(rules.previous, packageName, null)));
            editor.putString(KEY_PLAYER_ACTION_NEXT, PlayerActionFilter.encode(
                    withPlayer(rules.next, packageName, null)));
        }
        editor.apply();
    }

    private static Map<String, List<String>> withPlayer(Map<String, List<String>> current,
            String packageName, List<String> ids) {
        Map<String, List<String>> lists = new LinkedHashMap<>(current);
        lists.remove(packageName);
        if (ids != null) {
            if (lists.size() >= PlayerActionFilter.MAX_PLAYERS) {
                lists.remove(lists.keySet().iterator().next());
            }
            lists.put(packageName, List.copyOf(ids));
        }
        return lists;
    }

    void putRadioFavoritesGrid(int columns, int rows) {
        edit()
                .putInt(KEY_RADIO_FAVORITES_COLUMNS, clamp(columns,
                        MIN_RADIO_FAVORITES_GRID_COLUMNS, MAX_RADIO_FAVORITES_GRID_COLUMNS))
                .putInt(KEY_RADIO_FAVORITES_ROWS, clamp(rows,
                        MIN_RADIO_FAVORITES_GRID_ROWS, MAX_RADIO_FAVORITES_GRID_ROWS))
                .apply();
    }

    int cardWidthDp(CardStyle style) {
        return getInt(KEY_CARD_WIDTH_PREFIX + style.preferenceValue, style.defaultWidthDp);
    }

    int cardHeightDp(CardStyle style) {
        return getInt(KEY_CARD_HEIGHT_PREFIX + style.preferenceValue, style.defaultHeightDp);
    }

    void putCardSize(CardStyle style, int widthDp, int heightDp) {
        edit()
                .putInt(KEY_CARD_WIDTH_PREFIX + style.preferenceValue, widthDp)
                .putInt(KEY_CARD_HEIGHT_PREFIX + style.preferenceValue, heightDp)
                .apply();
    }

    int controlPanelHeightDp(CardStyle style) {
        return clamp(getInt(KEY_CONTROL_HEIGHT_PREFIX + style.preferenceValue,
                style.defaultControlPanelHeightDp), MIN_CONTROL_PANEL_HEIGHT_DP,
                MAX_CONTROL_PANEL_HEIGHT_DP);
    }

    int controlIconScalePercent(CardStyle style) {
        return clamp(getInt(KEY_CONTROL_ICON_SCALE_PREFIX + style.preferenceValue,
                DEFAULT_CONTROL_ICON_SCALE_PERCENT), MIN_CONTROL_ICON_SCALE_PERCENT,
                MAX_CONTROL_ICON_SCALE_PERCENT);
    }

    int controlSpreadPercent(CardStyle style) {
        return clamp(getInt(KEY_CONTROL_SPREAD_PREFIX + style.preferenceValue,
                DEFAULT_CONTROL_SPREAD_PERCENT), MIN_CONTROL_SPREAD_PERCENT,
                MAX_CONTROL_SPREAD_PERCENT);
    }

    int controlBottomInsetDp(CardStyle style) {
        return clamp(getInt(KEY_CONTROL_BOTTOM_INSET_PREFIX + style.preferenceValue, 0),
                0, MAX_CONTROL_BOTTOM_INSET_DP);
    }

    CoverDimPreset coverDimPreset(CardStyle style) {
        return CoverDimPreset.fromPreference(getInt(
                KEY_COVER_DIM_PRESET_PREFIX + style.preferenceValue,
                CoverDimPreset.DEFAULT.preferenceValue));
    }

    void putCoverDimPreset(CardStyle style, CoverDimPreset preset) {
        putInt(KEY_COVER_DIM_PRESET_PREFIX + style.preferenceValue, preset.preferenceValue);
    }

    CardBackdrop backdrop(CardStyle style) {
        int color = getInt(KEY_BACKDROP_COLOR_PREFIX + style.preferenceValue,
                CardBackdrop.THEME_COLOR);
        int alpha = getInt(KEY_BACKDROP_ALPHA_PREFIX + style.preferenceValue,
                CardBackdrop.DEFAULT_ALPHA);
        return new CardBackdrop(
                getBoolean(KEY_BACKDROP_SOLID_PREFIX + style.preferenceValue, false),
                color,
                alpha,
                getBoolean(KEY_BACKDROP_OPAQUE_CONTROLS_PREFIX + style.preferenceValue, false),
                getBoolean(KEY_BACKDROP_OPAQUE_TOP_ROW_PREFIX + style.preferenceValue, false),
                getInt(KEY_BACKDROP_DAY_COLOR_PREFIX + style.preferenceValue, color),
                getInt(KEY_BACKDROP_DAY_ALPHA_PREFIX + style.preferenceValue, alpha),
                getInt(KEY_BACKDROP_ARTWORK_ALPHA_PREFIX + style.preferenceValue, 255),
                getInt(KEY_CONTENT_ALPHA_PREFIX + style.preferenceValue, 255));
    }

    int widgetTheme() {
        int value = getInt(KEY_WIDGET_THEME, CardTheme.AUTO);
        return value >= CardTheme.AUTO && value <= CardTheme.NIGHT ? value : CardTheme.AUTO;
    }

    boolean themeSyncLauncher() {
        return getBoolean(KEY_THEME_SYNC_LAUNCHER, true);
    }

    void putThemeSyncLauncher(boolean enabled) {
        putBoolean(KEY_THEME_SYNC_LAUNCHER, enabled);
    }

    AtlasTheme colorTheme() {
        return AtlasTheme.fromId(getString(KEY_COLOR_THEME, AtlasTheme.ATLAS.id));
    }

    AtlasTheme colorTheme(boolean night) {
        String fallback = getString(KEY_COLOR_THEME, AtlasTheme.ATLAS.id);
        if (colorThemeSeparateDayNight()) {
            return AtlasTheme.fromId(getString(
                    night ? KEY_COLOR_THEME_NIGHT : KEY_COLOR_THEME_DAY, fallback));
        }
        return AtlasTheme.fromId(fallback);
    }

    void putColorTheme(AtlasTheme theme) {
        putString(KEY_COLOR_THEME, (theme == null ? AtlasTheme.ATLAS : theme).id);
    }

    void putColorTheme(AtlasTheme theme, boolean night) {
        String id = (theme == null ? AtlasTheme.ATLAS : theme).id;
        if (colorThemeSeparateDayNight()) {
            putString(night ? KEY_COLOR_THEME_NIGHT : KEY_COLOR_THEME_DAY, id);
        } else {
            putString(KEY_COLOR_THEME, id);
        }
    }

    boolean colorThemeSeparateDayNight() {
        return getBoolean(KEY_COLOR_THEME_SEPARATE, false);
    }

    void putColorThemeSeparateDayNight(boolean separate, boolean activeNight) {
        SharedPreferences.Editor editor = edit().putBoolean(KEY_COLOR_THEME_SEPARATE, separate);
        if (separate) {
            String current = colorTheme().id;
            if (!preferences.contains(readKey(KEY_COLOR_THEME_DAY))) {
                editor.putString(KEY_COLOR_THEME_DAY, current);
            }
            if (!preferences.contains(readKey(KEY_COLOR_THEME_NIGHT))) {
                editor.putString(KEY_COLOR_THEME_NIGHT, current);
            }
        } else {
            editor.putString(KEY_COLOR_THEME, colorTheme(activeNight).id);
        }
        editor.apply();
    }

    boolean syncOpacity() {
        return getBoolean(KEY_SYNC_OPACITY, true);
    }

    void putSyncOpacity(boolean enabled) {
        putBoolean(KEY_SYNC_OPACITY, enabled);
    }

    boolean saveLauncherSync(String themeId, int themeMode, int widgetOpacity) {
        return saveLauncherSync(themeId, themeId, themeId, themeMode,
                widgetOpacity, widgetOpacity, widgetOpacity);
    }

    boolean saveLauncherSync(String themeId, String dayThemeId, String nightThemeId,
            int themeMode, int widgetOpacity, int dayWidgetOpacity, int nightWidgetOpacity) {
        String normalizedTheme = AtlasTheme.fromId(themeId).id;
        String normalizedDay = AtlasTheme.fromId(dayThemeId != null ? dayThemeId : normalizedTheme).id;
        String normalizedNight = AtlasTheme.fromId(nightThemeId != null ? nightThemeId : normalizedTheme).id;
        int normalizedMode = themeMode >= CardTheme.AUTO && themeMode <= CardTheme.NIGHT
                ? themeMode : CardTheme.AUTO;
        int normalizedOpacity = widgetOpacity < 0 ? -1 : Math.min(100, widgetOpacity);
        int normalizedDayOpacity = dayWidgetOpacity < 0 ? -1 : Math.min(100, dayWidgetOpacity);
        int normalizedNightOpacity = nightWidgetOpacity < 0 ? -1 : Math.min(100, nightWidgetOpacity);
        boolean changed = !preferences.getBoolean(KEY_LAUNCHER_SYNC_KNOWN, false)
                || !normalizedTheme.equals(preferences.getString(
                        KEY_LAUNCHER_SYNC_THEME_ID, AtlasTheme.ATLAS.id))
                || !normalizedDay.equals(preferences.getString(
                        KEY_LAUNCHER_SYNC_THEME_ID_DAY, AtlasTheme.ATLAS.id))
                || !normalizedNight.equals(preferences.getString(
                        KEY_LAUNCHER_SYNC_THEME_ID_NIGHT, AtlasTheme.ATLAS.id))
                || normalizedMode != preferences.getInt(
                        KEY_LAUNCHER_SYNC_THEME_MODE, CardTheme.AUTO)
                || normalizedOpacity != preferences.getInt(
                        KEY_LAUNCHER_SYNC_WIDGET_OPACITY, -1)
                || normalizedDayOpacity != preferences.getInt(
                        KEY_LAUNCHER_SYNC_WIDGET_OPACITY_DAY, -2)
                || normalizedNightOpacity != preferences.getInt(
                        KEY_LAUNCHER_SYNC_WIDGET_OPACITY_NIGHT, -2);
        if (changed) {
            preferences.edit()
                    .putBoolean(KEY_LAUNCHER_SYNC_KNOWN, true)
                    .putString(KEY_LAUNCHER_SYNC_THEME_ID, normalizedTheme)
                    .putString(KEY_LAUNCHER_SYNC_THEME_ID_DAY, normalizedDay)
                    .putString(KEY_LAUNCHER_SYNC_THEME_ID_NIGHT, normalizedNight)
                    .putInt(KEY_LAUNCHER_SYNC_THEME_MODE, normalizedMode)
                    .putInt(KEY_LAUNCHER_SYNC_WIDGET_OPACITY, normalizedOpacity)
                    .putInt(KEY_LAUNCHER_SYNC_WIDGET_OPACITY_DAY, normalizedDayOpacity)
                    .putInt(KEY_LAUNCHER_SYNC_WIDGET_OPACITY_NIGHT, normalizedNightOpacity)
                    .apply();
        }
        return changed;
    }

    AtlasTheme.Palette syncedPalette(boolean night) {
        String raw = preferences.getString(
                night ? KEY_LAUNCHER_SYNC_PALETTE_NIGHT : KEY_LAUNCHER_SYNC_PALETTE_DAY, null);
        return decodePalette(raw);
    }

    boolean saveLauncherPalette(boolean night, AtlasTheme.Palette palette) {
        String key = night ? KEY_LAUNCHER_SYNC_PALETTE_NIGHT : KEY_LAUNCHER_SYNC_PALETTE_DAY;
        String encoded = encodePalette(palette);
        String previous = preferences.getString(key, null);
        if (encoded == null ? previous == null : encoded.equals(previous)) {
            return false;
        }
        SharedPreferences.Editor editor = preferences.edit();
        if (encoded == null) {
            editor.remove(key);
        } else {
            editor.putString(key, encoded);
        }
        editor.apply();
        return true;
    }

    private static String encodePalette(AtlasTheme.Palette p) {
        if (p == null) {
            return null;
        }
        return p.card + "," + p.raised + "," + p.stroke + "," + p.strokeAlpha
                + "," + p.text + "," + p.textSecondary + "," + p.accent
                + "," + p.softTile + "," + p.softContent + "," + p.defaultOpacity;
    }

    private static AtlasTheme.Palette decodePalette(String raw) {
        if (raw == null || raw.isEmpty()) {
            return null;
        }
        String[] parts = raw.split(",");
        if (parts.length != 10) {
            return null;
        }
        try {
            return new AtlasTheme.Palette(
                    Integer.parseInt(parts[0]), Integer.parseInt(parts[1]), Integer.parseInt(parts[2]),
                    Integer.parseInt(parts[3]), Integer.parseInt(parts[4]), Integer.parseInt(parts[5]),
                    Integer.parseInt(parts[6]), Integer.parseInt(parts[7]), Integer.parseInt(parts[8]),
                    Integer.parseInt(parts[9]));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    boolean hasLauncherSync() {
        return preferences.getBoolean(KEY_LAUNCHER_SYNC_KNOWN, false);
    }

    AtlasTheme syncedColorTheme() {
        return AtlasTheme.fromId(preferences.getString(
                KEY_LAUNCHER_SYNC_THEME_ID, AtlasTheme.ATLAS.id));
    }

    AtlasTheme syncedColorTheme(boolean night) {
        String fallback = preferences.getString(KEY_LAUNCHER_SYNC_THEME_ID, AtlasTheme.ATLAS.id);
        return AtlasTheme.fromId(preferences.getString(
                night ? KEY_LAUNCHER_SYNC_THEME_ID_NIGHT : KEY_LAUNCHER_SYNC_THEME_ID_DAY,
                fallback));
    }

    int syncedThemeMode() {
        int value = preferences.getInt(KEY_LAUNCHER_SYNC_THEME_MODE, CardTheme.AUTO);
        return value >= CardTheme.AUTO && value <= CardTheme.NIGHT ? value : CardTheme.AUTO;
    }

    int syncedWidgetOpacity() {
        int value = preferences.getInt(KEY_LAUNCHER_SYNC_WIDGET_OPACITY, -1);
        return value < 0 ? -1 : Math.min(100, value);
    }

    int syncedWidgetOpacity(boolean night) {
        String key = night ? KEY_LAUNCHER_SYNC_WIDGET_OPACITY_NIGHT
                : KEY_LAUNCHER_SYNC_WIDGET_OPACITY_DAY;
        int value = preferences.contains(key)
                ? preferences.getInt(key, -1)
                : preferences.getInt(KEY_LAUNCHER_SYNC_WIDGET_OPACITY, -1);
        return value < 0 ? -1 : Math.min(100, value);
    }

    CardColors cardColors() {
        return new CardColors(palette(false), palette(true));
    }

    private CardPalette palette(boolean night) {
        CardPalette defaults = CardPalette.defaults(night);
        String prefix = paletteKey(night);
        return defaults.with(
                getInt(prefix + KEY_PALETTE_BACKGROUND_SUFFIX, defaults.background),
                getInt(prefix + KEY_PALETTE_TEXT_SUFFIX, defaults.text),
                getInt(prefix + KEY_PALETTE_ACCENT_SUFFIX, defaults.accent));
    }

    void putCardColors(CardColors value) {
        putCardColors(edit(), value).apply();
    }

    private static SharedPreferences.Editor putCardColors(SharedPreferences.Editor editor,
            CardColors value) {
        for (CardPalette palette : new CardPalette[]{value.day, value.night}) {
            String prefix = paletteKey(palette.night);
            editor.putInt(prefix + KEY_PALETTE_BACKGROUND_SUFFIX, palette.background)
                    .putInt(prefix + KEY_PALETTE_TEXT_SUFFIX, palette.text)
                    .putInt(prefix + KEY_PALETTE_ACCENT_SUFFIX, palette.accent);
        }
        return editor;
    }

    private static String paletteKey(boolean night) {
        return night ? "night" : "day";
    }

    private static void putBackdrop(SharedPreferences.Editor editor, CardStyle style,
            CardBackdrop value) {
        editor.putBoolean(KEY_BACKDROP_SOLID_PREFIX + style.preferenceValue, value.solid)
                .putInt(KEY_BACKDROP_COLOR_PREFIX + style.preferenceValue, value.color)
                .putInt(KEY_BACKDROP_ALPHA_PREFIX + style.preferenceValue, value.alpha)
                .putBoolean(KEY_BACKDROP_OPAQUE_CONTROLS_PREFIX + style.preferenceValue,
                        value.opaqueControls)
                .putBoolean(KEY_BACKDROP_OPAQUE_TOP_ROW_PREFIX + style.preferenceValue,
                        value.opaqueTopRow)
                .putInt(KEY_BACKDROP_DAY_COLOR_PREFIX + style.preferenceValue, value.dayColor)
                .putInt(KEY_BACKDROP_DAY_ALPHA_PREFIX + style.preferenceValue, value.dayAlpha)
                .putInt(KEY_BACKDROP_ARTWORK_ALPHA_PREFIX + style.preferenceValue,
                        value.artworkAlpha)
                .putInt(KEY_CONTENT_ALPHA_PREFIX + style.preferenceValue, value.contentAlpha);
    }

    /**
     * Saving any card colour stores the whole palette, defaults included, so the night defaults
     * from before the launcher palette would otherwise read as colours the user picked.
     */
    private void migrateNightPalette() {
        if (preferences.contains(KEY_NIGHT_PALETTE_MIGRATED)) return;
        SharedPreferences.Editor editor = preferences.edit()
                .putBoolean(KEY_NIGHT_PALETTE_MIGRATED, true);
        String prefix = paletteKey(true);
        if (preferences.getInt(prefix + KEY_PALETTE_BACKGROUND_SUFFIX, -1) == 0x1D2228) {
            editor.remove(prefix + KEY_PALETTE_BACKGROUND_SUFFIX);
        }
        if (preferences.getInt(prefix + KEY_PALETTE_TEXT_SUFFIX, -1) == 0xF5F5F5) {
            editor.remove(prefix + KEY_PALETTE_TEXT_SUFFIX);
        }
        editor.apply();
    }

    /**
     * Earlier versions stored the graphite backdrop as a plain colour and had one colour set:
     * the old default becomes «по теме», and a picked colour stays in both modes.
     */
    private void migrateThemeColors() {
        if (preferences.contains(KEY_THEME_COLORS_MIGRATED)) return;
        SharedPreferences.Editor editor = preferences.edit()
                .putBoolean(KEY_THEME_COLORS_MIGRATED, true);
        for (CardStyle style : CardStyle.values()) {
            String key = KEY_BACKDROP_COLOR_PREFIX + style.preferenceValue;
            if (preferences.contains(key)) {
                int color = CardBackdrop.fromLegacyColor(preferences.getInt(key,
                        CardBackdrop.LEGACY_DEFAULT_COLOR));
                editor.putInt(key, color)
                        .putInt(KEY_BACKDROP_DAY_COLOR_PREFIX + style.preferenceValue, color);
            }
            String alpha = KEY_BACKDROP_ALPHA_PREFIX + style.preferenceValue;
            if (preferences.contains(alpha)) {
                editor.putInt(KEY_BACKDROP_DAY_ALPHA_PREFIX + style.preferenceValue,
                        preferences.getInt(alpha, CardBackdrop.DEFAULT_ALPHA));
            }
            editor.remove(KEY_LEGACY_BACKDROP_SEPARATE_DAY_PREFIX + style.preferenceValue);
        }
        editor.apply();
    }

    private void migrateCoverDimPreset() {
        if (preferences.contains(KEY_COVER_DIM_PRESET_MIGRATED)) return;
        boolean existingInstallation = !preferences.getAll().isEmpty();
        SharedPreferences.Editor editor = preferences.edit()
                .putBoolean(KEY_COVER_DIM_PRESET_MIGRATED, true);
        if (existingInstallation) {
            for (CardStyle style : CardStyle.values()) {
                String key = KEY_COVER_DIM_PRESET_PREFIX + style.preferenceValue;
                if (!preferences.contains(key)) {
                    editor.putInt(key, CoverDimPreset.MAXIMUM.preferenceValue);
                }
            }
        }
        editor.apply();
    }

    void putControlLayout(CardStyle style, int heightDp, int iconScalePercent,
            int spreadPercent, int bottomInsetDp) {
        edit()
                .putInt(KEY_CONTROL_HEIGHT_PREFIX + style.preferenceValue,
                        clamp(heightDp, MIN_CONTROL_PANEL_HEIGHT_DP,
                                MAX_CONTROL_PANEL_HEIGHT_DP))
                .putInt(KEY_CONTROL_ICON_SCALE_PREFIX + style.preferenceValue,
                        clamp(iconScalePercent, MIN_CONTROL_ICON_SCALE_PERCENT,
                                MAX_CONTROL_ICON_SCALE_PERCENT))
                .putInt(KEY_CONTROL_SPREAD_PREFIX + style.preferenceValue,
                        clamp(spreadPercent, MIN_CONTROL_SPREAD_PERCENT,
                                MAX_CONTROL_SPREAD_PERCENT))
                .putInt(KEY_CONTROL_BOTTOM_INSET_PREFIX + style.preferenceValue,
                        clamp(bottomInsetDp, 0, MAX_CONTROL_BOTTOM_INSET_DP))
                .apply();
    }

    WidgetAppearance appearance(CardStyle style) {
        WidgetAppearance defaults = WidgetAppearance.defaults(style);
        return new WidgetAppearance(
                ranged(KEY_METADATA_PROGRESS_GAP_PREFIX, style,
                        defaults.metadataProgressGapDp,
                        MIN_METADATA_PROGRESS_GAP_DP, MAX_METADATA_PROGRESS_GAP_DP),
                controlPanelHeightDp(style),
                controlIconScalePercent(style),
                controlSpreadPercent(style),
                controlBottomInsetDp(style),
                ranged(KEY_TOP_INSET_PREFIX, style, defaults.topInsetDp,
                        MIN_TOP_INSET_DP, MAX_TOP_INSET_DP),
                ranged(KEY_CONTENT_INSET_PREFIX, style, defaults.contentInsetDp,
                        MIN_CONTENT_INSET_DP, MAX_CONTENT_INSET_DP),
                ranged(KEY_TOP_ROW_TEXT_SIZE_PREFIX, style, defaults.topRowTextSizeSp,
                        MIN_TOP_ROW_TEXT_SIZE_SP, MAX_TOP_ROW_TEXT_SIZE_SP),
                ranged(KEY_TITLE_TEXT_SIZE_PREFIX, style, defaults.titleTextSizeSp,
                        MIN_TITLE_TEXT_SIZE_SP, MAX_TITLE_TEXT_SIZE_SP),
                ranged(KEY_SUBTITLE_TEXT_SIZE_PREFIX, style, defaults.subtitleTextSizeSp,
                        MIN_SUBTITLE_TEXT_SIZE_SP, MAX_SUBTITLE_TEXT_SIZE_SP),
                ranged(KEY_SUBTITLE_GAP_PREFIX, style, defaults.subtitleGapDp,
                        0, MAX_SUBTITLE_GAP_DP),
                ranged(KEY_TIME_TEXT_SIZE_PREFIX, style, defaults.timeTextSizeSp,
                        MIN_TIME_TEXT_SIZE_SP, MAX_TIME_TEXT_SIZE_SP),
                ranged(KEY_PROGRESS_GAP_PREFIX, style, defaults.progressGapDp,
                        0, MAX_PROGRESS_GAP_DP),
                ranged(KEY_PROGRESS_THICKNESS_PREFIX, style, defaults.progressThicknessDp,
                        MIN_PROGRESS_THICKNESS_DP, MAX_PROGRESS_THICKNESS_DP),
                coverDimPreset(style),
                ranged(KEY_THUMBNAIL_SIZE_PREFIX, style, defaults.thumbnailSizeDp,
                        MIN_THUMBNAIL_SIZE_DP, MAX_THUMBNAIL_SIZE_DP),
                backdrop(style),
                ranged(KEY_CARD_RADIUS_PREFIX, style, defaults.cornerRadiusDp,
                        0, MAX_CARD_RADIUS_DP));
    }

    void putAppearance(CardStyle style, WidgetAppearance value) {
        SharedPreferences.Editor editor = edit();
        putBackdrop(editor, style, value.backdrop);
        editor
                .putInt(KEY_METADATA_PROGRESS_GAP_PREFIX + style.preferenceValue,
                        clamp(value.metadataProgressGapDp,
                                MIN_METADATA_PROGRESS_GAP_DP,
                                MAX_METADATA_PROGRESS_GAP_DP))
                .putInt(KEY_CONTROL_HEIGHT_PREFIX + style.preferenceValue,
                        clamp(value.controlPanelHeightDp, MIN_CONTROL_PANEL_HEIGHT_DP,
                                MAX_CONTROL_PANEL_HEIGHT_DP))
                .putInt(KEY_CONTROL_ICON_SCALE_PREFIX + style.preferenceValue,
                        clamp(value.controlIconScalePercent, MIN_CONTROL_ICON_SCALE_PERCENT,
                                MAX_CONTROL_ICON_SCALE_PERCENT))
                .putInt(KEY_CONTROL_SPREAD_PREFIX + style.preferenceValue,
                        clamp(value.controlSpreadPercent, MIN_CONTROL_SPREAD_PERCENT,
                                MAX_CONTROL_SPREAD_PERCENT))
                .putInt(KEY_CONTROL_BOTTOM_INSET_PREFIX + style.preferenceValue,
                        clamp(value.controlBottomInsetDp, 0, MAX_CONTROL_BOTTOM_INSET_DP))
                .putInt(KEY_TOP_INSET_PREFIX + style.preferenceValue,
                        clamp(value.topInsetDp, MIN_TOP_INSET_DP, MAX_TOP_INSET_DP))
                .putInt(KEY_CONTENT_INSET_PREFIX + style.preferenceValue,
                        clamp(value.contentInsetDp, MIN_CONTENT_INSET_DP,
                                MAX_CONTENT_INSET_DP))
                .putInt(KEY_TOP_ROW_TEXT_SIZE_PREFIX + style.preferenceValue,
                        clamp(value.topRowTextSizeSp, MIN_TOP_ROW_TEXT_SIZE_SP,
                                MAX_TOP_ROW_TEXT_SIZE_SP))
                .putInt(KEY_TITLE_TEXT_SIZE_PREFIX + style.preferenceValue,
                        clamp(value.titleTextSizeSp, MIN_TITLE_TEXT_SIZE_SP,
                                MAX_TITLE_TEXT_SIZE_SP))
                .putInt(KEY_SUBTITLE_TEXT_SIZE_PREFIX + style.preferenceValue,
                        clamp(value.subtitleTextSizeSp, MIN_SUBTITLE_TEXT_SIZE_SP,
                                MAX_SUBTITLE_TEXT_SIZE_SP))
                .putInt(KEY_SUBTITLE_GAP_PREFIX + style.preferenceValue,
                        clamp(value.subtitleGapDp, 0, MAX_SUBTITLE_GAP_DP))
                .putInt(KEY_TIME_TEXT_SIZE_PREFIX + style.preferenceValue,
                        clamp(value.timeTextSizeSp, MIN_TIME_TEXT_SIZE_SP,
                                MAX_TIME_TEXT_SIZE_SP))
                .putInt(KEY_PROGRESS_GAP_PREFIX + style.preferenceValue,
                        clamp(value.progressGapDp, 0, MAX_PROGRESS_GAP_DP))
                .putInt(KEY_PROGRESS_THICKNESS_PREFIX + style.preferenceValue,
                        clamp(value.progressThicknessDp, MIN_PROGRESS_THICKNESS_DP,
                                MAX_PROGRESS_THICKNESS_DP))
                .putInt(KEY_COVER_DIM_PRESET_PREFIX + style.preferenceValue,
                        value.coverDimPreset.preferenceValue)
                .putInt(KEY_THUMBNAIL_SIZE_PREFIX + style.preferenceValue,
                        clamp(value.thumbnailSizeDp, MIN_THUMBNAIL_SIZE_DP,
                                MAX_THUMBNAIL_SIZE_DP))
                .putInt(KEY_CARD_RADIUS_PREFIX + style.preferenceValue,
                        clamp(value.cornerRadiusDp, 0, MAX_CARD_RADIUS_DP))
                .apply();
    }

    boolean replacePortableSettings(SettingsBackup.Data data) {
        SharedPreferences.Editor editor = preferences.edit()
                .putString(KEY_DISPLAY_MODE, data.widgetMode ? "widget" : "overlay")
                .putBoolean(KEY_AUTO_START, data.autoStart)
                .putBoolean(KEY_RADIO_CITY_FAVORITES, data.radioCityFavorites)
                .putBoolean(KEY_RADIO_SAVED_NAVIGATION, data.radioSavedNavigation)
                .putBoolean(KEY_RADIO_FAVORITES_NAVIGATION,
                        data.radioFavoritesNavigation)
                .putInt(KEY_RADIO_FAVORITES_COLUMNS, data.favoriteColumns)
                .putInt(KEY_RADIO_FAVORITES_ROWS, data.favoriteRows)
                .putInt(KEY_PLAYER_ACTIONS_COUNT, data.playerActionsCount)
                .putString(KEY_HIDDEN_PLAYER_ACTIONS,
                        PlayerActionFilter.encode(data.playerActionRules.hidden))
                .putString(KEY_PLAYER_ACTION_ORDER,
                        PlayerActionFilter.encode(data.playerActionRules.order))
                .putString(KEY_PLAYER_ACTION_IDS,
                        PlayerActionFilter.encode(data.playerActionRules.published))
                .putString(KEY_PLAYER_ACTION_PREVIOUS,
                        PlayerActionFilter.encode(data.playerActionRules.previous))
                .putString(KEY_PLAYER_ACTION_NEXT,
                        PlayerActionFilter.encode(data.playerActionRules.next))
                .putBoolean(KEY_DRAG_HANDLE_VISIBLE, data.dragHandleVisible)
                .putBoolean(KEY_STATUS_BAR_MEDIA, data.statusBarMedia)
                .putBoolean(KEY_CARD_OPENS_PLAYER, data.cardOpensPlayer)
                .putInt(KEY_WIDGET_THEME, data.widgetTheme)
                .putBoolean(KEY_THEME_SYNC_LAUNCHER, data.themeSyncLauncher)
                .putString(KEY_COLOR_THEME, data.colorTheme.id)
                .putBoolean(KEY_COLOR_THEME_SEPARATE, data.colorThemeSeparate)
                .putString(KEY_COLOR_THEME_DAY, data.colorThemeDay.id)
                .putString(KEY_COLOR_THEME_NIGHT, data.colorThemeNight.id)
                .putBoolean(KEY_SYNC_OPACITY, data.syncOpacity)
                .putString(KEY_SOURCE_TILES, SourceTile.encode(data.sourceTiles))
                .putBoolean(KEY_PLAYER_ICONS_MONO, data.playerIconsMono)
                .putInt(KEY_STATUS_BAR_FORMAT, data.statusBarFormat.preferenceValue)
                .putInt(KEY_FREEFORM_HIDE_THRESHOLD_PERCENT, data.freeformHideThresholdPercent)
                .putInt(KEY_APP_UI_SCALE_TENTHS, data.appUiScaleTenths)
                .putInt(KEY_CARD_STYLE, data.selectedStyle.preferenceValue);
        if (data.positionX == null) {
            editor.remove(KEY_POSITION_X).remove(KEY_POSITION_Y).remove(KEY_POSITION_CORNER)
                    .putInt(KEY_POSITION_CONTRACT_VERSION, POSITION_CONTRACT_VERSION);
        } else {
            editor.putInt(KEY_POSITION_X, data.positionX)
                    .putInt(KEY_POSITION_Y, data.positionY);
            if (data.positionCorner == null) {
                editor.remove(KEY_POSITION_CORNER)
                        .putInt(KEY_POSITION_CONTRACT_VERSION, 0);
            } else {
                editor.putString(KEY_POSITION_CORNER, data.positionCorner.preferenceValue)
                        .putInt(KEY_POSITION_CONTRACT_VERSION, POSITION_CONTRACT_VERSION);
            }
        }
        if (data.cardWidthPx == null) {
            SettingsBackup.StyleData legacy = data.style(data.selectedStyle);
            editor.putInt(KEY_CARD_WIDTH_PX, Ui.dp(appContext, legacy.widthDp))
                    .putInt(KEY_CARD_HEIGHT_PX, Ui.dp(appContext, legacy.heightDp));
        } else {
            editor.putInt(KEY_CARD_WIDTH_PX, Math.max(MIN_CARD_WIDTH_PX, data.cardWidthPx))
                    .putInt(KEY_CARD_HEIGHT_PX, Math.max(MIN_CARD_HEIGHT_PX, data.cardHeightPx));
        }
        putStyle(editor, CardStyle.COMPACT, data.compact);
        putStyle(editor, CardStyle.SQUARE, data.square);
        putCardColors(editor, data.colors);
        for (String key : preferences.getAll().keySet()) {
            if (key.startsWith(KEY_PROFILE_PREFIX)) editor.remove(key);
        }
        int[] ids = AtlasMediaWidgetProvider.sortedIds(appContext);
        for (int index = 0; index < ids.length && index < data.widgetProfiles.size(); index++) {
            Map<String, Object> profile = data.widgetProfiles.get(index);
            if (profile != null) putProfile(editor, ids[index], profile);
        }
        return editor.commit();
    }

    private static void putStyle(SharedPreferences.Editor editor, CardStyle style,
            SettingsBackup.StyleData data) {
        WidgetAppearance value = data.appearance;
        String suffix = Integer.toString(style.preferenceValue);
        editor.putInt(KEY_CARD_WIDTH_PREFIX + suffix, data.widthDp)
                .putInt(KEY_CARD_HEIGHT_PREFIX + suffix, data.heightDp)
                .putInt(KEY_METADATA_PROGRESS_GAP_PREFIX + suffix,
                        value.metadataProgressGapDp)
                .putInt(KEY_CONTROL_HEIGHT_PREFIX + suffix, value.controlPanelHeightDp)
                .putInt(KEY_CONTROL_ICON_SCALE_PREFIX + suffix, value.controlIconScalePercent)
                .putInt(KEY_CONTROL_SPREAD_PREFIX + suffix, value.controlSpreadPercent)
                .putInt(KEY_CONTROL_BOTTOM_INSET_PREFIX + suffix, value.controlBottomInsetDp)
                .putInt(KEY_TOP_INSET_PREFIX + suffix, value.topInsetDp)
                .putInt(KEY_CONTENT_INSET_PREFIX + suffix, value.contentInsetDp)
                .putInt(KEY_TOP_ROW_TEXT_SIZE_PREFIX + suffix, value.topRowTextSizeSp)
                .putInt(KEY_TITLE_TEXT_SIZE_PREFIX + suffix, value.titleTextSizeSp)
                .putInt(KEY_SUBTITLE_TEXT_SIZE_PREFIX + suffix, value.subtitleTextSizeSp)
                .putInt(KEY_SUBTITLE_GAP_PREFIX + suffix, value.subtitleGapDp)
                .putInt(KEY_TIME_TEXT_SIZE_PREFIX + suffix, value.timeTextSizeSp)
                .putInt(KEY_PROGRESS_GAP_PREFIX + suffix, value.progressGapDp)
                .putInt(KEY_PROGRESS_THICKNESS_PREFIX + suffix, value.progressThicknessDp)
                .putInt(KEY_COVER_DIM_PRESET_PREFIX + suffix,
                        value.coverDimPreset.preferenceValue)
                .putInt(KEY_THUMBNAIL_SIZE_PREFIX + suffix, value.thumbnailSizeDp)
                .putInt(KEY_CARD_RADIUS_PREFIX + suffix, value.cornerRadiusDp);
        putBackdrop(editor, style, value.backdrop);
    }

    private int ranged(String prefix, CardStyle style, int fallback, int min, int max) {
        return clamp(getInt(prefix + style.preferenceValue, fallback), min, max);
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
