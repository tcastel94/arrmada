package fr.arrmada.app.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.tv.material3.LocalContentColor
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.darkColorScheme
import fr.arrmada.app.data.UiTheme
import fr.arrmada.app.ui.components.LocalScreen

/*
 * Charte de l'add-on Kodi (skin « 1080i », inventaire du 19/10/2026),
 * reprise à l'identique pour les couleurs, communes à tous les thèmes.
 *
 * Repère : l'add-on est dessiné en 1920×1080 pixels ; une TV 1080p fait
 * 960×540 « dp » (unité Android). Une cote du skin divisée par 2 donne la
 * cote en dp (affiche 204×306 px → 102×153 dp).
 */
object ArrColors {
    val Night = Color(0xFF0A0E16) // fond
    val Card = Color(0xFF1A2233) // cartes
    val CardDeep = Color(0xFF121826) // bulles, panneaux
    val Accent = Color(0xFF4A9EFF)
    val AccentText = Color(0xFF8CC4FF)
    val Cyan = Color(0xFF22E0EE)
    val Seen = Color(0xFF34D399) // « vu », ok
    val Error = Color(0xFFF87171)
    val Warning = Color(0xFFFBBF24)
    val Text = Color(0xFFF5F7FA)
    val TextSecondary = Color(0xFFC9D3E0)
    val Track = Color(0x1FFFFFFF) // piste des barres de progression (blanc 12 %)

    /** Dégradé des barres de progression : bleu → cyan. */
    val Progress = Brush.horizontalGradient(listOf(Accent, Cyan))
}

/**
 * Thème choisi dans Réglages › Thème, lu une fois en haut de l'appli et
 * transmis à tous les écrans (comme une variable d'environnement exportée à
 * tout un arbre de processus). Défaut : Cinéma.
 */
val LocalUiTheme = staticCompositionLocalOf { UiTheme.CINEMA }

/**
 * Gabarit à dessiner pour l'accueil et la fiche film. Téléphone et
 * tablette gardent la mise en page Classique quel que soit le thème (seule
 * la police suit) : les gabarits Cinéma, Rail et Mosaïque sont pensés pour
 * la télécommande et un écran de 960 × 540 dp.
 */
@Composable
@ReadOnlyComposable
fun layoutTheme(): UiTheme = if (LocalScreen.current.isTouch) UiTheme.CLASSIC else LocalUiTheme.current

/**
 * Habillage de toute l'appli : couleurs (communes) et police du [theme].
 * Changer [theme] redessine aussitôt tous les écrans.
 */
@Composable
fun ArrMadaTheme(theme: UiTheme = UiTheme.CINEMA, content: @Composable () -> Unit) {
    val typography = remember(theme) { typographyOf(theme) }
    val fonts = remember(theme) { fontsOf(theme) }
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = ArrColors.Accent,
            onPrimary = ArrColors.Night,
            secondary = ArrColors.Cyan,
            background = ArrColors.Night,
            onBackground = ArrColors.Text,
            surface = ArrColors.Card,
            onSurface = ArrColors.Text,
            onSurfaceVariant = ArrColors.TextSecondary,
            error = ArrColors.Error,
        ),
        typography = typography,
    ) {
        CompositionLocalProvider(
            // Couleur de texte par défaut (sinon : noir hors des « Surface » de la bibliothèque TV)
            LocalContentColor provides ArrColors.Text,
            LocalUiTheme provides theme,
            LocalThemeFonts provides fonts,
            content = content,
        )
    }
}
