package dev.naiquan

/** A target's side never restricts the player's punching hand. */
private enum class StrikeLine(stem:String){
    HIT("hit"), COUNTER("counter"), HOOK("hook"), UPPER("upper"), WEAK("weak");

    private val lines=Array(Part.entries.size){i->
        val zone=when(Part.entries[i]){
            Part.HEAD->"head"
            Part.CHEST->"chest"
            Part.BELLY->"belly"
            Part.LEFT->"left"
            Part.RIGHT->"right"
        }
        "battle_${stem}_$zone"
    }
    operator fun get(part:Part)=lines[part.ordinal]
}

internal fun ReadRing.spokenCall(part:Part?,dodge:Dodge):String?=when(this){
    ReadRing.HIT -> part?.let{StrikeLine.HIT[it]}
    ReadRing.EVADE -> when(dodge){
        Dodge.DUCK->"battle_duck"
        Dodge.LEAN->"battle_lean"
        Dodge.NONE->null
    }
}

private fun Fight.counterLine(part:Part):String{
    val line=when(nextPunch){
        Punch.HOOK->StrikeLine.HOOK
        Punch.UPPER->StrikeLine.UPPER
        else->StrikeLine.COUNTER
    }
    return line[part]
}

private val moves=Array(Punch.entries.size){i->
    val move=when(Punch.entries[i]){
        Punch.JAB,Punch.CROSS->"straight"
        Punch.HOOK->"hook"
        Punch.UPPER->"upper"
        Punch.RAPID->"rapid"
        Punch.CHARGE->"charge"
        Punch.DOUBLE->"double"
    }
    if(move=="charge" || move=="double")Array(3){"battle_move_$move"}
    else arrayOf("battle_move_any_$move","battle_move_l_$move","battle_move_r_$move")
}

internal fun Punch.moveCall(left:Boolean?)=moves[ordinal][when(left){null->0;true->1;false->2}]

/** Exactly the pair used by the in-world arrow, including a right-hand opener. */
internal fun Fight.moveLine():String?=nextPunch?.moveCall(nextLeft)

// The HUD highlights the stronger glow and chooses the right glove on a tie.
internal fun chargedHandCall(left:Float,right:Float):String?=when{
    maxOf(left,right)<.999f -> null
    left>right -> "battle_full_l"
    else -> "battle_full_r"
}
