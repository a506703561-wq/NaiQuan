package dev.naiquan

import kotlin.random.Random

/** A single choice may fit two pieces. Keep the exact replacement order for
 * the three blessing slots, including after the player saves and resumes. */
internal data class SetParcel(
    val items:List<TrailItem>, val from:Int, val removed:List<TrailItem>,
    val maxHp:Int, val link:TrailLink?, val price:String
){
    val school=items.first().set
    val count=from+items.size
    val title="${school.label}  $from → $count 件"
    val swap=if(removed.isEmpty())"填入空位" else "换下"+removed.joinToString("、"){it.title}
    fun benefit(readRings:Boolean)=when{
        count>=TrailSet.FULL -> "五件 · "+school.fullEffect(readRings)
        link!=null -> "联动 · "+link.effect
        count==TrailSet.PAIR -> "两件 · "+school.pair
        else -> "再集${TrailSet.FULL-count}件 · "+school.fullEffect(readRings)
    }
    fun warning(health:Int)=if(health>maxHp)"生命降至 $maxHp" else ""
}

internal object TrailFitting {
    /** A forged-away piece is still registered. Never bill for it a second time. */
    fun resolve(card:TrailEvent,build:TrailBuild,bag:Collection<TrailItem>,roll:Int):TrailEvent {
        if(card.options.first().fit==0)return card
        val stock=TrailItem.entries.filter{
            it.slot!=TrailSlot.RELIC && it !in bag && it !in build.collected &&
                build.count(it.set) in 1 until TrailSet.FULL
        }.shuffled(Random(roll xor 0x464954))
        val schools=stock.map{it.set}.distinct().sortedByDescending{build.count(it)}

        // Stop at the next threshold. Limit the price to the pieces delivered.
        fun parcel(school:TrailSet,offer:TrailOption):TrailOption? {
            val from=build.count(school)
            val target=if(from<TrailSet.PAIR)TrailSet.PAIR else TrailSet.FULL
            val limit=minOf(offer.fit,target-from)
            var current=build
            val items=mutableListOf<TrailItem>()
            for(step in 0 until limit){
                var best:TrailItem?=null
                var next=current
                var score=Int.MIN_VALUE
                for(item in stock){
                    if(item.set!=school || item in items)continue
                    val after=current.preview(item)
                    if(after.count(school)<=current.count(school) || !after.items.containsAll(items))continue
                    val removed=current.items.firstOrNull{it !in after.items}
                    val keep=if(removed==null) 2 else if(after.maxHp>=current.maxHp) 1 else 0
                    // The seed breaks ties. Avoid always handing out the
                    // same legendary pair, especially on the free rack.
                    val premium=item.rarity==TrailRarity.LEGENDARY
                    val penalty=if(premium && (offer.fit==1 || items.any{it.rarity==item.rarity}))1 else 0
                    val weight=keep*10+after.links.size*4-penalty
                    if(weight>score){best=item;next=after;score=weight}
                }
                items.add(best ?: break)
                current=next
            }
            if(items.isEmpty())return null
            val coins=offer.coins*items.size/offer.fit
            val health=offer.health*items.size/offer.fit
            val price=when{
                coins<0 -> "${-coins} 金"
                health<0 -> "${-health} 生命"
                else -> "免费"
            }
            val fitted=SetParcel(items.toList(),from,build.items.filter{it !in current.items},
                current.maxHp,current.links.firstOrNull{it !in build.links},price)
            return offer.copy(coins=coins,health=health,parcel=fitted)
        }

        val bundle=schools.firstNotNullOfOrNull{parcel(it,card.options[0])}
            ?: return card.copy(story="现有货品补不上你的套装。店主改送一份谢礼，任选其一。",
                options=listOf(TrailOption("领出场费",coins=8),TrailOption("喝碗热汤",health=20)))
        val main=requireNotNull(bundle.parcel)
        // A complementary pair can unlock a cross-school link.
        val gift=schools.filter{it!=main.school}.mapNotNull{parcel(it,card.options[1])}
            .maxByOrNull{
                val fit=requireNotNull(it.parcel)
                when{fit.link!=null->3;fit.count==TrailSet.FULL->2;fit.count==TrailSet.PAIR->1;else->0}
            } ?: if(main.items.size>1)parcel(main.school,card.options[1]) else null
        return card.copy(options=listOf(bundle,gift ?: TrailOption("代领工钱",coins=6)),
            story=if(gift==null)"师傅只剩一份料。量身定做一件，或帮忙看店领工钱。" else card.story)
    }
}
