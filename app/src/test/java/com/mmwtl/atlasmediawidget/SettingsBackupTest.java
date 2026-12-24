package com.mmwtl.atlasmediawidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

import java.io.IOException;

public final class SettingsBackupTest {
    @Test public void jsonRoundTripPreservesPortableSettings() throws Exception {
        SettingsBackup.Data original = data(17, CardStyle.COMPACT, 321, 654);

        String json = SettingsBackup.encode(original, "1.2.3");
        SettingsBackup.Data restored = SettingsBackup.decode(json);

        assertTrue(restored.autoStart);
        assertTrue(restored.radioSavedNavigation);
        assertTrue(restored.radioFavoritesNavigation);
        assertEquals(2, restored.favoriteColumns);
        assertEquals(2, restored.favoriteRows);
        assertTrue(restored.dragHandleVisible);
        assertEquals(17, restored.appUiScaleTenths);
        assertEquals(CardStyle.COMPACT, restored.selectedStyle);
        assertEquals(Integer.valueOf(321), restored.positionX);
        assertEquals(Integer.valueOf(654), restored.positionY);
        assertNull(restored.positionCorner);
        assertEquals(481, restored.compact.widthDp);
        assertEquals(302, restored.compact.heightDp);
        assertEquals(27, restored.square.appearance.contentInsetDp);
        assertEquals(CoverDimPreset.DEFAULT, restored.compact.appearance.coverDimPreset);
        assertEquals(76, restored.compact.appearance.thumbnailSizeDp);
        JSONObject root = new JSONObject(json);
        assertEquals("atlas-media-widget-settings", root.getString("format"));
        assertEquals(17, root.getInt("schemaVersion"));
        assertEquals("1.2.3", root.getString("appVersion"));
        JSONObject settings = root.getJSONObject("settings");
        assertFalse(settings.has("serviceEnabled"));
        assertFalse(settings.has("customRadioCatalog"));
        assertFalse(settings.has("showRadioCovers"));
    }

    @Test public void hideThresholdRoundTripAndLegacyDefault() throws Exception {
        JSONObject root = new JSONObject(SettingsBackup.encode(data(15, CardStyle.COMPACT, null, null), "test"));
        root.getJSONObject("settings").put("freeformHideThresholdPercent", 60);
        SettingsBackup.Data restored = SettingsBackup.decode(root.toString());
        assertEquals(60, restored.freeformHideThresholdPercent);
        assertEquals(60, SettingsBackup.decode(SettingsBackup.encode(restored, "test"))
                .freeformHideThresholdPercent);
        root.getJSONObject("settings").put("freeformHideThresholdPercent", 29);
        assertThrows(IOException.class, () -> SettingsBackup.decode(root.toString()));
        root.getJSONObject("settings").put("freeformHideThresholdPercent", 96);
        assertThrows(IOException.class, () -> SettingsBackup.decode(root.toString()));
        root.getJSONObject("settings").remove("freeformHideThresholdPercent");
        assertThrows(IOException.class, () -> SettingsBackup.decode(root.toString()));
        root.put("schemaVersion", 9);
        assertEquals(85, SettingsBackup.decode(root.toString()).freeformHideThresholdPercent);
    }

    @Test public void thumbnailSizeRoundTripAndLegacyDefault() throws Exception {
        JSONObject root = new JSONObject(SettingsBackup.encode(
                data(15, CardStyle.COMPACT, null, null), "test"));
        JSONObject compact = root.getJSONObject("settings").getJSONObject("cardStyles")
                .getJSONObject("compact");
        compact.put("thumbnailSizeDp", Prefs.MAX_THUMBNAIL_SIZE_DP);
        SettingsBackup.Data restored = SettingsBackup.decode(root.toString());
        assertEquals(Prefs.MAX_THUMBNAIL_SIZE_DP, restored.compact.appearance.thumbnailSizeDp);
        assertEquals(Prefs.MAX_THUMBNAIL_SIZE_DP,
                SettingsBackup.decode(SettingsBackup.encode(restored, "test"))
                        .compact.appearance.thumbnailSizeDp);
        compact.put("thumbnailSizeDp", Prefs.MAX_THUMBNAIL_SIZE_DP + 1);
        assertThrows(IOException.class, () -> SettingsBackup.decode(root.toString()));
        root.put("schemaVersion", 11);
        compact.remove("thumbnailSizeDp");
        assertEquals(76, SettingsBackup.decode(root.toString())
                .compact.appearance.thumbnailSizeDp);
    }

