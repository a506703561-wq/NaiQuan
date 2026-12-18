package dev.naiquan

import kotlin.math.*

/** Movement of the centre of mass, separate from the faster local deformation.
 * Exact damped harmonic motion keeps the return stable across dropped frames. */
internal class BodyResponse {
    private class Spring(val friction:Float,val frequency:Float,val cap:Float){
        var x=0f
        var v=0f
        fun kick(speed:Float){
            // A new impact arrests part of the returning velocity. Keep the
            // position continuous and never let a light tap erase a heavy blow.
            if(v*speed<0f)v-=sign(v)*min(abs(v)*.58f,abs(speed)*.62f)
            v=(v+speed).coerceIn(-cap*frequency*2,cap*frequency*2)
        }
        fun step(dt:Float){
            val a=friction
            val w=frequency
            val e=exp(-a*dt)
            val s=sin(w*dt)
            val c=cos(w*dt)
            val b=(v+a*x)/w
            val next=e*(x*c+b*s)
            v=e*w*(b*c-x*s)-a*next
            x=next.coerceIn(-cap,cap)
            if(next!=x)v*=.32f
        }
        fun reset(){x=0f;v=0f}
    }
    private val back=Spring(6.9f,14.1f,.129f)
    private val up=Spring(7.4f,18.2f,.103f)
    private val twist=Spring(6.5f,16.7f,.27f)
    private val tip=Spring(7f,15f,.17f)
    // The toes are only just above the canvas. Let the legs take the small
    // downward give and let the torso absorb the rest on landing.
    private fun give(x:Float,limit:Float)=if(x>=0f)x else x/(1f-x/limit)
    val depth get()=give(back.x,.024f)
    val rise get()=give(up.x,.009f)
    val spin get()=twist.x
    val tilt get()=tip.x
    fun reset(){back.reset();up.reset();twist.reset();tip.reset()}
    /** One fixed mat impact for the bounced finisher, independent of input. */
    fun land(){
        val amount=.53f
        back.kick(amount*1.29f)
        up.kick(amount*-1.76f)
        twist.kick(amount*.52f)
        tip.kick(amount*1.29f)
    }

    fun push(part:Part,hand:Int,punch:Punch,force:Float){
        val amount=force.coerceIn(0f,1f)
        if(amount<=0f)return
        // +X is the wearer's right. A left hook travels right across the
        // face, whereas a straight into the left flank drives that side back.
        // DOUBLE carries the leading hand only as metadata.
        val side=when{punch==Punch.DOUBLE->0f;hand<0->-1f;else->1f}
        val flank=when(part){Part.LEFT->-1f;Part.RIGHT->1f;else->0f}
        val head=part==Part.HEAD
        val push=when(punch){
            Punch.JAB->2.08f
            Punch.CROSS->2.66f
            Punch.HOOK->1.42f
            Punch.UPPER->1.72f
            Punch.DOUBLE->3.08f
            Punch.RAPID->1.69f
            Punch.CHARGE->3.37f
        }
        val lift=when(punch){
            Punch.UPPER->2.88f
            Punch.CHARGE->.82f
            Punch.RAPID->.21f
            else->.40f
        }
        val torque=when(punch){
            Punch.HOOK->-side*5.92f+flank*1.18f
            Punch.DOUBLE->flank*1.31f
            Punch.UPPER->side*.52f+flank*1.57f
            Punch.RAPID->side*1.67f+flank*1.47f
            else->side*1.36f+flank*2.71f
        }
        val nod=when(punch){
            Punch.UPPER->if(head)-3.37f else -2.22f
            Punch.HOOK->if(head)-1.74f else -.56f
            Punch.RAPID->if(head)-1.83f else -.44f
            Punch.CHARGE->if(head)-3.17f else -1.45f
            else->if(head)-2.78f else -.71f
        }
        back.kick(amount*push)
        up.kick(amount*lift)
        twist.kick(amount*torque)
        tip.kick(amount*nod)
    }
    fun tick(dt:Float){back.step(dt);up.step(dt);twist.step(dt);tip.step(dt)}
}

/** At 46% of the flight the rope catches and bends, then sends the fighter back. */
internal fun rebound(t:Float):Float{
    val x=t.coerceIn(0f,1f)
    return when{
        x<.39f -> 1f-((.39f-x)/.39f).pow(1.23f)
        x<.54f -> 1f+.075f*sin((x-.39f)/.15f*PI.toFloat())
        else -> (1f-(x-.54f)/.46f).coerceAtLeast(0f).pow(1.31f)
    }
}
