package dev.naiquan

/**
 * Lower bounds in local XZ metres for the geometry baked into the panoramas.
 * Regenerate with `python -B tools/scenery/shell_radius.py` when changing
 * the GLBs, their sweep packets or StageSweep.Piece.animate.
 */
internal object SceneryShell {
    // Keep one radius through ordinary play, fading, shrinking and shattering.
    // Gallery inlays start at 2.43 m and can contract to their 1.82 m pivot.
    fun innerRadius(id: Int, fallback: Boolean = false): Float = when {
        fallback -> 2.47f // All stageN.glb stand-ins share the low hoop.
        id == 1 -> 3.83f
        id == 6 -> 3.72f
        id == 10 -> 4.08f
        id == 24 -> 2.67f // Dawn's innermost brass border, including chord sag.
        else -> 1.81f
    }

    /** Pass the farthest fence endpoint from this layer's anchor plus the rim
     * allowance. Scale the common parent in X and Z only, before enabling it. */
    fun scale(id: Int, requiredRadius: Float, fallback: Boolean = false): Float =
        if (requiredRadius.isFinite()) maxOf(1f, requiredRadius / innerRadius(id, fallback)) else 1f
}
