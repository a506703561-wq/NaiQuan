package dev.naiquan

import kotlin.math.ceil
import kotlin.math.roundToInt
import kotlin.random.Random

internal enum class TrailBoss(val label:String,val level:Int,val tip:String){
    ORBIT("五条悟蛙",20,"交替打胸腹，半血时上下分体"),
    RIFT("宿傩蛙",19,"闪避清裂痕，打断减少一层"),
    ECHO("乙骨蛙",16,"换拳破解模仿，提防里香追击")
}

internal enum class MasterCause(val line:String,val voice:Int){
    NONE("",0),
    PUNCH("行，打烊！咱俩单聊。",3),
    ESCAPE("拿我的货想跑？先过我这关！",5),
    THROW("敢砸我的店？看拳！",6)
}

internal enum class TrailStage { START, MAP, NODE, REWARD, LOST, CLEAR }
internal enum class TrailDifficulty(val label:String,val tip:String){
    NORMAL("常规远征","标准攻防 · 逐站整备，击败终点首领"),
    CRISIS("危机远征","敌血 +20% · 伤害 +25% · 精英带盾 · 每胜多 3 金")
}

/** Immutable entry ticket. No live equipment changes and no rewards on retries. */
class TrailMatch internal constructor(
    internal val node:TrailNode, internal val build:TrailBuild,
    val hp:Int, val cycle:Int, val seed:Int=node.roll,
    internal val difficulty:TrailDifficulty=TrailDifficulty.NORMAL,
    internal val rank:Int=-1,
    internal val master:Boolean=false,
    internal val affixes:TrailAffixes=TrailAffixes.forNode(rank,node,master=master),
    internal val stats:RogueStats=build.stats(0)
){
    internal val boss=node.boss
    internal val glove=build.progression?.glove ?: SoulGlove.PRACTICE
    internal val perk=build.progression?.perk ?: SoulPerk.NONE
    val title=if(master)"蛙大师" else boss?.label ?: Campaign[node.level].name
    private val chapter=node.depth/5
    private val elite=node.kind==TrailKind.ELITE
    private val crisis=difficulty==TrailDifficulty.CRISIS
    val foeShield=if(rank>=0)affixes.shield else if(!crisis)0f else if(boss!=null)65f else if(elite)30f+chapter*6f else 0f
    val maxEnemyHp:Float=run{
        val health=when{
            boss!=null -> 350+chapter*115
            elite -> 215+chapter*78
            else -> 130+chapter*65
        }
        (health*(if(rank>=0)affixes.hpScale else if(crisis)1.2f else 1f)).roundToInt().toFloat()
    }
    val enemyScale=((if(boss!=null)1.06f else if(elite).98f else .83f)+.085f*chapter)*(if(rank>=0)affixes.damageScale else if(crisis)1.25f else 1f)
}

/** One slot, saved only on a decision or settlement. Recreate the graph from
 * its seed and the committed path. Shop stock and draft order are explicit. */
