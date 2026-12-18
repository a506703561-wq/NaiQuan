package dev.naiquan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

// The same key bed is used by near touch, pinch rays and controllers.
// Only the uncommitted selection and open bag page live in Compose.
internal class TrailView(initialRank:Int) {
    var rank by mutableIntStateOf(initialRank)
    var bagPanel by mutableIntStateOf(0)
    var selected by mutableIntStateOf(0)
    var pane by mutableStateOf("")
    var lane by mutableIntStateOf(1)
    var tab by mutableIntStateOf(0)
    var page by mutableIntStateOf(0)
}

internal val TrailSlot.icon get()=when(this){
    TrailSlot.GLOVE -> 4
    TrailSlot.ARMOR -> 14
    TrailSlot.CHARM -> 6
    TrailSlot.BOON -> 15
    TrailSlot.RELIC -> 10
}

internal val TrailRarity.tone get()=when(this){
    TrailRarity.LEGENDARY -> gold
    TrailRarity.RARE -> aqua
    TrailRarity.COMMON -> cloud
}

@Composable internal fun trailRow(gap:Int=12,body:@Composable RowScope.()->Unit){
    Row(horizontalArrangement=Arrangement.spacedBy(gap.dp),
        verticalAlignment=Alignment.CenterVertically,content=body)
}

internal fun Modifier.trailFace(accent:Color):Modifier=background(
    Brush.verticalGradient(listOf(accent.copy(alpha=.15f),ink.copy(alpha=.78f))),
    RoundedCornerShape(14.dp)
).drawBehind{
    val y=2.dp.toPx()
    val start=13.dp.toPx()
    val end=size.width-start
    drawLine(accent.copy(alpha=.36f),Offset(start,y),Offset(end,y),y)
    drawLine(accent,Offset(start,y),Offset(start+size.width*.24f,y),y*2f)
}

// One hit box per item. The entire card can be pressed, including its caption.
@Composable internal fun ControlsUi.trailChoice(
    semantics:String, caption:String, width:Int, height:Int, accent:Color, enabled:Boolean=true,
    action:()->Unit, content:@Composable ColumnScope.()->Unit
){
    tile(semantics,Modifier.size(width.dp,height.dp),enabled,action,strip=55f/height){
        Column(Modifier.fillMaxSize().trailFace(accent).padding(6.dp),
            horizontalAlignment=Alignment.CenterHorizontally){
            Column(Modifier.fillMaxWidth().weight(1f).padding(horizontal=3.dp),
                verticalArrangement=Arrangement.SpaceEvenly,horizontalAlignment=Alignment.CenterHorizontally,
                content=content)
            Box(Modifier.fillMaxWidth().height(55.dp),contentAlignment=Alignment.Center){
                strap(if(enabled)0 else 3,Modifier.matchParentSize())
                label(caption,if(width<210)18 else 21,if(enabled)ink else sub,FontWeight.Black)
            }
        }
    }
}

private val TrailRun.rankLabel get()=if(legacy)difficulty.label else "难度 $rank"

@NonSkippableComposable
@Composable internal fun TrailRun.resources(name:String){
    Row(Modifier.fillMaxWidth().height(53.dp),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.SpaceBetween){
        trailRow(7){
            badge(3,39)
            label(name,27,cloud,FontWeight.Black)
            label("$rankLabel · ${(depth+1).coerceAtMost(15)}/15层",18,sub)
        }
        trailRow(7){
            badge(13,30)
            Column(Modifier.width(116.dp),horizontalAlignment=Alignment.CenterHorizontally){
                label("$hp / ${build.maxHp}",20,if(hp*3<=build.maxHp)red else cloud,FontWeight.Bold)
                meter(hp.toFloat()/build.maxHp,if(hp*3<=build.maxHp)red else aqua,10)
            }
            badge(14,30)
            val shield=if(legacy) build.startShield else stats.totalShield
            label("${shield.coerceAtMost(50)}盾",19,aqua,FontWeight.Bold)
            badge(6,31)
            label("${this@resources.gold}金",20,dev.naiquan.gold,FontWeight.Bold)
        }
    }
}

