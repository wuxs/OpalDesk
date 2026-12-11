package io.github.lengsukq.opaldesk.compositor

/** Geometry snapshot for input shortcuts without a direct workspace reference. */
internal object WorkspaceTilingInsets {
    data class Snapshot(val owner: WorkspaceUiState, val width: Int, val height: Int,
        val dock: DockEdgeInsetsDp, val top: Float)
    @Volatile private var latest: Snapshot? = null

    fun update(owner: WorkspaceUiState, width: Int, height: Int, dock: DockEdgeInsetsDp, top: Float) {
        latest = Snapshot(owner, width, height, dock, top)
    }

    fun clear(owner: WorkspaceUiState) {
        if (latest?.owner === owner) latest = null
    }

    fun resolve(width: Int, height: Int): Snapshot? =
        latest?.takeIf { kotlin.math.abs(it.width - width) <= 2 && kotlin.math.abs(it.height - height) <= 2 }
}
