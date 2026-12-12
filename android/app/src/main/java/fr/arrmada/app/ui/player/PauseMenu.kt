package fr.arrmada.app.ui.player

import androidx.activity.compose.BackHandler
import android.widget.Toast
import androidx.compose.ui.platform.LocalContext
import fr.arrmada.app.data.CreditOpen
import fr.arrmada.app.data.DownloadTarget
import fr.arrmada.app.data.Repository
import fr.arrmada.app.ui.detail.PersonScreen
import fr.arrmada.app.ui.detail.castInitials
import fr.arrmada.app.ui.request.DownloadScreen
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Tracks
import androidx.tv.material3.Border
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import fr.arrmada.app.data.AmpDevice
import fr.arrmada.app.data.Chapter
import fr.arrmada.app.data.HlsAudioLogic
import fr.arrmada.app.data.PlayInfo
import fr.arrmada.app.data.Quality
import fr.arrmada.app.data.QualityOption
import fr.arrmada.app.data.SoundAdvisor
import fr.arrmada.app.data.SubtitleShiftLogic
import fr.arrmada.app.data.Trickplay
import fr.arrmada.app.data.TrickplayLogic
import fr.arrmada.app.data.UiTheme
import fr.arrmada.app.ui.components.Badge
import fr.arrmada.app.ui.components.CardShape
import fr.arrmada.app.ui.components.Dim
import fr.arrmada.app.ui.components.Glass
import fr.arrmada.app.ui.components.GlassStrong
import fr.arrmada.app.ui.components.Ink
import fr.arrmada.app.ui.components.LocalScreen
import fr.arrmada.app.ui.components.formatClock
import fr.arrmada.app.ui.components.gutter
import fr.arrmada.app.ui.components.tapToClick
import fr.arrmada.app.ui.detail.techBadges
import fr.arrmada.app.ui.theme.ArrColors
import fr.arrmada.app.ui.theme.layoutTheme
import kotlinx.serialization.json.JsonPrimitive
import fr.arrmada.app.ui.home.rememberNow
import java.time.LocalDateTime

/**
 * Bouton « Sous-titres FR » de l'onglet Sous-titres : Bazarr cherche, les
 * sous-titres trouvés s'ajoutent aux pistes. [note] : résultat de la dernière
 * recherche.
 */
data class SubtitleDownload(
    val busy: Boolean,
    val note: String?,
    val onClick: (() -> Unit)?, // « Sous-titres FR » (Bazarr) ; null : vidéo hors médiathèque
    val onSync: (() -> Unit)? = null, // « Resynchro auto » (Bazarr, ffsubsync)
    val onShift: ((Int) -> Unit)? = null, // −/+ 0,5 s sur la piste affichée
    val shiftMs: Int = 0, // décalage en cours
)

/**
 * Bouton « Qualité » (ADR-012) : Original, 1080p HDR, 1080p SDR. [current] :
 * qualité lue (cochée) ; [onSelect] recharge le flux à la même position.
 */
data class QualityChoice(
    val options: List<QualityOption>,
    val current: Quality,
    val onSelect: (Quality) -> Unit,
)

/**
 * Flux converti (HLS) : Jellyfin n'y met qu'une piste audio, le lecteur n'en
 * voit donc qu'une. L'écran Réglages audio propose à la place les pistes du
 * serveur ([choices], HlsAudioLogic.choices, la piste lue cochée) ; [onSelect]
 * recharge le même flux avec la piste choisie (index Jellyfin, « ?audio=N »),
 * à la même position.
 */
data class HlsAudioChoice(
    val choices: List<HlsAudioLogic.Choice>,
    val onSelect: (Int) -> Unit,
)

/** Panneau ouvert par un réglage de la rangée, à la place du contenu de l'onglet. */
private enum class PausePanel { NONE, SUBTITLES, QUALITY }

/** Libellé de test (captures) qui ouvre d'emblée le panneau Sous-titres. */
private const val SUBTITLES_TAB = "Sous-titres"

// Palette « verre », boutons et voiles : ui/components/GlassStyle.kt (communs à toute l'appli)

