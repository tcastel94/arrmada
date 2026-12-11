# Refonte de l'interface TV : thème « Cinéma », thèmes au choix — plan d'implémentation

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** sur la TV, l'accueil et la fiche film prennent le rendu « Cinéma » ; « Rail », « Mosaïque » et « Classique » se choisissent dans *Réglages › Thème* ; le Tableau de bord disparaît de l'appli.

**Architecture:** un thème est un gabarit d'affichage au-dessus des mêmes données. `HomeState`, `HomeViewModel`, `HomeActions` et la navigation restent uniques ; une fonction (`homeRows`) transforme l'état en rangées de cartes génériques, et chaque thème les dessine à sa façon. `HomeContent` et `MovieContent` gardent leur signature et aiguillent vers le gabarit du thème (lu dans un `CompositionLocal` posé par `ArrMadaTheme`). Téléphone et tablette : toujours le gabarit Classique.

**Tech Stack:** Kotlin, Jetpack Compose + Compose for TV (`tv-material` 1.0.0), Coil, JUnit + Robolectric 4.13 + Roborazzi 1.26.0. Aucune dépendance ajoutée.

**Spec:** `docs/superpowers/specs/2026-12-11-refonte-ui-tv-themes-design.md`

## Global Constraints

- Tout se passe dans `android/` ; serveur, web app et add-on Kodi ne changent pas.
- Thème absent ou inconnu dans les préférences (clé `ui_theme`) : `cinema`.
- Blanc = focus, bleu `#4A9EFF` = « en cours », rien d'autre. Fond nuit `#0A0E16`.
- Marges TV : 48 dp à gauche et à droite, 27 dp en haut et en bas pour tout texte important.
- Pas de flou, pas d'animation permanente en plus du zoom lent du fond (`Motion.enabled`).
- Aucun appel serveur en plus au chargement de l'accueil ; la file est relue toutes les 30 s tant que l'accueil est affiché.
- Sur l'accueil TV, Retour ramène le focus sur le menu ; le focus de départ est posé une fois la première vignette affichée.
- Polices embarquées en fichiers statiques latins (SIL OFL 1.1, texte de licence dans le dépôt), moins de 1 Mo au total.
- Textes de l'interface en français ; commentaires de code en français, avec le « pourquoi ».
- Commandes Gradle : depuis `android/`, `./gradlew testDebugUnitTest` puis `./gradlew assembleDebug` (ou `./build-apk.sh --debug`).

## Review Focus

1. **Accueil vide ou presque** (rien à reprendre, médiathèque vide, toutes les rangées masquées) : chaque thème s'affiche, le focus de départ va sur le premier élément qui existe (tuile, sinon menu), le menu reste atteignable. (Tâche 8)
2. **Titre très long** dans le héros Cinéma (Unbounded est large) : deux lignes au plus, coupé proprement, les rangées ne bougent pas. (Tâche 4)
3. **Thème changé pendant que l'accueil est affiché** : pas de plantage, le nouveau gabarit prend le focus. (Tâche 8)
4. **File de téléchargements imparfaite** (durée restante absente ou illisible, progression > 100 %, file vide) : la tuile s'affiche sans « prêt vers » plutôt que de planter. (Tâche 2)
5. **Réglage de rangées d'une ancienne version** (sans « En ce moment », « Reprendre » masquée ou absente) : la rangée est insérée à la bonne place, une seule fois. (Tâche 2)

---

## Fichiers