@Composable private fun ControlsUi.quickTrail(){
    key("经典连战",false,164,icon=1){
        g.streak=0
        g.choose(Mode.ENDLESS,(1..4).random())
    }
}

/** Rematches and the selection handler share the same roster check. */
@Composable internal fun ControlsUi.freeBossRoster(training:Boolean){
    val mode=if(training)Mode.TRAIN else Mode.FREE
    trailRow{
        for(boss in TrailBoss.entries){
            val open=g.canChooseBoss(boss)
            val accent=when{
                !open -> sub
                boss==TrailBoss.RIFT -> red
                boss==TrailBoss.ECHO -> aqua
                else -> gold
            }
            val caption=when{
                !open -> "远征中击败后解锁"
                training -> "准备陪练"
                else -> "查看首领"
            }
            trailChoice("${boss.label}，$caption",caption,250,272,accent,open,
                action={g.chooseBoss(mode,boss)}){
                rivalPortrait(Campaign[boss.level].form,boss,112)
                label(boss.label,26,if(open)cloud else sub,FontWeight.Black)
                label(if(training)boss.sparringTip.substringBefore('，') else boss.surgeTitle,
                    20,accent,FontWeight.Bold)
            }
        }
    }
    val hint=when{
        TrailBoss.entries.all(g::canChooseBoss) -> "三位首领都已解锁，可直接选择对手。"
        !b.awoken -> "完成觉醒结局后进入无尽远征，击败首领即可解锁。"
        else -> "任意难度的远征都能解锁首领。击败哪位，就能选择哪位。"
    }
    label(hint,20,cloud)
    label(if(training)"陪练不限时，双方不扣血，不触发低血量绝招。" else
        "各自满血开场，无远征装备，不改变远征进度或关卡星级。",20,aqua)
}

private fun rankAccent(rank:Int)=when(rank){
    in 0..3 -> aqua
    in 4..7 -> lerp(aqua,sub,.62f)
    in 8..11 -> gold
    in 12..14 -> lerp(gold,red,.45f)
    else -> red
}

@Composable private fun ControlsUi.trailStart(t:TrailRun,v:TrailView){
    val book=t.soul
    val chosen=v.rank.coerceIn(0,15)
    val open=chosen<=book.maxRank
    val next=(book.highest+1).coerceAtMost(15)
    val tone=rankAccent(chosen)
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.SpaceBetween){
        title("无尽远征","3 章 · 15 层",3)
        trailRow(8){
            label("${book.souls} 蛙魂",20,gold,FontWeight.Black)
            key("天赋与拳套",false,175){g.openSoul(SoulTab.TREE)}
        }
    }
    Row(Modifier.fillMaxWidth().padding(horizontal=6.dp),horizontalArrangement=Arrangement.SpaceBetween){
        label("选择难度",22,cloud,FontWeight.Black)
        label(if(book.highest<0)"从 0 级起步 · 通关后可挑战 1 或 2 级"
            else "最高通关 ${book.highest} 级    可挑战 0～${book.maxRank} 级",19,sub)
    }
    // All ranks can be inspected. Only an unlocked rank can enter the kit screen.
    repeat(2){row->
        trailRow(8){
            repeat(8){col->
                val rank=row*8+col
                val accessible=rank<=book.maxRank
                val complete=TrailBoss.entries.any{book.cleared(rank,it)}
                val selected=rank==chosen
                val accent=rankAccent(rank)
                val color=when{selected->ink;!accessible->sub;else->accent}
                val tag=when{
                    complete->"★ 通关"
                    !accessible->"未解锁"
                    rank==next->"推荐"
                    else->"可挑战"
                }
                tile("难度 $rank 级，$tag",Modifier.size(92.dp,76.dp),true,{v.rank=rank}){
                    Column(Modifier.fillMaxSize().then(if(selected)Modifier.background(accent,RoundedCornerShape(14.dp))
                        else Modifier.trailFace(if(accessible)accent else sub.copy(alpha=.42f))),
                        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.Center){
                        label(rank.toString(),29,color,FontWeight.Black)
                        label(tag,16,color,FontWeight.Bold)
                    }
                }
            }
        }
    }
    Column(Modifier.fillMaxWidth().trailFace(tone).padding(horizontal=10.dp,vertical=10.dp),
        verticalArrangement=Arrangement.spacedBy(5.dp),horizontalAlignment=Alignment.CenterHorizontally){
        trailRow(13){
            label("难度 $chosen",24,tone,FontWeight.Black)
            label(TrailAffixes.rankTip(chosen),19,cloud,FontWeight.Bold)
        }
        trailRow(18){
            label("通关 +${12+chosen*2} 蛙魂",20,gold,FontWeight.Bold)
            TrailBoss.entries.forEach{boss->
                val done=book.cleared(chosen,boss)
                label((if(done)"★ " else "☆ ")+boss.label,18,if(done)gold else sub)
            }
        }
    }
    label(when{
        t.message.isNotBlank()->t.message
        !open&&book.highest<0->"先通关 0 级，此后可跨段跳过一级"
        !open->"至少通关 ${chosen-2} 级后可选 · 跳过的难度可回头补"
        chosen==15->"每章追加试炼 · 击破据点可解除本章限制"
        else->"拳套 · ${book.glove.label}      专长 · ${book.perk.label}      最佳 ${t.bestWins} 胜"
    },19,if(open)sub else gold)
    trailRow(14){
        home()
        quickTrail()
        key(if(open)"选择行装  →  $chosen 级" else "尚未解锁",true,271,open){
            if(chosen<=book.maxRank)v.pane="kit"
        }
    }
}

