package rkr.simplekeyboard.inputmethod.extras;

import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.preference.Preference;

import java.util.ArrayList;
import java.util.List;

import rkr.simplekeyboard.inputmethod.R;
import rkr.simplekeyboard.inputmethod.latin.settings.SubScreenFragment;

/** Settings for the toolbar, clipboard history and stickers. */
public final class ExtrasSettingsFragment extends SubScreenFragment {
    @Override
    public void onCreate(final Bundle icicle) {
        super.onCreate(icicle);
        addPreferencesFromResource(R.xml.prefs_screen_extras);
        if (Build.VERSION.SDK_INT < 25) { // apps can receive keyboard images from Android 7.1
            getPreferenceScreen().removePreference(findPreference("pref_stickers_group"));
            return;
        }
        findPreference("pref_sticker_import").setOnPreferenceClickListener(p -> {
            startActivity(new Intent(getActivity(), StickerImportActivity.class)
                    .putExtra(StickerImportActivity.EXTRA_PICK, true));
            return true;
        });
        findPreference("pref_sticker_remove").setOnPreferenceClickListener(p -> {
            showRemoveDialog();
            return true;
        });
    }

    @Override
    public void onSharedPreferenceChanged(final SharedPreferences prefs, final String key) {
        if (Extras.PREF_STICKERS.equals(key)) {
            setImportEnabled(getActivity(), prefs.getBoolean(key, false));
        }
    }

    /** The import activity only accepts "open with" / "share" while stickers are turned on. */
    static void setImportEnabled(final Context context, final boolean enabled) {
        context.getPackageManager().setComponentEnabledSetting(
                new ComponentName(context, StickerImportActivity.class),
                enabled ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                        : PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP);
    }

    private void showRemoveDialog() {
        final List<StickerPacks.Pack> packs = StickerPacks.list(getActivity());
        final String[] names = new String[packs.size()];
        for (int i = 0; i < names.length; i++) {
            final StickerPacks.Pack p = packs.get(i);
            names[i] = (p.mSigner == null ? "⚠ " : "") + p.mName;
        }
        final boolean[] checked = new boolean[names.length];
        final AlertDialog.Builder dialog = new AlertDialog.Builder(getActivity())
                .setTitle(R.string.sticker_remove);
        if (names.length == 0) {
            dialog.setMessage(R.string.sticker_none).setPositiveButton(android.R.string.ok, null);
        } else {
            dialog.setMultiChoiceItems(names, checked, (d, i, on) -> checked[i] = on)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.sticker_remove_selected, (d, w) -> {
                        for (int i = 0; i < checked.length; i++) {
                            if (checked[i]) StickerPacks.delete(packs.get(i).mDir);
                        }
                    });
        }
        dialog.show();
    }
}
