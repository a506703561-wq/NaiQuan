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

// A zero window means untimed in CornerAudio. A dying timed prompt must
// never turn into an unlimited one as the last fraction of a ms elapses.
private fun Float.millisLeft()=(this*1000f).toInt().coerceAtLeast(1)

/** Stage the tip during the actual entrance. Menu clips wait for the frog's
 * voice to finish. A late load cannot spill across the opening bell. */
private fun Club.entranceTip(f:Fight){
    if(f.training || f.level !in 1..21 || f.chaos!=null || f.drill.isNotEmpty())return
    val left=f.bout.intro-f.phaseTime-.28f
    if(left<=0f)return
    // Boss bodies reuse a campaign model. Their own rules take precedence.
    // Recorded classic guard tips have no place in a red/yellow match.
    val key=when(f.bossLogic?.kind){
        TrailBoss.ORBIT -> "menu_boss_orbit"
        TrailBoss.RIFT -> if(!f.readRings)"menu_boss_rift" else return
        TrailBoss.ECHO -> "menu_boss_echo"
        null -> when(f.bout.form){
            1 -> if(!f.readRings)"menu_style_one" else return
            2 -> "menu_style_egg"
            3 -> "menu_style_coil"
            4 -> "menu_style_leap"
            5 -> if(!f.readRings)"menu_style_heart" else return
            6 -> "menu_style_push"
            7 -> "menu_style_eclipse"
            8 -> "menu_style_wing"
            9 -> "menu_style_pat"
            10 -> "menu_style_pull"
            11 -> if(!f.readRings)"menu_style_three" else return
            12 -> "menu_style_hug"
            else -> return
        }
    }
    audio.remind(key,1,windowMs=left.millisLeft(),cooldownMs=Int.MAX_VALUE)
}

private fun Club.incomingPrompt(f:Fight){
    if(f.qte<=0f)return
    val ring=f.readRing
    val left=f.qte.millisLeft()
    if(ring!=null){
        // Boss scripts retain their animation's guard direction even when
        // the committed response is a punch or a dodge. The ring owns this beat.
        val assist=if(f.rikaAssist)f.guard.rikaCall(ring,f.dodge) else null
        val line=assist ?: ring.spokenCall(f.readPart,f.dodge) ?: return
        if(ring==ReadRing.EVADE && f.window>1.22f && f.window-f.qte>.79f && f.slippingNow)
            audio.remind("battle_hold",3,"hold:${f.readId}",left)
        else audio.remind(line,4,"read:${f.readId}",left,0)
        return
    }
    if(f.rescue){
        audio.remind("battle_rescue",4,windowMs=left)
        return
    }
    if(f.violetBeat>0){
        val cue=if(f.guard==Guard.LEFT)"battle_violet_left" else "battle_violet_right"
        audio.remind(cue,4,"violet:${f.violetCueId}",left,0)
        return
    }
    if(f.rikaAssist){
        val cue=f.guard.rikaCall(ring,f.dodge)
        if(cue!=null){
            // One call per assist, even in classic mode or after tracking
            // resumes. A fresh punch while defending must not restart it.
            audio.remind(cue,4,"rika:${f.rikaCueId}",left,Int.MAX_VALUE)
            return
        }
    }
    if(f.bossLogic?.split==true && f.guard==Guard.BOTH){
        // One dedicated cue for the reveal itself. Don't interrupt it with
        // the generic "hold" when the player raises both hands promptly.
        audio.remind("battle_split_guard",4,windowMs=left,cooldownMs=Int.MAX_VALUE)
        return
    }
    if(f.guard!=Guard.BOTH)return
    if(f.window>1.22f && f.window-f.qte>.79f && (f.guardingNow || f.slippingNow))
        audio.remind("battle_hold",3,"hold:${f.readId}",left)
    else audio.remind("battle_both",4,"sides:${f.cueId}",left,0)
}

