package dev.naiquan

import com.pico.spatial.core.math.Quat
import com.pico.spatial.core.math.Vector3 as V

/** Visual transforms only. The actor grows around the upper chest, behind
 * the burst. Head pose, floor, glove reach and cached hit surfaces stay put. */
internal object SurgeFinish {
    const val BURST = .51f
    private fun ramp(x:Float):Float {
        val t=x.coerceIn(0f,1f)
        return t*t*(3f-2f*t)
    }

    fun portrait(s:BossSurge?):Float {
        if(s==null || !s.failed || s.kind==TrailBoss.RIFT)return 0f
        return ramp((s.finaleAge-BURST-.065f)/.25f)*ramp((s.outroDuration-s.finaleAge)/.46f)
    }
    fun zoom(weight:Float)=1f+1.58f*weight

    fun shift(back:V,turn:Quat,size:Float,weight:Float):V {
        if(weight<=0f)return back
        val target=turn.rotateVector(V(.09f,-1.217f*1.58f,-2.29f)*size)
        return back+(target-back)*weight
    }
}
