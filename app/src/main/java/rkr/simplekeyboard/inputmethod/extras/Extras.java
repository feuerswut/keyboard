package rkr.simplekeyboard.inputmethod.extras;

import android.annotation.SuppressLint;
import android.content.ClipDescription;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.LruCache;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputContentInfo;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.InputMethodSubtype;
import android.widget.AbsListView;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import rkr.simplekeyboard.inputmethod.R;
import rkr.simplekeyboard.inputmethod.compat.PreferenceManagerCompat;
import rkr.simplekeyboard.inputmethod.latin.LatinIME;
import rkr.simplekeyboard.inputmethod.latin.common.Constants;
import rkr.simplekeyboard.inputmethod.latin.settings.Settings;
import rkr.simplekeyboard.inputmethod.latin.utils.InputTypeUtils;
import rkr.simplekeyboard.inputmethod.latin.utils.ResourceUtils;

/**
 * The toolbar above the keyboard and the panels that cover the keys: emoji (with search and
 * skin tones), text editing, clipboard history, stickers and quick settings. LatinIME calls in
 * at a few points; everything else is here.
 */
public final class Extras {
    public static final String PREF_TOOLBAR = "pref_extras_toolbar";
    public static final String PREF_SUGGEST = "pref_emoji_suggestions";
    public static final String PREF_COMPUTER = "pref_computer_keys";
    public static final String PREF_ONE_HANDED = "pref_one_handed"; // off, left, right
    public static final String PREF_CLIPBOARD = "pref_clipboard_history";
    public static final String PREF_STICKERS = "pref_stickers";
    private static final String PREF_RECENT = "pref_emoji_recent";
    private static final int MAX_RECENT = 32;

    private enum Mode { KEYBOARD, SEARCH, EMOJI, EDIT, CLIPBOARD, STICKERS, QUICK }

    private final LatinIME mIme;
    private final SharedPreferences mPrefs;
    private final ClipboardHistory mClipboard;
    private final KeySender mSender;
    private final ExecutorService mWorker = Executors.newSingleThreadExecutor();
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> mThumbs = new LruCache<>(40);
    private EmojiData mEmoji; // loaded on first use

    private View mFrame, mKeys;
    private LinearLayout mBar, mSuggest;
    private View mTools;
    private FrameLayout mPanel;
    private TextView mCtrlKey, mAltKey;
    private Mode mMode = Mode.KEYBOARD;
    private boolean mPassword, mIncognito, mSelecting;
    private int mMeta; // Ctrl/Alt waiting for the next key
    private final StringBuilder mQuery = new StringBuilder();
    private int mBackground, mForeground;

    public Extras(final LatinIME ime) {
        mIme = ime;
        mPrefs = PreferenceManagerCompat.getDeviceSharedPreferences(ime);
        mClipboard = new ClipboardHistory(ime);
        mClipboard.setEnabled(mPrefs.getBoolean(PREF_CLIPBOARD, false));
        mSender = new KeySender(ime);
    }

    /** Width for the keyboard layout: narrower in one-handed mode. */
    public static int keyboardWidth(final Context context, final int maxWidth) {
        final String side = PreferenceManagerCompat.getDeviceSharedPreferences(context)
                .getString(PREF_ONE_HANDED, "off");
        return "off".equals(side) ? maxWidth : maxWidth * 4 / 5;
    }

    /** Called with every new input view (they are recreated on theme changes). */
    public void attach(final View inputView) {
        mFrame = inputView.findViewById(R.id.keyboard_frame);
        mBar = inputView.findViewById(R.id.extras_bar);
        mPanel = inputView.findViewById(R.id.extras_panel);
        mKeys = inputView.findViewById(R.id.keyboard_view);
        applyOneHanded();
        if (mEmoji == null && mPrefs.getBoolean(PREF_SUGGEST, true)) {
            mWorker.execute(() -> {
                final EmojiData data = new EmojiData(mIme);
                mMain.post(() -> { if (mEmoji == null) mEmoji = data; });
            });
        }
        show(Mode.KEYBOARD);
    }

