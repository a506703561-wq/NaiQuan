package dev.naiquan

/** C D E G A C over one octave. The last note has a longer, single
 * attack so the completion never sounds like a seventh repetition. */
internal enum class ShakeNote(val sound:String,val rate:Float,val gain:Float) {
    FIRST("shake",.7937005f,.60f),
    SECOND("shake",.8908987f,.60f),
    THIRD("shake",1f,.61f),
    FOURTH("shake",1.1892071f,.62f),
    FIFTH("shake",1.3348398f,.64f),
    DONE("shakeDone",1.587401f,.71f);

    fun volume(voice:Boolean)=if(voice)gain*.63f else gain
}

/** Only Fight's accepted edges enter this scale. Never catch up by replaying
 * old counts after a pause, a settings change or a missed tracking frame. */
internal class ShakeScale {
    private var last=0

    fun reset(current:Int=0){last=current}

    fun take(count:Int,audible:Boolean):ShakeNote?{
        if(count<=last || count !in 1..ShakeNote.entries.size)return null
        last=count
        return if(audible)ShakeNote.entries[count-1] else null
    }
}

/** Dedicated rescue and assist calls already include their defensive action. */
internal fun Guard.classicCall(rescue:Boolean,rikaAssist:Boolean=false):String?=if(rescue || rikaAssist)null else when(this){
    Guard.LEFT->"8"
    Guard.RIGHT->"9"
    Guard.FRONT->"10"
    Guard.NONE,Guard.EITHER,Guard.BOTH->null
}

/** The defender's hand determines the cue regardless of the helper's position.
 * A yellow ring overrides that hand. Leave other actions to their usual calls. */
internal fun Guard.rikaCall(ring:ReadRing?,dodge:Dodge):String?=when(ring){
    ReadRing.EVADE -> if(dodge==Dodge.LEAN)"battle_rika_lean" else null
    null -> when(this){
        Guard.LEFT -> "battle_rika_left"
        Guard.RIGHT -> "battle_rika_right"
        else -> null
    }
    ReadRing.HIT -> null
}
