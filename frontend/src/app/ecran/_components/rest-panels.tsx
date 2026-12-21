"use client";

// Rôle : panneaux du bas de l'écran au repos : sorties à venir,
// téléchargements en cours et ampli de la pièce.

import { createContext, useContext } from "react";
import {
    AlertTriangle,
    CalendarClock,
    Cloud,
    CloudFog,
    CloudHail,
    CloudLightning,
    CloudRain,
    CloudSnow,
    CloudSun,
    Download,
    GraduationCap,
    House,
    Moon,
    Speaker,
    Sun,
    VolumeX,
    Wind,
    Zap,
} from "lucide-react";
import {
    prettyName,
    prettyTimeLeft,
    releaseTypeLabel,
    releaseWhen,
    type Ambient,
    type AmbientHomeItem,
    type AmbientUpcoming,
    type AmbientWeather,
} from "@/lib/ambient";
import { TEMPO_COLORS, TEMPO_HINTS, nextHours, type AmbientDecor, type Tempo } from "@/lib/screen-decor";
import { cn } from "@/lib/utils";
import { u } from "../_lib/units";

/**
 * Liste qui ne montre que les lignes ENTIÈRES qui tiennent dans le panneau.
 * Astuce CSS, sans calcul en JavaScript : une colonne flex qui passe à la
 * colonne suivante (flex-wrap) quand la hauteur manque. Chaque ligne fait
 * toute la largeur (w-full sur les <li>), donc la colonne suivante tombe à
 * droite, hors du panneau, et overflow-hidden la cache. Les premières
 * lignes (les plus proches dans le temps) restent visibles.
 */
const LISTE_AJUSTEE = "flex min-h-0 flex-1 flex-col flex-wrap overflow-hidden [&>li]:w-full";

/** Vrai dans un décor (ADR-026) : panneaux en verre et pictogrammes colorés. Faux : l'affichage d'avant. */
export const DecorPanels = createContext(false);

function Panel({
    icon: Icon,
    title,
    tint,
    className,
    children,
}: {
    icon: typeof Speaker;
    title: string;
    /** Couleur du pictogramme, seulement dans un décor */
    tint?: string;
    className?: string;
    children: React.ReactNode;
}) {
    const decor = useContext(DecorPanels);
    return (
        <section
            className={cn(
                "flex min-w-0 flex-col border landscape:min-h-0",
                decor ? "border-white/10 bg-[linear-gradient(150deg,rgba(255,255,255,0.09),rgba(255,255,255,0.03))]" : "border-white/[0.07] bg-white/[0.03]",
                className,
            )}
            style={decor ? { padding: `${u(1.8)} ${u(2.4)}`, borderRadius: u(2.8) } : { padding: u(2.8), borderRadius: u(2) }}
        >
            <p
                className="flex shrink-0 items-center whitespace-nowrap uppercase text-slate-500"
                style={decor ? { fontSize: u(2), gap: u(1.1), letterSpacing: "0.1em", marginBottom: u(1), fontWeight: 600 } : { fontSize: u(2.6), gap: u(1.2), letterSpacing: "0.18em", marginBottom: u(2) }}
            >
                {/* Une ligne : « YAMAHA RX-A2A » passait sur deux et poussait le volume hors du cadre */}
                <Icon className="shrink-0" style={{ width: u(2.8), height: u(2.8), color: decor ? tint : undefined }} /> <span className="truncate">{title}</span>
            </p>
            {children}
        </section>
    );
}

export function UpcomingPanel({
    upcoming,
    now,
    onOpen,
}: {
    upcoming: Ambient["upcoming"];
    now: Date;
    onOpen: (item: AmbientUpcoming) => void;
}) {
    const decor = useContext(DecorPanels);
    return (
        <Panel icon={CalendarClock} title="À venir" tint="#4A9EFF" className={decor ? "flex-[2.2]" : "flex-[1.7]"}>
            <ul className={LISTE_AJUSTEE} style={{ gap: u(0.6), fontSize: u(decor ? 2.6 : 3.4) }}>
                {upcoming.map((item, i) => (
                    <li key={`${item.title}-${item.label}-${i}`}>
                        {/* Toute la ligne se touche : fiche de la sortie */}
                        <button
                            type="button"
                            onClick={() => onOpen(item)}
                            className="flex w-full items-baseline justify-between rounded-lg text-left transition-colors active:bg-white/[0.08]"
                            style={{ gap: u(2), padding: `${u(0.6)} ${u(0.8)}`, margin: `0 calc(${u(0.8)} * -1)` }}
                        >
                            <span className="min-w-0 truncate">
                                <span className="text-slate-100">{item.title}</span>
                                <span className="text-slate-500">
                                    {" "}
                                    {item.kind === "episode" ? item.label : releaseTypeLabel(item.release_type) || item.label}
                                </span>
                            </span>
                            <span className="shrink-0 text-[#8CC4FF]">{releaseWhen(item.air_date, now, item.kind)}</span>
                        </button>
                    </li>
                ))}
            </ul>
        </Panel>
    );
}

