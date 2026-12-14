package com.brokenbeterraba.vtuberdroidopt;

import android.widget.SeekBar;

/** SeekBar listener that only cares about progress changes. */
final class SeekListener implements SeekBar.OnSeekBarChangeListener {
    interface Change {
        void onChange(int progress, boolean fromUser);
    }

    private final Change change;

    SeekListener(Change change) {
        this.change = change;
    }

    @Override public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
        change.onChange(progress, fromUser);
    }

    @Override public void onStartTrackingTouch(SeekBar bar) { }

    @Override public void onStopTrackingTouch(SeekBar bar) { }
}
