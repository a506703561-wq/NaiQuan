package dev.naiquan

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import dev.naiquan.ImpactParticles.Burst
import dev.naiquan.ImpactParticles.Tint
import kotlinx.coroutines.*
import kotlin.math.*
import kotlin.random.Random

private val Entity.tf get()=requireNotNull(components[TransformComponent::class.java])
private fun Entity.place(p:V,q:Quat?=null,k:Float?=null){
    val tr=tf
    tr.setPosition(p)
    if(q!=null)tr.setQuaternion(q)
    if(k!=null)tr.setScaleVector(V(k,k,k))
}
private fun Entity.resize(x:Float,y:Float,z:Float)=tf.setScaleVector(V(x,y,z))
private fun Entity.show(v:Boolean){if(selfEnabled!=v)enabled=v}
private fun yaw(a:Float)=Quat(0f,sin(a/2),0f,cos(a/2))
private fun bank(a:Float)=Quat(0f,0f,sin(a/2),cos(a/2))
private fun pitch(a:Float)=Quat(sin(a/2),0f,0f,cos(a/2))
private const val HALF=1.5707963f
private fun V.flat()=V(x,0f,z)
private fun V.unit():V=if(length()>.0001f)this/length() else V(0f,0f,-1f)
private fun V.angle()=atan2(-x,-z)

class RingWorld(private val g:Club) {
    val world=Entity()
    private val hitDigits=HitDigits(world,::surface)
    internal val trailScene=TrailScene(g,::prop)
    private val m get()=g.motion
    private val rig=FrogRig()
    private val rika=RikaCompanion(world)
    private val lookingGlass by lazy(LazyThreadSafetyMode.NONE) { MirrorPortal(world) }
    private var glassPrepared=false
    private val inMirror get()=g.mirror && glassPrepared && (g.page==Page.ENDING ||
        !g.studio.hasDraft && g.studio.panels.tool!=MirrorTool.WORKS)
    private val particles=ImpactParticles(g)
    private val battlePointer=BattlePointer()
    private val powerGlow=ChargeEffects(::prop)
    private val regalia=RewardEffects(::prop,particles,g)
    private var chargedSide=0
    private var swingSpark=-1
    private var albumSpark=false
    private var response=Cue.NONE
    private var responseAge=9f
    private var gainSeen=0
    private var breakSeen=0
    private var incoming=Guard.NONE
    private var parried=Guard.NONE
    private var poseFrame=-1L
    private var raised=0
    private var covered=false
    private var ducked=false
    private var leaned=false
    private val returningAt=FloatArray(2){-1f}
    private var handHint=0
    private var hintedPunch:Punch?=null
    private var hintStart=0f
    private var hintHand=0
    private var hintFrame=-1L
    private var trialFrame=-1L
    private var trialStart=0f
    private var readBeat=-1
    private var readFraction=1f
    private var readScale=1f
    private var moodSerial=-1
    private var emberIndex=-1
    private var nextEmber=0f
    private var breathAt=-1f
    private var breathOpen=false
    /** Read only the detector's current verdict. A held hand can sustain a
     * block, but a menu click or a preview must never light last frame's shield. */
    internal fun observe(input:Controls){
        poseFrame=if(input.tracked && !input.taunt)propFrame+1L else -1L
        raised=(if(input.leftGuard)1 else 0) or (if(input.rightGuard)2 else 0)
        covered=input.cover
        ducked=input.duck
        leaned=input.lean
    }
    private var blockSeen=0
    private var hurtSeen=0
    private var breakPart=Part.BELLY
    private var struckAt=V.ZERO
    // Pulses follow game events rather than the display frame rate.
    private var shiftPulse=-1f
    private var nextFieldSpark=0f
    private var breachSeen=false
    private var trialPulse=-1L
    private val dashFrames=longArrayOf(-2L,-2L)
    private var landingAge=1f
    private var landingAt=V.ZERO
    private var landingForce=0f
    private var retreatOwner:BossSurge?=null
    private var retreatStart=V.ZERO
    private var retreatTurn=yaw(0f)
    private var retreatLanded=false
    private val templates=mutableMapOf<String,Entity>()
    private val equipment=ExpeditionGear(templates,::prop,particles)
    private val styleArt=FrogStrikeArt(::prop,particles)
    private val markers=BattleMarkers({name,key,at,face,radius->
        prop(name,key).place(at,face,radius)
    },particles::emit)
    private val surgeArt=SurgeArt({name,key,p,q,d->
        prop(name,key).apply{place(p,q);resize(d.x,d.y,d.z)}
    },particles::emit)
    private val orbitDefeat=OrbitDefeat({name,key,p,q,d->
        prop(name,key).apply{place(p,q);resize(d.x,d.y,d.z)}
    },particles::emit)
    private var streetRailsReady=false
    private var streetRailsAttempted=false
    // A key such as "glow" may change material from one frame to the next.
    // Key within the model pool, and retire only instances seen last frame.
    private class Instance(val node:Entity,var frame:Long=-1L)
    private val props=HashMap<String,HashMap<String,Instance>>()
    private var previousProps=ArrayList<Instance>(96)
    private var shownProps=ArrayList<Instance>(96)
    private var propFrame=0L
    private val panels=mutableMapOf<String,Entity>()
    internal val keys=KeyDeck(g)
    private var checkedPanel=false
    val widths=mutableMapOf<String,Float>()
    var dwell=0f
        private set
    private var eye=V(0f,1.55f,0f)
    private var angle=0f
    internal val mirrorYaw get()=angle
    internal val mirrorOrigin get()=eye
    private var facing=yaw(0f)
    private var anchor=V.ZERO
    private var roomOrigin=V.ZERO
    private var roomFacing=yaw(0f)
    private var turnTime=0f
    var chest=V.ZERO
    var size=1f
    private var chestRot=yaw(0f)
    private var groundRot=yaw(0f)
    private val footing=RingFooting()
    private var standingEyes=0f
    private var ribbonSlope=.43f
    private var gloveAxis=V.ZERO
    private var gloveOffset=0f
    private var takeoff=V.ZERO
    private var airborne:V?=null
    private var skyAmount=0f
    private var returningTime=0f
    private var skyMark:V?=null
    private var skyIndex=-1
    private var mark=V.ZERO
    private var hit=10f
    private var hitId=0
    private var sawBarrage=false
    private var cueId=0
    private var clash=9f
    private var recenterTime=0f
    private var touchLock=0f
    private var reaction=""
    private val inertia=BodyResponse()
    private var ropeTime=0f
    private var ropeContact=V.ZERO
    private var resumeFlight=false
    private var resumeFinisher=false
    private var plan=ArenaBoundary.create(Footprint(0f,0f),emptyList(),emptyList(),null)
    private var surveyed:List<RoomPlane>?=null
    private var measuredFloor:RoomPlane?=null
    private var basePlan=plan
    private var fixedOutline=false
    private data class Accepted(val ring:ArenaBoundary,val fixed:Boolean,val planes:List<RoomPlane>?,
        val ground:RoomPlane?,val floor:Float,val measured:Boolean)
    private var beforeScan:Accepted?=null
    internal val walk=WalkDraft(Dispatchers.Default.asExecutor()) { edges ->
        if(g.page==Page.SCAN && edges.size>=3){
            plan=ArenaBoundary.custom(m.head.base(),edges,basePlan.items)
            g.radius=plan.clearance.coerceIn(.7f,2.75f)
        }
    }
    private var launch:RingBounce?=null
    private var lastImpact:RingBounce?=null
    private val scenery=PaintedStage(world,g)
    private var lastArmor=0
    private var brokenAt=V.ZERO
    private var debris=3f
    private var wasBlocked=false
    private val finaleReach=FinaleReach()
    private var fingerEnd:V?=null
    private var fingerContact:V?=null
    private var fistSide=0
    private var fistContact:V?=null
    val wallSegments get()=plan.known
    private fun V.base()=Footprint(x,z)
    private fun Footprint.v(y:Float)=V(x,y,z)
    fun surface(zone:Part)=rig.surface(zone)?:bodySpot(zone)

    /** Used before step for the actual displayed target and after it for drawing. */
    internal fun movingMark(f:Fight):V?=when{
        f.phase==Phase.BARRAGE && f.ringIndex==skyIndex->skyMark
        f.follow==Follow.TARGET && f.followReady->targetPoint(f,f.targetT)
        else->null
    }

    private fun rebaseFighter(){
        orbitDefeat.reset()
        footing.reset()
        ribbonSlope=.43f;gloveOffset=0f
        airborne=null;skyMark=null;skyIndex=-1;skyAmount=0f;returningTime=0f
        started=false
    }

    private fun targetPoint(f:Fight,t:Float):V{
        val start=surface(f.targetFrom)
        val dir=surface(f.targetTo)-start
        val pad=if(f.targetFrom!=f.targetTo).115f*size*sin(PI.toFloat()*t) else 0f
        return start+dir*t+lateral(0f,0f,.05f+pad)
    }

    private fun flightAxis(at:Footprint):Footprint{
        val outward=at-m.head.base()
        return if(outward.length()>.04f)outward.unit() else relative(0f,0f,-1f).base()
    }

    private var lastAir=0f
    private var trail=9f
    private var volume=0f
    private var nextIdle=0f
    private var responseDuration=1f
    private var lastHome=-1
    private var celebration=0f
    private var animTime=0f
    private var albumPart=Part.BELLY
    private var albumTime=2f
    private var albumSide=-1
    private var albumPower=0f
    private var albumForm=0
    private var reference:Entity?=null
    private var albumClock=0f
    private var albumAngle=0f
    private val demoBody=BodyResponse()
    private fun selectPreview(form:Int) {
        if(albumForm==form)return
        albumForm=form
        rig.relax()
        demoBody.reset()
        albumTime=2f
        albumSpark=false
        demoHits=0
    }
    private var demoHits=0
    private var frogPos=V.ZERO
    private var started=false
    fun contact(part:Part,punch:Punch,power:Int,side:Int){
        val f=g.fight
        if(punch==Punch.CHARGE && f?.autoFinisher==false)powerGlow.contact(side,g.time)
        if(f!=null)scenery.contact(f)
        wasBlocked=f?.hitBlocked==true
        struckAt=f?.hitMark?.let{V(it.x,it.y,it.z)} ?:
            (if(f?.phase==Phase.BARRAGE && f.ring==part)skyMark else null) ?:
            (surface(part)+lateral(0f,0f,if(wasBlocked).145f else .059f))
        if(f!=null)regalia.hit(f,g.wornSoulGlove==SoulGlove.LEGEND,struckAt,chestRot,side,size)
        // One event per measured contact, including two hands between render frames.
        val burst=when{
            f?.phase==Phase.IMPACT->Burst.FINISH
            wasBlocked || f?.hitArmor==true && f.armor>0->Burst.DEFLECT
            f?.hitCritical==true->Burst.CRITICAL
            punch==Punch.RAPID || f?.phase==Phase.BARRAGE || f?.follow==Follow.RUSH->Burst.QUICK
            power>=2->Burst.POWER
            else->Burst.LIGHT
        }
        val tint=when(burst){
            Burst.DEFLECT->if(wasBlocked)Tint.AQUA else Tint.PEARL
            Burst.CRITICAL->Tint.RED
            Burst.POWER,Burst.FINISH->Tint.GOLD
            else->particles.gloveTint
        }
        val motion=f?.hitMotion ?: punch
        fun jet(path:Punch,s:Int)=when(path){
            Punch.HOOK->lateral(-.94f*s,.21f,.08f)
            Punch.UPPER->lateral(-.14f*s,1f,.12f)
            else->lateral(.44f*s,.52f,.25f)
        }
        val partner=f?.hitPartner
        fun pairedPoint(s:Int):V?{
            if(partner!=null && s!=side){
                val other=partner.part ?: return null
                if(partner.guardAtContact==true)return surface(other)+lateral(0f,0f,.145f)
                if(other!=part)return surface(other)+lateral(0f,0f,.059f)
            }
            return if(partner!=null && partner.part!=part)struckAt else struckAt+lateral(.068f*s*size,0f,0f)
        }
        if(punch==Punch.DOUBLE){
            for(s in -1..1 step 2){
                val point=pairedPoint(s) ?: continue
                val deflect=partner?.guardAtContact==true && s!=side
                particles.emit(point,jet(if(s==side)motion else partner?.motionType ?: punch,s),if(deflect)Burst.DEFLECT else burst,
                    if(deflect)Tint.AQUA else tint)
            }
        }else{
            val direction=jet(motion,side)
            particles.emit(struckAt,direction,burst,tint)
            if((burst==Burst.POWER || burst==Burst.CRITICAL) && (motion==Punch.HOOK || motion==Punch.UPPER)){
                particles.emit(struckAt,direction,Burst.SWEEP,tint)
            }
        }
        val p=(when{
            f?.phase==Phase.IMPACT->.8f+.2f*finishGain(f)
            power==3->1f
            power==2->.82f
            punch==Punch.RAPID->.42f
            else->.51f
        })*
            (if(wasBlocked).23f else if(f?.armored==true).51f else 1f)
        rig.impact(part.name,p,side,f?.hitCritical==true || power>=2,motion,punch==Punch.CHARGE)
        inertia.push(part,side,motion,p)
        volume=p
        trail=0f
    }
    fun preview(part:Part,strong:Boolean){
        selectPreview(g.album)
        demoHits=0
        albumSide=-albumSide
        albumTime=0f
        albumSpark=true
        albumPart=part
        albumPower=if(strong)1f else .49f
        rig.impact(part.name,albumPower,albumSide)
        demoBody.push(part,albumSide,if(part==Part.BELLY)Punch.CROSS else Punch.HOOK,albumPower)
        g.audio.play(if(strong)"boom" else "hit")
    }
    fun previewCombo(){preview(Part.LEFT,false);demoHits=3}
    private val shadowColors=SoulGlove.entries.map{it.modelColor}.distinct()
    fun center(){
        eye=m.head;angle=m.look.angle();facing=yaw(angle)
        anchor=eye.flat();rebaseFighter();turnTime=0f;recenterTime=0f
    }
    // Compose may draw the destination before its stage has finished loading.
    // Retire both the old attachment and its 3D key beds in the input frame.
    fun leaveLobby(){
        panels.values.forEach { it.show(false) }
        props["keybed"]?.values?.forEach { it.node.show(false); it.frame=-1L }
    }
    fun reset(){
        hitDigits.reset()
        regalia.reset()
        rika.reset()
        equipment.reset()
        styleArt.reset()
        surgeArt.reset()
        powerGlow.reset(g.time)
        rig.awake=0f;rig.legs=MirrorLegs.rest;rig.expression=null
        particles.tick(0f,hide=true)
        chargedSide=0;swingSpark=-1;gainSeen=0;breakSeen=0
        blockSeen=0;hurtSeen=0;resumeFlight=false;resumeFinisher=false;finalShot=null
        lastArmor=0;debris=3f;launch=null;lastImpact=null;wasBlocked=false
        hit=15f;hitId=0;cueId=0;clash=15f;sawBarrage=false;inertia.reset()
        rebaseFighter()
        lastAir=0f;ropeTime=0f;trail=9f
        response=Cue.NONE;responseAge=9f;incoming=Guard.NONE;parried=Guard.NONE
        poseFrame=-1L;shieldAge=10f;returningAt.fill(-1f)
        readBeat=-1;readFraction=1f
        moodSerial=-1;emberIndex=-1
        hintedPunch=null;hintHand=0;handHint=0
        shiftPulse=-1f;nextFieldSpark=0f;breachSeen=false;landingAge=1f
        trialPulse=-1L;dashFrames.fill(-2L)
    }
    fun attach(id:String,e:Entity){
        panels[id]=e;e.place(V(0f,1.45f,-1.5f))
        Log.i("NaiPanel","attached $id, active=${e.selfEnabled}")
    }
    fun dispose(){
        runCatching{world.destroy()}
        battlePointer.close()
        powerGlow.close()
        particles.close()
        panels.values.forEach{runCatching{it.destroy()}}
        templates.values.forEach{runCatching{it.destroy()}}
    }
    suspend fun prepare(){
        world.addChild(rig.root)
        battlePointer.prepare(world)
        particles.prepare(world)
        hitDigits.prepare()
        powerGlow.prepare(world)
        val objects=listOf("ropes","corner","floor","shadow","crowd0","crowd1","aqua","gold","red",
            "laurel","medal","cup","pawrig","traceaqua","tracepearl",
            "pearl","violet","diamond","link","gap","walk","arc","boss","flare","chip","shield","arrowgold","arrowaqua",
            "raygold","raypearl","rayaqua","rayred","paw","tile","rain",
            "read_hit","read_duck","read_lean","read_ready","read_hand",
            "read_hit_outer","read_evade_outer",
            "rush_gold","rush_red","rush_white","rush_orbit","rush_lock","rush_lift","rush_beat",
            "rush_slice_red","rush_slice_gold","rush_slice_flash",
            "guide_window","guide_weak","guide_pair","guide_core","guide_shell","guide_ward",
            "guide_arrow","guide_spark","guide_sweep",
            "mood_heat","mood_vein","mood_drop","mood_breath",
            "scan_edge_hover","scan_post_hover","scan_grip_hover",
            "scan_edge_held","scan_post_held","scan_grip_held",
            "point","hint","little","sign","veil","gemred","gemaqua","gempearl","keybed")+
            shadowColors.flatMap{listOf("glove"+it+"-1","glove"+it+"1")}
        coroutineScope {
            launch { rig.prepare(1..1) }
            for(batch in objects.chunked(4))coroutineScope{
                batch.forEach{name->launch{templates[name]=Entity.loadSuspend("asset://arena/$name.glb")}}
            }
        }
        g.loading=false
        g.home()
    }
    suspend fun prepareRoster(){
        reference=Entity.loadSuspend("asset://frog/stand.glb").also{
            it.enabled=false
            world.addChild(it)
        }
        rig.prepare(2..12)
    }
    private var stagedMerchant:TrailMatch?=null
    suspend fun loadStageIfNeeded(){
        // Skip the loader only for the exact ticket that finished staging
        // during this rage. A recovery, a new store or a scan takes the full path.
        val landing=g.fight
        if(g.page==Page.PLAY && landing?.masterEntering==true &&
            stagedMerchant!=null && stagedMerchant===landing.trail)return
        stagedMerchant=null
        // display() hides the existing layers during a pause. Keep the
        // meshes and material handles so resume does not reload the bout.
        if(g.fight!=null && (g.page==Page.PAUSE || g.continueFight &&
            (g.page==Page.READY || g.page==Page.SCAN)))return
        if(!glassPrepared && (g.page==Page.MIRROR || g.page==Page.ENDING)){
            lookingGlass.prepare()
            glassPrepared=true
        }
        if(g.page==Page.TRAIL || g.trailMatch?.master==true)trailScene.prepare(templates)
        // Warm the merchant while furnishing his store. The actual challenge
        // reuses these templates, fitted armour, hall and finisher layers.
        val shop=if(g.page==Page.TRAIL && g.scanned)g.trail.shopPreview() else null
        if(shop!=null){
            val bout=Campaign[shop.node.level]
            rig.suit(bout)
            equipment.prepare(shop,bout.armor>0)
            styleArt.prepareForm(bout.form,templates)
        }
        val duet=g.page==Page.PLAY && g.fight?.bossLogic?.kind==TrailBoss.ECHO
        g.audio.prepareSurge(g.fight?.bossLogic?.kind?.takeIf{g.page==Page.PLAY})
        if(g.page==Page.PLAY)g.fight?.let{
            rig.suit(it.bout,it.bossLogic?.kind)
            if(duet){
                rika.prepare()
            }
        }
        if(g.page==Page.PLAY || g.page==Page.READY){
            val current=if(g.page==Page.PLAY)g.fight else null
            equipment.prepare(if(g.page==Page.READY)g.trailMatch else current?.trail,
                (current?.bout?.armor ?: 0)>0)
            if(current!=null)styleArt.prepare(current,templates)
        }
        val id=when(g.page){Page.WAKE,Page.ENDING->22;Page.READY,Page.INFO->g.level;Page.PLAY->g.fight?.level;else->shop?.node?.level}
        scenery.preload(g.activeStyle.takeIf{g.wantsHall},id?.takeIf{g.book.immersive},
            (g.page==Page.PLAY || shop!=null) && g.book.immersive)
        if(scenery.streetSelected && !streetRailsAttempted){
            try{
                // Keep the ordinary ring intact until the entire skin is ready.
                for(name in listOf("cityrope","citylink","citygap","citypost")){
                    if(name !in templates)templates[name]=Entity.loadSuspend("asset://arena/$name.glb")
                }
                streetRailsReady=true
            }catch(e:CancellationException){
                throw e
            }catch(e:Exception){
                Log.w("NaiQuanStage","Street rail unavailable, keeping the base ring",e)
            }
            streetRailsAttempted=true
        }
        if(g.masterAngry && shop===g.trailMatch)stagedMerchant=shop
    }
    private fun prop(name:String,key:String=name):Entity{
        val entry=props.getOrPut(name){HashMap()}.getOrPut(key){
            val node=requireNotNull(templates.getValue(name).clone(Entity.CloneOptions(true,true)))
            val parent=if(key.startsWith("reflectionpawrig") || key=="mirrorFoot")lookingGlass.contents else world
            parent.addChild(node)
            Instance(node)
        }
        if(entry.frame!=propFrame) {
            if(entry.frame!=propFrame-1L || name=="pawrig")entry.node.show(true)
            entry.frame=propFrame
            shownProps.add(entry)
        }
        return entry.node
    }
    private fun relative(x:Float,y:Float,z:Float)=facing.rotateVector(V(x,y,z))
    private fun lateral(x:Float,y:Float,z:Float)=chestRot.rotateVector(V(x,y,z))
    private fun keyBed(id:String,index:Int,at:V,orientation:Quat,w:Float,h:Float,d:Float){
        val e=prop("keybed","key-$id-$index")
        e.place(at,orientation)
        e.resize(w,h,d)
    }
    private fun screen(id:String,enabled:Boolean,x:Float,y:Float,z:Float,width:Float,turn:Float=0f,center:V=eye,rotation:Quat=facing){
        val panel=panels[id]?:return
        panel.show(enabled)
        val w=widths[id]?:width
        val position=center+rotation.rotateVector(V(x,y,z))
        val orientation=rotation*yaw(turn)*pitch(atan2(y,sqrt(x*x+z*z)))
        val scale=(width/w.coerceAtLeast(.05f)).coerceIn(.18f,8f)
        if(enabled)panel.place(position,orientation,scale)
        val retiring=g.fadingMenu && (id=="left" || id=="right")
        keys.position(id,enabled&&!retiring,position,orientation,w*scale,::keyBed)
    }
    private val battleLayout=BattleLayout()
    private fun sideVitals(f:Fight?){
        val show=f!=null && f.phase.hasSideVitals && m.headValid
        if(show)battleLayout.update(m.look.angle(),asin(m.look.y.coerceIn(-1f,1f)),
            (chest-m.head).flat().length(),g.time)
        else battleLayout.reset()
        val view=yaw(battleLayout.yaw)*pitch(battleLayout.pitch)
        val range=battleLayout.radius
        fun placeSide(id:String,side:Int){
            // These panels never capture an aiming ray or a physical punch.
            keys.position(id,false,chest,chestRot,0f,::keyBed)
            val node=panels[id]?:return
            val physical=widths[id]
            val ready=show && physical!=null && physical>.01f
            node.show(ready)
            if(!ready)return
            val direction=view*yaw(-side*BattleLayout.OFFSET)
            node.place(m.head+direction.rotateVector(V(0f,0f,-range)),direction,
                (range*BattleLayout.WIDTH/physical).coerceIn(.18f,8f))
        }
        placeSide("left",-1)
        placeSide("right",1)
    }
    private fun controllerBeam(side:Int,start:V,end:V,over:Boolean,pressed:Boolean){
        val axis=end-start
        val len=axis.length()
        if(len<.035f || !len.isFinite())return
        val d=axis/len
        val q=yaw(atan2(d.x,d.z))*pitch(-asin(d.y.coerceIn(-1f,1f)))
        val beam=prop(when{over && pressed->"raygold";over->"rayaqua";else->"raypearl"},"padRay$side")
        beam.place((start+end)*.5f,q)
        val width=if(over).060f else .034f
        beam.resize(width,width,len)
        prop(if(over)"gemaqua" else "gempearl","padDot$side").place(end,q,
            if(over && pressed).36f else if(over).27f else .15f)
    }

