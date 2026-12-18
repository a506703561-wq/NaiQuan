package dev.naiquan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.key as itemKey
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable private fun ControlsUi.statGrid(stats:List<TrailStat>,v:TrailView,page:Int,sets:TrailSetOverview){
    label("套装加成    "+sets.activeSummary.ifEmpty{"收集同套 2 / 5 件激活，换装保留"},18,aqua,FontWeight.Bold)
    val list=stats.drop(page*8).take(8)
    val current=v.selected.coerceIn(list.indices)
    val stat=list[current]
    Column(Modifier.width(780.dp),horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(10.dp)){
        list.chunked(4).forEachIndexed { row,entries ->
            trailRow(10){
                entries.forEachIndexed{col,entry->
                    val index=row*4+col
                    val selected=index==current
                    val accent=if(selected)gold else aqua
                    tile("${entry.name} ${entry.value}，${entry.bonus}，查看来源",Modifier.size(187.dp,94.dp),true,
                        {v.selected=index}){
                        Column(Modifier.fillMaxSize().trailFace(accent),horizontalAlignment=Alignment.CenterHorizontally,
                            verticalArrangement=Arrangement.Center){
                            label(entry.name,18,if(selected)gold else sub,FontWeight.Bold)
                            label(entry.value,26,if(selected)gold else cloud,FontWeight.Black)
                            label(entry.bonus,17,if(entry.delta==0)sub else aqua,FontWeight.Bold)
                        }
                    }
                }
            }
        }
        Column(Modifier.fillMaxWidth().height(96.dp).trailFace(gold).padding(horizontal=12.dp),
            horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
            label("${stat.name}   基础 ${stat.base}${stat.unit}   全身 ${stat.bonus}   合计 ${stat.value}",20,gold,FontWeight.Bold)
            label(stat.source,17,aqua)
            label(stat.detail,18,cloud)
        }
    }
}

private data class ActiveEffect(val name:String,val description:String,val scope:String,val tone:Color=aqua)

private fun TrailRun.effects(readRings:Boolean,view:TrailSetOverview):List<ActiveEffect> = buildList{
    loadout?.let{kit->
        val duration=when(kit.glove){
            SoulGlove.GOLD -> "本章剩余 ${(2-bonusWins).coerceIn(0,2)} 次"
            SoulGlove.SEEK -> if(seekUsed)"本章已用" else "本章剩余 1 次"
            SoulGlove.LEGEND -> when {
                freeRefresh -> "可免费刷新"
                earnedRefresh -> "本章已用"
                else -> "本章剩余 1 次"
            }
            else -> "本局拳套"
        }
        add(ActiveEffect(kit.glove.label,kit.glove.tip,duration,dev.naiquan.gold))
        if(kit.perk!=SoulPerk.NONE)add(ActiveEffect(kit.perk.label,kit.perk.tip,"本局专长",dev.naiquan.gold))
        if(kit.fist+kit.body+kit.wealth>0)
            add(ActiveEffect("蛙魂天赋","攻击 +${kit.fist*2}%　生命上限 +${kit.body*2}　起始金币 +${kit.wealth}","出发时锁定"))
        if(trial!=TrailTrial.NONE)add(ActiveEffect(trial.label,trial.tip,"本章试炼",red))
        if(commission!=TrailCommission.NONE)add(ActiveEffect(commission.label,commission.tip,"委托",dev.naiquan.gold))
    }
    fun itemEffect(item:TrailItem){
        val desc=item.description(readRings)
        val scope=when(item){
            TrailItem.RECEIPT -> when{
                node?.kind!=TrailKind.SHOP -> "每店 1 次"
                receiptUsed -> "本店已用"
                else -> "本店剩余 1 次"
            }
            TrailItem.LAST_STAND -> if(hp*2<build.maxHp)"已触发" else "待触发"
            TrailItem.SAVER -> "当前 +${(gold/10).coerceAtMost(3)*5} 防御"
            TrailItem.PIGGY_BANK -> "当前 +${stats.startShield} 盾"
            TrailItem.EMPTY_PURSE -> "当前攻击 +${stats.purse}%"
            TrailItem.GILT_FANG -> "当前暴伤 +${stats.gilt}%"
            TrailItem.FEATHER,TrailItem.REFLUX,TrailItem.RIPPLE,TrailItem.RIPOSTE -> "触发后首拳"
            TrailItem.EMBER,TrailItem.SCALE,TrailItem.SURF,TrailItem.EAGLE,TrailItem.AMBER,
            TrailItem.INCH,TrailItem.BASTION,TrailItem.RAMPART -> "每场重置"
            else -> item.slot.label
        }
        val prefix=if(item.slot==TrailSlot.RELIC)"" else item.set.label+" · "
        add(ActiveEffect(prefix+item.title,desc,scope,item.rarity.tone))
    }
    for(p in view.schools){
        val set=p.school
        if(p.tier>=TrailSet.PAIR)add(ActiveEffect(set.label,set.pair,"两件套"))
        if(p.tier==TrailSet.FULL)add(ActiveEffect(set.label,set.fullEffect(readRings),"五件套",dev.naiquan.gold))
        active.filter{it.slot!=TrailSlot.RELIC && it.set==set}.forEach(::itemEffect)
    }
    active.filter{it.slot==TrailSlot.RELIC}.forEach(::itemEffect)
    for(link in build.links)add(ActiveEffect(link.label,link.effect,"套装联动",dev.naiquan.gold))
}

