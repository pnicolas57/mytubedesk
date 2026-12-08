package io.github.pnicolas57.mytubedesk

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.UUID

enum class Screen { Videos, Classify, Settings }

class AppModel(app: Application) : AndroidViewModel(app) {
    val store = Store(app)
    private val api = YouTubeApi(store)

    var screen by mutableStateOf(Screen.Videos)
    /** Vidéo en cours dans le lecteur intégré (TV), sinon null. */
    var playing by mutableStateOf<String?>(null)
    /** Qualité du lecteur intégré : 720p par défaut sur TV (le 1080p saccade sur Fire Stick), auto sur téléphone. */
    var videoQuality by mutableStateOf(store.videoQuality.takeIf { it >= 0 } ?: if (isTv(app)) 720 else 0)
        private set

    fun setQuality(q: Int) { videoQuality = q; store.videoQuality = q }
    var hasClient by mutableStateOf(store.clientId.isNotBlank() && store.clientSecret.isNotBlank())
    var loggedIn by mutableStateOf(store.refreshToken != null)
    var deviceCode by mutableStateOf<DeviceCode?>(null)

    var categories by mutableStateOf(store.loadCategories())
    var assign by mutableStateOf(store.loadAssign())
    var subs by mutableStateOf(store.loadSubs())
    var currentCat by mutableStateOf(store.currentCategory)
    var days by mutableStateOf(store.days)
    var liveOnly by mutableStateOf(store.liveOnly)
    var liveCount by mutableStateOf(0)
    private val videoCache = store.loadVideoCache().toMutableMap()
    var videos by mutableStateOf<List<Video>>(emptyList())

