/**
 * Écran d'appoint, décors « Maison » et « Salle obscure » (ADR-026).
 * ----------------------------------------------------------------
 * Ce qui se casse sans bruit : une information que l'on ne connaît pas et
 * qu'on afficherait quand même (lampe injoignable montrée « éteinte »,
 * serveur éteint et rien ne le dit), un bouton qui enverrait une entité au
 * lieu d'un rang, un panneau qui sort de l'écran de la tablette.
 */
import { expect, test, type Page } from "@playwright/test";
import { mockApi } from "./api-mock";

const TABLET = { width: 1280, height: 800 };
const EVENING = new Date(2026, 11, 21, 20, 45);

const light = (spot: string, name: string, state: "on" | "off" | "unavailable") => ({ spot, name, state, color: null, level: state === "on" ? 1 : null });

const DECOR = {
    kind: "house",
    lights: [light("rdc_droite", "Cuisine", "on"), light("veranda", "Véranda", "off")],
    alarm: "armed_home",
    car: true,
    tempo_today: "blanc",
    tempo_tomorrow: "rouge",
    bins: [
        { name: "Bac vert", date: "2026-12-22", done: false },
        { name: "Bac jaune", date: "2026-12-22", done: true },
    ],
    holidays: true,
    school: [],
    scenes: [],
    can_turn_off: false,
};
const CINEMA = {
    ...DECOR,
    kind: "cinema",
    lights: [light("spot_1", "Gauche", "on"), light("spot_5", "Droite", "on")],
    alarm: null,
    bins: [],
    tempo_today: null,
    tempo_tomorrow: null,
    scenes: ["Film", "Entracte"],
    can_turn_off: true,
};

const tile = (title: string) => ({
    kind: "movie",
    title,
    subtitle: "2024",
    poster: "",
    fanart: "",
    progress: null,
    play: { media_type: "movie", id: "1", season: null, episode: null, title, resume: false },
});

function ambient(decor: unknown, over: Record<string, unknown> = {}) {
    return {
        server_time: EVENING.getTime() / 1000,
        room: "salon",
        room_label: "Salon",
        playing: null,
        amp: { name: "Ampli", power: "on", volume_pct: 40, mute: false, input: "hdmi1", sound_program: "" },
        downloads: [],
        upcoming: [],
        tonight: {
            resume: [],
            watchlist: [tile("Film de la liste")],
            fresh: [],
            family: [tile("Film pour tous")],
            suggestions: [{ ...tile("Série neuve"), kind: "series", play: { media_type: "episode", id: "9", season: 1, episode: 1, title: "Série neuve", resume: false } }],
        },
        layout: { default: ["clock", "tonight", "upcoming", "downloads", "amp", "home", "tempo", "school"], slots: [] },
        weather: null,
        home: [{ name: "Véranda", value: "20", unit: "°C", tone: "value" }],
        home_error: null,
        decor,
        ...over,
    };
}

async function openScreen(page: Page, state: () => unknown) {
    await page.setViewportSize(TABLET);
    await page.clock.install({ time: EVENING });
    await mockApi(page, [
        [/^\/api\/ambient$/, state],
        [/^\/api\/ambient\/scene$/, () => ({ ok: true })],
    ]);
    await page.addInitScript(() => window.localStorage.setItem("arrmada_screen_token", "e2e"));
    await page.goto("/ecran");
}

test("maison : lampes, Tempo, bacs et alarme, sans rien qui dépasse", async ({ page }) => {
    await openScreen(page, () => ambient(DECOR));

    await expect(page.getByText("Demain : jour rouge")).toBeVisible();
    await expect(page.getByText("Bac vert à sortir")).toBeVisible();
    await expect(page.getByText(/Bac jaune/)).toHaveCount(0); // déjà sorti
    await expect(page.getByText("Alarme : présence")).toBeVisible();
    await expect(page.getByText("Lumières Cuisine")).toBeVisible();

    await page.getByRole("button", { name: "En famille" }).click();
    await expect(page.getByRole("button", { name: /Film pour tous/ })).toBeVisible();

    // Affiches lisibles depuis le canapé, titre compris dans l'écran
    const poster = (await page.getByRole("button", { name: /Film pour tous/ }).boundingBox())!;
    expect(poster.width).toBeGreaterThanOrEqual(280);
    expect(poster.y + poster.height).toBeLessThanOrEqual(TABLET.height);
    await expect(page.getByText("Véranda 20 °C")).toBeVisible(); // le panneau Maison a cédé sa place

    const overflow = await page.evaluate(() => document.documentElement.scrollHeight - window.innerHeight);
    expect(overflow).toBeLessThanOrEqual(0);
});