@Composable private fun ControlsUi.trailKits(t:TrailRun,v:TrailView){
    title("选择行装","难度 ${v.rank} · 通关 +${12+v.rank*2} 蛙魂",3)
    label("${t.soul.glove.label}拳套    ${t.soul.glove.tip}",19,gold,FontWeight.Bold)
    label("配件和护甲可在局内更换 · 永久拳套与专长本局固定",18,sub)
    trailRow{
        TrailKits.kits.forEachIndexed{i,items->
            val style=items.first().set
            val tone=when(i){0->gold;1->red;else->aqua}
            val name=TrailKits.labels[i]
            trailChoice("带上$name，${TrailKits.tips[i]}","选$name",254,272,tone,
                action={g.trailAction{begin(i,v.rank)}}){
                label(name,25,tone,FontWeight.Black)
                label(TrailKits.tips[i],18,cloud)
                items.forEach{item->
                    trailRow(5){badge(item.slot.icon,28);label(item.title,20,cloud,FontWeight.Bold)}
                    label(item.description(b.readRings),17,sub)
                }
                label("两件套 · ${style.pair}",19,tone,FontWeight.Bold)
            }
        }
    }
    trailRow{
        key("重选难度",false,185){v.pane=""}
        label("${t.soul.perk.label} · ${t.soul.souls} 蛙魂",19,sub)
        key("更换拳套",false,176){g.openSoul()}
    }
}

private fun TrailRun.nodeInfo(n:TrailNode):Pair<String,String>{
    val title=when(n.kind){
        TrailKind.FIGHT,TrailKind.ELITE ->
            "${if(n.outpost)"据点" else n.kind.label} · ${Campaign[n.level].name}   胜利 +${winGold(n)} 金"
        TrailKind.EVENT -> "奇遇 · ${TrailEvents.onMap(map,n,rank).title}"
        TrailKind.REST -> "休整 · 拳馆驿站"
        TrailKind.CACHE -> "补给 · 行装箱"
        TrailKind.SHOP -> if(legacy)"商店 · 路边摊" else "商店 · 蛙大师"
        TrailKind.FORGE -> "铁匠铺 · 改造一件装备"
        TrailKind.BOSS -> "首领 · ${n.boss?.label}"
    }
    val tip=when{
        n.kind==TrailKind.EVENT -> previewEvent(n).options.joinToString(" / "){option->
            option.parcel?.let{"${it.school.label} ${it.from}→${it.count} · ${it.price}"} ?: option.name
        }
        n.kind==TrailKind.REST -> "免费恢复 $restHeal 生命，或消耗 12 生命换祝福"
        n.kind==TrailKind.CACHE -> "免费选一件，也可放弃换取 5 金"
        legacy && n.kind==TrailKind.SHOP -> "按需购买装备与祝福"
        n.kind==TrailKind.FORGE && commission==TrailCommission.EARNED -> "委托已完成 · 本次改造免费"
        else -> map.preview(n,history).ifBlank{n.boss?.tip ?: "查看守关对手，开战前可调整配装"}
    }
    return title to tip
}

