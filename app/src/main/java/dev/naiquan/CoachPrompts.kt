package dev.naiquan

/** Submit only the line that still matches the current picture. The mixer
 * owns playback, ducking, and deduplication. Original teach_0..6 clips and
 * live attack, charge and follow-up calls keep their own delivery paths. */
internal fun Club.coachPrompts(){
    if(page!=Page.PLAY || !book.voice || loading || error.isNotEmpty() || !motion.headValid)return
    val f=fight ?: return
    if(f.paused || f.resuming)return
    val p=practice
    if(p==null){
        if(f.level==0 && f.phase==Phase.FIGHT && f.qte<=0f && f.canDefend)
            basicPrompt(f)
        return
    }
    if(p.showing){
        // Preview advances with head tracking alone, including one-handed play.
        val line=p.demoPrompt() ?: return
        val moving=p.skill.focus>=0 || p.skill==GymSkill.READ || p.skill==GymSkill.BREACH && p.rings
        audio.remind(line,if(moving)3 else 2,"demo/$line/${p.attempt}/${p.demoVoiceBeat}",
            (p.demoVoiceLeft*1000).toInt().coerceAtLeast(1),1200)
        return
    }
    if(p.canSkip){
        audio.remind("coach_choice",2,"coach_choice/${p.attempt}")
        return
    }
    if(p.wait>0f){
        // Use the accepted contact, not the last hand sampled in this frame.
        // The short success window should interrupt a now-obsolete correction.
        val heavy=p.passed && p.skill==GymSkill.HEAVY
        val line=when{
            !p.passed -> p.retryPrompt(f)
            heavy -> if(f.chargedDrillHit)"coach_charge_hit" else "coach_heavy_hit"
            else -> "coach_pass"
        }
        audio.remind(line,if(p.passed && !heavy)2 else 3,"$line/${p.attempt}",
            (p.wait*1000).toInt().coerceAtLeast(1),1000)
        return
    }
    if(f.qte>0f || f.phase!=Phase.FIGHT || f.follow!=Follow.NONE || p.passed)return
    if(p.skill==GymSkill.ESCAPE){
        if(p.time>=1.55f && f.shakes<2 && f.stun>0f)
            audio.remind("coach_switch",2,"coach_switch/${p.attempt}",(f.stun*1000).toInt().coerceAtLeast(1))
        return
    }
    if(!f.canDefend)return
    if(!p.skill.selfPaced)return
    // No "punch faster" over a held charge. The full hand is called by battlePrompts.
    if(p.skill==GymSkill.HEAVY && maxOf(motion.leftCharge,motion.rightCharge)>=.08f)return
    val step=f.comboStep
    p.correction?.let{
        audio.remind(it,2,"$it/${p.attempt}/${f.hitId}",1250,2700)
        return
    }
    val line=when{
        // The exercise title describes a route. Its live hand depends on
        // what landed, including a lead different from the demonstration.
        step>0 && p.skill.focus>=0 -> f.moveLine() ?: return
        motion.punchHint.startsWith("挥空") -> "coach_miss"
        p.skill==GymSkill.HEAVY && motion.punchHint.startsWith("普通拳") ->
            if("收近" in motion.punchHint)"coach_extend" else "coach_speed"
        p.skill==GymSkill.GUARD && f.hitBlocked -> "coach_guard_open"
        // Let the demonstration breathe. A player who has already started
        // receives the next motion above, without hearing the opener again.
        p.time<2.5f -> return
        else -> when(p.skill){
            GymSkill.HEAVY -> "coach_heavy"
            GymSkill.GUARD -> "coach_guard_open"
            GymSkill.SPRING,GymSkill.PRESS,GymSkill.SHAKE -> f.moveLine() ?: return
            else -> return
        }
    }
    val ms=when{
        p.skill==GymSkill.HEAVY -> 2300
        step==0 -> 0
        else -> (ComboTiming.ARC*f.comboRemaining*1000f).toInt().coerceAtLeast(1)
    }
    val cycle=if(step>0)f.hitId else 0
    audio.remind(line,if(step>0)3 else 2,"live/$line/${p.attempt}/$step/$cycle",ms,if(step>0)1000 else 3600)
}

