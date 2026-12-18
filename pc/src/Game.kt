package dev.naiquan

import java.io.File
import java.time.LocalDate
import kotlin.random.Random

private enum class Screen {
    HOME, STORY, FREE, SPAR, GYM, TRAIL, STATS, GALLERY, HELP, SETTINGS,
    INFO, PLAY, PAUSE, RESULT, ENDING
}

private typealias Panel = Map<String, Any?>
private const val AIM = "鼠标左键出左拳，右键出右拳。直拳瞄准点按，勾拳和上勾拳免瞄准。"

internal val SoulGlove.color get() = when (this) {
    SoulGlove.PRACTICE -> "pearl"
    SoulGlove.DAWN -> "dawn"
    SoulGlove.FIRE -> "red"
    SoulGlove.ICE -> "aqua"
    SoulGlove.PURPLE -> "violet"
    SoulGlove.LEGEND -> "gold"
    SoulGlove.GOLD -> "coin"
    SoulGlove.SEEK -> "jade"
}

internal val TrailBoss.challenge get() = when (this) {
    TrailBoss.RIFT -> "连续闪避 10 拍。看箭头按 A 左闪、D 右闪或 S 下闪。"
    TrailBoss.ORBIT -> "按提示用 Q、E 或 Q + E 连挡 10 拍。单侧防守时松开另一侧。"
    TrailBoss.ECHO -> "对波开始后，瞄准光束中央，12 秒内连打 40 拳。"
}

private fun clock(centis: Int) = "${centis / 100}.${(centis % 100).toString().padStart(2, '0')} 秒"
private fun stars(mask: Int) = listOf(1, 2, 4).joinToString("") { if (mask and it != 0) "★" else "☆" }
private fun art(level: Int, boss: TrailBoss? = null) =
    if (boss != null) "frog/trail/${boss.name.lowercase()}.glb" else "frog/${Campaign[level].form}.glb"

internal class Game(dir: File, today: () -> Long = { LocalDate.now().toEpochDay() }) {
    private val profile = Profile(dir)
    private val trail = profile.trail
    private val expedition = Expedition(trail, ::startTrail, ::home, today) { profile.readRings }
    private var daily = expedition.checkIn()
    private var screen = if (profile.pending) Screen.ENDING else Screen.HOME
    private var mode = Mode.STORY
    private var level = profile.last
    private var boss: TrailBoss? = null
    private var chaos: ChaosRound? = null
    private var skill: GymSkill? = null
    private var streak = 0
    private var fight: Fight? = null
    private var practice: SkillPractice? = null
    private var controls = PcControls()
    private var retryDelay = 0f
    private var settled = false
    private var menuCache: Panel? = null
    private val rules get() = if (profile.readRings) "红黄攻防" else "经典格挡"
    private val defend get() = if (profile.readRings) "红圈就打，黄圈按箭头用 A、S、D 闪避。"
        else "看盾牌按住 Q 左防、E 右防，双盾同时按住 Q 和 E。"
    private val currentName get() = fight?.trail?.title ?: boss?.label ?: chaos?.bout?.name ?: Campaign[level].name
    private val menuPage get() = when (screen) {
        Screen.HOME, Screen.PLAY, Screen.PAUSE, Screen.RESULT -> screen.name
        else -> "MENU"
    }

    private fun show(next: Screen) {
        screen = next
        menuCache = null
    }

    private fun leaveBout() {
        val f = fight ?: return
        if (f.resolved) settle(f)
        else if (f.trail?.master == true && trail.robbery) trail.abandon()
        profile.save()
        fight = null
        skill = null
        practice = null
        boss = null
        chaos = null
        streak = 0
    }

    private fun home() {
        leaveBout()
        mode = Mode.STORY
        level = profile.last
        boss = null
        chaos = null
        skill = null
        streak = 0
        show(if (profile.pending) Screen.ENDING else Screen.HOME)
    }

    private fun openTrail(section: Expedition.Section = Expedition.Section.ROUTE) {
        leaveBout()
        mode = Mode.EXPEDITION
        expedition.open(section)
        show(Screen.TRAIL)
    }

