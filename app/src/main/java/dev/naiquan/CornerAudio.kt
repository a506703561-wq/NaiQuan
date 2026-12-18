package dev.naiquan

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.SoundPool
import android.os.SystemClock
import android.util.Log
import dev.naiquan.data.SoundSettingsRepository

/** One foreground voice. Defense calls cancel banter, never the other way round. */
class CornerAudio(private val ctx:Context,private val b:SoundSettingsRepository){
    internal var onPowerSound:((String)->Unit)?=null
    private val power=PowerSounds(ctx){result->onPowerSound?.invoke(result) ?: Log.i("NaiPower",result)}
    private var powerHit=0
    private val attrs=AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build()
    private val pool=SoundPool.Builder().setMaxStreams(18).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    // SoundPool.load only allocates an id. Wait for the decoder before
    // interrupting another cue, then let the live HUD validate the request.
    private val decoded=java.util.concurrent.ConcurrentHashMap.newKeySet<Int>()
    init {
        pool.setOnLoadCompleteListener { _,id,status ->
            if(status==0)decoded.add(id) else Log.w("NaiVoice","decode failed id=$id status=$status")
        }
    }
    private val sounds=mapOf("hit" to R.raw.hit,"boom" to R.raw.boom,"crack" to R.raw.crack,
        "shake" to R.raw.ring_shake_step,"shakeDone" to R.raw.ring_shake_done,
        "block" to R.raw.block,"chime" to R.raw.chime,"bell" to R.raw.bell,
        "short" to R.raw.tick,"win" to R.raw.win,"loss" to R.raw.loss,"boing" to R.raw.boing,
        "air" to R.raw.air,"bass" to R.raw.bass,"arp" to R.raw.arp,"snare" to R.raw.snare,
        "critical" to R.raw.ring_critical,"perfect" to R.raw.ring_perfect,
        "plate" to R.raw.ring_plate,"fissure" to R.raw.ring_fissure,"shatter" to R.raw.ring_shatter,
        "pulse" to R.raw.ring_pulse,"takeoff" to R.raw.ring_takeoff,"warning" to R.raw.ring_warning,
        "goldHit" to R.raw.ring_gold_hit,"goldLaunch" to R.raw.ring_gold_launch,
        "goldFinish" to R.raw.ring_gold_finish,"finish" to R.raw.ring_finish,
        "nova" to R.raw.ring_nova,"stands" to R.raw.ring_stands,
        "meterGain" to R.raw.ring_meter_gain,"meterTight" to R.raw.ring_meter_tight,
        "meterGuard" to R.raw.ring_meter_guard,"meterDodge" to R.raw.ring_meter_dodge,
        "meterRelease" to R.raw.ring_meter_release)
        .mapValues{pool.load(ctx,it.value,1)}
    private val clips=mapOf(
        "laugh" to R.raw.box_laugh, "shrimp" to R.raw.vo_shrimp, "skill" to R.raw.vo_skill,
        "bloom" to R.raw.vo_bloom,"chainCall" to R.raw.vo_chain,"dashCall" to R.raw.vo_dash,
        "high" to R.raw.vo_high,"andy" to R.raw.vo_andy,"cheer" to R.raw.vo_cheer,
        "counter" to R.raw.vo_counter,"chain" to R.raw.nq_hint_coach_live_chain,
        "focus" to R.raw.nq_hint_coach_live_focus,"brace" to R.raw.nq_hint_coach_live_brace,
        "5" to R.raw.break_free,"6" to R.raw.finish_it,"8" to R.raw.alarm_left,
        "9" to R.raw.alarm_right,"10" to R.raw.alarm_both,"11" to R.raw.teach_0,
        "12" to R.raw.teach_1,"13" to R.raw.teach_2,"14" to R.raw.teach_3,
        "15" to R.raw.teach_4,"16" to R.raw.teach_5,"17" to R.raw.teach_6,
        "master1" to R.raw.master_1,"master2" to R.raw.master_2,
        "master3" to R.raw.master_3,"master4" to R.raw.master_4,
        "master5" to R.raw.master_5,"master6" to R.raw.master_6
    ).mapValues{pool.load(ctx,it.value,2)}
    // Short local coaching takes share the foreground voice, not another player.
    // Keep the existing combat samples first in the asynchronous loading order.
    private val reminders=promptClips.filterKeys{
        !it.startsWith("coach_live_") && (!it.startsWith("menu_") || it=="menu_ending_look")
    }
        .mapValues{pool.load(ctx,it.value.raw,2)}
    // The longer menu explanations dominate the recorded material. Decode
    // them as needed rather than retaining the entire library on the headset.
    private val menuClips=LinkedHashMap<String,Int>(24,.75f,true)
    private var failureVoice:MediaPlayer?=null
    private var failureSpoken=false
    internal var collectPrompts:(() -> Unit)?=null
    private class Reminder(val key:String){
        val powerCue=key=="coach_heavy_hit" || key=="coach_charge_hit" ||
            key=="battle_full_l" || key=="battle_full_r"
        var seen=0L
        var played=false
        var spokeAt=-1L
        var retryAt=0L
        var priority=0
        var speed=1f
    }
    private val history=linkedMapOf<String,Reminder>()
    private var voiceFrame=1L
    private var candidate:Reminder?=null
    private var speaking:Reminder?=null
    private var voiceGapUntil=0L
    private var safetyPrompt=false
    private var line=0
    private var lineKey=""
    private var shopLine=""
    private var shopDeadline=0L
    private var actorLine=false
    private var alarmLine=false
    private var quietUntil=0L
    private var laughAt=0L
    private var chatterAt=0L
    private var lobbyAt=0L
    private var playing:String?=null
    private var player:MediaPlayer?=null
    private var retryAt=0L
    private var retried=false
    private var ready=false
    private var stopped=false
    private var recordingMic=false
    private var trackRunning=false
    private var menuPaused=false
    private var handPaused=false
    private var effectsOn=b.sounds
    private val now get()=SystemClock.elapsedRealtime()

