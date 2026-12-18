package dev.naiquan

import android.content.pm.PackageManager

/** Corrections and first strokes use the same hand and intensity as the trial. */
internal fun trialPunchCall(left: Boolean, heavy: Boolean): String = when {
    heavy -> if (left) "menu_heavy_left" else "menu_heavy_right"
    else -> if (left) "menu_trial_left" else "menu_trial_right"
}

/** Submit the visible action, never a backlog of narration. CornerAudio owns
 * the playback edge, cooldown and cancellation when a menu loses focus. */
internal fun Club.menuPrompts() = menuVoice.submit(this)

internal class MenuVoice {
    private var page: Page? = null
    private var enteredAt = 0
    private var candidate: String? = null
    private var since = 0f
    private var priority = 2
    private var settle = 0.16f
    private var window = 5500
    private var cooldown = 3000

    private var previewRings: Boolean? = null
    private var previewLow: Boolean? = null
    // The bag and the abandon confirmation share the route's Stage page.
    // The panel assigns this on navigation; a dismissed overlay owns no voice.
    var trailPanel = ""
    fun defense(read: Boolean) { previewRings = read }
    fun dodge(low: Boolean) { previewLow = low }

    private var refreshAt = 0f
    private var handsAllowed = false
    private var eyesAllowed = false
    private var faceAllowed = false
    private var scan: RoomScanGuide? = null

    // The scan description and permission queries can touch the Android
    // service. Sample them on the relevant page only, outside the play path.
    private fun access(g: Club) {
        if (g.time < refreshAt) return
        refreshAt = g.time + if (g.page == Page.SCAN) .24f else 1f
        if (g.page == Page.SCAN) scan = g.scanGuide
        if (g.page == Page.HOME || g.page == Page.SETTINGS || g.page == Page.SCAN)
            handsAllowed = g.context.checkSelfPermission(Motion.HAND) == PackageManager.PERMISSION_GRANTED
        if (g.page == Page.SETTINGS) {
            eyesAllowed = g.context.checkSelfPermission(Motion.EYE) == PackageManager.PERMISSION_GRANTED
        }
        if (g.page == Page.SETTINGS || g.page == Page.MIRROR) faceAllowed = g.facePermission
    }

    fun submit(g: Club) {
        if (page != g.page) {
            if (page == Page.TRAIL) trailPanel = ""
            page = g.page
            enteredAt = g.revision
            candidate = null
            refreshAt = 0f
        }
        if (g.guide != GuideTopic.DEFENSE) previewRings = null
        if (g.guide != GuideTopic.DODGE) previewLow = null
        priority = 2
        settle = .16f
        window = 5500
        cooldown = 3000
        val key = when {
            !g.book.voice || g.mirrorRoute.away -> null
            g.error.isNotEmpty() -> urgent("menu_restart")
            g.loading || g.page == Page.MIRROR && g.studio.media.micActive -> null
            g.page == Page.PLAY -> live(g)
            else -> {
                access(g)
                menu(g)
            }
        }
        if (candidate != key) {
            candidate = key
            since = g.time
        }
        if (key != null && g.time - since >= settle) {
            g.audio.remind(key, priority, windowMs = window, cooldownMs = cooldown)
        }
    }

    private fun urgent(key: String, delay: Float = 0f): String {
        priority = 5
        settle = delay
        return key
    }

    private fun navigation(key: String): String {
        priority = 1
        settle = .34f
        cooldown = 6000
        return key
    }

    private fun action(key: String): String {
        priority = 3
        settle = .05f
        cooldown = 850
        return key
    }

    private fun tracking(m: Motion): String {
        if (!m.headValid) return urgent("menu_head", .28f)
        val hint = m.trackingGuide
        return urgent(when {
            "松开左柄" in hint -> "menu_release_left"
            "松开右柄" in hint -> "menu_release_right"
            "左手柄" in hint && "右手" !in hint -> "menu_left_pad"
            "右手柄" in hint && "左手" !in hint -> "menu_right_pad"
            "手部追踪" in hint -> "menu_permit_hand"
            "双手柄" in hint -> "menu_pads"
            "左手" in hint && "右手" !in hint -> "menu_left"
            "右手" in hint && "左手" !in hint -> "menu_right"
            else -> "menu_hands"
        }, .34f)
    }

