package fr.arrmada.app.ui.player

import android.content.Context
import android.content.pm.ActivityInfo
import androidx.annotation.OptIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalContext
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.mediacodec.MediaCodecUtil
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import fr.arrmada.app.ArrMadaApplication
import fr.arrmada.app.data.PlayerMemoryLogic

// Mise en place du lecteur, une fois par lecture : création d'ExoPlayer
// (langues préférées, décodeurs, accès au serveur) et, au téléphone ou à la
// tablette, passage en plein écran à l'horizontale. Appelés par PlayerSurface.

/**
 * Interrupteur « son décodé par l'appli » d'une lecture.
 *
 * Le lecteur a deux moteurs pour le son : les décodeurs d'Android (les seuls
 * à pouvoir transmettre un son tel quel à l'ampli) et FFmpeg, embarqué dans
 * l'appli, plus tolérant avec les fichiers abîmés. Media3 confie chaque piste
 * au premier moteur qui dit savoir la lire : toujours celui d'Android, même
 * quand son décodeur vient de planter sur ce fichier.
 *
 * [softwareOnly] à vrai : les décodeurs audio d'Android sont cachés au
 * lecteur (createPlayer), qui confie alors la piste à FFmpeg à la prochaine
 * préparation du flux. Le son transmis tel quel à l'ampli n'est pas
 * concerné : il ne passe par aucun décodeur.
 *
 * Avant, le secours « éteignait » le moteur d'Android : la piste lui restait
 * pourtant attribuée, et la lecture continuait sans aucun son.
 *
 * Lu depuis le fil de lecture de Media3, écrit depuis celui de l'écran :
 * d'où `@Volatile` (la valeur écrite est vue tout de suite par l'autre fil).
 */
internal class AudioDecoderSwitch {
    @Volatile
    var softwareOnly = false
}

/**
 * Crée le lecteur ExoPlayer d'une lecture (appelé une fois, avec `remember`).
 * Il démarre seul dès qu'un flux lui est donné (PlayerSurface, par load()).
 * [audioSwitch] : secours « son décodé par l'appli » (StreamSwitcher).
 */
@OptIn(UnstableApi::class)
internal fun createPlayer(context: Context, app: ArrMadaApplication, audioSwitch: AudioDecoderSwitch): ExoPlayer {
    val trackSelector = DefaultTrackSelector(context).apply {
        setParameters(
            buildUponParameters()
                // Français d'abord, sinon la piste par défaut du fichier.
                // Pas de langue de sous-titres préférée : seuls les sous-titres
                // « forcés » (passages en langue étrangère) s'affichent d'office ;
                // les autres se choisissent dans le menu pause.
                .setPreferredAudioLanguages("fr", "en")
        )
    }
    // Décodeurs d'Android d'abord (passthrough vers l'ampli intact), FFmpeg
    // ensuite : il ne sert que pour un son qu'Android ne sait pas décoder,
    // ou en secours quand son décodeur plante (voir onPlayerError).
    val renderers = DefaultRenderersFactory(context)
        .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        .setEnableDecoderFallback(true) // autre décodeur Android si le premier ne démarre pas
        // Liste des décodeurs d'Android pour un format : la liste habituelle,
        // sauf pour le son quand le secours FFmpeg est demandé (aucun : la
        // piste va alors au moteur suivant, FFmpeg)
        .setMediaCodecSelector { mimeType, requiresSecureDecoder, requiresTunnelingDecoder ->
            if (audioSwitch.softwareOnly && MimeTypes.isAudio(mimeType)) {
                emptyList()
            } else {
                MediaCodecUtil.getDecoderInfos(mimeType, requiresSecureDecoder, requiresTunnelingDecoder)
            }
        }
    // Flux et sous-titres passent par OkHttp (jeton d'appareil) ; DefaultDataSource
    // lit en plus les fichiers de l'appli : les pistes texte reçues en avance de
    // Jellyfin (LateSubtitleFetcher) sont posées à côté du flux depuis le disque
    val dataSources = DefaultDataSource.Factory(context, OkHttpDataSource.Factory(app.api.http))
    return ExoPlayer.Builder(context, renderers)
        .setMediaSourceFactory(DefaultMediaSourceFactory(dataSources))
        .setTrackSelector(trackSelector)
        .setLoadControl(playerLoadControl(Runtime.getRuntime().maxMemory()))
        .setAudioAttributes(
            AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
            true,
        )
        .setSeekBackIncrementMs(10_000)
        .setSeekForwardIncrementMs(30_000)
        .build()
        // Le premier flux est chargé par load() (PlayerSurface), comme un changement
        // de flux : une lecture convertie dès le départ (réglage « 1080p »,
        // remux) pose les pistes texte du fichier à côté du flux, et doit
        // démarrer même si Jellyfin est encore en train de les extraire
        .apply { playWhenReady = true }
}

/**
 * Règle de chargement du lecteur : celle de Media3 (50 s d'avance), avec un
 * plafond en octets adapté à la mémoire de l'appli ([heapBytes]). Sans lui,
 * un flux à gros débit remplit la mémoire et coupe la lecture (PlayerMemoryLogic).
 */
@OptIn(UnstableApi::class)
internal fun playerLoadControl(heapBytes: Long): DefaultLoadControl =
    DefaultLoadControl.Builder().setTargetBufferBytes(PlayerMemoryLogic.bufferBytes(heapBytes)).build()

/** Téléphone / tablette ([touch]) : plein écran, à l'horizontale, pendant la lecture. */
@Composable
internal fun LandscapeFullscreen(touch: Boolean) {
    val context = LocalContext.current
    DisposableEffect(touch) {
        val activity = context.findActivity()
        if (!touch || activity == null) return@DisposableEffect onDispose {}
        val previous = activity.requestedOrientation
        activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        bars.hide(WindowInsetsCompat.Type.systemBars())
        onDispose {
            bars.show(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = previous
        }
    }
}
