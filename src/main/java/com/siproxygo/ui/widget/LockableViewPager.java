package com.siproxygo.ui.widget;

import android.content.Context;
import android.util.AttributeSet;
import android.view.MotionEvent;
import androidx.viewpager.widget.ViewPager;

public class LockableViewPager extends ViewPager {

    private boolean swipeEnabled = true;

    public LockableViewPager(final Context context) {
        super(context);
    }

    public LockableViewPager(final Context context, final AttributeSet attrs) {
        super(context, attrs);
    }

    public void setSwipeEnabled(final boolean enabled) {
        this.swipeEnabled = enabled;
    }

    @Override
    public boolean onInterceptTouchEvent(final MotionEvent event) {
        return swipeEnabled && super.onInterceptTouchEvent(event);
    }

    @Override
    public boolean onTouchEvent(final MotionEvent event) {
        return swipeEnabled && super.onTouchEvent(event);
    }
}