    // These slots hold effect handles only. A stop in the arena never cuts the coach.
    private val streams=IntArray(24)
    private var surgeMix:SurgeSounds?=null
    private var surgeFrame:BossSurge?=null
    private val soundtrack=SurgeSoundtrack(attrs)
    private var backingGain=1f
    internal suspend fun prepareSurge(kind:TrailBoss?)=soundtrack.prepare(ctx.resources,kind)
    private var cursor=0
    private var heart=0
    private var heartDucked=false
    private var heartbeatOnly=false
    private val shakeScale=ShakeScale()
    private var shakeStream=0
    private var shakeUntil=0L
    private var shakeNote=ShakeNote.FIRST
    private var shakeDucked=false
    private var lastHit=0
    private var hitAt=0L
    private var lastBlock=0
    private var lastHurt=0
    private var lastWhiff=0
    private var whiffAt=0L
    private var pendingWhiff=false
    private var pendingHurt=false
    private var pendingCombo=false
    private var missedFollow=false
    private var defendedThisFrame=false
    private var contacts=0
    private var incoming=Guard.NONE
    private var currentRead:ReadRing?=null
    private var readCueId=-1
    private var readCorrectionId=-1
    private var readWindowId=-1
    private var readSuccessId=0
    private var readStream=0
    private var demoBeat=-1
    private var called=false
    private var timingTone=false
    private var timingStream=0
    private var chargeInput:Motion?=null
    private var lifting=false
    private var launchedThisFrame=false
    private var boundFight:Fight?=null
    // Track the instruction still on screen, not a backlog of prior actions.
    private var lesson:SkillPractice?=null
    private var lessonTracked=true
    private var wasDemo=false
    private var wasFeedback=false
    private var misses=0
    private var prompt=""
    private var promptAt=Long.MAX_VALUE
    private var heldAt=0L
    private var promptEnd=0L
    private var correctionAt=0L
    private var cueGapUntil=0L
    private var signalRetry=0L
    private var signalAfter=0L
    private var timingAt=0L
    private val basicLines=arrayOf("11","12","13","14","15","16","17")
    private var meterGainId=0
    private var meterStartId=0
    private var meterGate=Gate.NONE
    private var meterTickAt=0L
    private var meterTight=false
    private var meterStream=0
    private var gold=false
    private var announcedRebound=false
    private var lowHealthSpoken=false
    private var impactLanded=false
    private var stagedVictory=false
    private var chargingUltimate=false
    private var silentFinish=false
    private var lastReaction=0
    private var firstDefeatBeat=false
    private var recentLine=""
    private val recentByScene=mutableMapOf<String,String>()
    private val banks=mapOf(
        "heart" to listOf("bloom","cheer","shrimp"),
        "wave" to listOf("cheer","andy","laugh"),
        "head" to listOf("andy","bloom","cheer"),
        "pat" to listOf("laugh","counter","andy"),
        "belly" to listOf("laugh","shrimp","high"),
        "tease" to listOf("shrimp","chainCall","laugh"),
        "soft" to listOf("bloom","cheer","andy"),
        "elite" to listOf("skill","dashCall","counter"),
        "quick" to listOf("andy","chainCall","cheer"),
        "challenger" to listOf("dashCall","shrimp","counter"),
        "champion" to listOf("cheer","chainCall","bloom"),
        "surprise" to listOf("high","shrimp","laugh"),
        "panic" to listOf("high","andy","counter"),
        "defeat" to listOf("andy","counter","chainCall"),
        "taunt" to listOf("shrimp","chainCall","laugh"),
        "rebound" to listOf("shrimp","counter","dashCall")
    )
    private val clipLength=mapOf(
        "laugh" to 3640L,"shrimp" to 1420L,"skill" to 1460L,"bloom" to 1290L,
        "chainCall" to 990L,"dashCall" to 1085L,"high" to 1465L,"andy" to 1500L,
        "cheer" to 990L,"counter" to 665L,
        "master1" to 2102L,"master2" to 5424L,"master3" to 1786L,"master4" to 1958L,
        "master5" to 2036L,"master6" to 1430L,
        // Durations of the actual instructions, before playback-rate conversion.
        "5" to 990L,"6" to 1560L,"8" to 415L,"9" to 495L,"10" to 497L,
        "11" to 1645L,"12" to 2422L,"13" to 1705L,"14" to 1280L,
        "15" to 1440L,"16" to 1905L,"17" to 2103L,
        "chain" to promptClips.getValue("coach_live_chain").ms.toLong(),
        "focus" to promptClips.getValue("coach_live_focus").ms.toLong(),
        "brace" to promptClips.getValue("coach_live_brace").ms.toLong()
    )

    private fun fx(name:String,gain:Float,rate:Float=1f,priority:Int=1,pan:Float=0f,meter:Boolean=false):Int{
        if(stopped || !b.sounds || heartbeatOnly || recordingMic)return 0
        val clip=sounds[name] ?: return 0
        val level=gain.coerceIn(0f,1f)
        // A fast counter can break the opponent before the ready chord has finished.
        if(meter && meterStream!=0)pool.stop(meterStream)
        val stream=pool.play(clip,level*(1f-pan.coerceAtLeast(0f)),
            level*(1f+pan.coerceAtMost(0f)),priority,0,rate.coerceIn(.5f,2f))
        if(meter)meterStream=stream
        if(stream!=0){
            // Never lose the handle of a long sample under a burst of shorter ones.
            if(streams[cursor]!=0)pool.stop(streams[cursor])
            streams[cursor]=stream
            cursor=(cursor+1)%streams.size
        }
        return stream
    }
    fun play(name:String,volume:Float=.82f,rate:Float=1f){
        if(name=="laugh"){laugh();return}
        if(silentFinish && (name=="boing" || name=="air"))return
        fx(name,volume,rate)
    }
    private fun stopEffects(){
        surgeMix?.stop()
        surgeFrame=null
        power.stop()
        chargeInput=null
        shakeStream=0;shakeUntil=0L
        meterStream=0;timingStream=0;readStream=0
        for(i in streams.indices){
            if(streams[i]!=0)pool.stop(streams[i])
            streams[i]=0
        }
    }

    fun cut(){
        shopLine=""
        // Club cuts the voice before opening the pause page. Keep an unfinished
        // instruction eligible only while that same action is still displayed.
        if(prompt.isNotEmpty() && lineKey==prompt && quietUntil>(if(heldAt!=0L)heldAt else now)+180L)
            promptAt=now+100L
        if(line!=0)pool.stop(line)
        if(speaking!=null)voiceGapUntil=0L
        line=0;lineKey="";quietUntil=0L;heldAt=0L;actorLine=false;alarmLine=false;speaking=null
    }

    /** Warnings, challenge and retreat share the existing foreground voice.
     * A faster follow-up punch replaces a warning; no stale lines queue up. */
    internal fun master(index:Int){
        if(index !in 1..6 || stopped || recordingMic || !b.voice)return
        shopLine="master$index"
        shopDeadline=now+450L
    }

    // Losing tracking a syllable into a cue should not consume its only
    // delivery. A retry still requires this exact token and enough time.
    private fun interruptPrompt(){
        val active=speaking
        val stamp=now
        if(active!=null && active.priority<5 && stamp-active.spokeAt<quietUntil-stamp){
            active.played=false
            active.spokeAt=-1L
        }
        cut()
    }

    private fun sampleFor(key:String,raw:Int):Int{
        reminders[key]?.let{return it}
        menuClips[key]?.let{return it}
        if(menuClips.size>=24){
            val oldest=menuClips.keys.first()
            menuClips.remove(oldest)?.let{decoded.remove(it);pool.unload(it)}
        }
        val id=pool.load(ctx,raw,2)
        if(id!=0)menuClips[key]=id
        return id
    }

    /** Submit visible instructions each frame. One appearance of a token is
     * spoken once, even after the cooldown. No queue outlives a HUD action. */
    internal fun remind(key:String,priority:Int=2,token:String=key,windowMs:Int=0,cooldownMs:Int=3000){
        if(stopped || recordingMic || !b.voice || windowMs<0)return
        if(!menuPaused && boundFight?.surge!=null && priority<5)return
        val clip=promptClips[key] ?: return
        val rank=priority.coerceIn(1,5)
        if(heartbeatOnly && rank<4 || handPaused && rank<5)return
        if(rank==5)safetyPrompt=true
        var state=history[token]
        // The window constrains a new start, not the rest of a line already
        // in flight. A continuously shrinking window must not cut its own cue.
        if(state!=null && state.key==key && state===speaking && now<quietUntil){
            state.seen=voiceFrame
            return
        }
        val speed=if(windowMs==0)1f else maxOf(1f,clip.ms.toFloat()/windowMs)
        if(speed>(if(rank>=4)1.38f else 1.24f))return
        if(state==null || state.key!=key){
            // Attack tokens contain an increasing sequence number.
            if(history.size>=192)history.remove(history.keys.first())
            state=Reminder(key)
            history[token]=state
        }
        val stamp=now
        if(state.seen<voiceFrame-1L){
            state.played=state.spokeAt>=0L && stamp-state.spokeAt<cooldownMs
            state.retryAt=0L
        }
        state.seen=voiceFrame
        state.priority=rank
        state.speed=speed
        val best=candidate
        if(best==null || rank>best.priority || rank==best.priority && !state.played && best.played)
            candidate=state
    }

    private fun instructionPriority(f:Fight?,stamp:Long):Int{
        if(f==null || f.resuming || handPaused)return 0
        if(signalRetry!=0L || alarmLine && stamp<quietUntil)return 4
        if(prompt.isEmpty() || promptAt==Long.MAX_VALUE &&
            (lineKey!=prompt || stamp>=quietUntil && heldAt==0L))return 0
        return if(f.follow!=Follow.NONE || f.phase==Phase.FINISH ||
            f.stun>0f || f.level==0 && f.guard!=Guard.NONE)3 else 2
    }