@Composable private fun ControlsUi.trailMap(t:TrailRun,v:TrailView){
    val choices=t.choices
    val node=choices.firstOrNull{it.lane==v.lane} ?: choices.first()
    val gate=t.map.gate(t.depth)
    val boss=gate.boss
    val gateName=boss?.label ?: Campaign[gate.level].name
    t.resources("第${t.depth/5+1}章")
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,
        verticalAlignment=Alignment.CenterVertically){
        trailRow(6){badge(10,27);label("守关 · $gateName",20,gold,FontWeight.Black)}
        val trait=t.affixes(gate).label
        if(trait.isNotBlank())label(trait,18,red,FontWeight.Bold)
        if(boss==null)label("终点 · ${t.map.finalBoss.label}",18,sub)
    }
    if(t.trial!=TrailTrial.NONE)
        label("试炼 · ${t.trial.label}   ${t.trial.tip}",18,red,FontWeight.Bold)
    if(t.commission==TrailCommission.PENDING||t.commission==TrailCommission.EARNED)
        label("委托 · ${t.commission.tip}",18,aqua,FontWeight.Bold)
    trailChart(t,node.lane){v.lane=it}
    val (name,tip)=t.nodeInfo(node)
    Row(Modifier.fillMaxWidth().heightIn(min=72.dp),verticalAlignment=Alignment.CenterVertically){
        Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally){
            label(name,22,gold,FontWeight.Black)
            label(tip,19,cloud)
            if(node!=gate){
                val next=t.map.choices(t.depth+1,node.lane)
                val lost=t.map.row(t.depth+1).filterNot{it in next}
                fun TrailNode.stop()=if(outpost)"据点" else kind.label
                val accessible=next.map{it.stop()}.distinct()
                val excluded=lost.map{it.stop()}.filterNot{it in accessible}
                val route="下一站 · "+accessible.joinToString(" / ")
                label(if(excluded.isEmpty())route else "$route    错过 · ${excluded.joinToString(" / ")}",
                    17,if(excluded.isEmpty())sub else aqua)
            }
        }
        key("前往${if(node.outpost)"据点" else node.kind.label}",true,184){
            if(t.depth==node.depth && t.stage==TrailStage.MAP){
                v.lane=1
                g.trailAction{select(node.lane)}
            }
        }
    }
    label(t.message.ifBlank{"选择亮起的节点查看路线，再确认前往"},18,aqua,FontWeight.Bold)
}

@Composable private fun ControlsUi.sceneHint(names:List<String>){
    val name=names.getOrNull(g.arena.trailScene.heldIndex)
    val target=if(g.trail.node?.kind==TrailKind.FORGE)"砧台" else "发光托盘"
    val text=if(name!=null)"$name    移到${target}松开确认，移回原位松开放回"
        else "看向实物查看详情 · 捏住或扣扳机拿起，放到${target}松开"
    label(text,18,if(name==null)sub else aqua,FontWeight.Bold)
}

@Composable private fun ControlsUi.trailForge(t:TrailRun){
    val offers=t.forgeOffers
    t.resources("铁匠铺")
    title("锻造台",if(t.commission==TrailCommission.EARNED)"委托兑现 · 免费一次" else "选一件改造后出发",14)
    label("原件交给铁匠，新件自动穿上 · 可在「我的配装」调整待改装备",18,sub)
    if(offers.isEmpty()){
        Box(Modifier.fillMaxWidth().height(176.dp),contentAlignment=Alignment.Center){
            label("没有可改造的装备，可直接离开",21,sub)
        }
    }else trailRow{
        offers.forEachIndexed{i,offer->
            val item=offer.target
            val cost=offer.cost
            val can=t.gold>=cost
            val change=remember(t.build,item,t.hp,t.gold,cost,b.readRings){
                TrailChoice(t.build,item,t.hp,b.readRings,t.gold,(t.gold-cost).coerceAtLeast(0))
            }
            val caption=when{
                !can -> "还差 ${cost-t.gold} 金"
                cost==0 -> "免费改造"
                else -> "改造 $cost 金"
            }
            trailChoice("${offer.source.title}改造成${item.title}，$caption，${change.summary}",
                caption,254,301,item.rarity.tone,can,action={
                    if(t.forgeOffers.getOrNull(i)==offer)g.trailAction{forge(i)}
                }){
                label("${offer.source.title}  →",18,sub)
                trailRow(5){badge(item.slot.icon,31);label(item.title,23,item.rarity.tone,FontWeight.Black)}
                label(item.description(b.readRings),18,cloud,FontWeight.Bold)
                label(change.shift+"    "+change.benefit,17,aqua)
                if(change.stats.isNotBlank())label(change.stats,17,if(change.clipped)red else gold)
            }
        }
    }
    if(offers.isNotEmpty())sceneHint(offers.map{it.target.title})
}

