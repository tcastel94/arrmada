"use client";

// Rôle : la maison dessinée de l'écran du salon (ADR-026). Le ciel suit
// l'heure et la météo, chaque fenêtre suit une vraie lampe.
//
// PERFORMANCE : l'écran reste allumé toute la journée. Le dessin principal est
// FIXE (redessiné seulement si une lampe, la météo ou l'heure du jour change).
// Ce qui bouge (pluie, neige, guirlande) est dans des calques à part, animés
// uniquement en `transform` et `opacity` : la carte graphique s'en charge sans
// rien redessiner. « Réduire les animations » (Android) les fige.

import { memo, type ReactNode } from "react";
import type { DecorLight, Sky } from "@/lib/screen-decor";

/**
 * Cadrages : `normal` (panneaux dessous), `wide` (bandeau bas, au-dessus de
 * « Ce soir ») et `tall` (plein écran, serveur éteint). Dans les trois, la
 * maison reste visible en entier.
 */
const VIEWS = { normal: "0 20 1600 440", wide: "-110 60 1820 386", tall: "270 -290 1230 750" };
const GARLAND = ["#ff5d6c", "#ffc266", "#3ed598", "#4a9eff", "#ff7eb6"];

/**
 * Pose un élément sur le toit de la maison. Même cadrage que le dessin : il
 * reste sur le toit quelles que soient la taille et l'orientation de l'écran.
 * Les tailles de l'enfant sont en unités du dessin (1 unité ≈ 0,7 à 1 pixel).
 */
export function OnRoof({ framing, children }: { framing: keyof typeof VIEWS; children: ReactNode }) {
    return (
        <svg viewBox={VIEWS[framing]} preserveAspectRatio="xMidYMax slice" className="pointer-events-none absolute inset-0 h-full w-full">
            <foreignObject x={760} y={160} width={400} height={76}>
                <div className="flex h-full items-center justify-center">{children}</div>
            </foreignObject>
        </svg>
    );
}

/** Suite « au hasard » mais toujours la même : le ciel ne change pas à chaque rendu. */
const random = (i: number) => {
    const x = Math.sin(i * 127.1) * 43758.5453;
    return x - Math.floor(x);
};

const SKIES: Record<Sky, { clear: string[]; grey: string[]; wall: string; wall2: string; roof: string; ground: string; hill: string; tree: string; frame: string; glass: string }> = {
    night: { clear: ["#050a1e", "#122353", "#39407c"], grey: ["#0a1022", "#18233f", "#2c3a5c"], wall: "#1b2340", wall2: "#141b33", roof: "#0d1226", ground: "#0c1a26", hill: "#0a1420", tree: "#0b1b25", frame: "#2d3a63", glass: "#0c1330" },
    dusk: { clear: ["#1a2152", "#8a4685", "#ff9a62"], grey: ["#1d2545", "#4d4a72", "#a87a7c"], wall: "#3a3357", wall2: "#2c2747", roof: "#221d3a", ground: "#2a2c45", hill: "#1f2338", tree: "#1d2440", frame: "#fff", glass: "#0c1330" },
    day: { clear: ["#1f6fd6", "#58a8f2", "#bfe2ff"], grey: ["#4d6a8f", "#7d99b8", "#b7c8d8"], wall: "#e6ebf2", wall2: "#cfd7e3", roof: "#5b6478", ground: "#4f9a63", hill: "#3f8553", tree: "#2f6b4a", frame: "#fff", glass: "#8fb4d6" },
};

/** Couleur d'une vitre éclairée : celle de l'ampoule, adoucie. */
function glow(light: DecorLight): string {
    if (!light.color) return "#ffd88a";
    return `rgb(${light.color.map((c) => Math.round(c + (255 - c) * 0.28)).join(",")})`;
}

const TREE = "M0-150L34-92H18L46-44H24L58 0H-58L-24-44H-46L-18-92H-34Z";

