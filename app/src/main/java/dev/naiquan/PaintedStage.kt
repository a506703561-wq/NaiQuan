package dev.naiquan

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import dev.naiquan.StageWave.Kind
import kotlinx.coroutines.CancellationException
import kotlin.math.*

/**
 * Three campaign panoramas per sheet. Steady play uses the original batched
 * mesh. Moving sectors share its textures and appear only at a transition.
 * World alignment comes from the scan, never from a new look direction.
 */
internal class PaintedStage(private val world:Entity,private val g:Club) {
    private class Layer(
        val root:Entity,
        val nodes:Map<Int,Entity>,
        val sectors:Map<Int,Entity>,
        val corona:Entity?=null,
        val fallback:Boolean=false
    ) {
        private var current=-1
        private var cut=false
        private var backing=false
        private var position:V?=null
        private var orientation:Quat?=null
        private var behind=false
        private var lastStretch=-1f
        private val sweeps=mutableMapOf<Int,StageSweep>()
        fun prepare(id:Int) {
            // Sheet mates that are not part of this bout need no material handles.
            val shell=sectors[id] ?: return
            if(id !in sweeps)StageSweep.find(shell,id)?.let{sweeps[id]=it}
        }
        fun scale(id:Int,required:Float,streetScale:Float) =
            if(id==SHINJUKU && !fallback)streetScale else SceneryShell.scale(id,required,fallback)

        fun paint(id:Int,wave:StageWave?,at:V,q:Quat,stretch:Float,
                  back:Boolean=false,keepBase:Boolean=false) {
            val sweep=sweeps[id]
            val opening=wave!=null && sweep!=null
            val duplicate=opening && keepBase
            if(id!=current || opening!=cut || backing!=duplicate){
                if(cut)sweeps[current]?.display(null)
                if(backing)nodes[current]?.stageAt(V.ZERO,stageYaw(0f))
                for((key,node) in nodes)node.stageShow(key==id && (!opening || duplicate))
                if(duplicate)nodes[id]?.stageAt(V.UP*(-.049f),stageYaw(0f),1.022f)
                current=id
                cut=opening
                backing=duplicate
            }
            if(opening)sweep?.display(wave)
            val city=id==SHINJUKU && !fallback
            if(position!=at || orientation!=q || behind!=back || lastStretch!=stretch){
                val k=if(back)1.022f else 1f
                val transform=root.stagePose
                transform.setPosition(at)
                transform.setQuaternion(q)
                transform.setScaleVector(V(k*stretch,if(city)k*stretch else k,k*stretch))
                lastStretch=stretch
                position=at
                orientation=q
                behind=back
            }
            root.stageShow(true)
        }
    }
    private val slots=mutableMapOf<Int,Layer>()
    private var front:Layer?=null
    private var behind:Layer?=null
    private var intro:Int?=null
    private var room:Int?=null
    val streetSelected get()=room==SHINJUKU
    private var previous:Kind?=null
    private var anchor=V.ZERO
    private var anchorScale=1f
    private var crackRotation=stageYaw(0f)
    private var realmCenter=V.ZERO
    private var realmFacing=stageYaw(0f)
    private var summonedBy:Fight?=null
    private val ambience=StageAtmosphere(world,g)
    private val decor=StageDecor(world,g.context.assets)
    private val hallFence=RingExclusion()
    private val realmFence=RingExclusion()
    private var lastFrame=0f
    var sceneTime=0f
        private set
    private var damageBout:Fight?=null
    private var impulseBy:Fight?=null
    private var priorHits=0
    private var damaged=0
    private var damageSince=0f
    private var shockAt=-10f
    private var breakSeen=0
    val rainScale get()=max(1f,hallFence.requiredRadius/3.04f)
    private val loader=StageSheetLoader(g.context)

    fun relocated(){
        summonedBy=null
        previous=null
    }

