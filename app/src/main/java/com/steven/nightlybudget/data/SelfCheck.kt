package com.steven.nightlybudget.data

import android.app.AlarmManager
import android.app.Notification
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.app.NotificationManagerCompat
import com.steven.nightlybudget.BuildConfig
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.DomainText
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.reminders.BillReminderAlarm
import com.steven.nightlybudget.reminders.LiveTonight
import com.steven.nightlybudget.reminders.Reminders
import com.steven.nightlybudget.reminders.ShiftEndAlarm
import com.steven.nightlybudget.reminders.TargetBoundaryAlarm
import com.steven.nightlybudget.reminders.TonightTileService
import com.steven.nightlybudget.reminders.WeeklyRecapAlarm
import com.steven.nightlybudget.widget.BudgetWidgetReceiver
import com.steven.nightlybudget.widget.WidgetUpdater

/**
 * The handful of things that silently break on a real phone: a notification permission never
 * granted, an exact alarm the system refuses, a battery optimiser that kills the ticker, or a
 * widget the launcher was never told to draw. None of them throw; they just leave the app quiet.
 *
 * Each check therefore says what it found and, where Android allows it, offers the one settings page
 * that fixes it — so a driver can repair the app from the app instead of guessing.
 */
data class SelfCheckItem(
    val name: String,
    val state: State,
    val detail: String,
    /** The settings page that fixes this, when there is one the app may open. */
    val fix: Intent? = null,
) {
    enum class State { OK, ATTENTION, INFO }
}

object SelfCheck {
    fun run(context: Context, state: AppState): List<SelfCheckItem> = buildList {
        add(notifications(context))
        add(exactAlarms(context))
        add(battery(context))
        add(widget(context))
        add(shade(context))
        add(liveUpdate(context))
        add(saveFile(context))
        if (state.settings.onboarded) add(nightlyMath(context, state))
        add(restorePoints(context))
        add(release())
    }

    /**
     * Does every repair the app is allowed to do on its own: re-post the shade, redraw the widget,
     * re-schedule the alarms, refresh the tile, and keep a restore point of the state as it was
     * repaired. Permissions still have to be granted by the driver, so this reports what is left.
     */
    fun repair(context: Context, state: AppState, requestedByUser: Boolean = true): String {
        val before = run(context, state).count { it.state == SelfCheckItem.State.ATTENTION }
        runCatching {
            WidgetUpdater.request(context)
            LiveTonight.sync(context, state)
            Reminders.sync(context, state.settings.remindersEnabled, state.settings)
            Reminders.syncPace(context, state.settings.paceAlertEnabled, state.settings.paceAlertHour)
            Reminders.syncRollover(context, state.settings.remindersEnabled, state.settings)
            BillReminderAlarm.sync(context, state)
            WeeklyRecapAlarm.sync(context, state.settings)
            ShiftEndAlarm.sync(context, state)
            TargetBoundaryAlarm.sync(context, state)
            NightlyMathCheck.run(
                context, state, force = true,
                source = if (requestedByUser) NightlyMathCheck.Source.ON_DEMAND else NightlyMathCheck.Source.AUTOMATIC,
            )
            TonightTileService.refresh(context)
            BudgetStore.snapshot(context, state, "health-repair")
        }.onFailure { AppLog.record(context, "health repair", it) }
        val after = run(context, state).count { it.state == SelfCheckItem.State.ATTENTION }
        AppLog.record(context, "health", "repair · before=$before after=$after")
        return if (after == 0) {
            DomainText.t(
                "Everything the app can fix is fixed. Nothing is waiting on you.",
                "Todo lo que la app puede corregir ya está corregido. Nada depende de ti.",
            )
        } else {
            DomainText.t(
                "Re-posted the shade, redrew the widget and re-armed the alarms. " +
                    "$after still ${if (after == 1) "needs" else "need"} you — the Fix buttons open the right page.",
                "Se volvió a publicar el aviso, se redibujó el widget y se reprogramaron las alarmas. " +
                    (if (after == 1) "Queda 1 pendiente para ti" else "Quedan $after pendientes para ti") +
                    " — los botones Corregir abren la página correcta.",
            )
        }
    }

