package dev.naiquan

// Platform-neutral records from HitDigits, GloveTracking, BattleMarkers and cast animations.
/** Already settled by Fight. A broken shield and HP loss can belong to one punch. */
internal data class HitDigit(
    val part:Part, val hp:Int, val shield:Int, val crit:Boolean, val practice:Boolean,
    val mark:Strike.Mark?=null
)

/** Keep the latest pose and all discrete input edges in capture order. */
internal fun Controls.afterSample(earlier: Controls?): Controls {
    if (earlier == null || !tracked || !earlier.tracked) return this
    if (earlier.strikes.isEmpty() && earlier.shake == 0 && !earlier.feint) return this
    return copy(strikes = earlier.strikes + strikes, feint = earlier.feint || feint,
        shake = if (shake != 0) shake else earlier.shake)
}

/** Red rings and charged moving marks accept either hand. A sequence names
 * the striking glove explicitly and must pause rather than skip that glove. */
internal val Follow.eitherHand get() = this == Follow.RUSH || this == Follow.TARGET

internal val Part.isFlank get() = this == Part.LEFT || this == Part.RIGHT

internal object SurgeRetreat {
    const val DURATION=.86f
}

internal object SurgeFinish {
    const val BURST = .51f
}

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
}

internal fun rushSegmentsLit(hits:Int)=if(hits<=0)0 else (hits-1)%FollowUp.RUSH_GOAL+1

internal object MasterFlip {
    const val LANDING=.55f
}

/** World-space shop reaction. No bout clock, hit or sale can run during it. */
internal class MasterRage {
    private var elapsed = DURATION
    val active get() = elapsed < DURATION
    val progress get() = (elapsed / DURATION).toFloat()

    fun start() { if (!active) elapsed = 0.0 }
    fun reset() { elapsed = DURATION }
    fun step(dt: Float, visible: Boolean, onFirstFrame: () -> Unit = {}): Boolean {
        if (!active || !visible || !dt.isFinite() || dt <= 0f) return false
        // A cold load or headset removal can take longer than the audio queue.
        if (elapsed == 0.0) onFirstFrame()
        elapsed = (elapsed + dt.coerceAtMost(.08f)).coerceAtMost(DURATION)
        return !active
    }

    private companion object { const val DURATION = 2.6 }
}