    suspend fun preload(style:Int?,cinematic:Int?,domain:Boolean) {
        val hall=style?.let{halls[it.coerceIn(1,halls.size)-1]}
        val required=listOfNotNull(hall,cinematic,ENEMY.takeIf{domain && g.fight?.level==21},
            PLAYER.takeIf{domain && g.book.awoken && g.practice==null && g.fight?.level!=0}).toSet()
        for(layer in slots.values.toSet()) {
            if(required.none{slots[it]===layer}){
                if(front===layer)front=null
                if(behind===layer)behind=null
                layer.root.destroy()
                slots.keys.removeAll{slots[it]===layer}
            }
        }
        if(g.page==Page.PLAY || g.masterAngry)ambience.attachLight()
        if(cinematic!=null)ambience.prepareCracks()
        for(id in required)if(id !in slots)load(id)
        if(cinematic!=null)slots[cinematic]?.prepare(cinematic)
        decor.preload(required)
        room=if(hall==SHINJUKU && (!decor.hasStreet || slots[SHINJUKU]?.fallback==true)){
            // A street without its blocks is only sky and asphalt. Keep a
            // complete hall if the platform could not import either mesh.
            if(1 !in slots)load(1)
            1
        }else hall
        intro=cinematic
    }

    private suspend fun load(id:Int) {
        val single=halls.indexOf(id)
        val sheet=sheets.indexOfFirst{id in it}
        val name=when{
            id==PLAYER->"dawn"
            id==SHINJUKU->"shinjuku"
            single>=0->"venue"+(single+1)
            else->"gallery$sheet"
        }
        val keys=if(sheet>=0)sheets[sheet] else intArrayOf(id)
        var owned:Entity?=null
        try {
            val model=if(id==PLAYER || id==SHINJUKU)Entity.loadSuspend("asset://arena/$name.glb")
                      else loader.load(name)
            owned=model
            model.enabled=false
            val nodes=mutableMapOf<Int,Entity>()
            val cuts=mutableMapOf<Int,Entity>()
            for(key in keys){
                val node=model.findEntity("Stage$key")
                if(node==null || node===model || node in nodes.values){
                    check(sheet<0){"Stage$key missing from $name"}
                }else{
                    nodes[key]=node
                    node.enabled=false
                }
                if(id!=PLAYER)model.findEntity("Sweep$key")?.let{shell->
                    shell.enabled=false
                    if(key in nodes)cuts[key]=shell
                }
            }
            val sun=if(id==PLAYER)model.findEntity("SunDisc") else null
            world.addChild(model)
            val layer=Layer(model,nodes,cuts,sun)
            keys.forEach{slots[it]=layer}
            owned=null
            Log.i("NaiQuanStage","Loaded $name, "+keys.size+" views, "+cuts.size+" detachable panoramas")
        } catch(e:CancellationException){
            throw e
        } catch(e:Exception){
            Log.w("NaiQuanStage","$name unavailable, loading low-detail stage $id",e)
            val fallback=when(id){PLAYER->10; SHINJUKU->1; else->id}
            val model=Entity.loadSuspend("asset://arena/stage$fallback.glb")
            model.enabled=false
            world.addChild(model)
            slots[id]=Layer(model,emptyMap(),emptyMap(),fallback=true)
        } finally {
            owned?.destroy()
        }
    }

