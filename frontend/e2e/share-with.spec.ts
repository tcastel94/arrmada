/**
 * Fiche d'un film › « Partager avec… » (ADR-024, § 7).
 * ----------------------------------------------------------------
 * Depuis le menu « ⋯ », on ajoute ou retire le titre de la sélection des
 * invités limités à des titres. Les invités qui voient déjà tout (ou des
 * bibliothèques entières) sont affichés grisés : on ne change pas leur
 * périmètre d'ici.
 */
import { expect, test } from "@playwright/test";
import { mockApi } from "./api-mock";

const DUNE_TITLE = { type: "movie", id: 438631, title: "Dune", year: 2021 };
const UP_TITLE = { type: "movie", id: 14160, title: "Là-haut", year: 2009 };

const MOVIE = {
    id: 20, type: "movie", title: "Dune", original_title: "Dune", year: 2021, overview: "Arrakis.", genres: [], runtime: 155,
    status: "released", monitored: true, has_file: true, size_on_disk: 0, added: null, path: "/films/Dune (2021)", certification: "",
    tmdb_id: 438631, ratings: {}, images: { poster: null, fanart: null, banner: null }, seasons: [], files: [], cast: [], crew: [],
}; // prettier-ignore

function guest(id: number, name: string, over: Record<string, unknown> = {}) {
    return {
        id, name, username: name.toLowerCase(), libraries: [], scope: "titles", titles: [], lists: [], blocked_reason: null,
        max_bitrate: 8_000_000, max_sessions: 2, expires_at: null, disabled: false, state: "active", last_activity: null,
        created_at: "2026-12-09T10:00:00+00:00", ...over,
    }; // prettier-ignore
}

/** Ce que la fiche demande toujours : le film, et l'état « vu / reprise » (vide ici). */
const PAGE: Parameters<typeof mockApi>[1] = [
    [/^\/api\/media\/movie\/20$/, () => MOVIE],
    [/^\/api\/kodi\/watch-summary$/, () => ({ movies: {}, series: {} })],
];

function shares(items: unknown[]) {
    return {
        public_url: "https://films.exemple.fr",
        jellyfin: { configured: true, reachable: true, version: "10.10.3", error: null, known_proxies: true },
        libraries: [], max_guests: 10, defaults: { max_bitrate: 8_000_000, max_sessions: 2 }, items, lists: [], max_lists: 20,
    }; // prettier-ignore
}

test("partager un film : cocher ajoute, décocher retire, les autres invités ne bougent pas", async ({ page }) => {
    const items = [
        guest(1, "Mamie", { titles: [{ ...UP_TITLE, available: true }] }),
        guest(2, "Paul", { titles: [{ ...DUNE_TITLE, available: true }, { ...UP_TITLE, available: true }] }),
        guest(3, "Tom", { titles: [{ ...UP_TITLE, available: true }] }),
        guest(4, "Zoe", { scope: "all" }),
        guest(5, "Lea", { scope: "libraries", libraries: ["lib-movies"] }),
    ]; // prettier-ignore
    const patched: Record<string, unknown> = {};
    await mockApi(page, [...PAGE, [/^\/api\/shares$/, () => shares(items)]]);
    await page.route(/\/api\/shares\/\d+$/, async (route) => {
        const id = new URL(route.request().url()).pathname.split("/").pop() as string;
        patched[id] = route.request().postDataJSON();
        return route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify({ ...guest(Number(id), "x"), sync: "ok" }) });
    });

    await page.goto("/media/movie/20");
    await page.getByRole("button", { name: "Plus d'actions" }).click();
    await page.getByRole("menuitem", { name: "Partager avec…" }).click();

    const dialog = page.getByRole("dialog", { name: "Partager « Dune » avec…" });
    await expect(dialog.getByLabel("Mamie")).not.toBeChecked();
    await expect(dialog.getByLabel("Paul")).toBeChecked(); // l'a déjà
    // Ceux qui ne sont pas en mode « sélection » : visibles, mais pas cochables d'ici
    await expect(dialog.getByTestId("share-with-4")).toContainText("Voit déjà toute la médiathèque");
    await expect(dialog.getByTestId("share-with-5")).toContainText("Limité à des bibliothèques entières");
    await expect(dialog.getByLabel("Zoe")).toHaveCount(0);
    // Rien de changé : rien à enregistrer
    await expect(dialog.getByRole("button", { name: "Enregistrer" })).toBeDisabled();

    await dialog.getByLabel("Mamie").check();
    await dialog.getByLabel("Paul").uncheck();
    await dialog.getByRole("button", { name: "Enregistrer" }).click();

    await expect(dialog).toHaveCount(0);
    await expect(page.getByText("Partage mis à jour")).toBeVisible();
    // Sélection complète renvoyée, sans l'indicateur calculé `available` ; Tom, inchangé, n'est pas touché
    expect(patched).toEqual({ "1": { titles: [UP_TITLE, DUNE_TITLE] }, "2": { titles: [UP_TITLE] } });
});

test("aucun invité limité à des titres : on explique où en créer un", async ({ page }) => {
    await mockApi(page, [...PAGE, [/^\/api\/shares$/, () => shares([guest(4, "Zoe", { scope: "all" })])]]);
    await page.goto("/media/movie/20");
    await page.getByRole("button", { name: "Plus d'actions" }).click();
    await page.getByRole("menuitem", { name: "Partager avec…" }).click();

    const dialog = page.getByRole("dialog", { name: "Partager « Dune » avec…" });
    await expect(dialog.getByText("Aucun invité n'est limité à une sélection de titres")).toBeVisible();
    await expect(dialog.getByRole("link", { name: "Réglages › Partages" })).toHaveAttribute("href", "/settings/partages");
});

test("titre sans identifiant : pas de partage proposé", async ({ page }) => {
    await mockApi(page, [[/^\/api\/media\/movie\/20$/, () => ({ ...MOVIE, tmdb_id: null })], ...PAGE]);
    await page.goto("/media/movie/20");
    await page.getByRole("button", { name: "Plus d'actions" }).click();
    await expect(page.getByRole("menuitem", { name: /Éditer/ })).toBeVisible();
    await expect(page.getByRole("menuitem", { name: "Partager avec…" })).toHaveCount(0);
});
