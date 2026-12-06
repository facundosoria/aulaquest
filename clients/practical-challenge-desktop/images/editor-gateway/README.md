# Editor gateway image

The only container that publishes the editor of a session to the host (IDE-016, IDE-009, DSK-011).

## Why it exists

The IDE container sits only on `--internal` networks, so it cannot reach the internet, the LAN or the
Docker host. Docker does **not** publish host ports for a container that is only on internal
networks, so the editor needs another container that is on an internal network (to reach the IDE by
name) and on a regular one (so Docker can publish its port). The gateway joins the IDE's dedicated
network (`tpi-egd-<id>`, shared only with the IDE and its proxy), not the one the IDE shares with
the toolchains, so a toolchain cannot reach the gateway either. That container must not be
a way out either: it is a purpose-built **reverse** proxy with a fixed upstream, not a forward proxy.

Second reason: code-server only checks `Origin` on WebSocket upgrades and has no `Host` allowlist
(the gap `images/ide/scripts/verify-ide.mjs` records). The gateway enforces both.

## Behaviour

- Listens on `0.0.0.0:8080` inside its container; the app publishes it as `127.0.0.1:<port>` only.
- Forwards to ONE upstream, fixed in its environment (`tpi-ide-<id>:8443`). No request can choose
  where it goes: **absolute-form requests (`GET http://x/`), `CONNECT`, `*` and `//host` targets are
  refused**.
- `Host` must be present exactly once and be `127.0.0.1:<port>` or `localhost:<port>` (case-insensitive):
  anything else is `421`. This closes DNS rebinding.
- `Origin`, if present, must be exactly `http://<the same Host>`: `null`, an empty value, another
  scheme, another port, another host or a repeated header is `403`. Checked on plain HTTP **and**
  on WebSocket upgrades (which also must be a `GET` asking for `websocket`).
- `X-Forwarded-*`, `Forwarded` and `X-Real-IP` from the client are dropped. The original `Host` is
  kept (code-server builds its redirects from it).
- Request heads over 16 KiB are answered with `431` by Node and closed.
- **A refused upgrade is never a tunnel.** After a WebSocket upgrade passes the checks, the gateway
  reads the editor's first answer before it connects the two sockets: only `101` turns the
  connection into a raw tunnel. Any other status (a login redirect, an error) is relayed and both
  sides are closed; something that is not an HTTP status line is answered with `502`. What the client
  sent after its request head is not forwarded until the editor said `101`.
- **Timeouts.** Only the connection to the editor has a short limit (10 s). A request in flight may
  wait up to 5 minutes for the editor (a slow search, a big extension) before the gateway gives up
  with `502`.
- **It keeps serving.** An uncaught exception or unhandled rejection is logged
  (`{"ev":"ERROR","kind":"uncaughtException","name":"TypeError"}`: the kind and the error name, never
  the message, the stack or anything of a request) and the process carries on, so a stray error does
  not look like "the editor stopped". If the container does die, the app notices on its next health
  poll and restarts it (or recreates it on the same port), up to three failed attempts in a row, and
  tells the student which part stopped if it cannot.
- Rejections never echo the request: fixed bodies, and one log line per reason and second
  (`{"ev":"REJECTED","reason":"host-not-allowed","count":3}`), never what the client sent.
- No secret is passed to it: the editor still authenticates every request with its own per-session
  secret. Its environment holds only ports and the upstream name.

## Configuration (environment, set by the app)

| Variable | Meaning |
|---|---|
| `TPI_GATEWAY_PUBLIC_PORT` | host port the editor is published on; defines the allowed `Host` values |
| `TPI_GATEWAY_UPSTREAM_HOST` | the IDE container's name on the session network |
| `TPI_GATEWAY_UPSTREAM_PORT` | code-server's port (8443) |
| `TPI_GATEWAY_LISTEN_PORT` | port inside the container (default 8080; `0` in tests) |
| `TPI_GATEWAY_CONNECT_TIMEOUT_MS` | optional: wait for a connection to the editor (default 10000, 100 to 3600000) |
| `TPI_GATEWAY_IDLE_TIMEOUT_MS` | optional: how long a request in flight may stay silent (default 300000) |

## Hardening (set by the app, see `docker-editor-gateway.ts`)

Non-root (`1000:1000`), `--cap-drop ALL`, `no-new-privileges`, read-only root filesystem (a 4 MB
tmpfs for `/tmp`), CPU/memory/pids limits (0.5 CPU, 96 MB, 64 pids), label `tpi.session=<id>`, no
volume, no secret. It joins its own regular network (`tpi-edg-<id>`, only to publish) and the
IDE's dedicated internal network. If the preferred port is taken, or lost to a race, another free
loopback port is used. The cleaner removes it with the session.

**Residual risk (accepted):** this is the only dual-homed container a student can reach (from the IDE
terminal it answers on its name). It is a fixed-upstream reverse proxy with no way to choose a
destination, no secret and no mounts, so what it can do for a student is what the student can already
do against the editor.

## Tests

`policy.mjs` holds the pure decisions and `gateway.mjs` the server. `npm run verify` runs
`apps/desktop/src/main/adapters/editor-gateway.test.ts`: the pure functions, plus the real gateway in
front of a local fake editor (allowed Host+Origin pass, including a WebSocket upgrade; foreign Host,
foreign Origin on HTTP and WebSocket, absolute-form, `CONNECT` and oversized headers are rejected; a
non-101 upstream answer to an upgrade is relayed and closed, a slow editor still answers, a silent one
is given up on after the idle timeout).
`npm run demo:ide-egress` and `ide-egress.integration.test.ts` check the same through the real stack.

## Build

```
npm run editor-gateway:build   # docker build --tag tpi-editor-gateway:dev images/editor-gateway
```

The base image is the same `node:24-alpine` digest as the egress proxy (see the `Dockerfile` to bump
it); the app references the local build by its immutable image id in development.
