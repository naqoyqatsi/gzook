package org.gzook.child.launcher

import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.shape.CircleShape
import android.content.Context
import androidx.annotation.StringRes
import android.content.Intent
import android.os.Bundle
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import java.time.Instant
import java.time.LocalDateTime
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.launch
import org.gzook.child.MainActivity
import org.gzook.child.AskStatus
import org.gzook.child.TaskBook.Companion.left
import org.gzook.child.TaskBook.Companion.on
import org.gzook.child.R
import org.gzook.child.app
import org.gzook.design.GzookTheme

private const val HOME_PAGE = 0
private const val APPS_PAGE = 1

/** The home screen: the clock above a torn edge and the home apps below it, with all apps to the right. */
class HomeActivity : ComponentActivity() {
    private val homePresses = MutableSharedFlow<Unit>(extraBufferCapacity = 1)

    override fun onCreate(savedInstanceState: Bundle?) {
        bars(statusLight = false, navigationLight = false)
        super.onCreate(savedInstanceState)
        setContent { GzookTheme { Launcher(homePresses, ::bars) } }
    }

    /** Pressing Home while the home screen shows arrives here. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        homePresses.tryEmit(Unit)
    }

    /** Dark system bar icons over a light color, light icons over a dark one. */
    private fun bars(statusLight: Boolean, navigationLight: Boolean) {
        val transparent = android.graphics.Color.TRANSPARENT
        fun style(light: Boolean) = if (light) SystemBarStyle.light(transparent, transparent) else SystemBarStyle.dark(transparent)
        enableEdgeToEdge(style(statusLight), style(navigationLight))
    }
}

