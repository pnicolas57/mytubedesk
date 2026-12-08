package io.github.pnicolas57.mytubedesk

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.view.View
import android.widget.FrameLayout
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.ScriptHandler
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

/**
 * Lecteur intégré : la vidéo se lit dans MyTubeDesk (lecteur YouTube officiel « embed »),
 * sans passer par l'appli YouTube. Retour ramène toujours à la liste.
 * Si la chaîne interdit la lecture intégrée, la vidéo s'ouvre dans l'appli YouTube.
 *
 * Télécommande : OK = lecture/pause, ◀ ▶ = −10 s / +10 s, Retour = revenir à la liste.
 */
// Vidéo noire muette d'une demi-seconde (1,5 Ko), utilisée pour contourner un bug de Fire OS (voir warmup()).
private const val WARMUP_MP4 = "data:video/mp4;base64,AAAAIGZ0eXBpc29tAAACAGlzb21pc28yYXZjMW1wNDEAAAM2bW9vdgAAAGxtdmhkAAAAAAAAAAAAAAAAAAAD6AAAAfQAAQAAAQAAAAAAAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAgAAAmB0cmFrAAAAXHRraGQAAAADAAAAAAAAAAAAAAABAAAAAAAAAfQAAAAAAAAAAAAAAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAAABAAAAAAEAAAAAkAAAAAAAkZWR0cwAAABxlbHN0AAAAAAAAAAEAAAH0AAAAAAABAAAAAAHYbWRpYQAAACBtZGhkAAAAAAAAAAAAAAAAAAAoAAAAFABVxAAAAAAALWhkbHIAAAAAAAAAAHZpZGUAAAAAAAAAAAAAAABWaWRlb0hhbmRsZXIAAAABg21pbmYAAAAUdm1oZAAAAAEAAAAAAAAAAAAAACRkaW5mAAAAHGRyZWYAAAAAAAAAAQAAAAx1cmwgAAAAAQAAAUNzdGJsAAAAt3N0c2QAAAAAAAAAAQAAAKdhdmMxAAAAAAAAAAEAAAAAAAAAAAAAAAAAAAAAAEAAJABIAAAASAAAAAAAAAABFUxhdmM2MC4zMS4xMDIgbGlieDI2NAAAAAAAAAAAAAAAGP//AAAALWF2Y0MBQsAK/+EAFmdCwAraEf58BEAAAAMAQAAABQPEiagBAARozjyAAAAAEHBhc3AAAAABAAAAAQAAABRidHJ0AAAAAAAALCAAACwgAAAAGHN0dHMAAAAAAAAAAQAAAAUAAAQAAAAAFHN0c3MAAAAAAAAAAQAAAAEAAAAcc3RzYwAAAAAAAAABAAAAAQAAAAUAAAABAAAAKHN0c3oAAAAAAAAAAAAAAAUAAAKaAAAACgAAAAoAAAAKAAAACgAAABRzdGNvAAAAAAAAAAEAAANmAAAAYnVkdGEAAABabWV0YQAAAAAAAAAhaGRscgAAAAAAAAAAbWRpcmFwcGwAAAAAAAAAAAAAAAAtaWxzdAAAACWpdG9vAAAAHWRhdGEAAAABAAAAAExhdmY2MC4xNi4xMDAAAAAIZnJlZQAAAsptZGF0AAACewYF//933EXpvebZSLeWLNgg2SPu73gyNjQgLSBjb3JlIDE2NCByMzEwOCAzMWUxOWY5IC0gSC4yNjQvTVBFRy00IEFWQyBjb2RlYyAtIENvcHlsZWZ0IDIwMDMtMjAyMyAtIGh0dHA6Ly93d3cudmlkZW9sYW4ub3JnL3gyNjQuaHRtbCAtIG9wdGlvbnM6IGNhYmFjPTAgcmVmPTEgZGVibG9jaz0xOjA6MCBhbmFseXNlPTB4MToweDEgbWU9aGV4IHN1Ym1lPTIgcHN5PTEgcHN5X3JkPTEuMDA6MC4wMCBtaXhlZF9yZWY9MCBtZV9yYW5nZT0xNiBjaHJvbWFfbWU9MSB0cmVsbGlzPTAgOHg4ZGN0PTAgY3FtPTAgZGVhZHpvbmU9MjEsMTEgZmFzdF9wc2tpcD0xIGNocm9tYV9xcF9vZmZzZXQ9MCB0aHJlYWRzPTEgbG9va2FoZWFkX3RocmVhZHM9MSBzbGljZWRfdGhyZWFkcz0wIG5yPTAgZGVjaW1hdGU9MSBpbnRlcmxhY2VkPTAgYmx1cmF5X2NvbXBhdD0wIHN0aXRjaGFibGU9MSBjb25zdHJhaW5lZF9pbnRyYT0wIGJmcmFtZXM9MCB3ZWlnaHRwPTAga2V5aW50PTI1MCBrZXlpbnRfbWluPTEwIHNjZW5lY3V0PTQwIGludHJhX3JlZnJlc2g9MCByY19sb29rYWhlYWQ9MTAgcmM9Y3JmIG1idHJlZT0xIGNyZj0yMy4wIHFjb21wPTAuNjAgcXBtaW49MCBxcG1heD02OSBxcHN0ZXA9NCBpcF9yYXRpbz0xLjQwIGFxPTE6MS4wMACAAAAAF2WIhAS///8PRQABIF8nJyddddddddeAAAAABkGaIBLxsAAAAAZBmkAS8bAAAAAGQZpgEfGwAAAABkGagBDxsA=="

