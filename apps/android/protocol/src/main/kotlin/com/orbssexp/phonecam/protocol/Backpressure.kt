package com.orbssexp.phonecam.protocol

/**
 * Phone-side send backpressure. Drops delta frames once the unsent backlog passes [limitBytes], lets keyframes
 * through unless the backlog is still over the limit, and asks the encoder to slow capture (stride) while dropping.
 * Not thread-safe: call from the thread that feeds the writer.
 */
class Backpressure(private val bitrateBps: Int, private val nowMs: () -> Long) {
    private var dropping = false
    private var awaitingKeyframe = false
    private var keyframeRequest = false
    private var stride = 1
    private var lastDropMs = 0L

    fun limitBytes(): Int = maxOf(bitrateBps / 8 / 5, MIN_LIMIT)

    /**
     * True when the frame must not be sent. Deltas are dropped over the limit until the backlog falls under
     * limit/4, and then until a keyframe goes through (a delta without its keyframe cannot be decoded).
     * Keyframes are dropped only while the backlog is over the limit.
     */
    fun shouldDrop(isKeyframe: Boolean, backlogBytes: Int): Boolean {
        val limit = limitBytes()
        if (isKeyframe) {
            if (backlogBytes > limit) {
                markDrop()
                return true
            }
            dropping = false
            awaitingKeyframe = false
            keyframeRequest = false
            return false
        }
        if (dropping) {
            if (backlogBytes >= limit / 4) {
                lastDropMs = nowMs()
                return true
            }
            dropping = false
            keyframeRequest = true
            return true
        }
        if (backlogBytes > limit) {
            markDrop()
            return true
        }
        return awaitingKeyframe
    }

    /** True once, right after recovering from a drop. */
    fun needsKeyframeRequest(): Boolean {
        val r = keyframeRequest
        keyframeRequest = false
        return r
    }

    /** Capture every Nth frame: 1 → 2 → 3 on drop episodes, one step back per 8 s without drops. */
    fun captureStride(): Int {
        if (stride > 1 && nowMs() - lastDropMs >= RECOVER_MS) {
            stride--
            lastDropMs = nowMs()
        }
        return stride
    }

    private fun markDrop() {
        lastDropMs = nowMs()
        awaitingKeyframe = true
        if (!dropping) {
            dropping = true
            if (stride < MAX_STRIDE) stride++
        }
    }

    private companion object {
        const val MIN_LIMIT = 600_000
        const val RECOVER_MS = 8_000L
        const val MAX_STRIDE = 3
    }
}
