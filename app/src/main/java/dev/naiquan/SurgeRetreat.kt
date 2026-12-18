package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V

/** A single diagonal shuffle. Transfer weight, step out, bring the other
 * foot underneath, then settle. Only the rendered character moves. */
internal object SurgeRetreat {
    const val DURATION=.86f
    const val PLANT=.68f
    private const val SIDE=.225f
    private const val BACK=.46f

    private fun ease(t:Float,from:Float,to:Float):Float {
        val x=((t-from)/(to-from)).coerceIn(0f,1f)
        return x*x*(3f-2f*x)
    }
    private fun pulse(t:Float,start:Float,peak:Float,end:Float)=
        ease(t,start,peak)*(1f-ease(t,peak,end))

    fun side(s:BossSurge)=if(s.kind==TrailBoss.ORBIT)-1f else 1f
    fun recover(s:BossSurge)=ease(s.retreatAge,0f,.225f)
    private fun travel(s:BossSurge)=ease(s.retreatAge,.14f,PLANT)

    // Hand off the lateral displacement to the longer camera-safe staging
    // move. The final casting distances are identical to the authored clip.
    fun offset(s:BossSurge):V {
        if(!s.withRetreat)return V.ZERO
        val blend=when(s.kind){
            TrailBoss.ORBIT->ease(s.age,.89f,3.23f)
            TrailBoss.ECHO->ease(s.age,1.61f,2.50f)
            TrailBoss.RIFT->ease(s.age,5.94f,8.97f)
        }
        if(blend>=1f)return V.ZERO
        return V(side(s)*SIDE,0f,-BACK)*(travel(s)*(1f-blend))
    }

    fun pose(s:BossSurge,a:FrogActing,cast:SurgePose){
        val t=s.retreatAge
        val side=side(s)
        val brace=pulse(t,0f,.164f,.36f)
        val push=pulse(t,.12f,.36f,.59f)
        val catch=pulse(t,.39f,.655f,DURATION)
        val guard=pulse(t,0f,.24f,DURATION)
        a.pose=FrogActing.Hands.SURGE
        a.weight=guard
        a.focus=.72f*guard
        a.press=.072f*brace+.046f*catch-.018f*push
        a.lift=.027f*push
        a.yaw=side*(.13f*brace-.29f*push-.095f*catch)
        a.pitch=.11f*brace-.073f*push+.068f*catch
        a.roll=side*(.055f*brace-.094f*push+.041f*catch)
        a.x=side*(-.03f*brace+.018f*catch)
        fun guardHand(h:SurgePose.Hand){
            val outside=h.side==side
            if(outside)h.reach(.39f+.12f*push,.96f-.115f*push,.28f-.21f*push)
            else h.reach(.25f+.058f*catch,1.109f+.064f*brace,.412f+.078f*push)
            h.pitch=if(outside).41f*push else -.14f
            h.yaw=-.46f*h.side
            h.bank=-h.side*(if(outside).43f else .29f)
        }
        guardHand(cast.left)
        guardHand(cast.right)
    }

    fun stance(s:BossSurge,pitch:Float,roll:Float,height:Float):MirrorLegs{
        val t=s.retreatAge
        if(t<=.09f || t>=.765f)return MirrorLegs.rest
        val side=side(s)
        val body=travel(s)
        // Feet cover the same path on staggered clocks. Relative to the
        // pelvis the rear foot leads and the supporting foot trails it.
        fun foot(dir:Float):MirrorLeg {
            val lead=dir==side
            val step=if(lead)ease(t,.10f,.505f) else ease(t,.315f,.75f)
            val arc=4f*step*(1f-step)
            val delta=step-body
            return MirrorLeg(pitch=BACK*delta/.394f,roll=side*SIDE*delta/.394f,
                length=1f-.088f*arc,footRise=arc*(if(lead).104f else .073f))
        }
        return MirrorLegs(foot(-1f),foot(1f)).grounded(0f,pitch,roll,height)
    }
}