    @Test public void cornerRadiusRoundTripAndLegacyDefault() throws Exception {
        JSONObject root = new JSONObject(SettingsBackup.encode(
                data(15, CardStyle.COMPACT, null, null), "test"));
        JSONObject square = root.getJSONObject("settings").getJSONObject("cardStyles")
                .getJSONObject("square");
        square.put("cornerRadiusDp", 0);
        SettingsBackup.Data restored = SettingsBackup.decode(root.toString());
        assertEquals(0, restored.square.appearance.cornerRadiusDp);
        assertEquals(0, SettingsBackup.decode(SettingsBackup.encode(restored, "test"))
                .square.appearance.cornerRadiusDp);
        square.put("cornerRadiusDp", Prefs.MAX_CARD_RADIUS_DP + 1);
        assertThrows(IOException.class, () -> SettingsBackup.decode(root.toString()));
        square.remove("cornerRadiusDp");
        assertThrows(IOException.class, () -> SettingsBackup.decode(root.toString()));
        root.put("schemaVersion", 14);
        assertEquals(Prefs.DEFAULT_CARD_RADIUS_DP, SettingsBackup.decode(root.toString())
                .square.appearance.cornerRadiusDp);
    }

    @Test public void backdropRoundTripAndLegacyDefault() throws Exception {
        JSONObject root = new JSONObject(SettingsBackup.encode(
                data(15, CardStyle.COMPACT, null, null), "test"));
        JSONObject compact = root.getJSONObject("settings").getJSONObject("cardStyles")
                .getJSONObject("compact");
        assertFalse(compact.getJSONObject("backdrop").getBoolean("solid"));
        compact.put("backdrop", new JSONObject()
                .put("solid", true).put("color", "#12a0FF").put("alpha", 128)
                .put("opaqueControls", true).put("opaqueTopRow", true));
        SettingsBackup.Data restored = SettingsBackup.decode(root.toString());
        CardBackdrop backdrop = SettingsBackup.decode(SettingsBackup.encode(restored, "test"))
                .compact.appearance.backdrop;
        assertTrue(backdrop.solid);
        assertEquals(0x12A0FF, backdrop.color);
        assertEquals(128, backdrop.alpha);
        assertEquals(0x8012A0FF, backdrop.argb(0));
        assertTrue(backdrop.opaqueControlsFor(CardStyle.COMPACT));
        assertTrue(backdrop.opaqueTopRowFor(CardStyle.COMPACT));
        assertFalse(backdrop.solidFor(CardStyle.SQUARE));
        assertFalse(backdrop.opaqueControlsFor(CardStyle.SQUARE));
        assertEquals(255, backdrop.artworkAlpha);
        assertEquals(255, backdrop.contentAlpha);

        JSONObject square = root.getJSONObject("settings").getJSONObject("cardStyles")
                .getJSONObject("square");
        square.getJSONObject("backdrop").put("artworkAlpha", 102).put("contentAlpha", 204);
        CardBackdrop squareBackdrop = SettingsBackup.decode(SettingsBackup.encode(
                SettingsBackup.decode(root.toString()), "test")).square.appearance.backdrop;
        assertEquals(102, squareBackdrop.artworkAlpha);
        assertEquals(204, squareBackdrop.contentAlpha);
        assertEquals(102, squareBackdrop.backdropAlphaFor(CardStyle.SQUARE));
        assertTrue(squareBackdrop.translucentFor(CardStyle.SQUARE));
        assertFalse(squareBackdrop.opaqueControlsFor(CardStyle.SQUARE));
        square.getJSONObject("backdrop").put("artworkAlpha", 256);
        assertThrows(IOException.class, () -> SettingsBackup.decode(root.toString()));
        square.getJSONObject("backdrop").remove("artworkAlpha");
        square.getJSONObject("backdrop").put("contentAlpha", -1);
        assertThrows(IOException.class, () -> SettingsBackup.decode(root.toString()));
        square.getJSONObject("backdrop").remove("contentAlpha");
        CardBackdrop opaque = SettingsBackup.decode(root.toString()).square.appearance.backdrop;
        assertEquals(255, opaque.artworkAlpha);
        assertEquals(255, opaque.contentAlpha);
        compact.getJSONObject("backdrop").remove("opaqueControls");
        compact.getJSONObject("backdrop").remove("opaqueTopRow");
        CardBackdrop legacy = SettingsBackup.decode(root.toString()).compact.appearance.backdrop;
        assertFalse(legacy.opaqueControls);
        assertFalse(legacy.opaqueTopRow);
        compact.getJSONObject("backdrop").put("alpha", 256);
        assertThrows(IOException.class, () -> SettingsBackup.decode(root.toString()));
        compact.getJSONObject("backdrop").put("alpha", 0).put("color", "red");
        assertThrows(IOException.class, () -> SettingsBackup.decode(root.toString()));
        compact.remove("backdrop");
        assertThrows(IOException.class, () -> SettingsBackup.decode(root.toString()));
        root.put("schemaVersion", 12);
        assertFalse(SettingsBackup.decode(root.toString()).compact.appearance.backdrop.solid);
    }

