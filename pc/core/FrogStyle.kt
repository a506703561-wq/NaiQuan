package dev.naiquan

/**
 * A school changes how ordinary attacks fit together, not how a glove scores.
 * Opponent still owns learned moves and the shared hug lottery. Every response
 * window is committed before the tell. The only reward is extra break pressure.
 */
internal class FrogStyle(private val f:Fight, private val disabled:Boolean=false) {
    internal data class Card(val title:String, val tactic:String, val extra:Int)

    companion object {
        private const val AWAKENED=13
        private val cards=arrayOf(
            Card("试探换手","格挡后左右直拳各一下",14),
            Card("连环跳","侧闪成功后补一拳",14),
            Card("蓄簧","弹出前用重拳打断",18),
            Card("折返扑","左右侧腹各打一拳",16),
            Card("错拍佯攻","完美格挡后打反击金圈",18),
            Card("交叉推掌","打断亮起的侧腹",12),
            Card("日蚀重压","先打一记轻拳，再接重拳",14),
            Card("高低翼扫","胸口与肚皮交替打",14),
            Card("三连拍","连续打中三记直拳",18),
            Card("回流","退时追击，或侧闪后接摆拳",18),
            Card("三拍连星","挡全三拍后马上补一拳",24),
            Card("收臂","挡住或躲开合抱后打上勾或重拳",18),
            Card("读招","连用两种不同拳法",12)
        )
        private val ringCards=cards.copyOf().apply{
            this[0]=this[0].copy(tactic="闪避后左右直拳各一下")
            this[2]=this[2].copy(tactic="红圈打断，重拳额外破韧")
            this[4]=this[4].copy(tactic="完美闪避后打反击金圈")
            this[10]=this[10].copy(title="双星碰撞",tactic="一拳打中红圈，打断冲击")
            this[11]=this[11].copy(tactic="按 S 下闪躲过合抱，再打上勾或重拳")
        }
        fun card(form:Int,awakened:Boolean=false,readRings:Boolean=false):Card {
            if(awakened)return cards.last()
            val list=if(readRings)ringCards else cards
            return list[if(form in 1..12)form-1 else 0]
        }
    }

    private val form get()=if(f.level==22)AWAKENED else f.foe
    val card:Card get()=Companion.card(f.foe,f.level==22,f.readRings)
    private val live get()=!disabled && !f.training && f.chaos==null && f.level>0 &&
        f.drill.isEmpty() && f.phase==Phase.FIGHT && !f.resolved && !f.rescue &&
        !f.overtime && !f.domain && f.breach<=0f
    // Keep the two finale scripts and the long anger strings on their original
    // clocks. Their empty moments can still be exploited by a skilled player.
    private val arrange get()=live && f.level<21 && f.mood==Mood.NORMAL

    private var line:List<Threat> = emptyList()
    private var group=0
    private var ordinary=false
    var beat=0;private set
    var length=0;private set
    var awardId=0;private set

    /**
     * Build the whole phrase at once. A perfect parry can discard the tail.
     * Never append our own actions to a borrowed combo or synthesize fake QTEs.
     */
    fun plan(ai:Opponent,sequence:Int,beats:Int):List<Threat>{
        group=sequence
        val arrangeNow=arrange
        val size=if(!arrangeNow)beats else maxOf(beats,when(form){
            1 -> if(sequence%3==1)2 else 1                       // jab, then one-two
            2 -> if(sequence%2==0)2 else 1                       // bounce, breathe
            3 -> if(sequence%3==2)2 else 1                       // bank a second coil
            4 -> if(sequence%3==2)3 else 2                       // never leave on a straight line
            5 -> if(sequence%2==0)1 else 2                       // false ending
            6,10 -> 2
            7,8 -> 2
            9 -> 3
            else -> 1
        })
        val moves=ArrayList<Threat>(size)
        var anchor=Guard.NONE
        var index=0
        repeat(size){i->
            val original=ai.attack(f.foe)
            val move=when{
                !arrangeNow -> original
                original.guard!=Guard.LEFT && original.guard!=Guard.RIGHT || original.violetBeat>0 -> {
                    // A scheduled hug or a central charge splits the phrase.
                    anchor=Guard.NONE
                    original
                }
                anchor==Guard.NONE -> {
                    anchor=original.guard
                    index=i
                    original
                }
                else -> continuation(original,anchor,i-index)
            }
            moves.add(move)
        }
        line=moves
        return moves
    }

