package fr.arrmada.app.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.relocation.BringIntoViewResponder
import androidx.compose.foundation.relocation.bringIntoViewResponder
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import androidx.compose.ui.zIndex
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import fr.arrmada.app.data.Fr
import fr.arrmada.app.data.HomeLayoutLogic
import fr.arrmada.app.ui.components.CaptionCard
import fr.arrmada.app.ui.components.Dim
import fr.arrmada.app.ui.components.FocusPanel
import fr.arrmada.app.ui.components.GlassIconButton
import fr.arrmada.app.ui.components.GlassIcons
import fr.arrmada.app.ui.components.GlassTab
import fr.arrmada.app.ui.components.Ink
import fr.arrmada.app.ui.components.PillShape
import fr.arrmada.app.ui.components.gutter
import fr.arrmada.app.ui.theme.ArrColors
import fr.arrmada.app.ui.theme.LocalThemeFonts
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale

/*
 * Thème « Mosaïque » : un bonjour, puis de grandes tuiles. À gauche le
 * titre à reprendre (OK relance la lecture), à droite « Ce soir » et
 * « Téléchargements », toujours là. Dessous, les rangées, en affiches avec
 * le titre écrit sous chacune.
 *
 * Les tuiles et les rangées défilent ensemble : en descendant, la rangée
 * active se cale en haut ; en remontant, les tuiles reviennent en entier.
 */

/** Marge haute de sécurité de l'écran TV. */
private val Safe = 27.dp

/** Hauteur des tuiles du haut : la première rangée d'affiches reste visible dessous. */
private val TilesHeight = 250.dp

/** Largeur de la colonne « Ce soir » / « Téléchargements ». */
private val SideWidth = 290.dp

/** Bandeau du nom d'une rangée, puis marge au-dessus des affiches (place du zoom au focus). */
private val RowHead = 30.dp
private val RowPad = 8.dp

/** Fond du thème : presque noir, les tuiles apportent la couleur. */
private val MosaicNight = Color(0xFF090B11)

/** Menu court, en pastilles : les sections les plus utilisées, le reste sous « Plus ». */
private val MOSAIC_TABS = listOf("home" to "Accueil", "movies" to "Films", "series" to "Séries", "music" to "Musique", "plus" to "Plus")

/** Au-delà de cette longueur, le bonjour occupe toute la place à gauche du menu : la date n'est pas affichée. */
private const val GREETING_WITH_DATE = 16

/** « vendredi 11 décembre » */
private val DAY = DateTimeFormatter.ofPattern("EEEE d MMMM", Locale.FRENCH)

/** Clé de la grande tuile, pour lui rendre le focus au retour d'une fiche. */
private const val FEATURED = "mosaic/featured"

