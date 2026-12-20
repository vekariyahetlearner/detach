package io.github.detach

import android.app.job.JobScheduler
import android.content.Context
import android.net.Uri

/** Removes the local records and scheduled work left by the retired report. */
internal object LegacyCleanup {
    fun run(context: Context) {
        val app = context.applicationContext
        val scheduler = app.getSystemService(JobScheduler::class.java)
        scheduler?.cancel(7241)
        scheduler?.cancel(7242)

        val backup = app.getSharedPreferences("usage_backup", Context.MODE_PRIVATE)
        backup.getString("folder", null)?.let { saved ->
            val folder = runCatching { Uri.parse(saved) }.getOrNull()
            app.contentResolver.persistedUriPermissions.filter { it.uri == folder }.forEach { grant ->
                val flags = (if (grant.isReadPermission) android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION else 0) or
                    (if (grant.isWritePermission) android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
                if (flags != 0) runCatching { app.contentResolver.releasePersistableUriPermission(grant.uri, flags) }
            }
        }
        app.deleteDatabase("screen-time.db")
        app.deleteSharedPreferences("screen_time")
        app.deleteSharedPreferences("usage_backup")
        app.deleteSharedPreferences("breather_usage_history")
    }
}
