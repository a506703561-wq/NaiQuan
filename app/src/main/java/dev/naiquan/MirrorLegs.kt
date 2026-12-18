package dev.naiquan

import com.pico.spatial.core.math.Vector3 as V
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** The character has a single hip bone on each side. Retarget the user's long
 * legs to the frog's short legs without changing its stance or stretching a foot. */
internal data class MirrorLeg(
    val pitch:Float=0f, val roll:Float=0f, val length:Float=1f,
    val footRise:Float=0f, val hipOffset:V=V.ZERO
){
    companion object { val rest=MirrorLeg() }
}

internal data class MirrorLegs(val left:MirrorLeg,val right:MirrorLeg) {
    fun forSide(side:Float)=if(side<0f)left else right

    /** Draw-time correction only. Never feed a shortened, grounded pose
     * back into the tracking filter, even when rendering a second eye. */
    fun grounded(squat:Float,pitch:Float,roll:Float,height:Float):MirrorLegs {
        val depth=(-squat/MirrorKinematics.MAX_DROP).coerceIn(0f,1f)
        val width=1f/sqrt(height)
        // Vertical row of Ry * Rx * Rz * scale. Yaw leaves it unchanged.
        val nx=width*sin(roll)*cos(pitch)
        val ny=height*cos(roll)*cos(pitch)
        val nz=-width*sin(pitch)
        val center=squat+.782f*height+(.404f-.782f)*ny
        val inv=1f/(nx*nx+ny*ny+nz*nz)
        fun plant(leg:MirrorLeg,side:Float):MirrorLeg {
            // Counter the torso tilt before applying the tracked leg. A small
            // outward fold also gives untracked feet a natural crouching pose.
            val fold=depth*(1f-2f*leg.footRise).coerceIn(0f,1f)
            val p=atan2(nz,ny)+leg.pitch-.18f*fold
            val cp=cos(p)
            val sp=sin(p)
            val up=ny*cp+nz*sp
            val r=atan2(-nx,up)+leg.roll+side*.066f*fold
            val cr=cos(r)
            val sr=sin(r)
            val x=side*(nx*cr+up*sr)
            val y=up*cr-nx*sr
            val z=nz*cp-ny*sp
            val pivot=center+.218f*side*nx
            val target=.003f+leg.footRise
            val bent=leg.length*(1f-.32f*fold)
            val gap=pivot+sole(x,y*bent,z)-target
            // Flex the legs first. Correct only the residual contact error
            // at the hip so a planted foot never stretches or clips the mat.
            val length=(bent+gap/max(.14f,.39f*y)).coerceIn(.50f,1.16f)
            val residual=target-pivot-sole(x,y*length,z)
            val offset=V(nx*residual*inv,ny*residual*inv,nz*residual*inv)
            return MirrorLeg(p,r,length,leg.footRise,offset)
        }
        return MirrorLegs(plant(left,-1f),plant(right,1f))
    }

