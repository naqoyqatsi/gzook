package org.gzook.ohanyan.data.model

import kotlinx.serialization.Serializable

/**
 * One homework item from GET /api/{lang}/task. `title` is the subject name
 * (e.g. "Մաթեմատիկա VI"), `description` an HTML fragment, `date` "yyyy-MM-dd".
 */
@Serializable
data class TaskDto(
    val id: Long,
    val title: String,
    val description: String = "",
    val date: String = "",
)