    fun layout(dt:Float=0f){
        keys.begin()
        val p=g.page
        val playing=p==Page.PLAY
        val pair=p==Page.HOME || p==Page.MIRROR || p==Page.ALBUM || g.fadingMenu
        val hidden=g.loading || g.error.isNotEmpty()
        if(hidden)props["keybed"]?.values?.forEach{it.node.show(false);it.frame=-1L}
        val live=playing||p==Page.ENDING||p==Page.WAKE
        // Airborne actors tilt toward the user. Keep all touch targets level,
        // with the status strip below the lowest red circle.
        val yawPlayer=if(playing)groundRot else facing
        val focus=if(playing)V(m.head.x,eye.y,m.head.z)else eye
        // Size and distance change together. Anchor to the room on entry, never
        // chase the hand as it tries to press a button.
        // Move the panels beyond the controller grips, preserving their
        // angular size. A mixed hand/controller setup still allows touch.
        val reach=if(m.controllers && (m.leftController || m.left==null) &&
            (m.rightController || m.right==null))1.06f else (m.reach*.92f+.018f).coerceIn(.39f,.69f)
        val spread=when{
            inMirror->.679f
            g.fadingMenu->.525f+.16f*(g.age/1.15f).pow(2)
            else->.525f
        }
        val back=if(inMirror)-.681f else -.832f
        val sideWidth=if(inMirror).32f else .355f
        val turn=if(inMirror).782f else .563f
        val recording=p==Page.MIRROR && g.studio.isRecording
        if(playing && !hidden)sideVitals(g.fight)
        else{
            battleLayout.reset()
            if(g.showTrailGear){
                // Keep the main map at full size. Allow 3° of air on either
                // side of the rack, which sits 24° right of the player.
                val angle=when{
                    !trailScene.active -> .67f
                    reach>1f -> 1.24f
                    else -> 1.055f
                }
                screen("left",true,-sin(angle)*.95f*reach,-.124f*reach,
                    -cos(angle)*.95f*reach,.353f*reach,angle)
            }else screen("left",pair&&!hidden&&!recording,-spread*reach,-.145f*reach,back*reach,sideWidth*reach,turn)
            if(p!=Page.TRAIL)screen("right",pair&&!hidden,spread*reach,-.145f*reach,back*reach,sideWidth*reach,-turn)
            else keys.position("right",false,eye,facing,0f,::keyBed)
        }
        val battle=g.fight
        val cast=battle?.surge
        if(playing && !hidden && battle!=null && cast!=null){
            // The active ribbon shares the normal fight controls. Its anchor
            // follows the view during high-altitude casts, not the boss.
            val view=yaw(battleLayout.yaw)*pitch(battleLayout.pitch)
            val d=SurgeGuideLayout.DEPTH
            val guide=cast.activePrompt!=null
            val rise=if(guide)SurgeGuideLayout.RISE else -.31f
            screen("center",!cast.clearCenter,0f,rise*d,-d,SurgeGuideLayout.WIDTH*d,center=m.head,rotation=view)
            if(guide && canGuide(battle))markers.cast(cast,m.head,view,battle.perfectWindow,animTime)
        }else if(playing && !hidden && g.fight?.phase==Phase.INTRO){
            screen("center",false,0f,0f,-1f,.65f)
        }else if(playing && !hidden && g.fight?.let{
                it.usesCoachPanel || it.phase==Phase.FIGHT || it.phase==Phase.FINISH ||
                    it.phase==Phase.BARRAGE || skyAmount>0f}==true){
            // A Compose zIndex cannot bring a spatial panel through the
            // fighter. Keep its plane in front and its lower edge above the
            // head marker, including in a narrow ring.
            val nominal=if(g.fight?.usesCoachPanel==true)CoachPanel.depth(m.reach) else .78f
            val ground=min(nominal,max(.39f,.70f*(chest-m.head).flat().length()))
            val high=max(ground*ribbonSlope,CoachPanel.rise(ground,m.reach,standingEyes-m.head.y))
            // Blend to the original lower sky ribbon as the last rings rise.
            val depth=ground+(.888f-ground)*skyAmount
            val rise=high+(.888f*.2597f-high)*skyAmount
            val width=CoachPanel.width(ground,high)
            screen("center",true,0f,rise,-depth,width+(.888f*.6567f-width)*skyAmount,center=m.head,rotation=yawPlayer)
        }else if(p==Page.MIRROR && g.studio.hasDraft && !hidden){
            screen("center",true,0f,-.07f*reach,-.985f*reach,.578f*reach)
        }else if(inMirror && !hidden){
            // A slim status ribbon above the two eye bumps, never on the frog's face.
            val k=(m.height/1.55f).coerceIn(.68f,1.25f)
            screen("center",true,0f,.747f*k,-1.116f*k,(if(p==Page.ENDING).925f else .596f)*k)
        }else if(!hidden && (p==Page.WAKE || p==Page.ENDING && g.stage==0)){
            screen("center",true,0f,1.48f*finaleReach.ribbonSlope,-1.48f,if(pair).72f else 1.26f)
        }else if(!hidden && p==Page.TRAIL && g.guide==null &&
            g.trail.counterVisible(g.menuVoice.trailPanel,g.masterAngry)){
            // The physical stall occupies the centre. Never expose the old
            // left-hand shopping plane, even while the menu is being remade.
            screen("center",trailScene.heldIndex<0,0f,CounterLayout.RISE*reach,
                -CounterLayout.DEPTH*reach,CounterLayout.WIDTH*reach)
        }else if(!hidden && trailScene.active){
            if(reach>1f)screen("center",true,-.563f*reach,-.09f*reach,-.741f*reach,.735f*reach,.65f)
            else screen("center",true,-.405f*reach,-.09f*reach,-.837f*reach,.748f*reach,.45f)
        }else if(hidden || live || pair && p!=Page.HOME){
            val rise=when{hidden->0f;playing->.348f;else->.303f}
            screen("center",true,0f,rise,if(playing)-1.34f else -1.48f,when{hidden->.85f;playing->.88f;pair->.72f;else->1.26f},center=focus,rotation=yawPlayer)
        }else{
            // Leave the front strands below the scan panel's input plane.
            val rise=when{pair->.216f;p==Page.SCAN->.19f;p==Page.CALIBRATE||m.trialActive->.15f;else->-.145f}
            screen("center",true,0f,rise*reach,-.93f*reach,(if(pair).50f else .865f)*reach)
        }
        if(!checkedPanel && g.time>1.4f && !g.loading) {
            checkedPanel=true
            Log.i("NaiPanel","attachments=${panels.size} widths=$widths")
        }
        val edge=if(g.fight?.canSkip==true||g.practice?.canSkip==true||g.book.awoken).49f else .345f
        val at=V(.57f,-.397f,-.71f)*reach
        screen("foot",live&&!hidden,at.x,at.y,at.z,edge*reach,-.676f,center=focus,rotation=yawPlayer)
        if(dt>0f)trailScene.draw(dt,eye,facing,rig)
        if(p==Page.TRAIL){
            // A price label is display-only. It never acquires a controller ray.
            val panel=panels["right"]
            val physical=widths["right"] ?: 0f
            val anchor=trailScene.tagAnchor
            val visible=trailScene.active && !g.masterAngry && !keys.systemOverlay &&
                trailScene.tag!=null && anchor!=null && physical>.01f
            panel?.show(visible)
            if(panel!=null && visible){
                val point=tagPlacement(m.head,anchor)
                val normal=point.center-m.head
                val rot=yaw(normal.angle())*pitch(atan2(normal.y,normal.flat().length()))
                panel.place(point.center,rot,(point.width/physical).coerceIn(.18f,8f))
            }
        }
        keys.finish(::controllerBeam)
        battlePointer.update(g,keys.systemOverlay)
    }
    internal fun keepRoom(){
        beforeScan=Accepted(plan,fixedOutline,surveyed,measuredFloor,g.floor,g.foundFloor)
    }
    internal fun cancelSurvey():Boolean{
        walk.reset()
        val previous=beforeScan?:return false
        beforeScan=null
        plan=previous.ring;fixedOutline=previous.fixed
        surveyed=previous.planes;measuredFloor=previous.ground
        g.floor=previous.floor;g.foundFloor=previous.measured
        restoreRoom()
        return true
    }
    internal fun beginSurvey(newOrigin:Boolean=false){
        if(newOrigin)beforeScan=null
        walk.reset()
        surveyed=null;measuredFloor=null
    }
    fun survey(final:Boolean=false){
        if(final)walk.end()
        // A restarted provider briefly publishes an empty room. Keep the
        // current survey while it seeds, but never across an origin reset.
        val planes=if(!g.room.hasPermission)emptyList()
            else g.room.planes.takeIf{g.room.running && it.isNotEmpty()}?:surveyed.orEmpty()
        val h=m.head
        val floorHit=roomFloor(planes,h,m.height)
        g.foundFloor=floorHit!=null
        g.floor=floorHit?.point?.y?: (h.y-m.height)
        m.floorY=g.floor
        if(!walk.busy && walk.gaze.pick==null && (anchor-h.flat()).length()>.24f)center()
        val changed=surveyed!==planes || measuredFloor!==floorHit?.plane
        if(changed){
            surveyed=planes
            measuredFloor=floorHit?.plane
            val start=walk.trail.firstOrNull()?:h.base()
            val (spans,items)=roomEdges(planes,measuredFloor,g.floor)
            walk.observeWalls(spans)
            basePlan=boundaryFromEdges(start,measuredFloor,walk.walls,items)
        }
        walk.update(h.base(),m.look.base(),basePlan.borders,g.age,final)
        if(final){
            fixedOutline=walk.lockedShape
            plan=ArenaBoundary.custom(h.base(),walk.edges,basePlan.items)
            g.radius=plan.clearance.coerceIn(.7f,2.75f)
        }
    }
    internal fun restoreRoom(){
        // Provider restarts (for instance a permission dialog) do not normally
        // move the stage. Never ask for another scan on that path.
        val here=m.head.base()
        if(m.headValid && (m.head.y-g.floor !in .38f..2.85f ||
            !RingEdit.contains(plan.borders,here) && plan.borders.none{it.distance(here)<.8f})){
            relocateRoom()
            return
        }
        g.radius=plan.clearance.coerceIn(.7f,2.75f)
        m.roomRadius=g.radius
        m.acceptFloor(g.floor,g.foundFloor)
    }
    internal fun relocateRoom(){
        beginSurvey(newOrigin=true)
        survey(final=true)
        lockRoom()
        m.acceptFloor(g.floor,g.foundFloor)
        m.roomRadius=g.radius
    }
    fun lockRoom(){
        beforeScan=null
        walk.reset()
        scenery.relocated()
        rebaseFighter()
        // Do not reuse a world-space bounce or old cut after the reference
        // origin changes. Only preserve the progress of an ongoing flight.
        resumeFlight=(g.fight?.flight ?: 0f)>0f
        resumeFinisher=g.fight?.phase==Phase.IMPACT
        launch=null;lastAir=0f;lastImpact=null;ropeTime=0f;finalShot=null;shotTime=0f
        shieldAge=10f;debris=3f;responseAge=9f;hit=15f
        shiftPulse=-1f;nextFieldSpark=0f;breachSeen=false;landingAge=1f
        trialPulse=-1L;dashFrames.fill(-2L)
        roomOrigin=plan.origin.v(0f)
        roomFacing=yaw(m.look.angle())
    }
    fun followPlayer(dt:Float){
        val at=m.head.base()
        // Keep verified walls in world coordinates. Refresh only the inferred
        // enclosure as the player walks, never during a committed rope bounce.
        val movingGap=!fixedOutline && plan.needsAnchor(at) &&
            (g.page!=Page.PLAY || lastAir<=0f && ropeTime<=0f && g.fight?.phase!=Phase.IMPACT)
        if(movingGap){
            val ground=measuredFloor?.takeIf{it.supports(at.v(g.floor))}
            plan=roomBoundary(surveyed.orEmpty(),at,ground,g.floor)
            g.radius=plan.clearance.coerceIn(.7f,2.75f)
            m.roomRadius=g.radius
        }
        if(g.page==Page.PLAY){
            // A glance or an actual dodge should never pull the target along.
            // A sustained turn brings it around without rotating the environment.
            val turn=m.look.angle()-angle
            val delta=atan2(sin(turn),cos(turn))
            val free=g.fight?.let{it.guard==Guard.NONE && it.flight<=0f && it.phase==Phase.FIGHT &&
                !it.resuming && !it.paused && it.follow==Follow.NONE && it.counter<=0f}==true
            val threshold=if(turnTime>.28f).12f else .88f
            turnTime=if(free && abs(delta)>threshold)turnTime+dt else 0f
            if(turnTime>.28f){
                angle+=delta.coerceIn(-dt*2.6f,dt*2.6f)
                facing=yaw(angle)
            }
        }
    }
    // The pool still marks each rail as visible every frame. A surveyed edge
    // is immutable, so only a new scan or a flexing rope needs pose writes.
    private class RailPose(var edge:BoundaryEdge,var floor:Float)
    private val rails=java.util.IdentityHashMap<Entity,RailPose>()
    private fun placeRail(e:Entity,edge:BoundaryEdge,baseY:Float,post:Boolean=false,stem:Boolean=false){
        val last=rails[e]
        if(last!=null){
            if(last.edge===edge && last.floor==baseY)return
            last.edge=edge;last.floor=baseY
        }else rails[e]=RailPose(edge,baseY)
        if(stem){
            // Short joins and gaps have no boxing post, but still have a
            // selectable vertex spanning the height of a post during setup.
            e.place(edge.a.v(baseY+.62f),pitch(HALF))
            e.resize(.59f,.59f,1.24f)
        }else if(post)e.place(edge.a.v(baseY),yaw(edge.angle))
        else{
            e.place(edge.center.v(baseY),yaw(edge.angle))
            e.resize(edge.length*.5f,1f,1f)
        }
    }
    private fun rods(edge:BoundaryEdge,i:Int,k:String,baseY:Float){
        placeRail(prop(k,"$k$i"),edge,baseY)
    }
    // Keep the selected rails during a domain or finisher.
    private val streetRails get()=streetRailsReady && scenery.streetSelected && g.immersive

    private fun railSparks(arc:RingBounce,at:V,through:Boolean=false){
        val edge=if(streetRails)plan.borders.getOrNull(arc.rail) else null
        val tint=when(edge?.type){
            LineType.WALL -> Tint.RED
            LineType.OPENING -> Tint.PEARL
            else -> Tint.GOLD
        }
        if(through){
            particles.emit(at,V.UP,Burst.SHATTER,tint)
            particles.emit(at-V.UP*.42f,V.UP,Burst.SHATTER,Tint.PEARL)
        }else if(edge!=null){
            // The frog may be well above the cable during an uppercut.
            // Keep the steel sparks on the actual top strand, along the scan.
            val origin=arc.point.v(g.floor+1.07f)
            val along=edge.tangent.v(0f)
            val lift=V.UP*.39f
            particles.emit(origin,lift+along,Burst.STEEL,tint)
            particles.emit(origin,lift-along,Burst.STEEL,tint)
        }else particles.emit(at,V.UP,Burst.ROPE,Tint.GOLD)
    }

    /** The same world-space pick that owns the pinch or trigger owns its marker.
     * Keep the handle just in front of the strand along the selected ray,
     * including while the edit is snapped to a measured wall. */
    private fun showScanGrip(){
        val gaze=walk.gaze
        val pick=gaze.pick?:return
        if(!m.headValid || g.loading || g.error.isNotEmpty() || plan.borders!==walk.edges)return
        val edge=walk.edges.getOrNull(pick.index)?:return
        val held=gaze.dragging
        val state=if(held)"held" else "hover"
        if(pick.corner)placeRail(prop("scan_post_$state"),edge,g.floor,post=true)
        else placeRail(prop("scan_edge_$state"),edge,g.floor)
        val delta=pick.point.v(pick.height)-m.head
        val distance=delta.length()
        if(distance<.19f)return
        val view=yaw(delta.angle())*pitch(atan2(delta.y,delta.flat().length()))
        val inset=min(distance*.23f,if(pick.corner).165f else .065f)
        val at=m.head+delta*(1f-inset/distance)
        val radius=((distance-inset)*.038f).coerceIn(.031f,.10f)
        val pulse=if(held).84f else 1f+.045f*sin(g.time*5.6f)
        prop("scan_grip_$state").place(at,view,radius*pulse)
    }

