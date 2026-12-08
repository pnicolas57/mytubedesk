package io.github.pnicolas57.mytubedesk

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

class NeedLoginException : Exception("Connexion requise")
class NeedSyncException : Exception("Synchro non autorisée")

/** Google refuse YouTube et Drive dans la même autorisation : deux connexions séparées, deux jetons. */
enum class Grant { YouTube, Drive }
class ApiException(val status: Int, val reason: String?, message: String) : Exception(message)

data class DeviceCode(
    val deviceCode: String,
    val userCode: String,
    val verificationUrl: String,
    val expiresAt: Long,
    val interval: Int,
    val grant: Grant,
)

sealed class PollResult {
    object Pending : PollResult()
    object SlowDown : PollResult()
    object Success : PollResult()
    object Denied : PollResult()
    object Expired : PollResult()
    data class Failed(val message: String) : PollResult()
}

/**
 * Accès à l'API YouTube Data v3.
 * Connexion par le « flux appareil » OAuth de Google : l'utilisateur saisit un code sur
 * google.com/device depuis son téléphone ou son PC. Marche sans services Google (Fire TV).
 */
class YouTubeApi(private val store: Store) {
    private val youtubeScope = "https://www.googleapis.com/auth/youtube.readonly"
    private val driveScope = "https://www.googleapis.com/auth/drive.file"

    /** Demande un code de connexion pour YouTube, ou pour le fichier de synchro sur Drive. */
    suspend fun startDeviceFlow(grant: Grant): DeviceCode = withContext(Dispatchers.IO) {
        val (code, j) = post(
            "https://oauth2.googleapis.com/device/code",
            mapOf("client_id" to store.clientId, "scope" to if (grant == Grant.Drive) driveScope else youtubeScope),
        )
        if (code != 200) throw ApiException(code, j.optString("error"), oauthMessage(j))
        DeviceCode(
            j.getString("device_code"), j.getString("user_code"),
            j.optString("verification_url", "https://www.google.com/device"),
            System.currentTimeMillis() + j.optLong("expires_in", 1800) * 1000,
            j.optInt("interval", 5),
            grant,
        )
    }

    suspend fun poll(dc: DeviceCode): PollResult = withContext(Dispatchers.IO) {
        val (code, j) = post(
            "https://oauth2.googleapis.com/token",
            mapOf(
                "client_id" to store.clientId,
                "client_secret" to store.clientSecret,
                "device_code" to dc.deviceCode,
                "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
            ),
        )
        if (code == 200) {
            saveTokens(j, dc.grant == Grant.Drive); PollResult.Success
        } else when (j.optString("error")) {
            "authorization_pending" -> PollResult.Pending
            "slow_down" -> PollResult.SlowDown
            "access_denied" -> PollResult.Denied
            "expired_token" -> PollResult.Expired
            else -> PollResult.Failed(oauthMessage(j))
        }
    }

    private fun saveTokens(j: JSONObject, drive: Boolean) {
        val access = j.getString("access_token")
        val expiry = System.currentTimeMillis() + (j.optLong("expires_in", 3600) - 60) * 1000
        val refresh = j.optString("refresh_token").takeIf { it.isNotBlank() }
        if (drive) {
            store.driveAccessToken = access; store.driveAccessExpiry = expiry
            refresh?.let { store.driveRefreshToken = it }
        } else {
            store.accessToken = access; store.accessExpiry = expiry
            refresh?.let { store.refreshToken = it }
        }
    }

    private fun token(drive: Boolean, forceRefresh: Boolean = false): String {
        val current = if (drive) store.driveAccessToken else store.accessToken
        val expiry = if (drive) store.driveAccessExpiry else store.accessExpiry
        if (!forceRefresh && current != null && expiry > System.currentTimeMillis()) return current
        val refresh = (if (drive) store.driveRefreshToken else store.refreshToken)
            ?: throw if (drive) NeedSyncException() else NeedLoginException()
        val (code, j) = post(
            "https://oauth2.googleapis.com/token",
            mapOf(
                "client_id" to store.clientId,
                "client_secret" to store.clientSecret,
                "refresh_token" to refresh,
                "grant_type" to "refresh_token",
            ),
        )
        if (code != 200) {
            if (j.optString("error") == "invalid_grant") {
                if (drive) { store.clearDrive(); throw NeedSyncException() }
                store.clearSession(); throw NeedLoginException()
            }
            throw ApiException(code, j.optString("error"), oauthMessage(j))
        }
        saveTokens(j, drive)
        return (if (drive) store.driveAccessToken else store.accessToken)!!
    }

