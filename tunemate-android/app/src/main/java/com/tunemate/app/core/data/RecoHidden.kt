package com.tunemate.app.core.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Songs the user said "Not for me" to in this session (F-057). Every mix surface (Home, For You,
 * the Mix screen) filters them out at once, as the web removes the song from every mix; the
 * server drops them from the next generated mixes. Cleared on sign-out, on "Reset
 * recommendations" and on "Clear listening history".
 */
class RecoHidden {
    private val _ids = MutableStateFlow<Set<Long>>(emptySet())
    val ids: StateFlow<Set<Long>> = _ids.asStateFlow()

    /** False when it was already hidden. */
    fun hide(trackId: Long): Boolean {
        var added = false
        _ids.update { if (trackId in it) it else { added = true; it + trackId } }
        return added
    }

    fun unhide(trackId: Long) = _ids.update { it - trackId }

    fun clear() {
        _ids.value = emptySet()
    }
}
