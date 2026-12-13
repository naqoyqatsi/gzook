package org.gzook.ohanyan.data.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull

/**
 * One choice of the semester filter: GET /api/{lang}/filter/semester,
 * `[{"id": "4", "title": "Առաջին կիսամյակ", "preSelected": false}, ...]`.
 * The whole school year is a semester of its own ("Տարեկան").
 */
data class Semester(val id: String, val title: String, val preSelected: Boolean)

data class SubjectAbsence(val subject: String, val count: Int)

/** The child's missed lessons in one semester, subjects with the most first. */
data class AbsenceReport(val total: Int, val subjects: List<SubjectAbsence>)

fun JsonArray.toSemesters(): List<Semester> = mapNotNull { item ->
    val obj = item as? JsonObject ?: return@mapNotNull null
    val id = obj["id"]?.primitiveText() ?: return@mapNotNull null
    Semester(
        id = id,
        title = obj["title"]?.primitiveText().orEmpty(),
        preSelected = (obj["preSelected"] as? JsonPrimitive)?.booleanOrNull ?: false,
    )
}

/**
 * Reads GET /api/{lang}/absent?semesterId=…:
 * `{"studentName": "…", "absentInfo": {"52": {"subjectId": 52, "subjectTitle": "Մայրենի VI", "absentCount": 6}, …,
 * "total": {"subjectId": "total", "subjectTitle": "ընդհանուր", "absentCount": 14}}}`.
 * A semester without absences comes back as `[]`.
 */
fun JsonElement.toAbsenceReport(): AbsenceReport {
    val info = (this as? JsonObject)?.get("absentInfo") as? JsonObject ?: return AbsenceReport(0, emptyList())
    val subjects = info.filterKeys { it != "total" }.values.mapNotNull { entry ->
        val obj = entry as? JsonObject ?: return@mapNotNull null
        val count = obj["absentCount"]?.count() ?: 0
        if (count <= 0) return@mapNotNull null
        SubjectAbsence(obj["subjectTitle"]?.primitiveText().orEmpty(), count)
    }.sortedByDescending { it.count }
    val total = (info["total"] as? JsonObject)?.get("absentCount")?.count() ?: subjects.sumOf { it.count }
    return AbsenceReport(total, subjects)
}

/** The student's full name in an absences response (see [toAbsenceReport]), or null. */
fun JsonElement.studentName(): String? =
    (this as? JsonObject)?.get("studentName")?.primitiveText()?.trim()?.takeIf { it.isNotEmpty() }

private fun JsonElement.primitiveText(): String? = (this as? JsonPrimitive)?.contentOrNull

/** A cell count; the portal sends numbers, occasionally as strings. */
private fun JsonElement.count(): Int? =
    (this as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.trim()?.toIntOrNull() }
