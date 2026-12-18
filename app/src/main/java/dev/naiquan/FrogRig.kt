package dev.naiquan

import android.util.Log
import com.pico.spatial.core.ecs.BlendShapeControllerComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.SkeletonPoseComponent
import com.pico.spatial.core.math.Transform
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as Vec
import dev.naiquan.FrogActing.Hands
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.*

/**
 * One player-facing, metre-scale puppet in its own local space. The parent controls
 * floor placement, calibration and trajectories. No animation changes the camera.
 * The GLBs share the same joint convention (local ±X along each arm) and six
 * volume-compensated soft-body displacement targets. Shape IDs follow the art book.
 */
class FrogRig {
    val root = Entity()
    var mirrorLeft: Vec? = null
    var mirrorRight: Vec? = null
    var mirrorLeftClosed=false
    var mirrorRightClosed=false
    internal var mirrorLeftPaw:MirrorPaw?=null
    internal var mirrorRightPaw:MirrorPaw?=null
    var pointAt:Vec?=null
    var pointLeft=false
    var pointingWrist:Vec?=null
        private set
    var fistAt:Vec?=null
    var windmillWrist:Vec?=null
        private set
    private var swingBeat = -1
    private var swingRelease = 0f
    private var swingOverlap = 0f
    private var swingMark: Vec? = null
    var headYaw = 0f
    var headPitch = 0f
    var headRoll = 0f
    var awake=0f
    internal var legs=MirrorLegs.rest
    internal var mirrorSquat=0f
    internal var expression:MirrorExpression?=null
    private val neutralFace=MirrorExpression()
    private val portrait=MirrorFacePose()
    private val acting=FrogActing()
    private var interruptedCast:BossSurge?=null
    private var interruptedBody=Vec.ZERO
    private var interruptedScale=Vec.ONE
    private var interruptedTurn=Quat(0f,0f,0f,1f)
    internal val entrySide get()=acting.x
    internal val entryLift get()=max(0f,acting.lift)
    internal val entryImpact get()=acting.entry.impact
    internal val moodRhythm get()=acting.rhythm
    internal var moodBreathing=false; private set
    internal var moodTensed=false; private set
    private var nextFight:Fight?=null
    internal fun battle(f:Fight,clash:Float,rare:Boolean,previousWin:Boolean){
        nextFight=f
        acting.battle(f,clash,rare,previousWin)
    }

    private val forms = arrayOfNulls<Puppet>(13)
    private var current: Puppet? = null
    private var trail: TrailPuppet? = null

    private val tissue = SoftTissue()
    private val weights=FloatArray(6)
    private val locations=Array(Part.entries.size){Vec.ZERO}
    private val localTargets=Array(Part.entries.size){Vec.ZERO}
    private var armour: FittedKit?=null
    private var kitLevel=-1
    private var kitPart:Part?=null
    private var equipped=false
    var coverage: Part?=null
    var feint=0f
    var brace=0f
    var stride=0f
    var pressure=0f
    private var previousTime=0f
    private var overlapping=false
    fun eyeLocation(side:Int):Vec?{
        val frog=current?:return null
        return worldPoint(frog,frog.eye(side)?:return null)
    }
    internal fun orbitFacing()=current?.base?.let { root.tr.quaternion*it.quaternion }
    internal fun wrist(side:Int):Vec?{
        val frog=current?:return null
        val arm=frog.arms.getOrNull(if(side<0)0 else 1)?:return null
        return worldPoint(frog,arm.wrist)
    }
    internal fun palm(side:Int):Vec?{
        val frog=current?:return null
        val arm=frog.arms.getOrNull(if(side<0)0 else 1)?:return null
        return worldPoint(frog,arm.palm)
    }
    internal fun echoTip():Vec?{
        val frog=current?:return null
        val hand=frog.arms.firstOrNull()?:return null
        return worldPoint(frog,hand.indexTip)
    }
    internal fun orbitTip(t:Float):Vec?{
        val frog=current?:return null
        val hand=frog.arms.firstOrNull()?:return null
        return worldPoint(frog,hand.orbitTip(t))
    }
    private fun worldPoint(frog:Puppet,point:Vec):Vec{
        val tr=root.tr;val b=frog.base
        val local=b.position+b.quaternion.rotateVector(point*b.scaleVector)
        return tr.position+tr.quaternion.rotateVector(local*tr.scaleVector)
    }
    private var lastForm=-1
    fun surface(p:Part): Vec?=if(current==null)null else locations[p.ordinal]
    internal suspend fun suit(bout:Bout,boss:TrailBoss?=null){
        val part=bout.base.takeIf { bout.armor>0 }
        if(kitLevel==bout.id && kitPart==part && trail?.kind==boss)return
        val costume=boss?.let{TrailPuppet.load(root,bout.form,it)}
        val next=try{
            if(bout.armor>0) {
                val parent=costume?.puppet?.model ?: requireNotNull(forms[bout.form]).model
                val suffix=if(bout.base==Campaign[bout.id].base)"" else "alt"
                val model=Entity.loadSuspend("asset://arena/kit${bout.id}$suffix.glb")
                model.enabled=false
                parent.addChild(model)
                FittedKit(model,bout.form)
            }else null
        }catch(e:Throwable){
            costume?.puppet?.model?.destroy()
            throw e
        }
        armour?.root?.destroy()
        trail?.let{
            if(current===it.puppet)current=null
            it.puppet.model.destroy()
        }
        trail=costume
        armour=next
        kitLevel=bout.id
        kitPart=part
    }
    fun equip(level:Int,remaining:Int,total:Int){
        equipped=level==kitLevel && armour!=null && remaining>0
        armour?.wear(if(equipped)remaining else 0,total)
    }
    private fun updateSurface(frog:Puppet,lift:Float=0f){
        val r=root.tr
        val b=frog.base
        val origin=r.position;val facing=r.quaternion;val scale=r.scaleVector
        val p=b.position;val q=b.quaternion;val stretch=b.scaleVector
        for(zone in Part.entries){
            val a=FrogProfiles.socket(frog.form,zone)
            var x=a[0];var y=a[1];var z=a[2]
            for(i in weights.indices){
                x+=a[3+i*3]*weights[i]; y+=a[4+i*3]*weights[i]; z+=a[5+i*3]*weights[i]
            }
            if(equipped && kitPart==zone)z+=.023f
            if(zone!=Part.CHEST && zone!=Part.HEAD)y-=lift
            val point=Vec(x,y,z)
            localTargets[zone.ordinal]=point
            locations[zone.ordinal]=origin+facing.rotateVector((p+q.rotateVector(point*stretch))*scale)
        }
    }
    fun relax() = tissue.clear()

    /** Call once per confirmed contact. Power 0..1. A missed punch adds no impulse. */
    fun impact(zone: String, power: Float, side: Int, exaggerate:Boolean=power>=.68f) {
        tissue.contact(zone,power,side,exaggerate)
    }

    /** Pass the actual strike at contact time. Several can arrive before pose(). */
    fun impact(zone:String, power:Float, side:Int, exaggerate:Boolean, punch:Punch,
               charged:Boolean=punch==Punch.CHARGE) {
        tissue.contact(zone,power,side,exaggerate,punch,charged)
    }

    suspend fun prepare(indices: IntRange) {
        // Keep loading bounded on mobile. Never instantiate models during a combo.
        for (group in indices.chunked(2)) coroutineScope {
            for (index in group) if (forms[index] == null) launch {
                val model = Entity.loadSuspend("asset://frog/$index.glb")
                root.addChild(model)
                forms[index] = Puppet(index, model)
                model.enabled = false
            }
        }
        // The lobby fighter has no sculpted finger-heart of its own. Copy
        // the two matching meshes once, after the heart form has loaded.
        forms[5]?.let { forms[1]?.borrowHeart(it) }
        if (current == null) pose(1, 0f)
    }

