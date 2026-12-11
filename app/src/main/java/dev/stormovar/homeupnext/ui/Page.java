package dev.stormovar.homeupnext.ui;

import android.app.Activity;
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
        return h;
    }

    /** Small grey section label above a group card. */
    public static TextView sectionLabel(Context c, M3.Colors col, String s) {
        TextView t = M3.text(c, s, 15, 600, col.onSurfaceVariant);
        t.setPadding(dp(c, 22), dp(c, 28), dp(c, 8), dp(c, 10));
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
            GradientDrawable bg = M3.rounded(col.surfaceContainerHigh, dp(c, 32));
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
