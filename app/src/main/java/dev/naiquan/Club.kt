package dev.naiquan

import android.content.Context
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.ViewModelProvider
import dev.naiquan.data.RecordBook
import dev.naiquan.ui.GalleryViewModel
import kotlin.random.Random

enum class Page { HOME, SELECT, INFO, SCAN, CALIBRATE, READY, PLAY, PAUSE, RESULT, GEAR, ALBUM, STATS, RECORDS, SETTINGS, GYM, WAKE, ENDING, MIRROR, TRAIL }
enum class Mode { TOUR, FREE, LESSON, TRAIN, ENDLESS, CHAOS, SECRET, EXPEDITION }
private val Mode.requiresEnding get()=this==Mode.EXPEDITION || this==Mode.ENDLESS || this==Mode.CHAOS

// Access to a sparring partner never counts as an expedition victory.
internal class FreeBossRoster(packageName:String, grants:Set<String>){
    private val extra=if(packageName=="dev.naiquan.localtest") grants.toSet() else emptySet()
    fun allows(run:TrailRun,boss:TrailBoss)=run.unlocked(boss) || boss.name in extra
}

internal fun Context.freeBossRoster():FreeBossRoster {
    val grants=getSharedPreferences("naiquan-expedition",Context.MODE_PRIVATE)
        .getStringSet("local_free_bosses",emptySet()).orEmpty()
    return FreeBossRoster(packageName,grants)
}

