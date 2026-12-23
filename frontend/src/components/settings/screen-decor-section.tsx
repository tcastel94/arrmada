"use client";

/**
 * Écran d'appoint → « Décor » (ADR-026) : la maison ou la salle obscure.
 * ----------------------------------------------------------------
 * Chaque élément dessiné (fenêtre, spot, bac, alarme…) se relie ici à une
 * entité Home Assistant. Tout est facultatif : ce qui n'est pas relié n'est
 * pas affiché. La tablette ne reçoit que des valeurs, et ne peut lancer que
 * les ambiances de cette liste.
 */
import { useId } from "react";
import { Plus, X } from "lucide-react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import type { HaEntityChoice } from "@/hooks/use-devices";
import { CINEMA_SPOTS, HOUSE_SPOTS, type DecorKind, type DecorSettings } from "@/lib/screen-decor";
import { cn } from "@/lib/utils";

const KINDS: { key: DecorKind; label: string; hint: string }[] = [
    { key: "classic", label: "Sobre", hint: "Horloge et panneaux, sans dessin" },
    { key: "house", label: "Maison", hint: "Fenêtres reliées aux lampes, météo, bacs, Tempo" },
    { key: "cinema", label: "Salle obscure", hint: "Spots reliés aux lampes, ambiances, écran noir" },
];

