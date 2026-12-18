package dev.naiquan

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import kotlin.math.*

/** Cosmetic companion. Fight owns all timing, sides, damage and outcomes.
 * The rig is a sibling of the fighter, never its hit surface or aiming target. */
internal class RikaCompanion(private val world:Entity){
    private class Arm(root:Entity,tag:String,val side:Int){
        val upper=root.bone("RikaUpper"+tag)
        val fore=root.bone("RikaFore"+tag)
        val hand=root.bone("RikaHand"+tag)
        val shoulder=V(side*.265f,.124f,-.008f)
    }
    private class Model(val root:Entity){
        val transform=root.transform()
        val head=root.bone("RikaHead")
        val jaw=root.bone("RikaJaw")
        val tail=root.bone("RikaTail")
        val arms=arrayOf(Arm(root,"L",-1),Arm(root,"R",1))
    }
    private var model:Model?=null
    private var side=1
    private var oldSide=1
    private var serial=-1
    private var blocking=0
    private var assisting=false
    private var repelled=false
    private var evade=false
    private var lastBeat=0f
    private var release=1f
    private var appearance=0f
    private val cannon=CompanionCast()
    var palm:V?=null;private set

    suspend fun prepare(){
        if(model!=null)return
        val root=Entity.loadSuspend("asset://frog/trail/rika.glb")
        try{
            root.enabled=false
            world.addChild(root)
            model=Model(root)
        }catch(failure:Throwable){
            root.destroy()
            throw failure
        }
    }

    fun hide(){
        model?.root?.let{if(it.selfEnabled)it.enabled=false}
        palm=null
        appearance=0f
    }

    fun reset(){
        hide()
        side=1;oldSide=1;serial=-1;blocking=0
        assisting=false;repelled=false;evade=false;lastBeat=0f;release=1f
    }

