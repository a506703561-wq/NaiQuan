package dev.naiquan

/** A snapshot of what Balance actually awarded. The meter, the actor and the
 * sound mix read the same events. None of them re-evaluate a punch or a block. */
internal enum class BreakSource(val label:String) {
    OPEN("打中空当"), WEAK("打中弱点"), POWER("重拳"), CHARGED("蓄力拳"), PRESS("重拳压架"),
    CHARGED_PRESS("蓄力压架"),
    BLOCK("完美格挡"), DODGE("完美闪避"), COMBINED("合计削韧")
}

internal class BreakFeedback {
    var gainId=0; private set
    var startId=0; private set
    var amount=0f; private set
    var part:Part?=null; private set
    var source=BreakSource.OPEN; private set
    var early=false; private set
    var releaseGain=0f; private set
    var alsoBlocked=false; private set
    var gainAge=Float.POSITIVE_INFINITY; private set
    var startAge=Float.POSITIVE_INFINITY; private set
    var stoppedAge=Float.POSITIVE_INFINITY; private set
    var cappedAge=Float.POSITIVE_INFINITY; private set
    var expiredAge=Float.POSITIVE_INFINITY; private set
    var falling=false; private set
    var crossed=false; private set

    fun reset(){
        // IDs are monotone within a fight, even if practice repeats a drill.
        gainAge=Float.POSITIVE_INFINITY;startAge=Float.POSITIVE_INFINITY
        expiredAge=Float.POSITIVE_INFINITY;stoppedAge=Float.POSITIVE_INFINITY;cappedAge=Float.POSITIVE_INFINITY
        amount=0f;part=null;early=false;crossed=false;falling=false
        releaseGain=0f;alsoBlocked=false
    }
    fun tick(dt:Float){
        gainAge+=dt;startAge+=dt;stoppedAge+=dt;cappedAge+=dt;expiredAge+=dt
        falling=false
    }
    fun decay(previous:Float,current:Float){falling=current<previous}
    fun expired(){
        expiredAge=0f
        // A failed hit on the last frame must not reappear after timeout.
        stoppedAge=Float.POSITIVE_INFINITY;cappedAge=Float.POSITIVE_INFINITY
    }
    fun gained(previous:Float,current:Float,kind:BreakSource,site:Part?){
        val delta=current-previous
        if(delta<=0f)return
        // Two contacts may arrive in the same hand sample. Preserve their sum
        // on the bar and use the most recent contact for the physical reaction.
        val together=gainAge==0f
        amount=if(together)amount+delta else delta
        source=if(together)BreakSource.COMBINED else kind
        // A perfect defence can resolve after a punch in this same sample.
        // It contributes points but has no contact site of its own.
        if(!together || site!=null)part=site
        alsoBlocked=stoppedAge==0f || together && alsoBlocked
        crossed=(together && crossed) || (previous<75f && current>=75f)
        gainId++;gainAge=0f
        stoppedAge=Float.POSITIVE_INFINITY;cappedAge=Float.POSITIVE_INFINITY;expiredAge=Float.POSITIVE_INFINITY
        falling=false
    }
    fun attack(before:Float,after:Float,site:Part?,blocked:Boolean,heavy:Boolean,charged:Boolean,weak:Boolean){
        if(after<=before){
            // An ordinary hit on a reserved dodge bar earns nothing. Do not
            // attribute the preceding parry's gain to that punch. A real break
            // is committed separately by begin() later in the same frame.
            if(gainAge==0f){
                if(blocked)alsoBlocked=true
                return
            }
            stoppedAge=if(blocked)0f else Float.POSITIVE_INFINITY
            cappedAge=if(blocked)Float.POSITIVE_INFINITY else 0f
            expiredAge=Float.POSITIVE_INFINITY
            gainAge=Float.POSITIVE_INFINITY;amount=0f;part=null;crossed=false;alsoBlocked=false
            return
        }
        val reason=when {
            blocked && charged -> BreakSource.CHARGED_PRESS
            blocked -> BreakSource.PRESS
            weak -> BreakSource.WEAK
            charged -> BreakSource.CHARGED
            heavy -> BreakSource.POWER
            else -> BreakSource.OPEN
        }
        gained(before,after,reason,site)
    }
    fun begin(value:Float){
        startId++;startAge=0f
        early=value<100f
        // A counter that cashed a full bar didn't earn the parry's points again.
        releaseGain=if(gainAge==0f)amount else 0f
        stoppedAge=Float.POSITIVE_INFINITY;cappedAge=Float.POSITIVE_INFINITY;expiredAge=Float.POSITIVE_INFINITY
        falling=false
    }
}

