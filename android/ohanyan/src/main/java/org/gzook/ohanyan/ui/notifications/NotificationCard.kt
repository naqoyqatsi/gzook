package org.gzook.ohanyan.ui.notifications

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.text.HtmlCompat
import org.gzook.ohanyan.BuildConfig
import org.gzook.ohanyan.data.model.Child
import org.gzook.ohanyan.data.model.ChildNotification
import org.gzook.ohanyan.ui.ErrorBox
import org.gzook.ohanyan.ui.HtmlText
import org.gzook.ohanyan.ui.LoadingBox
import org.gzook.ohanyan.ui.MessageBox
import org.gzook.ohanyan.ui.OfflineBanner
import org.gzook.ohanyan.ui.Panel
import org.gzook.ohanyan.ui.Str
import org.gzook.ohanyan.ui.UiState
import org.gzook.ohanyan.ui.shareText
import java.time.LocalDate

/**
 * The notification list's states as lazy-list items: loading, error, offline
 * banner, empty message or cards, only the first [limit] of them.
 */
fun LazyListScope.notificationItems(
    state: UiState<List<ChildNotification>>,
    read: Set<String>,
    children: List<Child>,
    onRetry: () -> Unit,
    onOpen: (String) -> Unit,
    limit: Int = Int.MAX_VALUE,
) {
    when (state) {
        UiState.Loading -> item { LoadingBox(Modifier.padding(vertical = 32.dp)) }
        is UiState.Error -> item { ErrorBox(Str.message(state.error), onRetry = onRetry) }
        is UiState.Success -> {
            state.offlineSince?.let { item { OfflineBanner(it) } }
            if (state.data.isEmpty()) {
                item { MessageBox(Icons.Outlined.Notifications, Str.noNotifications) }
            } else {
                items(state.data.take(limit), key = { it.key }) { notification ->
                    NotificationCard(
                        notification,
                        unread = notification.key !in read && notification.contentKey !in read,
                        child = children.find { it.id == notification.childId },
                        onOpen = { onOpen(notification.key) },
                    )
                }
            }
        }
    }
}

/**
 * A notification. Collapsed: the title, after a dot while [unread], then the
 * date and issuer. Tapping expands it to the child's name, the full text and a
 * share button; expanding counts as reading.
 */
@Composable
fun NotificationCard(
    notification: ChildNotification,
    unread: Boolean,
    child: Child?,
    onOpen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var expanded by rememberSaveable(notification.key) { mutableStateOf(false) }
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val date = notification.date?.let { Str.dayMonthShort(it, LocalDate.now()) }
    val shareTitle = Str.shareNotification

    Panel(
        modifier.fillMaxWidth().animateContentSize(),
        onClick = {
            expanded = !expanded
            if (expanded) onOpen()
        },
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (unread) {
                    Box(Modifier.size(8.dp).clip(CircleShape).background(colors.primary))
                    Spacer(Modifier.width(10.dp))
                }
                Text(
                    notification.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (unread) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = if (expanded) Int.MAX_VALUE else 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    date.orEmpty(),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    notification.author,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                    textAlign = TextAlign.End,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
            }
            if (expanded) {
                // Only the parent app has several children to tell apart.
                child?.takeIf { it.fullName.isNotBlank() && !BuildConfig.STUDENT }?.let {
                    Text(
                        it.fullName,
                        style = MaterialTheme.typography.labelLarge,
                        color = colors.primary,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
                HtmlText(notification.html, Modifier.fillMaxWidth().padding(top = 12.dp))
                TextButton(
                    onClick = { shareText(context, notification.shareText(date), shareTitle) },
                    modifier = Modifier.align(Alignment.CenterHorizontally).padding(top = 4.dp),
                ) {
                    Icon(Icons.Outlined.Share, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(Str.share)
                }
            }
        }
    }
}

/** Title, date and issuer, then the text with its line breaks kept, for messengers. */
private fun ChildNotification.shareText(date: String?): String = buildString {
    append(title)
    listOfNotNull(date, author.ifBlank { null }).joinToString(" · ").ifEmpty { null }?.let { append('\n').append(it) }
    val text = HtmlCompat.fromHtml(html, HtmlCompat.FROM_HTML_MODE_COMPACT).toString()
        .replace("\u200b", "")
        .replace(Regex("[ \t\u00a0]+\n"), "\n")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()
    if (text.isNotEmpty()) append("\n\n").append(text)
}
