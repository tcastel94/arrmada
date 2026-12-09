# Partage titre par titre — plan d'implémentation

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** un invité peut être limité à une sélection de films et de séries, choisie depuis sa ligne dans *Réglages › Partages*.

**Architecture:** chaque invité a une étiquette Jellyfin (`arrmada-invite-<id du compte Jellyfin>`) ; son compte reçoit `AllowedTags=[étiquette]`. Une mise en conformité rejouable pose et retire l'étiquette sur les films et séries de la sélection, à chaque modification et toutes les 15 minutes. Après chaque passe, ArrMada mesure ce que le compte voit réellement et le coupe si la restriction ne tient pas.

**Tech Stack:** celle de l'ADR-024 (FastAPI, SQLAlchemy async, httpx, APScheduler, pytest sur faux Jellyfin ; Next.js 14, TanStack Query, Playwright).

**Spec:** `docs/superpowers/specs/2026-12-09-partage-titres-design.md`

## Global Constraints

- Toutes les contraintes du plan `2026-12-09-partage-invites.md` restent valables (routes sous `require_admin`, Jellyfin 10.10 minimum, messages en français, ruff 0.17.0, pas d'Alembic).
- Étiquette : `arrmada-invite-<jellyfin_user_id>`, posée sur le film ou la série, jamais sur un épisode.
- `AllowedTags` est **toujours** écrit par `guest_policy` (liste vide hors mode `titles`).
- En mode `titles`, `AllowedTags` contient toujours l'étiquette, même sélection vide.
- La règle de droits est appliquée **avant** toute pose ou tout retrait d'étiquette.
- ArrMada ne modifie d'un élément Jellyfin que la présence de sa propre étiquette dans `Tags`.
- 500 titres au plus par invité ; périmètres `all`, `libraries`, `titles`, exclusifs.
- Rétro-compatibilité : un appel sans `scope` se comporte comme avant (bibliothèques non vides → `libraries`, sinon `all`).

## Review Focus

1. **Étiquettes posées à la main par le propriétaire** sur un film : intactes après ajout puis retrait de l'étiquette d'ArrMada. (Tâche 1)
2. **Film remplacé** (nouvel élément Jellyfin, même TMDB, sans étiquette) : réétiqueté à la passe suivante, l'ancien n'existe plus. (Tâche 3)
3. **Même titre en double** dans Jellyfin (bibliothèque 4K) : tous les exemplaires étiquetés, et la mesure n'y voit pas une fuite. (Tâche 3)
4. **Invité existant** (ligne créée avant ces colonnes, `scope` nul) : périmètre déduit, droits inchangés, `AllowedTags` vide. (Tâche 2)
5. **La mesure échoue** (Jellyfin refuse la requête) : aucun blocage, aucune exception ; **la mesure révèle une fuite** : compte coupé, puis rouvert quand elle redevient bonne. (Tâche 3)

---

### Task 1 : client Jellyfin — éléments, étiquettes, mesure

**Files:** Modify `backend/app/services/jellyfin_users.py` ; Test `backend/tests/test_api/test_guest_shares.py` (faux Jellyfin étendu).

**Interfaces (Produces, toutes `async`) :**
- `list_media_items(base, key) -> list[dict]` : un appel `GET /Items?recursive=true&includeItemTypes=Movie,Series&fields=ProviderIds,Tags&limit=10000` → `[{"id", "type": "movie"|"series", "provider_id": str (TMDB d'un film, TVDB d'une série, "" si absent), "tags": list[str]}]`.
- `set_item_tag(base, key, item_id, tag, present: bool) -> bool` : lit `GET /Items/{id}`, n'ajoute ou ne retire que `tag` dans `Tags`, renvoie l'élément entier par `POST /Items/{id}`. Aucun `POST` si l'état est déjà le bon. `False` si l'élément n'existe plus (404).
- `visible_media_count(base, key, user_id) -> int` : `GET /Items?userId=…&recursive=true&includeItemTypes=Movie,Series&limit=0` → `TotalRecordCount`.

- [ ] **Step 1 : étendre le faux Jellyfin** — `JF["items"]` : `{"mov-dune": {"Id","Type":"Movie","Name","Overview","ProviderIds":{"Tmdb":"438631"},"Tags":["famille"]}, "mov-up": … Tmdb 14160, "ser-expanse": {"Type":"Series","ProviderIds":{"Tvdb":"280619"},"Tags":[]}}` ; `JF["item_posts"]` compteur. Routes : `GET /Items` (liste, ou, avec `userId`, `TotalRecordCount` = éléments visibles selon la politique du compte : tous si `AllowedTags` vide, sinon ceux qui portent une étiquette autorisée ; `JF["leak"]=True` simule un Jellyfin qui ignore `AllowedTags`), `GET /Items/{id}`, `POST /Items/{id}` (remplace l'élément entier par le corps reçu).
- [ ] **Step 2 : tests qui échouent**

```python
async def test_client_lists_media_items(fake_jf):
    items = {i["id"]: i for i in await ju.list_media_items(JF_URL, "j-key")}
    assert items["mov-dune"] == {"id": "mov-dune", "type": "movie", "provider_id": "438631", "tags": ["famille"]}
    assert items["ser-expanse"]["type"] == "series" and items["ser-expanse"]["provider_id"] == "280619"

async def test_client_tag_keeps_owner_tags_and_other_fields(fake_jf):      # Review Focus 1
    assert await ju.set_item_tag(JF_URL, "j-key", "mov-dune", "arrmada-invite-u-1", True) is True
    assert JF["items"]["mov-dune"]["Tags"] == ["famille", "arrmada-invite-u-1"]
    assert JF["items"]["mov-dune"]["Overview"] == "Arrakis."
    posts = JF["item_posts"]
    await ju.set_item_tag(JF_URL, "j-key", "mov-dune", "arrmada-invite-u-1", True)
    assert JF["item_posts"] == posts                                         # déjà posé : rien à écrire
    await ju.set_item_tag(JF_URL, "j-key", "mov-dune", "arrmada-invite-u-1", False)
    assert JF["items"]["mov-dune"]["Tags"] == ["famille"]
    assert await ju.set_item_tag(JF_URL, "j-key", "inconnu", "x", True) is False

async def test_client_visible_media_count(fake_jf):
    uid = await ju.create_user(JF_URL, "j-key", "paul", "pw")
    assert await ju.visible_media_count(JF_URL, "j-key", uid) == 3
    await ju.set_policy(JF_URL, "j-key", uid, {"AllowedTags": ["famille"]})
    assert await ju.visible_media_count(JF_URL, "j-key", uid) == 1
```

- [ ] **Step 3 : implémenter, tests verts, ruff, commit** — `Partages : client Jellyfin pour les étiquettes et la mesure de visibilité`.

---

### Task 2 : périmètre et sélection (données, droits, validation)

**Files:** Modify `backend/app/models/guest_share.py`, `backend/app/database.py` (`_ADDED_COLUMNS` : `("guest_shares","scope","VARCHAR(20)")`, `("guest_shares","titles","JSON")`, `("guest_shares","blocked_reason","VARCHAR(300)")`), `backend/app/services/guest_shares.py` ; Test idem.

**Interfaces (Produces) :**
- Colonnes `scope: str | None`, `titles: list | None`, `blocked_reason: str | None`.
- `SCOPES = ("all", "libraries", "titles")`, `MAX_TITLES = 500`.
- `share_scope(share) -> str` : `share.scope` si valide, sinon `libraries` si `share.libraries` non vide, sinon `all`.
- `share_tag(share) -> str` : `f"arrmada-invite-{share.jellyfin_user_id}"`.
- `guest_policy(share, known_library_ids)` : selon le tableau de la spec § 2 ; `AllowedTags` toujours présent ; `IsDisabled` vrai aussi si `blocked_reason`.
- `_clean` accepte `scope` (hors `SCOPES` → 422) et `titles` : liste de `{"type": "movie"|"series", "id": int > 0, "title": str ≤ 200, "year": int | None}` ; doublon `(type, id)` → 422 ; plus de 500 → 422. `scope="libraries"` avec bibliothèques vides (après fusion avec l'existant) → 422 « Coche au moins une bibliothèque. »
- Sans `scope` dans la demande : si `libraries` est fourni, `scope` devient `libraries` (non vide) ou `all` (vide), comme avant.
- `_public` ajoute `scope`, `titles` (avec `available: bool | None`, toujours `None` à cette tâche), `blocked_reason` ; `_state` : `missing`, `suspended`, `expired`, **`blocked`** (si `blocked_reason`), `locked`, `active`.

- [ ] **Step 1 : tests qui échouent**

```python
async def test_titles_scope_restricts_by_tag(client, fake_jf):
    await _ready(client, fake_jf)
    share = (await _invite(client, fake_jf, scope="titles"))["share"]
    assert share["scope"] == "titles" and share["titles"] == []
    p = _jf_user("paul")["Policy"]
    assert p["AllowedTags"] == ["arrmada-invite-u-1"] and p["EnableAllFolders"] is True   # sélection vide : ne voit rien

async def test_leaving_titles_scope_clears_allowed_tags(client, fake_jf):
    # créé en titles ; PATCH {"scope": "libraries", "libraries": ["lib-movies"]} → AllowedTags == [], EnabledFolders == ["lib-movies"]
    # PATCH {"scope": "all"} → AllowedTags == [], EnableAllFolders True

async def test_scope_is_deduced_for_existing_guests(client, fake_jf):        # Review Focus 4
    # invité créé sans scope avec libraries=["lib-movies"] ; scope mis à NULL en base ;
    # GET → scope "libraries" ; PATCH {"max_sessions": 3} → EnabledFolders inchangé, AllowedTags == []
    # invité sans bibliothèque et scope NULL → "all"

async def test_titles_validation(client, fake_jf):
    # 422 : scope "tout", titles pas une liste, type "episode", id 0, id "x", doublon, 501 titres,
    #       scope "libraries" sans bibliothèque
    # 200 : titles avec un titre absent de la médiathèque (accepté)

async def test_titles_are_kept_when_scope_changes(client, fake_jf):
    # titles enregistrés, passage à "all", retour à "titles" → la sélection est toujours là

def test_blocked_reason_disables_the_account():
    share = GuestShare(jellyfin_user_id="u-1", libraries=[], blocked_reason="fuite", disabled=False, max_bitrate=1, max_sessions=1)
    assert gs.guest_policy(share, set())["IsDisabled"] is True
```

- [ ] **Step 2 : implémenter ; tous les tests existants des partages restent verts (rétro-compatibilité) ; ruff ; commit** — `Partages : périmètre « sélection de titres » (données, droits, validation)`.

---

### Task 3 : mise en conformité, mesure, tâche planifiée

**Files:** Modify `backend/app/services/guest_shares.py`, `backend/app/tasks/guest_shares_task.py` ; Test idem.

**Interfaces :**
- Consumes : Task 1 et Task 2.
- Produces :
  - `async sync_share(share, base, key, known_library_ids, items) -> bool` (vrai = tout appliqué). Séquence : (1) `set_policy(guest_policy)` ; (2) éléments voulus = ceux de `items` dont `(type, provider_id)` est dans la sélection si périmètre `titles`, sinon aucun ; étiquette ajoutée aux voulus qui ne l'ont pas, retirée des autres qui l'ont ; une erreur sur un élément n'arrête pas les autres et rend `False` ; (3) en mode `titles` : `visible_media_count` comparé au nombre d'éléments qui portent l'étiquette à l'issue de (2). Plus grand → `share.blocked_reason = "Jellyfin montre à cet invité plus de titres que sa sélection : son compte est coupé par sécurité."` puis `set_policy` ; sinon `blocked_reason = None` (et `set_policy` s'il était bloqué). Mesure en erreur → rien ne change. Hors mode `titles` : `blocked_reason = None`.
  - `update` et `create` appellent `sync_share` et ajoutent `"sync": "ok" | "pending"` à leur réponse (dans `share` pour `create`). La ligne est enregistrée même si `pending`. Un compte absent de Jellyfin reste un 409 sans rien enregistrer.
  - `delete` : après `delete_user`, retrait de l'étiquette sur tous les éléments qui la portent, erreurs ignorées.
  - `overview` : `available` par titre (vrai si un élément correspondant porte l'étiquette ; `None` si Jellyfin ne répond pas). `list_media_items` n'est appelé que si au moins un invité est en mode `titles`.
  - `async maintain(db) -> dict` → `{"expired": int, "synced": int, "pending": int}` : `enforce_expiry`, puis `sync_share` pour chaque invité en mode `titles` (suspendus et expirés compris), avec **un seul** `list_media_items` et **un seul** `list_libraries` pour la passe. Aucun appel à Jellyfin si rien à faire. Ne lève jamais.
  - `guest_shares_task._tick` appelle `maintain`.

- [ ] **Step 1 : tests qui échouent**

```python
DUNE = {"type": "movie", "id": 438631, "title": "Dune", "year": 2021}
EXPANSE = {"type": "series", "id": 280619, "title": "The Expanse", "year": 2015}
ABSENT = {"type": "movie", "id": 999, "title": "Pas encore là", "year": 2027}

async def test_selecting_titles_tags_them_in_jellyfin(client, fake_jf):
    # invité titles ; PATCH {"titles": [DUNE, EXPANSE, ABSENT]} → 200, sync "ok"
    # Tags de mov-dune == ["famille", "arrmada-invite-u-1"] ; ser-expanse étiquetée ; mov-up non
    # GET : available True, True, False ; visible_media_count(u-1) == 2

async def test_removing_a_title_untags_it(client, fake_jf)       # PATCH titles [EXPANSE] → mov-dune == ["famille"]
async def test_policy_is_applied_before_tags(client, fake_jf):
    # invité "all" ; journal JF["log"] des écritures ; PATCH {"scope":"titles","titles":[DUNE]}
    # → la première écriture est la politique (AllowedTags), les étiquettes viennent après
async def test_leaving_titles_scope_removes_tags(client, fake_jf) # PATCH scope "all" → plus aucune étiquette arrmada-invite-u-1, sélection gardée en base
async def test_delete_guest_removes_its_tags(client, fake_jf)
async def test_replaced_movie_is_retagged_by_maintenance(client, fake_jf):   # Review Focus 2
    # mov-dune supprimé, mov-dune-2 (même Tmdb, sans étiquette) ajouté ; maintain() → mov-dune-2 étiqueté
async def test_duplicate_title_is_tagged_everywhere(client, fake_jf):        # Review Focus 3
    # mov-dune-4k même Tmdb ; PATCH titles [DUNE] → les deux étiquetés, state "active" (pas bloqué)
async def test_title_downloaded_later_becomes_available(client, fake_jf)     # ABSENT sélectionné ; l'élément apparaît ; maintain() → available True
async def test_partial_failure_is_saved_and_reported(client, fake_jf):
    # JF["fail_item_posts"] = {"mov-dune"} (500 sur ce POST) ; PATCH titles [DUNE, EXPANSE] → 200, sync "pending",
    # sélection enregistrée, ser-expanse étiquetée ; échec levé ; maintain() → mov-dune étiqueté, pending 0
async def test_leak_blocks_the_account_then_reopens(client, fake_jf):        # Review Focus 5
    # JF["leak"] = True ; PATCH titles [DUNE] → state "blocked", blocked_reason non vide, IsDisabled True
    # JF["leak"] = False ; maintain() → state "active", IsDisabled False, blocked_reason None
async def test_failed_measure_blocks_nothing(client, fake_jf):               # Review Focus 5
    # JF["count_error"] = True (500 sur la mesure) ; PATCH titles [DUNE] → 200, state "active", étiquette posée
async def test_maintain_is_quiet_without_titles_guests(client, fake_jf)      # un invité "all" : aucun appel à Jellyfin
async def test_maintain_survives_jellyfin_down(client, fake_jf)              # pas d'exception
async def test_maintain_reads_the_index_once(client, fake_jf)                # 3 invités titles → un seul GET /Items de liste
```

- [ ] **Step 2 : implémenter ; suite complète du backend verte ; ruff ; commit** — `Partages : mise en conformité des étiquettes, mesure de visibilité, rattrapage toutes les 15 minutes`.

---

### Task 4 : interface

**Files:** Modify `frontend/src/hooks/use-shares.ts`, `frontend/src/app/(app)/settings/partages/page.tsx`, `frontend/e2e/shares.spec.ts`.

**Interfaces (Consumes) :** `scope`, `titles[{type,id,title,year,available}]`, `blocked_reason`, `state: "blocked"`, `sync` (Task 2 et 3) ; `/api/media?search=…&per_page=20` (`items[{type, tmdb_id, title, year}]`).

- `ShareState` gagne `blocked` (« Bloqué par sécurité », ton erreur, `blocked_reason` affiché sous la ligne).
- Formulaire : trois boutons radio « Toute la médiathèque », « Certaines bibliothèques » (cases à cocher dessous), « Une sélection de titres » (aide : « Tu choisiras les titres juste après. »). Envoie toujours `scope` ; `libraries` vide sauf en mode bibliothèques.
- Ligne en mode sélection : « Sélection : N titres » (« 1 titre », « aucun titre ») ; si N = 0, avertissement « Aucun titre choisi : cet invité ne voit rien pour l'instant. » ; bouton `aria-label="Choisir les titres de {nom}"`.
- Fenêtre « Titres de {nom} » : champ « Rechercher un film ou une série » (recherche après 300 ms, 2 caractères minimum, `use-debounce`), section Sélection (titre, année, film/série, « pas encore disponible » si `available === false`, bouton Retirer), section Résultats (bouton Ajouter, désactivé si déjà choisi ou sans `tmdb_id`), compteur, bouton Enregistrer → `PATCH {titles}` (sans `available`). `sync === "pending"` → toast d'avertissement « Jellyfin n'a pas tout appliqué : nouvel essai automatique dans le quart d'heure. »
- Après création d'un invité en mode sélection, la fenêtre d'invitation se ferme sur la fenêtre des titres de cet invité.

- [ ] **Step 1 : tests Playwright qui échouent** — (a) créer un invité en mode sélection : le corps envoyé contient `scope: "titles"` ; (b) ligne en mode sélection vide : avertissement visible ; ouvrir la fenêtre, chercher « roi », Ajouter, Enregistrer → `PATCH` reçu avec `titles: [{type:"movie", id:8587, title:"Le Roi lion", year:1994}]` ; (c) un titre `available:false` affiche « pas encore disponible », Retirer l'enlève du `PATCH` ; (d) invité `blocked` : libellé et raison affichés. Mettre à jour le test existant de création (`scope: "libraries"` dans le corps attendu).
- [ ] **Step 2 : implémenter ; `npm run lint`, `npx tsc --noEmit`, `npm run build`, suite Playwright complète ; capture d'écran relue ; commit** — `Partages : choisir les titres d'un invité`.

---

### Task 5 : documentation

**Files:** Modify `docs/adr/024-partage-invites.md` (section « Partage titre par titre » : étiquette, ordre des opérations, mesure, ce qui reste non vérifié sur un vrai Jellyfin ; retirer le point de « Plus tard »), `docs/partage-invites.md` (comment choisir des titres, délai de 15 minutes, « bloqué par sécurité »), `CHANGELOG.md`.

- [ ] **Step 1 : rédiger ; commit** — `Partages : documentation du partage titre par titre`.