    /**
     * Time is in seconds, progress is action-local in [0,1]. The hug and punch
     * arrive at progress 1. Negative side is the player's left.
     */
    fun pose(form: Int, time: Float, act: String = "idle", progress: Float = 0f,
             side: Int = 1, power: Float = 1f, level: Int = 0, zone: String = "belly",
             windmillBeat: Int = -1, strikeMark: Vec? = null) {
        val fight=nextFight
        nextFight=null
        moodBreathing=false
        moodTensed=false
        val costume=trail?.takeIf{it.puppet.form==form && it.kind==fight?.bossLogic?.kind}
        val frog = costume?.puppet ?: forms.getOrNull(form) ?: forms[1] ?: return
        // Freeze the live attacking joints, not a new idle pose. The arena may
        // continue to move relative to the headset, so sample every socket.
        if(fight!=null && fight.breach>0f && current===frog){
            updateSurface(frog)
            return
        }
        val merge=level==21 && act=="intro" && form==6 && progress<.5f
        val startMerge=merge && !overlapping
        if(!merge && overlapping)forms[10]?.model?.enabled=false
        overlapping=merge
        if (current !== frog) {
            current?.model?.enabled = false
            current = frog
            frog.model.enabled = true
        }
        // The threshold may interrupt a hook, guard or break pursuit. Start
        // from the last rendered joints once, not the new idle target every
        // frame. Tracking pauses then hold exactly the same pose.
        val retreat=fight?.surge?.takeIf{it.retreating}
        if(interruptedCast!==retreat){
            interruptedCast=retreat
            if(retreat!=null){
                interruptedBody=frog.base.position
                interruptedScale=frog.base.scaleVector
                interruptedTurn=frog.base.quaternion
                for(arm in frog.arms)arm.captureSwingStart()
            }
        }
        val recovery=if(retreat==null)1f else SurgeRetreat.recover(retreat)
        frog.onShownFrame()
        val p = (if(act=="hug" && fight!=null)fight.hugProgress else progress).coerceIn(0f, 1f)
        val s = if (side < 0) -1f else 1f
        val k = frog.form
        val dt=if(lastForm!=k || previousTime>time)1f else time-previousTime
        previousTime=time;lastForm=k
        val lift=if(costume!=null && fight!=null)costume.pose(fight,time,dt) else 0f
        acting.sample(fight,k,act,p,side,time,dt)
        val technique=acting.technique
        val intro = act == "intro"
        val mirror = act == "mirror"
        val flight = act == "fly" || act == "ko"
        val guard = act == "guard"
        // The block is real from its very first frame, before the breathing
        // envelope rises and even if a parry briefly hides the expression.
        val tiredGuard=if(guard && fight?.mood==Mood.WEAK && fight.moodVisible &&
            acting.pose==Hands.REST)fight.guardPart else null
        val low=coverage==Part.BELLY || coverage==Part.LEFT || coverage==Part.RIGHT
        val turn=when(coverage){Part.LEFT->-1f;Part.RIGHT->1f;else->0f}
        val dazed = act == "stun" || fight?.enemyDazed==true
        val laughing = act == "laugh" || act == "taunt" && fight?.tauntPart==Part.BELLY || acting.giggle
        val seat=if(intro)acting.entry.seat else if(act=="sit")1f else 0f
        val sitting = k == 1 && seat>.49f
        val impact = if (act == "hit") power.coerceIn(.12f, 1f) else 0f
        tissue.tick(time)
        val attacking=act=="punch"
        val sideways=attacking && (fight?.guard==Guard.LEFT || fight?.guard==Guard.RIGHT)
        val sweeping=sideways && fight?.dodge==Dodge.DUCK
        val opening=if(fight?.phase==Phase.FIGHT)fight.opening else null
        val flank=opening==Part.LEFT || opening==Part.RIGHT
        // Keep the skin response on every contact. Shorten bulk motion while
        // a telegraph, an interrupt or a timed follow-up must remain readable.
        val give=when{
            fight==null->1f
            attacking || act=="windmill" || act=="hug" || guard || fight.ultimateCharging->.41f
            fight.follow!=Follow.NONE || fight.phase==Phase.BARRAGE || fight.counter>0f->.56f
            else->1f
        }
        val rebound=tissue.compression*give
        val wind = if (act == "punch") wave(p, 0f, .47f, .86f) else 0f
        val strike = if (act == "punch") ramp(p, .54f, 1f) else 0f
        // The camera stays fixed. The body winds up first, then the elbow leads
        // the fist. Keep a short follow-through in the gaps between QTEs.
        windmillWrist = null
        if (act == "windmill" && windmillBeat in 0..3) {
            if (windmillBeat != swingBeat) {
                swingOverlap = if (swingBeat >= 0 && windmillBeat == swingBeat + 1)
                    1f - ramp(swingRelease, 0f, .16f) else 0f
                for (arm in frog.arms) arm.captureSwingStart()
            }
            swingBeat = windmillBeat
            swingMark = strikeMark
            swingRelease = 0f
        } else if (swingBeat >= 0 && act == "idle" && k == 1 && level == 22) {
            swingRelease += dt
            if (swingRelease >= .16f) swingBeat = -1
        } else swingBeat = -1
        val swing = swingBeat >= 0
        val armSide = if (swingBeat == 0 || swingBeat == 2) -1f else 1f
        val swingTime = if (act == "windmill") p else 1f
        val carry = 1f - ramp(swingRelease, 0f, .16f)
        val coil = if (swing) wave(swingTime, 0f, .39f, .79f) else 0f
        val drive = if (swing) ramp(swingTime, .46f, .94f)*carry else 0f
        val pickup = if (swing) 1f - ramp(swingTime, 0f, .27f) else 0f
        val prior = swingOverlap*pickup
        val hug = act == "hug"
        val gather = if (hug) ramp(p, .62f, 1f) else 0f
        val dodge = if (act == "dodge") sin(PI.toFloat()*p) else 0f
        val breath = sin(time*2.57f + k*.32f)
        val giggle = if (laughing) sin(time*24f) else 0f
        val wiggle = if (dazed) sin(time*5.8f)*(if(acting.pose==Hands.BROKEN).22f else 1f) else 0f
        val step = if (intro) acting.entry.step else 0f
        val recoil = if (flight) sin(time*17f) else 0f
        val throwBody = if (technique==2 || technique==3 || technique==4) strike else 0f
        var squash = -.011f*breath + tissue.press*give + .043f*wiggle + .039f*giggle +
            .039f*recoil + .094f*wind + .032f*guard.asFloat() + .17f*throwBody
        var yaw = -.034f*cos(time*1.54f) + s*(wind*.31f - strike*.27f)
        var pitch = .016f*breath + tissue.nod*give + strike*.088f + gather*.092f
        var roll = -.14f*tissue.tilt*give - .184f*s*dodge + .13f*wiggle + .035f*step
        var jump = 0f
        if (swing) {
            val dip = swingBeat == 2
            val smash = swingBeat == 3
            yaw += armSide*(.36f*coil - .27f*(drive-prior))
            roll += armSide*(-.258f*coil + .154f*(drive-prior))
            pitch += prior*(if (smash) -.09f else .058f)
            squash += prior*(if (smash) -.046f else -.022f)
            pitch += when {
                dip -> .22f*coil - .09f*drive
                smash -> -.18f*coil + .235f*drive
                else -> .143f*coil + .058f*drive
            }
            squash += when {
                dip -> .148f*coil - .046f*drive
                smash -> -.045f*coil + .093f*drive
                else -> .083f*coil - .022f*drive
            }
            jump += .046f*coil + .024f*(drive+prior)
        }
        if (laughing) pitch -= .172f + .032f*giggle
        if (technique==3) {
            squash+=wind*.251f-strike*.231f
            // The free spin plus torso wind-up can exceed 120 degrees.
            // During an interrupt expose the requested flank to the player.
            val coilYaw=when(opening){
                null->1.8f
                Part.LEFT->.20f-s*.31f
                Part.RIGHT->-.20f-s*.31f
                else->.56f-s*.31f
            }
            yaw+=wind*coilYaw
        }
        if (technique==2) roll+=s*(wind*.391f-strike*.718f)
        if (technique==4) pitch+=wind*.137f
        if(guard){
            if(tiredGuard!=null){
                // Draw in over the actual guarded side. In particular, a
                // pawless fighter cannot use the last attack's side here.
                pitch+=if(low).081f else if(tiredGuard==Part.HEAD)-.044f else .012f
                yaw+=turn*.149f
                roll-=turn*(if(k in 2..4).153f else .073f)
                if(k==3)squash+=.058f
            }else{
                pitch+=if(low) .145f else -.042f
                yaw+=turn*.24f
                if(k==2)roll+=.24f*(if(turn==0f)s else turn)
                if(k==3){squash+=.146f;yaw+=.57f}
                if(k==4)roll+=s*.135f
            }
        }
        pitch+=brace*.079f-feint*.225f
        roll+=stride*(if(k==2).16f else .036f)
        yaw+=stride*(if(k==3).37f else .059f)
        jump+=abs(stride)*.024f
        if(k==7||k==6)pitch+=pressure*.069f
        if (k==9 && !intro) roll+=.056f
        if (k==1) jump-=.102f*seat
        jump+=acting.lift
        yaw+=acting.yaw
        pitch+=acting.pitch
        roll+=acting.roll
        squash+=acting.press
        if(attacking && opening!=null){
            // Also bound overlapping combo wobble, without touching intros,
            // shape changes or the authored attack of the awakened fighter.
            val extent=if(flank).285f else .72f
            yaw=yaw.coerceIn(-extent,extent)
        }

        if(mirror){
            // These angles are already reflected. Match the export camera's
            // Ry * Rx * Rz convention and discard any lingering combat pose.
            yaw=headYaw.coerceIn(-.86f,.86f)
            pitch=headPitch.coerceIn(-.55f,.76f)
            roll=headRoll.coerceIn(-.60f,.60f)
            squash=1f-MirrorKinematics.bodyHeight(mirrorSquat,pitch,roll,breath)
            portrait.update(expression?:neutralFace,roll,time)
        }

        // Preserve approximate volume when squashed, around a floor-aware pivot.
        val sy = (1f-squash).coerceIn(.45f,1.38f)
        val sx = 1f/sqrt(sy)
        val stance=when{
            mirror -> legs.grounded(mirrorSquat,pitch,roll,sy)
            retreat!=null -> SurgeRetreat.stance(retreat,pitch,roll,sy)
            intro && !sitting && k !in 2..4 -> entranceLegs(acting.entry.foot,pitch,roll,sy)
            else -> MirrorLegs.rest
        }
        val rot = turnY(yaw)*turnX(pitch)*turnZ(roll)
        val pivot = Vec(0f, (if (k==4) .534f else .782f)*sy, 0f)
        val twinOffset=if(merge)-.535f*acting.entry.twin else 0f
        val displacement = if(mirror)Vec.ZERO else Vec(.144f*s*dodge+twinOffset+armSide*(.103f*coil-.054f*(drive-prior))+acting.x+tissue.shift*give,
            jump, .05f*strike-.071f*rebound + .052f*(drive+prior)+acting.z)
        if(merge)forms[10]?.apply{
            if(!model.selfEnabled)model.enabled=true
            if(startMerge)deform(FloatArray(6))
            onShownFrame()
            // The second fighter mirrors the gathering palms, eye focus and
            // weight transfer until the violet model takes over at 7.5 s.
            val tether=acting.entry.twin
            val lean=turnY(.81f*tether)*turnX(pitch)
            base.setPosition(Vec(-twinOffset,jump,-.129f*tether)+pivot-lean.rotateVector(pivot))
            base.setQuaternion(lean)
            base.setScaleVector(Vec(sx,sy,sx))
            face(acting.squint,acting.startle,0f,acting.jaw,false,time,acting.focus)
            for(arm in arms){
                val d=arm.dir
                val draw=if(acting.pose==Hands.GATHER)acting.weight else 0f
                val glow=Vec(d*(.237f-.129f*acting.beat),.901f+.179f*acting.beat,.471f)
                val bend=Vec(d*.453f,glow.y-.189f,.226f)
                arm.step(stance.forSide(d))
                arm.bend(mix(arm.elbow,bend,draw),mix(arm.home,glow,draw),
                    if(draw>.35f)turnY(d*1.54f)*turnZ(-d*.62f) else arm.rest,
                    if(draw>.35f)1 else arm.pose,dt,true,false)
            }
        }
        // Lift the upper shell, cancelling this translation on both hip joints.
        // Do it before rotation so leaning never shears the waist apart sideways.
        val anchor=if(lift>0f)pivot-Vec(0f,lift*sy,0f) else pivot
        val at=displacement + pivot - rot.rotateVector(anchor)
        val bodyScale=Vec(sx, sy, sx)
        frog.base.setPosition(if(recovery<1f)mix(interruptedBody,at,recovery) else at)
        frog.base.setQuaternion(if(recovery<1f)Quat.nlerp(interruptedTurn,rot,recovery) else rot)
        frog.base.setScaleVector(if(recovery<1f)mix(interruptedScale,bodyScale,recovery) else bodyScale)
        // A backed plate disperses a direct punch. The same limited impulse
        // drives the skin, rigid segments, attached lining and surface targets.
        if(mirror)weights.fill(0f)
        else for(i in weights.indices)weights[i]=tissue.weights[i]*(if(equipped && i<5).43f else 1f)
        if(equipped){
            if(costume?.kind==TrailBoss.ORBIT && kitPart!=Part.CHEST && kitPart!=Part.HEAD)
                armour?.root?.tr?.setPosition(Vec(0f,-lift,0f))
            // The body and all attached plates follow one lasting indentation,
            // including the part used by contact detection.
            val channel=when(kitPart){Part.LEFT->1;Part.RIGHT->2;Part.HEAD->3;Part.CHEST->4;else->0}
            weights[channel]=(weights[channel]+(armour?.dent?:0f)).coerceAtMost(.69f)
            armour?.follow(weights)
        }
        frog.deform(weights)
        updateSurface(frog,lift)

        val faceDent=weights[3]
        val eyePhase = (time+.24f*k)%4.31f
        val close = when {
            intro && seat>0f -> .98f*seat
            sitting -> .98f*(1f-ramp(awake,0f,1f))
            act=="ko" -> .98f
            laughing -> .83f+.109f*giggle
            else -> wave(eyePhase,0f,.071f,.14f)
        }
        val shock = max(acting.startle,tissue.expression)
        val open = when {
            laughing -> .84f+.15f*giggle
            feint>.36f -> .27f+.08f*feint
            flight -> .64f
            dazed -> .41f
            else -> max(0f,shock*1.38f-.18f)
        }
        if(mirror)frog.portrait(portrait)
        else {
            // Keep the authored iris colours. Tension and fatigue use only
            // the eye angle, eyelids and lip, including on the dragon.
            val mouth=when {
                fight==null || fight.phase!=Phase.FIGHT || laughing -> BalanceMouth.NORMAL
                acting.fatigue>.07f && shock<.22f -> BalanceMouth.PANTING
                acting.anger>.07f && shock<.22f -> BalanceMouth.STRAINED
                act!="stun" && act!="idle" && act!="hit" -> BalanceMouth.NORMAL
                acting.pose==Hands.BROKEN -> BalanceMouth.HURT
                fight.counter>0f && !fight.rescueCounter -> BalanceMouth.STARTLED
                fight.breakValue>=75f && (acting.strainL>0f || acting.strainR>0f) -> BalanceMouth.STRAINED
                else -> BalanceMouth.NORMAL
            }
            moodBreathing=mouth==BalanceMouth.PANTING
            moodTensed=acting.anger>.07f && mouth==BalanceMouth.STRAINED
            frog.face(max(close,acting.squint),shock,faceDent,max(open,acting.jaw),
                dazed,time,acting.focus,acting.crook,mouth,acting.fatigue,
                if(intro)acting.entry.wink else 0f,fight?.surge)
        }
        if (k == 8) {
            val flap = .157f*sin(time*3.92f)*(1f-.62f*acting.fatigue) +
                .105f*acting.anger*acting.rhythm + if (intro) acting.entry.wing else 0f
            frog.halo?.apply {
                val drop = if (intro) acting.entry.halo else 0f
                at(home+Vec(0f,.025f*breath-.19f*drop,0f))
                rotate(turnX(.159f+.041f*breath)*turnZ(.127f*drop))
            }
            val fold = if (intro) acting.entry.fold else max(guard.asFloat(),.64f*acting.fatigue)
            frog.wingL?.rotate(turnY(.19f+fold*1.19f)*turnZ(-flap))
            frog.wingR?.rotate(turnY(-.19f-fold*1.19f)*turnZ(flap))
        }
        // Check the same deformed surface used by the hit test. Only a free
        // wrist may give way; never move a guard or a two-hand technique.
        val targetPart=when{
            fight==null || mirror || flight || guard || swing || hug || k==4->null
            fight.phase==Phase.BARRAGE->fight.ring
            fight.phase==Phase.FINISH->Part.BELLY
            fight.phase!=Phase.FIGHT->null
            fight.follow!=Follow.NONE->if(fight.followReady)fight.ring else null
            attacking->opening
            else->opening ?: fight.comboAim ?: fight.weak ?: fight.armorPart
        }
        val marker=if(targetPart==null || fight?.blocks(targetPart)==true)null else when(acting.pose){
            Hands.REST,Hands.DARE,Hands.DANCE,Hands.COVER,Hands.COIL,Hands.STEADY->localTargets[targetPart.ordinal]
            else->null
        }
        pointingWrist=null
        for (arm in frog.arms) {
            val a = arm.dir
            val leading = a == s
            val fightHand = if (a<0f) mirrorLeft else mirrorRight
            val elbowHome = arm.elbow
            var elbow = elbowHome + Vec(.009f*a*breath, .012f*breath, .005f*step)
            var hand = arm.home + Vec(.006f*a*breath, .015f*breath, .014f*cos(2.57f*time+a))
            var rotHand = arm.rest
            var fingers = arm.pose
            arm.fold(sitting)
            // Always restore any tucked hip on a skip or a form change.
            arm.step(stance.forSide(a),if(costume?.kind==TrailBoss.ORBIT)lift else 0f)
            when {
                swing -> {
                    val load = ramp(swingTime, 0f, .43f)*carry
                    fingers = 0
                    if (a == armSide) {
                        // Start wide for the hooks, below the belly for the uppercut,
                        // and at full overhead extension for the hammering last beat.
                        val back = when (swingBeat) {
                            2 -> Vec(a*.42f,.651f,.341f)
                            3 -> Vec(a*.39f,1.668f,.11f)
                            else -> Vec(a*.842f,1.161f,.11f)
                        }
                        val crook = when (swingBeat) {
                            2 -> Vec(a*.483f,.704f,.05f)
                            3 -> Vec(a*.478f,1.32f,-.027f)
                            else -> Vec(a*.572f,1.085f,-.067f)
                        }
                        val r=root.tr
                        val mark=swingMark
                        val tip=if(mark==null) Vec(a*.15f,1.24f,.68f) else {
                            val reach=r.quaternion.undo(mark-r.position)/r.scaleVector.x
                            val goal=rot.undo(reach-frog.base.position)
                            Vec((goal.x/sx).coerceIn(-.415f,.415f), (goal.y/sy).coerceIn(1.055f,1.586f),
                                (goal.z/sx).coerceIn(.389f,.776f))
                        }
                        val cut=ramp(swingTime,.555f,.982f)*carry
                        val sweep=4f*cut*(1f-cut)
                        val bow=when(swingBeat){
                            2 -> Vec(-a*.076f,-.12f,.135f)
                            3 -> Vec(a*.08f,.093f,.176f)
                            else -> Vec(a*.122f,.082f,.186f)
                        }
                        hand=mix(mix(hand,back,load),tip,cut)+bow*sweep
                        val mid=Vec(a*.288f+tip.x*.24f,1.02f+(tip.y-1.02f)*.52f,tip.z*.51f)
                        val bend=when(swingBeat){
                            2 -> Vec(a*.061f,-.156f,.026f)
                            3 -> Vec(a*.117f,.161f,.075f)
                            else -> Vec(a*.127f,.021f,.052f)
                        }
                        elbow=mix(mix(elbow,crook,load),mid,drive)+bend*sweep
                        rotHand=turnX(when(swingBeat){2->-.64f;3->.61f;else->.08f}*sweep)*
                            turnZ(-a*(.36f+.982f*cut))
                        val local=frog.base.position+rot.rotateVector(hand*Vec(sx,sy,sx))
                        windmillWrist=r.position+r.quaternion.rotateVector(local*r.scaleVector)
                    } else {
                        // The free arm guards the cheek before whipping back as a counterweight.
                        hand=mix(mix(hand,Vec(a*.256f,1.286f,.323f),load),
                            Vec(a*.693f,.977f,.038f),drive)
                        elbow=mix(mix(elbow,Vec(a*.412f,.961f,.222f),load),
                            Vec(a*.49f,.875f,-.145f),drive)
                        rotHand=turnZ(-a*(.316f+.521f*drive))
                    }
                    if (pickup>0f) {
                        hand=mix(hand,arm.swingHand,pickup)
                        elbow=mix(elbow,arm.swingElbow,pickup)
                    }
                }
                mirror -> {
                    val local=mirrorLocalHand(fightHand,yaw,pitch,roll,sx,sy,displacement)
                    hand=portrait.target(local,a)
                    val paw=if(a<0)mirrorLeftPaw else mirrorRightPaw
                    if(paw!=null){
                        // Only the anchor follows the body transform. Finger directions
                        // have already been reflected into the viewer's mirror plane.
                        val r=root.tr
                        val palm=frog.base.position+rot.rotateVector(hand*frog.base.scaleVector)
                        paw.anchor(r.position+r.quaternion.rotateVector(palm*r.scaleVector),
                            r.quaternion,r.scaleVector)
                        hand=paw.digits.wrist(hand,yaw,pitch,roll,sx,sy)
                        fingers=-1
                    }else{
                        rotHand=turnZ(portrait.turn(a))
                        fingers=if(fightHand!=null && (if(a<0)mirrorLeftClosed else mirrorRightClosed))0 else 1
                    }
                    elbow=portrait.elbow(hand,a)
                }
                act=="invite"->{
                    hand=Vec(a*.475f,.914f+.031f*breath,.301f)
                    elbow=Vec(a*.522f,.785f,.065f)
                    rotHand=turnY(-a*.378f)*turnZ(a*.381f)
                    fingers=1
                }
                act=="challenge"->{
                    val lift=ramp(p,.02f,.43f)
                    hand=mix(Vec(a*.227f,.718f,.423f),Vec(a*.153f,1.16f,.395f),lift)
                    elbow=mix(Vec(a*.452f,.69f,.172f),Vec(a*.394f,.902f,.27f),lift)
                    fingers=0
                }
                sitting || laughing -> {
                    val x = if (sitting) .138f else .231f
                    hand = Vec(a*x,.649f+.029f*giggle, if (sitting) .421f else .363f)
                    elbow = Vec(a*.433f,.677f+.022f*giggle,.171f)
                    rotHand = turnY(-a*2.64f)*turnZ(-a*1.79f)
                    fingers = 1
                }
                guard -> {
                    val tx=turn*.113f
                    val high=when(coverage){Part.HEAD->1.338f;Part.CHEST->1.072f;else->if(low).82f else 1.276f}
                    hand=Vec(a*.098f+tx,high+.008f*breath,if(low).552f else .425f)
                    elbow=Vec(a*.354f+tx*.33f,high-.204f,if(low).364f else .294f)
                    rotHand=turnZ(.381f*a)
                    fingers=0
                }
                hug -> {
                    val expand=ramp(p,0f,.41f)
                    hand=Vec(a*(.876f+.058f*expand-.776f*gather),1.09f+.101f*expand-.037f*gather,.126f+.525f*gather)
                    elbow=Vec(a*(.56f-.124f*gather),1.063f+.089f*expand,.097f+.264f*gather)
                    rotHand=turnY(-a*(.149f+1.38f*gather))*turnZ(-a*1.344f)
                    fingers=1
                }
                act=="punch" && leading && k!=4 -> {
                    val hook = technique==6 || technique==10
                    val ready=ramp(p,0f,.43f)
                    val charge=when{
                        sweeping->Vec(a*.668f,1.227f,.151f)
                        hook->Vec(a*.603f,1.128f,.13f)
                        else->Vec(a*.427f,1.128f,.13f)
                    }
                    if (k==7 || k==10 || k==11) {
                        // Unfold from behind the hip on the outside of the belly.
                        hand=mix(hand,Vec(a*.613f,.824f,-.042f),ramp(p,0f,.21f))
                        elbow=mix(elbow,Vec(a*.552f,.789f,-.173f),ramp(p,0f,.22f))
                    }
                    // Compensate for the facing turn, which otherwise carries
                    // ordinary punches across the centre line. Spell poses
                    // have their own hand targets below.
                    var endX=.155f*a
                    if(strike>0f && (sideways || fight?.guard==Guard.FRONT) &&
                        acting.pose!=Hands.PUSH && acting.pose!=Hands.DRAW &&
                        acting.pose!=Hands.PULSE && acting.pose!=Hands.GATHER){
                        val line=if(sideways)a*.158f else 0f
                        val axis=rot.rotateVector(Vec(sx,0f,0f)).x
                        if(axis>.45f){
                            val centre=frog.base.position.x+rot.rotateVector(Vec(0f,1.22f*sy,.787f*sx)).x
                            endX=((line-centre)/axis).coerceIn(-.43f,.43f)
                        }
                    }
                    val arc=if(sweeping)4f*strike*(1f-strike) else 0f
                    hand=mix(mix(hand,charge,if(k==7||k==10||k==11)ramp(p,.21f,.46f)else ready),Vec(endX,1.22f,.787f),strike)
                    elbow=mix(mix(elbow,Vec(a*.507f,.883f,-.049f),ready),Vec(a*.237f+endX*.37f,1.092f,.388f),strike)
                    if(arc>0f){
                        hand+=Vec(a*.145f,.061f,.137f)*arc
                        elbow+=Vec(a*.124f,.113f,.056f)*arc
                    }
                    rotHand=turnZ(-a*(.379f+1.051f*strike+.28f*arc))
                    fingers=if (k==6 || k==12) 1 else 0
                }
                flight || dazed || impact>0f -> {
                    val flail = if (impact>0f) (if(a<0f)tissue.leftArm else tissue.rightArm)
                        else if (flight) .69f+.22f*recoil else .42f+.16f*wiggle
                    val lift=if(impact>0f)tissue.wristLift else 0f
                    hand=mix(hand,Vec(a*.773f,1.198f+a*.088f*wiggle+lift,-.089f),flail)
                    elbow=mix(elbow,Vec(a*.522f,.917f+.55f*lift,-.117f),flail)
                    rotHand=turnZ(-a*flail)*rotHand
                    if (flight || dazed || shock>.38f) fingers=1
                }
            }
            if(k==5) {
                // Both halves change shape together, including the non-striking hand.
                val heart=act=="idle" && feint<.01f && acting.anger==0f && acting.fatigue==0f || intro && p>.78f
                if(heart) {
                    fingers=3
                    // Both normal and armoured heart forms have a chest
                    // target. Keep the split heart whole just below it.
                    hand=if(!intro && targetPart==Part.CHEST)
                        Vec(a*.108f,.788f+.009f*breath,.534f+.006f*breath)
                    else Vec(a*.108f,1.019f+.009f*breath,.43f+.006f*breath)
                    rotHand=arm.rest
                } else if(fingers==3) {
                    fingers=0
                    hand=mix(hand,Vec(a*.247f,1.136f,.399f),.86f)
                    elbow=mix(elbow,Vec(a*.433f,.861f,.26f),.78f)
                    rotHand=turnZ(-a*.36f)
                }
            }
            if(acting.weight>0f && k!=4 && !mirror && !swing && !sitting){
                val blend=acting.weight
                val phase=acting.beat
                val lead=a==acting.lead
                var target=hand
                var bend=elbow
                var turnPalm=rotHand
                var shape=fingers
                when(acting.pose){
                    Hands.REST->Unit
                    Hands.SURGE->{
                        val h=if(a<0f)acting.cast.left else acting.cast.right
                        target=h.wrist
                        bend=h.elbow
                        turnPalm=Quat.nlerp(rotHand,turnY(h.yaw)*turnX(h.pitch)*turnZ(h.bank),blend)
                        val technique=fight?.surge
                        shape=when{
                            retreat!=null->0
                            a>0f && technique?.kind==TrailBoss.ORBIT->OrbitTiming.offhand(technique.age)
                            a>0f->1
                            SurgePose.pointing(technique)->4
                            technique?.kind==TrailBoss.ORBIT->OrbitTiming.hand(technique.age)
                            else->1
                        }
                    }
                    Hands.HEART->{
                        val lock=ramp(blend,.41f,.83f)
                        target=Vec(a*(.265f-.157f*lock),1.019f,.452f)
                        bend=Vec(a*.405f,.827f,.255f)
                        shape=if(arm.hasHeart && lock>.45f)3 else 1
                        turnPalm=turnZ(if(shape==3)0f else a*.71f)
                    }
                    Hands.WAVE->if(lead){
                        val wag=sin(phase*22f)
                        target=Vec(a*(.56f+.116f*wag),1.326f+.027f*cos(phase*22f),.242f)
                        bend=Vec(a*.473f,.937f,.136f)
                        turnPalm=turnZ(-a*.58f*wag)
                        shape=1
                    }
                    Hands.RUB,Hands.CRADLE->{
                        val rub=if(acting.pose==Hands.RUB)sin(15f*phase) else 0f
                        target=Vec(a*(.19f+.046f*rub),.749f+.069f*a*rub,.455f)
                        bend=Vec(a*.459f,.683f,.223f)
                        turnPalm=turnY(-a*2.61f)*turnZ(-a*1.6f)
                        shape=1
                    }
                    Hands.DARE->{
                        val beckon=sin(14f*phase)
                        target=if(lead)Vec(a*.261f,1.091f+.051f*beckon,.527f+.077f*beckon)
                            else Vec(a*.367f,.766f,.303f)
                        bend=Vec(a*.478f,if(lead).89f else .74f,.156f)
                        turnPalm=turnX(-.58f*beckon)*turnZ(-a*.812f)
                        shape=if(lead)1 else 0
                    }
                    Hands.DANCE,Hands.FLAIL->{
                        val arc=a*sin(phase)
                        target=Vec(a*(.673f+.125f*cos(phase)),1.16f+.368f*arc,.198f)
                        bend=Vec(a*.469f,.954f+.119f*arc,.087f)
                        turnPalm=turnZ(-a*(.77f+.89f*arc))
                        shape=1
                    }
                    Hands.COVER,Hands.COIL->{
                        val coiled=acting.pose==Hands.COIL && lead
                        target=if(coiled)Vec(a*.496f,1.057f,.068f) else Vec(a*.121f,1.256f,.365f)
                        bend=if(coiled)Vec(a*.447f,.795f,-.131f) else Vec(a*.386f,.963f,.329f)
                        turnPalm=turnZ(a*.37f)
                        shape=0
                    }
                    Hands.DRAW->{
                        val reach=if(sideways && lead)1f else 0f
                        val pull=ramp(phase+.10f*reach,.29f,.87f)
                        target=Vec(a*(.53f-.363f*pull),.976f+.117f*pull,.607f-.207f*pull+.132f*reach*(1f-pull))
                        bend=Vec(a*.54f,.807f,.16f-.21f*pull+.061f*reach*(1f-pull))
                        turnPalm=turnY(-a*1.63f)*turnZ(-a*.66f)
                        shape=if(pull<.68f)1 else 0
                    }
                    Hands.CROSS->{
                        target=Vec(-a*.182f,1.081f+a*.09f,.461f+a*.054f)
                        bend=Vec(a*.325f,.939f,.312f)
                        turnPalm=turnZ(a*.89f)
                        shape=1
                    }
                    Hands.SEAL,Hands.FLOWER,Hands.GATHER->{
                        val hold=acting.pose==Hands.FLOWER
                        val orb=acting.pose==Hands.GATHER
                        val width=when{hold->.089f;orb->.237f-.129f*phase;else->.053f}
                        val y=when{hold->.849f;orb->.901f+.179f*phase;else->1.066f}
                        target=Vec(a*width,y,if(hold).515f else .471f)
                        bend=Vec(a*.453f,y-.189f,.226f)
                        turnPalm=turnY(a*1.54f)*turnZ(if(hold)-a*1.07f else if(orb)-a*.62f else 0f)
                        shape=1
                    }
                    Hands.PARRY->{
                        target=Vec(a*.759f,1.157f+.098f*a,-.087f)
                        bend=Vec(a*.548f,.933f,-.129f)
                        turnPalm=turnZ(-1.59f*a)
                        shape=1
                    }
                    Hands.BROKEN->{
                        // Cast both arms clear of the red rings and the
                        // travelling charge target, then let the wrists hang.
                        target=Vec(a*(.642f+.132f*phase),.711f+.432f*phase+.014f*breath,
                            .084f-.153f*phase)
                        bend=Vec(a*.516f,.837f+.16f*phase,.02f-.086f*phase)
                        turnPalm=turnZ(-a*(2.43f-.86f*phase))
                        shape=1
                    }
                    Hands.PUSH->{
                        val send=ramp(phase,.49f,.974f)
                        target=if(lead)Vec(a*(.47f-.296f*send),1.086f+.123f*send,.241f+.51f*send)
                            else Vec(a*.208f,.823f,.427f)
                        bend=if(lead)Vec(a*(.53f-.222f*send),.891f+.148f*send,.012f+.359f*send)
                            else Vec(a*.441f,.698f,.174f)
                        turnPalm=turnY(a*.17f)*turnZ(-a*.25f)
                        shape=if(lead)1 else 0
                    }
                    Hands.PULSE->{
                        val charge=ramp(phase,.12f,.57f)
                        val blast=ramp(phase,.59f,.96f)
                        // Gather with both palms, then send only the arm on
                        // the called side. Keep the opposite glove close.
                        val volley=(fight?.violetBeat ?: 0)>0
                        val send=if(volley && !lead)blast*.12f else blast
                        val spread=if(volley && lead).176f else .072f
                        target=Vec(a*(.424f-.335f*charge+spread*blast),
                            .927f+.174f*charge+.071f*send,.393f+.084f*charge+.24f*send)
                        bend=Vec(a*(.535f-.197f*send),.881f+.09f*send,.132f+.278f*send)
                        turnPalm=turnY(a*(1.47f-1.23f*blast))*turnZ(-a*.27f)
                        shape=1
                    }
                    Hands.CAMERA->{
                        target=if(a>0f)Vec(.50f,1.112f,.27f) else Vec(-.235f,1.215f,.23f)
                        bend=if(a>0f)Vec(.461f,.841f,.134f) else Vec(-.386f,.947f,.173f)
                        turnPalm=turnZ(if(a>0f)-.21f else -.23f)
                        shape=if(a>0f)2 else 1
                    }
                    Hands.STEADY->{
                        target=Vec(a*.384f,.803f,.193f)
                        bend=Vec(a*.493f,.842f,-.074f)
                        turnPalm=turnZ(a*1.28f)
                        shape=0
                    }
                }
                hand=mix(hand,target,blend)
                elbow=mix(elbow,bend,blend)
                if(acting.pose==Hands.SURGE || blend>.35f)rotHand=turnPalm
                if(blend>.35f)fingers=shape
            }
            if(k!=4 && !swing && !mirror){
                val pulse=acting.rhythm
                if(acting.anger>0f && !guard){
                    val clench=acting.clench
                    val drop=.131f*clench+.056f*pulse
                    hand=mix(hand,Vec(a*(.436f+.042f*clench),1.111f-drop,.306f-.072f*clench),acting.anger)
                    elbow=mix(elbow,Vec(a*(.483f+.019f*clench),.844f-.67f*drop,.094f),acting.anger)
                    rotHand=turnZ(-a*(.354f+.167f*clench))
                    fingers=0
                }else if(acting.fatigue>0f || tiredGuard!=null){
                    // Shield only the defended skin socket. On a flank the
                    // far wrist stays outside, leaving the belly exposed.
                    if(tiredGuard!=null && (turn==0f || turn==a)){
                        val socket=localTargets[tiredGuard.ordinal]
                        val inset=if(turn==0f).104f else .034f
                        val sag=if(tiredGuard==Part.HEAD).054f else .009f
                        hand=socket+Vec(a*inset,-sag-.009f*pulse,.128f)
                        elbow=Vec(a*(if(low).452f else .372f),hand.y-.194f-.018f*pulse,hand.z*.58f)
                        rotHand=turnZ(a*(.35f+.079f*pulse))
                        fingers=0
                    }else{
                        val rest=if(guard)1f else acting.fatigue
                        hand=mix(hand,Vec(a*.487f,.663f-.053f*pulse,.143f-.024f*pulse),rest)
                        elbow=mix(elbow,Vec(a*.436f,.817f-.033f*pulse,-.029f),rest)
                        rotHand=turnY(a*.714f)*turnZ(-a*(2.69f+.18f*pulse))
                        fingers=1
                    }
                }
            }
            val strain=if(a<0f)acting.strainL else acting.strainR
            if(strain>0f && k!=4 && !swing){
                elbow+=Vec(a*.022f,-.063f,.014f)*strain
                // Do not pull a blocking hand off its actual protected part
                // or split a sculpted two-hand pose.
                if(!guard && fingers!=3){
                    hand+=Vec(a*.026f,-.078f,.011f)*strain
                    rotHand=turnZ(-a*.163f*strain)*rotHand
                }
            }
            if(marker!=null && fingers!=3 && !(attacking && leading)){
                val dy=hand.y-marker.y
                val dx=(hand.x-marker.x)*a
                val depth=hand.z-marker.z
                val radius=.243f
                if(depth>-.09f && dx*dx+dy*dy<radius*radius){
                    val edge=sqrt(radius*radius-dy*dy)
                    val nudge=(edge-dx).coerceAtMost(.285f)*ramp(edge+dx,0f,.11f)*
                        ramp(depth,-.09f,.055f)
                    hand+=Vec(a*nudge,0f,0f)
                    elbow+=Vec(a*nudge*.51f,0f,0f)
                }
            }
            if (!mirror && hand.z>.24f && hand.y>.54f && hand.y<1.129f && abs(hand.x)<.348f) {
                val clearance=.51f-.78f*(hand.y-.79f).coerceAtLeast(0f)-.93f*hand.x*hand.x
                if(hand.z<clearance)hand=Vec(hand.x,hand.y,clearance)
            }
            if (k==4 && !flight && !mirror) {
                // The crawling form springs from its paws. Its rush, guard
                // and taunt do not extend an upper arm into a human stance.
                val lift=if (intro) max(0f,step*a) else wind
                val leap=acting.pawLift
                hand=arm.home+Vec(-.046f*step,.085f*lift+.275f*leap,.103f*step*a+.094f*strike+.119f*leap)
                elbow=elbowHome+Vec(.06f*a*wind,.08f*lift+.111f*leap,.04f*step*a+.083f*leap)
                val spread=if(acting.pose==Hands.BROKEN)acting.weight*(1.32f+.48f*acting.beat)
                    else strain+acting.fatigue*(.52f+.36f*acting.rhythm)
                if(spread>0f){
                    hand+=Vec(.062f*a,0f,.032f)*spread
                    elbow+=Vec(.055f*a,-.039f,.017f)*spread
                }
                if(acting.anger>0f){
                    val load=acting.anger*(.32f+.39f*acting.rhythm+.54f*acting.clench)
                    hand+=Vec(.028f*a,0f,.024f)*load
                    elbow+=Vec(.047f*a,-.05f,-.021f)*load
                }
                rotHand=turnX(-.664f*leap)*arm.rest
                fingers=1
            }
            // Convert the world-space fingertip through *both* current transforms
            // before solving the arm so even the breathing pose shares the mark.
            val focus=if(mirror)fistAt else if(act=="point")pointAt else null
            val extend=focus!=null && (a<0f)==pointLeft
            if(extend){
                val r=root.tr
                val q=r.quaternion
                val scale=r.scaleVector.x
                val local=q.undo(focus-r.position)/scale
                val wrist=local+Vec(a*.042f,-.014f,if(mirror)-.087f else -.181f)
                val delta=rot.undo(wrist-frog.base.position)
                hand=Vec(delta.x/sx,delta.y/sy,delta.z/sx)
                elbow=Vec(a*.396f,hand.y-.177f,.108f+.24f*hand.z)
                if(!mirror)pointingWrist=r.position+q.rotateVector(wrist*scale)
                fingers=if(mirror)0 else -1
            }
            if(recovery<1f){
                hand=mix(arm.swingHand,hand,recovery)
                elbow=mix(arm.swingElbow,elbow,recovery)
                rotHand=Quat.nlerp(arm.swingTurn,rotHand,recovery)
                if(recovery<.5f)fingers=arm.swingShape
            }
            val strikeArm=attacking && leading &&
                (acting.pose==Hands.REST || acting.pose==Hands.COIL || sideways && acting.pose==Hands.DRAW)
            val droop=if(k==4 || swing)0f else acting.fatigue*(.017f+.016f*acting.rhythm)
            arm.bend(elbow,hand,rotHand,fingers,dt,k==7 || k==10 || k==11,
                mirror || extend || swing || acting.pose==Hands.SURGE,strikeArm,droop)
        }
    }
}

