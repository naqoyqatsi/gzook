package org.gzook.ohanyan.data.model

import kotlinx.serialization.Serializable
import java.security.MessageDigest
import java.time.LocalDate

/**
 * One item of GET /api/{lang}/notification. `subTitle` is "author, yyyy-MM-dd"
 * and `description` is an HTML fragment. Every recipient gets their own copy
 * with its own id, so a class-wide notice arrives once per child.
 */
@Serializable
data class NotificationDto(
    val id: Long = 0,
    val title: String = "",
    val subTitle: String = "",
    val description: String = "",
    val isRead: Boolean = false,
)

/** A notification as shown: one child's copy. A notice sent to several children appears once for each. */
data class ChildNotification(
    /** Content hash plus the child's id; unique in the list. */
    val key: String,
    /** Hash of the content; equal for copies sent to different children. */
    val contentKey: String,
    val childId: String,
    val title: String,
    val author: String,
    val date: LocalDate?,
    val html: String,
)

/**
 * Every child's notifications in one list, newest first. Copies of one notice
 * sit together, in the parent's child order; a child's duplicate copies are dropped.
 */
fun combineNotifications(perChild: List<Pair<String, List<NotificationDto>>>): List<ChildNotification> {
    class Copy(val order: Int, val childId: String, val item: NotificationDto, val content: String)

    val copies = perChild.flatMapIndexed { order, (childId, items) ->
        items.map { Copy(order, childId, it, it.contentKey()) }
    }.distinctBy { it.childId to it.content }
    val newestId = copies.groupBy { it.content }.mapValues { (_, group) -> group.maxOf { it.item.id } }
    return copies
        .sortedWith(
            compareByDescending<Copy> { it.item.date() }
                .thenByDescending { newestId.getValue(it.content) }
                .thenBy { it.order },
        )
        .map {
            ChildNotification(
                key = "${it.content}-${it.childId}",
                contentKey = it.content,
                childId = it.childId,
                title = it.item.title.trim(),
                author = it.item.author(),
                date = it.item.date(),
                html = it.item.description,
            )
        }
}

/** The author part of `subTitle`: everything before the trailing date, if there is one. */
private fun NotificationDto.author(): String =
    if (date() != null) subTitle.substringBeforeLast(",").trim() else subTitle.trim()

private fun NotificationDto.date(): LocalDate? =
    runCatching { LocalDate.parse(subTitle.substringAfterLast(",").trim()) }.getOrNull()

/**
 * SHA-256 of title, subtitle and text with markup and spacing normalized, so
 * copies that differ only in HTML formatting still match. The subtitle carries
 * the date, which keeps the same text sent on different days apart.
 */
private fun NotificationDto.contentKey(): String {
    val text = listOf(title, subTitle, description).joinToString("\n") { it.plainText() }
    val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray())
    return digest.joinToString("") { "%02x".format(it) }
}

private val Tag = Regex("<[^>]*>")
private val Spaces = Regex("\\s+")

private fun String.plainText(): String =
    replace(Tag, " ")
        .replace("&nbsp;", " ")
        .replace("​", "")
        .replace(Spaces, " ")
        .trim()
