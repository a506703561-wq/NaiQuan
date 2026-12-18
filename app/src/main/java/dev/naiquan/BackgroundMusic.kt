package dev.naiquan

/** A page without its own track (for example a prompt or setup screen)
 * keeps the current loop. Only an explicit music choice changes the song. */
internal object BackgroundMusic {
    fun track(current:String?,level:Int,match:Boolean,lobby:Boolean):String? =
        ArenaChoice.track(level,match,lobby) ?: current

    // Source recordings have different mastering levels. Set this once per
    // player. The headset's media volume remains wholly under user control.
    fun gain(key:String):Float=when(key){
        "keys" -> .117f
        "rain" -> .148f
        "sifeng" -> .18f
        else -> .29f
    }

    fun shouldPlay(enabled:Boolean,appPaused:Boolean,recordingMic:Boolean):Boolean =
        enabled && !appPaused && !recordingMic
}
