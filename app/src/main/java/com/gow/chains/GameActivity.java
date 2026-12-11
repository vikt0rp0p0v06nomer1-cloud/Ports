package com.gow.chains;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.content.Context;
import android.app.AlertDialog;
import android.view.InputDevice;
import android.hardware.input.InputManager;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Button;
import android.widget.Toast;
import android.graphics.drawable.GradientDrawable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.Properties;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.os.Handler;
import android.os.Looper;
import android.widget.FrameLayout;
import org.ppsspp.ppsspp.NativeApp;
import org.ppsspp.ppsspp.PpssppActivity;
import org.json.JSONArray;
import org.json.JSONObject;
import java.util.HashMap;
import java.util.Map;

public class GameActivity extends PpssppActivity implements InputManager.InputDeviceListener {
    private TouchPad touchPad;
    private InputManager inputManager;
    private boolean externalPadConnected = false;

    private android.content.SharedPreferences gamePreferences() {
        String name = org.ppsspp.ppsspp.BuildConfig.IS_SOCOM
            ? "socom_audio_video_" + getSharedPreferences("game", MODE_PRIVATE).getString("selected_game", "socom1")
            : (org.ppsspp.ppsspp.BuildConfig.IS_AC ? "ac_audio_video" : (org.ppsspp.ppsspp.BuildConfig.IS_DUO ? "gow_audio_video_" + getSharedPreferences("game", MODE_PRIVATE).getString("selected_game", "chains") : "gow_audio_video"));
        return getSharedPreferences(name, MODE_PRIVATE);
    }

    private void preparePpssppConfig() {
        // v5 throughput profile: adaptive frame pacing and a deeper GPU queue
        // help mid-range devices sustain speed under demanding scenes.
        android.content.SharedPreferences prefs=gamePreferences();
        // One-time migration: fill the complete landscape viewport by default.
        // Users can still disable stretching later from the in-game settings.
        if(!prefs.getBoolean("fullscreen_fill_v1",false)) {
            prefs.edit().putBoolean("stretch",true).putBoolean("fullscreen_fill_v1",true).apply();
        }
        if(!prefs.getBoolean("midrange_profile_v6",false)) {
            android.content.SharedPreferences.Editor e=prefs.edit();
            // Adaptive skipping plus VSync and a short GPU queue improve frame pacing.
            e.putInt("resolution",1)
             .putInt("anisotropy",0)
             .putInt("textureScale",0)
             .putInt("textureType",0)
             .putInt("msaa",0)
             .putInt("frameskip",0)
             .putInt("buffer",1)
             .putInt("textureFilter",0)
             .putInt("backend",1)
             .putBoolean("autoFrameskip",true)
             .putBoolean("vsync",true)
             .putBoolean("highDepth",false)
             .putBoolean("deposterize",false)
             .putBoolean("smart2d",false)
             .putBoolean("skipBufferEffects",true)
             .putBoolean("hardwareTransform",true)
             .putBoolean("softwareSkinning",false)
             .putBoolean("mipmaps",false)
             .putBoolean("trueColor",true)
             .putBoolean("midrange_profile_v6",true)
             .apply();
        }
        writeCustomSettings();
    }

    private void refreshGamepadState() {
        boolean found = false;
        for (int id : InputDevice.getDeviceIds()) {
            InputDevice d = InputDevice.getDevice(id);
            if (d != null && ((d.getSources() & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD || (d.getSources() & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK)) { found = true; break; }
        }
        externalPadConnected = found;
        if (touchPad != null) { if (found) touchPad.releaseAll(); touchPad.invalidate(); }
    }

    @Override public void onInputDeviceAdded(int id) { refreshGamepadState(); }
    @Override public void onInputDeviceRemoved(int id) { refreshGamepadState(); }
    @Override public void onInputDeviceChanged(int id) { refreshGamepadState(); }

    @Override public void onResume() {
        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        super.onResume();
        forceImmersiveLandscapeUi();
        refreshGamepadState();
    }

    @Override public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) forceImmersiveLandscapeUi();
    }