    private fun continuation(t:Threat,anchor:Guard,offset:Int):Threat {
        val opposite=if(anchor==Guard.LEFT)Guard.RIGHT else Guard.LEFT
        val next=if(offset%2==1)opposite else anchor
        fun flank(dir:Guard)=if(dir==Guard.LEFT)Part.RIGHT else Part.LEFT
        return when(form){
            2 -> t.copy(label="原侧回跳",guard=anchor,open=Part.BELLY)
            3 -> t.copy(label="反向弹射",guard=next,open=flank(next),cost=10)
            4 -> t.copy(label="折返飞扑",guard=next,open=flank(next))
            5 -> t.copy(label="迟拍横扫",guard=next,open=flank(next))
            6 -> t.copy(label="赫 · 交叉推掌",guard=next,open=flank(next))
            9 -> if(offset==1)t.copy(label="原侧轻拍",guard=anchor,open=Part.BELLY,cost=5)
                else t.copy(label="换侧收拍",guard=opposite,open=Part.CHEST)
            10 -> if(offset==1)t.copy(label="苍 · 回流牵引",guard=anchor,open=flank(anchor))
                else t.copy(label="苍 · 逆向牵引",guard=opposite,open=flank(opposite))
            else -> t
        }
    }

    // An object reference, not the label, identifies a published beat. A
    // cancelled queue cannot leak its cursor into a rebound or a new school.
    fun announce(t:Threat):Float {
        val index=line.indexOfFirst{it===t}
        ordinary=index>=0 && !t.randomHug && !t.rope && !t.rage && !t.ultimate
        beat=when{
            t.violetBeat>0 -> t.violetBeat
            t.windmillBeat>=0 -> t.windmillBeat+1
            ordinary -> index+1
            else -> 1
        }
        length=when{
            t.violetBeat>0 -> 3
            t.windmillBeat>=0 -> 4
            ordinary -> line.size
            else -> 1
        }
        if(t.violetBeat<=1)violetBlocks=0
        armedUntil=-1f
        clean=0
        if(!arrange || !ordinary || group==0 && index==0)return 0f
        return when(form){
            2 -> if(index>0).17f else 0f
            3 -> if(index==0).37f else 0f
            4 -> if(index==2).21f else 0f
            5 -> if(index>0).41f else .08f
            6 -> if(index==0).19f else 0f
            7 -> if(t.guard==Guard.FRONT).32f else 0f
            8 -> if(t.dodge==Dodge.LEAN).23f else 0f
            9 -> if(index==2).30f else 0f
            10 -> if(index==1).27f else 0f
            12 -> if(f.level!=17 && group%3==2).33f else 0f
            else -> 0f
        }
    }

    fun rest(original:Float,continuing:Boolean):Float{
        if(!arrange || !ordinary || original<=0f)return original
        if(continuing){
            // An ordinary successful slip has no perfect-counter freeze. Give
            // the promised return a real opening before the next ring appears.
            if(primed)return maxOf(original,if(form==1)1.18f else .80f)
            // Subsequent cues retain at least the level's complete wind-up.
            return when(form){
                2 -> .08f
                3 -> .11f
                4 -> .075f
                5 -> .34f
                6 -> .085f
                7 -> .24f
                8 -> .19f
                9 -> if(beat==1).07f else .26f
                10 -> if(beat==1).29f else .10f
                else -> original
            }
        }
        // An evasive fighter needs its full approach in order to expose the
        // dash prompt. Leave time to exploit a heavier commitment, too.
        return when(form){
            2 -> if(length>1)maxOf(original,3.42f) else original
            3 -> if(length==1)original+.36f else original
            4 -> original+.24f
            7 -> original+.48f
            8 -> original+.28f
            9 -> original+.52f
            10 -> if(length>=3)maxOf(original,3.5f) else original
            else -> original
        }
    }

    private var violetBlocks=0
    private var armedUntil=-1f
    private var clean=0
    private var lastHand=false
    private var lastPart=Part.CHEST
    private var lastMotion=Punch.JAB
    private var lastHeavy=false
    private var cleanUntil=-1f
    private var lastWhiff=0
    private var lastForm=0
    private var awardedUntil=-1f
    private var awardedTitle=""

