package dev.stormovar.homeupnext.ui;

import android.app.Activity;
import android.app.Dialog;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.MenuItem;
import android.view.ViewGroup;
import android.widget.PopupMenu;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

import dev.stormovar.homeupnext.R;

/**
 * Page chrome shared by every feature screen, laid out like Good Lock's Home Up: a one-line
 * header (back arrow + title), the feature's On/Off pill right under it, small section labels,
 * and options grouped in one rounded card per section with thin dividers between rows.
 */
public final class Page {

    private Page() {
    }

    /** Back arrow and the page title on one line. */
    public static View header(Activity a, M3.Colors col, String title) {
        return header(a, col, title, null);
    }

    /**
     * Back arrow, title, and a ⋮ menu built from {@code menuRows} when it is opened: each row
     * (a switch row, an action row or a button) becomes one item, and picking it clicks the row.
     * Switch rows show as checkable items. The list may be filled after the header is built.
     */
    public static View header(Activity a, M3.Colors col, String title, List<View> menuRows) {
        LinearLayout h = new LinearLayout(a);
        h.setOrientation(LinearLayout.HORIZONTAL);
        h.setGravity(Gravity.CENTER_VERTICAL);
        h.setMinimumHeight(dp(a, 64));
        h.setPadding(0, dp(a, 4), 0, dp(a, 12));

        ImageView back = new ImageView(a);
        Drawable d = a.getDrawable(R.drawable.ic_back).mutate();
        d.setTint(col.onSurface);
        back.setImageDrawable(d);
        int p = dp(a, 10);
        back.setPadding(p, p, p, p);
        back.setBackground(new RippleDrawable(ColorStateList.valueOf(M3.alpha(col.onSurface, 0.12f)), null, null));
        back.setContentDescription("Back");
        back.setOnClickListener(v -> a.finish());
        h.addView(back, new LinearLayout.LayoutParams(dp(a, 44), dp(a, 44)));

        TextView t = M3.text(a, title, 26, 700, col.onSurface);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setAccessibilityHeading(true);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1f);
        tl.setMarginStart(dp(a, 14));
        h.addView(t, tl);

