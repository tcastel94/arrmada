/**
 * Réglages › Partages (ADR-024) : inviter un proche à regarder depuis chez lui.
 * ----------------------------------------------------------------
 * Trois parcours : sans adresse publique on ne peut pas inviter (et on sait
 * pourquoi) ; la création montre le texte d'invitation une seule fois ; un
 * compte supprimé à la main dans Jellyfin et un plafond de débit ignoré se
 * voient à l'écran.
 */
import { expect, test } from "@playwright/test";
import { mockApi } from "./api-mock";

const LIBRARIES = [
    { id: "lib-movies", name: "Films", type: "movies" },
    { id: "lib-shows", name: "Séries", type: "tvshows" },
];

function overview(over: Record<string, unknown> = {}) {
    return {
        public_url: "https://films.exemple.fr",
        jellyfin: { configured: true, reachable: true, version: "10.10.3", error: null, known_proxies: true },
        libraries: LIBRARIES,
        max_guests: 10,
        defaults: { max_bitrate: 8_000_000, max_sessions: 2 },
        items: [],
        lists: [],
        max_lists: 20,
        ...over,
    };
}

function guest(over: Record<string, unknown> = {}) {
    return {
        id: 1,
        name: "Mamie",
        username: "mamie",
        libraries: ["lib-movies"],
        scope: "libraries",
        titles: [],
        lists: [],
        blocked_reason: null,
        max_bitrate: 8_000_000,
        max_sessions: 2,
        expires_at: null,
        disabled: false,
        state: "active",
        last_activity: null,
        created_at: "2026-12-09T10:00:00+00:00",
        ...over,
    };
}

const INVITATION =
    "Salut ! Pour regarder mes films et séries :\n" +
    "1. Installe l'appli « Jellyfin » sur ta TV, ton téléphone ou ta tablette.\n" +
    "2. Serveur : https://films.exemple.fr\n" +
    "3. Identifiant : mamie\n" +
    "4. Mot de passe : k7mp-x3rw-9hbd-t4qn";

test("sans adresse publique : pas d'invitation possible, et le guide dit quoi faire", async ({ page }) => {
    await mockApi(page, [[/^\/api\/shares$/, () => overview({ public_url: null })]]);
    await page.goto("/settings/partages");

    await expect(page.getByRole("button", { name: "Inviter quelqu'un" })).toBeDisabled();
    await expect(page.getByTestId("invite-blocked")).toContainText("adresse");
    const guide = page.getByTestId("public-url-guide");
    await expect(guide).toContainText("reverse proxy");
    await expect(guide).toContainText("jamais");
    // Rappel d'usage, toujours présent
    await expect(page.getByText("copie privée")).toBeVisible();
});

test("créer un invité : le texte d'invitation s'affiche une seule fois", async ({ page }) => {
    let items: ReturnType<typeof guest>[] = [];
    let posted: Record<string, unknown> | null = null;
    await mockApi(page, [[/^\/api\/shares$/, () => overview({ items })]]);
    await page.route(/\/api\/shares$/, async (route) => {
        if (route.request().method() !== "POST") return route.fallback();
        posted = route.request().postDataJSON() as Record<string, unknown>;
        items = [guest()];
        return route.fulfill({
            status: 201,
            contentType: "application/json",
            body: JSON.stringify({ share: items[0], password: "k7mp-x3rw-9hbd-t4qn", invitation: INVITATION }),
        });
    });

    await page.goto("/settings/partages");
    await expect(page.getByText("Aucun invité pour l'instant")).toBeVisible();
    await page.getByRole("button", { name: "Inviter quelqu'un" }).click();

    const form = page.getByRole("dialog");
    await form.getByLabel("Prénom").fill("Mamie");
    // Par défaut : toute la médiathèque. On restreint aux films.
    await expect(form.getByLabel("Toute la médiathèque")).toBeChecked();
    await form.getByLabel("Certaines bibliothèques").check();
    await form.getByLabel("Films").check();
    await expect(form.getByText("Appareils connectés en même temps")).toBeVisible();
    await form.getByRole("button", { name: "Inviter" }).click();

    const invitation = page.getByTestId("invitation");
    await expect(invitation).toContainText("Identifiant : mamie");
    await expect(invitation).toContainText("k7mp-x3rw-9hbd-t4qn");
    await expect(page.getByText("ne sera plus affiché")).toBeVisible();
    await expect(page.getByRole("button", { name: "Copier" })).toBeVisible();
    expect(posted).toEqual({ name: "Mamie", scope: "libraries", libraries: ["lib-movies"], max_bitrate: 8_000_000, max_sessions: 2, expires_at: null });

    await page.getByRole("button", { name: "J'ai noté" }).click();
    await expect(page.getByTestId("invitation")).toHaveCount(0);
    const row = page.getByTestId("guest-1");
    await expect(row).toContainText("Mamie");
    await expect(row).toContainText("Films");
    await expect(row).toContainText("8 Mb/s · 2 appareils");
    await expect(row).toContainText("Actif");
});