    private fun ropes(){
        val street=streetRails
        for((i,rail) in plan.borders.withIndex()){
            val name=when(rail.type){
                LineType.WALL -> if(street)"cityrope" else "ropes"
                LineType.OPENING -> if(street)"citylink" else "link"
                else -> if(street)"citygap" else "gap"
            }
            if(g.page==Page.PLAY && brokenRail(rail,i,name))continue
            val fresh=lastImpact
            if(g.page!=Page.SCAN && fresh?.rail==i && ropeTime>0f){
                val bounce=sin(ropeTime*35f)*exp(-6f*ropeTime)
                val mid=fresh.point+(fresh.point-fresh.contact).unit()*(.14f*bounce)
                val a=BoundaryEdge(rail.a,mid,rail.type);val b=BoundaryEdge(mid,rail.b,rail.type)
                if(a.length>.01f)rods(a,i,name,g.floor)
                if(b.length>.01f)rods(b,-1,name,g.floor)
            }else rods(rail,i,name,g.floor)
            if(rail.type!=LineType.GAP && rail.length>.40f)
                placeRail(prop(if(street)"citypost" else "corner","c$i"),rail,g.floor,true)
            else if(g.page==Page.SCAN)
                placeRail(prop("raygold","scanStem$i"),rail,g.floor,stem=true)
        }
        // The only perimeter in the scan is the actual ring.
        if(g.page==Page.SCAN){
            for((i,e) in plan.borders.withIndex())rods(e,i,"walk",g.floor+.022f)
            showScanGrip()
        }
        // The centre locator belongs to room setup, not to the fight floor.
        if(g.page==Page.SCAN || g.page==Page.CALIBRATE)
            prop("floor").place(plan.origin.v(g.floor+.012f),if(g.scanned)roomFacing else facing,min(.33f,g.radius*.24f))
    }
    fun touch(rad:Float,tip:Boolean=false):Boolean {
        if(g.page==Page.TRAIL)return false
        if(g.page==Page.ENDING && g.stage==0 && tip){
            val pin=fingerEnd?:return false
            val fingertip=m.trackedTip(rig.pointLeft)?:return false
            if((fingertip-mark).length()>rad || (fingertip-pin).length()>.044f)return false
            fingerContact=fingertip
            return true
        }
        val l=if(m.leftOnKey)null else if(tip)m.trackedTip(true) else m.leftTip?:m.left
        val r=if(m.rightOnKey)null else if(tip)m.trackedTip(false) else m.rightTip?:m.right
        return (l!=null&&(l-mark).length()<rad)||(r!=null&&(r-mark).length()<rad)
    }
    /** A fist that leaves the seal, changes hands or opens loses its dwell. */
    fun fistTouch():Boolean{
        val l=m.trackedFist(true)?.takeIf{(it-mark).length()<.126f}
        val r=m.trackedFist(false)?.takeIf{(it-mark).length()<.126f}
        val p=when(fistSide){-1->l;1->r;else->l?:r}
        if(p==null || !m.trackedHands){fistSide=0;fistContact=null;return false}
        fistSide=if(p===l)-1 else 1
        fistContact=p
        return true
    }
    private fun index(key:String,base:V,tip:V,ghost:Boolean=false){
        val axis=tip-base
        val len=axis.length().coerceAtLeast(.001f)
        val dir=axis/len
        val q=yaw(atan2(dir.x,dir.z))*pitch(-asin(dir.y.coerceIn(-1f,1f)))
        val hand=prop(if(ghost)"hint" else "point",key)
        hand.place(base,q)
        val k=(len/.186f).coerceIn(.62f,1.14f)
        hand.resize(k,k,len/.186f)
    }
    private fun ripple(at:V,elapsed:Float){
        for(i in 0..2){
            val t=(elapsed-.123f*i)/.58f
            if(t in 0f..1f){
                val ring=prop(if(i==1)"pearl" else "gold","ripple$i")
                val w=.042f+.789f*t
                ring.place(at+relative(0f,0f,-.123f*t),facing*bank(t*1.26f))
                ring.resize(w,w,.38f*(1f-t)+.01f)
            }
        }
    }
    private fun ending(t:Float,rig:FrogRig){
        if(g.stage==0){
            fistContact=null;fistSide=0;fingerContact=null
            if(t<2.7f){fingerEnd=null;return}
            val l=m.trackedTip(true,false)
            val r=m.trackedTip(false,false)
            val chooseLeft=l!=null && (r==null || (l-mark).length()< (r-mark).length())
            val oldSide=if(rig.pointLeft)l else r
            if(oldSide==null || (oldSide-mark).length()>.24f)rig.pointLeft=chooseLeft
            val tip=if(rig.pointLeft)l else r
            val side=if(rig.pointLeft)-1f else 1f
            val hand=mark+relative(side*.127f,-.12f,-.191f)
            val goal=tip?.takeIf{(it-mark).length()<.18f}?:mark
            val lift=((t-2.7f)/.25f).coerceIn(0f,1f)
            fingerEnd=hand+(goal-hand)*(lift*lift*(3f-2f*lift))
            rig.pointAt=fingerEnd
            if(t>4.5f){
                val u=(g.time%1.62f)/1.62f
                val at=mark+relative(0f,-.027f,.28f*finaleReach.contact)*(1f-u)
                index("offer",at+relative(side*.07f,-.089f,.122f),at,true)
            }
        }else{
            when(g.stage){
                1->ripple(fingerContact?:mark,t)
                2->prop("sign","farewell").place(mark,facing,.85f+.053f*sin(g.time*5.1f))
                3->ripple(fistContact?:mark,t)
            }
            if(g.stage>=2 && fistContact!=null){
                // The contact ring stays within arm's reach. Its image must
                // stay as far behind the glass as the real fist is in front.
                val local=yaw(-angle).rotateVector(checkNotNull(fistContact)-eye)
                rig.fistAt=eye+relative(local.x,local.y,-2f*MirrorKinematics.PLANE*size-local.z)
                rig.pointLeft=fistSide<0
            }
        }
    }
    private fun bodySpot(zone:Part,front:Float=0f):V{
        val form=when(g.page){Page.PLAY->g.fight?.foe?:1;Page.ALBUM->g.album;else->1}
        return chest+lateral(zone.xFor(form),zone.yFor(form),zone.zFor(form)+front)*size
    }
    private fun lobbyResponse(act:String,length:Float,voice:String?=null){
        reaction=act
        responseDuration=length
        touchLock=length
        nextIdle=g.age+length+6f+Random.nextFloat()*6f
        if(voice!=null)g.audio.lobby(voice)
    }
    private fun lobby(){
        if(lastHome!=g.revision){
            lastHome=g.revision
            touchLock=0f;nextIdle=g.age+5f+Random.nextFloat()*4f
            celebration=0f
        }
        val input=m.lobbyGesture(surface(Part.HEAD),surface(Part.BELLY),size)
        if(input!=null && (touchLock<=0f || reaction=="sit" || reaction=="dare")){
            when(input){
                LobbyGesture.WAVE->lobbyResponse(if(Random.nextInt(4)==0)"laugh" else "wave",1.55f,"wave")
                LobbyGesture.HEAD->{
                    lobbyResponse("pet",1.46f,"head")
                    g.audio.play("chime",.42f)
                }
                LobbyGesture.POKE->{
                    rig.impact("BELLY",.52f,1,false)
                    lobbyResponse("poke",1.04f,"belly")
                    g.audio.play("boing",.6f,1.2f)
                }
                LobbyGesture.PAT->{
                    rig.impact("BELLY",.27f,-1,false)
                    lobbyResponse("pat",1.21f,"pat")
                    g.audio.play("boing",.35f,.86f)
                }
                LobbyGesture.HEART->{
                    lobbyResponse("heart",2.25f,"heart")
                    if(g.book.heartUnlocked){
                        celebration=g.time+2.15f
                        particles.emit(surface(Part.CHEST),V.UP,Burst.CRITICAL,Tint.GOLD)
                        if(!g.book.lobbyEgg){g.book.lobbyEgg=true;g.book.save()}
                    }
                }
            }
        }else if(touchLock<=0f && g.age>=nextIdle){
            when(Random.nextInt(5)){
                0->lobbyResponse("laugh",1.68f,"belly")
                1->lobbyResponse("dare",2.1f,"tease")
                2->lobbyResponse("wave",1.84f)
                else->lobbyResponse("sit",3.5f)
            }
        }
    }
    /** Rewards live in the lobby only. Keep their hit boxes out of combat. */
    private fun honours(){
        val book=g.book
        if(book.medalUnlocked && book.adornment==1){
            prop("medal").place(surface(Part.CHEST)+relative(0f,-.018f,.037f)*size,facing,size)
        }
        if(book.crownUnlocked && book.adornment==2){
            val spot=surface(Part.HEAD)+relative(0f,.224f+.009f*sin(g.time*2f),-.247f)*size
            prop("laurel").place(spot,facing*bank(.044f*sin(g.time*1.6f)),size)
        }
        if(book.stars>=Campaign.totalStars && book.displayCup){
            val spot=chest+relative(.49f,-.392f+.014f*sin(g.time*1.91f),.084f)*size
            prop("cup").place(spot,facing*yaw(-.39f+.19f*sin(g.time*1.3f)),size)
            prop("gold","cupBase").place(spot,facing*pitch(HALF),.117f*size)
        }
        if(celebration<=g.time)return
        val t=1f-(celebration-g.time)/2.15f
        val spread=(sin(t*3.14159f)*2.2f).coerceIn(.01f,1f)
        val origin=chest+relative(0f,.32f,.54f)*size
        for(i in 0..17){
            val a=i*.34906585f
            val d=sin(a)
            val x=.27f*d*d*d
            val y=.018f*(13f*cos(a)-5f*cos(2f*a)-2f*cos(3f*a)-cos(4f*a))
            val spot=origin+relative(x*spread,y*spread+.17f*t,.03f*sin(a+t*8f))*size
            prop("diamond","heartStar$i").place(spot,facing*bank(a+t*5f),.028f*spread*size)
        }
    }
    private val reflectedHands=arrayOf(MirrorPaw(true),MirrorPaw(false))
    private fun house(){
        val rig=if(inMirror)lookingGlass.avatar else this.rig
        rig.coverage=null;rig.feint=0f;rig.brace=0f;rig.pressure=0f;rig.stride=0f
        rig.pointAt=null;rig.fistAt=null
        rig.equip(-1,0,0)

        val p=g.page;val t=g.age
        val album=p==Page.ALBUM
        // Only an explicit 奶龙模式 selection may use form 7. The mirror, finale
        // and invitation all feature the same green-eyed frog as the lobby.
        val form=if(album)g.album else 1
        val meeting=p==Page.WAKE || p==Page.ENDING && g.stage==0
        rig.awake=when{
            p==Page.WAKE->((t-4.23f)/1.36f).coerceIn(0f,1f)
            p==Page.ENDING && g.stage==0->((t-1.15f)/.84f).coerceIn(0f,1f)
            else->0f
        }
        val pose=when{
            g.mirror -> "mirror"
            p==Page.WAKE->when{
                g.secretAccepted->"challenge"
                t<5.6f->"sit"
                t<7.6f->"laugh" // Uncover the belly before the ring becomes touchable.
                else->"invite"
            }
            p==Page.ENDING->if(t<2f)"sit" else if(t<2.7f)"laugh" else "point"
            album&&albumTime<.4f -> "hit"
            album&&albumTime<1.35f -> "idle"
            album -> "idle"
            touchLock>0f&&lastHome==g.revision->reaction
            else->"idle"
        }
        size=(m.height/1.55f).coerceIn(.68f,1.25f)*if(p==Page.HOME||album).80f else 1f
        if(meeting){
            finaleReach.update(p==Page.WAKE,t,m.reach,size)
            size=finaleReach.scale
        }
        val dist=when{meeting->finaleReach.depth;g.mirror->2f*MirrorKinematics.PLANE*size;album->1.47f
            p==Page.HOME->m.reach+.288f*size;else->1.17f}
        chest=eye+relative(0f,if(meeting)finaleReach.chestY else -.40f*size,-dist)
        chestRot=if(album)facing*yaw(albumAngle) else facing
        var center=chest-V.UP*((if(form==4).689f else FinaleReach.CHEST)*size)
        val goal=if(p==Page.ENDING&&g.stage>=2)V(.095f,-.206f,-m.reach*.733f)
            else V(0f,-.31f*size,-m.reach*.765f)
        mark=when{
            meeting->eye+relative(0f,0f,-finaleReach.contact)
            p==Page.HOME->bodySpot(Part.BELLY,.045f)
            else->eye+facing.rotateVector(goal)
        }
        if(p==Page.ENDING)ending(t,rig)
        if(p==Page.ENDING && g.stage==0 && t>=3f){
            prop("gold","invite").place(mark,facing,.084f+.008f*sin(g.time*6))
        }
        val prog=when{p==Page.WAKE->((t-8f)/7f).coerceIn(0f,1f);album&&albumTime<.4f->albumTime/.4f
            album->(t%6)/6;p==Page.HOME&&touchLock>0f->1f-touchLock/responseDuration;else->.4f}
        if(inMirror){
            val progress=if(p==Page.ENDING && g.stage==1)(t/.72f).coerceIn(.001f,1f) else 1f
            lookingGlass.show(eye,facing,size,1f-(1f-progress).pow(3))
            val mirror=MirrorKinematics(m,angle,eye)
            center+=facing.rotateVector(V(mirror.lean,mirror.squat,mirror.depth)*mirror.size)
            rig.mirrorLeft=m.left?.let(mirror::hand)
            rig.mirrorRight=m.right?.let(mirror::hand)
            rig.mirrorLeftClosed=m.leftClosed;rig.mirrorRightClosed=m.rightClosed
            rig.mirrorLeftPaw=if(!m.leftController && (rig.fistAt==null || !rig.pointLeft))
                reflectedHands[0].reflect(m,angle,size,handProp) else null
            rig.mirrorRightPaw=if(!m.rightController && (rig.fistAt==null || rig.pointLeft))
                reflectedHands[1].reflect(m,angle,size,handProp) else null
            rig.headYaw=mirror.yaw
            rig.headPitch=mirror.pitch
            rig.headRoll=mirror.roll
            rig.mirrorSquat=mirror.squat
            rig.expression=m.expression
            rig.legs=m.mirrorLegs
        }else{
            rig.expression=null;rig.legs=MirrorLegs.rest;rig.headRoll=0f;rig.headYaw=0f;rig.headPitch=0f
        }
        if(album && g.gallery.state.value.source){
            reference?.place(chest-V.UP*(size*1.04f),chestRot,size)
            prop("shadow").place(chest-V.UP*(size*1.04f),facing,size)
            return
        }
        if(album) {
            val movement=lateral(0f,demoBody.rise,-demoBody.depth)*size
            chest+=movement
            rig.root.place(center+movement,chestRot*yaw(demoBody.spin)*pitch(demoBody.tilt),size)
        } else rig.root.place(center,facing,size)
        rig.pose(form,if(album)albumClock else g.time,pose,prog,if(album)albumSide else 1,if(album)albumPower else 1f,
            level=if(album)Campaign.levels.firstOrNull{it.form==form}?.id?:1 else 1,zone=albumPart.name)
        if(p==Page.HOME){lobby();honours()}
        if(p==Page.WAKE && t>=8f && !g.secretAccepted){
            // Use the posed skin for the light and both bare/controller tips.
            rig.surface(Part.BELLY)?.let{mark=it+relative(0f,0f,FinaleReach.RIM)}
            prop("gold","invite").place(mark,facing,.084f+.008f*sin(g.time*6))
            if(m.leftController)m.left?.let{base->m.trackedTip(true,false)?.let{index("inviteL",base,it)}}
            if(m.rightController)m.right?.let{base->m.trackedTip(false,false)?.let{index("inviteR",base,it)}}
        }
        if(p==Page.ENDING && g.stage==0)rig.pointingWrist?.let{base->
            fingerEnd?.let{index("answer",base,it)}
        }
        if(album&&albumTime<.18f){
            val point=surface(albumPart)
            if(albumSpark){
                particles.emit(point+lateral(0f,0f,.05f),lateral(.5f*albumSide,.7f,.2f),
                    if(albumPower>.7f)Burst.POWER else Burst.LIGHT,
                    if(albumPower>.7f)Tint.GOLD else particles.gloveTint)
                albumSpark=false
            }
            val r=.035f+.51f*albumTime
            prop("gold","albumStrike").place(point,facing,r)
        }
        if(inMirror)prop("shadow","mirrorFoot").place(V(center.x,eye.y-MirrorKinematics.EYES*size,center.z),facing,size)
        else if(meeting)prop("shadow").place(V(center.x,g.floor+.012f,center.z),facing,size)
        else prop("shadow").place(center,facing,size)
    }

    // The side cue contracts to a small amber point, even if the glove goes
    // below the headset's field of view. Guard cues always have priority.
    private var readySince=0f
    private fun chargePip(side:Int,charge:Float,ready:Boolean){
        val pip=chest+lateral(side*.467f,-.28f+.27f*charge,.105f)*size
        if(!ready){
            prop("arc","chargePip").place(pip,chestRot*bank(-side*(.83f+2.23f*charge)),
                (.021f+.029f*charge)*size)
            return
        }
        val opening=(1f-(g.time-readySince)/.14f).coerceIn(0f,1f)
        val focus=opening*opening
        prop("gempearl","fullCore").place(pip,chestRot,.52f*size)
        prop("gold","fullEdge").place(pip,chestRot*bank(-side*focus),
            (.022f+.069f*focus)*size)
        if(opening>.01f)prop("arc","chargePip").place(pip,chestRot*bank(-side*opening),
            (.032f+.072f*focus)*size)
    }
    private fun handBit(side:Int)=if(side<0)1 else 2

    private fun canGuide(f:Fight):Boolean{
        val drill=g.practice
        if(!m.headValid || f.paused || f.resuming || f.canSkip ||
            drill!=null && (drill.showing || drill.wait>0f || drill.canSkip))return false
        return when(f.phase){
            // Fight.paused already reflects this particular input: a jab can
            // use one tracked hand and a yellow dodge can use the head alone.
            Phase.FIGHT,Phase.FINISH->true
            // The bell and red rings keep running even with no fists. Actual
            // lock confirmation still requires a tracked sample this frame.
            Phase.BARRAGE->true
            else->false
        }
    }

    /** The chevron points down in mesh space. Keep a small face-on component
     * when the path is straight out or back so the arrow never turns edge-on. */
    private fun direction(rotation:Quat,delta:V):Quat{
        val x=V.dot(delta,rotation.rotateVector(V(1f,0f,0f)))
        val z=V.dot(delta,rotation.rotateVector(V(0f,0f,1f)))
        val planar=sqrt(x*x+delta.y*delta.y)
        val roll=if(planar<.008f)0f else atan2(x,-delta.y)
        return rotation*bank(roll)*pitch(atan2(-z,planar).coerceIn(-1.20f,1.20f))
    }

    /** A small retreating cue uses the detector's actual re-arm lock. The
     * trial and the tracking recovery instead require BOTH gloves back. */
    private fun returnGuide(side:Int,at:V,rotation:Quat,immediate:Boolean){
        val scale=guardScale
        val pocket=m.head+rotation.rotateVector(V(side*.155f,-.205f,-.243f)*scale)
        val pull=pocket-at
        if(pull.length()<.081f*scale)return
        val phase=g.time*1.87f%1f
        val point=at+pull*(.28f+.49f*phase)
        if((point-m.head).length()<.205f)return
        prop("arrowaqua","return$side").place(point, direction(rotation,pull),
            (if(immediate).052f else .039f)*scale)
        if(immediate)prop("aqua","pocket$side").place(pocket,rotation,.047f*scale)
    }

    private fun recovery(f:Fight?,side:Int,at:V,measured:V,live:Boolean,trial:Boolean):Boolean{
        val index=if(side<0)0 else 1
        val trialReset=trial && m.trialReturning
        val followReset=f!=null && f.follow!=Follow.NONE && !f.rushComplete && !f.followReady && f.followLeft>0f
        val restored=f!=null && f.paused && f.follow!=Follow.NONE && m.both &&
            !f.resuming && !f.canSkip
        val immediate=trialReset || live && followReset || restored
        val locked=(live || trial) && (m.returnMask and handBit(side))!=0
        if(!immediate && !locked){
            returningAt[index]=-1f
            return false
        }
        if(returningAt[index]<0f)returningAt[index]=g.time
        val rot=if(trial)facing else chestRot
        val out=V.dot(measured-m.head,rot.rotateVector(V(0f,0f,-1f)))>m.reach*.59f
        if(immediate){
            if(out)returnGuide(side,at,rot,true)
        }else if(g.time-returningAt[index]>.118f && (f==null ||
            f.guard==Guard.NONE && f.canDefend && f.flight<=0f && !f.transforming)){
            returnGuide(side,at,rot,false)
        }
        return true
    }

    private val endingHands = arrayOf(MirrorPaw(true), MirrorPaw(false))
    private val handProp: (String, String) -> Entity = ::prop
    // Inverse of the depth mapping used on Motion's actual skin samples.
    // Lateral aim, fist height and the near guard pocket stay in real metres.
    private fun displayGlove(point:V):V{
        if(gloveOffset<=0f)return point
        val distance=V.dot(point-m.head,gloveAxis)
        val extra=GloveReach.displayDepth(distance,m.reach,gloveOffset)-distance
        return if(extra>0f)point+gloveAxis*extra else point
    }