@Composable private fun ControlsUi.fittingChoice(t:TrailRun,event:TrailEvent,i:Int,fit:SetParcel){
    val option=event.options[i]
    val valid=option.available(t.hp,t.gold)
    val title=when{
        valid -> "${fit.price} · 换上${fit.items.size}件"
        t.hp+option.health<=0 -> "生命不足"
        else -> "金币不足"
    }
    val benefit=fit.benefit(b.readRings)
    val warn=fit.warning(t.hp+option.health)
    val details=fit.items.map{"${it.title}  ${it.description(b.readRings)}"}
    val spoken=(listOf(fit.title,fit.price)+details+listOf(benefit,fit.swap,warn)).joinToString("，")
    val room=t.node
    trailChoice(spoken,title,378,232,if(i==0)gold else aqua,valid,
        {if(t.node===room && t.event==event)g.trailAction{decide(i)}}){
        label(fit.title,24,if(i==0)gold else aqua,FontWeight.Black)
        details.forEach{label(it,16,cloud)}
        label(benefit,17,gold,FontWeight.Bold)
        label(fit.swap,17,sub)
        if(warn.isNotBlank())label(warn,16,red)
        if(!valid)label("需要 ${fit.price}",16,red)
    }
}

@Composable private fun ControlsUi.trailEvent(t:TrailRun){
    val event=requireNotNull(t.event)
    t.resources("奇遇")
    title(event.title,icon=5)
    label(event.story,22,cloud)
    trailRow{
        event.options.forEachIndexed{i,option->
            if(option.parcel!=null){
                fittingChoice(t,event,i,option.parcel)
                return@forEachIndexed
            }
            val valid=option.available(t.hp,t.gold)
            val item=remember(t.node,option){if(option.hasGift)t.giftPreview(option.gift) else null}
            val detail=option.preview(item)
            val change=remember(item,t.build,t.hp,t.gold,b.readRings,option){
                item?.let{TrailChoice(t.build,it,(t.hp+option.health).coerceIn(1,t.build.maxHp),b.readRings,t.gold,(t.gold+option.coins).coerceAtLeast(0))}
            }
            val desc=item?.description(b.readRings).orEmpty()
            val title=when{
                valid&&option.commission->"接下委托"
                valid->"选择这项"
                t.hp+option.health<=0 -> "生命不足"
                else -> "金币不足"
            }
            trailChoice("${option.name}，$detail，$desc，${change?.summary.orEmpty()}",title,378,232,if(i==0)gold else aqua,
                valid,{if(t.event==event)g.trailAction{decide(i)}}){
                label(option.name,25,cloud,FontWeight.Black)
                label(detail,18,if(valid)aqua else red)
                if(item!=null && change!=null){
                    label(desc,17,cloud)
                    label("${change.shift}   ·   ${change.swap}",17,sub)
                    val hint=when {
                        change.clipped -> "换后生命降至 ${change.hpAfter}"
                        else -> change.benefit
                    }
                    label(hint,17,if(change.clipped)red else gold)
                }
            }
        }
    }
    sceneHint(event.options.map{it.parcel?.let{p->"${p.title} · ${p.price}"} ?: it.name})
}

