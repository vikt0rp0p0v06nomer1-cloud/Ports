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
        setRequestedOrientation(android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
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
        private int analogPointer = -1;
        private final int[] analogAxes = {MotionEvent.AXIS_X, MotionEvent.AXIS_Y};
        private final float[] analogValues = {0f, 0f};
        private float knobX, knobY, dynamicBaseX=-1f, dynamicBaseY=-1f;

        TouchPad() {
            super(GameActivity.this);
            setBackgroundColor(Color.TRANSPARENT);
            setLayerType(View.LAYER_TYPE_HARDWARE, null);
            for (int i=0;i<centers.length;i++) { centers[i][0]=defaults[i][0]; centers[i][1]=defaults[i][1]; sizes[i]=1f; }
            android.content.SharedPreferences prefs = getSharedPreferences("psp_layout", MODE_PRIVATE);
            String saved = prefs.getString("positions", null);
            if (saved != null) try {
                JSONArray array = new JSONArray(saved);
                for (int i=0;i<Math.min(centers.length,array.length());i++) {
                    JSONObject item = array.getJSONObject(i);
                    centers[i][0]=(float)item.optDouble("x",centers[i][0]);
                    centers[i][1]=(float)item.optDouble("y",centers[i][1]);
                    sizes[i]=Math.max(.65f,Math.min(1.55f,(float)item.optDouble("size",1f)));
                    textures[i]=Math.max(0,Math.min(2,item.optInt("texture",0)));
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
                    item.put("size", sizes[i]);
                    item.put("texture", textures[i]);
                    array.put(item);
                }
                getSharedPreferences("psp_layout", MODE_PRIVATE).edit()
                    .putString("positions", array.toString()).apply();
            } catch (org.json.JSONException ignored) {
                // Keep the current layout in memory if serialization fails.
            }
        }

        private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
        private float radius(int i) { return dp(i == 0 ? 43 : (i >= 1 && i <= 4 ? 23 : (i >= 5 && i <= 10 ? 27 : 22))) * sizes[i]; }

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
                if (actionTexture) {
                    p.setStyle(Paint.Style.FILL);
                    int texture=textures[i];
                    int top=texture==1?0xff555b63:(texture==2?0xff66503a:0xff45403d);
                    int mid=texture==1?0xff202a35:(texture==2?0xff34251b:0xff171719);
                    int edge=texture==1?0xff080d14:(texture==2?0xff120d09:0xff08090b);
                    p.setShader(new android.graphics.RadialGradient(x-r*.28f,y-r*.34f,r*1.55f,
                            new int[]{top,mid,edge},null,android.graphics.Shader.TileMode.CLAMP));
                    c.drawCircle(x,y,r,p); p.setShader(null);
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2.2f));
                    int trim=texture==1?0xff9eb4c6:(texture==2?0xffd0a15b:0xffaaa39a);
                    p.setColor(editMode && selected==i ? Color.YELLOW : trim); c.drawCircle(x,y,r-dp(1),p);
                    p.setStrokeWidth(dp(1)); p.setColor(texture==1?0xff42627a:(texture==2?0xffa86d31:0xff7e2427)); c.drawCircle(x,y,r-dp(4),p);
                    p.setStyle(Paint.Style.FILL);
                    p.setShader(new android.graphics.LinearGradient(x-r,y-r,x+r,y+r,
                            new int[]{0x30ffffff,0x00ffffff,0x50000000},null,android.graphics.Shader.TileMode.CLAMP));
                    c.drawCircle(x,y,r-dp(5),p); p.setShader(null);
                    boolean pressed = held.containsValue(keys[i]);
                    if (pressed) {
                        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(3));
                        p.setColor(0xffd53a35); c.drawCircle(x,y,r-dp(2),p);
                        p.setStyle(Paint.Style.FILL); p.setColor(0x55d52d2d);
                        c.drawCircle(x,y,r-dp(5),p);
                    }
                    drawActionIcon(c,i,x,y,r*(pressed ? .91f : 1f),texture);
                } else {
                    p.setStyle(Paint.Style.FILL); p.setColor(Color.argb(editMode?190:105,30,35,45)); c.drawCircle(x,y,r,p);
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2)); p.setColor(editMode && selected==i ? Color.YELLOW : Color.argb(190,225,215,195)); c.drawCircle(x,y,r,p);
                }
                if (!actionTexture) {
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
                float by=getHeight()-dp(42), bh=dp(30);
                String[] tools={"СЕТКА","− РАЗМЕР","+ РАЗМЕР","ТЕКСТУРА","СБРОС"};
                float[] cx={getWidth()*.10f,getWidth()*.30f,getWidth()*.50f,getWidth()*.70f,getWidth()*.90f};
                for(int j=0;j<tools.length;j++) {
                    p.setStyle(Paint.Style.FILL); p.setColor(j==4?0xff71302c:0xff243747);
                    c.drawRoundRect(cx[j]-dp(43),by-bh/2,cx[j]+dp(43),by+bh/2,dp(9),dp(9),p);
                    p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(1)); p.setColor(0xffb68b65);
                    c.drawRoundRect(cx[j]-dp(43),by-bh/2,cx[j]+dp(43),by+bh/2,dp(9),dp(9),p);
                    p.setStyle(Paint.Style.FILL); p.setColor(Color.WHITE); p.setTextSize(dp(9));
                    String caption=j==0?(grid?"СЕТКА ✓":"СЕТКА ×"):(j==3&&selected>=5&&selected<=10?tools[j]+" "+(textures[selected]+1)+"/3":tools[j]);
                    c.drawText(caption,cx[j],by+dp(4),p);
                }
                p.setColor(Color.WHITE); p.setTextSize(dp(11));
                String selectedName=selected>=0?labels[selected]+"  •  "+Math.round(sizes[selected]*100)+"%":"Выбери кнопку и перетащи";
                c.drawText(selectedName,getWidth()/2f,by-dp(25),p);
            }
        }

        // Restrained, game-style monochrome action pictograms with a single red accent.
        private void drawActionIcon(Canvas c,int index,float x,float y,float r,int texture) {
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
                    float tx=e.getX(), ty=e.getY(), toolbarY=getHeight()-dp(42);
                    if (inMenu(tx,ty)) { saveLayout(); editMode=false; selected=-1; invalidate(); return true; }
                    if (Math.abs(ty-toolbarY)<dp(24)) {
                        if(tx<getWidth()*.20f) grid=!grid;
                        else if(tx<getWidth()*.40f && selected>=0) sizes[selected]=Math.max(.65f,sizes[selected]-.10f);
                        else if(tx<getWidth()*.60f && selected>=0) sizes[selected]=Math.min(1.55f,sizes[selected]+.10f);
                        else if(tx<getWidth()*.80f && selected>=5 && selected<=10) textures[selected]=(textures[selected]+1)%3;
                        else if(tx>=getWidth()*.80f) { for(int i=0;i<centers.length;i++){centers[i][0]=defaults[i][0];centers[i][1]=defaults[i][1];sizes[i]=1f;textures[i]=0;} selected=-1; }
                        saveLayout(); invalidate(); return true;
                    }
                    selected=hit(tx,ty);
                    if(selected>=0) { dragDx=centers[selected][0]*getWidth()-e.getX(); dragDy=centers[selected][1]*getHeight()-e.getY(); }
                    invalidate(); return true;
                }
                if(action==MotionEvent.ACTION_MOVE && selected>=0) {
                    float marginX=(radius(selected)+dp(4))/Math.max(1,getWidth());
                    float marginY=(radius(selected)+dp(8))/Math.max(1,getHeight());
                    float nx=Math.max(marginX,Math.min(1f-marginX,(e.getX()+dragDx)/getWidth()));
                    float ny=Math.max(marginY,Math.min(1f-marginY,(e.getY()+dragDy)/getHeight()));
                    if(grid) {
                        float sx=dp(16)/getWidth(), sy=dp(16)/getHeight();
                        nx=Math.max(.03f,Math.min(.97f,Math.round(nx/sx)*sx));
                        ny=Math.max(.06f,Math.min(.94f,Math.round(ny/sy)*sy));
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
            boolean previous = v == prevSlot;
            saveSlot[0] = (saveSlot[0] + (previous ? 4 : 1)) % 5;
            sendPpssppHotkey(previous ? KeyEvent.KEYCODE_F1 : KeyEvent.KEYCODE_F3);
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