/** Knees tuck into the belly on takeoff and extend before landing.
 * Use the same GLB leg dimensions as the planted mirror pose. */
internal fun entranceLegs(flight:Float,pitch:Float,roll:Float,sy:Float):MirrorLegs{
    if(flight==0f && abs(pitch)<.017f && abs(roll)<.003f)return MirrorLegs.rest
    val t=abs(flight)
    fun tuck(s:Float):MirrorLeg {
        val bend=if(flight*s>0f).76f else .51f
        return MirrorLeg(-bend*t,s*.163f*t,1f-.112f*t,.088f*t)
    }
    return MirrorLegs(tuck(-1f),tuck(1f)).grounded(0f,pitch,roll,sy)
}

private fun Boolean.asFloat() = if (this) 1f else 0f
private fun Quat.undo(v:Vec)=Vec(
    Vec.dot(v,rotateVector(Vec(1f,0f,0f))),
    Vec.dot(v,rotateVector(Vec(0f,1f,0f))),
    Vec.dot(v,rotateVector(Vec(0f,0f,1f))))
private fun turnX(a: Float) = Quat(sin(.5f*a),0f,0f,cos(.5f*a))
private fun turnY(a: Float) = Quat(0f,sin(.5f*a),0f,cos(.5f*a))
private fun turnZ(a: Float) = Quat(0f,0f,sin(.5f*a),cos(.5f*a))
private fun mix(a: Vec,b: Vec,f: Float) = a + (b-a)*f
private fun ramp(t: Float, start: Float, end: Float): Float {
    val x=((t-start)/(end-start)).coerceIn(0f,1f)
    return x*x*(3f-2f*x)
}
private fun wave(t: Float,start: Float,peak: Float,end: Float) =
    ramp(t,start,peak)*(1f-ramp(t,peak,end))
