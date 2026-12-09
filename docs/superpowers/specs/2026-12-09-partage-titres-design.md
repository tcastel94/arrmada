# Partage titre par titre

Date : 09/12/2026. Statut : **à valider**. Prolonge l'[ADR-024](../../adr/024-partage-invites.md)
(point « Plus tard »).

## Intention

Aujourd'hui un invité voit toute la médiathèque ou des bibliothèques
entières. Le propriétaire veut pouvoir ne montrer à un invité **que les
films et séries qu'il choisit**, par exemple quelques films de famille à sa
grand-mère, sans lui ouvrir tout le reste.

## Buts

- Un invité a désormais trois périmètres possibles : **toute la
  médiathèque**, **certaines bibliothèques**, ou **une sélection de titres**.
- La sélection est **propre à chaque invité** (choix du propriétaire) et se
  gère depuis sa ligne dans *Réglages › Partages* : chercher un titre de la
  médiathèque, l'ajouter, le retirer.
- Une série sélectionnée donne accès à **toutes ses saisons et épisodes**, y
  compris ceux qui arriveront plus tard.
- La sélection tient dans le temps : un film remplacé par une meilleure
  version, ou une analyse de bibliothèque Jellyfin, ne fait pas disparaître
  le titre chez l'invité.

## Hors périmètre

- Listes réutilisables entre plusieurs invités (écarté par le propriétaire).
- Sélection d'une saison ou d'un épisode isolé.
- Bouton « Partager avec… » sur la fiche d'un film (voir « Plus tard »).
- Musique, vidéos hors médiathèque, séries maison.

## À éviter absolument

