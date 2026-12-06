# Egress proxy image

Allowlist forward proxy that lets the containers of a session reach the few destinations their
policy allows, and nothing else (RUN-015, CON-400, CON-110, IDE-009). The app starts **one proxy per
channel** from this same image, with its own policy file:

| Channel | Proxy container | Clients | Allowlist |
|---|---|---|---|
| Toolchains | `tpi-egress-<id>` on `tpi-egt-<id>` (internal) + outbound | the `tpi-run` toolchain containers | platform baseline + `stack.network.hosts`, ports 80 and 443 |
| IDE | `tpi-egide-<id>` on `tpi-egd-<id>` (internal, DEDICATED to the IDE, this proxy and the editor gateway) + outbound | the IDE container (and its terminal) | the host and port of `API_GATEWAY_URL` only |

The IDE is not on the toolchains' network, so a student in the IDE terminal cannot use the wider
allowlist of the toolchains. And the toolchains are **never attached to the IDE proxy's network**:
`tpi-egi-<id>`, the network the IDE shares with them (RUN-005), has no proxy on it, so even a
toolchain under policy `NONE` ("no route at all", RUN-015) has no way to `CONNECT` through the IDE
proxy to the backend. `npm run demo:ide-egress` checks both directions (`ISO-1`, `ISO-2`, `RUN-2`).

## Why a purpose-built Node proxy

| Option | Verdict |
|---|---|
| tinyproxy (`FilterDefaultDeny`) | Denials only reach its log as free text, filters are regexes (a typo opens a hole), CONNECT port allowlisting is a separate directive. |
| squid (`acl dstdomain` + `http_access deny all`) | Robust, but a large image and C attack surface for a 150-line job; denied requests need a custom `logformat` and `access_log` rules to be parseable. |
| `proxy.mjs` (Node built-ins only) | Exact hostname match, the ports listed for THAT host, one structured JSON line per denial (host, port, protocol, source), no dependencies to pin or audit. |

## Behaviour

- Listens on `0.0.0.0:3128`. Speaks absolute-form HTTP proxying and HTTPS `CONNECT`.
- A destination passes only when its hostname is listed **exactly** (no wildcards, no implicit
  subdomains) and its port is one of the ports listed **for that host** (a host allowed on 3000 is
  not allowed on 443, and the other way around).
- It resolves DNS itself (IPv4) and refuses upstream addresses that are loopback, RFC1918, CGNAT,
  link-local, unspecified, multicast or reserved (including the special-purpose and documentation
  ranges `192.0.0.0/24`, `192.0.2.0/24`, `198.18.0.0/15`, `198.51.100.0/24` and `203.0.113.0/24`),
  both as literals and after the lookup. Clients need
  no DNS: they sit on an `--internal` Docker network with no route out and no external resolver, so
  DNS exfiltration is closed too.
- **Development exception.** A destination may carry `"allowPrivate": true`, which lifts the private
  range refusal (never the unspecified/multicast/reserved one) for that name. The proxy accepts it
  for **`host.docker.internal` only** and refuses a policy that sets it for any other name. The app
  sets it only when it runs unpackaged and `API_GATEWAY_URL` is loopback (the dev backend on the
  host, `http://localhost:3000`, is unreachable from a container otherwise); a `stack`, the student
  and a packaged build can never produce it.
- A denied request gets `403` (`X-Egress-Policy: blocked`) and the proxy prints one line on stdout:

  ```json
  {"t":"2026-10-03T12:00:00.000Z","ev":"EGRESS_BLOCKED","host":"example.com","port":443,"protocol":"tcp","src":"172.20.0.3","peer":"tpi-run-s1-r-1a2b","reason":"host-not-allowed"}
  ```

  `protocol` is `tcp` for a `CONNECT` tunnel and `http` for a plain proxied request. `peer` is the
  name of the container that made the attempt, resolved from Docker's embedded DNS (a PTR lookup of
  `src`) while that container is surely alive; the app derives the `runId` from it. The app turns
  these lines into `EGRESS_BLOCKED` events and aggregates `count` per destination and window.
- Allowed traffic is not logged. Request targets and bodies never reach the log.
- **Connection limits.** The proxy takes at most 256 connections in all, and one source address may
  hold at most `maxConnectionsPerSource` (default **64**) of them: past that, a connection is dropped
  at once and a `{"ev":"CONNECTION_LIMIT","src":...}` line is logged (at most one per source and 10 s),
  so one runaway client cannot starve the others. A tunnel that stays silent for `idleTimeoutMs`
  (default 5 min) is closed. The IDE channel asks for 64 and **60 s** (`IDE_PROXY_LIMITS` in
  `@tpi/core`); the toolchain channel keeps the defaults (a build may wait on a slow mirror).