    /** Resolve speech once, after the final state of both hands is known.
     * 5 safety / tracking, 4 incoming action, 3 timed task, 2 coach, 1 menu. */
    private fun dispatchSpeech(f:Fight?){
        safetyPrompt=false
        collectPrompts?.invoke()
        val selected=candidate
        candidate=null
        val frame=voiceFrame++
        if(stopped || recordingMic || !b.voice)return
        val stamp=now
        // A continuing safety notice still owns the lane after its one
        // announcement. Do not fill the silence with "punch" or "guard".
        if(safetyPrompt && line!=0 && speaking?.priority!=5)interruptPrompt()
        val shop=shopLine
        if(shop.isNotEmpty()){
            if(safetyPrompt || stamp>shopDeadline || (selected?.priority ?: 0)>=3 ||
                instructionPriority(f,stamp)>=3){
                shopLine=""
            }else{
                // Wait for a cold decode without starting the generic shop
                // explanation. Leaving the page or pausing calls cut().
                if(clips.getValue(shop) !in decoded)return
                cut()
                voice(shop,clipLength.getValue(shop),actor=true)
                return
            }
        }
        // The mirror reveal and its spoken "look" cue share a 1.7 s beat.
        // Leave room for the original laugh before the one-second instruction.
        // Ordinary menu narration can wait for a character's voice to finish.
        if(actorLine && stamp<quietUntil && selected!=null && selected.key.startsWith("menu_") &&
            (selected.priority<=2 || selected.key=="menu_ending_look" && lineKey=="laugh" &&
                quietUntil-stamp>3100L))return
        val fallback=instructionPriority(f,stamp)
        val active=speaking
        if(active!=null && stamp<quietUntil){
            val urgent=selected!=null && selected!==active && !selected.played &&
                selected.priority>active.priority
            // An untimed recommendation (even "left charged") becomes stale
            // as soon as its action disappears. Stop it even if the next call
            // cannot fit, is cooling down, or is still being decoded.
            if(active.seen!=frame || urgent || fallback>active.priority)cut()
            else return
        }
        if(selected!=null && !selected.played && (!safetyPrompt || selected.priority==5) &&
            selected.priority>=fallback &&
            (selected.priority>=3 || stamp>=voiceGapUntil)){
            if(fallback==3 && selected.priority==3 && f!=null && lineKey==prompt &&
                stamp<quietUntil && (f.follow!=Follow.NONE || f.phase==Phase.FINISH))
                return
            if(stamp<selected.retryAt)return
            val clip=promptClips[selected.key] ?: return
            val sample=sampleFor(selected.key,clip.raw)
            if(sample==0 || sample !in decoded){
                if(selected.powerCue && selected.retryAt==0L)
                    onPowerSound?.invoke("voice=${selected.key} result=loading")
                selected.retryAt=stamp+if(sample==0)100L else 12L
                return
            }
            val rank=selected.priority
            val gain=if(rank>=4).87f else .81f
            cut()
            line=pool.play(sample,gain,gain,5,0,selected.speed)
            if(line==0){
                if(selected.powerCue && selected.retryAt==0L)
                    onPowerSound?.invoke("voice=${selected.key} result=playFailed")
                // SoundPool may still be decoding on cold entry. Retry only
                // while this exact hint is visible and the clip still fits.
                selected.retryAt=stamp+65L
                return
            }
            selected.played=true
            if(selected.powerCue)onPowerSound?.invoke("voice=${selected.key} result=started stream=$line")
            if(selected.key.startsWith("menu_"))
                Log.i("NaiVoice","started ${selected.key} stream=$line")
            selected.spokeAt=stamp
            speaking=selected
            quietUntil=stamp+(clip.ms/selected.speed).toLong()
            voiceGapUntil=quietUntil+140L
            if(rank>=4)signalRetry=0L
            if(rank<5 && fallback!=0 && prompt.isNotEmpty())promptAt=Long.MAX_VALUE
            return
        }
        // Legacy direction samples are fallbacks. Never start an old call
        // during onCue and immediately replace it with a more specific line.
        if(f!=null && !safetyPrompt && !heartbeatOnly && !handPaused && signalRetry!=0L && stamp>=signalRetry){
            if(f.readRing!=null || f.guard==Guard.NONE || !f.canDefend || f.qte<=f.perfectWindow && !f.resuming){
                signalRetry=0L
                return
            }
            val key=f.guard.classicCall(f.rescue,f.rikaAssist)
            if(key==null){signalRetry=0L;return}
            signalRetry=if(instruction(key))0L else stamp+65L
        }
    }
    private fun voice(key:String,length:Long,speed:Float=1f,gain:Float=.94f,actor:Boolean=false,
                      repeatable:Boolean=false):Boolean{
        if(!b.voice || stopped || heartbeatOnly || recordingMic)return false
        // Only another instruction can interrupt a live instruction.
        if(actor && (safetyPrompt || !actorLine && now<quietUntil))return false
        val clip=clips[key] ?: return false
        cut()
        line=pool.play(clip,gain,gain,if(actor)4 else 5,0,speed)
        if(line==0)return false
        lineKey=key
        quietUntil=now+(length/speed).toLong()
        actorLine=actor
        alarmLine=key=="8" || key=="9" || key=="10"
        if(actor)recentLine=key
        if(key=="laugh" && !repeatable)laughAt=now+12000
        return true
    }
    fun laugh(reveal:Boolean=false){
        if(!reveal && (now<laughAt || now<quietUntil))return
        voice("laugh",3640L,actor=true)
    }
    /** Mirror gestures already have an entry and release threshold. They
     * can restart their own laugh, never a countdown or other instruction. */
    fun mirrorLaugh(){
        if(!b.sounds || now<quietUntil && (!actorLine || lineKey!="laugh"))return
        voice("laugh",3640L,actor=true,repeatable=true)
    }
    private fun instructionSpeed(key:String)=when(key){
        "8","9","10"->1.17f
        // Fit the original beginner action lines into the 1.2 s threat.
        "13"->1.46f
        "14"->1.10f
        "15"->1.23f
        "5","6", in basicLines -> 1.01f
        else->1f
    }
    private fun instruction(key:String):Boolean{
        return voice(key,clipLength[key] ?: return false,instructionSpeed(key),.81f)
    }
    fun speak(id:Int){
        if(id in 8..10 && (boundFight?.readRing!=null || boundFight?.rescue==true || boundFight?.guard==Guard.EITHER))return
        if(id in 8..10)instruction(id.toString()) else coach(id.toString())
    }
    fun coach(key:String){
        val known=key.takeIf{it in clipLength}.orEmpty()
        if(boundFight==null)instruction(known) else setPrompt(known)
    }
    // BattlePrompts owns both the red-circle start and each sequence arrow.
    // A generic "follow the arrow" here delays the first hand-specific call.
    private fun followKey(kind:Follow)=when(kind){
        Follow.TARGET->"focus";else->""
    }
    fun follow(kind:Follow)=coach(followKey(kind))
    private fun variation(scene:String,pitch:Float=1f,gain:Float=.94f,budgetMs:Int=0):Boolean{
        if(!b.voice || stopped || heartbeatOnly || recordingMic)return false
        val bank=banks[scene] ?: return false
        val old=recentByScene[scene]
        val begin=kotlin.random.Random.nextInt(bank.size)
        var choice=""
        for(i in bank.indices){
            val key=bank[(begin+i)%bank.size]
            if(key=="laugh" && now<laughAt)continue
            if(key==recentLine)continue
            choice=key
            if(key!=old)break
        }
        if(choice.isEmpty())return false
        val duration=clipLength.getValue(choice)
        val rate=when{
            choice=="laugh" -> 1f
            budgetMs>0 -> maxOf(pitch,duration.toFloat()/budgetMs).coerceAtMost(1.5f)
            else -> pitch
        }
        if(!voice(choice,duration,rate,gain,true))return false
        recentByScene[scene]=choice
        return true
    }
    fun lobby(action:String){
        if(now<lobbyAt || now<quietUntil)return
        if(variation(action))lobbyAt=now+1850
    }
    fun entrance(f:Fight){
        val scene=when(f.introMood){
            2 -> "surprise"
            1 -> "challenger"
            -1 -> "champion"
            else -> when(f.foe){
                5,8,9,12 -> "soft"
                6,10,11 -> "elite"
                2,3,4 -> "quick"
                else -> "champion"
            }
        }
        variation(scene,.98f+.024f*f.introVariant)
        chatterAt=now+4300
    }
    private fun banter(name:String){
        if(now<quietUntil || now<chatterAt)return
        if(voice(name,clipLength[name] ?: 1500L,actor=true))chatterAt=now+6800
    }