/**
 * Limiteur de flux, injecté dans le lecteur YouTube avant son démarrage (principe de l'extension « h264ify ») :
 * YouTube demande au navigateur quels formats il sait lire ; on répond « non » au VP9/AV1, au-delà de 30 images/s
 * et au-delà de la résolution choisie. YouTube choisit alors un flux H.264 (décodé par la puce vidéo des Fire TV)
 * à la bonne résolution.
 */
private fun streamLimiter(maxHeight: Int) = """
(function () {
  var MAX = $maxHeight;
  function refused(t) {
    if (typeof t !== 'string') return false;
    var l = t.toLowerCase();
    if (/vp0?9|vp8|av01|av1/.test(l)) return true;
    var f = /framerate=(\d+)/.exec(l); if (f && +f[1] > 30) return true;
    var h = /height=(\d+)/.exec(l); if (h && +h[1] > MAX) return true;
    var w = /width=(\d+)/.exec(l); if (w && +w[1] > Math.ceil(MAX * 16 / 9)) return true;
    return false;
  }
  ['MediaSource', 'ManagedMediaSource', 'WebKitMediaSource'].forEach(function (n) {
    var M = window[n];
    if (M && M.isTypeSupported) {
      var orig = M.isTypeSupported.bind(M);
      M.isTypeSupported = function (t) { return refused(t) ? false : orig(t); };
    }
  });
  var cpt = HTMLMediaElement.prototype.canPlayType;
  HTMLMediaElement.prototype.canPlayType = function (t) { return refused(t) ? '' : cpt.call(this, t); };
})();
""".trimIndent()

private val youtubeOrigins = setOf("https://www.youtube.com", "https://www.youtube-nocookie.com")

