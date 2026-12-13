"use client";

/**
 * Partages (ADR-024) : inviter un proche à regarder depuis chez lui.
 * ----------------------------------------------------------------
 * Un invité = un compte Jellyfin créé par ArrMada, aux droits verrouillés
 * (pas de téléchargement, pas d'administration, débit plafonné). ArrMada ne
 * sert pas la vidéo : il ne fait que créer, régler et couper ces comptes.
 *
 * Le mot de passe n'existe que dans la réponse de création (ou de
 * « nouveau mot de passe ») : il n'est jamais mis en cache ici.
 */
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { apiFetch } from "@/lib/api-client";

/**
 * `locked` : Jellyfin a bloqué le compte de lui-même (5 mots de passe faux) ;
 * `blocked` : ArrMada a coupé le compte, Jellyfin lui montrait plus de titres que sa sélection ;
 * `missing` : compte supprimé à la main dans Jellyfin ; `unknown` : Jellyfin injoignable.
 */
export type ShareState = "active" | "suspended" | "expired" | "blocked" | "locked" | "missing" | "unknown";

/** Ce que l'invité peut voir : tout, des bibliothèques entières, ou une sélection de titres. */
export type ShareScope = "all" | "libraries" | "titles";

/** Un film ou une série de la sélection d'un invité. */
export interface ShareTitle {
    type: "movie" | "series";
    /** Identifiant TMDB d'un film, TVDB d'une série (le même que dans la médiathèque). */
    id: number;
    title: string;
    year: number | null;
}

/** Titre tel que le rend le serveur : `available` dit si l'invité le voit réellement dans Jellyfin (null : inconnu). */
export interface ShareTitleStatus extends ShareTitle {
    available: boolean | null;
}

export interface GuestShare {
    id: number;
    name: string;
    /** Identifiant de connexion dans Jellyfin (ne change pas quand on renomme). */
    username: string;
    /** Identifiants des bibliothèques visibles (périmètre « libraries »). */
    libraries: string[];
    scope: ShareScope;
    /** Sélection de titres (périmètre « titles ») ; gardée même si on change de périmètre. */
    titles: ShareTitleStatus[];
    /** Listes de titres auxquelles l'invité est abonné : leurs titres s'ajoutent aux siens. */
    lists: number[];
    /** Renseigné quand ArrMada a coupé le compte par sécurité. */
    blocked_reason: string | null;
    /** Débit maximum hors de la maison, en bit/s. */
    max_bitrate: number;
    /** Appareils connectés en même temps. */
    max_sessions: number;
    expires_at: string | null;
    disabled: boolean;
    state: ShareState;
    last_activity: string | null;
    created_at: string;
}

/**
 * Liste de titres réutilisable (« Dessins animés ») : on la modifie une fois,
 * tous les invités abonnés suivent.
 */
export interface TitleList {
    id: number;
    name: string;
    titles: ShareTitle[];
    /** Nombre d'invités abonnés. */
    guests: number;
}

export interface ShareLibrary {
    id: string;
    name: string;
    type: string;
}

export interface SharesOverview {
    public_url: string | null;
    jellyfin: {
        configured: boolean;
        reachable: boolean;
        version: string | null;
        error: string | null;
        /** false : aucun proxy déclaré dans Jellyfin, le plafond de débit est ignoré. */
        known_proxies: boolean | null;
    };
    libraries: ShareLibrary[];
    max_guests: number;
    defaults: { max_bitrate: number; max_sessions: number };
    items: GuestShare[];
    lists: TitleList[];
    max_lists: number;
}

export interface GuestShareInput {
    name?: string;
    scope?: ShareScope;
    libraries?: string[];
    /** Liste complète : elle remplace l'ancienne. */
    titles?: ShareTitle[];
    /** Identifiants des listes auxquelles l'invité est abonné (liste complète). */
    lists?: number[];
    max_bitrate?: number;
    max_sessions?: number;
    expires_at?: string | null;
    disabled?: boolean;
}

