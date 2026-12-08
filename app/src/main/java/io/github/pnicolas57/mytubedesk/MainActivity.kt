@file:OptIn(ExperimentalLayoutApi::class)

package io.github.pnicolas57.mytubedesk

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.app.UiModeManager
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter

private val Bg = Color(0xFF0F0F0F)
private val Panel = Color(0xFF1C1C1C)
private val Panel2 = Color(0xFF272727)
private val Accent = Color(0xFFE53935)
private val Ok = Color(0xFF43A047)
private val Muted = Color(0xFFAAAAAA)

class MainActivity : ComponentActivity() {
    private val model: AppModel by viewModels()

    override fun onResume() {
        super.onResume()
        model.onResume()
    }

    // Sortie de YouTube TV gérée avant la page web, pour qu'elle marche toujours :
    // touche Menu (☰), ou appui long sur Retour.
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (model.screen == Screen.YouTube) {
            val exit = when (event.keyCode) {
                KeyEvent.KEYCODE_MENU -> true
                // Vidéo lancée depuis la liste : Retour revient directement à la liste.
                KeyEvent.KEYCODE_BACK -> model.tvVideo != null || (event.action == KeyEvent.ACTION_DOWN && event.repeatCount > 0)
                else -> false
            }
            if (exit) {
                if (event.action == KeyEvent.ACTION_UP || event.repeatCount > 0) model.openVideos()
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    // En quittant l'appli (bouton Accueil), on ne reste pas bloqué dans YouTube TV à la réouverture.
    override fun onStop() {
        super.onStop()
        if (model.screen == Screen.YouTube) model.openVideos()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Accent, background = Bg, surface = Panel)) {
                Surface(Modifier.fillMaxSize(), color = Bg, contentColor = Color.White) { App(model) }
            }
        }
    }
}

// ---------- Éléments de base, lisibles à la télécommande ----------

/** Bouton qui affiche un contour rouge quand il a le focus (télécommande TV). */
@Composable
fun Pill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    selected: Boolean = false,
    color: Color = Panel2,
    selectedColor: Color = Color.White,
    small: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(20.dp),
        color = if (selected) selectedColor else color,
        contentColor = if (selected && selectedColor == Color.White) Color.Black else Color.White,
        border = BorderStroke(2.dp, if (focused) Accent else Color(0xFF3A3A3A)),
        modifier = modifier.onFocusChanged { focused = it.isFocused },
    ) {
        Text(
            text,
            fontSize = if (small) 13.sp else 15.sp,
            modifier = Modifier.padding(horizontal = if (small) 10.dp else 14.dp, vertical = if (small) 5.dp else 8.dp),
        )
    }
}

@Composable
fun Banner(text: String, error: Boolean) {
    Text(
        text,
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .background(if (error) Color(0xFF2A1616) else Color(0xFF2A2216), RoundedCornerShape(10.dp))
            .padding(12.dp),
    )
}

/** Vrai sur Fire TV / Android TV. */
fun isTv(ctx: Context): Boolean {
    val ui = ctx.getSystemService(Context.UI_MODE_SERVICE) as UiModeManager
    return ui.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
        ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
        ctx.packageManager.hasSystemFeature("amazon.hardware.fire_tv")
}

/**
 * Champ texte. Sur téléphone : champ classique.
 * Sur TV : un bouton qui affiche la valeur ; le clavier ne s'ouvre qu'après un appui sur OK,
 * dans une petite fenêtre, pour que la télécommande puisse passer dessus sans s'arrêter.
 */
