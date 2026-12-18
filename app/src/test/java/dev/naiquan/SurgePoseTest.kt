package dev.naiquan

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class SurgePoseTest {
    private fun frame(kind:TrailBoss,t:Float):FrogActing {
        val s=BossSurge(kind)
        s.step(t,Controls())
        val a=FrogActing()
        a.cast.sample(a,s)
        return a
    }

    @Test fun theAltarRisesBeforeTheSealAndTheLowerArmsRemainOutstretched() {
        val ready=frame(TrailBoss.RIFT,RiftTiming.ALTAR_READY)
        assertTrue(ready.cast.right.wrist.x-ready.cast.left.wrist.x>1.38f)
        assertTrue(ready.cast.right.wrist.y>1.13f)
        val s=BossSurge(TrailBoss.RIFT)
        s.step(RiftTiming.SEAL_READY,Controls())
        assertTrue(s.releaseAge<0f && s.resolved==0)
        while(!s.settling) {
            for(side in listOf(-1f,1f)) {
                val lower=SurgePose.lowerWrist(s,side)
                assertTrue(side*lower.x>.84f && lower.y in .55f.. .70f)
                assertTrue((lower-V(.33f*side,.711f,.037f)).length()<.68f)
            }
            s.step(1f/30f,Controls(duck=s.side==0,lean=s.side!=0,leanSide=s.side))
        }
        assertEquals(10,s.successes)
    }

    @Test fun fingertipsTouchBelowTheEyesThroughoutTheBarrageRegardlessOfDodgeSide() {
        // The innermost fingertip on frog/trail/rift.glb in the closed
        // pose, mirrored across the palms and rotated as in FrogRig.
        fun tip(h:SurgePose.Hand):V {
            val q=Quat(0f,sin(h.yaw/2),0f,cos(h.yaw/2)) *
                Quat(sin(h.pitch/2),0f,0f,cos(h.pitch/2)) *
                Quat(0f,0f,sin(h.bank/2),cos(h.bank/2))
            return h.wrist+q.rotateVector(V(-.02252312f*h.side,.15575464f,.02068618f))
        }
        val s=BossSurge(TrailBoss.RIFT)
        val a=FrogActing()
        s.step(RiftTiming.SEAL_READY,Controls())
        while(!s.settling) {
            a.cast.sample(a,s)
            val l=tip(a.cast.left)
            val r=tip(a.cast.right)
            assertTrue("gap at ${s.age}", r.x>l.x && (r-l).length()<.002f)
            assertTrue(r.y>a.cast.right.wrist.y+.12f && r.y<1.17f)
            assertTrue(a.cast.right.elbow.x>.32f && a.cast.left.elbow.x<-.32f)
            assertTrue(a.pitch in .15f.. .22f && a.focus>.94f)
            assertTrue(abs(a.z)<.02f && abs(a.lift)<.035f && abs(a.press)<.02f)
            s.step(1f/30f,Controls())
        }
        assertEquals(10,s.misses)
    }

    @Test fun sideChantPrayingSealCrossedWristsAndOneFlickPrecedeTheFirstBlast() {
        val k=TrailBoss.ORBIT
        val start=frame(k,.84f)
        val open=frame(k,3.61f)
        val gather=frame(k,6f)
        val seal=frame(k,8.3f)
        val pinch=frame(k,11.12f)
        val cast=frame(k,OrbitTiming.FIRE+.077f)
        assertTrue(start.yaw>.42f && start.cast.left.wrist.y>1.2f)
        assertTrue(open.cast.right.wrist.x-open.cast.left.wrist.x>1.35f)
        assertTrue(gather.cast.right.wrist.x-gather.cast.left.wrist.x in .18f.. .23f)
        assertTrue(seal.cast.left.wrist.y<.80f && seal.cast.left.pitch>2.6f && seal.pitch>.25f)
        assertEquals(5,OrbitTiming.hand(11.12f))
        assertEquals(6,OrbitTiming.hand(OrbitTiming.FIRE))
        assertTrue(gather.lift>.12f && cast.lift>.12f)
        assertTrue(cast.cast.left.wrist.z>pinch.cast.left.wrist.z+.10f)
        assertTrue(cast.cast.right.wrist.z<-.24f)
        assertEquals(0,OrbitTiming.offhand(OrbitTiming.FLICK))
        assertEquals(6,OrbitTiming.hand(OrbitTiming.FLICK))
        assertTrue(OrbitTiming.ink(OrbitTiming.FLICK) && OrbitTiming.ink(OrbitTiming.FIRE))
        assertFalse(OrbitTiming.ink(OrbitTiming.IMPACT))
        assertTrue(OrbitTiming.FIRE-OrbitTiming.FLICK>.28f)
    }

    @Test fun roundEyesGiveWayToTheGlareFromTheFirstChantThroughThePinch() {
        assertFalse(OrbitTiming.glare(null))
        assertFalse(OrbitTiming.glare(BossSurge(TrailBoss.RIFT)))
        assertFalse(OrbitTiming.glare(BossSurge(TrailBoss.ECHO)))
        val s=BossSurge(TrailBoss.ORBIT,withRetreat=true)
        assertTrue(s.retreating)
        assertTrue(OrbitTiming.glare(s))
        s.step(s.retreatDuration,Controls())
        assertFalse(s.retreating)
        for(t in listOf(OrbitTiming.AZURE,OrbitTiming.MERGE,OrbitTiming.PINCH,11.3f,OrbitTiming.FLICK)){
            s.step(t-s.age,Controls())
            assertTrue(OrbitTiming.glare(s))
        }
        s.step(s.windup+s.span+3f,Controls())
        assertTrue(s.done)
        assertFalse(OrbitTiming.glare(s))
    }

    @Test fun orbitClosesTheFiringHandOnceAndHoldsThroughBothEndings() {
        val pinch=frame(TrailBoss.ORBIT,OrbitTiming.FLICK-.23f).cast.left
        val aim=frame(TrailBoss.ORBIT,OrbitTiming.IMPACT)
        for(block in listOf(false,true)){
            val s=BossSurge(TrailBoss.ORBIT)
            val a=FrogActing()
            s.step(OrbitTiming.FIRE,Controls())
            var landed=false
            while(!s.done){
                a.cast.sample(a,s)
                assertEquals(1f,a.weight,.001f)
                assertTrue(OrbitTiming.glare(s))
                assertEquals(0,OrbitTiming.offhand(s.age))
                assertTrue(a.cast.right.wrist.y<.73f && a.cast.right.wrist.z<-.24f)
                if(s.age>=OrbitTiming.RECLOSE){
                    assertEquals(5,OrbitTiming.hand(s.age))
                    assertSame(OrbitTiming.pinch,OrbitTiming.tip(s.age))
                }else{
                    assertEquals(6,OrbitTiming.hand(s.age))
                    assertSame(OrbitTiming.flick,OrbitTiming.tip(s.age))
                }
                if(s.age>=OrbitTiming.IMPACT){
                    val hand=a.cast.left
                    assertTrue(hand.wrist.z>.58f && hand.wrist.y>1.07f)
                    assertEquals(0f,(aim.cast.left.wrist-hand.wrist).length(),.001f)
                    assertEquals(pinch.yaw,hand.yaw,.001f)
                    assertEquals(pinch.pitch,hand.pitch,.001f)
                    assertEquals(pinch.bank,hand.bank,.001f)
                    assertEquals(aim.yaw,a.yaw,.001f)
                    assertEquals(aim.pitch,a.pitch,.001f)
                    assertEquals(0f,a.startle,.001f)
                }
                if(s.outro>.80f){
                    assertEquals(0f,a.lift,.001f)
                    landed=true
                }
                s.step(1f/90f,Controls(leftGuard=block && s.guardSide<=0,rightGuard=block && s.guardSide>=0))
            }
            assertTrue(landed)
            assertEquals(block,s.passed)
            assertEquals(10,s.resolved)
        }
    }

    @Test fun companionCanFireFromEitherSideAndRecoilsWithTheSameReturnPunch() {
        val s=BossSurge(TrailBoss.ECHO)
        val helper=CompanionCast()
        s.step(s.windup,Controls())
        helper.sample(s)
        val start=helper.wrist(1f,true)
        for(sign in listOf(-1,1)){
            val p=helper.shoulder(sign,.82f,.71f)
            assertTrue(sign*p.x>.65f)
            assertTrue(.71f-p.z-.783f*.82f>=.44f)
        }
        s.step(.14f,Controls(strikes=listOf(Strike(Punch.JAB,Part.CHEST,true))))
        s.step(.08f,Controls())
        helper.sample(s)
        assertTrue(helper.recoil>.98f && helper.wrist(1f,true).z<start.z-.081f)
        val a=FrogActing()
        a.cast.sample(a,s)
        assertTrue(a.cast.right.wrist.z<.64f)
        helper.sample(null)
        assertEquals(0f,helper.weight,0f)
    }

    @Test fun boneReachAndMotionRemainBoundedAcrossEveryBeatAndConvergeToRest() {
        for(kind in TrailBoss.entries){
            val a=FrogActing()
            val s=BossSurge(kind)
            val companion=CompanionCast()
            var prev:V?=null
            while(!s.done){
                s.step(1f/90f,Controls())
                a.cast.sample(a,s)
                companion.sample(s)
                val current=a.cast.right.wrist
                prev?.let { assertTrue("$kind jump at ${s.age}",(it-current).length()<.135f) }
                prev=current
                for(h in listOf(a.cast.left,a.cast.right)){
                    val shoulder=V(.271f*h.side,1f,0f)
                    assertTrue((h.elbow-shoulder).length() in .28f.. .43f)
                    assertTrue((h.elbow-h.wrist).length() in .28f.. .43f)
                }
                if(kind==TrailBoss.ECHO)for(inside in listOf(true,false)){
                    val shoulder=V(.265f,.124f,-.008f)
                    val wrist=companion.wrist(1f,inside)
                    val elbow=companion.elbow(shoulder,wrist,1f,inside)
                    assertEquals(.373f,(elbow-shoulder).length(),.002f)
                    assertEquals(.424f,(elbow-wrist).length(),.002f)
                }
                assertTrue(abs(a.roll)<.38f && abs(a.yaw)<.5f && abs(a.pitch)<.5f)
            }
            assertEquals(0f,a.weight,.0001f)
            assertEquals(0f,a.press,.0001f)
        }
    }
}
