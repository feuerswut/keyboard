package rkr.simplekeyboard.inputmethod.extras;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.widget.Toast;

import java.io.InputStream;

import rkr.simplekeyboard.inputmethod.R;

/**
 * Imports a sticker pack zip. Reached by "open with" / "share" from a file manager or browser,
 * or from settings (which passes EXTRA_PICK to open the system file picker). Needs no permission:
 * the zip is read through the content URI the user handed over. Disabled while stickers are off.
 */
public final class StickerImportActivity extends Activity {
    static final String EXTRA_PICK = "pick";
    private static final int REQUEST_PICK = 1;

    @Override
    protected void onCreate(final Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (savedInstanceState != null) return; // picker or dialog already running
        final Intent intent = getIntent();
        if (intent.getBooleanExtra(EXTRA_PICK, false)) {
            final Intent pick = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            startActivityForResult(pick, REQUEST_PICK);
        } else if (Intent.ACTION_SEND.equals(intent.getAction())) {
            start(intent.getParcelableExtra(Intent.EXTRA_STREAM));
        } else {
            start(intent.getData());
        }
    }

    @Override
    protected void onActivityResult(final int request, final int result, final Intent data) {
        start(result == RESULT_OK && data != null ? data.getData() : null);
    }

    private void start(final Uri uri) {
        if (uri == null) {
            finish();
            return;
        }
        new Thread(() -> {
            StickerPacks.Pack pack = null;
            String error = null;
            try (InputStream in = getContentResolver().openInputStream(uri)) {
                pack = StickerPacks.read(this, in, displayName(uri));
            } catch (Exception e) {
                error = e.getMessage();
            }
            final StickerPacks.Pack result = pack;
            final String message = error;
            runOnUiThread(() -> confirm(result, message));
        }).start();
    }

    private void confirm(final StickerPacks.Pack pack, final String error) {
        if (isFinishing()) {
            if (pack != null) StickerPacks.delete(pack.mDir);
            return;
        }
        final AlertDialog.Builder dialog = new AlertDialog.Builder(this,
                android.R.style.Theme_DeviceDefault_Dialog_Alert);
        if (pack == null) {
            dialog.setTitle(R.string.sticker_import_failed).setMessage(error)
                    .setPositiveButton(android.R.string.ok, null)
                    .setOnDismissListener(d -> finish()).show();
            return;
        }
        final String count = getResources().getQuantityString(R.plurals.sticker_count,
                pack.mStickers.size(), pack.mStickers.size());
        final String trust = pack.mSigner != null
                ? getString(R.string.sticker_signed_by, pack.mSigner)
                : getString(R.string.sticker_unsigned_warning);
        final boolean[] imported = {false};
        dialog.setTitle(pack.mName).setMessage(count + "\n\n" + trust)
                .setPositiveButton(R.string.sticker_import, (d, w) -> {
                    imported[0] = StickerPacks.install(this, pack);
                    Toast.makeText(this, imported[0] ? R.string.sticker_imported
                            : R.string.sticker_import_failed, Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton(android.R.string.cancel, null)
                .setOnDismissListener(d -> {
                    if (!imported[0]) StickerPacks.delete(pack.mDir);
                    finish();
                });
        if (pack.mSigner == null) dialog.setIcon(android.R.drawable.ic_dialog_alert);
        dialog.show();
    }

    /** File name without extension, used as pack name when the zip does not carry one. */
    private String displayName(final Uri uri) {
        String name = null;
        try (Cursor c = getContentResolver().query(uri,
                new String[] {OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (c != null && c.moveToFirst()) name = c.getString(0);
        } catch (Exception e) {
            // fall through to the URI's last segment
        }
        if (name == null) name = uri.getLastPathSegment();
        if (name == null) return "Stickers";
        final int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }
}
