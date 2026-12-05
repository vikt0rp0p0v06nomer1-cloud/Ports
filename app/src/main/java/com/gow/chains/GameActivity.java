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
        android.content.SharedPreferences prefs = getSharedPreferences("gow_audio_video", MODE_PRIVATE);
        writeCustomSettings(prefs.getInt("resolution",1), prefs.getInt("frameskip",0),
                prefs.getInt("volume",8), prefs.getInt("latency",2));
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
                p.setStyle(Paint.Style.FILL); p.setColor(Color.argb(editMode?190:105,30,35,45)); c.drawCircle(x,y,r,p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2)); p.setColor(editMode && selected==i ? Color.YELLOW : Color.argb(190,225,215,195)); c.drawCircle(x,y,r,p);
                p.setStyle(Paint.Style.FILL); p.setColor(Color.WHITE); p.setTypeface(Typeface.DEFAULT_BOLD);
                p.setTextAlign(Paint.Align.CENTER); p.setTextSize(dp(i==0?10:14)); c.drawText(labels[i],x,y+dp(5),p);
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
                if (action==MotionEvent.ACTION_DOWN && x<getWidth()*0.42f && y>getHeight()*0.42f) b=0;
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
        final int[] resolution = {getSharedPreferences("gow_audio_video", MODE_PRIVATE).getInt("resolution", 1)};
        final int[] frameskip = {getSharedPreferences("gow_audio_video", MODE_PRIVATE).getInt("frameskip", 0)};
        final int[] volume = {getSharedPreferences("gow_audio_video", MODE_PRIVATE).getInt("volume", 8)};
        final int[] latency = {getSharedPreferences("gow_audio_video", MODE_PRIVATE).getInt("latency", 2)};
        LinearLayout panel = new LinearLayout(this); panel.setOrientation(LinearLayout.VERTICAL); panel.setPadding(28,22,28,12);
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xff182b3b,0xff07131f}); bg.setCornerRadius(24); panel.setBackground(bg);
        TextView title = new TextView(this); title.setText("CHAINS OF OLYMPUS  •  ПАУЗА"); title.setTextColor(0xffffd18a); title.setTextSize(18); title.setTypeface(Typeface.DEFAULT_BOLD); panel.addView(title);
        TextView subtitle = new TextView(this); subtitle.setText("НАСТРОЙКИ ИЗОБРАЖЕНИЯ И ЗВУКА"); subtitle.setTextColor(Color.WHITE); subtitle.setPadding(0,10,0,8); panel.addView(subtitle);
        addSetting(panel,"Разрешение рендера  •  "+(resolution[0]+1)+"×",1,3,resolution[0],v->{resolution[0]=v;});
        addSetting(panel,"Пропуск кадров  •  "+frameskip[0],0,3,frameskip[0],v->{frameskip[0]=v;});
        addSetting(panel,"Громкость  •  "+(volume[0]*10)+"%",0,10,volume[0],v->{volume[0]=v;});
        addSetting(panel,"Задержка звука  •  "+latency[0],0,4,latency[0],v->{latency[0]=v;});
        AlertDialog dialog = new AlertDialog.Builder(this).setView(panel).setNegativeButton("ПРОДОЛЖИТЬ",(d,w)->NativeApp.resume()).setPositiveButton("СОХРАНИТЬ",(d,w)->{
            getSharedPreferences("gow_audio_video",MODE_PRIVATE).edit().putInt("resolution",resolution[0]).putInt("frameskip",frameskip[0]).putInt("volume",volume[0]).putInt("latency",latency[0]).apply();
            writeCustomSettings(resolution[0],frameskip[0],volume[0],latency[0]);
            new AlertDialog.Builder(this).setTitle("НАСТРОЙКИ СОХРАНЕНЫ").setMessage("Параметры рендера и аудио записаны в профиль игры. Полностью перезапусти игру, чтобы применить их.").setPositiveButton("ПОНЯТНО",(a,b)->NativeApp.resume()).show();
        }).create();
        dialog.setOnCancelListener(d->NativeApp.resume()); dialog.show();
    }

    private interface ValueChanged { void change(int value); }
    private void addSetting(LinearLayout panel,String label,int min,int max,int value,ValueChanged changed) {
        TextView text = new TextView(this); text.setText(label); text.setTextColor(Color.WHITE); text.setPadding(0,12,0,0); panel.addView(text);
        SeekBar bar = new SeekBar(this); bar.setMax(max-min); bar.setProgress(value-min); bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){ public void onProgressChanged(SeekBar s,int p,boolean user){changed.change(p+min); text.setText(label.substring(0,label.indexOf("  •"))+"  •  "+(p+min));} public void onStartTrackingTouch(SeekBar s){} public void onStopTrackingTouch(SeekBar s){} }); panel.addView(bar);
    }

    private void writeCustomSettings(int resolution,int frameskip,int volume,int latency) {
        try {
            File dir=new File(getFilesDir(),"PSP/SYSTEM"); if(!dir.exists())dir.mkdirs(); File file=new File(dir,"ppsspp.ini");
            String old=""; if(file.isFile()){byte[] data=new byte[(int)Math.min(file.length(),1024*1024)]; try(FileInputStream in=new FileInputStream(file)){int n=in.read(data); if(n>0)old=new String(data,0,n,java.nio.charset.StandardCharsets.UTF_8);}}
            String updated=putIni(old,"Graphics","InternalResolution",String.valueOf(resolution+1)); updated=putIni(updated,"Graphics","FrameSkip",String.valueOf(frameskip)); updated=putIni(updated,"Audio","GlobalVolume",String.valueOf(volume)); updated=putIni(updated,"Audio","AudioLatency",String.valueOf(latency)); updated=putIni(updated,"Control","ShowTouchControls","False");
            try(FileOutputStream out=new FileOutputStream(file)){out.write(updated.getBytes(java.nio.charset.StandardCharsets.UTF_8));}
        } catch(Exception ignored) {}
    }
    private String putIni(String source,String section,String key,String value) {
        String[] lines=source.split("\\r?\\n"); StringBuilder out=new StringBuilder(); boolean in=false,foundSection=false,foundKey=false;
        for(String line:lines){String t=line.trim(); if(t.startsWith("[")&&t.endsWith("]")){if(in&&!foundKey){out.append(key).append(" = ").append(value).append('\\n');foundKey=true;} in=t.equalsIgnoreCase("["+section+"]"); if(in)foundSection=true;}
            if(in&&t.toLowerCase().startsWith(key.toLowerCase()+" ")){out.append(key).append(" = ").append(value).append('\\n');foundKey=true;} else out.append(line).append('\\n');}
        if(!foundSection){out.append('[').append(section).append("]\\n");out.append(key).append(" = ").append(value).append('\\n');} else if(in&&!foundKey)out.append(key).append(" = ").append(value).append('\\n'); return out.toString();
    }
    }
}
