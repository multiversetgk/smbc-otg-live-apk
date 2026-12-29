package com.tgklive.smbcotg;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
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
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class MainActivity extends Activity {

    private static final String PREFS = "tgk_retro_smbc_v22";
    private static final String DIRECT_GAME_URL = "https://html-classic.itch.zone/html/21476412/index.html?v=1797372010";
    private static final String FALLBACK_PAGE_URL = "https://smbcrevival.itch.io/super-mario-bros-crossover-revival";

    private static final String KEY_LAYOUT = "layout_mode";     // 0 = 4:3, 1 = FULL
    private static final String KEY_ROTATION = "rotation_mode"; // 0=AUTO, 1=PORTRAIT, 2=LANDSCAPE, 3=FLIPPED
    private static final String KEY_TOUCH_MODE = "touch_mode";  // 0=AUTO (hide when OTG on), 1=OFF (always hide), 2=ON

    // Virtual input codes for EVERY analog axis / trigger / hat switch
    private static final int SRC_HAT_LEFT   = 10001;
    private static final int SRC_HAT_RIGHT  = 10002;
    private static final int SRC_HAT_UP     = 10003;
    private static final int SRC_HAT_DOWN   = 10004;
    private static final int SRC_LX_LEFT    = 10011;
    private static final int SRC_LX_RIGHT   = 10012;
    private static final int SRC_LY_UP      = 10013;
    private static final int SRC_LY_DOWN    = 10014;
    private static final int SRC_RX_LEFT    = 10021;
    private static final int SRC_RX_RIGHT   = 10022;
    private static final int SRC_RY_UP      = 10023;
    private static final int SRC_RY_DOWN    = 10024;
    private static final int SRC_LTRIGGER   = 10031;
    private static final int SRC_RTRIGGER   = 10032;
    private static final int SRC_SCANCODE_OFFSET = 20000;

    // Exact JS keys Ruffle listens for (verified from smbc-touch.js!)
    private static class ActionDef {
        final String id;
        final String label;
        final String jsKey;
        final String jsCode;
        final int jsKeyCode;
        final int defaultSrc;
        ActionDef(String id, String label, String jsKey, String jsCode, int jsKeyCode, int defaultSrc) {
            this.id = id;
            this.label = label;
            this.jsKey = jsKey;
            this.jsCode = jsCode;
            this.jsKeyCode = jsKeyCode;
            this.defaultSrc = defaultSrc;
        }
    }

    private static final ActionDef[] ACTIONS = new ActionDef[] {
        new ActionDef("left",    "Move Left",         "ArrowLeft",  "ArrowLeft",  37, KeyEvent.KEYCODE_DPAD_LEFT),
        new ActionDef("right",   "Move Right",        "ArrowRight", "ArrowRight", 39, KeyEvent.KEYCODE_DPAD_RIGHT),
        new ActionDef("up",      "Move Up",           "ArrowUp",    "ArrowUp",    38, KeyEvent.KEYCODE_DPAD_UP),
        new ActionDef("down",    "Move Down",         "ArrowDown",  "ArrowDown",  40, KeyEvent.KEYCODE_DPAD_DOWN),
        new ActionDef("jump",    "Jump (Z)",          "z",          "KeyZ",       90, KeyEvent.KEYCODE_BUTTON_A),
        new ActionDef("jump2",   "Jump Alt (Z)",      "z",          "KeyZ",       90, KeyEvent.KEYCODE_BUTTON_B),
        new ActionDef("attack",  "Attack / Run (X)",  "x",          "KeyX",       88, KeyEvent.KEYCODE_BUTTON_X),
        new ActionDef("attack2", "Attack Alt (X)",    "x",          "KeyX",       88, KeyEvent.KEYCODE_BUTTON_L1),
        new ActionDef("special", "Special (C)",       "c",          "KeyC",       67, KeyEvent.KEYCODE_BUTTON_Y),
        new ActionDef("spec2",   "Special Alt (C)",   "c",          "KeyC",       67, KeyEvent.KEYCODE_BUTTON_R1),
        new ActionDef("select",  "Select (A)",        "a",          "KeyA",       65, KeyEvent.KEYCODE_BUTTON_SELECT),
        new ActionDef("pause",   "Pause / Start",     "Enter",      "Enter",      13, KeyEvent.KEYCODE_BUTTON_START)
    };

    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private FrameLayout rootLayout;
    private FrameLayout gameBox;
    private WebView webView;
    private LinearLayout splashOverlay;
    private ProgressBar splashProgress;
    private TextView splashStatus;
    private TextView splashOtgChip;
    private TextView menuPill;
    private TextView rotatePill;
    private View customFullscreenView;
    private WebChromeClient.CustomViewCallback customViewCallback;

    private final Map<String, Integer> bindings = new HashMap<>();
    private final Set<Integer> activeAnalogSrc = new HashSet<>();
    private final Set<String> heldJsCodes = new HashSet<>();
    private final Map<Integer, Boolean> rawKeyState = new HashMap<>();
    private boolean triedFallback = false;
    private boolean gameReady = false;
    private boolean otgEverSeen = false;
    private int layoutMode = 0;
    private int rotationMode = 0;
    private int touchMode = 0; // 0=AUTO, 1=OFF, 2=ON

    // Mapping dialog state
    private Dialog mapDialog;
    private String listeningActionId = null;
    private TextView listeningHintText = null;
    private TextView diagText = null;
    private final Map<String, TextView> mapValueViews = new HashMap<>();
    private final Map<String, LinearLayout> mapRowViews = new HashMap<>();

    private final Runnable splashTimeoutRunnable = () -> {
        if (!gameReady) {
            setSplashProgress(100, "READY!");
            hideSplash();
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemUI();

        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        layoutMode = prefs.getInt(KEY_LAYOUT, 0);
        rotationMode = prefs.getInt(KEY_ROTATION, 0);
        touchMode = prefs.getInt(KEY_TOUCH_MODE, 0);
        loadBindings();

        buildUI();
        configureWebView();

        applyRotationMode();
        applyLayoutMode();
        updateOtgUI();

        launchDirectGame();
    }

    private void launchDirectGame() {
        gameReady = false;
        triedFallback = false;
        splashOverlay.setAlpha(1f);
        splashOverlay.setVisibility(View.VISIBLE);
        setSplashProgress(15, "CONNECTING TO GAME ENGINE...");
        uiHandler.removeCallbacks(splashTimeoutRunnable);
        uiHandler.postDelayed(splashTimeoutRunnable, 22000);
        webView.loadUrl(DIRECT_GAME_URL);
    }

    private void hideSystemUI() {
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
        );
    }

    private String rotationLabel(int mode) {
        switch (mode) {
            case 1: return "Portrait";
            case 2: return "Landscape";
            case 3: return "Landscape (Flipped)";
            default: return "Auto Rotate";
        }
    }

    private String touchLabel(int mode) {
        switch (mode) {
            case 1: return "OFF (Clean Screen)";
            case 2: return "ON (Show Pad)";
            default: return "AUTO (Hide on OTG)";
        }
    }

    private void applyRotationMode() {
        switch (rotationMode) {
            case 1: setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT); break;
            case 2: setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE); break;
            case 3: setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_REVERSE_LANDSCAPE); break;
            default: setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR); break;
        }
        prefs.edit().putInt(KEY_ROTATION, rotationMode).apply();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (rootLayout != null) {
            rootLayout.post(() -> {
                applyLayoutMode();
                applyTouchVisibility();
            });
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) {
            hideSystemUI();
            applyTouchVisibility();
        }
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private GradientDrawable roundBox(int fill, int stroke, int strokeDp, int radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radiusDp));
        if (strokeDp > 0) d.setStroke(dp(strokeDp), stroke);
        return d;
    }

    private void buildUI() {
        rootLayout = new FrameLayout(this);
        rootLayout.setBackgroundColor(Color.BLACK);

        gameBox = new FrameLayout(this);
        gameBox.setBackgroundColor(Color.BLACK);

        webView = new WebView(this);
        webView.setFocusable(true);
        webView.setFocusableInTouchMode(true);
        webView.setBackgroundColor(Color.BLACK);
        gameBox.addView(webView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        rootLayout.addView(gameBox, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT,
            Gravity.CENTER));

        // ===== TGK RETRO BRANDED LOADING SCREEN =====
        splashOverlay = new LinearLayout(this);
        splashOverlay.setOrientation(LinearLayout.VERTICAL);
        splashOverlay.setGravity(Gravity.CENTER);
        splashOverlay.setBackground(new GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            new int[] { Color.parseColor("#1A0816"), Color.parseColor("#070612"), Color.parseColor("#030308") }
        ));
        splashOverlay.setPadding(dp(28), dp(28), dp(28), dp(28));
        splashOverlay.setClickable(true);

        TextView badge = new TextView(this);
        badge.setText("  TGK RETRO  ");
        badge.setTextColor(Color.parseColor("#FFE047"));
        badge.setTextSize(12);
        badge.setTypeface(null, Typeface.BOLD);
        badge.setLetterSpacing(0.18f);
        badge.setPadding(dp(14), dp(6), dp(14), dp(6));
        badge.setBackground(roundBox(Color.parseColor("#2A0C18"), Color.parseColor("#FF2447"), 2, 20));
        splashOverlay.addView(badge);

        TextView splashTitle = new TextView(this);
        splashTitle.setText("SMBC");
        splashTitle.setTextColor(Color.WHITE);
        splashTitle.setTextSize(54);
        splashTitle.setTypeface(null, Typeface.BOLD_ITALIC);
        splashTitle.setShadowLayer(18f, 0f, 0f, Color.parseColor("#FF2447"));
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.setMargins(0, dp(18), 0, 0);
        splashOverlay.addView(splashTitle, stLp);

        TextView splashSub = new TextView(this);
        splashSub.setText("SUPER MARIO BROS. CROSSOVER");
        splashSub.setTextColor(Color.parseColor("#00D9FF"));
        splashSub.setTextSize(12);
        splashSub.setTypeface(null, Typeface.BOLD);
        splashSub.setLetterSpacing(0.12f);
        splashOverlay.addView(splashSub);

        splashProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        splashProgress.setMax(100);
        splashProgress.setProgress(10);
        GradientDrawable barTrack = roundBox(Color.parseColor("#1D1936"), Color.parseColor("#3B2B63"), 1, 8);
        GradientDrawable barFillGrad = new GradientDrawable(
            GradientDrawable.Orientation.LEFT_RIGHT,
            new int[] { Color.parseColor("#00D9FF"), Color.parseColor("#F000FF"), Color.parseColor("#FFE047") }
        );
        barFillGrad.setCornerRadius(dp(8));
        ClipDrawable barFill = new ClipDrawable(barFillGrad, Gravity.LEFT, ClipDrawable.HORIZONTAL);
        LayerDrawable barLayers = new LayerDrawable(new android.graphics.drawable.Drawable[] { barTrack, barFill });
        barLayers.setId(0, android.R.id.background);
        barLayers.setId(1, android.R.id.progress);
        splashProgress.setProgressDrawable(barLayers);
        LinearLayout.LayoutParams pbLp = new LinearLayout.LayoutParams(dp(240), dp(10));
        pbLp.setMargins(0, dp(28), 0, dp(10));
        splashOverlay.addView(splashProgress, pbLp);

        splashStatus = new TextView(this);
        splashStatus.setText("STARTING...");
        splashStatus.setTextColor(Color.parseColor("#C7CCE8"));
        splashStatus.setTextSize(11);
        splashStatus.setTypeface(null, Typeface.BOLD);
        splashStatus.setLetterSpacing(0.08f);
        splashOverlay.addView(splashStatus);

        splashOtgChip = new TextView(this);
        splashOtgChip.setText("OTG READY");
        splashOtgChip.setTextSize(10);
        splashOtgChip.setTypeface(null, Typeface.BOLD);
        splashOtgChip.setPadding(dp(12), dp(5), dp(12), dp(5));
        LinearLayout.LayoutParams otgLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        otgLp.setMargins(0, dp(24), 0, 0);
        splashOverlay.addView(splashOtgChip, otgLp);

        TextView powered = new TextView(this);
        powered.setText("POWERED BY TGK RETRO");
        powered.setTextColor(Color.parseColor("#5B6080"));
        powered.setTextSize(10);
        powered.setLetterSpacing(0.14f);
        LinearLayout.LayoutParams pwLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        pwLp.setMargins(0, dp(14), 0, 0);
        splashOverlay.addView(powered, pwLp);

        rootLayout.addView(splashOverlay, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // Minimal floating ⚙ pill (green ● when OTG connected)
        menuPill = new TextView(this);
        menuPill.setText("⚙");
        menuPill.setTextColor(Color.WHITE);
        menuPill.setTextSize(14);
        menuPill.setPadding(dp(10), dp(4), dp(10), dp(5));
        menuPill.setFocusable(false);
        menuPill.setFocusableInTouchMode(false);
        menuPill.setOnClickListener(v -> showMenuDialog());
        FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP | Gravity.END);
        pillLp.setMargins(0, dp(10), dp(10), 0);
        rootLayout.addView(menuPill, pillLp);

        // Minimal floating ↻ Rotate pill
        rotatePill = new TextView(this);
        rotatePill.setText("↻");
        rotatePill.setTextColor(Color.WHITE);
        rotatePill.setTextSize(14);
        rotatePill.setTypeface(null, Typeface.BOLD);
        rotatePill.setPadding(dp(10), dp(4), dp(10), dp(5));
        rotatePill.setBackground(roundBox(Color.parseColor("#880D0D18"), Color.parseColor("#88FFE047"), 1, 18));
        rotatePill.setFocusable(false);
        rotatePill.setFocusableInTouchMode(false);
        rotatePill.setOnClickListener(v -> {
            rotationMode = (rotationMode + 1) % 4;
            applyRotationMode();
            Toast.makeText(this, rotationLabel(rotationMode), Toast.LENGTH_SHORT).show();
        });
        FrameLayout.LayoutParams rotLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP | Gravity.END);
        rotLp.setMargins(0, dp(10), dp(56), 0);
        rootLayout.addView(rotatePill, rotLp);

        setContentView(rootLayout);
    }

    private void setSplashProgress(int pct, String msg) {
        if (splashProgress != null) splashProgress.setProgress(Math.max(0, Math.min(100, pct)));
        if (splashStatus != null && msg != null) splashStatus.setText(msg);
    }

    private void hideSplash() {
        gameReady = true;
        uiHandler.removeCallbacks(splashTimeoutRunnable);
        if (splashOverlay != null && splashOverlay.getVisibility() == View.VISIBLE) {
            splashOverlay.animate().alpha(0f).setDuration(300).withEndAction(() -> {
                splashOverlay.setVisibility(View.GONE);
                applyTouchVisibility();
            }).start();
        } else {
            applyTouchVisibility();
        }
    }

    private void applyLayoutMode() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int sw = dm.widthPixels;
        int sh = dm.heightPixels;

        FrameLayout.LayoutParams lp;
        if (layoutMode == 0) {
            int boxW = sw;
            int boxH = Math.round(sw * 3f / 4f);
            if (boxH > sh) {
                boxH = sh;
                boxW = Math.round(sh * 4f / 3f);
            }
            lp = new FrameLayout.LayoutParams(boxW, boxH, Gravity.CENTER);
        } else {
            lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER);
        }
        gameBox.setLayoutParams(lp);
        prefs.edit().putInt(KEY_LAYOUT, layoutMode).apply();
    }

    private class TGKBridge {
        @JavascriptInterface
        public void onStage(String msg, int pct) {
            runOnUiThread(() -> setSplashProgress(pct, msg));
        }
        @JavascriptInterface
        public void onGameReady() {
            runOnUiThread(() -> {
                setSplashProgress(100, "READY!");
                hideSplash();
            });
        }
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private void configureWebView() {
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setDatabaseEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setAllowContentAccess(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);
        ws.setCacheMode(WebSettings.LOAD_DEFAULT);
        ws.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        ws.setUserAgentString(ws.getUserAgentString().replace("Mobile", "").replace("; wv", ""));
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
            CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true);
        }

        webView.addJavascriptInterface(new TGKBridge(), "TGKBridge");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                return !(url.startsWith("http://") || url.startsWith("https://"));
            }
            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                injectNativeEngine(view);
            }
            @Override
            public void onPageFinished(WebView view, String url) {
                injectNativeEngine(view);
                if (url.contains("smbcrevival.itch.io")) {
                    setSplashProgress(35, "FETCHING DIRECT GAME...");
                    String extractJs = "(function(){var el=document.querySelector('.iframe_placeholder');"
                        + "if(el){var raw=el.getAttribute('data-iframe')||'';"
                        + "var m=raw.match(/src=\"([^\"]+)\"/);if(m)return m[1].replace(/&amp;/g,'&');}"
                        + "var f=document.querySelector('iframe[src*=\"itch.zone\"]');return f?f.src:'';})()";
                    view.evaluateJavascript(extractJs, val -> {
                        if (val != null) {
                            String clean = val.replace("\"", "").trim();
                            if (clean.startsWith("http")) {
                                view.loadUrl(clean);
                                return;
                            }
                        }
                        hideSplash();
                    });
                } else {
                    injectReadyWatcher(view);
                }
            }
            @Override
            public void onReceivedHttpError(WebView view, WebResourceRequest request, WebResourceResponse errorResponse) {
                if (request.isForMainFrame() && !triedFallback && errorResponse.getStatusCode() >= 400) {
                    triedFallback = true;
                    view.loadUrl(FALLBACK_PAGE_URL);
                }
            }
            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                if (request.isForMainFrame() && !triedFallback) {
                    triedFallback = true;
                    view.loadUrl(FALLBACK_PAGE_URL);
                }
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView view, int newProgress) {
                if (!gameReady) {
                    int mapped = 15 + (int) (newProgress * 0.45f);
                    setSplashProgress(mapped, newProgress < 90 ? "LOADING SMBC ASSETS..." : "BOOTING RUFFLE ENGINE...");
                }
            }
            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (customFullscreenView != null) { callback.onCustomViewHidden(); return; }
                customFullscreenView = view;
                customViewCallback = callback;
                rootLayout.addView(view, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                menuPill.bringToFront();
                rotatePill.bringToFront();
            }
            @Override
            public void onHideCustomView() {
                if (customFullscreenView != null) {
                    rootLayout.removeView(customFullscreenView);
                    customFullscreenView = null;
                }
                if (customViewCallback != null) {
                    customViewCallback.onCustomViewHidden();
                    customViewCallback = null;
                }
            }
        });
    }

    private void injectNativeEngine(WebView view) {
        // 1. Block raw browser Gamepad API so ONLY our native OTG key-mapper fires (zero double input!)
        // 2. Expose window.__tgkKey(type, key, code, keyCode) for ZERO-DROP direct Ruffle dispatch!
        // 3. Expose window.__tgkSetTouchHidden(hidden) using Shadow DOM CSS + MutationObserver!
        String js = "(function(){"
            + "try{Object.defineProperty(navigator,'getGamepads',{configurable:true,value:function(){return [];}});}catch(e){}"
            + "window.__tgkKey=function(type,key,code,keyCode){"
            + "  var rp=document.querySelector('ruffle-player');"
            + "  if(!rp)return;"
            + "  try{if(document.activeElement!==rp)rp.focus({preventScroll:true});}catch(e){}"
            + "  var ev=new KeyboardEvent(type,{key:key,code:code,keyCode:keyCode,which:keyCode,bubbles:true,cancelable:true});"
            + "  rp.dispatchEvent(ev);"
            + "};"
            + "window.__tgkHideTouch=function(hide){"
            + "  window.__tgkWantHide=!!hide;"
            + "  var rp=document.querySelector('ruffle-player');"
            + "  if(!rp||!rp.shadowRoot)return;"
            + "  var sr=rp.shadowRoot;"
            + "  var st=sr.getElementById('tgk-touch-css');"
            + "  if(!st){st=document.createElement('style');st.id='tgk-touch-css';sr.appendChild(st);}"
            + "  st.textContent=hide"
            + "    ? '#touch-controls{display:none!important;opacity:0!important;pointer-events:none!important;} :host(.smbc-touch-shown) #container{top:0!important;bottom:0!important;height:100%!important;}'"
            + "    : '';"
            + "  var tc=sr.getElementById('touch-controls');"
            + "  if(tc)tc.classList.toggle('hidden',!!hide);"
            + "  if(hide)rp.classList.remove('smbc-touch-shown');"
            + "  else if(tc)rp.classList.add('smbc-touch-shown');"
            + "  if(!sr.__tgkObs){"
            + "    sr.__tgkObs=new MutationObserver(function(){"
            + "      if(window.__tgkWantHide){var c=sr.getElementById('touch-controls');if(c&&!c.classList.contains('hidden'))c.classList.add('hidden');if(rp.classList.contains('smbc-touch-shown'))rp.classList.remove('smbc-touch-shown');}"
            + "    });"
            + "    sr.__tgkObs.observe(sr,{childList:true,subtree:true,attributes:true,attributeFilter:['class']});"
            + "  }"
            + "};"
            + "})();";
        view.evaluateJavascript(js, null);
    }

    private boolean shouldHideTouchControls() {
        if (touchMode == 1) return true;  // OFF (always clean)
        if (touchMode == 2) return false; // ON (always show)
        return otgEverSeen || countConnectedGamepads() > 0; // AUTO
    }

    private void applyTouchVisibility() {
        if (webView == null) return;
        webView.requestFocus();
        boolean hide = shouldHideTouchControls();
        String js = "if(window.__tgkHideTouch)window.__tgkHideTouch(" + (hide ? "true" : "false") + ");"
            + "var rp=document.querySelector('ruffle-player');if(rp){try{rp.focus({preventScroll:true});}catch(e){}}";
        webView.evaluateJavascript(js, null);
    }

    private void injectReadyWatcher(WebView view) {
        boolean hide = shouldHideTouchControls();
        String js = "(function(){"
            + "if(!document.getElementById('tgk-fit')){"
            + "  var st=document.createElement('style');st.id='tgk-fit';"
            + "  st.textContent='html,body{margin:0!important;padding:0!important;background:#000!important;overflow:hidden!important;width:100vw!important;height:100vh!important;}';"
            + "  document.head.appendChild(st);"
            + "}"
            + "var tries=0;"
            + "function check(){"
            + "  tries++;"
            + "  var rp=document.querySelector('ruffle-player');"
            + "  if(rp){"
            + "    if(window.__tgkHideTouch)window.__tgkHideTouch(" + (hide ? "true" : "false") + ");"
            + "    if(window.TGKBridge && tries===2) TGKBridge.onStage('INITIALIZING SMBC...',75);"
            + "    var sr=rp.shadowRoot;"
            + "    var cv=sr?sr.querySelector('canvas'):null;"
            + "    if(cv && cv.width>0 && cv.height>0){"
            + "      if(window.__tgkHideTouch)window.__tgkHideTouch(" + (hide ? "true" : "false") + ");"
            + "      try{rp.focus({preventScroll:true});}catch(e){}"
            + "      if(window.TGKBridge) TGKBridge.onStage('STARTING GAME...',95);"
            + "      setTimeout(function(){"
            + "        if(window.__tgkHideTouch)window.__tgkHideTouch(" + (hide ? "true" : "false") + ");"
            + "        try{rp.focus({preventScroll:true});}catch(e){}"
            + "        if(window.TGKBridge) TGKBridge.onGameReady();"
            + "      }, 700);"
            + "      return;"
            + "    }"
            + "  }"
            + "  if(tries<70) setTimeout(check,250);"
            + "  else if(window.TGKBridge) TGKBridge.onGameReady();"
            + "}"
            + "check();"
            + "})();";
        view.evaluateJavascript(js, null);
    }

    // ===== NATIVE ANDROID OTG GAMEPAD ENGINE (ALL BUTTONS, TRIGGERS, STICKS, SCANCODES!) =====
    private int countConnectedGamepads() {
        int count = 0;
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d == null) continue;
            int s = d.getSources();
            if (((s & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD)
                || ((s & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK)) {
                count++;
            }
        }
        return count;
    }

    private void updateOtgUI() {
        boolean on = countConnectedGamepads() > 0;
        if (on && !otgEverSeen) {
            otgEverSeen = true;
            if (gameReady) applyTouchVisibility();
        }
        if (on) {
            menuPill.setText("⚙ ●");
            menuPill.setTextColor(Color.parseColor("#4CFF8C"));
            menuPill.setBackground(roundBox(Color.parseColor("#990A261B"), Color.parseColor("#4CFF8C"), 1, 18));
            if (splashOtgChip != null) {
                splashOtgChip.setText("🎮 OTG CONTROLLER CONNECTED ●");
                splashOtgChip.setTextColor(Color.parseColor("#4CFF8C"));
                splashOtgChip.setBackground(roundBox(Color.parseColor("#0D2B1E"), Color.parseColor("#4CFF8C"), 1, 16));
            }
        } else {
            menuPill.setText("⚙");
            menuPill.setTextColor(Color.WHITE);
            menuPill.setBackground(roundBox(Color.parseColor("#880D0D18"), Color.parseColor("#8800D9FF"), 1, 18));
            if (splashOtgChip != null) {
                splashOtgChip.setText("OTG READY • CONNECT ANYTIME");
                splashOtgChip.setTextColor(Color.parseColor("#C7CCE8"));
                splashOtgChip.setBackground(roundBox(Color.parseColor("#14152A"), Color.parseColor("#353C6B"), 1, 16));
            }
        }
    }

    private boolean isExternalGameInput(KeyEvent event) {
        int kc = event.getKeyCode();
        if (kc == KeyEvent.KEYCODE_VOLUME_UP || kc == KeyEvent.KEYCODE_VOLUME_DOWN
            || kc == KeyEvent.KEYCODE_POWER || kc == KeyEvent.KEYCODE_HOME) return false;
        int src = event.getSource();
        return (src & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
            || (src & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
            || (src & InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD
            || KeyEvent.isGamepadButton(kc)
            || event.getDeviceId() > 0;
    }

    // Some cheap generic USB-OTG controllers emit KEYCODE_UNKNOWN (0) with unique scanCode!
    private int resolveKeySrc(KeyEvent event) {
        int kc = event.getKeyCode();
        if (kc != KeyEvent.KEYCODE_UNKNOWN && kc != 0) return kc;
        int sc = event.getScanCode();
        return sc > 0 ? (SRC_SCANCODE_OFFSET + sc) : 0;
    }

    private String describeSrc(int src) {
        if (src == 0) return "None";
        if (src >= SRC_SCANCODE_OFFSET) return "SCAN #" + (src - SRC_SCANCODE_OFFSET);
        switch (src) {
            case SRC_HAT_LEFT:  return "D-Pad Left";
            case SRC_HAT_RIGHT: return "D-Pad Right";
            case SRC_HAT_UP:    return "D-Pad Up";
            case SRC_HAT_DOWN:  return "D-Pad Down";
            case SRC_LX_LEFT:   return "L-Stick Left";
            case SRC_LX_RIGHT:  return "L-Stick Right";
            case SRC_LY_UP:     return "L-Stick Up";
            case SRC_LY_DOWN:   return "L-Stick Down";
            case SRC_RX_LEFT:   return "R-Stick Left";
            case SRC_RX_RIGHT:  return "R-Stick Right";
            case SRC_RY_UP:     return "R-Stick Up";
            case SRC_RY_DOWN:   return "R-Stick Down";
            case SRC_LTRIGGER:  return "L2 Trigger";
            case SRC_RTRIGGER:  return "R2 Trigger";
            default:
                return KeyEvent.keyCodeToString(src).replace("KEYCODE_", "");
        }
    }

    private void loadBindings() {
        bindings.clear();
        for (ActionDef a : ACTIONS) {
            bindings.put(a.id, prefs.getInt("bind_" + a.id, a.defaultSrc));
        }
    }

    private void saveBinding(String actionId, int srcCode) {
        bindings.put(actionId, srcCode);
        prefs.edit().putInt("bind_" + actionId, srcCode).apply();
        TextView tv = mapValueViews.get(actionId);
        if (tv != null) tv.setText(describeSrc(srcCode));
        LinearLayout row = mapRowViews.get(actionId);
        if (row != null) row.setBackground(roundBox(Color.parseColor("#11152A"), Color.parseColor("#2A335C"), 1, 8));
        listeningActionId = null;
        if (listeningHintText != null) {
            listeningHintText.setText("Saved ✓ (" + describeSrc(srcCode) + ") — tap next row or Done.");
            listeningHintText.setTextColor(Color.parseColor("#4CFF8C"));
        }
        updateOtgUI();
    }

    private void showDiag(String msg) {
        if (diagText != null) diagText.setText("Last input: " + msg);
    }

    // ZERO-DROP direct JS KeyboardEvent dispatch into Ruffle player!
    private void sendActionJs(ActionDef a, boolean down) {
        if (webView == null) return;
        if (down && heldJsCodes.contains(a.jsCode)) return;
        if (!down && !heldJsCodes.contains(a.jsCode)) return;
        if (down) heldJsCodes.add(a.jsCode);
        else heldJsCodes.remove(a.jsCode);

        String type = down ? "keydown" : "keyup";
        String js = "if(window.__tgkKey)window.__tgkKey('" + type + "','" + a.jsKey + "','" + a.jsCode + "'," + a.jsKeyCode + ");";
        webView.evaluateJavascript(js, null);
    }

    private void sendFallbackDir(String jsKey, String jsCode, int jsKeyCode, boolean down) {
        if (webView == null) return;
        if (down && heldJsCodes.contains(jsCode)) return;
        if (!down && !heldJsCodes.contains(jsCode)) return;
        if (down) heldJsCodes.add(jsCode);
        else heldJsCodes.remove(jsCode);
        String type = down ? "keydown" : "keyup";
        webView.evaluateJavascript("if(window.__tgkKey)window.__tgkKey('" + type + "','" + jsKey + "','" + jsCode + "'," + jsKeyCode + ");", null);
    }

    private boolean handleSourceEvent(int srcCode, boolean down) {
        if (listeningActionId != null) {
            if (down && srcCode != 0) saveBinding(listeningActionId, srcCode);
            return true;
        }
        boolean matched = false;
        for (ActionDef a : ACTIONS) {
            Integer mapped = bindings.get(a.id);
            if (mapped != null && mapped == srcCode) {
                sendActionJs(a, down);
                matched = true;
            }
        }
        return matched;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_UP
            || event.getKeyCode() == KeyEvent.KEYCODE_VOLUME_DOWN) {
            return super.dispatchKeyEvent(event);
        }
        if (isExternalGameInput(event)) {
            int srcCode = resolveKeySrc(event);
            boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
            boolean up = event.getAction() == KeyEvent.ACTION_UP;
            if (down || up) {
                if (down) {
                    otgEverSeen = true;
                    updateOtgUI();
                }
                Boolean prev = rawKeyState.get(srcCode);
                if (prev == null || prev != down) {
                    rawKeyState.put(srcCode, down);
                    if (down && diagText != null) {
                        showDiag(describeSrc(srcCode) + " (kc=" + event.getKeyCode() + ", sc=" + event.getScanCode() + ")");
                    }
                    if (handleSourceEvent(srcCode, down)) return true;
                } else {
                    return true;
                }
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        int src = event.getSource();
        if ((src & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
            || (src & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD) {
            otgEverSeen = true;
            updateOtgUI();

            float hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X);
            float hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y);
            float lx   = event.getAxisValue(MotionEvent.AXIS_X);
            float ly   = event.getAxisValue(MotionEvent.AXIS_Y);
            float rx   = event.getAxisValue(MotionEvent.AXIS_Z);
            float ry   = event.getAxisValue(MotionEvent.AXIS_RZ);
            float lt   = Math.max(event.getAxisValue(MotionEvent.AXIS_LTRIGGER), event.getAxisValue(MotionEvent.AXIS_BRAKE));
            float rt   = Math.max(event.getAxisValue(MotionEvent.AXIS_RTRIGGER), event.getAxisValue(MotionEvent.AXIS_GAS));

            checkAxis(SRC_HAT_LEFT,  hatX < -0.5f, "ArrowLeft",  "ArrowLeft",  37, true);
            checkAxis(SRC_HAT_RIGHT, hatX >  0.5f, "ArrowRight", "ArrowRight", 39, true);
            checkAxis(SRC_HAT_UP,    hatY < -0.5f, "ArrowUp",    "ArrowUp",    38, true);
            checkAxis(SRC_HAT_DOWN,  hatY >  0.5f, "ArrowDown",  "ArrowDown",  40, true);

            checkAxis(SRC_LX_LEFT,   lx < -0.45f,  "ArrowLeft",  "ArrowLeft",  37, true);
            checkAxis(SRC_LX_RIGHT,  lx >  0.45f,  "ArrowRight", "ArrowRight", 39, true);
            checkAxis(SRC_LY_UP,     ly < -0.45f,  "ArrowUp",    "ArrowUp",    38, true);
            checkAxis(SRC_LY_DOWN,   ly >  0.45f,  "ArrowDown",  "ArrowDown",  40, true);

            checkAxis(SRC_RX_LEFT,   rx < -0.55f,  null, null, 0, false);
            checkAxis(SRC_RX_RIGHT,  rx >  0.55f,  null, null, 0, false);
            checkAxis(SRC_RY_UP,     ry < -0.55f,  null, null, 0, false);
            checkAxis(SRC_RY_DOWN,   ry >  0.55f,  null, null, 0, false);

            checkAxis(SRC_LTRIGGER,  lt >  0.5f,   null, null, 0, false);
            checkAxis(SRC_RTRIGGER,  rt >  0.5f,   null, null, 0, false);
            return true;
        }
        return super.dispatchGenericMotionEvent(event);
    }

    private void checkAxis(int srcCode, boolean nowPressed, String fbKey, String fbCode, int fbKc, boolean allowFallback) {
        boolean was = activeAnalogSrc.contains(srcCode);
        if (nowPressed == was) return;
        if (nowPressed) activeAnalogSrc.add(srcCode);
        else activeAnalogSrc.remove(srcCode);

        if (nowPressed && diagText != null) showDiag(describeSrc(srcCode) + " (axis)");

        if (listeningActionId != null) {
            if (nowPressed) saveBinding(listeningActionId, srcCode);
            return;
        }
        if (!handleSourceEvent(srcCode, nowPressed) && allowFallback && fbKey != null) {
            sendFallbackDir(fbKey, fbCode, fbKc, nowPressed);
        }
    }

    // ===== TGK RETRO MINIMAL MENU =====
    private void showMenuDialog() {
        String otg = (otgEverSeen || countConnectedGamepads() > 0) ? "Connected ✓" : "Waiting";
        String[] items = new String[] {
            "🎮  OTG Key Mapping (" + otg + ")",
            "👆  On-Screen Touch Pad: " + touchLabel(touchMode),
            "📐  Screen: " + (layoutMode == 0 ? "4:3  →  Switch to FULL" : "FULL  →  Switch to 4:3"),
            "↻  Rotation: " + rotationLabel(rotationMode),
            "🔁  Reload Game",
            "👁  Hide Corner Buttons (Back key to show)"
        };

        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("TGK RETRO // SMBC")
            .setItems(items, (d, which) -> {
                switch (which) {
                    case 0: showMappingDialog(); break;
                    case 1:
                        touchMode = (touchMode + 1) % 3;
                        prefs.edit().putInt(KEY_TOUCH_MODE, touchMode).apply();
                        applyTouchVisibility();
                        Toast.makeText(this, "Touch Pad: " + touchLabel(touchMode), Toast.LENGTH_SHORT).show();
                        break;
                    case 2:
                        layoutMode = (layoutMode == 0) ? 1 : 0;
                        applyLayoutMode();
                        applyTouchVisibility();
                        break;
                    case 3:
                        rotationMode = (rotationMode + 1) % 4;
                        applyRotationMode();
                        Toast.makeText(this, rotationLabel(rotationMode), Toast.LENGTH_SHORT).show();
                        break;
                    case 4: launchDirectGame(); break;
                    case 5:
                        menuPill.setVisibility(View.GONE);
                        rotatePill.setVisibility(View.GONE);
                        Toast.makeText(this, "Hidden! Press Back key to reopen.", Toast.LENGTH_SHORT).show();
                        applyTouchVisibility();
                        break;
                }
            })
            .setNegativeButton("Close", (d, w) -> applyTouchVisibility())
            .show();
    }

    // Custom Dialog intercepts ALL hardware buttons (B, D-Pad, A, Start, L2, R2, R-Stick, ScanCodes!)
    // so Android NEVER steals focus or accidentally cancels the dialog while mapping!
    private class MapperDialog extends Dialog {
        MapperDialog(Context ctx) {
            super(ctx, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar);
        }
        @Override
        public boolean dispatchKeyEvent(KeyEvent event) {
            int kc = event.getKeyCode();
            if (listeningActionId != null) {
                if (kc == KeyEvent.KEYCODE_VOLUME_UP || kc == KeyEvent.KEYCODE_VOLUME_DOWN) {
                    return super.dispatchKeyEvent(event);
                }
                int srcCode = resolveKeySrc(event);
                if (event.getAction() == KeyEvent.ACTION_DOWN && event.getRepeatCount() == 0 && srcCode != 0) {
                    showDiag(describeSrc(srcCode) + " (kc=" + kc + ", sc=" + event.getScanCode() + ")");
                    saveBinding(listeningActionId, srcCode);
                }
                // Consume ALL key events while listening — B/D-Pad/A won't close or jump focus!
                return true;
            }
            if (isExternalGameInput(event) && kc != KeyEvent.KEYCODE_BACK) {
                int srcCode = resolveKeySrc(event);
                if (event.getAction() == KeyEvent.ACTION_DOWN && srcCode != 0) {
                    showDiag(describeSrc(srcCode) + " (kc=" + kc + ", sc=" + event.getScanCode() + ")");
                }
                return true;
            }
            return super.dispatchKeyEvent(event);
        }
        @Override
        public boolean dispatchGenericMotionEvent(MotionEvent event) {
            return MainActivity.this.dispatchGenericMotionEvent(event) || super.dispatchGenericMotionEvent(event);
        }
    }

    private void showMappingDialog() {
        mapValueViews.clear();
        mapRowViews.clear();
        listeningActionId = null;

        LinearLayout outer = new LinearLayout(this);
        outer.setOrientation(LinearLayout.VERTICAL);
        outer.setBackground(roundBox(Color.parseColor("#0B0C18"), Color.parseColor("#D81128"), 2, 12));
        outer.setPadding(dp(14), dp(14), dp(14), dp(12));

        TextView title = new TextView(this);
        title.setText("TGK RETRO • OTG Key Map");
        title.setTextColor(Color.WHITE);
        title.setTextSize(16);
        title.setTypeface(null, Typeface.BOLD);
        outer.addView(title);

        listeningHintText = new TextView(this);
        listeningHintText.setText("Tap any row, then press ANY button, D-Pad, Stick or L2/R2 trigger!");
        listeningHintText.setTextColor(Color.parseColor("#00D9FF"));
        listeningHintText.setTextSize(11.5f);
        listeningHintText.setPadding(0, dp(4), 0, dp(4));
        outer.addView(listeningHintText);

        diagText = new TextView(this);
        diagText.setText("Last input: (press any controller button to test)");
        diagText.setTextColor(Color.parseColor("#FFE047"));
        diagText.setTextSize(10.5f);
        diagText.setPadding(dp(8), dp(5), dp(8), dp(5));
        diagText.setBackground(roundBox(Color.parseColor("#161326"), Color.parseColor("#3B335C"), 1, 6));
        LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dLp.setMargins(0, dp(2), 0, dp(8));
        outer.addView(diagText, dLp);

        ScrollView sv = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);

        for (ActionDef a : ACTIONS) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(9), dp(10), dp(9));
            row.setBackground(roundBox(Color.parseColor("#13162D"), Color.parseColor("#2A335C"), 1, 8));
            row.setFocusable(false);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.setMargins(0, 0, 0, dp(5));

            TextView lbl = new TextView(this);
            lbl.setText(a.label);
            lbl.setTextColor(Color.WHITE);
            lbl.setTextSize(13);
            lbl.setTypeface(null, Typeface.BOLD);
            row.addView(lbl, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

            TextView val = new TextView(this);
            val.setText(describeSrc(bindings.get(a.id)));
            val.setTextColor(Color.parseColor("#FFE047"));
            val.setTextSize(11);
            val.setTypeface(null, Typeface.BOLD);
            mapValueViews.put(a.id, val);
            mapRowViews.put(a.id, row);
            row.addView(val);

            row.setOnClickListener(v -> {
                for (LinearLayout other : mapRowViews.values()) {
                    other.setBackground(roundBox(Color.parseColor("#13162D"), Color.parseColor("#2A335C"), 1, 8));
                }
                row.setBackground(roundBox(Color.parseColor("#2D0F38"), Color.parseColor("#F000FF"), 2, 8));
                listeningActionId = a.id;
                listeningHintText.setText("WAITING → Press OTG button for: " + a.label);
                listeningHintText.setTextColor(Color.parseColor("#FF5AE0"));
            });
            list.addView(row, rlp);
        }
        sv.addView(list);
        LinearLayout.LayoutParams svLp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(310));
        outer.addView(sv, svLp);

        LinearLayout btnRow = new LinearLayout(this);
        btnRow.setOrientation(LinearLayout.HORIZONTAL);
        btnRow.setPadding(0, dp(8), 0, 0);

        Button resetBtn = new Button(this);
        resetBtn.setText("Reset Default");
        resetBtn.setFocusable(false);
        resetBtn.setOnClickListener(v -> {
            SharedPreferences.Editor ed = prefs.edit();
            for (ActionDef a : ACTIONS) ed.remove("bind_" + a.id);
            ed.apply();
            loadBindings();
            for (ActionDef a : ACTIONS) {
                TextView tv = mapValueViews.get(a.id);
                if (tv != null) tv.setText(describeSrc(bindings.get(a.id)));
                LinearLayout rw = mapRowViews.get(a.id);
                if (rw != null) rw.setBackground(roundBox(Color.parseColor("#13162D"), Color.parseColor("#2A335C"), 1, 8));
            }
            listeningActionId = null;
            listeningHintText.setText("Defaults restored!");
            listeningHintText.setTextColor(Color.parseColor("#4CFF8C"));
        });
        btnRow.addView(resetBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        Button doneBtn = new Button(this);
        doneBtn.setText("Done");
        doneBtn.setFocusable(false);
        doneBtn.setOnClickListener(v -> {
            listeningActionId = null;
            if (mapDialog != null) mapDialog.dismiss();
        });
        btnRow.addView(doneBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        outer.addView(btnRow);

        mapDialog = new MapperDialog(this);
        mapDialog.setContentView(outer);
        mapDialog.setOnDismissListener(d -> {
            listeningActionId = null;
            applyTouchVisibility();
        });
        Window w = mapDialog.getWindow();
        if (w != null) {
            w.setLayout(Math.min(dp(420), (int)(getResources().getDisplayMetrics().widthPixels * 0.94f)),
                        ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setBackgroundDrawableResource(android.R.color.transparent);
        }
        mapDialog.show();
    }

    @Override
    public void onBackPressed() {
        menuPill.setVisibility(View.VISIBLE);
        rotatePill.setVisibility(View.VISIBLE);
        showMenuDialog();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) webView.onResume();
        updateOtgUI();
        applyTouchVisibility();
    }

    @Override
    protected void onPause() {
        if (webView != null) webView.onPause();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        uiHandler.removeCallbacks(splashTimeoutRunnable);
        super.onDestroy();
    }
}
