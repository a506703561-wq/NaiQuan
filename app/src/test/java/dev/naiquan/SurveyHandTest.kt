package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import org.junit.Assert.*
import org.junit.Test

class SurveyHandTest {
    private val head=V(0f,1.6f,0f)
    private val palm=V(.12f,1.19f,-.32f)
    private val grip=V(.13f,1.22f,-.40f)
    private val right=SurveyHand(1)

    @Test fun hiddenFingersAtContactKeepOnlyTheOpenStateAndNativePoseCanFinishTheGrab(){
        val draft=WalkDraft{}
        val center=Footprint(0f,0f)
        val north=Footprint(0f,-1f)
        val ring=ArenaBoundary.create(center,emptyList(),emptyList(),null)
        draft.update(center,north,ring.borders,0f,true)
        val gaze=draft.gaze
        fun frame(sample:Pair<V,Boolean>?,now:Long):Boolean{
            right.read(sample,gaze.activeSide,now)
            val p=right.point
            return gaze.update(center,1.6f,north,-.44f,0f,p?.let{Footprint(it.x,it.z)},
                right.side,right.down,.02f,handY=p?.y?:0f)
        }
        val open=surveyGrip(head,palm,grip,grip+V(.08f,0f,0f),null,null,false)
        assertFalse(frame(open,1000L))
        assertNotNull(gaze.pick)
        assertFalse(frame(null,1020L))
        assertNull(right.point)
        val contact=surveyGrip(head,null,null,null,grip,.91f,false)
        assertTrue(frame(contact,1060L))
        assertEquals(1,gaze.activeSide)
        val pulling=surveyGrip(head,palm,null,null,grip+V(0f,-.09f,0f),.51f,true)
        repeat(5){assertTrue(frame(pulling,1080L+20L*it))}
        assertNotEquals(ring.borders,draft.edges)
        assertTrue(frame(open,1180L))
        assertFalse(gaze.dragging)
        draft.undo()
        assertEquals(ring.borders,draft.edges)
    }

    @Test fun heldPinchesCannotStealAnotherHandOrReenterAfterALongLoss(){
        right.read(grip to true,0,0L)
        assertNull(right.point)
        right.read(grip to false,0,20L)
        right.read(grip to true,-1,40L)
        right.read(grip to true,0,60L)
        assertNull(right.point)
        right.read(grip to false,0,80L)
        right.read(null,0,100L)
        right.read(grip to true,0,240L)
        assertNull(right.point)
        right.read(grip to false,0,260L)
        right.read(grip to true,0,280L)
        assertEquals(grip,right.point)
    }

    @Test fun contactHysteresisAcceptsShallowPinchesButRejectsFistsAndInvalidMeasurements(){
        fun fingers(gap:Float,held:Boolean,strength:Float?=null)=
            surveyGrip(head,palm,grip,grip+V(gap,0f,0f),null,strength,held)!!.second
        assertTrue(fingers(.027f,false))
        assertFalse(fingers(.04f,false))
        assertTrue(fingers(.04f,true))
        assertTrue(fingers(.05f,false,.82f))
        assertFalse(fingers(.08f,true,.99f))
        assertNull(surveyGrip(head,palm,palm,palm+V(.01f,0f,0f),null,null,false))
        assertNull(surveyGrip(head,null,null,null,head,.96f,false))
        assertNull(surveyGrip(head,palm,null,null,grip+V(1f,0f,0f),.82f,true))
        assertNull(surveyGrip(head,null,null,null,grip,Float.NaN,false))
    }
}
