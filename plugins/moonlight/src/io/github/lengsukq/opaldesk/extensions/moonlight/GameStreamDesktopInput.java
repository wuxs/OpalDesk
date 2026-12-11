package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;
import io.github.lengsukq.opaldesk.daemon.stream.GameStreamDesktopResources;
import io.github.lengsukq.opaldesk.daemon.stream.GameStreamEncoderCapabilities;

import android.os.SystemClock;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.MotionEvent;
import java.util.LinkedHashSet;
import java.util.Set;

/** Session-scoped input, always routed to the owned DeX display. */
final class GameStreamDesktopInput implements GameStreamInputDecoder.Target, AutoCloseable {
    private static final java.lang.reflect.Method SET_ACTION_BUTTON = findActionButton();
    private static java.lang.reflect.Method findActionButton() {
        try { return MotionEvent.class.getMethod("setActionButton", int.class); }
        catch (ReflectiveOperationException | RuntimeException unavailable) { return null; }
    }
    private final GameStreamDesktopResources desktop;
    private final Set<Integer> heldKeys = new LinkedHashSet<>();
    private final java.util.Map<Integer,Integer> repeats = new java.util.HashMap<>();
    private float x, y;
    private int buttons, meta;
    private long downTime;
    private boolean closed;
    private final GameStreamTouchInput touchInput;
    private final GameStreamGamepadInput gamepadInput;

