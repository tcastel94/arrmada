"use client";

// Rôle : rangée « Ce soir » (reprendre, Ma liste, nouveautés) et
// confirmation avant de lancer un titre sur la TV de la pièce.

import { useEffect, useState } from "react";
import { createPortal } from "react-dom";
import { AnimatePresence, motion } from "framer-motion";
import { Loader2, Play, Popcorn } from "lucide-react";
import type { Ambient, AmbientTile } from "@/lib/ambient";
import { cn } from "@/lib/utils";
import { u } from "../_lib/units";
import type { PlayHandler } from "./rest-view";

/* ── « Ce soir » : choisir quoi regarder, le lancer sur la TV ─── */

const TONIGHT_TABS = [
    { key: "resume", label: "Reprendre" },
    { key: "suggestions", label: "Suggestions" },
    { key: "watchlist", label: "Ma liste" },
    { key: "fresh", label: "Nouveaux films" },
    { key: "episodes", label: "Nouveaux épisodes" },
    { key: "family", label: "En famille" },
] as const;
type TonightKey = (typeof TONIGHT_TABS)[number]["key"];

/** Libellés courts des écrans avec décor (la place manque) */
const SHORT_LABELS: Partial<Record<TonightKey | "front", string>> = { fresh: "Nouveautés", episodes: "Épisodes" };

/** « The Bear · S02E04 » : l'épisode qui va vraiment être lancé, même si la vignette en annonce plusieurs. */
function episodeTitle(tile: AmbientTile): string {
    const { season, episode } = tile.play ?? {};
    if (season == null || episode == null) return `${tile.title} · ${tile.subtitle}`;
    return `${tile.title} · S${String(season).padStart(2, "0")}E${String(episode).padStart(2, "0")}`;
}

/** « À la une » : titres commencés montrés avant les suggestions. */
const FRONT_RESUME = 3;
/** À partir de ce nombre d'affiches, la rangée remplit l'écran à elle seule. */
const FULL_ROW = 8;

/** Y a-t-il quelque chose à proposer ce soir ? */
export const hasTonightTiles = (tonight: Ambient["tonight"]): boolean => !!tonight && TONIGHT_TABS.some((tab) => (tonight[tab.key]?.length ?? 0) > 0);

export function TonightShelf({
    tonight,
    inRoom,
    onPlay,
    tileWidth = 15,
    compact = false,
    accent = "#4A9EFF",
    heading = true,
}: {
    tonight: NonNullable<Ambient["tonight"]>;
    inRoom: string;
    onPlay: PlayHandler;
    /** Largeur d'une affiche, en unités d'écran */
    tileWidth?: number;
    /** Une seule ligne sous l'affiche (écrans avec décor : la place manque) */
    compact?: boolean;
    /** Couleur de l'onglet choisi quand `compact` */
    accent?: string;
    /** Titre « Ce soir » devant les onglets */
    heading?: boolean;
}) {
    // Une seule rangée à la fois (lisible depuis le canapé) : onglets, et
    // seulement ceux qui ont quelque chose à proposer
    const tabs = TONIGHT_TABS.filter((tab) => (tonight[tab.key]?.length ?? 0) > 0);
    // Décor avec la place pour un onglet de plus : « À la une » s'ouvre d'abord,
    // pour voir des suggestions sans rien toucher même s'il y a beaucoup à reprendre
    const front = compact && heading && (tonight.suggestions?.length ?? 0) > 0 && tonight.resume.length > 0;
    const [picked, setPicked] = useState<TonightKey | "front" | null>(null);
    const active = tabs.find((tab) => tab.key === picked)?.key ?? (front ? "front" : tabs[0]?.key);
    const [chosen, setChosen] = useState<AmbientTile | null>(null);
    if (!active) return null;
    // Décors : une rangée courte (« Reprendre » n'a souvent que deux ou trois
    // titres) est complétée par des suggestions de la médiathèque
    const main = active === "front" ? tonight.resume.slice(0, FRONT_RESUME) : (tonight[active] ?? []);
    const more = compact && active !== "suggestions" && main.length < FULL_ROW ? (tonight.suggestions ?? []) : [];
    return (
        // shrink-0 : les affiches gardent toujours leur taille ; ce sont les panneaux du bas qui cèdent
        <section className="flex shrink-0 flex-col" style={{ gap: u(compact ? 1.4 : 1.8) }}>
            <div className="flex items-center overflow-x-auto [scrollbar-width:none] [&::-webkit-scrollbar]:hidden" style={{ gap: u(compact ? 1 : 1.2) }}>
                {heading && (
                    <p className="flex shrink-0 items-center whitespace-nowrap text-slate-300" style={{ fontSize: u(compact ? 3 : 3.4), gap: u(1.2), marginRight: u(compact ? 1 : 1.5) }}>
                        <Popcorn style={{ width: u(3.6), height: u(3.6), color: accent }} />
                        Ce soir
                    </p>
                )}
                {[...(front ? [{ key: "front" as const, label: "À la une" }] : []), ...tabs].map((tab) => (
                    <button
                        key={tab.key}
                        type="button"
                        onClick={() => setPicked(tab.key)}
                        className={cn(
                            "shrink-0 whitespace-nowrap rounded-full transition-colors duration-200",
                            tab.key !== active ? "bg-white/[0.08] text-slate-300 active:bg-white/[0.15]" : compact ? "font-semibold text-[#0b1220]" : "bg-white text-black",
                        )}
                        style={{ fontSize: u(!heading ? 2.25 : compact ? 2.35 : 2.6), padding: `${u(0.9)} ${u(!heading ? 1.6 : compact ? 1.8 : 2.4)}`, background: compact && tab.key === active ? accent : undefined }}
                    >
                        {(compact && SHORT_LABELS[tab.key]) || tab.label}
                    </button>
                ))}
            </div>
            {/* Défilement horizontal au doigt ; « snap » : les affiches s'alignent au bord */}
            <div
                key={active}
                className="flex snap-x snap-mandatory overflow-x-auto overscroll-x-contain [scrollbar-width:none] [&::-webkit-scrollbar]:hidden"
                style={{ gap: u(2.4), scrollPaddingLeft: 0 }}
            >
                {main.map((tile, i) => (
                    <TonightTile key={`${tile.title}-${tile.subtitle}-${i}`} tile={tile} index={i} width={tileWidth} compact={compact} onPick={() => setChosen(tile)} />
                ))}
                {more.length > 0 && (
                    <p
                        className="flex shrink-0 items-center justify-center border-r border-white/15 font-semibold uppercase text-slate-400 [writing-mode:vertical-rl]"
                        style={{ height: u(tileWidth * 1.5), fontSize: u(1.9), letterSpacing: "0.14em", paddingRight: u(0.6), transform: "rotate(180deg)" }}
                    >
                        Suggestions
                    </p>
                )}
                {more.map((tile, i) => (
                    <TonightTile key={`plus-${tile.title}-${i}`} tile={tile} index={main.length + i} width={tileWidth} compact={compact} onPick={() => setChosen(tile)} />
                ))}
            </div>
            {/* Portail vers <body> : la page entière est décalée de quelques pixels
                (anti-marquage, `transform`), ce qui casserait le « plein écran » fixe */}
            {createPortal(
                <AnimatePresence>
                    {chosen && <LaunchSheet tile={chosen} inRoom={inRoom} onPlay={onPlay} onClose={() => setChosen(null)} />}
                </AnimatePresence>,
                document.body,
            )}
        </section>
    );
}

