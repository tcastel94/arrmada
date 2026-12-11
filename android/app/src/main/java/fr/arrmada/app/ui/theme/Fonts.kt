package fr.arrmada.app.ui.theme

import android.graphics.Typeface
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Typography
import fr.arrmada.app.R
import fr.arrmada.app.data.UiTheme

/*
 * Polices des thèmes. Elles sont embarquées dans l'APK (res/font/) : une TV
 * n'a que Roboto, et télécharger une police au lancement ferait dépendre
 * l'affichage du réseau. Chaque fichier est une graisse fixe réduite aux
 * caractères latins (recette : android/tools/build-fonts.sh, licences :
 * android/licenses/). Un caractère absent du fichier (▶, ✓…) est pris par
 * Android dans ses polices système, comme un repli de locale.
 */

/** Roboto Condensed d'Android : la police du thème Classique (celle du skin Kodi). */
private val Condensed = FontFamily(Typeface.create("sans-serif-condensed", Typeface.NORMAL))

private val Geist = FontFamily(
    Font(R.font.geist_regular, FontWeight.Normal),
    Font(R.font.geist_medium, FontWeight.Medium),
    Font(R.font.geist_semibold, FontWeight.SemiBold),
    Font(R.font.geist_bold, FontWeight.Bold),
)

/** Très large et géométrique : réservée aux grands titres (une seule graisse embarquée). */
private val Unbounded = FontFamily(Font(R.font.unbounded_medium, FontWeight.Medium))

private val DmSans = FontFamily(
    Font(R.font.dmsans_regular, FontWeight.Normal),
    Font(R.font.dmsans_medium, FontWeight.Medium),
    Font(R.font.dmsans_bold, FontWeight.Bold),
)

private val Bricolage = FontFamily(
    Font(R.font.bricolage_bold, FontWeight.Bold),
    Font(R.font.bricolage_extrabold, FontWeight.ExtraBold),
)

/** Playfair Display Black Italic (« ArrMada Display » dans le fichier : nom réservé par la licence). */
private val Playfair = FontFamily(Font(R.font.playfair_blackitalic, FontWeight.Black, FontStyle.Italic))

/**
 * Polices d'un thème, pour les gabarits qui dessinent hors des neuf styles
 * de la typographie : [display] pour un grand titre (héros, fiche), [tile]
 * pour un titre de tuile ou un chiffre. Ce sont des styles sans taille :
 * l'appelant fait `display.copy(fontSize = 34.sp)`. Famille, graisse et
 * italique vont ensemble : demander du gras à une police qui n'en a pas
 * ferait « graisser » les lettres par Android, en moins beau.
 */
@Immutable
data class ThemeFonts(val body: FontFamily, val display: TextStyle, val tile: TextStyle)

internal fun fontsOf(theme: UiTheme): ThemeFonts = when (theme) {
    UiTheme.CINEMA -> ThemeFonts(
        body = Geist,
        display = TextStyle(fontFamily = Unbounded, fontWeight = FontWeight.Medium),
        tile = TextStyle(fontFamily = Geist, fontWeight = FontWeight.SemiBold),
    )
    UiTheme.RAIL -> ThemeFonts(
        body = DmSans,
        display = TextStyle(fontFamily = DmSans, fontWeight = FontWeight.Bold),
        tile = TextStyle(fontFamily = DmSans, fontWeight = FontWeight.Bold),
    )
    UiTheme.MOSAIC -> ThemeFonts(
        body = Geist,
        display = TextStyle(fontFamily = Playfair, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic),
        tile = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight.Bold),
    )
    UiTheme.CLASSIC -> ThemeFonts(
        body = Condensed,
        display = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold),
        tile = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold),
    )
}

/** Valeur par défaut : Cinéma (c'est aussi ce que voient les captures d'écran de test). */
val LocalThemeFonts = staticCompositionLocalOf { fontsOf(UiTheme.CINEMA) }

