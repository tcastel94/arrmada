"""Versions automatiques « genre → version » (app.services.version_rules).

Demande d'origine : « pour les films d'animation pour enfants, quand je lance
un téléchargement, cherche automatiquement les releases MULTi avec VFF et VO ».

Vérifié sur l'extrait figé des données TRaSH (profil MULTi.VF 2160p seulement)
et sur le faux Radarr/Sonarr à état (tests/fake_servarr.py). D'où des titres
de départ sur le profil « Ultra-HD » (2160p) : la règle garde la qualité.
"""

from __future__ import annotations

import json

import pytest
from httpx import AsyncClient

from app.services import version_rules as vr
from tests.fake_servarr import FakeServarr, load_trash_cache

TRASH_VF = "[French MULTi.VF] UHD Bluray + WEB"
TRASH_VF_SONARR = "[French MULTi.VF] UHD Bluray + WEB (2160p)"
ULTRA_HD = 5  # profil « Ultra-HD » des fixtures (2160p)


@pytest.fixture
def cache(tmp_path):
    return load_trash_cache(tmp_path / "trash")


@pytest.fixture(autouse=True)
def isolated(tmp_path, monkeypatch, cache):
    """Fichier de règles dans un dossier temporaire, registre vidé, TRaSH figé."""
    path = tmp_path / "data" / vr.RULES_FILENAME
    monkeypatch.setattr(vr, "rules_path", lambda: path)
    vr._recent.clear()

    async def fake_cache():
        return cache

    monkeypatch.setattr(vr, "fresh_trash_cache", fake_cache)
    yield
    vr._recent.clear()


@pytest.fixture
def no_log(monkeypatch):
    async def _noop(*_a, **_k):
        return None

    monkeypatch.setattr(vr, "_log", _noop)


def _lookup(title: str, genres: list[str], tmdb_id: int = 1000) -> dict:
    return {"title": title, "tmdbId": tmdb_id, "genres": genres, "year": 2024}


def _payload(profile: int = ULTRA_HD) -> dict:
    return {"title": "x", "qualityProfileId": profile, "addOptions": {"searchForMovie": True}}


# ── Règles (sans réseau) ────────────────────────────────────────


class TestMatching:
    def test_default_rule_is_kids_in_vff(self) -> None:
        rule = vr.default_config().rules[0]
        assert (rule.language, rule.dub, rule.quality) == ("vf", "france", None)

    @pytest.mark.parametrize(
        ("genres", "expected"),
        [
            (["Animation", "Adventure"], True),
            (["family", "Comedy"], True),  # insensible à la casse
            (["Children"], True),  # genre Sonarr
            (["Animation", "Anime"], False),  # anime exclu (souvent VOSTFR)
            (["Drama"], False),
            ([], False),
        ],
    )
    def test_genres(self, genres, expected) -> None:
        assert (vr.default_config().match("movie", genres) is not None) is expected

    def test_media_type_filter_and_master_switch(self) -> None:
        config = vr.default_config()
        config.rules[0].media_types = ["movie"]
        assert config.match("series", ["Animation"]) is None
        config.enabled = False
        assert config.match("movie", ["Animation"]) is None

    def test_first_matching_rule_wins(self) -> None:
        config = vr.parse_config(
            {
                "rules": [
                    {
                        "id": "a",
                        "name": "A",
                        "language": "vo",
                        "media_types": ["movie"],
                        "genres": ["Animation"],
                    },
                    {
                        "id": "b",
                        "name": "B",
                        "language": "vf",
                        "media_types": ["movie"],
                        "genres": ["Animation"],
                    },
                ]
            }
        )
        assert config.match("movie", ["Animation"]).id == "a"

    def test_dub_dropped_outside_vf(self) -> None:
        config = vr.parse_config(
            {
                "rules": [
                    {
                        "id": "a",
                        "name": "A",
                        "language": "vo",
                        "dub": "france",
                        "media_types": ["movie"],
                        "genres": ["X"],
                    }
                ]
            }
        )
        assert config.rules[0].dub == "any"

    @pytest.mark.parametrize(
        "bad",
        [
            {
                "id": "a",
                "name": "A",
                "language": "klingon",
                "media_types": ["movie"],
                "genres": ["X"],
            },
            {"id": "a", "name": "A", "language": "vf", "media_types": [], "genres": ["X"]},
            {"id": "a", "name": "A", "language": "vf", "media_types": ["movie"], "genres": []},
        ],
    )
    def test_invalid_rules(self, bad) -> None:
        with pytest.raises(vr.mv.VersionError):
            vr.parse_config({"rules": [bad]})


