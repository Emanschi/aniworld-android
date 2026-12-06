package io.github.emanschi.aniworldandroid.download

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Scheduler
import io.github.emanschi.aniworldandroid.AniworldApplication
import io.github.emanschi.aniworldandroid.MainActivity
import io.github.emanschi.aniworldandroid.R

/** Hält laufende Downloads im Vordergrund und zeigt ihren Fortschritt als Benachrichtigung. */
@OptIn(UnstableApi::class)
class AniworldDownloadService : DownloadService(
    NOTIFICATION_ID,
    DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL,
    CHANNEL_ID,
    R.string.downloads_channel,
    0,
) {
    private val repository get() = (application as AniworldApplication).container.downloads
    private val helper by lazy { DownloadNotificationHelper(this, CHANNEL_ID) }

    override fun getDownloadManager(): DownloadManager = repository.manager

    override fun getScheduler(): Scheduler? = null

    override fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): Notification {
        val current = downloads.firstOrNull { it.state == Download.STATE_DOWNLOADING }
        val message = current?.let { d -> repository.item(d.request.id)?.record?.let { "${it.series.title} · ${it.episode.code}" } }
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return helper.buildProgressNotification(this, android.R.drawable.stat_sys_download, open, message, downloads, notMetRequirements)
    }

    private companion object {
        const val NOTIFICATION_ID = 4711
        const val CHANNEL_ID = "downloads"
    }
}