@Composable private fun ControlsUi.trailRest(t:TrailRun){
    t.resources("休整")
    title("拳馆驿站","选一项后继续赶路",13)
    val heal=t.restHeal
    val gap=t.build.maxHp-t.hp
    trailRow{
        trailChoice("免费休息恢复${heal}点生命",if(gap==0)"继续前行" else "免费休息",254,202,aqua,action={g.trailAction{decide(0)}}){
            badge(13,53)
            label("短暂休息",24,aqua,FontWeight.Bold)
            label(if(gap==0)"生命已满" else "恢复 ${minOf(heal,gap)} 生命",19,cloud)
        }
        trailChoice("付8金回满生命",when{gap==0->"生命已满";t.gold<8->"金币不足";else->"支付 8 金"},
            254,202,gold,gap>0 && t.gold>=8,{g.trailAction{decide(1)}}){
            badge(6,53)
            label("全套护理",24,gold,FontWeight.Bold)
            label("回满至 ${t.build.maxHp} 生命",19,cloud)
        }
        val trade=t.hp>12
        val gift=remember(t.node,t.bag.size){t.giftPreview(TrailSlot.BOON)}
        val benefit=gift?.let{"${it.set.label} · ${it.title}"} ?: "祝福已集齐"
        val desc=gift?.description(b.readRings) ?: "折合8金"
        val after=t.build.restTradeHp(t.hp,gift)
        val cost=when{!trade->"生命不足"; after<t.hp-12->"换后生命降至 $after"; else->"付出 12 生命"}
        trailChoice("付12生命换$benefit，$desc，$cost",cost,
            254,202,red,trade,{g.trailAction{decide(2)}}){
            badge(15,37)
            label(benefit,21,gold,FontWeight.Bold)
            label(desc,18,cloud)
        }
    }
    sceneHint(listOf("短暂休息","全套护理","换取祝福"))
}

// Give the 3D shopkeeper the floor. Do not expose a navigation or purchase
// target while the automatic transition to combat is in progress.
@Composable private fun merchantWarning(t:TrailRun){
    val reason=when(t.provocation){
        MasterCause.ESCAPE->"货还没付钱"
        MasterCause.THROW->"别砸我的店"
        else->"第三拳"
    }
    trailRow(10){
        badge(14,36)
        label("蛙大师发怒",30,red,FontWeight.Black)
        label("·    $reason",20,sub,FontWeight.Bold)
    }
    Box(Modifier.fillMaxWidth().trailFace(red).padding(18.dp),contentAlignment=Alignment.Center){
        label("「${t.message}」",27,cloud,FontWeight.Black)
    }
    label("限时击倒蛙大师，全店免费。超时或战败，本局远征结束。",21,gold,FontWeight.Bold)
}

@Composable private fun ControlsUi.trailFight(t:TrailRun){
    val match=requireNotNull(t.match)
    val boss=match.boss
    val n=match.node
    val opponent=Campaign[n.level]
    val style=FrogStyle.card(opponent.form,readRings=b.readRings)
    t.resources(when{
        match.master->"抢店挑战"
        boss!=null->"最终首领"
        n.outpost->"精英据点"
        n.depth%5==4->"守关精英"
        else->n.kind.label
    })
    Row(Modifier.fillMaxWidth().trailFace(if(boss!=null)red else gold).padding(14.dp),
        verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.Center){
        rivalPortrait(opponent.form,boss,144)
        Column(Modifier.width(572.dp),horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.spacedBy(8.dp)){
            title(match.title,"生命 ${match.maxEnemyHp.toInt()}")
            val traits=buildList{
                if(boss==null)add(style.title)
                if(opponent.armor>0)add("${opponent.base.label} ${opponent.armor} 层甲")
                if(match.foeShield>0f)add("开场 ${match.foeShield.toInt()} 盾")
                if(!t.legacy)add("防御 ${match.affixes.defense}")
            }
            if(traits.isNotEmpty())label(traits.joinToString(" · "),20,red,FontWeight.Bold)
            label(if(match.master)"限时击倒蛙大师才能获胜，比分领先也不算" else boss?.tip ?: style.tactic,21,cloud,FontWeight.Bold)
            if(match.affixes.tip.isNotEmpty())label(match.affixes.tip,18,gold,FontWeight.Bold)
            when{
                match.master->label("胜利免费领取货架商品 · 超时或战败直接结束远征",18,red,FontWeight.Bold)
                boss==null->label("胜利 +${t.winGold(n)}金 · 恢复 ${t.winHeal} 生命",19,aqua)
                !t.legacy->label("胜利通关 · +${12+t.rank*2} 蛙魂",19,aqua)
            }
        }
    }
    trailLoadout(t)
    label(when{
        match.master->"已进入抢店挑战 · 保留当前生命和配装"
        t.commission==TrailCommission.PENDING->t.commission.tip
        n.outpost && t.trial!=TrailTrial.NONE->"攻下据点可解除守关护盾和当前试炼"
        n.outpost->"攻下据点可解除守关护盾"
        else->"可先在「我的配装」换装，开战后锁定本场配置"
    },19,sub)
}

