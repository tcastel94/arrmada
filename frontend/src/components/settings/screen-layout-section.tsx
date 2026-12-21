"use client";

/**
 * Écran d'appoint → « Affichage » : quels widgets, à quelle heure (ADR-023).
 * ----------------------------------------------------------------
 * Hors créneau, l'écran montre la liste « Le reste du temps ». Un créneau
 * (07:00 → 09:00) la remplace pendant sa durée ; un créneau 23:00 → 07:00
 * passe minuit. Si deux créneaux se chevauchent, le premier de la liste
 * l'emporte. C'est la tablette qui regarde l'heure : le changement est
 * immédiat, sans attendre le serveur.
 *
 * Météo et Maison viennent de Home Assistant, en lecture seule : le service
 * « Home Assistant » doit être ajouté dans Réglages → Services. La liste des
 * entités n'est chargée qu'ici (administrateur) ; la tablette, elle, ne
 * reçoit que les valeurs des entités choisies, jamais leurs identifiants.
 *
 * Pendant un film, la séance (heure de fin, télécommande) passe toujours
 * devant : ces réglages ne concernent que l'écran au repos.
 */
import { useMemo, useState } from "react";
import { ArrowLeft, ArrowRight, Loader2, Plus, RotateCcw, Save, Trash2, X } from "lucide-react";
import { toast } from "sonner";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { useHaEntities, useUpdateScreenLayout, type PairedDevice } from "@/hooks/use-devices";
import { DEFAULT_WIDGETS, WIDGETS, type ScreenLayout, type ScreenSlot, type WidgetKey } from "@/lib/ambient";
import { EMPTY_DECOR } from "@/lib/screen-decor";
import { cn } from "@/lib/utils";
import { ScreenDecorSection, cleanDecor } from "./screen-decor-section";

const MAX_SLOTS = 12;
const MAX_HOME = 8;

const EMPTY: ScreenLayout = { default: DEFAULT_WIDGETS, slots: [], weather_entity: null, home_entities: [], home_names: {}, decor: EMPTY_DECOR };
const label = (key: WidgetKey) => WIDGETS.find((w) => w.key === key)?.label ?? key;

export function ScreenLayoutSection({ device }: { device: PairedDevice }) {
    const update = useUpdateScreenLayout();
    const [layout, setLayout] = useState<ScreenLayout>(device.screen_layout ?? EMPTY);
    const decor = layout.decor ?? EMPTY_DECOR;
    const drawn = decor.kind !== "classic";
    const usesHa = drawn || [layout.default, ...layout.slots.map((s) => s.widgets)].some((w) => w.includes("weather") || w.includes("home"));
    const entities = useHaEntities(usesHa);

    const slotErrors = layout.slots.map((s) => (s.start === s.end ? "Début et fin identiques" : null));

    const save = async (next: ScreenLayout | null) => {
        try {
            const saved = await update.mutateAsync({ id: device.id, layout: next });
            setLayout(saved.screen_layout ?? EMPTY);
            toast.success(next ? "Affichage enregistré" : "Affichage par défaut rétabli", {
                description: "La tablette l'applique à son prochain relevé (10 s au plus).",
            });
        } catch (e) {
            toast.error("Réglage refusé", { description: e instanceof Error ? e.message : undefined });
        }
    };

    const setSlot = (index: number, patch: Partial<ScreenSlot>) =>
        setLayout((l) => ({ ...l, slots: l.slots.map((s, i) => (i === index ? { ...s, ...patch } : s)) }));

    return (
        <div className="space-y-4 rounded-2xl border border-white/5 bg-white/[0.02] p-4">
            <div>
                <p className="text-sm font-semibold">Affichage au repos</p>
                <p className="text-[11px] leading-relaxed text-muted-foreground">
                    Les widgets de l&apos;écran, dans l&apos;ordre, selon l&apos;heure. Pendant un film, l&apos;écran de séance passe
                    toujours devant.
                </p>
            </div>

            <ScreenDecorSection decor={decor} onChange={(next) => setLayout((l) => ({ ...l, decor: next }))} entities={entities.data?.entities ?? []} />

            <div className="space-y-1.5">
                <p className="text-xs font-medium">Le reste du temps</p>
                <WidgetPicker value={layout.default} onChange={(widgets) => setLayout((l) => ({ ...l, default: widgets }))} />
            </div>

            {layout.slots.map((slot, index) => (
                <div key={index} className="space-y-2 rounded-xl border border-white/5 bg-black/20 p-3">
                    <div className="flex flex-wrap items-center gap-2">
                        <span className="text-xs font-medium">De</span>
                        <Input
                            type="time"
                            value={slot.start}
                            onChange={(e) => setSlot(index, { start: e.target.value })}
                            className="h-8 w-28 font-mono text-sm"
                            aria-label="Début du créneau"
                        />
                        <span className="text-xs font-medium">à</span>
                        <Input
                            type="time"
                            value={slot.end}
                            onChange={(e) => setSlot(index, { end: e.target.value })}
                            className="h-8 w-28 font-mono text-sm"
                            aria-label="Fin du créneau"
                        />
                        {slot.end < slot.start && <span className="text-[11px] text-muted-foreground">(passe minuit)</span>}
                        <Button
                            type="button"
                            variant="ghost"
                            size="sm"
                            className="ml-auto"
                            onClick={() => setLayout((l) => ({ ...l, slots: l.slots.filter((_, i) => i !== index) }))}
                            aria-label="Supprimer ce créneau"
                        >
                            <Trash2 />
                        </Button>
                    </div>
                    {slotErrors[index] && <p className="text-[11px] text-destructive">{slotErrors[index]}</p>}
                    <WidgetPicker value={slot.widgets} onChange={(widgets) => setSlot(index, { widgets })} />
                </div>
            ))}
            {layout.slots.length < MAX_SLOTS && (
                <Button
                    type="button"
                    variant="ghost"
                    size="sm"
                    onClick={() =>
                        setLayout((l) => ({ ...l, slots: [...l.slots, { start: "07:00", end: "09:00", widgets: ["clock", "weather", "home"] }] }))
                    }
                >
                    <Plus />
                    Ajouter un créneau
                </Button>
            )}

            {usesHa && (
                <HaChoices
                    layout={layout}
                    setLayout={setLayout}
                    loading={entities.isLoading}
                    configured={entities.data?.configured ?? true}
                    error={entities.data?.error ?? (entities.error instanceof Error ? entities.error.message : null)}
                    entities={entities.data?.entities ?? []}
                />
            )}

            <div className="flex flex-wrap justify-end gap-2 pt-1">
                <Button type="button" variant="ghost" size="sm" disabled={update.isPending} onClick={() => save(null)}>
                    <RotateCcw />
                    Par défaut
                </Button>
                <Button
                    type="button"
                    variant="glow"
                    size="sm"
                    disabled={update.isPending || slotErrors.some(Boolean)}
                    onClick={() => save({ ...layout, decor: cleanDecor(decor) })}
                >
                    {update.isPending ? <Loader2 className="animate-spin" /> : <Save />}
                    Enregistrer
                </Button>
            </div>
        </div>
    );
}

