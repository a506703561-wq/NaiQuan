package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import org.junit.Assert.*
import org.junit.Test

class ControllerFenceTest {
    // Off-centre, elevated room: headset and controller rays do not share an origin.
    private val center=Footprint(.6f,.4f)
    private val north=Footprint(0f,-1.5f)
    private val vertices=listOf(Footprint(-1f,-1.1f),Footprint(2.2f,-1.1f),
        Footprint(2.2f,1.9f),Footprint(-1f,1.9f))
    private val edges=vertices.mapIndexed{i,p->BoundaryEdge(p,vertices[(i+1)%4],
        if(i==1)LineType.GAP else LineType.WALL)}
    private val draft=WalkDraft{}.also{it.update(center,north,edges,0f,true)}
    private val fence=draft.gaze
    private val floor=.23f
    private val hand=V(.82f,floor+1.21f,.06f)
    private val target=V(.82f,floor+.78f,-1.1f)
    private fun aim(at:V=target)=ControllerRay(hand,(at-hand).normalize(),true,true)
    private fun step(ray:ControllerRay?,side:Int=1,limit:Float=Float.POSITIVE_INFINITY)=
        fence.controller(side,ray,ray?.down==true,floor,.02f,limit)

    @Test fun bothTriggersCanGrabTheRenderedRailAndCommitOneUndoableEdit(){
        draft.observeWalls(edges)
        for(side in listOf(-1,1)){
            val start=aim()
            val hover=step(start.copy(pressed=false,down=false),side)!!
            assertEquals(0,hover.index)
            assertEquals(target.x,hover.point.x,.001f)
            assertEquals(target.y,hover.height,.001f)
            assertFalse(draft.busy)
            assertEquals(hover,step(start,side))
            assertEquals(side,fence.controllerSide)
            val drag=start.copy(origin=hand+V(0f,0f,.17f),down=false)
            repeat(7){step(drag,side)}
            assertTrue(draft.edges.first().a.z>-.97f)
            assertEquals(draft.edges.first().a.z,fence.pick!!.point.z,.001f)
            step(drag.copy(pressed=false),side)
            assertFalse(fence.dragging || draft.busy)
            assertTrue(draft.canUndo)
            val moved=draft.edges
            draft.update(center,north,edges,5f,true)
            assertEquals(moved,draft.edges)
            draft.undo()
            assertEquals(edges,draft.edges)
            assertFalse(draft.canUndo)
        }
    }

    @Test fun wristOnlySweepStillDragsWhenTheRayCrossesAButtonAndNeverSwitchesOwner(){
        step(aim())
        val rotated=aim(target+V(0f,.17f,0f)).copy(down=false)
        repeat(6){step(rotated,limit=.24f)}
        assertTrue(draft.edges.first().a.z< -1.25f)
        val moved=draft.edges
        assertNull(step(aim(),side=-1))
        assertFalse(fence.update(center,floor+1.6f,north,-.82f,floor,center,1,true,.02f))
        assertEquals(moved,draft.edges)
        assertEquals(1,fence.controllerSide)
        assertFalse(draft.begin(.5f,.5f))
        step(null)
        assertFalse(draft.busy)
        assertTrue(draft.canUndo)
        step(rotated)
        assertFalse(draft.busy)
    }

    @Test fun blockedPressCannotSlideOffTheMapToGrabAHandle(){
        val distance=V.distance(hand,target)
        assertNull(step(aim(),limit=distance-.025f))
        assertNotNull(step(aim().copy(down=false)))
        assertFalse(draft.busy)
        assertTrue(draft.beginEdit(0,false,edges[0].center))
        assertNull(step(aim()))
        assertEquals(0,fence.controllerSide)
        draft.end()
        assertNotNull(step(aim(),limit=distance+.025f))
        assertTrue(fence.dragging)
        fence.reset()
        assertFalse(draft.busy || draft.canUndo)
    }

    @Test fun gazePinchAlsoSelectsTheNearestSurfaceAndCannotReuseAnOccludedHighlight(){
        fun gaze(down:Boolean,limit:Float)=fence.update(center,floor+1.6f,north,-.82f,floor,
            Footprint(hand.x,hand.z),-1,down,.02f,handY=hand.y,panelDistance=limit)
        gaze(false,2f)
        assertNotNull(fence.pick)
        assertFalse(gaze(true,1.6f))
        assertNull(fence.pick)
        assertFalse(gaze(true,2f))
        gaze(false,2f)
        assertTrue(gaze(true,2f))
        assertNull(step(aim(),side=-1))
        assertEquals(-1,fence.activeSide)
        assertEquals(0,fence.controllerSide)
        assertTrue(gaze(false,1f))
        assertFalse(draft.busy)
    }

    @Test fun cornerAndDashedSegmentsUseTheirModelCoordinates(){
        val corner=aim(V(-.96f,floor+.93f,-1.1f))
        assertTrue(step(corner)!!.corner)
        repeat(6){step(corner.copy(origin=hand+V(.13f,0f,.09f),down=false))}
        val point=draft.edges.first().a
        assertTrue(point.x>-.90f && point.z> -1.04f)
        assertEquals(point,draft.edges.last().b)
        draft.end()
        draft.undo()
        val side=aim(V(2.2f,floor+1.07f,.45f))
        val picked=step(side)!!
        assertFalse(picked.corner)
        assertEquals(1,picked.index)
        repeat(6){step(side.copy(origin=hand+V(0f,.13f,0f),down=false))}
        assertTrue(draft.edges[1].a.x>2.30f)
        assertTrue(RingEdit.contains(draft.edges,center))
    }

    @Test fun grazingPaddedPostWorksEvenWhenTheRayMissesBothEdgeCenterlines(){
        val origin=V(-1.12f,floor+1f,.10f)
        val direction=V(0f,0f,-1f)
        assertNull(fence.aim(origin,direction,floor,.7f))
        val hit=fence.aim(origin,direction,floor,1.4f)!!
        assertTrue(hit.corner)
        assertEquals(vertices[0],hit.point)
        assertEquals(origin.y,hit.height,.001f)
    }
}
