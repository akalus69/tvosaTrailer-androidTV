package com.tvosatrailer

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.KeyEvent
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import com.tvosatrailer.data.Trailer
import com.tvosatrailer.data.TrailerPrefs
import com.tvosatrailer.data.youtube.YouTubeClient
import java.util.concurrent.atomic.AtomicBoolean

/**
 * T5 — Player trailer: WebView + YouTube IFrame API (R8/D4).
 *
 * - autoplay=1 all'apertura;
 * - fine trailer: evento ENDED (trigger primario) o a <1 s dalla fine
 *   (fallback; il 95% partiva 5-8 s prima della fine e tagliava l'ultima
 *   battuta — fix 14/12) → bridge "Android.onTrailerEnded()" →
 *   setResult(ended=true) + finish → il nastro avanza al titolo successivo
 *   (R1; A2 mira a ≤ 10 s);
 * - controlli D-pad: DX successivo · SX precedente · SU "dove vedere" ·
 *   OK pausa/ripresa · GIÙ trailer ALTERNATIVO per lo stesso titolo
 *   (richiesta utente 13/12 notte: se quello scelto è in inglese — o non
 *   convince — a furia di GIÙ se ne prova un altro finché non si trova
 *   quello giusto);
 * - fallback D4: se il WebView non parte, intent vnd.youtube:<id> nell'app
 *   YouTube TV (perde l'auto-avanzo);
 * - loadDataWithBaseURL con base youtube.com → Referer corretto per l'IFrame.
 */
class PlayerActivity : Activity() {

    private lateinit var web: WebView
    private val endedFired = AtomicBoolean(false)
    private var jwId: String? = null
    private var titolo: String = ""
    private var anno: Int? = null

    /** C — il video è arrivato almeno una volta in riproduzione: solo allora
     *  il trailer viene «ricordato» per il titolo alla chiusura (non si salva
     *  un trailer morto, per non viziare la prossima proposta). */
    private var didPlay = false

    /** Video attualmente in riproduzione (cambia coi trailer alternativi). */
    private var currentVideoId: String = ""

    private val yt by lazy {
        YouTubeClient(BuildConfig.YOUTUBE_API_KEY, BuildConfig.YOUTUBE_API_KEY2)
    }