    // Do not stop a legitimate one-hand finish or a single tracked punch.
    // The bout decides whether its clock actually paused.
    private fun live(g: Club): String? {
        val f = g.fight ?: return null
        val m = g.motion
        return when {
            f.phase == Phase.IMPACT || f.phase == Phase.VICTORY || f.phase == Phase.RESULT -> null
            !m.headValid -> tracking(m)
            f.allowAuto -> urgent("menu_auto")
            f.phase == Phase.BARRAGE -> if (m.left == null && m.right == null && f.barrageLeft > 0f)
                urgent("menu_lost_clock", .26f) else null
            f.paused -> tracking(m)
            else -> null
        }
    }

    private fun menu(g: Club): String? {
        val m = g.motion
        if (!m.headValid) return tracking(m)
        if (g.endingAssist) return urgent("menu_continue")
        val notice = g.menuPermissionHint
        if (notice.isNotEmpty()) return when {
            "空间" in notice -> "menu_permit_room"
            "眼动" in notice -> "menu_permit_eye"
            "面捕" in notice -> "menu_permit_face"
            else -> "menu_permit_hand"
        }
        g.guide?.let { return guide(g, it) }
        return when (g.page) {
            Page.HOME -> navigation(when {
                m.controllers -> "menu_home_pad"
                !handsAllowed -> "menu_permit_hand"
                else -> "menu_home"
            })
            Page.SELECT -> when {
                g.mode == Mode.TOUR -> navigation("menu_select")
                g.mode == Mode.FREE && !g.freeRosterBossTab -> navigation("menu_free")
                else -> null
            }
            Page.TRAIL -> trail(g.trail)
            Page.INFO -> navigation(when {
                g.freeBoss != null -> "menu_info"
                g.level == 21 -> "menu_domain"
                g.book.readRings && g.level == 17 -> "menu_hug_low"
                Campaign[g.level].armor > 0 -> "menu_armor"
                else -> "menu_info"
            })
            Page.SCAN -> scanKey(g)
            Page.CALIBRATE -> calibration(m)
            Page.READY -> ready(g)
            Page.PAUSE -> paused(g)
            Page.RESULT -> result(g)
            Page.GYM -> if (g.revision == enteredAt && g.gymIndex == 0) navigation("menu_gym")
                else skill(GymSkill.entries[g.gymIndex],g.book.readRings)?.let(::navigation)
            Page.GEAR -> null // Previous gear voice mentions retired star unlocks.
            Page.ALBUM -> navigation(if (g.gallery.state.value.source) "menu_album_source" else "menu_album")
            Page.RECORDS -> navigation("menu_records")
            Page.STATS -> navigation(when {
                g.showHonours && g.book.heartUnlocked && !g.book.lobbyEgg -> "menu_heart"
                g.showHonours -> "menu_honours"
                else -> "menu_stats"
            })
            Page.SETTINGS -> settings(g)
            Page.WAKE -> wake(g)
            Page.ENDING -> ending(g)
            Page.MIRROR -> mirror(g)
            Page.PLAY -> null
        }
    }