class TestStorage:
    def test_default_when_no_file(self) -> None:
        assert not vr.rules_path().exists()
        assert vr.load_config().rules[0].id == "enfants"

    def test_save_then_load(self) -> None:
        config = vr.default_config()
        config.external = False
        config.rules[0].quality = "2160p"
        vr.save_config(config)
        again = vr.load_config()
        assert again.external is False and again.rules[0].quality == "2160p"

    def test_corrupt_file_applies_nothing(self) -> None:
        vr.rules_path().parent.mkdir(parents=True, exist_ok=True)
        vr.rules_path().write_text("{pas du json")
        config = vr.load_config()
        assert config.enabled is False and config.match("movie", ["Animation"]) is None


# ── À l'ajout (demande web, saga, TV) ──────────────────────────


@pytest.mark.usefixtures("no_log")
class TestApplyToAdd:
    async def test_kids_movie_gets_the_vff_profile_before_the_add(self) -> None:
        fake = FakeServarr("radarr")
        payload = _payload()
        result = await vr.apply_to_add(
            fake.client(), "movie", payload, _lookup("Vaiana 2", ["Animation", "Family"])
        )
        assert result is not None and result["rule"] == "Animation & famille"
        assert result["version"] == {"language": "vf", "quality": "2160p", "dub": "france"}
        profile = next(p for p in fake.profiles if p["id"] == payload["qualityProfileId"])
        assert profile["name"] == f"{TRASH_VF} · VFF"
        scores = {f["name"]: f["score"] for f in profile["formatItems"]}
        # VF obligatoire, MULTi (VF + VO) en tête, VFF devant VFQ
        assert scores["Language: Not French"] == -10000
        assert scores["Language: Original + French"] == 500
        assert scores["VFF"] == 200 and scores["VFQ"] == -200

    async def test_profile_created_once_then_reused(self) -> None:
        fake = FakeServarr("radarr")
        first, second = _payload(), _payload()
        await vr.apply_to_add(fake.client(), "movie", first, _lookup("A", ["Animation"], 1))
        count = len(fake.profiles)
        await vr.apply_to_add(fake.client(), "movie", second, _lookup("B", ["Family"], 2))
        assert len(fake.profiles) == count
        assert first["qualityProfileId"] == second["qualityProfileId"]

    async def test_other_genres_untouched(self) -> None:
        fake = FakeServarr("radarr")
        payload = _payload()
        assert (
            await vr.apply_to_add(fake.client(), "movie", payload, _lookup("Dune", ["Drama"]))
            is None
        )
        assert payload["qualityProfileId"] == ULTRA_HD
        assert fake.writes == []

    async def test_explicit_profile_wins(self) -> None:
        fake = FakeServarr("radarr")
        payload = _payload(4)
        item = _lookup("Vaiana", ["Animation"])
        assert await vr.apply_to_add(fake.client(), "movie", payload, item, explicit=True) is None
        assert payload["qualityProfileId"] == 4
        assert vr.decided_recently("movie", item)  # le webhook ne repassera pas derrière

    async def test_unavailable_version_never_blocks_the_add(self) -> None:
        """Profil de départ 1080p : MULTi.VF 1080p absent de l'extrait TRaSH."""
        fake = FakeServarr("radarr")
        payload = _payload(4)
        assert (
            await vr.apply_to_add(fake.client(), "movie", payload, _lookup("A", ["Animation"]))
            is None
        )
        assert payload["qualityProfileId"] == 4

    async def test_radarr_down_never_blocks_the_add(self) -> None:
        class Broken:
            async def get(self, *_a, **_k):
                raise RuntimeError("injoignable")

        item = _lookup("A", ["Animation"])
        payload = _payload()
        assert await vr.apply_to_add(Broken(), "movie", payload, item) is None
        assert payload["qualityProfileId"] == ULTRA_HD
        assert not vr.decided_recently("movie", item)  # le webhook retentera

    async def test_series(self) -> None:
        fake = FakeServarr("sonarr")
        payload = _payload()
        item = {"title": "Bluey", "tvdbId": 353546, "genres": ["Animation", "Children"]}
        result = await vr.apply_to_add(fake.client(), "series", payload, item)
        assert result is not None and result["profile"] == f"{TRASH_VF_SONARR} · VFF"


