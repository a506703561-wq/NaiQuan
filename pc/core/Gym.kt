package dev.naiquan

/** Arena choice is orthogonal to the round and does not modify campaign IDs. */
internal object ArenaChoice {
    val labels=listOf("随关卡变化","黑金拳馆","雨夜巷口","云上礼堂","新宿街头")
    fun resolve(style:Int,level:Int)=when{
        style in 1..labels.lastIndex -> style
        level in 19..21 -> 4
        level in 7..12 -> 2
        level>=13 -> 3
        else -> 1
    }
    fun track(level:Int,match:Boolean,lobby:Boolean):String?=when {
        lobby -> "keys"
        !match -> null
        level==19 || level==20 -> "rain"
        level==22 -> "pulse"
        level==21 -> "sifeng"
        level in 1..18 -> "family"
        else -> null
    }
}

internal val focusNames=listOf("智能推荐","肚皮弹簧","奶蛙回旋","摇头晃脑")
internal const val CHARGE_POSTURE="按住鼠标左键或右键"
internal const val CHARGE_CUE="$CHARGE_POSTURE 0.3 秒"
internal val READ_DEMO_SECONDS=1.4f*readLessonMoves.size
internal const val RUSH_DEMO_SECONDS=FollowUp.RUSH_PREPARE+FollowUp.RUSH_SECONDS

internal fun readDemoDodge(progress:Float):Dodge {
    val index=(progress*readLessonMoves.size).toInt().coerceIn(0,readLessonMoves.lastIndex)
    return readLessonMoves[index].dodge
}

/** Share the live gold warning and both red target windows. */
internal fun rushDemoBeat(progress:Float):Int {
    val elapsed=progress*RUSH_DEMO_SECONDS
    return when{
        elapsed<FollowUp.RUSH_PREPARE -> 0
        elapsed<FollowUp.RUSH_PREPARE+FollowUp.RUSH_BEAT -> 1
        else -> 2
    }
}

/** IDs are save bits, never menu indices. Retired bits 9 through 11 stay reserved. */
internal enum class GymSkill(
    val id:Int,val title:String,val call:String,val example:String,val kind:String,
    val debut:Int,val focus:Int=-1,val clip:String="",val optional:Boolean=false
) {
    HEAVY(0,"重拳练习","长按鼠标 0.18 秒打勾拳，或蓄满 0.3 秒再松开","勾拳或蓄力拳命中，任意部位都算","FREE",1),
    GUARD(1,"绕过护架","它护住了脸，瞄准下方的肚皮","看护架  ›  找空当  ›  打肚皮","GUARD",1),
    RUSH(2,"瞄准连打","变红后 4 秒内打中 6 拳，同键也行，换靶继续累加","金圈预告 1.5 秒  ›  第一靶 2 秒  ›  第二靶 2 秒","BARRAGE",1),
    SPRING(3,"肚皮弹簧","直拳或摆拳起手，2 秒内接上勾拳","左刺拳  ›  右上勾  ·  左右可互换","FREE",2,0),
    CHAIN(4,"随机跟拳","按箭头打两拳，换手后至少有 2 秒","看左右键  ›  照箭头打  ›  换手接下一拳","SEQUENCE",1,clip="chain"),
    PRESS(5,"奶蛙回旋","上勾后 2 秒内接摆拳，同键也行，打头有加成","左上勾  ›  右摆拳  ·  左右可互换","FREE",3,1),
    SHAKE(6,"摇头晃脑","交替打三记摆拳，每拳间隔不超过 2 秒","左摆  ›  右摆  ›  左摆  ·  右手也可起手","FREE",4,2),
    ARMOR(7,"破解霸体","重拳打肚皮，或等金段按 Q 或侧闪","重拳打断  或  金段完美防守","ARMOR",1,clip="brace"),
    TARGET(8,"蓄力追靶","$CHARGE_CUE，亮金再打靶心","长按 0.3 秒  ›  跟住移动靶  ›  亮金后松开","TARGET",1,clip="focus"),
    ESCAPE(12,"眩晕脱困","交替按 A、D，或交替点击鼠标左右键","交替按 A、D  ›  累计 6 次  ›  解除眩晕","ESCAPE",1,optional=true),
    BREACH(13,"破域反击","从 4 点开始，按提示攒满 6 点，再用重拳打中任意部位","攒满 6 点  ›  3 秒内重拳破域","BREACH",21,optional=true),
    FINISH(14,"终结一拳","长按鼠标 0.3 秒，拳套亮金后松开","长按  ›  亮金  ›  松开出终结拳","FINISH",1,optional=true),
    READ(15,"红黄攻防","红圈直接打，左右键都行。黄圈按箭头闪避，合圈后松开","红圈打肚皮  ›  S 下闪  ›  A 或 D 侧闪","READ",1,optional=true);

    val mask get()=1 shl id
    // These are stationary targets. The real combo windows still apply,
    // but the player can reset their stance without replaying a demo.
    val selfPaced get()=kind=="FREE" || this==GUARD
    val duration get()=when{
        selfPaced || this==READ -> Float.POSITIVE_INFINITY
        this==BREACH -> 16f
        this==FINISH -> 10f
        this==ESCAPE -> 4f
        else -> 7f
    }
    companion object {
        // First-round pressure, counters and the charged opening already let
        // players encounter every follow-up. A later save may lack these bits.
        private val order=entries.filterNot{it.optional}.sortedBy{it.debut}
        fun pending(level:Int,done:Int)=order.count{it.debut<=level && done and it.mask==0}
        fun first(level:Int,done:Int):GymSkill?=order.firstOrNull{
            it.debut<=level && done and it.mask==0
        }
        fun known(done:Int,level:Int):Set<Punch> = buildSet {
            add(Punch.CROSS); add(Punch.JAB)
            // Only completed exercises enter randomized prompts. A skipped
            // exercise can always be learned later, regardless of campaign stars.
            val spin=done and PRESS.mask!=0 && level>=PRESS.debut
            if(spin || done and SPRING.mask!=0 && level>=SPRING.debut) add(Punch.UPPER)
            if(spin || done and SHAKE.mask!=0 && level>=SHAKE.debut) add(Punch.HOOK)
        }
    }
}

