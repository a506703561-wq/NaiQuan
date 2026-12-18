package dev.naiquan

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.naiquan.data.LevelRecords
import dev.naiquan.data.RunRecord
import kotlin.math.abs

/** Use the stored integer hundredths for both the clock and all comparisons. */
internal fun recordTime(centis: Int): String {
    val t = centis.coerceAtLeast(0)
    return "${t / 6000}:${number(t / 100 % 60)}.${number(t % 100)}"
}

private fun LevelRecords.timeText() = fastest?.let { recordTime(it.centis) }
    ?: if (best == null) "待挑战" else "获胜后记录"
private fun LevelRecords.scoreText() = best?.let { "${it.score} 分" } ?: "待挑战"
private fun RunRecord.outcome() = if (won) "胜" else "负"

@Composable private fun recordLine(gap: Int = 10, content: @Composable RowScope.() -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(gap.dp),
        verticalAlignment = Alignment.CenterVertically, content = content)
}

private fun starMark(mask: Int, bit: Int) = if (mask and bit != 0) "★" else "☆"
internal fun starRow(mask: Int) = starMark(mask, 1) + starMark(mask, 2) + starMark(mask, 4)
internal fun roundNumber(id: Int) = number(Campaign.number(id))

/** Use the original unarmoured partner where one exists, as in the gallery.
 * Its button still occupies the same slot in the twelve-opponent roster. */
internal fun sparringBout(form:Int)=Campaign.levels.first{it.form==form && it.id in 1..21}

internal fun Club.chooseSparring(form:Int){
    val bout=sparringBout(form)
    freeRosterBossTab=false
    selected=Campaign.mainId(bout.id)
    choose(Mode.TRAIN,bout.id)
}

@Composable internal fun ControlsUi.levelSelection(level: Int) {
    if (level !in Campaign.mainIds) return
    val match = if(g.mode==Mode.TRAIN)sparringBout(Campaign[level].form) else Campaign[level]
    val tour = g.mode == Mode.TOUR
    val earned = b.medals[level]
    val next = when {
        g.mode==Mode.TRAIN -> "不限时"
        !tour -> "常规对手均可选"
        earned == 7 -> "三星已齐，可刷新纪录"
        earned and 1 != 0 -> "已通关，还差 ${3-earned.countOneBits()} 星"
        level == Campaign.mainIds.last() -> "赢下本关，完成主线"
        else -> "获胜解锁第 ${roundNumber(Campaign.next(level))} 关"
    }
    recordLine(20) {
        val prefix=if(g.mode==Mode.TRAIN)roundNumber(level) else "第 ${roundNumber(level)} 关"
        label("$prefix  ${match.name}", 24, gold, FontWeight.Black)
        label(match.scene, 20, sub)
        label(next, 20, aqua, FontWeight.Bold)
    }
    if (tour) {
        campaignTargets(match)
        levelBests(level, compact = true)
    } else if(g.mode==Mode.TRAIN){
        label(if(level==21)"陪练固定为「赫」形态，双方不扣血。" else
            "选好对手，点「准备陪练」。双方不扣血，不计关卡成绩。",21,cloud)
    } else {
        label("点选对手，再查看关卡。自由对战不计星级或单关纪录。", 21, cloud)
    }
}

// With health frozen, the sparring partner stays in phase one.
internal val TrailBoss.sparringTip get()=when(this){
    TrailBoss.ORBIT -> "交替打胸腹，提防牵引合抱"
    TrailBoss.RIFT,TrailBoss.ECHO -> tip
}

@Composable internal fun freeBossDetails(boss:TrailBoss){
    val match=Campaign[boss.level]
    recordLine(20){
        rivalPortrait(match.form,boss,154)
        Column(horizontalAlignment=Alignment.CenterHorizontally,verticalArrangement=Arrangement.spacedBy(8.dp)){
            title(boss.label,"自由对战")
            label("${match.duration.toInt()} 秒   ·   ${match.base.label} ${match.armor} 层护甲",22,sub)
            label(boss.tip,22,aqua,FontWeight.Bold)
        }
    }
    label(boss.surgeTitle+"  ·  生命降到 30% 时发动，无法打断",22,gold,FontWeight.Black)
    label(boss.surgeGuide,21,cloud)
    label("不带入远征装备，不影响远征进度和关卡纪录。",19,sub)
}

