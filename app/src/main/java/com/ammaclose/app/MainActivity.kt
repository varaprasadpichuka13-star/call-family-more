package com.ammaclose.app

import android.Manifest
import android.app.TimePickerDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.ContactsContract
import android.media.MediaMetadataRetriever
import androidx.compose.animation.*
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.updateTransition
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.runtime.saveable.rememberSaveable
import android.provider.Settings as AndroidSettings
import android.view.accessibility.AccessibilityManager
import android.accessibilityservice.AccessibilityServiceInfo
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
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
import java.time.Instant
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Date
import java.util.UUID

class MainActivity : ComponentActivity() {
    private var familyHomeRequest by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            splashScreen.setOnExitAnimationListener { splash ->
                if (android.animation.ValueAnimator.areAnimatorsEnabled()) {
                    splash.animate().alpha(0f).setDuration(160)
                        .setInterpolator(android.view.animation.DecelerateInterpolator())
                        .withEndAction { splash.remove() }.start()
                } else splash.remove()
            }
        }
        WindowCompat.getInsetsController(window,window.decorView).apply {
            isAppearanceLightStatusBars = true
            isAppearanceLightNavigationBars = true
        }
        if (intent.action == OPEN_FAMILY_HOME) familyHomeRequest++
        setContent { AmmaTheme { AmmaApp(::GatewayServices, familyHomeRequest) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == OPEN_FAMILY_HOME) familyHomeRequest++
    }
}

private enum class Tab(val label: String) { HOME("Home"), FAMILY("Family"), JAR("Voice Jar"), SETTINGS("Settings"), ACCOUNT("Account"), ASSISTANT("Voice Assistant"), MOSAM("Mosam Check") }

private val bottomTabs = listOf(Tab.HOME to "home", Tab.FAMILY to "user", Tab.JAR to "jar")

@Composable private fun BottomTabs(selected: Tab, navigate: (Tab) -> Unit) {
    val index = bottomTabs.indexOfFirst { it.first == selected }
    if (index < 0) return
    val selection = updateTransition(index, label = "Bottom navigation")
    val position by selection.animateFloat({ tween(240) }, label = "Indicator") { it.toFloat() }
    Column(full.background(Palette.raised).navigationBarsPadding()) {
        HorizontalDivider(color = Palette.border)
        Row(full.selectableGroup().drawBehind {
            val slot = size.width / bottomTabs.size
            val x = (position + 0.5f) * slot
            val midpoint = if (layoutDirection == LayoutDirection.Ltr) x else size.width - x
            val width = 32.dp.toPx()
            val height = 3.dp.toPx()
            drawRoundRect(Palette.primary, Offset(midpoint - width / 2, 0f),
                Size(width, height), CornerRadius(height / 2))
        }) {
            bottomTabs.forEachIndexed { i, (item, icon) ->
                // Use the destination for tint so passing over a tab never selects it.
                val tint by selection.animateColor({ tween(240) }, label = item.label) {
                    if (it == i) Palette.text else Palette.muted
                }
                Column(Modifier.weight(1f).selectable(
                    selected = index == i,
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Tab,
                    onClick = { if (index != i) navigate(item) }
                ).heightIn(min = 60.dp).padding(vertical = 8.dp),
                    Arrangement.Center, Alignment.CenterHorizontally) {
                    Box(Modifier.height(32.dp), Alignment.Center) { Glyph(icon, tint) }
                    Text(item.label, color = tint, style = appTypography.labelSmall, textAlign = TextAlign.Center)
                }
            }
        }
    }
}
private enum class CheckState { INPUT, LOADING, RESULT }
private enum class AssistantState { IDLE, RECORDING, PROCESSING, DONE, ERROR }

