package dev.naiquan

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.time.LocalDate

internal enum class SoulTab(val caption:String) {
    GLOVES("拳套"), TREE("蛙魂天赋"), DAILY("每日签到")
}

// Only the inspected items live here. Spending and equipping always read the
// latest permanent profile, never the snapshot frozen at the start of a run.
private class SoulView(initial:SoulTab, soul:SoulBook) {
    var tab by mutableStateOf(initial)
    var glove by mutableStateOf(soul.glove)
    var branch by mutableIntStateOf(0)
    var step by mutableIntStateOf((soul.level(0)+1).coerceAtMost(3))
    var perk by mutableStateOf(SoulPerk.NONE)
    var notice by mutableStateOf("")
}

private fun ControlsUi.saveProgress() {
    g.trail.saveSoul()
    // Retire the old physical key, especially when a purchase changes it into
    // a different action in the very same spot.
    g.revision++
}

private val soulShape = RoundedCornerShape(15.dp)
private fun Modifier.soulSurface(tone:Color, selected:Boolean=false) = background(
    Brush.verticalGradient(listOf(tone.copy(alpha=if(selected) .32f else .13f),ink.copy(alpha=.88f))),
    soulShape
).border(if(selected) 2.dp else 1.dp,tone.copy(alpha=if(selected) .98f else .27f),soulShape)

// Frog-faced coin shared by the balance and the seven-day stamp card.
@Composable private fun soulCoin(size:Int, tint:Color) {
    Spacer(Modifier.size(size.dp).drawBehind {
        val r=this.size.minDimension*.45f
        drawCircle(tint,r)
        drawCircle(ink.copy(alpha=.45f),r*.86f,style=Stroke(width=r*.06f))
        drawCircle(ink,r*.48f,Offset(center.x,center.y+r*.07f))
        for (side in -1..1 step 2) {
            val eye=Offset(center.x+side*r*.34f,center.y-r*.23f)
            drawCircle(ink,r*.27f,eye)
            drawCircle(tint,r*.13f,eye)
        }
        drawLine(tint,Offset(center.x-r*.23f,center.y+r*.18f),
            Offset(center.x+r*.23f,center.y+r*.18f),r*.07f)
    })
}

@Composable private fun soulRow(gap:Int=10,content:@Composable RowScope.()->Unit) {
    Row(horizontalArrangement=Arrangement.spacedBy(gap.dp),
        verticalAlignment=Alignment.CenterVertically,content=content)
}

private fun today()=LocalDate.now().toEpochDay()

// Day 7 stays visible after the stamp. On the following morning a fresh
// strip appears. A missed day resets only the preview until the next claim.
internal class SoulSignPreview(s:SoulBook, day:Long) {
    val available=s.canSign(day)
    val rolledBack=day<s.lastDay
    val missed=s.lastDay>=0 && day>s.lastDay+1
    val count=if(missed) 0 else s.streak
    val slot=if(available) count%7+1 else ((count-1).coerceAtLeast(0)%7)+1
    val reward=SoulBook.reward(slot)
    val earned=if(available) slot-1 else slot
    val untilDouble=7-slot
}

private fun ControlsUi.claimToday():Int {
    val s=g.trail.soul
    val day=today()
    if(!s.canSign(day)) return 0
    val amount=s.sign(day)
    saveProgress()
    return amount
}

/** Compact lobby key. A new press after claiming opens the calendar. */
@Composable internal fun ControlsUi.soulSignKey(width:Int=190) {
    val state=SoulSignPreview(g.trail.soul,today())
    val caption=when {
        state.rolledBack -> "签到记录"
        width==0 || width>=265 -> {
            val verb=when {
                !state.available -> "已签"
                state.slot==7 -> "双倍签到"
                else -> "签到"
            }
            "$verb  ${state.slot}/7  ·  +${state.reward} 蛙魂"
        }
        !state.available -> "已签  +${state.reward} 蛙魂"
        state.slot==7 -> "双倍签到  +${state.reward}"
        else -> "签到  +${state.reward} 蛙魂"
    }
    key(caption,state.available,width) {
        if(state.available) claimToday() else g.openSoul(SoulTab.DAILY)
    }
}

