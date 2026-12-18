package dev.naiquan

import kotlin.math.max
import kotlin.math.min
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** The opponent's stance, movement budget and recovery belong to the current form,
 * including the copied form of the awakening boss. All distances are in metres. */
internal enum class Response { HOLD, REPLY, WEAVE, BAIT }

internal data class Style(
    val reachGap:Float, val sidestep:Float, val delay:Float, val erosion:Float,
    val onBlock:Response, val fakeChance:Float, val biteChance:Float,
    val attackPace:Float=1f, val needsRetreat:Boolean=false
) {
    /** Sample once per blocked contact. A form favours one response but may
     * change tactics when cornered, chased or facing repeated punches. */
    fun replyToBlock(rng:Random,repeated:Boolean,streak:Int,chases:Int,meter:Float,
                     health:Float,elite:Boolean):Response {
        val pressure=(meter*.01f).coerceIn(0f,1f)
        val hurt=1f-health.coerceIn(0f,1f)
        val combo=streak.coerceIn(0,5)*.2f
        val hold=1.5f-pressure+.8f*hurt + if(onBlock==Response.HOLD)3f else 0f
        val reply=1f+combo+ (if(repeated)1.4f else 0f) + (if(elite).5f else 0f) +
            if(onBlock==Response.REPLY)3f else 0f
        val weave=.65f+1.9f*pressure+hurt+combo + if(onBlock==Response.WEAVE)3f else 0f
        val bait=.35f+fakeChance*(if(chases>=2)3.5f else 1f) + (if(elite).45f else 0f) +
            if(onBlock==Response.BAIT)3f else 0f
        val roll=rng.nextFloat()*(hold+reply+weave+bait)
        return when {
            roll<hold -> Response.HOLD
            roll<hold+reply -> Response.REPLY
            roll<hold+reply+weave -> Response.WEAVE
            else -> Response.BAIT
        }
    }

    fun bluffOdds(chases:Int,meter:Float,health:Float,rage:Float,elite:Boolean):Float {
        if(chases<2)return 0f
        val chaseBias=(chases-2).coerceAtMost(3)*.055f
        return (fakeChance+chaseBias+.09f*(1f-health)-.0012f*meter-.08f*rage+
            if(elite).08f else 0f).coerceIn(.12f,.96f)
    }

    fun biteOdds(chases:Int,meter:Float,health:Float,rage:Float):Float {
        val confidence=(chases-2).coerceIn(0,3)*.045f
        return (biteChance+confidence+.15f*rage-.0014f*meter-.1f*(1f-health)).coerceIn(.12f,.94f)
    }

    companion object {
        private val forms=arrayOf(
            Style(.24f,.07f,3f,5f,Response.HOLD, .36f,.56f),                    // 本体
            Style(.32f,.16f,2f,8f,Response.WEAVE,.38f,.55f,1f,true),             // 蛋
            Style(.26f,.05f,3f,5f,Response.REPLY,.30f,.56f,.92f),               // 盘卷
            Style(.27f,.18f,3f,5f,Response.WEAVE,.36f,.52f,.90f),               // 四足
            Style(.34f,.13f,2f,8f,Response.BAIT, .88f,.40f,1.14f,true),         // 比心
            Style(.21f,.10f,3f,5f,Response.REPLY,.40f,.87f,.78f),               // 赫
            Style(.20f,.04f,4f,3f,Response.REPLY,.30f,.86f,.75f),               // 奶龙
            Style(.30f,.12f,3f,5f,Response.HOLD, .52f,.55f),                    // 天使
            Style(.28f,.12f,3f,5f,Response.BAIT, .58f,.45f,1.08f),              // 温柔
            Style(.35f,.16f,2f,8f,Response.BAIT, .90f,.39f,1.15f,true),         // 苍
            Style(.30f,.13f,3f,5f,Response.REPLY,.70f,.60f,.85f),               // 茈
            Style(.22f,.08f,4f,3f,Response.HOLD, .28f,.62f,1.08f)               // 慈爱
        )
        operator fun get(form:Int)=forms[form-1]
    }
}

