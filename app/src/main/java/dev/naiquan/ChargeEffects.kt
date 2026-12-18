package dev.naiquan

import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.ModelComponent
import com.pico.spatial.core.ecs.ParticleComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.particle.*
import com.pico.spatial.core.ecs.resource.BlendingMode
import com.pico.spatial.core.ecs.resource.MeshResource
import com.pico.spatial.core.ecs.resource.UnlitMaterial
import com.pico.spatial.core.math.Color4
import com.pico.spatial.core.math.Int3
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import kotlin.math.*

/** Two independent, reusable glove effects. Local sparks travel towards the
 * moving glove. Released sparks are left behind in world space. No quads. */
internal class ChargeEffects(private val prop:(String,String)->Entity) {
    private class Stream(val transform:TransformComponent,val system:ParticleComponent) {
        var visible=false
        var emitting=false
        var next=0f
        fun show(point:V,axis:Quat,now:Float,emit:Boolean){
            if(now<next)return
            if(emit){
                transform.setPosition(point)
                transform.setQuaternion(axis)
            }
            if(!visible){system.mainSimulation.isVisible=true;visible=true}
            if(emit!=emitting){system.isEmitting=emit;emitting=emit}
        }
        fun hide(now:Float){
            if(!visible)return
            if(emitting)system.isEmitting=false
            system.mainSimulation.isVisible=false
            emitting=false;visible=false
            // A hidden simulation can still contain live particles.
            next=now+.165f
        }
    }
    private class Hand(side:Int){
        val marks=Array(6){"power-$side-$it"}
        val corona="power-rim-$side"
        val wake=Array(5){"power-trail-$side-$it"}
        val points=Array(5){V.ZERO}
        val birth=FloatArray(5){-1f}
        var next=0
        var local:Stream?=null
        var trail:Stream?=null
        var shell:Entity?=null
        var light:UnlitMaterial?=null
        var seen=false
        var active=false
        var fullAt=-1f
        var released=-1f
        var impact=-1f
        var previous:V?=null
    }

    private val hands=arrayOf(Hand(-1),Hand(1))
    private var shard:MeshResource?=null
    private var globe:MeshResource?=null
    private var native=true
    private fun hand(side:Int)=hands[if(side<0)0 else 1]
    private fun spin(a:Float)=Quat(0f,0f,sin(a*.5f),cos(a*.5f))
    private fun range(a:Float,b:Float)=ParticleFloatVaryingProperty(ParticleVaryingPropertyType.RANDOM,a,b)

