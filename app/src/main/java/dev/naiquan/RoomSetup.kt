package dev.naiquan

/** No room permission, walking distance or minimum area required. */
internal data class RoomScanGuide(
    val status:String,
    val prompt:String,
    val requestPermission:Boolean=false
)

/** A scan describes the room for this tracking session. Position, hand visibility,
 * and optional body measurements never invalidate the accepted scan. */
internal class RoomSetup {
    var accepted=false
        private set
    var canReuse=false
        private set
    private var destination=Page.HOME

    fun route(next:Page,forceScan:Boolean=false):Page {
        if(accepted&&!forceScan)return next
        accepted=false
        canReuse=!forceScan
        destination=next
        return Page.SCAN
    }
    /** Reposition from the scan page without losing its original destination. */
    fun manual(){accepted=false;canReuse=false}
    fun confirm():Page {
        accepted=true
        canReuse=false
        return destination
    }
    fun invalidate(){accepted=false}

    fun scanGuide(g:Club):RoomScanGuide {
        val walk=g.arena.walk
        val room=g.room
        val permitted=room.hasPermission
        val status=when{
            !g.motion.headValid -> "等待头显定位"
            walk.busy -> if(walk.corner)"移动角点" else "平移围绳"
            walk.gaze.pick!=null -> if(walk.gaze.pick?.corner==true)"瞄准角柱" else "瞄准围绳"
            walk.adjusted -> "手调已保留"
            !permitted -> "虚拟围绳"
            walk.active -> "正在记录路线"
            canReuse && room.reviewProgress==RoomReview.Progress.COMPARING -> "正在匹配房间"
            g.arena.wallSegments>0 -> "已吸附墙面"
            else -> "自动圈定"
        }
        val prompt=when{
            !g.motion.headValid -> "定位恢复后可直接完成"
            walk.gaze.dragging -> if(walk.corner)"拖动角柱，松开确认" else "上推外扩，下拉内收"
            walk.gaze.pick!=null -> if(g.motion.controllers)"按住扳机拖动，松开确认" else "拇指食指捏合，保持并移动"
            walk.adjusted -> "撤销调整可回到自动圈定"
            !permitted -> "走动圈定，开启权限可贴墙"
            else -> "沿场地走一圈，围绳自动贴墙"
        }
        return RoomScanGuide(status,prompt,!permitted)
    }
}