    /** Speak the confirmed stop only. Hovering another lane, equipping an
     * item, or buying from the same shop must never narrate a new route. */
    private fun trail(run: TrailRun): String? {
        if (trailPanel == "abandon") return action("menu_trail_abandon")
        // Retire the two-difficulty prompt and the unlimited blessing hint.
        // The latter is still correct inside a restored pre-rank expedition.
        if (trailPanel == "bag" && !run.legacy) return null
        val key = if (trailPanel == "bag") "menu_trail_bag" else when (run.stage) {
            TrailStage.START -> null
            TrailStage.MAP -> when {
                run.choices.singleOrNull()?.kind == TrailKind.BOSS -> "menu_trail_boss_ahead"
                run.hp * 3 <= run.build.maxHp && run.choices.any { it.kind == TrailKind.REST } ->
                    "menu_trail_rest_ahead"
                run.depth % TrailMap.CHAPTER_SIZE == 0 -> "menu_trail_map"
                else -> null
            }
            TrailStage.NODE -> when (run.node?.kind) {
                TrailKind.FIGHT -> if (run.wins == 0) "menu_trail_fight" else null
                TrailKind.ELITE -> "menu_trail_elite"
                TrailKind.EVENT -> "menu_trail_event"
                TrailKind.FORGE -> null
                // The old narration says tapping a card buys it immediately.
                // Physical shelves now explain the tray on the item itself.
                TrailKind.SHOP -> if(run.warnings==0 && !run.robbery && !run.robbed &&
                    run.offers.isEmpty()) "menu_trail_shop_done" else null
                TrailKind.REST -> "menu_trail_rest"
                TrailKind.CACHE -> "menu_trail_reward"
                // The opponent's entrance owns its tactical call.
                TrailKind.BOSS, null -> null
            }
            TrailStage.REWARD -> "menu_trail_reward"
            TrailStage.LOST -> "menu_trail_lost"
            TrailStage.CLEAR -> "menu_trail_clear"
        }
        if (key == null) return null
        navigation(key)
        settle = .42f
        cooldown = 30_000
        return key
    }

    private fun scanKey(g: Club): String? {
        val current = scan ?: return null
        return when {
            !g.motion.headValid -> tracking(g.motion)
            g.arena.walk.busy -> null
            g.arena.walk.adjusted -> navigation("menu_scan_edit")
            current.requestPermission -> navigation("menu_permit_room")
            current.status=="正在匹配房间" -> navigation("menu_scan_match")
            // The recorded scan clip specifically requests a bare-hand pinch.
            // Controllers can grab a rail, a corner or the map with the trigger.
            g.motion.controllers || !handsAllowed -> null
            else -> navigation("menu_scan")
        }
    }

    private fun grip(hint: String): String? = when {
        "松开左柄" in hint -> "menu_release_left"
        "松开右柄" in hint -> "menu_release_right"
        "指节" in hint -> "menu_knuckles"
        "左手食指" in hint || "左手握拳" in hint -> "menu_close_left"
        "右手食指" in hint || "右手握拳" in hint -> "menu_close_right"
        else -> null
    }

    private fun calibration(m: Motion): String? {
        if (m.calibrationStage == 0) return null
        if (m.calibrationStage > 1 && !m.trackedHands) return tracking(m)
        val hint = m.calibrationHint
        return action(when {
            "重新定位地面" in hint -> "menu_floor"
            m.calibrationStage == 1 -> "menu_stand"
            "稍微收近" in hint -> "menu_relax"
            "保持前伸" in hint -> "menu_hold"
            m.calibrationStage == 3 -> grip(hint) ?: "menu_extend"
            else -> grip(hint) ?: "menu_fists"
        })
    }

    private fun trial(m: Motion): String {
        if (!m.trackedHands) return tracking(m)
        val hint = m.trialHint
        val correction = when {
            "重新试拳" in hint -> "menu_trial_reset"
            "臂展数据异常" in hint -> "menu_trial_reach"
            "拳程太短" in hint -> "menu_trial_short"
            "超出范围" in hint -> "menu_trial_long"
            "速度偏低" in hint -> "menu_trial_slow"
            "追踪不稳" in hint -> if (m.leftController && m.rightController) "menu_pads" else "menu_hands"
            "未计入" in hint || hint.startsWith("换") && !hint.contains("·") ->
                trialPunchCall(m.trialLeft,m.trialHeavy)
            else -> grip(hint)
        }
        return action(correction ?: when {
            m.trialReturning -> "battle_return"
            m.trialStep % 2 == 0 -> trialPunchCall(m.trialLeft,m.trialHeavy)
            m.trialHeavy -> "menu_heavy_again"
            else -> "menu_trial_again"
        })
    }

