package com.mmwtl.atlasmediawidget;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.app.Application;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.net.Uri;

import java.io.File;
import java.io.FileOutputStream;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 30)
public final class SystemUiArtworkStoreTest {
    private Application app;

    @Before public void setUp() {
        app = RuntimeEnvironment.getApplication();
        SystemUiArtworkStore.clear();
        File dir = new File(app.getCacheDir(), SystemUiArtworkStore.CACHE_DIR_NAME);
        File[] files = dir.listFiles();
        if (files != null) {
            for (File file : files) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
            }
        }
    }

    @Test public void calculateInSampleSizePreventsOversizedAllocations() {
        assertEquals(1, SystemUiArtworkStore.calculateInSampleSize(128, 128, 256));
        assertEquals(1, SystemUiArtworkStore.calculateInSampleSize(300, 300, 256));
        assertEquals(2, SystemUiArtworkStore.calculateInSampleSize(512, 512, 256));
        assertEquals(4, SystemUiArtworkStore.calculateInSampleSize(1024, 1024, 256));
        assertEquals(8, SystemUiArtworkStore.calculateInSampleSize(4000, 200, 256));
        assertEquals(1, SystemUiArtworkStore.calculateInSampleSize(0, 0, 256));
    }

    @Test public void scalesLargeArtworkPreservingAspectAndReusesCachedFile() throws Exception {
        File wide = writePng(new File(app.getCacheDir(), "wide.png"), 600, 300, Color.RED);
        String sourceUri = Uri.fromFile(wide).toString();
        String token = SystemUiMediaState.artworkToken(sourceUri, 1L);
        SystemUiArtworkStore.register(token, sourceUri);

        File first = SystemUiArtworkStore.getOrCreateThumbnail(app, token);
        assertNotNull(first);
        assertTrue(first.isFile());
        Bitmap decoded = BitmapFactory.decodeFile(first.getAbsolutePath());
        assertNotNull(decoded);
        assertEquals(256, decoded.getWidth());
        assertEquals(128, decoded.getHeight());
        decoded.recycle();

        // Removing the original source proves a repeat lookup serves from the disk cache.
        assertTrue(wide.delete());
        File second = SystemUiArtworkStore.getOrCreateThumbnail(app, token);
        assertNotNull(second);
        assertEquals(first.getAbsolutePath(), second.getAbsolutePath());
    }

    @Test public void keepsSmallArtworkUnscaledAndPrunesOldCacheFiles() throws Exception {
        File dir = new File(app.getCacheDir(), SystemUiArtworkStore.CACHE_DIR_NAME);
        for (int i = 1; i <= 6; i++) {
            File src = writePng(new File(app.getCacheDir(), "small_" + i + ".png"),
                    96, 96, Color.rgb(i * 30, 100, 150));
            String uri = Uri.fromFile(src).toString();
            String token = SystemUiMediaState.artworkToken(uri, i);
            SystemUiArtworkStore.register(token, uri);
            File thumb = SystemUiArtworkStore.getOrCreateThumbnail(app, token);
            assertNotNull(thumb);
            if (i == 1) {
                Bitmap decoded = BitmapFactory.decodeFile(thumb.getAbsolutePath());
                assertNotNull(decoded);
                assertEquals(96, decoded.getWidth());
                assertEquals(96, decoded.getHeight());
                decoded.recycle();
            }
            // Give files distinct timestamps for deterministic LRU pruning.
            //noinspection ResultOfMethodCallIgnored
            thumb.setLastModified(1_000_000L + i * 1_000L);
        }
        File[] remaining = dir.listFiles();
        assertNotNull(remaining);
        assertTrue("Expected at most " + SystemUiArtworkStore.MAX_CACHE_FILES
                        + " cached thumbnails, got " + remaining.length,
                remaining.length <= SystemUiArtworkStore.MAX_CACHE_FILES);
    }

    @Test public void rejectsInvalidUnregisteredOrMissingSource() {
        assertNull(SystemUiArtworkStore.getOrCreateThumbnail(app, "../etc/passwd"));
        assertNull(SystemUiArtworkStore.getOrCreateThumbnail(app, "1_0123456789abcdef"));

        String missingUri = Uri.fromFile(new File(app.getCacheDir(), "does_not_exist.png")).toString();
        String token = SystemUiMediaState.artworkToken(missingUri, 1L);
        SystemUiArtworkStore.register(token, missingUri);
        assertNull(SystemUiArtworkStore.getOrCreateThumbnail(app, token));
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
