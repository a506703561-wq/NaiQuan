package dev.naiquan

/** Signed changes, applied once by the run after a choice is confirmed. */
internal data class TrailOption(
    val name:String, val coins:Int=0, val health:Int=0,
    val gift:TrailSlot?=null, val random:Boolean=false,
    val commission:Boolean=false,
    val fit:Int=0, val parcel:SetParcel?=null
) {
    init {
        require(gift==null || !random)
        require(!commission || gift==null && !random)
        require(fit in 0..2 && (fit==0 || !commission && gift==null && !random))
    }

    fun available(hp:Int,gold:Int,maxHp:Int=Int.MAX_VALUE):Boolean =
        blockedReason(hp,gold,maxHp).isEmpty()

    // The healing is applied before equipping the reward. A paid meal with
    // an item is still useful at full health, but pure treatment is not.
    fun blockedReason(hp:Int,gold:Int,maxHp:Int):String = when {
        hp<=0 || health<=-hp -> "生命不足"
        coins<0 && health>0 && hp>=maxHp && !hasGift && !commission && fit==0 -> "生命已满"
        gold<0 || coins < -gold -> "金币不足"
        else -> ""
    }

    private fun signed(n:Int)=if(n>0)"+$n" else n.toString()
    val hasGift get()=gift!=null || random
    private fun changes(heal:Int)=buildList {
        // The price comes first, even when paying in health.
        if(coins<0)add("金币${signed(coins)}")
        if(health<0)add("生命${signed(health)}")
        if(coins>0)add("金币${signed(coins)}")
        if(health>0)add(if(heal==0)"生命已满" else "生命${signed(heal)}")
    }
    private fun withReward(reward:String?,heal:Int=health)=(changes(heal)+listOfNotNull(reward)).joinToString(" · ")
    private val reward=when {
        parcel!=null -> parcel.title
        fit==2 -> "补套至多两件"
        fit==1 -> "免费补一件"
        gift!=null -> "随机${gift.label}×1"
        random -> "随机装备或祝福、藏品×1"
        commission -> "达标后免费改造"
        else -> null
    }
    val detail=withReward(reward)
    fun preview(item:TrailItem?,hp:Int=0,maxHp:Int=Int.MAX_VALUE):String {
        val heal=minOf(health,(maxHp-hp).coerceAtLeast(0))
        if(!hasGift && heal==health)return detail
        return withReward(if(hasGift)item?.title ?: "折合8金" else reward,heal)
    }
}

internal data class TrailEvent(val title:String,val story:String,val options:List<TrailOption>)

/** TrailMap deals these cards without replacement. Rendering the same room or
 * restoring its save must never draw again or advance the equipment RNG. */
internal object TrailEvents {
    private fun card(title:String,story:String,a:TrailOption,b:TrailOption) =
        TrailEvent(title,story,listOf(a,b))

