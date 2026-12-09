/**
 * One Together room per Durable Object.
 *
 * Mirrors the in-app LAN server (TogetherServer.kt) semantics for the
 * online protocol: the first frame on a socket must be a ClientHello;
 * the host (sessionKey == hostKey) is the playback authority whose
 * RoomStateMessage updates are rewritten with the server-side
 * participant list and broadcast (pending guests receive a sanitized
 * state); guest control/add-track requests are forwarded to the
 * authority; join approvals, kick/ban and host transfers are applied
 * by the room. WebSockets use hibernation (ctx.acceptWebSocket) so
 * idle rooms do not burn Workers Free duration allowance; room state
 * is persisted to DO storage on every mutation.
 */

import type { Env } from "./index.js";

interface RoomSettings {
    allowGuestsToAddTracks: boolean;
    allowGuestsToControlPlayback: boolean;
    requireHostApprovalToJoin: boolean;
}

interface RoomMeta {
    sessionId: string;
    code: string;
    hostKey: string;
    guestKey: string;
    hostDisplayName: string;
    settings: RoomSettings;
    createdAt: number;
}

interface ClientMeta {
    participantId: string;
    clientId: string;
    name: string;
    pending: boolean;
    role: "HOST" | "GUEST";
}

interface RoomData {
    meta: RoomMeta;
    authorityId: string | null;
    clients: Record<string, ClientMeta>;
    bannedClientIds: string[];
    lastState: any | null;
    lastActivityAt: number;
}

const PROTOCOL_VERSION = 1;
const MAX_CLIENTS = 50;
const IDLE_EXPIRY_MS = 2 * 60 * 60 * 1000;

interface Attachment {
    participantId: string;
}

export class TogetherRoom implements DurableObject {
    private data: RoomData | null = null;

    constructor(
        private readonly ctx: DurableObjectState,
        private readonly env: Env,
    ) {
        ctx.blockConcurrencyWhile(async () => {
            const stored = await ctx.storage.get<RoomData>("room");
            if (stored) this.data = stored;
        });
    }

    // -- lifecycle -----------------------------------------------------------

    private async ensureMeta(meta: RoomMeta): Promise<void> {
        if (this.data) return;
        const stored = await this.ctx.storage.get<RoomData>("room");
        if (stored) {
            this.data = stored;
            return;
        }
        this.data = {
            meta,
            authorityId: null,
            clients: {},
            bannedClientIds: [],
            lastState: null,
            lastActivityAt: Date.now(),
        };
        await this.persist();
    }

    private async persist(): Promise<void> {
        if (!this.data) return;
        await this.ctx.storage.put("room", this.data);
    }

    private scheduleAlarm(): void {
        this.ctx.storage.setAlarm(Date.now() + 60 * 60 * 1000).catch(() => {});
    }

    async alarm(): Promise<void> {
        if (!this.data) return;
        const hasSockets = this.ctx.getWebSockets().length > 0;
        if (!hasSockets && Date.now() - this.data.lastActivityAt > IDLE_EXPIRY_MS) {
            await this.env.REGISTRY.get(this.env.REGISTRY.idFromName("registry")).fetch(
                new Request("https://registry/delete", {
                    method: "POST",
                    headers: { "content-type": "application/json" },
                    body: JSON.stringify({ sessionId: this.data.meta.sessionId }),
                }),
            );
            await this.ctx.storage.deleteAll();
            this.data = null;
            return;
        }
        this.scheduleAlarm();
    }

