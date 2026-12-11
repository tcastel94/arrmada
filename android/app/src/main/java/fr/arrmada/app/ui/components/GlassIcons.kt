package fr.arrmada.app.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Pictogrammes au trait (outils de la barre du haut, menu latéral du thème
 * Rail, menu pause). Dessinés ici en quelques lignes plutôt que d'ajouter
 * une bibliothèque d'icônes : 0 dépendance. Tracés en blanc ; la couleur réelle
 * (blanc au repos, sombre au focus) est appliquée à l'affichage.
 *
 * Chaque tracé suit la syntaxe SVG (« M » = aller à, « L » = ligne,
 * « a » = arc…) sur une grille de 24 × 24.
 */
object GlassIcons {
    val Search: ImageVector = stroke(
        "search",
        "M5,11a6,6 0 1,0 12,0a6,6 0 1,0 -12,0",
        "M16,16L20,20",
    )
    val Download: ImageVector = stroke(
        "download",
        "M12,4V15",
        "M7,10L12,15L17,10",
        "M5,20H19",
    )
    val Apps: ImageVector = stroke(
        "apps",
        "M4,4h7v7h-7z",
        "M13,4h7v7h-7z",
        "M4,13h7v7h-7z",
        "M13,13h7v7h-7z",
    )
    val Settings: ImageVector = stroke(
        "settings",
        "M9,12a3,3 0 1,0 6,0a3,3 0 1,0 -6,0",
        "M12,3v3M12,18v3M3,12h3M18,12h3",
        "M5.6,5.6l2.1,2.1M16.3,16.3l2.1,2.1M5.6,18.4l2.1,-2.1M16.3,7.7l2.1,-2.1",
    )

    // ── Sections du menu latéral (thème Rail) ──
    val Home: ImageVector = stroke( // maison
        "home",
        "M4,11L12,4L20,11",
        "M6,10V20H18V10",
    )
    val Film: ImageVector = stroke( // écran avec le triangle « lecture »
        "film",
        "M4,6h16v12h-16z",
        "M10.5,9.5L14.5,12L10.5,14.5Z",
    )
    val Series: ImageVector = stroke( // téléviseur sur son pied
        "series",
        "M4,5h16v11h-16z",
        "M12,16V20",
        "M8,20H16",
    )
    val Music: ImageVector = stroke( // deux croches
        "music",
        "M9,17V6L19,4V15",
        "M5,17a2,2 0 1,0 4,0a2,2 0 1,0 -4,0",
        "M15,15a2,2 0 1,0 4,0a2,2 0 1,0 -4,0",
    )
    val Moon: ImageVector = stroke( // croissant de lune : « Ce soir »
        "moon",
        "M19,14.5A8,8 0 1,1 9.5,5A6.5,6.5 0 0,0 19,14.5Z",
    )
    val Folder: ImageVector = stroke( // dossier : « Vidéos » (fichiers du NAS)
        "folder",
        "M4,6h6l2,3h8v10h-16z",
    )
    val Compass: ImageVector = stroke( // boussole : « Découvrir »
        "compass",
        "M4,12a8,8 0 1,0 16,0a8,8 0 1,0 -16,0",
        "M14.8,9.2L13.2,13.2L9.2,14.8L10.8,10.8Z",
    )

    // ── Barre du menu pause (façon tvOS) ──
    val Play: ImageVector = stroke(
        "play",
        "M8,5L19,12L8,19Z",
    )
    val Back10: ImageVector = stroke( // flèche en arc vers l'arrière (−10 s)
        "back10",
        "M4,12a8,8 0 1,0 2.3,-5.6",
        "M4,4v5h5",
    )
    val Forward30: ImageVector = stroke( // flèche en arc vers l'avant (+30 s)
        "forward30",
        "M20,12a8,8 0 1,1 -2.3,-5.6",
        "M20,4v5h-5",
    )
    val Audio: ImageVector = stroke( // haut-parleur et ondes
        "audio",
        "M4,9h4l5,-4v14l-5,-4h-4z",
        "M16,9a4,4 0 0,1 0,6",
        "M18.5,6.5a7.5,7.5 0 0,1 0,11",
    )
    val Subtitles: ImageVector = stroke( // bulle avec deux lignes de texte
        "subtitles",
        "M4,5h16v11h-9l-4,3v-3h-3z",
        "M7,9h10",
        "M7,12h6",
    )
    val Quality: ImageVector = stroke( // deux curseurs de réglage
        "quality",
        "M4,7h10M18,7h2",
        "M14,7a2,2 0 1,0 4,0a2,2 0 1,0 -4,0",
        "M4,17h4M12,17h8",
        "M8,17a2,2 0 1,0 4,0a2,2 0 1,0 -4,0",
    )
    val Close: ImageVector = stroke(
        "close",
        "M6,6L18,18",
        "M18,6L6,18",
    )

    /** Pictogramme 24 × 24 fait de traits arrondis de 2 d'épaisseur, sans remplissage. */
    private fun stroke(name: String, vararg paths: String): ImageVector {
        val builder = ImageVector.Builder(
            name = name,
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f,
        )
        paths.forEach { data ->
            builder.addPath(
                pathData = addPathNodes(data),
                fill = null,
                stroke = SolidColor(Color.White),
                strokeLineWidth = 2f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round,
            )
        }
        return builder.build()
    }
}
