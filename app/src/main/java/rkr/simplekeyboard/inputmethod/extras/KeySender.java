package rkr.simplekeyboard.inputmethod.extras;

import android.inputmethodservice.InputMethodService;
import android.os.SystemClock;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.inputmethod.InputConnection;

/**
 * Sends real key presses (arrows, Esc, F-keys, Ctrl+C...) to the app, like a hardware keyboard.
 * Modifiers are sent both as their own key presses and as meta state, because remote desktop
 * apps differ in which of the two they read.
 */
final class KeySender {
    static final int SHIFT = KeyEvent.META_SHIFT_ON | KeyEvent.META_SHIFT_LEFT_ON;
    static final int CTRL = KeyEvent.META_CTRL_ON | KeyEvent.META_CTRL_LEFT_ON;
    static final int ALT = KeyEvent.META_ALT_ON | KeyEvent.META_ALT_LEFT_ON;

    private final InputMethodService mIme;
    private final KeyCharacterMap mKeyMap = KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD);

    KeySender(final InputMethodService ime) {
        mIme = ime;
    }

    void key(final int keyCode, final int meta) {
        final InputConnection ic = mIme.getCurrentInputConnection();
        if (ic == null) return;
        if ((meta & CTRL) != 0) send(ic, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_CTRL_LEFT, meta);
        if ((meta & ALT) != 0) send(ic, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ALT_LEFT, meta);
        if ((meta & SHIFT) != 0) send(ic, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_SHIFT_LEFT, meta);
        send(ic, KeyEvent.ACTION_DOWN, keyCode, meta);
        send(ic, KeyEvent.ACTION_UP, keyCode, meta);
        if ((meta & SHIFT) != 0) send(ic, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_SHIFT_LEFT, 0);
        if ((meta & ALT) != 0) send(ic, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ALT_LEFT, 0);
        if ((meta & CTRL) != 0) send(ic, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_CTRL_LEFT, 0);
    }

    /** Sends a typed character as a key press with {@code meta}; false if no key makes it. */
    boolean character(final int codePoint, final int meta) {
        if (Character.charCount(codePoint) != 1) return false;
        final KeyEvent[] events = mKeyMap.getEvents(new char[] {(char) codePoint});
        if (events == null) return false;
        for (final KeyEvent e : events) {
            if (e.getAction() == KeyEvent.ACTION_DOWN && !KeyEvent.isModifierKey(e.getKeyCode())) {
                key(e.getKeyCode(), meta | (e.getMetaState() & SHIFT));
                return true;
            }
        }
        return false;
    }

    /** Select all, copy, cut, paste in normal text fields. */
    void editorAction(final int id) {
        final InputConnection ic = mIme.getCurrentInputConnection();
        if (ic != null) ic.performContextMenuAction(id);
    }

    private static void send(final InputConnection ic, final int action, final int code, final int meta) {
        final long now = SystemClock.uptimeMillis();
        ic.sendKeyEvent(new KeyEvent(now, now, action, code, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD,
                0, KeyEvent.FLAG_SOFT_KEYBOARD | KeyEvent.FLAG_KEEP_TOUCH_MODE));
    }
}