/** Widgets choisis (dans l'ordre, déplaçables) puis ceux qu'on peut ajouter. */
function WidgetPicker({ value, onChange }: { value: WidgetKey[]; onChange: (widgets: WidgetKey[]) => void }) {
    const move = (index: number, delta: number) => {
        const next = [...value];
        const [item] = next.splice(index, 1);
        next.splice(index + delta, 0, item);
        onChange(next);
    };
    const available = WIDGETS.filter((w) => !value.includes(w.key));
    return (
        <div className="flex flex-wrap items-center gap-1.5">
            {value.length === 0 && <span className="text-[11px] text-muted-foreground">Écran vide (noir)</span>}
            {value.map((key, index) => (
                <span key={key} className="inline-flex items-center gap-0.5 rounded-full bg-primary/15 py-0.5 pl-1 pr-1 text-xs text-primary">
                    <button
                        type="button"
                        disabled={index === 0}
                        onClick={() => move(index, -1)}
                        className="rounded-full p-0.5 disabled:opacity-30"
                        aria-label={`Avancer ${label(key)}`}
                    >
                        <ArrowLeft className="h-3 w-3" />
                    </button>
                    <span className="px-0.5">{label(key)}</span>
                    <button
                        type="button"
                        disabled={index === value.length - 1}
                        onClick={() => move(index, 1)}
                        className="rounded-full p-0.5 disabled:opacity-30"
                        aria-label={`Reculer ${label(key)}`}
                    >
                        <ArrowRight className="h-3 w-3" />
                    </button>
                    <button
                        type="button"
                        onClick={() => onChange(value.filter((k) => k !== key))}
                        className="rounded-full p-0.5"
                        aria-label={`Retirer ${label(key)}`}
                    >
                        <X className="h-3 w-3" />
                    </button>
                </span>
            ))}
            {available.map((w) => (
                <button
                    key={w.key}
                    type="button"
                    title={w.hint}
                    onClick={() => onChange([...value, w.key])}
                    className="inline-flex items-center gap-1 rounded-full border border-dashed border-white/15 px-2 py-0.5 text-xs text-muted-foreground hover:text-foreground"
                >
                    <Plus className="h-3 w-3" />
                    {w.label}
                </button>
            ))}
        </div>
    );
}

