package com.ammaclose.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.ContactsContract
import android.media.MediaMetadataRetriever
import androidx.compose.animation.Crossfade
import androidx.compose.ui.semantics.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.platform.LocalClipboardManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.net.Uri
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.activity.compose.setContent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.ammaclose.app.data.*
import com.ammaclose.app.media.AudioController
import com.ammaclose.app.ui.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.DateFormat
import java.util.Date
import java.util.UUID

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.getInsetsController(window,window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        setContent { AmmaTheme { AmmaApp(::GatewayServices) } }
    }
}

private enum class Tab(val label: String) { HOME("Home"), MOSAM("Mosam Check"), JAR("Voice Jar"), SETTINGS("Settings") }
private enum class CheckState { INPUT, LOADING, RESULT }
private enum class AssistantState { IDLE, RECORDING, PROCESSING, DONE, ERROR }

@Composable private fun AmmaApp(connect: (String, String) -> CloseServices) {
    val context = LocalContext.current
    val activity = context as ComponentActivity
    val store = remember { LocalStore(context) }
    val mock = remember { MockCloseServices() }
    var services by remember { mutableStateOf<CloseServices>(mock) }
    var showGateway by remember { mutableStateOf(false) }
    var assistantJob by remember { mutableStateOf<Job?>(null) }
    var mosamJob by remember { mutableStateOf<Job?>(null) }
    var titleJob by remember { mutableStateOf<Job?>(null) }
    var speechJob by remember { mutableStateOf<Job?>(null) }
    var speechActive by remember { mutableStateOf(false) }
    var assistantInput by remember { mutableStateOf("") }
    var transcript by remember { mutableStateOf("") }
    var cleaned by remember { mutableStateOf("") }
    var assistantError by remember { mutableStateOf("") }
    var suggesting by remember { mutableStateOf(false) }
    val audio = remember { AudioController(context) }
    val scope = rememberCoroutineScope()
    var onboarded by remember { mutableStateOf(store.onboarded) }
    var step by remember { mutableIntStateOf(-1) }
    var language by remember { mutableStateOf(store.language) }
    var familyName by remember { mutableStateOf(store.familyName) }
    var familyPhone by remember { mutableStateOf(store.familyPhone) }
    var tab by remember { mutableStateOf(Tab.HOME) }
    var assistantEnabled by remember { mutableStateOf(store.assistantEnabled) }
    var floatingEnabled by remember { mutableStateOf(store.floatingEnabled) }
    var assistantState by remember { mutableStateOf(AssistantState.IDLE) }
    var recordingPurpose by remember { mutableStateOf("") }
    var memories by remember { mutableStateOf(store.memories()) }
    var playingId by remember { mutableStateOf<String?>(null) }
    var renameTarget by remember { mutableStateOf<Memory?>(null) }
    var renameText by remember { mutableStateOf("") }
    var checkText by remember { mutableStateOf("") }
    var checkState by remember { mutableStateOf(CheckState.INPUT) }
    var checkSource by remember { mutableStateOf("message") }
    var checkResult by remember { mutableStateOf<MosamResult?>(null) }
    var demoState by remember { mutableIntStateOf(0) }

    fun message(text: String) { Toast.makeText(context, text, Toast.LENGTH_LONG).show() }
    fun dial(number: String) {
        if (number.isBlank()) { message("Add a trusted family number first."); tab = Tab.SETTINGS }
        else context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(number)}")))
    }
    fun stopSpeech() {
        speechJob?.cancel()
        if (speechActive) audio.stopPlayback()
        speechActive = false
    }

    fun listen(text: String) {
        if (speechActive) { stopSpeech(); return }
        if (recordingPurpose.isNotEmpty()) return
        val selected = services
        audio.stopPlayback()
        playingId = null
        speechActive = true
        speechJob = scope.launch {
            try {
                val bytes = selected.speak(text)
                audio.playSpeech(bytes, onError = {
                    speechActive = false
                    message("Could not play this speech.")
                }) { speechActive = false }
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                speechActive = false
                message(error.message.takeIf { error is ServiceFailure } ?: "Could not play this speech.")
            }
        }
    }

    fun runCheck(source: String, input: suspend (CloseServices) -> String, release: () -> Unit = {}) {
        val selected = services
        checkSource = source
        checkResult = null
        checkState = CheckState.LOADING
        mosamJob = scope.launch {
            try {
                if (!selected.live) delay(850)
                checkResult = selected.check(input(selected))
                checkState = CheckState.RESULT
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                message(error.message.takeIf { error is ServiceFailure } ?: "Analysis is unavailable.")
                checkSource = "analysis unavailable"
                checkResult = MosamResult(MOSAM_WARNING,
                    "మేము ఈ సందేశాన్ని పరిశీలించలేకపోయాము. మీ కుటుంబ సభ్యుడితో నిర్ధారించుకోండి.",
                    simulated = false)
                checkState = CheckState.RESULT
            }
        }.also { it.invokeOnCompletion { release() } }
    }

    fun resetAssistant() {
        assistantJob?.cancel()
        stopSpeech()
        transcript = ""
        cleaned = ""
        assistantInput = ""
        assistantState = AssistantState.IDLE
    }

    fun finishRecording() {
        val file = audio.finish()
        val purpose = recordingPurpose
        recordingPurpose = ""
        if (file == null) { message("Recording was too short. Try again."); if (purpose == "assistant") { assistantError = "Recording was too short."; assistantState = AssistantState.ERROR }; return }
        when (purpose) {
            "jar" -> { store.add(file, "Voice memory ${memories.size + 1}"); memories = store.memories(); message("Saved privately in Voice Jar") }
            "mosam" -> runCheck("voice recording", { it.transcribe(file) }) { file.delete() }
            "assistant" -> {
                val selected = services
                assistantState = AssistantState.PROCESSING
                assistantJob = scope.launch {
                    try {
                        if (!selected.live) delay(700)
                        val original = selected.transcribe(file)
                        if (selected.live) {
                            transcript = original
                            assistantInput = original
                            cleaned = selected.cleanup(original)
                        }
                        assistantState = AssistantState.DONE
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        assistantError = error.message.takeIf { error is ServiceFailure } ?: "Could not process this recording."
                        assistantState = AssistantState.ERROR
                    }
                }.also { it.invokeOnCompletion { file.delete() } }
            }
            else -> file.delete()
        }
    }
    fun cancelRecording() {
        audio.cancel()
        if (recordingPurpose == "assistant") resetAssistant()
        recordingPurpose = ""
    }
    LaunchedEffect(recordingPurpose, services.live) {
        if (services.live && recordingPurpose in listOf("assistant", "mosam")) {
            delay(29_000)
            finishRecording()
        }
    }
    fun startRecording(purpose: String) {
        try {
            val directory = if (purpose == "jar") store.audioDir else context.cacheDir
            val file = File(directory, "${UUID.randomUUID()}.m4a")
            stopSpeech()
            audio.start(file)
            playingId = null
            recordingPurpose = purpose
            if (purpose == "assistant") assistantState = AssistantState.RECORDING
        } catch (error: Exception) { message("Microphone unavailable: ${error.localizedMessage ?: "try again"}"); if (purpose == "assistant") { assistantError = "Microphone unavailable."; assistantState = AssistantState.ERROR } }
    }
    var grantedMic by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) }
    DisposableEffect(activity) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                grantedMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }
    var pendingRecord by remember { mutableStateOf("") }
    val microphonePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        grantedMic = granted
        if (granted && pendingRecord.isNotBlank()) startRecording(pendingRecord)
        else if (!granted) message("Microphone permission is needed to record audio.")
        pendingRecord = ""
    }
    fun requestRecording(purpose: String) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startRecording(purpose)
        else { pendingRecord = purpose; microphonePermission.launch(Manifest.permission.RECORD_AUDIO) }
    }
    val importAudio = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            store.import(uri, "Imported memory ${memories.size + 1}")
            memories = store.memories()
            message("Audio copied to private Voice Jar storage")
        } catch (error: Exception) { message("Import failed: ${error.localizedMessage ?: "try again"}") }
    }
    val pickContact = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.data?.let { uri ->
            context.contentResolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    familyName = cursor.getString(0) ?: ""
                    familyPhone = cursor.getString(1) ?: ""
                    store.familyName = familyName; store.familyPhone = familyPhone
                }
            }
        }
    }
    fun chooseContact() { pickContact.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)) }
    fun saveFamily() {
        if (familyPhone.isBlank()) message("Enter a phone number first")
        else { store.familyName = familyName.trim(); store.familyPhone = familyPhone.trim(); message("Trusted contact saved on this device") }
    }
    fun share(memory: Memory) {
        val file = store.file(memory) ?: return
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
        val intent = Intent(Intent.ACTION_SEND).setType("audio/*").putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(intent, "Share voice memory"))
    }
    fun play(memory: Memory) {
        if (recordingPurpose.isNotEmpty()) { message("Finish or cancel the recording first."); return }
        if (playingId == memory.id) { audio.stopPlayback(); playingId = null; return }
        val file = store.file(memory) ?: return
        stopSpeech()
        try {
            audio.play(file, onError = { playingId = null; message("Could not play this recording") }) { playingId = null }
            playingId = memory.id
        }
        catch (error: Exception) { message("Could not play this recording"); playingId = null }
    }
    DisposableEffect(Unit) { onDispose { audio.close() } }
    LaunchedEffect(step) { if (step == -1 && !onboarded) { delay(1100); step = 0 } }
    BackHandler(enabled = !onboarded && step > 0) { step-- }
    fun navigate(item: Tab) {
        if (tab != item) {
            if (recordingPurpose.isNotEmpty()) cancelRecording()
            stopSpeech()
            if (tab == Tab.MOSAM && checkState == CheckState.LOADING) {
                mosamJob?.cancel()
                checkState = CheckState.INPUT
            }
            if (tab == Tab.HOME && assistantState == AssistantState.PROCESSING) resetAssistant()
        }
        tab = item
    }
    BackHandler(enabled = onboarded && tab != Tab.HOME) { navigate(Tab.HOME) }
    BackHandler(enabled = recordingPurpose.isNotEmpty()) { cancelRecording() }

    fun dismissRename() {
        titleJob?.cancel()
        suggesting = false
        renameTarget = null
    }

    if (showGateway) GatewayDialog(services.live, { showGateway = false }, { address, token ->
        try {
            services = connect(address, token)
            resetAssistant()
            checkState = CheckState.INPUT
            checkResult = null
            showGateway = false
            true
        } catch (_: IllegalArgumentException) { false }
          catch (_: java.net.URISyntaxException) { false }
    }, {
        services = mock
        resetAssistant()
        checkState = CheckState.INPUT
        checkResult = null
        showGateway = false
    })

    if (renameTarget != null) AlertDialog(onDismissRequest = ::dismissRename, title = { Text("Rename memory") },
        text = {
            Column(verticalArrangement = gap(3)) {
                TextEntry(renameText, { renameText = it }, "Name")
                val recording = renameTarget?.let(store::file)?.takeIf { it.extension == "m4a" }
                if (services.live && recording != null) {
                    Note("Suggest title sends this recording to the gateway and Sarvam. Limit 30 seconds.")
                    if (suggesting) Loading("Suggesting a title…")
                    else Link("Suggest title") {
                        val selected = services
                        suggesting = true
                        titleJob = scope.launch {
                            try { renameText = selected.title(selected.transcribe(recording)) }
                            catch (error: CancellationException) { throw error }
                            catch (error: Exception) {
                                message(error.message.takeIf { error is ServiceFailure } ?: "Could not suggest a title.")
                            }
                            finally { suggesting = false }
                        }
                    }
                }
            }
        }, confirmButton = {
            TextButton(onClick = {
                renameTarget?.let { store.rename(it.id, renameText); memories = store.memories() }
                dismissRename()
            }, enabled = renameText.isNotBlank() && !suggesting) { Text("Save") }
        }, dismissButton = { TextButton(onClick = ::dismissRename) { Text("Cancel") } })

    if (!onboarded) {
        Onboarding(grantedMic, step, { step-- }, language, { language = it; store.language = it }, demoState, { demoState = it }, familyName,
            { familyName = it }, familyPhone, { familyPhone = it }, { chooseContact() }, { saveFamily() },
            { step++ }, {
                store.onboarded = true; onboarded = true; tab = Tab.HOME
            }, {
                microphonePermission.launch(Manifest.permission.RECORD_AUDIO)
            })
    } else {

        Scaffold(containerColor = Palette.background, bottomBar = {
            Column(full.background(Palette.raised).navigationBarsPadding()) {
                HorizontalDivider(color = Palette.border)
                Row(full, verticalAlignment = center) {
                    Tab.entries.forEach { item ->
                        val active = tab == item
                        val color = if (active) Palette.text else Palette.muted
                        Column(Modifier.weight(if (item == Tab.MOSAM) 1.28f else 1f)
                            .selectable(active, role = Role.Tab) { navigate(item) }
                            .heightIn(min = 72.dp).padding(vertical = 8.dp), Arrangement.Center, Alignment.CenterHorizontally) {
                            Box(Modifier.size(48.dp,32.dp).background(if (active) Palette.surface else Color.Transparent,CircleShape),Alignment.Center) {
                                Glyph(listOf("home","shield","jar","settings")[item.ordinal],color)
                            }
                            Text(item.label, color = color, style = appTypography.labelSmall, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        }) { padding ->
            key(tab, if (tab == Tab.MOSAM) checkState else null) {
                Column(Modifier.fillMaxSize().padding(padding).imePadding().verticalScroll(rememberScrollState())
                    .padding(horizontal = gutter, vertical = 20.dp), gap(5)) {
                    val controls: @Composable () -> Unit = { Recording(audio::peak, ::cancelRecording, ::finishRecording) }
                    when (tab) {
                        Tab.HOME -> {
                            Heading("Close")
                            Column(verticalArrangement = gap(3)) {
                                Item("","Voice assistant",if (!assistantEnabled) "Off" else if (services.live) "Gateway mode" else "In-app preview",checked = assistantEnabled) {
                                    if (recordingPurpose.isNotEmpty()) cancelRecording()
                                    assistantEnabled = !assistantEnabled
                                    store.assistantEnabled = assistantEnabled
                                    resetAssistant()
                                }
                                if (assistantEnabled) when (assistantState) {
                                    AssistantState.RECORDING -> {
                                        controls()
                                        Note(if (services.live) "Finish to send this recording to Sarvam through the gateway."
                                            else "Audio is discarded when you finish.")
                                    }
                                    AssistantState.PROCESSING -> {
                                        Loading(if (services.live) "Transcribing and cleaning up…" else "Processing preview…")
                                        Link("Cancel", ::resetAssistant)
                                    }
                                    AssistantState.DONE, AssistantState.ERROR -> {
                                        if (assistantState == AssistantState.ERROR) Text(assistantError, color = Palette.danger)
                                        if (services.live) {
                                            if (transcript.isNotBlank()) Copy("Transcript: $transcript")
                                            if (cleaned.isNotBlank()) {
                                                Copy("Suggested message: $cleaned")
                                                Note("Review names, numbers and meaning before using the suggestion.")
                                            }
                                            if (assistantInput.isNotBlank()) {
                                                Link(if (speechActive) "Stop speech" else "Listen in Telugu") {
                                                    listen(cleaned.ifBlank { assistantInput })
                                                }
                                            }
                                        } else if (assistantState == AssistantState.DONE) {
                                            Copy("Preview only. Speech playback and text insertion are unavailable.")
                                        }
                                        Link(if (services.live) "Start over" else "Reset preview", ::resetAssistant)
                                    }
                                    else -> {
                                        if (services.live) {
                                            Note("Speak or listen to send your audio or text to the gateway and Sarvam.")
                                            TextEntry(assistantInput, { assistantInput = it }, "Telugu text", 3)
                                        }
                                        PairActions {
                                            Action("Speak", { requestRecording("assistant") },Modifier.weight(1f),icon = "wave")
                                            Action(if (speechActive) "Stop" else "Listen", {
                                                if (services.live) listen(assistantInput) else assistantState = AssistantState.DONE
                                            }, Modifier.weight(1f), true, icon = "listen",
                                                enabled = !services.live || assistantInput.isNotBlank())
                                        }
                                    }
                                }
                            }
                            Column {
                                Item("shield","Mosam Check") { navigate(Tab.MOSAM) }
                                Item("phone","Call Family",store.familyName) {
                                    if (recordingPurpose.isNotEmpty()) cancelRecording()
                                    dial(store.familyPhone)
                                }
                            }
                            Column {
                                Row(full,verticalAlignment = center) {
                                    Text("Recent memories",Modifier.weight(1f),style = appTypography.titleLarge)
                                    Link("Voice Jar") { navigate(Tab.JAR) }
                                }
                                if (memories.isEmpty()) Note("No voice memories yet.")
                                memories.take(3).forEach { m ->
                                    MemoryRow(m,store,playingId == m.id,{ play(m) },{ navigate(Tab.JAR) })
                                }
                            }
                        }
                        Tab.MOSAM -> Mosam(checkText,{ checkText = it },checkState,checkSource,checkResult,
                            recordingPurpose == "mosam",controls,{ requestRecording("mosam") },{
                                val input = checkText
                                runCheck("pasted message", { input })
                            },{ stopSpeech(); checkState = CheckState.INPUT; checkText = "" },
                            { stopSpeech(); dial(store.familyPhone) },{ stopSpeech(); dial("1930") }, {
                                checkResult?.let { listen(it.warningTelugu + " " + it.explanation) }
                            }, services.live, speechActive)
                        Tab.JAR -> VoiceJar(memories,store,recordingPurpose == "jar",controls,{ requestRecording("jar") },
                            { importAudio.launch(arrayOf("audio/*")) },playingId,::play,
                            { renameTarget = it; renameText = it.name },::share,{
                                if (playingId == it.id) { audio.stopPlayback(); playingId = null }
                                store.delete(it.id); memories = store.memories()
                            })
                        Tab.SETTINGS -> {
                          Settings(language,{ language = it; store.language = it },assistantEnabled,
                            { assistantEnabled = it; store.assistantEnabled = it },floatingEnabled,
                            { floatingEnabled = it; store.floatingEnabled = it },familyName,{ familyName = it },familyPhone,
                            { familyPhone = it },::chooseContact,::saveFamily,grantedMic,
                            { microphonePermission.launch(Manifest.permission.RECORD_AUDIO) },{
                                audio.stopPlayback(); playingId = null
                                store.clearAudio(); memories = store.memories(); message("Voice Jar recordings deleted")
                            })
                          Item("wave", "Voice services", if (services.live) "Gateway mode" else "Preview mode") { showGateway = true }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun GatewayDialog(
    live: Boolean, dismiss: () -> Unit, connect: (String, String) -> Boolean, disconnect: () -> Unit
) {
    var address by remember { mutableStateOf("") }
    var session by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    AlertDialog(onDismissRequest = dismiss, title = { Text("Voice services") }, text = {
        Column(verticalArrangement = gap(3)) {
            if (live) Note("Gateway mode is active for this session.")
            else {
                Note("Use an HTTPS gateway and a temporary session issued by its operator. Selected voice and text requests leave this device.")
                TextEntry(address, { address = it }, "Gateway HTTPS address")
                OutlinedTextField(session, { session = it }, label = { Text("Gateway session") },
                    visualTransformation = PasswordVisualTransformation(), singleLine = true)
                if (invalid) Note("Enter an HTTPS origin and a valid gateway session.")
            }
        }
    }, confirmButton = {
        if (live) TextButton(onClick = disconnect) { Text("Use preview mode") }
        else TextButton(onClick = { invalid = !connect(address, session.trim()) },
            enabled = address.isNotBlank() && session.isNotBlank()) { Text("Use gateway") }
    }, dismissButton = { TextButton(onClick = dismiss) { Text("Close") } })
}

@Composable private fun Languages(language: String, change: (String) -> Unit) {
    Column {
        Item("","తెలుగు",selected = language == "te") { change("te") }
        Item("","English",selected = language == "en") { change("en") }
    }
}

@Composable private fun Contact(name: String, onName: (String) -> Unit, phone: String, onPhone: (String) -> Unit,
                                pick: () -> Unit, save: () -> Unit) {
    Column(full,gap(3)) {
        TextEntry(name,onName,"Name")
        TextEntry(phone,onPhone,"Phone number")
        Action("Choose from contacts",pick,secondary = true,icon = "user")
        Action("Save contact",save,enabled = phone.isNotBlank())
    }
}

@Composable private fun Onboarding(granted: Boolean, step: Int, back: () -> Unit, language: String, onLanguage: (String) -> Unit,
    demo: Int, onDemo: (Int) -> Unit, name: String, onName: (String) -> Unit, phone: String, onPhone: (String) -> Unit,
    pickContact: () -> Unit, saveContact: () -> Unit, next: () -> Unit, finish: () -> Unit, requestMic: () -> Unit) {
    Crossfade(step,Modifier.fillMaxSize().background(Palette.background).safeDrawingPadding(),label = "Setup") { page ->
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),gap(4)) {
            if (page < 0) {
                Spacer(Modifier.weight(1f))
                Box(full,Alignment.Center) { Wave() }
                Text("Close",full,style = appTypography.headlineMedium,textAlign = TextAlign.Center)
                Spacer(Modifier.weight(1f))
            } else {
                Row(full.heightIn(min = target),gap(3),center) {
                    if (page > 0) Round("back","Back",back)
                    Row(Modifier.weight(1f),gap(1)) {
                        repeat(6) { Box(Modifier.weight(1f).height(4.dp).background(if (it <= page) Palette.primary else Palette.border,CircleShape)) }
                    }
                    Note("${page + 1} of 6")
                }
                Spacer(Modifier.height(8.dp))
                when(page) {
                    0 -> {
                        Heading("Welcome to Close")
                        Copy("Keep family calls and voice memories in one place.")
                        Spacer(Modifier.weight(1f))
                        Box(full,Alignment.Center) { Wave(width = 248.dp) }
                        Spacer(Modifier.weight(1f))
                        Note("Your trusted contact stays on this device. Preview mode keeps recordings here.")
                    }
                    1 -> {
                        Heading("Choose a language")
                        Copy("We’ll save your preference. Menus stay in English for now.")
                        Languages(language,onLanguage)
                    }
                    2 -> {
                        Heading("Try the assistant")
                        Copy("See a sample without turning on your microphone.")
                        Spacer(Modifier.weight(1f))
                        Column(full,gap(4),Alignment.CenterHorizontally) {
                            if (demo == 0) Wave() else Text("“Amma, I will call tonight.”",style = appTypography.titleLarge)
                            Action(if (demo == 0) "Try sample" else "Try again",{ onDemo(1-demo) },Modifier,icon = "wave")
                        }
                    }
                    3 -> {
                        Heading("Microphone access")
                        Copy("Close needs your microphone to record. You can also allow access when you first record.")
                        Action(if (granted) "Microphone allowed" else "Allow microphone",requestMic,enabled = !granted,icon = "mic")
                    }
                    4 -> {
                        Heading("A trusted person")
                        Copy("Choose someone to reach with Call Family.")
                        Contact(name,onName,phone,onPhone,pickContact,saveContact)
                    }
                    else -> {
                        Heading("You’re ready")
                        Copy("You can change your preferences in Settings.")
                        Spacer(Modifier.weight(1f))
                        Box(full,Alignment.Center) { Wave(width = 248.dp) }
                        Spacer(Modifier.weight(1f))
                        Note("Mosam Check shows a sample warning. It can’t verify safety.")
                    }
                }
                if (page in 1..4) Spacer(Modifier.weight(1f))
                Action(when(page) { 0 -> "Get started"; 5 -> "Open Close"; else -> "Continue" },
                    if (page == 5) finish else next,secondary = page == 4 || page == 3 && !granted)
            }
        }
    }
}

@Composable private fun Loading(label: String) {
    Row(full.semantics { liveRegion = LiveRegionMode.Polite },gap(3),center) {
        CircularProgressIndicator(Modifier.size(20.dp),strokeWidth = 2.dp)
        Note(label)
    }
}

@Suppress("DEPRECATION")
@Composable private fun Mosam(text: String,onText: (String) -> Unit,state: CheckState,source: String,result: MosamResult?,
    recording: Boolean,controls: @Composable () -> Unit,record: () -> Unit,check: () -> Unit,another: () -> Unit,
    family: () -> Unit,helpline: () -> Unit,listen: () -> Unit,live: Boolean,speaking: Boolean) {
    Heading("Mosam Check")
    when (state) {
        CheckState.INPUT -> {
            Note(if (live) "Checking sends your message or audio to the gateway and Sarvam. Close can’t verify safety."
                else "Demo only. Close can’t verify whether a message is safe.")
            if (recording) {
                controls()
                Note(if (live) "Finish to send this recording for analysis." else "This recording will be discarded.")
            } else {
                Column(full.padding(vertical = 12.dp),gap(2),Alignment.CenterHorizontally) {
                    Round("mic","Record your concern",record,true,72.dp)
                    Copy("Tap to record")
                }
                val clipboard = LocalClipboardManager.current
                val context = LocalContext.current
                Column(full) {
                    TextEntry(text,onText,"Message",4)
                    Link("Paste message") {
                        val clip = clipboard.getText()?.text
                        if (!clip.isNullOrBlank()) onText(clip)
                        else Toast.makeText(context,"No text to paste",Toast.LENGTH_SHORT).show()
                    }
                }
                Action("Check message",check,enabled = text.isNotBlank())
            }
        }
        CheckState.LOADING -> Loading(if (live) "Checking for warning signs…" else "Preparing a simulated result…")
        CheckState.RESULT -> {
            Note(if (result?.simulated == true) "Simulated result · $source" else "Mosam Check · $source")
            Glyph("warning",Palette.accent,32.dp)
            Text(result?.warningTelugu.orEmpty(),style = type(22,36,true,telugu),color = Palette.danger)
            Text(result?.explanation.orEmpty(),style = type(18,32,face = telugu))
            Note("Close can’t confirm that a message is safe.")
            Column(full,gap(3)) {
                Action("Call Family",family,icon = "phone")
                Action("Call 1930",helpline,secondary = true,icon = "phone")
                PairActions { Box(Modifier.weight(1f)) { Link(if (speaking) "Stop speech" else "Listen again",listen) }; Box(Modifier.weight(1f)) { Link("Check another",another) } }
            }
        }
    }
}

@Composable private fun Metadata(m: Memory, store: LocalStore, detailed: Boolean = false) {
    val duration by produceState("…",m.id) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                val reader = MediaMetadataRetriever()
                try {
                    reader.setDataSource(requireNotNull(store.file(m)).path)
                    val seconds = (reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()+999)/1000
                    "%d:%02d".format(seconds/60,seconds%60)
                } finally { reader.release() }
            }.getOrDefault("Duration unavailable")
        }
    }
    val format = if (detailed) DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT) else DateFormat.getDateInstance()
    Note("$duration · ${format.format(Date(m.createdAt))}")
}

@Composable private fun MemoryRow(m: Memory,store: LocalStore,playing: Boolean,play: () -> Unit,
                                  open: () -> Unit,more: Boolean = false) {
    Row(full.padding(vertical = 12.dp),gap(3),center) {
        Round(if (playing) "stop" else "play",if (playing) "Stop ${m.name}" else "Play ${m.name}",play,playing)
        Column(Modifier.weight(1f).heightIn(min = target).clickable(onClick = open),Arrangement.Center) {
            Text(m.name,style = appTypography.titleMedium)
            Metadata(m,store)
        }
        if (more) IconButton(open,Modifier.size(target)) {
            Box(Modifier.semantics { contentDescription = "Options for ${m.name}" }) { Glyph("more") }
        }
    }
    HorizontalDivider(color = Palette.subtle)
}

@Composable private fun ConfirmDelete(all: Boolean,close: () -> Unit,remove: () -> Unit) {
    AlertDialog(onDismissRequest = close,containerColor = Palette.raised,
        title = { Text(if (all) "Delete all voice memories?" else "Delete memory?") },
        text = { Copy(if (all) "All recordings in Voice Jar will be permanently removed." else "This removes the recording from this device.") },
        confirmButton = { TextButton({ remove(); close() }) { Text(if (all) "Delete all" else "Delete",color = Palette.danger) } },
        dismissButton = { Link("Cancel",close) })
}

@Composable private fun VoiceJar(memories: List<Memory>,store: LocalStore,recording: Boolean,controls: @Composable () -> Unit,
    record: () -> Unit,importAudio: () -> Unit,playingId: String?,play: (Memory) -> Unit,rename: (Memory) -> Unit,
    share: (Memory) -> Unit,delete: (Memory) -> Unit) {
    var menu by remember { mutableStateOf<Memory?>(null) }
    var remove by remember { mutableStateOf<Memory?>(null) }
    Heading("Voice Jar")
    if (recording) {
        controls()
        Note("Finish to save this recording on your device.")
        return
    }
    if (androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.25f ||
        androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp <= 320) {
        Column(full,gap(3)) {
            Action("Record",record,icon = "mic")
            Action("Import audio",importAudio,secondary = true,icon = "upload")
        }
    } else PairActions {
        Action("Record",record,Modifier.weight(1f),icon = "mic")
        Action("Import audio",importAudio,Modifier.weight(1f),true,icon = "upload")
    }
    if (memories.isEmpty()) {
        Column(full.padding(vertical = 48.dp),gap(3),Alignment.CenterHorizontally) {
            Wave()
            Text("No memories yet",style = appTypography.titleLarge)
            Note("Recordings and imports stay on this device.")
        }
    } else Column {
        memories.forEach { m -> key(m.id) {
            MemoryRow(m,store,playingId == m.id,{ play(m) },{ menu = m },true)
        } }
    }
    menu?.let { m ->
        Sheet(m.name,{ menu = null }) {
            Metadata(m,store,true)
            Row(full,gap(3),center) {
                val active = playingId == m.id
                Round(if (active) "stop" else "play",if (active) "Stop playback" else "Play",{ play(m) },true)
                Wave()
            }
            Column {
                Item("edit","Rename") { menu = null; rename(m) }
                Item("share","Share") { menu = null; share(m) }
                Item("trash","Delete",danger = true) { menu = null; remove = m }
            }
        }
    }
    remove?.let { m -> ConfirmDelete(false,{ remove = null }) { delete(m) } }
}

@Composable private fun Settings(language: String,onLanguage: (String) -> Unit,assistant: Boolean,
    onAssistant: (Boolean) -> Unit,floating: Boolean,onFloating: (Boolean) -> Unit,familyName: String,
    onName: (String) -> Unit,familyPhone: String,onPhone: (String) -> Unit,pick: () -> Unit,
    save: () -> Unit,granted: Boolean,permission: () -> Unit,clearAudio: () -> Unit) {
    var sheet by remember { mutableStateOf("") }
    Heading("Settings")
    Column {
        Note("Preferences")
        Item("language","Language",if (language == "te") "తెలుగు" else "English") { sheet = "language" }
        Item("wave","Voice assistant","In-app preview",checked = assistant) { onAssistant(!assistant) }
        Item("settings","Floating button","Preference only",checked = floating) { onFloating(!floating) }
    }
    Column {
        Note("Family and permissions")
        Item("user","Trusted contact",familyName.ifBlank { familyPhone.ifBlank { "Add a person" } }) { sheet = "contact" }
        Item("mic","Microphone",if (granted) "Allowed" else "Request access",click = permission)
    }
    Column {
        Note("Privacy and data")
        Item("trash","Delete all voice memories",danger = true) { sheet = "delete" }
        Spacer(Modifier.height(12.dp))
        Note("Recordings stay on this device. Clearing app data or uninstalling Close removes them.")
    }
    when (sheet) {
        "contact" -> Sheet("Trusted contact",{ sheet = "" }) {
            Contact(familyName,onName,familyPhone,onPhone,pick) { save(); sheet = "" }
        }
        "language" -> Sheet("Language",{ sheet = "" }) {
            Note("Menus stay in English for now.")
            Languages(language) { onLanguage(it); sheet = "" }
        }
        "delete" -> ConfirmDelete(true,{ sheet = "" },clearAudio)
    }
}
