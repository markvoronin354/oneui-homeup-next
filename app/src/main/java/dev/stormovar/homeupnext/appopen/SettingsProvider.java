package dev.stormovar.homeupnext.appopen;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

/**
 * Hands the settings to the hook inside One UI Home. The hook calls
 * {@code getContentResolver().call(URI, "get", null, null)} each time an app opens,
 * so changes in the app apply the next time an app opens, without restarting anything.
 * Read-only: nothing outside this app can change the settings.
 */
public class SettingsProvider extends ContentProvider {

    static final String AUTHORITY = "dev.stormovar.homeupnext.appopen";
    static final Uri URI = Uri.parse("content://" + AUTHORITY);
    static final String PREFS = "appopen";
    static final String LOG_FILE = "appopen-log.txt", DUMP_FILE = "appopen-dump.txt";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Context c = getContext();
        if (c == null) return null;
        if ("get".equals(method)) {
            return Config.from(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)).toBundle();
        }
        // Debug trail from the hook. Plain text only, size-capped. (No caller check: One UI Home's
        // calling package/uid didn't match on One UI 9.5, which left the log empty in v0.1.3.)
        if (arg == null || arg.length() > 300_000) return null;
        try {
            if ("log".equals(method)) {
                java.io.File f = new java.io.File(c.getFilesDir(), LOG_FILE);
                if (f.length() > 24_000) trim(f);   // keep roughly the last 150 lines
                try (java.io.FileWriter w = new java.io.FileWriter(f, true)) {
                    w.write(arg + "\n");
                }
            } else if ("dump".equals(method)) {
                try (java.io.FileWriter w = new java.io.FileWriter(new java.io.File(c.getFilesDir(), DUMP_FILE), false)) {
                    w.write(arg);
                }
            }
        } catch (java.io.IOException e) {
            Bundle err = new Bundle();
            err.putString("error", e.toString());
            return err;
        }
        Bundle ok = new Bundle();
        ok.putBoolean("ok", true);
        return ok;
    }

    private static void trim(java.io.File f) throws java.io.IOException {
        java.util.List<String> lines = java.nio.file.Files.readAllLines(f.toPath());
        int keep = Math.min(lines.size(), 120);
        java.nio.file.Files.write(f.toPath(), lines.subList(lines.size() - keep, lines.size()));
    }

    @Override
    public Cursor query(Uri uri, String[] p, String s, String[] a, String o) {
        return null;
    }

    @Override
    public String getType(Uri uri) {
        return null;
    }

    @Override
    public Uri insert(Uri uri, ContentValues v) {
        return null;
    }

    @Override
    public int delete(Uri uri, String s, String[] a) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues v, String s, String[] a) {
        return 0;
    }
}
