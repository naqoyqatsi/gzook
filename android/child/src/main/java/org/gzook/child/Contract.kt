// The messages of contract/api.json that the child app uses.
package org.gzook.child

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

val json = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

@Serializable
enum class Mode {
    @SerialName("locked") LOCKED,
    @SerialName("unlocked") UNLOCKED,
}

@Serializable
enum class AppMode {
    @SerialName("allowed") ALLOWED,
    @SerialName("blocked") BLOCKED,
}

/** A job on the phone for which a parent chooses the app. */
@Serializable
enum class DefaultRole {
    @SerialName("phone") PHONE,
    @SerialName("messages") MESSAGES,
    @SerialName("camera") CAMERA,
    @SerialName("clock") CLOCK,
    @SerialName("contacts") CONTACTS,
}

/** A stretch of the week in which the phone is locked. Times are local, such as 21:00. */
@Serializable
data class Window(val weekdays: List<Int>, val from: String, val to: String)

/** Bonus time (unlocked) or break time (locked) until a Unix time. */
@Serializable
data class Override(val mode: Mode, val until: Long)

/** An app that isn't in [appModes] follows the schedule. */
@Serializable
data class Rules(
    @SerialName("device_id") val deviceId: String,
    @SerialName("rules_version") val version: Long,
    val schedule: List<Window>,
    @SerialName("app_modes") val appModes: Map<String, AppMode>,
    val override: Override?,
    /** The child may turn on Android's developer options and USB debugging. */
    val developer: Boolean = false,
    /** The app the parents chose for each job. A job that is missing keeps the phone's own default. */
    @SerialName("default_apps") val defaultApps: Map<DefaultRole, String> = emptyMap(),
)

@Serializable
data class RulesParams(@SerialName("device_id") val deviceId: String)

@Serializable
data class JoinParams(
    val token: String,
    @SerialName("device_name") val deviceName: String,
    @SerialName("public_key") val publicKey: String,
)

@Serializable
data class Joined(
    @SerialName("family_id") val familyId: String,
    @SerialName("member_id") val memberId: String,
    @SerialName("device_id") val deviceId: String,
)

@Serializable
data class ChallengeParams(@SerialName("device_id") val deviceId: String)

@Serializable
data class Challenge(val challenge: String)

@Serializable
data class LoginParams(
    @SerialName("device_id") val deviceId: String,
    val challenge: String,
    val signature: String,
)

@Serializable
data class Session(val token: String, @SerialName("expires_at") val expiresAt: Long)

@Serializable
data class StatusParams(val status: Status)

@Serializable
data class Status(
    val battery: Int?,
    val charging: Boolean?,
    val network: String?,
    @SerialName("app_version") val appVersion: String?,
    @SerialName("time_zone") val timeZone: String?,
)

@Serializable
data class AppsParams(val apps: List<InstalledApp>)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class InstalledApp(
    @SerialName("package") val packageName: String,
    val label: String,
    val version: String,
    val system: Boolean,
    /** The jobs the app can do. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) val roles: List<DefaultRole> = emptyList(),
    /** The jobs for which the app is the phone's default. */
    @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("default_for") val defaultFor: List<DefaultRole> = emptyList(),
)

@Serializable
data class AppListParams(val channel: String)

@Serializable
data class AppList(val apps: List<CatalogApp>)

/**
 * An app gzook offers. [audience] is `child`, `parent` or `both`; [install] is `mandatory` or
 * `optional` for an app a child uses. [kind] is `android`, with the release fields, or `web`, with the
 * app's address in [url].
 */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class CatalogApp(
    val app: String,
    val name: String,
    val description: String,
    @SerialName("for") val audience: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val install: String? = null,
    val kind: String,
    val url: String,
    @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("version_code") val versionCode: Long? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("version_name") val versionName: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val sha256: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val size: Long? = null,
) {
    val forChild: Boolean get() = audience != "parent"
    val optional: Boolean get() = install == "optional"
    val web: Boolean get() = kind == "web"

    /** The latest version of an Android app, null for a web app. */
    val release: Release?
        get() = if (kind != "android" || versionCode == null || versionName == null || sha256 == null || size == null) null
        else Release(app, versionCode, versionName, sha256, size, url)
}

/** The apps a child uses on this phone: the mandatory ones and the optional ones in [chosen]. */
fun appsForPhone(apps: List<CatalogApp>, chosen: Set<String>): List<CatalogApp> =
    apps.filter { it.forChild && (!it.optional || it.app in chosen) }

/** The latest version of a gzook app. [app] is its short name, such as `launcher`. */
@Serializable
data class Release(
    val app: String,
    @SerialName("version_code") val versionCode: Long,
    @SerialName("version_name") val versionName: String,
    val sha256: String,
    val size: Long,
    val url: String,
)

