"use client";

// Rôle : la vraie maison, dessinée par une page du réseau local, à la place du
// dessin d'ArrMada (ADR-026). ArrMada ne connaît que son adresse : le dessin et
// ce qu'il montre restent sur la machine qui sert la page.
//
// La page s'annonce avec `postMessage({ type: "arrmada:scene-ready" })`. Tant
// qu'elle ne l'a pas fait (machine éteinte, page illisible), le dessin d'ArrMada
// reste affiché ; elle est rechargée de temps en temps, jusqu'à ce qu'elle réponde.

import { useEffect, useRef, useState, type ReactNode } from "react";
import { cn } from "@/lib/utils";
import { u } from "../_lib/units";

/** Une page muette est rechargée à ce rythme. */
const RETRY_MS = 120_000;

export function LocalScene({ url, ready, onReady }: { url: string; ready: boolean; onReady: (url: string) => void }) {
    const frame = useRef<HTMLIFrameElement>(null);
    const [attempt, setAttempt] = useState(0);

    useEffect(() => {
        const listen = (event: MessageEvent) => {
            // La page a pu changer d'origine en suivant un lien : seul le cadre d'ici compte
            if (event.source !== frame.current?.contentWindow || event.origin !== new URL(url).origin) return;
            if ((event.data as { type?: unknown } | null)?.type === "arrmada:scene-ready") onReady(url);
        };
        window.addEventListener("message", listen);
        return () => window.removeEventListener("message", listen);
    }, [url, onReady]);

    useEffect(() => {
        if (ready) return;
        const timer = setInterval(() => setAttempt((n) => n + 1), RETRY_MS);
        return () => clearInterval(timer);
    }, [ready]);

    return (
        <iframe
            key={attempt}
            ref={frame}
            title="La maison"
            src={url}
            // Isolée : ni navigation de l'écran, ni fenêtre, ni téléchargement
            sandbox="allow-scripts allow-same-origin"
            referrerPolicy="no-referrer"
            tabIndex={-1}
            aria-hidden="true"
            // Un simple dessin : les touchers restent à l'écran
            className={cn("pointer-events-none absolute inset-0 h-full w-full border-0 transition-opacity duration-700", ready ? "opacity-100" : "opacity-0")}
        />
    );
}

/** Pose un élément sur le toit de la maison : la page la dessine aux deux tiers de la largeur. */
export function OnLocalRoof({ wide, children }: { wide: boolean; children: ReactNode }) {
    return (
        <svg
            viewBox="0 0 400 76"
            className="pointer-events-none absolute -translate-x-1/2 -translate-y-1/2"
            style={{ left: "68%", top: "23%", width: u(wide ? 33 : 40), height: u(wide ? 6.3 : 7.6) }}
        >
            <foreignObject x={0} y={0} width={400} height={76}>
                <div className="flex h-full items-center justify-center">{children}</div>
            </foreignObject>
        </svg>
    );
}
