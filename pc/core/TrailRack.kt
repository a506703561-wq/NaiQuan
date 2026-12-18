package dev.naiquan

/** Geometry keys match tools/station_goods.py. Only references are saved
 * between frames. Selection still belongs to the ordered TrailRun offers. */
internal enum class TablePiece {
    GLOVE, SHIELD, CHARM, BLESSING, RELIC, TEA, POTION, COIN, SCROLL,
    HAMMER, TICKET, PARCEL, CAMERA, FISH, DRUM, STAR, CLOUD, PIN;

    val mesh="tt_goods_"+name.lowercase()

    companion object {
        fun from(slot:TrailSlot)=when(slot){
            TrailSlot.GLOVE -> GLOVE
            TrailSlot.ARMOR -> SHIELD
            TrailSlot.CHARM -> CHARM
            TrailSlot.BOON -> BLESSING
            TrailSlot.RELIC -> RELIC
        }

        fun option(o:TrailOption)=when {
            o.parcel!=null -> o.parcel.items.singleOrNull()?.let{from(it.slot)} ?: PARCEL
            o.commission -> SCROLL
            o.gift!=null -> from(o.gift)
            o.random -> PARCEL
            o.health>=16 -> POTION
            o.health>0 -> TEA
            o.coins>0 -> COIN
            else -> TICKET
        }
    }
}

/** Full-size story prop and host behind each miniature choice. The actor IDs
 * refer to the regular frog roster, never the fight-specific costumes. */
internal data class TableStory(val host:Int,val piece:TablePiece){
    companion object {
        fun from(title:String):TableStory = when(title){
            "沙包漏了" -> TableStory(1,TablePiece.GLOVE)
            "湖上的半片壳" -> TableStory(2,TablePiece.SHIELD)
            "第十三声钟" -> TableStory(3,TablePiece.CHARM)
            "两碗热汤" -> TableStory(4,TablePiece.TEA)
            "影子罢工" -> TableStory(5,TablePiece.STAR)
            "太鼓的肚子","最后一面鼓" -> TableStory(6,TablePiece.DRUM)
            "白昼的星星" -> TableStory(7,TablePiece.STAR)
            "一人一朵云","云上寄存处" -> TableStory(8,TablePiece.CLOUD)
            "明天的底片","漏拍的合照","追光底片" -> TableStory(9,TablePiece.CAMERA)
            "打捞队招人","渔网里的古董" -> TableStory(10,TablePiece.FISH)
            "黏住的兑换券" -> TableStory(11,TablePiece.TICKET)
            "拥抱服务站","温室的巨叶" -> TableStory(12,TablePiece.BLESSING)
            "最后一位客人","失物认领处","包裹到付" -> TableStory(1,TablePiece.PARCEL)
            "饼裂得正好","收拳后的早餐","摇响的茶罐" -> TableStory(1,TablePiece.TEA)
            "返场费" -> TableStory(5,TablePiece.COIN)
            "没有对手的擂台" -> TableStory(1,TablePiece.GLOVE)
            "倒着开的柜门" -> TableStory(2,TablePiece.CHARM)
            "霓虹街急件" -> TableStory(5,TablePiece.PARCEL)
            "打烊前的三分钟","拳馆的试锤单" -> TableStory(6,TablePiece.HAMMER)
            "镜里的陪练" -> TableStory(9,TablePiece.RELIC)
            "雨棚下的旧摊" -> TableStory(4,TablePiece.CLOUD)
            "弹珠台的头奖","能吃的奖牌" -> TableStory(2,TablePiece.STAR)
            "逆风邮局" -> TableStory(8,TablePiece.SCROLL)
            "拳套缝纫课" -> TableStory(1,TablePiece.PIN)
            "旧桥两头" -> TableStory(4,TablePiece.CHARM)
            "高塔的滑道" -> TableStory(3,TablePiece.RELIC)
            "护具拍卖场" -> TableStory(6,TablePiece.SHIELD)
            "蛙王的金币" -> TableStory(7,TablePiece.COIN)
            "一瓶两用" -> TableStory(11,TablePiece.POTION)
            "急救箱的锁" -> TableStory(9,TablePiece.PIN)
            "拳馆月票" -> TableStory(1,TablePiece.TICKET)
            "裁缝蛙的补套铺" -> TableStory(1,TablePiece.PIN)
            "影子蛙的试装间" -> TableStory(5,TablePiece.PARCEL)
            else -> TableStory(1,TablePiece.SCROLL)
        }
    }
}

/** Physical and quick interactions must consult the same inventory, prices
 * and node. Rebuilding this immutable rack never consumes a roll. */
internal class TrailRack(run:TrailRun){
    val room=run.node
    val kind=if(run.stage==TrailStage.REWARD) TrailKind.CACHE else requireNotNull(room).kind
    val isLoot=kind==TrailKind.CACHE
    val setName=when(kind){
        TrailKind.SHOP -> "tt_set_shop"
        TrailKind.FORGE -> "tt_set_forge"
        TrailKind.REST -> "tt_set_rest"
        TrailKind.EVENT -> "tt_set_event"
        else -> "tt_set_cache"
    }
    val story=run.event?.let{TableStory.from(it.title)}
    private val gold=run.gold
    private val hp=run.hp
    private val offers=run.offers.toList()
    private val build=run.build
    private val free=run.robbed
    private val stock=when(kind){
        TrailKind.REST -> listOf(
            Pick(TablePiece.TEA), Pick(TablePiece.POTION,gold>=8 && hp<build.maxHp), Pick(TablePiece.BLESSING,hp>12))
        TrailKind.EVENT -> run.event?.options.orEmpty().map{
            Pick(TablePiece.option(it),it.available(hp,gold,build.maxHp),it.parcel?.items?.maxOf{piece->piece.rarity})
        }
        TrailKind.FORGE -> run.forgeOffers.map{
            Pick(TablePiece.from(it.source.slot),it.cost<=gold,it.target.rarity)
        }
        else -> offers.map{ Pick(TablePiece.from(it.slot),isLoot || run.price(it)<=gold,it.rarity) }
    }

    data class Pick(val piece:TablePiece,val available:Boolean=true,val rarity:TrailRarity?=null)
    val picks:List<Pick> get()=stock

    fun matches(run:TrailRun):Boolean =
        run.node===room && run.gold==gold && run.hp==hp && run.offers==offers &&
        run.build===build && run.robbed==free && !run.robbery &&
        (run.stage==TrailStage.NODE && !requireNotNull(room).isFight || isLoot && run.stage==TrailStage.REWARD)

    fun resolve(run:TrailRun,index:Int){
        if(!matches(run) || picks.getOrNull(index)?.available!=true)return
        when(kind){
            TrailKind.FORGE -> run.forge(index)
            TrailKind.REST,TrailKind.EVENT -> run.decide(index)
            TrailKind.CACHE,TrailKind.SHOP -> run.take(index)
            else -> Unit
        }
    }
}
