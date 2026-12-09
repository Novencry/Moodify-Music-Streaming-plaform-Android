"""Local smoke test for the Moodify Together Worker.

Usage: python smoke_test.py [base_url]   (default http://127.0.0.1:8787)
Requires: pip install websockets

Exercises: create session -> resolve code -> host/guest hello ->
room_state broadcast -> control_request forwarding -> heartbeat.
"""

import asyncio
import json
import sys
import urllib.request

BASE = sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:8787"


def post_json(path, payload):
    req = urllib.request.Request(
        BASE + path,
        data=json.dumps(payload).encode(),
        headers={
            "Authorization": "Bearer smoke-test-token",
            "Content-Type": "application/json",
            "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) MoodifySmokeTest/1.0",
        },
        method="POST",
    )
    with urllib.request.urlopen(req, timeout=15) as resp:
        return json.loads(resp.read().decode())


async def recv_json(ws, label):
    raw = await asyncio.wait_for(ws.recv(), timeout=10)
    msg = json.loads(raw)
    print(f"{label} <- {msg.get('type')}")
    return msg


async def main():
    import websockets

    created = post_json(
        "/v1/together/sessions",
        {
            "hostDisplayName": "Smoke Host",
            "settings": {
                "allowGuestsToAddTracks": True,
                "allowGuestsToControlPlayback": False,
                "requireHostApprovalToJoin": False,
            },
        },
    )
    print("created:", created["sessionId"], "code:", created["code"])
    assert created["sessionId"] and created["code"] and created["wsUrl"]

    resolved = post_json("/v1/together/sessions/resolve", {"code": created["code"]})
    print("resolved session:", resolved["sessionId"])
    assert resolved["sessionId"] == created["sessionId"]

    ws_http = created["wsUrl"].replace("wss://", "https://").replace("ws://", "http://")
    assert ws_http.split("/v1/")[1].startswith("together/sessions/")

    async with websockets.connect(created["wsUrl"]) as host:
        await host.send(json.dumps({
            "type": "client_hello",
            "protocolVersion": 1,
            "sessionId": created["sessionId"],
            "sessionKey": created["hostKey"],
            "clientId": "smoke-host",
            "displayName": "Smoke Host",
        }))
        welcome = await recv_json(host, "host")
        assert welcome["type"] == "server_welcome" and welcome["role"] == "HOST", welcome
        host_pid = welcome["participantId"]

        async with websockets.connect(created["wsUrl"]) as guest:
            await guest.send(json.dumps({
                "type": "client_hello",
                "protocolVersion": 1,
                "sessionId": created["sessionId"],
                "sessionKey": created["guestKey"],
                "clientId": "smoke-guest",
                "displayName": "Smoke Guest",
            }))
            gwelcome = await recv_json(guest, "guest")
            assert gwelcome["type"] == "server_welcome" and gwelcome["role"] == "GUEST", gwelcome

            state = {
                "sessionId": created["sessionId"],
                "hostId": host_pid,
                "participants": [],
                "settings": created["settings"],
                "queue": [{
                    "id": "dQw4w9WgXcQ",
                    "title": "Smoke Track",
                    "artists": ["Smoke Artist"],
                    "durationSec": 180,
                    "thumbnailUrl": None,
                }],
                "queueHash": "abc",
                "currentIndex": 0,
                "isPlaying": True,
                "positionMs": 1234,
                "repeatMode": 0,
                "shuffleEnabled": False,
                "sentAtElapsedRealtimeMs": 0,
            }
            await host.send(json.dumps({"type": "room_state", "state": state}))
            got = await recv_json(guest, "guest")
            assert got["type"] == "room_state", got
            names = [p["name"] for p in got["state"]["participants"]]
            print("participants:", names)
            assert "Smoke Host" in names and "Smoke Guest" in names, names

            await guest.send(json.dumps({
                "type": "control_request",
                "sessionId": created["sessionId"],
                "participantId": gwelcome["participantId"],
                "action": {"type": "pause"},
            }))
            # Host first receives join notifications, then the forward.
            fwd = None
            for _ in range(5):
                candidate = await recv_json(host, "host")
                if candidate["type"] == "control_request":
                    fwd = candidate
                    break
            assert fwd is not None and fwd["type"] == "control_request", fwd
            print("forwarded action:", fwd["action"])

            await guest.send(json.dumps({
                "type": "heartbeat_ping",
                "sessionId": created["sessionId"],
                "pingId": 42,
                "clientElapsedRealtimeMs": 1000,
            }))
            pong = await recv_json(guest, "guest")
            assert pong["type"] == "heartbeat_pong" and pong["pingId"] == 42, pong

    print("SMOKE TEST PASSED")


if __name__ == "__main__":
    asyncio.run(main())
