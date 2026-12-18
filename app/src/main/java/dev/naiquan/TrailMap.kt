package dev.naiquan

import kotlin.random.Random

internal enum class TrailKind(val label:String) {
    FIGHT("对战"), ELITE("精英"), EVENT("奇遇"), SHOP("商店"),
    REST("休整"), CACHE("补给"), BOSS("首领"), FORGE("铁匠铺")
}

internal data class TrailNode(
    val depth:Int, val lane:Int, val kind:TrailKind, val level:Int, val roll:Int,
    val boss:TrailBoss?=null, val outpost:Boolean=false
) {
    val isFight get()=kind==TrailKind.FIGHT || kind==TrailKind.ELITE || kind==TrailKind.BOSS
}

/** The whole board is determined before the first choice. Looking ahead,
 * leaving the app or changing equipment never rerolls a room. */
internal class TrailMap(val seed:Int,val cycle:Int,val rank:Int=-1,val expandedStock:Boolean=true) {
    companion object {
        const val CHAPTER_SIZE=5
        const val DEPTHS=3*CHAPTER_SIZE
    }

    init { require(rank in -1..15) }
    private val key=(seed.toLong() shl 32) or (cycle.toLong() and 0xffffffffL)
    val finalBoss=TrailBoss.entries.random(Random(key xor 0x424f5353L))
    // Use an independent stream. Comparing ranks 14 and 15 on a fixed seed
    // should change the pressure, not the shop, route, opponent or gate.
    private val trials=TrailTrial.entries.filterNot { it==TrailTrial.NONE }
        .shuffled(Random(key xor 0x545249414cL))
    private val rows=generate()
    // Each pair of outer lanes has a shared middle exit. Cache these
    // slices as the same map can be read from several live VR panels.
    private val left=rows.map{it.take(2)}
    private val right=rows.map{it.takeLast(2)}
    // A map can be read every frame by several panels. Roll and format each
    // encounter once, including the alternate state of a disarmed gate.
    private val enemies=rows.flatten().filter{it.isFight}.associateWith{TrailAffixes.forNode(rank,it)}
    private val disarmedGates=if(rank<8)emptyMap() else
        rows.filter { it.size==1 }.associate { it.single() to TrailAffixes.forNode(rank,it.single(),cleared=true) }

    fun bossAt(depth:Int):TrailBoss?=finalBoss.takeIf{depth in (DEPTHS-CHAPTER_SIZE) until DEPTHS}
    fun row(depth:Int):List<TrailNode> = rows.getOrNull(depth) ?: emptyList()
    fun gate(depth:Int):TrailNode {
        val chapter=depth.coerceIn(0,DEPTHS-1)/CHAPTER_SIZE
        return rows[(chapter+1)*CHAPTER_SIZE-1].single()
    }

    /** A saved path includes only resolved rooms. Selecting an outpost, losing
     * there or opening the preview is never enough to strip the gate shield. */
    fun outpostCleared(depth:Int,history:List<Int>):Boolean {
        if(rank<8 || depth !in rows.indices)return false
        val post=depth/CHAPTER_SIZE*CHAPTER_SIZE+2
        if(depth<=post)return false
        val lane=history.getOrNull(post) ?: return false
        return rows[post].any { it.lane==lane && it.outpost }
    }
    fun trial(depth:Int,history:List<Int>):TrailTrial =
        if(rank==15 && depth in rows.indices && !outpostCleared(depth,history))
            trials[depth/CHAPTER_SIZE] else TrailTrial.NONE

    fun affixes(node:TrailNode,history:List<Int>):TrailAffixes {
        val cleared=node.depth%CHAPTER_SIZE==CHAPTER_SIZE-1 && outpostCleared(node.depth,history)
        val rules=if(cleared)disarmedGates else enemies
        return rules[node] ?: TrailAffixes.forNode(rank,node,cleared)
    }

    /** The chart and launch ticket consult the same deterministic modifiers. */
    fun preview(node:TrailNode,history:List<Int>):String {
        val rule=trial(node.depth,history)
        return when(node.kind){
            TrailKind.ELITE,TrailKind.BOSS,TrailKind.FIGHT -> {
                val prefix=when {
                    node.outpost -> if(rank==15)"破关盾并解试炼" else "破关盾"
                    rank>=8 && node.depth%CHAPTER_SIZE==CHAPTER_SIZE-1 -> when {
                        outpostCleared(node.depth,history) -> "关盾已破"
                        history.size>=node.depth-1 -> "据点未破"
                        else -> "打据点破盾"
                    }
                    else -> ""
                }
                listOf(prefix,affixes(node,history).label).filter{it.isNotEmpty()}.joinToString(" · ")
            }
            TrailKind.FORGE -> "装备改造 · 选择强化方向"
            TrailKind.CACHE -> if(rule==TrailTrial.LOCK)rule.tip else "补给任选一件 · 放弃得5金"
            TrailKind.REST -> if(rule==TrailTrial.FAMINE)rule.tip else "回复35生命 · 或用生命换祝福"
            TrailKind.SHOP -> when(rule){
                TrailTrial.TARIFF,TrailTrial.LOCK -> rule.tip
                else -> if(rank<0)"购入装备" else "购入装备 · 可挑战蛙大师"
            }
            TrailKind.EVENT -> TrailEvents.onMap(this,node,rank).title
        }
    }

    fun choices(depth:Int,previousLane:Int):List<TrailNode> = when {
        depth !in rows.indices || previousLane !in -1..2 -> emptyList()
        depth%CHAPTER_SIZE==0 || previousLane==-1 || previousLane==1 -> rows[depth]
        previousLane==0 -> left[depth]
        else -> right[depth]
    }

