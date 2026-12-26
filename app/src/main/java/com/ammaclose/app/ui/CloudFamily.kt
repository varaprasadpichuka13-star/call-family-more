package com.ammaclose.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.os.PersistableBundle
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.ammaclose.app.data.*
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private fun Instant.local() = DateTimeFormatter.ofPattern("d MMM, h:mm a")
    .withZone(ZoneId.systemDefault()).format(this)

@Composable
internal fun CloudFamily(model: FamilyModel, owner: LifecycleOwner, account: Boolean,
    language: String, local: FamilyContact?, switchScreen: () -> Unit,
    call: (Member?) -> Unit) {
    var now by remember { mutableStateOf(Instant.now()) }
    LaunchedEffect(owner, account) {
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            while (model.busy) delay(150)
            model.refresh()
            while (true) {
                delay(1000)
                now = Instant.now()
                model.checkNetwork()
            }
        }
    }
    val fresh = model.online && now < model.updated.plusSeconds(60)
    val page = model.page
    val email = model.email
    if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    if (model.message.isNotBlank()) Text(model.message, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
    if (email == null) {
        Guest(model)
        return
    }
    if (!model.online) Note("Offline • Availability unknown. Reconnect and refresh.")
    else if (page != null && !fresh) Note("Out of date • Refresh to see availability.")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Link(if (account) "Open Family" else "Account", switchScreen)
        Link("Refresh") { model.refresh() }
    }
    if (account || page?.profile == null) {
        Copy(email)
        if (page != null) ProfileForm(page.profile, model, language)
        Action("Sign out", model::logout, secondary = true, enabled = !model.busy)
        return
    }
    Note("Signed in as ${page.profile.name}")
    if (page.members.isEmpty()) {
        Copy("Connect with someone you trust")
        Note("Invite them or paste their code. Your saved contact and recordings stay on this phone.")
    }
    page.members.forEach { member ->
        key(member.link) {
            MemberPanel(member, model, now, fresh, local, call)
        }
    }
    HorizontalDivider()
    Invitations(model, now)
}

@Composable
private fun Field(label: String, value: String, type: KeyboardType, change: (String) -> Unit) {
    OutlinedTextField(value, change, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(label) }, shape = fieldShape,
        keyboardOptions = KeyboardOptions(keyboardType = type, autoCorrectEnabled = false),
        visualTransformation = if (type == KeyboardType.Password) PasswordVisualTransformation()
            else VisualTransformation.None)
}

@Composable
private fun Guest(model: FamilyModel) {
    var signup by remember(model.pending) { mutableStateOf(false) }
    var email by remember(model.pending) { mutableStateOf(model.pending) }
    var password by remember { mutableStateOf("") }
    Copy("Guest")
    Note("Sign in to connect with family. Calls, reminders and Voice Jar work without an account.")
    if (model.pending.isNotBlank()) Note("Open the link in your email, then return here to sign in.")
    Field("Email", email, KeyboardType.Email) { email = it }
    Field("Password", password, KeyboardType.Password) { password = it }
    if (signup) Note("Use at least 6 characters. Confirm your email before signing in.")
    Action(if (signup) "Create account" else "Sign in", {
        model.login(email, password, signup)
        password = ""
    }, enabled = !model.busy && email.contains('@') && password.length >= (if (signup) 6 else 1))
    Link(if (signup) "Already registered? Sign in" else "Create an account") { signup = !signup }
    if (email.contains('@') && !signup) Link("Resend verification email") { model.resend(email) }
}

@Composable
private fun ProfileForm(profile: Profile?, model: FamilyModel, language: String) {
    var name by remember(profile) { mutableStateOf(profile?.name.orEmpty()) }
    var phone by remember(profile) { mutableStateOf(profile?.phone.orEmpty()) }
    var sharing by remember(profile) { mutableStateOf(profile?.phone != null) }
    Note("Your linked family will see your display name.")
    Field("Display name", name, KeyboardType.Text) { name = it.take(80) }
    Item("phone", "Share my number", "With all linked family members", checked = sharing) { sharing = !sharing }
    if (sharing) Field("Your number with country code (+91…)", phone, KeyboardType.Phone) { phone = it }
    else if (profile?.phone != null) Note("Save to remove your number from Family.")
    Action("Save profile", { model.save(Profile(name.trim(), phone.trim().takeIf { sharing }), language) },
        enabled = !model.busy && name.isNotBlank() && (!sharing || validSharedPhone(phone.trim())))
}

