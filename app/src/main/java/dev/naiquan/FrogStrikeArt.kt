package dev.naiquan

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import dev.naiquan.ImpactParticles.Burst
import dev.naiquan.ImpactParticles.Tint
import kotlin.math.*

/** A short afterimage of the committed movement. The normal and three-colour
 * controls retain sole ownership of targets, arrows, shields and countdowns. */
internal class FrogStrikeArt(
    private val prop:(String,String)->Entity,
    private val particles:ImpactParticles
){
    private val assets=Array(13){"strike_$it"}
    private val ready=BooleanArray(13)
    private val techniques=arrayOf(
        arrayOf("cast_pull","cast_push","cast_violet"),
        arrayOf("cast_cross","cast_slice","cast_lattice"),
        arrayOf("cast_echo")
    )
    private val equipped=BooleanArray(TrailBoss.entries.size)
    private var emitted=false

    fun reset(){emitted=false}

    suspend fun prepare(f:Fight,templates:MutableMap<String,Entity>){
        if(f.level !in 1..20 || f.chaos!=null)return
        f.bossLogic?.let{boss->
            val id=boss.kind.ordinal
            if(!equipped[id]){
                for(name in techniques[id])if(name !in templates)
                    templates[name]=Entity.loadSuspend("asset://arena/$name.glb")
                equipped[id]=true
            }
            // A spar can be the first encounter this session. It uses the
            // volley effects, but only a later live bout can cross 30% HP.
            if(!f.training)for(name in SurgeArt.assets(boss.kind))if(name !in templates)
                templates[name]=Entity.loadSuspend("asset://arena/$name.glb")
            if(!f.training && boss.kind==TrailBoss.ORBIT)for(name in OrbitDefeat.assets)
                if(name !in templates)templates[name]=Entity.loadSuspend("asset://arena/$name.glb")
            return
        }
        if(!f.training)prepareForm(f.foe,templates)
    }

    suspend fun prepareForm(k:Int,templates:MutableMap<String,Entity>){
        if(k !in 1..12 || ready[k])return
        val name=assets[k]
        templates[name]=Entity.loadSuspend("asset://arena/$name.glb")
        ready[k]=true
    }

    fun draw(f:Fight,rig:FrogRig,eye:V,rot:Quat,scale:Float,p:Float){
        val k=f.foe
        // The legacy warning has no readId. Both clocks advance through the
        // same early windup before a spark can be released on this beat.
        if(p<.26f)emitted=false
        val boss=f.bossLogic
        if(boss!=null){
            if(!equipped[boss.kind.ordinal] || f.rikaAssist || f.overtime || f.freeze>0f ||
                f.rageAttack || f.ropeAttack || p<.055f || p>.74f)return
            // Use the frozen move, including in classic mode. Names may change with localisation.
            val index=boss.castIndex ?: return
            val mesh=techniques[boss.kind.ordinal].let{it[index.coerceAtMost(it.lastIndex)]}
            val u=(p-.055f)/.685f
            val size=scale*sqrt(sin(3.14159f*u).coerceAtLeast(0f))*(if(f.readRing!=null).87f else 1f)
            if(f.guard!=Guard.RIGHT)stroke(f,rig,eye,rot,scale,0,-1,u,size,1,mesh)
            if(f.guard!=Guard.LEFT)stroke(f,rig,eye,rot,scale,0,1,u,size,1,mesh)
            return
        }
        if(k !in 1..12 || !ready[k] || f.level !in 1..20 || f.training || f.chaos!=null ||
            f.overtime || f.rageAttack || f.ropeAttack ||
            f.windmillBeat>=0 || f.guard==Guard.BOTH && k!=12 || f.freeze>0f ||
            f.showBreak && f.breakGainAge<.27f)return
        val reading=f.readRing!=null
        val beat=f.school.beat.coerceAtLeast(1)
        val start=when(k){
            5->if(beat>1).33f else .19f
            12->.025f
            else->.07f
        }
        val end=if(reading).74f else .88f
        if(p<=start || p>=end)return
        val u=(p-start)/(end-start)
        val strength=sin(3.14159f*u)
        val full=if(beat>=f.school.length && beat>1)1.08f else 1f
        val size=scale*(if(reading).71f else 1f)*full*sqrt(strength)
        val side=when(f.guard){
            Guard.LEFT->-1
            Guard.RIGHT->1
            else->0
        }
        // Never invent a second attacking arm on a frontal or lateral move.
        if(f.guard==Guard.BOTH){
            stroke(f,rig,eye,rot,scale,k,-1,u,size,beat)
            stroke(f,rig,eye,rot,scale,k,1,u,size,beat)
        }else stroke(f,rig,eye,rot,scale,k,side,u,size,beat)
    }

    private fun stroke(f:Fight,rig:FrogRig,eye:V,rot:Quat,scale:Float,k:Int,side:Int,
                       u:Float,size:Float,beat:Int,cast:String?=null){
        val s=if(side<0)-1f else 1f
        val anchor=when(k){
            2,3->rig.surface(Part.BELLY)
            else->rig.wrist(if(side<0)-1 else 1)
        } ?: return
        // Begin behind the leading knuckles. The two armless forms instead
        // leave a wake beside the moving skin, below the active weak point.
        val offset=when(k){
            0->V(s*(.144f+.04f*u),.058f,-.064f)
            2->V(s*(.23f+.044f*u),-.132f-.07f*u,-.088f)
            3->V(s*.31f,-.037f,-.10f)
            4->V(.114f*s,-.042f,-.028f)
            6,10->V(.107f*s,.02f,-.042f)
            7,8->V(.134f*s,.056f,-.063f)
            12->V(.126f*s,.005f,-.047f)
            else->V(.103f*s,.036f,-.039f)
        }
        val at=anchor+rot.rotateVector(offset*scale)
        val delta=at-eye
        val forward=rot.rotateVector(FORWARD)
        val depth=V.dot(delta,forward)
        if(depth<.37f || depth<.49f*scale)return
        val r=size*when(k){
            0->if(cast=="cast_violet" || cast=="cast_lattice").122f else .10f
            2,3->.109f
            4,7,8,12->.092f
            9,11->.064f+.006f*beat.coerceAtMost(3)
            else->.079f
        }
        if(r<.009f)return
        val clear=f.readPart ?: f.opening
        if(clear!=null){
            val mark=rig.surface(clear) ?: return
            val toward=mark-eye
            // Project both centres onto the afterimage's depth plane. Physical
            // separation alone cannot prevent one eye seeing a blocked ring.
            val markDepth=V.dot(toward,forward).coerceAtLeast(.12f)
            val ratio=depth/markDepth
            val radius=(if(f.readPart!=null).185f else .127f)*scale*ratio+1.23f*r+.035f
            if((delta-toward*ratio).length()<radius)return
        }
        val angle=when(k){
            0->when(cast){
                "cast_pull"->u*5.7f
                "cast_push"->-u*3.8f
                "cast_violet"->u*7.6f
                "cast_echo"->.26f-u*.77f
                else->u*.35f-.17f
            }
            1->.22f-.63f*u
            2->.38f-.71f*u
            3->.18f*sin(u*6.28f)
            4->.39f-.78f*u
            5->-.29f+.61f*u
            6->-.35f+u*.7f
            7->u*1.48f-.67f
            8->if(side==0)1.1f-u*2.3f else -.46f+u*.89f
            9->(beat-2)*.24f+.35f*u
            10->-u*3.35f
            11->u*.8f-.4f
            else->u*.71f-.43f
        }
        val q=rot*roll(angle*s)*turn(if(side<0)3.14159f-.24f else .24f)
        val stretch=when(k){
            0->when(cast){
                "cast_slice","cast_cross"->V(r*(.78f+.70f*u),r,r)
                "cast_echo"->V(r*(1.3f-.7f*u),r,r)
                else->V(r,r,r)
            }
            1->V(r*(.67f+u),r,r)
            3->V(r,r*(.36f+1.28f*u),r)
            6->V(r*(.48f+.99f*u),r,r)
            10->V(r*(1.22f-.59f*u),r,r)
            else->V(r,r,r)
        }
        val node=prop(cast ?: assets[k],if(side<0)"styleL" else "styleR")
        val tr=requireNotNull(node.components[TransformComponent::class.java])
        tr.setPosition(at)
        tr.setQuaternion(q)
        tr.setScaleVector(stretch)
        // At most one low-priority packet on the real attacking side. Never
        // add a side or another colour to a central move or an attack target.
        if(!emitted && side!=0 && f.guard!=Guard.BOTH && u in .42f.. .68f &&
            f.readRing!=ReadRing.HIT && !f.armored &&
            !(f.showBreak && f.breakValue>=75f)){
            emitted=true
            val tint=if(f.readRing!=null)Tint.PEARL else if(cast!=null)when(cast){
                "cast_pull"->Tint.AQUA
                "cast_echo","cast_violet"->Tint.VIOLET
                else->Tint.RED
            }else when(k){
                2,4,9,10->Tint.AQUA
                5,11,12->Tint.VIOLET
                6,7->Tint.GOLD
                else->Tint.PEARL
            }
            val flow=if(k==10)-s else s
            particles.emit(at,rot.rotateVector(V(flow*.75f,.26f,-.34f)),Burst.CHARGE,tint)
        }
    }

    private fun roll(a:Float)=Quat(0f,0f,sin(a*.5f),cos(a*.5f))
    private fun turn(a:Float)=Quat(0f,sin(a*.5f),0f,cos(a*.5f))
    private companion object { val FORWARD=V(0f,0f,-1f) }
}
