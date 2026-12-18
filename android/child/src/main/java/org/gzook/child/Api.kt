package org.gzook.child

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.File
import java.io.IOException
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** A call that the server rejected. */
class ApiException(val code: String, message: String) : IOException("$code: $message")

/** Talks to one server. Calls other than joining need [logIn] first. */
class Api(val server: String) {
    private var token: String? = null

    suspend fun join(params: JoinParams): Joined = call("enrollment.use", params)

    suspend fun logIn(deviceId: String) {
        token = null
        val challenge = call<_, Challenge>("auth.challenge", ChallengeParams(deviceId)).challenge
        val signature = DeviceKey.sign(loginText(server, deviceId, challenge))
        token = call<_, Session>("auth.login", LoginParams(deviceId, challenge, signature)).token
    }

    suspend fun rules(deviceId: String): Rules = call("rules.get", RulesParams(deviceId))

    suspend fun reportStatus(status: Status) {
        call<_, Empty>("report.status", StatusParams(status))
    }

    suspend fun reportApps(apps: List<InstalledApp>) {
        call<_, Empty>("report.apps", AppsParams(apps))
    }

    suspend fun listenSignal(listenId: String, data: SignalData) {
        call<_, Empty>("listen.signal", ListenSignalParams(listenId, data))
    }

    /** Fails with `not_found` if the session is over. */
    suspend fun listenCheck(listenId: String) {
        call<_, Empty>("listen.check", ListenParams(listenId))
    }

    suspend fun listenStop(listenId: String, reason: String) {
        call<_, Empty>("listen.stop", ListenStopParams(listenId, reason))
    }

    suspend fun family(): Family = call("family.get", Empty())

    suspend fun ask(params: AskParams): Ask = call("request.create", params)

    suspend fun cancelAsk(id: String) {
        call<_, Empty>("request.cancel", AskIdParams(id))
    }

    /** The requests of this child from the last 7 days, oldest first. */
    suspend fun asks(): List<Ask> = call<_, AskList>("request.list", Empty()).requests

    /** The child's tasks, and the days from [from] to [to] on which they were done. */
    suspend fun tasks(from: String, to: String): TaskList = call("task.list", TaskListParams(from, to))

    suspend fun taskDone(params: TaskDoneParams) {
        call<_, Empty>("task.done", params)
    }

    /** Every app gzook offers, for the child and for parents. Needs no login. */
    suspend fun apps(): List<CatalogApp> = call<_, AppList>("app.list", AppListParams("stable")).apps

    /** Saves what [url] holds in [file] and returns its SHA-256 in hex. */
    suspend fun download(url: String, file: File): String = withContext(Dispatchers.IO) {
        val digest = MessageDigest.getInstance("SHA-256")
        downloads.newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("$url: status ${response.code}")
            file.parentFile?.mkdirs()
            DigestInputStream(response.body!!.byteStream(), digest).use { input ->
                file.outputStream().use { input.copyTo(it) }
            }
        }
        digest.digest().joinToString("") { "%02x".format(it) }
    }

    /** Opens the WebSocket. The server answers the token with the event `ready`. */
    fun openSocket(listener: WebSocketListener): WebSocket {
        val socket = client.newWebSocket(Request.Builder().url("$server/ws").build(), listener)
        socket.send("""{"token":"${checkNotNull(token) { "Log in first" }}"}""")
        return socket
    }

    private suspend inline fun <reified P, reified R> call(method: String, params: P): R {
        val request = Request.Builder().url("$server/rpc/$method").post(json.encodeToString(params).toRequestBody())
        token?.let { request.header("Authorization", "Bearer $it") }
        val (status, body) = send(client.newCall(request.build()))
        return try {
            if (status == 200) json.decodeFromString<R>(body)
            else throw json.decodeFromString<ErrorBody>(body).error.let { ApiException(it.code, it.message) }
        } catch (e: IllegalArgumentException) {
            throw IOException("$method: unexpected answer with status $status", e)
        }
    }

    private suspend fun send(call: Call): Pair<Int, String> = suspendCancellableCoroutine { cont ->
        cont.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = cont.resumeWithException(e)

            override fun onResponse(call: Call, response: Response) {
                try {
                    cont.resume(response.use { it.code to it.body!!.string() })
                } catch (e: IOException) {
                    cont.resumeWithException(e)
                }
            }
        })
    }

    companion object {
        /** The server closes the WebSocket with this code when the device is no longer logged in. */
        const val CLOSE_LOGGED_OUT = 4401

        private val client = OkHttpClient.Builder()
            .callTimeout(30, TimeUnit.SECONDS)
            .pingInterval(5, TimeUnit.MINUTES)
            .build()

        /** A phone with a slow connection needs more time for an APK than for a call. */
        private val downloads = client.newBuilder()
            .callTimeout(30, TimeUnit.MINUTES)
            .build()
    }
}