## Policy file

The allowlist arrives as a **read-only file**, not as environment: `/etc/egress/policy.json`.

```json
{
  "version": 2,
  "destinations": [
    { "host": "repo.maven.apache.org", "ports": [80, 443] },
    { "host": "host.docker.internal", "ports": [3000], "allowPrivate": true }
  ],
  "listenPort": 3128,
  "maxConnectionsPerSource": 64,
  "idleTimeoutMs": 60000
}
```

`maxConnectionsPerSource` (1 to 256) and `idleTimeoutMs` (1 s to 10 min) are optional; an
out-of-range value makes the proxy refuse the file. Per-destination caps are not implemented.

The app writes it (plus the client configuration for Maven, for the toolchains' proxy) into a
per-session volume with a one-shot container that runs `write-config.mjs`; the proxy mounts that
volume read-only. `policy.mjs` holds the pure decisions (`parsePolicy`, `decideDestination`,
`forbiddenAddress`) so `npm run verify` covers them; the `Dockerfile` copies it next to `proxy.mjs`
(a unit test checks that every local module the scripts import is in the image).

Version history: v1 had `hosts` + `ports` for the whole list; v2 (this one) has per-host ports.
The proxy and the app are built together, so only v2 is read.

## Denial log follower (app side)

The app follows the proxy's log (`docker logs -f`) to turn denials into `EGRESS_BLOCKED`. If the
stream ends while the proxy runs it is re-followed from the last timestamp seen, with a growing
backoff (0.5 s, 1 s, 2 s...), and lines the replay delivers again are recognised by the proxy's own
`t` timestamp (and by how many lines of the last millisecond had been seen), so a denial is neither
lost nor counted twice. The count of consecutive failures starts over once a stream stayed up for a
minute, so occasional drops over a long session never add up. If it does give up, the app says so
once and for good (a warning in the log and a notice next to the IDE status): "blocked connections
may no longer be reported".

Known limits: traffic that ignores the proxy fails closed (no route) **without** an event; the
`peer` of a denial comes from a 5 s cache keyed by source address, so an address reused by another
container inside that window can be attributed to the previous one.

## Service forwarder (`forward.mjs`)

The same image carries the TCP forwarder that publishes the declared ports of `stack.ports`
(RUN-006). The app starts one container per declared mapping
(`tpi-svcf-<session>-<hostPort>`, `docker-service-supervisor.ts`): it joins the session internal
network AND a regular per-session network, listens on the mapping's container port (published on
`127.0.0.1:<hostPort>`) and forwards every connection to the ONE fixed `<ip>:<containerPort>` it
was configured with. The upstream is the service's **literal IPv4 address** on the session internal
network (the app resolves it from the daemon and the script refuses anything but a literal
address), so an unresolvable alias can never fall back to a DNS search domain answered by the
Docker host or the LAN. It never picks a destination and never picks another host port: a taken
port fails the run. The service containers themselves stay on the `--internal` network, where they
have no route out. The forwarder is fully hardened (non-root, `cap-drop ALL`, `no-new-privileges`,
read-only root filesystem, limits) and only the declared ports are published, on loopback.

## Hardening (set by the app, see `docker-egress-gateway.ts`)

Non-root (`1000:1000`), `--cap-drop ALL`, `no-new-privileges`, read-only root filesystem, CPU,
memory and pids limits, label `tpi.session=<id>`, no published port. It is attached to an
`--internal` network (where its clients reach it) and to a separate regular network (its way out).
The app **reads every network back** after creating it (and when it reuses one) and refuses to start
the proxy when `Internal` or the `inhibit_ipv4` option is missing, so an engine that ignores an option
cannot leave the proxy, or the IDE, on a network that reaches the Docker host. The internal networks
are also created host-isolated (`com.docker.network.bridge.inhibit_ipv4`):
the bridge has no address in the Docker host, because a plain `--internal` network still answered
on its gateway address inside the host (a listener on `0.0.0.0` of the Docker VM was reachable from
it; verified on Docker Desktop 29.8).

## Build

```
npm run egress:build        # docker build --tag tpi-egress-proxy:dev images/egress-proxy
```

The base image is pinned by digest in the `Dockerfile`; the app references the local build by its
immutable image id (`tpi-egress-proxy@sha256:<id>`), like the dev IDE image. A packaged app will
pull a published image by digest instead (W4).