/**
 * Menu pause : l'image figée reste visible, le menu se pose dessus. Ce
 * fichier tient l'ÉTAT et les RÈGLES DE TÉLÉCOMMANDE, communs à tous les
 * thèmes ; la mise en page vient du thème (PauseClassic, PauseCinema,
 * PauseRail, PauseMosaic), comme pour la fiche film. Analogie : un même
 * service (ce fichier) derrière quatre frontaux (les thèmes).
 *
 * Télécommande, dans tous les thèmes : le focus part sur « Reprendre » ;
 * Bas mène à l'onglet affiché, puis à sa rangée ; Haut remonte d'un cran.
 * Audio ouvre l'écran Réglages audio (Retour revient sur Audio) ;
 * Sous-titres et Qualité ouvrent leur panneau à la place de la rangée
 * (focus dedans ; Retour le referme et revient sur le bouton). En revenant
 * sur une rangée, le focus retrouve l'élément quitté.
 *
 * Limite assumée (ADR-007 § 4) : « les acteurs à l'écran à cet instant »
 * n'existent dans aucune source de données accessible ; l'onglet
 * Distribution montre la distribution principale.
 */
@Composable
fun PauseMenu(
    info: PlayInfo,
    meta: PlaybackMeta?,
    position: Long,
    duration: Long,
    tracks: Tracks,
    absolute: (String?) -> String?, // « /api/… » → adresse complète du serveur
    onResume: () -> Unit,
    onSeek: (seconds: Double) -> Unit,
    onSelectTrack: (type: Int, choice: TrackChoice?) -> Unit,
    initialTab: String? = null, // libellé de l'onglet affiché d'abord (tests)
    audio: AudioContext? = null, // pièce, son conseillé, décodage auto
    amp: AmpDevice? = null, // ampli de la pièce (null : pas d'ampli)
    onAmp: (action: String, value: JsonPrimitive) -> Unit = { _, _ -> },
    onAuto: (Boolean) -> Unit = {},
    onApplyAdvice: () -> Unit = {},
    audioOpen: Boolean = false, // écran Réglages audio ouvert d'emblée (tests)
    onQuit: () -> Unit = {}, // tactile : bouton « Quitter » (à la TV, c'est la touche Retour)
    onSkip: (seconds: Int) -> Unit = {}, // tactile : −10 s / +30 s
    subtitleDownload: SubtitleDownload? = null, // null : pas de recherche (vidéo hors médiathèque)
    quality: QualityChoice? = null, // null, ou original seul : pas de bouton « Qualité »
    hlsAudio: HlsAudioChoice? = null, // flux converti : pistes audio du serveur (null : celles du lecteur)
    repository: Repository? = null, // filmographie d'un acteur de la distribution (null : acteurs sans action)
    now: LocalDateTime? = null, // heure figée (tests) ; null : l'heure qu'il est
) {
    // Flux converti : les pistes du serveur, en cartes comme celles du lecteur
    // (sans groupe Media3 : c'est le flux qu'on recharge, pas une piste du lecteur)
    val serverAudio = hlsAudio?.takeIf { it.choices.isNotEmpty() }
    val audioChoices = serverAudio?.choices?.map {
        TrackChoice(it.label, it.detail, it.selected, supported = true, group = null, index = it.index)
    } ?: trackChoices(tracks, C.TRACK_TYPE_AUDIO)
    val title = meta?.title ?: info.title.orEmpty()

    // Bouton « Audio » → écran Réglages audio par-dessus le menu ; Retour y revient
    var showAudio by remember { mutableStateOf(audioOpen) }
    var backFromAudio by remember { mutableStateOf(false) } // au retour, le focus revient sur « Audio »
    val audioFocus = remember { FocusRequester() }
    if (showAudio) {
        BackHandler { showAudio = false }
        AudioSettings(
            audio = audio ?: AudioContext("", false, SoundAdvisor.advise(null, null), false),
            tracks = tracks,
            amp = amp,
            choices = serverAudio?.let { audioChoices },
            onSelectTrack = { choice ->
                if (serverAudio != null) choice?.let { serverAudio.onSelect(it.index) } else onSelectTrack(C.TRACK_TYPE_AUDIO, choice)
            },
            onAmp = onAmp,
            onAuto = onAuto,
            onApplyAdvice = onApplyAdvice,
            onClose = { showAudio = false },
            title = title,
        )
        LaunchedEffect(Unit) { backFromAudio = true }
        return
    }

    val tabs = PauseTab.entries.filter { tab ->
        when (tab) {
            PauseTab.CHAPTERS -> info.chapters.isNotEmpty()
            PauseTab.CAST -> !meta?.cast.isNullOrEmpty()
            else -> true
        }
    }
    var tab by remember { mutableStateOf(tabs.firstOrNull { it.label == initialTab } ?: tabs.first()) }
    // Distribution : OK sur un acteur ouvre sa filmographie PAR-DESSUS le film en
    // pause (rien n'est quitté : la lecture reprend où elle en était), et de là
    // l'écran « Télécharger » d'un film qu'on n'a pas. Retour revient d'un cran,
    // jusqu'à l'onglet Distribution du menu.
    var person by remember { mutableStateOf<Long?>(null) }
    var download by remember { mutableStateOf<DownloadTarget?>(null) }
    var backFromPerson by remember { mutableStateOf(false) } // au retour, le focus revient sur la distribution
    var openedPerson by remember { mutableStateOf<Long?>(null) } // acteur ouvert : c'est lui qui retrouve le focus au retour
    val shownPerson = person
    if (shownPerson != null && repository != null) {
        val context = LocalContext.current
        val target = download
        Box(Modifier.fillMaxSize().background(ArrColors.Night)) {
            if (target != null) {
                BackHandler { download = null }
                DownloadScreen(target, repository, absolute, onDone = { download = null })
            } else {
                BackHandler { person = null }
                PersonScreen(
                    personId = shownPerson,
                    repository = repository,
                    onOpen = { credit ->
                        when (credit) {
                            is CreditOpen.Download -> download = credit.target
                            // Sa fiche quitterait la lecture : on le dit, sans rien interrompre
                            is CreditOpen.Movie -> Toast.makeText(context, "Déjà dans ta médiathèque", Toast.LENGTH_SHORT).show()
                        }
                    },
                )
            }
        }
        LaunchedEffect(Unit) {
            backFromPerson = true
            backFromAudio = false
        }
        return
    }
    // Un « point d'accroche » par onglet : en descendant des réglages, le focus
    // arrive sur l'onglet affiché (et non sur le plus proche à l'écran)
    val tabFocus = remember { PauseTab.entries.associateWith { FocusRequester() } }
    // Sous-titres / Qualité : leur panneau remplace la rangée de l'onglet,
    // jusqu'au prochain onglet visité. Les onglets sont entre les réglages et
    // le panneau : en descendant, le focus passerait par un onglet, qui
    // referme le panneau. Le focus saute donc directement dans le panneau, et
    // Retour le referme en revenant sur son bouton.
    var panel by remember { mutableStateOf(if (initialTab == SUBTITLES_TAB) PausePanel.SUBTITLES else PausePanel.NONE) }
    var closedPanel by remember { mutableStateOf(PausePanel.NONE) } // refermé par Retour : focus à rendre à son bouton
    val qualityChoice = quality?.takeIf { it.options.size > 1 }
    val qualityFocus = remember { FocusRequester() } // choix en cours dans le panneau
    val qualityButtonFocus = remember { FocusRequester() }
    val subtitlesFocus = remember { FocusRequester() } // premier choix du panneau Sous-titres
    val subtitlesButtonFocus = remember { FocusRequester() }
    val resumeFocus = remember { FocusRequester() }
    val buttonsFocus = remember { FocusRequester() } // rangée de réglages (Haut depuis les onglets)
    val castFocus = remember { FocusRequester() } // rangée Distribution (retour de la filmographie)
    val personFocus = remember { FocusRequester() } // l'acteur dont on revient (retour de la filmographie)

    // Haut depuis la rangée de l'onglet : l'onglet ; depuis un panneau : son bouton
    // (un onglet refermerait le panneau sous le focus)
    val upToTab = Modifier.focusProperties { up = tabFocus.getValue(tab) }
    val subtitleChoices = trackChoices(tracks, C.TRACK_TYPE_TEXT)
    val content: @Composable () -> Unit = {
        when {
            panel == PausePanel.QUALITY && qualityChoice != null -> QualityPanel(
                qualityChoice,
                qualityFocus,
                itemModifier = Modifier.focusProperties { up = qualityButtonFocus },
            )
            panel == PausePanel.SUBTITLES -> TracksPanel(
                subtitleChoices,
                allowOff = true,
                download = subtitleDownload,
                modifier = Modifier.focusRequester(subtitlesFocus),
                itemModifier = Modifier.focusProperties { up = subtitlesButtonFocus },
            ) {
                onSelectTrack(C.TRACK_TYPE_TEXT, it)
            }
            else -> when (tab) {
                PauseTab.CHAPTERS -> ChaptersPanel(info.chapters, info.trickplay, position, duration, absolute, onSeek, upToTab)
                PauseTab.INFO -> InfoPanel(meta, info)
                PauseTab.CAST -> CastPanel(
                    meta,
                    Modifier.focusRequester(castFocus),
                    onPerson = if (repository != null) ({ id: Long -> openedPerson = id; person = id }) else null,
                    itemModifier = upToTab,
                    returnTo = openedPerson,
                    returnFocus = personFocus,
                )
            }
        }
    }

    // Réglages de la rangée de Reprendre, avec ce qu'ils valent en ce moment
    val settings = buildList {
        val (audioValue, audioDetail) = audioValue(audioChoices)
        add(PauseSetting(SettingKind.AUDIO, "Audio", audioValue, audioDetail, open = false, focus = audioFocus) { showAudio = true })
        val (subtitlesValue, subtitlesDetail) = subtitlesValue(subtitleChoices)
        add(
            PauseSetting(SettingKind.SUBTITLES, "Sous-titres", subtitlesValue, subtitlesDetail, open = panel == PausePanel.SUBTITLES, focus = subtitlesButtonFocus) {
                panel = PausePanel.SUBTITLES
            }
        )
        if (qualityChoice != null) {
            val (qualityValue, qualityDetail) = qualityValue(qualityChoice)
            add(
                PauseSetting(SettingKind.QUALITY, "Qualité", qualityValue, qualityDetail, open = panel == PausePanel.QUALITY, focus = qualityButtonFocus) {
                    panel = PausePanel.QUALITY
                }
            )
        }
    }

    val view = PauseView(
        info = info,
        meta = meta,
        position = position,
        duration = duration,
        absolute = absolute,
        // Pendule qui avance pendant la pause (heure en haut, « fini vers », « Fin à »)
        now = rememberNow(now),
        settings = settings,
        onResume = onResume,
        onSeek = onSeek,
        resumeFocus = resumeFocus,
        tabs = tabs,
        tab = tab,
        panelOpen = panel != PausePanel.NONE,
        tabFocus = tabFocus,
        onTab = { option ->
            tab = option
            panel = PausePanel.NONE
        },
        buttons = buttonsFocus,
        buttonsEntry = if (backFromAudio) audioFocus else resumeFocus,
        below = when (panel) {
            PausePanel.SUBTITLES -> subtitlesFocus
            PausePanel.QUALITY -> qualityFocus
            PausePanel.NONE -> tabFocus.getValue(tab)
        },
        onSkip = onSkip,
        onQuit = onQuit,
        content = content,
    )
    when (layoutTheme()) {
        UiTheme.CLASSIC -> PauseClassic(view)
        UiTheme.MOSAIC -> PauseMosaic(view)
        UiTheme.CINEMA -> PauseCinema(view)
        UiTheme.RAIL -> PauseRail(view)
    }

    // Panneau Sous-titres / Qualité ouvert : Retour le referme (sans quitter la lecture)
    BackHandler(enabled = panel != PausePanel.NONE) {
        closedPanel = panel
        panel = PausePanel.NONE
    }
    // Ouverture : focus dans le panneau ; fermeture par Retour : focus sur son bouton.
    // Une image d'attente : le panneau (ou le bouton) doit être affiché pour recevoir le focus.
    LaunchedEffect(panel) {
        withFrameNanos { }
        when (panel) {
            PausePanel.QUALITY -> runCatching { qualityFocus.requestFocus() }
            PausePanel.SUBTITLES -> runCatching { subtitlesFocus.requestFocus() }
            PausePanel.NONE -> {
                val back = when (closedPanel) {
                    PausePanel.QUALITY -> qualityButtonFocus
                    PausePanel.SUBTITLES -> subtitlesButtonFocus
                    PausePanel.NONE -> null
                }
                closedPanel = PausePanel.NONE
                back?.let { runCatching { it.requestFocus() } }
            }
        }
    }
    LaunchedEffect(Unit) {
        if (backFromPerson) {
            // Retour de la filmographie : l'onglet Distribution est resté affiché, le focus y revient
            backFromPerson = false
            withFrameNanos { } // la rangée doit être affichée pour recevoir le focus
            // L'acteur ouvert (la rangée, toute neuve, n'a pas de souvenir : sans ça, le premier acteur)
            if (runCatching { personFocus.requestFocus() }.isSuccess) return@LaunchedEffect
            if (runCatching { castFocus.requestFocus() }.isSuccess) return@LaunchedEffect
        }
        // Retour des Réglages audio : sur « Audio » (la rangée, toute neuve, n'a pas de souvenir :
        // c'est buttonsEntry qui l'y mène), sinon sur « Reprendre »
        runCatching { (if (backFromAudio) audioFocus else resumeFocus).requestFocus() }
    }
}

