package org.gzook.child

import android.app.PendingIntent
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.IOException
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** The package of a gzook app, from its short name in releases. */
fun gzookPackage(app: String) = "org.gzook.$app"

/** Whether a package belongs to gzook. */
fun isGzook(packageName: String) = packageName.startsWith("org.gzook.")

/** How often gzook checks for updates by itself. A check by hand always runs. */
val CHECK_INTERVAL: Duration = Duration.ofHours(1)

/** Whether an automatic check is due: there was none yet, the last one is [CHECK_INTERVAL] old, or the clock went back. */
fun isCheckDue(lastCheck: Long?, now: Instant): Boolean =
    lastCheck == null || now.epochSecond < lastCheck || now.epochSecond - lastCheck >= CHECK_INTERVAL.seconds

/** [releases] in the order to install them: gzook ([self]) last, because installing it restarts gzook. */
fun installOrder(releases: List<Release>, self: String): List<Release> = releases.sortedBy { gzookPackage(it.app) == self }

/**
 * Installs the gzook apps this phone should have and keeps them up to date, gzook itself included:
 * every mandatory Android app for a child, and the optional ones the child added. Removes an optional
 * app the child took off again. Installs without asking only as Device Owner.
 */
class Installer(private val context: Context, private val store: Store) {
    /** What happens to an app that isn't up to date. */
    sealed interface Progress {
        data object Installing : Progress
        data object Removing : Progress
        data class Failed(val reason: String) : Progress
    }

    /** The last check for updates. [lastChecked] is when the last one succeeded. */
    sealed interface CheckState {
        data class Idle(val lastChecked: Instant?) : CheckState
        data object Checking : CheckState
        data class Failed(val reason: String, val lastChecked: Instant?) : CheckState

        /** The phone has no server to ask yet. */
        data object NotSetUp : CheckState
    }

    private val packages = context.packageManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val _offered = MutableStateFlow(store.catalog.orEmpty().filter { it.forChild })
    private val _chosen = MutableStateFlow(store.chosenApps)
    private val _progress = MutableStateFlow<Map<String, Progress>>(emptyMap())
    private val _state = MutableStateFlow<CheckState>(CheckState.Idle(lastChecked()))
    private val results = ConcurrentHashMap<String, CompletableDeferred<Unit>>()

    val state: StateFlow<CheckState> = _state.asStateFlow()

    /** The apps for a child that the server offered at the last check. */
    val offered: StateFlow<List<CatalogApp>> = _offered.asStateFlow()

    /** The optional apps the child added. */
    val chosen: StateFlow<Set<String>> = _chosen.asStateFlow()

    /** By package name. An app that isn't here is installed or waits for the next check. */
    val progress: StateFlow<Map<String, Progress>> = _progress.asStateFlow()

    /**
     * Checks for updates in the background and installs them, unless a check is running. An automatic
     * check ([manual] false) waits until the last one is [CHECK_INTERVAL] old.
     */
    @Synchronized
    fun check(manual: Boolean) {
        if (job?.isActive == true) return
        val server = store.identity?.server ?: store.setupLink?.let { SetupCode.parse(it)?.server }
        if (server == null) {
            if (manual) _state.value = CheckState.NotSetUp
            return
        }
        if (!manual && !isCheckDue(store.lastUpdateCheck, Instant.now())) return
        job = scope.launch {
            _state.value = CheckState.Checking
            try {
                update(Api(server))
                store.lastUpdateCheck = Instant.now().epochSecond
                _state.value = CheckState.Idle(lastChecked())
            } catch (e: IOException) {
                Log.i(TAG, "Could not check the apps: ${e.message}")
                _state.value = CheckState.Failed(e.message ?: e.toString(), lastChecked())
            }
        }
    }

    /**
     * Adds an optional Android app to the phone or takes it off. A check installs or removes it when
     * the running one is over.
     */
    fun choose(app: String, on: Boolean) {
        val chosen = if (on) store.chosenApps + app else store.chosenApps - app
        store.chosenApps = chosen
        _chosen.value = chosen
        scope.launch {
            job?.join()
            check(manual = true)
        }
    }

    private fun lastChecked(): Instant? = store.lastUpdateCheck?.let(Instant::ofEpochSecond)

    /** An installed package, or null. */
    fun installedVersion(packageName: String): PackageInfo? =
        runCatching { packages.getPackageInfo(packageName, 0) }.getOrNull()

    /** Whether [Restrictions.OLD_LAUNCHER] is being uninstalled. */
    private var removingOldLauncher = false

    /**
     * Uninstalls the launcher from before it became part of gzook, which [Restrictions.apply] no
     * longer protects. Only as Device Owner, where Android doesn't ask the child.
     */
    @Synchronized
    fun removeOldLauncher() {
        val name = Restrictions.OLD_LAUNCHER
        if (removingOldLauncher || installedVersion(name) == null) return
        val policy = context.getSystemService(DevicePolicyManager::class.java)
        if (!policy.isDeviceOwnerApp(context.packageName)) return
        val admin = AdminReceiver.component(context)
        policy.clearPackagePersistentPreferredActivities(admin, name)
        policy.setUninstallBlocked(admin, name, false)
        removingOldLauncher = true
        packages.packageInstaller.uninstall(name, InstallReceiver.target(context, name, null, "", updating = false, removing = true).intentSender)
    }

