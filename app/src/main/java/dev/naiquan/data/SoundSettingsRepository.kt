package dev.naiquan.data

/** The mixer follows preferences live but has no access to a player's match history. */
interface SoundSettingsRepository {
    val music:Boolean
    val sounds:Boolean
    val voice:Boolean
}
