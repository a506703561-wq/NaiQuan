package dev.naiquan

import kotlin.random.Random

/** Committed once, when the actual threat becomes visible. The red target
 * belongs to this attack, independent of the rush/finisher gaze target. */
internal enum class ReadRing { HIT, EVADE }

internal val readLessonMoves = listOf(
    Threat("红圈打断",Guard.FRONT,Dodge.NONE,5,Part.BELLY),
    Threat("黄圈下闪",Guard.RIGHT,Dodge.DUCK,5,Part.CHEST),
    Threat("黄圈侧闪",Guard.FRONT,Dodge.LEAN,5,Part.CHEST)
)

/** Do not consume the opponent's random stream, nor count cancelled queued
 * attacks against a player's chance to earn a stage-specific star. */
internal class RingSequence(seed:Int) {
    private val random=Random(seed xor 0x125a5d)
    private var regular=0
    private var previous:ReadRing?=null
    private var domainTurn=0

    fun choose(level:Int,t:Threat,domain:Boolean,canHit:Boolean):ReadRing {
        // Only call a dodge the animation supports. Unmarked defense drills
        // and rescues never enter this sequence.
        if(!canHit || t.hug || t.randomHug)return ReadRing.EVADE
        if(t.dodge==Dodge.NONE || t.ultimate || t.violetBeat>0)return ReadRing.HIT
        if(t.windmillBeat>=0)return if(t.windmillBeat==3)ReadRing.HIT else ReadRing.EVADE
        if(domain)return if(domainTurn++%2==0)ReadRing.EVADE else ReadRing.HIT
        val slot=if(t.rope || t.rage)-1 else regular++
        // Reserve real, reachable opportunities to score each active goal.
        // A canceled queued move must not consume one of these turns.
        val preferred=when(level){
            1,7,14,18,19 -> ReadRing.HIT
            2,6,11,15,20 -> ReadRing.EVADE
            else -> null
        }
        val chosen=when{
            preferred!=null && slot>=0 && slot%2==0 -> preferred
            previous==ReadRing.EVADE -> ReadRing.HIT
            previous==ReadRing.HIT -> ReadRing.EVADE
            random.nextBoolean() -> ReadRing.HIT
            else -> ReadRing.EVADE
        }
        previous=chosen
        return chosen
    }
}

internal fun ReadRing.command(t:Threat,part:Part?):String = when(this){
    ReadRing.HIT -> "红圈 · 打"+requireNotNull(part).label
    ReadRing.EVADE -> if(t.dodge==Dodge.DUCK)"黄圈 · 按住 S 下闪" else "黄圈 · 按住 A 或 D 侧闪"
}

internal fun Fight.readCue():String {
    val prefix=when{
        violetBeat>0 -> "$violetBeat/3 · "
        windmillBeat>=0 -> "第 ${windmillBeat+1} 拍 · "
        else -> ""
    }
    val tip=when{
        readRing==null -> return ""
        readRing==ReadRing.EVADE && slippingNow ->
            if(dodge==Dodge.DUCK)"黄圈 · 合圈后松开 S" else "黄圈 · 合圈后松开 A/D"
        readCorrection.isNotEmpty() && qte>perfectWindow -> readCorrection
        else -> readCommand
    }
    return prefix+tip
}