@Composable private fun effectList(effects:List<ActiveEffect>,page:Int){
    Column(Modifier.width(780.dp).height(334.dp).trailFace(aqua).padding(9.dp),
        verticalArrangement=Arrangement.spacedBy(4.dp)){
        effects.drop(page*5).take(5).forEachIndexed{i,effect->
            Row(Modifier.fillMaxWidth().height(59.dp).background(
                cloud.copy(alpha=if(i%2==0).055f else .018f),RoundedCornerShape(9.dp)),
                verticalAlignment=Alignment.CenterVertically){
                Box(Modifier.width(162.dp),contentAlignment=Alignment.Center){
                    label(effect.name,20,effect.tone,FontWeight.Bold)
                }
                Box(Modifier.weight(1f),contentAlignment=Alignment.Center){
                    label(effect.description,18,cloud)
                }
                Box(Modifier.width(154.dp),contentAlignment=Alignment.Center){
                    label(effect.scope,17,sub)
                }
            }
        }
    }
}

@Composable private fun setTier(count:Int,text:String,active:Boolean){
    Box(Modifier.size(380.dp,38.dp).background(if(active)aqua.copy(alpha=.12f)
        else cloud.copy(alpha=.025f),RoundedCornerShape(8.dp)),contentAlignment=Alignment.Center){
        label("$count 件  ·  $text    "+if(active)"已激活" else "未激活",
            18,if(active)aqua else sub,FontWeight.Bold)
    }
}

@Composable private fun ControlsUi.trailSets(t:TrailRun,v:TrailView,view:TrailSetOverview){
    val p=view.schools.getOrElse(v.selected){view.schools.first()}
    val school=p.school
    val link=view.links.first{it.includes(school)}
    val pieces=view.pieces(school,t.bag)
    trailRow(6){
        view.schools.forEachIndexed { index,choice ->
            val tone=when{
                choice==p->gold
                choice.tier>0->aqua
                else->sub
            }
            tile("${choice.school.label}套装 ${choice.count} 件，${choice.next}",Modifier.size(91.dp,61.dp),true,
                {v.selected=index}){
                Column(Modifier.fillMaxSize().background(if(choice==p)gold else tone.copy(alpha=.11f),
                    RoundedCornerShape(10.dp)),verticalArrangement=Arrangement.Center,
                    horizontalAlignment=Alignment.CenterHorizontally){
                    label(choice.school.label,19,if(choice==p)ink else cloud,FontWeight.Black)
                    label(choice.progress,17,if(choice==p)ink else tone,FontWeight.Bold)
                }
            }
        }
    }
    label("${school.label}   已收集 ${p.count}/${pieces.size}   ·   ${p.next}     换装、锻造均保留进度",18,cloud,FontWeight.Bold)
    trailRow{
        setTier(TrailSet.PAIR,school.pair,p.tier>=TrailSet.PAIR)
        setTier(TrailSet.FULL,school.fullEffect(b.readRings),p.tier==TrailSet.FULL)
    }
    // A school has up to ten different pieces. Keep both the missing and
    // collected names visible without making the player turn a page.
    for(row in pieces.chunked(5)){
        trailRow(7){
            for(piece in row){
                val tint=when(piece.state){
                    TrailPieceState.WORN -> gold
                    TrailPieceState.MISSING -> sub
                    else -> aqua
                }
                Column(Modifier.size(148.dp,60.dp).background(tint.copy(alpha=.09f),RoundedCornerShape(9.dp)),
                    horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                    label(piece.item.title,19,tint,FontWeight.Bold)
                    label("${piece.item.slot.shortName()} · ${piece.state.label}",17,if(piece.state==TrailPieceState.MISSING)sub else cloud)
                }
            }
        }
    }
    label("${link.label}     ${view.linkHint(link)}     ${link.effect}",
        18,if(view.missing(link)==0)gold else sub,FontWeight.Bold)
}

