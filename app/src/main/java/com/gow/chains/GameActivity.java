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
        private final float[][] centers = {
            {.12f,.76f},{.25f,.68f},{.25f,.84f},{.19f,.76f},{.31f,.76f},
            {.08f,.18f},{.92f,.18f},{.87f,.58f},{.94f,.68f},{.81f,.69f},{.88f,.80f},{.57f,.91f},{.43f,.91f}
        };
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

        TouchPad() { super(GameActivity.this); setBackgroundColor(Color.TRANSPARENT); setLayerType(View.LAYER_TYPE_HARDWARE, null); }

        private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
        private float radius(int i) { return dp(i == 0 ? 43 : (i >= 1 && i <= 4 ? 23 : (i >= 5 && i <= 10 ? 27 : 22))); }

        @Override protected void onDraw(Canvas c) {
            super.onDraw(c);
            for (int i=0;i<labels.length;i++) {
                float x=centers[i][0]*getWidth(), y=centers[i][1]*getHeight(), r=radius(i);
                p.setStyle(Paint.Style.FILL); p.setColor(Color.argb(105,30,35,45)); c.drawCircle(x,y,r,p);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(2)); p.setColor(Color.argb(190,225,215,195)); c.drawCircle(x,y,r,p);
                p.setStyle(Paint.Style.FILL); p.setColor(Color.WHITE); p.setTypeface(Typeface.DEFAULT_BOLD);
                p.setTextAlign(Paint.Align.CENTER); p.setTextSize(dp(i==0?10:14)); c.drawText(labels[i],x,y+dp(5),p);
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
            if(action==MotionEvent.ACTION_DOWN || action==MotionEvent.ACTION_POINTER_DOWN) {
                float x=e.getX(index), y=e.getY(index); int b=hit(x,y);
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