    var loading by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)

    var syncStatus by mutableStateOf<String?>(null)
    var syncEnabled by mutableStateOf(store.syncGranted)

    // Mise à jour de l'appli
    var update by mutableStateOf<UpdateInfo?>(null)
    var updateStatus by mutableStateOf<String?>(null)
    var updateProgress by mutableStateOf<Float?>(null)
    private var updateJob: Job? = null
    private var awaitingInstallPermission = false

    private var loginJob: Job? = null
    private var pushJob: Job? = null

    init {
        Updater.cleanup(app)
        checkUpdate(silent = true)
        if (categories.isEmpty()) screen = Screen.Classify
        if (currentCat == null || categories.none { it.id == currentCat }) currentCat = categories.firstOrNull()?.id
        refreshVideoList()
    }

    // ---------- Connexion ----------
    fun saveClient(id: String, secret: String) {
        // Champ laissé vide : on garde la valeur actuelle.
        if (id.isNotBlank()) store.clientId = id
        if (secret.isNotBlank()) store.clientSecret = secret
        hasClient = store.clientId.isNotBlank() && store.clientSecret.isNotBlank()
        error = null
    }

    /** Connexion YouTube (code n°1). La synchro demande ensuite son propre code (n°2) : Google refuse les deux ensemble. */
    fun startLogin() = deviceFlow(Grant.YouTube) {
        loggedIn = true
        if (subs.isEmpty()) loadSubscriptions()
        else if (categories.isNotEmpty()) loadVideos(false)
        if (!store.syncGranted) startSyncLogin() else pull()
    }

    /** Autorise l'accès au fichier de synchro mytubedesk.json sur Google Drive. */
    fun startSyncLogin() {
        if (!loggedIn) return
        deviceFlow(Grant.Drive) { syncEnabled = true; syncStatus = "Synchronisation…"; pull() }
    }

    private fun deviceFlow(grant: Grant, onSuccess: suspend () -> Unit) {
        loginJob?.cancel()
        error = null
        loginJob = viewModelScope.launch {
            try {
                var dc = api.startDeviceFlow(grant)
                deviceCode = dc
                var interval = dc.interval
                while (true) {
                    delay(interval * 1000L)
                    if (System.currentTimeMillis() > dc.expiresAt) {
                        dc = api.startDeviceFlow(grant); deviceCode = dc; interval = dc.interval; continue
                    }
                    when (val r = api.poll(dc)) {
                        PollResult.Pending -> {}
                        PollResult.SlowDown -> interval += 5
                        PollResult.Expired -> { dc = api.startDeviceFlow(grant); deviceCode = dc; interval = dc.interval }
                        PollResult.Denied -> { error = "Connexion refusée sur la page Google."; break }
                        is PollResult.Failed -> { error = r.message; break }
                        PollResult.Success -> { deviceCode = null; onSuccess(); break }
                    }
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                error = describe(e)
            } finally {
                if (deviceCode?.grant == grant) deviceCode = null
            }
        }
    }

    fun cancelLogin() { loginJob?.cancel(); deviceCode = null }

    fun logout() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.IO) { api.logout() }
        loggedIn = false; syncEnabled = false
    }

    // ---------- Abonnements ----------
    fun loadSubscriptions() = viewModelScope.launch {
        loading = "Récupération de tes abonnements…"; error = null
        try {
            subs = api.subscriptions(); store.saveSubs(subs)
        } catch (e: Exception) { handle(e) }
        loading = null
    }

    // ---------- Catégories ----------
    fun addCategory(name: String) {
        val n = name.trim()
        if (n.isEmpty()) return
        if (categories.any { it.name.equals(n, ignoreCase = true) }) { error = "Cette catégorie existe déjà."; return }
        val c = Category(UUID.randomUUID().toString().take(8), n)
        categories = categories + c
        if (currentCat == null) selectCategoryId(c.id)
        error = null
        saveCats()
    }

    fun renameCategory(id: String, name: String) {
        if (name.isBlank()) return
        categories = categories.map { if (it.id == id) it.copy(name = name.trim()) else it }
        saveCats()
    }

    fun deleteCategory(id: String) {
        categories = categories.filter { it.id != id }
        assign = assign.mapValues { it.value - id }.filterValues { it.isNotEmpty() }
        if (currentCat == id) selectCategoryId(categories.firstOrNull()?.id)
        saveCats(); refreshVideoList()
    }

    fun toggle(channelId: String, catId: String) {
        val cur = assign[channelId] ?: emptySet()
        val next = if (catId in cur) cur - catId else cur + catId
        assign = if (next.isEmpty()) assign - channelId else assign + (channelId to next)
        saveCats()
    }

    fun channelsOf(catId: String) = assign.filterValues { catId in it }.keys

    private fun saveCats() {
        store.saveCategories(categories); store.saveAssign(assign)
        store.updatedAt = System.currentTimeMillis()
        schedulePush()
    }

    // ---------- Synchro des catégories via le compte Google ----------
    private fun payload() = org.json.JSONObject()
        .put("version", 1)
        .put("updatedAt", store.updatedAt)
        .put("categories", org.json.JSONArray().apply {
            categories.forEach { put(org.json.JSONObject().put("id", it.id).put("name", it.name)) }
        })
        .put("assign", org.json.JSONObject().apply { assign.forEach { (k, v) -> put(k, org.json.JSONArray(v.toList())) } })

    private val noSyncMessage = "Synchro en pause : appuie sur « Activer la synchro » pour autoriser l'accès " +
        "au fichier mytubedesk.json de ton Google Drive. Tes catégories restent enregistrées sur cet appareil."

    private fun schedulePush() {
        if (!loggedIn || !store.syncGranted) return
        pushJob?.cancel()
        pushJob = viewModelScope.launch {
            delay(2000)
            try {
                api.writeSync(payload()); syncStatus = "Catégories synchronisées avec ton compte Google."
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) { syncStatus = syncError(e) }
        }
    }

    /** Récupère les catégories du compte Google si elles sont plus récentes, sinon envoie les nôtres. */
    private suspend fun pull() {
        if (!store.syncGranted) { syncStatus = noSyncMessage; return }
        try {
            val remote = api.readSync()
            val remoteTime = remote?.optLong("updatedAt") ?: 0L
            if (remote != null && remoteTime > store.updatedAt) {
                val wasEmpty = categories.isEmpty()
                categories = remote.optJSONArray("categories")?.objects()?.map { Category(it.getString("id"), it.getString("name")) } ?: emptyList()
                val a = remote.optJSONObject("assign") ?: org.json.JSONObject()
                assign = a.keys().asSequence().associateWith { k ->
                    val arr = a.getJSONArray(k); (0 until arr.length()).map { arr.getString(it) }.toSet()
                }.filterValues { it.isNotEmpty() }
                store.saveCategories(categories); store.saveAssign(assign); store.updatedAt = remoteTime
                if (currentCat == null || categories.none { it.id == currentCat }) selectCategoryId(categories.firstOrNull()?.id)
                if (wasEmpty && categories.isNotEmpty() && screen == Screen.Classify) screen = Screen.Videos
                refreshVideoList()
                syncStatus = "Catégories récupérées depuis ton compte Google."
            } else if ((remote == null && categories.isNotEmpty()) || store.updatedAt > remoteTime) {
                if (store.updatedAt == 0L) store.updatedAt = System.currentTimeMillis()
                api.writeSync(payload()); syncStatus = "Catégories synchronisées avec ton compte Google."
            } else {
                syncStatus = "Catégories à jour."
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
            if (e is NeedLoginException) { loggedIn = false; syncEnabled = store.syncGranted }
            syncStatus = syncError(e)
        }
    }

    /** Appelé quand l'appli revient au premier plan. */
    fun onResume() {
        if (awaitingInstallPermission && Updater.canInstall(getApplication<Application>())) {
            awaitingInstallPermission = false
            startUpdate()
        }
        if (!loggedIn) return
        viewModelScope.launch {
            pull()
            if (screen == Screen.Videos) loadVideos(false)
        }
    }

    fun syncNow() { if (loggedIn) viewModelScope.launch { syncStatus = "Synchronisation…"; pull() } }

    private fun syncError(e: Exception): String = when {
        e is NeedSyncException -> { syncEnabled = store.syncGranted; noSyncMessage }
        e is ApiException && (e.reason == "insufficientPermissions" || e.reason == "ACCESS_TOKEN_SCOPE_INSUFFICIENT" ||
            e.message?.contains("insufficient", true) == true) ->
            "Synchro inactive : déconnecte-toi puis reconnecte-toi pour autoriser l'accès au fichier de synchro sur ton Google Drive."
        e is ApiException && (e.reason == "accessNotConfigured" || e.message?.contains("Drive API", true) == true) ->
            "Synchro inactive : active « Google Drive API » dans ton projet Google Cloud."
        else -> "Synchro impossible : ${describe(e)}"
    }

    // ---------- Vidéos ----------
    private fun selectCategoryId(id: String?) { currentCat = id; store.currentCategory = id }

    fun selectCategory(id: String) {
        selectCategoryId(id); refreshVideoList(); loadVideos(false)
    }

    fun setPeriod(d: Int) { days = d; store.days = d; refreshVideoList(); loadVideos(false) }

    /** Vidéos lues par chaîne : 1 unité de quota pour 15 comme pour 50, donc 50 au-delà de 30 jours. */
    val perChannel: Int get() = if (days == 0 || days > 30) 50 else 15

    fun toggleLiveOnly() { liveOnly = !liveOnly; store.liveOnly = liveOnly; refreshVideoList() }

    fun openVideos() { screen = Screen.Videos; refreshVideoList(); loadVideos(false) }

    private fun refreshVideoList() {
        val cat = currentCat ?: run { videos = emptyList(); return }
        val since = if (days == 0) 0L else System.currentTimeMillis() - days * 86_400_000L
        val all = channelsOf(cat).flatMap { videoCache[it]?.items ?: emptyList() }
        val lives = all.filter { it.live == "live" }.sortedByDescending { it.date }
        val upcoming = all.filter { it.live == "upcoming" }.sortedBy { it.start }
        liveCount = lives.size + upcoming.size
        // Les lives passent toujours le filtre de période ; en mode Live : en direct d'abord, puis programmés.
        videos = if (liveOnly) lives + upcoming
        else lives + all.filter { it.live != "live" && (it.live == "upcoming" || it.date >= since) }.sortedByDescending { it.date }
    }

    fun loadVideos(force: Boolean) {
        val cat = currentCat ?: return
        val chans = channelsOf(cat).toList()
        val now = System.currentTimeMillis()
        val n = perChannel
        val stale = chans.filter { c -> videoCache[c].let { force || it == null || it.time < now - CACHE_MS || it.count < n } }
        if (stale.isEmpty() || !loggedIn) return
        viewModelScope.launch {
            loading = "Chargement des vidéos de ${stale.size} chaîne(s)…"; error = null
            try {
                val sem = Semaphore(6)
                coroutineScope {
                    stale.map { ch ->
                        async { sem.withPermit { videoCache[ch] = CachedVideos(System.currentTimeMillis(), api.latestVideos(ch, n), n) } }
                    }.awaitAll()
                }
                checkLives(stale)
            } catch (e: Exception) { handle(e) }
            videoCache.keys.retainAll(assign.keys)
            store.saveVideoCache(videoCache)
            refreshVideoList()
            loading = null
        }
    }

    /** Vérifie si les vidéos les plus récentes de ces chaînes sont en direct ou programmées. */
    private suspend fun checkLives(chans: List<String>) {
        val ids = chans.flatMap { videoCache[it]?.items?.take(LIVE_CHECK) ?: emptyList() }.map { it.id }
        if (ids.isEmpty()) return
        val info = api.liveStatus(ids)
        chans.forEach { ch ->
            val c = videoCache[ch] ?: return@forEach
            videoCache[ch] = c.copy(items = c.items.map { v ->
                val i = info[v.id] ?: return@map v
                when (i.kind) {
                    "live" -> v.copy(live = "live", date = if (i.actualStart > 0) i.actualStart else v.date, start = 0)
                    "upcoming" -> v.copy(live = "upcoming", start = i.scheduledStart)
                    else -> v.copy(live = null, start = 0)
                }
            })
        }
    }

    fun clearCache() { videoCache.clear(); store.clearVideoCache(); refreshVideoList() }

    // ---------- Mise à jour de l'appli ----------
    fun checkUpdate(silent: Boolean = false) {
        if (updateJob?.isActive == true) return
        updateJob = viewModelScope.launch {
            if (!silent) updateStatus = "Recherche d'une mise à jour…"
            try {
                update = Updater.check()
                if (!silent || update != null) {
                    updateStatus = update?.let { "Version ${it.versionName} disponible." } ?: "L'appli est à jour."
                }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                if (!silent) updateStatus = "Vérification impossible : ${describe(e)}"
            }
        }
    }

    /** Télécharge la nouvelle version puis ouvre l'installeur Android. */
    fun startUpdate() {
        val info = update ?: return checkUpdate()
        if (updateJob?.isActive == true) return
        val ctx = getApplication<Application>()
        if (!Updater.canInstall(ctx)) {
            awaitingInstallPermission = true
            updateStatus = "Autorise MyTubeDesk à installer des applis, puis reviens : la mise à jour reprendra toute seule."
            if (!Updater.openInstallPermission(ctx)) {
                updateStatus = "Active l'autorisation dans Paramètres > Ma Fire TV > Options pour les développeurs > " +
                    "Installer des applis inconnues > MyTubeDesk, puis reviens ici."
            }
            return
        }
        updateJob = viewModelScope.launch {
            updateStatus = "Téléchargement de la version ${info.versionName}…"
            updateProgress = 0f
            try {
                val file = Updater.download(ctx, info) { p -> updateProgress = p }
                updateStatus = "Valide l'installation sur l'écran qui s'ouvre."
                Updater.install(ctx, file)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                updateStatus = "Mise à jour impossible : ${describe(e)}"
            } finally {
                updateProgress = null
            }
        }
    }

    // ---------- Erreurs ----------
    private fun handle(e: Exception) {
        if (e is NeedLoginException) { loggedIn = false; syncEnabled = store.syncGranted; error = "Ta connexion a expiré, reconnecte-toi."; return }
        error = describe(e)
    }

    fun describe(e: Exception): String = when {
        e is ApiException && e.reason == "quotaExceeded" ->
            "Quota quotidien de l'API YouTube atteint. Il se réinitialise à 9 h (heure de Paris)."
        e is ApiException -> "Erreur YouTube : ${e.message}"
        e is java.io.IOException -> "Pas de connexion Internet ou serveur injoignable."
        else -> e.message ?: e.toString()
    }

    companion object {
        const val CACHE_MS = 30 * 60 * 1000L
        /** Vidéos vérifiées par chaîne : un live en cours ou programmé est en tête de liste. */
        const val LIVE_CHECK = 5
    }
}
