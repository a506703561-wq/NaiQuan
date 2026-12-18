package dev.naiquan

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V
import dev.naiquan.ImpactParticles.Burst
import dev.naiquan.ImpactParticles.Tint
import kotlin.math.*

/** The victory clock belongs to the bout. Blocking the spell by itself
 * cannot start this shot. One stable ground anchor survives head motion. */
internal class OrbitDefeat(
    private val put:(String,String,V,Quat,V)->Unit,
    private val emit:(V,V,Burst,Tint)->Unit
) {
    companion object {
        const val CUT=.72f
        const val LAND=1.52f
        val assets=arrayOf("orbit_stand","orbit_fallen")
        fun active(f:Fight)=f.phase==Phase.VICTORY && f.won &&
                f.bossLogic?.kind==TrailBoss.ORBIT && !f.training
        fun replaces(f:Fight)=active(f) && f.phaseTime>=CUT
    }

    private var owner:Fight?=null
    private var start=V.ZERO
    private var facing=Quat(0f,0f,0f,1f)
    private var k=1f
    private var prev=0f
    fun reset(){ owner=null }
    private fun yaw(a:Float)=Quat(0f,sin(a*.5f),0f,cos(a*.5f))
    private fun pitch(a:Float)=Quat(sin(a*.5f),0f,0f,cos(a*.5f))
    private fun ease(x:Float):Float {
        val t=x.coerceIn(0f,1f)
        return t*t*(3f-2f*t)
    }

    fun draw(f:Fight,feet:V,rot:Quat,scale:Float) {
        if(!active(f))return
        val t=f.phaseTime
        if(owner!==f || t<CUT || prev<CUT){
            if(owner!==f){owner=f;prev=t}
            start=feet
            facing=rot
            k=scale
        }
        val before=prev
        prev=t
        val position=start+facing.rotateVector(V(0f,0f,.065f*k))
        val waist=position+V.UP*(.879f*k)
        val line=ease((t-CUT+.17f)/.16f)*(1f-ease((t-CUT-.04f)/.28f))
        if(line>.006f)put("surge_lens","waist",waist+facing.rotateVector(V(0f,0f,.31f*k)),
            facing,V(1.10f,.49f,.31f)*(line*k))
        if(t<CUT)return
        if(before<CUT)emit(waist,V.UP,Burst.SHATTER,Tint.VIOLET)
        val fall=((t-CUT-.10f)/(LAND-CUT-.10f)).coerceIn(0f,1f)
        val drift=ease(fall)
        val after=t-LAND
        // Free fall into a single damped bounce. At rest the mesh's back is
        // 4 mm above the floor. Pitch around the waist, then settle face up.
        val bounce=if(after in 0f.. .19f).039f*sin(PI.toFloat()*after/.19f) else 0f
        val height=.879f+.146f*fall-.755f*fall*fall+bounce
        val yawing=yaw(-1.47f*ease(fall*1.32f))
        val tilt=-1.57079633f*ease(fall*1.08f)+bounce*1.4f
        val slide=facing.rotateVector(V(.815f,0f,-.41f)*(drift*k))
        val upper=position+slide+V.UP*(height*k)
        val size=V.ONE*k
        put("orbit_stand","legs",position,facing,size)
        put("orbit_fallen","torso",upper,facing*yawing*pitch(tilt),size)
        val floor=position-V.UP*(.006f*k)
        put("shadow","orbitFeet",floor,facing,size)
        if(drift>.02f){
            val shade=floor+slide+facing.rotateVector(V(.303f,.001f,-.033f)*(drift*k))
            put("shadow","orbitBack",shade,facing*yawing,V(1.43f,1f,.85f)*(k*drift))
        }
        if(before<LAND && t>=LAND)emit(upper-V.UP*(.21f*k),V.UP,Burst.LAND,Tint.PEARL)
    }
}