    @Test public void cardColoursRoundTripAndDefaultForOlderFiles() throws Exception {
        JSONObject root = new JSONObject(SettingsBackup.encode(
                data(15, CardStyle.COMPACT, null, null), "test"));
        JSONObject settings = root.getJSONObject("settings");
        assertEquals("#EDEEF0", settings.getJSONObject("dayPalette").getString("background"));
        assertEquals("#232528", settings.getJSONObject("nightPalette").getString("background"));
        settings.put("dayPalette", new JSONObject().put("background", "#fff4e0")
                .put("text", "#102030").put("accent", "#C04000"));
        settings.put("nightPalette", new JSONObject().put("background", "#101830")
                .put("text", "#E0E8FF").put("accent", "#40C0A0"));
        JSONObject backdrop = settings.getJSONObject("cardStyles").getJSONObject("compact")
                .getJSONObject("backdrop");
        backdrop.put("solid", true).put("color", "#262626").put("alpha", 200)
                .put("dayColor", "#F0F0F0").put("dayAlpha", 90);
        SettingsBackup.Data restored = SettingsBackup.decode(
                SettingsBackup.encode(SettingsBackup.decode(root.toString()), "test"));
        assertEquals(new CardColors(CardPalette.DAY.with(0xFFF4E0, 0x102030, 0xC04000),
                CardPalette.NIGHT.with(0x101830, 0xE0E8FF, 0x40C0A0)), restored.colors);
        CardBackdrop day = restored.compact.appearance.backdrop.forDay();
        assertEquals(0x5AF0F0F0, day.argb(0));
        assertEquals(0xC8262626, restored.compact.appearance.backdrop.argb(0));

        backdrop.remove("dayColor");
        backdrop.remove("dayAlpha");
        settings.remove("dayPalette");
        settings.remove("nightPalette");
        SettingsBackup.Data legacy = SettingsBackup.decode(root.toString());
        assertEquals(CardColors.DEFAULT, legacy.colors);
        assertEquals("one colour all day", 0xC8262626,
                legacy.compact.appearance.backdrop.forDay().argb(0));
        settings.put("nightPalette", new JSONObject().put("background", "white")
                .put("text", "#102030").put("accent", "#C04000"));
        assertThrows(IOException.class, () -> SettingsBackup.decode(root.toString()));
    }

    @Test public void widgetThemeRoundTripsAndDefaultsToAuto() throws Exception {
        SettingsBackup.Data data = data(15, CardStyle.COMPACT, null, null);
        data.widgetTheme = CardTheme.NIGHT;
        JSONObject root = new JSONObject(SettingsBackup.encode(data, "test"));
        JSONObject settings = root.getJSONObject("settings");
        assertEquals(CardTheme.NIGHT, settings.getInt("widgetTheme"));
        assertEquals(CardTheme.NIGHT, SettingsBackup.decode(root.toString()).widgetTheme);
        settings.remove("widgetTheme");
        assertEquals(CardTheme.AUTO, SettingsBackup.decode(root.toString()).widgetTheme);
        settings.put("widgetTheme", 3);
        assertThrows(IOException.class, () -> SettingsBackup.decode(root.toString()));
        assertTrue(Prefs.isProfileKey(Prefs.KEY_WIDGET_THEME));
    }

    @Test public void themedBackdropRoundTrips() throws Exception {
        JSONObject root = new JSONObject(SettingsBackup.encode(
                data(15, CardStyle.COMPACT, null, null), "test"));
        JSONObject backdrop = root.getJSONObject("settings").getJSONObject("cardStyles")
                .getJSONObject("compact").getJSONObject("backdrop");
        assertEquals("theme", backdrop.getString("color"));
        assertEquals("theme", backdrop.getString("dayColor"));
        backdrop.put("solid", true).put("color", "#262626");
        CardBackdrop picked = SettingsBackup.decode(root.toString()).compact.appearance.backdrop;
        assertEquals("graphite picked in this schema stays picked", 0x262626, picked.color);
        assertEquals(CardBackdrop.THEME_COLOR, picked.dayColor);
    }

    @Test public void schema15GraphiteBackdropFollowsTheTheme() throws Exception {
        JSONObject root = new JSONObject(SettingsBackup.encode(
                data(15, CardStyle.COMPACT, null, null), "test"));
        root.put("schemaVersion", 15);
        JSONObject backdrop = root.getJSONObject("settings").getJSONObject("cardStyles")
                .getJSONObject("compact").getJSONObject("backdrop");
        backdrop.remove("dayColor");
        backdrop.remove("dayAlpha");
        backdrop.put("solid", true).put("color", "#262626").put("alpha", 200);
        CardBackdrop graphite = SettingsBackup.decode(root.toString()).compact.appearance.backdrop;
        assertEquals(CardBackdrop.THEME_COLOR, graphite.color);
        assertEquals(CardBackdrop.THEME_COLOR, graphite.dayColor);
        assertEquals(200, graphite.dayAlpha);
        backdrop.put("color", "#102030");
        CardBackdrop picked = SettingsBackup.decode(root.toString()).compact.appearance.backdrop;
        assertEquals(0x102030, picked.color);
        assertEquals(0x102030, picked.dayColor);
    }

