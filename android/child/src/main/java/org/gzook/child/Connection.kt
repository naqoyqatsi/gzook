package org.gzook.child

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.channels.onFailure
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.IOException
import java.time.Instant
import java.time.ZoneId
import org.gzook.child.launcher.ChildState

/** Joins the family, keeps the WebSocket open, and exchanges rules and reports with the server. */
class Connection(
    private val context: Context,
    private val store: Store,
    private val apps: Apps,
    private val enforcer: Enforcer,
    private val installer: Installer,
    private val listening: Listening,
    private val asks: AskLog,
    private val tasks: TaskBook,
    private val family: FamilyBook,
) {
    private val syncs = Channel<Unit>(Channel.CONFLATED)

    /** The logged-in connection to the server, while there is one. */
    @Volatile
    private var current: Api? = null

    /** Thrown by [call] while the phone isn't connected to its family. */
    class NotConnected : IOException("Not connected")

    /** Makes a call for a screen, such as sending a request. A session that has ended is renewed once. */
    suspend fun <T> call(block: suspend (Api) -> T): T = withContext(Dispatchers.IO) {
        val api = current ?: throw NotConnected()
        try {
            block(api)
        } catch (e: ApiException) {
            if (e.code != UNAUTHENTICATED) throw e
            api.logIn(store.identity?.deviceId ?: throw NotConnected())
            block(api)
        }
    }

    /** Loads the rules and sends reports now, or connects now if the phone is waiting to try again. */
    fun sync() {
        syncs.trySend(Unit)
    }

    /** Runs until this phone leaves its family or can't join one. */
    suspend fun run() = withContext(Dispatchers.IO) {
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val networks = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = sync()
        }
        connectivity.registerDefaultNetworkCallback(networks)
        try {
            var wait = MIN_WAIT_MS
            while (true) {
                try {
                    stayConnected { wait = MIN_WAIT_MS }
                } catch (e: ApiException) {
                    listening.disconnected()
                    if (e.code == REMOVED || (store.identity == null && e.code in REJECTED)) {
                        leave(e.code == REMOVED)
                        return@withContext
                    }
                    Log.i(TAG, "Not connected: ${e.message}")
                } catch (e: IOException) {
                    listening.disconnected()
                    Log.i(TAG, "Not connected: ${e.message}")
                }
                withTimeoutOrNull(wait) { syncs.receive() }
                wait = (wait * 2).coerceAtMost(MAX_WAIT_MS)
            }
        } finally {
            connectivity.unregisterNetworkCallback(networks)
        }
    }

    /**
     * Lifts the rules and forgets the family, but stays Device Owner with the [Restrictions], so a parent
     * can connect the phone again by scanning a code in gzook. The identity goes last, so that this
     * starts again if it is interrupted.
     */
    private fun leave(removed: Boolean) {
        Log.i(TAG, if (removed) "Removed from the family" else "Could not join the family")
        enforcer.release()
        Alarms.cancelSync(context)
        store.reportedApps = null
        store.setupLink = null
        store.identity = null
        family.clear()
        asks.update(emptyList())
        tasks.clear()
        DeviceKey.delete()
        ChildState.changed()
        Notifications.showLeft(context, removed)
    }

    /** Throws when the connection ends. */
    private suspend fun stayConnected(onReady: () -> Unit) {
        join()
        val identity = store.identity ?: throw IOException("Not in a family")
        val api = Api(identity.server)
        api.logIn(identity.deviceId)
        val messages = Channel<String>(Channel.UNLIMITED)
        val socket = api.openSocket(Listener(messages))
        current = api
        try {
            while (true) {
                val text = select<String?> {
                    messages.onReceive { it }
                    syncs.onReceive { null }
                }
                when (val event = text?.let { json.decodeFromString<Event>(it).event } ?: "sync") {
                    "ready", "sync" -> {
                        if (event == "ready") listening.reconnected(api)
                        loadRules(api, identity)
                        part("load the family") { family.load(api) }
                        part("load the requests") { asks.load(api) }
                        part("load the tasks") { tasks.load(api) }
                        part("report") { report(api) }
                        installer.check(manual = false)
                        onReady()
                    }
                    "rules.changed" -> loadRules(api, identity)
                    "request.changed" -> part("load the requests") { asks.load(api) }
                    "tasks.changed" -> part("load the tasks") { tasks.load(api) }
                    "family.changed" -> part("load the family") { family.load(api) }
                    "listen.requested" -> listening.requested(json.decodeFromString(text!!), api)
                    "listen.signal" -> listening.signal(json.decodeFromString(text!!))
                    "listen.ended" -> listening.ended(json.decodeFromString(text!!))
                }
            }
        } finally {
            current = null
            socket.cancel()
        }
    }

    /**
     * Runs one part of a sync. If the server refuses it, such as a server older than this app that
     * doesn't know the call, the rest goes on and the connection stays open. A failed login or a
     * removed phone still ends the connection, and so does a network error.
     */
    private suspend fun part(what: String, block: suspend () -> Unit) {
        try {
            block()
        } catch (e: ApiException) {
            if (e.code == UNAUTHENTICATED || e.code == REMOVED) throw e
            Log.w(TAG, "Could not $what: ${e.message}")
        }
    }

    /** Uses the setup code, if there is one. A phone that is already in a family ignores a rejected code. */
    private suspend fun join() {
        val link = store.setupLink ?: return
        val code = SetupCode.parse(link)
        if (code != null) {
            val params = JoinParams(code.token, "${Build.MANUFACTURER} ${Build.MODEL}".take(100), DeviceKey.publicKey())
            try {
                val joined = Api(code.server).join(params)
                store.rules = null
                store.reportedApps = null
                store.identity = Identity(code.server, joined.deviceId)
                Log.i(TAG, "Joined as ${joined.deviceId}")
            } catch (e: ApiException) {
                if (e.code !in REJECTED || store.identity == null) throw e
                Log.w(TAG, "The setup code doesn't work: ${e.message}")
            }
        }
        store.setupLink = null
    }

    private suspend fun loadRules(api: Api, identity: Identity) {
        val rules = api.rules(identity.deviceId)
        val old = store.rules
        if (rules == old) return
        store.rules = rules
        enforcer.apply()
        if (old != null) Notifications.showChanges(context, ruleChanges(old, rules, Instant.now()), apps)
    }

    private suspend fun report(api: Api) {
        api.reportStatus(status())
        val list = apps.list()
        if (list != store.reportedApps) {
            api.reportApps(list)
            store.reportedApps = list
        }
    }

    private fun status(): Status {
        val battery = context.getSystemService(BatteryManager::class.java)
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val network = connectivity.getNetworkCapabilities(connectivity.activeNetwork)
        return Status(
            battery = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY).takeIf { it in 0..100 },
            charging = battery.isCharging,
            network = when {
                network == null -> "none"
                network.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
                network.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "cellular"
                else -> null
            },
            appVersion = BuildConfig.VERSION_NAME,
            timeZone = ZoneId.systemDefault().id,
        )
    }

    /** Passes on messages, and keeps the phone awake long enough to act on them. */
    private inner class Listener(private val messages: Channel<String>) : WebSocketListener() {
        private val wakeLock = context.getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gzook:message")
            .apply { setReferenceCounted(false) }

        override fun onMessage(webSocket: WebSocket, text: String) {
            wakeLock.acquire(WAKE_MS)
            messages.trySend(text).onFailure { Log.w(TAG, "Dropped a message") }
        }

        override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
            messages.close(IOException(if (code == Api.CLOSE_LOGGED_OUT) "Logged out" else "Closed with code $code"))
        }

        override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
            messages.close(IOException("WebSocket failed: $t", t))
        }
    }

    private companion object {
        const val TAG = "gzook.connection"
        const val MIN_WAIT_MS = 1_000L
        const val MAX_WAIT_MS = 5 * 60_000L
        const val WAKE_MS = 10_000L
        const val REMOVED = "device_removed"
        private const val UNAUTHENTICATED = "unauthenticated"
        val REJECTED = setOf("invalid_token", "key_in_use", "invalid_params")
    }
}
