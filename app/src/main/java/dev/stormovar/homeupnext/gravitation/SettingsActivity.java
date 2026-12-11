package dev.stormovar.homeupnext.gravitation;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.content.res.TypedArray;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;

/** Settings: switches, sliders, a live physics preview, and a button to try it on the home screen. */
public class SettingsActivity extends Activity implements SensorEventListener {
    private SharedPreferences sp;
    private PreviewView preview;
    private Button previewButton;
    private SensorManager sensors;
    private float dp;
    private boolean dark;
    private int textColor, subColor, cardColor, accent;
    private final long[] jolts = new long[3];
    private int joltCount;
    private long lastJolt, lastToggle;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        sp = getSharedPreferences(Prefs.FILE, MODE_PRIVATE);
        sensors = (SensorManager) getSystemService(SENSOR_SERVICE);
        dp = getResources().getDisplayMetrics().density;
        dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        textColor = dark ? 0xFFF2F2F2 : 0xFF111111;
        subColor = dark ? 0xFFA0A0A0 : 0xFF6B6B6B;
        cardColor = dark ? 0xFF1C1C1E : 0xFFFFFFFF;
        accent = themeAccent();
        getWindow().setStatusBarColor(Color.TRANSPARENT);
        getWindow().getDecorView().setBackgroundColor(dark ? 0xFF000000 : 0xFFF2F2F6);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        int pad = px(16);
        col.setPadding(pad, px(56), pad, px(32));