private fun TrailSlot.shortName() = if(this==TrailSlot.GLOVE)"配件" else label

@NonSkippableComposable
@Composable private fun ControlsUi.bagGear(t:TrailRun,v:TrailView,slot:TrailSlot?,group:TrailGroup?){
    val slots=TrailSlot.entries.filterNot{t.legacy && it==TrailSlot.RELIC}
    trailRow(8){
        key("按套装",slot==null,120){v.tab=-1;v.page=0;v.selected=0}
        slots.forEach { option ->
            val count=t.bag.count{it.slot==option}
            key("${option.shortName()} $count",slot==option,122){
                v.tab=option.ordinal
                v.page=0
                v.selected=0
            }
        }
    }
    val items=group?.items.orEmpty()
    val p=group?.progress
    val hint=when{
        t.reviewingGear -> "本次远征已结束，可查看结算时的装备"
        slot==null && p!=null -> "${p.school.label}  ·  已收集 ${p.count} 件    ${p.next}    换装保留套装加成"
        slot==null -> "独立藏品 · 不计入套装，换装后单件效果随穿戴变化"
        else -> {
            val limit=t.build.capacity(slot)
            val worn=t.active.count{it.slot==slot}
            val count=if(limit==Int.MAX_VALUE)"$worn" else "$worn / $limit"
            val note=if(slot==TrailSlot.RELIC)"独立藏品不计入套装" else "单件效果随穿戴变化，已收集套装始终生效"
            "${slot.label}生效 $count　·　$note"
        }
    }
    label(hint,18,if(p!=null)aqua else sub)
    if(items.isEmpty()){
        Column(Modifier.fillMaxWidth().height(238.dp),horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.Center){
            badge(slot?.icon ?: TrailSlot.GLOVE.icon,64)
            label("还没有${slot?.label ?: "装备"}，可在商店、补给或战斗中获得",20,sub)
        }
    }else trailRow{
        items.forEach{item->
            val itemSlot=item.slot
            val active=item in t.active
            val caption=when{
                t.reviewingGear -> if(active)"结算时装备" else "留在背包"
                !t.canEquip(item) -> if(active)"已生效" else "暂不能换装"
                active -> "查看卸下效果"
                else -> "试穿对比"
            }
            val tint=if(active)aqua else item.rarity.tone
            val category=if(itemSlot==TrailSlot.RELIC)"独立藏品" else {
                val p=TrailSetProgress(item.set,t.build.count(item.set))
                "${item.set.label} ${p.progress}"
            }
            val state=if(active)"生效中" else "未装备"
            val desc=item.description(b.readRings)
            itemKey(item){
                trailChoice("${item.title}，$category，$desc，$state，$caption",caption,254,238,tint,
                    !t.reviewingGear && t.canEquip(item),action={v.selected=item.ordinal+1}){
                    trailRow(5){
                        badge(itemSlot.icon,30)
                        label(item.title,22,tint,FontWeight.Black)
                    }
                    label("${item.rarity.label} · $category",18,sub)
                    label(desc,18,cloud,FontWeight.Bold)
                    label(state,17,if(active)aqua else sub)
                }
            }
        }
    }
}

private fun TrailBuild.setBonus(set:TrailSet,readRings:Boolean):String {
    val p=TrailSetProgress(set,count(set))
    val effect=when(p.tier){
        TrailSet.FULL -> "5件 · ${set.fullEffect(readRings)}"
        TrailSet.PAIR -> set.pair
        else -> "差${p.need}件 · ${set.pair}"
    }
    return "${set.label} ${p.progress} · $effect"
}

