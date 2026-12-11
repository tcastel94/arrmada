package fr.arrmada.app.ui.home

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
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
 *  - [menu] : l'entrée « Accueil » du menu, où la touche Retour ramène.
 */
class HomeFocus {
    val menu = FocusRequester()
    var placed = false
}

/**
 * À poser sur le tout premier élément de l'accueil ([first]) : il prend le
 * focus dès qu'il est à l'écran. La demande part de l'élément lui-même et
 * non de l'écran : dans une liste, une carte n'existe qu'une fois affichée,
 * la demander plus tôt ne donnait rien (focus nulle part au lancement).
 * Téléphone / tablette : rien, on y touche l'écran, un contour de focus
 * posé d'office sur la première carte n'aurait pas de sens.
 */
@Composable
fun Modifier.startFocus(focus: HomeFocus, first: Boolean): Modifier {
    if (!first || LocalScreen.current.isTouch) return this
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (!focus.placed) {
            focus.placed = true
            runCatching { requester.requestFocus() }
        }
    }
    return this.focusRequester(requester)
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
 * L'heure qu'affiche l'accueil, à la minute. [fixed] : heure imposée (tests,
 * captures d'écran). Sinon elle avance toute seule : c'est elle qui tient à
 * jour « fini vers 22:01 » quand l'accueil reste ouvert. On ne change de
 * valeur qu'au passage de la minute, pour ne pas redessiner l'écran pour rien.
 */
@Composable
fun rememberNow(fixed: LocalDateTime?): LocalDateTime {
    if (fixed != null) return fixed
    val now by produceState(LocalDateTime.now().withSecond(0).withNano(0)) {
        while (true) {
            delay(CLOCK_TICK_MS)
            val minute = LocalDateTime.now().withSecond(0).withNano(0)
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

/** Avatar et nom du profil qui regarde : OK ramène à « Qui regarde ? ». */
@Composable
internal fun ViewerChip(viewer: FamilyProfile, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Surface(
        onClick = onClick,
        modifier = modifier.height(34.dp).tapToClick(onClick),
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
            Modifier.padding(start = 4.dp, end = 12.dp).fillMaxHeight(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ProfileAvatar(viewer, 26.dp)
            Text(viewer.name, style = MaterialTheme.typography.labelLarge, maxLines = 1)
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
 * [HomeModel.DOWNLOADS]) : le gabarit en tire le héros. [focus] non null :
 * la première tuile prend le focus de départ (rangée placée en tête).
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
            posters = tonight.picks.map { absolute(it.item?.posterUrl) to it.title },
            progress = null,
            tinted = tinted,
            onClick = { actions.go("tonight") },
            onFocus = { onFocus(HomeModel.TONIGHT) },
            modifier = if (focus != null) share.startFocus(focus, true) else share,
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
            onClick = { actions.go("queue") },
            onFocus = { onFocus(HomeModel.DOWNLOADS) },
            modifier = share,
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
                    color = ArrColors.AccentText,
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
                        maxLines = 1,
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
