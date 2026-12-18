package dev.naiquan

import kotlin.math.*
import kotlin.random.Random

/**
 * Single-round simulation. step receives REAL seconds. Only the match clock,
 * stamina, passive recovery and ordinary decision timer use scaled game seconds.
 * The renderer owns no hit, score or transition logic.
 */
class Fight internal constructor(
    val level:Int,
    val habits:IntArray=IntArray(16),
    seed:Int=Random.nextInt(),
    val training:Boolean=false,
    private val learnInTraining:Boolean=false,
    val chaos:ChaosRound?=null,
    val readRings:Boolean=false,
    val trail:TrailMatch?=null,
    internal val freeBoss:TrailBoss?=null
) {
    init{
        require(trail==null || !training && chaos==null && level==trail.node.level && level in 1..20)
        require(freeBoss==null || trail==null && chaos==null && level==freeBoss.level)
    }
    val bout = when {
        trail?.master==true -> Campaign[level].copy(name=trail.title,scene="抢店挑战 · 限时击倒",
            a=Goal(Stat.NONE),b=Goal(Stat.NONE))
        else -> chaos?.bout ?: Campaign[level]
    }
    // A rematch shares the boss's behaviour but has no expedition ticket,
    // equipment, rewards, difficulty multiplier or save settlement.
    private val bossSeed=trail?.seed ?: seed
    internal val bossLogic=(trail?.boss ?: freeBoss)?.let{TrailBossLogic(it,bossSeed)}
    internal val school=FrogStyle(this,disabled=bossLogic!=null)
    internal var surge:BossSurge?=null
        private set
    private var surgeUsed=false
    internal val power=trail?.let{TrailPower(it.build,readRings)}
    private val rogue=trail?.takeIf{it.rank>=0}?.let{RogueCombat(it,requireNotNull(power))}
    internal val ranked get()=rogue!=null
    internal var rogueBreaks=0;private set
    internal var rogueCounters=0;private set
    private var dodgeReply=false
    internal val rogueFlawless get()=rogue?.flawless ?: true
    internal val hitDigits=ArrayDeque<HitDigit>()
    val maxHp=trail?.build?.maxHp ?: 100
    val maxEnemyHp=trail?.maxEnemyHp ?: bout.health.toFloat()
    var foeShield=trail?.foeShield ?: 0f;private set
    private fun throughShield(damage:Float):Float{
        if(foeShield<=0f || overtime)return damage
        val absorbed=min(foeShield,damage)
        foeShield-=absorbed
        if(foeShield<=0f)rogue?.shieldBroken()
        return damage-absorbed
    }

    // A contact can hit both shields and HP or trigger the boss floor. Only
    // the resolved loss belongs on the HUD. Split contacts get separate digits.
    private fun digits(s:Strike,loss:Float,shield:Float,critical:Boolean){
        val part=s.part ?: return
        if(loss<=0f && shield<=0f)return
        if(hitDigits.size>=12)hitDigits.removeFirst()
        hitDigits.addLast(HitDigit(part,loss.roundToInt().coerceAtLeast(if(loss>0f)1 else 0),
            shield.roundToInt().coerceAtLeast(if(shield>0f)1 else 0),critical,training || teaching,s.mark))
    }

    private fun settleHit(s:Strike,damage:Float,shield:Float,critical:Boolean):Boolean{
        if(training || teaching){
            digits(s,damage,0f,critical)
            return false
        }
        val before=enemyHp
        val cast=damageFoe(damage)
        digits(s,before-enemyHp,shield,critical)
        return cast
    }

    private fun loseHealth(loss:Float){
        val remaining=max(0f,hp-loss)
        hp=rogue?.afterLoss(hp,remaining,maxHp) ?: remaining
    }
    internal val realm=PlayerRealm()
    private val rng=Random(seed)
    private val ai=Opponent(rng,level,allowHugs=!training && level>0,hugSeed=seed)
    private val chain=Chain()
    private val feet=Footwork()
    private val balance=Balance()
    internal val breakFeedback=BreakFeedback()
    private val resolveMeter=Resolve(bout)
    private val pursuit=FollowUp()
    private val style get()=Style[if(drill=="CHASE" || drill=="FEINT")10 else foe]
    private val temper=CombatTempo()
    private val character get()=if(level==22)Temperament.awakened else Temperament[foe]
    internal val mood get()=temper.mood
    internal val moodSerial get()=temper.serial
    internal val moodAge get()=temper.age
    internal val moodRemaining get()=temper.remaining
    internal val moodStyle get()=character.style
    internal val moodLabel get()=mood.label
    private val regularExchange get()=phase==Phase.FIGHT && routine && !transforming &&
        !taunting && flight<=0f && follow==Follow.NONE && breach<=0f && !declared
    internal val moodVisible get()=regularExchange && !paused && !resuming && !enemyDazed && guardable
    private val pressing get()=regularExchange && mood==Mood.ANGRY
    private val recovering get()=regularExchange && mood==Mood.WEAK
    private var pressureBeat=0
    private var weakComboLeft=0f
    internal val moodOpening:Part? get()=when{
        !recovering -> null
        weak!=null && weak!=armorPart -> weak
        guardPart!=Part.BELLY && armorPart!=Part.BELLY -> Part.BELLY
        guardPart!=Part.HEAD && armorPart!=Part.HEAD -> Part.HEAD
        else -> Part.CHEST
    }
    internal val moodAdvice get()=when(mood){
        Mood.NORMAL -> "看准空当 · 攻守兼顾"
        Mood.ANGRY -> "连攻将至 · 先防守"
        Mood.WEAK -> {
            val cover=guardPart
            val target=moodOpening ?: Part.CHEST
            if(cover!=null)"护住${cover.label} · 打${target.label}" else "趁空当 · 连击破韧"
        }
    }

    // Tick after contacts so the defence the player actually saw remains
    // authoritative for this frame. Never cut off an announced combo or a counter.
    private fun updateTempo(seconds:Float){
        if(!regularExchange || seconds<=0f || !guardable || enemyDazed || counter>0f ||
            !tracking || restoringGuard || fakeRetreat || trap || dashTime>0f)return
        weakComboLeft=(weakComboLeft-seconds).coerceAtLeast(0f)
        val clear=active==null && queue.isEmpty() && !ultimateCharging
        if(temper.step(seconds,character,clear,anger>=rageTime)){
            aiDefend=0f;nextPosture=null
            pressureBeat=0;weakComboLeft=0f
            when(mood){
                Mood.ANGRY -> {
                    feet.close()
                    // Reserve the spoken cue before the first ordinary attack.
                    aiWait=1.24f
                }
                Mood.WEAK -> {
                    feet.close()
                    aiWait=.86f
                }
                Mood.NORMAL -> aiWait=1.26f
            }
        }
        if(recovering && clear)temper.guard()?.takeIf{weakComboLeft<=0f}?.let{protect(it,character.hold)}
    }

    private var answer:Answer?=null
    private var pendingFollow=Follow.NONE
    private var breakAvailable=true
    private var specialOpening=false
    private var counterMove:Punch?=null
    private var counterWasDodge=false
    private var counterRage:Threat?=null
    private var rescueWindow=false
    private var posture:Part?=null
    private var nextPosture:Part?=null
    private var prevPart:Part?=null
    private var pressureHold=0f
    private var strikePause=.15f
    private var chaseCount=0
    private var trap=false
    private var defendedRound=true
    private val queue=ArrayDeque<Threat>()
    private val suspended=ArrayDeque<Threat>()
    private val stats=IntArray(Stat.entries.size)
    private var active:Threat?=null
    private val ringSequence=RingSequence(seed)
    private var announced:ReadRing?=null
    internal val readRing get()=if(active!=null && phase==Phase.FIGHT)announced else null
    internal val readPart get()=if(readRing==ReadRing.HIT)opening else null
    internal val readRemaining get()=if(readRing!=null)(qte/window.coerceAtLeast(.001f)).coerceIn(0f,1f) else 0f
    internal var readCommand="";private set
    internal var readId=0;private set
    internal var readSuccess:ReadRing?=null;private set
    internal var readSuccessId=0;private set
    internal var readPerfect=false;private set
    internal var readCleared=0;private set
    internal var readFailed=false;private set
    internal var readMistake="";private set
    private var correction=""
    private var correctionUntil=0f
    internal val readCorrection get()=if(readRing==ReadRing.HIT && clock<correctionUntil)correction else ""
    private var resultUntil=0f
    private var readResult=""
    internal val readFeedback get()=if(clock<resultUntil && readRing==null && phase==Phase.FIGHT)readResult else ""
    private var stance=if(level==21)6 else bout.form
    private var shift=0f
    private var nextForm=0
    private var aiWait=1.8f
    private var attackNo=0
    private var hugDelay=0f
    private var lastHugDelay=-1
    private var aiDefend=0f
    private var tauntTick=0f
    private var tauntBlocked=false
    private var reactedToTaunt=false
    private var tauntPose=0
    private var poseLeft=0f
    private var anger=0f
    private var immunity=0f
    private var lastShake=0
    private var recovery=0f
    private var saved=false
    private var lastChance=false
    private var domainUsed=false
    private var domainGroup=0
    private var dodgeBonus=false
    private var stunEnemy=0f
    private var pendingRebound=false
    // After a wall return, bank pressure until the first readable reply.
    // A player can keep hitting, but cannot juggle the awakened form forever.
    private var returningBoss=false
    internal val bracedReturn get()=returningBoss && (level==22 || bossLogic!=null) && routine && !training &&
        phase==Phase.FIGHT && active==null && counter<=0f && !taunting
    private var launchChain=0
    private var airTimeout=0f
    private var airLeft=0f
    private var teaseTimer=0f
    private var lost=0f
    var anim=0f; private set
    private var clock=0f
    private var declared=false
    private var targetMask=0
    private var lastRushRing=-1
    private var rushHold=0f
    internal val rushComplete get()=follow==Follow.RUSH && rushHold>0f
    internal var rushHitPulse=0f; private set
    internal val rushLitSegments:Int get(){
        val count=when {
            phase==Phase.BARRAGE -> barrageHits
            follow==Follow.RUSH -> followHits
            else -> 0
        }
        return rushSegmentsLit(count)
    }
    private var hitCounted=false
    private var heavyCritKO=false
    private var tracking=true
    private var streak=0
    private var lastContact=-1f
    private var tauntCount=0
    private var lessonTimer=0f
    private var lessonNote=""
    private var noteUntil=0f
    internal val lessonFeedback get()=lessonNote.takeIf{it.isNotBlank() && (canSkip || phaseTime<noteUntil)}
    internal val lessonRemaining get()=(LESSON_LIMIT-lessonTimer).coerceAtLeast(0f)
    private val damageHistory = ArrayDeque<Pair<Float,Float>>()
    private val lastPose=FloatArray(5){-1f}
    private val contactPose=FloatArray(3)
    private var lastGuard:Controls?=null
    private val rings=FollowUp.rushOrder()
    private var ringOrder=rings
    private val pressure get()=bout.tier.coerceAtMost(2)
    private val teaching get()=level==0 && drill.isEmpty()
    internal val dodgeLesson get()=teaching && lesson in 3..4
    internal val lessonPoseReady get()=teaching && when(lesson){
        2->guardingNow
        3,4->slippingNow
        else->false
    }
    private val guardable get()=stiff<=0f && stun<=0f
    private val holding get()=domain || overtime || rescue || surge!=null
    private val maxTaunt get()=4+pressure
    private val rageTime get()=when(foe){ 2,4,6,7,11->3f; 8,9,12->6f; else->4f }
    private val limit get()=if(level>=19)5 else 3
    // Only a queued partner of a landed blow can finish the same scoring combination.
    private var comboNext:Threat?=null
    private var precedingLost=false
    private val learnMoves get()=!training || learnInTraining
    private var firstSecret=false

    // Keep cosmetic choices independent of the opponent's random attack sequence.
    val introVariant=Random(seed xor 0x464F47).nextInt(3)
    var introMood=0; private set
    val firstSecretWin get()=firstSecret && declared && won
    fun prepareEntrance(previousWin:Boolean?,rare:Boolean,firstSecret:Boolean){
        if(phase!=Phase.INTRO)return
        this.firstSecret=firstSecret && level==22 && !training
        introMood=when{
            training || level==22 -> 0
            rare -> 2
            previousWin==true -> 1
            previousWin==false -> -1
            else -> 0
        }
    }

    var phase=Phase.INTRO; private set
    var phaseTime=0f; private set
    var foe:Int=stance
        private set(value){
            if(field==value)return
            // Preserve a full bar when a new stance needs a different number of seconds.
            val fraction=rage
            field=value
            anger=fraction*rageTime
        }
    var hp=trail?.hp?.toFloat() ?: 100f; private set
    var enemyHp=maxEnemyHp; private set
    var stamina=100f; private set
    var energy=0; private set
    var aura=0f; private set
    var armor=bout.armor; private set
    var time=bout.duration; private set
    // Use the same slowed ring clock as timed stars. The tiebreak can also
    // begin on a double KO while there is still time on the regulation clock.
    private var extraTime=0f
    val clearCentis:Int get()=((if(overtime)extraTime else bout.duration-time)*100f)
        .roundToInt().coerceAtLeast(0)
    var score=0; private set
    var enemyScore=0; private set
    var won=false; private set
    var ko=false; private set
    var stars=0; private set
    var cue=Cue.NONE; private set
    var cueId=0; private set
    var hitId=0; private set
    // Capture the real defensive contact before teaching, rescue or guard break
    // can replace the cue. A covered face uses both gloves, even for a side hit.
    internal var playerBlockId=0; private set
    internal var playerBlockHands=0; private set
    internal var playerBlockPerfect=false; private set
    internal var playerHurtId=0; private set
    internal var playerHurtHands=0; private set
    internal var whiffId=0; private set
    internal var autoFinisher=false; private set
    internal var heavyDrillHit=false; private set
    internal var hitNaturalHeavy=false; private set
    internal var chargedDrillHit=false; private set
    internal var guardDrillHit=false; private set
    // Dispatch each valid contact, including multiple strikes on a single tracking frame.
    var onImpact: ((Part, Punch, Int, Int) -> Unit)? = null
    var onCue: ((Cue) -> Unit)? = null
    internal var onShakeCount: ((Int) -> Unit)? = null
    var hitPart=Part.BELLY; private set
    internal var hitPartner:Strike?=null; private set
    internal var hitMark:Strike.Mark?=null; private set
    var hitType=Punch.JAB; private set
    internal var hitMotion=Punch.JAB; private set
    var hitPower=0; private set
    var freeze=0f; private set
    var domain=false; private set
    var domainEnergy=0; private set
    var breach=0f; private set
    var rescue=false; private set
    var overtime=false; private set
    var qte=0f; private set
    var window=bout.window; private set
    var counter=0f; private set
    var opening:Part?=null; private set
    var stun=0f; private set
    var shakes=0; private set
    var stiff=0f; private set
    var barrageHits=0; private set
    var lesson=0; private set
    var failures=0; private set
    var flash=""; private set
    var combo=""; private set
    var comboTime=0f; private set
    internal var comboLeft=true; private set
    var punchLeft=true; private set
    var lastPerfect=false; private set
    var resultReason=""; private set
    var focus=-1
    var taught:Set<Punch> = Punch.entries.toSet()
    var drill=""; private set
    var hitBlocked=false; private set
    var hitArmor=false; private set
    var hitCritical:Boolean=false; private set
    var hitNova:Boolean=false; private set
    val realmReady get()=phase==Phase.FIGHT && aura>0f && !realm.spent
    val resolved:Boolean get()=declared
    val canUnleash:Boolean get()=energy>=100 && phase==Phase.FIGHT && canDefend && !resuming && !holding &&
        !teaching && !transforming && flight==0f && !taunting && active==null && dashTime<=0f && dashHand==0 &&
        drill.isEmpty() && aura<=0f && follow==Follow.NONE
    var dashTime=0f; private set
    var dashHand=0; private set
    var dashLanded=false; private set
    // A retreat is a game action. A boundary can shorten its rendered path
    // without shortening the opportunity to answer that action.
    internal val preparingDash get()=phase==Phase.FIGHT && !teaching && !holding && guardable && !taunting &&
        active==null && !transforming && follow==Follow.NONE && flight==0f && counter<=0f &&
        !trap && dashTime<=0f && distance in 0.18f..0.45f && feet.retreating && !feet.fake
    val canDash get()=preparingDash && !paused && !resuming
    internal val dashGap get()=if(canDash)distance else 0f
    val distance get()=feet.gap
    val side get()=feet.side
    val retreating get()=feet.retreating
    val fakeRetreat get()=feet.fake
    val weaving get()=feet.weaving
    val feinting get()=feet.feinting
    val armored get()=answer!=null
    val armorHint get()=if(armored && readRing!=null)readCommand else answer?.label.orEmpty()
    val breakValue get()=balance.value
    val breakLocked get()=armored && breakValue>=99f
    internal val breakGate get()=balance.gate
    internal val showBreak get()=phase==Phase.FIGHT && !paused && (routine || drill=="GUARD")
    internal val breakGainId get()=breakFeedback.gainId
    internal val breakGainAmount get()=breakFeedback.amount
    internal val breakGainAge get()=breakFeedback.gainAge
    internal val breakGainPart get()=breakFeedback.part
    internal val breakStartId get()=breakFeedback.startId
    internal val breakStartAge get()=breakFeedback.startAge
    val guardPart get()=if(aiDefend>0f)posture else null
    fun blocks(part:Part)=guardPart==part
    val interrupts get()=stats[Stat.INTERRUPT.ordinal]
    internal val breached get()=stats[Stat.DOMAIN.ordinal]>0
    val follow get()=pursuit.mode
    val followReady get()=pursuit.ready && !rushComplete
    internal val rushPreview get()=pursuit.previewPart
    internal val rushProgress get()=pursuit.previewProgress
    val followLeft get()=pursuit.left
    val followDuration get()=pursuit.duration
    val followHits get()=pursuit.hits
    val followGoal get()=pursuit.goal
    val followWon get()=pursuit.won
    private var missedRing=-1
    internal val followCorrection get()=flash.takeIf{
        followReady && cue==Cue.MISS && anim>0f && (follow!=Follow.RUSH || missedRing==ringIndex)
    }
    internal val barrageMiss get()=phase==Phase.BARRAGE && cue==Cue.MISS && anim>0f && missedRing==ringIndex
    val targetFrom get()=pursuit.from
    val targetTo get()=pursuit.to
    val targetT get()=pursuit.fraction
    val counterPunch get()=if(counter>0f && breakAvailable)counterMove else null
    val crack get()=if(specialOpening && active!=null && breakAvailable)opening else null
    val answerHand get()=answer?.left
    val answerHeavy get()=answer?.heavy==true
    private val nextDirection get()=when(nextLeft){true->"左键";false->"右键";else->""}+punchLabel(nextPunch,nextLeft)
    private val routine get()=!teaching && !holding && drill.isEmpty()
    val rage:Float get()=(anger/rageTime).coerceIn(0f,1f)
    val guard get()=active?.guard ?: Guard.NONE
    // Read the last measured pose for the cue. Only resolve() judges the strike.
    internal val guardingNow get()=active!=null && readRing==null &&
        canDefend && !resuming && !restoringGuard &&
        lastGuard?.let{validBlock(it,guard)}==true
    internal val slippingNow get()=active!=null && (readRing==null || readRing==ReadRing.EVADE) &&
        canDefend && !resuming && !restoringGuard && !rescue &&
        lastGuard?.let{validSlip(it,dodge)}==true
    private fun validBlock(c:Controls,direction:Guard)=!c.taunt && (c.cover || when(direction){
        Guard.LEFT->c.leftGuard
        Guard.RIGHT->c.rightGuard
        Guard.BOTH->c.leftGuard && c.rightGuard
        Guard.EITHER->c.leftGuard || c.rightGuard
        else->false
    })
    private fun validSlip(c:Controls,move:Dodge)=!c.taunt && when(move){
        Dodge.NONE->false
        Dodge.DUCK->c.duck
        Dodge.LEAN->c.lean
    }
    val dodge get()=active?.dodge ?: Dodge.NONE
    val move get()=active?.label ?: ""
    internal val rikaAssist get()=qte>0f && bossLogic?.rikaAssist==true
    internal var rikaCueId=0;private set
    val windmillBeat get()=active?.windmillBeat ?: -1
    val violetBeat get()=active?.violetBeat ?: 0
    internal var violetCueId=0; private set
    val ropeAttack get()=active?.rope==true
    val rageAttack get()=active?.rage==true
    val domainRescue get()=rescue && lastChance
    internal val domainDodgePoint get()=domain && counter>0f && dodgeBonus
    internal val ultimateIncoming get()=domain && active?.ultimate==true
    internal val nextShakeHigh get()=if(lastShake<0)1 else -1
    internal val shakeCue get()=if(nextShakeHigh<0)"按 A 或单击左键" else "按 D 或单击右键"
    val rescueCounter get()=counter>0f && rescueWindow
    val enemyDazed get()=stunEnemy>0f && phase==Phase.FIGHT
    val switchTo get()=if(transforming)nextForm else 0
    val transformProgress get()=if(!transforming)0f else
        (1f-shift/(if(level==21)1f else .48f)).coerceIn(0f,1f)
    val ultimateCharging get()=domain && domainGroup==3 && domainEnergy<6 && !rescue &&
        stiff>0f && active==null && queue.isEmpty() && breach<=0f
    val ultimateCharge get()=if(ultimateCharging)(1f-stiff/BREAK_TIME).coerceIn(0f,1f) else 0f
    val tauntPart get()=if(taunting)opening else null
    val tauntReaction get()=if(phase==Phase.FIGHT && poseLeft>0f && active==null && !taunting && routine &&
        !transforming && counter<=0f && airLeft<=0f && stunEnemy<=0f && follow==Follow.NONE)tauntPose else 0
    val hugProgress:Float get(){
        if(active?.hug!=true)return 0f
        val motion=(window-hugDelay).coerceAtLeast(.01f)
        val elapsed=window-qte
        // Freeze at the open-arm pose. The closing motion keeps its full reaction time.
        val held=(elapsed-motion*.55f).coerceIn(0f,hugDelay)
        return ((elapsed-held)/motion).coerceIn(0f,1f)
    }
    val flight get()=if(airLeft>0f) (1f-airLeft/AIR).coerceIn(.001f,1f) else 0f
    val willRebound get()=pendingRebound && airLeft>0f
    val openingTime get()=when {
        opening==null -> 0f
        taunting -> max(0f,maxTaunt-teaseTimer)
        breach>0 -> breach
        counter>0 -> counter
        else -> qte
    }
    val openingFraction:Float get(){
        val duration=when{
            taunting -> maxTaunt.toFloat()
            breach>0f -> 3f
            counter>0f -> if(counterWasDodge)1.5f else 1.2f
            else -> window
        }
        return (openingTime/duration.coerceAtLeast(.001f)).coerceIn(0f,1f)
    }
    val armorPart get()=if(armor>0) bout.base else null
    val armorExposed get()=active!=null && opening!=null && opening==armorPart
    private val fixedWeak:Part? get()=when{
        phase!=Phase.FIGHT || armor>0 || teaseTimer>0f || follow!=Follow.NONE -> null
        teaching && lesson!=6 -> null
        level==21 && stance==6 -> Part.LEFT
        level==21 && stance==10 -> Part.RIGHT
        else -> bout.base
    }
    // Do not put the weak-point marker through a guarding arm. A delayed impact
    // still resolves against the posture recorded at the original contact.
    val weak:Part? get()=fixedWeak?.takeUnless{blocks(it)}
    // Recommendations and in-attack bonus prompts must agree. Explicit drills
    // can cue an unlearned move, and recognition itself remains unrestricted.
    private fun learnedHint(punch:Punch?)=punch?.takeIf{it in taught || chain.chosen(focus,it)}
    val nextPunch get()=when {
        follow!=Follow.NONE -> pursuit.punch
        teaching || drill.isNotEmpty() && focus<0 -> null
        phase!=Phase.FIGHT || active!=null || !guardable || taunting || flight>0 -> null
        holding || breach>0f || transforming || dashHand!=0 || dashTime>0f -> null
        retreating && distance>=.18f || fakeRetreat || weaving || feinting -> null
        counter>0f -> counterPunch.takeIf{breakGate==Gate.NONE}
        else -> learnedHint(chain.suggest(focus))
    }
    val nextLeft get()=when {
        follow!=Follow.NONE -> pursuit.hand
        nextPunch==null || counterPunch!=null -> null
        else -> chain.suggestLeft(focus)
    }
    internal val comboTrack get()=chain.track(focus)
    internal val comboStep get()=chain.progress(comboTrack)
    internal val comboRemaining get()=chain.remaining(comboTrack)
    internal val comboLastLeft get()=chain.lastLeft
    internal val comboLastMotion get()=chain.lastMotion
    val comboAim:Part? get()=if(nextPunch!=null && counter<=0f && follow==Follow.NONE &&
        !taunting && active==null && phase==Phase.FIGHT)chain.bonusAim(focus) else null
    val taunting get()=teaseTimer>0
    val transforming get()=shift>0
    val guarding get()=guardPart!=null
    // The arena opts in to its airborne presentation. A timed ring only
    // exists after the opponent has arrived at the overhead target.
    private var flightIntro=false
    private var riseLeft=0f
    internal fun prepareFinisherFlight() { flightIntro=true }
    internal val barragePreview get()=if(barrageRising)ringOrder.first() else null
    internal val barrageRising get()=phase==Phase.BARRAGE && riseLeft>0f
    internal val barrageRise get()=if(phase==Phase.BARRAGE)1f-riseLeft/RISE_TIME else 0f
    val barrageDuration get()=limit*AIR_BEAT
    val barrageLeft get()=if(phase==Phase.BARRAGE)(barrageDuration-phaseTime).coerceAtLeast(0f) else 0f
    val ringIndex get()=when {
        barrageRising -> -1
        barrageLeft>0f -> (phaseTime/AIR_BEAT).toInt()
        rushComplete -> lastRushRing
        else -> pursuit.index
    }
    internal val ringTimeFraction get()=when {
        ringIndex<0 || rushComplete -> 0f
        phase==Phase.BARRAGE -> ringIndex+1f-phaseTime/AIR_BEAT
        else -> ringIndex+1f-pursuit.elapsed/FollowUp.RUSH_BEAT
    }.coerceIn(0f,1f)
    val ring get()=if(follow==Follow.TARGET)pursuit.spot else ringOrder.getOrNull(ringIndex)
    val allRings get()=targetMask==(1 shl limit)-1
    val finisherRingCount get()=limit
    fun finisherRing(index:Int)=ringOrder[index]
    val finisherPower get()=1f + ln(1f + barrageHits)*.27f
    val allowAuto get()=!training && phase==Phase.FINISH && lost>=5f
    val finishLeft get()=if(phase==Phase.FINISH)(FINISH_TIME-phaseTime).coerceAtLeast(0f) else 0f
    val perfectWindow get()=PERFECT
    val canDefend get()=guardable && !paused
    var resumeLeft=0f; private set
    val resuming get()=resumeLeft>0f
    internal var masterEntering=false
        private set
    internal val restoringGuard get()=precedingLost && phase==Phase.FIGHT
    val canSkip get()=teaching && failures>=3 && phase==Phase.FIGHT
    val paused get()=!tracking && (phase==Phase.FIGHT || phase==Phase.FINISH)
    val hits get()=stats[Stat.HIT.ordinal]
    val crits get()=stats[Stat.CRIT.ordinal]
    val parries get()=stats[Stat.PARRY.ordinal]
    val earnedPerfect get()=parries>0 || stats[Stat.EVADE.ordinal]>0
    val launches get()=stats[Stat.LAUNCH.ordinal]
    val lessonCount get()=lessons.size
    val hint:String get() = when {
        phase==Phase.INTRO -> bout.scene + "  ·  " + bout.name
        paused -> "对战已暂停"
        resuming -> "准备继续" + if(guard!=Guard.NONE)" · "+guard.label else ""
        barrageRising -> "准备连打 · 等红圈出现"
        phase==Phase.BARRAGE -> if(ring==null)"收拳" else "瞄准${ring?.label} · 连打 ×$barrageHits"
        phase==Phase.FINISH -> "$CHARGE_POSTURE 0.3 秒 · 亮金松开出终结拳"
        phase==Phase.IMPACT -> if(allRings)"金色爆发" else "终结一拳"
        phase==Phase.VICTORY || phase==Phase.RESULT -> resultReason
        rushComplete -> "六段全亮 · 连打成功"
        follow!=Follow.NONE -> pursuit.hint
        canSkip -> "再试或按 Enter 跳过本项"
        teaching -> "${lesson+1}/$lessonCount  ${lessons.getOrNull(lesson).orEmpty()}"
        rescue -> if(lastChance)"按 Q 或 E · 挡住后接重拳" else "按 Q 或 E · 挡住就能回血"
        breach>0 -> "重拳打任意部位破域 · 金圈更强"
        ultimateCharging -> if(readRings)"终极攻击蓄力中 · 恢复后打红圈" else "终极攻击蓄力中 · 恢复后看左右连挡三拍"
        stun>0 -> "交替按 A、D 挣脱  $shakes/6"
        stiff>0 -> "防御耗尽 · "+(ceil(stiff*10).toInt()/10f)+" 秒恢复"
        taunting -> "打断嘲讽 · 瞄准${opening?.label}"
        readRing!=null -> readCue()
        violetBeat>0 -> "$violetBeat/3 · ${guard.label} · "+if(guardingNow)"保持到落拳" else "按住对应防守键"
        active!=null -> "${guard.label} / ${dodge.label}" + when {
            armored -> if(breakLocked)" · 锁定 $armorHint" else " · $armorHint"
            crack!=null -> if(qte>=.8f)" · 蓄力打${crack?.label}" else " · 看盾防守"
            routine && breakAvailable && chain.bonusAt(opening) && learnedHint(chain.next)!=null ->
                " · ${punchLabel(chain.next)}破韧"
            else -> " · $move"
        }
        flight>0 -> if(pendingRebound)"先收拳 · 小心反扑" else "收拳等它弹回"
        bracedReturn && guardPart==Part.BELLY -> "回场护腹 · 可打胸口"
        transforming -> if(level==22)"正在模仿 · 可抢先出拳" else "术式切换 · 先收拳"
        counter>0 -> when(balance.gate){
            Gate.BLOCK -> "打中空当就能破韧"
            Gate.DODGE -> if(ranked)"打准${opening?.label}金圈就能破韧" else "打${opening?.label}金圈，暴击就能破韧"
            else -> if(counterPunch==null)"反击 · ${opening?.label}" else "${punchLabel(counterPunch)}打${opening?.label}"
        }
        domain -> if(readRings)"打断红圈或完美闪避黄圈攒点" else "格挡、打断或完美闪避攒点"
        overtime -> "突然死亡 · 一击决胜"
        fakeRetreat -> "假撤 · 等反扑再防守"
        chain.running && nextPunch!=null -> nextDirection
        aura>0 -> realm.hint(aura)
        anim>0 -> flash
        canDash -> "真撤 · 直拳追上"
        nextPunch!=null -> nextDirection
        guarding -> "护住${guardPart?.label} · 换个部位"
        else -> if(armor>0)"破甲 · ${bout.base.label}" else "弱点 · ${weak?.label}"
    }

    private fun event(sound:Cue,text:String="") {
        cue=sound;cueId++
        if(text.isNotBlank()){ flash=text; anim=.65f }
        onCue?.invoke(sound)
    }
    private fun transition(to:Phase) { phase=to;phaseTime=0f; lost=0f }
    private fun inc(stat:Stat) { stats[stat.ordinal]++ }
    private fun add(n:Int){ energy=min(100,energy+n) }
    private fun met(g:Goal):Boolean=when(g.stat){
        Stat.NONE->false
        Stat.FAST->won && g.withinTime(clearCentis)
        Stat.SCORE->stats[Stat.SCORE.ordinal]>=g.count
        else->stats[g.stat.ordinal]>=g.count
    }
    fun goalText(goal:Goal)=goal.progress(
        if(goal.stat==Stat.SCORE && !resolved)score else stats[goal.stat.ordinal],clearCentis,resolved,won)
    private fun grade(){
        if(declared)return
        stats[Stat.SCORE.ordinal]=score
        if(level in Campaign.mainIds && !training && freeBoss==null && rogue==null){
            stars=(if(won)1 else 0) or (if(met(bout.a))2 else 0) or (if(met(bout.b))4 else 0)
        }
    }
    fun unleash():Boolean{
        if(!canUnleash)return false
        realm.open()
        energy=0;aura=5f;event(Cue.BURST,"拳域展开")
        return true
    }
    fun skipLesson(){ if(canSkip)advanceLesson(skipped=true) }
    fun retryLesson(){
        if(!canSkip)return
        failures=0;lessonTimer=0f;aiWait=.8f;lessonNote="";anim=0f
    }
    fun finishNow(){ if(allowAuto) finish() }

    /** Manual resume is separate from a lost sample. The view can settle on
     * fresh poses before the current attack or counter starts ticking again. */
    internal fun resumeInput(){
        if(phase==Phase.FIGHT || phase==Phase.FINISH || phase==Phase.BARRAGE){
            surge?.interruptPose()
            masterEntering=false
            resumeLeft=.55f
            precedingLost=true
            dashHand=0
        }
    }

    private fun whiff(){
        whiffId++
        event(Cue.MISS)
    }

    private fun advanceLesson(skipped:Boolean=false){
        lesson++;failures=0;lessonTimer=0f;aiWait=1f
        lessonNote=if(skipped)"已跳过上项" else "上项完成"
        noteUntil=phaseTime+.85f
        active=null;opening=null;qte=0f;counter=0f;airLeft=0f
        queue.clear();stamina=100f;stiff=0f
        if(lesson==lessonCount) conclude(true,"训练完成") else event(Cue.LESSON,lessonNote)
    }
    private fun missedLesson(reason:String){
        failures++;lessonTimer=0f;aiWait=.75f
        lessonNote=reason
        noteUntil=phaseTime+1.65f
        if(canSkip){
            active=null;answer=null;opening=null;qte=0f;counter=0f
            queue.clear();stamina=100f;stiff=0f;recovery=0f
            lastPose.fill(-2f)
        }
        event(Cue.MISS,reason)
    }

    /** A drill never awards medals. Live practice can contribute hand habits. */
    fun drill(kind:String) {
        if(!training)return
        hitDigits.clear()
        drill=kind
        readCleared=0;readFailed=false;readMistake=""
        announced=null;readCommand="";correctionUntil=0f;resultUntil=0f
        transition(Phase.FIGHT)
        domain=false;domainEnergy=0;domainGroup=0;breach=0f;dodgeBonus=false
        autoFinisher=false;shakes=0;lastShake=0;resumeLeft=0f
        resetRally()
        queue.clear();active=null;opening=null;airLeft=0f;qte=0f;counter=0f;shift=0f
        freeze=0f;stun=0f;stiff=0f;stunEnemy=0f;teaseTimer=0f;stamina=100f
        pendingRebound=false;armor=0;dashTime=0f;dashHand=0
        dashLanded=false
        heavyDrillHit=false;chargedDrillHit=false;guardDrillHit=false
        hitBlocked=false;hitArmor=false;hitCritical=false;hitNova=false;strikePause=.15f;lastContact=-1f
        temper.reset()
        precedingLost=false;tracking=true;tauntTick=0f;anger=0f
        energy=0;aura=0f;lastPerfect=false;lastPose.fill(-1f);lastGuard=null
        time=bout.duration;score=0;enemyScore=0;stats.fill(0);combo="";comboTime=0f
        declared=false;damageHistory.clear();anim=0f;tauntBlocked=false;aiWait=Float.POSITIVE_INFINITY
        when(kind){
            "READ" -> start(readLessonMoves.first(),false)
            "ESCAPE" -> {
                beginTease()
                stun=GymSkill.ESCAPE.duration
            }
            "BREACH" -> {
                stance=11;foe=stance
                domain=true;domainEnergy=4;aiWait=.65f
                event(Cue.DOMAIN,if(readRings)"打胸口红圈攒满 6 点" else "格挡攒满 6 点")
            }
            "FINISH" -> transition(Phase.FINISH)
            "BARRAGE" -> beginFollow(Follow.RUSH)
            "SEQUENCE" -> beginFollow(Follow.SEQUENCE)
            "TARGET" -> beginFollow(Follow.TARGET)
            "CHASE","FEINT" -> feet.back(bluff=kind=="FEINT",delay=0f)
            "GUARD" -> protect(Part.HEAD,Float.POSITIVE_INFINITY)
            "ARMOR" -> start(Threat("霸体反扑",Guard.LEFT,Dodge.LEAN,5,Part.BELLY),true)
        }
    }

    /** The guard lesson shows contact and meter feedback without recording a player's punch. */
    internal fun previewGuardHit(part:Part,heavy:Boolean){
        if(!training || drill!="GUARD")return
        val blocked=blocks(part)
        val before=breakValue
        balance.attack(blocked,heavy,false,part==weak,true,false,false)
        breakFeedback.attack(before,breakValue,part,blocked,heavy,false,part==weak)
        impact(Strike(Punch.CROSS,part,!heavy,heavy),if(heavy)2 else 1,blocked)
        event(if(blocked)Cue.BLOCK else if(heavy)Cue.HEAVY else Cue.HIT)
    }

    private fun resetRally() {
        breakFeedback.reset()
        pendingFollow=Follow.NONE;pursuit.stop();balance.reset();feet.reset();chain.reset()
        ringOrder=rings;resolveMeter.consume();answer=null;counterMove=null;counterRage=null;suspended.clear()
        chaseCount=0;trap=false;aiDefend=0f;breakAvailable=true
        pressureHold=0f;streak=0;prevPart=null;nextPosture=null;specialOpening=false
        comboNext=null;rescueWindow=false;reactedToTaunt=false;poseLeft=0f
    }

    private fun beginFollow(kind:Follow){
        // Only a committed break can collapse the stance. Practice can start
        // inside the follow-up with zero pressure and no preceding impact.
        if(pendingFollow!=Follow.NONE){
            breakFeedback.begin(breakValue)
            rogue?.beginPursuit()
        }
        pendingFollow=Follow.NONE
        // Foe cannot attack during the break. Scheduled rope/rage responses survive it.
        if(active?.rage==true)consumeRage()
        queue.removeAll{!it.rope && !it.rage}
        active=null;answer=null;opening=null;counter=0f;qte=0f;teaseTimer=0f
        dodgeBonus=false;aiDefend=0f;airLeft=0f;pendingRebound=false
        chain.reset();comboTime=0f;streak=0;chaseCount=0;trap=false
        feet.plant();freeze=0f;pressureHold=0f
        if(level==22){foe=1;nextForm=0;shift=0f}
        ringOrder=FollowUp.rushOrder(armorPart)
        rushHold=0f;lastRushRing=-1;rushHitPulse=0f
        pursuit.begin(kind,level,drill.isNotEmpty(),armorPart,taught,rng,ringOrder.first())
        event(Cue.BREAK,if(drill.isEmpty())"奶蛙破韧" else "准备追打")
    }

    private fun followStep(dt:Float,c:Controls) {
        // Keep the sixth wedge visible before launch, without opening a
        // seventh scoring frame or allowing the deadline to undo success.
        if(rushComplete){
            rushHold=(rushHold-dt).coerceAtLeast(0f)
            if(rushHold<.00001f){rushHold=0f;endFollow(true);grade();decideClock()}
            return
        }
        pursuit.tick(dt)
        feet.step(dt,style,false,true)
        // The setup animation and invalid tracked samples never count as the first blow.
        if(guardable && pursuit.settling) {
            for((i,contact) in c.strikes.withIndex()){
                // accept() advances the arrow. Keep the instruction that
                // this physical stroke satisfied for the impact animation.
                val arrow=pursuit.punch.takeIf{follow==Follow.SEQUENCE}
                val s=if(follow==Follow.SEQUENCE && contact.left!=pursuit.hand)
                    contact.partner?.takeIf{it.left==pursuit.hand} ?: contact else contact
                if(!pursuit.accept(s,ringOrder)){
                    // Two hands can arrive within a single display frame.
                    // A correct later contact must not also emit a miss.
                    if(follow==Follow.SEQUENCE && i<c.strikes.lastIndex)continue
                    // No scored contact, dent or hit haptic for the wrong instruction.
                    // A valid hit in this same frame retains its feedback.
                    if(follow==Follow.SEQUENCE || i==0 || cue!=Cue.RING && cue!=Cue.HEAVY){
                        missedRing=ringIndex
                        whiffId++
                        event(Cue.MISS,pursuit.correction(s))
                    }
                    continue
                }
                val charged=follow==Follow.TARGET
                if(follow==Follow.RUSH){lastRushRing=s.ring;rushHitPulse=1f}
                val damage=when(follow){Follow.RUSH->4f; Follow.SEQUENCE->6f;else->18f}
                val nova=charged && realm.spend(aura,s,true)
                if(rogue!=null && followHits==1)rogueBreaks++
                val result=rogue?.hit(s,s.heavy || charged,weak=false,eligible=true,
                    counter=false,lowHealth=hp<maxHp*.5f,pursuit=true)
                val critical=result?.critical==true
                impact(s,if(charged)3 else 2,critical=critical,nova=nova,arrow=arrow)
                if(critical)inc(Stat.CRIT)
                if(learnMoves)habits[s.type.habitSlot]++
                recordHit(s,s.heavy || charged)
                score+=if(charged)30 else 10
                val oldShield=foeShield
                val loss=throughShield((damage+(if(nova)PlayerRealm.BONUS else 0f))*DAMAGE_SCALE*
                    (power?.pursuit() ?: 1f)*(result?.scale ?: 1f))
                if(settleHit(s,loss,oldShield-foeShield,critical))return
                event(if(charged)Cue.HEAVY else Cue.RING,if(nova)"破晓拳 +${PlayerRealm.BONUS_LABEL}" else "")
                if(enemyHp<=0f){
                    val red=follow==Follow.RUSH
                    conclude(true,"KO 获胜",true)
                    if(red && phase==Phase.BARRAGE){
                        // The second glove was aimed at the ground target.
                        for(j in i+1 until c.strikes.size){
                            val other=c.strikes[j]
                            if(other.ring==s.ring && other.part==s.part)creditAirStrike(other)
                        }
                    }
                    return
                }
                if(followHits>=followGoal){
                    if(follow==Follow.RUSH)rushHold=GOLD_HOLD else endFollow(true)
                    break
                }
                // Only one hand/punch instruction was visible to the player.
                if(follow==Follow.SEQUENCE)break
            }
        }
        if(follow!=Follow.NONE && !rushComplete && pursuit.expired(c.pending))endFollow(false)
        grade();decideClock()
    }

    private fun endFollow(success:Boolean){
        pursuit.stop(success);balance.reset();ringOrder=rings
        breakFeedback.reset()
        if(success){
            score+=15;inc(Stat.LAUNCH)
            launch("破韧追打 · 击飞")
        }else{
            daze(.6f);aiWait=.35f
            event(Cue.MISS,"追打结束")
        }
    }

    private fun startRound(){
        returningBoss=false
        temper.reset()
        transition(Phase.FIGHT);event(Cue.BELL)
        if(level>1 && drill.isEmpty()){
            feet.back(delay=0f)
            // The first guard is deliberate, not rolled after the player makes contact.
            if(level==5)protect(Part.HEAD,1.48f)
            if(foe==8)protect(Part.CHEST,1.24f)
        }
    }

    /** The interactive lobby reveal already serves as level 22's entrance. */
    fun acceptAwakening(){if(level==22 && phase==Phase.INTRO)startRound()}

    /** The shop's visible wind-up replaces the seven-second campaign intro.
     * Use the same safe input barrier as a resume while the master lands. */
    internal fun acceptMasterChallenge(){
        if(trail?.master!=true || phase!=Phase.INTRO)return
        startRound()
        masterEntering=true
        resumeLeft=MasterFlip.LANDING
    }

    fun step(dt:Float,input:Controls){
        dashLanded=false
        heavyDrillHit=false;chargedDrillHit=false;guardDrillHit=false
        if(!dt.isFinite() || dt<=0 || phase==Phase.RESULT)return
        tracking=input.tracked
        if(paused){
            surge?.interruptPose(dt)
            lost+=dt; precedingLost=true
            if(allowAuto && input.autoFinish) finish()
            return
        }
        lost=0f
        if(resuming){
            resumeLeft=(resumeLeft-dt).coerceAtLeast(0f)
            if(!resuming)masterEntering=false
            return
        }
        if(precedingLost){
            // A missing frame must not turn an early guard into a perfect parry.
            lastPose.fill(-2f)
            lastGuard=null
            precedingLost=false
            // A single pose only restores tracking. A fast arc may already
            // have a second, independently measured sample in this frame.
            if(follow!=Follow.NONE && !(follow==Follow.SEQUENCE && input.freshArcContact))return
        }
        rushHitPulse=(rushHitPulse-dt/.19f).coerceAtLeast(0f)
        val rising=barrageRising
        val sampledRing=if(phase==Phase.BARRAGE)ringIndex else -1
        if(rising){
            // Only time after the lift advances the ring clock. No target
            // could be locked when this frame's hands were sampled.
            phaseTime+=(dt-riseLeft).coerceAtLeast(0f)
            riseLeft=(riseLeft-dt).coerceAtLeast(0f)
            if(riseLeft<.00001f)riseLeft=0f
        }else phaseTime+=dt
        when(phase) {
            Phase.INTRO -> if(phaseTime>=bout.intro)startRound()
            Phase.FIGHT -> play(dt,input)
            Phase.BARRAGE -> {
                anim=(anim-dt).coerceAtLeast(0f)
                if(!rising && input.tracked)for(s in input.strikes)barrageStrike(s,sampledRing)
                if(phaseTime>=barrageDuration && (!input.pending || phaseTime>=barrageDuration+.55f))transition(Phase.FINISH)
            }
            Phase.FINISH -> {
                val blow=input.strikes.firstOrNull{it.type==Punch.CHARGE}
                if(blow!=null)finish(blow.left)
                else if(phaseTime>=FINISH_TIME)finish(when(input.finishingHand){
                    -1->true
                    1->false
                    else->null
                })
            }
            Phase.IMPACT -> {
                freeze=(.3f-phaseTime).coerceAtLeast(0f)
                if(phaseTime>=2.1f)victory()
            }
            Phase.VICTORY -> if(phaseTime>=if(level>18)4f else 3f)transition(Phase.RESULT)
            Phase.RESULT -> Unit
        }
    }

    private fun creditAirStrike(s:Strike){
        impact(s,1)
        barrageHits++;score+=10;targetMask=targetMask or (1 shl s.ring)
        rushHitPulse=1f
        event(Cue.RING)
    }
    private fun barrageStrike(s:Strike,sampledRing:Int){
        // A stroke already locked at launch can arrive after a target changes.
        val latest=if(sampledRing<0)limit-1 else sampledRing
        if(s.ring in 0..latest && phaseTime<=(s.ring+1)*AIR_BEAT+.55f &&
            s.part==ringOrder[s.ring]){
            creditAirStrike(s)
        }else{
            missedRing=ringIndex
            whiffId++
            event(Cue.MISS,"没打中红圈")
        }
    }

    private fun finish(left:Boolean?=null){
        autoFinisher=left==null
        resumeLeft=0f
        // A missed practice deadline never fabricates a KO or presents
        // an automatic blow as the player's achievement.
        if(training && drill=="FINISH"){
            transition(Phase.FIGHT)
            if(left!=null){
                impact(Strike(Punch.CHARGE,Part.BELLY,left,true),3)
                event(Cue.HEAVY,"终结拳")
            }
            return
        }
        transition(Phase.IMPACT)
        impact(Strike(Punch.CHARGE,Part.BELLY,left ?: punchLeft,true),3)
        freeze=.3f
        event(Cue.FINISH)
    }
    private fun conclude(win:Boolean,reason:String,knockout:Boolean=false){
        if(declared)return
        won=win;resultReason=reason;ko=knockout
        grade();declared=true
        active=null;queue.clear();domain=false;rescue=false;breach=0f;shift=0f
        opening=null;teaseTimer=0f;counter=0f;qte=0f;airLeft=0f;stun=0f;stiff=0f;freeze=0f
        aura=0f
        val continuing=follow==Follow.RUSH
        if(continuing){
            barrageHits=followHits
            targetMask=pursuit.mask
        }else ringOrder=rings
        pursuit.stop();balance.reset();pendingFollow=Follow.NONE
        answer=null;aiDefend=0f;trap=false;feet.reset();chain.reset()
        if(ko){
            transition(if(level>=19 || energy==100 || heavyCritKO) Phase.BARRAGE else Phase.FINISH)
            if(phase==Phase.BARRAGE){
                // Carry the hit count and visited targets, never charge the
                // player for time already spent on the ground.
                if(flightIntro)riseLeft=RISE_TIME
            }
            event(Cue.KO)
        } else victory()
    }
    private fun victory(){
        // The one-time ending owns its shatter, victory bell and rewards, including score wins.
        if(firstSecretWin){transition(Phase.RESULT);return}
        transition(Phase.VICTORY)
        event(if(won)Cue.WIN else Cue.LOSS)
    }

    private fun decideClock(){
        if(trail?.master==true && time<=0f && !declared){
            conclude(false,"抢店失败 · 未限时击倒")
            return
        }
        if(time>0 || overtime || declared || rescue || breach>0 || teaching || training || follow!=Follow.NONE)return
        if(score==enemyScore)clash() else conclude(score>enemyScore,if(score>enemyScore)"比分获胜" else "比分惜败")
    }
    private fun clash(){
        if(!overtime)extraTime=bout.duration-time
        resetRally()
        hp=1f;enemyHp=1f;overtime=true;time=0f;active=null;queue.clear();stun=0f;stiff=0f
        foeShield=0f
        power?.dropShield()
        domain=false;rescue=false;opening=null;counter=0f;breach=0f;stamina=100f
        aiWait=.85f;airLeft=0f;teaseTimer=0f;shift=0f;qte=0f;aiDefend=0f;anger=0f
        event(Cue.CLASH,"一击决胜")
    }

    private fun crossesSurge(damage:Float) = bossLogic!=null && !surgeUsed && !overtime &&
        damage>0f && enemyHp-damage<=maxEnemyHp*.30f

    // Both normal hits and break pursuits pay the shield first. The threshold
    // owns this very contact, including a lethal hit or the first of a pair.
    private fun damageFoe(damage:Float):Boolean{
        if(!crossesSurge(damage)){
            enemyHp=max(0f,enemyHp-damage)
            return false
        }
        val boss=requireNotNull(bossLogic)
        enemyHp=maxEnemyHp*.30f
        surgeUsed=true
        surge=BossSurge(boss.kind,if(bossSeed and 1==0)-1 else 1,seed=bossSeed,withRetreat=true)
        boss.beginSurge()
        resetRally()
        active=null;queue.clear();opening=null;counter=0f;announced=null
        qte=0f;freeze=0f;weakComboLeft=0f;stunEnemy=0f;stiff=0f;stun=0f
        airLeft=0f;airTimeout=0f;pendingRebound=false;returningBoss=false;launchChain=0
        dashHand=0;dashTime=0f;dashLanded=false;teaseTimer=0f;dodgeBonus=false
        rushHold=0f;rushHitPulse=0f;comboTime=0f;readSuccess=null;readMistake=""
        // The regular fight clock freezes during a cast. Discard the old
        // ring's caption before its remaining lifetime can span the entire cast.
        readCommand="";correctionUntil=0f;resultUntil=0f
        lastGuard=null;lastPose.fill(-1f);heavyCritKO=false;consumeRage()
        flash="";anim=0f;cue=Cue.NONE;hitCounted=false
        return true
    }

    private fun playSurge(s:BossSurge,dt:Float,input:Controls){
        val before=s.resolved
        s.step(dt,input)
        for(i in before until s.resolved){
            // Keep the cast clock running after a lethal beat, but never pay
            // out more points, gear effects or hit feedback, even on a long frame.
            if(s.depleted)break
            if(s.hitMask and (1L shl i)!=0L){
                score+=6;add(3)
                if(s.kind!=TrailBoss.ECHO){
                    val evade=s.kind==TrailBoss.RIFT
                    inc(if(evade)Stat.DODGE else Stat.GUARD)
                    if(!evade){
                        playerBlockHands=s.guardHands(i);playerBlockPerfect=false;playerBlockId++
                    }
                    stamina=min(100f,stamina+(power?.defend(evade,false) ?: 0f))
                }
            }else{
                // A partial beam is one residual impact, not several equipment
                // procs. Every punch already returned cancels its own share.
                if(s.kind==TrailBoss.ECHO && i!=s.successes)break
                val unpaid=if(s.kind==TrailBoss.ECHO)s.misses else 1
                val raw=36f*unpaid/s.beats*(trail?.enemyScale ?: 1f)
                val loss=rogue?.receive(raw,false,false) ?: power?.receive(raw,false) ?: raw
                loseHealth(loss)
                if(hp<=0f)s.depleted=true
                enemyScore+=6*unpaid
                playerHurtHands=if(s.kind==TrailBoss.RIFT){
                    when(s.dodgeAt(i)){1->1; -1->2; else->3}
                }else s.guardHands(i)
                playerHurtId++
                defendedRound=false
            }
        }
        if(!s.done)return
        surge=null
        lastGuard=null;lastPose.fill(-1f)
        bossLogic?.endSurge(s.passed)
        // A lethal signature ends the bout after its full finale. The normal
        // rescue prompt would interrupt the scene or undo this defeat.
        if(s.depleted){
            conclude(false,"被 KO")
            return
        }
        aiWait=if(s.passed)1.55f else 1.05f
        stamina=max(stamina,35f)
        if(s.passed){
            // The ordinary counter clock owns both the guide and its expiry.
            // Never reward a perfect sequence with a plated target.
            val target=if(armorPart==Part.CHEST)Part.BELLY else Part.CHEST
            opening=target
            counterWasDodge=false
            counter=1.2f
            feet.plant()
            score+=20; add(8)
            event(Cue.PERFECT,"全数化解 · 反击${target.label}")
        }
        grade()
        if(!declared)decideClock()
    }

    private fun play(dt:Float,input:Controls){
        surge?.let{playSurge(it,dt,input);return}
        if(canSkip)return
        breakFeedback.tick(dt)
        // Read the same retreat that was shown to the player. Feet advance
        // later this frame and may already be back inside normal punching range.
        val offeredDash=canDash
        val before=freeze
        freeze=max(0f,freeze-dt)
        val real=max(0f,dt-before)
        strikePause=min(.15f,strikePause+dt*.34f)
        pressureHold=max(0f,pressureHold-dt)
        dashTime=max(0f,dashTime-dt)
        if(dashTime==0f)dashHand=0
        // Opponent is frozen during hit-stop. Player hands can still move or re-arm.
        clock+=dt
        val game=real*when { shift>0 && level==21->0f; counter>0 && counterWasDodge -> .25f; active!=null -> .5f;else->1f }
        if(!teaching && !overtime && !training)time=(time-game).coerceAtLeast(0f)
        if(overtime)extraTime+=game
        immunity=(immunity-real).coerceAtLeast(0f)
        if(stunEnemy>0f && airLeft<=0f && follow==Follow.NONE)stunEnemy=max(0f,stunEnemy-real)
        poseLeft=(poseLeft-real).coerceAtLeast(0f)
        anim-=dt;comboTime-=real
        // A strike recorded during the last visible frame still gets its bonus.
        val realmAtSample=aura
        // Only the lethal strike qualifies. The hit that opened a follow-up may have been a heavy crit.
        heavyCritKO=false
        val locked=stiff>0
        val lockAtSample=stiff
        val unable=stun>0
        val horizon=if(active!=null)min(qte,dt) else dt
        val arrival=clock-(dt-horizon)
        fun pose(i:Int,pressed:Boolean,stamp:Float) {
            if(!pressed || unable || locked)lastPose[i]=Float.NEGATIVE_INFINITY
            else if(!lastPose[i].isFinite() || lastPose[i]==-1f)lastPose[i]=stamp
        }
        fun hands(c:Controls,stamp:Float){
            pose(0,!c.taunt && c.leftGuard,stamp)
            pose(1,!c.taunt && c.rightGuard,stamp)
            pose(2,!c.taunt && c.cover,stamp)
        }
        var defender=input
        if(input.guards.isEmpty()){
            // A single pose has no finer time information. Bound it by impact.
            hands(input,arrival)
            lastPose.copyInto(contactPose,endIndex=3)
        }else{
            // Guard samples are ordered. Resolve at the last pose on or before
            // contact and still carry later releases into the following frame.
            var held=lastGuard
            var saved=false
            for(sample in input.guards){
                if(!saved && sample.offset>horizon+.00001f){
                    lastPose.copyInto(contactPose,endIndex=3)
                    defender=input.copy(leftGuard=held?.leftGuard==true,rightGuard=held?.rightGuard==true,
                        cover=held?.cover==true,taunt=held?.taunt==true)
                    saved=true
                }
                held=sample.pose
                hands(sample.pose,clock-(dt-sample.offset))
            }
            if(!saved)lastPose.copyInto(contactPose,endIndex=3)
        }
        lastGuard=input
        pose(3,!defender.taunt && defender.duck,arrival)
        pose(4,!defender.taunt && defender.lean,arrival)
        val guardingInput= !defender.taunt && !unable && !locked
        if(!rescue){
            if(guardingInput && (defender.cover || defender.leftGuard || defender.rightGuard)){
                recovery=0f
                stamina=(stamina-game*(if(defender.cover)20 else 10)*(power?.staminaCost ?: 1f)).coerceAtLeast(0f)
                if(stamina==0f && (active==null || qte>dt)) breakGuard()
            }else{
                val wait=(.5f-recovery).coerceAtLeast(0f)
                recovery+=game;stamina=min(100f,stamina+max(0f,game-wait)*20f)
            }
            if(locked){
                if(ultimateCharging)aiWait=0f
                stiff=(stiff-dt).coerceAtLeast(0f)
                if(stiff==0f)stamina=max(stamina,30f)
            }
        }
        // A live follow-up advances the clock and guard recovery just like open play.
        if(follow!=Follow.NONE){
            followStep(dt,input)
            aura=(aura-real).coerceAtLeast(0f)
            return
        }
        if(airLeft<=0 && active==null && shift<=0f && counter<=0f && !rescue)chain.tick(real)
        if(routine && counter<=0f && !transforming && !taunting){
            val previous=breakValue
            balance.tick(game,bout,style,feet.recovered,idleAllowed=active==null && flight==0f)
            breakFeedback.decay(previous,breakValue)
        }
        val wasFlying=airLeft>0f
        if(wasFlying){
            airLeft=max(0f,airLeft-real)
            if(airLeft==0f){
                airTimeout=2.4f // the arena emits the rope sound on actual wall contact
                if(pendingRebound)queue.addFirst(ai.attack(foe,rope=true))
                pendingRebound=false
                aiWait=if(queue.isNotEmpty())0f else .68f
                if((level==22 || bossLogic!=null) && routine && !training && !taunting && active==null && counter<=0f){
                    returningBoss=true
                    if(!recovering){
                        // Prioritise queued counters. Otherwise resume imitation
                        // before another charge can reset its approach.
                        aiWait=min(aiWait,.23f)
                        protect(bout.base,.96f)
                        nextPosture=null
                        feet.close()
                    }
                }else if(queue.isEmpty() && routine && !recovering && level>4 && anger<rageTime && launchChain>=2){
                    when(ai.landing(foe,launchChain)){
                        Response.HOLD -> protect(hitPart,.54f+.07f*launchChain.coerceAtMost(4))
                        Response.WEAVE -> {aiWait=max(aiWait,1.22f);retreat()}
                        else -> Unit
                    }
                }
            }
        }else{
            airTimeout-=real
            if(airTimeout<0f)launchChain=0
        }
        if(teaching){
            if(!wasFlying && !locked && !unable && guardable)lessonTimer+=real
            if(lesson==5)opening=Part.HEAD
        }
        val counterAtSample=counter
        if(aiDefend>0f)aiDefend=max(0f,aiDefend-real)
        moveFoe(real)
        if(taunting) tickTease(real,input)
        if(routine && guardable && !taunting)tickRage(real,input)
        if(!input.taunt)tauntBlocked=false
        hitCounted=false
        val atBreach=breach>0f
        // Resolve both contacts in this frame before deciding a simultaneous KO.
        if(!unable && !locked && !wasFlying && guardable && !rescue && !(shift>0 && level==21)) {
            // Two close contacts can arrive in one frame. Grade the requested
            // action once, even if the other hand was sampled first.
            val teachingBlow=if(teaching && lesson !in 2..4 && input.strikes.size>1)
                input.strikes.maxByOrNull{lessonRank(selectContact(it,false))} else null
            for(s in input.strikes){
                if(teachingBlow!=null && s!==teachingBlow)continue
                if(!tracking || declared || enemyHp<=0f || rescue || airLeft>0f || pendingFollow!=Follow.NONE)break
                val breaching=breach>0f
                val lead=selectContact(s,breaching)
                if(breaching && !(lead.heavy || lead.type==Punch.CHARGE)){
                    event(Cue.MISS,"破域要重拳 · 原地按满 0.3 秒松开")
                    continue
                }
                if(s.dash && !commitDash(s,offeredDash))continue
                val manual=if(aura>0)lead.copy(heavy=true) else lead
                val challenge=readRing
                if(challenge!=null){
                    if(!acceptReadPunch(manual,challenge,dt))continue
                }else if(drill=="READ")continue
                strike(manual,contactDue=active!=null && qte<=dt)
                if(surge!=null)return
                if(challenge!=null)break
                if(breaching && breach<=0f || teaching)break
                // Two ordered provider samples may straddle the sixth point.
                // The second blow must meet the new heavy-only requirement.
                if(!breaching && domain && domainEnergy>=6 && active==null &&
                    !rescue && enemyHp>0f)beginBreach()
            }
        }
        if(realmAtSample>0f)aura=(aura-real).coerceAtLeast(0f)
        // Finish the previous counter only after contacts sampled against its
        // visible opening. Never subtract from a newly awarded counter below.
        if(counterAtSample>0f && counter>0f && pendingFollow==Follow.NONE){
            counter=(counter-(dt-lockAtSample).coerceAtLeast(0f)).coerceAtLeast(0f)
            if(counter==0f){
                if(breakGate!=Gate.NONE)breakFeedback.expired()
                opening=null;dodgeBonus=false;balance.expired();counterMove=null;counterRage=null
                if(queue.isEmpty() && routine && !trap)retreat()
            }
        }
        if(declared)return
        if(active!=null && !atBreach && breach<=0f){
            val last=qte
            qte=(qte-dt).coerceAtLeast(0f)
            if((last>perfectWindow || locked) && qte in .00001f..perfectWindow && canDefend)event(Cue.PERFECT_TIME)
            if(qte==0f)resolve(defender,arrival,lockAtSample>last)
        }
        // A verdict above resets the lesson clock. Don't count the deadline as
        // a second mistake or discard a successful last-frame attempt.
        if(teaching && lessonTimer>=LESSON_LIMIT && active==null && !input.pending)
            missedLesson("这次超时了 · 收拳再试")
        if(canSkip)return
        if(declared)return
        if(trail?.master==true && hp<=0f){
            conclude(false,"抢店失败 · 被击倒")
            return
        }
        if(overtime){
            when{
                hitCounted && hp<=0f -> clash()
                hitCounted -> conclude(true,"一击决胜")
                hp<=0f -> conclude(false,"一击惜败")
            }
        }else if(enemyHp<=0f && !training && !teaching){
            if(hp<=0f)clash() else conclude(true,"KO 获胜",true)
            return
        }
        if(hp<=0 && !rescue && !overtime && !declared) rescueOrLose()
        if(declared)return
        if(domain && domainEnergy>=6 && !rescue && breach<=0)beginBreach()
        if(atBreach && breach>0){
            breach=(breach-real).coerceAtLeast(0f)
            if(breach<=0f){exitDomain();event(Cue.BURST,"自动破域")}
        }
        if(pendingFollow!=Follow.NONE){
            if(!holding && !taunting && guardable && time>0f)beginFollow(pendingFollow)
            else {pendingFollow=Follow.NONE;balance.reset();breakFeedback.reset()}
        }
        grade();decideClock()
        if(follow!=Follow.NONE)return
        if(drill.isNotEmpty()){
            if(drill=="READ" && active==null && !readFailed && readCleared<readLessonMoves.size){
                aiWait-=real
                if(aiWait<=0f)start(readLessonMoves[readCleared],false)
            }
            if(drill=="FEINT" && trap)startTrap()
            if(drill=="BREACH" && domain && breach<=0f && active==null && counter<=0f && guardable){
                aiWait-=real
                if(aiWait<=0f){
                    // Alternate visible sides. Two ordinary blocks or a
                    // perfect one can fill the final two points.
                    val left=domainGroup++%2==0
                    val side=if(left)Guard.LEFT else Guard.RIGHT
                    start(Threat("破域练习",side,Dodge.LEAN,5,Part.CHEST),false,.45f)
                }
            }
            return
        }
        updateTempo(real)
        if(declared || rescue || breach>0f || taunting || airLeft>0f || active!=null)return
        // At 25% the first domain takes precedence over a lingering counter window.
        if(level==21 && stance==11 && !overtime && !domainUsed && enemyHp<=bout.health*.25f){
            domainUsed=true;domain=true;domainGroup=0;domainEnergy=0
            suspendReprisals()
            balance.expired()
            counter=0f;stunEnemy=0f;opening=null;dodgeBonus=false
            aura=0f;aiDefend=0f;aiWait=1.1f;event(Cue.DOMAIN,"无量蛙处")
            return
        }
        if(counter>0f || stunEnemy>0f)return
        if(shift>0f){
            shift=max(0f,shift-real)
            if(shift>0f)return
            foe=nextForm
            if(level==21){
                stance=foe
                // A held reprisal follows the new form, even if it had already been queued.
                if(queue.removeAll{it.rage})queue.addLast(ai.attack(foe,rage=true))
            }
            aiWait=0f
            if(level==21 && stance==11 && !domainUsed && enemyHp<=bout.health*.25f)return
        }
        if(level==21 && !overtime && !domain){
            val ratio=enemyHp/bout.health
            val target=if(stance==6 && ratio<=.70f)10 else if(stance==10 && ratio<=.40f)11 else stance
            if(stance!=target){
                shift=1f;nextForm=target;event(Cue.SHIFT)
                queue.removeAll{ !it.rope && !it.rage }
                return
            }
        }
        if(anger>=rageTime && !holding && !teaching && queue.none{it.rage}){
            queue.removeAll{!it.rope}
            queue.addLast(ai.attack(foe,rage=true))
            aiWait=0f
        }
        // Weakness holds ordinary attacks. Queued rebounds, provocations
        // and phase transitions retain their original priority.
        if(recovering && queue.isEmpty() && !trap)return
        // Never replace a live warning, counter, scripted combo or signature.
        if(!overtime && rogue?.riposte==true && queue.isEmpty() && !trap && guardable){
            rogue.riposteStarted()
            queue.addLast(ai.attack(foe))
            aiWait=0f
        }
        if(routine && (trap || resolveMeter.ready) && (pressureHold<=0f || trap) &&
            !(pressing && moodAge<1.18f && !trap && queue.isEmpty())){
            if(queue.any{it.rage || it.rope}){
                trap=false
                aiWait=0f
            }else if(trap){startTrap();return}
            else aiWait=0f
        }
        aiWait-=game
        if(aiWait<=0f) nextAttack()
    }

    private fun suspendReprisals() {
        suspended.addAll(queue.filter{it.rope || it.rage})
        queue.clear();trap=false
    }

    private fun protect(part:Part,seconds:Float){
        posture=part;aiDefend=seconds
    }
    private fun retreat(forced:Boolean=false) {
        // Keep the opening of the first bout in range for learning, then let
        // the base form move like the others. Practice retains its own script.
        if(pressing || recovering || bracedReturn)return
        if(!routine || level<=1 && (training || attackNo==0) || flight>0f || queue.isNotEmpty() || counter>0f ||
            resolveMeter.ready || anger>=rageTime || pressureHold>0f || trap)return
        val chance=style.bluffOdds(chaseCount,balance.value,enemyHp/maxEnemyHp,rage,bout.elite)
        val fake=chaseCount>=2 && (forced || rng.nextFloat()<chance)
        feet.back(fake,if(forced)0f else .17f)
        if(fake)aiWait=max(aiWait,if(training)1.85f else 2.30f)
    }
    private fun moveFoe(dt:Float){
        if(teaching || flight>0f)return
        val waiting=active==null && counter<=0f && !holding && stunEnemy<=0f &&
            !taunting && !transforming && queue.isEmpty() && !trap
        val roam=routine && !training
        if(waiting && routine && feet.canRetreat && aiWait>.97f && clock-lastContact>.48f)retreat()
        // Complete the approach before the attack cue. A short lateral hop or a
        // fake-out keeps its own timer and never counts as a genuine retreat.
        val lead=when(foe){
            6,7,12 -> .85f
            5,9 -> if(roam).50f else .22f
            else -> if(roam).60f else .43f
        }
        val closing=active!=null || !feet.fake && aiWait<=lead
        if(waiting && routine && !pressing && !recovering && !guarding && level>4 && nextPosture!=null && pressureHold<=0f){
            protect(nextPosture!!,.84f)
            nextPosture=null
        }
        val bluff=waiting && feet.fake
        feet.step(dt,style,closing,!waiting && !closing,false,roam)
        // A naturally completed bluff leads to one readable counter. A guard
        // or transition that interrupted the bluff must not queue an attack.
        if(bluff && !feet.fake && !closing)trap=true
    }

    private fun react(part:Part,blocked:Boolean,intensified:Boolean) {
        if(recovering || pressing || bracedReturn){
            if(!blocked && !feet.fake)feet.close()
            prevPart=part
            return
        }
        if(level==1 && routine && !training && !blocked && retreating && !feet.fake)feet.close()
        if(!routine || active!=null || counter>0f || taunting || level<=1 || transforming ||
            pendingFollow!=Follow.NONE || trap || resolveMeter.ready || flight>0f)return
        // A real in-range hit catches a retreat. A light glove against a raised arm
        // leaves the posture intact; an answer is chosen before the next contact.
        if(blocked){
            val response=style.replyToBlock(rng,part==prevPart,streak,chaseCount,balance.value,
                enemyHp/maxEnemyHp,bout.elite)
            when(response) {
                Response.HOLD -> aiDefend=max(aiDefend,.54f)
                Response.REPLY -> {aiDefend=.14f;aiWait=min(aiWait,.24f)}
                Response.WEAVE -> {aiDefend=.21f;aiWait=max(aiWait,1.16f);feet.weave()}
                Response.BAIT -> {
                    val prime=chaseCount>=2
                    aiDefend=.27f;aiWait=max(aiWait,if(prime && !training)2.15f else 1.75f)
                    feet.baitStep(prime)
                }
            }
        }else {
            if(!feet.fake)feet.close()
            if(part==prevPart && foe==6)aiWait=min(aiWait,.25f)
            if(level>4 && !intensified && (streak>=3 || part==prevPart)){
                nextPosture=when(foe) {
                    1 -> if(part==prevPart)part else Part.BELLY
                    2,4 -> if(side>0f)Part.LEFT else Part.RIGHT
                    3,12 -> Part.BELLY
                    5,8 -> Part.CHEST
                    7,9 -> Part.HEAD
                    else -> part
                }
                streak=0
            }
            if(chaseCount>0 && !guarding && sprintsAway()){
                // Hold the opponent within reach briefly so an actual follow-up
                // can stop this retreat. Show the bait only once the foot plants.
                aiWait=max(aiWait,1.9f)
            }
        }
        prevPart=part
    }
    private fun sprintsAway()=foe==5 || foe==10 || foe==2

    private fun commitDash(s:Strike,offered:Boolean):Boolean{
        if(!offered || dashTime>0f || !s.motionType.isStraight || s.part==null)return false
        dashTime=.25f;dashHand=if(s.left)-1 else 1
        chaseCount++
        feet.close(.28f)
        return true
    }

    private fun startTrap(){
        if(!trap)return
        trap=false
        start(ai.attack(foe),true,.2f)
    }

    private fun tickRage(dt:Float,c:Controls){
        if(!c.taunt || tauntBlocked){
            tauntTick=0f;reactedToTaunt=false
            if(anger<rageTime)anger=max(0f,anger-dt*when(rageTime){3f->0f;6f->2f;else->1f})
            return
        }
        if(!reactedToTaunt && anger<rageTime && active==null && queue.isEmpty() &&
            airLeft<=0f && !transforming && counter<=0f && stunEnemy<=0f && !trap){
            reactedToTaunt=true
            // A hot-headed fighter stamps, a patient fighter feigns indifference.
            // Both still telegraph their actual attack with a full defensive window.
            when{
                enemyHp<=maxEnemyHp*.25f || resolveMeter.ready -> aiWait=min(aiWait,.24f)
                rageTime==3f -> {tauntPose=1;poseLeft=.55f;aiWait=min(aiWait,1.18f)}
                rageTime==6f || foe==5 || foe==10 -> {
                    tauntPose=2;poseLeft=.78f;aiWait=min(aiWait,1.48f)
                }
                else -> aiWait=min(aiWait,1.28f)
            }
        }
        var remain=dt
        while(remain>0f){
            val portion=min(remain,1f-tauntTick)
            remain-=portion;tauntTick+=portion
            anger=min(rageTime,anger+portion)
            if(anger>=rageTime-.00001f)anger=rageTime
            if(tauntTick>=.99999f){
                tauntTick=0f
                val low=if(rageTime==6f)2f else 1f
                score+=when{ anger<=low+.00001f->2;anger<=rageTime-low+.00001f->4;else->8 }
                if(level>=19 || rageTime==3f)aiWait=min(aiWait,.25f)
            }
        }
    }

    private fun beginTease(){
        comboNext=null
        stun=2f+pressure;teaseTimer=0.00001f
        shakes=0;lastShake=0;tauntCount=0
        damageHistory.clear();aiDefend=0f
        opening=listOf(Part.BELLY,Part.HEAD,Part.CHEST).filter{it!=armorPart}.random(rng)
        event(Cue.STUN)
    }
    private fun tickTease(dt:Float,c:Controls){
        teaseTimer+=dt
        val target=min(maxTaunt,teaseTimer.toInt())
        enemyScore+=(target-tauntCount)*when(pressure){0->3;1->4;else->6};tauntCount=target
        if(stun>0f){
            if((c.shake==1 || c.shake== -1) && c.shake!=lastShake){
                lastShake=c.shake
                shakes++
                onShakeCount?.invoke(shakes)
            }
            stun=if(shakes>=6)0f else max(0f,stun-dt)
            if(stun==0f){
                immunity=when(pressure){0->12f;1->8f;else->5f}
                damageHistory.clear();event(Cue.TAUNT)
            }
        }
        if(teaseTimer>=maxTaunt && stun<=0f)endTease()
    }
    private fun endTease(){teaseTimer=0f;opening=null;aiWait=if(queue.isEmpty()).8f else 0f}

    private fun announceRead(t:Threat){
        correctionUntil=0f;resultUntil=0f;readMistake=""
        val color=when{
            drill=="READ"->if(readCleared==0)ReadRing.HIT else ReadRing.EVADE
            !readRings || rescue || drill=="ARMOR"->null
            teaching->if(lesson==2)null else ReadRing.EVADE
            drill=="BREACH"->ReadRing.HIT
            bossLogic?.signal!=null -> bossLogic.signal
            t.hug || t.randomHug -> ReadRing.EVADE
            pressing && !t.rope && !t.rage && t.violetBeat==0 && t.windmillBeat<0 &&
                t.dodge!=Dodge.NONE -> if(pressureBeat++%5==4)ReadRing.HIT else ReadRing.EVADE
            else->ringSequence.choose(level,t,domain,opening!=null)
        }
        announced=color
        if(color==null){readCommand="";return}
        // One rule drives the HUD, voice, paired-glove selection AND the
        // damage resolver. Keep the armor state, drop its classic-only gates.
        if(color==ReadRing.HIT && answer!=null)answer=Answer(requireNotNull(opening))
        readId++
        readCommand=color.command(t,opening)
        window=when{
            drill=="READ"->1.55f
            color==ReadRing.EVADE->max(window,.82f)
            opening==Part.LEFT || opening==Part.RIGHT->sideReadWindow(window)
            else->max(window,.80f)
        }
    }

    private fun readWon(color:ReadRing,perfect:Boolean){
        readSuccess=color;readSuccessId++;readPerfect=perfect
        if(drill=="READ")readCleared++
        readResult=when(color){
            ReadRing.HIT->if(perfect && drill!="READ")"精准打断 · 额外 +10" else "红圈打断"
            ReadRing.EVADE->if(perfect)"完美闪避" else "黄圈闪过"
        }
        resultUntil=clock+.62f
    }

    /** Grade before damage, armor, combo, launch, or break gain. A punch
     * on the fixed diamond must not bypass a different required answer.
     * A wrong attempt leaves the rest of this same beat available. */
    private fun acceptReadPunch(s:Strike,kind:ReadRing,dt:Float):Boolean{
        if(kind!=ReadRing.HIT || qte<=dt)return false
        val hit=s.part
        val issue=when{
            hit==null -> "打空了"
            hit!=readPart -> "换部位"
            s.guardAtContact ?: blocks(hit) -> "被挡了"
            else->null
        }
        if(issue!=null){
            if(hit==null)whiff()
            correction="$issue · $readCommand"
            correctionUntil=clock+.48f
            return false
        }
        val precise=qte-dt<=perfectWindow+.00001f
        readWon(kind,precise)
        if(precise && drill!="READ")score+=10
        return true
    }

    private fun start(t:Threat,protected:Boolean=routine && resolveMeter.ready,extra:Float=0f){
        returningBoss=false
        bossLogic?.announce(t)
        ai.announced(t)
        active=t;aiDefend=0f;nextPosture=null;feet.plant()
        poseLeft=0f
        // A plate can move aside for one telegraphed attack without losing durability.
        // The elite hug always exposes a flank, even while its belly plate is intact.
        val expose=armor>0 && routine && !protected && !t.hug && !t.rage && !t.rope &&
            (attackNo%3==0 || t.open==armorPart && attackNo%2==1)
        opening=when{
            teaching || rescue -> null
            expose -> armorPart
            t.open==armorPart -> Part.entries.first{it!=armorPart}
            // The fixed belly remains available for a non-critical, one-point interrupt.
            domain && t.open==fixedWeak -> Part.CHEST
            else -> t.open
        }
        answer=when {
            drill=="ARMOR" -> Answer(opening,heavy=true)
            protected && opening!=null -> resolveMeter.rule(foe,t,opening!!)
            else -> null
        }
        specialOpening=routine && !protected && t.windmillBeat<0 && t.violetBeat==0 &&
            (attackNo%3==2 || level==5 && attackNo==1)
        val reaction=when(t.windmillBeat){
            0->.64f
            1,2->bout.window
            3->.68f
            else->bout.window
        }
        hugDelay=if(t.hug && level==17){
            val choice=if(lastHugDelay<0)rng.nextInt(3) else (lastHugDelay+1+rng.nextInt(2))%3
            lastHugDelay=choice
            when(choice){0->.06f;1->.21f;else->.38f}
        }else 0f
        window=if(rescue)1.2f else reaction*(if(aura>0)1.65f else 1f)+extra+hugDelay
        if(drill=="ARMOR")window=1.65f
        if(t.randomHug)window=max(window,.94f)
        window=max(window+school.announce(t),bossLogic?.seconds ?: 0f)
        announceRead(t)
        if(t.violetBeat==1 && readRing==ReadRing.HIT){
            // Only the old frontal defense becomes a volley. A red interrupt
            // remains one target and keeps its own timing and damage.
            active=t.copy(violetBeat=0,violetFirst=Guard.NONE)
            if(comboNext===t)comboNext=active
        }else if(t.violetBeat>0){
            violetCueId++
            window=max(window,if(t.violetBeat==1)1.1f else .95f)
        }
        // Add reaction time after applying per-move minima, including the
        // last-chance block. The final 300 ms still decide a perfect parry.
        if(level==21 && drill.isEmpty() && readRing==null)
            window+=.10f
        window+=power?.lead ?: 0f
        qte=window
        if(rikaAssist)rikaCueId++
        event(Cue.WARNING)
    }
    private fun nextAttack(){
        if(teaching){
            when(lesson){
                2 -> start(Threat("试探刺拳",Guard.LEFT,Dodge.NONE,5,Part.CHEST))
                3 -> start(Threat("横扫",Guard.RIGHT,Dodge.DUCK,5,Part.CHEST))
                4 -> start(Threat("直拳",Guard.FRONT,Dodge.LEAN,5,Part.CHEST))
            }
            return
        }
        if(queue.isEmpty()){
            comboNext=null
            if(domain){
                if(domainGroup<3){
                    val school=intArrayOf(6,10,11)[domainGroup++]
                    repeat(if(school==11)1 else 2){queue.addLast(ai.attack(school,domain=true))}
                }else{
                    if(stiff>0f)return
                    queue.addLast(ai.ultimate())
                }
            }else if(bossLogic!=null){
                queue.addAll(bossLogic.volley(enemyHp/maxEnemyHp,pressing))
                attackNo++
                defendedRound=true
            }else{
                val awakenedBase=level==22 && foe==1 && nextForm==0
                // Keep the first learned imitation. On return, alternate signature
                // flurries with two learned sets. Reprisals keep their queue priority.
                if(awakenedBase && !overtime && attackNo%3==1){
                    queue.addAll(windmillCombo)
                }else{
                    if(awakenedBase){
                        nextForm=ai.learn(habits);shift=.48f
                        event(Cue.SHIFT,"变形预兆");return
                    }
                    val count=when{
                        overtime || level<5 || foe==12 || foe==11 -> 1
                        level>=19 -> 2+(attackNo%2)
                        foe==4 && attackNo%2==1 -> 2
                        foe==7 && bout.elite -> 2+attackNo%2
                        level>=12 || attackNo%3==2 -> 2
                        else -> 1
                    }
                    // Increase density, not speed. Preserve the original QTE window,
                    // windmill sequence, grab type, and procedural attack order.
                    val beats=if(pressing && chaos==null && foe!=11)max(count,character.flurry) else count
                    if(chaos==null)queue.addAll(this.school.plan(ai,attackNo,beats))
                    else repeat(beats){queue.addLast(chaos.attack(ai,attackNo,it))}
                }
                attackNo++
                defendedRound=true
            }
        }
        start(queue.removeFirst())
    }

    private fun consumeRage(){
        anger=0f;tauntTick=0f;tauntBlocked=true
    }
    // Only the rage strike already queued directly behind this rebound belongs to its combo.
    private fun pairedRage(first:Threat?)=queue.firstOrNull()?.takeIf{first?.rope==true && it.rage}
    private fun cancelCombo(paired:Threat?){
        if(paired!=null && queue.firstOrNull()===paired){
            queue.removeFirst()
            consumeRage()
        }
        queue.removeAll{!it.rope && !it.rage}
    }
    private fun afterAttack(cancel:Boolean=false,interrupt:Strike?=null){
        if(pressing && interrupt!=null)temper.answer(true,true)
        if(cancel || interrupt!=null)comboNext=null
        if(active?.rage==true)consumeRage()
        if(cancel)cancelCombo(pairedRage(active))
        if(routine)breakAvailable=true
        if(armored)resolveMeter.consume(interrupt)
        answer=null;specialOpening=false
        active=null;qte=0f;opening=null
        if(queue.isEmpty()){
            if(defendedRound && interrupt==null)chaseCount=0
            if(level==22){foe=1; nextForm=0}
            aiWait=when {
                domain -> .62f
                level==17 -> .7f+rng.nextFloat()*1.6f
                level==13 -> 1.9f
                else -> (2.7f - bout.tier*.42f + rng.nextFloat()*.62f)*style.attackPace
            }
            if(foe==5)aiWait+=rng.nextFloat()
            if(foe==9)aiWait+=if(attackNo%2==0).72f else -.24f
            if(style.needsRetreat && attackNo%2==1)aiWait=max(aiWait,3.55f)
            if(pressing)aiWait=(aiWait*character.pause).coerceIn(.34f,.72f)
            if(interrupt==null)retreat()
        } else aiWait=when{
            queue.first().windmillBeat>0 -> .036f
            pressing -> .085f
            else -> .12f
        }
        aiWait=school.rest(aiWait,queue.isNotEmpty())
    }
    private fun openCounter(dodged:Boolean,first:Threat?=null,fromRescue:Boolean=false){
        dodgeReply=dodged
        counter=if(dodged)1.5f else 1.2f
        rescueWindow=fromRescue
        dodgeBonus=dodged
        counterWasDodge=dodged
        counterRage=if(dodged)pairedRage(first) else null
        feet.plant()
        counterMove=if(routine && (!fromRescue || lastPerfect))listOf(Punch.HOOK,Punch.UPPER).filter{it in taught}
            .randomOrNull(rng) else null
        opening=Part.entries.filter{it!=armorPart}.random(rng)
        freeze=.08f
        if(fromRescue)event(Cue.RESCUE,"绝境反击")
        else event(if(dodged)Cue.DODGE else Cue.PERFECT,if(dodged)"完美闪避" else "完美格挡")
    }
    private fun breakGuard(){
        stiff=BREAK_TIME;recovery=0f;stamina=0f
        event(Cue.BREAK,"你的防御耗尽")
    }

    private fun resolve(c:Controls,arrival:Float,lockedAtImpact:Boolean){
        val t=active ?: return
        val defend=canDefend && !lockedAtImpact
        val challenge=readRing
        val covered=defend && challenge==null && validBlock(c,t.guard)
        val slipped=defend && !rescue && (challenge==null || challenge==ReadRing.EVADE) && validSlip(c,t.dodge)
        val guardAt=when {
            t.guard==Guard.EITHER -> maxOf(
                if(c.leftGuard)contactPose[0] else -1f,
                if(c.rightGuard)contactPose[1] else -1f,
                if(c.cover)contactPose[2] else -1f)
            c.cover -> contactPose[2]
            t.guard==Guard.BOTH -> max(contactPose[0],contactPose[1])
            t.guard==Guard.LEFT -> contactPose[0]
            else -> contactPose[1]
        }
        val dodgeAt=lastPose[if(t.dodge==Dodge.DUCK)3 else 4]
        // A movement made behind a held guard still counts. A fresh parry
        // takes precedence over an old held slip, never vice versa.
        fun timely(at:Float)=at>=0f && arrival-at in -.00001f..(perfectWindow+.00001f)
        val dodged=slipped && (!covered || teaching && lesson in 3..4 ||
            !timely(guardAt) || timely(dodgeAt) && dodgeAt>guardAt)
        val block=covered && !dodged
        val perfect=(block || dodged) && timely(if(dodged)dodgeAt else guardAt)
        lastPerfect=perfect
        if(challenge!=null){
            if(block || dodged)readWon(challenge,perfect)
            else {
                readMistake=when{
                    !defend -> "耐力耗尽 · 先松开防守键恢复"
                    challenge==ReadRing.HIT -> readCommand+" · 要在合圈前打中"
                    challenge==ReadRing.EVADE && validBlock(c,t.guard) -> "挡不住 · "+readCommand
                    else -> readCommand+" · 保持到合圈"
                }
                readResult=readMistake;resultUntil=clock+.85f
                if(drill=="READ")readFailed=true
            }
        }
        if(block){
            playerBlockHands=when{
                t.guard==Guard.EITHER && c.leftGuard && (!c.rightGuard || contactPose[0]>contactPose[1])->1
                t.guard==Guard.EITHER && c.rightGuard && (!c.leftGuard || contactPose[1]>contactPose[0])->2
                c.cover->3
                t.guard==Guard.LEFT->1
                t.guard==Guard.RIGHT->2
                else->3
            }
            playerBlockPerfect=perfect
            playerBlockId++
        }
        if(drill=="READ"){
            afterAttack(true)
            aiWait=.55f
            event(when{!block && !dodged->Cue.MISS;dodged->Cue.DODGE;perfect->Cue.PERFECT;else->Cue.BLOCK},readResult)
            return
        }
        if(learnMoves){
            if(block){
                habits[if(c.cover || t.hug)10 else if(t.guard==Guard.LEFT)8 else 9]++
                if(!perfect)habits[13]++
            }else if(dodged)habits[if(t.dodge==Dodge.DUCK)11 else 12]++
        }
        if(teaching){
            afterAttack(true)
            if((lesson==2 && block) || (lesson==3 || lesson==4) && dodged)advanceLesson()
            else missedLesson(when{
                lesson==2 && c.rightGuard -> "换按 Q 左防"
                lesson==2 -> "没挡住 · 按住 Q 直到来拳落下"
                lesson==3 && block -> "挡住了 · 这次按 S 下闪"
                lesson==3 -> "按住 S · 拳过再松开"
                block -> "挡住了 · 这次按 A 或 D 侧闪"
                else -> "按住 A 或 D · 拳过再松开"
            })
            return
        }
        if(!block && !dodged){
            playerHurtHands=when(t.guard){Guard.LEFT->1;Guard.RIGHT->2;else->3}
            playerHurtId++
        }
        if(block){
            inc(Stat.GUARD)
            if(perfect){
                score+=15;inc(Stat.PARRY);add(20)
                if(t.hug)inc(Stat.HUG_GUARD)
            }
        }else if(dodged){
            inc(Stat.DODGE)
            if(perfect){
                score+=20;inc(Stat.EVADE);add(25)
                if(t.hug)inc(Stat.HUG_DODGE)
            }
        }
        if(rescue){
            afterAttack(true);rescue=false
            if(!block){conclude(false,"绝境失守");return}
            hp=if(perfect)35f else 20f;stamina=max(stamina,if(perfect)50f else 30f)
            if(lastChance){ domainEnergy=6;beginBreach() }
            else { if(domain)exitDomain();openCounter(false,fromRescue=true) }
            return
        }
        school.defended(t,block,dodged,perfect)
        val incoming=bossLogic?.defend(t,block,dodged,perfect) ?: 1f
        if((block || dodged) && power!=null)stamina=min(100f,stamina+power.defend(dodged,perfect))
        if(dodged && perfect && rogue!=null)stamina=min(100f,stamina+rogue.perfectDodge())
        if(pressing)temper.answer(block || dodged,perfect)
        if(!block && !dodged)defendedRound=false
        val more=t.violetBeat in 1..2
        if(!more)afterAttack(perfect && block)
        if(block && domain)domainEnergy=min(6,domainEnergy+if(perfect) { if(t.ultimate && !more)6 else 2 } else 1)
        if(dodged || perfect){
            if(perfect){
                if(dodged && domain)domainEnergy=min(6,domainEnergy+1)
                if(routine && pendingFollow==Follow.NONE){
                    val before=breakValue
                    balance.parry(dodged)
                    breakFeedback.gained(before,breakValue,if(dodged)BreakSource.DODGE else BreakSource.BLOCK,null)
                }
                // Only the last contact opens a counter. Otherwise the
                // first parry would erase the other two directional cues.
                if(more){
                    event(Cue.PERFECT,"完美格挡")
                    if(!domain || domainEnergy<6)start(ai.nextViolet(t),armored)
                }else openCounter(dodged,t)
            }else event(Cue.DODGE,"闪避")
            comboNext=null
            if(stamina<=0f && stiff<=0f)breakGuard()
            return
        }
        val crit=c.taunt || t.rage || t.ultimate
        val finishedCombo=t===comboNext && queue.isEmpty()
        val rawScore=10+(if(crit)10 else 0)+(if(t.special || t.rope)5 else 0)+(if(finishedCombo)20 else 0)
        val damage=when{
            t.ultimate -> 56f
            t.rage -> 29f
            t.cost==40 -> 24f
            t.cost==20 -> 17f
            t.cost==10 -> 11f
            else -> 7f
        }*(1f+.04f*bout.tier)*(if(c.taunt)1.5f else 1f)
        val share=if(t.violetBeat>0)1f/3f else 1f
        val raw=damage*share*(if(block).3f else 1f)*DAMAGE_SCALE*incoming*(trail?.enemyScale ?: 1f)
        val dealt=if(overtime)raw else rogue?.receive(raw,block,enemyHp<maxEnemyHp*.5f)
            ?: power?.receive(raw,block) ?: raw
        val points=if(block)(rawScore*.3f).roundToInt() else rawScore
        // Divide the original move's budget across impacts, including
        // rounding remainders, so three misses never triple the damage.
        enemyScore+=if(t.violetBeat==0)points else points*t.violetBeat/3-points*(t.violetBeat-1)/3
        if(!training && (!overtime || !block))loseHealth(dealt)
        if(!more)comboNext=queue.firstOrNull()?.takeIf{!it.rope && (!it.rage || t.rope)}
        if(block){
            event(Cue.BLOCK,"格挡")
            stamina=(stamina-t.cost*share*(power?.staminaCost ?: 1f)*(rogue?.guardCost() ?: 1f)).coerceAtLeast(0f)
            if(stamina<=0f)breakGuard()
        }else{
            event(Cue.HURT,"受击")
            tauntBlocked=true;chain.reset();streak=0;prevPart=null;nextPosture=null
        }
        if(hp<=0f){
            if(!overtime && enemyHp>0f)rescueOrLose(t.ultimate)
            return
        }
        if(enemyHp<=0f)return
        if(more){
            if(domain && domainEnergy>=6)return
            val next=ai.nextViolet(t)
            if(comboNext===t)comboNext=next
            start(next,armored)
            return
        }
        if(t.ultimate && domainEnergy<6){ exitDomain();return }
        if(!holding){
            if(immunity<=0f) {
                damageHistory.addLast(clock to dealt)
                while(damageHistory.isNotEmpty() && damageHistory.first().first<clock-4f)damageHistory.removeFirst()
            }
            if(c.taunt || immunity<=0f && (!block && t.charged && pressure>=1 ||
                    damageHistory.sumOf{it.second.toDouble()}>=when(pressure){0->35;1->25;else->20})) beginTease()
        }
    }

    private fun rescueOrLose(ultimate:Boolean=false){
        if(trail?.master==true){conclude(false,"抢店失败 · 被击倒");return}
        if(saved){ conclude(false,"被 KO"); return }
        saved=true;rescue=true;lastChance=ultimate
        trap=false;feet.close()
        stiff=0f;stun=0f;teaseTimer=0f;airLeft=0f;queue.clear();counter=0f
        start(Threat(if(ultimate)"绝境破域" else "绝境反击",Guard.EITHER,Dodge.NONE,0,Part.HEAD))
        event(Cue.RESCUE)
    }
    private fun beginBreach(){
        breach=3f;domainEnergy=6;active=null;qte=0f;airLeft=0f;queue.clear()
        opening=Part.HEAD;counter=0f;dodgeBonus=false;stunEnemy=0f
        if(stiff>0f){stiff=0f;stamina=max(stamina,30f)}
        freeze=0f;event(Cue.BURST,"破域重拳")
    }
    private fun exitDomain(){
        domain=false;breach=0f;active=null;qte=0f;opening=null;queue.clear()
        queue.addAll(suspended);suspended.clear()
        aiWait=1.1f;counter=0f;dodgeBonus=false
    }
    private fun impact(s:Strike,power:Int,blocked:Boolean=false,onArmor:Boolean=false,
                       critical:Boolean=false,nova:Boolean=false,arrow:Punch?=null){
        hitPartner=s.partner
        hitMark=s.mark
        hitMotion=arrow ?: when(s.motionType){
            Punch.HOOK,Punch.UPPER->s.motionType
            else->s.type
        }
        hitBlocked=blocked;hitArmor=onArmor;hitCritical=critical;hitNova=nova
        hitNaturalHeavy=!blocked && s.heavy && s.type!=Punch.CHARGE
        hitId++;hitType=s.type;hitPart=s.part ?: Part.BELLY;hitPower=power;punchLeft=s.left
        onImpact?.invoke(hitPart,hitType,power,if(s.left)-1 else 1)
    }
    private fun recordHit(s:Strike,heavy:Boolean){
        inc(Stat.HIT)
        if(s.part==Part.HEAD)inc(Stat.HEAD)
        if(s.part==Part.BELLY)inc(Stat.BELLY)
        if(heavy)inc(Stat.HEAVY)
        if(s.type==Punch.CHARGE)inc(Stat.CHARGE)
    }

    private fun launch(text:String){
        launchChain++;airLeft=AIR;aiDefend=0f
        feet.close();nextPosture=null;streak=0
        pendingRebound=!domain && mood!=Mood.WEAK && level>4 && queue.none{it.rope || it.rage} &&
            ai.rebounds(foe,bout.tier,launchChain)
        event(Cue.LAUNCH,text)
    }

    private fun daze(seconds:Float){
        stunEnemy=max(stunEnemy,seconds)
        aiDefend=0f;nextPosture=null
        feet.plant()
    }

    private fun planBreak(s:Strike,blocked:Boolean,heavy:Boolean,weakSpot:Boolean,dynamic:Boolean,
                          crit:Boolean,intensified:Boolean,locked:Boolean,interrupt:Boolean){
        if(!routine || taunting || transforming && level==21)return
        val charged=s.type==Punch.CHARGE
        val full=balance.attack(blocked,heavy,charged,weakSpot,locked || bracedReturn,
            counter>0f && counterWasDodge,crit,(if(recovering && !blocked && !locked)character.bonus else 0)+
                school.bonus(s,blocked || locked || bracedReturn,dynamic,heavy,interrupt))
        if(locked || bracedReturn)return
        val counterHit=counter>0f && !blocked && (!counterWasDodge || crit)
        val early=if(!breakAvailable)Follow.NONE else when {
            counterHit && dynamic && s.follows(counterPunch) -> Follow.SEQUENCE
            charged && crack!=null && dynamic -> Follow.TARGET
            intensified && dynamic -> Follow.RUSH
            else -> Follow.NONE
        }
        pendingFollow=when {
            counterHit && (full || early!=Follow.NONE) -> Follow.SEQUENCE
            early==Follow.TARGET -> Follow.TARGET
            full && blocked -> Follow.TARGET
            full -> Follow.RUSH
            else -> early
        }
        if(!full && early!=Follow.NONE)breakAvailable=false
    }

    /** Break a double-contact tie with the actual requirement shown to the
     * player. Never transfer an off-target hand's power to the selected side. */
    private fun lessonRank(s:Strike):Int{
        val part=s.part ?: return 0
        if(s.guardAtContact==true)return 1
        val goal=when(lesson){
            1 -> s.type==Punch.CHARGE
            5 -> part==Part.HEAD
            6 -> part==Part.BELLY && (s.heavy || s.type==Punch.CHARGE)
            else -> true
        }
        return if(goal)4 else if(lesson==6 && part==Part.BELLY)3 else 2
    }

    /** Remap only a measured near-flank hit for this exact red warning.
     * Never lend another glove a side, a power value or a guard bypass. */
    private fun flankContact(s:Strike):Strike{
        val side=s.sideContact ?: return s
        if(side!=readPart || side!=Part.LEFT && side!=Part.RIGHT ||
            s.part!=Part.CHEST && s.part!=Part.BELLY || s.guardAtContact==true ||
            blocks(s.part) || blocks(side) || armorPart==s.part ||
            armorPart==side && !armorExposed)return s
        return s.copy(part=side)
    }
    private fun selectContact(contact:Strike,heavyOnly:Boolean):Strike{
        val first=flankContact(contact)
        val second=contact.partner?.let(::flankContact) ?: return first
        fun priority(s:Strike):Int{
            if(teaching && lesson !in 2..4)return lessonRank(s)
            if(heavyOnly && !s.heavy && s.type!=Punch.CHARGE)return -1
            val zone=s.part ?: return 0
            if(s.guardAtContact ?: blocks(zone))return 1
            if(readRing==ReadRing.HIT)return if(zone==readPart)8 else 1
            val exposed=zone==opening || zone==fixedWeak
            val correct=exposed && answer?.accepts(s,s.heavy || aura>0f)!=false
            return when{
                correct && answer!=null -> 6
                zone==opening -> 5
                zone==fixedWeak && s.heavy -> 4
                s.heavy || zone==fixedWeak -> 3
                else -> 2
            }
        }
        return if(priority(second)>priority(first))
            second.copy(type=Punch.DOUBLE,partner=first.copy(partner=null)) else first
    }

    private fun strike(s:Strike,contactDue:Boolean){
        val part=s.part
        val blocked=part!=null && !taunting && (s.guardAtContact ?: blocks(part))
        // Chain.strike advances its cursor. Only the bonus visible before
        // that advance may earn a shortcut to an early break.
        val comboPrompt=active!=null && !armored && breakAvailable && crack==null &&
            chain.bonusAt(opening) && s.follows(learnedHint(chain.next))
        // A glove caught by the forearm can advance the attempt, but cannot count
        // as a successful hit on the body or complete the last step of a chain.
        val complete=chain.strike(if(blocked)s.copy(part=null) else s)
        if(part==null){
            streak=0;whiff()
            if(teaching && lesson !in 2..4)missedLesson(when(lesson){
                1 -> if(s.type==Punch.CHARGE)"亮金了 · 这拳打空了" else "长按鼠标，等拳套亮金"
                5 -> "打空了 · 瞄准脸颊金圈"
                6 -> "打空了 · 瞄准肚皮"
                else -> "打空了 · 瞄准奶蛙再打"
            })
            return
        }
        val charged=s.type==Punch.CHARGE
        val heavy=s.heavy || charged
        val plate=!blocked && part==armorPart && !armorExposed
        var cracked=false
        if(plate){
            armor=max(0,armor-(if(charged)3 else if(heavy)2 else 1)-(power?.pierce ?: 0))
            if(armor==0){inc(Stat.BREAK);cracked=true}
        }
        val pierce=!blocked && (!plate || cracked && heavy)
        val misread=taunting && part!=opening
        val dynamic=part==opening && (pierce || taunting)
        val vulnerable=(dynamic || pierce && part==fixedWeak) && !misread
        // Launch, stagger gates and technique points still reward aim and
        // timing. A damage roll cannot grant or remove those accomplishments.
        val precision=vulnerable && (heavy || dynamic)
        val t=active
        val correct=t!=null && vulnerable && answer?.accepts(s,heavy)!=false
        // A simultaneous contact cannot retroactively erase the opponent's blow.
        val interrupt=correct && !contactDue
        val wasArmored=armored
        val locked=wasArmored && !correct || trap && s.dash
        val nova=realm.spend(aura,s,pierce && !locked && !misread && !trap)
        val intensified=complete!=null && chain.bonus
        val wasTease=taunting
        if(!misread && wasTease)endTease()
        val before=breakValue
        val couldBreakEarly=breakAvailable
        if(drill=="GUARD")balance.attack(blocked,heavy,charged,vulnerable,true,false,precision)
        if(!misread && pierce && regularExchange)temper.contact(heavy)
        if(!misread)planBreak(s,blocked,heavy,vulnerable,dynamic,precision,intensified && comboPrompt,locked,interrupt)
        if(!misread && showBreak)breakFeedback.attack(before,breakValue,part,blocked,heavy,charged,vulnerable)
        val reduction=if(misread || blocked).3f else 1f
        val baseDamage=6*(if(charged)3 else if(heavy)2 else 1)
        val gearBoost=if(misread || blocked)1f else power?.strike(s,heavy,vulnerable,complete!=null,counter>0f,plate,nova) ?: 1f
        val openingBoost=if(!misread && pierce && !locked)bossLogic?.hit(s,interrupt,clock) ?: 1f else 1f
        val eligible=pierce && !misread
        if(rogue!=null && dodgeReply && counter>0f && counterWasDodge && eligible){
            rogueCounters++
            dodgeReply=false
        }
        val result=rogue?.hit(s,heavy,vulnerable,eligible,counter>0f,hp<maxHp*.5f)
        val crit=result?.critical ?: precision
        val classic=if(result!=null)1f else if(precision)1.55f else if(vulnerable)1.15f else 1f
        val oldShield=foeShield
        val damage=throughShield((baseDamage*classic*
            (if(plate && !pierce).45f else 1f)*reduction + (if(intensified)8f else if(complete!=null)4f else 0f)*reduction +
            (if(nova)PlayerRealm.BONUS else 0f))*DAMAGE_SCALE*gearBoost*openingBoost*(result?.scale ?: 1f))
        // A fatal blow goes directly to KO. There is no follow-up in which
        // to award its launch, so retain the ordinary heavy-critical credit.
        if(!training && (enemyHp<=damage || time<=0f))pendingFollow=Follow.NONE
        // A heavy weak-point hit can start a string at close range. Reserve
        // the launch for a completed break instead of bouncing after punch one.
        if(recovering && !blocked && !misread && !locked){
            weakComboLeft=ComboTiming.ARC
            aiDefend=0f
        }
        val launching=precision && heavy && !locked && !crossesSurge(damage) && pendingFollow==Follow.NONE && !trap && drill.isEmpty() &&
            (!(recovering || bracedReturn) || enemyHp<=damage)
        val power=if(launching || nova)3 else if(crit || heavy)2 else 1
        impact(s,power,blocked,plate,crit,nova)
        val pause=when{
            locked -> .018f
            precision -> .15f
            heavy -> .08f
            else -> .03f
        }
        // A finite hit-stop budget prevents even sustained high-rate contacts
        // from suspending opponent decisions or a pending reprisal indefinitely.
        val spend=min(strikePause,pause)
        freeze=max(freeze,spend)
        strikePause-=spend
        if(learnMoves)habits[s.type.habitSlot]++
        if(teaching){
            digits(s,damage,0f,crit)
            event(if(launching)Cue.LAUNCH else if(crit)Cue.CRIT else if(heavy)Cue.HEAVY else Cue.HIT)
            if(lesson in 2..4)return
            val good=when(lesson){
                0->true
                1->charged
                5->part==Part.HEAD && dynamic && crit
                else->part==Part.BELLY && launching
            }
            if(good)advanceLesson() else missedLesson(when(lesson){
                1 -> if(heavy)"这是勾拳 · 等亮金再松开" else "蓄力没满 · 亮金再打"
                5 -> "打到${part.label}了 · 改打脸颊金圈"
                else -> if(part!=Part.BELLY)"打到${part.label}了 · 改打肚皮" else "打中肚皮了 · 换重拳"
            })
            if(launching)airLeft=AIR
            return
        }
        lastContact=clock
        if(!blocked){
            recordHit(s,heavy)
            if(training && heavy && !heavyDrillHit){
                heavyDrillHit=true
                chargedDrillHit=charged
            }
            if(training && part==Part.BELLY && drill=="GUARD" && blocks(Part.HEAD))guardDrillHit=true
            if(s.dash)dashLanded=true
            if(!misread)streak++
            if(routine && !misread && !wasArmored && !wasTease){
                if(!resolveMeter.ready)pressureHold=max(pressureHold,spend)
                resolveMeter.hit(interrupt)
            }
        }
        if(vulnerable)inc(Stat.FOCUS)
        if(crit)inc(Stat.CRIT)
        if(precision)add(15)
        if(launching)inc(Stat.LAUNCH)
        if(complete!=null){
            combo=complete + if(intensified)" +" else ""
            comboLeft=s.left;comboTime=1.25f;inc(Stat.COMBO);add(25)
        }
        val points=10+(if(vulnerable)5 else 0)+(if(precision)10 else 0)+(if(complete!=null)20 else 0)+(if(launching)15 else 0)
        if(drill!="READ")score+=(points*reduction).roundToInt()
        hitCounted=hitCounted || !blocked
        // A domain breach belongs to this same glove. Combine it here so
        // the digit is still accurate when this is the knockout blow.
        val breachBonus=if(breach>0f)bout.health*DAMAGE_SCALE*(if(vulnerable).10f else .05f) else 0f
        if((!overtime || !blocked) && settleHit(s,damage+breachBonus,oldShield-foeShield,crit))return
        heavyCritKO=precision && heavy
        if(counter>0f && precision){
            if(dynamic)inc(Stat.RETURN)
            cancelCombo(counterRage)
            counterRage=null
            if(level==22){foe=1;nextForm=0}
            if(dodgeBonus){
                if(domain)domainEnergy=min(6,domainEnergy+1)
                dodgeBonus=false
            }
        }
        if(t!=null && interrupt){
            inc(Stat.INTERRUPT)
            val spent=couldBreakEarly && !breakAvailable
            afterAttack(precision,s)
            if(drill=="READ")aiWait=.55f
            // Completing the interrupted attack cannot itself refresh an early break
            // spent on this very same punch.
            if(spent && pendingFollow!=Follow.NONE)breakAvailable=false
            if(domain){
                val gain=if(precision){if(t.ultimate)6 else 2} else 1
                domainEnergy=min(6,domainEnergy+gain)
                if(t.ultimate && domainEnergy<6)exitDomain()
            }
        }
        if(breach>0f){
            inc(Stat.DOMAIN)
            exitDomain()
            if(vulnerable && enemyHp>0f)daze(3f)
        }
        val weight=if(charged)"蓄力重拳" else if(heavy)"重拳" else "普通拳"
        when{
            launching -> launch(if(nova)"拳域 · 破晓拳" else if(crit)"暴击 · 击飞" else "弱点 · 击飞")
            nova -> event(if(crit)Cue.CRIT else Cue.HEAVY,"拳域 · 破晓拳")
            blocked -> event(Cue.BLOCK,if(heavy)"$weight · 压制护架" else "被挡 · 换部位")
            trap -> event(Cue.WARNING,"假撤 · 留意反扑")
            locked -> event(if(heavy)Cue.HEAVY else Cue.HIT,"霸体 · $armorHint")
            crit ->event(Cue.CRIT,"$weight · 暴击")
            cracked ->event(Cue.ARMOR,"破甲")
            complete!=null ->event(Cue.COMBO,combo)
            plate -> event(Cue.ARMOR,"护甲剩余 $armor")
            heavy ->event(Cue.HEAVY,weight)
            else ->event(Cue.HIT,weight)
        }
        if(!wasTease && !interrupt && !launching && !locked)react(part,blocked,intensified)
        if(intensified && complete=="摇头晃脑" && active==null && !resolveMeter.ready && !bracedReturn)
            daze(1.2f)
    }

    companion object {
        internal const val DAMAGE_SCALE=.70f
        internal fun sideReadWindow(original:Float):Float=max(original,1.25f)
        const val AIR_BEAT=1.5f
        private const val GOLD_HOLD=.24f
        private const val PERFECT=.30f
        private const val FINISH_TIME=10f
        private const val RISE_TIME=FollowUp.RUSH_PREPARE
        private const val BREAK_TIME=1.2f
        private const val AIR=1.16f
        private const val LESSON_LIMIT=7f
        private val lessons=listOf("瞄准奶蛙，单击鼠标左键或右键",CHARGE_CUE,"按住 Q 左防",
            "按 S 下闪躲横扫","按 A 或 D 侧闪","打脸颊金圈 · 普通拳也行","重拳打肚皮，击飞奶蛙")
    }
}