@Composable private fun trailLoadout(t:TrailRun){
    trailRow(10){
        TrailSlot.entries.filterNot{t.legacy && it==TrailSlot.RELIC}.forEach{slot->
            val active=if(slot==TrailSlot.BOON || slot==TrailSlot.RELIC)"${slot.label} ${t.active.count{it.slot==slot}}"
                else t.armed(slot)?.title ?: "无${slot.label}"
            trailRow(5){badge(slot.icon,29);label(active,18,cloud,FontWeight.Bold)}
        }
    }
    val text=remember(t.build,t.expandedStock){TrailSetOverview(t.build,t.expandedStock).activeSummary}
    label(if(text.isEmpty())"本局收集同套 2 / 5 件激活加成，换装保留" else "套装加成    $text",
        18,if(text.isEmpty())sub else aqua,FontWeight.Bold)
    if(t.build.links.isNotEmpty()){
        val details=t.build.links.size<3
        label("已联动   "+t.build.links.joinToString("   ·   "){
            if(details)"${it.label}  ${it.effect}" else it.label
        },17,gold,FontWeight.Bold)
    }
}

@Composable private fun ControlsUi.trailAbandon(t:TrailRun,v:TrailView){
    badge(3,75)
    title("放弃这次远征？")
    label("已到第 ${t.depth+1} 层，赢下 ${t.wins} 场。",22,gold,FontWeight.Bold)
    label("重开会清除本次路线、装备和金币，保留通关记录。",20,sub)
    trailRow{
        key("继续远征",true,193){v.pane="";g.menuVoice.trailPanel=""}
        key("确认放弃",false,192,skin=2){
            v.pane=""
            g.menuVoice.trailPanel=""
            g.trailAction{abandon()}
        }
    }
}

@Composable private fun ControlsUi.trailSummary(t:TrailRun){
    val won=t.stage==TrailStage.CLEAR
    badge(if(won)0 else 3,78)
    title(if(won)"远征通关" else "远征结束",t.rankLabel)
    label(if(won)"完成 15 层 · 击败${t.map.finalBoss.label}" else t.message.ifBlank{"止步第 ${t.depth+1} 层"},
        24,if(won)gold else red,FontWeight.Bold)
    if(won && t.unlocked(t.map.finalBoss))
        label("${t.map.finalBoss.label}已开放自由对战和自由陪练",21,aqua,FontWeight.Bold)
    label("战胜 ${t.wins} 场     得分 ${t.score}     最佳 ${t.bestWins} 胜",22,cloud,FontWeight.Bold)
    trailLoadout(t)
    if(won&&!t.legacy)label("获得 ${t.soulReward} 蛙魂    现有 ${t.soul.souls}    已开放 0～${t.soul.maxRank} 级",21,gold,FontWeight.Black)
    val total=TrailBoss.entries.count{if(t.legacy)t.cleared(t.difficulty,it) else t.soul.cleared(t.rank,it)}
    label("${t.rankLabel}已击败 $total / 3 位首领 · 新远征会重新抽取路线、首领和装备",19,sub)
    trailRow{
        home()
        quickTrail()
        key("重新启程",true,199){g.trailAction{abandon()}}
    }
}

/** The models are the only product choices. This single row is deliberately
 * independent of stock count; buying or refreshing cannot move the exit. */