    public void onStartInputView(final EditorInfo editorInfo) {
        mPassword = editorInfo != null && InputTypeUtils.isPasswordInputType(editorInfo.inputType);
        // Fields that ask for no learning (private browser tabs): remember nothing from them.
        mIncognito = editorInfo != null
                && (editorInfo.imeOptions & EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING) != 0;
        mClipboard.setEnabled(mPrefs.getBoolean(PREF_CLIPBOARD, false));
        mClipboard.setPaused(mIncognito || mPassword);
        mMeta = 0;
        mSelecting = false;
        applyOneHanded(); // may have been changed in the settings screen
        show(Mode.KEYBOARD);
    }

    public void onFinishInputView() {
        if (mMode != Mode.KEYBOARD) show(Mode.KEYBOARD);
    }

    public void onDestroy() {
        mClipboard.setEnabled(false);
        mWorker.shutdownNow();
    }

    /**
     * Typed keys go into the emoji search while it is open, and become Ctrl/Alt shortcuts while
     * one of those is pressed on the toolbar. Returns true if consumed.
     */
    public boolean onCodeInput(final int code) {
        if (mMode == Mode.KEYBOARD && mMeta != 0) {
            if (code == Constants.CODE_DELETE) {
                mSender.key(KeyEvent.KEYCODE_DEL, mMeta);
            } else if (code == Constants.CODE_ENTER) {
                mSender.key(KeyEvent.KEYCODE_ENTER, mMeta);
            } else if (code <= 0 || !mSender.character(code, mMeta)) {
                return false; // shift, symbols etc. still work; the modifier waits
            }
            setMeta(0);
            return true;
        }
        if (mMode != Mode.SEARCH) return false;
        if (code == Constants.CODE_DELETE) {
            if (mQuery.length() > 0) mQuery.setLength(mQuery.offsetByCodePoints(mQuery.length(), -1));
        } else if (code == Constants.CODE_ENTER) {
            show(Mode.EMOJI);
            return true;
        } else if (code > 0) {
            mQuery.appendCodePoint(code);
        } else {
            return false;
        }
        show(Mode.SEARCH);
        return true;
    }

    public boolean onTextInput(final String text) {
        if (mMode != Mode.SEARCH) return false;
        mQuery.append(text);
        show(Mode.SEARCH);
        return true;
    }

    /** After each edit or cursor move: suggest emoji for the word before the cursor. */
    public void onSelectionUpdate() {
        if (mMode != Mode.KEYBOARD || mSuggest == null) return;
        mSuggest.removeAllViews();
        if (mTools != null) {
            mSuggest.setVisibility(View.GONE);
            mTools.setVisibility(View.VISIBLE);
        }
        if (mEmoji == null || !mPrefs.getBoolean(PREF_SUGGEST, true)) return;
        final InputConnection ic = mIme.getCurrentInputConnection();
        final CharSequence before = ic == null ? null : ic.getTextBeforeCursor(32, 0);
        if (before == null) return;
        int start = before.length();
        while (start > 0 && Character.isLetter(before.charAt(start - 1))) start--;
        if (before.length() - start < 3) return;
        for (final String e : mEmoji.exact(before.subSequence(start, before.length()).toString(), 3)) {
            final TextView b = button(e, v -> commitEmoji(e));
            if (mTools != null) b.setLayoutParams(new LinearLayout.LayoutParams(0, dp(44), 1));
            mSuggest.addView(b);
        }
        if (mTools != null) {
            final boolean typing = mSuggest.getChildCount() > 0;
            mSuggest.setVisibility(typing ? View.VISIBLE : View.GONE);
            mTools.setVisibility(typing ? View.GONE : View.VISIBLE);
        }
    }

    // ---- views ----