    async fetch(request: Request): Promise<Response> {
        const url = new URL(request.url);

        if (request.method === "POST" && url.pathname === "/init") {
            const meta = (await request.json()) as RoomMeta;
            await this.ensureMeta(meta);
            return Response.json({ ok: true });
        }

        if (request.method === "POST" && url.pathname === "/end") {
            for (const ws of this.ctx.getWebSockets()) {
                try {
                    ws.close(1000, "Session ended");
                } catch {}
            }
            if (this.data) {
                await this.env.REGISTRY.get(this.env.REGISTRY.idFromName("registry")).fetch(
                    new Request("https://registry/delete", {
                        method: "POST",
                        headers: { "content-type": "application/json" },
                        body: JSON.stringify({ sessionId: this.data.meta.sessionId }),
                    }),
                );
            }
            await this.ctx.storage.deleteAll();
            this.data = null;
            return Response.json({ ok: true });
        }

        if (request.headers.get("Upgrade")?.toLowerCase() === "websocket") {
            const metaHeader = request.headers.get("x-together-meta");
            if (metaHeader) {
                try {
                    await this.ensureMeta(JSON.parse(metaHeader) as RoomMeta);
                } catch {}
            }
            if (!this.data) {
                return new Response("Room not initialized", { status: 404 });
            }
            const pair = new WebSocketPair();
            const client = pair[0];
            const server = pair[1];
            // Hibernatable socket; participant identity is attached
            // after the hello handshake.
            this.ctx.acceptWebSocket(server, ["unregistered"]);
            server.serializeAttachment({ participantId: "" } satisfies Attachment);
            return new Response(null, { status: 101, webSocket: client });
        }

        return new Response("Not found", { status: 404 });
    }

    // -- helpers --------------------------------------------------------------

    private socketsByParticipant(): Map<string, WebSocket> {
        const map = new Map<string, WebSocket>();
        for (const ws of this.ctx.getWebSockets()) {
            const att = ws.deserializeAttachment() as Attachment | null;
            if (att?.participantId) map.set(att.participantId, ws);
        }
        return map;
    }

    private send(ws: WebSocket, payload: unknown): void {
        try {
            ws.send(JSON.stringify(payload));
        } catch {}
    }

    private sendToParticipant(participantId: string, payload: unknown): boolean {
        const ws = this.socketsByParticipant().get(participantId);
        if (!ws) return false;
        this.send(ws, payload);
        return true;
    }

    private buildParticipants(): any[] {
        const data = this.data!;
        const sockets = this.socketsByParticipant();
        const authorityId = data.authorityId;
        const hostClient = authorityId ? data.clients[authorityId] : undefined;
        const hostEntry = {
            id: authorityId ?? "host",
            name: hostClient?.name ?? data.meta.hostDisplayName,
            isHost: true,
            isPending: false,
            isConnected: hostClient ? sockets.has(authorityId!) : false,
        };
        const guests = Object.values(data.clients)
            .filter((c) => c.participantId !== authorityId)
            .sort((a, b) => a.name.toLowerCase().localeCompare(b.name.toLowerCase()))
            .map((c) => ({
                id: c.participantId,
                name: c.name,
                isHost: false,
                isPending: c.pending,
                isConnected: sockets.has(c.participantId),
            }));
        return [hostEntry, ...guests];
    }

    private sanitizedState(state: any): any {
        return {
            ...state,
            queue: [],
            queueHash: "",
            currentIndex: 0,
            isPlaying: false,
            positionMs: 0,
        };
    }

    private broadcastState(): void {
        if (!this.data?.lastState) return;
        const rewritten = {
            ...this.data.lastState,
            hostId: this.data.authorityId ?? "host",
            participants: this.buildParticipants(),
            settings: this.data.meta.settings,
        };
        this.data.lastState = rewritten;
        const sockets = this.socketsByParticipant();
        for (const [participantId, ws] of sockets) {
            const client = this.data.clients[participantId];
            const payload = client?.pending
                ? { type: "room_state", state: this.sanitizedState(rewritten) }
                : { type: "room_state", state: rewritten };
            this.send(ws, payload);
        }
    }

    private touch(): void {
        if (!this.data) return;
        this.data.lastActivityAt = Date.now();
        this.scheduleAlarm();
    }

