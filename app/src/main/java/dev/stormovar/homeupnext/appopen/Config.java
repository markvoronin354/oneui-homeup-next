package dev.stormovar.homeupnext.appopen;

import android.content.SharedPreferences;
import android.os.Bundle;

/**
 * Settings shared between the module app and the hook inside One UI Home.
 * The hook reads them through {@link SettingsProvider} each time an app is opened.
 */
final class Config {

    boolean enabled = true;
    /** Blur of the home screen icons when an app is fully open, in dp. */
    float blur = 0.24f;         // stored as dp / 100 so sliders can use percent steps
    /** How far the home screen zooms in behind the app: 0.10 = 10 % larger. */
    float zoom = 0.04f;
    /** How hard the icons around the opened app fly outward. 1 = as in the concept. */
    float push = 1f;
    /** Overall speed multiplier; 1 = concept timing. */
    float speed = 1f;
    /** Bounce when the home screen settles back. 0 = none, 1 = lots. */
    float bounce = 0.35f;
    /** Also blur the wallpaper (window background blur). */
    boolean wallpaperBlur = true;
    /** Also push the wallpaper back (wallpaper zoom, like Pixel's launcher). */
    boolean wallpaperZoom = false;
    boolean debug = false;
    /** Open/close style, {@link StyleMath#DEPTH} (the original) by default. */
    int style = StyleMath.DEPTH;

    static final int OPEN_MS = 340;

    /**
     * Outward push of an icon at distance {@code d} from the opened app's icon, as a fraction of
     * the screen width {@code w}. Fitted to the concept recording: an icon ~0.66 screen widths
     * away moves ~0.4 widths, one ~1.6 widths away moves ~0.13. The opened icon itself stays.
     */
    float pushAt(float d, float w, float iconSize) {
        if (d < iconSize * 0.5f || w <= 0) return 0f;
        return push * 0.9f * w * (float) Math.exp(-d / (0.85f * w));
    }

    float blurDp() {
        return blur * 100f;
    }

    long openMs() {
        return Math.round(OPEN_MS / Math.max(0.2f, speed));
    }

    /** Spring for the return to the home screen. */
    float closeDamping() {
        return 1f - 0.55f * Math.max(0f, Math.min(1f, bounce));
    }

    float closeStiffness() {
        return 620f * speed * speed;   // settles in ~350 ms, like the concept
    }

    static Config from(SharedPreferences p) {
        Config c = new Config();
        c.enabled = p.getBoolean("enabled", c.enabled);
        c.blur = p.getFloat("blur", c.blur);
        c.zoom = p.getFloat("zoom", c.zoom);
        c.push = p.getFloat("push", c.push);
        c.speed = p.getFloat("speed", c.speed);
        c.bounce = p.getFloat("bounce", c.bounce);
        c.wallpaperBlur = p.getBoolean("wallpaperBlur", c.wallpaperBlur);
        c.wallpaperZoom = p.getBoolean("wallpaperZoom", c.wallpaperZoom);
        c.debug = p.getBoolean("debug", c.debug);
        c.style = p.getInt("style", c.style);
        return c;
    }

    static Config from(Bundle b) {
        Config c = new Config();
        c.enabled = b.getBoolean("enabled", c.enabled);
        c.blur = b.getFloat("blur", c.blur);
        c.zoom = b.getFloat("zoom", c.zoom);
        c.push = b.getFloat("push", c.push);
        c.speed = b.getFloat("speed", c.speed);
        c.bounce = b.getFloat("bounce", c.bounce);
        c.wallpaperBlur = b.getBoolean("wallpaperBlur", c.wallpaperBlur);
        c.wallpaperZoom = b.getBoolean("wallpaperZoom", c.wallpaperZoom);
        c.debug = b.getBoolean("debug", c.debug);
        c.style = b.getInt("style", c.style);
        return c;
    }

    Bundle toBundle() {
        Bundle b = new Bundle();
        b.putBoolean("enabled", enabled);
        b.putFloat("blur", blur);
        b.putFloat("zoom", zoom);
        b.putFloat("push", push);
        b.putFloat("speed", speed);
        b.putFloat("bounce", bounce);
        b.putBoolean("wallpaperBlur", wallpaperBlur);
        b.putBoolean("wallpaperZoom", wallpaperZoom);
        b.putBoolean("debug", debug);
        b.putInt("style", style);
        return b;
    }

    void save(SharedPreferences p) {
        p.edit().putBoolean("enabled", enabled).putFloat("blur", blur).putFloat("zoom", zoom).putFloat("push", push)
                .putFloat("speed", speed).putFloat("bounce", bounce)
                .putBoolean("wallpaperBlur", wallpaperBlur).putBoolean("wallpaperZoom", wallpaperZoom)
                .putBoolean("debug", debug).putInt("style", style).apply();
    }
}
