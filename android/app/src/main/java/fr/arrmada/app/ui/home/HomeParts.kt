package fr.arrmada.app.ui.home

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import fr.arrmada.app.data.FamilyProfile
import fr.arrmada.app.ui.components.ArtImage
import fr.arrmada.app.ui.components.ChoiceDialog
import fr.arrmada.app.ui.components.FocusPanel
import fr.arrmada.app.ui.components.Glass
import fr.arrmada.app.ui.components.GlassIcons
import fr.arrmada.app.ui.components.Ink
import fr.arrmada.app.ui.components.LocalScreen
import fr.arrmada.app.ui.components.PillShape
import fr.arrmada.app.ui.components.PosterGlow
import fr.arrmada.app.ui.components.Pressed
import fr.arrmada.app.ui.components.ProgressBar
import fr.arrmada.app.ui.components.tapToClick
import fr.arrmada.app.ui.profiles.ProfileAvatar
import fr.arrmada.app.ui.theme.ArrColors
import fr.arrmada.app.ui.theme.LocalThemeFonts
import kotlinx.coroutines.delay
import java.time.LocalDateTime

/*
 * Pièces de l'accueil partagées par tous les thèmes : le focus de départ,
 * la touche Retour, le menu « Plus », l'heure, la pastille du profil et les
 * deux tuiles « En ce moment ». Une seule définition de chaque : un thème
 * ne peut pas se comporter autrement qu'un autre avec la télécommande.
 */

// ── Télécommande ──

/**
 * Focus de l'accueil. À la télécommande, il faut toujours qu'un élément ait
 * le focus (sinon les flèches ne « voient » rien) :
 *  - [placed] : le focus de départ n'est posé qu'une fois par affichage de
 *    l'accueil ; une rangée qui arrive plus tard (les sagas) ne le vole pas ;
 *  - [menu] : l'entrée « Accueil » du menu, où la touche Retour ramène ;
 *  - [lastRow] : la rangée qui avait le focus en dernier (voir [rememberedRow]) ;
 *  - [last] : la carte ou la tuile qui avait le focus en dernier. C'est la
 *    seule chose rangée quand on quitte l'accueil (fiche ouverte, lecture,
 *    autre écran), comme l'appli range déjà la position de défilement ;
 *  - [restore] : au retour, l'élément à qui rendre le focus (voir [rememberHomeFocus]).
 */
class HomeFocus(saved: String? = null, val restore: String? = null) {
    val menu = FocusRequester()
    var placed = false
    var lastRow: FocusRequester? = null
    var last: String? = saved
}

/**
 * Le [HomeFocus] de l'accueil, qui survit à une visite ailleurs.
 *
 * Pourquoi : en revenant d'une fiche, l'accueil est redessiné de zéro mais
 * sa liste revient défilée là où on l'avait laissée (c'est l'appli qui la
 * range). Le focus de départ visait la première carte… qui n'est souvent
 * plus à l'écran : focus nulle part, la télécommande ne répondait plus.
 * Désormais on range aussi la clé de la carte quittée et c'est elle qui
 * reprend le focus. [known] dit si cette clé existe encore (une carte
 * « Reprendre » disparaît quand on a fini le film) ; sinon, départ normal.
 *
 * Filet de sécurité (TV) : si rien n'a pris le focus trois images après
 * l'affichage (carte retenue plus à l'écran, rangées masquées entre-temps),
 * il va sur « Accueil » dans le menu. Jamais d'accueil sans focus.
 */
@Composable
fun rememberHomeFocus(known: (String) -> Boolean): HomeFocus {
    val focus = rememberSaveable(
        saver = Saver<HomeFocus, String>(
            save = { it.last },
            restore = { key -> HomeFocus(saved = key, restore = key.takeIf(known)) },
        ),
    ) { HomeFocus() }
    if (!LocalScreen.current.isTouch) {
        LaunchedEffect(focus) {
            repeat(3) { withFrameNanos { } }
            if (!focus.placed) {
                focus.placed = true
                runCatching { focus.menu.requestFocus() }
            }
        }
    }
    return focus
}