private val shadow = Shadow(Color.Black.copy(alpha = 0.45f), Offset(0f, 2f), 8f)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun Launcher(homePresses: Flow<Unit>, bars: (Boolean, Boolean) -> Unit) {
    val context = LocalContext.current
    val launcher = context.app
    val home = launcher.home
    val loaded by remember { launcher.appList.apps() }.collectAsStateWithLifecycle(null)
    val names by home.names.collectAsStateWithLifecycle()
    val apps = remember(loaded, names) { loaded?.let { list -> withNames(list, names, { it.id }, { it.label }) { app, name -> app.copy(label = name) } } }
    val favoriteIds by home.favorites.collectAsStateWithLifecycle()
    val timeFormat by home.timeFormat.collectAsStateWithLifecycle()
    val theme by home.theme.collectAsStateWithLifecycle()
    val showIcons by home.showIcons.collectAsStateWithLifecycle()
    val pinnedIds by home.pinned.collectAsStateWithLifecycle()
    val font by home.font.collectAsStateWithLifecycle()
    val textSize by home.textSize.collectAsStateWithLifecycle()
    var state by remember { mutableStateOf<ChildState?>(null) }
    LaunchedEffect(Unit) { ChildState.flow(launcher).collect { state = it } }
    // The mode's end may pass while gzook sleeps, so read it again whenever the home screen shows.
    LifecycleResumeEffect(Unit) {
        state = ChildState.read(launcher)
        onPauseOrDispose {}
    }
    val locked = state?.joined == true && state?.locked == true

    val pager = rememberPagerState(HOME_PAGE) { 2 }
    val scope = rememberCoroutineScope()
    var query by rememberSaveable { mutableStateOf("") }
    var lockedApp by remember { mutableStateOf<AppEntry?>(null) }
    var renaming by remember { mutableStateOf<AppEntry?>(null) }
    var removing by remember { mutableStateOf<AppEntry?>(null) }
    var full by remember { mutableStateOf(false) }
    val search = remember { FocusRequester() }
    val list = rememberLazyListState()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current

    fun hideKeyboard() {
        focus.clearFocus()
        keyboard?.hide()
    }

    fun home() {
        hideKeyboard()
        query = ""
        lockedApp = null
        full = false
        scope.launch { pager.animateScrollToPage(HOME_PAGE) }
    }

    fun showApps(searching: Boolean) {
        scope.launch {
            pager.animateScrollToPage(APPS_PAGE)
            if (searching) {
                search.requestFocus()
                keyboard?.show()
            }
        }
    }

    LaunchedEffect(Unit) { homePresses.collect { home() } }
    LaunchedEffect(pager.currentPage, theme, locked) {
        if (pager.currentPage == HOME_PAGE) {
            hideKeyboard()
            query = ""
            list.scrollToItem(0)
            bars(!theme.wallpaper && isLight(theme.top(locked).first), !theme.wallpaper && isLight(theme.bottom))
        } else {
            bars(if (theme.wallpaper) isLight(theme.bottom) else isLight(theme.top(locked).first), isLight(theme.bottom))
        }
    }
    BackHandler(pager.currentPage != HOME_PAGE) { home() }

    val open: (AppEntry) -> Unit = { app ->
        if (app.suspended) {
            hideKeyboard()
            lockedApp = app
        } else if (launcher.appList.launch(app)) {
            query = ""
        }
    }
    // Apps uninstalled since they were added don't take up room on the home screen.
    val homeIds = apps?.let { list -> favoriteIds.filter { id -> list.any { it.id == id } } } ?: favoriteIds
    val actions = AppActions(
        onHome = { app -> app.id in favoriteIds },
        pinned = { app -> app.id in pinnedIds },
        toggleHome = { app ->
            when {
                app.id in favoriteIds -> home.setFavorites(favoriteIds - app.id)
                isFavoritesFull(homeIds, app.id) -> {
                    hideKeyboard()
                    full = true
                }
                else -> home.setFavorites(addFavorite(homeIds, app.id))
            }
        },
        togglePin = { app ->
            val pinning = app.id !in pinnedIds
            home.setPinned(toggle(pinnedIds, app.id))
            // The list keeps its place, which would leave the new pin out of sight above it.
            if (pinning) scope.launch { list.scrollToItem(0) }
        },
        rename = { app ->
            hideKeyboard()
            renaming = app
        },
        // Android asks before it uninstalls an app, so only a web app's shortcut is asked about here.
        uninstall = { app -> if (app.shortcut != null) removing = app else launcher.appList.uninstall(app) },
        askToUse = askIntent(context)?.let { { app: AppEntry -> context.startActivity(askIntent(context, app.component.packageName)) } },
    )
    removing?.let { app ->
        RemoveDialog(app, onDone = { confirmed ->
            removing = null
            if (confirmed) launcher.appList.uninstall(app)
        })
    }
    renaming?.let { app ->
        RenameDialog(app, renamed = app.id in names, onDone = { name ->
            renaming = null
            name?.let { home.rename(app.id, it) }
        })
    }
    val editHome = { context.startActivity(MainActivity.intent(context, MainActivity.HOME_APPS)) }

    lockedApp?.let { app ->
        val until = state?.until?.let { time(context, it) }
        val ask = askIntent(context)
        AlertDialog(
            onDismissRequest = { lockedApp = null },
            title = { Text(stringResource(R.string.locked_title, app.label)) },
            text = { Text(until?.let { stringResource(R.string.locked_until, it) } ?: stringResource(R.string.locked_body)) },
            confirmButton = { TextButton(onClick = { lockedApp = null }) { Text(stringResource(R.string.ok)) } },
            dismissButton = ask?.let {
                {
                    TextButton(onClick = {
                        lockedApp = null
                        context.startActivity(it)
                    }) { Text(stringResource(R.string.home_ask_time)) }
                }
            },
        )
    }
    if (full) {
        AlertDialog(
            onDismissRequest = { full = false },
            title = { Text(stringResource(R.string.full_title)) },
            text = { Text(stringResource(R.string.full_body)) },
            confirmButton = {
                TextButton(onClick = {
                    full = false
                    editHome()
                }) { Text(stringResource(R.string.full_edit)) }
            },
            dismissButton = { TextButton(onClick = { full = false }) { Text(stringResource(R.string.ok)) } },
        )
    }

    val menusOpen = remember { mutableIntStateOf(0) }
    // While an app's menu is open, the screen behind it blurs and darkens.
    val behind by animateFloatAsState(if (menusOpen.intValue > 0) 1f else 0f, label = "behind")
    CompositionLocalProvider(LocalLook provides Look(font.family, textSize.scale), LocalMenusOpen provides menusOpen) {
        HorizontalPager(
            state = pager,
            beyondViewportPageCount = 1,
            modifier = Modifier
                .fillMaxSize()
                .blur(16.dp * behind)
                .drawWithContent {
                    drawContent()
                    drawRect(Color.Black.copy(alpha = 0.25f * behind))
                },
        ) { page ->
            // Focus that comes back to the window, such as after a dialog, stays off the page out of
            // sight, or the pager would scroll to it.
            Box(
                Modifier
                    .fillMaxSize()
                    .focusProperties { enter = { if (page == pager.currentPage) FocusRequester.Default else FocusRequester.Cancel } }
                    .focusGroup(),
            ) {
                when (page) {
                    HOME_PAGE -> HomePage(
                        theme = theme,
                        state = state,
                        locked = locked,
                        timeFormat = timeFormat,
                        showIcons = showIcons,
                        favorites = favoriteIds.mapNotNull { id -> apps?.firstOrNull { it.id == id } },
                        onOpen = open,
                        actions = actions,
                        onAllApps = { showApps(searching = false) },
                        onSearch = { showApps(searching = true) },
                        onGzook = { context.startActivity(MainActivity.intent(context)) },
                    )
                    APPS_PAGE -> AppsPage(
                        theme = theme,
                        locked = locked,
                        apps = apps,
                        pinned = pinnedIds.mapNotNull { id -> apps?.firstOrNull { it.id == id } },
                        showIcons = showIcons,
                        query = query,
                        onQuery = { query = it },
                        search = search,
                        list = list,
                        onOpen = open,
                        actions = actions,
                    )
                }
            }
        }
    }
}