    private fun stream(world:Entity,meshShape:MeshResource,trail:Boolean):Stream {
        val tr=TransformComponent()
        val fx=ParticleComponent().apply{
            isEmitting=false
            isLoop=true
            isMainSimulationEnabled=true
            isSubSimulationEnabled=false
            emissionDuration=ParticleFloatProperty(ParticlePropertyType.CONSTANT,1f,1f)
            val rate=if(trail)78f else 56f
            birthRateFull=ParticleFloatVaryingProperty(ParticleVaryingPropertyType.CONSTANT,rate,rate)
            emitterShape=ParticleEmitterShape(
                type=ParticleEmitterShapeType.POINT,size=V.ZERO,
                emissionLocation=ParticleEmissionLocation.SURFACE,vertexCount=Int3(1,1,1),
                emissionSpace=ParticleEmissionSpace.LOCAL,emissionDirection=V(0f,-1f,0f),
                radialSpan=360f,torusInnerRadius=0f)
            mainSimulation.apply{
                isVisible=false
                maxParticleCount=14
                simulationSpace=if(trail)ParticleSpace.WORLD else ParticleSpace.LOCAL
                descriptionSpace=simulationSpace
                particleType=ParticleType.MESH
                mesh=meshShape
                startColor=ParticleColorVaryingProperty(ParticleVaryingPropertyType.RANDOM,
                    Color4(1f,.42f,.025f,1f),Color4(1f,.95f,.64f,1f))
                startSize=range(.009f,.019f)
                startSpeed=if(trail)range(.18f,.52f) else range(.29f,.51f)
                lifetime=range(.096f,.155f)
                startRotation=range(-24f,24f)
                isMotionEnabled=true
                emitSpreadingAngle=if(trail)97f else 25f
                isCameraFadeEnabled=true
                cameraFadeNearDistance=.15f
                cameraFadeFarDistance=2.5f
                isSizeCurveEnabled=true
                sizeCurveX.apply{curveType=ParticleCurveType.LINEAR;start=1f;end=.16f}
                sizeCurveY.apply{curveType=ParticleCurveType.LINEAR;start=1f;end=.16f}
                sizeCurveZ.apply{curveType=ParticleCurveType.LINEAR;start=1f;end=.16f}
                isColorGradientEnabled=true
                colorGradient=ParticleColorGradient(startColor=Color4.WHITE,
                    endColor=Color4(1f,.53f,.08f,0f),colorType=ParticleColorType.LINEAR)
                material.apply{
                    materialType=ParticleMaterialType.DEFAULT_UNLIT
                    blendingMode=ParticleBlendingMode.ADDITIVE
                    colorMode=ParticleColorMode.MULTIPLY
                    baseColor=Color4.WHITE
                }
            }
        }
        val node=Entity()
        node.components[TransformComponent::class.java]=tr
        node.components[ParticleComponent::class.java]=fx
        world.addChild(node)
        return Stream(tr,fx)
    }

    private inline fun safely(block:()->Unit){
        if(!native)return
        try{block()}catch(e:Exception){fallback(e)}catch(e:LinkageError){fallback(e)}
    }
    private fun fallback(e:Throwable){
        native=false
        for(h in hands){
            runCatching{h.shell?.enabled=false}
            runCatching{h.local?.system?.apply{isEmitting=false;mainSimulation.isVisible=false}}
            runCatching{h.trail?.system?.apply{isEmitting=false;mainSimulation.isVisible=false}}
        }
        Log.w("NaiQuan","Using pooled charge sparks",e)
    }

    fun prepare(world:Entity)=safely{
        if(shard!=null)return
        val spark=MeshResource.createBox(V(.34f,1f,.34f),0f).also{shard=it}
        val sphere=MeshResource.createSphere(1f).also{globe=it}
        for(h in hands){
            h.local=stream(world,spark,false)
            h.trail=stream(world,spark,true)
            val light=UnlitMaterial.create(BlendingMode.ADD).apply{
                setDepthWrite(false)
                setDepthTest(true)
                setBaseColor(Color4(.55f,.23f,.028f,1f))
            }
            h.light=light
            h.shell=Entity().apply{
                enabled=false
                components.set(ModelComponent(sphere,light))
                world.addChild(this)
            }
        }
    }

    fun close(){
        for(h in hands)runCatching{h.light?.close()}
        runCatching{shard?.close()}
        runCatching{globe?.close()}
    }

    fun begin(){for(h in hands)h.seen=false}
    fun finish(now:Float){for(h in hands)if(!h.seen && h.active)clear(h,now)}
    fun reset(now:Float){for(h in hands)clear(h,now)}
    fun contact(side:Int,now:Float){
        val h=hand(side)
        if(h.fullAt>=0f || now-h.released<.17f)h.impact=now
    }

    private fun clear(h:Hand,now:Float){
        safely{h.local?.hide(now);h.trail?.hide(now);h.shell?.enabled=false}
        h.active=false;h.fullAt=-1f;h.released=-1f;h.impact=-1f
        h.previous=null;h.birth.fill(-1f);h.next=0
    }

    private fun place(node:Entity,point:V,q:Quat,x:Float,y:Float,z:Float){
        val tr=node.components[TransformComponent::class.java]?:return
        tr.setPosition(point);tr.setQuaternion(q);tr.setScaleVector(V(x,y,z))
    }

