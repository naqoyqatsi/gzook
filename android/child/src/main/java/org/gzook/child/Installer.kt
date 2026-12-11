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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.io.IOException

/** The package of a gzook app, from its short name in releases. */
fun gzookPackage(app: String) = "org.gzook.$app"

/** Whether a package belongs to gzook, such as the launcher. */
fun isGzook(packageName: String) = packageName.startsWith("org.gzook.")

/**
 * Installs every gzook app that the server offers and keeps it up to date, except gzook itself.
 * Installs without asking only as Device Owner.
 */
class Installer(private val context: Context) {
    /** What happens to an app that isn't up to date. */
    sealed interface Progress {
        data object Installing : Progress
        data class Failed(val reason: String) : Progress
    }

    private val packages = context.packageManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private val _offered = MutableStateFlow<List<Release>>(emptyList())
    private val _progress = MutableStateFlow<Map<String, Progress>>(emptyMap())

    /** The apps the server offered at the last check. */
    val offered: StateFlow<List<Release>> = _offered.asStateFlow()

    /** By package name. An app that isn't here is installed or waits for the next check. */
    val progress: StateFlow<Map<String, Progress>> = _progress.asStateFlow()

    /** Checks the server's apps in the background, unless a check is running. */
    @Synchronized
    fun check(api: Api) {
        if (job?.isActive == true) return
        job = scope.launch {
            try {
                update(api)
            } catch (e: IOException) {
                Log.i(TAG, "Could not check the apps: ${e.message}")
            }
        }
    }

    /** An installed package, or null. */
    fun installedVersion(packageName: String): PackageInfo? =
        runCatching { packages.getPackageInfo(packageName, 0) }.getOrNull()

    private suspend fun update(api: Api) {
        val releases = api.releases()
        _offered.value = releases
        val owner = context.getSystemService(DevicePolicyManager::class.java).isDeviceOwnerApp(context.packageName)
        for (release in releases) {
            val name = gzookPackage(release.app)
            if (name == context.packageName) continue
            if ((installedVersion(name)?.longVersionCode ?: 0) >= release.versionCode) {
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
                install(file, name)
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

    private fun install(file: File, name: String) {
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
            session.commit(InstallReceiver.target(context, name, file).intentSender)
        }
    }

    /** Called by [InstallReceiver] when Android has installed an app or refused to. */
    fun finished(name: String, error: String?) {
        setProgress(name, error?.let { Progress.Failed(it) })
    }

    private fun setProgress(name: String, progress: Progress?) =
        _progress.update { if (progress == null) it - name else it + (name to progress) }

    private companion object {
        const val TAG = "gzook.installer"
    }
}

/** Receives the result of an installation. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val name = intent.getStringExtra(EXTRA_NAME) ?: return
        intent.getStringExtra(EXTRA_FILE)?.let { File(it).delete() }
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val app = context.app
        if (status == PackageInstaller.STATUS_SUCCESS) {
            Log.i(TAG, "Installed $name")
            app.installer.finished(name, null)
            app.messages.add(context.getString(R.string.message_installed_title), context.getString(R.string.message_installed, app.apps.label(name)))
        } else {
            val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "status $status"
            Log.w(TAG, "Android didn't install $name: $message")
            app.installer.finished(name, message)
        }
    }

    companion object {
        private const val TAG = "gzook.installer"
        private const val EXTRA_NAME = "name"
        private const val EXTRA_FILE = "file"

        /** Android adds the result to this intent, so it must be mutable. */
        fun target(context: Context, name: String, file: File): PendingIntent = PendingIntent.getBroadcast(
            context,
            name.hashCode(),
            Intent(context, InstallReceiver::class.java).putExtra(EXTRA_NAME, name).putExtra(EXTRA_FILE, file.path),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
    }
}