| Fichier (sous `android/app/src/main/java/fr/arrmada/app/`) | Rôle |
|---|---|
| `data/UiTheme.kt` (nouveau) | Les quatre thèmes, lecture de la valeur stockée |
| `data/HomeTilesLogic.kt` (nouveau) | Résumés des tuiles *Ce soir* et *Téléchargements*, « Reste… · fini vers… » |
| `data/HomeLayoutLogic.kt` | Rangée `NOW`, règle d'insertion |
| `data/Prefs.kt` | `uiTheme` (flux observable) |
| `ui/theme/Theme.kt`, `ui/theme/Fonts.kt` (nouveau) | `ArrMadaTheme(theme)`, `LocalUiTheme`, polices par thème |
| `ui/home/HomeScreen.kt` | État, modèle de vue, actions, aiguillage `HomeContent` |
| `ui/home/HomeRows.kt` (nouveau) | `homeRows` : état → rangées de cartes génériques, héros |
| `ui/home/HomeParts.kt` (nouveau) | Briques partagées : tuiles, horloge, menu « Plus », focus de départ, Retour → menu |
| `ui/home/HomeClassic.kt`, `HomeCinema.kt`, `HomeRail.kt`, `HomeMosaic.kt` (nouveaux) | Un gabarit d'accueil par thème |
| `ui/detail/MovieScreen.kt` | Chargement, aiguillage `MovieContent` |
| `ui/detail/MovieParts.kt` (nouveau) | Boutons d'action, méta, ligne « Reste… » partagés |
| `ui/detail/MovieClassic.kt`, `MovieCinema.kt`, `MovieRail.kt`, `MovieMosaic.kt` (nouveaux) | Un gabarit de fiche par thème |
| `ui/components/GlassIcons.kt` | Pictogrammes du rail ; `Board` retiré |
| `ui/settings/SettingsScreen.kt` | Section « Thème » |
| `res/font/*.ttf`, `android/licenses/OFL.txt` | Polices et licence |

Supprimés : `ui/board/DashboardScreen.kt`, `data/DashboardLogic.kt`.

---

### Task 1 : retrait du Tableau de bord

**Files:** Delete `ui/board/DashboardScreen.kt`, `data/DashboardLogic.kt` ; Modify `AppNavigation.kt` (route `BOARD`, `go("board")`, liste des onglets « more », écran), `ui/home/HomeScreen.kt` (`TOP_TOOLS`), `ui/shell/TouchShell.kt` (entrée de `MoreScreen`), `ui/components/GlassIcons.kt` (`Board`), `data/Repository.kt` (`dashboard()`), `data/LiveModels.kt` (`Dashboard`, `DashService`, `DashStats`, `Disk`, `DashDownload`) ; Test `ScreenshotTest.kt` (fixture `dashboard()`, captures 19 et 33, imports), `data/LiveLogicTest.kt` (test de `DashboardLogic`).