    // Frozen legacy deck. Its length is part of the v1/v2 seed-to-map contract.
    val all:List<TrailEvent> = listOf(
        card("沙包漏了","本体奶蛙越练越矮。原来沙子漏了一地，脚都被埋住了。",
            TrailOption("帮忙铲沙",health=-10,gift=TrailSlot.GLOVE),
            TrailOption("缝好破洞",coins=5)),
        card("湖上的半片壳","蛋形奶蛙一翻身，把一条小船顶翻了。原来那是它的旧壳。",
            TrailOption("打磨成护甲",gift=TrailSlot.ARMOR),
            TrailOption("改成游船出租",coins=10)),
        card("第十三声钟","盘卷奶蛙睡在钟摆上，打个呼噜就多响一声。守钟人正发愁。",
            TrailOption("替它值夜",health=-9,coins=13),
            TrailOption("叫醒它领赏",coins=4)),
        card("两碗热汤","四足奶蛙叼着外卖单，正等一位能腾出双手端碗的搭档。",
            TrailOption("分一半跑腿费",coins=6),
            TrailOption("用热汤抵账",health=20)),
        card("影子罢工","比心奶蛙的影子不肯加班，舞池正缺一个会踩拍子的替身。",
            TrailOption("跳到谢幕",health=-8,gift=TrailSlot.BOON),
            TrailOption("坐台下打拍子",health=8,coins=3)),
        card("太鼓的肚子","红蛙敲开旧鼓，里面躺着一对腕带。鼓店老板说只收修理费。",
            TrailOption("付钱拿配件",coins=-4,gift=TrailSlot.GLOVE),
            TrailOption("帮老板修鼓",coins=6)),
        card("白昼的星星","日食广场暗了下来。奶龙在发光的小摊前收票，一人限换一次。",
            TrailOption("换纪念章",gift=TrailSlot.CHARM),
            TrailOption("换餐盒和零钱",health=16,coins=2)),
        card("一人一朵云","天使奶蛙推来两朵云。一朵掉出彩纸，另一朵睡得直打呼噜。",
            TrailOption("抖出云中奖品",random=true),
            TrailOption("钻进云里午睡",health=24)),
        card("明天的底片","温柔奶蛙洗出一张明天的照片。照片里的你正举着奖杯。",
            TrailOption("留个好兆头",gift=TrailSlot.BOON),
            TrailOption("卖给拳馆小报",coins=9)),
        card("打捞队招人","蓝蛙把漩涡拧成一根水柱。柱顶托着铁箱，柱脚撒满零钱。",
            TrailOption("租梯子开箱",coins=-3,random=true),
            TrailOption("捡走零钱",coins=5)),
        card("黏住的兑换券","紫蛙把两张兑换券背对背粘牢了。撕开哪一面，另一面就作废。",
            TrailOption("兑拳套配件",gift=TrailSlot.GLOVE),
            TrailOption("兑护甲",gift=TrailSlot.ARMOR)),
        card("拥抱服务站","抱抱蛙给每位路人两种服务。一是抱你，二是替你试穿护甲。",
            TrailOption("接个大拥抱",health=18),
            TrailOption("按试穿价买甲",coins=-3,gift=TrailSlot.ARMOR)),
        card("最后一位客人","奶蛙把队伍弯成了圆。你绕了三圈，才发现自己排在自己身后。",
            TrailOption("买尾号福袋",coins=-2,random=true),
            TrailOption("替它理顺队伍",coins=7)),
        card("饼裂得正好","奶蛙烤的饼刚一出炉就碎成了八块。它说这是给全队的分量。",
            TrailOption("尝两块",health=13),
            TrailOption("包下整炉",coins=-6,health=37)),
        card("返场费","奶蛙唱一句，山谷就跟着唱一句。它托你给山谷送返场费。",
            TrailOption("跑一趟山路",health=-7,coins=7,gift=TrailSlot.CHARM),
            TrailOption("在谷口收门票",coins=8)),
        card("没有对手的擂台","山巅擂台上只有一双脚印。教练说，今天的对手是昨天的你。",
            TrailOption("重练最后一局",health=-13,gift=TrailSlot.BOON),
            TrailOption("坐下复盘",health=15)),
        card("倒着开的柜门","拳馆的寄存柜从背面打开了。一边是开光的护符，一边是上好的签纸。",
            TrailOption("领一件护符",gift=TrailSlot.CHARM),
            TrailOption("抽一支上签",gift=TrailSlot.BOON)),
        card("霓虹街急件","比心奶蛙把灯牌寄给了隔壁街。收件人却写着月亮。",
            TrailOption("送上最高的楼",health=-14,coins=16),
            TrailOption("退回换谢礼",random=true)),
        card("打烊前的三分钟","护具铺要关门了。师傅还能赶制一副护甲，或教你一道护身诀。",
            TrailOption("加急做甲",coins=-5,gift=TrailSlot.ARMOR),
            TrailOption("跟师傅学口诀",gift=TrailSlot.BOON)),
        card("失物认领处","柜台上有两只纸袋。轻的叮当响，重的袋口露出一截拳套带。",
            TrailOption("取轻袋",gift=TrailSlot.CHARM),
            TrailOption("取重袋",gift=TrailSlot.GLOVE)),
        card("镜里的陪练","镜子里那只奶蛙先眨了眼。它想借你的倒影参加一场表演赛。",
            TrailOption("借它打一场",health=-12,coins=5,gift=TrailSlot.GLOVE),
            TrailOption("合影留念",gift=TrailSlot.CHARM)),
        card("雨棚下的旧摊","暴雨淋湿了旧摊的招牌。老板说，剩下的货连他自己都认不出了。",
            TrailOption("帮忙收摊",coins=4,health=6),
            TrailOption("买个密封包",coins=-4,random=true)),
        card("温室的巨叶","抱抱蛙捧来一片比床还大的向日葵叶子，叶脉坚韧得出奇。",
            TrailOption("搭床歇脚",health=21),
            TrailOption("编成护甲",health=-6,gift=TrailSlot.ARMOR)),
        card("弹珠台的头奖","蛋形奶蛙卡在头奖出口。它说把它推出来，头奖就归你。",
            TrailOption("使劲推一把",health=-11,random=true),
            TrailOption("找店主领谢礼",coins=6)),
        card("逆风邮局","天使奶蛙扇了三天风，把寄出去的信全吹回来了。信封上贴满金箔。",
            TrailOption("收下金箔",coins=7),
            TrailOption("补邮资换祝福",coins=-4,gift=TrailSlot.BOON)),
        card("拳套缝纫课","本体奶蛙的指头太圆，一根针穿了半天。你接过了线头。",
            TrailOption("学做拳套配件",gift=TrailSlot.GLOVE),
            TrailOption("接下整批订单",health=-6,coins=12)),
        card("漏拍的合照","照相馆墙上有张集体照，正中空了一个人形。温柔奶蛙朝你招手。",
            TrailOption("站进照片里",gift=TrailSlot.BOON),
            TrailOption("付费洗张特写",coins=-4,gift=TrailSlot.CHARM)),
        card("旧桥两头","四足奶蛙趴在桥中央等你。桥这头有热饭，那头挂着它珍藏的小铃铛。",
            TrailOption("喝口热粥",health=17),
            TrailOption("过桥取铃铛",health=-5,gift=TrailSlot.CHARM)),
        card("高塔的滑道","盘卷奶蛙把旋梯磨成了滑道。下楼只要三秒，搬货上楼得跑半天。",
            TrailOption("滑下去抽奖",random=true),
            TrailOption("搬货换甲和钱",health=-15,coins=7,gift=TrailSlot.ARMOR)),
        card("收拳后的早餐","铃响了，裁判却端上两份早餐。今天是拳馆开张纪念日。",
            TrailOption("领热奶和红包",health=12,coins=5),
            TrailOption("买冠军套餐",coins=-7,health=22,gift=TrailSlot.BOON))
    )

