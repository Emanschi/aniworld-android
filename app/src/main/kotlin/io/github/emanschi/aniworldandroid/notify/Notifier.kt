package io.github.emanschi.aniworldandroid.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import io.github.emanschi.aniworldandroid.MainActivity
import io.github.emanschi.aniworldandroid.R
import io.github.emanschi.aniworldandroid.core.SeriesSummary

/** Kanäle und Versand der lokalen Mitteilungen (Gegenstück zu `UNUserNotificationCenter`-Aufrufen). */
object Notifier {
    const val CHANNEL_EPISODES = "new_episodes"
    const val CHANNEL_UPDATES = "app_updates"
    const val CHANNEL_STREAK = "streak"
    const val CHANNEL_ANNOUNCEMENTS = "announcements"

    const val EXTRA_SLUG = "notify.slug"
    const val EXTRA_TITLE = "notify.title"
    const val EXTRA_URL = "notify.url"

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(CHANNEL_EPISODES, context.getString(R.string.channel_new_episodes), NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(CHANNEL_UPDATES, context.getString(R.string.channel_app_updates), NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(CHANNEL_STREAK, context.getString(R.string.channel_streak), NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(CHANNEL_ANNOUNCEMENTS, context.getString(R.string.channel_announcements), NotificationManager.IMPORTANCE_DEFAULT),
            ),
        )
    }

    /** Darf die App Mitteilungen zeigen (Berechtigung ab Android 13 und nicht in den Einstellungen aus)? */
    fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    /** Öffnet die System-Einstellungen für die Mitteilungen dieser App. */
    fun openSettings(context: Context) {
        val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    private fun openApp(context: Context, requestCode: Int, series: SeriesSummary? = null): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        series?.let {
            intent.putExtra(EXTRA_SLUG, it.slug).putExtra(EXTRA_TITLE, it.title).putExtra(EXTRA_URL, it.url)
        }
        return PendingIntent.getActivity(context, requestCode, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    }

    /** Serie aus einem Tap auf eine „Neue Folge“-Mitteilung. */
    fun seriesFrom(intent: Intent?): SeriesSummary? {
        val slug = intent?.getStringExtra(EXTRA_SLUG) ?: return null
        val url = intent.getStringExtra(EXTRA_URL) ?: return null
        return SeriesSummary(slug = slug, title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifEmpty { slug }, url = url)
    }

    fun cancel(context: Context, tag: String) = NotificationManagerCompat.from(context).cancel(tag, 0)

    fun post(context: Context, channel: String, tag: String, title: String, body: String, series: SeriesSummary? = null) {
        if (!canNotify(context)) return
        ensureChannels(context)
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .setContentIntent(openApp(context, tag.hashCode(), series))
            .apply { series?.let { setGroup(it.slug) } }
            .build()
        try {
            NotificationManagerCompat.from(context).notify(tag, 0, notification)
        } catch (_: SecurityException) {
            // Berechtigung zwischenzeitlich entzogen.
        }
    }
}
