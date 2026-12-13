package fr.arrmada.app.data

/**
 * Thème de l'interface (Réglages › Thème). Un thème est un gabarit
 * d'affichage au-dessus des mêmes données, comme un skin de Kodi : une
 * médiathèque, plusieurs habillages. Il fournit sa police, son menu, sa
 * mise en page de l'accueil et de la fiche film ; les données, la
 * navigation et les règles sont communes (ADR-025).
 *
 * [id] est la valeur stockée dans les préférences (clé « ui_theme ») : ne
 * jamais la renommer, sinon les appareils déjà réglés reviennent à Cinéma.
 */
enum class UiTheme(val id: String, val label: String, val description: String) {
    CINEMA("cinema", "Cinéma", "Image plein écran, grand titre, une rangée à la fois. Le thème d’origine."),
    RAIL("rail", "Rail", "Menu latéral qui se déplie, carte « à la une », titres sous les vignettes."),
    MOSAIC("mosaic", "Mosaïque", "Grandes tuiles Reprendre, Ce soir et Téléchargements, puis les rangées en affiches."),
    CLASSIC("classic", "Classique", "L’interface d’avant la 2.15 : barre du haut complète, police condensée."),
    ;

    companion object {
        /**
         * Lit la valeur stockée. Lecture tolérante, comme pour un .conf :
         * rien de stocké (appli mise à jour) ou valeur inconnue → Cinéma.
         */
        fun parse(saved: String?): UiTheme = entries.firstOrNull { it.id == saved } ?: CINEMA
    }
}
