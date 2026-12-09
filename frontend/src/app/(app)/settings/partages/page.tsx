"use client";

/**
 * Paramètres → Partages (ADR-024).
 * ----------------------------------------------------------------
 * Inviter un proche à regarder la médiathèque depuis chez lui. ArrMada crée
 * pour lui un compte Jellyfin aux droits verrouillés ; l'invité utilise
 * l'appli Jellyfin officielle. ArrMada lui-même reste sur le réseau de la
 * maison : seul Jellyfin est publié sur Internet, par le propriétaire.
 *
 * Analogie infra : cette page est la console de provisioning des comptes ;
 * le service exposé, c'est Jellyfin, derrière son reverse proxy.
 */
import { useState, type FormEvent } from "react";
import { CheckCircle2, Copy, Info, KeyRound, Loader2, Pause, Pencil, Play, Plus, Share2, Trash2, TriangleAlert } from "lucide-react";
import { toast } from "sonner";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Dialog, DialogContent, DialogDescription, DialogHeader, DialogTitle } from "@/components/ui/dialog";
import { Panel } from "@/components/shared/panel";
import { ConfirmDialog } from "@/components/shared/confirm-dialog";
import { ErrorState } from "@/components/shared/empty-state";
import { TableSkeleton } from "@/components/shared/loading-skeleton";
import { FormField } from "@/components/settings/form-field";
import { copyText } from "@/components/media-detail/labels";
import {
    useCreateShare,
    useDeleteShare,
    useResetSharePassword,
    useSetPublicUrl,
    useShares,
    useTestPublicUrl,
    useUpdateShare,
    type GuestShare,
    type GuestShareInput,
    type Invitation,
    type ShareLibrary,
    type ShareState,
    type SharesOverview,
} from "@/hooks/use-shares";
import { cn } from "@/lib/utils";

const DOC_URL = "https://github.com/tcastel94/arrmada/blob/main/docs/partage-invites.md";

/** Débits proposés (Mb/s). 8 suffit pour du 1080p ; 20 pour une très bonne fibre. */
const BITRATES = [2, 4, 8, 12, 20];
const SESSIONS = [1, 2, 3, 4, 5, 6];

const STATE_LABEL: Record<ShareState, string> = {
    active: "Actif",
    suspended: "Suspendu",
    expired: "Expiré",
    locked: "Bloqué dans Jellyfin",
    missing: "Introuvable dans Jellyfin",
    unknown: "État inconnu",
};
const STATE_TONE: Record<ShareState, string> = {
    active: "bg-success/15 text-success",
    suspended: "bg-white/10 text-muted-foreground",
    expired: "bg-warning/15 text-warning",
    locked: "bg-warning/15 text-warning",
    missing: "bg-destructive/15 text-destructive",
    unknown: "bg-white/10 text-muted-foreground",
};

const selectClass =
    "h-10 w-full rounded-xl border border-white/10 bg-white/[0.04] px-3 text-sm outline-none focus-visible:ring-2 focus-visible:ring-ring";

/**
 * Jour (AAAA-MM-JJ) d'une date, dans le fuseau du navigateur. On ne coupe pas
 * la chaîne ISO : elle est en UTC, et « 23:59 à New York » y tombe le lendemain.
 */
