package com.ammaclose.app.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.ammaclose.app.BuildConfig
import org.json.JSONArray
import org.json.JSONObject
import java.net.URL
import java.security.KeyStore
import java.time.Instant
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.net.ssl.HttpsURLConnection

internal fun validSharedPhone(value: String) = value.matches(Regex("[+][1-9][0-9]{6,14}"))
internal fun validInvite(value: String) = value.matches(Regex("[0-9a-fA-F]{32}"))
internal fun available(until: Instant?, now: Instant, fresh: Boolean) = fresh && until != null && now < until
internal data class Profile(val name: String, val phone: String?)
internal data class Invitation(val code: String, val until: Instant)
internal data class CallRequest(val id: String, val incoming: Boolean, val status: String, val expires: Instant) {
    fun state(now: Instant) = if (status == "pending" && now >= expires) "expired" else status
}
internal data class Member(val link: String, val uid: String, val profile: Profile,
    val mine: Instant?, val theirs: Instant?, val requests: List<CallRequest>)
internal data class FamilyPage(val profile: Profile?, val members: List<Member>)
internal class FamilyFailure(val status: Int, val reason: String) : Exception()

private class TokenVault(context: Context) {
    private val prefs = context.getSharedPreferences("sideby_session", Context.MODE_PRIVATE)
    private val alias = "sideby.auth.v1"
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return store.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build())
            generateKey()
        }
    }

    fun read(): JSONObject? {
        val bytes = Base64.decode(prefs.getString("session", null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes, 0, 12))
        return JSONObject(String(cipher.doFinal(bytes, 12, bytes.size - 12), Charsets.UTF_8))
    }

    fun save(session: JSONObject?) {
        val encoded = session?.let {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key())
            Base64.encodeToString(cipher.iv + cipher.doFinal(it.toString().toByteArray()), Base64.NO_WRAP)
        }
        check(prefs.edit().putString("session", encoded).commit())
    }
}

internal fun json(vararg fields: Pair<String, Any?>) = JSONObject().apply {
    for ((key, value) in fields) put(key, value ?: JSONObject.NULL)
}

// Called serially by FamilyModel on Dispatchers.IO.
internal class FamilyApi(context: Context) {
    private val vault = TokenVault(context)
    private var session: JSONObject? = null
    val email get() = session?.getString("email")
    private val uid get() = requireNotNull(session).getString("uid")

    fun restore() {
        try { session = vault.read() } catch (e: Exception) {
            throw FamilyFailure(401, "restore")
        }
    }

