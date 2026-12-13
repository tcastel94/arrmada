"use client";

/**
 * Paramètres → Versions automatiques (ADR-019).
 * ----------------------------------------------------------------
 * Règles « genre → version » appliquées AU MOMENT DE L'AJOUT d'un titre :
 * « tout ce qui est Animation / Famille / Enfants part en VF (VFF), MULTi
 * d'abord ». Le titre naît directement sur le bon profil Radarr/Sonarr,
 * donc la toute première recherche est déjà la bonne (pas de VO
 * téléchargée puis remplacée).
 *
 * Analogie système : un « umask » pour la médiathèque. On ne corrige pas les
 * droits après coup, on les pose à la création.
 *
 * Toute modification est enregistrée tout de suite (PUT de la liste entière,
 * comme on réécrit un fichier de conf) : pas de bouton « Enregistrer » à
 * oublier. Rien de rétroactif : les titres déjà présents ne bougent pas
 * (pour eux, Médiathèque → Sélectionner → Version).
 */
import { useState, type FormEvent } from "react";
import { ArrowDown, ArrowUp, Loader2, Pencil, Plus, RotateCcw, Trash2, Wand2, X } from "lucide-react";
import { toast } from "sonner";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Switch } from "@/components/ui/switch";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Panel } from "@/components/shared/panel";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { ErrorState } from "@/components/shared/empty-state";
import { TableSkeleton } from "@/components/shared/loading-skeleton";
import { FormField } from "@/components/settings/form-field";
import { VersionPicker, type PickerValue } from "@/components/media-detail/version-picker";
import { versionLabel } from "@/components/media-detail/version-options";
import {
    useSaveVersionRules,
    useVersionRules,
    type VersionRule,
    type VersionRulesConfig,
} from "@/hooks/use-media-version";
import { cn } from "@/lib/utils";

/**
 * Genres courants, tels que Radarr/Sonarr les écrivent (en anglais : c'est
 * cette valeur qui est comparée), avec leur libellé français.
 */
const COMMON_GENRES: { value: string; label: string }[] = [
    { value: "Animation", label: "Animation" },
    { value: "Family", label: "Famille" },
    { value: "Children", label: "Enfants" },
    { value: "Kids", label: "Jeunesse" },
    { value: "Anime", label: "Anime" },
    { value: "Comedy", label: "Comédie" },
    { value: "Adventure", label: "Aventure" },
    { value: "Fantasy", label: "Fantastique" },
    { value: "Documentary", label: "Documentaire" },
    { value: "Music", label: "Musique" },
    { value: "Action", label: "Action" },
    { value: "Science Fiction", label: "Science-fiction" },
    { value: "Drama", label: "Drame" },
    { value: "Horror", label: "Horreur" },
    { value: "Thriller", label: "Thriller" },
    { value: "Crime", label: "Policier" },
    { value: "Romance", label: "Romance" },
    { value: "War", label: "Guerre" },
    { value: "History", label: "Histoire" },
    { value: "Western", label: "Western" },
];

const genreLabel = (g: string) => COMMON_GENRES.find((c) => c.value.toLowerCase() === g.toLowerCase())?.label ?? g;

/** Identifiant stable dérivé du nom (« Animation & famille » → « animation-famille-x7k2 »). */
function makeId(name: string, taken: string[]): string {
    const base =
        name
            .normalize("NFD")
            .replace(/[̀-ͯ]/g, "")
            .toLowerCase()
            .replace(/[^a-z0-9]+/g, "-")
            .replace(/^-+|-+$/g, "")
            .slice(0, 30) || "regle";
    let id = base;
    while (taken.includes(id)) id = `${base}-${Math.random().toString(36).slice(2, 6)}`;
    return id;
}

const EMPTY_RULE: VersionRule = {
    id: "",
    name: "",
    enabled: true,
    media_types: ["movie", "series"],
    genres: [],
    exclude_genres: [],
    language: "vf",
    dub: "france",
    quality: null,
};