/** Only pursuit and airborne targets take repeated hits. */
private fun Club.redComboPrompt(f:Fight,airborne:Boolean){
    val preview=if(airborne)f.barrageRising else f.rushPreview!=null
    if(preview){
        val progress=if(airborne)f.barrageRise else f.rushProgress
        val left=(1f-progress)*FollowUp.RUSH_PREPARE
        audio.remind(if(airborne)"battle_up" else "battle_red_ready",3,windowMs=left.millisLeft())
        return
    }
    if(!airborne && (!f.followReady || f.rushComplete))return
    val left=if(airborne)f.barrageLeft else f.followLeft
    if(left<=0f || f.ring==null)return
    // A KO inherits hits and starts a fresh airborne clock.
    // Issue one start cue per opportunity, independent of ring index and hits.
    val token=if(airborne)"air:go" else "rush:go:${f.breakStartId}/${practice?.attempt}"
    audio.remind("battle_red_go",3,token,left.millisLeft(),Int.MAX_VALUE)
    val missed=if(airborne)f.barrageMiss else f.followCorrection!=null
    if(missed){
        val beat=f.ringTimeFraction*(if(airborne)Fight.AIR_BEAT else FollowUp.RUSH_BEAT)
        audio.remind("battle_aim",3,windowMs=beat.millisLeft())
    }
}

private fun Club.pursuitPrompt(f:Fight,full:String?){
    if(f.follow==Follow.RUSH){redComboPrompt(f,false);return}
    // The original chain and focus calls already explain their setup.
    if(!f.followReady || f.followLeft<=0f)return
    val left=f.followLeft.millisLeft()
    when(f.follow){
        Follow.SEQUENCE->{
            val line=f.moveLine()?:return
            audio.remind(line,3,"chain:${f.breakStartId}:${practice?.attempt}:${f.followHits}:$line",left,0)
            if(f.nextPunch==Punch.CROSS && f.followCorrection!=null){
                val fix=if(f.nextLeft==true)"battle_level_left" else "battle_level_right"
                audio.remind(fix,3,"correct:${f.breakStartId}:${f.followHits}:$fix",left,1500)
            }
        }
        Follow.TARGET->when{
            full!=null->audio.remind("battle_release",3,windowMs=left)
            f.followCorrection!=null && f.followLeft>.6f->audio.remind("battle_track",3,windowMs=left)
        }
        Follow.RUSH,Follow.NONE->Unit
    }
}

/** Submit current instructions only. Speech arbitration and cancellation
 * stay in CornerAudio, so an interrupted move cannot play on the next beat. */
