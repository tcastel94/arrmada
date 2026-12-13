# Partage de la médiathèque à des invités (lecture à distance)

Date : 09/12/2026. Statut : **à valider**.

## Intention

Le propriétaire veut qu'un proche, hors de la maison, puisse **regarder** tout
ou partie de sa médiathèque depuis chez lui, sans que cela ouvre ArrMada sur
Internet ni ne demande de compétence technique à l'invité.

## Buts

- Depuis la web app, créer un **invité** en moins d'une minute : un nom, les
  bibliothèques visibles, une date de fin facultative. ArrMada rend un texte
  prêt à envoyer (adresse, identifiant, mot de passe, où installer l'appli).
- L'invité regarde avec les **applis Jellyfin officielles** (TV, mobile,
  navigateur).
- Le propriétaire voit ses invités, modifie leurs droits, les suspend ou les
  supprime ; un invité expiré est coupé tout seul.
- Un invité ne sature pas la connexion de la maison : débit plafonné et
  nombre d'appareils connectés limité. C'est un **garde-fou au mieux**, pas
  une garantie : le plafond de débit dépend d'un réglage de Jellyfin
  (voir § 3).

## Hors périmètre

- ArrMada **n'installe ni ne configure** de reverse proxy, de nom de domaine
  ou de certificat. Le propriétaire fournit l'adresse publique de Jellyfin.
- Pas de lecteur vidéo dans ArrMada pour les invités, pas de rôle « invité »
  dans l'API ArrMada.
- Pas de partage titre par titre en première version (voir « Plus tard »).
- Pas de demandes de titres par les invités.

## À éviter absolument

- Qu'une route d'ArrMada doive être joignable depuis Internet pour que le
  partage fonctionne.
- Qu'un compte invité ait un droit d'administration, de suppression ou de
  téléchargement dans Jellyfin.
- Qu'un mot de passe d'invité soit stocké en clair ou réaffichable.
- Qu'ArrMada touche à un compte Jellyfin qu'il n'a pas créé.

## Contraintes (état du projet)

- Auth ArrMada : un compte admin (JWT) et des jetons d'appareil limités au
  LAN (`backend/app/api/deps.py`). `require_admin` protège les routes de
  gestion.
- Jellyfin est un service enregistré (`Service.type == "jellyfin"`), clé API
  chiffrée ; `services/jellyfin.py` fournit `get_config()` et
  `auth_header()` (`Authorization: MediaBrowser Token="…"`, seul format
  accepté partout depuis 10.10).
- Pas de migrations Alembic : `create_all` + liste de colonnes ajoutées dans
  `backend/app/database.py`.
- Tâches planifiées : APScheduler, un fichier par tâche avec `register()`
  (`backend/app/tasks/`).
- Tests : pytest, faux serveurs HTTP (`tests/fake_arr.py`), voir
  `test_jellyfin_segments.py` et `test_family_profiles.py`.
- Le projet est distribué à d'autres personnes : rien de propre à une
  installation, textes en français, explications pour non-informaticiens.
- La clé API ArrMada de Jellyfin a les droits d'administration (créée par
  `install.sh` via `/Auth/Keys`).

## Approches étudiées

| Approche | Verdict |
|---|---|
| **1. Compte invité Jellyfin piloté par ArrMada** | ✅ **Choisie par le propriétaire.** Seul Jellyfin est exposé, produit fait pour le multi-utilisateur ; ArrMada n'orchestre que la création et les droits |
| 2. Lecteur web invité dans ArrMada (lien sans compte) | ❌ Oblige à exposer ArrMada, à créer un rôle invité cloisonné partout et à maintenir un lecteur web ; pas d'appli TV pour l'invité |
| 3. VPN (partage Tailscale) | ❌ Rien d'exposé, mais inutilisable sur la plupart des TV et lourd pour un non-technicien |

## Conception

### 1. Réglage : adresse publique de Jellyfin

Un champ **« Adresse de Jellyfin depuis Internet »** (ex.
`https://films.exemple.fr`). Règles :

