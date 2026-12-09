package org.duofold.live

/** Reports a rendered pose to the display overlay that hosts it. */
internal interface StandaloneFoldHost {
    fun onFrame(active: Boolean, strength: Float)
}