export function DownloadsPanel({ downloads, onOpen }: { downloads: Ambient["downloads"]; onOpen: (key: string, title: string) => void }) {
    const decor = useContext(DecorPanels);
    return (
        <Panel icon={Download} title="Téléchargements" tint="#3ED598" className="flex-[1.3]">
            <ul className={LISTE_AJUSTEE} style={{ gap: u(decor ? 0.4 : 1), fontSize: u(decor ? 2.6 : 3.2) }}>
                {downloads.map((d, i) => (
                    <li key={`${d.key ?? d.title}-${i}`}>
                        <button
                            type="button"
                            // Serveur ancien (sans clé) : pas de fiche
                            disabled={!d.key}
                            onClick={() => d.key && onOpen(d.key, d.title)}
                            className="flex w-full flex-col rounded-lg text-left transition-colors active:bg-white/[0.08] disabled:active:bg-transparent"
                            style={{ gap: u(0.9), padding: `${u(0.6)} ${u(0.8)}`, margin: `0 calc(${u(0.8)} * -1)` }}
                        >
                            <div className="flex w-full items-baseline justify-between" style={{ gap: u(2) }}>
                                <span className="truncate text-slate-100">{d.title}</span>
                                <span className="shrink-0 tabular-nums text-slate-400">
                                    {d.paused ? "en pause" : d.time_left ? prettyTimeLeft(d.time_left) : `${d.progress} %`}
                                </span>
                            </div>
                            <div className="w-full overflow-hidden rounded-full bg-white/10" style={{ height: u(0.9) }}>
                                <div className={cn("h-full rounded-full", d.paused ? "bg-slate-500" : "bg-[#4A9EFF]")} style={{ width: `${d.progress}%` }} />
                            </div>
                        </button>
                    </li>
                ))}
            </ul>
        </Panel>
    );
}

export function AmpPanel({ amp }: { amp: NonNullable<Ambient["amp"]> }) {
    const on = amp.power === "on";
    const decor = useContext(DecorPanels);
    return (
        <Panel icon={Speaker} title={amp.name || "Ampli"} tint="#A78BFA" className="flex-[0.9]">
            {on ? (
                // overflow-hidden : panneau rétréci (« Ce soir » affiché), le programme sonore cède en premier
                <div className="flex min-h-0 flex-col overflow-hidden" style={{ gap: u(1) }}>
                    <p className="flex items-center leading-none tabular-nums text-slate-100" style={{ fontSize: u(decor ? 5.6 : 9), gap: u(1.2) }}>
                        {amp.mute ? <VolumeX className="text-amber-300" style={{ width: u(6), height: u(6) }} /> : null}
                        {amp.volume_pct ?? "—"}
                        <span className="text-slate-500" style={{ fontSize: u(4) }}>
                            %
                        </span>
                    </p>
                    {decor && amp.volume_pct !== null && (
                        <div className="shrink-0 overflow-hidden rounded-full bg-white/10" style={{ height: u(0.9) }}>
                            <div className="h-full rounded-full bg-[#A78BFA]" style={{ width: `${Math.max(0, Math.min(100, amp.volume_pct))}%` }} />
                        </div>
                    )}
                    <p className="truncate text-slate-300" style={{ fontSize: u(decor ? 2.4 : 3.2) }}>
                        {prettyName(amp.input) || "—"}
                    </p>
                    {!decor && (
                        <p className="truncate text-slate-500" style={{ fontSize: u(2.8) }}>
                            {prettyName(amp.sound_program)}
                        </p>
                    )}
                </div>
            ) : (
                <p className="text-slate-500" style={{ fontSize: u(3.2) }}>
                    En veille
                </p>
            )}
        </Panel>
    );
}

/* ── Widgets Home Assistant (ADR-023) ─────────────────────────── */

/** Pictogramme d'une condition météo (nom envoyé par le serveur, voir homeassistant.py). */
const WEATHER_ICONS: Record<string, typeof Sun> = {
    sun: Sun,
    moon: Moon,
    partly: CloudSun,
    cloud: Cloud,
    rain: CloudRain,
    snow: CloudSnow,
    storm: CloudLightning,
    fog: CloudFog,
    wind: Wind,
    hail: CloudHail,
    alert: AlertTriangle,
};

