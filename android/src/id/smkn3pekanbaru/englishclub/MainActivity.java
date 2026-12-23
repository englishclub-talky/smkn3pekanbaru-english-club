package id.smkn3pekanbaru.englishclub;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.ActivityNotFoundException;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

public class MainActivity extends Activity {

    private static final String BASE_URL = "https://englishclub-talky.github.io/smkn3pekanbaru-english-club/";
    private static final String URL_ADMIN = BASE_URL + "admin.html";
    private static final String URL_BOARD = BASE_URL + "index.html";
    private static final String APP_VERSION = "0.3.0-beta";
    private static final String UPDATE_API = "https://api.github.com/repos/englishclub-talky/smkn3pekanbaru-english-club/releases?per_page=20";
    private static final String PREFS = "ec_update";
    private static final String KEY_CHANNEL = "channel";
    private static final String KEY_SKIPPED = "skipped_version";
    private static final String CHANNEL_STABLE = "stable";
    private static final String CHANNEL_BETA = "beta";

    private static final int REQ_CAMERA_WEB = 41;

    private static final int COL_BG = 0xFF0F172A;
    private static final int COL_CARD = 0xFF1E293B;
    private static final int COL_ACTIVE = 0xFF60A5FA;
    private static final int COL_MUTED = 0xFF94A3B8;
    private static final int COL_UPDATE = 0xFFF59E0B;

    private WebView web;
    private TextView tabPoints;
    private TextView tabBoard;
    private TextView tabUpdate;
    private String currentTab = "admin";
    private PermissionRequest pendingPermission;

    private boolean updateBusy = false;
    private UpdateInfo pendingRelease;

    private static class UpdateInfo {
        String version;
        String downloadUrl;
        String notes;
        String htmlUrl;
        long size;
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(COL_BG);
        getWindow().setNavigationBarColor(COL_CARD);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(COL_BG);