/** The font and text size the child chose for the home screen and the app list. */
private data class Look(val family: FontFamily, val scale: Float)

private val LocalLook = staticCompositionLocalOf { Look(FontFamily.Default, 1f) }

/** How many app menus are open. */
private val LocalMenusOpen = staticCompositionLocalOf { mutableIntStateOf(0) }

/** This style in the chosen font, scaled to the chosen size. */
@Composable
private fun TextStyle.look(): TextStyle {
    val look = LocalLook.current
    return copy(
        fontFamily = look.family,
        fontSize = fontSize * look.scale,
        lineHeight = if (lineHeight.isSpecified) lineHeight * look.scale else lineHeight,
    )
}

/** The time of day, with the weekday if it isn't today. */
private fun time(context: Context, at: Instant): String {
    val ms = at.toEpochMilli()
    val day = if (DateUtils.isToday(ms)) 0 else DateUtils.FORMAT_SHOW_WEEKDAY
    return DateUtils.formatDateTime(context, ms, DateUtils.FORMAT_SHOW_TIME or day)
}

/** Touch and hold opens settings, a swipe up opens all apps and a swipe down opens the search. */
@Composable
private fun HomePage(
    theme: LauncherTheme,
    state: ChildState?,
    locked: Boolean,
    timeFormat: TimeFormat,
    showIcons: Boolean,
    favorites: List<AppEntry>,
    onOpen: (AppEntry) -> Unit,
    actions: AppActions,
    onAllApps: () -> Unit,
    onSearch: () -> Unit,
    onGzook: () -> Unit,
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val swipe = with(density) { 80.dp.toPx() }
    val now by produceState(LocalDateTime.now()) {
        while (true) {
            value = LocalDateTime.now()
            delay(60_000L - value.second * 1000L - value.nano / 1_000_000L)
        }
    }
    val clock = formatClock(now, timeFormat, DateFormat.is24HourFormat(context), Locale.getDefault())
    val (top, onTop) = theme.top(locked)
    val onBottom = theme.onBottom.takeUnless { theme.wallpaper } ?: Color.White
    val textShadow = shadow.takeIf { theme.wallpaper }
    val gzookHint = stringResource(R.string.home_actions)
    BoxWithConstraints(
        Modifier
            .fillMaxSize()
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onLongClickLabel = gzookHint,
                onLongClick = onGzook,
                onClick = {},
            )
            .pointerInput(Unit) {
                var dragged = 0f
                detectVerticalDragGestures(
                    onDragStart = { dragged = 0f },
                    onVerticalDrag = { _, amount -> dragged += amount },
                    onDragEnd = {
                        if (dragged > swipe) onSearch()
                        if (dragged < -swipe) onAllApps()
                    },
                )
            },
    ) {
        // The colored panel is as tall as the mode, the Ask button and the clock.
        var panelHeight by remember { mutableIntStateOf(0) }
        if (theme.wallpaper) {
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.3f), Color.Transparent, Color.Black.copy(alpha = 0.45f)))))
        } else {
            Canvas(Modifier.fillMaxSize()) {
                drawRect(theme.bottom)
                val panel = tornPanel(size.width, panelHeight.toFloat(), density.density)
                // The paper's torn rim shows a little below the color.
                translate(top = 5.dp.toPx()) { drawPath(panel, Color.White.copy(alpha = 0.8f)) }
                drawPath(panel, top)
            }
        }
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .onSizeChanged { panelHeight = it.height }
                    .statusBarsPadding()
                    .padding(start = 28.dp, end = 28.dp, bottom = 40.dp),
            ) {
                // The mode at the start of the top edge, the snail and the Ask button at its end, the clock below them.
                val mode = modeText(state)
                val ask = askIntent(context)
                Row(
                    Modifier.fillMaxWidth().padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    mode?.let {
                        Text(
                            it,
                            style = TextStyle(color = onTop, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, shadow = textShadow).look(),
                            modifier = Modifier
                                .clip(RoundedCornerShape(50))
                                .background(onTop.copy(alpha = 0.14f))
                                .then(if (ask != null) Modifier.clickable(onClickLabel = stringResource(R.string.home_ask_time), role = Role.Button) { context.startActivity(ask) } else Modifier)
                                .padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (ask != null) {
                        val tasks by context.app.tasks.list.collectAsStateWithLifecycle()
                        val today = now.toLocalDate()
                        TaskBuddy(onTop, tasks.left(today), tasks.on(today).size) {
                            context.startActivity(MainActivity.intent(context, MainActivity.TASKS))
                        }
                        Spacer(Modifier.width(12.dp))
                    }
                    ask?.let { AskButton(onTop) { context.startActivity(it) } }
                }
                Spacer(Modifier.height(28.dp))
                val big = TextStyle(
                    color = onTop, fontSize = 96.sp, lineHeight = 88.sp, fontWeight = FontWeight.Black, shadow = textShadow,
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
                ).look()
                // The date's last line sits on the minutes' baseline.
                Row(
                    modifier = Modifier.clearAndSetSemantics { contentDescription = "${clock.hours}:${clock.minutes} ${clock.marker.orEmpty()}, ${clock.weekday} ${clock.date}" },
                ) {
                    Text("${clock.hours}\n${clock.minutes}", style = big, modifier = Modifier.alignBy(LastBaseline))
                    Column(Modifier.alignBy(LastBaseline).padding(start = 18.dp)) {
                        clock.marker?.let { Text(it, style = TextStyle(color = onTop, fontSize = 20.sp, fontWeight = FontWeight.Bold, shadow = textShadow).look()) }
                        Text(
                            clock.weekday.uppercase(),
                            style = TextStyle(color = onTop, fontSize = 15.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp, shadow = textShadow).look(),
                        )
                        Text(clock.date, style = TextStyle(color = onTop.copy(alpha = 0.85f), fontSize = 17.sp, shadow = textShadow).look())
                    }
                }
            }
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 28.dp, end = 28.dp, top = 36.dp, bottom = 16.dp),
            ) {
                if (favorites.isEmpty()) {
                    Text(stringResource(R.string.home_empty), style = TextStyle(color = onBottom.copy(alpha = 0.75f), fontSize = 16.sp, shadow = textShadow).look())
                }
                for (app in favorites) {
                    WithMenu(app, theme, actions, onOpen = { onOpen(app) }, Modifier.alpha(if (app.suspended) 0.45f else 1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                            if (showIcons) {
                                Image(app.icon, contentDescription = null, modifier = Modifier.size(34.dp * LocalLook.current.scale))
                                Spacer(Modifier.width(16.dp))
                            }
                            Text(app.label, style = TextStyle(color = onBottom, fontSize = 24.sp, fontWeight = FontWeight.Medium, shadow = textShadow).look())
                        }
                    }
                }
            }
        }
    }
}

