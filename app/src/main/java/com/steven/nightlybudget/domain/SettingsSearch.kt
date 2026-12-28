package com.steven.nightlybudget.domain

import java.util.Locale

/** One settings row a search matched: what it is called and which fold-out holds it. */
data class SettingsSearchResult(
    val title: String,
    val sectionKey: String,
    val sectionTitle: String,
)

/**
 * The search index over the Settings page.
 *
 * It is kept free of Compose so a query can be pinned by plain unit tests: each entry names the
 * fold-out key the screen opens, so the screen never has to guess where a match lives. A query
 * matches when every word in it appears in an entry's title, section title or keywords
 * (case-insensitive), so "tax pack" and "backup folder" both land on the right fold-out.
 */
object SettingsSearch {
    /** Fold-out keys, in the order the screen lays them out, with their titles. */
    val sections: Map<String, String> = linkedMapOf(
        "shift" to "Shift schedule",
        "floor" to "Hourly earning floor",
        "alerts" to "Alerts & live display",
        "look" to "Appearance",
        "options" to "Plan & options",
        "gigs" to "Accounts & apps",
        "bills" to "Bills",
        "car" to "The car",
        "security" to "Privacy & security",
        "health" to "Health check",
        "reports" to "Reports",
        "data" to "Data",
        "widget" to "Home screen",
        "release" to "Release readiness",
    )

    private data class Entry(val title: String, val sectionKey: String, val keywords: List<String>)

    private val entries = listOf(
        Entry(
            "Shift schedule",
            "shift",
            listOf(
                "shift", "start", "end", "cutoff", "cut-off", "budget day", "hours",
                "per-night", "copy times", "window", "default shift", "quick shift length",
            ),
        ),
        Entry(
            "Per-night hours",
            "shift",
            listOf("weekday", "night", "shift window", "override", "copy times", "different hours"),
        ),
        Entry("Hourly earning floor", "floor", listOf("floor", "hour", "hourly", "rate", "thin night", "grade")),
        Entry("Shift reminder", "alerts", listOf("reminder", "notification", "alerts", "shift", "before")),
        Entry("Mid-shift warning", "alerts", listOf("pace", "warning", "behind pace", "notification")),
        Entry(
            "Tonight's number notification",
            "alerts",
            listOf("live", "notification", "ongoing", "number", "always visible"),
        ),
        Entry(
            "Remind me to log a missing night",
            "alerts",
            listOf("missing log", "nudge", "log", "reminder", "night", "notification"),
        ),
        Entry(
            "Battery optimisation",
            "alerts",
            listOf("battery", "optimisation", "optimization", "delayed reminders", "background"),
        ),
        Entry("Appearance", "look", listOf("theme", "dark", "light", "appearance", "mode", "phone")),
        Entry(
            "Plan & options",
            "options",
            listOf(
                "pro", "plan", "options", "billing", "subscription", "purchase", "upgrade",
                "buy", "trial", "unlock",
            ),
        ),
        Entry(
            "Add or remove accounts",
            "gigs",
            listOf(
                "account", "accounts", "add account", "remove account", "rename", "move balance",
                "bank", "second bank", "savings", "checking", "cash", "custom", "delete",
            ),
        ),
        Entry(
            "Auto-transfer payouts",
            "gigs",
            listOf(
                "auto-transfer", "auto transfer", "payout", "payouts", "percent", "share",
                "sweep", "savings", "bills account",
            ),
        ),
        Entry(
            "Gig apps",
            "gigs",
            listOf("apps", "platforms", "uber", "lyft", "doordash", "spark", "flex", "enable", "turn off"),
        ),
        Entry("Set money aside first", "bills", listOf("set aside", "envelope", "reserve", "bills", "mark paid")),
        Entry(
            "Payout timing by app",
            "bills",
            listOf("payout", "instant", "weekly", "pending", "timing", "bills"),
        ),
        Entry(
            "Service due",
            "car",
            listOf("service", "oil change", "maintenance", "odometer", "interval", "vehicle", "car"),
        ),
        Entry(
            "Measured cost per mile",
            "car",
            listOf(
                "cost per mile", "wear", "upkeep", "repairs", "tyres", "insurance",
                "vehicle", "car", "mileage",
            ),
        ),
        Entry(
            "Require phone unlock",
            "security",
            listOf("lock", "unlock", "pin", "fingerprint", "security", "privacy", "auto lock"),
        ),
        Entry("Gemini key", "security", listOf("gemini", "key", "api", "coach", "privacy", "security")),
        Entry(
            "What leaves this phone",
            "security",
            listOf("privacy", "data", "leaves", "plaid", "gemini", "security"),
        ),
        Entry("Health check", "health", listOf("health", "check", "diagnostics", "permissions", "self check")),
        Entry("CSV export", "reports", listOf("csv", "export", "report", "reports", "sheet", "download")),
        Entry(
            "Quarterly tax pack",
            "reports",
            listOf(
                "tax", "taxes", "quarter", "quarterly", "pack", "1099", "1099-k", "preparer",
                "export", "report", "reports", "tax payment",
            ),
        ),
        Entry(
            "Backup & restore",
            "data",
            listOf("backup", "backups", "restore", "import", "export", "sealed", "json", "file"),
        ),
        Entry(
            "Weekly sealed copy",
            "data",
            listOf("backup", "weekly", "sealed", "folder", "passphrase", "copy", "test backup", "cloud"),
        ),
        Entry("Restore points", "data", listOf("restore", "points", "snapshots", "undo", "backup")),
        Entry("Demonstration data", "data", listOf("demo", "clear", "wipe", "erase", "reset")),
        Entry("Setup walkthrough", "data", listOf("walkthrough", "tour", "setup", "help")),
        Entry(
            "Widget",
            "widget",
            listOf("widget", "home screen", "redraw", "quick settings", "tile", "log a fare"),
        ),
        Entry("Problem log", "widget", listOf("problem", "log", "diagnostics", "errors", "copy")),
        Entry("Tonight's numbers", "widget", listOf("numbers", "copy", "diagnostics", "snapshot")),
        Entry("Release readiness", "release", listOf("version", "release", "build", "signed", "target sdk")),
    )

    private val normalized: List<Pair<Entry, String>> = entries.map { entry ->
        entry to (
            entry.title + " " + sections[entry.sectionKey].orEmpty() + " " +
                entry.keywords.joinToString(" ")
            ).lowercase(Locale.ROOT)
    }

    /** Matches for [query], in the order the settings are laid out. Blank input matches nothing. */
    fun find(query: String): List<SettingsSearchResult> {
        val tokens = query.trim().lowercase(Locale.ROOT)
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
        if (tokens.isEmpty()) return emptyList()
        return normalized.asSequence()
            .filter { (_, haystack) -> tokens.all { token -> haystack.contains(token) } }
            .map { (entry, _) ->
                SettingsSearchResult(
                    title = entry.title,
                    sectionKey = entry.sectionKey,
                    sectionTitle = sections[entry.sectionKey].orEmpty(),
                )
            }
            .toList()
    }
}
