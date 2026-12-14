"use client";

/**
 * Ajout d'un titre à Radarr/Sonarr — logique partagée par tous les onglets
 * de « Rechercher & Ajouter » (résultats, suggestions, aperçu, ajout manuel).
 * ----------------------------------------------------------------
 * Un seul fournisseur (contexte React) garde l'état « en cours / ajouté » de
 * chaque titre : ajouter un film depuis les Suggestions l'affiche aussi
 * comme ajouté dans les résultats de recherche.
 *
 * Identifiants — source du bug « mauvaise série ajoutée » :
 *  - tmdb_id = TOUJOURS un vrai ID TMDB (films, séries TMDB) ;
 *  - tvdb_id = ID TVDB (séries trouvées via Sonarr).
 * Le backend résout TMDB → TVDB pour les séries qui n'ont qu'un ID TMDB.
 *
 * Version (VF, VFF, MULTi…) : le « + » rapide laisse les règles automatiques
 * décider ; `chooseVersion(item)` ouvre la fenêtre « Ajouter en… » (gérée ici,
 * une seule pour toute la page) où l'on choisit la version de CE titre.
 * La notification dit ensuite quelle version a été retenue.
 */
import { createContext, useCallback, useContext, useMemo, useRef, useState, type ReactNode } from "react";
import { Loader2, Plus } from "lucide-react";
import { toast } from "sonner";
import { Button } from "@/components/ui/button";
import { Dialog, DialogContent, DialogDescription, DialogFooter, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { AddVersionFields } from "@/components/library/add-version-fields";
import { useCreateRequest, type AddVersion, type CreateRequestResponse } from "@/hooks/use-requests";
import type { LookupItem } from "@/hooks/use-search";
import type { TMDBDetail, TMDBItem } from "@/hooks/use-recommendations";

/** Titre ajoutable, quelle que soit sa provenance (lookup *arr ou TMDB). */
export interface AddableItem {
    /** Clé stable (dédoublonnage + état d'ajout). */
    key: string;
    title: string;
    type: "movie" | "series";
    year: number | null;
    overview: string;
    poster_url: string | null;
    /** Note /10 (suggestions uniquement) : IMDb, sinon TMDB (voir rating_source). */
    rating: number | null;
    rating_source: "imdb" | "tmdb" | null;
    tmdb_id: number | null;
    tvdb_id: number | null;
    in_library: boolean;
}

export type AddState = "idle" | "adding" | "added";

function makeKey(type: string, tmdb: number | null, tvdb: number | null, title: string, year: number | null) {
    if (tmdb) return `${type}:tmdb:${tmdb}`;
    if (tvdb) return `${type}:tvdb:${tvdb}`;
    return `${type}:title:${title.toLowerCase()}:${year ?? ""}`;
}

/** Résultat du lookup Radarr/Sonarr → AddableItem. */
export function fromLookup(it: LookupItem): AddableItem {
    // Compatibilité : un backend plus ancien renvoyait l'ID TVDB d'une série
    // dans `tmdb_id` (et pas de champ `tvdb_id`).
    const legacySeries = it.type === "series" && it.tvdb_id === undefined;
    const tmdb = legacySeries ? null : it.tmdb_id || null;
    const tvdb = legacySeries ? it.tmdb_id || null : it.tvdb_id ?? null;
    return {
        key: makeKey(it.type, tmdb, tvdb, it.title, it.year),
        title: it.title,
        type: it.type,
        year: it.year ?? null,
        overview: it.overview ?? "",
        poster_url: it.poster_url,
        rating: null,
        rating_source: null,
        tmdb_id: tmdb,
        tvdb_id: tvdb,
        in_library: it.in_library,
    };
}

/** Suggestion TMDB (tendances, « parce que tu as… ») → AddableItem. */
export function fromTmdb(it: TMDBItem): AddableItem {
    const type = it.type === "series" ? "series" : "movie";
    const year = it.year ? Number.parseInt(String(it.year), 10) || null : null;
    return {
        key: makeKey(type, it.tmdb_id, null, it.title, year),
        title: it.title,
        type,
        year,
        overview: it.overview ?? "",
        poster_url: it.poster_url ?? null,
        rating: typeof it.rating === "number" && it.rating > 0 ? it.rating : null,
        // Ancien serveur (sans source) : c'était la note TMDB
        rating_source: it.rating_source ?? (typeof it.rating === "number" && it.rating > 0 ? "tmdb" : null),
        tmdb_id: it.tmdb_id,
        tvdb_id: null,
        in_library: !!it.in_library,
    };
}

/**
 * Fiche TMDB détaillée → AddableItem (même clé que la tuile d'origine, donc
 * même état « en cours / ajouté » partout).
 */
export function fromTmdbDetail(d: TMDBDetail): AddableItem {
    return fromTmdb({
        tmdb_id: d.tmdb_id,
        title: d.title,
        type: d.type,
        year: d.year,
        overview: d.overview,
        rating: d.rating,
        rating_source: d.rating_source,
        poster_url: d.poster_url,
        in_library: d.in_library,
    });
}

/** Lien vers la fiche externe (TMDB en priorité, sinon TheTVDB). */
export function externalLink(it: Pick<AddableItem, "type" | "tmdb_id" | "tvdb_id">): { href: string; label: string } | null {
    if (it.tmdb_id) {
        return {
            href: `https://www.themoviedb.org/${it.type === "series" ? "tv" : "movie"}/${it.tmdb_id}`,
            label: "TMDB",
        };
    }
    if (it.type === "series" && it.tvdb_id) {
        return { href: `https://thetvdb.com/dereferrer/series/${it.tvdb_id}`, label: "TheTVDB" };
    }
    return null;
}

interface AdderApi {
    /**
     * Ajoute le titre ; renvoie true si Radarr/Sonarr l'a accepté.
     * `version` absente ou null = les règles automatiques décident.
     */
    add: (item: AddableItem, version?: AddVersion | null) => Promise<boolean>;
    /** Ouvre la fenêtre « Ajouter en… » (choix de la version) pour ce titre. */
    chooseVersion: (item: AddableItem) => void;
    stateOf: (key: string) => AddState;
}

/** Texte de la notification : version retenue, ou pourquoi le choix n'a pas pris. */
function versionNote(res: CreateRequestResponse | undefined): string | null {
    if (res?.version_warning) return res.version_warning;
    const v = res?.version;
    if (!v) return null;
    return v.rule ? `En ${v.label} (règle « ${v.rule} »).` : `En ${v.label}.`;
}

const AdderContext = createContext<AdderApi | null>(null);

export function AdderProvider({ children, onShowTracking }: { children: ReactNode; onShowTracking?: () => void }) {
    const { mutateAsync } = useCreateRequest();
    const [states, setStates] = useState<Record<string, AddState>>({});
    // Verrou synchrone : empêche un double-clic d'envoyer deux demandes.
    const inFlight = useRef(new Set<string>());

    const add = useCallback(
        async (item: AddableItem, version?: AddVersion | null) => {
            const setState = (key: string, state: AddState) => setStates((prev) => ({ ...prev, [key]: state }));
            if (inFlight.current.has(item.key)) return false;
            inFlight.current.add(item.key);
            setState(item.key, "adding");
            const service = item.type === "movie" ? "Radarr" : "Sonarr";
            const trackingAction = onShowTracking ? { label: "Voir le suivi", onClick: onShowTracking } : undefined;
            try {
                const res = await mutateAsync({
                    title: item.title,
                    type: item.type,
                    tmdb_id: item.tmdb_id,
                    tvdb_id: item.tvdb_id,
                    year: item.year,
                    poster_url: item.poster_url,
                    version: version ?? null,
                });
                const note = versionNote(res);
                // Le backend renvoie 201 même quand l'ajout a échoué côté *arr :
                // avant, l'interface annonçait « ajouté » dans tous les cas.
                if (res?.status === "failed") {
                    setState(item.key, "idle");
                    toast.error(`${service} n'a pas pu ajouter « ${item.title} »`, {
                        description: "Titre introuvable ou service injoignable. Essaie l'ajout manuel avec l'ID exact.",
                        action: trackingAction,
                    });
                    return false;
                }
                setState(item.key, "added");
                if (res?.status === "available") {
                    toast.success(`« ${item.title} » est déjà dans ta bibliothèque`, { action: trackingAction });
                } else if (res?.version_warning) {
                    // Ajouté quand même, mais pas dans la version demandée : on le dit franchement
                    toast.warning(`« ${item.title} » ajouté à ${service}`, { description: note, action: trackingAction });
                } else {
                    toast.success(`« ${item.title} » ajouté à ${service}`, {
                        description: note ? `${note} Recherche lancée sur tes indexers.` : "Recherche lancée sur tes indexers.",
                        action: trackingAction,
                    });
                }
                return true;
            } catch (e) {
                setState(item.key, "idle");
                toast.error(`Échec de l'ajout de « ${item.title} »`, {
                    description: e instanceof Error ? e.message : undefined,
                });
                return false;
            } finally {
                inFlight.current.delete(item.key);
            }
        },
        [mutateAsync, onShowTracking],
    );

    // Fenêtre « Ajouter en… » : un titre à la fois, pour toute la page
    const [choosing, setChoosing] = useState<AddableItem | null>(null);
    const [chosen, setChosen] = useState<AddVersion | null>(null);
    const [submitting, setSubmitting] = useState(false);
    const chooseVersion = useCallback((item: AddableItem) => {
        setChosen(null);
        setChoosing(item);
    }, []);
    const confirmChoice = async () => {
        if (!choosing) return;
        setSubmitting(true);
        const ok = await add(choosing, chosen);
        setSubmitting(false);
        if (ok) setChoosing(null);
    };

    const stateOf = useCallback((key: string): AddState => states[key] ?? "idle", [states]);
    const value = useMemo(() => ({ add, chooseVersion, stateOf }), [add, chooseVersion, stateOf]);

    return (
        <AdderContext.Provider value={value}>
            {children}
            <Dialog open={choosing !== null} onOpenChange={(o) => !o && !submitting && setChoosing(null)}>
                <DialogContent className="max-h-[90vh] overflow-y-auto sm:max-w-xl">
                    <DialogHeader>
                        <DialogTitle>Ajouter « {choosing?.title} »</DialogTitle>
                        <DialogDescription>
                            Dans quelle version le télécharger ? La première recherche de {choosing?.type === "series" ? "Sonarr" : "Radarr"} la visera
                            directement.
                        </DialogDescription>
                    </DialogHeader>
                    <AddVersionFields value={chosen} onChange={setChosen} />
                    <DialogFooter>
                        <Button type="button" variant="ghost" onClick={() => setChoosing(null)} disabled={submitting}>
                            Annuler
                        </Button>
                        <Button type="button" onClick={confirmChoice} disabled={submitting} className="min-w-[8rem]">
                            {submitting ? <Loader2 className="animate-spin" /> : <Plus />}
                            Ajouter
                        </Button>
                    </DialogFooter>
                </DialogContent>
            </Dialog>
        </AdderContext.Provider>
    );
}

export function useAdder(): AdderApi {
    const ctx = useContext(AdderContext);
    if (!ctx) throw new Error("useAdder doit être utilisé à l'intérieur de <AdderProvider>");
    return ctx;
}

/**
 * Variante sans exception : null hors d'un <AdderProvider>. Sert aux
 * composants réutilisables ailleurs que sur /search (ex : la modale de
 * détail TMDB), qui créent alors leur propre fournisseur.
 */
export function useOptionalAdder(): AdderApi | null {
    return useContext(AdderContext);
}
