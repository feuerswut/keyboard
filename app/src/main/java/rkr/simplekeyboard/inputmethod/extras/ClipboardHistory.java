package rkr.simplekeyboard.inputmethod.extras;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;

import java.util.ArrayList;
import java.util.List;

/**
 * Remembers the last copied texts while the keyboard runs. Kept in memory only, never written
 * to disk, and gone when the keyboard process ends. Only records while enabled in settings.
 */
final class ClipboardHistory implements ClipboardManager.OnPrimaryClipChangedListener {
    private static final int MAX_ITEMS = 20;
    private static final int MAX_LENGTH = 5000;

    private final ClipboardManager mClipboard;
    private final List<String> mItems = new ArrayList<>();
    private boolean mListening;
    private boolean mPaused; // while a private (incognito) or password field is focused

    ClipboardHistory(final Context context) {
        mClipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
    }

    void setEnabled(final boolean enabled) {
        if (enabled == mListening || mClipboard == null) return;
        mListening = enabled;
        if (enabled) {
            mClipboard.addPrimaryClipChangedListener(this);
        } else {
            mClipboard.removePrimaryClipChangedListener(this);
            mItems.clear();
        }
    }

    void setPaused(final boolean paused) {
        mPaused = paused;
    }

    @Override
    public void onPrimaryClipChanged() {
        if (mPaused) return;
        final ClipData clip = mClipboard.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) return;
        // Respect apps (password managers) that mark copied text as sensitive (Android 13+).
        if (clip.getDescription().getExtras() != null && clip.getDescription().getExtras()
                .getBoolean("android.content.extra.IS_SENSITIVE")) return;
        final CharSequence text = clip.getItemAt(0).getText();
        if (text == null || text.length() == 0 || text.length() > MAX_LENGTH) return;
        final String item = text.toString();
        mItems.remove(item);
        mItems.add(0, item);
        if (mItems.size() > MAX_ITEMS) mItems.remove(MAX_ITEMS);
    }

    List<String> items() {
        return mItems;
    }

    void clear() {
        mItems.clear();
    }
}