private val Entity.tr get() = requireNotNull(components[TransformComponent::class.java])
private fun Entity.joint(name: String) = findEntity(name)?.let { node ->
    node.components[TransformComponent::class.java]?.let { Bone(node) }
}

private class Bone(private val node: Entity) {
    private val tr = node.tr
    val home = tr.position
    val resting = tr.quaternion
    val visibleAtRest = tr.scaleVector.x > .09f
    private var visible = node.selfEnabled
    fun show(value: Boolean) {
        if (visible == value) return
        visible=value
        node.enabled=value
    }
    fun at(p: Vec) { tr.setPosition(p) }
    fun rotate(q: Quat) { tr.setQuaternion(q) }
    fun size(x: Float, y: Float, z: Float) { tr.setScaleVector(Vec(x,y,z)) }
}

// Each joint is parented directly to a neutral root. Bind matrices in the GLB
// preserve the exact rest silhouette, including the elbow's rounded bend.
private fun alignArm(v: Vec,s: Float): Quat {
    val axis=v/v.length().coerceAtLeast(.00001f)
    val m=sqrt((2f*(1f+axis.x*s)).coerceAtLeast(0f))
    return if (m<.001f) turnY(3.141593f) else Quat(0f,-s*axis.z/m,s*axis.y/m,m*.5f)
}

