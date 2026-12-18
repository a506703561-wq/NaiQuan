package dev.naiquan

// All visual cues, audio beats and target positions share one simulation snapshot.
// Only the simulation thread calls this projection. Hit digits are consumed once.
private val surgeSound = mutableListOf<List<Any>>()
private val surgeScore = SurgeScore { tone, gain, rate, pan ->
    surgeSound.add(listOf(tone.name.lowercase(), gain, rate, pan))
}

private fun BossSurge.state(): Map<String, Any?> = mapOf(
    "kind" to kind, "title" to title, "age" to age,
    "retreating" to retreating, "retreatAge" to retreatAge,
    "windup" to windup, "charge" to charge, "progress" to progress,
    "releaseAge" to releaseAge, "finaleAge" to finaleAge, "settling" to settling,
    "failed" to failed, "outro" to outro, "side" to side, "guardSide" to guardSide,
    "beatProgress" to beatProgress, "answerAge" to answerAge, "resolved" to resolved,
    "successes" to successes, "lastSuccess" to lastSuccess, "lastHand" to lastHand,
    "echoImpactAge" to echoImpactAge, "playerShare" to playerShare,
    "ready" to ready, "index" to index, "beats" to beats,
    "interval" to interval, "span" to span, "depleted" to depleted, "passed" to passed,
    "prompt" to activePrompt, "splitting" to splitting,
    "chant" to if (kind == TrailBoss.ORBIT && !retreating) OrbitTiming.chant(age) else ""
)

