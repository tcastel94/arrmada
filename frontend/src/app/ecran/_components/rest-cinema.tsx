"use client";

// Rôle : écran au repos avec le décor « Salle obscure » (ADR-026) : la salle
// dessinée, « Ce soir » projeté sur sa toile, et à droite les ambiances, le son
// et le bouton qui met l'écran au noir. Tons sourds : la pièce est sombre.

import type { ReactNode } from "react";
import { Lightbulb, Minus, MoonStar, Plus, Volume2, VolumeX } from "lucide-react";
import { hhmm, longDay, prettyName, releaseWhen, type Ambient, type RemoteAction } from "@/lib/ambient";
import { lampsSummary, type AmbientDecor, type DecorLight } from "@/lib/screen-decor";
import { cn } from "@/lib/utils";
import { u } from "../_lib/units";
import { SceneTiles, type SceneHandler } from "./scenes";

const SPOTS = ["spot_1", "spot_2", "spot_3", "spot_4", "spot_5"];
const AMBER = "255,190,110";

export function RestCinema({
    now,
    offline,
    decor,
    data,
    tonight,
    onScene,
    onCommand,
    onBlank,
}: {
    now: Date;
    offline: boolean;
    decor: AmbientDecor;
    data: Ambient;
    /** Rangée « Ce soir », ou null */
    tonight: ReactNode;
    onScene: SceneHandler;
    onCommand: (command: RemoteAction) => Promise<void>;
    onBlank: () => void;
}) {
    const lights = offline ? [] : decor.lights;
    const lamps = lampsSummary(lights);
    const amp = offline ? null : data.amp;
    const showScenes = !offline && (decor.scenes.length > 0 || decor.can_turn_off);
    const upcoming = data.upcoming.slice(0, 3);
    const card = "flex flex-col border border-[#2b2236] bg-[linear-gradient(#120d19,#0a080e)]";
    const cardStyle = { padding: u(1.8), borderRadius: u(2.6) };
    return (
        <div className="flex min-h-[100dvh] portrait:flex-col landscape:h-[100dvh]" style={{ padding: u(1.8), gap: u(1.6), color: "#d8cbbd" }}>
            {/* ── La salle ── */}
            <section
                className={cn("relative min-w-0 flex-1 overflow-hidden portrait:min-h-[calc(var(--u)*70)]", lamps.state === "on" ? "bg-[linear-gradient(#33202a,#21131f_60%,#0c070e)]" : "bg-[linear-gradient(#170d20,#0d0813_60%,#050308)]")}
                style={{ borderRadius: u(2.6) }}
            >
                <Curtain side="left" />
                <Curtain side="right" />
                <Spots lights={lights} />
                <svg aria-hidden viewBox="0 0 1000 60" preserveAspectRatio="none" className="absolute inset-x-0 top-0 h-[8%] w-full">
                    <path d={`M0 0H1000V26${[0, 1, 2, 3, 4, 5, 6, 7].map((i) => `Q${937.5 - i * 125} 70 ${875 - i * 125} 26`).join("")}z`} fill="#451a3c" />
                    <path d="M0 0H1000V8H0z" fill="#8a5a2e" opacity={0.7} />
                </svg>
                <Seats />
                {/* La toile */}
                <div
                    className="absolute flex flex-col overflow-hidden border-[#050307] bg-[linear-gradient(#2a2140,#1a1429)]"
                    style={{ left: "11%", right: "11%", top: "12%", bottom: "25%", borderWidth: u(0.6), borderRadius: u(1), padding: `${u(1.8)} ${u(2.6)}`, boxShadow: "0 0 70px 6px rgba(120,88,190,.22)" }}
                >
                    {tonight ? (
                        <>
                            <div className="flex items-baseline justify-between" style={{ marginBottom: u(1.6) }}>
                                <p className="font-light leading-none tracking-tight tabular-nums text-[#f0dfca]" style={{ fontSize: u(8.5) }}>
                                    {hhmm(now)}
                                </p>
                                <p className="text-[#b7a6c4] first-letter:uppercase" style={{ fontSize: u(2.5) }}>
                                    {longDay(now)}
                                </p>
                            </div>
                            {tonight}
                        </>
                    ) : (
                        <div className="flex flex-1 flex-col items-center justify-center text-center">
                            <p className="font-extralight leading-none tracking-tight tabular-nums text-[#f0dfca]" style={{ fontSize: u(16) }}>
                                {hhmm(now)}
                            </p>
                            <p className="text-[#b7a6c4] first-letter:uppercase" style={{ fontSize: u(2.9), marginTop: u(1) }}>
                                {longDay(now)}
                            </p>
                            {offline ? (
                                <p className="text-[#E0A15C]" style={{ fontSize: u(2.4), marginTop: u(3) }}>
                                    Le serveur est éteint : pas de film pour le moment.
                                </p>
                            ) : (
                                upcoming.length > 0 && (
                                    <ul className="w-full border-t border-[#b7a6c4]/20 text-left" style={{ marginTop: u(2.6), paddingTop: u(1.8), fontSize: u(2.4) }}>
                                        {upcoming.map((item, i) => (
                                            <li key={`${item.title}-${i}`} className="flex items-baseline justify-between" style={{ gap: u(2), padding: `${u(0.5)} 0` }}>
                                                <span className="min-w-0 truncate">
                                                    {item.title} <span className="text-[#92869a]">{item.label}</span>
                                                </span>
                                                <span className="shrink-0 text-[#b7a6c4]">{releaseWhen(item.air_date, now, item.kind)}</span>
                                            </li>
                                        ))}
                                    </ul>
                                )
                            )}
                        </div>
                    )}
                </div>
                {lamps.state !== "none" && (
                    <p
                        className={cn(
                            "absolute flex items-center rounded-full bg-[#08050c]/85 font-semibold",
                            lamps.state === "unreachable" ? "border border-dashed border-[#7a5330] text-[#E0A15C]" : lamps.state === "on" ? "border border-[#2b2236] text-[#ffcf94]" : "border border-[#2b2236]",
                        )}
                        style={{ left: u(2.2), bottom: u(2), gap: u(0.9), fontSize: u(2), padding: `${u(1)} ${u(1.8)}` }}
                    >
                        <Lightbulb style={{ width: u(2.4), height: u(2.4) }} />
                        {lamps.text}
                    </p>
                )}
            </section>

            {/* ── Les commandes ── */}
            <aside className="flex shrink-0 flex-col landscape:w-[calc(var(--u)*46)]" style={{ gap: u(1.6) }}>
                {showScenes && (
                    <section className={cn(card, "min-h-0 flex-1 portrait:min-h-[calc(var(--u)*34)]")} style={cardStyle}>
                        <CardTitle icon={Lightbulb}>Ambiances</CardTitle>
                        <SceneTiles decor={decor} onScene={onScene} />
                    </section>
                )}
                {amp && (
                    <section className={card} style={cardStyle}>
                        <CardTitle icon={Volume2}>Son</CardTitle>
                        {amp.power === "on" ? (
                            <div className="flex items-center" style={{ gap: u(1.6) }}>
                                <VolumeButton label="Baisser le volume" icon={Minus} onClick={() => onCommand({ action: "volume_step", value: -3 })} />
                                <button type="button" className="min-w-0 flex-1 text-center" onClick={() => onCommand({ action: "mute", value: !amp.mute })} aria-label={amp.mute ? "Remettre le son" : "Couper le son"}>
                                    <span className="flex items-center justify-center font-semibold leading-none tabular-nums" style={{ fontSize: u(3.8), gap: u(0.8) }}>
                                        {amp.mute && <VolumeX className="text-[#E0A15C]" style={{ width: u(3), height: u(3) }} />}
                                        {amp.volume_pct ?? "—"} %
                                    </span>
                                    <span className="block overflow-hidden rounded-full bg-[#2b2236]" style={{ height: u(0.9), marginTop: u(0.9) }}>
                                        <span className="block h-full rounded-full bg-[linear-gradient(90deg,#8a5a2e,#e0a15c)]" style={{ width: `${Math.max(0, Math.min(100, amp.volume_pct ?? 0))}%` }} />
                                    </span>
                                    <span className="block truncate text-[#92869a]" style={{ fontSize: u(1.8), marginTop: u(0.7) }}>
                                        {amp.mute ? "Son coupé" : prettyName(amp.input)}
                                    </span>
                                </button>
                                <VolumeButton label="Monter le volume" icon={Plus} onClick={() => onCommand({ action: "volume_step", value: 3 })} />
                            </div>
                        ) : (
                            <p className="text-[#92869a]" style={{ fontSize: u(2.3) }}>
                                Ampli en veille
                            </p>
                        )}
                    </section>
                )}
                <button type="button" onClick={onBlank} className={cn(card, "items-center justify-center active:scale-[0.98]", !showScenes && "portrait:mt-auto")} style={{ ...cardStyle, padding: u(1.5) }}>
                    <span className="flex items-center font-semibold" style={{ fontSize: u(2.4), gap: u(1.1) }}>
                        <MoonStar className="text-[#a88bd0]" style={{ width: u(2.8), height: u(2.8) }} />
                        Écran noir
                    </span>
                    <span className="text-[#92869a]" style={{ fontSize: u(1.7) }}>
                        toucher pour le rallumer
                    </span>
                </button>
            </aside>
        </div>
    );
}