@Composable
fun TextInput(
    value: String,
    onChange: (String) -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
    label: Boolean = false,
    onSubmit: ((String) -> Unit)? = null,
    hidden: Boolean = false,
) {
    val ctx = LocalContext.current
    val tv = remember { isTv(ctx) }
    val mask = if (hidden) PasswordVisualTransformation() else VisualTransformation.None
    val keyType = if (hidden) KeyboardType.Password else KeyboardType.Text
    if (!tv) {
        OutlinedTextField(
            value, onChange, singleLine = true, modifier = modifier,
            label = if (label) ({ Text(hint) }) else null,
            placeholder = if (label) null else ({ Text(hint) }),
            visualTransformation = mask,
            keyboardOptions = KeyboardOptions(keyboardType = keyType, imeAction = if (onSubmit != null) ImeAction.Done else ImeAction.Default),
            keyboardActions = KeyboardActions(onDone = { onSubmit?.invoke(value) }),
        )
        return
    }
    var editing by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = { editing = true },
        shape = RoundedCornerShape(8.dp),
        color = Panel2,
        border = BorderStroke(2.dp, if (focused) Accent else Color(0xFF3A3A3A)),
        modifier = modifier.widthIn(min = 220.dp).onFocusChanged { focused = it.isFocused },
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp)) {
            if (label && value.isNotEmpty()) Text(hint, color = Muted, fontSize = 12.sp)
            Text(
                when {
                    value.isEmpty() -> "✎  $hint"
                    hidden -> "•".repeat(minOf(value.length, 16))
                    else -> value
                }, color = if (value.isEmpty()) Muted else Color.White,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
    if (editing) {
        var text by remember { mutableStateOf(value) }
        val fr = remember { FocusRequester() }
        val confirm = { onChange(text); onSubmit?.invoke(text); editing = false }
        AlertDialog(
            onDismissRequest = { editing = false },
            title = { Text(hint) },
            text = {
                OutlinedTextField(
                    text, { text = it }, singleLine = true, modifier = Modifier.fillMaxWidth().focusRequester(fr),
                    visualTransformation = mask,
                    keyboardOptions = KeyboardOptions(keyboardType = keyType, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { confirm() }),
                )
            },
            confirmButton = { TextButton({ confirm() }) { Text("OK") } },
            dismissButton = { TextButton({ editing = false }) { Text("Annuler") } },
        )
        LaunchedEffect(Unit) { fr.requestFocus() }
    }
}

// ---------- Application ----------

@Composable
fun App(m: AppModel) {
    if (m.screen == Screen.YouTube) {
        // YouTube TV en plein écran ; la touche Menu (☰) ramène aux vidéos.
        YouTubeTvScreen(videoId = m.tvVideo, onExit = { m.openVideos() })
        return
    }
    if (m.screen != Screen.Videos) BackHandler { m.openVideos() }
    Column(Modifier.fillMaxSize()) {
        TopBar(m)
        Column(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
            m.error?.let { Banner(it, true) }
            m.loading?.let { Banner(it, false) }
            when {
                m.deviceCode?.grant == Grant.Drive -> LoginScreen(m)
                !m.hasClient || m.screen == Screen.Settings -> SettingsScreen(m)
                !m.loggedIn -> LoginScreen(m)
                m.screen == Screen.Classify -> ClassifyScreen(m)
                else -> VideosScreen(m)
            }
        }
    }
}

@Composable
fun TopBar(m: AppModel) {
    FlowRow(
        Modifier.fillMaxWidth().background(Panel).padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text("MyTube", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        Text("Desk", fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Accent, modifier = Modifier.padding(end = 12.dp))
        Pill("Vidéos", { m.openVideos() }, selected = m.screen == Screen.Videos, small = true)
        Pill("Classer", { m.screen = Screen.Classify }, selected = m.screen == Screen.Classify, small = true)
        Pill("Réglages", { m.screen = Screen.Settings }, selected = m.screen == Screen.Settings, small = true)
        val tv = isTv(LocalContext.current)
        if (tv) Pill("▶ YouTube", { m.openYouTube() }, small = true)
        m.update?.let { u ->
            Pill("⬆ Mettre à jour (${u.versionName})", { m.screen = Screen.Settings; m.startUpdate() }, selected = true, selectedColor = Ok)
        }
    }
}

// ---------- Connexion ----------

@Composable
fun LoginScreen(m: AppModel) {
    val ctx = LocalContext.current
    val dc = m.deviceCode
    LazyColumn(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxSize()) {
        item {
            Spacer(Modifier.height(16.dp))
            if (dc == null) {
                Text("Connecte ton compte YouTube", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text("Accès en lecture seule à tes abonnements.", color = Muted)
                Spacer(Modifier.height(20.dp))
                Pill("Se connecter", { m.startLogin() }, selected = true, selectedColor = Accent)
            } else {
                if (dc.grant == Grant.Drive) {
                    Text("Étape 2 : synchro des catégories", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Google demande un second code pour l'accès au fichier mytubedesk.json de ton Drive " +
                            "(il refuse YouTube et Drive dans la même autorisation).",
                        color = Muted,
                    )
                    Spacer(Modifier.height(12.dp))
                }
                Text("Sur ton téléphone ou ton ordinateur, ouvre", color = Muted)
                Text(dc.verificationUrl, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text("et saisis ce code :", color = Muted)
                Text(dc.userCode, fontSize = 40.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp)
                Spacer(Modifier.height(12.dp))
                val qr = remember(dc.verificationUrl) { qrBitmap(dc.verificationUrl) }
                Image(qr.asImageBitmap(), "QR code", Modifier.size(180.dp).clip(RoundedCornerShape(8.dp)))
                Spacer(Modifier.height(12.dp))
                Text(
                    if (dc.grant == Grant.Drive) "Choisis le même compte Google puis autorise l'accès. Cet écran se met à jour tout seul."
                    else "Choisis ton compte YouTube puis autorise l'accès. Cet écran se met à jour tout seul.",
                    color = Muted,
                )
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Pill("Copier le code", {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("code", dc.userCode))
                        Toast.makeText(ctx, "Code copié", Toast.LENGTH_SHORT).show()
                    })
                    Pill("Ouvrir la page", { openUrl(ctx, dc.verificationUrl) })
                    Pill(if (dc.grant == Grant.Drive) "Plus tard" else "Annuler", { m.cancelLogin() })
                }
            }
        }
    }
}

fun qrBitmap(text: String): Bitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, 360, 360)
    val bmp = Bitmap.createBitmap(matrix.width, matrix.height, Bitmap.Config.RGB_565)
    for (x in 0 until matrix.width) for (y in 0 until matrix.height) {
        bmp.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
    }
    return bmp
}

