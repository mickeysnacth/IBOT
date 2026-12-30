package com.ibot.wallet.ui;

import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.text.method.LinkMovementMethod;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.ibot.wallet.core.IbotUnits;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Programmatic UI kit for the dark IBOT wallet theme. */
public final class Ui {
    public static final int BG = 0xFF06100E;
    public static final int PANEL = 0xFF0D1C18;
    public static final int PANEL2 = 0xFF13271F;
    public static final int LINE = 0xFF1C332C;
    public static final int TEXT = 0xFFE8F3EF;
    public static final int MUTED = 0xFF8AA39B;
    public static final int ACCENT = 0xFF34D399;
    public static final int ON_ACCENT = 0xFF04130E;
    public static final int AMBER = 0xFFFBBF24;
    public static final int AMBER_BG = 0xFF3A2E0E;
    public static final int RED = 0xFFF87171;
    public static final int RED_BG = 0xFF3A1717;
    public static final int ACCENT_BG = 0xFF0B3B2C;

    private Ui() {
    }

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable round(int fill, float radiusDp, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill);
        g.setCornerRadius(radiusDp * 1f);
        if (strokeColor != 0) {
            g.setStroke(1, strokeColor);
        }
        return g;
    }

    public static Drawable ripple(int fill, float radiusDp, int strokeColor) {
        GradientDrawable content = round(fill, radiusDp, strokeColor);
        return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), content, null);
    }

    public static LinearLayout col(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return l;
    }

    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        l.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return l;
    }

    public static TextView text(Context c, CharSequence s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setLineSpacing(dp(c, 3), 1f);
        return t;
    }

    public static TextView bold(Context c, CharSequence s, float sp, int color) {
        TextView t = text(c, s, sp, color);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    public static TextView mono(Context c, CharSequence s, float sp, int color) {
        TextView t = text(c, s, sp, color);
        t.setTypeface(Typeface.MONOSPACE);
        return t;
    }

    public static TextView label(Context c, String s) {
        TextView t = text(c, s.toUpperCase(Locale.US), 11, MUTED);
        t.setLetterSpacing(0.09f);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    public static TextView chip(Context c, String s, int fg, int bg) {
        TextView t = text(c, s, 11, fg);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setLetterSpacing(0.06f);
        t.setPadding(dp(c, 9), dp(c, 4), dp(c, 9), dp(c, 4));
        t.setBackground(round(bg, dp(c, 20), 0));
        return t;
    }

    public static LinearLayout card(Context c, View child) {
        LinearLayout card = col(c);
        card.setBackground(round(PANEL, dp(c, 18), LINE));
        card.setPadding(dp(c, 18), dp(c, 16), dp(c, 18), dp(c, 16));
        if (child != null) {
            card.addView(child);
        }
        return card;
    }

    public static LinearLayout clickableCard(Context c, View child, View.OnClickListener click) {
        LinearLayout card = col(c);
        card.setBackground(ripple(PANEL, dp(c, 18), LINE));
        card.setPadding(dp(c, 16), dp(c, 14), dp(c, 16), dp(c, 14));
        if (child != null) {
            card.addView(child);
        }
        card.setClickable(true);
        card.setOnClickListener(click);
        return card;
    }

    public static TextView button(Context c, String label, boolean primary, View.OnClickListener click) {
        TextView b = text(c, label, 15, primary ? ON_ACCENT : TEXT);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(c, 18), dp(c, 14), dp(c, 18), dp(c, 14));
        b.setMinHeight(dp(c, 50));
        b.setBackground(primary
                ? ripple(ACCENT, dp(c, 14), 0)
                : ripple(PANEL2, dp(c, 14), LINE));
        b.setClickable(true);
        b.setOnClickListener(click);
        return b;
    }

    public static TextView smallButton(Context c, String label, boolean primary, View.OnClickListener click) {
        TextView b = text(c, label, 12.5f, primary ? ON_ACCENT : TEXT);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setGravity(Gravity.CENTER);
        b.setPadding(dp(c, 12), dp(c, 8), dp(c, 12), dp(c, 8));
        b.setBackground(primary
                ? ripple(ACCENT, dp(c, 10), 0)
                : ripple(PANEL2, dp(c, 10), LINE));
        b.setClickable(true);
        b.setOnClickListener(click);
        return b;
    }

    public static TextView link(Context c, String label, View.OnClickListener click) {
        TextView t = text(c, label, 13.5f, ACCENT);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(dp(c, 4), dp(c, 8), dp(c, 4), dp(c, 8));
        t.setOnClickListener(click);
        return t;
    }

    public static EditText input(Context c, String hint, int inputType) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setHintTextColor(0xFF5F7870);
        e.setTextColor(TEXT);
        e.setTextSize(15);
        e.setInputType(inputType);
        e.setBackground(round(PANEL2, dp(c, 12), LINE));
        e.setPadding(dp(c, 14), dp(c, 13), dp(c, 14), dp(c, 13));
        e.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return e;
    }

    public static EditText addressInput(Context c, String hint) {
        EditText e = input(c, hint,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD);
        e.setTypeface(Typeface.MONOSPACE);
        e.setTextSize(13.5f);
        e.setSingleLine(true);
        return e;
    }

    public static EditText multiInput(Context c, String hint, int minLines) {
        EditText e = input(c, hint,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                        | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        e.setMinLines(minLines);
        e.setGravity(Gravity.TOP);
        e.setSingleLine(false);
        return e;
    }

    public static View spacer(Context c, float dp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(c, dp)));
        return v;
    }

    public static View hSpacer(Context c, float dp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, dp), 1));
        return v;
    }

    public static View grow(Context c) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        return v;
    }

    public static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 1);
        lp.topMargin = dp(c, 10);
        lp.bottomMargin = dp(c, 10);
        v.setLayoutParams(lp);
        return v;
    }

    public static void margins(View v, int l, int t, int r, int b) {
        ViewGroup.LayoutParams raw = v.getLayoutParams();
        if (raw == null) {
            raw = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        }
        if (raw instanceof ViewGroup.MarginLayoutParams) {
            ((ViewGroup.MarginLayoutParams) raw).setMargins(l, t, r, b);
        }
        v.setLayoutParams(raw);
    }

    public static void marginsDp(Context c, View v, float l, float t, float r, float b) {
        margins(v, dp(c, l), dp(c, t), dp(c, r), dp(c, b));
    }

    public static ScrollView scroll(Context c, View child) {
        ScrollView s = new ScrollView(c);
        s.setFillViewport(true);
        s.setClipToPadding(false);
        s.setVerticalScrollBarEnabled(false);
        s.setLayoutParams(new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        s.addView(child);
        return s;
    }

    public static LinearLayout page(Context c) {
        LinearLayout l = col(c);
        l.setPadding(dp(c, 20), dp(c, 16), dp(c, 20), dp(c, 28));
        return l;
    }

    public static String fmtIbt(long units) {
        return IbotUnits.formatIbt(units) + " IBT";
    }

    public static String shortAddr(String address) {
        return IbotUnits.shortAddress(address, 10, 8);
    }

    public static void copy(Context c, String label, String value) {
        ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(ClipData.newPlainText(label, value));
            toast(c, label + " copied");
        }
    }

    public static void toast(Context c, String msg) {
        Toast.makeText(c, msg, Toast.LENGTH_SHORT).show();
    }

    public static String fmtTime(String iso) {
        if (iso == null || iso.isEmpty()) {
            return "—";
        }
        try {
            SimpleDateFormat in = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
            in.setTimeZone(TimeZone.getTimeZone("UTC"));
            Date d = in.parse(iso);
            SimpleDateFormat out = new SimpleDateFormat("d MMM yyyy, HH:mm", Locale.US);
            return out.format(d);
        } catch (Exception e) {
            return iso;
        }
    }

    public static String fmtEpoch(long millis) {
        SimpleDateFormat out = new SimpleDateFormat("d MMM yyyy, HH:mm", Locale.US);
        return out.format(new Date(millis));
    }

    public static AlertDialog dialog(Context c, String title, CharSequence message,
                                     String positive, Runnable onPositive) {
        return dialog(c, title, message, positive, onPositive, null, null);
    }

    public static AlertDialog dialog(Context c, String title, CharSequence message,
                                     String positive, Runnable onPositive,
                                     String negative, Runnable onNegative) {
        LinearLayout root = col(c);
        root.setPadding(dp(c, 22), dp(c, 20), dp(c, 22), dp(c, 18));
        if (title != null && !title.isEmpty()) {
            TextView t = bold(c, title, 18, TEXT);
            root.addView(t);
            root.addView(spacer(c, 10));
        }
        if (message != null && message.length() > 0) {
            TextView m = text(c, message, 14, MUTED);
            m.setTextIsSelectable(true);
            m.setLineSpacing(dp(c, 4), 1f);
            root.addView(m);
            root.addView(spacer(c, 16));
        }
        LinearLayout actions = row(c);
        actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        final AlertDialog[] holder = new AlertDialog[1];
        if (negative != null) {
            TextView neg = text(c, negative, 14, MUTED);
            neg.setTypeface(Typeface.DEFAULT_BOLD);
            neg.setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10));
            neg.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                if (onNegative != null) onNegative.run();
            });
            actions.addView(neg);
            actions.addView(hSpacer(c, 4));
        }
        if (positive != null) {
            TextView pos = text(c, positive, 14, ON_ACCENT);
            pos.setTypeface(Typeface.DEFAULT_BOLD);
            pos.setPadding(dp(c, 16), dp(c, 10), dp(c, 16), dp(c, 10));
            pos.setBackground(ripple(ACCENT, dp(c, 10), 0));
            pos.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                if (onPositive != null) onPositive.run();
            });
            actions.addView(pos);
        }
        root.addView(actions);
        AlertDialog d = new AlertDialog.Builder(c).setView(root).create();
        holder[0] = d;
        d.show();
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawable(round(PANEL, dp(c, 20), LINE));
        }
        return d;
    }

    /** Generic dialog with a caller-supplied body view and action buttons. */
    public static AlertDialog customDialog(Context c, String title, View body,
                                           String negative, String positive,
                                           boolean destructive, Runnable onPositive) {
        return customDialog(c, title, body, negative, positive, destructive, onPositive, null);
    }

    public static AlertDialog customDialog(Context c, String title, View body,
                                           String negative, String positive,
                                           boolean destructive, Runnable onPositive,
                                           Runnable onNegative) {
        LinearLayout root = col(c);
        root.setPadding(dp(c, 22), dp(c, 20), dp(c, 22), dp(c, 18));
        if (title != null) {
            root.addView(bold(c, title, 18, TEXT));
            root.addView(spacer(c, 12));
        }
        if (body != null) {
            root.addView(body);
            root.addView(spacer(c, 16));
        }
        LinearLayout actions = row(c);
        actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        final AlertDialog[] holder = new AlertDialog[1];
        if (negative != null) {
            TextView neg = text(c, negative, 14, MUTED);
            neg.setTypeface(Typeface.DEFAULT_BOLD);
            neg.setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10));
            neg.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                if (onNegative != null) onNegative.run();
            });
            actions.addView(neg);
            actions.addView(hSpacer(c, 4));
        }
        if (positive != null) {
            TextView pos = text(c, positive, 14, destructive ? 0xFF2A0808 : ON_ACCENT);
            pos.setTypeface(Typeface.DEFAULT_BOLD);
            pos.setPadding(dp(c, 16), dp(c, 10), dp(c, 16), dp(c, 10));
            pos.setBackground(ripple(destructive ? RED : ACCENT, dp(c, 10), 0));
            pos.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                if (onPositive != null) onPositive.run();
            });
            actions.addView(pos);
        }
        root.addView(actions);
        AlertDialog d = new AlertDialog.Builder(c).setView(root).create();
        holder[0] = d;
        d.show();
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawable(round(PANEL, dp(c, 20), LINE));
        }
        return d;
    }

    public static AlertDialog progress(Context c, String message) {
        LinearLayout root = col(c);
        root.setPadding(dp(c, 24), dp(c, 22), dp(c, 24), dp(c, 22));
        root.addView(bold(c, message, 15, TEXT));
        root.addView(spacer(c, 8));
        root.addView(text(c, "Talking to the ledger…", 13, MUTED));
        AlertDialog d = new AlertDialog.Builder(c).setView(root).create();
        d.setCancelable(false);
        d.show();
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawable(round(PANEL, dp(c, 18), LINE));
        }
        return d;
    }

    public static View keyValue(Context c, String key, String value) {
        LinearLayout row = col(c);
        row.setPadding(0, dp(c, 6), 0, dp(c, 6));
        row.addView(label(c, key));
        TextView v = text(c, value, 14, TEXT);
        v.setTextIsSelectable(true);
        row.addView(v);
        return row;
    }

    public static View infoBox(Context c, String heading, String body, int accent, int boxBg) {
        LinearLayout box = col(c);
        box.setBackground(round(boxBg, dp(c, 12), 0));
        box.setPadding(dp(c, 14), dp(c, 12), dp(c, 14), dp(c, 12));
        TextView h = bold(c, heading, 13, accent);
        box.addView(h);
        box.addView(spacer(c, 4));
        box.addView(text(c, body, 12.5f, TEXT));
        return box;
    }

    public static void addLinkable(TextView t) {
        t.setMovementMethod(LinkMovementMethod.getInstance());
    }

    public static int typedColor(Context c, int attr) {
        TypedValue tv = new TypedValue();
        c.getTheme().resolveAttribute(attr, tv, true);
        return tv.data;
    }
}