test("page intégrée : s'ouvre au toucher, se ferme à la main ou faute d'activité", async ({ page }) => {
    const url = "http://plan.test/plan#cle=essai";
    await page.route("http://plan.test/**", (route) =>
        route.fulfill({ contentType: "text/html; charset=utf-8", body: `<button onclick="parent.postMessage({ type: 'arrmada:activity' }, '*')">Véranda</button>` }),
    );
    await openScreen(page, () => ambient({ ...DECOR, page: { name: "Plan", url } }));
    const plan = page.getByRole("dialog", { name: "Plan" });
    // Posé sur le toit de la maison : au-dessus de la fenêtre éclairée, dans l'écran
    const box = (await page.getByRole("button", { name: "Plan", exact: true }).boundingBox())!;
    expect(box.x + box.width / 2).toBeGreaterThan(TABLET.width * 0.52);
    expect(box.x + box.width / 2).toBeLessThan(TABLET.width * 0.65);
    expect(box.y).toBeGreaterThan(20);
    expect(box.height).toBeGreaterThanOrEqual(40); // assez grand pour un doigt
    await expect(page.locator("iframe")).toHaveCount(0); // rien n'est chargé tant qu'on n'ouvre pas
    await page.getByRole("button", { name: "Plan", exact: true }).click();
    await expect(plan.locator("iframe")).toHaveAttribute("src", url);
    await plan.getByRole("button", { name: "Fermer" }).click();
    await expect(plan).toHaveCount(0);

    await page.getByRole("button", { name: "Plan", exact: true }).click();
    await page.clock.fastForward(100_000);
    // La page dit qu'on la touche : le compte à rebours repart
    await plan.frameLocator("iframe").getByRole("button", { name: "Véranda" }).click();
    await page.waitForTimeout(300);
    await page.clock.fastForward(100_000);
    await expect(plan).toBeVisible();
    await page.clock.fastForward(130_000);
    await expect(plan).toHaveCount(0);
});

test("vraie maison : remplace le dessin une fois prête, et pas avant", async ({ page }) => {
    const url = "http://maison.test/maison#carte=1";
    await page.route("http://maison.test/**", (route) =>
        route.fulfill({
            contentType: "text/html",
            body: "<script>addEventListener('message', () => parent.postMessage({ type: 'arrmada:scene-ready' }, '*'))</script>vraie maison",
        }),
    );
    await openScreen(page, () => ambient({ ...DECOR, scene_url: url, page: { name: "Plan", url: "http://plan.test/" } }));
    const scene = page.locator('iframe[title="La maison"]');
    const drawing = page.locator("section svg path[d^='M960 122']");
    await expect(page.frameLocator('iframe[title="La maison"]').getByText("vraie maison")).toBeAttached();
    // Chargée mais muette : le dessin d'ArrMada reste, la page est invisible
    await expect(drawing.first()).toBeVisible();
    await expect(scene).toHaveCSS("opacity", "0");
    // Un signal venu d'ailleurs ne compte pas
    await page.evaluate(() => window.postMessage({ type: "arrmada:scene-ready" }, "*"));
    await expect(drawing.first()).toBeVisible();

    await scene.evaluate((frame: HTMLIFrameElement) => frame.contentWindow!.postMessage("prête ?", "*"));
    await expect(scene).toHaveCSS("opacity", "1");
    await expect(drawing).toHaveCount(0);
    await expect(page.getByText("Alarme : présence")).toBeVisible();
    // Le bouton de la page intégrée suit la maison, aux deux tiers de la largeur
    const box = (await page.getByRole("button", { name: "Plan", exact: true }).boundingBox())!;
    expect(Math.abs(box.x + box.width / 2 - TABLET.width * 0.68)).toBeLessThan(20);
    expect(box.height).toBeGreaterThanOrEqual(40);
});

test("rangée courte : complétée par des suggestions, une série part au premier épisode", async ({ page }) => {
    await openScreen(page, () => ambient(DECOR));
    await page.getByRole("button", { name: "Ma liste" }).click();
    await expect(page.getByRole("button", { name: /Film de la liste/ })).toBeVisible();
    await page.getByRole("button", { name: /Série neuve/ }).click();
    await expect(page.getByText("Série neuve · premier épisode")).toBeVisible();
    const [request] = await Promise.all([page.waitForRequest("**/api/ambient/play"), page.getByRole("button", { name: "Lancer", exact: true }).click()]);
    expect(request.postDataJSON()).toMatchObject({ media_type: "episode", id: "9", season: 1, episode: 1, resume: false });
});