/**
 * À poser sur une rangée (liste horizontale, ou groupe des deux tuiles) :
 *  - la rangée retient sa carte : quand le focus y revient, il se repose sur
 *    la carte qu'on y avait quittée (focusRestorer) ;
 *  - l'accueil retient la rangée ([HomeFocus.lastRow]) : un menu latéral peut
 *    y renvoyer le focus (Droite depuis le menu du thème Rail).
 *
 * Pourquoi deux étages faits à la main : focusRestorer ne retient que son
 * enfant direct, et deux focusRestorer emboîtés (liste des rangées, puis
 * rangée) se gênent dans cette version de Compose : le focus finissait sur
 * la liste elle-même, donc nulle part pour la télécommande.
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun Modifier.rememberedRow(focus: HomeFocus): Modifier {
    val requester = remember { FocusRequester() }
    // La rangée quitte l'écran (défilement, données rechargées) : on l'oublie,
    // demander le focus à une rangée disparue ferait planter l'appli
    DisposableEffect(requester) {
        onDispose { if (focus.lastRow === requester) focus.lastRow = null }
    }
    return this
        .onFocusChanged { if (it.hasFocus) focus.lastRow = requester }
        .focusRequester(requester)
        .focusRestorer()
}

/**
 * À poser sur chaque carte et tuile de l'accueil, et sur l'entrée « Accueil »
 * du menu :
 *  - [key] : le nom de l'élément (clé de carte, [HomeModel.TONIGHT]…). Il est
 *    retenu quand l'élément prend le focus ; au retour sur l'accueil, c'est
 *    l'élément retenu qui reprend le focus ([HomeFocus.restore]) ;
 *  - [first] : le tout premier élément de l'accueil, qui prend le focus au
 *    lancement (ou quand il n'y a rien à reprendre).
 * La demande part de l'élément lui-même et non de l'écran : dans une liste,
 * une carte n'existe qu'une fois affichée, la demander plus tôt ne donnait
 * rien (focus nulle part au lancement).
 * Téléphone / tablette : rien, on y touche l'écran, un contour de focus
 * posé d'office sur une carte n'aurait pas de sens.
 */
@Composable
fun Modifier.startFocus(focus: HomeFocus, first: Boolean, key: String? = null): Modifier {
    if (LocalScreen.current.isTouch) return this
    val tracked = if (key == null) this else this.onFocusChanged { if (it.hasFocus) focus.last = key }
    // Rien à reprendre : le premier élément ; sinon, seulement l'élément retenu
    val mine = if (focus.restore != null) key == focus.restore else first
    if (!mine) return tracked
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (!focus.placed) {
            focus.placed = true
            runCatching { requester.requestFocus() }
        }
    }
    return tracked.focusRequester(requester)
}

/**
 * Touche Retour sur l'accueil TV : depuis les rangées, elle ramène au menu
 * (sur « Accueil ») ; un second appui, depuis le menu, quitte l'appli. Sans
 * cela, Retour au milieu d'une rangée fermait l'appli d'un coup.
 * Téléphone / tablette : rien à faire, Retour garde son rôle habituel.
 */
@Composable
fun BackToMenu(focus: HomeFocus, menuHasFocus: Boolean) {
    if (!LocalScreen.current.isTv) return
    // Pas d'activité autour (aperçu hors appli) : rien à intercepter
    if (LocalOnBackPressedDispatcherOwner.current == null) return
    BackHandler(enabled = !menuHasFocus) { runCatching { focus.menu.requestFocus() } }
}

/** Entrées rangées sous « Plus » dans les thèmes à menu court (Cinéma, Mosaïque). */
val PLUS_ENTRIES = listOf("videos" to "Vidéos", "discover" to "Découvrir", "apps" to "Applis", "settings" to "Réglages")

/** Menu « Plus » : les écrans moins fréquents, à un clic du menu au lieu d'allonger la barre. */
@Composable
fun PlusMenu(onGo: (String) -> Unit, onDismiss: () -> Unit) {
    ChoiceDialog("Plus", PLUS_ENTRIES.map { (route, label) -> label to { onGo(route) } }, onDismiss)
}

