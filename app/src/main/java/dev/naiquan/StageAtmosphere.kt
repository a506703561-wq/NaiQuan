package dev.naiquan

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.SpotLightComponent
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import kotlinx.coroutines.CancellationException
import kotlin.math.*

/** The world owns the spot and the cracks. Spectators use RingWorld's prop pool. */
internal class StageAtmosphere(private val world:Entity,private val g:Club) {
    private var lamp:Entity?=null
    private var spot:SpotLightComponent?=null
    private var tone=-1
    private var level=-1f
    private var origin:V?=null
    private var fracture:Entity?=null
    private var branches=emptyList<Entity>()
    private var missed=false
    private val warm=Color4(1f,.845f,.648f,1f)
    private val red=Color4(1f,.229f,.163f,1f)
    private val lilac=Color4(.6f,.36f,1f,1f)
    private val violet=Color4(.79f,.12f,.97f,1f)
    private val cyan=Color4(.15f,.79f,1f,1f)
    private val dawn=Color4(1f,.747f,.36f,1f)
    private val downward=Quat(-sin(.705f),0f,0f,cos(.705f))

    fun attachLight(){
        if(lamp!=null || missed)return
        val holder=Entity()
        try {
            holder.enabled=false
            val source=SpotLightComponent(warm,235f,5.5f,.36f,.64f,false)
            holder.components[SpotLightComponent::class.java]=source
            world.addChild(holder)
            lamp=holder
            spot=source
        } catch(e:Exception) {
            holder.destroy()
            missed=true
            Log.w("NaiQuanStage","Local ring light unavailable",e)
        }
    }

    suspend fun prepareCracks() {
        if(fracture!=null)return
        var model:Entity?=null
        try {
            val sheet=Entity.loadSuspend("asset://arena/rifts.glb")
            model=sheet
            sheet.enabled=false
            branches=List(3){requireNotNull(sheet.findEntity("Crack$it"))}
            world.addChild(sheet)
            fracture=sheet
        } catch(e:Exception) {
            model?.destroy()
            if(e is CancellationException)throw e
            Log.w("NaiQuanStage","Impact seams unavailable",e)
        }
    }

    fun rift(wave:StageWave?,facing:Quat) {
        val layer=fracture ?: return
        val show=wave!=null && wave.broken && wave.progress<.775f
        layer.stageShow(show)
        if(!show)return
        val t=wave.progress
        val fade=1f-soften((t-.47f)/.305f)
        // The crack lies on the same wall for the duration of the shot.
        val at=wave.focus+(wave.origin-wave.focus)*.034f
        layer.stageAt(at,facing,3.82f*fade*wave.stretch)
        for(i in branches.indices) {
            val limb=branches[i]
            val bloom=soften((t-i*.065f)/.086f)
            limb.stageShow(bloom>.004f)
            if(bloom>.004f)limb.stagePose.setScaleVector(V(bloom,bloom,1f))
        }
    }

    fun draw(
        hall:Boolean,cinematic:Boolean,domain:Boolean,center:V,rotation:Quat,
        opponent:V,fence:RingExclusion,time:Float,prop:(String,String)->Entity
    ){
        val f=g.fight
        val combat=g.page==Page.PLAY && f!=null && g.scanned && g.motion.headValid
        lamp?.stageShow(combat)
        if(!combat){
            origin=null
            return
        }
        val active=spot
        if(active!=null) {
            val cast=f.surge?.takeUnless{it.retreating && it.retreatAge<SurgeRetreat.PLANT}
            val color=when{
                cast!=null && cast.outro<.86f->when(cast.kind){
                    TrailBoss.RIFT->1
                    TrailBoss.ORBIT->2
                    TrailBoss.ECHO->if(cast.passed)5 else 4
                }
                f.overtime -> 1
                f.domain -> 2
                f.aura>0f -> 3
                else -> 0
            }
            if(tone!=color){
                active.color=when(color){1->red;2->lilac;3->dawn;4->violet;5->cyan;else->warm}
                tone=color
            }
            val seconds=if(f.phase==Phase.INTRO)f.phaseTime else time
            val energy=when{
                cast!=null->{
                    val delta=when(cast.kind){
                        TrailBoss.RIFT->-.42f
                        TrailBoss.ORBIT->.38f
                        TrailBoss.ECHO->{
                            val fire=cast.releaseAge
                            val squeeze=soften((fire+.47f)/.39f)
                            val release=soften((fire+.05f)/.16f)
                            val clash=1f-soften(abs(fire-EchoTiming.BEAT)/.19f)
                            .20f-.42f*squeeze+.65f*release-.22f*soften((fire-.11f)/.43f)+.16f*clash
                        }
                    }
                    .85f+(delta*soften(cast.charge)+.15f*(1f-soften(cast.answerAge/.27f)))*
                        (1f-soften(cast.outro))
                }
                f.domainRescue -> .32f
                f.phase==Phase.INTRO -> .43f+.66f*soften(f.phaseTime/1.15f)
                f.phase==Phase.IMPACT -> 1.1f+.47f*(1f-soften(f.phaseTime/.48f))
                f.phase==Phase.VICTORY -> .94f+.12f*sin(seconds*2.2f)
                f.overtime -> .84f+.14f*sin(seconds*3.7f)
                f.aura>0f -> 1.38f
                else -> .85f+.035f*sin(seconds*2.85f)
            }
            if(abs(level-energy)>.007f){
                active.intensity=235f*energy
                level=energy
            }
            val target=if(opponent==V.ZERO)center else opponent
            val point=V(target.x,g.floor+3.64f,target.z)
            val old=origin
            // A jump in tracking never sends the lamp across the room.
            val focus=if(old==null||(point-old).length()>1.68f)point else old+(point-old)*.184f
            origin=focus
            val offset=rotation.rotateVector(V(.12f*sin(seconds*1.57f),0f,.416f))
            lamp?.stageAt(focus+offset,rotation*downward)
        }
        if(hall || cinematic || domain || g.vr || f.domainRescue || f.surge?.retreating==false ||
            f.phase!=Phase.FIGHT && f.phase!=Phase.VICTORY)return

        // Two short banks along the back corners. Reuse the scanned centre and
        // remain below the opponent's face. Never place viewers next to the head.
        if(!fence.valid)return
        // Seats rotate along the tangent. Their local depth is ±0.095 m,
        // including heads and arms, scaled at most 0.67. Vertical cheers
        // never change the XZ footprint of either bank.
        val radius=max(1.64f,fence.requiredRadius+.08f)
        val cheer=when{
            f.phase==Phase.VICTORY -> .117f
            f.flight>0f -> .082f
            f.overtime -> .067f
            else -> .021f
        }
        for(i in 0..1) {
            val q=rotation*stageYaw(if(i==0)-.939f else .939f)
            val lift=cheer*(.5f+.5f*sin(time*7.25f+i*2.76f))
            val seat=center+q.rotateVector(V(0f,.395f+lift,-radius))
            val d=seat-g.motion.head
            val relative=V(d.x,0f,d.z)
            val length=relative.length()
            if(length<.92f || (seat-opponent).length()<.73f)continue
            val scale=min(.67f,length*.346f)
            prop("crowd$i","seats$i").stageAt(seat,q,scale)
        }
    }
}

