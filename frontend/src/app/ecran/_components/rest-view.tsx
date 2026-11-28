"use client";

// Rôle : affichage au repos (aucun film) : grande horloge, « Ce soir »,
// panneaux À venir / Téléchargements / Ampli et leurs fiches au toucher.

import { useState } from "react";
import { createPortal } from "react-dom";
import { AnimatePresence } from "framer-motion";
import { activeWidgets, hhmm, longDay, type Ambient, type AmbientDownloadDetail, type AmbientPlay, type AmbientUpcoming, type WidgetKey } from "@/lib/ambient";
import { u } from "../_lib/units";
import { TonightShelf } from "./tonight";
import { AmpPanel, DownloadsPanel, HomePanel, UpcomingPanel, WeatherPanel } from "./rest-panels";
import { DownloadSheet, UpcomingSheet } from "./detail-sheets";

/* ── Au repos ────────────────────────────────────────────────── */

/** Lancer un titre de « Ce soir » : renvoie la TV qui l'a reçu. */
export type PlayHandler = (play: AmbientPlay) => Promise<{ device: string; online: boolean }>;

/** Fiche ouverte au toucher depuis les panneaux du repos. */
type RestSheet = { kind: "upcoming"; item: AmbientUpcoming } | { kind: "download"; key: string; title: string } | null;

export function RestView({
    now,
    data,
    onPlay,
    loadDownload,
}: {
    now: Date;
    data?: Ambient;
    onPlay: PlayHandler;
    loadDownload: (key: string) => Promise<AmbientDownloadDetail>;
}) {
    const [sheet, setSheet] = useState<RestSheet>(null);
    const room = data?.room_label;
    const amp = data?.amp ?? null;
    // Widgets du créneau en cours (réglés par écran dans la web app, ADR-023).
    // `now` change chaque seconde : le passage d'un créneau à l'autre est immédiat.
    const widgets = activeWidgets(data?.layout, now);
    const shows = (key: WidgetKey) => widgets.includes(key);
    const tonight = shows("tonight") ? (data?.tonight ?? null) : null;
    const hasTonight = !!tonight && (tonight.resume.length > 0 || tonight.watchlist.length > 0 || tonight.fresh.length > 0);
    // Panneaux du bas, dans l'ordre choisi ; un panneau sans rien à montrer est omis
    const panels = !data
        ? []
        : widgets.filter(
              (key) =>
                  (key === "upcoming" && data.upcoming.length > 0) ||
                  (key === "downloads" && data.downloads.length > 0) ||
                  (key === "amp" && !!amp) ||
                  key === "weather" ||
                  key === "home",
          );
    const hasPanels = panels.length > 0;
    // « dans le salon » / « dans la salle de cinéma »
    const inRoom = room ? ` dans ${room === "Salle de cinéma" ? "la salle de cinéma" : `le ${room.toLowerCase()}`}` : "";
    // Horloge seule (créneau de nuit…) : centrée et très grande, comme un réveil
    if (widgets.length === 1 && widgets[0] === "clock") {
        return (
            <div className="flex min-h-[100dvh] flex-col items-center justify-center landscape:h-[100dvh]" style={{ padding: u(5) }}>
                <p
                    className="font-light leading-[0.85] tracking-tight tabular-nums text-slate-100"
                    // min(…, 26vw) : tient aussi en portrait (tablette tournée, téléphone)
                    style={{ fontSize: `min(${u(42)}, 26vw)` }}
                >
                    {hhmm(now)}
                </p>
                <p className="text-slate-400 first-letter:uppercase" style={{ fontSize: u(6), marginTop: u(3) }}>
                    {longDay(now)}
                </p>
            </div>
        );
    }

    return (
        // Paysage (tablette sous la TV) : hauteur FIXE de l'écran, personne ne
        // fait défiler un écran posé. Ce qui ne tient pas est retiré des listes
        // du bas (voir rest-panels.tsx), au lieu d'être coupé par le bord
        // (rendu 1280 × 800 du 28/11/2026 : 870 px de contenu pour 800).
        // Portrait : la page défile, comme avant.
        <div className="flex min-h-[100dvh] flex-col justify-between landscape:h-[100dvh]" style={{ padding: u(hasTonight ? 4 : 5), gap: u(hasTonight ? 2.5 : 4) }}>
            <header className="flex items-start justify-between" style={{ gap: u(3) }}>
                {/* Sans le widget Horloge : rien à gauche, le nom de la pièce reste */}
                {shows("clock") ? (
                <div>
                    {/* Horloge plus petite quand « Ce soir » prend la place */}
                    <p
                        className="font-light leading-[0.85] tracking-tight tabular-nums text-slate-100"
                        style={{ fontSize: u(hasTonight ? 15 : 30) }}
                    >
                        {hhmm(now)}
                    </p>
                    {/* « Samedi 10 octobre » : majuscule au premier mot seulement */}
                    <p className="text-slate-400 first-letter:uppercase" style={{ fontSize: u(hasTonight ? 3.4 : 5), marginTop: u(hasTonight ? 1.4 : 2.5) }}>
                        {longDay(now)}
                    </p>
                </div>
                ) : (
                    <span />
                )}
                {room && (
                    <p className="uppercase text-slate-500" style={{ fontSize: u(3), letterSpacing: "0.2em", paddingTop: u(2) }}>
                        {room}
                    </p>
                )}
            </header>

            {hasTonight ? (
                <TonightShelf tonight={tonight} inRoom={inRoom} onPlay={onPlay} />
            ) : shows("tonight") ? (
                <p className="text-slate-500" style={{ fontSize: u(3) }}>
                    Rien en lecture{inRoom}. Lance un film sur la TV : l&apos;heure de fin s&apos;affichera ici en grand.
                </p>
            ) : null}

            {data && hasPanels && (
                // min-h-0 : la rangée des panneaux peut rétrécir, l'horloge et « Ce soir » non
                <div className="flex portrait:flex-col landscape:min-h-0" style={{ gap: u(3) }}>
                    {panels.map((key) =>
                        key === "upcoming" ? (
                            <UpcomingPanel key={key} upcoming={data.upcoming} now={now} onOpen={(item) => setSheet({ kind: "upcoming", item })} />
                        ) : key === "downloads" ? (
                            <DownloadsPanel key={key} downloads={data.downloads} onOpen={(k, title) => setSheet({ kind: "download", key: k, title })} />
                        ) : key === "amp" && amp ? (
                            <AmpPanel key={key} amp={amp} />
                        ) : key === "weather" ? (
                            <WeatherPanel key={key} weather={data.weather} error={data.home_error} />
                        ) : key === "home" ? (
                            <HomePanel key={key} items={data.home} error={data.home_error} />
                        ) : null,
                    )}
                </div>
            )}

            {/* Fiches au toucher : portail vers <body> (la page est décalée par l'anti-marquage) */}
            {createPortal(
                <AnimatePresence>
                    {sheet?.kind === "upcoming" && <UpcomingSheet key="up" item={sheet.item} now={now} onClose={() => setSheet(null)} />}
                    {sheet?.kind === "download" && (
                        <DownloadSheet key={`dl-${sheet.key}`} downloadKey={sheet.key} title={sheet.title} load={loadDownload} onClose={() => setSheet(null)} />
                    )}
                </AnimatePresence>,
                document.body,
            )}
        </div>
    );
}
