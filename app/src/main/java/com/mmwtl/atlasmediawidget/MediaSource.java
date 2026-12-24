package com.mmwtl.atlasmediawidget;

import android.os.Bundle;

import java.util.List;

final class MediaSource {
    enum Id {
        UNKNOWN, USB, BT, RADIO, ONLINE, OTHER, YUNTING, CPAA, CARPLAY, ANDROID_AUTO;

        static Id fromWire(String value) {
            if (value == null) return UNKNOWN;
            try {
                return valueOf(value);
            } catch (IllegalArgumentException ignored) {
                return UNKNOWN;
            }
        }

        String label() {
            return switch (this) {
                case USB -> "USB";
                case BT -> "Bluetooth";
                case RADIO -> "Радио";
                case ONLINE -> "Онлайн";
                case OTHER -> "Другое";
                case YUNTING -> "Yunting";
                case CPAA -> "Проекция";
                case CARPLAY -> "CarPlay";
                case ANDROID_AUTO -> "Android Auto";
                default -> "Неизвестно";
            };
        }

        Id projection(String owner) {
            if (this != CPAA) return this;
            if (MediaSourceLauncher.isOpenHeadunitPackage(owner)) return ANDROID_AUTO;
            return "com.autolink.carplay".equals(owner) || "com.autolink.carplay.app".equals(owner)
                    ? CARPLAY : CPAA;
        }

        Id displayId() {
            return this == YUNTING ? ONLINE : this;
        }
    }

    final Id id;
    final boolean connected;
    final boolean available;
    final boolean selected;
    final long capabilities;

    MediaSource(Id id, boolean connected, boolean available, boolean selected, long capabilities) {
        this.id = id;
        this.connected = connected;
        this.available = available;
        this.selected = selected;
        this.capabilities = capabilities;
    }

    static MediaSource fromBundle(Bundle bundle) {
        return new MediaSource(
                Id.fromWire(bundle.getString(MediaBridgeContract.K_SOURCE_ID)),
                bundle.getBoolean(MediaBridgeContract.K_SOURCE_CONNECTED),
                bundle.getBoolean(MediaBridgeContract.K_SOURCE_AVAILABLE),
                bundle.getBoolean(MediaBridgeContract.K_SOURCE_SELECTED),
                bundle.getLong(MediaBridgeContract.K_SOURCE_CAPABILITIES)
        );
    }

    static Id selectedId(Id audioSource, List<MediaSource> sources) {
        if (audioSource != null && audioSource != Id.UNKNOWN) return audioSource;
        for (MediaSource source : sources) if (source.selected) return source.id;
        return Id.UNKNOWN;
    }
}