- Qu'un invité en mode « sélection » voie un titre qui n'a **jamais** été
  dans sa sélection, même un court instant, même si une étape échoue. (Un
  titre qu'on vient de retirer peut rester visible quelques minutes si
  Jellyfin ne répond pas : c'est un retard, signalé, pas un élargissement.)
- Qu'une sélection vide, ou un titre introuvable dans Jellyfin, fasse
  retomber l'invité sur « toute la médiathèque ».
- Qu'ArrMada modifie dans Jellyfin autre chose que **ses propres
  étiquettes** : les étiquettes posées à la main par le propriétaire, les
  titres, les résumés restent intacts.

## Contraintes (état du projet)

- Tout l'existant de l'ADR-024 : table `guest_shares`, règle unique
  `guest_policy()`, client `jellyfin_users.py`, tâche planifiée toutes les
  15 minutes, page `settings/partages`, tests sur faux Jellyfin.
- Un titre de la médiathèque est identifié par son type et un identifiant
  public : TMDB pour un film, TVDB pour une série (champ `tmdb_id` de
  `/api/media`, qui porte le TVDB pour une série). `services/jellyfin.py`
  retrouve déjà un film (`_movie_index`, par TMDB) et une série
  (`_series_index`, par TVDB) dans Jellyfin.
- Colonnes ajoutées à une table existante : liste `_ADDED_COLUMNS` de
  `backend/app/database.py` (pas d'Alembic).
- Vérifié dans le code source de Jellyfin (branche master) :
  - `POST /Items/{itemId}` modifie un élément ; il attend l'élément
    **entier** (lire, modifier, renvoyer), sinon les champs absents sont
    vidés ;
  - un compte avec `AllowedTags` ne voit un élément que s'il porte une de
    ces étiquettes, **ou si sa série la porte**, ou s'il est sous un dossier
    qui la porte. Les épisodes suivent donc leur série.
- Non vérifiable ici (pas de vrai Jellyfin) : le même comportement sur
  Jellyfin 10.10, où le filtrage est fait autrement. À valider à la première
  utilisation.

## Approches étudiées

| Approche | Verdict |
|---|---|
| **1. Étiquette Jellyfin par invité + `AllowedTags`** | ✅ **Retenue** (choix de l'auteur ; le propriétaire a laissé le « comment »). Mécanisme natif, les épisodes suivent la série, rien à maintenir côté lecture |
| 2. Une bibliothèque Jellyfin par invité, faite de liens symboliques vers les fichiers choisis | ❌ ArrMada devrait écrire sur le disque du NAS, gérer les chemins vus par chaque conteneur, et Jellyfin réanalyserait tout en double |
| 3. Une collection Jellyfin par invité | ❌ Une collection regroupe des titres mais ne restreint pas ce qu'un compte voit |

## Conception

### 1. Donnée

Deux colonnes ajoutées à `guest_shares` :

| Colonne | Rôle |
|---|---|
| `scope` | `all`, `libraries` ou `titles`. Absente (invités existants) : déduite, `libraries` si la liste de bibliothèques est non vide, sinon `all` |
| `titles` | JSON : liste de `{"type": "movie"\|"series", "id": <TMDB ou TVDB>, "title", "year"}` |

500 titres au plus par invité. Le titre et l'année sont gardés pour afficher
la sélection même si le titre a quitté la médiathèque.

En mode `titles`, la liste `libraries` est ignorée ; en mode `libraries`, la
liste `titles` est conservée mais inactive (on peut revenir en arrière sans
tout ressaisir).

### 2. L'étiquette

Chaque invité a une étiquette Jellyfin qui lui est propre :
`arrmada-invite-<identifiant du compte Jellyfin>`. On prend l'identifiant du
compte Jellyfin, unique à vie, et non le numéro de la ligne : SQLite réutilise
un numéro libéré, et un nouvel invité hériterait des étiquettes oubliées d'un
ancien. Elle est posée sur le **film** ou la
**série** (jamais sur les épisodes).

Règle de droits (`guest_policy`) :

| Périmètre | `EnableAllFolders` | `EnabledFolders` | `AllowedTags` |
|---|---|---|---|
| `all` | vrai | vide | **vide** |
| `libraries` | faux | les bibliothèques | **vide** |
| `titles` | vrai | vide | `[étiquette de l'invité]` |

`AllowedTags` est toujours écrit, y compris vide : passer de « sélection » à
« bibliothèques » doit effacer la restriction, et inversement.

En mode `titles`, `AllowedTags` contient toujours l'étiquette, même si la
sélection est vide ou qu'aucun titre n'est encore étiqueté : l'invité ne
voit alors rien, jamais tout.

### 3. Mise en conformité (« réconciliation »)

Une fonction unique compare, pour un invité, ce qui **doit** porter son
étiquette (sa sélection, traduite en éléments Jellyfin) à ce qui la porte
**réellement**, puis ajoute et retire. Analogie infra : comme un `rsync` ou
un Ansible, on décrit l'état voulu et on rejoue sans risque.

Elle tourne :

- à chaque modification de l'invité (périmètre ou sélection) ;
- dans la tâche planifiée existante (toutes les 15 minutes), pour tous les
  invités en mode `titles` : c'est elle qui rattrape un film remplacé par
  une meilleure version (nouvel élément Jellyfin, sans étiquette), un titre
  sélectionné qui vient d'être téléchargé, ou une étiquette effacée par une
  actualisation des métadonnées.

Ordre des opérations, pour ne jamais élargir l'accès :

- passage **vers** `titles` : la règle de droits (`AllowedTags`) est
  appliquée **avant** de poser les étiquettes ;
- **sortie** du mode `titles`, ou suppression de l'invité : les étiquettes
  sont retirées après le changement de droits ; un échec à ce stade ne donne
  aucun accès en trop (une étiquette orpheline n'ouvre rien), il est
  rattrapé à la passe suivante ou ignoré à la suppression.

Si un même titre existe en plusieurs exemplaires dans Jellyfin (bibliothèque
4K à part, doublon), tous sont étiquetés.

**Échec partiel.** La sélection enregistrée est l'état voulu : elle est
sauvée même si Jellyfin n'a pas tout appliqué. La réponse le dit
(`sync: "pending"`), la page affiche « Jellyfin n'a pas tout appliqué :
nouvel essai automatique dans le quart d'heure », et la tâche planifiée
rattrape. Refuser l'enregistrement ne retirerait pas davantage l'accès.

Un titre sélectionné mais absent de Jellyfin (pas encore téléchargé, ou
Jellyfin ne l'a pas encore analysé) reste dans la sélection, marqué « pas
encore disponible ».

La modification d'un élément Jellyfin n'ajoute ou ne retire que l'étiquette
d'ArrMada dans sa liste `Tags` ; tout le reste de l'élément est renvoyé tel
que lu.

### 4. Vérification de ce que l'invité voit vraiment

Le filtrage par étiquette n'a été vérifié que dans le code de la version
courante de Jellyfin. Plutôt que de s'y fier, ArrMada **mesure** : après
chaque mise en conformité, il demande à Jellyfin combien de films et de
séries ce compte voit (requête faite avec la clé d'administration au nom de
l'invité) et compare au nombre d'éléments étiquetés.

- S'il en voit **plus** que sa sélection, la restriction ne fonctionne pas
  sur cette version : le compte est **coupé aussitôt**, l'invité passe dans
  l'état « bloqué par sécurité » avec l'explication, et le reste tant que la
  mesure n'est pas redevenue bonne (nouvelle colonne `blocked_reason`, prise
  en compte par `guest_policy`).
- Si la mesure elle-même échoue (Jellyfin éteint, route refusée), on ne
  conclut rien : nouvel essai à la passe suivante.

Analogie infra : on ne fait pas confiance à la règle de pare-feu, on teste
le port depuis l'extérieur.

### 5. API (sous `require_admin`)

- `PATCH /api/shares/{id}` accepte `scope` et `titles` (liste complète, qui
  remplace l'ancienne). Validation : type `movie` ou `series`, identifiant
  entier positif, pas de doublon, 500 au plus. Les titres ne sont pas
  obligés d'exister dans la médiathèque au moment de l'enregistrement.
- `POST /api/shares` accepte `scope` ; un invité créé en mode `titles`
  démarre avec une sélection vide (il ne voit rien tant qu'on n'a rien
  choisi).
- `GET /api/shares` rend, par invité, `scope`, `titles` et, pour chaque
  titre, `available` (présent dans Jellyfin et étiqueté, `null` si Jellyfin
  ne répond pas), ainsi que `blocked_reason`.
- `scope: "libraries"` avec une liste vide est refusé (422).
- La recherche de titres dans l'interface utilise `/api/media` existant
  (`search`, `type`).

### 6. Interface

Formulaire de l'invité : « Ce que l'invité peut regarder » devient trois
choix exclusifs.

```
Ce que l'invité peut regarder
(•) Toute la médiathèque
( ) Certaines bibliothèques      [ ] Films  [ ] Séries
( ) Une sélection de titres      → se choisit après l'enregistrement
```

Ligne de l'invité : « Sélection : 12 titres » à la place des bibliothèques,
et un bouton **Choisir les titres** qui ouvre :

```
Titres de Mamie                                   12 sélectionnés
[ Rechercher un film ou une série…              ]

Sélection
  ✓ Le Roi lion (1994)                  film            [Retirer]
  ✓ Les Aventures de Tintin (1991)      série           [Retirer]
  ⏳ Vice-versa 2 (2024)                 pas encore disponible  [Retirer]

Résultats pour « roi »
  + Le Roi lion (2019)                  film            [Ajouter]
                                                    [Enregistrer]
```

Rien n'est envoyé avant « Enregistrer ». Un invité en mode sélection sans
aucun titre affiche un avertissement : « Aucun titre choisi : cet invité ne
voit rien pour l'instant. »

### 7. Documentation et tests

- ADR-024 complété (section « Partage titre par titre »), guide
  `docs/partage-invites.md`, `CHANGELOG.md`.
- Tests serveur sur le faux Jellyfin (étendu : éléments, étiquettes,
  modification d'élément) : droits par périmètre, réconciliation (ajout,
  retrait, élément remplacé, titre absent), ordre des opérations lors des
  changements de périmètre, étiquettes du propriétaire intactes, sélection
  vide, suppression de l'invité, Jellyfin éteint, échec partiel, doublon
  d'un titre, mesure qui révèle une fuite (compte coupé) puis qui redevient
  bonne.
- Tests navigateur : choisir le mode sélection, ajouter et retirer un titre,
  avertissement de sélection vide.

## Décisions du propriétaire

- Ajouter le partage titre par titre.
- **Une sélection par invité**, pas de listes réutilisables.

## Choix faits par l'auteur du document (à corriger si besoin)

- Étiquette Jellyfin par invité + `AllowedTags` (approche 1).
- Trois périmètres exclusifs : on ne combine pas « des bibliothèques + des
  titres en plus ».
- Films et séries entières seulement ; pas de saison ni d'épisode isolé.
- 500 titres au plus par invité.
- La sélection se fait depuis la ligne de l'invité, pas depuis la fiche
  d'un film.
- Rattrapage automatique toutes les 15 minutes ; les invités suspendus ou
  expirés sont rattrapés aussi.
- Étiquette fondée sur l'identifiant du compte Jellyfin.
- Mesure de ce que l'invité voit, et coupure du compte si la restriction ne
  tient pas.
- Sélection enregistrée même si Jellyfin n'a pas tout appliqué, avec
  avertissement.

## Laissé au builder

- Découpage en fichiers (réconciliation dans `guest_shares.py` ou un module
  à part), noms des fonctions du client Jellyfin (lister les éléments
  portant une étiquette, lire et modifier un élément).
- Forme exacte de la fenêtre de sélection (pagination ou liste limitée des
  résultats), dans le style de la page existante.
- Éviter de relire tout l'index Jellyfin pour chaque invité à chaque passe.

## Plus tard

- Bouton « Partager avec… » sur la fiche d'un film ou d'une série.
- Copier la sélection d'un invité vers un autre.