/** Entité météo et capteurs du widget Maison, pris dans Home Assistant. */
function HaChoices({
    layout,
    setLayout,
    loading,
    configured,
    error,
    entities,
}: {
    layout: ScreenLayout;
    setLayout: React.Dispatch<React.SetStateAction<ScreenLayout>>;
    loading: boolean;
    configured: boolean;
    error: string | null;
    entities: { entity_id: string; name: string; domain: string; state: string; unit: string }[];
}) {
    const [search, setSearch] = useState("");
    const byId = useMemo(() => new Map(entities.map((e) => [e.entity_id, e])), [entities]);
    const weathers = entities.filter((e) => e.domain === "weather");
    const matches = useMemo(() => {
        const q = search.trim().toLowerCase();
        if (q.length < 2) return [];
        return entities
            .filter((e) => e.domain !== "weather" && !layout.home_entities.includes(e.entity_id))
            .filter((e) => e.name.toLowerCase().includes(q) || e.entity_id.includes(q))
            .slice(0, 12);
    }, [entities, search, layout.home_entities]);

    if (loading) {
        return (
            <p className="flex items-center gap-2 text-[11px] text-muted-foreground">
                <Loader2 className="h-3 w-3 animate-spin" /> Lecture des entités de Home Assistant…
            </p>
        );
    }
    if (!configured) {
        return (
            <p className="rounded-xl bg-amber-500/10 p-3 text-[11px] text-amber-300">
                Météo et Maison viennent de Home Assistant : ajoute-le dans Réglages → Services (jeton d&apos;accès longue durée).
            </p>
        );
    }
    return (
        <div className="space-y-3 rounded-xl border border-white/5 bg-black/20 p-3">
            <p className="text-xs font-medium">Home Assistant (lecture seule)</p>
            {error && <p className="text-[11px] text-destructive">{error}</p>}
            <label className="block space-y-1">
                <span className="text-[11px] text-muted-foreground">Météo</span>
                <select
                    value={layout.weather_entity ?? ""}
                    onChange={(e) => setLayout((l) => ({ ...l, weather_entity: e.target.value || null }))}
                    className="h-8 w-full rounded-md border border-white/10 bg-background px-2 text-sm"
                >
                    <option value="">— Aucune —</option>
                    {weathers.map((e) => (
                        <option key={e.entity_id} value={e.entity_id}>
                            {e.name}
                        </option>
                    ))}
                </select>
            </label>
            <div className="space-y-1.5">
                <span className="text-[11px] text-muted-foreground">
                    Maison : {layout.home_entities.length}/{MAX_HOME} capteurs
                </span>
                {layout.home_entities.map((id) => {
                    const e = byId.get(id);
                    return (
                        <div key={id} className="flex items-center justify-between gap-2 rounded-lg bg-white/[0.03] px-2 py-1 text-xs">
                            <span className="min-w-0 truncate">
                                {e?.name ?? id}
                                <span className="ml-1.5 font-mono text-[10px] text-muted-foreground">{id}</span>
                            </span>
                            <Input
                                value={layout.home_names?.[id] ?? ""}
                                maxLength={30}
                                onChange={(event) => setLayout((l) => ({ ...l, home_names: { ...l.home_names, [id]: event.target.value } }))}
                                placeholder="Nom court"
                                aria-label={`Nom à l'écran de ${e?.name ?? id}`}
                                className="ml-auto h-7 w-28 text-xs"
                            />
                            <span className="shrink-0 text-muted-foreground">
                                {e ? `${e.state}${e.unit ? ` ${e.unit}` : ""}` : "introuvable"}
                            </span>
                            <button
                                type="button"
                                onClick={() => setLayout((l) => ({ ...l, home_entities: l.home_entities.filter((x) => x !== id) }))}
                                aria-label={`Retirer ${e?.name ?? id}`}
                                className="shrink-0 rounded-full p-0.5 text-muted-foreground hover:text-foreground"
                            >
                                <X className="h-3 w-3" />
                            </button>
                        </div>
                    );
                })}
                {layout.home_entities.length < MAX_HOME && (
                    <>
                        <Input
                            value={search}
                            onChange={(e) => setSearch(e.target.value)}
                            placeholder="Chercher un capteur (température, porte…)"
                            className="h-8 text-sm"
                        />
                        {matches.map((e) => (
                            <button
                                key={e.entity_id}
                                type="button"
                                onClick={() => {
                                    setLayout((l) => ({ ...l, home_entities: [...l.home_entities, e.entity_id] }));
                                    setSearch("");
                                }}
                                className={cn("flex w-full items-center justify-between gap-2 rounded-lg px-2 py-1 text-left text-xs hover:bg-white/[0.05]")}
                            >
                                <span className="min-w-0 truncate">
                                    {e.name}
                                    <span className="ml-1.5 font-mono text-[10px] text-muted-foreground">{e.entity_id}</span>
                                </span>
                                <span className="shrink-0 text-muted-foreground">
                                    {e.state}
                                    {e.unit ? ` ${e.unit}` : ""}
                                </span>
                            </button>
                        ))}
                    </>
                )}
            </div>
        </div>
    );
}
