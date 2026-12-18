package dev.naiquan

import kotlin.math.roundToInt

/** The delta includes the frozen talents and perk, equipped gear, active set
 * thresholds and current purse. Only the individual effects require wearing. */
internal data class TrailStat(
    val name:String, val total:Int, val base:Int, val unit:String,
    val source:String, val detail:String
) {
    val delta get()=total-base
    val value get()="$total$unit"
    val bonus get()=when {
        delta>0 -> "+$delta$unit"
        delta<0 -> "−${-delta}$unit"
        else -> "+0$unit"
    }
}

internal fun TrailRun.overviewStats(readRings:Boolean):List<TrailStat> = buildList {
    val gear=build
    if(!legacy){
        val s=stats
        val base=TrailBuild(emptySet(),RogueLoadout()).stats(0)
        add(TrailStat("攻击倍率",100+s.attack,100,"%",s.attackSource,
            "常驻拳伤倍率。重拳、反击和连击等触发效果见「当前增益」"))
        add(TrailStat("暴击率",RogueCombat.chance(s.crit,false),base.crit,"%",s.critSource,
            "常规命中只判定一次暴击，特定技能的必暴效果另计"))
        add(TrailStat("弱点暴击",RogueCombat.chance(s.crit,true),RogueCombat.chance(base.crit,true),"%",
            "面板 ${s.crit}%  ·  命中弱点提升 50 个百分点","弱点和金圈同时命中只判定一次，概率上限 95%"))
        add(TrailStat("暴击伤害",s.critDamage,base.critDamage,"%",s.critDamageSource,
            "暴击按此倍率结算，未暴击的弱点伤害单独计算"))
        add(TrailStat("防御力",s.defense,0,"",s.defenseSource,
            "无穿甲时仅凭防御可减伤约 ${(100f*(1f-RogueCombat.remainingDamage(s.defense,0,0))).roundToInt()}%"))
        add(TrailStat("开场护盾",s.totalShield,0,"",s.shieldSource,
            "每场重新生成，上限 50。失去护盾后才会扣生命"))
        add(TrailStat("固定穿透",s.pen,0,"",s.penSource,
            "先按比例穿透，再扣除固定防御。敌方防御最低为 0"))
        add(TrailStat("比例穿透",s.penPct,0,"%",s.penPctSource,
            "无视部分防御，护盾和护甲仍需单独击破"))
    }
    val power=TrailPower(gear,readRings)
    val talent=(loadout?.body ?: 0)*2
    add(TrailStat("生命上限",gear.maxHp,100,"","体魄 +$talent  ·  配装 +${gear.maxHp-100-talent}  ·  现有 $hp",
        "卸下装备降低上限时会截去超出的生命，再穿上也不会回满"))
    if(legacy)add(TrailStat("开场护盾",gear.startShield,0,"","装备、套装与祝福","先消耗护盾，再扣除生命"))
    add(TrailStat("胜后回血",winHeal,6,"","装备、套装与祝福","普通对战和精英战胜利后恢复，不超过生命上限"))
    fun coins(kind:TrailKind)=winGold(TrailNode(depth,0,kind,1,0))
    val normal=coins(TrailKind.FIGHT)
    val elite=coins(TrailKind.ELITE)
    add(TrailStat("对战奖励",normal,7,"金","普通对战 $normal 金  ·  精英战 $elite 金",
        if(loadout?.glove==SoulGlove.GOLD)"招财拳套本章还可触发 ${(2-bonusWins).coerceIn(0,2)} 次"
        else "计入现有装备、套装及专长。首领战与抢店单独结算"))
    val shop=if(loadout?.perk==SoulPerk.SHOP)1 else 0
    add(TrailStat("每件优惠",gear.discount+shop,0,"金","配装 ${gear.discount} 金  ·  讲价专长 $shop 金",
        "商品最低 1 金，试炼加价和抢店免费以店内标价为准"))
    add(TrailStat("额外削甲",power.pierce,0,"层","削甲装备与破壁五件套","打中护甲时额外削减的层数，与防御穿透分开计算"))
    add(TrailStat("预警提前",(power.lead*1000f).roundToInt(),0,"毫秒","装备、祝福与追风套装","对手出招时可提前看见提示"))
    if(!readRings)add(TrailStat("格挡耗耐",(power.staminaCost*100).roundToInt(),100,"%",
        "格挡时的耐力消耗倍率","低于 100% 更省耐力，敌方重压另算"))
    if(!legacy){
        val s=stats
        val heavy=RogueCombat.fixedPenetration(s,loadout?.perk,true)
        add(TrailStat("重拳穿透",heavy,0,"",
            "固定穿透 ${s.pen}  ·  穿心钉 ${s.heavyPen}  ·  穿透专长 ${heavy-s.pen-s.heavyPen}",
            "含常驻固定穿透，重拳打在护甲上也生效。削甲层数另算"))
    }
}

