package dev.naiquan

import kotlin.math.roundToInt
import kotlin.random.Random

internal enum class TrailTrial(val label:String,val tip:String) {
    NONE("无试炼",""),
    FAMINE("粮荒","免费休整只回15生命"),
    TARIFF("重税","本章每件商品加收4金"),
    LOCK("封仓","本章禁止付费刷新")
}

/** Frozen at fight entry. None of these rules changes the gesture thresholds,
 * defensive input cadence or uninterruptible boss sequence. */
internal data class TrailAffixes(
    val hpScale:Float=1f,
    val damageScale:Float=1f,
    val shield:Float=0f,
    val defense:Int=0,
    val weakArmor:Boolean=false,
    val riposte:Boolean=false,
    val frenzy:Boolean=false,
    val drain:Boolean=false,
    val pierce:Int=0
) {
    val label:String=buildList {
        if(defense>0)add("防$defense")
        if(shield>0f)add("盾${shield.toInt()}")
        if(weakArmor)add("薄甲")
        if(riposte)add("还击")
        if(frenzy)add("狂热")
        if(drain)add("重压")
        if(pierce>0)add("穿甲")
    }.joinToString(" ")

    val tip:String=buildList {
        if(weakArmor)add("打中弱点无视防御")
        if(riposte)add("破盾后提防还击")
        if(frenzy)add("敌半血后伤害+25%")
        if(drain)add("普通格挡多耗35%耐力")
        if(pierce>0)add("敌无视$pierce%防御")
    }.joinToString(" · ")

    companion object {
        private val plain=TrailAffixes()
        // At rank 0, 1.25 times the exposure and 1.20 times the damage gives
        // about 1.50 times the pressure at equal player DPS. Add percentage
        // points to the curve so the upper tiers keep their existing slopes.
        private fun hpBonus(rank:Int)=
            25+(3f*rank+1.5f*(rank-7).coerceAtLeast(0)+2.5f*(rank-11).coerceAtLeast(0)).roundToInt()
        private fun damageBonus(rank:Int)=
            20+(4.5f*rank+1.5f*(rank-7).coerceAtLeast(0)+2.6f*(rank-11).coerceAtLeast(0)).roundToInt()
        fun rankTip(rank:Int):String {
            val rule=when(rank){
                0 -> "选路配装迎战首领"
                1 -> "打中弱点穿透薄甲"
                2 -> "精英带盾"
                3 -> "精英与首领带盾"
                in 4..7 -> "精英追加一项特性"
                in 8..11 -> "破据点解除关底护盾"
                in 12..14 -> "双特性精英与据点"
                15 -> "每章追加试炼"
                else -> return ""
            }
            return "敌血+${hpBonus(rank)}% 伤害+${damageBonus(rank)}% · $rule"
        }

        fun forNode(rank:Int,node:TrailNode,cleared:Boolean=false,master:Boolean=false):TrailAffixes {
            if(rank<0 || !master && !node.isFight)return plain
            require(rank<=15)
            val chapter=node.depth/TrailMap.CHAPTER_SIZE
            val boss=node.kind==TrailKind.BOSS
            val elite=master || boss || node.kind==TrailKind.ELITE
            val gate=!master && node.depth%TrailMap.CHAPTER_SIZE==TrailMap.CHAPTER_SIZE-1
            val warded=rank>=8 && gate
            val shield=when {
                !elite || rank<2 || boss && rank<3 -> 0
                warded && cleared -> 0
                warded -> 45 + rank*3 + chapter*18
                node.outpost -> 22 + rank + chapter*5
                else -> 9 + rank + chapter*4
            }
            // Deal one or two distinct traits without replacement. If taking
            // the outpost also prevents a shield riposte, never substitute a
            // surprise trait for the one the player disabled.
            var traits=0
            if(elite && rank>=4){
                val rng=Random(node.roll xor 0x54495053)
                val first=rng.nextInt(4)
                traits=1 shl first
                if(rank>=12)traits=traits or (1 shl ((first+1+rng.nextInt(3))%4))
            }
            return TrailAffixes(
                hpScale=1f+hpBonus(rank)/100f,
                damageScale=1f+damageBonus(rank)/100f,
                shield=shield.toFloat(),
                defense=4+rank*2+chapter*2+when{boss -> 14; elite -> 8; else -> 0},
                weakArmor=if(elite)rank in 1..3 else rank>=1 && node.roll%3==0,
                riposte=traits and 1!=0 && shield>0,
                frenzy=traits and 2!=0,
                drain=traits and 4!=0,
                pierce=if(traits and 8!=0)20+rank else 0
            )
        }
    }
}
