package fr.arrmada.app.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.tv.material3.ClickableSurfaceDefaults
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Surface
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import fr.arrmada.app.R
import fr.arrmada.app.data.FamilyProfile
import fr.arrmada.app.data.HomeLayoutLogic
import fr.arrmada.app.ui.components.CaptionCard
import fr.arrmada.app.ui.components.Dim
import fr.arrmada.app.ui.components.GlassIcons
import fr.arrmada.app.ui.components.Ink
import fr.arrmada.app.ui.components.Motion
import fr.arrmada.app.ui.components.PillShape
import fr.arrmada.app.ui.components.Pressed
import fr.arrmada.app.ui.components.gutter
import fr.arrmada.app.ui.profiles.ProfileAvatar
import fr.arrmada.app.ui.theme.ArrColors
import fr.arrmada.app.ui.theme.LocalThemeFonts
import java.time.LocalDateTime

/*
 * Thème « Rail » : le menu est une colonne de pictogrammes à gauche, qui se
 * déplie par-dessus le contenu quand il a le focus (Gauche depuis une
 * rangée l'ouvre, Droite ramène à la carte qu'on a quittée). À droite, une
 * carte « à la une » montre le titre au focus, puis les rangées, titre et
 * sous-titre écrits sous chaque vignette.
 *
 * Mêmes marges de sécurité que les autres thèmes TV : 27 dp en haut et en
 * bas, 48 dp à droite ; à gauche, le menu occupe la marge.
 */

/** Marge haute et basse de sécurité de l'écran TV. */
private val Safe = 27.dp

/** Largeur du menu replié (pictogrammes) et déplié (pictogrammes + noms). */
private val RailWidth = 64.dp
private val RailOpen = 276.dp // « Téléchargements » + « 12 en cours » tiennent sur la ligne

/** Écart entre le menu replié et le contenu. */
private val ContentStart = 24.dp

/** Hauteur de la carte « à la une ». */
private val FeaturedHeight = 226.dp

/** Largeur maximale du titre et du résumé dans la carte « à la une » (l'image reste visible à droite). */
private val TextWidth = 480.dp

/** Bandeau du nom d'une rangée, puis marge au-dessus des cartes (place du zoom au focus). */
private val RowHead = 30.dp
private val RowPad = 8.dp

/** Fond du thème : uni et sombre (pas d'image plein écran, elle est dans la carte « à la une »). */
private val RailNight = Color(0xFF0B0F17)
private val RailPanel = Color(0xFF0E131D)

/** Une entrée du menu : écran (nom utilisé par `go`), nom, pictogramme. */
private class RailItem(val route: String, val label: String, val icon: ImageVector)

/** En haut : la recherche puis les sections, dans l'ordre des autres thèmes. */
private val RAIL_SECTIONS = listOf(
    RailItem("search", "Rechercher", GlassIcons.Search),
    RailItem("home", "Accueil", GlassIcons.Home),
    RailItem("movies", "Films", GlassIcons.Film),
    RailItem("series", "Séries", GlassIcons.Series),
    RailItem("music", "Musique", GlassIcons.Music),
    RailItem("tonight", "Ce soir", GlassIcons.Moon),
    RailItem("videos", "Vidéos", GlassIcons.Folder),
    RailItem("discover", "Découvrir", GlassIcons.Compass),
)

/** En bas : les outils. */
private val RAIL_TOOLS = listOf(
    RailItem("queue", "Téléchargements", GlassIcons.Download),
    RailItem("apps", "Applis", GlassIcons.Apps),
    RailItem("settings", "Réglages", GlassIcons.Settings),
)

@Composable
internal fun HomeRail(model: HomeModel, state: HomeState, absolute: (String?) -> String?, actions: HomeActions, now: LocalDateTime) {
    val focus = rememberHomeFocus(model::has) // au retour d'une fiche, le focus revient sur la carte quittée
    var focusKey by remember { mutableStateOf(focus.restore) } // carte ou tuile au focus : elle choisit la carte « à la une »
    var menuHasFocus by remember { mutableStateOf(false) }
    val shown = model.hero(focusKey)

    Box(Modifier.fillMaxSize().background(RailNight)) {
        // ── Contenu, à droite du menu replié ──
        Column(Modifier.fillMaxSize().padding(start = RailWidth)) {
            Featured(
                shown,
                // Fond par défaut : celui du premier titre, quand l'élément au focus n'a pas d'image
                backdrop = shown?.backdrop ?: model.default?.backdrop,
                now = now,
                modifier = Modifier.padding(start = ContentStart, end = gutter, top = Safe).fillMaxWidth().height(FeaturedHeight),
            )
            SnapRows(model.rows, head = RowHead + RowPad, modifier = Modifier.padding(top = 10.dp)) { index, row ->
                RailRow(model, row, first = index == 0, absolute, actions, focus) { focusKey = it }
            }
        }

        // ── Menu, par-dessus le contenu ── (voile : le contenu s'efface quand le menu est déplié)
        if (menuHasFocus) Box(Modifier.fillMaxSize().background(Color(0x80000000)))
        RailMenu(
            expanded = menuHasFocus,
            downloads = state.downloads,
            actions = actions,
            focus = focus,
            empty = model.rows.isEmpty(),
            onFocus = { menuHasFocus = it },
        )
    }

    BackToMenu(focus, menuHasFocus)
}