/** All panels derive their order from the same persistent collection, not
 * acquisition order. Gear can change slots without losing a school bonus. */
internal data class TrailSetProgress(val school:TrailSet,val count:Int){
    val tier get()=TrailSet.tier(count)
    val need get()=when(tier){0 -> TrailSet.PAIR-count; TrailSet.PAIR -> TrailSet.FULL-count; else -> 0}
    val next get()=when(tier){
        TrailSet.FULL -> "两档已激活"
        TrailSet.PAIR -> "差${need}件解锁5件"
        else -> "差${need}件解锁2件"
    }
    val progress get()=if(tier==TrailSet.FULL)"$count 件" else "$count/${if(tier==0)TrailSet.PAIR else TrailSet.FULL}"
}

internal enum class TrailPieceState(val label:String){
    WORN("穿戴中"), STORED("背包"), RECORDED("已收集"), MISSING("未获得")
}

internal data class TrailPiece(val item:TrailItem,val state:TrailPieceState)
internal data class TrailGroup(val progress:TrailSetProgress?, val items:List<TrailItem>) {
    val name get()=progress?.school?.label ?: "藏品"
}

internal class TrailSetOverview(private val gear:TrailBuild, expandedStock:Boolean=true){
    // Previous save versions use the original six schools. Relics have
    // matching art but never count towards a collection or a link.
    private val pool = (if(expandedStock)TrailItem.entries else TrailItem.classic)
        .filterNot { it.slot==TrailSlot.RELIC }.groupBy{it.set}
    val schools=TrailSet.entries.filter { it in pool }.map { TrailSetProgress(it,gear.count(it)) }
        .sortedByDescending { it.count }
    val links=TrailLink.entries.filter{it.first in pool && it.second in pool}
        .sortedWith(compareByDescending<TrailLink>{it.active(gear)}
            .thenByDescending { maxOf(gear.count(it.first),gear.count(it.second))>=TrailSet.PAIR }
            .thenBy { missing(it) }
            .thenByDescending { gear.count(it.first)+gear.count(it.second) })
    fun progress(set:TrailSet)=schools.first{ it.school==set }
    fun missing(link:TrailLink)=maxOf(0,TrailSet.PAIR-gear.count(link.first))+maxOf(0,TrailSet.PAIR-gear.count(link.second))
    fun linkHint(link:TrailLink)=listOf(link.first,link.second).mapNotNull { set ->
        val n=gear.count(set)
        if(n<TrailSet.PAIR)"${set.label}差${TrailSet.PAIR-n}件" else null
    }.joinToString(" · ").ifEmpty{"已联动"}

    fun pieces(school:TrailSet,bag:Collection<TrailItem>)=pool.getValue(school).map{item->
        TrailPiece(item,when(item){
            in gear.items->TrailPieceState.WORN
            in bag->TrailPieceState.STORED
            in gear.collected->TrailPieceState.RECORDED
            else->TrailPieceState.MISSING
        })
    }.sortedBy{it.state.ordinal}

    /** Order only the display copy. The order in the actual bag determines
     * which blessing will be replaced, so it must never be sorted in place. */
    fun groups(items:Collection<TrailItem>):List<TrailGroup> = buildList{
        val parts=items.groupBy{if(it.slot==TrailSlot.RELIC)null else it.set}
        for(p in schools){
            val members=parts[p.school] ?: continue
            add(TrailGroup(p,members.sortedBy{it.slot.ordinal}))
        }
        parts[null]?.let{add(TrailGroup(null,it))}
    }

    fun gearPages(bag:List<TrailItem>,slot:TrailSlot?):List<TrailGroup>{
        val groups=groups(bag)
        if(slot!=null)return groups.flatMap{it.items}.filter{it.slot==slot}
            .chunked(3).map{TrailGroup(null,it)}
        return groups.flatMap{group->group.items.chunked(3).map{group.copy(items=it)}}
    }

    val activeSummary get()=schools.filter{it.tier>0}.joinToString("   "){
        "${it.school.label} ${it.tier}件"
    }
}
