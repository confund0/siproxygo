package com.siproxygo.ui.util;

import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.text.style.UnderlineSpan;

public final class TabTitles {

    private TabTitles() {}

    public static CharSequence marked(final String title, final boolean changed, final int color) {
        final var text = new SpannableString(title);
        if (changed) {
            text.setSpan(
                    new ForegroundColorSpan(color), 0, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            text.setSpan(new UnderlineSpan(), 0, text.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return text;
    }
}