/** A raised hand that opens the Ask page, with a dot while a request waits for an answer. */
@Composable
private fun AskButton(color: Color, onClick: () -> Unit) {
    val asks by LocalContext.current.app.asks.asks.collectAsStateWithLifecycle()
    val now = Instant.now().epochSecond
    val waiting = asks.any { it.status == AskStatus.OPEN && it.expiresAt > now }
    Box {
        Box(
            Modifier
                .size(32.dp)
                .clip(CircleShape)
                .background(color.copy(alpha = 0.14f))
                .clickable(onClickLabel = stringResource(R.string.ask), role = Role.Button, onClick = onClick),
            contentAlignment = Alignment.Center,
        ) {
            Icon(MenuIcons.Hand, contentDescription = stringResource(R.string.ask), tint = color, modifier = Modifier.size(18.dp))
        }
        if (waiting) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .size(9.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.error),
            )
        }
    }
}

/** Opens gzook's page for asking the parents, or null before the phone has joined a family. */
/** Opens the Ask page, asking for the app [packageName] if there is one, or null when the child has no parents to ask. */
private fun askIntent(context: Context, packageName: String? = null): Intent? =
    if (context.app.store.identity != null) MainActivity.intent(context, MainActivity.ASK).putExtra(MainActivity.ASK_APP, packageName) else null

