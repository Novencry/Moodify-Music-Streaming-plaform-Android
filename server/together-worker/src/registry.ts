/**
 * Session registry: maps 6-character join codes and session ids to
 * room metadata, and rate-limits session creation. A single Durable
 * Object serializes all creates/resolves.
 */

import type { Env } from "./index.js";

interface RoomMeta {
    sessionId: string;
    code: string;
    hostKey: string;
    guestKey: string;
    hostDisplayName: string;
    settings: {
        allowGuestsToAddTracks: boolean;
        allowGuestsToControlPlayback: boolean;
        requireHostApprovalToJoin: boolean;
    };
    createdAt: number;
}

const IP_CREATE_LIMIT_PER_MINUTE = 20;
const GLOBAL_CREATE_LIMIT_PER_MINUTE = 120;

export class TogetherRegistry implements DurableObject {
    constructor(
        private readonly ctx: DurableObjectState,
        private readonly env: Env,
    ) {}

    private async metaByKey(key: string): Promise<RoomMeta | null> {
        const raw = await this.ctx.storage.get<string>(key);
        return raw ? (JSON.parse(raw) as RoomMeta) : null;
    }

    private async checkRateLimit(ip: string): Promise<boolean> {
        const window = Math.floor(Date.now() / 60_000);
        const ipKey = `rl:ip:${ip}:${window}`;
        const globalKey = `rl:global:${window}`;
        const ipCount = ((await this.ctx.storage.get<number>(ipKey)) ?? 0) + 1;
        const globalCount = ((await this.ctx.storage.get<number>(globalKey)) ?? 0) + 1;
        await this.ctx.storage.put(ipKey, ipCount);
        await this.ctx.storage.put(globalKey, globalCount);
        return (
            ipCount <= IP_CREATE_LIMIT_PER_MINUTE &&
            globalCount <= GLOBAL_CREATE_LIMIT_PER_MINUTE
        );
    }

    async fetch(request: Request): Promise<Response> {
        const url = new URL(request.url);

        if (request.method === "POST" && url.pathname === "/create") {
            const body = (await request.json()) as { meta: RoomMeta; ip: string };
            const { meta, ip } = body;
            if (!(await this.checkRateLimit(ip))) {
                return Response.json({ error: "rate limited" }, { status: 429 });
            }
            if (await this.metaByKey(`code:${meta.code}`)) {
                return Response.json({ error: "code taken" }, { status: 409 });
            }
            const raw = JSON.stringify(meta);
            await this.ctx.storage.put(`code:${meta.code}`, raw);
            await this.ctx.storage.put(`session:${meta.sessionId}`, raw);
            return Response.json({ ok: true }, { status: 201 });
        }

        if (request.method === "POST" && url.pathname === "/resolve") {
            const body = (await request.json()) as { code: string };
            const meta = await this.metaByKey(`code:${body.code}`);
            if (!meta) return Response.json({ error: "not found" }, { status: 404 });
            return Response.json(meta);
        }

        if (request.method === "POST" && url.pathname === "/delete") {
            const body = (await request.json()) as { sessionId: string };
            const meta = await this.metaByKey(`session:${body.sessionId}`);
            if (meta) {
                await this.ctx.storage.delete(`code:${meta.code}`);
                await this.ctx.storage.delete(`session:${body.sessionId}`);
            }
            return Response.json({ ok: true });
        }

        const metaMatch = /^\/meta\/([^/]+)$/.exec(url.pathname);
        if (request.method === "GET" && metaMatch) {
            const meta = await this.metaByKey(
                `session:${decodeURIComponent(metaMatch[1])}`,
            );
            if (!meta) return Response.json({ error: "not found" }, { status: 404 });
            return Response.json(meta);
        }

        return new Response("Not found", { status: 404 });
    }
}