function HouseSceneView({
    lights,
    sky,
    weather,
    car,
    day,
    framing = "normal",
}: {
    lights: DecorLight[];
    sky: Sky;
    /** Pictogramme météo du serveur (sun, rain, snow…), « » si inconnu */
    weather: string;
    car: boolean;
    /** « 2026-12-21 » : phase de la lune, guirlandes de décembre */
    day: string;
    framing?: keyof typeof VIEWS;
}) {
    const tall = framing === "tall";
    const view = VIEWS[framing];
    const c = SKIES[sky];
    const night = sky === "night";
    const grey = ["cloud", "rain", "snow", "storm", "fog", "hail"].includes(weather);
    const rain = weather === "rain" || weather === "storm";
    const snow = weather === "snow";
    const christmas = day.slice(5, 7) === "12";
    const gradient = grey ? c.grey : c.clear;
    const at = (spot: string) => lights.find((light) => light.spot === spot);

    // Lune : décalage de l'ombre selon la phase (nouvelle lune de référence : 06/01/2000)
    const age = (((Date.parse(`${day}T12:00:00Z`) / 86_400_000 - 10962.76) % 29.53059) + 29.53059) % 29.53059;
    const phase = age / 29.53059;
    const shadow = (phase < 0.5 ? -1 : 1) * (1 - Math.abs(1 - 2 * phase)) * 62;
    const sunY = sky === "dusk" ? 248 : 158;

    const window_ = (x: number, y: number, w: number, h: number, spot: string) => {
        const light = at(spot);
        const on = light?.state === "on" ? glow(light) : null;
        return (
            <g key={spot}>
                {on && <rect x={x - 13} y={y - 13} width={w + 26} height={h + 26} rx={16} fill={on} opacity={0.18 + 0.24 * (light?.level ?? 1)} filter="url(#maison-flou)" />}
                <rect x={x} y={y} width={w} height={h} rx={4} fill={on ?? c.glass} stroke={c.frame} strokeWidth={2.5} />
                <path d={`M${x + w / 2} ${y}v${h}M${x} ${y + h * 0.45}h${w}`} stroke={c.frame} strokeWidth={1.8} opacity={0.75} />
            </g>
        );
    };
    const tree = (x: number, y: number, scale: number) => (
        <g key={`${x}-${y}`} transform={`translate(${x} ${y}) scale(${scale})`} fill={c.tree}>
            <path d={TREE} />
            <rect x={-6} width={12} height={14} fill="#2b2320" />
        </g>
    );
    const cloud = (x: number, y: number, scale: number, opacity: number) => (
        <g key={`${x}-${y}`} transform={`translate(${x} ${y}) scale(${scale})`} fill={night ? "#5a6a92" : "#fff"} opacity={opacity}>
            <ellipse cx={90} cy={40} rx={88} ry={24} />
            <ellipse cx={64} cy={24} rx={40} ry={27} />
            <ellipse cx={118} cy={18} rx={46} ry={33} />
        </g>
    );
    const veranda = at("veranda");
    const verandaOn = veranda?.state === "on" ? glow(veranda) : null;
    const clouds = weather === "" || weather === "sun" || weather === "moon" ? [] : grey ? [cloud(470, 40, 1.1, 0.4), cloud(720, 66, 0.8, 0.28), cloud(1230, 34, 1.4, 0.32), cloud(1420, 110, 0.8, 0.26), cloud(280, 26, 0.7, 0.22)] : [cloud(560, 46, 1, 0.42), cloud(1400, 70, 0.8, 0.34)];

    return (
        <div aria-hidden className="absolute inset-0 overflow-hidden">
            <svg viewBox={view} preserveAspectRatio="xMidYMax slice" className="absolute inset-0 h-full w-full">
                <defs>
                    <linearGradient id="maison-ciel" x1="0" y1="0" x2="0" y2="1">
                        {gradient.map((color, i) => (
                            <stop key={color} offset={[0, 0.55, 1][i]} stopColor={color} />
                        ))}
                    </linearGradient>
                    <clipPath id="maison-lune">
                        <circle cx={1330} cy={158} r={31.5} />
                    </clipPath>
                    <filter id="maison-flou" x="-60%" y="-60%" width="220%" height="220%">
                        <feGaussianBlur stdDeviation="11" />
                    </filter>
                </defs>
                <rect x={-200} y={-300} width={2000} height={800} fill="url(#maison-ciel)" />
                {night &&
                    Array.from({ length: 80 }, (_, i) => (
                        <circle key={i} cx={(random(i) * 1600).toFixed(0)} cy={(tall ? random(i + 99) * 540 - 290 : random(i + 99) * 250).toFixed(0)} r={(random(i + 7) * 1.5 + 0.5).toFixed(1)} fill="#fff" opacity={grey ? 0.15 : 0.35 + random(i + 3) * 0.5} />
                    ))}
                {night ? (
                    <g opacity={grey ? 0.55 : 1}>
                        <circle cx={1330} cy={158} r={70} fill="#dfe8ff" opacity={0.08} />
                        <circle cx={1330} cy={158} r={31} fill="#f3f6ff" />
                        <circle cx={1330 + shadow} cy={158} r={31.5} fill={gradient[1]} clipPath="url(#maison-lune)" />
                    </g>
                ) : (
                    <g opacity={grey ? 0.4 : 1}>
                        <circle cx={1330} cy={sunY} r={105} fill="#ffd98a" opacity={0.16} />
                        <circle cx={1330} cy={sunY} r={62} fill="#ffe2a3" opacity={0.25} />
                        <circle cx={1330} cy={sunY} r={36} fill={sky === "dusk" ? "#ffb469" : "#fff0c2"} />
                    </g>
                )}
                {clouds}
                <path d="M-200 360C100 270 330 330 560 318S1000 250 1230 306s300-20 570 14v200H-200z" fill={c.hill} opacity={0.75} />
                {[tree(590, 402, 0.72), tree(1440, 404, 0.95), tree(1520, 410, 0.7), tree(520, 408, 0.5)]}
                <path d="M-200 420C200 384 620 400 960 398s560 2 840 20v120H-200z" fill={c.ground} />

                {/* Véranda */}
                {verandaOn && <rect x={1112} y={300} width={150} height={122} rx={20} fill={verandaOn} opacity={0.35} filter="url(#maison-flou)" />}
                <path d="M1118 306L1246 334V416H1118z" fill={verandaOn ?? (sky === "day" ? "#a9cdea" : "#18244a")} opacity={0.92} />
                <path d="M1118 306L1246 334V416M1150 313v103M1182 320v96M1214 327v89M1118 362h128" fill="none" stroke={night ? "#3a4a7a" : "#fff"} strokeWidth={3} />

                {/* Corps de la maison */}
                <rect x={800} y={226} width={320} height={196} fill={c.wall} />
                <rect x={800} y={312} width={320} height={5} fill={c.wall2} />
                <rect x={800} y={396} width={320} height={28} fill={c.wall2} />
                <rect x={1046} y={136} width={30} height={66} fill={c.wall2} />
                <path d="M960 122L1158 240H762Z" fill={c.roof} />
                <path d="M960 122L1158 240h-18L960 134 780 240h-18z" fill="#fff" opacity={snow ? 0.9 : 0.1} />
                <circle cx={960} cy={192} r={15} fill={c.glass} stroke={c.frame} strokeWidth={2.5} />
                {window_(826, 250, 58, 46, "etage_gauche")}
                {window_(931, 250, 58, 46, "etage_centre")}
                {window_(1036, 250, 58, 46, "etage_droite")}
                {window_(820, 332, 50, 46, "rdc_gauche")}
                <rect x={892} y={330} width={42} height={68} rx={4} fill={night ? "#33406e" : "#4a6fa8"} />
                <circle cx={926} cy={366} r={2.6} fill="#ffc266" />
                {window_(956, 332, 72, 50, "rdc_centre")}
                {window_(1048, 332, 54, 50, "rdc_droite")}
                {window_(832, 402, 62, 15, "sous_sol_gauche")}
                {window_(1010, 402, 72, 15, "sous_sol_droite")}

                {christmas ? (
                    <g transform="translate(700 408) scale(.8)">
                        <path d={TREE} fill={night ? "#14402f" : "#2f7a4f"} />
                        <path d="M0-168l5 11 12 1-9 8 3 12-11-7-11 7 3-12-9-8 12-1z" fill="#ffd34d" />
                    </g>
                ) : (
                    tree(700, 408, 0.8)
                )}
                {car && (
                    <g transform="translate(1262 383)">
                        <ellipse cx={68} cy={43} rx={78} ry={6} fill="#000" opacity={0.35} />
                        <path d="M2 32c0-9 6-13 20-15 14-11 28-15 48-15 22 0 34 6 46 15 12 1 20 5 20 14v7c0 3-2 4-5 4H8c-4 0-6-2-6-5z" fill={night ? "#4a5878" : "#6d7d9c"} />
                        <path d="M30 17c11-8 21-11 38-11v11zM73 6c16 0 25 4 35 11H73z" fill={night ? "#0f1730" : "#cfe3f7"} />
                        <circle cx={31} cy={37} r={11} fill="#0a0e18" />
                        <circle cx={31} cy={37} r={5.5} fill="#8b97ad" />
                        <circle cx={108} cy={37} r={11} fill="#0a0e18" />
                        <circle cx={108} cy={37} r={5.5} fill="#8b97ad" />
                        <path d="M3 26h9" stroke="#eaf4ff" strokeWidth={3} strokeLinecap="round" />
                        <path d="M128 24h8" stroke="#ff5d6c" strokeWidth={3} strokeLinecap="round" />
                    </g>
                )}
                <path d="M-200 432C300 414 900 420 1800 430v190H-200z" fill={c.hill} />
            </svg>

            {/* Guirlandes de décembre : deux calques qui se relaient en opacité */}
            {christmas &&
                [0, 1].map((half) => (
                    <svg key={half} viewBox={view} preserveAspectRatio="xMidYMax slice" className={`absolute inset-0 h-full w-full ${half ? "decor-scintille decor-scintille-2" : "decor-scintille"}`}>
                        {Array.from({ length: 25 }, (_, i) => i)
                            .filter((i) => i % 2 === half)
                            .map((i) => {
                                const t = i / 24;
                                const y = t < 0.5 ? 242 - t * 216 : 134 + (t - 0.5) * 216;
                                return <Bulb key={i} x={770 + t * 380} y={y} color={GARLAND[i % 5]} />;
                            })}
                        {Array.from({ length: 16 }, (_, i) => i)
                            .filter((i) => i % 2 === half)
                            .map((i) => {
                                const y = -132 + i * 8.4;
                                const wide = (y + 150) * 0.3;
                                return <Bulb key={`s${i}`} x={700 + (random(i + 21) - 0.5) * 1.28 * wide} y={408 + y * 0.8} color={GARLAND[i % 5]} />;
                            })}
                    </svg>
                ))}

            {/* Pluie ou neige : un calque deux fois plus haut qui glisse, sans rien redessiner */}
            {(rain || snow) && (
                <svg viewBox="0 0 1600 880" preserveAspectRatio="none" className={`absolute inset-x-0 top-[-100%] h-[200%] w-full ${rain ? "decor-pluie" : "decor-neige"}`}>
                    {[0, 440].map((dy) =>
                        Array.from({ length: 70 }, (_, i) => {
                            const x = random(i) * 1600;
                            const y = random(i + 50) * 440 + dy;
                            return rain ? (
                                <path key={`${dy}-${i}`} d={`M${x.toFixed(0)} ${y.toFixed(0)}l-4 20`} stroke="#bcd8ff" strokeWidth={1.6} strokeLinecap="round" opacity={0.5} />
                            ) : (
                                <circle key={`${dy}-${i}`} cx={x.toFixed(0)} cy={y.toFixed(0)} r={(1 + random(i + 9) * 2.4).toFixed(1)} fill="#fff" opacity={0.85} />
                            );
                        }),
                    )}
                </svg>
            )}
        </div>
    );
}

function Bulb({ x, y, color }: { x: number; y: number; color: string }) {
    return (
        <>
            <circle cx={x.toFixed(0)} cy={y.toFixed(0)} r={9} fill={color} opacity={0.25} />
            <circle cx={x.toFixed(0)} cy={y.toFixed(0)} r={3.6} fill={color} />
        </>
    );
}

/** Redessinée seulement si ce qu'elle montre change (l'horloge, elle, bouge chaque seconde). */
export const HouseScene = memo(HouseSceneView, (a, b) => JSON.stringify(a) === JSON.stringify(b));
