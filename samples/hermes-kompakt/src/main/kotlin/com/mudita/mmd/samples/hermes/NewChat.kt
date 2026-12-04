package com.mudita.mmd.samples.hermes

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** The "+" button's label: which profile a new chat goes to. */
fun newChatLabel(profileName: String): String = "New chat in $profileName"

/**
 * The session list's "+": a tap creates a chat in the active profile; with more than one
 * profile, a long press opens a chooser, where picking a profile creates one chat there and
 * dismissing creates none. Only one create runs at a time, so a double tap or a pick during
 * a create can't make a second chat.
 */
class NewChatChooser {
    /** Whether the profile chooser is showing. */
    var open by mutableStateOf(false)
        private set

    /** Whether a create is under way. */
    var creating by mutableStateOf(false)
        private set

    /** Opens the chooser (only meaningful with more than one profile). */
    fun show(profileCount: Int) {
        if (profileCount > 1 && !creating) open = true
    }

    /** Closes the chooser without creating anything. */
    fun dismiss() {
        open = false
    }

    /** The profile to create in, once: closes the chooser; null if it wasn't open. */
    fun choose(profile: HermesProfile): HermesProfile? {
        if (!open) return null
        open = false
        return profile
    }

    /** Claims the one create slot; false while another create runs. */
    fun beginCreate(): Boolean {
        if (creating) return false
        creating = true
        return true
    }

    fun endCreate() {
        creating = false
    }
}
