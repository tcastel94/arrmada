package fr.arrmada.app.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.BringIntoViewSpec
import androidx.compose.foundation.gestures.LocalBringIntoViewSpec
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import fr.arrmada.app.R
import fr.arrmada.app.data.HomeLayoutLogic
import fr.arrmada.app.ui.components.Dim
import fr.arrmada.app.ui.components.GlassIconButton
import fr.arrmada.app.ui.components.GlassIcons
import fr.arrmada.app.ui.components.GlassTab
import fr.arrmada.app.ui.components.KenBurnsBackdrop
import fr.arrmada.app.ui.components.KeyHint
import fr.arrmada.app.ui.components.LandscapeCard
import fr.arrmada.app.ui.components.ProgressBar
import fr.arrmada.app.ui.components.gutter
import fr.arrmada.app.ui.theme.ArrColors
import fr.arrmada.app.ui.theme.LocalThemeFonts
import java.time.LocalDateTime

/*
 * Thème « Cinéma » (thème par défaut) : l'image du titre au focus occupe
 * tout l'écran, un grand héros dit l'essentiel, et une seule rangée est
 * active sous lui — la suivante dépasse en bas pour montrer qu'il y a une
 * suite. Bas appelle la rangée suivante à la place de la première.
 *
 * Écran de référence : Shield en 1080p, soit 960 × 540 dp. Rien d'utile à
 * moins de 48 dp des bords gauche / droit ni de 27 dp du haut / bas (zone
 * que certains téléviseurs rognent).
 */

/** Marge haute de sécurité de l'écran TV. */
private val SafeTop = 27.dp

/**
 * Hauteur réservée au héros : fixe, pour que les rangées ne sautent pas
 * quand le texte change. Elle tient le cas le plus haut (titre sur deux
 * lignes, ligne d'état, résumé, progression) ; un héros plus court est calé
 * en bas, pour garder le même écart avec les rangées.
 */
private val HeroHeight = 216.dp

/** Bandeau du nom d'une rangée. */
private val RowHead = 34.dp

/** Marge au-dessus et au-dessous des vignettes : la place du zoom et du halo au focus. */
private val RowPad = 10.dp

/** Vignette paysage 16:9 de toutes les rangées. */
private val CardWidth = 200.dp

/** Menu court du thème : les sections les plus utilisées, le reste sous « Plus ». */
private val CINEMA_TABS = listOf(
    "home" to "Accueil", "movies" to "Films", "series" to "Séries", "music" to "Musique", "tonight" to "Ce soir", "plus" to "Plus",
)