/** A STUN or TURN server, as `RTCPeerConnection` takes it. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class IceServer(
    val urls: List<String>,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val username: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val credential: String? = null,
)

@Serializable
data class ListenRequested(
    val event: String,
    @SerialName("listen_id") val listenId: String,
    @SerialName("by_member_id") val byMemberId: String,
    @SerialName("by_name") val byName: String,
    @SerialName("ice_servers") val iceServers: List<IceServer>,
)

/** WebRTC connection data: a session description or an ICE candidate, as the browser writes them. */
@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class SignalData(
    @EncodeDefault(EncodeDefault.Mode.NEVER) val description: Description? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val candidate: Candidate? = null,
) {
    @Serializable
    data class Description(val type: String, val sdp: String)

    @Serializable
    data class Candidate(
        val candidate: String,
        val sdpMid: String? = null,
        val sdpMLineIndex: Int? = null,
        @EncodeDefault(EncodeDefault.Mode.NEVER) val usernameFragment: String? = null,
    )
}

@Serializable
data class ListenSignal(val event: String, @SerialName("listen_id") val listenId: String, val data: SignalData)

@Serializable
data class ListenEnded(
    val event: String,
    @SerialName("listen_id") val listenId: String,
    @SerialName("device_id") val deviceId: String,
    val reason: String,
)

@Serializable
data class ListenParams(@SerialName("listen_id") val listenId: String)

@Serializable
data class ListenSignalParams(@SerialName("listen_id") val listenId: String, val data: SignalData)

@Serializable
data class ListenStopParams(@SerialName("listen_id") val listenId: String, val reason: String)

/** The family as a child device sees it: names and devices, without their status. */
@Serializable
data class Family(
    @SerialName("family_id") val id: String,
    val name: String,
    val members: List<Member>,
    val devices: List<Device>,
) {
    /** [role] is `admin`, `parent` or `child`. */
    @Serializable
    data class Member(@SerialName("member_id") val id: String, val name: String, val role: String)

    @Serializable
    data class Device(@SerialName("device_id") val id: String, @SerialName("member_id") val memberId: String, val name: String)
}

@Serializable
enum class AskKind {
    @SerialName("time") TIME,
    @SerialName("app") APP,
    @SerialName("other") OTHER,
}

@Serializable
enum class AskStatus {
    @SerialName("open") OPEN,
    @SerialName("approved") APPROVED,
    @SerialName("declined") DECLINED,
    @SerialName("cancelled") CANCELLED,
    @SerialName("expired") EXPIRED,
}

/** Something the child asked the parents for: a request in the API. [label] is the app's name. */
@Serializable
data class Ask(
    @SerialName("request_id") val id: String,
    @SerialName("member_id") val memberId: String,
    @SerialName("device_id") val deviceId: String,
    val kind: AskKind,
    val minutes: Int?,
    @SerialName("package") val packageName: String?,
    val label: String?,
    val text: String?,
    val note: String?,
    val status: AskStatus,
    val reply: String?,
    @SerialName("app_mode") val appMode: String?,
    val until: Long?,
    @SerialName("answered_by") val answeredBy: String?,
    @SerialName("answered_by_name") val answeredByName: String?,
    @SerialName("created_at") val createdAt: Long,
    @SerialName("expires_at") val expiresAt: Long,
    @SerialName("answered_at") val answeredAt: Long?,
)

@OptIn(ExperimentalSerializationApi::class)
@Serializable
data class AskParams(
    @SerialName("request_id") val id: String,
    val kind: AskKind,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val minutes: Int? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) @SerialName("package") val packageName: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val text: String? = null,
    @EncodeDefault(EncodeDefault.Mode.NEVER) val note: String? = null,
)

@Serializable
data class AskIdParams(@SerialName("request_id") val id: String)

@Serializable
data class AskList(val requests: List<Ask>)

@Serializable
class Empty

@Serializable
data class Event(val event: String)

@Serializable
data class ErrorBody(val error: Error) {
    @Serializable
    data class Error(val code: String, val message: String)
}

/** Something the child should do, on one [day] or on the same [weekdays] every week, from [start] for [minutes]. */
@Serializable
data class Task(
    @SerialName("task_id") val id: String,
    @SerialName("member_id") val memberId: String,
    val title: String,
    val weekdays: List<Int>?,
    val day: String?,
    val start: String?,
    val minutes: Int?,
    @SerialName("created_by") val createdBy: String,
    @SerialName("created_at") val createdAt: Long,
)

/** A day, the phone's local date, on which the child did a task. */
@Serializable
data class TaskDay(
    @SerialName("task_id") val taskId: String,
    val day: String,
    @SerialName("done_at") val doneAt: Long,
)

@Serializable
data class TaskListParams(@SerialName("from_day") val fromDay: String, @SerialName("to_day") val toDay: String)

@Serializable
data class TaskList(val tasks: List<Task>, val days: List<TaskDay>)

@Serializable
data class TaskDoneParams(@SerialName("task_id") val taskId: String, val day: String, val done: Boolean)