test("compte supprimé dans Jellyfin et plafond de débit ignoré : visibles à l'écran", async ({ page }) => {
    await mockApi(page, [
        [
            /^\/api\/shares$/,
            () =>
                overview({
                    jellyfin: { configured: true, reachable: true, version: "10.10.3", error: null, known_proxies: false },
                    items: [
                        guest({ state: "missing" }),
                        guest({ id: 2, name: "Paul", username: "paul", libraries: [], scope: "all", state: "expired", expires_at: "2026-01-01T00:00:00+00:00" }),
                        guest({ id: 3, name: "Léa", username: "lea", state: "suspended", disabled: true }),
                        guest({ id: 4, name: "Zoé", username: "zoe", state: "locked" }),
                    ],
                }),
        ],
    ]);
    await page.goto("/settings/partages");

    await expect(page.getByTestId("guest-1")).toContainText("Introuvable dans Jellyfin");
    await expect(page.getByTestId("guest-2")).toContainText("Expiré");
    await expect(page.getByTestId("guest-2")).toContainText("Toute la médiathèque");
    await expect(page.getByTestId("guest-3")).toContainText("Suspendu");
    // Bloqué par Jellyfin après trop de mots de passe faux : on le dit, et on peut débloquer
    await expect(page.getByTestId("guest-4")).toContainText("Bloqué dans Jellyfin");
    await expect(page.getByRole("button", { name: "Débloquer Zoé" })).toBeVisible();
    await expect(page.getByTestId("bitrate-notice")).toContainText("Aucun proxy connu");
    // Un compte introuvable ne se modifie plus : il ne reste qu'à le supprimer
    await expect(page.getByRole("button", { name: "Modifier Mamie" })).toHaveCount(0);
    await expect(page.getByRole("button", { name: "Supprimer Mamie" })).toBeVisible();
});

test("Jellyfin éteint : l'erreur s'affiche, la liste reste", async ({ page }) => {
    await mockApi(page, [
        [
            /^\/api\/shares$/,
            () =>
                overview({
                    jellyfin: { configured: true, reachable: false, version: null, error: "Jellyfin ne répond pas (http://jellyfin:8096) : vérifie qu'il est démarré.", known_proxies: null },
                    libraries: [],
                    items: [guest({ state: "unknown" })],
                }),
        ],
    ]);
    await page.goto("/settings/partages");

    await expect(page.getByRole("alert").filter({ hasText: "Jellyfin ne répond pas" })).toBeVisible();
    await expect(page.getByTestId("guest-1")).toContainText("État inconnu");
    await expect(page.getByRole("button", { name: "Inviter quelqu'un" })).toBeDisabled();
});

test.describe("à l'ouest de Greenwich", () => {
    // La date de fin se lit et s'écrit dans le fuseau du navigateur : modifier un
    // invité sans toucher à la date ne doit pas la décaler d'un jour.
    test.use({ timezoneId: "America/New_York" });

    test("modifier un invité garde sa date de fin", async ({ page }) => {
        // 15 décembre 23:59:59 à New York = 16 décembre 04:59:59 UTC
        const item = guest({ expires_at: "2026-12-16T04:59:59+00:00" });
        let patched: Record<string, unknown> | null = null;
        await mockApi(page, [[/^\/api\/shares$/, () => overview({ items: [item] })]]);
        await page.route(/\/api\/shares\/1$/, async (route) => {
            patched = route.request().postDataJSON() as Record<string, unknown>;
            return route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify(item) });
        });

        await page.goto("/settings/partages");
        await page.getByRole("button", { name: "Modifier Mamie" }).click();
        const form = page.getByRole("dialog");
        await expect(form.getByLabel("Fin de l'accès (facultatif)")).toHaveValue("2026-12-15");
        await form.getByRole("button", { name: "Enregistrer" }).click();

        await expect(page.getByText("Invité enregistré")).toBeVisible();
        expect(patched).toMatchObject({ expires_at: "2026-12-16T04:59:59.000Z" });
    });
});

