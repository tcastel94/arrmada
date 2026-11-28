package fr.arrmada.app.screen

import android.annotation.SuppressLint
import android.app.AlertDialog
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import fr.arrmada.app.ArrMadaApplication
import fr.arrmada.app.MainActivity
import fr.arrmada.app.data.ScreenModeLogic

/**
 * Mode « écran d'appoint » : la tablette sous la TV affiche la page /ecran du
 * serveur, en plein écran, sans jamais s'éteindre (ADR-023). Remplace Fully
 * Kiosk Browser, dont les fonctions utiles demandent la licence PLUS.
 *
 * Ce que fait cette activité, et pourquoi :
 *  - WebView plein écran sur `<serveur>/ecran` : tout l'affichage (widgets,
 *    séance, télécommande tactile) reste dans la web app, réglé depuis
 *    Réglages › Kodi › Appareils, sans mise à jour de l'appli ;
 *  - un objet JavaScript `window.fully` avec `setScreenBrightness(0-255)` :
 *    la page croit parler à Fully et règle le rétroéclairage comme avant
 *    (mode séance sombre pendant un film), sans licence ;
 *  - écran toujours allumé (FLAG_KEEP_SCREEN_ON) et barres d'Android masquées ;
 *  - chargement raté (serveur qui redémarre, Wi-Fi) : nouvel essai toutes les
 *    15 s ; moteur de la WebView planté : la vue est recréée, l'appli reste ;
 *  - démarrage avec la tablette : l'activité peut devenir l'ÉCRAN D'ACCUEIL
 *    d'Android (alias ScreenHome du manifeste, activé seulement en mode
 *    écran). Android la relance alors aussi après un plantage.
 *
 * Sortie : un petit bouton discret en haut à droite, la touche Retour, ou
 * 5 touchers en moins de 3 s dans le coin en haut à gauche ouvrent un petit
 * menu (Recharger, Réglages ArrMada, Quitter le mode écran). Quitter demande
 * une confirmation, pour qu'un enfant ne sorte pas du mode par hasard.
 *
 * LIMITE : ce n'est pas un vrai verrouillage (« mode kiosque » d'Android, qui
 * exige une tablette réinitialisée). Le geste « Accueil » d'Android ramène
 * ici puisque l'appli EST l'accueil, mais le volet des notifications reste
 * accessible.
 */
class ScreenActivity : ComponentActivity() {