    /** Use a world-locked launch target for a tear, or the actual landing for a ripple. */
    private fun wave(origin:V,rotation:Quat,eye:V,facing:Quat,stretch:Float):StageWave? {
        val f=g.fight
        val kind:Kind
        val progress:Float
        when {
            g.page==Page.WAKE ->{
                kind=if(g.secretAccepted)Kind.FALL else Kind.RISE
                progress=if(g.secretAccepted)(g.age-8f)/7f else (g.age-2f)/1.46f
            }
            g.page==Page.ENDING ->{
                kind=Kind.SHATTER
                progress=g.age/.95f
            }
            f==null ->return null
            f.phase==Phase.INTRO ->{
                val remain=f.bout.intro-f.phaseTime
                if(f.phaseTime<1.11f) {
                    kind=Kind.RISE
                    progress=f.phaseTime/1.11f
                } else if(remain<.83f){
                    kind=Kind.FALL
                    progress=1f-remain/.83f
                } else return null
            }
            f.phase==Phase.IMPACT && !f.firstSecretWin ->{
                val ko=((f.phaseTime-.30f)/1.80f).coerceIn(0f,1f)
                val contact=if(f.allRings).46f else .61f
                if(ko<contact)return null
                kind=if(f.allRings)Kind.SHATTER else Kind.RIPPLE
                progress=(ko-contact)/(1f-contact)
            }
            else ->return null
        }
        if(progress>=1f && kind==Kind.RISE)return null
        if(kind!=previous){
            // Intersect the ray with the inner face of the cylindrical wall.
            // The contact point stays fixed as the player looks to the side.
            val head=if(g.motion.headValid)g.motion.head else eye
            val d=facing.rotateVector(V(0f,0f,-1f))
            val delta=V(head.x-origin.x,0f,head.z-origin.z)
            val dot=V.dot(delta,d)
            val radius=10.22f*stretch
            val path=(-dot+sqrt(max(0f,dot*dot+radius*radius-V.dot(delta,delta)))).coerceIn(1.8f,2f*radius)
            anchor=if(kind==Kind.SHATTER)head+d*path else g.arena.chest
            anchorScale=stretch
            crackRotation=facing
        }else if(kind==Kind.SHATTER && anchorScale!=stretch){
            val k=stretch/anchorScale
            anchor=V(origin.x+(anchor.x-origin.x)*k,anchor.y,origin.z+(anchor.z-origin.z)*k)
            anchorScale=stretch
        }
        return StageWave(kind,progress.coerceIn(0f,1f),anchor,origin,rotation,stretch)
    }

    // The second hand may land a light or guarded punch in the same sample.
    // Pursuit misses resolve at power one even if charged. The KO barrage
    // uses power one for every contact, including a valid charged hit.
    fun contact(f:Fight){
        if(!f.hitBlocked && (f.hitPower>=2 || f.phase==Phase.BARRAGE && f.hitType==Punch.CHARGE))
            impulseBy=f
    }

    private fun streetDamage(f:Fight?,onStreet:Boolean,suspended:Boolean):Int {
        val impulse=impulseBy
        impulseBy=null
        // Repeating a training exercise resets its stats on the same Fight.
        if(f!==damageBout || f!=null && f.training && f.hits<priorHits){
            damageBout=f
            damaged=0
            breakSeen=0
            shockAt=-10f
        }
        if(f==null)return 0
        priorHits=f.hits
        val broken=f.breakStartId!=breakSeen && f.breakStartAge<.12f
        breakSeen=f.breakStartId
        // Consume contacts even while another stage is up. They must neither
        // replay nor reserve the next debris volley when the street returns.
        if(suspended)return damaged
        if(!onStreet)shockAt=-10f
        // Next-round selection and READY may still hold the previous Fight.
        if(g.page!=Page.PLAY)return if(g.page==Page.RESULT)damaged else 0
        if(!streetSelected)return 0
        // A fresh impulse cannot restart a stone in mid-air.
        if(onStreet && (impulse===f || broken) && sceneTime-shockAt>=1.66f)shockAt=sceneTime
        val loss=if(f.training || f.level==0)f.hits/28f else 1f-f.enemyHp/f.maxEnemyHp
        val target=when{
            loss>=.80f ->4
            loss>=.56f ->3
            loss>=.32f ->2
            loss>=.09f ->1
            else ->0
        }
        if(damaged<target && (damaged==0 || sceneTime-damageSince>=.25f)){
            damageSince=sceneTime
            damaged++
        }
        return damaged
    }