// ── Partage titre par titre ─────────────────────────────────────

const ROI_LION = { type: "movie", id: 8587, title: "Le Roi lion", year: 1994 };
const EXPANSE = { type: "series", id: 280619, title: "The Expanse", year: 2015 };

/** Invité limité à une sélection de titres. */
function titlesGuest(titles: Record<string, unknown>[] = [], over: Record<string, unknown> = {}) {
    return guest({ scope: "titles", libraries: [], titles, ...over });
}

/** Résultat de recherche tel que le rend /api/media (pour une série, `tmdb_id` porte l'identifiant TVDB). */
const MEDIA = [
    { id: "radarr-1", type: "movie", tmdb_id: 8587, title: "Le Roi lion", year: 1994 },
    { id: "sonarr-1", type: "series", tmdb_id: 280619, title: "Le Roi des ombres", year: 2015 },
];

test("créer un invité limité à des titres : on enchaîne sur le choix des titres", async ({ page }) => {
    let items: ReturnType<typeof guest>[] = [];
    let posted: Record<string, unknown> | null = null;
    await mockApi(page, [[/^\/api\/shares$/, () => overview({ items })]]);
    await page.route(/\/api\/shares$/, async (route) => {
        if (route.request().method() !== "POST") return route.fallback();
        posted = route.request().postDataJSON() as Record<string, unknown>;
        items = [titlesGuest()];
        return route.fulfill({
            status: 201,
            contentType: "application/json",
            body: JSON.stringify({ share: { ...items[0], sync: "ok" }, password: "k7mp-x3rw-9hbd-t4qn", invitation: INVITATION }),
        });
    });

    await page.goto("/settings/partages");
    await page.getByRole("button", { name: "Inviter quelqu'un" }).click();
    const form = page.getByRole("dialog");
    await form.getByLabel("Prénom").fill("Mamie");
    await form.getByLabel("Une sélection de titres").check();
    await expect(form.getByText("Tu choisiras les titres juste après.")).toBeVisible();
    await expect(form.getByLabel("Films")).toHaveCount(0);
    await form.getByRole("button", { name: "Inviter" }).click();

    await expect(page.getByTestId("invitation")).toContainText("Identifiant : mamie");
    expect(posted).toEqual({ name: "Mamie", scope: "titles", libraries: [], max_bitrate: 8_000_000, max_sessions: 2, expires_at: null });
    await page.getByRole("button", { name: "J'ai noté" }).click();
    // L'invité ne voit encore rien : on propose tout de suite de choisir ses titres.
    await expect(page.getByRole("dialog", { name: "Titres de Mamie" })).toBeVisible();
});

