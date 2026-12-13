package org.gzook.ohanyan.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import retrofit2.HttpException
import org.gzook.ohanyan.data.model.AbsenceReport
import org.gzook.ohanyan.data.model.Child
import org.gzook.ohanyan.data.model.JournalMonth
import org.gzook.ohanyan.data.model.JournalSubject
import org.gzook.ohanyan.data.model.LoginRequest
import org.gzook.ohanyan.data.model.NotificationDto
import org.gzook.ohanyan.data.model.ScheduleGrid
import org.gzook.ohanyan.data.model.Semester
import org.gzook.ohanyan.data.model.TaskDto
import org.gzook.ohanyan.data.model.findToken
import org.gzook.ohanyan.data.model.toAbsenceReport
import org.gzook.ohanyan.data.model.toJournal
import org.gzook.ohanyan.data.model.toJournalMonths
import org.gzook.ohanyan.data.model.toSemesters
import org.gzook.ohanyan.data.model.toScheduleGrid
import org.gzook.ohanyan.data.net.ApiService
import org.gzook.ohanyan.data.net.RetrofitProvider
import java.time.YearMonth
import java.util.UUID

class DuplicateChildException : Exception()
class MissingTokenException : Exception()
class ChildNotFoundException : Exception()

class Repository(
    private val api: ApiService,
    private val store: ChildStore,
    private val cache: ResponseCache,
) {
    val children: StateFlow<List<Child>> = store.children

    fun child(id: String): Flow<Child?> = store.children.map { list -> list.find { it.id == id } }

    /** Signs in with the given credentials first, so only working accounts are saved. */
    suspend fun addChild(fullName: String, userName: String, password: String) {
        val user = userName.trim()
        if (store.children.value.any { it.userName.equals(user, ignoreCase = true) }) {
            throw DuplicateChildException()
        }
        val token = login(user, password)
        store.update { it + Child(UUID.randomUUID().toString(), fullName.trim(), user, password, token) }
    }

    suspend fun removeChild(id: String) {
        store.update { list -> list.filterNot { it.id == id } }
        cache.clear(id)
    }

    suspend fun schedule(childId: String): ScheduleGrid {
        val rows = authed(childId) { api.schedule(it) }.arrayUnder("schedule")
        cache.write(childId, SCHEDULE, rows)
        return rows.toScheduleGrid()
    }

    /** The last schedule fetched for [childId], if any. */
    suspend fun cachedSchedule(childId: String): Cached<ScheduleGrid>? =
        cache.read(childId, SCHEDULE)?.let { Cached(it.data.arrayUnder("schedule").toScheduleGrid(), it.savedAt) }

    /** Homework for [month]. The API takes only the month number, so the year is that of the current school year. */
    suspend fun tasks(childId: String, month: YearMonth): List<TaskDto> {
        val items = authed(childId) { api.tasks(it, month.monthValue.toString()) }.arrayUnder("tasks")
        cache.write(childId, tasksKey(month), items)
        return items.toTasks()
    }

    /** The last homework fetched for [month], if any. */
    suspend fun cachedTasks(childId: String, month: YearMonth): Cached<List<TaskDto>>? =
        cache.read(childId, tasksKey(month))?.let { Cached(it.data.arrayUnder("tasks").toTasks(), it.savedAt) }

    suspend fun notifications(childId: String): List<NotificationDto> {
        val items = authed(childId) { api.notifications(it) }.arrayUnder("notifications")
        cache.write(childId, NOTIFICATIONS, items)
        return items.toNotifications()
    }

    /** The last notifications fetched for [childId], if any. */
    suspend fun cachedNotifications(childId: String): Cached<List<NotificationDto>>? =
        cache.read(childId, NOTIFICATIONS)?.let { Cached(it.data.arrayUnder("notifications").toNotifications(), it.savedAt) }

    suspend fun semesters(childId: String): List<Semester> {
        val items = authed(childId) { api.semesters(it) }.arrayUnder("semesters")
        cache.write(childId, SEMESTERS, items)
        return items.toSemesters()
    }

    suspend fun cachedSemesters(childId: String): Cached<List<Semester>>? =
        cache.read(childId, SEMESTERS)?.let { Cached(it.data.arrayUnder("semesters").toSemesters(), it.savedAt) }

    suspend fun absences(childId: String, semesterId: String): AbsenceReport {
        val table = authed(childId) { api.absences(it, semesterId) }
        cache.write(childId, absencesKey(semesterId), table)
        return table.toAbsenceReport()
    }

    suspend fun cachedAbsences(childId: String, semesterId: String): Cached<AbsenceReport>? =
        cache.read(childId, absencesKey(semesterId))?.let { Cached(it.data.toAbsenceReport(), it.savedAt) }

    suspend fun journalMonths(childId: String): List<JournalMonth> {
        val items = authed(childId) { api.months(it) }.arrayUnder("months")
        cache.write(childId, MONTHS, items)
        return items.toJournalMonths()
    }

    suspend fun cachedJournalMonths(childId: String): Cached<List<JournalMonth>>? =
        cache.read(childId, MONTHS)?.let { Cached(it.data.arrayUnder("months").toJournalMonths(), it.savedAt) }

    suspend fun journal(childId: String, monthId: String): List<JournalSubject> {
        val rows = authed(childId) { api.journal(it, monthId) }
        cache.write(childId, journalKey(monthId), rows)
        return rows.toJournal()
    }

    suspend fun cachedJournal(childId: String, monthId: String): Cached<List<JournalSubject>>? =
        cache.read(childId, journalKey(monthId))?.let { Cached(it.data.toJournal(), it.savedAt) }

    private fun JsonArray.toNotifications(): List<NotificationDto> =
        RetrofitProvider.json.decodeFromJsonElement(ListSerializer(NotificationDto.serializer()), this)

    private fun JsonArray.toTasks(): List<TaskDto> =
        RetrofitProvider.json.decodeFromJsonElement(ListSerializer(TaskDto.serializer()), this)

    private suspend fun login(userName: String, password: String): String =
        api.login(LoginRequest(userName, password)).findToken() ?: throw MissingTokenException()

    /** Runs [call] with the child's token, signing in again once if the token was rejected. */
    private suspend fun <T> authed(childId: String, call: suspend (auth: String) -> T): T {
        val child = store.children.value.find { it.id == childId } ?: throw ChildNotFoundException()
        val token = child.token ?: refreshToken(child)
        return try {
            call("Bearer $token")
        } catch (e: HttpException) {
            if (e.code() != 401) throw e
            call("Bearer ${refreshToken(child)}")
        }
    }

    private suspend fun refreshToken(child: Child): String {
        val token = login(child.userName, child.password)
        store.update { list -> list.map { if (it.id == child.id) it.copy(token = token) else it } }
        return token
    }

    /**
     * The list payload of a response. The token API returns it bare (`/task`) or
     * wrapped under a named key (`/schedule` → `{"schedule": [...]}`); `data`
     * wrappers are accepted too, one level deep.
     */
    private companion object {
        const val SCHEDULE = "schedule"
        const val NOTIFICATIONS = "notifications"
        const val SEMESTERS = "semesters"
        const val MONTHS = "months"
        fun tasksKey(month: YearMonth) = "tasks-$month"
        fun absencesKey(semesterId: String) = "absences-$semesterId"
        fun journalKey(monthId: String) = "journal-$monthId"
    }

    private fun JsonElement.arrayUnder(key: String): JsonArray = when (this) {
        is JsonArray -> this
        is JsonObject -> (this[key] ?: this["data"])?.arrayUnder(key) ?: JsonArray(emptyList())
        else -> JsonArray(emptyList())
    }
}