        if (menuRows != null) {
            ImageView more = new ImageView(a);
            Drawable md = a.getDrawable(R.drawable.ic_more).mutate();
            md.setTint(col.onSurface);
            more.setImageDrawable(md);
            more.setPadding(p, p, p, p);
            more.setBackground(new RippleDrawable(ColorStateList.valueOf(M3.alpha(col.onSurface, 0.12f)), null, null));
            more.setContentDescription("More options");
            more.setOnClickListener(v -> {
                PopupMenu menu = new PopupMenu(a, v, Gravity.END);
                for (int i = 0; i < menuRows.size(); i++) {
                    View row = menuRows.get(i);
                    CharSequence state = row.getStateDescription();
                    MenuItem item = menu.getMenu().add(0, i, i, firstText(row));
                    if ("On".contentEquals(state == null ? "" : state) || "Off".contentEquals(state == null ? "" : state)) {
                        item.setCheckable(true);
                        item.setChecked("On".contentEquals(state));
                    }
                }
                menu.setOnMenuItemClickListener(item -> {
                    menuRows.get(item.getItemId()).performClick();
                    return true;
                });
                menu.show();
            });
            h.addView(more, new LinearLayout.LayoutParams(dp(a, 44), dp(a, 44)));
        }
        return h;
    }

    /** The first text in a row (its label), without a leading symbol such as "↺". */
    private static CharSequence firstText(View v) {
        if (v instanceof TextView) return ((TextView) v).getText().toString().replaceFirst("^[^\\p{L}\\p{N}]+", "");
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                CharSequence s = firstText(g.getChildAt(i));
                if (s != null && s.length() > 0) return s;
            }
        }
        return v.getContentDescription();
    }

    /** Icon for a section label, picked from its words like Home Up's small header icons. */
    private static int sectionIcon(String s) {
        String l = s.toLowerCase(java.util.Locale.ROOT);
        if (l.contains("style")) return R.drawable.ic_sec_grid;
        if (l.contains("timing") || l.contains("motion")) return R.drawable.ic_sec_clock;
        if (l.contains("depth") || l.contains("wallpaper")) return R.drawable.ic_sec_layers;
        if (l.contains("behaviour") || l.contains("physics") || l.contains("falls")) return R.drawable.ic_sec_gravity;
        if (l.contains("home")) return R.drawable.ic_sec_home;
        if (l.contains("opening") || l.contains("close")) return R.drawable.ic_sec_up;
        return R.drawable.ic_sec_sparkle;
    }

    /** Small grey section label, with an icon, above a group card. */
    public static TextView sectionLabel(Context c, M3.Colors col, String s) {
        TextView t = M3.text(c, s, 15, 600, col.onSurfaceVariant);
        t.setPadding(dp(c, 20), dp(c, 28), dp(c, 8), dp(c, 10));
        t.setGravity(Gravity.CENTER_VERTICAL);
        Drawable d = c.getDrawable(sectionIcon(s)).mutate();
        d.setTint(col.onSurfaceVariant);
        int size = dp(c, 17);
        d.setBounds(0, 0, size, size);
        t.setCompoundDrawablesRelative(d, null, null, null);
        t.setCompoundDrawablePadding(dp(c, 10));
        t.setAccessibilityHeading(true);
        return t;
    }

    /**
     * One rounded card holding the rows, with thin inset dividers between them. Rows keep their
     * own background drawable (some recolour it to show a selection); only its corners change.
     */
    public static View group(Context c, M3.Colors col, List<View> rows) {
        LinearLayout g = new LinearLayout(c);
        g.setOrientation(LinearLayout.VERTICAL);
        float r = dp(c, 26);
        for (int i = 0; i < rows.size(); i++) {
            View row = rows.get(i);
            int fill = col.surfaceContainerHigh;
            if (row.getBackground() instanceof GradientDrawable) {
                GradientDrawable bg = (GradientDrawable) row.getBackground();
                bg.setCornerRadii(M3.groupRadii(r, 0, i == 0, i == rows.size() - 1));
                if (bg.getColor() != null) fill = bg.getColor().getDefaultColor();
            }
            if (i > 0) {
                View div = new View(c);
                int inset = dp(c, 20);
                div.setBackground(new LayerDrawable(new Drawable[]{new ColorDrawable(fill),
                        new InsetDrawable(new ColorDrawable(M3.alpha(col.outlineVariant, 0.6f)), inset, 0, inset, 0)}));
                g.addView(div, new LinearLayout.LayoutParams(-1, Math.max(1, dp(c, 1))));
            }
            g.addView(row, new LinearLayout.LayoutParams(-1, -2));
        }
        return g;
    }

    /**
     * A slider shown as a Home Up row: the label, with its current value in blue under it. Tapping
     * it opens a dialog holding the full slider ({@code editor}). {@code value} is the editor's own
     * value text; the row mirrors it.
     */
    public static View valueRow(Activity a, M3.Colors col, String label, View editor, TextView value) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(a, 20), dp(a, 18), dp(a, 18), dp(a, 18));
        row.setBackground(M3.rounded(col.surfaceContainerHigh, 0));
        row.addView(M3.text(a, label, 17, 600, col.onSurface));
        TextView v = M3.text(a, value.getText(), 14, 500, col.primary);
        v.setPadding(0, dp(a, 5), 0, 0);
        row.addView(v);
        row.setContentDescription(label);
        row.setStateDescription(value.getText());
        value.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int af) { }
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                v.setText(s);
                row.setStateDescription(s);
            }
        });
        editor.setBackground(null);
        row.setOnClickListener(x -> {
            M3.tick(x);
            showEditor(a, col, editor);
        });
        return row;
    }

    /** One UI style bottom dialog holding a slider, with a Done button. */
    private static void showEditor(Activity a, M3.Colors col, View editor) {
        if (editor.getParent() instanceof ViewGroup) ((ViewGroup) editor.getParent()).removeView(editor);
        Dialog d = new Dialog(a);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(a, 4), dp(a, 10), dp(a, 4), dp(a, 8));
        box.setBackground(M3.rounded(col.surfaceContainerHigh, dp(a, 28)));
        box.addView(editor, new LinearLayout.LayoutParams(-1, -2));
        TextView done = M3.text(a, "Done", 17, 600, col.primary);
        done.setGravity(Gravity.CENTER);
        done.setPadding(0, dp(a, 14), 0, dp(a, 14));
        done.setBackground(new RippleDrawable(ColorStateList.valueOf(M3.alpha(col.primary, 0.14f)), null,
                M3.rounded(0xFFFFFFFF, dp(a, 24))));
        done.setOnClickListener(x -> d.dismiss());
        LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(-1, -2);
        dl.topMargin = dp(a, 4);
        box.addView(done, dl);
        android.widget.FrameLayout frame = new android.widget.FrameLayout(a);
        int m = dp(a, 12);
        frame.setPadding(m, m, m, m);
        frame.addView(box, new android.widget.FrameLayout.LayoutParams(-1, -2));
        d.setContentView(frame);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            w.setLayout(-1, -2);
            w.setGravity(Gravity.BOTTOM);
        }
        d.setOnDismissListener(x -> frame.removeAllViews());
        d.show();
    }

    /** Home Up's master pill: a big "On"/"Off" label and a switch. Tapping anywhere toggles it. */
    public static final class MasterPill extends LinearLayout {
        private final M3.Colors col;
        private final TextView label;
        private final M3Switch sw;

        public MasterPill(Context c, M3.Colors col) {
            super(c);
            this.col = col;
            setOrientation(HORIZONTAL);
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(dp(c, 28), 0, dp(c, 20), 0);
            setMinimumHeight(dp(c, 64));
            GradientDrawable bg = M3.rounded(col.surfaceContainerHighest, dp(c, 32));
            setBackground(bg);
            label = M3.text(c, "", 20, 600, col.primary);
            addView(label, new LayoutParams(0, -2, 1f));
            sw = new M3Switch(c, col);
            addView(sw);
            OnClickListener toggle = v -> sw.toggle();
            sw.setOnClickListener(toggle);
            setOnClickListener(toggle);
            View.OnTouchListener morph = M3.morphListener(this, bg, dp(c, 32), dp(c, 20));
            setOnTouchListener((v, e) -> {
                int a = e.getActionMasked();
                if (a == android.view.MotionEvent.ACTION_DOWN) sw.setPressedLook(true);
                else if (a == android.view.MotionEvent.ACTION_UP || a == android.view.MotionEvent.ACTION_CANCEL)
                    sw.setPressedLook(false);
                return morph.onTouch(v, e);
            });
        }

        public void setListener(M3Switch.Listener l) {
            sw.setListener(on -> {
                paint(on);
                l.onChanged(on);
            });
        }

        public void set(boolean on, boolean animate) {
            sw.setOn(on, animate);
            paint(on);
        }

        private void paint(boolean on) {
            label.setText(on ? "On" : "Off");
            label.setTextColor(on ? col.primary : col.onSurfaceVariant);
            setStateDescription(on ? "On" : "Off");
        }
    }

    private static int dp(Context c, float v) {
        return Math.round(M3.dp(c, v));
    }
}