@Composable internal fun ControlsUi.soulPanel(initial:SoulTab=SoulTab.GLOVES,fromTrail:Boolean=false) {
    val s=g.trail.soul
    val view=remember(g,initial){ SoulView(initial,s) }
    val balance=s.souls
    Column(Modifier.fillMaxWidth(),horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,
            verticalAlignment=Alignment.CenterVertically) {
            soulRow {
                for(section in SoulTab.entries) {
                    key(section.caption,view.tab==section,if(section==SoulTab.GLOVES) 136 else 166) {
                        if(view.tab!=section) {
                            view.tab=section
                            view.notice=""
                            g.revision++
                        }
                    }
                }
            }
            soulRow(8) {
                soulCoin(37,gold)
                label("蛙魂",20,cloud,FontWeight.Bold)
                label(balance.toString(),if(balance>99999) 21 else 28,gold,FontWeight.Black)
                Spacer(Modifier.width(4.dp))
            }
        }
        // Give all three tabs 248 dp above the fixed detail strip, including
        // the row gaps, so the ray targets do not jump when a tab changes.
        when(view.tab) {
            SoulTab.GLOVES -> wardrobe(s,view)
            SoulTab.TREE -> skillTree(s,view)
            SoulTab.DAILY -> dailyPanel(s,view)
        }
        soulRow {
            if(fromTrail) key("返回远征",width=158){ g.openTrail() } else key("返回大厅",width=158){ g.home() }
            key(if(b.helperUnlocked)"破绽辅助环 · "+(if(b.helper)"开" else "关")
                else "${Campaign.helperStars} 星解锁辅助环",b.helper,229,b.helperUnlocked) {
                b.helper=!b.helper
                b.save()
                g.revision++
            }
            key("装饰与奖杯",width=178){ g.go(Page.STATS); g.honours(true) }
            when {
                b.awoken -> key("打开奶镜",width=163){ g.go(Page.MIRROR) }
                g.secretOpen -> key("觉醒挑战",width=163){ g.awaken() }
                else -> key(if(b.stars>0)"去补星" else "关卡挑战",width=163){ g.findStars() }
            }
        }
    }
}

/** A separate, stationary confirmation surface prevents spending on card selection. */
@Composable private fun ControlsUi.soulDetail(
    heading:String, detail:String, caption:String, enabled:Boolean, action:()->Unit
) {
    Row(Modifier.fillMaxWidth().height(110.dp).soulSurface(aqua).padding(horizontal=12.dp),
        horizontalArrangement=Arrangement.spacedBy(10.dp),verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.spacedBy(4.dp)) {
            label(heading,if(heading.length>23) 18 else 21,gold,FontWeight.Bold)
            label(detail,19,cloud)
        }
        key(caption,true,196,enabled,action=action)
    }
}

private fun SoulBook.payment(fee:Int)=
    if(souls<fee) "还差 ${fee-souls} 蛙魂" else "蛙魂  $souls → ${souls-fee}"

