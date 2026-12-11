package dev.stormovar.homeupnext.cylinder;

import android.content.SharedPreferences;
import android.os.Bundle;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Settings shared between the module app and the hook inside One UI Home, which reads them through
 * {@link SettingsProvider} whenever the home screen comes back to the front.
 */
final class Config {

    static final String DEFAULT_EFFECT = "rweichler/Cube (inside)";

    boolean enabled = true;
    /** Effects in the order they are combined, as "folder/name" (Cylinder Reborn's naming). */
    List<String> effects = new ArrayList<>(Arrays.asList(DEFAULT_EFFECT));
    /** Pick one of the selected effects at random for each swipe (Cylinder's "Randomize"). */
    boolean random = false;
    /** Also animate the Apps screen pages. */
    boolean appsScreen = false;
    boolean debug = false;

    /** Changes when the scripts to load change. */
    String engineKey() {
        return random + "|" + String.join("\n", effects);
    }

    private static List<String> split(String s) {
        List<String> out = new ArrayList<>();
        if (s == null) return out;
        for (String p : s.split("\n")) if (!p.trim().isEmpty()) out.add(p.trim());
        return out;
    }

    static Config from(SharedPreferences p) {
        Config c = new Config();
        c.enabled = p.getBoolean("enabled", c.enabled);
        if (p.contains("effects")) c.effects = split(p.getString("effects", ""));
        c.random = p.getBoolean("random", c.random);
        c.appsScreen = p.getBoolean("appsScreen", c.appsScreen);
        c.debug = p.getBoolean("debug", c.debug);
        return c;
    }

    static Config from(Bundle b) {
        Config c = new Config();
        c.enabled = b.getBoolean("enabled", c.enabled);
        if (b.containsKey("effects")) c.effects = split(b.getString("effects"));
        c.random = b.getBoolean("random", c.random);
        c.appsScreen = b.getBoolean("appsScreen", c.appsScreen);
        c.debug = b.getBoolean("debug", c.debug);
        return c;
    }

    Bundle toBundle() {
        Bundle b = new Bundle();
        b.putBoolean("enabled", enabled);
        b.putString("effects", String.join("\n", effects));
        b.putBoolean("random", random);
        b.putBoolean("appsScreen", appsScreen);
        b.putBoolean("debug", debug);
        return b;
    }

    void save(SharedPreferences p) {
        p.edit().putBoolean("enabled", enabled).putString("effects", String.join("\n", effects))
                .putBoolean("random", random).putBoolean("appsScreen", appsScreen)
                .putBoolean("debug", debug).apply();
    }
}
