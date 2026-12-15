package top.jianpushibie.wishplanet

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.URI
import java.security.MessageDigest
import java.util.UUID
import javax.net.ssl.HttpsURLConnection

internal data class PendingAction(val path: String, val body: String, val label: String,
                                  val key: String = UUID.randomUUID().toString())

/** One durable pending request per connection identity; never store bearer credentials. */
internal class ActionStore(context: Context, base: String, token: String) {
    private val prefs = context.getSharedPreferences("pending_actions_v1", Context.MODE_PRIVATE)
    private val slot = MessageDigest.getInstance("SHA-256")
        .digest((base.trim().trimEnd('/') + "\n" + token).toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it.toInt() and 255) }

    fun read(): PendingAction? {
        val raw = prefs.getString(slot, null) ?: return null
        val j = JSONObject(raw)
        return PendingAction(j.getString("path"), j.getString("body"), j.getString("label"), j.getString("key"))
    }

    fun save(action: PendingAction) {
        val old = read()
        check(old == null || old == action) { "Previous operation unresolved" }
        check(prefs.edit().putString(slot, JSONObject()
            .put("path", action.path).put("body", action.body)
            .put("label", action.label).put("key", action.key).toString()).commit())
    }

    fun lastReceipt(): String = prefs.getString(slot + "_receipt", "").orEmpty()

    fun finish(action: PendingAction, receipt: String) {
        check(read() == action)
        // A confirmed reply and removal of the retry record are one durable edit.
        check(prefs.edit().remove(slot).putString(slot + "_receipt", receipt).commit())
    }
}

internal sealed interface ActionReply {
    data class Success(val value: JSONObject) : ActionReply
    data class Rejected(val code: Int) : ActionReply
    data object SessionExpired : ActionReply
    data object Uncertain : ActionReply
}

internal suspend fun sendAction(base: String, token: String, action: PendingAction): ActionReply =
    withContext(Dispatchers.IO) {
        try {
            val root = URI(base.trim().trimEnd('/'))
            require(root.scheme == "https" && root.host != null && root.userInfo == null &&
                root.query == null && root.fragment == null && token.length >= 32)
            require(action.path.startsWith("/") && !action.path.startsWith("//") &&
                !action.path.contains("..") && !action.path.contains("?") && !action.path.contains("#"))
            val c = URI(root.toASCIIString() + action.path).toURL().openConnection() as HttpsURLConnection
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 8000
                c.readTimeout = 15000
                c.requestMethod = "POST"
                c.doOutput = true
                c.setRequestProperty("Authorization", "Bearer $token")
                c.setRequestProperty("Idempotency-Key", action.key)
                c.setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                c.setRequestProperty("Accept", "application/json")
                val bytes = action.body.toByteArray(Charsets.UTF_8)
                c.setFixedLengthStreamingMode(bytes.size)
                c.outputStream.use { it.write(bytes) }
                val status = c.responseCode
                if (status == 200 || status == 201) {
                    val result = c.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                        val b = StringBuilder()
                        val buf = CharArray(4096)
                        while (true) {
                            val n = reader.read(buf)
                            if (n < 0) break
                            b.append(buf, 0, n)
                            check(b.length <= 2_000_000)
                        }
                        JSONObject(b.toString())
                    }
                    ActionReply.Success(result)
                } else if (status == 401) {
                    ActionReply.SessionExpired
                } else if (status in listOf(400, 403, 404, 405, 409, 410, 422)) {
                    ActionReply.Rejected(status)
                } else ActionReply.Uncertain
            } finally { c.disconnect() }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e }
        catch (_: Exception) { ActionReply.Uncertain }
    }

/** Login codes and issued sessions are kept only in the running process. */
internal suspend fun loginSession(base: String, code: String): String {
    val reply=sendAction(base,code,PendingAction("/auth/login","{}","登录"))
    if(reply !is ActionReply.Success) error("Login not confirmed")
    val token=reply.value.optString("token")
    require(token.startsWith("wp_") && token.length>=40 && reply.value.optString("role") in listOf("admin","player"))
    return token
}

internal suspend fun logoutSession(base:String, session:String):Boolean =
    sendAction(base,session,PendingAction("/auth/logout","{}","退出")) is ActionReply.Success
