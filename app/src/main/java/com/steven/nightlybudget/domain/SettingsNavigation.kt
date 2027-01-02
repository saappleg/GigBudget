package com.steven.nightlybudget.domain

/** Stable destinations group the existing settings sections by the task they support. */
enum class SettingsDestination(val english: String, val spanish: String, val sections: Set<String>) {
    SCHEDULE("Schedule & targets", "Horario y metas", setOf("shift", "floor")),
    ACCOUNTS("Accounts & payouts", "Cuentas y pagos", setOf("gigs", "bills")),
    ALERTS("Alerts & home screen", "Alertas y pantalla de inicio", setOf("alerts", "widget")),
    VEHICLE("Vehicle, mileage & taxes", "Vehículo, millas e impuestos", setOf("car", "reports")),
    DATA("Backup & data", "Copias y datos", setOf("data")),
    PRIVACY("Privacy & security", "Privacidad y seguridad", setOf("security")),
    APPEARANCE("Appearance & language", "Apariencia e idioma", setOf("look")),
    PRO("Gig Budget Pro", "Gig Budget Pro", setOf("options")),
    HELP("Help & about", "Ayuda y acerca de", setOf("health", "release"));

    val label: String get() = DomainText.t(english, spanish)

    companion object {
        fun forSection(section: String): SettingsDestination? = entries.firstOrNull { section in it.sections }
    }
}

object SettingsNavigation {
    val globalItems = setOf("settings-search", "settings-search-results", "settings-destination")

    fun sectionForItem(key: String): String? {
        if (key.endsWith("-header")) return key.removeSuffix("-header")
        return when (key) {
            "shift", "floor", "look", "options", "gigs", "health", "release" -> key
            "notification-permission", "reminder", "pace", "live", "log-nudge", "payout-reminder",
            "tax-reminder", "bill-reminder", "weekly-recap", "battery-hint" -> "alerts"
            "set-aside", "payout-timing" -> "bills"
            "service-due", "cost-per-mile" -> "car"
            "lock", "key", "privacy" -> "security"
            "export", "tax-pack" -> "reports"
            "backup-restore", "weekly-copy", "snapshots", "quarantine", "demo", "erase", "walkthrough" -> "data"
            "widget", "diagnostics", "tonight-numbers" -> "widget"
            "version" -> "health"
            else -> null
        }
    }
}