// ── Menu latéral ──

@OptIn(ExperimentalComposeUiApi::class)
@Composable
private fun RailMenu(
    expanded: Boolean,
    downloads: Int,
    actions: HomeActions,
    focus: HomeFocus,
    empty: Boolean, // accueil sans aucune rangée : « Accueil » prend le focus de départ
    onFocus: (Boolean) -> Unit,
) {
    // Animation courte à l'ouverture ; coupée dans les tests (écran « au repos » tout de suite)
    val width by animateDpAsState(if (expanded) RailOpen else RailWidth, if (Motion.enabled) tween(160) else snap(), label = "rail")
    Column(
        Modifier
            .fillMaxHeight()
            .width(width)
            .background(RailPanel)
            .border(1.dp, Color(0x0FFFFFFF))
            .testTag("menu")
            .onFocusChanged { onFocus(it.hasFocus) }
            .focusProperties {
                // D'où qu'on entre dans le menu, on arrive sur « Accueil » (pas sur
                // l'entrée qui se trouve à la hauteur de la rangée quittée)
                enter = { focus.menu }
                // Droite : retour à la rangée quittée (qui retient sa carte), et non à
                // l'élément le plus proche de l'entrée du menu où l'on se trouve
                exit = { direction -> focus.lastRow?.takeIf { direction == FocusDirection.Right } ?: FocusRequester.Default }
            }
            .focusGroup()
            .padding(top = Safe, bottom = Safe),
    ) {
        Row(Modifier.height(32.dp).padding(start = 18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Image(painterResource(R.drawable.ic_logo), contentDescription = "ArrMada", modifier = Modifier.size(28.dp))
            if (expanded) Text("ArrMada", style = MaterialTheme.typography.titleLarge, maxLines = 1)
        }
        Spacer(Modifier.height(6.dp))
        RAIL_SECTIONS.forEach { item ->
            val home = item.route == "home"
            RailEntry(
                item,
                expanded,
                onClick = { if (!home) actions.go(item.route) }, // « Accueil » : on y est
                current = home,
                modifier = if (home) Modifier.focusRequester(focus.menu).startFocus(focus, empty) else Modifier,
            )
        }
        Spacer(Modifier.weight(1f))
        if (expanded) Box(Modifier.padding(horizontal = 22.dp, vertical = 5.dp).fillMaxWidth().height(1.dp).background(Color(0x1FFFFFFF)))
        RAIL_TOOLS.forEach { item ->
            RailEntry(item, expanded, onClick = { actions.go(item.route) }, badge = downloads.takeIf { item.route == "queue" })
        }
        actions.viewer?.let { viewer -> RailProfile(viewer, expanded) { actions.go("profiles") } }
    }
}

/**
 * Une entrée du menu : pictogramme seul (replié) ou pictogramme + nom
 * (déplié). Pastille blanche au focus, trait bleu à gauche pour la section
 * où l'on est. [badge] : téléchargements en cours, en bleu (« en cours »).
 */
@Composable
private fun RailEntry(
    item: RailItem,
    expanded: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    current: Boolean = false,
    badge: Int? = null,
) {
    val count = badge?.takeIf { it > 0 }
    Box(Modifier.fillMaxWidth().height(36.dp)) {
        if (current) {
            Box(Modifier.align(Alignment.CenterStart).size(width = 3.dp, height = 20.dp).background(ArrColors.Accent, RoundedCornerShape(topEnd = 2.dp, bottomEnd = 2.dp)))
        }
        Surface(
            onClick = onClick,
            modifier = modifier
                .align(Alignment.CenterStart)
                .padding(horizontal = 12.dp)
                .height(34.dp)
                .then(if (expanded) Modifier.fillMaxWidth() else Modifier.width(40.dp))
                // Lu par les lecteurs d'écran, replié comme déplié (le nom n'est écrit que déplié)
                .semantics { contentDescription = if (count != null) "${item.label}, $count en cours" else item.label },
            shape = ClickableSurfaceDefaults.shape(PillShape),
            scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
            colors = ClickableSurfaceDefaults.colors(
                containerColor = if (current) Color(0x1FFFFFFF) else Color.Transparent,
                contentColor = if (current) Color.White else Dim,
                focusedContainerColor = Color.White,
                focusedContentColor = Ink,
                pressedContainerColor = Pressed,
                pressedContentColor = Ink,
            ),
        ) {
            Row(
                Modifier.fillMaxSize().padding(start = 10.dp, end = if (expanded && count != null) 6.dp else 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box {
                    Image(imageVector = item.icon, contentDescription = null, colorFilter = ColorFilter.tint(LocalContentColor.current), modifier = Modifier.size(20.dp))
                    // Replié : le nombre en petit sur le pictogramme
                    if (count != null && !expanded) {
                        Box(
                            Modifier.align(Alignment.TopEnd).offset(x = 7.dp, y = (-6).dp).size(14.dp).background(ArrColors.Accent, CircleShape),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(if (count > 9) "9+" else count.toString(), fontSize = 9.sp, lineHeight = 10.sp, fontWeight = FontWeight.Bold, color = ArrColors.Night, maxLines = 1)
                        }
                    }
                }
                if (expanded) {
                    Text(
                        item.label,
                        style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp, fontWeight = if (current) FontWeight.Bold else FontWeight.Medium),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    // Déplié : « 2 en cours » en clair
                    if (count != null) {
                        Box(Modifier.background(ArrColors.Accent, PillShape).padding(horizontal = 7.dp, vertical = 2.dp)) {
                            Text("$count en cours", style = MaterialTheme.typography.labelSmall, color = ArrColors.Night, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/** Le profil qui regarde, en bas du menu : OK ramène à « Qui regarde ? ». */
@Composable
private fun RailProfile(viewer: FamilyProfile, expanded: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier
            .padding(start = 12.dp, end = 12.dp, top = 4.dp)
            .height(38.dp)
            .then(if (expanded) Modifier.fillMaxWidth() else Modifier.width(40.dp))
            .semantics { contentDescription = "Profil ${viewer.name}, changer de profil" },
        shape = ClickableSurfaceDefaults.shape(PillShape),
        scale = ClickableSurfaceDefaults.scale(focusedScale = 1.03f),
        colors = ClickableSurfaceDefaults.colors(
            containerColor = if (expanded) Color(0x14FFFFFF) else Color.Transparent,
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = Ink,
        ),
    ) {
        Row(Modifier.fillMaxSize().padding(start = 5.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ProfileAvatar(viewer, 30.dp)
            if (expanded) {
                Text(viewer.name, style = MaterialTheme.typography.titleMedium.copy(fontSize = 14.sp), maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text("Changer de profil", style = MaterialTheme.typography.labelMedium, color = LocalContentColor.current.copy(alpha = 0.6f), maxLines = 1)
            }
        }
    }
}

// ── Carte « à la une » ──

/**
 * La grande carte du haut : elle suit le titre au focus dans les rangées
 * (image, nom de sa rangée, titre, faits, résumé). Pas de boutons : OK se
 * fait sur la vignette, la carte ne prend jamais le focus.
 */
@Composable
private fun Featured(hero: Hero?, backdrop: String?, now: LocalDateTime, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(18.dp)
    Box(modifier.clip(shape).background(ArrColors.CardDeep).border(1.dp, Color(0x14FFFFFF), shape)) {
        // contentKey : le fondu ne joue que quand on change de titre, pas quand l'heure avance
        AnimatedContent(
            targetState = hero to backdrop,
            transitionSpec = { fadeIn(tween(320)) togetherWith fadeOut(tween(200)) },
            contentKey = { (current, _) -> current?.let { it.kicker + "/" + it.title } },
            label = "featured",
        ) { (current, image) ->
            Box(Modifier.fillMaxSize()) {
                if (image != null) AsyncImage(model = image, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                // Voile gauche : le texte reste lisible sur n'importe quelle image
                Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xF50B0F17), 0.5f to Color(0xB30B0F17), 1f to Color(0x1A0B0F17))))
                if (current != null) FeaturedText(current, Modifier.align(Alignment.CenterStart).padding(start = 30.dp).widthIn(max = 640.dp))
            }
        }
        ClockText(now, Modifier.align(Alignment.TopEnd).padding(top = 14.dp, end = 20.dp).zIndex(1f))
    }
}

@Composable
private fun FeaturedText(hero: Hero, modifier: Modifier = Modifier) {
    Column(modifier) {
        if (!hero.kicker.isNullOrBlank()) {
            // Pastille grise et texte neutre : le bleu est réservé à ce qui est en cours (progression, élément actif)
            Box(Modifier.background(Color(0x1FFFFFFF), RoundedCornerShape(5.dp)).padding(horizontal = 8.dp, vertical = 2.dp)) {
                Text(
                    hero.kicker.uppercase(),
                    style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 1.2.sp),
                    color = ArrColors.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (hero.logo != null) {
            AsyncImage(
                model = hero.logo,
                contentDescription = hero.title,
                contentScale = ContentScale.Fit,
                alignment = Alignment.CenterStart,
                modifier = Modifier.padding(top = 8.dp).heightIn(max = 60.dp).widthIn(max = 280.dp),
            )
        } else {
            // Deux lignes au plus ; un titre long passe dans un corps plus petit avant d'être coupé (…)
            val long = hero.title.length > 20
            Text(
                hero.title.uppercase(),
                style = LocalThemeFonts.current.display.copy(
                    fontSize = if (long) 22.sp else 31.sp,
                    lineHeight = if (long) 27.sp else 36.sp,
                    letterSpacing = if (long) 1.4.sp else 2.6.sp,
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 6.dp).widthIn(max = TextWidth),
            )
        }
        if (hero.meta.isNotBlank() || hero.badges.isNotEmpty()) {
            Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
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
        // Ligne d'état : « S04E03 · La traque », « Reste 1 h 52 · fini vers 22:40 », « prêt vers 21:02 »
        val status = listOfNotNull(hero.note, hero.remaining).joinToString(" · ")
        if (status.isNotBlank()) {
            Text(status, style = MaterialTheme.typography.labelLarge, color = ArrColors.AccentText, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
        }
        if (!hero.overview.isNullOrBlank()) {
            Text(
                hero.overview,
                style = MaterialTheme.typography.bodyLarge,
                color = ArrColors.TextSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp).widthIn(max = TextWidth),
            )
        }
    }
}

// ── Rangées ──

/** Une rangée : son nom, puis ses cartes (titre et sous-titre dessous) ou les deux tuiles. */
@Composable
private fun RailRow(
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
        Box(Modifier.height(RowHead).padding(start = ContentStart), contentAlignment = Alignment.CenterStart) {
            Text(row.row.label, style = MaterialTheme.typography.titleLarge.copy(fontSize = 17.sp), color = if (active) Color.White else ArrColors.TextSecondary, maxLines = 1)
        }
        if (row.row == HomeLayoutLogic.Row.NOW) {
            // Les deux tuiles forment une rangée comme les autres (groupe de focus)
            Box(Modifier.rememberedRow(focus).focusGroup()) {
                NowTiles(
                    model, absolute, actions, onFocus,
                    modifier = Modifier.fillMaxWidth().padding(start = ContentStart, end = gutter, top = RowPad, bottom = RowPad).height(NowTileHeight),
                    focus = focus,
                    first = first,
                )
            }
        } else {
            // « Reprendre » : vignettes paysage avec la progression ; les autres rangées : affiches
            val wide = row.row == HomeLayoutLogic.Row.RESUME
            LazyRow(
                modifier = Modifier.rememberedRow(focus), // la rangée retient sa carte, l'accueil retient la rangée
                contentPadding = PaddingValues(start = ContentStart, end = gutter, top = RowPad, bottom = RowPad),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(row.cards, key = { _, card -> card.key }) { index, card ->
                    CaptionCard(
                        imageUrl = if (wide) card.landscape ?: card.poster else card.poster ?: card.landscape,
                        title = card.title,
                        subtitle = card.subtitle,
                        width = if (wide) 200.dp else 112.dp,
                        ratio = if (wide) 16f / 9f else 2f / 3f,
                        progress = card.progress,
                        tag = card.tag,
                        onClick = card.onClick,
                        onFocus = {
                            onFocus(HomeModel.cardKey(row, card))
                            card.onFocus()
                        },
                        onLongClick = card.onLongClick,
                        modifier = Modifier.startFocus(focus, first && index == 0, HomeModel.cardKey(row, card)),
                    )
                }
            }
        }
    }
}