    private fun startTrail() {
        val ticket = trail.match ?: return
        choose(Mode.EXPEDITION, ticket.node.level)
    }

    private fun choose(kind: Mode, id: Int, rival: TrailBoss? = null, drill: GymSkill? = null) {
        mode = kind
        boss = rival
        skill = drill
        chaos = if (kind == Mode.CHAOS) ChaosRound.roll(chaos, streak) else null
        level = chaos?.bout?.id ?: rival?.level ?: id
        if (kind == Mode.FREE || kind == Mode.STORY || kind == Mode.SECRET) show(Screen.INFO)
        else start()
    }

    private fun start() {
        val ticket = if (mode == Mode.EXPEDITION) trail.match ?: return else null
        val training = mode == Mode.TRAIN
        val f = Fight(level, profile.habits, seed = ticket?.seed ?: Random.nextInt(),
            training = training, learnInTraining = skill == null, chaos = chaos,
            readRings = profile.readRings || skill == GymSkill.READ, trail = ticket, freeBoss = boss)
        if (!training && level > 0) f.prepareFinisherFlight()
        val regular = ticket == null && boss == null
        f.prepareEntrance(if (regular) profile.outcome(level) else null,
            regular && !training && level > 0 && Random.nextInt(20) == 0,
            mode == Mode.SECRET && !profile.awoken)
        if (mode == Mode.SECRET) f.acceptAwakening()
        if (ticket?.master == true) f.acceptMasterChallenge()
        f.focus = profile.focus - 1
        practice = skill?.let { SkillPractice(it, manual = true).apply { reset(f) } }
        controls = PcControls()
        fight = f
        settled = false
        retryDelay = 0f
        show(Screen.PLAY)
    }

    private fun settle(f: Fight) {
        if (f.training || !f.resolved) return
        if (f.trail != null) {
            if (!settled) trail.finish(f) else trail.creditFinalHits(f)
        } else {
            if (!settled && (mode == Mode.ENDLESS || mode == Mode.CHAOS))
                streak = if (f.won) streak + 1 else 0
            profile.record(f, mode, streak)
        }
        settled = true
    }

    private fun resume() {
        fight?.resumeInput()
        controls = PcControls()
        show(Screen.PLAY)
    }

    private fun gym() {
        leaveBout()
        show(Screen.GYM)
    }

    private fun skip() {
        val f = fight ?: return
        val p = practice
        when {
            f.phase == Phase.INTRO -> f.step(f.bout.intro, Controls())
            f.canSkip -> { f.skipLesson(); retryDelay = 0f }
            p?.canSkip == true -> gym()
            p?.showing == true -> p.preview(f, 30f)
            f.phase == Phase.VICTORY -> f.step(5f, Controls())
        }
        controls = PcControls()
    }

    private fun checkResult(f: Fight) {
        if (f.resolved && !settled) settle(f)
        if (f.phase == Phase.RESULT && practice == null) {
            settle(f)
            show(if (profile.pending) Screen.ENDING else Screen.RESULT)
        }
    }

    fun step(dt: Float, keys: String, aim: String, events: List<String>) {
        if (screen != Screen.PLAY || !dt.isFinite() || dt <= 0f) return
        val f = fight ?: return
        val p = practice
        if (f.resuming) {
            f.step(dt, Controls())
            return
        }
        if (f.canSkip) {
            retryDelay += dt
            if (retryDelay >= 2.5f) {
                retryDelay = 0f
                f.retryLesson()
                controls = PcControls()
            }
            return
        }
        if (p != null) {
            if (p.wait > 0f) {
                if (p.advance(dt)) {
                    if (p.passed) gym() else {
                        p.reset(f)
                        controls = PcControls()
                    }
                }
                return
            }
            if (p.showing && p.preview(f, dt)) return
        }
        val phase = f.phase
        val input = controls.step(f, dt, keys, aim, events)
        if (p != null) {
            p.score(f, input, dt)
            if (p.passed) {
                profile.learned = profile.learned or p.skill.mask
                profile.save()
            }
        }
        if (phase == Phase.BARRAGE && f.phase != phase) settle(f)
        checkResult(f)
    }

