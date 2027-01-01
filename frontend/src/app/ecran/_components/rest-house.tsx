"use client";

// Rôle : écran au repos avec le décor « Maison » (ADR-026) : la maison avec
// l'heure et les pastilles du jour, puis « Ce soir » en grandes affiches, ou les
// panneaux du créneau en cours. Tout tient sur l'écran, sans défiler.

import { useState, type ReactNode } from "react";
import { BatteryWarning, ShieldCheck, Trash2, WifiOff, Zap } from "lucide-react";
import { hhmm, longDay, type Ambient, type AmbientHomeItem } from "@/lib/ambient";
import { decorChips, localDay, skyAt, type AmbientDecor, type DecorChip } from "@/lib/screen-decor";
import { cn } from "@/lib/utils";
import { u } from "../_lib/units";
import { HouseScene, OnRoof } from "./house-scene";
import { EmbeddedPage } from "./embedded-page";
import { LocalScene, OnLocalRoof } from "./local-scene";
import { DecorPanels } from "./rest-panels";

const CHIP_ICONS: Record<DecorChip["icon"], typeof Zap> = { tempo: Zap, bin: Trash2, alarm: ShieldCheck, offline: WifiOff };

export function RestHouse({
    now,
    dataAt,
    offline,
    decor,
    weather,
    showClock,
    tonight,
    rows,
    notes = [],
}: {
    now: Date;
    /** Heure de la dernière réponse du serveur (ms) */
    dataAt: number;
    offline: boolean;
    decor: AmbientDecor;
    weather: Ambient["weather"];
    showClock: boolean;
    /** Rangée « Ce soir », ou null */
    tonight: ReactNode;
    /** Panneaux, rangée par rangée */
    rows: ReactNode[][];
    /** Mesures de la maison (véranda, voiture…) en pastilles, quand « Ce soir » prend la place des panneaux */
    notes?: AmbientHomeItem[];
}) {
    const alone = rows.length === 0 && !tonight;
    const framing = alone ? "tall" : tonight ? "wide" : "normal";
    const chips = decorChips(decor, now, dataAt, offline);
    // Adresse de la page qui dessine la vraie maison, une fois qu'elle s'est dite prête
    const [readyUrl, setReadyUrl] = useState<string | null>(null);
    const sceneUrl = decor.scene_url ?? null;
    const local = sceneUrl !== null && readyUrl === sceneUrl;
    return (
        <DecorPanels.Provider value={true}>
            <div
                className="pointer-events-none fixed inset-0"
                style={{ background: "radial-gradient(70vw 75vh at 0 100%, #10264a, transparent 60%), radial-gradient(70vw 75vh at 100% 60%, #28184a, transparent 60%), #060912" }}
            />
            <div className="relative flex min-h-[100dvh] flex-col landscape:h-[100dvh]" style={{ padding: u(2.5), gap: u(2) }}>
                <section
                    // Avec « Ce soir », hauteur fixe ; sinon la maison prend la place qui reste
                    className={cn("relative shrink-0 overflow-hidden border border-white/10 portrait:!h-[calc(var(--u)*46)]", alone && "landscape:flex-1")}
                    style={{ height: u(tonight ? 26 : 37), borderRadius: u(3.6) }}
                >
                    {!local && (
                        <HouseScene
                            lights={offline ? [] : decor.lights}
                            sky={skyAt(now)}
                            weather={offline ? "" : (weather?.icon ?? "")}
                            car={decor.car === true && !offline}
                            day={localDay(now)}
                            framing={framing}
                        />
                    )}
                    {sceneUrl && <LocalScene key={sceneUrl} url={sceneUrl} ready={local} onReady={setReadyUrl} />}
                    <div className="absolute" style={{ left: u(4.2), top: u(tonight ? 2 : 2.6), textShadow: "0 2px 16px rgba(0,0,0,.55)" }}>
                        {showClock && (
                            <>
                                <p className="font-extralight leading-none tracking-tighter tabular-nums text-white" style={{ fontSize: u(tonight ? 9.6 : 13) }}>
                                    {hhmm(now)}
                                </p>
                                <p className="font-medium text-white first-letter:uppercase" style={{ fontSize: u(tonight ? 2.5 : 2.7), marginTop: u(tonight ? 0.3 : 0.6) }}>
                                    {longDay(now)}
                                    {weather && !offline && weather.temperature !== null && <span className="text-white/75"> · {Math.round(weather.temperature)}°</span>}
                                </p>
                            </>
                        )}
                    </div>
                    {notes.length > 0 && (
                        // Dans le ciel, à droite ; la marge laisse libre le bouton « ⋮ » de l'appli
                        <ul className="absolute flex flex-col items-end" style={{ right: u(7), top: u(2), gap: u(0.9), maxWidth: "26%" }}>
                            {notes.map((note, i) => (
                                <li
                                    key={`${note.name}-${i}`}
                                    className="max-w-full truncate rounded-full border border-white/[0.14] bg-[#0a1020]/75 text-slate-300"
                                    style={{ fontSize: u(2.1), padding: `${u(0.7)} ${u(1.7)}` }}
                                >
                                    {note.name}{" "}
                                    <span className={cn("font-semibold tabular-nums", note.tone === "alert" ? "text-[#FFC266]" : "text-white")}>
                                        {note.value}
                                        {note.unit && ` ${note.unit}`}
                                    </span>
                                </li>
                            ))}
                        </ul>
                    )}
                    {/* À gauche de la maison (elle commence à la moitié du dessin) : rien ne la recouvre */}
                    <div className="absolute flex flex-wrap" style={{ left: u(4), bottom: u(tonight ? 1.6 : 2.2), gap: u(0.9), maxWidth: "46%" }}>
                        {chips.map((chip) => {
                            const Icon = chip.text === "Serveur éteint, jour rouge" ? BatteryWarning : CHIP_ICONS[chip.icon];
                            return (
                                <span
                                    key={chip.key}
                                    className="inline-flex items-center rounded-full border border-white/[0.14] bg-[#0a1020]/75 font-semibold text-slate-100"
                                    style={{ fontSize: u(1.9), gap: u(0.9), padding: `${u(0.85)} ${u(1.7)}` }}
                                >
                                    <Icon style={{ width: u(2.3), height: u(2.3), color: chip.color }} />
                                    {chip.text}
                                </span>
                            );
                        })}
                    </div>
                    {/* Toujours là serveur éteint : la page vient d'une autre machine */}
                    {decor.page &&
                        (local ? (
                            <OnLocalRoof wide={framing === "wide"}>
                                <EmbeddedPage page={decor.page} />
                            </OnLocalRoof>
                        ) : (
                            <OnRoof framing={framing}>
                                <EmbeddedPage page={decor.page} />
                            </OnRoof>
                        ))}
                </section>
                {tonight}
                {rows.map((panels, i) => (
                    <div key={i} className="flex portrait:flex-col landscape:min-h-0 landscape:flex-1" style={{ gap: u(2) }}>
                        {panels}
                    </div>
                ))}
            </div>
        </DecorPanels.Provider>
    );
}
