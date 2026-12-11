package dev.stormovar.homeupnext.cylinder;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/**
 * Hands settings and effect scripts to the hook inside One UI Home, and keeps its debug log and
 * script errors. Read-only for settings: nothing outside this app can change them.
 */
public class SettingsProvider extends ContentProvider {

    static final String AUTHORITY = "dev.stormovar.homeupnext.cylinder";
    static final Uri URI = Uri.parse("content://" + AUTHORITY);
    static final String PREFS = "cylinder";
    static final String LOG_FILE = "cylinder-log.txt", DUMP_FILE = "cylinder-dump.txt", ERROR_FILE = "cylinder-errors.txt";
    static final String SCRIPTS = "cylinder";

    @Override
    public boolean onCreate() {
        return true;
    }

    /** Effect script source from the app's assets, e.g. "rweichler/include/cube.lua". */
    static String readScript(Context c, String path) {
        if (path == null || path.contains("..") || !path.endsWith(".lua")) return null;
        try (InputStream in = c.getAssets().open(SCRIPTS + "/" + path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            return null;
        }
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        Context c = getContext();
        if (c == null) return null;
        if ("get".equals(method)) {
            return Config.from(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)).toBundle();
        }
        if ("file".equals(method)) {
            String s = readScript(c, arg);
            if (s == null) return null;
            Bundle b = new Bundle();
            b.putString("text", s);
            return b;
        }
        // Debug trail and script errors from the hook. Plain text only, size-capped.
        if (arg == null || arg.length() > 300_000) return null;
        try {
            if ("log".equals(method)) {
                File f = new File(c.getFilesDir(), LOG_FILE);
                if (f.length() > 24_000) trim(f, 120);
                try (FileWriter w = new FileWriter(f, true)) {
                    w.write(arg + "\n");
                }
            } else if ("dump".equals(method)) {
                try (FileWriter w = new FileWriter(new File(c.getFilesDir(), DUMP_FILE), false)) {
                    w.write(arg);
                }
            } else if ("error".equals(method)) {
                File f = new File(c.getFilesDir(), ERROR_FILE);
                if (f.length() > 16_000) trim(f, 40);
                try (FileWriter w = new FileWriter(f, true)) {
                    w.write(arg.replace('\n', ' ') + "\n");
                }
            }
        } catch (IOException e) {
            Bundle err = new Bundle();
            err.putString("error", e.toString());
            return err;
        }
        Bundle ok = new Bundle();
        ok.putBoolean("ok", true);
        return ok;
    }

    private static void trim(File f, int keepLines) throws IOException {
        List<String> lines = Files.readAllLines(f.toPath());
        int keep = Math.min(lines.size(), keepLines);
        Files.write(f.toPath(), lines.subList(lines.size() - keep, lines.size()));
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