/** 8.4 → « 8 » : à 3 m, un degré près suffit. */
const degrees = (value: number | null) => (value === null ? "—" : `${Math.round(value)}°`);

/** « sam. » pour une date ISO (2026-11-28), lue en heure locale. */
function weekday(date: string): string {
    const [y, m, d] = date.split("-").map(Number);
    return new Date(y, m - 1, d).toLocaleDateString("fr-FR", { weekday: "short" });
}

export function WeatherPanel({
    weather,
    error,
    wide = false,
    now,
}: {
    weather: AmbientWeather | null | undefined;
    error?: string | null;
    wide?: boolean;
    now?: Date;
}) {
    if (!weather) {
        return (
            <Panel icon={Cloud} title="Météo" className="flex-[1.2]">
                <p className="text-slate-500" style={{ fontSize: u(3) }}>
                    {error || "Météo indisponible (entité météo à choisir dans les réglages de l'écran)"}
                </p>
            </Panel>
        );
    }
    const Icon = WEATHER_ICONS[weather.icon] ?? Cloud;
    // Le premier jour des prévisions est aujourd'hui : il est déjà en grand
    const days = weather.days.slice(1, 4);
    const today = weather.days[0];
    const hours = nextHours(weather.hours ?? [], now ?? new Date());
    // Panneau large du matin : les prochaines heures plutôt que les prochains jours
    if (wide && hours.length > 0) {
        return (
            <Panel icon={Cloud} title={`Météo · ${weather.condition.toLowerCase()}`} tint="#FFC266" className="flex-[1.6]">
                <ul className="flex min-h-0 flex-1 items-center justify-between" style={{ padding: `0 ${u(1)}` }}>
                    {[{ label: "Maintenant", icon: weather.icon, temperature: weather.temperature }, ...hours].map((hour, i) => {
                        const HourIcon = WEATHER_ICONS[hour.icon] ?? Cloud;
                        return (
                            <li key={`${hour.label}-${i}`} className="flex flex-col items-center text-slate-400" style={{ gap: u(1), fontSize: u(2.4) }}>
                                <span>{hour.label}</span>
                                <HourIcon strokeWidth={1.6} style={{ width: u(6), height: u(6), color: hour.icon === "sun" || hour.icon === "partly" ? "#FFC266" : "#C4D0E2" }} />
                                <span className="font-semibold tabular-nums text-slate-100" style={{ fontSize: u(4) }}>
                                    {degrees(hour.temperature)}
                                </span>
                            </li>
                        );
                    })}
                </ul>
            </Panel>
        );
    }
    return (
        // Titre fixe : le nom de l'entité HA (« Maison »…) se confondrait avec le widget Maison
        <Panel icon={Cloud} title="Météo" className="flex-[1.2]">
            <div className="flex min-h-0 flex-col overflow-hidden" style={{ gap: u(1.6) }}>
                <div className="flex items-center" style={{ gap: u(2) }}>
                    <Icon className="shrink-0 text-[#8CC4FF]" style={{ width: u(9), height: u(9) }} />
                    <div className="min-w-0">
                        <p className="leading-none tabular-nums text-slate-100" style={{ fontSize: u(9) }}>
                            {degrees(weather.temperature)}
                        </p>
                        <p className="truncate text-slate-300" style={{ fontSize: u(3), marginTop: u(0.6) }}>
                            {weather.condition}
                            {today ? ` · ${degrees(today.low)} / ${degrees(today.high)}` : ""}
                        </p>
                    </div>
                </div>
                {days.length > 0 && (
                    <ul className="flex" style={{ gap: u(2.4), fontSize: u(2.8) }}>
                        {days.map((day) => {
                            const DayIcon = WEATHER_ICONS[day.icon] ?? Cloud;
                            return (
                                <li key={day.date} className="flex min-w-0 flex-col items-center text-slate-400" style={{ gap: u(0.4) }}>
                                    <span className="first-letter:uppercase">{weekday(day.date)}</span>
                                    <DayIcon style={{ width: u(4), height: u(4) }} aria-label={day.label} />
                                    <span className="tabular-nums text-slate-200">{degrees(day.high)}</span>
                                </li>
                            );
                        })}
                    </ul>
                )}
            </div>
        </Panel>
    );
}