    fun logout() {
        val tokens = listOf(store.refreshToken ?: store.accessToken, store.driveRefreshToken ?: store.driveAccessToken)
        store.clearSession()
        tokens.filterNotNull().forEach { t -> runCatching { post("https://oauth2.googleapis.com/revoke", mapOf("token" to t)) } }
    }

    private fun api(path: String, params: Map<String, String>): JSONObject =
        request("GET", "https://www.googleapis.com/youtube/v3/$path?" + form(params)).let { parse(it) }

    /** Requête authentifiée ; renvoie le corps brut. Réessaie une fois avec un jeton rafraîchi si 401. */
    private fun request(method: String, url: String, body: ByteArray? = null, contentType: String? = null, override: String? = null): String {
        val drive = url.startsWith("https://www.googleapis.com/drive/") || url.startsWith("https://www.googleapis.com/upload/drive/")
        var r = send(method, url, token(drive), body, contentType, override)
        if (r.first == 401) r = send(method, url, token(drive, forceRefresh = true), body, contentType, override)
        if (r.first !in 200..299) {
            val err = runCatching { JSONObject(r.second).optJSONObject("error") }.getOrNull()
            val reason = err?.optJSONArray("errors")?.optJSONObject(0)?.optString("reason")
            throw ApiException(r.first, reason, err?.optString("message")?.ifBlank { null } ?: "HTTP ${r.first}")
        }
        return r.second
    }

    private fun parse(s: String) = runCatching { JSONObject(s) }.getOrElse { JSONObject() }

    // ---------- Synchro : fichier mytubedesk.json dans « Mon Drive » ----------
    // Accès drive.file : l'appli ne voit que les fichiers créés par MyTubeDesk (TV ou page web, même projet Google),
    // jamais le reste du Drive. L'espace caché « appData » est refusé par Google pour la connexion par code (TV).
    private val syncName = "mytubedesk.json"

    private fun syncFileId(): String? {
        val q = URLEncoder.encode("name='$syncName' and trashed=false", "UTF-8")
        val j = parse(request("GET", "https://www.googleapis.com/drive/v3/files?q=$q&orderBy=modifiedTime%20desc&fields=files(id)"))
        return j.optJSONArray("files")?.optJSONObject(0)?.optString("id")?.ifBlank { null }
    }

    /** Lit le fichier de synchro (null s'il n'existe pas encore). */
    suspend fun readSync(): JSONObject? = withContext(Dispatchers.IO) {
        val id = syncFileId() ?: return@withContext null
        parse(request("GET", "https://www.googleapis.com/drive/v3/files/$id?alt=media"))
    }

    suspend fun writeSync(data: JSONObject) = withContext(Dispatchers.IO) {
        val bytes = data.toString().toByteArray()
        val id = syncFileId()
        if (id != null) {
            request("POST", "https://www.googleapis.com/upload/drive/v3/files/$id?uploadType=media", bytes, "application/json", "PATCH")
        } else {
            val boundary = "mytubedesk" + System.currentTimeMillis()
            val meta = JSONObject().put("name", syncName)
                .put("description", "Catégories MyTubeDesk, synchronisées entre la TV et la page web. Ne pas supprimer.")
            val body = ("--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n$meta\r\n" +
                "--$boundary\r\nContent-Type: application/json\r\n\r\n").toByteArray() + bytes + "\r\n--$boundary--".toByteArray()
            request("POST", "https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart", body, "multipart/related; boundary=$boundary")
        }
        Unit
    }

    suspend fun subscriptions(): List<Channel> = withContext(Dispatchers.IO) {
        val out = mutableListOf<Channel>()
        var page: String? = null
        do {
            val params = mutableMapOf(
                "part" to "snippet", "mine" to "true", "maxResults" to "50", "order" to "alphabetical",
            )
            page?.let { params["pageToken"] = it }
            val j = api("subscriptions", params)
            j.getJSONArray("items").objects().forEach {
                val s = it.getJSONObject("snippet")
                out += Channel(
                    s.getJSONObject("resourceId").getString("channelId"),
                    s.getString("title"),
                    s.optJSONObject("thumbnails")?.optJSONObject("default")?.optString("url") ?: "",
                )
            }
            page = j.optString("nextPageToken").takeIf { it.isNotBlank() }
        } while (page != null)
        out
    }

