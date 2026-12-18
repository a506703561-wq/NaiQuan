package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class RoomFloorTest {
    private val head=V(0f,1.57f,0f)
    private val at=Footprint(0f,0f)
    private fun quad(w:Float,h:Float=w)=floatArrayOf(-w,-h,w,-h,w,h,-w,h)
    private val square=intArrayOf(0,1,2,0,2,3)
    private fun floor(kind:String="FLOOR",y:Float=0f,r:Float=2f,z:Float=0f,
                      hole:Float=0f,open:Boolean=false):RoomPlane {
        val p=V(0f,y,z)
        val indices=if(hole==0f)square else buildList<Int>{
            for(i in (if(open)1 else 0)..3){
                val j=(i+1)%4
                addAll(listOf(i,j,j+4,i,j+4,i+4))
            }
        }.toIntArray()
        return RoomPlane(UUID.randomUUID(),kind,"HORIZONTAL_UPWARD",p,V.UP,V.RIGHT,
            V(0f,0f,-1f),2*r,2*r,p,if(hole>0f)quad(r)+quad(hole) else quad(r),indices)
    }
    private fun side(kind:String,z:Float,w:Float,h:Float):RoomPlane{
        val p=V(0f,h*.5f,z)
        return RoomPlane(UUID.randomUUID(),kind,"VERTICAL",p,V(0f,0f,1f),V.RIGHT,
            V.UP,w,h,p,quad(w*.5f,h*.5f),square)
    }
    private fun scan(vararg planes:RoomPlane)=roomFloor(planes.toList(),head,1.57f)?.plane
    private fun ring(f:RoomPlane,vararg stuff:RoomPlane)=roomBoundary(listOf(f)+stuff,at,f,0f)

    @Test fun realFloorBeatsACloserObjectAndFloorFragments(){
        val support=floor()
        val mat=floor("UNKNOWN",.12f,.8f)
        val tile=floor("FLOOR",.08f,.11f)
        val table=floor("TABLE",.57f,.68f)
        assertSame(support,scan(table,mat,support,tile))
        assertSame(support,scan(support,tile,mat,table))
        assertNull(scan(tile,table))
    }
    @Test fun unlabelledFallbackNeedsSizeAndExpectedHeight(){
        val wide=floor("UNKNOWN",.04f)
        assertSame(wide,scan(wide))
        assertNull(scan(floor("UNKNOWN",.65f),floor("UNKNOWN",.08f,.23f)))
    }
    @Test fun closedSmallOcclusionDoesNotSplitReliableFloor(){
        val f=floor(hole=.12f)
        assertSame(f,scan(f))
        assertEquals(4,f.outline.size)
        assertTrue(ring(f).clearance>1.7f)
        assertNull(scan(floor("UNKNOWN",hole=.08f)))
    }
    @Test fun genuineHolesAndOpenBordersAreNotPatched(){
        val large=floor(hole=.52f)
        val notch=floor(hole=.12f,open=true)
        assertNull(scan(large))
        assertNull(scan(notch))
        assertNull(scan(floor("UNKNOWN",.1f),large))
        assertNull(scan(notch,floor("UNKNOWN",.12f)))
        assertEquals(8,large.outline.size)
        assertTrue(notch.outline.size>4)
        val nearHole=floor(hole=.51f,z=-1.03f)
        assertSame(nearHole,scan(nearHole))
        assertEquals(.52f,ring(nearHole).clearance,.01f)
    }
    @Test fun looseFloorClutterAndSliversDoNotCreateNewBoundaries(){
        val f=floor()
        val wall=side("WALL",-2f,4f,2.6f)
        val clean=ring(f,wall)
        val clutter=ring(f,wall,floor("UNKNOWN",.18f,.47f),floor("UNKNOWN",.48f,.08f),
            side("WALL",-.32f,.14f,.22f),side("UNKNOWN",-.33f,.26f,.13f))
        assertTrue(clean.known>0)
        assertEquals(clean.borders,clutter.borders)
        assertTrue(clutter.items.isEmpty())
        assertEquals(clean.clearance,clutter.clearance,.001f)
    }
    @Test fun tallObjectsAndFurnitureOnlyReduceRoomScale(){
        val f=floor()
        val wall=side("WALL",-2f,4f,2.6f)
        val clean=ring(f,wall)
        for(item in listOf(floor("SOFA",.36f,.39f,-.85f),side("UNKNOWN",-.62f,.39f,1.28f))){
            val r=ring(f,wall,item)
            assertTrue(r.clearance<clean.clearance)
            assertEquals(clean.borders,r.borders)
            assertTrue(r.items.isNotEmpty())
        }
    }
    @Test fun explicitDoorKeepsItsSpanAndSmallWallPanelsDoNotReplaceIt(){
        val f=floor()
        val r=ring(f,side("DOOR",-1.77f,.82f,2f),side("WALL",-.54f,.11f,1.38f))
        assertEquals(0,r.known)
        assertTrue(r.openings>0)
    }
}