/** Couleur de la valeur selon son « ton » (calculé par le serveur). */
const TONES: Record<AmbientHomeItem["tone"], string> = {
    on: "text-[#8CC4FF]",
    off: "text-slate-500",
    alert: "text-amber-300",
    value: "text-slate-100",
};

export function HomePanel({
    items: sensors,
    error,
    lights,
}: {
    items: AmbientHomeItem[] | null | undefined;
    error?: string | null;
    /** Pièces éclairées (« Cuisine, Véranda »), dans un décor : première ligne */
    lights?: string | null;
}) {
    const decor = useContext(DecorPanels);
    const items: AmbientHomeItem[] = [
        ...(lights ? [{ name: "Lumières", value: lights, unit: "", tone: lights === "tout est éteint" || lights === "indisponible" ? ("off" as const) : ("alert" as const) }] : []),
        ...(sensors ?? []),
    ];
    return (
        <Panel icon={House} title="Maison" tint="#FFC266" className="flex-[1.4]">
            {items.length > 0 ? (
                <ul className={LISTE_AJUSTEE} style={{ gap: u(0.6), fontSize: u(decor ? 2.6 : 3.2) }}>
                    {items.map((item, i) => (
                        <li key={`${item.name}-${i}`} className="flex items-baseline justify-between" style={{ gap: u(2), padding: `${u(0.5)} 0` }}>
                            <span className="min-w-0 shrink-0 max-w-[60%] truncate text-slate-300">{item.name}</span>
                            <span className={cn("min-w-0 max-w-[75%] truncate tabular-nums", TONES[item.tone] ?? TONES.value)}>
                                {item.value}
                                {item.unit && (
                                    <span className="text-slate-500" style={{ fontSize: u(2.4) }}>
                                        {" "}
                                        {item.unit}
                                    </span>
                                )}
                            </span>
                        </li>
                    ))}
                </ul>
            ) : (
                <p className="text-slate-500" style={{ fontSize: u(3) }}>
                    {error || "Aucun capteur choisi (réglages de l'écran)"}
                </p>
            )}
        </Panel>
    );
}

/* ── Électricité et école (décor, ADR-026) ───────────────────── */

/** Couleur Tempo du jour en grand, celle du lendemain dessous quand elle est connue. */
export function TempoPanel({ today, tomorrow }: { today: Tempo | null; tomorrow: Tempo | null }) {
    return (
        <Panel icon={Zap} title="Électricité" tint={today ? TEMPO_COLORS[today] : undefined} className="flex-1">
            {today ? (
                <div className="flex min-h-0 flex-col overflow-hidden" style={{ gap: u(0.8) }}>
                    <p className="font-semibold leading-none first-letter:uppercase" style={{ fontSize: u(5.6), color: TEMPO_COLORS[today] }}>
                        {today}
                    </p>
                    <p className="text-slate-400" style={{ fontSize: u(2.3), lineHeight: 1.4 }}>
                        {TEMPO_HINTS[today]}
                    </p>
                    {tomorrow && (
                        <p className="text-slate-300" style={{ fontSize: u(2.5) }}>
                            Demain :{" "}
                            <span className="font-semibold" style={{ color: TEMPO_COLORS[tomorrow] }}>
                                {tomorrow}
                            </span>
                        </p>
                    )}
                </div>
            ) : (
                <p className="text-slate-500" style={{ fontSize: u(2.8) }}>
                    Couleur du jour pas encore connue
                </p>
            )}
        </Panel>
    );
}

export function SchoolPanel({ holidays, rows }: { holidays: AmbientDecor["holidays"]; rows: AmbientDecor["school"] }) {
    const decor = useContext(DecorPanels);
    const known = rows.filter((row) => row.value);
    return (
        <Panel icon={GraduationCap} title="École" tint="#4A9EFF" className="flex-1">
            {holidays ? (
                <p className="font-semibold text-slate-100" style={{ fontSize: u(4.2) }}>
                    Vacances
                </p>
            ) : known.length > 0 ? (
                <ul className={LISTE_AJUSTEE} style={{ gap: u(0.6), fontSize: u(decor ? 2.6 : 3.2) }}>
                    {known.map((row) => (
                        <li key={row.name} className="flex items-baseline justify-between" style={{ gap: u(2), padding: `${u(0.5)} 0` }}>
                            <span className="truncate text-slate-300">{row.name}</span>
                            <span className="shrink-0 font-semibold tabular-nums text-slate-100">{row.value}</span>
                        </li>
                    ))}
                </ul>
            ) : (
                <p className="text-slate-500" style={{ fontSize: u(2.8) }}>
                    Pas de cours connu
                </p>
            )}
        </Panel>
    );
}
