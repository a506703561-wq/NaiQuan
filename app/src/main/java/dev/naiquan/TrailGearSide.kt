package dev.naiquan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.NonSkippableComposable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/** Both attachments address the same selection. Opening details from the left
 * does not throw away the selected route, trigger a purchase or advance time. */
internal class TrailWindows {
    private var revision=-1
    private var view=TrailView(0)
    fun current(epoch:Int,highest:Int):TrailView {
        if(revision!=epoch){
            revision=epoch
            view=TrailView((highest+1).coerceIn(0,15))
        }
        return view
    }
}

internal val TrailRun.reviewingGear get()=stage==TrailStage.LOST || stage==TrailStage.CLEAR
internal val Club.canOpenTrailGear get()=page==Page.TRAIL && !loading && error.isEmpty() &&
    !masterAngry && !trail.robbery && trail.stage!=TrailStage.START
internal val Club.showTrailGear get()=canOpenTrailGear && !trail.atCounter

internal fun ControlsUi.openTrailBag(v:TrailView,tab:Int){
    if(!g.canOpenTrailGear || g.arena.trailScene.heldIndex>=0 || v.pane=="abandon" ||
        v!==g.trailWindows.current(g.revision,g.trail.soul.highest))return
    v.pane="bag"
    v.bagPanel=tab
    v.selected=0
    v.tab=-1
    v.page=0
    g.menuVoice.trailPanel=v.pane
}

/** Each active group gets an uninterrupted block, even if several pieces
 * share a slot. At most six set pieces and two relics can be worn on a ranked
 * run. Long groups wrap between item names rather than inside a title. */
@Composable private fun sideGroups(gear:TrailBuild,expandedStock:Boolean,readRings:Boolean){
    val view=remember(gear,expandedStock){TrailSetOverview(gear,expandedStock)}
    val worn=remember(view){view.groups(gear.items)}
    val rows=remember(worn){worn.flatMap{group->group.items.chunked(2).map{group.progress to it}}}
    val retained=view.schools.filter{p->p.tier>0 && worn.none{it.progress==p}}
    Column(Modifier.fillMaxWidth().height(276.dp).trailFace(aqua).padding(horizontal=7.dp,vertical=6.dp),
        verticalArrangement=Arrangement.spacedBy(2.dp)){
        Row(Modifier.fillMaxWidth().height(26.dp),horizontalArrangement=Arrangement.SpaceBetween,
            verticalAlignment=Alignment.CenterVertically){
            label("套装收集",17,sub)
            label("当前穿戴",17,cloud,FontWeight.Bold)
        }
        rows.take(7).forEach{(p,items)->
            val accent=when(p?.tier){TrailSet.FULL->gold; TrailSet.PAIR->aqua; else->sub}
            Row(Modifier.fillMaxWidth().height(28.dp)
                .background(accent.copy(alpha=.085f),RoundedCornerShape(6.dp)),
                verticalAlignment=Alignment.CenterVertically){
                Box(Modifier.width(102.dp),contentAlignment=Alignment.Center){
                    label(if(p!=null)"${p.school.label} ${p.progress}" else "独立藏品",17,accent,FontWeight.Bold)
                }
                for(item in items){
                    Row(Modifier.weight(1f),verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.spacedBy(3.dp)){
                        badge(item.slot.icon,20)
                        label(item.title,17,item.rarity.tone,FontWeight.Bold)
                    }
                }
            }
        }
        // The small panel is pinned during navigation. Fill unused rows with
        // collected bonuses, including schools no longer worn.
        val notes=buildList{
            for(p in retained)add("${p.school.label} ${p.tier}件" to "已保留套装加成")
            for(link in gear.links)add(link.label to link.effect)
            for(p in view.schools)if(p.count>0){
                if(p.tier==TrailSet.FULL)add("${p.school.label} 5件" to p.school.fullEffect(readRings))
                if(p.tier>=TrailSet.PAIR)add("${p.school.label} 2件" to p.school.pair)
                if(p.tier==0)add("${p.school.label} 差1件" to p.school.pair)
            }
        }
        notes.take((7-rows.size).coerceAtLeast(0)).forEach { (title,effect)->
            Row(Modifier.fillMaxWidth().height(28.dp),horizontalArrangement=Arrangement.SpaceBetween,
                verticalAlignment=Alignment.CenterVertically){
                label(title,17,gold,FontWeight.Bold)
                label(effect,17,cloud)
            }
        }
        Spacer(Modifier.weight(1f))
        label(when{
            rows.size>7 -> "其余装备见「当前增益」"
            retained.isNotEmpty() -> "另有 ${retained.size} 套保留加成 · 详见套装"
            else -> "收集 2 / 5 件激活 · 换装保留"
        },17,sub)
    }
}

@Composable private fun sideNumbers(gear:TrailBuild,coins:Int,heal:Int){
    val rows=remember(gear,coins,heal){
        val s=gear.stats(coins)
        if(gear.progression==null)listOf(
            "生命上限" to "${gear.maxHp}", "开场盾" to "${gear.startShield}",
            "胜后回血" to "$heal", "优惠" to "${gear.discount}金"
        )else listOf(
            "攻击" to "+${s.attack}%", "防御" to "${s.defense}",
            "暴击率" to "${RogueCombat.chance(s.crit,false)}%", "暴伤" to "${s.critDamage}%",
            "固定穿透" to "${s.pen}", "比例穿透" to "${s.penPct}%",
            "生命上限" to "${gear.maxHp}", "开场盾" to "${s.totalShield}"
        )
    }
    Column(Modifier.fillMaxWidth().height(126.dp).trailFace(gold).padding(horizontal=9.dp),
        verticalArrangement=Arrangement.Center){
        for(pair in rows.chunked(2)){
            Row(Modifier.fillMaxWidth().height(28.dp),horizontalArrangement=Arrangement.spacedBy(20.dp)){
                for((name,value) in pair){
                    Row(Modifier.weight(1f),horizontalArrangement=Arrangement.SpaceBetween,
                        verticalAlignment=Alignment.CenterVertically){
                        label(name,17,sub)
                        label(value,19,cloud,FontWeight.Black)
                    }
                }
            }
        }
    }
}

/** Fixed-height left attachment. Only its bottom shortcuts receive input. */
@NonSkippableComposable
@Composable internal fun ControlsUi.trailGearSide(body:Modifier){
    val t=g.trail
    val v=g.trailWindows.current(g.revision,t.soul.highest)
    val gear=t.build
    Column(body.background(ink.copy(alpha=.96f),RoundedCornerShape(24.dp)).padding(13.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(7.dp)){
        Row(Modifier.fillMaxWidth().height(36.dp),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.SpaceBetween){
            label(if(t.reviewingGear)"结算配装" else "本局配装",23,gold,FontWeight.Black)
            val kit=gear.progression
            if(kit!=null)label("${kit.glove.label}拳套 · ${kit.perk.label}",17,cloud,FontWeight.Bold)
            else label("经典远征",17,sub)
        }
        sideGroups(gear,t.expandedStock,b.readRings)
        sideNumbers(gear,t.gold,t.winHeal)
        val ready=v.pane!="abandon" && g.arena.trailScene.heldIndex<0
        trailRow(8){
            val middle=if(t.reviewingGear)"增益" to 1 else "换装" to 2
            for((name,index) in listOf("属性" to 0,middle,"套装" to 3)){
                key(name,v.pane=="bag" && v.bagPanel==index,99,ready){openTrailBag(v,index)}
            }
        }
    }
}