@Composable
internal fun HomeMosaic(model: HomeModel, state: HomeState, absolute: (String?) -> String?, actions: HomeActions, now: LocalDateTime) {
    var menuHasFocus by remember { mutableStateOf(false) }
    var plus by remember { mutableStateOf(false) } // menu « Plus » ouvert
    val featured = model.featured

    // Rangées du dessous : pas « En ce moment » (ses tuiles sont en haut, toujours), et la
    // rangée d'où vient la grande tuile ne répète pas son titre
    val rows = remember(model) {
        model.rows.mapNotNull { row ->
            when (row.row) {
                HomeLayoutLogic.Row.NOW -> null
                model.featuredRow -> row.cards.filterNot { it.key == featured?.key }.takeIf { it.isNotEmpty() }?.let { HomeRow(row.row, it) }
                else -> row
            }
        }
    }
    // Au retour d'une fiche, le focus revient sur la tuile ou la carte quittée, si elle est toujours là
    val focus = rememberHomeFocus { key ->
        when (key) {
            FEATURED -> featured != null
            HomeModel.TONIGHT, HomeModel.DOWNLOADS -> true // les deux tuiles sont toujours en haut
            else -> rows.any { row -> row.cards.any { HomeModel.cardKey(row, it) == key } }
        }
    }

    Column(Modifier.fillMaxSize().background(MosaicNight)) {
        // ── En-tête : bonjour, date, menu, heure, profil ── (zIndex : le nom d'un pictogramme au focus passe par-dessus les tuiles)
        Row(
            Modifier.fillMaxWidth().zIndex(1f).padding(top = Safe - 4.dp).padding(horizontal = gutter).height(42.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // « Bonsoir Thomas » ; pas de profils dans la maison, ou profil commun : « Bonsoir » tout court
            val name = actions.viewer?.takeUnless { it.isDefault }?.name?.takeIf { it.isNotBlank() }
            val greeting = listOfNotNull(Fr.greeting(now.hour), name).joinToString(" ")
            // Le bonjour prend la place que le menu laisse. Bonjour long (« Bon après-midi Alexandre ») :
            // la date cède sa place plutôt que de couper le prénom
            Row(Modifier.weight(1f).padding(end = 16.dp)) {
                Text(
                    greeting,
                    style = LocalThemeFonts.current.tile.copy(fontSize = 20.sp, lineHeight = 26.sp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false).alignByBaseline(),
                )
                if (greeting.length <= GREETING_WITH_DATE) {
                    Text(
                        now.format(DAY),
                        style = MaterialTheme.typography.bodyMedium,
                        color = Dim,
                        maxLines = 1,
                        modifier = Modifier.padding(start = 10.dp).alignByBaseline(),
                    )
                }
            }
            // Menu : les sections dans une pastille commune, puis l'heure et le profil
            Row(
                Modifier.testTag("menu").onFocusChanged { menuHasFocus = it.hasFocus },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    Modifier.background(Color(0x14FFFFFF), PillShape).padding(3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    MOSAIC_TABS.forEach { (route, label) ->
                        GlassTab(
                            label,
                            selected = route == "home",
                            onClick = {
                                when (route) {
                                    "home" -> Unit // on y est
                                    "plus" -> plus = true
                                    else -> actions.go(route)
                                }
                            },
                            // « Accueil » : la touche Retour y ramène
                            modifier = if (route == "home") Modifier.focusRequester(focus.menu) else Modifier,
                        )
                    }
                    GlassIconButton(GlassIcons.Search, "Rechercher", onClick = { actions.go("search") })
                }
                ClockText(now, Modifier.padding(start = 14.dp))
                actions.viewer?.let { viewer -> ViewerChip(viewer, { actions.go("profiles") }, Modifier.padding(start = 12.dp), compact = true) }
            }
        }

        // ── Tuiles, puis rangées : la rangée qui a le focus se cale en haut ──
        SnapRows(
            rows,
            head = RowHead + RowPad,
            header = {
                Row(
                    Modifier
                        .testTag("mosaic")
                        .fillMaxWidth()
                        .oneBlock()
                        .padding(start = gutter, end = gutter, top = 10.dp, bottom = 6.dp)
                        .height(TilesHeight),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (featured != null) {
                        FeaturedTile(featured, Modifier.weight(1f).fillMaxHeight().startFocus(focus, true, FEATURED))
                    }
                    // Médiathèque vide : pas de grande tuile, les deux autres se partagent la largeur
                    NowTiles(
                        model, absolute, actions,
                        onFocus = {}, // pas de héros dans ce thème : la grande tuile ne change pas avec le focus
                        modifier = if (featured != null) Modifier.width(SideWidth).fillMaxHeight() else Modifier.weight(1f).fillMaxHeight(),
                        focus = focus,
                        first = featured == null,
                        tinted = true,
                        vertical = featured != null,
                    )
                }
            },
        ) { _, row -> MosaicRow(row, focus) }
    }

    if (plus) PlusMenu(actions.go) { plus = false }
    BackToMenu(focus, menuHasFocus)
}

// ── Défilement : les tuiles du haut forment un seul bloc ──

/**
 * Zone traitée d'un bloc par le défilement : mettre le focus sur un de ses
 * éléments ramène la zone *entière* à l'écran. Sans cela, le focus sur la
 * tuile du bas (« Téléchargements ») faisait monter les tuiles comme si
 * c'était une rangée, et coupait la grande tuile.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Modifier.oneBlock(): Modifier {
    val block = remember { Block() }
    return this.onSizeChanged { block.size = it.toSize() }.bringIntoViewResponder(block)
}

@OptIn(ExperimentalFoundationApi::class)
private class Block : BringIntoViewResponder {
    var size = Size.Zero

    /** Ce que la liste doit montrer quand un élément de la zone prend le focus : toute la zone. */
    override fun calculateRectForParent(localRect: Rect): Rect = Rect(Offset.Zero, size)

    /** Rien à déplacer à l'intérieur de la zone : elle ne défile pas elle-même. */
    override suspend fun bringChildIntoView(localRect: () -> Rect?) = Unit
}

// ── Grande tuile ──

