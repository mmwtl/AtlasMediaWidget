package com.mmwtl.atlasmediawidget;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.UriMatcher;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Bundle;

/**
 * Read-only provider serving the active media session state to AtlasLauncher's custom SystemUI
 * status bar ({@code com.android.systemui} / {@code com.ecarx.systemui.plugin}) for immediate
 * reads on SystemUI startup or restart.
 */
public final class MediaStateProvider extends ContentProvider {
    static final String AUTHORITY = SystemUiMediaState.AUTHORITY;
    static final String PATH_STATE = SystemUiMediaState.PATH_STATE;
    static final String MIME_TYPE_STATE =
            "vnd.android.cursor.item/vnd.com.mmwtl.atlasmediawidget.media.state";

    private static final int CODE_STATE = 1;
    private static final UriMatcher URI_MATCHER = new UriMatcher(UriMatcher.NO_MATCH);

    static {
        URI_MATCHER.addURI(AUTHORITY, PATH_STATE, CODE_STATE);
    }

    private static volatile SystemUiMediaState currentState = SystemUiMediaState.INACTIVE;

    static Uri contentUri() {
        return new Uri.Builder()
                .scheme("content")
                .authority(AUTHORITY)
                .appendPath(PATH_STATE)
                .build();
    }

    static SystemUiMediaState currentState() {
        return currentState;
    }

    static void setCurrentState(SystemUiMediaState state) {
        currentState = state == null ? SystemUiMediaState.INACTIVE : state;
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
    public String getType(Uri uri) {
        return uri != null && URI_MATCHER.match(uri) == CODE_STATE ? MIME_TYPE_STATE : null;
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
