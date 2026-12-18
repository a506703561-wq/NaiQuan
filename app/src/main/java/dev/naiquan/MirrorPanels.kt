package dev.naiquan

import android.content.pm.PackageManager
import android.text.format.DateFormat
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.pico.spatial.ui.design.Slider
import kotlin.math.roundToInt

internal enum class MirrorTool { MAIN, TEXT, PHRASES, TRIM, WORKS }
internal enum class MirrorPrompt { ROOM, MIC, SAVE, EXIT, DISCARD, RETAKE, DELETE }

/** The three spatial attachments have separate compositions. Own this state in
 * the wearer's session, so a new wearer never inherits a prompt or a selection. */
internal class MirrorPanelState {
    var tool by mutableStateOf(MirrorTool.MAIN)
    var prompt by mutableStateOf<MirrorPrompt?>(null)
    var page by mutableIntStateOf(0)
    var selected by mutableStateOf<MirrorWork?>(null)
    var exitAfter by mutableLongStateOf(-1L)
    fun clear() {
        tool = MirrorTool.MAIN
        prompt = null
        page = 0
        selected = null
        exitAfter = -1L
    }
}

@Composable internal fun mirrorRow(content: @Composable RowScope.() -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically, content = content)
}

@Composable internal fun ControlsUi.mirrorSide(left: Boolean) {
    val s = g.studio
    val ui = s.panels
    val prompt = ui.prompt
    if (!left && ui.tool == MirrorTool.WORKS) {
        DisposableEffect(s) { onDispose { s.clearThumbnail() } }
    }
    when {
        g.mirrorRoute.awaitingShutter -> if (!left) label("请保持姿势", 21, aqua)
        s.isRecording -> if (!left) {
            title(s.shotName, icon = 8)
            val waiting = s.countdown > 0
            // Keep the discard button in one place as early finish becomes available.
            if (!waiting && s.mayFinishEarly) {
                label(if (s.canStop) "结束后可预览本段" else "录满 1 秒可提前结束", 18, aqua)
                key("结束录制", true, enabled = s.canStop) { s.stopRecording() }
            }
            key(if (waiting) "取消倒计时" else "取消拍摄", skin = if (waiting) 1 else 2) { s.cancel() }
            if (!waiting) label("取消会丢弃本次拍摄", 18, sub)
        }
        s.exporting -> if (!left) {
            title("保存中", icon = 8)
            label(s.exportScope(), 19, aqua)
            label(if (ui.exitAfter >= 0) "保存成功后返回大厅" else "完成后可点「查看作品」", 18, sub)
        }
        s.choosingPhoto -> if (!left) {
            label(s.status, 21, aqua)
            key("返回大厅") { g.home() }
        }
        prompt != null -> when {
            !left -> mirrorConfirm(prompt)
            prompt == MirrorPrompt.DELETE -> ui.selected?.let { work ->
                title("所选作品", icon = 9)
                mirrorThumbnail(work)
                label(work.tag(), 20, aqua)
            }
            !s.hasDraft && ui.tool != MirrorTool.WORKS -> {
                title("取景预览", icon = 9)
                mirrorPicture(226)
            }
            else -> Unit
        }
        ui.tool == MirrorTool.WORKS -> mirrorWorks(left)
        s.hasDraft -> if (left) mirrorEdit() else mirrorOutput()
        left -> mirrorFinder()
        else -> mirrorShutter()
    }
}