private fun playerHtml(id: String, fireTv: Boolean, start: Int) = """
<!DOCTYPE html>
<html><head><meta name="viewport" content="width=device-width, initial-scale=1">
<style>html,body{margin:0;height:100%;background:transparent;overflow:hidden}#p{position:fixed;left:0;top:0;width:100vw;height:100vh;border:0}</style>
</head><body><div id="p"></div>
<script>
var player;
function onYouTubeIframeAPIReady() {
  player = new YT.Player('p', {
    width: '100%', height: '100%', videoId: '$id',
    playerVars: { autoplay: 1, controls: 1, rel: 0, playsinline: 1, fs: 1, iv_load_policy: 3, start: $start,
                  origin: 'https://pnicolas57.github.io' },
    events: {
      onReady: function (e) { e.target.playVideo(); },
      onError: function (e) { MyTube.error(e.data); },
      onStateChange: function (e) { if (e.data === 0) MyTube.ended(); }
    }
  });
}
function mtToggle() { if (!player) return; if (player.getPlayerState() === 1) player.pauseVideo(); else player.playVideo(); }
function mtSeek(d) { if (!player) return; player.seekTo(Math.max(0, player.getCurrentTime() + d), true); }
</script>
<script>
// Bug de la vue web de Fire OS : le PREMIER flux vidéo d'une page est placé dans une couche d'affichage
// sous la page (on entend le son sans voir l'image) ; les suivants s'affichent normalement.
// On lit donc d'abord une minuscule vidéo invisible, gardée dans la page, puis on charge le lecteur YouTube.
function loadYouTube() {
  var s = document.createElement('script');
  s.src = 'https://www.youtube.com/iframe_api';
  document.body.appendChild(s);
}
function warmup(next) {
  var v = document.createElement('video'), done = false;
  v.muted = true; v.setAttribute('playsinline', ''); v.src = '$WARMUP_MP4';
  v.style.cssText = 'position:fixed;left:0;top:0;width:2px;height:2px;opacity:0.01;pointer-events:none';
  document.body.appendChild(v);
  function fin() { if (done) return; done = true; try { v.pause(); } catch (e) {} next(); }
  v.onended = fin; v.onerror = fin; setTimeout(fin, 2000);
  var p = v.play(); if (p && p.catch) p.catch(fin);
}
if ($fireTv) warmup(loadYouTube); else loadYouTube();
</script>
</body></html>
""".trimIndent()

/** Qualités proposées, de la plus basse à la plus haute ; 0 = automatique. */
val videoQualities = listOf(360, 480, 720, 1080, 0)

