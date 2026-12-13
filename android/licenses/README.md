# Licences des polices embarquées

Les polices de `app/src/main/res/font/` sont des dérivés (une graisse
fixe, caractères latins seulement) fabriqués par `tools/build-fonts.sh` à
partir des polices variables publiées par Google Fonts. Toutes sont sous
licence **SIL Open Font License 1.1**, qui autorise de les embarquer et de
les modifier, à condition de joindre la licence : c'est l'objet de ce dossier.

| Police | Thème | Fichiers | Licence |
|---|---|---|---|
| Geist | Cinéma, Mosaïque (texte) | `geist_*.ttf` | [OFL-geist.txt](OFL-geist.txt) |
| Unbounded | Cinéma (grands titres) | `unbounded_medium.ttf` | [OFL-unbounded.txt](OFL-unbounded.txt) |
| DM Sans | Rail | `dmsans_*.ttf` | [OFL-dmsans.txt](OFL-dmsans.txt) |
| Bricolage Grotesque | Mosaïque (tuiles, titres) | `bricolage_*.ttf` | [OFL-bricolagegrotesque.txt](OFL-bricolagegrotesque.txt) |
| Playfair Display, italique | Mosaïque (grands titres) | `playfair_blackitalic.ttf` | [OFL-playfairdisplay.txt](OFL-playfairdisplay.txt) |

« Playfair Display » est un nom réservé par ses auteurs : un dérivé ne peut
pas le porter. Le fichier embarqué s'appelle donc « ArrMada Display » dans
ses métadonnées (le dessin est celui de Playfair Display Black Italic).

Le thème Classique utilise Roboto Condensed, fournie par Android.
