package dev.naiquan.content

import android.Manifest.permission.CAMERA
import android.Manifest.permission.RECORD_AUDIO
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import android.util.Log
import android.window.OnBackInvokedCallback
import android.window.OnBackInvokedDispatcher
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import com.pico.spatial.ui.foundation.content.panelSize
import com.pico.spatial.core.ecs.AttachmentPanelComponent
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pico.spatial.ui.foundation.content.SpatialView
import dev.naiquan.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.isActive

private const val FACE_TRACKING = "com.picovr.permission.FACE_TRACKING"
private const val STARTUP_REQUEST_VERSION = 1

private fun Context.hostActivity():Activity?{
    var host:Context?=this
    while(host is ContextWrapper){
        if(host is Activity)return host
        val base=host.baseContext
        if(base===host)break
        host=base
    }
    return null
}

private enum class Access(vararg val names:String){
    STARTUP(Motion.HAND,Motion.EYE,RoomSense.PERMISSION,FACE_TRACKING,CAMERA,RECORD_AUDIO),
    HANDS(Motion.HAND),ROOM(RoomSense.PERMISSION),EYES(Motion.EYE),
    FACE(FACE_TRACKING,RECORD_AUDIO),PHOTO(CAMERA),VOICE(RECORD_AUDIO)
}

// Count only time actually spent in the interactive scene. A first-run prompt
// can return before the lobby has loaded, including while the app is paused.
private class PermissionGuide(private val g:Club){
    var pending:Access?=null
    private var page:Page?=null
    private var left=0f

    fun complete(){
        val access=pending?:return
        pending=null
        if(g.error.isNotEmpty())return
        fun missing(key:String)=g.context.checkSelfPermission(key)!=PackageManager.PERMISSION_GRANTED
        g.permissionHint=when{
            (access==Access.STARTUP || access==Access.HANDS) && missing(Motion.HAND)->
                "未开启手部追踪，可用双手柄继续"
            (access==Access.STARTUP || access==Access.ROOM) && missing(RoomSense.PERMISSION)->
                "未开启空间识别，可用虚拟围绳"
            access==Access.EYES && missing(Motion.EYE)->"未开启眼动，转头也能瞄准"
            access==Access.FACE && !g.facePermission->"未开启面捕，奶镜仍可跟随头和手"
            // MirrorMedia has its own camera and microphone fallback actions.
            else->""
        }
        page=if(g.loading)null else g.page
        left=4f
    }

    fun expire(dt:Float):Boolean{
        if(g.permissionHint.isEmpty() || g.loading)return false
        if(page==null)page=g.page
        left-=dt
        if(page==g.page && left>0f)return false
        g.permissionHint=""
        return true
    }
}

// Keep the result registration stable when the stage or its Activity is recreated.
// Only the in-flight flag survives. A replacement world never inherits media opt-ins.
private class PermissionDialog(val asking:MutableState<Boolean>){
    var onResult:((Map<String,Boolean>)->Unit)?=null
}

// A timed instruction must appear with its 3D prompt. Ordinary hit feedback
// already has a visual on the glove or opponent, so scores can stay throttled.
private class PanelChanges {
    private var guard=Guard.NONE
    private var perfect=false
    private var counter=false
    private var follow=Follow.NONE
    private var ready=false
    private var charged=false
    private var paused=false
    private var resuming=false
    private var lesson=0
    private var failures=0
    private var poseReady=false
    private var holding=false
    private var readId=0
    private var readNotice=""
    private var shakeCount=0
    private var guardLost=false
    private var chargePoints=0
    private var breaching=false
    private var target=-1
    private var ringAimed=false
    private var assist=false
    private var inputSide=0
    private var correction:String?=null
    private var sequence=0
    private var nextPunch:Punch?=null
    private var nextLeft:Boolean?=null
    private var comboTrack=-1
    private var comboStep=0
    private var opener:Punch?=null
    private var demo:String?=null
    private var feedback=""
    private var skip=false
    private var trialStep=0
    private var trialReturning=false
    private var inputReady=false
    private var ending=0
    private var beamHits=0

