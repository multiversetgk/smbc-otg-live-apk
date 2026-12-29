package com.tgklive.smbcotg;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

public class MainActivity extends Activity {

    private static final String PREFS = "smbc_otg_prefs";
    private static final String DEFAULT_URL = "https://smbcrevival.itch.io/super-mario-bros-crossover-revival";
    private static final String KEY_URL = "last_url";
    private static final String KEY_LAYOUT = "layout_mode"; // 0 = 4:3, 1 = FULL
    private static final String KEY_ROTATION = "rotation_mode"; // 0=AUTO, 1=PORTRAIT, 2=LANDSCAPE, 3=FLIPPED
    private static final String KEY_BLOCK_WEB_GP = "block_web_gp";

    private static final int SRC_HAT_LEFT  = 10001;
    private static final int SRC_HAT_RIGHT = 10002;
    private static final int SRC_HAT_UP    = 10003;
    private static final int SRC_HAT_DOWN  = 10004;
    private static final int SRC_AX_LEFT   = 10011;
    private static final int SRC_AX_RIGHT  = 10012;
    private static final int SRC_AX_UP     = 10013;
    private static final int SRC_AX_DOWN   = 10014;

    private static class ActionDef {
        final String id;
        final String label;
        final int targetKeyCode;
        final int defaultSrc;
        ActionDef(String id, String label, int targetKeyCode, int defaultSrc) {
            this.id = id;
            this.label = label;
            this.targetKeyCode = targetKeyCode;
            this.defaultSrc = defaultSrc;
        }
    }

    private static final ActionDef[] ACTIONS = new ActionDef[] {
        new ActionDef("left",    "Move Left",         KeyEvent.KEYCODE_DPAD_LEFT,  KeyEvent.KEYCODE_DPAD_LEFT),
        new ActionDef("right",   "Move Right",        KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT),
        new ActionDef("up",      "Move Up",           KeyEvent.KEYCODE_DPAD_UP,    KeyEvent.KEYCODE_DPAD_UP),
        new ActionDef("down",    "Move Down",         KeyEvent.KEYCODE_DPAD_DOWN,  KeyEvent.KEYCODE_DPAD_DOWN),
        new ActionDef("jump",    "Jump (Z)",          KeyEvent.KEYCODE_Z,          KeyEvent.KEYCODE_BUTTON_A),
        new ActionDef("altb",    "Jump Alt (B → Z)",  KeyEvent.KEYCODE_Z,          KeyEvent.KEYCODE_BUTTON_B),
        new ActionDef("attack",  "Attack / Run (X)",  KeyEvent.KEYCODE_X,          KeyEvent.KEYCODE_BUTTON_X),
        new ActionDef("special", "Special (C)",       KeyEvent.KEYCODE_C,          KeyEvent.KEYCODE_BUTTON_Y),
        new ActionDef("select",  "Select (A)",        KeyEvent.KEYCODE_A,          KeyEvent.KEYCODE_BUTTON_SELECT),
        new ActionDef("pause",   "Pause / Start",     KeyEvent.KEYCODE_ENTER,      KeyEvent.KEYCODE_BUTTON_START)
    };

    private SharedPreferences prefs;
    private FrameLayout rootLayout;
    private FrameLayout gameBox;
    private WebView webView;
    private TextView menuPill;
    private TextView rotatePill;
    private View customFullscreenView;
    private WebChromeClient.CustomViewCallback customViewCallback;

    private final Map<String, Integer> bindings = new HashMap<>();
    private final Set<Integer> activeAnalogSrc = new HashSet<>();
    private final Set<Integer> heldTargetKeys = new HashSet<>();
    private boolean isDispatchingSynthetic = false;
    private boolean blockWebGamepad = true;
    private int layoutMode = 0;
    private int rotationMode = 0;

    private AlertDialog mapDialog;
    private String listeningActionId = null;
    private TextView listeningHintText = null;
    private final Map<String, TextView> mapValueViews = new HashMap<>();

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        hideSystemUI();

        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        layoutMode = prefs.getInt(KEY_LAYOUT, 0);
        if (layoutMode > 1) layoutMode = 0;
        rotationMode = prefs.getInt(KEY_ROTATION, 0);
        blockWebGamepad = prefs.getBoolean(KEY_BLOCK_WEB_GP, true);
        loadBindings();

