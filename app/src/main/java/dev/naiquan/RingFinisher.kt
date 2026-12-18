package dev.naiquan

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * A single, world-locked shot for the winning punch. Only the virtual ropes
 * are cut or stretched. The survey, collision rules and real wall cues never
 * change. Travel is normalized after the 300 ms hit-stop.
 */
internal class RingFinisher(
    plan:ArenaBoundary,
    start:Footprint,
    direction:Footprint,
    radius:Float,
    val through:Boolean,
    power:Float,
    gain:Float
) {
    companion object {
        const val BREAK_SCENE=.46f
        const val LAND=.61f
    }
    val arc=plan.launch(start,direction,radius,.14f)
    private val toRope=arc.point-start
    private val approach=arc.contact-start
    private val distance=approach.length()
    private val gap=(arc.point-arc.contact).length()
    private val outward=if(gap>.0001f)(arc.point-arc.contact).unit() else direction.unit()
    private val escape=if(toRope.length()>.005f)toRope.unit() else outward
    private val reach=2.62f*power
    private val splitRadius=max(radius,.34f)+.129f
    private val tension=.197f+.214f*gain
    private val height=.85f+.63f*gain
    val contact=if(through)(BREAK_SCENE*distance/(distance+gap+reach)).coerceIn(.065f,.36f)
        else LAND*arc.at
    // Greater energy covers more distance on the way back, never crossing
    // through the player. In a tight corner the extra energy goes into the arc.
    private val landing=start+(arc.contact-start)*(.33f*(1f-gain))
    private val kick=run {
        val recoil=arc.kick-arc.contact
        val amount=min(.87f+.97f*gain,(distance+.15f)/max(.001f,recoil.length()))
        plan.limit(arc.contact,arc.contact+recoil*amount,radius)
    }
    private fun returned(t:Float)=((t-contact)/(LAND-contact)).coerceIn(0f,1f)
    private fun pastRope(t:Float)=((t-contact)/(BREAK_SCENE-contact)).coerceIn(0f,1f)
    private fun travel(t:Float):Float {
        val u=pastRope(t)
        return (gap+reach)*u*(1.34f-.34f*u)
    }

    fun center(t:Float):Footprint{
        if(t<contact)return arc.source+approach*(t/contact).coerceAtLeast(0f)
        if(through){
            // The leading surface, not the centre, touches the rope first.
            // Keep the same break-scene time and the same final throw length.
            val d=travel(t)
            if(d<gap)return arc.contact+outward*d
            return arc.point+escape*(d-gap)
        }
        val u=returned(t)
        val a=1f-u
        return arc.contact*(a*a)+kick*(2f*a*u)+landing*(u*u)+outward*pull(t).coerceAtLeast(0f)
    }

    fun lift(t:Float):Float {
        if(t<contact)return .14f*(t/contact)
        if(through)return .14f+1.63f*sin(pastRope(t)*1.6f)
        val u=returned(t)
        return .14f*(1f-u)+height*4f*u*(1f-u)
    }

    fun pull(t:Float):Float {
        val u=returned(t)
        if(u<=0f || u>=1f)return 0f
        return tension*exp(-u*6.3f)*sin(u*23f)
    }
    fun cutRadius(t:Float):Float{
        if(!through || t<=contact)return 0f
        val u=((t-contact)/.077f).coerceIn(0f,1f)
        // A fast finisher may cross the rail before the normal opening
        // animation completes. Keep the hole at least as wide as the chord.
        val crossing=if(gap>.0001f)(travel(t)/gap).coerceIn(0f,1f) else 1f
        return splitRadius*max(1f-(1f-u)*(1f-u),sqrt(crossing*(2f-crossing)))
    }

    /** Remove only the span that intersects the opening, including adjacent
     * segments when the character flies through a corner or a virtual gap. */
    fun cut(edge:BoundaryEdge,t:Float,draw:(BoundaryEdge,Boolean)->Unit):Boolean {
        val radius=cutRadius(t)
        if(radius<=0f)return false
        val offset=arc.point-edge.a
        val depth=abs(edge.tangent.cross(offset))
        if(depth>=radius)return false
        val distanceAlong=offset.dot(edge.tangent)
        val half=sqrt(max(0f,radius*radius-depth*depth))
        val from=max(0f,distanceAlong-half)
        val to=min(edge.length,distanceAlong+half)
        if(to<=from)return false
        val recoil=outward*(.42f*radius*(1f-radius/splitRadius))
        if(from>.01f)draw(BoundaryEdge(edge.a,edge.a+edge.tangent*from+recoil,edge.type),false)
        if(to<edge.length-.01f)draw(BoundaryEdge(edge.a+edge.tangent*to+recoil,edge.b,edge.type),true)
        return true
    }
}
