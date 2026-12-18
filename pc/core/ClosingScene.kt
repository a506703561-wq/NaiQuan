package dev.naiquan

/** The invitation and the first farewell share a level, room-locked reach.
 * All heights are relative to the eyes at entry, independent of head pitch. */
internal class FinaleReach {
    companion object {
        const val RIM=.036f
        const val CHEST=1.04f
    }
    var scale=1f; private set
    var chestY=0f; private set
    var depth=0f; private set
    var contact=0f; private set
    var ribbonSlope=0f; private set

    private fun ease(t:Float,start:Float,end:Float):Float {
        val u=((t-start)/(end-start)).coerceIn(0f,1f)
        return u*u*(3f-2f*u)
    }

    fun update(belly:Boolean,time:Float,reach:Float,normal:Float){
        // Invitation.time stops at 8 until a fresh fingertip touches the ring.
        val rise=if(belly)ease(time,5.6f,7.8f)*(1f-ease(time,8.2f,10.5f))
            else ease(time,1.3f,2.65f)
        contact=(.84f*reach+.018f).coerceIn(.36f,.56f)
        val socket=FrogProfiles.socket(1,Part.BELLY)
        val bounds=FrogProfiles.envelope(1)
        // Fit the whole frog in view at hand distance. The extended finger
        // has more room for the body behind it than the ring on the skin.
        val close=minOf(normal,contact*if(belly).86f else 1.34f)
        val rest=if(belly)maxOf(reach+.34f*normal,.39f+bounds[1]*normal) else 1.17f
        val near=contact+if(belly)socket[2]*close+RIM else .78f*close
        scale=normal*(1f-rise)+close*rise
        depth=rest*(1f-rise)+near*rise
        chestY=-.40f*normal*(1f-rise)+if(belly)(CHEST-socket[1])*close*rise else 0f
        val crown=chestY+(bounds[2]-CHEST+.035f)*scale
        ribbonSlope=(crown/(depth-bounds[1]*scale)+.11f).coerceIn(.21f,.79f)
    }
}

/** The wait for a deliberate touch doesn't count towards the 15s entrance. */
internal class Invitation {
    var accepted=false
        private set
    var time=0f
        private set
    val ready get()=accepted && time>=15f
    fun tick(dt:Float,touch:Boolean){
        if(!accepted && time>=8f && touch)accepted=true
        time=minOf(time+dt,if(accepted)15f else 8f)
    }
}

/** Tracked seconds only, except the final ripple. No clock can award a victory. */
internal class MirrorEnding {
    var stage=0
        private set
    var time=0f
        private set
    var missing=0f
        private set
    var hold=0f
        private set
    val canAssist get()=stage<3 && missing>=5f
    val complete get()=stage==4
    fun advance(){
        if(!complete)stage++
        time=0f;missing=0f;hold=0f
    }
    fun tick(dt:Float,tracked:Boolean,touch:Boolean){
        if(complete)return
        if(!tracked && stage<3){
            missing+=dt;hold=0f;return
        }
        missing=0f;time+=dt
        when(stage){
            0->if(time>=3f && touch)advance()
            1->if(time>=15f)advance()
            2->{
                hold=if(touch)hold+dt else 0f
                if(hold>=.30f)advance()
            }
            3->if(time>=.85f)advance()
        }
    }
}
