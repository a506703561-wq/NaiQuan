package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import kotlin.math.*

/** Only active during room setup. A pinch or trigger owns one handle until release.
 * Map and scene share one draft, validation and undo record. */
internal class GazeFence(private val draft:WalkDraft){
    data class Pick(val index:Int,val corner:Boolean,val point:Footprint,val height:Float)
    private enum class Drive { WAIT, HAND, EYES }
    private val zero=Footprint(0f,0f)
    private var drive=Drive.WAIT
    private var armed=false
    private var missing=0f
    private var eyeDwell=0f
    private var hoverEdge:BoundaryEdge?=null
    private var hoverAge=0f
    private var anchorHand=zero
    private var anchorHeight=0f
    private var lastHand=zero
    private var lastHeight=0f
    private var outward=zero
    private var anchorLook=zero
    private var normal=zero
    private var depth=0f
    private var slope=0f
    private var fraction=0f
    private var baseHeight=0f
    private var bias=zero
    private var applied=zero
    private var filtered=zero
    var pick:Pick?=null
        private set
    var activeSide=0
        private set
    var controllerSide=0
        private set
    private var aimAtGrab=V.ZERO
    val dragging get()=activeSide!=0

    private fun Footprint.finite()=x.isFinite() && z.isFinite()

    /** A brief glance just above a strand during finger contact should
     * keep the lit marker. Never transfer it to a rebuilt or covered rail. */
    private fun hover(head:Footprint,eye:Float,dir:Footprint,pitch:Float,floor:Float,dt:Float,
                      panelDistance:Float):Pick?{
        val hit=trace(head,eye,dir,pitch,floor,panelDistance)
        if(hit!=null){
            hoverAge=0f
            hoverEdge=draft.edges[hit.index]
            return hit
        }
        val last=pick?:return null
        hoverAge+=dt
        if(hoverAge>.10f || draft.edges.getOrNull(last.index)!=hoverEdge)return null
        val v=last.point-head
        val dy=last.height-eye
        if(v.dot(v)+dy*dy>=panelDistance*panelDistance)return null
        val cosine=(dir.dot(v)+pitch*dy)/sqrt((1f+pitch*pitch)*(v.dot(v)+dy*dy))
        return last.takeIf{cosine>.995f}
    }

    /** Normalized horizontal ray. Test world-space intersections in depth
     * order, with some angular slack on the posts and the floor stripe.
     * A high ray may pass over a nearer rope in a concave room. */
    private fun trace(head:Footprint,eye:Float,dir:Footprint,pitch:Float,floor:Float,
                      panelDistance:Float):Pick?{
        // edge.ray() measures horizontal metres. The nearer panel distance
        // is along the full 3D ray, so compare both in the same units.
        var nearest=panelDistance/sqrt(1f+pitch*pitch)
        var hit:Pick?=null
        val edges=draft.edges
        if(edges.size<3)return null
        for(i in edges.indices){
            val edge=edges[i]
            // Posts have a physical radius. A ray grazing the front of a
            // padded corner need not cross either adjacent rope centreline.
            val toPost=edge.a-head
            val alongRay=toPost.dot(dir)
            val width=if(edge.type!=LineType.GAP && edge.length>.40f).132f else .064f
            val radius=min(.31f*edge.length,width+(alongRay*.018f).coerceIn(.01f,.06f))
            val miss=toPost.cross(dir)
            if(alongRay>0f && abs(miss)<radius){
                val front=max(.025f,alongRay-sqrt(max(0f,radius*radius-miss*miss)))
                val h=eye+pitch*alongRay-floor
                if(front<nearest && h in -.055f..1.295f){
                    nearest=front
                    hit=Pick(i,true,edge.a,floor+h.coerceIn(.035f,1.24f))
                }
            }
            val d=edge.ray(head,dir)
            if(d<.025f || d>=nearest || !d.isFinite())continue
            val h=eye+pitch*d-floor
            val slack=(d*.024f).coerceIn(.025f,.115f)
            if(h !in (-.032f-slack)..(1.24f+slack))continue
            val at=head+dir*d
            val along=(at-edge.a).dot(edge.tangent)
            val vertex=if(along<edge.length*.5f)i else (i+1)%edges.size
            val point=edges[vertex].a
            val sticky=pick?.let{it.index==vertex && it.corner}==true
            val cornerWidth=min(edge.length*.31f,(if(sticky).114f else .084f)+slack)
            val corner=(at-point).length()<=cornerWidth
            val y=when{
                corner -> h.coerceIn(.035f,1.24f)
                h<=.077f+slack -> .022f
                h in (.37f-slack)..(1.18f+slack) -> when {
                    h<.635f -> .49f
                    h<.925f -> .78f
                    else -> 1.07f
                }
                else -> continue
            }
            nearest=d
            hit=if(corner)Pick(vertex,true,point,floor+y) else Pick(i,false,edge.nearest(at),floor+y)
        }
        return hit
    }