function TonightTile({ tile, index, width, compact, onPick }: { tile: AmbientTile; index: number; width: number; compact: boolean; onPick: () => void }) {
    return (
        <motion.button
            type="button"
            onClick={onPick}
            initial={{ opacity: 0, y: 8 }}
            animate={{ opacity: 1, y: 0 }}
            transition={{ duration: 0.35, delay: Math.min(index, 6) * 0.04, ease: [0.22, 1, 0.36, 1] }}
            whileTap={{ scale: 0.96 }}
            className="shrink-0 snap-start text-left"
            style={{ width: u(width) }}
        >
            <div className="relative overflow-hidden bg-white/[0.06]" style={{ aspectRatio: "2 / 3", borderRadius: u(1.6) }}>
                {tile.poster ? (
                    // eslint-disable-next-line @next/next/no-img-element -- affiches distantes (Radarr / TMDB), pas d'optimisation Next ici
                    <img src={tile.poster} alt="" loading="lazy" className="absolute inset-0 h-full w-full object-cover" />
                ) : (
                    <div className="absolute inset-0 flex items-center justify-center p-3 text-center text-slate-300" style={{ fontSize: u(2.6) }}>
                        {tile.title}
                    </div>
                )}
                {tile.progress !== null && (
                    <div className="absolute inset-x-0 bottom-0 bg-black/50" style={{ height: u(0.7) }}>
                        <div className="h-full bg-[#4A9EFF]" style={{ width: `${tile.progress}%` }} />
                    </div>
                )}
            </div>
            <p className="truncate text-slate-200" style={{ fontSize: u(width >= 30 ? 3 : compact ? 2.1 : 2.4), marginTop: u(compact ? 0.7 : 1) }}>
                {tile.title}
            </p>
            {!compact && (
                <p className="truncate text-slate-500" style={{ fontSize: u(2.1) }}>
                    {tile.subtitle}
                </p>
            )}
        </motion.button>
    );
}

/**
 * Confirmation avant de lancer : un enfant qui tapote la tablette ne doit
 * pas déclencher un film. Un toucher en dehors annule.
 */
