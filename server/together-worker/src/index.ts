/**
 * Moodify Together relay — Cloudflare Worker entry point.
 *
 * Implements the Together online protocol used by the Android and
 * desktop Moodify clients:
 *   POST /v1/together/sessions            create a room (Bearer token)
 *   POST /v1/together/sessions/resolve    look up a room by join code
 *   POST /v1/together/sessions/:id/end    end a room (Bearer hostKey)
 *   GET  /v1/together/sessions/:id/ws     room WebSocket (see room.ts)
 *
 * One Durable Object per room plus a single registry object mapping
 * join codes to sessions. Rooms use WebSocket hibernation so idle
 * rooms cost (nearly) nothing on the Workers Free plan.
 */

export { TogetherRoom } from "./room.js";
export { TogetherRegistry } from "./registry.js";

export interface Env {
    ROOM: DurableObjectNamespace;
    REGISTRY: DurableObjectNamespace;
    /** Optional shared secret: when set, REST calls must present it. */
    TOGETHER_BEARER_SECRET?: string;
}

const CODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789";

function json(body: unknown, status = 200): Response {
    return new Response(JSON.stringify(body), {
        status,
        headers: { "content-type": "application/json" },
    });
}

function errorJson(error: string, status: number): Response {
    return json({ ok: false, error, code: String(status) }, status);
}

function randomCode(length = 6): string {
    const bytes = new Uint8Array(length);
    crypto.getRandomValues(bytes);
    let out = "";
    for (const b of bytes) out += CODE_ALPHABET[b % CODE_ALPHABET.length];
    return out;
}

function bearerToken(request: Request): string | null {
    const header = request.headers.get("Authorization") ?? "";
    const match = /^Bearer\s+(.+)$/i.exec(header.trim());
    return match ? match[1].trim() : null;
}

function authorized(request: Request, env: Env): boolean {
    const token = bearerToken(request);
    if (!token) return false;
    const secret = env.TOGETHER_BEARER_SECRET?.trim();
    if (secret) return token === secret;
    return token.length > 0;
}

function wsUrlFor(request: Request, sessionId: string): string {
    const url = new URL(request.url);
    const proto = url.protocol === "http:" ? "ws:" : "wss:";
    return `${proto}//${url.host}/v1/together/sessions/${sessionId}/ws`;
}

async function registryStub(env: Env): Promise<DurableObjectStub> {
    const id = env.REGISTRY.idFromName("registry");
    return env.REGISTRY.get(id);
}

