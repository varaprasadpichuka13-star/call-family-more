package com.ammaclose.app.data

import android.media.MediaExtractor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.URI
import javax.net.ssl.HttpsURLConnection

internal const val MOSAM_WARNING = "జాగ్రత్త. ఇది మోసం కావచ్చు."
private const val MAX_AUDIO = 2 * 1024 * 1024
private const val MAX_TEXT = 2000

internal interface CloseServices : MosamService {
    // Phase 3 stays local even when other features use a live gateway.
    val conversations: ConversationService get() = BundledConversations
    val live: Boolean
    suspend fun transcribe(file: File): String
    suspend fun cleanup(text: String): String
    suspend fun speak(text: String): ByteArray
    suspend fun title(transcript: String): String
}

internal class MockCloseServices : CloseServices, MosamService by MockMosamService() {
    override val live = false
    override suspend fun transcribe(file: File) = "[Demo] Amma, I will call tonight."
    override suspend fun cleanup(text: String) = text
    override suspend fun speak(text: String): ByteArray = throw ServiceFailure("Speech is unavailable in preview mode.")
    override suspend fun title(transcript: String): String {
        val subject = when {
            transcript.contains("birthday", true) -> "Birthday wishes"
            transcript.contains("bless", true) -> "Family blessings"
            transcript.contains("recipe", true) -> "Family recipe"
            transcript.contains("advice", true) -> "Family advice"
            transcript.contains("call tonight", true) -> "Calling Amma tonight"
            else -> "Family conversation"
        }
        return "[Demo] $subject"
    }
}

internal class ServiceFailure(message: String) : IOException(message)

internal class GatewayServices(address: String, private val session: String) : CloseServices {
    private val gateway = URI(address.trim()).also {
        require(it.scheme == "https" && it.host != null && it.rawUserInfo == null &&
            it.rawQuery == null && it.rawFragment == null && (it.path.isEmpty() || it.path == "/"))
        require(session.matches(Regex("[a-f0-9]{64}")))
    }
    override val live = true

    override suspend fun transcribe(file: File): String = withContext(Dispatchers.IO) {
        if (file.extension != "m4a" || file.length() !in 1L..MAX_AUDIO.toLong()) invalidRecording()
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(file.path)
            if (extractor.trackCount != 1) invalidRecording()
            val format = extractor.getTrackFormat(0)
            if (format.getString("mime") != "audio/mp4a-latm" ||
                !format.containsKey("durationUs") || format.getLong("durationUs") !in 300_000..30_000_000) {
                invalidRecording()
            }
        } catch (_: IOException) {
            invalidRecording()
        } catch (_: IllegalArgumentException) {
            invalidRecording()
        } finally {
            extractor.release()
        }
        readText(request("/transcribe", file.readBytes(), "audio/mp4"), MAX_TEXT)
    }

    override suspend fun cleanup(text: String) = readText(sendText("/cleanup", text), MAX_TEXT)
    override suspend fun title(transcript: String) = readText(sendText("/title", transcript), 80)
    override suspend fun speak(text: String): ByteArray = sendText("/speak", text, limit = 6 * 1024 * 1024).also {
        if (it.size <= 44 || String(it, 0, 4, Charsets.US_ASCII) != "RIFF" ||
            String(it, 8, 4, Charsets.US_ASCII) != "WAVE") invalidResponse()
    }

    override suspend fun check(message: String): MosamResult {
        val flags = readJson(sendText("/mosam", message)).optJSONArray("flags") ?: invalidResponse()
        val warnings = (0 until flags.length()).map { index ->
            when (flags.optString(index)) {
                "payment" -> "డబ్బు పంపమని అడుగుతోంది."
                "credentials" -> "రహస్య వివరాలు అడుగుతోంది."
                "link" -> "లింక్ తెరవమని అడుగుతోంది."
                "urgency" -> "త్వరగా స్పందించమని ఒత్తిడి చేస్తోంది."
                "impersonation" -> "పంపిన వ్యక్తి ఎవరనేది నిర్ధారించుకోండి."
                else -> invalidResponse()
            }
        }.distinct()
        val details = warnings.ifEmpty { listOf("ఈ సందేశాన్ని ధృవీకరించలేము.") }
        return MosamResult(
            MOSAM_WARNING,
            (details + "డబ్బు పంపవద్దు, లింక్ తెరవవద్దు. మీ కుటుంబ సభ్యుడితో నిర్ధారించుకోండి.").joinToString(" "),
            simulated = false
        )
    }

    private suspend fun sendText(path: String, text: String, limit: Int = 16 * 1024): ByteArray {
        if (text.isBlank() || text.length > MAX_TEXT) throw ServiceFailure("Use 1 to 2,000 characters.")
        val bytes = JSONObject().put("text", text).toString().toByteArray(Charsets.UTF_8)
        return request(path, bytes, "application/json", limit)
    }

    private suspend fun request(path: String, bytes: ByteArray, contentType: String, limit: Int = 16 * 1024): ByteArray =
        withContext(Dispatchers.IO) {
            val connection = gateway.resolve(path).toURL().openConnection() as HttpsURLConnection
            try {
                connection.instanceFollowRedirects = false
                connection.connectTimeout = 8000
                connection.readTimeout = 30_000
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(bytes.size)
                connection.setRequestProperty("Authorization", "Bearer $session")
                connection.setRequestProperty("Content-Type", contentType)
                connection.outputStream.use { it.write(bytes) }
                when (connection.responseCode) {
                    200 -> Unit
                    401, 403 -> throw ServiceFailure("Gateway session expired or was rejected.")
                    429 -> throw ServiceFailure("Request limit reached. Try again later.")
                    504 -> throw ServiceFailure("The request timed out.")
                    else -> throw ServiceFailure("The voice service is unavailable. Try again later.")
                }
                connection.inputStream.use { input ->
                    val output = ByteArrayOutputStream()
                    val buffer = ByteArray(8192)
                    while (true) {
                        val count = input.read(buffer)
                        if (count == -1) break
                        if (output.size() + count > limit) invalidResponse()
                        output.write(buffer, 0, count)
                    }
                    output.toByteArray()
                }
            } catch (error: ServiceFailure) {
                throw error
            } catch (_: SocketTimeoutException) {
                throw ServiceFailure("The request timed out.")
            } catch (_: IOException) {
                throw ServiceFailure("Could not connect to the voice gateway.")
            } finally {
                connection.disconnect()
            }
        }

    private fun readJson(bytes: ByteArray): JSONObject =
        try { JSONObject(String(bytes, Charsets.UTF_8)) } catch (_: org.json.JSONException) { invalidResponse() }

    private fun readText(bytes: ByteArray, limit: Int): String =
        (readJson(bytes).opt("text") as? String)?.trim()?.takeIf { it.isNotEmpty() && it.length <= limit }
            ?: invalidResponse()

    private fun invalidRecording(): Nothing = throw ServiceFailure("Use an AAC recording between 0.3 and 30 seconds.")
    private fun invalidResponse(): Nothing = throw ServiceFailure("The voice service returned an invalid response.")
}