    private fun ready(g: Club): String {
        val m = g.motion
        if (m.trialActive) return trial(m)
        if (g.reviewingTrial) return when {
            !m.trialComplete -> "menu_trial_reset"
            "已校准" in m.trialHint -> "menu_trial_done"
            else -> "menu_trial_retry"
        }
        if (!g.scanned) return "menu_rescan"
        if (!g.canEnterFight) return tracking(m)
        if (m.controllers && !m.both) return tracking(m)
        if (g.continueFight) return "menu_ready_resume"
        if (g.nextSkill != null) return "menu_ready_skill"
        return when {
            g.mode == Mode.LESSON && m.trialComplete && m.trialStep < 8 -> "menu_trial_skip"
            g.mode == Mode.LESSON -> "menu_ready_lesson"
            g.mode == Mode.TRAIN -> "menu_ready_train"
            g.mode == Mode.CHAOS -> "menu_ready_chaos"
            g.level == 21 -> "menu_domain"
            m.leftController && m.rightController -> "menu_ready_pad"
            else -> "menu_ready"
        }
    }

    private fun settings(g: Club): String? {
        val m = g.motion
        if (g.scenePicker) return navigation(when {
            !g.vr -> "menu_arena_mr"
            !g.scanned -> "menu_arena_scan"
            else -> "menu_arena_vr"
        })
        if (g.trackingPanel) {
            if (m.aligningWrists) {
                if (!m.trackedHands) return tracking(m)
                val hint = m.wristHint
                return action(when {
                    "左手腕" in hint -> "menu_wrist_left"
                    "右手腕" in hint -> "menu_wrist_right"
                    else -> grip(hint) ?: "menu_wrist"
                })
            }
            return when {
                m.wristProgress >= 1f -> "menu_wrist_ok"
                !handsAllowed && !m.controllers -> "menu_permit_hand"
                m.controllers && !m.bodyValid -> navigation("menu_wrist_pad")
                m.legsValid -> "menu_body_ok"
                m.bodyValid -> "menu_body_check"
                else -> navigation("menu_body_pair")
            }
        }
        return navigation(when {
            !handsAllowed && !m.controllers -> "menu_permit_hand"
            !faceAllowed -> "menu_permit_mic"
            !eyesAllowed -> "menu_permit_eye"
            else -> return null
        })
    }

    private fun paused(g: Club): String {
        val f = g.fight ?: return "menu_pause"
        return when {
            !g.scanned -> "menu_rescan"
            f.phase == Phase.IMPACT || f.phase == Phase.VICTORY -> "menu_pause_close"
            f.phase == Phase.BARRAGE && f.barrageLeft > 0 -> "menu_pause_air"
            f.phase == Phase.FINISH || f.phase == Phase.BARRAGE -> "menu_pause_finish"
            !g.motion.both -> tracking(g.motion)
            f.canSkip || g.practice?.canSkip == true -> "menu_pause_skip"
            f.readRing == ReadRing.HIT -> "menu_pause_red"
            f.readRing == ReadRing.EVADE -> if (f.dodge == Dodge.DUCK) "menu_pause_low" else "menu_pause_side"
            else -> "menu_pause"
        }
    }

    private fun result(g: Club): String? {
        val won = g.fight?.won == true
        return when (g.mode) {
            Mode.LESSON -> "menu_lesson_done"
            Mode.EXPEDITION -> when {
                !won -> "menu_trail_lost"
                g.fight?.trail?.master == true -> "menu_trail_won"
                g.trail.stage == TrailStage.REWARD -> "menu_trail_won"
                g.trail.stage == TrailStage.CLEAR -> "menu_trail_clear"
                else -> "menu_endless_win"
            }
            Mode.CHAOS, Mode.ENDLESS -> if (won) "menu_endless_win" else "menu_endless_loss"
            Mode.FREE, Mode.TRAIN -> "menu_free_result"
            Mode.SECRET -> if (won || g.fight == null && g.book.awoken) "menu_secret_win" else "menu_secret_retry"
            Mode.TOUR -> when {
                !won -> "menu_retry"
                g.secretOpen -> null
                g.level == 21 -> "menu_stars"
                g.book.medals[g.level] != 7 -> "menu_stars"
                else -> "menu_win"
            }
        }
    }