@Composable private fun ControlsUi.counterNavigation(t:TrailRun,v:TrailView){
    val store=t.stage==TrailStage.NODE && t.node?.kind==TrailKind.SHOP
    val room=t.node
    val held=g.arena.trailScene.heldIndex>=0
    fun idle()=g.page==Page.TRAIL && t.node===room && t.atCounter && v.pane.isEmpty() &&
        v===g.trailWindows.current(g.revision,t.soul.highest) && !g.loading && g.error.isEmpty() &&
        g.arena.trailScene.heldIndex<0 && !g.masterAngry
    val refreshCaption=when{
        t.offers.isEmpty() -> "已取完"
        t.robbed -> "全店免费"
        t.refreshed -> "已换过"
        t.refreshCost==0 -> "免费换货"
        t.trial==TrailTrial.LOCK -> "试炼封仓"
        else -> "换一批 ${t.refreshCost}金"
    }
    trailRow(8){
        Column(Modifier.width(115.dp),horizontalAlignment=Alignment.CenterHorizontally){
            label("${t.gold} 金",22,gold,FontWeight.Black)
            label("${t.hp}/${t.build.maxHp} 血",17,aqua)
        }
        key("保存退出",false,126,!held){if(idle())g.home()}
        key("配装",false,98,!held){if(idle())openTrailBag(v,0)}
        key("重开",false,86,!held){
            if(idle()){
                v.pane="abandon"
                g.menuVoice.trailPanel=v.pane
            }
        }
        key(refreshCaption,false,164,!held && t.canRefresh){
            if(idle() && t.canRefresh)g.trailAction{refresh()}
        }
        key(if(store)"离开商店" else "跳过 +5金",true,151,!held){
            if(idle())g.trailAction{leave()}
        }
    }
    if(store && !t.robbed && t.warnings>0)
        label(if(t.warnings==1)"蛙大师警告 · 再打两拳触发抢店"
            else "再打一拳就开战 · 限时击倒全店免费，失败结束本局",19,red,FontWeight.Bold)
}

@Composable private fun ControlsUi.trailActions(t:TrailRun,v:TrailView){
    val stage=t.stage
    val n=t.node
    trailRow(10){
        key("保存退出",false,140){g.home()}
        key("我的配装",false,158,g.canOpenTrailGear && g.arena.trailScene.heldIndex<0,icon=5){
            openTrailBag(v,0)
        }
        key("重开",false,95){
            v.pane="abandon"
            g.menuVoice.trailPanel=v.pane
        }
        when{
            stage==TrailStage.MAP -> quickTrail()
            t.robbery -> key("挑战蛙大师",true,198,icon=1){g.toTrailBattle()}
            n?.kind==TrailKind.FORGE -> key("离开铁匠铺",true,181){g.trailAction{leave()}}
            n?.kind==TrailKind.EVENT -> key("绕路离开",false,181){g.trailAction{leave()}}
            n?.isFight==true -> key("进入擂台",true,198,icon=1){g.toTrailBattle()}
        }
    }
}

@Composable internal fun ControlsUi.trailPanel(){
    val t=g.trail
    val v=g.trailWindows.current(g.revision,t.soul.highest)
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(8.dp)){
        when{
            g.masterAngry && t.robbery -> merchantWarning(t)
            t.stage==TrailStage.START && v.pane=="kit" -> trailKits(t,v)
            t.stage==TrailStage.START -> trailStart(t,v)
            t.reviewingGear && v.pane!="bag" -> trailSummary(t)
            v.pane=="abandon" -> trailAbandon(t,v)
            v.pane=="bag" -> trailBag(t,v)
            t.atCounter -> counterNavigation(t,v)
            else -> {
                when(t.stage){
                    TrailStage.MAP -> trailMap(t,v)
                    TrailStage.NODE -> when(requireNotNull(t.node).kind){
                        TrailKind.FIGHT,TrailKind.ELITE,TrailKind.BOSS -> trailFight(t)
                        TrailKind.SHOP -> trailFight(t) // only the robbery fallback can reach this
                        TrailKind.CACHE -> Unit
                        TrailKind.REST -> trailRest(t)
                        TrailKind.FORGE -> trailForge(t)
                        TrailKind.EVENT -> trailEvent(t)
                    }
                    else -> Unit
                }
                trailActions(t,v)
            }
        }
    }
}