internal fun Club.battlePrompts(){
    val f=fight?:return
    if(page!=Page.PLAY || !book.voice || loading || error.isNotEmpty() ||
        !motion.headValid || f.paused || f.resuming || f.canSkip || f.restoringGuard)return
    val exercise=practice
    if(exercise!=null && (exercise.showing || exercise.wait>0f || exercise.canSkip))return
    if(f.phase==Phase.INTRO){entranceTip(f);return}
    if(f.phase==Phase.BARRAGE){redComboPrompt(f,true);return}
    if(f.phase!=Phase.FIGHT && f.phase!=Phase.FINISH)return
    val full=if(f.chargeCueAllowed)chargedHandCall(motion.leftCharge,motion.rightCharge) else null
    if(f.phase==Phase.FINISH){
        // The existing finisher line explains charging. Say when to release.
        if(full!=null)audio.remind("battle_release",3,windowMs=f.finishLeft.millisLeft())
        return
    }
    if(f.stun>0f)return // Original alternating-fists instruction.
    if(f.follow!=Follow.NONE){pursuitPrompt(f,full);return}
    if(f.level==0 && f.drill.isEmpty()){
        // The introductory lessons own their defense calls.
        if(full!=null && (f.lesson==1 || f.lesson==6))audio.remind(full)
        return
    }
    if(f.stiff>0f){
        if(f.ultimateCharging && !f.readRings)audio.remind("battle_warning",3,windowMs=f.stiff.millisLeft())
        else if(f.qte<=0f)audio.remind("battle_broken",3,windowMs=f.stiff.millisLeft())
        return
    }
    if(f.guard!=Guard.NONE || f.qte>0f){incomingPrompt(f);return}
    if(f.breach>0f){
        audio.remind(if(full!=null)"battle_release" else "battle_breach",3,windowMs=f.breach.millisLeft())
        return
    }
    if(exercise!=null){
        // Keep hand-specific charge speech out of directional drills.
        if(full!=null && exercise.skill==GymSkill.HEAVY)
            audio.remind(full,3,windowMs=1050,cooldownMs=1000)
        return
    }
    if(f.flight>0f){
        val left=(1f-f.flight)*1.16f
        audio.remind(if(f.willRebound)"battle_rebound" else "battle_settle",
            if(f.willRebound)3 else 2,windowMs=left.millisLeft())
        return
    }
    if(f.transforming){
        val copy=f.level==22
        val left=(1f-f.transformProgress)*(if(copy).48f else 1f)
        audio.remind(if(copy)"battle_rush" else "battle_switch",2,windowMs=left.millisLeft())
        return
    }
    val opening=f.opening
    if(f.counter>0f && opening!=null){
        audio.remind(f.counterLine(opening),3,windowMs=f.counter.millisLeft(),cooldownMs=700)
        return
    }
    if(f.taunting){
        val line=if(opening!=null)StrikeLine.HIT[opening] else "battle_taunt"
        audio.remind(line,3,windowMs=f.openingTime.millisLeft())
        return
    }
    if(f.domain){
        val line=when{
            f.domainEnergy==5 -> "battle_point"
            f.readRings -> return
            else -> "battle_domain"
        }
        audio.remind(line,2,cooldownMs=7000)
        return
    }
    if(f.overtime){audio.remind("battle_danger",3,cooldownMs=10000);return}
    if(f.fakeRetreat || f.canDash){
        audio.remind(if(f.fakeRetreat)"battle_bait" else "battle_dash",3,windowMs=1200,cooldownMs=1300)
        return
    }
    val exposed=f.weakPhaseTarget
    // A live combo step outranks a stored charge, mood, or optional boss tip.
    // During a weak point only the current combo, not a new opener, is visible.
    val next=f.moveLine()
    if(next!=null && (f.comboStep>0 || exposed==null)){
        val running=f.comboStep>0
        val window=if(running)ComboTiming.ARC*f.comboRemaining else ComboTiming.ARC
        audio.remind(next,if(running)3 else 2,"next:${f.hitId}:${f.comboStep}:$next",window.millisLeft(),600)
        return
    }
    if(exposed!=null){
        // A newly raised shield may move the opening. Never repeat a target
        // already called this phase, or drown out the charged-hand cue.
        if(f.moodAge<1.55f || f.guardPart!=null && full==null)
            audio.remind(StrikeLine.WEAK[exposed],3,"weak/${f.moodSerial}/$exposed",1300,Int.MAX_VALUE)
        else if(full!=null)audio.remind(full,2,cooldownMs=1400)
        return
    }
    if(f.moodVisible && f.moodSerial>0 && f.moodAge<1.42f && f.counter<=0f){
        val key=when(f.mood){
            Mood.NORMAL->"battle_steady"
            Mood.ANGRY->"battle_fury"
            Mood.WEAK->"battle_weary"
        }
        audio.remind(key,if(f.mood==Mood.NORMAL)2 else 3,"$key/${f.moodSerial}",
            (1.5f-f.moodAge).millisLeft(),Int.MAX_VALUE)
        return
    }
    if(full!=null){audio.remind(full,2,cooldownMs=1400);return}
    // Optional advice only in neutral play. A counter, combo, charged glove
    // or incoming tell has an independent, higher-priority voice.
    val boss=f.bossLogic
    if(boss!=null && f.comboStep==0 && f.aura<=0f && !f.enemyDazed && !f.guarding &&
        !f.weaving && !f.feinting && !(f.hitBlocked && f.anim>0f) && f.time !in 8.9f..10f){
        val clue=when{
            !f.readRings && boss.cracks>=2 -> "battle_rift_clean"
            boss.echoRead -> "battle_echo_change"
            else -> null
        }
        // A ready clue can speak once, then ordinary tips resume.
        if(clue!=null)audio.remind(clue,2,windowMs=1600,cooldownMs=16000)
    }
    when{
        f.realmReady->audio.remind("battle_nova",2,windowMs=f.aura.millisLeft())
        f.aura>0f->audio.remind("battle_open",2,windowMs=f.aura.millisLeft())
        f.enemyDazed->audio.remind("battle_dazed")
        f.guarding || f.hitBlocked && f.anim>0f->audio.remind("battle_guarded")
        f.showBreak && f.breakValue>=75f->audio.remind("battle_pressure",cooldownMs=7000)
        f.canUnleash && book.awoken->audio.remind("battle_unleash",cooldownMs=12000)
        !f.training && f.time in 8.9f..10f->audio.remind("battle_urgent",cooldownMs=12000)
        f.weaving || f.feinting->audio.remind("battle_return")
        f.armorPart!=null->audio.remind(StrikeLine.HIT[f.bout.base],1,cooldownMs=12000)
        else->f.weak?.let{audio.remind(StrikeLine.HIT[it],1,cooldownMs=12000)}
    }
}
