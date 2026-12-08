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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Lecteur intégré : la vidéo se lit dans MyTubeDesk (lecteur YouTube officiel « embed »),
 * sans passer par l'appli YouTube. Retour ramène toujours à la liste.
 * Si la chaîne interdit la lecture intégrée, la vidéo s'ouvre dans l'appli YouTube.
 *
 * Télécommande : OK = lecture/pause, ◀ ▶ = −10 s / +10 s, Retour = revenir à la liste.
 */
private fun playerHtml(id: String) = """
<!DOCTYPE html>
<html><head><meta name="viewport" content="width=device-width, initial-scale=1">
<style>html,body{margin:0;height:100%;background:transparent;overflow:hidden}#p{position:fixed;inset:0;width:100vw;height:100vh;border:0}</style>
</head><body><div id="p"></div>
<script>
var player;
function onYouTubeIframeAPIReady() {
  player = new YT.Player('p', {
    width: '100%', height: '100%', videoId: '$id',
    playerVars: { autoplay: 1, controls: 1, rel: 0, playsinline: 1, fs: 1, iv_load_policy: 3,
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
<script src="https://www.youtube.com/iframe_api"></script>
</body></html>
""".trimIndent()

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun PlayerScreen(videoId: String, onExit: () -> Unit) {
    val ctx = LocalContext.current
    val main = remember { Handler(Looper.getMainLooper()) }
    val focus = remember { FocusRequester() }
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
            loadDataWithBaseURL("https://pnicolas57.github.io/mytubedesk/", playerHtml(videoId), "text/html", "utf-8", null)
        }
    }
    BackHandler { onExit() }
    val activity = ctx as? Activity
    DisposableEffect(web) {
        // Fenêtre transparente pendant la lecture (même raison que le fond de la vue web).
        val oldBackground = activity?.window?.decorView?.background
        activity?.window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        container.addView(web, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        Toast.makeText(ctx, "OK : pause · ◀ ▶ : −10 s / +10 s · Retour : revenir à la liste", Toast.LENGTH_LONG).show()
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
                    else -> return@onPreviewKeyEvent false
                }
                web.evaluateJavascript(js, null)
                true
            },
    ) {
        AndroidView({ container }, Modifier.fillMaxSize())
    }
}
