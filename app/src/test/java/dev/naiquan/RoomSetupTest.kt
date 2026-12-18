package dev.naiquan

import org.junit.Assert.*
import org.junit.Test

class RoomSetupTest {
    private val here=Footprint(0f,0f)
    private val wall=BoundaryEdge(Footprint(-3f,-.29f),Footprint(3f,-.29f),LineType.WALL)
    private fun ring(walls:List<BoundaryEdge> = emptyList(),items:List<BoundaryEdge> = emptyList())=
        ArenaBoundary.create(here,walls,items,null)

    @Test fun firstScanSkipsBodyMeasurementsEvenInTightCorners(){
        val session=RoomSetup()
        val tight=ring(listOf(wall))
        assertEquals(.29f,tight.clearance,.002f)
        assertEquals(Page.SCAN,session.route(Page.READY))
        assertEquals(Page.READY,session.confirm())
        assertTrue(session.accepted)
        assertEquals(Page.CALIBRATE,session.route(Page.CALIBRATE))
        assertEquals(Page.HOME,session.route(Page.HOME))
    }

    @Test fun walkingAndReanchoringKeepTheSameSession(){
        val session=RoomSetup()
        assertEquals(Page.SCAN,session.route(Page.HOME,true))
        assertEquals(Page.HOME,session.confirm())
        var layout=ring()
        for(distance in listOf(.42f,.68f,1.2f,2.5f,5f)){
            val point=Footprint(distance,0f)
            if(layout.needsAnchor(point))layout=ArenaBoundary.create(point,emptyList(),emptyList(),null)
            assertTrue((layout.origin-point).length()<=.62f)
            assertTrue(session.accepted)
            assertEquals(Page.READY,session.route(Page.READY))
            assertEquals(Page.WAKE,session.route(Page.WAKE))
            assertEquals(Page.HOME,session.route(Page.HOME))
        }
    }

    @Test fun explicitRescanAndTrackingSessionRestartRemainAvailable(){
        val session=RoomSetup()
        assertEquals(Page.SCAN,session.route(Page.WAKE))
        assertEquals(Page.WAKE,session.confirm())
        assertEquals(Page.SCAN,session.route(Page.HOME,forceScan=true))
        assertFalse(session.accepted)
        assertEquals(Page.HOME,session.confirm())
        session.invalidate()
        assertEquals(Page.SCAN,session.route(Page.READY))
        assertEquals(Page.READY,session.confirm())
    }

    @Test fun closeFurnitureDoesNotChangeOpponentPlacementOrRoomConfirmation(){
        val chair=wall.copy(type=LineType.OBJECT)
        val layout=ring(items=listOf(chair))
        assertEquals(ring().borders,layout.borders)
        assertTrue(layout.clearance<.3f)
        val wanted=Footprint(0f,-.95f)
        assertEquals(wanted,layout.opponent(here,wanted,.36f,.58f))
        val session=RoomSetup()
        assertEquals(Page.SCAN,session.route(Page.READY))
        assertEquals(Page.READY,session.confirm())
        assertTrue(session.accepted)
    }

    @Test fun inferredRopesFollowWalkingButMeasuredWallsStayPut(){
        val layout=ring()
        assertFalse(layout.needsAnchor(Footprint(.16f,0f)))
        assertTrue(layout.needsAnchor(Footprint(.9f,0f)))
        assertTrue(layout.needsAnchor(Footprint(5f,0f)))
        val walls=listOf(wall,wall.copy(a=Footprint(-3f,4f),b=Footprint(3f,4f)),
            wall.copy(a=Footprint(-3f,4f),b=wall.a),wall.copy(a=Footprint(3f,4f),b=wall.b))
        val full=ArenaBoundary.create(here,walls,emptyList(),FloatArray(72){6f})
        assertEquals(0,full.gaps)
        assertFalse(full.needsAnchor(Footprint(0f,3.1f)))
        assertEquals(-.29f,full.launch(Footprint(0f,1f),Footprint(0f,-1f),.3f,.8f).point.z,.001f)
    }

    @Test fun opponentCannotBeForcedInsideHeadByCloseWall(){
        val layout=ring(listOf(wall))
        for(reach in listOf(.35f,.58f,.85f)){
            val point=layout.opponent(here,Footprint(0f,-.9f),.39f,reach)
            assertTrue(point.length()>=.589f)
            assertTrue(point.z>=-.001f)
        }
        val front=Footprint(0f,-.9f)
        assertEquals(front,ring().opponent(here,front,.35f,.58f))
    }
}
