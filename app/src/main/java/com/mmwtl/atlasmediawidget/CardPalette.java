package com.mmwtl.atlasmediawidget;

/**
 * The user's colours of the day or night card: its surface (also the cover veil), text and
 * accent. The defaults are the card_* resources of that mode, which stay as they are until a
 * colour changes.
 */
final class CardPalette {
    static final CardPalette DAY = new CardPalette(false, 0xEDEEF0, 0x202124, 0x5F7C89);
    static final CardPalette NIGHT = new CardPalette(true, 0x232528, 0xF1F2F4, 0x83AFC2);

    final boolean night;
    /** RGB colours without alpha. */
    final int background;
    final int text;
    final int accent;

    CardPalette(boolean night, int background, int text, int accent) {
        this.night = night;
        this.background = background & 0xFFFFFF;
        this.text = text & 0xFFFFFF;
        this.accent = accent & 0xFFFFFF;
    }

    static CardPalette defaults(boolean night) {
        return night ? NIGHT : DAY;
    }

    CardPalette with(int background, int text, int accent) {
        return new CardPalette(night, background, text, accent);
    }

    boolean isDefault() {
        return equals(defaults(night));
    }

    /**
     * This palette for content drawn in the other mode's resources: the colours the user chose
     * stay, and the ones left at the default take the default of that mode.
     */
    CardPalette forContent(boolean contentNight) {
        return forContent(contentNight, AtlasTheme.ATLAS);
    }

    CardPalette forContent(boolean contentNight, AtlasTheme theme) {
        if (contentNight == night) return this;
        CardPalette from = defaults(night);
        CardPalette to = defaults(contentNight);
        return new CardPalette(contentNight,
                background == from.background ? to.background : background,
                text == from.text ? to.text : text,
                accent == from.accent ? to.accent : accent);
    }

    /**
     * Effective surface colour (RGB) used to check light/dark readability, resolving defaults
     * against the active {@link AtlasTheme}.
     */
    int effectiveBackground(AtlasTheme theme) {
        return effectiveBackground(theme, null);
    }

    int effectiveBackground(AtlasTheme theme, AtlasTheme.Palette syncedPalette) {
        CardPalette defaults = defaults(night);
        if (background != defaults.background) {
            return background;
        }
        if (syncedPalette != null) {
            return syncedPalette.card & 0xFFFFFF;
        }
        if (theme == AtlasTheme.ATLAS) {
            return background;
        }
        return theme.palette(night).card & 0xFFFFFF;
    }

    /**
     * The ARGB colour replacing a card_* resource of this mode, or null to keep the resource.
     * Secondary tones are the chosen colour at the opacity that reproduces the default shades.
     */
    Integer override(int id) {
        return override(id, AtlasTheme.ATLAS, null);
    }

    /**
     * Applies user colour overrides first, then falls back to {@code theme} when {@code theme}
     * is not {@link AtlasTheme#ATLAS}.
     */
    Integer override(int id, AtlasTheme theme) {
        return override(id, theme, null);
    }