private fun Club.basicPrompt(f:Fight){
    val note=f.lessonFeedback.orEmpty()
    val retry=f.failures>0 && note.isNotEmpty()
    val line=when{
        f.canSkip -> "coach_choice"
        retry && "超时" in note -> "coach_retry"
        retry && "打空" in note -> "coach_miss"
        retry -> when(f.lesson){
            0 -> "coach_retry_straight"
            1 -> "coach_retry_gold"
            2 -> "coach_retry_guard"
            3 -> "coach_retry_duck"
            4 -> "coach_retry_side"
            5 -> "coach_retry_cheek"
            else -> "coach_retry_belly"
        }
        f.lesson==2 -> "coach_ready_guard"
        f.lesson==3 -> "coach_ready_duck"
        f.lesson==4 -> "coach_ready_side"
        else -> return
    }
    val ms=if(f.canSkip || f.lesson !in 2..4)0 else if(retry)750 else 1000
    audio.remind(line,if(retry)3 else 2,"$line/${f.lesson}/${f.failures}",ms,1200)
}

// Match the illustrated beats. A single prerecorded example would keep
// naming the previous hand when a frame skips forward or tracking resumes.
internal val SkillPractice.demoVoiceBeat:Int get()=when(skill){
    GymSkill.READ -> (progress*readLessonMoves.size).toInt().coerceIn(0,readLessonMoves.lastIndex)
    GymSkill.SPRING,GymSkill.PRESS -> if(progress<.34f)0 else 1
    GymSkill.SHAKE,GymSkill.BREACH -> when{
        skill==GymSkill.BREACH && !rings -> 0
        progress<.34f -> 0
        progress<.67f -> 1
        else -> 2
    }
    else -> 0
}

internal val SkillPractice.demoVoiceLeft:Float get(){
    val end=when{
        skill==GymSkill.READ -> (demoVoiceBeat+1f)/readLessonMoves.size
        (skill.focus>=0 || skill==GymSkill.BREACH && rings) && demoVoiceBeat==0 -> .34f
        (skill==GymSkill.SHAKE || skill==GymSkill.BREACH) && demoVoiceBeat==1 -> .67f
        else -> 1f
    }
    return ((demoLeft+time)*end-time).coerceAtLeast(0f)
}

internal fun SkillPractice.demoPrompt():String?=when(skill){
    // These demonstrations already have their own voiced clips.
    GymSkill.ARMOR -> null
    GymSkill.HEAVY -> "coach_demo_heavy"
    GymSkill.GUARD -> "coach_demo_guard"
    // During play battlePrompts owns the gold preview and the red start cue.
    GymSkill.RUSH -> "coach_demo_rush"
    GymSkill.SPRING -> if(demoVoiceBeat==0)Punch.JAB.moveCall(true) else Punch.UPPER.moveCall(false)
    GymSkill.CHAIN -> "coach_demo_chain"
    GymSkill.PRESS -> if(demoVoiceBeat==0)Punch.UPPER.moveCall(true) else Punch.HOOK.moveCall(false)
    GymSkill.SHAKE -> Punch.HOOK.moveCall(demoVoiceBeat%2==0)
    GymSkill.TARGET -> "coach_demo_target"
    GymSkill.ESCAPE -> "coach_demo_escape"
    GymSkill.BREACH -> if(!rings)"coach_demo_breach" else when(demoVoiceBeat){
        0 -> ReadRing.HIT.spokenCall(Part.CHEST,Dodge.NONE)
        1 -> "battle_return"
        else -> "battle_breach"
    }
    GymSkill.FINISH -> "coach_demo_finish"
    GymSkill.READ -> when(readDemoDodge(progress)){
        Dodge.NONE -> "coach_demo_hit"
        Dodge.DUCK -> "coach_demo_duck"
        Dodge.LEAN -> "coach_demo_side"
    }
}

private fun SkillPractice.retryPrompt(f:Fight):String=when(skill){
    GymSkill.READ -> when(readLessonMoves.getOrNull(f.readCleared)?.dodge){
        Dodge.NONE -> "coach_retry_hit"
        Dodge.DUCK -> "coach_retry_low"
        Dodge.LEAN -> "coach_retry_lean"
        null -> "coach_retry"
    }
    GymSkill.ARMOR -> "coach_break"
    GymSkill.RUSH -> "coach_retry_rush"
    GymSkill.CHAIN -> "coach_retry_chain"
    GymSkill.TARGET -> "coach_retry_target"
    GymSkill.ESCAPE -> "coach_retry_escape"
    GymSkill.BREACH -> "coach_retry_breach"
    GymSkill.FINISH -> "coach_retry_gold"
    else -> "coach_retry"
}