    private fun gloves(f:Fight?,live:Boolean=false){
        if(m.leftCharge<.999f && m.rightCharge<.999f)chargedSide=0
        // READY may have an immutable expedition ticket before a Fight exists.
        // Keep this entirely separate from the player's unlocked glove colour.
        val readyMatch=if(g.page==Page.READY)g.trailMatch else null
        val sleeve=(f?.trail ?: readyMatch)?.build?.glove
        val wearer=f ?: if(readyMatch!=null && g.continueFight)g.fight else null
        val guardPoints=if(wearer?.overtime==true)0f else
            wearer?.power?.shield ?: readyMatch?.build?.startShield?.toFloat() ?: 0f
        val transformed=g.page==Page.ENDING && (g.stage>0 || g.age>=1.3f)
        val trialActive=g.page==Page.READY && m.trialActive && m.both
        val reading=f?.readRing
        val chargeVisible=live && f!=null && f.surge==null && f.canDefend && !f.rescue &&
            f.flight<=0f && f.phase!=Phase.BARRAGE && !(f.transforming && f.level==21) &&
            (f.follow==Follow.NONE || f.follow==Follow.TARGET && f.followReady) &&
            reading==null && !(f.level==0 && !f.training && f.lesson!=1 && f.lesson!=6)
        val prompt=if(live)f?.surge?.activePrompt else null
        val defending=live && f!=null && (f.guard!=Guard.NONE || prompt!=null && prompt.guard!=Guard.NONE)
        for(side in -1..1 step 2){
            val palm=if(side<0)m.left else m.right
            if(palm==null){
                returningAt[if(side<0)0 else 1]=-1f
                continue
            }
            val pointer=m.trackedTip(side<0,false) ?: (if(side<0)m.leftPointer else m.rightPointer)
            if(transformed){
                val hand=endingHands[if(side<0)0 else 1]
                val controller=if(side<0)m.leftController else m.rightController
                if(controller || hand.draw(m,palm,handProp)==MirrorPaw.State.PARTIAL){
                    val closed=if(side<0)m.leftClosed else m.rightClosed
                    if(controller && pointer!=null)index("user$side",palm,pointer)
                    else if(closed)prop("little","little$side").place(palm,facing*yaw(3.14159f),.83f)
                    else if(pointer!=null)index("user$side",palm,pointer)
                    else prop("paw","paw$side").place(palm,facing,.91f)
                }
                continue
            }
            if(pointer!=null && (if(side<0)m.leftOnKey else m.rightOnKey)){
                index("user$side",palm,pointer)
                continue
            }
            val validGrip=f!=null && !f.paused && !f.resuming && (live || f.phase==Phase.IMPACT) &&
                m.reliableGrip(side<0)
            val charge=if(!validGrip || !chargeVisible || m.chargeOwner!=side)0f
                else if(side<0)m.leftCharge else m.rightCharge
            val lit=prompt?.shieldAt(side)==true || reading==null && live && f!=null && f.canDefend && !f.dodgeLesson && (f.guard==Guard.BOTH || f.guard==Guard.FRONT ||
                f.guard==(if(side<0)Guard.LEFT else Guard.RIGHT))
            val color=g.wornSoulGlove.modelColor
            val kind="glove$color$side"
            val dash=if(reading==null && live && f!=null&&f.dashHand==side && f.dashTime>0f)(f.dashTime/.25f).coerceIn(0f,1f) else 0f
            // The strike flash stays on the target. The physical glove follows the
            // player's hand immediately on the way back, including during hit-stop.
            val measured=if(f!=null || m.trialActive)m.glove(side<0)?:palm else palm
            val at=if(f!=null)displayGlove(measured) else measured
            val gloveRot=when{
                readyMatch!=null->facing
                skyAmount>0f->groundRot*pitch(.38f*skyAmount)
                else->chestRot
            }
            val axis=gloveRot*yaw(side*.09f)*pitch(.27f)
            val returning=recovery(f,side,at,measured,live,trialActive)
            if(live && f!=null && f.stun>0f){
                // Advance only on a counted change of height. Glancing back
                // after a missed exchange should still show the missing move.
                val up=side==f.nextShakeHigh
                val sign=if(up)1f else -1f
                val offset=.11f+.026f*(.5f+.5f*sin(g.time*9f))
                val pos=at+lateral(side*.043f,sign*offset,-.082f)
                if((pos-m.head).length()>.22f){
                    prop(if(up)"arrowgold" else "arrowaqua","shake$side").place(
                        pos,direction(chestRot,V.UP*sign),.058f*guardScale)
                }
            }
            if(dash>0f){
                val handIndex=if(side<0)0 else 1
                if(dashFrames[handIndex]!=propFrame-1L)
                    particles.emit(at,lateral(-.33f*side,.12f,-1f),Burst.SWEEP,Tint.GOLD)
                dashFrames[handIndex]=propFrame
                for(i in 0..3){
                    val streak=prop("raygold","rush$side$i")
                    streak.place(at+lateral((i-1.5f)*.06f,.093f,-.18f*dash),chestRot)
                    streak.resize(.12f,.16f,.34f*dash)
                }
            }
            if(live && f!=null && f.guard==Guard.NONE && f.phase==Phase.FIGHT && f.follow==Follow.NONE){
                val fatigue=1f-f.stamina/100f
                if(fatigue>.02f)for(i in 0..3){
                    val col=if(fatigue>.78f)"rayred" else "rayaqua"
                    if(i*.25f<1f-fatigue){
                        val stripe=prop(col,"cuff$side$col$i")
                        val p=if(sleeve==null)lateral((i-1.5f)*.027f,.056f,.09f)
                            else axis.rotateVector(V((i-1.5f)*.025f,.091f,.006f))
                        stripe.place(at+p,chestRot*yaw(HALF))
                        stripe.resize(.102f,.22f,.021f)
                    }
                }
            }
            if(charge>.025f){
                val ready=charge>=.999f
                if(ready && chargedSide!=side){
                    chargedSide=side
                    readySince=g.time
                }
                // A second, small cue climbs alongside the opponent when the
                // charging glove drops below the player's field of view.
                if(f!=null && f.guard==Guard.NONE && f.phase==Phase.FIGHT && f.flight<=0f)
                    chargePip(side,charge,ready)
                if(f!=null && g.wornSoulGlove==SoulGlove.LEGEND && !defending && reading==null)
                    regalia.charge(at,chestRot,side,charge,g.time)
            }
            prop(kind,kind+side).place(at,axis,.91f)
            if(sleeve!=null)equipment.wear(sleeve,side,at,axis,.91f,guardPoints,live && !defending)
            if(validGrip)powerGlow.draw(side,at,axis,m.head,g.time,charge,
                chargeVisible && (m.releaseMask and handBit(side))!=0,
                defending || reading!=null,g.wornSoulGlove==SoulGlove.LEGEND)
            val trial=trialActive && !returning && m.trialLeft==(side<0)
            if(trial){
                if(trialFrame!=propFrame-1L)trialStart=g.time
                trialFrame=propFrame
                val t=(g.time-trialStart)*(if(m.trialHeavy)1.6f else 1.08f)%1f
                val scale=guardScale
                val length=.50f*m.reach
                val send=if(t<.59f)t/.59f else (1f-t)/.41f
                val start=m.head+relative(side*.157f,-.173f,-.228f)*scale
                val model=start+relative(0f,0f,-length*send)
                prop("arrowgold","practice").place(model,facing*pitch(if(t<.59f)1.16f else -1.16f),.063f*scale)
                if(m.trialHeavy && t<.59f && send>.55f && trialPulse!=propFrame-1L)
                    particles.emit(model,relative(-.21f*side,.11f,-1f),Burst.SWEEP,Tint.GOLD)
                if(m.trialHeavy && t<.59f && send>.55f)trialPulse=propFrame
                for(j in 0..5){
                    val point=start+relative(0f,0f,-length*j/5)
                    prop("pearl","test$j").place(point,facing,.009f+.002f*j)
                }
            }
            if(live && f!=null && f.breach>0f && charge<.10f){
                // Both fists can break the domain with a natural heavy.
                // Keep the gold charge ticks exclusive to the charged glove.
                prop("violet","breachGlove$side").place(at+lateral(0f,0f,-.026f),
                    chestRot*bank(-side*g.time*1.73f),.102f)
            }
            if(trial || lit || live && !defending && !returning && charge<.025f && (handHint and handBit(side))!=0){
                val a=if(lit)"aqua" else "gold"
                prop(a,"glow$a$side").place(at,chestRot,.097f+.026f*charge+.004f*sin(g.time*20))
            }
        }
    }
    private fun hintAge(move:Punch,side:Int):Float{
        if(hintFrame!=propFrame-1L || move!=hintedPunch || side!=hintHand){
            hintedPunch=move
            hintHand=side
            hintStart=animTime
        }
        hintFrame=propFrame
        return (animTime-hintStart).coerceAtLeast(0f)
    }

    /** Reach is calibrated along the forward axis. Preserve the marker's
     * lateral position and height, especially for a low belly on a short arm. */
    private fun reachPoint(target:V):V{
        val back=lateral(0f,0f,1f)
        val extra=V.dot(m.head-target,back)-m.reach-gloveOffset
        return if(extra>0f)target+back*extra else target
    }

    /** Until the real fist is ready, show only a place to hold it. The first
     * measured charging hand owns the cue, including in the short finisher. */
    private fun chargeGuide(target:V){
        val owner=when{
            m.leftCharge>0f->-1
            m.rightCharge>0f->1
            else->0
        }
        val heat=max(m.leftCharge,m.rightCharge)
        val time=hintAge(Punch.CHARGE,if(heat>=.999f)owner else 0)
        // Show a single example, never two charging fists. Either hand can
        // take over as soon as the detector reports its first charge sample.
        val example=when{
            owner!=0->owner
            m.rightOnKey || m.returnMask==2->-1
            m.leftOnKey || m.returnMask==1->1
            m.leftClosed && !m.rightClosed->-1
            else->1
        }
        for(s in -1..1 step 2){
            if(s!=example || (m.returnMask and handBit(s))!=0)continue
            if(if(s<0)m.leftOnKey else m.rightOnKey)continue
            val palm=(if(s<0)m.left else m.right) ?: continue
            val low=palm.y<m.head.y-.19f
            val hold=if(low)V(.134f*s,-.223f,-.175f)*guardScale else V(.127f*s,-.075f,-.198f)
            val pocket=m.head+groundRot.rotateVector(hold)
            if(owner==0){
                val radius=.046f+.003f*sin(6f*time)
                prop("guide_window","chargeHome$s").place(pocket,groundRot*bank(-time*.56f),radius)
                continue
            }
            handHint=handBit(owner)
            if(heat<.999f)continue
            val from=if((palm-m.head).length()>.21f)displayGlove(palm) else pocket
            val path=reachPoint(target)-from
            if(path.length()<.095f)continue
            val step=(time*1.85f%1f)
            val arrow=from+path*(.32f+.52f*step)
            if((arrow-m.head).length()>.20f){
                prop("guide_arrow","releaseCharge").place(arrow,direction(chestRot,path),.047f*guardScale)
                for(i in 1..3){
                    val spark=arrow-path*(i*.058f)
                    if((spark-m.head).length()>.20f)prop("guide_spark","release$i").place(spark,
                        chestRot*bank(time*4f+i),(.011f-i*.002f)*guardScale)
                }
            }
        }
    }

    /** Show the movement near the glove, outside the opponent's face.
     * Each dotted arc and the sweeping chevron share one path in 3D. */
    private fun coach(p:Punch,left:Boolean?,target:V?=null,quick:Boolean=false){
        if(p==Punch.CHARGE){
            chargeGuide(target ?: surface(Part.BELLY))
            return
        }
        val phase=hintAge(p,when(left){true->-1;false->1;null->0})*
            (if(p==Punch.RAPID)2.65f else if(quick)1.81f else 1.28f)
        val time=phase%1f
        val t=(time/(if(quick).49f else .79f)).coerceAtMost(1f)
        val lead=left?:when(p){
            Punch.RAPID->phase.toInt()%2==0
            else->when{
                m.returnMask==1 || m.leftOnKey->false
                m.returnMask==2 || m.rightOnKey->true
                m.leftCharge!=m.rightCharge->m.leftCharge>m.rightCharge
                else->p!=Punch.CROSS
            }
        }
        for(s in -1..1 step 2){
            if(p!=Punch.DOUBLE && (s<0)!=lead)continue
            if((m.returnMask and handBit(s))!=0 || (if(s<0)m.leftOnKey else m.rightOnKey))continue
            if(left!=null || p==Punch.RAPID || p==Punch.DOUBLE)handHint=handHint or handBit(s)
            val end=if(target!=null && (p==Punch.CROSS || p==Punch.JAB))reachPoint(target) else null
            val start=if(end!=null)m.head+lateral(s*.171f,-.158f,-.252f)*guardScale else null
            fun path(u:Float):V{
                if(start!=null && end!=null)return start+(end-start)*u
                val v=u*2f-1f
                val x=when(p){
                    Punch.HOOK -> .255f-.116f*v+.078f*sin(u*3.14159f)
                    Punch.UPPER->.237f-.053f*u
                    else->.2f-.075f*u
                }
                val y=when(p){
                    Punch.UPPER->-.264f+v*.172f
                    else->-.201f+.037f*u
                }
                val z=when(p){
                    Punch.HOOK->.37f+.19f*sin(u*HALF)
                    Punch.UPPER->.366f+.15f*u
                    else->.291f+.27f*u
                }
                return displayGlove(m.head+lateral(s*x,y,-z)*(m.reach/.58f).coerceIn(.79f,1.19f))
            }
            for(i in 0..5){
                val u=i/5f
                val k=1f-(abs(u-t)*4.5f).coerceAtMost(1f)
                prop("guide_spark","coach$s:$i").place(path(u),chestRot*bank(phase*2f+i),
                    (.005f+.007f*k)*guardScale)
            }
            if(t<1f){
                // The solid chevron follows the stroke tangent in depth. On a
                // hook it starts forward, then turns inward across the target.
                val tangent=path(min(1f,t+.09f))-path(max(0f,t-.09f))
                val a=direction(chestRot,tangent)
                prop("guide_arrow","guide$s").place(path(t),a,.048f*guardScale)
            }
        }
    }
    private fun tutorialTarget(f:Fight):Part?{
        if(f.level==0 && !f.training)return when(f.lesson){
            0,1->Part.CHEST
            5->Part.HEAD
            6->Part.BELLY
            else->null
        }
        return when(g.practice?.skill){
            GymSkill.HEAVY,GymSkill.GUARD->Part.BELLY
            else->null
        }
    }

    private fun strikeGuide(f:Fight,example:Part?,opening:Part?){
        if(f.follow!=Follow.NONE){
            if(!f.followReady)return
            when(f.follow){
                Follow.TARGET->movingMark(f)?.let { chargeGuide(it) }
                Follow.SEQUENCE->f.nextPunch?.let { coach(it,f.nextLeft) }
                else->Unit
            }
            return
        }
        if(example!=null){
            val target=surface(example)+lateral(0f,0f,.046f)
            val lesson=if(f.level==0 && !f.training)f.lesson else -1
            if(example!=opening){
                val width=(.081f+.006f*sin(animTime*5.6f))*size
                prop("guide_window","lessonAim").place(target,chestRot*bank(animTime*.88f),width)
            }
            if(lesson==1 || lesson==6 && max(m.leftCharge,m.rightCharge)>.12f)chargeGuide(target)
            else coach(Punch.CROSS,null,target,lesson==6 || g.practice?.skill==GymSkill.HEAVY)
            return
        }
        if(f.fakeRetreat || f.transforming || f.breach>0f || f.rescue)return
        if(f.canDash){
            coach(Punch.CROSS,null,surface(Part.CHEST),quick=true)
            return
        }
        val move=f.nextPunch ?: return
        val part=opening ?: f.comboAim ?: if(move==Punch.CHARGE)Part.BELLY else null
        val target=when{
            part==null->null
            !f.blocks(part)->surface(part)
            move==Punch.CHARGE->surface(Part.CHEST)
            else->null
        }
        coach(move,f.nextLeft,target)
    }
    /** Hold the silhouette through impact, then contract it before freeing the slot. */
    private fun tail(t:Float):Float {
        val a=((1f-t)*3.5f).coerceIn(0f,1f)
        return a*a*(3f-2f*a)
    }
    private fun fx(origin:V,p:Float,magnitude:Float,colour:String,turn:Float=0f){
        if(p !in .0f..1f)return
        val dist=(.10f+.35f*sqrt(p))*magnitude
        val fade=tail(p)
        if(magnitude>.68f)
            prop("arc","blastHalo").place(origin,chestRot*bank(turn+p*1.74f),dist*(.88f+p*.48f)*fade)
        prop(colour,"burst$colour").place(origin,chestRot,dist*.68f*fade)
        val count=if(magnitude>.6f)12 else 7
        for(i in 0 until count){
            val a=i*(6.283185f/count)+.21f+turn+(i%3-1)*.065f
            val e=prop("ray$colour","spark$colour$i")
            val r=dist*(.8f+.15f*(i%4))
            val bias=p*magnitude*.092f
            e.place(origin+lateral(r*cos(a)+bias*cos(turn),r*sin(a)-p*p*.18f+bias*sin(turn),
                p*(.026f+.061f*sin(2.4f*i))),chestRot*bank(a)*yaw(1.36f+.23f*cos(i*1.7f)))
            e.resize(.36f*(1-p),.34f*(1-p),(.12f+.041f*(i%3))*(1-p)*magnitude)
        }
    }
    /** Geometric fallback for runtimes that cannot allocate the particle pool. */
    private fun contactFallback(f:Fight){
        val t=hit/(if(f.hitPower>=2).215f else .155f)
        if(t !in 0f..1f)return
        val angle=when(f.hitMotion){
            Punch.UPPER->HALF
            Punch.HOOK->if(f.punchLeft).17f else 2.97f
            else->if(f.punchLeft).56f else 2.58f
        }
        fx(struckAt,t,if(f.hitPower>=2).72f else .4f,
            when{f.hitBlocked->"aqua";f.hitArmor->"pearl";f.hitCritical->"red";else->"gold"},angle)
    }

    private fun reversalWarning(f:Fight){
        val airborne=f.willRebound
        if(!airborne && !f.ropeAttack && !f.rageAttack)return
        val strength=if(airborne)((f.flight-.15f)/.48f).coerceIn(0f,1f)
            else (f.qte/f.window.coerceAtLeast(.01f)).coerceIn(0f,1f)
        if(strength<.015f)return
        val pulse=1f+.066f*sin(animTime*8.1f)
        // The two flanks signal a return attack. Never put a second red
        // circle through the body: a closed red sight calls for a punch.
        val rear=chest+lateral(0f,-.066f,-.08f)*size
        for(s in -1..1 step 2){
            val rim=rear+lateral(s*(.45f+.077f*strength),.12f,.135f)*size
            prop("read_hand","rebound$s").place(rim,chestRot*bank(-s*1.23f)*yaw(-s*.28f),
                .093f*size*strength*pulse)
            val dash=prop("rayred","returnGlow$s")
            dash.place(rim+lateral(s*.085f,.047f,-.055f)*size,chestRot*bank(s*.94f)*yaw(HALF))
            dash.resize(.22f*strength,.25f*strength,.14f*size*strength)
            rig.eyeLocation(s)?.let{eye->
                prop("gemred","returnEye$s").place(eye+lateral(0f,0f,.047f)*size,chestRot,
                    .67f*size*strength*pulse)
            }
        }
    }

    private fun switchArt(f:Fight,rear:V){
        val t=f.transformProgress
        val draw=sin(t*3.141593f).coerceAtLeast(0f)
        if(draw<.01f)return
        val converging=f.level==21 && f.switchTo==11
        val cyan=f.switchTo==10
        if(converging){
            // The same red and blue pair seen in the entrance now collide.
            for(s in -1..1 step 2){
                val color=if(s<0)"red" else "aqua"
                val pos=rear+lateral(s*(1f-t)*1.17f,.34f+.29f*draw,-.21f)*size
                prop("gem$color","mergeStar$s").place(pos,chestRot,3.8f*size*draw)
                prop(color,"mergeBand$s").place(pos,chestRot*bank(s*t*4.6f),(.21f+.05f*draw)*size)
            }
        }
        if(shiftPulse<.48f && t>=.48f){
            particles.emit(rear,V.UP,if(converging)Burst.BREAK else Burst.LAUNCH,
                if(converging)Tint.VIOLET else if(cyan)Tint.AQUA else Tint.RED)
        }
        shiftPulse=t
        val band=when(f.switchTo){
            6,5,9,12->"red"
            8,10->"aqua"
            11->"violet"
            else->"gold"
        }
        val height=when(f.switchTo){2,3,4->.35f;8->1.12f;else->.75f}
        val ring=chest+lateral(0f,(t*2f-1f)*height-.09f,.02f)*size
        prop(band,"shift$band").place(ring,chestRot*pitch(1.37f)*bank(t*3.58f),
            size*(if(cyan)1.08f-.59f*t else .53f+.14f*draw))
    }