/**
 * Le titre à reprendre (ou le dernier ajout) : son image, son titre dans la
 * police à empattements du thème, ce qu'il reste à voir. La tuile entière
 * est le bouton : OK reprend la lecture (ou ouvre la fiche), OK long ouvre
 * le menu du titre. La pastille blanche dit seulement ce que fera OK.
 */
@Composable
private fun FeaturedTile(card: HomeCard, modifier: Modifier = Modifier) {
    val hero = card.hero
    val resume = hero.progress != null
    FocusPanel(
        onClick = card.onClick,
        modifier = modifier.testTag("tile-featured"),
        onFocus = { if (it) card.onFocus() },
        container = ArrColors.CardDeep,
        focusedContainer = ArrColors.CardDeep,
        scale = 1.015f, // grande surface : un zoom léger suffit, et rien ne déborde sur l'en-tête
        onLongClick = card.onLongClick,
    ) {
        if (hero.backdrop != null) AsyncImage(model = hero.backdrop, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        // Voiles : le texte (à gauche et en bas) reste lisible sur n'importe quelle image
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xD90B0F17), 0.55f to Color(0x660B0F17), 1f to Color(0x000B0F17))))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.5f to Color.Transparent, 1f to Color(0xB30B0F17))))

        Column(Modifier.fillMaxSize().padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 22.dp)) {
            if (!hero.kicker.isNullOrBlank()) {
                Box(Modifier.background(Color(0x8C0B0F17), RoundedCornerShape(5.dp)).padding(horizontal = 8.dp, vertical = 3.dp)) {
                    Text(hero.kicker.uppercase(), style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.3.sp), color = Color.White, maxLines = 1)
                }
            }
            // Deux lignes au plus ; un titre long passe dans un corps plus petit avant d'être coupé (…)
            val long = hero.title.length > 22
            Text(
                hero.title,
                style = LocalThemeFonts.current.display.copy(fontSize = if (long) 30.sp else 42.sp, lineHeight = if (long) 34.sp else 44.sp),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp).widthIn(max = 400.dp),
            )
            // « 2021 · Science-fiction · 2 h 35 », et pour un épisode « S04E03 · La traque »
            listOfNotNull(hero.meta.takeIf { it.isNotBlank() }, hero.note).forEach { line ->
                Text(
                    line,
                    style = MaterialTheme.typography.bodyLarge,
                    color = ArrColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 4.dp).widthIn(max = 400.dp),
                )
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.background(Color.White, PillShape).padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(if (resume) "▶  Reprendre" else "Voir la fiche", style = MaterialTheme.typography.labelLarge, color = Ink, maxLines = 1)
                }
                // « Reste 1 h 52 · fini vers 22:40 »
                if (hero.remaining != null) {
                    Text(hero.remaining, style = MaterialTheme.typography.bodyLarge, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        // Progression : sur toute la largeur, au bord bas de la tuile
        if (hero.progress != null) {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(5.dp).background(Color(0x40FFFFFF))) {
                Box(
                    Modifier
                        .fillMaxHeight()
                        .fillMaxWidth(hero.progress.coerceIn(0f, 1f))
                        .background(Brush.horizontalGradient(listOf(ArrColors.Accent, Color(0xFF38D6F5))))
                )
            }
        }
    }
}

// ── Rangées ──

/** Une rangée : son nom, puis ses affiches, titre et sous-titre écrits dessous. */
@Composable
private fun MosaicRow(row: HomeRow, focus: HomeFocus) {
    var active by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().testTag("row-" + row.row.id).onFocusChanged { active = it.hasFocus }) {
        Box(Modifier.height(RowHead).padding(start = gutter), contentAlignment = Alignment.CenterStart) {
            Text(
                row.row.label,
                style = MaterialTheme.typography.titleLarge.copy(fontSize = 17.sp),
                color = if (active) Color.White else ArrColors.TextSecondary,
                maxLines = 1,
            )
        }
        LazyRow(
            contentPadding = PaddingValues(start = gutter, end = gutter, top = RowPad, bottom = RowPad),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            items(row.cards, key = { it.key }) { card ->
                CaptionCard(
                    imageUrl = card.poster ?: card.landscape,
                    title = card.title,
                    subtitle = card.subtitle,
                    width = 112.dp,
                    ratio = 2f / 3f,
                    progress = card.progress,
                    tag = card.tag,
                    onClick = card.onClick,
                    onFocus = card.onFocus,
                    onLongClick = card.onLongClick,
                    modifier = Modifier.startFocus(focus, false, HomeModel.cardKey(row, card)), // retenue : le focus y revient au retour d'une fiche
                )
            }
        }
    }
}