private class FrogArm(model: Entity,suffix: String,val dir: Float,private val skin: FrogBones) {
    private val upper="Bicep$suffix"
    private val middle="Soft$suffix"
    private val fore="Wrist$suffix"
    private val hip="Hip$suffix"
    private val lotus=model.joint("Lotus$suffix")
    private val options=arrayOf(model.joint("Fist$suffix"),model.joint("Palm$suffix"),
        model.joint("Peace$suffix"),model.joint("Heart$suffix"),model.joint("Index$suffix"),
        model.joint("Pinch$suffix"),model.joint("Flick$suffix"))
    val hasHeart get()=options[3]!=null
    fun attachHeart(heart:Bone){options[3]=heart}
    val pose=options.indexOfFirst { it?.visibleAtRest==true }.takeIf { it>=0 }
        ?: options.indexOfFirst { it!=null }.coerceAtLeast(0)
    private val default=requireNotNull(options[pose])
    val home=default.home
    val rest=default.resting
    private val shoulder=skin.position(upper) ?: Vec(.271f*dir,1f,0f)
    val elbow=skin.position(middle) ?: Vec(.44f*dir,.795f,.195f)
    private var selected=-1
    private var folded: Boolean?=null
    private var lifted=MirrorLeg.rest
    private val hipPosition=skin.position(hip)
    val supportsOrbit get()=hipPosition!=null
    private var previousLift=0f
    fun step(leg:MirrorLeg,orbitLift:Float=0f){
        val pivot=hipPosition?:return
        if(leg==lifted && previousLift==orbitLift)return
        lifted=leg
        previousLift=orbitLift
        skin.place(hip,pivot+leg.hipOffset-Vec(0f,orbitLift,0f),turnX(leg.pitch)*turnZ(leg.roll),Vec(1f,leg.length,1f))
    }