    companion object {
        val rest=MirrorLegs(MirrorLeg.rest,MirrorLeg.rest)

        // Heel, sole, four toes and lower calf from the form-01 sweep in
        // tools/frog_make.py. Values are (outward, y, z, radius) from HipR.
        private val foot=floatArrayOf(
            .238f,-.337f,.093f,.055f, .280f,-.345f,.134f,.052f,
            .316f,-.352f,.168f,.049f, .314f,-.376f,.261f,.025f,
            .364f,-.376f,.246f,.025f, .400f,-.376f,.216f,.025f,
            .413f,-.376f,.165f,.025f, .206f,-.301f,.073f,.058f,
            .201f,-.237f,.058f,.084f
        )
        private fun sole(x:Float,y:Float,z:Float):Float {
            val normal=sqrt(x*x+y*y+z*z)
            var bottom=Float.POSITIVE_INFINITY
            var i=0
            while(i<foot.size){
                bottom=min(bottom,x*foot[i]+y*foot[i+1]+z*foot[i+2]-normal*foot[i+3])
                i+=4
            }
            return bottom
        }

        fun follow(previous:MirrorLegs, m:Motion, angle:Float, dt:Float):MirrorLegs =
            follow(previous,m.pelvis,m.leftKnee,m.rightKnee,m.leftAnkle,m.rightAnkle,m.height,angle,dt)

        /** Both tracking backends supply room-space points. Keep the wearer's
         * left on screen left and reflect depth once, relative to the pelvis. */
        internal fun follow(previous:MirrorLegs, hip:V?, leftKnee:V?, rightKnee:V?,
                            leftAnkle:V?, rightAnkle:V?, height:Float, angle:Float, dt:Float):MirrorLegs {
            val origin=hip ?: return rest
            if(!height.isFinite() || height<=0f || !angle.isFinite() || !dt.isFinite())return rest
            val size=(height/1.55f).coerceIn(.68f,1.25f)
            val c=cos(angle)
            val s=sin(angle)
            val gain=if(previous===rest && dt<=0f)1f else 1f-exp(-dt.coerceIn(0f,.08f)*19f)
            fun forward(p:V)=(-p.x*s-p.z*c)/size
            fun across(p:V)=(p.x*c-p.z*s)/size
            fun blend(a:Float,b:Float)=a+(b-a)*gain
            fun knee(p:V?)=p?.let{it-origin}?.takeIf{it.length()/size in .16f.. .78f}
            fun ankle(p:V?,knee:V?):V?{
                val foot=p?.let{it-origin}?:return null
                if(foot.length()/size !in .11f..1.51f)return null
                if(knee!=null && (foot-knee).length()/size !in .16f.. .73f)return null
                return foot
            }
            val lk=knee(leftKnee)
            val rk=knee(rightKnee)
            val la=ankle(leftAnkle,lk)
            val ra=ankle(rightAnkle,rk)
            if(lk==null && rk==null && la==null && ra==null)return rest
            fun rise(p:V?,other:V?):Float=if(p==null || other==null)0f else
                ((p.y-other.y)/size-.018f).coerceIn(0f,.26f)/.26f
            fun leg(side:Float,upper:V?,ankle:V?,otherKnee:V?,otherAnkle:V?,last:MirrorLeg):MirrorLeg {
                // An observed ankle can still drive the single hip joint
                // when the knee is unavailable. Never copy the opposite leg.
                val axis=upper ?: ankle ?: return MirrorLeg.rest
                val drop=(-axis.y/size).coerceAtLeast(.14f)
                val up=max(rise(upper,otherKnee),rise(ankle,otherAnkle))
                val lift=up*up*(3f-2f*up)
                // Preserve a raised foot even if both knees are level. Estimate
                // flexion from the ratio of vertical drop to total leg length.
                val bend=if(upper!=null && ankle!=null){
                    val straight=(upper.length()+(ankle-upper).length()).coerceAtLeast(.18f)
                    ((.94f+ankle.y/straight)*1.55f).coerceIn(0f,1f)
                }else 0f
                val front=forward(axis)*.74f+forward(ankle ?: axis)*.26f
                val lateral=across(axis)*.65f+across(ankle ?: axis)*.35f
                val spread=lateral-side*.103f
                val pitch=(-.56f*atan2(front,drop)-.19f*lift).coerceIn(-.82f,.43f)
                val roll=(.54f*atan2(spread,drop)+side*.1f*lift).coerceIn(-.39f,.39f)
                val scale=1f-.34f*max(bend,.80f*lift)
                // A lifted knee alone need not take a planted foot off the floor.
                val raised=when{
                    ankle!=null && otherAnkle!=null -> rise(ankle,otherAnkle)
                    upper!=null && otherKnee!=null -> .82f*rise(upper,otherKnee)
                    else -> .6f*bend
                }
                return MirrorLeg(blend(last.pitch,if(abs(pitch)<.02f)0f else pitch),
                    blend(last.roll,if(abs(roll)<.023f)0f else roll),blend(last.length,scale),
                    blend(last.footRise,.235f*raised))
            }
            return MirrorLegs(leg(-1f,lk,la,rk,ra,previous.left),
                leg(1f,rk,ra,lk,la,previous.right))
        }
    }
}
