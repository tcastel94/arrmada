# ADR-024 : partager la médiathèque à des invités (comptes Jellyfin pilotés par ArrMada)

## Statut

**Accepté** le 09/12/2026. Conception détaillée :
[docs/superpowers/specs/2026-12-09-partage-invites-design.md](../superpowers/specs/2026-12-09-partage-invites-design.md).

## Contexte

Le propriétaire veut qu'un proche, hors de la maison, puisse **regarder**
tout ou partie de sa médiathèque depuis chez lui. Rien ne le permettait :

- ArrMada n'a qu'un compte administrateur (JWT) et des jetons d'appareil
  limités au réseau local ([ADR-002](002-security-architecture.md)). Il
  n'existe pas de rôle « invité » : quiconque est authentifié peut presque
  tout faire.
- La vidéo est déjà servie par Jellyfin (`/api/tv/stream`,
  [ADR-007](007-appli-android-native.md)), qui sait convertir en 1080p
  ([ADR-012](012-qualite-de-lecture.md)).

## Options étudiées

| Option | Verdict |
|---|---|
| **1. Compte invité Jellyfin, piloté par ArrMada** | ✅ **Retenue.** Seul Jellyfin est exposé : un produit fait pour le multi-utilisateur, avec ses comptes, ses droits et ses applis (TV, mobile, navigateur). ArrMada ne fait qu'orchestrer |
| 2. Lecteur web invité dans ArrMada (lien sans compte) | ❌ Il faudrait exposer ArrMada sur Internet, créer un rôle invité cloisonné sur toutes les routes, et écrire puis maintenir un lecteur web (pistes audio, sous-titres, reprise). Pas d'appli TV pour l'invité |
| 3. VPN (partage Tailscale) | ❌ Rien d'exposé, mais Tailscale ne s'installe pas sur la plupart des TV et c'est lourd pour un non-technicien |

Analogie infra : ArrMada est le script de provisioning des comptes, Jellyfin
le service publié derrière le reverse proxy. On ne donne jamais à un invité
un accès au bastion.

## Décision

### 1. Seul Jellyfin est publié, par le propriétaire

ArrMada n'installe ni reverse proxy, ni nom de domaine, ni certificat. Le
propriétaire publie Jellyfin en HTTPS et saisit son adresse dans *Réglages ›
Partages* (`https://` obligatoire). Le bouton **Tester** compare
l'identifiant du serveur vu à cette adresse (`/System/Info/Public`) à celui
du Jellyfin local. Le test part du serveur : sur une box sans « hairpin »
([ADR-011](011-adresse-des-services.md)) il peut échouer alors que l'adresse
marche de l'extérieur. C'est donc un avertissement, jamais un blocage.

**Aucune route d'ArrMada n'a besoin d'être joignable depuis Internet.**

### 2. Un invité = une ligne `guest_shares` + un compte Jellyfin

| Donnée | Rôle |
|---|---|
| `name` | nom affiché ; le renommer ne change pas l'identifiant de connexion |
| `jellyfin_user_id`, `jellyfin_username` | le compte créé |
| `libraries` | bibliothèques visibles ; liste vide = toute la médiathèque |
| `max_bitrate` | débit maximum hors de la maison (défaut 8 Mb/s) |
| `max_sessions` | appareils connectés en même temps (défaut 2) |
| `expires_at` | fin facultative de l'accès |
| `disabled` | suspension décidée à la main |

10 invités au plus. **Le mot de passe n'est pas stocké** : généré par
ArrMada (16 caractères faciles à dicter), rendu une seule fois avec un texte
d'invitation prêt à envoyer ; un bouton en régénère un.

ArrMada ne touche qu'aux comptes de cette table, jamais à un compte créé à la
main dans Jellyfin.

### 3. Une règle unique de droits

`guest_policy()` (dans `services/guest_shares.py`) est appliquée à chaque
création et à chaque modification :