    fun changed(g:Club):Boolean{
        val m=g.motion
        val source=(if(m.leftController)1 else 0) or (if(m.rightController)2 else 0) or
            (if(m.left==null)4 else 0) or (if(m.right==null)8 else 0)
        val inputChange=source!=inputSide
        inputSide=source
        if(g.page!=Page.PLAY){
            val available=when(g.page){
                Page.SCAN->m.headValid
                Page.READY->g.canEnterFight
                Page.ENDING,Page.WAKE,Page.CALIBRATE->m.both
                else->return inputChange && (g.page==Page.HOME || g.page==Page.SETTINGS || g.guide!=null)
            }
            val refresh=inputChange || inputReady!=available || ending!=g.stage ||
                assist!=g.endingAssist ||
                (g.page==Page.READY && (trialStep!=m.trialStep || trialReturning!=m.trialReturning))
            assist=g.endingAssist
            inputReady=available
            ending=g.stage
            trialStep=m.trialStep
            trialReturning=m.trialReturning
            return refresh
        }
        val f=g.fight?:return false
        val inPerfect=f.qte>0f && f.qte<=f.perfectWindow
        val responding=f.counter>0f
        val full=maxOf(g.motion.leftCharge,g.motion.rightCharge)>=.999f
        val drill=g.practice
        val example=if(drill?.showing==true)drill.demoHint else null
        val message=drill?.feedback.orEmpty()
        val canSkip=f.canSkip || drill?.canSkip==true
        val next=if(f.follow==Follow.SEQUENCE)f.followHits else 0
        val fix=f.followCorrection
        // Update on action transitions, without sampling the countdown
        // or continuous hand movement into Compose on every frame.
        val move=f.nextPunch
        val left=if(move!=null)f.nextLeft else null
        val track=if(move!=null && f.follow==Follow.NONE && !responding)f.comboTrack else -1
        val step=if(track>=0)f.comboStep else 0
        val firstPunch=if(track==0 && step>0)f.comboLastMotion else null
        val held=f.guardingNow || f.slippingNow
        val ring=if(f.phase==Phase.BARRAGE || f.follow==Follow.RUSH)f.ringIndex else -1
        val aimed=ring>=0 && m.ringLock==ring
        val notice=f.readCorrection.ifEmpty{f.readFeedback}
        val hits=f.surge?.successes ?: 0
        val refresh=beamHits!=hits || inputChange || readId!=f.readId || readNotice!=notice ||
            nextPunch!=move || nextLeft!=left || comboTrack!=track || comboStep!=step || opener!=firstPunch ||
            guard!=f.guard || perfect!=inPerfect || counter!=responding ||
            held!=holding || (f.stiff>0f)!=guardLost || f.shakes!=shakeCount || f.domainEnergy!=chargePoints ||
            (f.breach>0f)!=breaching || target!=ring || aimed!=ringAimed || assist!=f.allowAuto ||
            follow!=f.follow || ready!=f.followReady || (!charged && full) ||
            paused!=f.paused || resuming!=f.resuming ||
            lesson!=f.lesson || failures!=f.failures || poseReady!=f.lessonPoseReady ||
            correction!=fix || sequence!=next || demo!=example || feedback!=message || skip!=canSkip
        beamHits=hits
        holding=held
        readId=f.readId
        readNotice=notice
        guardLost=f.stiff>0f
        shakeCount=f.shakes
        chargePoints=f.domainEnergy
        breaching=f.breach>0f
        target=ring
        ringAimed=aimed
        assist=f.allowAuto
        guard=f.guard
        perfect=inPerfect
        counter=responding
        follow=f.follow
        ready=f.followReady
        charged=full
        paused=f.paused
        resuming=f.resuming
        lesson=f.lesson
        failures=f.failures
        poseReady=f.lessonPoseReady
        correction=fix
        sequence=next
        nextPunch=move
        nextLeft=left
        comboTrack=track
        comboStep=step
        opener=firstPunch
        demo=example
        feedback=message
        skip=canSkip
        return refresh
    }
}