class Club(val context:Context): ViewModelStoreOwner {
    val version=context.packageManager.getPackageInfo(context.packageName,0).versionName.orEmpty()
    // All four spatial panels belong to the same stage, even if the OS recreates an attachment.
    override val viewModelStore=ViewModelStore()
    val gallery by lazy { ViewModelProvider(this)[GalleryViewModel::class.java] }
    val book=RecordBook(context)
    private val trailDb=context.getSharedPreferences("naiquan-expedition",Context.MODE_PRIVATE)
    internal val trail=TrailRun(trailDb.getString("run",null)){save->trailDb.edit().putString("run",save).apply()}
    private val roster=context.freeBossRoster()
    internal val trailWindows=TrailWindows()
    internal fun canChooseBoss(boss:TrailBoss)=roster.allows(trail,boss)
    internal var soulTab=SoulTab.GLOVES
    internal var soulFromTrail=false
    internal fun openSoul(tab:SoulTab=SoulTab.GLOVES){
        soulFromTrail=page==Page.TRAIL
        soulTab=tab
        go(Page.GEAR)
    }
    private fun applyMilestones(){
        val dawn=book.awoken && trail.soul.awaken()
        val legend=TrailBoss.entries.all(trail::unlocked) && trail.soul.unlockLegend()
        if(dawn || legend)trail.saveSoul()
    }
    internal val trailMatch get()=if(mode==Mode.EXPEDITION)trail.match else null
    val motion=Motion(context)
    val audio=CornerAudio(context,book)
    val arena=RingWorld(this)
    private val diagnostics=FightDiagnostics(this)
    internal fun uiEvent(event:String)=diagnostics.ui(event)
    internal val menuVoice=MenuVoice()
    init {
        applyMilestones()
        audio.onPowerSound=diagnostics::powerSound
        audio.collectPrompts={
            menuPrompts()
            if(page==Page.PLAY){
                battlePrompts()
                coachPrompts()
            }
        }
    }
    val room=RoomSense(context,arena.world)
    val studio=MirrorStudio(context)
    internal val mirrorRoute=MirrorRoute(this)
    val facePermission get()=hasMirrorPermission(context)
    var continueFight=false
    val canEnterFight get()=motion.headValid && scanned
    var page=Page.HOME
    var mode=Mode.TOUR
        set(value){field=value;freeBoss=null}
    internal var freeRosterBossTab=false
    internal var freeBoss:TrailBoss?=null
        private set
    internal var chaos:ChaosRound?=null
        private set
    var fight:Fight?=null
    private var resultRecorded=false
    var level=book.last
    var selected=level
        set(value){
            if(page==Page.SELECT && vr && ArenaChoice.resolve(arenaStyle,field)!=ArenaChoice.resolve(arenaStyle,value))
                revision++
            field=value
        }
    val vr get()=book.vr
    val arenaStyle get()=book.arenaStyle
    private var merchantHall:Int?=null
    val activeStyle get()=if(page==Page.PLAY && fight?.trail?.master==true)
        merchantHall ?: ArenaChoice.resolve(arenaStyle,level)
    else ArenaChoice.resolve(arenaStyle,if(page==Page.SELECT)selected else level)
    // Use a world-locked opaque environment inside the current stage so a mode
    // change can never destroy the pending fight or change the room origin.
    // Asset loading follows the selected page. Tracking and the try-out can
    // both recover in place without causing a new page revision.
    val wantsHall get()=vr && scanned && page!=Page.CALIBRATE && page!=Page.SCAN &&
        page!=Page.PAUSE && page!=Page.ENDING && page!=Page.WAKE && page!=Page.MIRROR
    val immersive get()=wantsHall && motion.headValid && !motion.trialActive
    var scenePicker=false
    var trackingPanel=false
        private set
    fun showTracking(open:Boolean){
        if(!open)motion.cancelWristFit()
        trackingPanel=open;revision++
    }
    var showHonours=false
    fun honours(open:Boolean){showHonours=open;revision++}
    var recordLevel=Campaign.mainIds.first()
        private set
    private var recordsFrom=Page.STATS
    fun openRecords(level:Int){
        recordLevel=Campaign.mainId(level.coerceIn(1,22))
        if(page==Page.RECORDS){revision++;return}
        recordsFrom=page
        go(Page.RECORDS)
    }
    fun closeRecords(){
        if(page!=Page.RECORDS)return
        if(recordsFrom==Page.SELECT && recordLevel<=book.last)selected=recordLevel
        go(recordsFrom)
    }
    fun replayRecord(level:Int){
        if(page!=Page.RECORDS || !(level in Campaign.mainIds && level<=book.last || level==22 && secretOpen))return
        fight=null;streak=0;chaos=null
        if(level==22)awaken() else choose(Mode.TOUR,level)
    }
    private var trialOrigin:Page?=null
    internal val reviewingTrial get()=page==Page.READY && trialOrigin!=null && !motion.trialActive
    private var setupOrigin=Page.HOME
    private var sparringOrigin=Page.GYM
    internal val setupReturn:Page get()=when{
        continueFight && fight!=null -> Page.PAUSE
        trialOrigin!=null -> trialOrigin ?: Page.HOME
        page==Page.CALIBRATE -> Page.SETTINGS
        page==Page.SCAN -> setupOrigin
        mode==Mode.TOUR || mode==Mode.FREE -> Page.INFO
        mode==Mode.TRAIN -> sparringOrigin
        mode==Mode.EXPEDITION -> Page.TRAIL
        mode==Mode.LESSON -> setupOrigin
        else -> Page.HOME
    }
    internal fun leaveSetup(){
        when(setupReturn){
            Page.GYM -> gym()
            // Backing out of preparation must not loop straight into another
            // wind-up. Keep the saved challenge locked until the next visit.
            Page.TRAIL -> if(trail.robbery)home() else openTrail()
            Page.PAUSE -> go(Page.PAUSE)
            Page.SETTINGS -> go(Page.SETTINGS)
            Page.RESULT -> go(Page.RESULT)
            Page.ALBUM -> go(Page.ALBUM)
            Page.INFO -> go(Page.INFO)
            Page.SELECT -> go(Page.SELECT)
            else -> home()
        }
    }
    var gymIndex=0
    internal var guide:GuideTopic?=null
        private set
    internal var guideSince=0f
        private set
    internal fun showGuide(topic:GuideTopic?){
        if(page!=Page.PAUSE && page!=Page.GYM || guide==topic)return
        guide=topic
        guideSince=time
        // Fence the previous page's press before showing a different action
        // at the same location. Do not reset the match clock or the hands.
        revision++
    }
    internal fun selectGym(next:Int){
        gymIndex=Math.floorMod(next,GymSkill.entries.size)
        age=0f;revision++
    }
    internal var practice:SkillPractice?=null
        private set
    private var selectedDrill:GymSkill?=null
    // Only a drill explicitly selected in the gym can replace free sparring.
    // A new bout never schedules lessons from the player's saved progress.
    internal val nextSkill:GymSkill? get()=if(mode==Mode.TRAIN && !continueFight)selectedDrill else null
    val album get()=gallery.state.value.form
    var streak=0
    var time=0f
    var age=0f
    var loading=true
    var loadingHint="正在准备拳馆…"
    var permissionHint=""
    var error=""
    var revision=0
    var needsCenter=true
    var radius=1.15f
    var floor=0f
    private val setup=RoomSetup()
    internal val scanGuide get()=setup.scanGuide(this)
    val scanned get()=setup.accepted
    private var resumeRoom=false
    var foundFloor=false
    var lastProbe=-1f
    var permission:()->Unit={}
    var requestSpace:()->Unit={}
    var requestEye:()->Unit={}
    var requestFace:()->Unit={}
    var retryStage:()->Unit={}
    var closeStage:()->Unit={}
    private var ending=MirrorEnding()
    internal val endingAssist get()=page==Page.ENDING && ending.canAssist
    val linger get()=ending.hold
    val missing get()=ending.missing
    val stage get()=ending.stage
    var rare=false
    val fadingMenu get()=page==Page.WAKE && age<1.15f
    private val mirrorLaugh=MirrorLaughCue()
    private var previousLesson=-1
    private var toldFinish=false
    private var trackingOnce=false
    val secretOpen get()=FinalRoute.open(book.medals)
    private var invitation=Invitation()
    val secretAccepted get()=invitation.accepted
    val mirror get()=page==Page.MIRROR || (page==Page.ENDING&&stage>=1)
    // Victory and challenges are final before the optional KO barrage adds points.
    private fun recordResult(f:Fight){
        if(!f.resolved || f.training)return
        if(f.trail!=null){
            if(!resultRecorded){
                trail.finish(f)
                streak=trail.wins
                resultRecorded=true
            }else trail.creditFinalHits(f)
            return
        }
        if(resultRecorded){
            book.updateScore(f)
            return
        }
        if(mode==Mode.ENDLESS || mode==Mode.CHAOS)streak=if(f.won)streak+1 else 0
        book.result(f,mode,streak)
        resultRecorded=true
    }
    fun go(dest:Page){
        if(page==Page.HOME && dest!=Page.HOME && dest!=Page.WAKE)arena.leaveLobby()
        if(dest==Page.SELECT || dest==Page.HOME || dest==Page.GYM || dest==Page.ALBUM)freeBoss=null
        if(dest==Page.SELECT){
            // Keep the roster tab, but never resume the previous spar or bout
            // after changing opponent, even when the base level is the same.
            fight=null;continueFight=false;practice=null;selectedDrill=null
        }
        guide=null
        if(page==Page.SCAN && dest!=Page.SCAN && !scanned && arena.cancelSurvey())setup.confirm()
        if(page!=dest)mirrorRoute.change(dest)
        if(page==Page.PLAY && dest==Page.PAUSE)fight?.let(::recordResult)
        if(page==Page.CALIBRATE&&dest!=page)motion.cancelCalibration()
        if(page==Page.READY && dest!=page){
            if(motion.trialActive)motion.cancelTrial()
            trialOrigin=null
        }
        if(dest!=Page.SETTINGS){
            scenePicker=false
            if(trackingPanel){motion.cancelWristFit();trackingPanel=false}
        }
        if(dest!=Page.STATS)showHonours=false
        if(page==Page.MIRROR && dest!=page)studio.reset()
        if(page==Page.PLAY && dest!=page)book.flushHabits()
        if(dest==Page.HOME || dest==Page.RESULT)continueFight=false
        if(page!=dest){
            mirrorLaugh.reset()
            if(mirror)motion.mirrorFace.stop()
        }
        if(dest!=Page.TRAIL)anger.reset()
        page=dest;age=0f;revision++
        diagnostics.page()
        if(dest!=Page.PLAY)motion.reset()
        if(dest==Page.WAKE){
            book.revealed=true;book.save();audio.cut();audio.play("bell")
            invitation=Invitation();mode=Mode.SECRET;level=22
        }else if(dest!=Page.PLAY)audio.cut()
        if(dest==Page.ENDING){ending=MirrorEnding();mode=Mode.SECRET;level=22;audio.play("crack")}
        if(dest==Page.SCAN){
            lastProbe=-1f;resumeRoom=false;setup.invalidate()
            arena.beginSurvey();room.start();room.beginReview()
        }
        if(dest==Page.CALIBRATE)motion.beginCalibration()
        if(dest==Page.READY && trialOrigin==null && !continueFight)beginIntroTrialIfNeeded()
        needsCenter=true
    }
    fun home(){
        if(fight?.trail?.master==true && fight?.resolved==false && trail.robbery)trail.abandon()
        fight?.let{f->
            if(f.resolved)recordResult(f) else if(!f.training)book.save()
        }
        practice=null;selectedDrill=null;trialOrigin=null
        streak=0;fight=null;chaos=null;selected=book.last
        when{
            book.pending -> go(Page.ENDING)
            secretOpen && !book.revealed && !loading && scanned && motion.both -> go(Page.WAKE)
            else -> go(Page.HOME)
        }
    }
    fun findStars(){
        practice=null;selectedDrill=null;continueFight=false
        mode=Mode.TOUR;selected=FinalRoute.firstMissing(book.medals)
        fight=null;go(Page.SELECT)
    }
    fun awaken(){
        if(!secretOpen)return
        selectedDrill=null;practice=null;fight=null;mode=Mode.SECRET;level=22
        continueFight=false
        enterRoom(Page.WAKE)
    }
    // All scene gestures go through the same model as the panel buttons.
    internal fun trailAction(action:TrailRun.()->Unit){
        if(page!=Page.TRAIL || loading || !book.awoken || masterAngry)return
        val room=trail.node
        val counter=if(room?.kind==TrailKind.SHOP && trail.offers.isNotEmpty())
            CounterSale(room,trail.offers.toList(),trail.gold) else null
        trail.action()
        counter?.receipt(trail,book.readRings)?.let(arena.trailScene::showReceipt)
        if(room!==trail.node){
            if(room?.kind==TrailKind.SHOP)audio.cut()
            menuVoice.trailPanel=""
        }
        revision++
    }
    internal fun hitMaster(){
        if(page!=Page.TRAIL || loading || menuVoice.trailPanel.isNotEmpty())return
        val before=trail.warnings
        trail.hitMaster()
        if(before==trail.warnings)return
        if(trail.robbery)startRobbery() else {
            revision++
            audio.master(trail.warnings)
        }
    }
    private val anger=MasterRage()
    internal val masterAngry get()=page==Page.TRAIL && anger.active && trail.robbery
    internal val masterRage get()=if(masterAngry)anger.progress else 1f
    internal fun provokeMaster(thrown:Boolean){
        if(page!=Page.TRAIL || loading || menuVoice.trailPanel.isNotEmpty() || trail.robbery)return
        trail.provokeMaster(thrown)
        if(trail.robbery)startRobbery()
    }
    internal fun startRobbery(){
        if(page==Page.TRAIL && trail.robbery && !anger.active){
            anger.start()
            revision++
        }
    }
    fun openTrail(){
        if(!book.awoken){home();return}
        fight?.takeIf{it.trail!=null && it.resolved}?.let(::recordResult)
        val victory=trail.robbed && fight?.trail?.master==true && fight?.won==true
        practice=null;selectedDrill=null;trialOrigin=null;continueFight=false
        fight=null;chaos=null;mode=Mode.EXPEDITION;streak=trail.wins
        go(Page.TRAIL)
        if(victory)audio.master(4) else if(trail.robbery)startRobbery()
    }
    fun toTrailBattle(){
        if(!book.awoken || page!=Page.TRAIL || masterAngry)return
        val ticket=trail.match ?: return
        // Admission is identical to the Ready button. A restored robbery
        // without an accepted room still goes through ordinary setup.
        val direct=ticket.master && canEnterFight && !motion.trialActive && !loading && error.isEmpty()
        merchantHall=if(direct)activeStyle else null
        mode=Mode.EXPEDITION;level=ticket.node.level
        continueFight=false;fight=null;chaos=null
        if(direct)start() else begin()
    }
    internal fun chooseBoss(mode:Mode,boss:TrailBoss){
        if((mode!=Mode.FREE && mode!=Mode.TRAIN) || !canChooseBoss(boss))return
        choose(mode,boss.level,boss)
    }
    fun choose(m:Mode,i:Int)=choose(m,i,null)
    private fun choose(m:Mode,i:Int,boss:TrailBoss?){
        if(m.requiresEnding && !book.awoken){home();return}
        if(m==Mode.EXPEDITION){openTrail();return}
        if(m==Mode.SECRET || i==22){awaken();return}
        practice=null;selectedDrill=null;continueFight=false
        if(m==Mode.TRAIN)sparringOrigin=when(page){
            Page.ALBUM,Page.SELECT -> page
            else -> Page.GYM
        }
        mode=m
        freeBoss=boss
        chaos=if(m==Mode.CHAOS)ChaosRound.roll(null,streak)else null
        // Level zero is the standalone basics course, never a campaign bout.
        level=boss?.level ?: when(m){
            Mode.LESSON -> 0
            Mode.TOUR,Mode.FREE -> Campaign.mainId(i.coerceIn(1,21))
            else -> chaos?.bout?.id ?: i.coerceIn(1,21)
        }
        if(m==Mode.TOUR||m==Mode.FREE){selected=level;go(Page.INFO)} else {
            if(m==Mode.TRAIN && page==Page.SELECT)selected=Campaign.mainId(level)
            begin()
        }
    }
    private fun enterRoom(dest:Page,forceScan:Boolean=false){
        setupOrigin=when{
            continueFight && fight!=null -> Page.PAUSE
            dest==Page.CALIBRATE || page==Page.SETTINGS -> Page.SETTINGS
            dest==Page.READY && (mode==Mode.TOUR || mode==Mode.FREE) -> Page.INFO
            dest==Page.READY && mode==Mode.TRAIN -> sparringOrigin
            dest==Page.READY && mode==Mode.EXPEDITION -> Page.TRAIL
            dest==Page.READY && page==Page.GYM -> Page.GYM
            dest==Page.READY && mode==Mode.LESSON && page==Page.RESULT -> Page.RESULT
            dest==Page.READY && mode==Mode.LESSON && page==Page.READY -> setupOrigin
            else -> Page.HOME
        }
        if(scanned && forceScan)arena.keepRoom()
        val next=setup.route(dest,forceScan)
        if(next==Page.HOME)home() else go(next)
    }
    fun calibrate()=enterRoom(Page.HOME,forceScan=true)
    fun rescan(){
        if(page!=Page.SCAN)return
        setup.manual()
        go(Page.SCAN)
    }
    fun measureReach()=enterRoom(Page.CALIBRATE)
    fun showArenas(){ go(Page.SETTINGS);scenePicker=true }
    fun chooseArena(enable:Boolean,style:Int=arenaStyle){
        book.vr=enable;book.arenaStyle=style.coerceIn(ArenaChoice.labels.indices);book.save()
        if(enable)enterRoom(Page.HOME) else home()
    }
    fun tryPunches(){
        trialOrigin=trialOrigin ?: if(page==Page.GYM)Page.GYM else Page.SETTINGS
        go(Page.READY)
        motion.beginTrial()
    }
    fun skipTrial(){
        motion.skipTrial()
        if(trialOrigin!=null)leaveSetup()
    }
    fun begin(){
        if(mode.requiresEnding && !book.awoken){home();return}
        if(mode==Mode.SECRET){awaken();return}
        enterRoom(Page.READY)
    }
    fun practiceSkill(index:Int){
        val skill=GymSkill.entries[index]
        gymIndex=index;selectedDrill=skill;practice=null;continueFight=false;sparringOrigin=Page.GYM
        level=skill.debut;mode=Mode.TRAIN;begin()
    }
    fun gym(){
        selectedDrill=null;practice=null;fight=null;continueFight=false
        go(Page.GYM)
    }
    fun repeatSkill(){
        val f=fight?:return
        practice?.let{it.reset(f);resetHands();audio.coach(it.skill.clip)}
    }
    private fun resetHands(keepStance:Boolean=false){
        motion.reset(keepStance)
    }
    fun retryLesson(){
        val f=fight?.takeIf{it.canSkip} ?: return
        resetHands()
        previousLesson=-1
        f.retryLesson()
    }
    fun skipLesson(){
        val f=fight?.takeIf{it.canSkip} ?: return
        resetHands()
        f.skipLesson()
    }
    private fun saveSkill(p:SkillPractice,skip:Boolean){
        val bit=p.skill.mask
        val learned=if(skip)book.learned else book.learned or bit
        val skipped=if(skip)book.skipped or bit else book.skipped and bit.inv()
        if(learned==book.learned && skipped==book.skipped)return
        book.learned=learned;book.skipped=skipped
        book.save()
    }
    fun finishSkill(skip:Boolean){
        val p=practice?:return
        if(skip&&!p.canSkip || !skip&&!p.passed)return
        saveSkill(p,skip)
        gym()
    }
    fun acceptRoom(){
        if(page!=Page.SCAN || !motion.headValid)return
        // Include any planes that arrived after the last periodic preview.
        arena.survey(final=true)
        arena.lockRoom()
        motion.acceptFloor(floor,foundFloor)
        motion.roomRadius=radius
        val next=setup.confirm()
        if(next==Page.HOME)home() else go(next)
    }
    fun resumeFight(){
        if(fight==null)return
        continueFight=true
        if(scanned && canEnterFight)start() else enterRoom(Page.READY)
    }
    fun start(){
        if(mode.requiresEnding && !book.awoken){home();return}
        if(reviewingTrial)return
        if(trialOrigin==null)beginIntroTrialIfNeeded()
        if(motion.trialActive)return
        if(!scanned){enterRoom(if(mode==Mode.SECRET&&!continueFight)Page.WAKE else Page.READY);return}
        if(!canEnterFight)return
        if(continueFight&&fight!=null){
            continueFight=false
            resetHands()
            fight?.resumeInput()
            go(Page.PLAY)
            return
        }
        if(mode==Mode.SECRET && (!secretOpen || page!=Page.WAKE || !secretAccepted)){awaken();return}
        val skill=nextSkill
        val training=mode==Mode.TRAIN
        val ticket=trailMatch
        if(mode==Mode.EXPEDITION && (ticket==null || ticket.node.level!=level)){openTrail();return}
        val f=Fight(level,book.habits,seed=ticket?.seed ?: Random.nextInt(),training=training,learnInTraining=skill==null,
            chaos=chaos?.takeIf{mode==Mode.CHAOS && !training},
            readRings=book.readRings || skill==GymSkill.READ,trail=ticket,freeBoss=freeBoss)
        if(!f.training && f.level>0)f.prepareFinisherFlight()
        fight=f;resultRecorded=false
        f.onImpact={part,punch,power,side->
            arena.contact(part,punch,power,side)
            motion.impact(f,side)
        }
        rare=ticket==null && freeBoss==null && !training && level>0 && Random.nextInt(20)==0
        f.prepareEntrance(if(ticket==null && freeBoss==null)book.outcome(level) else null,rare,mode==Mode.SECRET && !book.awoken)
        audio.bind(f,wornSoulGlove==SoulGlove.LEGEND)
        if(mode==Mode.SECRET)f.acceptAwakening()
        if(ticket?.master==true && page==Page.TRAIL)f.acceptMasterChallenge()
        f.focus=book.focus-1
        // Keep Fight's complete move set for counters, follow-ups and combos.
        // Saved lesson progress is for the gym display only.
        practice=skill?.let{SkillPractice(it,manual=true).apply{reset(f)}}
        previousLesson=-1;toldFinish=false
        motion.reset();arena.reset();go(Page.PLAY)
        if(skill!=null)audio.coach(skill.clip)
        else if(!f.masterEntering){
            audio.play(if(level>=19)"crack" else "bell")
            if(level in 1..21 && ticket?.master!=true)audio.entrance(f)
        }
    }
    fun next(){
        when(mode){
            Mode.EXPEDITION -> openTrail()
            Mode.LESSON -> gym()
            Mode.CHAOS -> {
                val nextRound=ChaosRound.roll(chaos,streak)
                chaos=nextRound
                level=nextRound.bout.id
                go(Page.READY)
            }
            Mode.ENDLESS -> {
                val pool=1..minOf(21,streak+4)
                level=pool.filter{it!=level}.random();go(Page.READY)
            }
            Mode.TOUR -> when{secretOpen->awaken();level>=21->findStars();else->choose(mode,Campaign.next(level))}
            else->home()
        }
    }
    fun pause(){
        diagnostics.flushMenu()
        mirrorLaugh.reset()
        if(page==Page.PLAY) go(Page.PAUSE)
        // Discard an unfinished recording on headset removal. A submitted export owns its frames.
        if(!mirrorRoute.away) {
            mirrorRoute.cancelShot(9)
            if(page==Page.MIRROR)studio.onPause()
        }
        if(page==Page.SCAN)arena.walk.end()
        if(page==Page.READY && motion.trialActive)motion.beginTrial()
        resumeRoom=scanned
        motion.stop();room.stop();audio.pause()
    }
    fun resume(){
        trackingOnce=false;motion.start();room.start();audio.resume();needsCenter=true
        if(page==Page.MIRROR)studio.media.onResume()
        if(page==Page.SCAN)room.beginReview()
    }
    fun dispose(){diagnostics.close();book.flushHabits();viewModelStore.clear();motion.stop();room.stop();arena.dispose();audio.close();studio.close()}
    fun endStep(){
        if(page!=Page.ENDING || !ending.canAssist)return
        ending.advance();endingChanged()
    }
    internal fun reflectEnding(seconds:Float){
        if(page!=Page.ENDING || stage!=1 || !seconds.isFinite() || seconds<=0f)return
        ending.tick(seconds.coerceAtMost(15f),true,false)
        age=ending.time
        if(stage!=1)endingChanged()
    }
    private fun endingChanged(){
        age=0f
        when(stage){
            1->{audio.cut();audio.play("chime");mirrorRoute.finale()}
            2->audio.play("chime")
            3->audio.play("bell")
            4->{book.pending=false;book.awoken=true;book.save();applyMilestones();audio.play("win");go(Page.RESULT)}
        }
    }
    fun tick(dt:Float){
        if(mirrorRoute.away)return
        age+=dt;time+=dt
        motion.sample(arena.world,dt,arena.keys::overKey,mirror,
            controllerTouch=page==Page.WAKE || page==Page.ENDING && stage==0,
            rayOverKey=arena.keys::rayOverKey)
        if(motion.originChanged){
            // An actual coordinate jump invalidates world-space edges. Keep
            // the admission decision and rebuild in the new frame in place.
            arena.trailScene.invalidateOrigin()
            needsCenter=true
            resumeRoom=false
            room.stop();room.start()
            if(page==Page.SCAN){arena.beginSurvey(newOrigin=true);lastProbe=-1f;room.beginReview()}
            else if(scanned)arena.relocateRoom()
            when(page){
                Page.CALIBRATE->motion.beginCalibration()
                Page.READY->if(motion.trialActive)motion.beginTrial()
                Page.MIRROR->{mirrorRoute.cancelShot(10);studio.reset()}
                else->Unit
            }
        }
        if(motion.headValid&&!trackingOnce){trackingOnce=true;needsCenter=true}
        if(needsCenter&&motion.headValid){arena.center();needsCenter=false}
        if(resumeRoom && motion.headValid){
            resumeRoom=false
            if(scanned)arena.restoreRoom()
        }
        if(loading)return
        if(masterAngry){
            val visible=motion.headValid && !arena.keys.systemOverlay && arena.trailScene.active
            val done=anger.step(dt,visible){audio.master(trail.provocation.voice)}
            if(done){
                toTrailBattle()
                return
            }
        }
        motion.mirrorFace.update(motion,dt,active=mirror && (page==Page.ENDING ||
            !studio.hasDraft && studio.panels.tool!=MirrorTool.WORKS),
            gestures=page==Page.MIRROR || page==Page.ENDING && stage in 1..2)
        motion.poseLegs(mirror,arena.mirrorYaw,dt)
        if(page==Page.MIRROR)studio.sample(motion,dt,arena.mirrorYaw,arena.mirrorOrigin,time)
        if(mirror){
            val live=page==Page.ENDING || !studio.hasDraft && !studio.media.permissionPending &&
                !studio.media.micActive && studio.effects && studio.panels.tool!=MirrorTool.WORKS
            if(mirrorLaugh.rising(motion.expression.laugh) && live && book.sounds &&
                (page==Page.ENDING || studio.countdown==0))audio.mirrorLaugh()
        }
        if(page==Page.SCAN&&motion.headValid&&age-lastProbe>=.10f){lastProbe=age;arena.survey()}
        if(motion.headValid && (page==Page.SCAN || scanned) &&
            room.review(motion.head,motion.height,scanned) && page==Page.SCAN && setup.canReuse &&
            !arena.walk.active)acceptRoom()
        if(scanned&&motion.headValid)arena.followPlayer(dt)
        if(page==Page.CALIBRATE&&motion.calibrationProgress>=1f&&age>1f)tryPunches()
        if(page==Page.WAKE){
            if(!scanned){enterRoom(Page.WAKE);return}
            val before=invitation.time;val already=secretAccepted
            invitation.tick(dt,!already && before>=8f && motion.trackedHands && arena.touch(.13f,true))
            age=invitation.time
            if(age>=5.6f && before<5.6f)audio.laugh(reveal=true)
            if(!already && secretAccepted){audio.cut();audio.play("crack")}
            if(invitation.ready && motion.both)start()
        }
        if(page==Page.ENDING){
            val last=stage;val before=ending.time
            // Once the gold ring prompt appears, palm tracking alone cannot complete the touch.
            val missingTips=stage==0 && before>=3f && !motion.controllers && motion.leftTip==null && motion.rightTip==null
            val touch=when(stage){
                0->motion.trackedHands && before>=3f && arena.touch(.18f,true)
                2->arena.fistTouch()
                else->false
            }
            val tracked=motion.trackedHands && !missingTips && (stage!=2 || motion.canMeasureFist)
            val elapsed=if(stage==2 && tracked)motion.trackedStep else dt
            ending.tick(elapsed,tracked,touch)
            age=ending.time
            if(stage!=last)endingChanged()
            else if(stage==0 && age>=1.3f && before<1.3f){audio.play("bell");audio.laugh(reveal=true)}
        }
        val f=fight
        if(page==Page.PLAY && f!=null){
            val p=practice
            audio.guide(p,if(p?.showing==true || p!=null && p.wait>0f)motion.headValid else !f.paused)
            if(f.resuming){
                // Do not deliver the menu click, a stored punch or any charging
                // time while the player is getting back into position.
                motion.primeResumeStance(arena.chest)
                f.step(dt,Controls(tracked=motion.headValid))
                diagnostics.frame(dt)
                if(!f.resuming)resetHands(keepStance=true)
                arena.draw(dt);audio.update(page,null);return
            }
            if(f.canSkip){
                diagnostics.frame(dt)
                arena.draw(dt);audio.update(page,null);return
            }
            if(p!=null && (p.wait>0f || (p.showing && (!motion.headValid || p.preview(f,dt))))){
                diagnostics.frame(dt)
                if(p.wait>0f && (p.passed || motion.headValid) && !p.canSkip && p.advance(dt)){
                    if(p.passed)finishSkill(false) else repeatSkill()
                }
                arena.draw(dt);audio.update(page,null);return
            }
            val input=motion.controls(f,arena.chest,arena.size,arena::surface,
                allowCharge=true,movingMark=arena.movingMark(f))
            arena.observe(input)
            val oldFollow=f.follow
            val wasBarrage=f.phase==Phase.BARRAGE
            f.step(dt,input)
            if(p!=null)audio.guide(p,!f.paused)
            diagnostics.frame(dt,input)
            if(f.canSkip)resetHands()
            motion.feedback(f,book.haptics)
            if(f.resolved && (!resultRecorded || (wasBarrage && f.phase!=Phase.BARRAGE)))recordResult(f)
            if(p!=null){
                val passed=p.passed
                p.score(f,input,dt)
                if(!passed && p.passed)saveSkill(p,false)
            }
            if(f.follow!=oldFollow && f.follow!=Follow.NONE)audio.follow(f.follow)
            audio.chargeFrame(motion)
            if(f.level==0&&f.phase==Phase.FIGHT&&previousLesson!=f.lesson){
                previousLesson=f.lesson;audio.speak(11+f.lesson)
            }
            if(f.phase==Phase.FINISH && !toldFinish){audio.speak(6);toldFinish=true}
            if(f.phase!=Phase.FINISH && p?.skill==GymSkill.FINISH)toldFinish=false
            if(f.phase==Phase.RESULT && p==null){
                go(if(book.pending)Page.ENDING else Page.RESULT)
            }
        }
        arena.draw(dt)
        audio.update(page,if(practice==null)fight else null,page==Page.MIRROR && studio.media.micActive)
        if(mirror)mirrorRoute.offer()
    }
}