@Composable internal fun freeBossBrief(boss:TrailBoss,training:Boolean){
    val match=Campaign[boss.level]
    recordLine(18){
        rivalPortrait(match.form,boss,122)
        Column(Modifier.width(562.dp),horizontalAlignment=Alignment.CenterHorizontally,
            verticalArrangement=Arrangement.spacedBy(6.dp)){
            label(if(training)boss.sparringTip else boss.tip,22,aqua,FontWeight.Bold)
            label("${match.base.label}有 ${match.armor} 层护甲，重拳破甲更快",20,cloud)
            if(training){
                label("不限时，双方不扣血。暂停后可换陪练。",20,gold,FontWeight.Bold)
            }else{
                label(boss.surgeTitle+"  ·  "+boss.surgeWarning,20,gold,FontWeight.Bold)
            }
        }
    }
}

// Always keep the three star conditions in the same order, one per line.
@Composable private fun goalList(heading: String, goals: @Composable ColumnScope.() -> Unit) {
    recordLine(36) {
        label(heading, 20, aqua, FontWeight.Bold)
        Column(verticalArrangement = Arrangement.spacedBy(3.dp), content = goals)
    }
}

@Composable private fun target(earned: Int, bit: Int, name: String) {
    label("${starMark(earned, bit)}  $name", 20, if (earned and bit != 0) gold else cloud, FontWeight.Bold)
}

@Composable internal fun ControlsUi.campaignTargets(match: Bout) {
    if (match.id !in Campaign.mainIds) return
    val earned = b.medals[match.id]
    goalList("已得 ${earned.countOneBits()} / 3 星") {
        target(earned, 1, "获胜")
        target(earned, 2, match.a.label)
        target(earned, 4, match.b.label)
    }
}

@Composable internal fun ControlsUi.levelGuide(match: Bout) {
    val earned = if (g.mode == Mode.TOUR) b.medals.getOrNull(match.id) ?: 0 else 0
    label(match.guideFor(earned, b.readRings), 21, cloud, FontWeight.Medium)
}

@Composable private fun attemptGoal(f: Fight, text: String, bit: Int, earned: Int) {
    val achieved = f.resolved && f.stars and bit != 0
    val retained = f.resolved && !achieved && earned and bit != 0
    label(if (retained) "$text  ·  此前已得星" else text, 20,
        when { achieved -> gold; retained -> sub; else -> cloud }, FontWeight.Bold)
}

@Composable internal fun ControlsUi.campaignProgress(f: Fight) {
    if (f.training || f.level !in Campaign.mainIds) return
    val earned = b.medals[f.level]
    goalList("本局目标") {
        attemptGoal(f, "${starMark(f.stars, 1)} 获胜", 1, earned)
        attemptGoal(f, f.goalText(f.bout.a), 2, earned)
        attemptGoal(f, f.goalText(f.bout.b), 4, earned)
    }
}

@Composable internal fun ControlsUi.campaignStars(f: Fight) {
    val earned = b.medals.getOrNull(f.level) ?: return
    recordLine(24) {
        label("本局达成 ${starRow(f.stars)}", 24, cloud, FontWeight.Bold)
        label("本关累计 ${starRow(earned)}", 25, gold, FontWeight.Black)
        label("总计 ${b.stars} / ${Campaign.totalStars} 星", 22, aqua, FontWeight.Bold)
    }
}