    private fun guide(g: Club, topic: GuideTopic): String? = when (topic) {
        GuideTopic.INPUT -> "menu_guide_input"
        GuideTopic.POWER -> "menu_guide_power"
        GuideTopic.DEFENSE -> {
            val paused = g.page == Page.PAUSE
            val drill = if (paused) g.practice?.skill else GymSkill.entries.getOrNull(g.gymIndex)
            val rings = previewRings ?: when {
                paused && g.fight?.readRing != null || drill == GymSkill.READ -> true
                drill == GymSkill.ARMOR -> false
                paused -> g.fight?.readRings ?: g.book.readRings
                else -> g.book.readRings
            }
            // Only narrate a specific action when it is still on screen.
            val f = g.fight.takeIf { paused }
            when {
                f == null -> null
                f.rescue -> "battle_rescue"
                rings -> f.readRing?.spokenCall(f.readPart,f.dodge)
                f.guard == Guard.BOTH -> "battle_both"
                f.guard == Guard.LEFT -> "battle_violet_left"
                f.guard == Guard.RIGHT -> "battle_violet_right"
                else -> null
            }
        }
        GuideTopic.DODGE -> when (previewLow) {
            true -> action("coach_retry_duck")
            false -> action("coach_retry_side")
            null -> "menu_guide_dodge"
        }
        GuideTopic.BREAK -> "menu_guide_break"
        GuideTopic.FOLLOW -> "menu_guide_follow"
        GuideTopic.DASH -> "menu_guide_dash"
        GuideTopic.MOOD -> if (g.book.readRings) null else "menu_guide_mood"
        GuideTopic.STUN -> "menu_guide_stun"
        GuideTopic.TAUNT -> "menu_guide_taunt"
        GuideTopic.DOMAIN -> "menu_domain"
        GuideTopic.ENERGY -> "menu_guide_energy"
        GuideTopic.FINISH -> "menu_guide_finish"
        GuideTopic.SCORE -> "menu_guide_score"
    }

    private fun skill(s: GymSkill, rings: Boolean): String? = when (s) {
        GymSkill.HEAVY -> "menu_skill_heavy"
        GymSkill.GUARD -> "menu_skill_guard"
        GymSkill.RUSH -> "menu_skill_rush"
        GymSkill.SPRING -> "menu_skill_spring"
        GymSkill.CHAIN -> "menu_skill_chain"
        GymSkill.PRESS -> "menu_skill_press"
        GymSkill.SHAKE -> "menu_skill_shake"
        GymSkill.ARMOR -> "menu_skill_armor"
        GymSkill.TARGET -> "menu_skill_target"
        GymSkill.ESCAPE -> "menu_guide_stun"
        GymSkill.BREACH -> if (rings) "menu_domain" else "menu_skill_breach"
        GymSkill.FINISH -> "menu_skill_finish"
        GymSkill.READ -> null
    }

    private fun wake(g: Club): String {
        val m = g.motion
        return when {
            g.age < 8f -> navigation("menu_wake")
            !m.trackedHands -> tracking(m)
            // The hidden bout skips its normal intro after accepting the invitation.
            g.secretAccepted && g.age >= 11f -> {
                window = ((15f - g.age) * 1000f).toInt().coerceAtLeast(1)
                navigation("menu_style_awake")
            }
            g.secretAccepted -> action(if (m.controllers) "menu_wake_release" else "menu_wake_ready")
            m.controllers -> "menu_wake_pad"
            else -> "menu_wake_touch"
        }
    }

    private fun ending(g: Club): String? {
        val m = g.motion
        if (g.stage >= 3) return null
        if (!m.trackedHands) return tracking(m)
        return when (g.stage) {
            0 -> when {
                g.age < 1.3f -> null
                g.age < 3f -> action("menu_ending_look")
                m.controllers -> "menu_ending_pad"
                else -> "menu_ending_touch"
            }
            1 -> when {
                g.age < 5f -> "menu_ending_tilt"
                g.age < 10f -> "menu_ending_laugh"
                m.controllers -> "menu_ending_pads"
                else -> "menu_ending_palms"
            }
            else -> if (m.controllers) "menu_ending_release" else "menu_ending_fist"
        }
    }