/**
 * Les neuf styles de texte de l'appli, par thème. Tous les écrans s'en
 * servent : c'est par là que la police d'un thème atteint aussi les écrans
 * dont la mise en page ne change pas (grilles, lecteur, Réglages…).
 *
 * Les polices des thèmes sont plus larges que la Roboto Condensed d'origine :
 * à taille égale un texte prend 15 à 40 % de place en plus. Les tailles sont
 * donc un peu réduites, pour que les écrans non refondus ne débordent pas.
 */
internal fun typographyOf(theme: UiTheme): Typography = when (theme) {
    UiTheme.CLASSIC -> Typography(
        displayMedium = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 34.sp),
        headlineMedium = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 26.sp),
        titleLarge = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 20.sp),
        titleMedium = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 16.sp),
        bodyLarge = TextStyle(fontFamily = Condensed, fontSize = 15.sp, lineHeight = 21.sp),
        bodyMedium = TextStyle(fontFamily = Condensed, fontSize = 13.sp, lineHeight = 18.sp),
        labelLarge = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 14.sp),
        labelMedium = TextStyle(fontFamily = Condensed, fontSize = 12.sp),
        labelSmall = TextStyle(fontFamily = Condensed, fontWeight = FontWeight.Bold, fontSize = 11.sp),
    )
    UiTheme.CINEMA -> sans(
        family = Geist,
        display = TextStyle(fontFamily = Unbounded, fontWeight = FontWeight.Medium, fontSize = 26.sp, lineHeight = 30.sp),
        headline = TextStyle(fontFamily = Unbounded, fontWeight = FontWeight.Medium, fontSize = 20.sp, lineHeight = 26.sp),
        strong = FontWeight.SemiBold,
    )
    UiTheme.RAIL -> sans(
        family = DmSans,
        display = TextStyle(fontFamily = DmSans, fontWeight = FontWeight.Bold, fontSize = 31.sp, lineHeight = 35.sp),
        headline = TextStyle(fontFamily = DmSans, fontWeight = FontWeight.Bold, fontSize = 24.sp, lineHeight = 29.sp),
        strong = FontWeight.Bold,
    )
    UiTheme.MOSAIC -> sans(
        family = Geist,
        display = TextStyle(fontFamily = Playfair, fontWeight = FontWeight.Black, fontStyle = FontStyle.Italic, fontSize = 36.sp, lineHeight = 38.sp),
        headline = TextStyle(fontFamily = Bricolage, fontWeight = FontWeight.ExtraBold, fontSize = 25.sp, lineHeight = 30.sp),
        strong = FontWeight.SemiBold,
        titles = Bricolage,
    )
}

/**
 * Typographie d'un thème à police « sans » : les deux grands styles sont
 * fournis, les sept autres ne diffèrent que par la famille et la graisse
 * forte. [titles] : autre famille pour les titres de section (Mosaïque).
 */
private fun sans(family: FontFamily, display: TextStyle, headline: TextStyle, strong: FontWeight, titles: FontFamily = family): Typography {
    val titleWeight = if (titles == family) strong else FontWeight.Bold
    return Typography(
        displayMedium = display,
        headlineMedium = headline,
        titleLarge = TextStyle(fontFamily = titles, fontWeight = titleWeight, fontSize = 19.sp, lineHeight = 24.sp),
        titleMedium = TextStyle(fontFamily = titles, fontWeight = titleWeight, fontSize = 15.sp, lineHeight = 20.sp),
        bodyLarge = TextStyle(fontFamily = family, fontSize = 14.sp, lineHeight = 20.sp),
        bodyMedium = TextStyle(fontFamily = family, fontSize = 12.5.sp, lineHeight = 17.sp),
        labelLarge = TextStyle(fontFamily = family, fontWeight = strong, fontSize = 13.sp, lineHeight = 17.sp),
        labelMedium = TextStyle(fontFamily = family, fontWeight = FontWeight.Medium, fontSize = 11.5.sp, lineHeight = 15.sp),
        labelSmall = TextStyle(fontFamily = family, fontWeight = strong, fontSize = 10.5.sp, lineHeight = 13.sp),
    )
}
