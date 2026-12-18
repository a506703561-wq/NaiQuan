package dev.naiquan

/** A side is always relative to the player. No prompt writes a second QTE,
 * hit target or gaze lock into the ordinary fight. */
internal enum class SurgePrompt(val side:Int=0, val guard:Guard=Guard.NONE) {
    LEFT(-1), RIGHT(1), DUCK, BLOCK_LEFT(-1,Guard.LEFT), BLOCK_RIGHT(1,Guard.RIGHT),
    BLOCK_BOTH(0,Guard.BOTH), RAPID;

    fun shieldAt(hand:Int)=guard!=Guard.NONE && (side==0 || hand==side)
}

internal val BossSurge.activePrompt:SurgePrompt? get(){
    if(retreating || releaseAge<0f || settling || depleted)return null
    return when(kind){
        TrailBoss.RIFT -> when(side){
            -1 -> SurgePrompt.LEFT
            1 -> SurgePrompt.RIGHT
            else -> SurgePrompt.DUCK
        }
        TrailBoss.ORBIT -> when(guardSide){
            -1 -> SurgePrompt.BLOCK_LEFT
            1 -> SurgePrompt.BLOCK_RIGHT
            else -> SurgePrompt.BLOCK_BOTH
        }
        TrailBoss.ECHO -> SurgePrompt.RAPID
    }
}

/** Both the ring and text use the damped viewing direction used by the
 * vital panels. All offsets are relative to depth to preserve angular size. */
internal object SurgeGuideLayout {
    const val DEPTH=.405f
    const val FX_NEAR=.49f
    // The old strip dropped below the recorded view. Keep the standard
    // ribbon above the sights, inside both side rails even at full size.
    const val RISE=.218f
    const val WIDTH=.612f
    const val SHIELD_X=.161f
    const val SHIELD_SCALE=1.10f
    const val RUSH_SCALE=1.24f
    fun symbolDrop(kind:TrailBoss)=when(kind){
        TrailBoss.RIFT -> .185f
        TrailBoss.ORBIT -> .132f
        TrailBoss.ECHO -> .145f
    }
}

internal val BossSurge.clearCenter get()=when(kind){
    TrailBoss.RIFT -> finaleAge>=RiftTiming.STRIKE
    else -> failed && finaleAge>=SurgeFinish.BURST
}