    private lateinit var root: FrameLayout
    private var web: WebView? = null
    private val main = Handler(Looper.getMainLooper())
    private val taps = ScreenModeLogic.CornerTaps()
    private var pageUrl: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as ArrMadaApplication
        pageUrl = ScreenModeLogic.pageUrl(app.prefs.serverUrl)
        if (pageUrl == null) {
            // Pas encore de serveur : la mise en route de l'appli d'abord
            openApp()
            finish()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        root = FrameLayout(this).apply { setBackgroundColor(Color.BLACK) }
        setContentView(root)
        hideSystemBars()
        createWebView()
        addCornerZone()
        addMenuButton()

        // Retour : la page n'a pas d'historique utile ; il ouvre le menu de sortie
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = showExitMenu()
        })
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) hideSystemBars() // les barres reviennent après un menu ou une notification
    }

    override fun onResume() {
        super.onResume()
        web?.onResume()
    }

    override fun onPause() {
        web?.onPause()
        super.onPause()
    }

    override fun onDestroy() {
        main.removeCallbacksAndMessages(null)
        web?.destroy()
        web = null
        super.onDestroy()
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            // Un glissement depuis le bord les montre un instant, puis elles repartent
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private fun createWebView() {
        val view = WebView(this).apply {
            setBackgroundColor(Color.BLACK)
            settings.javaScriptEnabled = true
            // localStorage : la page y garde son jeton « écran » (appairage)
            settings.domStorageEnabled = true
            settings.mediaPlaybackRequiresUserGesture = false
            // Pont attendu par la page (frontend/src/lib/ambient.ts, setBrightness)
            addJavascriptInterface(Bridge(), "fully")
            webViewClient = Client()
        }
        root.addView(view, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        web = view
        pageUrl?.let { view.loadUrl(it) }
    }

    /** Zone invisible de 72 dp en haut à gauche : compte les touchers, laisse passer le reste. */
    @SuppressLint("ClickableViewAccessibility")
    private fun addCornerZone() {
        val size = (72 * resources.displayMetrics.density).toInt()
        val corner = View(this)
        corner.setOnTouchListener { _, event ->
            if (event.actionMasked == MotionEvent.ACTION_DOWN && taps.tap(SystemClock.elapsedRealtime())) showExitMenu()
            false // le toucher continue vers la page (bouton éventuel sous le coin)
        }
        root.addView(corner, FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.START))
    }

    /**
     * Bouton « ⋮ » presque transparent en haut à droite : l'accès visible au
     * menu. Le coin haut droit de l'écran est libre sur toutes les vues de la
     * page (les fiches sont centrées, avec une marge).
     */
    private fun addMenuButton() {
        val dp = resources.displayMetrics.density
        val size = (40 * dp).toInt()
        val button = TextView(this).apply {
            text = "⋮"
            textSize = 22f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(140, 0, 0, 0))
            }
            alpha = 0.3f
            contentDescription = "Menu de l'écran d'appoint"
            setOnClickListener { showExitMenu() }
        }
        val margin = (8 * dp).toInt()
        root.addView(
            button,
            FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.END).apply { setMargins(margin, margin, margin, margin) },
        )
    }

    private fun showExitMenu() {
        if (isFinishing) return
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Écran d'appoint")
            .setItems(arrayOf("Recharger la page", "Réglages ArrMada", "Quitter le mode écran")) { _, which ->
                when (which) {
                    0 -> web?.reload()
                    1 -> openApp()
                    2 -> confirmQuit()
                }
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    private fun confirmQuit() {
        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("Quitter le mode écran ?")
            .setMessage("La tablette reprendra son accueil habituel. Pour revenir : Réglages › Passer en mode écran d'appoint.")
            .setPositiveButton("Quitter") { _, _ ->
                setEnabled(this, false)
                openApp()
                finish()
            }
            .setNegativeButton("Annuler", null)
            .show()
    }

    /** L'appli « normale » (réglages, serveur), sans repasser par le mode écran. */
    private fun openApp() {
        startActivity(Intent(this, MainActivity::class.java).putExtra(MainActivity.EXTRA_NO_SCREEN, true))
    }

    /** Rétroéclairage demandé par la page, appliqué à la fenêtre (thread de l'interface). */
    private inner class Bridge {
        @JavascriptInterface
        fun setScreenBrightness(value: Int) {
            main.post {
                window.attributes = window.attributes.apply { screenBrightness = ScreenModeLogic.windowBrightness(value) }
            }
        }
    }

    private inner class Client : WebViewClient() {
        // La page ne quitte jamais le serveur : un lien externe ne s'ouvre pas ici
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val target = request.url.toString()
            val base = pageUrl?.removeSuffix("/ecran") ?: return true
            return !target.startsWith(base)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (!request.isForMainFrame) return
            main.removeCallbacksAndMessages(RETRY)
            main.postAtTime({ pageUrl?.let { view.loadUrl(it) } }, RETRY, SystemClock.uptimeMillis() + ScreenModeLogic.RETRY_MS)
        }

        // Moteur de rendu tué (mémoire) : sans ceci, toute l'appli serait fermée
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            root.removeView(view)
            view.destroy()
            web = null
            createWebView()
            return true
        }
    }

    companion object {
        private val RETRY = Any()

        /**
         * Active ou coupe le mode écran : préférence, et alias « écran
         * d'accueil » du manifeste. Une fois activé, Android demande, au
         * premier appui sur Accueil, quelle appli utiliser : choisir ArrMada
         * puis « Toujours ». Coupé, l'alias disparaît et l'ancien accueil revient.
         */
        fun setEnabled(context: Context, on: Boolean) {
            (context.applicationContext as ArrMadaApplication).prefs.screenMode = on
            context.packageManager.setComponentEnabledSetting(
                ComponentName(context, "fr.arrmada.app.screen.ScreenHome"),
                if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
        }
    }
}