    /** Capture the same practice object Club is about to advance. During a
     * frozen demonstration Fight.step never runs, so Fight.paused alone is insufficient. */
    internal fun guide(practice:SkillPractice?,tracked:Boolean){
        lesson=practice
        lessonTracked=tracked
        wasDemo=practice?.showing==true
        wasFeedback=(practice?.wait ?: 0f)>0f
    }
    private fun setPrompt(key:String){
        if(key==prompt)return
        if(prompt.isNotEmpty() && lineKey==prompt)cut()
        prompt=key
        promptAt=if(key.isEmpty())Long.MAX_VALUE else 0L
        promptEnd=0L;correctionAt=0L
    }
    private fun visiblePrompt(f:Fight,p:SkillPractice?):String=when{
        f.phase==Phase.FINISH -> "6"
        f.phase!=Phase.FIGHT || f.canSkip || p!=null && (p.wait>0f || p.canSkip) -> ""
        f.stun>0f -> "5"
        p!=null && p.showing -> when(p.skill){
            // These three demonstrations explain how to earn a break first.
            // Say the action when its actual arrows or target appear instead.
            GymSkill.RUSH,GymSkill.CHAIN,GymSkill.TARGET -> ""
            else -> p.skill.clip.takeIf{it in clipLength}.orEmpty()
        }
        f.follow!=Follow.NONE && f.followLeft>0f -> followKey(f.follow)
        // "Stay upright and wait" is the instruction until the actual attack.
        f.level==0 && f.lesson in 2..4 && (f.guard==Guard.NONE || f.qte<=0f) -> ""
        f.level==0 && f.drill.isEmpty() -> basicLines.getOrNull(f.lesson).orEmpty()
        else -> ""
    }
    private fun holdInstruction(){
        if(prompt.isNotEmpty() && line!=0 && lineKey==prompt && now<quietUntil){
            heldAt=now
            pool.pause(line)
        }else interruptPrompt()
    }
    private fun guideFrame(f:Fight){
        val p=lesson
        val stamp=now
        if(handPaused || f.resuming || stopped || heartbeatOnly || recordingMic)return
        if(p!=null && p.showing && p.skill==GymSkill.READ){
            // Use the same beat and dodge as the voiced demonstration.
            val beat=p.demoVoiceBeat
            if(beat!=demoBeat){
                demoBeat=beat
                val move=readLessonMoves[beat]
                readCall(if(move.dodge==Dodge.NONE)ReadRing.HIT else ReadRing.EVADE,move.dodge,move.open)
            }
        }else demoBeat=-1
        if(p!=null && wasDemo && !p.showing && f.guard==Guard.NONE && f.follow==Follow.NONE &&
            p.skill!=GymSkill.READ && p.skill!=GymSkill.ESCAPE){
            // Guard and break exercises already play their own start sound.
            fx("short",.40f,1.29f,2)
        }
        if(p!=null && !wasFeedback && p.wait>0f && p.skill!=GymSkill.ESCAPE){
            if(!p.passed){
                if(!pendingHurt)fx("short",.39f,.76f,2)
            }else if(p.skill!=GymSkill.HEAVY && !pendingCombo && !defendedThisFrame && !f.followWon && !pendingHurt &&
                !(p.skill==GymSkill.READ && f.readPerfect)){
                fx("chime",if(contacts>0).34f else .47f,1.12f,2)
            }
        }
        if(missedFollow && f.follow!=Follow.NONE && f.followLeft>0f && stamp>=correctionAt){
            // A later punch in the same sample may have already corrected the
            // move. Wait for the final on-screen arrow before pointing to a hand.
            fx("short",.30f,.79f,1,nextHand(f))
            correctionAt=stamp+400L
        }
        if(f.level==0 && f.drill.isEmpty()){
            if(f.failures>misses){
                if(!defendedThisFrame && contacts==0)fx("short",.32f,.80f,2)
                // One reminder per failed attempt. A burst of misses while
                // the same line is still playing must never restart it.
                if(!f.canSkip && promptEnd>0L && stamp>=promptEnd+550L &&
                    (speaking==null || stamp>=quietUntil))
                    promptAt=stamp+160L
            }
            misses=f.failures
        }
        if(safetyPrompt || prompt.isEmpty() || !b.voice || heldAt==0L && stamp<promptAt ||
            speaking!=null && stamp<quietUntil)return
        val length=(clipLength[prompt] ?: return)/instructionSpeed(prompt)
        val left=when{
            f.phase==Phase.FINISH -> f.finishLeft
            f.stun>0f -> f.stun
            f.follow!=Follow.NONE -> f.followLeft
            f.level==0 && f.guard!=Guard.NONE -> f.qte
            // Use the demonstration's clock; it stops when either hand is lost.
            p!=null && p.showing && p.progress>0f -> p.time*(1f-p.progress)/p.progress
            else -> Float.POSITIVE_INFINITY
        }
        val budget=left*1000f+70f
        if(heldAt!=0L){
            val gap=stamp-heldAt
            // If only the words after the pause still fit, use the paused
            // sample even on a longer dropout. Never restart over the next step.
            if(lineKey==prompt && quietUntil-heldAt<=budget && (gap<600L || budget<length)){
                pool.resume(line)
                quietUntil+=gap
                promptEnd=quietUntil
                heldAt=0L
                return
            }
            cut()
        }
        if(stamp<promptAt || stamp<cueGapUntil || alarmLine && stamp<quietUntil || budget<length)return
        if(instruction(prompt)){
            promptAt=Long.MAX_VALUE
            promptEnd=quietUntil
        }else{
            // A cold SoundPool can still be loading the first instruction.
            promptAt=stamp+90L
        }
    }

    /** Feed each cue, including multiple events in one frame. The displayed cue is still free to change. */
    fun bind(f:Fight,legendary:Boolean){
        setHeartbeat(false)
        stopEffects()
        cut()
        candidate=null;history.clear();voiceGapUntil=0L;safetyPrompt=false
        resetFrame()
        setPrompt("")
        guide(null,true)
        misses=0;cueGapUntil=0L;signalRetry=0L;signalAfter=0L;timingAt=0L
        handPaused=false
        incoming=Guard.NONE;called=false;timingTone=false
        currentRead=null;readCueId=-1;readCorrectionId=-1;readWindowId=-1
        readSuccessId=f.readSuccessId;demoBeat=-1
        lastBlock=f.playerBlockId
        lastHurt=f.playerHurtId
        lastWhiff=f.whiffId
        whiffAt=0L;lifting=false
        boundFight=f
        if(f.bossLogic!=null && surgeMix==null)surgeMix=SurgeSounds(ctx,pool,decoded)
        shakeScale.reset(f.shakes)
        f.onShakeCount={count->shakeCount(f,count)}
        gold=legendary
        power.begin()
        powerHit=f.hitId
        lastHit=f.hitId
        hitAt=0L
        meterGainId=f.breakGainId
        meterStartId=f.breakStartId
        meterGate=f.breakGate
        meterTickAt=0L
        meterTight=false
        chatterAt=0L
        lastReaction=0
        announcedRebound=false
        lowHealthSpoken=false
        impactLanded=false
        stagedVictory=false
        firstDefeatBeat=false
        chargingUltimate=false
        silentFinish=false
        val prior=f.onImpact
        f.onImpact={part,punch,strength,hand->
            prior?.invoke(part,punch,strength,hand)
            powerContact(f,hand)
        }
        f.onCue={ event(f,it) }
    }

