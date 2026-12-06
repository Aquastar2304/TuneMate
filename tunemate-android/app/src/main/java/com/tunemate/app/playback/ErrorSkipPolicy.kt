package com.tunemate.app.playback

/**
 * What to do when a song fails to play (F-067): move on to the next song instead of stopping
 * the whole queue, but never loop forever over a queue where nothing plays. Plain Kotlin over a
 * tiny [Queue] view of the player, so it is unit tested; PlaybackService feeds it the player.
 */
class ErrorSkipPolicy {
    /** The few player calls the policy needs. */
    interface Queue {
        val itemCount: Int
        fun hasNext(): Boolean
        fun skipToNextAndPlay()
        fun pause()

        /**
         * Offline: jump to the next item that plays from a file on this phone (a download) and
         * play it. False when there is none after the current item.
         */
        fun skipToNextLocalAndPlay(): Boolean = false
    }

    sealed interface Decision {
        data object Skipped : Decision
        data object Stopped : Decision
    }

    /** Failures in a row since a song last really played (or a new queue was set). */
    var consecutiveErrors = 0
        private set

    /**
     * [offline]: the failure was a network error and the phone has no internet. Then every
     * streamed item would fail the same way (about 3 s each, QA playback D2), so only downloaded
     * items are tried; with none left it stops at once.
     */
    fun onError(queue: Queue, offline: Boolean = false): Decision {
        consecutiveErrors++
        if (offline) {
            return if (consecutiveErrors < queue.itemCount && queue.skipToNextLocalAndPlay()) {
                Decision.Skipped
            } else {
                queue.pause()
                Decision.Stopped
            }
        }
        return if (queue.hasNext() && consecutiveErrors < queue.itemCount) {
            queue.skipToNextAndPlay()
            Decision.Skipped
        } else {
            queue.pause()
            Decision.Stopped
        }
    }

    /** A song started playing, or the queue was replaced: the run of failures is over. */
    fun reset() {
        consecutiveErrors = 0
    }

    companion object {
        const val SKIPPING = "Playback unavailable - skipping"
        const val CANT_PLAY = "This song can't be played right now."
        const val CANT_PLAY_OFFLINE = "You're offline. Only downloaded songs play."
    }
}