    private var domainClock=0f
    private fun domainArt(f:Fight,rear:V,dt:Float){
        if(!f.domainRescue && !f.paused)domainClock+=dt
        val charging=f.ultimateCharging
        val gather=f.ultimateCharge
        // Orbit behind the actor. Only one small emitter wakes per beat.
        val radius=(.91f+.034f*sin(5f*domainClock))*size
        prop("violet","domainHalo").place(rear,chestRot*bank(-.58f*domainClock),radius)
        if(!f.domainRescue && !f.paused && domainClock>=nextFieldSpark){
            val a=domainClock*3.6f
            val point=rear+lateral(cos(a),sin(a),-.12f)*radius
            particles.emit(point,lateral(-sin(a),cos(a),0f),Burst.CHARGE,Tint.VIOLET)
            nextFieldSpark=domainClock+.16f
        }
        if(f.domainRescue){
            // Keep the frozen field fixed. Only the player's QTE and hands
            // move during the last saving block.
            prop("violet","frozenField").place(rear,chestRot*bank(domainClock),.83f*size)
        }else if(charging){
            val core=chest+lateral(0f,.49f,-.22f)*size
            val width=size*(.29f+.85f*gather)
            prop("arc","domainCore").place(core,chestRot*bank(-3.14f*gather),width*.59f)
            for(i in 0..5){
                val a=i*1.0472f+gather*3.93f
                val d=(.87f-.63f*gather)*size
                val color=if(i%2==0)"red" else "aqua"
                prop("gem$color","gather$i").place(core+lateral(cos(a)*d,sin(a)*d,-.14f*d),
                    chestRot,size*(.97f+.77f*gather))
            }
        }else if(f.breach>0f){
            if(!breachSeen){
                breachSeen=true
                particles.emit(rear,V.UP,Burst.BREAK,Tint.VIOLET)
            }
        }
    }

    private fun overtimeLights(){
        val radius=(g.radius*.76f).coerceIn(.81f,1.59f)
        val pulse=.93f+.07f*sin(g.time*4.3f)
        val origin=plan.origin.v(g.floor+.014f)
        prop("red","suddenMat").place(origin,roomFacing*pitch(HALF),radius)
        for(s in -1..1 step 2){
            val at=chest+lateral(s*.87f,.49f,-.62f)*size
            prop("gemred","suddenLamp$s").place(at,chestRot,2.57f*size*pulse)
            val bar=prop("rayred","suddenBar$s")
            bar.place(at,chestRot*yaw(HALF))
            bar.resize(.24f,.26f,.34f*size*pulse)
        }
    }

    private fun guardPosition(side:Int,guard:Guard,scale:Float):V{
        val x=if(guard==Guard.FRONT).08f else .20f
        val depth=GloveReach.displayDepth(.51f*m.reach,m.reach,gloveOffset)
        return m.head+lateral(side*x*scale,-.083f*scale,-depth)
    }

    private var shieldAge=10f
    private var shieldSide=Guard.NONE
    private var shieldRot=yaw(0f)
    private val shieldOrigins=arrayOf(V.ZERO,V.ZERO)
    private val guardScale get()=(m.reach/.58f).coerceIn(.74f,1.28f)

    private fun pressShields(){
        shieldAge=0f
        shieldSide=incoming
        shieldRot=chestRot
        shieldOrigins[0]=guardPosition(-1,incoming,guardScale)
        shieldOrigins[1]=guardPosition(1,incoming,guardScale)
    }

    /** Snapshot the impact in world space. A player moving after the block
     * should see the shock front stay at contact rather than follow their face. */
    private fun releaseShields(dt:Float){
        if(shieldAge>=.31f)return
        val age=shieldAge
        shieldAge+=dt
        val load=.059f
        val crush=(age/load).coerceIn(0f,1f)
        val spring=((age-load)/(.31f-load)).coerceIn(0f,1f)
        val dent=crush*(1f-spring*5f).coerceAtLeast(0f)
        val fade=tail(spring)
        val arm=guardScale
        for(s in -1..1 step 2){
            if(s<0 && shieldSide==Guard.RIGHT || s>0 && shieldSide==Guard.LEFT)continue
            val rot=shieldRot*yaw(-s*.33f)
            val at=shieldOrigins[if(s<0)0 else 1]
            if((at-m.head).length()<.185f)continue
            val loc=at+rot.rotateVector(V(0f,0f,(.029f*dent-.103f*spring)*arm))
            if(spring<.38f){
                val rim=prop("shield","press$s")
                rim.place(loc,rot*bank(if(s==1)0f else 3.14159f))
                val k=.43f*arm*(1f-spring/.38f)
                rim.resize(k*(1f-.43f*dent),k*(1f+.17f*dent),k*(1f+.86f*dent))
            }
            if(age<load && shieldAge>=load)
                particles.emit(at,lateral(.62f*s,.42f,-.35f),Burst.DEFLECT,Tint.AQUA)
            val width=(.046f-.013f*dent+.162f*sqrt(spring))*arm*fade
            prop("aqua","release$s").place(loc,rot*bank(s*spring),width)
            if(spring>0f && fade>.01f){
                val recoil=loc+rot.rotateVector(V(0f,0f,-.026f*arm*spring))
                val rim=prop("pearl","spring$s")
                rim.place(recoil,rot*bank(-s*.95f*spring)*yaw(s*.46f*spring))
                rim.resize(width*.79f,width*.71f,width*.94f)
            }
        }
    }

    /** Grow each dash along a curved path, keeping the central weak point visible. */
    private fun threatPath(f:Fight,s:Int,loc:V,progress:Float,col:String){
        val charge=(progress/.8f).coerceIn(.0f,1f)
        val start=if(f.rikaAssist)(rika.palm ?: return) else when(f.windmillBeat){
            2->chest+lateral(-.332f,-.316f,.284f)*size
            3->chest+lateral(.177f*s,.59f,.138f)*size
            else->chest+lateral(s*.38f,.12f,.23f)*size
        }
        val bend=when{
            f.windmillBeat==2->lateral(-.079f,-.09f,.027f)
            f.windmillBeat==3->lateral(0f,.22f,-.027f)
            f.guard==Guard.BOTH->lateral(s*.238f,.025f,-.08f)
            else->lateral(s*.108f,.052f,.017f)
        }*size
        fun path(d:Float)=start+(loc-start)*d+bend*(4f*d*(1f-d))
        val trace="trace$col"
        val trail=if(templates.containsKey(trace))trace else "ray$col"
        // Four short trails and a moving tip share the previous five slots
        // of visual detail. The end of the curve sits at the guard socket.
        for(j in 0..3){
            val grow=(charge*4f-j).coerceIn(0f,1f)
            if(grow<.02f)break
            val from=path(.06f+j*.21f)
            val to=path(.06f+j*.21f+.136f*grow)
            val v=to-from
            val length=v.length()
            if(length<.001f)continue
            val mid=from+v*.5f
            if((mid-m.head).length()<.208f)continue
            val dash=prop(trail,"$trace$s$j")
            val rot=yaw(atan2(v.x,v.z))*pitch(-asin((v.y/length).coerceIn(-1f,1f)))
            dash.place(mid,rot)
            val width=.123f+j*.014f
            dash.resize(width,width,length)
        }
        if(charge>.02f){
            val tip=path(.06f+.84f*charge)
            if((tip-m.head).length()>.209f)
                prop("gem$col","arrival$s").place(tip,chestRot,.28f+.16f*charge)
        }
    }

    private fun dodgeIcon(f:Fight){
        val option=if(f.rescue)Dodge.NONE else f.dodge
        val held=poseFrame==propFrame && when{
            f.dodgeLesson->f.lessonPoseReady
            option==Dodge.DUCK->ducked
            option==Dodge.LEAN->leaned
            else->false
        }
        // The old offset below the abdomen was often below a standing
        // player's view. Sit just below the shields at a stable visual angle.
        val depth=(m.reach*.83f).coerceIn(.405f,.608f)
        val scale=depth*(if(f.dodgeLesson)1.51f else 1.12f)
        val phase=if(held)1f else .5f-.5f*cos(animTime*8.3f)
        val at=m.head+lateral(0f,-depth*(if(f.dodgeLesson).29f else .584f),-depth)
        val arrow=if(held && f.dodgeLesson || f.qte<=f.perfectWindow)"arrowgold" else "arrowaqua"
        when(option){
            Dodge.NONE->{
                // A red slash across the side-step cue means this threat can't be dodged.
                prop("arrowaqua","noLean").place(at,chestRot*bank(HALF),.039f*scale)
                prop("red","noDodge").place(at+lateral(0f,0f,.009f),chestRot,.067f*scale)
                val slash=prop("rayred","noDodgeSlash")
                slash.place(at+lateral(0f,0f,.016f),chestRot*bank(-.78f)*yaw(HALF))
                slash.resize(.16f*scale,.21f*scale,.135f*scale)
            }
            Dodge.LEAN->for(s in -1..1 step 2){
                val reach=(.056f+.074f*phase)*scale
                prop(arrow,"lean$s").place(at+lateral(s*reach,0f,0f),chestRot*bank(s*HALF),.075f*scale)
            }
            Dodge.DUCK->prop(arrow,"duck").place(at+lateral(0f,-.084f*phase*scale,0f),chestRot,.095f*scale)
        }
        if(held)prop("read_ready","slipped").place(at+lateral(0f,.061f*scale,.011f),
            chestRot*pitch(-.24f),.042f*scale)
    }

    /** The red reticle shares the actual measured hit socket. Tilt the plane
     * along the live belly/cheek contour so its rim clears the rounded skin.
     * The small offset is only along the detector's depth axis. */
    private fun readAttack(part:Part,spark:Tint?){
        val spot=surface(part)
        val across=when(part){
            Part.LEFT->surface(Part.BELLY)-spot
            Part.RIGHT->spot-surface(Part.BELLY)
            else->surface(Part.RIGHT)-surface(Part.LEFT)
        }
        val up=when(part){
            Part.HEAD->spot-surface(Part.CHEST)
            Part.CHEST->spot-surface(Part.BELLY)
            else->surface(Part.HEAD)-surface(Part.BELLY)
        }
        val front=lateral(0f,0f,1f)
        val turn=-asin((V.dot(across,front)/across.length().coerceAtLeast(.03f)).coerceIn(-.64f,.64f))
        // On the bulging belly the vector to the face points backwards and
        // would tilt the sight away from a level gaze. Keep its centre fixed.
        val lift=if(part==Part.BELLY)
            atan2(spot.y-m.head.y,V.dot(m.head-spot,front)).coerceIn(-.27f,.27f)
            else -atan2(V.dot(up,front),up.y.coerceAtLeast(.05f)).coerceIn(-.53f,.40f)
        val plane=chestRot*yaw(turn)*pitch(lift)
        val flank=part==Part.LEFT || part==Part.RIGHT
        val pad=when(part){Part.HEAD->.053f;Part.BELLY->.044f;Part.CHEST->.067f;else->.093f}
        val at=spot+front*(pad*readScale)
        val radius=if(flank).098f else .073f
        markers.readAt("read_hit","read_hit_outer","attack",at,plane,radius*readScale,.072f*readScale,spark,readFraction)
        // The crosshair alone means either glove. A side badge can be
        // mistaken for a hand requirement on a flank target.
    }

    private fun readGuide(f:Fight,kind:ReadRing){
        val remaining=f.readRemaining.coerceIn(0f,1f)
        val first=readBeat!=f.readId
        val end=(f.perfectWindow/f.window.coerceAtLeast(.01f)).coerceIn(0f,1f)
        val spark=when{
            first->when(kind){
                ReadRing.HIT->Tint.RED
                ReadRing.EVADE->Tint.GOLD
            }
            readFraction>end && remaining<=end->Tint.PEARL
            else->null
        }
        if(first){
            readBeat=f.readId
            readFraction=remaining
            // Fix the dimensions for this single beat; only the anchors
            // follow the player and the opponent. No independent animation clock.
            readScale=when(kind){
                ReadRing.HIT->size
                ReadRing.EVADE->(m.reach*.83f).coerceIn(.405f,.608f)
            }
        }else readFraction=min(readFraction,remaining)
        when(kind){
            ReadRing.HIT->f.readPart?.let{readAttack(it,spark)}
            ReadRing.EVADE->{
                val at=m.head+lateral(0f,-.342f*readScale,-readScale)
                markers.evade(f.dodge,at,chestRot*pitch(-.329f),readScale,readFraction,f.slippingNow,spark)
            }
        }
    }

    private fun rescueShield(scale:Float)=m.head+lateral(0f,-.139f*scale,-max(.265f,.56f*m.reach))

    private fun defenseGuide(f:Fight,progress:Float,sign:Int){
        val hot=f.canDefend && f.qte<=f.perfectWindow
        val col=if(!f.canDefend)"red" else if(hot)"pearl" else "aqua"
        val arm=guardScale
        val current=poseFrame==propFrame
        if(f.guard==Guard.EITHER){
            if(f.canDefend){
                val at=rescueShield(arm)
                val face=chestRot*pitch(-.25f)
                val shrink=((f.qte-f.perfectWindow)/(f.window-f.perfectWindow).coerceAtLeast(.01f)).coerceIn(0f,1f)
                val rim=if(hot)"gold" else if(f.guardingNow)"pearl" else "aqua"
                prop("shield","shieldRescue").place(at,face,.43f*arm)
                prop(rim,"rescueRim").place(at,face,(.054f+.044f*shrink)*arm)
            }
            return
        }
        for(s in -1..1 step 2){
            if(s!=sign && f.guard!=Guard.BOTH && f.guard!=Guard.FRONT)continue
            val loc=guardPosition(s,f.guard,arm)
            // A front strike ends on the centre line. A hug has two paths.
            if(f.guard!=Guard.FRONT)threatPath(f,s,loc,progress,col)
            else if(s>0)threatPath(f,s,loc-lateral(.08f*arm,0f,0f),progress,col)
            if(!f.canDefend || f.dodgeLesson)continue
            val leftLesson=f.level==0 && !f.training && f.lesson==2
            val held=current && (if(leftLesson)f.lessonPoseReady else
                covered || f.guard!=Guard.FRONT && (raised and handBit(s))!=0)
            markers.shield(s,loc,chestRot,arm,f.qte,f.window,f.perfectWindow,held,f.guard==Guard.FRONT,progress)
            if(!held && current && f.guard==Guard.FRONT && raised==3){
                // Both fists are up but too far apart for a centre cover.
                prop("arrowaqua","close$s").place(loc+lateral(s*.087f*arm,0f,0f),
                    chestRot*bank(-s*HALF),.047f*arm)
            }else if(!held && current && leftLesson){
                val hand=if(s<0)m.left else m.right
                if(hand!=null && (loc-hand).length()>.106f*arm){
                    val path=loc-hand
                    val point=hand+path*(.31f+.40f*(animTime*1.8f%1f))
                    if((point-m.head).length()>.19f)
                        prop("arrowaqua","raise$s").place(point,direction(chestRot,path),.055f*arm)
                }
            }
        }
        if(f.canDefend)dodgeIcon(f)
    }

    private var clashPoint=V.ZERO
    private var clashFacing=yaw(0f)
    private var clashGlove=0
    private fun duel(f:Fight){
        clash=0f
        val side=if(f.punchLeft)-1 else 1
        val target=surface(Part.CHEST)+lateral(side*.073f,.018f,.112f)*size
        // A score tie can start overtime with both hands down. Only connect
        // the wave to a real glove if it has actually reached the opponent.
        val hand=(if(f.punchLeft)m.left else m.right)?.takeIf{
            (it-target).length()<.29f*size && (it-m.head).length()>.31f
        }
        clashPoint=if(hand!=null)hand+(target-hand)*.31f else target
        clashGlove=if(hand!=null)side else 0
        clashFacing=chestRot
        rig.impact("CHEST",.84f,side)
        inertia.push(Part.CHEST,side,Punch.CROSS,1f)
        particles.emit(clashPoint,V.UP,Burst.SHATTER,Tint.PEARL)
    }
    /** Two short seams on the outside of the shoulders. They tighten on a
     * real gain and fly apart in the first 350 ms of the wind-up.
     * The armour, opponent telegraph and perfect-parry shields own other cues. */
    private fun pressureArt(f:Fight){
        val fresh=f.breakGainId!=gainSeen
        val broken=f.breakStartId!=breakSeen
        gainSeen=f.breakGainId
        breakSeen=f.breakStartId
        if(f.readRing!=null || !f.showBreak || f.flight>0f || f.transforming || f.taunting)return
        val release=f.follow!=Follow.NONE && f.breakStartAge<.35f
        val poised=f.breakGate!=Gate.NONE && f.counter>0f
        if(!release && (f.follow!=Follow.NONE || f.guard!=Guard.NONE || f.stun>0f || f.stiff>0f ||
                f.breakValue<=0f || f.breakFeedback.stoppedAge<.52f))return
        val tight=f.breakValue>=75f
        if(!release && !tight && f.breakGainAge>=.29f)return
        val t=if(release)(f.breakStartAge/.35f).coerceIn(0f,1f) else 0f
        val kick=(1f-f.breakGainAge/.29f).coerceIn(0f,1f)
        val load=if(release)1f-t*t else if(tight).69f+.09f*sin(f.phaseTime*7f)+.22f*kick else kick
        val edge=when(f.foe){4->.46f;2,3->.405f;else->.383f}
        val tint=if(poised)Tint.AQUA else Tint.GOLD
        val beam=if(poised)"rayaqua" else "raygold"
        for(s in -1..1 step 2){
            val dx=edge+.026f*kick+.184f*t
            val point=chest+lateral(s*dx,.097f+.19f*t-.26f*t*t,.165f)*size
            if(broken && release)particles.emit(point,lateral(s*.82f,.64f,.03f),Burst.ROPE,tint)
            else if(fresh && !release && (f.breakFeedback.crossed || poised))
                particles.emit(point,lateral(s*.39f,1f,.03f),Burst.CHARGE,tint)
            val length=if(release).118f else if(tight).080f else .048f
            val pieces=if(release || tight)3 else 1
            for(i in 0 until pieces){
                val sign=if(i==1)-1f else 1f
                val y=(i-1)*(.042f+.066f*t)
                val depth=if(release) (.069f*i-.08f)*t else -.018f*abs(i-1)
                val at=point+lateral(s*(if(i==1).013f else -.004f),y,depth)*size
                val angle=s*(HALF+sign*(.52f+2.29f*t))
                val line=prop(beam,"strain${s}_$i")
                line.place(at,chestRot*bank(angle)*yaw(HALF+s*.29f*sign*(1f+t)))
                val thick=(if(release).31f else .20f)*size*load
                line.resize(thick,thick,length*size*load)
            }
        }
    }
    /** A few solid streaks fan out in depth. A cue reuses these slots on
     * its next frame, including when the native sparkle pool is busy. */
    private fun impactFlare(slot:String,at:V,rotation:Quat,color:String,t:Float,
                            radius:Float,count:Int){
        val fade=tail(t)
        if(fade<.015f || radius<.001f)return
        val lift=.04f+.09f*t
        for(i in 0 until count){
            val a=6.283185f*i/count+.13f*(i%3-1)+t*.48f
            val p=radius*(.82f+.15f*(i%3))
            val d=if(i%2==0)lift else -.27f
            val pos=at+rotation.rotateVector(V(cos(a)*p,sin(a)*p,d*p))
            if((pos-m.head).length()<.205f)continue
            val spark=prop(color,"$slot$i")
            spark.place(pos,rotation*bank(a)*yaw(HALF-d))
            val thick=.17f*fade
            spark.resize(thick,thick*.74f,p*.48f*fade)
        }
    }
    /** The same pose sockets drive the face and its tells, including the wider
     * fourth form. The fight clock owns both pulse and fade, so a frozen frame
     * neither animates the expression nor submits particles repeatedly. */
    private fun moodArt(f:Fight){
        if(moodSerial!=f.moodSerial){
            moodSerial=f.moodSerial
            emberIndex=-1;nextEmber=0f;breathAt=-1f;breathOpen=false
        }
        val age=f.moodAge.coerceAtLeast(0f)
        // Fury can run past its nominal duration to finish the last attack.
        val fade=(f.moodRemaining*9f).coerceIn(if(f.mood==Mood.ANGRY).72f else 0f,1f)
        val k=size*min(1f,.22f+age*6.4f)*fade
        if(k<.01f)return
        val head=surface(Part.HEAD)
        val extra=(FrogProfiles.envelope(f.foe)[0]-.40f).coerceIn(0f,.19f)
        // Only one small temple cue survives attack telegraphs. During a
        // passive guard allow a breath to escape outside the ward as well.
        val warning=f.readRing!=null || f.guard!=Guard.NONE || f.qte>0f
        val compact=warning || f.guarding
        val temple=.233f+.36f*extra+(if(compact).059f else 0f)
        val accent=if(compact)k*.70f else k
        when(f.mood){
            Mood.ANGRY->{
                val beat=if(rig.moodTensed)rig.moodRhythm else .34f
                val brow=head+lateral(temple,.008f+.011f*beat,.026f)*size
                prop("mood_vein").place(brow,chestRot*yaw(.23f)*bank(-.19f+.12f*beat),
                    accent*(.055f+.012f*beat))
                if(compact)return
                val collar=surface(Part.CHEST)
                val strained=f.showBreak && (f.breakGainAge<.31f || f.breakValue>=75f)
                val width=.329f+.60f*extra+(if(strained).124f else 0f)
                val rising=if(emberIndex%2==0)1 else -1
                for(s in -1..1 step 2){
                    val wave=sin(15f*age+s*1.74f)
                    val base=collar+lateral(s*width,.014f+.012f*wave,-.041f)*size
                    val pose=chestRot*bank(-s*(.24f+.074f*wave))*yaw(s*.36f)
                    val flare=prop("mood_heat",if(s<0)"heatL" else "heatR")
                    val rise=(.218f+.022f*wave+.022f*beat)*k
                    flare.place(base,pose)
                    flare.resize((.184f-.025f*wave)*k,rise,.158f*k)
                    // One low-priority, four-particle packet every 200 ms.
                    // The shared pool reserves its last two slots for contact.
                    if(s==rising && age>=nextEmber && k>.45f*size){
                        emberIndex++;nextEmber=age+.20f
                        particles.emit(base+pose.rotateVector(V.UP*(rise*.79f)),
                            lateral(.26f*s,1f,-.16f),Burst.CHARGE,
                            if(emberIndex%4<2)Tint.RED else Tint.GOLD)
                    }
                }
            }
            Mood.WEAK->{
                // The beads gather and then fall under gravity. Offset the two
                // cycles so one drop is still visible as the other breaks off.
                for(s in -1..1 step 2){
                    if(compact && s>0)continue
                    val t=if(compact).41f+.07f*sin(age*5f)
                        else (age*.89f+(if(s<0).26f else .72f))%1f
                    val fall=t*t
                    val x=temple+.052f*fall
                    val at=head+lateral(s*x,.017f-.211f*fall,.036f+.037f*fall)*size
                    val swell=if(compact).82f+.12f*sin(age*6f) else min(1f,min(t*8f,(1f-t)*6f))
                    val r=accent*swell*(if(s<0).144f else .101f)
                    if(r>.001f){
                        val bead=prop("mood_drop",if(s<0)"dropL" else "dropR")
                        bead.place(at,chestRot*bank(s*(.31f-.20f*t))*yaw(s*.17f))
                        bead.resize(r,r*(.86f+.40f*fall),r)
                    }
                }
                // Follow the actual jaw rather than a second animation timer.
                // A guard can change mid-breath; keep its cloud on the same side.
                if(warning || !rig.moodBreathing){
                    breathOpen=false;breathAt=-1f
                    return
                }
                val opening=rig.moodRhythm>.26f
                if(opening && !breathOpen)breathAt=age
                breathOpen=opening
                val u=(age-breathAt)/.54f
                if(u in .001f.. .999f){
                    val p=sqrt(u)
                    val at=head+lateral(.19f+.26f*extra+.24f*p,
                        -.152f+.046f*u*u,.08f+.059f*p)*size
                    prop("mood_breath").place(at,chestRot*bank(.09f+.23f*u),
                        accent*.141f*sqrt(sin(3.14159f*u)))
                }
            }
            Mood.NORMAL->Unit
        }
    }