    private fun generate():List<List<TrailNode>> {
        val layout=Random(key)
        val opponents=Random(key xor 0x464f4553L)
        val rolls=Random(key xor 0x4c4f4f54L)
        val catalogue=if(rank<0)TrailEvents.all else TrailEvents.modern
        val events=catalogue.indices.shuffled(Random(key xor 0x45564e54L))
        var nextEvent=0
        fun roll(kind:TrailKind):Int {
            if(kind!=TrailKind.EVENT)return rolls.nextInt(Int.MAX_VALUE)
            // The event picker uses roll modulo the catalogue size. Keep
            // the other bits random for the event's own items and outcomes.
            val card=events[nextEvent++ % events.size]
            return rolls.nextInt(Int.MAX_VALUE/events.size)*events.size+card
        }
        val result=ArrayList<List<TrailNode>>(DEPTHS)
        for(chapter in 0 until DEPTHS/CHAPTER_SIZE){
            val boss=bossAt(chapter*CHAPTER_SIZE)
            // Reserve the chapter's final opponent before drawing the forks.
            // Floors 5 and 10 use the standard tier-one and tier-two elites.
            val gate=boss?.level ?: Campaign.levels.filter{
                it.elite && it.tier==chapter+1 && it.id!=finalBoss.level
            }.random(opponents).id
            val usedForms=mutableSetOf(Campaign[gate].form)
            val previous=result.lastOrNull()?.single()?.let{Campaign[it.level].form}
            val plan=if(rank<0)chapterLayout(layout) else expeditionLayout(layout,trials[chapter])
            for((step,kinds) in plan.withIndex()){
                val depth=chapter*CHAPTER_SIZE+step
                result.add(kinds.mapIndexed{lane,kind->
                    val level=when(kind){
                        TrailKind.FIGHT,TrailKind.ELITE -> {
                            val bout=drawOpponent(opponents,kind==TrailKind.ELITE,chapter,usedForms,
                                if(step==0)previous else null)
                            usedForms.add(bout.form)
                            bout.id
                        }
                        else -> 0
                    }
                    TrailNode(depth,lane,kind,level,roll(kind),
                        outpost=rank>=8 && step==2 && kind==TrailKind.ELITE)
                })
            }
            val kind=if(boss==null)TrailKind.ELITE else TrailKind.BOSS
            result.add(listOf(TrailNode(result.size,1,kind,gate,roll(kind),boss)))
        }
        return result
    }

    /** Every chapter has a safe way through an ordinary battle and a risky
     * alternative via an elite outpost. The forge follows the outpost lane.
     * Its opposite lane gets the service that the riskier path gives up.
     * The middle camp node makes clearing the trial useful immediately. */
    private fun expeditionLayout(rng:Random,trial:TrailTrial):List<List<TrailKind>> {
        val entrance=listOf(TrailKind.FIGHT,TrailKind.EVENT,TrailKind.CACHE).shuffled(rng)
        val battle=listOf(TrailKind.FIGHT,TrailKind.FIGHT,TrailKind.ELITE).shuffled(rng)
        val challenge=if(rank>=8 || rng.nextBoolean())TrailKind.ELITE else TrailKind.FIGHT
        val side=if(rng.nextBoolean())TrailKind.EVENT else TrailKind.CACHE
        val service=when(trial){
            TrailTrial.FAMINE -> TrailKind.REST
            TrailTrial.TARIFF -> TrailKind.SHOP
            else -> TrailKind.CACHE
        }
        val crossing=listOf(challenge,side,
            if(service==TrailKind.SHOP)TrailKind.REST else TrailKind.SHOP)
        val camp=listOf(TrailKind.FORGE,service,
            if(service==TrailKind.CACHE)TrailKind.REST else if(rng.nextBoolean())TrailKind.EVENT else TrailKind.CACHE)
        val mirrored=rng.nextBoolean()
        return listOf(entrance,battle,if(mirrored)crossing.reversed() else crossing,
            if(mirrored)camp.reversed() else camp)
    }

    /** The middle two floors trade places. Every path crosses a battle
     * with at least one non-elite option, then gets a chance to prepare
     * before the chapter gate. Riskier routes can take up to four fights before it. */
    private fun chapterLayout(rng:Random):List<List<TrailKind>> {
        val entrance=listOf(TrailKind.FIGHT,TrailKind.EVENT,TrailKind.CACHE)
        val battle=listOf(TrailKind.FIGHT,TrailKind.FIGHT,TrailKind.ELITE)
        val fork=listOf(TrailKind.EVENT,if(rng.nextBoolean())TrailKind.ELITE else TrailKind.FIGHT,
            if(rng.nextBoolean())TrailKind.SHOP else TrailKind.CACHE)
        val camp=listOf(TrailKind.REST,TrailKind.SHOP,when(rng.nextInt(3)){
            0 -> TrailKind.ELITE
            1 -> TrailKind.EVENT
            else -> TrailKind.CACHE
        })
        val middle=if(rng.nextBoolean())listOf(battle,fork) else listOf(fork,battle)
        return listOf(entrance,middle[0],middle[1],camp).map{it.shuffled(rng)}
    }

    private fun drawOpponent(rng:Random,elite:Boolean,chapter:Int,used:Set<Int>,previous:Int?):Bout {
        // Use fitted armour and the matching stage's actual combat profile.
        // Leave 19/20 for the new bosses and 21/22 for story scripts.
        val pool=Campaign.levels.filter{
            it.id in 1..18 && it.elite==elite && it.form !in used && it.form!=previous
        }
        val band=when(chapter){
            0 -> if(elite)5..11 else 1..8
            1 -> if(elite)7..16 else 3..12
            else -> if(elite)11..18 else 6..13
        }
        return pool.filter{it.id in band}.ifEmpty{pool}.random(rng)
    }
}
