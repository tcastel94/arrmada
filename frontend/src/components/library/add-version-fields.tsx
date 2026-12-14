"use client";

/**
 * Choix de la version AU MOMENT DE L'AJOUT d'un film ou d'une série.
 * ----------------------------------------------------------------
 * Deux possibilités :
 *  - « Automatique » (par défaut) : les règles de Paramètres › Versions
 *    automatiques décident (ex. dessin animé → VF VFF), sinon profil habituel ;
 *  - « Choisir » : langue, doublage, qualité, comme sur la fiche d'un titre.
 *    Ce choix prime sur les règles.
 *
 * Composant purement visuel : `value === null` veut dire « Automatique ».
 * Réutilisé par la fenêtre « Ajouter en… » et par l'ajout manuel.
 */
import { Check, Wand2, SlidersHorizontal } from "lucide-react";
import { VersionPicker, type PickerValue } from "@/components/media-detail/version-picker";
import type { AddVersion } from "@/hooks/use-requests";
import { cn } from "@/lib/utils";

/** Point de départ quand on passe sur « Choisir » : VF France, qualité habituelle. */
export const DEFAULT_ADD_VERSION: AddVersion = { language: "vf", dub: "france", quality: null };

function ModeCard({
    active,
    onClick,
    icon: Icon,
    title,
    desc,
}: {
    active: boolean;
    onClick: () => void;
    icon: typeof Wand2;
    title: string;
    desc: string;
}) {
    return (
        <button
            type="button"
            role="radio"
            aria-checked={active}
            onClick={onClick}
            className={cn(
                "relative flex items-start gap-3 rounded-xl border p-3 text-left transition-colors focus-visible:outline-none focus-visible:ring-2 focus-visible:ring-primary/60",
                active ? "border-primary/60 bg-primary/[0.1]" : "border-white/[0.06] bg-background/40 hover:bg-white/[0.04]",
            )}
        >
            <Icon className={cn("mt-0.5 h-4 w-4 shrink-0", active ? "text-primary" : "text-muted-foreground")} aria-hidden />
            <span className="min-w-0 flex-1">
                <span className="block text-sm font-semibold">{title}</span>
                <span className="mt-0.5 block text-xs leading-snug text-muted-foreground">{desc}</span>
            </span>
            {active && <Check className="h-4 w-4 shrink-0 text-primary" aria-hidden />}
        </button>
    );
}

export function AddVersionFields({ value, onChange }: { value: AddVersion | null; onChange: (v: AddVersion | null) => void }) {
    const picker: PickerValue | null = value ? { language: value.language, dub: value.dub, quality: value.quality } : null;
    return (
        <div className="space-y-4">
            <div role="radiogroup" aria-label="Version à télécharger" className="grid gap-2 sm:grid-cols-2">
                <ModeCard
                    active={value === null}
                    onClick={() => onChange(null)}
                    icon={Wand2}
                    title="Automatique"
                    desc="Tes règles décident (ex. dessin animé → VF VFF), sinon le profil habituel."
                />
                <ModeCard
                    active={value !== null}
                    onClick={() => onChange(value ?? DEFAULT_ADD_VERSION)}
                    icon={SlidersHorizontal}
                    title="Choisir la version"
                    desc="Pour ce titre seulement. Passe avant les règles."
                />
            </div>
            {picker && (
                <div className="rounded-xl border border-white/[0.06] p-3">
                    <VersionPicker
                        value={picker}
                        allowKeepQuality
                        keepQualityLabel="Habituelle"
                        keepQualityTitle="La qualité que le titre aurait eue sans ce choix (1080p reste 1080p, 4K reste 4K)"
                        onChange={(v) => onChange({ language: v.language ?? "vf", dub: v.dub, quality: v.quality })}
                    />
                </div>
            )}
        </div>
    );
}