    private void show(final Mode mode) {
        if (mBar == null) return;
        if (mode != Mode.SEARCH) mQuery.setLength(0);
        mMode = mode;
        final Context c = mBar.getContext();
        mBackground = Settings.readKeyboardColor(mPrefs, mIme);
        mForeground = ResourceUtils.isBrightColor(mBackground) ? 0xFF202124 : 0xFFE8EAED;
        mBar.removeAllViews();
        mBar.setBackgroundColor(mBackground);
        mPanel.removeAllViews();
        mPanel.setBackgroundColor(mBackground);
        mPanel.setVisibility(mode == Mode.KEYBOARD || mode == Mode.SEARCH ? View.GONE : View.VISIBLE);
        final boolean barOn = mPrefs.getBoolean(PREF_TOOLBAR, true) && !mPassword;
        mBar.setVisibility(barOn || mode != Mode.KEYBOARD ? View.VISIBLE : View.GONE);
        mSuggest = null;
        mTools = null;
        mCtrlKey = mAltKey = null;

        switch (mode) {
            case KEYBOARD:
                // Like Gboard: icons spread over the width; emoji suggestions replace them while
                // typing. With computer keys the row scrolls and suggestions sit in front of it.
                final boolean computer = mPrefs.getBoolean(PREF_COMPUTER, false);
                if (mIncognito) {
                    final ImageView hat = icon(R.drawable.extras_incognito, null);
                    hat.setAlpha(0.6f);
                    mBar.addView(hat);
                }
                mSuggest = new LinearLayout(c);
                mBar.addView(mSuggest, new LinearLayout.LayoutParams(
                        computer ? ViewGroup.LayoutParams.WRAP_CONTENT : 0, dp(44), computer ? 0 : 1));
                final LinearLayout tools = computer ? scrollRow() : new LinearLayout(c);
                if (!computer) mBar.addView(tools, new LinearLayout.LayoutParams(0, dp(44), 1));
                mTools = computer ? null : tools;
                tool(tools, R.drawable.extras_emoji, v -> show(Mode.EMOJI), computer);
                tool(tools, R.drawable.extras_search, v -> show(Mode.SEARCH), computer);
                tool(tools, R.drawable.extras_edit, v -> show(Mode.EDIT), computer);
                if (mPrefs.getBoolean(PREF_CLIPBOARD, false)) {
                    tool(tools, R.drawable.extras_clipboard, v -> show(Mode.CLIPBOARD), computer);
                }
                if (stickersAvailable()) tool(tools, R.drawable.extras_sticker, v -> show(Mode.STICKERS), computer);
                if (voiceInput() != null) tool(tools, R.drawable.extras_mic, v -> switchToVoice(), computer);
                tool(tools, R.drawable.extras_settings, v -> show(Mode.QUICK), computer);
                if (computer) addComputerKeys(tools);
                onSelectionUpdate();
                break;
            case SEARCH:
                mBar.addView(icon(R.drawable.extras_keyboard, v -> show(Mode.KEYBOARD)));
                final TextView query = label(mQuery.length() > 0 ? mQuery + "|"
                        : c.getString(R.string.emoji_search_hint));
                query.setAlpha(mQuery.length() > 0 ? 1f : 0.6f);
                mBar.addView(query);
                final List<String> found = mQuery.length() > 0
                        ? emoji().search(mQuery.toString(), 60) : recent();
                final LinearLayout results = scrollRow();
                for (final String e : found) results.addView(button(e, v -> commitEmoji(e)));
                break;
            case EMOJI:
                mBar.addView(icon(R.drawable.extras_keyboard, v -> show(Mode.KEYBOARD)));
                mBar.addView(icon(R.drawable.extras_search, v -> show(Mode.SEARCH)));
                final LinearLayout tabs = scrollRow();
                tabs.addView(button("🕘", v -> showEmoji(recent())));
                for (final EmojiData.Group g : emoji().mGroups) {
                    if (g.mEmoji.isEmpty()) continue;
                    tabs.addView(button(g.mEmoji.get(0), v -> showEmoji(g.mEmoji)));
                }
                addDelete();
                final List<String> recent = recent();
                showEmoji(recent.isEmpty() ? emoji().mGroups.get(0).mEmoji : recent);
                break;
            case EDIT:
                mBar.addView(icon(R.drawable.extras_keyboard, v -> show(Mode.KEYBOARD)));
                mBar.addView(label(""), new LinearLayout.LayoutParams(0, dp(44), 1));
                addDelete();
                showEdit();
                break;
            case CLIPBOARD:
                mBar.addView(icon(R.drawable.extras_keyboard, v -> show(Mode.KEYBOARD)));
                mBar.addView(label(""), new LinearLayout.LayoutParams(0, dp(44), 1));
                addButton(c.getString(R.string.clipboard_clear), v -> {
                    mClipboard.clear();
                    show(Mode.CLIPBOARD);
                });
                showClipboard();
                break;
            case STICKERS:
                mBar.addView(icon(R.drawable.extras_keyboard, v -> show(Mode.KEYBOARD)));
                final LinearLayout packs = scrollRow();
                final List<StickerPacks.Pack> all = StickerPacks.list(mIme);
                for (final StickerPacks.Pack p : all) {
                    packs.addView(button((p.mSigner == null ? "⚠ " : "") + p.mName, v -> showStickers(p)));
                }
                if (all.isEmpty()) {
                    showMessage(c.getString(R.string.sticker_none));
                } else {
                    showStickers(all.get(0));
                }
                break;
            case QUICK:
                mBar.addView(icon(R.drawable.extras_keyboard, v -> show(Mode.KEYBOARD)));
                mBar.addView(label(c.getString(R.string.quick_settings)));
                showQuickSettings();
                break;
        }
    }

