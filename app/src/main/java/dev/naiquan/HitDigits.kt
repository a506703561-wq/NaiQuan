package dev.naiquan

import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Already settled by Fight. A broken shield and HP loss can belong to one punch. */
internal data class HitDigit(
    val part:Part, val hp:Int, val shield:Int, val crit:Boolean, val practice:Boolean,
    val mark:Strike.Mark?=null
)

/** World-space, opaque beveled type. The hit plane is fixed at contact so neither
 * a head turn nor the opponent's flinch drags previously displayed numbers. */
internal class HitDigits(private val world:Entity, private val surface:(Part)->V) {
    private class Glyph(val node:Entity) {
        val pose=requireNotNull(node.components[TransformComponent::class.java])
        var inUse=false
        var offset=V.ZERO
        var scale=1f
    }

    // One mesh source per glyph. Only simultaneous uses of the *same* glyph
    // need clones, and these are reused across all contacts and rematches.
    private val alphabet=HashMap<String,MutableList<Glyph>>()
    suspend fun prepare(){
        if(alphabet.isNotEmpty())return
        val sheet=Entity.loadSuspend("asset://arena/hit_digits.glb")
        try{
            fun bind(name:String){
                val shape=requireNotNull(sheet.findEntity(name)){name}
                shape.enabled=false
                alphabet[name]=arrayListOf(Glyph(shape))
            }
            for(prefix in listOf("Hit","Crit","Ward"))for(i in 0..9)bind(prefix+i)
            bind("CritIcon")
            bind("WardIcon")
            bind("Practice")
            world.addChild(sheet)
        }catch(e:Throwable){
            alphabet.clear()
            sheet.destroy()
            throw e
        }
    }

    private fun borrow(key:String):Glyph{
        val pool=alphabet.getValue(key)
        pool.firstOrNull{!it.inUse}?.let{return it}
        val copy=requireNotNull(pool.first().node.clone(Entity.CloneOptions(true,true)))
        world.addChild(copy)
        return Glyph(copy).also{pool.add(it)}
    }

    private inner class Pop {
        private val letters=ArrayList<Glyph>(8)
        private var origin=V.ZERO
        private var right=V.ZERO
        private var up=V.ZERO
        private var face=Quat(0f,0f,0f,1f)
        private var age=0f
        private var life=0f
        private var height=0f
        private var direction=0f
        private var drift=0f

        fun clear(){
            for(i in letters.indices){
                val glyph=letters[i]
                glyph.inUse=false
                glyph.node.enabled=false
            }
            letters.clear()
        }

        private fun place(key:String,x:Float,y:Float,scale:Float){
            val glyph=borrow(key)
            glyph.inUse=true
            glyph.offset=face.rotateVector(V(x,y,0f))
            glyph.scale=scale
            glyph.pose.setQuaternion(face)
            glyph.node.enabled=true
            letters.add(glyph)
        }

        private fun number(value:Int,key:String,y:Float,scale:Float){
            val text=value.toString()
            val step=.86f*scale
            val start=-(text.length-1)*step*.5f + if(key=="Ward")step*.5f else 0f
            if(key=="Ward")place("WardIcon",start-step,y,scale*.88f)
            for(i in text.indices)place(key+text[i],start+i*step,y,scale)
            if(key=="Crit")place("CritIcon",start+(text.length-.2f)*step,y+.39f*scale,scale*.59f)
        }

        fun launch(hit:HitDigit,eye:V,serial:Int){
            clear()
            val point=hit.mark?.let{V(it.x,it.y,it.z)} ?: surface(hit.part)
            val ray=eye-point
            val distance=ray.length()
            if(!distance.isFinite() || distance<.1f)return
            val yaw=atan2(ray.x,ray.z)*.5f
            val pitch=-atan2(ray.y,sqrt(ray.x*ray.x+ray.z*ray.z))*.5f
            val plane=Quat(0f,sin(yaw),0f,cos(yaw))*Quat(sin(pitch),0f,0f,cos(pitch))
            var side=when(hit.part){
                Part.LEFT -> -1f
                Part.RIGHT -> 1f
                else -> if(serial%2==0)1f else -1f
            }
            // A second hit on the same flank may share a frame with the first.
            // Prefer the other lane while the previous number is still inflating.
            val previous=pops[(serial+pops.size-1)%pops.size]
            if(previous.letters.isNotEmpty() && previous.age<.18f && previous.drift==side)side=-side
            drift=side
            val tilt=side*(if(hit.crit).066f else .027f)
            face=plane*Quat(0f,0f,sin(tilt),cos(tilt))
            right=plane.rotateVector(V(side,0f,0f))
            up=plane.rotateVector(V.UP)
            // Preserve the apparent size of small digits on retreating targets.
            // Initial offset clears the fist and the central read ring.
            val span=distance.coerceIn(.45f,1.65f)
            direction=if(serial%4<2)1f else .76f
            val advance=(distance-.40f).coerceIn(0f,.071f)
            origin=point+ray*(advance/distance)+right*(.13f*span)+up*((1.10f-direction)*.24f*span)
            height=span*(if(hit.crit && hit.hp>0).088f else .067f)
            age=0f
            life=if(hit.crit).67f else .56f
            if(hit.hp>0)number(hit.hp,if(hit.crit)"Crit" else "Hit",0f,1f)
            if(hit.shield>0){
                if(hit.hp>0)number(hit.shield,"Ward",-1f,.72f)
                else number(hit.shield,"Ward",0f,1f)
            }
            if(hit.practice)place("Practice",0f,1.06f,.87f)
            tick(0f)
        }

        fun tick(dt:Float){
            if(letters.isEmpty())return
            age+=dt
            if(age>=life){clear();return}
            val t=age/life
            val lift=t*(2f-t)
            val kick=(age/.16f).coerceAtMost(1f)
            val size=height*(.69f+.31f*kick+.34f*sin(kick*3.141593f))*
                ((1f-t)/.24f).coerceAtMost(1f)
            val at=origin+right*(height*direction*(1.44f*lift+.54f*t))+
                up*(height*(2.65f*lift+.32f*t))
            for(i in letters.indices){
                val glyph=letters[i]
                val k=glyph.scale*size
                glyph.pose.setPosition(at+glyph.offset*size)
                glyph.pose.setScaleVector(V(k,k,k))
            }
        }
    }

    private val pops=Array(6){Pop()}
    private var active:Fight?=null
    private var serial=0

    fun reset(){
        active?.hitDigits?.clear()
        active=null
        for(pop in pops)pop.clear()
        serial=0
    }

    fun draw(f:Fight?,eye:V,dt:Float){
        if(f!==active){reset();active=f}
        if(f==null || alphabet.isEmpty())return
        if(f.paused || f.resuming){reset();return}
        for(pop in pops)pop.tick(dt)
        while(f.hitDigits.isNotEmpty()){
            pops[serial%pops.size].launch(f.hitDigits.removeFirst(),eye,serial++)
        }
    }
}