    /** Called only for the current, valid measured fist. fullAt belongs to
     * this side, never the other glove or an automatic cinematic finisher. */
    fun draw(side:Int,point:V,axis:Quat,eye:V,now:Float,heat:Float,releasing:Boolean,
             protect:Boolean,legend:Boolean){
        val h=hand(side)
        if(heat<=.025f && !releasing && !h.active)return
        val distance=(point-eye).length()
        if(distance !in .145f..1.6f)return
        val full=heat>=.999f
        if(full && h.fullAt<0f)h.fullAt=now
        val striking=releasing || now-h.impact in 0f.. .035f
        if(striking)h.released=now
        val wake=now-h.released in 0f.. .128f
        if(heat<=.025f && !wake)return
        h.seen=true;h.active=true
        val scale=(distance/.32f).coerceIn(.62f,1f)*(if(protect).82f else 1f)
        val center=point+axis.rotateVector(V(.008f*side,-.004f,-.014f))
        val boost=if(full)(1f-(now-h.fullAt)/.17f).coerceIn(0f,1f) else 0f
        val flash=boost*boost
        val angle=side*(now*4.8f+heat*3.4f)
        val power=if(striking)1f else heat
        if(power>.025f){
            val base=if(full || striking).108f else .114f+.037f*(1f-heat)
            val edge=(base+flash*.028f)*scale
            val tilt=axis*spin(angle)
            safely{
                val shell=h.shell
                if(shell!=null){
                    val gain=if(protect).42f else 1f
                    val glow=if(full || striking).24f+.054f*sin(now*9f)+.48f*flash else 0f
                    h.light?.setOpacity(gain*(.17f*power+glow))
                    place(shell,center,axis,.102f,.095f,.142f)
                    if(!shell.selfEnabled)shell.enabled=true
                }
                if(!protect && distance>.227f && !striking){
                    h.local?.show(center+tilt.rotateVector(V(0f,edge+.026f,.018f)),tilt,now,true)
                }else h.local?.hide(now)
            }
            // Six angularly staggered, inward-moving embers stay attached
            // even if the runtime cannot render native mesh emitters.
            val count=when{protect->3;legend->4;else->6}
            for(i in 0 until count){
                val t=(now*2.1f+i*.618034f)%1f
                val a=angle+side*(i*6.283185f/count+t*.82f)
                val r=edge+if(full || striking).009f*sin(6.283185f*t) else (1f-t)*.045f*scale
                val k=(.42f+.58f*sin(3.141593f*t))*(.44f+.56f*power)*scale
                val at=center+axis.rotateVector(V(cos(a)*r,sin(a)*r,.021f+.035f*sin(a*2f)))
                val rot=axis*spin(a+if(full || striking)0f else 1.570796f)
                place(prop(if(i%3==0)"raypearl" else "raygold",h.marks[i]),at,rot,
                    .23f*k,(.49f+.54f*flash)*k,.0085f*k)
            }
            if(full && !protect && !legend){
                val r=(.121f+flash*.046f+.004f*sin(now*9f))*scale
                place(prop("arc",h.corona),center,axis*spin(-angle),r,r*.92f,r)
            }
        }else safely{h.local?.hide(now);h.shell?.enabled=false}
        if(!full)h.fullAt=-1f
        val last=h.previous
        h.previous=point
        if(wake && !protect){
            val moving=striking && last!=null && (point-last).length() in .004f.. .45f
            if(moving){
                val i=h.next
                h.points[i]=last;h.birth[i]=now;h.next=(i+1)%h.points.size
            }
            safely{h.trail?.show(point,axis,now,moving)}
            for(i in h.points.indices){
                val age=(now-h.birth[i])/.128f
                if(age !in 0f..1f)continue
                val k=(1f-age)*scale
                val pos=h.points[i]+axis.rotateVector(V(.035f*side,-.032f*age,.016f))
                place(prop("raygold",h.wake[i]),pos,axis,.17f*k,.18f*k,.058f*k)
            }
        }else safely{h.trail?.hide(now)}
    }
}