export default {
    async fetch(request: Request, env: Env): Promise<Response> {
        const url = new URL(request.url);
        const path = url.pathname;

        if (request.method === "GET" && (path === "/" || path === "/health")) {
            return json({ ok: true, service: "moodify-together" });
        }

        // Listen Along landing page: Discord presence buttons (and
        // browsers generally) land here; the page deep-links into the
        // Moodify app at moodify://together?code=XXXXXX and falls back
        // to showing the code. With assetlinks.json verified below,
        // Android App Links opens the app directly from this URL.
        if (request.method === "GET" && path === "/join") {
            const raw = (url.searchParams.get("code") ?? "").trim().toUpperCase();
            if (!/^[A-Z0-9]{6}$/.test(raw)) {
                return new Response("Invalid or missing join code.", { status: 400 });
            }
            const deepLink = `moodify://together?code=${raw}`;
            const html = `<!doctype html>
<html lang="en"><head><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>Join Moodify Together room ${raw}</title></head>
<body style="font-family:system-ui,sans-serif;background:#0b0b0e;color:#f2f2f5;display:flex;min-height:100vh;margin:0;align-items:center;justify-content:center">
<main style="max-width:480px;padding:24px;text-align:center">
<h1>Join Moodify Together room</h1>
<p>Room code <strong>${raw}</strong></p>
<p><a id="join" href="${deepLink}" style="display:inline-block;background:#fa2d48;color:#fff;padding:14px 28px;border-radius:999px;text-decoration:none;font-weight:600">Open Moodify and join</a></p>
<p style="color:#b9b9c4">If nothing happens, open Moodify and enter code <strong>${raw}</strong> under Together.</p>
<script>setTimeout(function(){window.location.href=${JSON.stringify(deepLink)};},400);</script>
</main></body></html>`;
            return new Response(html, {
                headers: { "content-type": "text/html; charset=utf-8" },
            });
        }

        if (request.method === "GET" && path === "/.well-known/assetlinks.json") {
            return json([
                {
                    relation: ["delegate_permission/common.handle_all_urls"],
                    target: {
                        namespace: "android_app",
                        package_name: "com.moodify.player",
                        sha256_cert_fingerprints: [
                            "EC:D3:AE:21:97:E8:BF:7A:DE:2C:39:44:82:56:0C:E3:84:82:50:CE:38:CC:05:22:D6:24:55:6B:3B:05:BE:EA:DC:FC:51:51",
                        ],
                    },
                },
            ]);
        }

        const isCreate = request.method === "POST" && path === "/v1/together/sessions";
        const isResolve =
            request.method === "POST" && path === "/v1/together/sessions/resolve";
        const endMatch =
            request.method === "POST"
                ? /^\/v1\/together\/sessions\/([^/]+)\/end$/.exec(path)
                : null;
        const wsMatch = /^\/v1\/together\/sessions\/([^/]+)\/ws$/.exec(path);

        if (isCreate) {
            if (!authorized(request, env)) return errorJson("Unauthorized", 401);
            let body: any;
            try {
                body = await request.json();
            } catch {
                return errorJson("Bad request", 400);
            }
            const hostDisplayName = String(body?.hostDisplayName ?? "").trim() || "Host";
            const settings = {
                allowGuestsToAddTracks: body?.settings?.allowGuestsToAddTracks !== false,
                allowGuestsToControlPlayback:
                    body?.settings?.allowGuestsToControlPlayback === true,
                requireHostApprovalToJoin:
                    body?.settings?.requireHostApprovalToJoin === true,
            };
            const ip = request.headers.get("cf-connecting-ip") ?? "unknown";
            const registry = await registryStub(env);

            for (let attempt = 0; attempt < 5; attempt++) {
                const meta = {
                    sessionId: crypto.randomUUID(),
                    code: randomCode(),
                    hostKey: crypto.randomUUID(),
                    guestKey: crypto.randomUUID(),
                    hostDisplayName,
                    settings,
                    createdAt: Date.now(),
                };
                const created = await registry.fetch(
                    new Request("https://registry/create", {
                        method: "POST",
                        headers: { "content-type": "application/json" },
                        body: JSON.stringify({ meta, ip }),
                    }),
                );
                if (created.status === 429) {
                    return errorJson("Too many requests, please try again later", 429);
                }
                if (!created.ok) continue; // code collision: retry with a fresh code

                const roomId = env.ROOM.idFromName(meta.sessionId);
                const room = env.ROOM.get(roomId);
                await room.fetch(
                    new Request("https://room/init", {
                        method: "POST",
                        headers: { "content-type": "application/json" },
                        body: JSON.stringify(meta),
                    }),
                );
                return json(
                    {
                        sessionId: meta.sessionId,
                        code: meta.code,
                        hostKey: meta.hostKey,
                        guestKey: meta.guestKey,
                        wsUrl: wsUrlFor(request, meta.sessionId),
                        settings: meta.settings,
                    },
                    201,
                );
            }
            return errorJson("Could not allocate a session code", 500);
        }

        if (isResolve) {
            if (!authorized(request, env)) return errorJson("Unauthorized", 401);
            let body: any;
            try {
                body = await request.json();
            } catch {
                return errorJson("Bad request", 400);
            }
            const code = String(body?.code ?? "").trim().toUpperCase();
            if (!code) return errorJson("Bad request", 400);
            const registry = await registryStub(env);
            const found = await registry.fetch(
                new Request("https://registry/resolve", {
                    method: "POST",
                    headers: { "content-type": "application/json" },
                    body: JSON.stringify({ code }),
                }),
            );
            if (!found.ok) return errorJson("Session not found", 404);
            const meta = await found.json<any>();
            return json({
                sessionId: meta.sessionId,
                guestKey: meta.guestKey,
                wsUrl: wsUrlFor(request, meta.sessionId),
                settings: meta.settings,
            });
        }

        if (endMatch) {
            const sessionId = decodeURIComponent(endMatch[1]);
            const token = bearerToken(request);
            const registry = await registryStub(env);
            const metaResp = await registry.fetch(
                new Request(`https://registry/meta/${encodeURIComponent(sessionId)}`),
            );
            if (!metaResp.ok) return errorJson("Session not found", 404);
            const meta = await metaResp.json<any>();
            if (!token || token !== meta.hostKey) return errorJson("Forbidden", 403);

            const roomId = env.ROOM.idFromName(sessionId);
            const room = env.ROOM.get(roomId);
            await room.fetch(new Request("https://room/end", { method: "POST" }));
            await registry.fetch(
                new Request("https://registry/delete", {
                    method: "POST",
                    headers: { "content-type": "application/json" },
                    body: JSON.stringify({ sessionId }),
                }),
            );
            return json({ ok: true });
        }

        if (wsMatch && request.headers.get("Upgrade")?.toLowerCase() === "websocket") {
            const sessionId = decodeURIComponent(wsMatch[1]);
            const registry = await registryStub(env);
            const metaResp = await registry.fetch(
                new Request(`https://registry/meta/${encodeURIComponent(sessionId)}`),
            );
            if (!metaResp.ok) {
                return new Response("Session not found", { status: 404 });
            }
            const meta = await metaResp.json<any>();
            const roomId = env.ROOM.idFromName(sessionId);
            const room = env.ROOM.get(roomId);
            const roomRequest = new Request(request.url, {
                method: request.method,
                headers: request.headers,
            });
            // Hand the room its metadata on the upgrade so a cold
            // (hibernated/new) object can initialize itself.
            const headers = new Headers(roomRequest.headers);
            headers.set("x-together-meta", JSON.stringify(meta));
            const initRequest = new Request(request.url, { headers });
            return room.fetch(initRequest);
        }

        return errorJson("Not found", 404);
    },
};
