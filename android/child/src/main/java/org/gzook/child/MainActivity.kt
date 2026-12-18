package org.gzook.child

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateUtils
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import org.gzook.child.launcher.MenuIcons
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Alignment
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Icon
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.gzook.child.launcher.HomeAppsPage
import org.gzook.child.launcher.AppearancePage
import org.gzook.design.Card
import org.gzook.design.GzookTheme
import org.gzook.design.ListRow
import org.gzook.design.ModePanel
import org.gzook.design.Note
import org.gzook.design.Screen
import org.gzook.design.Section
import java.time.Instant
import java.time.LocalDate
import org.gzook.child.TaskBook.Companion.left

private enum class Page { HUB, ASK, TASKS, APPEARANCE, HOME_APPS, FAMILY, APPS, ABOUT, SCAN }

/**
 * The gzook hub, opened by touching and holding the home screen: asking the parents, the home
 * screen's appearance and apps, the phone's settings, the family, the gzook apps and About.
 */
class MainActivity : ComponentActivity() {
    /** The page that an intent asked for, such as the Ask page from the home screen. */
    private val requested = mutableStateOf<Page?>(null)

    /** The app that an intent asked the Ask page to ask for. */
    private val requestedApp = mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) request(intent)
        setContent {
            GzookTheme {
                var page by rememberSaveable { mutableStateOf(Page.HUB) }
                // A page the home screen opened directly goes back to the home screen, not to the hub.
                var direct by rememberSaveable { mutableStateOf(false) }
                var askFor by rememberSaveable { mutableStateOf<String?>(null) }
                LaunchedEffect(requested.value) {
                    requested.value?.let {
                        page = it
                        direct = it != Page.HUB
                        askFor = requestedApp.value
                    }
                    requested.value = null
                }
                val back = {
                    if (direct) finish() else page = Page.HUB
                }
                when (page) {
                    Page.HUB -> HubPage(onBack = ::finish) {
                        direct = false
                        page = it
                    }
                    Page.ASK -> AskPage(back, askFor)
                    Page.TASKS -> TasksPage(back)
                    Page.FAMILY -> FamilyPage(back)
                    Page.APPS -> AppsPage(back)
                    Page.ABOUT -> AboutPage(back)
                    Page.SCAN -> ScanPage(back)
                    Page.APPEARANCE -> AppearancePage(back)
                    Page.HOME_APPS -> HomeAppsPage(back)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        request(intent)
        if (requested.value == null) requested.value = Page.HUB
    }

    private fun request(intent: Intent?) {
        requestedApp.value = intent?.getStringExtra(ASK_APP)
        requested.value = pageOf(intent)
    }

    private fun pageOf(intent: Intent?): Page? = when (intent?.getStringExtra(PAGE)) {
        ASK -> Page.ASK
        TASKS -> Page.TASKS
        HOME_APPS -> Page.HOME_APPS
        else -> null
    }

    companion object {
        /** An extra that opens a page: [ASK], [TASKS] or [HOME_APPS]. */
        const val PAGE = "page"
        const val ASK = "ask"
        const val TASKS = "tasks"
        const val HOME_APPS = "home_apps"

        /** An extra with the package name of the app that the [ASK] page asks for. */
        const val ASK_APP = "ask_app"

        /** Opens the hub, or [page] in it. */
        fun intent(context: Context, page: String? = null): Intent =
            Intent(context, MainActivity::class.java).putExtra(PAGE, page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

@Composable
private fun HubPage(onBack: () -> Unit, open: (Page) -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val joined = app.store.identity != null
    Screen(stringResource(R.string.app_name), onBack, stringResource(R.string.back)) {
        if (!joined) {
            ModePanel(stringResource(R.string.home_not_joined), stringResource(R.string.home_not_joined_body), locked = null)
            if (app.store.setupLink != null) {
                Note(stringResource(R.string.scan_joining))
            } else {
                Button(onClick = { open(Page.SCAN) }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text(stringResource(R.string.scan))
                }
            }
            Spacer(Modifier.height(12.dp))
        }
        Card {
            if (joined) {
                val asks by app.asks.asks.collectAsStateWithLifecycle()
                val now = Instant.now().epochSecond
                val waiting = asks.count { it.status == AskStatus.OPEN && it.expiresAt > now }
                HubRow(stringResource(R.string.ask), MenuIcons.Hand, Color(0xFFF2A93B), waiting) { open(Page.ASK) }
                val tasks by app.tasks.list.collectAsStateWithLifecycle()
                HubRow(stringResource(R.string.tasks), MenuIcons.Checklist, Color(0xFF2FA4A9), tasks.left(LocalDate.now())) { open(Page.TASKS) }
            }
            HubRow(stringResource(R.string.appearance), MenuIcons.Palette, Color(0xFFE0607E)) { open(Page.APPEARANCE) }
            HubRow(stringResource(R.string.settings_apps), MenuIcons.Grid, Color(0xFF4C8BF5)) { open(Page.HOME_APPS) }
            if (joined) {
                HubRow(stringResource(R.string.family), MenuIcons.Family, Color(0xFF3FA66B)) { open(Page.FAMILY) }
            }
        }
        Spacer(Modifier.height(16.dp))
        Card {
            HubRow(stringResource(R.string.apps), MenuIcons.Download, Color(0xFF7A5AF5)) { open(Page.APPS) }
            HubRow(stringResource(R.string.hub_phone_settings), MenuIcons.Settings, Color(0xFF7D8590)) {
                try {
                    context.startActivity(Intent(Settings.ACTION_SETTINGS))
                } catch (_: ActivityNotFoundException) {
                }
            }
            HubRow(stringResource(R.string.about), MenuIcons.Info, Color(0xFF5B6B8C)) { open(Page.ABOUT) }
        }
    }
}

@Composable
private fun AppsPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val installer = context.app.installer
    val offered by installer.offered.collectAsStateWithLifecycle()
    val chosen by installer.chosen.collectAsStateWithLifecycle()
    val progress by installer.progress.collectAsStateWithLifecycle()
    val state by installer.state.collectAsStateWithLifecycle()
    Screen(stringResource(R.string.apps), onBack, stringResource(R.string.back)) {
        val self = offered.firstOrNull { gzookPackage(it.app) == context.packageName }
        val mandatory = offered.filter { !it.optional && it != self }
        val optional = offered.filter { it.optional }
        Card {
            val selfState = when (val p = progress[context.packageName]) {
                Installer.Progress.Installing -> stringResource(R.string.apps_this_app_installing, self?.versionName.orEmpty())
                is Installer.Progress.Failed -> stringResource(R.string.apps_failed, p.reason)
                else -> stringResource(R.string.apps_this_app, BuildConfig.VERSION_NAME)
            }
            ListRow(stringResource(R.string.app_name), selfState)
            for (app in mandatory) {
                if (app.web) WebAppRow(app) else ListRow(app.name, appState(app, installer, progress))
            }
        }
        if (mandatory.isEmpty() && optional.isEmpty() && offered.isNotEmpty()) {
            Note(stringResource(R.string.apps_none))
        }
        if (optional.isNotEmpty()) {
            Section(stringResource(R.string.apps_optional))
            Card {
                for (app in optional) {
                    if (app.web) {
                        WebAppRow(app)
                        continue
                    }
                    val on = app.app in chosen
                    ListRow(stringResource(R.string.apps_android_name, app.name), if (on) appState(app, installer, progress) else app.description, trailing = {
                        TextButton(onClick = { installer.choose(app.app, !on) }) {
                            Text(stringResource(if (on) R.string.apps_remove else R.string.apps_add))
                        }
                    })
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        Card {
            val checking = state == Installer.CheckState.Checking
            ListRow(
                stringResource(R.string.apps_check),
                when (val s = state) {
                    Installer.CheckState.Checking -> stringResource(R.string.apps_checking)
                    Installer.CheckState.NotSetUp -> stringResource(R.string.apps_not_set_up)
                    is Installer.CheckState.Failed -> stringResource(R.string.apps_check_failed, s.reason)
                    is Installer.CheckState.Idle -> s.lastChecked?.let {
                        stringResource(R.string.apps_checked, DateUtils.formatDateTime(context, it.toEpochMilli(), DateUtils.FORMAT_SHOW_TIME))
                    }
                },
                onClick = if (checking) null else ({ installer.check(manual = true) }),
            )
        }
    }
}

/** A web app (PWA), which gzook can't install: Open shows it in Chrome, where the child can install it. */
@Composable
private fun WebAppRow(app: CatalogApp) {
    val context = LocalContext.current
    ListRow(stringResource(R.string.apps_web_name, app.name), app.description, trailing = {
        TextButton(onClick = { openInChrome(context, app.url) }) { Text(stringResource(R.string.apps_open)) }
    })
}

private const val CHROME = "com.android.chrome"

/** Opens [url] in Chrome, or in another browser if Chrome isn't there. */
private fun openInChrome(context: android.content.Context, url: String) {
    val page = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        context.startActivity(Intent(page).setPackage(CHROME))
    } catch (_: ActivityNotFoundException) {
        try {
            context.startActivity(page)
        } catch (_: ActivityNotFoundException) {
        }
    }
}

/** How an Android app on the phone is: its version, or what gzook is doing with it. */
@Composable
private fun appState(app: CatalogApp, installer: Installer, progress: Map<String, Installer.Progress>): String {
    val release = app.release ?: return app.description
    val name = gzookPackage(release.app)
    val installed = installer.installedVersion(name)
    return when (val p = progress[name]) {
        Installer.Progress.Installing -> stringResource(R.string.apps_installing, release.versionName)
        Installer.Progress.Removing -> stringResource(R.string.apps_removing)
        is Installer.Progress.Failed -> stringResource(R.string.apps_failed, p.reason)
        null -> if (installed != null && installed.longVersionCode >= release.versionCode) {
            stringResource(R.string.apps_current, installed.versionName.orEmpty())
        } else {
            stringResource(R.string.apps_waiting, release.versionName)
        }
    }
}

@Composable
private fun AboutPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val identity = app.store.identity
    Screen(stringResource(R.string.about), onBack, stringResource(R.string.back)) {
        Card {
            ListRow(stringResource(R.string.about_version), BuildConfig.VERSION_NAME)
            ListRow(stringResource(R.string.about_phone), "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
            ListRow(stringResource(R.string.about_server), identity?.server ?: stringResource(R.string.about_no_server))
            identity?.let { ListRow(stringResource(R.string.about_device), it.deviceId) }
        }
        Section(stringResource(R.string.about_privacy))
        Note(stringResource(R.string.about_privacy_body))
        Section(stringResource(R.string.about_code))
        Card {
            ListRow(stringResource(R.string.about_source), stringResource(R.string.about_license), onClick = {
                try {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(SOURCE)))
                } catch (_: ActivityNotFoundException) {
                }
            })
        }
        if (BuildConfig.DEBUG) {
            Section(stringResource(R.string.about_debug))
            Card {
                ListRow(stringResource(R.string.about_release), stringResource(R.string.about_release_body), onClick = {
                    app.background {
                        app.enforcer.release()
                        Restrictions.release(app)
                    }
                })
            }
        }
    }
}

/** Connects the phone to a family with the code a parent shows in the parent app. */
@Composable
private fun ScanPage(onDone: () -> Unit) {
    val context = LocalContext.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) ask.launch(Manifest.permission.CAMERA) }
    var wrong by remember { mutableStateOf(false) }
    var joined by remember { mutableStateOf(false) }
    Screen(stringResource(R.string.scan_title), onDone, stringResource(R.string.back)) {
        Note(stringResource(R.string.scan_body))
        if (granted) {
            Box(
                Modifier
                    .padding(16.dp)
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(24.dp)),
            ) {
                QrScanner(
                    onScanned = { text ->
                        val link = SetupCode.fromScan(text)
                        if (link == null) {
                            wrong = true
                        } else if (!joined) {
                            joined = true
                            context.app.join(link)
                            onDone()
                        }
                    },
                    modifier = Modifier.fillMaxSize(),
                )
            }
        } else {
            Note(stringResource(R.string.scan_no_camera))
        }
        if (wrong) Note(stringResource(R.string.scan_wrong))
    }
}

private const val SOURCE = "https://github.com/naqoyqatsi/gzook"

/** A hub row: a colored tile with [icon], the title, a count of waiting requests if any, and a chevron. */
@Composable
private fun HubRow(title: String, icon: ImageVector, tint: Color, count: Int = 0, onClick: () -> Unit) {
    ListRow(
        title,
        onClick = onClick,
        leading = {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(tint),
                contentAlignment = Alignment.Center,
            ) { Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(22.dp)) }
        },
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (count > 0) {
                    Text(
                        count.toString(),
                        color = MaterialTheme.colorScheme.onError,
                        style = MaterialTheme.typography.labelMedium,
                        modifier = Modifier
                            .padding(end = 8.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.error)
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
                Icon(MenuIcons.Chevron, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
    )
}