function CardTitle({ icon: Icon, children }: { icon: typeof Lightbulb; children: ReactNode }) {
    return (
        <p className="flex shrink-0 items-center font-semibold uppercase text-[#92869a]" style={{ fontSize: u(1.9), gap: u(1), letterSpacing: "0.08em", marginBottom: u(1.4) }}>
            <Icon style={{ width: u(2.3), height: u(2.3) }} />
            {children}
        </p>
    );
}

function VolumeButton({ label, icon: Icon, onClick }: { label: string; icon: typeof Plus; onClick: () => void }) {
    return (
        <button type="button" onClick={onClick} aria-label={label} className="flex shrink-0 items-center justify-center border border-[#33283f] bg-[#1b1524] active:scale-95" style={{ width: u(8), height: u(7.4), borderRadius: u(1.8) }}>
            <Icon style={{ width: u(3.4), height: u(3.4) }} />
        </button>
    );
}

/* ── Le dessin (fixe, sans animation) ───────────────────────── */

const FOLDS = [0, 15, 32, 51, 72, 95];
function Curtain({ side }: { side: "left" | "right" }) {
    return (
        <svg aria-hidden viewBox="0 0 100 600" preserveAspectRatio="none" className={cn("absolute inset-y-0 h-full w-[13%]", side === "left" ? "left-0" : "right-0 -scale-x-100")}>
            <path d="M0 0H100C96 160 97 330 84 600H0z" fill="#3b1534" />
            {FOLDS.map((x, i) => (
                <path key={x} d={`M${x} 0C${x + 3} 200 ${x * 0.92 + 2} 400 ${x * 0.86} 600H${x * 0.86 + 6}C${x * 0.92 + 9} 400 ${x + 9} 200 ${x + 8} 0z`} fill={i % 2 ? "#1c0a1c" : "#571f48"} opacity={0.75} />
            ))}
        </svg>
    );
}

