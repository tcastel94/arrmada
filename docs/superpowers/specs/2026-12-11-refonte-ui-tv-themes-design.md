# Refonte de l'interface de l'appli TV : thème « Cinéma », thèmes au choix

Date : 11/12/2026. Statut : **validé par le propriétaire** (11/12/2026). Concerne l'appli Android
([ADR-007](../../adr/007-appli-android-native.md)), surtout sur la Shield Pro.
Maquettes vues par le propriétaire : [ArrMada TV : 3 pistes de refonte](https://claude.ai/artifact/8YnHrMVaWoybU9Xgf3im9s).

## Intention

L'accueil TV actuel serre 13 arrêts de télécommande sur une ligne, garde un
héros étroit (un tiers de l'écran) et une police condensée peu confortable
à 3 m. Le propriétaire a vu trois pistes et a tranché :

1. La piste **A « Cinéma »** devient l'interface de l'appli, avec les deux
   tuiles de la piste C (**« Ce soir »** et **« Téléchargements »**) sur
   l'accueil.
2. L'écran **Tableau de bord** disparaît de l'appli.
3. Les pistes **B « Rail »** et **C « Mosaïque »** sont installées comme
   **thèmes** : on pourra en changer dans les Réglages le jour où l'on se
   lasse, sans réinstaller quoi que ce soit.

## Buts

- Sur la TV, l'accueil et la fiche film ont le rendu de la piste retenue ;
  le thème par défaut est **Cinéma**, y compris après la mise à jour d'une
  appli déjà installée.
- **Réglages › Thème** : quatre choix (Cinéma, Rail, Mosaïque, Classique),
  appliqués tout de suite, retenus par appareil.
- Tout reste faisable à la télécommande : on voit toujours où est le focus,
  et aucun élément n'est inatteignable, dans aucun thème.
- **Reprendre en un clic** : à l'ouverture, le focus est sur le premier
  élément de la première rangée affichée non vide, dans tous les thèmes
  (règle d'aujourd'hui). Dans l'ordre par défaut, c'est le premier titre à
  reprendre ; si le propriétaire a mis une autre rangée en tête, c'est elle.
- Plus aucune trace du Tableau de bord dans l'appli (TV, tablette, téléphone).

## Hors périmètre

- **Serveur, web app, add-on Kodi** : rien ne change. La route
  `/api/kodi/dashboard` reste (l'add-on Kodi s'en sert).
- **Autres écrans** (grilles Films / Séries, fiche série, lecteur, menu
  pause, Téléchargements, Ce soir, Réglages…) : ils prennent la police du
  thème, pas de nouvelle mise en page.
- **Téléphone et tablette** : mise en page et navigation actuelles (barre
  du bas / colonne). Seule la police suit le thème.
- **Onglets « Bonus », « Saga », « Dans le même esprit »** de la maquette
  de la fiche A : le serveur n'envoie pas ces données à la fiche. Chantier
  serveur à part.
- **Rail sur tous les écrans** : le rail du thème B n'existe que sur
  l'accueil, comme la barre du haut aujourd'hui.
- **Plugins Kodi dans l'appli** : demande distincte, traitée à part.

## À éviter absolument

- Un thème où la télécommande reste coincée (focus invisible, menu
  inatteignable) : sans le menu, on ne peut plus aller aux Réglages pour
  changer de thème. Garde-fou commun à tous les thèmes : sur l'accueil TV,
  **Retour ramène le focus sur le menu** (un second Retour quitte l'appli,
  comme aujourd'hui).
- Faire ramer la Shield : pas de flou en temps réel (Android 11), pas
  d'animation permanente en plus du zoom lent du fond.
- Du texte important dans les 5 % du bord de l'écran (certaines TV rognent
  l'image) : marges de 48 dp à gauche et à droite, 27 dp en haut et en bas.
- Casser la règle de couleur de l'appli : **blanc = focus**, **bleu
  `#4A9EFF` = « en cours »** (progression, élément actif), rien d'autre.

## Approches

| Approche | Verdict |
|---|---|
| **Un thème = un gabarit d'affichage au-dessus des mêmes données** : les données, la navigation et les règles restent uniques ; chaque thème fournit sa police, sa barre de navigation, sa mise en page de l'accueil et de la fiche film | ✅ Retenue. Même principe qu'un skin Kodi : une médiathèque, plusieurs habillages. Une nouvelle rangée se déclare une fois et apparaît dans tous les thèmes |
| Thème = seulement couleurs et polices, une seule mise en page | ❌ B et C ne ressembleraient pas à leurs maquettes : leur identité, c'est le menu latéral et les tuiles |
| Une APK par thème (variantes de build) | ❌ Changer de thème = réinstaller ; trois APK à construire et à publier |
| Mise en page décrite par le serveur | ❌ Démesuré pour quatre thèmes ; l'appli dépendrait du serveur pour s'afficher |

Choix dans l'approche retenue (décisions de l'auteur de la spec, à corriger
si besoin) :

- **« Classique » reste proposé comme 4ᵉ thème.** La mise en page actuelle
  est de toute façon gardée pour le téléphone et la tablette : la proposer
  aussi sur la TV ne coûte presque rien, et c'est le retour arrière si un
  nouveau thème pose problème sur la vraie Shield (aucun n'a pu y être
  essayé). Revenir à l'ancienne APK obligerait à désinstaller, donc à
  refaire l'appairage.
- **Les deux tuiles forment une rangée « En ce moment », placée juste
  sous « Reprendre »** et non au-dessus : la reprise reste à un clic, et le
  haut des tuiles (ce qu'il y a à lire) dépasse sous la rangée active. La
  rangée se déplace ou se masque dans *Réglages › Rangées de l'accueil*,
  comme les autres.
- **Retour sur l'accueil ramène le focus sur le menu** (voir « À éviter
  absolument ») : c'est l'usage sur Android TV, et la porte de sortie si
  un déplacement au focus se passait mal sur la vraie Shield.

### Maquettes et texte : qui a raison

Les maquettes sont la **référence visuelle** : proportions, graisses des
polices, couleurs, teintes. Ce document a raison partout où il s'en écarte
**explicitement**. Écarts voulus :

| Maquette | Ce qui est construit | Pourquoi |
|---|---|---|
| A, accueil : « Ajouts récents » dépasse sous « Reprendre » | C'est « En ce moment » (les deux tuiles) | Demande du propriétaire |
| A, fiche : onglets Distribution / Bonus / Saga / Dans le même esprit / Fichier | Distribution puis carte technique, sans onglets | Le serveur n'envoie pas les trois autres |
| B, accueil : carte « à la une » avec deux boutons et quatre points de pagination | La carte montre le titre au focus, sans bouton ni pagination | Un carrousel demande une sélection éditoriale et une animation permanente ; OK sur la vignette fait déjà l'action |
| B, fiche : 4 cartes techniques dont « Dans le salon », rangée « Dans le même esprit » | 3 cartes (Vidéo, Audio, Sous-titres), pas de rangée | Données absentes de la fiche |
| C, accueil : 4 petites tuiles en bas | Ce sont des rangées qui défilent | Pas d'écran « liste » derrière une tuile |
| C et A, tuile Ce soir : « 3 films finis avant 23:00 » | « Avant 23:00 », les affiches des trois premiers titres, le premier avec son « fini vers 22:14 » | Sur une médiathèque de milliers de films, presque tout tient avant 23:00 : le nombre ne dit rien |

## Ce qui est construit

### 1. Thèmes

| Identifiant | Nom | Police | Navigation de l'accueil TV | Accueil TV | Fiche film TV |
|---|---|---|---|---|---|
| `cinema` (défaut) | Cinéma | Geist, titres en Unbounded | Barre du haut allégée | Image plein écran, grand héros, une rangée active | Image plein écran, sans boîtier |
| `rail` | Rail | DM Sans | Menu latéral replié, qui se déplie | Carte « à la une » + rangées, titres sous les vignettes | Affiche à gauche, infos à droite, cartes techniques |
| `mosaic` | Mosaïque | Bricolage Grotesque (titres de tuiles, libellés), Geist (texte courant), grands titres en Playfair Display italique | Salutation + menu en pastilles | Tuiles (Reprendre, Ce soir, Téléchargements) puis rangées | Grand titre, boîtier et disque, tuiles d'infos |
| `classic` | Classique | Roboto Condensed (actuelle) | Barre du haut actuelle, sans l'outil Tableau de bord | Accueil actuel | Fiche actuelle |

- Le choix est stocké dans les préférences de l'appli (clé `ui_theme`).
  Valeur absente ou inconnue : `cinema`.
- Le thème est lu une fois en haut de l'appli et transmis à tous les écrans
  (comme une variable d'environnement exportée à tout un arbre de
  processus). Le changer dans les Réglages redessine l'appli aussitôt.
- Sur téléphone et tablette, quel que soit le thème : mises en page
  « Classique », police du thème.
- Les couleurs (fond nuit `#0A0E16`, accent `#4A9EFF`) et la règle
  blanc = focus / bleu = en cours sont communes à tous les thèmes.
  Mosaïque teinte en plus ses tuiles avec la couleur de l'affiche du titre
  (le calcul existe déjà : c'est celui du halo des vignettes au focus) ;
  le texte reste blanc et le focus reste blanc.
- **Polices** : embarquées dans l'APK en fichiers statiques réduits aux
  caractères latins, deux ou trois graisses par famille, choisies au plus
  près des maquettes. Toutes sous licence SIL OFL 1.1 : le texte de la
  licence est ajouté au dépôt. Moins de 1 Mo de plus dans l'APK (essai
  mesuré : 11 fichiers, 624 Ko).

### 2. Accueil « Cinéma »

```
┌────────────────────────────────────────────────────────────────────────────┐
│ ▲  Accueil  Films  Séries  Musique  Ce soir  Plus     🔍  ⬇ 2 en cours  20:47 (A)│
│                                                                            │
│ REPRENDRE                                         (image du titre au focus,│
│ LA ROUTE DU SEL                                    plein écran)            │
│ 2024 · Aventure, Drame · 2 h 18   [4K] [DOLBY VISION] [ATMOS]              │
│ Résumé sur deux lignes au plus…                                            │
│ ▬▬▬▬▬▬▭▭▭▭  Reste 1 h 12 · fini vers 22:01                                 │
│                                                                            │
│ Reprendre                                                                  │
│ ╔═══════════╗ ┌──────────┐ ┌──────────┐ ┌──────────┐                       │
│ ║  (focus)  ║ │          │ │          │ │          │                       │
│ ╚═══════════╝ └──────────┘ └──────────┘ └──────────┘                       │
│ En ce moment                                                               │
│ ┌ CE SOIR · avant 23:00 ───────────────┐ ┌ TÉLÉCHARGEMENTS · 2 en cours ─┐ │
└────────────────────────────────────────────────────────────────────────────┘
        (la rangée suivante dépasse en bas de l'écran)
```

- **Barre du haut** : logo, puis *Accueil, Films, Séries, Musique, Ce soir,
  Plus* ; à droite *Rechercher* (pictogramme), *Téléchargements* (pastille
  « 2 en cours » s'il y en a, pictogramme seul sinon), l'heure, le profil.
  **Plus** ouvre un menu : *Vidéos, Découvrir, Applis, Réglages*. Neuf
  arrêts de télécommande au lieu de treize (l'heure et le logo ne prennent
  pas le focus). Sans profils dans la maison, pas de pastille de profil,
  comme aujourd'hui.
- **Héros** : nom de la rangée du titre au focus en petites capitales,
  titre (logo du film s'il existe), année · genres · durée, pastilles
  techniques quand la médiathèque les connaît (4K, Dolby Vision, Atmos…),
  résumé sur deux lignes. Pour un titre commencé : barre de progression et
  « Reste 1 h 12 · fini vers 22:01 ».
- **Rangées** : vignettes paysage partout (200 × 112 dp ; au focus, zoom
  et contour blanc). Une seule rangée « active », calée sous le héros ; la
  suivante dépasse en bas. Bas ↓ fait monter la rangée suivante à la place
  de l'active ; Haut ↑ depuis la première rangée va à la barre du haut.
  Un titre sans image paysage montre son affiche recadrée.
- **Appui long** sur une vignette : le menu du titre, comme aujourd'hui.

### 3. Rangée « En ce moment » (les deux tuiles)

Nouvelle rangée de l'accueil, deux tuiles larges qui remplissent la largeur :

- **Ce soir** : « Avant 23:00 » (l'horaire que l'écran *Ce soir*
  ouvrirait d'office), les affiches des trois premiers titres que cet
  écran listerait (mêmes règles, même ordre), et le premier avec son
  « fini vers 22:14 ». Pas de nombre de titres. OK ouvre l'écran *Ce
  soir*. Rien ne tient : « Rien ne tient avant 23:00 ».
- **Téléchargements** : nombre en cours, titre du premier, barre de
  progression, « prêt vers 21:02 » quand la durée restante est connue. OK
  ouvre l'écran *Téléchargements*. File vide : « Rien en cours ».
- Au focus, une tuile pilote le héros comme une vignette (image du premier
  titre concerné).
- Les données existent déjà : l'accueil lit déjà les états de lecture, la
  médiathèque et la file de téléchargements. Aucun appel serveur en plus au
  chargement. La file est relue toutes les 30 s tant que l'accueil est
  affiché, pour que la progression ne reste pas figée.
- Place par défaut : **2ᵉ, sous « Reprendre »**. Pour une appli déjà
  réglée, la rangée est insérée juste après « Reprendre » (ou en tête si
  « Reprendre » est masquée), visible. Le réglage actuel, lui, met une
  rangée inconnue à la fin : cette règle change pour cette rangée.
- Présente dans tous les thèmes, téléphone et tablette compris (tuiles à la
  largeur de l'écran). Exception : **Mosaïque** l'affiche dans ses tuiles
  du haut, pas une seconde fois en rangée.

### 4. Fiche film « Cinéma »

Image plein écran, pas de boîtier. De haut en bas : titre ou logo, année ·
durée · classification · genres, notes et pastilles techniques, résumé
(trois lignes), boutons (*Reprendre à…* en blanc, *Depuis le début*,
*Bande-annonce*, *Ma liste*), « Reste… · fini vers… » pour un film
commencé, puis la distribution ; la carte technique (vidéo, audio,
sous-titres) vient en descendant. La bande-annonce en fond, l'envoi « Sur
la TV » et le clic sur un acteur marchent comme aujourd'hui.

### 5. Thème « Rail »

- **Menu latéral** à gauche, sur l'accueil seulement : replié (64 dp,
  pictogrammes ; trait bleu sur *Accueil*), il se déplie par-dessus le
  contenu quand il prend le focus (noms à côté des pictogrammes). Entrées :
  *Rechercher, Accueil, Films, Séries, Musique, Ce soir, Vidéos,
  Découvrir* ; en bas *Téléchargements* (pastille bleue du nombre en
  cours), *Applis, Réglages*, le profil. Gauche ← depuis la première
  vignette y entre ; Droite → revient au contenu.
- **Accueil** : carte « à la une » (le titre au focus : image, titre,
  méta, résumé), puis les rangées ; titre et sous-titre sous chaque
  vignette.
- **Fiche film** : affiche à gauche, infos et boutons à droite, une carte
  par ligne technique (Vidéo, Audio, Sous-titres), distribution.

### 6. Thème « Mosaïque »

- **Haut de l'accueil** : « Bonsoir Alex » (salutation selon l'heure +
  nom du profil ; « Bonsoir » seul sans profils), menu en pastilles
  (*Accueil, Films, Séries, Musique, Plus, Rechercher*) et pastille du
  profil à droite. **Plus** ouvre le même menu que dans Cinéma (*Vidéos,
  Découvrir, Applis, Réglages*) ; *Ce soir* et *Téléchargements* sont les
  tuiles.
- **Tuiles** : grande tuile *Reprendre* (premier titre à reprendre, focus
  de départ, OK relance la lecture) ; à sa droite, tuiles *Ce soir* et
  *Téléchargements* (les mêmes qu'au § 3). Sans rien à reprendre : la
  grande tuile montre le dernier ajout. Les trois tuiles sont **toujours
  affichées** dans ce thème, quel que soit *Réglages › Rangées de
  l'accueil* (sinon *Ce soir* et *Téléchargements* deviendraient
  inatteignables) ; ce réglage n'agit que sur les rangées du dessous.
- **Dessous** : les rangées en affiches (Reprendre, Ma liste, Ajouts
  récents…), qui défilent. Les quatre petites tuiles du bas de la maquette
  (Ajouts récents, Saga, Ma liste, Bientôt) sont ces rangées : il n'existe
  pas d'écran « liste » à ouvrir derrière une tuile.
- **Fiche film** : grand titre, boîtier et disque (ceux d'aujourd'hui),
  tuiles d'infos (Notes, Image, Son, Sous-titres), distribution.

### 7. Réglages › Thème

Section « Thème » : une pastille par thème, ✓ sur l'actuel, une ligne qui
décrit le thème au focus. OK applique tout de suite. Sur téléphone et
tablette, une ligne précise que la mise en page ne change que sur la TV.

### 8. Suppression du Tableau de bord

Retirés de l'appli Android : l'écran, sa route, son outil dans la barre du
haut, son entrée dans « Plus » (tactile), son pictogramme, ses règles
(`DashboardLogic`), l'appel `Repository.dashboard()`, les modèles qui ne
servent qu'à lui, ses tests et ses deux captures d'écran. L'intro animée du
lancement n'en dépend pas et reste. On perd sur la TV les compteurs de la
médiathèque, l'espace disque et l'état des services : ils restent dans la
web app.

## Contraintes

- Shield Pro : Android 11, interface dessinée en 960 × 540 dp. Pas de flou.
- Bibliothèques déjà dans le projet uniquement (Compose for TV, Coil) :
  aucune dépendance ajoutée. Pictogrammes du rail dessinés au trait dans
  `GlassIcons`, comme les existants.
- Le chargement de l'accueil reste « rangée par rangée » : une source en
  erreur n'empêche pas le reste de s'afficher.
- Pas de vraie Shield pour essayer : la vérification se fait par les tests
  ci-dessous ; la fluidité réelle, le rognage de l'image par la TV et le
  ressenti à la télécommande restent à contrôler sur l'appareil.

## Tests

- **Règles** (JVM) : lecture du thème stocké (inconnu → Cinéma) ; insertion
  de « En ce moment » dans un réglage de rangées existant ; résumé de la
  tuile *Ce soir* ; résumé de la tuile *Téléchargements* ; « Reste… · fini
  vers… ».
- **Captures d'écran** (Roborazzi, TV 1080p) : les captures actuelles
  passent en thème Cinéma et sont relues une par une (débordements dus à
  la nouvelle police) ; nouvelles captures pour l'accueil, la fiche et le
  menu de chaque thème, pour le menu « Plus » et pour *Réglages › Thème* ;
  les captures téléphone / tablette restent en mise en page Classique.
- **Télécommande** (Robolectric, appuis de touches simulés), pour chaque
  thème : focus de départ sur le premier titre à reprendre ; on atteint
  les tuiles *Ce soir* et *Téléchargements* (Bas ; Droite dans Mosaïque) ;
  depuis la première rangée, on atteint le menu puis *Réglages* ; Retour
  ramène le focus sur le menu ; dans Rail, Gauche ouvre le menu et Droite
  revient.
  Faisabilité vérifiée par un essai jetable sur l'accueil actuel (touches
  simulées, lecture de l'élément au focus). Cet essai a montré que le
  **focus de départ de l'accueil actuel n'est pas posé** dans les tests :
  la demande de focus part avant que la première vignette existe. Les
  nouveaux accueils posent le focus une fois la vignette affichée, et le
  test « focus de départ » le prouve pour chaque thème, Classique compris.
- **Build** : `./build-apk.sh --debug` (tests + APK) sur la machine de
  développement de la session ; la CI rejoue le tout sur la branche.

## Livraison

APK **2.15.0**. `CHANGELOG.md` et `android/README.md` mis à jour (tableau
des écrans, thèmes, retrait du Tableau de bord). Un ADR court
(`docs/adr/025-themes-appli-tv.md`) retient la décision « un thème = un
gabarit d'affichage au-dessus des mêmes données ».

## Laissé au constructeur

- Découpage des fichiers Kotlin, tailles exactes de texte par thème (à
  régler sur les captures), dessin des pictogrammes, animation du rail.
- Forme exacte du menu « Plus » (fenêtre de choix existante ou panneau
  sous l'onglet), tant qu'il s'ouvre avec OK et se ferme avec Retour.
- Numérotation des nouvelles captures d'écran.
