package org.gzook.ohanyan.data.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import java.time.MonthDay

/**
 * One choice of the month filter: GET /api/{lang}/filter/month,
 * `[{"id": "8", "title": "Օգոստոս", "preSelected": false}, ..., {"id": "6", ...}]`,
 * in school-year order, with the current month preselected. The id is the
 * calendar month number.
 */
data class JournalMonth(val id: String, val title: String, val preSelected: Boolean)

/**
 * A journal entry: on [day], the mark the teacher wrote. That is "Բ" for an
 * absence, or a grade followed by its kind: "7 թեմատիկ", "5 ընթացիկ", "8 բանավոր".
 */
data class JournalMark(val day: MonthDay, val mark: String) {
    val isAbsence: Boolean get() = mark == ABSENT
    val grade: String get() = mark.substringBefore(' ')
    val kind: String? get() = mark.substringAfter(' ', "").trim().ifEmpty { null }
}

data class JournalSubject(val subject: String, val marks: List<JournalMark>)

const val ABSENT = "Բ"

fun JsonArray.toJournalMonths(): List<JournalMonth> = mapNotNull { item ->
    val obj = item as? JsonObject ?: return@mapNotNull null
    val id = obj["id"]?.text() ?: return@mapNotNull null
    JournalMonth(
        id = id,
        title = obj["title"]?.text().orEmpty(),
        preSelected = (obj["preSelected"] as? JsonPrimitive)?.booleanOrNull ?: false,
    )
}

/**
 * Reads GET /api/{lang}/journal/data/read?monthId=…, one row per subject keyed
 * by subject id: `{"29": {"subjects": "Մայրենի IV", "11/10": "Բ", "11/14": "Բ"}, …}`.
 * Date keys are "MM/DD" without a year. A month without entries comes back as `[]`.
 * Subjects are sorted by title and their marks by day.
 */
fun JsonElement.toJournal(): List<JournalSubject> {
    val rows = this as? JsonObject ?: return emptyList()
    return rows.values.mapNotNull { row ->
        val obj = row as? JsonObject ?: return@mapNotNull null
        val marks = obj.mapNotNull { (key, value) ->
            val day = key.toMonthDay() ?: return@mapNotNull null
            val mark = value.text()?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            JournalMark(day, mark)
        }.sortedBy { it.day }
        if (marks.isEmpty()) null else JournalSubject(obj["subjects"]?.text()?.trim().orEmpty(), marks)
    }.sortedBy { it.subject }
}

private val DateKey = Regex("""(\d{1,2})/(\d{1,2})""")

private fun String.toMonthDay(): MonthDay? {
    val (month, day) = DateKey.matchEntire(trim())?.destructured ?: return null
    return runCatching { MonthDay.of(month.toInt(), day.toInt()) }.getOrNull()
}

private fun JsonElement.text(): String? = (this as? JsonPrimitive)?.contentOrNull
