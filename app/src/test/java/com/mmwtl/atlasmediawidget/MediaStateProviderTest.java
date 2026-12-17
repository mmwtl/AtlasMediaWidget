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
import android.net.Uri;
import android.os.Bundle;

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
        provider = Robolectric.setupContentProvider(
                MediaStateProvider.class, MediaStateProvider.AUTHORITY);
    }

    @Test public void callReturnsCurrentMediaStateBundle() {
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
        assertEquals(0L, initial.getLong(SystemUiMediaState.KEY_UPDATED_AT));

        MediaStateProvider.setCurrentState(new SystemUiMediaState(
                true, true, "Европа Плюс", "106.2 MHz", "FM", "", 123_456L));

        Bundle active = app.getContentResolver().call(
                MediaStateProvider.AUTHORITY,
                SystemUiMediaState.METHOD_GET_MEDIA_STATE, null, null);
        assertNotNull(active);
        assertEquals(1, active.getInt(SystemUiMediaState.KEY_PROTOCOL_VERSION));
        assertTrue(active.getBoolean(SystemUiMediaState.KEY_ACTIVE));
        assertTrue(active.getBoolean(SystemUiMediaState.KEY_PLAYING));
        assertEquals("Европа Плюс", active.getString(SystemUiMediaState.KEY_TITLE));
        assertEquals("106.2 MHz", active.getString(SystemUiMediaState.KEY_ARTIST));
        assertEquals("FM", active.getString(SystemUiMediaState.KEY_SOURCE));
        assertEquals("", active.getString(SystemUiMediaState.KEY_PACKAGE_NAME));
        assertEquals(123_456L, active.getLong(SystemUiMediaState.KEY_UPDATED_AT));

        assertNull(provider.call("unknownMethod", null, null));
    }

    @Test public void queryReturnsSingleRowCursorWithNotificationUri() {
        MediaStateProvider.setCurrentState(new SystemUiMediaState(
                true, false, "Song", "Artist", "AIMP", "com.aimp.player", 777_000L));

        Uri uri = MediaStateProvider.contentUri();
        assertEquals("content://com.mmwtl.atlasmediawidget.media/state", uri.toString());

        try (Cursor cursor = app.getContentResolver().query(uri, null, null, null, null)) {
            assertNotNull(cursor);
            assertEquals(1, cursor.getCount());
            assertTrue(cursor.moveToFirst());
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

    @Test public void writeOperationsThrowUnsupportedOperationException() {
        Uri uri = MediaStateProvider.contentUri();
        assertThrows(UnsupportedOperationException.class,
                () -> provider.insert(uri, new ContentValues()));
        assertThrows(UnsupportedOperationException.class,
                () -> provider.update(uri, new ContentValues(), null, null));
        assertThrows(UnsupportedOperationException.class,
                () -> provider.delete(uri, null, null));
    }
}
