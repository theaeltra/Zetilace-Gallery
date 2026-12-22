package com.zetilace.gallery;

import android.app.NativeActivity;
import android.content.ContentUris;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.Build;
import android.provider.DocumentsContract;
import android.provider.MediaStore;
import android.provider.Settings;
import android.util.Size;
import android.webkit.MimeTypeMap;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Android bridge for this gallery. It owns runtime permission requests, the SAF
 * folder picker, MediaStore queries, and thumbnail/preview decoding. Results are
 * sent to the Rust layer through the static native callbacks declared below.
 */
public final class GalleryActivity extends NativeActivity {
    private static final int REQUEST_MEDIA = 6401;
    private static final int REQUEST_FOLDER = 6402;
    private static final String PREFERENCES = "zetilace_gallery_storage";
    private static final String TREE_URI = "tree_uri";
    private static final int MAX_ITEMS = 5000;
    private static final int MAX_TREE_DIRECTORIES = 600;

    private static final ExecutorService MEDIA_EXECUTOR = Executors.newSingleThreadExecutor();
    private static final ExecutorService THUMB_EXECUTOR = Executors.newFixedThreadPool(3);
    private static final ExecutorService PREVIEW_EXECUTOR = Executors.newSingleThreadExecutor();

    private volatile Uri transientTree = null;

    private static native void nativeGalleryLoaded(String payload);
    private static native void nativeThumbnailReady(String uri, byte[] data);
    private static native void nativeThumbnailFailed(String uri);
    private static native void nativePreviewReady(String uri, byte[] data);
    private static native void nativePreviewFailed(String uri, String message);

    // ---- Methods called from Rust through JNI --------------------------------