@Composable internal fun ControlsUi.mirrorCenter() {
    val s = g.studio
    val ui = s.panels
    val previous = ui.exitAfter
    if (previous >= 0 && !s.exporting) {
        LaunchedEffect(previous, s.savedRevision) {
            if (ui.exitAfter == previous && g.page == Page.MIRROR) {
                ui.exitAfter = -1
                if (s.savedRevision > previous) { g.home(); update() }
            }
        }
    }
    when {
        g.mirrorRoute.awaitingShutter -> title("奶镜", "正在同步取景", 9)
        s.isRecording -> {
            val recover = s.trackingHint(g.motion)
            when {
                recover.isNotBlank() -> label(s.status, 20, gold, FontWeight.Bold)
                s.countdown > 0 -> mirrorRow {
                    label("${s.countdown}", 54, gold, FontWeight.Black)
                    label("${s.shotName} · 摆好动作", 22, cloud, FontWeight.Bold)
                }
                else -> {
                    label(s.status, 23, gold, FontWeight.Bold)
                    if (s.recordingVideo && s.media.micActive) label("麦克风收音中", 18, aqua)
                }
            }
        }
        ui.tool == MirrorTool.WORKS -> {
            title("奶镜作品", "本机相册", 9)
            if (ui.prompt == null && !s.loadingWorks && s.works.isNotEmpty())
                label("左侧选作品，右侧查看或分享", 18, sub)
        }
        s.hasDraft -> {
            val edit = !s.busy && ui.prompt == null
            mirrorPicture(382, edit && s.caption.isNotBlank())
            if (edit && s.frameCount > 1) {
                val end = s.frameCount - 1
                Slider(s.frame.toFloat(), { v -> s.frame = v.roundToInt(); update() },
                    Modifier.width(382.dp), 0f..end.toFloat())
                if (s.output == MIRROR_LOOP) {
                    // The regular slider's thumb centre is inset 16 dp on both ends.
                    val step = 350f / s.frameCount
                    Box(Modifier.width(350.dp).height(5.dp).background(sub.copy(alpha = .2f))) {
                        Box(Modifier.offset(x = (step*s.firstFrame).dp)
                            .width((step*(s.lastFrame-s.firstFrame+1)).dp).fillMaxHeight().background(gold))
                    }
                }
                val span = when (s.output) {
                    MIRROR_PHOTO -> "只存当前帧"
                    MIRROR_LOOP -> "选段 ${s.firstFrame+1}–${s.lastFrame+1} 帧"
                    else -> "保存整段"
                }
                label("第 ${s.frame+1} / ${s.frameCount} 帧   ·   $span", 18, aqua)
            }
            if (ui.prompt == null) label(s.status, 19, if (s.dirty) gold else aqua)
        }
        else -> {
            val m = g.motion
            val body = when {
                !m.headValid || m.originChanged -> ""
                m.legsValid -> "腰腿同步"
                m.bodyValid -> "腰部同步"
                m.trackedHands -> m.inputLabel
                else -> ""
            }
            val signal = s.liveSignal(m)
            title("奶镜", if (body.isBlank()) signal else "$signal · $body", 9)
            if (ui.prompt == null && !s.choosingPhoto && !s.media.permissionPending) {
                val recover = s.trackingHint(m)
                val hint = when {
                    g.mirrorRoute.note.isNotBlank() -> g.mirrorRoute.note
                    recover.isNotBlank() -> recover
                    !m.faceValid && !g.facePermission -> "右侧开启面捕 · 需面部和麦克风权限"
                    g.age < 5f -> "左侧调构图，右侧拍照或录像"
                    g.age < 10f -> "双手捧腹笑 · 举掌惊讶 · 举拳严肃 · 歪头疑惑"
                    m.controllers -> "手柄射线对准按钮，扣扳机确认"
                    else -> "指尖按下按钮，或用射线捏合确认"
                }
                label(hint, 18, if (g.mirrorRoute.failed || recover.isNotBlank()) gold else sub)
            }
        }
    }
}

@Composable private fun ControlsUi.mirrorPicture(edge: Int, draggable: Boolean = false) {
    val s = g.studio
    val photo = s.preview
    // Pointer coordinates are already on the attachment surface. Work in
    // normalized image space so captions land identically in every export size.
    val move = if (!draggable) Modifier else Modifier.pointerInput(s) {
        awaitPointerEventScope {
            while (true) {
                val change = awaitPointerEvent().changes.firstOrNull() ?: continue
                if (!change.pressed || !change.previousPressed || change.isConsumed) continue
                val delta = change.position - change.previousPosition
                if (size.width > 0 && size.height > 0 && (delta.x != 0f || delta.y != 0f)) {
                    s.moveText(delta.x / size.width, delta.y / size.height)
                    change.consume()
                }
            }
        }
    }
    Box(Modifier.size(edge.dp).background(sub.copy(alpha = .12f)).then(move),
        contentAlignment = Alignment.Center) {
        if (photo != null && !photo.isRecycled) {
            Image(photo.asImageBitmap(), "奶镜方形画面", Modifier.matchParentSize())
        } else label(when {
            s.hasDraft -> "作品预览"
            !g.motion.headValid -> "等待头显定位"
            !g.motion.trackedHands -> "等待手或手柄"
            else -> "正在取景…"
        }, 19, sub)
    }
}