        buildUI();
        configureWebView();

        String startUrl = prefs.getString(KEY_URL, DEFAULT_URL);
        if (startUrl == null || startUrl.contains("tgk-nes-4x3-live")) {
            startUrl = DEFAULT_URL;
            prefs.edit().putString(KEY_URL, DEFAULT_URL).apply();
        }
        webView.loadUrl(startUrl);
        applyRotationMode();
        applyLayoutMode();
        updatePillStatus();
    }

    private void hideSystemUI() {
        View decor = getWindow().getDecorView();
        decor.setSystemUiVisibility(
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
            case 2: return "Landscape (Left)";
            case 3: return "Landscape (Flipped)";
            default: return "Auto Rotate";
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
            rootLayout.post(this::applyLayoutMode);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemUI();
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

        // Pure clean game container (NO header, NO footer, NO live overlay clutter)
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

        // Compact floating ⚙ OTG pill (border turns green when OTG connected!)
        menuPill = new TextView(this);
        menuPill.setText("⚙ OTG");
        menuPill.setTextColor(Color.WHITE);
        menuPill.setTextSize(11);
        menuPill.setTypeface(null, Typeface.BOLD);
        menuPill.setPadding(dp(10), dp(5), dp(10), dp(5));
        menuPill.setFocusable(false);
        menuPill.setFocusableInTouchMode(false);
        menuPill.setOnClickListener(v -> showMenuDialog());
        FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP | Gravity.END);
        pillLp.setMargins(0, dp(10), dp(10), 0);
        rootLayout.addView(menuPill, pillLp);

        // Compact floating ↻ Rotate pill
        rotatePill = new TextView(this);
        rotatePill.setText("↻");
        rotatePill.setTextColor(Color.WHITE);
        rotatePill.setTextSize(13);
        rotatePill.setTypeface(null, Typeface.BOLD);
        rotatePill.setPadding(dp(10), dp(3), dp(10), dp(4));
        rotatePill.setBackground(roundBox(Color.parseColor("#990F0F1C"), Color.parseColor("#FFE047"), 1, 18));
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
        rotLp.setMargins(0, dp(10), dp(78), 0);
        rootLayout.addView(rotatePill, rotLp);

        setContentView(rootLayout);
    }

    private void applyLayoutMode() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int sw = dm.widthPixels;
        int sh = dm.heightPixels;

        FrameLayout.LayoutParams lp;
        if (layoutMode == 0) {
            // Strict centered 4:3
            int boxW = sw;
            int boxH = Math.round(sw * 3f / 4f);
            if (boxH > sh) {
                boxH = sh;
                boxW = Math.round(sh * 4f / 3f);
            }
            lp = new FrameLayout.LayoutParams(boxW, boxH, Gravity.CENTER);
        } else {
            // Full edge-to-edge
            lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER);
        }
        gameBox.setLayoutParams(lp);
        prefs.edit().putInt(KEY_LAYOUT, layoutMode).apply();
    }

    @SuppressLint("SetJavaScriptEnabled")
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

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl().toString();
                return !(url.startsWith("http://") || url.startsWith("https://"));
            }

            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                injectGamepadGuard(view);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                injectGamepadGuard(view);
                webView.requestFocus();
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onShowCustomView(View view, CustomViewCallback callback) {
                if (customFullscreenView != null) {
                    callback.onCustomViewHidden();
                    return;
                }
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

    private void injectGamepadGuard(WebView view) {
        if (!blockWebGamepad) return;
        String js = "try{Object.defineProperty(navigator,'getGamepads',{configurable:true,value:function(){return [];}});}catch(e){}";
        view.evaluateJavascript(js, null);
    }

    // ===== NATIVE OTG GAMEPAD ENGINE =====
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

    private void updatePillStatus() {
        boolean on = countConnectedGamepads() > 0;
        if (on) {
            menuPill.setText("⚙ OTG ●");
            menuPill.setTextColor(Color.parseColor("#4CFF8C"));
            menuPill.setBackground(roundBox(Color.parseColor("#990A261B"), Color.parseColor("#4CFF8C"), 1, 18));
        } else {
            menuPill.setText("⚙ OTG");
            menuPill.setTextColor(Color.WHITE);
            menuPill.setBackground(roundBox(Color.parseColor("#990F0F1C"), Color.parseColor("#00D9FF"), 1, 18));
        }
    }

    private boolean isGamepadEvent(KeyEvent event) {
        int src = event.getSource();
        return (src & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
            || (src & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
            || (src & InputDevice.SOURCE_DPAD) == InputDevice.SOURCE_DPAD
            || KeyEvent.isGamepadButton(event.getKeyCode());
    }

    private String describeSrc(int src) {
        if (src == 0) return "None";
        switch (src) {
            case SRC_HAT_LEFT:  return "D-Pad Left (Hat)";
            case SRC_HAT_RIGHT: return "D-Pad Right (Hat)";
            case SRC_HAT_UP:    return "D-Pad Up (Hat)";
            case SRC_HAT_DOWN:  return "D-Pad Down (Hat)";
            case SRC_AX_LEFT:   return "Stick Left";
            case SRC_AX_RIGHT:  return "Stick Right";
            case SRC_AX_UP:     return "Stick Up";
            case SRC_AX_DOWN:   return "Stick Down";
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
        listeningActionId = null;
        if (listeningHintText != null) {
            listeningHintText.setText("Saved! Tap another row to remap, or Done.");
            listeningHintText.setTextColor(Color.parseColor("#4CFF8C"));
        }
        TextView tv = mapValueViews.get(actionId);
        if (tv != null) tv.setText(describeSrc(srcCode));
        updatePillStatus();
    }

    private void sendMappedKey(int targetKeyCode, boolean down) {
        long now = SystemClock.uptimeMillis();
        int action = down ? KeyEvent.ACTION_DOWN : KeyEvent.ACTION_UP;
        if (down && heldTargetKeys.contains(targetKeyCode)) return;
        if (!down && !heldTargetKeys.contains(targetKeyCode)) return;
        if (down) heldTargetKeys.add(targetKeyCode);
        else heldTargetKeys.remove(targetKeyCode);

        KeyEvent synth = new KeyEvent(now, now, action, targetKeyCode, 0, 0,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, KeyEvent.FLAG_FROM_SYSTEM,
            InputDevice.SOURCE_KEYBOARD);
        isDispatchingSynthetic = true;
        try {
            if (webView != null) {
                webView.requestFocus();
                webView.dispatchKeyEvent(synth);
            }
        } finally {
            isDispatchingSynthetic = false;
        }
    }

    private boolean handleSourceEvent(int srcCode, boolean down) {
        if (listeningActionId != null) {
            if (down) saveBinding(listeningActionId, srcCode);
            return true;
        }
        boolean matched = false;
        for (ActionDef a : ACTIONS) {
            Integer mapped = bindings.get(a.id);
            if (mapped != null && mapped == srcCode) {
                sendMappedKey(a.targetKeyCode, down);
                matched = true;
            }
        }
        return matched;
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent event) {
        if (isDispatchingSynthetic) return super.dispatchKeyEvent(event);

        int kc = event.getKeyCode();
        if (kc == KeyEvent.KEYCODE_VOLUME_UP || kc == KeyEvent.KEYCODE_VOLUME_DOWN) {
            return super.dispatchKeyEvent(event);
        }

        if (isGamepadEvent(event) || (listeningActionId != null && kc != KeyEvent.KEYCODE_BACK)) {
            updatePillStatus();
            boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
            boolean up = event.getAction() == KeyEvent.ACTION_UP;
            if ((down || up) && event.getRepeatCount() == 0) {
                if (handleSourceEvent(kc, down)) return true;
            } else if (down && event.getRepeatCount() > 0) {
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        int src = event.getSource();
        if ((src & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK
            || (src & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD) {
            updatePillStatus();

            float hatX = event.getAxisValue(MotionEvent.AXIS_HAT_X);
            float hatY = event.getAxisValue(MotionEvent.AXIS_HAT_Y);
            float axX  = event.getAxisValue(MotionEvent.AXIS_X);
            float axY  = event.getAxisValue(MotionEvent.AXIS_Y);

            checkAxisDir(SRC_HAT_LEFT,  hatX < -0.5f, KeyEvent.KEYCODE_DPAD_LEFT);
            checkAxisDir(SRC_HAT_RIGHT, hatX >  0.5f, KeyEvent.KEYCODE_DPAD_RIGHT);
            checkAxisDir(SRC_HAT_UP,    hatY < -0.5f, KeyEvent.KEYCODE_DPAD_UP);
            checkAxisDir(SRC_HAT_DOWN,  hatY >  0.5f, KeyEvent.KEYCODE_DPAD_DOWN);

            checkAxisDir(SRC_AX_LEFT,  axX < -0.45f, KeyEvent.KEYCODE_DPAD_LEFT);
            checkAxisDir(SRC_AX_RIGHT, axX >  0.45f, KeyEvent.KEYCODE_DPAD_RIGHT);
            checkAxisDir(SRC_AX_UP,    axY < -0.45f, KeyEvent.KEYCODE_DPAD_UP);
            checkAxisDir(SRC_AX_DOWN,  axY >  0.45f, KeyEvent.KEYCODE_DPAD_DOWN);
            return true;
        }
        return super.dispatchGenericMotionEvent(event);
    }

    private void checkAxisDir(int srcCode, boolean nowPressed, int defaultFallbackKey) {
        boolean wasPressed = activeAnalogSrc.contains(srcCode);
        if (nowPressed == wasPressed) return;
        if (nowPressed) activeAnalogSrc.add(srcCode);
        else activeAnalogSrc.remove(srcCode);

        if (listeningActionId != null) {
            if (nowPressed) saveBinding(listeningActionId, srcCode);
            return;
        }
        if (!handleSourceEvent(srcCode, nowPressed)) {
            sendMappedKey(defaultFallbackKey, nowPressed);
        }
    }

    // ===== CLEAN MENU (NO NES, NO LIVE OVERLAY CLUTTER) =====
    private void showMenuDialog() {
        String otgState = countConnectedGamepads() > 0 ? "Connected ✓" : "Not detected";
        String[] items = new String[] {
            "🎮  OTG Key Mapping (" + otgState + ")",
            "📐  Screen Size: " + (layoutMode == 0 ? "4:3 Centered (active)" : "Switch to 4:3 Centered"),
            "🖥  Screen Size: " + (layoutMode == 1 ? "FULL Screen (active)" : "Switch to FULL Screen"),
            "↻  Rotation: " + rotationLabel(rotationMode),
            "⚡  Open Direct Game Frame (clean SMBC only)",
            "🔁  Reload Game",
            "🌐  Custom Game URL",
            "🛡  Block Browser Gamepad: " + (blockWebGamepad ? "ON" : "OFF"),
            "👁  Hide Floating Buttons (Back key to reopen)"
        };

        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("SMBC OTG")
            .setItems(items, (d, which) -> {
                switch (which) {
                    case 0: showMappingDialog(); break;
                    case 1: layoutMode = 0; applyLayoutMode(); break;
                    case 2: layoutMode = 1; applyLayoutMode(); break;
                    case 3:
                        rotationMode = (rotationMode + 1) % 4;
                        applyRotationMode();
                        Toast.makeText(this, rotationLabel(rotationMode), Toast.LENGTH_SHORT).show();
                        break;
                    case 4: openDirectIframe(); break;
                    case 5: webView.reload(); break;
                    case 6: showUrlDialog(); break;
                    case 7:
                        blockWebGamepad = !blockWebGamepad;
                        prefs.edit().putBoolean(KEY_BLOCK_WEB_GP, blockWebGamepad).apply();
                        webView.reload();
                        break;
                    case 8:
                        menuPill.setVisibility(View.GONE);
                        rotatePill.setVisibility(View.GONE);
                        Toast.makeText(this, "Hidden! Press Back button to reopen.", Toast.LENGTH_SHORT).show();
                        break;
                }
            })
            .setNegativeButton("Close", null)
            .show();
    }

    private void openDirectIframe() {
        String js = "(function(){var f=document.querySelector('iframe.game_frame, .game_frame iframe, iframe[src*=\"itch.zone\"]');return f?f.src:'';})()";
        webView.evaluateJavascript(js, val -> {
            if (val != null) {
                String clean = val.replace("\"", "").trim();
                if (clean.startsWith("http")) {
                    webView.loadUrl(clean);
                    Toast.makeText(this, "Direct game loaded!", Toast.LENGTH_SHORT).show();
                    return;
                }
            }
            Toast.makeText(this, "Tap 'Run Game' first, then try again!", Toast.LENGTH_SHORT).show();
        });
    }

    private void showUrlDialog() {
        final EditText et = new EditText(this);
        et.setText(webView.getUrl());
        et.setTextColor(Color.WHITE);
        et.setHint("https://...");
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("Game URL")
            .setView(et)
            .setPositiveButton("Open", (d, w) -> {
                String u = et.getText().toString().trim();
                if (u.startsWith("http://") || u.startsWith("https://")) {
                    prefs.edit().putString(KEY_URL, u).apply();
                    webView.loadUrl(u);
                }
            })
            .setNegativeButton("Reset SMBC", (d, w) -> {
                prefs.edit().putString(KEY_URL, DEFAULT_URL).apply();
                webView.loadUrl(DEFAULT_URL);
            })
            .show();
    }

    private void showMappingDialog() {
        mapValueViews.clear();
        listeningActionId = null;

        ScrollView sv = new ScrollView(this);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(dp(14), dp(10), dp(14), dp(10));

        listeningHintText = new TextView(this);
        listeningHintText.setText("Tap any row below, then press your OTG controller button!");
        listeningHintText.setTextColor(Color.parseColor("#00D9FF"));
        listeningHintText.setTextSize(12);
        listeningHintText.setPadding(0, 0, 0, dp(8));
        list.addView(listeningHintText);

        for (ActionDef a : ACTIONS) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(9), dp(10), dp(9));
            row.setBackground(roundBox(Color.parseColor("#11152A"), Color.parseColor("#2A335C"), 1, 8));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            rlp.setMargins(0, 0, 0, dp(6));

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
            row.addView(val);

            row.setOnClickListener(v -> {
                listeningActionId = a.id;
                listeningHintText.setText("WAITING: Press OTG button for → " + a.label);
                listeningHintText.setTextColor(Color.parseColor("#FF5AE0"));
            });
            list.addView(row, rlp);
        }

        Button resetBtn = new Button(this);
        resetBtn.setText("Reset Default Mapping");
        resetBtn.setOnClickListener(v -> {
            SharedPreferences.Editor ed = prefs.edit();
            for (ActionDef a : ACTIONS) ed.remove("bind_" + a.id);
            ed.apply();
            loadBindings();
            for (ActionDef a : ACTIONS) {
                TextView tv = mapValueViews.get(a.id);
                if (tv != null) tv.setText(describeSrc(bindings.get(a.id)));
            }
            listeningActionId = null;
            listeningHintText.setText("Defaults restored!");
        });
        list.addView(resetBtn);
        sv.addView(list);

        mapDialog = new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("OTG Controller Key Mapping")
            .setView(sv)
            .setOnKeyListener((dialog, keyCode, event) -> {
                if (listeningActionId != null && keyCode != KeyEvent.KEYCODE_BACK
                    && event.getAction() == KeyEvent.ACTION_DOWN) {
                    saveBinding(listeningActionId, keyCode);
                    return true;
                }
                return false;
            })
            .setPositiveButton("Done", (d, w) -> {
                listeningActionId = null;
                webView.requestFocus();
            })
            .setOnDismissListener(d -> {
                listeningActionId = null;
                webView.requestFocus();
            })
            .create();
        mapDialog.show();
        if (mapDialog.getWindow() != null) {
            mapDialog.getWindow().getDecorView().setOnGenericMotionListener((v, event) -> {
                if (listeningActionId != null) return dispatchGenericMotionEvent(event);
                return false;
            });
        }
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
        updatePillStatus();
    }

    @Override
    protected void onPause() {
        if (webView != null) webView.onPause();
        super.onPause();
    }
}