test("nouveaux épisodes : une vignette par série, et l'épisode lancé est annoncé", async ({ page }) => {
    const state = ambient(DECOR);
    const play = { media_type: "episode", id: "403245", season: 2, episode: 4, title: "The Bear", resume: false };
    const episodes = [{ ...tile("The Bear"), kind: "episode", subtitle: "S02 · 3 ép.", play }];
    // Tous les onglets à la fois : la barre ne doit pas élargir la page
    await openScreen(page, () => ({ ...state, tonight: { ...state.tonight, resume: [tile("Commencé")], fresh: [tile("Film récent")], episodes } }));
    await page.getByRole("button", { name: "Épisodes", exact: true }).click();
    await page.getByRole("button", { name: /The Bear/ }).click();
    await expect(page.getByText("The Bear · S02E04")).toBeVisible();
    const [request] = await Promise.all([page.waitForRequest("**/api/ambient/play"), page.getByRole("button", { name: "Lancer", exact: true }).click()]);
    expect(request.postDataJSON()).toMatchObject({ media_type: "episode", id: "403245", season: 2, episode: 4 });
    const overflow = await page.evaluate(() => document.documentElement.scrollWidth - window.innerWidth);
    expect(overflow).toBeLessThanOrEqual(0);
});

test("beaucoup à reprendre : les suggestions se voient quand même sans rien toucher", async ({ page }) => {
    const resume = Array.from({ length: 8 }, (_, i) => ({ ...tile(`Commencé ${i + 1}`), progress: 40 }));
    const state = ambient(DECOR);
    await openScreen(page, () => ({ ...state, tonight: { ...state.tonight, resume } }));
    await expect(page.getByRole("button", { name: /Série neuve/ })).toBeInViewport();
    await expect(page.getByRole("button", { name: /Commencé 4/ })).toHaveCount(0);
    await page.getByRole("button", { name: "Reprendre" }).click();
    await expect(page.getByRole("button", { name: /Commencé 8/ })).toBeVisible();
});

test("lampes injoignables : « indisponible », jamais « tout est éteint »", async ({ page }) => {
    await openScreen(page, () => ambient({ ...DECOR, lights: DECOR.lights.map((l) => ({ ...l, state: "unavailable" })) }));
    await expect(page.getByText("indisponible")).toBeVisible();
    await expect(page.getByText("tout est éteint")).toHaveCount(0);
});