@Composable private fun ControlsUi.mirrorFinder() {
    val s = g.studio
    val available = !s.busy
    title("取景", "方形预览", 9)
    mirrorPicture(176)
    key("构图  ·  "+listOf("大头", "半身", "全身")[s.framing]+"  ›", enabled = available) {
        s.framing = (s.framing+1)%3
    }
    mirrorRow {
        key("暖白", s.background == 1, 148, available) { s.background = 1 }
        key("透明", s.background == 0, 148, available) { s.background = 0 }
    }
    mirrorRow {
        key("拳馆", s.background == 2, 148, available) { s.background = 2 }
        key(if (s.usingRoomPhoto) "房间照片" else "实景合拍", s.background == 3, 148, available) {
            s.panels.prompt = MirrorPrompt.ROOM
        }
    }
    mirrorRow {
        key("镜子归位", false, 148, available && g.motion.headValid) { g.needsCenter = true }
        key("查看作品", false, 148, available) { openMirrorWorks() }
    }
    key("返回大厅") { g.home() }
}

@Composable private fun ControlsUi.mirrorShutter() {
    val s = g.studio
    val available = !s.busy
    val ready = available && g.motion.trackedHands && (s.background != 3 || s.roomReady && s.preview != null)
    val route = g.mirrorRoute
    val motionOnly = route.motionOnly
    title("拍摄设置", if (motionOnly) "仅动作" else "拍后预览", 8)
    if (route.mayRetry) mirrorRow {
        key(route.faceAction, !motionOnly, 148, available) { route.retry() }
        key("仅动作", motionOnly, 148, available && !motionOnly) { route.chooseMotionOnly() }
    }
    if (!g.motion.trackedHands && !g.allowed(Motion.HAND)) {
        key("允许手部追踪", true, enabled = available) { g.permission() }
        label("也可直接拿起双手柄", 18, sub)
    }
    key("拍照", true, enabled = ready) { s.takePhoto(g.motion) }
    mirrorRow {
        key("动图", false, 172, ready) { s.startGif() }
        key("${s.gifSeconds} 秒 ›", false, 124, available) { s.gifSeconds = s.gifSeconds%3+1 }
    }
    mirrorRow {
        key("录像", false, 172, ready && (s.background != 0 || s.transparentVideo)) { s.startVideo() }
        key("${s.videoSeconds} 秒 ›", false, 124, available) {
            s.videoSeconds = if (s.videoSeconds == 15) 5 else s.videoSeconds+5
        }
    }
    key(if (s.delaySeconds == 0) "立即拍摄  ›" else "倒计时  ·  ${s.delaySeconds} 秒  ›",
        enabled = available) {
        s.delaySeconds = when (s.delaySeconds) { 3 -> 5; 5 -> 0; else -> 3 }
    }
    if (s.background == 0) {
        label(if (s.transparentVideo) "透明录像为无声 WebM" else "透明底可拍照或录动图\n换成有色背景即可录像", 18, aqua)
    } else {
        mirrorRow {
            key(if (s.effects) "动作声 开" else "动作声 关", s.effects, 148, available) { s.effects = !s.effects }
            val mic = when {
                s.media.micEnabled -> "麦克风 开"
                s.microphone -> "等待授权"
                else -> "麦克风 关"
            }
            key(mic, s.media.micEnabled, 148, available) {
                if (s.microphone) s.microphone = false else s.panels.prompt = MirrorPrompt.MIC
            }
        }
        if (s.background == 3 && !s.usingRoomPhoto && s.roomReady && s.status != s.media.status)
            label("方框内入镜，录制时背景静止", 18, aqua)
    }
    val status = s.status
    if (status.isNotBlank()) label(status, 18, sub)
}