@Composable
private fun modeText(state: ChildState?): String? {
    val context = LocalContext.current
    if (state == null || !state.joined) return null
    val locked = state.locked ?: return null
    val until = state.until?.let { time(context, it) }
    return when {
        locked && until != null -> stringResource(R.string.mode_locked_until, until)
        locked -> stringResource(R.string.mode_locked)
        until != null -> stringResource(R.string.mode_open_until, until)
        else -> stringResource(R.string.mode_open)
    }
}

@Composable
private fun AppsPage(
    theme: LauncherTheme,
    locked: Boolean,
    apps: List<AppEntry>?,
    pinned: List<AppEntry>,
    showIcons: Boolean,
    query: String,
    onQuery: (String) -> Unit,
    search: FocusRequester,
    list: LazyListState,
    onOpen: (AppEntry) -> Unit,
    actions: AppActions,
) {
    val shown = filterApps(apps.orEmpty(), query) { it.label }
    val pinnedShown = if (query.isBlank()) pinned else emptyList()
    val scope = rememberCoroutineScope()
    val ink = theme.onBottom
    val (top, onTop) = theme.top(locked)
    val density = LocalDensity.current
    // Rows above the alphabetical list: the pinned apps with their heading, and the list's own heading.
    val before = if (pinnedShown.isEmpty()) 0 else pinnedShown.size + 2
    Column(
        Modifier
            .fillMaxSize()
            .background(theme.bottom)
            .navigationBarsPadding()
            .imePadding(),
    ) {
        // The search sits on the theme's top color, torn off above the list like on the home screen.
        Box(Modifier.fillMaxWidth()) {
            if (!theme.wallpaper) {
                Canvas(Modifier.matchParentSize()) {
                    val edge = size.height - 14.dp.toPx()
                    val panel = tornPanel(size.width, edge, density.density, seed = 3, depth = 0.3f)
                    translate(top = 4.dp.toPx()) { drawPath(panel, Color.White.copy(alpha = 0.8f)) }
                    drawPath(panel, top)
                }
            }
            val field = if (theme.wallpaper) ink else onTop
            TextField(
                value = query,
                onValueChange = onQuery,
                placeholder = { Text(stringResource(R.string.search), style = TextStyle(color = field.copy(alpha = 0.7f), fontSize = 17.sp).look()) },
                textStyle = TextStyle(fontSize = 17.sp).look(),
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = field.copy(alpha = 0.12f),
                    unfocusedContainerColor = field.copy(alpha = 0.12f),
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    focusedTextColor = field,
                    unfocusedTextColor = field,
                    cursorColor = field,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 40.dp)
                    .focusRequester(search),
            )
        }
        if (apps != null && shown.isEmpty()) {
            Text(stringResource(R.string.search_none, query.trim()), style = TextStyle(color = ink.copy(alpha = 0.7f), fontSize = 16.sp).look(), modifier = Modifier.padding(20.dp))
        }
        Row(Modifier.fillMaxSize()) {
            LazyColumn(state = list, modifier = Modifier.weight(1f).fillMaxHeight()) {
                if (pinnedShown.isNotEmpty()) {
                    item(key = "pinned") { ListHeading(stringResource(R.string.pinned), theme) }
                    items(pinnedShown, key = { "pinned:${it.id}" }) { app -> AppRow(app, theme, showIcons, actions) { onOpen(app) } }
                    item(key = "all") { ListHeading(stringResource(R.string.all_apps), theme) }
                }
                items(shown, key = { it.id }) { app -> AppRow(app, theme, showIcons, actions) { onOpen(app) } }
            }
            if (query.isBlank()) {
                val index = indexLetters(shown) { it.label }
                AlphabetRail(index.map { it.letter }, theme.accent.takeUnless { theme.wallpaper } ?: ink) { letter ->
                    index.firstOrNull { it.letter == letter }?.let { scope.launch { list.scrollToItem(before + it.position) } }
                }
            }
        }
    }
}

