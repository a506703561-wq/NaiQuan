package dev.naiquan

import kotlin.random.Random

/** The awakened opponent commits to a form before the transformation starts.
 * Only counters of completed actions are sampled, never the player's live pose. */
internal class OpponentReads(private val rng:Random) {
    private val previous=IntArray(14)
    private val recent=FloatArray(14)
    private val evidence=FloatArray(14)
    private val weights=FloatArray(13)
    private var first=true
    private var lastForm=0
    private var olderForm=0
    private var exposed=Guard.NONE
    private var demand=Dodge.NONE
    private var firstBeat=false
    private var invertOrder=false

    // Cap the contribution of a whole family, preserving ratios within it. A run
    // of 30 jabs and 6 hooks must not look like an even split. Early guards are
    // a subset of all guards and need exactly the same scale and decay.
    private fun sample(history:IntArray,range:IntRange,includeEarly:Boolean=false) {
        fun count(i:Int)=history.getOrElse(i){0}.coerceAtLeast(0)
        fun delta(i:Int)=if(first)0 else (count(i)-previous[i]).coerceAtLeast(0)
        var total=0f
        var fresh=0f
        for(i in range){
            total+=count(i)
            fresh+=delta(i)
        }
        val scale=10f/maxOf(10f,total)
        val gain=5f/maxOf(5f,fresh)
        fun update(i:Int){
            recent[i]=recent[i]*.55f+delta(i)*gain
            previous[i]=count(i)
            evidence[i]=previous[i]*scale+recent[i]*2f
        }
        for(i in range)update(i)
        if(includeEarly)update(13)
    }

    fun choose(history:IntArray):Int {
        sample(history,0..7)
        sample(history,8..10,includeEarly=true)
        sample(history,11..12)
        first=false
        firstBeat=true
        val left=evidence[8]
        val right=evidence[9]
        val cover=evidence[10]
        val duck=evidence[11]
        val lean=evidence[12]
        exposed=when {
            left>1.35f*right+1.5f -> Guard.RIGHT
            right>1.35f*left+1.5f -> Guard.LEFT
            else -> Guard.NONE
        }
        demand=when {
            duck>1.35f*lean+1.5f -> Dodge.LEAN
            lean>1.35f*duck+1.5f -> Dodge.DUCK
            else -> Dodge.NONE
        }
        val guards=left+right+cover
        val early=guards>=3f && evidence[13]>guards*.55f

        // Keep every school in circulation. Equal punch counts give equal
        // preference, rather than making the first enum value the favourite.
        weights.fill(1f)
        var punches=0f
        for(p in Punch.entries)punches+=evidence[p.habitSlot]
        for(punch in Punch.entries){
            val counter=when(punch){
                Punch.JAB -> 3
                Punch.CROSS -> 2
                Punch.HOOK -> 9
                Punch.UPPER -> 4
                Punch.DOUBLE -> 10
                Punch.RAPID -> 7
                Punch.CHARGE -> 6
            }
            val excess=(evidence[punch.habitSlot]-punches/Punch.entries.size).coerceAtLeast(0f)
            weights[counter]+=5f*excess/maxOf(6f,punches)
        }

        var total=0f
        for(form in 2..12){
            var weight=weights[form]
            if(early && form==5)weight+=4f
            if(cover>left+right+1f && (form==11 || form==7))weight+=1.65f
            if(left+right>2f*cover+1f && form==12)weight+=1f
            val lateral=when(form){
                2,3,4,5,6,9,10 -> true
                7,8 -> demand!=Dodge.LEAN
                else -> false
            }
            if(exposed!=Guard.NONE && lateral)weight+=1.35f
            if(demand==Dodge.LEAN && (form in 2..4 || form==6 || form==8 || form==10))weight+=2.1f
            if(demand==Dodge.DUCK && (form==5 || form==7 || form==8 || form==9 || form==12))weight+=2.1f
            if(form==olderForm)weight*=.55f
            if(form==lastForm)weight=0f
            // Introduce the imitation with a full two-beat exchange before
            // the single hug or the non-dodgeable violet finisher can appear.
            if(lastForm==0 && form>=11)weight=0f
            weights[form]=weight
            total+=weight
        }
        var roll=rng.nextFloat()*total
        var chosen=2
        for(form in 2..12){
            if(weights[form]==0f)continue
            chosen=form
            roll-=weights[form]
            if(roll<0f)break
        }
        olderForm=lastForm
        lastForm=chosen
        return chosen
    }

    /** Target a clear gap on the opener. Later beats can switch sides. */
    fun side():Guard {
        if(exposed!=Guard.NONE && (firstBeat || rng.nextFloat()<.35f))return exposed
        return if(rng.nextBoolean())Guard.LEFT else Guard.RIGHT
    }

    fun firstVariant(form:Int,index:Int):Boolean {
        val usual=index%2==0
        if(form!=lastForm)return usual
        if(firstBeat){
            firstBeat=false
            // Reverse the whole pair rather than inadvertently repeating the opener.
            val sideAttack=exposed!=Guard.NONE && demand!=Dodge.LEAN
            val start=when {
                form==3 && exposed!=Guard.NONE -> false
                form==7 && (demand==Dodge.DUCK || sideAttack) -> false
                form==8 && (demand!=Dodge.NONE || sideAttack) -> demand!=Dodge.LEAN
                else -> usual
            }
            invertOrder=start!=usual
        }
        return usual!=invertOrder
    }
}