    @Test public void jsonRoundTripPreservesFavoriteGrid() throws Exception {
        SettingsBackup.Data original = dataWithGrid(15, CardStyle.COMPACT, null, null, 4, 3);

        SettingsBackup.Data restored = SettingsBackup.decode(
                SettingsBackup.encode(original, "test"));

        assertEquals(4, restored.favoriteColumns);
        assertEquals(3, restored.favoriteRows);
    }

    @Test public void oldSchemaDefaultsFavoriteGridToTwoByTwo() throws Exception {
        JSONObject root = new JSONObject(SettingsBackup.encode(
                dataWithGrid(15, CardStyle.SQUARE, null, null, 4, 4), "test"));
        root.put("schemaVersion", 4);
        JSONObject settings = root.getJSONObject("settings");
        settings.remove("favoriteColumns");
        settings.remove("favoriteRows");

        SettingsBackup.Data restored = SettingsBackup.decode(root.toString());

        assertEquals(2, restored.favoriteColumns);
        assertEquals(2, restored.favoriteRows);
    }

    @Test public void schemaSixDefaultsRadioFavoritesNavigationToFalse() throws Exception {
        JSONObject root = new JSONObject(SettingsBackup.encode(
                data(15, CardStyle.SQUARE, null, null), "test"));
        root.put("schemaVersion", 6);
        root.getJSONObject("settings").remove("radioFavoritesNavigation");

        SettingsBackup.Data restored = SettingsBackup.decode(root.toString());

        assertFalse(restored.radioFavoritesNavigation);
    }

    @Test public void rejectsFavoriteGridOutsideSupportedRange() {
        assertThrows(IOException.class,
                () -> dataWithGrid(15, CardStyle.SQUARE, null, null, 1, 2));
        assertThrows(IOException.class,
                () -> dataWithGrid(15, CardStyle.SQUARE, null, null, 4, 5));
    }

    @Test public void jsonRoundTripPreservesDefaultPosition() throws Exception {
        SettingsBackup.Data restored = SettingsBackup.decode(
                SettingsBackup.encode(data(15, CardStyle.SQUARE, null, null), "test"));

        assertNull(restored.positionX);
        assertNull(restored.positionY);
    }

    @Test public void schemaNineRoundTripPreservesGlobalCardSizeAndPositionCorner()
            throws Exception {
        SettingsBackup.Data original = new SettingsBackup.Data(
                true, true, true, 15, CardStyle.SQUARE, 31, 42,
                OverlayCorner.BOTTOM_END,
                new SettingsBackup.StyleData(500, 500,
                        WidgetAppearance.defaults(CardStyle.SQUARE)),
                new SettingsBackup.StyleData(500, 500,
                        WidgetAppearance.defaults(CardStyle.SQUARE)), 800, 810, 2, 2, false);

        SettingsBackup.Data restored = SettingsBackup.decode(
                SettingsBackup.encode(original, "test"));

        assertEquals(OverlayCorner.BOTTOM_END, restored.positionCorner);
        assertEquals(Integer.valueOf(31), restored.positionX);
        assertEquals(Integer.valueOf(42), restored.positionY);
        assertEquals(Integer.valueOf(800), restored.cardWidthPx);
        assertEquals(Integer.valueOf(810), restored.cardHeightPx);
    }

    @Test public void schemaNineRejectsNegativePositionOffsets() throws Exception {
        SettingsBackup.Data original = new SettingsBackup.Data(
                true, true, true, 15, CardStyle.SQUARE, 31, 42,
                OverlayCorner.BOTTOM_END,
                new SettingsBackup.StyleData(500, 500,
                        WidgetAppearance.defaults(CardStyle.SQUARE)),
                new SettingsBackup.StyleData(500, 500,
                        WidgetAppearance.defaults(CardStyle.SQUARE)), 2, 2, false);
        JSONObject root = new JSONObject(SettingsBackup.encode(original, "test"));
        root.getJSONObject("settings").getJSONObject("overlayPosition").put("x", -1);

        assertThrows(IOException.class, () -> SettingsBackup.decode(root.toString()));
    }

    @Test public void schemaSevenPositionRemainsLegacyAbsolute() throws Exception {
        JSONObject root = new JSONObject(SettingsBackup.encode(
                data(15, CardStyle.SQUARE, 321, 654), "test"));
        root.put("schemaVersion", 7);
        root.getJSONObject("settings").getJSONObject("overlayPosition")
                .remove("legacyAbsolute");

        SettingsBackup.Data restored = SettingsBackup.decode(root.toString());

        assertEquals(Integer.valueOf(321), restored.positionX);
        assertEquals(Integer.valueOf(654), restored.positionY);
        assertNull(restored.positionCorner);
    }

