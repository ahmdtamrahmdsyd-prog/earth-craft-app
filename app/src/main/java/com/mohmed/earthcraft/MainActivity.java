package com.mohmed.earthcraft;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.WindowManager;
import android.webkit.ConsoleMessage;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.ValueCallback;
import android.webkit.WebViewClient;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.webkit.WebViewAssetLoader;

/**
 * Earth Craft in a WebView that serves the game from inside the APK
 * (https://appassets.androidplatform.net) instead of loading it from a website,
 * so it opens instantly and works without a connection.
 */
public class MainActivity extends Activity {

    static final String TAG = "ECAPP";
    static final String ORIGIN = "https://appassets.androidplatform.net";

    private static final int REQ_MIC = 4711;
    private static final int REQ_PICK_PICTURE = 4713;

    private WebView web;
    /** Icon on a dark panel, on screen until the login page is ready. */
    private FrameLayout launch;
    private PermissionRequest pendingWebPermission;
    /** The page's open file input (the account picture uses one) waiting for an answer. */
    private ValueCallback<Uri[]> pendingFileChooser;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final long startMs = System.currentTimeMillis();
    /** The version the WebView is showing right now (the ?v= in its URL). */
    private String servedVersion = "";
    /** A downloaded version waiting to be switched on while the app is open. */
    private String pendingHotVersion = "";
    private long lastCheckMs = 0;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 28) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        hideSystemUi();

        Updater.setBaseFromIntent(this, getIntent());
        Updater.applyPending(this);
        // the asset loader refuses a folder that does not exist yet
        Updater.liveDir(this).mkdirs();

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .addPathHandler("/live/", new WebViewAssetLoader.InternalStoragePathHandler(this, Updater.liveDir(this)))
                .build();

        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#050B1B"));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        // true so a picture the player picks can be read back by the page (content:// uri);
        // the app has no provider of its own, so nothing else becomes reachable.
        s.setAllowContentAccess(true);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setJavaScriptCanOpenWindowsAutomatically(true);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return loader.shouldInterceptRequest(request.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                if (url.startsWith(ORIGIN)) return false;
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, request.getUrl()));
                } catch (Throwable ignored) { }
                return true;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                // the document itself was read with no cache; everything it pulls after can cache again
                view.getSettings().setCacheMode(WebSettings.LOAD_DEFAULT);
                Log.i(TAG, "EC: page finished " + url + " in " + (System.currentTimeMillis() - startMs) + "ms");
                probe(3000);
                probe(15000);
                logWhenVisible(0);
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onConsoleMessage(ConsoleMessage m) {
                Log.i(TAG, "ECWEB " + m.message() + " @" + m.lineNumber());
                return true;
            }

            /**
             * The account picture button on the page is an <input type=file>. Without this the
             * WebView swallows the tap and nothing opens. Android 13+ answers with the system
             * photo picker (no permission at all); older versions with the system file picker,
             * which hands back a content:// uri the app is already allowed to read.
             */
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                             FileChooserParams params) {
                // a second request would leave the first input hanging forever
                if (pendingFileChooser != null) {
                    pendingFileChooser.onReceiveValue(null);
                    pendingFileChooser = null;
                }
                pendingFileChooser = callback;
                Log.i(TAG, "EC: picture chooser asked accept="
                        + java.util.Arrays.toString(params == null ? null : params.getAcceptTypes()));
                try {
                    startActivityForResult(pictureIntent(params), REQ_PICK_PICTURE);
                } catch (ActivityNotFoundException e) {
                    try {
                        startActivityForResult(fileIntent(params), REQ_PICK_PICTURE);
                    } catch (Throwable t) {
                        Log.w(TAG, "EC: no picker on this phone " + t);
                        pendingFileChooser = null;
                        callback.onReceiveValue(null);
                        return false;
                    }
                } catch (Throwable t) {
                    Log.w(TAG, "EC: picker failed " + t);
                    pendingFileChooser = null;
                    callback.onReceiveValue(null);
                    return false;
                }
                return true;
            }

            /**
             * The game asks for the microphone only when its voice room starts.
             * Nothing is requested at launch; a refusal just leaves voice off.
             */
            @Override
            public void onPermissionRequest(final PermissionRequest request) {
                boolean wantsAudio = false;
                for (String r : request.getResources()) {
                    if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) wantsAudio = true;
                }
                if (!wantsAudio) {
                    Log.i(TAG, "EC: permission denied (not audio)");
                    request.deny();
                    return;
                }
                if (ContextCompat.checkSelfPermission(MainActivity.this, Manifest.permission.RECORD_AUDIO)
                        == PackageManager.PERMISSION_GRANTED) {
                    request.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
                    return;
                }
                if (pendingWebPermission != null) pendingWebPermission.deny();
                pendingWebPermission = request;
                Log.i(TAG, "EC: asking for the mic");
                ActivityCompat.requestPermissions(MainActivity.this,
                        new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
            }
        });

        // The usual launch screen: the app icon on the game's dark colour, until the
        // login page is really on screen. No extra delay, nothing to sit through.
        launch = new FrameLayout(this);
        launch.setBackgroundColor(Color.parseColor("#050B1B"));
        ImageView art = new ImageView(this);
        art.setImageResource(R.mipmap.ic_launcher);
        int iconSize = (int) (getResources().getDisplayMetrics().density * 128);
        FrameLayout.LayoutParams iconLp = new FrameLayout.LayoutParams(iconSize, iconSize);
        iconLp.gravity = android.view.Gravity.CENTER;
        launch.addView(art, iconLp);

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.parseColor("#050B1B"));
        root.addView(web, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        root.addView(launch, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);

        servedVersion = Updater.activeVersion(this);
        Log.i(TAG, "EC: serve=" + Updater.activeKind(this) + " version=" + servedVersion + " base=" + Updater.base(this));
        loadGame();
        checkForUpdate();
    }

    /**
     * Loads the game page with the version in the URL, and reads the document with no cache,
     * so the WebView can never show an older copy than the one on disk.
     */
    private void loadGame() {
        if (web == null) return;
        String url = ORIGIN + "/" + Updater.activeKind(this) + "/index.html?v=" + servedVersion;
        web.getSettings().setCacheMode(WebSettings.LOAD_NO_CACHE);
        Log.i(TAG, "EC: loading " + url);
        web.loadUrl(url);
    }

    private void checkForUpdate() {
        lastCheckMs = System.currentTimeMillis();
        Updater.checkAsync(this, new Updater.Listener() {
            @Override public void onUpdateReady(String version) {
                if (version == null || version.isEmpty() || version.equals(servedVersion)) return;
                Log.i(TAG, "EC: newer copy ready " + version);
                pendingHotVersion = version;
                tryHotApply(0);
            }
        });
    }

    /**
     * Puts the downloaded copy in place and reloads, so an update shows up without closing the app.
     * Only while the login page is on screen and untouched: a reload would clear what is typed
     * or interrupt a game that is already running.
     */
    private void tryHotApply(final int attempt) {
        if (web == null || pendingHotVersion.isEmpty()) return;
        if (pendingHotVersion.equals(servedVersion)) { pendingHotVersion = ""; return; }
        web.evaluateJavascript(
                "(function(){function vis(e){if(!e)return false;var s=getComputedStyle(e);" +
                "return s.visibility!=='hidden'&&s.display!=='none'&&e.getBoundingClientRect().height>50}" +
                "var g=document.getElementById('ecGate')||document.getElementById('ov');" +
                "if(!vis(g))return 'busy';" +
                "var i=document.querySelectorAll('#ecGate input');" +
                "for(var k=0;k<i.length;k++){if(i[k].value&&i[k].value.length)return 'busy'}" +
                "return 'gate'})()",
                value -> {
                    if (value != null && value.contains("gate")) {
                        Updater.applyPending(MainActivity.this);
                        servedVersion = Updater.activeVersion(MainActivity.this);
                        pendingHotVersion = "";
                        Log.i(TAG, "EC: hot-applied " + servedVersion + ", reloading now");
                        showLaunch();
                        loadGame();
                    } else if (attempt < 24) {
                        // the page may still be loading, or the player is mid-typing / in the game:
                        // look again shortly, up to about 40 seconds
                        handler.postDelayed(new Runnable() {
                            @Override public void run() { tryHotApply(attempt + 1); }
                        }, 1700);
                    } else {
                        Log.i(TAG, "EC: update " + pendingHotVersion + " waits for the next launch (page busy)");
                    }
                });
    }

    /** Logs the moment the login page (or the menu) is really on screen. */
    private void logWhenVisible(final int attempt) {
        if (web == null) return;
        web.evaluateJavascript(
                "(function(){function vis(e){if(!e)return false;var s=getComputedStyle(e);" +
                "return s.visibility!=='hidden'&&s.display!=='none'&&e.getBoundingClientRect().height>50}" +
                "var g=document.getElementById('ecGate');if(vis(g))return 'yes';" +
                "var o=document.getElementById('ov');if(vis(o))return 'yes';return 'no'})()",
                value -> {
                    if (value != null && value.contains("yes")) {
                        Log.i(TAG, "EC: page visible after " + (System.currentTimeMillis() - startMs) + "ms");
                        hideLaunch();
                        if (!pendingHotVersion.isEmpty() && !pendingHotVersion.equals(servedVersion)) {
                            tryHotApply(0);
                        }
                    } else if (attempt < 120) {
                        // a slow phone can take a while; keep the loading picture up to 30s
                        handler.postDelayed(new Runnable() {
                            @Override public void run() { logWhenVisible(attempt + 1); }
                        }, 250);
                    } else {
                        Log.i(TAG, "EC: page never reported itself visible");
                        hideLaunch();
                    }
                });
    }

    private void hideLaunch() {
        if (launch == null || launch.getVisibility() != View.VISIBLE) return;
        launch.animate().alpha(0f).setDuration(200).withEndAction(new Runnable() {
            @Override public void run() {
                if (launch != null) launch.setVisibility(View.GONE);
            }
        }).start();
    }

    private void showLaunch() {
        if (launch == null) return;
        launch.setAlpha(1f);
        launch.setVisibility(View.VISIBLE);
    }

    /** Logs what the page really has: canvas, three.js, firebase, the login gate. */
    private void probe(long delayMs) {
        handler.postDelayed(new Runnable() {
            @Override public void run() {
                if (web == null) return;
                web.evaluateJavascript(
                        "(function(){try{return JSON.stringify({" +
                        "t:document.title," +
                        "canvas:!!document.querySelector('canvas')," +
                        "three:(typeof THREE!=='undefined')," +
                        "fb:(typeof firebase!=='undefined')," +
                        "gate:(document.getElementById('ov')?document.getElementById('ov').innerText.replace(/\\s+/g,' ').slice(0,60):'')," +
                        "w:innerWidth,h:innerHeight})}catch(e){return 'ERR '+e}})()",
                        value -> Log.i(TAG, "EC: state " + value));
            }
        }, delayMs);
    }

    /** Android 13+: the system photo picker, no storage permission involved. */
    private Intent pictureIntent(WebChromeClient.FileChooserParams params) {
        if (Build.VERSION.SDK_INT >= 33) {
            Intent i = new Intent("android.provider.action.PICK_IMAGES");
            i.setType("image/*");
            return i;
        }
        return fileIntent(params);
    }

    /** Any version: the system file picker, which grants the app the one uri it returns. */
    private Intent fileIntent(WebChromeClient.FileChooserParams params) {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        String type = "image/*";
        String[] accept = params == null ? null : params.getAcceptTypes();
        if (accept != null && accept.length > 0 && accept[0] != null && !accept[0].trim().isEmpty()) {
            type = accept[0].trim();
        }
        i.setType(type);
        if (params != null && params.getMode() == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
            i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        }
        return i;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQ_PICK_PICTURE) {
            ValueCallback<Uri[]> callback = pendingFileChooser;
            pendingFileChooser = null;
            Uri[] picked = null;
            if (resultCode == RESULT_OK && data != null) {
                ClipData clip = data.getClipData();
                if (clip != null && clip.getItemCount() > 0) {
                    picked = new Uri[clip.getItemCount()];
                    for (int i = 0; i < clip.getItemCount(); i++) {
                        picked[i] = clip.getItemAt(i).getUri();
                    }
                } else if (data.getData() != null) {
                    picked = new Uri[]{data.getData()};
                }
            }
            // the page keeps its input waiting until this call, cancelled or not
            if (callback != null) {
                Log.i(TAG, "EC: picture back " + describe(picked));
                callback.onReceiveValue(picked);
            }
            return;
        }
        super.onActivityResult(requestCode, resultCode, data);
    }

    /** Logged so a test can prove the picked picture really reached the page. */
    private String describe(Uri[] picked) {
        if (picked == null || picked.length == 0) return "none";
        Uri uri = picked[0];
        long bytes = -1;
        try (java.io.InputStream in = getContentResolver().openInputStream(uri)) {
            bytes = 0;
            byte[] buf = new byte[8192];
            int n;
            while (in != null && (n = in.read(buf)) > 0) bytes += n;
        } catch (Throwable t) {
            return picked.length + " uri(s), first unreadable " + t;
        }
        return picked.length + " uri(s), first=" + uri + " bytes=" + bytes;
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQ_MIC) {
            PermissionRequest req = pendingWebPermission;
            pendingWebPermission = null;
            if (req != null) {
                if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    Log.i(TAG, "EC: mic allowed");
                    req.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
                } else {
                    Log.i(TAG, "EC: mic refused, game continues without voice");
                    req.deny();
                }
            }
            return;
        }
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
    }

    private void hideSystemUi() {
        View d = getWindow().getDecorView();
        d.setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUi();
    }

    @Override
    public void onBackPressed() {
        // The game keeps a history entry for every window it opens, so back closes it.
        if (web != null && web.canGoBack()) {
            web.evaluateJavascript("history.back()", null);
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        hideSystemUi();
        if (web != null) web.onResume();
        // back from the background: look for a newer copy again (at most every 3 minutes)
        if (System.currentTimeMillis() - lastCheckMs > 180000) checkForUpdate();
    }

    @Override
    protected void onPause() {
        if (web != null) web.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if (pendingFileChooser != null) {
            pendingFileChooser.onReceiveValue(null);
            pendingFileChooser = null;
        }
        if (web != null) {
            web.loadUrl("about:blank");
            web.destroy();
            web = null;
        }
        super.onDestroy();
    }
}