    // -- handshake --------------------------------------------------------------

    private async handleHello(ws: WebSocket, data: any): Promise<void> {
        const data0 = this.data!;
        const sessionId = data0.meta.sessionId;
        const fail = (message: string) => {
            this.send(ws, { type: "server_error", sessionId: String(data?.sessionId ?? sessionId), message });
            try {
                ws.close(4403, message);
            } catch {}
        };

        if (!data || data.type !== "client_hello") {
            fail("Handshake required");
            return;
        }
        if (data.protocolVersion !== PROTOCOL_VERSION) {
            fail("Unsupported protocol version");
            return;
        }
        if (data.sessionId !== sessionId) {
            fail("Invalid session");
            return;
        }

        let role: "HOST" | "GUEST";
        if (data.sessionKey === data0.meta.hostKey) {
            role = "HOST";
        } else if (data.sessionKey === data0.meta.guestKey) {
            role = "GUEST";
        } else {
            fail("Invalid session");
            return;
        }

        const clientId = String(data.clientId ?? "").slice(0, 128);
        if (role === "GUEST" && clientId && data0.bannedClientIds.includes(clientId)) {
            fail("You were banned from this room");
            return;
        }
        if (Object.keys(data0.clients).length >= MAX_CLIENTS) {
            fail("Room is full");
            return;
        }

        let participantId: string;
        const sockets = this.socketsByParticipant();
        if (role === "HOST") {
            // Rejoining host reuses its authority id when its previous
            // socket is gone; a second live host is rejected.
            if (data0.authorityId && sockets.has(data0.authorityId)) {
                fail("Host already connected");
                return;
            }
            participantId = data0.authorityId ?? crypto.randomUUID();
            data0.authorityId = participantId;
        } else {
            participantId = crypto.randomUUID();
        }

        const pending = role === "GUEST" && data0.meta.settings.requireHostApprovalToJoin;
        const name = String(data.displayName ?? "").trim().slice(0, 64) || "Guest";
        data0.clients[participantId] = { participantId, clientId, name, pending, role };
        ws.serializeAttachment({ participantId } satisfies Attachment);
        await this.persist();
        this.touch();

        this.send(ws, {
            type: "server_welcome",
            protocolVersion: PROTOCOL_VERSION,
            sessionId,
            participantId,
            role,
            isPending: pending,
            settings: data0.meta.settings,
        });

        const participant = {
            id: participantId,
            name,
            isHost: role === "HOST",
            isPending: pending,
            isConnected: true,
        };
        if (role === "GUEST" && data0.authorityId) {
            this.sendToParticipant(data0.authorityId, {
                type: pending ? "join_request" : "participant_joined",
                sessionId,
                participant: { ...participant, isHost: false },
            });
        }

        if (data0.lastState) {
            const state = pending ? this.sanitizedState(data0.lastState) : data0.lastState;
            this.send(ws, { type: "room_state", state });
        }
        this.broadcastState();
    }

    // -- message routing ----------------------------------------------------------