/** Targets for the rig, never a displacement of the user's camera. */
internal class Footwork {
    var gap=0f; private set
    var side=0f; private set
    var retreating=false; private set
    var fake=false; private set
    var recovered=false; private set
    private var direction=1f
    private var pause=0f
    private var angle=0f
    private var route=0
    private var stride=0f
    private var fakeTime=0f
    private var canBite=true
    private var slip=0f
    private var feint=0f
    val weaving get()=slip>0f
    val feinting get()=feint>0f
    fun reset(){
        gap=0f;side=0f;pause=0f;angle=0f;slip=0f;feint=0f
        direction=1f;fakeTime=0f;route=0;stride=0f
        retreating=false;fake=false;recovered=false;canBite=true
    }
    fun back(bluff:Boolean=false,delay:Float=.1f){
        if(retreating || fake)return
        slip=0f;feint=0f
        direction=-direction
        retreating=true;recovered=false
        stride=0f
        if(!bluff)route=(route+1)%3
        fake=bluff;canBite=true;fakeTime=1.32f
        pause=delay.coerceAtLeast(0f)
    }
    fun close(wait:Float=.5f) {
        retreating=false;fake=false;recovered=false;pause=wait;slip=0f;feint=0f
    }
    fun plant(){
        close()
        gap=0f;side=0f
    }
    fun weave(){
        close(.66f)
        direction=if(side>=0f)-1f else 1f
        slip=.44f
    }
    fun baitStep(prime:Boolean){
        close(.7f)
        if(prime)back(true,0f)
        else {
            direction=-direction
            feint=.46f
        }
    }
    fun bait(odds:Float,rng:Random):Boolean{
        if(!fake || !canBite)return false
        canBite=false
        return rng.nextFloat()<odds
    }
    val canRetreat get()=pause<=0f && gap<.05f && !retreating && !weaving && !feinting

    /** Circle within chase range after the initial step. Route choices belong to
     * this exchange, so frame rate cannot change attack rolls or the next cue. */
    private fun circle(dt:Float,style:Style) {
        stride+=dt
        val depth=when(route){
            0 -> .045f
            1 -> .02f
            else -> if(style.needsRetreat)0f else -.02f
        }
        val outer=(style.reachGap+depth).coerceIn(.21f,.35f)
        val width=(.085f+style.sidestep).coerceAtMost(.26f)
        val speed=.68f
        val planted=(stride-outer/speed).coerceAtLeast(0f)
        // Plant first, then either cut through centre or probe down one flank.
        val swing=cos(planted*(if(route==0)2.05f else 2.65f))
        val flank=if(route==2).53f+.47f*swing else swing
        val dip=(outer-.20f).coerceAtMost(.09f)
        val probe=.5f-.5f*cos((planted-.13f).coerceAtLeast(0f)*4.35f)
        gap=toward(gap,outer-dip*probe,speed*dt)
        side=toward(side,direction*width*flank,.70f*dt)
        if(stride>=outer/speed)recovered=true
    }
    fun step(seconds:Float,style:Style,approach:Boolean,stay:Boolean,holdFake:Boolean=false,
             roam:Boolean=false){
        if(!seconds.isFinite() || seconds<=0f)return
        angle+=seconds*2.6f
        val wait=pause
        pause=max(0f,pause-seconds)
        if(approach || stay)close()
        // These are short evasions, with no recovery or dash opportunity.
        if(weaving || feinting){
            val remaining=if(weaving)(slip-seconds)/.44f else (feint-seconds)/.46f
            val arc=sin(PI.toFloat()*remaining.coerceIn(0f,1f))
            val offset=if(weaving).13f+.6f*style.sidestep else .065f
            side=toward(side,direction*offset*arc,seconds*1.55f)
            gap=toward(gap,arc*(if(weaving).035f else .105f),seconds*.94f)
            slip=max(0f,slip-seconds);feint=max(0f,feint-seconds)
            return
        }
        var advance=seconds
        if(retreating){
            // Split the frame at the actual end of the tell. A longer sample
            // must not give the opponent a free step before a player can react.
            val available=(seconds-wait).coerceAtLeast(0f)
            if(available==0f)return
            if(roam && !fake){
                circle(available,style)
                return
            }
            val speed=.62f
            val visible=if(fake && !holdFake)
                (available-(.19f-gap).coerceAtLeast(0f)/speed).coerceAtLeast(0f) else 0f
            val returning=if(visible>0f)(visible-fakeTime).coerceAtLeast(0f) else 0f
            val back=available-returning
            gap=toward(gap,style.reachGap,speed*back)
            side=toward(side,direction*style.sidestep*(.76f+.24f*sin(angle)),.50f*back)
            if(!fake && gap>=style.reachGap)recovered=true
            if(visible<=0f)return
            fakeTime-=visible
            if(fakeTime>0f)return
            // A bluff never restores balance. Spend only the leftover part of
            // this frame coming forward after the 1.32 s fake-out.
            close(max(0f,.45f-returning))
            advance=returning
        }
        val speed=when {
            approach && roam -> .98f
            approach || stay -> 2.05f
            else -> .87f
        }
        val probing=roam && !approach && !stay && pause<=0f
        val depth=if(probing).02f*(1f-cos(angle)) else 0f
        gap=toward(gap,depth,speed*advance)
        val lateral=when {
            stay || roam && approach -> 0f
            approach -> direction*min(style.sidestep,.055f)
            probing -> (.045f+.42f*style.sidestep)*sin(angle)
            else -> .24f*style.sidestep*sin(angle)
        }
        side=toward(side,lateral,(if(approach || stay)1.05f else .50f)*advance)
    }
    private fun toward(x:Float,y:Float,d:Float)=x+(y-x).coerceIn(-d,d)
}