    fun fold(value: Boolean) {
        if (lotus==null || folded==value) return
        // Reset a lifted mirror leg before hiding it under the seated pose.
        // Otherwise the next neutral pose would reveal the standing leg again.
        if (value) step(MirrorLeg.rest)
        folded=value
        lotus.show(value)
        if (value) lotus.size(1f,1f,1f)
        skin.scale(hip,if (value) Vec(.05f,.05f,.05f) else Vec.ONE)
    }

    private var previousHand=home
    val wrist get()=previousHand
    // Surface of the rendered sculpt, in the already solved hand frame.
    private var previousTurn=rest
    val palm get()=previousHand+previousTurn.rotateVector(Vec(0f,.019f,.052f))
    val indexTip get()=previousHand+previousTurn.rotateVector(SurgePose.ECHO_TIP)
    fun orbitTip(t:Float)=previousHand+previousTurn.rotateVector(OrbitTiming.tip(t))
    private var previousElbow=elbow
    var swingHand=home
        private set
    var swingElbow=elbow
        private set
    var swingTurn=rest
        private set
    var swingShape=pose
        private set
    fun captureSwingStart() {
        swingHand=previousHand
        swingElbow=previousElbow
        swingTurn=previousTurn
        swingShape=selected.takeIf{it>=0} ?: pose
    }
    fun bend(aimB:Vec,aimC:Vec,rot:Quat,index:Int,dt:Float,behind:Boolean,live:Boolean,
             striking:Boolean=false,droop:Float=0f) {
        val movingBehind=behind && !live && (aimC.z < -.24f || previousHand.z < -.12f)
        // Follow the short QTE on its own clock without bypassing the
        // around-the-hip route of a hand stored behind the back.
        val speed=if(movingBehind){if(striking)42f else 21f}else if(striking)86f else 40f
        val alpha=if(live || dt>.3f)1f else 1f-exp(-dt*speed)
        var c=mix(previousHand,aimC,alpha)
        val b=mix(previousElbow,aimB,alpha)
        if(movingBehind && c.z>-.38f && c.z<.34f){
            val clearance=.557f-.30f*(c.z/.38f).pow(2)
            c=Vec(dir*max(abs(c.x),clearance), c.y,c.z)
        }
        previousHand=c;previousElbow=b;previousTurn=rot
        val origin=if(droop>0f)shoulder-Vec(0f,droop,0f) else shoulder
        val u=b-origin
        val v=c-b
        val a=u.length().coerceAtLeast(.03f)
        val l=v.length().coerceAtLeast(.03f)
        val h=u/a+v/l
        skin.place(upper,origin,alignArm(u,dir),Vec(a/.31f,1f,1f))
        skin.place(middle,b,alignArm(h,dir),Vec.ONE)
        skin.place(fore,b,alignArm(v,dir),Vec(l/.31f,1f,1f))
        val target=if(index<0)-2 else if (options.getOrNull(index)!=null) index else pose
        if (selected!=target) {
            selected=target
            for (i in options.indices) options[i]?.show(i==target)
            options.getOrNull(target)?.size(1f,1f,1f)
        }
        options.getOrNull(target)?.run { at(c); rotate(rot) }
    }
}

private val armKeys=listOf("BicepL","SoftL","WristL","BicepR","SoftR","WristR")
private val jointKeys=armKeys+listOf("HipL","HipR")

/** Prefer the actual skinned mesh's pose controller. Some importers keep
 * glTF joints as scene entities instead. In that case drive the local node
 * transforms, never the hand meshes in isolation. */
private class FrogBones(
    private val controller: SkeletonPoseComponent?,
    private val names: Map<String,String>,
    private val direct: Map<String,TransformComponent>
) {
    val nativePose get()=controller!=null
    fun position(key: String): Vec? = if (controller==null) direct[key]?.position
        else names[key]?.let { controller.getJointTransform(it)?.position }
    fun scale(key: String,v: Vec) {
        if (controller==null) direct[key]?.setScaleVector(v)
        else names[key]?.let { controller.setJointScale(it,v) }
    }
    fun place(key: String,p: Vec,q: Quat,v: Vec) {
        if (controller!=null) {
            controller.setJointTransform(names[key]?:return,Transform(p,q,v))
        } else direct[key]?.apply {
            setPosition(p)
            setQuaternion(q)
            setScaleVector(v)
        }
    }
}

private fun getSkin(model: Entity,softOwner: Entity?,form: Int,report: Boolean): FrogBones? {
    val meshes=model.findSkinnedMeshEntity(true)
    val roots=model.findSkeletonRootEntity(true)
    val torso=model.findEntity("Torso")
    val pool=linkedSetOf<Entity>()
    if (softOwner!=null) pool.add(softOwner)
    if (torso!=null) pool.add(torso)
    pool.addAll(meshes.toList())
    val details=StringBuilder()
    for (node in pool) {
        val mesh=node.components[ModelComponent::class.java]?.mesh
        if (mesh==null && node !in meshes) continue
        val pose=node.components[SkeletonPoseComponent::class.java]
            ?: SkeletonPoseComponent().also { node.components.set(it) }
        val count=pose.getJointCount()
        val runtimeNames=pose.getJointNames().ifEmpty {
            (0 until count).mapNotNull { pose.getJointName(it) }
        }
        if (report) details.append(" meshSkeleton=${mesh?.hasSkeleton()} count=$count names=$runtimeNames")
        // Skeleton import may strip unused joints or qualify names by path.
        // Check real arm keys and a read/write round trip, not total joint count.
        val actual=mutableMapOf<String,String>()
        for (key in jointKeys) {
            val n=runtimeNames.firstOrNull { it==key }
                ?: runtimeNames.firstOrNull { it.substringAfterLast('/').substringAfterLast('|').substringAfterLast(':')==key }
                ?: key
            if (pose.getJointTransform(n)!=null) actual[key]=n
        }
        if (!armKeys.all { it in actual }) continue
        val wrist=actual.getValue("WristL")
        val rest=pose.getJointTransform(wrist) ?: continue
        if (!pose.setJointTransform(wrist,rest)) continue
        if (report) Log.i("NaiQuanRig","form=$form backend=pose meshes=${meshes.size} roots=${roots.size}$details")
        return FrogBones(pose,actual,emptyMap())
    }
    val direct=mutableMapOf<String,TransformComponent>()
    for (key in jointKeys) {
        val entity=model.findEntity(key) ?: continue
        entity.components[TransformComponent::class.java]?.let { direct[key]=it }
    }
    val canDrive=armKeys.all { it in direct }
    if (report) Log.i("NaiQuanRig","form=$form backend=${if(canDrive) "node" else "rest"} meshes=${meshes.size} roots=${roots.size}$details fk=${direct.keys}")
    return if (canDrive) FrogBones(null,emptyMap(),direct) else null
}

private val channels = listOf("Centre","West","East","Cheek","Chest","Sway")
private class SoftSurface(val owner: Entity,val control: BlendShapeControllerComponent, private val names: List<String>) {
    // The importer normally preserves target names. For unnamed channels
    // our validated glTF order remains the fallback.
    private val map = IntArray(6) { channels.indexOf(names[it]).let { j -> if (j<0) it else j } }
    private val batch = MutableList(6) { 0f }
    private var verified = false
    private var warning = false

    fun probe(form: Int) {
        // Exercise all six channels once before the first rendered pose, while
        // the imported object is still in its rest configuration. Restore even
        // if an SDK read fails so a diagnostic cannot leave a permanent dent.
        val test=listOf(.25f,-.17f,.31f,-.23f,.11f,-.09f)
        val zero=listOf(0f,0f,0f,0f,0f,0f)
        var actual=emptyList<Float>()
        var accepted=false
        var reset=false
        try {
            accepted=control.setBlendShapeWeights(test)
            actual=control.getBlendShapeWeights()
        } finally {
            val cleared=control.setBlendShapeWeights(zero)
            val restored=control.getBlendShapeWeights()
            reset=cleared && restored.size==6 && restored.all { abs(it)<.001f }
            if (!reset) for (i in 0..5) control.setBlendShapeWeight(i,0f)
        }
        val match=accepted && actual.size==6 && test.indices.all { abs(actual[it]-test[it])<.001f }
        Log.i("NaiQuanRig","form=$form channels=$names startupSigned=$match actual=$actual reset=$reset")
    }
    fun write(weights: FloatArray,form: Int): Boolean {
        for (i in map.indices) batch[i]=weights[map[i]]
        val accepted=control.setBlendShapeWeights(batch)
        if (!accepted && !warning) {
            warning=true
            Log.w("NaiQuanRig","form=$form failed to write 6 deformation weights")
        }
        if (accepted && !verified && batch.any { it<-.08f }) {
            val readback=control.getBlendShapeWeights()
            val matches=readback.size==batch.size && batch.indices.all { abs(batch[it]-readback[it])<.001f }
            Log.i("NaiQuanRig","form=$form signedWeights=$matches requested=$batch actual=$readback")
            verified=true
        }
        return accepted
    }
}
private fun findSoftBody(node: Entity): SoftSurface? {
    val names=node.components[ModelComponent::class.java]?.mesh?.getBlendShapeNames().orEmpty()
    if (names.size==channels.size) {
        val control=node.components[BlendShapeControllerComponent::class.java]
            ?: BlendShapeControllerComponent().also { node.components.set(it) }
        return SoftSurface(node,control,names.toList())
    }
    for (child in node.getChildren()) findSoftBody(child)?.let { return it }
    return null
}