- [ ] **Step 1 :** supprimer les fichiers et références ci-dessus. `Fr.greeting` reste (Mosaïque s'en sert, tâche 6).
- [ ] **Step 2 :** `grep -rni "dashboard\|tableau de bord\|Routes.BOARD\|GlassIcons.Board" android/app/src` ne renvoie plus rien.
- [ ] **Step 3 :** `./gradlew testDebugUnitTest` vert ; commit `Appli : retrait du Tableau de bord`.

---

### Task 2 : règles (thème, rangée « En ce moment », tuiles)

**Files:** Create `data/UiTheme.kt`, `data/HomeTilesLogic.kt` ; Modify `data/HomeLayoutLogic.kt`, `data/TonightLogic.kt` (`duration` devient publique) ; Test `data/UiThemeTest.kt`, `data/HomeTilesLogicTest.kt`, `data/HomeLayoutLogicTest.kt`.

**Interfaces (Produces) :**
- `enum class UiTheme(val id: String, val label: String, val description: String)` : `CINEMA("cinema","Cinéma")`, `RAIL("rail","Rail")`, `MOSAIC("mosaic","Mosaïque")`, `CLASSIC("classic","Classique")` ; `UiTheme.parse(saved: String?): UiTheme`.
- `HomeLayoutLogic.Row.NOW("now", "En ce moment")`, déclarée juste après `RESUME`.
- `HomeTilesLogic.tonight(all: List<TonightLogic.Row>, now: LocalDateTime): Tonight` avec `Tonight(slot: String, picks: List<TonightLogic.Row>, line: String)`.
- `HomeTilesLogic.downloads(queue: List<QueueItem>, now: LocalDateTime): Downloads` avec `Downloads(count: Int, headline: String, title: String?, progress: Float?, ready: String?, first: QueueItem?)`.
- `HomeTilesLogic.remaining(position: Int, total: Int, now: LocalDateTime): String?`.

- [ ] **Step 1 : tests qui échouent**

```kotlin
// UiThemeTest
assertEquals(UiTheme.CINEMA, UiTheme.parse(null))
assertEquals(UiTheme.CINEMA, UiTheme.parse("neon"))          // inconnu → Cinéma
assertEquals(UiTheme.MOSAIC, UiTheme.parse("mosaic"))

// HomeLayoutLogicTest
assertEquals(listOf(Row.RESUME, Row.NOW), HomeLayoutLogic.visible(HomeLayoutLogic.DEFAULT).take(2))
// ancien réglage : insérée après « Reprendre », le reste des inconnues à la fin
assertEquals("resume,now,watchlist,-recent,foryou,upcoming,sagas",
    HomeLayoutLogic.serialize(HomeLayoutLogic.parse("resume,watchlist,-recent,foryou,upcoming")))
// « Reprendre » masquée ou absente : en tête                         (Review Focus 5)
assertEquals("now,-resume,recent", HomeLayoutLogic.serialize(HomeLayoutLogic.parse("-resume,recent")).substringBefore(",sagas"))
assertEquals(Row.NOW, HomeLayoutLogic.parse("recent,sagas,watchlist,foryou,upcoming").first().row)
// déjà rangée par le propriétaire : sa place et son état sont gardés, une seule fois
assertEquals("recent,-now,resume", HomeLayoutLogic.serialize(HomeLayoutLogic.parse("recent,-now,resume,now")).substringBefore(",sagas"))

// HomeTilesLogicTest — now = 2026-12-11T20:47
// Ce soir : horaire ouvert d'office = « Avant 23:00 » ; trois premiers titres qui tiennent, dans l'ordre de l'écran
val t = HomeTilesLogic.tonight(listOf(row("Long", 4 * 3600), row("Dune", 5220), row("Up", 3600), row("Heat", 7000), row("Tenet", 6000)), now)
assertEquals("Avant 23:00", t.slot)
assertEquals(listOf("Dune", "Up", "Heat"), t.picks.map { it.title })
assertEquals("Dune · fini vers 22:14", t.line)
assertEquals("Rien ne tient avant 23:00", HomeTilesLogic.tonight(listOf(row("Long", 4 * 3600)), now).line)
// Téléchargements
val d = HomeTilesLogic.downloads(listOf(QueueItem(title = "Oppenheimer", progress = 64.0, timeLeft = "00:13:00"), QueueItem(title = "Tenet")), now)
assertEquals("2 en cours", d.headline); assertEquals("Oppenheimer", d.title)
assertEquals(0.64f, d.progress); assertEquals("prêt vers 21:02", d.ready)
assertEquals("Rien en cours", HomeTilesLogic.downloads(emptyList(), now).headline)
// file imparfaite : pas de « prêt vers », progression bornée            (Review Focus 4)
val odd = HomeTilesLogic.downloads(listOf(QueueItem(title = "X", progress = 140.0, timeLeft = "bientôt")), now)
assertEquals(null, odd.ready); assertEquals(1f, odd.progress); assertEquals("1 en cours", odd.headline)
// Reste… · fini vers…
assertEquals("Reste 1 h 12 · fini vers 21:59", HomeTilesLogic.remaining(2530, 2530 + 4320, now))
assertEquals("Reste 34 min · fini vers 21:21", HomeTilesLogic.remaining(0, 2040, now))
assertEquals(null, HomeTilesLogic.remaining(100, 0, now))           // durée inconnue
```

- [ ] **Step 2 :** les lancer, constater l'échec.
- [ ] **Step 3 :** implémenter. `parse` : après lecture, si `NOW` est absente, l'insérer juste après `RESUME` quand `RESUME` est présente et visible, sinon en position 0 ; les autres rangées absentes vont à la fin comme avant. `tonight` réutilise `TonightLogic.slots`, `defaultSlot`, `rows`, `clock`. `ready` = `"prêt vers " + BoardLogic.readyAt(secondes, now)` ; les secondes viennent de `timeLeft` (« 1.02:03:04 », même format que `Fr.timeLeft`).
- [ ] **Step 4 :** tests verts ; commit `Accueil : règles des thèmes, de la rangée « En ce moment » et de ses tuiles`.

---

### Task 3 : socle des thèmes (polices, `ArrMadaTheme`, préférence)

**Files:** Create `res/font/` (`geist_regular|semibold|bold.ttf`, `unbounded_bold.ttf`, `dmsans_regular|semibold|bold.ttf`, `bricolage_semibold|extrabold.ttf`, `playfair_blackitalic.ttf`), `android/licenses/OFL.txt` (+ une ligne par famille : nom, auteurs, source), `ui/theme/Fonts.kt` ; Modify `ui/theme/Theme.kt`, `data/Prefs.kt`, `MainActivity.kt` ; Test `ui/ThemePrefsTest.kt` (Robolectric).

**Interfaces (Produces) :**
- `ArrMadaTheme(theme: UiTheme = UiTheme.CINEMA, content: @Composable () -> Unit)`.
- `val LocalUiTheme: ProvidableCompositionLocal<UiTheme>` (défaut `CINEMA`).
- `ThemeFonts(body: FontFamily, display: FontFamily, tile: FontFamily)` et `LocalThemeFonts` : `display` = Unbounded (Cinéma), Playfair italique (Mosaïque), sinon la police du thème ; `tile` = Bricolage (Mosaïque), sinon la police du thème.
- `Prefs.uiTheme: StateFlow<UiTheme>`, `Prefs.setUiTheme(theme: UiTheme)`.
- `@Composable fun homeLayout(): UiTheme` (dans `Theme.kt`) : `CLASSIC` sur un écran tactile, sinon `LocalUiTheme.current`.

- [ ] **Step 1 : polices.** Instancier depuis les polices variables de `google/fonts` (fontTools `varLib.instancer` puis `subset`, caractères latins + ponctuation + flèches utilisées par l'appli) ; vérifier le total < 1 Mo.
- [ ] **Step 2 : test qui échoue**

```kotlin
// ThemePrefsTest (RobolectricTestRunner)
val context = RuntimeEnvironment.getApplication()
assertEquals(UiTheme.CINEMA, Prefs(context).uiTheme.value)                       // appli déjà installée : Cinéma
Prefs(context).setUiTheme(UiTheme.RAIL)
assertEquals(UiTheme.RAIL, Prefs(context).uiTheme.value)                         // relu d'une instance neuve
context.getSharedPreferences("arrmada", 0).edit().putString("ui_theme", "neon").commit()
assertEquals(UiTheme.CINEMA, Prefs(context).uiTheme.value)
```

- [ ] **Step 3 :** implémenter ; une typographie par thème (mêmes neuf styles qu'aujourd'hui ; tailles réduites d'un demi-point à un point pour les polices plus larges que Roboto Condensed). `MainActivity` observe `prefs.uiTheme` et le passe à `ArrMadaTheme`.
- [ ] **Step 4 :** `./gradlew testDebugUnitTest` vert (les captures existantes sont maintenant en Geist) ; commit `Appli : thèmes (polices embarquées, préférence, thème transmis à tous les écrans)`.

---

### Task 4 : accueil — données communes, gabarit Classique, gabarit Cinéma

**Files:** Create `ui/home/HomeRows.kt`, `HomeParts.kt`, `HomeClassic.kt`, `HomeCinema.kt` ; Modify `ui/home/HomeScreen.kt`, `ui/components/GlassIcons.kt`.

**Interfaces :**
- Consumes : `UiTheme`, `homeLayout()`, `LocalThemeFonts`, `HomeTilesLogic`, `HomeLayoutLogic.Row.NOW`.
- Produces :
  - `HomeState.queue: List<QueueItem>` (remplace `downloads: Int`, gardé en propriété calculée), `HomeState.tonight: List<TonightLogic.Row>` ; `HomeViewModel.refreshQueue()`.
  - `Hero` gagne `kicker: String?`, `badges: List<String>`, `progress: Float?`, `remaining: String?`.
  - `class HomeCard(key, title, subtitle, poster, landscape, progress, tag, hero, onClick, onLongClick, onFocus)` ; `class HomeRow(row: HomeLayoutLogic.Row, cards: List<HomeCard>)` ; `fun homeRows(state, absolute, actions, now: LocalDateTime, hours: Boolean): List<HomeRow>` : rangées de `actions.rows` non vides, dans l'ordre ; `NOW` toujours présente (sans cartes : ce sont les tuiles).
  - `@Composable fun NowTiles(state, absolute, now, actions, onHero: (Hero) -> Unit, modifier, tinted: Boolean = false, vertical: Boolean = false)` ; étiquettes de test `tile-tonight`, `tile-downloads`.
  - `class HomeFocus` (focus de départ posé une seule fois ; `menu: FocusRequester`) ; `Modifier.startFocus(focus: HomeFocus, first: Boolean)` ; `@Composable fun BackToMenu(focus: HomeFocus, menuHasFocus: Boolean)` (TV seulement) ; `@Composable fun PlusMenu(onGo: (String) -> Unit, onDismiss: () -> Unit)` (*Vidéos, Découvrir, Applis, Réglages*) ; `@Composable fun ClockText(now: LocalDateTime?)` ; `ViewerChip` devient interne.
  - `HomeContent(state, absolute, onRetry, actions, now: LocalDateTime? = null)` : écrans d'attente et d'erreur communs, puis gabarit selon `homeLayout()`.

- [ ] **Step 1 :** déplacer l'accueil actuel dans `HomeClassic.kt` (mêmes cotes, mêmes composants) en le branchant sur `homeRows` ; `NOW` s'y dessine en deux tuiles à la largeur de l'écran (téléphone : l'une sous l'autre). Focus de départ par `startFocus`.
- [ ] **Step 2 :** `HomeViewModel` : `tonight` calculé dans le bloc qui lit déjà états + médiathèque ; `queue` ; `HomeScreen` relance `refreshQueue()` toutes les 30 s tant que l'écran est au premier plan.
- [ ] **Step 3 :** `HomeCinema.kt` selon le § 2 de la spec : barre du haut (logo, *Accueil, Films, Séries, Musique, Ce soir, Plus* ; *Rechercher*, pastille *Téléchargements*, heure, profil), héros (nom de rangée, titre sur deux lignes au plus ou logo, méta + pastilles, résumé deux lignes, progression + « Reste… »), rangées en vignettes paysage 200 × 112 dp ; la rangée au focus se cale en haut de la zone des rangées, la suivante dépasse.
- [ ] **Step 4 :** captures `01-accueil` (Cinéma) et `47-accueil-classique` ; les relire (marges, débordements, titre long : fixture « Le Seigneur des anneaux : La Communauté de l'anneau » dans `48-accueil-cinema-titre-long`, Review Focus 2).
- [ ] **Step 5 :** tests verts ; commit `Accueil TV : gabarit Cinéma, rangée « En ce moment », gabarit Classique gardé`.

---

### Task 5 : accueil Rail

**Files:** Create `ui/home/HomeRail.kt` ; Modify `ui/components/GlassIcons.kt` (`Home`, `Film`, `Series`, `Music`, `Moon`, `Folder`, `Compass`).

- [ ] **Step 1 :** rail de 64 dp (pictogrammes ; trait bleu sur *Accueil*), déplié à 232 dp par-dessus le contenu tant qu'il a le focus. Entrées et ordre du § 5. Étiquette de test `rail`.
- [ ] **Step 2 :** carte « à la une » fixe (titre au focus : image, nom de rangée, titre, méta, résumé deux lignes, heure) ; rangées dessous, titre et sous-titre sous chaque vignette ; même mécanique de rangée active que Cinéma.
- [ ] **Step 3 :** captures `43-accueil-rail` ; commit `Accueil TV : thème Rail`.

---

### Task 6 : accueil Mosaïque

**Files:** Create `ui/home/HomeMosaic.kt`.

- [ ] **Step 1 :** en-tête : `Fr.greeting(heure)` + nom du profil (rien si pas de profils ou profil par défaut), date, menu en pastilles (*Accueil, Films, Séries, Musique, Plus, Rechercher*), heure, profil.
- [ ] **Step 2 :** tuiles : grande tuile *Reprendre* (premier titre à reprendre ; sinon dernier ajout, OK ouvre sa fiche ; absente si la médiathèque est vide), `NowTiles(vertical = true, tinted = true)` à droite, toujours affichées. Dessous : rangées en affiches avec le titre sous l'affiche ; pas de rangée `NOW`.
- [ ] **Step 3 :** capture `45-accueil-mosaique` ; commit `Accueil TV : thème Mosaïque`.

---

### Task 7 : fiche film par thème, Réglages › Thème

**Files:** Create `ui/detail/MovieParts.kt`, `MovieClassic.kt`, `MovieCinema.kt`, `MovieRail.kt`, `MovieMosaic.kt` ; Modify `ui/detail/MovieScreen.kt`, `ui/settings/SettingsScreen.kt`.

**Interfaces (Produces) :**
- `MovieContent(...)` : signature inchangée + `now: LocalDateTime? = null` ; aiguille selon `homeLayout()`.
- `class MovieView(m, play, absolute, onPlay, onDownload, backdropVideo, onSendToTv, onTrailer, onPerson, extraActions, traktRating, now)` passé aux quatre gabarits ; `@Composable fun MovieActions(view: MovieView, modifier)` (boutons + focus de départ sur l'action principale) ; `fun movieMeta(m: MovieDetail): String` ; `fun MovieView.remaining(): String?`.
- `@Composable internal fun ThemeSetting(current: UiTheme, touch: Boolean, onPick: (UiTheme) -> Unit)`.

- [ ] **Step 1 :** `MovieClassic` = fiche actuelle, branchée sur `MovieActions`.
- [ ] **Step 2 :** `MovieCinema` (§ 4), `MovieRail` (§ 5 : affiche à gauche, une carte par ligne de `TechSpecLogic.lines`), `MovieMosaic` (§ 6 : `DiscCase`, tuiles *Notes, Image, Son, Sous-titres*).
- [ ] **Step 3 :** `ThemeSetting` : une pastille par thème, ✓ sur l'actuel, description du thème au focus (de l'actuel sinon), ligne « mise en page : TV seulement » sur tactile ; branchée sur `prefs.setUiTheme`.
- [ ] **Step 4 :** captures `02-fiche-film` (Cinéma), `44-fiche-film-rail`, `46-fiche-film-mosaique`, `49-fiche-film-classique`, `51-reglages-theme` ; commit `Fiche film par thème, Réglages › Thème`.

---

### Task 8 : tests à la télécommande

**Files:** Create `src/test/java/fr/arrmada/app/TestImages.kt` (fausses images, sorties de `ScreenshotTest`), `RemoteTest.kt`.

Outils : `createAndroidComposeRule<ComponentActivity>()` (activité déclarée à Robolectric avant la règle), `performKeyInput { pressKey(...) }`, nœud au focus lu par `isFocused()`, Retour par `activity.onBackPressedDispatcher`.

- [ ] **Step 1 : tests** (un jeu par thème : `CINEMA`, `RAIL`, `MOSAIC`, `CLASSIC`)

```kotlin
focusDeDepart()        // l'élément au focus porte « Dune » (premier titre à reprendre)
tuiles()               // Bas (Mosaïque : Droite) → tile-tonight au focus ; Droite (Mosaïque : Bas) → tile-downloads
menuPuisReglages()     // depuis la première vignette : Haut (Rail : Gauche) entre dans le menu ; on atteint « Réglages » ; OK → go("settings")
retourRameneAuMenu()   // Retour → « Accueil » du menu au focus
railGaucheDroite()     // Rail : Gauche → « Films » affiché en toutes lettres ; Droite → focus sur une vignette, libellés repliés
accueilVide()          // HomeState sans rien : pas de plantage, un élément a le focus, « Réglages » atteignable   (Review Focus 1)
toutesRangeesMasquees()// rows = emptyList() : idem                                                            (Review Focus 1)
changementDeTheme()    // thème changé à chaud CINEMA → RAIL → MOSAIC → CLASSIC : un élément a le focus à chaque fois (Review Focus 3)
```

- [ ] **Step 2 :** captures prises au focus réel : `50-menu-plus` (Cinéma), `52-rail-menu-ouvert`.
- [ ] **Step 3 :** tout vert ; commit `Tests : parcours à la télécommande dans chaque thème`.

---

### Task 9 : livraison

**Files:** Modify `android/gradle.properties` (`arrmada.versionName=2.15.0`), `CHANGELOG.md`, `android/README.md` ; Create `docs/adr/025-themes-appli-tv.md`.

- [ ] **Step 1 :** relire une par une toutes les captures de `app/build/outputs/roborazzi/` (police nouvelle sur les écrans non refondus : débordements, textes coupés) ; corriger.
- [ ] **Step 2 :** documentation et version.
- [ ] **Step 3 :** `./build-apk.sh --debug` vert ; commit `Appli 2.15.0 : thèmes Cinéma, Rail, Mosaïque, Classique` ; push.