- `https://` obligatoire (refus de `http://`, avec l'explication).
- Bouton **Tester** : le serveur ArrMada appelle `GET {adresse}/System/Info/Public`
  et vérifie que l'identifiant de serveur est le même que celui du Jellyfin
  local. Le test part du serveur : sur certaines box il échoue alors que
  l'adresse marche de l'extérieur (hairpin, ADR-011). L'échec est donc un
  **avertissement**, pas un blocage.
- Sans adresse enregistrée, la page Partages affiche un guide court (ce
  qu'est un reverse proxy, ce qu'il faut ouvrir, lien vers la doc) et la
  création d'invité est désactivée.

Stockage : là où le builder le juge cohérent avec les réglages existants
(choix du builder).

### 2. Donnée : table `guest_shares`

| Colonne | Rôle |
|---|---|
| `id` | clé |
| `name` | nom affiché (« Mamie », 40 car. max) |
| `jellyfin_user_id` | identifiant du compte Jellyfin créé (unique) |
| `jellyfin_username` | identifiant de connexion |
| `libraries` | JSON : identifiants des bibliothèques visibles ; liste vide = toutes |
| `max_bitrate` | débit distant maximum, en bit/s (défaut 8 000 000) |
| `max_sessions` | appareils connectés en même temps (défaut 2) |
| `expires_at` | fin facultative (horodatage avec fuseau) |
| `disabled` | suspendu **à la main** uniquement ; l'expiration se déduit de `expires_at` |
| `created_at` | création |

Le mot de passe n'est **pas** stocké. 10 invités au plus.

### 3. Compte Jellyfin créé

Création par `POST /Users/New`, puis droits par `POST /Users/{id}/Policy` :

| Droit Jellyfin | Valeur |
|---|---|
| `IsAdministrator`, `EnableContentDeletion`, `EnableContentDownloading`, `EnableMediaConversion`, `EnableLiveTvManagement`, `EnableRemoteControlOfOtherUsers`, `EnableSharedDeviceControl` | `false` |
| `EnableAllFolders` / `EnabledFolders` | selon `libraries` |
| `RemoteClientBitrateLimit` | `max_bitrate` |
| `MaxActiveSessions` | `max_sessions` |
| `LoginAttemptsBeforeLockout` | 5 |
| `EnableRemoteAccess` | `true` |
| `IsDisabled` | reflète `disabled` |
| `IsHidden` | `true` (le compte n'apparaît pas sur l'écran de connexion) |

Le builder vérifie ces chemins et ces champs sur la version de Jellyfin
installée par `install.sh` avant d'écrire le code : la politique s'envoie en
entier (lire la politique courante, modifier, renvoyer), pas champ par champ.

Précisions :

- **`MaxActiveSessions` compte les appareils connectés, pas les lectures.**
  À la limite, Jellyfin refuse une nouvelle connexion. D'où le défaut à 2
  (téléphone + TV) et le libellé « appareils connectés en même temps » dans
  l'interface, jamais « lectures ».
- **`RemoteClientBitrateLimit` ne vaut que pour les clients que Jellyfin voit
  comme distants.** Derrière un reverse proxy non déclaré dans *Réseau ›
  Proxys connus*, tous les invités paraissent locaux et le plafond est
  ignoré sans erreur. ArrMada ne bloque pas la création pour autant : la
  page Partages l'explique dans un encart permanent, et la page de doc donne
  le réglage. Si le builder trouve un moyen fiable de lire ce réglage par
  l'API, il affiche un avertissement ciblé ; sinon l'encart suffit.
- À 8 Mb/s, tout fichier plus lourd est converti par le serveur. Sans carte
  graphique ou Quick Sync, une seule lecture d'invité peut charger la
  machine : l'encart le dit aussi.
- Versions : **Jellyfin 10.10 minimum**, comme le reste du code ; testé sur
  la version courante de l'image. En dessous, message « version trop
  ancienne ».
- Droits non listés ci-dessus (SyncPlay, gestion des sous-titres et des
  collections, TV en direct…) : valeur la plus restrictive.
- Renommer un invité ne change pas son identifiant de connexion.
- Identifiant : dérivé du nom (minuscules, sans accent), suffixé si déjà pris.
- Mot de passe : généré par ArrMada, 4 mots ou 16 caractères faciles à
  dicter, rendu **une seule fois** dans la réponse de création.
- Si la création réussit dans Jellyfin mais que l'écriture en base échoue, le
  compte Jellyfin est supprimé (pas de compte orphelin).

### 4. API (toutes sous `require_admin`)

| Route | Effet |
|---|---|
| `GET /api/shares` | réglage d'adresse, bibliothèques Jellyfin disponibles, invités avec leur état (actif, suspendu, expiré, **introuvable dans Jellyfin**) et dernière activité lue dans Jellyfin |
| `PUT /api/shares/public-url`, `POST /api/shares/public-url/test` | adresse publique |
| `POST /api/shares` | crée l'invité ; rend le mot de passe et le texte d'invitation |
| `PATCH /api/shares/{id}` | nom, bibliothèques, débit, appareils, expiration, suspension |
| `POST /api/shares/{id}/password` | nouveau mot de passe, rendu une fois |
| `DELETE /api/shares/{id}` | supprime le compte Jellyfin puis la ligne |

Erreurs en français et actionnables (Jellyfin injoignable, clé sans droit
d'administration, version trop ancienne). Un compte déjà supprimé dans
Jellyfin n'empêche pas de supprimer l'invité.

### 5. Expiration

Règle unique : `IsDisabled` dans Jellyfin = `disabled` **ou** `expires_at`
dépassé. Elle est appliquée à chaque modification de l'invité et par une
tâche planifiée (toutes les 15 minutes). Conséquences :

- un invité expiré est coupé au plus tard 15 minutes après l'échéance ;
- repousser ou retirer la date d'un invité expiré le **réactive tout seul**,
  sauf s'il était aussi suspendu à la main ;
- Jellyfin injoignable : nouvel essai au passage suivant.

États affichés : *actif*, *suspendu* (à la main), *expiré*, *introuvable
dans Jellyfin*. La limite de 10 compte tous les invités, quel que soit
leur état.

### 6. Interface : Réglages › Partages

Même facture que *Réglages › Profils famille*.

```
Partages                                         [+ Inviter quelqu'un]
Adresse depuis Internet : https://films.exemple.fr   ✓ joignable  [Modifier]

Mamie        Films, Séries      8 Mb/s · 2 appareils vue hier        [···]
Paul         Films              8 Mb/s · 2 appareils expire le 15/01 [···]
Léa          Films, Séries      suspendu                             [···]
```

Après création, une fenêtre affiche le texte à envoyer avec un bouton
**Copier**, et rappelle que le mot de passe ne sera plus affiché :

```
Salut ! Pour regarder mes films :
1. Installe l'appli « Jellyfin » sur ta TV ou ton téléphone.
2. Serveur : https://films.exemple.fr
3. Identifiant : mamie — Mot de passe : tulipe-canard-vingt-orage
```

La page rappelle en une ligne la limite d'usage : partage destiné aux
proches, la diffusion d'œuvres protégées hors du foyer n'est pas couverte
par la copie privée.

### 7. Documentation

- **ADR-024** qui reprend ce document (format des ADR existants).
- Une page de doc « Ouvrir Jellyfin sur Internet » : reverse proxy HTTPS,
  ne publier **que** Jellyfin (jamais le port d'ArrMada), réglages Jellyfin
  conseillés (réseau › adresses de proxy connues, débit distant), piège du
  hairpin.
- `CHANGELOG.md`.

### 8. Tests

Faux Jellyfin (comme `test_jellyfin_segments.py`) couvrant : création avec la
politique attendue, refus sans adresse publique ou en `http://`, limite de 10,
compensation si la base échoue, modification, mot de passe régénéré,
suppression avec compte déjà absent, expiration par la tâche, routes
refusées à un jeton d'appareil.

## Décisions du propriétaire

- La personne doit pouvoir **regarder depuis chez elle**.
- Approche 1 (compte invité Jellyfin piloté par ArrMada).

## Choix faits par l'auteur du document (à corriger si besoin)

- Partage **par bibliothèque** en première version.
- ArrMada ne gère pas le reverse proxy ; l'adresse publique est saisie.
- Défauts : 8 Mb/s, 2 appareils connectés, pas d'expiration, 10 invités au plus.
- Le plafond de débit est un garde-fou au mieux (encart + doc), pas un blocage.
- Repousser la date d'un invité expiré le réactive tout seul.
- Jellyfin 10.10 minimum.
- Mot de passe généré, montré une fois, jamais stocké.
- Compte invité masqué de l'écran de connexion Jellyfin.

## Laissé au builder

- Emplacement du réglage d'adresse publique.
- Forme exacte du mot de passe généré et de l'identifiant.
- Découpage des fichiers (service `guest_shares.py`, routeur `shares.py`,
  tâche, page `settings/partages`), sur le modèle des profils famille.

## Plus tard

- **Partage titre par titre** : Jellyfin sait limiter un compte aux éléments
  portant une étiquette (`AllowedTags`). ArrMada poserait l'étiquette depuis
  la fiche d'un film. À étudier à part (héritage série → épisodes).
- Suivi de ce que regardent les invités dans l'activité d'ArrMada.