/** Costumes use the original yellow puppet and the same six morph channels.
 * Keep the active fighter's costume out of the campaign and gallery. */
private class TrailPuppet private constructor(
    val kind:TrailBoss,val puppet:Puppet,private val core:Entity?,private val extraArms:TrailArms?
){
    private var lift=0f

    fun pose(f:Fight,t:Float,dt:Float):Float{
        extraArms?.pose(f,t,dt)
        val gate=core?:return 0f
        val active=f.phase==Phase.FIGHT && f.qte>0f && f.bossLogic?.split==true
        val p=if(active)(1f-f.qte/f.window.coerceAtLeast(.001f)).coerceIn(0f,1f) else 0f
        val divided=active && puppet.arms.size==2 && puppet.arms.all{it.supportsOrbit}
        val open=if(divided)ramp(p,.025f,.26f)*(1f-ramp(p,.725f,.966f)) else 0f
        // Even an interrupted telegraph closes the two caps smoothly.
        val delta=dt.coerceIn(0f,.08f)
        val goal=open*(.314f+.012f*sin(t*8f))
        lift+=(goal-lift).coerceIn(-2.6f*delta,2.6f*delta)
        val visible=lift>.018f
        if(gate.selfEnabled!=visible)gate.enabled=visible
        if(visible){
            val scale=lift/.314f
            gate.tr.apply{
                setPosition(Vec(0f,.872f-lift*.5f,.06f))
                setQuaternion(turnY(-t*4f)*turnX(.11f*sin(t*6f)))
                setScaleVector(Vec(scale,scale,scale))
            }
        }
        return lift
    }

    companion object {
        suspend fun load(root:Entity,form:Int,kind:TrailBoss):TrailPuppet{
            val name=kind.name.lowercase()
            val body=Entity.loadSuspend("asset://frog/trail/$name.glb")
            try{
                root.addChild(body)
                val puppet=Puppet(form,body)
                body.enabled=false
                suspend fun mount(part:String)=Entity.loadSuspend("asset://frog/trail/$name-$part.glb")
                    .also{body.addChild(it)}
                mount("hair")
                if(kind==TrailBoss.ORBIT)puppet.mountOrbitEyes()
                val core=if(kind==TrailBoss.ORBIT)mount("core").also{it.enabled=false} else null
                val extra=if(kind==TrailBoss.RIFT)TrailArms.load(body) else null
                return TrailPuppet(kind,puppet,core,extra)
            }catch(e:Throwable){
                body.destroy()
                throw e
            }
        }
    }
}

private enum class BalanceMouth { NORMAL, STRAINED, STARTLED, HURT, PANTING }

private class Puppet(val form: Int, val model: Entity) {
    val base = model.tr
    private val surface = runCatching { findSoftBody(model) }.onFailure {
        Log.w("NaiQuanRig","form=$form no usable surface",it)
    }.getOrNull()
    private val previous = FloatArray(6)
    private val eyes = arrayOf(model.joint("EyeL"),model.joint("EyeR"))
    fun eye(side:Int)=eyes[if(side<0)0 else 1]?.home
    private var orbitGlare:Bone?=null

    // Both expressions live on the same animated parent as the hair. This also
    // follows squash, the split torso and the end-shot zoom without world offsets.
    suspend fun mountOrbitEyes(){
        val left=eyes[0]?:return
        val right=eyes[1]?:return
        val round=Entity.loadSuspend("asset://arena/surge_eye.glb")
        for(i in eyes.indices){
            val socket=if(i==0)left else right
            val node=if(i==0)round else requireNotNull(round.clone(Entity.CloneOptions(true,true)))
            model.addChild(node)
            node.tr.setPosition(socket.home)
            node.tr.setScaleVector(Vec.ONE*OrbitTiming.EYE_RADIUS)
            eyes[i]=Bone(node)
            socket.show(false)
        }
        val pair=Entity.loadSuspend("asset://arena/surge_glare.glb")
        model.addChild(pair)
        pair.tr.setPosition((left.home+right.home)*.5f)
        orbitGlare=Bone(pair).also{it.show(false)}
    }
    private val line = model.joint("Smile")
    private val jaw = model.joint("Laugh")
    val halo = model.joint("Halo")
    val wingL = model.joint("WingL")
    val wingR = model.joint("WingR")
    var arms: Array<FrogArm> = emptyArray()
        private set
    private var forwardBound=false
    private var frames=0
    private val borrowed=arrayOfNulls<Bone>(2)
    fun borrowHeart(source:Puppet){
        if(form!=1 || borrowed[0]!=null)return
        for(i in 0..1){
            val name=if(i==0)"HeartL" else "HeartR"
            val original=source.model.findEntity(name)?:continue
            runCatching {
                val copy=requireNotNull(original.clone(Entity.CloneOptions(true,true)))
                copy.enabled=false
                model.addChild(copy)
                val hand=Bone(copy)
                borrowed[i]=hand
                arms.getOrNull(i)?.attachHeart(hand)
            }.onFailure { Log.w("NaiQuanRig","Keeping open-palm gesture for $name",it) }
        }
    }

    init {
        runCatching { surface?.probe(form) }.onFailure {
            Log.w("NaiQuanRig","form=$form unable to probe weights",it)
        }
        if (form!=2 && form!=3) bind(true)
        Log.i("NaiQuanRig","form=$form softSurface=${surface!=null} arms=${arms.size}")
    }

    private fun bind(report: Boolean) {
        runCatching {
            val skin=getSkin(model,surface?.owner,form,report) ?: return
            if (arms.isNotEmpty() && !skin.nativePose) return
            arms=arrayOf(FrogArm(model,"L",-1f,skin),FrogArm(model,"R",1f,skin))
            for(i in arms.indices)borrowed[i]?.let{arms[i].attachHeart(it)}
            forwardBound=skin.nativePose
            if (!report || frames!=0) Log.i("NaiQuanRig","form=$form frame=$frames arms=${arms.size} nativePose=$forwardBound")
        }.onFailure {
            if (report) Log.w("NaiQuanRig","form=$form bind failed, retaining rest pose",it)
        }
    }

    fun onShownFrame() {
        if (form==2 || form==3 || forwardBound || frames>=12) return
        // The scene may finish constructing bones after the suspend load
        // returns. Only retry on visible frames; never search in steady state.
        frames++
        if (frames==1 || frames==3 || frames==12) bind(frames==12)
    }

    fun deform(weights: FloatArray) {
        if (surface==null) return
        for (i in weights.indices) if (abs(weights[i]-previous[i])>.0006f || (weights[i]==0f && previous[i]!=0f)) {
            if (surface.write(weights,form)) weights.copyInto(previous)
            return
        }
    }

    fun portrait(p:MirrorFacePose){
        fun Bone.move(feature:MirrorFacePose.Feature){
            size(feature.sx,feature.sy,feature.sz)
            at(home+Vec(feature.x,feature.y,feature.z))
            var q=resting*turnZ(feature.rz)
            if(feature.ry!=0f)q=q*turnY(feature.ry)
            if(feature.rx!=0f)q=q*turnX(feature.rx)
            rotate(q)
        }
        eyes[0]?.move(p.left)
        eyes[1]?.move(p.right)
        jaw?.show(p.open)
        line?.show(!p.open)
        (if(p.open)jaw else line)?.move(p.mouth)
    }

    fun face(closed: Float, shock: Float, dent: Float, open: Float, dazed: Boolean, t: Float,
             focus:Float=0f,crook:Float=0f,mouth:BalanceMouth=BalanceMouth.NORMAL,tired:Float=0f,
             wink:Float=0f,surge:BossSurge?=null) {
        val glare=orbitGlare!=null && OrbitTiming.glare(surge)
        orbitGlare?.show(glare)
        val radius=if(orbitGlare==null)1f else OrbitTiming.EYE_RADIUS
        for (i in eyes.indices) {
            val d=if (i==0) -1f else 1f
            eyes[i]?.run {
                if(orbitGlare!=null){
                    show(!glare)
                    if(glare)return@run
                }
                val flutter=if (dazed) .012f*sin(t*11.4f+i*3.14f) else 0f
                val big=radius*(1f+min(.64f,shock*(.43f+.178f*d)))
                val blink=max(closed,wink*d)
                size(big,big*max(.058f,(1f-blink)*(1f-.52f*focus+.21f*d*crook)),big)
                at(home+Vec(-.009f*focus*d,.021f*shock+flutter-.013f*focus+.019f*d*crook-.009f*tired,
                    .045f*shock-.025f*dent+.007f*abs(crook)))
                rotate(resting*turnZ(d*(.35f*shock+.14f*blink+.36f*focus-.27f*tired)+.22f*crook))
            }
        }
        if(glare && line!=null && (surge?.age?:0f)>=OrbitTiming.CLAMP_LIPS){
            jaw?.show(false)
            line.show(true)
            line.at(line.home+Vec(.004f,-.003f,.002f))
            line.rotate(line.resting*turnZ(PI.toFloat()-.072f))
            line.size(.79f,.79f+open*.47f,.72f)
            return
        }
        if (mouth!=BalanceMouth.NORMAL && line!=null) {
            // Use the single-colour lip for these poses. The open jaw has
            // fixed upward corners, teeth and a tongue even at a small scale.
            jaw?.show(false)
            line.show(true)
            if (mouth==BalanceMouth.PANTING) {
                line.at(line.home+Vec(0f,-.010f-.012f*open,-.003f-.089f*dent))
                line.rotate(line.resting*turnX(-.18f))
                line.size(.64f+.09f*open,3.1f+4.1f*open,2.25f+1.83f*open)
            } else if (mouth==BalanceMouth.STARTLED) {
                // Broaden the centre of the curved lip along the face tangent.
                // The two fine ends turn back into the cheek, leaving an oval.
                line.at(line.home+Vec(0f,-.021f,-.003f-.089f*dent))
                line.rotate(line.resting*turnX(-.22f))
                line.size(.75f+.12f*shock,7.8f+1.7f*shock,4.5f)
            } else {
                // Turn the arc down without mirroring the mesh normals. Relax
                // its depth as the corners now sit lower on the rounded face.
                val pain=if(mouth==BalanceMouth.HURT)min(1f,.58f+.62f*closed) else 0f
                line.at(line.home+Vec(.006f*crook,.001f+.007f*pain,.005f-.089f*dent))
                line.rotate(line.resting*turnZ(PI.toFloat()+.17f*crook))
                line.size(.81f+.19f*pain,1.59f+1.8f*pain,.43f+.10f*pain)
            }
            return
        }
        val wide = open>.244f
        line?.apply {
            show(!wide)
            if (!wide) {
                at(home+Vec(.009f*crook,0f,-.089f*dent+.005f*focus))
                size(1f+open*.19f,1f+open*1.49f-.59f*focus,1f)
                rotate(resting*turnZ(.15f*crook))
            }
        }
        jaw?.apply {
            show(wide)
            if (wide) {
                at(home+Vec(0f,0f,.007f-.066f*dent))
                rotate(resting*turnZ(.11f*crook))
                // Mouth geometry follows the curved face. Keep its perimeter on
                // the same surface even when a laugh exposes the teeth.
                size(.917f+.105f*open,.806f+.214f*open,1f)
            }
        }
    }
}

