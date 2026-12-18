package dev.naiquan

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pico.spatial.core.math.Vector3 as V
import kotlin.math.max

// A post-fight reward can still have an enemy node. The *stage* owns the
// presentation. Nothing in this mode should create a second set of item keys.
internal val TrailRun.atCounter get()=!robbery && (stage==TrailStage.REWARD ||
    stage==TrailStage.NODE && (node?.kind==TrailKind.SHOP || node?.kind==TrailKind.CACHE))

internal fun TrailRun.counterVisible(pane:String,angry:Boolean)=
    (atCounter && pane.isEmpty()) || (robbery && angry)

// Navigation stays above the stall. The row never crosses the line from
// either controller to a product, even on a fully populated 4-item rack.
internal object CounterLayout {
    const val RISE=.312f
    const val DEPTH=.812f
    const val WIDTH=.84f
}

/** A single non-interactive ticket for the focused model. Looking at a model
 * can preview it but can never grab, buy, or block a punch. */
internal class ShelfFocus {
    private var previous=-1
    private var linger=0f
    fun reset(){ previous=-1; linger=0f }
    fun pick(items:List<V>,held:Int,hover:Int,eye:V,look:V,k:Float,dt:Float):Int{
        val forced=if(held>=0)held else hover
        if(forced in items.indices){
            previous=forced
            linger=.32f
            return forced
        }
        var best=.072f*k
        var index=-1
        for(i in items.indices){
            val offset=items[i]-eye
            val depth=V.dot(offset,look)
            if(depth !in .16f..1.65f)continue
            val miss=(offset-look*depth).length() - (if(previous==i).013f*k else 0f)
            if(miss<best){
                index=i
                best=miss
            }
        }
        linger-=dt
        if(index>=0){previous=index; linger=.34f}
        if(index<0 && previous in items.indices){
            val ticket=tagPlacement(eye,items[previous])
            val offset=ticket.center-eye
            val depth=V.dot(offset,look)
            if(depth>0f && (offset-look*depth).length()<ticket.width*.54f)linger=.34f
        }
        // Enough time to move the eyes from the item onto its own ticket.
        if(index<0 && linger<=0f)previous=-1
        return if(previous in items.indices)previous else -1
    }
}

internal data class TagPlace(val center:V,val width:Float)
internal fun tagPlacement(eye:V,at:V):TagPlace {
    val ray=at-eye
    val distance=ray.length()
    val dir=if(distance>.001f)ray/distance else V(0f,0f,-1f)
    val right=V.cross(dir,V.UP)
    val up=if(right.length()>.01f)V.cross(right.normalize(),dir) else V(0f,0f,-1f)
    // Float above the object, with angular clearance for its silhouette.
    // Avoid moving text into the user's near plane when inspecting up close.
    val depth=(distance*.90f).coerceIn(.385f,.85f)
    val clearance=(.061f/max(distance,.25f)).coerceIn(.082f,.236f)
    return TagPlace(eye+(dir+up*(clearance+.151f))*depth,.475f*depth)
}

internal data class GoodsLabel(
    val title:String, val price:String, val detail:String, val effect:String,
    val hint:String, val available:Boolean, val ready:Boolean, val warning:Boolean=false,
    val item:TrailItem?=null
)

// The 12 HP is paid before the gift replaces the oldest equipped boon.
internal fun TrailBuild.restTradeHp(hp:Int,gift:TrailItem?)=
    minOf(hp-12,gift?.let{preview(it).maxHp} ?: maxHp)

/** Compare the committed shelves rather than guessing at the debit from a
 * sticker price. A refresh, failed purchase or exit must not show a sale. */
internal class CounterSale(private val visit:TrailNode,private val before:List<TrailItem>,private val balance:Int){
    fun receipt(t:TrailRun,read:Boolean):GoodsLabel?{
        if(t.node!==visit || visit.kind!=TrailKind.SHOP || t.stage!=TrailStage.NODE ||
            t.robbery || before.size!=t.offers.size+1)return null
        val item=before.singleOrNull{it !in t.offers} ?: return null
        if(item !in t.active)return null
        val paid=balance-t.gold
        return GoodsLabel(item.title,if(paid==0)"免费" else "−$paid 金",item.description(read),
            "剩余 ${t.gold} 金",if(item.slot==TrailSlot.BOON)"已获得祝福" else "已装备",true,true,item=item)
    }
}