    private fun practiceText(): String {
        val p = practice ?: return ""
        val f = fight ?: return ""
        val note = when {
            p.wait > 0f -> p.feedback
            p.showing -> p.demoHint
            else -> p.liveHint(f) ?: p.skill.call
        }
        val tag = when {
            p.canSkip -> "Enter 跳过"
            p.passed -> "已掌握"
            p.showing -> "示范"
            else -> "练习"
        }
        return "${p.skill.title} · $tag\n$note"
    }

    fun state(): Panel {
        val f = fight
        val glove = f?.trail?.takeIf { it.rank >= 0 }?.glove ?: trail.soul.glove
        val info = screen == Screen.INFO
        return buildMap {
            if (f != null) putAll(fightState(f)) else {
                put("foe", if (info) Campaign[level].form else 1)
                put("boss", if (info) boss else null)
            }
            put("name", if (info || f != null) currentName else "本体奶蛙")
            put("page", menuPage)
            if (info && mode == Mode.STORY && level == Campaign.mainIds.first() && profile.medals[level] and 1 == 0) {
                put("firstBout", true)
                put("firstRings", profile.readRings)
                put("firstArmor", profile.medals[level] and 2 == 0)
            }
            put("demo", practice?.showing == true)
            put("practice", practiceText())
            put("practiceWait", practice?.wait ?: 0f)
            put("practicePassed", practice?.passed == true)
            put("campaign", mode == Mode.STORY && f != null)
            put("volume", profile.volume / 10f)
            put("music", profile.music / 10f)
            put("gloveColor", glove.color)
            put("gloveName", "${glove.label}拳套")
            put("souls", trail.soul.souls)
            put("glove", when (glove) {
                SoulGlove.FIRE -> 0
                SoulGlove.ICE -> 1
                SoulGlove.PURPLE -> 2
                SoulGlove.LEGEND -> 3
                SoulGlove.PRACTICE -> 4
                SoulGlove.DAWN -> 5
                SoulGlove.GOLD -> 6
                SoulGlove.SEEK -> 7
            })
            put("scene", ArenaChoice.resolve(profile.arena, if (f != null || info) level else 1))
            put("menu", if (screen == Screen.PLAY) null else currentMenu())
            put("checkedIn", daily.checkedIn)
            put("dailyReward", daily.reward)
            put("signStreak", daily.streak)
            put("warning", profile.warning)
            put("mirrorUnlocked", profile.awoken)
        }
    }

    fun close() {
        fight?.let { if (it.resolved) settle(it) }
        profile.save()
    }

    private fun back() {
        when (screen) {
            Screen.HOME -> Unit
            Screen.PAUSE -> resume()
            Screen.INFO -> { boss = null; show(if (mode == Mode.FREE) Screen.FREE else Screen.STORY) }
            Screen.SPAR -> show(Screen.GYM)
            Screen.GALLERY -> show(Screen.STATS)
            Screen.ENDING -> if (profile.pending) endStory()
            Screen.RESULT -> if (mode == Mode.EXPEDITION) openTrail() else home()
            else -> home()
        }
    }

    private fun endStory() {
        profile.finishEnding()
        if (fight?.phase == Phase.RESULT) show(Screen.RESULT) else home()
    }