internal class TrailRun(saved:String?=null, private val store:(String)->Unit={}){
    // The wallet and route share one atomic preferences value. Preserve the legacy
    // byte format until the first profile mutation or ranked departure.
    private var versioned=saved?.startsWith("v3|")==true
    private val header=if(versioned)saved!!.split('|',limit=5) else emptyList()
    val soul=SoulBook.decode(header.getOrNull(1).orEmpty())
    private var runId=header.getOrNull(2)?.toLongOrNull()?.coerceAtLeast(0) ?: 0L
    var rank=-1;private set
    val legacy get()=rank<0
    // Pin the draft, forge and event pools for the lifetime of a seeded run.
    var expandedStock=false;private set
    var loadout:RogueLoadout?=null;private set
    var soulReward=0;private set
    var bonusWins=0;private set
    var seekUsed=false;private set
    var receiptUsed=false;private set
    var freeRefresh=false;private set
    var earnedRefresh=false;private set
    var breaks=0;private set
    var commission=TrailCommission.NONE;private set
    var warnings=0;private set
    var robbed=false;private set
    var provocation=MasterCause.NONE;private set
    val robbery get()=provocation!=MasterCause.NONE && !robbed && stage==TrailStage.NODE
    val trial get()=map.trial(depth,path)
    val restHeal get()=if(trial==TrailTrial.FAMINE)15 else 35
    val forgeOffers get()=TrailWorkshop.offers(this)
    val stats get()=build.stats(gold)
    fun affixes(n:TrailNode)=map.affixes(n,path)
    val winHeal get()=6+build.healAfter
    fun winGold(n:TrailNode):Int {
        val gloveBonus=if(loadout?.glove==SoulGlove.GOLD && bonusWins<2 && n.kind==TrailKind.FIGHT)2 else 0
        val extra=if(legacy && difficulty==TrailDifficulty.CRISIS)3 else if(loadout?.perk==SoulPerk.LUCK)1 else 0
        return (if(n.kind==TrailKind.ELITE)12 else 7)+build.goldAfter+gloveBonus+extra
    }
    fun saveSoul(){
        versioned=true
        store(snapshot())
    }
    var stage=TrailStage.START;private set
    var seed=0;private set
    var cycle=0;private set
    var depth=0;private set
    var hp=100;private set
    var gold=0;private set
    var wins=0;private set
    var score=0;private set
    private var creditedTicket:TrailMatch?=null
    private var creditedScore=0
    var bestWins=0;private set
    var difficulty=TrailDifficulty.NORMAL;private set
    private var trophies=0
    private fun badge(d:TrailDifficulty,boss:TrailBoss)=1 shl (d.ordinal*TrailBoss.entries.size+boss.ordinal)
    fun cleared(difficulty:TrailDifficulty,boss:TrailBoss)=trophies and badge(difficulty,boss)!=0
    // Both save formats already store every boss/difficulty pair. Never derive
    // access from the selected route, a shared campaign level or total wins.
    fun unlocked(boss:TrailBoss)=soul.unlocked(boss) || TrailDifficulty.entries.any{cleared(it,boss)}
    var message="";private set
    private val path=mutableListOf<Int>()
    val history:List<Int> get()=path
    val lane:Int get()=path.lastOrNull() ?: -1
    var map=TrailMap(seed,cycle);private set
    val choices get()=map.choices(depth,lane)
    var node:TrailNode?=null;private set
    // Bypass repeated catalogue scans while viewing the same room. Changing
    // gear invalidates both the physical tray and the preview together.
    private var previewRoom:TrailNode?=null
    private var previewBuild:TrailBuild?=null
    private var previewCard:TrailEvent?=null
    fun previewEvent(room:TrailNode):TrailEvent {
        if(room===previewRoom && build===previewBuild)return requireNotNull(previewCard)
        val card=TrailFitting.resolve(TrailEvents.onMap(map,room,rank),build,bag,room.roll)
        previewRoom=room
        previewBuild=build
        previewCard=card
        return card
    }
    val event get()=node?.takeIf{it.kind==TrailKind.EVENT}?.let(::previewEvent)
    private val stock=mutableListOf<TrailItem>()
    val offers:List<TrailItem> get()=stock
    var refreshed=false;private set
    val refreshCost get()=if(freeRefresh && stage==TrailStage.REWARD)0 else 6
    private val inventory=mutableListOf<TrailItem>()
    val bag:List<TrailItem> get()=inventory
    private val worn=linkedSetOf<TrailItem>()
    val active:Set<TrailItem> get()=worn
    var build=TrailBuild(emptySet());private set
    var match:TrailMatch?=null;private set
    fun armed(slot:TrailSlot)=worn.firstOrNull{it.slot==slot}
    fun price(item:TrailItem):Int {
        if(robbed)return 0
        val discount=build.discount+if(loadout?.perk==SoulPerk.SHOP)1 else 0
        return (item.price-discount+(if(trial==TrailTrial.TARIFF)4 else 0)).coerceAtLeast(1)
    }
    init {
        // Verify profile facts before reconstructing a possibly invalid path.
        val raw=if(versioned)header.getOrNull(4) else saved
        if(!raw.isNullOrBlank()){
            val fields=raw.split('|',limit=12)
            if(fields.first() in setOf("v1","v2")){
                trophies=fields.getOrNull(10)?.toIntOrNull()?.takeIf{it in 0..63} ?: 0
                bestWins=fields.getOrNull(9)?.toIntOrNull()?.takeIf{it>=0} ?: 0
            }
            if(runCatching{
                val forged=if(versioned)restoreRunFields(header[3]) else emptySet()
                restore(raw,forged)
            }.isFailure){
                reset()
                message="上次远征无法恢复，请重新选择行装"
            }
        }
    }

