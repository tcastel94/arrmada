/**
 * Décor des écrans d'appoint (ADR-026) — logique sans affichage.
 * ----------------------------------------------------------------
 * Une seule appli, plusieurs visages : « house » (la maison, pour le salon)
 * et « cinema » (la salle obscure). Le serveur envoie des valeurs, jamais les
 * identifiants Home Assistant ; ici on les traduit en phrases et en couleurs.
 */

export type DecorKind = "classic" | "house" | "cinema";

/** Emplacements dessinés, mêmes noms que backend/app/services/screen_decor.py. */
export const HOUSE_SPOTS = [
    { key: "etage_gauche", label: "Étage, fenêtre de gauche" },
    { key: "etage_centre", label: "Étage, fenêtre du milieu" },
    { key: "etage_droite", label: "Étage, fenêtre de droite" },
    { key: "rdc_gauche", label: "Rez-de-chaussée, à gauche" },
    { key: "rdc_centre", label: "Rez-de-chaussée, au milieu" },
    { key: "rdc_droite", label: "Rez-de-chaussée, à droite" },
    { key: "veranda", label: "Véranda" },
    { key: "sous_sol_gauche", label: "Sous-sol, à gauche" },
    { key: "sous_sol_droite", label: "Sous-sol, à droite" },
] as const;
export const CINEMA_SPOTS = [
    { key: "spot_1", label: "Spot 1 (à gauche)" },
    { key: "spot_2", label: "Spot 2" },
    { key: "spot_3", label: "Spot 3 (au milieu)" },
    { key: "spot_4", label: "Spot 4" },
    { key: "spot_5", label: "Spot 5 (à droite)" },
] as const;

export type Tempo = "bleu" | "blanc" | "rouge";

export interface DecorLight {
    spot: string;
    name: string;
    /** « unavailable » : l'ampoule ne répond pas (interrupteur mural coupé), ce n'est pas « éteinte ». */
    state: "on" | "off" | "unavailable";
    color: [number, number, number] | null;
    /** Intensité 0-1, null si inconnue */
    level: number | null;
}

export interface DecorBin {
    name: string;
    /** Prochaine collecte, « 2026-12-22 » */
    date: string;
    done: boolean;
}

/** Page web du réseau local que l'écran ouvre par-dessus la maison. */
export interface DecorPage {
    name: string;
    url: string;
}

/** `decor` de GET /api/ambient. */
export interface AmbientDecor {
    kind: DecorKind;
    lights: DecorLight[];
    alarm: string | null;
    /** La voiture est-elle à la maison ? null : inconnu */
    car: boolean | null;
    tempo_today: Tempo | null;
    tempo_tomorrow: Tempo | null;
    bins: DecorBin[];
    holidays: boolean | null;
    school: { name: string; value: string | null }[];
    /** Noms des ambiances ; la tablette lance la n-ième, jamais une entité. */
    scenes: string[];
    can_turn_off: boolean;
    /** Absent si le serveur est plus ancien que la page */
    page?: DecorPage | null;
    /** Page posée à la place du dessin de la maison (absent : serveur plus ancien) */
    scene_url?: string | null;
}

/** Réglage complet (web app, administrateur). */
export interface DecorSettings {
    kind: DecorKind;
    lights: { spot: string; name: string; entity: string }[];
    alarm: string | null;
    car: string | null;
    tempo_today: string | null;
    tempo_tomorrow: string | null;
    bins: { name: string; entity: string; done: string | null }[];
    school: { name: string; entity: string }[];
    holidays: string | null;
    scenes: { name: string; entity: string }[];
    scene_light: string | null;
    /** Absent d'un réglage enregistré avant cette option */
    page?: DecorPage | null;
    /** Idem */
    scene_url?: string | null;
}

export const EMPTY_DECOR: DecorSettings = {
    kind: "classic",
    lights: [],
    alarm: null,
    car: null,
    tempo_today: null,
    tempo_tomorrow: null,
    bins: [],
    school: [],
    holidays: null,
    scenes: [],
    scene_light: null,
    page: null,
    scene_url: null,
};

export type SceneOrder = { scene: number } | { off: true };

