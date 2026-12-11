package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;
import io.github.lengsukq.opaldesk.daemon.stream.GameStreamDesktopResources;
import io.github.lengsukq.opaldesk.daemon.stream.GameStreamEncoderCapabilities;

import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.MotionEvent;

/** One logical gamepad, display-targeted. No virtual physical-device or rumble claims. */
final class GameStreamGamepadInput implements AutoCloseable {
    private static final int[] MASKS={1,2,4,8,0x10,0x20,0x40,0x80,0x100,0x200,0x400,0x1000,0x2000,0x4000,0x8000};
    private static final int[] KEYS={KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_DPAD_LEFT,KeyEvent.KEYCODE_DPAD_RIGHT,
        KeyEvent.KEYCODE_BUTTON_START,KeyEvent.KEYCODE_BUTTON_SELECT,KeyEvent.KEYCODE_BUTTON_THUMBL,KeyEvent.KEYCODE_BUTTON_THUMBR,
        KeyEvent.KEYCODE_BUTTON_L1,KeyEvent.KEYCODE_BUTTON_R1,KeyEvent.KEYCODE_BUTTON_MODE,KeyEvent.KEYCODE_BUTTON_A,KeyEvent.KEYCODE_BUTTON_B,
        KeyEvent.KEYCODE_BUTTON_X,KeyEvent.KEYCODE_BUTTON_Y};
    private final GameStreamDesktopResources desktop;
    private int held;
    private boolean active;
    GameStreamGamepadInput(GameStreamDesktopResources desktop){this.desktop=desktop;}
    void update(int index,int activeMask,int buttons,int lt,int rt,int lx,int ly,int rx,int ry){
        if((activeMask&1)==0){close();return;}
        if(index!=0)return;
        active=true;
        int changed=held^buttons;
        for(int i=0;i<MASKS.length;i++)if((changed&MASKS[i])!=0){
            boolean down=(buttons&MASKS[i])!=0;
            if(key(KEYS[i],down)){
                if(down)held|=MASKS[i];else held&=~MASKS[i];
            }
        }
        axes(lt,rt,lx,ly,rx,ry);
    }
    private boolean key(int code,boolean down){
        long now=SystemClock.uptimeMillis();
        return desktop.injectInput(new KeyEvent(now,now,down?KeyEvent.ACTION_DOWN:KeyEvent.ACTION_UP,code,0,0,
                KeyCharacterMap.VIRTUAL_KEYBOARD,0,KeyEvent.FLAG_FROM_SYSTEM,InputDevice.SOURCE_GAMEPAD));
    }
    private void axes(int lt,int rt,int lx,int ly,int rx,int ry){
        long now=SystemClock.uptimeMillis();
        MotionEvent.PointerProperties pp=new MotionEvent.PointerProperties();pp.id=0;pp.toolType=MotionEvent.TOOL_TYPE_UNKNOWN;
        MotionEvent.PointerCoords pc=new MotionEvent.PointerCoords();
        pc.setAxisValue(MotionEvent.AXIS_X,lx/32768f);pc.setAxisValue(MotionEvent.AXIS_Y,-ly/32768f);
        pc.setAxisValue(MotionEvent.AXIS_Z,rx/32768f);pc.setAxisValue(MotionEvent.AXIS_RZ,-ry/32768f);
        pc.setAxisValue(MotionEvent.AXIS_LTRIGGER,lt/255f);pc.setAxisValue(MotionEvent.AXIS_RTRIGGER,rt/255f);
        MotionEvent event=MotionEvent.obtain(now,now,MotionEvent.ACTION_MOVE,1,new MotionEvent.PointerProperties[]{pp},
            new MotionEvent.PointerCoords[]{pc},0,0,1,1,KeyCharacterMap.VIRTUAL_KEYBOARD,0,InputDevice.SOURCE_JOYSTICK,0);
        try{desktop.injectMotion(event);}finally{event.recycle();}
    }
    @Override public void close(){
        if(!active)return;
        for(int i=0;i<MASKS.length;i++)if((held&MASKS[i])!=0)key(KEYS[i],false);
        held=0;active=false;axes(0,0,0,0,0,0);
    }
}
