package com.mohmed.earthcraft;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;

/**
 * Keeps the bundled game copy fresh without a new APK.
 *
 * The APK always ships a working copy in assets/ (instant open, works offline).
 * On every launch, in the background, we read version.json from the game hosting.
 * If it is newer than what we have, the files are downloaded into a "pending"
 * folder and swapped in at the start of the next launch, so the player closes
 * and reopens the app to get the edit.
 */
final class Updater {

    static final String TAG = "ECAPP";

    /** Where the live game is hosted (GitHub Pages of the MADO repo). */
    static final String DEFAULT_BASE = "https://ahmdtamrahmdsyd-prog.github.io/MADO/";

    /** Files we bundle and keep in sync (index.html is always the game page). */
    static final String[] KNOWN_FILES = {
            "index.html", "loading-screen.png", "sw.js",
            "performance.js", "earthcraft-worker.js", "lang-en.json"
    };

    private static final String PREF = "ecupd";
    private static final String P_BASE = "base";
    private static final String P_LAST_CHECK = "last_check";

    private Updater() {}

    static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    static String base(Context c) {
        String b = prefs(c).getString(P_BASE, DEFAULT_BASE);
        if (!b.endsWith("/")) b = b + "/";
        return b;
    }

    /** Test hook: adb shell am start -e ec_base http://10.0.2.2:8080/ */
    static void setBaseFromIntent(Context c, Intent intent) {
        if (intent == null) return;
        String b = intent.getStringExtra("ec_base");
        if (b == null || b.trim().isEmpty()) return;
        b = b.trim();
        if (!b.endsWith("/")) b = b + "/";
        prefs(c).edit().putString(P_BASE, b).apply();
        Log.i(TAG, "EC: base=" + b);
    }

    static File liveDir(Context c) {
        return new File(c.getFilesDir(), "live");
    }

    static File pendingDir(Context c) {
        return new File(c.getFilesDir(), "pending");
    }

    static boolean liveReady(Context c) {
        return new File(liveDir(c), "index.html").isFile()
                && new File(liveDir(c), "version.txt").isFile();
    }

    /** "live" when a downloaded copy is in use, "assets" for the copy shipped in the APK. */
    static String activeKind(Context c) {
        return liveReady(c) ? "live" : "assets";
    }

    static String activeVersion(Context c) {
        try {
            if (liveReady(c)) return readText(new File(liveDir(c), "version.txt")).trim();
            return readText(c.getAssets().open("version.txt")).trim();
        } catch (Throwable t) {
            return "";
        }
    }

    /** Called before the page is loaded: put a downloaded copy in place if one is waiting. */
    static void applyPending(Context c) {
        File pending = pendingDir(c);
        if (!new File(pending, "index.html").isFile() || !new File(pending, "version.txt").isFile()) return;
        File live = liveDir(c);
        File old = new File(c.getFilesDir(), "live_old");
        deleteTree(old);
        try {
            if (live.exists() && !live.renameTo(old)) deleteTree(live);
            if (!pending.renameTo(live)) {
                deleteTree(live);
                if (!pending.renameTo(live)) throw new Exception("rename failed");
            }
            deleteTree(old);
            Log.i(TAG, "EC: applied pending version " + activeVersion(c));
        } catch (Throwable t) {
            Log.w(TAG, "EC: apply pending failed " + t);
        }
    }

    /** Told on the main thread when a newer copy is downloaded and ready to use. */
    interface Listener { void onUpdateReady(String version); }

    static void checkAsync(final Context c) {
        checkAsync(c, null);
    }