// ---------- Vidéos ----------

@Composable
fun VideosScreen(m: AppModel) {
    val ctx = LocalContext.current
    val tv = remember { isTv(ctx) }
    if (m.categories.isEmpty()) {
        Text("Crée d'abord des catégories dans « Classer ».", color = Muted); return
    }
    var choosingPeriod by remember { mutableStateOf(false) }
    Column {
        // Une seule ligne : catégories (défilent à la télécommande), puis période, Live et actualisation.
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            items(m.categories, key = { it.id }) { c ->
                Pill(c.name, { m.selectCategory(c.id) }, selected = c.id == m.currentCat, small = true)
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Pill("Période : ${periodLabel(m.days)} ▾", { choosingPeriod = true }, small = true)
            Pill("● Live" + if (m.liveCount > 0) " (${m.liveCount})" else "", { m.toggleLiveOnly() }, selected = m.liveOnly, small = true)
            Pill("⟳", { m.loadVideos(true) }, small = true)
        }
        if (choosingPeriod) {
            AlertDialog(
                onDismissRequest = { choosingPeriod = false },
                title = { Text("Période") },
                text = {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        periods.forEach { (d, label) ->
                            Pill(label, { m.setPeriod(d); choosingPeriod = false }, selected = m.days == d)
                        }
                    }
                },
                confirmButton = { TextButton({ choosingPeriod = false }) { Text("Fermer") } },
            )
        }
        Spacer(Modifier.height(8.dp))
        val cat = m.currentCat
        if (cat != null && m.channelsOf(cat).isEmpty()) {
            Text("Aucune chaîne dans cette catégorie pour l'instant.", color = Muted)
        } else if (m.videos.isEmpty() && m.loading == null) {
            Text(if (m.liveOnly) "Aucun live en cours ou programmé dans cette catégorie." else "Aucune vidéo sur cette période.", color = Muted)
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(170.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            // Sur TV, la vidéo se lit dans MyTubeDesk (YouTube TV intégré) ; sur téléphone, dans l'appli YouTube.
            items(m.videos, key = { it.id }) { v -> VideoCard(v) { if (tv) m.playInApp(v.id) else openVideo(ctx, v.id) } }
        }
    }
}

