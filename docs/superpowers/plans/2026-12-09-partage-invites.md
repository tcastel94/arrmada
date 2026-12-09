# Partage à des invités — plan d'implémentation

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** depuis *Réglages › Partages*, créer un invité = un compte Jellyfin aux droits verrouillés, pour qu'un proche regarde la médiathèque depuis chez lui avec l'appli Jellyfin.

**Architecture:** ArrMada orchestre, Jellyfin sert. Un module HTTP mince parle à l'API d'administration de Jellyfin ; un service métier tient la table `guest_shares` et applique une règle unique de droits ; un routeur `/api/shares` réservé à l'admin ; une tâche planifiée coupe les invités expirés ; une page de réglages sur le modèle des profils famille. Aucune route d'ArrMada n'est destinée à Internet.

**Tech Stack:** FastAPI, SQLAlchemy async, httpx, APScheduler, pytest (faux Jellyfin par `tests/fake_arr.py`) ; Next.js 14, TanStack Query, composants `@/components/ui` et `@/components/shared`, Playwright.

**Spec:** `docs/superpowers/specs/2026-12-09-partage-invites-design.md`

## Global Constraints

- Jellyfin **10.10 minimum** ; en dessous, message « version trop ancienne ».
- Appels Jellyfin authentifiés par `jellyfin.auth_header(key)` (`Authorization: MediaBrowser Token="…"`), jamais `api_key=` ni `X-Emby-Token`.
- Toutes les routes `/api/shares*` sous `require_admin` (refus des jetons d'appareil).
- Mot de passe d'invité : jamais stocké, jamais journalisé, rendu une seule fois.
- ArrMada ne modifie ni ne supprime un compte Jellyfin absent de `guest_shares`.
- Défauts : `max_bitrate` 8 000 000 bit/s, `max_sessions` 2, pas d'expiration, **10 invités au plus** (tous états confondus).
- Adresse publique : `https://` obligatoire.
- Libellé d'interface : « appareils connectés en même temps », jamais « lectures ».
- Textes et messages d'erreur en français, actionnables. Commentaires de code en français, comme le reste du dépôt.
- Pas de migration Alembic : nouvelle table créée par `create_all` (modèle importé dans `app/models/__init__.py`).
- Avant chaque commit backend : `ruff check app/ tests/ && ruff format --check app/ tests/` (ruff 0.17.0) depuis `backend/`.

## Review Focus

1. **Jellyfin éteint quand on ouvre la page** : `GET /api/shares` répond 200 avec les invités de la base, `jellyfin.reachable=false` et un message ; pas de 500. (Tâche 3)
2. **Compte invité supprimé à la main dans Jellyfin** : état `missing` ; la suppression de l'invité réussit ; modifier ou régénérer le mot de passe rend 409 avec un message clair. (Tâche 3)
3. **Bibliothèque partagée puis retirée de Jellyfin** : un invité limité à des bibliothèques qui n'existent plus ne doit **jamais** basculer sur « toutes » ; il ne voit plus rien (`EnableAllFolders=false`, `EnabledFolders=[]`). (Tâche 3)
4. **Nom sans lettre latine** (« 🎬 », « 日本 ») ou déjà pris : l'identifiant devient `invite`, puis `invite2`… ; comparaison insensible à la casse avec les comptes Jellyfin existants. (Tâche 3)
5. **Dates naïves ou avec fuseau** : SQLite relit `expires_at` sans fuseau, PostgreSQL avec ; la comparaison d'expiration marche dans les deux cas (naïf = UTC). (Tâches 3 et 4)

---

### Task 1 : client d'administration Jellyfin

**Files:**
- Create: `backend/app/services/jellyfin_users.py`
- Test: `backend/tests/test_api/test_guest_shares.py` (fixture `fake_jf` + tests du client)

**Interfaces:**
- Consumes: `jellyfin.auth_header(key)`, `jellyfin._version(text)` de `app/services/jellyfin.py`.
- Produces (toutes `async`, `base` = URL sans barre finale, `key` = clé API) :
  - `class JellyfinError(Exception)` avec `kind: str` ∈ `"unreachable" | "auth" | "version" | "missing" | "http"` et `message: str` (français).
  - `MIN_VERSION = (10, 10)`
  - `server_info(base, key) -> dict` → `{"id": str, "version": str, "name": str}` ; lève `JellyfinError("version")` sous 10.10, `"auth"` sur 401/403.
  - `public_info(url) -> dict` → même forme, sans clé (`GET {url}/System/Info/Public`).
  - `list_libraries(base, key) -> list[dict]` → `[{"id": ItemId, "name": Name, "type": CollectionType or ""}]` (`GET /Library/VirtualFolders`).
  - `list_users(base, key) -> list[dict]` (objets Jellyfin bruts : `Id`, `Name`, `Policy`, `LastActivityDate`).
  - `create_user(base, key, name, password) -> str` (identifiant du compte).
  - `set_policy(base, key, user_id, changes: dict) -> None` : lit `GET /Users/{id}`, fusionne `changes` dans `Policy`, renvoie la politique **entière**. 404 → `JellyfinError("missing")`.
  - `set_password(base, key, user_id, password) -> None`
  - `delete_user(base, key, user_id) -> bool` (`False` si déjà absent, 404).
  - `known_proxies(base, key) -> list[str] | None` (`None` si illisible ; jamais d'exception).

- [ ] **Step 1 : vérifier les chemins sur la doc de l'API Jellyfin (Context7, `/openapi/api_jellyfin_openapi_jellyfin-openapi-stable_json`)**

À confirmer, et à corriger dans le code si la doc dit autre chose : `POST /Users/New` (`{"Name","Password"}` → `Id`), `GET /Users`, `GET /Users/{userId}`, `POST /Users/{userId}/Policy` (204, politique complète), mot de passe par `POST /Users/Password?userId=…` (`{"NewPw": …}`), `DELETE /Users/{userId}` (204), `GET /Library/VirtualFolders`, `GET /System/Info`, `GET /System/Configuration/network` (`KnownProxies`). Noter dans la docstring du module ce qui a été vérifié et sur quelle version.

- [ ] **Step 2 : écrire la fixture `fake_jf` et les tests qui échouent**

Fixture sur le modèle de `jellyfin` dans `test_jellyfin_segments.py` (routes `jellyfin.test` ajoutées à `fake_arr.ROUTES`, service enregistré avec la clé `j-key`), mais **à état** : `JF = {"users": {}, "libraries": [...], "version": "10.10.3", "server_id": "srv-1", "down": False, "proxies": []}`. Deux bibliothèques : `{"ItemId": "lib-movies", "Name": "Films", "CollectionType": "movies"}` et `lib-shows` / `Séries` / `tvshows`. Un compte préexistant `admin` (`Id: "u-admin"`). `fake_arr.handle` ne passe peut-être pas le corps ni la méthode aux routes : lire `fake_arr.handle` et, si besoin, envelopper `handle` comme le fait `_jellyfin_12` pour traiter soi-même les requêtes vers `jellyfin.test`.

```python
async def test_client_creates_user_and_sends_whole_policy(fake_jf):
    uid = await ju.create_user(JF_URL, "j-key", "mamie", "secret-pw")
    await ju.set_policy(JF_URL, "j-key", uid, {"MaxActiveSessions": 2})
    policy = JF["users"][uid]["Policy"]
    assert policy["MaxActiveSessions"] == 2
    assert policy["AuthenticationProviderId"]  # champ d'origine conservé
    assert JF["users"][uid]["password"] == "secret-pw"

async def test_client_refuses_old_jellyfin(fake_jf):
    JF["version"] = "10.9.11"
    with pytest.raises(ju.JellyfinError) as exc:
        await ju.server_info(JF_URL, "j-key")
    assert exc.value.kind == "version"

async def test_client_wrong_key_is_auth_error(fake_jf):
    with pytest.raises(ju.JellyfinError) as exc:
        await ju.list_users(JF_URL, "mauvaise")
    assert exc.value.kind == "auth"

async def test_client_unreachable(fake_jf):
    JF["down"] = True  # le faux serveur lève httpx.ConnectError
    with pytest.raises(ju.JellyfinError) as exc:
        await ju.list_libraries(JF_URL, "j-key")
    assert exc.value.kind == "unreachable"

async def test_client_delete_missing_user_is_false(fake_jf):
    assert await ju.delete_user(JF_URL, "j-key", "inconnu") is False

async def test_client_libraries(fake_jf):
    assert await ju.list_libraries(JF_URL, "j-key") == [
        {"id": "lib-movies", "name": "Films", "type": "movies"},
        {"id": "lib-shows", "name": "Séries", "type": "tvshows"},
    ]
```

- [ ] **Step 3 : lancer, constater l'échec**

Run : `cd backend && python -m pytest tests/test_api/test_guest_shares.py -v` — attendu : échec à l'import de `app.services.jellyfin_users`.

- [ ] **Step 4 : écrire `jellyfin_users.py`**

Un seul point d'entrée interne `_call(method, base, key, path, *, json=None, params=None) -> httpx.Response` (timeout 10 s) qui traduit : erreur de transport httpx → `unreachable` ; 401/403 → `auth` (« La clé API Jellyfin n'a pas les droits d'administration : recrée-la dans Jellyfin › Tableau de bord › Clés API ») ; autre code ≥ 400 → `http` avec le code. Les fonctions publiques n'ajoutent que leur cas particulier (404 → `missing` ou `False`).

- [ ] **Step 5 : tests verts, ruff, commit**

Run : `python -m pytest tests/test_api/test_guest_shares.py -v` → 6 passed ; `ruff check app/ tests/ && ruff format --check app/ tests/`.
Commit : `Partages : client d'administration Jellyfin (comptes, droits, bibliothèques)`.

---

### Task 2 : adresse publique de Jellyfin

**Files:**
- Create: `backend/app/services/guest_shares.py` (début), `backend/app/api/shares.py`
- Modify: `backend/app/api/router.py` (import + `api_router.include_router(shares_router)  # Partages : invités Jellyfin (ADR-024)`)
- Test: `backend/tests/test_api/test_guest_shares.py`

**Interfaces:**
- Consumes: `jellyfin.get_config(db)`, `ju.server_info`, `ju.public_info`, `ju.JellyfinError`.
- Produces dans `guest_shares.py` :
  - `class ShareError(Exception)` avec `status: int`, `message: str`.
  - `get_public_url() -> str | None`, `set_public_url(url: str | None) -> str | None` : stockage dans `DATA_DIR/shares.json` (clé `public_url`), sur le modèle de `services/modules.py`. Normalisation : espaces retirés, barre finale retirée, **chemin conservé** (`https://nas.exemple.fr/jellyfin` est valide). `None` ou chaîne vide efface. Autre chose que `https://hôte…` → `ShareError(422, "L'adresse doit commencer par https:// : sans chiffrement, le mot de passe de tes invités circulerait en clair.")`.
  - `async test_public_url(db) -> dict` → `{"ok": bool, "message": str}`. `ok` seulement si `public_info(url)["id"] == server_info(local)["id"]`. Identifiants différents : « Cette adresse répond, mais ce n'est pas ton Jellyfin. » Injoignable : message qui dit que le test part du serveur et peut échouer alors que l'adresse marche de l'extérieur (hairpin).
- Routes : `PUT /api/shares/public-url` (`{"url": str | null}` → `{"public_url": …}`), `POST /api/shares/public-url/test` → résultat de `test_public_url`. Routeur : `APIRouter(prefix="/api/shares", tags=["shares"], dependencies=[Depends(require_admin)])`. `ShareError` → `HTTPException(status, message)`.

- [ ] **Step 1 : tests qui échouent**

```python
async def test_public_url_must_be_https(client, fake_jf):
    r = await client.put("/api/shares/public-url", json={"url": "http://films.exemple.fr"}, headers=fake_jf)
    assert r.status_code == 422 and "https://" in r.json()["detail"]

async def test_public_url_keeps_subpath_and_strips_slash(client, fake_jf):
    r = await client.put("/api/shares/public-url", json={"url": " https://nas.exemple.fr/jellyfin/ "}, headers=fake_jf)
    assert r.json() == {"public_url": "https://nas.exemple.fr/jellyfin"}

async def test_public_url_test_compares_server_id(client, fake_jf):
    # le faux serveur répond aussi sur l'hôte « films.exemple.fr » avec le même Id
    await client.put("/api/shares/public-url", json={"url": "https://films.exemple.fr"}, headers=fake_jf)
    assert (await client.post("/api/shares/public-url/test", headers=fake_jf)).json()["ok"] is True
    JF["public_server_id"] = "autre"
    body = (await client.post("/api/shares/public-url/test", headers=fake_jf)).json()
    assert body["ok"] is False and "ce n'est pas ton Jellyfin" in body["message"]

async def test_shares_routes_refuse_tv_tokens(client, fake_jf):
    tv = await _tv(client, fake_jf)  # même aide que test_family_profiles.py
    assert (await client.put("/api/shares/public-url", json={"url": None}, headers=tv)).status_code == 403
```

Ajouter à la fixture une remise à zéro du fichier `shares.json` (`guest_shares.set_public_url(None)` avant et après).

- [ ] **Step 2 : échec constaté** (`404` sur les routes).
- [ ] **Step 3 : écrire le stockage, `test_public_url`, le routeur, et l'inclure dans `router.py`.**
- [ ] **Step 4 : tests verts, ruff, commit** — `Partages : adresse publique de Jellyfin (https obligatoire, test d'identité du serveur)`.

---

### Task 3 : invités (table, règle de droits, API)

**Files:**
- Create: `backend/app/models/guest_share.py`
- Modify: `backend/app/models/__init__.py` (import + `__all__`), `backend/app/services/guest_shares.py`, `backend/app/api/shares.py`
- Test: `backend/tests/test_api/test_guest_shares.py`

**Interfaces:**
- Consumes: tout le Task 1, `get_public_url()` et `ShareError` du Task 2.
- Produces :
  - Modèle `GuestShare` (`guest_shares`) : `id`, `name` String(40), `jellyfin_user_id` String(64) unique, `jellyfin_username` String(64), `libraries` JSON (liste d'identifiants ; vide = toutes), `max_bitrate` Integer, `max_sessions` Integer, `expires_at` DateTime(timezone=True) nullable, `disabled` Boolean défaut faux, `created_at` DateTime(timezone=True).
  - Constantes : `MAX_GUESTS = 10`, `DEFAULT_BITRATE = 8_000_000`, `DEFAULT_SESSIONS = 2`, bornes `1_000_000 ≤ max_bitrate ≤ 100_000_000`, `1 ≤ max_sessions ≤ 6`.
  - `generate_password() -> str` : 16 caractères tirés par `secrets.choice` dans `abcdefghjkmnpqrstuvwxyz23456789` (sans i, l, o, 0, 1), groupés par 4 avec des tirets (`k7mp-x3rw-9hbd-t4qn`).
  - `slug_username(name: str, taken: set[str]) -> str` : NFKD sans accents, minuscules, `[a-z0-9]` seulement, 24 caractères max ; vide → `invite` ; déjà pris (casse ignorée) → suffixe `2`, `3`…
  - `is_expired(share, now: datetime | None = None) -> bool` : `expires_at` naïf lu comme UTC.
  - `guest_policy(share, known_library_ids: set[str]) -> dict` — **la règle unique** :
    - toujours `False` : `IsAdministrator`, `EnableContentDeletion`, `EnableContentDownloading`, `EnableMediaConversion`, `EnableLiveTvManagement`, `EnableLiveTvAccess`, `EnableRemoteControlOfOtherUsers`, `EnableSharedDeviceControl`, `EnableCollectionManagement`, `EnableSubtitleManagement`, `EnableLyricManagement`, `EnablePublicSharing` ; `EnableContentDeletionFromFolders: []` ; `SyncPlayAccess: "None"` ;
    - `True` : `EnableRemoteAccess`, `EnableMediaPlayback`, `EnableAudioPlaybackTranscoding`, `EnableVideoPlaybackTranscoding`, `EnablePlaybackRemuxing`, `IsHidden` ;
    - `libraries` vide → `EnableAllFolders: True, EnabledFolders: []` ; sinon `EnableAllFolders: False, EnabledFolders: [ids encore connus]` (jamais de retour à « toutes ») ;
    - `RemoteClientBitrateLimit: max_bitrate`, `MaxActiveSessions: max_sessions`, `LoginAttemptsBeforeLockout: 5` ;
    - `IsDisabled: share.disabled or is_expired(share)`.
  - `invitation_text(url, username, password) -> str` — exactement :
    ```
    Salut ! Pour regarder mes films et séries :
    1. Installe l'appli « Jellyfin » sur ta TV, ton téléphone ou ta tablette.
    2. Serveur : {url}
    3. Identifiant : {username}
    4. Mot de passe : {password}
    ```
  - `async overview(db) -> dict` :
    ```
    {"public_url": str|None,
     "jellyfin": {"configured": bool, "reachable": bool, "version": str|None,
                  "error": str|None, "known_proxies": bool|None},
     "libraries": [{"id","name","type"}],
     "max_guests": 10, "defaults": {"max_bitrate": 8000000, "max_sessions": 2},
     "items": [{"id","name","username","libraries","max_bitrate","max_sessions",
                "expires_at": iso|None,"disabled","state","last_activity": iso|None,"created_at"}]}
    ```
    `state` ∈ `active | suspended | expired | missing | unknown` (`suspended` l'emporte sur `expired` ; `missing` = compte absent de Jellyfin ; `unknown` = Jellyfin injoignable). `known_proxies` = `True` si au moins un proxy est déclaré, `None` si illisible.
  - `async create(db, data: dict) -> dict` → `{"share": item, "password": str, "invitation": str}`
  - `async update(db, share_id, data: dict) -> dict | None` (champs : `name`, `libraries`, `max_bitrate`, `max_sessions`, `expires_at` — ISO ou `null` —, `disabled`) ; réapplique `guest_policy`.
  - `async reset_password(db, share_id) -> dict | None` → `{"password", "invitation"}`
  - `async delete(db, share_id) -> bool`
- Routes ajoutées : `GET /api/shares`, `POST /api/shares` (201), `PATCH /api/shares/{id}`, `POST /api/shares/{id}/password`, `DELETE /api/shares/{id}` (`{"status": "ok"}`). `None` → 404 « Invité inconnu ».
- Statuts d'erreur (`ShareError`) : validation → 422 ; pas d'adresse publique, limite atteinte, compte absent de Jellyfin → 409 ; Jellyfin non configuré → 409 ; `JellyfinError` `unreachable`/`http` → 502, `auth`/`version` → 409, avec `message`.

- [ ] **Step 1 : tests qui échouent**

Aide `_ready(client, h)` : enregistre `https://films.exemple.fr` comme adresse publique.

```python
async def test_create_guest_locks_down_the_jellyfin_account(client, fake_jf):
    await _ready(client, fake_jf)
    r = await client.post("/api/shares", json={"name": "Mamie Élise", "libraries": ["lib-movies"]}, headers=fake_jf)
    assert r.status_code == 201
    body = r.json()
    assert body["share"]["username"] == "mamieelise" and body["share"]["state"] == "active"
    assert re.fullmatch(r"([a-z2-9]{4}-){3}[a-z2-9]{4}", body["password"])
    assert "https://films.exemple.fr" in body["invitation"] and body["password"] in body["invitation"]
    user = next(u for u in JF["users"].values() if u["Name"] == "mamieelise")
    p = user["Policy"]
    assert user["password"] == body["password"]
    assert p["IsAdministrator"] is False and p["EnableContentDownloading"] is False
    assert p["EnableContentDeletion"] is False and p["IsHidden"] is True
    assert p["EnableAllFolders"] is False and p["EnabledFolders"] == ["lib-movies"]
    assert p["RemoteClientBitrateLimit"] == 8_000_000 and p["MaxActiveSessions"] == 2
    assert p["LoginAttemptsBeforeLockout"] == 5 and p["IsDisabled"] is False

async def test_password_is_never_stored_or_listed(client, fake_jf):
    await _ready(client, fake_jf)
    pw = (await client.post("/api/shares", json={"name": "Paul"}, headers=fake_jf)).json()["password"]
    assert pw not in (await client.get("/api/shares", headers=fake_jf)).text
    db = await _session()
    row = (await db.execute(select(GuestShare))).scalars().one()
    assert pw not in repr(vars(row))

async def test_create_refused_without_public_url(client, fake_jf):
    r = await client.post("/api/shares", json={"name": "Paul"}, headers=fake_jf)
    assert r.status_code == 409 and JF_USERS_BEFORE == set(JF["users"])

async def test_limit_of_ten_guests(client, fake_jf):          # le 11e → 409, aucun compte Jellyfin créé
async def test_username_fallback_and_suffix(client, fake_jf): # « 🎬 » → invite ; second « 🎬 » → invite2 ; « Admin » → admin2
async def test_validation(client, fake_jf):                   # nom vide, max_bitrate 500, max_sessions 0, bibliothèque inconnue, date illisible → 422

async def test_db_failure_removes_the_jellyfin_account(client, fake_jf, monkeypatch):
    await _ready(client, fake_jf)
    before = set(JF["users"])
    async def boom(self): raise RuntimeError("disque plein")
    monkeypatch.setattr(AsyncSession, "commit", boom)
    r = await client.post("/api/shares", json={"name": "Paul"}, headers=fake_jf)
    assert r.status_code >= 500 and set(JF["users"]) == before   # pas de compte orphelin

async def test_update_reapplies_policy(client, fake_jf):
    # PATCH {"libraries": [], "max_bitrate": 20000000, "max_sessions": 3, "disabled": true}
    # → EnableAllFolders True, 20 Mb/s, 3, IsDisabled True, state "suspended" ; identifiant inchangé après renommage

async def test_reset_password_changes_it_once(client, fake_jf)  # nouveau ≠ ancien, appliqué dans JF, absent de GET

async def test_delete_removes_account_and_row(client, fake_jf)
async def test_delete_when_account_already_gone(client, fake_jf):  # del JF["users"][uid] → DELETE 200, ligne supprimée
async def test_missing_account_state_and_conflict(client, fake_jf): # state "missing" ; PATCH et /password → 409
async def test_admin_account_is_never_touched(client, fake_jf):     # après tout le cycle, JF["users"]["u-admin"] identique

# Review Focus
async def test_overview_survives_jellyfin_down(client, fake_jf):
    # un invité créé, puis JF["down"] = True → GET 200, items conservés, state "unknown",
    # jellyfin.reachable False et jellyfin.error non vide
async def test_removed_library_never_widens_access(client, fake_jf):
    # invité limité à lib-movies ; lib-movies retirée de JF["libraries"] ; PATCH {"max_sessions": 3}
    # → EnableAllFolders False et EnabledFolders == []
def test_is_expired_naive_and_aware():
    past = datetime(2026, 1, 1)
    assert gs.is_expired(GuestShare(expires_at=past)) and gs.is_expired(GuestShare(expires_at=past.replace(tzinfo=UTC)))
    assert not gs.is_expired(GuestShare(expires_at=None))
async def test_extending_expiry_reactivates(client, fake_jf):
    # créé avec expires_at passé → IsDisabled True, state "expired" ;
    # PATCH {"expires_at": null} → IsDisabled False, state "active" ;
    # même chose mais disabled=True → reste IsDisabled True, state "suspended"
```

Les tests dont seul l'intitulé figure ci-dessus s'écrivent avec les assertions que leur commentaire énonce.

- [ ] **Step 2 : échec constaté.**
- [ ] **Step 3 : modèle `GuestShare` + enregistrement dans `app/models/__init__.py`.**
- [ ] **Step 4 : fonctions pures (`generate_password`, `slug_username`, `is_expired`, `guest_policy`, `invitation_text`).**
- [ ] **Step 5 : `create`, `update`, `reset_password`, `delete`, `overview`.**

Ordre dans `create` : valider → vérifier adresse publique et limite → `server_info` (version) → `list_libraries` + `list_users` (identifiants pris) → `create_user` → `set_policy` → écriture en base. Toute exception après `create_user` déclenche `delete_user` avant de remonter. `overview` n'appelle Jellyfin qu'une fois par ressource et attrape `JellyfinError` pour remplir `jellyfin.error`.

- [ ] **Step 6 : routes dans `shares.py`.**
- [ ] **Step 7 : toute la suite backend verte, ruff, commit** — `python -m pytest -q` ; commit `Partages : invités Jellyfin (création, droits verrouillés, mot de passe à usage unique)`.

---

### Task 4 : expiration automatique

**Files:**
- Create: `backend/app/tasks/guest_shares_task.py`
- Modify: `backend/app/services/guest_shares.py`, `backend/app/tasks/scheduler.py`
- Test: `backend/tests/test_api/test_guest_shares.py`

**Interfaces:**
- Consumes: `guest_policy`, `is_expired`, `ju.set_policy`.
- Produces: `async enforce_expiry(db) -> int` (nombre de comptes coupés à cette passe) ; `guest_shares_task.register(scheduler)` : intervalle 15 minutes, première passe 2 minutes après le démarrage, `id="guest_shares_expiry"`, mêmes options que `android_update_task` (`max_instances=1`, `coalesce=True`, exceptions avalées et journalisées).

`enforce_expiry` ne fait rien (retour 0, aucun appel réseau) s'il n'y a aucun invité expiré non suspendu ; il ne lève jamais : Jellyfin injoignable ou compte absent → on passe, nouvel essai à la passe suivante.

- [ ] **Step 1 : tests qui échouent**

```python
async def test_expiry_task_disables_only_expired_guests(client, fake_jf):
    # deux invités ; l'un reçoit expires_at passé directement en base (sans PATCH)
    assert await gs.enforce_expiry(await _session()) == 1
    # l'expiré : IsDisabled True ; l'autre : False ; second appel → 0 appel « Policy » de plus

async def test_expiry_task_survives_jellyfin_down(client, fake_jf):
    JF["down"] = True
    assert await gs.enforce_expiry(await _session()) == 0   # pas d'exception

def test_expiry_job_is_registered():
    sched = AsyncIOScheduler(); guest_shares_task.register(sched)
    assert sched.get_job("guest_shares_expiry") is not None
```

Pour « 0 appel de plus », `enforce_expiry` lit l'état courant par `list_users` et n'écrit que si `IsDisabled` diffère.

- [ ] **Step 2 : échec constaté. Step 3 : implémentation + inscription dans `start_scheduler`. Step 4 : suite verte, ruff, commit** — `Partages : coupure automatique des invités expirés`.

---

### Task 5 : page Réglages › Partages

**Files:**
- Create: `frontend/src/hooks/use-shares.ts`, `frontend/src/app/(app)/settings/partages/page.tsx`, `frontend/e2e/shares.spec.ts`
- Modify: `frontend/src/components/settings/settings-nav.tsx` (entrée `{ href: "/settings/partages", label: "Partages", icon: Share2 }` après « Profils famille », sans condition de module), `frontend/src/app/(app)/settings/layout.tsx` (pastille : nombre d'invités, ton `warning` si un invité est `missing`)

**Interfaces:**
- Consumes: les routes du Task 2 et du Task 3, formes exactes de `overview`, `create`, `reset_password`.
- Produces: hooks `useShares()`, `useSetPublicUrl()`, `useTestPublicUrl()`, `useCreateShare()`, `useUpdateShare()`, `useResetSharePassword()`, `useDeleteShare()` (modèle : `use-family-profiles.ts`, clé de cache `["shares"]`) ; types `SharesOverview`, `GuestShare`, `ShareState`.

Contenu de la page (modèle : `settings/profils/page.tsx`, mêmes composants `Panel`, `Dialog`, `ConfirmDialog`, `FormField`, `toast`) :

1. **Panneau « Adresse depuis Internet »** : champ + Enregistrer + Tester ; résultat du test en ligne (vert / avertissement orange, jamais bloquant). Sans adresse : guide en trois lignes (publier Jellyfin, et seulement Jellyfin, en HTTPS derrière un reverse proxy ; ne jamais ouvrir le port d'ArrMada) et lien vers `docs/partage-invites.md` sur GitHub.
2. **Encart permanent** (ton information) : « Le plafond de débit ne s'applique qu'aux connexions que Jellyfin reconnaît comme extérieures : déclare ton reverse proxy dans Jellyfin › Réseau › Proxys connus. Au-delà du plafond, le serveur convertit la vidéo : sans carte graphique, une seule lecture d'invité peut le charger. » Si `jellyfin.known_proxies === false`, l'encart passe en avertissement : « Aucun proxy connu n'est déclaré dans Jellyfin : le plafond de débit n'est pas appliqué pour l'instant. »
3. **Liste des invités** : nom, identifiant, bibliothèques (noms, ou « Toute la médiathèque »), `{débit} Mb/s · {n} appareils`, état (`Actif`, `Suspendu`, `Expiré`, `Introuvable dans Jellyfin`, `État inconnu`), dernière activité ou date de fin. Actions : Modifier, Suspendre / Réactiver, Nouveau mot de passe, Supprimer (confirmation : « Son compte Jellyfin est supprimé : il ne pourra plus se connecter. »).
4. **Bouton « Inviter quelqu'un »** désactivé sans adresse publique, Jellyfin injoignable ou limite atteinte, avec la raison affichée. Formulaire : Prénom ; bibliothèques (cases à cocher, « Toute la médiathèque » par défaut) ; débit (2, 4, 8, 12, 20 Mb/s ; défaut 8) ; « Appareils connectés en même temps » (1 à 6 ; défaut 2) ; « Fin de l'accès (facultatif) » (date).
5. **Fenêtre d'invitation** après création ou nouveau mot de passe : texte `invitation` dans un bloc, bouton **Copier**, et « Ce mot de passe ne sera plus affiché. Si tu le perds, génère-en un nouveau. »
6. **Ligne de bas de page** : « Partage réservé à tes proches : diffuser des œuvres protégées hors du foyer n'est pas couvert par la copie privée. »
7. `jellyfin.error` non nul : bandeau d'erreur avec le message, la liste reste affichée.

- [ ] **Step 1 : test Playwright qui échoue** (`frontend/e2e/shares.spec.ts`, sur le modèle de `video-roots.spec.ts` et de `api-mock.ts`)

Trois scénarios : (a) sans adresse publique, le bouton « Inviter quelqu'un » est désactivé et le guide est visible ; (b) création : remplir « Mamie », valider, la fenêtre montre le texte d'invitation rendu par l'API simulée et la mention « ne sera plus affiché » ; (c) un invité `missing` s'affiche « Introuvable dans Jellyfin » et `known_proxies: false` affiche l'avertissement.

- [ ] **Step 2 : échec constaté** — `cd frontend && npx playwright test e2e/shares.spec.ts --trace off`.
- [ ] **Step 3 : `use-shares.ts`, la page, l'entrée de navigation, la pastille.**
- [ ] **Step 4 : vérifications** — `npm run lint && npx tsc --noEmit && npx playwright test e2e/shares.spec.ts --trace off` ; captures d'écran de la page (liste + fenêtre d'invitation) relues à l'œil.
- [ ] **Step 5 : commit** — `Partages : page Réglages › Partages (inviter, modifier, suspendre, supprimer)`.

---

### Task 6 : documentation

**Files:**
- Create: `docs/adr/024-partage-invites.md`, `docs/partage-invites.md`
- Modify: `CHANGELOG.md`, `README.md` (une ligne dans la liste des fonctions, si une telle liste existe)

- [ ] **Step 1 : ADR-024** au format des ADR existants (Statut, Contexte, Options étudiées, Décision, Conséquences), repris de la spec, avec ce qui a été réellement vérifié sur l'API Jellyfin au Task 1.
- [ ] **Step 2 : `docs/partage-invites.md`** — « Ouvrir Jellyfin sur Internet » pour un non-informaticien : ce qu'est un reverse proxy (analogie : le concierge qui reçoit à la porte), publier **uniquement** Jellyfin (port 8096) et jamais ArrMada, HTTPS obligatoire, déclarer le proxy dans *Réseau › Proxys connus* (sinon plafond de débit ignoré), piège du hairpin pour le bouton Tester, charge de conversion sans carte graphique, rappel juridique.
- [ ] **Step 3 : entrée de `CHANGELOG.md`** dans le style des entrées existantes.
- [ ] **Step 4 : commit** — `Partages : ADR-024 et guide « Ouvrir Jellyfin sur Internet »`.
