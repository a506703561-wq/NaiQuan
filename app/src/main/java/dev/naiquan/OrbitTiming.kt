package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V

/** The cut of the chant, pose keys and wavefronts all follow the fight clock.
 * The projectile has a real flight interval before the first guard opens. */
internal object OrbitTiming {
    const val AZURE=1.22f
    const val SCARLET=2.46f
    const val MERGE=7.33f
    const val PINCH=9.31f
    const val FLICK=12.43f
    const val FIRE=12.75f
    const val RECLOSE=FIRE+.25f
    const val IMPACT=13.50f

    fun chant(t:Float)=when{
        t<.43f->""
        t<1.59f->"九綱"
        t<3.07f->"偏光"
        t<5.47f->"烏と声明"
        t<7.98f->"表裏の間"
        t<10.65f->"200%の"
        t<12.18f->"虚式"
        t<IMPACT->"茈"
        else->""
    }

    // Cap centres in the unscaled, wrist-local frames of PinchL and FlickL.
    val pinch=V(.018f,.126f,.051f)
    val flick=V(.015f,.087f,.125f)
    fun ink(t:Float)=t in 12.04f..12.89f
    // The glare begins with the cast, while the chant keeps its original lip keys.
    const val EYE_RADIUS=.071f
    const val CLAMP_LIPS=11.68f
    fun glare(s:BossSurge?)=s?.kind==TrailBoss.ORBIT && !s.done
    fun offhand(t:Float)=if(t>=9.14f)0 else 1
    fun tip(t:Float)=if(hand(t)==6)flick else pinch
    fun hand(t:Float)=when{
        t<PINCH->1
        t>=FLICK && t<RECLOSE->6
        else->5
    }
}