/** Un spot dessiné par ampoule réglée : allumé (sa couleur), éteint, ou barré s'il ne répond pas. */
function Spots({ lights }: { lights: DecorLight[] }) {
    const spots = SPOTS.map((key) => lights.find((light) => light.spot === key)).filter((light): light is DecorLight => !!light);
    const x = (i: number) => (spots.length === 1 ? 500 : 120 + (i * 760) / (spots.length - 1));
    const rgb = (light: DecorLight) => light.color?.join(",") ?? AMBER;
    return (
        <>
            <svg aria-hidden viewBox="0 0 1000 600" preserveAspectRatio="none" className="absolute inset-x-0 top-[5%] h-[95%] w-full">
                <defs>
                    {spots.map((light, i) => (
                        <linearGradient key={light.spot} id={`faisceau-${i}`} x1="0" y1="0" x2="0" y2="1">
                            <stop offset="0" stopColor={`rgb(${rgb(light)})`} stopOpacity={0.62 * (0.35 + 0.65 * (light.level ?? 1))} />
                            <stop offset="1" stopColor={`rgb(${rgb(light)})`} stopOpacity={0} />
                        </linearGradient>
                    ))}
                </defs>
                {spots.map((light, i) => light.state === "on" && <path key={light.spot} d={`M${x(i) - 9} 26h18L${x(i) + 150} 600H${x(i) - 150}z`} fill={`url(#faisceau-${i})`} />)}
            </svg>
            {spots.map((light, i) => (
                <span
                    key={light.spot}
                    aria-hidden
                    className={cn("absolute", light.state === "unavailable" ? "border border-[#9a6636]/70 bg-[#0b0710]" : light.state === "off" && "border border-[#54425f] bg-[#2d2338]")}
                    style={{
                        left: `${x(i) / 10}%`,
                        top: "8.5%",
                        width: u(2.7),
                        height: u(1.4),
                        marginLeft: u(-1.35),
                        borderRadius: "3px 3px 11px 11px",
                        ...(light.state === "on" ? { background: `rgb(${rgb(light)})`, boxShadow: `0 3px 22px 7px rgb(${rgb(light)})` } : {}),
                    }}
                />
            ))}
        </>
    );
}

function Seat({ x, y, scale, fill, edge }: { x: number; y: number; scale: number; fill: string; edge: string }) {
    return (
        <g transform={`translate(${x} ${y}) scale(${scale})`}>
            <path d="M-46 22a10 10 0 0 1 20 0v80h-20zM26 22a10 10 0 0 1 20 0v80H26z" fill={fill} stroke={edge} strokeWidth={1.5} />
            <path d="M-32 100V-8a22 22 0 0 1 22-22h20a22 22 0 0 1 22 22v108z" fill={fill} stroke={edge} strokeWidth={1.5} />
            <path d="M-20 -8a12 12 0 0 1 12-12H8a12 12 0 0 1 12 12v10h-40z" fill={edge} opacity={0.35} />
            <path d="M-20 26h40M-20 50h40" stroke={edge} strokeWidth={1.5} opacity={0.5} />
        </g>
    );
}
function Seats() {
    return (
        <svg aria-hidden viewBox="0 0 1000 210" preserveAspectRatio="xMidYMax slice" className="absolute inset-x-0 bottom-0 h-[30%] w-full">
            {[150, 290, 430, 570, 710, 850].map((x) => (
                <Seat key={x} x={x} y={62} scale={0.95} fill="#1d1226" edge="#4a2f55" />
            ))}
            <path d="M0 158h1000v52H0z" fill="#0b0710" />
            {[80, 248, 416, 584, 752, 920].map((x) => (
                <Seat key={x} x={x} y={118} scale={1.25} fill="#120b19" edge="#6a4038" />
            ))}
        </svg>
    );
}