    private void forceImmersiveLandscapeUi() {
        final android.view.Window window = getWindow();
        final View decor = window.getDecorView();

        // Draw edge-to-edge and hide BOTH Android status and navigation bars.
        // The previous legacy flags alone can leave an OEM status-bar strip visible.
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_FULLSCREEN);
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_FORCE_NOT_FULLSCREEN);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            android.view.WindowManager.LayoutParams attrs = window.getAttributes();
            attrs.layoutInDisplayCutoutMode =
                android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            window.setAttributes(attrs);
        }
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false);
            android.view.WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                controller.setSystemBarsBehavior(
                    android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                controller.hide(android.view.WindowInsets.Type.statusBars()
                    | android.view.WindowInsets.Type.navigationBars());
            }
        }
        decor.setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION |
            View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
            View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY |
            View.SYSTEM_UI_FLAG_LOW_PROFILE);
    }

    // Block PPSSPP's native pause/stop shortcuts from controllers and Android Back.
    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        int code = event.getKeyCode();
        if (code == KeyEvent.KEYCODE_BACK || code == KeyEvent.KEYCODE_BUTTON_L2 ||
            code == KeyEvent.KEYCODE_BUTTON_MODE) return true;
        return super.dispatchKeyEvent(event);
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_BUTTON_L2 ||
            keyCode == KeyEvent.KEYCODE_BUTTON_MODE) return true;
        return super.onKeyDown(keyCode, event);
    }

    @Override public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK || keyCode == KeyEvent.KEYCODE_BUTTON_L2 ||
            keyCode == KeyEvent.KEYCODE_BUTTON_MODE) return true;
        return super.onKeyUp(keyCode, event);
    }

    @Override public void onBackPressed() {
        // Intentionally consumed. Use the custom in-game menu instead.
    }

    @Override public void onPause() { if (touchPad != null) touchPad.releaseAll(); super.onPause(); }

    @Override public void onCreate(android.os.Bundle state) {
        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
        preparePpssppConfig();
        super.onCreate(state);
        inputManager = (InputManager)getSystemService(Context.INPUT_SERVICE);
        if (inputManager != null) inputManager.registerInputDeviceListener(this, null);
        touchPad = new TouchPad();
        addContentView(touchPad, new FrameLayout.LayoutParams(-1, -1, Gravity.TOP | Gravity.START));
    }

    @Override public void onDestroy() {
        if (touchPad != null) touchPad.releaseAll();
        if (inputManager != null) inputManager.unregisterInputDeviceListener(this);
        super.onDestroy();
    }

    private final class TouchPad extends View {
        private final Paint p = new Paint(3);
        private final Map<Integer, Integer> held = new HashMap<>(); // pointer -> virtual button index
        private final float[][] defaults = {
            {.12f,.76f},{.25f,.68f},{.25f,.84f},{.19f,.76f},{.31f,.76f},
            {.08f,.18f},{.92f,.18f},{.87f,.58f},{.94f,.68f},{.81f,.69f},{.88f,.80f},{.57f,.91f},{.43f,.91f}
        };
        private final float[][] centers = new float[13][2];
        private final float[] sizes = new float[13];
        // Per-action-button artwork: 0=steel, 1=etched, 2=bronze.
        private final int[] textures = new int[13];
        private boolean editMode = false;
        private int selected = -1;
        private float dragDx, dragDy;
        private boolean grid = true;
        private final int[] keys = {
            -1, KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_BUTTON_L1, KeyEvent.KEYCODE_BUTTON_R1,
            KeyEvent.KEYCODE_BUTTON_Y, KeyEvent.KEYCODE_BUTTON_B,
            KeyEvent.KEYCODE_BUTTON_A, KeyEvent.KEYCODE_BUTTON_X,
            KeyEvent.KEYCODE_BUTTON_START, KeyEvent.KEYCODE_BUTTON_SELECT
        };
        private final String[] labels = {"ANALOG","↑","↓","←","→","L","R","△","○","×","□","START","SELECT"};
        private final String[] editorNames = {"АНАЛОГ","ВВЕРХ","ВНИЗ","ВЛЕВО","ВПРАВО","БЛОК","УКЛОН","СИЛЬНАЯ АТАКА","ЗАХВАТ","ПРЫЖОК","ОБЫЧНАЯ АТАКА","СТАРТ","ВЫБОР"};
        private int analogPointer = -1;

        private final int[] analogAxes = {MotionEvent.AXIS_X, MotionEvent.AXIS_Y};
        private final int[] socomRightAxes = {MotionEvent.AXIS_Z, MotionEvent.AXIS_RZ};
        private final float[] socomRightValues = {0f, 0f};
        private int socomRightPointer = -1;
        private float socomRightStartX, socomRightStartY;
        private final float[] analogValues = {0f, 0f};
        private int swipePointer = -1;
        private float swipeStartX, swipeStartY;
        private int swipeFaceKey = -1;
        private boolean rLatched = false;
        private boolean lLatched = false;
        private boolean compactDpadEnabled = false;
        private int radialPointer = -1;
        private int radialDirection = -1;
        private float radialCenterX, radialCenterY;

        private float knobX, knobY, dynamicBaseX=-1f, dynamicBaseY=-1f;
        private float controlsOpacity = 0.82f;
        private final String layoutPrefsName;

        TouchPad() {
            super(GameActivity.this);
            setBackgroundColor(Color.TRANSPARENT);
            setClickable(true);
            setLongClickable(true);
            // The activity window is already hardware accelerated; avoid a full-screen offscreen layer.
            for (int i=0;i<centers.length;i++) { centers[i][0]=defaults[i][0]; centers[i][1]=defaults[i][1]; sizes[i]=1f; }
            layoutPrefsName="psp_layout";
            android.content.SharedPreferences prefs = getSharedPreferences(layoutPrefsName, MODE_PRIVATE);
            controlsOpacity=Math.max(.20f,Math.min(1f,gamePreferences().getFloat("controls_opacity",.82f)));
            compactDpadEnabled=org.ppsspp.ppsspp.BuildConfig.IS_AC && gamePreferences().getBoolean("compact_dpad",false);
            setAlpha(controlsOpacity);
            String saved = prefs.getString("positions", null);
            if (saved != null) try {
                JSONArray array = new JSONArray(saved);
                for (int i=0;i<Math.min(centers.length,array.length());i++) {
                    JSONObject item = array.getJSONObject(i);
                    centers[i][0]=(float)item.optDouble("x",centers[i][0]);
                    centers[i][1]=(float)item.optDouble("y",centers[i][1]);
                    sizes[i]=Math.max(.65f,Math.min(1.65f,(float)item.optDouble("size",1f)));
                    textures[i]=Math.max(0,Math.min(2,item.optInt("texture",0)));
                }
            } catch (Exception ignored) {}
        }

        private float fastX() { return getWidth() * .80f; }
        private float fastY() { return getHeight() * .08f; }
        private boolean inFastForward(float x,float y) {
            float dx=x-fastX(), dy=y-fastY();
            return dx*dx/(dp(42)*dp(42)) + dy*dy/(dp(17)*dp(17)) <= 1f;
        }
        private float menuX() { return getWidth() * .5f; }
        private float menuY() { return dp(28); }
        private float stopX() { return getWidth() - dp(54); }
        private boolean inStop(float x,float y) { float dx=x-stopX(),dy=y-menuY(); return dx*dx+dy*dy<dp(23)*dp(23); }
        private boolean inMenu(float x,float y) {
            float dx=x-menuX(), dy=y-menuY();
            return dx*dx+dy*dy < dp(39)*dp(39);
        }
        private void saveLayout() {
            try {
                JSONArray array = new JSONArray();
                for (int i=0;i<centers.length;i++) {
                    JSONObject item = new JSONObject();
                    item.put("x", centers[i][0]);
                    item.put("y", centers[i][1]);
                    item.put("size", sizes[i]);
                    item.put("texture", textures[i]);
                    array.put(item);
                }
                getSharedPreferences(layoutPrefsName, MODE_PRIVATE).edit()
                    .putString("positions", array.toString()).apply();
            } catch (org.json.JSONException ignored) {
                // Keep the current layout in memory if serialization fails.
            }
        }

        private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
        private float radius(int i) { return dp(i == 0 ? 43 : (i >= 1 && i <= 4 ? 23 : (i >= 5 && i <= 10 ? 27 : 22))) * sizes[i]; }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            final android.content.SharedPreferences controlPrefs=gamePreferences();
            final boolean hideLr=controlPrefs.getBoolean("hide_lr_buttons",false);
            if (editMode) {
                p.setColor(Color.argb(90,0,0,0)); p.setStyle(Paint.Style.FILL);
                c.drawRect(0,0,getWidth(),getHeight(),p);
                if (grid) {
                    p.setColor(Color.argb(45,255,255,255)); p.setStrokeWidth(dp(1));
                    float step=dp(32);
                    for(float x=0;x<getWidth();x+=step)c.drawLine(x,0,x,getHeight(),p);
                    for(float y=0;y<getHeight();y+=step)c.drawLine(0,y,getWidth(),y,p);
                }
            }
            if (org.ppsspp.ppsspp.BuildConfig.IS_AC || !externalPadConnected || editMode) for (int i=0;i<labels.length;i++) {
                if (org.ppsspp.ppsspp.BuildConfig.IS_COD && i>=7 && i<=10) continue;
                if (org.ppsspp.ppsspp.BuildConfig.IS_AC && !editMode && (i==5 || i==8)) continue;
                if (compactDpadEnabled && i>=2 && i<=4) continue;
                if (!editMode && !controlPrefs.getBoolean("show_control_"+i, true)) continue;
                if (!editMode && (i==5 || i==6) && hideLr) continue;
                float x=(i==0 && analogPointer>=0 && dynamicBaseX>=0 ? dynamicBaseX : centers[i][0]*getWidth()), y=(i==0 && analogPointer>=0 && dynamicBaseY>=0 ? dynamicBaseY : centers[i][1]*getHeight()), r=radius(i);
                if(compactDpadEnabled && i==1) { drawCompactDpad(c); continue; }
                boolean actionTexture = i >= 5 && i <= 10;
                if (org.ppsspp.ppsspp.BuildConfig.IS_SOCOM) {
                    p.setStyle(Paint.Style.FILL); p.setColor(0xff244a36); c.drawCircle(x,y,r,p);
                    p.setColor(0xff557b58); c.drawCircle(x-r*.22f,y-r*.27f,r*.64f,p);
                    p.setColor(0xff9fbd91); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(1.2f)); c.drawCircle(x,y,r-dp(1),p);
                    p.setColor(0xffc5d9b5); p.setStrokeWidth(dp(2)); c.drawCircle(x,y,r-dp(4),p);
                    p.setStyle(Paint.Style.FILL); boolean pressed=held.containsValue(keys[i]);
                    if(pressed){p.setColor(0x887fc78a);c.drawCircle(x,y,r-dp(4),p);}
                    if(i==0) { p.setColor(0xffb7d1a9); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2)); c.drawCircle(x,y,r*.72f,p); p.setStyle(Paint.Style.FILL); p.setColor(0xffdcebd4); c.drawCircle(x+knobX*dp(19),y+knobY*dp(19),dp(13),p); }
                    else if(i>=1 && i<=4) { p.setColor(0xffe0eed8); p.setTextAlign(Paint.Align.CENTER); p.setTypeface(Typeface.DEFAULT_BOLD); p.setTextSize(dp(16)); c.drawText(labels[i],x,y+dp(6),p); }
                    else drawActionIcon(c,i,x,y,r*(pressed?.91f:1f),textures[i]);
                } else if (actionTexture) {
                    p.setStyle(Paint.Style.FILL);
                    int texture=textures[i];
                    int top=0xfff5fbff;
                    int mid=0xffc9e2f2;
                    int edge=0xff789db6;
                    // Avoid allocating a RadialGradient for every button on every frame.
                    p.setColor(mid); c.drawCircle(x,y,r,p);
                    p.setColor(top); c.drawCircle(x-r*.22f,y-r*.28f,r*.56f,p);
                    p.setColor(edge); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(1.2f)); c.drawCircle(x,y,r-dp(2),p);
                    p.setStyle(Paint.Style.FILL);
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2.2f));
                    int trim=0xffeaf7ff;
                    p.setColor(editMode && selected==i ? Color.YELLOW : trim); c.drawCircle(x,y,r-dp(1),p);
                    p.setStrokeWidth(dp(1)); p.setColor(0xff8bb8d2); c.drawCircle(x,y,r-dp(4),p);
                    p.setStyle(Paint.Style.FILL); p.setColor(0x18ffffff);
                    c.drawCircle(x-r*.16f,y-r*.22f,r*.48f,p);
                    boolean pressed = held.containsValue(keys[i]) || (i==6 && rLatched);
                    if (pressed) {
                        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(3));
                        p.setColor(0xff65b9e8); c.drawCircle(x,y,r-dp(2),p);
                        p.setStyle(Paint.Style.FILL); p.setColor(0x5578c9ef);
                        c.drawCircle(x,y,r-dp(5),p);
                    }
                    drawActionIcon(c,i,x,y,r*(pressed ? .91f : 1f),texture);
                } else {
                    p.setStyle(Paint.Style.FILL); p.setColor(org.ppsspp.ppsspp.BuildConfig.IS_AC?0xffcfe7f5:Color.argb(editMode?190:105,30,35,45)); c.drawCircle(x,y,r,p);
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2)); p.setColor(editMode && selected==i ? Color.YELLOW : (org.ppsspp.ppsspp.BuildConfig.IS_AC?0xff8bb8d2:Color.argb(190,225,215,195))); c.drawCircle(x,y,r,p);
                }
                if (!actionTexture && !org.ppsspp.ppsspp.BuildConfig.IS_SOCOM) {
                    p.setStyle(Paint.Style.FILL); p.setColor(Color.WHITE); p.setTypeface(Typeface.DEFAULT_BOLD);
                    p.setTextAlign(Paint.Align.CENTER); p.setTextSize(dp(i==0?10:14)); c.drawText(labels[i],x,y+dp(5),p);
                }
                if (i==0) { p.setColor(org.ppsspp.ppsspp.BuildConfig.IS_SOCOM?0xffdcebd4:(org.ppsspp.ppsspp.BuildConfig.IS_AC?0xff75bce4:Color.argb(210,245,190,95))); c.drawCircle(x+knobX*dp(22),y+knobY*dp(22),dp(15),p); p.setColor(Color.WHITE); }
            }
            if (compactDpadEnabled && !editMode && !externalPadConnected) drawCompactDpad(c);
            p.setStyle(Paint.Style.FILL); p.setColor(Color.argb(220,22,26,34));
            c.drawRoundRect(menuX()-dp(36),menuY()-dp(12),menuX()+dp(36),menuY()+dp(12),dp(8),dp(8),p);
            p.setColor(Color.WHITE); p.setTextAlign(Paint.Align.CENTER); p.setTypeface(Typeface.DEFAULT_BOLD); p.setTextSize(dp(9));
            c.drawText(editMode ? "ГОТОВО" : "МЕНЮ",menuX(),menuY()+dp(3),p);
            p.setColor(Color.argb(235,120,35,28)); c.drawRoundRect(stopX()-dp(22),menuY()-dp(12),stopX()+dp(22),menuY()+dp(12),dp(7),dp(7),p);
            p.setColor(Color.WHITE); p.setTextAlign(Paint.Align.CENTER); p.setTypeface(Typeface.DEFAULT_BOLD); p.setTextSize(dp(8)); c.drawText("СТОП",stopX(),menuY()+dp(3),p);
            // Fully opaque custom plate masks the engine's built-in speed icon.
            // The invisible native hold target underneath preserves hold-to-speed behavior.
            p.setStyle(Paint.Style.FILL); p.setColor(Color.rgb(27,35,42));
            c.drawRoundRect(fastX()-dp(47),fastY()-dp(17),fastX()+dp(47),fastY()+dp(17),dp(9),dp(9),p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(1.2f)); p.setColor(0xffffc477);
            c.drawRoundRect(fastX()-dp(47),fastY()-dp(17),fastX()+dp(47),fastY()+dp(17),dp(9),dp(9),p);
            p.setStyle(Paint.Style.FILL); p.setColor(Color.WHITE); p.setTextAlign(Paint.Align.CENTER);
            p.setTypeface(Typeface.DEFAULT_BOLD); p.setTextSize(dp(9));
            c.drawText("» УСКОРИТЬ",fastX(),fastY()+dp(3),p);
            if(editMode) {
                float by=dp(88), bh=dp(28), buttonW=Math.min(dp(66),getWidth()*.11f);
                String[] tools={"СЕТКА","− РАЗМЕР","+ РАЗМЕР","ВИД","СБРОС"};
                float[] cx={getWidth()*.24f,getWidth()*.37f,getWidth()*.50f,getWidth()*.63f,getWidth()*.76f};
                p.setTextAlign(Paint.Align.CENTER);
                for(int j=0;j<tools.length;j++) {
                    float half=buttonW*.5f;
                    p.setStyle(Paint.Style.FILL); p.setColor(j==4?0xff71302c:0xff243747);
                    c.drawRoundRect(cx[j]-half,by-bh/2,cx[j]+half,by+bh/2,dp(7),dp(7),p);
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(1)); p.setColor(0xffb68b65);
                    c.drawRoundRect(cx[j]-half,by-bh/2,cx[j]+half,by+bh/2,dp(7),dp(7),p);
                    p.setStyle(Paint.Style.FILL); p.setColor(Color.WHITE); p.setTextSize(dp(8));
                    String caption=j==0?(grid?"СЕТКА ✓":"СЕТКА ×"):(j==3&&selected>=5&&selected<=10?tools[j]+" "+(textures[selected]+1)+"/3":tools[j]);
                    c.drawText(caption,cx[j],by+dp(3),p);
                }
                p.setColor(Color.WHITE); p.setTextSize(dp(10));String[] socomEditorNames={"MOVE","DPAD UP • FREELOOK","DPAD DOWN • VISION","DPAD LEFT • GHOST VIEW","DPAD RIGHT • GHOST VIEW","L • TARGET CYCLE / LOCK","R • STANCE / QUICK SELECT","△ • TAC MAP / STATS","○ • INTERACT / RELOAD","× • FIRE WEAPON","□ • TCM","START • PAUSE","SELECT • WEAPON SELECT"}; String selectedName=(selected>=0?("ВЫБРАНО: "+(org.ppsspp.ppsspp.BuildConfig.IS_SOCOM?socomEditorNames[selected]:editorNames[selected])+"  •  "+Math.round(sizes[selected]*100)+"%  •  "+(selected>=5&&selected<=10?("ТЕКСТУРА "+(textures[selected]+1)+"/3"):"СТАНДАРТ")):"ВЫБЕРИ КНОПКУ");
                c.drawText(selectedName,getWidth()/2f,dp(61),p);
            }
        }

        private void drawCompactDpad(Canvas c) {
            float cx=centers[1][0]*getWidth(), cy=centers[1][1]*getHeight();
            float buttonScale=sizes[1];
            if (radialPointer<0) {
                drawRoundButton(c,cx,cy,dp(25)*buttonScale,false);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2.4f)); p.setColor(0xffd9efff);
                c.drawCircle(cx,cy,dp(10),p);
                p.setStyle(Paint.Style.FILL); p.setTextAlign(Paint.Align.CENTER);
                p.setTypeface(Typeface.DEFAULT_BOLD); p.setTextSize(dp(13)); p.setColor(0xffeaf7ff);
                c.drawText("✣",cx,cy+dp(5),p);
                return;
            }
            float d=dp(43)*buttonScale, r=dp(22)*buttonScale;
            drawRoundButton(c,cx,cy-d,r,radialDirection==1); drawDpadIcon(c,1,cx,cy-d,r*.72f);
            drawRoundButton(c,cx,cy+d,r,radialDirection==2); drawDpadIcon(c,2,cx,cy+d,r*.72f);
            drawRoundButton(c,cx-d,cy,r,radialDirection==3); drawDpadIcon(c,3,cx-d,cy,r*.72f);
            drawRoundButton(c,cx+d,cy,r,radialDirection==4); drawDpadIcon(c,4,cx+d,cy,r*.72f);
        }
        private void drawRoundButton(Canvas c,float x,float y,float r,boolean active) {
            p.setStyle(Paint.Style.FILL); p.setColor(0xffcfe7f5); c.drawCircle(x,y,r,p);
            p.setColor(0xfff5fbff); c.drawCircle(x-r*.18f,y-r*.22f,r*.68f,p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2)); p.setColor(active?0xff4b9bc7:0xff8bb8d2); c.drawCircle(x,y,r-dp(1),p);
            p.setStrokeWidth(dp(1)); p.setColor(0xffa9cfe3); c.drawCircle(x,y,r-dp(4),p); p.setStyle(Paint.Style.FILL);
        }
        private void drawDpadIcon(Canvas c,int direction,float x,float y,float scale) {
            c.save(); c.translate(x,y); c.scale(scale/18f,scale/18f);
            p.setColor(0xffe8f5ff); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3.5f);
            p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
            if(direction==1) { c.drawLine(0,-16,0,14,p); c.drawLine(-5,-8,0,-16,p); c.drawLine(5,-8,0,-16,p); p.setStyle(Paint.Style.FILL); c.drawCircle(0,3,3,p); }
            else if(direction==3) { c.drawLine(-13,-10,13,10,p); c.drawLine(-13,10,13,-10,p); c.drawLine(8,6,13,10,p); c.drawLine(8,-6,13,-10,p); }
            else if(direction==4) { c.drawLine(-13,10,13,-12,p); c.drawLine(7,-12,13,-12,p); c.drawLine(-9,6,-14,1,p); }
            else {
                p.setStyle(Paint.Style.FILL); android.graphics.Path fist=new android.graphics.Path();
                fist.moveTo(-12,9); fist.lineTo(-11,-2); fist.quadTo(-10,-6,-7,-5); fist.lineTo(-6,-13); fist.quadTo(-3,-16,0,-12); fist.lineTo(2,-5); fist.lineTo(4,-14); fist.quadTo(7,-16,9,-11); fist.lineTo(10,-4); fist.lineTo(13,-8); fist.quadTo(16,-8,16,-3); fist.lineTo(14,8); fist.quadTo(9,15,1,15); fist.lineTo(-7,14); fist.close(); c.drawPath(fist,p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.6f); p.setColor(0xff66869d); c.drawLine(-7,5,9,5,p);
            }
            c.restore(); p.setStyle(Paint.Style.FILL);
        }
        private int radialHit(float x,float y) {
            float d=dp(43)*sizes[1], r=dp(26)*sizes[1], rr=r*r;
            float dx=x-radialCenterX, dy=y-(radialCenterY-d); if(dx*dx+dy*dy<=rr)return 1;
            dx=x-radialCenterX; dy=y-(radialCenterY+d); if(dx*dx+dy*dy<=rr)return 2;
            dx=x-(radialCenterX-d); dy=y-radialCenterY; if(dx*dx+dy*dy<=rr)return 3;
            dx=x-(radialCenterX+d); dy=y-radialCenterY; if(dx*dx+dy*dy<=rr)return 4;
            return -1;
        }
        private void updateRadial(float x,float y) {
            int next=radialHit(x,y); if(next==radialDirection)return;
            if(radialDirection>0)button(radialDirection,false); radialDirection=next;
            if(radialDirection>0)button(radialDirection,true); invalidate();
        }
        void setCompactDpad(boolean enabled) {
            compactDpadEnabled=org.ppsspp.ppsspp.BuildConfig.IS_AC && enabled;
            if(!compactDpadEnabled && radialDirection>0)button(radialDirection,false);
            radialPointer=-1; radialDirection=-1; invalidate();
        }

        // Restrained, game-style monochrome action pictograms with a single red accent.
        private void drawActionIcon(Canvas c,int index,float x,float y,float r,int texture) {
            if(org.ppsspp.ppsspp.BuildConfig.IS_SOCOM) { drawSocomIcon(c,index,x,y,r); return; }
            if(org.ppsspp.ppsspp.BuildConfig.IS_AC) { drawBloodlinesIcon(c,index,x,y,r); return; }
            c.save();
            c.translate(x,y);
            float scale=r/27f;
            c.scale(scale,scale);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setStyle(Paint.Style.FILL);
            p.setColor(texture==1?0xffd5e2ec:(texture==2?0xffffd28a:0xffe7e3dc));
            if(index==5) { // Guard: solid shield
                android.graphics.Path a=new android.graphics.Path();
                a.moveTo(0,-17); a.lineTo(13,-11); a.lineTo(11,5);
                a.quadTo(8,13,0,18); a.quadTo(-8,13,-11,5); a.lineTo(-13,-11); a.close();
                c.drawPath(a,p);
                p.setColor(0xffa9252b); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.8f);
                c.drawLine(0,-12,0,12,p);
                p.setColor(0xff292729); p.setStrokeWidth(1.5f);
                c.drawLine(-7,-7,7,-7,p);
            } else if(index==6) { // Evade: clean directional roll mark
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(4.2f); p.setColor(0xffe7e3dc);
                c.drawArc(-14,-14,14,14,205,245,false,p);
                p.setColor(0xffb32930); p.setStrokeWidth(3.2f);
                c.drawArc(-8,-8,8,8,25,235,false,p);
                p.setStyle(Paint.Style.FILL); p.setColor(0xffe7e3dc);
                android.graphics.Path a=new android.graphics.Path();
                a.moveTo(10,-17); a.lineTo(19,-15); a.lineTo(13,-8); a.close(); c.drawPath(a,p);
            } else if(index==7 || index==10) { // Strong / light strike: fists, deliberately distinct
                android.graphics.Path fist=new android.graphics.Path();
                if(index==7) {
                    fist.moveTo(-14,8); fist.lineTo(-13,-3); fist.quadTo(-12,-7,-8,-6);
                    fist.lineTo(-7,-14); fist.quadTo(-5,-17,-2,-14); fist.lineTo(0,-7);
                    fist.lineTo(2,-17); fist.quadTo(5,-19,7,-15); fist.lineTo(8,-6);
                    fist.lineTo(11,-12); fist.quadTo(14,-13,15,-8); fist.lineTo(14,5);
                    fist.quadTo(11,14,2,15); fist.lineTo(-8,14); fist.close();
                } else {
                    fist.moveTo(-14,7); fist.lineTo(-12,-2); fist.quadTo(-11,-6,-7,-5);
                    fist.lineTo(-6,-10); fist.quadTo(-4,-13,-1,-10); fist.lineTo(1,-5);
                    fist.lineTo(3,-11); fist.quadTo(6,-13,8,-9); fist.lineTo(9,-4);
                    fist.lineTo(12,-7); fist.quadTo(15,-7,15,-2); fist.lineTo(13,6);
                    fist.quadTo(10,12,2,13); fist.lineTo(-8,12); fist.close();
                }
                c.drawPath(fist,p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.1f); p.setColor(0xff242326);
                c.drawLine(-8,5,8,5,p);
                p.setStrokeWidth(2.5f); p.setColor(0xffa9252b);
                if(index==7) {
                    c.drawLine(-17,-15,-13,-11,p); c.drawLine(0,-22,0,-17,p); c.drawLine(17,-15,13,-11,p);
                } else {
                    c.drawLine(-16,-13,-12,-9,p);
                }
            } else if(index==8) { // Grab: open hand
                android.graphics.Path hand=new android.graphics.Path();
                hand.moveTo(-11,7); hand.lineTo(-13,-1); hand.quadTo(-13,-5,-9,-6);
                hand.quadTo(-6,-6,-5,-1); hand.lineTo(-5,-14);
                hand.quadTo(-4,-17,-1,-15); hand.lineTo(1,-4);
                hand.lineTo(2,-16); hand.quadTo(5,-18,7,-14); hand.lineTo(8,-3);
                hand.lineTo(10,-10); hand.quadTo(13,-12,14,-7); hand.lineTo(13,7);
                hand.quadTo(10,16,0,16); hand.quadTo(-8,15,-11,7); hand.close();
                c.drawPath(hand,p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.8f); p.setColor(0xffa9252b);
                c.drawLine(-6,6,7,6,p);
            } else if(index==9) { // Jump: compact airborne figure
                c.drawCircle(0,-13,4.5f,p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(3.8f); p.setColor(0xffe7e3dc);
                c.drawLine(0,-7,1,3,p);
                c.drawLine(0,-4,-10,-11,p); c.drawLine(0,-4,10,-12,p);
                c.drawLine(1,3,-10,12,p); c.drawLine(1,3,12,9,p);
                p.setStrokeWidth(2.6f); p.setColor(0xffa9252b);
                c.drawLine(-15,-17,-11,-13,p); c.drawLine(15,-18,11,-14,p);
            }
            c.restore();
        }

        private void drawSocomIcon(Canvas c,int index,float x,float y,float r) {
            c.save(); c.translate(x,y); float k=r/27f; c.scale(k,k);
            p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(0xffe2f2df); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.7f);
            if(index==5) { c.drawCircle(0,0,13,p); c.drawLine(-20,0,-7,0,p); c.drawLine(7,0,20,0,p); c.drawLine(0,-20,0,-7,p); c.drawLine(0,7,0,20,p); c.drawCircle(0,0,3,p); }
            else if(index==6) { c.drawCircle(0,0,15,p); c.drawArc(-9,-9,9,9,-90,270,false,p); c.drawLine(0,-21,0,-14,p); c.drawLine(0,14,0,21,p); }
            else if(index==7) { // seated soldier silhouette
                p.setStyle(Paint.Style.FILL); p.setColor(0xffd9ebd4);
                c.drawCircle(-5,-14,4.5f,p);
                android.graphics.Path seated=new android.graphics.Path();
                seated.moveTo(-9,-8); seated.quadTo(-13,-4,-10,1);
                seated.lineTo(-5,5); seated.lineTo(4,5);
                seated.quadTo(8,5,8,1); seated.lineTo(3,-2);
                seated.lineTo(1,-8); seated.lineTo(7,-4);
                seated.lineTo(13,-7); seated.lineTo(15,-3);
                seated.lineTo(6,2); seated.quadTo(3,4,0,2);
                seated.lineTo(-4,0); seated.lineTo(-8,8);
                seated.lineTo(-16,8); seated.lineTo(-16,4);
                seated.lineTo(-11,3); seated.lineTo(-13,-2);
                seated.quadTo(-16,-8,-9,-8); seated.close(); c.drawPath(seated,p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.8f); p.setColor(0xff294b36);
                c.drawLine(-8,-7,-5,-3,p); c.drawLine(-5,-3,2,-2,p); c.drawLine(2,-2,8,1,p);
            }
            else if(index==8) { c.drawRoundRect(-13,-10,12,10,5,5,p); c.drawLine(-8,-2,-2,5,p); c.drawLine(-2,5,10,-7,p); }
            else if(index==9) { c.drawRoundRect(-13,-7,9,7,2,2,p); c.drawLine(9,-4,19,-4,p); c.drawLine(9,4,16,4,p); c.drawLine(-7,7,-7,15,p); c.drawLine(0,7,0,12,p); }
            else if(index==10) { // open palm silhouette
                p.setStyle(Paint.Style.FILL); p.setColor(0xffd9ebd4);
                android.graphics.Path palm=new android.graphics.Path();
                palm.moveTo(-9,16); palm.quadTo(-13,14,-13,9);
                palm.lineTo(-17,1); palm.quadTo(-18,-3,-15,-4);
                palm.quadTo(-12,-5,-10,0); palm.lineTo(-8,3);
                palm.lineTo(-9,-14); palm.quadTo(-9,-19,-6,-19);
                palm.quadTo(-2,-19,-2,-14); palm.lineTo(-2,-3);
                palm.lineTo(-1,-18); palm.quadTo(0,-22,3,-20);
                palm.quadTo(6,-19,5,-15); palm.lineTo(5,-2);
                palm.lineTo(7,-15); palm.quadTo(8,-19,11,-17);
                palm.quadTo(14,-16,12,-11); palm.lineTo(11,1);
                palm.lineTo(14,-7); palm.quadTo(17,-10,19,-7);
                palm.quadTo(21,-5,18,1); palm.lineTo(13,13);
                palm.quadTo(11,18,5,18); palm.lineTo(-5,18);
                palm.quadTo(-8,18,-9,16); palm.close(); c.drawPath(palm,p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.8f); p.setColor(0xff294b36);
                c.drawLine(-6,-12,-6,-3,p); c.drawLine(1,-13,1,-3,p);
                c.drawLine(9,-11,8,-2,p); c.drawLine(-11,7,-5,11,p);
            }
            else if(index==11) { c.drawRoundRect(-13,-15,13,15,3,3,p); p.setStyle(Paint.Style.FILL); c.drawRect(-6,-8,-2,8,p); c.drawRect(2,-8,6,8,p); }
            else if(index==12) { c.drawCircle(0,0,15,p); c.drawLine(-9,0,9,0,p); c.drawLine(0,-9,0,9,p); c.drawCircle(0,0,4,p); }
            c.restore(); p.setStyle(Paint.Style.FILL);
        }

        private void drawBloodlinesIcon(Canvas c,int index,float x,float y,float r) {
            c.save(); c.translate(x,y); float k=r/27f; c.scale(k,k);
            p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
            if(index==6) { // R: engraved assassin crest, no letter
                p.setStyle(Paint.Style.FILL); p.setColor(0xfff4fbff);
                android.graphics.Path crest=new android.graphics.Path();
                crest.moveTo(0,-19); crest.lineTo(12,-10); crest.lineTo(8,2); crest.lineTo(3,15);
                crest.lineTo(0,9); crest.lineTo(-3,15); crest.lineTo(-8,2); crest.lineTo(-12,-10); crest.close(); c.drawPath(crest,p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2); p.setColor(0xff83b7d5);
                c.drawLine(-8,-7,8,-7,p); c.drawLine(0,-11,0,12,p);
            } else if(index==7) { // target: inverted, fully filled triangle
                p.setStyle(Paint.Style.FILL); p.setColor(0xffeaf7ff);
                android.graphics.Path tri=new android.graphics.Path(); tri.moveTo(-16,-11); tri.lineTo(16,-11); tri.lineTo(0,17); tri.close(); c.drawPath(tri,p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.5f); p.setColor(0xff7898ad); c.drawPath(tri,p);
            } else if(index==10) { // square: standalone detailed clenched fist, no frame
                p.setStyle(Paint.Style.FILL); p.setColor(0xffedf7ff);
                android.graphics.Path fist=new android.graphics.Path();
                fist.moveTo(-13,8); fist.quadTo(-15,4,-13,0); fist.lineTo(-11,-6); fist.quadTo(-10,-9,-7,-8);
                fist.lineTo(-7,-15); fist.quadTo(-5,-19,-2,-16); fist.lineTo(0,-8);
                fist.lineTo(2,-17); fist.quadTo(5,-20,7,-16); fist.lineTo(8,-7);
                fist.lineTo(11,-13); fist.quadTo(14,-15,15,-10); fist.lineTo(15,1);
                fist.quadTo(14,11,7,15); fist.quadTo(0,18,-8,14); fist.quadTo(-13,12,-13,8); fist.close(); c.drawPath(fist,p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.5f); p.setColor(0xff7895a8);
                c.drawLine(-7,-5,-2,-4,p); c.drawLine(1,-5,6,-5,p); c.drawLine(8,-2,12,-3,p);
                c.drawLine(-8,5,8,8,p); c.drawLine(-4,11,6,12,p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.2f); p.setColor(0xffc7eaff); c.drawLine(-12,17,10,17,p);
            } else if(index==9) {
                if(rLatched) { // R held: sprinting leap
                    p.setStyle(Paint.Style.FILL); p.setColor(0xffeaf7ff); c.drawCircle(1,-13,4,p);
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(4); p.setColor(0xffeaf7ff);
                    c.drawLine(0,-8,3,3,p); c.drawLine(1,-5,-12,-12,p); c.drawLine(1,-5,13,-14,p);
                    c.drawLine(3,3,-12,13,p); c.drawLine(3,3,15,8,p);
                    p.setStrokeWidth(2); p.setColor(0xff8ed7ff); c.drawLine(-17,-15,-12,-12,p); c.drawLine(13,-18,17,-14,p);
                } else { // L released: praying hands
                    p.setStyle(Paint.Style.FILL); p.setColor(0xffeaf7ff);
                    android.graphics.Path hands=new android.graphics.Path();
                    hands.moveTo(-15,12); hands.lineTo(-11,5); hands.lineTo(-6,-5); hands.lineTo(-3,-17); hands.quadTo(0,-20,1,-15);
                    hands.lineTo(1,-4); hands.lineTo(4,-17); hands.quadTo(7,-20,8,-15); hands.lineTo(8,-4);
                    hands.lineTo(14,7); hands.lineTo(10,14); hands.lineTo(4,10); hands.lineTo(0,4); hands.lineTo(-5,11); hands.close(); c.drawPath(hands,p);
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.8f); p.setColor(0xff7898ad); c.drawLine(0,-12,0,5,p); c.drawLine(-9,7,-3,13,p); c.drawLine(9,7,3,13,p);
                }
            }
            c.restore(); p.setStyle(Paint.Style.FILL);
        }

        private int editorToolAt(float x,float y) {
            float by=dp(88), bh=dp(28), buttonW=Math.min(dp(66),getWidth()*.11f);
            if(Math.abs(y-by)>bh*.5f+dp(7)) return -1;
            float[] cx={getWidth()*.24f,getWidth()*.37f,getWidth()*.50f,getWidth()*.63f,getWidth()*.76f};
            for(int i=0;i<cx.length;i++) if(Math.abs(x-cx[i])<=buttonW*.5f+dp(8)) return i;
            return -1;
        }
        private int hit(float x,float y) {
            final android.content.SharedPreferences controlPrefs=gamePreferences();
            final boolean hideLr=controlPrefs.getBoolean("hide_lr_buttons",false);
            int best=-1; float dist=Float.MAX_VALUE;
            for(int i=0;i<centers.length;i++) {
                if(org.ppsspp.ppsspp.BuildConfig.IS_COD && i>=7 && i<=10) continue;
                if(org.ppsspp.ppsspp.BuildConfig.IS_AC && !editMode && (i==5 || i==8)) continue;
                if(compactDpadEnabled && i>=2 && i<=4) continue;
                if(!editMode && !controlPrefs.getBoolean("show_control_"+i, true)) continue;
                if(!editMode && (i==5 || i==6) && hideLr) continue;
                float cx=(i==0 && analogPointer>=0 && dynamicBaseX>=0 ? dynamicBaseX : centers[i][0]*getWidth());
                float cy=(i==0 && analogPointer>=0 && dynamicBaseY>=0 ? dynamicBaseY : centers[i][1]*getHeight());
                float dx=x-cx, dy=y-cy;
                float d=dx*dx+dy*dy, r=radius(i)*1.5f;
                if(d<r*r && d<dist){best=i;dist=d;}
            }
            return best;
        }
        private void key(int code, boolean down) {
            if(code>=0) {
                if(down) NativeApp.keyDown(NativeApp.DEVICE_ID_PAD_0,code,false);
                else NativeApp.keyUp(NativeApp.DEVICE_ID_PAD_0,code);
            }
        }
        private void button(int index, boolean down) {
            if(index>0 && index<keys.length) key(keys[index],down);
        }
        private void toggleR() {
            rLatched=!rLatched;
            key(KeyEvent.KEYCODE_BUTTON_R1,rLatched);
            invalidate();
        }
        private void toggleL() {
            lLatched=!lLatched;
            key(KeyEvent.KEYCODE_BUTTON_L1,lLatched);
            invalidate();
        }
        private void updateSwipeChord(float x,float y) {
            float dx=x-swipeStartX, dy=y-swipeStartY;
            if(Math.abs(dx)+Math.abs(dy)<dp(22)) return;
            int next;
            if(Math.abs(dx)>Math.abs(dy))
                next=dx>0 ? KeyEvent.KEYCODE_BUTTON_B : KeyEvent.KEYCODE_BUTTON_X;
            else
                next=dy>0 ? KeyEvent.KEYCODE_BUTTON_A : KeyEvent.KEYCODE_BUTTON_Y;
            if(next!=swipeFaceKey) {
                if(swipeFaceKey>=0) key(swipeFaceKey,false);
                swipeFaceKey=next;
                key(KeyEvent.KEYCODE_BUTTON_L1,true);
                key(swipeFaceKey,true);
            }
        }
        private void endSwipeChord() {
            if(swipeFaceKey>=0) key(swipeFaceKey,false);
            if(swipePointer>=0) key(KeyEvent.KEYCODE_BUTTON_L1,false);
            swipeFaceKey=-1;
            swipePointer=-1;
        }
        private void setAnalog(float x,float y) {
            analogValues[0]=Math.max(-1f,Math.min(1f,x));
            analogValues[1]=Math.max(-1f,Math.min(1f,y));
            knobX=analogValues[0]; knobY=analogValues[1]; invalidate();
            NativeApp.joystickAxis(NativeApp.DEVICE_ID_PAD_0,analogAxes,analogValues,2);
        }
        private void clearAnalog(){setAnalog(0,0);}


        @Override public boolean onTouchEvent(MotionEvent e) {
            int action=e.getActionMasked(), index=e.getActionIndex(), pid=e.getPointerId(index);
            if (editMode) {
                if (action==MotionEvent.ACTION_DOWN) {
                    float tx=e.getX(), ty=e.getY(), toolbarY=dp(88);
                    // Toolbar hit-testing must precede the broad menu hit area:
                    // the old menu radius overlapped the "+ РАЗМЕР" toolbar button.
                    int tool=editorToolAt(tx,ty);
                    if(tool>=0) {
                        if(tool==0) grid=!grid;
                        else if(tool==1 && selected>=0 && selected<centers.length) sizes[selected]=Math.max(.60f,sizes[selected]-.10f);
                        else if(tool==2 && selected>=0 && selected<centers.length) sizes[selected]=Math.min(1.65f,sizes[selected]+.10f);
                        else if(tool==3 && selected>=5 && selected<=10) textures[selected]=(textures[selected]+1)%3;
                        else if(tool==4) {if(selected>=0 && selected<centers.length) { centers[selected][0]=defaults[selected][0]; centers[selected][1]=defaults[selected][1]; sizes[selected]=1f; textures[selected]=0; }
                        else { for(int i=0;i<centers.length;i++){centers[i][0]=defaults[i][0];centers[i][1]=defaults[i][1];sizes[i]=1f;textures[i]=0;} }
                        }
                        saveLayout(); invalidate(); return true;
                    }
                    if (inMenu(tx,ty)) { saveLayout(); editMode=false; selected=-1; invalidate(); return true; }
                    selected=hit(tx,ty);
                    if(selected>=0 && selected<centers.length) { dragDx=centers[selected][0]*getWidth()-tx; dragDy=centers[selected][1]*getHeight()-ty; }
                    invalidate(); return true;
                }
                if(action==MotionEvent.ACTION_MOVE && selected>=0 && selected<centers.length) {
                    float marginX=(radius(selected)+dp(4))/Math.max(1,getWidth());
                    float marginY=(radius(selected)+dp(8))/Math.max(1,getHeight());
                    float nx=Math.max(marginX,Math.min(1f-marginX,(e.getX()+dragDx)/getWidth()));
                    float ny=Math.max(marginY,Math.min(1f-marginY,(e.getY()+dragDy)/getHeight()));
                    if(grid) {
                        float sx=dp(16)/getWidth(), sy=dp(16)/getHeight();
                        nx=Math.round(nx/sx)*sx;
                        ny=Math.round(ny/sy)*sy;
                    }
                    nx=Math.max(marginX,Math.min(1f-marginX,nx));
                    ny=Math.max(marginY,Math.min(1f-marginY,ny));
                    // Reserve the upper-center strip for editor controls and instructions.
                    float toolbarLeft=getWidth()*.18f, toolbarRight=getWidth()*.82f;
                    float toolbarTop=dp(45), toolbarBottom=dp(108);
                    float candidateX=nx*getWidth(), candidateY=ny*getHeight();
                    if(candidateX>toolbarLeft && candidateX<toolbarRight &&
                       candidateY>toolbarTop && candidateY<toolbarBottom) {
                        invalidate(); return true;
                    }
                    boolean overlap=false;
                    for(int i=0;i<centers.length;i++) if(i!=selected) {
                        float dx=(nx-centers[i][0])*getWidth(), dy=(ny-centers[i][1])*getHeight();
                        float min=radius(selected)+radius(i)+dp(7);
                        if(dx*dx+dy*dy<min*min){overlap=true;break;}
                    }
                    if(!overlap) { centers[selected][0]=nx; centers[selected][1]=ny; }
                    invalidate(); return true;
                }
                if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL) {
                    // Keep selection active after dragging so toolbar actions apply to it.
                    saveLayout(); invalidate(); return true;
                }
                return true;
            }
            if(action==MotionEvent.ACTION_DOWN || action==MotionEvent.ACTION_POINTER_DOWN) {
                float x=e.getX(index), y=e.getY(index);
                if(org.ppsspp.ppsspp.BuildConfig.IS_AC && compactDpadEnabled && action==MotionEvent.ACTION_DOWN) {
                    float cx=centers[1][0]*getWidth(), cy=centers[1][1]*getHeight(), rr=radius(1)*1.25f, dx=x-cx, dy=y-cy;
                    if(dx*dx+dy*dy<=rr*rr) { radialPointer=pid; radialCenterX=cx; radialCenterY=cy; radialDirection=-1; invalidate(); return true; }
                }
                if(action==MotionEvent.ACTION_DOWN && inMenu(x,y)) { editMode=true; releaseAll(); invalidate(); return true; }
                if(action==MotionEvent.ACTION_DOWN && inStop(x,y)) { releaseAll(); showStopSettings(); return true; }

                if (org.ppsspp.ppsspp.BuildConfig.IS_SOCOM && action==MotionEvent.ACTION_DOWN && x>=getWidth()*.52f && hit(x,y)<0) {
                    socomRightPointer=pid; socomRightStartX=x; socomRightStartY=y;
                    key(KeyEvent.KEYCODE_DPAD_RIGHT,true);
                    socomRightValues[0]=0f; socomRightValues[1]=0f;
                    NativeApp.joystickAxis(NativeApp.DEVICE_ID_PAD_0,socomRightAxes,socomRightValues,2);
                    invalidate(); return true;
                }

                // Let PPSSPP's native Unthrottle touch control receive this touch.
                if(inFastForward(x,y)) return false;
                if(externalPadConnected && !org.ppsspp.ppsspp.BuildConfig.IS_AC) return false;
                int b=hit(x,y);
                if (action==MotionEvent.ACTION_DOWN && b<0 && x<getWidth()*0.42f && y>getHeight()*0.42f) b=0;
                if(action==MotionEvent.ACTION_DOWN && b<0 && x>=getWidth()*.52f) {
                    swipePointer=pid; swipeStartX=x; swipeStartY=y; swipeFaceKey=-1;
                    return true;
                }
                // Pass ordinary gameplay touches through to PPSSPP's rendering surface.
                if (action == MotionEvent.ACTION_DOWN && b < 0) return false;
                if(b==0){analogPointer=pid; dynamicBaseX=x; dynamicBaseY=y; setAnalog(0,0);}
                else if(b==6 && org.ppsspp.ppsspp.BuildConfig.IS_SOCOM){held.put(pid,b);button(b,true);}
                else if(b==6){toggleR();}
                else if(org.ppsspp.ppsspp.BuildConfig.IS_AC && b==9){toggleL(); held.put(pid,b); button(b,true);}
                else if(b>0){held.put(pid,b);button(b,true);}
                invalidate(); return true;
            }
            if(action==MotionEvent.ACTION_MOVE) {
                if (socomRightPointer>=0) {
                    for(int i=0;i<e.getPointerCount();i++) if(e.getPointerId(i)==socomRightPointer) {
                        float dx=(e.getX(i)-socomRightStartX)/(getWidth()*.20f);
                        float dy=(e.getY(i)-socomRightStartY)/(getHeight()*.28f);
                        socomRightValues[0]=Math.max(-1f,Math.min(1f,dx));
                        socomRightValues[1]=Math.max(-1f,Math.min(1f,dy));
                        NativeApp.joystickAxis(NativeApp.DEVICE_ID_PAD_0,socomRightAxes,socomRightValues,2);
                    }
                    return true;
                }
                if(radialPointer>=0) { for(int i=0;i<e.getPointerCount();i++) if(e.getPointerId(i)==radialPointer) updateRadial(e.getX(i),e.getY(i)); return true; }
                if(analogPointer>=0) for(int i=0;i<e.getPointerCount();i++) if(e.getPointerId(i)==analogPointer) {
                    float dx=(e.getX(i)-dynamicBaseX)/radius(0);
                    float dy=(e.getY(i)-dynamicBaseY)/radius(0);
                    setAnalog(dx,dy);
                }
                if(swipePointer>=0) for(int i=0;i<e.getPointerCount();i++) if(e.getPointerId(i)==swipePointer)
                    updateSwipeChord(e.getX(i),e.getY(i));
                return true;
            }
            if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_POINTER_UP || action==MotionEvent.ACTION_CANCEL) {
                if(action==MotionEvent.ACTION_CANCEL){releaseAll();return true;}
                if(socomRightPointer==pid) {
                    socomRightPointer=-1;
                    socomRightValues[0]=0f; socomRightValues[1]=0f;
                    NativeApp.joystickAxis(NativeApp.DEVICE_ID_PAD_0,socomRightAxes,socomRightValues,2);
                    key(KeyEvent.KEYCODE_DPAD_RIGHT,false);
                    key(KeyEvent.KEYCODE_DPAD_RIGHT,true);
                    key(KeyEvent.KEYCODE_DPAD_RIGHT,false);
                    invalidate(); return true;
                }
                if(radialPointer==pid) { if(radialDirection>0)button(radialDirection,false); radialPointer=-1; radialDirection=-1; invalidate(); return true; }
                if(analogPointer==pid){analogPointer=-1;dynamicBaseX=-1f;dynamicBaseY=-1f;clearAnalog();}
                if(swipePointer==pid) endSwipeChord();
                Integer b=held.remove(pid); if(b!=null)button(b,false);
                invalidate(); return true;
            }
            return true;
        }
        void releaseAll(){
            for(Integer b:held.values())button(b,false); held.clear();
            if(swipePointer>=0) endSwipeChord();
            if (socomRightPointer>=0) {
                socomRightPointer=-1;
                socomRightValues[0]=0f; socomRightValues[1]=0f;
                NativeApp.joystickAxis(NativeApp.DEVICE_ID_PAD_0,socomRightAxes,socomRightValues,2);
                key(KeyEvent.KEYCODE_DPAD_RIGHT,false);
            }
            if(radialDirection>0)button(radialDirection,false);
            radialPointer=-1; radialDirection=-1;
            if(rLatched){rLatched=false;key(KeyEvent.KEYCODE_BUTTON_R1,false);}
            if(lLatched){lLatched=false;key(KeyEvent.KEYCODE_BUTTON_L1,false);}
            analogPointer=-1; dynamicBaseX=-1f; dynamicBaseY=-1f; clearAnalog();
        }
    }

    private void addOpacitySetting(LinearLayout page, android.content.SharedPreferences prefs) {
        addSection(page,"ПРОЗРАЧНОСТЬ ЭКРАННЫХ КНОПОК");
        TextView label=new TextView(this);
        int initial=Math.round(prefs.getFloat("controls_opacity",.82f)*100f);
        label.setText("Непрозрачность: "+initial+"%");
        label.setTextColor(0xffeee2cc); label.setTextSize(12); page.addView(label);
        SeekBar bar=new SeekBar(this); bar.setMax(80);
        bar.setProgress(Math.max(0,Math.min(80,initial-20)));
        page.addView(bar,new LinearLayout.LayoutParams(-1,dpStatic(42)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar seek,int progress,boolean fromUser) {
                int value=progress+20; label.setText("Непрозрачность: "+value+"%");
                if(fromUser && touchPad!=null) { touchPad.controlsOpacity=value/100f; touchPad.setAlpha(touchPad.controlsOpacity); touchPad.invalidate(); }
            }
            public void onStartTrackingTouch(SeekBar seek) {}
            public void onStopTrackingTouch(SeekBar seek) {
                prefs.edit().putFloat("controls_opacity",(seek.getProgress()+20)/100f).apply();
            }
        });
    }

    private void showStopSettings() {
        NativeApp.pause();
        final android.content.SharedPreferences prefs = gamePreferences();
        final java.util.Map<String,Integer> values = new java.util.HashMap<>();
        final java.util.Map<String,Boolean> toggles = new java.util.HashMap<>();
        final android.app.Dialog dialog = new android.app.Dialog(this);
        final int gold = 0xffffc477, pale = 0xffeee2cc, muted = 0xff9d9282, red = 0xffa83232;
        final android.graphics.drawable.GradientDrawable panelBg = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xff24201d,0xff100f10});
        panelBg.setStroke(dpStatic(1),0xff75553a);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.HORIZONTAL);
        root.setPadding(dpStatic(12),dpStatic(10),dpStatic(12),dpStatic(10));
        root.setBackgroundColor(0xff09090b);

        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.VERTICAL);
        nav.setPadding(dpStatic(10),dpStatic(12),dpStatic(10),dpStatic(10));
        nav.setBackground(panelBg);
        LinearLayout.LayoutParams navLp = new LinearLayout.LayoutParams(dpStatic(190),-1);
        navLp.rightMargin=dpStatic(10); root.addView(nav,navLp);

        TextView crest = new TextView(this);
        crest.setText(org.ppsspp.ppsspp.BuildConfig.IS_SOCOM ? "SOCOM" : (org.ppsspp.ppsspp.BuildConfig.IS_COD ? "CALL OF DUTY" : (org.ppsspp.ppsspp.BuildConfig.IS_AC ? "ASSASSIN’S CREED" : "GOD OF WAR")));
        crest.setTextColor(gold); crest.setTextSize(19); crest.setTypeface(Typeface.DEFAULT_BOLD);
        crest.setGravity(Gravity.CENTER); crest.setPadding(0,dpStatic(8),0,dpStatic(2)); nav.addView(crest);
        TextView subtitle = new TextView(this);
        subtitle.setText(org.ppsspp.ppsspp.BuildConfig.IS_SOCOM ? "FIRETEAM BRAVO TRILOGY" : (org.ppsspp.ppsspp.BuildConfig.IS_COD ? "ROADS TO VICTORY" : (org.ppsspp.ppsspp.BuildConfig.IS_AC ? "BLOODLINES" : "CHAINS OF OLYMPUS")));
        subtitle.setTextColor(muted); subtitle.setTextSize(9); subtitle.setGravity(Gravity.CENTER);
        subtitle.setLetterSpacing(.18f); nav.addView(subtitle);
        View divider = new View(this); divider.setBackgroundColor(0xff79513a);
        LinearLayout.LayoutParams lineLp = new LinearLayout.LayoutParams(-1,dpStatic(1));
        lineLp.setMargins(dpStatic(8),dpStatic(12),dpStatic(8),dpStatic(12)); nav.addView(divider,lineLp);

        TextView sectionLabel = new TextView(this);
        sectionLabel.setText("ПАУЗА  /  НАСТРОЙКИ"); sectionLabel.setTextColor(muted);
        sectionLabel.setTextSize(9); sectionLabel.setPadding(dpStatic(8),0,0,dpStatic(8)); nav.addView(sectionLabel);

        LinearLayout main = new LinearLayout(this);
        main.setOrientation(LinearLayout.VERTICAL);
        main.setPadding(dpStatic(16),dpStatic(12),dpStatic(16),dpStatic(8));
        main.setBackground(panelBg);
        root.addView(main,new LinearLayout.LayoutParams(0,-1,1f));

        TextView pageTitle = new TextView(this);
        pageTitle.setTextColor(gold); pageTitle.setTextSize(20);
        pageTitle.setTypeface(Typeface.DEFAULT_BOLD); main.addView(pageTitle);
        TextView pageHint = new TextView(this);
        pageHint.setTextColor(muted); pageHint.setTextSize(10);
        pageHint.setPadding(0,dpStatic(3),0,dpStatic(8)); main.addView(pageHint);

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setFillViewport(false);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dpStatic(4),dpStatic(4),dpStatic(10),dpStatic(12));
        scroll.addView(page);
        main.addView(scroll,new LinearLayout.LayoutParams(-1,0,1f));

        LinearLayout footer = new LinearLayout(this);
        footer.setGravity(Gravity.CENTER_VERTICAL|Gravity.RIGHT);
        footer.setPadding(0,dpStatic(8),0,0);
        main.addView(footer);
        Button resume = new Button(this); resume.setText("ВОЗОБНОВИТЬ");
        Button save = new Button(this); save.setText("СОХРАНИТЬ");
        footer.addView(resume,new LinearLayout.LayoutParams(dpStatic(150),dpStatic(46)));
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(dpStatic(140),dpStatic(46));
        saveLp.leftMargin=dpStatic(8); footer.addView(save,saveLp);

        final String[] categories={"ИГРА","ИЗОБРАЖЕНИЕ","ЗВУК","УПРАВЛЕНИЕ","СОХРАНЕНИЯ"};
        final String[] descriptions={
            "Основные параметры игрового сеанса",
            "Масштаб, качество и производительность",
            "Громкость и задержка звука",
            "Сенсорное управление и раскладка",
            "Пять ячеек состояния игры"
        };
        final int[] active={0};
        final Button[] navButtons=new Button[categories.length];
        Runnable[] renderPage={null};
        for(int i=0;i<categories.length;i++){
            final int index=i;
            Button b=new Button(this); b.setText(categories[i]); b.setAllCaps(false);
            b.setTextSize(12); b.setTextColor(pale);
            android.graphics.drawable.GradientDrawable shape=new android.graphics.drawable.GradientDrawable();
            shape.setColor(0xff211d1b); shape.setCornerRadius(dpStatic(7));
            shape.setStroke(dpStatic(1),0xff594334); b.setBackground(shape);
            LinearLayout.LayoutParams blp=new LinearLayout.LayoutParams(-1,dpStatic(44));
            blp.bottomMargin=dpStatic(6); nav.addView(b,blp);
            navButtons[i]=b;
            b.setOnClickListener(v->{active[0]=index;renderPage[0].run();});
        }

        final int[] saveSlot={Math.max(0,Math.min(4,getSharedPreferences("gow_states",MODE_PRIVATE).getInt("slot",0)))};
        renderPage[0]=()->{
            page.removeAllViews();
            pageTitle.setText(categories[active[0]]);
            pageHint.setText(descriptions[active[0]]);
            for(int i=0;i<navButtons.length;i++){
                android.graphics.drawable.GradientDrawable shape=new android.graphics.drawable.GradientDrawable();
                shape.setColor(i==active[0]?0xff633026:0xff211d1b);
                shape.setCornerRadius(dpStatic(7));
                shape.setStroke(dpStatic(i==active[0]?2:1),i==active[0]?gold:0xff594334);
                navButtons[i].setBackground(shape);
                navButtons[i].setTextColor(i==active[0]?gold:pale);
            }
            if(active[0]==0){
                addSection(page,"СЕАНС");
                addToggle(page,toggles,"introEnabled","Видеозаставка перед запуском игры",prefs.getBoolean("introEnabled",true));
                TextView introNote=new TextView(this);
                introNote.setText("Встроенное видео запускается перед обеими версиями порта. Изменение вступит в силу при следующем запуске приложения.");
                introNote.setTextColor(muted); introNote.setTextSize(11); introNote.setPadding(0,0,0,dpStatic(8)); page.addView(introNote);
                addToggle(page,toggles,"pauseHints","Подсказки управления",prefs.getBoolean("pauseHints",true));
                addToggle(page,toggles,"showFps","Показывать FPS",prefs.getBoolean("showFps",false));
                addToggle(page,toggles,"immersive","Скрывать системные панели",prefs.getBoolean("immersive",true));
                TextView note=new TextView(this); note.setText("Изменения профиля применяются после нажатия «СОХРАНИТЬ».");
                note.setTextColor(muted); note.setTextSize(11); note.setPadding(0,dpStatic(14),0,0); page.addView(note);
            } else if(active[0]==1){
                addSection(page,"DLSS-STYLE • ЭКСПЕРИМЕНТАЛЬНО");
                addSetting(page,values,"frameBoostMode","Повышение плавности",0,1,prefs.getInt("frameBoostMode",prefs.getBoolean("autoFrameskip",true)?1:0),new String[]{"Выкл.","Адаптивный FPS"});
                TextView frameBoostNote=new TextView(this);
                frameBoostNote.setText("Включает адаптивный пропуск максимум одного кадра, чтобы удерживать скорость эмуляции при просадках. Это не генерация кадров и не повышает физический FPS.");
                frameBoostNote.setTextColor(muted); frameBoostNote.setTextSize(11); frameBoostNote.setPadding(0,0,0,dpStatic(8)); page.addView(frameBoostNote);
                addSetting(page,values,"imageEnhanceMode","Улучшение текстур",0,2,prefs.getInt("imageEnhanceMode",0),new String[]{"Выкл.","Баланс","Качество"});
                TextView imageEnhanceNote=new TextView(this);
                imageEnhanceNote.setText("Использует встроенное качественное масштабирование xBRZ/Hybrid; режим «Качество» сильнее нагружает GPU.");
                imageEnhanceNote.setTextColor(muted); imageEnhanceNote.setTextSize(11); imageEnhanceNote.setPadding(0,0,0,dpStatic(10)); page.addView(imageEnhanceNote);
                addSection(page,"МАСШТАБ ИЗОБРАЖЕНИЯ");
                addToggle(page,toggles,"stretch","Растянуть на весь экран",prefs.getBoolean("stretch",true));
                TextView stretchNote=new TextView(this);
                stretchNote.setText("Заполняет всю область экрана игры. Пропорции изображения PSP могут измениться.");
                stretchNote.setTextColor(muted); stretchNote.setTextSize(11); stretchNote.setPadding(0,0,0,dpStatic(8)); page.addView(stretchNote);
                 String[] hardwareLabels = new String[]{"Как разрешение экрана","По рендеру","x1 PSP","x2 PSP","x3 PSP"};
                 int savedHardwareIndex=Math.max(0,Math.min(hardwareLabels.length-1,prefs.getInt("hardwareResolution",0)));
                 addSetting(page,values,"hardwareResolution","Аппаратное разрешение (HW scaler)",0,hardwareLabels.length-1,savedHardwareIndex,hardwareLabels);
                 TextView hardwareNote=new TextView(this);
                 hardwareNote.setText("Аппаратный масштаб изображения: нативное разрешение экрана, как у рендера или фиксированный масштаб PSP.");
                 hardwareNote.setTextColor(muted); hardwareNote.setTextSize(11); hardwareNote.setPadding(0,0,0,dpStatic(8)); page.addView(hardwareNote);
                addSetting(page,values,"resolution","Разрешение рендера PSP",1,5,prefs.getInt("resolution",1),new String[]{"1×","2×","3×","4×","5×"});
                addSetting(page,values,"anisotropy","Анизотропная фильтрация",0,4,prefs.getInt("anisotropy",0),new String[]{"Выкл.","2×","4×","8×","16×"});
                addSetting(page,values,"textureFilter","Фильтрация текстур",0,3,prefs.getInt("textureFilter",1),new String[]{"Авто","Ближайшая","Линейная","Макс. качество"});
                 addSetting(page,values,"msaa","Сглаживание MSAA",0,4,prefs.getInt("msaa",0),new String[]{"Выкл.","2×","4×","8×","16×"});
                addSection(page,"ПРОИЗВОДИТЕЛЬНОСТЬ");
                addSetting(page,values,"frameskip","Пропуск кадров",0,4,prefs.getInt("frameskip",0),new String[]{"Выкл.","1","2","3","4"});
                addSetting(page,values,"backend","Графический API",0,1,prefs.getInt("backend",0),new String[]{"OpenGL","Vulkan"});
                addSetting(page,values,"buffer","Буфер команд GPU",0,2,prefs.getInt("buffer",2),new String[]{"Без буфера","1 кадр","2 кадра"});
                 addToggle(page,toggles,"vsync","Вертикальная синхронизация",prefs.getBoolean("vsync",false));
                addToggle(page,toggles,"mipmaps","Mipmapping текстур",prefs.getBoolean("mipmaps",true));
                addToggle(page,toggles,"deposterize","Устранение цветовых полос",prefs.getBoolean("deposterize",false));
                addToggle(page,toggles,"smart2d","Умная фильтрация 2D",prefs.getBoolean("smart2d",false));
                addToggle(page,toggles,"highDepth","Высокоточная глубина",prefs.getBoolean("highDepth",true));
                addToggle(page,toggles,"hardwareTransform","Аппаратная обработка геометрии",prefs.getBoolean("hardwareTransform",true));
                addToggle(page,toggles,"softwareSkinning","Программная обработка скелета",prefs.getBoolean("softwareSkinning",true));
                addToggle(page,toggles,"skipBufferEffects","Пропуск эффектов буфера",prefs.getBoolean("skipBufferEffects",true));
                addToggle(page,toggles,"trueColor","Полная точность цвета",prefs.getBoolean("trueColor",true));
            } else if(active[0]==2){
                addSection(page,"ЗВУКОВОЙ ПРОФИЛЬ");
                addSetting(page,values,"volume","Общая громкость",0,10,prefs.getInt("volume",8),new String[]{"0%","10%","20%","30%","40%","50%","60%","70%","80%","90%","100%"});
                addSetting(page,values,"latency","Задержка звука",0,4,prefs.getInt("latency",2),new String[]{"Минимальная","Низкая","Средняя","Высокая","Макс."});
            } else if(active[0]==3){
                addSection(page,"СЕНСОРНОЕ УПРАВЛЕНИЕ");
                addToggle(page,toggles,"haptic","Виброотклик кнопок",prefs.getBoolean("haptic",true));
                addOpacitySetting(page,prefs);
                addToggle(page,toggles,"dynamicStick","Динамический аналоговый стик",prefs.getBoolean("dynamicStick",true));
                if(org.ppsspp.ppsspp.BuildConfig.IS_AC) addToggle(page,toggles,"compact_dpad","Заменить DPAD одной кнопкой (удержание + выбор направления)",prefs.getBoolean("compact_dpad",false));
                TextView editorInfo=new TextView(this); editorInfo.setText("Положение и размер кнопок можно изменить в редакторе управления во время игры.");
                editorInfo.setTextColor(muted); editorInfo.setTextSize(12); editorInfo.setPadding(0,dpStatic(10),0,dpStatic(10)); page.addView(editorInfo);
                Button editor=new Button(this); editor.setText("ОТКРЫТЬ РЕДАКТОР КНОПОК"); page.addView(editor);
                editor.setOnClickListener(v->{dialog.dismiss();NativeApp.resume();if(touchPad!=null){touchPad.editMode=true;touchPad.invalidate();}});
            } else {
                addSection(page,"СОСТОЯНИЯ ИГРЫ");
                LinearLayout slotRow=new LinearLayout(this); slotRow.setGravity(Gravity.CENTER_VERTICAL);
                Button prev=new Button(this); prev.setText("◀");
                TextView slotLabel=new TextView(this); slotLabel.setTextColor(pale);slotLabel.setTextSize(15);
                slotLabel.setGravity(Gravity.CENTER);slotLabel.setText("ЯЧЕЙКА "+(saveSlot[0]+1));
                Button next=new Button(this); next.setText("▶");
                slotRow.addView(prev,new LinearLayout.LayoutParams(dpStatic(62),dpStatic(46)));
                slotRow.addView(slotLabel,new LinearLayout.LayoutParams(0,dpStatic(46),1));
                slotRow.addView(next,new LinearLayout.LayoutParams(dpStatic(62),dpStatic(46)));
                page.addView(slotRow);
                Runnable refresh=()->{slotLabel.setText("ЯЧЕЙКА "+(saveSlot[0]+1));getSharedPreferences("gow_states",MODE_PRIVATE).edit().putInt("slot",saveSlot[0]).apply();};
                prev.setOnClickListener(v->{saveSlot[0]=(saveSlot[0]+4)%5;sendPpssppHotkey(KeyEvent.KEYCODE_F1);refresh.run();});
                next.setOnClickListener(v->{saveSlot[0]=(saveSlot[0]+1)%5;sendPpssppHotkey(KeyEvent.KEYCODE_F3);refresh.run();});
                Button saveSlotButton=new Button(this);saveSlotButton.setText("СОХРАНИТЬ В ЯЧЕЙКУ");page.addView(saveSlotButton);
                saveSlotButton.setOnClickListener(v->{sendPpssppHotkey(KeyEvent.KEYCODE_F2);Toast.makeText(this,"Сохранение в ячейку "+(saveSlot[0]+1)+" запрошено",Toast.LENGTH_SHORT).show();});
                Button loadSlotButton=new Button(this);loadSlotButton.setText("ЗАГРУЗИТЬ ЯЧЕЙКУ");page.addView(loadSlotButton);
                loadSlotButton.setOnClickListener(v->new AlertDialog.Builder(this).setTitle("ЗАГРУЗИТЬ СОХРАНЕНИЕ")
                    .setMessage("Текущий прогресс будет заменён состоянием из ячейки "+(saveSlot[0]+1)+".")
                    .setNegativeButton("ОТМЕНА",null).setPositiveButton("ЗАГРУЗИТЬ",(d,w)->sendPpssppHotkey(KeyEvent.KEYCODE_F4)).show());
            }
        };
        renderPage[0].run();

        resume.setOnClickListener(v->{dialog.dismiss();NativeApp.resume();});
        save.setOnClickListener(v->{
            android.content.SharedPreferences.Editor edit=prefs.edit();
            for(java.util.Map.Entry<String,Integer> e:values.entrySet())edit.putInt(e.getKey(),e.getValue());
            for(java.util.Map.Entry<String,Boolean> e:toggles.entrySet())edit.putBoolean(e.getKey(),e.getValue());
            // Honest DLSS-style fallbacks: adaptive pacing and PPSSPP's native
            // texture scaler. Neither option pretends to be neural frame generation.
            if(values.containsKey("frameBoostMode"))
                edit.putBoolean("autoFrameskip",values.get("frameBoostMode")>0);
            if(values.containsKey("imageEnhanceMode")) {
                int mode=values.get("imageEnhanceMode");
                edit.putInt("textureScale",mode==0?0:(mode==1?1:2));
                edit.putInt("textureType",mode==2?1:0);
            }
            edit.commit();
            if(touchPad!=null && org.ppsspp.ppsspp.BuildConfig.IS_AC) touchPad.setCompactDpad(prefs.getBoolean("compact_dpad",false));
            writeCustomSettings();
            Toast.makeText(this,"Параметры сохранены. Графические изменения применятся при следующем запуске игры.",Toast.LENGTH_LONG).show();
            dialog.dismiss();NativeApp.resume();
        });
        dialog.setContentView(root);
        dialog.setCancelable(true);
        dialog.setOnCancelListener(d->NativeApp.resume());
        dialog.show();
        android.view.Window window=dialog.getWindow();
        if(window!=null){
            window.setBackgroundDrawableResource(android.R.color.transparent);
            window.setLayout(-1,-1);
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            android.view.WindowManager.LayoutParams lp=window.getAttributes();
            lp.dimAmount=.88f;window.setAttributes(lp);
            window.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION|
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|
                View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
    }

    private void sendPpssppHotkey(int keyCode) {
        NativeApp.keyDown(NativeApp.DEVICE_ID_KEYBOARD, keyCode, false);
        NativeApp.keyUp(NativeApp.DEVICE_ID_KEYBOARD, keyCode);
    }

    private void addSection(LinearLayout panel,String name) {
        TextView t=new TextView(this); t.setText(name); t.setTextColor(0xffffb45e);
        t.setTextSize(13); t.setTypeface(Typeface.DEFAULT_BOLD); t.setPadding(0,18,0,4); panel.addView(t);
        View line=new View(this); line.setBackgroundColor(0xff9a543d);
        panel.addView(line,new LinearLayout.LayoutParams(-1,dpStatic(1)));
    }
    private int dpStatic(float v){return (int)(v*getResources().getDisplayMetrics().density);}
    private void addSetting(LinearLayout panel,java.util.Map<String,Integer> values,String key,String name,
            int min,int max,int initial,String[] labels) {
        final int start=values.containsKey(key)?values.get(key):initial;
        final int[] current={Math.max(min,Math.min(max,start))};
        TextView label=new TextView(this); label.setTextColor(Color.WHITE); label.setTextSize(14);
        label.setText(name+"  •  "+labels[current[0]-min]); label.setPadding(0,10,0,0); panel.addView(label);
        SeekBar seek=new SeekBar(this); seek.setMax(max-min); seek.setProgress(current[0]-min);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar s,int p,boolean user){current[0]=p+min;label.setText(name+"  •  "+labels[p]);values.put(key,current[0]);}
            public void onStartTrackingTouch(SeekBar s){} public void onStopTrackingTouch(SeekBar s){}
        }); panel.addView(seek); values.put(key,current[0]);
    }
    private void addToggle(LinearLayout panel,java.util.Map<String,Boolean> values,String key,String name,boolean initial) {
        android.widget.Switch sw=new android.widget.Switch(this); sw.setText(name); sw.setTextColor(Color.WHITE);
        sw.setTextSize(13); sw.setPadding(0,5,0,5); sw.setChecked(values.containsKey(key)?values.get(key):initial);
        sw.setOnCheckedChangeListener((v,checked)->values.put(key,checked)); panel.addView(sw); values.put(key,sw.isChecked());
    }

    private void writeCustomSettings() {
        android.content.SharedPreferences p=getSharedPreferences(org.ppsspp.ppsspp.BuildConfig.IS_DUO ? "gow_audio_video_" + getSharedPreferences("game", MODE_PRIVATE).getString("selected_game", "chains") : "gow_audio_video",MODE_PRIVATE);
        try {
            File base=getExternalFilesDir(null);
            if(base==null) base=getFilesDir();
            File dir=new File(base,"PSP/SYSTEM"); if(!dir.exists()&&!dir.mkdirs()) throw new java.io.IOException("Cannot create PPSSPP config directory: "+dir);
            File file=new File(dir,"ppsspp.ini"); String old="";
            if(file.isFile()){byte[] data=new byte[(int)Math.min(file.length(),1024*1024)];
                try(FileInputStream in=new FileInputStream(file)){int n=in.read(data);if(n>0)old=new String(data,0,n,java.nio.charset.StandardCharsets.UTF_8);}}
            String s=old;
            s=putIni(s,"Graphics","InternalResolution",String.valueOf(p.getInt("resolution",1)));
            // PPSSPP Android HW scaler: 0=device resolution, 1=render resolution,
            // 2=1x PSP, 3=2x PSP, 4=3x PSP.
            s=putIni(s,"Graphics","AndroidHwScale",String.valueOf(p.getInt("hardwareResolution",0)));
            // Display layout options live in PPSSPP's dedicated landscape block,
            // not in [Graphics]. DisplayStretch makes the image fill the viewport.
            // Keep the aspect ratio at its valid PSP-native default (1.0); a zero
            // ratio is invalid and can produce broken display transforms.
            s=putIni(s,"DisplayLayout.Landscape","DisplayStretch",p.getBoolean("stretch",true)?"True":"False");
            // Ignore Android cutout/system-bar insets and center the PSP viewport.
            // Stretch forces independent X/Y scaling so the image reaches every edge.
            s=putIni(s,"DisplayLayout.Landscape","DisplayAspectRatio","1.0");
            s=putIni(s,"DisplayLayout.Landscape","DisplayScale","1.0");
            s=putIni(s,"DisplayLayout.Landscape","DisplayOffsetX","0.5");
            s=putIni(s,"DisplayLayout.Landscape","DisplayOffsetY","0.5");
            s=putIni(s,"DisplayLayout.Landscape","DisplayIntegerScale","False");
            s=putIni(s,"DisplayLayout.Landscape","IgnoreScreenInsets","True");
            s=putIni(s,"DisplayLayout.Landscape","DisplayCropTo16x9","False");
            s=putIni(s,"Graphics","AnisotropyLevel",String.valueOf(p.getInt("anisotropy",0)));
            s=putIni(s,"Graphics","TextureFiltering",String.valueOf(p.getInt("textureFilter",1)));
            s=putIni(s,"Graphics","TexScalingLevel",String.valueOf(p.getInt("textureScale",0)));
            s=putIni(s,"Graphics","TexScalingType",String.valueOf(p.getInt("textureType",0)));
            s=putIni(s,"Graphics","MultiSampleLevel",String.valueOf(p.getInt("msaa",0)));
            s=putIni(s,"Graphics","HighQualityDepth",p.getBoolean("highDepth",true)?"True":"False");
            s=putIni(s,"Graphics","FrameSkip",String.valueOf(Math.max(p.getInt("frameskip",0),p.getBoolean("autoFrameskip",false)?1:0)));
            s=putIni(s,"Graphics","GPUBackend",String.valueOf(p.getInt("backend",0)==1?3:0));
            s=putIni(s,"Graphics","InflightFrames",String.valueOf(p.getInt("buffer",1)));
            s=putIni(s,"Graphics","AutoFrameSkip",p.getBoolean("autoFrameskip",false)?"True":"False");
            s=putIni(s,"Graphics","VSyncInterval",p.getBoolean("vsync",true)?"1":"0");
            s=putIni(s,"Graphics","MipMap",p.getBoolean("mipmaps",true)?"True":"False");
            s=putIni(s,"Graphics","TexDeposterize",p.getBoolean("deposterize",false)?"True":"False");
            s=putIni(s,"Graphics","Smart2DTexFiltering",p.getBoolean("smart2d",false)?"True":"False");
            s=putIni(s,"Graphics","HardwareTransform",p.getBoolean("hardwareTransform",true)?"True":"False");
            s=putIni(s,"Graphics","SoftwareSkinning",p.getBoolean("softwareSkinning",true)?"True":"False");
            s=putIni(s,"Graphics","SkipBufferEffects",p.getBoolean("skipBufferEffects",false)?"True":"False");
            s=putIni(s,"Graphics","TrueColor",p.getBoolean("trueColor",true)?"True":"False");
            s=putIni(s,"Sound","GlobalVolume",String.valueOf(p.getInt("volume",8)));
            s=putIni(s,"General","GameBootAnimation","False");
            // PPSSPP Screen Rotation: Auto. Android manifest/activity constrain this app
            // to the two landscape orientations, allowing automatic left/right rotation.
            s=putIni(s,"General","ScreenRotation","5");
            s=putIni(s,"Sound","AudioLatency",String.valueOf(p.getInt("latency",2)));
            // Keep only PPSSPP's native hold-to-unthrottle target enabled. The
            // rest of its touch overlay stays hidden; our custom pad remains visible.
            s=putIni(s,"Control","ShowTouchControls","True");
            s=putIni(s,"Control","TouchButtonHideSeconds","1");
            s=putIni(s,"Control","ShowTouchCross","False");
            s=putIni(s,"Control","ShowTouchCircle","False");
            s=putIni(s,"Control","ShowTouchSquare","False");
            s=putIni(s,"Control","ShowTouchTriangle","False");
            s=putIni(s,"Control","ShowTouchDpad","False");
            s=putIni(s,"Control","ShowTouchStart","False");
            s=putIni(s,"Control","ShowTouchSelect","False");
            s=putIni(s,"Control","ShowTouchHome","False");
            s=putIni(s,"Control","ShowTouchLTrigger","False");
            s=putIni(s,"Control","ShowTouchRTrigger","False");
            s=putIni(s,"Control","ShowTouchPause","False");
            s=putIni(s,"Control","ShowAnalogStick","False");
            s=putIni(s,"Control","ShowRightAnalogStick","False");
            s=putIni(s,"Control","ShowTouchUnthrottle","True");
            s=putIni(s,"Control","UnthrottleKeyX","0.80");
            s=putIni(s,"Control","UnthrottleKeyY","0.08");
            s=putIni(s,"Control","UnthrottleKeyScale","0.70");
            byte[] configBytes=s.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            try(FileOutputStream out=new FileOutputStream(file)){out.write(configBytes);}
            // PPSSPP builds may resolve the memstick from either app-external or
            // app-internal storage; keep both SYSTEM config locations synchronized.
            File internalDir=new File(getFilesDir(),"PSP/SYSTEM");
            if(!internalDir.exists()) internalDir.mkdirs();
            File internalFile=new File(internalDir,"ppsspp.ini");
            if(!internalFile.getCanonicalPath().equals(file.getCanonicalPath())) {
                try(FileOutputStream out=new FileOutputStream(internalFile)){out.write(configBytes);}
            }
        } catch(Exception ignored) {}
    }

    private String putIni(String source,String section,String key,String value) {
        String[] lines=source.split("\\r?\\n"); StringBuilder out=new StringBuilder(); boolean in=false,foundSection=false,foundKey=false;
        for(String line:lines){String t=line.trim(); if(t.startsWith("[")&&t.endsWith("]")){if(in&&!foundKey){out.append(key).append(" = ").append(value).append('\n');foundKey=true;} in=t.equalsIgnoreCase("["+section+"]"); if(in)foundSection=true;}
            if(in&&t.toLowerCase().startsWith(key.toLowerCase()+" ")){out.append(key).append(" = ").append(value).append('\n');foundKey=true;} else out.append(line).append('\n');}
        if(!foundSection){out.append('[').append(section).append("]\n");out.append(key).append(" = ").append(value).append('\n');} else if(in&&!foundKey)out.append(key).append(" = ").append(value).append('\n'); return out.toString();
    }
}
