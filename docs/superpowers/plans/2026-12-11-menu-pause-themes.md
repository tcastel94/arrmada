# Menu pause et cartes de lecture aux couleurs des thèmes — plan d'implémentation

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** sur la TV, dans les thèmes Cinéma, Rail et Mosaïque, le menu pause, ses panneaux, l'écran Réglages audio, les cartes posées sur l'image et « Précédemment dans » prennent la mise en page de leur planche ; Classique et le tactile ne changent pas.

**Architecture:** comme la fiche film. `PauseMenu` garde seul l'état et les règles de télécommande (onglet, panneau, focus, Retour) et construit un `PauseView` ; `when (layoutTheme())` choisit `PauseClassic` (le code actuel, déplacé), `PauseCinema`, `PauseRail` ou `PauseMosaic`, qui ne font que placer des briques communes (`PauseParts.kt`). Panneaux, Réglages audio et cartes lisent `layoutTheme()` pour leur habillage, sans changer leur logique.

**Tech Stack:** Kotlin, Jetpack Compose + Compose for TV (`tv-material` 1.0.0), Media3, Coil, JUnit + Robolectric 4.13 + Roborazzi 1.26.0. Aucune dépendance ajoutée.

**Spec:** `docs/superpowers/specs/2026-12-11-menu-pause-themes-design.md` (maquettes : canevas « ArrMada TV : 3 pistes de refonte », planches A/B/C · Menu pause et A/B/C · Pendant la lecture).

## Global Constraints