@Composable
internal fun HomeCinema(model: HomeModel, state: HomeState, absolute: (String?) -> String?, actions: HomeActions, now: LocalDateTime) {
    var focusKey by remember { mutableStateOf<String?>(null) } // carte ou tuile au focus : elle choisit le héros
    val focus = remember { HomeFocus() }
    var menuHasFocus by remember { mutableStateOf(false) }
    var plus by remember { mutableStateOf(false) } // menu « Plus » ouvert
    val shown = model.hero(focusKey)

    // Fond : celui de l'élément au focus ; il n'en a pas (tuile « Rien en cours ») : celui du premier titre
    KenBurnsBackdrop(url = shown?.backdrop ?: model.default?.backdrop) {
        // Voile bas renforcé : les noms de rangées restent lisibles sur une image claire
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.44f to Color.Transparent, 0.64f to Color(0xB80A0E16), 1f to ArrColors.Night)))
        Column(Modifier.fillMaxSize()) {
            // ── Barre du haut ── (zIndex : le nom d'un pictogramme au focus passe par-dessus le héros)
            Row(
                Modifier
                    .fillMaxWidth()
                    .zIndex(1f)
                    .padding(top = SafeTop)
                    .padding(horizontal = gutter)
                    .testTag("menu")
                    .onFocusChanged { menuHasFocus = it.hasFocus },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Image(painterResource(R.drawable.ic_logo), contentDescription = "ArrMada", modifier = Modifier.size(28.dp))
                Spacer(Modifier.width(10.dp))
                // Onglets : défilent si la place manque (le focus amène l'onglet à l'écran)
                Row(
                    Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    CINEMA_TABS.forEach { (route, label) ->
                        GlassTab(
                            label,
                            selected = route == "home",
                            current = route == "home",
                            onClick = {
                                when (route) {
                                    "home" -> Unit // on y est
                                    "plus" -> plus = true
                                    else -> actions.go(route)
                                }
                            },
                            // « Accueil » : Retour y ramène ; accueil sans aucune rangée : il prend le focus de départ
                            modifier = if (route == "home") Modifier.focusRequester(focus.menu).startFocus(focus, model.rows.isEmpty()) else Modifier,
                        )
                    }
                }
                Spacer(Modifier.width(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    GlassIconButton(GlassIcons.Search, "Rechercher", onClick = { actions.go("search") })
                    // Téléchargements : le nombre en clair quand il y en a, sinon le pictogramme seul
                    if (state.downloads > 0) {
                        DownloadsPill(state.downloads, { actions.go("queue") })
                    } else {
                        GlassIconButton(GlassIcons.Download, "Téléchargements", onClick = { actions.go("queue") })
                    }
                    ClockText(now, Modifier.padding(horizontal = 4.dp))
                    actions.viewer?.let { viewer -> ViewerChip(viewer, { actions.go("profiles") }) }
                }
            }

            // ── Héros : l'élément au focus ──
            // contentKey : le fondu ne joue que quand on change de titre, pas quand l'heure
            // avance (« fini vers… » se met à jour sans animation)
            AnimatedContent(
                targetState = shown,
                transitionSpec = { fadeIn(tween(320)) togetherWith fadeOut(tween(200)) },
                contentKey = { it?.let { hero -> hero.kicker + "/" + hero.title } },
                label = "hero",
                modifier = Modifier.padding(start = gutter, top = 14.dp, bottom = 8.dp).height(HeroHeight),
            ) { current ->
                Box(Modifier.fillMaxHeight(), contentAlignment = Alignment.BottomStart) {
                    if (current != null) CinemaHero(current)
                }
            }

            // ── Rangées ──
            CinemaRows(model, absolute, actions, focus) { focusKey = it }
        }
    }

    if (plus) PlusMenu(actions.go) { plus = false }
    BackToMenu(focus, menuHasFocus)
}