export function ScreenDecorSection({
    decor,
    onChange,
    entities,
}: {
    decor: DecorSettings;
    onChange: (decor: DecorSettings) => void;
    entities: HaEntityChoice[];
}) {
    const set = (patch: Partial<DecorSettings>) => onChange({ ...decor, ...patch });
    const spots = decor.kind === "cinema" ? CINEMA_SPOTS : HOUSE_SPOTS;
    const setLight = (spot: string, entity: string) => {
        const others = decor.lights.filter((light) => light.spot !== spot);
        const current = decor.lights.find((light) => light.spot === spot);
        const name = current?.name || entities.find((e) => e.entity_id === entity)?.name || "Lampe";
        set({ lights: entity ? [...others, { spot, entity, name: name.slice(0, 30) }] : others });
    };
    return (
        <div className="space-y-3">
            <p className="text-xs font-medium">Décor</p>
            <div className="grid gap-1.5 sm:grid-cols-3">
                {KINDS.map((kind) => (
                    <button
                        key={kind.key}
                        type="button"
                        aria-pressed={decor.kind === kind.key}
                        onClick={() =>
                            // Les fenêtres et les spots n'ont pas les mêmes noms : on ne garde que ceux du décor choisi
                            set({
                                kind: kind.key,
                                lights: decor.lights.filter((light) => (kind.key === "cinema" ? CINEMA_SPOTS : HOUSE_SPOTS).some((s) => s.key === light.spot)),
                            })
                        }
                        className={cn(
                            "rounded-xl border p-2.5 text-left transition-colors",
                            decor.kind === kind.key ? "border-primary/60 bg-primary/10" : "border-white/5 bg-black/20 hover:border-white/15",
                        )}
                    >
                        <span className="block text-xs font-medium">{kind.label}</span>
                        <span className="block text-[11px] text-muted-foreground">{kind.hint}</span>
                    </button>
                ))}
            </div>

            {decor.kind !== "classic" && (
                <div className="space-y-4 rounded-xl border border-white/5 bg-black/20 p-3">
                    <fieldset className="space-y-1.5">
                        <legend className="mb-1.5 text-xs font-medium">{decor.kind === "house" ? "Fenêtres" : "Spots, de gauche à droite"}</legend>
                        {spots.map((spot) => {
                            const light = decor.lights.find((l) => l.spot === spot.key);
                            return (
                                <div key={spot.key} className="flex flex-wrap items-center gap-2">
                                    <span className="w-44 shrink-0 text-[11px] text-muted-foreground">{spot.label}</span>
                                    <EntityInput label={spot.label} value={light?.entity ?? null} domains={["light"]} entities={entities} onChange={(v) => setLight(spot.key, v ?? "")} />
                                    {light && (
                                        <NameInput
                                            label={`Nom de la pièce, ${spot.label}`}
                                            value={light.name}
                                            onChange={(name) => set({ lights: decor.lights.map((l) => (l.spot === spot.key ? { ...l, name } : l)) })}
                                        />
                                    )}
                                </div>
                            );
                        })}
                    </fieldset>

                    {decor.kind === "house" && (
                        <>
                            <fieldset className="space-y-1.5">
                                <legend className="mb-1.5 text-xs font-medium">Le jour en un coup d&apos;œil</legend>
                                <Single label="Alarme" value={decor.alarm} domains={["alarm_control_panel"]} entities={entities} onChange={(alarm) => set({ alarm })} />
                                <Single label="Voiture (devant la maison)" value={decor.car} domains={["device_tracker", "binary_sensor"]} entities={entities} onChange={(car) => set({ car })} />
                                <Single label="Tempo, aujourd'hui" value={decor.tempo_today} domains={["sensor"]} entities={entities} onChange={(tempo_today) => set({ tempo_today })} />
                                <Single label="Tempo, demain" value={decor.tempo_tomorrow} domains={["sensor"]} entities={entities} onChange={(tempo_tomorrow) => set({ tempo_tomorrow })} />
                                <Single label="Vacances scolaires" value={decor.holidays} domains={["binary_sensor"]} entities={entities} onChange={(holidays) => set({ holidays })} />
                            </fieldset>
                            <Rows
                                title="Bacs (capteur : date de la prochaine collecte)"
                                add="Ajouter un bac"
                                max={5}
                                rows={decor.bins}
                                domains={["sensor", "input_datetime"]}
                                entities={entities}
                                blank={{ name: "Bac vert", entity: "", done: null }}
                                onChange={(bins) => set({ bins })}
                                extra={(row, change) => (
                                    <EntityInput label="Témoin « déjà sorti »" placeholder="Témoin « déjà sorti »" value={row.done} domains={["input_boolean", "binary_sensor"]} entities={entities} onChange={(done) => change({ ...row, done })} />
                                )}
                            />
                            <Rows
                                title="École (capteur : heure du premier cours)"
                                add="Ajouter un enfant"
                                max={4}
                                rows={decor.school}
                                domains={["sensor"]}
                                entities={entities}
                                blank={{ name: "", entity: "" }}
                                onChange={(school) => set({ school })}
                            />
                        </>
                    )}

                    {decor.kind === "house" && (
                        <fieldset className="space-y-1.5">
                            <legend className="mb-1.5 text-xs font-medium">Votre maison à la place du dessin</legend>
                            <Input
                                type="url"
                                value={decor.scene_url ?? ""}
                                maxLength={500}
                                onChange={(e) => set({ scene_url: e.target.value || null })}
                                placeholder="http://192.168.1.20:8090/maison"
                                aria-label="Adresse de la page qui dessine la maison"
                                className="h-8 font-mono text-xs"
                            />
                            <p className="text-[11px] text-muted-foreground">
                                Une page du réseau local qui dessine votre maison, aux deux tiers de la largeur. Le dessin d&apos;ArrMada reste tant qu&apos;elle n&apos;est pas prête. Vide : dessin d&apos;ArrMada.
                            </p>
                        </fieldset>
                    )}

                    {decor.kind === "house" && (
                        <fieldset className="space-y-1.5">
                            <legend className="mb-1.5 text-xs font-medium">Page à ouvrir depuis l&apos;écran</legend>
                            <div className="flex flex-wrap items-center gap-2">
                                <NameInput label="Nom du bouton" value={decor.page?.name ?? ""} onChange={(name) => set({ page: { name, url: decor.page?.url ?? "" } })} />
                                <Input
                                    type="url"
                                    value={decor.page?.url ?? ""}
                                    maxLength={500}
                                    onChange={(e) => set({ page: { name: decor.page?.name ?? "", url: e.target.value } })}
                                    placeholder="http://192.168.1.20:8090/plan"
                                    aria-label="Adresse de la page"
                                    className="h-8 min-w-52 flex-1 font-mono text-xs"
                                />
                            </div>
                            <p className="text-[11px] text-muted-foreground">Un plan de la maison, un tableau de bord… La page doit accepter d&apos;être affichée dans un cadre. Vide : pas de bouton.</p>
                        </fieldset>
                    )}

                    <Rows
                        title="Ambiances que cet écran peut lancer"
                        add="Ajouter une ambiance"
                        max={6}
                        rows={decor.scenes}
                        domains={["scene"]}
                        entities={entities}
                        blank={{ name: "", entity: "" }}
                        onChange={(scenes) => set({ scenes })}
                    />
                    <Single label="Lampe du bouton « Éteindre »" value={decor.scene_light} domains={["light"]} entities={entities} onChange={(scene_light) => set({ scene_light })} />
                </div>
            )}
        </div>
    );
}