    private fun mirror(g: Club): String? {
        val s = g.studio
        val ui = s.panels
        if (s.media.permissionPending) return "menu_mirror_allow"
        if (s.choosingPhoto) return null
        if (g.mirrorRoute.awaitingShutter) return action("menu_mirror_hold")
        if (s.exporting) return navigation("menu_mirror_saving")
        if (s.isRecording) {
            if (!g.motion.trackedHands) return urgent("menu_mirror_lost", .22f)
            if (s.countdown > 0) {
                window = 850
                cooldown = 0
                settle = 0f
                priority = 3
                return when (s.countdown) {
                    5 -> "menu_mirror_5"
                    4 -> "menu_mirror_4"
                    3 -> "menu_mirror_3"
                    2 -> "menu_mirror_2"
                    else -> "menu_mirror_1"
                }
            }
            return action(if (s.recordingVideo) "menu_mirror_record" else "menu_mirror_hold")
        }
        ui.prompt?.let {
            return when (it) {
                MirrorPrompt.ROOM -> "menu_mirror_room"
                MirrorPrompt.MIC -> "menu_mirror_mic"
                MirrorPrompt.SAVE -> "menu_mirror_save"
                MirrorPrompt.EXIT -> "menu_mirror_exit"
                MirrorPrompt.DISCARD, MirrorPrompt.RETAKE -> "menu_mirror_discard"
                MirrorPrompt.DELETE -> "menu_mirror_delete"
            }
        }
        val status = s.status
        if (ui.tool == MirrorTool.WORKS) return when {
            s.loadingWorks -> null
            "失败" in status -> "menu_mirror_work_fail"
            "已删除" in status -> "menu_mirror_deleted"
            "相册" in status -> "menu_mirror_library"
            s.works.isEmpty() -> "menu_mirror_empty"
            else -> navigation("menu_mirror_works")
        }
        if (s.hasDraft) {
            when (ui.tool) {
                MirrorTool.TEXT -> return "menu_mirror_text"
                MirrorTool.PHRASES -> return "menu_mirror_phrase"
                MirrorTool.TRIM -> return "menu_mirror_trim"
                else -> Unit
            }
            return when {
                "存储空间不足" in status -> "menu_mirror_storage"
                "请确认预览" in status || "预览已更新" in status -> "menu_mirror_check"
                "预览失败" in status -> "menu_mirror_preview_fail"
                "保存失败" in status || "未能保存" in status || "未允许保存" in status || "内存不足" in status -> "menu_mirror_fail"
                "不含录音" in status -> "menu_mirror_no_voice"
                !s.dirty -> "menu_mirror_saved"
                s.output == MIRROR_VIDEO && s.background == 0 ->
                    if (s.transparentVideo) "menu_mirror_transparent" else "menu_mirror_no_video"
                s.output == MIRROR_VIDEO -> "menu_mirror_video"
                s.output == MIRROR_LOOP -> "menu_mirror_gif"
                s.frameCount > 1 -> "menu_mirror_frame"
                else -> "menu_mirror_preview"
            }
        }
        return when {
            !g.motion.trackedHands -> tracking(g.motion)
            "重新拍摄" in g.mirrorRoute.note -> "menu_mirror_again"
            "已取消拍摄" in status || "已取消倒计时" in status -> "menu_mirror_cancel"
            "预览失败" in status -> "menu_mirror_preview_fail"
            "麦克风" in status && !s.media.micEnabled && "已关闭" !in status -> "menu_mirror_mic_off"
            "选房间照片" in status || "实景已中断" in status || "重新开启实景" in status -> "menu_mirror_room_off"
            "选图" in status && "取消" !in status || "请换一张" in status || "读取权限" in status ||
                "可读取的本机照片" in status -> "menu_mirror_photo_error"
            s.background == 3 && !s.roomReady -> "menu_mirror_room_wait"
            s.background == 3 -> "menu_mirror_room_on"
            s.background == 0 -> if (s.transparentVideo) "menu_mirror_transparent" else "menu_mirror_no_video"
            s.media.micEnabled -> "menu_mirror_mic_on"
            !faceAllowed && g.age >= 7f -> navigation("menu_permit_mic")
            else -> navigation("menu_mirror_finder")
        }
    }
}