// ── Heure ──

private const val CLOCK_TICK_MS = 15_000L

/**
 * La pendule où [rememberNow] lit l'heure : celle du système. Un test la
 * remplace (CompositionLocalProvider) pour faire passer 18 minutes sans
 * attendre, comme on pointerait un serveur sur un NTP de recette.
 */
val LocalWallClock = staticCompositionLocalOf<() -> LocalDateTime> { { LocalDateTime.now() } }

/**
 * L'heure qu'affichent l'accueil, la fiche et le menu pause, à la minute.
 * [fixed] : heure imposée (tests, captures d'écran). Sinon elle avance toute
 * seule : c'est elle qui tient à jour « fini vers 22:01 » quand l'écran reste
 * ouvert. On ne change de valeur qu'au passage de la minute, pour ne pas
 * redessiner l'écran pour rien.
 */
@Composable
fun rememberNow(fixed: LocalDateTime?): LocalDateTime {
    if (fixed != null) return fixed
    val wall = LocalWallClock.current
    val now by produceState(wall().withSecond(0).withNano(0), wall) {
        while (true) {
            delay(CLOCK_TICK_MS)
            val minute = wall().withSecond(0).withNano(0)
            if (minute != value) value = minute
        }
    }
    return now
}

/** « 20:47 » */
@Composable
fun ClockText(now: LocalDateTime, modifier: Modifier = Modifier) {
    Text("%02d:%02d".format(now.hour, now.minute), style = MaterialTheme.typography.titleMedium, color = Color.White, maxLines = 1, modifier = modifier)
}

// ── Barre du haut ──

/**
 * Avatar et nom du profil qui regarde : OK ramène à « Qui regarde ? ».
 * [compact] : l'avatar seul, quand le nom est déjà écrit à côté (« Bonsoir
 * Thomas » du thème Mosaïque).
 */
