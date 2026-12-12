# Menu pause et cartes de lecture aux couleurs des thèmes

Date : 11/12/2026. Statut : **maquettes validées par le propriétaire** (11/12/2026, « ok je valide, go »).
Suite de la [refonte en thèmes](2026-12-11-refonte-ui-tv-themes-design.md) (APK 2.15.0), qui avait
laissé le lecteur hors périmètre (police du thème seulement).
Maquettes : canevas [ArrMada TV : 3 pistes de refonte](https://claude.ai/artifact/8YnHrMVaWoybU9Xgf3im9s),
planches « A/B/C · Menu pause » et « A/B/C · Pendant la lecture ».

## Intention

Le propriétaire a trouvé l'accueil et la fiche film réussis, mais le menu pause
est resté celui d'avant dans les trois nouveaux thèmes : la rupture de style se
voit à chaque pause. Il a choisi l'étendue « 2 » : le menu pause **et** tout ce
qui s'affiche pendant la lecture.

## Buts

Sur la TV, dans les thèmes **Cinéma**, **Rail** et **Mosaïque**, ces écrans
prennent la mise en page de leur planche :

1. **Menu pause** : titre, réglages, barre de lecture, onglets Chapitres /
   Infos / Distribution et leur rangée.
2. **Panneaux** ouverts depuis le menu : Sous-titres, Qualité, et l'écran
   **Réglages audio** (son conseillé, piste audio, ampli).
3. **Cartes sur l'image** : « Passer l'intro », « Épisode suivant » (et
   « Film suivant » d'une saga), « Passer en 1080p ? », note Trakt de fin.
4. **« Précédemment dans »** avant un épisode.

Règles communes, validées avec les maquettes :

- **Chaque réglage affiche sa valeur** : « Audio · Français », « Sous-titres ·
  Aucun », « Qualité · Original ». Plus besoin d'ouvrir pour savoir.
- **Mêmes touches et même ordre qu'aujourd'hui** : focus de départ sur
  Reprendre ; Bas mène aux onglets puis à la rangée, Haut remonte ; Retour
  referme un panneau et rend le focus à son bouton ; Retour depuis Réglages
  audio revient sur le bouton Audio ; OK sur un chapitre y saute ; OK sur un
  acteur ouvre sa filmographie. Cartes : OK = oui, Retour = non. Note Trakt :
  ← → par demi-étoile, chiffres 1 à 5, OK, Retour. Seul l'habillage change.
- **Le bleu ne sert qu'à ce qui avance** : partie lue de la barre, chapitre en
  cours (sa barre), compte à rebours de l'épisode suivant, onglet ouvert. Les
  surtitres (« FILM · SCIENCE-FICTION · 2025 », « PRÉCÉDEMMENT DANS … ») sont
  en gris clair.

## Hors périmètre

- **Classique** : menu pause, panneaux et cartes actuels, sans changement.
- **Téléphone et tablette** : mise en page actuelle (boutons −10 s / +30 s /
  Quitter compris), quel que soit le thème, comme pour l'accueil et la fiche.
- Logique du lecteur (flux, pistes, qualité, Bazarr, ampli, Trakt, saut
  d'intro, épisode suivant) : rien ne change.
- Barre d'avance rapide (← / → pendant la lecture) : inchangée.

## À éviter absolument

- Une télécommande qui se perd : un panneau qui s'ouvre sans focus, un Retour
  qui quitte la lecture au lieu de refermer le panneau.
- Faire ramer la Shield pendant la lecture : pas de flou, pas d'animation
  permanente par-dessus la vidéo.

## Approches envisagées

1. **Briques communes + une mise en page par thème** (retenue, mon choix) :
   comme la fiche film (`MovieView` + `MovieCinema/Rail/Mosaic/Classic`). Le
   menu pause garde en un seul endroit l'état et les règles de télécommande
   (onglet ouvert, panneau, focus, Retour) ; chaque thème ne fait que placer
   les briques. Avantage : une correction de comportement vaut pour les
   quatre thèmes ; le test « télécommande » tourne dans les quatre.
2. Un menu pause complet par thème (copier-coller adapté) : plus libre, mais
   quatre fois la logique de focus à maintenir, et les écarts s'installent.
3. Seulement des couleurs et polices différentes : pas fidèle aux maquettes
   (affiche du Rail, tuiles de Mosaïque, ordre différent).

## Ce qui est décidé (d'après les planches)

Mesures des planches en pixels 1920 × 1080 : diviser par 2 pour des dp.

**Cinéma** (planche A) : en haut « ⏸ EN PAUSE » à gauche, « Retour · Quitter
la lecture » et l'heure à droite. Surtitre (film : « FILM · GENRE · ANNÉE » ;
épisode : « SÉRIE · CHAÎNE · ANNÉE »), logo du titre, sinon titre en
capitales (police d'affichage du thème, comme la fiche Cinéma), l'épisode
dessous, puis « Reste 1 h 12 · fini vers 21:59 ». Réglages en pastilles :
Reprendre (blanche au focus), Audio, Sous-titres, Qualité avec leur valeur.
Barre de lecture à creux de chapitres, temps écoulé à gauche, « Fin à » et
temps restant à droite. Onglets texte, l'onglet ouvert souligné en bleu ;
rappel « OK · Aller au chapitre » à droite. Chapitres en vignettes 168 × 94 dp,
nom et heure écrits sur l'image, chapitre en cours « · en cours » et sa barre.

**Rail** (planche B) : pastille « ⏸ En pause » ; l'affiche à gauche
(100 × 150 dp) ; fil « Films › Genre » (« Séries › Chaîne ») ; titre ; ligne
« année · durée · Reste … · fini vers … » ; réglages en tuiles (pictogramme et
nom en haut, valeur dessous), Reprendre blanche ; barre de lecture ; onglets en
pastilles (l'ouverte teintée de bleu) ; chapitres en vignettes 140 × 79 dp,
titre et heure sous l'image.

**Mosaïque** (planche C) : « En pause » ; surtitre ; titre en grande italique
(police d'affichage du thème) ; temps écoulé en grands chiffres (police des
tuiles), « Reste … · fini vers … » et temps restant à droite ; barre de
lecture **au-dessus** des tuiles ; tuiles Reprendre (plus large, avec le
chapitre en cours « Chapitre 3 · Le puits »), AUDIO, SOUS-TITRES, QUALITÉ
(nom en petites capitales, valeur en gros, détail dessous) ; onglets en
pastilles dans un bandeau ; chapitres en tuiles 120 × 68 dp, texte sur l'image.

**Panneaux Sous-titres et Qualité** : à la place de la rangée de l'onglet,
cartes de choix au style des cartes de pistes de la planche « Réglages audio »
du thème (blanche au focus, ✓ sur le choix en cours, grisée si illisible).

**Réglages audio** : Cinéma : nom du titre en surtitre, « AUDIO » en grand, la
pièce, puis « SON CONSEILLÉ », « PISTE AUDIO », l'ampli, en sections à
intitulé en petites capitales. Rail : colonne de gauche (bouton « ‹ Menu
pause », titre, « Audio », pièce, carte Son conseillé), pistes et ampli à
droite. Mosaïque : tuile Son conseillé et tuile de la pièce (« 7.2.2
enceintes » en grands chiffres), puis les pistes et l'ampli en tuiles. Tous
les réglages d'ampli d'aujourd'hui restent, dans le même ordre.

**Cartes sur l'image** : Passer l'intro (Cinéma pastille blanche, Rail bouton
à coins arrondis avec pictogramme, Mosaïque tuile blanche) ; Épisode suivant
(Cinéma carte horizontale, titre de l'épisode en capitales, la série et le
code dessous ; Rail carte en colonne, image en haut avec le compte à rebours
sur son bord ; Mosaïque tuile avec le nombre de secondes en très grand) ;
« Passer en 1080p ? » reprend la carte Épisode suivant du thème ; note Trakt
(Cinéma carte centrée ; Rail avec l'affiche ; Mosaïque avec la note en très
grand « 4 sur 5 »).

**Précédemment dans** : surtitre gris clair, titre de l'épisode dans la police
d'affichage du thème, boutons inchangés.

## Laissé au constructeur

Tailles exactes à l'intérieur des repères ci-dessus, dégradés, pictogrammes
(ceux de `GlassIcons`), découpage des fichiers. Données à ajouter au besoin
(affiche et surtitre du titre en cours, nom de la pièce et enceintes) : à
prendre dans ce que l'appli reçoit déjà, sans changer le serveur.
