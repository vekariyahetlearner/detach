package io.github.detach

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.telecom.TelecomManager

object FocusAppPicker {
    fun show(activity: Activity, saved: () -> Unit) {
        PaymentAppPicker.showFocusApps(activity, saved)
    }

    @Suppress("DEPRECATION")
    internal fun pickableApps(context: Context, saved: Set<String>): List<PaymentAppPicker.App> {
        val settings = Settings(context)
        val manager = context.packageManager
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val launchers = manager.queryIntentActivities(home, 0).mapNotNull { it.activityInfo?.packageName }.toSet()
        val dialer = context.getSystemService(TelecomManager::class.java)?.defaultDialerPackage
        return PaymentAppPicker.loadApps(manager, context.packageName, saved, blocking = true).filter {
            val pkg = it.info.packageName
            settings.canBlockInFocus(pkg) && pkg !in settings.permanentlyBlockedPackages && pkg !in launchers && pkg != dialer &&
                (manager.getLaunchIntentForPackage(pkg) != null || manager.getLeanbackLaunchIntentForPackage(pkg) != null)
        }
    }
}
