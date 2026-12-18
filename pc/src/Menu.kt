package dev.naiquan

internal fun menu(title:String, subtitle:String, items:List<Map<String,Any?>>,
                  back:String="back", detail:String="", art:String="", columns:Int=2):Map<String,Any?> =
    mapOf("title" to title, "subtitle" to subtitle, "items" to items, "back" to back,
          "detail" to detail, "art" to art, "columns" to columns)

internal fun item(id:String, label:String, desc:String="", enabled:Boolean=true,
                  accent:String="", art:String=""):Map<String,Any?> =
    mapOf("id" to id, "label" to label, "desc" to desc, "enabled" to enabled,
          "accent" to accent, "art" to art)
