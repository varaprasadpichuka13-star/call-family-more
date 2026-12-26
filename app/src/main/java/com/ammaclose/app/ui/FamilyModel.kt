package com.ammaclose.app.ui

import android.app.Application
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ammaclose.app.data.*
import kotlinx.coroutines.*
import org.json.JSONArray
import java.time.Instant

internal class FamilyModel(app: Application) : AndroidViewModel(app) {
    private val api = FamilyApi(app)
    private val network = app.getSystemService(ConnectivityManager::class.java)
    var busy by mutableStateOf(false)
        private set
    var email by mutableStateOf<String?>(null)
        private set
    var page by mutableStateOf<FamilyPage?>(null)
        private set
    var invitation by mutableStateOf<Invitation?>(null)
        private set
    var pending by mutableStateOf("")
        private set
    var message by mutableStateOf("")
        private set
    var updated by mutableStateOf(Instant.EPOCH)
        private set
    var online by mutableStateOf(false)
        private set

    init { runTask(reload = false) { withContext(Dispatchers.IO) { api.restore() } } }

    fun checkNetwork() {
        online = network.getNetworkCapabilities(network.activeNetwork)
            ?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true
        if (!online) updated = Instant.EPOCH
    }

    private fun runTask(reload: Boolean = true, task: suspend () -> Unit) {
        if (busy) return
        busy = true
        message = ""
        viewModelScope.launch {
            try {
                task()
                if (reload && api.email != null) {
                    val started = Instant.now()
                    page = withContext(Dispatchers.IO) { api.load() }
                    updated = started
                    checkNetwork()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                updated = Instant.EPOCH
                message = when {
                    e is java.io.IOException -> "Connection lost. Refresh to check changes. • మళ్లీ ప్రయత్నించండి."
                    e !is FamilyFailure -> "Couldn’t load Family. Try again. • మళ్లీ ప్రయత్నించండి."
                    e.reason == "expired" || e.reason == "restore" -> "Sign in again. • మళ్లీ లాగిన్ చేయండి."
                    e.reason == "email_not_confirmed" -> "Confirm your email first. • ఈమెయిల్ నిర్ధారించండి."
                    e.reason == "invalid_credentials" -> "Check email and password. • ఈమెయిల్, పాస్‌వర్డ్ చూడండి."
                    e.reason == "weak_password" -> "Choose a stronger password. • బలమైన పాస్‌వర్డ్ ఎంచుకోండి."
                    e.reason.contains("invitation") -> "Invalid, used, expired or your own code. • కోడ్ చెల్లదు."
                    e.reason.startsWith("Please wait") -> "Wait 5 minutes after a response. • ఐదు నిమిషాలు ఆగండి."
                    e.status == 429 -> "Too many attempts. Try later. • కొంతసేపు ఆగండి."
                    e.status == 403 -> "Link or request unavailable. Refresh. • మళ్లీ ప్రయత్నించండి."
                    else -> "Check your details and try again. • వివరాలు తనిఖీ చేయండి."
                }
            } finally {
                email = api.email
                if (email == null) {
                    page = null
                    invitation = null
                }
                busy = false
            }
        }
    }

    fun refresh() {
        checkNetwork()
        if (email != null) runTask {}
    }

    fun login(address: String, password: String, signup: Boolean) = runTask {
        pending = if (withContext(Dispatchers.IO) { api.login(address, password, signup) }) "" else address.trim()
    }

    fun resend(address: String) = runTask {
        withContext(Dispatchers.IO) { api.resend(address) }
        pending = address.trim()
        message = "Check your inbox for a confirmation link."
    }

    fun logout() = runTask(reload = false) {
        page = null
        invitation = null
        if (!withContext(Dispatchers.IO) { api.logout() })
            message = "Signed out here. Couldn’t confirm server logout. • ఈ ఫోన్‌లో లాగౌట్ అయ్యారు."
    }

    fun save(profile: Profile, language: String) = runTask {
        val create = page?.profile == null
        withContext(Dispatchers.IO) { api.save(profile, create, if (language == "en") "en-IN" else "te-IN") }
        message = "Profile saved."
    }

    fun invite() = runTask {
        invitation = null
        val result = withContext(Dispatchers.IO) { JSONArray(api.rpc("create_invite")).getJSONObject(0) }
        invitation = Invitation(result.getString("invite_code"), Instant.parse(result.getString("expires_at")))
    }

    fun revoke() = runTask {
        val removed = withContext(Dispatchers.IO) { api.rpc("revoke_invite") }
        invitation = null
        message = if (removed == "true") "Invitation revoked." else "No active invitation."
    }

    fun join(code: String) = runTask {
        withContext(Dispatchers.IO) { api.rpc("accept_invite", json("p_invite_code" to code.trim())) }
        message = "Family connected."
    }

    fun unlink(link: String) = runTask {
        withContext(Dispatchers.IO) { api.rpc("unlink", json("p_link_id" to link)) }
        page = null
        message = "Disconnected. Local history kept."
    }

    fun share(link: String, minutes: Int) = runTask {
        withContext(Dispatchers.IO) {
            api.rpc("set_availability", json("p_link_id" to link, "p_minutes" to minutes))
        }
    }

    fun request(link: String) = runTask {
        withContext(Dispatchers.IO) { api.rpc("request_call", json("p_link_id" to link)) }
        message = "Call requested."
    }

    fun respond(request: CallRequest, action: String) = runTask {
        val status = withContext(Dispatchers.IO) {
            api.rpc("respond_call", json("p_request_id" to request.id, "p_action" to action))
        }.trim('"')
        message = "Request $status."
    }
}