    operator fun get(roll:Int):TrailEvent = all[Math.floorMod(roll,all.size)]

    // Append only. Choosing the card does not consume the RNG used by its loot.
    val modern = all + listOf(
        card("摇响的茶罐","泡茶蛙把罐子当沙锤。你摇了两下，茶叶底下竟然还有个暗格。",
            TrailOption("买下暗格",coins=-5,gift=TrailSlot.RELIC),
            TrailOption("泡壶热茶",health=23)),
        card("护具拍卖场","一只盾牌砸坏了拍卖槌。主持蛙看了看你的拳头，眼睛一亮。",
            TrailOption("替它落槌",health=-6,coins=6,gift=TrailSlot.ARMOR),
            TrailOption("领出场费",coins=9)),
        card("追光底片","闪光灯总慢半拍。摄影蛙请你再接一拳，好拍到那颗飞走的护齿。",
            TrailOption("补拍慢动作",health=-13,gift=TrailSlot.RELIC),
            TrailOption("卖旧底片",coins=4,health=7)),
        card("蛙王的金币","蛙王赏你一枚巨币。扛回去可以找零，滚下山只能卖给轮胎店。",
            TrailOption("负重回城",health=-20,coins=21),
            TrailOption("就地滚走",coins=6)),
        card("一瓶两用","药师蛙把膏药和护符装进同一只瓶子。瓶口太小，得付钱敲开。",
            TrailOption("买下整瓶",coins=-8,health=18,gift=TrailSlot.CHARM),
            TrailOption("涂点样品",health=12)),
        card("能吃的奖牌","冠军咬了口自己的金牌，露出巧克力夹心。他问你要不要交换。",
            TrailOption("收下纪念章",gift=TrailSlot.RELIC),
            TrailOption("分巧克力",health=16,coins=4)),
        card("渔网里的古董","蓝蛙收起一网旧货。一尾金鱼咬住网兜，正等人帮它脱困。",
            TrailOption("剪网赔渔夫",coins=-6,gift=TrailSlot.RELIC,health=8),
            TrailOption("徒手解网",coins=7)),
        card("最后一面鼓","庆典散场了，鼓手蛙把最后一首曲子留给了独自练拳的人。",
            TrailOption("跟拍打到底",health=-9,gift=TrailSlot.BOON,coins=4),
            TrailOption("带走鼓皮",gift=TrailSlot.ARMOR)),
        card("云上寄存处","云朵打开寄存格，飘出一对拳带和一团落了灰的愿望。",
            TrailOption("带走拳带",gift=TrailSlot.GLOVE,health=6),
            TrailOption("吹散灰尘",gift=TrailSlot.BOON)),
        card("急救箱的锁","护士蛙弄丢了钥匙。你可以撬开锁救急，也能花钱请锁匠来。",
            TrailOption("保留完整药箱",coins=-9,health=26,gift=TrailSlot.RELIC),
            TrailOption("撬锁拿绷带",health=18)),
        card("包裹到付","一个发烫的包裹寄到了你手上。快递蛙说，里面的东西还在长大。",
            TrailOption("垫付邮资",coins=-3,health=11,random=true),
            TrailOption("送还寄件人",coins=7)),
        card("拳馆月票","售票蛙忘了盖日期。你能拿月票换一件收藏，或者一直练到打烊。",
            TrailOption("换限量藏品",gift=TrailSlot.RELIC),
            TrailOption("留下对练",health=-8,coins=9,gift=TrailSlot.BOON))
    )

