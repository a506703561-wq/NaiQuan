package dev.naiquan

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class RingPlacementTest {
    private val origin=Footprint(0f,0f)
    private val forward=Footprint(0f,-1f)

    private fun bellyDegrees(eyes:Float,form:Int,size:Float,depth:Float):Double {
        val foot=RingReach.standingBase(eyes,0f,form,size,depth)
        val belly=FrogProfiles.socket(form,Part.BELLY)
        val down=eyes-foot-belly[1]*size
        val ahead=depth-belly[2]*size-.046f
        return Math.toDegrees(atan2(down,ahead).toDouble())
    }

    @Test fun neutralBellyFitsBelowALevelGaze(){
        // Centres for a 1.55 m viewpoint, from shortest to longest calibration.
        for((reach,angle) in listOf(.35f to 20.0,.58f to 20.0,.85f to 18.0)){
            val size=RingReach.scale(1.55f,reach,1)
            val depth=RingReach.neutral(reach,1,size)
            assertEquals(angle,bellyDegrees(1.55f,1,size,depth),.12)
            if(reach==.58f){
                val oldDepth=reach+.358f*(1.55f/1.4f)-.035f
                assertTrue(depth-oldDepth in .20f.. .30f)
                assertEquals(1.153f,depth,.002f)
            }
        }
    }

    @Test fun forwardStepAndIdlePunchStayInTheSameViewAndReachEnvelope(){
        val footing=RingFooting()
        for(form in 1..12)for(eyes in listOf(1.05f,1.55f,1.93f))for(reach in listOf(.35f,.58f,.85f)){
            val size=RingReach.scale(eyes,reach,form)
            val home=RingReach.neutral(reach,form,size)
            val visible=home-RingReach.close(form,size)
            val nearest=RingReach.nearest(form,size)
            val maximum=RingReach.limit(visible,form,size)
            for(at in listOf(.20f,home,home+.4f)){
                val depth=footing.reachable(origin,forward*at,forward,visible,
                    RingReach.skin(form)*size,0f,nearest,maximum).length()
                val offset=RingReach.offset(depth,reach,form,size)
                assertTrue(depth-RingReach.skin(form)*size>=.649f)
                assertTrue(bellyDegrees(eyes,form,size,depth)<=20.1)
                for(mark in Part.entries){
                    val skin=depth-FrogProfiles.socket(form,mark)[2]*size
                    assertTrue("unreachable $form $mark",skin-offset<=reach+.151f)
                }
            }
            val dash=visible+RingReach.skin(form)*size+.26f
            val gap=dash-RingReach.skin(form)*size-RingReach.offset(dash,reach,form,size)-reach
            assertEquals(.26f,gap,.0001f)
        }
    }

    @Test fun shallowRingReturnsTheSmallerRadiusToViewingDistance(){
        val wall=BoundaryEdge(Footprint(-2f,-1.14f),Footprint(2f,-1.14f),LineType.WALL)
        val room=ArenaBoundary.create(origin,listOf(wall),emptyList(),FloatArray(72){3f})
        val size=RingReach.scale(1.55f,.58f,1)
        val radius=FrogProfiles.envelope(1)[0]*.89f
        val wanted=forward*RingReach.neutral(.58f,1,size)
        val first=room.opponent(origin,wanted,radius*size,.58f)
        val smaller=RingReach.fit(first.length(),1,size,radius)
        val actual=room.opponent(origin,wanted,radius*smaller,.58f)
        val fitted=RingReach.fit(actual.length(),1,smaller)
        assertTrue(fitted<size)
        assertTrue(actual.length()>first.length())
        assertTrue(wall.distance(actual)>=radius*fitted-.001f)
        assertTrue(bellyDegrees(1.55f,1,fitted,actual.length())<=20.1)
        assertTrue(RingReach.offset(actual.length(),.58f,1,fitted)<RingReach.EXTRA)
    }

    @Test fun headMotionInsideTheStanceDoesNotCarryTheFighter(){
        val footing=RingFooting()
        footing.settle(origin,forward,.01f,false)
        val lean=Footprint(.18f,-.10f)
        repeat(90){assertEquals(origin,footing.settle(lean,forward,.011f,false))}
        val catchup=footing.settle(lean,forward,.011f,true)
        assertTrue(catchup.x>0f && catchup.x<lean.x)
        assertTrue(catchup.z<0f && catchup.z>lean.z)
        footing.reset()
        assertEquals(lean,footing.settle(lean,forward,.011f,false))
    }

    @Test fun combinedSidestepAndRetreatStaysInPursuitRange(){
        val footing=RingFooting()
        for(reach in listOf(.35f,.58f,.85f))for(skin in listOf(.243f,.43f,.66f)){
            val desired=Footprint(.49f,-reach-skin-.58f)
            val actual=footing.reachable(origin,desired,forward,reach,skin,.35f,reach+skin+.20f)
            assertTrue(actual.length()-reach-skin in .19f.. .42f)
            assertEquals(0f,actual.cross(desired),.0001f)
        }
    }

    @Test fun allAirborneTargetsClearTheLowerRibbon(){
        val c=cos(AirBarrage.PITCH)
        val s=sin(AirBarrage.PITCH)
        for(scale in listOf(.68f,1f,1.27f))for(form in 1..12){
            val d=AirBarrage.offset(scale)
            assertEquals(45.0,Math.toDegrees(atan2(d,d).toDouble()),.001)
            val pivot=if(form==4).689f else 1.04f
            for(part in Part.entries){
                val point=FrogProfiles.socket(form,part)
                val y=(point[1]-pivot)*scale
                val z=point[2]*scale
                val height=d+y*c-z*s
                val range=hypot(point[0]*scale,d-y*s-z*c)
                val angle=atan2(height,range)
                val depth=hypot(height,range)-scale*AirBarrage.clearance(part)
                val half=atan2(.155f*scale,depth)
                assertTrue("form $form $part",Math.toDegrees((angle-half).toDouble())>22.0)
                assertTrue("form $form $part",Math.toDegrees((angle+half).toDouble())<68.0)
            }
        }
    }

    @Test fun noPositionJumpFromTheLastRingToTheFinalPunch(){
        assertEquals(0f,AirBarrage.rise(0f),0f)
        assertEquals(AirBarrage.rise(1f),AirBarrage.descent(0f),0f)
        for(i in 1..100){
            assertTrue(AirBarrage.rise(i*.01f)>=AirBarrage.rise((i-1)*.01f))
            assertTrue(AirBarrage.descent(i*.01f)<=AirBarrage.descent((i-1)*.01f))
        }
        // Earliest charged release plus the hit-stop precedes rope travel.
        assertEquals(0f,AirBarrage.descent(.30f+.30f),0f)
    }
}
