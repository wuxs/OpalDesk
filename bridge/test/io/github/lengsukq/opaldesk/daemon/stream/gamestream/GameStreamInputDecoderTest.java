package io.github.lengsukq.opaldesk.extensions.moonlight;

import io.github.lengsukq.opaldesk.daemon.stream.gamestream.*;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.Test;
import static org.junit.Assert.*;

public class GameStreamInputDecoderTest {
    static class Target implements GameStreamInputDecoder.Target {
        String last;
        public void relative(int dx,int dy){last="rel:"+dx+":"+dy;}
        public void absolute(int x,int y,int w,int h){last="abs:"+x+":"+y+":"+w+":"+h;}
        public void button(int b,boolean down){last="btn:"+b+":"+down;}
        public void scroll(float x,float y){last="scroll:"+x+":"+y;}
        public void key(int k,int m,boolean down){last="key:"+k+":"+m+":"+down;}
        public void text(String value){last=value;}
        public void touch(int event,long id,float x,float y,float pressure,float major,float minor,int rotation){last="touch:"+event+":"+id+":"+x;}
        public void controller(int index,int active,int buttons,int lt,int rt,int lx,int ly,int rx,int ry){last="controller:"+index+":"+buttons+":"+lx;}
    }
    static ByteBuffer packet(int magic,int size) {
        ByteBuffer b=ByteBuffer.allocate(size).putInt(size-4);
        b.order(ByteOrder.LITTLE_ENDIAN).putInt(magic).order(ByteOrder.BIG_ENDIAN);
        return b;
    }
    @Test public void mixedEndianInputAndBounds() {
        Target t=new Target();
        assertTrue(GameStreamInputDecoder.dispatch(packet(7,12).putShort((short)-15).putShort((short)20).array(),t));
        assertEquals("rel:-15:20",t.last);
        assertTrue(GameStreamInputDecoder.dispatch(packet(5,18).putShort((short)99).putShort((short)49)
                .putShort((short)0).putShort((short)99).putShort((short)49).array(),t));
        assertEquals("abs:99:49:99:49",t.last);
        assertTrue(GameStreamInputDecoder.dispatch(packet(8,9).put((byte)1).array(),t));
        assertEquals("btn:1:true",t.last);
        assertTrue(GameStreamInputDecoder.dispatch(packet(3,14).put((byte)0).order(ByteOrder.LITTLE_ENDIAN)
                .putShort((short)0x8041).put((byte)2).putShort((short)0).array(),t));
        assertEquals("key:65:2:true",t.last);
        byte[] bad=packet(8,9).put((byte)9).array();
        assertFalse(GameStreamInputDecoder.dispatch(bad,t));
        bad=packet(7,12).putShort((short)1).putShort((short)2).array();bad[0]=1;
        assertFalse(GameStreamInputDecoder.dispatch(bad,t));
        assertEquals("key:65:2:true",t.last);
    }
    @Test public void unicodeTouchAndControllerVectors() {
        Target t=new Target();
        byte[] utf8="中文".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        assertTrue(GameStreamInputDecoder.dispatch(packet(0x17,8+utf8.length).put(utf8).array(),t));
        assertEquals("中文",t.last);
        assertFalse(GameStreamInputDecoder.dispatch(packet(0x17,9).put((byte)0xff).array(),t));
        ByteBuffer touch=packet(0x55000002,36).order(ByteOrder.LITTLE_ENDIAN);
        touch.put((byte)1).put((byte)0).putShort((short)0).putInt(42)
                .putFloat(.5f).putFloat(.25f).putFloat(1).putFloat(.1f).putFloat(.1f);
        assertTrue(GameStreamInputDecoder.dispatch(touch.array(),t));
        assertEquals("touch:1:42:0.5",t.last);
        touch.putFloat(16,Float.NaN);
        assertFalse(GameStreamInputDecoder.dispatch(touch.array(),t));
        ByteBuffer pad=packet(0x0c,34).order(ByteOrder.LITTLE_ENDIAN);
        pad.putShort((short)0x1a).putShort((short)0).putShort((short)1).putShort((short)0x14)
                .putShort((short)0x1000).put((byte)0).put((byte)0).putShort((short)-123)
                .putShort((short)0).putShort((short)0).putShort((short)0)
                .putShort((short)0x9c).putShort((short)0).putShort((short)0x55);
        assertTrue(GameStreamInputDecoder.dispatch(pad.array(),t));
        assertEquals("controller:0:4096:-123",t.last);
    }
}