    GameStreamDesktopInput(GameStreamDesktopResources desktop) {
        this.desktop = desktop;
        this.touchInput = new GameStreamTouchInput(desktop);
        this.gamepadInput = new GameStreamGamepadInput(desktop);
        x = desktop.width() / 2f;
        y = desktop.height() / 2f;
    }
    @Override public synchronized void text(String text){if(ready())desktop.commitText(text);}
    @Override public synchronized void controller(int index,int active,int buttons,int lt,int rt,int lx,int ly,int rx,int ry){
        if(ready())gamepadInput.update(index,active,buttons,lt,rt,lx,ly,rx,ry);
    }
    @Override public synchronized void touch(int event,long id,float x,float y,float pressure,float major,float minor,int rotation){
        if(ready())touchInput.touch(event,id,x,y,pressure,major,minor,rotation);
    }
    @Override public synchronized void pen(int event,int tool,int buttons,float x,float y,float pressure,float major,float minor,int rotation,int tilt){
        if(ready())touchInput.pen(event,tool,buttons,x,y,pressure,major,minor,rotation,tilt);
    }
    private boolean ready() { return !closed && desktop.isReady(); }
    private void position(float nx, float ny) {
        x = Math.max(0, Math.min(desktop.width()-1, nx));
        y = Math.max(0, Math.min(desktop.height()-1, ny));
        motion(buttons == 0 ? MotionEvent.ACTION_HOVER_MOVE : MotionEvent.ACTION_MOVE, 0, 0);
    }
    @Override public synchronized void relative(int dx, int dy) {
        if (ready()) position(x+dx,y+dy);
    }
    @Override public synchronized void absolute(int px,int py,int maxX,int maxY) {
        if (ready() && maxX>0 && maxY>0) position(px*(desktop.width()-1f)/maxX,py*(desktop.height()-1f)/maxY);
    }
    @Override public synchronized void scroll(float h,float v) {
        if (ready()) motion(MotionEvent.ACTION_SCROLL,h,v);
    }
    @Override public synchronized void button(int button, boolean down) {
        if (!ready()) return;
        int mask;
        switch(button) {
            case 1: mask=MotionEvent.BUTTON_PRIMARY; break;
            case 2: mask=MotionEvent.BUTTON_TERTIARY; break;
            case 3: mask=MotionEvent.BUTTON_SECONDARY; break;
            case 4: mask=MotionEvent.BUTTON_BACK; break;
            case 5: mask=MotionEvent.BUTTON_FORWARD; break;
            default: return;
        }
        if (down && (buttons&mask)==0) {
            int old=buttons;
            buttons |= mask;
            if (old==0) {
                downTime=SystemClock.uptimeMillis();
                if (!motion(MotionEvent.ACTION_DOWN,0,0)) {
                    buttons=0; downTime=0;
                }
            }
            if ((buttons&mask)!=0 && !motion(MotionEvent.ACTION_BUTTON_PRESS,0,0,mask) && old!=0)
                motion(MotionEvent.ACTION_MOVE,0,0);
        } else if (!down && (buttons&mask)!=0) {
            buttons &= ~mask;
            motion(MotionEvent.ACTION_BUTTON_RELEASE,0,0,mask);
            motion(buttons==0?MotionEvent.ACTION_UP:MotionEvent.ACTION_MOVE,0,0);
            if(buttons==0) downTime=0;
        }
    }
    private boolean motion(int action,float h,float v) {
        return motion(action,h,v,0);
    }
    private boolean motion(int action,float h,float v,int actionButton) {
        long now=SystemClock.uptimeMillis();
        MotionEvent.PointerProperties pp=new MotionEvent.PointerProperties();
        pp.id=0; pp.toolType=MotionEvent.TOOL_TYPE_MOUSE;
        MotionEvent.PointerCoords pc=new MotionEvent.PointerCoords();
        pc.x=x;pc.y=y;pc.pressure=buttons==0?0f:1f;
        pc.setAxisValue(MotionEvent.AXIS_HSCROLL,h);
        pc.setAxisValue(MotionEvent.AXIS_VSCROLL,v);
        MotionEvent event=MotionEvent.obtain(downTime==0?now:downTime,now,action,1,
                new MotionEvent.PointerProperties[]{pp},new MotionEvent.PointerCoords[]{pc},
                meta,buttons,1f,1f,0,0,InputDevice.SOURCE_MOUSE,0);
        try {
            if(actionButton!=0) {
                if(SET_ACTION_BUTTON==null)return false;
                try { SET_ACTION_BUTTON.invoke(event,actionButton); }
                catch(ReflectiveOperationException | RuntimeException unavailable){return false;}
            }
            return desktop.injectMotion(event);
        } finally {event.recycle();}
    }
    @Override public synchronized void key(int vk,int modifiers,boolean down) {
        if (!ready()) return;
        int key=androidKey(vk);
        if (key==KeyEvent.KEYCODE_UNKNOWN) return;
        meta=0;
        if ((modifiers&1)!=0) meta|=KeyEvent.META_SHIFT_ON;
        if ((modifiers&2)!=0) meta|=KeyEvent.META_CTRL_ON;
        if ((modifiers&4)!=0) meta|=KeyEvent.META_ALT_ON;
        if ((modifiers&8)!=0) meta|=KeyEvent.META_META_ON;
        if (down) {
            int repeat=heldKeys.contains(key)?Math.min(10000,repeats.getOrDefault(key,0)+1):0;
            if (desktop.injectKey(KeyEvent.ACTION_DOWN,key,meta,heldKeys.contains(key),repeat)) {
                heldKeys.add(key);repeats.put(key,repeat);
            }
        } else if (heldKeys.remove(key)) {
            repeats.remove(key);
            desktop.injectKey(KeyEvent.ACTION_UP,key,meta,true);
        }
    }
    static int androidKey(int vk) {
        if(vk>=0x41&&vk<=0x5a)return KeyEvent.KEYCODE_A+vk-0x41;
        if(vk>=0x30&&vk<=0x39)return KeyEvent.KEYCODE_0+vk-0x30;
        if(vk>=0x70&&vk<=0x7b)return KeyEvent.KEYCODE_F1+vk-0x70;
        if(vk>=0x60&&vk<=0x69)return KeyEvent.KEYCODE_NUMPAD_0+vk-0x60;
        switch(vk){
            case 8:return KeyEvent.KEYCODE_DEL;
            case 9:return KeyEvent.KEYCODE_TAB;
            case 13:return KeyEvent.KEYCODE_ENTER;
            case 16:case 0xa0:return KeyEvent.KEYCODE_SHIFT_LEFT;
            case 0xa1:return KeyEvent.KEYCODE_SHIFT_RIGHT;
            case 17:case 0xa2:return KeyEvent.KEYCODE_CTRL_LEFT;
            case 0xa3:return KeyEvent.KEYCODE_CTRL_RIGHT;
            case 18:case 0xa4:return KeyEvent.KEYCODE_ALT_LEFT;
            case 0xa5:return KeyEvent.KEYCODE_ALT_RIGHT;
            case 0x14:return KeyEvent.KEYCODE_CAPS_LOCK;
            case 0x1b:return KeyEvent.KEYCODE_ESCAPE;
            case 0x20:return KeyEvent.KEYCODE_SPACE;
            case 0x21:return KeyEvent.KEYCODE_PAGE_UP;
            case 0x22:return KeyEvent.KEYCODE_PAGE_DOWN;
            case 0x23:return KeyEvent.KEYCODE_MOVE_END;
            case 0x24:return KeyEvent.KEYCODE_MOVE_HOME;
            case 0x25:return KeyEvent.KEYCODE_DPAD_LEFT;
            case 0x26:return KeyEvent.KEYCODE_DPAD_UP;
            case 0x27:return KeyEvent.KEYCODE_DPAD_RIGHT;
            case 0x28:return KeyEvent.KEYCODE_DPAD_DOWN;
            case 0x2d:return KeyEvent.KEYCODE_INSERT;
            case 0x2e:return KeyEvent.KEYCODE_FORWARD_DEL;
            case 0x5b:return KeyEvent.KEYCODE_META_LEFT;
            case 0x5c:return KeyEvent.KEYCODE_META_RIGHT;
            case 0x6a:return KeyEvent.KEYCODE_NUMPAD_MULTIPLY;
            case 0x6b:return KeyEvent.KEYCODE_NUMPAD_ADD;
            case 0x6d:return KeyEvent.KEYCODE_NUMPAD_SUBTRACT;
            case 0x6e:return KeyEvent.KEYCODE_NUMPAD_DOT;
            case 0x6f:return KeyEvent.KEYCODE_NUMPAD_DIVIDE;
            case 0xba:return KeyEvent.KEYCODE_SEMICOLON;
            case 0xbb:return KeyEvent.KEYCODE_EQUALS;
            case 0xbc:return KeyEvent.KEYCODE_COMMA;
            case 0xbd:return KeyEvent.KEYCODE_MINUS;
            case 0xbe:return KeyEvent.KEYCODE_PERIOD;
            case 0xbf:return KeyEvent.KEYCODE_SLASH;
            case 0xc0:return KeyEvent.KEYCODE_GRAVE;
            case 0xdb:return KeyEvent.KEYCODE_LEFT_BRACKET;
            case 0xdc:return KeyEvent.KEYCODE_BACKSLASH;
            case 0xdd:return KeyEvent.KEYCODE_RIGHT_BRACKET;
            case 0xde:return KeyEvent.KEYCODE_APOSTROPHE;
            default:return KeyEvent.KEYCODE_UNKNOWN;
        }
    }
    @Override public synchronized void close() {
        if(closed)return;
        touchInput.close();
        gamepadInput.close();
        if(buttons!=0){buttons=0;motion(MotionEvent.ACTION_CANCEL,0,0);}
        for(int key:heldKeys) desktop.injectKey(KeyEvent.ACTION_UP,key,0,true);
        heldKeys.clear(); repeats.clear(); meta=0;closed=true;
    }
}
