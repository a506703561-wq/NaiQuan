package dev.naiquan

/** One pause-card tip. Use only the stance and the move already shown to the
 * player, never the queued attack, the next transformation or a future unlock. */
internal fun Fight.opponentGuide(): String {
    // A ring requires exactly the action announced for this attack. In
    // particular, do not offer a generic dodge or a dash over a live cue.
    if (readRing != null) return readCue()
    if (rescue || guard == Guard.EITHER) return if (domainRescue)
        "绝境破域，按 Q 或 E 防守，挡一次再接重拳"
        else "绝境反击，按 Q 或 E 防守，挡一次就能回血"
    if (violetBeat > 0) return violetCue()
    if (level == 0 || drill.isNotEmpty() || phase != Phase.INTRO && phase != Phase.FIGHT) return ""
    val spot = opening?.label
    val guarded = guardPart
    val target = weakPhaseTarget
    return when {
        breach > 0f -> "重拳命中就能破域，打脸颊金圈伤害更高"
        ultimateCharging -> if (readRings) "恢复后直接打终极攻击的红圈，任一手都行"
            else "终极三拍，看盾牌按 Q 或 E，末拍完美格挡能蓄满"
        stun > 0f -> "交替按 A、D，再按 ${6 - shakes} 次就能解晕"
        stiff > 0f -> if (qte > stiff && guard != Guard.NONE)
            "耐力耗尽，恢复后${guard.label}挡住来拳" else "耐力耗尽，松开防守键等恢复"
        follow != Follow.NONE -> pursuitGuide()
        guard != Guard.NONE -> incomingGuide()
        willRebound -> if (readRings) "它要借围绳反扑，收拳等缩圈提示"
            else "它要借围绳反扑，收拳看护盾方向"
        flight > 0f -> "等它弹回来再打"
        bracedReturn -> "回场时能打伤它，破韧进度最多攒到 99。等它出招后再破韧"
        transforming && level == 21 -> "切换形态时打不中，先收拳准备防守"
        transforming -> "它变形时仍能打，瞄准没护住的部位"
        counter > 0f && spot != null -> when (breakGate) {
            Gate.BLOCK -> "反击命中就能破韧，打${spot}金圈"
            Gate.DODGE -> if (ranked) "打准${spot}金圈就能破韧" else "这次要暴击才破韧，打${spot}金圈"
            Gate.NONE -> counterPunch?.let { "用${it.label}打${spot}金圈" }
                ?: "抓住反击机会，打${spot}金圈"
        }
        taunting && spot != null -> "打${spot}金圈，打断它的嘲笑"
        domain -> if (readRings) "领域内也按缩圈提示行动，破域能量 $domainEnergy/6"
            else "格挡或抢打金圈，破域能量已攒 $domainEnergy/6"
        overtime -> "加时一击决胜，先看准没被护住的部位"
        enemyDazed -> "它还没回稳，趁机出拳打${weak?.label ?: "空当"}"
        target != null -> weakPhaseCue(target)
        rage >= 1f -> if (readRings) "它已暴怒，收拳看缩圈再应对" else "它已暴怒，收拳准备挡反扑"
        fakeRetreat -> "它在假撤，等它反扑时按提示防守"
        feinting -> "它在做假动作，先别追，看清再出拳"
        weaving -> "它正在侧闪，看准落点再打"
        canDash -> "点按鼠标，直拳自动追上，不耗能量"
        retreating && distance >= .18f -> "它退远了，等它靠近再出拳"
        guarded != null -> {
            val available = weak ?: Part.entries.first { it != guarded && it != armorPart }
            "它护住${guarded.label}，换打${available.label}或用重拳压架"
        }
        realmReady -> "蓄力重拳或双拳齐出，打空当触发破晓拳"
        aura > 0f -> "拳域还在，每拳都算重拳"
        stamina < 25f -> "白条快空了，松开防守键恢复耐力"
        breakValue >= 75f -> "它快失衡了，重拳打空当能加快破韧"
        level == 22 && foe == 1 -> "它会学你的习惯，试着换拳路和防守方式"
        else -> stanceGuide()
    }
}