    private fun clearChapter(){
        bonusWins=0;seekUsed=false;freeRefresh=false;earnedRefresh=false
        commission=TrailCommission.NONE
    }
    private fun clearStore(){
        warnings=0;robbed=false;receiptUsed=false;provocation=MasterCause.NONE
    }
    private fun reset(){
        rank=-1;loadout=null;soulReward=0;breaks=0;expandedStock=false
        difficulty=TrailDifficulty.NORMAL
        clearChapter();clearStore()
        creditedTicket=null;creditedScore=0
        seed=0;cycle=0;depth=0;hp=100;gold=0;score=0;wins=0
        node=null;path.clear();stock.clear();inventory.clear();worn.clear();map=TrailMap(0,0)
        refreshed=false
        stage=TrailStage.START;message="";match=null;build=TrailBuild(emptySet())
    }
    // Read-only ticket for warming the current loadout. It must never replace
    // the committed match, trigger a robbery or consume a shop action.
    internal fun shopPreview():TrailMatch? {
        if(legacy || robbed || node?.kind!=TrailKind.SHOP || stage!=TrailStage.NODE)return null
        return if(robbery)match else entry(master=true)
    }
    private fun entry(master:Boolean=robbery):TrailMatch? {
        val room=node ?: return null
        if(stage!=TrailStage.NODE || !room.isFight && !master)return null
        val enemy=if(master)room.copy(kind=TrailKind.ELITE,level=5) else room
        val traits=if(master)TrailAffixes.forNode(rank,enemy,master=true) else affixes(room)
        return TrailMatch(enemy,build,hp,cycle,difficulty=difficulty,rank=rank,
            master=master,affixes=traits,stats=stats)
    }
    private fun commit(note:String){
        message=note
        match=entry()
        store(snapshot())
    }
    fun abandon(){
        if(robbery){
            refreshed=false;stage=TrailStage.LOST
            commit("认输 · 抢店失败")
        }else{
            reset();commit("")
        }
    }
    fun begin(kit:Int,rank:Int,seed:Int=Random.nextInt()){
        if(stage !in listOf(TrailStage.START,TrailStage.LOST,TrailStage.CLEAR) ||
           kit !in TrailKits.kits.indices || rank !in 0..soul.maxRank)return
        reset()
        versioned=true;runId++;expandedStock=true
        this.seed=seed;this.rank=rank
        val frozen=RogueLoadout(soul.glove,soul.perk,soul.level(0),soul.level(1),soul.level(2))
        loadout=frozen
        build=TrailBuild(emptySet(),frozen)
        map=TrailMap(seed,0,rank,expandedStock)
        gold=12+frozen.wealth
        for(item in TrailKits.kits[kit])wear(item)
        hp=build.maxHp
        stage=TrailStage.MAP
        commit("难度 $rank · "+frozen.glove.label+" · "+TrailKits.labels[kit])
    }
    // Old saves and compatibility fixtures still use the original two rulesets.
    fun start(kit:Int,seed:Int=Random.nextInt(),difficulty:TrailDifficulty=TrailDifficulty.NORMAL){
        if(stage!=TrailStage.START && stage!=TrailStage.LOST || kit !in TrailKits.kits.indices)return
        reset()
        this.seed=seed
        this.difficulty=difficulty
        map=TrailMap(seed,0)
        gold=12
        for(item in TrailKits.kits[kit])wear(item)
        hp=build.maxHp
        stage=TrailStage.MAP
        commit("带上${TrailKits.labels[kit]} · 选择第一站")
    }
    private fun wear(item:TrailItem){
        if(item !in inventory)inventory.add(item)
        val old=build.maxHp
        build=build.preview(item)
        worn.clear()
        worn.addAll(build.items)
        // Equipment can raise the ceiling. Swapping back and forth is not healing.
        if(old!=build.maxHp)hp=hp.coerceAtMost(build.maxHp)
    }
    fun canEquip(item:TrailItem):Boolean {
        if(robbery || item !in inventory || stage !in listOf(TrailStage.MAP,TrailStage.NODE,TrailStage.CLEAR,TrailStage.REWARD))return false
        if(legacy)return item.slot!=TrailSlot.BOON && item !in worn
        return item !in worn || item.slot==TrailSlot.BOON || item.slot==TrailSlot.RELIC
    }
    fun equip(item:TrailItem){
        if(!canEquip(item))return
        if(item in worn){
            worn.remove(item);build=build.remove(item);hp=minOf(hp,build.maxHp)
            commit("已停用 "+item.title)
        }else{
            wear(item)
            commit("已换上 "+item.title)
        }
    }
    fun forge(index:Int){
        if(stage!=TrailStage.NODE || node?.kind!=TrailKind.FORGE)return
        val offer=forgeOffers.getOrNull(index) ?: return
        if(offer.cost !in 0..gold || offer.source !in worn || offer.target in inventory)return
        gold-=offer.cost
        inventory.remove(offer.source)
        wear(offer.target)
        commission=TrailCommission.NONE
        advance(offer.source.title+" → "+offer.target.title)
    }
    fun hitMaster(){
        if(legacy || stage!=TrailStage.NODE || node?.kind!=TrailKind.SHOP || robbed || robbery)return
        warnings++
        if(warnings==3)provocation=MasterCause.PUNCH
        commit(when(warnings){
            1 -> "客官，砍价用嘴，别砍我啊！"
            2 -> "别作死！再打一拳就开战！限时打倒我，全店白送。打不倒，你这局就完了！"
            else -> provocation.line
        })
    }
    // Trigger only on a tracked gesture involving unpaid stock. This transition
    // is persisted before the first frame of the merchant's reaction.
    fun provokeMaster(thrown:Boolean){
        if(legacy || stage!=TrailStage.NODE || node?.kind!=TrailKind.SHOP ||
           stock.isEmpty() || robbery || robbed)return
        provocation=if(thrown)MasterCause.THROW else MasterCause.ESCAPE
        commit(provocation.line)
    }
    fun select(lane:Int){
        if(stage!=TrailStage.MAP)return
        val n=choices.firstOrNull{it.lane==lane} ?: return
        node=n;stage=TrailStage.NODE
        when(n.kind){
            TrailKind.SHOP->draft(n,4,false)
            TrailKind.CACHE->{
                val seek=loadout?.glove==SoulGlove.SEEK && !seekUsed
                draft(n,if(seek)4 else 3,true)
                if(seek)seekUsed=true
            }
            else->stock.clear()
        }
        if(n.kind==TrailKind.CACHE && stock.isEmpty())return convert()
        commit("")
    }
    // Keep the first offer useful after the third blessing fills its slot.
    // The next distinct blessing is still a set piece even if it replaces one.
    private fun boonRank(item:TrailItem):Int {
        val n=build.count(item.set)
        val partner=TrailLink.entries.first { it.includes(item.set) }
        val other=if(partner.first==item.set)partner.second else partner.first
        return when {
            n==TrailSet.FULL-1 -> 6
            n==1 && build.count(other)>=TrailSet.PAIR -> 5
            n==1 || n==TrailSet.FULL-2 -> 4
            n==2 || n==0 && build.count(other)>=TrailSet.PAIR -> 3
            n==0 -> 2
            else -> 1
        }
    }
    private val catalogue get()=when {
        legacy -> TrailItem.classic
        !expandedStock -> TrailItem.ranked180
        else -> TrailItem.entries
    }
    fun lastOfferTag(index:Int):String {
        val item=stock.getOrNull(index) ?: return ""
        return when{
            legacy -> ""
            item.slot==TrailSlot.RELIC -> "藏品"
            build.count(item.set)==0 -> "转型"
            build.count(item.set)<TrailSet.FULL && item !in build.collected -> "补套"
            else -> "换装"
        }
    }
    // A forge consumes the physical item, not its school credit. Do not offer
    // that item as a new discovery or reroll it back into the same school.
    private fun discovered(item:TrailItem)=item in build.collected || item in inventory
    private fun draft(n:TrailNode,count:Int,premium:Boolean,exclude:Set<TrailItem> = emptySet()){
        val rng=Random(n.roll xor (if(exclude.isEmpty())0x28f541 else 0x2c5512))
        stock.clear()
        val available=catalogue.filterNot{discovered(it) || it in exclude}.toMutableList()
        repeat(count){
            if(available.isEmpty())return
            val roll=rng.nextInt(100)
            val grade=when{
                roll < (if(premium)23 else 7)+depth/2 -> 2
                roll < (if(premium)72 else 39)+depth -> 1
                else -> 0
            }
            // Leave one affordable option in a shop, including its last
            // unsold slot. The rest remain random across schools and slots.
            val affordable=n.kind==TrailKind.SHOP && it==count-1 && stock.none{price(it)<=gold}
            val pool=if(affordable) available.filter{price(it)<=gold}.ifEmpty{available} else available
            val candidates=if(!legacy && it==1){
                // A second school can challenge the current one. The first slot
                // still helps the current combo, the third answers a local need.
                pool.filter{item->item.slot!=TrailSlot.RELIC && build.count(item.set)==0 &&
                    stock.none{offered->offered.set==item.set}}.ifEmpty{pool}
            }else if(!legacy && it==2){
                val need=when{
                    hp*2<build.maxHp -> setOf(TrailItem.HEART,TrailItem.RAMPART,TrailItem.LAST_STAND,
                        TrailItem.IRON_TOKEN,TrailItem.KEY,TrailItem.GIANT,TrailItem.PROVISION,
                        TrailItem.PHOENIX,TrailItem.LUNCHBOX,TrailItem.ASH)
                    gold>=20 -> setOf(TrailItem.SAVER,TrailItem.PIGGY_BANK,TrailItem.RECEIPT,TrailItem.GILT_FANG)
                    gold<8 -> setOf(TrailItem.COIN,TrailItem.TIPS,TrailItem.BARGAIN,TrailItem.BADGE,
                        TrailItem.EMPTY_PURSE,TrailItem.LUNCHBOX)
                    else -> emptySet()
                }
                pool.filter{item->item in need}.ifEmpty{pool.filter{item->item.slot==TrailSlot.RELIC}}.ifEmpty{pool}
            }else if(it==0) {
                // A school can have all four blessings and no gear. Offer
                // the final equipment piece when no more blessings can help.
                val boons=pool.filter{it.slot==TrailSlot.BOON}
                val finish=pool.filter{it.slot!=TrailSlot.RELIC && build.count(it.set)==TrailSet.FULL-1}
                val top=boons.maxOfOrNull(::boonRank)
                finish.filter{it.slot==TrailSlot.BOON}.ifEmpty{finish}
                    .ifEmpty{boons.filter{boonRank(it)==top}}.ifEmpty{pool}
            } else {
                val varied=pool.filter{item->stock.none{it.slot==item.slot}}.ifEmpty{pool}
                if(it==1) varied.filter{it.slot!=TrailSlot.BOON && armed(it.slot)==null}.ifEmpty{varied}
                else varied
            }
            val chosen=candidates.filter{it.rarity.ordinal==grade}.ifEmpty{candidates}.random(rng)
            stock.add(chosen);available.remove(chosen)
        }
    }
    private val offerRoom get()=stage==TrailStage.REWARD || stage==TrailStage.NODE &&
        (node?.kind==TrailKind.SHOP || node?.kind==TrailKind.CACHE)
    val canRefresh:Boolean get(){
        if(robbery || robbed || trial==TrailTrial.LOCK && refreshCost>0 || !offerRoom || refreshed || gold<refreshCost || stock.isEmpty())return false
        val spare=catalogue.filter{!discovered(it) && it !in stock}
        return spare.size>=stock.size && (node?.kind!=TrailKind.SHOP || spare.any{price(it)<=gold-refreshCost})
    }
    fun refresh(){
        val n=node ?: return
        if(!canRefresh)return
        val previous=stock.toSet()
        val cost=refreshCost
        gold-=cost
        if(cost==0)freeRefresh=false
        refreshed=true
        draft(n,previous.size,n.kind==TrailKind.CACHE || n.kind==TrailKind.ELITE,previous)
        commit("换了一批 · 金币 −$cost")
    }
    private fun addHp(amount:Int){hp=(hp+amount).coerceIn(1,build.maxHp)}
    fun giftPreview(slot:TrailSlot?):TrailItem? {
        val n=node ?: return null
        if(stage!=TrailStage.NODE || n.kind !in listOf(TrailKind.EVENT,TrailKind.REST))return null
        return catalogue.filter{!discovered(it) && (slot==null || it.slot==slot)}
            .randomOrNull(Random(n.roll xor 0x74565))
    }
    private fun gift(slot:TrailSlot?):String{
        val item=giftPreview(slot)
        if(item==null){gold+=8;return "已集齐 · 折合 8 金"}
        wear(item)
        return if(slot==TrailSlot.BOON || item.slot==TrailSlot.BOON)"获得${item.title}" else "装备${item.title}"
    }
    fun decide(index:Int){
        if(stage!=TrailStage.NODE)return
        val n=node ?: return
        when(n.kind){
            TrailKind.REST->when(index){
                0->{val before=hp;addHp(restHeal);advance("休整 · 恢复 ${hp-before} 生命")}
                1->if(hp<build.maxHp && gold>=8){gold-=8;hp=build.maxHp;advance("花费 8 金 · 生命已回满")}
                2->if(hp>12){hp-=12;advance("生命 −12 · "+gift(TrailSlot.BOON))}
            }
            TrailKind.EVENT->{
                val option=event?.options?.getOrNull(index) ?: return
                if(!option.available(hp,gold,build.maxHp))return
                if(option.commission)commission=TrailCommission.PENDING
                gold+=option.coins
                val before=hp
                addHp(option.health)
                fun signed(n:Int)=if(n>=0)"+$n" else n.toString()
                val report=buildList{
                    if(option.coins!=0)add("金币 "+signed(option.coins))
                    if(option.health!=0)add(if(hp==before)"生命已满" else "生命 "+signed(hp-before))
                    if(option.hasGift)add(gift(option.gift))
                    option.parcel?.let{parcel->
                        // A multi-piece swap only clips HP at its final ceiling.
                        val paidHp=hp
                        parcel.items.forEach(::wear)
                        hp=minOf(paidHp,build.maxHp)
                        add(parcel.title)
                        add(parcel.items.joinToString("、"){it.title})
                    }
                }
                advance(report.joinToString(" · ").ifEmpty{option.name})
            }
            else->Unit
        }
    }
    fun take(index:Int){
        val n=node ?: return
        if(robbery)return
        val item=stock.getOrNull(index) ?: return
        val shop=stage==TrailStage.NODE && n.kind==TrailKind.SHOP
        if(!shop && stage!=TrailStage.REWARD && !(stage==TrailStage.NODE && n.kind==TrailKind.CACHE))return
        if(shop){
            val cost=price(item)
            if(cost>gold)return
            gold-=cost
            if(cost>0 && !receiptUsed){
                receiptUsed=true
                addHp(build.purchaseHeal)
            }
        }
        stock.removeAt(index);wear(item)
        val note=if(item.slot==TrailSlot.BOON)"获得${item.title}" else "已装备${item.title}"
        if(shop)commit(note) else advance(note)
    }
    fun leave(){
        if(robbery)return
        if(stage==TrailStage.NODE && node?.kind==TrailKind.FORGE){
            commission=TrailCommission.NONE
            return advance("保留原装备")
        }
        if(stage==TrailStage.REWARD || stage==TrailStage.NODE && node?.kind==TrailKind.CACHE){
            gold+=5;advance("放弃战利品 · 金币 +5")
        }else if(stage==TrailStage.NODE && (node?.kind==TrailKind.SHOP || node?.kind==TrailKind.EVENT)){
            advance(if(node?.kind==TrailKind.SHOP)"离开商店" else "绕路离开")
        }
    }
    private fun convert(){gold+=8;advance("已集齐 · 金币 +8")}
    // The win is banked at KO. Only the score can still grow during the optional barrage.
    fun creditFinalHits(f:Fight){
        val ticket=creditedTicket ?: return
        if(f.trail!==ticket || !f.resolved || !f.won || f.score<=creditedScore)return
        score+=f.score-creditedScore
        creditedScore=f.score
        store(snapshot())
    }
    fun finish(f:Fight){
        val ticket=match ?: return
        if(!f.resolved || f.trail!==ticket || f.level!=ticket.node.level || f.training || stage!=TrailStage.NODE)return
        val n=ticket.node
        hp=ceil(f.hp).toInt().coerceIn(0,build.maxHp)
        score+=f.score
        creditedTicket=ticket;creditedScore=f.score
        if(!legacy){
            breaks+=f.rogueBreaks
            if(breaks>=3)soul.unlockBreak()
        }
        if(ticket.master){
            if(!f.won || f.enemyHp>0f || hp<=0){
                refreshed=false;stage=TrailStage.LOST
                commit("抢店失败 · 未能限时击倒蛙大师")
            }else{
                robbed=true
                commit("货你拿走！算盘给我留着！ · 全店免费")
            }
            return
        }
        if(!f.won){
            stage=TrailStage.LOST
            commit("止步第 ${depth+1} 层 · ${ticket.title}")
            return
        }
        wins++;bestWins=maxOf(wins,bestWins)
        if(n.boss!=null){
            if(legacy){
                trophies=trophies or badge(difficulty,n.boss)
            }else{
                soulReward=soul.clear(rank,n.boss)
            }
            if(versioned && TrailBoss.entries.all(::unlocked))soul.unlockLegend()
            val result=if(legacy)difficulty.label+"通关" else "难度 $rank 通关 · 蛙魂 +$soulReward"
            advance("击败"+n.boss.label+" · "+result)
            return
        }
        val coins=winGold(n)
        if(!legacy){
            commission=commission.afterWin(f.rogueCounters)
            if(loadout?.glove==SoulGlove.GOLD && n.kind==TrailKind.FIGHT && bonusWins<2)bonusWins++
            if(loadout?.glove==SoulGlove.LEGEND && !earnedRefresh && f.rogueFlawless){
                earnedRefresh=true;freeRefresh=true
            }
        }
        gold+=coins
        val before=hp
        addHp(winHeal)
        stage=TrailStage.REWARD
        draft(n,3,n.kind!=TrailKind.FIGHT)
        if(stock.isEmpty())return convert()
        commit("金币 +$coins · 恢复 ${hp-before} 生命")
    }
    private fun advance(note:String){
        val n=node ?: return
        refreshed=false
        path.add(n.lane);depth++;stock.clear();node=null
        clearStore()
        when(depth%TrailMap.CHAPTER_SIZE){
            0 -> clearChapter()
            3 -> if(choices.none{it.kind==TrailKind.FORGE})commission=TrailCommission.NONE
            4 -> commission=TrailCommission.NONE
        }
        stage=if(depth==TrailMap.DEPTHS)TrailStage.CLEAR else TrailStage.MAP
        commit(note)
    }

