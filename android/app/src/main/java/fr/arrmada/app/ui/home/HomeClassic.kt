package fr.arrmada.app.ui.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import coil.compose.AsyncImage
import fr.arrmada.app.data.HomeLayoutLogic
import fr.arrmada.app.ui.components.ContentRow
import fr.arrmada.app.ui.components.Dim
import fr.arrmada.app.ui.components.GlassIconButton
import fr.arrmada.app.ui.components.GlassTab
import fr.arrmada.app.ui.components.KenBurnsBackdrop
import fr.arrmada.app.ui.components.LandscapeCard
import fr.arrmada.app.ui.components.LocalScreen
import fr.arrmada.app.ui.components.PosterCard
import fr.arrmada.app.ui.components.gutter
import fr.arrmada.app.ui.theme.ArrColors

/*
 * Thème « Classique » : l'accueil d'origine (barre du haut complète, héros,
 * rangées d'affiches), gardé comme solution de repli. C'est aussi le
 * gabarit du téléphone et de la tablette, quel que soit le thème choisi.
 * Seul ajout : la rangée « En ce moment » et ses deux tuiles.
 */

@Composable
internal fun HomeClassic(model: HomeModel, state: HomeState, absolute: (String?) -> String?, actions: HomeActions) {
    val focus = rememberHomeFocus(model::has) // au retour d'une fiche, le focus revient sur la carte quittée
    var focusKey by remember { mutableStateOf(focus.restore) } // carte ou tuile au focus : elle choisit le héros
    var menuHasFocus by remember { mutableStateOf(false) }
    val shown = model.hero(focusKey)

    // Fond : celui de l'élément au focus ; il n'en a pas (tuile « Rien en cours ») : celui du premier titre
    KenBurnsBackdrop(url = shown?.backdrop ?: model.default?.backdrop) {
        Column(Modifier.fillMaxSize()) {
            // ── Barre du haut : sections en texte à gauche, outils en pictogrammes à droite ──
            // zIndex : le nom d'un outil au focus déborde sous la barre, par-dessus le héros
            if (actions.showMenu) {
                Row(
                    Modifier.fillMaxWidth().zIndex(1f).padding(top = 20.dp).padding(horizontal = gutter).testTag("menu").onFocusChanged { menuHasFocus = it.hasFocus },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    // Onglets : défilent si la place manque (le focus amène l'onglet à l'écran)
                    Row(
                        Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TOP_SECTIONS.forEach { (route, label) ->
                            // OK ouvre la section ; on est sur l'accueil : son onglet est le « choisi ».
                            // Accueil sans aucune rangée : c'est lui qui prend le focus de départ
                            GlassTab(
                                label,
                                selected = route == "home",
                                current = route == "home",
                                onClick = { if (route != "home") actions.go(route) },
                                modifier = if (route == "home") Modifier.focusRequester(focus.menu).startFocus(focus, model.rows.isEmpty()) else Modifier,
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        TOP_TOOLS.forEach { tool ->
                            GlassIconButton(
                                tool.icon,
                                tool.label,
                                onClick = { actions.go(tool.route) },
                                badge = if (tool.route == "queue") state.downloads else null,
                            )
                        }
                        actions.viewer?.let { viewer ->
                            Spacer(Modifier.width(6.dp))
                            ViewerChip(viewer, { actions.go("profiles") })
                        }
                    }
                }
            } else {
                // Tactile : le profil en haut à droite seulement
                Row(Modifier.fillMaxWidth().padding(top = 14.dp, end = gutter), horizontalArrangement = Arrangement.End) {
                    actions.viewer?.let { viewer -> ViewerChip(viewer, { actions.go("profiles") }) }
                }
            }

            // ── Héros : l'élément sélectionné ──
            AnimatedContent(
                targetState = shown,
                transitionSpec = { fadeIn(tween(320)) togetherWith fadeOut(tween(200)) },
                // Même titre (le héros est recalculé chaque minute pour « il reste 42 min ») :
                // le texte se met à jour sur place, sans fondu
                contentKey = { it?.let { hero -> hero.kicker + "/" + hero.title } },
                label = "hero",
                modifier = Modifier.padding(start = gutter, top = 22.dp).height(178.dp),
            ) { current ->
                if (current != null) HeroBlock(current)
            }

            // ── Rangées, dans l'ordre choisi dans Réglages (rangées masquées ou vides absentes) ──
            // Le focus de départ va sur le premier élément de la première rangée
            val phone = LocalScreen.current.isPhone
            LazyColumn(
                contentPadding = PaddingValues(bottom = 40.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                model.rows.forEachIndexed { index, row ->
                    item(key = row.row.id) {
                        val first = index == 0
                        when (row.row) {
                            // Les deux tuiles, sur la largeur de l'écran (téléphone : l'une sous l'autre)
                            HomeLayoutLogic.Row.NOW -> Column {
                                Text(
                                    row.row.label,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = Dim,
                                    modifier = Modifier.padding(start = gutter, bottom = 8.dp),
                                )
                                NowTiles(
                                    model, absolute, actions,
                                    onFocus = { focusKey = it },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = gutter, vertical = 10.dp)
                                        .height(if (phone) NowTileHeight * 2 + 12.dp else NowTileHeight),
                                    focus = focus,
                                    first = first,
                                    vertical = phone,
                                )
                            }
                            // « Reprendre » : vignettes paysage avec la progression
                            HomeLayoutLogic.Row.RESUME -> ContentRow(row.row.label, row.cards, key = { it.key }) { card ->
                                LandscapeCard(
                                    imageUrl = card.landscape ?: card.poster,
                                    title = card.title,
                                    subtitle = card.subtitle,
                                    progress = card.progress,
                                    onClick = card.onClick,
                                    onFocus = {
                                        focusKey = HomeModel.cardKey(row, card)
                                        card.onFocus()
                                    },
                                    onLongClick = card.onLongClick,
                                    modifier = Modifier.startFocus(focus, first && card === row.cards.first(), HomeModel.cardKey(row, card)),
                                )
                            }
                            // Les autres rangées : affiches
                            else -> ContentRow(row.row.label, row.cards, key = { it.key }) { card ->
                                PosterCard(
                                    imageUrl = card.poster,
                                    title = card.title,
                                    onClick = card.onClick,
                                    onFocus = {
                                        focusKey = HomeModel.cardKey(row, card)
                                        card.onFocus()
                                    },
                                    onLongClick = card.onLongClick,
                                    tag = card.tag,
                                    progress = card.progress?.takeIf { row.row == HomeLayoutLogic.Row.SAGAS },
                                    modifier = Modifier.startFocus(focus, first && card === row.cards.first(), HomeModel.cardKey(row, card)),
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    BackToMenu(focus, menuHasFocus)
}

/** Héros d'origine : logo ou titre, faits, ligne d'état, résumé (thème Classique et écran Découvrir). */
@Composable
fun HeroBlock(hero: Hero) {
    Column(Modifier.widthIn(max = 520.dp)) {
        if (hero.logo != null) {
            AsyncImage(
                model = hero.logo,
                contentDescription = hero.title,
                contentScale = ContentScale.Fit,
                alignment = Alignment.CenterStart,
                modifier = Modifier.heightIn(max = 64.dp).widthIn(max = 280.dp),
            )
        } else {
            Text(hero.title, style = MaterialTheme.typography.displayMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (hero.meta.isNotBlank()) {
            Text(hero.meta, style = MaterialTheme.typography.labelLarge, color = ArrColors.TextSecondary, modifier = Modifier.padding(top = 8.dp))
        }
        // Ligne d'état ; un téléchargement n'en a pas : son heure d'arrivée (« prêt vers 21:02 ») en tient lieu
        val status = hero.note ?: hero.remaining
        if (status != null) {
            Text(status, style = MaterialTheme.typography.labelLarge, color = ArrColors.AccentText, modifier = Modifier.padding(top = 4.dp))
        }
        if (!hero.overview.isNullOrBlank()) {
            Text(
                hero.overview,
                style = MaterialTheme.typography.bodyMedium,
                color = ArrColors.TextSecondary,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
    }
}