    fun defended(t:Threat,block:Boolean,dodged:Boolean,perfect:Boolean){
        clean=0
        armedUntil=-1f
        if(!live || !block && !dodged){
            violetBlocks=0
            return
        }
        if(t.violetBeat>0){
            violetBlocks=if(block && violetBlocks==t.violetBeat-1)t.violetBeat else 0
        }
        val defense=if(f.readRings)dodged else block
        val ready=when(form){
            1 -> defense
            2 -> dodged && t.dodge==Dodge.LEAN
            5 -> defense && perfect
            10 -> dodged && t.dodge==Dodge.LEAN
            11 -> !f.readRings && violetBlocks==3
            12 -> t.hug
            else -> false
        }
        if(ready){
            armedUntil=f.phaseTime+if(form==1)2.4f else 1.85f
            lastWhiff=f.whiffId
            lastForm=form
        }
    }

    private val sameExchange get()=lastForm==form && lastWhiff==f.whiffId
    private val primed get()=sameExchange && f.phaseTime<=armedUntil
    private val linked get()=sameExchange && clean>0 && f.phaseTime<=cleanUntil
    private fun high(part:Part)=part==Part.HEAD || part==Part.CHEST

    /** Only measured, clean contacts count. Never alter hit strength, grade,
     * charge ownership, armour durability or the base score of the punch. */
    fun bonus(s:Strike,blocked:Boolean,dynamic:Boolean,heavy:Boolean,
              interrupt:Boolean=dynamic && f.qte>0f):Int {
        val part=s.part
        if(!live || blocked || part==null || f.taunting || f.transforming ||
            (part==f.armorPart && !f.armorExposed) || f.breakGate!=Gate.NONE){
            clean=0
            armedUntil=-1f
            return 0
        }
        val motion=s.motionType
        if(!sameExchange)armedUntil=-1f
        val kind=if(motion.isStraight)Punch.CROSS else motion
        val recent=linked
        val straight=kind==Punch.CROSS
        val action=when(form){
            1 -> primed && recent && straight && lastMotion==Punch.CROSS && s.left!=lastHand
            2 -> primed
            3 -> interrupt && dynamic && heavy
            4 -> recent && part.isFlank && lastPart.isFlank && part!=lastPart
            5 -> primed && f.counter>0f && dynamic
            6 -> interrupt && dynamic && part.isFlank
            7 -> recent && !lastHeavy && heavy
            8 -> recent && high(part)!=high(lastPart)
            9 -> recent && clean>=2 && straight
            10 -> s.dash || primed && kind==Punch.HOOK
            11 -> if(f.readRings)interrupt && dynamic && f.readRing==ReadRing.HIT else primed
            12 -> primed && (kind==Punch.UPPER || heavy)
            AWAKENED -> recent && kind!=lastMotion
            else -> false
        }
        if(action){
            clean=0
            armedUntil=-1f
            awardId++
            awardedUntil=f.phaseTime+.94f
            awardedTitle=card.title
            return card.extra
        }
        clean=when {
            form==9 && !straight -> 0
            form==9 && recent -> clean+1
            else -> 1
        }
        lastForm=form
        lastWhiff=f.whiffId
        lastHand=s.left
        lastPart=part
        lastMotion=kind
        lastHeavy=heavy
        cleanUntil=f.phaseTime+ComboTiming.ARC
        return 0
    }

    val hint:String get(){
        if(!live || f.follow!=Follow.NONE || f.stun>0f || f.stiff>0f || f.bracedReturn)return ""
        if(f.qte>0f)return if(ordinary && length>1 && f.readRing!=ReadRing.HIT && f.violetBeat==0)
            "${card.title} · 第 $beat/$length 拍" else ""
        if(f.phaseTime<=awardedUntil)return "破解$awardedTitle · 额外破韧"
        if(f.flight>0f || f.transforming || f.taunting)return ""
        val next=when(form){
            1 -> if(primed && linked && lastMotion==Punch.CROSS)
                if(lastHand)"接右直拳" else "接左直拳"
                else if(primed)"左右各一直拳" else null
            2 -> if(primed)"闪开了 · 马上补拳" else null
            4 -> if(linked && lastPart.isFlank)
                if(lastPart==Part.LEFT)"换打右侧腹" else "换打左侧腹" else null
            5 -> if(primed && f.counter>0f)"打反击金圈" else null
            7 -> if(linked && !lastHeavy)"接重拳" else null
            8 -> if(linked)if(high(lastPart))"换打肚皮" else "换打胸口" else null
            9 -> if(linked)"直拳 $clean/3 · 继续" else null
            10 -> if(primed)"闪开了 · 接摆拳" else null
            11 -> if(primed)"三拍全挡 · 马上补拳" else null
            12 -> if(primed)"接上勾或重拳" else null
            AWAKENED -> if(linked)"换一种拳法" else null
            else -> null
        }
        return if(next==null)card.tactic else "$next · 额外破韧"
    }
}