    private fun nightlyMath(context: Context, state: AppState): SelfCheckItem {
        val last = NightlyMathCheck.last(context)
        val current = last != null && NightlyMathCheck.isCurrent(last, state)
        val passed = last != null && current && last.problems.isEmpty()
        return SelfCheckItem(
            name = DomainText.t("Nightly math", "Cálculo nocturno"),
            state = if (passed) SelfCheckItem.State.OK else SelfCheckItem.State.ATTENTION,
            detail = when {
                last == null || !current -> DomainText.t(
                    "The current budget night has not been checked yet.",
                    "Todavía no se ha verificado la noche actual del presupuesto.",
                )
                passed -> DomainText.t("The dated targets and balances reconcile.", "Las metas y los saldos coinciden.")
                else -> last.problems.joinToString(" · ")
            },
        )
    }

    /** The same findings as text, so a broken morning can be pasted instead of photographed. */
    fun report(context: Context, state: AppState): String = buildString {
        appendLine("Gig Budget ${BuildConfig.VERSION_NAME} · build ${BuildConfig.VERSION_CODE}")
        appendLine("Android ${Build.VERSION.RELEASE} · API ${Build.VERSION.SDK_INT}")
        run(context, state).forEach { item ->
            appendLine("${item.state.name.padEnd(9)} ${item.name}: ${item.detail}")
        }
    }.trim()

    private fun notifications(context: Context): SelfCheckItem {
        val enabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
        return SelfCheckItem(
            name = DomainText.t("Notifications", "Notificaciones"),
            state = if (enabled) SelfCheckItem.State.OK else SelfCheckItem.State.ATTENTION,
            detail = if (enabled) {
                DomainText.t(
                    "Allowed. The evening reminder and the ongoing number can post.",
                    "Permitidas. El recordatorio de la noche y el número fijo se pueden mostrar.",
                )
            } else {
                DomainText.t(
                    "Blocked for this app, so nothing can post. Allow them in the app's notification settings.",
                    "Bloqueadas para esta app, así que no se puede mostrar nada. Permítelas en los ajustes de notificaciones de la app.",
                )
            },
            fix = if (enabled) null else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
        )
    }

