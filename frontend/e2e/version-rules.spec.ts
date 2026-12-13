/**
 * Versions automatiques (Paramètres › Versions automatiques).
 * ----------------------------------------------------------------
 * Réponses au format de /api/media-version/rules (tests backend
 * test_version_rules.py). Chaque modification renvoie la liste entière
 * (PUT), le test vérifie ce que l'interface envoie.
 */
import { expect, test, type Page } from "@playwright/test";
import { mockApi } from "./api-mock";

const KIDS = {
    id: "enfants",
    name: "Animation & famille",
    enabled: true,
    media_types: ["movie", "series"],
    genres: ["Animation", "Family", "Children", "Kids"],
    exclude_genres: ["Anime"],
    language: "vf",
    dub: "france",
    quality: null,
};

const DEFAULT = { enabled: true, external: true, rules: [KIDS] };

/** API des règles avec état ; `puts` reçoit chaque configuration envoyée. */
async function mockRules(page: Page, puts: Record<string, unknown>[]) {
    let current: Record<string, unknown> = { ...DEFAULT, saved: false, default: DEFAULT };
    await mockApi(page, [[/^\/api\/media-version\/rules$/, () => current]]);
    await page.route(/\/api\/media-version\/rules$/, async (route) => {
        if (route.request().method() !== "PUT") return route.fallback();
        const body = route.request().postDataJSON();
        puts.push(body);
        current = { ...body, saved: true, default: DEFAULT };
        return route.fulfill({ status: 200, contentType: "application/json", body: JSON.stringify(current) });
    });
}

test("la règle par défaut : enfants en VF (VFF), qualité habituelle, anime exclu", async ({ page }) => {
    await mockRules(page, []);
    await page.goto("/settings/versions");

    const rules = page.getByRole("list", { name: "Règles" });
    await expect(rules.getByText("Animation & famille")).toBeVisible();
    await expect(rules.getByText("→ VF (VFF)")).toBeVisible();
    await expect(rules.getByText("qualité habituelle")).toBeVisible();
    await expect(rules.getByText(/Animation, Famille, Enfants, Jeunesse · sauf Anime/)).toBeVisible();
});

test("ajouter une règle « Documentaires → VOSTFR 1080p, films seulement »", async ({ page }) => {
    const puts: Record<string, unknown>[] = [];
    await mockRules(page, puts);
    await page.goto("/settings/versions");

    await page.getByRole("button", { name: "Ajouter", exact: true }).click();
    const dialog = page.getByRole("dialog");
    await dialog.getByLabel("Nom").fill("Documentaires");
    await dialog.getByRole("button", { name: "Séries", exact: true }).click(); // décoche les séries
    await dialog.getByRole("group", { name: "Genres" }).getByRole("button", { name: "Documentaire" }).click();
    await dialog.getByRole("radio", { name: /^VOSTFR/ }).click();
    await dialog.getByRole("radio", { name: "1080p" }).click();
    await dialog.getByRole("button", { name: "Enregistrer" }).click();

    await expect(dialog).toBeHidden();
    expect(puts).toHaveLength(1);
    const rules = puts[0].rules as Record<string, unknown>[];
    expect(rules).toHaveLength(2);
    expect(rules[1]).toMatchObject({
        id: "documentaires",
        name: "Documentaires",
        media_types: ["movie"],
        genres: ["Documentary"],
        language: "vostfr",
        dub: "any",
        quality: "1080p",
    });
    await expect(page.getByRole("list", { name: "Règles" }).getByText("→ VOSTFR · 1080p")).toBeVisible();
});

test("désactiver une règle et les ajouts hors d'ArrMada", async ({ page }) => {
    const puts: Record<string, unknown>[] = [];
    await mockRules(page, puts);
    await page.goto("/settings/versions");

    await page.getByRole("switch", { name: "Activer Animation & famille" }).click();
    await expect.poll(() => puts.length).toBe(1);
    expect((puts[0].rules as { enabled: boolean }[])[0].enabled).toBe(false);

    await page.getByRole("switch", { name: "Aussi pour les ajouts hors d'ArrMada" }).click();
    await expect.poll(() => puts.length).toBe(2);
    expect(puts[1].external).toBe(false);
});
