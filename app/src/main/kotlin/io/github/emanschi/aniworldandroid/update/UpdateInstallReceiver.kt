package io.github.emanschi.aniworldandroid.update

import io.github.emanschi.aniworldandroid.notify.Notifier
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import io.github.emanschi.aniworldandroid.AniworldApplication

/** Nach einem Update: Android beendet die App dabei, ohne ein Fenster zu zeigen. Eine Mitteilung führt zurück. */
class AppUpdatedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val container = (context.applicationContext as? AniworldApplication)?.container ?: return
        Notifier.post(context, Notifier.CHANNEL_UPDATES, "app-update", "AniWorld ${container.updates.version} ist installiert", "Tippe, um die App zu öffnen.")
    }
}

/** Nimmt die Rückmeldungen des System-Installers entgegen und zeigt bei Bedarf dessen Bestätigung an. */
class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? AniworldApplication ?: return
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirm = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            } else {
                @Suppress("DEPRECATION")
                intent.getParcelableExtra(Intent.EXTRA_INTENT)
            }
            confirm?.let(app.container.updates::onConfirmationNeeded)
            return
        }
        app.container.updates.onInstallStatus(intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1), status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
    }
}