@Composable
private fun Invitations(model: FamilyModel, now: Instant) {
    val clipboard = LocalContext.current.getSystemService(ClipboardManager::class.java)
    var input by remember(model.page?.members?.map { it.link }) { mutableStateOf("") }
    val invite = model.invitation?.takeIf { now < it.until }
    Note("One use • Valid for 24 hours. A new code replaces the previous one.")
    if (invite != null) {
        Note("Created code expires ${invite.until.local()} unless used.")
        Action("Copy invitation code", {
            val clip = ClipData.newPlainText("Sideby invitation", invite.code)
            clip.description.extras = PersistableBundle().apply {
                putBoolean("android.content.extra.IS_SENSITIVE", true)
            }
            clipboard.setPrimaryClip(clip)
        })
    }
    Action(if (invite == null) "Create invitation" else "Replace invitation", model::invite,
        secondary = invite != null, enabled = !model.busy)
    Link("Revoke active invitation", model::revoke)
    Field("Paste invitation code", input, KeyboardType.Password) { input = it.trim() }
    if (input.isNotEmpty() && !validInvite(input)) Note("Use the full 32-character code. • కోడ్ చెల్లదు.")
    Action("Join family", { model.join(input) }, secondary = true,
        enabled = !model.busy && validInvite(input))
}

@Composable
private fun MemberPanel(member: Member, model: FamilyModel, now: Instant, fresh: Boolean,
                        local: FamilyContact?, call: (Member?) -> Unit) {
    var choosing by remember { mutableStateOf(false) }
    var disconnect by remember { mutableStateOf(false) }
    val name = member.profile.name
    HorizontalDivider()
    Text(name, style = appTypography.titleLarge)
    Note(if (available(member.theirs, now, fresh)) "Available now • until ${member.theirs!!.local()}"
        else "Availability unknown")
    member.requests.forEach { request ->
        val status = request.state(now)
        Copy(if (request.incoming) "$name requested a call • $status" else "Your call request • $status")
        if (status == "pending") {
            Note("Expires ${request.expires.local()}")
            if (request.incoming) PairActions {
                Action("Accept", { model.respond(request, "accepted") }, Modifier.weight(1f), enabled = !model.busy)
                Action("Decline", { model.respond(request, "declined") }, Modifier.weight(1f), true, !model.busy)
            } else Link("Cancel request") { model.respond(request, "cancelled") }
        }
    }
    if (member.requests.none { !it.incoming && it.state(now) == "pending" })
        Action("Request a call", { model.request(member.link) }, enabled = !model.busy)
    if (member.profile.phone != null)
        Item("phone", "Call $name", member.profile.phone) { call(member) }
    Item("phone", if (local == null) "Choose a local contact" else "Call saved contact",
        local?.label.orEmpty()) { call(null) }
    if (available(member.mine, now, fresh)) Note("You’re sharing until ${member.mine!!.local()}")
    Link("Share my availability") { choosing = true }
    if (!fresh || available(member.mine, now, true))
        Link("Stop sharing") { model.share(member.link, 0) }
    Link("Disconnect") { disconnect = true }
    if (choosing) Sheet("Available to $name", { choosing = false }) {
        for (minutes in listOf(15, 30, 60, 120)) {
            Item("", "$minutes minutes") {
                choosing = false
                model.share(member.link, minutes)
            }
        }
    }
    if (disconnect) AlertDialog(onDismissRequest = { disconnect = false },
        title = { Text("Disconnect from $name?") },
        text = { Note("This removes shared availability and requests for both of you. Local call history stays.") },
        confirmButton = { TextButton({ disconnect = false; model.unlink(member.link) }) { Text("Disconnect") } },
        dismissButton = { TextButton({ disconnect = false }) { Text("Keep connected") } })
}
