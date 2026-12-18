package dev.naiquan

import android.content.res.AssetManager
import android.util.Log
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import kotlinx.coroutines.CancellationException
import kotlin.math.*

/** Only the primary city sky and plain asphalt belong to the backdrop. */
internal const val SHINJUKU=25

internal class StageDecor(private val world:Entity,private val assets:AssetManager) {
    private class Group(private val node:Entity,private val bounds:DecorBounds,private val index:Int,
                        private val venue:Int) {
        private val pose=node.stagePose
        private val home=pose.position
        private val radius=hypot(home.x,home.z)
        private val spread=(radius*.085f+(index*7%11)*.019f).coerceIn(.17f,1f)
        private var placed=home
        private var usable=false
        private var previous=-1f
        private var lifted=false
        private var pulseStamp=-1f
        private var airborne=false

        fun fit(fence:RingExclusion,street:Boolean):Float {
            val factor=fence.outwardFactor(home,bounds.halfX,bounds.halfZ,street)
            usable=factor.isFinite()
            previous=-1f
            if(!usable)return 1f
            if(street)return factor
            placed=V(home.x*factor,home.y,home.z*factor)
            val far=hypot(abs(placed.x)+bounds.halfX,abs(placed.z)+bounds.halfZ)
            // Avoid an isolated prop poking through the old painted cylinder.
            usable=far<=10.68f*SceneryShell.scale(venue,fence.requiredRadius)
            return 1f
        }

        private fun clearance(view:V,zoom:Float):Float {
            val dx=max(0f,abs(view.x-placed.x)-bounds.halfX)
            val dz=max(0f,abs(view.z-placed.z)-bounds.halfZ)
            return soften((hypot(dx,dz)*zoom-1.12f)/.63f)
        }

        // Only 16 small batches move. Meshes have the same XZ footprint at
        // every height, and all share the street's fence-aware parent.
        fun animate(time:Float,impactAge:Float) {
            if(previous!=1f)return
            val n=(index-31)%4
            if(index in 39..46){
                val fine=index>=43
                val dt=impactAge-.037f*n-(if(fine).088f else 0f)
                val duration=if(fine)1.43f else 1.24f
                val up=dt>0f && dt<duration
                if(up){
                    val height=4.905f*dt*(duration-dt)
                    pose.setPosition(home+V.UP*height)
                }
                if(airborne!=up){node.stageShow(up);airborne=up}
                return
            }
            if(time-pulseStamp<.031f)return
            pulseStamp=time
            if(index in 31..34){
                val height=.94f+.102f*sin(9.7f*time+2.28f*n)+.058f*sin(17.2f*time+1.47f*n)
                pose.setScaleVector(V(1f,height,1f))
            }else if(index in 35..38){
                val t=(time*(.34f+.043f*n)+n*.28f)%1f
                val width=.6f+.4f*sin(PI.toFloat()*t)
                pose.setPosition(home+V.UP*(1.4f*t))
                pose.setScaleVector(V(width,.82f+.15f*t,width))
            }
        }

        fun draw(view:V,zoom:Float,wave:StageWave?,growth:Float,swapping:Boolean,back:Boolean,damage:Int){
            if(!usable){
                node.stageShow(false)
                return
            }
            val arrive=wave==null || wave.arriving!=back
            val broken=wave?.broken==true && !back
            if(venue==SHINJUKU){
                // All city layers must switch together. The broken glass is
                // authored against the facades, several storeys above the road.
                val open=wave==null || (wave.progress>=.5f)==arrive
                val on=open && (index !in 27..30 || index-27<damage) && clearance(view,zoom)>.04f
                val state=if(on)1f else 0f
                if(previous!=state){
                    airborne=false
                    node.stageShow(on && index !in 39..46)
                    previous=state
                }
                return
            }
            val lit=if(wave==null){
                soften((growth-.061f*spread)/.258f)
            }else{
                val order=when(wave.kind){
                    StageWave.Kind.RIPPLE -> (wave.distance(placed,zoom)*.098f).coerceAtMost(1f)
                    StageWave.Kind.SHATTER -> (wave.distance(placed,zoom)*.049f).coerceAtMost(1f)
                    else -> if(arrive)spread else 1f-spread
                }
                val part=when {
                    !swapping -> soften((wave.progress-.045f-.38f*order)/.49f)
                    arrive -> soften((wave.progress-.50f-.145f*order)/.34f)
                    else -> soften((wave.progress-.156f*order)/.338f)
                }
                if(arrive)part else 1f-part
            }
            val k=min(lit,clearance(view,zoom))
            if(k==previous && lifted==broken)return
            previous=k
            lifted=broken
            if(k<=.012f){
                node.stageShow(false)
                return
            }
            // No roll or sideways scattering. The entire animation stays
            // within the union of the full-size box and its floor pivot.
            val width=sqrt(k)
            pose.setScaleVector(V(width,k,width))
            pose.setPosition(if(broken)placed+V(0f,.55f*(1f-k)*(1f-k),0f) else placed)
            node.stageShow(true)
        }
    }