@Composable private fun AmmaApp(connect: (String, String) -> CloseServices, familyHomeRequest: Int) {
    val context = LocalContext.current
    val activity = context as ComponentActivity
    val cloud = remember(activity) { androidx.lifecycle.ViewModelProvider(activity)[FamilyModel::class.java] }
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
    var onboarded by rememberSaveable { mutableStateOf(store.onboarded) }
    var step by rememberSaveable { mutableIntStateOf(0) }
    var language by remember { mutableStateOf(store.language) }
    val familyRepository: FamilyRepository = remember { LocalFamilyRepository(context) }
    val familyNotifications = remember { FamilyReminderNotifications(context) }
    var familyNow by remember { mutableStateOf(Instant.now()) }
    var family by remember { mutableStateOf(familyRepository.read(familyNow)) }
    var notificationAllowed by remember { mutableStateOf(!family.reminder.enabled || familyNotifications.allowed()) }
    var familySheet by rememberSaveable { mutableStateOf("") }
    var familyName by rememberSaveable { mutableStateOf("") }
    var familyPhone by rememberSaveable { mutableStateOf("") }
    var contactError by rememberSaveable { mutableStateOf("") }
    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    val drawer = rememberDrawerState(DrawerValue.Closed)
    var history by remember { mutableStateOf(store.saveHistory) }
    var assistantEnabled by remember { mutableStateOf(store.assistantEnabled) }
    var assistantState by remember { mutableStateOf(AssistantState.IDLE) }
    var recordingPurpose by remember { mutableStateOf("") }
    var memories by remember { mutableStateOf(store.memories()) }
    DisposableEffect(store) {
        val unsubscribe = store.observeMemories { memories = store.memories() }
        onDispose { unsubscribe() }
    }
    var playingId by remember { mutableStateOf<String?>(null) }
    val progress = remember(playingId) { Animatable(0f) }
    val animatePlayback = motionEnabled()
    LaunchedEffect(playingId, animatePlayback) {
        if (playingId == null) return@LaunchedEffect
        while (true) {
            val fraction = audio.playbackFraction()
            if (animatePlayback && fraction > progress.value) {
                progress.animateTo(fraction, tween(120, easing = LinearEasing))
            } else {
                progress.snapTo(fraction)
                delay(if (animatePlayback) 120L else 500L)
            }
        }
    }
    val playbackPosition = remember(progress) { { progress.value } }
    var renameTarget by remember { mutableStateOf<Memory?>(null) }
    var renameText by remember { mutableStateOf("") }
    var checkText by remember { mutableStateOf("") }
    var checkState by remember { mutableStateOf(CheckState.INPUT) }
    var checkSource by remember { mutableStateOf("message") }
    var checkResult by remember { mutableStateOf<MosamResult?>(null) }
    var denied by rememberSaveable { mutableStateOf(false) }

    fun message(text: String) { Toast.makeText(context, text, Toast.LENGTH_LONG).show() }
    fun dial(number: String): Boolean {
        return try {
            context.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)))
            true
        } catch (_: ActivityNotFoundException) {
            message("No phone app is available.")
            false
        }
    }
    fun updateFamily(change: (FamilyConnection) -> FamilyConnection) {
        familyNow = Instant.now()
        family = change(familyRepository.read(familyNow))
        familyRepository.save(family)
    }
    fun editFamily() {
        familyName = family.contact?.name.orEmpty()
        familyPhone = family.contact?.phone.orEmpty()
        contactError = ""
        familySheet = "contact"
    }
    fun stopSpeech() {
        speechJob?.cancel()
        if (speechActive) audio.stopPlayback()
        speechActive = false
    }
    fun callFamily(member: Member? = null) {
        stopSpeech()
        val now = Instant.now()
        val saved = familyRepository.read(now)
        val contact = member?.let {
            val phone = it.profile.phone?.takeIf(::validSharedPhone) ?: return
            saved.contact?.takeIf { local -> normalizedFamilyPhone(local.phone) == phone }
                ?: FamilyContact("linked-${it.uid}", it.profile.name, phone, now)
        } ?: saved.contact ?: run { editFamily(); return }
        if (saved.pending != null) {
            family = saved
            return
        }
        val attempt = saved.startCall(now, contact)
        familyRepository.save(attempt)
        if (!dial(normalizedFamilyPhone(contact.phone) ?: contact.phone)) {
            familyRepository.save(saved)
        }
    }
    fun resolveFamilyCall(call: FamilyCall, happened: Boolean) {
        updateFamily { it.resolveCall(call.id, happened) }
        if (happened) familyNotifications.refresh(clearNotification = true)
    }
    fun listen(text: String, starter: Starter? = null) {
        if (speechActive) { stopSpeech(); return }
        if (recordingPurpose.isNotEmpty()) return
        val selected = services
        audio.stopPlayback()
        playingId = null
        speechActive = true
        speechJob = scope.launch {
            try {
                val bytes = if (starter == null) selected.speak(text) else {
                    when (val speech = selected.conversations.synthesize(starter)) {
                        is StarterSpeech.Offline -> {
                            readOffline(context, speech.starter)
                            speechActive = false
                            return@launch
                        }
                        is StarterSpeech.Wav -> speech.bytes
                    }
                }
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
        if (checkState == CheckState.LOADING) { release(); return }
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
        if (recordingPurpose.isEmpty()) return
        val file = audio.finish()
        val purpose = recordingPurpose
        recordingPurpose = ""
        if (file == null) { message("Recording was too short. Try again."); if (purpose == "assistant") { assistantError = "Recording was too short."; assistantState = AssistantState.ERROR }; return }
        when (purpose) {
            "mosam" -> runCheck("voice recording", { it.transcribe(file) }) { file.delete() }
            "assistant" -> {
                val selected = if (onboarded) services else mock
                assistantState = AssistantState.PROCESSING
                assistantJob = scope.launch {
                    try {
                        if (!selected.live) delay(700)
                        val original = selected.transcribe(file)
                        transcript = original
                        if (selected.live) {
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
        if (recordingPurpose == "assistant" || services.live && recordingPurpose == "mosam") {
            delay(29_000)
            finishRecording()
        }
    }
    fun startRecording(purpose: String) {
        if (recordingPurpose.isNotEmpty() || assistantState == AssistantState.PROCESSING) return
        try {
            val file = File(context.cacheDir, "${UUID.randomUUID()}.m4a")
            stopSpeech()
            audio.start(file)
            playingId = null
            recordingPurpose = purpose
            if (purpose == "assistant") assistantState = AssistantState.RECORDING
        } catch (error: Exception) { message("Microphone unavailable: ${error.localizedMessage ?: "try again"}"); if (purpose == "assistant") { assistantError = "Microphone unavailable."; assistantState = AssistantState.ERROR } }
    }
    var grantedMic by remember { mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) }
    DisposableEffect(activity) {
        // Registering on an already resumed Activity immediately replays ON_RESUME.
        // The initial composition has just read the same permissions and family data.
        var returning = activity.lifecycle.currentState != androidx.lifecycle.Lifecycle.State.RESUMED
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) returning = true
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP && tab == Tab.HOME) stopSpeech()
            if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP && recordingPurpose == "assistant") cancelRecording()
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                if (returning) {
                    grantedMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                    familyNow = Instant.now()
                    family = familyRepository.read(familyNow)
                    notificationAllowed = !family.reminder.enabled || familyNotifications.allowed()
                }
                familyNotifications.refresh()
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(Unit) {
        while (true) {
            delay(60_000)
            familyNow = Instant.now()
        }
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        notificationAllowed = familyNotifications.allowed()
        familyNotifications.refresh()
    }
    fun setFamilyReminder(enabled: Boolean) {
        if (enabled) familyNotifications.createChannel()
        updateFamily { it.copy(reminder = it.reminder.copy(enabled = enabled)) }
        notificationAllowed = familyNotifications.allowed()
        familyNotifications.refresh(clearNotification = !enabled)
        if (enabled && android.os.Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
    var pendingRecord by remember { mutableStateOf("") }
    val microphonePermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        grantedMic = granted
        denied = !granted
        if (granted && pendingRecord.isNotBlank()) startRecording(pendingRecord)
        else if (!granted) message("Microphone permission is needed to record audio.")
        pendingRecord = ""
    }
    fun requestRecording(purpose: String) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startRecording(purpose)
        else { pendingRecord = purpose; microphonePermission.launch(Manifest.permission.RECORD_AUDIO) }
    }
    val pickContact = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        result.data?.data?.let { uri ->
            context.contentResolver.query(uri, arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null)?.use { cursor ->
                if (cursor.moveToFirst()) {
                    familyName = cursor.getString(0) ?: ""
                    familyPhone = cursor.getString(1) ?: ""
                    contactError = ""
                }
            }
        }
    }
    fun chooseContact() {
        try {
            pickContact.launch(Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI))
        } catch (_: ActivityNotFoundException) {
            message("No contacts app is available. You can enter the number here.")
        }
    }
    fun saveFamily() {
        contactError = when {
            familyName.isBlank() -> "Enter a name."
            normalizedFamilyPhone(familyPhone) == null -> "Enter a valid phone number."
            else -> ""
        }
        if (contactError.isNotEmpty()) return
        val previousId = family.contact?.id
        updateFamily { it.saveContact(familyName, familyPhone, familyNow) }
        familyNotifications.refresh(clearNotification = family.contact?.id != previousId)
        familySheet = ""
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
    fun previousLesson() {
        cancelRecording()
        resetAssistant()
        step = (step - 1).coerceAtLeast(0)
    }
    BackHandler(enabled = !onboarded && step > 0, onBack = ::previousLesson)
    fun navigate(item: Tab) {
        if (tab != item) {
            if (recordingPurpose.isNotEmpty()) cancelRecording()
            stopSpeech()
            if (tab == Tab.MOSAM && checkState == CheckState.LOADING) {
                mosamJob?.cancel()
                checkState = CheckState.INPUT
            }
            if (tab == Tab.ASSISTANT) resetAssistant()
            if (playingId != null) { audio.stopPlayback(); playingId = null }
        }
        tab = item
    }
    fun goBack() {
        if (recordingPurpose.isNotEmpty()) cancelRecording()
        else navigate(if (tab == Tab.ASSISTANT) Tab.SETTINGS else Tab.HOME)
    }
    LaunchedEffect(familyHomeRequest, onboarded) {
        if (familyHomeRequest > 0 && onboarded) {
            familySheet = ""
            navigate(Tab.HOME)
            if (drawer.isOpen) drawer.close()
        }
    }
    BackHandler(enabled = onboarded && tab != Tab.HOME) { goBack() }
    BackHandler(enabled = onboarded && drawer.isOpen) { scope.launch { drawer.close() } }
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

    if (renameTarget != null) AlertDialog(modifier = Modifier.arrive(), onDismissRequest = ::dismissRename, title = { Text("Rename memory") },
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
        Onboarding(step, language, { language = it; store.language = it },
            grantedMic, denied, assistantState, assistantError, transcript, audio::peak,
            { step = it }, ::previousLesson, { microphonePermission.launch(Manifest.permission.RECORD_AUDIO) },
            { requestRecording("assistant") }, ::cancelRecording, ::finishRecording, ::resetAssistant) {
            resetAssistant()
            store.onboarded = true
            onboarded = true
            tab = Tab.HOME
        }
    } else {
        when (familySheet) {
            "contact" -> Sheet(if (family.contact == null) "Add family contact" else "Edit family contact",
                { familySheet = "" }) {
                Contact(familyName, { familyName = it; contactError = "" }, familyPhone,
                    { familyPhone = it; contactError = "" }, contactError, ::chooseContact, ::saveFamily)
            }
            "activity" -> FamilyActivityDialog(family) { familySheet = "" }
            "reminders" -> Sheet("Call reminders", { familySheet = "" }) {
                Item("phone", "Android notifications", checked = family.reminder.enabled) {
                    setFamilyReminder(!family.reminder.enabled)
                }
                Item("settings", "Preferred time",
                    DateTimeFormatter.ofLocalizedTime(FormatStyle.SHORT).format(family.reminder.time)) {
                    TimePickerDialog(context, { _, hour, minute ->
                        updateFamily { it.copy(reminder = it.reminder.copy(time = LocalTime.of(hour, minute))) }
                        familyNotifications.refresh()
                    }, family.reminder.time.hour, family.reminder.time.minute,
                        android.text.format.DateFormat.is24HourFormat(context)).show()
                }
                Note("Sideby can remind you around this time after 3 days without a confirmed call.")
                if (family.contact == null) Note("Add a family contact to start reminders.")
                if (family.reminder.enabled && !notificationAllowed) {
                    Note("Android notifications are blocked.")
                    Action("Open notification settings", {
                        context.startActivity(familyNotifications.settingsIntent())
                    }, secondary = true)
                }
            }
        }
        family.pending?.let { call ->
            AlertDialog(
                modifier = Modifier.arrive(),
                onDismissRequest = {},
                title = { Text("Did you speak with ${call.name}?") },
                text = { Note("Confirm the call to add it to your activity.") },
                confirmButton = { TextButton({ resolveFamilyCall(call, true) }) { Text("Yes, we spoke") } },
                dismissButton = { TextButton({ resolveFamilyCall(call, false) }) { Text("No") } }
            )
        }
        ModalNavigationDrawer(drawerState = drawer, gesturesEnabled = tab == Tab.HOME,
            drawerContent = {
                ModalDrawerSheet(drawerContainerColor = Palette.raised) {
                    Column(full.graphicsLayer {
                        val offset = drawer.currentOffset
                        if (offset.isFinite() && size.width > 0) {
                            val closed = (-offset / size.width).coerceIn(0f, 1f)
                            translationX = closed * 14.dp.toPx()
                            alpha = 1f - .35f * closed
                        }
                    }.padding(gutter), gap(2)) {
                        Heading("Sideby")
                        fun open(destination: Tab) {
                            navigate(destination)
                            scope.launch { drawer.close() }
                        }
                        Item("user", "Account", if (cloud.email == null) "Guest" else "Signed in") { open(Tab.ACCOUNT) }
                        Item("settings", "Settings") { open(Tab.SETTINGS) }
                    }
                }
            }) {
            Scaffold(containerColor = Palette.background, bottomBar = {
                BottomTabs(tab, ::navigate)
            }) { padding ->
                val previousTab = remember { mutableStateOf(tab) }
                val direction = remember(tab) { tab.ordinal.compareTo(previousTab.value.ordinal) }
                SideEffect { previousTab.value = tab }
                key(tab, if (tab == Tab.MOSAM) checkState else null) {
                    val content = Modifier.fillMaxSize().padding(padding).imePadding()
                        .arrive(distance = if (direction == 0) 8.dp else (16 * direction).dp, horizontal = direction != 0)
                    Column((if (tab == Tab.JAR) content else content.verticalScroll(rememberScrollState()))
                        .padding(horizontal = gutter, vertical = 12.dp), gap(3)) {
                        val controls: @Composable () -> Unit = { Recording(audio::peak, ::cancelRecording, ::finishRecording) }
                        when (tab) {
                            Tab.HOME -> {
                                PageTitle("Sideby", "menu", "Open menu") { scope.launch { drawer.open() } }
                                FamilyConnectionCard(family, familyNow, {
                                    if (recordingPurpose.isNotEmpty()) cancelRecording()
                                    callFamily()
                                }, ::editFamily, { familySheet = "activity" }, { familySheet = "reminders" })
                                DailyConversation(store, services.conversations, familyNow, language,
                                    speechActive, { listen(it.text, it) }, ::stopSpeech, {
                                        if (recordingPurpose.isNotEmpty()) cancelRecording()
                                        callFamily()
                                    })
                                Column(full.animateContentSize(tween(TRAVEL))) {
                                    Item("wave", "Voice Assistant", checked = assistantEnabled) {
                                        assistantEnabled = !assistantEnabled
                                        store.assistantEnabled = assistantEnabled
                                        resetAssistant()
                                    }
                                    if (assistantEnabled) Column(full.arrive()) { VoiceSetup(history = history) }
                                }
                                Column {
                                    Row(full,verticalAlignment = center) {
                                        Text("Recent Memories",Modifier.weight(1f),style = appTypography.titleLarge)
                                        Link("View all") { navigate(Tab.JAR) }
                                    }
                                    if (memories.isEmpty()) Note("No voice memories yet.")
                                    val recent = remember(memories) { memories.recentMemories() }
                                    LaunchedEffect(recent, playingId) {
                                        if (playingId != null && recent.none { it.id == playingId }) {
                                            audio.stopPlayback()
                                            playingId = null
                                        }
                                    }
                                    recent.forEach { m ->
                                        key(m.id) { MemoryRow(m,store,playingId == m.id,playbackPosition,{ play(m) },{ navigate(Tab.JAR) }) }
                                    }
                                }
                            }
                            Tab.FAMILY -> {
                                Heading("Family")
                                CloudFamily(cloud, activity, false, language, family.contact,
                                    { navigate(Tab.ACCOUNT) }, ::callFamily)
                            }
                            Tab.MOSAM -> Mosam(checkText,{ checkText = it },checkState,checkSource,checkResult,
                                recordingPurpose == "mosam",controls,{ requestRecording("mosam") },{
                                    val input = checkText
                                    runCheck("pasted message", { input })
                                },{ stopSpeech(); checkState = CheckState.INPUT; checkText = "" },
                                { stopSpeech(); callFamily() },{ stopSpeech(); dial("1930") }, {
                                    checkResult?.let { listen(it.warningTelugu + " " + it.explanation) }
                                }, services.live, speechActive)
                            Tab.JAR -> VoiceJar(memories, store, history, playingId, playbackPosition, ::play,
                                { renameTarget = it; renameText = it.name },::share,{
                                    if (playingId == it.id) { audio.stopPlayback(); playingId = null }
                                    store.delete(it.id); memories = store.memories()
                                })
                            Tab.ACCOUNT -> {
                                PageTitle("Account", "back", "Back", ::goBack)
                                CloudFamily(cloud, activity, true, language, family.contact,
                                    { navigate(Tab.FAMILY) }, ::callFamily)
                            }
                            Tab.SETTINGS -> {
                                PageTitle("Settings", "back", "Back", ::goBack)
                                Settings(language, { language = it; store.language = it }, assistantEnabled,
                                    { navigate(Tab.ASSISTANT) }, family.contact?.label.orEmpty(),
                                    ::editFamily, { familySheet = "reminders" }, grantedMic,
                                    { microphonePermission.launch(Manifest.permission.RECORD_AUDIO) },
                                    history, { history = it; store.saveHistory = it }) {
                                    audio.stopPlayback()
                                    playingId = null
                                    store.clearAudio()
                                    message("Voice Jar recordings deleted")
                                }
                            }
                            Tab.ASSISTANT -> {
                                PageTitle("Voice Assistant", "back", "Back", ::goBack)
                                Item("wave", "Voice Assistant", checked = assistantEnabled) {
                                    if (recordingPurpose.isNotEmpty()) cancelRecording()
                                    assistantEnabled = !assistantEnabled
                                    store.assistantEnabled = assistantEnabled
                                    resetAssistant()
                                }
                                Column(full.animateContentSize(tween(TRAVEL)).arrive(assistantState, initial = false), gap(3)) {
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
                                                Copy(transcript.ifBlank { "Speech playback is simulated." })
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
                                if (assistantState == AssistantState.IDLE) Column {
                                    Item("mic", "Practice voice typing", "Replay the tour or try the mic") {
                                        audio.stopPlayback()
                                        playingId = null
                                        resetAssistant()
                                        step = 0
                                        onboarded = false
                                    }
                                    Note("Voice services • Preview mode")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun PageTitle(title: String, icon: String, description: String, click: () -> Unit) {
    Row(full, gap(2), center) {
        IconButton(click, Modifier.size(target).semantics { contentDescription = description }) { Glyph(icon) }
        Heading(title)
    }
}

@Composable private fun GatewayDialog(
    live: Boolean, dismiss: () -> Unit, connect: (String, String) -> Boolean, disconnect: () -> Unit
) {
    var address by remember { mutableStateOf("") }
    var session by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }
    AlertDialog(modifier = Modifier.arrive(), onDismissRequest = dismiss, title = { Text("Voice services") }, text = {
        Column(verticalArrangement = gap(3)) {
            if (live) Note("Gateway mode is active for this session.")
            else {
                Note("Use an HTTPS gateway and a temporary session issued by its operator. Selected voice and text requests leave this device.")
                TextEntry(address, { address = it }, "Gateway HTTPS address")
                OutlinedTextField(session, { session = it }, label = { Text("Gateway session") },
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Password),
                    visualTransformation = PasswordVisualTransformation(), singleLine = true)
                if (invalid) Note("Enter an HTTPS origin and a valid gateway session.")
            }
        }
    }, confirmButton = {
        if (live) TextButton(onClick = disconnect) { Text("Use preview mode") }
        else TextButton(onClick = { invalid = !connect(address, session.trim()) },
            enabled = address.isNotBlank() && session.isNotBlank()) { Text("Use gateway") }
    }, dismissButton = { TextButton(onClick = dismiss) { Text("Dismiss") } })
}

@Composable private fun Languages(language: String, change: (String) -> Unit) {
    Column {
        Item("","తెలుగు",selected = language == "te") { change("te") }
        Item("","English",selected = language == "en") { change("en") }
    }
}

@Composable private fun Contact(name: String, onName: (String) -> Unit, phone: String, onPhone: (String) -> Unit,
                                error: String, pick: () -> Unit, save: () -> Unit) {
    Column(full,gap(3)) {
        TextEntry(name,onName,"Name")
        TextEntry(phone,onPhone,"Phone number", keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
            keyboardType = androidx.compose.ui.text.input.KeyboardType.Phone))
        if (error.isNotEmpty()) Text(error, color = Palette.danger, style = appTypography.bodyMedium)
        Action("Choose from contacts",pick,secondary = true,icon = "user")
        Action("Save contact",save)
    }
}

@Composable private fun VoiceSetup(label: String = "Floating Mic", history: Boolean, showHint: Boolean = true) {
    if (android.os.Build.VERSION.SDK_INT < 33) {
        Note("Floating mic needs Android 13 or newer.")
        return
    }
    val context = LocalContext.current
    val manager = context.getSystemService(AccessibilityManager::class.java)
    val owner = context as ComponentActivity
    fun enabled() = manager.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        .any { it.resolveInfo.serviceInfo.packageName == context.packageName }
    var available by remember { mutableStateOf(enabled()) }
    var explain by remember { mutableStateOf(false) }
    DisposableEffect(owner) {
        var returning = owner.lifecycle.currentState != androidx.lifecycle.Lifecycle.State.RESUMED
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_PAUSE) returning = true
            if (returning && event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) available = enabled()
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    Item("mic", label, if (available) "Accessibility enabled" else "Set up above your keyboard") {
        explain = true
    }
    if (showHint) Note(if (history) "Demo drafts use sample text. Finished recordings are saved in Voice Jar."
        else "Demo drafts use sample text. Voice history is off.")
    if (explain) AlertDialog(modifier = Modifier.arrive(), onDismissRequest = { explain = false },
        title = { Text("Floating mic") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), gap(3)) {
                Copy("In Accessibility, open Downloaded apps and choose Sideby floating mic.")
                Note("Android grants access to screen content and control. Sideby uses window positions and editor details to show the mic and insert a draft. It doesn’t read chat history.")
                Note(if (history) "Finished recordings stay in Voice Jar. You can turn off voice history in Settings." else "Voice history is off.")
                Note("Tap the mic to record locally. Tap ✓ to insert sample text. Only you can send it.")
            }
        },
        confirmButton = {
            TextButton(onClick = {
                explain = false
                runCatching { context.startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS)) }
                    .onFailure { Toast.makeText(context, "Open Android Accessibility settings", Toast.LENGTH_LONG).show() }
            }) { Text("Open Accessibility") }
        },
        dismissButton = { TextButton(onClick = { explain = false }) { Text("Cancel") } })
}

@Composable private fun Onboarding(
    step: Int, language: String, change: (String) -> Unit, granted: Boolean, denied: Boolean,
    state: AssistantState, error: String, transcript: String, peak: () -> Int,
    next: (Int) -> Unit, back: () -> Unit, permission: () -> Unit, start: () -> Unit,
    cancel: () -> Unit, finish: () -> Unit, reset: () -> Unit, open: () -> Unit
) {
    val context = LocalContext.current
    val practice = Lesson.entries.size
    val page = step.coerceIn(0, practice)
    val previous = remember { mutableIntStateOf(page) }
    val direction = remember(page) { if (page < previous.intValue) -1 else 1 }
    SideEffect { previous.intValue = page }
    Box(Modifier.fillMaxSize().background(Palette.background).safeDrawingPadding()) {
        key(page) {
            Column(Modifier.fillMaxSize().arrive(distance = (16 * direction).dp, horizontal = true)
                .verticalScroll(rememberScrollState()).padding(gutter), gap(3)) {
                Row(full.heightIn(min = target), gap(2), center) {
                    if (page > 0) Round("back", "Back", back)
                    Text("Sideby", Modifier.weight(1f), style = appTypography.titleLarge)
                    Note("${page + 1} of ${practice + 1}")
                    if (page < practice) Link("Skip tour") { next(practice) }
                }
                if (page < practice) {
                    LessonCard(Lesson.entries[page], language)
                    Spacer(Modifier.weight(1f))
                    if (page == 0) {
                        Note("Preferred language")
                        Languages(language, change)
                    }
                    Action(if (page == practice - 1) "Try voice typing" else "Next", { next(page + 1) })
                    return@Column
                }
                Heading("Try voice typing")
                Copy("The mic records your voice on this phone. The draft uses sample text.")
                Spacer(Modifier.weight(1f))
                val mode = if (granted) state else null
                Box(full.animateContentSize(tween(TRAVEL)).arrive(mode, initial = false)) {
                    Column(full, gap(3), Alignment.CenterHorizontally) {
                        when (mode) {
                            null -> {
                                Action(if (denied) "Try permission again" else "Allow microphone", permission, icon = "mic")
                                if (denied) Link("Open app permissions") {
                                    context.startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                        Uri.parse("package:${context.packageName}")))
                                }
                            }
                            AssistantState.RECORDING -> Recording(peak, cancel, finish)
                            AssistantState.PROCESSING -> {
                                Loading("Processing sample…")
                                Link("Cancel", reset)
                            }
                            AssistantState.DONE -> {
                                var draft by remember { mutableStateOf(transcript) }
                                TextEntry(draft, { draft = it }, "Practice draft")
                                Note("Review or edit. Nothing is sent.")
                                Link("Try again", reset)
                            }
                            else -> {
                                if (mode == AssistantState.ERROR) Text(error, color = Palette.danger)
                                Action(if (mode == AssistantState.ERROR) "Retry" else "Tap to speak", start, icon = "mic")
                            }
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                if (state != AssistantState.RECORDING && state != AssistantState.PROCESSING) {
                    if (state == AssistantState.DONE) Action("Open Sideby", open)
                    else Link("Set up later", open)
                }
            }
        }
    }
}

@Composable private fun Loading(label: String) {
    Row(full.semantics { liveRegion = LiveRegionMode.Polite },gap(3),center) {
        Busy()
        Note(label)
    }
}

@Suppress("DEPRECATION")
@Composable private fun Mosam(text: String,onText: (String) -> Unit,state: CheckState,source: String,result: MosamResult?,
    recording: Boolean,controls: @Composable () -> Unit,record: () -> Unit,check: () -> Unit,another: () -> Unit,
    family: () -> Unit,helpline: () -> Unit,listen: () -> Unit,live: Boolean,speaking: Boolean) {
    Heading("Mosam Check")
    Column(full.animateContentSize(tween(TRAVEL)).arrive(recording, initial = false), gap(3)) {
        when (state) {
            CheckState.INPUT -> {
                Note(if (live) "Checking sends your message or audio to the gateway and Sarvam. Sideby can’t verify safety."
                    else "Demo only. Sideby can’t verify whether a message is safe.")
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
                Note("Sideby can’t confirm that a message is safe.")
                Column(full,gap(3)) {
                    Action("Call Family",family,icon = "phone")
                    Action("Call 1930",helpline,secondary = true,icon = "phone")
                    PairActions { Box(Modifier.weight(1f)) { Link(if (speaking) "Stop speech" else "Listen again",listen) }; Box(Modifier.weight(1f)) { Link("Check another",another) } }
                }
            }
        }
    }
}

// Recordings have immutable files. A rename, filter or tab switch needs no new decoder.
private val durations = android.util.LruCache<String, String>(64)

@Composable private fun Metadata(m: Memory, store: LocalStore, detailed: Boolean = false) {
    val duration by produceState(durations.get(m.id) ?: "…", m.id) {
        if (value != "…") return@produceState
        value = withContext(Dispatchers.IO) {
            runCatching {
                val reader = MediaMetadataRetriever()
                try {
                    reader.setDataSource(requireNotNull(store.file(m)).path)
                    val seconds = (reader.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong()+999)/1000
                    "%d:%02d".format(seconds/60,seconds%60).also { durations.put(m.id, it) }
                } finally { reader.release() }
            }.getOrDefault("Duration unavailable")
        }
    }
    val format = if (detailed) DateFormat.getDateTimeInstance(DateFormat.MEDIUM,DateFormat.SHORT) else DateFormat.getDateInstance()
    Note("$duration · ${format.format(Date(m.createdAt))}")
}

@Composable private fun PlaybackButton(playing: Boolean, position: () -> Float, name: String, play: () -> Unit) {
    Box(Modifier.drawWithContent {
        drawContent()
        if (playing) {
            val inset = 3.dp.toPx()
            drawArc(Color.White, -90f, 360f * position(), false, Offset(inset, inset),
                Size(size.width - 2 * inset, size.height - 2 * inset),
                style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        }
    }) {
        Round(if (playing) "stop" else "play", if (playing) "Stop $name" else "Play $name", play, playing)
    }
}

@Composable private fun MemoryRow(m: Memory,store: LocalStore,playing: Boolean,position: () -> Float,play: () -> Unit,
                                  open: () -> Unit,more: Boolean = false) {
    Row(full.padding(vertical = 6.dp),verticalAlignment = center) {
        PlaybackButton(playing, position, m.name, play)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).heightIn(min = target).clickable(onClick = open),Arrangement.Center) {
            Text(m.name,style = appTypography.titleMedium, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            Metadata(m,store)
        }
        IconToggleButton(m.favourite, { store.toggleFavourite(m.id) },
            Modifier.size(target).semantics { contentDescription = "Favourite ${m.name}" }) {
            val fill by animateFloatAsState(if (m.favourite) 1f else 0f, tween(TRAVEL), label = "Heart")
            Box(Modifier.graphicsLayer {
                val sizeFactor = 1f + .48f * fill * (1f - fill)
                scaleX = sizeFactor
                scaleY = sizeFactor
            }) { Glyph("heart", Palette.text, 22.dp, fill) }
        }
        if (more) IconButton(open,Modifier.size(target)) {
            Box(Modifier.semantics { contentDescription = "Options for ${m.name}" }) { Glyph("more") }
        }
    }
    HorizontalDivider(color = Palette.subtle)
}

@Composable private fun ConfirmDelete(all: Boolean,close: () -> Unit,remove: () -> Unit) {
    AlertDialog(modifier = Modifier.arrive(), onDismissRequest = close,containerColor = Palette.raised,
        title = { Text(if (all) "Delete all voice memories?" else "Delete memory?") },
        text = { Copy(if (all) "All recordings in Voice Jar will be permanently removed." else "This removes the recording from this device.") },
        confirmButton = { TextButton({ remove(); close() }) { Text(if (all) "Delete all" else "Delete",color = Palette.danger) } },
        dismissButton = { Link("Cancel",close) })
}

@Composable private fun JarFilters(favourites: Boolean, change: (Boolean) -> Unit) {
    val selection = updateTransition(favourites, label = "Jar filter")
    val position by selection.animateFloat({ tween(TRAVEL) }, label = "Selection") { if (it) 1f else 0f }
    Row(Modifier.width(IntrinsicSize.Max).selectableGroup().drawBehind {
        val width = size.width / 2
        val offset = if (layoutDirection == LayoutDirection.Ltr) position else 1f - position
        val radius = CornerRadius(size.height / 2)
        drawRoundRect(Palette.subtle, cornerRadius = radius)
        drawRoundRect(Palette.primary, Offset(width * offset, 0f), Size(width, size.height), radius)
    }) {
        listOf("All", "Favourites").forEachIndexed { index, title ->
            val filter = index == 1
            val tint by selection.animateColor({ tween(TRAVEL) }, label = title) {
                if (it == filter) Palette.onPrimary else Palette.text
            }
            Box(Modifier.weight(1f).selectable(selected = favourites == filter, role = Role.Tab,
                interactionSource = remember { MutableInteractionSource() }, indication = null,
                onClick = { change(filter) }).heightIn(min = target).padding(horizontal = 14.dp), Alignment.Center) {
                Text(title, color = tint, style = appTypography.labelLarge, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable private fun VoiceJar(memories: List<Memory>,store: LocalStore,history: Boolean,
    playingId: String?,position: () -> Float,play: (Memory) -> Unit,rename: (Memory) -> Unit,
    share: (Memory) -> Unit,delete: (Memory) -> Unit) {
    var menu by remember { mutableStateOf<Memory?>(null) }
    var remove by remember { mutableStateOf<Memory?>(null) }
    var favouritesOnly by rememberSaveable { mutableStateOf(false) }
    val visible = remember(memories, favouritesOnly) { memories.inJar(favouritesOnly) }
    LaunchedEffect(visible, playingId) {
        if (playingId != null && visible.none { it.id == playingId }) {
            memories.find { it.id == playingId }?.let(play)
        }
    }
    Heading("Voice Jar")
    JarFilters(favouritesOnly) { favouritesOnly = it }
    LazyColumn(full) {
        if (visible.isEmpty()) item(key = "empty-$favouritesOnly") {
            Column(full.animateItem(fadeInSpec = tween(RESPONSE, 90), fadeOutSpec = tween(90)), gap(3)) {
                if (favouritesOnly) {
                    Text("No favourites yet", style = appTypography.titleLarge)
                    Note("Tap the heart beside a recording in All to keep it here.")
                } else {
                    Text("No recordings yet", style = appTypography.titleLarge)
                    Note(if (history) "Finish a recording with the floating mic to save it here."
                        else "Voice history is off. Turn it on in Settings to save recordings.")
                }
            }
        }
        items(visible, key = { it.id }) { m ->
            Column(full.animateItem(tween(RESPONSE), tween(TRAVEL), tween(100))) {
                MemoryRow(m, store, playingId == m.id, position, { play(m) }, { menu = m }, true)
            }
        }
    }
    menu?.let { m ->
        Sheet(m.name,{ menu = null }) {
            Metadata(m,store,true)
            Row(full,gap(3),center) {
                val active = playingId == m.id
                PlaybackButton(active, position, m.name) { play(m) }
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
    openAssistant: () -> Unit, familyName: String, editFamily: () -> Unit, openReminders: () -> Unit,
    granted: Boolean, permission: () -> Unit, history: Boolean,
    onHistory: (Boolean) -> Unit, clearAudio: () -> Unit) {
    var sheet by rememberSaveable { mutableStateOf("") }
    val context = LocalContext.current
    val version = remember {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }
    Column {
        Note("Preferences")
        Item("language", "Language", if (language == "te") "తెలుగు" else "English") { sheet = "language" }
        Item("wave", "Voice Assistant", if (assistant) "On" else "Off", click = openAssistant)
        VoiceSetup("Floating Assistant", history, showHint = false)
    }
    Column {
        Note("Family")
        Item("user", "Trusted family contact", familyName.ifBlank { "Add a person" }, click = editFamily)
        Item("phone", "Call reminders", click = openReminders)
    }
    Column {
        Note("Privacy and permissions")
        Item("mic", "Microphone and permissions") { sheet = "permissions" }
        Item("jar", "Voice history", if (history) "On" else "Off") { sheet = "history" }
        Item("trash", "Delete voice history", danger = true) { sheet = "delete" }
    }
    Column {
        Note("About")
        Item("home", "About Sideby") { sheet = "about" }
        Row(full.heightIn(min = target), verticalAlignment = center) {
            Text("App version", Modifier.weight(1f), style = appTypography.titleMedium)
            Note(version)
        }
    }
    when (sheet) {
        "about" -> Sheet("About Sideby", { sheet = "" }) {
            Copy("Sideby helps you draft messages, keep voice notes and connect with family.")
            Note("Floating voice typing uses sample text.")
        }
        "permissions" -> Sheet("Microphone and permissions", { sheet = "" }) {
            Item("mic", "Microphone", if (granted) "Allowed" else "Request access") {
                if (granted) context.startActivity(Intent(AndroidSettings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}"))) else permission()
            }
            VoiceSetup("Accessibility", history, showHint = false)
            Note("The floating mic needs microphone and accessibility access.")
        }
        "history" -> Sheet("Voice history", { sheet = "" }) {
            Item("jar", "Save floating mic recordings", checked = history) { onHistory(!history) }
            Note("Finished recordings stay private on this device unless you share them. Turning history off keeps existing recordings.")
            Note("Cancelled recordings and practice audio are never added to Voice Jar.")
        }
        "language" -> Sheet("Language",{ sheet = "" }) {
            Note("Menus stay in English for now.")
            Languages(language) { onLanguage(it); sheet = "" }
        }
        "delete" -> ConfirmDelete(true,{ sheet = "" },clearAudio)
    }
}