internal fun merchandiseLabel(t:TrailRun,rack:TrailRack,i:Int,held:Boolean,over:Boolean,read:Boolean):GoodsLabel?{
    if(!rack.matches(t))return null
    val pick=rack.picks.getOrNull(i) ?: return null
    val shop=rack.kind==TrailKind.SHOP
    val forge=rack.kind==TrailKind.FORGE
    val action=when{
        forge -> "改造"
        shop && !t.robbed -> "购买"
        shop || rack.isLoot -> "领取"
        else -> "确认"
    }
    val hint=when {
        !pick.available -> if(held)"原位松开放回" else "暂不可选"
        held && over -> "松开$action"
        held -> if(forge)"移到砧台 · 松开改造" else "移到亮盘 · 松开$action"
        shop || rack.isLoot -> "捏住或扣扳机 · 放亮盘$action"
        else -> "捏住或扣扳机拿起"
    }
    fun label(title:String,cost:String,desc:String,effect:String,warning:Boolean=false,item:TrailItem?=null)=
        GoodsLabel(title,cost,desc,effect,hint,pick.available,held && over && pick.available,warning,item)
    if(rack.kind==TrailKind.REST){
        val missing=t.build.maxHp-t.hp
        return when(i){
            0 -> label("短暂休息","免费",if(missing==0)"生命已满" else "恢复 ${minOf(t.restHeal,missing)} 生命","继续前行")
            1 -> label("全套护理","8 金","回满至 ${t.build.maxHp} 生命",
                when{missing==0->"生命已满"; t.gold<8->"还差 ${8-t.gold} 金";else->"持有 ${t.gold} 金"})
            else -> {
                val gift=t.giftPreview(TrailSlot.BOON)
                val after=t.build.restTradeHp(t.hp,gift)
                val clipped=after<t.hp-12
                label(gift?.title ?: "换取祝福","−12 生命",gift?.description(read) ?: "折合 8 金",
                    when{t.hp<=12->"生命不足"; clipped->"换后生命降至 $after"; else->"剩余 $after 生命"},clipped)
            }
        }
    }
    if(rack.kind==TrailKind.EVENT){
        val choice=t.event?.options?.getOrNull(i) ?: return null
        val fit=choice.parcel
        val gift=if(choice.hasGift)t.giftPreview(choice.gift) else null
        val price=when{!pick.available -> if(t.hp+choice.health<=0)"生命不足" else "金币不足"
            fit!=null -> fit.price
            else -> "奇遇"}
        if(fit!=null){
            val loss=fit.warning(t.hp+choice.health)
            return label(fit.title,price,fit.items.joinToString(" · "){it.title},
                loss.ifBlank{fit.benefit(read)},loss.isNotBlank())
        }
        return label(choice.name,price,choice.preview(gift),gift?.description(read).orEmpty())
    }
    val upgrade=if(forge)t.forgeOffers.getOrNull(i) else null
    val item=upgrade?.target ?: t.offers.getOrNull(i) ?: return null
    val price=upgrade?.cost ?: if(shop)t.price(item) else 0
    val paid=if(price<=t.gold)t.gold-price else t.gold
    val healed=if(shop && !t.receiptUsed && price in 1..t.gold)
        minOf(t.build.purchaseHeal,t.build.maxHp-t.hp) else 0
    val change=TrailChoice(t.build,item,t.hp+healed,read,t.gold,paid)
    val cost=when{
        price>t.gold -> "$price 金 · 缺 ${price-t.gold}"
        price==0 -> "免费"
        else -> "$price 金"
    }
    val effect=when{
        change.clipped -> "${change.shift} · 换后生命降至 ${change.hpAfter}"
        change.gainedTier || change.gainedLink!=null -> change.shift+" · "+change.benefit
        else -> change.shift+" · "+change.swap
    }
    return label(item.title,cost,item.description(read),effect,change.clipped,item)
}

@Composable internal fun MerchandiseTag(tag:GoodsLabel?,body:Modifier){
    if(tag==null){ Spacer(body.height(2.dp)); return }
    val tone=when{!tag.available -> red; tag.ready -> gold; else -> aqua}
    Column(body.background(ink.copy(alpha=.976f),RoundedCornerShape(14.dp))
        .trailFace(tone).padding(horizontal=10.dp,vertical=9.dp),
        horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(3.dp)){
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically){
            label(tag.title,23,cloud,FontWeight.Black)
            tag.item?.let{item->
                val slot=if(item.slot==TrailSlot.GLOVE)"配件" else item.slot.label
                Box(Modifier.weight(1f),contentAlignment=Alignment.Center){
                    label("${item.rarity.label}·$slot",17,item.rarity.tone,FontWeight.Bold)
                }
            }
            label(tag.price,21,if(tag.available)gold else red,FontWeight.Black)
        }
        label(tag.detail,19,cloud,FontWeight.Bold)
        if(tag.effect.isNotBlank())label(tag.effect,17,if(tag.warning)red else sub)
        Box(Modifier.fillMaxWidth().background(tone.copy(alpha=if(tag.ready)1f else .13f),RoundedCornerShape(8.dp))
            .padding(vertical=4.dp),contentAlignment=Alignment.Center){
            label(tag.hint,19,if(tag.ready)ink else tone,FontWeight.Bold)
        }
    }
}