    @Test public void schemaNineRejectsUnknownPositionCorner() throws Exception {
        SettingsBackup.Data original = new SettingsBackup.Data(
                true, true, true, 15, CardStyle.SQUARE, 31, 42,
                OverlayCorner.BOTTOM_END,
                new SettingsBackup.StyleData(500, 500,
                        WidgetAppearance.defaults(CardStyle.SQUARE)),
                new SettingsBackup.StyleData(500, 500,
                        WidgetAppearance.defaults(CardStyle.SQUARE)), 2, 2, false);
        JSONObject root = new JSONObject(SettingsBackup.encode(original, "test"));
        root.getJSONObject("settings").getJSONObject("overlayPosition")
                .put("corner", "middle");

        assertThrows(IOException.class, () -> SettingsBackup.decode(root.toString()));
    }

    @Test public void jsonRoundTripPreservesHiddenDragHandle() throws Exception {
        SettingsBackup.Data restored = SettingsBackup.decode(SettingsBackup.encode(
                data(15, CardStyle.SQUARE, null, null, false), "test"));

        assertFalse(restored.dragHandleVisible);
    }

    @Test public void rejectsUnsupportedSchemaVersion() throws Exception {
        JSONObject root = new JSONObject(SettingsBackup.encode(
                data(15, CardStyle.SQUARE, null, null), "test"));
        root.put("schemaVersion", 18);

        IOException error = assertThrows(IOException.class,
                () -> SettingsBackup.decode(root.toString()));

        assertTrue(error.getMessage().contains("Неподдерживаемая версия"));
    }

    @Test public void schemaOneIgnoresLegacyVerticalTextShift() throws Exception {
        JSONObject root = new JSONObject(SettingsBackup.encode(
                data(15, CardStyle.SQUARE, null, null), "test"));
        root.put("schemaVersion", 1);
        JSONObject styles = root.getJSONObject("settings").getJSONObject("cardStyles");
        for (String name : new String[]{"compact", "square"}) {
            JSONObject style = styles.getJSONObject(name);
            style.remove("metadataProgressGapDp");
            style.put("textGapDp", 48);
        }

        SettingsBackup.Data restored = SettingsBackup.decode(root.toString());

        assertEquals(14, restored.compact.appearance.metadataProgressGapDp);
        assertEquals(14, restored.square.appearance.metadataProgressGapDp);
    }

    @Test public void schemaThreeDefaultsDragHandleToVisible() throws Exception {
        JSONObject root = new JSONObject(SettingsBackup.encode(
                data(15, CardStyle.SQUARE, null, null, false), "test"));
        root.put("schemaVersion", 3);
        root.getJSONObject("settings").remove("dragHandleVisible");

        SettingsBackup.Data restored = SettingsBackup.decode(root.toString());

        assertTrue(restored.dragHandleVisible);
    }

    @Test public void rejectsValuesOutsideUiLimits() throws Exception {
        JSONObject root = new JSONObject(SettingsBackup.encode(
                data(15, CardStyle.SQUARE, null, null), "test"));
        root.getJSONObject("settings").getJSONObject("cardStyles")
                .getJSONObject("compact").put("widthDp", 10_000);

        IOException error = assertThrows(IOException.class,
                () -> SettingsBackup.decode(root.toString()));

        assertTrue(error.getMessage().contains("widthDp"));
    }

    @Test public void rejectsCoercedBooleanStrings() throws Exception {
        JSONObject root = new JSONObject(SettingsBackup.encode(
                data(15, CardStyle.SQUARE, null, null), "test"));
        root.getJSONObject("settings").put("autoStart", "true");

        IOException error = assertThrows(IOException.class,
                () -> SettingsBackup.decode(root.toString()));

        assertTrue(error.getMessage().contains("true или false"));
    }