@Composable
private fun ListHeading(text: String, theme: LauncherTheme) {
    Text(
        text.uppercase(),
        style = TextStyle(color = (theme.accent.takeUnless { theme.wallpaper } ?: theme.onBottom).copy(alpha = 0.85f), fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp).look(),
        modifier = Modifier
            .padding(start = 20.dp, top = 16.dp, bottom = 4.dp)
            .semantics { heading() },
    )
}

@Composable
private fun AppRow(app: AppEntry, theme: LauncherTheme, showIcons: Boolean, actions: AppActions, onOpen: () -> Unit) {
    WithMenu(app, theme, actions, onOpen) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 52.dp)
                .padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showIcons) {
                Image(app.icon, contentDescription = null, modifier = Modifier.size(32.dp * LocalLook.current.scale).alpha(if (app.suspended) 0.45f else 1f))
                Spacer(Modifier.width(16.dp))
            }
            Text(
                app.label,
                style = TextStyle(color = theme.onBottom.copy(alpha = if (app.suspended) 0.45f else 1f), fontSize = 18.sp).look(),
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** What touching and holding an app can do with it. */
private class AppActions(
    val onHome: (AppEntry) -> Boolean,
    val pinned: (AppEntry) -> Boolean,
    val toggleHome: (AppEntry) -> Unit,
    val togglePin: (AppEntry) -> Unit,
    val rename: (AppEntry) -> Unit,
    val uninstall: (AppEntry) -> Unit,
    /** Asks the parents to let the child use a locked app; null when there are no parents to ask. */
    val askToUse: ((AppEntry) -> Unit)?,
)

/**
 * [content] opens [app] when tapped, and touching and holding it shows a menu of [actions]: a
 * card in the theme's colors, a little see-through, with the app at its top.
 */
@Composable
private fun WithMenu(
    app: AppEntry,
    theme: LauncherTheme,
    actions: AppActions,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val menusOpen = LocalMenusOpen.current
    // An open menu is counted until it closes or leaves the screen with its app, however that happens.
    if (menu) {
        DisposableEffect(Unit) {
            menusOpen.intValue++
            onDispose { menusOpen.intValue-- }
        }
    }
    val haptics = LocalHapticFeedback.current
    val ink = theme.onBottom
    Box(modifier) {
        Box(
            Modifier.combinedClickable(
                role = Role.Button,
                onLongClickLabel = stringResource(R.string.menu_label),
                onLongClick = {
                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                    menu = true
                },
                onClick = onOpen,
            ),
        ) { content() }
        DropdownMenu(
            expanded = menu,
            onDismissRequest = { menu = false },
            offset = DpOffset(20.dp, 0.dp),
            shape = RoundedCornerShape(20.dp),
            containerColor = theme.bottom.copy(alpha = 0.85f),
            tonalElevation = 0.dp,
            shadowElevation = 0.dp,
            border = BorderStroke(1.dp, ink.copy(alpha = 0.12f)),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.widthIn(min = 220.dp, max = 300.dp).padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 10.dp),
            ) {
                Image(app.icon, contentDescription = null, modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(12.dp))
                Text(app.label, maxLines = 1, overflow = TextOverflow.Ellipsis, style = TextStyle(color = ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold).look())
            }
            HorizontalDivider(color = ink.copy(alpha = 0.1f), modifier = Modifier.padding(bottom = 4.dp))
            val choose = { action: (AppEntry) -> Unit -> menu = false; action(app) }
            if (app.suspended) actions.askToUse?.let { MenuItem(R.string.menu_ask_to_use, MenuIcons.Hand, ink) { choose(it) } }
            MenuItem(if (actions.onHome(app)) R.string.menu_remove_home else R.string.menu_add_home, MenuIcons.Home, ink) { choose(actions.toggleHome) }
            MenuItem(if (actions.pinned(app)) R.string.menu_unpin else R.string.menu_pin, MenuIcons.Pin, ink) { choose(actions.togglePin) }
            MenuItem(R.string.menu_rename, MenuIcons.Rename, ink) { choose(actions.rename) }
            if (app.removable) MenuItem(if (app.shortcut != null) R.string.menu_remove else R.string.menu_uninstall, MenuIcons.Uninstall, ink) { choose(actions.uninstall) }
        }
    }
}

