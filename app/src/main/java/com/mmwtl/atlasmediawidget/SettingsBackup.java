package com.mmwtl.atlasmediawidget;

import android.content.Context;
import android.content.pm.PackageManager;
import android.net.Uri;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class SettingsBackup {
    static final String FILE_NAME = "AtlasMediaWidget-settings.json";
    private static final String FORMAT = "atlas-media-widget-settings";
    private static final int SCHEMA_VERSION = 17;
    private static final int MIN_SCHEMA_VERSION = 1;
    private static final String BACKDROP_THEME = "theme";
    private static final int MAX_FILE_BYTES = 256 * 1024;
    private static final int MAX_WIDGET_PROFILES = 32;

    static final class Data {
        /** Look of the placed widgets by position; null follows the shared look. */
        List<Map<String, Object>> widgetProfiles = List.of();
        /** The shared widget theme, {@link CardTheme#AUTO} in files without it. */
        int widgetTheme = CardTheme.AUTO;
        /** Whether colour theme and widget opacity sync with AtlasLauncher. */
        boolean themeSyncLauncher = true;
        /** Selected local colour theme, {@link AtlasTheme#ATLAS} in files without it. */
        AtlasTheme colorTheme = AtlasTheme.ATLAS;
        /** Whether day and night use separate local colour themes. */
        boolean colorThemeSeparate;
        AtlasTheme colorThemeDay = AtlasTheme.ATLAS;
        AtlasTheme colorThemeNight = AtlasTheme.ATLAS;
        /** Whether card opacity is taken from AtlasLauncher when sync is active. */
        boolean syncOpacity = true;
        boolean radioCityFavorites;
        /** Tiles of the source chooser, {@link SourceTile#DEFAULT} in files without them. */
        List<SourceTile> sourceTiles = SourceTile.DEFAULT;
        /** One-tone player icons; colour icons in files without the setting. */
        boolean playerIconsMono;
        final int freeformHideThresholdPercent;
        final boolean widgetMode;
        final boolean autoStart;
        final boolean radioSavedNavigation;
        final boolean radioFavoritesNavigation;
        final int favoriteColumns;
        final int favoriteRows;
        final int playerActionsCount;
        final PlayerActionFilter.Rules playerActionRules;
        final boolean dragHandleVisible;
        final boolean statusBarMedia;
        final boolean cardOpensPlayer;
        final StatusBarScene.Format statusBarFormat;
        final int appUiScaleTenths;
        final CardStyle selectedStyle;
        final Integer positionX;
        final Integer positionY;
        final OverlayCorner positionCorner;
        final Integer cardWidthPx;
        final Integer cardHeightPx;
        final StyleData compact;
        final StyleData square;
        final CardColors colors;

        Data(boolean autoStart, boolean radioSavedNavigation, boolean dragHandleVisible,
                int appUiScaleTenths,
                CardStyle selectedStyle, Integer positionX, Integer positionY,
                StyleData compact, StyleData square) throws IOException {
            this(autoStart, radioSavedNavigation, dragHandleVisible, appUiScaleTenths,
                    selectedStyle, positionX, positionY, null, compact, square,
                    null, null, Prefs.DEFAULT_RADIO_FAVORITES_GRID_COLUMNS,
                    Prefs.DEFAULT_RADIO_FAVORITES_GRID_ROWS, false);
        }

        Data(boolean autoStart, boolean radioSavedNavigation, boolean dragHandleVisible,
                int appUiScaleTenths,
                CardStyle selectedStyle, Integer positionX, Integer positionY,
                StyleData compact, StyleData square, int favoriteColumns, int favoriteRows)
                throws IOException {
            this(autoStart, radioSavedNavigation, dragHandleVisible, appUiScaleTenths,
                    selectedStyle, positionX, positionY, null, compact, square,
                    null, null, favoriteColumns, favoriteRows, false);
        }

        Data(boolean autoStart, boolean radioSavedNavigation, boolean dragHandleVisible,
                int appUiScaleTenths,
                CardStyle selectedStyle, Integer positionX, Integer positionY,
                StyleData compact, StyleData square, int favoriteColumns, int favoriteRows,
                boolean radioFavoritesNavigation) throws IOException {
            this(autoStart, radioSavedNavigation, dragHandleVisible, appUiScaleTenths,
                    selectedStyle, positionX, positionY, null, compact, square,
                    null, null, favoriteColumns, favoriteRows, radioFavoritesNavigation);
        }

        Data(boolean autoStart, boolean radioSavedNavigation, boolean dragHandleVisible,
                int appUiScaleTenths,
                CardStyle selectedStyle, Integer positionX, Integer positionY,
                OverlayCorner positionCorner,
                StyleData compact, StyleData square, int favoriteColumns, int favoriteRows,
                boolean radioFavoritesNavigation) throws IOException {
            this(autoStart, radioSavedNavigation, dragHandleVisible, appUiScaleTenths,
                    selectedStyle, positionX, positionY, positionCorner, compact, square,
                    null, null, favoriteColumns, favoriteRows, radioFavoritesNavigation);
        }

        Data(boolean autoStart, boolean radioSavedNavigation, boolean dragHandleVisible,
                int appUiScaleTenths,
                CardStyle selectedStyle, Integer positionX, Integer positionY,
                OverlayCorner positionCorner,
                StyleData compact, StyleData square, Integer cardWidthPx, Integer cardHeightPx,
                int favoriteColumns, int favoriteRows,
                boolean radioFavoritesNavigation) throws IOException {
            this(autoStart, radioSavedNavigation, dragHandleVisible, appUiScaleTenths,
                    selectedStyle, positionX, positionY, positionCorner, compact, square,
                    cardWidthPx, cardHeightPx, favoriteColumns, favoriteRows,
                    radioFavoritesNavigation, WindowVisibilityPolicy.DEFAULT_HIDE_THRESHOLD_PERCENT);
        }

        Data(boolean autoStart, boolean radioSavedNavigation, boolean dragHandleVisible,
                int appUiScaleTenths,
                CardStyle selectedStyle, Integer positionX, Integer positionY,
                OverlayCorner positionCorner,
                StyleData compact, StyleData square, Integer cardWidthPx, Integer cardHeightPx,
                int favoriteColumns, int favoriteRows,
                boolean radioFavoritesNavigation, int freeformHideThresholdPercent) throws IOException {
            this(autoStart, radioSavedNavigation, dragHandleVisible, appUiScaleTenths,
                    selectedStyle, positionX, positionY, positionCorner, compact, square,
                    cardWidthPx, cardHeightPx, favoriteColumns, favoriteRows,
                    radioFavoritesNavigation, freeformHideThresholdPercent, false);
        }

        Data(boolean autoStart, boolean radioSavedNavigation, boolean dragHandleVisible,
                int appUiScaleTenths, CardStyle selectedStyle, Integer positionX, Integer positionY,
                OverlayCorner positionCorner, StyleData compact, StyleData square,
                Integer cardWidthPx, Integer cardHeightPx, int favoriteColumns, int favoriteRows,
                boolean radioFavoritesNavigation, int freeformHideThresholdPercent,
                boolean widgetMode) throws IOException {
            this(autoStart, radioSavedNavigation, dragHandleVisible, appUiScaleTenths,
                    selectedStyle, positionX, positionY, positionCorner, compact, square,
                    cardWidthPx, cardHeightPx, favoriteColumns, favoriteRows,
                    radioFavoritesNavigation, freeformHideThresholdPercent, widgetMode,
                    Prefs.DEFAULT_PLAYER_ACTIONS, PlayerActionFilter.Rules.NONE);
        }

        Data(boolean autoStart, boolean radioSavedNavigation, boolean dragHandleVisible,
                int appUiScaleTenths, CardStyle selectedStyle, Integer positionX, Integer positionY,
                OverlayCorner positionCorner, StyleData compact, StyleData square,
                Integer cardWidthPx, Integer cardHeightPx, int favoriteColumns, int favoriteRows,
                boolean radioFavoritesNavigation, int freeformHideThresholdPercent,
                boolean widgetMode, int playerActionsCount,
                PlayerActionFilter.Rules playerActionRules) throws IOException {
            this(autoStart, radioSavedNavigation, dragHandleVisible, appUiScaleTenths,
                    selectedStyle, positionX, positionY, positionCorner, compact, square,
                    cardWidthPx, cardHeightPx, favoriteColumns, favoriteRows,
                    radioFavoritesNavigation, freeformHideThresholdPercent, widgetMode,
                    playerActionsCount, playerActionRules, false,
                    StatusBarScene.Format.DEFAULT);
        }

        Data(boolean autoStart, boolean radioSavedNavigation, boolean dragHandleVisible,
                int appUiScaleTenths, CardStyle selectedStyle, Integer positionX, Integer positionY,
                OverlayCorner positionCorner, StyleData compact, StyleData square,
                Integer cardWidthPx, Integer cardHeightPx, int favoriteColumns, int favoriteRows,
                boolean radioFavoritesNavigation, int freeformHideThresholdPercent,
                boolean widgetMode, int playerActionsCount,
                PlayerActionFilter.Rules playerActionRules, boolean statusBarMedia,
                StatusBarScene.Format statusBarFormat) throws IOException {
            this(autoStart, radioSavedNavigation, dragHandleVisible, appUiScaleTenths,
                    selectedStyle, positionX, positionY, positionCorner, compact, square,
                    cardWidthPx, cardHeightPx, favoriteColumns, favoriteRows,
                    radioFavoritesNavigation, freeformHideThresholdPercent, widgetMode,
                    playerActionsCount, playerActionRules, statusBarMedia, statusBarFormat, true);
        }

        Data(boolean autoStart, boolean radioSavedNavigation, boolean dragHandleVisible,
                int appUiScaleTenths, CardStyle selectedStyle, Integer positionX, Integer positionY,
                OverlayCorner positionCorner, StyleData compact, StyleData square,
                Integer cardWidthPx, Integer cardHeightPx, int favoriteColumns, int favoriteRows,
                boolean radioFavoritesNavigation, int freeformHideThresholdPercent,
                boolean widgetMode, int playerActionsCount,
                PlayerActionFilter.Rules playerActionRules, boolean statusBarMedia,
                StatusBarScene.Format statusBarFormat, boolean cardOpensPlayer)
                throws IOException {
            this(autoStart, radioSavedNavigation, dragHandleVisible, appUiScaleTenths,
                    selectedStyle, positionX, positionY, positionCorner, compact, square,
                    cardWidthPx, cardHeightPx, favoriteColumns, favoriteRows,
                    radioFavoritesNavigation, freeformHideThresholdPercent, widgetMode,
                    playerActionsCount, playerActionRules, statusBarMedia, statusBarFormat,
                    cardOpensPlayer, CardColors.DEFAULT);
        }

        Data(boolean autoStart, boolean radioSavedNavigation, boolean dragHandleVisible,
                int appUiScaleTenths, CardStyle selectedStyle, Integer positionX, Integer positionY,
                OverlayCorner positionCorner, StyleData compact, StyleData square,
                Integer cardWidthPx, Integer cardHeightPx, int favoriteColumns, int favoriteRows,
                boolean radioFavoritesNavigation, int freeformHideThresholdPercent,
                boolean widgetMode, int playerActionsCount,
                PlayerActionFilter.Rules playerActionRules, boolean statusBarMedia,
                StatusBarScene.Format statusBarFormat, boolean cardOpensPlayer,
                CardColors colors) throws IOException {
            if (colors == null) throw invalid("Не указаны цвета карточки");
            this.colors = colors;
            this.widgetMode = widgetMode;
            this.statusBarMedia = statusBarMedia;
            this.cardOpensPlayer = cardOpensPlayer;
            if (statusBarFormat == null) throw invalid("Не указан формат строки состояния");
            this.statusBarFormat = statusBarFormat;
            if (playerActionRules == null) throw invalid("Не указаны настройки кнопок плеера");
            this.playerActionRules = playerActionRules;
            this.playerActionsCount = requireRange("settings.playerActionsCount",
                    playerActionsCount, Prefs.MIN_PLAYER_ACTIONS, Prefs.MAX_PLAYER_ACTIONS);
            this.freeformHideThresholdPercent = requireRange(
                    "settings.freeformHideThresholdPercent", freeformHideThresholdPercent,
                    WindowVisibilityPolicy.MIN_HIDE_THRESHOLD_PERCENT,
                    WindowVisibilityPolicy.MAX_HIDE_THRESHOLD_PERCENT);
            this.autoStart = autoStart;
            this.radioSavedNavigation = radioSavedNavigation;
            this.radioFavoritesNavigation = radioFavoritesNavigation;
            this.favoriteColumns = requireRange("settings.favoriteColumns", favoriteColumns,
                    Prefs.MIN_RADIO_FAVORITES_GRID_COLUMNS,
                    Prefs.MAX_RADIO_FAVORITES_GRID_COLUMNS);
            this.favoriteRows = requireRange("settings.favoriteRows", favoriteRows,
                    Prefs.MIN_RADIO_FAVORITES_GRID_ROWS,
                    Prefs.MAX_RADIO_FAVORITES_GRID_ROWS);
            this.dragHandleVisible = dragHandleVisible;
            this.appUiScaleTenths = requireRange("settings.uiScaleTenths", appUiScaleTenths,
                    ScaledActivity.MIN_SCALE_TENTHS, ScaledActivity.MAX_SCALE_TENTHS);
            if (selectedStyle == null) throw invalid("Не указан формат карточки");
            this.selectedStyle = selectedStyle;
            if ((positionX == null) != (positionY == null)) {
                throw invalid("Положение overlay должно содержать обе координаты");
            }
            if (positionX != null && (positionX == Prefs.POSITION_UNSET
                    || positionY == Prefs.POSITION_UNSET)) {
                throw invalid("Недопустимое положение overlay");
            }
            this.positionX = positionX;
            this.positionY = positionY;
            if (positionCorner != null && positionX == null) {
                throw invalid("Угол overlay задан без положения");
            }
            if (positionCorner != null && (positionX < 0 || positionY < 0)) {
                throw invalid("Отступы overlay должны быть неотрицательными");
            }
            this.positionCorner = positionCorner;
            if ((cardWidthPx == null) != (cardHeightPx == null)) {
                throw invalid("Размер карточки должен содержать обе координаты");
            }
            if (cardWidthPx != null && (cardWidthPx < Prefs.MIN_CARD_WIDTH_PX
                    || cardHeightPx < Prefs.MIN_CARD_HEIGHT_PX)) {
                throw invalid("Недопустимый px-размер карточки");
            }
            this.cardWidthPx = cardWidthPx;
            this.cardHeightPx = cardHeightPx;
            if (compact == null || square == null) {
                throw invalid("Отсутствуют настройки одного из форматов карточки");
            }
            this.compact = compact.validated("compact");
            this.square = square.validated("square");
        }

        StyleData style(CardStyle style) {
            return style == CardStyle.COMPACT ? compact : square;
        }
    }

    static final class StyleData {
        final int widthDp;
        final int heightDp;
        final WidgetAppearance appearance;

        StyleData(int widthDp, int heightDp, WidgetAppearance appearance) {
            this.widthDp = widthDp;
            this.heightDp = heightDp;
            this.appearance = appearance;
        }

        private StyleData validated(String path) throws IOException {
            requireRange(path + ".widthDp", widthDp,
                    Prefs.MIN_CARD_WIDTH_DP, Prefs.MAX_CARD_WIDTH_DP);
            requireRange(path + ".heightDp", heightDp,
                    Prefs.MIN_CARD_HEIGHT_DP, Prefs.MAX_CARD_HEIGHT_DP);
            if (appearance == null) throw invalid("Нет параметров внешнего вида: " + path);
            requireRange(path + ".metadataProgressGapDp",
                    appearance.metadataProgressGapDp,
                    Prefs.MIN_METADATA_PROGRESS_GAP_DP,
                    Prefs.MAX_METADATA_PROGRESS_GAP_DP);
            requireRange(path + ".controlPanelHeightDp", appearance.controlPanelHeightDp,
                    Prefs.MIN_CONTROL_PANEL_HEIGHT_DP, Prefs.MAX_CONTROL_PANEL_HEIGHT_DP);
            requireRange(path + ".controlIconScalePercent", appearance.controlIconScalePercent,
                    Prefs.MIN_CONTROL_ICON_SCALE_PERCENT, Prefs.MAX_CONTROL_ICON_SCALE_PERCENT);
            requireRange(path + ".controlSpreadPercent", appearance.controlSpreadPercent,
                    Prefs.MIN_CONTROL_SPREAD_PERCENT, Prefs.MAX_CONTROL_SPREAD_PERCENT);
            requireRange(path + ".controlBottomInsetDp", appearance.controlBottomInsetDp,
                    0, Prefs.MAX_CONTROL_BOTTOM_INSET_DP);
            requireRange(path + ".topInsetDp", appearance.topInsetDp,
                    Prefs.MIN_TOP_INSET_DP, Prefs.MAX_TOP_INSET_DP);
            requireRange(path + ".contentInsetDp", appearance.contentInsetDp,
                    Prefs.MIN_CONTENT_INSET_DP, Prefs.MAX_CONTENT_INSET_DP);
            requireRange(path + ".topRowTextSizeSp", appearance.topRowTextSizeSp,
                    Prefs.MIN_TOP_ROW_TEXT_SIZE_SP, Prefs.MAX_TOP_ROW_TEXT_SIZE_SP);
            requireRange(path + ".titleTextSizeSp", appearance.titleTextSizeSp,
                    Prefs.MIN_TITLE_TEXT_SIZE_SP, Prefs.MAX_TITLE_TEXT_SIZE_SP);
            requireRange(path + ".subtitleTextSizeSp", appearance.subtitleTextSizeSp,
                    Prefs.MIN_SUBTITLE_TEXT_SIZE_SP, Prefs.MAX_SUBTITLE_TEXT_SIZE_SP);
            requireRange(path + ".subtitleGapDp", appearance.subtitleGapDp,
                    0, Prefs.MAX_SUBTITLE_GAP_DP);
            requireRange(path + ".timeTextSizeSp", appearance.timeTextSizeSp,
                    Prefs.MIN_TIME_TEXT_SIZE_SP, Prefs.MAX_TIME_TEXT_SIZE_SP);
            requireRange(path + ".progressGapDp", appearance.progressGapDp,
                    0, Prefs.MAX_PROGRESS_GAP_DP);
            requireRange(path + ".progressThicknessDp", appearance.progressThicknessDp,
                    Prefs.MIN_PROGRESS_THICKNESS_DP, Prefs.MAX_PROGRESS_THICKNESS_DP);
            requireRange(path + ".thumbnailSizeDp", appearance.thumbnailSizeDp,
                    Prefs.MIN_THUMBNAIL_SIZE_DP, Prefs.MAX_THUMBNAIL_SIZE_DP);
            requireRange(path + ".cornerRadiusDp", appearance.cornerRadiusDp,
                    0, Prefs.MAX_CARD_RADIUS_DP);
            if (appearance.coverDimPreset == null) {
                throw invalid("Нет пресета затемнения обложки: " + path);
            }
            return this;
        }
    }

    private SettingsBackup() {}

    static Data capture(Prefs editedPrefs) throws IOException {
        Prefs prefs = editedPrefs.global();
        int x = prefs.getInt(Prefs.KEY_POSITION_X, Prefs.POSITION_UNSET);
        int y = prefs.getInt(Prefs.KEY_POSITION_Y, Prefs.POSITION_UNSET);
        Integer positionX = x == Prefs.POSITION_UNSET || y == Prefs.POSITION_UNSET ? null : x;
        Integer positionY = positionX == null ? null : y;
        Data data = new Data(
                prefs.getBoolean(Prefs.KEY_AUTO_START, false),
                prefs.getBoolean(Prefs.KEY_RADIO_SAVED_NAVIGATION, false),
                prefs.getBoolean(Prefs.KEY_DRAG_HANDLE_VISIBLE, true),
                clamp(prefs.getInt(Prefs.KEY_APP_UI_SCALE_TENTHS,
                                ScaledActivity.DEFAULT_SCALE_TENTHS),
                        ScaledActivity.MIN_SCALE_TENTHS, ScaledActivity.MAX_SCALE_TENTHS),
                CardStyle.fromPreference(prefs.getInt(Prefs.KEY_CARD_STYLE,
                        CardStyle.DEFAULT.preferenceValue)),
                positionX,
                positionY,
                OverlayCorner.fromPreference(prefs.getString(Prefs.KEY_POSITION_CORNER, null)),
                captureStyle(prefs, CardStyle.COMPACT),
                captureStyle(prefs, CardStyle.SQUARE),
                prefs.cardWidthPx(), prefs.cardHeightPx(),
                prefs.radioFavoritesColumns(), prefs.radioFavoritesRows(),
                prefs.getBoolean(Prefs.KEY_RADIO_FAVORITES_NAVIGATION, false),
                prefs.freeformHideThresholdPercent(), prefs.isWidgetMode(),
                prefs.playerActionsCount(), prefs.playerActionRules(),
                prefs.getBoolean(Prefs.KEY_STATUS_BAR_MEDIA, false), prefs.statusBarFormat(),
                prefs.getBoolean(Prefs.KEY_CARD_OPENS_PLAYER, true), prefs.cardColors());
        data.radioCityFavorites = prefs.getBoolean(Prefs.KEY_RADIO_CITY_FAVORITES, false);
        data.widgetProfiles = prefs.widgetProfiles();
        data.widgetTheme = prefs.widgetTheme();
        data.themeSyncLauncher = prefs.themeSyncLauncher();
        data.colorTheme = prefs.colorTheme();
        data.colorThemeSeparate = prefs.colorThemeSeparateDayNight();
        data.colorThemeDay = prefs.colorTheme(false);
        data.colorThemeNight = prefs.colorTheme(true);
        data.syncOpacity = prefs.syncOpacity();
        data.sourceTiles = prefs.sourceTiles();
        data.playerIconsMono = prefs.getBoolean(Prefs.KEY_PLAYER_ICONS_MONO, false);
        return data;
    }

    static String encode(Context context, Prefs prefs) throws IOException {
        return encode(capture(prefs), appVersion(context));
    }

    static Data read(Context context, Uri uri) throws IOException {
        if (uri == null) throw invalid("Файл не выбран");
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            if (input == null) throw invalid("Не удалось открыть файл");
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8 * 1024];
            int total = 0;
            int count;
            while ((count = input.read(buffer)) != -1) {
                total += count;
                if (total > MAX_FILE_BYTES) {
                    throw invalid("JSON настроек больше 256 КБ");
                }
                output.write(buffer, 0, count);
            }
            return decode(new String(output.toByteArray(), StandardCharsets.UTF_8));
        }
    }

    static String encode(Data data, String appVersion) throws IOException {
        try {
            JSONObject root = new JSONObject();
            root.put("format", FORMAT);
            root.put("schemaVersion", SCHEMA_VERSION);
            root.put("appVersion", appVersion == null ? "" : appVersion);
            JSONObject settings = new JSONObject();
            settings.put("widgetMode", data.widgetMode);
            settings.put("freeformHideThresholdPercent", data.freeformHideThresholdPercent);
            settings.put("autoStart", data.autoStart);
            settings.put("radioSavedNavigation", data.radioSavedNavigation);
            settings.put("radioFavoritesNavigation", data.radioFavoritesNavigation);
            settings.put("radioCityFavorites", data.radioCityFavorites);
            settings.put("favoriteColumns", data.favoriteColumns);
            settings.put("favoriteRows", data.favoriteRows);
            settings.put("playerActionsCount", data.playerActionsCount);
            settings.put("hiddenPlayerActions",
                    PlayerActionFilter.toJson(data.playerActionRules.hidden));
            settings.put("playerActionOrder",
                    PlayerActionFilter.toJson(data.playerActionRules.order));
            settings.put("playerActionIds",
                    PlayerActionFilter.toJson(data.playerActionRules.published));
            settings.put("playerActionPrevious",
                    PlayerActionFilter.toJson(data.playerActionRules.previous));
            settings.put("playerActionNext",
                    PlayerActionFilter.toJson(data.playerActionRules.next));
            settings.put("dragHandleVisible", data.dragHandleVisible);
            settings.put("statusBarMedia", data.statusBarMedia);
            settings.put("statusBarFormat", data.statusBarFormat.preferenceValue);
            settings.put("cardOpensPlayer", data.cardOpensPlayer);
            settings.put("widgetTheme", data.widgetTheme);
            settings.put("themeSyncLauncher", data.themeSyncLauncher);
            settings.put("colorTheme", data.colorTheme.id);
            settings.put("colorThemeSeparate", data.colorThemeSeparate);
            settings.put("colorThemeDay", data.colorThemeDay.id);
            settings.put("colorThemeNight", data.colorThemeNight.id);
            settings.put("syncOpacity", data.syncOpacity);
            JSONArray tiles = new JSONArray();
            for (SourceTile tile : data.sourceTiles) tiles.put(tile.wire());
            settings.put("sourceTiles", tiles);
            settings.put("playerIconsMono", data.playerIconsMono);
            settings.put("uiScaleTenths", data.appUiScaleTenths);
            settings.put("selectedCardStyle", styleName(data.selectedStyle));
            if (data.positionX == null) {
                settings.put("overlayPosition", JSONObject.NULL);
            } else {
                JSONObject position = new JSONObject()
                        .put("x", data.positionX)
                        .put("y", data.positionY);
                if (data.positionCorner == null) {
                    position.put("legacyAbsolute", true);
                } else {
                    position.put("corner", data.positionCorner.preferenceValue);
                }
                settings.put("overlayPosition", position);
            }
            if (data.cardWidthPx != null) {
                settings.put("cardSizePx", new JSONObject()
                        .put("widthPx", data.cardWidthPx)
                        .put("heightPx", data.cardHeightPx));
            }
            settings.put("dayPalette", encodePalette(data.colors.day));
            settings.put("nightPalette", encodePalette(data.colors.night));
            settings.put("cardStyles", new JSONObject()
                    .put("compact", encodeStyle(data.compact))
                    .put("square", encodeStyle(data.square)));
            settings.put("widgetProfiles", encodeWidgetProfiles(data.widgetProfiles));
            root.put("settings", settings);
            return root.toString(2) + '\n';
        } catch (JSONException error) {
            throw new IOException("Не удалось сформировать JSON настроек", error);
        }
    }

    static Data decode(String json) throws IOException {
        try {
            if (json != null && !json.isEmpty() && json.charAt(0) == '\ufeff') {
                json = json.substring(1);
            }
            JSONObject root = new JSONObject(json == null ? "" : json);
            if (!FORMAT.equals(requireString(root, "format", "format"))) {
                throw invalid("Это не файл настроек Atlas Media Widget");
            }
            int version = requireInt(root, "schemaVersion", "schemaVersion");
            if (version < MIN_SCHEMA_VERSION || version > SCHEMA_VERSION) {
                throw invalid("Неподдерживаемая версия JSON: " + version);
            }
            JSONObject settings = requireObject(root, "settings", "settings");
            JSONObject styles = requireObject(settings, "cardStyles", "settings.cardStyles");
            Object positionValue = requireValue(settings, "overlayPosition",
                    "settings.overlayPosition");
            Integer x = null;
            Integer y = null;
            OverlayCorner corner = null;
            Integer cardWidthPx = null;
            Integer cardHeightPx = null;
            if (positionValue != JSONObject.NULL) {
                if (!(positionValue instanceof JSONObject position)) {
                    throw invalid("settings.overlayPosition должен быть объектом или null");
                }
                x = requireInt(position, "x", "settings.overlayPosition.x");
                y = requireInt(position, "y", "settings.overlayPosition.y");
                if (version >= 8 && !position.has("legacyAbsolute")) {
                    corner = OverlayCorner.fromPreference(requireString(position, "corner",
                            "settings.overlayPosition.corner"));
                    if (corner == null) throw invalid("Неизвестный угол overlay");
                } else if (version >= 8 && !requireBoolean(position, "legacyAbsolute",
                        "settings.overlayPosition.legacyAbsolute")) {
                    throw invalid("Некорректный режим положения overlay");
                }
            }
            if (version >= 9 && settings.has("cardSizePx")) {
                JSONObject cardSize = requireObject(settings, "cardSizePx",
                        "settings.cardSizePx");
                cardWidthPx = requireInt(cardSize, "widthPx", "settings.cardSizePx.widthPx");
                cardHeightPx = requireInt(cardSize, "heightPx", "settings.cardSizePx.heightPx");
            }
            Data data = new Data(
                    requireBoolean(settings, "autoStart", "settings.autoStart"),
                    version >= 3 && requireBoolean(settings, "radioSavedNavigation",
                            "settings.radioSavedNavigation"),
                    version < 4 || requireBoolean(settings, "dragHandleVisible",
                            "settings.dragHandleVisible"),
                    requireInt(settings, "uiScaleTenths", "settings.uiScaleTenths"),
                    parseStyleName(requireString(settings, "selectedCardStyle",
                            "settings.selectedCardStyle")),
                    x,
                    y,
                    corner,
                    decodeStyle(requireObject(styles, "compact",
                                    "settings.cardStyles.compact"),
                            "compact", CardStyle.COMPACT, version),
                    decodeStyle(requireObject(styles, "square",
                            "settings.cardStyles.square"),
                            "square", CardStyle.SQUARE, version),
                    cardWidthPx,
                    cardHeightPx,
                    version >= 5 ? requireInt(settings, "favoriteColumns",
                            "settings.favoriteColumns")
                            : Prefs.DEFAULT_RADIO_FAVORITES_GRID_COLUMNS,
                    version >= 5 ? requireInt(settings, "favoriteRows",
                            "settings.favoriteRows")
                            : Prefs.DEFAULT_RADIO_FAVORITES_GRID_ROWS,
                    version >= 7 && requireBoolean(settings, "radioFavoritesNavigation",
                            "settings.radioFavoritesNavigation"),
                    version >= 10 ? requireInt(settings, "freeformHideThresholdPercent",
                            "settings.freeformHideThresholdPercent")
                            : WindowVisibilityPolicy.DEFAULT_HIDE_THRESHOLD_PERCENT,
                    version >= 11 && requireBoolean(settings, "widgetMode", "settings.widgetMode"),
                    version >= 14 ? requireInt(settings, "playerActionsCount",
                            "settings.playerActionsCount") : Prefs.DEFAULT_PLAYER_ACTIONS,
                    new PlayerActionFilter.Rules(
                            version >= 14 ? playerActionLists(settings, "hiddenPlayerActions")
                                    : Map.of(),
                            // Added within schema 14 after its first builds; older files omit them.
                            settings.has("playerActionOrder")
                                    ? playerActionLists(settings, "playerActionOrder") : Map.of(),
                            settings.has("playerActionIds")
                                    ? playerActionLists(settings, "playerActionIds") : Map.of(),
                            optionalArrowActions(settings, "playerActionPrevious"),
                            optionalArrowActions(settings, "playerActionNext")),
                    // Added within schema 14; older files leave the status bar output off.
                    settings.has("statusBarMedia") && requireBoolean(settings, "statusBarMedia",
                            "settings.statusBarMedia"),
                    settings.has("statusBarFormat") ? statusBarFormat(settings)
                            : StatusBarScene.Format.DEFAULT,
                    // Added within schema 15; older files keep opening the player on a tap.
                    !settings.has("cardOpensPlayer") || requireBoolean(settings,
                            "cardOpensPlayer", "settings.cardOpensPlayer"),
                    // Added within schema 15; older files keep the default palettes.
                    new CardColors(decodePalette(settings, false),
                            decodePalette(settings, true)));
            data.radioCityFavorites = settings.has("radioCityFavorites")
                    && requireBoolean(settings, "radioCityFavorites", "settings.radioCityFavorites");
            if (version >= 17) data.widgetProfiles = decodeWidgetProfiles(settings);
            // Added within schema 17; older files follow the system mode.
            if (settings.has("widgetTheme")) {
                data.widgetTheme = requireRange("settings.widgetTheme",
                        requireInt(settings, "widgetTheme", "settings.widgetTheme"),
                        CardTheme.AUTO, CardTheme.NIGHT);
            }
            if (settings.has("themeSyncLauncher")) {
                data.themeSyncLauncher = requireBoolean(settings,
                        "themeSyncLauncher", "settings.themeSyncLauncher");
            }
            if (settings.has("colorTheme")) {
                data.colorTheme = AtlasTheme.fromId(requireString(settings,
                        "colorTheme", "settings.colorTheme"));
            }
            if (settings.has("colorThemeSeparate")) {
                data.colorThemeSeparate = requireBoolean(settings,
                        "colorThemeSeparate", "settings.colorThemeSeparate");
            }
            data.colorThemeDay = settings.has("colorThemeDay")
                    ? AtlasTheme.fromId(requireString(settings,
                            "colorThemeDay", "settings.colorThemeDay"))
                    : data.colorTheme;
            data.colorThemeNight = settings.has("colorThemeNight")
                    ? AtlasTheme.fromId(requireString(settings,
                            "colorThemeNight", "settings.colorThemeNight"))
                    : data.colorTheme;
            if (settings.has("syncOpacity")) {
                data.syncOpacity = requireBoolean(settings,
                        "syncOpacity", "settings.syncOpacity");
            }
            // Added within schema 17; older files keep the stock tiles.
            if (settings.has("sourceTiles")) data.sourceTiles = decodeSourceTiles(settings);
            data.playerIconsMono = settings.has("playerIconsMono") && requireBoolean(settings,
                    "playerIconsMono", "settings.playerIconsMono");
            return data;
        } catch (JSONException error) {
            throw invalid("Повреждённый JSON настроек", error);
        }
    }

    /** Entries this version cannot show are dropped, as in the stored setting. */
    private static List<SourceTile> decodeSourceTiles(JSONObject settings) throws IOException {
        JSONArray array = settings.optJSONArray("sourceTiles");
        if (array == null) throw invalid("Неверный формат settings.sourceTiles");
        List<String> values = new ArrayList<>();
        for (int index = 0; index < array.length(); index++) {
            Object value = array.opt(index);
            if (!(value instanceof String text) || text.indexOf(',') >= 0) {
                throw invalid("Неверный формат settings.sourceTiles");
            }
            values.add(text);
        }
        return SourceTile.decode(String.join(",", values));
    }

    private static JSONArray encodeWidgetProfiles(List<Map<String, Object>> profiles)
            throws JSONException {
        JSONArray array = new JSONArray();
        for (Map<String, Object> profile : profiles) {
            array.put(profile == null ? JSONObject.NULL : new JSONObject(profile));
        }
        return array;
    }

    /** Keys outside the look and values of another type are dropped; the getters clamp the rest. */
    private static List<Map<String, Object>> decodeWidgetProfiles(JSONObject settings)
            throws JSONException {
        List<Map<String, Object>> profiles = new ArrayList<>();
        JSONArray array = settings.optJSONArray("widgetProfiles");
        for (int index = 0; array != null && index < array.length()
                && index < MAX_WIDGET_PROFILES; index++) {
            JSONObject profile = array.optJSONObject(index);
            if (profile == null) {
                profiles.add(null);
                continue;
            }
            Map<String, Object> values = new LinkedHashMap<>();
            for (Iterator<String> keys = profile.keys(); keys.hasNext(); ) {
                String key = keys.next();
                Object value = profile.get(key);
                if (Prefs.isProfileKey(key) && (value instanceof Integer
                        || value instanceof Boolean || value instanceof String)) {
                    values.put(key, value);
                }
            }
            profiles.add(values);
        }
        return profiles;
    }

    private static StatusBarScene.Format statusBarFormat(JSONObject settings) throws IOException {
        int value = requireInt(settings, "statusBarFormat", "settings.statusBarFormat");
        for (StatusBarScene.Format format : StatusBarScene.Format.values()) {
            if (format.preferenceValue == value) return format;
        }
        throw invalid("Неизвестный формат строки состояния: " + value);
    }

    private static Map<String, List<String>> playerActionLists(JSONObject settings, String key)
            throws IOException {
        return playerActionLists(settings, key, PlayerActionFilter.MAX_ACTIONS_PER_PLAYER);
    }

    private static Map<String, List<String>> optionalArrowActions(JSONObject settings, String key)
            throws IOException {
        return settings.has(key) ? playerActionLists(settings, key, 1) : Map.of();
    }

    private static Map<String, List<String>> playerActionLists(JSONObject settings, String key,
            int maxActions) throws IOException {
        JSONObject value = requireObject(settings, key, "settings." + key);
        try {
            return PlayerActionFilter.fromJson(value, true, maxActions);
        } catch (JSONException error) {
            throw invalid("Недопустимое поле settings." + key, error);
        }
    }

    private static StyleData captureStyle(Prefs prefs, CardStyle style) {
        return new StyleData(
                clamp(prefs.cardWidthDp(style),
                        Prefs.MIN_CARD_WIDTH_DP, Prefs.MAX_CARD_WIDTH_DP),
                clamp(prefs.cardHeightDp(style),
                        Prefs.MIN_CARD_HEIGHT_DP, Prefs.MAX_CARD_HEIGHT_DP),
                prefs.appearance(style));
    }

    private static String appVersion(Context context) {
        try {
            String value = context.getPackageManager()
                    .getPackageInfo(context.getPackageName(), 0).versionName;
            return value == null ? "" : value;
        } catch (PackageManager.NameNotFoundException error) {
            return "";
        }
    }

    private static JSONObject encodeStyle(StyleData data) throws JSONException {
        WidgetAppearance value = data.appearance;
        return new JSONObject()
                .put("widthDp", data.widthDp)
                .put("heightDp", data.heightDp)
                .put("metadataProgressGapDp", value.metadataProgressGapDp)
                .put("controlPanelHeightDp", value.controlPanelHeightDp)
                .put("controlIconScalePercent", value.controlIconScalePercent)
                .put("controlSpreadPercent", value.controlSpreadPercent)
                .put("controlBottomInsetDp", value.controlBottomInsetDp)
                .put("topInsetDp", value.topInsetDp)
                .put("contentInsetDp", value.contentInsetDp)
                .put("topRowTextSizeSp", value.topRowTextSizeSp)
                .put("titleTextSizeSp", value.titleTextSizeSp)
                .put("subtitleTextSizeSp", value.subtitleTextSizeSp)
                .put("subtitleGapDp", value.subtitleGapDp)
                .put("timeTextSizeSp", value.timeTextSizeSp)
                .put("progressGapDp", value.progressGapDp)
                .put("progressThicknessDp", value.progressThicknessDp)
                .put("thumbnailSizeDp", value.thumbnailSizeDp)
                .put("cornerRadiusDp", value.cornerRadiusDp)
                .put("coverDimPreset", value.coverDimPreset.backupName)
                .put("backdrop", new JSONObject()
                        .put("solid", value.backdrop.solid)
                        .put("color", backdropColor(value.backdrop.color))
                        .put("alpha", value.backdrop.alpha)
                        .put("opaqueControls", value.backdrop.opaqueControls)
                        .put("opaqueTopRow", value.backdrop.opaqueTopRow)
                        .put("dayColor", backdropColor(value.backdrop.dayColor))
                        .put("dayAlpha", value.backdrop.dayAlpha)
                        .put("artworkAlpha", value.backdrop.artworkAlpha)
                        .put("contentAlpha", value.backdrop.contentAlpha));
    }

    private static String hex(int rgb) {
        return String.format(Locale.ROOT, "#%06X", rgb);
    }

    private static String backdropColor(int color) {
        return color == CardBackdrop.THEME_COLOR ? BACKDROP_THEME : hex(color);
    }

    private static int requireBackdropColor(JSONObject object, String key, String path)
            throws IOException {
        return BACKDROP_THEME.equals(object.opt(key)) ? CardBackdrop.THEME_COLOR
                : requireColor(object, key, path);
    }

    private static int requireColor(JSONObject object, String key, String path)
            throws IOException {
        String color = requireString(object, key, path);
        if (!color.matches("#[0-9A-Fa-f]{6}")) {
            throw invalid("Поле " + path + " должно быть цветом #RRGGBB");
        }
        return Integer.parseInt(color.substring(1), 16);
    }

    private static JSONObject encodePalette(CardPalette palette) throws JSONException {
        return new JSONObject()
                .put("background", hex(palette.background))
                .put("text", hex(palette.text))
                .put("accent", hex(palette.accent));
    }

    private static CardPalette decodePalette(JSONObject settings, boolean night)
            throws IOException {
        String key = night ? "nightPalette" : "dayPalette";
        CardPalette defaults = CardPalette.defaults(night);
        if (!settings.has(key)) return defaults;
        String path = "settings." + key;
        JSONObject object = requireObject(settings, key, path);
        return defaults.with(requireColor(object, "background", path + ".background"),
                requireColor(object, "text", path + ".text"),
                requireColor(object, "accent", path + ".accent"));
    }

    private static CardBackdrop decodeBackdrop(JSONObject object, String path, int schemaVersion)
            throws IOException {
        int color = requireBackdropColor(object, "color", path + ".color");
        // Before schema 16 graphite stood for the default and one colour served the whole day.
        boolean legacy = schemaVersion < 16;
        if (legacy) color = CardBackdrop.fromLegacyColor(color);
        int alpha = requireRange(path + ".alpha", requireInt(object, "alpha", path + ".alpha"),
                0, 255);
        boolean ownDay = legacy
                ? object.has("separateDay") && requireBoolean(object, "separateDay",
                        path + ".separateDay")
                : object.has("dayColor");
        return new CardBackdrop(
                requireBoolean(object, "solid", path + ".solid"),
                color,
                alpha,
                object.has("opaqueControls") && requireBoolean(object, "opaqueControls",
                        path + ".opaqueControls"),
                object.has("opaqueTopRow") && requireBoolean(object, "opaqueTopRow",
                        path + ".opaqueTopRow"),
                ownDay ? requireBackdropColor(object, "dayColor", path + ".dayColor") : color,
                ownDay ? requireRange(path + ".dayAlpha",
                        requireInt(object, "dayAlpha", path + ".dayAlpha"), 0, 255) : alpha,
                // Files without them come from versions with an always opaque card.
                optionalAlpha(object, "artworkAlpha", path),
                optionalAlpha(object, "contentAlpha", path));
    }

    private static int optionalAlpha(JSONObject object, String key, String path)
            throws IOException {
        return object.has(key) ? requireRange(path + "." + key,
                requireInt(object, key, path + "." + key), 0, 255) : 255;
    }

    private static StyleData decodeStyle(JSONObject object, String path,
            CardStyle style, int schemaVersion) throws IOException {
        int metadataProgressGapDp = schemaVersion >= 2
                ? requireInt(object, "metadataProgressGapDp",
                        path + ".metadataProgressGapDp")
                : WidgetAppearance.defaults(style).metadataProgressGapDp;
        CoverDimPreset coverDimPreset = schemaVersion >= 6
                ? CoverDimPreset.fromBackupName(requireString(object, "coverDimPreset",
                        path + ".coverDimPreset"))
                : CoverDimPreset.MAXIMUM;
        if (coverDimPreset == null) {
            throw invalid("Неизвестный пресет затемнения обложки: " + path + ".coverDimPreset");
        }
        return new StyleData(
                requireInt(object, "widthDp", path + ".widthDp"),
                requireInt(object, "heightDp", path + ".heightDp"),
                new WidgetAppearance(
                        metadataProgressGapDp,
                        requireInt(object, "controlPanelHeightDp",
                                path + ".controlPanelHeightDp"),
                        requireInt(object, "controlIconScalePercent",
                                path + ".controlIconScalePercent"),
                        requireInt(object, "controlSpreadPercent",
                                path + ".controlSpreadPercent"),
                        requireInt(object, "controlBottomInsetDp",
                                path + ".controlBottomInsetDp"),
                        requireInt(object, "topInsetDp", path + ".topInsetDp"),
                        requireInt(object, "contentInsetDp", path + ".contentInsetDp"),
                        requireInt(object, "topRowTextSizeSp", path + ".topRowTextSizeSp"),
                        requireInt(object, "titleTextSizeSp", path + ".titleTextSizeSp"),
                        requireInt(object, "subtitleTextSizeSp", path + ".subtitleTextSizeSp"),
                        requireInt(object, "subtitleGapDp", path + ".subtitleGapDp"),
                        requireInt(object, "timeTextSizeSp", path + ".timeTextSizeSp"),
                        requireInt(object, "progressGapDp", path + ".progressGapDp"),
                        requireInt(object, "progressThicknessDp",
                                path + ".progressThicknessDp"),
                        coverDimPreset,
                        schemaVersion >= 12
                                ? requireInt(object, "thumbnailSizeDp", path + ".thumbnailSizeDp")
                                : Prefs.DEFAULT_THUMBNAIL_SIZE_DP,
                        schemaVersion >= 13
                                ? decodeBackdrop(requireObject(object, "backdrop",
                                        path + ".backdrop"), path + ".backdrop", schemaVersion)
                                : CardBackdrop.ARTWORK,
                        schemaVersion >= 15
                                ? requireInt(object, "cornerRadiusDp", path + ".cornerRadiusDp")
                                : Prefs.DEFAULT_CARD_RADIUS_DP));
    }

    private static CardStyle parseStyleName(String value) throws IOException {
        if ("compact".equals(value)) return CardStyle.COMPACT;
        if ("square".equals(value)) return CardStyle.SQUARE;
        throw invalid("Неизвестный формат карточки: " + value);
    }

    private static String styleName(CardStyle style) {
        return style == CardStyle.COMPACT ? "compact" : "square";
    }

    private static Object requireValue(JSONObject object, String key, String path)
            throws IOException {
        if (!object.has(key)) throw invalid("Отсутствует поле " + path);
        try {
            return object.get(key);
        } catch (JSONException error) {
            throw invalid("Не удалось прочитать поле " + path, error);
        }
    }

    private static JSONObject requireObject(JSONObject object, String key, String path)
            throws IOException {
        Object value = requireValue(object, key, path);
        if (value instanceof JSONObject nested) return nested;
        throw invalid("Поле " + path + " должно быть объектом");
    }

    private static String requireString(JSONObject object, String key, String path)
            throws IOException {
        Object value = requireValue(object, key, path);
        if (value instanceof String text) return text;
        throw invalid("Поле " + path + " должно быть строкой");
    }

    private static boolean requireBoolean(JSONObject object, String key, String path)
            throws IOException {
        Object value = requireValue(object, key, path);
        if (value instanceof Boolean flag) return flag;
        throw invalid("Поле " + path + " должно быть true или false");
    }

    private static int requireInt(JSONObject object, String key, String path) throws IOException {
        Object value = requireValue(object, key, path);
        if (!(value instanceof Number number)) {
            throw invalid("Поле " + path + " должно быть целым числом");
        }
        double exact = number.doubleValue();
        if (!Double.isFinite(exact) || exact != Math.rint(exact)
                || exact < Integer.MIN_VALUE || exact > Integer.MAX_VALUE) {
            throw invalid("Поле " + path + " должно быть целым числом");
        }
        return (int) exact;
    }

    private static int requireRange(String path, int value, int min, int max)
            throws IOException {
        if (value < min || value > max) {
            throw invalid("Поле " + path + " вне диапазона " + min + "…" + max);
        }
        return value;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    private static IOException invalid(String message) {
        return new IOException(message);
    }

    private static IOException invalid(String message, Throwable cause) {
        return new IOException(message, cause);
    }
}
