# Moodify Together Server (Cloudflare Workers)

Relay server for Moodify Together listening rooms, implementing the
online protocol used by the Android app (and the desktop client):
session creation/resolve REST endpoints under `/v1/together/*` plus
one WebSocket per room in a Durable Object (hibernable sockets keep
idle rooms within the Workers Free allowance).

## Develop locally

```bash
npm install
npm run dev        # wrangler dev on http://127.0.0.1:8787
```

Smoke test (expects the dev server running):

```bash
python smoke_test.py http://127.0.0.1:8787
```

## Deploy

```bash
npx wrangler login   # once, browser OAuth
npm run deploy
```

Then point the clients at the deployment:

- Android: set the URL in `KoiverseServer.txt` at the repo root
  (the app fetches it from GitHub and caches it for ~6 hours).
- Desktop: Settings → Together server URL (defaults to the
  deployed `workers.dev` URL baked in at build time).

## Auth & abuse controls

REST calls require an `Authorization: Bearer …` header. By default
any non-blank token is accepted (clients ship a placeholder token);
set a real secret with

```bash
npx wrangler secret put TOGETHER_BEARER_SECRET
```

and rebuild clients with the matching `TOGETHER_BEARER_TOKEN`
local property (Android) / settings value (desktop) to enforce it.
Session creation is rate-limited in the registry object
(20/min per IP, 120/min global). Room joining is gated by the
per-session guest key; the host key is required to end a session.

## Free-plan notes

- SQLite-backed Durable Objects only (the free plan default).
- Idle rooms hibernate; an always-awake room can nearly exhaust the
  daily duration allowance, so keep `ctx.acceptWebSocket`
  hibernation intact when modifying `src/room.ts`.
- Exceeding free limits fails requests until the 00:00 UTC reset —
  no overage billing on the free plan.