    private suspend fun update(api: Api) {
        removeOldLauncher()
        val catalog = api.apps()
        store.catalog = catalog
        _offered.value = catalog.filter { it.forChild }
        val chosen = store.chosenApps
        val policy = context.getSystemService(DevicePolicyManager::class.java)
        val owner = policy.isDeviceOwnerApp(context.packageName)
        for (app in catalog.filter { it.forChild && it.optional && it.release != null && it.app !in chosen }) {
            val name = gzookPackage(app.app)
            if (installedVersion(name) == null) {
                setProgress(name, null)
                continue
            }
            if (!owner) {
                setProgress(name, Progress.Failed("gzook isn't Device Owner"))
                continue
            }
            setProgress(name, Progress.Removing)
            // Restrictions.apply keeps every gzook app from being uninstalled.
            policy.setUninstallBlocked(AdminReceiver.component(context), name, false)
            val result = CompletableDeferred<Unit>().also { results[name] = it }
            packages.packageInstaller.uninstall(name, InstallReceiver.target(context, name, null, "", updating = false, removing = true).intentSender)
            if (withTimeoutOrNull(INSTALL_TIMEOUT.toMillis()) { result.await() } == null) Log.w(TAG, "No result for removing $name yet")
        }
        val releases = appsForPhone(catalog, chosen).mapNotNull { it.release }
        for (release in installOrder(releases, context.packageName)) {
            val name = gzookPackage(release.app)
            val installed = installedVersion(name)
            if ((installed?.longVersionCode ?: 0) >= release.versionCode) {
                setProgress(name, null)
                continue
            }
            if (!owner) {
                setProgress(name, Progress.Failed("gzook isn't Device Owner"))
                continue
            }
            setProgress(name, Progress.Installing)
            val file = File(context.cacheDir, "apps/${release.app}.apk")
            try {
                if (api.download(release.url, file) != release.sha256) throw IOException("The download is damaged")
                checkArchive(file, name)
                // One install at a time: installing gzook itself restarts it, which would lose the
                // result of an install still running.
                val result = CompletableDeferred<Unit>().also { results[name] = it }
                install(file, name, release.versionName, updating = installed != null)
                if (withTimeoutOrNull(INSTALL_TIMEOUT.toMillis()) { result.await() } == null) Log.w(TAG, "No result for $name yet")
            } catch (e: IOException) {
                Log.w(TAG, "Could not install $name", e)
                setProgress(name, Progress.Failed(e.message ?: e.toString()))
                file.delete()
            }
        }
    }

    /** Throws unless [file] is [name], signed with gzook's own key. */
    private fun checkArchive(file: File, name: String) {
        val archive = packages.getPackageArchiveInfo(file.path, PackageManager.GET_SIGNING_CERTIFICATES)
            ?: throw IOException("The download isn't an app")
        if (archive.packageName != name) throw IOException("The download is ${archive.packageName}, not $name")
        val ours = packages.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        if (archive.signingInfo?.apkContentsSigners?.toSet() != ours.signingInfo?.apkContentsSigners?.toSet()) {
            throw IOException("$name is signed with another key than gzook")
        }
    }

    private fun install(file: File, name: String, version: String, updating: Boolean) {
        val installer = packages.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(name)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { session ->
            session.openWrite("base.apk", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            session.commit(InstallReceiver.target(context, name, file, version, updating, removing = false).intentSender)
        }
    }

    /** Called by [InstallReceiver] when Android has installed or removed an app, or refused to. */
    fun finished(name: String, error: String?) {
        if (name == Restrictions.OLD_LAUNCHER) synchronized(this) { removingOldLauncher = false }
        setProgress(name, error?.let { Progress.Failed(it) })
        results.remove(name)?.complete(Unit)
    }

    private fun setProgress(name: String, progress: Progress?) =
        _progress.update { if (progress == null) it - name else it + (name to progress) }

    private companion object {
        const val TAG = "gzook.installer"
        val INSTALL_TIMEOUT: Duration = Duration.ofMinutes(2)
    }
}

/** Receives the result of an installation or a removal. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val name = intent.getStringExtra(EXTRA_NAME) ?: return
        intent.getStringExtra(EXTRA_FILE)?.let { File(it).delete() }
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val app = context.app
        val removing = intent.getBooleanExtra(EXTRA_REMOVING, false)
        if (status == PackageInstaller.STATUS_SUCCESS) {
            Log.i(TAG, if (removing) "Removed $name" else "Installed $name")
            app.installer.finished(name, null)
            // gzook tells about its own update when it starts again, see App.noteVersion.
            if (name != context.packageName && !removing) {
                Notifications.showUpdated(
                    context, app.apps.label(name), intent.getStringExtra(EXTRA_VERSION).orEmpty(), intent.getBooleanExtra(EXTRA_UPDATING, true),
                )
            }
        } else {
            val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "status $status"
            Log.w(TAG, "Android didn't ${if (removing) "remove" else "install"} $name: $message")
            app.installer.finished(name, message)
        }
    }

    companion object {
        private const val TAG = "gzook.installer"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_FILE = "file"
        private const val EXTRA_VERSION = "version"
        private const val EXTRA_UPDATING = "updating"
        private const val EXTRA_REMOVING = "removing"

        /** Android adds the result to this intent, so it must be mutable. */
        fun target(context: Context, name: String, file: File?, version: String, updating: Boolean, removing: Boolean): PendingIntent = PendingIntent.getBroadcast(
            context,
            name.hashCode(),
            Intent(context, InstallReceiver::class.java)
                .putExtra(EXTRA_NAME, name)
                .putExtra(EXTRA_FILE, file?.path)
                .putExtra(EXTRA_VERSION, version)
                .putExtra(EXTRA_UPDATING, updating)
                .putExtra(EXTRA_REMOVING, removing),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
    }
}