/** Une entité, choisie dans la liste de Home Assistant ou tapée. */
function EntityInput({
    label,
    value,
    domains,
    entities,
    onChange,
    placeholder = "Aucune",
}: {
    label: string;
    value: string | null;
    domains: string[];
    entities: HaEntityChoice[];
    onChange: (value: string | null) => void;
    placeholder?: string;
}) {
    const id = useId();
    const known = entities.length === 0 || !value || entities.some((e) => e.entity_id === value);
    return (
        <span className="min-w-52 flex-1">
            <Input
                list={id}
                value={value ?? ""}
                onChange={(e) => onChange(e.target.value.trim() || null)}
                placeholder={placeholder}
                aria-label={label}
                className={cn("h-8 font-mono text-xs", !known && "border-amber-500/50")}
            />
            <datalist id={id}>
                {entities
                    .filter((e) => domains.includes(e.domain))
                    .map((e) => (
                        <option key={e.entity_id} value={e.entity_id}>
                            {e.name}
                        </option>
                    ))}
            </datalist>
        </span>
    );
}

function NameInput({ label, value, onChange }: { label: string; value: string; onChange: (value: string) => void }) {
    return <Input value={value} maxLength={30} onChange={(e) => onChange(e.target.value)} placeholder="Nom" aria-label={label} className="h-8 w-32 text-xs" />;
}

function Single({ label, ...rest }: { label: string; value: string | null; domains: string[]; entities: HaEntityChoice[]; onChange: (value: string | null) => void }) {
    return (
        <div className="flex flex-wrap items-center gap-2">
            <span className="w-44 shrink-0 text-[11px] text-muted-foreground">{label}</span>
            <EntityInput label={label} {...rest} />
        </div>
    );
}

/** Liste de lignes « nom + entité » (bacs, enfants, ambiances). */
function Rows<T extends { name: string; entity: string }>({
    title,
    add,
    max,
    rows,
    domains,
    entities,
    blank,
    onChange,
    extra,
}: {
    title: string;
    add: string;
    max: number;
    rows: T[];
    domains: string[];
    entities: HaEntityChoice[];
    blank: T;
    onChange: (rows: T[]) => void;
    extra?: (row: T, change: (row: T) => void) => React.ReactNode;
}) {
    const change = (index: number, row: T) => onChange(rows.map((r, i) => (i === index ? row : r)));
    return (
        <fieldset className="space-y-1.5">
            <legend className="mb-1.5 text-xs font-medium">{title}</legend>
            {rows.map((row, index) => (
                <div key={index} className="flex flex-wrap items-center gap-2">
                    <NameInput label={`${title} : nom ${index + 1}`} value={row.name} onChange={(name) => change(index, { ...row, name })} />
                    <EntityInput label={`${title} : entité ${index + 1}`} value={row.entity} domains={domains} entities={entities} onChange={(entity) => change(index, { ...row, entity: entity ?? "" })} />
                    {extra?.(row, (next) => change(index, next))}
                    <button type="button" onClick={() => onChange(rows.filter((_, i) => i !== index))} aria-label={`Retirer ${row.name || "cette ligne"}`} className="rounded-full p-1 text-muted-foreground hover:text-foreground">
                        <X className="h-3 w-3" />
                    </button>
                </div>
            ))}
            {rows.length < max && (
                <Button type="button" variant="ghost" size="sm" onClick={() => onChange([...rows, { ...blank }])}>
                    <Plus />
                    {add}
                </Button>
            )}
        </fieldset>
    );
}

/** Avant l'envoi : une ligne laissée sans entité n'est pas une erreur, elle est retirée. */
export function cleanDecor(decor: DecorSettings): DecorSettings {
    const filled = <T extends { name: string; entity: string }>(rows: T[], fallback: string): T[] =>
        rows.filter((row) => row.entity).map((row) => ({ ...row, name: row.name.trim() || fallback }));
    return {
        ...decor,
        lights: filled(decor.lights, "Lampe"),
        bins: filled(decor.bins, "Bac"),
        school: filled(decor.school, "Enfant"),
        scenes: filled(decor.scenes, "Ambiance"),
        page: decor.page?.url.trim() ? { name: decor.page.name.trim() || "Plan", url: decor.page.url.trim() } : null,
    };
}