    Integer override(int id, AtlasTheme theme, AtlasTheme.Palette syncedPalette) {
        CardPalette defaults = defaults(night);
        boolean customBackground = background != defaults.background;
        boolean customText = text != defaults.text;
        boolean customAccent = accent != defaults.accent;
        AtlasTheme.Palette p = syncedPalette != null ? syncedPalette
                : (theme != AtlasTheme.ATLAS ? theme.palette(night) : null);

        if (customBackground) {
            if (id == R.color.card_background || id == R.color.widget_empty_background) {
                return 0xFF000000 | background;
            }
            if (id == R.color.card_panel) return 0xF0000000 | background;
        } else if (p != null) {
            if (id == R.color.card_background || id == R.color.widget_empty_background) {
                return p.card;
            }
            if (id == R.color.card_panel) return 0xF0000000 | (p.card & 0xFFFFFF);
            if (id == R.color.card_nested) return p.raised;
            if (id == R.color.card_outline) {
                int alpha = p.strokeAlpha > 0 ? p.strokeAlpha : (night ? 0x33 : 0x1F);
                int rgb = p.strokeAlpha > 0 ? (p.stroke & 0xFFFFFF) : (night ? (p.stroke & 0xFFFFFF) : 0);
                return (alpha << 24) | rgb;
            }
            if (id == R.color.card_pill) return 0xB3000000 | (p.raised & 0xFFFFFF);
            if (id == R.color.card_pill_stroke) {
                int alpha = p.strokeAlpha > 0 ? Math.min(255, p.strokeAlpha) : (night ? 0x33 : 0x1F);
                return (alpha << 24) | (p.strokeAlpha > 0 || night ? (p.stroke & 0xFFFFFF) : 0);
            }
            if (id == R.color.card_panel_stroke) {
                return ((night ? 0x77 : 0x33) << 24) | (night ? (p.stroke & 0xFFFFFF) : 0);
            }
            if (id == R.color.card_tile) {
                return ((night ? 0xD1 : 0xFF) << 24) | (p.raised & 0xFFFFFF);
            }
            if (id == R.color.card_tile_stroke || id == R.color.card_divider) {
                int alpha = p.strokeAlpha > 0 ? Math.min(255, p.strokeAlpha) : (night ? 0x55 : 0x1F);
                return (alpha << 24) | (p.stroke & 0xFFFFFF);
            }
            if (id == R.color.card_option) {
                return ((night ? 0xB3 : 0xFF) << 24) | (p.raised & 0xFFFFFF);
            }
            if (id == R.color.card_option_stroke) {
                int alpha = p.strokeAlpha > 0 ? Math.min(255, p.strokeAlpha) : (night ? 0x66 : 0x1F);
                return (alpha << 24) | (p.stroke & 0xFFFFFF);
            }
            if (id == R.color.card_track) {
                return ((night ? 0x55 : 0x26) << 24) | (night ? (p.raised & 0xFFFFFF) : 0);
            }
        }

        if (customText) {
            if (id == R.color.card_text) return 0xFF000000 | text;
            // Night text is light on a dark surface, so its secondary tones swap their weights.
            if (id == R.color.card_text_subtitle) return (night ? 0xB3 : 0xD9) << 24 | text;
            if (id == R.color.card_text_secondary) return (night ? 0xD9 : 0xB3) << 24 | text;
            if (id == R.color.card_control_disabled) return 0x9E000000 | text;
        } else if (p != null) {
            if (id == R.color.card_text) return p.text;
            if (id == R.color.card_text_secondary || id == R.color.card_text_subtitle) {
                return p.textSecondary;
            }
            if (id == R.color.card_control_disabled) {
                return 0x9E000000 | (p.text & 0xFFFFFF);
            }
        }

        if (customAccent) {
            if (id == R.color.card_progress || id == R.color.card_control_pressed
                    || id == R.color.card_status || id == R.color.card_option_selected_stroke) {
                return 0xFF000000 | accent;
            }
            if (id == R.color.card_option_selected) return (night ? 0x59 : 0x33) << 24 | accent;
        } else if (p != null) {
            if (id == R.color.card_progress || id == R.color.card_control_pressed
                    || id == R.color.card_status || id == R.color.card_option_selected_stroke
                    || id == R.color.card_source_dot) {
                return p.accent;
            }
            if (id == R.color.card_option_selected) {
                return ((night ? 0x59 : 0x33) << 24) | (p.accent & 0xFFFFFF);
            }
        }
        return null;
    }

    @Override public boolean equals(Object other) {
        return other instanceof CardPalette palette && palette.night == night
                && palette.background == background && palette.text == text
                && palette.accent == accent;
    }

    @Override public int hashCode() {
        return ((Boolean.hashCode(night) * 31 + background) * 31 + text) * 31 + accent;
    }
}
