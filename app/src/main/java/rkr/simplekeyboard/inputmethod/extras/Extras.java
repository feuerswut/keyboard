package rkr.simplekeyboard.inputmethod.extras;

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
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputContentInfo;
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
 * The toolbar above the keyboard and the panels that cover the keys: emoji (with search),
 * clipboard history and stickers. LatinIME calls in at a few points; everything else is here.
 */
public final class Extras {
    public static final String PREF_TOOLBAR = "pref_extras_toolbar";
    public static final String PREF_CLIPBOARD = "pref_clipboard_history";
    public static final String PREF_STICKERS = "pref_stickers";
    private static final String PREF_RECENT = "pref_emoji_recent";
    private static final int MAX_RECENT = 32;

    private enum Mode { KEYBOARD, SEARCH, EMOJI, CLIPBOARD, STICKERS }

    private final LatinIME mIme;
    private final SharedPreferences mPrefs;
    private final ClipboardHistory mClipboard;
    private final ExecutorService mDecoder = Executors.newSingleThreadExecutor();
    private final Handler mMain = new Handler(Looper.getMainLooper());
    private final LruCache<String, Bitmap> mThumbs = new LruCache<>(40);
    private EmojiData mEmoji; // loaded on first use

    private LinearLayout mBar;
    private FrameLayout mPanel;
    private View mKeys;
    private Mode mMode = Mode.KEYBOARD;
    private boolean mPassword;
    private final StringBuilder mQuery = new StringBuilder();
    private int mBackground, mForeground;

    public Extras(final LatinIME ime) {
        mIme = ime;
        mPrefs = PreferenceManagerCompat.getDeviceSharedPreferences(ime);
        mClipboard = new ClipboardHistory(ime);
        mClipboard.setEnabled(mPrefs.getBoolean(PREF_CLIPBOARD, false));
    }

    /** Called with every new input view (they are recreated on theme changes). */
    public void attach(final View inputView) {
        mBar = inputView.findViewById(R.id.extras_bar);
        mPanel = inputView.findViewById(R.id.extras_panel);
        mKeys = inputView.findViewById(R.id.keyboard_view);
        show(Mode.KEYBOARD);
    }

    public void onStartInputView(final EditorInfo editorInfo) {
        mPassword = editorInfo != null && InputTypeUtils.isPasswordInputType(editorInfo.inputType);
        mClipboard.setEnabled(mPrefs.getBoolean(PREF_CLIPBOARD, false));
        show(Mode.KEYBOARD);
    }

    public void onFinishInputView() {
        if (mMode != Mode.KEYBOARD) show(Mode.KEYBOARD);
    }

    public void onDestroy() {
        mClipboard.setEnabled(false);
        mDecoder.shutdownNow();
    }

    /** While searching emoji, typed keys go into the search query. Returns true if consumed. */
    public boolean onCodeInput(final int code) {
        if (mMode != Mode.SEARCH) return false;
        if (code == Constants.CODE_DELETE) {
            if (mQuery.length() > 0) mQuery.setLength(mQuery.offsetByCodePoints(mQuery.length(), -1));
        } else if (code == Constants.CODE_ENTER) {
            show(Mode.EMOJI);
            return true;
        } else if (code > 0) {
            mQuery.appendCodePoint(code);
        } else {
            return false; // shift, symbols etc. still work on the keyboard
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

        switch (mode) {
            case KEYBOARD:
                addButton("🙂", v -> show(Mode.EMOJI));
                addButton("🔍", v -> show(Mode.SEARCH));
                if (mPrefs.getBoolean(PREF_CLIPBOARD, false)) {
                    addButton("📋", v -> show(Mode.CLIPBOARD));
                }
                if (stickersAvailable()) {
                    addButton("🖼️", v -> show(Mode.STICKERS));
                }
                break;
            case SEARCH:
                addButton("✕", v -> show(Mode.KEYBOARD));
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
                addButton("ABC", v -> show(Mode.KEYBOARD));
                addButton("🔍", v -> show(Mode.SEARCH));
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
            case CLIPBOARD:
                addButton("ABC", v -> show(Mode.KEYBOARD));
                mBar.addView(label(""), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1));
                addButton(c.getString(R.string.clipboard_clear), v -> {
                    mClipboard.clear();
                    show(Mode.CLIPBOARD);
                });
                showClipboard();
                break;
            case STICKERS:
                addButton("ABC", v -> show(Mode.KEYBOARD));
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
        }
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
        setPanel(grid);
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

    // ---- actions ----

    private void commitEmoji(final String emoji) {
        mIme.commitExtraText(emoji);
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

    private void loadThumb(final File file, final ImageView view) {
        mDecoder.execute(() -> {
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
        final TextView del = button("⌫", v -> mIme.onCodeInput(Constants.CODE_DELETE,
                Constants.NOT_A_COORDINATE, Constants.NOT_A_COORDINATE, false));
        mBar.addView(del);
    }

    private TextView button(final String text, final View.OnClickListener click) {
        final TextView t = label(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        t.setGravity(Gravity.CENTER);
        t.setMinWidth(dp(44));
        t.setPadding(dp(8), 0, dp(8), 0);
        t.setOnClickListener(click);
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
