package com.mmwtl.atlasmediawidget;

import android.os.Build;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;

final class RadioStationLists {
    static final RadioStationLists EMPTY = new RadioStationLists(0L, List.of(), List.of());

    final long generation;
    final String favoritesScope;
    final List<RadioStation> saved;
    final List<RadioStation> favorites;

    RadioStationLists(long generation, List<RadioStation> saved,
            List<RadioStation> favorites) {
        this(generation, saved, favorites, "");
    }

    private RadioStationLists(long generation, List<RadioStation> saved,
            List<RadioStation> favorites, String favoritesScope) {
        this.generation = generation;
        this.favoritesScope = favoritesScope;
        this.saved = immutableDeduplicated(saved);
        this.favorites = immutableDeduplicated(favorites);
    }

    record FavoriteChange(String scope, int band, int frequency, boolean add) {
        String token() { return scope + ":" + band + ":" + frequency + ":" + add; }
    }

    FavoriteChange favoriteChange(MediaSnapshot snapshot) {
        if (favoritesScope.isEmpty() || snapshot == null
                || !snapshot.supports(MediaBridgeContract.CAP_TUNE_RADIO)
                || MediaSource.selectedId(snapshot.audioSource, snapshot.sources).displayId()
                        != MediaSource.Id.RADIO) return null;
        int[] station = RadioStationNavigator.parseMediaId(snapshot.mediaId);
        if (station == null || station[0] < 1 || station[0] > 2
                || RadioBandScale.fromMediaId(snapshot.mediaId) == null) return null;
        int band = station[0];
        int frequency = RadioStationNavigator.normalizedFrequency(station[1]);
        boolean saved = favorites.stream().anyMatch(favorite -> favorite.band == band
                && RadioStationNavigator.normalizedFrequency(favorite.frequencyKHz) == frequency);
        return new FavoriteChange(favoritesScope, band, station[1], !saved);
    }

    List<RadioStation> navigationStations(boolean favoritesOnly) {
        return favoritesOnly ? favorites : saved;
    }

    static RadioStationLists fromBundle(Bundle bundle) {
        int version = bundle.getInt(MediaBridgeContract.K_VERSION, -1);
        if (version != MediaBridgeContract.VERSION) {
            throw new IllegalArgumentException("Unsupported radio list protocolVersion=" + version);
        }
        return new RadioStationLists(
                bundle.getLong(MediaBridgeContract.K_GENERATION),
                parse(bundle, MediaBridgeContract.K_RADIO_SAVED_STATIONS),
                parse(bundle, MediaBridgeContract.K_RADIO_FAVORITE_STATIONS),
                bundle.getString(MediaBridgeContract.K_RADIO_FAVORITES_SCOPE, ""));
    }

    private static List<RadioStation> parse(Bundle bundle, String key) {
        ArrayList<Bundle> raw = Build.VERSION.SDK_INT >= 33
                ? bundle.getParcelableArrayList(key, Bundle.class)
                : legacyList(bundle, key);
        if (raw == null || raw.isEmpty()) return List.of();
        ArrayList<RadioStation> result = new ArrayList<>(raw.size());
        for (Bundle item : raw) {
            RadioStation station = RadioStation.fromBundle(item);
            if (station != null) result.add(station);
        }
        return result;
    }

    private static List<RadioStation> immutableDeduplicated(List<RadioStation> source) {
        LinkedHashMap<String, RadioStation> unique = new LinkedHashMap<>();
        if (source != null) {
            for (RadioStation station : source) {
                if (station != null) unique.putIfAbsent(station.id, station);
            }
        }
        return Collections.unmodifiableList(new ArrayList<>(unique.values()));
    }

    @SuppressWarnings("deprecation")
    private static ArrayList<Bundle> legacyList(Bundle bundle, String key) {
        return bundle.getParcelableArrayList(key);
    }
}
