package com.gow.chains;

import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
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

public class GameActivity extends PpssppActivity {
    private TouchPad touchPad;

    @Override public void onCreate(android.os.Bundle state) {
        super.onCreate(state);
        touchPad = new TouchPad();
        addContentView(touchPad, new FrameLayout.LayoutParams(-1, -1, Gravity.TOP | Gravity.START));
    }

    @Override public void onDestroy() {
        if (touchPad != null) touchPad.releaseAll();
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
        private int analogX = 0, analogY = 0;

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
        private boolean inMenu(float x,float y) {
            float dx=x-menuX(), dy=y-menuY();
            return dx*dx+dy*dy < dp(62)*dp(62);
        }
        private void saveLayout() {
            JSONArray array = new JSONArray();
            for (int i=0;i<centers.length;i++)
                array.put(new JSONObject().put("x",centers[i][0]).put("y",centers[i][1]));
            getSharedPreferences("psp_layout", MODE_PRIVATE).edit().putString("positions",array.toString()).apply();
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
            for (int i=0;i<labels.length;i++) {
                float x=centers[i][0]*getWidth(), y=centers[i][1]*getHeight(), r=radius(i);
                p.setStyle(Paint.Style.FILL); p.setColor(Color.argb(editMode?190:105,30,35,45)); c.drawCircle(x,y,r,p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2)); p.setColor(editMode && selected==i ? Color.YELLOW : Color.argb(190,225,215,195)); c.drawCircle(x,y,r,p);
                p.setStyle(Paint.Style.FILL); p.setColor(Color.WHITE); p.setTypeface(Typeface.DEFAULT_BOLD);
                p.setTextAlign(Paint.Align.CENTER); p.setTextSize(dp(i==0?10:14)); c.drawText(labels[i],x,y+dp(5),p);
            }
            p.setStyle(Paint.Style.FILL); p.setColor(Color.argb(220,22,26,34));
            c.drawRoundRect(menuX()-dp(58),menuY()-dp(17),menuX()+dp(58),menuY()+dp(17),dp(12),dp(12),p);
            p.setColor(Color.WHITE); p.setTextAlign(Paint.Align.CENTER); p.setTypeface(Typeface.DEFAULT_BOLD); p.setTextSize(dp(11));
            c.drawText(editMode ? "ГОТОВО" : "МЕНЮ",menuX(),menuY()+dp(4),p);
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
            int nx=Math.abs(x)<.28f?0:(x<0?-1:1), ny=Math.abs(y)<.28f?0:(y<0?-1:1);
            if(nx!=analogX){ if(analogX<0)key(KeyEvent.KEYCODE_DPAD_LEFT,false); if(analogX>0)key(KeyEvent.KEYCODE_DPAD_RIGHT,false); if(nx<0)key(KeyEvent.KEYCODE_DPAD_LEFT,true); if(nx>0)key(KeyEvent.KEYCODE_DPAD_RIGHT,true); analogX=nx; }
            if(ny!=analogY){ if(analogY<0)key(KeyEvent.KEYCODE_DPAD_UP,false); if(analogY>0)key(KeyEvent.KEYCODE_DPAD_DOWN,false); if(ny<0)key(KeyEvent.KEYCODE_DPAD_UP,true); if(ny>0)key(KeyEvent.KEYCODE_DPAD_DOWN,true); analogY=ny; }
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
                int b=hit(x,y);
                // Let ordinary gameplay touches reach PPSSPP's SurfaceView.
                // Only capture the gesture when it starts on a virtual control.
                if (action == MotionEvent.ACTION_DOWN && b < 0) return false;
                if(b==0){analogPointer=pid; setAnalog(0,0);}
                else if(b>0){held.put(pid,keys[b]);key(keys[b],true);}
                invalidate(); return true;
            }
            if(action==MotionEvent.ACTION_MOVE) {
                if(analogPointer>=0) for(int i=0;i<e.getPointerCount();i++) if(e.getPointerId(i)==analogPointer) {
                    float dx=(e.getX(i)-centers[0][0]*getWidth())/radius(0);
                    float dy=(e.getY(i)-centers[0][1]*getHeight())/radius(0);
                    setAnalog(Math.max(-1,Math.min(1,dx)),Math.max(-1,Math.min(1,dy)));
                }
                return true;
            }
            if(action==MotionEvent.ACTION_UP || action==MotionEvent.ACTION_POINTER_UP || action==MotionEvent.ACTION_CANCEL) {
                if(action==MotionEvent.ACTION_CANCEL){releaseAll();return true;}
                if(analogPointer==pid){analogPointer=-1;clearAnalog();}
                Integer k=held.remove(pid); if(k!=null)key(k,false);
                invalidate(); return true;
            }
            return true;
        }
        void releaseAll(){for(Integer k:held.values())key(k,false);held.clear();analogPointer=-1;clearAnalog();}
    }
}