    static void checkAsync(final Context c, final Listener listener) {
        final Context app = c.getApplicationContext();
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                String ready = null;
                try {
                    ready = check(app);
                } catch (Throwable e) {
                    Log.w(TAG, "EC: check failed " + e);
                }
                if (ready != null && listener != null) {
                    final String v = ready;
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                        @Override public void run() { listener.onUpdateReady(v); }
                    });
                }
            }
        });
        t.setDaemon(true);
        t.start();
    }

    /** Returns the version that is downloaded and ready to use, or null. */
    private static String check(Context c) {
        final String base = base(c);
        final String current = activeVersion(c);
        prefs(c).edit().putLong(P_LAST_CHECK, System.currentTimeMillis()).apply();

        // 1) what the hosting says it has
        String remote = "";
        List<String[]> manifestFiles = null;
        byte[] manifest = httpGet(base + "version.json?ts=" + System.currentTimeMillis(), 15000);
        if (manifest != null) {
            try {
                JSONObject o = new JSONObject(new String(manifest, StandardCharsets.UTF_8));
                String v = o.optString("version", "");
                JSONArray arr = o.optJSONArray("files");
                if (!v.isEmpty() && arr != null && arr.length() > 0) {
                    List<String[]> list = new ArrayList<>();
                    boolean hasIndex = false;
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject f = arr.optJSONObject(i);
                        if (f == null) continue;
                        String name = safeName(f.optString("name", ""));
                        if (name == null) continue;
                        if (name.equals("index.html")) hasIndex = true;
                        list.add(new String[]{name, f.optString("sha256", "")});
                    }
                    if (hasIndex) {
                        remote = v;
                        manifestFiles = list;
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "EC: version.json unusable: " + t);
            }
        }
        if (!remote.isEmpty() && remote.equals(current)) {
            Log.i(TAG, "EC: up to date " + remote);
            return null;
        }

        // 2) the page itself decides: compare its hash with the copy we run
        byte[] page = httpGet(base + "index.html?ts=" + System.currentTimeMillis(), 60000);
        if (page == null || page.length < 1000) {
            Log.i(TAG, "EC: hosting unreachable, keeping " + current);
            return null;
        }
        String hash = sha256(page);
        if (hash.equals(current)) {
            Log.i(TAG, "EC: up to date " + hash);
            return null;
        }

        // 3) use the manifest only when it describes exactly this page
        List<String[]> files;
        if (manifestFiles != null && hash.equals(remote)) {
            files = manifestFiles;
        } else {
            files = new ArrayList<>();
            files.add(new String[]{"index.html", hash});
            for (String n : KNOWN_FILES) if (!n.equals("index.html")) files.add(new String[]{n, ""});
        }

        if (new File(pendingDir(c), "version.txt").isFile()) {
            try {
                String pv = readText(new File(pendingDir(c), "version.txt")).trim();
                if (pv.equals(hash)) {
                    Log.i(TAG, "EC: " + hash + " already downloaded and ready");
                    return hash;
                }
            } catch (Throwable ignored) { }
        }

        Log.i(TAG, "EC: downloading " + current + " -> " + hash);
        File tmp = new File(c.getCacheDir(), "dl");
        deleteTree(tmp);
        if (!tmp.mkdirs()) {
            Log.w(TAG, "EC: cannot create download folder");
            return null;
        }
        for (String[] f : files) {
            String name = f[0];
            String want = f[1];
            byte[] data = name.equals("index.html")
                    ? page
                    : httpGet(base + name + "?ts=" + System.currentTimeMillis(), 180000);
            if (data == null || data.length == 0) {
                Log.w(TAG, "EC: download failed " + name + ", keeping " + current);
                deleteTree(tmp);
                return null;
            }
            if (want != null && !want.isEmpty() && !want.equalsIgnoreCase(sha256(data))) {
                Log.w(TAG, "EC: hash mismatch " + name + ", keeping " + current);
                deleteTree(tmp);
                return null;
            }
            writeFile(new File(tmp, name), data);
        }
        writeFile(new File(tmp, "version.txt"), hash.getBytes(StandardCharsets.UTF_8));

        File pending = pendingDir(c);
        deleteTree(pending);
        if (!tmp.renameTo(pending)) {
            deleteTree(pending);
            if (!tmp.renameTo(pending)) {
                Log.w(TAG, "EC: could not store update");
                return null;
            }
        }
        Log.i(TAG, "EC: update " + hash + " downloaded and ready");
        return hash;
    }

    private static String safeName(String n) {
        if (n == null) return null;
        n = n.trim();
        if (n.isEmpty() || n.length() > 120) return null;
        if (n.contains("/") || n.contains("\\") || n.contains("..")) return null;
        return n;
    }

    static byte[] httpGet(String url, int timeoutMs) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(timeoutMs);
            conn.setInstanceFollowRedirects(true);
            conn.setRequestProperty("Cache-Control", "no-cache, no-store, max-age=0");
            conn.setRequestProperty("Pragma", "no-cache");
            conn.setRequestProperty("User-Agent", "EarthCraftApp");
            int code = conn.getResponseCode();
            if (code != 200) {
                Log.i(TAG, "EC: " + code + " " + url);
                return null;
            }
            InputStream in = conn.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int r;
            while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
            in.close();
            return out.toByteArray();
        } catch (Throwable t) {
            Log.i(TAG, "EC: net error " + url + " " + t);
            return null;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    static String sha256(byte[] data) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(data);
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    private static String readText(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int r;
        while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
        in.close();
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String readText(File f) throws Exception {
        java.io.FileInputStream in = new java.io.FileInputStream(f);
        return readText(in);
    }

    static void writeFile(File f, byte[] data) {
        try {
            File parent = f.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();
            OutputStream out = new FileOutputStream(f);
            out.write(data);
            out.close();
        } catch (Throwable t) {
            Log.w(TAG, "EC: write failed " + f + " " + t);
        }
    }

    static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        if (!f.delete()) Log.w(TAG, "EC: cannot delete " + f);
    }
}
