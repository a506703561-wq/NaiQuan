package dev.naiquan

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.pico.spatial.ui.design.TextField
import kotlin.math.roundToInt

private val phrases = listOf("再来一拳", "我一般不笑", "刚才那把不算")
private val lettering = listOf("白字黑边", "黑金字", "彩色底条")
private val scenes = listOf("透明", "暖白", "拳馆", "实景")
private val formats = listOf("PNG  ·  512 × 512", "GIF  ·  384 × 384  ·  无声", "MP4  ·  1080 × 1080")

// Both entrances use the frame the wearer saw. Opening an existing GIF cut
// should pause playback without replacing a selection made earlier.
private fun MirrorStudio.openTrim() {
    if (!canGif || busy) return
    val current = frame
    val switching = output != MIRROR_LOOP
    output = MIRROR_LOOP
    frame = current
    if (switching && current !in firstFrame..lastFrame) {
        selectSeconds()
        playing = false
    }
    panels.tool = MirrorTool.TRIM
}

/** Keep output and save actions in the same right-hand locations while the left
 * attachment changes tools. No system activity is launched for an unsaved draft. */
@Composable internal fun ControlsUi.mirrorEdit() {
    val s = g.studio
    val ui = s.panels
    when (ui.tool) {
        MirrorTool.TEXT -> mirrorText()
        MirrorTool.PHRASES -> {
            title("预设短句")
            label(if (s.caption.isBlank()) "选一句放进画面" else "选一句替换原文，可撤销", 18, sub)
            for (phrase in phrases) key(phrase, s.caption == phrase) {
                s.caption = phrase
                ui.tool = MirrorTool.TEXT
            }
            key("返回文字编辑") { ui.tool = MirrorTool.TEXT }
        }
        MirrorTool.TRIM -> mirrorTrim()
        else -> {
            title("编辑", "在右侧保存", 9)
            key(if (s.caption.isEmpty()) "添加文字" else "编辑文字", true) { ui.tool = MirrorTool.TEXT }
            if (s.canGif) key("截取 GIF 动图") { s.openTrim() }
            key("构图  ·  "+listOf("大头", "半身", "全身")[s.framing]+"  ›") { s.framing = (s.framing+1)%3 }
            val scene = if (s.usingRoomPhoto) "房间照片" else scenes[s.background]
            key("背景  ·  $scene  ›") {
                // Never request a new room image in the editor. A previously
                // captured room can be reselected for this draft alone.
                val next = (1..4).map { (s.background+it)%4 }.first { index ->
                    (index != 3 || s.roomReady) && (index != 0 || s.output != MIRROR_VIDEO || s.transparentVideo)
                }
                s.background = next
            }
            if (s.output == MIRROR_VIDEO && s.background != 0) key(if (s.effects) "动作音效  ·  开" else "动作音效  ·  关") {
                s.effects = !s.effects
            }
            label(if (s.dirty) "想保留这次修改，请先保存" else "继续编辑会另存一份", 18, sub)
            key("返回取景") {
                if (s.dirty) ui.prompt = MirrorPrompt.DISCARD else { ui.clear(); s.discard() }
            }
            key("返回大厅") {
                if (s.dirty) ui.prompt = MirrorPrompt.EXIT else g.home()
            }
        }
    }
}

@Composable private fun ControlsUi.mirrorText() {
    val s = g.studio
    val text = s.caption
    val hasText = text.isNotBlank()
    title("文字", "${text.codePointCount(0, text.length)} / 24")
    // The native single-line field owns focus and IME composition. MirrorStudio
    // enforces the 24-codepoint limit without splitting a surrogate pair.
    TextField(value = text, onValueChange = { value: String -> s.caption = value; update() },
        modifier = Modifier.fillMaxWidth(), singleLine = true,
        placeholder = { label("输入文字，最多 24 字", 18, sub) })
    key("预设短句  ›") { s.panels.tool = MirrorTool.PHRASES }
    key("样式  ·  "+lettering[s.style]+"  ›", enabled = hasText) { s.style = (s.style+1)%3 }
    mirrorRow {
        key("缩小", false, 148, hasText && s.textScale > .55f) { s.textScale -= .1f }
        key("放大", false, 148, hasText && s.textScale < 1.8f) { s.textScale += .1f }
    }
    label(if (hasText) "在预览里拖动文字  ·  ${(s.textScale*100).roundToInt()}%"
        else "输入文字或选一句预设短句", 18, aqua)
    mirrorRow {
        key("左", false, 70, hasText) { s.moveText(-.04f, 0f) }
        key("右", false, 70, hasText) { s.moveText(.04f, 0f) }
        key("上", false, 70, hasText) { s.moveText(0f, -.04f) }
        key("下", false, 70, hasText) { s.moveText(0f, .04f) }
    }
    mirrorRow {
        key("撤销修改", false, 148, s.canUndo) { s.undo() }
        key("清空文字", false, 148, text.isNotEmpty()) { s.caption = "" }
    }
    key("返回编辑", true) { s.panels.tool = MirrorTool.MAIN }
}

