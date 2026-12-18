package com.steven.nightlybudget.ui

import android.net.Uri
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBar
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.steven.nightlybudget.data.BudgetStore
import com.steven.nightlybudget.domain.Account
import com.steven.nightlybudget.domain.AppState
import com.steven.nightlybudget.domain.Dates
import com.steven.nightlybudget.domain.Money
import com.steven.nightlybudget.domain.TargetEngine
import com.steven.nightlybudget.reminders.TargetBoundaryAlarm
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

enum class Tab(val label: String, val icon: ImageVector) {
    TONIGHT("Tonight", Icons.Filled.Home),
    ITEMS("Bills", Icons.AutoMirrored.Filled.List),
    PLAN("Plan", Icons.Filled.DateRange),
    BALANCES("Money", Icons.Filled.AccountBox),
    HISTORY("Weeks", Icons.Filled.CheckCircle),
    COACH("Coach", Icons.Filled.Star),
    SETTINGS("Settings", Icons.Filled.Settings),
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
    val balanceAccounts = remember(state.settings.enabledPlatforms) { state.visibleAccounts() }
    val savedBalanceDrafts = remember(state.balances, balanceAccounts) {
        balanceAccounts.associateWith { Money.plain(state.balance(it)) }
    }
    var balanceDrafts by remember(savedBalanceDrafts) { mutableStateOf(savedBalanceDrafts) }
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