    // A clock expiring can also clear stun. Listen to the accepted movement
    // itself, never the timer, an animation edge or a sampled hand pose.
    private fun shakeCount(f:Fight,count:Int){
        if(f!==boundFight || count!=f.shakes)return
        val practice=lesson
        val audible=b.sounds && !stopped && !menuPaused && !recordingMic && !heartbeatOnly &&
            f.phase==Phase.FIGHT && !f.paused && !f.resuming && !f.canSkip &&
            (practice==null || !practice.showing && practice.wait<=0f && !practice.canSkip)
        val note=shakeScale.take(count,audible) ?: return
        val stamp=now
        shakeDucked=stamp<quietUntil
        shakeNote=note
        shakeStream=fx(note.sound,note.volume(shakeDucked),note.rate,3)
        if(shakeStream!=0)shakeUntil=stamp+if(note==ShakeNote.DONE)185L else 135L
    }

    // CRIT, COMBO, ARMOR and LAUNCH all replace HEAVY as the headline cue.
    // Read the original contact while this hit's flags are still current.
    private fun powerContact(f:Fight,hand:Int){
        if(f!==boundFight || f.hitId==powerHit || f.hitBlocked || f.phase==Phase.IMPACT ||
            f.surge!=null || f.domainRescue || lesson?.showing==true)return
        val tone=when{
            f.hitType==Punch.CHARGE -> PowerTone.CHARGED
            f.hitNaturalHeavy -> PowerTone.HEAVY
            else -> return
        }
        powerHit=f.hitId
        if(stopped || recordingMic || heartbeatOnly)return
        power.play(tone,hand,f.hitId,now,b.sounds)
    }

    /** One update consumes one sample. Skipped input, a demonstration or
     * an early return to the menu cannot leave a charging bed behind. */
    internal fun chargeFrame(motion:Motion){chargeInput=motion}

    // Sample the visible performance, then mix after priority speech has been chosen.
    internal fun surge(s:BossSurge?){
        surgeFrame=s
        if(s==null)surgeMix?.stop()
    }

    private fun mixCharge(f:Fight?){
        val m=chargeInput
        chargeInput=null
        if(m==null || f==null || f!==boundFight || f.surge!=null || stopped || recordingMic || heartbeatOnly ||
            handPaused || safetyPrompt || !f.chargeCueAllowed || (lesson?.wait ?: 0f)>0f ||
            lesson?.showing==true || lesson?.canSkip==true)return power.cancelCharge()
        val stamp=now
        val mask=when{
            pendingHurt || contacts>0 || defendedThisFrame -> .52f
            called || timingTone || f.qte>0f -> .61f
            stamp<quietUntil -> .70f
            else -> 1f
        }
        power.charge(m,f.phase==Phase.FINISH,gold,stamp,b.sounds,mask)
    }

    private fun resetFrame(){
        contacts=0;pendingHurt=false;pendingWhiff=false;pendingCombo=false;defendedThisFrame=false
        missedFollow=false;launchedThisFrame=false
    }
    private fun cancelSignal(){
        if(alarmLine)cut()
        if(readStream!=0){pool.stop(readStream);readStream=0}
        if(timingStream!=0){pool.stop(timingStream);timingStream=0}
        called=false;timingTone=false;signalRetry=0L
    }
    private fun direction(guard:Guard)=when(guard){
        Guard.LEFT->-.38f
        Guard.RIGHT->.38f
        else->0f
    }
    private fun nextHand(f:Fight):Float{
        if(f.follow!=Follow.SEQUENCE || f.followHits>=f.followGoal || f.followLeft<=0f || f.enemyHp<=0f)return 0f
        return when(f.nextLeft){true->-.31f;false->.31f;null->0f}
    }

    /** One timbre per action. A flank is a target, not a required striking hand.
     * Duck and lean use different sweep speeds without implying a dodge side. */
    private fun readCall(ring:ReadRing,dodge:Dodge,part:Part?):Int{
        val gain=if(!actorLine && now<quietUntil).68f else 1f
        return when(ring){
            ReadRing.HIT->fx("short",.80f*gain,1.53f,2,when(part){
                Part.LEFT->-.25f;Part.RIGHT->.25f;else->0f
            })
            ReadRing.EVADE->fx("air",.83f*gain,if(dodge==Dodge.DUCK).77f else 1.37f,2)
        }
    }

    /** Read the final verdict once per frame. A second strike from the same
     * sample can solve a red prompt after the first glove missed its mark. */
    private fun readFeedback(f:Fight){
        val success=if(f.readSuccessId!=readSuccessId)f.readSuccess else null
        readSuccessId=f.readSuccessId
        if(stopped || heartbeatOnly || recordingMic || handPaused || !b.sounds ||
            f.phase!=Phase.FIGHT || f.resuming || f.paused || f.canSkip || lesson?.showing==true)return
        if(f.readRing==ReadRing.HIT && readCorrectionId!=f.readId && f.readCorrection.isNotEmpty()){
            readCorrectionId=f.readId
            if(f.canDefend && f.qte>f.perfectWindow && now-whiffAt>80L)
                fx("short",.39f,.71f,2)
        }
        // The lesson bell, perfect parry, combo and stagger already confirm
        // their own results. Do not stack another stinger over them.
        if(success==null || f.level==0 || !f.canDefend || f.readRing!=null || f.follow!=Follow.NONE ||
            f.breakGate!=Gate.NONE || (lesson?.wait ?: 0f)>0f || pendingCombo || pendingHurt)return
        val duck=if(!actorLine && now<quietUntil).68f else 1f
        when(success){
            ReadRing.HIT->{
                // The target is already a critical opening. Only the timing
                // bonus needs a second, bright accent over an ordinary hit.
                if(f.readPerfect && f.drill!="READ" && !f.hitNova && !f.hitArmor && f.hitPower<3)
                    fx("short",duck*.58f,1.96f,2)
            }
            ReadRing.EVADE->if(!f.readPerfect)fx("arp",.32f*duck,1.58f,2)
        }
    }
    /** Both the incoming event and resumed frames take this path. An early
     * guard break can end before contact, so re-evaluate eligibility in play. */
    private fun defenseWindow(f:Fight,newThreat:Boolean=false){
        val guard=f.guard
        val ring=f.readRing
        val p=lesson
        // drill("ARMOR") creates a real threat for the preview, even before
        // Club has handed over the practice object. It is not the player's turn.
        val preview=f.training && f.drill.isNotEmpty() &&
            (p==null || p.showing || p.wait>0f || p.canSkip || !lessonTracked)
        if(newThreat || guard!=incoming || ring!=currentRead){
            cancelSignal()
            incoming=guard
            currentRead=ring
            signalAfter=0L;timingAt=0L
        }
        if(preview || guard==Guard.NONE || f.phase!=Phase.FIGHT || !f.canDefend || f.canSkip || f.qte<=0f ||
            f.domainRescue || heartbeatOnly || stopped || recordingMic){
            cancelSignal()
            return
        }
        if(ring!=null && (f.resuming || f.readRemaining<=0f))return
        val pan=if(ring==ReadRing.EVADE)0f else direction(guard)
        val early=f.qte>f.perfectWindow || f.resuming && f.resumeLeft>.19f
        // On intermittent tracking, let a direction settle before repeating
        // it. A fresh attack and the actual perfect window never wait.
        if(early && !newThreat && (handPaused || now<signalAfter))return
        if(!called){
            called=true
            // Do not announce a direction after the perfect cue is already due.
            if(early){
                if(ring==null){
                    fx("air",if(f.level==0).43f else .70f,if(f.ropeAttack || f.rageAttack).77f else 1f,2,pan)
                }else if(f.readId!=readCueId){
                    readCueId=f.readId
                    if(actorLine && b.sounds)cut()
                    readStream=readCall(ring,f.dodge,f.readPart)
                }
                // "Left" or "guard your face" would contradict a red or yellow cue.
                if(ring==null && f.level>0 && b.voice && guard.classicCall(f.rescue,f.rikaAssist)!=null)
                    signalRetry=now
            }
        }
        // Reuse the perfect-window beat. No countdown ticks or wait signal on red.
        if((f.level>0 || ring!=null) && ring!=ReadRing.HIT &&
            !timingTone && !f.resuming && f.qte<=f.perfectWindow){
            timingTone=true
            if(ring!=null){
                if(readWindowId==f.readId)return
                readWindowId=f.readId
            }
            if(now-timingAt<185L)return
            timingAt=now
            val gain=when{
                ring==null->if(alarmLine && now<quietUntil).49f else .63f
                f.guardingNow || f.slippingNow->.26f
                !actorLine && now<quietUntil->.40f
                else->.50f
            }
            timingStream=fx("chime",gain,if(ring==ReadRing.EVADE)1.44f else 1.19f,3,pan)
        }
    }