function localDay(iso: string): string {
    const d = new Date(iso);
    const pad = (n: number) => String(n).padStart(2, "0");
    return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`;
}

function formatDate(iso: string | null): string {
    return iso ? new Date(iso).toLocaleDateString("fr-FR", { day: "numeric", month: "long", year: "numeric" }) : "";
}

/** « Films, Séries » ou « Toute la médiathèque » ; une bibliothèque disparue de Jellyfin n'est plus listée. */
function librariesLabel(share: GuestShare, libraries: ShareLibrary[]): string {
    if (share.libraries.length === 0) return "Toute la médiathèque";
    const names = share.libraries.map((id) => libraries.find((l) => l.id === id)?.name).filter(Boolean);
    return names.length ? names.join(", ") : "Aucune bibliothèque (retirée de Jellyfin)";
}

/** Encadré d'information ou d'avertissement. */
function Notice({ tone, children, testId }: { tone: "info" | "warning" | "error"; children: React.ReactNode; testId?: string }) {
    const Icon = tone === "info" ? Info : TriangleAlert;
    return (
        <div
            data-testid={testId}
            role={tone === "error" ? "alert" : undefined}
            className={cn(
                "flex gap-2.5 rounded-xl border px-3.5 py-3 text-xs leading-relaxed",
                tone === "info" && "border-white/10 bg-white/[0.03] text-muted-foreground",
                tone === "warning" && "border-warning/30 bg-warning/10 text-warning",
                tone === "error" && "border-destructive/30 bg-destructive/10 text-destructive",
            )}
        >
            <Icon className="mt-0.5 h-3.5 w-3.5 shrink-0" />
            <div>{children}</div>
        </div>
    );
}

/** Adresse de Jellyfin depuis Internet : saisie, enregistrement, test. */
function PublicUrlPanel({ publicUrl }: { publicUrl: string | null }) {
    const save = useSetPublicUrl();
    const test = useTestPublicUrl();
    const [value, setValue] = useState(publicUrl ?? "");
    const [error, setError] = useState<string | null>(null);

    const submit = (e: FormEvent) => {
        e.preventDefault();
        setError(null);
        test.reset();
        save.mutate(value.trim() || null, {
            onSuccess: (r) => {
                setValue(r.public_url ?? "");
                toast.success(r.public_url ? "Adresse enregistrée" : "Adresse effacée");
            },
            onError: (err) => setError(err.message),
        });
    };

    return (
        <Panel title="Adresse depuis Internet" bodyClassName="space-y-4">
            <form onSubmit={submit} className="flex flex-col gap-3 sm:flex-row sm:items-end">
                <FormField
                    id="public-url"
                    label="Adresse de Jellyfin depuis Internet"
                    error={error}
                    hint="Celle que tes invités saisiront dans l'appli Jellyfin. Elle doit commencer par https://"
                    className="flex-1"
                >
                    <Input id="public-url" value={value} onChange={(e) => setValue(e.target.value)} placeholder="https://films.exemple.fr" spellCheck={false} />
                </FormField>
                <div className="flex gap-2 sm:pb-[22px]">
                    <Button type="submit" disabled={save.isPending || value.trim() === (publicUrl ?? "")}>
                        {save.isPending ? <Loader2 className="animate-spin" /> : null}
                        Enregistrer
                    </Button>
                    <Button type="button" variant="tinted" disabled={!publicUrl || test.isPending} onClick={() => test.mutate()}>
                        {test.isPending ? <Loader2 className="animate-spin" /> : null}
                        Tester
                    </Button>
                </div>
            </form>
            {test.data &&
                (test.data.ok ? (
                    <p className="flex items-center gap-1.5 text-xs text-success">
                        <CheckCircle2 className="h-3.5 w-3.5" />
                        {test.data.message}
                    </p>
                ) : (
                    <Notice tone="warning">{test.data.message}</Notice>
                ))}
            {!publicUrl && (
                <div data-testid="public-url-guide" className="space-y-1.5 text-xs leading-relaxed text-muted-foreground">
                    <p className="font-semibold text-foreground">Avant d&apos;inviter quelqu&apos;un, Jellyfin doit être joignable depuis Internet :</p>
                    <ol className="list-decimal space-y-1 pl-4">
                        <li>
                            Publie Jellyfin en HTTPS derrière un reverse proxy (le « concierge » qui reçoit les visiteurs à la porte et les
                            conduit au bon service).
                        </li>
                        <li>
                            Ne publie que Jellyfin : n&apos;ouvre jamais le port d&apos;ArrMada sur Internet, il donne accès à toute ton
                            installation.
                        </li>
                        <li>Saisis ici l&apos;adresse obtenue, puis clique sur Tester.</li>
                    </ol>
                    <a href={DOC_URL} target="_blank" rel="noreferrer" className="inline-block text-primary hover:underline">
                        Guide pas à pas : ouvrir Jellyfin sur Internet
                    </a>
                </div>
            )}
        </Panel>
    );
}

interface GuestFormValues {
    name: string;
    libraries: string[];
    max_bitrate: number;
    max_sessions: number;
    expires_at: string | null;
}

/** Formulaire commun (invitation, modification). */
function GuestForm({
    initial,
    libraries,
    submitLabel,
    pending,
    onSubmit,
}: {
    initial: GuestFormValues;
    libraries: ShareLibrary[];
    submitLabel: string;
    pending: boolean;
    onSubmit: (values: GuestFormValues) => void;
}) {
    const [name, setName] = useState(initial.name);
    const [all, setAll] = useState(initial.libraries.length === 0);
    // Une bibliothèque retirée de Jellyfin depuis n'est pas reproposée.
    const [picked, setPicked] = useState(initial.libraries.filter((id) => libraries.some((l) => l.id === id)));
    const [bitrate, setBitrate] = useState(initial.max_bitrate);
    const [sessions, setSessions] = useState(initial.max_sessions);
    const [until, setUntil] = useState(initial.expires_at ? localDay(initial.expires_at) : "");
    // Liste vide = « tout » côté serveur : on refuse donc ici « rien de coché ».
    const noLibrary = !all && picked.length === 0;
    const bitrates = BITRATES.includes(bitrate / 1_000_000) ? BITRATES : [...BITRATES, bitrate / 1_000_000].sort((a, b) => a - b);

    const submit = (e: FormEvent) => {
        e.preventDefault();
        if (!name.trim() || noLibrary) return;
        onSubmit({
            name: name.trim(),
            libraries: all ? [] : picked,
            max_bitrate: bitrate,
            max_sessions: sessions,
            // Accès jusqu'à la fin de la journée choisie (heure du navigateur)
            expires_at: until ? new Date(`${until}T23:59:59`).toISOString() : null,
        });
    };

    return (
        <form onSubmit={submit} className="space-y-4">
            <FormField id="share-name" label="Prénom">
                <Input id="share-name" value={name} maxLength={40} onChange={(e) => setName(e.target.value)} placeholder="Mamie" autoFocus />
            </FormField>

            <fieldset className="space-y-2">
                <legend className="mb-1.5 text-xs font-medium">Ce que l&apos;invité peut regarder</legend>
                <label className="flex items-center gap-2 text-sm">
                    <input type="checkbox" checked={all} onChange={(e) => setAll(e.target.checked)} className="h-4 w-4 accent-[#4A9EFF]" />
                    Toute la médiathèque
                </label>
                {!all &&
                    libraries.map((lib) => (
                        <label key={lib.id} className="ml-6 flex items-center gap-2 text-sm">
                            <input
                                type="checkbox"
                                checked={picked.includes(lib.id)}
                                onChange={(e) => setPicked((cur) => (e.target.checked ? [...cur, lib.id] : cur.filter((id) => id !== lib.id)))}
                                className="h-4 w-4 accent-[#4A9EFF]"
                            />
                            {lib.name}
                        </label>
                    ))}
                {noLibrary && (
                    <p className="text-xs text-destructive" role="alert">
                        Coche au moins une bibliothèque.
                    </p>
                )}
            </fieldset>

            <div className="grid gap-3 sm:grid-cols-2">
                <FormField id="share-bitrate" label="Débit maximum" hint="8 Mb/s : bonne image en 1080p sans saturer ta connexion.">
                    <select id="share-bitrate" value={bitrate} onChange={(e) => setBitrate(Number(e.target.value))} className={selectClass}>
                        {bitrates.map((mb) => (
                            <option key={mb} value={mb * 1_000_000}>
                                {mb} Mb/s
                            </option>
                        ))}
                    </select>
                </FormField>
                <FormField id="share-sessions" label="Appareils connectés en même temps" hint="Par exemple sa TV et son téléphone.">
                    <select id="share-sessions" value={sessions} onChange={(e) => setSessions(Number(e.target.value))} className={selectClass}>
                        {SESSIONS.map((n) => (
                            <option key={n} value={n}>
                                {n}
                            </option>
                        ))}
                    </select>
                </FormField>
            </div>

            <FormField id="share-until" label="Fin de l'accès (facultatif)" hint="Passé cette date, le compte est coupé tout seul.">
                <Input id="share-until" type="date" value={until} onChange={(e) => setUntil(e.target.value)} />
            </FormField>

            <div className="flex justify-end">
                <Button type="submit" disabled={pending || !name.trim() || noLibrary}>
                    {pending ? <Loader2 className="animate-spin" /> : null}
                    {submitLabel}
                </Button>
            </div>
        </form>
    );
}

/** Le texte à envoyer à l'invité : affiché une seule fois. */
function InvitationDialog({ invitation, onClose }: { invitation: Invitation | null; onClose: () => void }) {
    return (
        <Dialog open={invitation !== null} onOpenChange={(open) => !open && onClose()}>
            <DialogContent>
                <DialogHeader>
                    <DialogTitle>À envoyer à ton invité</DialogTitle>
                    <DialogDescription>Par SMS ou messagerie : tout ce qu&apos;il lui faut pour se connecter.</DialogDescription>
                </DialogHeader>
                {invitation && (
                    <div className="space-y-4">
                        <pre data-testid="invitation" className="whitespace-pre-wrap rounded-xl border border-white/10 bg-white/[0.04] p-3.5 font-sans text-sm leading-relaxed">
                            {invitation.invitation}
                        </pre>
                        <Notice tone="warning">Ce mot de passe ne sera plus affiché. Si tu le perds, génère-en un nouveau.</Notice>
                        <div className="flex justify-end gap-2">
                            <Button
                                variant="tinted"
                                onClick={async () =>
                                    (await copyText(invitation.invitation)) ? toast.success("Texte copié") : toast.error("Copie impossible : sélectionne le texte à la main")
                                }
                            >
                                <Copy />
                                Copier
                            </Button>
                            <Button onClick={onClose}>J&apos;ai noté</Button>
                        </div>
                    </div>
                )}
            </DialogContent>
        </Dialog>
    );
}

/** Pourquoi on ne peut pas inviter pour l'instant (ou null si on peut). */
function inviteBlocker(data: SharesOverview): string | null {
    if (!data.jellyfin.configured || !data.jellyfin.reachable) return "Jellyfin doit répondre pour créer un invité.";
    if (!data.public_url) return "Renseigne d'abord l'adresse de Jellyfin depuis Internet.";
    if (data.items.length >= data.max_guests) return `${data.max_guests} invités au plus : supprime-en un pour en ajouter.`;
    return null;
}

export default function SharesPage() {
    const { data, isLoading, isError, error, refetch } = useShares();
    const create = useCreateShare();
    const update = useUpdateShare();
    const resetPassword = useResetSharePassword();
    const del = useDeleteShare();
    const [adding, setAdding] = useState(false);
    const [editing, setEditing] = useState<GuestShare | null>(null);
    const [deleting, setDeleting] = useState<GuestShare | null>(null);
    const [renewing, setRenewing] = useState<GuestShare | null>(null);
    const [invitation, setInvitation] = useState<Invitation | null>(null);

    if (isLoading) return <TableSkeleton rows={4} />;
    if (isError || !data) return <ErrorState error={error} onRetry={() => refetch()} />;

    const blocker = inviteBlocker(data);
    // Un compte bloqué par Jellyfin se débloque en réappliquant ses droits (disabled: false).
    const toggle = (share: GuestShare) => {
        const reopen = share.disabled || share.state === "locked";
        update.mutate(
            { id: share.id, disabled: !reopen },
            {
                onSuccess: () => toast.success(reopen ? `${share.name} peut de nouveau se connecter` : `${share.name} est suspendu`),
                onError: (e) => toast.error("Modification impossible", { description: e.message }),
            },
        );
    };

    return (
        <div className="space-y-6">
            {data.jellyfin.error && <Notice tone="error">{data.jellyfin.error}</Notice>}

            <PublicUrlPanel key={data.public_url ?? ""} publicUrl={data.public_url} />

            <Panel
                title="Invités"
                icon={Share2}
                action={
                    <Button size="sm" onClick={() => setAdding(true)} disabled={blocker !== null}>
                        <Plus />
                        Inviter quelqu&apos;un
                    </Button>
                }
                bodyClassName="space-y-4"
            >
                <p className="text-xs leading-relaxed text-muted-foreground">
                    Chaque invité reçoit un compte Jellyfin à lui : il installe l&apos;appli Jellyfin sur sa TV ou son téléphone et regarde depuis
                    chez lui. Il ne peut ni télécharger, ni supprimer, ni rien régler, et il n&apos;a aucun accès à ArrMada.
                </p>
                {blocker && (
                    <p data-testid="invite-blocked" className="text-xs text-warning">
                        {blocker}
                    </p>
                )}
                {data.jellyfin.known_proxies === false ? (
                    <Notice tone="warning" testId="bitrate-notice">
                        Aucun proxy connu n&apos;est déclaré dans Jellyfin : le plafond de débit n&apos;est pas appliqué pour l&apos;instant. Déclare ton
                        reverse proxy dans Jellyfin › Réseau › Proxys connus.
                    </Notice>
                ) : (
                    <Notice tone="info" testId="bitrate-notice">
                        Le plafond de débit ne s&apos;applique qu&apos;aux connexions que Jellyfin reconnaît comme extérieures : déclare ton reverse proxy
                        dans Jellyfin › Réseau › Proxys connus. Au-delà du plafond, le serveur convertit la vidéo : sans carte graphique, une seule
                        lecture d&apos;invité peut le charger.
                    </Notice>
                )}

                {data.items.length === 0 ? (
                    <p className="py-6 text-center text-sm text-muted-foreground">Aucun invité pour l&apos;instant.</p>
                ) : (
                    <ul className="divide-y divide-white/[0.05]">
                        {data.items.map((share) => (
                            <li key={share.id} data-testid={`guest-${share.id}`} className="flex flex-wrap items-center gap-x-3 gap-y-2 py-3">
                                <div className="min-w-0 flex-1 basis-56">
                                    <p className="flex flex-wrap items-center gap-2 text-sm font-semibold">
                                        <span className="truncate">{share.name}</span>
                                        <span className={cn("rounded-full px-2 py-0.5 text-[11px] font-medium", STATE_TONE[share.state])}>
                                            {STATE_LABEL[share.state]}
                                        </span>
                                    </p>
                                    <p className="text-xs text-muted-foreground">
                                        {librariesLabel(share, data.libraries)} · {share.max_bitrate / 1_000_000} Mb/s · {share.max_sessions}{" "}
                                        {share.max_sessions > 1 ? "appareils" : "appareil"}
                                    </p>
                                    <p className="text-[11px] text-muted-foreground">
                                        Identifiant : {share.username}
                                        {share.expires_at && ` · ${share.state === "expired" ? "accès terminé le" : "jusqu'au"} ${formatDate(share.expires_at)}`}
                                        {share.last_activity && ` · vu le ${formatDate(share.last_activity)}`}
                                    </p>
                                    {share.state === "locked" && (
                                        <p className="text-[11px] text-warning">
                                            Trop de mots de passe faux : Jellyfin a bloqué ce compte. Débloque-le, et génère un nouveau mot de passe si
                                            ton invité a perdu le sien.
                                        </p>
                                    )}
                                </div>
                                <div className="flex shrink-0 items-center">
                                    {share.state !== "missing" && (
                                        <>
                                            <Button variant="ghost" size="sm" onClick={() => setEditing(share)} aria-label={`Modifier ${share.name}`}>
                                                <Pencil />
                                            </Button>
                                            <Button
                                                variant="ghost"
                                                size="sm"
                                                onClick={() => toggle(share)}
                                                disabled={update.isPending}
                                                aria-label={`${share.state === "locked" ? "Débloquer" : share.disabled ? "Réactiver" : "Suspendre"} ${share.name}`}
                                            >
                                                {share.disabled || share.state === "locked" ? <Play /> : <Pause />}
                                            </Button>
                                            <Button variant="ghost" size="sm" onClick={() => setRenewing(share)} aria-label={`Nouveau mot de passe pour ${share.name}`}>
                                                <KeyRound />
                                            </Button>
                                        </>
                                    )}
                                    <Button variant="ghost" size="sm" onClick={() => setDeleting(share)} aria-label={`Supprimer ${share.name}`}>
                                        <Trash2 />
                                    </Button>
                                </div>
                            </li>
                        ))}
                    </ul>
                )}
            </Panel>

            <p className="px-1 text-[11px] leading-relaxed text-muted-foreground">
                Partage réservé à tes proches : diffuser des œuvres protégées hors du foyer n&apos;est pas couvert par la copie privée.
            </p>

            <Dialog open={adding} onOpenChange={setAdding}>
                <DialogContent>
                    <DialogHeader>
                        <DialogTitle>Inviter quelqu&apos;un</DialogTitle>
                        <DialogDescription>ArrMada crée son compte Jellyfin et te donne le texte à lui envoyer.</DialogDescription>
                    </DialogHeader>
                    <GuestForm
                        initial={{ name: "", libraries: [], max_bitrate: data.defaults.max_bitrate, max_sessions: data.defaults.max_sessions, expires_at: null }}
                        libraries={data.libraries}
                        submitLabel="Inviter"
                        pending={create.isPending}
                        onSubmit={(values) =>
                            create.mutate(values, {
                                onSuccess: (r) => {
                                    setAdding(false);
                                    setInvitation({ password: r.password, invitation: r.invitation });
                                },
                                onError: (e) => toast.error("Invitation impossible", { description: e.message }),
                            })
                        }
                    />
                </DialogContent>
            </Dialog>

            <Dialog open={editing !== null} onOpenChange={(open) => !open && setEditing(null)}>
                <DialogContent>
                    <DialogHeader>
                        <DialogTitle>Modifier l&apos;invité</DialogTitle>
                        <DialogDescription>Son identifiant et son mot de passe ne changent pas.</DialogDescription>
                    </DialogHeader>
                    {editing && (
                        <GuestForm
                            key={editing.id}
                            initial={editing}
                            libraries={data.libraries}
                            submitLabel="Enregistrer"
                            pending={update.isPending}
                            onSubmit={(values: GuestShareInput) =>
                                update.mutate(
                                    { id: editing.id, ...values },
                                    {
                                        onSuccess: () => {
                                            toast.success("Invité enregistré");
                                            setEditing(null);
                                        },
                                        onError: (e) => toast.error("Enregistrement impossible", { description: e.message }),
                                    },
                                )
                            }
                        />
                    )}
                </DialogContent>
            </Dialog>

            <InvitationDialog invitation={invitation} onClose={() => setInvitation(null)} />

            <ConfirmDialog
                open={renewing !== null}
                onOpenChange={(open) => !open && setRenewing(null)}
                title={`Nouveau mot de passe pour « ${renewing?.name ?? ""} » ?`}
                description="L'ancien ne marchera plus : il faudra lui envoyer le nouveau."
                confirmLabel="Générer"
                onConfirm={() =>
                    renewing
                        ? resetPassword.mutateAsync(renewing.id).then(
                              (r) => {
                                  setRenewing(null);
                                  setInvitation(r);
                              },
                              (e: Error) => toast.error("Mot de passe inchangé", { description: e.message }),
                          )
                        : undefined
                }
            />

            <ConfirmDialog
                open={deleting !== null}
                onOpenChange={(open) => !open && setDeleting(null)}
                title={`Supprimer « ${deleting?.name ?? ""} » ?`}
                description="Son compte Jellyfin est supprimé : il ne pourra plus se connecter."
                destructive
                confirmLabel="Supprimer"
                onConfirm={() =>
                    deleting
                        ? del.mutateAsync(deleting.id).then(
                              () => {
                                  toast.success("Invité supprimé");
                                  setDeleting(null);
                              },
                              (e: Error) => toast.error("Suppression impossible", { description: e.message }),
                          )
                        : undefined
                }
            />
        </div>
    );
}
