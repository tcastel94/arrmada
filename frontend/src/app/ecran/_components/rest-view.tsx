"use client";

// Rôle : affichage au repos (aucun film) : grande horloge, « Ce soir »,
// panneaux À venir / Téléchargements / Ampli et leurs fiches au toucher.

import { useState } from "react";
import { createPortal } from "react-dom";
import { AnimatePresence } from "framer-motion";
import { activeWidgets, hhmm, longDay, type Ambient, type AmbientDownloadDetail, type AmbientHomeItem, type AmbientPlay, type AmbientUpcoming, type RemoteAction, type WidgetKey } from "@/lib/ambient";
import { litRooms, tempoToday, tempoTomorrow } from "@/lib/screen-decor";
import { u } from "../_lib/units";
import { TonightShelf, hasTonightTiles } from "./tonight";
import { AmpPanel, DownloadsPanel, HomePanel, SchoolPanel, TempoPanel, UpcomingPanel, WeatherPanel } from "./rest-panels";
import { RestHouse } from "./rest-house";
import { RestCinema } from "./rest-cinema";
import type { SceneHandler } from "./scenes";
import { DownloadSheet, UpcomingSheet } from "./detail-sheets";

/** Affiches de « Ce soir » sous la maison : quatre à l'écran, lisibles depuis le canapé. */
const HOUSE_POSTER_WIDTH = 36;
/** Pastilles de mesures au plus : la place du ciel, à droite de la maison. */
const MAX_NOTES = 3;

/* ── Au repos ────────────────────────────────────────────────── */

/** Lancer un titre de « Ce soir » : renvoie la TV qui l'a reçu. */
export type PlayHandler = (play: AmbientPlay) => Promise<{ device: string; online: boolean }>;

/** Fiche ouverte au toucher depuis les panneaux du repos. */
type RestSheet = { kind: "upcoming"; item: AmbientUpcoming } | { kind: "download"; key: string; title: string } | null;

/** Ce que disait le panneau « Maison », en court. Une panne se dit, elle ne se tait pas. */
function houseNotes(data: Ambient, lights: string | null): AmbientHomeItem[] {
    const items = [...(lights && lights !== "tout est éteint" ? [{ name: "Lumières", value: lights, unit: "", tone: "alert" as const }] : []), ...(data.home ?? [])];
    if (items.length === 0 && data.home_error) return [{ name: "Maison", value: "indisponible", unit: "", tone: "alert" }];
    return items.slice(0, MAX_NOTES);
}

export function RestView({
    now,
    data,
    dataAt,
    offline,
    onPlay,
    onScene,
    onCommand,
    onBlank,
    loadDownload,
}: {
    now: Date;
    data?: Ambient;
    /** Heure de la dernière réponse du serveur (ms) */
    dataAt: number;
    /** Serveur muet depuis un moment (éteint, réseau) */
    offline: boolean;
    onPlay: PlayHandler;
    onScene: SceneHandler;
    onCommand: (command: RemoteAction) => Promise<void>;
    /** Met l'écran au noir (décor « Salle obscure ») */
    onBlank: () => void;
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
    const hasTonight = !!tonight && hasTonightTiles(tonight);
    const decor = data?.decor && data.decor.kind !== "classic" ? data.decor : null;
    // Panneaux du bas, dans l'ordre choisi ; un panneau sans rien à montrer est omis
    const panels = !data
        ? []
        : widgets.filter(
              (key) =>
                  (key === "upcoming" && data.upcoming.length > 0) ||
                  (key === "downloads" && data.downloads.length > 0) ||
                  (key === "amp" && !!amp) ||
                  key === "weather" ||
                  key === "home" ||
                  ((key === "tempo" || key === "school") && !!decor),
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

    const panel = (key: WidgetKey, wide = false) =>
        !data ? null : key === "upcoming" ? (
            <UpcomingPanel key={key} upcoming={data.upcoming} now={now} onOpen={(item) => setSheet({ kind: "upcoming", item })} />
        ) : key === "downloads" ? (
            <DownloadsPanel key={key} downloads={data.downloads} onOpen={(k, title) => setSheet({ kind: "download", key: k, title })} />
        ) : key === "amp" && amp ? (
            <AmpPanel key={key} amp={amp} />
        ) : key === "weather" ? (
            <WeatherPanel key={key} weather={data.weather} error={data.home_error} wide={wide} now={now} />
        ) : key === "home" ? (
            <HomePanel key={key} items={data.home} error={data.home_error} lights={decor && litRooms(decor.lights)} />
        ) : key === "tempo" && decor ? (
            <TempoPanel key={key} today={tempoToday(decor, now, dataAt)} tomorrow={tempoTomorrow(decor, now, dataAt)} />
        ) : key === "school" && decor ? (
            <SchoolPanel key={key} holidays={decor.holidays} rows={decor.school} />
        ) : null;

    // Fiches au toucher : portail vers <body> (la page est décalée par l'anti-marquage)
    const sheets = createPortal(
        <AnimatePresence>
            {sheet?.kind === "upcoming" && <UpcomingSheet key="up" item={sheet.item} now={now} onClose={() => setSheet(null)} />}
            {sheet?.kind === "download" && (
                <DownloadSheet key={`dl-${sheet.key}`} downloadKey={sheet.key} title={sheet.title} load={loadDownload} onClose={() => setSheet(null)} />
            )}
        </AnimatePresence>,
        document.body,
    );

    // Décors (ADR-026). Serveur éteint : ni films ni capteurs (on ne peut plus
    // rien lancer ni rien affirmer), seulement ce qui reste vrai.
    if (decor && data) {
        const shelf = !offline && tonight && hasTonight;
        if (decor.kind === "cinema") {
            return (
                <>
                    <RestCinema
                        now={now}
                        offline={offline}
                        decor={decor}
                        data={data}
                        tonight={shelf && <TonightShelf tonight={tonight} inRoom={inRoom} onPlay={onPlay} compact heading={false} tileWidth={20} accent="#E0A15C" />}
                        onScene={onScene}
                        onCommand={onCommand}
                        onBlank={onBlank}
                    />
                    {sheets}
                </>
            );
        }
        // « Ce soir » prend toute la place sous la maison : les panneaux attendent un
        // créneau sans affiches, et les mesures de la maison passent en pastilles
        const shown = offline ? panels.filter((key) => key === "tempo" || key === "school") : shelf ? [] : panels;
        const notes: AmbientHomeItem[] = shelf && shows("home") ? houseNotes(data, litRooms(decor.lights)) : [];
        // Sans « Ce soir » : deux rangées à partir de quatre panneaux, les deux premiers en grand
        const split = !shelf && shown.length >= 4;
        const rows = split ? [shown.slice(0, 2), shown.slice(2)] : shown.length > 0 ? [shown] : [];
        return (
            <>
                <RestHouse
                    now={now}
                    dataAt={dataAt}
                    offline={offline}
                    decor={decor}
                    weather={data.weather}
                    showClock={shows("clock")}
                    tonight={shelf && <TonightShelf tonight={tonight} inRoom={inRoom} onPlay={onPlay} compact tileWidth={HOUSE_POSTER_WIDTH} />}
                    notes={notes}
                    rows={rows.map((keys, i) => keys.map((key) => panel(key, split && i === 0)))}
                />
                {sheets}
            </>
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
                    {panels.map((key) => panel(key))}
                </div>
            )}

            {sheets}
        </div>
    );
}