@Composable
fun VideoCard(v: Video, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Surface(
        onClick = onClick,
        color = if (focused) Panel2 else Color.Transparent,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(2.dp, if (focused) Accent else Color.Transparent),
        modifier = Modifier.onFocusChanged { focused = it.isFocused },
    ) {
        Column(Modifier.padding(4.dp)) {
            Box {
                AsyncImage(
                    model = v.thumb, contentDescription = null, contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(Panel2),
                )
                if (v.live != null) Text(
                    if (v.live == "live") "EN DIRECT" else "PROGRAMMÉ",
                    color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.BottomStart).padding(5.dp)
                        .background(if (v.live == "live") Accent else Color(0xCC000000), RoundedCornerShape(3.dp))
                        .padding(horizontal = 5.dp, vertical = 1.dp),
                )
            }
            Text(
                v.title, fontWeight = FontWeight.Medium, fontSize = 13.sp, lineHeight = 16.sp,
                maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 5.dp, bottom = 2.dp),
            )
            Text("${v.channel} · ${videoMeta(v)}", color = Muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

private val periods = listOf(
    1 to "24 h", 3 to "3 jours", 7 to "7 jours", 14 to "14 jours", 30 to "30 jours",
    90 to "3 mois", 180 to "6 mois", 365 to "1 an", 0 to "Tout",
)

fun periodLabel(days: Int) = periods.firstOrNull { it.first == days }?.second ?: "$days jours"

fun videoMeta(v: Video): String = when (v.live) {
    "live" -> "en direct depuis " + relative(v.date).removePrefix("il y a ")
    "upcoming" -> if (v.start > 0) "début " + SimpleDateFormat("EEE d MMM HH:mm", Locale.FRENCH).format(Date(v.start)) else "programmé"
    else -> relative(v.date)
}

fun relative(t: Long): String {
    val s = (System.currentTimeMillis() - t) / 1000
    return when {
        s < 3600 -> "il y a ${maxOf(1, s / 60)} min"
        s < 86400 -> "il y a ${s / 3600} h"
        else -> (s / 86400).let { "il y a $it jour${if (it > 1) "s" else ""}" }
    }
}

// ---------- Classer ----------

@Composable
fun ClassifyScreen(m: AppModel) {
    var newCat by remember { mutableStateOf("") }
    var query by remember { mutableStateOf("") }
    var onlyUnclassified by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf<Category?>(null) }
    var deleting by remember { mutableStateOf<Category?>(null) }

    val shown = m.subs.filter {
        (query.isBlank() || it.title.contains(query, ignoreCase = true)) &&
            (!onlyUnclassified || m.assign[it.id].isNullOrEmpty())
    }
    val unclassified = m.subs.count { m.assign[it.id].isNullOrEmpty() }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(12.dp)).padding(14.dp)) {
                Text("Mes catégories", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                if (m.categories.isEmpty()) Text("Aucune catégorie.", color = Muted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    m.categories.forEach { c ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.background(Panel2, RoundedCornerShape(20.dp)).padding(start = 12.dp, end = 4.dp),
                        ) {
                            Text("${c.name} (${m.channelsOf(c.id).size})")
                            TextButton({ renaming = c }) { Text("✎", color = Muted) }
                            TextButton({ deleting = c }) { Text("✕", color = Muted) }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextInput(
                        newCat, { newCat = it }, "Nouvelle catégorie (ex. Échecs)",
                        modifier = Modifier.weight(1f),
                        onSubmit = { m.addCategory(it); newCat = "" },
                    )
                    Pill("Ajouter", { m.addCategory(newCat); newCat = "" }, selected = true, selectedColor = Accent)
                }
            }
            Spacer(Modifier.height(12.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                TextInput(query, { query = it }, "Rechercher une chaîne…")
                Pill("Non classées ($unclassified)", { onlyUnclassified = !onlyUnclassified }, selected = onlyUnclassified, small = true)
                Pill(if (m.subs.isEmpty()) "Charger mes abonnements" else "Recharger", { m.loadSubscriptions() }, small = true)
                if (m.subs.isNotEmpty()) Text("${m.subs.size} abonnements", color = Muted, fontSize = 13.sp)
            }
            Spacer(Modifier.height(8.dp))
            if (m.subs.isNotEmpty() && m.categories.isEmpty()) {
                Text("Ajoute une catégorie, puis touche son nom à côté de chaque chaîne.", color = Muted)
            }
        }
        items(shown, key = { it.id }) { ch ->
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            ) {
                AsyncImage(
                    ch.thumb, null,
                    modifier = Modifier.size(40.dp).clip(CircleShape).background(Panel2),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(ch.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        m.categories.forEach { c ->
                            Pill(
                                c.name, { m.toggle(ch.id, c.id) },
                                selected = m.assign[ch.id]?.contains(c.id) == true,
                                color = Color.Transparent, selectedColor = Ok, small = true,
                            )
                        }
                    }
                }
            }
            HorizontalDivider(color = Color(0xFF262626))
        }
    }

    renaming?.let { c ->
        var name by remember(c.id) { mutableStateOf(c.name) }
        AlertDialog(
            onDismissRequest = { renaming = null },
            title = { Text("Renommer la catégorie") },
            text = { OutlinedTextField(name, { name = it }, singleLine = true) },
            confirmButton = { TextButton({ m.renameCategory(c.id, name); renaming = null }) { Text("Enregistrer") } },
            dismissButton = { TextButton({ renaming = null }) { Text("Annuler") } },
        )
    }
    deleting?.let { c ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Supprimer « ${c.name} » ?") },
            text = { Text("Les chaînes restent dans tes abonnements YouTube.") },
            confirmButton = { TextButton({ m.deleteCategory(c.id); deleting = null }) { Text("Supprimer") } },
            dismissButton = { TextButton({ deleting = null }) { Text("Annuler") } },
        )
    }
}