    private fun react(f:Fight,dt:Float){
        val reading=f.readRing!=null
        pressureArt(f)
        val t=responseAge/.35f
        val rear=chest+lateral(0f,.057f,-.53f)*size
        if(!reading){
            reversalWarning(f)
            releaseShields(dt)
        }else shieldAge=10f
        if(f.overtime)overtimeLights()
        when{
            f.transforming->switchArt(f,rear)
            f.domain->domainArt(f,rear,dt)
            f.aura>0f->{
                val radius=size*(.89f+.026f*sin(5f*g.time))
                val glow=prop("gold","aura")
                glow.place(rear,chestRot*bank(-.58f*g.time)*pitch(.19f))
                glow.resize(radius,radius,.48f*radius)
                prop("pearl","auraInner").place(rear+lateral(0f,0f,.058f*size),
                    chestRot*bank(.81f*g.time)*yaw(-.31f),radius*.81f)
            }
        }
        if(reading || t !in 0f..1f)return
        val strength=tail(t)
        when(response){
            Cue.BREAK->{
                val enemy=f.follow!=Follow.NONE
                val mid=if(enemy)surface(breakPart)+lateral(0f,0f,.082f)
                    else m.head+lateral(0f,-.265f,-.48f)
                impactFlare("break",mid,chestRot*bank(-.28f+.53f*t),
                    if(enemy)"raygold" else "raypearl",t,
                    (.068f+.217f*sqrt(t))*if(enemy)size else .63f,6)
            }
            Cue.RESCUE,Cue.BLOCK,Cue.DODGE,Cue.HURT,Cue.STUN->{
                if(response==Cue.RESCUE && shieldAge<.31f)return
                val hurt=response==Cue.HURT || response==Cue.STUN
                val dodge=response==Cue.DODGE
                for(s in -1..1 step 2){
                    if(s<0 && parried==Guard.RIGHT || s>0 && parried==Guard.LEFT)continue
                    val drift=if(hurt || dodge).227f else .146f
                    val at=m.head+lateral(s*(drift+t*.085f),-.092f-.034f*t,-.369f-.11f*t)
                    val tint=when{hurt->Tint.RED;dodge->Tint.GOLD;else->Tint.AQUA}
                    // Ordinary blocks already emit at their tracked guard
                    // sockets. A dodge or hit only gets one burst per side.
                    if(responseAge==0f && response!=Cue.BLOCK)
                        particles.emit(at,lateral(.65f*s,.31f,-.37f),Burst.CHARGE,tint)
                    val pivot=chestRot*bank(s*(.16f+1.27f*t))*yaw(-s*.26f)
                    if(dodge){
                        val trail=prop("arrowgold","slipTrail$s")
                        trail.place(at,chestRot*bank(s*HALF)*yaw(-s*.22f),.062f*strength)
                    }else impactFlare("guard${s}_",at,pivot,if(hurt)"rayred" else "rayaqua",
                        t,.022f+.055f*sqrt(t),3)
                }
            }
            Cue.CLASH->{
                val meet=clashPoint
                if((meet-m.head).length()<.216f)return
                prop("pearl","tieShock").place(meet,clashFacing*bank(-.7f*t),
                    (.112f+.42f*sqrt(t))*size*strength)
                impactFlare("tie",meet,clashFacing,"raypearl",t,(.077f+.25f*t)*size,5)
                if(clashGlove!=0)(if(clashGlove<0)m.left else m.right)?.let{hand->
                    val ripple=meet+(hand-meet)*sqrt(t)
                    if((ripple-m.head).length()>.213f)prop("aqua","tieEcho").place(ripple,
                        clashFacing*bank(clashGlove*1.35f*t)*pitch(.39f),(.066f+.06f*t)*strength)
                }
            }
            Cue.BURST->{
                if(responseAge==0f)particles.emit(rear,V.UP,Burst.POWER,Tint.GOLD)
                val spin=chestRot*bank(t*1.5f)
                val radius=(.31f+.84f*sqrt(t))*size
                prop("gold","burstPulse").place(rear,spin*pitch(.23f*t),radius*strength)
                impactFlare("wave",rear,spin,"raygold",t,radius*.86f,6)
            }
            else->Unit
        }
    }
    /** Two stars meet behind the fighters. The violet form exists solely in
     * this preview. Fight owns the real opponent and its HP transitions. */
    private fun conjunction(time:Float,dt:Float){
        for(s in -1..1 step 2){
            val color=if(s<0)"red" else "aqua"
            if(time<7.5f){
                val t=(1f-time/7.5f).coerceAtLeast(0f)
                val at=chest+lateral(s*t*(1.49f+.161f*sin(time*1.67f)),.583f+.206f*t*s*sin(time*1.68f),-.72f)
                prop("gem$color","star$s").place(at,chestRot,6.91f)
                prop(color,"starLoop$s").place(at,chestRot*bank(time*s*2.47f),.237f+.016f*sin(time*9f))
            }else if(time<11.67f){
                val flash=sin((time-7.5f)*.753f).coerceAtLeast(0f)
                rig.eyeLocation(s)?.let{position->
                    // Keep both pupils visible. The two fusion colours run over
                    // the temples, clear of the green irises.
                    val trail=position+lateral(s*.104f,.057f,.018f)*size
                    prop("gem$color","temple$s").place(trail,chestRot,(.35f+.86f*flash)*size)
                    val beam=prop("ray$color","light$s")
                    beam.place(trail,chestRot*yaw(s*HALF))
                    beam.resize(.067f,.21f,(.041f+flash*.22f)*size)
                }
            }
        }
        for(moment in listOf(7.5f,11.67f)){
            val d=time-moment
            if(d>=0f && d<dt){
                g.audio.play("boom",if(moment==7.5f).87f else .42f,.71f)
                particles.emit(chest+lateral(0f,.33f,-.47f),V.UP,Burst.BREAK,Tint.VIOLET)
            }
            if(d in 0f..1.4f){
                val t=d/1.4f
                val at=chest+lateral(0f,.33f,-.47f)
                prop("violet","fusion").place(at,chestRot*bank(t*3.14f),.29f+1.32f*sqrt(t))
                if(d<.46f)prop("flare","fusionFlare").place(at,chestRot*bank(t*2f),1.32f*(1f-d/.46f))
            }
        }
    }
    private var finalShot:RingFinisher?=null
    private var shotTime=0f

    /** A visual split only. The next bout keeps the original ring shape. */
    private fun brokenRail(edge:BoundaryEdge,i:Int,name:String):Boolean{
        val shot=finalShot?:return false
        if(g.page!=Page.PLAY || g.fight?.phase!=Phase.IMPACT || shotTime<shot.contact)return false
        if(shot.through)return shot.cut(edge,shotTime){part,right->
            rods(part,if(right)-2-i else i,name,g.floor)
        }
        if(i!=shot.arc.rail || shotTime>=RingFinisher.LAND)return false
        val knot=shot.arc.point+(shot.arc.point-shot.arc.contact).unit()*shot.pull(shotTime)
        val a=BoundaryEdge(edge.a,knot,edge.type)
        val b=BoundaryEdge(knot,edge.b,edge.type)
        if(a.length>.01f)rods(a,i,name,g.floor)
        if(b.length>.01f)rods(b,-1,name,g.floor)
        return true
    }

    private fun finalFlight(f:Fight,origin:Footprint,radius:Float,t:Float,atY:Float,landY:Float):V{
        val shot=finalShot?:RingFinisher(plan,origin,flightAxis(origin),
            radius,f.allRings,f.finisherPower,finishGain(f)).also{
                finalShot=it;shotTime=if(resumeFinisher)t else 0f;ropeTime=0f;lastImpact=null
                resumeFinisher=false
            }
        // Leave the fighting plane at contact, then land on the actual mat
        // at the same instant as the impact wave and the stage transition.
        val drop=if(shot.through)0f else ((t-shot.contact)/(RingFinisher.LAND-shot.contact)).coerceIn(0f,1f)
        val pos=shot.center(t).v(atY+shot.lift(t)+(landY-atY)*drop*drop)
        val point=shot.arc.point.v(atY+shot.lift(shot.contact))
        if(shotTime<shot.contact && t>=shot.contact){
            railSparks(shot.arc,point,shot.through)
            if(shot.through){
                g.audio.play("crack",.91f,.86f)
            }else{
                g.audio.play("boing",.81f,.71f)
                rig.impact("CHEST",.76f,-1)
                lastImpact=shot.arc
                ropeContact=point
                ropeTime=.003f
            }
        }
        if(shot.through){
            if(shotTime<RingFinisher.BREAK_SCENE && t>=RingFinisher.BREAK_SCENE)
                particles.emit(pos,V.UP,Burst.FINISH,Tint.GOLD)
            val t0=(t-shot.contact)/.16f
            if(t0 in 0f..1f){
                val spin=yaw((point-m.head).angle())
                prop("arc","snap").place(point,spin*bank(t0),(.16f+.59f*t0)*tail(t0))
            }
        }else if(shotTime<RingFinisher.LAND && t>=RingFinisher.LAND){
            // One physical landing and one wave. The transition uses this
            // same time and the same horizontal position, even after a turn.
            rig.impact("BELLY",.89f,1)
            inertia.land()
            val below=pos.flat()+V.UP*(g.floor+.10f)
            particles.emit(below,V.UP,Burst.LAND,Tint.PEARL)
        }
        shotTime=t
        return pos
    }

    // Give early hits a visible reward. Further hits continue to add power
    // without a hard threshold or moving the measured rope itself.
    private fun finishGain(f:Fight):Float{
        val extra=f.finisherPower-1f
        return extra/(.48f+extra)
    }

    /** Capture the launch axis once. The player can look up, glance at the
     * score and look back without dragging the opponent across the ceiling. */
    private fun skyPosition(f:Fight,ground:V,hadPose:Boolean,dt:Float):V{
        val rising=f.phase==Phase.BARRAGE
        val landing=f.phase==Phase.FINISH || f.phase==Phase.IMPACT
        if(!rising && (!landing || !sawBarrage || airborne==null)){
            airborne=null;skyAmount=0f
            return ground
        }
        val top=airborne?:run{
            takeoff=if(hadPose)chest else ground
            val axis=(takeoff-m.head).flat()
            val dir=if(axis.length()>.25f)axis.unit() else relative(0f,0f,-1f)
            val distance=AirBarrage.offset(size)
            val from=m.head+V.UP*(eye.y-m.head.y-.135f).coerceAtLeast(0f)
            (from+(dir+V.UP)*distance).also{airborne=it}
        }
        if(rising){
            returningTime=0f
            skyAmount=AirBarrage.rise(f.barrageRise)
        }else{
            // A charged punch can land after only .30 s. Complete the same
            // descent through hit-stop, before the measured rope flight.
            returningTime=if(f.phase==Phase.FINISH)f.phaseTime else returningTime+dt
            skyAmount=AirBarrage.descent(returningTime)
            if(skyAmount<=0f){
                airborne=null
                return ground
            }
        }
        val base=if(rising)takeoff else ground
        val lift=if(rising).46f*skyAmount*(1f-skyAmount) else 0f
        return base+(top-base)*skyAmount+V.UP*(lift*size)
    }

    /** The three slashes are preparation beats. Once scoring begins only
     * the six wedges indicate progress, even when the target moves. */
    private fun rushStrokes(center:V,view:Quat,part:Part,progress:Float){
        val side=if(part==Part.LEFT)-1f else 1f
        val rotation=view*bank(-.39f)
        for(i in 0..2){
            val beat=(progress*3f-i).coerceIn(0f,1f)
            val pulse=4f*beat*(1f-beat)
            val at=center+view.rotateVector(V(side*(.184f+i*.029f),
                .016f*(beat-1f)+.010f*pulse,.018f+.009f*pulse)*size)
            val slash=prop("rush_beat",when(i){
                0->"rushFirst";1->"rushSecond";else->"rushThird"
            })
            slash.place(at,rotation,(.018f+.014f*beat+.008f*pulse)*size)
        }
    }

    /** The preview and live target share the same sightline. The gold cue
     * must never publish a lockable ring to Motion, even on the last frame
     * before the bell. Only the live airborne sight exports a centre. */
    private fun rushTarget(f:Fight,part:Part,air:Boolean,preview:Boolean){
        val spot=surface(part)
        val mark=if(air)spot else spot+lateral(0f,0f,.046f)
        val ray=mark-m.head
        val direction=ray.unit()
        val center=if(air)spot-direction*(AirBarrage.clearance(part)*size) else mark
        val view=yaw(ray.angle())*pitch(atan2(ray.y,ray.flat().length()))
        if(preview){
            val t=(if(air)f.barrageRise else f.rushProgress).coerceIn(0f,1f)
            val pulse=.5f-.5f*cos(18.849556f*t)
            // Attract peripheral vision, then quiet the outer sweep when
            // the viewer looks at the mark. This isn't a hit confirmation.
            val away=((.99f-V.dot(direction,m.gaze))/.053f).coerceIn(0f,1f)
            val base=if(air).103f else .097f
            prop("rush_gold","rushPreview").place(center,view*bank(t*1.57f),
                size*(base+.013f*pulse))
            prop("rush_orbit","rushHalo").place(center+view.rotateVector(V(0f,0f,.012f)),
                view*bank(t*5.24f)*pitch(.12f*sin(t*6.283185f)),
                size*(.137f+(.012f+.014f*away)*pulse))
            rushStrokes(center,view,part,t)
            return
        }
        val index=f.ringIndex
        if(index<0)return
        val complete=!air && f.rushComplete
        val locked=!complete && poseFrame==propFrame && m.ringLock==index
        if(air){skyMark=center;skyIndex=index}
        markers.rush(center,view,direction,size,air,f.rushLitSegments,f.rushHitPulse,
            if(complete)0f else f.ringTimeFraction,animTime,locked)
    }

    private fun liftCue(f:Fight){
        val t=f.barrageRise
        val strength=sin(t*3.1415927f)
        val guide=skyAmount>.43f && m.look.y<.38f && (f.barrageRising ||
            f.ring!=null && (m.ringLock!=f.ringIndex || poseFrame!=propFrame))
        if(!guide && strength<.025f)return
        for(s in -1..1 step 2){
            // Outside the ribbon and the flank targets. Stop as soon as
            // the user looks up, even before they lock the first ring.
            if(guide){
                val at=m.head+groundRot.rotateVector(V(.361f*s,.39f+.023f*sin(animTime*7f),-.73f))
                prop("rush_lift",if(s<0)"lookUpL" else "lookUpR").place(at,
                    groundRot*yaw(-s*.46f)*pitch(.45f),.046f)
            }
            if(strength>.025f){
                val streak=prop("raypearl",if(s<0)"airRiseL" else "airRiseR")
                val shift=V(s*(.38f+.124f*t),-.4f-.26f*t,-.06f)
                streak.place(chest+groundRot.rotateVector(shift*size),groundRot*pitch(HALF))
                streak.resize(.25f*strength,.25f*strength,.51f*size*strength)
            }
        }
    }

    private fun finishTarget(f:Fight){
        val u=f.phaseTime
        val fromRings=sawBarrage || f.barrageHits>0
        val color=when{
            !fromRings->"rush_white"
            f.allRings && u>=.05f->"rush_gold"
            else->"rush_red"
        }
        val center=surface(Part.BELLY)+lateral(0f,0f,.070f*size)
        // Finish converging before the earliest charged release. The curved
        // path keeps a marker from cutting through a rounded belly.
        val t=if(fromRings)((u-.05f)/.24f).coerceIn(0f,1f) else 1f
        val mix=t*t*(3f-2f*t)
        if(t<1f)for(i in 0 until f.finisherRingCount){
            val part=f.finisherRing(i)
            if(part==Part.BELLY)continue
            val start=surface(part)+lateral(0f,0f,.060f*size)
            val at=start+(center-start)*mix+lateral(0f,0f,.116f*size*sin(t*3.14159f))
            prop(color,"finish$i").place(at,chestRot*bank(i*.71f+mix*1.5f),
                .079f*size*(1f-mix))
        }
        val radius=size*(.078f+.022f*mix+.005f*sin(7f*u))
        prop(color,"finishCenter").place(center,chestRot*bank(2f*u),radius)
        if(f.allRings && t>=1f){
            prop("rush_orbit","finishCrown").place(center+lateral(0f,0f,.016f),
                chestRot*bank(4.7f*u)*pitch(.17f*sin(4f*u)),radius*1.36f)
        }
        chargeGuide(center)
    }
    // Each break follows the two removable fitted-kit nodes. Heavy hits can
    // cross both thresholds at once, so each corner has an independent clock.
    private class ChippedCorner(val side:Int){
        var age=1f
        var origin=V.ZERO
        var rotation=yaw(0f)
    }
    private val corners=arrayOf(ChippedCorner(-1),ChippedCorner(1))