@Composable
internal fun ViewerChip(viewer: FamilyProfile, onClick: () -> Unit, modifier: Modifier = Modifier, compact: Boolean = false) {
    Surface(
        onClick = onClick,
        modifier = modifier
            .height(34.dp)
            // Avatar seul : son nom n'est plus écrit, on le dit aux lecteurs d'écran
            .then(if (compact) Modifier.semantics { contentDescription = "Profil ${viewer.name}, changer de profil" } else Modifier)
            .tapToClick(onClick),
        shape = ClickableSurfaceDefaults.shape(RoundedCornerShape(17.dp)),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Glass,
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Ink,
        ),
    ) {
        Row(
            Modifier.padding(start = 4.dp, end = if (compact) 4.dp else 12.dp).fillMaxHeight(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ProfileAvatar(viewer, 26.dp)
            if (!compact) Text(viewer.name, style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

/**
 * Pastille « ⬇ 2 en cours » de la barre du haut : visible sans avoir à
 * mettre le focus sur un pictogramme. La flèche est bleue (bleu = « en
 * cours »), la pastille devient blanche au focus comme tout bouton.
 */
@Composable
internal fun DownloadsPill(count: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(34.dp).semantics { contentDescription = "Téléchargements, $count en cours" }.tapToClick(onClick),
        shape = ClickableSurfaceDefaults.shape(PillShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.06f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = Glass,
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Ink,
            pressedContainerColor = Pressed,
            pressedContentColor = Ink,
        ),
    ) {
        Row(
            Modifier.padding(start = 10.dp, end = 13.dp).fillMaxHeight(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            // Au repos (texte blanc) la flèche est bleue ; au focus elle suit le texte sombre
            val content = LocalContentColor.current
            Image(
                imageVector = GlassIcons.Download,
                contentDescription = null,
                colorFilter = ColorFilter.tint(if (content == Ink) Ink else ArrColors.Accent),
                modifier = Modifier.size(17.dp),
            )
            Text("$count en cours", style = MaterialTheme.typography.labelLarge, maxLines = 1)
        }
    }
}

// ── Tuiles « En ce moment » ──

/** Hauteur des tuiles posées dans une rangée (celle d'une vignette paysage). */
val NowTileHeight = 112.dp

/**
 * Les deux tuiles « Ce soir » et « Téléchargements » : un résumé de ce que
 * leurs écrans montreraient, OK ouvre l'écran. Elles remplissent la place
 * que [modifier] leur donne, côte à côte ou l'une sous l'autre ([vertical]).
 *
 * [onFocus] reçoit la clé de la tuile ([HomeModel.TONIGHT],
 * [HomeModel.DOWNLOADS]) : le gabarit en tire le héros. [focus] : le focus
 * de l'accueil (les tuiles sont retenues au départ, et reprennent le focus au
 * retour) ; [first] : la rangée est en tête, la première tuile prend le
 * focus de départ.
 * [tinted] : fond teinté par la première affiche (thème Mosaïque).
 */
@Composable
fun NowTiles(
    model: HomeModel,
    absolute: (String?) -> String?,
    actions: HomeActions,
    onFocus: (String) -> Unit,
    modifier: Modifier = Modifier,
    focus: HomeFocus? = null,
    first: Boolean = false,
    tinted: Boolean = false,
    vertical: Boolean = false,
) {
    val tonight = model.tonight
    val downloads = model.downloads
    val tiles: @Composable (Modifier) -> Unit = { share ->
        NowTile(
            tag = "tile-tonight",
            label = "Ce soir",
            headline = tonight.slot,
            line = tonight.line,
            // En colonne (tuiles étroites) : deux affiches au plus, le texte garde sa place
            posters = tonight.picks.take(if (vertical) 2 else Int.MAX_VALUE).map { absolute(it.item?.posterUrl) to it.title },
            progress = null,
            tinted = tinted,
            lines = if (vertical) 2 else 1,
            onClick = { actions.go("tonight") },
            onFocus = { onFocus(HomeModel.TONIGHT) },
            modifier = if (focus != null) share.startFocus(focus, first, HomeModel.TONIGHT) else share,
        )
        NowTile(
            tag = "tile-downloads",
            label = "Téléchargements",
            headline = downloads.headline,
            // « Oppenheimer · prêt vers 21:02 » ; rien en cours : pas de seconde ligne
            line = listOfNotNull(downloads.title, downloads.ready).joinToString(" · ").ifBlank { null },
            posters = listOfNotNull(downloads.first?.let { absolute(it.posterUrl) to it.title }),
            progress = downloads.progress,
            tinted = tinted,
            lines = if (vertical) 2 else 1,
            onClick = { actions.go("queue") },
            onFocus = { onFocus(HomeModel.DOWNLOADS) },
            modifier = if (focus != null) share.startFocus(focus, false, HomeModel.DOWNLOADS) else share,
        )
    }
    if (vertical) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) { tiles(Modifier.weight(1f).fillMaxWidth()) }
    } else {
        Row(modifier, horizontalArrangement = Arrangement.spacedBy(14.dp)) { tiles(Modifier.weight(1f).fillMaxHeight()) }
    }
}

/** Une tuile : texte à gauche, affiches en éventail à droite. */
@Composable
private fun NowTile(
    tag: String, // étiquette de test : les tests de télécommande retrouvent la tuile par elle
    label: String,
    headline: String,
    line: String?,
    posters: List<Pair<String?, String>>, // adresse de l'affiche, titre
    progress: Float?,
    tinted: Boolean,
    lines: Int, // lignes permises au texte du bas (2 dans une tuile étroite)
    onClick: () -> Unit,
    onFocus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val firstPoster = posters.firstOrNull()?.first
    var tint by remember(firstPoster) { mutableStateOf(PosterGlow.cached(firstPoster)) }
    // Teinte : la couleur de l'affiche, fondue dans le fond sombre pour garder le texte lisible
    val base = ArrColors.CardDeep.copy(alpha = 0.92f)
    val container = tint?.takeIf { tinted }?.let { lerp(ArrColors.CardDeep, it, 0.38f) } ?: base
    FocusPanel(
        onClick = onClick,
        modifier = modifier.testTag(tag),
        onFocus = { if (it) onFocus() },
        container = container,
        focusedContainer = if (container == base) ArrColors.Card else container,
    ) {
        Row(Modifier.fillMaxSize().padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 10.dp)) {
                Text(
                    label.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.3.sp),
                    color = ArrColors.TextSecondary, // le bleu est réservé à ce qui est en cours (progression, élément actif)
                    maxLines = 1,
                )
                Text(
                    headline,
                    style = LocalThemeFonts.current.tile.copy(fontSize = 21.sp, lineHeight = 27.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp),
                )
                if (line != null) {
                    Text(
                        line,
                        style = MaterialTheme.typography.bodyMedium,
                        color = ArrColors.TextSecondary,
                        maxLines = lines,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
                if (progress != null) ProgressBar(progress, Modifier.padding(top = 8.dp).fillMaxWidth(0.85f))
            }
            // Affiches qui se chevauchent, la première au-dessus
            Row(Modifier.fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy((-16).dp)) {
                posters.forEachIndexed { index, (url, title) ->
                    ArtImage(
                        url,
                        title,
                        Modifier
                            .zIndex((posters.size - index).toFloat())
                            .fillMaxHeight()
                            .aspectRatio(2f / 3f, matchHeightConstraintsFirst = true)
                            .clip(RoundedCornerShape(6.dp))
                            .border(1.dp, Color(0x33FFFFFF), RoundedCornerShape(6.dp)),
                        onColor = if (index == 0 && tinted) ({ tint = it }) else null,
                    )
                }
            }
        }
    }
}

// ── Rangées ──

/**
 * Où le défilement vertical amène l'élément qui prend le focus : son haut à
 * [head] du haut de la zone, c'est-à-dire sa rangée calée tout en haut.
 *
 * D'origine, une liste ne défile que du strict nécessaire pour montrer
 * l'élément au focus : la rangée suivante resterait coincée en bas, à
 * moitié coupée. Ici on ne change que la *cible* du défilement ; tout le
 * reste (qui a le focus, quand défiler) reste le mécanisme standard.
 */
@OptIn(ExperimentalFoundationApi::class)
private class RowSnap(private val head: Float) : BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = offset - head
}

