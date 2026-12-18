package dev.naiquan

private const val MIN_SPEED = .95f
private const val MAX_SPEED = 2.8f
private const val MIN_STROKE = .23f
private const val MAX_STROKE = .48f

/** Speed in metres/second, stroke measured as a fraction of the wearer's comfortable reach. */
internal data class PowerGate(val speed: Float = 1.45f, val stroke: Float = .28f) {
    fun matches(peak: Float, path: Float, reach: Float): Boolean =
        peak.isFinite() && path.isFinite() && reach.isFinite() && reach > 0f && speed > 0f && stroke > 0f &&
            peak >= speed && path >= reach * stroke

    fun bounded(): PowerGate? {
        if (!speed.isFinite() || !stroke.isFinite() || speed <= 0f || stroke <= 0f) return null
        return PowerGate(speed.coerceIn(MIN_SPEED, MAX_SPEED), stroke.coerceIn(MIN_STROKE, MAX_STROKE))
    }
}

/** A pair of per-hand profiles. Raw samples live only inside this session. */
internal class PunchFit {
    private class Side {
        var base = PowerGate()
        var gate = base
        private val speeds = FloatArray(12)
        private val strokes = FloatArray(12)
        private var count = 0

        fun install(value: PowerGate) {
            base = value
            gate = base
            count = 0
        }

        fun observe(speed: Float, stroke: Float) {
            // Exclude clipped tracks, small rapid punches and implausible tracking jumps.
            if (stroke !in .24f..1.12f || speed !in .85f..6.5f) return
            // A quick short jab is not evidence for a higher speed threshold.
            // Likewise a slow extension cannot raise the required travel.
            speeds[count] = if (stroke < gate.stroke) minOf(speed, gate.speed) else speed
            strokes[count++] = if (speed < gate.speed) minOf(stroke, gate.stroke) else stroke
            if (count != speeds.size) return
            // Update once per complete batch. Sorting the two small buffers reuses their storage.
            count = 0
            fun adapt(samples: FloatArray, current: Float, baseline: Float): Float {
                samples.sort()
                val median = (samples[5] + samples[6]) * .5f
                return (current + (median - current) * .20f)
                    .coerceIn(current * .95f, current * 1.05f)
                    .coerceIn(baseline * .85f, baseline * 1.15f)
            }
            gate = PowerGate(adapt(speeds, gate.speed, base.speed), adapt(strokes, gate.stroke, base.stroke))
                .bounded() ?: base
        }
    }

    private val left = Side()
    private val right = Side()
    // Motion selects the matching saved profile before a trial. A set bit
    // means the position comes from a grip instead of a tracked palm.
    var inputMask = 0
    private var loadedMask = 0
    private fun handName(isLeft: Boolean): String {
        val pad = inputMask and (if (isLeft) 1 else 2) != 0
        return if (isLeft) (if (pad) "左柄" else "左手") else (if (pad) "右柄" else "右手")
    }
    private fun side(isLeft: Boolean) = if (isLeft) left else right
    fun gate(isLeft: Boolean): PowerGate = side(isLeft).gate
    fun baseline(isLeft: Boolean): PowerGate = side(isLeft).base
    fun observe(isLeft: Boolean, speed: Float, stroke: Float) {
        if (!trialActive) side(isLeft).observe(speed, stroke)
    }