/** Two independent targets. Either opens the same level in the records list. */
@Composable private fun ControlsUi.recordMetric(
    level: Int, speed: Boolean, heading: String, value: String, detail: String, raised: Boolean = false
) {
    val accent = if (speed) aqua else gold
    tile("$heading $value，$detail。查看本关记录", Modifier.size(381.dp, 94.dp), true,
        { g.openRecords(level) }) {
        strap(if (raised) 0 else 1, Modifier.matchParentSize())
        Column(Modifier.width(305.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            recordLine(8) {
                badge(if (speed) 15 else 11, 26)
                label(heading, 21, if (raised) ink else accent, FontWeight.Bold)
                label(value, 26, if (raised) ink else cloud, FontWeight.Black)
            }
            label(detail, 18, if (raised) ink else sub, FontWeight.Medium)
        }
        Box(Modifier.align(Alignment.CenterEnd).padding(end = 25.dp)) {
            label("›", 28, if (raised) ink else accent, FontWeight.Black)
        }
    }
}

@Composable internal fun ControlsUi.levelBests(level: Int, compact: Boolean = false) {
    if (level != 22 && level !in Campaign.mainIds) return
    val records = b.records(level)
    if (compact) {
        recordLine(24) {
            label("本关纪录", 19, sub, FontWeight.Bold)
            recordLine(7) {
                badge(15, 24)
                label("最快通关", 20, aqua, FontWeight.Bold)
                label(records.timeText(), 22, cloud, FontWeight.Black)
            }
            recordLine(7) {
                badge(11, 24)
                label("最高技巧分", 20, gold, FontWeight.Bold)
                label(records.scoreText(), 22, cloud, FontWeight.Black)
            }
        }
        return
    }
    recordLine {
        recordMetric(level, true, "最快通关", records.timeText(), "胜局计时，含加时，不计演出")
        recordMetric(level, false, "最高技巧分", records.scoreText(), "胜负都记，含终结连打")
    }
}

private fun speedResult(f: Fight, before: RunRecord?): String {
    if (!f.won) return if (before == null) "本局未胜，不计速通"
        else "未获胜  ·  最快 ${recordTime(before.centis)}"
    if (before == null) return "首次记录通关用时"
    val difference = f.clearCentis - before.centis
    if (difference == 0) return "追平纪录，保留原胜局"
    val d = abs(difference)
    val direction = if (difference < 0) "快" else "慢"
    return "原 ${recordTime(before.centis)}  ·  $direction ${d/100}.${number(d%100)} 秒"
}

private fun skillResult(score: Int, before: RunRecord?): String {
    if (before == null) return "首次记录本关技巧分"
    val difference = score - before.score
    if (difference == 0) return "追平纪录，保留原场次"
    val direction = if (difference > 0) "多" else "少"
    return "原 ${before.score} 分  ·  $direction ${abs(difference)} 分"
}

@Composable internal fun ControlsUi.roundBests(f: Fight) {
    // The snapshot belongs to this Fight. A finishing flurry can change the
    // result but never the pre-match baseline, even on a repeated settlement.
    val result = b.comparison(f) ?: return
    val old = result.previous
    recordLine {
        recordMetric(f.level, true,
            if (result.newFastest && old.fastest != null) "速通新纪录" else "本局用时",
            recordTime(f.clearCentis), speedResult(f, old.fastest), result.newFastest)
        recordMetric(f.level, false,
            if (result.newBest && old.best != null) "技巧分新纪录" else "本局技巧分",
            "${f.score} 分", skillResult(f.score, old.best), result.newBest)
    }
}

private fun ControlsUi.unlocked(level: Int) = if (level == 22) g.secretOpen
    else level in Campaign.mainIds && level <= b.last

/** Keep the two numeric columns aligned when portraits or names change width. */
@Composable private fun recordColumns(
    opponent: @Composable () -> Unit,
    speed: @Composable () -> Unit,
    skill: @Composable () -> Unit
) {
    Row(Modifier.width(650.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(270.dp), contentAlignment = Alignment.CenterStart) { opponent() }
        Box(Modifier.width(190.dp), contentAlignment = Alignment.Center) { speed() }
        Box(Modifier.width(190.dp), contentAlignment = Alignment.Center) { skill() }
    }
}

@Composable private fun ControlsUi.recordRow(level: Int, selected: Boolean) {
    val open = unlocked(level)
    val hidden = level == 22 && !open
    val bout = Campaign[level]
    val records = b.records(level)
    val name = if (hidden) "隐藏对手" else bout.name
    val time = if (open) records.timeText() else "未解锁"
    val score = when {
        open -> records.scoreText()
        hidden -> "集齐 ${Campaign.totalStars} 星"
        else -> "先过第 ${roundNumber(Campaign.previous(level))} 关"
    }
    val status = if (open) "最快通关 $time，最高技巧分 $score" else "未解锁，$score"
    val text = when { selected -> ink; open -> cloud; else -> sub }
    // Locked rows remain inspectable. Only the challenge button starts a match.
    val heading = if (level == 22) "隐藏挑战" else "第 ${roundNumber(level)} 关"
    tile("$heading $name，$status"+if (selected) "，已选" else "",
        Modifier.fillMaxWidth().height(60.dp), true, { if (!selected) g.openRecords(level) }) {
        strap(when { selected -> 0; !open -> 3; level == 22 -> 2; else -> 1 }, Modifier.matchParentSize())
        recordColumns(
            opponent = {
                recordLine(7) {
                    label(if (level == 22) "隐藏" else roundNumber(level), 21, text, FontWeight.Black)
                    if (hidden) badge(10, 37) else portrait(bout.form, 40)
                    label(name, 21, text, FontWeight.Bold)
                    if (open && level != 22) label(starRow(b.medals[level]), 18, if (selected) ink else gold)
                }
            },
            speed = { label(time, 22, if (selected || !open || records.fastest == null) text else aqua, FontWeight.Bold) },
            skill = { label(score, 22, if (selected || !open || records.best == null) text else gold, FontWeight.Bold) }
        )
    }
}

private fun ControlsUi.selectedDetail(level: Int): String {
    if (!unlocked(level)) return if (level == 22) "还差 ${Campaign.totalStars-b.stars} 星开放隐藏挑战。"
        else "赢下第 ${roundNumber(Campaign.previous(level))} 关就能解锁第 ${roundNumber(level)} 关，无需三星。"
    val records = b.records(level)
    val best = records.best
    if (best == null) {
        val hasProgress = if (level == 22) b.awoken else b.medals[level] != 0
        return when {
            hasProgress -> "已保留原有进度。再次挑战后开始记录本关成绩。"
            level == 22 -> "隐藏挑战单独记录用时和技巧分，不计星级。"
            else -> "重试时从零计数，已得星星保留。落败也能拿到达成的挑战星。"
        }
    }
    val fast = records.fastest?.let { "最快通关那局得 ${it.score} 分" } ?: "获胜才记速通用时"
    return "$fast    ·    最高分那局用时 ${recordTime(best.centis)}（${best.outcome()}）"
}

private const val RECORD_PAGE_SIZE = 4

@Composable internal fun ControlsUi.levelRecords() {
    val ids = Campaign.mainIds
    val selected = g.recordLevel.takeIf { it == 22 || it in ids } ?: b.last
    val lastPage = ids.lastIndex / RECORD_PAGE_SIZE
    val page = if (selected == 22) lastPage else ids.indexOf(selected) / RECORD_PAGE_SIZE
    val first = page * RECORD_PAGE_SIZE
    val last = minOf(first + RECORD_PAGE_SIZE - 1, ids.lastIndex)
    val open = unlocked(selected)
    // A locked row can point to a reachable prerequisite, never start a locked match.
    val suggested = if (selected == 22) FinalRoute.firstMissing(b.medals) else b.last
    title("关卡记录", "第 ${number(first+1)}–${number(last+1)} 关"+if (page == lastPage) "  ·  隐藏挑战" else "", 6)
    label("点一行看详情。速通只记胜局，技巧分胜负都记，两项可分局刷新。", 19, sub)
    // Keep the page controls in place when the last group has fewer rows.
    Column(Modifier.width(776.dp).heightIn(min = 348.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        recordColumns(
            opponent = { label("关卡  ·  对手  ·  已得星", 20, cloud, FontWeight.Bold) },
            speed = { recordLine(6) { badge(15, 24); label("最快通关", 20, aqua, FontWeight.Bold) } },
            skill = { recordLine(6) { badge(11, 24); label("最高技巧分", 20, gold, FontWeight.Bold) } }
        )
        for (index in first..last) recordRow(ids[index], ids[index] == selected)
        if (page == lastPage) recordRow(22, selected == 22)
    }
    label(selectedDetail(selected), 20, if (open) cloud else gold)
    Box(Modifier.heightIn(min = 84.dp), contentAlignment = Alignment.Center) {
        if (!open) {
            val from = "第 ${roundNumber(suggested)} 关  ${Campaign[suggested].name}"
            label(if (selected == 22) "从 $from 开始补星，已拿到的星会保留。"
                else "当前可挑战 $from，获胜后继续下一关。", 19, aqua, FontWeight.Bold)
        } else if (selected in ids) {
            campaignTargets(Campaign[selected])
        } else {
            label("觉醒奶蛙会模仿拳路，尝试换手和变换节奏。", 20, aqua, FontWeight.Bold)
        }
    }
    recordLine(12) {
        key("返回", false, 133) { g.closeRecords() }
        key("上一页", false, 139, page > 0) { g.openRecords(ids[first-RECORD_PAGE_SIZE]) }
        label("${page+1} / ${lastPage+1}", 21, sub, FontWeight.Bold)
        key("下一页", false, 139, page < lastPage) { g.openRecords(ids[first+RECORD_PAGE_SIZE]) }
        if (open) {
            val action = if (b.records(selected).best == null) "挑战" else "再战"
            val name = if (selected == 22) "隐藏关" else "第 ${roundNumber(selected)} 关"
            key("$action$name", true, 207) { g.replayRecord(selected) }
        } else {
            key("查看第 ${roundNumber(suggested)} 关", true, 207) { g.openRecords(suggested) }
        }
    }
}