    private class SetPiece(val root:Entity,id:Int,boxes:List<DecorBounds>){
        private val street=id==SHINJUKU
        private val groups=boxes.mapIndexed{i,box->
            val node=checkNotNull(root.findEntity(box.name)){"Missing ${box.name}"}
            Group(node,box,i,id)
        }
        private var position:V?=null
        private var rotation:Quat?=null
        private var right=V.ZERO
        private var depth=V.ZERO
        private var settled=false
        private var opened=Float.NaN
        private var visible=false
        private var layout:RingExclusion?=null
        private var revision=-1L
        private var zoom=1f
        private var priorDamage=-1
        private var lastX=Float.NaN
        private var lastZ=Float.NaN

        fun hide(interrupted:Boolean=false){
            if(!visible)return
            root.stageShow(false)
            visible=false
            settled=false
            // Temporary passthrough should not replay the entrance when the
            // same set returns. A real scene change still grows from the floor.
            if(!interrupted)opened=Float.NaN
        }

        fun fit(fence:RingExclusion):Float {
            if(layout===fence && revision==fence.revision)return zoom
            layout=fence
            revision=fence.revision
            zoom=1f
            for(group in groups)zoom=max(zoom,group.fit(fence,street))
            position=null
            settled=false
            return zoom
        }

        fun draw(at:V,q:Quat,head:V,time:Float,wave:StageWave?,swap:Boolean,back:Boolean,
                 fence:RingExclusion,damage:Int,impactAge:Float,interrupted:Boolean){
            if(!fence.valid){hide();return}
            fit(fence)
            // READY can briefly show the hall between a paused realm and a
            // rescan. Its clock is stopped, so start a new set fully grown.
            if(opened.isNaN())opened=if(street || interrupted)time-1f else time
            if(position!=at || rotation!=q){
                root.stageAt(at,q,zoom)
                position=at
                rotation=q
                right=q.rotateVector(V(1f,0f,0f))
                depth=q.rotateVector(V(0f,0f,1f))
                settled=false
            }
            val x=head.x-at.x
            val z=head.z-at.z
            if(!settled || wave!=null || priorDamage!=damage ||
                abs(x-lastX)>=.036f || abs(z-lastZ)>=.036f){
                lastX=x
                lastZ=z
                priorDamage=damage
                if(wave!=null)opened=time-1f
                val growth=max(0f,time-opened)
                settled=wave==null && growth>=.32f
                val view=V((x*right.x+z*right.z)/zoom,0f,(x*depth.x+z*depth.z)/zoom)
                for(group in groups)group.draw(view,zoom,wave,growth,swap,back,damage)
            }
            if(street)for(i in 31 until min(47,groups.size))groups[i].animate(time,impactAge)
            if(!visible){
                root.stageShow(true)
                visible=true
            }
        }
    }

    private val sets=mutableMapOf<Int,SetPiece>()
    val hasStreet get()=SHINJUKU in sets
    private var front:SetPiece?=null
    private var rear:SetPiece?=null

    suspend fun preload(required:Set<Int>){
        for(id in sets.keys.toList())if(id !in required){
            val old=sets.remove(id) ?: continue
            if(front===old)front=null
            if(rear===old)rear=null
            old.root.destroy()
        }
        for(id in required){
            if(id in sets)continue
            var owned:Entity?=null
            try{
                val boxes=DecorBounds.read(assets,id)
                val model=Entity.loadSuspend("asset://arena/decor$id.glb")
                owned=model
                model.enabled=false
                val piece=SetPiece(model,id,boxes)
                world.addChild(model)
                sets[id]=piece
                owned=null
            }catch(e:CancellationException){
                throw e
            }catch(e:Exception){
                Log.w("NaiQuanStage","Physical set $id unavailable, keeping backdrop",e)
            }finally{
                owned?.destroy()
            }
        }
    }

    fun streetScale(fence:RingExclusion)=sets[SHINJUKU]?.fit(fence) ?: 1f

    fun display(id:Int?,behind:Int?,at:V,q:Quat,head:V,time:Float,wave:StageWave?,
                fence:RingExclusion,streetDamage:Int,impactAge:Float,interrupted:Boolean){
        val active=id?.let{sets[it]}
        val other=behind?.let{sets[it]}?.takeUnless{it===active}
        if(front!==active && front!==other)front?.hide(interrupted)
        if(rear!==active && rear!==other)rear?.hide(interrupted)
        front=active
        rear=other
        // During a wave, both layers are room-aligned. A summoned realm
        // instead has just one foreground layer and its own exclusion frame.
        val cut=if(behind==id)null else wave
        active?.draw(at,q,head,time,cut,other!=null,false,fence,streetDamage,impactAge,interrupted)
        other?.draw(at,q,head,time,cut,active!=null,true,fence,streetDamage,impactAge,interrupted)
    }
}
