package dev.stormovar.homeupnext.unlock;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;

/**
 * Hands the settings to the hook inside One UI Home. The hook calls
 * {@code getContentResolver().call(URI, "get", null, null)} each time the screen turns off,
 * so changes in the app apply at the next unlock, without restarting anything.
 * Read-only: nothing outside this app can change the settings.
 */
public class SettingsProvider extends ContentProvider {

    static final String AUTHORITY = "dev.stormovar.homeupnext.unlock";
    static final Uri URI = Uri.parse("content://" + AUTHORITY);
    static final String PREFS = "unlock";

    @Override
    public boolean onCreate() {
        return true;
    }

    @Override
    public Bundle call(String method, String arg, Bundle extras) {
        if (!"get".equals(method)) return null;
        Context c = getContext();
        if (c == null) return null;
        return Anim.Config.from(c.getSharedPreferences(PREFS, Context.MODE_PRIVATE)).toBundle();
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
