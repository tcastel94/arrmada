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

À valider à la première utilisation réelle.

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
- ➖ Partage par bibliothèque seulement.

## Plus tard

- **Partage titre par titre** : Jellyfin sait limiter un compte aux éléments
  portant une étiquette (`AllowedTags`) ; ArrMada poserait l'étiquette depuis
  la fiche d'un film. À étudier à part (héritage série → épisodes).
- Suivi de ce que regardent les invités dans l'activité d'ArrMada.