/** Le héros : nom de la rangée, titre (ou logo), faits et pastilles, résumé, progression. */
@Composable
private fun CinemaHero(hero: Hero) {
    Column(Modifier.widthIn(max = 540.dp)) {
        if (!hero.kicker.isNullOrBlank()) {
            Text(
                hero.kicker.uppercase(),
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 1.9.sp),
                color = ArrColors.AccentText,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (hero.logo != null) {
            AsyncImage(
                model = hero.logo,
                contentDescription = hero.title,
                contentScale = ContentScale.Fit,
                alignment = Alignment.CenterStart,
                modifier = Modifier.padding(top = 8.dp).heightIn(max = 66.dp).widthIn(max = 300.dp),
            )
        } else {
            // Deux lignes au plus ; un titre long passe dans un corps plus petit avant d'être coupé (…)
            val long = hero.title.length > 24
            Text(
                hero.title.uppercase(),
                style = LocalThemeFonts.current.display.copy(fontSize = if (long) 25.sp else 34.sp, lineHeight = if (long) 29.sp else 36.sp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 5.dp),
            )
        }
        if (hero.meta.isNotBlank() || hero.badges.isNotEmpty()) {
            Row(Modifier.padding(top = 9.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                if (hero.meta.isNotBlank()) {
                    Text(
                        hero.meta,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                        color = ArrColors.TextSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false).padding(end = 3.dp),
                    )
                }
                hero.badges.take(3).forEach { OutlineBadge(it) }
            }
        }
        if (hero.note != null) {
            Text(hero.note, style = MaterialTheme.typography.labelLarge, color = ArrColors.AccentText, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
        }
        if (!hero.overview.isNullOrBlank()) {
            Text(
                hero.overview,
                style = MaterialTheme.typography.bodyLarge,
                color = ArrColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (hero.progress != null || hero.remaining != null) {
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (hero.progress != null) ProgressBar(hero.progress, Modifier.width(210.dp), height = 4.dp)
                if (hero.remaining != null) Text(hero.remaining, style = MaterialTheme.typography.labelLarge, maxLines = 1)
            }
        }
    }
}

/** Pastille technique au contour fin (« 4K », « DOLBY VISION ») : une information, pas un bouton. */
@Composable
private fun OutlineBadge(text: String) {
    val shape = RoundedCornerShape(5.dp)
    Box(Modifier.border(1.dp, Color(0x99FFFFFF), shape).padding(horizontal = 6.dp, vertical = 1.dp)) {
        Text(text.uppercase(), style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.6.sp), color = Color.White, maxLines = 1)
    }
}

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

/** Les rangées : celle qui a le focus est calée en haut de la zone, la suivante dépasse. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CinemaRows(model: HomeModel, absolute: (String?) -> String?, actions: HomeActions, focus: HomeFocus, onFocus: (String) -> Unit) {
    val density = LocalDensity.current
    // Le réglage d'origine, rendu tel quel au défilement horizontal de chaque rangée
    val horizontal = LocalBringIntoViewSpec.current
    val snap = remember(density) { RowSnap(with(density) { (RowHead + RowPad).toPx() }) }
    CompositionLocalProvider(LocalBringIntoViewSpec provides snap) {
        LazyColumn(
            // Marge basse : la dernière rangée peut, elle aussi, monter en haut de la zone
            contentPadding = PaddingValues(bottom = 96.dp),
            modifier = Modifier.fillMaxSize(),
        ) {
            itemsIndexed(model.rows, key = { _, row -> row.row.id }) { index, row ->
                CompositionLocalProvider(LocalBringIntoViewSpec provides horizontal) {
                    CinemaRow(model, row, first = index == 0, absolute, actions, focus, onFocus)
                }
            }
        }
    }
}

/** Une rangée : son nom (et le rappel des touches quand elle a le focus), puis ses vignettes ou les deux tuiles. */
@Composable
private fun CinemaRow(
    model: HomeModel,
    row: HomeRow,
    first: Boolean, // première rangée affichée : son premier élément prend le focus de départ
    absolute: (String?) -> String?,
    actions: HomeActions,
    focus: HomeFocus,
    onFocus: (String) -> Unit,
) {
    var active by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().testTag("row-" + row.row.id).onFocusChanged { active = it.hasFocus }) {
        Row(Modifier.fillMaxWidth().height(RowHead).padding(horizontal = gutter), verticalAlignment = Alignment.CenterVertically) {
            Text(
                row.row.label,
                style = MaterialTheme.typography.titleMedium.copy(fontSize = 16.sp),
                color = if (active) Color.White else Dim,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            if (active) {
                // Ce que font les touches ici : inutile de deviner l'appui long
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    KeyHint("OK", if (row.row == HomeLayoutLogic.Row.RESUME) "Reprendre" else "Ouvrir", primary = true)
                    if (row.cards.any { it.onLongClick != null }) KeyHint("OK long", "Options")
                }
            }
        }
        if (row.row == HomeLayoutLogic.Row.NOW) {
            NowTiles(
                model, absolute, actions, onFocus,
                modifier = Modifier.fillMaxWidth().padding(horizontal = gutter, vertical = RowPad).height(cardHeight(CardWidth)),
                focus = focus.takeIf { first },
            )
        } else {
            LazyRow(
                contentPadding = PaddingValues(horizontal = gutter, vertical = RowPad),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(row.cards, key = { _, card -> card.key }) { index, card ->
                    LandscapeCard(
                        imageUrl = card.landscape ?: card.poster, // pas d'image large : l'affiche, recadrée
                        title = card.title,
                        subtitle = card.subtitle,
                        progress = card.progress,
                        tag = card.tag,
                        width = CardWidth,
                        onClick = card.onClick,
                        onFocus = {
                            onFocus(HomeModel.cardKey(row, card))
                            card.onFocus()
                        },
                        onLongClick = card.onLongClick,
                        modifier = Modifier.startFocus(focus, first && index == 0),
                    )
                }
            }
        }
    }
}

/** Hauteur d'une vignette 16:9 de largeur [width]. */
private fun cardHeight(width: Dp): Dp = width * 9f / 16f