        TextView title = text("Gravitation", 34, textColor);
        title.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, px(40), 0, px(8));
        col.addView(title);
        TextView sub = text("Shake your phone to unhinge your home screen icons.", 15, subColor);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, 0, 0, px(28));
        col.addView(sub);

        // preview
        LinearLayout pv = card();
        preview = new PreviewView(this);
        pv.addView(preview, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, px(340)));
        previewButton = new Button(this);
        previewButton.setText("Unhinge preview");
        previewButton.setOnClickListener(v -> togglePreview());
        pv.addView(previewButton);
        pv.addView(note("Shake, tilt, or touch the preview. It uses the same physics as the home screen."));
        col.addView(pv);

        col.addView(header("General"));
        LinearLayout g = card();
        g.addView(toggle("Gravitation", "Turn the whole module on or off", Prefs.ENABLED, true));
        g.addView(toggle("Shake to unhinge", "Shake again to put the icons back", Prefs.SHAKE, true));
        g.addView(toggle("Finger gravity", "While unhinged, icons are pulled toward your finger. Touches don't open apps or swipe pages until you shake again or press Home", Prefs.FINGER, true));
        g.addView(toggle("Dock icons too", "The dock gets its own little box", Prefs.DOCK, true));
        g.addView(toggle("Widgets too", "Widgets fall as big round bodies", Prefs.WIDGETS, false));
        g.addView(toggle("Spin", "Icons rotate as they roll and collide", Prefs.ROTATE, true));
        col.addView(g);

        col.addView(header("Physics"));
        LinearLayout ph = card();
        ph.addView(slider("Gravity strength", Prefs.STRENGTH, 25, 300, 100, "%"));
        ph.addView(slider("Bounciness", Prefs.BOUNCE, 0, 90, 35, "%"));
        ph.addView(slider("Friction", Prefs.FRICTION, 0, 100, 40, "%"));
        ph.addView(slider("Collision size", Prefs.SIZE, 40, 110, 72, "% of cell"));
        ph.addView(slider("Shake sensitivity", Prefs.SENSITIVITY, 1, 10, 5, ""));
        col.addView(ph);

        col.addView(header("Home screen"));
        LinearLayout h = card();
        Button tryIt = new Button(this);
        tryIt.setText("Try it on the home screen");
        tryIt.setOnClickListener(v -> tryOnHome());
        h.addView(tryIt);
        h.addView(note("Goes home and unhinges the current page. Needs Gravitation enabled in Vector with One UI Home in its scope, and One UI Home restarted once (Vector can force stop it)."));
        col.addView(h);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(col);
        setContentView(scroll);
        preview.setPrefs(Prefs.from(sp));
    }

    @Override protected void onResume() {
        super.onResume();
        Sensor acc = sensors.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (acc != null) sensors.registerListener(this, acc, SensorManager.SENSOR_DELAY_GAME);
    }

    @Override protected void onPause() {
        sensors.unregisterListener(this);
        super.onPause();
    }

    @Override public void onSensorChanged(SensorEvent e) {
        float x = e.values[0], y = e.values[1], z = e.values[2];
        preview.setSensor(x, y, getDisplay() == null ? 0 : getDisplay().getRotation());
        Prefs p = Prefs.from(sp);
        if (!p.shake) return;
        float jolt = Math.abs((float) Math.sqrt(x * x + y * y + z * z) - SensorManager.GRAVITY_EARTH);
        long now = SystemClock.uptimeMillis();
        if (jolt > p.shakeThreshold() && now - lastJolt > 90) {
            lastJolt = now;
            jolts[joltCount % jolts.length] = now;
            joltCount++;
            long oldest = jolts[joltCount % jolts.length];
            if (joltCount >= jolts.length && now - oldest < 1000 && now - lastToggle > 1500) {
                joltCount = 0;
                lastToggle = now;
                togglePreview();
            }
        }
    }

    @Override public void onAccuracyChanged(Sensor s, int a) { }

    private void togglePreview() {
        preview.toggle();
        previewButton.setText(preview.isActive() ? "Put icons back" : "Unhinge preview");
    }

    private void tryOnHome() {
        Intent home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(home);
        Context app = getApplicationContext();
        new Handler(Looper.getMainLooper()).postDelayed(() ->
                app.sendBroadcast(new Intent(Prefs.ACTION_TOGGLE).setPackage(Prefs.LAUNCHER)), 700);
    }

    // ---- small UI kit ------------------------------------------------------------------------

    private int px(float v) { return Math.round(v * dp); }

    private int themeAccent() {
        TypedArray a = obtainStyledAttributes(new int[]{android.R.attr.colorAccent});
        int c = a.getColor(0, 0xFF3E82F7);
        a.recycle();
        return c;
    }

    private TextView text(String s, float sizeSp, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sizeSp);
        t.setTextColor(color);
        return t;
    }

    private TextView header(String s) {
        TextView t = text(s, 14, accent);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setPadding(px(20), px(24), px(20), px(8));
        return t;
    }

    private TextView note(String s) {
        TextView t = text(s, 13, subColor);
        t.setPadding(px(4), px(8), px(4), px(4));
        return t;
    }

    private LinearLayout card() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cardColor);
        bg.setCornerRadius(px(26));
        l.setBackground(bg);
        l.setPadding(px(20), px(14), px(20), px(14));
        l.setClipToOutline(true);
        return l;
    }

    private View toggle(String title, String summary, String key, boolean def) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, px(10), 0, px(10));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(title, 17, textColor));
        texts.addView(text(summary, 13, subColor));
        row.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        Switch sw = new Switch(this);
        sw.setChecked(sp.getBoolean(key, def));
        sw.setOnCheckedChangeListener((b, on) -> {
            sp.edit().putBoolean(key, on).apply();
            preview.setPrefs(Prefs.from(sp));
        });
        row.setOnClickListener(v -> sw.toggle());
        row.addView(sw);
        return row;
    }

    private View slider(String title, String key, int min, int max, int def, String unit) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(0, px(10), 0, px(6));
        TextView t = text("", 17, textColor);
        l.addView(t);
        SeekBar bar = new SeekBar(this);
        bar.setMin(min);
        bar.setMax(max);
        int value = sp.getInt(key, def);
        bar.setProgress(value);
        t.setText(title + "  ·  " + value + unit);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar s, int v, boolean user) {
                t.setText(title + "  ·  " + v + unit);
                if (!user) return;
                sp.edit().putInt(key, v).apply();
                preview.setPrefs(Prefs.from(sp));
            }
            @Override public void onStartTrackingTouch(SeekBar s) { }
            @Override public void onStopTrackingTouch(SeekBar s) { }
        });
        l.addView(bar);
        return l;
    }
}
