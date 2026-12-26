package com.ammaclose.app.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.ammaclose.app.data.*
import java.time.Instant
import java.time.ZoneId

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DailyConversation(
    store: LocalStore, service: ConversationService, now: Instant, language: String,
    speaking: Boolean, listen: (Starter) -> Unit, stop: () -> Unit, call: () -> Unit
) {
    val day = now.atZone(ZoneId.systemDefault()).toLocalDate()
    var index by remember(day) { mutableIntStateOf(BundledConversations.pick(day, store.dailyConversation)) }
    val request = remember(day, language) { StarterRequest(day, language) }
    var starter by remember(service, request) {
        mutableStateOf(if (service === BundledConversations) BundledConversations.localPrompt(request, index) else null)
    }
    var readyIndex by remember(service, request) { mutableIntStateOf(if (starter != null) index else -1) }
    LaunchedEffect(service, request, index) {
        stop()
        store.dailyConversation = "$day:$index"
        if (readyIndex != index) starter = service.generate(request, index)
        readyIndex = index
    }
    val prompt = starter
    Column(full, gap(1)) {
        Text("Today's conversation", Modifier.semantics { heading() }, style = appTypography.titleLarge)
        Box(full.heightIn(min = 48.dp).animateContentSize(tween(TRAVEL))) {
            if (prompt == null) Busy()
            else Box(full.arrive(prompt.text, 6.dp, initial = false)) { Copy(prompt.text) }
        }
        FlowRow(full, horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(enabled = readyIndex == index, onClick = {
                if (speaking) stop() else if (readyIndex == index && prompt != null) listen(prompt)
            }) {
                Text(if (speaking) "Stop" else "Listen", Modifier.arrive(speaking, 3.dp, initial = false))
            }
            TextButton(onClick = call) { Text("Call Family") }
            TextButton(onClick = {
                stop()
                index = BundledConversations.pick(day, "$day:$index", another = true)
                store.dailyConversation = "$day:$index"
            }) { Text("Another") }
        }
    }
}
