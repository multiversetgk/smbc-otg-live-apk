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
    private static final String NES_URL = "https://multiversetgk.github.io/tgk-nes-4x3-live/";
    private static final String KEY_URL = "last_url";
    private static final String KEY_LAYOUT = "layout_mode"; // 0 = 4:3 LIVE (9:16), 1 = 4:3 MAX, 2 = FULL
    private static final String KEY_ROTATION = "rotation_mode"; // 0=AUTO, 1=PORTRAIT, 2=LANDSCAPE, 3=LANDSCAPE_REV
    private static final String KEY_BLOCK_WEB_GP = "block_web_gp";
    private static final String KEY_STREAM_TITLE = "stream_title";

    // Virtual source codes for analog/hat directions stored in SharedPreferences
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

    // Exact SMBC Revival key bindings!
    private static final ActionDef[] ACTIONS = new ActionDef[] {
        new ActionDef("left",    "Move Left",          KeyEvent.KEYCODE_DPAD_LEFT,  KeyEvent.KEYCODE_DPAD_LEFT),
        new ActionDef("right",   "Move Right",         KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_RIGHT),
        new ActionDef("up",      "Move Up",            KeyEvent.KEYCODE_DPAD_UP,    KeyEvent.KEYCODE_DPAD_UP),
        new ActionDef("down",    "Move Down",          KeyEvent.KEYCODE_DPAD_DOWN,  KeyEvent.KEYCODE_DPAD_DOWN),
        new ActionDef("jump",    "Jump (Z)",           KeyEvent.KEYCODE_Z,          KeyEvent.KEYCODE_BUTTON_A),
        new ActionDef("attack",  "Attack / Run (X)",   KeyEvent.KEYCODE_X,          KeyEvent.KEYCODE_BUTTON_X),
        new ActionDef("special", "Special (C)",        KeyEvent.KEYCODE_C,          KeyEvent.KEYCODE_BUTTON_Y),
        new ActionDef("select",  "Select (A)",         KeyEvent.KEYCODE_A,          KeyEvent.KEYCODE_BUTTON_SELECT),
        new ActionDef("pause",   "Pause / Start",      KeyEvent.KEYCODE_ENTER,      KeyEvent.KEYCODE_BUTTON_START),
        new ActionDef("altb",    "Jump Alt (B->Z)",    KeyEvent.KEYCODE_Z,          KeyEvent.KEYCODE_BUTTON_B)
    };

    private SharedPreferences prefs;
    private FrameLayout rootLayout;
    private LinearLayout stageLayout;
    private LinearLayout topHeader;
    private FrameLayout gameBox;
    private LinearLayout bottomFooter;
    private WebView webView;
    private TextView headerTitle;
    private TextView padStatusBadge;
    private TextView menuPill;
    private TextView rotatePill;
    private int rotationMode = 0;
    private View customFullscreenView;
    private WebChromeClient.CustomViewCallback customViewCallback;

    private final Map<String, Integer> bindings = new HashMap<>();
    private final Set<Integer> activeAnalogSrc = new HashSet<>();
    private final Set<Integer> heldTargetKeys = new HashSet<>();
    private boolean isDispatchingSynthetic = false;
    private boolean blockWebGamepad = true;
    private int layoutMode = 0; // default: 4:3 LIVE (9:16 RE6 frame!)

    // Mapping dialog state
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
        rotationMode = prefs.getInt(KEY_ROTATION, 0);
        blockWebGamepad = prefs.getBoolean(KEY_BLOCK_WEB_GP, true);
        loadBindings();

        buildUI();
        configureWebView();

        String startUrl = prefs.getString(KEY_URL, DEFAULT_URL);
        webView.loadUrl(startUrl);
        applyRotationMode();
        applyLayoutMode();
        updatePadBadge();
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
            case 1: return "Portrait (9:16)";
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
        if (stageLayout != null) {
            stageLayout.post(this::applyLayoutMode);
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
        rootLayout.setBackgroundColor(Color.parseColor("#04040A"));

        stageLayout = new LinearLayout(this);
        stageLayout.setOrientation(LinearLayout.VERTICAL);
        stageLayout.setGravity(Gravity.CENTER);
        stageLayout.setBackgroundColor(Color.parseColor("#070612"));
        rootLayout.addView(stageLayout, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ===== TOP HEADER (RE6 9:16 Live Style) =====
        topHeader = new LinearLayout(this);
        topHeader.setOrientation(LinearLayout.HORIZONTAL);
        topHeader.setGravity(Gravity.CENTER_VERTICAL);
        topHeader.setPadding(dp(12), dp(8), dp(12), dp(8));
        topHeader.setBackground(roundBox(Color.parseColor("#141022"), Color.parseColor("#D81128"), 2, 10));

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        headerTitle = new TextView(this);
        headerTitle.setText(prefs.getString(KEY_STREAM_TITLE, "TGK LIVE // SMBC 4:3"));
        headerTitle.setTextColor(Color.WHITE);
        headerTitle.setTextSize(17);
        headerTitle.setTypeface(null, Typeface.BOLD_ITALIC);
        TextView sub = new TextView(this);
        sub.setText("Super Mario Bros. Crossover • Native OTG");
        sub.setTextColor(Color.parseColor("#00D9FF"));
        sub.setTextSize(11);
        titleCol.addView(headerTitle);
        titleCol.addView(sub);
        topHeader.addView(titleCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        padStatusBadge = new TextView(this);
        padStatusBadge.setText("OTG WAIT");
        padStatusBadge.setTextSize(10);
        padStatusBadge.setTypeface(null, Typeface.BOLD);
        padStatusBadge.setPadding(dp(8), dp(4), dp(8), dp(4));
        padStatusBadge.setTextColor(Color.parseColor("#FF8AA0"));
        padStatusBadge.setBackground(roundBox(Color.parseColor("#301322"), Color.parseColor("#FF385C"), 1, 12));
        topHeader.addView(padStatusBadge);

        // ===== MIDDLE 4:3 GAME BOX =====
        gameBox = new FrameLayout(this);
        gameBox.setBackground(roundBox(Color.BLACK, Color.parseColor("#D81128"), 2, 8));
        gameBox.setPadding(dp(2), dp(2), dp(2), dp(2));

        webView = new WebView(this);
        webView.setFocusable(true);
        webView.setFocusableInTouchMode(true);
        webView.setBackgroundColor(Color.BLACK);
        gameBox.addView(webView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // ===== BOTTOM STREAM FOOTER (RE6 9:16 Live Style) =====
        bottomFooter = new LinearLayout(this);
        bottomFooter.setOrientation(LinearLayout.VERTICAL);
        bottomFooter.setGravity(Gravity.CENTER);
        bottomFooter.setPadding(dp(10), dp(10), dp(10), dp(10));
        bottomFooter.setBackground(roundBox(Color.parseColor("#0E0B1E"), Color.parseColor("#8A37FF"), 2, 10));

        TextView chatLabel = new TextView(this);
        chatLabel.setText("• LIVE CHAT • OTG CONTROLLER •");
        chatLabel.setTextColor(Color.parseColor("#FFE047"));
        chatLabel.setTextSize(13);
        chatLabel.setTypeface(null, Typeface.BOLD_ITALIC);
        chatLabel.setGravity(Gravity.CENTER);
        bottomFooter.addView(chatLabel);

        LinearLayout ctaRow = new LinearLayout(this);
        ctaRow.setOrientation(LinearLayout.HORIZONTAL);
        ctaRow.setGravity(Gravity.CENTER);
        ctaRow.setPadding(0, dp(8), 0, dp(4));
        addCtaChip(ctaRow, "LIKE", "#3FC4FF");
        addCtaChip(ctaRow, "SHARE", "#48F982");
        addCtaChip(ctaRow, "COMMENT", "#C87BFF");
        addCtaChip(ctaRow, "SUBSCRIBE", "#FF4260");
        bottomFooter.addView(ctaRow);

        TextView tipText = new TextView(this);
        tipText.setText("Tap ⚙ top-right for OTG Key Map • Direct Game • 4:3 Layout");
        tipText.setTextColor(Color.parseColor("#8E98BC"));
        tipText.setTextSize(10);
        tipText.setGravity(Gravity.CENTER);
        tipText.setPadding(0, dp(4), 0, 0);
        bottomFooter.addView(tipText);

        stageLayout.addView(topHeader);
        stageLayout.addView(gameBox);
        stageLayout.addView(bottomFooter);

        // ===== FLOATING MENU PILL (non-focusable so it never steals game input!) =====
        menuPill = new TextView(this);
        menuPill.setText("⚙ OTG");
        menuPill.setTextColor(Color.WHITE);
        menuPill.setTextSize(11);
        menuPill.setTypeface(null, Typeface.BOLD);
        menuPill.setPadding(dp(10), dp(6), dp(10), dp(6));
        menuPill.setBackground(roundBox(Color.parseColor("#AA141226"), Color.parseColor("#00D9FF"), 1, 18));
        menuPill.setFocusable(false);
        menuPill.setFocusableInTouchMode(false);
        menuPill.setOnClickListener(v -> showMenuDialog());
        FrameLayout.LayoutParams pillLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP | Gravity.END);
        pillLp.setMargins(0, dp(10), dp(10), 0);
        rootLayout.addView(menuPill, pillLp);

        rotatePill = new TextView(this);
        rotatePill.setText("↻");
        rotatePill.setTextColor(Color.WHITE);
        rotatePill.setTextSize(13);
        rotatePill.setTypeface(null, Typeface.BOLD);
        rotatePill.setPadding(dp(10), dp(4), dp(10), dp(5));
        rotatePill.setBackground(roundBox(Color.parseColor("#AA141226"), Color.parseColor("#FFE047"), 1, 18));
        rotatePill.setFocusable(false);
        rotatePill.setFocusableInTouchMode(false);
        rotatePill.setOnClickListener(v -> {
            rotationMode = (rotationMode + 1) % 4;
            applyRotationMode();
            Toast.makeText(this, "Rotation: " + rotationLabel(rotationMode), Toast.LENGTH_SHORT).show();
        });
        FrameLayout.LayoutParams rotLp = new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
            Gravity.TOP | Gravity.END);
        rotLp.setMargins(0, dp(10), dp(78), 0);
        rootLayout.addView(rotatePill, rotLp);

        setContentView(rootLayout);
    }

    private void addCtaChip(LinearLayout parent, String text, String hex) {
        int col = Color.parseColor(hex);
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(col);
        tv.setTextSize(10);
        tv.setTypeface(null, Typeface.BOLD_ITALIC);
        tv.setPadding(dp(9), dp(5), dp(9), dp(5));
        tv.setBackground(roundBox(Color.parseColor("#090D23"), col, 1, 7));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(4), 0, dp(4), 0);
        parent.addView(tv, lp);
    }

    private void applyLayoutMode() {
        DisplayMetrics dm = getResources().getDisplayMetrics();
        int sw = dm.widthPixels;
        int sh = dm.heightPixels;
        boolean landscape = sw > sh;

        LinearLayout.LayoutParams hLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hLp.setMargins(dp(8), dp(8), dp(8), dp(6));

        LinearLayout.LayoutParams fLp = new LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        fLp.setMargins(dp(8), dp(6), dp(8), dp(8));

        if (layoutMode == 0 && !landscape) {
            // Exact RE6 9:16 Live layout with 4:3 middle game screen!
            int padSide = dp(8);
            int boxW = sw - padSide * 2;
            int boxH = Math.round(boxW * 3f / 4f); // STRICT 4:3!
            int maxH = Math.round(sh * 0.56f);
            if (boxH > maxH) {
                boxH = maxH;
                boxW = Math.round(boxH * 4f / 3f);
            }
            topHeader.setVisibility(View.VISIBLE);
            bottomFooter.setVisibility(View.VISIBLE);
            topHeader.setLayoutParams(hLp);
            bottomFooter.setLayoutParams(fLp);
            LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(boxW, boxH);
            gLp.gravity = Gravity.CENTER_HORIZONTAL;
            gameBox.setLayoutParams(gLp);
            gameBox.setPadding(dp(2), dp(2), dp(2), dp(2));
        } else if (layoutMode == 1 || (layoutMode == 0 && landscape)) {
            // Strict 4:3 MAX centered
            int boxW = sw;
            int boxH = Math.round(sw * 3f / 4f);
            if (boxH > sh) {
                boxH = sh;
                boxW = Math.round(sh * 4f / 3f);
            }
            topHeader.setVisibility(View.GONE);
            bottomFooter.setVisibility(View.GONE);
            LinearLayout.LayoutParams gLp = new LinearLayout.LayoutParams(boxW, boxH);
            gLp.gravity = Gravity.CENTER;
            gameBox.setLayoutParams(gLp);
            gameBox.setPadding(dp(1), dp(1), dp(1), dp(1));
        } else {
            // Full edge-to-edge
            topHeader.setVisibility(View.GONE);
            bottomFooter.setVisibility(View.GONE);
            gameBox.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.MATCH_PARENT));
            gameBox.setPadding(0, 0, 0, 0);
        }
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
        // Desktop UA helps itch.io / Ruffle avoid broken mobile layout throttling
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
                if (rotatePill != null) rotatePill.bringToFront();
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
        // Prevents raw browser Gamepad API from double-firing alongside our native OTG key mapper
        String js = "try{Object.defineProperty(navigator,'getGamepads',{configurable:true,value:function(){return [];}});}catch(e){}";
        view.evaluateJavascript(js, null);
    }

    // ===== NATIVE USB-OTG / BLUETOOTH GAMEPAD HANDLING =====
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
            int v = prefs.getInt("bind_" + a.id, a.defaultSrc);
            bindings.put(a.id, v);
        }
    }

    private void saveBinding(String actionId, int srcCode) {
        bindings.put(actionId, srcCode);
        prefs.edit().putInt("bind_" + actionId, srcCode).apply();
        listeningActionId = null;
        if (listeningHintText != null) {
            listeningHintText.setText("Saved! Tap another button to remap, or close.");
        }
        TextView tv = mapValueViews.get(actionId);
        if (tv != null) tv.setText(describeSrc(srcCode));
        updatePadBadge();
    }

    private void updatePadBadge() {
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
        if (count > 0) {
            padStatusBadge.setText("OTG ON");
            padStatusBadge.setTextColor(Color.parseColor("#4CFF8C"));
            padStatusBadge.setBackground(roundBox(Color.parseColor("#0C3525"), Color.parseColor("#4CFF8C"), 1, 12));
        } else {
            padStatusBadge.setText("OTG WAIT");
            padStatusBadge.setTextColor(Color.parseColor("#FF8AA0"));
            padStatusBadge.setBackground(roundBox(Color.parseColor("#301322"), Color.parseColor("#FF385C"), 1, 12));
        }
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

        // Allow system volume & back key when menu/dialog is open or non-gamepad
        int kc = event.getKeyCode();
        if (kc == KeyEvent.KEYCODE_VOLUME_UP || kc == KeyEvent.KEYCODE_VOLUME_DOWN) {
            return super.dispatchKeyEvent(event);
        }

        if (isGamepadEvent(event) || (listeningActionId != null && kc != KeyEvent.KEYCODE_BACK)) {
            updatePadBadge();
            boolean down = event.getAction() == KeyEvent.ACTION_DOWN;
            boolean up = event.getAction() == KeyEvent.ACTION_UP;
            if ((down || up) && event.getRepeatCount() == 0) {
                if (handleSourceEvent(kc, down)) return true;
            } else if (down && event.getRepeatCount() > 0) {
                // Consume hardware repeats for mapped keys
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
            updatePadBadge();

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
        // First check explicit mapping; if none, auto-use Hat & Left Stick for D-Pad!
        if (!handleSourceEvent(srcCode, nowPressed)) {
            sendMappedKey(defaultFallbackKey, nowPressed);
        }
    }

    // ===== MENU & OTG MAPPING DIALOGS =====
    private void showMenuDialog() {
        String[] items = new String[] {
            "🎮  OTG Controller Key Map",
            "📐  Layout: 4:3 LIVE (9:16 RE6 Frame)",
            "⬜  Layout: 4:3 MAX (Centered)",
            "🖥  Layout: FULL Screen",
            "↻  Rotation: " + rotationLabel(rotationMode) + " (tap to switch)",
            "⚡  Open Direct Game Frame (Remove itch.io bar)",
            "🔁  Reload Game",
            "🕹  Load SMBC Revival",
            "🧱  Load NES 4:3 Live Player",
            "🌐  Custom Game URL",
            "🛡  Block Browser Gamepad: " + (blockWebGamepad ? "ON (Recommended)" : "OFF"),
            "👁  Hide Floating ⚙ Pill (Back key brings menu)"
        };

        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("SMBC OTG Live Controls")
            .setItems(items, (d, which) -> {
                switch (which) {
                    case 0: showMappingDialog(); break;
                    case 1: layoutMode = 0; applyLayoutMode(); break;
                    case 2: layoutMode = 1; applyLayoutMode(); break;
                    case 3: layoutMode = 2; applyLayoutMode(); break;
                    case 4:
                        rotationMode = (rotationMode + 1) % 4;
                        applyRotationMode();
                        Toast.makeText(this, "Rotation: " + rotationLabel(rotationMode), Toast.LENGTH_SHORT).show();
                        break;
                    case 5: openDirectIframe(); break;
                    case 6: webView.reload(); break;
                    case 7: loadAndSaveUrl(DEFAULT_URL); break;
                    case 8: loadAndSaveUrl(NES_URL); break;
                    case 9: showUrlDialog(); break;
                    case 10:
                        blockWebGamepad = !blockWebGamepad;
                        prefs.edit().putBoolean(KEY_BLOCK_WEB_GP, blockWebGamepad).apply();
                        Toast.makeText(this, "Reloading with Block Browser Gamepad: " + (blockWebGamepad ? "ON" : "OFF"), Toast.LENGTH_SHORT).show();
                        webView.reload();
                        break;
                    case 11:
                        menuPill.setVisibility(View.GONE);
                        if (rotatePill != null) rotatePill.setVisibility(View.GONE);
                        Toast.makeText(this, "Hidden! Press Phone Back key anytime to reopen menu.", Toast.LENGTH_SHORT).show();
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
                    Toast.makeText(this, "Direct 4:3 game frame loaded!", Toast.LENGTH_SHORT).show();
                    return;
                }
            }
            Toast.makeText(this, "First tap 'Run Game' on the page, then try again!", Toast.LENGTH_SHORT).show();
        });
    }

    private void loadAndSaveUrl(String url) {
        prefs.edit().putString(KEY_URL, url).apply();
        webView.loadUrl(url);
    }

    private void showUrlDialog() {
        final EditText et = new EditText(this);
        et.setText(webView.getUrl());
        et.setTextColor(Color.WHITE);
        et.setHint("https://...");
        new AlertDialog.Builder(this, AlertDialog.THEME_DEVICE_DEFAULT_DARK)
            .setTitle("Load Custom URL")
            .setView(et)
            .setPositiveButton("Open", (d, w) -> {
                String u = et.getText().toString().trim();
                if (u.startsWith("http://") || u.startsWith("https://")) loadAndSaveUrl(u);
            })
            .setNegativeButton("Cancel", null)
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
                if (listeningActionId != null) {
                    return dispatchGenericMotionEvent(event);
                }
                return false;
            });
        }
    }

    @Override
    public void onBackPressed() {
        if (menuPill.getVisibility() != View.VISIBLE) {
            menuPill.setVisibility(View.VISIBLE);
            if (rotatePill != null) rotatePill.setVisibility(View.VISIBLE);
            showMenuDialog();
            return;
        }
        showMenuDialog();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (webView != null) webView.onResume();
        updatePadBadge();
    }

    @Override
    protected void onPause() {
        if (webView != null) webView.onPause();
        super.onPause();
    }
}