- **fermé** : administration, suppression, téléchargement, conversion pour
  emport, TV en direct, chaînes, contrôle d'autres appareils, gestion des
  collections et des sous-titres, partage public, SyncPlay ;
- **ouvert** : la lecture, y compris convertie ; l'accès distant ;
- compte **masqué** de l'écran de connexion, bloqué après 5 échecs ;
- `IsDisabled` = suspendu à la main **ou** date de fin dépassée.

Une bibliothèque partagée puis retirée de Jellyfin sort de la liste sans
jamais faire retomber l'invité sur « toute la médiathèque » : il ne voit plus
rien, plutôt que tout.

### 4. Expiration

Une tâche planifiée (toutes les 15 minutes) coupe les invités dont la date
est passée. Repousser ou retirer la date d'un invité expiré le réactive tout
seul, sauf s'il est aussi suspendu à la main.

### 5. Pannes et écarts

| Situation | Comportement |
|---|---|
| Jellyfin éteint | la page s'affiche avec les invités de la base (état « inconnu ») et le message d'erreur |
| Compte bloqué par Jellyfin (5 mots de passe faux) | état « bloqué dans Jellyfin », bouton Débloquer (réapplique les droits) |
| Jellyfin répond autre chose que du JSON (proxy, page de maintenance) | traité comme une panne : message d'erreur, pas de plantage |
| Compte supprimé à la main dans Jellyfin | état « introuvable » ; il ne reste qu'à supprimer l'invité |
| Écriture en base en échec après la création du compte | le compte Jellyfin est supprimé (pas d'orphelin) |
| Suppression d'un invité, Jellyfin éteint | refusée : sinon le compte resterait actif sans plus apparaître dans ArrMada |
| Jellyfin antérieur à 10.10 | message « version trop ancienne » |

### 6. API

Toutes sous `require_admin` (refusées aux TV appairées) :
`GET /api/shares`, `PUT /api/shares/public-url`,
`POST /api/shares/public-url/test`, `POST /api/shares`,
`PATCH /api/shares/{id}`, `POST /api/shares/{id}/password`,
`DELETE /api/shares/{id}`.

### 7. Partage titre par titre (ajout)

Un invité a un **périmètre**, parmi trois exclusifs : toute la médiathèque
(`all`), des bibliothèques entières (`libraries`), ou une sélection de films
et de séries (`titles`). Conception détaillée :
[spec](../superpowers/specs/2026-12-09-partage-titres-design.md).

**Mécanisme : une étiquette Jellyfin par invité.** Jellyfin sait limiter un
compte aux éléments qui portent une étiquette (`AllowedTags`). Chaque invité
en mode `titles` a la sienne, `arrmada-invite-<identifiant du compte
Jellyfin>`, posée sur le film ou la série (jamais sur un épisode : ils
suivent leur série, y compris ceux à venir). Analogie infra : un groupe Unix
par invité, et un `chgrp` sur les seuls fichiers qu'il peut lire.

| Périmètre | `EnableAllFolders` | `EnabledFolders` | `AllowedTags` |
|---|---|---|---|
| `all` | vrai | vide | vide |
| `libraries` | faux | les bibliothèques | vide |
| `titles` | vrai | vide | `[étiquette de l'invité]` |

Règles qui évitent d'élargir un accès :

- `AllowedTags` est **toujours** écrit (vide hors mode `titles`) ; en mode
  `titles` il contient l'étiquette **même sélection vide** : l'invité ne voit
  alors rien, jamais tout.
- **Les droits d'abord, les étiquettes ensuite**, dans les deux sens (entrée
  et sortie du mode `titles`).
- La sélection est enregistrée sous forme `{type, id TMDB/TVDB, titre,
  année}` : l'identifiant interne de Jellyfin change quand un fichier est
  remplacé, pas celui-là. Un même titre en deux exemplaires (bibliothèque 4K)
  est étiqueté partout.
