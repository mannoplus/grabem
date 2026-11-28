package com.grabem.app.share

import android.content.Context
import android.content.Intent
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.grabem.app.R
import com.grabem.app.ShareReceiverActivity

/**
 * Publishes a long-lived Android Direct Share shortcut via AndroidX [ShortcutManagerCompat]
 * matching `res/xml/shortcuts.xml` (`com.grabem.app.category.DIRECT_SHARE`).
 */
object DirectShareShortcutPublisher {

    const val SHORTCUT_ID_DOWNLOAD = "grabem_direct_share_download"
    const val CATEGORY_DIRECT_SHARE = "com.grabem.app.category.DIRECT_SHARE"

    fun publish(context: Context) {
        runCatching {
            val shortcut = ShortcutInfoCompat.Builder(context, SHORTCUT_ID_DOWNLOAD)
                .setShortLabel("Download with Grab’em")
                .setLongLabel("Download with Grab’em")
                .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
                .setLongLived(true)
                .setCategories(setOf(CATEGORY_DIRECT_SHARE))
                .setIntent(
                    Intent(context, ShareReceiverActivity::class.java).apply {
                        action = Intent.ACTION_SEND
                    },
                )
                .build()
            ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
        }
    }
}
