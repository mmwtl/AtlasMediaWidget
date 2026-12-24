package com.mmwtl.atlasmediawidget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.AbsListView;
import android.widget.FrameLayout;
import android.widget.BaseAdapter;
import android.widget.GridView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.view.ViewGroup;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class MediaCardView extends FrameLayout {
    interface Listener {
        boolean onDragTouch(View view, MotionEvent event);
        void onCommand(String command);
        void onSeek(long positionMs);
        void onSource(SourceTile tile);
        void onOpenSource();
        void onRadioStationsRequested();
        void onRadioStation(RadioStation station);
        default void onRadioFavorite(RadioStationLists.FavoriteChange change) {}
        void onRadioArtworkRequested(RadioStation station);
        void onCustomAction(String action);
        /** Shares one live-stream clock between redraws; null gives the card its own. */
        default LiveListeningClock liveClock() { return null; }
    }

    private static final int PROGRESS_MAX = 10_000;
    static final int MAX_CUSTOM_ACTIONS = Prefs.MAX_PLAYER_ACTIONS;
    private static final long CHOOSER_AUTO_HIDE_MS = 10_000L;

    private final Listener listener;
    private final LiveListeningClock liveClock;
    private final CardStyle style;
    private final int cardWidth;
    private final int cardHeight;
    private final float widthScale;
    private final float heightScale;
    private final float uiScale;
    private final WidgetAppearance appearance;
    private final boolean radioSavedNavigation;
    private final boolean dragHandleVisible;
    private final int favoriteColumns;
    private final int favoriteRows;
    private final ImageView artwork;
    private final ImageView artworkThumbnail;
    private final ImageView placeholder;
    private final LinearLayout sourcePill;
    private final SourceGlyphView sourceGlyph;
    /** The playing player's icon in place of the Online glyph. */
    private final ImageView sourceAppIcon;
    private String sourceAppIconKey = "";
    private final TextView sourceLabel;
    private final FrameLayout sourceChooser;
    private final LinearLayout sourceOptions;
    private final TextView statusPill;
    private final LinearLayout metadata;
    private final PyramidTitleView title;
    private final TextView subtitle;
    private final LinearLayout progressRow;
    private final LinearLayout radioScaleRow;
    private final RadioScaleView radioScale;
    private final SeekBar progress;
    private final TextView elapsed;
    private final TextView duration;
    private final View divider;
    private final FrameLayout controls;
    private final View controlsBand;
    /** Opacity of everything over the backdrop, 0…1. */
    private final float contentAlpha;
    private final TransportButton previous;
    private final TransportButton playPause;
    private final TransportButton next;
    private final LinearLayout radioActions;
    private final LinearLayout favoritesButton;
    private final ImageView favoritesIcon;
    private final ImageView radioHeart;
    private RadioStationLists.FavoriteChange radioFavoriteChange;
    private RadioStationLists stationLists = RadioStationLists.EMPTY;
    private final LinearLayout customActionsRow;
    private final List<MediaCustomAction> shownCustomActions = new ArrayList<>();
    private final int customActionSlotWidth;
    private int customActionLimit = Prefs.DEFAULT_PLAYER_ACTIONS;
    private PlayerActionFilter.Rules customActionRules = PlayerActionFilter.Rules.NONE;
    private final FrameLayout favoritesChooser;
    private final TextView favoritesEmpty;
    private final GridView favoritesGrid;
    private final FavoriteStationAdapter favoritesAdapter;
    private int favoriteTileHeight;
    private int favoriteColumnWidth;
    private List<SourceTile> sourceTiles = SourceTile.DEFAULT;
    private boolean playerIconsMono;
    /** Tiles of the last rendered chooser, matching the option views by index. */
    private final List<SourceTile> shownTiles = new ArrayList<>();
    /** Rows of the last rendered chooser. */
    private SourceGrid shownGrid = SourceGrid.plan(0, 1, 1, 1, 1);
    private final Map<String, Bitmap> radioArtwork = new HashMap<>();
    private final Set<String> failedRadioArtwork = new HashSet<>();
    private List<RadioStation> favoriteStations = List.of();
    private boolean favoritesLoading;
    private MediaSnapshot snapshot;
    private MediaSource.Id activeSource = MediaSource.Id.UNKNOWN;
    private boolean seeking;
    private boolean hasArtwork;
    private boolean hasMedia;
    private boolean liveStream;
    private long pendingSeekPosition = -1L;
    private long pendingSeekAtElapsedRealtime = -1L;
    private MediaSnapshot pendingSeekSnapshot;
    private long lastElapsedSecond = Long.MIN_VALUE;
    private int lastRenderedProgress = Integer.MIN_VALUE;
    private boolean progressOnly;
    private final Runnable chooserAutoHide = this::hideOpenChooser;

    MediaCardView(Context context, int requestedWidthPx, int requestedHeightPx,
            int maxWidthPx, int maxHeightPx, CardStyle style,
            WidgetAppearance appearance, boolean radioSavedNavigation,
            boolean dragHandleVisible, Listener listener) {
        this(context, requestedWidthPx, requestedHeightPx, maxWidthPx, maxHeightPx, style,
                appearance, radioSavedNavigation, dragHandleVisible,
                Prefs.DEFAULT_RADIO_FAVORITES_GRID_COLUMNS,
                Prefs.DEFAULT_RADIO_FAVORITES_GRID_ROWS, listener);
    }

    MediaCardView(Context context, int requestedWidthPx, int requestedHeightPx,
            int maxWidthPx, int maxHeightPx, CardStyle style,
            WidgetAppearance appearance, boolean radioSavedNavigation,
            boolean dragHandleVisible, int favoriteColumns, int favoriteRows,
            Listener listener) {
        super(context);
        this.listener = listener;
        LiveListeningClock sharedClock = listener.liveClock();
        this.liveClock = sharedClock != null ? sharedClock : new LiveListeningClock();
        this.style = style;
        this.appearance = appearance;
        this.radioSavedNavigation = radioSavedNavigation;
        this.dragHandleVisible = dragHandleVisible;
        this.favoriteColumns = Math.max(Prefs.MIN_RADIO_FAVORITES_GRID_COLUMNS,
                Math.min(Prefs.MAX_RADIO_FAVORITES_GRID_COLUMNS, favoriteColumns));
        this.favoriteRows = Math.max(Prefs.MIN_RADIO_FAVORITES_GRID_ROWS,
                Math.min(Prefs.MAX_RADIO_FAVORITES_GRID_ROWS, favoriteRows));
        cardWidth = Math.min(maxWidthPx, Math.max(Prefs.MIN_CARD_WIDTH_PX, requestedWidthPx));
        cardHeight = Math.min(maxHeightPx, Math.max(Prefs.MIN_CARD_HEIGHT_PX, requestedHeightPx));
        widthScale = cardWidth / (float) Ui.dp(context, style.defaultWidthDp);
        heightScale = cardHeight / (float) Ui.dp(context, style.defaultHeightDp);
        uiScale = Math.max(0.72f, Math.min(1.75f, Math.min(widthScale, heightScale)));
        setMinimumWidth(cardWidth);
        setMinimumHeight(cardHeight);
        // A solid backdrop replaces the full-bleed artwork and its dimming gradient.
        boolean solidBackdrop = appearance.backdrop.solidFor(style);
        int backdropAlpha = appearance.backdrop.backdropAlphaFor(style);
        int surface = color(R.color.card_background);
        // The artwork layer carries its own surface; the clear background only shapes the outline.
        setBackground(Ui.background(solidBackdrop ? appearance.backdrop.argb(surface)
                        : surface & 0xFFFFFF, appearance.cornerRadiusDp, context));
        setClipToOutline(true);
        setClickable(true);

        artwork = new ImageView(context);
        artwork.setScaleType(ImageView.ScaleType.CENTER_CROP);
        // The artwork, its placeholder and its veil fade together, as one translucent picture.
        FrameLayout artworkLayer = new FrameLayout(context);
        artworkLayer.setBackgroundColor(surface);
        artworkLayer.setAlpha(appearance.backdrop.artworkAlpha / 255f);
        artworkLayer.setVisibility(solidBackdrop ? GONE : VISIBLE);
        addView(artworkLayer, match());
        artworkLayer.addView(artwork, match());

        placeholder = new ImageView(context);
        placeholder.setImageResource(R.drawable.ic_sound_wave);
        placeholder.setImageTintList(android.content.res.ColorStateList.valueOf(
                color(R.color.card_progress)));
        placeholder.setScaleType(ImageView.ScaleType.FIT_CENTER);
        placeholder.setAlpha(0.22f);
        placeholder.setPadding(d(7), d(7), d(7), d(7));
        placeholder.setContentDescription("Звуковая дорожка — обложка отсутствует");
        artworkLayer.addView(placeholder);

        View scrim = new View(context);
        scrim.setBackground(new GradientDrawable(
                GradientDrawable.Orientation.TOP_BOTTOM,
                appearance.coverDimPreset.colors(style, color(R.color.card_background))));
        artworkLayer.addView(scrim, match());

        // Keeps the transport buttons on an opaque strip over a translucent backdrop.
        controlsBand = new View(context);
        controlsBand.setBackgroundColor(0xFF000000 | appearance.backdrop.rgb(surface));
        controlsBand.setVisibility(GONE);
        addView(controlsBand);

        int topPillHeightDp = Math.max(38, appearance.topRowTextSizeSp + 24);
        // The top row gets the same kind of strip, as deep below the pills as above them.
        View topRowBand = new View(context);
        topRowBand.setBackgroundColor(0xFF000000 | appearance.backdrop.rgb(surface));
        topRowBand.setVisibility(appearance.backdrop.opaqueTopRowFor(style) ? VISIBLE : GONE);
        addView(topRowBand, new LayoutParams(LayoutParams.MATCH_PARENT,
                by(appearance.topInsetDp) * 2 + d(topPillHeightDp), Gravity.TOP));

        View border = new View(context);
        GradientDrawable borderDrawable = new GradientDrawable();
        borderDrawable.setColor(Color.TRANSPARENT);
        borderDrawable.setCornerRadius(cornerRadiusPx());
        // The outline fades with the backdrop, so a clear card leaves no frame behind.
        int outline = color(R.color.card_outline);
        int borderAlpha = Color.alpha(outline) * backdropAlpha / 255;
        borderDrawable.setStroke(Math.max(1, d(1)), borderAlpha << 24 | outline & 0xFFFFFF);
        border.setBackground(borderDrawable);
        addView(border, match());

        int topPillIconDp = Math.max(21, appearance.topRowTextSizeSp + 12);
        int topEndInsetDp = dragHandleVisible ? 47 : Math.max(8,
                appearance.contentInsetDp - (style == CardStyle.COMPACT ? 4 : 8));

        sourcePill = new LinearLayout(context);
        sourcePill.setGravity(Gravity.CENTER_VERTICAL);
        sourcePill.setPadding(d(11), 0, d(15), 0);
        sourcePill.setBackground(pillBackground(context, color(R.color.card_pill),
                color(R.color.card_pill_stroke), d(19)));
        sourceGlyph = new SourceGlyphView(context);
        sourcePill.addView(sourceGlyph,
                new LinearLayout.LayoutParams(d(topPillIconDp), d(topPillIconDp)));
        sourceAppIcon = new ImageView(context);
        sourceAppIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        sourceAppIcon.setVisibility(GONE);
        sourcePill.addView(sourceAppIcon,
                new LinearLayout.LayoutParams(d(topPillIconDp), d(topPillIconDp)));
        TextView sourceDot = text("●", 8, color(R.color.card_source_dot), Typeface.BOLD);
        LinearLayout.LayoutParams dotParams = wrap();
        dotParams.leftMargin = d(7);
        sourcePill.addView(sourceDot, dotParams);
        sourceLabel = text("MEDIA", appearance.topRowTextSizeSp,
                color(R.color.card_text), Typeface.BOLD);
        sourceLabel.setLetterSpacing(0.05f);
        LinearLayout.LayoutParams sourceTextParams = wrap();
        sourceTextParams.leftMargin = d(5);
        sourcePill.addView(sourceLabel, sourceTextParams);
        sourcePill.setOnClickListener(v -> toggleSourceChooser());
        LayoutParams sourcePillParams = new LayoutParams(LayoutParams.WRAP_CONTENT,
                d(topPillHeightDp));
        sourcePillParams.gravity = Gravity.TOP | Gravity.START;
        sourcePillParams.leftMargin = bx(Math.max(8,
                appearance.contentInsetDp - (style == CardStyle.COMPACT ? 4 : 8)));
        sourcePillParams.topMargin = by(appearance.topInsetDp);
        addView(sourcePill, sourcePillParams);

        statusPill = text("", Math.max(8, appearance.topRowTextSizeSp - 2),
                color(R.color.card_error), Typeface.NORMAL);
        statusPill.setGravity(Gravity.CENTER);
        statusPill.setMaxLines(1);
        statusPill.setPadding(d(11), 0, d(11), 0);
        LayoutParams statusParams = new LayoutParams(LayoutParams.WRAP_CONTENT,
                d(Math.max(31, appearance.topRowTextSizeSp + 20)));
        statusParams.gravity = Gravity.TOP | Gravity.END;
        statusParams.topMargin = by(appearance.topInsetDp + 3);
        statusParams.rightMargin = bx(49);
        addView(statusPill, statusParams);

        favoritesButton = new LinearLayout(context);
        favoritesButton.setGravity(Gravity.CENTER_VERTICAL);
        favoritesButton.setPadding(d(11), 0, d(15), 0);
        favoritesIcon = new ImageView(context);
        favoritesIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        favoritesIcon.setImageResource(R.drawable.ic_radio_favorites);
        favoritesIcon.setImageTintList(
                android.content.res.ColorStateList.valueOf(color(R.color.card_text)));
        LinearLayout.LayoutParams favoritesIconParams = new LinearLayout.LayoutParams(
                d(topPillIconDp), d(topPillIconDp));
        favoritesIconParams.rightMargin = d(7);
        favoritesButton.addView(favoritesIcon, favoritesIconParams);
        TextView favoritesLabel = text("ИЗБРАННОЕ", appearance.topRowTextSizeSp,
                color(R.color.card_text), Typeface.BOLD);
        favoritesLabel.setLetterSpacing(0.05f);
        favoritesButton.addView(favoritesLabel, wrap());
        favoritesButton.setClickable(true);
        favoritesButton.setFocusable(true);
        favoritesButton.setContentDescription("Лайкнутые радиостанции");
        favoritesButton.setBackground(pillBackground(context, color(R.color.card_pill),
                color(R.color.card_pill_stroke), d(19)));
        favoritesButton.setVisibility(GONE);
        favoritesButton.setOnClickListener(v -> toggleFavoritesChooser());
        radioActions = new LinearLayout(context);
        radioActions.setGravity(Gravity.CENTER_VERTICAL);

        radioHeart = new ImageView(context);
        radioHeart.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int heartWidth = d(Math.max(48, topPillHeightDp));
        int heartHorizontalInset = (heartWidth - d(topPillIconDp)) / 2;
        int heartVerticalInset = (d(topPillHeightDp) - d(topPillIconDp)) / 2;
        radioHeart.setPadding(heartHorizontalInset, heartVerticalInset,
                heartHorizontalInset, heartVerticalInset);
        radioHeart.setBackground(pillBackground(context, color(R.color.card_pill),
                color(R.color.card_pill_stroke), d(19)));
        radioHeart.setVisibility(GONE);
        radioHeart.setFocusable(true);
        radioHeart.setOnClickListener(v -> {
            if (radioFavoriteChange != null) listener.onRadioFavorite(radioFavoriteChange);
        });
        LinearLayout.LayoutParams heartParams = new LinearLayout.LayoutParams(
                heartWidth, LayoutParams.MATCH_PARENT);
        heartParams.rightMargin = d(6);
        radioActions.addView(radioHeart, heartParams);
        radioActions.addView(favoritesButton, new LinearLayout.LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.MATCH_PARENT));

        LayoutParams radioActionsParams = new LayoutParams(
                LayoutParams.WRAP_CONTENT, d(topPillHeightDp));
        radioActionsParams.gravity = Gravity.TOP | Gravity.END;
        radioActionsParams.topMargin = by(appearance.topInsetDp);
        radioActionsParams.rightMargin = bx(topEndInsetDp);
        addView(radioActions, radioActionsParams);
        radioActions.addOnLayoutChangeListener((view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> updateStatusPillPosition());

        // Player-defined buttons (like, shuffle, …) share one pill in the favorites slot outside
        // radio. Icons arrive trimmed to their glyph, so they take the source glyph's size.
        customActionsRow = new LinearLayout(context);
        customActionsRow.setGravity(Gravity.CENTER_VERTICAL);
        // Edges stay 12dp from the glyphs (2 + 10) while neighbours sit 20dp apart.
        customActionsRow.setPadding(d(2), 0, d(2), 0);
        customActionsRow.setBackground(pillBackground(context, color(R.color.card_pill),
                color(R.color.card_pill_stroke), d(19)));
        customActionsRow.setVisibility(GONE);
        customActionSlotWidth = d(topPillIconDp) + d(20);
        int customIconInset = Math.max(0, (d(topPillHeightDp) - d(topPillIconDp)) / 2);
        for (int index = 0; index < MAX_CUSTOM_ACTIONS; index++) {
            ImageView button = new ImageView(context);
            button.setScaleType(ImageView.ScaleType.FIT_CENTER);
            button.setImageTintList(android.content.res.ColorStateList.valueOf(color(R.color.card_text)));
            button.setPadding(d(10), customIconInset, d(10), customIconInset);
            button.setClickable(true);
            button.setFocusable(true);
            button.setVisibility(GONE);
            final int slot = index;
            button.setOnClickListener(v -> {
                if (slot < shownCustomActions.size()) {
                    listener.onCustomAction(shownCustomActions.get(slot).action);
                }
            });
            customActionsRow.addView(button, new LinearLayout.LayoutParams(
                    customActionSlotWidth, LayoutParams.MATCH_PARENT));
        }
        LayoutParams customActionsParams = new LayoutParams(
                LayoutParams.WRAP_CONTENT, d(topPillHeightDp));
        customActionsParams.gravity = Gravity.TOP | Gravity.END;
        customActionsParams.topMargin = by(appearance.topInsetDp);
        customActionsParams.rightMargin = bx(topEndInsetDp);
        addView(customActionsRow, customActionsParams);
        customActionsRow.addOnLayoutChangeListener((view, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> updateStatusPillPosition());

        TextView dragHandle = text("⋮", style == CardStyle.COMPACT ? 27 : 29,
                color(R.color.card_text_secondary), Typeface.BOLD);
        dragHandle.setGravity(Gravity.CENTER);
        dragHandle.setContentDescription("Перетащить виджет");
        dragHandle.setOnTouchListener(listener::onDragTouch);
        dragHandle.setVisibility(dragHandleVisible ? VISIBLE : GONE);
        LayoutParams dragParams = new LayoutParams(d(43), d(50));
        dragParams.gravity = Gravity.TOP | Gravity.END;
        dragParams.topMargin = by(5);
        dragParams.rightMargin = bx(3);
        addView(dragHandle, dragParams);

        metadata = new LinearLayout(context);
        metadata.setGravity(style == CardStyle.COMPACT
                ? Gravity.BOTTOM | Gravity.START : Gravity.CENTER_VERTICAL);
        artworkThumbnail = new ImageView(context) {
            private final Path roundedClip = new Path();

            @Override protected void onSizeChanged(int width, int height,
                    int oldWidth, int oldHeight) {
                super.onSizeChanged(width, height, oldWidth, oldHeight);
                roundedClip.reset();
                roundedClip.addRoundRect(0, 0, width, height, d(10), d(10), Path.Direction.CW);
            }

            @Override protected void onDraw(Canvas canvas) {
                int save = canvas.save();
                canvas.clipPath(roundedClip);
                super.onDraw(canvas);
                canvas.restoreToCount(save);
            }
        };
        artworkThumbnail.setScaleType(ImageView.ScaleType.CENTER_CROP);
        artworkThumbnail.setBackground(Ui.background(color(R.color.card_nested), 10 * uiScale, context));
        metadata.addView(artworkThumbnail, new LinearLayout.LayoutParams(
                d(appearance.thumbnailSizeDp), d(appearance.thumbnailSizeDp)));
        showThumbnailPlaceholder();

        LinearLayout textColumn = new LinearLayout(context);
        textColumn.setOrientation(LinearLayout.VERTICAL);
        textColumn.setGravity(Gravity.CENTER_VERTICAL);
        title = new PyramidTitleView(context);
        styleText(title, appearance.titleTextSizeSp, color(R.color.card_text), Typeface.BOLD);
        title.setTitle(getResources().getString(R.string.unknown_track));
        title.setMaxLines(2);
        title.setLineSpacing(d(2), 1.06f);
        title.setShadowLayer(d(2), 0, d(1), color(R.color.card_text_shadow));
        textColumn.addView(title, fullWrap());
        subtitle = text("", appearance.subtitleTextSizeSp,
                color(R.color.card_text_subtitle), Typeface.NORMAL);
        subtitle.setMaxLines(1);
        metadata.setClipChildren(true);
        LinearLayout.LayoutParams subtitleParams = fullWrap();
        subtitleParams.topMargin = d(appearance.subtitleGapDp);
        textColumn.addView(subtitle, subtitleParams);
        LinearLayout.LayoutParams textColumnParams = new LinearLayout.LayoutParams(
                0, LayoutParams.WRAP_CONTENT, 1f);
        textColumnParams.leftMargin = d(15);
        metadata.addView(textColumn, textColumnParams);
        addView(metadata);

        progressRow = new LinearLayout(context);
        progressRow.setGravity(Gravity.CENTER_VERTICAL);
        elapsed = text("–:––", appearance.timeTextSizeSp,
                color(R.color.card_text_secondary), Typeface.NORMAL);
        progress = new SeekBar(context);
        progress.setMax(PROGRESS_MAX);
        progress.setPadding(d(6), 0, d(6), 0);
        progress.setSplitTrack(false);
        configureProgressStyle(context, progress, uiScale, appearance.progressThicknessDp);
        duration = text("–:––", appearance.timeTextSizeSp,
                color(R.color.card_text_secondary), Typeface.NORMAL);
        duration.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        int timeWidth = d(Math.max(style == CardStyle.COMPACT ? 46 : 58,
                appearance.timeTextSizeSp * 3.6f));
        progressRow.addView(elapsed, new LinearLayout.LayoutParams(timeWidth, LayoutParams.WRAP_CONTENT));
        progressRow.addView(progress, new LinearLayout.LayoutParams(0, d(30), 1f));
        progressRow.addView(duration, new LinearLayout.LayoutParams(timeWidth, LayoutParams.WRAP_CONTENT));
        addView(progressRow);

        radioScaleRow = new LinearLayout(context);
        radioScaleRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView bandStart = text("", appearance.timeTextSizeSp, color(R.color.card_text_secondary), Typeface.NORMAL);
        radioScale = new RadioScaleView(context, uiScale, appearance.progressThicknessDp);
        TextView bandEnd = text("", appearance.timeTextSizeSp, color(R.color.card_text_secondary), Typeface.NORMAL);
        bandEnd.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        radioScaleRow.addView(bandStart, new LinearLayout.LayoutParams(timeWidth, LayoutParams.WRAP_CONTENT));
        radioScaleRow.addView(radioScale, new LinearLayout.LayoutParams(0, d(30), 1f));
        radioScaleRow.addView(bandEnd, new LinearLayout.LayoutParams(timeWidth, LayoutParams.WRAP_CONTENT));
        addView(radioScaleRow);

        divider = new View(context);
        divider.setBackgroundColor(color(R.color.card_divider));
        addView(divider);

        controls = new FrameLayout(context);
        previous = new TransportButton(context, TransportButton.Type.PREVIOUS);
        playPause = new TransportButton(context, TransportButton.Type.PLAY_PAUSE);
        next = new TransportButton(context, TransportButton.Type.NEXT);
        controls.addView(previous);
        controls.addView(playPause);
        controls.addView(next);
        addView(controls);

        sourceChooser = new FrameLayout(context);
        sourceChooser.setVisibility(GONE);
        sourceChooser.setClickable(true);
        sourceChooser.setPadding(d(12), d(10), d(12), d(10));
        sourceChooser.setBackground(pillBackground(context, color(R.color.card_panel),
                color(R.color.card_panel_stroke), d(22)));
        sourceOptions = new LinearLayout(context);
        sourceOptions.setOrientation(LinearLayout.VERTICAL);
        sourceChooser.addView(sourceOptions, match());
        sourceChooser.setOnClickListener(v -> hideSourceChooser());
        addView(sourceChooser);

        favoritesChooser = new FrameLayout(context);
        favoritesChooser.setVisibility(GONE);
        favoritesChooser.setClickable(true);
        favoritesChooser.setPadding(d(12), d(10), d(12), d(10));
        favoritesChooser.setBackground(
                pillBackground(context, color(R.color.card_panel),
                        color(R.color.card_panel_stroke), d(22)));
        LinearLayout favoritesContent = new LinearLayout(context);
        favoritesContent.setOrientation(LinearLayout.VERTICAL);
        favoritesEmpty = text("Загрузка…", style == CardStyle.COMPACT ? 14 : 16,
                color(R.color.card_text_secondary), Typeface.NORMAL);
        favoritesEmpty.setGravity(Gravity.CENTER);
        favoritesContent.addView(favoritesEmpty,
                new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
        favoritesGrid = new GridView(context);
        favoritesGrid.setNumColumns(this.favoriteColumns);
        favoritesGrid.setHorizontalSpacing(d(6));
        favoritesGrid.setVerticalSpacing(d(6));
        favoritesGrid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        favoritesGrid.setGravity(Gravity.CENTER);
        favoritesGrid.setPadding(d(4), d(2), d(4), d(4));
        favoritesGrid.setClipToPadding(true);
        favoritesGrid.setSelector(android.R.color.transparent);
        favoritesGrid.setVerticalScrollBarEnabled(true);
        favoritesAdapter = new FavoriteStationAdapter();
        favoritesGrid.setAdapter(favoritesAdapter);
        favoritesGrid.setOnItemClickListener((parent, view, position, id) -> {
            RadioStation station = favoritesAdapter.getItem(position);
            hideFavoritesChooser();
            listener.onRadioStation(station);
        });
        favoritesContent.addView(favoritesGrid,
                new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f));
        favoritesChooser.addView(favoritesContent, match());
        addView(favoritesChooser);
        // Everything over the backdrop fades by the content opacity; the backdrop has its own.
        contentAlpha = appearance.backdrop.contentAlpha / 255f;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child != artworkLayer && child != controlsBand && child != topRowBand
                    && child != border) {
                child.setAlpha(contentAlpha);
            }
        }
        setOnClickListener(v -> {
            if (favoritesChooser.getVisibility() == VISIBLE) {
                hideFavoritesChooser();
            } else if (sourceChooser.getVisibility() == VISIBLE) {
                hideSourceChooser();
            } else {
                listener.onOpenSource();
            }
        });

        previous.setOnClickListener(v -> listener.onCommand("PREVIOUS"));
        next.setOnClickListener(v -> listener.onCommand("NEXT"));
        playPause.setOnClickListener(v -> {
            if (snapshot == null) return;
            listener.onCommand(PlayPauseActionPolicy.command(
                    activeSource, snapshot.isPlaying(), snapshot.capabilities));
        });
        progress.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int value, boolean fromUser) {
                if (fromUser && snapshot != null && snapshot.duration > 0L) {
                    setElapsed(snapshot.duration * value / PROGRESS_MAX);
                }
            }

            @Override public void onStartTrackingTouch(SeekBar seekBar) {
                seeking = true;
            }

            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                seeking = false;
                if (snapshot != null && snapshot.duration > 0L
                        && snapshot.supports(MediaBridgeContract.CAP_SEEK)) {
                    long position = snapshot.duration * seekBar.getProgress() / PROGRESS_MAX;
                    beginPendingSeek(position);
                    listener.onSeek(position);
                }
            }
        });
        renderDisconnected(getResources().getString(R.string.bridge_connecting));
    }

    // The same measured card supplies RemoteViews pixels and exact click bounds.
    View widgetTarget(String action) {
        if (action.startsWith("custom_")) {
            return customActionsRow.getChildAt(Integer.parseInt(action.substring(7)));
        }
        return switch (action) {
            case "PREVIOUS" -> previous;
            case "PLAY_PAUSE" -> playPause;
            case "NEXT" -> next;
            case "sources" -> sourcePill;
            case "favorites" -> favoritesButton;
            case "radio_heart" -> radioHeart;
            case "seek" -> progressRow;
            case "seek_bar" -> progress;
            case "elapsed" -> elapsed;
            case "duration" -> duration;
            case "source_chooser" -> sourceChooser;
            default -> metadata;
        };
    }

    /** Tiles the chooser shows, in the order of {@link #widgetSourceOption(int)}. */
    List<SourceTile> widgetSourceTiles() { return List.copyOf(shownTiles); }

    View widgetSourceOption(int index) {
        if (index < 0 || index >= shownTiles.size()) return null;
        int row = shownGrid.rowOf(index);
        LinearLayout options = row < 0 ? null : (LinearLayout) sourceOptions.getChildAt(row);
        return options == null ? null : options.getChildAt(shownGrid.columnOf(index));
    }

    void setSourceTiles(List<SourceTile> tiles, boolean monochromePlayerIcons) {
        sourceTiles = tiles == null || tiles.isEmpty() ? SourceTile.DEFAULT : List.copyOf(tiles);
        if (playerIconsMono != monochromePlayerIcons) sourceAppIconKey = "-";
        playerIconsMono = monochromePlayerIcons;
        if (snapshot != null) renderSources(snapshot);
    }

    /**
     * The player tile's icon: the app's own colour icon, or in one-tone mode a drawn logo when
     * the player has one and otherwise a logo reduced from its icon. Null leaves the source glyph.
     */
    private ImageView playerIcon(SourceTile tile, PlayerApps.Info app, int size) {
        if (app == null) return null;
        Drawable icon = playerIconDrawable(tile.playerPackage, app, size);
        if (icon == null) return null;
        ImageView view = new ImageView(getContext());
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        view.setImageDrawable(icon);
        return view;
    }

    private Drawable playerIconDrawable(String packageName, PlayerApps.Info app, int size) {
        if (!app.installed()) return null;
        if (!playerIconsMono) return app.newIcon();
        Integer curated = PlayerIconStyle.CURATED.get(packageName);
        if (curated != null) {
            Drawable logo = getContext().getDrawable(curated).mutate();
            logo.setTint(color(R.color.card_text));
            // Simple Icons fill their box; the card's glyphs keep a margin.
            return new android.graphics.drawable.InsetDrawable(logo, 0.08f);
        }
        Bitmap glyph = PlayerIconStyle.glyph(packageName, app, color(R.color.card_text), size);
        return glyph == null ? null
                : new android.graphics.drawable.BitmapDrawable(getResources(), glyph);
    }

    /** Online shows the playing player's own icon in the pill; other sources keep their glyph. */
    private void setSourcePillIcon(MediaSource.Id source, String ownerPackage) {
        String owner = source.displayId() == MediaSource.Id.ONLINE && ownerPackage != null
                ? ownerPackage : "";
        String key = owner.isEmpty() ? "" : owner + '|' + playerIconsMono;
        if (key.equals(sourceAppIconKey)) return;
        sourceAppIconKey = key;
        Drawable icon = owner.isEmpty() ? null : playerIconDrawable(owner,
                PlayerApps.get(getContext(), owner), sourceAppIcon.getLayoutParams().width);
        sourceAppIcon.setImageDrawable(icon);
        sourceAppIcon.setVisibility(icon == null ? GONE : VISIBLE);
        sourceGlyph.setVisibility(icon == null ? VISIBLE : GONE);
        if (icon == null) sourceAppIconKey = "";
    }

    android.graphics.Rect widgetBounds(View target) {
        android.graphics.Rect bounds = new android.graphics.Rect(0, 0,
                target.getWidth(), target.getHeight());
        offsetDescendantRectToMyCoords(target, bounds);
        bounds.offset(Math.round(target.getTranslationX()), Math.round(target.getTranslationY()));
        return bounds;
    }

    void prepareWidgetArtwork(Bitmap bitmap) {
        setArtwork(bitmap);
        artwork.animate().cancel();
        artwork.setAlpha(bitmap == null ? 0f : 1f);
        // A RemoteViews progress strip is a read-only indicator, with no draggable thumb.
        progress.setThumb(null);
    }

    /** Shows the widget's tapped seek position until a newer snapshot confirms or replaces it. */
    void projectWidgetSeek(long positionMs) {
        if (snapshot != null) beginPendingSeek(positionMs);
    }

    /** Draws only the live progress row, so it can sit exactly over the widget's own strip. */
    void showProgressOnly() {
        progressOnly = true;
        setBackground(null);
        setClipToOutline(false);
        invalidate();
    }

    boolean isProgressVisible() { return progressRow.getVisibility() == VISIBLE; }

    @Override protected boolean drawChild(Canvas canvas, View child, long drawingTime) {
        return (!progressOnly || child == progressRow) && super.drawChild(canvas, child, drawingTime);
    }

    void renderWidgetUnavailable(boolean connected) {
        renderDisconnected(connected ? "Нет данных" : "Нет соединения");
        title.setTitle(connected ? "Нет данных" : "Нет соединения");
        subtitle.setText(connected ? "Ожидание медиаданных" : "Ожидание медиасервиса");
        statusPill.setVisibility(GONE);
    }

    void openWidgetChooser(String action) {
        if ("sources".equals(action)) toggleSourceChooser();
    }

    /**
     * Opens favorites from state the service already holds; the widget must not request stations
     * on every redraw. {@code error} replaces the list, {@code loading} applies only while empty.
     */
    void openWidgetFavorites(RadioStationLists lists, boolean loading, String error) {
        hideSourceChooser();
        if (error != null) setRadioStationsError(error);
        else {
            setRadioStations(lists);
            favoritesLoading = loading;
            updateFavoritesEmptyState();
        }
        favoritesChooser.setVisibility(VISIBLE);
        favoritesChooser.bringToFront();
        radioActions.bringToFront();
        updateContentLayout();
    }

    View widgetFavoritesGrid() { return favoritesGrid; }

    List<RadioStation> widgetFavoriteStations() {
        return favoritesChooser.getVisibility() == VISIBLE && favoritesGrid.getVisibility() == VISIBLE
                ? List.copyOf(favoriteStations) : List.of();
    }

    int favoriteColumns() { return favoriteColumns; }

    /**
     * Draws one favorites tile exactly as the card grid does, for a RemoteViews collection,
     * surrounded by half of the grid spacing on each side.
     */
    Bitmap renderFavoriteTile(RadioStation station) {
        int position = favoriteStations.indexOf(station);
        if (position < 0 || favoriteColumnWidth <= 0 || favoriteTileHeight <= 0) return null;
        View tile = favoritesAdapter.getView(position, null, favoritesGrid);
        tile.measure(MeasureSpec.makeMeasureSpec(favoriteColumnWidth, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(favoriteTileHeight, MeasureSpec.EXACTLY));
        tile.layout(0, 0, favoriteColumnWidth, favoriteTileHeight);
        int gapX = favoritesGrid.getHorizontalSpacing() / 2;
        int gapY = favoritesGrid.getVerticalSpacing() / 2;
        Bitmap bitmap = Bitmap.createBitmap(favoriteColumnWidth + 2 * gapX,
                favoriteTileHeight + 2 * gapY, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.translate(gapX, gapY);
        tile.draw(canvas);
        return bitmap;
    }

    int cardWidth() { return cardWidth; }
    int cardHeight() { return cardHeight; }

    void renderSnapshot(MediaSnapshot value, boolean bridgeConnected) {
        updatePendingSeek(value);
        snapshot = value;
        if (value == null) {
            renderDisconnected(getResources().getString(R.string.bridge_disconnected));
            return;
        }
        activeSource = selectedSource(value);
        hasMedia = MediaPresentation.hasContent(activeSource, bridgeConnected,
                value.backendConnected, value.title, value.artist, value.album, value.duration);
        liveStream = MediaPresentation.isLiveStream(activeSource, hasMedia, value.duration);
        String displayTitle = MediaPresentation.title(activeSource, value.title);
        title.setTitle(hasMedia && !displayTitle.isBlank()
                ? displayTitle : getResources().getString(R.string.unknown_track));
        // The empty-state hint is for no media only; a playing track without details stays quiet.
        subtitle.setText(hasMedia
                ? MediaPresentation.subtitle(activeSource, value.artist, value.album, value.ownerApp)
                : getResources().getString(R.string.empty_hint));
        if (bridgeConnected && MediaPresentation.isBackendAvailable(activeSource, value.backendConnected, hasMedia)) {
            statusPill.setVisibility(GONE);
        } else {
            setStatusPill("Медиасервис недоступен", true);
        }
        renderTrackNavigation(value);
        favoritesButton.setVisibility(activeSource.displayId() == MediaSource.Id.RADIO
                ? VISIBLE : GONE);
        favoritesButton.setEnabled(value.supports(MediaBridgeContract.CAP_TUNE_RADIO));
        favoritesButton.setAlpha(favoritesButton.isEnabled() ? 1f : 0.45f);
        renderCustomActions(activeSource.displayId() == MediaSource.Id.RADIO
                ? List.of() : value.customActions);
        updateStatusPillPosition();
        if (activeSource.displayId() != MediaSource.Id.RADIO) hideFavoritesChooser();
        boolean currentlyPlaying = PlayPauseActionPolicy.isCurrentlyPlaying(
                activeSource, value.isPlaying());
        boolean toggle = value.supports(MediaBridgeContract.CAP_TOGGLE)
                || currentlyPlaying && value.supports(MediaBridgeContract.CAP_PAUSE)
                || !currentlyPlaying && value.supports(MediaBridgeContract.CAP_PLAY);
        playPause.setEnabled(toggle);
        playPause.setPlaying(currentlyPlaying);
        progress.setEnabled(value.duration > 0L && value.supports(MediaBridgeContract.CAP_SEEK));
        progress.setAlpha(progress.isEnabled() ? 1f : 0.55f);
        duration.setText(liveStream ? "∞" : formatTime(value.duration));
        renderSources(value);
        updateContentLayout();
        tick(SystemClock.elapsedRealtime());
    }

    void renderDisconnected(String detail) {
        clearPendingSeek();
        snapshot = null;
        activeSource = MediaSource.Id.UNKNOWN;
        favoritesButton.setVisibility(GONE);
        renderCustomActions(List.of());
        hideFavoritesChooser();
        hasMedia = false;
        liveStream = false;
        title.setTitle(getResources().getString(R.string.unknown_track));
        subtitle.setText(R.string.empty_hint);
        setStatusPill(detail.contains("Подключение")
                ? "Подключение к медиасервису" : "Медиасервис недоступен", true);
        previous.setEnabled(false);
        playPause.setEnabled(false);
        playPause.setPlaying(false);
        next.setEnabled(false);
        progress.setEnabled(false);
        progress.setAlpha(0.55f);
        progress.setProgress(0);
        lastRenderedProgress = 0;
        setElapsed(-1L);
        duration.setText("–:––");
        setArtwork(null);
        renderFallbackSource();
        updateContentLayout();
    }

    void showTransientStatus(String message, boolean error) { setStatusPill(message, error); }

    void onTransportResult(boolean success) {
        if (!success) clearPendingSeek();
        tick(SystemClock.elapsedRealtime());
    }

    RadioStationLists.FavoriteChange radioFavoriteChange() { return radioFavoriteChange; }

    private void updateRadioHeart() {
        radioFavoriteChange = stationLists.favoriteChange(snapshot);
        favoritesIcon.setVisibility(radioFavoriteChange == null ? VISIBLE : GONE);
        if (radioFavoriteChange == null) {
            radioHeart.setVisibility(GONE);
            return;
        }
        boolean chooserVisible = favoritesChooser.getVisibility() == VISIBLE
                || sourceChooser.getVisibility() == VISIBLE;
        radioHeart.setVisibility(chooserVisible ? INVISIBLE : VISIBLE);
        boolean add = radioFavoriteChange.add();
        radioHeart.setImageResource(add ? R.drawable.ic_radio_favorites : R.drawable.ic_heart);
        radioHeart.setImageTintList(android.content.res.ColorStateList.valueOf(
                color(add ? R.color.card_text : R.color.card_progress)));
        radioHeart.setContentDescription(add ? "Добавить станцию в избранное"
                : "Убрать станцию из избранного");
    }

    void setRadioStations(RadioStationLists lists) {
        stationLists = lists == null ? RadioStationLists.EMPTY : lists;
        updateRadioHeart();
        favoriteStations = stationLists.favorites;
        Set<String> currentArtworkKeys = new HashSet<>();
        for (RadioStation station : favoriteStations) {
            currentArtworkKeys.add(station.artworkKey());
        }
        radioArtwork.keySet().retainAll(currentArtworkKeys);
        // A failed content-provider read is temporary. A fresh station-list response also
        // refreshes URI grants, so allow one new bounded loader cycle for its current entries.
        failedRadioArtwork.clear();
        favoritesLoading = false;
        favoritesAdapter.notifyDataSetChanged();
        updateFavoritesEmptyState();
    }

    void setRadioStationsError(String message) {
        stationLists = RadioStationLists.EMPTY;
        updateRadioHeart();
        favoriteStations = List.of();
        radioArtwork.clear();
        failedRadioArtwork.clear();
        favoritesLoading = false;
        favoritesEmpty.setText(message == null || message.isBlank()
                ? "Список станций недоступен" : message);
        favoritesEmpty.setTextColor(color(R.color.card_error));
        favoritesEmpty.setVisibility(VISIBLE);
        favoritesGrid.setVisibility(GONE);
    }

    /** Returns whether the artwork changed what a favorites tile shows. */
    boolean setRadioArtwork(String key, Bitmap bitmap) {
        boolean belongsToCurrentList = false;
        for (RadioStation station : favoriteStations) {
            if (station.artworkKey().equals(key)) {
                belongsToCurrentList = true;
                break;
            }
        }
        if (!belongsToCurrentList) return false;
        boolean changed;
        if (bitmap == null) changed = failedRadioArtwork.add(key);
        else {
            failedRadioArtwork.remove(key);
            changed = radioArtwork.put(key, bitmap) != bitmap;
        }
        favoritesAdapter.notifyDataSetChanged();
        return changed;
    }

    void setArtwork(Bitmap bitmap) {
        artwork.animate().cancel();
        boolean replacingVisibleArtwork = hasArtwork && bitmap != null;
        hasArtwork = bitmap != null;
        if (bitmap == null) {
            artwork.setImageDrawable(null);
            artwork.setAlpha(0f);
            showThumbnailPlaceholder();
        } else {
            artwork.setImageBitmap(bitmap);
            artworkThumbnail.setImageTintList(null);
            artworkThumbnail.setScaleType(ImageView.ScaleType.CENTER_CROP);
            artworkThumbnail.setPadding(0, 0, 0, 0);
            artworkThumbnail.setImageAlpha(255);
            artworkThumbnail.setImageBitmap(bitmap);
            if (replacingVisibleArtwork) {
                artwork.setAlpha(1f);
            } else {
                artwork.setAlpha(0f);
                artwork.animate().alpha(1f).setDuration(220L).start();
            }
        }
        updateContentLayout();
    }

    /** Keeps the compact thumbnail slot occupied so the title does not shift without artwork. */
    private void showThumbnailPlaceholder() {
        artworkThumbnail.setImageResource(R.drawable.ic_sound_wave);
        artworkThumbnail.setImageTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
        artworkThumbnail.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int padding = Math.min(d(12), d(appearance.thumbnailSizeDp) / 4);
        artworkThumbnail.setPadding(padding, padding, padding, padding);
        artworkThumbnail.setImageAlpha(115);
    }

    void tick(long nowElapsedRealtime) {
        if (snapshot == null || seeking) return;
        if (SeekProjection.isTimedOut(pendingSeekAtElapsedRealtime, nowElapsedRealtime)) {
            clearPendingSeek();
        }
        if (liveStream) {
            setElapsed(liveClock.elapsed(snapshot, nowElapsedRealtime));
            setRenderedProgress(0);
            return;
        }
        long value = pendingSeekPosition >= 0L
                ? SeekProjection.estimate(snapshot, pendingSeekPosition,
                        pendingSeekAtElapsedRealtime, nowElapsedRealtime)
                : ProgressEstimator.estimate(snapshot.position, snapshot.duration,
                        snapshot.updateElapsedRealtime, snapshot.speed, snapshot.playbackState,
                        nowElapsedRealtime);
        setElapsed(value);
        if (value >= 0L && snapshot.duration > 0L) {
            setRenderedProgress((int) Math.min(PROGRESS_MAX,
                    value * PROGRESS_MAX / snapshot.duration));
        } else setRenderedProgress(0);
    }

    private void beginPendingSeek(long position) {
        pendingSeekPosition = Math.max(0L, position);
        pendingSeekAtElapsedRealtime = SystemClock.elapsedRealtime();
        pendingSeekSnapshot = snapshot;
        tick(pendingSeekAtElapsedRealtime);
    }

    private void updatePendingSeek(MediaSnapshot candidate) {
        if (pendingSeekPosition < 0L) return;
        if (candidate == null || pendingSeekSnapshot == null
                || !sameMedia(pendingSeekSnapshot, candidate)
                || SeekProjection.isConfirmed(candidate, pendingSeekPosition,
                        pendingSeekAtElapsedRealtime)
                || SeekProjection.isTimedOut(pendingSeekAtElapsedRealtime,
                        SystemClock.elapsedRealtime())) {
            clearPendingSeek();
        }
    }

    private void clearPendingSeek() {
        pendingSeekPosition = -1L;
        pendingSeekAtElapsedRealtime = -1L;
        pendingSeekSnapshot = null;
    }

    private static boolean sameMedia(MediaSnapshot first, MediaSnapshot second) {
        MediaSource.Id firstSource = MediaSource.selectedId(first.audioSource, first.sources);
        MediaSource.Id secondSource = MediaSource.selectedId(second.audioSource, second.sources);
        if (firstSource.displayId() != secondSource.displayId()) return false;
        if (!first.mediaId.isBlank() && !second.mediaId.isBlank()) {
            return first.mediaId.equals(second.mediaId)
                    && first.ownerPackage.equals(second.ownerPackage);
        }
        return first.ownerPackage.equals(second.ownerPackage)
                && first.title.equals(second.title)
                && first.artist.equals(second.artist);
    }

    private void updateContentLayout() {
        updateRadioHeart();
        boolean compact = style == CardStyle.COMPACT;
        boolean chooserVisible = sourceChooser.getVisibility() == VISIBLE
                || favoritesChooser.getVisibility() == VISIBLE;
        boolean radio = activeSource.displayId() == MediaSource.Id.RADIO;
        // Live streams keep the row too, with listening time and ∞, so the text never shifts.
        boolean showProgress = !radio && hasMedia && snapshot != null;
        // The compact thumbnail slot stays even without media; its placeholder replaces the
        // large centred one, which would cover the whole compact card.
        boolean showThumbnail = compact;
        int panelHeight = Math.min(cardHeight, by(appearance.controlPanelHeightDp));
        int controlsTop = Math.max(0, cardHeight - panelHeight);
        int progressTop = Math.max(0,
                controlsTop - by((compact ? 32 : 33) + appearance.progressGapDp));

        artworkThumbnail.setVisibility(showThumbnail ? VISIBLE : GONE);
        LinearLayout.LayoutParams textParams = (LinearLayout.LayoutParams)
                metadata.getChildAt(1).getLayoutParams();
        textParams.leftMargin = showThumbnail ? d(15) : 0;
        metadata.getChildAt(1).setLayoutParams(textParams);

        int placeholderSize = d(compact ? 150 : 220);
        LayoutParams placeholderParams = new LayoutParams(placeholderSize, placeholderSize);
        placeholderParams.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        placeholderParams.topMargin = by(compact ? 58 : 72);
        placeholder.setLayoutParams(placeholderParams);
        placeholder.setVisibility(!hasArtwork && !chooserVisible && !showThumbnail
                ? VISIBLE : GONE);

        LayoutParams metadataParams = new LayoutParams(LayoutParams.MATCH_PARENT,
                LayoutParams.WRAP_CONTENT);
        metadataParams.leftMargin = bx(appearance.contentInsetDp);
        metadataParams.rightMargin = bx(appearance.contentInsetDp);
        // Text keeps the same baseline with or without a progress row, so it never jumps.
        int metadataBottom = progressTop - d(appearance.metadataProgressGapDp);
        metadataParams.gravity = Gravity.BOTTOM | Gravity.START;
        metadataParams.bottomMargin = Math.max(0, cardHeight - metadataBottom);
        metadata.setLayoutParams(metadataParams);
        metadata.setVisibility(chooserVisible ? GONE : VISIBLE);

        LayoutParams progressParams = new LayoutParams(LayoutParams.MATCH_PARENT, d(32));
        progressParams.gravity = Gravity.TOP;
        progressParams.leftMargin = bx(Math.max(8, appearance.contentInsetDp - 4));
        progressParams.rightMargin = bx(Math.max(8, appearance.contentInsetDp - 4));
        progressParams.topMargin = progressTop;
        progressRow.setLayoutParams(progressParams);
        progressRow.setVisibility(!chooserVisible && showProgress ? VISIBLE : GONE);
        RadioBandScale bandScale = radio && hasMedia && snapshot != null
                ? RadioBandScale.fromMediaId(snapshot.mediaId) : null;
        radioScale.setScale(bandScale);
        if (bandScale != null) {
            ((TextView) radioScaleRow.getChildAt(0)).setText(bandScale.minLabel);
            ((TextView) radioScaleRow.getChildAt(2)).setText(bandScale.maxLabel);
        }
        radioScaleRow.setLayoutParams(new LayoutParams(progressParams));
        radioScaleRow.setVisibility(!chooserVisible && bandScale != null ? VISIBLE : GONE);

        LayoutParams dividerParams = new LayoutParams(LayoutParams.MATCH_PARENT, Math.max(1, d(1)));
        dividerParams.gravity = Gravity.TOP;
        dividerParams.leftMargin = bx(appearance.contentInsetDp + (compact ? 4 : 0));
        dividerParams.rightMargin = bx(appearance.contentInsetDp + (compact ? 4 : 0));
        dividerParams.topMargin = Math.max(0,
                controlsTop - by((compact ? 22 : 8) + appearance.progressGapDp));
        divider.setLayoutParams(dividerParams);
        divider.setVisibility(!chooserVisible && !showProgress && !radio ? VISIBLE : GONE);

        LayoutParams controlsParams = new LayoutParams(LayoutParams.MATCH_PARENT, panelHeight);
        controlsParams.gravity = Gravity.TOP;
        int controlBottomInset = Math.min(by(appearance.controlBottomInsetDp),
                Math.max(0, controlsTop));
        controlsParams.topMargin = controlsTop - controlBottomInset;
        controls.setLayoutParams(controlsParams);
        controls.setVisibility(chooserVisible ? GONE : VISIBLE);
        LayoutParams bandParams = new LayoutParams(LayoutParams.MATCH_PARENT,
                Math.max(0, cardHeight - controlsParams.topMargin));
        bandParams.gravity = Gravity.TOP;
        bandParams.topMargin = controlsParams.topMargin;
        controlsBand.setLayoutParams(bandParams);
        controlsBand.setVisibility(!chooserVisible
                && appearance.backdrop.opaqueControlsFor(style) ? VISIBLE : GONE);
        updateControlLayout(compact, panelHeight);

        LayoutParams chooserParams = new LayoutParams(LayoutParams.MATCH_PARENT,
                sourceChooserHeight());
        chooserParams.gravity = Gravity.TOP;
        chooserParams.leftMargin = bx(18);
        chooserParams.rightMargin = bx(18);
        chooserParams.topMargin = by(compact ? 63 : 68);
        sourceChooser.setLayoutParams(chooserParams);
        favoritesChooser.setLayoutParams(new LayoutParams(chooserParams));
        updateFavoriteTileDimensions(chooserParams);
    }

    private int sourceChooserHeight() {
        boolean compact = style == CardStyle.COMPACT;
        return Math.max(d(120), cardHeight - by(compact ? 63 : 68) - by(16));
    }

    /**
     * The chooser grid for the card's shape: one row on a flat wide card, pairs on a tall narrow
     * one, whichever gives the tiles the most room.
     */
    private SourceGrid sourceGrid(int count) {
        return SourceGrid.plan(count, sourceChooserWidth(), sourceChooserInnerHeight(),
                d(64) + 2 * d(5), d(24) + sourceLabelHeight() + 2 * d(5));
    }

    private int sourceChooserWidth() {
        return cardWidth - 2 * bx(18) - 2 * d(12);
    }

    private int sourceChooserInnerHeight() {
        return sourceChooserHeight() - 2 * d(10);
    }

    /** Label line with its gap above and the tile padding. */
    private int sourceLabelHeight() {
        return Math.round(Ui.dp(getContext(), (style == CardStyle.COMPACT ? 14 : 16) * 1.4f)
                * uiScale) + d(4) + 2 * d(7);
    }

    /**
     * Icon size for the source tiles: 36 dp on a small card, growing with the tile so a large card
     * does not show small icons in big empty tiles. The label keeps its room below the icon.
     */
    private int sourceIconSize(SourceGrid grid) {
        int tileWidth = sourceChooserWidth() / Math.max(1, grid.columns) - 2 * d(5);
        int tileHeight = sourceChooserInnerHeight() / Math.max(1, grid.rows()) - 2 * d(5);
        int room = Math.min(Math.round(tileWidth * 0.5f), tileHeight - sourceLabelHeight());
        return Math.max(d(36), Math.min(Math.round(room * 0.62f), d(96)));
    }

    private void updateFavoriteTileDimensions(LayoutParams chooserParams) {
        int gridWidth = cardWidth - chooserParams.leftMargin - chooserParams.rightMargin
                - favoritesChooser.getPaddingLeft() - favoritesChooser.getPaddingRight()
                - favoritesGrid.getPaddingLeft() - favoritesGrid.getPaddingRight();
        int gridHeight = chooserParams.height
                - favoritesChooser.getPaddingTop() - favoritesChooser.getPaddingBottom()
                - favoritesGrid.getPaddingTop() - favoritesGrid.getPaddingBottom();
        int columnWidth = Math.max(1,
                (gridWidth - favoritesGrid.getHorizontalSpacing() * (favoriteColumns - 1))
                        / favoriteColumns);
        int tileHeight = Math.max(1,
                (gridHeight - favoritesGrid.getVerticalSpacing() * (favoriteRows - 1))
                        / favoriteRows);
        if (columnWidth == favoriteColumnWidth && tileHeight == favoriteTileHeight) return;
        favoriteColumnWidth = columnWidth;
        favoriteTileHeight = tileHeight;
        favoritesAdapter.notifyDataSetChanged();
    }

    private void updateControlLayout(boolean compact, int panelHeight) {
        float iconScale = appearance.controlIconScalePercent / 100f;
        int maxButtonSize = Math.max(1, Math.round(panelHeight * 0.96f));
        int sideSize = Math.min(maxButtonSize,
                d((compact ? 62 : 80) * iconScale));
        int playSize = Math.min(maxButtonSize,
                d((compact ? 74 : 98) * iconScale));
        layoutControl(previous, sideSize);
        layoutControl(playPause, playSize);
        layoutControl(next, sideSize);

        float requestedOffset = cardWidth * appearance.controlSpreadPercent / 100f;
        float maxOffset = Math.max(0f, cardWidth / 2f - sideSize / 2f - d(8));
        float offset = Math.min(requestedOffset, maxOffset);
        previous.setTranslationX(-offset);
        playPause.setTranslationX(0f);
        next.setTranslationX(offset);
    }

    private static void layoutControl(TransportButton button, int size) {
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(size, size, Gravity.CENTER);
        button.setLayoutParams(params);
        int padding = Math.round(size * 0.15f);
        button.setPadding(padding, padding, padding, padding);
    }

    private void renderSources(MediaSnapshot value) {
        activeSource = selectedSource(value).displayId().projection(value.ownerPackage);
        shownTiles.clear();
        shownTiles.addAll(sourceTiles);
        int selected = SourceTile.selectedIndex(shownTiles, activeSource, value.ownerPackage);
        // Online names the playing player app in the pill, as its icon does, not "Online".
        PlayerApps.Info owner = activeSource == MediaSource.Id.ONLINE
                && !value.ownerPackage.isBlank()
                ? PlayerApps.get(getContext(), value.ownerPackage) : null;
        String label = owner != null && owner.installed() ? owner.label()
                : activeSource == MediaSource.Id.UNKNOWN ? "MEDIA" : activeSource.label();
        setSourcePill(activeSource, label);
        setSourcePillIcon(activeSource, value.ownerPackage);
        rebuildSourceOptions(value, selected);
    }

    private static MediaSource.Id selectedSource(MediaSnapshot value) {
        return MediaSource.selectedId(value.audioSource, value.sources);
    }

    private void renderFallbackSource() {
        shownTiles.clear();
        setSourcePill(MediaSource.Id.UNKNOWN, "MEDIA");
        setSourcePillIcon(MediaSource.Id.UNKNOWN, "");
        sourceChooser.setVisibility(GONE);
        sourceOptions.removeAllViews();
    }

    private void setSourcePill(MediaSource.Id source, String label) {
        sourceGlyph.setSource(source.displayId());
        sourceLabel.setText(label.toUpperCase(Locale.ROOT));
    }

    private void rebuildSourceOptions(MediaSnapshot value, int selectedIndex) {
        sourceOptions.removeAllViews();
        shownGrid = sourceGrid(shownTiles.size());
        int iconSize = sourceIconSize(shownGrid);
        for (int row = 0; row < shownGrid.rows(); row++) {
            sourceOptions.addView(sourceRow(), new LinearLayout.LayoutParams(
                    LayoutParams.MATCH_PARENT, 0, 1f));
        }
        for (int index = 0; index < shownTiles.size(); index++) {
            SourceTile tile = shownTiles.get(index);
            MediaSource source = SourceTile.sourceFor(tile, value.sources);
            PlayerApps.Info app = tile.isPlayer()
                    ? PlayerApps.get(getContext(), tile.playerPackage) : null;
            boolean selected = index == selectedIndex;
            LinearLayout option = new LinearLayout(getContext());
            option.setOrientation(LinearLayout.VERTICAL);
            option.setGravity(Gravity.CENTER);
            option.setPadding(d(8), d(7), d(8), d(7));
            option.setBackground(pillBackground(getContext(),
                    color(selected ? R.color.card_option_selected : R.color.card_option),
                    color(selected ? R.color.card_option_selected_stroke
                            : R.color.card_option_stroke), d(17)));
            ImageView appIcon = playerIcon(tile, app, iconSize);
            if (appIcon != null) {
                option.addView(appIcon, new LinearLayout.LayoutParams(iconSize, iconSize));
            } else {
                SourceGlyphView glyph = new SourceGlyphView(getContext());
                glyph.setSource(tile.source);
                option.addView(glyph, new LinearLayout.LayoutParams(iconSize, iconSize));
            }
            TextView label = text(app != null ? app.label() : tile.source.label(),
                    style == CardStyle.COMPACT ? 14 : 16,
                    color(R.color.card_text), Typeface.BOLD);
            label.setGravity(Gravity.CENTER);
            // Not setSingleLine: its horizontal scrolling draws a centred label outside the tile.
            label.setMaxLines(1);
            label.setEllipsize(android.text.TextUtils.TruncateAt.END);
            // The tile's full width: a label measured to its own text loses its last letter when
            // the widget picture is drawn scaled down.
            LinearLayout.LayoutParams labelParams = fullWrap();
            labelParams.topMargin = d(4);
            option.addView(label, labelParams);
            boolean selectable = SourceTile.selectable(shownTiles, index, value,
                    app == null || app.installed());
            option.setEnabled(selectable);
            boolean present = app != null ? app.installed()
                    : source != null && (source.available || source.connected);
            option.setAlpha(selected || present ? 1f : 0.42f);
            option.setOnClickListener(v -> {
                hideSourceChooser();
                listener.onSource(tile);
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    0, LayoutParams.MATCH_PARENT, 1f);
            params.setMargins(d(5), d(5), d(5), d(5));
            ((LinearLayout) sourceOptions.getChildAt(shownGrid.rowOf(index)))
                    .addView(option, params);
        }
    }

    private LinearLayout sourceRow() {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER);
        return row;
    }

    private void toggleSourceChooser() {
        if (sourceOptions.getChildCount() == 0) return;
        if (sourceChooser.getVisibility() == VISIBLE) hideSourceChooser();
        else {
            hideFavoritesChooser();
            sourceChooser.setVisibility(VISIBLE);
            sourceChooser.bringToFront();
            sourcePill.bringToFront();
            scheduleChooserAutoHide();
            updateContentLayout();
        }
    }

    private void hideSourceChooser() {
        sourceChooser.setVisibility(GONE);
        cancelChooserAutoHideIfClosed();
        updateContentLayout();
    }

    private void toggleFavoritesChooser() {
        if (favoritesChooser.getVisibility() == VISIBLE) {
            hideFavoritesChooser();
            return;
        }
        hideSourceChooser();
        favoritesLoading = true;
        updateFavoritesEmptyState();
        favoritesChooser.setVisibility(VISIBLE);
        favoritesChooser.bringToFront();
        radioActions.bringToFront();
        listener.onRadioStationsRequested();
        scheduleChooserAutoHide();
        updateContentLayout();
    }

    private void hideFavoritesChooser() {
        if (favoritesChooser.getVisibility() == GONE) return;
        favoritesChooser.setVisibility(GONE);
        cancelChooserAutoHideIfClosed();
        updateContentLayout();
    }

    private void scheduleChooserAutoHide() {
        removeCallbacks(chooserAutoHide);
        postDelayed(chooserAutoHide, CHOOSER_AUTO_HIDE_MS);
    }

    private void cancelChooserAutoHideIfClosed() {
        if (sourceChooser.getVisibility() != VISIBLE
                && favoritesChooser.getVisibility() != VISIBLE) {
            removeCallbacks(chooserAutoHide);
        }
    }

    private void hideOpenChooser() {
        if (sourceChooser.getVisibility() == VISIBLE) {
            hideSourceChooser();
        } else if (favoritesChooser.getVisibility() == VISIBLE) {
            hideFavoritesChooser();
        }
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(chooserAutoHide);
        super.onDetachedFromWindow();
    }

    private void updateFavoritesEmptyState() {
        if (favoritesLoading && favoriteStations.isEmpty()) {
            favoritesEmpty.setText("Загрузка…");
            favoritesEmpty.setTextColor(color(R.color.card_text_secondary));
            favoritesEmpty.setVisibility(VISIBLE);
            favoritesGrid.setVisibility(GONE);
        } else if (favoriteStations.isEmpty()) {
            favoritesEmpty.setText("Нет лайкнутых станций");
            favoritesEmpty.setTextColor(color(R.color.card_text_secondary));
            favoritesEmpty.setVisibility(VISIBLE);
            favoritesGrid.setVisibility(GONE);
        } else {
            favoritesEmpty.setVisibility(GONE);
            favoritesGrid.setVisibility(VISIBLE);
        }
    }

    private final class FavoriteStationAdapter extends BaseAdapter {
        @Override public int getCount() { return favoriteStations.size(); }
        @Override public RadioStation getItem(int position) { return favoriteStations.get(position); }
        @Override public long getItemId(int position) { return getItem(position).id.hashCode(); }

        @Override public View getView(int position, View convertView, ViewGroup parent) {
            StationTile tile;
            if (convertView == null) {
                boolean horizontal = style == CardStyle.COMPACT
                        || favoriteTileHeight < d(72);
                LinearLayout container = new LinearLayout(getContext());
                container.setOrientation(horizontal
                        ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
                container.setGravity(horizontal
                        ? Gravity.CENTER_VERTICAL : Gravity.CENTER_HORIZONTAL);
                container.setBackground(pillBackground(getContext(), color(R.color.card_tile),
                        color(R.color.card_tile_stroke), d(14)));
                ImageView cover = new ImageView(getContext());
                cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
                cover.setBackground(Ui.background(color(R.color.card_nested), 14 * uiScale, getContext()));
                cover.setClipToOutline(true);
                int logoSize = d(horizontal ? 72 : 128);
                container.addView(cover, new LinearLayout.LayoutParams(
                        logoSize, logoSize));
                LinearLayout labels = new LinearLayout(getContext());
                labels.setOrientation(LinearLayout.VERTICAL);
                labels.setGravity(horizontal
                        ? Gravity.CENTER_VERTICAL : Gravity.CENTER_HORIZONTAL);
                TextView name = text("", style == CardStyle.COMPACT ? 15 : 18,
                        color(R.color.card_text), Typeface.BOLD);
                name.setGravity(horizontal ? Gravity.START : Gravity.CENTER);
                name.setMaxLines(1);
                name.setEllipsize(TextUtils.TruncateAt.END);
                LinearLayout.LayoutParams nameParams = fullWrap();
                labels.addView(name, nameParams);
                LinearLayout.LayoutParams labelsParams = new LinearLayout.LayoutParams(
                        horizontal ? 0 : LayoutParams.MATCH_PARENT,
                        LayoutParams.WRAP_CONTENT, horizontal ? 1f : 0f);
                container.addView(labels, labelsParams);
                tile = new StationTile(container, cover, name, labels, horizontal);
                container.setTag(tile);
                convertView = container;
            } else {
                tile = (StationTile) convertView.getTag();
            }
            RadioStation station = getItem(position);
            String detail = station.displayDetail();
            String visibleName = station.name.isBlank() ? detail : station.name;
            tile.name.setText(visibleName);
            int tileHeight = Math.max(1, favoriteTileHeight);
            int requestedPadding = d(tile.horizontal ? 6 : 8);
            int tilePadding = Math.min(requestedPadding, Math.max(1, tileHeight / 10));
            tile.container.setPadding(tilePadding, tilePadding, tilePadding, tilePadding);
            float baseTextPx = (style == CardStyle.COMPACT ? 15f : 18f) * uiScale
                    * getResources().getDisplayMetrics().density
                    * getResources().getConfiguration().fontScale;
            float heightFraction = tile.horizontal ? 0.42f : 0.22f;
            tile.name.setTextSize(TypedValue.COMPLEX_UNIT_PX,
                    Math.max(1f, Math.min(baseTextPx, tileHeight * heightFraction)));
            int labelGap = tile.horizontal
                    ? Math.min(d(8), Math.max(1, favoriteColumnWidth / 30))
                    : Math.min(d(8), Math.max(0,
                            (tileHeight - tile.name.getLineHeight()) / 10));
            LinearLayout.LayoutParams nameParams =
                    (LinearLayout.LayoutParams) tile.name.getLayoutParams();
            nameParams.topMargin = tile.horizontal ? 0 : labelGap;
            tile.name.setLayoutParams(nameParams);
            LinearLayout.LayoutParams labelsParams =
                    (LinearLayout.LayoutParams) tile.labels.getLayoutParams();
            labelsParams.leftMargin = tile.horizontal ? labelGap : 0;
            tile.labels.setLayoutParams(labelsParams);
            int artworkSize;
            if (tile.horizontal) {
                int widthLimit = Math.round(favoriteColumnWidth * 0.42f);
                artworkSize = Math.min(tileHeight - tilePadding * 2, widthLimit);
            } else {
                int widthLimit = favoriteColumnWidth - tilePadding * 2;
                int heightLimit = tileHeight - tilePadding * 2
                        - tile.name.getLineHeight() - labelGap;
                artworkSize = Math.min(widthLimit, heightLimit);
            }
            artworkSize = Math.max(1, artworkSize);
            tile.cover.setLayoutParams(new LinearLayout.LayoutParams(
                    artworkSize, artworkSize));
            convertView.setLayoutParams(new AbsListView.LayoutParams(
                    LayoutParams.MATCH_PARENT, tileHeight));
            Bitmap bitmap = radioArtwork.get(station.artworkKey());
            if (bitmap != null) {
                tile.cover.setImageBitmap(bitmap);
                tile.cover.setImageTintList(null);
                tile.cover.setPadding(0, 0, 0, 0);
                tile.cover.setAlpha(1f);
            } else {
                tile.cover.setImageResource(R.drawable.ic_sound_wave);
                tile.cover.setImageTintList(android.content.res.ColorStateList.valueOf(Ui.ACCENT));
                int placeholderPadding = Math.min(d(12), artworkSize / 4);
                tile.cover.setPadding(placeholderPadding, placeholderPadding,
                        placeholderPadding, placeholderPadding);
                tile.cover.setAlpha(0.45f);
                if (!station.artworkUri.isBlank()
                        && !failedRadioArtwork.contains(station.artworkKey())) {
                    listener.onRadioArtworkRequested(station);
                }
            }
            convertView.setContentDescription(visibleName.equals(detail)
                    ? visibleName : visibleName + ", " + detail);
            return convertView;
        }
    }

    private record StationTile(LinearLayout container, ImageView cover, TextView name,
            LinearLayout labels, boolean horizontal) {}

    private void setElapsed(long milliseconds) {
        long second = milliseconds < 0L ? -1L : milliseconds / 1000L;
        if (second == lastElapsedSecond) return;
        lastElapsedSecond = second;
        elapsed.setText(formatTime(milliseconds));
    }

    private void setRenderedProgress(int value) {
        if (value == lastRenderedProgress) return;
        lastRenderedProgress = value;
        progress.setProgress(value);
    }

    private void setStatusPill(String message, boolean error) {
        statusPill.setText((error ? "△  " : "") + message);
        int tone = color(error ? R.color.card_error : R.color.card_status) & 0xFFFFFF;
        statusPill.setTextColor(0xFF000000 | tone);
        statusPill.setBackground(pillBackground(getContext(), 0x1F000000 | tone,
                0x88000000 | tone, d(16)));
        statusPill.setVisibility(VISIBLE);
        updateStatusPillPosition();
    }

    /** The custom action currently drawn in {@code slot}, as the widget reads it for its targets. */
    MediaCustomAction widgetCustomAction(int slot) {
        return slot < shownCustomActions.size() ? shownCustomActions.get(slot) : null;
    }

    /**
     * Sets which player buttons the card shows: the first {@code limit} the user did not hide
     * for that player, in the user's order. The top row may fit fewer.
     */
    void setCustomActionPolicy(int limit, PlayerActionFilter.Rules rules) {
        customActionLimit = Math.max(0, Math.min(MAX_CUSTOM_ACTIONS, limit));
        customActionRules = rules == null ? PlayerActionFilter.Rules.NONE : rules;
        if (snapshot == null) return;
        renderTrackNavigation(snapshot);
        renderCustomActions(activeSource.displayId() == MediaSource.Id.RADIO
                ? List.of() : snapshot.customActions);
        updateStatusPillPosition();
    }

    private void renderTrackNavigation(MediaSnapshot value) {
        boolean radio = activeSource.displayId() == MediaSource.Id.RADIO;
        if (radio && radioSavedNavigation) {
            boolean canTune = value.supports(MediaBridgeContract.CAP_TUNE_RADIO);
            previous.setEnabled(canTune);
            next.setEnabled(canTune);
            return;
        }
        previous.setEnabled(value.supports(MediaBridgeContract.CAP_PREVIOUS)
                || (!radio && customActionRules.arrowAction(
                        PlayerActionFilter.Arrow.PREVIOUS, value) != null));
        next.setEnabled(value.supports(MediaBridgeContract.CAP_NEXT)
                || (!radio && customActionRules.arrowAction(
                        PlayerActionFilter.Arrow.NEXT, value) != null));
    }

    /** Slots that fit beside the source pill without covering it. */
    private int customActionsThatFit() {
        sourcePill.measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED),
                MeasureSpec.makeMeasureSpec(sourcePill.getLayoutParams().height,
                        MeasureSpec.EXACTLY));
        LayoutParams sourceParams = (LayoutParams) sourcePill.getLayoutParams();
        LayoutParams actionsParams = (LayoutParams) customActionsRow.getLayoutParams();
        int available = cardWidth - sourceParams.leftMargin - sourcePill.getMeasuredWidth()
                - d(12) - actionsParams.rightMargin
                - customActionsRow.getPaddingLeft() - customActionsRow.getPaddingRight();
        return Math.max(0, available / customActionSlotWidth);
    }

    private void renderCustomActions(List<MediaCustomAction> actions) {
        shownCustomActions.clear();
        List<MediaCustomAction> chosen = customActionRules.choose(actions, customActionLimit);
        int limit = chosen.isEmpty() ? 0 : customActionsThatFit();
        for (MediaCustomAction action : chosen) {
            if (shownCustomActions.size() >= limit) break;
            android.graphics.drawable.Drawable icon = CustomActionIcons.load(getContext(), action);
            if (icon == null) continue;
            ImageView button = (ImageView) customActionsRow.getChildAt(shownCustomActions.size());
            button.setImageDrawable(icon);
            button.setContentDescription(action.label());
            button.setVisibility(VISIBLE);
            shownCustomActions.add(action);
        }
        for (int index = shownCustomActions.size(); index < MAX_CUSTOM_ACTIONS; index++) {
            ImageView button = (ImageView) customActionsRow.getChildAt(index);
            button.setImageDrawable(null);
            button.setVisibility(GONE);
        }
        customActionsRow.setVisibility(shownCustomActions.isEmpty() ? GONE : VISIBLE);
    }

    private void updateStatusPillPosition() {
        LayoutParams params = (LayoutParams) statusPill.getLayoutParams();
        if (favoritesButton != null && favoritesButton.getVisibility() == VISIBLE) {
            LayoutParams favoritesParams = (LayoutParams) radioActions.getLayoutParams();
            int fallbackWidth = d(Math.max(128, appearance.topRowTextSizeSp * 8 + 55));
            params.rightMargin = favoritesParams.rightMargin
                    + Math.max(radioActions.getWidth(), fallbackWidth) + d(8);
        } else if (customActionsRow != null && customActionsRow.getVisibility() == VISIBLE) {
            LayoutParams actionsParams = (LayoutParams) customActionsRow.getLayoutParams();
            int fallbackWidth = shownCustomActions.size() * customActionSlotWidth
                    + customActionsRow.getPaddingLeft() + customActionsRow.getPaddingRight();
            params.rightMargin = actionsParams.rightMargin
                    + Math.max(customActionsRow.getWidth(), fallbackWidth) + d(8);
        } else {
            params.rightMargin = bx(dragHandleVisible ? 49 : Math.max(8,
                    appearance.contentInsetDp - (style == CardStyle.COMPACT ? 4 : 8)));
        }
        statusPill.setLayoutParams(params);
    }

    private static GradientDrawable pillBackground(Context context, int color,
            int strokeColor, int radiusPx) {
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(radiusPx);
        background.setStroke(Math.max(1, Ui.dp(context, 1)), strokeColor);
        return background;
    }

    private static void configureProgressStyle(Context context, SeekBar seekBar, float scale,
            int thicknessDp) {
        int trackHeight = Math.max(1, Math.round(Ui.dp(context, thicknessDp) * scale));
        float radius = trackHeight / 2f;
        GradientDrawable track = new GradientDrawable();
        track.setColor(CardTheme.color(context, R.color.card_track));
        track.setCornerRadius(radius);
        GradientDrawable fill = new GradientDrawable();
        fill.setColor(CardTheme.color(context, R.color.card_progress));
        fill.setCornerRadius(radius);
        ClipDrawable clippedFill = new ClipDrawable(fill, Gravity.START, ClipDrawable.HORIZONTAL);
        LayerDrawable layers = new LayerDrawable(new Drawable[]{track, clippedFill});
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);
        int drawableHeight = Math.max(trackHeight, Math.round(Ui.dp(context, 30) * scale));
        int inset = Math.max(0, (drawableHeight - trackHeight) / 2);
        layers.setLayerInset(0, 0, inset, 0, inset);
        layers.setLayerInset(1, 0, inset, 0, inset);
        seekBar.setProgressDrawable(layers);
        GradientDrawable thumb = new GradientDrawable();
        thumb.setShape(GradientDrawable.OVAL);
        thumb.setColor(CardTheme.color(context, R.color.card_progress));
        int thumbSize = Math.max(trackHeight + Math.round(Ui.dp(context, 4) * scale),
                Math.round(Ui.dp(context, 11) * scale));
        thumb.setSize(thumbSize, thumbSize);
        seekBar.setThumb(thumb);
    }

    private TextView text(String value, float sizeSp, int color, int textStyle) {
        TextView view = new TextView(getContext());
        view.setText(value);
        styleText(view, sizeSp, color, textStyle);
        return view;
    }

    private void styleText(TextView view, float sizeSp, int color, int textStyle) {
        view.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp * uiScale);
        view.setTextColor(color);
        view.setTypeface(Typeface.DEFAULT, textStyle);
        view.setEllipsize(TextUtils.TruncateAt.END);
    }

    /**
     * The card's outer corner radius. Unlike the content it does not scale with the card, so one
     * value gives the same corner as in the other Atlas widgets.
     */
    float cornerRadiusPx() { return Ui.dp(getContext(), appearance.cornerRadiusDp); }

    private int color(int id) { return CardTheme.color(getContext(), id); }
    private int d(float baseDp) { return Math.max(1, Math.round(Ui.dp(getContext(), baseDp) * uiScale)); }
    private int bx(float baseDp) { return Math.round(Ui.dp(getContext(), baseDp) * widthScale); }
    private int by(float baseDp) { return Math.round(Ui.dp(getContext(), baseDp) * heightScale); }
    private LayoutParams match() { return new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT); }
    private LinearLayout.LayoutParams fullWrap() { return new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT); }
    private LinearLayout.LayoutParams wrap() { return new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT); }
    private static String formatTime(long milliseconds) {
        if (milliseconds < 0L) return "–:––";
        long seconds = milliseconds / 1000L;
        long hours = seconds / 3600L;
        long minutes = seconds / 60L % 60L;
        long remainder = seconds % 60L;
        return hours > 0L
                ? String.format(Locale.US, "%d:%02d:%02d", hours, minutes, remainder)
                : String.format(Locale.US, "%d:%02d", minutes, remainder);
    }

    /** Title that breaks a two-line text into a pyramid for the measured width. */
    private static final class PyramidTitleView extends TextView {
        private String source = "";

        PyramidTitleView(Context context) { super(context); }

        void setTitle(String value) {
            if (value.equals(source)) return;
            source = value;
            setText(value);
        }

        @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
            if (MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
                float available = MeasureSpec.getSize(widthMeasureSpec)
                        - getCompoundPaddingLeft() - getCompoundPaddingRight();
                String wrapped = TitleWrap.pyramid(source, available, getPaint()::measureText);
                if (!wrapped.contentEquals(getText())) setText(wrapped);
            }
            super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        }
    }
}
