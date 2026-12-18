package dev.naiquan

import kotlin.math.abs
import kotlin.math.ceil
import org.junit.Assert.*
import org.junit.Test

class WalkOutlineTest {
    private val o=Footprint(0f,0f)
    private val base=ArenaBoundary.create(o,emptyList(),emptyList(),null).borders
    private fun path(vararg stops:Footprint):List<Footprint> = buildList{
        add(stops.first())
        for(i in 1 until stops.size){
            val a=stops[i-1]
            val v=stops[i]-a
            val count=ceil(v.length()/.15f).toInt()
            for(j in 1..count)add(a+v*(j.toFloat()/count))
        }
    }
    private fun inside(edges:List<BoundaryEdge>,p:Footprint):Boolean{
        val hits=edges.count{e->
            (e.a.z>p.z)!=(e.b.z>p.z) && e.a.x+(p.z-e.a.z)*e.vector.x/e.vector.z>p.x
        }
        return hits%2==1
    }
    private fun checked(trail:List<Footprint>,walls:List<BoundaryEdge> = emptyList(),
                        initial:List<BoundaryEdge> = base):List<BoundaryEdge>{
        val edges=WalkOutline.build(trail,walls,initial)
        assertTrue("edge count ${edges.size}",edges.size in 3..32)
        for(i in edges.indices){
            val e=edges[i]
            assertTrue(e.length.isFinite() && e.length>.01f)
            assertEquals(e.b,edges[(i+1)%edges.size].a)
            for(j in i+2 until edges.size){
                if(i==0 && j==edges.lastIndex)continue
                val other=edges[j]
                assertFalse("edges $i and $j cross",other.ray(e.a,e.tangent)<=e.length)
            }
        }
        for(p in trail)assertTrue("walk lost $p",inside(edges,p))
        return edges
    }

    @Test fun initialStepsKeepTheSurveyAndNoScanCanStillMakeARing(){
        assertEquals(base,checked(path(o,Footprint(.19f,-.18f))))
        assertEquals(base,WalkOutline.build(emptyList(),emptyList(),base))
        val ring=checked(listOf(o,o,o),initial=emptyList())
        assertTrue(ring.all{it.type==LineType.GAP})
        assertTrue(ring.minOf{it.distance(o)}>1.55f)
    }

    @Test fun turningAndReturningDoesNotCutOffEarlierArmsOrFillTheElbow(){
        val corner=Footprint(6f,0f)
        val end=Footprint(6f,6f)
        val walk=path(o,corner,end,corner,o,Footprint(-3f,0f))
        val edges=checked(walk)
        assertTrue(inside(edges,end))
        assertFalse(inside(edges,Footprint(2.5f,3.1f)))
        val ring=ArenaBoundary.custom(o,edges,emptyList())
        assertEquals(edges,ring.borders)
        // A radial reconstruction from o would miss the upper arm.
        val arc=ring.launch(end,Footprint(0f,1f),.3f,.5f)
        assertTrue(arc.rail in edges.indices)
        assertTrue(arc.point.z>6.8f)
    }

    @Test fun shortVirtualNotchIsBridgedWithoutErasingMeasuredDividers(){
        val p=listOf(Footprint(-2f,-2f),Footprint(-.8f,-2f),Footprint(0f,-.6f),
            Footprint(.8f,-2f),Footprint(2f,-2f),Footprint(2f,2f),Footprint(-2f,2f))
        val gap=p.mapIndexed{i,a->BoundaryEdge(a,p[(i+1)%p.size],
            if(i==1 || i==2)LineType.GAP else LineType.WALL)}
        val result=checked(listOf(o),gap.filter{it.type==LineType.WALL},gap)
        assertTrue(inside(result,Footprint(0f,-1.6f)))
        assertTrue(result.any{it.type==LineType.GAP && it.distance(Footprint(0f,-2f))<.01f})
        val fixed=gap.map{it.copy(type=LineType.WALL)}
        assertFalse(inside(checked(listOf(o),fixed,fixed),Footprint(0f,-1.6f)))
    }

    @Test fun longWalkDoesNotBecomeALargeCircle(){
        val edges=checked(path(o,Footprint(35f,0f),Footprint(8f,0f)))
        assertTrue(edges.all{abs(it.a.z)<2.25f})
        assertFalse(inside(edges,Footprint(18f,4f)))
    }

    @Test fun keepSolidWallAndMarkAReportedDoorOverItsMiddle(){
        val wall=BoundaryEdge(Footprint(.72f,-7f),Footprint(.72f,7f),LineType.WALL)
        val door=BoundaryEdge(Footprint(.72f,.5f),Footprint(.72f,-.5f),LineType.OPENING)
        val trail=path(o,Footprint(0f,-4f),Footprint(0f,4f))
        for(walls in listOf(listOf(wall,door),listOf(door,wall))){
            val edges=checked(trail,walls)
            assertTrue(edges.any{it.type==LineType.WALL})
            assertTrue(edges.any{it.type==LineType.OPENING && it.distance(door.center)<.06f})
            assertFalse(inside(edges,Footprint(1.05f,1.9f)))
            assertTrue(edges.maxOf{it.a.x}<.88f)
        }
    }

    @Test fun diagonalRoomKeepsItsActualBearing(){
        val wall=BoundaryEdge(Footprint(-5f,3.8f),Footprint(5f,-6.2f),LineType.WALL)
        val edges=checked(path(o,Footprint(-3f,3f),Footprint(3f,-3f)),listOf(wall))
        assertTrue(edges.any{it.type==LineType.WALL && abs(it.tangent.cross(wall.tangent))<.012f})
        assertFalse(inside(edges,Footprint(-1f,-1f)))
    }

    @Test fun customKeepsOrderedCornersAndUsesTheClosestObjectForScaleOnly(){
        val obstacle=BoundaryEdge(Footprint(.49f,-1f),Footprint(.49f,1f),LineType.OBJECT)
        val room=ArenaBoundary.custom(o,base,listOf(obstacle))
        assertEquals(.405f,room.clearance,.001f)
        assertEquals(base,room.borders)
        assertEquals(listOf(obstacle),room.items)
        assertEquals(base.minOf{it.distance(o)},ArenaBoundary.custom(o,base,emptyList()).clearance,.001f)
    }
}
