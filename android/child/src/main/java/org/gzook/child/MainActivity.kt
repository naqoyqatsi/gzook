package org.gzook.child

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.ComponentName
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.gzook.design.Card
import org.gzook.design.GzookTheme
import org.gzook.design.ListRow
import org.gzook.design.ModePanel
import org.gzook.design.Note
import org.gzook.design.Screen
import org.gzook.design.Section
import java.time.Instant

private enum class Page { HOME, ASK, FAMILY, MESSAGES, PREFERENCES, APPS, ABOUT, SCAN }

/** gzook's own screens: the phone's mode, gzook's messages, preferences, the gzook apps and About. */
class MainActivity : ComponentActivity() {
    /** The page that an intent asked for, such as the Ask page from the home screen. */
    private val requested = mutableStateOf<Page?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) requested.value = pageOf(intent)
        setContent {
            GzookTheme {
                var page by rememberSaveable { mutableStateOf(Page.HOME) }
                LaunchedEffect(requested.value) {
                    requested.value?.let { page = it }
                    requested.value = null
                }
                val home = { page = Page.HOME }
                when (page) {
                    Page.HOME -> HomePage { page = it }
                    Page.ASK -> AskPage(home)
                    Page.FAMILY -> FamilyPage(home)
                    Page.MESSAGES -> MessagesPage(home)
                    Page.PREFERENCES -> PreferencesPage(home)
                    Page.APPS -> AppsPage(home)
                    Page.ABOUT -> AboutPage(home)
                    Page.SCAN -> ScanPage(home)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        requested.value = pageOf(intent)
    }

    private fun pageOf(intent: Intent?): Page? = if (intent?.getStringExtra(PAGE) == ASK) Page.ASK else null

    companion object {
        /** An extra that opens a page: [ASK] opens the Ask page. */
        const val PAGE = "page"
        const val ASK = "ask"
    }
}

@Composable
private fun HomePage(open: (Page) -> Unit) {
    val context = LocalContext.current
    val app = context.app
    val plan by app.enforcer.plan.collectAsStateWithLifecycle()
    val messages by app.messages.messages.collectAsStateWithLifecycle()
    val joined = app.store.identity != null
    Screen(stringResource(R.string.app_name), onBack = null) {
        if (!joined) {
            ModePanel(stringResource(R.string.home_not_joined), stringResource(R.string.home_not_joined_body), locked = null)
            if (app.store.setupLink != null) {
                Note(stringResource(R.string.scan_joining))
            } else {
                Button(onClick = { open(Page.SCAN) }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                    Text(stringResource(R.string.scan))
                }
            }
        } else {
            val text = Notifications.planText(context, plan)
            ModePanel(text ?: stringResource(R.string.home_waiting), null, locked = plan?.mode?.let { it == Mode.LOCKED })
            val asks by app.asks.asks.collectAsStateWithLifecycle()
            val now = Instant.now().epochSecond
            val waiting = asks.count { it.status == AskStatus.OPEN && it.expiresAt > now }
            Card {
                ListRow(
                    stringResource(R.string.ask),
                    if (waiting > 0) pluralStringResource(R.plurals.ask_open_count, waiting, waiting) else stringResource(R.string.ask_body),
                    onClick = { open(Page.ASK) },
                )
            }
        }
        Section(stringResource(R.string.home_section))
        Card {
            ListRow(
                stringResource(R.string.messages),
                messages.firstOrNull()?.title ?: stringResource(R.string.messages_none),
                onClick = { open(Page.MESSAGES) },
            )
            if (joined) {
                val family by app.family.family.collectAsStateWithLifecycle()
                ListRow(
                    stringResource(R.string.family),
                    family?.let { pluralStringResource(R.plurals.family_count, it.members.size, it.name, it.members.size) }
                        ?: stringResource(R.string.family_waiting),
                    onClick = { open(Page.FAMILY) },
                )
            }
            ListRow(stringResource(R.string.preferences), stringResource(R.string.preferences_body), onClick = { open(Page.PREFERENCES) })
            ListRow(stringResource(R.string.apps), stringResource(R.string.apps_body), onClick = { open(Page.APPS) })
            ListRow(stringResource(R.string.about), stringResource(R.string.about_body, BuildConfig.VERSION_NAME), onClick = { open(Page.ABOUT) })
        }
    }
}

@Composable
private fun MessagesPage(onBack: () -> Unit) {
    val context = LocalContext.current
    val log = context.app.messages
    val messages by log.messages.collectAsStateWithLifecycle()
    Screen(stringResource(R.string.messages), onBack, stringResource(R.string.app_name)) {
        if (messages.isEmpty()) {
            Note(stringResource(R.string.messages_empty))
        }
        if (messages.isNotEmpty()) {
            Card {
                for (message in messages) {
                    val time = DateUtils.getRelativeDateTimeString(
                        context, message.time * 1000, DateUtils.MINUTE_IN_MILLIS, DateUtils.WEEK_IN_MILLIS, 0,
                    )
                    ListRow(message.title, "${message.text}\n$time")
                }
            }
        }
        if (messages.isNotEmpty()) {
            Note(stringResource(R.string.messages_kept))
            TextButton(onClick = log::clear) { Text(stringResource(R.string.messages_clear)) }
        }
    }
}

@Composable
private fun PreferencesPage(onBack: () -> Unit) {
    val context = LocalContext.current
    fun open(intent: Intent) = try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
    }
    val launcher = context.app.installer.installedVersion(Restrictions.LAUNCHER) != null
    Screen(stringResource(R.string.preferences), onBack, stringResource(R.string.app_name)) {
        Section(stringResource(R.string.preferences_notifications))
        Note(stringResource(R.string.preferences_notifications_body))
        Card {
            for ((id, name) in Notifications.channels) {
                ListRow(stringResource(name), onClick = {
                    open(
                        Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                            .putExtra(Settings.EXTRA_CHANNEL_ID, id),
                    )
                })
            }
        }
        Section(stringResource(R.string.preferences_phone))
        Card {
            if (launcher) {
                ListRow(stringResource(R.string.preferences_home_screen), stringResource(R.string.preferences_home_screen_body), onClick = {
                    open(Intent().setComponent(ComponentName(Restrictions.LAUNCHER, "${Restrictions.LAUNCHER}.SettingsActivity")))
                })
            }
            ListRow(stringResource(R.string.preferences_android), stringResource(R.string.preferences_android_body), onClick = {
                open(Intent(Settings.ACTION_SETTINGS))
            })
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
    Screen(stringResource(R.string.apps), onBack, stringResource(R.string.app_name)) {
        Note(stringResource(R.string.apps_intro))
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
            Note(stringResource(R.string.apps_optional_body))
            Card {
                for (app in optional) {
                    if (app.web) {
                        WebAppRow(app)
                        continue
                    }
                    val on = app.app in chosen
                    ListRow(app.name, if (on) appState(app, installer, progress) else app.description, trailing = {
                        TextButton(onClick = { installer.choose(app.app, !on) }) {
                            Text(stringResource(if (on) R.string.apps_remove else R.string.apps_add))
                        }
                    })
                }
            }
        }
        Note(
            when (val s = state) {
                Installer.CheckState.Checking -> stringResource(R.string.apps_checking)
                Installer.CheckState.NotSetUp -> stringResource(R.string.apps_not_set_up)
                is Installer.CheckState.Failed -> stringResource(R.string.apps_check_failed, s.reason)
                is Installer.CheckState.Idle -> s.lastChecked?.let {
                    stringResource(R.string.apps_checked, DateUtils.formatDateTime(context, it.toEpochMilli(), DateUtils.FORMAT_SHOW_TIME))
                } ?: stringResource(R.string.apps_never_checked)
            },
            Modifier.padding(top = 8.dp),
        )
        Button(
            onClick = { installer.check(manual = true) },
            enabled = state != Installer.CheckState.Checking,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        ) { Text(stringResource(R.string.apps_check)) }
    }
}

/** A web app (PWA), which gzook can't install: Open shows it in Chrome, where the child can install it. */
@Composable
private fun WebAppRow(app: CatalogApp) {
    val context = LocalContext.current
    ListRow(app.name, stringResource(R.string.apps_web, app.description), trailing = {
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
    Screen(stringResource(R.string.about), onBack, stringResource(R.string.app_name)) {
        Card {
            ListRow(stringResource(R.string.about_version), BuildConfig.VERSION_NAME)
            ListRow(stringResource(R.string.about_phone), "${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE}")
            ListRow(stringResource(R.string.about_server), identity?.server ?: stringResource(R.string.about_no_server))
            identity?.let { ListRow(stringResource(R.string.about_device), it.deviceId) }
        }
        Section(stringResource(R.string.about_privacy))
        Note(stringResource(R.string.about_privacy_body))
        Section(stringResource(R.string.about_code))
        Note(stringResource(R.string.about_license))
        Card {
            ListRow(stringResource(R.string.about_source), SOURCE, onClick = {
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
    Screen(stringResource(R.string.scan_title), onDone, stringResource(R.string.app_name)) {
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