    /** Drop the pointer when an external confirm, undo or rescan owns the
     * draft. Do not commit the discarded session back into the history. */
    internal fun clear(){
        activeSide=0
        controllerSide=0
        armed=false
        pick=null
        hoverEdge=null
        hoverAge=0f
        missing=0f
        eyeDwell=0f
        drive=Drive.WAIT
    }
    fun reset(){
        if(dragging)draft.end()
        clear()
    }

    private fun anchorEyes(head:Footprint,dir:Footprint,pitch:Float){
        anchorLook=dir
        depth=(checkNotNull(pick).point-head).length().coerceIn(.2f,6f)
        slope=pitch
        eyeDwell=0f
    }
    private fun anchor(head:Footprint,dir:Footprint,pitch:Float,hand:Footprint,handY:Float){
        anchorHand=hand
        anchorHeight=handY
        lastHand=hand
        lastHeight=handY
        anchorEyes(head,dir,pitch)
        outward=if(draft.corner)dir else if(normal.dot(dir)<0f)normal*(-1f) else normal
        drive=Drive.WAIT
        filtered=applied
        bias=applied
        missing=0f
    }

    private fun projected(delta:Footprint)=if(draft.corner)delta else normal*delta.dot(normal)

    private fun begin(target:Pick,side:Int,floor:Float):Boolean{
        if(!draft.beginEdit(target.index,target.corner,target.point))return false
        val edge=draft.edges[target.index]
        pick=target
        activeSide=side
        normal=edge.tangent.turn()
        fraction=((target.point-edge.a).dot(edge.tangent)/max(edge.length,.001f)).coerceIn(0f,1f)
        baseHeight=target.height-floor
        applied=zero
        return true
    }

    private fun move(requested:Footprint,response:Float,seconds:Float,floor:Float){
        filtered+=(requested-filtered)*(1f-exp(-response*seconds))
        if((filtered-applied).length()<.0035f)return
        if(!draft.moveEdit(filtered,.012f))return
        applied=filtered
        val edge=draft.edges[draft.selected]
        val point=if(draft.corner)edge.a else edge.a+edge.vector*fraction
        pick=Pick(draft.selected,draft.corner,point,floor+baseHeight)
    }

    /** Native panel events may arrive before the scene tick. Use the same
     * depth test for both paths without starting a second drag. */
    fun aim(origin:V,direction:V,floor:Float,panelDistance:Float):Pick?{
        if(!origin.isFinite() || !direction.isFinite() || !floor.isFinite())return null
        val flat=Footprint(direction.x,direction.z)
        val length=flat.length()
        if(length<=.0001f)return null
        return trace(Footprint(origin.x,origin.z),origin.y,flat*(1f/length),
            direction.y/length,floor,panelDistance)
    }

    /** Called for each controller after the same trigger latch as the UI.
     * A wrist rotation sweeps the grabbed handle at its original distance.
     * Moving the grip itself also works, even after aiming outside the ring. */
    fun controller(side:Int,ray:ControllerRay?,start:Boolean,floor:Float,dt:Float,
                   panelDistance:Float=Float.POSITIVE_INFINITY):Pick?{
        if((side!=-1 && side!=1) || dragging && controllerSide!=side || !dragging && draft.busy)return null
        if(ray==null || !ray.origin.isFinite() || !ray.direction.isFinite() || !floor.isFinite() ||
            ray.direction.length()<.0001f || dragging && !ray.pressed){
            if(dragging)reset()
            return null
        }
        val direction=ray.direction.normalize()
        val grip=Footprint(ray.origin.x,ray.origin.z)
        val gripY=ray.origin.y
        if(!dragging){
            val target=aim(ray.origin,direction,floor,panelDistance)?:return null
            if(start && ray.pressed && begin(target,side,floor)){
                controllerSide=side
                anchor(grip,Footprint(direction.x,direction.z).unit(),0f,grip,gripY)
                aimAtGrab=direction
                depth=hypot((target.point-grip).length(),target.height-gripY).coerceIn(.35f,4.5f)
            }
            return target
        }
        val sweep=(direction-aimAtGrab)*depth
        val shift=grip-anchorHand+Footprint(sweep.x,sweep.z)
        val lift=gripY-anchorHeight+sweep.y
        move(projected(shift+outward*lift),40f,dt.coerceIn(0f,.05f),floor)
        return pick
    }

