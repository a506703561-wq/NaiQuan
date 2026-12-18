package dev.naiquan

import com.pico.spatial.core.math.Vector3
import kotlin.math.max
import kotlin.math.sqrt

/** Local offsets for the real-time puppet and its off-screen portrait.
 * Both use the green irises and mouth meshes of the original form 01. */
internal class MirrorFacePose {
    class Feature {
        var x=0f
        var y=0f
        var z=0f
        var sx=1f
        var sy=1f
        var sz=1f
        var rx=0f
        var ry=0f
        var rz=0f
    }

    val left=Feature()
    val right=Feature()
    val mouth=Feature()
    var open=false
        private set
    // Facial inputs never animate body joints or substitute a hand shape.
    val pitch=0f
    val yaw=0f
    val roll=0f
    val squash=0f
    val belly=0f

    @Suppress("UNUSED_PARAMETER")
    fun update(expression:MirrorExpression,headRoll:Float,time:Float){
        val laugh=expression.laugh.coerceIn(0f,1f)
        val surprise=expression.surprise.coerceIn(0f,1f)*(1f-.75f*laugh)
        val puzzled=expression.confusion.coerceIn(0f,1f)*(1f-laugh)
        val grin=expression.smile.coerceIn(0f,1f)
        val serious=expression.anger.coerceIn(0f,1f)*(1f-laugh)
        val raised=if(expression.valid)expression.browTilt
            else if(headRoll<0f)puzzled else -puzzled

        for(i in 0..1){
            val eye=if(i==0)left else right
            val side=if(i==0)-1f else 1f
            val lift=raised*side
            val blink=if(i==0)expression.blinkLeft else expression.blinkRight
            val lid=if(i==0)expression.lidLeft else expression.lidRight
            val x=if(i==0)expression.gazeX else expression.gazeRightX
            val y=if(i==0)expression.gazeY else expression.gazeRightY
            // A sampled blink can peak below 1 between render frames. Keep
            // the two lids independent and ignore small resting offsets.
            val closure=((blink-.045f)/.79f).coerceIn(0f,1f)
            val visible=1f-closure*closure*(3f-2f*closure)
            val aperture=when{
                !expression.valid -> 1f+.24f*surprise+.12f*lift-.30f*serious
                lid>0f -> 1f+.27f*lid
                else -> 1f+.48f*lid
            }
            eye.x=-side*.004f*serious
            eye.y=.013f*lift+.007f*surprise-.006f*serious
            eye.z=.005f*surprise+.003f*serious
            eye.sx=1f+.08f*surprise+.023f*lift
            eye.sy=max(.04f,visible*aperture)
            eye.sz=1f+.06f*surprise
            // Form 01 has the pupil and iris painted on a spherical eye.
            // Rotate about its center. A real blink alone closes the lid.
            eye.rx=-.30f*y*visible
            eye.ry=.36f*x
            eye.rz=side*(.28f*serious+.12f*lift)
        }

        val aperture=expression.jawOpen.coerceIn(0f,1f)
        open=aperture>.08f
        mouth.x=if(expression.valid)0f else .009f*raised
        mouth.rz=if(expression.valid).124f*expression.lipTilt else .083f*raised
        if(open){
            // The Laugh mesh curves back 70 mm below its upper lip. When
            // only Y is compressed, the tongue ends up inside the torso.
            // Fit the same rounded muzzle at each opening in both renderers.
            mouth.sy=(.13f+aperture).coerceAtMost(1f)
            val compression=1f-mouth.sy
            mouth.sx=.55f+.40f*mouth.sy+(.11f*grin+.03f*laugh)*(1f-.65f*mouth.sy)-.09f*surprise
            mouth.sz=mouth.sy+.30f*compression*compression
            mouth.rx=-.42f*compression*compression
            mouth.y=.028f*compression
            mouth.z=.006f*surprise
        }else{
            // Smile has a shallow 8 mm arc. Increase its curvature as
            // well as its width, keeping the tips against the cheeks.
            mouth.sx=1f+.16f*grin-.10f*serious-.097f*puzzled
            mouth.sy=(.71f+1.65f*grin-.30f*serious-.18f*puzzled).coerceAtLeast(.35f)
            mouth.sz=1f+.19f*grin
            mouth.rx=0f
            mouth.y=.004f*grin-.006f*serious
            mouth.z=.002f*grin+.006f*(serious+puzzled)
        }
    }

    fun target(hand:Vector3?,side:Float):Vector3{
        val point=hand ?: return Vector3(.359f*side,.761f,.421f)
        // Preserve measured reach and height. Only resolve penetration of
        // the frog's larger belly, with continuous clearance at its edge.
        if(point.z<=0f || point.z>=.505f)return point
        val x=point.x/.375f
        val y=(point.y-.79f)/.352f
        val inside=1f-x*x-y*y
        if(inside<=0f)return point
        val clearance=.505f*sqrt(inside)
        return if(point.z<clearance)Vector3(point.x,point.y,clearance) else point
    }
    fun elbow(hand:Vector3,side:Float)=Vector3(side*.416f+hand.x*.163f,
        .472f+hand.y*.284f,.11f+.21f*hand.z)
    fun turn(side:Float)=-side*.16f
}
