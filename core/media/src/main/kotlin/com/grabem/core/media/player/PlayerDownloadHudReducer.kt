package com.grabem.core.media.player

import com.grabem.core.domain.model.DownloadItem
import com.grabem.core.domain.model.ItemStatus
import com.grabem.core.domain.player.PlayerDownloadHudState
import kotlin.math.roundToInt

/**
 * Pure state-machine mapper translating a Room [DownloadItem] into the floating player's
 * 3+1 state Grab/Download Pill HUD (`Idle -> Downloading (0..100%) -> Saved / Failed`).
 */
object PlayerDownloadHudReducer {

    fun mapItemToHudState(item: DownloadItem?): PlayerDownloadHudState {
        if (item == null) return PlayerDownloadHudState.Idle
        return when (item.status) {
            ItemStatus.QUEUED,
            ItemStatus.PROBING,
            ItemStatus.RESOLVING,
            ItemStatus.DOWNLOADING,
            ItemStatus.MUXING,
            ItemStatus.SAVING,
            ItemStatus.PAUSED,
            -> PlayerDownloadHudState.Downloading(
                progressPercent = item.progressPercent.roundToInt().coerceIn(0, 100),
                itemId = item.itemId,
            )

            ItemStatus.COMPLETED -> PlayerDownloadHudState.Saved(
                mediastoreUri = item.mediastoreUri,
                itemId = item.itemId,
            )

            ItemStatus.FAILED -> PlayerDownloadHudState.Failed(
                message = item.errorMessage?.takeIf { it.isNotBlank() } ?: "Download failed",
                itemId = item.itemId,
            )

            ItemStatus.CANCELLED -> PlayerDownloadHudState.Idle
        }
    }
}