    @Test public void legacyBackupWithShowRadioCoversDecodesCleanly() throws Exception {
        String json = "{\n"
                + "  \"format\": \"atlas-media-widget-settings\",\n"
                + "  \"schemaVersion\": 2,\n"
                + "  \"appVersion\": \"1.1.6\",\n"
                + "  \"settings\": {\n"
                + "    \"autoStart\": true,\n"
                + "    \"showRadioCovers\": true,\n"
                + "    \"uiScaleTenths\": 10,\n"
                + "    \"selectedCardStyle\": \"compact\",\n"
                + "    \"overlayPosition\": null,\n"
                + "    \"cardStyles\": {\n"
                + "      \"compact\": {\n"
                + "        \"widthDp\": 500,\n"
                + "        \"heightDp\": 300,\n"
                + "        \"metadataProgressGapDp\": 14,\n"
                + "        \"controlPanelHeightDp\": 90,\n"
                + "        \"controlIconScalePercent\": 100,\n"
                + "        \"controlSpreadPercent\": 33,\n"
                + "        \"controlBottomInsetDp\": 0,\n"
                + "        \"topInsetDp\": 10,\n"
                + "        \"contentInsetDp\": 24,\n"
                + "        \"topRowTextSizeSp\": 13,\n"
                + "        \"titleTextSizeSp\": 22,\n"
                + "        \"subtitleTextSizeSp\": 15,\n"
                + "        \"subtitleGapDp\": 4,\n"
                + "        \"timeTextSizeSp\": 13,\n"
                + "        \"progressGapDp\": 8,\n"
                + "        \"progressThicknessDp\": 4\n"
                + "      },\n"
                + "      \"square\": {\n"
                + "        \"widthDp\": 500,\n"
                + "        \"heightDp\": 500,\n"
                + "        \"metadataProgressGapDp\": 14,\n"
                + "        \"controlPanelHeightDp\": 110,\n"
                + "        \"controlIconScalePercent\": 100,\n"
                + "        \"controlSpreadPercent\": 33,\n"
                + "        \"controlBottomInsetDp\": 0,\n"
                + "        \"topInsetDp\": 10,\n"
                + "        \"contentInsetDp\": 24,\n"
                + "        \"topRowTextSizeSp\": 13,\n"
                + "        \"titleTextSizeSp\": 26,\n"
                + "        \"subtitleTextSizeSp\": 17,\n"
                + "        \"subtitleGapDp\": 4,\n"
                + "        \"timeTextSizeSp\": 14,\n"
                + "        \"progressGapDp\": 8,\n"
                + "        \"progressThicknessDp\": 4\n"
                + "      }\n"
                + "    }\n"
                + "  }\n"
                + "}\n";

        SettingsBackup.Data restored = SettingsBackup.decode(json);
        assertTrue(restored.autoStart);
        assertFalse(restored.radioSavedNavigation);
        assertTrue(restored.dragHandleVisible);
        assertEquals(CardStyle.COMPACT, restored.selectedStyle);
        assertEquals(500, restored.compact.widthDp);
        assertEquals(CoverDimPreset.MAXIMUM, restored.compact.appearance.coverDimPreset);
    }

    private static SettingsBackup.Data data(int scale, CardStyle selected,
            Integer x, Integer y) throws IOException {
        return data(scale, selected, x, y, true);
    }

    private static SettingsBackup.Data data(int scale, CardStyle selected,
            Integer x, Integer y, boolean dragHandleVisible) throws IOException {
        return dataWithGrid(scale, selected, x, y, dragHandleVisible, 2, 2);
    }

    private static SettingsBackup.Data dataWithGrid(int scale, CardStyle selected,
            Integer x, Integer y, int columns, int rows) throws IOException {
        return dataWithGrid(scale, selected, x, y, true, columns, rows);
    }

    private static SettingsBackup.Data dataWithGrid(int scale, CardStyle selected,
            Integer x, Integer y, boolean dragHandleVisible, int columns, int rows)
            throws IOException {
        WidgetAppearance compactAppearance = WidgetAppearance.defaults(CardStyle.COMPACT);
        WidgetAppearance squareDefaults = WidgetAppearance.defaults(CardStyle.SQUARE);
        WidgetAppearance squareAppearance = new WidgetAppearance(
                squareDefaults.metadataProgressGapDp,
                squareDefaults.controlPanelHeightDp,
                squareDefaults.controlIconScalePercent,
                squareDefaults.controlSpreadPercent,
                squareDefaults.controlBottomInsetDp,
                squareDefaults.topInsetDp,
                27,
                squareDefaults.topRowTextSizeSp,
                squareDefaults.titleTextSizeSp,
                squareDefaults.subtitleTextSizeSp,
                squareDefaults.subtitleGapDp,
                squareDefaults.timeTextSizeSp,
                squareDefaults.progressGapDp,
                squareDefaults.progressThicknessDp);
        return new SettingsBackup.Data(
                true,
                true,
                dragHandleVisible,
                scale,
                selected,
                x,
                y,
                new SettingsBackup.StyleData(481, 302, compactAppearance),
                new SettingsBackup.StyleData(512, 506, squareAppearance),
                columns, rows, true);
    }