// ---------- Réglages ----------

@Composable
fun SettingsScreen(m: AppModel) {
    // Les identifiants enregistrés ne sont jamais réaffichés : on ne saisit que de nouvelles valeurs.
    var id by remember { mutableStateOf("") }
    var secret by remember { mutableStateOf("") }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(12.dp)).padding(14.dp)) {
                Text("Identifiants Google", fontWeight = FontWeight.Bold)
                Text(
                    "Client OAuth de type « TV et périphériques à saisie limitée » (voir le README). " +
                        "Déjà fournis si l'APK a été compilé avec tes secrets GitHub. Ils ne sont jamais affichés : " +
                        "saisis-en de nouveaux seulement pour les remplacer.",
                    color = Muted, fontSize = 13.sp,
                )
                Spacer(Modifier.height(6.dp))
                Text("ID client : ${m.store.clientIdStatus()}", fontSize = 13.sp)
                Text("Code secret : ${m.store.clientSecretStatus()}", fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                TextInput(id, { id = it }, "Nouvel ID client", Modifier.fillMaxWidth(), label = true, hidden = true)
                Spacer(Modifier.height(8.dp))
                TextInput(secret, { secret = it }, "Nouveau code secret", Modifier.fillMaxWidth(), label = true, hidden = true)
                Spacer(Modifier.height(8.dp))
                Pill("Enregistrer", {
                    m.saveClient(id, secret); id = ""; secret = ""
                    if (m.hasClient) m.screen = if (m.categories.isEmpty()) Screen.Classify else Screen.Videos
                }, selected = true, selectedColor = Accent)
            }
        }
        item {
            Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(12.dp)).padding(14.dp)) {
                Text("Compte", fontWeight = FontWeight.Bold)
                Text(
                    "Tes catégories sont enregistrées dans un fichier mytubedesk.json sur ton Google Drive : " +
                        "classe sur ton téléphone ou ton PC, elles arrivent toutes seules sur la TV.",
                    color = Muted, fontSize = 13.sp,
                )
                m.syncStatus?.let { Text(it, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (m.loggedIn && m.syncEnabled) Pill("Synchroniser maintenant", { m.syncNow() })
                    if (m.loggedIn && !m.syncEnabled) Pill("Activer la synchro", { m.startSyncLogin() }, selected = true, selectedColor = Accent)
                    if (m.loggedIn) Pill("Se déconnecter", { m.logout() })
                    Pill("Vider le cache des vidéos", { m.clearCache() })
                }
            }
        }
        item {
            Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(12.dp)).padding(14.dp)) {
                Text("Mise à jour", fontWeight = FontWeight.Bold)
                Text("Version installée : ${BuildConfig.VERSION_NAME}", color = Muted, fontSize = 13.sp)
                m.updateStatus?.let { Text(it, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
                m.updateProgress?.let { p ->
                    LinearProgressIndicator(
                        progress = { p }, color = Accent, trackColor = Panel2,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val u = m.update
                    if (u != null) Pill("Installer la version ${u.versionName}", { m.startUpdate() }, selected = true, selectedColor = Ok)
                    Pill("Rechercher une mise à jour", { m.checkUpdate() })
                }
            }
        }
    }
}

// ---------- Ouverture dans YouTube ----------

private val youtubeApps = listOf("com.amazon.firetv.youtube", "com.google.android.youtube.tv", "com.google.android.youtube")

fun openVideo(ctx: Context, id: String) {
    val uri = Uri.parse("https://www.youtube.com/watch?v=$id")
    val installed = youtubeApps.firstOrNull { isInstalled(ctx, it) }
    val intent = Intent(Intent.ACTION_VIEW, uri).apply { installed?.let { setPackage(it) } }
    try {
        ctx.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        try {
            ctx.startActivity(Intent(Intent.ACTION_VIEW, uri))
        } catch (e2: ActivityNotFoundException) {
            Toast.makeText(ctx, "Aucune appli pour ouvrir YouTube", Toast.LENGTH_LONG).show()
        }
    }
}

fun openUrl(ctx: Context, url: String) {
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(ctx, "Pas de navigateur : ouvre $url sur ton téléphone", Toast.LENGTH_LONG).show()
    }
}

@Suppress("DEPRECATION")
private fun isInstalled(ctx: Context, pkg: String) = try {
    ctx.packageManager.getPackageInfo(pkg, 0); true
} catch (e: PackageManager.NameNotFoundException) {
    false
}
