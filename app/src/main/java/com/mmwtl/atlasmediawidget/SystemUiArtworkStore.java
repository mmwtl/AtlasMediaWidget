package com.mmwtl.atlasmediawidget;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Binder;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Serves bounded read-only artwork thumbnails for {@link MediaStateProvider}.
 *
 * <p>Thumbnails are generated lazily on first {@code openFile} (on a Binder thread) instead of
 * eagerly on every snapshot, and cached in a small private subdirectory under {@code cacheDir}
 * so repeated reads do not re-decode or re-compress. Only tokens explicitly registered for the
 * active session are readable; going inactive clears the active token registry.</p>
 */
final class SystemUiArtworkStore {
    static final String CACHE_DIR_NAME = "systemui_artwork";
    static final int MAX_THUMBNAIL_EDGE_PX = 256;
    static final int MAX_ACTIVE_TOKENS = 4;
    static final int MAX_CACHE_FILES = 4;

    private static final Object LOCK = new Object();
    private static final Map<String, String> ACTIVE_SOURCES = new LinkedHashMap<>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
            return size() > MAX_ACTIVE_TOKENS;
        }
    };

    private SystemUiArtworkStore() {}

    static void register(String token, String sourceArtworkUri) {
        if (!SystemUiMediaState.isValidArtworkToken(token)
                || sourceArtworkUri == null || sourceArtworkUri.isBlank()) {
            return;
        }
        synchronized (LOCK) {
            ACTIVE_SOURCES.put(token, sourceArtworkUri.trim());
        }
    }

    static String lookupSource(String token) {
        if (!SystemUiMediaState.isValidArtworkToken(token)) return null;
        synchronized (LOCK) {
            return ACTIVE_SOURCES.get(token);
        }
    }

    static void clear() {
        synchronized (LOCK) {
            ACTIVE_SOURCES.clear();
        }
    }

    static File getOrCreateThumbnail(Context context, String token) {
        if (context == null || !SystemUiMediaState.isValidArtworkToken(token)) return null;
        String sourceUri = lookupSource(token);
        if (sourceUri == null || sourceUri.isBlank()) return null;

        Context appContext = context.getApplicationContext();
        File dir = new File(appContext.getCacheDir(), CACHE_DIR_NAME);
        File target = new File(dir, "thumb_" + token + ".png");

        synchronized (LOCK) {
            // Re-check registration inside the lock in case playback became inactive concurrently.
            String currentSource = ACTIVE_SOURCES.get(token);
            if (currentSource == null || currentSource.isBlank()) return null;
            if (!isContainedIn(dir, target)) return null;
            if (target.isFile() && target.length() > 0L) {
                target.setLastModified(System.currentTimeMillis());
                return target;
            }
            if (!dir.isDirectory() && !dir.mkdirs()) {
                AppLog.warn("Cannot create SystemUI artwork cache directory", null);
                return null;
            }
            Bitmap thumbnail = decodeThumbnail(appContext, currentSource);
            if (thumbnail == null) return null;
            try {
                if (!writeAtomicPng(thumbnail, dir, target)) return null;
            } finally {
                thumbnail.recycle();
            }
            pruneCache(dir, target);
            return target.isFile() && target.length() > 0L ? target : null;
        }
    }

    /**
     * Power-of-two sample size that keeps the largest decoded dimension close to {@code maxEdge}
     * without shrinking below it prematurely, preventing large allocations on oversized inputs.
     */
    static int calculateInSampleSize(int width, int height, int maxEdge) {
        if (width <= 0 || height <= 0 || maxEdge <= 0) return 1;
        int sample = 1;
        int largest = Math.max(width, height);
        while (largest / (sample * 2) >= maxEdge && sample < (1 << 29)) {
            sample <<= 1;
        }
        return sample;
    }

    private static Bitmap decodeThumbnail(Context context, String sourceUri) {
        ArtworkRef ref = ArtworkRef.mediaUri(sourceUri);
        if (ref.isEmpty()) return null;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream input = openSource(context, ref)) {
                if (input == null) return null;
                BitmapFactory.decodeStream(input, null, bounds);
            }
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;

            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inSampleSize = calculateInSampleSize(
                    bounds.outWidth, bounds.outHeight, MAX_THUMBNAIL_EDGE_PX);
            options.inScaled = false;
            Bitmap decoded;
            try (InputStream input = openSource(context, ref)) {
                if (input == null) return null;
                decoded = BitmapFactory.decodeStream(input, null, options);
            }
            if (decoded == null) return null;

            int largest = Math.max(decoded.getWidth(), decoded.getHeight());
            if (largest <= MAX_THUMBNAIL_EDGE_PX) return decoded;

            float scale = (float) MAX_THUMBNAIL_EDGE_PX / largest;
            int targetWidth = Math.max(1, Math.round(decoded.getWidth() * scale));
            int targetHeight = Math.max(1, Math.round(decoded.getHeight() * scale));
            Bitmap scaled = Bitmap.createScaledBitmap(decoded, targetWidth, targetHeight, true);
            if (scaled != decoded) decoded.recycle();
            return scaled;
        } catch (OutOfMemoryError error) {
            AppLog.warn("Cannot allocate SystemUI artwork thumbnail", error);
        } catch (Exception error) {
            AppLog.warn("Cannot decode SystemUI artwork thumbnail", error);
        }
        return null;
    }

    private static InputStream openSource(Context context, ArtworkRef artwork) throws IOException {
        return switch (artwork.kind) {
            case CONTENT_URI -> {
                Uri uri = Uri.parse(artwork.value);
                if (!(context.getPackageName() + ".fileprovider").equals(uri.getAuthority())) {
                    yield context.getContentResolver().openInputStream(uri);
                }
                // A nested call to our private FileProvider would otherwise inherit SystemUI's UID.
                long identity = Binder.clearCallingIdentity();
                try {
                    yield context.getContentResolver().openInputStream(uri);
                } finally {
                    Binder.restoreCallingIdentity(identity);
                }
            }
            case FILE -> new FileInputStream(artwork.value);
            case ASSET -> context.getAssets().open(artwork.value);
            case NONE -> null;
        };
    }

    private static boolean writeAtomicPng(Bitmap bitmap, File dir, File target) {
        File temp = null;
        try {
            temp = File.createTempFile("thumb-", ".tmp", dir);
            try (FileOutputStream out = new FileOutputStream(temp)) {
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)) {
                    return false;
                }
                out.flush();
            }
            if (temp.length() <= 0L) return false;
            if (!temp.renameTo(target)) {
                if (target.isFile() && target.length() > 0L) return true;
                return false;
            }
            temp = null;
            return true;
        } catch (IOException error) {
            AppLog.warn("Cannot write SystemUI artwork thumbnail", error);
            return false;
        } finally {
            if (temp != null && temp.exists()) {
                //noinspection ResultOfMethodCallIgnored
                temp.delete();
            }
        }
    }

    private static void pruneCache(File dir, File keep) {
        File[] files = dir.listFiles();
        if (files == null || files.length == 0) return;
        List<File> thumbnails = new ArrayList<>();
        for (File file : files) {
            if (!file.isFile()) continue;
            if (file.getName().endsWith(".tmp")) {
                //noinspection ResultOfMethodCallIgnored
                file.delete();
                continue;
            }
            if (!file.equals(keep)) {
                thumbnails.add(file);
            }
        }
        if (thumbnails.size() <= MAX_CACHE_FILES - 1) return;
        thumbnails.sort(Comparator.comparingLong(File::lastModified).reversed());
        for (int i = MAX_CACHE_FILES - 1; i < thumbnails.size(); i++) {
            //noinspection ResultOfMethodCallIgnored
            thumbnails.get(i).delete();
        }
    }

    private static boolean isContainedIn(File dir, File target) {
        try {
            String dirPath = dir.getCanonicalPath();
            String targetPath = target.getCanonicalPath();
            return targetPath.startsWith(dirPath + File.separator);
        } catch (IOException error) {
            return false;
        }
    }
}
