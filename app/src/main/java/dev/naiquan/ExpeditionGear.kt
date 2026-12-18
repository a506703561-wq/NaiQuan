package dev.naiquan

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import dev.naiquan.ImpactParticles.Burst
import dev.naiquan.ImpactParticles.Tint
import kotlin.math.*

/** Optional fittings for the real glove and armour meshes. Every part borrows
 * a pooled instance from RingWorld, with no independent tracking or timers. */
internal class ExpeditionGear(
    private val templates:MutableMap<String,Entity>,
    private val prop:(String,String)->Entity,
    private val particles:ImpactParticles
){
    private val sleeves=HashMap<TrailItem,String>()
    private val gauges=Array(6){"gear_shield$it"}
    private val pieces=Array(6){"shieldChip$it"}
    private val wards=Array(4){"gear_ward$it"}
    private val splinters=Array(5){"foeShieldChip$it"}
    private val left="expeditionL"
    private val right="expeditionR"
    private var owner:TrailPower?=null
    private var absorbed=0f
    private var vitality=0f
    private var shield=0f
    private var glowAge=1f
    private var age=1f
    private var count=0
    private var origin=V.ZERO
    private var axis=Quat(0f,0f,0f,1f)
    private var scale=1f
    private var crushed=false
    private var enemyPoints=-1f
    private var enemySource=V.ZERO
    private var enemyAxis=axis
    private var enemyAge=1f
    private var enemyScale=1f
    private var enemyBroken=false

    private suspend fun load(name:String){
        if(name !in templates)templates[name]=Entity.loadSuspend("asset://arena/$name.glb")
    }

    suspend fun prepare(match:TrailMatch?,armoured:Boolean){
        if(armoured){
            load("gear_rim")
            load("gear_fault")
        }
        if(match!=null && match.foeShield>0f){
            for(i in 1..3)load(wards[i])
            load("gear_shard")
        }
        val glove=match?.build?.glove ?: return
        if(glove in sleeves)return
        val asset=glove.sleeve
        load(asset)
        for(i in 1..5)load(gauges[i])
        load("gear_shard")
        sleeves[glove]=asset
    }

    fun reset(){
        owner=null
        glowAge=1f
        age=1f
        enemyPoints=-1f
        enemyAge=1f
    }

    private fun Entity.position(at:V,rot:Quat,x:Float,y:Float=x,z:Float=x){
        val tr=requireNotNull(components[TransformComponent::class.java])
        tr.setPosition(at)
        tr.setQuaternion(rot)
        tr.setScaleVector(V(x,y,z))
    }

    /** The glove and all solid overlays share the *same* predicted hand sample
     * and the exact same transform. Five lit cells correspond to five 10 HP bands. */
    fun wear(glove:TrailItem,side:Int,at:V,rot:Quat,size:Float,value:Float,shine:Boolean){
        val name=sleeves[glove] ?: return
        val key=if(side<0)left else right
        prop(name,key).position(at,rot,size)
        if(value<=0f)return
        val band=ceil(value*5f/TrailPower.SHIELD_CAP).toInt().coerceIn(1,5)
        prop(gauges[band],key).position(at,rot,size)
        if(shine && glowAge<.24f){
            val t=glowAge/.24f
            val p=at+rot.rotateVector(V(-.045f+.09f*t,.052f,.138f)*size)
            prop("gempearl",key).position(p,rot,.31f*sin(3.14159f*t)*size+.001f)
        }
    }

    /** An absorption and a new shield may belong to the same frame. Read
     * cumulative absorption instead of inferring a hit from the net change.
     * True means this impact cost no health, so the red injury flash can rest. */
    fun absorb(f:Fight,dt:Float,live:Boolean,source:Guard,head:V,rot:Quat,span:Float):Boolean{
        val power=f.power ?: return false
        if(owner!==power){
            owner=power
            absorbed=0f
            shield=f.trail?.build?.startShield?.toFloat() ?: 0f
            vitality=f.trail?.hp?.toFloat() ?: f.hp
            glowAge=1f
            age=1f
            enemyPoints=-1f
            enemyAge=1f
        }
        val loss=power.absorbedTotal-absorbed
        val gained=power.shield+loss-shield>.01f
        val protected=loss>0f && f.hp>=vitality
        absorbed=power.absorbedTotal
        shield=power.shield
        vitality=f.hp
        if(!live || "gear_shard" !in templates){
            age=1f
            glowAge=1f
            return false
        }
        glowAge=if(gained && f.guard==Guard.NONE)0f else glowAge+dt
        if(loss>0f){
            val s=when(source){ Guard.LEFT->-1f;Guard.RIGHT->1f;else->0f }
            // Below a raised guard, never at the eye or on a new QTE.
            axis=rot
            scale=span
            origin=head+rot.rotateVector(V(.165f*s,-.197f,-.453f)*span)
            age=0f
            crushed=shield<=0f
            count=if(crushed)6 else if(loss>=8f)4 else 3
            particles.emit(origin,rot.rotateVector(V(.46f*s,.25f,-.6f)),
                if(crushed)Burst.SHATTER else Burst.DEFLECT,Tint.AQUA)
        }
        val life=if(crushed).32f else .22f
        if(age<life){
            val t=age/life
            val radius=(if(crushed).019f else .013f)*scale*(1f-t*t)
            for(i in 0 until count){
                val a=i*2.40f+.54f
                val speed=if(i%2==0).59f else .83f
                val drift=V(cos(a)*(.036f+speed*age),
                    sin(a)*(.021f+.46f*age)-3.72f*age*age,-age*(.18f+.045f*i))
                val at=origin+axis.rotateVector(drift*scale)
                if((at-head).length()>.223f)
                    prop("gear_shard",pieces[i]).position(at,axis*roll(a+t*4.6f)*pitch(t*3.8f),radius)
            }
            age+=dt
        }
        return protected
    }

    /** Crisis fights may protect the opponent as well. A single joined pair
     * of crystal scales contracts with the shield's own maximum, independently
     * of the physical plate. Chips originate on the actual struck surface. */
    fun rival(f:Fight,dt:Float,visible:Boolean,rig:FrogRig,at:V,rot:Quat,size:Float){
        val total=f.trail?.foeShield ?: return
        if(total<=0f || wards[3] !in templates)return
        val now=f.foeShield
        val lost=(if(enemyPoints<0f)total else enemyPoints)-now
        enemyPoints=now
        if(!visible || f.overtime || f.bossLogic?.split==true || f.guard!=Guard.NONE ||
            f.readRing!=null || f.canDash || f.fakeRetreat){
            enemyAge=1f
            return
        }
        if(lost>0f){
            enemySource=at
            enemyAxis=rot
            enemyAge=0f
            enemyBroken=now<=0f
            enemyScale=size
            if(!f.hitArmor)particles.emit(at,V.UP,if(enemyBroken)Burst.DEFLECT else Burst.CHARGE,Tint.AQUA)
        }
        if(now>0f){
            val anchor=rig.surface(Part.BELLY) ?: return
            val ratio=(now/total).coerceIn(0f,1f)
            val band=ceil(3f*ratio).toInt().coerceIn(1,3)
            val pulse=(1f-enemyAge/.18f).coerceIn(0f,1f)
            val point=anchor+rot.rotateVector(V(0f,-.027f,-.11f+.045f*pulse)*size)
            prop(wards[band],"foeWard").position(point,rot,size*(1f+.067f*pulse),size,size)
        }
        val duration=if(enemyBroken).304f else .184f
        if(enemyAge>=duration)return
        val t=enemyAge
        val fade=1f-t/duration
        val radius=(if(enemyBroken).028f else .019f)*enemyScale*fade
        val n=if(enemyBroken)splinters.size else 2
        for(i in 0 until n){
            val a=.62f+i*2.42f
            val d=V(cos(a)*(.067f+t*.69f),sin(a)*(.044f+t*.66f)-3.82f*t*t,.035f+.18f*t)
            val pos=enemySource+enemyAxis.rotateVector(d*enemyScale)
            prop("gear_shard",splinters[i]).position(pos,enemyAxis*roll(a+t*7f)*pitch(t*13f),radius)
        }
        enemyAge+=dt
    }

    /** Same dimensions as fit_plates.py. The hollow rivets sit along the
     * outer rows, keeping the fitted plate and its existing scars visible. */
    fun plate(f:Fight,part:Part,point:V,rot:Quat,size:Float,time:Float,hit:Float){
        if("gear_fault" !in templates)return
        val form=f.foe
        val width=when {
            form==2->.184f
            form==8 && part==Part.HEAD->.105f
            form==3 && part==Part.LEFT->.139f
            part==Part.BELLY->.264f
            part==Part.CHEST->.203f
            part==Part.HEAD->.151f
            else->.124f
        }
        val height=when {
            form==2->.205f
            form==8 && part==Part.HEAD->.063f
            form==3 && part==Part.LEFT->.12f
            part==Part.BELLY->.208f
            part==Part.CHEST->.139f
            part==Part.HEAD->.093f
            else->.183f
        }
        val facing=when(part){
            Part.LEFT->rot*turn(-.46f)
            Part.RIGHT->rot*turn(.46f)
            Part.BELLY->rot*pitch(-.14f)
            else->rot
        }
        val contact=if(f.hitArmor)(1f-hit/.22f).coerceIn(0f,1f) else 0f
        val final=f.armor<=1+(f.power?.pierce ?: 0)
        val pulse=if(final).5f+.5f*sin(time*11.6f) else 0f
        val at=point+facing.rotateVector(V(0f,0f,(.024f+.009f*contact)*size))
        val s=(.545f+.039f*pulse+.066f*contact)*size
        prop("gear_rim","plate").position(at,facing,width*s,height*s,.046f*size)
        if(final || f.armor*2<=f.bout.armor){
            val spread=(if(final).57f+.044f*pulse else .344f)*size
            prop("gear_fault","fault").position(at,facing,width*spread,height*spread,.067f*size)
        }
    }

    private fun roll(a:Float)=Quat(0f,0f,sin(.5f*a),cos(.5f*a))
    private fun pitch(a:Float)=Quat(sin(.5f*a),0f,0f,cos(.5f*a))
    private fun turn(a:Float)=Quat(0f,sin(.5f*a),0f,cos(.5f*a))
}