/** Sélecteur de genres : genres courants en pastilles + saisie libre. */
function GenreSelect({
    label,
    value,
    onChange,
    hint,
}: {
    label: string;
    value: string[];
    onChange: (v: string[]) => void;
    hint?: string;
}) {
    const [custom, setCustom] = useState("");
    const has = (g: string) => value.some((v) => v.toLowerCase() === g.toLowerCase());
    const toggle = (g: string) => onChange(has(g) ? value.filter((v) => v.toLowerCase() !== g.toLowerCase()) : [...value, g]);
    const extra = value.filter((v) => !COMMON_GENRES.some((c) => c.value.toLowerCase() === v.toLowerCase()));
    const addCustom = () => {
        const g = custom.trim();
        if (g && !has(g)) onChange([...value, g]);
        setCustom("");
    };
    return (
        <fieldset className="space-y-2">
            <legend className="text-sm font-medium leading-none">{label}</legend>
            {hint && <p className="text-xs leading-snug text-muted-foreground">{hint}</p>}
            <div className="flex flex-wrap gap-1.5 pt-1">
                {COMMON_GENRES.map((g) => (
                    <button key={g.value} type="button" aria-pressed={has(g.value)} data-active={has(g.value)} onClick={() => toggle(g.value)} className="chip">
                        {g.label}
                    </button>
                ))}
                {extra.map((g) => (
                    <button key={g} type="button" aria-pressed data-active onClick={() => toggle(g)} className="chip" title="Retirer">
                        {g}
                        <X className="ml-1 h-3 w-3" aria-hidden />
                    </button>
                ))}
            </div>
            <div className="flex gap-2">
                <Input
                    value={custom}
                    onChange={(e) => setCustom(e.target.value)}
                    onKeyDown={(e) => {
                        if (e.key === "Enter") {
                            e.preventDefault();
                            addCustom();
                        }
                    }}
                    placeholder="Autre genre (en anglais, comme dans Radarr)"
                    aria-label={`${label} : autre genre`}
                    className="h-8 text-sm"
                />
                <Button type="button" size="sm" variant="secondary" onClick={addCustom} disabled={!custom.trim()}>
                    Ajouter
                </Button>
            </div>
        </fieldset>
    );
}

/** Formulaire d'une règle (ajout ou modification). */
function RuleForm({
    initial,
    pending,
    onSubmit,
}: {
    initial: VersionRule;
    pending: boolean;
    onSubmit: (rule: VersionRule) => void;
}) {
    const [rule, setRule] = useState<VersionRule>(initial);
    const picker: PickerValue = { language: rule.language, quality: rule.quality, dub: rule.dub };
    const toggleType = (t: "movie" | "series") =>
        setRule((r) => ({ ...r, media_types: r.media_types.includes(t) ? r.media_types.filter((x) => x !== t) : [...r.media_types, t] }));
    const valid = rule.name.trim() && rule.genres.length > 0 && rule.media_types.length > 0;

    const submit = (e: FormEvent) => {
        e.preventDefault();
        if (valid) onSubmit({ ...rule, name: rule.name.trim(), dub: rule.language === "vf" ? rule.dub : "any" });
    };

    return (
        <form onSubmit={submit} className="space-y-5">
            <FormField label="Nom" id="rule-name">
                <Input id="rule-name" value={rule.name} maxLength={60} onChange={(e) => setRule({ ...rule, name: e.target.value })} placeholder="Ex. Animation & famille" />
            </FormField>

            <fieldset className="space-y-2">
                <legend className="text-sm font-medium leading-none">S&apos;applique aux</legend>
                <div className="flex flex-wrap gap-1.5 pt-1">
                    {(["movie", "series"] as const).map((t) => (
                        <button key={t} type="button" aria-pressed={rule.media_types.includes(t)} data-active={rule.media_types.includes(t)} onClick={() => toggleType(t)} className="chip">
                            {t === "movie" ? "Films" : "Séries"}
                        </button>
                    ))}
                </div>
            </fieldset>

            <GenreSelect
                label="Genres"
                hint="Un seul de ces genres suffit."
                value={rule.genres}
                onChange={(genres) => setRule({ ...rule, genres })}
            />
            <GenreSelect
                label="Sauf si le titre est aussi…"
                hint="Ex. « Anime » : souvent regardé en VOSTFR, alors qu'il porte aussi le genre Animation."
                value={rule.exclude_genres}
                onChange={(exclude_genres) => setRule({ ...rule, exclude_genres })}
            />

            <div className="rounded-xl border border-white/[0.06] p-3">
                <VersionPicker
                    value={picker}
                    allowKeepQuality
                    keepQualityLabel="Habituelle"
                    keepQualityTitle="Le titre garde la qualité qu'il aurait eue sans la règle (1080p reste 1080p, 4K reste 4K)"
                    onChange={(v) => setRule({ ...rule, language: v.language ?? rule.language, quality: v.quality, dub: v.dub })}
                />
            </div>

            <div className="flex justify-end">
                <Button type="submit" disabled={pending || !valid}>
                    {pending ? <Loader2 className="animate-spin" /> : null}
                    Enregistrer
                </Button>
            </div>
        </form>
    );
}

