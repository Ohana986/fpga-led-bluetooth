package de.kai_morich.simple_bluetooth_le_terminal;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;

import androidx.appcompat.app.AppCompatDelegate;
import androidx.core.os.LocaleListCompat;
import androidx.fragment.app.Fragment;

import java.util.Arrays;

final class LanguageUtil {

    private static final String PREFS = "settings";
    private static final String KEY_LANGUAGE = "language";

    private LanguageUtil() {}

    static void applySavedLanguage(Context context) {
        String tag = getSavedLanguage(context);
        applyLanguage(tag);
    }

    static void showLanguageDialog(Fragment fragment) {
        String[] names = fragment.getResources().getStringArray(R.array.language_names);
        String[] values = fragment.getResources().getStringArray(R.array.language_values);
        String current = getSavedLanguage(fragment.requireContext());
        int checked = Arrays.asList(values).indexOf(current);
        if(checked < 0)
            checked = 0;

        AlertDialog.Builder builder = new AlertDialog.Builder(fragment.getActivity());
        builder.setTitle(R.string.language_title);
        builder.setSingleChoiceItems(names, checked, (dialog, which) -> {
            String tag = values[which];
            saveLanguage(fragment.requireContext(), tag);
            applyLanguage(tag);
            dialog.dismiss();
        });
        builder.show();
    }

    private static String getSavedLanguage(Context context) {
        SharedPreferences prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return prefs.getString(KEY_LANGUAGE, "");
    }

    private static void saveLanguage(Context context, String tag) {
        SharedPreferences prefs = context.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.edit().putString(KEY_LANGUAGE, tag).apply();
    }

    private static void applyLanguage(String tag) {
        LocaleListCompat locales = tag == null || tag.isEmpty()
                ? LocaleListCompat.getEmptyLocaleList()
                : LocaleListCompat.forLanguageTags(tag);
        AppCompatDelegate.setApplicationLocales(locales);
    }
}