    // Two ordinary punches per hand, then two deliberately stronger punches per hand.
    private val speeds = FloatArray(8)
    private val strokes = FloatArray(8)
    var trialStep = 0
        private set
    var trialActive = false
        private set
    var trialComplete = false
        private set
    var trained = false
        private set
    var fallback = false
        private set
    private var fallbackHint = ""
    private var correction = ""
    private enum class TrialIssue(val reason: String, val action: String) {
        SHORT("重拳拳程偏短", "收近胸前再打"),
        SLOW("重拳速度偏低", "收拳后立即加速"),
        BOTH("重拳拳程和速度不足", "收近再加速"),
        SIMILAR("轻重拳难区分", "普通拳放松，重拳加速")
    }
    val trialLeft get() = trialStep % 4 < 2
    val trialHeavy get() = trialStep >= 4
    private val switching get() = trialStep > 0 && trialStep % 2 == 0
    // Motion has already checked the grip and the tracked sides at this point.
    val trialResetHint: String
        get() = when {
            !trialActive -> trialHint
            correction.isNotEmpty() -> "双拳收回胸前再试"
            trialStep == 0 -> "双拳收至胸前，正视前方"
            switching -> "收回双拳 · 换${handName(trialLeft)}"
            else -> "已记入 · 双拳收回胸前"
        }
    val trialHint: String
        get() {
            if (!trialActive) return when {
                trialComplete && trialStep < 8 -> if (trained) "已跳过 · 沿用上次校准" else "已跳过试拳"
                !trialComplete -> "准备试拳"
                fallback -> fallbackHint
                else -> "试拳完成 · 左右手已校准"
            }
            val hand = if (switching) "换${handName(trialLeft)}" else handName(trialLeft)
            val force = if (trialHeavy) "自然重拳" else "普通直拳"
            return "$hand · $force ${trialStep % 2 + 1}/2"
        }

    /** Compare the first accepted heavy only with this hand's two ordinary
     * samples. The other hand and the previous fit cannot grade this attempt. */
    val trialAction: String
        get() {
            if (!trialActive) return when {
                !trialComplete -> "普通拳和重拳，每侧各两拳。"
                trialStep < 8 -> "随时可到训练场点「试拳校准」。"
                fallback -> correction
                else -> "自然重拳要收回再加速，不用等蓄力。"
            }
            if (correction.isNotEmpty()) return correction
            val step = trialStep
            if (step == 0) return "用${handName(true)}按平时拳速直打。"
            if (step < 4) return if (step == 2) "保持平时拳速，另一手留在胸前。"
                else "同一侧再打一次普通直拳，打完收回。"
            if (step != 5 && step != 7) return "这次打自然重拳。收拳后马上加速，不用蓄力。"
            val previous = step - 1
            val normal = previous - 4
            val path = strokes[previous]
            val speed = speeds[previous]
            return when {
                path < MIN_STROKE || path < (strokes[normal] + strokes[normal + 1]) * .5f ->
                    "上一拳已记入。起手收近胸前，再向前直打。"
                speed < MIN_SPEED || speed <= (speeds[normal] + speeds[normal + 1]) * .5f ->
                    "上一拳已记入。收拳后立即加速，不用蓄力。"
                else -> "同一侧再打一次重拳，保持舒适力度。"
            }
        }

    fun load(l: PowerGate = PowerGate(), r: PowerGate = PowerGate(), calibrated: Boolean = false) {
        // A skip belongs to this introduction. A dropped controller must
        // not immediately reopen it. An explicit new trial clears the skip.
        val skipped = loadedMask != inputMask && trialComplete && trialStep < 8
        loadedMask = inputMask
        cancel()
        trialComplete = skipped
        val leftGate = l.bounded()
        val rightGate = r.bounded()
        left.install(leftGate ?: PowerGate())
        right.install(rightGate ?: PowerGate())
        trained = calibrated && (leftGate != null || rightGate != null)
    }

    fun begin() {
        cancel()
        trialActive = true
    }

    fun cancel() {
        trialStep = 0
        trialActive = false
        trialComplete = false
        fallback = false
        fallbackHint = ""
        correction = ""
    }

    fun skip() {
        trialActive = false
        trialComplete = true
    }

