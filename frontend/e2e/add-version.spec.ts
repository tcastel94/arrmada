/**
 * Choisir la version AU MOMENT D'AJOUTER un film (Rechercher & Ajouter).
 * ----------------------------------------------------------------
 * Réponses au format de POST /api/requests (tests backend
 * test_version_rules.py::TestAddWithVersion) : le serveur renvoie la
 * version retenue, que la notification affiche.
 */
import { expect, test, type Page } from "@playwright/test";
import { mockApi } from "./api-mock";

const LOOKUP = {
    title: "Vaiana 2", year: 2024, tmdb_id: 1241982, tvdb_id: null, overview: "La suite.", poster_url: null,
    type: "movie", in_library: false, arr_id: null,
};

const DETAIL = {
    tmdb_id: 1241982, title: "Vaiana 2", type: "movie", year: "2024", release_date: "2024-11-27", overview: "La suite.",
    rating: 7, rating_source: "tmdb", vote_count: 100, runtime: 100, poster_url: null, backdrop_url: null,
    genres: ["Animation", "Familial"], cast: [], director: null, trailer_key: null, in_library: false, library_item: null,
};

/** Recherche + fiche TMDB ; `posts` reçoit chaque demande envoyée. */
async function mockSearch(page: Page, posts: Record<string, unknown>[]) {
    await mockApi(page, [
        [/^\/api\/requests\/lookup$/, (url) => (url.searchParams.get("type") === "movie" && url.searchParams.get("q") === "vaiana" ? [LOOKUP] : [])],
        [/^\/api\/search$/, () => ({ query: "vaiana", library: { items: [], total: 0 }, indexers: { items: [], total: 0 } })],
        [/^\/api\/recommendations\/details\/movie\/1241982$/, () => DETAIL],
    ]);
    await page.route(/\/api\/requests$/, async (route) => {
        if (route.request().method() !== "POST") return route.fallback();
        const body = route.request().postDataJSON();
        posts.push(body);
        const version = body.version
            ? { ...body.version, quality: body.version.quality ?? "1080p", label: "VF (VFF) · 1080p", profile: "[French MULTi.VF] HD Bluray + WEB · VFF", rule: null }
            : { language: "vf", dub: "france", quality: "1080p", label: "VF (VFF) · 1080p", profile: "x", rule: "Animation & famille" };
        return route.fulfill({
            status: 201,
            contentType: "application/json",
            body: JSON.stringify({ id: 1, title: body.title, type: "movie", status: "searching", target_service: "radarr", arr_id: 7, version, version_warning: null }),
        });
    });
}

test("fiche d'aperçu : « Version… » puis VF France, la notification le confirme", async ({ page }) => {
    const posts: Record<string, unknown>[] = [];
    await mockSearch(page, posts);
    await page.goto("/search?q=vaiana");

    // Clic sur l'affiche (pas sur le « + ») : la fiche d'aperçu s'ouvre
    await page.getByText("Vaiana 2", { exact: true }).first().click();
    await page.getByRole("button", { name: "Version…" }).click();

    const dialog = page.getByRole("dialog", { name: "Ajouter « Vaiana 2 »" });
    // Par défaut : automatique (les règles décident)
    await expect(dialog.getByRole("radio", { name: /^Automatique/ })).toBeChecked();
    await dialog.getByRole("radio", { name: /^Choisir la version/ }).click();
    await expect(dialog.getByRole("radio", { name: "France (VFF)" })).toBeChecked();
    await expect(dialog.getByRole("radio", { name: "Habituelle" })).toBeChecked();
    await dialog.getByRole("button", { name: "Ajouter", exact: true }).click();

    await expect(dialog).toBeHidden();
    expect(posts).toHaveLength(1);
    expect(posts[0]).toMatchObject({ title: "Vaiana 2", tmdb_id: 1241982, version: { language: "vf", dub: "france", quality: null } });
    await expect(page.getByText("En VF (VFF) · 1080p.", { exact: false })).toBeVisible();
});

test("ajout rapide « + » : pas de version envoyée, la règle appliquée est annoncée", async ({ page }) => {
    const posts: Record<string, unknown>[] = [];
    await mockSearch(page, posts);
    await page.goto("/search?q=vaiana");

    await page.getByRole("button", { name: "Ajouter « Vaiana 2 »", exact: true }).click();
    await expect.poll(() => posts.length).toBe(1);
    expect(posts[0].version).toBeNull();
    await expect(page.getByText("règle « Animation & famille »", { exact: false })).toBeVisible();
});

test("ajout manuel : choisir VOSTFR en 4K", async ({ page }) => {
    const posts: Record<string, unknown>[] = [];
    await mockSearch(page, posts);
    await page.goto("/search?q=zzzz");

    await page.getByRole("button", { name: "Ajouter manuellement" }).click();
    const dialog = page.getByRole("dialog", { name: "Ajout manuel" });
    await dialog.getByLabel("Titre").fill("Perfect Blue");
    await dialog.getByRole("radio", { name: /^Choisir la version/ }).click();
    await dialog.getByRole("radio", { name: /^VOSTFR/ }).click();
    await dialog.getByRole("radio", { name: "4K" }).click();
    await dialog.getByRole("button", { name: "Ajouter", exact: true }).click();

    await expect.poll(() => posts.length).toBe(1);
    expect(posts[0]).toMatchObject({ title: "Perfect Blue", version: { language: "vostfr", dub: "any", quality: "2160p" } });
});
