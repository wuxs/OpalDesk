package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;
import io.github.lengsukq.opaldesk.daemon.stream.GameStreamDesktopResources;
import io.github.lengsukq.opaldesk.daemon.stream.GameStreamEncoderCapabilities;

import android.os.SystemClock;
import android.view.InputDevice;
import android.view.MotionEvent;
import java.util.ArrayList;
import java.util.LinkedHashMap;

/** Bounded per-session touch/pen gestures. No events are injected outside the leased display. */
final class GameStreamTouchInput implements AutoCloseable {
    private final GameStreamDesktopResources desktop;
    private final LinkedHashMap<Long,Point> fingers=new LinkedHashMap<>();
    private long touchDown,penDown;
    private Point pen;
    private boolean penHover;
    private int penButtons;
    private static final class Point {
        final int id,tool;
        final MotionEvent.PointerCoords coords=new MotionEvent.PointerCoords();
        Point(int id,int tool){this.id=id;this.tool=tool;}
    }
    GameStreamTouchInput(GameStreamDesktopResources desktop){this.desktop=desktop;}
    private void update(Point p,float x,float y,float pressure,float major,float minor,int rotation){
        p.coords.x=x*Math.max(0,desktop.width()-1);
        p.coords.y=y*Math.max(0,desktop.height()-1);
        p.coords.pressure=pressure;
        p.coords.size=Math.max(major,minor);
        p.coords.touchMajor=major*Math.max(desktop.width(),desktop.height());
        p.coords.touchMinor=minor*Math.max(desktop.width(),desktop.height());
        if(rotation<=360){
            float angle=(float)Math.toRadians(rotation%180);
            p.coords.orientation=angle>(float)Math.PI/2?angle-(float)Math.PI:angle;
        }else p.coords.orientation=0;
    }
    private int freeId(){
        for(int i=0;i<10;i++){
            boolean used=false;
            for(Point p:fingers.values())if(p.id==i)used=true;
            if(!used)return i;
        }
        return -1;
    }
    void touch(int event,long id,float x,float y,float pressure,float major,float minor,int rotation){
        if(event==4||event==7){cancelTouch();return;}
        if(event==0||event==6)return; // Finger hover is not a touchscreen gesture.
        Point p=fingers.get(id);
        if(event==1){
            if(p!=null||fingers.size()>=10)return;
            if(penDown!=0||penHover)cancelPen();
            p=new Point(freeId(),MotionEvent.TOOL_TYPE_FINGER);
            fingers.put(id,p);
            if(fingers.size()==1)touchDown=SystemClock.uptimeMillis();
        }else if(p==null)return;
        update(p,x,y,event==2?0:pressure,major,minor,rotation);
        if(event==1&&p.coords.pressure==0)p.coords.pressure=1;
        ArrayList<Point> points=new ArrayList<>(fingers.values());
        int index=points.indexOf(p);
        int action=event==1?(points.size()==1?MotionEvent.ACTION_DOWN:MotionEvent.ACTION_POINTER_DOWN|(index<<8))
                :event==2?(points.size()==1?MotionEvent.ACTION_UP:MotionEvent.ACTION_POINTER_UP|(index<<8)):MotionEvent.ACTION_MOVE;
        boolean ok=emit(points,action,touchDown,InputDevice.SOURCE_TOUCHSCREEN,0);
        if(!ok){cancelTouch();return;}
        if(event==2){fingers.remove(id);if(fingers.isEmpty())touchDown=0;}
    }
    void pen(int event,int tool,int buttons,float x,float y,float pressure,float major,float minor,int rotation,int tilt){
        if(event==4||event==7){cancelPen();return;}
        if(event==6){if(penHover&&pen!=null)emit(java.util.List.of(pen),MotionEvent.ACTION_HOVER_EXIT,0,InputDevice.SOURCE_STYLUS,penButtons);penHover=false;return;}
        if(event==5){
            if(pen!=null){
                penButtons=androidPenButtons(buttons);
                emit(java.util.List.of(pen),penDown!=0?MotionEvent.ACTION_MOVE:MotionEvent.ACTION_HOVER_MOVE,penDown,InputDevice.SOURCE_STYLUS,penButtons);
            }
            return;
        }
        int type=tool==2?MotionEvent.TOOL_TYPE_ERASER:MotionEvent.TOOL_TYPE_STYLUS;
        if(pen==null||pen.tool!=type){cancelPen();pen=new Point(0,type);}
        update(pen,x,y,event==0||event==2?0:pressure,major,minor,rotation);
        if(event==0)pen.coords.setAxisValue(MotionEvent.AXIS_DISTANCE,pressure);
        else pen.coords.setAxisValue(MotionEvent.AXIS_DISTANCE,0);
        pen.coords.setAxisValue(MotionEvent.AXIS_TILT,tilt<=90?(float)Math.toRadians(tilt):0);
        penButtons=androidPenButtons(buttons);
        int action;
        if(event==0){
            if(penDown!=0)return;
            action=penHover?MotionEvent.ACTION_HOVER_MOVE:MotionEvent.ACTION_HOVER_ENTER;penHover=true;
        }else if(event==1){
            if(penDown!=0)return;
            cancelTouch();
            if(penHover)emit(java.util.List.of(pen),MotionEvent.ACTION_HOVER_EXIT,0,InputDevice.SOURCE_STYLUS,penButtons);
            penHover=false;penDown=SystemClock.uptimeMillis();action=MotionEvent.ACTION_DOWN;
            if(pen.coords.pressure==0)pen.coords.pressure=1;
        }else{
            if(penDown==0)return;
            action=event==2?MotionEvent.ACTION_UP:MotionEvent.ACTION_MOVE;
        }
        if(!emit(java.util.List.of(pen),action,penDown,InputDevice.SOURCE_STYLUS,penButtons)){cancelPen();return;}
        if(event==2)penDown=0;
    }
    private static int androidPenButtons(int buttons){
        return ((buttons&1)!=0?MotionEvent.BUTTON_STYLUS_PRIMARY:0)|((buttons&2)!=0?MotionEvent.BUTTON_STYLUS_SECONDARY:0);
    }
    private boolean emit(java.util.List<Point> points,int action,long down,int source,int buttons){
        if(points.isEmpty())return false;
        MotionEvent.PointerProperties[] props=new MotionEvent.PointerProperties[points.size()];
        MotionEvent.PointerCoords[] coords=new MotionEvent.PointerCoords[points.size()];
        for(int i=0;i<points.size();i++){
            Point p=points.get(i);props[i]=new MotionEvent.PointerProperties();
            props[i].id=p.id;props[i].toolType=p.tool;coords[i]=p.coords;
        }
        long now=SystemClock.uptimeMillis();
        MotionEvent event=MotionEvent.obtain(down==0?now:down,now,action,points.size(),props,coords,0,buttons,1,1,0,0,source,0);
        try{return desktop.injectMotion(event);}finally{event.recycle();}
    }
    private void cancelTouch(){
        if(!fingers.isEmpty())emit(new ArrayList<>(fingers.values()),MotionEvent.ACTION_CANCEL,touchDown,InputDevice.SOURCE_TOUCHSCREEN,0);
        fingers.clear();touchDown=0;
    }
    private void cancelPen(){
        if(pen!=null){
            if(penDown!=0)emit(java.util.List.of(pen),MotionEvent.ACTION_CANCEL,penDown,InputDevice.SOURCE_STYLUS,0);
            else if(penHover)emit(java.util.List.of(pen),MotionEvent.ACTION_HOVER_EXIT,0,InputDevice.SOURCE_STYLUS,0);
        }
        pen=null;penDown=0;penHover=false;penButtons=0;
    }
    @Override public void close(){cancelTouch();cancelPen();}
}