internal enum class Gate { NONE, BLOCK, DODGE }

/** Meter is independent of both armour durability and player stamina.
 * An unspent defensive full gauge is a reservation, not an automatic stagger. */
internal class Balance {
    // Keep fractional decay between frames. At 90 Hz, repeated float
    // subtraction can otherwise leave a nominal 100-point hit at 99.999.
    private var points=0.0
    val value get()=points.toFloat()
    var gate=Gate.NONE; private set
    private var idle=0.0
    private var penalty=0.0
    fun reset(){ points=0.0;gate=Gate.NONE;idle=0.0;penalty=0.0 }
    fun parry(dodge:Boolean){
        if(gate!=Gate.NONE)return
        gain(if(dodge)18 else 22,false)
        if(value>=100f)gate=if(dodge)Gate.DODGE else Gate.BLOCK
    }
    private fun gain(n:Int,locked:Boolean){
        if(n<=0)return
        penalty=0.0;idle=0.0
        points=min(if(locked)99.0 else 100.0,points+n)
    }
    fun attack(blocked:Boolean,heavy:Boolean,charged:Boolean,weak:Boolean,locked:Boolean,
               dodging:Boolean,crit:Boolean,openingBonus:Int=0):Boolean {
        val n=when {
            blocked -> if(charged)24 else if(heavy)16 else 0
            else -> (if(charged)26 else if(heavy)18 else 10) + openingBonus + if(weak)4 else 0
        }
        gain(n,locked)
        if(locked || n==0 || value<100f)return false
        // Only a parry that *filled* the meter reserves a counter. A punch
        // that supplies the final points breaks immediately, even after a slip.
        return when(gate){
            Gate.NONE -> true
            Gate.BLOCK -> !blocked
            Gate.DODGE -> dodging && !blocked && crit
        }
    }
    fun expired(){
        if(gate==Gate.NONE)return
        gate=Gate.NONE;penalty=3.0;idle=0.0
    }
    fun tick(seconds:Float,bout:Bout,style:Style,retreated:Boolean,idleAllowed:Boolean=true){
        if(!seconds.isFinite() || seconds<=0f || points<=0.0 || gate!=Gate.NONE)return
        val accelerated=min(penalty,seconds.toDouble())
        if(accelerated>0.0){
            penalty-=accelerated
            points=max(0.0,points-10.0*accelerated)
        }
        if(!idleAllowed || bout.id==1 || style.needsRetreat && !retreated)return
        val delay=style.delay-if(bout.elite).5f else 0f
        val wait=max(0.0,delay-idle)
        idle+=seconds-accelerated
        points=max(0.0,points-max(0.0,seconds-accelerated-wait)*style.erosion)
    }
}

/** Locked once when the actual attack begins. An ordinary hit may still deal
 * damage without being allowed to cancel the telegraphed response. */
internal data class Answer(val part:Part?=null,val heavy:Boolean=false,val left:Boolean?=null) {
    val label=buildString {
        if(left!=null)append(if(left)"左手" else "右手")
        if(heavy)append("重拳")
        // The fixed diamond may be under a plate. Every active Answer has
        // an exposed ring, even when the rule itself accepts either weak spot.
        append("打")
        if(part!=null)append(part.label)
        append("金圈")
    }
    fun accepts(s:Strike,isHeavy:Boolean)=(!heavy || isHeavy) &&
        (left==null || left==s.left) && (part==null || part==s.part)
}

internal class Resolve(private val bout:Bout) {
    private val threshold=when {
        bout.id<=4 -> 8
        bout.elite || bout.id>=19 -> 5
        else -> 6
    }
    var pressure=0; private set
    val ready get()=pressure>=threshold
    private var same=0
    private var key=-1
    private var change=0
    fun hit(interrupted:Boolean){
        pressure=min(threshold,pressure+if(interrupted)3 else 1)
    }
    fun consume(s:Strike?=null){
        pressure=0
        if(s==null){same=0;return}
        val signature=s.type.ordinal*2+if(s.left)1 else 0
        same=if(signature==key)same+1 else 1
        key=signature
        if(same>=2){change++;same=0}
    }
    fun rule(form:Int,move:Threat,opening:Part):Answer {
        if(move.hug && bout.id==17)return Answer(opening,heavy=true)
        if(!bout.elite && bout.id<19)return Answer()
        val side=when(move.guard){ Guard.LEFT->false; Guard.RIGHT->true; else->change%2==0 }
        val option=(form+change)%3
        return if(bout.id>=19) when(option) {
            0 -> Answer(opening,heavy=true)
            1 -> Answer(opening,left=side)
            else -> Answer(heavy=true,left=side)
        } else when(option) {
            0 -> Answer(opening)
            1 -> Answer(heavy=true)
            else -> Answer(left=side)
        }
    }
}