@Composable private fun ControlsUi.wardrobe(s:SoulBook,v:SoulView) {
    val selected=v.glove
    for(row in 0..1) {
        soulRow(12) {
            for(index in 0..3) {
                val item=SoulGlove.entries[row*4+index]
                val own=s.owns(item)
                val worn=s.glove==item
                val active=item==selected
                val tone=when {
                    active -> gold
                    worn -> aqua
                    else -> sub
                }
                val state=when {
                    worn -> "已装备"
                    own -> "已拥有"
                    s.price(item)>0 -> item.requirement
                    item==SoulGlove.DAWN -> "真结局"
                    else -> "成就"
                }
                tile("${item.label}拳套 · $state",Modifier.size(186.dp,119.dp),true,{
                    v.glove=item
                    v.notice=""
                }) {
                    Row(Modifier.fillMaxSize().soulSurface(tone,active).padding(horizontal=7.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        soulGloveIcon(item,Modifier.size(88.dp).alpha(if(own || active) 1f else .64f))
                        Column(Modifier.weight(1f),horizontalAlignment=Alignment.CenterHorizontally) {
                            label(item.label,24,if(active) gold else cloud,FontWeight.Black)
                            label(state,18,if(worn) aqua else sub,FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
    val owned=s.owns(selected)
    val fee=s.price(selected)
    val worn=s.glove==selected
    val info=when {
        v.notice.isNotEmpty() -> v.notice
        owned -> selected.requirement+"  ·  永久持有"
        fee>0 -> s.payment(fee)
        selected==SoulGlove.LEGEND -> "${selected.requirement}   ${TrailBoss.entries.count(g.trail::unlocked)}/3"
        selected==SoulGlove.PURPLE -> "${selected.requirement}   ${g.trail.breaks.coerceIn(0,3)}/3"
        else -> selected.requirement
    }
    val caption=when {
        worn -> "已装备"
        owned -> "装备${selected.label}"
        fee==0 -> "尚未解锁"
        fee>s.souls -> "蛙魂不足"
        else -> "购买并装备"
    }
    soulDetail("${selected.label}    $info",selected.tip,caption,!worn && (owned || fee in 1..s.souls)) {
        if(v.glove==selected && (owned || s.buy(selected)) && s.equip(selected)) {
            saveProgress()
            v.notice=if(owned)"已装备" else "已购买并装备  ·  蛙魂 −$fee"
        }
    }
    label("外观可在各模式使用  ·  拳套能力在下一局远征生效",19,sub)
}

private val branches=listOf("拳法","体魄","财运")
private val perksByBranch=List(3) { branch -> SoulPerk.entries.filter{ it.branch==branch } }
private fun boost(branch:Int,level:Int)=when(branch) {
    0 -> "攻击 +${2*level}%"
    1 -> "生命 +${2*level}"
    else -> "开局 +${level}金"
}

@Composable private fun ControlsUi.node(
    description:String, line1:String, line2:String, accent:Color, selected:Boolean, lit:Boolean,
    width:Int, choose:()->Unit
) {
    tile(description,Modifier.size(width.dp,76.dp),true,choose) {
        Column(Modifier.fillMaxSize().soulSurface(if(selected) gold else if(lit) accent else sub,selected),
            verticalArrangement=Arrangement.Center,horizontalAlignment=Alignment.CenterHorizontally) {
            label(line1,19,if(selected) gold else cloud,FontWeight.Bold)
            label(line2,17,if(lit) accent else sub,FontWeight.Medium)
        }
    }
}

@Composable private fun link(tone:Color) {
    Spacer(Modifier.size(14.dp,3.dp).background(tone))
}

@Composable private fun ControlsUi.skillTree(s:SoulBook,v:SoulView) {
    for(branch in branches.indices) {
        val level=s.level(branch)
        val tone=when(branch) { 0 -> red; 1 -> aqua; else -> gold }
        val name=branches[branch]
        soulRow(0) {
            Column(Modifier.width(91.dp),horizontalAlignment=Alignment.CenterHorizontally) {
                label(name,23,tone,FontWeight.Black)
                label("$level / 3",18,sub)
            }
            for(step in 1..3) {
                val selected=v.branch==branch && v.step==step && v.perk==SoulPerk.NONE
                val achieved=level>=step
                link(if(achieved) tone else sub.copy(alpha=.28f))
                val state=when {
                    achieved -> "已点亮"
                    level==step-1 -> "${s.cost(branch)} 蛙魂"
                    else -> "待解锁"
                }
                val gain=boost(branch,step)
                node("$name $step 级 $gain $state",gain,state,tone,selected,achieved,113) {
                    v.branch=branch
                    v.step=step
                    v.perk=SoulPerk.NONE
                    v.notice=""
                }
            }
            link(if(level==3) tone else sub.copy(alpha=.28f))
            perksByBranch[branch].forEachIndexed { i,perk ->
                if(i>0) Box(Modifier.width(25.dp),contentAlignment=Alignment.Center){ label("或",16,sub) }
                val equipped=perk==s.perk
                val state=when {
                    equipped -> "已启用"
                    level==3 -> "可启用"
                    else -> "满级解锁"
                }
                node("$name 专长 ${perk.label} $state",perk.label,state,tone,v.perk==perk,equipped,132) {
                    v.branch=branch
                    v.perk=perk
                    v.notice=""
                }
            }
        }
    }
    val branch=v.branch
    val name=branches[branch]
    val current=s.level(branch)
    val perk=v.perk
    if(perk!=SoulPerk.NONE) {
        val on=s.perk==perk
        val state=when {
            current<3 -> "先点满$name"
            on -> "当前专长"
            s.perk==SoulPerk.NONE -> "启用后下一局生效"
            else -> "将替换「${s.perk.label}」"
        }
        soulDetail("${perk.label}   ·   $state",perk.tip,
            if(on)"卸下专长" else if(current<3)"未解锁" else "启用专长",current==3) {
            if(v.perk==perk && s.choose(if(on) SoulPerk.NONE else perk)) saveProgress()
        }
    } else {
        val step=v.step
        val fee=s.cost(branch)
        val ready=step==current+1 && fee>0
        val info=when {
            v.notice.isNotEmpty() -> v.notice
            step<=current -> "已点亮  ·  当前${boost(branch,current)}"
            !ready -> "先点亮$name ${step-1} 级"
            else -> s.payment(fee)
        }
        val caption=when {
            step<=current -> "已点亮"
            !ready -> "未解锁"
            fee>s.souls -> "蛙魂不足"
            else -> "确认升级  −$fee"
        }
        val gain=if(ready)"${boost(branch,current)}  →  ${boost(branch,step)}" else boost(branch,step)
        soulDetail("$name $step 级    $info",if(step==3)"$gain  ·  解锁两项专长" else gain,
            caption,ready && s.souls>=fee) {
            if(v.branch==branch && v.perk==SoulPerk.NONE && v.step==step &&
                s.level(branch)==step-1 && s.upgrade(branch)) {
                saveProgress()
                v.notice="已点亮  ·  蛙魂 −$fee"
            }
        }
    }
    label("下一局远征生效  ·  专长全局仅选一项  ·  当前${s.perk.label}",19,sub)
}

@Composable private fun ControlsUi.dailyPanel(s:SoulBook,v:SoulView) {
    val state=SoulSignPreview(s,today())
    Row(Modifier.height(61.dp),horizontalArrangement=Arrangement.spacedBy(10.dp),
        verticalAlignment=Alignment.CenterVertically) {
        title("连续签到","${state.count} 天")
        label(when {
            state.rolledBack -> "设备日期早于签到记录"
            state.available && state.slot==7 -> "今天领双倍蛙魂"
            state.available -> "含今天再签 ${state.untilDouble+1} 天领双倍"
            state.slot==7 -> "本轮双倍已领取"
            else -> "再签 ${state.untilDouble} 天领双倍"
        },20,aqua,FontWeight.Bold)
    }
    soulRow(9) {
        for(i in 1..7) {
            val stamped=i<=state.earned
            val active=state.available && i==state.slot
            val tone=when {
                active || i==7 -> gold
                stamped -> aqua
                else -> sub
            }
            Column(Modifier.size(103.dp,177.dp).soulSurface(tone,active),
                verticalArrangement=Arrangement.SpaceEvenly,horizontalAlignment=Alignment.CenterHorizontally) {
                label("第 $i 天",18,cloud,FontWeight.Bold)
                soulCoin(if(i==7) 41 else 35,tone)
                label("+${SoulBook.reward(i)}",24,tone,FontWeight.Black)
                label(when {
                    stamped -> "已领"
                    active -> "今天"
                    i==7 -> "双倍"
                    else -> "待领"
                },17,tone,FontWeight.Bold)
            }
        }
    }
    val info=when {
        state.rolledBack -> "请核对设备日期"
        state.available && state.missed -> "漏签后从第 1 天重新开始"
        state.available -> "今日可领 ${state.reward} 蛙魂"
        v.notice.isNotEmpty() -> v.notice
        else -> "今日已领取 ${state.reward} 蛙魂"
    }
    soulDetail(info,"每连续签到 7 天，当日奖励翻倍。漏签保留已得蛙魂。",
        if(state.rolledBack)"暂不可领" else if(state.available)"签到领取" else "今日已签",state.available) {
        val received=claimToday()
        if(received>0) v.notice="签到成功   ·   蛙魂 +$received"
    }
    label("蛙魂可购买永久拳套或点亮远征天赋",19,sub)
}
