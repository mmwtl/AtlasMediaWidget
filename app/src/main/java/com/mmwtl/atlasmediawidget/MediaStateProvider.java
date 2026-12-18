package com.mmwtl.atlasmediawidget;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.UriMatcher;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * Read-only provider serving the active media session state and bounded artwork thumbnails to
 * AtlasLauncher's custom SystemUI status bar and media popup ({@code com.android.systemui} /
 * {@code com.ecarx.systemui.plugin}) for immediate reads on SystemUI startup or restart.
 */
public final class MediaStateProvider extends ContentProvider {
    static final String AUTHORITY = SystemUiMediaState.AUTHORITY;
    static final String PATH_STATE = SystemUiMediaState.PATH_STATE;
    static final String PATH_ARTWORK = SystemUiMediaState.PATH_ARTWORK;
    static final String MIME_TYPE_STATE =
            "vnd.android.cursor.item/vnd.com.mmwtl.atlasmediawidget.media.state";
    static final String MIME_TYPE_ARTWORK = "image/png";

    private static final int CODE_STATE = 1;
    private static final int CODE_ARTWORK = 2;
    private static final UriMatcher URI_MATCHER = new UriMatcher(UriMatcher.NO_MATCH);

    static {
        URI_MATCHER.addURI(AUTHORITY, PATH_STATE, CODE_STATE);
        URI_MATCHER.addURI(AUTHORITY, PATH_ARTWORK + "/*", CODE_ARTWORK);
    }

    private static volatile SystemUiMediaState currentState = SystemUiMediaState.INACTIVE;

    static Uri contentUri() {
        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(PATH_STATE)
                .build();
    }

    static Uri artworkUri(String token) {
        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(PATH_ARTWORK)
                .appendPath(token)
                .build();
    }

    static SystemUiMediaState currentState() {
        return currentState;
    }

    static void setCurrentState(SystemUiMediaState state) {
        SystemUiMediaState next = state == null ? SystemUiMediaState.INACTIVE : state;
        currentState = next;
        if (!next.active) {
            SystemUiArtworkStore.clear();
        }
    }

    static void registerArtwork(String token, String sourceArtworkUri) {
        SystemUiArtworkStore.register(token, sourceArtworkUri);
    }

    static void clearArtwork() {
        SystemUiArtworkStore.clear();
    }

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (SystemUiMediaState.METHOD_GET_MEDIA_STATE.equals(method)) {
            return currentState.toBundle();
        }
        return super.call(method, arg, extras);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] selectionArgs,
            String sortOrder) {
        if (uri == null || URI_MATCHER.match(uri) != CODE_STATE) {
            return null;
        }
        SystemUiMediaState state = currentState;
        String[] columns = projection == null || projection.length == 0
                ? SystemUiMediaState.COLUMNS : projection;
        MatrixCursor cursor = new MatrixCursor(columns, 1);
        Object[] row = new Object[columns.length];
        for (int index = 0; index < columns.length; index++) {
            row[index] = state.columnValue(columns[index]);
        }
        cursor.addRow(row);
        Context context = getContext();
        if (context != null) {
            cursor.setNotificationUri(context.getContentResolver(), contentUri());
        }
        return cursor;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) {
            throw new SecurityException("MediaStateProvider is read-only");
        }
        if (uri == null || URI_MATCHER.match(uri) != CODE_ARTWORK) {
            throw new FileNotFoundException("Unsupported URI: " + uri);
        }
        String token = uri.getLastPathSegment();
        if (!SystemUiMediaState.isValidArtworkToken(token)) {
            throw new FileNotFoundException("Invalid artwork token");
        }
        Context context = getContext();
        if (context == null) {
            throw new FileNotFoundException("Provider context unavailable");
        }
        File thumbnail = SystemUiArtworkStore.getOrCreateThumbnail(context, token);
        if (thumbnail == null || !thumbnail.isFile()) {
            throw new FileNotFoundException("Artwork not available: " + token);
        }
        return ParcelFileDescriptor.open(thumbnail, ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(Uri uri) {
        if (uri == null) return null;
        return switch (URI_MATCHER.match(uri)) {
            case CODE_STATE -> MIME_TYPE_STATE;
            case CODE_ARTWORK -> SystemUiMediaState.isValidArtworkToken(uri.getLastPathSegment())
                    ? MIME_TYPE_ARTWORK : null;
            default -> null;
        };
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        throw new UnsupportedOperationException("MediaStateProvider is read-only");
    }

    @Override
    public int delete(Uri uri, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("MediaStateProvider is read-only");
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] selectionArgs) {
        throw new UnsupportedOperationException("MediaStateProvider is read-only");
    }
}