/**
 * Chapitres en vignettes 16:9. Image du chapitre extraite par Jellyfin
 * si elle existe ; sinon (cas le plus courant : extraction désactivée
 * par défaut dans Jellyfin) l'aperçu « trickplay » à cet instant ; sinon
 * une carte sobre avec le numéro du chapitre. [itemModifier] : règles de
 * focus de chaque vignette (Haut remonte à l'onglet).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun ChaptersPanel(
    chapters: List<Chapter>,
    trickplay: Trickplay?,
    position: Long,
    duration: Long,
    absolute: (String?) -> String?,
    onSeek: (Double) -> Unit,
    itemModifier: Modifier,
) {
    val seconds = position / 1000.0
    val sorted = remember(chapters) { chapters.sortedBy { it.start } }
    val current = chapterAt(sorted, seconds)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (current - 1).coerceAtLeast(0))
    val tiles = rememberTrickplayTiles(trickplay)
    // Taille des vignettes par thème (planches A/B/C) ; Classique : celle d'avant,
    // plus petite au téléphone pour que le nom tienne sous la vignette
    val theme = layoutTheme()
    val phone = LocalScreen.current.isPhone
    val thumbWidth = when (theme) {
        UiTheme.CINEMA -> 168.dp
        UiTheme.RAIL -> 140.dp
        UiTheme.MOSAIC -> 120.dp // tuiles de la planche C (spec : 120 × 68 dp)
        UiTheme.CLASSIC -> if (phone) 120.dp else 176.dp
    }
    val thumbHeight = thumbWidth * 9 / 16
    // Cinéma et Mosaïque écrivent le chapitre sur l'image ; Rail et Classique dessous
    val inside = theme == UiTheme.CINEMA || theme == UiTheme.MOSAIC
    LazyRow(
        state = listState,
        modifier = Modifier.focusRestorer(),
        // 8 dp en haut et en bas : la vignette grossie au focus n'est pas rognée
        contentPadding = PaddingValues(horizontal = gutter, vertical = if (theme == UiTheme.CLASSIC) 4.dp else 8.dp),
        horizontalArrangement = Arrangement.spacedBy(
            when (theme) {
                UiTheme.CLASSIC -> if (phone) 12.dp else 18.dp
                else -> 12.dp
            }
        ),
    ) {
        items(sorted.size, key = { sorted[it].index }) { i ->
            val chapter = sorted[i]
            val next = sorted.getOrNull(i + 1)?.start
            val isCurrent = i == current
            // Avancement dans le chapitre en cours (petite barre bleue sous l'image)
            val end = next ?: (duration / 1000.0)
            val within = if (isCurrent && end > chapter.start) ((seconds - chapter.start) / (end - chapter.start)).toFloat().coerceIn(0f, 1f) else 0f
            // Thèmes refaits : « 5 · Mer de verre », puis « 58:05 · en cours »
            val name = if (theme == UiTheme.CLASSIC) chapter.name else listOf("${i + 1}", chapter.name).filter { it.isNotBlank() }.joinToString(" · ")
            val time = formatClock(chapter.start.toLong()) + if (isCurrent && theme != UiTheme.CLASSIC) " · en cours" else ""
            Column(Modifier.width(thumbWidth)) {
                Surface(
                    onClick = { onSeek(chapter.start) },
                    modifier = itemModifier.width(thumbWidth).height(thumbHeight).tapToClick({ onSeek(chapter.start) }),
                    shape = ClickableSurfaceDefaults.shape(CardShape),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = if (theme == UiTheme.CLASSIC) 1.1f else 1.08f),
                    border = ClickableSurfaceDefaults.border(
                        focusedBorder = Border(BorderStroke(3.dp, Color.White), shape = CardShape),
                    ),
                    colors = ClickableSurfaceDefaults.colors(containerColor = ArrColors.Card, focusedContainerColor = ArrColors.Card),
                ) {
                    ChapterThumb(chapter, i + 1, trickplay, next, absolute, tiles)
                    if (inside) {
                        // Voile en bas de l'image : le texte reste lisible sur une scène claire
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(Brush.verticalGradient(0.35f to Color.Transparent, 1f to Color(0xE6050810)))
                        )
                        Column(Modifier.align(Alignment.BottomStart).padding(start = 10.dp, end = 10.dp, bottom = 9.dp)) {
                            Text(name, style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(time, style = MaterialTheme.typography.labelMedium, color = ArrColors.TextSecondary, maxLines = 1)
                        }
                    }
                    if (isCurrent) {
                        Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(4.dp).background(Color(0x66000000))) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(within).background(ArrColors.Accent))
                        }
                    }
                }
                if (!inside) {
                    Text(
                        name,
                        style = MaterialTheme.typography.labelLarge,
                        // Classique : nom du chapitre lu en bleu (inchangé) ; thèmes refaits : seule la barre est bleue
                        color = if (isCurrent && theme == UiTheme.CLASSIC) ArrColors.AccentText else Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                    Text(time, style = MaterialTheme.typography.labelMedium, color = if (theme == UiTheme.CLASSIC) Dim else ArrColors.TextSecondary)
                }
            }
        }
    }
}

/** Image d'un chapitre : la sienne, l'aperçu trickplay, ou une carte numérotée. */
@Composable
private fun ChapterThumb(
    chapter: Chapter,
    number: Int,
    trickplay: Trickplay?,
    nextStart: Double?,
    absolute: (String?) -> String?,
    tiles: TrickplayTiles,
) {
    val url = absolute(chapter.image)
    var imageFailed by remember(url) { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        // Fond : dégradé sombre et numéro du chapitre (visible tant que rien n'est chargé)
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.linearGradient(listOf(ArrColors.Card, ArrColors.CardDeep))),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                number.toString(),
                style = MaterialTheme.typography.displayMedium,
                color = Color(0x33FFFFFF),
            )
        }
        if (url != null && !imageFailed) {
            AsyncImage(
                model = url,
                contentDescription = chapter.name,
                contentScale = ContentScale.Crop,
                onError = { imageFailed = true }, // image annoncée mais introuvable : l'aperçu prend le relais
                modifier = Modifier.fillMaxSize(),
            )
        } else if (trickplay != null) {
            TrickplayImage(
                trickplay,
                TrickplayLogic.chapterPreviewAt(chapter.start, nextStart),
                absolute,
                tiles,
                Modifier.fillMaxSize(),
                crop = true,
            )
        }
    }
}

