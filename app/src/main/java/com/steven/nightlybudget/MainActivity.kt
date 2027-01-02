package com.steven.nightlybudget

import android.Manifest
import android.app.Activity
import android.app.KeyguardManager
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Button
import androidx.compose.material3.ComposeMaterial3Flags
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.IntentCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.steven.nightlybudget.data.AppLog
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.data.BackupFolder
import com.steven.nightlybudget.data.BudgetRepository
import com.steven.nightlybudget.data.BudgetStore
import com.steven.nightlybudget.domain.Blank
import com.steven.nightlybudget.domain.ThemeMode
import com.steven.nightlybudget.reminders.BillReminderAlarm
import com.steven.nightlybudget.reminders.LiveTonight
import com.steven.nightlybudget.reminders.WeeklyRecapAlarm
import com.steven.nightlybudget.reminders.Reminders
import com.steven.nightlybudget.ui.BudgetApp
import com.steven.nightlybudget.ui.BudgetViewModel
import com.steven.nightlybudget.ui.FoldAwareSurface
import com.steven.nightlybudget.ui.theme.NightlyBudgetTheme
import com.steven.nightlybudget.ui.theme.darkThemeFor
import com.steven.nightlybudget.ui.theme.resolveDark
import com.steven.nightlybudget.ui.theme.windowBackgroundColor
import com.steven.nightlybudget.widget.NightTicker
import com.steven.nightlybudget.widget.WidgetUpdater
import java.io.File

class MainActivity : ComponentActivity() {

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    /**
     * What the launching intent asked for, kept as observable state so it also works when the
     * activity already exists: a notification action arrives through [onNewIntent], not onCreate.
     */
    private var sharedImage by mutableStateOf<Uri?>(null)
    private var logShiftRequested by mutableStateOf(false)
    private var startShiftRequested by mutableStateOf(false)
    private var logTipRequested by mutableStateOf(false)
    /** A payout-day notification asked for Money with the pending payouts panel open. */
    private var reviewPayoutsRequested by mutableStateOf(false)
    private var logFareRequested by mutableStateOf(false)
    /** Which platform the card's button asked for, so the pad opens already on it. */
    private var farePlatformRequested by mutableStateOf<Account?>(null)

    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // TODO: Remove this temporary migration flag when Google drops it.
        ComposeMaterial3Flags.isSnackbarStylingFixEnabled = true

        // Edge-to-edge with transparent bars; icon contrast follows the light/dark theme.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT),
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        AppLog.install(this)
        val repository = BudgetRepository.get(this)
        repository.reconcileExpiredShift()
        val startup = runCatching { repository.state.value }.getOrDefault(Blank.state())
        // The window is painted in the app's own theme from the first frame instead of the phone's.
        // The saved choice also goes to Android, so the system splash screen uses it next launch.
        val systemDark = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
        val startupDark = resolveDark(startup.settings.themeMode, systemDark)
        window.setBackgroundDrawable(ColorDrawable(windowBackgroundColor(startupDark)))
        applyAppNightMode(startup.settings.themeMode)
        // A document that could not be read leaves an empty week; the copy that was kept is offered
        // on the first screen instead of waiting to be found in Settings.
        val recoveryOffer = runCatching { BudgetStore.recoveryCandidate(this) }.getOrNull()
        // A weekly sealed copy, written on the next open after a week has passed, and one restore
        // point per day rather than per launch. Both write and read back the document, so they stay
        // off the main thread and the first frame is not held up by disk work.
        Thread {
            runCatching { BackupFolder.writeIfDue(applicationContext, startup) }
            runCatching { BudgetStore.snapshotDaily(applicationContext, startup) }
        }.start()
        Reminders.sync(this, startup.settings.remindersEnabled, startup.settings)
        runCatching { BillReminderAlarm.sync(this, startup) }
        runCatching { WeeklyRecapAlarm.sync(this, startup.settings) }
        Reminders.syncPace(
            this,
            startup.settings.paceAlertEnabled,
            startup.settings.paceAlertHour,
        )
        Reminders.syncRollover(
            this,
            startup.settings.remindersEnabled,
            startup.settings,
        )
        // The launcher does not reliably ask for a redraw, so opening the app refreshes the widget.
        WidgetUpdater.request(this)
        // Keep the widget and shade following the clock on the nights the app is never opened.
        NightTicker.sync(this)
        LiveTonight.sync(this, startup)
        requestNotificationPermissionIfNeeded(
            startup.settings.remindersEnabled || startup.settings.liveNotificationEnabled ||
                startup.settings.paceAlertEnabled || startup.settings.logNudgeEnabled ||
                startup.settings.payoutReminderEnabled || startup.settings.taxReminderEnabled ||
                startup.settings.billReminderEnabled || startup.settings.weeklyRecapEnabled,
        )

