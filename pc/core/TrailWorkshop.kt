package dev.naiquan

/** Only the first battle following the card decides the commission. */
internal enum class TrailCommission(val label:String,val tip:String) {
    NONE("无委托",""),
    PENDING("试锤委托","下场两次完美闪避后各反击一次，本章改造免费"),
    EARNED("免费改造","走铁匠铺路线，本章可免费改造一件装备"),
    MISSED("委托未完成","闪避反击未达两次，仍可付费改造");

    fun afterWin(counters:Int):TrailCommission = when {
        this!=PENDING -> this
        counters>=2 -> EARNED
        else -> MISSED
    }
}

internal data class ForgeOffer(val source:TrailItem,val target:TrailItem,val cost:Int)

/** The smith replaces a worn piece, never a permanent glove or a passive.
 * Results are reproduced from the rack, gear and room seed, not saved rolls. */
internal object TrailWorkshop {
    private val slots=listOf(TrailSlot.GLOVE,TrailSlot.ARMOR,TrailSlot.CHARM)
    private val catalogue=TrailItem.entries.groupBy { it.slot }
    private val original=TrailItem.ranked180.groupBy { it.slot }

    fun offers(run:TrailRun):List<ForgeOffer> {
        val node=run.node ?: return emptyList()
        if(run.stage!=TrailStage.NODE || node.kind!=TrailKind.FORGE)return emptyList()
        return plan(run.build,run.bag,node.roll,run.commission,run.expandedStock)
    }

    internal fun plan(
        build:TrailBuild,bag:Collection<TrailItem>,roll:Int,commission:TrailCommission,
        expandedStock:Boolean=true
    ):List<ForgeOffer> = slots.mapNotNull { slot->
        val source=build.items.firstOrNull { it.slot==slot } ?: return@mapNotNull null
        val pool=(if(expandedStock)catalogue else original).getValue(slot)
        // A stable offset breaks ties. Previewing other slots cannot alter this one.
        val start=Math.floorMod(roll xor source.name.hashCode(),pool.size)
        var best:TrailItem?=null
        var score=-1
        for(i in pool.indices){
            val candidate=pool[(start+i)%pool.size]
            if(candidate==source || candidate in bag || candidate in build.collected)continue
            // Prefer a single rarity step; at the top, aim for a new school.
            val rank=when(candidate.rarity.ordinal-source.rarity.ordinal){
                1 -> 4
                0 -> 3
                2 -> 2
                else -> 1
            }
            val synergy=when {
                candidate.set==source.set -> 2
                build.count(candidate.set)==1 || build.count(candidate.set)==TrailSet.FULL-1 -> 1
                else -> 0
            }
            val priority=rank*3+synergy
            if(priority>score) {
                score=priority
                best=candidate
            }
        }
        val target=best ?: return@mapNotNull null
        val cost=if(commission==TrailCommission.EARNED)0 else 5+2*target.rarity.ordinal
        ForgeOffer(source,target,cost)
    }
}