    public void requestGalleryPermissions() {
        runOnUiThread(() -> {
            if (isFinishing()) return;
            String[] permissions = requiredPermissions();
            boolean missing = false;
            for (String permission : permissions) {
                if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
                    missing = true;
                    break;
                }
            }
            if (missing) {
                requestPermissions(permissions, REQUEST_MEDIA);
            } else {
                refreshGallery();
            }
        });
    }

    public void openGalleryFolderPicker() {
        runOnUiThread(() -> {
            if (isFinishing()) return;
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            intent.putExtra(Intent.EXTRA_LOCAL_ONLY, true);
            try {
                startActivityForResult(intent, REQUEST_FOLDER);
            } catch (RuntimeException error) {
                refreshGallery();
            }
        });
    }

    public void openGallerySettings() {
        runOnUiThread(() -> {
            if (isFinishing()) return;
            Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", getPackageName(), null));
            try {
                startActivity(intent);
            } catch (RuntimeException ignored) {
                // Some devices do not expose the details screen; nothing else to do.
            }
        });
    }

    public void clearGalleryFolder() {
        MEDIA_EXECUTOR.execute(() -> {
            String saved = preferences().getString(TREE_URI, null);
            if (saved != null) releaseTreePermission(Uri.parse(saved));
            transientTree = null;
            preferences().edit().remove(TREE_URI).apply();
            refreshGalleryInternal();
        });
    }

    public void refreshGallery() {
        MEDIA_EXECUTOR.execute(this::refreshGalleryInternal);
    }

    public void loadThumbnails(final String[] uris, final int requestedSize) {
        if (uris == null || uris.length == 0) return;
        final int size = Math.max(64, Math.min(requestedSize, 512));
        for (final String uriString : uris) {
            if (uriString == null || uriString.isEmpty()) continue;
            THUMB_EXECUTOR.execute(() -> {
                byte[] bytes = null;
                try {
                    bytes = encodeBitmap(Uri.parse(uriString), size, 80);
                } catch (Throwable ignored) {
                    // A corrupt or unsupported item keeps its placeholder.
                }
                if (bytes != null) {
                    nativeThumbnailReady(uriString, bytes);
                } else {
                    nativeThumbnailFailed(uriString);
                }
            });
        }
    }

    public void loadPreview(final String uriString) {
        if (uriString == null) return;
        PREVIEW_EXECUTOR.execute(() -> {
            try {
                byte[] bytes = encodePreviewBitmap(Uri.parse(uriString));
                if (bytes != null) {
                    nativePreviewReady(uriString, bytes);
                } else {
                    nativePreviewFailed(uriString, "Preview is not available for this item");
                }
            } catch (Throwable error) {
                nativePreviewFailed(uriString, "Preview is not available for this item");
            }
        });
    }

    // ---- Activity lifecycle --------------------------------------------------

    @Override
    protected void onResume() {
        super.onResume();
        refreshGallery();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_MEDIA) {
            refreshGallery();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQUEST_FOLDER) return;
        if (resultCode != RESULT_OK || data == null || data.getData() == null) {
            refreshGallery();
            return;
        }
        Uri tree = data.getData();
        String previous = preferences().getString(TREE_URI, null);
        try {
            int flags = data.getFlags() & Intent.FLAG_GRANT_READ_URI_PERMISSION;
            getContentResolver().takePersistableUriPermission(
                tree, flags | Intent.FLAG_GRANT_READ_URI_PERMISSION);
            if (previous != null && !previous.equals(tree.toString())) {
                releaseTreePermission(Uri.parse(previous));
            }
            preferences().edit().putString(TREE_URI, tree.toString()).apply();
            transientTree = null;
        } catch (RuntimeException error) {
            // Keep the grant for this session when a provider cannot persist it.
            if (previous != null && !previous.equals(tree.toString())) {
                releaseTreePermission(Uri.parse(previous));
            }
            preferences().edit().remove(TREE_URI).apply();
            transientTree = tree;
        }
        refreshGallery();
    }

    // ---- Permissions ---------------------------------------------------------

    private String[] requiredPermissions() {
        if (Build.VERSION.SDK_INT >= 34) {
            return new String[] {
                "android.permission.READ_MEDIA_IMAGES",
                "android.permission.READ_MEDIA_VIDEO",
                "android.permission.READ_MEDIA_VISUAL_USER_SELECTED"
            };
        }
        if (Build.VERSION.SDK_INT >= 33) {
            return new String[] {
                "android.permission.READ_MEDIA_IMAGES",
                "android.permission.READ_MEDIA_VIDEO"
            };
        }
        return new String[] {"android.permission.READ_EXTERNAL_STORAGE"};
    }

    private int getMediaAccessState() {
        if (Build.VERSION.SDK_INT >= 34) {
            boolean images = checkSelfPermission("android.permission.READ_MEDIA_IMAGES")
                == PackageManager.PERMISSION_GRANTED;
            boolean videos = checkSelfPermission("android.permission.READ_MEDIA_VIDEO")
                == PackageManager.PERMISSION_GRANTED;
            boolean selected = checkSelfPermission("android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
                == PackageManager.PERMISSION_GRANTED;
            if (images && videos) return 1;
            return images || videos || selected ? 2 : 0;
        }
        if (Build.VERSION.SDK_INT >= 33) {
            boolean images = checkSelfPermission("android.permission.READ_MEDIA_IMAGES")
                == PackageManager.PERMISSION_GRANTED;
            boolean videos = checkSelfPermission("android.permission.READ_MEDIA_VIDEO")
                == PackageManager.PERMISSION_GRANTED;
            if (images && videos) return 1;
            return images || videos ? 2 : 0;
        }
        return checkSelfPermission("android.permission.READ_EXTERNAL_STORAGE")
            == PackageManager.PERMISSION_GRANTED ? 1 : 0;
    }

    // ---- Library queries -----------------------------------------------------

    private void refreshGalleryInternal() {
        JSONObject payload = new JSONObject();
        JSONArray items = new JSONArray();
        int state = 0;
        String source = "none";
        boolean truncated = false;
        String error = null;
        try {
            int access = getMediaAccessState();
            Uri tree = currentTreeUri();
            if (tree != null) {
                state = 3;
                source = "folder";
                truncated = collectTreeMedia(tree, items);
            } else if (access != 0) {
                state = access;
                source = "library";
                truncated = collectMediaStore(items);
            }
        } catch (Throwable failure) {
            error = failure.getClass().getSimpleName();
            if (failure.getMessage() != null && !failure.getMessage().isEmpty()) {
                error = error + ": " + failure.getMessage();
            }
        }
        try {
            payload.put("state", state);
            payload.put("source", source);
            payload.put("truncated", truncated);
            payload.put("items", items);
            if (error != null) payload.put("error", error);
        } catch (JSONException ignored) {
            // JSONObject only holds string/int/boolean values created above.
        }
        final String json = payload.toString();
        runOnUiThread(() -> nativeGalleryLoaded(json));
    }

    private SharedPreferences preferences() {
        return getSharedPreferences(PREFERENCES, MODE_PRIVATE);
    }

    private Uri currentTreeUri() {
        String saved = preferences().getString(TREE_URI, null);
        if (saved != null) {
            Uri uri = Uri.parse(saved);
            if (hasPersistedRead(uri)) return uri;
            if (transientTree != null && transientTree.equals(uri)) return uri;
            preferences().edit().remove(TREE_URI).apply();
        }
        return transientTree;
    }

    private void releaseTreePermission(Uri tree) {
        if (tree == null) return;
        try {
            getContentResolver().releasePersistableUriPermission(
                tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (RuntimeException ignored) {
            // The provider may already have revoked or never persisted the grant.
        }
    }

    private boolean hasPersistedRead(Uri tree) {
        try {
            for (android.content.UriPermission permission
                    : getContentResolver().getPersistedUriPermissions()) {
                if (permission.isReadPermission() && permission.getUri().equals(tree)) {
                    return true;
                }
            }
        } catch (RuntimeException ignored) {
            // Fall through to not persisted.
        }
        return false;
    }

    private boolean collectMediaStore(JSONArray items) {
        boolean truncated = false;
        boolean accessed = false;
        RuntimeException failure = null;
        try {
            truncated |= collectMediaCollection(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "photo", items);
            accessed = true;
        } catch (RuntimeException error) {
            failure = error;
        }
        try {
            truncated |= collectMediaCollection(
                MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "video", items);
            accessed = true;
        } catch (RuntimeException error) {
            if (failure == null) failure = error;
        }
        if (!accessed && failure != null) throw failure;
        return truncated;
    }

    private boolean collectMediaCollection(Uri collection, String fallbackKind, JSONArray items) {
        String[] projection;
        if (Build.VERSION.SDK_INT >= 29) {
            projection = new String[] {
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.WIDTH,
                MediaStore.MediaColumns.HEIGHT,
                MediaStore.MediaColumns.RELATIVE_PATH
            };
        } else {
            projection = new String[] {
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.MIME_TYPE,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.SIZE,
                MediaStore.MediaColumns.WIDTH,
                MediaStore.MediaColumns.HEIGHT,
                MediaStore.MediaColumns.DATA
            };
        }
        boolean truncated = false;
        try (Cursor cursor = getContentResolver().query(
                collection,
                projection,
                null,
                null,
                MediaStore.MediaColumns.DATE_MODIFIED + " DESC")) {
            if (cursor == null) return false;
            int idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID);
            int nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME);
            int mimeCol = cursor.getColumnIndex(MediaStore.MediaColumns.MIME_TYPE);
            int dateCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED);
            int sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE);
            int widthCol = cursor.getColumnIndex(MediaStore.MediaColumns.WIDTH);
            int heightCol = cursor.getColumnIndex(MediaStore.MediaColumns.HEIGHT);
            int folderCol = cursor.getColumnIndex(
                Build.VERSION.SDK_INT >= 29
                    ? MediaStore.MediaColumns.RELATIVE_PATH
                    : MediaStore.MediaColumns.DATA);
            while (cursor.moveToNext()) {
                if (items.length() >= MAX_ITEMS) {
                    truncated = true;
                    break;
                }
                long id = idCol >= 0 ? cursor.getLong(idCol) : -1;
                if (id < 0) continue;
                String name = nameCol >= 0 ? cursor.getString(nameCol) : null;
                if (name == null || name.isEmpty()) name = "Untitled";
                String mime = resolveMime(mimeCol >= 0 ? cursor.getString(mimeCol) : null, name);
                String kind = mediaKind(mime);
                if (kind == null) {
                    if (!"image/svg+xml".equalsIgnoreCase(mime)) {
                        kind = fallbackKind;
                    } else {
                        continue;
                    }
                }
                String folder = folderCol >= 0 ? cursor.getString(folderCol) : null;
                String album = albumFromFolder(folder);
                tryAddItem(items, collection, id,
                    name, mime, kind, cursor, dateCol, sizeCol, widthCol, heightCol, album);
            }
        }
        return truncated;
    }

    private static void tryAddItem(
            JSONArray items,
            Uri baseUri,
            long id,
            String name,
            String mime,
            String kind,
            Cursor cursor,
            int dateCol,
            int sizeCol,
            int widthCol,
            int heightCol,
            String album) {
        try {
            long date = dateCol >= 0 ? cursor.getLong(dateCol) : 0;
            long size = sizeCol >= 0 ? cursor.getLong(sizeCol) : 0;
            int width = widthCol >= 0 ? cursor.getInt(widthCol) : 0;
            int height = heightCol >= 0 ? cursor.getInt(heightCol) : 0;
            items.put(mediaJson(
                ContentUris.withAppendedId(baseUri, id).toString(),
                name, mime, kind, date, size, width, height, album));
        } catch (JSONException ignored) {
            // Skip only the malformed item.
        }
    }

    private boolean collectTreeMedia(Uri tree, JSONArray items) {
        final int maxDirs = MAX_TREE_DIRECTORIES;
        String rootId;
        try {
            rootId = DocumentsContract.getTreeDocumentId(tree);
        } catch (IllegalArgumentException error) {
            return false;
        }
        String rootAlbum = albumFromFolder(rootId);
        ArrayDeque<String> pending = new ArrayDeque<>();
        Set<String> visited = new HashSet<>();
        pending.add(rootId);
        boolean truncated = false;
        String[] projection = {
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        };
        try {
            while (!pending.isEmpty() && visited.size() < maxDirs) {
                String parent = pending.removeFirst();
                if (!visited.add(parent)) continue;
                Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(tree, parent);
                try (Cursor cursor = getContentResolver().query(children, projection,
                        null, null, null)) {
                    if (cursor == null) continue;
                    int idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID);
                    int nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME);
                    int mimeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE);
                    int sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE);
                    int dateCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED);
                    while (cursor.moveToNext()) {
                        String docId = idCol >= 0 ? cursor.getString(idCol) : null;
                        if (docId == null) continue;
                        String mime = mimeCol >= 0 ? cursor.getString(mimeCol) : null;
                        if (DocumentsContract.Document.MIME_TYPE_DIR.equals(mime)) {
                            if (pending.size() + visited.size() < maxDirs) {
                                pending.addLast(docId);
                            } else {
                                truncated = true;
                            }
                            continue;
                        }
                        if (items.length() >= MAX_ITEMS) {
                            truncated = true;
                            break;
                        }
                        String name = nameCol >= 0 ? cursor.getString(nameCol) : null;
                        if (name == null || name.isEmpty()) name = "Untitled";
                        mime = resolveMime(mime, name);
                        String kind = mediaKind(mime);
                        if (kind == null) continue;
                        long dateMs = dateCol >= 0 ? cursor.getLong(dateCol) : 0;
                        long size = sizeCol >= 0 ? cursor.getLong(sizeCol) : 0;
                        try {
                            items.put(mediaJson(
                                DocumentsContract.buildDocumentUriUsingTree(tree, docId).toString(),
                                name, mime, kind, dateMs / 1000L, size, 0, 0, rootAlbum));
                        } catch (JSONException ignored) {
                            // Skip only the malformed item.
                        }
                    }
                }
            }
        } catch (SecurityException | IllegalArgumentException error) {
            throw error;
        }
        return truncated;
    }

    private static JSONObject mediaJson(
            String uri,
            String name,
            String mime,
            String kind,
            long date,
            long size,
            int width,
            int height,
            String album) throws JSONException {
        JSONObject item = new JSONObject();
        item.put("uri", uri);
        item.put("name", name);
        item.put("mime", mime);
        item.put("kind", kind);
        item.put("date", date);
        item.put("size", size);
        item.put("width", width);
        item.put("height", height);
        item.put("album", album == null || album.isEmpty() ? "Other" : album);
        return item;
    }

    private static String resolveMime(String mime, String name) {
        if (mime != null && !mime.isEmpty()) return mime;
        if (name == null) return "";
        int dot = name.lastIndexOf('.');
        if (dot < 0 || dot == name.length() - 1) return "";
        String extension = name.substring(dot + 1).toLowerCase(Locale.US);
        String guessed = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension);
        return guessed != null ? guessed : "";
    }

    private static String mediaKind(String mime) {
        if (mime == null) return null;
        String normalized = mime.trim().toLowerCase(Locale.US);
        if (normalized.equals("image/gif")) return "gif";
        if (normalized.startsWith("video/")) return "video";
        if (normalized.startsWith("image/") && !normalized.equals("image/svg+xml")) return "photo";
        return null;
    }

    private static String albumFromFolder(String folder) {
        if (folder == null) return "Other";
        String value = folder.replace('\\', '/');
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        int slash = value.lastIndexOf('/');
        String name = slash >= 0 ? value.substring(slash + 1) : value;
        int colon = name.lastIndexOf(':');
        if (colon >= 0) name = name.substring(colon + 1);
        return name.isEmpty() ? "Other" : name;
    }

    // ---- Bitmap decoding -----------------------------------------------------

    private byte[] encodeBitmap(Uri uri, int size, int quality) {
        return compress(scaleDownBitmap(decodeBitmap(uri, size), size), quality);
    }

    /**
     * Preview frames should keep full image detail instead of the provider's small
     * cached thumbnail. Videos still use a decoded frame (or a provider thumbnail).
     */
    private byte[] encodePreviewBitmap(Uri uri) {
        final int size = 1280;
        String mime = null;
        try {
            mime = getContentResolver().getType(uri);
        } catch (RuntimeException ignored) {
            // Fall back to probing the content below.
        }
        Bitmap bitmap;
        if (mime != null && mime.startsWith("video/")) {
            bitmap = decodeVideoFrame(uri, size);
            if (bitmap == null) bitmap = loadProviderThumbnail(uri, size);
        } else {
            bitmap = decodeImage(uri, size);
            if (bitmap == null) bitmap = loadProviderThumbnail(uri, size);
        }
        return compress(scaleDownBitmap(bitmap, size), 88);
    }

    private static Bitmap scaleDownBitmap(Bitmap bitmap, int size) {
        return bitmap == null ? null : scaleDown(bitmap, size);
    }

    private static byte[] compress(Bitmap bitmap, int quality) {
        if (bitmap == null) return null;
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        boolean ok = bitmap.compress(Bitmap.CompressFormat.JPEG, quality, output);
        bitmap.recycle();
        return ok ? output.toByteArray() : null;
    }

    private Bitmap loadProviderThumbnail(Uri uri, int size) {
        if (Build.VERSION.SDK_INT < 29) return null;
        try {
            return getContentResolver().loadThumbnail(uri, new Size(size, size), null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private Bitmap decodeBitmap(Uri uri, int size) {
        String mime = null;
        try {
            mime = getContentResolver().getType(uri);
        } catch (RuntimeException ignored) {
            // Fall back to probing the content below.
        }
        Bitmap providerThumbnail = loadProviderThumbnail(uri, size);
        if (providerThumbnail != null) return scaleDown(providerThumbnail, size);
        if (mime != null && mime.startsWith("video/")) {
            return decodeVideoFrame(uri, size);
        }
        return decodeImage(uri, size);
    }

    private Bitmap decodeVideoFrame(Uri uri, int size) {
        MediaMetadataRetriever retriever = new MediaMetadataRetriever();
        try {
            retriever.setDataSource(this, uri);
            Bitmap frame = null;
            if (Build.VERSION.SDK_INT >= 27) {
                frame = retriever.getScaledFrameAtTime(
                    -1, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, size, size);
            }
            if (frame == null) frame = retriever.getFrameAtTime(-1);
            return frame == null ? null : scaleDown(frame, size);
        } catch (Throwable ignored) {
            return null;
        } finally {
            try {
                retriever.release();
            } catch (Throwable ignored) {
                // Nothing else to release.
            }
        }
    }

    private Bitmap decodeImage(Uri uri, int size) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            if (input == null) return null;
            BitmapFactory.decodeStream(input, null, bounds);
        } catch (Throwable ignored) {
            return null;
        }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        int sample = 1;
        int maxDimension = Math.max(bounds.outWidth, bounds.outHeight);
        while (sample < 16 && maxDimension / (sample * 2) >= size) {
            sample *= 2;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        options.inPreferredConfig = Bitmap.Config.RGB_565;
        Bitmap decoded;
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            if (input == null) return null;
            decoded = BitmapFactory.decodeStream(input, null, options);
        } catch (Throwable ignored) {
            return null;
        }
        return decoded == null ? null : scaleDown(decoded, size);
    }

    private static Bitmap scaleDown(Bitmap source, int maxSize) {
        int width = source.getWidth();
        int height = source.getHeight();
        int maxDimension = Math.max(width, height);
        if (maxDimension <= maxSize || maxDimension <= 0) return source;
        float scale = (float) maxSize / (float) maxDimension;
        int targetWidth = Math.max(1, Math.round(width * scale));
        int targetHeight = Math.max(1, Math.round(height * scale));
        try {
            Bitmap scaled = Bitmap.createScaledBitmap(source, targetWidth, targetHeight, true);
            if (scaled != source) source.recycle();
            return scaled;
        } catch (Throwable ignored) {
            return source;
        }
    }
}