internal class SkillPractice(val skill:GymSkill,val manual:Boolean){
    var failures=0
        private set
    var time=0f
        private set
    var feedback=""
        private set
    var passed=false
        private set
    var wait=0f
        private set
    var showing=true
        private set
    private var seenFollow=false
    private var seenAttack=false
    internal var rings=false
        private set
    private var shownBeat=-1
    private var lastStrike:Strike?=null
    private var previousBeat=0
    private var correctionLeft=0f
    internal var correction:String?=null
        private set
    internal var attempt=0
        private set
    private val idle=Controls()
    val canSkip get()=failures>=3 && !passed
    val stage:String get()=when{
        showing -> "示范"
        passed -> if(manual)"已掌握 · 返回训练场" else "已掌握"
        canSkip -> "重试或跳过 · 以后可再练"
        wait>0f -> "准备再试"
        skill.selfPaced -> "可反复练习"
        else -> "第 ${failures+1} 次练习"
    }
    private val demoSeconds=when(skill){
        GymSkill.READ -> READ_DEMO_SECONDS
        GymSkill.RUSH -> RUSH_DEMO_SECONDS
        else -> 2.35f
    }
    internal val demoLeft get()=if(showing)(demoSeconds-time).coerceAtLeast(0f) else 0f
    val progress get()=if(showing)(time/demoSeconds).coerceAtMost(1f) else 1f
    val demoHint:String get()=when(skill){
        GymSkill.READ -> when(readDemoDodge(progress)){
            Dodge.NONE -> "红圈 · 任一键点击肚皮，不用蓄力"
            Dodge.DUCK -> "黄圈向下 · 按住 S，合圈后松开"
            Dodge.LEAN -> "黄圈横向 · 按住 A 或 D，合圈后松开"
        }
        GymSkill.GUARD -> when(shownBeat){
            1 -> "轻拳打肚皮，破韧条增长"
            2 -> "重拳压住护架也能削韧"
            else -> "轻拳打脸会被挡住"
        }
        GymSkill.ARMOR -> when{
            progress<.34f -> "有霸体，轻拳打不断"
            progress<.67f -> "来拳前用重拳打肚皮"
            else -> "也可等金段按 Q 或侧闪"
        }
        GymSkill.RUSH -> when(rushDemoBeat(progress)){
            0 -> "先看金圈 · 变红后 4 秒打满 6 拳"
            1 -> "同一圈能连打 · 命中一拳亮一段"
            else -> "2 秒换靶 · 接着打，进度保留"
        }
        GymSkill.CHAIN -> when{
            rings && progress<.34f -> "先看提示的左右键和拳路"
            rings && progress<.67f -> "按箭头打第一拳"
            rings -> "换手打第二拳，左右顺序可能变化"
            progress<.34f -> "完美格挡攒满破韧条，再命中"
            progress<.67f -> "完美闪避攒满破韧条，再暴击"
            else -> "看左右键，照箭头打两拳"
        }
        GymSkill.ESCAPE -> if(progress<.25f)"先按 A，再按 D" else "交替按 A、D 共 6 次"
        GymSkill.BREACH -> when{
            rings && progress<.34f->"普通拳打胸口红圈 · 加 2 点"
            progress<.34f->"格挡得 1 点，金段格挡得 2 点"
            progress<.67f->"满 6 点，勾拳或蓄力拳都行"
            else->"重拳打任意部位，脸颊金圈伤害更高"
        }
        GymSkill.FINISH -> when{
            progress<.34f->"瞄准奶蛙，按住左键或右键"
            progress<.67f->"长按 0.3 秒，等拳套亮金"
            else->"松开鼠标，打出终结拳"
        }
        GymSkill.HEAVY -> when{
            progress<.40f -> "勾拳 · 长按鼠标 0.18 秒后松开"
            progress<.72f -> "也可长按 0.3 秒 · 等拳套亮金"
            else -> "蓄力重拳 · 亮金后瞄准奶蛙松开"
        }
        GymSkill.SPRING -> if(progress<.34f)"左键点按直拳或长按摆拳" else "W + 长按右键上勾 · 左右可互换"
        GymSkill.PRESS -> if(progress<.34f)"W + 长按左键上勾" else "长按右键摆拳 · 打头有加成"
        GymSkill.SHAKE -> when{
            progress<.34f -> "左摆起手 · 也可先出右拳"
            progress<.67f -> "换右键长按出摆拳"
            else -> "再换左键长按出摆拳"
        }
        else -> skill.example
    }
    fun liveHint(f:Fight):String?=when{
        f.stiff>0f || f.stun>0f -> f.hint
        correction=="coach_beat_late" -> "间隔太久 · 从第 1 拳重来"
        else -> regularHint(f)
    }
    private fun regularHint(f:Fight):String?=when(skill){
        GymSkill.READ -> f.readCue().ifBlank{f.readFeedback.ifBlank{"松开按键 · 准备下一拍"}}
        GymSkill.HEAVY -> lastStrike?.let(::heavyHint)
        GymSkill.GUARD -> when{
            f.hitBlocked && f.hitPower>=2 -> "压架成功 · 换打肚皮"
            f.hitBlocked -> "被挡住了 · 鼠标向下瞄准肚皮"
            else -> null
        }
        GymSkill.SPRING -> if(f.comboStep>0)"长按配合 W 上勾 · 同键也可" else "直拳或摆拳起手 · 打肚皮有加成"
        GymSkill.PRESS -> when{
            f.comboStep==0 -> "任一手先上勾 · 再接摆拳"
            f.nextLeft==true -> "长按左键摆拳 · 打头有加成"
            f.nextLeft==false -> "长按右键摆拳 · 打头有加成"
            else -> "长按出摆拳 · 同键也能接"
        }
        GymSkill.SHAKE -> when{
            f.comboStep==0 -> "先长按出摆拳 · 任一手起步"
            f.nextLeft==true -> "换左键长按出摆拳"
            else -> "换右键长按出摆拳"
        }
        GymSkill.BREACH -> when{
            f.breach>0f -> "重拳打任意部位 · 金圈伤害更高"
            f.readRing!=null -> f.readCue()
            else -> null
        }
        GymSkill.ARMOR -> when{
            f.qte<=0f -> null
            f.qte<=f.perfectWindow -> "现在按 Q 或侧闪"
            else -> "重拳打肚皮，或等金段再防"
        }
        else -> null
    }
    fun reset(f:Fight) {
        attempt++
        rings=f.readRings
        if(canSkip)failures=0
        feedback="";time=0f;wait=0f;showing=true;seenFollow=false;seenAttack=false;passed=false
        f.focus=skill.focus
        shownBeat=-1;lastStrike=null
        previousBeat=0;correctionLeft=0f;correction=null
        f.drill(when(skill){
            GymSkill.GUARD,GymSkill.ARMOR -> skill.kind
            else -> "FREE"
        })
    }
    fun preview(f:Fight,dt:Float):Boolean{
        if(!showing)return false
        if(!dt.isFinite() || dt<=0f)return true
        time+=dt
        when(skill){
            GymSkill.GUARD -> {
                f.breakFeedback.tick(dt)
                val beat=(progress*3).toInt().coerceAtMost(2)
                if(beat!=shownBeat){
                    shownBeat=beat
                    f.previewGuardHit(if(beat==1)Part.BELLY else Part.HEAD,beat==2)
                }
            }
            GymSkill.ARMOR -> {
                // Hold the final example inside the very same gold window
                // as a real parry without resolving the demonstration hit.
                val left=f.qte-f.perfectWindow*.5f
                if(left>0f)f.step(minOf(dt,left),idle)
            }
            else -> Unit
        }
        if(time>=demoSeconds){
            showing=false;time=0f
            f.drill(skill.kind)
            seenFollow=f.follow!=Follow.NONE
            seenAttack=f.armored && f.qte>0
        }
        return true
    }
    fun score(f:Fight,input:Controls,dt:Float){
        if(!input.tracked || showing || wait>0f || dt<=0f || !dt.isFinite())return
        if(f.paused || f.resuming)return
        if(passed)return
        if(skill==GymSkill.HEAVY || skill==GymSkill.TARGET){
            input.strikes.lastOrNull()?.let{lastStrike=it}
        }
        time+=dt
        val wasAttack=seenAttack
        seenAttack=seenAttack || f.armored && f.qte>0
        seenFollow=seenFollow || f.follow!=Follow.NONE
        val followEnd=seenFollow && f.follow==Follow.NONE
        val success=when(skill){
            GymSkill.READ -> f.readCleared>=readLessonMoves.size
            GymSkill.ESCAPE -> f.shakes>=6
            GymSkill.BREACH -> f.breached
            GymSkill.FINISH -> f.phase!=Phase.FINISH && !f.autoFinisher
            GymSkill.HEAVY -> f.heavyDrillHit
            GymSkill.GUARD -> f.guardDrillHit
            GymSkill.ARMOR -> wasAttack && f.qte==0f && (f.interrupts>0 || f.lastPerfect)
            GymSkill.RUSH,GymSkill.CHAIN,GymSkill.TARGET -> followEnd && f.followWon
            else -> f.comboTime>0f && f.combo.startsWith(skill.title)
        }
        if(success){
            passed=true
            feedback=when(skill){
                GymSkill.READ -> "三拍全对 · 红打、黄闪"
                GymSkill.ESCAPE -> "交替 6 次 · 眩晕已解除"
                GymSkill.BREACH -> "已破域 · 重拳命中${f.hitPart.label}"
                GymSkill.FINISH -> "蓄力到位 · 终结拳打出"
                GymSkill.HEAVY -> if(f.chargedDrillHit)"蓄力重拳命中" else "勾拳重击命中"
                GymSkill.GUARD -> "绕过护架 · 破韧 ${f.breakValue.toInt()}/100"
                GymSkill.RUSH -> "红圈命中 ${f.followHits} 次"
                GymSkill.CHAIN -> "换手正确 · 连中两拳"
                GymSkill.TARGET -> "蓄满出拳 · 命中移动靶"
                GymSkill.ARMOR -> if(f.interrupts>0)"重拳打断霸体" else "完美防守 · 化解反扑"
                else -> "连招完成 · ${skill.title}"
            }
            wait=.95f
            return
        }
        // Coach a dropped beat without pausing the drill. A new opener
        // immediately replaces the correction with the next live hand.
        if(skill.focus>=0){
            val beat=f.comboStep
            correctionLeft-=dt
            if(beat>0 || correctionLeft<=0f || input.strikes.isNotEmpty())correction=null
            if(previousBeat>0 && beat==0 && input.strikes.isEmpty() && !input.pending){
                correction="coach_beat_late"
                correctionLeft=1.35f
            }
            previousBeat=beat
        }
        // The special situations own their deadlines, including a newly
        // opened three-second breach even on the final defensive beat.
        val attemptFailed=when(skill){
            GymSkill.READ -> f.readFailed
            GymSkill.RUSH,GymSkill.CHAIN,GymSkill.TARGET -> followEnd
            GymSkill.ESCAPE -> f.stun<=0f
            GymSkill.BREACH -> !f.domain || time>=skill.duration && f.breach<=0f && f.qte<=0f
            GymSkill.FINISH -> f.phase!=Phase.FINISH
            else -> time>=skill.duration && !input.pending
        }
        if(attemptFailed || skill==GymSkill.ARMOR && wasAttack && f.qte==0f){
            failures++
            wait=1.45f
            feedback=retryHint(f)
        }
    }
    private fun heavyHint(s:Strike)=when{
        s.part==null -> "挥空了 · 对准奶蛙再打"
        s.type==Punch.CHARGE -> "亮金后打中空当"
        s.heavy -> "重新瞄准奶蛙"
        else -> "普通拳 · 长按后松开出重拳"
    }

