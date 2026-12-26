package com.ammaclose.app.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ammaclose.app.data.FamilyConnection
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle

@Composable
@OptIn(ExperimentalLayoutApi::class)
internal fun FamilyConnectionCard(
    connection: FamilyConnection,
    now: Instant,
    onCall: () -> Unit,
    onEdit: () -> Unit,
    onHistory: () -> Unit,
    onReminders: () -> Unit
) {
    val contact = connection.contact
    val zone = ZoneId.systemDefault()
    val weeks = connection.weeklyStreak(now, zone)
    Column(
        full.background(Palette.surface, modalShape).border(1.dp, Palette.border, modalShape)
            .animateContentSize(tween(TRAVEL)).padding(16.dp),
        gap(2)
    ) {
        Text("Family Connection", style = appTypography.titleLarge, modifier = Modifier.semantics { heading() })
        if (contact == null) {
            Note("Make time to catch up. Add a family contact to get started.")
            Action("Add family contact", onEdit, icon = "user")
        } else {
            Text(contact.label, style = appTypography.headlineMedium)
            Note(connection.lastCall?.let { "Last confirmed call · ${familyDate(it, zone)}" }
                ?: "No confirmed calls yet")
            Action("Call", onCall, icon = "phone")
            if (connection.isOverdue(now)) {
                Note("It’s been 3 days or more without a confirmed call. A quick catch-up could be nice.")
            }
        }
        if (contact != null || connection.calls.isNotEmpty()) {
            HorizontalDivider(color = Palette.border)
            AnimatedContent(weeks, transitionSpec = {
                val direction = if (targetState > initialState) 1 else -1
                (slideInVertically(tween(TRAVEL)) { direction * it / 2 } + fadeIn(tween(RESPONSE))) togetherWith
                    (slideOutVertically(tween(RESPONSE)) { -direction * it / 2 } + fadeOut(tween(100)))
            }, label = "Weekly streak") { count ->
                Text("Weekly streak · $count ${if (count == 1) "week" else "weeks"}", style = appTypography.titleMedium)
            }
            FlowRow(full, horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(onClick = onHistory) { Text("Activity") }
                TextButton(onClick = onReminders) { Text("Reminders") }
                TextButton(onClick = onEdit) { Text("Edit contact") }
            }
        }
    }
}

@Composable
internal fun FamilyActivityDialog(connection: FamilyConnection, dismiss: () -> Unit) {
    val zone = ZoneId.systemDefault()
    AlertDialog(
        modifier = Modifier.arrive(),
        onDismissRequest = dismiss,
        title = { Text("Call activity") },
        text = {
            Column(verticalArrangement = gap(2)) {
                Note("Each Monday–Sunday week with a confirmed family call counts toward your streak.")
                if (connection.calls.isEmpty()) {
                    Note("No confirmed calls yet.")
                } else {
                    LazyColumn(Modifier.heightIn(max = 320.dp), verticalArrangement = gap(2)) {
                        items(connection.calls.sortedByDescending { it.startedAt }, key = { it.id }) { call ->
                            HorizontalDivider(color = Palette.border)
                            Text(call.name, style = appTypography.titleMedium)
                            Note(familyDate(call.startedAt, zone))
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = dismiss) { Text("Done") } }
    )
}

internal fun familyDate(instant: Instant, zone: ZoneId): String =
    DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).format(instant.atZone(zone))