/** Bounded, independent pressure impulses. Analytic damped oscillators, so a
 * variable frame interval does not destabilize the solver or drop a rebound.
 * No inputs are inferred from frame count or a repeating punch action.
 */
internal class SoftTissue {
    // Time scale, vertical compression, pitch, lateral travel and wrist lift
    // for one unit of force. These values never modify the hit zone itself.
    private enum class Reaction(val speed:Float,val press:Float,val nod:Float,val shift:Float,val lift:Float){
        PLAIN(1f,.119f,-.143f,0f,0f),
        JAB(1.22f,.085f,-.103f,.007f,0f),
        CROSS(1f,.116f,-.138f,.011f,0f),
        HOOK(1.04f,.069f,-.042f,.033f,.025f),
        UPPER(1.03f,-.045f,-.168f,.009f,.154f),
        DOUBLE(.94f,.142f,-.116f,.006f,.056f),
        RAPID(1.48f,.064f,-.086f,.012f,0f),
        CHARGE(.81f,.153f,-.135f,.012f,.074f)
    }
    private class Wave {
        var age = 2f
        var fresh = false
        var peak = 0f
        var zone = 0
        var sign = 1f
        var arm = 0f
        var reaction = Reaction.PLAIN
        var charged = false
        var expressive = false
    }
    private val bank = Array(16) { Wave() }
    private var write = 0
    private var previous = -1f
    val weights = FloatArray(6)
    private val firstLobe = FloatArray(5)
    var compression = 0f
    var expression = 0f
    var tilt = 0f
    var press = 0f
    var nod = 0f
    var shift = 0f
    var leftArm = 0f
    var rightArm = 0f
    var wristLift = 0f
    private fun resetFrame(){
        weights.fill(0f)
        firstLobe.fill(0f)
        compression=0f
        expression=0f
        tilt=0f
        press=0f
        nod=0f
        shift=0f
        leftArm=0f
        rightArm=0f
        wristLift=0f
    }
    fun clear() {
        for (wave in bank) {
            wave.age=2f
            wave.fresh=false
        }
        resetFrame()
        previous=-1f
        write=0
    }

    fun contact(zone:String,power:Float,side:Int,exaggerate:Boolean=power>=.68f)=contact(zone,power,side,exaggerate,null)

    fun contact(zone:String,power:Float,side:Int,exaggerate:Boolean,punch:Punch?,
                charged:Boolean=punch==Punch.CHARGE) {
        // Preserve the order within a batched tracking sample. A genuine
        // simultaneous double is already a single, symmetric DOUBLE event.
        var i=(write+bank.size-1)%bank.size
        var offset=.016f
        while(i!=write && bank[i].fresh){
            val earlier=bank[i]
            earlier.age=.024f+offset*earlier.reaction.speed
            offset+=.016f
            i=(i+bank.size-1)%bank.size
        }
        val pulse=bank[write]
        write=(write+1)%bank.size
        pulse.zone=when {
            zone.equals("left",true) -> 1
            zone.equals("right",true) -> 2
            zone.equals("face",true) || zone.equals("head",true) -> 3
            zone.equals("chest",true) -> 4
            else -> 0
        }
        pulse.reaction=when(punch){
            null->Reaction.PLAIN
            Punch.JAB->Reaction.JAB
            Punch.CROSS->Reaction.CROSS
            Punch.HOOK->Reaction.HOOK
            Punch.UPPER->Reaction.UPPER
            Punch.DOUBLE->Reaction.DOUBLE
            Punch.RAPID->Reaction.RAPID
            Punch.CHARGE->Reaction.CHARGE
        }
        // Contact is already visible during the frozen frame of hit-stop.
        pulse.age=.024f
        pulse.fresh=true
        pulse.peak=power.coerceIn(0f,1f)
        pulse.expressive=exaggerate
        pulse.charged=charged
        val hand=if(side<0)-1f else 1f
        val flank=when(pulse.zone){1->-1f;2->1f;else->0f}
        pulse.arm=if(punch==null || punch==Punch.DOUBLE)0f else hand
        pulse.sign=when(punch){
            Punch.HOOK->-hand*.96f
            Punch.DOUBLE->flank*.35f
            Punch.UPPER->flank*.39f+hand*.13f
            else->if(flank==0f)hand*.52f else flank
        }
    }

    fun tick(time: Float) {
        val dt=if (previous<0f) 0f else time-previous
        previous=time
        resetFrame()
        for (wave in bank) {
            if (wave.age>1.31f) continue
            if (!wave.fresh && (dt<0f || dt>.6f)) { wave.age=2f; continue }
            val response=wave.reaction
            if (!wave.fresh) wave.age+=dt*response.speed
            wave.fresh=false
            if (wave.age>1.31f) continue
            val t=wave.age
            val z=wave.zone
            val a=wave.peak
            // Pressure radiates away from the primary contact over ~50 ms.
            // On a rapid alternating combo old waves keep their phase.
            val punch=1.5f*a*exp(-8.5f*t)*sin(25f*t)
            val delay=(t-.05f).coerceAtLeast(0f)
            val belly=1.32f*a*exp(-5.5f*delay)*sin(18f*delay)
            val ripples=1.04f*a*exp(-7.9f*delay)*sin(31f*delay)
            weights[z]+=punch
            // An older outward ripple must not cancel the new indentation.
            if(t<.126f)firstLobe[z]=max(firstLobe[z],.78f*punch)
            weights[5]+=belly*when(z) { 3 -> -.52f;4 -> -.89f;else -> 1f }
            if (z!=0) weights[0]-=ripples*.228f
            if (z!=4) weights[4]-=ripples*.172f
            if (z==0) { weights[1]-=.083f*ripples; weights[2]-=.083f*ripples }
            compression+=punch
            press+=punch*response.press
            nod+=punch*response.nod
            shift+=punch*wave.sign*response.shift
            // Let the near shoulder lead and the other arm trail it. A
            // returning wave cannot extrapolate a hand through the abdomen.
            val snap=max(0f,punch)
            val trail=max(0f,belly)
            val near=.90f*snap+.29f*trail
            val far=.49f*snap+.44f*trail
            leftArm+=if(wave.arm>0f)far else near
            rightArm+=if(wave.arm<0f)far else near
            wristLift+=punch*response.lift
            if(wave.charged){
                // The second swell follows the local dent into the belly.
                weights[5]+=.26f*belly
                press+=.036f*belly
                compression+=.18f*belly
            }
            if(wave.expressive)expression=max(expression,punch)
            tilt+=punch*wave.sign+.18f*belly*wave.sign
        }
        // Cap overlapping dents to keep the lips, skin and belly from inverting.
        for(i in firstLobe.indices)if(firstLobe[i]>0f)weights[i]=max(weights[i],firstLobe[i])
        for (i in weights.indices) weights[i]=weights[i].coerceIn(-.58f,1.07f)
        compression=compression.coerceIn(-.63f,1.12f)
        tilt=tilt.coerceIn(-.9f,.9f)
        press=press.coerceIn(-.094f,.192f)
        nod=nod.coerceIn(-.19f,.15f)
        shift=shift.coerceIn(-.034f,.034f)
        leftArm=leftArm.coerceAtMost(1f)
        rightArm=rightArm.coerceAtMost(1f)
        wristLift=wristLift.coerceIn(-.205f,.164f)
    }
}


/** Each plate kit was sampled from this exact fighter. The six blend channels
 * move rigid faces and flexible seams with the same impulse as skin. */
private class FittedKit(val root:Entity,private val form:Int) {
    private val nodes=arrayOf("Plate","ScarA","ScarB","PlateA","PlateB").map{root.findEntity(it)}
    private val controls=nodes.map{it?.let{node->findSoftBody(node)}}
    private var threshold=-2
    var dent=0f
        private set
    private val last=FloatArray(6){Float.NaN}
    init { Log.i("NaiKit","form=$form pieces=${nodes.count{it!=null}} controls=${controls.count{it!=null}}") }
    fun wear(remaining:Int,total:Int){
        dent=if(remaining<=0 || total<=0)0f else .165f*(1f-remaining.toFloat()/total).coerceIn(0f,1f)
        val next=when{
            remaining<=0 -> -1
            remaining==total -> 0
            remaining*2>total -> 1
            else -> 2
        }
        if(next==threshold)return
        threshold=next
        root.enabled=next>=0
        if(next>=0){
            for(i in 1..2)nodes[i]?.enabled=i<=next
            nodes[3]?.enabled=next==0
            nodes[4]?.enabled=next<2
            last.fill(Float.NaN)
        }
    }
    fun follow(values:FloatArray){
        if(threshold<0 || values.indices.all { abs(values[it]-last[it])<.0006f && (values[it]!=0f || last[it]==0f) })return
        for(i in 0..threshold)controls[i]?.write(values,form)
        if(threshold==0)controls[3]?.write(values,form)
        if(threshold<2)controls[4]?.write(values,form)
        values.copyInto(last)
    }
}