    val trial = card("拳馆的试锤单","铁匠招试拳员。下场战斗两次完美闪避后反击，本章改造免费。",
        TrailOption("接下委托",coins=1,commission=true),
        TrailOption("帮忙贴招工单",coins=4))

    // Keep these out of the shuffled deck. Its size determines every saved roll.
    val fittings = listOf(
        card("裁缝蛙的补套铺","本局集齐同套 2 / 5 件就有加成，换下仍保留。按件付钱或挑现货。",
            TrailOption("付钱补套",coins=-10,fit=2),
            TrailOption("领取现货",fit=1)),
        card("影子蛙的试装间","同套不同部件累计到 2 / 5 件就能激活。用生命补件或拿试穿品。",
            TrailOption("卖力补套",health=-16,fit=2),
            TrailOption("带走试穿品",fit=1))
    )

    /** The contract replaces one chapter's entry card on a playable route.
     * Reading the map early or loading a save must show the same offer. */
    fun onMap(map:TrailMap,node:TrailNode,rank:Int):TrailEvent {
        if(rank<0)return this[node.roll]
        if(node.depth % TrailMap.CHAPTER_SIZE == 0){
            val order=eligibleEntry(map)
            if(order==node)return trial
            // Each ranked route gets a reachable fitting after the first gate.
            // Reserve the commission first, then pick one remaining entry.
            if(map.expandedStock && node.depth>0 && node.kind==TrailKind.EVENT){
                val start=TrailMap.CHAPTER_SIZE
                val preferred=if(((map.seed xor (map.seed ushr 11)) and 1)==0)start else 2*start
                val chosen=if(order?.depth==preferred)TrailMap.DEPTHS-preferred else preferred
                if(node.depth==chosen)return fittings[node.roll and 1]
            }
        }
        return modern[Math.floorMod(node.roll,modern.size)]
    }

    private fun eligibleEntry(map:TrailMap):TrailNode? {
        val chapters=TrailMap.DEPTHS / TrailMap.CHAPTER_SIZE
        val start=Math.floorMod(map.seed xor (map.seed ushr 16),chapters)
        repeat(chapters){offset->
            val depth=(start+offset)%chapters*TrailMap.CHAPTER_SIZE
            val card=map.row(depth).firstOrNull { it.kind==TrailKind.EVENT } ?: return@repeat
            val reachable=map.choices(depth+1,card.lane).any { fight->
                fight.isFight && map.choices(depth+2,fight.lane).any { fork->
                    map.choices(depth+3,fork.lane).any { it.kind==TrailKind.FORGE }
                }
            }
            if(reachable)return card
        }
        return null
    }
}