test("choisir les titres d'un invité : recherche, ajout, enregistrement", async ({ page }) => {
    let item = titlesGuest();
    let patched: Record<string, unknown> | null = null;
    let searched = "";
    await mockApi(page, [
        [/^\/api\/shares$/, () => overview({ items: [item] })],
        [
            /^\/api\/media$/,
            (url) => {
                searched = url.searchParams.get("search") ?? "";
                return { items: MEDIA, pagination: { page: 1, per_page: 20, total: 2, total_pages: 1 } };
            },
        ],
    ]);
    await page.route(/\/api\/shares\/1$/, async (route) => {
        patched = route.request().postDataJSON() as Record<string, unknown>;
        item = titlesGuest([{ ...ROI_LION, available: true }]);
        return route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify({ ...item, sync: "pending" }) });
    });

    await page.goto("/settings/partages");
    const row = page.getByTestId("guest-1");
    await expect(row).toContainText("Sélection : aucun titre");
    await expect(row).toContainText("Aucun titre choisi : cet invité ne voit rien pour l'instant.");

    await page.getByRole("button", { name: "Choisir les titres de Mamie" }).click();
    const dialog = page.getByRole("dialog", { name: "Titres de Mamie" });
    await dialog.getByLabel("Rechercher un film ou une série").fill("roi");
    const result = dialog.getByTestId("result-movie-8587");
    await expect(result).toContainText("Le Roi lion");
    await expect(result).toContainText("1994");
    expect(searched).toBe("roi");
    await result.getByRole("button", { name: "Ajouter Le Roi lion" }).click();
    await expect(dialog.getByTestId("picked-movie-8587")).toContainText("Le Roi lion");
    // Déjà choisi : on ne peut pas l'ajouter deux fois.
    await expect(result.getByRole("button")).toBeDisabled();
    await expect(dialog.getByText("1 titre choisi")).toBeVisible();
    await dialog.getByRole("button", { name: "Enregistrer" }).click();

    await expect(dialog).toHaveCount(0);
    expect(patched).toEqual({ titles: [ROI_LION], lists: [] });
    // Jellyfin n'a pas tout appliqué : on le dit, sans alarmer.
    await expect(page.getByText("Jellyfin n'a pas tout appliqué")).toBeVisible();
    await expect(row).toContainText("Sélection : 1 titre");
});

test("titre pas encore disponible : signalé, et retirable", async ({ page }) => {
    const item = titlesGuest([
        { ...ROI_LION, available: false },
        { ...EXPANSE, available: true },
    ]);
    let patched: Record<string, unknown> | null = null;
    await mockApi(page, [[/^\/api\/shares$/, () => overview({ items: [item] })]]);
    await page.route(/\/api\/shares\/1$/, async (route) => {
        patched = route.request().postDataJSON() as Record<string, unknown>;
        return route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify({ ...item, sync: "ok" }) });
    });

    await page.goto("/settings/partages");
    await expect(page.getByTestId("guest-1")).toContainText("Sélection : 2 titres");
    await page.getByRole("button", { name: "Choisir les titres de Mamie" }).click();
    const dialog = page.getByRole("dialog", { name: "Titres de Mamie" });
    await expect(dialog.getByTestId("picked-movie-8587")).toContainText("pas encore disponible");
    await expect(dialog.getByTestId("picked-series-280619")).not.toContainText("pas encore disponible");
    await dialog.getByRole("button", { name: "Retirer Le Roi lion" }).click();
    await expect(dialog.getByTestId("picked-movie-8587")).toHaveCount(0);
    await dialog.getByRole("button", { name: "Enregistrer" }).click();

    await expect(page.getByText("Sélection enregistrée")).toBeVisible();
    expect(patched).toEqual({ titles: [EXPANSE], lists: [] });
});

test("invité bloqué par sécurité : l'état et la raison s'affichent", async ({ page }) => {
    const reason = "Jellyfin montre à cet invité plus de titres que sa sélection : son compte est coupé par sécurité.";
    await mockApi(page, [[/^\/api\/shares$/, () => overview({ items: [titlesGuest([{ ...ROI_LION, available: true }], { state: "blocked", blocked_reason: reason })] })]]);
    await page.goto("/settings/partages");

    const row = page.getByTestId("guest-1");
    await expect(row).toContainText("Bloqué par sécurité");
    await expect(row).toContainText(reason);
});

// ── Listes de titres réutilisables ──────────────────────────────

const KIDS = { id: 7, name: "Dessins animés", titles: [ROI_LION, EXPANSE], guests: 0 };