    private fun armorDamage(f:Fight,dt:Float){
        val total=f.bout.armor
        if(total==0 || lastArmor==0 || f.armor>lastArmor){
            for(piece in corners)piece.age=1f
        }else if(lastArmor>f.armor){
            val part=f.bout.base
            val at=surface(part)
            if(f.armor==0){
                brokenAt=at;debris=0f
                particles.emit(at+lateral(0f,0f,.06f),V.UP,Burst.SHATTER,Tint.PEARL)
            }else for(piece in corners){
                val drop=if(piece.side<0)lastArmor==total
                    else lastArmor*2>total && f.armor*2<=total
                if(!drop)continue
                val high=part==Part.HEAD
                val dx=when(part){Part.BELLY->.085f;Part.CHEST->.071f;else->.045f}
                val dy=if(high).03f else .059f
                piece.origin=at+lateral(piece.side*dx,-piece.side*dy,.032f)*size
                piece.rotation=chestRot
                piece.age=0f
                particles.emit(piece.origin,lateral(piece.side*.63f,.75f,.07f),Burst.DEFLECT,Tint.PEARL)
            }
        }
        lastArmor=f.armor
        for(piece in corners){
            if(piece.age>=.41f)continue
            val t=piece.age
            piece.age+=dt
            val s=piece.side
            for(i in 0..1){
                val rise=if(s<0).85f else .34f
                val d=V(s*(.69f+i*.24f)*t,(rise-.31f*i)*t-4.83f*t*t,.18f*t)
                val chip=prop("chip","cornerChip$s:$i")
                chip.place(piece.origin+piece.rotation.rotateVector(d),
                    piece.rotation*bank(t*s*9.5f+i*1.9f)*pitch(t*14f),
                    (1.11f-.39f*i)*size*tail(t/.41f))
            }
        }
    }

