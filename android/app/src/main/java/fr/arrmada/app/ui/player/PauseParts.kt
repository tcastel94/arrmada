package fr.arrmada.app.ui.player

import fr.arrmada.app.data.Chapter

/*
 * Briques du menu pause communes aux thèmes (comme MovieParts.kt pour la
 * fiche film) : ce qu'on écrit à côté de chaque réglage, le surtitre et le
 * fil du titre en cours, le chapitre en cours. Chaque thème (PauseCinema,
 * PauseRail, PauseMosaic, PauseClassic) ne fait que placer ces briques.
 */

// ── Valeur affichée à côté de chaque réglage ──
// Paire (valeur, détail) : « Français » / « VFF · Dolby Digital Plus · 5.1 ».
// La valeur se lit de loin ; le détail est en plus petit, quand le thème a la place.

/** Audio : la piste cochée ; rien de coché (lecture qui démarre) : la piste par défaut du fichier. */
internal fun audioValue(choices: List<TrackChoice>): Pair<String, String> {
    val selected = choices.firstOrNull { it.selected } ?: return "Par défaut" to ""
    return selected.label to selected.detail
}

/** Sous-titres : la piste affichée, sinon « Aucun » et ce qui est disponible (« 2 pistes »). */
internal fun subtitlesValue(choices: List<TrackChoice>): Pair<String, String> {
    choices.firstOrNull { it.selected }?.let { return it.label to it.detail }
    val available = when (choices.size) {
        0 -> "Aucune piste"
        1 -> "1 piste"
        else -> "${choices.size} pistes"
    }
    return "Aucun" to available
}

/** Qualité : celle qui est lue (« Original »), et son détail (définition, débit). */
internal fun qualityValue(choice: QualityChoice): Pair<String, String> {
    val option = choice.options.firstOrNull { it.quality == choice.current } ?: choice.options.first()
    return option.title to option.detail
}

// ── Titre en cours ──

/** Surtitre « Film · Science-fiction · 2021 » / « Série · Amazon · 2015 » ; null hors médiathèque. */
internal fun pauseKicker(meta: PlaybackMeta?): String? {
    val kind = meta?.kind ?: return null
    // Une série se situe par sa chaîne, un film par son genre
    val second = if (kind == "Série") meta.network ?: meta.genre else meta.genre
    return listOfNotNull(kind, second, meta.year?.toString()).joinToString(" · ")
}

/** Fil du thème Rail : « Films › Science-fiction », « Séries › Amazon » ; null hors médiathèque. */
internal fun pauseCrumbs(meta: PlaybackMeta?): String? {
    val kind = meta?.kind ?: return null
    val section = if (kind == "Série") "Séries" else "Films"
    val second = if (kind == "Série") meta.network ?: meta.genre else meta.genre
    return listOfNotNull(section, second).joinToString(" › ")
}

/**
 * Chapitre en cours à [seconds] : son rang dans la liste triée par début
 * (l'ordre des vignettes) ; avant le premier chapitre, le premier ; -1 s'il
 * n'y a pas de chapitres.
 */
internal fun chapterAt(chapters: List<Chapter>, seconds: Double): Int {
    if (chapters.isEmpty()) return -1
    return chapters.sortedBy { it.start }.indexOfLast { it.start <= seconds }.coerceAtLeast(0)
}
