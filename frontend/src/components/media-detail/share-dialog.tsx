"use client";

/**
 * « Partager avec… » (ADR-024, § 7) : ajouter ou retirer CE titre de la
 * sélection des invités, sans quitter sa fiche.
 * ----------------------------------------------------------------
 * Seuls les invités limités à une sélection de titres ont une case à
 * cocher. Ceux qui voient déjà tout, ou des bibliothèques entières, sont
 * affichés grisés : les cocher changerait leur périmètre par effet de bord,
 * ce qui se décide dans Réglages › Partages.
 *
 * Rien n'est envoyé avant « Enregistrer », et seuls les invités dont la case
 * a changé sont écrits (route existante : PATCH /api/shares/{id}, avec leur
 * sélection complète mise à jour). Côté serveur, tout le reste suit :
 * étiquette Jellyfin, contrôle de ce que l'invité voit, rattrapage.
 */
import { useState } from "react";
import Link from "next/link";
import { Loader2 } from "lucide-react";
import { toast } from "sonner";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { useShares, useUpdateShare, type GuestShare, type ShareTitle } from "@/hooks/use-shares";

/** Pourquoi cet invité n'a pas de case à cocher (ou null s'il en a une). */
function notSelectable(share: GuestShare): string | null {
    if (share.state === "missing") return "Compte introuvable dans Jellyfin";
    if (share.scope === "all") return "Voit déjà toute la médiathèque";
    if (share.scope === "libraries") return "Limité à des bibliothèques entières";
    return null;
}

const sameTitle = (a: { type: string; id: number }, b: { type: string; id: number }) => a.type === b.type && a.id === b.id;

export function ShareWithDialog({ title, open, onOpenChange }: { title: ShareTitle; open: boolean; onOpenChange: (open: boolean) => void }) {
    // La liste des invités n'est demandée au serveur qu'à l'ouverture de la fenêtre.
    const { data, isLoading, isError, error } = useShares(open);
    const update = useUpdateShare();
    // Cases modifiées par rapport à l'état enregistré : { identifiant de l'invité: cochée ? }
    const [changes, setChanges] = useState<Record<number, boolean>>({});
    const [saving, setSaving] = useState(false);

    const guests = data?.items ?? [];
    const selectable = guests.filter((g) => notSelectable(g) === null);
    const has = (g: GuestShare) => g.titles.some((t) => sameTitle(t, title));
    const checked = (g: GuestShare) => changes[g.id] ?? has(g);
    const changed = selectable.filter((g) => checked(g) !== has(g));

    const close = () => {
        setChanges({});
        onOpenChange(false);
    };

    const save = async () => {
        setSaving(true);
        let pending = false;
        const failed: string[] = [];
        // L'un après l'autre : chaque écriture touche la même fiche dans Jellyfin.
        for (const g of changed) {
            // `available` est calculé par le serveur : on ne le renvoie pas.
            const kept = g.titles.filter((t) => !sameTitle(t, title)).map(({ type, id, title: name, year }) => ({ type, id, title: name, year }));
            try {
                const r = await update.mutateAsync({ id: g.id, titles: checked(g) ? [...kept, title] : kept });
                pending = pending || r.sync === "pending";
            } catch (e) {
                failed.push(`${g.name} : ${e instanceof Error ? e.message : "erreur"}`);
            }
        }
        setSaving(false);
        if (failed.length) {
            // On garde la fenêtre ouverte : les invités enregistrés ne sont plus « modifiés ».
            toast.error("Partage incomplet", { description: failed.join(" · ") });
            setChanges({});
            return;
        }
        if (pending) toast.warning("Jellyfin n'a pas tout appliqué", { description: "Nouvel essai automatique dans le quart d'heure." });
        else toast.success("Partage mis à jour");
        close();
    };

    return (
        <Dialog open={open} onOpenChange={(o) => (o ? onOpenChange(true) : close())}>
            <DialogContent>
                <DialogHeader>
                    <DialogTitle>Partager « {title.title} » avec…</DialogTitle>
                    <DialogDescription>
                        Coche les invités qui peuvent regarder ce titre{title.type === "series" ? " (tous ses épisodes, y compris ceux à venir)" : ""}.
                    </DialogDescription>
                </DialogHeader>
                {isLoading ? (
                    <p className="flex items-center gap-2 py-4 text-sm text-muted-foreground">
                        <Loader2 className="h-4 w-4 animate-spin" />
                        Chargement des invités…
                    </p>
                ) : isError ? (
                    <p className="py-4 text-sm text-destructive" role="alert">
                        Invités illisibles : {error.message}
                    </p>
                ) : (
                    <div className="space-y-4">
                        {selectable.length === 0 && (
                            <p className="text-sm text-muted-foreground">
                                Aucun invité n&apos;est limité à une sélection de titres. Crée-en un, ou change le périmètre d&apos;un invité, dans{" "}
                                <Link href="/settings/partages" className="text-primary hover:underline">
                                    Réglages › Partages
                                </Link>
                                .
                            </p>
                        )}
                        {guests.length > 0 && (
                            <ul className="divide-y divide-white/[0.05] rounded-xl border border-white/10">
                                {guests.map((g) => {
                                    const reason = notSelectable(g);
                                    const inputId = `share-with-input-${g.id}`;
                                    return (
                                        <li key={g.id} data-testid={`share-with-${g.id}`} className="flex items-center gap-3 px-3 py-2 text-sm">
                                            {reason === null ? (
                                                <input
                                                    id={inputId}
                                                    type="checkbox"
                                                    checked={checked(g)}
                                                    disabled={saving}
                                                    onChange={(e) => setChanges((cur) => ({ ...cur, [g.id]: e.target.checked }))}
                                                    className="h-4 w-4 accent-[#4A9EFF]"
                                                />
                                            ) : (
                                                <span className="h-4 w-4" aria-hidden />
                                            )}
                                            {reason === null ? (
                                                <label htmlFor={inputId} className="min-w-0 flex-1 truncate font-medium">
                                                    {g.name}
                                                </label>
                                            ) : (
                                                <span className="min-w-0 flex-1 truncate text-muted-foreground">{g.name}</span>
                                            )}
                                            <span className="shrink-0 text-xs text-muted-foreground">
                                                {reason ?? `Sélection : ${g.titles.length} ${g.titles.length > 1 ? "titres" : "titre"}`}
                                            </span>
                                        </li>
                                    );
                                })}
                            </ul>
                        )}
                        <div className="flex justify-end gap-2">
                            <Button variant="tinted" onClick={close} disabled={saving}>
                                Annuler
                            </Button>
                            <Button onClick={save} disabled={saving || changed.length === 0}>
                                {saving ? <Loader2 className="animate-spin" /> : null}
                                Enregistrer
                            </Button>
                        </div>
                    </div>
                )}
            </DialogContent>
        </Dialog>
    );
}
