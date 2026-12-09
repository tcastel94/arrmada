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
 * `missing` : compte supprimé à la main dans Jellyfin ; `unknown` : Jellyfin injoignable.
 */
export type ShareState = "active" | "suspended" | "expired" | "locked" | "missing" | "unknown";

export interface GuestShare {
    id: number;
    name: string;
    /** Identifiant de connexion dans Jellyfin (ne change pas quand on renomme). */
    username: string;
    /** Identifiants des bibliothèques visibles ; liste vide = toute la médiathèque. */
    libraries: string[];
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
}

export interface GuestShareInput {
    name?: string;
    libraries?: string[];
    max_bitrate?: number;
    max_sessions?: number;
    expires_at?: string | null;
    disabled?: boolean;
}

/** Ce que le serveur ne rend qu'une fois : à montrer tout de suite, jamais à stocker. */
export interface Invitation {
    password: string;
    invitation: string;
}

const SHARES_KEY = ["shares"] as const;

export function useShares() {
    return useQuery<SharesOverview>({
        queryKey: SHARES_KEY,
        queryFn: () => apiFetch<SharesOverview>("/api/shares"),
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
    return useMutation<Invitation & { share: GuestShare }, Error, GuestShareInput>({
        mutationFn: (body) => apiFetch("/api/shares", { method: "POST", body: JSON.stringify(body) }),
        onSuccess: () => qc.invalidateQueries({ queryKey: SHARES_KEY }),
    });
}

export function useUpdateShare() {
    const qc = useQueryClient();
    return useMutation<GuestShare, Error, { id: number } & GuestShareInput>({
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
