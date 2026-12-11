package io.github.lengsukq.opaldesk.compositor

/** Seven fixed actions plus one contextual action: a stable 2-by-4 quick grid. */
internal enum class QuickControlSlot {
    TRACKPAD, EXTERNAL_IME, OVERVIEW;

    companion object {
        fun resolve(hasTrackpad: Boolean, external: Boolean): QuickControlSlot = when {
            hasTrackpad -> TRACKPAD
            external -> EXTERNAL_IME
            else -> OVERVIEW
        }
    }
}