    fun display(
        hall:Boolean,cinematic:Boolean,domain:Boolean,origin:V,rotation:Quat,
        eye:V,facing:Quat,opponent:V,plan:ArenaBoundary,prop:(String,String)->Entity
    ):Entity? {
        val fight=g.fight
        // Club.time keeps running on menus and while the hands are missing.
        // Retain one clock for the city, the realm and the combat lighting.
        val suspended=fight!=null && (g.page==Page.PAUSE || g.continueFight ||
            g.page==Page.PLAY && (fight.paused || fight.resuming || fight.canSkip))
        if(!suspended)sceneTime+=(g.time-lastFrame).coerceAtLeast(0f)
        lastFrame=g.time
        if(fight!==damageBout)previous=null
        if(fight!==summonedBy || fight==null || fight.aura<=0f)summonedBy=null
        // Reserve scenery clearance for the entire bout, so walls never
        // move with the animation. This does not resize the physical ring.
        val margin=when(fight?.takeIf{g.page==Page.PLAY && !it.training}?.bossLogic?.kind){
            TrailBoss.RIFT->3.35f  // (1.82 m travel + .83 m roof depth) at 125%
            else->0f               // ECHO and ORBIT own independent closed scenes
        }
        hallFence.update(plan,origin,rotation,margin)
        val id=when {
            !hallFence.valid->null
            domain->if(fight!=null && !fight.domain && fight.aura>0f)PLAYER else ENEMY
            cinematic->intro
            hall->room
            else->null
        }
        if(id==PLAYER && summonedBy==null){
            // Lock the summoned stage to the initial gesture, not to subsequent head movement.
            val head=g.motion.head
            realmCenter=V(head.x,origin.y,head.z)
            realmFacing=facing
            summonedBy=fight
        }
        val fence=if(id==PLAYER)realmFence.also{it.update(plan,realmCenter,realmFacing)} else hallFence
        val incoming=id?.let{slots[it]}?.takeIf{fence.valid}
        val zoom=if(room==SHINJUKU && hallFence.valid)decor.streetScale(hallFence) else 1f
        val stretch=if(id!=null && incoming!=null)incoming.scale(id,fence.requiredRadius,zoom) else 1f
        val cut=if(incoming!=null && cinematic && !domain &&
            (room!=id || fight?.phase==Phase.IMPACT))
            wave(origin,rotation,eye,facing,stretch) else null
        // Hide during passthrough without moving a half-broken wall to the
        // user's new gaze. A new scan explicitly invalidates this anchor.
        val interrupted=suspended || !g.motion.headValid
        if(cut!=null || !interrupted)previous=cut?.kind
        // In persistent VR the selected hall stays behind an incoming sheet.
        // In MR the open facets reveal the headset's own passthrough instead.
        val back=if(cut!=null && g.immersive)room?.let{slots[it]} else null
        if(front!==incoming && front!==back)front?.root?.stageShow(false)
        if(behind!==incoming && behind!==back)behind?.root?.stageShow(false)
        front=incoming
        behind=back
        if(back!=null && back!==incoming){
            val hallId=requireNotNull(room)
            val base=back.scale(hallId,hallFence.requiredRadius,zoom)
            // Keep the hall outside an enlarged cinematic shell. The street
            // already sits on an 85 m dome, far behind the old 10.75 m sky.
            val depth=if(hallId==SHINJUKU && !back.fallback)max(base,stretch*10.75f/85f)
                else max(base,stretch)
            back.paint(hallId,null,origin-V.UP*.049f,rotation,depth,back=true)
        }
        if(id!=null && incoming!=null){
            if(id==PLAYER) {
                incoming.paint(id,null,realmCenter,realmFacing,stretch)
                incoming.corona?.stagePose?.setQuaternion(stageBank(sceneTime*.32f))
            } else incoming.paint(id,cut,origin,rotation,stretch,keepBase=back===incoming)
        }
        // Visibility comes from the same gate as the opaque sky. Returning
        // to passthrough hides both sets, even midway through a transition.
        val damage=streetDamage(fight,incoming!=null && id==SHINJUKU,suspended)
        decor.display(if(incoming!=null)id else null,if(back!=null)room else null,
            if(id==PLAYER)realmCenter else origin,if(id==PLAYER)realmFacing else rotation,
            g.motion.head,sceneTime,cut,fence,damage,
            if(g.page==Page.PLAY)sceneTime-shockAt else Float.POSITIVE_INFINITY,interrupted)
        ambience.rift(cut,crackRotation)
        ambience.draw(hall,cinematic,domain,origin,rotation,opponent,hallFence,sceneTime,prop)
        return incoming?.root
    }

    private companion object {
        const val ENEMY=23
        const val PLAYER=24
        val halls=intArrayOf(1,6,10,SHINJUKU)
        val sheets=listOf(intArrayOf(0,2,3),intArrayOf(4,5,7),intArrayOf(8,9,11),
            intArrayOf(12,13,14),intArrayOf(15,16,17),intArrayOf(18,19,20),intArrayOf(21,22,23))
    }
}
