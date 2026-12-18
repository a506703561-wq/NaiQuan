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
        !guardingNow -> guard.label
        else -> "${side}防到位 · 保持到拳落下"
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
    if(rescue || guard==Guard.EITHER)return if(guardingNow)"按住防守键 · 等来拳落下" else "按 Q 或 E 防守"
    val beat=if(windmillBeat>=0)"第 ${windmillBeat+1} 拍 · " else ""
    if(slippingNow)return beat+if(dodge==Dodge.DUCK)"按住 S · 拳过再松开" else "按住 A 或 D · 拳过再松开"
    if(guardingNow)return beat+if(sideShields)"按住 Q+E · 保持到它收招" else "防守到位 · 保持到来拳落下"
    val block=when(guard){
        Guard.FRONT->"Q+E 双防"
        Guard.BOTH->"Q+E 双防"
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
    if(stiff>0f)return "耐力耗尽 · 松开防守键等恢复"
    if(flight>0f)return "击飞了 · 收拳等它弹回"
    if(lesson in 2..4){
        if(readRing!=null)return readCue()
        if(qte<=0f)return when(lesson){
            2->"等左侧来拳，再按 Q"
            3->"等横扫再按 S 下闪"
            else->"等直拳再按 A 或 D 侧闪"
        }
        if(lessonPoseReady)return when(lesson){
            2->"按住 Q · 保持到来拳落下"
            3->"按住 S · 拳过再松开"
            else->"按住 A 或 D · 拳过再松开"
        }
    }
    return when(lesson){
        0->"瞄准奶蛙，单击鼠标左键或右键"
        1->if(charged)"$chargeText · 打中奶蛙" else chargeText ?: CHARGE_CUE
        2->"按住 Q 左防"
        3->"按 S 下闪 · 躲过横扫"
        4->"按 A 或 D 侧闪"
        5->"打脸颊金圈 · 普通拳也行"
        else->if(charged)"$chargeText · 打肚皮" else chargeText ?: "按住鼠标键 · 亮金打肚皮"
    }
}