- ArrMada ne modifie d'une fiche Jellyfin que la présence de **sa** étiquette
  dans `Tags` ; les étiquettes du propriétaire et le reste sont renvoyés tels
  que lus.

**Mise en conformité rejouable** (`sync_share`, à la manière d'un `rsync`) :
elle compare la sélection voulue aux fiches réellement étiquetées et n'écrit
que les écarts. Elle tourne à chaque modification, et dans la passe des 15
minutes (`maintain`), qui rattrape un film remplacé par une meilleure version,
un titre choisi qui vient d'arriver, une étiquette effacée par une
actualisation, une écriture ratée. Un échec partiel n'annule pas
l'enregistrement : la réponse porte `sync: "pending"` et la passe suivante
termine. La passe périodique ne réécrit les droits que s'ils ont dérivé :
les réécrire à chaque fois rouvrirait un compte que Jellyfin a verrouillé
après 5 mots de passe faux.

**On mesure, on ne fait pas confiance.** Après chaque mise en conformité,
ArrMada demande à Jellyfin combien de films et séries le compte voit (requête
d'administration au nom de l'invité) et compare au nombre de fiches
étiquetées. S'il en voit **plus**, la restriction ne tient pas sur ce
Jellyfin : le compte est coupé aussitôt (`blocked_reason`, état « Bloqué par
sécurité ») jusqu'à ce que la mesure redevienne bonne, ou que le
propriétaire le repasse sur un autre périmètre. Une mesure impossible ne
conclut rien. Analogie infra : on ne relit pas la règle du pare-feu, on
teste le port depuis l'extérieur.

**« Partager avec… » sur la fiche d'un titre** (web app uniquement) : même
effet que la fenêtre des réglages, par la même route `PATCH`, sans code
serveur en plus. Seuls les invités en mode `titles` y sont cochables : cocher
un invité `all` ou `libraries` changerait son périmètre par effet de bord.

**Listes de titres réutilisables** (table `title_lists`, colonne
`guest_shares.lists`). Une liste est « vivante » (choix du propriétaire) :
les invités y sont abonnés, elle n'est pas copiée chez eux. Analogie infra :
un groupe, là où les titres propres sont les droits d'un utilisateur. Ce
qu'un invité en mode `titles` doit voir est l'**union** de ses titres propres
et des titres de ses listes (`wanted_keys`) ; l'étiquette reste **par
invité** : rien ne change côté Jellyfin ni dans la mesure. Modifier ou
supprimer une liste réétiquette aussitôt ses abonnés, sans réécrire leurs
droits ; un échec est rattrapé par la passe des 15 minutes. L'abonnement est
gardé quand l'invité change de périmètre, comme ses titres. 20 listes au
plus, 500 titres par liste. Écartée : la liste « modèle », copiée dans la
sélection de l'invité (plus simple, mais modifier la liste ne changerait
rien pour personne).

Limites : 500 titres propres par invité ; pas de choix par saison ou épisode.

## Ce qui a été vérifié sur Jellyfin, et ce qui ne l'a pas été

- **Vérifié dans le code source de Jellyfin** (UserController, branche
  master) : `POST /Users/New`, `GET /Users/{id}`,
  `POST /Users/{id}/Policy` (politique à renvoyer en entier), et la présence
  des champs de droits utilisés.
