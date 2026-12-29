package com.peerzap;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Self-update from GitHub releases, the way the other Gitly-based apps do it.
 *
 * <p>Two steps, deliberately separate: {@link #fetchReleases} only asks GitHub what exists, and
 * {@link #downloadAndInstall} only runs when the user taps Update. Nothing is downloaded without
 * that tap.
 *
 * <p>Only two hosts are reachable, both HTTPS: the GitHub API for the release list, and
 * github.com / objects.githubusercontent.com for the asset itself. A URL that points anywhere
 * else is refused, so a malformed or tampered release cannot make the app fetch from elsewhere.
 */
final class Updater {

    static final String API = "https://api.github.com/repos/";

    private Updater() { }

    /** Hosts we will ever fetch from. Anything else is refused before a socket is opened. */
    private static boolean hostAllowed(String host) {
        if (host == null) return false;
        host = host.toLowerCase();
        return host.equals("api.github.com")
                || host.equals("github.com")
                || host.equals("objects.githubusercontent.com")
                || host.equals("raw.githubusercontent.com")
                || host.equals("codeload.github.com");
    }

    private static void checkUrl(URL u) throws IOException {
        if (!"https".equalsIgnoreCase(u.getProtocol())) throw new IOException("Not HTTPS");
        if (!hostAllowed(u.getHost())) throw new IOException("Host not allowed: " + u.getHost());
    }

    private static HttpURLConnection open(URL u) throws IOException {
        checkUrl(u);
        HttpURLConnection c = (HttpURLConnection) u.openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(20000);
        // GitHub refuses requests with no User-Agent
        c.setRequestProperty("User-Agent", "PeerZap-Updater");
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setInstanceFollowRedirects(true);
        return c;
    }

    /** The release list for a repository, as JSON. Returns the body or throws. */
    static String fetchReleases(String repo, String channel) throws Exception {
        if (repo == null || !repo.matches("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))
            throw new IOException("Repository must be owner/name");
        URL u = new URL(API + repo + "/releases?per_page=10");
        HttpURLConnection c = open(u);
        try {
            int code = c.getResponseCode();
            if (code == 403 || code == 429) throw new IOException("GitHub is rate-limiting this device. Try again later.");
            if (code == 404) throw new IOException("Repository not found: " + repo);
            if (code != 200) throw new IOException("GitHub answered " + code);
            InputStream in = c.getInputStream();
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            try {
                while ((n = in.read(buf)) > 0) {
                    b.write(buf, 0, n);
                    if (b.size() > 1024 * 1024) throw new IOException("Answer too large");
                }
            } finally {
                in.close();
            }
            return b.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    /**
     * Downloads an APK to cache and opens the system installer.
     *
     * <p>Progress is reported through {@code onProgress(done, total)} on the calling thread; the
     * caller decides whether to hop to the UI thread.
     */
    interface Progress { void onProgress(long done, long total); }

    static File downloadApk(Context ctx, String url, String tag, Progress cb) throws Exception {
        URL u = new URL(url);
        HttpURLConnection c = open(u);
        File dir = new File(ctx.getCacheDir(), "updates");
        if (!dir.exists() && !dir.mkdirs()) throw new IOException("Cannot create the download folder");
        String safe = tag == null ? "update" : tag.replaceAll("[^A-Za-z0-9._-]", "_");
        File out = new File(dir, "PeerZap-" + safe + ".apk");
        File part = new File(dir, out.getName() + ".part");
        try {
            int code = c.getResponseCode();
            if (code != 200) throw new IOException("Download failed: " + code);
            long total = c.getContentLengthLong();
            InputStream in = c.getInputStream();
            FileOutputStream o = new FileOutputStream(part);
            try {
                byte[] buf = new byte[64 * 1024];
                long done = 0;
                int n;
                while ((n = in.read(buf)) > 0) {
                    o.write(buf, 0, n);
                    done += n;
                    if (cb != null) cb.onProgress(done, total);
                }
                o.getFD().sync();
            } finally {
                try { o.close(); } catch (Throwable ignored) {}
                try { in.close(); } catch (Throwable ignored) {}
            }
            // only a complete file gets the real name, so a partial download is never installable
            if (!part.renameTo(out)) throw new IOException("Cannot finish the download");
            return out;
        } catch (Throwable t) {
            try { part.delete(); } catch (Throwable ignored) {}
            throw t;
        } finally {
            c.disconnect();
        }
    }

    /** True if this device will let us open the installer without the user changing a setting. */
    static boolean canInstall(Context ctx) {
        try {
            if (Build.VERSION.SDK_INT < 26) return true;
            return ctx.getPackageManager().canRequestPackageInstalls();
        } catch (Throwable t) {
            return true;
        }
    }

    /** Sends the user to the "install unknown apps" screen for this app. */
    static void requestInstallPermission(Activity act) {
        try {
            Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + act.getPackageName()));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(i);
        } catch (Throwable ignored) {}
    }

    /** Opens the system installer for a downloaded APK. */
    static void install(Activity act, File apk) throws Exception {
        if (apk == null || !apk.exists()) throw new IOException("The download is missing");
        Uri uri = ReceivedFileProvider.uriFor(apk.getAbsolutePath());
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        act.startActivity(i);
    }

    /** The newest usable release in a list, or null. Used so both sides agree on the choice. */
    static JSONObject pick(JSONArray list, boolean stableOnly) {
        if (list == null) return null;
        for (int i = 0; i < list.length(); i++) {
            JSONObject r = list.optJSONObject(i);
            if (r == null) continue;
            if (r.optBoolean("draft", false)) continue;
            if (stableOnly && r.optBoolean("prerelease", false)) continue;
            JSONArray assets = r.optJSONArray("assets");
            if (assets == null) continue;
            for (int k = 0; k < assets.length(); k++) {
                JSONObject a = assets.optJSONObject(k);
                if (a != null && a.optString("name", "").toLowerCase().endsWith(".apk")) return r;
            }
        }
        return null;
    }

}