    async webSocketMessage(ws: WebSocket, message: string | ArrayBuffer): Promise<void> {
        if (!this.data) return;
        const text = typeof message === "string" ? message : "";
        let data: any;
        try {
            data = JSON.parse(text);
        } catch {
            return;
        }
        const att = ws.deserializeAttachment() as Attachment | null;
        if (!att?.participantId) {
            await this.handleHello(ws, data);
            return;
        }

        const data0 = this.data;
        const sessionId = data0.meta.sessionId;
        const selfId = att.participantId;
        const self = data0.clients[selfId];
        if (!self) return;
        this.touch();

        switch (data.type) {
            case "room_state": {
                if (selfId !== data0.authorityId) return;
                const state = data.state;
                if (!state || state.sessionId !== sessionId) return;
                state.hostId = selfId;
                state.participants = this.buildParticipants();
                state.settings = data0.meta.settings;
                data0.lastState = state;
                await this.persist();
                const sockets = this.socketsByParticipant();
                for (const [pid, sock] of sockets) {
                    const client = data0.clients[pid];
                    this.send(sock, {
                        type: "room_state",
                        state: client?.pending ? this.sanitizedState(state) : state,
                    });
                }
                break;
            }

            case "control_request":
            case "add_track_request": {
                if (self.pending) return;
                if (data0.authorityId && data0.authorityId !== selfId) {
                    this.sendToParticipant(data0.authorityId, data);
                }
                break;
            }

            case "join_decision": {
                if (selfId !== data0.authorityId) return;
                const target = data0.clients[String(data.participantId)];
                if (!target || !target.pending) return;
                const approved = data.approved === true;
                this.sendToParticipant(target.participantId, {
                    type: "join_decision",
                    sessionId,
                    participantId: target.participantId,
                    approved,
                });
                if (approved) {
                    target.pending = false;
                    await this.persist();
                    this.sendToParticipant(data0.authorityId, {
                        type: "participant_joined",
                        sessionId,
                        participant: {
                            id: target.participantId,
                            name: target.name,
                            isHost: false,
                            isPending: false,
                            isConnected: true,
                        },
                    });
                    this.broadcastState();
                } else {
                    const sock = this.socketsByParticipant().get(target.participantId);
                    try {
                        sock?.close(1000, "Not approved");
                    } catch {}
                    // Removal happens in webSocketClose.
                }
                break;
            }

            case "kick":
            case "ban": {
                if (selfId !== data0.authorityId) return;
                const target = data0.clients[String(data.participantId)];
                if (!target) return;
                if (data.type === "ban" && target.clientId) {
                    if (!data0.bannedClientIds.includes(target.clientId)) {
                        data0.bannedClientIds.push(target.clientId);
                        await this.persist();
                    }
                }
                const sock = this.socketsByParticipant().get(target.participantId);
                try {
                    sock?.close(1000, data.type === "ban" ? "Banned" : "Kicked");
                } catch {}
                break;
            }

            case "host_transfer": {
                if (selfId !== data0.authorityId) return;
                const target = data0.clients[String(data.participantId)];
                if (!target || target.pending) return;
                data0.authorityId = target.participantId;
                await this.persist();
                const transferred = {
                    type: "host_transferred",
                    sessionId,
                    participantId: target.participantId,
                };
                for (const sock of this.socketsByParticipant().values()) {
                    this.send(sock, transferred);
                }
                this.broadcastState();
                break;
            }

            case "heartbeat_ping": {
                this.send(ws, {
                    type: "heartbeat_pong",
                    sessionId,
                    pingId: data.pingId,
                    clientElapsedRealtimeMs: data.clientElapsedRealtimeMs,
                    serverElapsedRealtimeMs: Date.now(),
                });
                break;
            }

            case "client_leave": {
                if (data.participantId === selfId) {
                    try {
                        ws.close(1000, "Left");
                    } catch {}
                }
                break;
            }

            default:
                break;
        }
    }

    async webSocketClose(ws: WebSocket, code: number, reason: string): Promise<void> {
        if (!this.data) return;
        const att = ws.deserializeAttachment() as Attachment | null;
        const participantId = att?.participantId;
        if (!participantId || !this.data.clients[participantId]) return;
        const wasAuthority = participantId === this.data.authorityId;
        delete this.data.clients[participantId];
        await this.persist();
        this.touch();
        if (!wasAuthority && this.data.authorityId) {
            this.sendToParticipant(this.data.authorityId, {
                type: "participant_left",
                sessionId: this.data.meta.sessionId,
                participantId,
                reason: "Disconnected",
            });
        }
        void code;
        void reason;
        this.broadcastState();
    }

    async webSocketError(ws: WebSocket): Promise<void> {
        await this.webSocketClose(ws, 1006, "error");
    }
}