    val calculationMoment = if (todayOverride != null) {
        LocalDateTime.of(todayOverride, nowOverride ?: computedAt)
    } else actualNow
    val targetNowMillis = calculationMoment.atZone(java.time.ZoneId.systemDefault())
        .toInstant().toEpochMilli()
    val target = remember(state, today, refreshTick, calculationMoment) {
        TargetEngine.compute(
            state = state,
            today = today,
            now = calculationMoment.toLocalTime(),
            actualNow = calculationMoment,
        )
    }
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    LaunchedEffect(saveError) {
        if (saveError != null) {
            snackbar.showSnackbar(saveError)
            onSaveErrorShown()
        }
    }
    val message: (String) -> Unit = { text ->
        scope.launch { snackbar.showSnackbar(text) }
    }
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
            if (moved) "Moved to ${Dates.short(night)} · refreshed"
            else "Tonight's total refreshed",
        )
    }

    // A delete is reversible in this app because the whole document is in memory, so an Undo on the
    // snackbar is both cheaper and safer than stopping every correct delete with a dialog.
    val undo: (String, () -> Unit) -> Unit = { text, restore ->
        scope.launch {
            val result = snackbar.showSnackbar(
                message = text,
                actionLabel = "Undo",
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

    // A large title collapses into the bar as the night's list scrolls, the signature Expressive
    // app bar. Every screen's list is nested under this Scaffold, so they all drive it.
    val appBar = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    // One motion scheme for the app's own transitions too: the theme already gives components the
    // expressive curves, and the bar, the tab change and the screen push should not use a
    // different spring than the control that opened them.
    val motion = MaterialTheme.motionScheme
    // A tab tap is a placement, not a press: the system's segment tick confirms it without a
    // second sound, and nothing buzzes when the tap lands on the tab already showing.
    val taps = rememberTaps()
    // One backdrop for the two glass planes. The page is the source; the bars are siblings
    // that sample it, which is what keeps the blur from sampling itself.
    val hazeState = rememberHazeState()
    val glass = glassChromeAvailable
    val nextShiftLine = if (target.nextShift == null) {
        "No night planned"
    } else {
        "Next shift ${Dates.relative(target.nextShift.date, today)}"
    }

    // The page's own field: a faint warm wash at the top gives the tonal cards something to sit on.
    // Drawn behind the whole Scaffold so the centred column on a wide screen has paper to its left
    // and right instead of a hard edge where the column starts.
    BoxWithConstraints(
        modifier = modifier.fillMaxSize(),
    ) {
        // One column on every screen. Above 680dp the bar, the page and the nav capsule move in
        // together, so a tablet gets this layout with margins rather than a title pinned to the far
        // edge above cards that stop halfway across.
        val sideMargin = if (maxWidth > 680.dp) (maxWidth - 680.dp) / 2 else 0.dp
        Scaffold(
        modifier = Modifier.fillMaxSize().nestedScroll(appBar.nestedScrollConnection),
        containerColor = Color.Transparent,
        // Everything below is inset-aware on its own: the app bar owns the status bar and the
        // navigation bar owns the gesture area. Nothing else may apply those insets again.
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        snackbarHost = { SnackbarHost(hostState = snackbar) },
        topBar = {
            // The platform's large flexible app bar: the title and the next-shift line are its
            // own title and subtitle slots, so the subtitle collapses and expands on the bar's
            // curve instead of a hand-animated second line.
            LargeFlexibleTopAppBar(
                modifier = Modifier.padding(horizontal = sideMargin).chromeGlass(hazeState),
                title = {
                    // ai-design-check-ignore-next-line sentence-case -- the product name is Gig Budget
                    Text(
                        text = "Gig Budget",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                subtitle = {
                    Text(
                        text = nextShiftLine,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = {
                    FilledTonalIconButton(onClick = { tab = Tab.SETTINGS }) {
                        Icon(
                            imageVector = Tab.SETTINGS.icon,
                            contentDescription = "Settings",
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    FilledTonalButton(
                        onClick = { tab = Tab.COACH },
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            start = 14.dp,
                            end = 16.dp,
                        ),
                    ) {
                        Icon(
                            imageVector = Tab.COACH.icon,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Coach")
                    }
                    Spacer(Modifier.width(12.dp))
                },
                windowInsets = appInsets.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
                colors = TopAppBarDefaults.topAppBarColors(
                    // Unfilled at rest, glass once the page slides under it: a tinted band sitting
                    // over nothing reads as a mistake, which is why the placement rule wants the
                    // bar transparent until it is actually covering content.
                    containerColor = Color.Transparent,
                    scrolledContainerColor = if (glass) {
                        glassChromeTint()
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                ),
                scrollBehavior = appBar,
            )
        },
        bottomBar = {
            // Expressive navigation floats as a tonal capsule instead of sitting flush on the
            // screen edge, and the short bar puts the selected icon over its label.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(
                        appInsets.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal),
                    )
                    .padding(horizontal = 16.dp + sideMargin, vertical = 8.dp),
            ) {
                val capsule = MaterialTheme.shapes.extraLarge
                Surface(
                    shape = capsule,
                    // The dock is the second and last glass plane: the Surface itself stays
                    // transparent so the blurred page can come through, and `chromePane` lays the
                    // tint, sheen and hairline over that blur. Where the platform cannot blur, the
                    // same pane is simply opaque.
                    color = if (glass) {
                        Color.Transparent
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    tonalElevation = if (glass) 0.dp else 3.dp,
                    // A shadow under a translucent pane reads as a grey smear on the page rather
                    // than depth: the hairline is what separates glass from what it covers.
                    shadowElevation = if (glass) 0.dp else 8.dp,
                    modifier = Modifier
                        .clip(capsule)
                        .chromeGlass(hazeState)
                        .then(
                            if (glass) {
                                Modifier.chromePane(capsule, glassChromeTint(0.72f))
                            } else {
                                Modifier
                            },
                        ),
                ) {
                    ShortNavigationBar(
                        containerColor = Color.Transparent,
                        windowInsets = WindowInsets(0, 0, 0, 0),
                    ) {
                        listOf(Tab.TONIGHT, Tab.ITEMS, Tab.PLAN, Tab.BALANCES, Tab.HISTORY)
                            .forEach { entry ->
                                ShortNavigationBarItem(
                                    selected = tab == entry,
                                    onClick = {
                                        if (tab != entry) taps.place()
                                        tab = entry
                                    },
                                    icon = {
                                        Icon(imageVector = entry.icon, contentDescription = null)
                                    },
                                    label = { Text(entry.label, maxLines = 1) },
                                )
                            }
                    }
                }
            }
        },
    ) { innerPadding ->
        // The bar collapses as the page scrolls, so its measured height changes every frame.
        // Feeding that into the lists' content padding would shift the page up and down while it
        // moves; the expanded height is recorded once and used from then on.
        val expandedTop = remember { mutableStateOf(innerPadding.calculateTopPadding()) }
        SideEffect {
            if (innerPadding.calculateTopPadding() > expandedTop.value) {
                expandedTop.value = innerPadding.calculateTopPadding()
            }
        }
        val chromePadding = PaddingValues(
            top = expandedTop.value,
            bottom = innerPadding.calculateBottomPadding(),
        )
        Box(
            // No layout padding: the page runs edge to edge under both glass bars, and each
            // screen turns `chromePadding` into its own content padding so items clear the chrome
            // while everything in between scrolls beneath the blur.
            modifier = Modifier.fillMaxSize().hazeSource(hazeState),
            contentAlignment = Alignment.TopCenter,
        ) {
            // The page's own field is part of what the bars sample, not something behind them. The
            // source used to start below this wash, so a dock sitting over empty paper blurred
            // nothing at all and read as a flat tint; with the wash inside the source, the glass
            // has the page's real colour underneath it even when no card is in view.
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
                when (current) {
                    Tab.TONIGHT -> TonightScreen(
                        state = state,
                        chromePadding = chromePadding,
                        target = target,
                        actions = actions,
                        onMessage = message,
                        onUndo = undo,
                        onOpenBalances = { tab = Tab.BALANCES },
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
                    )

                    Tab.BALANCES -> BalancesScreen(
                        state = state,
                        chromePadding = chromePadding,
                        target = target,
                        actions = actions,
                        balanceDrafts = balanceDrafts,
                        onBalanceDraftsChange = { balanceDrafts = it },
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
                        onUndo = undo,
                    )

                    Tab.SETTINGS -> SettingsScreen(
                        state = state,
                        chromePadding = chromePadding,
                        actions = actions,
                        onMessage = message,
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
                    )
                }
            }
        }
    }
    }
}
