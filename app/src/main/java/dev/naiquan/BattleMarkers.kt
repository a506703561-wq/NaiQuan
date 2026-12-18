package dev.naiquan

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import dev.naiquan.ImpactParticles.Burst
import dev.naiquan.ImpactParticles.Tint
import kotlin.math.*

internal fun rushSegmentsLit(hits:Int)=if(hits<=0)0 else (hits-1)%FollowUp.RUSH_GOAL+1

/** Ordinary attacks and boss attacks share one set of reticles. Placement
 * and input gates can differ, but not the meshes, timing or confirmations. */
internal class BattleMarkers(
    private val put:(String,String,V,Quat,Float)->Unit,
    private val emit:(V,V,Burst,Tint)->Unit
){
    private fun bank(a:Float)=Quat(0f,0f,sin(a/2),cos(a/2))
    private fun pitch(a:Float)=Quat(sin(a/2),0f,0f,cos(a/2))
    private fun yaw(a:Float)=Quat(0f,sin(a/2),0f,cos(a/2))
    private val half=1.5707963f

    fun readAt(symbol:String,rim:String,slot:String,at:V,rot:Quat,inner:Float,
               travel:Float,spark:Tint?,fraction:Float,held:Boolean=false,turn:Float=0f){
        put(symbol,slot,at,if(turn==0f)rot else rot*bank(turn),inner)
        val gap=travel*fraction
        val radius=inner+gap
        if(gap>inner*.016f){
            val face=rot.rotateVector(V(0f,0f,.023f*inner))
            put(rim,slot,at+face,rot*bank(-fraction*half),radius)
        }
        if(spark!=null){
            for(s in -1..1 step 2){
                val axis=rot.rotateVector(V(.8f*s,.6f*s,0f))
                emit(at+axis*radius,axis,Burst.CHARGE,spark)
            }
        }
        if(held){
            val top=max(inner+travel+.018f,inner*2.48f)
            put("read_ready",slot,at+rot.rotateVector(V(0f,top,.005f)),rot,inner*.48f)
        }
    }

    fun evade(move:Dodge,at:V,face:Quat,scale:Float,left:Float,held:Boolean,spark:Tint?,
              requiredSide:Int=0){
        // The normal lean glyph points both ways. When only one side is
        // legal, turn the ordinary double chevron to face that side. The
        // contracting rim and the confirmation tick stay upright.
        val turn=if(move==Dodge.LEAN)requiredSide*half else 0f
        val symbol=when(move){
            Dodge.DUCK->"read_duck"
            Dodge.LEAN->if(requiredSide==0)"read_lean" else "read_duck"
            Dodge.NONE->return
        }
        readAt(symbol,"read_evade_outer","evade",at,face,.111f*scale,.099f*scale,spark,left,held,turn)
    }

    fun shield(side:Int,at:V,view:Quat,arm:Float,remaining:Float,window:Float,perfect:Float,
               held:Boolean,front:Boolean=false,
               progress:Float=1f-(remaining/window.coerceAtLeast(.01f)).coerceIn(0f,1f)){
        val rot=view*yaw(-side*(.33f+.068f*(1f-progress)))*pitch(-.10f)
        val shrink=((remaining-perfect)/(window-perfect).coerceAtLeast(.01f)).coerceIn(0f,1f)
        val hot=remaining<=perfect
        val rim=if(hot)"gold" else if(held)"pearl" else "aqua"
        val radius=if(held && !front).110f else .053f+.033f*shrink
        put("shield","shield$side",at,rot*bank(if(side==1)0f else 3.14159f),.43f*arm)
        put(rim,"shieldArc$side",at,rot,radius*arm)
        if(held)put("gempearl","guardReady$side",at+rot.rotateVector(V(0f,.117f*arm,0f)),rot,.34f*arm)
        if(hot){
            val time=(remaining/perfect.coerceAtLeast(.001f)).coerceIn(0f,1f)
            for(i in -1..1 step 2){
                val a=half+side*i*time*half
                val tip=at+rot.rotateVector(V(cos(a)*radius,sin(a)*radius,.012f)*arm)
                put("gempearl","parry${side}_$i",tip,rot,.285f*arm)
            }
        }
    }

    private val rushSlots=Array(FollowUp.RUSH_GOAL){"rushSlot$it"}
    private val rushTurns=Array(FollowUp.RUSH_GOAL){bank(-it*1.04719755f)}

    fun rush(center:V,view:Quat,ray:V,scale:Float,air:Boolean,lit:Int,pulse:Float,
             left:Float,clock:Float,locked:Boolean){
        val radius=(if(air).103f else .097f)*scale
        // Only the most recently earned wedge pops, even on a slow frame.
        for(i in rushSlots.indices){
            val pop=if(i==lit-1)pulse.coerceIn(0f,1f) else 0f
            val arc=when {
                pop>.44f->"rush_slice_flash"
                i<lit->"rush_slice_gold"
                else->"rush_slice_red"
            }
            val at=if(pop>0f)center-ray*(.018f*scale*pop) else center
            put(arc,if(pop>.44f)arc else rushSlots[i],at,view*rushTurns[i],radius*(1f+.066f*pop))
        }
        put("rush_orbit","rushHalo",center+view.rotateVector(V(0f,0f,.012f)),
            view*bank(clock*5.4f)*pitch(.11f*cos(clock*4.2f)),
            radius+(.035f+.029f*left)*scale)
        if(locked)put("rush_lock","rushLock",center+view.rotateVector(V(0f,0f,.016f)),
            view,radius*(.953f+.032f*cos(clock*8f)))
    }

    private var owner:BossSurge?=null
    private var lastBeat=-1
    private var lastTime=0f

    fun cast(s:BossSurge,head:V,view:Quat,perfect:Float,clock:Float){
        val cue=s.activePrompt ?: return
        val d=SurgeGuideLayout.DEPTH
        val drop=SurgeGuideLayout.symbolDrop(s.kind)
        val center=head+view.rotateVector(V(0f,-drop*d,-d))
        val face=view*pitch(-atan(drop))
        val remaining=s.surgeDeadline
        when(cue){
            SurgePrompt.LEFT,SurgePrompt.RIGHT,SurgePrompt.DUCK->{
                val spark=when{
                    owner!==s || lastBeat!=s.index -> Tint.GOLD
                    lastTime>perfect && remaining<=perfect -> Tint.PEARL
                    else -> null
                }
                owner=s;lastBeat=s.index;lastTime=remaining
                evade(if(cue.side==0)Dodge.DUCK else Dodge.LEAN,center,face,d,
                    1f-s.beatProgress,s.ready,spark,cue.side)
            }
            SurgePrompt.BLOCK_LEFT,SurgePrompt.BLOCK_RIGHT,SurgePrompt.BLOCK_BOTH->{
                for(side in -1..1 step 2){
                    if(!cue.shieldAt(side))continue
                    val at=center+view.rotateVector(V(side*SurgeGuideLayout.SHIELD_X*d,0f,0f))
                    shield(side,at,view,d*SurgeGuideLayout.SHIELD_SCALE,remaining,s.interval,perfect,s.ready)
                }
            }
            SurgePrompt.RAPID->{
                // No gaze test or visible hit socket during the clash. Cycle
                // the normal six segments using only accepted contacts.
                val pulse=(1f-s.answerAge/.19f).coerceIn(0f,1f)
                rush(center,face,face.rotateVector(V(0f,0f,-1f)),d*SurgeGuideLayout.RUSH_SCALE,
                    false,rushSegmentsLit(s.successes),pulse,1f-s.progress,clock,false)
            }
        }
    }
}