    fun act(id: String) {
        if (screen == Screen.PLAY) {
            when (id) {
                "pause", "back" -> {
                    fight?.let(::settle)
                    profile.save()
                    show(Screen.PAUSE)
                }
                "skip" -> {
                    skip()
                    fight?.let(::checkResult)
                }
            }
            return
        }
        if (id == "pause" || id == "skip") return
        if (screen == Screen.TRAIL) {
            expedition.act(id)
            menuCache = null
            return
        }
        if (id == "back") return back()
        // Accept only enabled controls visible on this menu. In particular, a
        // stale click cannot bypass a locked stage or repeat a settled reward.
        if (!visible(id)) return
        menuCache = null
        val suffix = id.substringAfter('_')
        when (id.substringBefore('_')) {
            "home" -> home()
            "story" -> {
                leaveBout()
                if (id == "story") show(Screen.STORY) else choose(Mode.STORY, suffix.toInt())
            }
            "secret" -> choose(Mode.SECRET, 22)
            "free" -> if (id == "free") show(Screen.FREE) else choose(Mode.FREE, suffix.toInt())
            "boss" -> choose(Mode.FREE, 1, TrailBoss.valueOf(suffix))
            "gym" -> gym()
            "lesson" -> choose(Mode.LESSON, 0)
            "drill" -> GymSkill.valueOf(suffix).let { choose(Mode.TRAIN, it.debut, drill = it) }
            "spar" -> if (id == "spar") show(Screen.SPAR) else choose(Mode.TRAIN, suffix.toInt())
            "sparBoss" -> choose(Mode.TRAIN, 1, TrailBoss.valueOf(suffix))
            "trail" -> openTrail()
            "gear" -> openTrail(Expedition.Section.WARDROBE)
            "daily" -> expedition.claim(daily.date)
            "upgrade" -> openTrail(Expedition.Section.TALENTS)
            "shop" -> openTrail(Expedition.Section.SHOP)
            "stats" -> show(Screen.STATS)
            "gallery" -> show(Screen.GALLERY)
            "help" -> show(Screen.HELP)
            "settings" -> show(Screen.SETTINGS)
            "rings" -> { profile.readRings = !profile.readRings; profile.save() }
            "arena" -> { profile.arena = (profile.arena + 1) % ArenaChoice.labels.size; profile.save() }
            "focus" -> { profile.focus = (profile.focus + 1) % focusNames.size; profile.save() }
            "volume" -> { profile.volume = (profile.volume + suffix.toInt()).coerceIn(0, 10); profile.save() }
            "music" -> { profile.music = (profile.music + suffix.toInt()).coerceIn(0, 10); profile.save() }
            "fight" -> start()
            "resume" -> resume()
            "retry" -> {
                if (mode == Mode.CHAOS || mode == Mode.ENDLESS) streak = 0
                start()
            }
            "select" -> {
                val target = when (mode) {
                    Mode.STORY, Mode.SECRET -> Screen.STORY
                    Mode.LESSON, Mode.TRAIN -> Screen.GYM
                    else -> Screen.FREE
                }
                leaveBout()
                show(target)
            }
            "ending" -> endStory()
            "endless" -> choose(Mode.ENDLESS, (1..4).random())
            "chaos" -> choose(Mode.CHAOS, 1)
            "next" -> when (mode) {
                Mode.ENDLESS -> choose(Mode.ENDLESS, (1..minOf(21, streak + 4)).filter { it != level }.random())
                Mode.CHAOS -> choose(Mode.CHAOS, 1)
                Mode.STORY -> {
                    val next = if (profile.medals[Campaign.mainIds.last()] and 1 != 0)
                        FinalRoute.firstMissing(profile.medals) else Campaign.next(level)
                    leaveBout()
                    if (profile.routeOpen) choose(Mode.SECRET, 22) else choose(Mode.STORY, next)
                }
                else -> home()
            }
        }
    }

    private fun visible(id: String): Boolean = (currentMenu()["items"] as? List<*>)?.any {
        it is Map<*, *> && it["enabled"] == true && it["id"] == id
    } == true

    private fun currentMenu(): Panel {
        // Keep an idle lobby current across midnight without a timer or disk reads.
        if (screen == Screen.HOME || screen == Screen.TRAIL) {
            val current = expedition.checkIn()
            if (daily != current) {
                daily = current
                menuCache = null
            }
        }
        return menuCache ?: buildMenu().also { menuCache = it }
    }

    private fun buildMenu(): Panel = when (screen) {
        Screen.HOME -> lobby()
        Screen.STORY -> story()
        Screen.FREE, Screen.SPAR -> opponents(screen == Screen.SPAR)
        Screen.GYM -> training()
        Screen.TRAIL -> expedition.menu()
        Screen.STATS -> statistics()
        Screen.GALLERY -> gallery()
        Screen.INFO -> briefing()
        Screen.HELP -> help()
        Screen.SETTINGS -> settings()
        Screen.PAUSE -> pauseMenu(requireNotNull(fight))
        Screen.RESULT -> result(requireNotNull(fight))
        Screen.ENDING -> ending()
        Screen.PLAY -> error("No menu during play")
    }

