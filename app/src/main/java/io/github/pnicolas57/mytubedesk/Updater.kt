package io.github.pnicolas57.mytubedesk

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

data class UpdateInfo(val versionCode: Int, val versionName: String, val apkUrl: String, val size: Long)

/**
 * Mise à jour de l'appli depuis les Releases GitHub, sans passer par Downloader.
 * Le workflow publie chaque APK sous le tag v0.1.<numéro> avec versionCode = <numéro>.
 */
object Updater {
    private const val LATEST = "https://api.github.com/repos/pnicolas57/mytubedesk/releases/latest"
    private const val APK_NAME = "mytubedesk.apk"

    /** Renvoie la dernière version publiée si elle est plus récente que celle installée, sinon null. */
    suspend fun check(): UpdateInfo? = withContext(Dispatchers.IO) {
        val c = URL(LATEST).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 15_000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "MyTubeDesk")
        try {
            if (c.responseCode != 200) throw IOException("GitHub a répondu ${c.responseCode}")
            val j = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val tag = j.getString("tag_name").removePrefix("v")
            val code = tag.substringAfterLast('.').toIntOrNull() ?: return@withContext null
            val assets = j.getJSONArray("assets")
            val asset = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.optString("name") == APK_NAME } ?: return@withContext null
            if (code <= BuildConfig.VERSION_CODE) null
            else UpdateInfo(code, tag, asset.getString("browser_download_url"), asset.optLong("size"))
        } finally {
            c.disconnect()
        }
    }

    private fun apkFile(ctx: Context): File {
        val dir = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "updates")
        dir.mkdirs()
        return File(dir, APK_NAME)
    }

    /** Supprime l'APK téléchargé lors d'une mise à jour précédente. */
    fun cleanup(ctx: Context) {
        runCatching { apkFile(ctx).delete() }
    }

    /** Vrai si l'appli a le droit d'installer des APK (réglage « applis inconnues », Android 8+). */
    fun canInstall(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ctx.packageManager.canRequestPackageInstalls()

    /** Ouvre l'écran système où l'on autorise MyTubeDesk à installer des applis. Renvoie false s'il n'existe pas. */
    fun openInstallPermission(ctx: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
        val intents = listOf(
            Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}")),
            Intent(Settings.ACTION_SECURITY_SETTINGS),
        )
        for (i in intents) {
            try {
                ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return true
            } catch (e: ActivityNotFoundException) {
            } catch (e: SecurityException) {
            }
        }
        return false
    }

    /** Télécharge l'APK et vérifie qu'il s'agit bien d'une version plus récente de MyTubeDesk. */
    suspend fun download(ctx: Context, info: UpdateInfo, progress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val file = apkFile(ctx)
        val tmp = File(file.parentFile, "$APK_NAME.part")
        val c = URL(info.apkUrl).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000; c.readTimeout = 30_000
        c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "MyTubeDesk")
        try {
            if (c.responseCode != 200) throw IOException("Téléchargement impossible (${c.responseCode})")
            val total = c.contentLengthLong.takeIf { it > 0 } ?: info.size
            c.inputStream.use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) progress((done.toFloat() / total).coerceAtMost(1f))
                    }
                }
            }
        } catch (e: Exception) {
            tmp.delete(); throw e
        } finally {
            c.disconnect()
        }
        file.delete()
        if (!tmp.renameTo(file)) throw IOException("Impossible d'enregistrer la mise à jour")

        @Suppress("DEPRECATION")
        val pi = ctx.packageManager.getPackageArchiveInfo(file.path, 0)
        @Suppress("DEPRECATION")
        val code = pi?.let { if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) it.longVersionCode else it.versionCode.toLong() }
        if (pi == null || pi.packageName != ctx.packageName || (code ?: 0) <= BuildConfig.VERSION_CODE) {
            file.delete(); throw IOException("Le fichier téléchargé n'est pas une mise à jour valide")
        }
        file
    }

    /** Ouvre l'installeur Android sur l'APK téléchargé. */
    fun install(ctx: Context, file: File) {
        val uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N)
            FileProvider.getUriForFile(ctx, "${ctx.packageName}.updates", file)
        else Uri.fromFile(file)
        @Suppress("DEPRECATION")
        val intent = Intent(Intent.ACTION_INSTALL_PACKAGE)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            ctx.startActivity(intent)
        } catch (e: ActivityNotFoundException) {
            ctx.startActivity(
                Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}