    // The next attempt can draw a different first hand and arrow. Never
    // carry the expired sequence's direction into the retry instruction.
    private fun retryHint(f:Fight):String=when(skill){
        GymSkill.READ -> f.readMistake.ifBlank{when(readLessonMoves.getOrNull(f.readCleared)?.dodge){
            Dodge.DUCK -> "黄圈向下 · 按住 S，拳过再松开"
            Dodge.LEAN -> "黄圈横向 · 按住 A 或 D，拳过再松开"
            else -> "红圈 · 任一键点击肚皮"
        }}
        GymSkill.ESCAPE -> "识别到 ${f.shakes}/6 · 交替按 A、D"
        GymSkill.BREACH -> when{
            f.domainEnergy>=6 -> "反击超时 · 满 6 点就打重拳"
            f.readRings -> "攒到 ${f.domainEnergy}/6 · 直接打胸口红圈"
            else -> "攒到 ${f.domainEnergy}/6 · 护到拳落下"
        }
        GymSkill.FINISH -> "终结拳未出 · 等亮金再松开"
        GymSkill.HEAVY -> lastStrike?.let(::heavyHint) ?: skill.call
        GymSkill.GUARD -> if(f.hitBlocked)"打脸被挡 · 换打肚皮" else "瞄准护架下方的肚皮"
        GymSkill.RUSH -> "命中 ${f.followHits}/${f.followGoal} · 看新红圈接着打，同键也行"
        GymSkill.CHAIN -> if(f.followHits>0)"首拳已中 · 第二拳换手跟箭头" else "先看左键或右键，再照箭头打"
        GymSkill.TARGET -> if(lastStrike?.type==Punch.CHARGE)"已蓄满 · 出拳时对准靶心" else "长按 0.3 秒 · 亮金再打靶"
        GymSkill.ARMOR -> when(f.cue){
            Cue.BLOCK -> "格挡早了 · 等金段再按 Q"
            Cue.DODGE -> "侧闪早了 · 等金段再按 A 或 D"
            else -> "金段按 Q，或先重击肚皮"
        }
        GymSkill.SPRING -> "直拳或摆拳后，长按配合 W 上勾"
        GymSkill.PRESS -> "先上勾，2 秒内长按出摆拳 · 同键也行"
        GymSkill.SHAKE -> "左右键交替 · 长按打三次摆拳"
    }
    fun advance(dt:Float):Boolean{wait=(wait-dt).coerceAtLeast(0f);return wait<=0f}
}

/** Short secondary hints only. The incoming move, counter and follow-up keep
 * their own controls and take priority over the opponent's stance. */
internal val Fight.rallyTip:String? get()=when {
    phase!=Phase.FIGHT || level==0 || drill.isNotEmpty() || paused || resuming || qte>0f || counter>0f ||
        follow!=Follow.NONE || flight>0f || stun>0f || stiff>0f || transforming ||
        rescue || taunting || domain || overtime -> null
    fakeRetreat -> "假撤 · 等它反扑再防守"
    weaving -> "它在侧闪 · 等站稳再打"
    feinting -> "它在佯动 · 收拳等来招"
    canDash -> "真撤 · 普通直拳免费追上"
    retreating && distance<.18f -> "还在近处 · 直拳截停"
    guardPart==Part.BELLY -> "它护住肚皮 · 换打脸颊"
    guardPart==Part.HEAD -> "它护住脸 · 打肚皮或重拳压架"
    guarding -> "它护住${guardPart?.label} · 换打肚皮"
    else -> null
}