    /** Esc, Tab, Ctrl, Alt, arrows, Home/End, PgUp/PgDn, Del, F1-F12 for remote desktop and terminals. */
    private void addComputerKeys(final LinearLayout row) {
        row.addView(key("Esc", KeyEvent.KEYCODE_ESCAPE, false));
        row.addView(key("Tab", KeyEvent.KEYCODE_TAB, false));
        mCtrlKey = button("Ctrl", v -> setMeta(mMeta ^ KeySender.CTRL));
        mAltKey = button("Alt", v -> setMeta(mMeta ^ KeySender.ALT));
        row.addView(mCtrlKey);
        row.addView(mAltKey);
        row.addView(key("←", KeyEvent.KEYCODE_DPAD_LEFT, true));
        row.addView(key("↑", KeyEvent.KEYCODE_DPAD_UP, true));
        row.addView(key("↓", KeyEvent.KEYCODE_DPAD_DOWN, true));
        row.addView(key("→", KeyEvent.KEYCODE_DPAD_RIGHT, true));
        row.addView(key("Home", KeyEvent.KEYCODE_MOVE_HOME, false));
        row.addView(key("End", KeyEvent.KEYCODE_MOVE_END, false));
        row.addView(key("PgUp", KeyEvent.KEYCODE_PAGE_UP, true));
        row.addView(key("PgDn", KeyEvent.KEYCODE_PAGE_DOWN, true));
        row.addView(key("Del", KeyEvent.KEYCODE_FORWARD_DEL, true));
        for (int i = 0; i < 12; i++) row.addView(key("F" + (i + 1), KeyEvent.KEYCODE_F1 + i, false));
        setMeta(mMeta);
    }

    /** A computer key: sends {@code keyCode} with the waiting Ctrl/Alt, then releases them. */
    private TextView key(final String label, final int keyCode, final boolean repeat) {
        final TextView t = button(label, null);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        final Runnable press = () -> {
            mSender.key(keyCode, mMeta);
            if (!repeat) setMeta(0);
        };
        if (repeat) {
            repeatWhileHeld(t, press);
        } else {
            t.setOnClickListener(v -> press.run());
        }
        return t;
    }

    private void setMeta(final int meta) {
        mMeta = meta;
        if (mCtrlKey != null) setActive(mCtrlKey, (meta & KeySender.CTRL) != 0);
        if (mAltKey != null) setActive(mAltKey, (meta & KeySender.ALT) != 0);
    }

    private void showEmoji(final List<String> list) {
        final GridView grid = grid(dp(46));
        grid.setAdapter(new Adapter<String>(list) {
            @Override
            View bind(final String e, final View old) {
                final TextView t = old instanceof TextView ? (TextView) old : cell();
                t.setText(e);
                return t;
            }
        });
        grid.setOnItemClickListener((p, v, i, id) -> commitEmoji(list.get(i)));
        grid.setOnItemLongClickListener((p, v, i, id) -> {
            final String[] tones = emoji().mTones.get(list.get(i));
            if (tones == null) return false;
            final List<String> choices = new ArrayList<>();
            choices.add(list.get(i));
            choices.addAll(Arrays.asList(tones));
            showEmoji(choices);
            return true;
        });
        setPanel(grid);
    }

