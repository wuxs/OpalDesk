package io.github.lengsukq.opaldesk.external

import android.view.MotionEvent
import org.junit.Assert.*
import org.junit.Test

class AirMousePacketQueueTest {
    private fun packet(action: Int, x: Float, buttons: Int = 0) = AirMousePacket(action,x,0f,buttons = buttons)
    @Test fun latestPositionCoalescesWithoutCrossingButtonEdges() {
        val q = AirMousePacketQueue()
        repeat(200) { assertTrue(q.offer(packet(MotionEvent.ACTION_HOVER_MOVE,it.toFloat()))) }
        q.offer(packet(MotionEvent.ACTION_DOWN,199f,MotionEvent.BUTTON_PRIMARY))
        repeat(200) { q.offer(packet(MotionEvent.ACTION_MOVE,it.toFloat(),MotionEvent.BUTTON_PRIMARY)) }
        q.offer(packet(MotionEvent.ACTION_UP,199f))
        assertEquals(199f, q.poll()!!.x,0f)
        assertEquals(MotionEvent.ACTION_DOWN,q.poll()!!.action)
        assertEquals(199f,q.poll()!!.x,0f)
        assertEquals(MotionEvent.ACTION_UP,q.poll()!!.action)
        assertTrue(q.isEmpty())
    }
    @Test fun scrollAccumulatesAndRemainsBounded() {
        val q = AirMousePacketQueue()
        repeat(40) { q.offer(AirMousePacket(MotionEvent.ACTION_SCROLL,0f,0f,v=1f)) }
        assertEquals(12f,q.poll()!!.v,0f)
        assertTrue(q.isEmpty())
    }
    @Test fun overflowIsReportedAndCancelDropsStaleEvents() {
        val q = AirMousePacketQueue()
        repeat(32) { assertTrue(q.offer(packet(if(it%2==0) MotionEvent.ACTION_DOWN else MotionEvent.ACTION_UP,0f))) }
        assertFalse(q.offer(packet(MotionEvent.ACTION_DOWN,0f)))
        q.cancel(packet(MotionEvent.ACTION_CANCEL,3f,MotionEvent.BUTTON_PRIMARY))
        val cancel = q.poll()!!
        assertEquals(MotionEvent.ACTION_CANCEL,cancel.action)
        assertEquals(0,cancel.buttons)
        assertTrue(q.isEmpty())
    }
}