    // Enum names make unlocks stable if the catalogue is reordered.
    internal fun snapshot():String{
        fun items(values:Collection<TrailItem>)=values.joinToString(","){it.name}
        // Preserve v1 outside a refreshed draft. A resumed refreshed room
        // must keep both the committed stock and its spent refresh.
        val fields=listOf(if(refreshed)"v2" else "v1",stage.name,seed,difficulty.name,depth,hp,gold,wins,score,bestWins,trophies,
            path.joinToString(","),node?.lane ?: -1,items(inventory),items(worn),items(stock),
            message.replace('|',' '))
        val raw=(if(refreshed)fields+"refreshed" else fields).joinToString("|")
        if(!versioned)return raw
        val x=loadout
        // The bag reconstructs every other discovery, including inactive gear
        // in existing saves. Only smith-consumed IDs need a new optional field.
        val forged=build.collected.filterNot{it in inventory}.sortedBy{it.ordinal}
        val run=listOf(rank,x?.glove?.name ?: "-",x?.perk?.name ?: "-",x?.fist ?: 0,
            x?.body ?: 0,x?.wealth ?: 0,soulReward,bonusWins,seekUsed,receiptUsed,
            freeRefresh,earnedRefresh,breaks,commission.name,warnings,robbed,provocation.name).joinToString(",") +
            (if(expandedStock)",expanded" else "") +
            (if(forged.isEmpty())"" else ",forge:"+forged.joinToString("+"){it.name})
        return listOf("v3",soul.encode(),runId,run,raw).joinToString("|")
    }
    private fun restoreRunFields(value:String):Set<TrailItem>{
        val a=value.split(',')
        fun read(i:Int,max:Int)=a[i].toInt().also{require(it in 0..max)}
        rank=a[0].toInt().also{require(it in -1..15)}
        if(!legacy){
            val glove=SoulGlove.valueOf(a[1])
            require(soul.owns(glove) && rank<=soul.maxRank)
            loadout=RogueLoadout(glove,SoulPerk.valueOf(a[2]),read(3,3),read(4,3),read(5,3))
        }
        soulReward=read(6,42);bonusWins=read(7,2);seekUsed=a[8].toBooleanStrict()
        receiptUsed=a[9].toBooleanStrict();freeRefresh=a[10].toBooleanStrict()
        earnedRefresh=a[11].toBooleanStrict();breaks=read(12,Int.MAX_VALUE)
        commission=TrailCommission.valueOf(a[13]);warnings=read(14,3)
        robbed=a[15].toBooleanStrict()
        provocation=MasterCause.valueOf(a[16])
        expandedStock=!legacy && a.getOrNull(17)=="expanded"
        require(!robbed || provocation!=MasterCause.NONE)
        require((warnings==3)==(provocation==MasterCause.PUNCH))
        val stamps=a.drop(17).singleOrNull{it.startsWith("forge:")} ?: return emptySet()
        require(!legacy)
        return stamps.removePrefix("forge:").split('+').mapTo(linkedSetOf()){
            TrailItem.valueOf(it).also{piece->
                require(piece.slot!=TrailSlot.BOON && piece.slot!=TrailSlot.RELIC && piece in catalogue)
            }
        }
    }
    private fun restore(raw:String,forged:Set<TrailItem>){
        val p=raw.split('|')
        refreshed=p.size==18 && p[0]=="v2" && p[17]=="refreshed"
        require(refreshed || p.size==17 && p[0]=="v1")
        fun number(i:Int)=p[i].toInt().also{require(it>=0)}
        fun items(i:Int)=p[i].split(',').filter{it.isNotEmpty()}.map{TrailItem.valueOf(it)}.distinct()
        stage=TrailStage.valueOf(p[1]);seed=p[2].toInt();difficulty=TrailDifficulty.valueOf(p[3]);depth=number(4)
        // A paid run header must never reissue a boss ticket from an older
        // route tail. Invalid routes fall back to START without touching SoulBook.
        require(soulReward==0 || stage==TrailStage.CLEAR)
        hp=number(5);gold=number(6);wins=number(7);score=number(8)
        require(number(10) in 0..63);bestWins=number(9);trophies=number(10)
        map=TrailMap(seed,cycle,rank,expandedStock)
        require(depth<=TrailMap.DEPTHS && (depth==TrailMap.DEPTHS)==(stage==TrailStage.CLEAR))
        for(entry in p[11].split(',').filter{it.isNotEmpty()}){
            val l=entry.toInt()
            require(map.choices(path.size,lane).any{it.lane==l})
            path.add(l)
        }
        require(path.size==depth)
        node=choices.firstOrNull{it.lane==p[12].toInt()}
        // A fight and its draft share a room. A damaged stage marker must
        // not let a player fight again with the victory payout already banked.
        val room=node
        if(room!=null && room.isFight && (stage==TrailStage.NODE || stage==TrailStage.REWARD)){
            val settled=path.indices.count{step->
                map.row(step).any{it.lane==path[step] && it.isFight}
            }
            if(p[15].isNotEmpty()){
                require(room.boss==null && wins==settled+1)
                stage=TrailStage.REWARD
            }else require(stage==TrailStage.NODE && wins<=settled)
        }
        require(!refreshed || offerRoom)
        require((node!=null)==(stage in listOf(TrailStage.NODE,TrailStage.REWARD,TrailStage.LOST)))
        if(warnings>0 || provocation!=MasterCause.NONE)require(!legacy && node?.kind==TrailKind.SHOP)
        if(stage==TrailStage.REWARD||stage==TrailStage.LOST)require(node?.isFight==true ||
            stage==TrailStage.LOST && provocation!=MasterCause.NONE && !robbed)
        inventory.addAll(items(13));worn.addAll(items(14));stock.addAll(items(15))
        require(worn.all{it in inventory} && stock.none{it in inventory})
        require(forged.none{it in inventory || it in stock})
        require(forged.size<=path.indices.count{step->
            map.row(step).any{it.lane==path[step] && it.kind==TrailKind.FORGE}
        })
        require(worn.filter{it.slot!=TrailSlot.BOON && it.slot!=TrailSlot.RELIC}.groupBy{it.slot}.values.all{it.size==1})
        require(worn.count{it.slot==TrailSlot.RELIC} <= if(legacy)0 else 2)
        require(legacy || worn.count{it.slot==TrailSlot.BOON}<=3)
        build=TrailBuild(worn.toSet(),loadout,inventory+forged)
        require(hp in 0..build.maxHp && (stage==TrailStage.LOST || hp>0))
        message=p[16]
        match=entry()
    }
}