- Tout se passe dans `android/` ; serveur, web app et add-on Kodi ne changent pas.
- Classique et tactile (`layoutTheme() == CLASSIC`) : rendu et comportement actuels, code déplacé tel quel.
- Mêmes touches, même ordre de focus dans les quatre thèmes : départ sur Reprendre ; Bas → onglets → rangée ; Retour referme un panneau et rend le focus à son bouton ; Retour depuis Réglages audio → bouton Audio.
- Blanc = focus ; bleu (`ArrColors.Accent` / `ArrColors.Progress`) = ce qui avance (partie lue, chapitre en cours, compte à rebours, onglet ouvert), rien d'autre. Surtitres en `ArrColors.TextSecondary`.
- Pas de flou, pas d'animation permanente par-dessus la vidéo.
- Marges TV : `gutter` (48 dp) à gauche et à droite, 27 dp au moins en bas.
- Zone de contenu sous les onglets : 158 dp de haut dans tous les thèmes (comme aujourd'hui) : Infos, Distribution et panneaux y tiennent déjà, et le menu ne saute pas quand on change d'onglet.
- Textes de l'interface en français ; commentaires de code en français, avec le « pourquoi ».
- Tests : depuis la racine, `/tmp/claude-0/s/162352239684/scratchpad/gradle-retry.sh testDebugUnitTest --tests '<classe>'`, puis `test-summary.sh` ; suite complète sans `--tests`.

## Review Focus

1. **Vidéo hors médiathèque** (`meta == null` : ni surtitre, ni affiche, ni distribution) : chaque thème s'affiche avec `info.title`, le focus part sur Reprendre. (Tâche 3, test paramétré)
2. **Fichier sans chapitres** : le premier onglet est Infos ; la tuile Reprendre de Mosaïque dit « À 42:10 ». (Tâches 2 et 5)
3. **Une seule qualité possible** (pas de bouton Qualité) et **aucune piste de sous-titres** : la rangée de réglages se referme sans trou, Sous-titres dit « Aucun · Aucune piste ». (Tâches 1 et 2)
4. **Flux converti par Jellyfin** (`hlsAudio`) : la valeur Audio est la piste du serveur cochée, pas l'unique piste vue par le lecteur. (Tâche 1)
5. **Titre très long** en Cinéma (Unbounded large) et Mosaïque (Playfair 40 sp) : deux lignes au plus, « … », la barre et les tuiles ne bougent pas. (Tâches 3 et 5, capture avec un titre long)

---

## Fichiers

| Fichier (sous `android/app/src/main/java/fr/arrmada/app/ui/player/`) | Rôle |
|---|---|
| `PlaybackMeta.kt` | + `poster`, `kind`, `genre`, `year`, `network` |
| `PauseParts.kt` (nouveau) | `PauseTab`, `PauseSetting`, `PauseView`, valeurs des réglages, surtitre, fil, barre, onglets, haut d'écran |
| `PauseMenu.kt` | État et règles de télécommande, aiguillage, panneaux (chapitres, pistes, qualité) habillés par thème |
| `PauseClassic.kt` (nouveau) | Gabarit actuel, déplacé |
| `PauseCinema.kt`, `PauseRail.kt`, `PauseMosaic.kt` (nouveaux) | Un gabarit par thème |
| `AudioSettings.kt` | Blocs (en-tête, son conseillé, piste, ampli) + disposition par thème |
| `PlayerOverlays.kt`, `PlayerHud.kt` | Passer l'intro, Épisode suivant, Passer en 1080p ? par thème |
| `RatingCard.kt`, `RecapScreen.kt` | Note Trakt et « Précédemment dans » par thème |
| `RoomSound.kt`, `PlayerSurface.kt` | Plomberie : nom de la pièce, enceintes, affiche, titre de la série |

Tests (sous `android/app/src/test/java/fr/arrmada/app/`) : `ui/player/PausePartsTest.kt` (nouveau, JUnit pur), `PauseRemoteTest.kt` (nouveau, Robolectric, télécommande), `ScreenshotTest.kt` (captures 52 et suivantes).

---

### Task 1 : données et valeurs des réglages

**Files:**
- Modify: `ui/player/PlaybackMeta.kt`
- Create: `ui/player/PauseParts.kt` (partie pure seulement à ce stade)
- Test: `test/.../ui/player/PausePartsTest.kt`

**Interfaces:**
- Produces :
  - `PlaybackMeta(..., poster: String? = null, kind: String? = null /* "Film" | "Série" */, genre: String? = null, year: Int? = null, network: String? = null)` ; `MovieDetail.toMeta()` remplit `poster = images.poster`, `kind = "Film"`, `genre = genres.firstOrNull()`, `year` ; `SeriesDetail.toMeta(...)` : `poster = images.poster`, `kind = "Série"`, `genre`, `year`, `network`.
  - `internal fun audioValue(choices: List<TrackChoice>): Pair<String, String>` (valeur, détail)
  - `internal fun subtitlesValue(choices: List<TrackChoice>): Pair<String, String>`
  - `internal fun qualityValue(choice: QualityChoice): Pair<String, String>`
  - `internal fun pauseKicker(meta: PlaybackMeta?): String?` et `internal fun pauseCrumbs(meta: PlaybackMeta?): String?`
  - `internal fun chapterAt(chapters: List<Chapter>, seconds: Double): Int` (rang dans la liste triée par début ; -1 si vide)

- [ ] **Step 1 : tests qui échouent** (`PausePartsTest`, JUnit pur, `TrackChoice(..., group = null, ...)`) :
  - `audioValue` : piste cochée « Français » / « VFF · Dolby Digital Plus · 5.1 » → `("Français", "VFF · Dolby Digital Plus · 5.1")` ; rien de coché → `("Par défaut", "")`.
  - `subtitlesValue` : rien de coché, 2 pistes → `("Aucun", "2 pistes")` ; 1 → `"1 piste"` ; 0 → `("Aucun", "Aucune piste")` ; cochée → `(label, detail)`.
  - `qualityValue` : courante `ORIGINAL` parmi 3 options → `("Original", <détail de l'option>)` ; courante absente → première option.
  - `pauseKicker` : film → `"Film · Science-fiction · 2021"` ; série → `"Série · Amazon · 2015"` ; parties absentes sautées ; `null` → `null`.
  - `pauseCrumbs` : film → `"Films › Science-fiction"` ; série → `"Séries › Amazon"` ; sans `kind` → `null`.
  - `chapterAt` : chapitres à 0/1150/2300 s, à 2530 s → 2 ; à 0 → 0 ; liste vide → -1 ; liste non triée → rang dans l'ordre trié.
  - `toMeta` d'un film : `poster`, `kind`, `genre`, `year` remplis.
- [ ] **Step 2 :** lancer `--tests 'fr.arrmada.app.ui.player.PausePartsTest'` → échec de compilation (fonctions absentes).
- [ ] **Step 3 :** implémenter (valeur « Aucun » pour des sous-titres coupés ; `qualityValue` lit `options.firstOrNull { it.quality == current } ?: options.first()`).
- [ ] **Step 4 :** même commande → vert.
- [ ] **Step 5 :** commit « Menu pause : valeurs des réglages, surtitre et fil du titre en cours ».

### Task 2 : `PauseView`, aiguillage, gabarit Classique déplacé (sans changement visible)

**Files:**
- Modify: `ui/player/PauseMenu.kt`, `ui/player/PauseParts.kt`
- Create: `ui/player/PauseClassic.kt`
- Test: `test/.../PauseRemoteTest.kt` (paramétré sur les 4 thèmes) ; `RemoteTest.kt` (harnais : `showPause`)

**Interfaces:**
- Produces (`PauseParts.kt`) :
  - `internal enum class PauseTab(val label: String)` (déplacé de `PauseMenu.kt`).
  - `internal enum class SettingKind { AUDIO, SUBTITLES, QUALITY }`
  - `internal data class PauseSetting(val kind: SettingKind, val label: String, val value: String, val detail: String, val open: Boolean, val focus: FocusRequester, val onClick: () -> Unit)`
  - `internal class PauseView(info, meta, position: Long, duration: Long, absolute, now: LocalDateTime, settings: List<PauseSetting>, onResume, resumeFocus: FocusRequester, tabs: List<PauseTab>, tab: PauseTab, panelOpen: Boolean, tabFocus: Map<PauseTab, FocusRequester>, onTab: (PauseTab) -> Unit, onSkip: (Int) -> Unit, onQuit: () -> Unit, content: @Composable () -> Unit)` avec, calculés : `title` (`meta?.title ?: info.title.orEmpty()`), `progress`, `remaining` (s), `endsAt` (« 21:59 »), `remainingLine` (`HomeTilesLogic.remaining`), `marks`, `chapterLine` (« Chapitre 3 · Le puits », sinon « À 42:10 »).
  - `internal fun Modifier.pauseButtons(view: PauseView): Modifier` = `focusRestorer { view.resumeFocus }.focusGroup()`.
- `PauseMenu(...)` : signature actuelle + `now: LocalDateTime? = null` (tests). Garde `showAudio`, `person`, `panel`, `BackHandler`, `LaunchedEffect` de focus ; construit la rangée de contenu (`content`) et le `PauseView` ; `when (layoutTheme())` → `PauseClassic(view)` pour les quatre valeurs à ce stade.

- [ ] **Step 1 : tests de caractérisation** (ils décrivent l'existant et doivent rester verts pendant tout le chantier). Harnais : `showPause(theme, chapters = true, quality = true, meta = dune.toMeta())` avec les pistes de `ScreenshotTest.sampleTracks()` (copiées dans le harnais), compteurs `resumedPause`, `seeks`. `PauseRemoteTest(theme)` :
  - `au départ le focus est sur Reprendre, OK reprend`
  - `Bas mène aux onglets puis aux chapitres, OK saute au chapitre` (`seeks == [chapter.start]`)
  - `Sous-titres ouvre son panneau avec le focus dedans, Retour rend le focus au bouton` (le menu reste affiché)
  - `Audio ouvre les Réglages audio, Retour revient sur le bouton Audio`
  - `Haut depuis les onglets revient sur les réglages`
  - `sans chapitres, le premier onglet est Infos` ; `une seule qualité, pas de bouton Qualité`
- [ ] **Step 2 :** lancer `--tests 'fr.arrmada.app.PauseRemoteTest'` → vert sur l'existant (28 tests) : c'est la référence avant refonte.
- [ ] **Step 3 :** extraire `PauseView` et `PauseClassic` (le bloc `Box(PauseScrim)` actuel, réglages lus dans `view.settings`, icône par `kind`).
- [ ] **Step 4 :** relancer `PauseRemoteTest` et `TrackCardsTest` → vert ; capture 03 identique à l'œil.
- [ ] **Step 5 :** commit « Menu pause : état et télécommande en un seul endroit, gabarit par thème ».

### Task 3 : gabarit Cinéma

**Files:** Create `ui/player/PauseCinema.kt` ; Modify `PauseParts.kt` (briques `PauseTopBar`, `PauseScrubber`, `PauseTabs`), `PauseMenu.kt` (aiguillage, style des chapitres) ; Test `PauseRemoteTest.kt` (`PauseThemeTest`, paramétré sur les thèmes refaits), `ScreenshotTest.kt`.

**Interfaces:**
- `@Composable internal fun PauseTopBar(view: PauseView, status: @Composable () -> Unit)` : statut à gauche ; « [Retour] Quitter la lecture » (`KeyHint`) et l'heure à droite.
- `@Composable internal fun PauseScrubber(view: PauseView, modifier: Modifier)` : piste blanc 25 %, partie lue `ArrColors.Progress`, creux de 2 dp aux chapitres, bouton blanc de 12 dp au point de lecture.
- `@Composable internal fun PauseTabs(view: PauseView, modifier: Modifier)` : mêmes règles de focus que Classique (`focusRestorer { tabFocus[tab] }`, onglet ouvert au focus) ; Cinéma : texte, trait bleu de 3 dp sous l'onglet ouvert ; Rail et Mosaïque : pastilles, l'ouverte en `Color(0x334A9EFF)` (Mosaïque : dans un bandeau `0x14FFFFFF`). Blanc au focus partout.
- `ChaptersPanel` reçoit un style lu dans `layoutTheme()` : Cinéma 168 × 94 dp, texte sur l'image (dégradé sombre en bas), « · en cours » et barre bleue sur le chapitre lu ; Classique inchangé.

- [ ] **Step 1 : test qui échoue** : `PauseThemeTest(theme)` avec `themes() = [CINEMA]` :
  - `chaque réglage affiche sa valeur` : un élément cliquable porte « Audio » et « Français », un autre « Sous-titres » et « Français » (piste PGS cochée), un autre « Qualité » et « Original ».
  - `le surtitre n'est pas bleu` : `blueness("FILM · SCIENCE-FICTION · 2021") < 40`.
  - `vidéo hors médiathèque` : `meta = null`, le titre `info.title` s'affiche, focus sur Reprendre.
- [ ] **Step 2 :** lancer → échec (« Français » absent : Classique n'affiche pas les valeurs).
- [ ] **Step 3 :** `PauseCinema(view)` d'après la planche A : statut « ⏸ EN PAUSE » espacé ; surtitre (`pauseKicker`, capitales, `TextSecondary`) ; logo (64 dp max) sinon titre en capitales (`LocalThemeFonts.display`, 30 sp, 27 sp au-delà de 24 lettres, 2 lignes) ; épisode ; `remainingLine` ; pastilles 40 dp (Reprendre ▶, puis `label` + `value` en `Dim`) ; barre et temps ; onglets ; contenu 158 dp. Aiguillage `UiTheme.CINEMA -> PauseCinema(view)`.
- [ ] **Step 4 :** relancer `PauseThemeTest`, `PauseRemoteTest`, `TrackCardsTest` → vert. Capture `52-menu-pause-cinema` et `53-menu-pause-cinema-titre-long` (titre de 40 lettres, sans logo) ; les regarder.
- [ ] **Step 5 :** commit « Menu pause Cinéma ».

### Task 4 : gabarit Rail

**Files:** Create `ui/player/PauseRail.kt` ; Modify `PauseMenu.kt` (aiguillage, chapitres Rail) ; Test `PauseRemoteTest.kt`, `ScreenshotTest.kt`.

- [ ] **Step 1 :** `PauseThemeTest.themes()` = `[CINEMA, RAIL]`, plus `rail : affiche et fil` (thème RAIL seulement : texte « Films › Science-fiction » présent, image de description `view.title` présente).
- [ ] **Step 2 :** lancer → RAIL échoue.
- [ ] **Step 3 :** `PauseRail(view)` d'après la planche B : pastille « ⏸ En pause » ; affiche 100 × 150 dp (sans affiche : pas de colonne) ; fil (`pauseCrumbs`) ; titre (`display`, 28 sp) ; ligne « année · durée · Reste … » ; tuiles 56 dp de haut (Reprendre blanche au focus ; réglages : pictogramme `GlassIcons` + nom, valeur dessous) ; barre ; onglets en pastilles ; chapitres 140 × 79 dp, titre et heure sous l'image.
- [ ] **Step 4 :** relancer les trois classes → vert ; capture `54-menu-pause-rail`.
- [ ] **Step 5 :** commit « Menu pause Rail ».

### Task 5 : gabarit Mosaïque

**Files:** Create `ui/player/PauseMosaic.kt` ; Modify `PauseMenu.kt` ; Test `PauseRemoteTest.kt`, `ScreenshotTest.kt`.

- [ ] **Step 1 :** `themes()` = `[CINEMA, RAIL, MOSAIC]`, plus `mosaïque : la tuile Reprendre dit le chapitre` (« Chapitre 3 · L’épreuve du Gom Jabbar » à 2530 s ; sans chapitres « À 42:10 »).
- [ ] **Step 2 :** lancer → MOSAIC échoue.
- [ ] **Step 3 :** `PauseMosaic(view)` d'après la planche C : « En pause » ; surtitre ; titre (`display`, 40 sp, 2 lignes) ; temps écoulé (`tile`, 24 sp), `remainingLine` et temps restant à droite ; barre **au-dessus** des tuiles ; tuiles 80 dp de haut, rayon 14 dp, `0x14FFFFFF` (Reprendre `weight 1.4f` avec `chapterLine`, réglages `weight 1f` : nom en petites capitales, `value` en `tile` 20 sp, `detail`) ; onglets en bandeau ; chapitres 144 × 81 dp texte sur l'image.
- [ ] **Step 4 :** relancer → vert ; capture `55-menu-pause-mosaique`, `56-menu-pause-mosaique-titre-long`.
- [ ] **Step 5 :** commit « Menu pause Mosaïque ».

### Task 6 : panneaux Sous-titres et Qualité

**Files:** Modify `ui/player/PauseMenu.kt` (`OptionChip`) ; Test `TrackCardsTest.kt` (existant), `ScreenshotTest.kt`.

- [ ] **Step 1 :** `OptionChip` lit `layoutTheme()` : Classique inchangé ; Cinéma rayon 12 dp, 280 × 64 dp, fond `0x1FFFFFFF` ; Rail rayon 10 dp, fond `ArrColors.CardDeep` + liseré `0x14FFFFFF` ; Mosaïque rayon 14 dp, 280 × 72 dp, fond `0x14FFFFFF`. Blanc au focus, ✓ bleu sur le choix en cours, texte grisé si illisible, partout.
- [ ] **Step 2 :** `TrackCardsTest` (4 thèmes : aucun détail coupé) et `PauseRemoteTest` → vert. Changement purement visuel : vérifié par les captures `57-sous-titres-<thème>` (3 captures).
- [ ] **Step 3 :** commit « Menu pause : cartes de choix au style du thème ».

### Task 7 : Réglages audio par thème

**Files:** Modify `ui/player/AudioSettings.kt`, `RoomSound.kt`, `PlayerSurface.kt`, `PauseMenu.kt` ; Test `PauseRemoteTest.kt`, `ScreenshotTest.kt`.

**Interfaces:**
- `AudioContext(room, hasAmp, advice, auto, place: String? = null, speakers: String? = null)` ; `RoomSound` expose `place` (nom de la pièce) et `speakers` (`layout?.label`) ; `PlayerSurface` les passe.
- `AudioSettings(..., title: String? = null)` ; `PauseMenu` passe `view.title`.
- Blocs internes, écrits une fois : `header`, `advice` (titre, détail, Décodage auto / Appliqué), `track` (`TracksPanel`), `amp` (tous les groupes d'aujourd'hui, même ordre). Le `FocusRequester` de départ reste posé comme aujourd'hui.

- [ ] **Step 1 : tests qui échouent** (`PauseThemeTest`, 3 thèmes, `audioOpen = true`) : `les Réglages audio nomment le titre` (texte « Dune » présent) ; Mosaïque : `la tuile de la pièce montre les enceintes` (« 7.2.2 » présent avec `speakers = "7.2.2"`).
- [ ] **Step 2 :** lancer → échec.
- [ ] **Step 3 :** dispositions : Cinéma (surtitre = titre, « AUDIO » en `display` capitales, pièce, sections à intitulé en petites capitales espacées, sans carte) ; Rail (colonne gauche 300 dp `0xFF0D121C` : « ‹ Menu pause », titre, « Audio », pièce, carte Son conseillé ; à droite piste puis ampli) ; Mosaïque (titre en `display`, tuiles Son conseillé `weight 2f` et pièce `weight 1f`, puis piste et ampli en tuiles). Classique : disposition actuelle.
- [ ] **Step 4 :** relancer `PauseThemeTest`, `PauseRemoteTest` (Retour → bouton Audio) → vert ; captures `58-reglages-audio-<thème>`.
- [ ] **Step 5 :** commit « Réglages audio au style du thème ».

### Task 8 : cartes sur l'image, note Trakt, « Précédemment dans »

**Files:** Modify `ui/player/PlayerOverlays.kt`, `PlayerHud.kt`, `RatingCard.kt`, `RecapScreen.kt`, `PlayerSurface.kt` ; Test `PauseRemoteTest.kt` (`OverlayThemeTest`), `ScreenshotTest.kt`.

**Interfaces:**
- `UpNextCard(next, countdown, absolute, show: String? = null)` ; `PlayerHud(..., showTitle: String? = null)` ; `PlayerSurface` passe `meta?.title`.
- `RatingCard(step, position, count, onRate, onSkip, title: String? = null, poster: String? = null)` ; `PlayerSurface` passe `meta?.title` et `app.api.absolute(meta?.poster)`.
- `SkipButton(label)`, `QualityCard(...)`, `RecapScreen(...)` : signatures inchangées, habillage par `layoutTheme()`.

- [ ] **Step 1 : tests qui échouent** (`OverlayThemeTest`, 3 thèmes) :
  - `épisode suivant nomme la série` : `UpNextCard(..., show = "The Expanse")` → texte « The Expanse » présent.
  - `note Trakt : ← → et OK notent comme avant` (4 thèmes, caractérisation) : 4 × Droite puis OK → `onRate(4)`.
  - `Mosaïque : la note en grand` : après 8 × Droite, texte « 4 » seul et « sur 5 ».
  - `Précédemment dans : surtitre gris` : `blueness("Précédemment dans The Expanse") < 40`.
- [ ] **Step 2 :** lancer → échec.
- [ ] **Step 3 :** habillages d'après les planches A/B/C « Pendant la lecture » (Classique inchangé) ; « Passer en 1080p ? » réutilise le conteneur de la carte Épisode suivant du thème.
- [ ] **Step 4 :** relancer → vert ; captures `59-cartes-lecture-<thème>` (intro, épisode suivant, 1080p, note sur une planche) et `60-precedemment-<thème>`.
- [ ] **Step 5 :** commit « Cartes de lecture et note Trakt au style du thème ».

### Task 9 : livraison

- [ ] Version `arrmada.versionName=2.16.0` (`android/gradle.properties`) ; CHANGELOG (section « Appli TV : menu pause aux couleurs du thème (APK 2.16.0) ») ; mise à jour de la ligne « tests télécommande » du CHANGELOG avec le nouveau total.
- [ ] Suite complète verte ; planche de toutes les nouvelles captures relue ; `./build-apk.sh --debug` ; commit « Appli 2.16.0 : menu pause et cartes de lecture aux couleurs du thème » ; push sur `claude/clever-bell-4h2goj`.