test("créer une liste : un nom, puis on enchaîne sur le choix de ses titres", async ({ page }) => {
    let lists: (typeof KIDS)[] = [];
    let posted: unknown = null;
    let patched: unknown = null;
    await mockApi(page, [
        [/^\/api\/shares$/, () => overview({ lists })],
        [/^\/api\/media$/, () => ({ items: MEDIA })],
    ]);
    await page.route(/\/api\/shares\/lists(\/7)?$/, async (route) => {
        const req = route.request();
        if (req.method() === "POST") {
            posted = req.postDataJSON();
            lists = [{ ...KIDS, titles: [] }];
            return route.fulfill({ status: 201, contentType: "application/json", body: JSON.stringify(lists[0]) });
        }
        patched = req.postDataJSON();
        lists = [{ ...KIDS, titles: [ROI_LION] }];
        return route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify({ ...lists[0], sync: "ok" }) });
    });

    await page.goto("/settings/partages");
    await expect(page.getByText("Aucune liste pour l'instant")).toBeVisible();
    await page.getByRole("button", { name: "Nouvelle liste" }).click();
    await page.getByLabel("Nom de la liste").fill("Dessins animés");
    await page.getByRole("button", { name: "Créer" }).click();

    const picker = page.getByRole("dialog", { name: "Titres de la liste Dessins animés" });
    await expect(picker).toContainText("Personne n'est encore abonné");
    expect(posted).toEqual({ name: "Dessins animés" });
    await picker.getByLabel("Rechercher un film ou une série").fill("roi");
    await picker.getByRole("button", { name: "Ajouter Le Roi lion" }).click();
    await picker.getByRole("button", { name: "Enregistrer" }).click();

    await expect(page.getByText("Liste enregistrée")).toBeVisible();
    expect(patched).toEqual({ titles: [ROI_LION] });
    const row = page.getByTestId("list-7");
    await expect(row).toContainText("Dessins animés");
    await expect(row).toContainText("1 titre · aucun invité abonné");
});

test("abonner un invité à une liste : ses titres s'ajoutent aux siens", async ({ page }) => {
    let item = titlesGuest([{ ...ROI_LION, available: true }]);
    let patched: unknown = null;
    await mockApi(page, [[/^\/api\/shares$/, () => overview({ items: [item], lists: [{ ...KIDS, guests: item.lists.length }] })]]);
    await page.route(/\/api\/shares\/1$/, async (route) => {
        patched = route.request().postDataJSON();
        item = titlesGuest([{ ...ROI_LION, available: true }], { lists: [7] });
        return route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify({ ...item, sync: "ok" }) });
    });

    await page.goto("/settings/partages");
    const row = page.getByTestId("guest-1");
    await expect(row).toContainText("Sélection : 1 titre");
    await page.getByRole("button", { name: "Choisir les titres de Mamie" }).click();
    const dialog = page.getByRole("dialog", { name: "Titres de Mamie" });
    await expect(dialog.getByLabel("Dessins animés")).not.toBeChecked();
    await dialog.getByLabel("Dessins animés").check();
    await dialog.getByRole("button", { name: "Enregistrer" }).click();

    await expect(page.getByText("Sélection enregistrée")).toBeVisible();
    expect(patched).toEqual({ titles: [ROI_LION], lists: [7] });
    // Le Roi lion est à la fois dans ses titres et dans la liste : compté une fois.
    await expect(row).toContainText("Sélection : 2 titres (liste : Dessins animés)");
    await expect(page.getByTestId("list-7")).toContainText("2 titres · 1 invité abonné");
});

test("invité sans titre propre mais abonné à une liste : pas d'alerte « ne voit rien »", async ({ page }) => {
    await mockApi(page, [[/^\/api\/shares$/, () => overview({ items: [titlesGuest([], { lists: [7] })], lists: [{ ...KIDS, guests: 1 }] })]]);
    await page.goto("/settings/partages");
    await expect(page.getByTestId("guest-1")).toContainText("Sélection : 2 titres");
    await expect(page.getByText("cet invité ne voit rien")).toHaveCount(0);
});

test("supprimer une liste : on prévient que les abonnés perdent ses titres", async ({ page }) => {
    let lists = [{ ...KIDS, guests: 2 }];
    let deleted = false;
    await mockApi(page, [[/^\/api\/shares$/, () => overview({ lists })]]);
    await page.route(/\/api\/shares\/lists\/7$/, async (route) => {
        deleted = route.request().method() === "DELETE";
        lists = [];
        return route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify({ status: "ok" }) });
    });

    await page.goto("/settings/partages");
    await page.getByRole("button", { name: "Supprimer la liste Dessins animés" }).click();
    const confirm = page.getByRole("dialog");
    await expect(confirm).toContainText("2 invités y sont abonnés");
    await confirm.getByRole("button", { name: "Supprimer" }).click();

    await expect(page.getByText("Liste supprimée")).toBeVisible();
    expect(deleted).toBe(true);
    await expect(page.getByTestId("list-7")).toHaveCount(0);
});