@Composable fun HomeStage(){
    val busy=rememberSaveable{mutableStateOf(false)}
    val dialog=remember{PermissionDialog(busy)}
    val contract=remember{ActivityResultContracts.RequestMultiplePermissions()}
    val request=rememberLauncherForActivityResult(contract){ result ->
        busy.value=false
        dialog.onResult?.invoke(result)
    }
    // A replacement host must get a new world, not the one disposed by its predecessor.
    var restart by remember{mutableIntStateOf(0)}
    key(LocalLifecycleOwner.current,LocalActivity.current,restart){
        StageSession(dialog,{restart++}){request.launch(it)}
    }
}

@Composable private fun StageSession(dialog:PermissionDialog,reload:()->Unit,launchPermissions:(Array<String>)->Unit){
    val ctx=LocalContext.current.applicationContext
    val life=LocalLifecycleOwner.current
    val activity=LocalActivity.current ?: (life as? Activity) ?: LocalContext.current.hostActivity()
    val g=remember{Club(ctx)}
    val permissionGuide=remember(g){PermissionGuide(g)}
    var attached by remember{mutableStateOf(false)}
    var visible by remember{mutableStateOf(false)}
    var pulse by remember{mutableIntStateOf(0)}
    val prefs=remember(ctx){ctx.getSharedPreferences("naiquan-permissions",Context.MODE_PRIVATE)}
    fun offered()=prefs.getInt("startup_request_version",0)>=STARTUP_REQUEST_VERSION
    var startupOffered by remember{mutableStateOf(offered())}
    var asking by dialog.asking
    var optional by remember{mutableStateOf<String?>(null)}
    // A recreated host must never inherit the previous wearer's picker result.
    var photoRequest by remember{mutableStateOf<Long?>(null)}
    fun fail(t:Exception,reason:String="拳馆运行中断"){
        if(t is CancellationException)throw t
        if(g.error.isNotEmpty())return
        Log.e("NaiQuan","Stage interrupted",t)
        g.error="$reason\n重新载入会保留存档"
        g.permissionHint=""
        g.loading=false
        // The panels are siblings of the failed world and must stay interactive.
        runCatching{g.pause()}.onFailure{
            Log.w("NaiQuan","Stage pause failed",it)
            runCatching{g.motion.stop()}
            runCatching{g.room.stop()}
            runCatching{g.audio.pause()}
        }
        runCatching{g.audio.playFailure()}
        runCatching{g.arena.world.enabled=false}
        runCatching{g.arena.center();g.arena.layout()}.onFailure{Log.w("NaiQuan","Error panel layout failed",it)}
        pulse++
    }
    fun resumeIfReady(){
        if(!visible || !attached || g.error.isNotEmpty())return
        try{g.resume()}catch(e:Exception){fail(e,"追踪启动失败")}
    }
    fun permissionResult(result:Map<String,Boolean>){
        val permission=optional
        optional=null
        val access=permissionGuide.pending
        permissionGuide.complete()
        if(access==Access.FACE)g.mirrorRoute.permissionResult()
        if(access==Access.STARTUP && result.containsKey(FACE_TRACKING) && result.containsKey(RECORD_AUDIO))
            prefs.edit().putBoolean("mirror_access_offered",true).apply()
        if(g.loading)g.loadingHint="正在布置拳馆…"
        resumeIfReady()
        if(permission!=null && g.page==Page.MIRROR && g.error.isEmpty()){
            val granted=result[permission]==true &&
                ctx.checkSelfPermission(permission)==PackageManager.PERMISSION_GRANTED
            g.studio.media.permissionResult(permission,granted)
        }
        pulse++
    }
    val photoPicker=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){ result ->
        val ticket=photoRequest
        photoRequest=null
        if(ticket!=null && g.page==Page.MIRROR && g.error.isEmpty()){
            val intent=result.data
            val clip=intent?.clipData
            val uri=when {
                clip!=null && clip.itemCount>1 -> null
                intent?.data!=null -> intent.data
                clip?.itemCount==1 -> clip.getItemAt(0).uri
                else -> null
            }
            g.studio.roomPhotoResult(ticket,result.resultCode==Activity.RESULT_OK,uri)
        }
        pulse++
    }
    DisposableEffect(life,activity,g){
        var leaving=false
        dialog.onResult=::permissionResult
        fun ask(access:Access){
            if(!visible || asking || photoRequest!=null || leaving || g.error.isNotEmpty() ||
                activity?.isFinishing==true || activity?.isDestroyed==true)return
            val need=access.names.filter{ctx.checkSelfPermission(it)!=PackageManager.PERMISSION_GRANTED}
            if(need.isEmpty())return
            permissionGuide.pending=access
            if(access==Access.FACE)g.mirrorRoute.requestStarted()
            g.permissionHint=""
            if(access==Access.STARTUP && g.loading){
                g.loadingHint="权限可跳过，稍后可在设置中开启"
                pulse++
            }
            asking=true
            try{
                launchPermissions(need.toTypedArray())
            }catch(e:RuntimeException){
                asking=false
                permissionGuide.complete()
                if(access==Access.FACE)g.mirrorRoute.permissionResult()
                if(g.loading)g.loadingHint="正在布置拳馆…"
                pulse++
                Log.w("NaiQuan","Permission request unavailable",e)
            }
        }
        fun offerStartupPermissions(){
            if(startupOffered || asking || leaving || activity?.isFinishing==true ||
                activity?.isDestroyed==true || g.error.isNotEmpty())return
            if(!offered()){
                // Mark this permission set before the system dialog can pause/recreate us.
                // A denial or cancelled dialog is retried only by an explicit user action.
                prefs.edit().putInt("startup_request_version",STARTUP_REQUEST_VERSION).apply()
                ask(Access.STARTUP)
            }
            startupOffered=true
        }
        g.permission={ask(Access.HANDS)}
        g.requestSpace={ask(Access.ROOM)}
        g.requestEye={ask(Access.EYES)}
        g.requestFace={ask(Access.FACE)}
        g.studio.launchRoomPhoto={ ticket ->
            if(g.page!=Page.MIRROR || !visible || asking || photoRequest!=null || leaving ||
                g.error.isNotEmpty() || activity==null || activity.isFinishing || activity.isDestroyed) false
            else {
                photoRequest=ticket
                try {
                    photoPicker.launch(MirrorRoomPhoto.intent())
                    true
                } catch(e:RuntimeException){
                    photoRequest=null
                    throw e
                }
            }
        }
        // Only an explicit switch in the mirror may enable a camera or recording.
        // The initial batch and manual face retry never set this media request.
        g.studio.media.requestPermission={ name ->
            val media=g.studio.media
            if(name==CAMERA || name==RECORD_AUDIO){
                if(g.page!=Page.MIRROR || !visible || asking || leaving || g.error.isNotEmpty()){
                    media.permissionResult(name,false)
                }else if(ctx.checkSelfPermission(name)==PackageManager.PERMISSION_GRANTED){
                    media.permissionResult(name,true)
                }else{
                    optional=name
                    ask(if(name==CAMERA)Access.PHOTO else Access.VOICE)
                    if(!asking && optional==name){
                        optional=null
                        media.permissionResult(name,ctx.checkSelfPermission(name)==PackageManager.PERMISSION_GRANTED)
                    }
                }
            }
        }
        fun leave(retry:Boolean){
            // Some spatial hosts provide a LifecycleOwner without an Activity.
            // Replacing the keyed session also replaces the failed ECS world.
            val host=activity
            if(host==null){
                if(retry && !leaving){leaving=true;reload()}
                else if(!retry && g.error.isNotEmpty()){
                    g.error="请从系统菜单退出奶拳，或重新载入"
                    pulse++
                }
                return
            }
            host.runOnUiThread{
                if(leaving || host.isFinishing || host.isDestroyed)return@runOnUiThread
                leaving=true
                try{
                    if(retry)host.recreate() else host.finish()
                }catch(e:RuntimeException){
                    Log.w("NaiQuan","Stage recovery unavailable",e)
                    if(retry)reload() else{
                        leaving=false
                        if(g.error.isNotEmpty()){
                            g.error="请从系统菜单退出奶拳，或重新载入"
                            pulse++
                        }
                    }
                }
            }
        }
        g.retryStage={leave(true)}
        g.closeStage={leave(false)}
        // Stage delivers left Y and right B as system Back. Own it once here,
        // not once per attachment or through another controller polling path.
        val dispatcher=activity?.onBackInvokedDispatcher
        val back=OnBackInvokedCallback {
            if(!visible || leaving || asking || photoRequest!=null || g.mirrorRoute.away ||
                activity?.isFinishing==true || activity?.isDestroyed==true)return@OnBackInvokedCallback
            try{
                g.stageBack()
                pulse++
            }catch(t:Exception){fail(t)}
        }
        dispatcher?.registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT,back)
        val observer=LifecycleEventObserver{_,e->
            when(e){
                Lifecycle.Event.ON_RESUME->{
                    visible=true
                    offerStartupPermissions()
                    resumeIfReady()
                }
                Lifecycle.Event.ON_PAUSE->{
                    visible=false
                    if(g.error.isEmpty())try{g.pause()}catch(t:Exception){fail(t)}
                }
                else->Unit
            }
        }
        life.lifecycle.addObserver(observer)
        onDispose{
            leaving=true
            dispatcher?.unregisterOnBackInvokedCallback(back)
            life.lifecycle.removeObserver(observer)
            dialog.onResult=null
            g.permission={};g.requestSpace={};g.requestEye={};g.requestFace={}
            photoRequest=null
            g.studio.launchRoomPhoto=null
            g.studio.media.requestPermission=null
            g.retryStage={};g.closeStage={}
            runCatching{g.dispose()}.onFailure{Log.w("NaiQuan","Stage cleanup interrupted",it)}
        }
    }
    BindMirrorTracking(g,activity,visible,ready=startupOffered && !asking)
    BindGloveHaptics(g.motion)
    val sideSize=panelSize(342.dp,Dp.Unspecified)
    val footSize=panelSize(558.dp,Dp.Unspecified)
    val middle=AttachmentPanelComponent.Alignment.CENTER
    SpatialView(modifier=Modifier.fillMaxSize(),attachments={
        AttachmentPanel(id="center",alignment=middle){Panel(g,"center",pulse){pulse++}}
        AttachmentPanel(id="left",size=sideSize,alignment=middle){Panel(g,"left",pulse){pulse++}}
        AttachmentPanel(id="right",size=sideSize,alignment=middle){Panel(g,"right",pulse){pulse++}}
        AttachmentPanel(id="foot",size=footSize,alignment=middle){Panel(g,"foot",pulse){pulse++}}
    },initial={content,panels->
        Log.i("NaiQuan","Stage view attached v${g.version}")
        try{
            // The recovery controls must survive a failed world attachment.
            for(id in listOf("center","left","right","foot"))panels.entity(id)?.let{
                g.arena.attach(id,it)
                content.addEntity(it)
            }
            content.addEntity(g.arena.world)
            attached=true
        }catch(e:Exception){
            fail(e,"拳馆界面未能打开")
        }
    })
    LaunchedEffect(attached){
        if(!attached || g.error.isNotEmpty())return@LaunchedEffect
        var failure="拳馆未能载入"
        try{coroutineScope{
            resumeIfReady()
            if(g.error.isNotEmpty())return@coroutineScope
            Log.i("NaiQuan","Preparing stage resources")
            val artwork=launch { ArtBook.prepare(ctx.resources) }
            g.arena.center()
            g.arena.layout()
            g.arena.prepare()
            artwork.join()
            if(g.error.isNotEmpty())return@coroutineScope
            failure="拳馆运行中断"
            Log.i("NaiQuan","Lobby ready, ring and first fighter")
            val roster=launch {
                try{
                    g.arena.prepareRoster()
                    Log.i("NaiQuan","Assets ready, ring, Coffey reference and 12 forms")
                }catch(e:Exception){fail(e,"奶蛙模型未能载入")}
            }
            val panelChanges=PanelChanges()
            var last=0L;var update=0f;var revision=-1;var phase:Phase?=null
            while(isActive){
                val now=withFrameNanos{it}
                if(g.error.isNotEmpty())break
                g.arena.keys.systemOverlay=!visible || asking || photoRequest!=null || g.mirrorRoute.away
                if(!visible){last=0L;continue}
                // The lobby, permissions and calibration only use the starter. Keep fight
                // clocks stopped and hide gallery actions until all variants are available.
                if(!roster.isCompleted && when(g.page){
                    Page.PLAY,Page.ALBUM,Page.MIRROR,Page.ENDING,Page.WAKE,Page.TRAIL -> true
                    else -> false
                }){
                    g.loading=true
                    g.loadingHint="正在准备奶蛙的动作…"
                    g.arena.layout()
                    pulse++
                    roster.join()
                    g.loading=false
                    last=0L;revision=-1
                    continue
                }
                val entering=g.revision
                if(revision!=entering){
                    if(permissionGuide.expire(0f))pulse++
                    // A cached scene switches straight away. If a large model
                    // is still loading, replace stale actions with its status.
                    val pending=launch{
                        delay(250L)
                        if(visible && g.revision==entering && g.error.isEmpty()){
                            g.loadingHint=when(g.page){
                                Page.MIRROR,Page.ENDING->"正在准备奶镜…"
                                Page.PLAY,Page.READY->"正在布置擂台…"
                                else->"正在切换场景…"
                            }
                            g.loading=true
                            g.arena.layout()
                            pulse++
                        }
                    }
                    failure=if(g.page==Page.MIRROR || g.page==Page.ENDING)"奶镜未能载入" else "场景未能载入"
                    try{g.arena.loadStageIfNeeded()}finally{
                        pending.cancel()
                        if(g.loading){g.loading=false;pulse++}
                    }
                    failure="拳馆运行中断"
                    // The frame timestamp precedes a potentially suspended load.
                    // Start on a fresh frame, without replaying loading-time punches.
                    last=0L
                    if(!visible || g.error.isNotEmpty() || g.revision!=entering)continue
                    if(g.page==Page.PLAY)g.motion.reset()
                    revision=entering
                    continue
                }
                val first=last==0L
                val dt=if(first).012f else ((now-last)/1e9f).coerceIn(.001f,.08f)
                last=now
                g.tick(dt)
                update-=dt
                if(permissionGuide.expire(dt))update=0f
                if(panelChanges.changed(g))update=0f
                if(first || revision!=g.revision || phase!=g.fight?.phase){
                    phase=g.fight?.phase;update=0f
                    Log.i("NaiQuan","Screen=${g.page} phase=$phase head=${g.motion.headValid} hands=${g.motion.both} planes=${g.room.planes.size}")
                }
                if(update<=0f){
                    pulse++
                    val period=when(g.page){
                        Page.PLAY->.06f
                        Page.PAUSE->if(g.guide!=null).1f else .4f
                        Page.WAKE->if(g.fadingMenu).033f else .12f
                        Page.SETTINGS->if(g.trackingPanel).10f else .4f
                        Page.READY,Page.SCAN,Page.CALIBRATE,Page.MIRROR,Page.ENDING,Page.GYM->.12f
                        else->.4f
                    }
                    // Preserve fractional frames, never replay missed refreshes.
                    update=if(update<=-period)period else update+period
                }
            }
        }}catch(c:CancellationException){throw c}
        catch(t:Exception){fail(t,failure)}
    }
}
