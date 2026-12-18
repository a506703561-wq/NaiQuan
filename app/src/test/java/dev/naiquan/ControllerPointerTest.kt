package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import org.junit.Assert.*
import org.junit.Test

class ControllerPointerTest {
    private val right=V(1f,0f,0f)
    private val up=V(0f,1f,0f)
    private val normal=V(0f,0f,1f)
    private val center=V(0f,1.5f,-1f)
    private val forward=V(0f,0f,-1f)
    private fun front(o:V,d:V)=aimPanel(o,d,center,right,up,normal,.90f,.6f)

    @Test fun eitherGripCanPointAtTheSameButtonWithoutCameraHands(){
        val key=KeyDeck.Key("center",5,1f).apply { x=.11f;y=-.05f;w=.15f;h=.07f }
        for(side in listOf(-1f,1f)){
            val origin=V(side*.22f,1.2f,-.52f)
            val delta=center+V(.11f,-.05f,0f)-origin
            val ray=delta/delta.length()
            val trigger=ControllerTrigger()
            val latch=TriggerLatch()
            val capture=ControllerKeyCapture()
            var calls=0
            fun sample(now:Long){
                val r=trigger.ray(origin,ray,now)
                val point=requireNotNull(front(r.origin,r.direction))
                assertTrue(key.hasPoint(point.x,point.y))
                assertEquals(r.pressed,capture.update(r){a,d->front(a,d)?.let{key.hasPoint(it.x,it.y)}==true})
                if(latch.sample(now,true,true,r.down,r.pressed))calls++
            }
            trigger.update(false,0f,100)
            sample(102)
            trigger.update(true,1f,107)
            sample(111)
            repeat(20){i->
                val time=120L+i*16L
                trigger.update(true,1f,time)
                sample(time)
            }
            trigger.update(false,0f,440)
            sample(448)
            assertEquals(1,calls)
            assertTrue(latch.nativeUntil>448L)
            trigger.update(true,1f,501)
            trigger.update(false,0f,503)
            sample(511)
            assertEquals(2,calls)
        }
    }

    @Test fun sidePanelUsesItsOwnOrientationAndIgnoresBackFaces(){
        val p=requireNotNull(aimPanel(V(.15f,1.32f,-.42f),right,V(.95f,1.4f,-.55f),
            normal,up,V(-1f,0f,0f),.42f,.48f))
        assertEquals(.13f,p.x,.00001f)
        assertEquals(-.08f,p.y,.00001f)
        assertEquals(.8f,p.distance,.00001f)
        assertNull(front(center+forward,forward))
        assertNull(front(center+forward,normal))
        assertNull(front(center+normal,right))
        assertNull(front(center+normal+right,forward))
        assertNull(front(center+normal*6f,forward))
        assertNull(front(center+normal,V.ZERO))
        assertNull(aimPanel(center+normal,forward,center,right,up,normal,Float.NaN,.6f))
    }

    @Test fun heldPressCannotTransferToNextPageOrOutOfADialog(){
        val latch=TriggerLatch()
        assertTrue(latch.sample(30,true,true,true,true))
        assertFalse(latch.sample(32,true,true,true,true))
        assertFalse(latch.sample(42,true,false,true,true))
        assertFalse(latch.sample(52,false,false,false,false))
        assertFalse(latch.sample(64,true,true,true,true))
        assertFalse(latch.sample(80,true,true,false,false))
        assertTrue(latch.sample(100,true,true,true,true))
    }
}