/**
 * Les rangées d'un accueil « à rangée active » : celle qui a le focus se
 * cale en haut de la zone, la suivante dépasse en bas. [head] : distance
 * entre le haut d'une rangée et le haut de ses cartes (la même pour toutes
 * les rangées du gabarit). [header] : bloc placé avant les rangées et qui
 * défile avec elles (les tuiles du thème Mosaïque).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun SnapRows(
    rows: List<HomeRow>,
    head: Dp,
    modifier: Modifier = Modifier,
    header: (@Composable () -> Unit)? = null,
    row: @Composable (index: Int, row: HomeRow) -> Unit,
) {
    val density = LocalDensity.current
    // Le réglage d'origine, rendu tel quel au défilement horizontal de chaque rangée
    val horizontal = LocalBringIntoViewSpec.current
    val snap = remember(density, head) { RowSnap(with(density) { head.toPx() }) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides snap) {
        LazyColumn(
            // Marge basse : la dernière rangée peut, elle aussi, monter en haut de la zone
            contentPadding = PaddingValues(bottom = 120.dp),
            modifier = modifier.fillMaxSize(),
        ) {
            if (header != null) {
                item(key = "header") { CompositionLocalProvider(LocalBringIntoViewSpec provides horizontal) { header() } }
            }
            itemsIndexed(rows, key = { _, item -> item.row.id }) { index, item ->
                CompositionLocalProvider(LocalBringIntoViewSpec provides horizontal) { row(index, item) }
            }
        }
    }
}

/** Pastille technique au contour fin (« 4K », « DOLBY VISION ») : une information, pas un bouton. */
@Composable
internal fun OutlineBadge(text: String) {
    val shape = RoundedCornerShape(5.dp)
    Box(Modifier.border(1.dp, Color(0x99FFFFFF), shape).padding(horizontal = 6.dp, vertical = 1.dp)) {
        Text(text.uppercase(), style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.6.sp), color = Color.White, maxLines = 1)
    }
}