function LaunchSheet({ tile, inRoom, onPlay, onClose }: { tile: AmbientTile; inRoom: string; onPlay: PlayHandler; onClose: () => void }) {
    const [state, setState] = useState<{ kind: "idle" | "sending" | "sent" | "error"; text?: string }>({ kind: "idle" });

    // Envoyé : la fenêtre se ferme seule après un court message
    useEffect(() => {
        if (state.kind !== "sent") return;
        const timer = setTimeout(onClose, 2_500);
        return () => clearTimeout(timer);
    }, [state.kind, onClose]);

    const launch = async () => {
        if (!tile.play || state.kind === "sending") return;
        setState({ kind: "sending" });
        try {
            const sent = await onPlay(tile.play);
            setState({
                kind: "sent",
                text: sent.online ? `Lancement sur ${sent.device}…` : `${sent.device} semble éteinte : allume-la, la demande attend 2 min.`,
            });
        } catch (err) {
            setState({ kind: "error", text: err instanceof Error ? err.message : "Envoi impossible" });
        }
    };

    // Série proposée sans avoir été commencée : elle démarre au tout premier épisode
    const what = tile.kind === "episode" ? episodeTitle(tile) : tile.kind === "series" && tile.play && !tile.play.resume ? `${tile.title} · premier épisode` : tile.title;
    return (
        <motion.div
            // Rendue hors de la page (portail) : l'unité --u y est redéclarée
            className="fixed inset-0 z-50 flex items-end justify-center bg-black/60 backdrop-blur-sm landscape:[--u:min(1vh,0.625vw)] portrait:[--u:min(0.625vh,1vw)]"
            initial={{ opacity: 0 }}
            animate={{ opacity: 1 }}
            exit={{ opacity: 0 }}
            transition={{ duration: 0.2 }}
            onClick={onClose}
        >
            <motion.div
                className="relative w-full overflow-hidden bg-[#1C1C1E]"
                style={{ maxWidth: u(110), margin: u(4), borderRadius: u(3) }}
                initial={{ y: 40, opacity: 0 }}
                animate={{ y: 0, opacity: 1 }}
                exit={{ y: 40, opacity: 0 }}
                transition={{ type: "spring", stiffness: 380, damping: 34 }}
                onClick={(event) => event.stopPropagation()}
            >
                {tile.fanart && (
                    <div className="absolute inset-0 bg-cover bg-center opacity-25" style={{ backgroundImage: `url(${tile.fanart})` }} />
                )}
                <div className="relative flex items-center" style={{ padding: u(4), gap: u(4) }}>
                    {tile.poster && (
                        // eslint-disable-next-line @next/next/no-img-element -- affiche distante
                        <img src={tile.poster} alt="" className="shrink-0 object-cover" style={{ width: u(16), aspectRatio: "2 / 3", borderRadius: u(1.4) }} />
                    )}
                    <div className="min-w-0 flex-1">
                        <p className="text-slate-400" style={{ fontSize: u(2.6) }}>
                            {tile.play ? (tile.play.resume && tile.progress ? `Reprendre sur la TV${inRoom}` : `Lancer sur la TV${inRoom}`) : "Ma liste"}
                        </p>
                        <p className="font-semibold text-white" style={{ fontSize: u(4.4), lineHeight: 1.15, marginTop: u(0.8) }}>
                            {what}
                        </p>
                        {!tile.play && (
                            <p className="text-slate-400" style={{ fontSize: u(2.8), marginTop: u(1.4) }}>
                                Série pas encore commencée : choisis l&apos;épisode depuis la TV.
                            </p>
                        )}
                        {state.text && (
                            <p
                                className={state.kind === "error" ? "text-[#FF6961]" : "text-[#8CC4FF]"}
                                style={{ fontSize: u(2.8), marginTop: u(1.4) }}
                            >
                                {state.text}
                            </p>
                        )}
                        <div className="flex" style={{ gap: u(2), marginTop: u(3) }}>
                            {tile.play && state.kind !== "sent" && (
                                <button
                                    type="button"
                                    onClick={launch}
                                    disabled={state.kind === "sending"}
                                    className="flex items-center rounded-full bg-[#4A9EFF] font-semibold text-white transition-opacity active:opacity-80 disabled:opacity-60"
                                    style={{ fontSize: u(3), padding: `${u(1.6)} ${u(4)}`, gap: u(1.2) }}
                                >
                                    {state.kind === "sending" ? (
                                        <Loader2 className="animate-spin" style={{ width: u(3.2), height: u(3.2) }} />
                                    ) : (
                                        <Play className="fill-current" style={{ width: u(3.2), height: u(3.2) }} />
                                    )}
                                    {tile.play.resume && tile.progress ? "Reprendre" : "Lancer"}
                                </button>
                            )}
                            <button
                                type="button"
                                onClick={onClose}
                                className="rounded-full bg-white/[0.1] text-slate-200 active:bg-white/[0.18]"
                                style={{ fontSize: u(3), padding: `${u(1.6)} ${u(4)}` }}
                            >
                                {state.kind === "sent" || !tile.play ? "Fermer" : "Annuler"}
                            </button>
                        </div>
                    </div>
                </div>
            </motion.div>
        </motion.div>
    );
}
