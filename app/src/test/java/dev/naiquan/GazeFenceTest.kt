package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class GazeFenceTest {
    private val center=Footprint(0f,0f)
    private val north=Footprint(0f,-1.5f)
    private val hand=Footprint(.17f,-.43f)
    private val corners=listOf(Footprint(-2f,-1.5f),Footprint(2f,-1.5f),Footprint(2f,1.5f),Footprint(-2f,1.5f))
    private val box=corners.mapIndexed{i,p->BoundaryEdge(p,corners[(i+1)%4],LineType.WALL)}
    private val draft=WalkDraft{}.also{it.update(center,north,box,0f,true)}
    private val gaze=draft.gaze
    private fun frame(held:Boolean,target:Footprint=north,y:Float=.78f,
                      position:Footprint?=hand,side:Int=1,blocked:Boolean=false,dt:Float=.02f,
                      handY:Float=1.25f,switched:Boolean=false)=
        gaze.update(center,1.85f,target,y-1.60f,.25f,position,side,held,dt,blocked,handY,switched)

    @Test fun rayChoosesRopesPostsOrFloorByWorldHeight(){
        for(h in listOf(.49f,.78f,1.07f,.022f)){
            assertFalse(frame(false,y=h))
            val hit=requireNotNull(gaze.pick)
            assertFalse(hit.corner)
            assertEquals(0,hit.index)
            assertEquals(h+.25f,hit.height,.001f)
            assertEquals(0f,(north-hit.point).length(),.001f)
        }
        frame(false,y=1.6f)
        assertNull(gaze.pick)
        frame(false,y=.25f)
        assertNull(gaze.pick)
        frame(false,corners[1],1.22f)
        assertTrue(requireNotNull(gaze.pick).corner)
        assertEquals(1,gaze.pick!!.index)
        frame(false,target=center)
        assertNull(gaze.pick)
    }

    @Test fun pinchMustStartOnAVisibleRopeAndDoesNotStealMapEditing(){
        assertFalse(frame(true))
        frame(false)
        assertFalse(frame(true,blocked=true))
        assertNull(gaze.pick)
        assertFalse(frame(true))
        frame(false)
        assertFalse(frame(true,y=1.7f))
        assertFalse(frame(true))
        val u=draft.map.x(north)/SurveyProjection.WIDTH
        val v=draft.map.y(north)/SurveyProjection.HEIGHT
        assertTrue(draft.begin(u,v))
        frame(false)
        assertFalse(frame(true))
        gaze.reset()
        assertTrue(draft.busy)
        draft.end()
        assertFalse(draft.canUndo)
    }

    @Test fun gripLocksTheRailAndUndoRestoresTheWholeEditInOneStep(){
        frame(false)
        assertTrue(frame(true))
        assertEquals(1,gaze.activeSide)
        assertFalse(draft.begin(.5f,.5f))
        draft.drag(.1f,.3f)
        assertEquals(box,draft.edges)
        val push=hand+Footprint(.02f,-.2f)
        repeat(12){assertTrue(frame(true,box[2].center,position=push))}
        val selected=requireNotNull(gaze.pick)
        assertEquals(0,selected.index)
        assertEquals(-1.83f,selected.point.z,.012f)
        assertEquals(box[2],draft.edges[2])
        assertFalse(draft.canUndo)
        assertTrue(frame(false))
        assertFalse(gaze.dragging)
        assertTrue(draft.canUndo)
        draft.undo()
        assertEquals(box,draft.edges)
        assertFalse(draft.canUndo)
    }

    @Test fun cornerMovesInBothAxesAndInvalidShapeKeepsLastValidVertex(){
        val post=corners[0]
        frame(false,post)
        assertTrue(frame(true,post))
        repeat(10){frame(true,position=hand+Footprint(.22f,.14f))}
        val accepted=draft.edges
        assertTrue(accepted[0].a.x>post.x+.29f)
        assertTrue(accepted[0].a.z>post.z+.17f)
        assertEquals(accepted[0].a,accepted.last().b)
        assertEquals(accepted[0].a,gaze.pick!!.point)
        assertEquals(box[1],accepted[1])
        frame(true,position=hand+Footprint(2.3f,1.97f),dt=.09f)
        assertEquals(accepted,draft.edges)
        assertTrue(RingEdit.contains(draft.edges,center))
        draft.reset()
        assertNull(gaze.pick)
        assertFalse(gaze.dragging || draft.busy || draft.canUndo)
    }

    @Test fun shortDropReanchorsAndLongLossRequiresRelease(){
        frame(false)
        frame(true)
        val moved=hand+Footprint(0f,.14f)
        repeat(7){frame(true,position=moved)}
        val last=draft.edges
        assertNotEquals(box,last)
        assertTrue(frame(false,position=null,dt=.06f))
        assertTrue(gaze.dragging)
        val jumped=hand+Footprint(0f,-.18f)
        repeat(4){frame(true,position=jumped)}
        assertEquals(last,draft.edges)
        repeat(3){frame(true,position=hand,side=-1,dt=.045f)}
        assertFalse(gaze.dragging)
        assertEquals(last,draft.edges)
        assertTrue(draft.canUndo)
        assertFalse(frame(true))
        draft.undo()
        assertEquals(box,draft.edges)
    }

    @Test fun briefGlanceDoesNotDragButSustainedGazeCanPullNearer(){
        frame(false)
        frame(true)
        repeat(4){frame(true,y=.49f)}
        assertEquals(box,draft.edges)
        repeat(15){frame(true,y=.49f)}
        assertTrue(draft.edges[0].a.z>north.z+.20f)
        frame(false)
        assertTrue(draft.canUndo)
    }

    @Test fun verticalPinchDragReleasesMeasuredWallAndKeepsMapSnapping(){
        draft.observeWalls(box)
        frame(false)
        assertTrue(frame(true))
        // Three centimetres is enough to leave the wall directly.
        repeat(6){frame(true,handY=1.28f)}
        assertTrue(draft.edges.first().a.z < -1.54f)
        repeat(8){frame(true,handY=1.16f)}
        assertTrue(draft.edges.first().a.z > -1.37f)
        frame(false)
        draft.undo()
        assertEquals(box,draft.edges)
        // On the miniature map a 5 cm correction must still snap.
        assertTrue(draft.beginEdit(0,false,north))
        assertTrue(draft.moveEdit(Footprint(0f,-.05f),.01f))
        draft.end()
        assertEquals(box,draft.edges)
    }

    @Test fun tinyGazeMissAtContactKeepsLitStrandButCannotSelectThroughPanel(){
        frame(false,y=1.07f)
        assertTrue(frame(true,y=1.22f))
        frame(false)
        frame(false,y=1.07f)
        repeat(7){frame(false,y=1.22f)}
        assertNull(gaze.pick)
        assertFalse(frame(true,y=1.22f))
        frame(false,y=1.07f)
        assertFalse(frame(true,y=1.22f,blocked=true))
        assertNull(gaze.pick)
    }

    @Test fun blinkingCannotRestartOrFreezeAnOngoingHandStroke(){
        frame(false)
        assertTrue(frame(true))
        repeat(8){
            frame(true,target=if(it%2==0)north else corners[0],
                position=hand+Footprint(0f,it*.018f),switched=true)
        }
        assertTrue(draft.edges.first().a.z > -1.34f)
        assertEquals(0,gaze.pick!!.index)
        frame(false)
        assertTrue(draft.canUndo)
    }

    @Test fun intermittentFingerOcclusionDoesNotTurnEveryMeasurementIntoANewOrigin(){
        frame(false)
        frame(true)
        repeat(8){
            frame(true,position=null)
            frame(true,position=hand+Footprint(0f,it*.018f))
        }
        assertTrue(draft.edges.first().a.z > -1.34f)
        frame(true,position=null)
        val prior=draft.edges
        frame(true,position=hand+Footprint(0f,-.24f))
        assertEquals(prior,draft.edges)
    }

    @Test fun handMovementCanTakeOverFromGazeWithoutResettingTheRope(){
        frame(false)
        frame(true)
        repeat(15){frame(true,y=.49f)}
        val moved=draft.edges.first().a.z
        assertTrue(moved>north.z+.20f)
        frame(true,y=.49f,handY=1.29f)
        assertEquals(moved,draft.edges.first().a.z,.001f)
        repeat(8){frame(true,y=.49f,handY=1.40f)}
        assertTrue(draft.edges.first().a.z < moved-.13f)
    }
}