    private fun exactAlarms(context: Context): SelfCheckItem {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            return SelfCheckItem(
                name = DomainText.t("Exact alarms", "Alarmas exactas"),
                state = SelfCheckItem.State.OK,
                detail = DomainText.t(
                    "Not restricted on this version of Android.",
                    "Sin restricciones en esta versión de Android.",
                ),
            )
        }
        val manager = context.getSystemService(AlarmManager::class.java)
        val allowed = manager?.canScheduleExactAlarms() == true
        return SelfCheckItem(
            name = DomainText.t("Exact alarms", "Alarmas exactas"),
            state = if (allowed) SelfCheckItem.State.OK else SelfCheckItem.State.ATTENTION,
            detail = if (allowed) {
                DomainText.t(
                    "Allowed. The evening reminder and the roll-over land on the minute.",
                    "Permitidas. El recordatorio de la noche y el cambio de noche llegan al minuto.",
                )
            } else {
                DomainText.t(
                    "Not allowed, so reminders arrive whenever the system feels like it. Allow alarms and reminders.",
                    "No permitidas, así que los recordatorios llegan cuando el sistema quiere. Permite alarmas y recordatorios.",
                )
            },
            fix = if (allowed) null else Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                .setData(Uri.parse("package:${context.packageName}")),
        )
    }

    private fun battery(context: Context): SelfCheckItem {
        val power = context.getSystemService(PowerManager::class.java)
        val exempt = power?.isIgnoringBatteryOptimizations(context.packageName) == true
        return SelfCheckItem(
            name = DomainText.t("Battery optimisation", "Optimización de batería"),
            state = if (exempt) SelfCheckItem.State.OK else SelfCheckItem.State.INFO,
            detail = if (exempt) {
                DomainText.t(
                    "Exempt. The widget and shade can keep following the clock with the app closed.",
                    "Exenta. El widget y el aviso pueden seguir el reloj con la app cerrada.",
                )
            } else {
                DomainText.t(
                    "Optimised. That is fine while the app is open; the widget may lag overnight. Exempt it if the number goes stale.",
                    "Optimizada. Está bien con la app abierta; el widget puede retrasarse durante la noche. Exímela si el número se queda desactualizado.",
                )
            },
            fix = if (exempt) null else Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
        )
    }

    private fun widget(context: Context): SelfCheckItem {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager?.getAppWidgetIds(
            ComponentName(context, BudgetWidgetReceiver::class.java),
        ) ?: IntArray(0)
        return SelfCheckItem(
            name = DomainText.t("Home screen widget", "Widget de pantalla de inicio"),
            state = if (ids.isEmpty()) SelfCheckItem.State.INFO else SelfCheckItem.State.OK,
            detail = when {
                ids.isEmpty() -> DomainText.t(
                    "Not placed. Add it from the launcher's widget picker if you want the number on the home screen.",
                    "No está colocado. Agrégalo desde el selector de widgets del lanzador si quieres el número en la pantalla de inicio.",
                )
                ids.size == 1 -> DomainText.t(
                    "One placed, and the app redraws it on every change.",
                    "Hay uno colocado y la app lo vuelve a dibujar en cada cambio.",
                )
                else -> DomainText.t(
                    "${ids.size} placed, and the app redraws them on every change.",
                    "Hay ${ids.size} colocados y la app los vuelve a dibujar en cada cambio.",
                )
            },
        )
    }

    private fun shade(context: Context): SelfCheckItem {
        val label = ShadeStamp.label(context)
        return SelfCheckItem(
            name = DomainText.t("Ongoing notification", "Notificación fija"),
            state = if (label == null) SelfCheckItem.State.INFO else SelfCheckItem.State.OK,
            detail = label?.let { DomainText.t("Last posted $it.", "Última publicación: $it.") }
                ?: DomainText.t(
                    "Not posted yet. It appears once the app has been opened with the notification switched on.",
                    "Aún no se publica. Aparece cuando se abre la app con la notificación activada.",
                ),
        )
    }

    /**
     * Whether the card can be a live update: Android 16 promotes an ongoing notification to the top
     * of the shade, the lock screen and the status chip, and the driver can switch that off for this
     * app in its own notification settings. A missing promotion is not a fault, so it is said
     * plainly rather than counted as one.
     */
    private fun liveUpdate(context: Context): SelfCheckItem {
        if (Build.VERSION.SDK_INT < 36) {
            return SelfCheckItem(
                name = DomainText.t("Live update", "Actualización en vivo"),
                state = SelfCheckItem.State.INFO,
                detail = DomainText.t(
                    "This version of Android has no live updates. The card still posts as an ongoing notification.",
                    "Esta versión de Android no tiene actualizaciones en vivo. La tarjeta se muestra como notificación fija.",
                ),
            )
        }
        val compat = NotificationManagerCompat.from(context)
        val allowed = compat.canPostPromotedNotifications()
        val posted = runCatching {
            compat.activeNotifications
                .firstOrNull { it.id == LiveTonight.NOTIFICATION_ID }
                ?.notification
        }.getOrNull()
        val promoted = posted != null && posted.flags and Notification.FLAG_PROMOTED_ONGOING != 0
        // The app's own card, judged by Android's own rule. If the request, the style or the title
        // ever went missing, the system would ignore the promotion without an error and the card
        // would quietly go back to being an ordinary one — this is the line that would say so.
        val promotable = if (Build.VERSION.SDK_INT >= 36 && posted != null) {
            runCatching { posted.hasPromotableCharacteristics() }.getOrDefault(true)
        } else {
            posted != null
        }
        return SelfCheckItem(
            name = DomainText.t("Live update", "Actualización en vivo"),
            state = when {
                !allowed -> SelfCheckItem.State.ATTENTION
                promoted -> SelfCheckItem.State.OK
                posted != null && !promotable -> SelfCheckItem.State.ATTENTION
                else -> SelfCheckItem.State.INFO
            },
            detail = when {
                !allowed -> DomainText.t(
                    "Turned off for this app, so the card stays a plain ongoing notification. Allow live updates in its notification settings.",
                    "Desactivada para esta app, así que la tarjeta queda como una notificación fija normal. Permite actualizaciones en vivo en los ajustes de notificaciones.",
                )
                promoted -> DomainText.t(
                    "Promoted: at the top of the shade, on the lock screen and in the status chip.",
                    "Promovida: arriba del panel, en la pantalla bloqueada y en el indicador de estado.",
                )
                posted != null && !promotable -> DomainText.t(
                    "The card is posted but Android will not promote it: it needs a title, an allowed style and the promotion request. This is a fault in the app, not a setting.",
                    "La tarjeta está publicada pero Android no la promueve: necesita un título, un estilo permitido y la solicitud de promoción. Es una falla de la app, no un ajuste.",
                )
                posted == null -> DomainText.t(
                    "Allowed, but the card is not posted right now. Switch the live notification on in Settings.",
                    "Permitida, pero la tarjeta no está publicada ahora. Activa la notificación en vivo en Ajustes.",
                )
                else -> DomainText.t(
                    "Allowed. The system promotes the card while it is posted and nothing else outranks it.",
                    "Permitida. El sistema promueve la tarjeta mientras está publicada y nada la supera.",
                )
            },
            fix = if (allowed) null else Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName),
        )
    }

    private fun saveFile(context: Context): SelfCheckItem {
        val bytes = BudgetStore.documentBytes(context)
        return SelfCheckItem(
            name = DomainText.t("Budget file", "Archivo de presupuesto"),
            state = if (bytes < 0) SelfCheckItem.State.ATTENTION else SelfCheckItem.State.OK,
            detail = if (bytes < 0) {
                DomainText.t(
                    "No file yet: nothing has been saved on this phone.",
                    "Aún no hay archivo: no se ha guardado nada en este teléfono.",
                )
            } else {
                DomainText.t(
                    "$bytes bytes in this app's private storage. Android backup is off.",
                    "$bytes bytes en el almacenamiento privado de esta app. La copia de seguridad de Android está desactivada.",
                )
            },
        )
    }

    private fun restorePoints(context: Context): SelfCheckItem {
        val count = BudgetStore.snapshots(context).size
        return SelfCheckItem(
            name = DomainText.t("Restore points", "Puntos de restauración"),
            state = if (count == 0) SelfCheckItem.State.INFO else SelfCheckItem.State.OK,
            detail = if (count == 0) {
                DomainText.t(
                    "None yet. One is written every time the app opens.",
                    "Aún no hay ninguno. Se escribe uno cada vez que se abre la app.",
                )
            } else {
                DomainText.t(
                    "$count kept, newest first, each read back before it was kept.",
                    "Hay $count guardados, del más reciente al más antiguo, y cada uno se leyó antes de guardarlo.",
                )
            },
        )
    }

    private fun release(): SelfCheckItem = SelfCheckItem(
        name = DomainText.t("Build", "Compilación"),
        state = SelfCheckItem.State.INFO,
        detail = "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) · " +
            if (BuildConfig.DEBUG) DomainText.t("debug build", "compilación de depuración")
            else DomainText.t("signed release build", "compilación firmada de lanzamiento"),
    )
}