/* ── Dates ──────────────────────────────────────────────────── */

const pad = (n: number) => String(n).padStart(2, "0");
/** Jour local « 2026-12-21 », décalé de `days` jours. */
export function localDay(date: Date, days = 0): string {
    const d = new Date(date.getFullYear(), date.getMonth(), date.getDate() + days);
    return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

/**
 * Hauteur du soleil (degrés) au centre de la France, d'après l'heure de la
 * tablette. Précision de l'ordre du degré : assez pour choisir un ciel de jour,
 * de crépuscule ou de nuit, y compris quand le serveur est éteint.
 */
export function sunElevation(now: Date, latitude = 47, longitude = 2.5): number {
    const rad = Math.PI / 180;
    const start = Date.UTC(now.getUTCFullYear(), 0, 0);
    const day = (now.getTime() - start) / 86_400_000;
    const angle = (2 * Math.PI * (day - 81)) / 365;
    const equation = 9.87 * Math.sin(2 * angle) - 7.53 * Math.cos(angle) - 1.5 * Math.sin(angle); // minutes
    const declination = 23.45 * rad * Math.sin(angle);
    const solarHours = now.getUTCHours() + now.getUTCMinutes() / 60 + longitude / 15 + equation / 60;
    const hourAngle = (solarHours - 12) * 15 * rad;
    const lat = latitude * rad;
    return Math.asin(Math.sin(lat) * Math.sin(declination) + Math.cos(lat) * Math.cos(declination) * Math.cos(hourAngle)) / rad;
}

export type Sky = "day" | "dusk" | "night";
export function skyAt(now: Date): Sky {
    const elevation = sunElevation(now);
    return elevation < -6 ? "night" : elevation < 6 ? "dusk" : "day";
}

/* ── Phrases ────────────────────────────────────────────────── */

/**
 * Couleur Tempo du jour. Serveur éteint depuis la veille : ce qui était
 * « demain » est devenu « aujourd'hui » ; plus vieux, on ne sait plus.
 */
export function tempoToday(decor: AmbientDecor, now: Date, dataAt: number): Tempo | null {
    const seen = new Date(dataAt);
    if (localDay(seen) === localDay(now)) return decor.tempo_today;
    return localDay(seen, 1) === localDay(now) ? decor.tempo_tomorrow : null;
}
export function tempoTomorrow(decor: AmbientDecor, now: Date, dataAt: number): Tempo | null {
    return localDay(new Date(dataAt)) === localDay(now) ? decor.tempo_tomorrow : null;
}

export const TEMPO_COLORS: Record<Tempo, string> = { bleu: "#4A9EFF", blanc: "#F4F7FF", rouge: "#FF5D6C" };
export const TEMPO_HINTS: Record<Tempo, string> = {
    bleu: "Le tarif le moins cher.",
    blanc: "Tarif moyen. Le moins cher est après 22\u00a0h.",
    rouge: "Le tarif le plus cher, de 6\u00a0h à 22\u00a0h. Lave-linge et four\u00a0: après 22\u00a0h.",
};

export interface DecorChip {
    key: string;
    icon: "tempo" | "bin" | "alarm" | "offline";
    color: string;
    text: string;
}

const ALARMS: Record<string, [string, string]> = {
    disarmed: ["Alarme désarmée", "#8FA0B8"],
    armed_home: ["Alarme : présence", "#3ED598"],
    armed_away: ["Alarme : absence", "#4A9EFF"],
    armed_night: ["Alarme : nuit", "#A78BFA"],
    arming: ["Alarme : s'arme", "#FFC266"],
    pending: ["Alarme : en attente", "#FFC266"],
    triggered: ["ALARME DÉCLENCHÉE", "#FF5D6C"],
};

/** « Bac jaune » → jaune ; couleur neutre si le nom n'en dit rien. */
export function binColor(name: string): string {
    const n = name.toLowerCase();
    if (n.includes("jaune")) return "#FFD34D";
    if (n.includes("marron")) return "#C08A57";
    if (n.includes("bleu")) return "#4A9EFF";
    if (n.includes("vert")) return "#3ED598";
    return "#C4D0E2";
}

/** Bacs à sortir ce soir (collecte demain) ou à sortir tout de suite (collecte ce matin). */
export function binChips(bins: DecorBin[], now: Date): DecorChip[] {
    const chips: DecorChip[] = [];
    for (const bin of bins) {
        if (bin.done) continue;
        const tonight = bin.date === localDay(now, 1) && now.getHours() >= 12;
        const morning = bin.date === localDay(now) && now.getHours() < 12;
        if (tonight || morning)
            chips.push({ key: `bin-${bin.name}`, icon: "bin", color: binColor(bin.name), text: `${bin.name} ${tonight ? "à sortir" : "ce matin"}` });
    }
    return chips;
}

/** Pastilles posées sur la maison. Une information inconnue n'a pas de pastille. */
export function decorChips(decor: AmbientDecor, now: Date, dataAt: number, offline: boolean): DecorChip[] {
    const chips: DecorChip[] = [];
    const today = tempoToday(decor, now, dataAt);
    const tomorrow = tempoTomorrow(decor, now, dataAt);
    // La couleur du lendemain tombe vers 11 h : l'après-midi, c'est elle qui sert
    if (tomorrow && now.getHours() >= 11) chips.push({ key: "tempo", icon: "tempo", color: TEMPO_COLORS[tomorrow], text: `Demain : jour ${tomorrow}` });
    else if (today) chips.push({ key: "tempo", icon: "tempo", color: TEMPO_COLORS[today], text: `Aujourd'hui : jour ${today}` });
    if (offline) {
        // Serveur éteint : les bacs et l'alarme ont pu changer, on ne les affirme plus
        chips.push({ key: "offline", icon: "offline", color: "#FFC266", text: today === "rouge" ? "Serveur éteint, jour rouge" : "Serveur injoignable" });
        return chips;
    }
    chips.push(...binChips(decor.bins, now));
    if (decor.alarm) {
        const [text, color] = ALARMS[decor.alarm] ?? [`Alarme : ${decor.alarm}`, "#8FA0B8"];
        chips.push({ key: "alarm", icon: "alarm", color, text });
    }
    return chips;
}

export interface LampsSummary {
    state: "none" | "unreachable" | "off" | "on";
    text: string;
}

/** État des lampes d'une salle : « ne répondent pas » n'est pas « éteintes ». */
export function lampsSummary(lights: DecorLight[]): LampsSummary {
    if (lights.length === 0) return { state: "none", text: "" };
    const reachable = lights.filter((light) => light.state !== "unavailable");
    if (reachable.length === 0) return { state: "unreachable", text: "Les lampes ne répondent pas" };
    const on = reachable.filter((light) => light.state === "on").length;
    if (on === 0) return { state: "off", text: "Lampes éteintes" };
    return { state: "on", text: on === lights.length ? "Lampes allumées" : `${on} lampe${on > 1 ? "s" : ""} sur ${lights.length}` };
}

/** Pièces éclairées, pour la ligne « Lumières » ; null si aucune lampe n'est réglée. */
export function litRooms(lights: DecorLight[]): string | null {
    if (lights.length === 0) return null;
    if (lights.every((light) => light.state === "unavailable")) return "indisponible";
    const on = lights.filter((light) => light.state === "on").map((light) => light.name);
    if (on.length === 0) return "tout est éteint";
    const names = on.join(", ");
    // Trop long pour la ligne : le nombre (le dessin montre déjà lesquelles)
    return names.length <= 16 || on.length === 1 ? names : `${on.length} pièces`;
}

/** Prochaines heures de prévision, une toutes les 3 h (« 9 h », « 12 h »…). */
export function nextHours<T extends { at: string }>(hours: T[], now: Date, count = 5): (T & { label: string })[] {
    const picked: (T & { label: string })[] = [];
    for (const hour of hours) {
        const at = new Date(hour.at);
        if (Number.isNaN(at.getTime()) || at.getTime() < now.getTime() || at.getHours() % 3 !== 0) continue;
        picked.push({ ...hour, label: `${at.getHours()} h` });
        if (picked.length === count) break;
    }
    return picked;
}