        // "Share" from an offer screen opens the app with the picture; the coach reads it.
        readIntent(intent)

        setContent {
            val viewModel: BudgetViewModel = viewModel(
                factory = BudgetViewModel.factory(applicationContext),
            )
            val state by viewModel.state.collectAsStateWithLifecycle()
            val saveError by viewModel.saveError.collectAsStateWithLifecycle()
            val dark = darkThemeFor(state.settings.themeMode)
            LaunchedEffect(state.settings.themeMode) { applyAppNightMode(state.settings.themeMode) }
            // The system bar icons follow the app's palette, not the phone's: forcing light on a
            // dark phone would otherwise leave white icons over paper. `enableEdgeToEdge` set the
            // system default once; this keeps it true when the setting changes in-app.
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }

            NightlyBudgetTheme(darkTheme = dark, dynamicColor = state.settings.wallpaperColors) {
                FoldAwareSurface(this@MainActivity) {
                    // Text with no explicit colour otherwise falls back to black — invisible on the
                    // dark scheme. The onboarding screen draws before any Scaffold, which is where that
                    // bit the driver: "Your driving week" and "What you have right now" were black on
                    // near-black. One provider at the root covers every such screen.
                    CompositionLocalProvider(
                        LocalContentColor provides MaterialTheme.colorScheme.onBackground,
                    ) {
                        var recovery by remember { mutableStateOf(recoveryOffer) }
                        var unlocked by remember { mutableStateOf(false) }
                        var leftAt by remember { mutableStateOf(0L) }
                        val owner = LocalLifecycleOwner.current

                        // Leaving the app re-locks it, so handing the phone over does not show the budget. A
                        // grace period is a setting: a driver who tabs to a map for ten seconds should not
                        // have to unlock again on every switch back.
                        DisposableEffect(
                            owner,
                            state.settings.securityLockEnabled,
                            state.settings.autoLockMinutes,
                        ) {
                            val observer = LifecycleEventObserver { _, event ->
                                when (event) {
                                    Lifecycle.Event.ON_STOP -> {
                                        leftAt = System.currentTimeMillis()
                                        if (state.settings.autoLockMinutes <= 0) unlocked = false
                                    }
                                    Lifecycle.Event.ON_START -> {
                                        val grace = state.settings.autoLockMinutes * 60_000L
                                        if (state.settings.securityLockEnabled && leftAt > 0L &&
                                            System.currentTimeMillis() - leftAt >= grace
                                        ) {
                                            unlocked = false
                                        }
                                    }
                                    else -> Unit
                                }
                            }
                            owner.lifecycle.addObserver(observer)
                            onDispose { owner.lifecycle.removeObserver(observer) }
                        }

                        // The app switcher's thumbnail and screenshots are the easiest places to leak a
                        // budget, so the window is blocked from capture while the lock is on. Turning the
                        // lock off clears the flag, so screenshots work again.
                        DisposableEffect(state.settings.securityLockEnabled) {
                            if (state.settings.securityLockEnabled) {
                                window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                            } else {
                                window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                            }
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                this@MainActivity.setRecentsScreenshotEnabled(
                                    !state.settings.securityLockEnabled,
                                )
                            }
                            onDispose { }
                        }
                        // The switch has to take effect at once, in both directions: a phone handed over
                        // straight after the lock was turned on used to keep showing the budget until the
                        // app was next left, and there is nothing to ask for once it is turned off.
                        LaunchedEffect(state.settings.securityLockEnabled) {
                            unlocked = !state.settings.securityLockEnabled
                        }

                        if (state.settings.securityLockEnabled && !unlocked) {
                            LockScreen(onUnlocked = { unlocked = true })
                        } else {
                            com.steven.nightlybudget.ui.NightshiftLoop()
                            BudgetApp(
                                state = state,
                                actions = viewModel,
                                sharedImage = sharedImage,
                                onSharedImageHandled = {
                                    sharedImage = null
                                    intent?.removeExtra(Intent.EXTRA_STREAM)
                                },
                                saveError = saveError,
                                onSaveErrorShown = viewModel::clearSaveError,
                                openShiftOnLaunch = logShiftRequested,
                                onShiftLaunchHandled = { logShiftRequested = false },
                                openStartShiftOnLaunch = startShiftRequested,
                                onStartShiftLaunchHandled = { startShiftRequested = false },
                                openTipOnLaunch = logTipRequested,
                                onTipLaunchHandled = { logTipRequested = false },
                                openPendingPayoutsOnLaunch = reviewPayoutsRequested,
                                onPendingPayoutsLaunchHandled = { reviewPayoutsRequested = false },
                                openFareOnLaunch = logFareRequested,
                                openFarePlatform = farePlatformRequested,
                                onFareLaunchHandled = {
                                    logFareRequested = false
                                    farePlatformRequested = null
                                },
                                recovery = recovery,
                                onRecoverRecovery = {
                                    val offer = recovery
                                    if (offer != null && viewModel.importBackup(offer.state)) {
                                        recovery = null
                                    }
                                },
                                onDiscardRecovery = {
                                    recovery?.let { BudgetStore.discardQuarantined(File(filesDir, it.name)) }
                                    recovery = null
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    /**
     * Hands the app's light/dark choice to Android itself. From Android 12 the system keeps this
     * per app and draws the splash screen and starting window in that palette, so a cold start no
     * longer flashes the phone's theme first; the activity handles the resulting uiMode change
     * itself (see configChanges) instead of being recreated. Older versions have no such switch,
     * and only get the window colour set in onCreate.
     */
    private fun applyAppNightMode(mode: ThemeMode) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return
        val wanted = when (mode) {
            ThemeMode.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
            ThemeMode.LIGHT -> UiModeManager.MODE_NIGHT_NO
            ThemeMode.DARK -> UiModeManager.MODE_NIGHT_YES
        }
        val prefs = getSharedPreferences("app_theme", Context.MODE_PRIVATE)
        if (prefs.getInt("night_mode", -1) == wanted) return
        val manager = getSystemService(UiModeManager::class.java) ?: return
        runCatching {
            manager.setApplicationNightMode(wanted)
            prefs.edit().putInt("night_mode", wanted).apply()
        }
    }

    /**
     * Coming back to the app puts the shade back. Android 14+ lets an ongoing card be swiped away,
     * and a phone reopened from the switcher does not run onCreate again — which is why the number
     * used to stay gone until the app was force-stopped and started fresh.
     */
    override fun onResume() {
        super.onResume()
        Thread {
            runCatching {
                val repository = BudgetRepository.get(this)
                repository.reconcileExpiredShift()
                LiveTonight.sync(this, repository.state.value)
                BillReminderAlarm.sync(this, repository.state.value)
            }.onFailure { AppLog.record(this, "live notification", it) }
        }.start()
    }

    /** A second notification action can land on an activity that is already running. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
    }

    private fun readIntent(intent: Intent?) {
        sharedImage = intent.sharedImage()
        logShiftRequested = intent?.getBooleanExtra(EXTRA_LOG_SHIFT, false) == true
        startShiftRequested = intent?.getBooleanExtra(EXTRA_START_SHIFT, false) == true
        logTipRequested = intent?.getBooleanExtra(EXTRA_LOG_TIP, false) == true
        reviewPayoutsRequested = intent?.getBooleanExtra(EXTRA_REVIEW_PAYOUTS, false) == true
        farePlatformRequested = intent?.getStringExtra(EXTRA_FARE_PLATFORM)
            ?.let { name -> BudgetRepository.get(this).state.value.accountById(name)?.takeIf { it.gig } }
        logFareRequested = intent?.getBooleanExtra(EXTRA_QUICK_FARE, false) == true ||
            farePlatformRequested != null
        // The launcher's long-press shortcuts carry an action rather than an extra, because a static
        // shortcut cannot ship one. The clock toggle happens here, before the screen is built, so
        // the app opens already showing the state it just changed.
        when (intent?.action) {
            ACTION_QUICK_FARE -> logFareRequested = true
            ACTION_LOG_SHIFT -> logShiftRequested = true
            ACTION_TOGGLE_SHIFT -> toggleShift()
        }
    }

    private fun toggleShift() {
        runCatching {
            val repository = BudgetRepository.get(this)
            val state = repository.state.value
            if (state.settings.securityLockEnabled) {
                if (state.activeShiftStartedAt != null) logShiftRequested = true
                else startShiftRequested = true
            } else if (state.activeShiftStartedAt != null) {
                repository.stopShift()
            } else {
                startShiftRequested = true
            }
        }.onFailure { AppLog.record(this, "shortcut", it) }
    }

    private fun Intent?.sharedImage(): Uri? = when (this?.action) {
        Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java)
        else -> null
    }

    private fun requestNotificationPermissionIfNeeded(anyEnabled: Boolean) {
        if (!anyEnabled) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    companion object {
        /** Notification actions use this to ask the app to open the log-shift dialog. */
        const val EXTRA_LOG_SHIFT = "com.steven.nightlybudget.LOG_SHIFT"

        /** A widget or shortcut asks the screen to confirm the configured end before starting. */
        const val EXTRA_START_SHIFT = "com.steven.nightlybudget.START_SHIFT"

        /** The ongoing notification's Tip action asks the app to open the tip pad. */
        const val EXTRA_LOG_TIP = "com.steven.nightlybudget.LOG_TIP"

        /** The payout-day reminder opens Money with the pending payouts panel expanded. */
        const val EXTRA_REVIEW_PAYOUTS = "com.steven.nightlybudget.REVIEW_PAYOUTS"

        /** The widget's fare action opens the mounted fare pad in one tap. */
        const val EXTRA_QUICK_FARE = "com.steven.nightlybudget.QUICK_FARE"

        /** The card's Uber and Lyft buttons: open the pad already on that platform. */
        const val EXTRA_FARE_PLATFORM = "com.steven.nightlybudget.FARE_PLATFORM"

        /** The launcher shortcuts, which cannot carry extras and so use their own actions. */
        const val ACTION_QUICK_FARE = "com.steven.nightlybudget.action.QUICK_FARE"
        const val ACTION_LOG_SHIFT = "com.steven.nightlybudget.action.LOG_SHIFT"
        const val ACTION_TOGGLE_SHIFT = "com.steven.nightlybudget.action.TOGGLE_SHIFT"
    }
}

/**
 * The lock gate. It uses the phone's own confirm-credential screen rather than a bespoke PIN, so the
 * app never stores a second secret and works with whatever the driver already unlocks with.
 */
@androidx.compose.runtime.Composable
private fun LockScreen(onUnlocked: () -> Unit) {
    val context = LocalContext.current
    val appName = stringResource(R.string.app_name)
    val unlockDescription = stringResource(R.string.ui_mainactivity_unlock_prompt_description)
    val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
    var credentialUnavailable by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result -> if (result.resultCode == Activity.RESULT_OK) onUnlocked() }

    // The lock gate paints its own background: without one the text followed the app's theme while
    // the window behind it followed the phone's, which made the copy unreadable when the two differ.
    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                stringResource(R.string.ui_mainactivity_locked_title),
                style = MaterialTheme.typography.headlineSmall,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                stringResource(R.string.ui_mainactivity_locked_message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = {
                val prompt = if (keyguard.isDeviceSecure) {
                    keyguard.createConfirmDeviceCredentialIntent(appName, unlockDescription)
                } else null
                if (prompt != null) {
                    credentialUnavailable = false
                    launcher.launch(prompt)
                } else {
                    credentialUnavailable = true
                }
            }) { Text(stringResource(R.string.ui_mainactivity_unlock)) }
            if (credentialUnavailable) {
                Spacer(Modifier.height(12.dp))
                Text(com.steven.nightlybudget.domain.DomainText.t(
                    "Device credentials are unavailable. Set up a screen lock in device settings to unlock your budget.",
                    "Las credenciales no están disponibles. Configura un bloqueo de pantalla para abrir tu presupuesto.",
                ))
                Button(onClick = {
                    runCatching { context.startActivity(Intent(Settings.ACTION_SECURITY_SETTINGS)) }
                }) { Text(com.steven.nightlybudget.domain.DomainText.t("Open device settings", "Abrir ajustes del dispositivo")) }
            }
        }
    }
}
