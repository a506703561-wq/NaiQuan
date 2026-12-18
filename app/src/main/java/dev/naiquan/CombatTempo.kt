package dev.naiquan

/** The combat cycle is separate from the player's taunt meter. It never
 * replaces an incoming attack or changes the length of a defense window. */
internal enum class Mood(val label:String){NORMAL("常态"),ANGRY("发怒"),WEAK("虚弱")}

internal data class Temperament(
    val style:String, val calm:Float, val fury:Float, val rest:Float,
    val pause:Float, val flurry:Int, val defenses:Int,
    val first:Part, val second:Part, val hold:Float, val gap:Float, val bonus:Int
){
    companion object {
        // Form order matches Style. Flurry is the number of attacks in one
        // group. Defenses caps the number of answers that shorten the phase.
        private val forms=arrayOf(
            Temperament("攻守均衡",12.0f,11.5f, 9.2f,.46f,4,6, Part.HEAD, Part.BELLY,1.25f,3.20f,5),
            Temperament("快进快退",11.0f,10.6f, 8.4f,.37f,4,5, Part.LEFT, Part.RIGHT, .94f,2.85f,5),
            Temperament("护腹反扑",12.8f,12.0f, 9.8f,.49f,4,6, Part.BELLY,Part.CHEST,1.52f,3.05f,6),
            Temperament("两翼快攻",10.6f,11.8f, 9.0f,.34f,5,7, Part.RIGHT,Part.LEFT,1.06f,2.80f,5),
            Temperament("佯退突袭",12.6f,10.4f, 9.6f,.38f,4,5, Part.CHEST,Part.HEAD,1.22f,3.40f,5),
            Temperament("急攻短歇",10.0f,13.0f, 8.0f,.32f,6,8, Part.HEAD, Part.LEFT,1.02f,2.70f,7),
            Temperament("重压连击",10.3f,14.0f,10.4f,.36f,6,8, Part.HEAD, Part.CHEST,1.45f,3.60f,6),
            Temperament("护胸蓄势",13.4f,11.2f,10.0f,.50f,4,6, Part.CHEST,Part.BELLY,1.68f,3.10f,6),
            Temperament("变速抢拍",13.6f,10.0f,10.5f,.43f,5,6, Part.HEAD, Part.RIGHT,1.16f,3.85f,5),
            Temperament("远退快返",11.4f,12.2f, 9.1f,.33f,5,7, Part.LEFT, Part.HEAD,1.08f,2.95f,6),
            Temperament("短促爆发",10.8f,12.6f, 8.6f,.30f,5,7, Part.RIGHT,Part.CHEST,1.12f,2.90f,7),
            Temperament("抱击长歇",14.0f,10.8f,11.0f,.54f,4,5, Part.BELLY,Part.HEAD,1.80f,3.65f,6)
        )
        val awakened=Temperament("模仿反击",11.2f,13.6f,9.4f,.39f,5,8,Part.CHEST,Part.LEFT,1.21f,3.15f,7)
        operator fun get(form:Int)=forms[form-1]
    }
}

internal class CombatTempo {
    private companion object {
        const val MIN_PHASE=7f
        const val MIN_OPENING=2.5f
    }
    var mood=Mood.NORMAL; private set
    var age=0f; private set
    var serial=0; private set
    private var effort=0f
    private var defended=0
    private var blows=0
    var guardBeat=-1; private set
    private var profile=Temperament[1]
    // Keep the meter moving through the protected part of a phase. A burst
    // of contacts cannot show an empty meter several seconds before the turn.
    private val duration get()=when(mood){
        Mood.NORMAL -> profile.calm
        Mood.ANGRY -> profile.fury
        Mood.WEAK -> profile.rest
    }
    private val deadline get()=if(mood==Mood.WEAK)duration else maxOf(MIN_PHASE,duration-effort)
    val remaining get()=((deadline-age)/duration).coerceIn(0f,1f)
    fun reset(){
        serial=0
        mood=Mood.NORMAL
        age=0f;effort=0f;defended=0;blows=0;guardBeat=-1
    }
    fun contact(power:Boolean){
        if(mood==Mood.NORMAL)effort+=if(power).48f else .27f
    }
    fun answer(success:Boolean,perfect:Boolean){
        if(mood!=Mood.ANGRY)return
        blows++
        if(success && defended<profile.defenses){
            defended++
            effort+=if(perfect).53f else .30f
        }
    }
    /** Return true only on a transition, between complete attacks. */
    fun step(seconds:Float,style:Temperament,clear:Boolean,provoked:Boolean=false):Boolean{
        if(!seconds.isFinite() || seconds<=0f)return false
        profile=style
        age+=seconds
        if(!clear)return false
        val next=when(mood){
            Mood.NORMAL -> if(provoked || age>=deadline)Mood.ANGRY else return false
            // Count resolved attacks, including avoided or interrupted ones.
            // An early parry can cut a group short, so let another group start.
            Mood.ANGRY -> if(blows>=style.flurry && age>=deadline)Mood.WEAK else return false
            Mood.WEAK -> if(age>=deadline)Mood.NORMAL else return false
        }
        mood=next;age=0f;effort=0f;defended=0;blows=0;guardBeat=-1;serial++
        return true
    }
    /** Return a new guard once per beat. A break in the guard must not be
     * overwritten immediately by the next frame. */
    fun guard():Part?{
        if(mood!=Mood.WEAK)return null
        val cycle=profile.hold+profile.gap
        val beat=(age/cycle).toInt()
        // Fight applies a full hold even for a late poll. Leave room for a
        // complete combination both before the next guard and before recovery.
        if(beat==guardBeat || age-beat*cycle>=profile.hold ||
            minOf(profile.rest,(beat+1)*cycle)-age<profile.hold+MIN_OPENING)return null
        guardBeat=beat
        return if(beat%2==0)profile.first else profile.second
    }
}

