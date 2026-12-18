package dev.naiquan

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/** All distances here are horizontal metres. The origin used by Motion is
 * the chest pivot, but the minimum viewing distance applies to the skin. */
internal object RingReach {
    const val EXTRA=.30f
    private const val MIN_GAP=.85f

    fun scale(height:Float,reach:Float,form:Int):Float {
        val body=min((height/1.72f).coerceIn(.70f,.93f),.67f+.33f*reach)
        val span=FrogProfiles.socket(form,Part.HEAD)[1]-FrogProfiles.socket(form,Part.BELLY)[1]
        // The high forehead anchor on the long-faced form needs the same
        // clearance below the score ribbon as the other fighters.
        return body*min(1f,.61f/span)
    }
    fun skin(form:Int)=max(FrogProfiles.socket(form,Part.BELLY)[2],FrogProfiles.socket(form,Part.CHEST)[2])
    fun close(form:Int,scale:Float)=(if(form==4).455f else .358f)*scale-.035f

    /** A very short calibration must not put the abdomen inside the near field. */
    fun neutral(reach:Float,form:Int,scale:Float)=max(
        reach+close(form,scale)+EXTRA,skin(form)*scale+max(.714f,.90f*scale))

    /** Leave the normal step, wind-up and sidestep intact. Only a wall that
     * squeezes the stance can take away part of the visual extension. The
     * remaining distance of a retreat is still a real dash requirement. */
    fun offset(depth:Float,reach:Float,form:Int,scale:Float):Float {
        val home=neutral(reach,form,scale)
        return (min(home,depth+.09f)-reach-close(form,scale)).coerceAtLeast(0f)
    }

    fun nearest(form:Int,scale:Float)=skin(form)*scale+max(.65f,MIN_GAP*scale)

    fun limit(reach:Float,form:Int,scale:Float):Float {
        val cheek=FrogProfiles.socket(form,Part.HEAD)[2]
        val chest=FrogProfiles.socket(form,Part.CHEST)[2]
        val flank=min(FrogProfiles.socket(form,Part.LEFT)[2],FrogProfiles.socket(form,Part.RIGHT)[2])
        return reach+min(cheek,min(chest,flank))*scale+.15f
    }

    /** Fit a cramped real ring without moving the fighter through a wall. */
    fun fit(distance:Float,form:Int,scale:Float,radius:Float=0f)=
        ((distance+radius*scale)/(skin(form)+radius+MIN_GAP)).coerceIn(.40f,scale)

    /** Aim the real belly socket, including the clearance of the red rim,
     * within about 20 degrees below level. Do not bob with each retreat. */
    fun standingBase(eyes:Float,floor:Float,form:Int,scale:Float,distance:Float):Float {
        val belly=FrogProfiles.socket(form,Part.BELLY)
        val rim=(distance-belly[2]*scale-.046f).coerceAtLeast(0f)
        val drop=min(.365f*scale,.364f*rim)
        return max(floor+.012f,eyes-drop-belly[1]*scale)
    }
}

/** The opponent paces around a spot on the mat, not the headset. Move that
 * spot only after the player has actually stepped away from it. */
internal class RingFooting {
    private var home:Footprint?=null

    fun reset(){home=null}

    fun settle(head:Footprint,forward:Footprint,dt:Float,close:Boolean):Footprint {
        val old=home
        if(old==null || (head-old).length()>.94f){
            home=head
            return head
        }
        val offset=head-old
        val right=forward.turn()
        val side=offset.dot(right)
        val along=offset.dot(forward)
        // Tighten for a clean counter or a timed pursuit. A small dodge
        // during an incoming punch must still leave the opponent in place.
        val lateral=if(close).088f else .205f
        val depth=if(close).052f else .12f
        if(abs(side)<=lateral && abs(along)<=depth)return old
        val blend=1f-exp(-dt.coerceAtLeast(0f)*if(close)18f else 9f)
        val step=right*(side-side.coerceIn(-lateral,lateral))+
            forward*(along-along.coerceIn(-depth,depth))
        val next=old+step*blend
        home=next
        return next
    }

    /** Apply the limits to the radial distance, including the sidestep.
     * The collision solver still gets the final say near a real wall. */
    fun reachable(head:Footprint,wanted:Footprint,forward:Footprint,reach:Float,
                  skin:Float,retreat:Float,minimum:Float,maximum:Float=Float.POSITIVE_INFINITY):Footprint {
        val offset=wanted-head
        val length=offset.length()
        val near=max(minimum,skin+reach*.53f)
        val far=min(maximum,reach+skin+(.108f+retreat).coerceIn(.108f,.406f))
        val distance=length.coerceIn(near,max(near,far))
        if(offset.dot(forward)<.1f)return head+forward*distance
        return if(distance==length)wanted else head+offset*(distance/length)
    }
}

/** The chest is the pivot. Equal forward and vertical distances put it at
 * 45 degrees. Turning its front towards the viewer keeps all five marks
 * above the horizon, including the belly of the reclining form. */
internal object AirBarrage {
    const val PITCH=.7853982f
    const val RETURN=.55f
    fun offset(scale:Float)=1.78f*.70710677f*max(.79f,scale)
    fun rise(t:Float):Float {
        val left=1f-t.coerceIn(0f,1f)
        return 1f-left*left
    }
    fun descent(seconds:Float):Float {
        val t=(seconds/RETURN).coerceIn(0f,1f)
        val left=1f-t
        return left*left*left*(1f+3f*t)
    }
    fun clearance(part:Part)=when(part){
        Part.HEAD,Part.CHEST->.168f
        Part.LEFT,Part.RIGHT->.151f
        Part.BELLY->.115f
    }
}