# ── Filet de sécurité : titre ajouté hors d'ArrMada (webhook) ───


@pytest.mark.usefixtures("no_log")
class TestOnAdded:
    def _fake(self, genres: list[str], *, monitored: bool = True) -> FakeServarr:
        fake = FakeServarr("radarr")
        fake.library = [
            {
                "id": 7,
                "title": "Wish",
                "tmdbId": 77,
                "genres": genres,
                "qualityProfileId": ULTRA_HD,
                "monitored": monitored,
            }
        ]
        return fake

    async def test_switches_and_searches_again(self) -> None:
        fake = self._fake(["Animation"])
        assert await vr.on_added("movie", 7, fake.client()) == "switched"
        profile = next(p for p in fake.profiles if p["id"] == fake.library[0]["qualityProfileId"])
        assert profile["name"] == f"{TRASH_VF} · VFF"
        assert fake.commands == [{"name": "MoviesSearch", "movieIds": [7]}]

    async def test_second_webhook_changes_nothing(self) -> None:
        fake = self._fake(["Animation"])
        await vr.on_added("movie", 7, fake.client())
        vr._recent.clear()
        assert await vr.on_added("movie", 7, fake.client()) == "already"
        assert len(fake.commands) == 1

    async def test_added_by_arrmada_is_skipped(self) -> None:
        fake = self._fake(["Animation"])
        vr.remember("movie", {"tmdbId": 77})
        assert await vr.on_added("movie", 7, fake.client()) == "skipped"
        assert fake.writes == []

    async def test_unmonitored_is_not_searched(self) -> None:
        fake = self._fake(["Animation"], monitored=False)
        assert await vr.on_added("movie", 7, fake.client()) == "switched"
        assert fake.commands == []

    async def test_external_switch_off(self) -> None:
        config = vr.default_config()
        config.external = False
        vr.save_config(config)
        assert await vr.on_added("movie", 7, self._fake(["Animation"]).client()) == "disabled"

    async def test_no_rule(self) -> None:
        assert await vr.on_added("movie", 7, self._fake(["Horror"]).client()) == "no-rule"


# ── Ajout réel depuis la web app (demande) ─────────────────────


@pytest.mark.usefixtures("no_log")
class TestRequestFlow:
    async def test_web_request_adds_the_kids_movie_with_the_vff_profile(
        self, client: AsyncClient, monkeypatch
    ) -> None:
        """Bout à bout : la demande web envoie à Radarr un film déjà sur le bon profil."""
        import app.services.request_service as rs
        from app.database import get_db
        from app.main import app
        from app.models.request import MediaRequest
        from app.models.service import Service
        from app.services.encryption import encrypt_api_key

        fake = FakeServarr("radarr")
        fake.profiles = [p for p in fake.profiles if p["id"] == ULTRA_HD]
        posted: list[dict] = []

        class Radarr:
            """RadarrClient minimal branché sur le faux Radarr."""

            def __init__(self, **_kw) -> None:
                self._c = fake.client()

            async def lookup_movie(self, _term):
                return [_lookup("Vaiana 2", ["Animation", "Family"], 4242)]

            async def get_movies(self):
                return []

            async def get_root_folders(self):
                return [{"path": "/movies"}]

            async def get_quality_profiles(self):
                return await self._c.get("/qualityprofile")

            async def add_movie(self, payload):
                posted.append(payload)
                return {"id": 1, **payload}

            async def get(self, *a, **k):
                return await self._c.get(*a, **k)

            async def post(self, *a, **k):
                return await self._c.post(*a, **k)

            async def put(self, *a, **k):
                return await self._c.put(*a, **k)

            async def close(self):
                await self._c.close()

        monkeypatch.setattr(rs, "RadarrClient", Radarr)
        # Même base que l'appli de test
        async for session in app.dependency_overrides[get_db]():
            session.add(
                Service(name="Radarr", type="radarr", url="http://r", api_key=encrypt_api_key("k"))
            )
            req = MediaRequest(
                type="movie", title="Vaiana 2", tmdb_id=4242, target_service="radarr"
            )
            session.add(req)
            await session.flush()
            await rs._send_to_arr(session, req)
            assert req.status == "searching"

        (sent,) = posted
        profile = next(p for p in fake.profiles if p["id"] == sent["qualityProfileId"])
        assert profile["name"] == f"{TRASH_VF} · VFF"
        assert sent["addOptions"] == {"searchForMovie": True}  # 1re recherche déjà bonne


