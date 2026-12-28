package com.steven.nightlybudget

import android.app.Application
import android.content.res.Configuration
import com.steven.nightlybudget.domain.DomainText
import java.util.Locale

/**
 * Keeps [DomainText] in the app's language for every entry point in the process: activities,
 * receivers, tiles, the widget, workers and notifications all share one Application.
 */
class BudgetApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        applyLocale(resources.configuration)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyLocale(newConfig)
    }

    private fun applyLocale(config: Configuration) {
        val locale = if (config.locales.isEmpty) Locale.US else config.locales[0]
        DomainText.setLocale(locale)
    }
}
