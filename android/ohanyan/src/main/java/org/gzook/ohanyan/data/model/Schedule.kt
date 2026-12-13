package org.gzook.ohanyan.data.model

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/**
 * GET /api/{lang}/schedule returns a weekly grid as a raw JSON array of rows.
 *
 * Row 0 is the header: key "0" is the corner label (a plain string), keys
 * "1".."5" are the weekday headers as {id, title}.
 * Every following row is a lesson period: key "0" is the period {id, title}
 * ("1֊ին ժամ"), keys "1".."5" are the subject {id, title} for Mon..Fri, or
 * absent when there is no lesson in that slot.
 *
 * Numeric-string keys and mixed value types make a strict model awkward, so the
 * raw array is parsed here into a clean [ScheduleGrid].
 */

data class ScheduleCell(
    val id: Long?,
    val title: String,
)

data class ScheduleRow(
    val period: ScheduleCell,
    /** dayKey ("1".."5") -> subject in that slot, or null if free. */
    val cellsByDay: Map<String, ScheduleCell?>,
)

data class ScheduleGrid(
    val cornerLabel: String,
    /** dayKey ("1".."5") -> weekday header, in column order. */
    val days: List<Pair<String, ScheduleCell>>,
    val rows: List<ScheduleRow>,
)

fun JsonArray.toScheduleGrid(): ScheduleGrid {
    if (isEmpty()) return ScheduleGrid("", emptyList(), emptyList())

    val headerObj: JsonObject = this[0].jsonObject
    val cornerLabel = (headerObj["0"] as? JsonPrimitive)?.content ?: ""

    val days: List<Pair<String, ScheduleCell>> = headerObj
        .filterKeys { it != "0" }
        .toSortedMap(compareBy { it.toIntOrNull() ?: Int.MAX_VALUE })
        .mapNotNull { (key, value) -> value.asCell()?.let { key to it } }

    val dayKeys = days.map { it.first }

    val rows: List<ScheduleRow> = drop(1).mapNotNull { element ->
        val obj = element as? JsonObject ?: return@mapNotNull null
        val period = obj["0"]?.asCell() ?: return@mapNotNull null
        val cells = dayKeys.associateWith { key -> obj[key]?.asCell() }
        ScheduleRow(period, cells)
    }

    return ScheduleGrid(cornerLabel, days, rows)
}

private fun JsonElement.asCell(): ScheduleCell? {
    val obj = this as? JsonObject ?: return null
    val title = (obj["title"] as? JsonPrimitive)?.content ?: return null
    val id = (obj["id"] as? JsonPrimitive)?.jsonPrimitive?.content?.toLongOrNull()
    return ScheduleCell(id, title)
}
