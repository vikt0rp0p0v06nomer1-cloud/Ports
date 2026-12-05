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

    private void preparePpssppConfig() {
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

    @Override public void onResume() { super.onResume(); refreshGamepadState(); }
    @Override public void onPause() { if (touchPad != null) touchPad.releaseAll(); super.onPause(); }

    @Override public void onCreate(android.os.Bundle state) {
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
        private final Map<Integer, Integer> held = new HashMap<>();
        private final float[][] defaults = {
            {.12f,.76f},{.25f,.68f},{.25f,.84f},{.19f,.76f},{.31f,.76f},
            {.08f,.18f},{.92f,.18f},{.87f,.58f},{.94f,.68f},{.81f,.69f},{.88f,.80f},{.57f,.91f},{.43f,.91f}
        };
        private final float[][] centers = new float[13][2];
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
        private int analogPointer = -1;
        private final int[] analogAxes = {MotionEvent.AXIS_X, MotionEvent.AXIS_Y};
        private final float[] analogValues = {0f, 0f};
        private float knobX, knobY, dynamicBaseX=-1f, dynamicBaseY=-1f;

        TouchPad() {
            super(GameActivity.this);
            setBackgroundColor(Color.TRANSPARENT);
            setLayerType(View.LAYER_TYPE_HARDWARE, null);
            for (int i=0;i<centers.length;i++) { centers[i][0]=defaults[i][0]; centers[i][1]=defaults[i][1]; }
            android.content.SharedPreferences prefs = getSharedPreferences("psp_layout", MODE_PRIVATE);
            String saved = prefs.getString("positions", null);
            if (saved != null) try {
                JSONArray array = new JSONArray(saved);
                for (int i=0;i<Math.min(centers.length,array.length());i++) {
                    JSONObject item = array.getJSONObject(i);
                    centers[i][0]=(float)item.optDouble("x",centers[i][0]);
                    centers[i][1]=(float)item.optDouble("y",centers[i][1]);
                }
            } catch (Exception ignored) {}
        }

        private float menuX() { return getWidth() * .5f; }
        private float menuY() { return dp(38); }
        private float stopX() { return getWidth() - dp(72); }
        private boolean inStop(float x,float y) { float dx=x-stopX(),dy=y-menuY(); return dx*dx+dy*dy<dp(34)*dp(34); }
        private boolean inMenu(float x,float y) {
            float dx=x-menuX(), dy=y-menuY();
            return dx*dx+dy*dy < dp(62)*dp(62);
        }
        private void saveLayout() {
            try {
                JSONArray array = new JSONArray();
                for (int i=0;i<centers.length;i++) {
                    JSONObject item = new JSONObject();
                    item.put("x", centers[i][0]);
                    item.put("y", centers[i][1]);
                    array.put(item);
                }
                getSharedPreferences("psp_layout", MODE_PRIVATE).edit()
                    .putString("positions", array.toString()).apply();
            } catch (org.json.JSONException ignored) {
                // Keep the current layout in memory if serialization fails.
            }
        }

        private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
        private float radius(int i) { return dp(i == 0 ? 43 : (i >= 1 && i <= 4 ? 23 : (i >= 5 && i <= 10 ? 27 : 22))); }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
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
            if (!externalPadConnected) for (int i=0;i<labels.length;i++) {
                float x=(i==0 && analogPointer>=0 && dynamicBaseX>=0 ? dynamicBaseX : centers[i][0]*getWidth()), y=(i==0 && analogPointer>=0 && dynamicBaseY>=0 ? dynamicBaseY : centers[i][1]*getHeight()), r=radius(i);
                boolean actionTexture = i >= 5 && i <= 10;
                if (!actionTexture) {
                    p.setStyle(Paint.Style.FILL); p.setColor(Color.argb(editMode?190:105,30,35,45)); c.drawCircle(x,y,r,p);
                }
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2)); p.setColor(editMode && selected==i ? Color.YELLOW : Color.argb(190,225,215,195)); c.drawCircle(x,y,r,p);
                if (actionTexture) {
                    drawActionIcon(c,i,x,y,r);
                } else {
                    p.setStyle(Paint.Style.FILL); p.setColor(Color.WHITE); p.setTypeface(Typeface.DEFAULT_BOLD);
                    p.setTextAlign(Paint.Align.CENTER); p.setTextSize(dp(i==0?10:14)); c.drawText(labels[i],x,y+dp(5),p);
                }
                if (i==0) { p.setColor(Color.argb(210,245,190,95)); c.drawCircle(x+knobX*dp(22),y+knobY*dp(22),dp(15),p); p.setColor(Color.WHITE); }
            }
            p.setStyle(Paint.Style.FILL); p.setColor(Color.argb(220,22,26,34));
            c.drawRoundRect(menuX()-dp(58),menuY()-dp(17),menuX()+dp(58),menuY()+dp(17),dp(12),dp(12),p);
            p.setColor(Color.WHITE); p.setTextAlign(Paint.Align.CENTER); p.setTypeface(Typeface.DEFAULT_BOLD); p.setTextSize(dp(11));
            c.drawText(editMode ? "ГОТОВО" : "МЕНЮ",menuX(),menuY()+dp(4),p);
            p.setColor(Color.argb(235,120,35,28)); c.drawRoundRect(stopX()-dp(34),menuY()-dp(17),stopX()+dp(34),menuY()+dp(17),dp(12),dp(12),p);
            p.setColor(Color.WHITE); p.setTextAlign(Paint.Align.CENTER); p.setTypeface(Typeface.DEFAULT_BOLD); p.setTextSize(dp(10)); c.drawText("СТОП",stopX(),menuY()+dp(4),p);
            if(editMode) {
                p.setColor(Color.WHITE); p.setTextSize(dp(12));
                c.drawText("Перетаскивай кнопки • позиции сохраняются",getWidth()/2f,getHeight()-dp(18),p);
            }
        }

        // Detailed black/red/white action emblems. PSP face-button letters are intentionally omitted.
        private void drawActionIcon(Canvas c,int index,float x,float y,float r) {
            c.save();
            c.translate(x,y);
            float s=r/27f;
            c.scale(s,s);
            p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
            if(index==5) { // BLOCK — armored shield
                android.graphics.Path shield=new android.graphics.Path();
                shield.moveTo(0,-19); shield.lineTo(15,-12); shield.lineTo(13,5);
                shield.quadTo(10,15,0,20); shield.quadTo(-10,15,-13,5); shield.lineTo(-15,-12); shield.close();
                p.setStyle(Paint.Style.FILL); p.setColor(Color.BLACK); c.drawPath(shield,p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.8f); p.setColor(Color.WHITE); c.drawPath(shield,p);
                p.setColor(0xffe12b32); p.setStrokeWidth(4); c.drawLine(0,-13,0,14,p);
                p.setStrokeWidth(2); c.drawLine(-9,-9,0,-4,p); c.drawLine(0,-4,9,-9,p);
                p.setColor(Color.WHITE); p.setStrokeWidth(1.7f); c.drawLine(-8,8,-2,13,p); c.drawLine(8,8,2,13,p);
            } else if(index==6) { // ROLL — circular movement arrow
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(4); p.setColor(Color.WHITE);
                c.drawArc(-15,-15,15,15,205,245,false,p);
                p.setColor(0xffe12b32); p.setStrokeWidth(3);
                c.drawArc(-9,-9,9,9,25,245,false,p);
                p.setStyle(Paint.Style.FILL); p.setColor(Color.BLACK);
                android.graphics.Path arrow=new android.graphics.Path();
                arrow.moveTo(9,-17); arrow.lineTo(19,-15); arrow.lineTo(12,-7); arrow.close(); c.drawPath(arrow,p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2); p.setColor(Color.WHITE); c.drawPath(arrow,p);
            } else if(index==7 || index==10) { // STRONG / NORMAL ATTACK — different fist silhouettes and impact marks
                android.graphics.Path fist=new android.graphics.Path();
                if(index==7) {
                    fist.moveTo(-15,8); fist.lineTo(-13,-3); fist.quadTo(-12,-8,-8,-6);
                    fist.lineTo(-8,-15); fist.quadTo(-7,-19,-4,-16); fist.lineTo(-2,-8);
                    fist.lineTo(-1,-18); fist.quadTo(2,-21,5,-17); fist.lineTo(6,-8);
                    fist.lineTo(9,-14); fist.quadTo(13,-15,14,-10); fist.lineTo(14,3);
                    fist.quadTo(12,14,2,15); fist.lineTo(-8,14); fist.close();
                } else {
                    fist.moveTo(-13,8); fist.lineTo(-12,-1); fist.quadTo(-11,-6,-7,-5);
                    fist.lineTo(-7,-12); fist.quadTo(-6,-16,-3,-13); fist.lineTo(-1,-6);
                    fist.lineTo(1,-14); fist.quadTo(4,-17,7,-12); fist.lineTo(8,-5);
                    fist.lineTo(10,-9); fist.quadTo(13,-10,14,-5); fist.lineTo(13,5);
                    fist.quadTo(11,12,3,13); fist.lineTo(-7,13); fist.close();
                }
                p.setStyle(Paint.Style.FILL); p.setColor(Color.BLACK); c.drawPath(fist,p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.7f); p.setColor(Color.WHITE); c.drawPath(fist,p);
                p.setColor(0xffe12b32); p.setStrokeWidth(index==7?4.2f:3.2f);
                c.drawLine(-8,1,8,1,p);
                p.setStrokeWidth(1.7f); p.setColor(Color.WHITE);
                c.drawLine(-8,5,7,5,p); c.drawLine(-5,-9,-4,-5,p); c.drawLine(2,-9,3,-5,p);
                if(index==7) {
                    p.setColor(0xffe12b32); p.setStrokeWidth(3.4f);
                    c.drawLine(-18,-17,-14,-12,p); c.drawLine(18,-17,14,-12,p);
                    c.drawLine(0,-24,0,-19,p); c.drawLine(-21,3,-16,3,p); c.drawLine(21,3,16,3,p);
                    p.setColor(Color.WHITE); p.setStrokeWidth(1.8f);
                    c.drawLine(-17,15,-12,11,p); c.drawLine(17,15,12,11,p);
                } else {
                    p.setColor(0xffe12b32); p.setStrokeWidth(2.5f);
                    c.drawLine(-17,-13,-13,-9,p); c.drawLine(17,-13,13,-9,p);
                }
            } else if(index==8) { // GRAB — open hand with palm creases
                android.graphics.Path hand=new android.graphics.Path();
                hand.moveTo(-11,6); hand.lineTo(-14,-2); hand.quadTo(-14,-7,-10,-8);
                hand.quadTo(-7,-8,-6,-2); hand.lineTo(-6,-15); hand.quadTo(-5,-19,-2,-17);
                hand.lineTo(0,-6); hand.lineTo(1,-18); hand.quadTo(4,-20,6,-16);
                hand.lineTo(7,-5); hand.lineTo(9,-13); hand.quadTo(13,-15,14,-9);
                hand.lineTo(13,7); hand.quadTo(10,17,0,17); hand.quadTo(-8,16,-11,6); hand.close();
                p.setStyle(Paint.Style.FILL); p.setColor(Color.BLACK); c.drawPath(hand,p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2.7f); p.setColor(Color.WHITE); c.drawPath(hand,p);
                p.setColor(0xffe12b32); p.setStrokeWidth(3.2f); c.drawLine(-7,5,8,5,p);
                p.setColor(Color.WHITE); p.setStrokeWidth(1.6f); c.drawLine(-5,9,5,9,p);
            } else if(index==9) { // JUMP — leaping human silhouette (not a fist)
                p.setStyle(Paint.Style.FILL); p.setColor(Color.BLACK); c.drawCircle(0,-13,5.2f,p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(4); p.setColor(Color.WHITE);
                c.drawLine(-1,-7,1,4,p); c.drawLine(-1,-4,-12,-11,p); c.drawLine(1,-4,12,-13,p);
                c.drawLine(1,4,-12,12,p); c.drawLine(1,4,13,10,p);
                p.setColor(0xffe12b32); p.setStrokeWidth(3);
                c.drawLine(-17,-18,-12,-14,p); c.drawLine(17,-20,12,-16,p); c.drawLine(0,-24,0,-20,p);
                p.setColor(Color.WHITE); p.setStrokeWidth(1.8f); c.drawLine(-7,17,7,17,p);
            }
            c.restore();
        }

        private int hit(float x,float y) {
            int best=-1; float dist=Float.MAX_VALUE;
            for(int i=0;i<centers.length;i++) {
                float dx=x-centers[i][0]*getWidth(), dy=y-centers[i][1]*getHeight();
                float d=dx*dx+dy*dy, r=radius(i)*1.35f;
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
                    if (inMenu(e.getX(),e.getY())) { editMode=false; selected=-1; invalidate(); return true; }
                    selected=hit(e.getX(),e.getY());
                    if(selected>=0) { dragDx=centers[selected][0]*getWidth()-e.getX(); dragDy=centers[selected][1]*getHeight()-e.getY(); }
                    invalidate(); return true;
                }
                if(action==MotionEvent.ACTION_MOVE && selected>=0) {
                    float nx=Math.max(.03f,Math.min(.97f,(e.getX()+dragDx)/getWidth()));
                    float ny=Math.max(.06f,Math.min(.94f,(e.getY()+dragDy)/getHeight()));
                    if(grid) {
                        float sx=dp(16)/getWidth(), sy=dp(16)/getHeight();
                        nx=Math.max(.03f,Math.min(.97f,Math.round(nx/sx)*sx));
                        ny=Math.max(.06f,Math.min(.94f,Math.round(ny/sy)*sy));
                    }
                    boolean overlap=false;
                    for(int i=0;i<centers.length;i++) if(i!=selected) {
                        float dx=(nx-centers[i][0])*getWidth(), dy=(ny-centers[i][1])*getHeight();
                        float min=radius(selected)+radius(i)+dp(5);
                        if(dx*dx+dy*dy<min*min){overlap=true;break;}
                    }
                    if(!overlap) { centers[selected][0]=nx; centers[selected][1]=ny; }
                    invalidate(); return true;
                }
                if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_CANCEL) {
                    saveLayout(); selected=-1; invalidate(); return true;
                }
                return true;
            }
            if(action==MotionEvent.ACTION_DOWN || action==MotionEvent.ACTION_POINTER_DOWN) {
                float x=e.getX(index), y=e.getY(index);
                if(action==MotionEvent.ACTION_DOWN && inMenu(x,y)) { editMode=true; releaseAll(); invalidate(); return true; }
                if(action==MotionEvent.ACTION_DOWN && inStop(x,y)) { releaseAll(); showStopSettings(); return true; }
                if(externalPadConnected) return false;
                int b=hit(x,y);
                if (action==MotionEvent.ACTION_DOWN && b<0 && x<getWidth()*0.42f && y>getHeight()*0.42f) b=0;
                // Pass ordinary gameplay touches through to PPSSPP's rendering surface.
                if (action == MotionEvent.ACTION_DOWN && b < 0) return false;
                if(b==0){analogPointer=pid; dynamicBaseX=x; dynamicBaseY=y; setAnalog(0,0);}
                else if(b>0){held.put(pid,keys[b]);key(keys[b],true);}
                invalidate(); return true;
            }
            if(action==MotionEvent.ACTION_MOVE) {
                if(analogPointer>=0) for(int i=0;i<e.getPointerCount();i++) if(e.getPointerId(i)==analogPointer) {
                    float dx=(e.getX(i)-dynamicBaseX)/radius(0);
                    float dy=(e.getY(i)-dynamicBaseY)/radius(0);
                    setAnalog(dx,dy);
                }
                return true;
            }
            if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_POINTER_UP || action==MotionEvent.ACTION_CANCEL) {
                if(action==MotionEvent.ACTION_CANCEL){releaseAll();return true;}
                if(analogPointer==pid){analogPointer=-1;dynamicBaseX=-1f;dynamicBaseY=-1f;clearAnalog();}
                Integer k=held.remove(pid); if(k!=null)key(k,false);
                invalidate(); return true;
            }
            return true;
        }
        void releaseAll(){for(Integer k:held.values())key(k,false);held.clear();analogPointer=-1;dynamicBaseX=-1f;dynamicBaseY=-1f;clearAnalog();}
    }

    private void showStopSettings() {
        NativeApp.pause();
        final android.content.SharedPreferences prefs = getSharedPreferences("gow_audio_video", MODE_PRIVATE);
        final java.util.Map<String,Integer> values = new java.util.HashMap<>();
        final java.util.Map<String,Boolean> toggles = new java.util.HashMap<>();
        LinearLayout content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(24,20,24,16);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xff1b3042,0xff08131f}); bg.setCornerRadius(22); content.setBackground(bg);
        TextView title = new TextView(this); title.setText("GOD OF WAR  •  ПАУЗА");
        title.setTextColor(0xffffd18a); title.setTextSize(20); title.setTypeface(Typeface.DEFAULT_BOLD); content.addView(title);
        TextView hint = new TextView(this); hint.setText("РАСШИРЕННЫЕ НАСТРОЙКИ ГРАФИКИ");
        hint.setTextColor(0xffeeeeee); hint.setTextSize(12); hint.setPadding(0,8,0,12); content.addView(hint);

        addSection(content,"СОХРАНЕНИЕ ПРОГРЕССА");
        final int[] saveSlot = {Math.max(0, Math.min(4, getSharedPreferences("gow_states", MODE_PRIVATE).getInt("slot", 0)))};
        LinearLayout slotRow = new LinearLayout(this);
        slotRow.setGravity(Gravity.CENTER_VERTICAL);
        Button prevSlot = new Button(this); prevSlot.setText("−");
        TextView slotLabel = new TextView(this); slotLabel.setTextColor(Color.WHITE); slotLabel.setTextSize(15);
        slotLabel.setGravity(Gravity.CENTER); slotLabel.setText("СЛОТ " + (saveSlot[0] + 1));
        Button nextSlot = new Button(this); nextSlot.setText("+");
        slotRow.addView(prevSlot, new LinearLayout.LayoutParams(dpStatic(64), dpStatic(48)));
        slotRow.addView(slotLabel, new LinearLayout.LayoutParams(0, dpStatic(48), 1));
        slotRow.addView(nextSlot, new LinearLayout.LayoutParams(dpStatic(64), dpStatic(48)));
        content.addView(slotRow);
        LinearLayout stateActions = new LinearLayout(this);
        stateActions.setGravity(Gravity.CENTER);
        Button saveState = new Button(this); saveState.setText("СОХРАНИТЬ");
        Button loadState = new Button(this); loadState.setText("ЗАГРУЗИТЬ");
        stateActions.addView(saveState, new LinearLayout.LayoutParams(0, dpStatic(50), 1));
        stateActions.addView(loadState, new LinearLayout.LayoutParams(0, dpStatic(50), 1));
        content.addView(stateActions);
        Runnable refreshSlot = () -> {
            slotLabel.setText("СЛОТ " + (saveSlot[0] + 1));
            getSharedPreferences("gow_states", MODE_PRIVATE).edit().putInt("slot", saveSlot[0]).apply();
        };
        View.OnClickListener changeSlot = v -> {
            int old = saveSlot[0];
            saveSlot[0] = (saveSlot[0] + (v == prevSlot ? 4 : 1)) % 5;
            int steps = (saveSlot[0] - old + 5) % 5;
            for (int i = 0; i < steps; i++) sendPpssppHotkey(KeyEvent.KEYCODE_F3);
            refreshSlot.run();
        };
        prevSlot.setOnClickListener(changeSlot);
        nextSlot.setOnClickListener(changeSlot);
        saveState.setOnClickListener(v -> {
            sendPpssppHotkey(KeyEvent.KEYCODE_F2);
            Toast.makeText(this, "Сохранение в слот " + (saveSlot[0] + 1) + " запрошено", Toast.LENGTH_SHORT).show();
        });
        loadState.setOnClickListener(v -> new AlertDialog.Builder(this)
            .setTitle("ЗАГРУЗИТЬ СОХРАНЕНИЕ")
            .setMessage("Загрузить состояние из слота " + (saveSlot[0] + 1) + "? Текущий прогресс будет заменён.")
            .setNegativeButton("ОТМЕНА", null)
            .setPositiveButton("ЗАГРУЗИТЬ", (dlg, which) -> {
                sendPpssppHotkey(KeyEvent.KEYCODE_F4);
                Toast.makeText(this, "Загрузка из слота " + (saveSlot[0] + 1) + " запрошена", Toast.LENGTH_SHORT).show();
            }).show());

        addSection(content,"КАЧЕСТВО ИЗОБРАЖЕНИЯ");
        addSetting(content,values,"resolution","Внутреннее разрешение PSP",1,5,prefs.getInt("resolution",1),new String[]{"1×","2×","3×","4×","5×"});
        addSetting(content,values,"anisotropy","Анизотропная фильтрация",0,4,prefs.getInt("anisotropy",0),new String[]{"Выкл.","2×","4×","8×","16×"});
        addSetting(content,values,"textureFilter","Фильтрация текстур",0,3,prefs.getInt("textureFilter",1),new String[]{"Авто","Ближайшая","Линейная","Макс. качество"});
        addSetting(content,values,"textureScale","Масштабирование текстур",0,5,prefs.getInt("textureScale",0),new String[]{"Выкл.","2×","3×","4×","5×","6×"});
        addSetting(content,values,"textureType","Алгоритм масштабирования",0,3,prefs.getInt("textureType",0),new String[]{"xBRZ","Hybrid","Bicubic","Hybrid + Bicubic"});
        addSetting(content,values,"msaa","Сглаживание MSAA",0,4,prefs.getInt("msaa",0),new String[]{"Выкл.","2×","4×","8×","16×"});

        addSection(content,"ПРОИЗВОДИТЕЛЬНОСТЬ");
        addSetting(content,values,"frameskip","Пропуск кадров",0,4,prefs.getInt("frameskip",0),new String[]{"Выкл.","1","2","3","4"});
        addSetting(content,values,"backend","Графический API",0,1,prefs.getInt("backend",0),new String[]{"OpenGL","Vulkan"});
        addSetting(content,values,"buffer","Буфер команд GPU",0,2,prefs.getInt("buffer",1),new String[]{"Без буфера","1 кадр","2 кадра"});
        addSetting(content,values,"volume","Громкость",0,10,prefs.getInt("volume",8),new String[]{"0%","10%","20%","30%","40%","50%","60%","70%","80%","90%","100%"});
        addSetting(content,values,"latency","Задержка звука",0,4,prefs.getInt("latency",2),new String[]{"Минимальная","Низкая","Средняя","Высокая","Макс."});

        addSection(content,"ДОПОЛНИТЕЛЬНАЯ ОБРАБОТКА");
        addToggle(content,toggles,"autoFrameskip","Автоматический пропуск кадров",prefs.getBoolean("autoFrameskip",false));
        addToggle(content,toggles,"vsync","Вертикальная синхронизация",prefs.getBoolean("vsync",false));
        addToggle(content,toggles,"mipmaps","Mipmapping текстур",prefs.getBoolean("mipmaps",true));
        addToggle(content,toggles,"deposterize","Устранение цветовых полос",prefs.getBoolean("deposterize",false));
        addToggle(content,toggles,"smart2d","Умная фильтрация 2D",prefs.getBoolean("smart2d",false));
        addToggle(content,toggles,"highDepth","Высокоточная глубина",prefs.getBoolean("highDepth",true));
        addToggle(content,toggles,"hardwareTransform","Аппаратная обработка геометрии",prefs.getBoolean("hardwareTransform",true));
        addToggle(content,toggles,"softwareSkinning","Программная обработка скелета",prefs.getBoolean("softwareSkinning",true));
        addToggle(content,toggles,"skipBufferEffects","Пропуск эффектов буфера (быстрее, возможны артефакты)",prefs.getBoolean("skipBufferEffects",false));
        addToggle(content,toggles,"trueColor","Полная точность цвета",prefs.getBoolean("trueColor",true));

        android.widget.ScrollView scroll = new android.widget.ScrollView(this);
        scroll.setFillViewport(true); scroll.setBackgroundColor(Color.TRANSPARENT); scroll.addView(content);
        AlertDialog dialog = new AlertDialog.Builder(this).setView(scroll)
            .setNegativeButton("ПРОДОЛЖИТЬ",(d,w)->NativeApp.resume())
            .setPositiveButton("СОХРАНИТЬ",(d,w)->{
                android.content.SharedPreferences.Editor edit=prefs.edit();
                for(java.util.Map.Entry<String,Integer> e:values.entrySet()) edit.putInt(e.getKey(),e.getValue());
                for(java.util.Map.Entry<String,Boolean> e:toggles.entrySet()) edit.putBoolean(e.getKey(),e.getValue());
                edit.apply(); writeCustomSettings();
                new AlertDialog.Builder(this).setTitle("ПРОФИЛЬ СОХРАНЁН")
                    .setMessage("Настройки записаны в профиль God of War. Графические параметры применятся после перезапуска игры.")
                    .setPositiveButton("ПОНЯТНО",(a,b)->NativeApp.resume()).show();
            }).create();
        dialog.setOnCancelListener(d->NativeApp.resume()); dialog.show();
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
        final int[] current={Math.max(min,Math.min(max,initial))};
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
        sw.setTextSize(13); sw.setPadding(0,5,0,5); sw.setChecked(initial);
        sw.setOnCheckedChangeListener((v,checked)->values.put(key,checked)); panel.addView(sw); values.put(key,initial);
    }

    private void writeCustomSettings() {
        android.content.SharedPreferences p=getSharedPreferences("gow_audio_video",MODE_PRIVATE);
        try {
            File dir=new File(getFilesDir(),"PSP/SYSTEM"); if(!dir.exists())dir.mkdirs();
            File file=new File(dir,"ppsspp.ini"); String old="";
            if(file.isFile()){byte[] data=new byte[(int)Math.min(file.length(),1024*1024)];
                try(FileInputStream in=new FileInputStream(file)){int n=in.read(data);if(n>0)old=new String(data,0,n,java.nio.charset.StandardCharsets.UTF_8);}}
            String s=old;
            s=putIni(s,"Graphics","InternalResolution",String.valueOf(p.getInt("resolution",1)));
            s=putIni(s,"Graphics","AnisotropyLevel",String.valueOf(p.getInt("anisotropy",0)));
            s=putIni(s,"Graphics","TextureFiltering",String.valueOf(p.getInt("textureFilter",1)));
            s=putIni(s,"Graphics","TexScalingLevel",String.valueOf(p.getInt("textureScale",0)));
            s=putIni(s,"Graphics","TexScalingType",String.valueOf(p.getInt("textureType",0)));
            s=putIni(s,"Graphics","MultiSampleLevel",String.valueOf(p.getInt("msaa",0)));
            s=putIni(s,"Graphics","HighQualityDepth",p.getBoolean("highDepth",true)?"True":"False");
            s=putIni(s,"Graphics","FrameSkip",String.valueOf(p.getInt("frameskip",0)));
            s=putIni(s,"Graphics","GPUBackend",String.valueOf(p.getInt("backend",0)==1?3:0));
            s=putIni(s,"Graphics","InflightFrames",String.valueOf(p.getInt("buffer",1)));
            s=putIni(s,"Graphics","AutoFrameSkip",p.getBoolean("autoFrameskip",false)?"True":"False");
            s=putIni(s,"Graphics","VSyncInterval",p.getBoolean("vsync",false)?"True":"False");
            s=putIni(s,"Graphics","MipMap",p.getBoolean("mipmaps",true)?"True":"False");
            s=putIni(s,"Graphics","TexDeposterize",p.getBoolean("deposterize",false)?"True":"False");
            s=putIni(s,"Graphics","Smart2DTexFiltering",p.getBoolean("smart2d",false)?"True":"False");
            s=putIni(s,"Graphics","HardwareTransform",p.getBoolean("hardwareTransform",true)?"True":"False");
            s=putIni(s,"Graphics","SoftwareSkinning",p.getBoolean("softwareSkinning",true)?"True":"False");
            s=putIni(s,"Graphics","SkipBufferEffects",p.getBoolean("skipBufferEffects",false)?"True":"False");
            s=putIni(s,"Graphics","TrueColor",p.getBoolean("trueColor",true)?"True":"False");
            s=putIni(s,"Sound","GlobalVolume",String.valueOf(p.getInt("volume",8)));
            s=putIni(s,"Sound","AudioLatency",String.valueOf(p.getInt("latency",2)));
            s=putIni(s,"Control","ShowTouchControls","False");
            try(FileOutputStream out=new FileOutputStream(file)){out.write(s.getBytes(java.nio.charset.StandardCharsets.UTF_8));}
        } catch(Exception ignored) {}
    }

    private String putIni(String source,String section,String key,String value) {
        String[] lines=source.split("\\r?\\n"); StringBuilder out=new StringBuilder(); boolean in=false,foundSection=false,foundKey=false;
        for(String line:lines){String t=line.trim(); if(t.startsWith("[")&&t.endsWith("]")){if(in&&!foundKey){out.append(key).append(" = ").append(value).append('\n');foundKey=true;} in=t.equalsIgnoreCase("["+section+"]"); if(in)foundSection=true;}
            if(in&&t.toLowerCase().startsWith(key.toLowerCase()+" ")){out.append(key).append(" = ").append(value).append('\n');foundKey=true;} else out.append(line).append('\n');}
        if(!foundSection){out.append('[').append(section).append("]\n");out.append(key).append(" = ").append(value).append('\n');} else if(in&&!foundKey)out.append(key).append(" = ").append(value).append('\n'); return out.toString();
    }
}