    private fun lobby(): Panel {
        val storyLabel = when {
            profile.routeOpen -> "觉醒挑战"
            profile.medals[Campaign.mainIds.last()] and 1 != 0 -> "收集剩余星星"
            else -> "第 ${Campaign.number(profile.last)} 关"
        }
        val rivals = Campaign.mainIds.count { profile.medals[it] and 1 != 0 } +
            TrailBoss.entries.count(trail::unlocked) + if (profile.awoken) 1 else 0
        val trip = when {
            !profile.awoken -> "觉醒后开放"
            trail.stage in setOf(TrailStage.NODE, TrailStage.REWARD, TrailStage.MAP) -> "继续第 ${trail.depth + 1} 层"
            else -> "3 章 · 15 层"
        }
        return menu("奶拳", "键鼠版  /  $rules", listOf(
            item("story", "剧情模式", "$storyLabel · ${profile.stars}/36 ★", accent = "gold"),
            item("free", "自由对战", "已击败 $rivals/16 位对手"),
            item("gym", "训练场", "入门 · 陪练 · 连招"),
            item("trail", "无尽远征", trip, profile.awoken, "red"),
            item("gear", "我的拳套", "${trail.soul.glove.label} · ${trail.soul.perk.label}"),
            item("stats", "战绩图鉴", "${profile.played} 场 · ${profile.won} 胜"),
            item("help", "玩法说明", "键位与攻防技巧"),
            item("settings", "游戏设置", "画面 · 声音 · 攻防"),
            item("daily", "每日签到", daily.description, daily.available, "gold"),
            item("upgrade", "蛙魂升级", "天赋 ${(0..2).sumOf(trail.soul::level)}/9 · 专长", accent = "green"),
            item("shop", "拳套商店", "已拥有 ${SoulGlove.entries.count(trail.soul::owns)}/${SoulGlove.entries.size}"),
            item("lesson", "新手教学", "跟着提示练习出拳和闪避")
        ), back = "", detail = profile.warning)
    }

    private fun story(): Panel {
        val allCleared = profile.medals[Campaign.mainIds.last()] and 1 != 0
        val next = if (allCleared) FinalRoute.firstMissing(profile.medals) else profile.last
        val rows = buildList {
            if (profile.routeOpen)
                add(item("secret", "觉醒奶蛙", if (profile.awoken) "重返终极擂台" else "挑战真结局", accent = "gold", art = art(22)))
            for (id in Campaign.mainIds) {
                val b = Campaign[id]
                val open = id <= profile.last
                val label = "${Campaign.number(id).toString().padStart(2, '0')}  ${b.name}"
                val sub = when {
                    !open -> "通过上一关后解锁"
                    !profile.routeOpen && id == next -> if (allCleared) "补星" else "当前关卡"
                    else -> b.base.label + "弱点"
                }
                add(item("story_$id", label, if (open) "${stars(profile.medals[id])}   $sub" else sub, open,
                    if (!profile.routeOpen && id == next) "gold" else "", art(id)))
            }
            if (!profile.routeOpen) add(item("secret", "觉醒奶蛙", "还需 ${36 - profile.stars} 颗星", false))
        }
        return menu("剧情模式", "主线 ${profile.stars} / 36 ★  ·  $rules", rows,
            detail = "获胜解锁下一关。两个挑战可分局完成，失败也保留已拿到的挑战星。")
    }