    /** Display the real controller target instead of an unrelated head ray.
     * A controller hover must never become a sticky eye-pinch target. */
    fun controllerHover(target:Pick?){
        if(dragging)return
        pick=target
        hoverEdge=null
    }

    /** Return true while the scene owns the pinch, including its release
     * frame. A covered or already-held pinch cannot start by drifting off a UI. */
    fun update(head:Footprint,eyeY:Float,ray:Footprint,rayY:Float,floor:Float,
               hand:Footprint?,handSide:Int,pinched:Boolean,dt:Float,blocked:Boolean=false,
               handY:Float=0f,sourceChanged:Boolean=false,
               panelDistance:Float=Float.POSITIVE_INFINITY):Boolean{
        if(controllerSide!=0)return false
        val seconds=if(dt.isFinite())dt.coerceIn(0f,.2f) else .2f
        val length=ray.length()
        val rayOK=head.finite() && eyeY.isFinite() && floor.isFinite() && rayY.isFinite() &&
            length.isFinite() && length>.0001f
        val dir=if(rayOK)ray*(1f/length) else zero
        val pitch=if(rayOK)rayY/length else 0f
        val grip=hand?.takeIf{it.finite() && handY.isFinite() && (handSide==1 || handSide == -1)}
        if(!dragging){
            if(draft.busy || blocked || !rayOK){
                clear()
                return false
            }
            val target=hover(head,eyeY,dir,pitch,floor,seconds,panelDistance)
            pick=target
            if(grip==null)return false
            if(!pinched){armed=true;return false}
            val start=armed
            armed=false
            if(!start || target==null || !begin(target,handSide,floor))return false
            anchor(head,dir,pitch,grip,handY)
            return true
        }

        if(grip==null || handSide!=activeSide || !rayOK){
            missing+=seconds
            if(missing>=.12f)reset()
            return true
        }
        if(!pinched){
            reset()
            armed=!blocked
            return true
        }
        // Dropping every other fingertip sample must not rebase every other
        // frame. Continue only a short, spatially continuous hand stroke.
        val jumped=missing>0f && (missing>.05f || (grip-lastHand).length()>.064f ||
            abs(handY-lastHeight)>.064f)
        if(jumped || (missing>0f || sourceChanged) && drive==Drive.EYES){
            anchor(head,dir,pitch,grip,handY)
            return true
        }
        lastHand=grip
        lastHeight=handY
        missing=0f

        // Blinking can switch between eye and head rays. Preserve the
        // measured hand stroke and never use that switch to steer the rail.
        if(sourceChanged && drive==Drive.WAIT)anchorEyes(head,dir,pitch)
        // Besides pushing and pulling in world space, a normal screen-style
        // vertical drag moves the selected handle farther away or closer.
        val travel=projected(grip-anchorHand+outward*(handY-anchorHeight))
        if(drive==Drive.EYES && travel.length()>=.024f){
            // A deliberate hand movement takes over from eye steering
            // without jumping back to the original grab position.
            anchor(head,dir,pitch,grip,handY)
            drive=Drive.HAND
            return true
        }
        // A deliberate look change with a still hand can also steer. Compute
        // range at the original grab height and limit near-horizon divergence.
        val scale=if(abs(slope)>.09f && slope*pitch>0f)(slope/pitch).coerceIn(.4f,1.9f) else 1f
        val gazeDelta=projected((dir*scale-anchorLook)*depth)
        if(drive==Drive.WAIT){
            if(travel.length()>=.012f)drive=Drive.HAND
            else{
                val cosine=(dir.dot(anchorLook)+pitch*slope)/sqrt((1f+pitch*pitch)*(1f+slope*slope))
                eyeDwell=if(cosine<.9962f && gazeDelta.length()>.065f)eyeDwell+seconds else 0f
                if(eyeDwell<.14f)return true
                drive=Drive.EYES
            }
        }
        val requested=bias+if(drive==Drive.HAND)travel*(1.18f+.32f*depth).coerceAtMost(2.25f) else gazeDelta
        val response=if(drive==Drive.HAND)42f else 16f
        move(requested,response,seconds,floor)
        return true
    }
}