    /** Arrows with "Select" in the middle, start/end of text, select all, copy, cut, paste. */
    private void showEdit() {
        final Context c = mPanel.getContext();
        final LinearLayout grid = new LinearLayout(c);
        grid.setOrientation(LinearLayout.VERTICAL);
        final TextView select = editKey(c.getString(R.string.edit_select), null);
        select.setOnClickListener(v -> {
            mSelecting = !mSelecting;
            setActive(select, mSelecting);
        });
        setActive(select, mSelecting);
        editRow(grid,
                editKey("⇱ " + c.getString(R.string.edit_start), () -> move(KeyEvent.KEYCODE_MOVE_HOME, KeySender.CTRL)),
                repeating(editKey("↑", null), () -> move(KeyEvent.KEYCODE_DPAD_UP, 0)),
                editKey(c.getString(R.string.edit_end) + " ⇲", () -> move(KeyEvent.KEYCODE_MOVE_END, KeySender.CTRL)),
                editKey(c.getString(R.string.edit_select_all), () -> {
                    mSender.editorAction(android.R.id.selectAll);
                    mSelecting = true;
                    setActive(select, true);
                }));
        editRow(grid,
                repeating(editKey("←", null), () -> move(KeyEvent.KEYCODE_DPAD_LEFT, 0)),
                select,
                repeating(editKey("→", null), () -> move(KeyEvent.KEYCODE_DPAD_RIGHT, 0)),
                editKey(c.getString(R.string.edit_copy), () -> clipboardAction(android.R.id.copy, select)));
        editRow(grid,
                editKey(c.getString(R.string.edit_cut), () -> clipboardAction(android.R.id.cut, select)),
                repeating(editKey("↓", null), () -> move(KeyEvent.KEYCODE_DPAD_DOWN, 0)),
                editKey(c.getString(R.string.edit_paste), () -> mSender.editorAction(android.R.id.paste)),
                editKey("⇥ Tab", () -> mSender.key(KeyEvent.KEYCODE_TAB, 0)));
        setPanel(grid);
    }

    private void move(final int keyCode, final int meta) {
        mSender.key(keyCode, meta | (mSelecting ? KeySender.SHIFT : 0));
    }

    private void clipboardAction(final int id, final TextView select) {
        mSender.editorAction(id);
        mSelecting = false;
        setActive(select, false);
    }

    private TextView editKey(final String label, final Runnable click) {
        final TextView t = button(label, click == null ? null : v -> click.run());
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        return t;
    }

    private TextView repeating(final TextView view, final Runnable action) {
        repeatWhileHeld(view, action);
        return view;
    }