# ── Version choisie à la main au moment de l'ajout ─────────────


@pytest.fixture
def radarr_stub(monkeypatch):
    """RadarrClient minimal branché sur le faux Radarr (profil de départ Ultra-HD)."""
    import app.services.request_service as rs

    fake = FakeServarr("radarr")
    fake.profiles = [p for p in fake.profiles if p["id"] == ULTRA_HD]
    state = {"posted": [], "genres": ["Drama"]}

    class Radarr:
        def __init__(self, **_kw) -> None:
            self._c = fake.client()

        async def lookup_movie(self, _term):
            return [_lookup("Le film", state["genres"], 5151)]

        async def get_movies(self):
            return []

        async def get_root_folders(self):
            return [{"path": "/movies"}]

        async def get_quality_profiles(self):
            return await self._c.get("/qualityprofile")

        async def add_movie(self, payload):
            state["posted"].append(payload)
            return {"id": 1, **payload}

        async def get(self, *a, **k):
            return await self._c.get(*a, **k)

        async def post(self, *a, **k):
            return await self._c.post(*a, **k)

        async def put(self, *a, **k):
            return await self._c.put(*a, **k)

        async def close(self):
            await self._c.close()

    monkeypatch.setattr(rs, "RadarrClient", Radarr)
    return fake, state


async def _add_radarr_service() -> None:
    from app.database import get_db
    from app.main import app
    from app.models.service import Service
    from app.services.encryption import encrypt_api_key

    async for session in app.dependency_overrides[get_db]():
        session.add(
            Service(name="Radarr", type="radarr", url="http://r", api_key=encrypt_api_key("k"))
        )


@pytest.mark.usefixtures("no_log")
class TestApplyChoice:
    async def test_choice_sets_the_profile(self) -> None:
        fake = FakeServarr("radarr")
        payload = _payload()
        item = _lookup("Dune", ["Science Fiction"])
        result = await vr.apply_choice(
            fake.client(), "movie", payload, item, {"language": "vf", "dub": "france"}
        )
        assert result["applied"] and result["warning"] is None
        assert result["version"] == {"language": "vf", "quality": "2160p", "dub": "france"}
        profile = next(p for p in fake.profiles if p["id"] == payload["qualityProfileId"])
        assert profile["name"] == f"{TRASH_VF} · VFF"
        assert vr.decided_recently("movie", item)  # le webhook ne repassera pas derrière

    async def test_unavailable_choice_keeps_the_usual_profile(self) -> None:
        fake = FakeServarr("radarr")
        payload = _payload()
        result = await vr.apply_choice(
            fake.client(), "movie", payload, _lookup("A", []), {"language": "vostfr"}
        )
        assert not result["applied"] and "TRaSH" in result["warning"]
        assert payload["qualityProfileId"] == ULTRA_HD

    async def test_radarr_down_keeps_the_usual_profile(self) -> None:
        class Broken:
            async def get(self, *_a, **_k):
                raise RuntimeError("injoignable")

        payload = _payload()
        result = await vr.apply_choice(
            Broken(), "movie", payload, _lookup("A", []), {"language": "vf"}
        )
        assert not result["applied"] and result["warning"] == vr.CHOICE_FALLBACK
        assert payload["qualityProfileId"] == ULTRA_HD