export default function VersionRulesPage() {
    const { data, isLoading, isError, error, refetch } = useVersionRules();
    const save = useSaveVersionRules();
    const [editing, setEditing] = useState<VersionRule | null>(null);
    const [deleting, setDeleting] = useState<VersionRule | null>(null);
    const [resetting, setResetting] = useState(false);

    /** Enregistre la configuration entière (le serveur la valide et la réécrit). */
    const persist = (config: VersionRulesConfig, message: string, after?: () => void) =>
        save.mutate(config, {
            onSuccess: () => {
                toast.success(message);
                after?.();
            },
            onError: (e) => toast.error("Enregistrement impossible", { description: e.message }),
        });

    const config: VersionRulesConfig | null = data ? { enabled: data.enabled, external: data.external, rules: data.rules } : null;

    const upsert = (rule: VersionRule) => {
        if (!config) return;
        const exists = config.rules.some((r) => r.id === rule.id);
        const rules = exists ? config.rules.map((r) => (r.id === rule.id ? rule : r)) : [...config.rules, rule];
        persist({ ...config, rules }, exists ? `Règle « ${rule.name} » enregistrée` : `Règle « ${rule.name} » ajoutée`, () => setEditing(null));
    };

    const move = (index: number, delta: number) => {
        if (!config) return;
        const rules = [...config.rules];
        const [rule] = rules.splice(index, 1);
        rules.splice(index + delta, 0, rule);
        persist({ ...config, rules }, "Ordre enregistré");
    };

    return (
        <div className="space-y-6">
            <Panel
                title="Versions automatiques"
                icon={Wand2}
                iconClassName="text-primary"
                action={
                    <Button
                        size="sm"
                        onClick={() => setEditing({ ...EMPTY_RULE })}
                        disabled={!config || config.rules.length >= 20}
                    >
                        <Plus />
                        Ajouter
                    </Button>
                }
                bodyClassName="space-y-4"
            >
                <p className="text-xs leading-relaxed text-muted-foreground">
                    Quand tu lances un téléchargement (demande, saga, appli TV), ArrMada regarde les genres du titre. Si une règle
                    correspond, le titre part directement avec la bonne version : la toute première recherche de Radarr / Sonarr la vise
                    déjà. Les titres déjà dans ta médiathèque ne changent pas (pour eux : Médiathèque › Sélectionner › Version). Un profil
                    choisi à la main (Kodi) passe toujours avant les règles.
                </p>

                {isLoading ? (
                    <TableSkeleton rows={2} />
                ) : isError || !config || !data ? (
                    <ErrorState error={error} title="Lecture des règles impossible" onRetry={() => refetch()} compact />
                ) : (
                    <>
                        <div className="divide-y divide-white/[0.06] rounded-xl border border-white/[0.06]">
                            <label className="flex items-center justify-between gap-4 p-3">
                                <span>
                                    <span className="block text-sm font-medium">Appliquer les règles</span>
                                    <span className="block text-xs text-muted-foreground">Interrupteur général.</span>
                                </span>
                                <Switch
                                    checked={config.enabled}
                                    disabled={save.isPending}
                                    onCheckedChange={(enabled) => persist({ ...config, enabled }, enabled ? "Règles activées" : "Règles désactivées")}
                                    aria-label="Appliquer les règles"
                                />
                            </label>
                            <label className="flex items-center justify-between gap-4 p-3">
                                <span>
                                    <span className="block text-sm font-medium">Aussi pour les ajouts hors d&apos;ArrMada</span>
                                    <span className="block text-xs text-muted-foreground">
                                        Titre ajouté directement dans Radarr / Sonarr ou par Jellyseerr : basculé juste après l&apos;ajout, puis
                                        recherché à nouveau. Nécessite le webhook ArrMada dans Radarr / Sonarr.
                                    </span>
                                </span>
                                <Switch
                                    checked={config.external}
                                    disabled={save.isPending || !config.enabled}
                                    onCheckedChange={(external) => persist({ ...config, external }, "Réglage enregistré")}
                                    aria-label="Aussi pour les ajouts hors d'ArrMada"
                                />
                            </label>
                        </div>

                        {config.rules.length === 0 ? (
                            <p className="rounded-xl border border-dashed border-white/[0.1] p-4 text-center text-sm text-muted-foreground">
                                Aucune règle : chaque titre garde le profil habituel.
                            </p>
                        ) : (
                            <ul className={cn("space-y-2", !config.enabled && "opacity-50")} aria-label="Règles">
                                {config.rules.map((rule, i) => (
                                    <li key={rule.id} className="flex flex-wrap items-start gap-3 rounded-xl border border-white/[0.06] bg-background/40 p-3">
                                        <Switch
                                            checked={rule.enabled}
                                            disabled={save.isPending}
                                            onCheckedChange={(enabled) =>
                                                persist(
                                                    { ...config, rules: config.rules.map((r) => (r.id === rule.id ? { ...r, enabled } : r)) },
                                                    enabled ? `« ${rule.name} » activée` : `« ${rule.name} » désactivée`,
                                                )
                                            }
                                            aria-label={`Activer ${rule.name}`}
                                            className="mt-0.5"
                                        />
                                        <div className="min-w-0 flex-1 space-y-1.5">
                                            <p className="flex flex-wrap items-baseline gap-x-2 text-sm">
                                                <span className="font-semibold">{rule.name}</span>
                                                <span className="text-primary">→ {versionLabel({ language: rule.language, dub: rule.dub, quality: rule.quality })}</span>
                                                {!rule.quality && <span className="text-xs text-muted-foreground">qualité habituelle</span>}
                                            </p>
                                            <p className="text-xs leading-snug text-muted-foreground">
                                                {rule.media_types.length === 2 ? "Films et séries" : rule.media_types[0] === "movie" ? "Films" : "Séries"} ·{" "}
                                                {rule.genres.map(genreLabel).join(", ")}
                                                {rule.exclude_genres.length > 0 && <> · sauf {rule.exclude_genres.map(genreLabel).join(", ")}</>}
                                            </p>
                                        </div>
                                        {/* Téléphone : boutons sous la règle (sinon le texte n'a plus de place) */}
                                        <div className="-my-1 flex w-full shrink-0 items-center justify-end sm:w-auto">
                                            <Button variant="ghost" size="sm" disabled={i === 0 || save.isPending} onClick={() => move(i, -1)} aria-label={`Monter ${rule.name}`}>
                                                <ArrowUp />
                                            </Button>
                                            <Button
                                                variant="ghost"
                                                size="sm"
                                                disabled={i === config.rules.length - 1 || save.isPending}
                                                onClick={() => move(i, 1)}
                                                aria-label={`Descendre ${rule.name}`}
                                            >
                                                <ArrowDown />
                                            </Button>
                                            <Button variant="ghost" size="sm" onClick={() => setEditing(rule)} aria-label={`Modifier ${rule.name}`}>
                                                <Pencil />
                                            </Button>
                                            <Button variant="ghost" size="sm" onClick={() => setDeleting(rule)} aria-label={`Supprimer ${rule.name}`}>
                                                <Trash2 />
                                            </Button>
                                        </div>
                                    </li>
                                ))}
                            </ul>
                        )}

                        <div className="flex flex-wrap items-center justify-between gap-2 text-xs text-muted-foreground">
                            <span>{config.rules.length > 1 ? "La première règle qui correspond l'emporte." : " "}</span>
                            <Button variant="ghost" size="sm" onClick={() => setResetting(true)} disabled={save.isPending}>
                                <RotateCcw />
                                Règle par défaut
                            </Button>
                        </div>
                    </>
                )}
            </Panel>

            <Panel title="Comment ça marche" bodyClassName="space-y-2 text-xs leading-relaxed text-muted-foreground">
                <p>
                    <strong className="text-foreground">VF (VFF)</strong> : une release sans piste française est refusée. Une release
                    MULTi (VF + VO dans le même fichier) passe devant une VF seule, et le doublage France devant le québécois. Faute de
                    MULTi, une VF seule est prise, puis remplacée quand une MULTi sort.
                </p>
                <p>
                    Les genres sont ceux de Radarr / Sonarr (en anglais) : « Family » pour les films famille, « Children » pour les séries
                    jeunesse. Tu les vois sur la fiche d&apos;un titre.
                </p>
                <p>
                    Une règle ne change rien aux titres déjà présents. Si une règle ne peut pas s&apos;appliquer (données TRaSH
                    absentes, Radarr injoignable), le titre est ajouté quand même avec le profil habituel.
                </p>
            </Panel>

            <Dialog open={editing !== null} onOpenChange={(open) => !open && setEditing(null)}>
                <DialogContent className="max-h-[90vh] overflow-y-auto sm:max-w-xl">
                    <DialogHeader>
                        <DialogTitle>{editing?.id ? "Modifier la règle" : "Nouvelle règle"}</DialogTitle>
                        <DialogDescription>Si le titre a l&apos;un de ces genres, il part dans cette version.</DialogDescription>
                    </DialogHeader>
                    {editing && config && (
                        <RuleForm
                            key={editing.id || "new"}
                            initial={editing}
                            pending={save.isPending}
                            onSubmit={(rule) =>
                                upsert(
                                    rule.id
                                        ? rule
                                        : {
                                              ...rule,
                                              id: makeId(
                                                  rule.name,
                                                  config.rules.map((r) => r.id),
                                              ),
                                          },
                                )
                            }
                        />
                    )}
                </DialogContent>
            </Dialog>

            <ConfirmDialog
                open={deleting !== null}
                onOpenChange={(open) => !open && setDeleting(null)}
                title={`Supprimer « ${deleting?.name ?? ""} » ?`}
                description="Les prochains ajouts ne suivront plus cette règle. Les titres déjà ajoutés gardent leur version."
                destructive
                confirmLabel="Supprimer"
                onConfirm={() =>
                    deleting && config
                        ? persist({ ...config, rules: config.rules.filter((r) => r.id !== deleting.id) }, "Règle supprimée", () => setDeleting(null))
                        : undefined
                }
            />

            <ConfirmDialog
                open={resetting}
                onOpenChange={setResetting}
                title="Revenir à la règle par défaut ?"
                description="Tes règles sont remplacées par « Animation & famille → VF (VFF), MULTi d'abord »."
                confirmLabel="Rétablir"
                onConfirm={() =>
                    data ? persist(data.default, "Règle par défaut rétablie", () => setResetting(false)) : undefined
                }
            />
        </div>
    );
}
