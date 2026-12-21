"use client";

// Rôle : ambiances de la pièce (scènes choisies par l'administrateur, ADR-026) :
// les tuiles, et le bouton qui les ouvre pendant un film.

import { useState } from "react";
import { Clapperboard, DoorOpen, Lightbulb, Loader2, Popcorn, Power, Utensils } from "lucide-react";
import type { AmbientDecor, SceneOrder } from "@/lib/screen-decor";
import { lampsSummary } from "@/lib/screen-decor";
import { cn } from "@/lib/utils";
import { u } from "../_lib/units";
import { SheetFrame } from "./remote-sheets";

export type SceneHandler = (order: SceneOrder) => Promise<void>;

/** Pictogramme d'après le nom de l'ambiance. */
function sceneIcon(name: string) {
    const n = name.toLowerCase();
    if (/film|cin[ée]/.test(n)) return Clapperboard;
    if (/entracte|pause/.test(n)) return Popcorn;
    if (/repas|manger|d[îi]ner/.test(n)) return Utensils;
    if (/fin|sortie/.test(n)) return DoorOpen;
    return Lightbulb;
}

export function SceneTiles({ decor, onScene, onDone }: { decor: AmbientDecor; onScene: SceneHandler; onDone?: () => void }) {
    const [busy, setBusy] = useState<number | null>(null);
    // Dernière ambiance lancée d'ici : Home Assistant ne dit pas laquelle est « en cours »
    const [last, setLast] = useState<number | null>(null);
    const [error, setError] = useState<string | null>(null);
    const lamps = lampsSummary(decor.lights);
    const unreachable = lamps.state === "unreachable";

    const run = async (index: number, order: SceneOrder) => {
        if (busy !== null) return;
        setBusy(index);
        setError(null);
        try {
            await onScene(order);
            setLast(index);
            onDone?.();
        } catch (err) {
            setError(err instanceof Error ? err.message : "Envoi impossible");
        } finally {
            setBusy(null);
        }
    };

    return (
        <div className="flex min-h-0 flex-1 flex-col" style={{ gap: u(1.2) }}>
            {(unreachable || error) && (
                <p className="shrink-0 border border-dashed border-[#7a5330] text-[#E0A15C]" style={{ fontSize: u(1.9), lineHeight: 1.35, padding: `${u(1)} ${u(1.5)}`, borderRadius: u(1.5) }}>
                    {error ?? "Interrupteur mural coupé ? Sans courant, une ambiance n'aura aucun effet."}
                </p>
            )}
            {/* Grisées mais touchables : le courant peut être revenu sans que Home Assistant le sache encore */}
            <div className={cn("grid min-h-0 flex-1 grid-cols-2", unreachable && "opacity-50")} style={{ gap: u(1.2), gridAutoRows: `minmax(${u(7)}, 1fr)` }}>
                {decor.scenes.map((name, index) => {
                    const Icon = busy === index ? Loader2 : sceneIcon(name);
                    const active = last === index && !unreachable;
                    return (
                        <button
                            key={`${name}-${index}`}
                            type="button"
                            onClick={() => run(index, { scene: index })}
                            className={cn(
                                "flex min-w-0 items-center border text-left font-semibold transition-transform active:scale-[0.97]",
                                active ? "border-[#c98a48] bg-[linear-gradient(#5a3a1c,#38230f)] text-[#ffdcae]" : "border-[#33283f] bg-[linear-gradient(#211930,#171122)] text-[#dccfe6]",
                            )}
                            style={{ gap: u(1.3), padding: `0 ${u(1.7)}`, borderRadius: u(2), fontSize: u(2.3) }}
                        >
                            <Icon className={cn("shrink-0", busy === index && "animate-spin", active ? "text-[#ffc27a]" : "text-[#a88bd0]")} style={{ width: u(3.4), height: u(3.4) }} />
                            <span className="min-w-0 leading-tight">{name}</span>
                        </button>
                    );
                })}
            </div>
            {decor.can_turn_off && (
                <button
                    type="button"
                    onClick={() => run(-1, { off: true })}
                    className={cn("flex shrink-0 items-center justify-center border border-[#33283f] font-semibold text-[#d8cbbd] transition-transform active:scale-[0.98]", unreachable && "opacity-50")}
                    style={{ gap: u(1.2), height: u(6.4), borderRadius: u(2), fontSize: u(2.3) }}
                >
                    {busy === -1 ? <Loader2 className="animate-spin" style={{ width: u(3), height: u(3) }} /> : <Power className="text-[#92869a]" style={{ width: u(3), height: u(3) }} />}
                    Éteindre
                </button>
            )}
        </div>
    );
}

/** Pendant un film : un bouton discret dans le bandeau, les ambiances dans une feuille. */
export function SceneButton({ decor, onScene }: { decor: AmbientDecor; onScene: SceneHandler }) {
    const [open, setOpen] = useState(false);
    return (
        <>
            <button
                type="button"
                onClick={() => setOpen(true)}
                className="flex shrink-0 items-center whitespace-nowrap rounded-full bg-white/[0.05] text-slate-300 active:scale-95"
                style={{ fontSize: u(2.6), gap: u(0.8), padding: `${u(1.3)} ${u(1.6)}` }}
            >
                <Lightbulb style={{ width: u(3.4), height: u(3.4) }} />
                Ambiance
            </button>
            {open && (
                <SheetFrame title="Ambiance" onClose={() => setOpen(false)}>
                    <div className="flex flex-col" style={{ minHeight: u(34) }}>
                        <SceneTiles decor={decor} onScene={onScene} onDone={() => setTimeout(() => setOpen(false), 600)} />
                    </div>
                </SheetFrame>
            )}
        </>
    );
}
