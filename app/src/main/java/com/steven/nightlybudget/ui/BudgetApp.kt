package com.steven.nightlybudget.ui

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import com.steven.nightlybudget.ui.icons.AppIcons as Icons
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.steven.nightlybudget.data.BudgetStore
import com.steven.nightlybudget.data.PlayBillingGateway
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.TargetEngine
import com.steven.nightlybudget.reminders.TargetBoundaryAlarm
import androidx.annotation.StringRes
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.Locale
import androidx.compose.ui.res.stringResource
import com.steven.nightlybudget.R
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

enum class Tab(@StringRes val labelRes: Int, val icon: ImageVector) {
    TONIGHT(R.string.ui_budgetapp_tab_tonight, Icons.Filled.Home),
    ITEMS(R.string.ui_budgetapp_tab_bills, Icons.AutoMirrored.Filled.List),
    PLAN(R.string.ui_budgetapp_tab_plan, Icons.Filled.DateRange),
    BALANCES(R.string.ui_budgetapp_tab_money, Icons.Filled.AccountBox),
    HISTORY(R.string.ui_budgetapp_tab_weeks, Icons.Filled.CheckCircle),
    COACH(R.string.ui_budgetapp_coach, Icons.Filled.Star),
    SETTINGS(R.string.ui_budgetapp_tab_settings, Icons.Filled.Settings),
}

private val primaryTabs = listOf(Tab.TONIGHT, Tab.ITEMS, Tab.PLAN, Tab.BALANCES, Tab.HISTORY)

internal fun useNavigationRail(width: Dp): Boolean = width >= 600.dp

