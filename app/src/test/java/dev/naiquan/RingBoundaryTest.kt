package dev.naiquan

import org.junit.Test
import org.junit.Assert.*
import kotlin.math.abs

class RingBoundaryTest {
    private val o=Footprint(0f,0f)
    private val front=Footprint(0f,-1f)
    private fun edge(x:Float,z:Float,u:Float,v:Float,kind:LineType=LineType.WALL,h:Float=5f)=
        BoundaryEdge(Footprint(x,z),Footprint(u,v),kind,h)
    private val walls=listOf(edge(-3f,-4f,3f,-4f),edge(3f,-4f,3f,4f),edge(3f,4f,-3f,4f),edge(-3f,4f,-3f,-4f))
    private fun plan(layout:List<BoundaryEdge> = walls,items:List<BoundaryEdge> = emptyList()) =
        ArenaBoundary.create(o,layout,items,FloatArray(72){5f})
    @Test fun longRoomKeepsLength(){
        val r=plan()
        assertEquals(4,r.known)
        assertEquals(0,r.gaps)
        val arc=r.launch(front,front,.35f,.4f)
        assertEquals(-3.65f,arc.contact.z,.005f)
        assertEquals(-4f,arc.point.z,.005f)
        assertEquals(arc.contact,arc.path(arc.at,front))
        assertEquals(front,arc.path(1f,front))
    }
    @Test fun angledRailReflectsOnLocalNormal(){
        val diagonal=edge(-3f,-2f,3f,-4f)
        val r=plan(listOf(diagonal)+walls.drop(1))
        val impact=r.launch(front,front,.32f,.35f)
        assertEquals(.32f,diagonal.distance(impact.contact),.002f)
        assertTrue(abs(impact.kick.x)>.03f)
        assertTrue(impact.kick.z>impact.contact.z)
    }
    @Test fun doorwayIsNotAnUnscannedWall(){
        val r=plan(listOf(edge(-3f,-4f,-.55f,-4f),edge(-.55f,-4f,.55f,-4f,LineType.OPENING),edge(.55f,-4f,3f,-4f))+walls.drop(1))
        assertTrue(r.openings>0)
        val contact=r.launch(front,front,.41f,.5f)
        assertEquals(LineType.OPENING,r.borders[contact.rail].type)
        val incomplete=plan(walls.drop(1))
        assertTrue(incomplete.gaps>0)
        val inferred=incomplete.launch(front,front,.41f,.5f)
        assertEquals(LineType.GAP,incomplete.borders[inferred.rail].type)
    }
    @Test fun furnitureAffectsRoomScaleButDoesNotShortenTheRing(){
        val r=plan(items=listOf(edge(-1f,-2.46f,1f,-2.46f,LineType.OBJECT,.69f)))
        val low=r.launch(front,front,.39f,.17f)
        val high=r.launch(front,front,.39f,1.39f)
        assertEquals(plan().borders,r.borders)
        assertEquals(low.contact,high.contact)
        assertEquals(-4f,low.point.z,.005f)
        assertEquals(front*3f,r.limit(front,front*3f,.39f))
        assertTrue(r.clearance<plan().clearance)
        val retreat=front*1.95f
        assertEquals(retreat,r.opponent(o,retreat,.39f,.58f))
    }
    @Test fun missingHeightDoesNotInventFurnitureBounce(){
        val r=plan(items=listOf(edge(-1f,-2f,1f,-2f,LineType.UNCERTAIN,.68f)))
        val arc=r.launch(front,front,.32f,.14f)
        assertEquals(0,r.gaps)
        assertEquals(LineType.WALL,r.borders[arc.rail].type)
        assertEquals(plan().borders,r.borders)
        assertTrue(r.clearance<plan().clearance)
    }
    @Test fun missingFloorUsesVirtualRopesAndCloseObjectsDoNotBlockPlay(){
        val noFloor=ArenaBoundary.create(o,emptyList(),emptyList(),null)
        assertEquals(1.15f,noFloor.clearance,.001f)
        assertTrue(noFloor.borders.all{it.type==LineType.GAP})
        assertTrue(noFloor.launch(front,front,.44f,.46f).contact.z< -1.3f)
        val furnished=plan(items=listOf(edge(.5f,0f,1f,.5f,LineType.OBJECT,.6f)))
        assertTrue(furnished.clearance<.5f)
        assertEquals(front,furnished.opponent(o,front,.39f,.58f))
    }
    @Test fun explicitApertureWinsWithinWallToleranceInAnyOrder(){
        val door=edge(-.59f,-4.03f,.59f,-4.03f,LineType.OPENING)
        for(layout in listOf(walls+door,listOf(door)+walls)){
            val r=plan(layout)
            val arc=r.launch(front,front,.29f,.23f)
            assertEquals(LineType.OPENING,r.borders[arc.rail].type)
        }
    }
    @Test fun diagonalCornerHasExactlyOneLandingAndOneContinuousBounce(){
        val r=plan()
        val start=front
        val arc=r.launch(start,Footprint(1f,-1f),.35f,1.24f)
        assertEquals(2.65f,arc.contact.x,.002f)
        assertEquals(-3.65f,arc.contact.z,.002f)
        assertEquals(0f,arc.rise(0f),.001f)
        assertEquals(0f,arc.rise(1f),.001f)
        assertEquals(arc.rise(arc.at-.0001f),arc.rise(arc.at+.0001f),.001f)
    }
}