/**
 * Réponse d'une création ou d'une modification. `sync: "pending"` : Jellyfin n'a
 * pas tout appliqué (étiquettes), le serveur réessaie seul dans le quart d'heure.
 */
export type SyncedShare = GuestShare & { sync: "ok" | "pending" };

/** Ce que le serveur ne rend qu'une fois : à montrer tout de suite, jamais à stocker. */
export interface Invitation {
    password: string;
    invitation: string;
}

const SHARES_KEY = ["shares"] as const;

/** `enabled: false` : ne rien demander au serveur pour l'instant (fenêtre encore fermée, par exemple). */
export function useShares(enabled = true) {
    return useQuery<SharesOverview>({
        queryKey: SHARES_KEY,
        queryFn: () => apiFetch<SharesOverview>("/api/shares"),
        enabled,
    });
}

export function useSetPublicUrl() {
    const qc = useQueryClient();
    return useMutation<{ public_url: string | null }, Error, string | null>({
        mutationFn: (url) => apiFetch("/api/shares/public-url", { method: "PUT", body: JSON.stringify({ url }) }),
        onSuccess: () => qc.invalidateQueries({ queryKey: SHARES_KEY }),
    });
}

export function useTestPublicUrl() {
    return useMutation<{ ok: boolean; message: string }, Error, void>({
        mutationFn: () => apiFetch("/api/shares/public-url/test", { method: "POST" }),
    });
}

export function useCreateShare() {
    const qc = useQueryClient();
    return useMutation<Invitation & { share: SyncedShare }, Error, GuestShareInput>({
        mutationFn: (body) => apiFetch("/api/shares", { method: "POST", body: JSON.stringify(body) }),
        onSuccess: () => qc.invalidateQueries({ queryKey: SHARES_KEY }),
    });
}

export function useUpdateShare() {
    const qc = useQueryClient();
    return useMutation<SyncedShare, Error, { id: number } & GuestShareInput>({
        mutationFn: ({ id, ...body }) => apiFetch(`/api/shares/${id}`, { method: "PATCH", body: JSON.stringify(body) }),
        onSuccess: () => qc.invalidateQueries({ queryKey: SHARES_KEY }),
    });
}

export function useResetSharePassword() {
    return useMutation<Invitation, Error, number>({
        mutationFn: (id) => apiFetch(`/api/shares/${id}/password`, { method: "POST" }),
    });
}

export function useDeleteShare() {
    const qc = useQueryClient();
    return useMutation<{ status: string }, Error, number>({
        mutationFn: (id) => apiFetch(`/api/shares/${id}`, { method: "DELETE" }),
        onSuccess: () => qc.invalidateQueries({ queryKey: SHARES_KEY }),
    });
}

// ── Listes de titres réutilisables ──────────────────────────────

export function useCreateTitleList() {
    const qc = useQueryClient();
    return useMutation<TitleList, Error, { name: string }>({
        mutationFn: (body) => apiFetch("/api/shares/lists", { method: "POST", body: JSON.stringify(body) }),
        onSuccess: () => qc.invalidateQueries({ queryKey: SHARES_KEY }),
    });
}

/** Renommer une liste ou remplacer ses titres. `sync: "pending"` : Jellyfin n'a pas tout appliqué aux abonnés. */
export function useUpdateTitleList() {
    const qc = useQueryClient();
    return useMutation<TitleList & { sync: "ok" | "pending" }, Error, { id: number; name?: string; titles?: ShareTitle[] }>({
        mutationFn: ({ id, ...body }) => apiFetch(`/api/shares/lists/${id}`, { method: "PATCH", body: JSON.stringify(body) }),
        onSuccess: () => qc.invalidateQueries({ queryKey: SHARES_KEY }),
    });
}

export function useDeleteTitleList() {
    const qc = useQueryClient();
    return useMutation<{ status: string }, Error, number>({
        mutationFn: (id) => apiFetch(`/api/shares/lists/${id}`, { method: "DELETE" }),
        onSuccess: () => qc.invalidateQueries({ queryKey: SHARES_KEY }),
    });
}