test("serveur éteint : l'écran le dit et n'affirme plus rien qui ait pu changer", async ({ page }) => {
    await openScreen(page, () => ambient(DECOR));
    await expect(page.getByText("Alarme : présence")).toBeVisible();

    await page.unroute(/\/api\//);
    // Machine éteinte : ni l'API ni l'interface (/build-id) ne répondent. Si
    // l'interface répondait encore, la page se rechargerait (self-update.ts)
    await page.route(/\/api\/|\/build-id/, (route) => route.abort());
    await page.clock.fastForward(120_000);

    await expect(page.getByText("Serveur injoignable")).toBeVisible();
    await expect(page.getByText("Demain : jour rouge")).toBeVisible(); // reste vrai
    await expect(page.getByText("Alarme : présence")).toHaveCount(0);
    await expect(page.getByText("Ce soir", { exact: true })).toHaveCount(0); // plus rien à lancer

    // Passé minuit sans nouvelles : « demain » est devenu « aujourd'hui »
    await page.clock.fastForward(4 * 3600_000);
    await expect(page.getByText("Aujourd'hui : jour rouge")).toBeVisible();
    await expect(page.getByText("Serveur éteint, jour rouge")).toBeVisible();
});

test("salle obscure : une ambiance part avec son rang, jamais une entité", async ({ page }) => {
    await openScreen(page, () => ambient(CINEMA));
    await expect(page.getByText("Lampes allumées")).toBeVisible();

    const [first] = await Promise.all([page.waitForRequest("**/api/ambient/scene"), page.getByRole("button", { name: "Entracte" }).click()]);
    expect(first.postDataJSON()).toEqual({ scene: 1 });
    const [second] = await Promise.all([page.waitForRequest("**/api/ambient/scene"), page.getByRole("button", { name: "Éteindre", exact: true }).click()]);
    expect(second.postDataJSON()).toEqual({ off: true });

    // Écran noir : tout disparaît, un toucher rallume
    await page.getByRole("button", { name: /Écran noir/ }).click();
    const black = page.getByRole("button", { name: "Rallumer l'écran" });
    await expect(black).toBeVisible();
    await black.click();
    await expect(black).toHaveCount(0);
});

test("salle obscure : spots sans courant signalés", async ({ page }) => {
    await openScreen(page, () => ambient({ ...CINEMA, lights: CINEMA.lights.map((l) => ({ ...l, state: "unavailable" })) }));
    await expect(page.getByText("Les lampes ne répondent pas")).toBeVisible();
    await expect(page.getByText(/Interrupteur mural coupé/)).toBeVisible();
});

test("sans décor : l'écran d'avant, sans dessin ni ambiance", async ({ page }) => {
    await openScreen(page, () => ambient(null));
    await expect(page.getByText("Ce soir", { exact: true })).toBeVisible();
    await expect(page.getByText("Demain : jour rouge")).toHaveCount(0);
    await expect(page.getByText("Électricité")).toHaveCount(0);
});

test("réglage : choisir « Maison », relier une fenêtre, enregistrer", async ({ page }) => {
    const device = {
        id: 3,
        name: "Tablette",
        room: "salon",
        avr_service_id: null,
        avr_name: null,
        kind: "screen",
        platform: null,
        kiosk_control: false,
        kiosk_host: "",
        kiosk_port: 2323,
        kiosk_password_set: false,
        screen_layout: null,
        last_seen_at: null,
        last_ip: null,
        created_at: null,
    };
    const patches: unknown[] = [];
    await mockApi(page, [
        [/^\/api\/devices$/, () => [device]],
        [/^\/api\/devices\/3$/, () => device],
        [
            /^\/api\/devices\/ha\/entities$/,
            () => ({ configured: true, error: null, entities: [{ entity_id: "light.cuisine", name: "Cuisine", domain: "light", state: "on", unit: "" }] }),
        ],
    ]);
    page.on("request", (request) => {
        if (request.method() === "PATCH") patches.push(request.postDataJSON());
    });
    await page.goto("/settings/kodi");
    await page.getByRole("button", { name: /Modifier Tablette|Modifier/ }).first().click();
    const dialog = page.getByRole("dialog");
    await dialog.getByRole("button", { name: /^Maison Fenêtres/ }).click();
    await dialog.getByLabel("Rez-de-chaussée, à droite", { exact: true }).fill("light.cuisine");
    // Une ligne laissée vide ne doit pas empêcher d'enregistrer
    await dialog.getByRole("button", { name: "Ajouter un bac" }).click();
    // Trois « Enregistrer » dans ce dialogue : l'appareil, l'affichage au repos, Fully Kiosk
    await dialog.getByRole("button", { name: "Enregistrer", exact: true }).nth(1).click();

    await expect.poll(() => patches.length).toBe(1);
    const { decor } = (patches[0] as { screen_layout: { decor: { kind: string; lights: unknown; bins: unknown } } }).screen_layout;
    expect(decor.kind).toBe("house");
    expect(decor.lights).toEqual([{ spot: "rdc_droite", entity: "light.cuisine", name: "Cuisine" }]);
    expect(decor.bins).toEqual([]);
});

test("la page ne se recharge pas toute seule quand la version n'a pas changé", async ({ page }) => {
    await openScreen(page, () => ambient(DECOR));
    await expect(page.getByText("Demain : jour rouge")).toBeVisible();
    let loads = 0;
    page.on("framenavigated", (frame) => {
        if (frame === page.mainFrame()) loads += 1;
    });
    // La version servie est relue toutes les 5 min
    const checked = page.waitForResponse(/\/build-id/);
    await page.clock.runFor(5 * 60_000 + 1_000);
    await checked;
    await page.waitForTimeout(1_000);
    expect(loads).toBe(0);
});

test("au chargement, pas de grande horloge en attendant la première réponse", async ({ page }) => {
    await openScreen(page, () => ambient(DECOR));
    let release = () => {};
    const gate = new Promise<void>((resolve) => (release = resolve));
    await page.route(/\/api\/ambient$/, async (route) => {
        await gate;
        await route.fulfill({ json: ambient(DECOR) });
    });
    await page.reload();
    await page.waitForTimeout(1_000);
    await expect(page.getByText("20:45")).toHaveCount(0);
    release();
    await expect(page.getByText("Demain : jour rouge")).toBeVisible();
});
