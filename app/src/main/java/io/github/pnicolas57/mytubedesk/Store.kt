package io.github.pnicolas57.mytubedesk

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class Category(val id: String, val name: String)
data class Channel(val id: String, val title: String, val thumb: String)
data class Video(
    val id: String,
    val title: String,
    val date: Long,
    val thumb: String,
    val channel: String,
    val channelId: String,
    /** "live" (en direct), "upcoming" (programmé) ou null. */
    val live: String? = null,
    /** Début prévu d'un live programmé (ms), 0 si inconnu. */
    val start: Long = 0,
)
data class CachedVideos(val time: Long, val items: List<Video>, val count: Int = 15)

/** Stockage local (préférences de l'appli, au format JSON). */
class Store(context: Context) {
    private val p = context.getSharedPreferences("mytubedesk", Context.MODE_PRIVATE)

    var clientId: String
        get() = p.getString("clientId", null)?.takeIf { it.isNotBlank() } ?: BuildConfig.GOOGLE_CLIENT_ID
        set(v) = p.edit().putString("clientId", v.trim()).apply()
    var clientSecret: String
        get() = p.getString("clientSecret", null)?.takeIf { it.isNotBlank() } ?: BuildConfig.GOOGLE_CLIENT_SECRET
        set(v) = p.edit().putString("clientSecret", v.trim()).apply()

    fun clientIdStatus() = status("clientId", BuildConfig.GOOGLE_CLIENT_ID)
    fun clientSecretStatus() = status("clientSecret", BuildConfig.GOOGLE_CLIENT_SECRET)
    private fun status(key: String, builtIn: String) = when {
        !p.getString(key, null).isNullOrBlank() -> "enregistré sur cet appareil"
        builtIn.isNotBlank() -> "intégré à l'appli"
        else -> "non renseigné"
    }

    var refreshToken: String?
        get() = p.getString("refreshToken", null)
        set(v) = p.edit().putString("refreshToken", v).apply()
    var accessToken: String?
        get() = p.getString("accessToken", null)
        set(v) = p.edit().putString("accessToken", v).apply()
    var accessExpiry: Long
        get() = p.getLong("accessExpiry", 0)
        set(v) = p.edit().putLong("accessExpiry", v).apply()

    // Jetons de la seconde connexion (fichier de synchro sur Drive), séparée de YouTube.
    var driveRefreshToken: String?
        get() = p.getString("driveRefreshToken", null)
        set(v) = p.edit().putString("driveRefreshToken", v).apply()
    var driveAccessToken: String?
        get() = p.getString("driveAccessToken", null)
        set(v) = p.edit().putString("driveAccessToken", v).apply()
    var driveAccessExpiry: Long
        get() = p.getLong("driveAccessExpiry", 0)
        set(v) = p.edit().putLong("driveAccessExpiry", v).apply()

    /** Vrai si la synchro est autorisée (seconde connexion faite). */
    val syncGranted: Boolean get() = driveRefreshToken != null

    /** Qualité vidéo choisie (360, 480, 720, 1080 ; 0 = auto ; -1 = valeur par défaut). */
    var videoQuality: Int
        get() = p.getInt("videoQuality", -1)
        set(v) = p.edit().putInt("videoQuality", v).apply()

    /** Date de la dernière modification des catégories (pour la synchro). */
    var updatedAt: Long
        get() = p.getLong("updatedAt", 0)
        set(v) = p.edit().putLong("updatedAt", v).apply()

    var liveOnly: Boolean
        get() = p.getBoolean("liveOnly", false)
        set(v) = p.edit().putBoolean("liveOnly", v).apply()
    var days: Int
        get() = p.getInt("days", 7)
        set(v) = p.edit().putInt("days", v).apply()
    var currentCategory: String?
        get() = p.getString("currentCategory", null)
        set(v) = p.edit().putString("currentCategory", v).apply()

    fun loadCategories(): List<Category> = arr("categories").objects().map {
        Category(it.getString("id"), it.getString("name"))
    }

    fun saveCategories(list: List<Category>) = put("categories", JSONArray().apply {
        list.forEach { put(JSONObject().put("id", it.id).put("name", it.name)) }
    }.toString())

    /** Chaîne -> catégories. */
    fun loadAssign(): Map<String, Set<String>> {
        val o = obj("assign")
        return o.keys().asSequence().associateWith { k ->
            val a = o.getJSONArray(k); (0 until a.length()).map { a.getString(it) }.toSet()
        }
    }

    fun saveAssign(map: Map<String, Set<String>>) = put("assign", JSONObject().apply {
        map.forEach { (k, v) -> put(k, JSONArray(v.toList())) }
    }.toString())

    fun loadSubs(): List<Channel> = arr("subs").objects().map {
        Channel(it.getString("id"), it.getString("title"), it.optString("thumb"))
    }

    fun saveSubs(list: List<Channel>) = put("subs", JSONArray().apply {
        list.forEach { put(JSONObject().put("id", it.id).put("title", it.title).put("thumb", it.thumb)) }
    }.toString())

    fun loadVideoCache(): Map<String, CachedVideos> {
        val o = obj("videoCache")
        return o.keys().asSequence().associateWith { k ->
            val c = o.getJSONObject(k)
            CachedVideos(c.getLong("t"), count = c.optInt("n", 15), items = c.getJSONArray("items").objects().map {
                Video(
                    it.getString("id"), it.getString("title"), it.getLong("date"),
                    it.optString("thumb"), it.optString("ch"), it.optString("chId"),
                    it.optString("live").ifBlank { null }, it.optLong("start", 0),
                )
            })
        }
    }

    fun saveVideoCache(map: Map<String, CachedVideos>) = put("videoCache", JSONObject().apply {
        map.forEach { (k, c) ->
            put(k, JSONObject().put("t", c.time).put("n", c.count).put("items", JSONArray().apply {
                c.items.forEach {
                    put(
                        JSONObject().put("id", it.id).put("title", it.title).put("date", it.date)
                            .put("thumb", it.thumb).put("ch", it.channel).put("chId", it.channelId)
                            .put("live", it.live ?: "").put("start", it.start)
                    )
                }
            }))
        }
    }.toString())

    fun clearVideoCache() = p.edit().remove("videoCache").apply()

    fun clearDrive() = p.edit().remove("driveRefreshToken").remove("driveAccessToken").remove("driveAccessExpiry").apply()
    fun clearSession() = p.edit().remove("refreshToken").remove("accessToken").remove("accessExpiry")
        .remove("driveRefreshToken").remove("driveAccessToken").remove("driveAccessExpiry").apply()

    private fun put(key: String, json: String) = p.edit().putString(key, json).apply()
    private fun arr(key: String) = runCatching { JSONArray(p.getString(key, "[]")) }.getOrElse { JSONArray() }
    private fun obj(key: String) = runCatching { JSONObject(p.getString(key, "{}")!!) }.getOrElse { JSONObject() }
}

fun JSONArray.objects(): List<JSONObject> = (0 until length()).map { getJSONObject(it) }
