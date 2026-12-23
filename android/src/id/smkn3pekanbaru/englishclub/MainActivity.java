package id.smkn3pekanbaru.englishclub;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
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

public class MainActivity extends Activity {

    private static final String BASE_URL = "https://englishclub-talky.github.io/smkn3pekanbaru-english-club/";
    private static final String URL_ADMIN = BASE_URL + "admin.html";
    private static final String URL_BOARD = BASE_URL + "index.html";
    private static final String APP_VERSION = "0.1.0-beta";

    private static final int REQ_CAMERA_WEB = 41;

    private static final int COL_BG = 0xFF0F172A;
    private static final int COL_CARD = 0xFF1E293B;
    private static final int COL_ACTIVE = 0xFF60A5FA;
    private static final int COL_MUTED = 0xFF94A3B8;

    private WebView web;
    private TextView tabPoints;
    private TextView tabBoard;
    private String currentTab = "admin";
    private PermissionRequest pendingPermission;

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
        bar.addView(tabPoints);
        bar.addView(tabBoard);

        root.addView(web);
        root.addView(bar);
        setContentView(root);

        selectTab("admin");
    }

    private TextView makeTab(final String tag, String label) {
        TextView tv = new TextView(this);
        tv.setText(label);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        tv.setGravity(Gravity.CENTER);
        tv.setClickable(true);
        tv.setFocusable(true);
        tv.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        tv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                selectTab(tag);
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