- **Non vérifié sur un serveur réel** (les tests tournent sur un faux
  Jellyfin) :
  - le changement de mot de passe : `POST /Users/Password?userId=`, avec
    repli sur l'ancien chemin `POST /Users/{id}/Password` ;
  - `MaxActiveSessions` compte les **appareils connectés**, pas les
    lectures : à la limite, Jellyfin refuse une nouvelle connexion ;
  - `RemoteClientBitrateLimit` ne vaut que pour les clients que Jellyfin
    voit comme distants : sans reverse proxy déclaré dans *Réseau › Proxys
    connus*, le plafond est ignoré sans erreur. La page l'affiche en
    avertissement quand aucun proxy n'est déclaré.

  - pour le partage titre par titre, **vérifié depuis dans le code source
    des versions 10.10.7 et 10.11.0** (après un premier essai réel où
    l'invité ne voyait rien) :
    - `GET /Items/{id}` ne rend une fiche qu'au nom d'un utilisateur : avec
      une clé API seule il répond 404. ArrMada lit donc les fiches au nom
      d'un compte administrateur actif (`userId`), retenu en mémoire ;
    - `AllowedTags` existe en 10.10 et filtre bien les listes (films et
      séries par leur étiquette, épisodes par celle de leur saison) ;
    - poser une étiquette sur une série la recopie sur ses saisons et
      épisodes existants ;
    - le comptage au nom de l'invité (`GET /Items?userId=…&limit=0`) est
      accepté avec une clé API.
  - reste non observé : une **saison ajoutée après** le partage d'une série
    reçoit-elle l'étiquette ? Sinon ses épisodes resteront invisibles de
    l'invité, et la passe périodique ne le voit pas (la série, elle, est
    déjà étiquetée) ; et si Jellyfin refuse le comptage pour un compte
    **désactivé**, un invité bloqué par sécurité ne se rouvrira pas tout
    seul (il faut le repasser sur un autre périmètre) ;
  - l'écriture d'une étiquette renvoie à Jellyfin la fiche entière telle que
    lue. À contrôler sur un film et une série après une première pose : les
    acteurs, le titre de tri, l'ordre d'affichage sont-ils intacts ? Avec les
    fichiers NFO activés, l'étiquette est aussi écrite dans le `.nfo`. Sur
    une grosse série, l'écriture peut dépasser les 10 secondes accordées :
    elle est alors rejouée à la passe suivante ;
  - la mesure ne compte que les films et les séries, pas les épisodes, et ne
    teste pas les accès directs par identifiant.

À valider à la première utilisation réelle.

Choix de prudence retenus après relecture : une étiquette qu'ArrMada ne
parvient pas à **retirer** laisse l'invité voir un titre qu'on vient de lui
ôter ; la mesure le détecte et coupe le compte jusqu'à ce que le retrait
passe. Une fiche que Jellyfin refuse de rendre n'est jamais comptée comme
traitée. Une réouverture qui échoue est retentée à chaque passe.

Limites connues, non traitées : au-delà de 10 000 films et séries, l'index
est tronqué ; une première sélection de plusieurs centaines de titres fait
autant d'écritures à la suite (l'enregistrement peut prendre du temps) ; un
compte verrouillé par Jellyfin puis bloqué par sécurité est rouvert quand le
blocage est levé.

## Conséquences

- ➕ ArrMada reste sur le réseau local ; la surface exposée est celle de
  Jellyfin, pas la nôtre.
- ➕ L'invité a de vraies applis (TV, mobile), la reprise, les sous-titres.
- ➕ Peu de code à maintenir : de l'orchestration, comme « Tout connecter ».
- ➖ Publier Jellyfin en HTTPS reste à la charge du propriétaire
  ([guide](../partage-invites.md)).
- ➖ Le plafond de débit est un garde-fou au mieux, pas une garantie.
- ➖ Au-delà du plafond, chaque lecture d'invité est une conversion sur le
  serveur : lourd sans carte graphique ni Quick Sync.
- ➖ Le partage titre par titre écrit des étiquettes `arrmada-invite-…` dans
  les fiches Jellyfin : visibles dans son éditeur de métadonnées, à ne pas
  retirer à la main (elles seraient reposées dans le quart d'heure).
- ➖ Un titre ajouté à une sélection peut mettre jusqu'à 15 minutes à
  apparaître chez l'invité s'il n'était pas encore dans Jellyfin.

## Plus tard

- Choix par saison ou par épisode.
- Abonner un invité à une liste depuis la fiche d'un film (« Partager
  avec… » ne gère que les titres propres).
- Suivi de ce que regardent les invités dans l'activité d'ArrMada.