    private fun opponents(spar: Boolean): Panel {
        val items = buildList {
            for (b in TrailBoss.entries) {
                val available = trail.unlocked(b)
                val description = when {
                    !available -> "在远征中击败${b.label}后解锁"
                    spar -> b.tip
                    else -> "终招 · ${b.surgeTitle}"
                }
                add(item((if (spar) "sparBoss_" else "boss_") + b.name, b.label, description, available, "red", art(b.level, b)))
            }
            for (id in Campaign.mainIds + 22) {
                val b = Campaign[id]
                val available = if (id == 22) profile.awoken else spar || profile.medals[id] and 1 != 0
                val description = when {
                    id == 22 -> if (available) "模仿反击" else "完成觉醒真结局后解锁"
                    !available -> "通过剧情第 ${Campaign.number(id)} 关解锁"
                    else -> "${Temperament[b.form].style} · ${b.base.label}弱点"
                }
                add(item((if (spar) "spar_" else "free_") + id, b.name, description, available, art = art(id)))
            }
            if (!spar) {
                add(item("endless", "无尽连战", if (profile.awoken) "随机对手 · 挑战连胜" else "觉醒后开放", profile.awoken, "gold"))
                add(item("chaos", "混搭连战", if (profile.awoken) "随机护甲 · 跨形态借招" else "觉醒后开放", profile.awoken, "gold"))
            }
        }
        val empty = items.none { it["enabled"] == true }
        val list = if (empty) listOf(item("story", "前往剧情模式", "击败第一位对手，解锁自由对战", accent = "gold")) + items else items
        return menu(if (spar) "自由陪练" else "自由对战",
            if (spar) "不限时 · 不扣血 · 练习常规招式" else "仅可选择已击败的对手 · 不影响剧情与远征进度",
            list.sortedByDescending { it["enabled"] == true })
    }

    private fun training(): Panel = menu("训练场", "专项训练 ${profile.learned.countOneBits()} / ${GymSkill.entries.size}  ·  先看示范再跟练，Enter 跳过示范",
        buildList {
            add(item("lesson", "新手教学", if (profile.tutorial) "重温出拳、防守和闪避" else "第一次玩从这里开始", accent = "gold"))
            add(item("spar", "自由陪练", "不限时、不扣血，Esc 退出练习", accent = "green"))
            GymSkill.entries.sortedByDescending { it == GymSkill.READ }.forEach { s ->
                val done = profile.learned and s.mask != 0
                add(item("drill_${s.name}", s.title + if (done) "  ✓" else "", s.call, accent = if (done) "green" else ""))
            }
        })

    private fun records(id: Int): String {
        val row = profile.records[id]
        val best = row.best?.let { "最高 ${it.score} 分" } ?: "暂无战绩"
        val time = row.fastest?.let { " · 最快 ${clock(it.centis)}" }.orEmpty()
        return best + time
    }

    private fun statistics(): Panel {
        val medals = listOf("初胜" to (profile.won > 0), "完美防守" to profile.perfect, "全靶连打" to profile.flurry,
            "连胜三场" to (profile.record >= 3), "满星" to profile.routeOpen, "镜中人" to profile.awoken)
            .filter { it.second }.joinToString(" · ") { it.first }.ifEmpty { "暂无勋章" }
        return menu("战绩图鉴", "${profile.won} 胜 / ${profile.played} 场  ·  ${profile.hits} 次命中  ·  最高 ${profile.high} 分",
            buildList {
                add(item("gallery", "奶蛙图鉴", "招式与弱点", accent = "gold"))
                add(item("mirror", "奶镜", if (profile.awoken) "摆姿势 · 拍照 · 录像" else "完成觉醒真结局后解锁", profile.awoken, "green"))
                add(item("story", "剧情挑战", "${profile.stars} / 36 ★"))
                for (id in Campaign.mainIds + 22) {
                    val open = if (id == 22) profile.routeOpen else id <= profile.last
                    val prefix = if (id == 22) "" else stars(profile.medals[id]) + "   "
                    add(item(if (id == 22) "secret" else "story_$id", Campaign[id].name, prefix + records(id), open, art = art(id)))
                }
            }, detail = "连胜纪录 ${profile.record} 场  ·  远征最佳 ${trail.bestWins} 胜\n$medals")
    }

    private fun gallery(): Panel = menu("奶蛙图鉴", "选择对手进入陪练 · 陪练不解锁自由对战",
        buildList {
            for (id in Campaign.mainIds) {
                val b = Campaign[id]
                val t = Temperament[b.form]
                add(item("spar_$id", b.name, "第 ${Campaign.number(id)} 关 · ${t.style}\n${b.base.label}护甲 ${b.armor} 点 · 发怒时最多连攻 ${t.flurry} 拳",
                    art = art(id)))
            }
            for (b in TrailBoss.entries) {
                val open = trail.unlocked(b)
                add(item("sparBoss_${b.name}", b.label, b.tip + if (open) "" else " · 远征击败后可陪练", open, "red", art(b.level, b)))
            }
            add(item("spar_22", "觉醒奶蛙", "模仿反击 · 完成真结局后可陪练", profile.awoken, art = art(22)))
        })

