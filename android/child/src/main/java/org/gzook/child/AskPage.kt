package org.gzook.child

import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.launch
import org.gzook.design.Card
import org.gzook.design.ListRow
import org.gzook.design.Note
import org.gzook.design.Screen
import org.gzook.design.Section
import java.io.IOException
import java.time.Instant
import java.util.UUID

private const val MAX_TEXT = 200
private val MINUTES = listOf(15, 30, 60)

/**
 * Where the child asks the parents for more time, an app or anything else, and sees the answers.
 * With [askFor], the package name of an app, it starts out asking for that app.
 */
@Composable
fun AskPage(onBack: () -> Unit, askFor: String? = null) {
    val context = LocalContext.current
    val app = context.app
    val asks by app.asks.asks.collectAsStateWithLifecycle()
    val plan by app.enforcer.plan.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var kind by rememberSaveable(askFor) { mutableStateOf(if (askFor != null) AskKind.APP else AskKind.TIME) }
    var minutes by rememberSaveable { mutableStateOf(30) }
    var packageName by rememberSaveable(askFor) { mutableStateOf(askFor) }
    var text by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<String?>(null) }
    val locked = plan?.mode == Mode.LOCKED
    val askable = remember(locked) { askableApps(context, locked) }
    val ready = when (kind) {
        AskKind.TIME -> true
        AskKind.APP -> packageName in askable.map { it.packageName }
        AskKind.OTHER -> text.isNotBlank()
    }

    fun send() {
        sending = true
        result = null
        val params = AskParams(
            id = UUID.randomUUID().toString(),
            kind = kind,
            minutes = minutes.takeIf { kind == AskKind.TIME },
            packageName = packageName.takeIf { kind == AskKind.APP },
            text = text.trim().takeIf { kind == AskKind.OTHER },
            note = note.trim().ifEmpty { null },
        )
        scope.launch {
            result = try {
                app.asks.sent(app.connection.call { it.ask(params) })
                text = ""
                note = ""
                context.getString(R.string.ask_sent)
            } catch (e: Connection.NotConnected) {
                context.getString(R.string.ask_offline)
            } catch (e: ApiException) {
                context.getString(if (e.code == "rate_limited") R.string.ask_wait else R.string.ask_failed)
            } catch (e: IOException) {
                context.getString(R.string.ask_offline)
            } finally {
                sending = false
            }
        }
    }

    Screen(stringResource(R.string.ask), onBack, stringResource(R.string.back)) {
        FlowRow(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for ((k, name) in listOf(AskKind.TIME to R.string.ask_time, AskKind.APP to R.string.ask_app, AskKind.OTHER to R.string.ask_other)) {
                FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(stringResource(name)) })
            }
        }
        when (kind) {
            AskKind.TIME -> FlowRow(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                for (m in MINUTES) {
                    FilterChip(selected = minutes == m, onClick = { minutes = m }, label = { Text(stringResource(R.string.ask_minutes, m)) })
                }
            }
            AskKind.APP -> if (askable.isEmpty()) {
                Note(stringResource(R.string.ask_app_none))
            } else {
                Card {
                    for (a in askable) {
                        ListRow(a.label, onClick = { packageName = a.packageName }, trailing = {
                            RadioButton(selected = packageName == a.packageName, onClick = { packageName = a.packageName })
                        })
                    }
                }
            }
            AskKind.OTHER -> OutlinedTextField(
                value = text,
                onValueChange = { text = it.take(MAX_TEXT) },
                label = { Text(stringResource(R.string.ask_other_label)) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        OutlinedTextField(
            value = note,
            onValueChange = { note = it.take(MAX_TEXT) },
            label = { Text(stringResource(R.string.ask_note)) },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
        )
        Button(
            onClick = ::send,
            enabled = ready && !sending,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
        ) { Text(stringResource(R.string.ask_send)) }
        result?.let { Note(it) }

        val now = Instant.now().epochSecond
        val recent = asks.sortedByDescending { it.createdAt }
        if (recent.isNotEmpty()) {
            Section(stringResource(R.string.ask_yours))
            Card {
                for (ask in recent) {
                    val open = ask.status == AskStatus.OPEN && ask.expiresAt > now
                    val shown = if (ask.status == AskStatus.OPEN && !open) ask.copy(status = AskStatus.EXPIRED) else ask
                    val time = DateUtils.getRelativeTimeSpanString(ask.createdAt * 1000, now * 1000, DateUtils.MINUTE_IN_MILLIS)
                    val details = listOfNotNull(
                        "${Notifications.answerTitle(context, shown)} · $time",
                        ask.reply?.let { context.getString(R.string.ask_reply, it) },
                    ).joinToString("\n")
                    ListRow(Notifications.asked(context, ask), details, trailing = if (open) {
                        {
                            TextButton(onClick = {
                                scope.launch {
                                    runCatching { app.connection.call { it.cancelAsk(ask.id) } }
                                    runCatching { app.connection.call { app.asks.load(it) } }
                                }
                            }) { Text(stringResource(R.string.ask_withdraw)) }
                        }
                    } else null)
                }
            }
        }
    }
}

/** Apps the child can ask for: blocked ones, and while the phone is locked those that follow the schedule. */
private fun askableApps(context: Context, locked: Boolean): List<InstalledApp> {
    val app = context.app
    val modes = app.store.rules?.appModes.orEmpty()
    val essential = app.apps.essential()
    return app.apps.list()
        .filter { it.packageName !in essential }
        .filter { modes[it.packageName] == AppMode.BLOCKED || (locked && modes[it.packageName] == null) }
        .sortedBy { it.label.lowercase() }
}
