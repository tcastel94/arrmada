# ADR-025 : Thèmes de l'appli TV (un thème = un gabarit d'affichage)

- **Statut** : accepté
- **Date** : 2026-12-11
- **Conception détaillée** : [docs/superpowers/specs/2026-12-11-refonte-ui-tv-themes-design.md](../superpowers/specs/2026-12-11-refonte-ui-tv-themes-design.md)

## Contexte

L'accueil de l'appli TV ([ADR-007](007-appli-android-native.md)) serrait
13 arrêts de télécommande sur une ligne, avec un héros étroit et une police
condensée peu confortable à 3 m. Trois pistes de refonte ont été montrées
au propriétaire (Cinéma, Rail, Mosaïque). Sa décision : Cinéma devient
l'interface, avec deux tuiles de Mosaïque (« Ce soir », « Téléchargements ») ;
Rail et Mosaïque restent disponibles **comme thèmes**, à choisir le jour où
l'on se lasse ; l'écran Tableau de bord disparaît de l'appli.

## Décision

**Un thème est un gabarit d'affichage au-dessus des mêmes données**, comme
un skin de Kodi au-dessus de la même médiathèque.

- Les données, la navigation et les règles sont **communes** : quelles
  rangées, dans quel ordre (`HomeRows.kt`, `HomeLayoutLogic`), ce que fait
  OK sur un titre, où reprendre, quels boutons sur la fiche
  (`MovieParts.kt` : `MovieView`, `MovieActions`).
- Un thème ne fournit que **sa police, son menu et la mise en page de
  l'accueil et de la fiche film** (`HomeCinema` / `HomeRail` / `HomeMosaic`
  / `HomeClassic`, idem `Movie…`). Les autres écrans prennent sa police.
- Le thème est une **préférence par appareil** (`UiTheme`, clé `ui_theme`),
  lue de façon tolérante : rien de stocké ou valeur inconnue → Cinéma.
- **Classique** garde l'interface d'avant la 2.15 : c'est aussi le
  retour arrière sans réinstaller.
- Téléphone et tablette gardent leur mise en page tactile ; seule la police
  suit le thème (`layoutTheme()`).
- Garde-fou commun, testé dans chaque thème : sur l'accueil, **Retour
  ramène le focus sur le menu** et les Réglages sont toujours atteignables,
  même sur un accueil vide (sinon un thème raté empêcherait d'en changer).

Analogie infra : un même jeu de données servi par plusieurs templates de
supervision. Le collecteur et les règles d'alerte ne changent pas ; on
choisit la vue.

## Options étudiées

| Option | Verdict |
|---|---|
| **1. Gabarits par thème sur un modèle commun** | ✅ **Retenue.** Ajouter un thème = écrire deux gabarits ; une règle (reprise, focus de départ) se corrige une fois pour tous |
| 2. Un seul gabarit paramétré (couleurs, tailles, positions) | ❌ Les trois pistes diffèrent par la structure (menu en haut, rail latéral, grille de tuiles), pas par des valeurs : le paramétrage deviendrait un écran par thème déguisé |
| 3. Appli séparée par thème (flavors Gradle) | ❌ Trois APK à construire, signer et mettre à jour ; on ne change plus de thème depuis les Réglages |

## Conséquences

- Polices embarquées dans l'APK (`res/font/`, licence OFL dans
  `android/licenses/`), réduites aux caractères latins : environ 0,5 Mo (472 Ko),
  aucun téléchargement au lancement.
- Les tests jouent chaque thème à la télécommande sans appareil
  (Robolectric : touches simulées, élément au focus vérifié) et capturent
  ses écrans (Roborazzi). Un nouveau thème doit passer les mêmes parcours.
- Compose 1.7 : un `focusRestorer` imbriqué perd le focus au retour du menu
  latéral ; le thème Rail mémorise une vignette par rangée
  (`Modifier.rememberedRow`) au lieu d'un restaurateur global.
- Non vérifiable sans la Shield : fluidité du rail et des défilements,
  marges de sécurité de la TV, confort de lecture à 3 m.
- La route serveur `/api/kodi/dashboard` reste : l'add-on Kodi s'en sert.