    /** Candidati alternativi: la ricerca avviene alla prima press di GIÙ,
     *  poi resta in cache (le press successive scorrono la lista). */
    private var altCandidates: List<Trailer>? = null
    private val altTried = mutableSetOf<String>()
    private val altBusy = AtomicBoolean(false)

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_player)

        val videoId = intent.getStringExtra(EXTRA_VIDEO_ID)
        if (videoId.isNullOrEmpty()) {
            finish()
            return
        }
        jwId = intent.getStringExtra(EXTRA_JW_ID)
        titolo = intent.getStringExtra(EXTRA_TITOLO) ?: ""
        anno = intent.getIntExtra(EXTRA_ANNO, 0).takeIf { it != 0 }
        currentVideoId = videoId
        Log.d("TvosaTrailer", "Player avvia video $videoId ($titolo)")

        web = findViewById(R.id.player_web)
        web.setBackgroundColor(Color.BLACK)
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = false

        web.addJavascriptInterface(object {
            @JavascriptInterface
            fun onTrailerEnded() = reportEnded()

            @JavascriptInterface
            fun onTrailerError(code: Int) = reportError(code)

            @JavascriptInterface
            fun onPlaying() {
                didPlay = true
            }
        }, "Android")

        web.webViewClient = object : WebViewClient() {
            override fun onReceivedError(
                view: WebView,
                request: WebResourceRequest,
                error: WebResourceError
            ) {
                if (request.isForMainFrame) fallbackToYoutubeApp(videoId)
            }
        }

        web.loadDataWithBaseURL(BASE_ORIGIN, buildHtml(videoId), "text/html", "UTF-8", null)
    }

    /**
     * Controlli D-pad durante il trailer (richiesta utente 13/12):
     * DX = trailer successivo · SX = precedente · SU = "dove vedere" ·
     * OK = pausa/ripresa · GIÙ = trailer alternativo per lo STESSO titolo.
     * BACK resta "torna al nastro".
     */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) {
            when (event.keyCode) {
                KeyEvent.KEYCODE_DPAD_RIGHT -> { requestNext(); return true }
                KeyEvent.KEYCODE_DPAD_LEFT -> { requestPrev(); return true }
                KeyEvent.KEYCODE_DPAD_UP -> { openDoveVedere(); return true }
                KeyEvent.KEYCODE_DPAD_DOWN -> { requestAlternative(); return true }
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                    togglePlay()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    /** DX: come ENDED — il nastro avanza al titolo successivo. */
    private fun requestNext() {
        if (endedFired.get()) return
        endedFired.set(true)
        Log.d("TvosaTrailer", "Tasto DX: trailer successivo")
        setResult(RESULT_OK, Intent().putExtra(EXTRA_ENDED, true))
        finish()
    }

    /** SX: il nastro riavvolge al titolo precedente (se c'è). */
    private fun requestPrev() {
        if (endedFired.get()) return
        endedFired.set(true)
        Log.d("TvosaTrailer", "Tasto SX: trailer precedente")
        setResult(
            RESULT_OK,
            Intent().putExtra(EXTRA_ENDED, false).putExtra(EXTRA_PREV, true)
        )
        finish()
    }

    /** OK: pausa/ripresa del trailer (IFrame API). */
    private fun togglePlay() {
        Log.d("TvosaTrailer", "Tasto OK: pausa/ripresa")
        web.evaluateJavascript("if (window.togglePlay) togglePlay();", null)
    }

    /**
     * GIÙ: un altro trailer per lo STESSO titolo (richiesta utente 13/12
     * notte). Se quello scelto è in inglese — o proprio non convince — a
     * furia di GIÙ si cicla fra i candidati (ricercati una volta sola e
     * messi in cache) finché non si trova quello giusto.
     */
    private fun requestAlternative() {
        if (endedFired.get() || altBusy.get()) return
        val cached = altCandidates
        if (cached != null) {
            pickAlternative(cached)
            return
        }
        altBusy.set(true)
        Toast.makeText(this, getString(R.string.cerco_alternativo), Toast.LENGTH_SHORT).show()
        Log.d("TvosaTrailer", "Tasto GIÙ: cerco trailer alternativi per $titolo")
        Thread {
            try {
                val list = yt.findTrailerCandidates(titolo, anno)
                runOnUiThread {
                    altBusy.set(false)
                    altCandidates = list
                    Log.d("TvosaTrailer", "Candidati alternativi: ${list.size} per $titolo")
                    pickAlternative(list)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    altBusy.set(false)
                    Toast.makeText(
                        this,
                        getString(R.string.errore_trailer_trovare, e.message ?: "sconosciuto"),
                        Toast.LENGTH_LONG
                    ).show()
                    Log.w("TvosaTrailer", "Candidati alternativi: errore ${e.message}")
                }
            }
        }.start()
    }

    /** Prende il prossimo candidato non ancora provato e lo carica in-place
     *  (loadVideoById, senza riavviare l'activity). */
    private fun pickAlternative(list: List<Trailer>) {
        val next = list.firstOrNull { it.videoId != currentVideoId && it.videoId !in altTried }
        if (next == null) {
            Toast.makeText(
                this, getString(R.string.nessun_alternativo), Toast.LENGTH_SHORT
            ).show()
            Log.d("TvosaTrailer", "Nessun altro trailer per $titolo (provati ${altTried.size + 1})")
            return
        }
        altTried.add(currentVideoId)
        val old = currentVideoId
        currentVideoId = next.videoId
        Log.d(
            "TvosaTrailer",
            "Tasto GIÙ: alternativo per $titolo: $old → ${next.videoId} «${next.titolo}»"
        )
        web.evaluateJavascript("if (window.switchTo) switchTo('${next.videoId}');", null)
        Toast.makeText(
            this, getString(R.string.alternativo_trovato, next.titolo), Toast.LENGTH_SHORT
        ).show()
    }

    /** SU: metti in pausa e apri "dove vedere" per il titolo corrente. */
    private fun openDoveVedere() {
        val id = jwId
        if (id.isNullOrEmpty()) {
            Toast.makeText(
                this,
                "Titolo sconosciuto: dove vedere non disponibile",
                Toast.LENGTH_SHORT
            ).show()
            return
        }
        Log.d("TvosaTrailer", "Tasto SU: dove vedere per $titolo")
        web.evaluateJavascript("if (window.pauseNow) pauseNow();", null)
        startActivity(
            Intent(this, DoveVedereActivity::class.java)
                .putExtra(EXTRA_JW_ID, id)
                .putExtra(EXTRA_TITOLO, titolo)
                .putExtra(EXTRA_ANNO, anno ?: 0)
        )
    }

    /** Al ritorno da "dove vedere" (o da un'app piattaforma): riprendi il trailer. */
    override fun onResume() {
        super.onResume()
        if (::web.isInitialized && !endedFired.get()) {
            web.evaluateJavascript("if (window.resumeNow) resumeNow();", null)
        }
    }

    /** Pagina IFrame API: autoplay + evento ENDED + polling >95% (R1). */
    private fun buildHtml(videoId: String): String {
        return """
            <!DOCTYPE html>
            <html>
            <head>
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <meta name="referrer" content="strict-origin-when-cross-origin">
            </head>
            <body style="margin:0;padding:0;background:#000;overflow:hidden">
            <div id="player" style="position:absolute;top:0;left:0;right:0;bottom:0"></div>
            <div id="st" style="position:absolute;top:0;left:0;right:0;bottom:0;display:flex;align-items:center;justify-content:center;color:#fff;font-family:sans-serif;font-size:26px;background:rgba(0,0,0,0.55);z-index:10;text-align:center;padding:0 40px">Avvio trailer…</div>
            <script src="https://www.youtube.com/iframe_api"></script>
            <script>
            var player = null;
            var fired = false;
            var playing = false;
            var paused = false;
            var retried = false;
            var curId = '$videoId';
            var notified = false;
            function st(t) {
              var el = document.getElementById('st');
              if (!el) return;
              if (t === null) { el.style.display = 'none'; return; }
              el.textContent = t;
              el.style.display = 'flex';
            }
            function togglePlay() {
              if (!player || !player.getPlayerState) return;
              if (player.getPlayerState() === 1) player.pauseVideo();
              else player.playVideo();
            }
            function pauseNow() { if (player && player.pauseVideo) player.pauseVideo(); }
            function resumeNow() { if (player && player.playVideo && !fired) player.playVideo(); }
            function switchTo(id) {
              if (!player || !player.loadVideoById) return;
              fired = false; playing = false; paused = false; retried = false;
              curId = id;
              startMs = Date.now(); lastMove = Date.now();
              st('Avvio trailer…');
              player.loadVideoById(id);
            }
            var startMs = Date.now();
            var lastT = -1;
            var lastMove = Date.now();
            function fire() {
              if (!fired) { fired = true; st(null); Android.onTrailerEnded(); }
            }
            function fireError(code) {
              if (!fired) { fired = true; Android.onTrailerError(code); }
            }
            function onYouTubeIframeAPIReady() {
              player = new YT.Player('player', {
                videoId: '$videoId',
                width: '100%',
                height: '100%',
                playerVars: {
                  autoplay: 1, rel: 0, cc_load_policy: 1, playsinline: 1,
                  modestbranding: 1, iv_load_policy: 3,
                  origin: '$BASE_ORIGIN'
                },
                events: {
                  onReady: function () { console.log('YTready'); },
                  onStateChange: function (e) {
                    console.log('YTstate:' + e.data);
                    if (e.data === YT.PlayerState.ENDED) fire();
                    if (e.data === YT.PlayerState.PLAYING) {
                      playing = true; paused = false; lastMove = Date.now();
                      st(null);
                      if (!notified) { notified = true; Android.onPlaying(); }
                    }
                    if (e.data === YT.PlayerState.PAUSED) { paused = true; }
                  },
                  onError: function (e) {
                    console.log('Yterr:' + e.data);
                    st('Video non riproducibile: salto…');
                    Android.onTrailerError(e.data);
                  }
                }
              });
            }
            // Polling: a <1 s dalla fine = fallback di sicurezza (il trigger
            // primario è l'evento ENDED; il 95% partiva 5-8 s prima della
            // fine e tagliava l'ultima battuta — fix 14/12).
            // Fix «schermo nero» 14/12: retry a 8 s se non avviato, watchdog
            // 996 (non avviato: 16 s) e 997 (congelato: 30 s) → salto al
            // successivo, ciascuno con messaggio visibile a schermo.
            // I watchdog sono FUORI dal try: se la lettura posizione lança,
            // il video inceppato viene comunque saltato.
            var lastDbg = 0;
            setInterval(function () {
              var now = Date.now();
              try {
                if (player && player.getCurrentTime && player.getDuration) {
                  var d = player.getDuration();
                  var t = player.getCurrentTime();
                  if (d > 0 && (d - t) < 1.0) { fire(); return; }
                  if (t !== lastT) { lastT = t; lastMove = now; }
                  if (now - lastDbg > 10000) {
                    lastDbg = now;
                    console.log('YTpos:' + t.toFixed(1) + '/' + d.toFixed(1) + ' st:' + player.getPlayerState());
                  }
                }
              } catch (e) {}
              // I watchdog ignorano la pausa volontaria (tasto OK): senza il
              // flag `paused`, una pausa > 25-30 s farebbe saltare il trailer.
              if (!playing && !paused && !retried && now - startMs > 8000 && player && player.loadVideoById) {
                retried = true;
                st("Riprovo l'avvio…");
                player.loadVideoById(curId);
              }
              if (playing && !paused && now - lastMove > 30000) { st('Video bloccato: salto…'); fireError(997); return; }
              if (!playing && !paused && now - startMs > 16000) { st('Non riproduce: salto al successivo…'); fireError(996); }
            }, 2000);
            </script>
            </body>
            </html>
        """.trimIndent()
    }

    private fun reportEnded() {
        if (!endedFired.compareAndSet(false, true)) return
        runOnUiThread {
            Log.d("TvosaTrailer", "Trailer finito (ENDED)")
            val data = Intent().putExtra(EXTRA_ENDED, true)
            setResult(RESULT_OK, data)
            finish()
        }
    }

    /** Errore IFrame (es. 101/150/152: embedding vietato o video rimosso): il nastro salta al successivo. */
    private fun reportError(code: Int) {
        if (!endedFired.compareAndSet(false, true)) return
        runOnUiThread {
            Log.w("TvosaTrailer", "Errore IFrame YouTube: $code")
            val data = Intent()
                .putExtra(EXTRA_ENDED, false)
                .putExtra(EXTRA_ERROR_CODE, code)
            setResult(RESULT_OK, data)
            finish()
        }
    }

    /** Fallback D4: app YouTube TV via intent (senza auto-avanzo). */
    private fun fallbackToYoutubeApp(videoId: String) {
        runOnUiThread {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("vnd.youtube:$videoId")))
                Toast.makeText(this, "Trailer nell'app YouTube (no auto-avanzo)", Toast.LENGTH_LONG).show()
            } catch (e: ActivityNotFoundException) {
                Toast.makeText(this, "App YouTube non disponibile sulla TV", Toast.LENGTH_LONG).show()
            }
            setResult(RESULT_OK, Intent().putExtra(EXTRA_ENDED, false))
            finish()
        }
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        // BACK = torna al nastro senza avanzamento automatico
        setResult(RESULT_OK, Intent().putExtra(EXTRA_ENDED, false))
        super.onBackPressed()
    }

    override fun onDestroy() {
        // C — ricorda il trailer scelto per questo titolo (richiesta utente
        // 14/12): salva il video DAVVERO visto — se l'utente ha ciclato con
        // GIÙ, è currentVideoId (quello scelto). Mai salvare trailer mai
        // ripartiti (didPlay=false): la prossima proposta resta pulita.
        if (didPlay && currentVideoId.isNotEmpty()) {
            TrailerPrefs.save(this, titolo, anno, currentVideoId, jwId)
            Log.d("TvosaTrailer", "Trailer ricordato per $titolo: $currentVideoId")
        }
        if (::web.isInitialized) web.destroy()
        super.onDestroy()
    }

    companion object {
        // Fix errore 152: l'origin della pagina NON deve essere youtube.com —
        // YouTube esige un embedder identificabile da dominio terzo realistico
        // (StackOverflow 79913208: onReady ok, poi 152-4 con base youtube.com).
        private const val BASE_ORIGIN = "https://tvosatrailer.app"
        const val EXTRA_VIDEO_ID = "video_id"
        const val EXTRA_JW_ID = "jw_id"
        const val EXTRA_TITOLO = "titolo"
        const val EXTRA_ANNO = "anno"
        const val EXTRA_ENDED = "trailer_ended"
        const val EXTRA_PREV = "trailer_prev"
        const val EXTRA_ERROR_CODE = "trailer_error_code"
    }
}