    /** Returns the immediate correction, if any. A skip or interrupted trial keeps the old profile. */
    fun sample(s: Strike, reach: Float): String? {
        if (!trialActive) return null
        fun retry(reason: String, action: String): String {
            correction = action
            return reason
        }
        if (s.left != trialLeft) return retry("换${handName(trialLeft)}",
            "这拳未计入。用${handName(trialLeft)}出拳，另一手留在胸前。")
        if (s.dash || s.type != Punch.CROSS && s.type != Punch.JAB) {
            val reason = if (s.dash) "突进拳" else s.type.label
            return retry("${reason}未计入", "只用${handName(trialLeft)}，从胸前向正前方直打。")
        }
        if (!reach.isFinite() || reach <= 0f)
            return retry("臂展数据异常", "返回设置，重新测量「身高与臂展」。")
        if (!s.speed.isFinite() || !s.travel.isFinite() || s.travel < 0f)
            return retry("追踪不稳 · 未计入", "双拳回到视野内，收回胸前再试。")
        if (s.speed > 6.5f) return retry("速度超出范围 · 未计入", "放松手臂，用舒适力度直打。")
        val stroke = s.travel / reach
        if (stroke < .19f) return retry("拳程太短 · 未计入", "拳头先收近胸前，再向前直打。")
        if (stroke > 1.12f) return retry("拳程超出范围 · 未计入", "保持原地，向前舒适伸拳再收回。")
        if (s.speed < .67f) return retry("速度偏低 · 未计入",
            if (trialHeavy) "握拳收回后立即加速，不用蓄力。" else "按平时拳速直打，不用刻意放慢。")
        correction = ""
        speeds[trialStep] = s.speed
        strokes[trialStep] = stroke
        if (++trialStep < 8) return null
        var leftIssue = TrialIssue.SIMILAR
        var rightIssue = TrialIssue.SIMILAR
        fun measured(start: Int): PowerGate? {
            val end = start + 4
            fun midpoint(a: FloatArray) = (a[start] + a[start + 1] + a[end] + a[end + 1]) * .25f
            val candidate = PowerGate(midpoint(speeds), midpoint(strokes)).bounded() ?: return null
            // Validate the actual two-axis decision, after clamping. One
            // outlier must not make the other comfortable heavy miss. Similar
            // ranges are fine if the two speeds still separate both pairs.
            fun heavy(i: Int) = candidate.matches(speeds[i], strokes[i], 1f)
            if (heavy(start) || heavy(start + 1) || !heavy(end) || !heavy(end + 1)) {
                val short = minOf(strokes[end], strokes[end + 1]) < candidate.stroke
                val slow = minOf(speeds[end], speeds[end + 1]) < candidate.speed
                val issue = when {
                    short && slow -> TrialIssue.BOTH
                    short -> TrialIssue.SHORT
                    slow -> TrialIssue.SLOW
                    else -> TrialIssue.SIMILAR
                }
                if (start == 0) leftIssue = issue else rightIssue = issue
                return null
            }
            return candidate
        }
        val l = measured(0)
        val r = measured(2)
        fallback = l == null || r == null
        val sameInput = inputMask == 0 || inputMask == 3
        // A failed retry leaves that side's baseline and adaptation intact.
        // On first setup, only borrow an example from the same input type.
        if (l != null) left.install(l)
        else if (!trained) left.install(if (sameInput && r != null) r else PowerGate())
        if (r != null) right.install(r)
        else if (!trained) right.install(if (sameInput && l != null) l else PowerGate())
        if (fallback) {
            val side = when { l != null -> handName(false); r != null -> handName(true); else -> "两侧" }
            val source = when {
                trained -> "${side}沿用上次校准"
                sameInput && (l != null || r != null) -> "${side}暂用另一侧的校准值"
                else -> "${side}暂用默认值"
            }
            fallbackHint = "试拳结束 · $source"
            correction = if (l == null && r == null && leftIssue != rightIssue) {
                "${handName(true)}${leftIssue.action}，${handName(false)}${rightIssue.action}。"
            } else {
                val issue = if (l == null) leftIssue else rightIssue
                "${side}${issue.reason} · ${issue.action}"
            }
        }
        trained = trained || l != null || r != null
        trialActive = false
        trialComplete = true
        return null
    }
}
