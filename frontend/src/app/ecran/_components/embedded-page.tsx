"use client";

// Rôle : page du réseau local ouverte par-dessus l'écran (plan de la maison,
// tableau de bord…, ADR-026). Chargée seulement quand on l'ouvre : une scène 3D
// ne doit pas occuper la tablette toute la journée.

import { useEffect, useState } from "react";
import { createPortal } from "react-dom";
import { LayoutDashboard, X } from "lucide-react";
import type { DecorPage } from "@/lib/screen-decor";
import { u } from "../_lib/units";

/** Sans toucher pendant ce temps, l'écran revient à la maison. */
const IDLE_MS = 120_000;

export function EmbeddedPage({ page }: { page: DecorPage }) {
    const [open, setOpen] = useState(false);
    // Dernier toucher signalé : relance le compte à rebours
    const [touchedAt, setTouchedAt] = useState(0);

    useEffect(() => {
        if (!open) return;
        const timer = setTimeout(() => setOpen(false), IDLE_MS);
        return () => clearTimeout(timer);
    }, [open, touchedAt]);

    // Les touchers dans un cadre n'arrivent pas jusqu'ici : la page les signale
    // elle-même. Seule l'origine de la page ouverte est écoutée.
    useEffect(() => {
        if (!open) return;
        const origin = new URL(page.url).origin;
        const listen = (event: MessageEvent) => {
            if (event.origin === origin && (event.data as { type?: unknown } | null)?.type === "arrmada:activity") setTouchedAt(Date.now());
        };
        window.addEventListener("message", listen);
        return () => window.removeEventListener("message", listen);
    }, [open, page.url]);

    return (
        <>
            <button
                type="button"
                onClick={() => setOpen(true)}
                // Tailles en unités du dessin : le bouton est posé sur le toit (OnRoof)
                className="pointer-events-auto inline-flex h-[64px] items-center gap-[10px] whitespace-nowrap rounded-full bg-[#4A9EFF] px-[26px] text-[27px] font-semibold text-[#06101f] shadow-[0_6px_24px_rgba(0,0,0,.45)] transition-transform active:scale-95"
            >
                <LayoutDashboard className="h-[30px] w-[30px]" />
                {page.name}
            </button>
            {open &&
                // Portail vers <body> : la page est décalée par l'anti-marquage
                createPortal(
                    <div role="dialog" aria-modal="true" aria-label={page.name} className="fixed inset-0 z-50 flex flex-col bg-[#0b1220] landscape:[--u:min(1vh,0.625vw)] portrait:[--u:min(0.625vh,1vw)]">
                        <div className="flex shrink-0 items-center justify-between text-slate-100" style={{ padding: `${u(1.2)} ${u(2.5)}` }}>
                            <p className="font-semibold" style={{ fontSize: u(2.6) }}>
                                {page.name}
                            </p>
                            <button
                                type="button"
                                onClick={() => setOpen(false)}
                                className="flex items-center rounded-full bg-white/10 font-semibold active:scale-95"
                                style={{ fontSize: u(2.2), gap: u(0.8), padding: `${u(1.2)} ${u(2.2)}` }}
                            >
                                <X style={{ width: u(2.8), height: u(2.8) }} />
                                Fermer
                            </button>
                        </div>
                        <iframe
                            title={page.name}
                            src={page.url}
                            // Isolée : ni navigation de l'écran, ni fenêtre, ni téléchargement
                            sandbox="allow-scripts allow-same-origin"
                            referrerPolicy="no-referrer"
                            className="min-h-0 w-full flex-1 border-0"
                        />
                    </div>,
                    document.body,
                )}
        </>
    );
}