    /** A real defense may be reported alongside a lesson result, rescue or
     * exhausted guard. Use the contact counter, not the final message on screen. */
    private fun defenseContact(f:Fight){
        lastBlock=f.playerBlockId
        defendedThisFrame=true
        val pan=when(f.playerBlockHands){1->-.29f;2->.29f;else->0f}
        val duck=if(contacts>0).81f else 1f
        if(f.playerBlockPerfect)fx("perfect",.87f*duck,1f,3,pan)
        else fx("block",.74f*duck,1.07f,2,pan)
    }

    private fun hurtContact(f:Fight){
        lastHurt=f.playerHurtId
        val pan=when(f.playerHurtHands){1->-.38f;2->.38f;else->0f}
        // A rescue failure goes straight to LOSS. Its impact still belongs to
        // this hand, even after the attack which supplied the direction clears.
        val weight=when{
            f.phase==Phase.VICTORY -> .57f
            contacts>0 -> .76f
            else -> 1f
        }
        fx("hit",.72f*weight,.76f,3,pan)
        fx("bass",.50f*weight,.93f,2)
        pendingHurt=true
    }

    /** A contact may also be a launch, armour break and critical. Mix it once by hit ID. */
    private fun contact(f:Fight){
        if(!f.hitBlocked && actorLine)cut()
        val stamp=now
        val burst=contacts>0 || stamp-hitAt<48L
        contacts++
        hitAt=stamp
        val rush=f.phase==Phase.BARRAGE || f.follow==Follow.RUSH
        val level=when{
            burst -> .53f
            f.hitNova || rush -> .64f
            f.hitCritical && f.hitArmor -> .70f
            else -> .77f
        }
        val pitch=when{
            burst->1.105f
            f.readSuccessId!=readSuccessId && f.readSuccess==ReadRing.HIT->
                if(f.readPerfect && f.drill!="READ")1.13f else 1.045f
            else->.97f+kotlin.random.Random.nextFloat()*.06f
        }
        val pan=if(f.hitType==Punch.DOUBLE)0f else if(f.punchLeft)-.16f else .16f
        if(f.phase==Phase.IMPACT){
            // The release in both samples starts 300 ms after contact. Keep its timing fixed.
            fx(if(gold)"goldFinish" else "finish",.78f+.16f*(f.finisherPower-1f),priority=3)
            return
        }
        if(f.hitBlocked){
            fx("block",level,.87f*pitch,2,pan)
            return
        }
        if(f.hitArmor){
            val sound=when {
                f.armor==0 -> "shatter"
                f.armor*2<=f.bout.armor -> "fissure"
                else -> "plate"
            }
            fx(sound,level,pitch,2,pan)
        }
        val body=when{
            f.hitArmor -> level*.57f
            f.hitId==powerHit && b.sounds -> level*.76f
            else -> level
        }
        when{
            f.hitCritical -> fx("critical",body,pitch,2,pan)
            f.hitPower>=2 && !rush -> fx("boom",body,pitch,2,pan)
            else -> fx("hit",body,pitch,2,pan)
        }
        if(f.hitNova)fx("nova",.73f,priority=3)
        else if(gold)fx("goldHit",body*(if(rush).37f else .54f),pitch,2,pan)
    }
    private fun event(f:Fight,c:Cue){
        if(stopped || f!==boundFight)return
        if(f.surge!=null)return
        setHeartbeat(f.domainRescue)
        val incomingPan=if(currentRead==ReadRing.EVADE && c==Cue.DODGE)0f else direction(incoming)
        defenseWindow(f,c==Cue.WARNING && f.guard!=Guard.NONE && f.hitId==lastHit)
        if(heartbeatOnly){
            lastHit=f.hitId;lastBlock=f.playerBlockId;lastHurt=f.playerHurtId;lastWhiff=f.whiffId
            return
        }
        val hit=f.hitId!=lastHit
        if(hit){
            lastHit=f.hitId
            contact(f)
            if(f.follow!=Follow.NONE)missedFollow=c==Cue.MISS
        }
        val defended=f.playerBlockId!=lastBlock
        if(defended)defenseContact(f)
        if(f.playerHurtId!=lastHurt)hurtContact(f)
        when(c){
            Cue.WARNING->if(f.guard==Guard.NONE && f.canDefend)fx("warning",.49f,.94f,2)
            Cue.MISS->{
                val stamp=now
                if(f.whiffId!=lastWhiff){
                    lastWhiff=f.whiffId
                    val rapid=stamp-whiffAt<70L
                    whiffAt=stamp
                    fx("air",if(rapid || called).32f else .57f,if(rapid)1.26f else .96f)
                    if(!f.training && f.level>0 && (f.weaving || f.retreating))pendingWhiff=true
                }
            }
            Cue.DODGE->{
                fx("air",.77f,1.15f,2,incomingPan)
                if(f.lastPerfect)fx("arp",.47f,1.40f,2,-incomingPan)
            }
            Cue.WIN->{
                cut()
                fx("win",.8f,priority=3)
                if(f.level>0 && !f.training){
                    fx("bell",.39f,.92f,2)
                    fx("stands",.46f)
                }
            }
            Cue.LOSS->{cut();fx("loss",.77f,priority=3)}
            Cue.BELL->{
                fx("bell",if(f.level==0).52f else .8f)
                if(f.level==0 && b.sounds)cueGapUntil=now+125L
            }
            Cue.STUN->{
                shakeScale.reset()
                if(!pendingHurt)fx("boom",.72f)
                else fx("snare",.31f,.73f)
                pendingHurt=false
                if(b.sounds)cueGapUntil=now+65L
                speak(5)
            }
            // On a real escape the sixth note is already the finish cue.
            Cue.TAUNT->if(f.shakes<6){fx("boing",.51f);variation("taunt")}
            Cue.ROPE->fx("boing",.74f)
            Cue.PERFECT_TIME->Unit // defenseWindow also handles recovery during a QTE.
            Cue.RING->{
                val lit=f.rushLitSegments
                val rate=if(lit>0)1.08f+.104f*lit else 1.36f+f.followHits*.062f
                val gain=when{lit==FollowUp.RUSH_GOAL->.43f;contacts>1->.22f;else->.32f}
                fx("chime",gain,rate,1,nextHand(f))
            }
            Cue.LESSON->{
                fx("chime",if(contacts>0 || defendedThisFrame).33f else .48f,1.09f,2)
                cueGapUntil=now+(if(b.sounds)110L else 45L)
            }
            Cue.COMBO->{fx("chime",if(contacts>1).33f else .48f);pendingCombo=true}
            Cue.PERFECT,Cue.BLOCK->Unit // defenseContact or contact already played this impact.
            Cue.CLASH->fx("perfect",.94f,.78f,3)
            Cue.HURT->Unit // hurtContact also covers the final rescue failure.
            Cue.KO->{
                cut()
                lifting=f.barrageRising
                if(lifting && !launchedThisFrame)fx(if(gold)"goldLaunch" else "takeoff",.57f,1.06f,2)
                fx("crack",if(hitAt>0L && now-hitAt<55L).47f else .72f,.87f,3)
                if(b.sounds)cueGapUntil=now+125L
            }
            Cue.DOMAIN->{fx("crack",.79f,.71f,3);voice("skill",1460,actor=true)}
            // Player exhaustion, practice setup and an actual opponent stagger are distinct.
            // The last one is mixed by the break meter below.
            Cue.BREAK->{
                if(f.follow==Follow.NONE)fx("crack",if(defendedThisFrame).56f else .82f,priority=2)
                else{
                    if(f.breakStartId==meterStartId)fx("air",.47f,1.1f)
                    if(b.sounds)cueGapUntil=now+90L
                }
            }
            Cue.BURST->fx(if(f.aura>0f)"goldLaunch" else "crack",if(defended).52f else .79f,priority=3)
            Cue.LAUNCH->{
                launchedThisFrame=true
                announcedRebound=false
                fx(if(gold)"goldLaunch" else "takeoff",.78f,priority=2)
                if(f.enemyHp>0f)voice("high",1465,if(f.willRebound)1.18f else 1.04f,.89f,true)
            }
            Cue.SHIFT->{fx("boom",.71f,.79f);banter("dashCall")}
            Cue.RESCUE->if(f.rescue)fx("bass",.69f,priority=3)
            Cue.FINISH->{cut();silentFinish=false}
            Cue.HEAVY,Cue.HIT,Cue.CRIT,Cue.ARMOR,Cue.NONE->Unit
        }
        // Immediate release and parry confirmation. Ordinary gains are held
        // until update so that a second hand can finish the break in this frame.
        if(f.breakStartId!=meterStartId || f.breakGate!=Gate.NONE && f.breakGate!=meterGate)
            meterFeedback(f)
    }