@Composable private fun ControlsUi.mirrorTrim() {
    val s = g.studio
    title("截取 GIF", "${s.firstFrame+1}–${s.lastFrame+1} 帧")
    label("拖动时间轴选起点，再选时长", 18, sub)
    mirrorRow {
        for (sec in 1..3) key("$sec 秒", s.lastFrame-s.firstFrame+1 == s.fps*sec, 96,
            enabled = s.frameCount >= s.fps*sec) { s.selectSeconds(sec) }
    }
    mirrorRow {
        key("设为起点", false, 148, s.frame <= s.frameCount-s.fps) { s.firstFrame = s.frame }
        key("设为终点", false, 148, s.frame >= s.fps-1) { s.lastFrame = s.frame }
    }
    mirrorRow {
        key("起点 −1 帧", false, 148, s.firstFrame > 0) { s.firstFrame-- }
        key("起点 +1 帧", false, 148, s.firstFrame < s.frameCount-s.fps) { s.firstFrame++ }
    }
    mirrorRow {
        key("终点 −1 帧", false, 148, s.lastFrame >= s.fps) { s.lastFrame-- }
        key("终点 +1 帧", false, 148, s.lastFrame < s.frameCount-1) { s.lastFrame++ }
    }
    key(if (s.pingPong) "往返循环  ›" else "正向循环  ›") { s.pingPong = !s.pingPong }
    label("片尾不够时，起点会自动前移", 18, sub)
    key("保留选段并返回", true) { s.panels.tool = MirrorTool.MAIN }
}

@Composable internal fun ControlsUi.mirrorOutput() {
    val s = g.studio
    val ui = s.panels
    val video = s.output == MIRROR_VIDEO
    val loop = s.output == MIRROR_LOOP
    val transparent = s.background == 0
    val unavailable = s.sourceVideo && transparent && !s.transparentVideo
    val scope = when {
        video -> "保存整段视频"
        loop -> "只保存金色选段"
        s.frameCount > 1 -> "只保存当前帧"
        else -> "保存照片"
    }
    title("预览", scope, 8)
    if (s.frameCount > 1) {
        mirrorRow {
            key("图片", s.output == MIRROR_PHOTO, 96) {
                s.output = MIRROR_PHOTO
                if (ui.tool == MirrorTool.TRIM) ui.tool = MirrorTool.MAIN
            }
            key("GIF", s.output == MIRROR_LOOP, 96, s.canGif) { s.output = MIRROR_LOOP }
            if (s.sourceVideo) key("视频", video, 96, !unavailable) {
                s.output = MIRROR_VIDEO
                if (ui.tool == MirrorTool.TRIM) ui.tool = MirrorTool.MAIN
            }
        }
        mirrorRow {
            key("上一帧", false, 148, s.frame > 0) { s.stepFrame(-1) }
            key("下一帧", false, 148, s.frame < s.frameCount-1) { s.stepFrame(1) }
        }
        if (s.output != MIRROR_PHOTO) key(if (s.playing) "暂停预览" else if (loop) "播放选段" else "播放整段") {
            s.playing = !s.playing
        }
        else label("拖动时间轴，逐帧选图", 18, sub)
    }
    if (video && transparent) label("透明 WebM  ·  无声", 19, aqua)
    else label(formats[s.output], 19, aqua)
    if (loop && s.canGif && ui.tool != MirrorTool.TRIM) key("调整 GIF 选段") { s.openTrim() }
    if (unavailable) label("要保存或重录视频，请换背景", 18, gold)
    else if (video && !transparent) label("预览无声，有录音会随视频保存", 18, sub)
    val save = when {
        !s.previewReady -> "预览更新后可保存"
        s.dirty -> "保存到相册"
        else -> "再存一份"
    }
    key(save, true, enabled = s.previewReady && !(unavailable && video)) {
        if (s.needsNotice) ui.prompt = MirrorPrompt.SAVE else saveMirror()
    }
    // Retake repeats the original capture mode, not the current export format.
    // A live room still has to be acquired again after the previous shutter.
    val retake = when {
        s.background == 3 && !s.usingRoomPhoto -> "重新取景  ·  需再开实景"
        s.sourceVideo -> "重录视频"
        s.fps > 1 -> "重录动图"
        else -> "重拍照片"
    }
    key(retake, enabled = !unavailable) {
        if (s.dirty) ui.prompt = MirrorPrompt.RETAKE else { ui.clear(); s.retake() }
    }
    if (!s.dirty) key("查看作品") { openMirrorWorks() }
}