    fun draw(f:Fight,eye:V,chest:V,turn:Quat,size:Float,time:Float,dt:Float){
        val rig=model ?: return
        if(f.bossLogic?.kind!=TrailBoss.ECHO ||
            (f.phase!=Phase.INTRO && f.phase!=Phase.FIGHT) || f.follow!=Follow.NONE ||
            f.flight>0f || f.rescue || f.domain || f.transforming || f.paused || f.resuming){
            hide()
            return
        }
        val surge=f.surge?.takeIf { it.kind==TrailBoss.ECHO }
        val active=f.rikaAssist && surge==null
        if(active && serial!=f.rikaCueId){
            serial=f.rikaCueId
            oldSide=side
            side=if(f.guard==Guard.LEFT)-1 else 1
            evade=f.readRing==ReadRing.EVADE && f.dodge==Dodge.LEAN
            release=0f;repelled=false;blocking=f.playerBlockId
        }
        if(active){
            lastBeat=(1f-f.qte/f.window.coerceAtLeast(.001f)).coerceIn(0f,1f)
        }else if(assisting){
            // A perfect block, an interruption and a completed miss do not
            // share a pose. Never start a fresh strike on a cancelled cue.
            repelled=f.playerBlockId!=blocking || f.counter>0f
            release=0f
        }else release=(release+dt).coerceAtMost(1f)
        assisting=active
        appearance=(appearance+dt*3.6f).coerceAtMost(1f)
        // Re-enter an in-progress cast on its own clock after headset pause.
        cannon.sample(surge)
        appearance=max(appearance,cannon.weight)
        if(!rig.root.selfEnabled)rig.root.enabled=true
        palm=null

        val out=if(f.guard!=Guard.NONE && !active).19f else .35f
        val carry=if(active)1f else 1f-ramp(release,0f,out)
        val p=lastBeat
        val swap=if(oldSide==side)1f else ramp(if(active)p else p+release,0f,.30f)
        val x=oldSide+(side-oldSide)*swap
        val passing=1f-x*x
        val pull=ramp(p,.18f,.45f)*(1f-ramp(p,.43f,.70f))*carry
        val reach=ramp(p,.42f,.95f)*carry
        val parry=if(repelled)sin(3.14159f*(release/.43f).coerceAtMost(1f)).coerceAtLeast(0f) else 0f
        val idle=sin(2.29f*time)
        val fade=ramp(appearance,0f,1f)
        val cast=cannon.weight
        val k=size*.767f*(.73f+.27f*fade-.125f*passing)
        // Cross sides along an arc *behind* the torso, before extending a
        // hand. Even the longest fingertip stays behind the near guard plane.
        val range=V.dot(chest-eye,turn.rotateVector(FORWARD))
        val normalBack=max((.497f+.298f*passing+.211f*parry-.187f*reach)*size,.615f+1.22f*k-range)
        val normal=V(x*(.748f+.014f*idle+.031f*pull-.067f*reach)*size,
            (.134f+.027f*idle-.129f*passing+.039f*pull-.021f*reach-.178f*(1f-fade))*size,-normalBack)
        val offset=if(cast==0f)normal else blend(normal,cannon.shoulder(side,size,range),cast)
        val base=chest+turn.rotateVector(offset)
        val rotation=turn*yaw(-x*(.377f+.149f*reach-.177f*cast))*
            pitch(.029f*idle+.121f*reach-.151f*parry+cast*(.096f*cannon.gather-.115f*cannon.recoil))*
            bank(-x*(.042f*sin(time*1.42f)+.074f*pull+.067f*cast*cannon.load))
        rig.transform.setPosition(base)
        rig.transform.setQuaternion(rotation)
        rig.transform.setScaleVector(V(k,k,k))

        val head=yaw(x*(.087f+.056f*sin(time*1.84f)-.24f*cast*cannon.load))*
            pitch(-.076f+.031f*idle+.114f*reach-.064f*parry+.074f*cast*cannon.send)
        rig.head.setQuaternion(head)
        rig.jaw.setPosition(HEAD+head.rotateVector(HINGE))
        rig.jaw.setQuaternion(head*pitch(-.054f+.034f*idle+.119f*pull+.238f*reach-.043f*parry+
            cast*(.13f*cannon.load+.264f*cannon.send+.075f*cannon.recoil)))
        rig.tail.setQuaternion(yaw(.207f*sin(1.29f*time)-.26f*x*reach)*
            bank(.103f*sin(1.78f*time-.61f)-.087f*x-.18f*x*parry))

        for(arm in rig.arms){
            val s=arm.side.toFloat()
            val lead=arm.side==side
            val wind=if(lead)pull else 0f
            val drive=if(lead)reach else 0f
            val sweep=if(evade)drive else 0f
            val loose=if(!lead)reach else 0f
            val drift=sin(2.17f*time+.84f*s)
            var elbow=V(s*(.479f+.016f*drift+.067f*wind-.065f*drive+.074f*loose),
                -.16f+.018f*idle+.265f*wind+.284f*drive+.066f*loose,
                .021f+.121f*wind+.297f*drive-.078f*loose)
            var wrist=V(s*(.461f+.016f*drift+.129f*wind-.253f*drive-.088f*sweep+.112f*loose),
                -.473f+.029f*drift+.745f*wind+.535f*drive+.095f*loose+.081f*sweep,
                .265f+.211f*wind+.416f*drive-.182f*loose)
            if(parry>0f){
                elbow=blend(elbow,V(s*.418f,-.028f,.142f),parry)
                wrist=blend(wrist,V(s*.174f,.207f,.457f),parry)
            }
            var palmTurn=yaw(s*(.067f-.26f*sweep+.39f*wind))*
                pitch((-.13f+.085f*drift-.79f*drive-1.50f*wind-1.91f*parry).coerceAtLeast(-2.10f))*
                bank(s*(.118f*idle+.4f*wind-.47f*sweep))
            if(cast>0f){
                // The inside arm forms a third emitter beside the two frog
                // palms. The outside arm counterbalances the thrust.
                wrist=blend(wrist,cannon.wrist(s,!lead),cast)
                elbow=blend(elbow,cannon.elbow(arm.shoulder,wrist,s,!lead),cast)
                val facing=if(lead)yaw(s*.33f)*pitch(-.51f)*bank(-s*.49f)
                    else yaw(s*.17f)*pitch(-.721f-.39f*cannon.send)*bank(-s*.29f)
                palmTurn=Quat.nlerp(palmTurn,facing,cast)
            }
            link(arm.upper,arm.shoulder,elbow,.373f)
            link(arm.fore,elbow,wrist,.424f)
            arm.hand.setPosition(wrist)
            arm.hand.setQuaternion(palmTurn)
            if(active && lead || surge!=null && !lead)
                palm=base+rotation.rotateVector((wrist+palmTurn.rotateVector(PALM))*k)
        }
    }

    private fun link(tr:TransformComponent,from:V,to:V,rest:Float){
        val d=to-from
        val length=d.length().coerceAtLeast(.001f)
        val u=d/length
        val norm=sqrt((2f*(1f-u.y)).coerceAtLeast(0f))
        // Align the baked -Y bone with this segment. Round caps overlap.
        val q=if(norm<.001f)pitch(3.14159f) else Quat(-u.z/norm,0f,u.x/norm,.5f*norm)
        tr.setPosition(from)
        tr.setQuaternion(q)
        tr.setScaleVector(V(1f,length/rest,1f))
    }

    private companion object {
        val HEAD=V(0f,.235f,.137f)
        val HINGE=V(0f,.056f,.071f)
        val PALM=V(0f,-.095f,.031f)
        val FORWARD=V(0f,0f,-1f)
        fun Entity.transform()=requireNotNull(components[TransformComponent::class.java])
        fun Entity.bone(name:String)=requireNotNull(findEntity(name)).transform()
        fun pitch(a:Float)=Quat(sin(a*.5f),0f,0f,cos(a*.5f))
        fun yaw(a:Float)=Quat(0f,sin(a*.5f),0f,cos(a*.5f))
        fun bank(a:Float)=Quat(0f,0f,sin(a*.5f),cos(a*.5f))
        fun blend(a:V,b:V,t:Float)=a+(b-a)*t
        fun ramp(v:Float,a:Float,b:Float):Float{
            val t=((v-a)/(b-a)).coerceIn(0f,1f)
            return t*t*(3f-2f*t)
        }
    }
}
