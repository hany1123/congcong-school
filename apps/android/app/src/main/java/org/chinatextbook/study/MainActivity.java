package org.chinatextbook.study;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.ActivityNotFoundException;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** Small online Android client; lesson media remains on the configured HTTPS site. */
public class MainActivity extends Activity {
    private static final int MICROPHONE = 10;
    private static final int PICK_FILE = 11;
    private static final String UPDATE_URL =
            "https://raw.githubusercontent.com/hany1123/congcong-school/ios16-trollstore/release/auto-update-android.json";
    private final OriginPolicy policy = new OriginPolicy(BuildConfig.WEB_APP_URL);
    private WebView web;
    private ProgressBar loading;
    private LinearLayout errorPanel;
    private PermissionRequest microphoneRequest;
    private ValueCallback<Uri[]> fileCallback;
    private boolean resumed;
    private boolean awaitingRuntimePermission;
    private String retryUrl = BuildConfig.WEB_APP_URL;

    @Override @SuppressLint("SetJavaScriptEnabled")
    public void onCreate(Bundle state) {
        super.onCreate(state);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.WHITE);
        web = new WebView(this);
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));
        loading = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        root.addView(loading, new FrameLayout.LayoutParams(-1, dp(3), Gravity.TOP));
        errorPanel = new LinearLayout(this);
        errorPanel.setOrientation(LinearLayout.VERTICAL);
        errorPanel.setGravity(Gravity.CENTER);
        errorPanel.setPadding(dp(24), dp(24), dp(24), dp(24));
        errorPanel.setBackgroundColor(Color.WHITE);
        TextView message = new TextView(this);
        message.setText(R.string.connection_failed);
        message.setTextSize(18);
        message.setTextColor(Color.DKGRAY);
        message.setGravity(Gravity.CENTER);
        errorPanel.addView(message);
        Button retry = new Button(this);
        retry.setText(R.string.retry);
        retry.setOnClickListener(v -> web.loadUrl(retryUrl));
        errorPanel.addView(retry);
        root.addView(errorPanel, new FrameLayout.LayoutParams(-1, -1));
        errorPanel.setVisibility(View.GONE);
        setContentView(root);
        // API 35 enforces edge-to-edge. Keep lesson controls out of system bars and keyboard.
        if (Build.VERSION.SDK_INT >= 30) {
            getWindow().setDecorFitsSystemWindows(false);
            root.setOnApplyWindowInsetsListener((v, insets) -> {
                android.graphics.Insets edges = insets.getInsets(WindowInsets.Type.systemBars()
                        | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(edges.left, edges.top, edges.right, edges.bottom);
                return insets;
            });
            root.requestApplyInsets();
        }
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (policy.isTrusted(url)) return false;
                openExternal(url);
                return true;
            }
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (policy.isTrusted(url)) return false;
                if (request.isForMainFrame() && request.hasGesture()) openExternal(url);
                return true;
            }
            @Override public void onPageStarted(WebView view, String url, android.graphics.Bitmap icon) {
                cancelMicrophone();
                if (!policy.isTrusted(url)) { view.stopLoading(); return; }
                retryUrl = url;
                errorPanel.setVisibility(View.GONE);
                loading.setVisibility(View.VISIBLE);
            }
            @Override public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame()) showError();
            }
            @Override public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse response) {
                if (request.isForMainFrame() && response.getStatusCode() >= 400) showError();
            }
            @Override public void onPageFinished(WebView view, String url) {
                if (policy.isTrusted(url)) injectTabletLayout(view);
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView view, int progress) {
                loading.setProgress(progress);
                if (progress == 100) loading.setVisibility(View.GONE);
            }
            @Override public void onPermissionRequest(PermissionRequest request) {
                cancelMicrophone();
                boolean wantsAudio = false;
                for (String resource : request.getResources()) {
                    if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(resource)) wantsAudio = true;
                }
                if (!resumed || !wantsAudio || !policy.isTrusted(request.getOrigin().toString())
                        || !policy.isTrusted(web.getUrl())) { request.deny(); return; }
                microphoneRequest = request;
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    completeMicrophone(true);
                } else {
                    awaitingRuntimePermission = true;
                    requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MICROPHONE);
                }
            }
            @Override public void onPermissionRequestCanceled(PermissionRequest request) {
                if (microphoneRequest == request) microphoneRequest = null;
            }
            @Override public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = callback;
                try { startActivityForResult(params.createIntent(), PICK_FILE); }
                catch (ActivityNotFoundException e) {
                    fileCallback.onReceiveValue(null);
                    fileCallback = null;
                    Toast.makeText(MainActivity.this, R.string.file_picker_missing, Toast.LENGTH_LONG).show();
                }
                return true;
            }
        });
        web.setDownloadListener((url, agent, disposition, mime, length) -> {
            if (policy.isTrusted(url)) openExternal(url);
            else Toast.makeText(this, R.string.download_in_browser, Toast.LENGTH_LONG).show();
        });
        if (state == null || web.restoreState(state) == null || !policy.isTrusted(web.getUrl())) {
            web.loadUrl(BuildConfig.WEB_APP_URL);
        } else retryUrl = web.getUrl();
        checkForUpdate();
    }

    /** Check GitHub for a newer sideload build at most once per 24 hours. */
    private void checkForUpdate() {
        SharedPreferences prefs = getSharedPreferences("csf-updates", MODE_PRIVATE);
        long last = prefs.getLong("last-check", 0);
        if (System.currentTimeMillis() - last < 24L * 60 * 60 * 1000) return;
        prefs.edit().putLong("last-check", System.currentTimeMillis()).apply();
        new Thread(() -> {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(UPDATE_URL).openConnection();
                conn.setConnectTimeout(8000);
                conn.setReadTimeout(8000);
                StringBuilder sb = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) sb.append(line);
                } finally {
                    conn.disconnect();
                }
                JSONObject info = new JSONObject(sb.toString());
                int build = info.optInt("build", 0);
                String apkUrl = info.optString("apkUrl", "");
                if (build <= BuildConfig.VERSION_CODE || !OriginPolicy.isExternalHttps(apkUrl)) return;
                String notes = info.optString("notes", "");
                runOnUiThread(() -> showUpdateDialog(build, notes, apkUrl));
            } catch (Exception ignored) { /* Offline or manifest unavailable: stay silent. */ }
        }, "csf-update-check").start();
    }

    private void showUpdateDialog(int build, String notes, String apkUrl) {
        try {
            new AlertDialog.Builder(this)
                    .setTitle("发现新版本")
                    .setMessage("新版本（build " + build + "）已发布。" + notes
                            + "\n下载完成后会提示安装，学习进度保存在本机。")
                    .setPositiveButton("立即更新", (dialog, which) -> downloadApk(apkUrl))
                    .setNegativeButton("稍后", null)
                    .show();
        } catch (Exception ignored) { /* Activity may already be finishing. */ }
    }

    private void downloadApk(String apkUrl) {
        try {
            DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            DownloadManager.Request req = new DownloadManager.Request(Uri.parse(apkUrl));
            req.setTitle("聪聪学堂更新");
            req.setDescription("下载最新安卓平板安装包");
            req.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS,
                    "CongcongSchool-Android-Tablet.apk");
            req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            req.setMimeType("application/vnd.android.package-archive");
            final long id = dm.enqueue(req);
            Toast.makeText(this, "已开始下载，完成后点击通知安装", Toast.LENGTH_LONG).show();
            BroadcastReceiver receiver = new BroadcastReceiver() {
                @Override public void onReceive(Context ctx, Intent intent) {
                    if (id != intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1)) return;
                    try {
                        Uri uri = dm.getUriForDownloadedFile(id);
                        Intent install = new Intent(Intent.ACTION_VIEW);
                        install.setDataAndType(uri, "application/vnd.android.package-archive");
                        install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        startActivity(install);
                    } catch (Exception e) {
                        openExternal(apkUrl);
                    }
                    try { unregisterReceiver(this); } catch (Exception ignored) {}
                }
            };
            IntentFilter filter = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED);
            } else {
                registerReceiver(receiver, filter);
            }
        } catch (Exception e) {
            openExternal(apkUrl);
        }
    }

    /** Tablet kiosk layout: no document-level scroll; compact pages fit one screen. */
    private void injectTabletLayout(WebView view) {
        try (InputStream in = getAssets().open("tablet-window.js");
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            view.evaluateJavascript(new String(out.toByteArray(), StandardCharsets.UTF_8), null);
        } catch (Exception ignored) { /* Keep the unmodified page if the asset is unavailable. */ }
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private void showError() { loading.setVisibility(View.GONE); errorPanel.setVisibility(View.VISIBLE); }
    private void openExternal(String url) {
        if (!OriginPolicy.isExternalHttps(url)) return;
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (ActivityNotFoundException ignored) { /* No browser installed. */ }
    }
    private void completeMicrophone(boolean granted) {
        PermissionRequest request = microphoneRequest;
        microphoneRequest = null;
        if (request == null) return;
        if (granted && resumed && policy.isTrusted(web.getUrl()) && policy.isTrusted(request.getOrigin().toString())) {
            request.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
        } else request.deny();
    }
    private void cancelMicrophone() { completeMicrophone(false); }
    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if (code == MICROPHONE) {
            awaitingRuntimePermission = false;
            boolean granted = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
            // Permission dialogs can temporarily pause the Activity. Finish on resume in that case.
            if (!granted || resumed) completeMicrophone(granted);
        }
    }
    @Override protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code == PICK_FILE && fileCallback != null) {
            fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result, data));
            fileCallback = null;
        }
    }
    @Override protected void onSaveInstanceState(Bundle state) { web.saveState(state); super.onSaveInstanceState(state); }
    @Override protected void onResume() {
        super.onResume(); resumed = true;
        if (web != null) web.onResume();
        if (microphoneRequest != null && !awaitingRuntimePermission) {
            completeMicrophone(checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED);
        }
    }
    @Override protected void onPause() {
        resumed = false;
        if (!awaitingRuntimePermission) cancelMicrophone();
        if (web != null) web.onPause();
        super.onPause();
    }
    @Override public void onBackPressed() { if (web.canGoBack()) web.goBack(); else super.onBackPressed(); }
    @Override protected void onDestroy() {
        cancelMicrophone();
        if (fileCallback != null) fileCallback.onReceiveValue(null);
        if (web != null) { web.stopLoading(); web.destroy(); }
        super.onDestroy();
    }
}