@Composable
private fun MenuItem(@StringRes label: Int, icon: ImageVector, ink: Color, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(stringResource(label), style = TextStyle(color = ink, fontSize = 16.sp).look()) },
        leadingIcon = { Icon(icon, contentDescription = null, tint = ink.copy(alpha = 0.6f), modifier = Modifier.size(22.dp)) },
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 16.dp),
    )
}

/** Asks for another name for [app]. [onDone] gets the name, blank for the app's own, or null to keep it as it is. */
@Composable
private fun RenameDialog(app: AppEntry, renamed: Boolean, onDone: (String?) -> Unit) {
    // The whole name starts selected, so typing replaces it.
    var name by remember(app.id) { mutableStateOf(TextFieldValue(app.label, TextRange(0, app.label.length))) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = { onDone(null) },
        icon = { Image(app.icon, contentDescription = null, modifier = Modifier.size(40.dp)) },
        title = { Text(stringResource(R.string.rename_title)) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = if (it.text.length > MAX_NAME) it.copy(text = it.text.take(MAX_NAME)) else it },
                singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { onDone(name.text) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = { TextButton(onClick = { onDone(name.text) }) { Text(stringResource(R.string.rename_save)) } },
        dismissButton = {
            Row {
                if (renamed) TextButton(onClick = { onDone("") }) { Text(stringResource(R.string.rename_reset)) }
                TextButton(onClick = { onDone(null) }) { Text(stringResource(R.string.cancel)) }
            }
        },
    )
}

private const val MAX_NAME = 40

/** Asks before a web app's shortcut is removed. */
@Composable
private fun RemoveDialog(app: AppEntry, onDone: (Boolean) -> Unit) {
    AlertDialog(
        onDismissRequest = { onDone(false) },
        icon = { Image(app.icon, contentDescription = null, modifier = Modifier.size(40.dp)) },
        title = { Text(stringResource(R.string.remove_title, app.label)) },
        confirmButton = { TextButton(onClick = { onDone(true) }) { Text(stringResource(R.string.menu_remove)) } },
        dismissButton = { TextButton(onClick = { onDone(false) }) { Text(stringResource(R.string.cancel)) } },
    )
}

/** The letters of the list down the right edge. Tapping or dragging over one jumps to it. */
@Composable
private fun AlphabetRail(letters: List<String>, color: Color, onSelect: (String) -> Unit) {
    if (letters.size < 2) return
    Column(
        Modifier
            .width(28.dp)
            .fillMaxHeight()
            .padding(vertical = 8.dp)
            .pointerInput(letters) {
                fun letterAt(y: Float) = letters[(y / size.height * letters.size).toInt().coerceIn(0, letters.lastIndex)]
                awaitEachGesture {
                    val down = awaitFirstDown()
                    var current = letterAt(down.position.y)
                    onSelect(current)
                    down.consume()
                    while (true) {
                        val change = awaitPointerEvent().changes.firstOrNull() ?: break
                        if (!change.pressed) break
                        val letter = letterAt(change.position.y)
                        if (letter != current) {
                            current = letter
                            onSelect(letter)
                        }
                        change.consume()
                    }
                }
            },
        verticalArrangement = Arrangement.SpaceEvenly,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        for (letter in letters) {
            Text(letter, style = TextStyle(color = color.copy(alpha = 0.6f), fontSize = 11.sp, fontWeight = FontWeight.Bold))
        }
    }
}
