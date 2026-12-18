package dev.naiquan

/** Recheck the current input profile when the player switches from hands
 * to controllers on the ready screen. Never interrupt an exercise or resume. */
internal fun Club.beginIntroTrialIfNeeded() {
    if (page != Page.READY || mode != Mode.LESSON || continueFight || book.tutorial) return
    if (motion.trialActive || motion.trialComplete || motion.trained) return
    motion.beginTrial()
}
