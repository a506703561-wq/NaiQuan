package dev.naiquan.domain.model

enum class InspectionAngle(val label:String, val radians:Float) {
    FRONT("正面",0f), THREE_QUARTER("斜侧",-1.03f), PROFILE("侧面",-1.571f)
}