@Composable
private fun InfoPanel(meta: PlaybackMeta?, info: PlayInfo) {
    Column(Modifier.padding(horizontal = gutter).widthIn(max = 820.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            techBadges(meta?.file).forEach { Badge(it, highlight = true) }
            meta?.metaLine?.takeIf { it.isNotBlank() }?.let {
                Text(it, style = MaterialTheme.typography.labelLarge, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Text(
            meta?.overview ?: info.overview.orEmpty(),
            style = MaterialTheme.typography.bodyLarge,
            color = Color.White,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun CastPanel(
    meta: PlaybackMeta?,
    modifier: Modifier = Modifier,
    onPerson: ((tmdbId: Long) -> Unit)? = null,
    itemModifier: Modifier = Modifier, // règles de focus de chaque acteur (Haut remonte à l'onglet)
    returnTo: Long? = null, // acteur dont on revient (filmographie) : il porte [returnFocus]
    returnFocus: FocusRequester? = null,
) {
    val cast = meta?.cast.orEmpty().take(20)
    // Une rangée défilante ne dessine que ce qui est à l'écran : on la replace pour que l'acteur
    // dont on revient y soit, avec deux voisins à sa gauche (les trois premiers : rangée au début)
    val back = cast.indexOfFirst { it.tmdbId != null && it.tmdbId == returnTo }
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = (back - 2).coerceAtLeast(0))
    LazyRow(
        state = listState,
        modifier = modifier.focusRestorer(),
        contentPadding = PaddingValues(horizontal = gutter, vertical = 8.dp), // rond grossi au focus non coupé
        horizontalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        items(cast) { person ->
            Column(Modifier.width(96.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                // Toujours focusable (c'est ce qui fait défiler la rangée à la télécommande) ;
                // OK ouvre la filmographie quand l'acteur est connu de TMDB
                val open = { person.tmdbId?.let { id -> onPerson?.invoke(id) }; Unit }
                val anchor = if (returnFocus != null && person.tmdbId != null && person.tmdbId == returnTo) Modifier.focusRequester(returnFocus) else Modifier
                Surface(
                    onClick = open,
                    modifier = itemModifier.then(anchor).size(78.dp).tapToClick(open),
                    shape = ClickableSurfaceDefaults.shape(CircleShape),
                    scale = ClickableSurfaceDefaults.scale(focusedScale = 1.1f),
                    border = ClickableSurfaceDefaults.border(focusedBorder = Border(BorderStroke(3.dp, Color.White), shape = CircleShape)),
                    colors = ClickableSurfaceDefaults.colors(containerColor = ArrColors.Card, focusedContainerColor = ArrColors.Card),
                ) {
                    if (person.photo != null) {
                        // Portrait calé en haut : le visage n'est pas coupé par le rond
                        AsyncImage(
                            model = person.photo,
                            contentDescription = person.name,
                            contentScale = ContentScale.Crop,
                            alignment = Alignment.TopCenter,
                            modifier = Modifier.fillMaxSize().clip(CircleShape),
                        )
                    } else {
                        // Pas de photo : initiales
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text(castInitials(person.name), style = MaterialTheme.typography.titleLarge, color = Dim)
                        }
                    }
                }
                Text(person.name, style = MaterialTheme.typography.labelLarge, color = Color.White, maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp))
                Text(person.character, style = MaterialTheme.typography.labelMedium, color = Dim, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            }
        }
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun TracksPanel(
    choices: List<TrackChoice>,
    allowOff: Boolean,
    sidePadding: Dp = gutter,
    download: SubtitleDownload? = null,
    modifier: Modifier = Modifier, // menu pause : point d'accroche du focus (premier choix)
    itemModifier: Modifier = Modifier, // menu pause : règles de focus de chaque carte (Haut → son bouton)
    onSelect: (TrackChoice?) -> Unit,
) {
    if (choices.isEmpty() && !allowOff) {
        Text("Aucune piste", style = MaterialTheme.typography.bodyLarge, color = Dim, modifier = Modifier.padding(horizontal = sidePadding))
        return
    }
    LazyRow(
        modifier = modifier.focusRestorer(),
        contentPadding = PaddingValues(horizontal = sidePadding, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Outils en tête : visibles même quand le fichier n'a aucune piste
        if (download != null) {
            download.onClick?.let { onClick ->
                item {
                    OptionChip(
                        if (download.busy) "Bazarr…" else "⬇ Sous-titres FR",
                        download.note ?: if (download.busy) "Bazarr cherche (jusqu’à 2-3 min, la lecture continue)" else "Chercher avec Bazarr",
                        selected = false,
                        supported = !download.busy,
                        modifier = itemModifier,
                    ) { if (!download.busy) onClick() }
                }
            }
            download.onSync?.let { onSync ->
                item {
                    OptionChip("⟲ Resynchro auto", "Recaler sur le son (Bazarr)", selected = false, supported = !download.busy, modifier = itemModifier) {
                        if (!download.busy) onSync()
                    }
                }
            }
            download.onShift?.let { onShift ->
                val now = if (download.shiftMs == 0) "Pas de décalage" else "Décalage ${SubtitleShiftLogic.format(download.shiftMs)}"
                item {
                    OptionChip("− 0,5 s", "$now · plus tôt", selected = false, supported = true, modifier = itemModifier) {
                        onShift(-SubtitleShiftLogic.STEP_MS)
                    }
                }
                item {
                    OptionChip("+ 0,5 s", "$now · plus tard", selected = false, supported = true, modifier = itemModifier) {
                        onShift(SubtitleShiftLogic.STEP_MS)
                    }
                }
            }
        }
        if (allowOff) {
            item {
                OptionChip("Aucun", "Sous-titres désactivés", selected = choices.none { it.selected }, supported = true, modifier = itemModifier) { onSelect(null) }
            }
        }
        items(choices) { choice ->
            OptionChip(
                choice.label,
                if (choice.supported) choice.detail else (choice.detail + " · non lisible ici").trimStart(' ', '·'),
                selected = choice.selected,
                supported = choice.supported,
                modifier = itemModifier,
            ) { if (choice.supported) onSelect(choice) }
        }
    }
}

/**
 * Panneau du bouton « Qualité » : la qualité lue est cochée, l'indisponible
 * grisée. [focus] se pose sur la qualité en cours (sinon la première
 * disponible) : c'est là qu'arrive le focus à l'ouverture. Rangée simple
 * (2 ou 3 choix) : tous les choix existent dès l'affichage, le focus peut
 * s'y poser tout de suite.
 */
@Composable
private fun QualityPanel(choice: QualityChoice, focus: FocusRequester, itemModifier: Modifier) {
    val target = choice.options.firstOrNull { it.quality == choice.current && it.available }
        ?: choice.options.firstOrNull { it.available }
    Row(
        Modifier.padding(horizontal = gutter, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        choice.options.forEach { option ->
            OptionChip(
                option.title,
                option.detail,
                selected = option.quality == choice.current,
                supported = option.available,
                modifier = itemModifier.then(if (option == target) Modifier.focusRequester(focus) else Modifier),
            ) { if (option.available) choice.onSelect(option.quality) }
        }
    }
}

/** Taille, forme, fond et liseré d'une carte de choix, selon le thème. [edge] : null, pas de liseré. */
private class ChipLook(val width: Dp, val height: Dp, val shape: Shape, val container: Color, val edge: Color?)

private fun chipLook(theme: UiTheme, selected: Boolean): ChipLook = when (theme) {
    UiTheme.CINEMA -> ChipLook(280.dp, 64.dp, RoundedCornerShape(12.dp), if (selected) GlassStrong else Color(0x1FFFFFFF), null)
    UiTheme.RAIL -> ChipLook(260.dp, 66.dp, RoundedCornerShape(10.dp), if (selected) Color(0xFF1A2232) else ArrColors.CardDeep, Color(0x14FFFFFF))
    UiTheme.MOSAIC -> ChipLook(280.dp, 72.dp, RoundedCornerShape(14.dp), if (selected) Color(0x2EFFFFFF) else Color(0x14FFFFFF), null)
    UiTheme.CLASSIC -> ChipLook(260.dp, 66.dp, CardShape, if (selected) GlassStrong else Glass, null)
}

/**
 * Carte de choix (pistes, qualités) : coche ✓ sur le choix en cours,
 * blanche au focus, texte grisé si la piste est illisible, dans tous les
 * thèmes. Habillage de la carte selon le thème, comme les cartes de pistes
 * des planches « Réglages audio » :
 *  - Cinéma : verre, coins de 12 dp, 280 × 64 dp ;
 *  - Rail : bleu nuit des panneaux et liseré, coins de 10 dp, 260 × 66 dp ;
 *  - Mosaïque : tuile de verre léger, coins de 14 dp, 280 × 72 dp ;
 *  - Classique : inchangée (verre, 260 × 66 dp).
 */
@Composable
private fun OptionChip(
    title: String,
    detail: String,
    selected: Boolean,
    supported: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val look = chipLook(layoutTheme(), selected)
    Surface(
        onClick = onClick,
        // 260 dp au moins : « Audiodescription · Dolby Digital · Stéréo » tient sur une
        // ligne avec les polices des thèmes 2.15, plus larges que l'ancienne police condensée
        modifier = modifier.width(look.width).height(look.height).tapToClick(onClick),
        shape = ClickableSurfaceDefaults.shape(look.shape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        border = ClickableSurfaceDefaults.border(
            border = look.edge?.let { Border(BorderStroke(1.dp, it), shape = look.shape) } ?: Border.None,
            focusedBorder = Border.None,
        ),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = look.container,
            contentColor = if (supported) Color.White else Color(0x66FFFFFF),
            focusedContainerColor = Color.White,
            focusedContentColor = Ink,
        ),
    ) {
        Row(Modifier.fillMaxSize().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(detail, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (selected) {
                Spacer(Modifier.width(8.dp))
                Text("✓", style = MaterialTheme.typography.titleLarge, color = ArrColors.AccentText)
            }
        }
    }
}
