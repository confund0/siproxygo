package com.siproxygo.ui;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.graphics.Color;
import android.view.View;

final class AccountHighlightAnimator {

    private static final int HIGHLIGHT_COLOR = 0x55FFC107;
    private static final long HIGHLIGHT_DURATION_MS = 1000;

    private ValueAnimator animator;

    void flash(final View row) {
        if (row == null) {
            return;
        }
        cancel();
        final ValueAnimator a =
                ValueAnimator.ofObject(new ArgbEvaluator(), Color.TRANSPARENT, HIGHLIGHT_COLOR);
        a.setDuration(HIGHLIGHT_DURATION_MS / 2);
        a.setRepeatMode(ValueAnimator.REVERSE);
        a.setRepeatCount(1);
        a.addUpdateListener(x -> row.setBackgroundColor((int) x.getAnimatedValue()));
        animator = a;
        a.start();
    }

    void cancel() {
        if (animator != null) {
            animator.cancel();
            animator = null;
        }
    }
}