@pytest.mark.usefixtures("no_log")
class TestAddWithVersion:
    async def test_chosen_version_is_applied_and_reported(
        self, client: AsyncClient, auth_headers: dict, radarr_stub
    ) -> None:
        fake, state = radarr_stub
        await _add_radarr_service()
        resp = await client.post(
            "/api/requests",
            json={
                "title": "Le film",
                "type": "movie",
                "tmdb_id": 5151,
                "version": {"language": "vf", "dub": "france", "quality": None},
            },
            headers=auth_headers,
        )
        assert resp.status_code == 201, resp.text
        body = resp.json()
        assert body["status"] == "searching"
        assert body["version"]["label"] == "VF (VFF) · 4K" and body["version"]["rule"] is None
        assert body["version_warning"] is None
        (sent,) = state["posted"]
        profile = next(p for p in fake.profiles if p["id"] == sent["qualityProfileId"])
        assert profile["name"] == f"{TRASH_VF} · VFF"
        # Relancer la demande depuis le suivi redonne la même version
        listed = (await client.get("/api/requests", headers=auth_headers)).json()
        assert listed["items"][0]["quality_profile"] == f"{TRASH_VF} · VFF"

    async def test_choice_beats_the_rules(
        self, client: AsyncClient, auth_headers: dict, radarr_stub
    ) -> None:
        """Dessin animé (règle → VF) ajouté exprès en VO : la VO l'emporte."""
        fake, state = radarr_stub
        state["genres"] = ["Animation", "Family"]
        await _add_radarr_service()
        resp = await client.post(
            "/api/requests",
            json={
                "title": "Le film",
                "type": "movie",
                "tmdb_id": 5151,
                "version": {"language": "vostfr"},
            },
            headers=auth_headers,
        )
        body = resp.json()
        assert body["version"] is None and "TRaSH" in body["version_warning"]
        # Pas de VF « par règle » en douce : profil habituel
        assert state["posted"][0]["qualityProfileId"] == ULTRA_HD

    async def test_without_choice_the_rule_is_reported(
        self, client: AsyncClient, auth_headers: dict, radarr_stub
    ) -> None:
        _fake, state = radarr_stub
        state["genres"] = ["Animation"]
        await _add_radarr_service()
        resp = await client.post(
            "/api/requests",
            json={"title": "Le film", "type": "movie", "tmdb_id": 5151},
            headers=auth_headers,
        )
        body = resp.json()
        assert body["version"]["rule"] == "Animation & famille"
        assert body["version"]["label"] == "VF (VFF) · 4K"

    async def test_no_rule_no_version(
        self, client: AsyncClient, auth_headers: dict, radarr_stub
    ) -> None:
        await _add_radarr_service()
        resp = await client.post(
            "/api/requests",
            json={"title": "Le film", "type": "movie", "tmdb_id": 5151},
            headers=auth_headers,
        )
        body = resp.json()
        assert body["version"] is None and body["version_warning"] is None

    async def test_invalid_version_is_a_422(self, client: AsyncClient, auth_headers: dict) -> None:
        resp = await client.post(
            "/api/requests",
            json={"title": "X", "type": "movie", "version": {"language": "klingon"}},
            headers=auth_headers,
        )
        assert resp.status_code == 422


# ── API ────────────────────────────────────────────────────────


class TestRulesApi:
    async def test_read_default_then_save(self, client: AsyncClient, auth_headers: dict) -> None:
        resp = await client.get("/api/media-version/rules", headers=auth_headers)
        assert resp.status_code == 200, resp.text
        body = resp.json()
        assert body["saved"] is False and body["rules"][0]["id"] == "enfants"

        body["rules"][0]["quality"] = "1080p"
        body["rules"].append(
            {
                "id": "docs",
                "name": "Documentaires",
                "enabled": True,
                "media_types": ["movie"],
                "genres": ["Documentary"],
                "exclude_genres": [],
                "language": "vostfr",
                "dub": "any",
                "quality": None,
            }
        )
        resp = await client.put(
            "/api/media-version/rules",
            json={k: body[k] for k in ("enabled", "external", "rules")},
            headers=auth_headers,
        )
        assert resp.status_code == 200, resp.text
        saved = json.loads(vr.rules_path().read_text())
        assert [r["id"] for r in saved["rules"]] == ["enfants", "docs"]
        assert (await client.get("/api/media-version/rules", headers=auth_headers)).json()["saved"]

    async def test_invalid_rule_is_a_422(self, client: AsyncClient, auth_headers: dict) -> None:
        resp = await client.put(
            "/api/media-version/rules",
            json={
                "rules": [
                    {
                        "id": "Pas Bon",
                        "name": "x",
                        "media_types": ["movie"],
                        "genres": ["A"],
                        "language": "vf",
                    }
                ]
            },
            headers=auth_headers,
        )
        assert resp.status_code == 422
        assert not vr.rules_path().exists()

    async def test_requires_login(self, client: AsyncClient) -> None:
        assert (await client.get("/api/media-version/rules")).status_code in (401, 403)
        assert (await client.put("/api/media-version/rules", json={})).status_code in (401, 403)
