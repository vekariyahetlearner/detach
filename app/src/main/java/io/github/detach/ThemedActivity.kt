package io.github.detach

import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.res.Configuration
import android.os.Build

abstract class ThemedActivity : Activity() {
    protected enum class AppTheme(val label: String, val mode: Int) {
        SYSTEM("System", UiModeManager.MODE_NIGHT_AUTO),
        LIGHT("Light", UiModeManager.MODE_NIGHT_NO),
        DARK("Dark", UiModeManager.MODE_NIGHT_YES),
    }

    protected val appTheme: AppTheme
        get() {
            val saved = getSharedPreferences("appearance", MODE_PRIVATE).getString("theme", null)
            return AppTheme.entries.firstOrNull { it.name == saved } ?: AppTheme.SYSTEM
        }

    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // Android 9–11 have no persistent per-app night mode API.
        if (Build.VERSION.SDK_INT < 31) {
            val night = when (appTheme) {
                AppTheme.SYSTEM -> return
                AppTheme.LIGHT -> Configuration.UI_MODE_NIGHT_NO
                AppTheme.DARK -> Configuration.UI_MODE_NIGHT_YES
            }
            applyOverrideConfiguration(Configuration().apply { uiMode = night })
        }
    }

    protected fun selectTheme(theme: AppTheme) {
        if (theme == appTheme) return
        getSharedPreferences("appearance", MODE_PRIVATE).edit().putString("theme", theme.name).apply()
        if (Build.VERSION.SDK_INT >= 31) {
            // MODE_NIGHT_AUTO clears the app override, leaving the device preference untouched.
            getSystemService(UiModeManager::class.java).setApplicationNightMode(theme.mode)
        } else {
            recreate()
        }
    }
}
