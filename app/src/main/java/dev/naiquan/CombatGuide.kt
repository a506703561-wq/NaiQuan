package dev.naiquan

// All open-play prompts point to the same unguarded, unarmoured body area.
// Incoming attacks and timed counters still own their own targets.
internal val Fight.weakPhaseTarget:Part? get(){
    if(!moodVisible || guard!=Guard.NONE || qte>0f || readRing!=null || counter>0f ||
        fakeRetreat || feinting || weaving || canDash || retreating)return null
    return moodOpening
}
internal val Fight.weakCoverText get()=when(val cover=guardPart){
    Part.HEAD -> "它护脸"
    Part.CHEST -> "它护胸"
    null -> "它虚弱"
    else -> "它护${cover.label}"
}
internal fun Fight.weakPhaseCue(part:Part)="$weakCoverText · 打${part.label}"

// LEFT and RIGHT are screen directions, not the opponent's anatomical sides.
internal val Fight.flankInterruptNote:String? get(){
    val side=readPart ?: return null
    if(side!=Part.LEFT && side!=Part.RIGHT || blocks(side) || side==armorPart && !armorExposed)return null
    val chest=armorPart!=Part.CHEST && !blocks(Part.CHEST)
    val belly=armorPart!=Part.BELLY && !blocks(Part.BELLY)
    val area=when{
        chest && belly -> "胸腹"
        chest -> "胸口"
        belly -> "肚皮"
        else -> return null
    }
    return area+if(side==Part.LEFT)"左缘也算" else "右缘也算"
}

/** Keep the requested hand visible even after the player has raised it.
 * The next hand is random and isn't known until its own warning starts. */
internal fun Fight.violetCue():String {
    if(readRing!=null)return readCue()
    val attack=if(ultimateIncoming)"终极" else "茈"
    val side=if(guard==Guard.LEFT)"左" else "右"
    val action=when{
        !guardingNow -> "抬${side}拳护${side}脸"
        else -> "${side}拳保持到拳落下"
    }
    return "$attack $violetBeat/3 · $action"
}

// The classic hug uses two shields. A ring always owns its entire cue.
internal val Fight.sideShields get()=guard==Guard.BOTH && readRing==null

/** One instruction for the active window. The pose is an observation, not a
 * successful defense until the actual contact has been resolved. */
internal fun Fight.defenseCue():String {
    if(readRing!=null)return readCue()
    if(violetBeat>0)return violetCue()
    if(rescue || guard==Guard.EITHER)return if(guardingNow)"保持护脸 · 等来拳落下" else "任选一拳 · 护同侧脸"
    val beat=if(windmillBeat>=0)"第 ${windmillBeat+1} 拍 · " else ""
    if(slippingNow)return beat+if(dodge==Dodge.DUCK)"保持低姿势 · 拳过再站直" else "保持侧身 · 拳过再回正"
    if(guardingNow)return beat+if(sideShields)"双拳分开 · 保持到它收招" else "防守到位 · 保持到来拳落下"
    val block=when(guard){
        Guard.FRONT->"双拳收拢护脸"
        Guard.BOTH->"双拳分开护左右脸"
        else->guard.label
    }
    val action=block+if(dodge==Dodge.NONE)" · 不可闪避" else " 或 "+dodge.label
    return when{
        qte<=perfectWindow || windmillBeat>=0 -> beat+action
        ultimateIncoming -> "$block · 末拍完美格挡能蓄满"
        armored -> "$action · $armorHint"
        crack!=null && qte>=.8f -> "${block}或蓄力打${crack?.label}"
        armorExposed -> "${block}或抢打${opening?.label}"
        domain || sideShields -> action
        else -> hint
    }
}

internal fun Fight.lessonAction(chargeText:String?,charged:Boolean):String {
    if(stiff>0f)return "耐力耗尽 · 放下双拳等恢复"
    if(flight>0f)return "击飞了 · 收拳等它弹回"
    if(lesson in 2..4){
        if(readRing!=null)return readCue()
        if(qte<=0f)return when(lesson){
            2->"等左侧来拳，再抬左拳"
            3->"先站直，等横扫再下蹲"
            else->"先回正，等直拳再侧闪"
        }
        if(lessonPoseReady)return when(lesson){
            2->"左拳到位 · 保持到来拳落下"
            3->"保持低姿势 · 拳过再站直"
            else->"保持侧身 · 拳过再回正"
        }
    }
    return when(lesson){
        0->"握拳向前打中奶蛙，再收回"
        1->if(charged)"$chargeText · 打中奶蛙" else chargeText ?: CHARGE_CUE
        2->"抬左拳护住左脸"
        3->"屈膝低头 · 躲过横扫"
        4->"头和肩一起移向一侧"
        5->"打脸颊金圈 · 普通拳也行"
        else->if(charged)"$chargeText · 打肚皮" else chargeText ?: "加速或蓄力 · 重拳打肚皮"
    }
}

internal fun Fight.ringPrompt(m:Motion,finisher:Boolean):String{
    if(!finisher && rushComplete)return "6 拳打满 · 收拳"
    val spot=ring?.label.orEmpty()
    val locked=ringIndex>=0 && m.ringLock==ringIndex
    val watch=if(m.usingEyes)"看准" else "转头对准"
    val target="${spot}红圈"
    if(finisher){
        if(barrageRising)return "抬头约 45° · 准备连打"
        if(!m.headValid || m.left==null && m.right==null)return m.trackingGuide
        val hand=when{
            m.left==null -> "右手"
            m.right==null -> "左手"
            else -> ""
        }
        return when{
            barrageMiss && locked -> "没打中 · ${hand}短拳打圈心"
            locked -> "已瞄准 · ${hand}连打$target"
            else -> "抬头$watch$target · ${hand}短拳连打"
        }
    }
    return if(locked)"已瞄准 · 连打$target" else "$watch$target"
}

internal fun Fight.pursuitCue(m:Motion,chargeText:String?,ready:Boolean):String{
    if(follow==Follow.RUSH && rushComplete)return "6 拳打满 · 收拳"
    if(!followReady)return hint
    followCorrection?.let{return it}
    return when(follow){
        Follow.RUSH -> ringPrompt(m,false)
        Follow.SEQUENCE -> (if(nextLeft==true)"左手" else "右手")+punchLabel(nextPunch)
        Follow.TARGET -> when{
            ready -> "$chargeText · 打移动靶"
            chargeText!=null -> "$chargeText · 盯住移动靶"
            followLeft<=.6f -> "亮金拳打靶心"
            else -> "$CHARGE_CUE · 追靶"
        }
        Follow.NONE -> ""
    }
}