    private fun combat(f:Fight,dt:Float,castStage:Boolean){
        val phase=f.phase
        val intro=phase==Phase.INTRO
        if(!f.transforming)shiftPulse=-1f
        if(f.breach<=0f)breachSeen=false
        val active=phase==Phase.FIGHT
        val barrage=phase==Phase.BARRAGE||phase==Phase.FINISH
        handHint=0
        val live=canGuide(f)
        val demo=g.practice?.showing==true && m.headValid && !f.paused && !f.resuming
        if(!active || !live)shieldAge=10f
        if(phase==Phase.BARRAGE)sawBarrage=true
        val hitNew=f.hitId!=hitId
        if(hitNew){
            hit=0f;hitId=f.hitId
        }
        if(f.guard!=Guard.NONE)incoming=f.guard
        responseAge+=dt
        val blockedNow=blockSeen!=f.playerBlockId
        val hurtNow=hurtSeen!=f.playerHurtId
        blockSeen=f.playerBlockId;hurtSeen=f.playerHurtId
        if(blockedNow || hurtNow){
            incoming=when(if(blockedNow)f.playerBlockHands else f.playerHurtHands){
                1->Guard.LEFT
                2->Guard.RIGHT
                else->if(incoming==Guard.BOTH)Guard.BOTH else Guard.FRONT
            }
            parried=incoming
            if(blockedNow){
                if(f.playerBlockPerfect){
                    clash=0f
                    rig.impact("CHEST",.49f,1)
                    pressShields()
                }else{
                    for(s in -1..1 step 2){
                        if(s<0 && parried==Guard.RIGHT || s>0 && parried==Guard.LEFT)continue
                        particles.emit(guardPosition(s,parried,guardScale),
                            lateral(.62f*s,.42f,-.35f),Burst.DEFLECT,Tint.AQUA)
                    }
                }
            }
        }
        val absorbed=f.power!=null && equipment.absorb(f,dt,live && active && !f.overtime,incoming,m.head,chestRot,guardScale)
        if(absorbed && hurtNow && response==Cue.HURT)responseAge=1f
        if(f.cueId!=cueId){
            if(f.cue==Cue.CLASH)duel(f)
            // A new warning or scoring cue must not erase an actual contact.
            val visual=when{
                f.cue==Cue.BREAK || f.cue==Cue.CLASH -> f.cue
                blockedNow -> if(f.playerBlockPerfect)Cue.PERFECT else Cue.BLOCK
                hurtNow && absorbed && f.cue!=Cue.STUN -> Cue.NONE
                hurtNow -> if(f.cue==Cue.STUN)Cue.STUN else Cue.HURT
                f.cue==Cue.BLOCK -> Cue.NONE // opponent blocked the player's punch
                else -> f.cue
            }
            when(visual){
                Cue.PERFECT,Cue.DODGE,Cue.RESCUE,Cue.HURT,Cue.STUN,Cue.BREAK,Cue.CLASH,
                Cue.BURST,Cue.BLOCK->if(visual!=Cue.BREAK || f.follow==Follow.NONE || f.breakStartAge.isFinite()){
                    response=visual;responseAge=0f;parried=incoming
                    when(response){
                        Cue.BREAK->{
                            val enemy=f.follow!=Follow.NONE
                            if(enemy)breakPart=if(f.breakGainAge==0f)f.breakGainPart ?: f.hitPart else f.hitPart
                            val at=if(enemy)surface(breakPart)+lateral(0f,0f,.07f)
                                else m.head+lateral(0f,-.265f,-.48f)
                            particles.emit(at,lateral(0f,.86f,-.26f),Burst.BREAK,
                                if(enemy)Tint.GOLD else Tint.PEARL)
                        }
                        else->Unit
                    }
                }
                else->Unit
            }
            cueId=f.cueId
        }
        // Let the dent form as the rest of the opponent stops, then release the stored momentum.
        val skinDt=if(f.freeze<=0f)dt else min(dt*.28f,max(0f,.041f-hit))
        animTime+=skinDt;hit+=skinDt
        inertia.tick(skinDt)
        val prev=trail
        trail+=dt
        if(prev<.115f && trail>=.115f && !f.hitBlocked && !(f.hitArmor && f.armor>0) &&
            !f.paused && !f.resuming)g.audio.play("boing",.19f+.18f*volume,1.44f-volume*.55f)
        clash+=dt
        val u=f.phaseTime
        val hug=f.guard==Guard.BOTH && f.move.contains("抱")
        val progress=when{
            hug->f.hugProgress
            f.qte>0f->(1f-f.qte/f.window.coerceAtLeast(.01f)).coerceIn(0f,1f)
            else->0f
        }
        val sign=if(f.guard==Guard.LEFT)-1 else 1
        val flight=f.flight
        val impact=phase==Phase.IMPACT
        if(!impact && phase!=Phase.VICTORY)finalShot=null
        val ko=((u-.30f)/1.80f).coerceIn(0f,1f)
        // Keep the opponent on a stable plane while ducking. A sustained
        // change of stance (e.g. standing up after setup) can move that plane.
        if(!started)standingEyes=m.head.y
        else if(active && f.guard==Guard.NONE && flight<=0f && !f.paused){
            val rest=standingEyes.coerceIn(m.head.y-.035f,m.head.y+.155f)
            standingEyes+=(rest-standingEyes)*(1f-exp(-dt*4f))
        }
        val natural=RingReach.scale(standingEyes-g.floor,m.reach,f.foe)
        val side=if(f.hitPart==Part.LEFT)1 else if(f.hitPart==Part.RIGHT)-1 else 0
        val fly=flight
        val shape=FrogProfiles.envelope(f.foe)
        val height=if(f.foe==4).689f else 1.04f
        val canMove=active && fly<=0f && f.counter<=0f && f.follow==Follow.NONE && f.guard==Guard.NONE
        val drift=if(canMove)f.distance else 0f
        val bob=if(intro)FrogEntrance.approach(f) else if(canMove).023f*cos(animTime*3.6f) else 0f
        val lean=if(hug).11f*progress else .085f*progress*progress
        // Measure a retreat from the first hittable skin, not the model origin.
        // A move of 24 cm must still clear the normal jab at every body size.
        val close=RingReach.close(f.foe,natural)
        val home=RingReach.neutral(m.reach,f.foe,natural)
        val visualReach=home-close
        val skin=RingReach.skin(f.foe)
        val retreat=(drift/.19f).coerceIn(0f,1f)
        val depth=close+(skin*natural+.018f-close)*retreat
        val range=visualReach+depth+drift+bob*(1f-retreat)-lean
        val strafe=if(canMove)f.side else if(f.foe==4 && progress>0f).18f*sign*(1-progress) else 0f
        val player=m.head.base()
        val forward=relative(0f,0f,-1f).base()
        val near=f.counter>0f || f.follow!=Follow.NONE || f.dashTime>0f || barrage
        val stand=footing.settle(player,forward,dt,near)
        val minRetreat=if(canMove && (f.retreating || f.preparingDash))
            (visualReach+skin*natural+.20f)*retreat else 0f
        val nearest=RingReach.nearest(f.foe,natural)
        val far=RingReach.limit(visualReach,f.foe,natural)
        val maximum=far+(skin*natural+.18f)*retreat
        val step=stand+forward*range+forward.turn()*strafe
        val wanted=if(intro)step else footing.reachable(player,step,forward,visualReach,
            skin*natural,drift,max(nearest,minRetreat),maximum)
        val homeY=RingReach.standingBase(standingEyes,g.floor,f.foe,natural,home)+height*natural
        val base=wanted.v(homeY)
        val hadPose=started
        if(!started){frogPos=base;started=true}
        val speed=if(near)18f else if(canMove)6.8f else 10f
        frogPos+=(base-frogPos)*(1f-exp(-dt*speed))
        val bodyRadius=max(shape[1]*.84f,shape[0]*.89f)
        // Clamp again after smoothing. A real step during hit-stop, a counter
        // or a follow-up must neither shove the skin into the headset nor
        // leave the intended target beyond the reach of a normal punch.
        val paced=if(intro)frogPos.base() else footing.reachable(player,frogPos.base(),forward,
            visualReach,skin*natural,.30f,nearest,maximum)
        var flat=if(intro)paced else plan.opponent(player,paced,bodyRadius*natural,m.reach,minRetreat)
        var distance=(flat-player).length()
        var scale=natural
        if(!intro && distance<nearest){
            // Give any room saved by a smaller body back to the viewing
            // distance. A second sweep is needed only at a cramped wall.
            val reduced=RingReach.fit(distance,f.foe,natural,bodyRadius)
            if(reduced<natural-.005f){
                flat=plan.opponent(player,paced,bodyRadius*reduced,m.reach,minRetreat)
                distance=(flat-player).length()
                scale=RingReach.fit(distance,f.foe,reduced)
            }
        }
        size=scale
        val radiusBody=bodyRadius*scale
        val floorY=RingReach.standingBase(standingEyes,g.floor,f.foe,scale,min(home,distance))
        val centerY=frogPos.y+(floorY+height*scale-homeY)
        val pop=when{
            impact->0f
            intro->0f
            phase==Phase.FINISH && !sawBarrage->.048f+.03f*sin(u*7)
            f.foe in 2..4->.038f*sin(animTime*5)
            else->.009f*sin(animTime*4)
        }
        // The flight path is determined once, in the measured room. Tracked
        // head movement can change the return point but never the impact wall.
        if(fly>0f && lastAir<=0f){
            if(!resumeFlight)particles.emit(surface(Part.BELLY),lateral(side*.32f,1f,-.23f),Burst.LAUNCH,Tint.GOLD)
            val start=if(resumeFlight)flat else chest.base()
            val lateral=if(f.hitMotion==Punch.HOOK)(if(f.punchLeft).74f else -.74f) else side*.23f
            val forward=flightAxis(start)
            val dir=forward+forward.turn()*lateral
            val lift=when(f.hitMotion){Punch.UPPER->1.28f;Punch.CHARGE->.83f;else->.42f}
            launch=plan.launch(start,dir,radiusBody,lift)
            if(resumeFlight){lastAir=fly;resumeFlight=false}
        }
        val landY=g.floor+(.012f+height)*scale
        var target=flat.v(if(phase==Phase.VICTORY)landY+max(0f,pop) else centerY+pop)
        if(impact)target=finalFlight(f,flat,radiusBody,ko,centerY,landY)
        else if(phase==Phase.VICTORY && !f.allRings && u<.72f)finalShot?.let{shot->
            val land=shot.center(1f).v(landY)
            val a=u/.72f
            target=land+(target-land)*(a*a*(3f-2f*a))
        }
        if(fly>0f)launch?.let{arc->
            target=arc.path(fly,flat).v(target.y+arc.rise(fly))
            if(fly>=arc.at && lastAir<arc.at){
                lastImpact=arc
                ropeContact=arc.point.v(centerY+pop+arc.rise(arc.at))
                railSparks(arc,ropeContact)
                g.audio.play("boing",.69f,.82f)
                rig.impact("CHEST",.58f,-1)
                ropeTime=.003f
            }
        }
        if(ropeTime>0f){
            ropeTime+=dt
            lastImpact?.let{
                val pulse=(ropeTime/.28f).coerceIn(0f,1f)
                if(pulse<1f){
                    val at=ropeContact
                    val normal=yaw((at-m.head).angle())
                    prop("rush_orbit","bounce").place(at,normal*bank(pulse),.11f+pulse*.45f)
                }
            }
            if(ropeTime>.76f)ropeTime=0f
        }
        lastAir=fly
        chest=skyPosition(f,target,hadPose,dt)
        groundRot=yaw((chest-m.head).angle())
        gloveAxis=groundRot.rotateVector(V(0f,0f,-1f))
        gloveOffset=if((active || phase==Phase.FINISH) && fly<=0f)
            RingReach.offset(V.dot(chest-m.head,gloveAxis),m.reach,f.foe,size) else 0f
        chestRot=if(skyAmount>0f)groundRot*pitch(AirBarrage.PITCH*skyAmount) else groundRot
        // Rotate about the airborne chest, not about the fighter's feet.
        val onMat=chest-chestRot.rotateVector(V.UP*(height*scale))
        if(OrbitDefeat.active(f)){
            orbitDefeat.draw(f,V(onMat.x,g.floor+.012f*scale,onMat.z),groundRot,scale)
            if(OrbitDefeat.replaces(f))return
        }
        val rot=when{
            impact && f.allRings->bank(min(1f,ko/RingFinisher.BREAK_SCENE)*5.54f)*pitch(ko*3.1f)
            impact->{
                val touch=finalShot?.contact?:.2f
                val spin=((ko-touch)/(RingFinisher.LAND-touch)).coerceIn(0f,1f)*6.283185f
                bank(spin)*pitch(.24f*sin(spin))
            }
            intro->yaw(0f)
            else->bank(sin(flight*3.14f)*.37f*side)
        }
        val turn=chestRot*rot*yaw(inertia.spin)*pitch(inertia.tilt)
        val center=V.UP*((if(f.foe==4).534f else .782f)*scale)
        val tumble=if(impact)chestRot.rotateVector(center)-turn.rotateVector(center) else V.ZERO
        // Displace only the visible rig. Neither the tracked origin, the
        // dodge baseline nor the reachable post-cast target rides the altar.
        val backstep=f.surge?.takeIf{it.retreating}
        if(retreatOwner!==backstep){
            retreatOwner=backstep
            retreatLanded=false
            if(backstep!=null){
                retreatStart=if(hadPose)rig.root.tf.position else onMat
                retreatTurn=if(hadPose)rig.root.tf.quaternion else turn
            }
        }
        val shrine=f.surge?.takeIf{it.kind==TrailBoss.RIFT && !it.retreating}?.let{
            surgeArt.shrine(it,m.head,chest,chestRot,size)
        }
        val feet=onMat+tumble+lateral(0f,inertia.rise,-inertia.depth)*scale
        val stepBack=SurgePose.stageShift(f.surge,chestRot,size)
        val merchantSize=if(f.masterEntering)trailScene.landMaster(f,rig,feet,turn,size) else {
            if(shrine!=null)rig.root.place(shrine.feet,shrine.rotation,shrine.size)
            else rig.root.place(feet,turn,size)
            size
        }
        val twin=intro && f.level==21
        val action=when{
            f.surge!=null->"idle"
            intro->"intro"
            impact->"ko"
            OrbitDefeat.active(f)->"idle"
            phase==Phase.VICTORY->if(f.won)"stun" else "laugh"
            flight>.02f || phase==Phase.BARRAGE && f.barrageRising->"fly"
            f.taunting->"taunt"
            active && f.windmillBeat in 0..3 -> "windmill"
            f.rikaAssist->"assist"
            f.guard!=Guard.NONE->if(hug)"hug" else "punch"
            f.guarding||f.transforming->"guard"
            f.counter>0 || barrage || f.follow!=Follow.NONE || f.enemyDazed->"stun"
            hit<.30f&&!wasBlocked->"hit"
            else->"idle"
        }
        val p=when(action){"hit"->hit/.39f;"intro"->u/f.bout.intro;"ko"->ko
            "fly"->if(phase==Phase.BARRAGE)f.barrageRise else flight
            else->progress}
        rig.coverage=f.guardPart
        rig.feint=if(f.fakeRetreat).68f+.26f*sin(17f*animTime) else 0f
        rig.brace=if(f.armored)1f-progress else 0f
        rig.pressure=progress
        rig.stride=if(canMove && !f.fakeRetreat)sin(animTime*(if(f.retreating)11f else 5.6f))*min(1f,abs(f.distance)*4.3f+abs(f.side)*3f) else 0f
        armorDamage(f,dt)
        rig.equip(f.level,if(f.armorExposed)0 else f.armor,f.bout.armor)
        val form=if(twin && u>=7.5f && u<11.67f)11 else f.foe
        val reachScale=guardScale
        val strikeMark=if(action=="windmill"){
            val edge=if(f.guard==Guard.FRONT)0f else .2f*sign
            m.head+lateral(edge*reachScale,-.083f*reachScale,-.51f*m.reach-.075f)
        }else null
        rig.battle(f,clash,g.rare,f.freeBoss==null && g.book.lastLevel==f.level && g.book.previous)
        rig.pose(form,animTime,action,p,sign,if(clash<.36f)1f else f.hitPower*.34f,f.level,f.hitPart.name,
            f.windmillBeat,strikeMark)
        if(f.trail?.master==true)trailScene.drawMasterFight(f,rig,merchantSize)
        // pose() has cached the reachable striking surfaces. Move only the
        // rendered root now. The live index socket reads this final transform.
        val portrait=SurgeFinish.portrait(f.surge)
        val visualShift=SurgeFinish.shift(stepBack,chestRot,size,portrait)
        val visualSize=size*SurgeFinish.zoom(portrait)
        if(backstep!=null){
            // Ease the world-space follow-through as well as the local joints.
            // Never interpolate across a tracking discontinuity or room reset.
            val mix=if((feet-retreatStart).length()>.93f)1f else SurgeRetreat.recover(backstep)
            val landing=retreatStart+(feet-retreatStart)*mix+visualShift
            rig.root.place(landing,Quat.nlerp(retreatTurn,turn,mix),visualSize)
            if(!retreatLanded && backstep.retreatAge>=SurgeRetreat.PLANT && dt>0f){
                retreatLanded=true
                landingAt=landing+chestRot.rotateVector(V(-.21f*SurgeRetreat.side(backstep),.022f,.04f)*size)
                landingAge=0f
                landingForce=.62f
                particles.emit(landingAt,V.UP,Burst.LAND,when(backstep.kind){
                    TrailBoss.ORBIT->Tint.AQUA
                    TrailBoss.RIFT->Tint.RED
                    TrailBoss.ECHO->Tint.VIOLET
                })
                g.audio.play("boom",.23f,.79f)
            }
        }else if(shrine==null && visualShift!=V.ZERO)rig.root.place(feet+visualShift,turn,visualSize)
        // A landing is a single authored contact, not a timer loop. Freeze
        // the dust and expanding floor ring at that point as the body rebounds.
        if(intro && rig.entryImpact>0f){
            landingAt=V(onMat.x,max(g.floor,onMat.y)+.026f,onMat.z)+lateral(rig.entrySide*size,0f,0f)
            landingForce=rig.entryImpact
            landingAge=0f
            particles.emit(landingAt,V.UP,Burst.LAND,when(f.bout.form){
                2,6,10 -> Tint.AQUA
                3,7,11 -> Tint.VIOLET
                1,5,9 -> Tint.GOLD
                else -> Tint.PEARL
            })
            g.audio.play("boing",.15f+.28f*landingForce,1.18f-.43f*landingForce)
        }
        if(landingAge<.32f){
            val t=landingAge/.32f
            val ripple=prop("rush_orbit","entryLand")
            val r=(.12f+(.21f+.18f*landingForce)*sqrt(t))*size
            ripple.place(landingAt,groundRot*pitch(-HALF))
            ripple.resize(r,r,.05f*tail(t))
            landingAge+=dt
        }
        if(f.bossLogic?.kind==TrailBoss.ECHO && m.headValid)
            rika.draw(f,m.head,chest+visualShift+V.UP*(height*(visualSize-size)),chestRot,visualSize,animTime,dt)
        if(active || phase==Phase.FINISH){
            val head=surface(Part.HEAD)-m.head
            val aiming=f.readPart==Part.HEAD || f.ring==Part.HEAD || f.opening==Part.HEAD ||
                f.rushPreview==Part.HEAD
            val edge=head.y+(if(aiming).15f else .079f)*size
            val rise=(edge/(V.dot(head,gloveAxis)-.053f*size).coerceAtLeast(.24f)+.102f).coerceIn(.43f,.55f)
            // Follow the silhouette, never a one-frame recoil or dent.
            ribbonSlope=if(!hadPose)rise else ribbonSlope+(rise-ribbonSlope)*(1f-exp(-dt*7f))
        }
        if(action!="windmill")swingSpark=-1
        if(action=="windmill" && progress in .48f.. .975f)rig.windmillWrist?.let { wrist ->
            val sweep=(progress-.48f)/.495f
            val angle=when(f.windmillBeat){
                2 -> HALF-.31f+.46f*sweep
                3 -> -HALF+.31f-.46f*sweep
                else -> sign*(.71f-.97f*sweep)
            }
            val sweepRadius=.254f*size*sin(3.14159f*sweep)
            if(sweepRadius>.003f)prop("guide_sweep","windmill").place(
                wrist+lateral(0f,0f,-.035f),chestRot*bank(angle)*yaw(sign*.28f),sweepRadius)
            if(swingSpark!=f.windmillBeat && sweep>.35f){
                swingSpark=f.windmillBeat
                particles.emit(wrist,lateral(-cos(angle),-sin(angle),-.27f),Burst.QUICK,
                    if(f.windmillBeat==3)Tint.GOLD else Tint.VIOLET)
            }
        }
        if(twin)conjunction(u,dt)
        if(twin && u in 7.5f..11.67f){
            val merge=(u-7.5f)/4.17f
            val at=chest+lateral(0f,.25f,-.65f)
            prop("violet","twinOrbit").place(at,chestRot*bank(-u*1.17f),
                (.16f+.97f*sin(merge*3.14159f))*size)
        }
        if(active && f.surge==null && (live || demo))react(f,dt)
        if(active && live && f.surge==null && !f.rikaAssist && f.moodVisible && f.mood!=Mood.NORMAL)moodArt(f)
        val free=active && live && f.surge==null && flight<=0f && f.follow==Follow.NONE && !f.transforming &&
            !f.domain && !f.rescue && f.breach<=0f && !f.ultimateCharging && !f.restoringGuard
        if(f.trail!=null)equipment.rival(f,dt,free,rig,struckAt,chestRot,size)
        if(free && !f.rikaAssist){
            if(f.guard!=Guard.NONE && f.qte>0f){
                styleArt.draw(f,rig,m.head,chestRot,size,progress)
            }else if(f.armor>0 && f.readRing==null && !f.armorExposed && !f.armored &&
                !f.guarding && f.counter<=0f && !f.taunting && !f.canDash && !f.fakeRetreat){
                val plate=f.bout.base
                equipment.plate(f,plate,surface(plate),chestRot,size,animTime,hit)
            }
        }
        val shadowFloor=if(intro)max(g.floor,onMat.y) else g.floor
        val shadowAt=if(shrine!=null) V(shrine.feet.x,shadowFloor+.005f,shrine.feet.z)
            else if(castStage)onMat+stepBack+V.UP*.008f
            else if(stepBack!=V.ZERO)V(chest.x,shadowFloor+.005f,chest.z)+stepBack
            else V(chest.x,shadowFloor+.005f,chest.z)+lateral(if(intro)rig.entrySide*size else 0f,0f,0f)
        val shadowSize=if(intro)1f-rig.entryLift.coerceIn(0f,.5f)*.62f else 1f-.40f*skyAmount
        if(shrine==null || shrine.opening<=0f)prop("shadow").place(shadowAt,groundRot,size*shadowSize)
        // The raised play plane has a small, visible foot contact of its own.
        // Keep the real landing shadow below it during a throw or take-off.
        if(shrine==null && !castStage && !impact && phase!=Phase.VICTORY && floorY>g.floor+.055f && fly<=0f && skyAmount<.99f){
            val pad=flat.v(centerY-height*scale-.009f+min(0f,pop))+stepBack
            val k=size*(1f-skyAmount)
            prop("shadow","stance").place(pad,groundRot,k)
            val rim=prop("floor","stance")
            rim.place(pad,groundRot)
            rim.resize(.36f*k,.29f*k,.23f*k)
        }
        skyMark=null;skyIndex=-1
        f.surge?.takeIf{active}?.let{s->
            if(!s.retreating && (live || m.headValid))
                surgeArt.draw(s,m.head,chest,chestRot,size,rig.palm(-1),rig.palm(1),rika.palm,
                    when(s.kind){
                        TrailBoss.ECHO->rig.echoTip()
                        TrailBoss.ORBIT->rig.orbitTip(s.age)
                        else->null
                    },castStage)
            gloves(f,live)
            return
        }
        val reading=f.readRing
        if(phase==Phase.BARRAGE){
            if(live){
                liftCue(f)
                if(f.barrageRising)f.barragePreview?.let{rushTarget(f,it,air=true,preview=true)}
                else f.ring?.let{rushTarget(f,it,air=true,preview=false)}
            }
        }else if(active && f.follow==Follow.RUSH){
            if((live || demo) && flight<=0f && f.canDefend && !f.rescue){
                if(f.followReady || f.rushComplete)f.ring?.let{rushTarget(f,it,air=false,preview=false)}
                else f.rushPreview?.let{rushTarget(f,it,air=false,preview=true)}
            }
        }else if(reading!=null){
            // A typed warning owns the beat. Never fall through to an old
            // gold opening or a conflicting shield during tracking recovery.
            if(live && active && f.qte>0f && f.canDefend && flight<=0f &&
                f.follow==Follow.NONE && !f.restoringGuard)readGuide(f,reading)
        }else if(phase==Phase.FINISH && live)finishTarget(f)
        else if((active||barrage) && (live || demo)){
            val follow=f.follow!=Follow.NONE
            val hittable=flight<=0f && f.canDefend && !f.rescue && !(f.transforming && f.level==21)
            val o=if(hittable)f.ring?:f.opening else null
            val example=if(live && hittable && active && !follow && f.guard==Guard.NONE) tutorialTarget(f) else null
            val weak=f.weak
            // Keep the centre on the measured socket. On the flanks the
            // outside edge follows the skin instead of disappearing into it.
            fun guideFacing(part:Part):Quat=when(part){
                Part.LEFT->chestRot*yaw(-.42f)
                Part.RIGHT->chestRot*yaw(.42f)
                Part.BELLY->chestRot*pitch(-.19f)
                else->chestRot
            }
            val focus=if(live && hittable && active && !follow && o==null && example==null)f.weakPhaseTarget else null
            if(focus!=null){
                val face=guideFacing(focus)
                val pos=surface(focus)+lateral(0f,0f,.085f*size)
                val radius=(.116f+.006f*sin(animTime*6f))*size
                val key="weakOpening$focus"
                if(props["guide_window"]?.get(key)?.frame!=propFrame-1L)
                    particles.emit(pos+face.rotateVector(V(0f,radius,0f)),V.UP,Burst.CHARGE,Tint.GOLD)
                prop("guide_window",key).place(pos,face*bank(animTime*1.58f),radius)
                prop("gempearl","weakCentre").place(pos,face*bank(-animTime*1.25f),.33f*size)
                prop("gold","weakCentreRim").place(pos,face,.038f*size)
            }else if(live && hittable && active && !follow && weak!=null && weak!=o && weak!=example &&
                f.guard==Guard.NONE && f.counter<=0f && f.breach<=0f && !f.transforming &&
                !f.canDash && !f.fakeRetreat){
                val at=surface(weak)+lateral(0f,0f,.047f)
                prop("guide_weak").place(at,guideFacing(weak)*yaw(.16f*sin(animTime*3.5f)),
                    (.054f+.003f*sin(animTime*5.6f))*size)
            }
            f.comboAim?.takeIf{focus==null}?.let{bonus->
                if(live && hittable && active && o!=bonus && example!=bonus &&
                    !f.blocks(bonus) && f.guard==Guard.NONE && f.breach<=0f &&
                    !f.transforming && !f.canDash && !f.fakeRetreat){
                    val at=surface(bonus)+lateral(0f,0f,.064f)
                    val width=(.115f+.010f*sin(animTime*7.8f))*size
                    val face=guideFacing(bonus)
                    // Open-sided brackets leave room for a concurrent diamond.
                    if(props["guide_pair"]?.get("bonus")?.frame!=propFrame-1L)
                        particles.emit(at+face.rotateVector(V(0f,width*.6f,0f)),V.UP,Burst.CHARGE,Tint.GOLD)
                    prop("guide_pair","bonus").place(at,face,width)
                }
            }
            if(f.armored && active && !follow){
                val radius=.605f*size*(1f+.024f*sin(9f*animTime))
                prop("guide_shell").place(chest+lateral(0f,-.19f,-.01f),
                    chestRot*yaw(.12f*sin(animTime*2.6f))*bank(-animTime*1.36f),radius)
            }
            if(f.guarding && !follow && f.guardPart!=null){
                val guarded=f.guardPart!!
                val mark=surface(guarded)+lateral(0f,0f,.175f*size)
                prop("guide_ward").place(mark,guideFacing(guarded)*yaw(.19f*sin(4f*animTime)),.087f*size)
            }
            if(hittable && f.follow==Follow.TARGET && f.followReady){
                fun onBody(t:Float)=targetPoint(f,t)
                val mark=onBody(f.targetT)
                for(i in 0..8){
                    val t=i/8f
                    val dot=onBody(t)
                    if((mark-dot).length()>.112f*size)
                        prop("gempearl","route$i").place(dot,chestRot,.216f*size)
                }
                // Tail positions follow the same eased path as the target itself.
                val elapsed=acos((1f-2f*f.targetT).coerceIn(-1f,1f))
                for(i in 1..4){
                    val back=elapsed-i*.169f
                    if(back<=0f)break
                    val t=(1f-cos(back))*.5f
                    val spark=onBody(t)
                    if((mark-spark).length()>.043f*size)
                        prop("guide_spark","trail$i").place(spark,chestRot*bank(animTime*6f+i),
                            (.026f-.0045f*i)*size)
                }
                val heat=max(m.leftCharge,m.rightCharge).coerceIn(0f,1f)
                val facingTarget=chestRot*yaw(.15f*sin(animTime*3f))
                prop("guide_core","moving").place(mark,facingTarget*bank(animTime*2.2f),.102f*size)
                prop("rush_orbit","tracking").place(mark,facingTarget*bank(-animTime*3.4f),
                    (.155f-.030f*heat)*size)
            }else if(o!=null && (!follow||f.followReady)){
                val life=f.openingFraction
                val seam=f.crack==o
                val pos=surface(o)+lateral(0f,0f,if(seam).14f else .057f)
                val face=guideFacing(o)
                if(seam){
                    val spread=.158f+.009f*cos(animTime*7.1f)
                    prop("guide_pair","seam").place(pos,face*bank(.7854f),spread*size)
                }
                val radius=if(example==o).096f*size else (.066f+.031f*life)*size
                val spin=animTime*2.6f
                // Emit only once per new opening. Keep the countdown radius
                // independent of the moving sparks, including during hit-stop.
                val key=o.name
                if(props["guide_window"]?.get(key)?.frame!=propFrame-1L)
                    particles.emit(pos+face.rotateVector(V(0f,radius,0f)),V.UP,Burst.CHARGE,Tint.GOLD)
                prop("guide_window",key).place(pos,face*bank(spin),radius)
                if(g.book.helper)prop("rush_orbit","helper").place(pos,face*bank(-spin),radius+.032f*size)
            }
            if(active && f.guard!=Guard.NONE)defenseGuide(f,progress,sign)
            else if(live && hittable && active && focus==null)strikeGuide(f,example,o)
        }
        if(!barrage && reading==null && live && flight<=0f && f.canDefend && f.guard==Guard.NONE &&
            (f.follow==Follow.NONE || f.followReady))m.touchPart?.let{part->
            val glow=surface(part)+lateral(if(m.touchLeft)-.01f else .01f,0f,.028f)
            prop("rush_lock","contact").place(glow,chestRot*bank(-animTime*2.6f),.049f*size)
        }
        if(!particles.available && !impact && f.hitId>0 && hit<.27f)contactFallback(f)
        if(debris<.61f){
            debris+=dt
            for(i in 0..9){
                val a=i*2.4f;val t=debris
                prop("chip","metal$i").place(brokenAt+lateral(cos(a)*t,.95f*sin(a)*t-3.8f*t*t,.05f+t*(.12f+.021f*i)),chestRot*bank(a+t*11)*pitch(t*7f),1.05f-t)
            }
        }
        if(impact){
            val shock=(u/.71f).coerceIn(0f,1f)
            val level=f.finisherPower.coerceAtMost(2.6f)
            if(shock<1f && !particles.available)
                fx(chest,shock,level*1.62f,if(f.allRings)"gold" else "pearl")
            val strikeTime=if(f.allRings)RingFinisher.BREAK_SCENE else RingFinisher.LAND
            val shockAge=((ko-strikeTime)/(1f-strikeTime)).coerceIn(0f,1f)
            if(shockAge>0f && !f.allRings)
                prop("floor","shock").place(onMat.flat()+V.UP*(g.floor+.04f),facing,sqrt(shockAge)*4.1f)
        }
        regalia.draw(f,g.wornSoulGlove==SoulGlove.LEGEND,chest,chestRot,size,dt)
        if(!intro && phase!=Phase.VICTORY)gloves(f,live)
    }
    fun draw(dt:Float){
        val p=g.page;val f=g.fight
        propFrame++
        powerGlow.begin()
        particles.tick(dt)
        if(g.page==Page.ALBUM){
            val view=g.gallery.state.value
            selectPreview(if(view.source)0 else view.form)
            val step=if(view.slow)dt*.25f else dt
            albumAngle+=(view.angle.radians-albumAngle)*(1f-exp(-10f*dt))
            if(albumTime<.119f&&albumTime+step>=.119f)g.audio.play("boing",.43f,1.25f-albumPower*.48f)
            albumTime+=step
            albumClock+=step
            demoBody.tick(step)
            if(demoHits>0 && albumTime>=.225f){
                val left=demoHits-1
                preview(if(demoHits==2)Part.LEFT else Part.RIGHT,demoHits==1)
                demoHits=left
            }
        }else if(albumForm!=0)selectPreview(0)
        touchLock-=dt
        val play=p==Page.PLAY&&f!=null
        g.audio.surge(if(play && m.headValid && f?.paused==false && !f.resuming) f.surge else null)
        if(!play || !m.headValid || f?.bossLogic?.kind!=TrailBoss.ECHO)rika.hide()
        val showActor=play || p==Page.WAKE || p==Page.HOME || inMirror ||
            p==Page.ENDING && g.stage==0 || p==Page.ALBUM
        val comparing=p==Page.ALBUM && g.gallery.state.value.source
        if(glassPrepared && !inMirror)lookingGlass.hide()
        rig.root.show(trailScene.actorVisible || showActor&&!comparing&&!inMirror&&!(play && OrbitDefeat.replaces(f)))
        reference?.show(comparing)
        val located=g.scanned && m.headValid
        val cinema=located && g.book.immersive
        // Swap the entire virtual venue in one frame. In passthrough with
        // cinematic environments off, retain the room and its boundary.
        // The backstep belongs to the current arena. Hold its floor, ropes and
        // horizon until the leading foot has actually landed.
        val staged=f?.surge?.retreating==false
        val castStage=play && located && !m.trialActive && (g.immersive || cinema) &&
            f?.phase==Phase.FIGHT && staged
        val domain=!castStage && play&&(f!!.domain||f.aura>0f)&&cinema
        val isVR=!castStage && cinema && (play && (f!!.rescueCounter || f.phase==Phase.INTRO ||
            staged && !g.immersive && !m.trialActive ||
            f.phase==Phase.BARRAGE || f.phase==Phase.FINISH || f.phase==Phase.IMPACT) ||
            p==Page.WAKE && g.age>2f && g.age<15f || p==Page.ENDING && g.stage==0 && g.age<.95f)
        val inHall=g.immersive && located && !isVR && !domain && !castStage
        // Keep the horizon world-locked even during a finisher or the domain.
        val origin=roomOrigin+V.UP*(g.floor-if(inHall).015f else .024f)
        val scene=scenery.display(inHall,isVR,domain,origin,roomFacing,eye,facing,frogPos,plan,::prop)
        if(scene!=null && !domain && (inHall && g.activeStyle==2 || isVR && play && f!!.level in listOf(6,17))){
            val travel=scenery.sceneTime*4.07f%3.73f
            // Rain streaks start at r=3.10 m, including slant they stay beyond 3.04 m.
            val extent=scenery.rainScale
            for(j in 0..2)prop("rain","rain$j").apply{
                place(origin+V.UP*(3.73f*j-travel),roomFacing)
                resize(extent,1f,extent)
            }
        }
        if(play)combat(f!!,if(f.paused || f.resuming || f.canSkip)0f else dt,castStage)
        else if(showActor)house()
        hitDigits.draw(if(play && m.headValid)f else null,m.head,dt)
        val extendedStage=castStage || (inHall || isVR || domain) && play && staged
        if(!extendedStage && (play||p==Page.READY&&!m.trialActive||p==Page.CALIBRATE||p==Page.WAKE))ropes()
        if(p==Page.CALIBRATE||p==Page.READY||p==Page.ENDING)gloves(null)
        if(!play && p!=Page.CALIBRATE && p!=Page.READY && p!=Page.ENDING){
            if(m.leftOnKey)m.left?.let{hand->m.leftPointer?.let{index("menuL",hand,it)}}
            if(m.rightOnKey)m.right?.let{hand->m.rightPointer?.let{index("menuR",hand,it)}}
        }
        if(p==Page.ENDING && g.age<1.45f && g.stage==0 ||
            play && f!!.phase==Phase.IMPACT && f.allRings && !f.firstSecretWin && f.phaseTime>1.128f){
            val d=if(play)f!!.phaseTime-1.128f else g.age
            for(i in 0..23){
                val a=.262f*i
                val pos=relative(cos(a)*d*2.1f,-.18f+sin(a)*1.58f*d-d*d*.5f,-1.34f-d)
                val shard=prop("tile","shard$i")
                shard.place(eye+pos,facing*bank(a+d*5f)*yaw(d*4+i))
                shard.resize(.021f,.068f+(i%4)*.042f,.12f)
            }
        }
        powerGlow.finish(g.time)
        // Turning towards a side rail must not bring the map in front of
        // the hand just as the user is about to pinch.
        if(trailScene.heldIndex>=0 || g.masterAngry || p==Page.SCAN && (walk.busy || walk.gaze.pick!=null))recenterTime=0f
        else if(!play && !inMirror && m.headValid){
            val d=V.dot(m.look,relative(0f,0f,-1f))
            val walked=(eye.flat()-m.head.flat()).length()>.56f
            // Looking at a far-side loadout card must not recenter the menu
            // under the finger or pull it across the world-locked counter.
            val turningAway=if(g.showTrailGear)d<-.11f else d<.36f
            recenterTime=if(turningAway||walked)recenterTime+dt else 0f
            if(recenterTime>(if(walked).38f else 1.35f))center()
        }
        layout(dt)
        // The scan panel routes both the trigger and the pinch in layout().
        // Draw the edited perimeter, handle and beam from the same sample.
        if(p==Page.SCAN && g.page==Page.SCAN)ropes()
        // The foot panel is shared with Pause. Use this frame's actual key
        // surface, and clear progress if the page, tracking or action changes.
        val assist=g.page==p && !g.loading && g.error.isEmpty() && m.headValid &&
            (g.endingAssist || play && f?.allowAuto==true && g.fight===f)
        dwell=keys.dwell(dt,assist)
        for(i in previousProps.indices){
            val entry=previousProps[i]
            if(entry.frame!=propFrame)entry.node.show(false)
        }
        val old=previousProps
        previousProps=shownProps
        shownProps=old
        old.clear()
    }
}