internal fun fightState(f: Fight): Map<String, Any?> = with(f) {
    surgeSound.clear()
    surge?.let { surgeScore.advance(it, !paused && !resuming) }
    val digits = hitDigits.map { listOf(it.part, it.hp, it.shield, it.crit, it.practice) }
    hitDigits.clear()
    val teaching = level == 0 && drill.isEmpty()
    val campaign = !training && !teaching && trail == null && freeBoss == null &&
        chaos == null && level in Campaign.mainIds
    val attack = if (qte > 0f) (1f - qte / window.coerceAtLeast(.001f)).coerceIn(0f, 1f) else 0f
    mapOf(
        "fightId" to System.identityHashCode(f), "level" to level, "foe" to foe,
        "phase" to phase, "phaseTime" to phaseTime, "training" to training,
        "teaching" to teaching, "drill" to drill, "lesson" to lesson,
        "canSkip" to canSkip, "lessonCount" to lessonCount, "lessonRemaining" to lessonRemaining,
        "intro" to bout.intro, "introVariant" to introVariant, "introMood" to introMood,
        "won" to won, "ko" to ko, "resultReason" to resultReason, "time" to time,
        "overtime" to overtime, "score" to score, "enemyScore" to enemyScore,
        "goals" to if (campaign) listOf(goalText(bout.a), goalText(bout.b)) else emptyList<String>(),
        "floor" to trail?.node?.depth?.plus(1), "master" to (trail?.master == true),
        "boss" to bossLogic?.kind, "castIndex" to bossLogic?.castIndex, "split" to bossLogic?.split,
        "bossPhase" to bossLogic?.phase, "cracks" to bossLogic?.cracks,
        "echoRead" to bossLogic?.echoRead, "rikaAssist" to rikaAssist, "rikaCueId" to rikaCueId,
        "surge" to surge?.state(), "tones" to surgeSound.toList(),
        "hp" to hp, "maxHp" to maxHp, "enemyHp" to enemyHp, "maxEnemyHp" to maxEnemyHp,
        "shield" to (power?.shield ?: 0f), "foeShield" to foeShield,
        "effectId" to power?.serial, "effect" to power?.last,
        "stamina" to stamina, "energy" to energy, "aura" to aura, "realmReady" to realmReady,
        "canUnleash" to canUnleash, "armor" to armor, "armorPart" to armorPart,
        "maxArmor" to bout.armor, "altArmor" to (bout.base != Campaign[level].base),
        "armorExposed" to armorExposed, "armored" to armored, "armorHint" to armorHint,
        "guardPart" to guardPart, "guarding" to guarding, "guard" to guard, "dodge" to dodge,
        "guardingNow" to guardingNow, "slippingNow" to slippingNow, "move" to move,
        "qte" to qte, "window" to window, "perfectWindow" to perfectWindow, "threat" to attack,
        "side" to side, "distance" to distance, "flight" to flight, "hugProgress" to hugProgress,
        "domain" to domain, "domainEnergy" to domainEnergy, "breach" to breach,
        "rescue" to rescue, "ultimateCharging" to ultimateCharging, "ultimateIncoming" to ultimateIncoming,
        "freeze" to freeze, "enemyDazed" to enemyDazed, "counter" to counter,
        "counterPunch" to counterPunch, "breakGate" to breakGate, "breakLocked" to breakLocked,
        "follow" to follow, "followReady" to followReady, "followHits" to followHits,
        "followGoal" to followGoal, "followLeft" to followLeft, "followDuration" to followDuration,
        "rushComplete" to rushComplete, "rushPreview" to rushPreview, "rushProgress" to rushProgress,
        "barrageRising" to barrageRising, "barrageRise" to barrageRise,
        "barragePreview" to barragePreview, "barrageHits" to barrageHits,
        "allRings" to allRings, "finisherPower" to finisherPower,
        "barrageLeft" to barrageLeft, "finishLeft" to finishLeft,
        "swipeTarget" to swipeTarget, "ring" to ring, "ringIndex" to ringIndex, "ringTimeFraction" to ringTimeFraction,
        "targetFrom" to targetFrom, "targetTo" to targetTo, "targetT" to targetT,
        "nextPunch" to nextPunch, "nextLeft" to nextLeft, "combo" to combo,
        "comboStep" to comboStep, "comboTime" to comboTime, "comboAim" to comboAim,
        "comboTrack" to comboTrack, "comboLastMotion" to comboLastMotion,
        "comboRemaining" to comboRemaining, "opening" to opening, "openingFraction" to openingFraction,
        "weak" to weak, "weakPhaseTarget" to weakPhaseTarget, "rallyTip" to rallyTip,
        "readRings" to readRings, "readRing" to readRing, "readPart" to readPart,
        "readRemaining" to readRemaining, "readCommand" to readCommand,
        "readCorrection" to readCorrection, "readFeedback" to readFeedback,
        "readId" to readId, "readSuccess" to readSuccess, "readSuccessId" to readSuccessId,
        "readPerfect" to readPerfect, "lastPerfect" to lastPerfect,
        "canDash" to canDash, "dashTime" to dashTime, "dashHand" to dashHand,
        "tauntPart" to tauntPart, "tauntReaction" to tauntReaction, "taunting" to taunting,
        "transforming" to transforming, "transformProgress" to transformProgress, "switchTo" to switchTo,
        "windmillBeat" to windmillBeat, "violetBeat" to violetBeat, "rageAttack" to rageAttack,
        "ropeAttack" to ropeAttack, "rage" to rage, "mood" to mood, "moodVisible" to moodVisible,
        "moodRemaining" to moodRemaining, "stun" to stun, "shakes" to shakes, "stiff" to stiff,
        "breakValue" to breakValue, "resuming" to resuming, "resumeLeft" to resumeLeft,
        "anim" to anim, "flash" to flash, "cue" to cue, "cueId" to cueId,
        "hitId" to hitId, "hitPart" to hitPart, "hitType" to hitType, "hitMotion" to hitMotion,
        "hitPower" to hitPower, "hitBlocked" to hitBlocked, "hitCritical" to hitCritical,
        "hitArmor" to hitArmor, "hitNova" to hitNova, "punchLeft" to punchLeft,
        "playerHurtId" to playerHurtId, "playerBlockId" to playerBlockId,
        "playerBlockHands" to playerBlockHands, "playerBlockPerfect" to playerBlockPerfect,
        "playerHurtHands" to playerHurtHands, "whiffId" to whiffId, "digits" to digits
    )
}