    private fun send(path: String, body: JSONObject? = null, token: String? = null,
                     method: String = if (body == null) "GET" else "POST"): String {
        val conn = URL(BuildConfig.SUPABASE_URL + path).openConnection() as HttpsURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.useCaches = false
            conn.connectTimeout = 10000
            conn.readTimeout = 15000
            conn.requestMethod = method
            conn.setRequestProperty("apikey", BuildConfig.SUPABASE_PUBLISHABLE_KEY)
            if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                conn.setRequestProperty("Content-Type", "application/json")
                conn.doOutput = true
                conn.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val status = conn.responseCode
            if (status !in 200..299) {
                val error = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
                val obj = runCatching { JSONObject(error) }.getOrNull()
                throw FamilyFailure(status, obj?.optString("error_code")?.ifEmpty { obj.optString("message") }.orEmpty())
            }
            return conn.inputStream.bufferedReader().use { it.readText() }
        } finally { conn.disconnect() }
    }

    fun login(email: String, password: String, signup: Boolean): Boolean {
        check(session == null)
        val path = if (signup) "signup" else "token?grant_type=password"
        val result = JSONObject(send("/auth/v1/$path", json("email" to email.trim(), "password" to password)))
        if (signup && !result.has("access_token")) return false
        install(result)
        return true
    }

    fun resend(email: String) {
        send("/auth/v1/resend", json("email" to email.trim(), "type" to "signup"))
    }

    private fun install(result: JSONObject) {
        val user = result.getJSONObject("user")
        val id = user.getString("id")
        check(!user.optBoolean("is_anonymous") && (session == null || id == uid))
        val next = json("uid" to id, "email" to user.getString("email"),
            "access" to result.getString("access_token"), "refresh" to result.getString("refresh_token"),
            "expiry" to Instant.now().epochSecond + result.getLong("expires_in"))
        vault.save(next)
        session = next
    }

    fun logout(): Boolean {
        val old = session
        vault.save(null)
        session = null
        return old == null || runCatching {
            send("/auth/v1/logout?scope=local", json(), old.getString("access"))
        }.isSuccess
    }

    private fun refresh() {
        try {
            install(JSONObject(send("/auth/v1/token?grant_type=refresh_token",
                json("refresh_token" to session!!.getString("refresh")))))
        } catch (e: FamilyFailure) {
            if (e.status !in listOf(400,401,403)) throw e
            vault.save(null)
            session = null
            throw FamilyFailure(401, "expired")
        }
    }

    private fun rest(path: String, body: JSONObject? = null, patch: Boolean = false): String {
        val expiring = session!!.getLong("expiry") <= Instant.now().epochSecond + 30
        if (expiring) refresh()
        val endpoint = if (path.startsWith("rpc/")) path else "sideby_$path"
        fun execute() = send("/rest/v1/$endpoint", body, session!!.getString("access"),
            if (patch) "PATCH" else if (body == null) "GET" else "POST")
        return try { execute() } catch (e: FamilyFailure) {
            if (e.status != 401 || expiring) throw e
            refresh()
            execute()
        }
    }

    fun rpc(name: String, params: JSONObject = json()) = rest("rpc/sideby_$name", params)

    private fun rows(path: String): List<JSONObject> {
        val array = JSONArray(rest(path))
        return List(array.length()) { array.getJSONObject(it) }
    }

    private fun profile(id: String) = rows("profiles?user_id=eq.$id&select=display_name,shared_phone")
        .singleOrNull()?.let { Profile(it.getString("display_name"),
            if (it.isNull("shared_phone")) null else it.getString("shared_phone")) }

    fun save(profile: Profile, create: Boolean, language: String) {
        val fields = json("display_name" to profile.name, "preferred_language" to language,
            "shared_phone" to profile.phone)
        if (!create) rest("profiles?user_id=eq.$uid", fields, true)
        else try { rest("profiles", fields.put("user_id", uid)) }
        catch (e: FamilyFailure) { if (e.status != 409 || profile(uid) == null) throw e }
    }

    fun load(): FamilyPage {
        val own = profile(uid) ?: return FamilyPage(null, emptyList())
        val links = rows("family_links?select=id,member_a,member_b")
        if (links.isEmpty()) return FamilyPage(own, emptyList())
        val times = rows("availability?select=link_id,user_id,available_until")
        return FamilyPage(own, links.mapNotNull { pair ->
            val link = pair.getString("id")
            val a = pair.getString("member_a")
            val b = pair.getString("member_b")
            val other = when (uid) { a -> b; b -> a; else -> return@mapNotNull null }
            val peer = profile(other) ?: return@mapNotNull null
            fun until(id: String) = times.find { it.getString("link_id") == link && it.getString("user_id") == id }
                ?.let { Instant.parse(it.getString("available_until")) }
            // A flood of newer outgoing rows must never hide an incoming request.
            val requests = listOf(uid, other).mapNotNull { sender ->
                rows("call_requests?link_id=eq.$link&sender_id=eq.$sender&order=created_at.desc&limit=1")
                    .firstOrNull()
            }.map {
                CallRequest(it.getString("id"), it.getString("recipient_id") == uid,
                    it.getString("status"), Instant.parse(it.getString("expires_at")))
            }
            Member(link, other, peer, until(uid), until(other), requests)
        })
    }
}
