package dev.naiquan

private typealias TrailScreen = () -> Map<String, Any?>

/**
 * Only navigation state lives here. A decision commits through the same
 * TrailRun that supplies the next combat ticket and saves the wallet.
 */
internal class Expedition(
    val run: TrailRun,
    val startFight: () -> Unit,
    val home: () -> Unit,
    private val today: () -> Long,
    val readRings: () -> Boolean = { false }
) {
    private val soul get() = run.soul
    private val gear get() = run.build
    private val pages = ArrayDeque<TrailScreen>()
    private val rows = arrayListOf<Map<String, Any?>>()
    private val actions = mutableMapOf<String, () -> Unit>()
    private var revision = 0L

    enum class Section { ROUTE, WARDROBE, TALENTS, SHOP }

    fun open(section: Section = Section.ROUTE) {
        revision++
        actions.clear()
        pages.clear()
        pages.addLast(when (section) {
            Section.ROUTE -> ::current
            Section.WARDROBE -> ::wardrobe
            Section.TALENTS -> ::talents
            Section.SHOP -> ::shop
        })
    }

    fun menu(): Map<String, Any?> {
        if (pages.isEmpty()) open()
        rows.clear()
        actions.clear()
        return pages.last()()
    }

    fun act(action: String) {
        val perform = if (action == "back") ::back else actions[action] ?: return
        // A double click on a card must not buy the replacement in the same slot.
        actions.clear()
        revision++
        perform()
    }

    private fun back() {
        if (pages.size > 1) pages.removeLast() else home()
    }

    private fun visit(screen: TrailScreen) { pages.addLast(screen) }

    private fun button(
        key: String, text: String, desc: String = "", enabled: Boolean = true,
        accent: String = "", art: String = "", click: () -> Unit
    ) {
        val id = "exp_${revision}_$key"
        rows.add(item(id, text, desc, enabled, accent, art))
        if (enabled) actions[id] = click
    }

    private fun page(
        title: String, sub: String, detail: String = "", art: String = "", columns: Int = 2,
        layout: () -> Unit
    ): Map<String, Any?> {
        layout()
        return dev.naiquan.menu(title, sub, rows.toList(), detail = detail, art = art, columns = columns)
    }

    private fun line(vararg parts: String?) = parts.filterNotNull().filter { it.isNotBlank() }.joinToString(" · ")
    private val rankName get() = if (run.legacy) run.difficulty.label else "难度 ${run.rank}"
    private val resources get() = line(rankName, "${(run.depth + 1).coerceAtMost(15)}/15 层",
        "生命 ${run.hp}/${gear.maxHp}", "盾 ${if (run.legacy) gear.startShield else run.stats.totalShield}", "${run.gold} 金")
    private val loadout get() = line(run.loadout?.let { "${it.glove.label}拳套 · ${it.perk.label}" },
        TrailSetOverview(gear, run.expandedStock).activeSummary, gear.links.joinToString("、") { it.label })
    private val profile get() = line("${soul.souls} 蛙魂", "${soul.glove.label}拳套", soul.perk.label)
    private fun art(n: TrailNode) = when {
        n.boss != null -> "frog/trail/${n.boss.name.lowercase()}.glb"
        n.isFight -> "frog/${Campaign[n.level].form}.glb"
        n.kind == TrailKind.EVENT -> "frog/${TableStory.from(run.previewEvent(n).title).host}.glb"
        n.kind == TrailKind.SHOP -> "arena/tt_master.glb"
        n.kind == TrailKind.FORGE -> "arena/tt_anvil.glb"
        n.kind == TrailKind.REST -> piece(TablePiece.TEA)
        else -> "arena/tt_chest.glb"
    }
    private fun piece(p: TablePiece) = "arena/${p.mesh}.glb"
    private fun TrailItem.image() = piece(TablePiece.from(slot))
    private fun TrailItem.info() = line(rarity.label, if (slot == TrailSlot.RELIC) null else set.label,
        slot.label, description(readRings()))

    private fun current(): Map<String, Any?> = when (run.stage) {
        TrailStage.START -> difficulty()
        TrailStage.MAP -> route()
        TrailStage.CLEAR, TrailStage.LOST -> summary()
        TrailStage.REWARD -> counter(TrailRack(run))
        TrailStage.NODE -> when (val match = run.match) {
            null -> counter(TrailRack(run))
            else -> arena(match)
        }
    }

    private fun difficulty(): Map<String, Any?> {
        val next = (soul.highest + 1).coerceAtMost(15)
        val guide = if (next == 0) "先选难度 0，再选一套行装。每层选一条路，打赢首领就能拿蛙魂。"
            else "通关可提高难度。击败的首领会加入自由对战和陪练。"
        return page("无尽远征", "3 章 · 15 层 · 最佳 ${run.bestWins} 胜",
            run.message.ifBlank { guide }) {
            rankButton(next, true)
            profileButton()
            for (rank in 0..15) if (rank != next) rankButton(rank, false)
        }
    }

    private fun rankButton(rank: Int, recommended: Boolean) {
        val open = rank <= soul.maxRank
        val wins = TrailBoss.entries.filter { soul.cleared(rank, it) }
        val state = when {
            recommended -> "推荐"
            !open -> "通关 ${(rank - 2).coerceAtLeast(0)} 级解锁"
            wins.isNotEmpty() -> "★ ${wins.size}/3"
            else -> "可挑战"
        }
        button("rank$rank", "难度 $rank · $state", TrailAffixes.rankTip(rank), open,
            if (recommended) "gold" else if (wins.isNotEmpty()) "green" else "") {
            visit { kits(rank) }
        }
    }

    private fun kits(rank: Int) = page("选择行装", line("难度 $rank", "通关 +${12 + rank * 2} 蛙魂", profile),
        line("选一套立即出发，拳套和天赋本局不变", TrailBoss.entries.joinToString("  ") {
            (if (soul.cleared(rank, it)) "★" else "☆") + it.label
        })) {
        TrailKits.kits.forEachIndexed { i, kit ->
            val details = kit.joinToString("\n") { "${it.title} · ${it.description(readRings())}" }
            button("kit$i", TrailKits.labels[i], "${TrailKits.tips[i]}\n$details\n两件套 · ${kit.first().set.pair}",
                art = kit.first().image()) {
                run.begin(i, rank)
                open()
            }
        }
        profileButton()
    }

    private fun profileButton() = button("soul", "拳套与天赋", profile) { visit(::wardrobe) }

    private fun commonActions() {
        if (!run.robbery) button("bag", "我的配装", loadout, accent = "green") { visit(::bag) }
        button("home", "保存退出", "下次从当前层继续") { home() }
        button("abandon", if (run.robbery) "认输" else "放弃远征", accent = "red") { visit(::abandon) }
    }

    private fun abandon() = page("放弃这次远征？", resources,
        "本局已胜 ${run.wins} 场。路线、装备和金币将被清除，通关记录和永久养成会保留。") {
        button("resume", "继续远征", accent = "green") { back() }
        button("forfeit", "确认放弃", accent = "red") {
            run.abandon()
            open()
        }
    }

    private fun TrailNode.stop() = if (outpost) "据点" else kind.label
    private fun TrailNode.name() = when {
        boss != null -> boss.label
        isFight -> Campaign[level].name
        kind == TrailKind.SHOP -> "蛙大师"
        kind == TrailKind.REST -> "拳馆驿站"
        kind == TrailKind.EVENT -> run.previewEvent(this).title
        kind == TrailKind.FORGE -> "改造装备"
        else -> "行装箱"
    }

    private fun route(): Map<String, Any?> {
        val gate = run.map.gate(run.depth)
        val trial = run.trial
        val guide = line(if (run.depth == 0 && run.rank == 0) "选一条路前进，金币只在本局使用" else run.message,
            "守关 ${gate.name()}", run.affixes(gate).label,
            if (trial != TrailTrial.NONE) "${trial.label} · ${trial.tip}" else null, run.commission.tip)
        return page("第 ${run.depth / 5 + 1} 章 · 选择路线", resources, guide, art(gate)) {
            for (n in run.choices) {
                val next = run.map.choices(n.depth + 1, n.lane).map { it.stop() }.distinct()
                val info = when (n.kind) {
                    TrailKind.EVENT -> run.previewEvent(n).options.joinToString(" / ") { it.parcel?.title ?: it.name }
                    TrailKind.FIGHT, TrailKind.ELITE -> line("胜利 +${run.winGold(n)} 金", run.map.preview(n, run.history))
                    TrailKind.FORGE -> if (run.commission == TrailCommission.EARNED) "本次免费" else "用金币改造一件装备"
                    else -> run.map.preview(n, run.history)
                }
                button("lane${n.lane}", "${n.stop()} · ${n.name()}",
                    line(info, next.takeIf { it.isNotEmpty() }?.joinToString(" / ", prefix = "随后可选 ")),
                    accent = if (n == gate) "gold" else "", art = art(n)) { run.select(n.lane) }
            }
            button("chart", "查看路线图", "终点 · ${run.map.finalBoss.label}") { visit(::chart) }
            commonActions()
        }
    }

    private fun chart() = page("远征路线", resources, "每层可走同路或相邻路。新章节开始时，左中右三路都可选。",
        columns = 1) {
        repeat(TrailMap.DEPTHS) { depth ->
            val stops = run.map.row(depth)
            val status = when {
                depth < run.depth -> "已过"
                depth == run.depth -> "当前"
                else -> "第 ${depth / 5 + 1} 章"
            }
            val route = stops.joinToString("   /   ") {
                val state = when {
                    run.history.getOrNull(depth) == it.lane -> "✓ "
                    depth == run.depth && it in run.choices -> "→ "
                    else -> ""
                }
                state + it.stop() + " " + it.name()
            }
            button("floor$depth", "${depth + 1} 层 · $status", route,
                accent = if (depth == run.depth) "gold" else "") {
                visit {
                    page("第 ${depth + 1} 层", "路线预览 · 返回后选择当前层的去向", columns = 1) {
                        for (n in stops) button("stop${n.lane}", "${n.stop()} · ${n.name()}",
                            run.map.preview(n, run.history), art = art(n)) { back() }
                    }
                }
            }
        }
    }

    private fun arena(match: TrailMatch): Map<String, Any?> {
        val n = match.node
        val opponent = Campaign[n.level]
        val tip = when {
            match.master -> "限时击倒蛙大师才能免费拿货。超时或战败会结束本局。"
            match.boss != null -> "${match.boss.tip}。\n${match.boss.challenge}"
            else -> FrogStyle.card(opponent.form, readRings = readRings()).tactic
        }
        val reward = when {
            match.master -> run.message
            match.boss != null -> "胜利通关 · +${12 + run.rank * 2} 蛙魂"
            else -> "胜利 +${run.winGold(n)} 金 · 恢复 ${run.winHeal} 生命"
        }
        val enemy = line("对手生命 ${match.maxEnemyHp.toInt()}", match.affixes.label,
            if (opponent.armor > 0) "${opponent.base.label} ${opponent.armor} 层甲" else null)
        return page(match.title, resources, line(tip, match.affixes.tip, reward),
            if (match.master) "arena/tt_master.glb" else art(n)) {
            button("fight", if (match.master) "挑战蛙大师" else "进入擂台", enemy, accent = "gold") {
                if (run.match === match) startFight()
            }
            commonActions()
        }
    }

    private fun summary(): Map<String, Any?> {
        val won = run.stage == TrailStage.CLEAR
        val boss = run.map.finalBoss
        val headline = if (won) "远征通关" else "远征结束"
        return page(headline, line(rankName, "${run.wins} 胜", "得分 ${run.score}", "最佳 ${run.bestWins} 胜"),
            line(run.message, if (won) "${boss.label}已开放自由对战与陪练" else null),
            art(run.map.gate(run.depth))) {
            button("again", "重新启程", "已开放 0～${soul.maxRank} 级", accent = "gold") {
                run.abandon()
                open()
            }
            button("review", "回顾配装", loadout) { visit(::bag) }
            profileButton()
            button("home", "返回大厅") { home() }
        }
    }

    // TrailRack owns the stock identity and affordability checks for every
    // counter. Opening a card does not pay for it, reroll it or move the hero.
    private data class Offer(
        val title: String, val cost: String, val desc: String, val detail: String, val action: String
    )

    private fun counter(rack: TrailRack): Map<String, Any?> {
        val shop = rack.kind == TrailKind.SHOP
        val story = run.event
        val title = when {
            shop -> if (run.robbed) "蛙大师 · 全店免费" else "蛙大师的商店"
            story != null -> story.title
            rack.kind == TrailKind.FORGE -> "铁匠铺"
            rack.kind == TrailKind.REST -> "拳馆驿站"
            run.stage == TrailStage.REWARD -> "胜利奖励"
            else -> "补给箱"
        }
        val info = when {
            shop -> line(run.message, if (rack.picks.isEmpty()) "货架已经空了" else "选中商品查看换装效果，确认后购买")
            rack.isLoot -> line(run.message, "任选一件装备，或放弃换取 5 金")
            story != null -> story.story
            rack.kind == TrailKind.REST -> "选择一项服务后继续赶路"
            rack.picks.isEmpty() -> "没有可改造的装备，可以调整配装或直接离开。"
            else -> "原件交给铁匠，新件自动穿上。原件仍计入套装收集。"
        }
        return page(title, resources, info, if (shop) "arena/tt_master.glb" else "arena/${rack.setName}.glb") {
            rack.picks.forEachIndexed { i, pick ->
                val offer = describe(rack, i)
                val art = piece(pick.piece)
                val cost = if (pick.available || offer.action == offer.cost) offer.cost else line(offer.cost, offer.action)
                button("offer$i", line(offer.title, cost), offer.desc,
                    accent = if (pick.available) "gold" else "", art = art) {
                    visit {
                        page(offer.title, resources, line(offer.desc, offer.detail), art) {
                            button("accept", offer.action, offer.cost, pick.available, "gold") {
                                rack.resolve(run, i)
                                open()
                            }
                            button("cancel", "再看看") { back() }
                        }
                    }
                }
            }
            if (rack.isLoot || shop && !run.robbed) {
                val refresh = when {
                    run.refreshed -> "本层已刷新"
                    run.refreshCost == 0 -> "免费换一批"
                    run.trial == TrailTrial.LOCK -> "试炼封仓"
                    else -> "换一批 · ${run.refreshCost} 金"
                }
                button("refresh", refresh, "每层限一次", run.canRefresh) {
                    if (rack.matches(run)) run.refresh()
                }
            }
            if (rack.kind != TrailKind.REST) {
                val caption = when {
                    shop -> "离开商店"
                    rack.isLoot -> "放弃奖励 · +5 金"
                    story != null -> "绕路离开"
                    else -> "保留原装备"
                }
                button("leave", caption) { if (rack.matches(run)) run.leave() }
            }
            if (shop && !run.legacy && !run.robbed) {
                button("rob", "抢店挑战", "限时击倒蛙大师，全店免费。战败或超时会结束本局。", accent = "red") {
                    visit(::robbery)
                }
            }
            commonActions()
        }
    }

    private fun preview(item: TrailItem, hp: Int = run.hp, balance: Int = run.gold) =
        TrailChoice(gear, item, hp.coerceIn(1, gear.maxHp), readRings(), run.gold, balance.coerceAtLeast(0))

    private fun describe(rack: TrailRack, index: Int): Offer = when (rack.kind) {
        TrailKind.REST -> rest(index)
        TrailKind.EVENT -> event(requireNotNull(run.event).options[index])
        TrailKind.FORGE -> {
            val offer = run.forgeOffers[index]
            val change = preview(offer.target, balance = run.gold - offer.cost)
            Offer("${offer.source.title} → ${offer.target.title}", price(offer.cost), offer.target.info(),
                change.summary, if (offer.cost > run.gold) "金币不足" else "确认改造")
        }
        else -> {
            val item = run.offers[index]
            val fee = if (rack.isLoot) 0 else run.price(item)
            val heal = if (fee > 0 && !run.receiptUsed) minOf(gear.maxHp - run.hp, gear.purchaseHeal) else 0
            val change = preview(item, run.hp + heal, run.gold - fee)
            Offer(item.title, price(fee), line(run.lastOfferTag(index), item.info()),
                line(if (heal > 0) "先恢复 $heal 生命" else null, change.summary), when {
                    fee > run.gold -> "还差 ${fee - run.gold} 金"
                    fee > 0 -> "确认购买"
                    else -> "领取并装备"
                })
        }
    }

    private fun price(fee: Int) = if (fee == 0) "免费" else "$fee 金"

    private fun rest(index: Int): Offer {
        val gap = gear.maxHp - run.hp
        return when (index) {
            0 -> Offer("短暂休息", "免费", if (gap == 0) "生命已满" else "恢复 ${minOf(gap, run.restHeal)} 生命",
                "", if (gap == 0) "继续前行" else "确认休息")
            1 -> Offer("全套护理", "8 金", if (gap == 0) "生命已满" else "恢复 $gap 生命", "", when {
                gap == 0 -> "生命已满"
                run.gold < 8 -> "金币不足"
                else -> "确认护理"
            })
            else -> {
                val gift = run.giftPreview(TrailSlot.BOON)
                Offer("换取祝福", "12 生命", gift?.let { line(it.title, it.info()) } ?: "祝福已集齐，折合 8 金",
                    gift?.let { preview(it, run.hp - 12).summary }.orEmpty(),
                    if (run.hp > 12) "确认兑换" else "生命不足")
            }
        }
    }

    private fun event(option: TrailOption): Offer {
        val blocked = option.blockedReason(run.hp, run.gold, gear.maxHp)
        val action = blocked.ifEmpty { if (option.commission) "接下委托" else "确认选择" }
        val hp = run.hp + option.health
        option.parcel?.let { fit ->
            return Offer(fit.title, fit.price, fit.items.joinToString(" · ") { "${it.title} ${it.description(readRings())}" },
                line(fit.swap, fit.benefit(readRings()), fit.warning(hp)), action)
        }
        val gift = if (option.hasGift) run.giftPreview(option.gift) else null
        return Offer(option.name, blocked, option.preview(gift, run.hp, gear.maxHp),
            line(gift?.info(), gift?.let { preview(it, hp, run.gold + option.coins).summary },
                if (option.commission) TrailCommission.PENDING.tip else null), action)
    }

    private fun robbery() = page("抢店挑战", resources,
        line("击倒蛙大师可免费拿货。战败、超时或认输会结束本局。", run.message), "arena/tt_master.glb") {
        button("cancel", "返回商店", "继续正常交易", accent = "green") { back() }
        button("punch", "挥拳挑衅 · ${run.warnings}/3", "第三拳触发挑战", accent = "red") {
            run.hitMaster()
            if (run.robbery) open()
        }
        if (run.offers.isNotEmpty()) {
            button("throw", "砸货挑衅", "立即触发挑战", accent = "red") { run.provokeMaster(true); open() }
            button("escape", "拿货冲门", "立即触发挑战", accent = "red") { run.provokeMaster(false); open() }
        }
    }

    private val reviewing get() = run.stage == TrailStage.CLEAR || run.stage == TrailStage.LOST

    private fun bag() = page(if (reviewing) "本局配装" else "我的配装", resources, loadout) {
        button("stats", "属性面板", "伤害、护盾、穿透和资源收益", accent = "green") { visit(::stats) }
        button("sets", "套装与联动", "收集 2 / 5 件激活，换装后保留", accent = "gold") { visit(::sets) }
        for (slot in TrailSlot.entries) {
            val worn = run.active.filter { it.slot == slot }
            val cap = gear.capacity(slot)
            if (cap == 0) continue
            val counts = if (cap == Int.MAX_VALUE) "${worn.size} 件" else "${worn.size}/$cap"
            val stock = run.bag.filter { it.slot == slot }
            button("slot${slot.ordinal}", "${slot.label} · $counts",
                line(worn.joinToString("、") { it.title }.ifEmpty { "空位" }, "背包 ${stock.size - worn.size} 件"),
                stock.isNotEmpty(), art = piece(TablePiece.from(slot))) {
                visit { inventory(slot) }
            }
        }
        val frozen = run.loadout
        if (frozen != null) button("frozen", "本局天赋与拳套", "${frozen.glove.label}拳套 · ${frozen.perk.label}") {
            visit {
                page("本局天赋", "出发时固定，永久养成在下一局远征生效",
                    line("攻击 +${2 * frozen.fist}%", "生命 +${2 * frozen.body}", "初始金币 +${frozen.wealth}")) {
                    button("glove", "${frozen.glove.label}拳套", frozen.glove.tip) { back() }
                    button("perk", frozen.perk.label, frozen.perk.tip) { back() }
                }
            }
        }
    }

    private fun inventory(slot: TrailSlot) = page(slot.label, resources,
        if (reviewing) "本局已结算，可查看装备详情。" else "选择物品预览属性变化。替换的物品会放回背包。") {
        val items = run.bag.filter { it.slot == slot }.sortedByDescending { it in run.active }
        for (item in items) {
            val active = item in run.active
            button("gear${item.ordinal}", line(item.title, if (active) "已装备" else "背包"), item.info(),
                accent = if (active) "gold" else "", art = item.image()) { visit { compare(item) } }
        }
    }

    private fun compare(item: TrailItem): Map<String, Any?> {
        val active = item in run.active
        val canChange = !reviewing && run.canEquip(item)
        val changes = when {
            !active -> preview(item).summary
            !canChange -> "已装备"
            else -> {
                val after = gear.remove(item)
                val hp = run.hp
                val delta = gear.changesTo(after, run.gold, run.gold, readRings(), after.maxHp.takeIf { it < hp })
                line("停用后失去单件效果，套装加成保留", delta.joinToString("  "))
            }
        }
        return page(item.title, resources, line(item.info(), changes), item.image()) {
            if (canChange) button("wear", if (active) "停用物品" else "确认装备", accent = "gold") {
                run.equip(item)
                back()
            }
            button("cancel", "返回") { back() }
        }
    }

    private fun stats() = page("属性面板", resources, "点击属性查看来源、算法及上限。") {
        run.overviewStats(readRings()).forEachIndexed { i, stat ->
            button("stat$i", "${stat.name} · ${stat.value}", "额外 ${stat.bonus}") {
                visit {
                    page(stat.name, line("当前 ${stat.value}", "基础 ${stat.base}${stat.unit}", "额外 ${stat.bonus}"),
                        line(stat.source, stat.detail)) {
                        button("return", "返回属性面板") { back() }
                    }
                }
            }
        }
    }

    private fun sets(): Map<String, Any?> {
        val view = TrailSetOverview(gear, run.expandedStock)
        return page("套装与联动", resources, "同套收集两件、五件时叠加生效。两套各收集两件即可联动。") {
            for (p in view.schools) {
                val school = p.school
                val bonuses = line("两件 ${school.pair}", "五件 ${school.fullEffect(readRings())}")
                button("set${school.ordinal}", "${school.label} · ${p.progress}", line(p.next, bonuses),
                    accent = if (p.tier > 0) "gold" else "") {
                    visit {
                        page("${school.label}套装", bonuses, "已锻造消耗的物品仍计入收集。") {
                            for ((item, state) in view.pieces(school, run.bag)) {
                                button("piece${item.ordinal}", line(item.title, state.label), item.info(),
                                    item in run.bag, art = item.image()) { visit { compare(item) } }
                            }
                        }
                    }
                }
            }
            for (link in view.links) {
                button("link${link.ordinal}", link.label, line(view.linkHint(link), link.effect),
                    accent = if (link.active(gear)) "green" else "") {
                    visit {
                        page(link.label, link.effect, view.linkHint(link)) {
                            for (school in listOf(link.first, link.second)) {
                                val p = view.progress(school)
                                button("pair${school.ordinal}", "${school.label} · ${p.count} 件", school.pair) { back() }
                            }
                        }
                    }
                }
            }
        }
    }

    // Permanent profile. A purchase or upgrade is confirmed separately, and
    // only a successful operation writes the combined wallet and route save.
    data class CheckIn(val date: Long, val checkedIn: Boolean, val streak: Int, val reward: Int) {
        val available get() = !checkedIn && reward > 0
        val description get() = when {
            checkedIn -> "今日已签 · 连续 $streak 天"
            available -> "领取 +$reward 蛙魂"
            else -> "请核对系统日期"
        }
    }

    fun checkIn(): CheckIn {
        val date = today()
        val streak = if (date > soul.lastDay + 1) 0 else soul.streak
        val reward = when {
            soul.canSign(date) -> SoulBook.reward(streak % 7 + 1)
            date == soul.lastDay -> SoulBook.reward(streak)
            else -> 0
        }
        return CheckIn(date, date == soul.lastDay, streak, reward)
    }

    fun claim(date: Long) {
        if (date == today() && soul.canSign(date)) {
            soul.sign(date)
            run.saveSoul()
        }
    }

    private val branches = listOf("拳法", "体魄", "财运")

    private fun wardrobe(): Map<String, Any?> {
        val daily = checkIn()
        return page("我的拳套", profile, "拳套外观可在各模式使用。拳套能力和天赋从下一局远征开始生效。",
            art = gloveArt(soul.glove)) {
            button("sign", "签到 · ${daily.description}", "连续签到每 7 天奖励翻倍", daily.available, "gold") {
                claim(daily.date)
            }
            button("tree", "蛙魂升级与专长", branches.indices.joinToString(" · ") {
                "${branches[it]} ${soul.level(it)}/3"
            }, accent = "green") { visit(::talents) }
            for (glove in SoulGlove.entries) gloveCard(glove, "返回我的拳套")
        }
    }

    private fun shop() = page("拳套商店", profile, "选择拳套预览。确认购买后立即装备，能力从下一局远征生效。",
        art = gloveArt(soul.glove)) {
        for (glove in SoulGlove.entries.sortedByDescending { soul.price(it) }) gloveCard(glove, "返回商店")
    }

    private fun gloveCard(glove: SoulGlove, backLabel: String) {
        val worn = glove == soul.glove
        val state = when {
            worn -> "已装备"
            soul.owns(glove) -> "已拥有"
            glove == SoulGlove.PURPLE -> "本局破韧 ${run.breaks.coerceAtMost(3)}/3"
            glove == SoulGlove.LEGEND -> "击败首领 ${TrailBoss.entries.count(run::unlocked)}/3"
            else -> glove.requirement
        }
        button("glove${glove.ordinal}", "${glove.label}拳套 · $state", glove.tip,
            accent = if (worn) "gold" else "", art = gloveArt(glove)) { visit { gloves(glove, backLabel) } }
    }

    private fun gloveArt(glove: SoulGlove) = "arena/glove${glove.color}1.glb"

    private fun payment(fee: Int) = if (fee > soul.souls) "还差 ${fee - soul.souls} 蛙魂，可每日签到或通关远征"
        else "蛙魂 ${soul.souls} → ${soul.souls - fee}"

    private fun gloves(glove: SoulGlove, backLabel: String): Map<String, Any?> {
        val worn = glove == soul.glove
        val owned = soul.owns(glove)
        val fee = soul.price(glove)
        val label = when {
            worn -> "已装备"
            owned -> "装备拳套"
            fee == 0 -> "尚未解锁"
            fee > soul.souls -> "需要 $fee 蛙魂"
            else -> "购买并装备 · −$fee 蛙魂"
        }
        val cost = when {
            worn -> "当前使用中"
            owned -> "已拥有，免费换装"
            fee > 0 -> payment(fee)
            else -> glove.requirement
        }
        return page("${glove.label}拳套", profile, glove.tip, gloveArt(glove)) {
            button("equip", label, cost,
                !worn && (owned || fee in 1..soul.souls), "gold") {
                if ((soul.owns(glove) || soul.buy(glove)) && soul.equip(glove)) run.saveSoul()
                back()
            }
            button("cancel", backLabel) { back() }
        }
    }

    private fun boost(branch: Int, level: Int) = when (branch) {
        0 -> "攻击 +${2 * level}%"
        1 -> "生命 +${2 * level}"
        else -> "开局 +$level 金"
    }

    private fun talents() = page("蛙魂升级", profile, "选一项预览升级。满 3 级可选专长，只能启用一项。下局远征生效。") {
        for ((i, name) in branches.withIndex()) {
            val level = soul.level(i)
            val fee = soul.cost(i)
            val label = if (fee == 0) "已满级" else "升级消耗 $fee 蛙魂"
            button("branch$i", "$name · $level/3", line(boost(i, level), label), fee > 0, "gold") {
                visit {
                    page("升级$name · $level → ${level + 1} 级", "${boost(i, level)} → ${boost(i, level + 1)}", payment(fee)) {
                        val confirm = if (soul.souls >= fee) "确认升级 · −$fee 蛙魂" else "需要 $fee 蛙魂"
                        button("upgrade", confirm, enabled = soul.souls >= fee, accent = "gold") {
                            if (soul.level(i) == level && soul.upgrade(i)) run.saveSoul()
                            back()
                        }
                        button("cancel", "返回蛙魂升级") { back() }
                    }
                }
            }
        }
        for (perk in SoulPerk.entries) {
            if (perk == SoulPerk.NONE) continue
            val unlocked = soul.level(perk.branch) == 3
            val active = soul.perk == perk
            val state = when {
                !unlocked -> "${branches[perk.branch]}满级解锁"
                active -> "卸下专长"
                else -> "启用专长"
            }
            button("perk${perk.ordinal}", "${perk.label} · $state", perk.tip, unlocked, if (active) "green" else "") {
                if (soul.choose(if (active) SoulPerk.NONE else perk)) run.saveSoul()
            }
        }
    }
}
