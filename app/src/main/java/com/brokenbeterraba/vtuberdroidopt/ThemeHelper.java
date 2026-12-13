package com.brokenbeterraba.vtuberdroidopt;

import android.app.Activity;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Color;
import android.content.res.ColorStateList;
import android.widget.Button;

/** Theme selection that also works on Android versions without system dark mode UI. */
public final class ThemeHelper {
    private ThemeHelper() { }

    public static int resolveStyle(Context context) {
        String selected = AppSettings.string(context, AppSettings.APP_THEME, "system");
        if ("dark".equals(selected)) return R.style.VtuberDroidTheme_Dark;
        if ("light".equals(selected)) return R.style.VtuberDroidTheme_Light;
        int nightMask = context.getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK;
        return nightMask == Configuration.UI_MODE_NIGHT_YES
                ? R.style.VtuberDroidTheme_Dark : R.style.VtuberDroidTheme_Light;
    }

    public static void apply(Activity activity) {
        activity.setTheme(resolveStyle(activity));
    }

    public static boolean isDark(Context context) {
        return resolveStyle(context) == R.style.VtuberDroidTheme_Dark;
    }

    public static int background(Context context) {
        return isDark(context) ? Color.rgb(23, 18, 31) : Color.rgb(248, 247, 250);
    }

    public static int primaryText(Context context) {
        return isDark(context) ? Color.rgb(246, 240, 255) : Color.rgb(38, 31, 46);
    }

    public static int secondaryText(Context context) {
        return isDark(context) ? Color.rgb(204, 194, 220) : Color.rgb(84, 77, 91);
    }

    public static int accent(Context context) {
        return isDark(context) ? Color.rgb(222, 79, 151) : Color.rgb(199, 55, 126);
    }

    public static void styleButton(Context context, Button button) {
        button.setTextColor(Color.WHITE);
        button.setAllCaps(false);
        button.setBackgroundTintList(ColorStateList.valueOf(accent(context)));
        button.setPadding(button.getPaddingLeft(), button.getPaddingTop() + 2,
                button.getPaddingRight(), button.getPaddingBottom() + 2);
    }

    public static int mutedText(Context context) {
        return isDark(context) ? Color.rgb(174, 163, 191) : Color.rgb(105, 98, 112);
    }
}