/** At large text sizes, a labeled menu keeps every destination readable on a narrow screen. */
@Composable
private fun LargeTextNavigation(tab: Tab, onSelect: (Tab) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val label = stringResource(if (tab in primaryTabs) tab.labelRes else R.string.ui_budgetapp_navigation)
    val description = stringResource(R.string.ui_budgetapp_open_navigation, label)
    Box(Modifier.fillMaxWidth()) {
        TextButton(
            onClick = { expanded = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .semantics { contentDescription = description },
        ) {
            if (tab in primaryTabs) {
                Icon(tab.icon, contentDescription = null)
                Spacer(Modifier.width(8.dp))
            }
            Text(label)
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null)
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            primaryTabs.forEach { entry ->
                DropdownMenuItem(
                    text = { Text(stringResource(entry.labelRes)) },
                    leadingIcon = { Icon(entry.icon, contentDescription = null) },
                    modifier = Modifier.semantics { selected = tab == entry },
                    onClick = {
                        expanded = false
                        onSelect(entry)
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun BudgetApp(
    state: AppState,
    actions: AppActions,
    modifier: Modifier = Modifier,
    appInsets: WindowInsets = WindowInsets.safeDrawing,
    initialTab: Tab = Tab.TONIGHT,
    todayOverride: LocalDate? = null,
    nowOverride: LocalTime? = null,
    /** An offer screenshot shared into the app; the coach reads it as soon as it lands. */
    sharedImage: Uri? = null,
    onSharedImageHandled: () -> Unit = {},
    /** A failed disk write, reported once and then cleared so it is not shown twice. */
    saveError: String? = null,
    onSaveErrorShown: () -> Unit = {},
    /** Opened from a notification action that asked to log a shift. */
    openShiftOnLaunch: Boolean = false,
    onShiftLaunchHandled: () -> Unit = {},
    openStartShiftOnLaunch: Boolean = false,
    onStartShiftLaunchHandled: () -> Unit = {},
    openTipOnLaunch: Boolean = false,
    onTipLaunchHandled: () -> Unit = {},
    /** Opened from a payout-day reminder: Money opens with pending payouts unfolded. */
    openPendingPayoutsOnLaunch: Boolean = false,
    onPendingPayoutsLaunchHandled: () -> Unit = {},
    /** Opened from the widget's fare action: straight to the pad, no tab hunting. */
    openFareOnLaunch: Boolean = false,
    /** The card's Uber or Lyft button: the pad opens already on that platform. */
    openFarePlatform: Account? = null,
    onFareLaunchHandled: () -> Unit = {},
    /** A copy of the document that could not be read, offered on Tonight rather than buried. */
    recovery: BudgetStore.Recovery? = null,
    onRecoverRecovery: () -> Unit = {},
    onDiscardRecovery: () -> Unit = {},
) {
    var tab by rememberSaveable { mutableStateOf(initialTab) }
    // Money balance edits are intentionally saved as a group. Keep their drafts above the tab
    // content so changing tabs does not silently discard numbers the driver has not saved yet.
    // Only accounts the driver actually edited are held here: untouched ones keep following the
    // saved balance, so logging a spend or a transfer elsewhere no longer wipes typed numbers.
    val balanceAccounts = remember(state.settings.enabledPlatforms, state.settings.customAccounts) {
        state.visibleAccounts()
    }
    var editedBalances by remember(balanceAccounts) { mutableStateOf<Map<Account, String>>(emptyMap()) }
    val balanceDrafts = remember(editedBalances, state.balances, balanceAccounts) {
        balanceAccounts.associateWith { account ->
            editedBalances[account] ?: Money.plain(state.balance(account))
        }
    }
    val onBalanceDraftsChange: (Map<Account, String>) -> Unit = { drafts ->
        editedBalances = balanceAccounts.mapNotNull { account ->
            val text = drafts[account] ?: return@mapNotNull null
            if (text == Money.plain(state.balance(account))) null else account to text
        }.toMap()
    }
    // Read one instant for the date, deadline checks and visible freshness label. At the cutoff,
    // the screen must not combine yesterday's budget date with today's clock.
    var actualNowMillis by remember { mutableStateOf(System.currentTimeMillis()) }
    var actualNow by remember {
        mutableStateOf(java.time.Instant.ofEpochMilli(actualNowMillis)
            .atZone(java.time.ZoneId.systemDefault()).toLocalDateTime())
    }
    // The cut-off hour decides which night is running, not the calendar: at 2 a.m. the night that
    // was driven is still the one on screen.
    var today by remember {
        mutableStateOf(todayOverride ?: Dates.nightDateAt(state.settings, actualNowMillis))
    }
    // When the figure on screen was worked out. The shade has carried a stamp since 9.0; the hero
    // now says the same thing, so a stale number is visible before it is acted on.
    var computedAt by remember { mutableStateOf(actualNow.toLocalTime()) }
    // The target is a pure function of the document and the date, but it also reads the clock to
    // decide which bills are late. A refresh has to ask for it again rather than trust the value
    // this composition was built with.
    var refreshTick by remember { mutableStateOf(0) }
    // The mounted screen replaces the whole app surface, and a shift started from it opens the
    // Tonight dialog once it is dismissed.
    var mounted by rememberSaveable { mutableStateOf(false) }
    /** Set by Tonight's "Review payouts" so Money opens with the pending payouts panel expanded. */
    var openPendingPayouts by remember { mutableStateOf(false) }
    /** Set when the driver taps "Not now" on the close-out; cleared once the night is logged. */
    var closeOutDismissed by rememberSaveable { mutableStateOf(false) }
    var openShiftFromMount by remember { mutableStateOf(false) }
    var closeOutDraftFromMount by remember { mutableStateOf<CloseOutDraft?>(null) }
    /** Held here rather than read from the launch extra, which is cleared as soon as the pad opens. */
    var farePlatformOnLaunch by remember { mutableStateOf<Account?>(null) }

    // A widget or card tap is one gesture and should land on one screen: the fare pad, not the
    // Tonight list with a pad button somewhere below the fold.
    LaunchedEffect(openFareOnLaunch, openFarePlatform) {
        if (openFareOnLaunch) {
            farePlatformOnLaunch = openFarePlatform
            mounted = true
            onFareLaunchHandled()
        }
    }

    // First run: nothing below the setup steps is meaningful until the week is described.
    if (!state.settings.onboarded) {
        OnboardingScreen(state = state, actions = actions, modifier = modifier.fillMaxSize())
        return
    }

    if (todayOverride == null) {
        // Recheck ownership whenever the app returns to the foreground, even if
        // the storefront has never been opened. Offline failures keep the last answer.
        val context = LocalContext.current
        val lifecycle = LocalLifecycleOwner.current
        val latestState by rememberUpdatedState(state)
        val latestActions by rememberUpdatedState(actions)
        DisposableEffect(context, lifecycle) {
            val gateway = PlayBillingGateway(
                context, { latestState.settings.entitlements }, {},
                { grant -> latestActions.applyEntitlements(grant.tier, grant.permanent, grant.trialEndsAtMillis) },
            )
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) runCatching { gateway.start(ownershipOnly = true) }
            }
            lifecycle.lifecycle.addObserver(observer)
            onDispose {
                lifecycle.lifecycle.removeObserver(observer)
                gateway.close()
            }
        }
    }

    if (todayOverride == null) {
        // A ticker alone is not enough: Android can freeze an app left in the background for hours,
        // so coming back to it re-reads the clock at once instead of waiting on the next minute.
        val lifecycle = LocalLifecycleOwner.current
        DisposableEffect(lifecycle, state.settings) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    actualNowMillis = System.currentTimeMillis()
                    actualNow = java.time.Instant.ofEpochMilli(actualNowMillis)
                        .atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
                    today = Dates.nightDateAt(state.settings, actualNowMillis)
                    computedAt = actualNow.toLocalTime()
                    refreshTick++
                }
            }
            lifecycle.lifecycle.addObserver(observer)
            onDispose { lifecycle.lifecycle.removeObserver(observer) }
        }
        LaunchedEffect(state.settings, state.items) {
            actualNowMillis = System.currentTimeMillis()
            actualNow = java.time.Instant.ofEpochMilli(actualNowMillis)
                .atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
            today = Dates.nightDateAt(state.settings, actualNowMillis)
            computedAt = actualNow.toLocalTime()
            while (true) {
                val boundary = TargetBoundaryAlarm.nextBoundaryAtMillis(state, actualNowMillis)
                delay(minOf(30_000L, (boundary - actualNowMillis).coerceAtLeast(1L)))
                actualNowMillis = System.currentTimeMillis()
                actualNow = java.time.Instant.ofEpochMilli(actualNowMillis)
                    .atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
                val current = Dates.nightDateAt(state.settings, actualNowMillis)
                if (current != today) {
                    today = current
                }
                computedAt = actualNow.toLocalTime()
                refreshTick++
            }
        }
    }

    LaunchedEffect(sharedImage) {
        if (sharedImage != null) tab = Tab.COACH
    }

    // A notification, widget or shortcut action opens a Tonight dialog, so make sure Tonight is
    // showing even when the app was left on another tab.
    LaunchedEffect(openShiftOnLaunch, openStartShiftOnLaunch, openTipOnLaunch) {
        if (openShiftOnLaunch || openStartShiftOnLaunch || openTipOnLaunch) tab = Tab.TONIGHT
    }
    // A locked option on History asks for the plans in Settings; the request wakes the section.
    var settingsOptionsRequest by remember { mutableStateOf(0) }
    // A payout-day reminder opens Money with the pending payouts unfolded, once per tap.
    LaunchedEffect(openPendingPayoutsOnLaunch) {
        if (openPendingPayoutsOnLaunch) {
            openPendingPayouts = true
            tab = Tab.BALANCES
            onPendingPayoutsLaunchHandled()
        }
    }
    // The close-out stays dismissed across tab switches until logging the night clears the pending
    // flag. The flag lives here because Tonight leaves composition when another tab opens.
    LaunchedEffect(state.pendingShiftCloseOut) {
        if (!state.pendingShiftCloseOut) closeOutDismissed = false
    }
    // The payout deep link is good for one visit to Money; leaving the tab ends it.
    LaunchedEffect(tab) {
        if (tab != Tab.BALANCES) openPendingPayouts = false
    }

    val calculationMoment = if (todayOverride != null) {
        LocalDateTime.of(todayOverride, nowOverride ?: computedAt)
    } else actualNow
    val targetNowMillis = if (todayOverride == null) actualNowMillis else {
        calculationMoment.atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    }
    val target = remember(state, today, refreshTick, calculationMoment, targetNowMillis) {
        TargetEngine.compute(
            state = state,
            today = today,
            now = calculationMoment.toLocalTime(),
            actualNow = calculationMoment,
            actualNowMillis = targetNowMillis,
        )
    }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    // A Gemini reply or a request in flight must outlive the Coach tab's composition.
    val geminiCoachState = remember { GeminiCoachState() }
    // Each tab keeps its scroll position and open fold-outs while another tab is showing.
    val tabStates = rememberSaveableStateHolder()
    LaunchedEffect(saveError) {
        if (saveError != null) {
            snackbar.showSnackbar(saveError)
            onSaveErrorShown()
        }
    }
    val message: (String) -> Unit = { text ->
        scope.launch { snackbar.showSnackbar(text) }
    }
    // Templates for messages raised inside click handlers; resolved here so they follow the current
    // locale and never read resources straight from LocalContext inside composition.
    val movedToTemplate = stringResource(R.string.ui_budgetapp_moved_to)
    val tonightRefreshed = stringResource(R.string.ui_budgetapp_tonight_refreshed)
    val undoLabel = stringResource(R.string.ui_balancesscreen_undo)
    // The one manual way out of a figure that sat on screen across midnight: re-read the clock, work
    // the night out again, and make the shade and widget follow this screen.
    val refreshNight: () -> Unit = {
        actualNowMillis = System.currentTimeMillis()
        actualNow = java.time.Instant.ofEpochMilli(actualNowMillis)
            .atZone(java.time.ZoneId.systemDefault()).toLocalDateTime()
        val night = todayOverride ?: Dates.nightDateAt(state.settings, actualNowMillis)
        val moved = night != today
        today = night
        computedAt = actualNow.toLocalTime()
        refreshTick++
        actions.refreshNight()
        message(
            if (moved) {
                String.format(Locale.getDefault(), movedToTemplate, Dates.short(night))
            } else {
                tonightRefreshed
            },
        )
    }

    // A delete is reversible in this app because the whole document is in memory, so an Undo on the
    // snackbar is both cheaper and safer than stopping every correct delete with a dialog.
    val undo: (String, () -> Unit) -> Unit = { text, restore ->
        scope.launch {
            val result = snackbar.showSnackbar(
                message = text,
                actionLabel = undoLabel,
                duration = SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed) restore()
        }
    }

    // The mount screen takes the whole phone: no app bar, no tabs, display kept on.
    if (mounted) {
        MountedScreen(
            state = state,
            target = target,
            actions = actions,
            onMessage = message,
            onExit = { mounted = false },
            onOpenShift = { draft ->
                mounted = false
                openShiftFromMount = true
                closeOutDraftFromMount = draft
            },
            onLogShift = {
                mounted = false
                openShiftFromMount = true
                closeOutDraftFromMount = null
            },
            initialFarePlatform = farePlatformOnLaunch,
        )
        return
    }

    // Coach and Settings open from the app bar rather than the dock, so system Back returns to
    // Tonight instead of closing the app from underneath them.
    BackHandler(enabled = tab != Tab.TONIGHT) { tab = Tab.TONIGHT }

    // Restore the signature expressive title; the actual content viewport still clears both bars.
    val appBar = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val motion = MaterialTheme.motionScheme
    // A tab tap is a placement, not a press: the system's segment tick confirms it without a
    // second sound, and nothing buzzes when the tap lands on the tab already showing.
    val taps = rememberTaps()
    val nextShiftLine = target.nextShift?.let { shift ->
        val date = Dates.short(shift.date)
        if (shift.date == today) {
            com.steven.nightlybudget.domain.DomainText.t("Work night · $date", "Noche de trabajo · $date")
        } else {
            stringResource(R.string.ui_budgetapp_next_shift, date)
        }
    } ?: stringResource(R.string.ui_budgetapp_no_night_planned)

    // The page's own cool surface wash gives the tonal cards a quiet, consistent backdrop.
    // The page remains centred on wide screens. Navigation moves to a rail when space permits.
    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
    ) {
        val useRail = useNavigationRail(maxWidth)
        val largeLabels = LocalDensity.current.fontScale >= 1.5f
        val railWidth = if (largeLabels) 128.dp else 80.dp
        val pageWidth = maxWidth - if (useRail) railWidth else 0.dp
        val sideMargin = if (pageWidth > 680.dp) (pageWidth - 680.dp) / 2 else 0.dp
        val hazeState = rememberHazeState()
        val glassEnabled = rememberChromeGlassEnabled(state.settings.reduceTransparency)
        val selectTab: (Tab) -> Unit = { entry ->
            if (tab != entry) taps.place()
            if (entry == Tab.BALANCES) openPendingPayouts = false
            tab = entry
        }
        Row(Modifier.fillMaxSize()) {
            if (useRail) {
                NavigationRail(
                    modifier = Modifier.width(railWidth).fillMaxHeight(),
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    windowInsets = appInsets.only(
                        WindowInsetsSides.Top + WindowInsetsSides.Bottom + WindowInsetsSides.Start,
                    ),
                ) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        primaryTabs.forEach { entry ->
                            NavigationRailItem(
                                selected = tab == entry,
                                onClick = { selectTab(entry) },
                                icon = { Icon(entry.icon, contentDescription = null) },
                                label = {
                                    Text(
                                        stringResource(entry.labelRes),
                                        textAlign = TextAlign.Center,
                                    )
                                },
                            )
                        }
                    }
                }
            }
            Scaffold(
                modifier = Modifier.weight(1f).fillMaxHeight().nestedScroll(appBar.nestedScrollConnection),
                containerColor = Color.Transparent,
                // Everything below is inset-aware on its own: the app bar owns the status bar and the
                // navigation bar owns the gesture area. Nothing else may apply those insets again.
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                snackbarHost = { SnackbarHost(hostState = snackbar) },
                topBar = {
                    LargeFlexibleTopAppBar(
                        modifier = Modifier
                            .chromeGlass(hazeState, glassEnabled)
                            .background(
                                if (glassEnabled) glassChromeTint()
                                else MaterialTheme.colorScheme.surfaceContainer,
                            )
                            .padding(horizontal = sideMargin),
                        title = {
                            Text(
                                text = if (tab == Tab.TONIGHT) stringResource(R.string.app_name)
                                else stringResource(tab.labelRes),
                                modifier = Modifier.semantics { heading() },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        },
                        subtitle = if (tab == Tab.TONIGHT) {
                            {
                                Text(
                                    text = nextShiftLine,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        } else {
                            null
                        },
                        actions = {
                            if (tab == Tab.COACH || tab == Tab.SETTINGS) {
                                // These two screens are not in the dock, so the bar carries the way back.
                                FilledTonalIconButton(onClick = { tab = Tab.TONIGHT }) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                                        contentDescription = stringResource(
                                            R.string.ui_mountedscreen_back_to_tonight,
                                        ),
                                    )
                                }
                                Spacer(Modifier.width(12.dp))
                            } else {
                                FilledTonalIconButton(onClick = { tab = Tab.SETTINGS }) {
                                    Icon(
                                        imageVector = Tab.SETTINGS.icon,
                                        contentDescription = stringResource(
                                            R.string.ui_budgetapp_tab_settings,
                                        ),
                                    )
                                }
                                Spacer(Modifier.width(8.dp))
                                if (largeLabels || pageWidth < 380.dp) {
                                    FilledTonalIconButton(onClick = { tab = Tab.COACH }) {
                                        Icon(Tab.COACH.icon, contentDescription = stringResource(R.string.ui_budgetapp_coach))
                                    }
                                } else {
                                    FilledTonalButton(
                                        onClick = { tab = Tab.COACH },
                                        contentPadding = PaddingValues(start = 14.dp, end = 16.dp),
                                    ) {
                                        Icon(
                                            imageVector = Tab.COACH.icon,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(stringResource(R.string.ui_budgetapp_coach))
                                    }
                                }
                                Spacer(Modifier.width(12.dp))
                            }
                        },
                        windowInsets = appInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                        colors = TopAppBarDefaults.topAppBarColors(
                            containerColor = Color.Transparent,
                            titleContentColor = MaterialTheme.colorScheme.onSurface,
                            scrolledContainerColor = Color.Transparent,
                        ),
                        scrollBehavior = appBar,
                    )
                },
                bottomBar = {
                    if (!useRail) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .then(
                                    if (glassEnabled) Modifier else Modifier.background(MaterialTheme.colorScheme.surfaceContainer),
                                )
                                .windowInsetsPadding(
                                    appInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                                )
                                .padding(horizontal = 16.dp + sideMargin, vertical = 8.dp),
                        ) {
                            val shape = MaterialTheme.shapes.extraLarge
                            Box(
                                Modifier
                                    .clip(shape)
                                    .chromeGlass(hazeState, glassEnabled)
                                    .then(
                                        if (glassEnabled) Modifier.chromePane(shape, glassChromeTint())
                                        else Modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh),
                                    ),
                            ) {
                                if (largeLabels) {
                                    LargeTextNavigation(tab = tab, onSelect = selectTab)
                                } else {
                                    ShortNavigationBar(
                                        containerColor = Color.Transparent,
                                        windowInsets = WindowInsets(0, 0, 0, 0),
                                    ) {
                                        primaryTabs.forEach { entry ->
                                            ShortNavigationBarItem(
                                                selected = tab == entry,
                                                onClick = { selectTab(entry) },
                                                icon = { Icon(entry.icon, contentDescription = null) },
                                                label = {
                                                    Text(
                                                        stringResource(entry.labelRes), maxLines = 2,
                                                        style = MaterialTheme.typography.labelSmall,
                                                        textAlign = TextAlign.Center, overflow = TextOverflow.Ellipsis,
                                                    )
                                                },
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                },
            ) { innerPadding ->
                // Lists draw behind the bars and use this padding to keep their first and last items reachable.
                val chromePadding = innerPadding
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .then(if (glassEnabled) Modifier.hazeSource(hazeState) else Modifier),
                    contentAlignment = Alignment.TopCenter,
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize().background(
                            Brush.verticalGradient(
                                listOf(
                                    MaterialTheme.colorScheme.surfaceContainerLow,
                                    MaterialTheme.colorScheme.background,
                                    MaterialTheme.colorScheme.background,
                                ),
                            ),
                        ),
                    )
                    // One column of content on any screen: on a tablet or an unfolded phone the cards stop
                    // growing at 680dp and centre, instead of a hero figure stretched across the table.
                    AnimatedContent(
                        targetState = tab,
                        modifier = Modifier.fillMaxHeight().widthIn(max = 680.dp).fillMaxWidth(),
                        transitionSpec = {
                            (fadeIn(motion.fastEffectsSpec()) +
                                scaleIn(motion.defaultSpatialSpec(), initialScale = 0.95f)) togetherWith
                                (fadeOut(motion.fastEffectsSpec()) +
                                    scaleOut(motion.fastSpatialSpec(), targetScale = 1.03f))
                        },
                        label = "tab",
                    ) { current ->
                        tabStates.SaveableStateProvider(current.name) {
                            when (current) {
                                Tab.TONIGHT -> TonightScreen(
                                    state = state,
                                    chromePadding = chromePadding,
                                    target = target,
                                    actions = actions,
                                    onMessage = message,
                                    onUndo = undo,
                                    onOpenBalances = {
                                        openPendingPayouts = false
                                        tab = Tab.BALANCES
                                    },
                                    onReviewPayouts = {
                                        openPendingPayouts = true
                                        tab = Tab.BALANCES
                                    },
                                    onRefreshNight = refreshNight,
                                    onOpenPlan = { tab = Tab.PLAN },
                                    computedAt = computedAt,
                                    recovery = recovery,
                                    onRecover = onRecoverRecovery,
                                    onDiscardRecovery = onDiscardRecovery,
                                    nowOverride = nowOverride,
                                    targetNowMillis = targetNowMillis,
                                    onOpenMount = { mounted = true },
                                    openShiftOnLaunch = openShiftOnLaunch || openShiftFromMount,
                                    closeOutDraftFromMount = closeOutDraftFromMount,
                                    onShiftLaunchHandled = {
                                        onShiftLaunchHandled()
                                        openShiftFromMount = false
                                        closeOutDraftFromMount = null
                                    },
                                    closeOutDismissed = closeOutDismissed,
                                    onCloseOutDismissed = { closeOutDismissed = true },
                                    openStartShiftOnLaunch = openStartShiftOnLaunch,
                                    onStartShiftLaunchHandled = onStartShiftLaunchHandled,
                                    openTipOnLaunch = openTipOnLaunch,
                                    onTipLaunchHandled = onTipLaunchHandled,
                                )

                                Tab.ITEMS -> ItemsScreen(
                                    state = state,
                                    chromePadding = chromePadding,
                                    target = target,
                                    actions = actions,
                                    onMessage = message,
                                    onUndo = undo,
                                )

                                Tab.PLAN -> PlanScreen(
                                    state = state,
                                    chromePadding = chromePadding,
                                    target = target,
                                    actions = actions,
                                    onUndo = undo,
                                )

                                Tab.BALANCES -> BalancesScreen(
                                    state = state,
                                    chromePadding = chromePadding,
                                    target = target,
                                    actions = actions,
                                    balanceDrafts = balanceDrafts,
                                    onBalanceDraftsChange = onBalanceDraftsChange,
                                    expandPendingPayouts = openPendingPayouts,
                                    onMessage = message,
                                    onUndo = undo,
                                )

                                Tab.HISTORY -> HistoryScreen(
                                    state = state,
                                    chromePadding = chromePadding,
                                    target = target,
                                    actions = actions,
                                    onMessage = message,
                                    onOpenSettings = { tab = Tab.SETTINGS },
                                    onOpenPro = {
                                        settingsOptionsRequest++
                                        tab = Tab.SETTINGS
                                    },
                                    onUndo = undo,
                                )

                                Tab.SETTINGS -> SettingsScreen(
                                    state = state,
                                    chromePadding = chromePadding,
                                    actions = actions,
                                    onMessage = message,
                                    onUndo = undo,
                                    optionsRequest = settingsOptionsRequest,
                                    onOptionsRequestHandled = { settingsOptionsRequest = 0 },
                                    today = today,
                                )

                                Tab.COACH -> CoachScreen(
                                    state = state,
                                    chromePadding = chromePadding,
                                    target = target,
                                    actions = actions,
                                    onMessage = message,
                                    onUndo = undo,
                                    sharedImage = sharedImage,
                                    onSharedImageHandled = onSharedImageHandled,
                                    geminiState = geminiCoachState,
                                    geminiScope = scope,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
