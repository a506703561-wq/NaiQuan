package dev.naiquan

/** All offsets are relative to the boss clock, which freezes with tracking.
 * The music edit begins at 22.280 s. The accented syllables fall at
 * 24.880 and 25.489 in arena_pulse.ogg. */
internal object EchoTiming {
    const val FIRE = 2.600f
    // Four drives a second for ten seconds. Let the player recover short
    // gaps with a flurry without banking the whole contest in one burst.
    const val WINDOW = 12f
    const val TARGET = 40
    const val DRIVE = .25f
    const val BURST = 4
    const val START = .25f
    const val BEAT = .609f
    const val RATE = 44100
    const val MUSIC_SECONDS = 16.8f

    fun mix(s:BossSurge)=minOf(s.age/.11f,(1f-s.outro)/.44f).coerceIn(0f,1f)
    fun sample(age:Float)=(age*RATE+.5f).toInt().coerceAtLeast(0)
}