    /** Coalesce only the meter, never the combat contacts themselves. A finishing blow may
     * raise the meter and break immediately, so the release has priority over the tick. */
    private fun meterFeedback(f:Fight){
        val gained=f.breakGainId!=meterGainId
        val broken=f.breakStartId!=meterStartId
        val gate=f.breakGate
        val armed=gate!=Gate.NONE && gate!=meterGate
        val amount=f.breakValue
        val tight=amount>=75f
        val crossed=tight && (!meterTight || f.breakFeedback.crossed)
        meterGainId=f.breakGainId
        meterStartId=f.breakStartId
        meterGate=gate
        meterTight=tight
        if(!gained && !armed && !broken)return
        if(stopped || heartbeatOnly || recordingMic || !b.sounds || f.phase!=Phase.FIGHT || f.paused || f.resuming)return
        val stamp=now
        val duck=if(!actorLine && stamp<quietUntil).78f else 1f
        when{
            broken -> {
                val power=if(contacts>1 || f.hitNova || f.hitArmor).71f else .83f
                fx("meterRelease",power*duck,priority=3,meter=true)
                meterTickAt=stamp+235L
            }
            f.follow!=Follow.NONE || f.domain || f.rescue || f.overtime -> return
            armed -> {
                // Two notes signal any valid counter. Three signal a required critical.
                fx(if(gate==Gate.DODGE)"meterDodge" else "meterGuard",.71f*duck,priority=3,meter=true)
                meterTickAt=stamp+235L
            }
            gained && f.showBreak && gate==Gate.NONE && amount>0f && (stamp>=meterTickAt ||
                crossed && stamp+60L>=meterTickAt) -> {
                val pitch=if(tight)1f+(amount-75f)*.008f else .91f+amount*.0036f
                val gain=if(tight).58f else .42f+amount*.0012f
                fx(if(tight)"meterTight" else "meterGain",gain*duck,pitch,2,meter=true)
                meterTickAt=stamp+(if(tight)132L else 155L)
            }
        }
    }

    private fun setHeartbeat(enabled:Boolean,paused:Boolean=false){
        if(enabled && !heartbeatOnly){
            cut()
            stopEffects()
        }
        heartbeatOnly=enabled
        if(!enabled || !b.sounds || stopped || recordingMic || paused){
            if(heart!=0)pool.stop(heart)
            heart=0
        }else if(heart==0){
            // The urgent one-fist instruction starts later in this same frame.
            heartDucked=b.voice
            val gain=if(heartDucked).22f else .72f
            heart=pool.play(sounds.getValue("pulse"),gain,gain,5,-1,1f)
        }
    }

    /** Apply after speech selection so a new call or practice confirmation
     * can be heard over a pulse or note started earlier in this frame. */
    private fun mixAlerts(){
        if(heart==0 && shakeStream==0)return
        val stamp=now
        val speakingNow=stamp<quietUntil
        if(heart!=0 && heartDucked!=speakingNow){
            heartDucked=speakingNow
            val gain=if(speakingNow).22f else .72f
            pool.setVolume(heart,gain,gain)
        }
        if(stamp>=shakeUntil)shakeStream=0
        if(shakeStream!=0 && !shakeDucked && speakingNow){
            shakeDucked=true
            val gain=shakeNote.volume(true)
            pool.setVolume(shakeStream,gain,gain)
        }
    }

    private fun sceneSounds(f:Fight?){
        setHeartbeat(f?.domainRescue==true,f?.paused==true || f?.resuming==true)
        silentFinish=f!=null && (f.phase==Phase.FINISH && f.phaseTime<.29f ||
            f.phase==Phase.IMPACT && f.phaseTime<.30f)
        if(f==null || f.paused || f.resuming || f.training || f.level==0 || heartbeatOnly || stopped || f.surge!=null)return
        if(lifting && !f.barrageRising){
            lifting=false
            if(f.phase==Phase.BARRAGE && f.barrageLeft>0f && f.ring!=null){
                fx("short",.55f,1.32f,2)
                if(b.sounds)cueGapUntil=now+50L
            }
        }
        val slam=if(f.allRings)RingFinisher.BREAK_SCENE else RingFinisher.LAND
        if(f.phase==Phase.IMPACT && f.phaseTime>=.30f+1.80f*slam && !impactLanded){
            impactLanded=true
            if(!f.allRings)fx("boom",.65f,.73f,3)
            else if(!f.firstSecretWin)fx("shatter",.75f,.84f,3)
        }
        if(OrbitDefeat.active(f)){
            if(f.phaseTime>=OrbitDefeat.CUT && !stagedVictory){
                stagedVictory=true
                fx("crack",.51f,.83f)
            }
            if(f.phaseTime>=OrbitDefeat.LAND && !firstDefeatBeat){
                firstDefeatBeat=true
                fx("boom",.44f,.72f)
            }
            return
        }
        if(f.phase==Phase.VICTORY && f.won && f.phaseTime>=1.52f && !stagedVictory){
            stagedVictory=true
            fx("boing",.54f,.83f)
        }
        if(f.phase==Phase.VICTORY && f.won && f.phaseTime>=1.7f && !firstDefeatBeat){
            firstDefeatBeat=true
            variation("defeat",1.15f)
        }
        if(f.phase!=Phase.FIGHT)return
        if(!f.rescue && f.stun<=0f && f.guard==Guard.NONE && f.follow==Follow.NONE && !f.domain && !f.transforming){
            if(pendingHurt)banter("counter")
            else if(pendingCombo && f.flight<=0f)banter("chainCall")
            else if(pendingWhiff && contacts==0 && f.flight<=0f)laugh()
        }
        if(f.willRebound && f.flight>=.11f && !announcedRebound){
            announcedRebound=true
            fx("warning",.53f,priority=3)
            // Leave room at the end of the flight for the next directional guard call.
            variation("rebound",1.12f,budgetMs=980)
        }
        if(f.ultimateCharging && !chargingUltimate)fx("warning",.76f,.72f,3)
        chargingUltimate=f.ultimateCharging
        if(f.tauntReaction!=0 && lastReaction!=f.tauntReaction){
            if(f.tauntReaction==1)fx("bass",.78f,.8f)
            else banter("andy")
        }
        lastReaction=f.tauntReaction
        if(!lowHealthSpoken && f.enemyHp>0f && f.enemyHp<=f.maxEnemyHp*.21f &&
            f.qte<=0f && f.flight==0f && !f.taunting && !f.transforming &&
            f.follow==Follow.NONE && !f.domain && now>=quietUntil && now-hitAt>=110L){
            lowHealthSpoken=variation("panic",1.17f)
        }
    }