private fun Club.allowed(permission: String) =
    context.checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED

internal fun ControlsUi.openMirrorWorks() {
    val s = g.studio
    if (s.busy || s.dirty) return
    if (s.hasDraft) s.playing = false else {
        if (s.background == 3 && !s.usingRoomPhoto) s.background = 1
        if (s.microphone) s.microphone = false
    }
    s.panels.clear()
    s.panels.tool = MirrorTool.WORKS
    s.loadWorks()
}

private fun MirrorWork.tag(): String {
    val type = when (mime) {
        "image/gif" -> "GIF"
        "video/mp4" -> "MP4"
        "video/webm" -> "WebM"
        else -> "照片"
    }
    return "$type  " + DateFormat.format("MM/dd HH:mm:ss", created)
}

@Composable private fun ControlsUi.mirrorThumbnail(work: MirrorWork) {
    val thumb = g.studio.thumbnail(work)
    Box(Modifier.size(155.dp).background(sub.copy(alpha = .12f)), contentAlignment = Alignment.Center) {
        if (thumb != null && !thumb.isRecycled)
            Image(thumb.asImageBitmap(), "作品缩略图", Modifier.matchParentSize())
        else label("作品预览", 18, sub)
    }
}

@Composable private fun ControlsUi.mirrorWorks(left: Boolean) {
    val s = g.studio
    val ui = s.panels
    val items = s.works
    val last = (items.size-1).coerceAtLeast(0)/5
    val page = ui.page.coerceIn(0, last)
    val visible = items.subList(page*5, minOf(items.size, page*5+5))
    val item = ui.selected?.takeIf { it in visible } ?: visible.firstOrNull()
    val ready = !s.loadingWorks
    val notice = s.status
    if (left) {
        title("作品", if (items.isEmpty()) "" else "${page+1} / ${last+1} 页", 9)
        if (!ready) label("正在读取本机作品…", 20, sub)
        else if (items.isEmpty() && notice.isBlank()) {
            label("还没有作品", 21, cloud, FontWeight.Bold)
            label("拍好后点「保存到相册」，就能在这里找到作品。", 18, sub)
        }
        for (work in visible) key(work.tag(), work == item, enabled = ready) { ui.selected = work }
        if (last > 0) mirrorRow {
            key("上一页", false, 148, ready && page > 0) { ui.page = page-1; ui.selected = null }
            key("下一页", false, 148, ready && page < last) { ui.page = page+1; ui.selected = null }
        }
    } else {
        if (item != null) {
            mirrorThumbnail(item)
            label(item.tag(), 22, aqua, FontWeight.Bold)
            key("查看原件", true, enabled = ready) { s.view(item) }
            mirrorRow {
                key("系统分享", false, 148, ready) { s.share(item) }
                key("删除作品", false, 148, ready, skin = 2) {
                    ui.selected = item
                    ui.prompt = MirrorPrompt.DELETE
                }
            }
        }
        if (notice.isNotBlank()) label(notice, 18, gold)
        else if (item != null && ready) label("点分享后，在系统里选择应用", 18, sub)
        key("刷新", enabled = ready) { s.loadWorks() }
        key(if (s.hasDraft) "返回预览" else "返回取景") { ui.clear() }
    }
}

internal fun ControlsUi.saveMirror(leave: Boolean = false) {
    val s = g.studio
    if (s.busy || !s.hasDraft) return
    val previous = s.savedRevision
    s.panels.prompt = null
    s.save()
    if (leave && s.exporting) s.panels.exitAfter = previous
}

// Describe the actual output, which can be a still or GIF taken from a video.
private fun MirrorStudio.exportScope(): String = when (output) {
    MIRROR_LOOP -> "无声 GIF · 第 ${firstFrame+1}–${lastFrame+1} 帧"
    MIRROR_VIDEO -> if (background == 0) "无声 WebM · 整段透明录像" else "MP4 · 整段录像"
    else -> if (frameCount > 1) "PNG · 仅第 ${frame+1} 帧" else "PNG · 当前照片"
}