@Composable private fun gearSide(title:String,gear:TrailBuild,item:TrailItem?,readRings:Boolean,tone:Color){
    Column(Modifier.size(382.dp,176.dp).trailFace(tone).padding(9.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.SpaceEvenly){
        label(title,18,sub)
        label(item?.title?:"空位",24,tone,FontWeight.Black)
        if(item!=null){
            label(item.description(readRings),18,cloud,FontWeight.Bold)
            if(item.slot!=TrailSlot.RELIC)label(gear.setBonus(item.set,readRings),17,tone)
        }
    }
}

private fun gearChanges(t:TrailRun,after:TrailBuild):List<String> = buildList{
    val before=t.build
    fun delta(name:String,old:Int,new:Int,suffix:String=""){
        val diff=new-old
        if(diff!=0)add(name+(if(diff>0)"+" else "")+diff+suffix)
    }
    delta("生命上限",before.maxHp,after.maxHp)
    if(t.legacy)delta("开场盾",before.startShield,after.startShield)
    else{
        val a=t.stats
        val z=after.stats(t.gold)
        delta("攻击",a.attack,z.attack,"%")
        delta("暴击率",a.crit,z.crit,"%")
        delta("暴伤",a.critDamage,z.critDamage,"%")
        delta("防御",a.defense,z.defense)
        delta("穿透",a.pen,z.pen)
        delta("穿透",a.penPct,z.penPct,"%")
        delta("开场盾",a.totalShield,z.totalShield)
    }
    delta("胜后金",before.goldAfter,after.goldAfter)
    delta("胜后回血",before.healAfter,after.healAfter)
    delta("折扣",before.discount,after.discount)
}

@NonSkippableComposable
@Composable private fun ControlsUi.compareGear(t:TrailRun,item:TrailItem){
    val before=t.build
    val remove=item in t.active
    val after=if(remove)before.remove(item) else before.preview(item)
    val old=before.items.firstOrNull{it !in after.items}
    trailRow{
        gearSide("换装前",before,old,b.readRings,sub)
        gearSide("换装后",after,item.takeUnless{remove},b.readRings,aqua)
    }
    val changes=gearChanges(t,after)
    val caution=buildList{
        if(after.maxHp<t.hp)add("当前生命 ${t.hp} → ${after.maxHp}，换回不恢复")
    }
    Column(Modifier.width(772.dp).height(138.dp).trailFace(if(caution.isEmpty())gold else red).padding(6.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.SpaceEvenly){
        label(if(changes.isEmpty())"常驻数值不变" else changes.joinToString("    "),19,cloud,FontWeight.Bold)
        label("套装与联动保留，单件效果仅在穿戴时生效",18,aqua,FontWeight.Bold)
        if(caution.isNotEmpty())label(caution.joinToString("　"),18,red,FontWeight.Bold)
        else label(if(old!=null)"换下的${old.title}保留在背包" else "确认后生效，战前可自由调整",18,sub)
    }
}

// A comparison is local to the current slot. Only an explicit confirmation mutates the run.
@NonSkippableComposable
@Composable internal fun ControlsUi.trailBag(t:TrailRun,v:TrailView){
    t.resources("我的配装")
    val tab=v.bagPanel
    trailRow(10){
        listOf("属性总览","当前增益","装备藏品","套装图鉴").forEachIndexed{i,name->
            key(if(t.legacy && i==2)"装备祝福" else name,tab==i,185){
                if(v.bagPanel!=i){
                    v.bagPanel=i
                    v.tab=-1
                    v.selected=0
                    v.page=0
                }
            }
        }
    }
    val slot=TrailSlot.entries.getOrNull(v.tab)?.takeUnless{t.legacy && it==TrailSlot.RELIC}
    val sets=remember(t.build,t.expandedStock){TrailSetOverview(t.build,t.expandedStock)}
    val groups=if(tab==2)sets.gearPages(t.bag,slot) else emptyList()
    val effects=if(tab==1)t.effects(b.readRings,sets) else emptyList()
    val stats=if(tab==0)remember(t.build,t.hp,t.gold,t.bonusWins,b.readRings){
        t.overviewStats(b.readRings)
    } else emptyList()
    val pages=maxOf(1,groups.size,(effects.size+4)/5,(stats.size+7)/8)
    val page=v.page.coerceIn(0,pages-1)
    val group=groups.getOrNull(page)
    val comparing=group?.items?.firstOrNull{!t.reviewingGear && it.ordinal+1==v.selected}
    Column(Modifier.fillMaxWidth().height(350.dp),horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(8.dp,Alignment.CenterVertically)){
        when{
            tab==0 -> statGrid(stats,v,page,sets)
            tab==1 -> effectList(effects,page)
            comparing!=null -> compareGear(t,comparing)
            tab==2 -> bagGear(t,v,slot,group)
            else -> trailSets(t,v,sets)
        }
    }
    trailRow{
        if(comparing!=null){
            key("取消更换",false,168){v.selected=0}
            val removing=comparing in t.active
            key(if(removing)"确认卸下" else "确认装备",true,178,t.canEquip(comparing)){
                if(v.bagPanel==2 && v.selected==comparing.ordinal+1 &&
                    (comparing in t.active)==removing && t.canEquip(comparing)){
                    t.equip(comparing)
                }
                v.selected=0
            }
        }else if(pages>1){
            key("上一页",false,140,page>0){v.page=page-1; v.selected=0}
            val group=if(tab!=0)"" else if(page==0)"攻防  " else "补给与技巧  "
            label("$group${page+1} / $pages",20,gold)
            key("下一页",false,140,page+1<pages){v.page=page+1; v.selected=0}
        }
        key(if(t.reviewingGear)"返回结算" else "返回远征",comparing==null,186){
            v.pane=""
            g.menuVoice.trailPanel=""
        }
    }
}
