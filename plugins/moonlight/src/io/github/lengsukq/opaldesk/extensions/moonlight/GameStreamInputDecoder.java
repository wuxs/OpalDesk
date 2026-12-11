package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Parses bounded Gen7 input packets into desktop-only semantic input events. */
public final class GameStreamInputDecoder {
    public interface Target {
        void relative(int dx, int dy);
        void absolute(int x, int y, int maxX, int maxY);
        void button(int button, boolean down);
        void scroll(float horizontal, float vertical);
        void key(int windowsVk, int modifiers, boolean down);
        default void text(String text) {}
        default void touch(int event,long id,float x,float y,float pressure,float major,float minor,int rotation) {}
        default void pen(int event,int tool,int buttons,float x,float y,float pressure,float major,float minor,int rotation,int tilt) {}
        default void controller(int index,int active,int buttons,int lt,int rt,int lx,int ly,int rx,int ry) {}
    }
    private GameStreamInputDecoder() {}

    /** Unsupported extension packets are ignored; malformed supported messages are rejected. */
    public static boolean dispatch(byte[] payload, Target target) {
        if (payload == null || payload.length < 8 || payload.length > 4096 || target == null) return false;
        ByteBuffer be = ByteBuffer.wrap(payload).order(ByteOrder.BIG_ENDIAN);
        if (be.getInt(0) != payload.length - 4) return false;
        ByteBuffer le = ByteBuffer.wrap(payload).order(ByteOrder.LITTLE_ENDIAN);
        switch (le.getInt(4)) {
            case 3:
            case 4:
                if (payload.length != 14) return false;
                target.key(le.getShort(9) & 0xff, payload[11] & 0xff, le.getInt(4) == 3);
                return true;
            case 7:
                if (payload.length != 12) return false;
                target.relative(be.getShort(8), be.getShort(10));
                return true;
            case 5:
                if (payload.length != 18) return false;
                int x = be.getShort(8), y = be.getShort(10), maxX = be.getShort(14), maxY = be.getShort(16);
                if (maxX <= 0 || maxY <= 0 || x < 0 || y < 0 || x > maxX || y > maxY) return false;
                target.absolute(x, y, maxX, maxY);
                return true;
            case 8:
            case 9:
                if (payload.length != 9 || (payload[8] & 255) < 1 || (payload[8] & 255) > 5) return false;
                target.button(payload[8] & 255, le.getInt(4) == 8);
                return true;
            case 10:
                if (payload.length != 14) return false;
                target.scroll(0, be.getShort(8) / 120f);
                return true;
            case 0x55000001:
                if (payload.length != 10) return false;
                target.scroll(be.getShort(8) / 120f, 0);
                return true;
            case 0x17:
                if(payload.length<=8||payload.length>40)return false;
                try {
                    String value=java.nio.charset.StandardCharsets.UTF_8.newDecoder()
                        .onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                        .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT)
                        .decode(ByteBuffer.wrap(payload,8,payload.length-8)).toString();
                    if(value.indexOf('\0')>=0)return false;
                    target.text(value);return true;
                } catch(java.nio.charset.CharacterCodingException bad){return false;}
            case 0x55000002:
                if(payload.length!=36)return false;
                int event=payload[8]&255;
                if(event>7||event==5)return false;
                if(event!=4&&event!=7&&!validFloats(le,16,5))return false;
                target.touch(event,Integer.toUnsignedLong(le.getInt(12)),le.getFloat(16),le.getFloat(20),
                        le.getFloat(24),le.getFloat(28),le.getFloat(32),le.getShort(10)&65535);
                return true;
            case 0x55000003:
                if(payload.length!=36||(payload[8]&255)>7||(payload[9]&255)>2)return false;
                int penEvent=payload[8]&255;
                if(penEvent!=4&&penEvent!=5&&penEvent!=7&&(!validFloats(le,12,3)||!validFloats(le,28,2)))return false;
                target.pen(penEvent,payload[9]&255,payload[10]&7,le.getFloat(12),le.getFloat(16),le.getFloat(20),
                        le.getFloat(28),le.getFloat(32),le.getShort(24)&65535,payload[26]&255);
                return true;
            case 0x0c:
                if(payload.length!=34||(le.getShort(8)&65535)!=0x1a||(le.getShort(14)&65535)!=0x14
                        ||(le.getShort(28)&65535)!=0x9c||(le.getShort(32)&65535)!=0x55)return false;
                int index=le.getShort(10)&65535;
                if(index>=16)return false;
                target.controller(index,le.getShort(12)&65535,(le.getShort(16)&65535)|((le.getShort(30)&65535)<<16),
                        payload[18]&255,payload[19]&255,le.getShort(20),le.getShort(22),le.getShort(24),le.getShort(26));
                return true;
            default:
                return false;
        }
    }
    private static boolean validFloats(ByteBuffer bb,int offset,int count){
        for(int i=0;i<count;i++){float f=bb.getFloat(offset+4*i);if(!Float.isFinite(f)||f<0||f>1)return false;}
        return true;
    }
}
