package dev.naiquan

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import kotlin.math.*

/**
 * The ropes, including doors and unobserved spans, are the authority. The
 * playable walk area and the player's reach are both smaller than the ring.
 * Work in the coordinates of the actual backdrop, which may be anchored at
 * the summoning gesture or still at the old scan centre after a gap moves.
 */
internal class RingExclusion {
    private var source:ArenaBoundary?=null
    private var x=Float.NaN
    private var z=Float.NaN
    private var direction:Quat?=null
    private var clearance=0f
    private val limits=FloatArray(axes.size)
    var revision=0L
        private set
    var requiredRadius=Float.POSITIVE_INFINITY
        private set
    val valid get()=requiredRadius.isFinite()

    fun update(plan:ArenaBoundary,at:V,q:Quat,extra:Float=0f) {
        if(plan===source && at.x==x && at.z==z && q==direction && extra==clearance)return
        clearance=extra
        source=plan
        x=at.x
        z=at.z
        direction=q
        revision++
        limits.fill(0f)
        val right=q.rotateVector(V(1f,0f,0f))
        val depth=q.rotateVector(V(0f,0f,1f))
        var far2=0f
        fun include(p:Footprint) {
            val u=(p.x-x)*right.x+(p.z-z)*right.z
            val v=(p.x-x)*depth.x+(p.z-z)*depth.z
            far2=max(far2,u*u+v*v)
            for(i in axes.indices){
                val axis=axes[i]
                limits[i]=max(limits[i],axis.x*u+axis.z*v)
            }
        }
        include(plan.origin)
        for(edge in plan.borders){
            include(edge.a)
            include(edge.b)
        }
        requiredRadius=if(plan.borders.isEmpty())Float.POSITIVE_INFINITY else sqrt(far2)+RIM+clearance
        for(i in limits.indices)limits[i]+=RIM+clearance
    }

    /**
     * A prop is safe only if its entire projected box lies beyond every
     * endpoint on at least one axis. Sampling fewer axes can only push it
     * farther out. Keeping the pivot in the box covers every growth frame.
     * The street shares one scale so crosswalks stay joined to their kerbs.
     */
    fun outwardFactor(home:V,halfX:Float,halfZ:Float,stretch:Boolean):Float {
        if(!valid)return Float.POSITIVE_INFINITY
        var best=Float.POSITIVE_INFINITY
        for(i in axes.indices){
            val n=axes[i]
            val centre=n.x*home.x+n.z*home.z
            val extent=abs(n.x)*halfX+abs(n.z)*halfZ
            val base=if(stretch)centre-extent else centre
            if(base<=.001f)continue
            val factor=if(stretch)limits[i]/base else (limits[i]+extent)/base
            if(factor<=1f)return 1f
            best=min(best,factor)
        }
        return best
    }

    private companion object {
        // Corner post (0.15 m in each direction), rope deflection and a gap.
        const val RIM=.38f
        val axes=Array(64){i->
            val r=2.0*PI*i/64
            Footprint(cos(r).toFloat(),sin(r).toFloat())
        }
    }
}
