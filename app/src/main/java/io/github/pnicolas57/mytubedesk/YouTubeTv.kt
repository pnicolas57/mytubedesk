package io.github.pnicolas57.mytubedesk

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.view.KeyEvent
import android.view.View
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView

/**
 * L'interface officielle « YouTube pour TV » (youtube.com/tv) affichée dans l'appli.
 * Ce n'est pas une intégration officielle : Google ne sert cette interface qu'aux téléviseurs,
 * d'où l'identité de navigateur « TV ». Si Google renvoie vers le site classique, on essaie
 * l'identité suivante.
 *
 * Télécommande : flèches, OK et Retour pilotent YouTube ; la touche Menu (☰) revient à MyTubeDesk.
 */
private const val TV_URL = "https://www.youtube.com/tv"

private val tvUserAgents = listOf(
    // Appli YouTube de Fire TV (moteur Cobalt)
    "Mozilla/5.0 (Linux armeabi-v7a; Android 9) Cobalt/22.lts.4.307142-gold (unlike Gecko) v8/8.8.278.17-jit gles " +
        "Starboard/13, Amazon_ATV_mediatek8695_2019/NS6294 (Amazon, AFTMM, Wireless) com.amazon.firetv.youtube/22.3.r2.v66.0",
    // Téléviseur Samsung (Tizen)
    "Mozilla/5.0 (SMART-TV; LINUX; Tizen 6.0) AppleWebKit/537.36 (KHTML, like Gecko) 76.0.3809.146/6.0 TV Safari/537.36",
    // Téléviseur LG (webOS)
    "Mozilla/5.0 (Web0S; Linux/SmartTV) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/79.0.3945.79 Safari/537.36 WebAppManager",
)

@SuppressLint("ViewConstructor")
private class TvWebView(ctx: Context, private val onExit: () -> Unit) : WebView(ctx) {
    // YouTube TV occupe exactement l'écran : on bloque tout défilement de la page,
    // sinon la WebView remonte pour montrer le champ qui a le focus et décale l'image.
    override fun scrollTo(x: Int, y: Int) = super.scrollTo(0, 0)
    override fun overScrollBy(
        deltaX: Int, deltaY: Int, scrollX: Int, scrollY: Int, scrollRangeX: Int, scrollRangeY: Int,
        maxOverScrollX: Int, maxOverScrollY: Int, isTouchEvent: Boolean,
    ) = false

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val js = when (event.keyCode) {
            KeyEvent.KEYCODE_MENU -> {
                if (event.action == KeyEvent.ACTION_UP) onExit()
                return true
            }
            // Retour : YouTube TV attend la touche Échap (27) pour revenir en arrière.
            KeyEvent.KEYCODE_BACK -> 27
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> 179
            KeyEvent.KEYCODE_MEDIA_PLAY -> 250
            KeyEvent.KEYCODE_MEDIA_PAUSE -> 19
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> 228
            KeyEvent.KEYCODE_MEDIA_REWIND -> 227
            else -> return super.dispatchKeyEvent(event)
        }
        sendKey(js, event.action == KeyEvent.ACTION_DOWN)
        return true
    }

    private fun sendKey(code: Int, down: Boolean) {
        val type = if (down) "keydown" else "keyup"
        evaluateJavascript(
            """
            (function(){
              var e = new KeyboardEvent('$type', {bubbles: true, cancelable: true});
              Object.defineProperty(e, 'keyCode', {get: function(){ return $code; }});
              Object.defineProperty(e, 'which', {get: function(){ return $code; }});
              (document.activeElement || document.body).dispatchEvent(e);
            })();
            """.trimIndent(),
            null,
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
fun YouTubeTvScreen(videoId: String?, onExit: () -> Unit) {
    val ctx = LocalContext.current
    val startUrl = if (videoId != null) "$TV_URL#/watch?v=$videoId" else TV_URL
    val web = remember(videoId) {
        TvWebView(ctx, onExit).apply {
            setBackgroundColor(Color.BLACK)
            isFocusable = true
            isFocusableInTouchMode = true
            setLayerType(View.LAYER_TYPE_HARDWARE, null)
            isVerticalScrollBarEnabled = false
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                databaseEnabled = true
                mediaPlaybackRequiresUserGesture = false
                // Fenêtre de la page = taille réelle de l'écran (sinon 980 px de large et image décalée).
                loadWithOverviewMode = false
                useWideViewPort = false
                setSupportZoom(false)
                // Taille du texte fixe : sinon la taille de police de la Fire TV agrandit les textes,
                // la mise en page de YouTube déborde et l'image se décale.
                textZoom = 100
                userAgentString = tvUserAgents[0]
            }
            CookieManager.getInstance().setAcceptCookie(true)
            CookieManager.getInstance().setAcceptThirdPartyCookies(this, true)
            webChromeClient = object : WebChromeClient() {
                // « Quitter YouTube » depuis l'accueil de YouTube TV : retour à MyTubeDesk.
                override fun onCloseWindow(window: WebView?) = onExit()
            }
            var attempt = 0
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) = false

                override fun onPageFinished(view: WebView, url: String) {
                    view.evaluateJavascript(
                        "(function(){var s=document.createElement('style');" +
                            "s.textContent='html,body{overflow:hidden!important;width:100%;height:100%;margin:0}';" +
                            "document.head.appendChild(s);window.scrollTo(0,0);" +
                            "window.addEventListener('scroll',function(){window.scrollTo(0,0);});})();",
                        null,
                    )
                    // Renvoyé vers le site classique : cette identité n'est pas reconnue comme un téléviseur.
                    val onTv = url.contains("youtube.com/tv") || !url.contains("youtube.com")
                    if (!onTv && attempt < tvUserAgents.size - 1) {
                        attempt++
                        view.settings.userAgentString = tvUserAgents[attempt]
                        view.loadUrl(startUrl)
                    }
                }
            }
            // On attend que la vue ait sa taille réelle avant de charger YouTube :
            // chargée trop tôt (taille 0), la page calcule une mise en page fausse et reste décalée.
            var loaded = false
            addOnLayoutChangeListener { v, l, t, r, b, ol, ot, or_, ob ->
                if (r - l <= 0 || b - t <= 0) return@addOnLayoutChangeListener
                if (!loaded) {
                    loaded = true
                    (v as WebView).loadUrl(startUrl)
                } else if (r - l != or_ - ol || b - t != ob - ot) {
                    (v as WebView).evaluateJavascript("window.dispatchEvent(new Event('resize'));", null)
                }
            }
        }
    }
    DisposableEffect(web) {
        val hint = if (videoId != null) "Retour : revenir à la liste des vidéos"
        else "Pour revenir à MyTubeDesk : touche Menu (☰) ou appui long sur Retour"
        Toast.makeText(ctx, hint, Toast.LENGTH_LONG).show()
        web.requestFocus()
        web.onResume()
        onDispose {
            web.onPause()
            CookieManager.getInstance().flush()
            web.destroy()
        }
    }
    AndroidView({ web }, Modifier.fillMaxSize())
}
