package io.github.lengsukq.opaldesk.daemon.stream.gamestream;

import java.util.Random;
import org.junit.Assume;
import org.junit.Test;
import static org.junit.Assert.*;

public class GameStreamFecNativeTest {
    @Test public void javaAndNativeParityAndReferenceRecovery() {
        String library=System.getProperty("opal.gamestream.enet.lib");
        Assume.assumeNotNull(library);
        System.load(library);
        Random random=new Random(123);
        for(int ds:new int[]{1,3,10,128,212}) {
            int ps=Math.max(2,(ds*20+99)/100);
            byte[][] data=new byte[ds][1376];
            for(byte[] shard:data)random.nextBytes(shard);
            byte[][] javaParity=GameStreamVideoFec.encodeJava(data,ps);
            byte[][] nativeParity=new byte[ps][1376];
            assertTrue(GameStreamVideoFec.encodeNative(data,nativeParity,1376));
            for(int i=0;i<ps;i++)assertArrayEquals(javaParity[i],nativeParity[i]);
            assertTrue(GameStreamVideoFec.verifyRecoveryNative(data,javaParity));
            assertTrue(GameStreamVideoFec.verifyRecoveryNative(data,nativeParity));
        }
    }
}