    private fun briefing(): Panel {
        val b = Campaign[level]
        val sub = when (mode) {
            Mode.STORY -> "第 ${Campaign.number(level)} 关  ·  ${stars(profile.medals[level])}  ·  $rules"
            Mode.SECRET -> "觉醒挑战  ·  $rules"
            else -> "自由对战  ·  $rules"
        }
        val rival = boss
        val detail = when {
            rival != null -> "${rival.tip}。\n生命降至 30% 时发动「${rival.surgeTitle}」。${rival.challenge}"
            mode == Mode.STORY -> {
                val earned = profile.medals[level]
                val a = if (earned and 2 != 0) "★" else "☆"
                val c = if (earned and 4 != 0) "★" else "☆"
                val goals = "$a ${b.a.label}    $c ${b.b.label}"
                if (level == Campaign.mainIds.first() && earned and 1 == 0) {
                    val tip = if (earned and 2 == 0) "先打肚皮破甲。" else "点按肚皮，再按住鼠标向上拖出上勾拳。"
                    "$AIM\n$defend$tip\n$goals"
                } else "$goals\n${b.guideFor(earned, profile.readRings)}\n${records(level)}"
            }
            level == 22 -> "它会模仿沿途遇见的奶蛙。观察姿态变化，趁切换形态时抢攻。"
            else -> b.guideFor(0, profile.readRings)
        }
        return menu(currentName, sub,
            listOf(item("fight", if (mode == Mode.SECRET) "接受挑战" else "开始对战",
                "对手生命 ${b.health} · ${b.duration.toInt()} 秒", accent = "gold"),
                item("rings", rules, if (profile.readRings) "切换为经典格挡" else "切换为红黄攻防")),
            detail = detail, art = art(level, rival))
    }

    private fun help(): Panel = menu("玩法说明", AIM,
        listOf(
            item("lesson", "新手教学", "跟练出拳、防守和闪避。Esc 暂停。", accent = "gold"),
            item("gym", "训练场", "选一招看示范，或找奶蛙陪练。"),
            item("rings", "当前 · $rules", "${defend}点击切换规则。"),
            item("drill_READ", "看圈攻防", "打红圈，黄圈按 A 左闪、S 下闪或 D 右闪，金圈出现就反击。"),
            item("drill_HEAVY", "左右勾拳", "无需瞄准。左键右拖、右键左拖，按满 0.18 秒松开。"),
            item("drill_SPRING", "上勾拳", "无需瞄准。按住左键或右键上拖，按满 0.18 秒松开。"),
            item("drill_ESCAPE", "摆脱眩晕", "交替按 A、D 或交替点击左右键，共 6 次。"),
            item("drill_FINISH", "拳域与终结", "能量满按空格。击倒后连打，最后长按到拳套亮金再松开。")
        ), detail = "Q 左防 · E 右防 · Q + E 双防 · 按住 T 挑衅")

    private fun settings(): Panel = menu("游戏设置", "设置会自动保存在本机",
        listOf(
            item("rings", rules, if (profile.readRings) "红圈出拳，黄圈闪避" else "看盾牌方向，用 Q、E 防守"),
            item("focus", "连招提示", focusNames[profile.focus]),
            item("arena", "擂台场景", ArenaChoice.labels[profile.arena]),
            item("fullscreen", "切换全屏", "窗口 / 全屏"),
            item("volume_-1", "−  音效  ${profile.volume * 10}%", enabled = profile.volume > 0),
            item("volume_1", "＋  音效  ${profile.volume * 10}%", enabled = profile.volume < 10),
            item("music_-1", "−  音乐  ${profile.music * 10}%", enabled = profile.music > 0),
            item("music_1", "＋  音乐  ${profile.music * 10}%", enabled = profile.music < 10),
            item("quit", "退出游戏", accent = "red")
        ), detail = profile.warning)

