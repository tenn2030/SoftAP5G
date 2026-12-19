package dev.muse.softap5gloop;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * In-app updater: checks GitHub Releases for a newer version, downloads
 * the APK asset, and hands it to the system installer.
 */
public final class Updater {
    private static final String API =
            "https://api.github.com/repos/tenn2030/SoftAP5G/releases/latest";
    private static final long AUTO_INTERVAL_MS = 24 * 60 * 60 * 1000L;

    private Updater() {
    }

    public static String currentVersion(Activity a) {
        try {
            PackageInfo pi = a.getPackageManager().getPackageInfo(a.getPackageName(), 0);
            return pi.versionName == null ? "0" : pi.versionName;
        } catch (Exception e) {
            return "0";
        }
    }

    /** Auto-check at most once a day; silent unless an update exists. */
    public static void autoCheck(final Activity a) {
        SharedPreferences prefs = a.getSharedPreferences("ui", Activity.MODE_PRIVATE);
        long last = prefs.getLong("update_checked_at", 0);
        if (System.currentTimeMillis() - last < AUTO_INTERVAL_MS) {
            return;
        }
        prefs.edit().putLong("update_checked_at", System.currentTimeMillis()).apply();
        check(a, false);
    }

    public static void check(final Activity a, final boolean manual) {
        final boolean ja = a.getSharedPreferences("ui", Activity.MODE_PRIVATE)
                .getBoolean("ja", true);
        if (manual) {
            Toast.makeText(a, ja ? "アップデートを確認中…" : "Checking for updates…",
                    Toast.LENGTH_SHORT).show();
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject rel = new JSONObject(fetch(API));
                    String tag = rel.optString("tag_name", "");
                    String latest = tag.startsWith("v") ? tag.substring(1) : tag;
                    String apkUrl = null;
                    JSONArray assets = rel.optJSONArray("assets");
                    if (assets != null) {
                        for (int i = 0; i < assets.length(); i++) {
                            JSONObject asset = assets.getJSONObject(i);
                            if (asset.optString("name", "").endsWith(".apk")) {
                                apkUrl = asset.optString("browser_download_url", null);
                                break;
                            }
                        }
                    }
                    final String fLatest = latest;
                    final String fUrl = apkUrl;
                    final String notes = rel.optString("body", "");
                    a.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (fUrl != null && isNewer(fLatest, currentVersion(a))) {
                                showUpdateDialog(a, ja, fLatest, notes, fUrl);
                            } else if (manual) {
                                Toast.makeText(a,
                                        ja ? "最新版です（v" + currentVersion(a) + "）"
                                                : "Up to date (v" + currentVersion(a) + ")",
                                        Toast.LENGTH_SHORT).show();
                            }
                        }
                    });
                } catch (final Exception e) {
                    if (manual) {
                        a.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                Toast.makeText(a,
                                        ja ? "確認に失敗しました" : "Update check failed",
                                        Toast.LENGTH_SHORT).show();
                            }
                        });
                    }
                }
            }
        }, "updater").start();
    }

    private static void showUpdateDialog(final Activity a, final boolean ja,
                                         final String latest, String notes,
                                         final String apkUrl) {
        String msg = (ja ? "新しいバージョン v" + latest + " があります。"
                : "Version v" + latest + " is available.");
        if (notes != null && !notes.trim().isEmpty()) {
            String trimmed = notes.trim();
            if (trimmed.length() > 600) {
                trimmed = trimmed.substring(0, 600) + "…";
            }
            msg += "\n\n" + trimmed;
        }
        new AlertDialog.Builder(a)
                .setTitle("SoftAP 5G")
                .setMessage(msg)
                .setPositiveButton(ja ? "ダウンロードして更新" : "Download & install",
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int w) {
                                download(a, ja, apkUrl);
                            }
                        })
                .setNegativeButton(ja ? "あとで" : "Later", null)
                .show();
    }

    private static void download(final Activity a, final boolean ja, final String apkUrl) {
        final TextView progress = new TextView(a);
        progress.setPadding(48, 32, 48, 32);
        progress.setText(ja ? "ダウンロード中…" : "Downloading…");
        final AlertDialog dialog = new AlertDialog.Builder(a)
                .setTitle("SoftAP 5G")
                .setView(progress)
                .setCancelable(false)
                .create();
        dialog.show();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File dir = a.getExternalFilesDir(null);
                    if (dir == null) {
                        dir = a.getCacheDir();
                    }
                    final File out = new File(dir, "update.apk");
                    HttpURLConnection conn = open(apkUrl);
                    long total = conn.getContentLengthLong();
                    InputStream in = conn.getInputStream();
                    FileOutputStream fos = new FileOutputStream(out);
                    byte[] buf = new byte[16384];
                    long done = 0;
                    int n;
                    while ((n = in.read(buf)) > 0) {
                        fos.write(buf, 0, n);
                        done += n;
                        if (total > 0) {
                            final int pct = (int) (done * 100 / total);
                            a.runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    progress.setText((ja ? "ダウンロード中… " : "Downloading… ")
                                            + pct + "%");
                                }
                            });
                        }
                    }
                    fos.close();
                    in.close();
                    a.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            dialog.dismiss();
                            install(a, ja, out);
                        }
                    });
                } catch (Exception e) {
                    a.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            dialog.dismiss();
                            Toast.makeText(a,
                                    ja ? "ダウンロードに失敗しました" : "Download failed",
                                    Toast.LENGTH_SHORT).show();
                        }
                    });
                }
            }
        }, "updater-dl").start();
    }

    private static void install(Activity a, boolean ja, File apk) {
        if (Build.VERSION.SDK_INT >= 26
                && !a.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(a,
                    ja ? "「不明なアプリのインストール」を許可してください"
                            : "Allow installing unknown apps first",
                    Toast.LENGTH_LONG).show();
            try {
                a.startActivity(new Intent(
                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + a.getPackageName())));
            } catch (Exception e) {
                // settings screen unavailable; user can allow it manually
            }
            return;
        }
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(Uri.parse("content://dev.muse.softap5gloop.apk/update.apk"),
                "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            a.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(a, ja ? "インストーラを開けませんでした"
                    : "Could not open installer", Toast.LENGTH_SHORT).show();
        }
    }

    private static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setRequestProperty("User-Agent", "SoftAP5G-updater");
        conn.setRequestProperty("Accept", "application/vnd.github+json");
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(60000);
        conn.setInstanceFollowRedirects(true);
        return conn;
    }

    private static String fetch(String url) throws Exception {
        HttpURLConnection conn = open(url);
        BufferedReader r = new BufferedReader(
                new InputStreamReader(conn.getInputStream(), "UTF-8"));
        StringBuilder sb = new StringBuilder();
        String line;
        while ((line = r.readLine()) != null) {
            sb.append(line);
        }
        r.close();
        return sb.toString();
    }

    static boolean isNewer(String latest, String current) {
        String[] l = latest.split("\\.");
        String[] c = current.split("\\.");
        int len = Math.max(l.length, c.length);
        for (int i = 0; i < len; i++) {
            int lv = i < l.length ? parseNum(l[i]) : 0;
            int cv = i < c.length ? parseNum(c[i]) : 0;
            if (lv != cv) {
                return lv > cv;
            }
        }
        return false;
    }

    private static int parseNum(String s) {
        try {
            return Integer.parseInt(s.replaceAll("[^0-9]", ""));
        } catch (Exception e) {
            return 0;
        }
    }
}
