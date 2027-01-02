package com.steven.nightlybudget.domain

import java.util.Locale

/** One settings row a search matched: what it is called and which fold-out holds it. */
data class SettingsSearchResult(
    val title: String,
    val sectionKey: String,
    val sectionTitle: String,
    val itemKey: String = sectionKey,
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
    val sections: Map<String, String>
        get() = linkedMapOf(
            "shift" to DomainText.t("Shift schedule", "Horario de turnos"),
            "floor" to DomainText.t("Hourly earning floor", "Piso de ganancia por hora"),
            "alerts" to DomainText.t("Alerts & live display", "Alertas y pantalla en vivo"),
            "look" to DomainText.t("Appearance", "Apariencia"),
            "options" to DomainText.t("Plan & options", "Plan y opciones"),
            "gigs" to DomainText.t("Accounts & apps", "Cuentas y apps"),
            "bills" to DomainText.t("Bills", "Facturas"),
            "car" to DomainText.t("The car", "El auto"),
            "security" to DomainText.t("Privacy & security", "Privacidad y seguridad"),
            "health" to DomainText.t("Health check", "Comprobación de estado"),
            "reports" to DomainText.t("Reports", "Informes"),
            "data" to DomainText.t("Data", "Datos"),
            "widget" to DomainText.t("Home screen", "Pantalla de inicio"),
            "release" to DomainText.t("Release readiness", "Preparación para publicación"),
        )

    private data class Entry(
        val title: String,
        val titleEs: String,
        val sectionKey: String,
        val keywords: List<String>,
    )

    private val entries = listOf(
        Entry(
            "Shift schedule",
            "Horario de turnos",
            "shift",
            listOf(
                "shift", "start", "end", "cutoff", "cut-off", "budget day", "hours",
                "per-night", "copy times", "window", "default shift", "quick shift length", "driving days", "gas allowance", "food allowance",
                "turno", "horario", "inicio", "fin", "corte", "día de presupuesto", "horas",
                "por noche", "copiar horas", "ventana", "turno predeterminado", "duración",
            ),
        ),
        Entry(
            "Per-night hours",
            "Horas por noche",
            "shift",
            listOf(
                "weekday", "night", "shift window", "override", "copy times", "different hours",
                "entre semana", "noche", "ventana de turno", "anular", "copiar horas",
                "horas diferentes", "por noche",
            ),
        ),
        Entry(
            "Hourly earning floor",
            "Piso de ganancia por hora",
            "floor",
            listOf(
                "floor", "hour", "hourly", "rate", "thin night", "grade",
                "piso", "hora", "por hora", "tarifa", "noche floja", "calificación", "umbral", "mínimo",
            ),
        ),
        Entry(
            "Shift reminder",
            "Recordatorio de turno",
            "alerts",
            listOf(
                "reminder", "notification", "alerts", "shift", "before",
                "recordatorio", "notificación", "alertas", "turno", "antes",
            ),
        ),
        Entry(
            "Mid-shift warning",
            "Aviso a mitad del turno",
            "alerts",
            listOf(
                "pace", "warning", "behind pace", "notification",
                "ritmo", "aviso", "atrasado", "notificación", "mitad",
            ),
        ),
        Entry(
            "Tonight's number notification",
            "Notificación de la cifra de esta noche",
            "alerts",
            listOf(
                "live", "notification", "ongoing", "number", "always visible",
                "en vivo", "notificación", "permanente", "cifra", "siempre visible", "esta noche",
            ),
        ),
        Entry(
            "Remind me to log a missing night",
            "Recordarme registrar una noche faltante",
            "alerts",
            listOf(
                "missing log", "nudge", "log", "reminder", "night", "notification",
                "registro faltante", "recordatorio", "registrar", "noche", "notificación", "falta",
            ),
        ),
        Entry(
            "Bill due reminder",
            "Recordatorio de factura por vencer",
            "alerts",
            listOf(
                "bill", "bills", "due", "reminder", "notification", "before",
                "factura", "facturas", "vencer", "recordatorio", "notificación", "antes",
            ),
        ),
        Entry(
            "Weekly summary",
            "Resumen semanal",
            "alerts",
            listOf(
                "weekly", "summary", "recap", "payout day", "notification", "last week",
                "resumen", "semanal", "pago", "notificación", "semana pasada",
            ),
        ),
        Entry(
            "Battery optimisation",
            "Optimización de batería",
            "alerts",
            listOf(
                "battery", "optimisation", "optimization", "delayed reminders", "background",
                "batería", "optimización", "recordatorios retrasados", "segundo plano",
            ),
        ),
        Entry(
            "Appearance",
            "Apariencia",
            "look",
            listOf(
                "theme", "dark", "light", "appearance", "mode", "phone", "colors", "wallpaper",
                "reduce", "reduced", "transparency", "glass", "blur", "accessibility",
                "tema", "oscuro", "claro", "apariencia", "modo", "teléfono", "colores",
                "fondo", "reducir", "transparencia", "accesibilidad",
            ),
        ),
        Entry(
            "Plan & options",
            "Plan y opciones",
            "options",
            listOf(
                "pro", "plan", "options", "billing", "subscription", "purchase", "upgrade",
                "buy", "trial", "unlock", "manage subscription",
                "opciones", "facturación", "suscripción", "compra", "mejorar", "comprar",
                "prueba", "desbloquear",
            ),
        ),
        Entry(
            "Add or remove accounts",
            "Agregar o quitar cuentas",
            "gigs",
            listOf(
                "account", "accounts", "add account", "remove account", "rename", "move balance",
                "bank", "second bank", "savings", "checking", "cash", "custom", "delete",
                "cuenta", "cuentas", "agregar cuenta", "quitar cuenta", "renombrar", "mover saldo",
                "banco", "segundo banco", "ahorros", "cheques", "efectivo", "personalizada", "eliminar",
            ),
        ),
        Entry(
            "Auto-transfer payouts",
            "Transferencia automática de pagos",
            "gigs",
            listOf(
                "auto-transfer", "auto transfer", "payout", "payouts", "percent", "share",
                "sweep", "savings", "bills account",
                "transferencia automática", "transferencia", "pago", "pagos", "porcentaje",
                "parte", "ahorro", "ahorros", "cuenta de facturas",
            ),
        ),
        Entry(
            "Gig apps",
            "Apps de reparto",
            "gigs",
            listOf(
                "apps", "platforms", "uber", "lyft", "doordash", "spark", "flex", "enable", "turn off",
                "aplicaciones", "plataformas", "activar", "desactivar", "apagar",
            ),
        ),
        Entry(
            "Set money aside first",
            "Apartar dinero primero",
            "bills",
            listOf(
                "set aside", "envelope", "reserve", "bills", "mark paid",
                "apartar", "reservar", "sobre", "facturas", "marcar pagada", "ahorrar",
            ),
        ),
        Entry(
            "Payout timing by app",
            "Horario de pago por app",
            "bills",
            listOf(
                "payout", "instant", "instant fee", "weekly", "pending", "timing", "bills",
                "pago", "instantáneo", "semanal", "pendiente", "horario", "facturas",
            ),
        ),
        Entry(
            "Service due",
            "Servicio pendiente",
            "car",
            listOf(
                "service", "oil change", "maintenance", "odometer", "interval", "vehicle", "car",
                "servicio", "mantenimiento", "cambio de aceite", "odómetro", "intervalo",
                "vehículo", "auto", "carro",
            ),
        ),
        Entry(
            "Measured cost per mile",
            "Costo medido por milla",
            "car",
            listOf(
                "cost per mile", "wear", "upkeep", "repairs", "tyres", "insurance",
                "vehicle", "car", "mileage", "mileage deduction",
                "costo por milla", "desgaste", "mantenimiento", "reparaciones", "llantas",
                "seguro", "vehículo", "auto", "millaje", "millas",
            ),
        ),
        Entry(
            "Require phone unlock",
            "Requerir desbloqueo del teléfono",
            "security",
            listOf(
                "lock", "unlock", "pin", "fingerprint", "security", "privacy", "auto lock",
                "bloqueo", "desbloquear", "huella", "seguridad", "privacidad", "bloqueo automático",
            ),
        ),
        Entry(
            "Gemini key",
            "Clave de Gemini",
            "security",
            listOf(
                "gemini", "key", "api", "coach", "privacy", "security",
                "clave", "privacidad", "seguridad",
            ),
        ),
        Entry(
            "What leaves this phone",
            "Qué sale de este teléfono",
            "security",
            listOf(
                "privacy", "data", "leaves", "plaid", "gemini", "security",
                "privacidad", "datos", "sale", "salen", "seguridad", "teléfono",
            ),
        ),
        Entry(
            "Health check",
            "Comprobación de estado",
            "health",
            listOf(
                "health", "check", "diagnostics", "permissions", "self check",
                "salud", "estado", "comprobación", "diagnóstico", "permisos", "autoverificación",
            ),
        ),
        Entry(
            "CSV export",
            "Exportación CSV",
            "reports",
            listOf(
                "csv", "export", "report", "reports", "sheet", "download",
                "exportar", "exportación", "informe", "informes", "hoja", "descargar",
            ),
        ),
        Entry(
            "Quarterly tax pack",
            "Paquete fiscal trimestral",
            "reports",
            listOf(
                "tax", "taxes", "quarter", "quarterly", "pack", "1099", "1099-k", "preparer",
                "export", "report", "reports", "tax payment",
                "impuesto", "impuestos", "trimestre", "trimestral", "paquete", "preparador",
                "exportar", "informe", "informes", "pago de impuestos",
            ),
        ),
        Entry(
            "Backup & restore",
            "Copia de seguridad y restauración",
            "data",
            listOf(
                "backup", "backups", "restore", "import", "export", "sealed", "json", "file",
                "copia", "copias", "respaldo", "restaurar", "restauración", "importar",
                "exportar", "sellada", "archivo",
            ),
        ),
        Entry(
            "Weekly sealed copy",
            "Copia semanal sellada",
            "data",
            listOf(
                "backup", "weekly", "sealed", "folder", "passphrase", "copy", "test backup", "cloud",
                "copia", "respaldo", "semanal", "sellada", "carpeta", "frase de contraseña",
                "probar respaldo", "nube",
            ),
        ),
        Entry(
            "Restore points",
            "Puntos de restauración",
            "data",
            listOf(
                "restore", "points", "snapshots", "undo", "backup",
                "restaurar", "restauración", "puntos", "punto", "instantáneas", "deshacer", "copia",
            ),
        ),
        Entry(
            "Erase local app data",
            "Eliminar datos locales",
            "data",
            listOf("erase", "wipe", "delete", "permanent", "clear app data", "borrar", "eliminar", "permanente"),
        ),
        Entry(
            "Demonstration data",
            "Datos de demostración",
            "data",
            listOf(
                "demo", "clear", "clear all", "reset",
                "demostración", "borrar", "limpiar", "reiniciar", "eliminar",
            ),
        ),
        Entry(
            "Setup walkthrough",
            "Tutorial de configuración",
            "data",
            listOf("walkthrough", "tour", "setup", "help", "guía", "recorrido", "configuración", "ayuda"),
        ),
        Entry(
            "Widget",
            "Widget",
            "widget",
            listOf(
                "widget", "home screen", "redraw", "quick settings", "tile", "log a fare",
                "pantalla de inicio", "redibujar", "ajustes rápidos", "mosaico", "registrar tarifa",
            ),
        ),
        Entry(
            "Problem log",
            "Registro de problemas",
            "widget",
            listOf(
                "problem", "log", "diagnostics", "errors", "copy",
                "problema", "registro", "diagnóstico", "errores", "copiar",
            ),
        ),
        Entry(
            "Tonight's numbers",
            "Cifras de esta noche",
            "widget",
            listOf(
                "numbers", "copy", "diagnostics", "snapshot",
                "cifras", "números", "copiar", "diagnóstico", "instantánea",
            ),
        ),
        Entry(
            "Tax reminder",
            "Recordatorio de impuestos",
            "alerts",
            listOf("tax reminder", "tax deadline", "notification", "impuestos", "recordatorio", "notificación"),
        ),
        Entry(
            "Payout reminder",
            "Recordatorio de pago",
            "alerts",
            listOf("payout reminder", "weekly payout", "notification", "pago", "recordatorio", "notificación"),
        ),
        Entry(
            "Restore purchases",
            "Restaurar compras",
            "options",
            listOf("restore purchases", "google play", "restaurar compras", "compras"),
        ),
    )

    /** Matches for [query], in the order the settings are laid out. Blank input matches nothing. */
    fun find(query: String): List<SettingsSearchResult> {
        val tokens = query.trim().lowercase(Locale.ROOT)
            .split(Regex("\\s+"))
            .filter { it.isNotBlank() }
        if (tokens.isEmpty()) return emptyList()
        val sectionTitles = sections
        return entries.asSequence()
            .map { entry ->
                val title = if (DomainText.isSpanish) entry.titleEs else entry.title
                val haystack = (
                    title + " " + sectionTitles[entry.sectionKey].orEmpty() + " " +
                        entry.keywords.joinToString(" ")
                    ).lowercase(Locale.ROOT)
                entry to haystack
            }
            .filter { (_, haystack) -> tokens.all { token -> haystack.contains(token) } }
            .map { (entry, _) -> entry.result() }
            .toList()
    }

    /** The same destinations used by search, for navigation checks and discoverability. */
    fun all(): List<SettingsSearchResult> = entries.map { it.result() }

    private fun Entry.result(): SettingsSearchResult =
        SettingsSearchResult(
            title = if (DomainText.isSpanish) titleEs else title,
            sectionKey = sectionKey,
            sectionTitle = sections[sectionKey].orEmpty(),
            itemKey = when (title) {
                "Per-night hours", "Shift schedule" -> "shift"
                "Hourly earning floor" -> "floor"
                "Shift reminder" -> "reminder"
                "Mid-shift warning" -> "pace"
                "Tonight's number notification" -> "live"
                "Remind me to log a missing night" -> "log-nudge"
                "Bill due reminder" -> "bill-reminder"
                "Tax reminder" -> "tax-reminder"
                "Payout reminder" -> "payout-reminder"
                "Restore purchases" -> "options"
                "Weekly summary" -> "weekly-recap"
                "Battery optimisation" -> "battery-hint"
                "Set money aside first" -> "set-aside"
                "Payout timing by app" -> "payout-timing"
                "Service due" -> "service-due"
                "Measured cost per mile" -> "cost-per-mile"
                "Require phone unlock" -> "lock"
                "Gemini key" -> "key"
                "What leaves this phone" -> "privacy"
                "Health check" -> "health"
                "CSV export" -> "export"
                "Quarterly tax pack" -> "tax-pack"
                "Backup & restore" -> "backup-restore"
                "Weekly sealed copy" -> "weekly-copy"
                "Restore points" -> "snapshots"
                "Demonstration data" -> "demo"
                "Erase local app data" -> "erase"
                "Setup walkthrough" -> "walkthrough"
                "Widget" -> "widget"
                "Problem log" -> "diagnostics"
                "Tonight's numbers" -> "tonight-numbers"
                else -> sectionKey
            },
        )
}
