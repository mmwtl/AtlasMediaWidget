package com.mmwtl.atlasmediawidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.content.ContentValues;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.InputStream;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public final class MediaStateProviderTest {
    private Application app;
    private MediaStateProvider provider;

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        MediaStateProvider.setCurrentState(SystemUiMediaState.INACTIVE);
        MediaStateProvider.clearArtwork();
        provider = Robolectric.setupContentProvider(
                MediaStateProvider.class, MediaStateProvider.AUTHORITY);
    }

    @Test public void callReturnsCurrentMediaStateBundleWithPopupFields() {
        Bundle initial = app.getContentResolver().call(
                MediaStateProvider.contentUri(),
                SystemUiMediaState.METHOD_GET_MEDIA_STATE, null, null);
        assertNotNull(initial);
        assertEquals(1, initial.getInt(SystemUiMediaState.KEY_PROTOCOL_VERSION));
        assertFalse(initial.getBoolean(SystemUiMediaState.KEY_ACTIVE));
        assertFalse(initial.getBoolean(SystemUiMediaState.KEY_PLAYING));
        assertEquals("", initial.getString(SystemUiMediaState.KEY_TITLE));
        assertEquals("", initial.getString(SystemUiMediaState.KEY_ARTIST));
        assertEquals("", initial.getString(SystemUiMediaState.KEY_SOURCE));
        assertEquals("", initial.getString(SystemUiMediaState.KEY_PACKAGE_NAME));
        assertEquals(0, initial.getInt(SystemUiMediaState.KEY_PLAYER_ICON, -1));
        assertEquals(0L, initial.getLong(SystemUiMediaState.KEY_UPDATED_AT));
        assertEquals(-1L, initial.getLong(SystemUiMediaState.KEY_DURATION_MS));
        assertEquals(-1L, initial.getLong(SystemUiMediaState.KEY_POSITION_MS));
        assertEquals(0L, initial.getLong(SystemUiMediaState.KEY_POSITION_ELAPSED_MS));
        assertFalse(initial.getBoolean(SystemUiMediaState.KEY_CAN_SEEK));
        assertEquals("", initial.getString(SystemUiMediaState.KEY_ARTWORK_URI));
        assertEquals("", initial.getString(SystemUiMediaState.KEY_CUSTOM_ACTIONS));

        String artworkUri = SystemUiMediaState.artworkUriFor("content://source/cover.jpg", 2L);
        String actionsJson = SystemUiMediaState.encodeCustomActions(java.util.List.of(
                new MediaCustomAction("LIKE", "Нравится", 42, "ru.yandex.music")));
        MediaStateProvider.setCurrentState(new SystemUiMediaState(
                true, true, "Группа крови", "Кино", "Яндекс Музыка", "ru.yandex.music", 123_456L,
                245_000L, 61_000L, 900_000L, true, artworkUri, actionsJson));

        Bundle active = app.getContentResolver().call(
                MediaStateProvider.AUTHORITY,
                SystemUiMediaState.METHOD_GET_MEDIA_STATE, null, null);
        assertNotNull(active);
        assertEquals(1, active.getInt(SystemUiMediaState.KEY_PROTOCOL_VERSION));
        assertTrue(active.getBoolean(SystemUiMediaState.KEY_ACTIVE));
        assertTrue(active.getBoolean(SystemUiMediaState.KEY_PLAYING));
        assertEquals("Группа крови", active.getString(SystemUiMediaState.KEY_TITLE));
        assertEquals("Кино", active.getString(SystemUiMediaState.KEY_ARTIST));
        assertEquals("Яндекс Музыка", active.getString(SystemUiMediaState.KEY_SOURCE));
        assertEquals("ru.yandex.music", active.getString(SystemUiMediaState.KEY_PACKAGE_NAME));
        assertEquals(R.drawable.ic_player_yandexmusic, active.getInt(SystemUiMediaState.KEY_PLAYER_ICON));
        assertEquals(123_456L, active.getLong(SystemUiMediaState.KEY_UPDATED_AT));
        assertEquals(245_000L, active.getLong(SystemUiMediaState.KEY_DURATION_MS));
        assertEquals(61_000L, active.getLong(SystemUiMediaState.KEY_POSITION_MS));
        assertEquals(900_000L, active.getLong(SystemUiMediaState.KEY_POSITION_ELAPSED_MS));
        assertTrue(active.getBoolean(SystemUiMediaState.KEY_CAN_SEEK));
        assertEquals(artworkUri, active.getString(SystemUiMediaState.KEY_ARTWORK_URI));
        assertEquals(actionsJson, active.getString(SystemUiMediaState.KEY_CUSTOM_ACTIONS));

        assertNull(provider.call("unknownMethod", null, null));
    }

    @Test public void queryReturnsSingleRowCursorWithPopupColumnsAndNotificationUri() {
        String artworkUri = SystemUiMediaState.artworkUriFor("content://source/cover.jpg", 5L);
        String actionsJson = SystemUiMediaState.encodeCustomActions(java.util.List.of(
                new MediaCustomAction("SHUFFLE", "Shuffle", 7, "com.aimp.player")));
        MediaStateProvider.setCurrentState(new SystemUiMediaState(
                true, false, "Song", "Artist", "AIMP", "com.aimp.player", 777_000L,
                190_000L, 30_000L, 500_000L, true, artworkUri, actionsJson));

        Uri uri = MediaStateProvider.contentUri();
        assertEquals("content://com.mmwtl.atlasmediawidget.media/state", uri.toString());

        try (Cursor cursor = app.getContentResolver().query(uri, null, null, null, null)) {
            assertNotNull(cursor);
            assertEquals(1, cursor.getCount());
            assertTrue(cursor.moveToFirst());
            assertEquals(R.drawable.ic_player_aimp, cursor.getInt(cursor.getColumnIndexOrThrow(
                    SystemUiMediaState.KEY_PLAYER_ICON)));
            assertEquals(1, cursor.getInt(cursor.getColumnIndexOrThrow(
                    SystemUiMediaState.KEY_PROTOCOL_VERSION)));
            assertEquals(1, cursor.getInt(cursor.getColumnIndexOrThrow(
                    SystemUiMediaState.KEY_ACTIVE)));
            assertEquals(0, cursor.getInt(cursor.getColumnIndexOrThrow(
                    SystemUiMediaState.KEY_PLAYING)));
            assertEquals("Song", cursor.getString(cursor.getColumnIndexOrThrow(
                    SystemUiMediaState.KEY_TITLE)));
            assertEquals("Artist", cursor.getString(cursor.getColumnIndexOrThrow(
                    SystemUiMediaState.KEY_ARTIST)));
            assertEquals("AIMP", cursor.getString(cursor.getColumnIndexOrThrow(
                    SystemUiMediaState.KEY_SOURCE)));
            assertEquals("com.aimp.player", cursor.getString(cursor.getColumnIndexOrThrow(
                    SystemUiMediaState.KEY_PACKAGE_NAME)));
            assertEquals(777_000L, cursor.getLong(cursor.getColumnIndexOrThrow(
                    SystemUiMediaState.KEY_UPDATED_AT)));
            assertEquals(190_000L, cursor.getLong(cursor.getColumnIndexOrThrow(
                    SystemUiMediaState.KEY_DURATION_MS)));
            assertEquals(30_000L, cursor.getLong(cursor.getColumnIndexOrThrow(
                    SystemUiMediaState.KEY_POSITION_MS)));
            assertEquals(500_000L, cursor.getLong(cursor.getColumnIndexOrThrow(
                    SystemUiMediaState.KEY_POSITION_ELAPSED_MS)));
            assertEquals(1, cursor.getInt(cursor.getColumnIndexOrThrow(
                    SystemUiMediaState.KEY_CAN_SEEK)));
            assertEquals(artworkUri, cursor.getString(cursor.getColumnIndexOrThrow(
                    SystemUiMediaState.KEY_ARTWORK_URI)));
            assertEquals(actionsJson, cursor.getString(cursor.getColumnIndexOrThrow(
                    SystemUiMediaState.KEY_CUSTOM_ACTIONS)));
            assertEquals(uri, cursor.getNotificationUri());
        }

        String[] projection = {SystemUiMediaState.KEY_TITLE, SystemUiMediaState.KEY_ACTIVE};
        try (Cursor projected = provider.query(uri, projection, null, null, null)) {
            assertNotNull(projected);
            assertEquals(2, projected.getColumnCount());
            assertTrue(projected.moveToFirst());
            assertEquals("Song", projected.getString(0));
            assertEquals(1, projected.getInt(1));
        }

        Uri invalid = Uri.parse("content://com.mmwtl.atlasmediawidget.media/other");
        assertNull(provider.query(invalid, null, null, null, null));
        assertEquals(MediaStateProvider.MIME_TYPE_STATE, provider.getType(uri));
        assertNull(provider.getType(invalid));
    }

    @Test public void openFileServesBoundedThumbnailAndEnforcesReadOnlyAndAccessRules()
            throws Exception {
        File sourceFile = writePng(new File(app.getCacheDir(), "src_cover_512.png"),
                512, 512, Color.rgb(30, 120, 210));
        String sourceUri = Uri.fromFile(sourceFile).toString();
        String token = SystemUiMediaState.artworkToken(sourceUri, 1L);
        Uri artworkUri = MediaStateProvider.artworkUri(token);

        MediaStateProvider.registerArtwork(token, sourceUri);
        MediaStateProvider.setCurrentState(new SystemUiMediaState(
                true, true, "Song", "Artist", "AIMP", "com.aimp.player", 1_000L,
                180_000L, 10_000L, 50_000L, true, artworkUri.toString()));

        assertEquals(MediaStateProvider.MIME_TYPE_ARTWORK, provider.getType(artworkUri));
        try (InputStream stream = app.getContentResolver().openInputStream(artworkUri)) {
            assertNotNull(stream);
            Bitmap decoded = BitmapFactory.decodeStream(stream);
            assertNotNull(decoded);
            assertEquals(SystemUiArtworkStore.MAX_THUMBNAIL_EDGE_PX, decoded.getWidth());
            assertEquals(SystemUiArtworkStore.MAX_THUMBNAIL_EDGE_PX, decoded.getHeight());
            decoded.recycle();
        }

        // Write modes rejected.
        assertThrows(SecurityException.class, () -> provider.openFile(artworkUri, "w"));
        assertThrows(SecurityException.class, () -> provider.openFile(artworkUri, "rw"));
        assertThrows(SecurityException.class, () -> provider.openFile(artworkUri, "rwt"));

        // Invalid paths, traversal, state URI, and unregistered tokens rejected.
        assertThrows(FileNotFoundException.class,
                () -> provider.openFile(MediaStateProvider.contentUri(), "r"));
        assertThrows(FileNotFoundException.class,
                () -> provider.openFile(Uri.parse(
                        "content://com.mmwtl.atlasmediawidget.media/artwork/..%2Fstate"), "r"));
        assertThrows(FileNotFoundException.class,
                () -> provider.openFile(Uri.parse(
                        "content://com.mmwtl.atlasmediawidget.media/artwork/99_0123456789abcdef"), "r"));
        assertNull(provider.getType(Uri.parse(
                "content://com.mmwtl.atlasmediawidget.media/artwork/bad-token")));

        // Going inactive clears active artwork registry so stale URI can no longer be opened.
        MediaStateProvider.setCurrentState(SystemUiMediaState.INACTIVE);
        assertThrows(FileNotFoundException.class, () -> provider.openFile(artworkUri, "r"));
    }

    @Test public void writeOperationsThrowUnsupportedOperationException() {
        Uri uri = MediaStateProvider.contentUri();
        assertThrows(UnsupportedOperationException.class,
                () -> provider.insert(uri, new ContentValues()));
        assertThrows(UnsupportedOperationException.class,
                () -> provider.update(uri, new ContentValues(), null, null));
        assertThrows(UnsupportedOperationException.class,
                () -> provider.delete(uri, null, null));
    }

    private static File writePng(File file, int width, int height, int color) throws Exception {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(color);
        try (FileOutputStream out = new FileOutputStream(file)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out));
        } finally {
            bitmap.recycle();
        }
        return file;
    }
}
