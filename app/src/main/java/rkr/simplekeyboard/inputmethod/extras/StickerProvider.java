package rkr.simplekeyboard.inputmethod.extras;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

/**
 * Serves sticker files read-only as content://<package>.stickers/<pack>/<file>, so the keyboard
 * can hand them to apps with InputConnection.commitContent(). Not exported: an app only gets a
 * temporary grant for the single sticker the user tapped.
 */
public final class StickerProvider extends ContentProvider {
    static Uri uriFor(final File sticker, final String packageName) {
        return new Uri.Builder().scheme("content").authority(packageName + ".stickers")
                .appendPath(sticker.getParentFile().getName()).appendPath(sticker.getName()).build();
    }

    private File fileFor(final Uri uri) throws FileNotFoundException {
        final List<String> path = uri.getPathSegments();
        if (path.size() != 2 || !path.get(0).matches("[su]-[A-Za-z0-9_-]+")
                || !path.get(1).matches("[0-9]+\\.[a-z]+")) {
            throw new FileNotFoundException(uri.toString());
        }
        return new File(new File(StickerPacks.root(getContext()), path.get(0)), path.get(1));
    }

    @Override
    public ParcelFileDescriptor openFile(final Uri uri, final String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new FileNotFoundException("read only");
        return ParcelFileDescriptor.open(fileFor(uri), ParcelFileDescriptor.MODE_READ_ONLY);
    }

    @Override
    public String getType(final Uri uri) {
        return StickerPacks.mimeType(uri.getLastPathSegment());
    }

    @Override public boolean onCreate() { return true; }
    /** Some apps ask for name and size before reading. */
    @Override
    public Cursor query(final Uri uri, final String[] projection, final String selection,
            final String[] args, final String order) {
        final File file;
        try {
            file = fileFor(uri);
        } catch (FileNotFoundException e) {
            return null;
        }
        final MatrixCursor cursor = new MatrixCursor(
                new String[] {OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        cursor.addRow(new Object[] {file.getName(), file.length()});
        return cursor;
    }

    @Override public Uri insert(Uri u, ContentValues v) { return null; }
    @Override public int delete(Uri u, String s, String[] a) { return 0; }
    @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