        web = new WebView(this);
        web.setBackgroundColor(COL_BG);
        web.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setUserAgentString(s.getUserAgentString() + " EnglishClubApp/" + APP_VERSION);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String host = uri.getHost() == null ? "" : uri.getHost();
                if (host.endsWith("github.io") || host.endsWith("google.com") || host.endsWith("googleusercontent.com")) {
                    return false;
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, uri));
                } catch (ActivityNotFoundException e) {
                    Toast.makeText(MainActivity.this, "Tidak ada aplikasi untuk membuka link ini.", Toast.LENGTH_SHORT).show();
                }
                return true;
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) {
                    showOffline(request.getUrl().toString());
                }
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(PermissionRequest request) {
                boolean wantsCamera = false;
                for (String r : request.getResources()) {
                    if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r)) {
                        wantsCamera = true;
                    }
                }
                if (!wantsCamera) {
                    request.deny();
                    return;
                }
                if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                    request.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
                } else {
                    if (pendingPermission != null) {
                        try { pendingPermission.deny(); } catch (Exception ignored) { }
                    }
                    pendingPermission = request;
                    requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAMERA_WEB);
                }
            }

            @Override
            public void onPermissionRequestCanceled(PermissionRequest request) {
                if (pendingPermission == request) {
                    pendingPermission = null;
                }
            }
        });

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(COL_CARD);
        bar.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(58)));
        bar.setPadding(dp(8), dp(6), dp(8), dp(6));

        tabPoints = makeTab("admin", "\uD83D\uDCF7  Poin");
        tabBoard = makeTab("board", "\uD83C\uDFC6  Peringkat");
        tabUpdate = makeTab("update", "\u2B06  Update");
        bar.addView(tabPoints);
        bar.addView(tabBoard);
        bar.addView(tabUpdate);

        root.addView(web);
        root.addView(bar);
        setContentView(root);

        selectTab("admin");
        checkForUpdate(false);
    }

    private TextView makeTab(final String tag, String label) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setClickable(true);
        tv.setFocusable(true);
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if ("update".equals(tag)) {
                    checkForUpdate(true);
                } else {
                    selectTab(tag);
                }
            }
        });
        return tv;
    }

    private void selectTab(String tag) {
        boolean admin = "admin".equals(tag);
        if (admin == "admin".equals(currentTab) && web.getUrl() != null) {
            // Tab yang sama tidak perlu dimuat ulang.
            return;
        }
        currentTab = admin ? "admin" : "board";
        tabPoints.setTextColor(admin ? COL_ACTIVE : COL_MUTED);
        tabBoard.setTextColor(admin ? COL_MUTED : COL_ACTIVE);
        web.loadUrl(admin ? URL_ADMIN : URL_BOARD);
    }

    /* ============================ UPDATE APLIKASI ============================ */

    private SharedPreferences updatePrefs() {
        return getSharedPreferences(PREFS, MODE_PRIVATE);
    }

    private String getChannel() {
        String c = updatePrefs().getString(KEY_CHANNEL, CHANNEL_STABLE);
        return CHANNEL_BETA.equals(c) ? CHANNEL_BETA : CHANNEL_STABLE;
    }

    private void setChannel(String channel) {
        updatePrefs().edit().putString(KEY_CHANNEL, channel).apply();
    }

    private void toggleChannel() {
        setChannel(CHANNEL_BETA.equals(getChannel()) ? CHANNEL_STABLE : CHANNEL_BETA);
    }

    private static String channelLabel(String channel) {
        return CHANNEL_BETA.equals(channel) ? "Beta" : "Stabil";
    }

    private String getSkippedVersion() {
        return updatePrefs().getString(KEY_SKIPPED, "");
    }

    private void setSkippedVersion(String version) {
        updatePrefs().edit().putString(KEY_SKIPPED, version == null ? "" : version).apply();
    }

    private void checkForUpdate(final boolean manual) {
        if (updateBusy) return;
        updateBusy = true;
        if (manual) {
            tabUpdate.setTextColor(COL_UPDATE);
            Toast.makeText(this, "Memeriksa update...", Toast.LENGTH_SHORT).show();
        }
        final String channel = getChannel();
        new Thread(new Runnable() {
            @Override
            public void run() {
                UpdateInfo found = null;
                String error = null;
                try {
                    found = fetchLatestUpdate(channel);
                } catch (Exception e) {
                    error = e.getMessage();
                }
                // Versi yang sudah ditolak lewat tombol "Nanti" tidak ditawarkan lagi otomatis.
                if (!manual && found != null && found.version.equals(getSkippedVersion())) {
                    found = null;
                }
                final UpdateInfo info = found;
                final String err = error;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        updateBusy = false;
                        tabUpdate.setTextColor(COL_MUTED);
                        if (isFinishing() || isDestroyed()) return;
                        if (info != null) {
                            showUpdateDialog(info, channel);
                        } else if (manual) {
                            if (err != null) {
                                showMessage("Gagal cek update", "Tidak bisa menghubungi server update. Periksa internet lalu coba lagi.");
                            } else {
                                showUpToDateDialog(channel);
                            }
                        }
                    }
                });
            }
        }, "update-check").start();
    }

    private UpdateInfo fetchLatestUpdate(String channel) throws Exception {
        boolean allowBeta = CHANNEL_BETA.equals(channel);
        String json = httpGet(UPDATE_API);
        JSONArray releases = new JSONArray(json);
        UpdateInfo best = null;
        for (int i = 0; i < releases.length(); i++) {
            JSONObject rel = releases.getJSONObject(i);
            if (rel.optBoolean("draft", false)) continue;
            String version = normalizeVersion(rel.optString("tag_name", ""));
            if (version.length() == 0) continue;
            boolean preRelease = rel.optBoolean("prerelease", false) || version.indexOf('-') >= 0;
            if (!allowBeta && preRelease) continue; // saluran Stabil hanya menerima rilis final
            if (compareVersions(version, APP_VERSION) <= 0) continue;

            JSONArray assets = rel.optJSONArray("assets");
            if (assets == null) continue;
            String apkUrl = null;
            long apkSize = 0;
            for (int j = 0; j < assets.length(); j++) {
                JSONObject asset = assets.getJSONObject(j);
                String name = asset.optString("name", "");
                if (name.toLowerCase(Locale.US).endsWith(".apk")) {
                    apkUrl = asset.optString("browser_download_url", "");
                    apkSize = asset.optLong("size", 0);
                    break;
                }
            }
            if (apkUrl == null || apkUrl.length() == 0) continue;

            if (best == null || compareVersions(version, best.version) > 0) {
                best = new UpdateInfo();
                best.version = version;
                best.downloadUrl = apkUrl;
                best.notes = rel.optString("body", "");
                best.htmlUrl = rel.optString("html_url", "");
                best.size = apkSize;
            }
        }
        return best;
    }

    private static String normalizeVersion(String raw) {
        String v = raw == null ? "" : raw.trim();
        if (v.startsWith("v") || v.startsWith("V")) v = v.substring(1);
        return v;
    }

    private static String coreOf(String version) {
        String v = normalizeVersion(version);
        int cut = v.length();
        int dash = v.indexOf('-');
        int plus = v.indexOf('+');
        if (dash >= 0 && dash < cut) cut = dash;
        if (plus >= 0 && plus < cut) cut = plus;
        return v.substring(0, cut);
    }

    private static String suffixOf(String version) {
        String v = normalizeVersion(version);
        int dash = v.indexOf('-');
        if (dash < 0) return "";
        String suffix = v.substring(dash + 1);
        int plus = suffix.indexOf('+');
        if (plus >= 0) suffix = suffix.substring(0, plus);
        return suffix;
    }

    private static int[] parseNumbers(String core) {
        String[] parts = core.split("\\.");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            String digits = parts[i].replaceAll("[^0-9].*$", "");
            try {
                out[i] = digits.length() == 0 ? 0 : Integer.parseInt(digits);
            } catch (NumberFormatException e) {
                out[i] = 0;
            }
        }
        return out;
    }

    private static int compareVersions(String a, String b) {
        int[] pa = parseNumbers(coreOf(a));
        int[] pb = parseNumbers(coreOf(b));
        int n = Math.max(pa.length, pb.length);
        for (int i = 0; i < n; i++) {
            int x = i < pa.length ? pa[i] : 0;
            int y = i < pb.length ? pb[i] : 0;
            if (x != y) return x < y ? -1 : 1;
        }
        String preA = suffixOf(a);
        String preB = suffixOf(b);
        boolean pre1 = preA.length() > 0;
        boolean pre2 = preB.length() > 0;
        if (pre1 != pre2) return pre1 ? -1 : 1; // rilis tanpa akhiran lebih baru dari beta
        return preA.compareToIgnoreCase(preB);
    }

    private static HttpURLConnection openConnection(String urlStr) throws Exception {
        String current = urlStr;
        for (int i = 0; i < 6; i++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(current).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(15000);
            conn.setReadTimeout(25000);
            conn.setRequestProperty("User-Agent", "EnglishClubApp/" + APP_VERSION);
            conn.setRequestProperty("Accept", "*/*");
            int code = conn.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.length() == 0) throw new IOException("Redirect tanpa lokasi.");
                if (loc.startsWith("/")) {
                    URL base = new URL(current);
                    loc = base.getProtocol() + "://" + base.getHost() + loc;
                }
                current = loc;
                continue;
            }
            return conn;
        }
        throw new IOException("Terlalu banyak redirect.");
    }

    private static String httpGet(String urlStr) throws Exception {
        HttpURLConnection conn = openConnection(urlStr);
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
            InputStream in = conn.getInputStream();
            StringBuilder sb = new StringBuilder();
            BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) sb.append(line).append('\n');
            reader.close();
            return sb.toString();
        } finally {
            conn.disconnect();
        }
    }

    private void showUpdateDialog(final UpdateInfo info, final String channel) {
        if (isFinishing()) return;
        String sizeText = info.size > 0
                ? String.format(Locale.US, "%.0f KB", info.size / 1024.0)
                : "";
        String notes = info.notes == null ? "" : info.notes.trim();
        if (notes.length() > 700) notes = notes.substring(0, 700) + "...";
        boolean beta = info.version.indexOf('-') >= 0;
        StringBuilder msg = new StringBuilder();
        msg.append("Versi terpasang: ").append(APP_VERSION).append("\n");
        msg.append("Versi baru: ").append(info.version);
        if (sizeText.length() > 0) msg.append(" (").append(sizeText).append(")");
        msg.append("\nSaluran: ").append(channelLabel(channel));
        if (notes.length() > 0) msg.append("\n\n").append(notes);
        String other = CHANNEL_BETA.equals(channel) ? "Stabil" : "Beta";
        new AlertDialog.Builder(this)
                .setTitle(beta ? "Update beta tersedia" : "Update tersedia")
                .setMessage(msg.toString())
                .setPositiveButton("Perbarui", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        startUpdate(info);
                    }
                })
                .setNeutralButton("Ganti ke " + other, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        toggleChannel();
                        checkForUpdate(true);
                    }
                })
                .setNegativeButton("Nanti", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        setSkippedVersion(info.version);
                    }
                })
                .show();
    }

    private void showUpToDateDialog(final String channel) {
        if (isFinishing()) return;
        String other = CHANNEL_BETA.equals(channel) ? "Stabil" : "Beta";
        String info = CHANNEL_BETA.equals(channel)
                ? "Beta: rilis uji ikut ditawarkan."
                : "Stabil: hanya rilis final yang ditawarkan.";
        String msg = "Kamu memakai versi " + APP_VERSION + ".\nSaluran update: " + channelLabel(channel) + ".\n" + info;
        new AlertDialog.Builder(this)
                .setTitle("Sudah terbaru")
                .setMessage(msg)
                .setPositiveButton("OK", null)
                .setNeutralButton("Ganti ke " + other, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        toggleChannel();
                        checkForUpdate(true);
                    }
                })
                .show();
    }

    private void startUpdate(UpdateInfo info) {
        if (!getPackageManager().canRequestPackageInstalls()) {
            pendingRelease = info;
            Toast.makeText(this, "Izinkan pemasangan dari aplikasi ini, lalu kembali.", Toast.LENGTH_LONG).show();
            try {
                Intent i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName()));
                startActivity(i);
            } catch (Exception e) {
                pendingRelease = null;
                showMessage("Izin diperlukan", "Buka Pengaturan > Aplikasi > English Club SMKN 3 > Izinkan pemasangan aplikasi tak dikenal.");
            }
            return;
        }
        downloadAndInstall(info);
    }

    private void downloadAndInstall(final UpdateInfo info) {
        if (updateBusy) return;
        updateBusy = true;
        final ProgressDialog progress = new ProgressDialog(this);
        progress.setTitle("Mengunduh update");
        progress.setMessage("Versi " + info.version);
        progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        progress.setIndeterminate(true);
        progress.setCancelable(false);
        progress.show();

        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final File target = new File(getCacheDir(), ApkProvider.FILE_NAME);
                    if (target.exists()) target.delete();
                    HttpURLConnection conn = openConnection(info.downloadUrl);
                    try {
                        int code = conn.getResponseCode();
                        if (code < 200 || code >= 300) throw new IOException("HTTP " + code);
                        final long total = conn.getContentLengthLong();
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (!progress.isShowing()) return;
                                if (total > 0) {
                                    progress.setIndeterminate(false);
                                    progress.setMax(100);
                                }
                            }
                        });
                        InputStream in = conn.getInputStream();
                        FileOutputStream out = new FileOutputStream(target);
                        byte[] buf = new byte[8192];
                        long done = 0;
                        int lastPct = -1;
                        int n;
                        while ((n = in.read(buf)) > 0) {
                            out.write(buf, 0, n);
                            done += n;
                            if (total > 0) {
                                final int pct = (int) Math.min(100, (done * 100 / total));
                                if (pct != lastPct) {
                                    lastPct = pct;
                                    runOnUiThread(new Runnable() {
                                        @Override
                                        public void run() {
                                            if (progress.isShowing()) progress.setProgress(pct);
                                        }
                                    });
                                }
                            }
                        }
                        out.flush();
                        out.close();
                        in.close();
                    } finally {
                        conn.disconnect();
                    }
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            updateBusy = false;
                            progress.dismiss();
                            if (isFinishing() || isDestroyed()) return;
                            installApk();
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            updateBusy = false;
                            progress.dismiss();
                            if (isFinishing() || isDestroyed()) return;
                            showMessage("Gagal mengunduh update", "Periksa internet lalu coba lagi. (" + e.getMessage() + ")");
                        }
                    });
                }
            }
        }, "update-download").start();
    }

    private void installApk() {
        File apk = new File(getCacheDir(), ApkProvider.FILE_NAME);
        if (!apk.exists() || apk.length() == 0) {
            showMessage("Gagal update", "File update tidak lengkap. Coba lagi.");
            return;
        }
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(ApkProvider.getUri(), "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(intent);
            Toast.makeText(this, "Ikuti langkah pemasangan di layar.", Toast.LENGTH_LONG).show();
        } catch (ActivityNotFoundException e) {
            showMessage("Gagal update", "Pemasang aplikasi tidak ditemukan di perangkat ini.");
        } catch (Exception e) {
            showMessage("Gagal update", "Tidak bisa membuka pemasang aplikasi: " + e.getMessage());
        }
    }

    private void showMessage(String title, String message) {
        if (isFinishing()) return;
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(message)
                .setPositiveButton("OK", null)
                .show();
    }

    /* ============================ HALAMAN OFFLINE ============================ */

    private void showOffline(String failedUrl) {
        String escaped = failedUrl.replace("\\", "\\\\").replace("'", "\\'");
        String html = "<!DOCTYPE html><html><head><meta charset='utf-8'>"
                + "<meta name='viewport' content='width=device-width,initial-scale=1'>"
                + "<style>html,body{margin:0;height:100%;background:#0f172a;color:#f8fafc;font-family:sans-serif}"
                + "body{display:flex;align-items:center;justify-content:center;text-align:center;padding:24px;box-sizing:border-box}"
                + "h2{margin:0 0 8px;font-size:20px}p{margin:0 0 20px;color:#94a3b8;font-size:14px;line-height:1.5}"
                + "button{border:0;border-radius:10px;background:#3b82f6;color:#fff;font-weight:700;font-size:15px;padding:12px 28px}"
                + "</style></head><body><div><h2>Tidak ada koneksi</h2>"
                + "<p>Aplikasi gagal memuat halaman. Periksa internet, lalu coba lagi.</p>"
                + "<button onclick=\"location.href='" + escaped + "'\">Coba Lagi</button></div></body></html>";
        web.loadDataWithBaseURL(BASE_URL, html, "text/html", "utf-8", failedUrl);
    }

    private int dp(int value) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics());
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQ_CAMERA_WEB) {
            PermissionRequest req = pendingPermission;
            pendingPermission = null;
            if (req != null) {
                boolean granted = grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED;
                if (granted) {
                    req.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
                } else {
                    req.deny();
                    Toast.makeText(this, "Izin kamera ditolak. Kamu tetap bisa ketik ID manual, atau aktifkan izin kamera di Pengaturan aplikasi.", Toast.LENGTH_LONG).show();
                }
            }
            return;
        }
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    @Override
    public void onBackPressed() {
        if ("board".equals(currentTab)) {
            selectTab("admin");
            return;
        }
        if (web != null && web.canGoBack()) {
            web.goBack();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onPause() {
        if (web != null) web.onPause();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (web != null) web.onResume();
        if (pendingRelease != null && getPackageManager().canRequestPackageInstalls()) {
            UpdateInfo info = pendingRelease;
            pendingRelease = null;
            downloadAndInstall(info);
        }
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