    private void editRow(final LinearLayout grid, final TextView... keys) {
        final LinearLayout row = new LinearLayout(grid.getContext());
        for (final TextView k : keys) {
            row.addView(k, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
        }
        grid.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
    }

    /** Feature switches right in the keyboard; "All settings" opens the app's settings. */
    private void showQuickSettings() {
        final Context c = mPanel.getContext();
        final List<String> labels = new ArrayList<>();
        final List<Runnable> actions = new ArrayList<>();
        final List<Boolean> states = new ArrayList<>();
        toggle(labels, actions, states, c.getString(R.string.pref_emoji_suggestions), PREF_SUGGEST, true, false);
        toggle(labels, actions, states, c.getString(R.string.pref_computer_keys), PREF_COMPUTER, false, false);
        toggle(labels, actions, states, c.getString(R.string.pref_clipboard_history), PREF_CLIPBOARD, false, false);
        if (Build.VERSION.SDK_INT >= 25) {
            toggle(labels, actions, states, c.getString(R.string.pref_stickers), PREF_STICKERS, false, false);
        }
        toggle(labels, actions, states, c.getString(R.string.quick_number_row), Settings.PREF_SHOW_NUMBER_ROW,
                Settings.readShowNumberRow(mPrefs), true);
        toggle(labels, actions, states, c.getString(R.string.quick_vibration), Settings.PREF_VIBRATE_ON,
                Settings.readVibrationEnabled(mPrefs, c.getResources()), true);
        toggle(labels, actions, states, c.getString(R.string.quick_sound), Settings.PREF_SOUND_ON,
                Settings.readKeypressSoundEnabled(mPrefs, c.getResources()), true);
        final String side = mPrefs.getString(PREF_ONE_HANDED, "off");
        final String[] sides = c.getResources().getStringArray(R.array.one_handed_names);
        final int sideIndex = Math.max(0, Arrays.asList("off", "left", "right").indexOf(side));
        labels.add(c.getString(R.string.pref_one_handed) + ": " + sides[sideIndex]);
        states.add(!"off".equals(side));
        actions.add(() -> {
            mPrefs.edit().putString(PREF_ONE_HANDED, new String[] {"left", "right", "off"}[sideIndex]).apply();
            applyOneHanded();
            mIme.reloadKeyboard();
        });
        labels.add(c.getString(R.string.quick_all_settings));
        states.add(false);
        actions.add(mIme::launchSettings);

        final GridView grid = grid(dp(150));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setAdapter(new Adapter<String>(labels) {
            @Override
            View bind(final String text, final View old) {
                final TextView t = label(text);
                t.setGravity(Gravity.CENTER);
                t.setSingleLine(false);
                t.setMaxLines(2);
                t.setLayoutParams(new AbsListView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)));
                setActive(t, states.get(labels.indexOf(text)));
                return t;
            }
        });
        grid.setOnItemClickListener((p, v, i, id) -> {
            actions.get(i).run();
            if (mMode == Mode.QUICK) showQuickSettings();
        });
        setPanel(grid);
    }

    private void toggle(final List<String> labels, final List<Runnable> actions, final List<Boolean> states,
            final String label, final String key, final boolean current, final boolean reload) {
        final boolean on = mPrefs.contains(key) ? mPrefs.getBoolean(key, current) : current;
        labels.add(label);
        states.add(on);
        actions.add(() -> {
            mPrefs.edit().putBoolean(key, !on).apply();
            if (PREF_CLIPBOARD.equals(key)) mClipboard.setEnabled(!on);
            if (PREF_STICKERS.equals(key)) ExtrasSettingsFragment.setImportEnabled(mIme, !on);
            if (reload) mIme.reloadKeyboard();
        });
    }

    private void showClipboard() {
        final List<String> items = new ArrayList<>(mClipboard.items());
        if (items.isEmpty()) {
            showMessage(mBar.getContext().getString(R.string.clipboard_empty));
            return;
        }
        final ListView list = new ListView(mPanel.getContext());
        list.setAdapter(new Adapter<String>(items) {
            @Override
            View bind(final String text, final View old) {
                final TextView t = old instanceof TextView ? (TextView) old : label("");
                t.setLayoutParams(new AbsListView.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                t.setSingleLine(false);
                t.setMaxLines(2);
                t.setEllipsize(TextUtils.TruncateAt.END);
                t.setPadding(dp(12), dp(10), dp(12), dp(10));
                t.setText(text);
                return t;
            }
        });
        list.setOnItemClickListener((p, v, i, id) -> mIme.commitExtraText(items.get(i)));
        setPanel(list);
    }

    private void showStickers(final StickerPacks.Pack pack) {
        final GridView grid = grid(dp(84));
        grid.setAdapter(new Adapter<File>(pack.mStickers) {
            @Override
            View bind(final File f, final View old) {
                final ImageView img = old instanceof ImageView ? (ImageView) old : new ImageView(mPanel.getContext());
                img.setLayoutParams(new AbsListView.LayoutParams(dp(80), dp(80)));
                img.setPadding(dp(4), dp(4), dp(4), dp(4));
                img.setTag(f);
                img.setImageBitmap(mThumbs.get(f.getPath()));
                if (mThumbs.get(f.getPath()) == null) loadThumb(f, img);
                return img;
            }
        });
        grid.setOnItemClickListener((p, v, i, id) -> commitSticker(pack.mStickers.get(i)));
        setPanel(grid);
    }

    private void showMessage(final String message) {
        final TextView t = label(message);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(false);
        t.setPadding(dp(24), 0, dp(24), 0);
        setPanel(t);
    }

    private void setPanel(final View content) {
        mPanel.removeAllViews();
        mPanel.setPadding(0, 0, 0, mKeys.getPaddingBottom()); // stay above the navigation bar
        content.setClickable(true); // keep touches away from the keys underneath
        mPanel.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** One-handed mode: the keyboard (with its toolbar) takes 4/5 of the width at one side. */
    private void applyOneHanded() {
        if (mFrame == null) return;
        final String side = mPrefs.getString(PREF_ONE_HANDED, "off");
        final FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) mFrame.getLayoutParams();
        lp.width = "off".equals(side) ? ViewGroup.LayoutParams.MATCH_PARENT
                : keyboardWidth(mIme, mIme.getMaxWidth());
        lp.gravity = Gravity.BOTTOM | ("left".equals(side) ? Gravity.LEFT : Gravity.RIGHT);
        mFrame.setLayoutParams(lp);
    }

    // ---- actions ----

    private void commitEmoji(final String emoji) {
        mIme.commitExtraText(emoji);
        if (mIncognito) return;
        final List<String> recent = new ArrayList<>(recent());
        recent.remove(emoji);
        recent.add(0, emoji);
        mPrefs.edit().putString(PREF_RECENT, TextUtils.join(" ",
                recent.subList(0, Math.min(recent.size(), MAX_RECENT)))).apply();
    }

    private void commitSticker(final File sticker) {
        if (Build.VERSION.SDK_INT < 25) return; // stickers are hidden below Android 7.1
        final EditorInfo editor = mIme.getCurrentInputEditorInfo();
        final InputConnection ic = mIme.getCurrentInputConnection();
        final String mime = StickerPacks.mimeType(sticker.getName());
        boolean accepted = false;
        if (editor != null && editor.contentMimeTypes != null) {
            for (final String m : editor.contentMimeTypes) {
                accepted |= ClipDescription.compareMimeTypes(mime, m);
            }
        }
        if (!accepted || ic == null) {
            Toast.makeText(mIme, R.string.sticker_not_supported, Toast.LENGTH_SHORT).show();
            return;
        }
        final InputContentInfo content = new InputContentInfo(
                StickerProvider.uriFor(sticker, mIme.getPackageName()),
                new ClipDescription(sticker.getName(), new String[] {mime}));
        ic.commitContent(content, InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null);
    }

    /** A voice keyboard the user installed and enabled (Android 9+), or null. */
    private Object[] voiceInput() {
        if (Build.VERSION.SDK_INT < 28) return null;
        final InputMethodManager imm = (InputMethodManager) mIme.getSystemService(Context.INPUT_METHOD_SERVICE);
        for (final InputMethodInfo info : imm.getEnabledInputMethodList()) {
            if (info.getPackageName().equals(mIme.getPackageName())) continue;
            for (final InputMethodSubtype subtype : imm.getEnabledInputMethodSubtypeList(info, true)) {
                if ("voice".equals(subtype.getMode())) return new Object[] {info.getId(), subtype};
            }
        }
        return null;
    }

    private void switchToVoice() {
        final Object[] voice = voiceInput();
        if (voice != null && Build.VERSION.SDK_INT >= 28) {
            mIme.switchInputMethod((String) voice[0], (InputMethodSubtype) voice[1]);
        }
    }

    private void loadThumb(final File file, final ImageView view) {
        mWorker.execute(() -> {
            final BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getPath(), o);
            o.inSampleSize = Math.max(1, Math.min(o.outWidth, o.outHeight) / dp(80));
            o.inJustDecodeBounds = false;
            final Bitmap bmp = BitmapFactory.decodeFile(file.getPath(), o);
            if (bmp == null) return;
            mMain.post(() -> {
                mThumbs.put(file.getPath(), bmp);
                if (view.getTag() == file) view.setImageBitmap(bmp);
            });
        });
    }

    private boolean stickersAvailable() {
        return Build.VERSION.SDK_INT >= 25 && mPrefs.getBoolean(PREF_STICKERS, false);
    }

    private EmojiData emoji() {
        if (mEmoji == null) mEmoji = new EmojiData(mIme);
        return mEmoji;
    }

    private List<String> recent() {
        final String s = mPrefs.getString(PREF_RECENT, "");
        return s.isEmpty() ? new ArrayList<>() : Arrays.asList(s.split(" "));
    }

    // ---- small view helpers ----

    private void addButton(final String text, final View.OnClickListener click) {
        mBar.addView(button(text, click));
    }

    private void addDelete() {
        final ImageView del = icon(R.drawable.extras_backspace, null);
        repeatWhileHeld(del, () -> mIme.onCodeInput(Constants.CODE_DELETE,
                Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false));
        mBar.addView(del);
    }

    /** A toolbar icon: spread evenly, or fixed width when the row scrolls. */
    private void tool(final LinearLayout row, final int drawable, final View.OnClickListener click,
            final boolean scrolling) {
        final ImageView v = icon(drawable, click);
        if (!scrolling) v.setLayoutParams(new LinearLayout.LayoutParams(0, dp(44), 1));
        row.addView(v);
    }

    private ImageView icon(final int drawable, final View.OnClickListener click) {
        final ImageView v = new ImageView(mBar.getContext());
        v.setImageResource(drawable);
        v.setColorFilter(mForeground);
        v.setScaleType(ImageView.ScaleType.CENTER);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(52), dp(44)));
        final TypedValue ripple = new TypedValue();
        if (v.getContext().getTheme().resolveAttribute(
                android.R.attr.selectableItemBackgroundBorderless, ripple, true)) {
            v.setBackgroundResource(ripple.resourceId);
        }
        if (click != null) v.setOnClickListener(click);
        return v;
    }

    /** Runs {@code action} on touch, then repeatedly while the finger stays down. */
    @SuppressLint("ClickableViewAccessibility")
    private void repeatWhileHeld(final View view, final Runnable action) {
        final Runnable repeat = new Runnable() {
            @Override
            public void run() {
                action.run();
                mMain.postDelayed(this, 60);
            }
        };
        view.setOnTouchListener((v, e) -> {
            if (e.getActionMasked() == MotionEvent.ACTION_DOWN) {
                v.setPressed(true);
                action.run();
                mMain.postDelayed(repeat, 400);
            } else if (e.getActionMasked() == MotionEvent.ACTION_UP
                    || e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                v.setPressed(false);
                mMain.removeCallbacks(repeat);
            }
            return true;
        });
    }

    private void setActive(final TextView view, final boolean active) {
        view.setBackgroundColor(active ? (mForeground & 0x00FFFFFF) | 0x33000000 : 0);
    }

    private TextView button(final String text, final View.OnClickListener click) {
        final TextView t = label(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(dp(44));
        t.setPadding(dp(8), 0, dp(8), 0);
        if (click != null) t.setOnClickListener(click);
        return t;
    }

    private TextView label(final String text) {
        final TextView t = new TextView(mBar.getContext());
        t.setText(text);
        t.setTextColor(mForeground);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setSingleLine(true);
        t.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(44)));
        return t;
    }

    private TextView cell() {
        final TextView t = new TextView(mPanel.getContext());
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        t.setGravity(Gravity.CENTER);
        t.setLayoutParams(new AbsListView.LayoutParams(dp(46), dp(50)));
        return t;
    }

    /** A horizontally scrolling row that fills the rest of the bar. */
    private LinearLayout scrollRow() {
        final HorizontalScrollView scroll = new HorizontalScrollView(mBar.getContext());
        scroll.setHorizontalScrollBarEnabled(false);
        final LinearLayout row = new LinearLayout(mBar.getContext());
        scroll.addView(row);
        mBar.addView(scroll, new LinearLayout.LayoutParams(0, dp(44), 1));
        return row;
    }

    private GridView grid(final int columnWidth) {
        final GridView grid = new GridView(mPanel.getContext());
        grid.setColumnWidth(columnWidth);
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setStretchMode(GridView.STRETCH_SPACING);
        grid.setGravity(Gravity.CENTER);
        return grid;
    }

    private int dp(final int dp) {
        return Math.round(dp * mIme.getResources().getDisplayMetrics().density);
    }

    private abstract static class Adapter<T> extends BaseAdapter {
        private final List<T> mItems;
        Adapter(final List<T> items) { mItems = items; }
        abstract View bind(T item, View old);
        @Override public int getCount() { return mItems.size(); }
        @Override public T getItem(final int i) { return mItems.get(i); }
        @Override public long getItemId(final int i) { return i; }
        @Override public View getView(final int i, final View old, final ViewGroup parent) {
            return bind(mItems.get(i), old);
        }
    }
}