    /** Dernières vidéos publiées par une chaîne (playlist « uploads » = UU + id sans UC). */
    suspend fun latestVideos(channelId: String, max: Int = 15): List<Video> = withContext(Dispatchers.IO) {
        val uploads = "UU" + channelId.removePrefix("UC")
        try {
            val j = api(
                "playlistItems",
                mapOf("part" to "snippet,contentDetails", "playlistId" to uploads, "maxResults" to "$max"),
            )
            j.getJSONArray("items").objects().mapNotNull {
                val s = it.getJSONObject("snippet")
                val d = it.getJSONObject("contentDetails")
                val title = s.getString("title")
                if (title == "Private video" || title == "Deleted video") return@mapNotNull null
                val thumbs = s.optJSONObject("thumbnails")
                Video(
                    id = d.getString("videoId"),
                    title = title,
                    date = parseDate(d.optString("videoPublishedAt").ifBlank { s.optString("publishedAt") }),
                    thumb = (thumbs?.optJSONObject("medium") ?: thumbs?.optJSONObject("default"))?.optString("url") ?: "",
                    channel = s.optString("channelTitle"),
                    channelId = channelId,
                )
            }
        } catch (e: ApiException) {
            if (e.status == 404) emptyList() else throw e // chaîne sans vidéo publique
        }
    }

    data class LiveInfo(val kind: String, val actualStart: Long, val scheduledStart: Long)

    /** Statut live des vidéos (1 unité de quota par lot de 50) : "live", "upcoming" ou "none". */
    suspend fun liveStatus(ids: List<String>): Map<String, LiveInfo> = withContext(Dispatchers.IO) {
        val out = mutableMapOf<String, LiveInfo>()
        ids.distinct().chunked(50).forEach { batch ->
            val j = api(
                "videos",
                mapOf(
                    "part" to "snippet,liveStreamingDetails", "id" to batch.joinToString(","),
                    "fields" to "items(id,snippet/liveBroadcastContent,liveStreamingDetails(actualStartTime,scheduledStartTime))",
                ),
            )
            j.optJSONArray("items")?.objects()?.forEach {
                val d = it.optJSONObject("liveStreamingDetails")
                out[it.getString("id")] = LiveInfo(
                    it.optJSONObject("snippet")?.optString("liveBroadcastContent") ?: "none",
                    d?.optString("actualStartTime")?.takeIf { x -> x.isNotBlank() }?.let { x -> parseDate(x) } ?: 0L,
                    d?.optString("scheduledStartTime")?.takeIf { x -> x.isNotBlank() }?.let { x -> parseDate(x) } ?: 0L,
                )
            }
        }
        out
    }

    private fun parseDate(iso: String): Long = runCatching {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
            .parse(iso.take(19))!!.time
    }.getOrDefault(0L)

    private fun oauthMessage(j: JSONObject): String = when (j.optString("error")) {
        "invalid_client" -> "ID client ou code secret Google incorrect (vérifie les Réglages)."
        "unauthorized_client" -> "Ce client OAuth n'est pas de type « TV et périphériques à saisie limitée »."
        "invalid_scope" -> "Ce client OAuth n'autorise pas l'accès YouTube."
        else -> j.optString("error_description").ifBlank { j.optString("error").ifBlank { "Erreur inconnue" } }
    }

    private fun form(params: Map<String, String>) =
        params.entries.joinToString("&") { "${it.key}=${URLEncoder.encode(it.value, "UTF-8")}" }

    private fun post(url: String, params: Map<String, String>): Pair<Int, JSONObject> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.connectTimeout = 15000; c.readTimeout = 20000
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        c.outputStream.use { it.write(form(params).toByteArray()) }
        return read(c)
    }

    private fun send(method: String, url: String, token: String, body: ByteArray?, contentType: String?, override: String?): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 15000; c.readTimeout = 20000
        c.setRequestProperty("Authorization", "Bearer $token")
        override?.let { c.setRequestProperty("X-HTTP-Method-Override", it) }
        if (body != null) {
            c.doOutput = true
            contentType?.let { c.setRequestProperty("Content-Type", it) }
            c.outputStream.use { it.write(body) }
        }
        try {
            val code = c.responseCode
            val text = (if (code >= 400) c.errorStream else c.inputStream)?.bufferedReader()?.use { it.readText() } ?: ""
            return code to text
        } finally {
            c.disconnect()
        }
    }

    private fun read(c: HttpURLConnection): Pair<Int, JSONObject> {
        try {
            val code = c.responseCode
            val body = (if (code >= 400) c.errorStream else c.inputStream)?.bufferedReader()?.use { it.readText() } ?: ""
            return code to (runCatching { JSONObject(body) }.getOrElse { JSONObject() })
        } finally {
            c.disconnect()
        }
    }
}
