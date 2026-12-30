package com.ibot.wallet.ui;

import android.view.View;

import com.ibot.wallet.MainActivity;

/** One screen in the wallet's back stack. */
public abstract class Screen {
    protected final MainActivity a;

    protected Screen(MainActivity a) {
        this.a = a;
    }

    public abstract String title();

    /** Sub-screens show the shared top bar with a back arrow. Main tabs build their own header. */
    public boolean showTopBar() {
        return true;
    }

    public boolean showBottomNav() {
        return false;
    }

    public int tab() {
        return -1;
    }

    public abstract View build();

    public void onResume() {
    }

    /** Return true to consume the back press. */
    public boolean onBack() {
        return false;
    }
}