fun qualityLabel(q: Int) = if (q == 0) "Auto" else "${q}p"

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PlayerScreen(videoId: String, quality: Int, onQuality: (Int) -> Unit, onExit: () -> Unit) {
    val ctx = LocalContext.current
    val main = remember { Handler(Looper.getMainLooper()) }
    val focus = remember { FocusRequester() }
    var current by remember { mutableIntStateOf(quality) }
    // Conteneur : la vue web, plus l'éventuelle vue « plein écran » fournie par le lecteur.
    val container = remember(videoId) { FrameLayout(ctx).apply { setBackgroundColor(Color.TRANSPARENT) } }
    val web = remember(videoId) {
        WebView(ctx).apply {
            // Fond transparent : sur Fire TV, l'image vidéo peut être affichée dans une couche placée
            // derrière l'appli ; un fond opaque la cache (on entend le son sans voir l'image).
            setBackgroundColor(Color.TRANSPARENT)
            // Les touches passent par Compose (voir onPreviewKeyEvent) et sont transmises au lecteur.
            isFocusable = false
            isFocusableInTouchMode = false
            // Pas de setLayerType(HARDWARE) : il empêche l'image vidéo de s'afficher (son seul) sur Fire TV.
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            webChromeClient = object : WebChromeClient() {
                private var custom: View? = null
                private var callback: CustomViewCallback? = null

                // Plein écran du lecteur : la vidéo est alors affichée dans une vue Android à part.
                override fun onShowCustomView(view: View, cb: CustomViewCallback) {
                    custom?.let { container.removeView(it) }
                    custom = view; callback = cb
                    container.addView(view, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
                }

                override fun onHideCustomView() {
                    custom?.let { container.removeView(it) }
                    custom = null
                    callback?.onCustomViewHidden(); callback = null
                }
            }
            addJavascriptInterface(object {
                @JavascriptInterface
                fun error(code: Int) = main.post {
                    // 101 / 150 / 152 : lecture intégrée interdite par la chaîne ; 5 / 153 : lecteur indisponible.
                    Toast.makeText(ctx, "Lecture intégrée impossible pour cette vidéo : ouverture dans YouTube", Toast.LENGTH_LONG).show()
                    onExit()
                    openVideo(ctx, videoId)
                }

                @JavascriptInterface
                fun ended() = main.post { onExit() }
            }, "MyTube")
        }
    }
    // Limiteur de flux : remplacé à chaque changement de qualité, puis la vidéo est rechargée là où on en était.
    val limiter = remember(videoId) { arrayOfNulls<ScriptHandler>(1) }
    val limiterSupported = remember { WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT) }
    fun load(q: Int, start: Int) {
        limiter[0]?.remove(); limiter[0] = null
        if (q != 0 && limiterSupported) {
            limiter[0] = WebViewCompat.addDocumentStartJavaScript(web, streamLimiter(q), youtubeOrigins)
        }
        web.loadDataWithBaseURL("https://pnicolas57.github.io/mytubedesk/", playerHtml(videoId, isTv(ctx), start), "text/html", "utf-8", null)
    }
    remember(videoId) { load(quality, 0); true }
    BackHandler { onExit() }
    val activity = ctx as? Activity
    DisposableEffect(web) {
        // Fenêtre transparente pendant la lecture (même raison que le fond de la vue web).
        val oldBackground = activity?.window?.decorView?.background
        activity?.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        container.addView(web, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        Toast.makeText(ctx, "OK : pause · ◀ ▶ : −10 s / +10 s · ▲ ▼ : qualité (${qualityLabel(quality)}) · Retour : liste", Toast.LENGTH_LONG).show()
        onDispose {
            activity?.window?.setBackgroundDrawable(oldBackground)
            container.removeAllViews()
            web.loadUrl("about:blank")
            web.destroy()
        }
    }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Box(
        Modifier.fillMaxSize()
            .focusRequester(focus)
            .focusable()
            .onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val js = when (e.key) {
                    Key.DirectionCenter, Key.Enter, Key.NumPadEnter, Key.MediaPlayPause, Key.Spacebar -> "mtToggle()"
                    Key.MediaPlay -> "player && player.playVideo()"
                    Key.MediaPause -> "player && player.pauseVideo()"
                    Key.DirectionRight, Key.MediaFastForward -> "mtSeek(10)"
                    Key.DirectionLeft, Key.MediaRewind -> "mtSeek(-10)"
                    // ▲ / ▼ : qualité supérieure / inférieure pendant la lecture.
                    Key.DirectionUp, Key.DirectionDown -> {
                        val i = videoQualities.indexOf(current).coerceAtLeast(0)
                        val next = videoQualities[(i + if (e.key == Key.DirectionUp) 1 else -1).coerceIn(0, videoQualities.lastIndex)]
                        if (next == current) return@onPreviewKeyEvent true
                        current = next; onQuality(next)
                        if (!limiterSupported) {
                            Toast.makeText(ctx, "Réglage de la qualité non pris en charge par cet appareil", Toast.LENGTH_LONG).show()
                            return@onPreviewKeyEvent true
                        }
                        Toast.makeText(ctx, "Qualité : ${qualityLabel(next)}", Toast.LENGTH_SHORT).show()
                        web.evaluateJavascript("player && player.getCurrentTime ? Math.floor(player.getCurrentTime()) : 0") { t ->
                            load(next, t?.toDoubleOrNull()?.toInt() ?: 0)
                        }
                        return@onPreviewKeyEvent true
                    }
                    else -> return@onPreviewKeyEvent false
                }
                web.evaluateJavascript(js, null)
                true
            },
    ) {
        AndroidView({ container }, Modifier.fillMaxSize())
        // Téléphone : passer la vidéo à l'appli YouTube à l'instant en cours (lecture en arrière-plan avec Premium).
        if (!isTv(ctx)) {
            Pill(
                "▶ YouTube",
                {
                    web.evaluateJavascript("player && player.getCurrentTime ? Math.floor(player.getCurrentTime()) : 0") { t ->
                        web.evaluateJavascript("player && player.pauseVideo && player.pauseVideo()", null)
                        onExit()
                        openVideo(ctx, videoId, t?.toDoubleOrNull()?.toInt() ?: 0)
                    }
                },
                Modifier.align(Alignment.TopEnd).padding(12.dp),
                small = true,
            )
        }
    }
}