    @Test public void sourceTilesRoundTripAndDefaultForOlderFiles() throws Exception {
        SettingsBackup.Data base = data(15, CardStyle.COMPACT, null, null);
        assertEquals(SourceTile.DEFAULT, base.sourceTiles);
        base.sourceTiles = java.util.List.of(SourceTile.player("ru.yandex.music"),
                SourceTile.source(MediaSource.Id.BT));
        JSONObject root = new JSONObject(SettingsBackup.encode(base, "test"));
        assertEquals("player:ru.yandex.music",
                root.getJSONObject("settings").getJSONArray("sourceTiles").getString(0));
        assertEquals(base.sourceTiles, SettingsBackup.decode(root.toString()).sourceTiles);
        root.getJSONObject("settings").put("sourceTiles",
                new org.json.JSONArray().put("BT").put("NEW_SOURCE"));
        assertEquals(java.util.List.of(SourceTile.source(MediaSource.Id.BT)),
                SettingsBackup.decode(root.toString()).sourceTiles);
        root.getJSONObject("settings").put("sourceTiles", new org.json.JSONArray().put("CPAA").put("USB"));
        assertEquals("CARPLAY,ANDROID_AUTO,USB", SourceTile.encode(SettingsBackup.decode(root.toString()).sourceTiles));
        root.getJSONObject("settings").put("sourceTiles", new org.json.JSONArray().put(7));
        assertThrows(IOException.class, () -> SettingsBackup.decode(root.toString()));
        root.getJSONObject("settings").put("sourceTiles", "BT");
        assertThrows(IOException.class, () -> SettingsBackup.decode(root.toString()));
        root.getJSONObject("settings").remove("sourceTiles");
        assertEquals(SourceTile.DEFAULT, SettingsBackup.decode(root.toString()).sourceTiles);
    }

    @Test public void playerIconStyleRoundTripsAndDefaultsToColour() throws Exception {
        SettingsBackup.Data base = data(15, CardStyle.COMPACT, null, null);
        assertFalse(base.playerIconsMono);
        base.playerIconsMono = true;
        JSONObject root = new JSONObject(SettingsBackup.encode(base, "test"));
        assertTrue(SettingsBackup.decode(root.toString()).playerIconsMono);
        root.getJSONObject("settings").put("playerIconsMono", "yes");
        assertThrows(IOException.class, () -> SettingsBackup.decode(root.toString()));
        root.getJSONObject("settings").remove("playerIconsMono");
        assertFalse(SettingsBackup.decode(root.toString()).playerIconsMono);
    }

    @Test public void playerActionsCountRoundTripsAndDefaultsForOlderFiles() throws Exception {
        SettingsBackup.Data base = data(15, CardStyle.COMPACT, null, null);
        assertEquals(Prefs.DEFAULT_PLAYER_ACTIONS, base.playerActionsCount);
        JSONObject root = new JSONObject(SettingsBackup.encode(base, "test"));
        root.getJSONObject("settings").put("playerActionsCount", 5);
        assertEquals(5, SettingsBackup.decode(root.toString()).playerActionsCount);
        root.getJSONObject("settings").put("hiddenPlayerActions",
                new JSONObject().put("com.aimp.player",
                        new org.json.JSONArray().put("com.aimp.service.action.toggleRepeatMode")));
        assertEquals(java.util.Map.of("com.aimp.player",
                        java.util.List.of("com.aimp.service.action.toggleRepeatMode")),
                SettingsBackup.decode(root.toString()).playerActionRules.hidden);
        root.getJSONObject("settings").put("hiddenPlayerActions",
                new JSONObject().put("com.aimp.player", new org.json.JSONArray().put(7)));
        assertThrows(IOException.class, () -> SettingsBackup.decode(root.toString()));
        root.getJSONObject("settings").put("hiddenPlayerActions", new JSONObject());
        root.getJSONObject("settings").put("playerActionOrder", new JSONObject().put(
                "ru.yandex.music", new org.json.JSONArray().put("actionLike").put("actionDislike")));
        root.getJSONObject("settings").put("playerActionIds", new JSONObject().put(
                "ru.yandex.music", new org.json.JSONArray().put("actionDislike").put("actionLike")));
        var ordered = SettingsBackup.decode(root.toString()).playerActionRules;
        assertEquals(java.util.List.of("actionLike", "actionDislike"),
                ordered.order.get("ru.yandex.music"));
        assertEquals(java.util.List.of("actionDislike", "actionLike"),
                ordered.published.get("ru.yandex.music"));
        root.getJSONObject("settings").remove("playerActionOrder");
        root.getJSONObject("settings").remove("playerActionIds");
        assertTrue("early schema 14 files without order still import",
                SettingsBackup.decode(root.toString()).playerActionRules.order.isEmpty());

        root.getJSONObject("settings").put("playerActionsCount", Prefs.MAX_PLAYER_ACTIONS + 1);
        assertThrows(IOException.class, () -> SettingsBackup.decode(root.toString()));

        root.put("schemaVersion", 13);
        root.getJSONObject("settings").remove("playerActionsCount");
        root.getJSONObject("settings").remove("hiddenPlayerActions");
        assertEquals(Prefs.DEFAULT_PLAYER_ACTIONS,
                SettingsBackup.decode(root.toString()).playerActionsCount);
        assertTrue(SettingsBackup.decode(root.toString()).playerActionRules.hidden.isEmpty());
    }