    private val music=mapOf("keys" to R.raw.arena_keys,"family" to R.raw.arena_family,
        "rain" to R.raw.arena_rain,"pulse" to R.raw.arena_pulse,"sifeng" to R.raw.arena_sifeng)
    private fun releaseTrack(){
        val old=player
        player=null;ready=false;trackRunning=false
        old?.release()
    }
    private fun musicFailed(reason:String,error:Exception?=null){
        Log.w("NaiQuan","Music unavailable $playing $reason",error)
        retryAt=now+2000L
        releaseTrack()
    }
    private inline fun withTrack(action:(MediaPlayer)->Unit){
        val track=player?:return
        if(!ready)return
        try{action(track)}catch(e:IllegalStateException){musicFailed("playback",e)}
    }
    // A prepared callback can arrive after the app has gone into the
    // background or microphone recording has begun. Neither restarts a song.
    private fun syncPlayback(){
        val wanted=BackgroundMusic.shouldPlay(b.music,stopped,recordingMic)
        if(!ready || trackRunning==wanted)return
        withTrack{
            if(wanted)it.start() else it.pause()
            trackRunning=wanted
        }
    }
    private fun switch(key:String?){
        if(key==playing){
            // At most one delayed retry per track. A lifecycle resume can try again.
            if(key==null || player!=null || stopped || retried || now<retryAt)return
            retried=true
        }else{
            releaseTrack()
            playing=key
            retried=false
        }
        if(key==null)return
        val id=music[key]?:return
        val gain=BackgroundMusic.gain(key)
        try{
            val track=MediaPlayer()
            player=track
            track.setAudioAttributes(attrs)
            ctx.resources.openRawResourceFd(id).use{
                track.setDataSource(it.fileDescriptor,it.startOffset,it.length)
            }
            track.isLooping=true
            track.setOnPreparedListener{prepared->
                if(player!==prepared)return@setOnPreparedListener
                ready=true
                withTrack{it.setVolume(gain*backingGain,gain*backingGain)}
                syncPlayback()
                withTrack{Log.i("NaiQuan","Music prepared $key duration="+it.duration)}
            }
            track.setOnErrorListener{p,what,extra->
                if(player===p)musicFailed("$what/$extra")
                true
            }
            track.prepareAsync()
        }catch(e:Exception){
            musicFailed("prepare",e)
        }
    }
    fun update(page:Page,f:Fight?,micActive:Boolean=false){
        val playingNow=page==Page.PLAY
        // Continue may pass through the room setup pages. Club also withholds
        // f during the resume countdown and demonstrations. Preserve the song
        // and the current opponent's guard window throughout that hand-off.
        val paused=page==Page.PAUSE || menuPaused && boundFight!=null &&
            (page==Page.SCAN || page==Page.READY || page==Page.CALIBRATE)
        if(!playingNow && !paused && boundFight!=null){
            power.stop()
            setPrompt("")
            guide(null,true)
            boundFight=null
        }
        val live=if(playingNow)f ?: boundFight else null
        val lost=live?.paused==true || live!=null && lesson!=null && !lessonTracked
        if(handPaused && !lost && live!=null)signalAfter=now+75L
        if(micActive && !recordingMic || paused && !menuPaused){
            stopEffects()
            cut()
            cancelSignal()
        }else if(lost && !handPaused){
            stopEffects()
            cancelSignal()
            holdInstruction()
        }
        if(effectsOn && !b.sounds)stopEffects()
        effectsOn=b.sounds
        menuPaused=paused
        handPaused=lost
        recordingMic=micActive
        if(!b.voice && line!=0)cut()
        sceneSounds(live)
        val cast=live?.surge
        if(cast!=null){
            // The cast owns combat audio. Consume the contact counters so the first
            // normal cue afterwards cannot replay the last blocked or missed pulse.
            lastHit=live.hitId;lastBlock=live.playerBlockId;lastHurt=live.playerHurtId;lastWhiff=live.whiffId
            readSuccessId=live.readSuccessId
            meterGainId=live.breakGainId;meterStartId=live.breakStartId;meterGate=live.breakGate
            meterTight=live.breakValue>=75f
            if(actorLine)cut()
            cancelSignal()
            setPrompt("")
            incoming=Guard.NONE
            currentRead=null
        }else if(live!=null){
            defenseWindow(live)
            readFeedback(live)
            setPrompt(visiblePrompt(live,lesson))
            meterFeedback(live)
        }else{
            cancelSignal()
            incoming=Guard.NONE
        }
        dispatchSpeech(live)
        if(live!=null && cast==null)guideFrame(live)
        val shown=if(cast===surgeFrame && live===boundFight)cast?.takeUnless{it.retreating} else null
        surgeFrame=null
        val surgeActive=shown!=null && !handPaused && !menuPaused && live?.resuming!=true &&
            !heartbeatOnly && !recordingMic && !stopped && !safetyPrompt
        val shopGain=if(actorLine && lineKey.startsWith("master") && now<quietUntil).56f else 1f
        val gain=soundtrack.mix(boundFight?.surge?.takeUnless{it.retreating},surgeActive,b.music,b.voice,b.sounds)*shopGain
        if(gain!=backingGain){
            backingGain=gain
            playing?.let { key ->
                val volume=BackgroundMusic.gain(key)*gain
                withTrack{it.setVolume(volume,volume)}
            }
        }
        surgeMix?.mix(shown,surgeActive && b.sounds,shown!=null && now<quietUntil)
        mixAlerts()
        mixCharge(live)
        if(power.waiting && cast==null && live!=null && !lost && !live.resuming && !heartbeatOnly && !recordingMic &&
            !stopped && b.sounds)power.tick(now)
        resetFrame()
        val menu=when(page){
            Page.HOME,Page.SELECT,Page.INFO,Page.GYM,Page.SETTINGS,Page.GEAR,Page.STATS,Page.RECORDS,Page.ALBUM,Page.MIRROR->true
            else->false
        }
        val match=live!=null && !live.training
        if(!b.music)switch(null)
        else if(!stopped)switch(BackgroundMusic.track(playing,live?.level?:0,match,menu))
        syncPlayback()
    }
    /** The recovery page has no game frames to retry a SoundPool load. Give
     * the restart instruction a one-shot player with its own completion. */
    fun playFailure(){
        if(failureSpoken || !b.voice || recordingMic)return
        val clip=promptClips["menu_restart"] ?: return
        failureSpoken=true
        try{
            val track=MediaPlayer()
            failureVoice=track
            track.setAudioAttributes(attrs)
            ctx.resources.openRawResourceFd(clip.raw).use{
                track.setDataSource(it.fileDescriptor,it.startOffset,it.length)
            }
            track.setOnPreparedListener{
                if(failureVoice===it){
                    if(b.voice && !recordingMic)runCatching{it.start()}.onFailure{releaseFailure()}
                    else releaseFailure()
                }
            }
            track.setOnErrorListener{failed,_,_->
                if(failureVoice===failed)releaseFailure()
                true
            }
            track.setOnCompletionListener{if(failureVoice===it)releaseFailure()}
            track.setVolume(.81f,.81f)
            track.prepareAsync()
        }catch(e:Exception){
            releaseFailure()
            Log.w("NaiQuan","Restart instruction unavailable",e)
        }
    }
    private fun releaseFailure(){
        val old=failureVoice
        failureVoice=null
        old?.release()
    }
    fun pause(){
        releaseFailure()
        if(stopped)return
        stopped=true;menuPaused=true
        soundtrack.pause()
        resetFrame();cut();cancelSignal();setHeartbeat(false);stopEffects()
        syncPlayback()
    }
    fun resume(){
        releaseFailure();failureSpoken=false
        if(!stopped)return
        stopped=false
        if(player==null){playing=null;retried=false}
        // update() knows whether the user has actually returned to the ring.
        // Never replay interrupted hits, an old guard call or a stale heartbeat.
    }
    fun close(){
        stopped=true;boundFight=null;lesson=null;collectPrompts=null
        surgeMix?.stop();surgeMix=null;surgeFrame=null
        chargeInput=null
        onPowerSound=null
        power.close()
        history.clear();candidate=null;speaking=null
        pool.setOnLoadCompleteListener(null)
        decoded.clear()
        soundtrack.close()
        releaseFailure();releaseTrack();pool.release()
    }
}