private fun Fight.pursuitGuide(): String = when {
    follow == Follow.RUSH && rushComplete -> "6 拳已打满，收拳准备下一招"
    rushPreview != null -> "金圈变红后 4 秒打中 6 拳，换靶继续累加"
    followLeft <= 0f -> "先收拳，等最后一拳结算"
    !followReady -> "先收拳，等追打提示亮起再出拳"
    follow == Follow.RUSH -> "瞄准${ring?.label.orEmpty()}红圈，可用同一键连点，还差 ${(followGoal - followHits).coerceAtLeast(0)} 拳"
    follow == Follow.TARGET -> "长按鼠标，亮金后瞄准移动靶再松开"
    else -> "按提示换手，这次用" +
        (if (nextLeft == true) "左键" else "右键") + "打" + nextPunch?.label.orEmpty()
}

private fun Fight.incomingGuide(): String {
    val block = if (guard == Guard.BOTH) "按住 Q+E 双防" else guard.label
    val defense = if (dodge == Dodge.NONE) "不能闪，$block" else "${block}或${dodge.label}"
    if (windmillBeat >= 0) return "摇摆乱拳第${windmillBeat + 1}拍，$defense"
    if (ultimateIncoming) return "终极三拍，看盾牌按 Q 或 E，末拍完美格挡能蓄满"
    if (qte > perfectWindow) {
        if (armored) return "霸体，${armorHint}或$block"
        if (armorExposed) return "护甲移开了，抢打${opening?.label ?: "金圈"}或$block"
        if (guard == Guard.BOTH && level == 17) return "合抱会停顿，金段再$defense"
    }
    return when {
        ropeAttack -> "围绳反扑，$defense"
        rageAttack -> "暴怒反扑，$defense"
        chaos?.borrowed(move) == true -> "这是借招，$defense"
        domain -> "${block}攒破域能量，金段格挡加两点"
        guard == Guard.BOTH -> "两侧合抱，$defense"
        stamina < 20f && dodge != Dodge.NONE -> "耐力快空了，${dodge.label}躲开这一下"
        dodge == Dodge.NONE -> "这招不能闪，${block}保持到来拳落下"
        qte <= perfectWindow -> "$defense，保持到来拳落下"
        else -> "金段再$defense，保持到来拳落下"
    }
}

private fun Fight.stanceGuide(): String {
    val plate = armorPart
    if (plate != null && (armor < bout.armor || foe == 1)) {
        val punches = (armor + 2) / 3
        return "${plate.label}护甲剩 $armor 点，再打 $punches 记蓄力拳"
    }
    if (readRings) return when {
        chaos != null -> "借招也看缩圈，红圈直接打，黄圈闪避"
        foe == 3 -> "它弹起时看缩圈，红圈打标记，黄圈按箭头闪避"
        foe == 5 -> "比心是假动作，等缩圈出现再应对"
        foe == 9 -> "拍击前会停顿，看两圈何时合拢"
        foe == 11 -> "茈的第一拍出现红圈，直接打中就能打断连招"
        foe == 12 && level == 17 -> "合抱会停顿，看黄圈按 S 下闪，保持到合圈"
        foe == 12 -> "合抱时看黄圈按 S 下闪，保持到合圈"
        else -> "空当打${weak?.label ?: "露出的部位"}，来拳看缩圈，红打、黄闪"
    }
    if (chaos != null) return "它会穿插借招，按护盾方向格挡"
    return when (foe) {
        2 -> "它弹跳冲撞时向侧面闪，落地再反击"
        3 -> "它弹起时看左右盾，左按 Q，右按 E，双盾同时按"
        4 -> "侧闪避开飞扑，收拳提防它折返"
        5 -> "比心是假动作，看护盾出现再按键防守"
        6 -> "赫的推掌可以侧闪，按护盾方向也能挡"
        7 -> "摆拳可按 S 下闪，日蚀冲击按 Q+E 双防"
        8 -> "横扫按 S 下闪，俯冲按 A 或 D 侧闪"
        9 -> "拍击前会停顿，看准金段按 S 下闪"
        10 -> "苍会假撤，等它突袭时侧闪"
        11 -> "茈连打三拍，左右随机，左盾按 Q，右盾按 E"
        12 -> if (level == 17) "合抱有停顿，看金段再按 Q+E 双防"
            else "合抱时按住 Q+E 双防，也可按 S 下闪"
        else -> "趁它收拳打肚皮，来拳时按 Q 左防或 E 右防"
    }
}
