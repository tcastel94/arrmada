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
        ...over,
    };
}

function guest(over: Record<string, unknown> = {}) {
    return {
        id: 1,
        name: "Mamie",
        username: "mamie",
        libraries: ["lib-movies"],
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
    await form.getByLabel("Toute la médiathèque").uncheck();
    await form.getByLabel("Films").check();
    await expect(form.getByText("Appareils connectés en même temps")).toBeVisible();
    await form.getByRole("button", { name: "Inviter" }).click();

    const invitation = page.getByTestId("invitation");
    await expect(invitation).toContainText("Identifiant : mamie");
    await expect(invitation).toContainText("k7mp-x3rw-9hbd-t4qn");
    await expect(page.getByText("ne sera plus affiché")).toBeVisible();
    await expect(page.getByRole("button", { name: "Copier" })).toBeVisible();
    expect(posted).toEqual({ name: "Mamie", libraries: ["lib-movies"], max_bitrate: 8_000_000, max_sessions: 2, expires_at: null });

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
                        guest({ id: 2, name: "Paul", username: "paul", libraries: [], state: "expired", expires_at: "2026-01-01T00:00:00+00:00" }),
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