    private fun pauseMenu(f: Fight): Panel {
        val tip = when {
            f.surge != null -> f.surge!!.kind.challenge
            practice != null -> practice!!.skill.call
            f.phase == Phase.INTRO -> "继续后按 Enter 跳过入场。"
            f.resolved -> "胜负已定，终结阶段只追加技巧分。"
            mode == Mode.LESSON -> f.lessonAction(null, false)
            else -> f.opponentGuide()
        }
        val goals = if (mode == Mode.STORY) "\n${f.goalText(f.bout.a)}    ${f.goalText(f.bout.b)}" else ""
        return menu("已暂停", "$currentName  ·  ${if (f.readRings) "红黄攻防" else "经典格挡"}",
            buildList {
                add(item("resume", "继续对战", "Esc 返回擂台", accent = "gold"))
                if (f.trail == null) {
                    add(item("retry", "重新开始", "本次计数重置"))
                    add(item("select", if (mode == Mode.TRAIN || mode == Mode.LESSON) "返回训练场" else "重新选关"))
                } else if (f.trail.master != true || f.resolved) add(item("trail", "返回远征"))
                val forfeit = f.trail?.master == true && !f.resolved
                add(item("home", if (forfeit) "认输并返回主页" else "返回主页",
                    if (forfeit) "抢店失败，本次远征结束" else "", accent = if (forfeit) "red" else ""))
            }, detail = "$tip$goals\n直拳瞄准点按 · 勾拳免瞄准，左键右拖、右键左拖，向上拖出上勾拳\nA 左闪 · S 下闪 · D 右闪 · Q 左防 · E 右防")
    }

    private fun result(f: Fight): Panel {
        if (mode == Mode.LESSON) {
            val next = profile.last
            return menu("新手教学完成", "${defend}看到金圈就反击。", listOf(
                if (profile.medals[next] and 1 == 0)
                    item("story_$next", "挑战剧情第 ${Campaign.number(next)} 关", Campaign[next].name, accent = "gold")
                else item("story", "前往剧情模式", "选择关卡重温战斗", accent = "gold"),
                item("retry", "再练一次"),
                item("select", "返回训练场"),
                item("home", "返回主页")
            ))
        }
        val story = mode == Mode.STORY
        val title = when {
            f.won -> "获胜  ·  $currentName"
            else -> "惜败  ·  $currentName"
        }
        val score = "${f.score} : ${f.enemyScore}  ·  ${clock(f.clearCentis)}  ·  ${f.hits} 次命中  ·  ${f.crits} 次暴击"
        val detail = when {
            story -> "${f.goalText(f.bout.a)}    ${f.goalText(f.bout.b)}\n累计 ${stars(profile.medals[level])}  ·  ${records(level)}"
            mode == Mode.EXPEDITION -> trail.message
            mode == Mode.CHAOS || mode == Mode.ENDLESS -> "本次连胜 $streak 场 · 最高 ${profile.record} 场"
            mode == Mode.SECRET && f.won -> "已完成真结局，解锁奶镜、破晓拳套、无尽远征和连战。"
            else -> f.resultReason
        }
        return menu(title, score, buildList {
            if (mode == Mode.EXPEDITION) add(item("trail", "返回远征", accent = "gold"))
            else {
                if (f.won && story) add(item("next", when {
                    profile.routeOpen -> "挑战觉醒奶蛙"
                    profile.medals[Campaign.mainIds.last()] and 1 != 0 -> "继续补星"
                    else -> "下一关"
                }, accent = "gold"))
                if (f.won && (mode == Mode.CHAOS || mode == Mode.ENDLESS))
                    add(item("next", "下一场", accent = "gold"))
                add(item("retry", "再来一局", accent = if (!f.won) "gold" else ""))
                add(item("select", if (mode == Mode.TRAIN) "返回训练场" else "重新选关"))
            }
            add(item("home", "返回主页"))
        }, detail = detail)
    }

    private fun ending(): Panel = menu("镜中人", "真结局 · 觉醒奶蛙",
        listOf(item("ending", "碰拳谢幕", "解锁奶镜、破晓拳套、无尽远征与连战", accent = "gold")),
        detail = "它收起拳头，学着你最后一个动作，轻轻伸出拳套。", art = "frog/1.glb")
}