    @Test public void playerArrowBindingsRoundTripAndDefaultToStandard() throws Exception {
        SettingsBackup.Data base = data(15, CardStyle.COMPACT, null, null);
        JSONObject root = new JSONObject(SettingsBackup.encode(base, "test"));
        JSONObject settings = root.getJSONObject("settings");
        String player = "ru.mts.music.android";
        settings.put("playerActionPrevious", new JSONObject().put(player,
                new org.json.JSONArray().put("mts.music.action.prev")));
        settings.put("playerActionNext", new JSONObject().put(player,
                new org.json.JSONArray().put("mts.music.action.next")));
        var restored = SettingsBackup.decode(root.toString());
        var rules = SettingsBackup.decode(SettingsBackup.encode(restored, "test")).playerActionRules;
        assertEquals("mts.music.action.prev",
                rules.arrowId(PlayerActionFilter.Arrow.PREVIOUS, player));
        assertEquals("mts.music.action.next",
                rules.arrowId(PlayerActionFilter.Arrow.NEXT, player));

        settings.remove("playerActionNext");
        var legacy = SettingsBackup.decode(root.toString());
        assertEquals("", legacy.playerActionRules.arrowId(PlayerActionFilter.Arrow.NEXT, player));
        settings.put("playerActionNext", new JSONObject().put(player,
                new org.json.JSONArray().put("first").put("second")));
        assertThrows(IOException.class, () -> SettingsBackup.decode(root.toString()));
    }

    @Test public void cardOpensPlayerRoundTripsAndDefaultsToOn() throws Exception {
        SettingsBackup.Data base = data(15, CardStyle.COMPACT, null, null);
        assertTrue(base.cardOpensPlayer);
        JSONObject root = new JSONObject(SettingsBackup.encode(base, "test"));
        assertTrue(root.getJSONObject("settings").getBoolean("cardOpensPlayer"));
        root.getJSONObject("settings").put("cardOpensPlayer", false);
        assertFalse(SettingsBackup.decode(root.toString()).cardOpensPlayer);
        root.getJSONObject("settings").put("cardOpensPlayer", "false");
        assertThrows(IOException.class, () -> SettingsBackup.decode(root.toString()));
        root.getJSONObject("settings").remove("cardOpensPlayer");
        assertTrue(SettingsBackup.decode(root.toString()).cardOpensPlayer);
    }

    @Test public void statusBarMediaRoundTripsAndDefaultsToOff() throws Exception {
        SettingsBackup.Data base = data(15, CardStyle.COMPACT, null, null);
        assertFalse(base.statusBarMedia);
        JSONObject root = new JSONObject(SettingsBackup.encode(base, "test"));
        assertFalse(root.getJSONObject("settings").getBoolean("statusBarMedia"));
        root.getJSONObject("settings").put("statusBarMedia", true);
        assertTrue(SettingsBackup.decode(root.toString()).statusBarMedia);
        root.getJSONObject("settings").put("statusBarMedia", "true");
        assertThrows(IOException.class, () -> SettingsBackup.decode(root.toString()));
        root.getJSONObject("settings").remove("statusBarMedia");
        assertFalse(SettingsBackup.decode(root.toString()).statusBarMedia);

        assertEquals(StatusBarScene.Format.DEFAULT, base.statusBarFormat);
        root.getJSONObject("settings").put("statusBarFormat",
                StatusBarScene.Format.ARTIST_TITLE.preferenceValue);
        assertEquals(StatusBarScene.Format.ARTIST_TITLE,
                SettingsBackup.decode(root.toString()).statusBarFormat);
        root.getJSONObject("settings").put("statusBarFormat", 9);
        assertThrows(IOException.class, () -> SettingsBackup.decode(root.toString()));
        root.getJSONObject("settings").remove("statusBarFormat");
        assertEquals(StatusBarScene.Format.DEFAULT,
                SettingsBackup.decode(root.toString()).statusBarFormat);
    }

    @Test public void colorThemeAndLauncherSyncRoundTripAndDefault() throws Exception {
        SettingsBackup.Data base = data(17, CardStyle.COMPACT, null, null);
        base.themeSyncLauncher = false;
        base.colorTheme = AtlasTheme.TEAL;
        base.syncOpacity = false;

        String json = SettingsBackup.encode(base, "test");
        SettingsBackup.Data restored = SettingsBackup.decode(json);
        assertFalse(restored.themeSyncLauncher);
        assertEquals(AtlasTheme.TEAL, restored.colorTheme);
        assertFalse(restored.syncOpacity);

        JSONObject root = new JSONObject(json);
        root.getJSONObject("settings").remove("themeSyncLauncher");
        root.getJSONObject("settings").remove("colorTheme");
        root.getJSONObject("settings").remove("syncOpacity");
        SettingsBackup.Data legacy = SettingsBackup.decode(root.toString());
        assertTrue(legacy.themeSyncLauncher);
        assertEquals(AtlasTheme.ATLAS, legacy.colorTheme);
        assertTrue(legacy.syncOpacity);
    }
}