@Composable private fun ControlsUi.mirrorConfirm(prompt: MirrorPrompt) {
    val s = g.studio
    val ui = s.panels
    when (prompt) {
        MirrorPrompt.ROOM -> {
            title("实景合拍", "静态背景")
            label("相机在拍摄开始时定格背景，动图和录像里背景也保持静止。", 18)
            if (s.background != 3 || s.usingRoomPhoto) {
                val granted = g.allowed(android.Manifest.permission.CAMERA)
                key(if (granted) "开启实景预览" else "允许相机并预览", true) {
                    ui.prompt = null
                    if (s.usingRoomPhoto) s.background = 1
                    s.background = 3
                }
            }
            key("选房间照片") { ui.prompt = null; s.chooseRoomPhoto() }
            label("选图会关闭相机和麦克风。方框内的背景会随作品保存。", 18, sub)
            if (s.background == 3) key("关闭实景") { ui.prompt = null; s.background = 1 }
        }
        MirrorPrompt.MIC -> {
            title("录像收音")
            label("录像开始才收音，倒计时不收音。照片、动图和透明录像无声。", 19)
            val granted = g.allowed(android.Manifest.permission.RECORD_AUDIO)
            key(if (granted) "开启麦克风" else "允许并开启麦克风", true) {
                ui.prompt = null
                s.microphone = true
            }
            label("想录无声视频，同时关闭动作声和麦克风。", 18, sub)
        }
        MirrorPrompt.SAVE, MirrorPrompt.EXIT -> {
            val leave = prompt == MirrorPrompt.EXIT
            title(if (leave) "退出前保存？" else "保存到相册？")
            label(s.exportScope(), 19, aqua)
            label("作品会存入本机相册，其他使用这台头显的人也可能看到。", 18, gold)
            val unsupported = s.output == MIRROR_VIDEO && s.background == 0 && !s.transparentVideo
            if (unsupported) label("请返回编辑，换背景或改存动图", 18, sub)
            else if (!s.previewReady) label("先确认新预览，或返回编辑", 18, sub)
            key(if (leave) "保存并退出" else "确认保存", true,
                enabled = !unsupported && s.previewReady) { saveMirror(leave) }
            if (leave) key("放弃本次编辑并退出", skin = 2) { g.home() }
        }
        MirrorPrompt.RETAKE, MirrorPrompt.DISCARD -> {
            val retry = prompt == MirrorPrompt.RETAKE
            val room = retry && s.background == 3 && !s.usingRoomPhoto
            val action = when {
                !retry || room -> "返回取景"
                s.sourceVideo -> "重录视频"
                s.fps > 1 -> "重录动图"
                else -> "重拍照片"
            }
            title("${action}？")
            label("未保存的画面和编辑会丢失。已存入相册的作品不受影响。", 19, gold)
            if (room) label("请重新开启实景预览，再拍摄", 18, sub)
            else if (retry) label(
                if (s.delaySeconds == 0) "确认后立即开始" else "确认后倒计时 ${s.delaySeconds} 秒", 18, aqua
            )
            key("放弃并$action", skin = 2) {
                ui.clear()
                if (retry) s.retake() else s.discard()
            }
        }
        MirrorPrompt.DELETE -> {
            title("删除作品？")
            val work = ui.selected
            label("将从本机相册删除左侧这件作品，无法撤销。", 20, gold)
            key("确认删除", enabled = work != null && work in s.works && !s.loadingWorks, skin = 2) {
                if (work != null) s.delete(work)
                ui.clear()
                ui.tool = MirrorTool.WORKS
            }
        }
    }
    val back = when (prompt) {
        MirrorPrompt.ROOM, MirrorPrompt.MIC -> "返回拍摄设置"
        MirrorPrompt.DELETE -> "保留作品"
        else -> "继续编辑"
    }
    key(back) { ui.prompt = null }
}
