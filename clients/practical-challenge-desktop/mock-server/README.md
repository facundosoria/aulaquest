# mock-server

A mock of the **Session API** that lets the desktop app pair, record consent and keep its session
token renewed without the backend. It follows the backend implementation in progress (PR #77 of
`2026-P4-BE/tpi-practical-challenge`, branch `feature/pairing-code`, `docs/app_doc/assessment-session.md`
and `assessment-pairing.md`), which is the de facto contract, and `shared-contracts` where the
backend has nothing yet. Node built-ins only at runtime, loopback only, development only.

```bash
npm run mock:server        # prints the base URL and a ready-to-use pairing link
```

Put the printed base URL in `.env` as `API_GATEWAY_URL` (and any URL as `WEB_APP_URL`), start the app
with `npm run dev` and open the link (`start "" "<link>"` on Windows, `open` on macOS, `xdg-open` on
Linux). `MOCK_PORT` (default 8089), `MOCK_TOKEN_TTL_SEC` (default 1800; use 60 to watch renewals
happen) and `MOCK_CODE_TTL_SEC` (default 300) tune it.

## What it implements

Base path `/api/practical-challenge`.

| Route | Status | Notes |
|---|---|---|
| `POST /assessment/attempts/{attemptId}/pairing-codes` | PR #77 | The web side. One live code per attempt, TTL 5 min, single use, `XXXX-XXXX` from an alphabet without `0 1 I O`, limit per attempt. No identity headers are checked. |
| `POST /public/assessment/sessions` | PR #77 | Exchange. Contract header, per-source rate limit, body validation, consent, then the "transaction" (code, attempt state, eligibility, no active session). A refusal never burns the code. |
| `POST /public/assessment/sessions/{id}/token/refresh` | backend PR #128 | Public route. Ed25519 over `"tpi-assessment-refresh\n" + sessionId + "\n" + signedAt`, within +-2 min and strictly later than the last renewal. The old token lives 60 s more; an expired token can be renewed while the session is active. |
| `POST /public/assessment/sessions/{id}/logout` | backend PR #128 | Public route. Ed25519 over `"tpi-assessment-logout\n" + sessionId + "\n" + signedAt`, strictly later than the last renewal. Answers 204. |
| `GET /assessment/sessions/{id}/dev/ping[?scope=]` | mock dev profile | Private route. Bearer JWT identifies the session; with `scope` it also applies scope and attempt rules. |
| `GET /public/assessment/consent/current` | app contract (DSK-004) | The consent document the app pins and shows before the student accepts: `{version, text, text_hash}` with `text_hash` = SHA-256 of `text`. **Stand-in wording**, not the real legal text. Without it the app cannot load the consent screen against the mock. |
| `GET /public/ping` | existing | Used by the app's connectivity check (DSK-002). |
| `409 session-not-active` on a second session | PR #77 | Until supersession (HU-04) exists. |
| `426 app-version-unsupported`, `503 assessment-disabled` | **contract only** | Behind modes, see below. |
| `POST /assessment/attempts/{attemptId}/submit` | backend PR #128 | Private route. Bearer JWT with `assessment.submit` scope; attempt must match the token (`access-denied` 403); body `{session_id, signed_at, signature}` signed by the device of the attempt's CURRENT session over `"tpi-assessment-submit\n" + session_id + "\n" + signed_at` within ±2 min (S3-HU16, `SubmitSignatureVerifier`). Like the backend, the token of a device a newer pairing replaced (`SUPERSEDED`) still authenticates while it lives, as the current session; the proof refuses it: naming its own session answers `session-revoked` with `revocation_reason`, naming a session that is not of the attempt `access-denied`, a stale signature or one not made with the current session's key `signature-invalid`, a missing or malformed field `validation-error`. Freezes on a stable fake head and answers `{attempt_id, submitted_sha, mode: MANUAL, frozen_at, already_frozen, dispatch_status}`. A repeat returns the stored freeze with `already_frozen: true`; `409 submission-head-unavailable` applies when the mock attempt has no commit. The former `/public/assessment/attempts/{attemptId}/submit` path is not served. |
| `POST /assessment/sessions/{id}/batches` | backend PR #128 | Private route. Bearer JWT with `assessment.ingest` scope. Ingests ONE signed CON-202 client batch: the shape, the contiguous sequence window (`first_seq` must be the next one expected), the declared `batch_hash` and its Ed25519 signature (over the raw 32 bytes of the hash, with the device key registered at pairing). Answers the CON-203 receipt `{batch_id, accepted_first_seq, accepted_last_seq, next_expected_seq, server_ts, server_hash, session_state, heartbeat_interval_sec, skew_ms, verdicts}`. A replay (behind) or a gap (ahead) is `400 malformed` carrying `last_accepted_seq`, `last_accepted_hash` and `last_receipt_hash`; no token/scope is `401`/`403` as usual. The event hash chain is NOT recomputed (the mock is built-ins only, no JCS canonicalizer). |
| `GET /assessment/git/{session}/repo.git/info/refs` | CONTRACT C3 | Git proxy fixture. Bearer JWT with `GIT` scope first. With `POST /__mock/mode {mode: "workspace-provisioning", retryAfterSec?, times?}` it answers `503 workspace-provisioning` + `Retry-After` (default 3) `times` times, then behaves as `workspace-ready` (`200` empty upload-pack advertisement); `workspace-failed` answers `409 workspace-failed` (non retryable); without one of these modes it is `501 not-implemented`. |
| AI | not implemented | Private routes. Bearer JWT is validated before the mock answers `501 not-implemented`. |

The private-route filter reads `Authorization: Bearer <token>` and runs the checks in order: missing
or unknown token (`session-token-invalid`), session of the path (`access-denied` 403), revoked
(`session-revoked`), ended or lifetime elapsed (`session-expired`), scope (`access-denied`), attempt not
in progress (`attempt-not-active` 409). Refresh and logout are public and authenticate the device
signature instead. Errors are `application/problem+json` with `timestamp, status, error, message,
type, detail` and `type = https://tpi.utn.frc/errors/<slug>`; messages never echo what the client sent.
Tokens are stored only as SHA-256 hashes and are never logged. The `Date` header carries the mock's
own clock, which tests and demos can skew.

## Control endpoints (dev only)

| Call | Effect |
|---|---|
| `POST /__mock/pairing-code {attemptId?}` | Issues a code like the web side and returns `{code, expiresAt, launchUri}`. Attempt `1001` exists by default. |
| `POST /__mock/mode {mode, retryAfterSec?, times?}` | `rate-limited` (Retry-After, optionally for the next N exchange/renewal requests), `assessment-disabled`, `app-version-unsupported` stay on until `normal`. `session-revoked` and `session-expired` are one-shot: they end the live sessions now. |
| `POST /__mock/mode {mode, retryAfterSec?, holdMs?, times?}` with a **gateway mode** | The API gateway (or nginx) answering by itself, before the backend: see "Gateway failure modes" below. |
| `POST /__mock/mode {mode: "drop-after-effect", drop?, holdMs?, times?}` | Applies an exchange or a renewal and then LOSES the answer: see "Lost answers" below. |
| `POST /__mock/supersede {attemptId?}` | Revokes the active session as superseded (the app sees `session-revoked`). |
| `POST /__mock/clock {offsetMs}` | Skews the server clock (signing window, code and token expiry, `Date` header). |
| `POST /__mock/attempt {attemptId?, state?, eligible?, deadlineInMs?}` | Changes an attempt (`SUBMITTED`, not eligible, deadline). |
| `POST /__mock/authoring-code` | Issues a single use code for the professor deep link (`tpi-assessment://author?code=...`) and returns `{code, expiresAt, launchUri}`. The fixed dev code `DEVP-ST22` is always valid. |
| `GET /__mock/state` | Sessions, events and the challenges created so far (files and commits of each template), without tokens, hashes or keys. |
| `POST /__mock/reset` | Back to the initial state. |

The `stack` of the exchange response is the real example stack of the app
(`apps/desktop/src/main/example-stack.ts`), sent as the snake_case object of the wire. These switches
make the exchange resemble the real backend or the near future:

- `MOCK_STACK=node` hands out the Node example stack (alias `node`, a real pullable digest) instead of
  the Maven one, to try `tpi-run node` / `npm` end to end.
- `MOCK_STACK=composed` hands out the Java + Node stack from the canonical backend T01 fixture,
  [`fixtures/exchange-response-java-node.json`](fixtures/exchange-response-java-node.json).
  The fixture is copied byte-for-byte (SHA-256
  `c19028c0877056a8c865fb21bfd4e726fbe27a0750c7697d8ee3a6abee5383ad`); do not reformat it.
  Only its `stack` is reused: session credentials, repo URL and timestamps still come from the live
  mock exchange. It declares aliases `maven` and `node`, pinned images, an empty `services` and one
  `ports` entry for the `frontend` that names the `node` toolchain (HU24-A, `ports[].toolchain`).
  The Desktop validates that port and does not publish it: its toolchain's own run does (HU24-B).
  `npm run demo:setup` now exercises this composed stack by default; `npm run demo:egress` selects
  `maven` by alias from it for its curl/bash network probes.
- `MOCK_STACK=placeholder` hands out the fixed stack of the backend mock M4 (`maven@sha256:0123...`, a
  digest that does not exist, plus `repo.maven.apache.org`). The app only runs it behind the
  development flag `TPI_DEV_STACK_SUBSTITUTE=example` (`example-node` substitutes the Node example
  stack instead).
- `MOCK_STACK=multi-backend` hands out a v2 stack (`schema_version: 2`) with two previewable
  backends, to try one integrated preview tab per backend: `api` and `java-backend` (`HTTP_SERVICE`, container
  port 8080, `preview: true`, `preview_path: /swagger-ui/index.html`, `host_publication: AUTO`, `npm run serve`),
  `web` (`BROWSER_DEV_SERVER`, 4200, `npm start`) and `javascript-backend` (`CONSOLE`). `MOCK_STACK=multi-backend-2fe`
  adds a second dev server, `angular-frontend` (4201). The repository is
  [`fixtures/repository/multi-backend`](fixtures/repository/multi-backend): one zero-dependency Node server per
  component (`node server.mjs`, no `npm install`, no registry egress), each backend page at
  `/swagger-ui/index.html` prints its component name so two tabs are distinguishable. Backends run `npm run serve`,
  never `npm start`, which Runner classifies as a frontend run. PowerShell:
  `$env:MOCK_STACK = "multi-backend"; npm run mock:server` (or `"multi-backend-2fe"`).
- `MOCK_AI_BUDGET=used/max` (e.g. `1/5`; just `3` or `3/inf` for unlimited consultations) makes the exchange carry `ai_budget`, so the robot wear and the ring of the chat can be tried by hand: restart the mock with another value to move the budget. Unset: the attempt has no budget.
- `MOCK_ROBOT_SKINS=owned:red,gold|equipped:red` sets the robot skins of the mock student (names `blue`, `red`, `silver`, `gold`; both parts optional; default: owns nothing, wears blue). The private routes `GET .../sessions/{id}/robot-skins` and `PUT .../sessions/{id}/robot-skin` (body `{ "skin_id": "ROBOT_SKIN_GOLD" }`) answer from it; equipping a skin that is not owned gives `403` with `code: robot-skin-not-owned`. Restart the mock to reset what was equipped.
- `MOCK_ATTEMPT_ID=1` also delivers `attempt_id` (the attempt of the code) and `attempt_deadline` (the
  attempt's deadline, an ISO instant; `expires_at` stays the token expiry). The backend may not have
  deployed them yet (design request D8): without them the app binds the workspace to the session and
  has no attempt deadline.

## Professor authoring (PROVISIONAL, stage 1)

The app only uploads content to a challenge that already exists. Names live in
`packages/contracts/src/challenge-authoring.ts` (`CHALLENGE_ENDPOINTS`). Everything under
`/api/practical-challenge` that is not public needs the `X-Authoring-Token` header (`401
authoring-token-invalid`) and `X-Assessment-Contract`.

- **AUTH MOCK**: `POST /public/authoring/sessions {code}` exchanges the code of the `author` link. The answer
  carries the fixed opaque token **and the Motor context**: `{authoringSessionToken, expiresAt, role:
  "PROFESSOR", challengeId, courseId, metadata: {title, difficulty, type, language, statement?}}`. The
  exchange also **seeds the challenge as already created** (`motor-1`, `motor-2`, ...: one per exchange; course
  `course-1`, a sample metadata). Codes are single use (`404 authoring-code-invalid`, `409
  authoring-code-used`, `410 authoring-code-expired`); `DEVP-ST22` always works. There is no Motor id endpoint.
- `POST /challenges/{id}/template/sync` (imitates the backend; the only POST the app makes). Body `{files:
  [{path, content}], deletedPaths?}`. `404 challenge-not-found`; `422 template-invalid` (unsafe path, a
  `tests/**.json` that is not `{name, input, expectedOutput}`); **`422 template-incomplete`** unless, after
  applying the files and the deletions, the template has `consigna.md`, at least one `starter/*` and at least
  one `tests/public/*.json`. `200` with `{commitSha, branch, committedAt}` (the sha changes with the content;
  branch `challenge/<id>`).
- `POST /challenges` is **kept but NOT used by the app** (in case the team decides that the app creates the
  challenge). Body `{challengeId?, courseId, title?, statement?, difficulty?, type?, language?}`: a hand-off
  (`challengeId` + `courseId`) or the complete payload; difficulty `BASIC|MEDIUM|ADVANCED`, type one of the 6
  real ones, language `JAVA`. `422 challenge-invalid`, `409 challenge-already-exists` (also for a challenge that
  an exchange seeded), `201` with `{id, challengeId, courseId, title, statement, difficulty, type, language,
  createdAt}`.

Fixtures: `authoring-launch-{request,response}.valid.json` (the response has the Motor context),
`template-sync-request.{valid,incomplete}.json`, `template-sync-response.valid.json`,
`challenge-create-request.{valid,handoff,invalid}.json` and `challenge-create-response.valid.json` (only for
the unused `POST /challenges`).

## Gateway failure modes

The platform's API gateway answers some failures itself, before the request reaches the backend, with
its own problem types (`https://tpi.utn.frc/errors/<slug>`), and nginx in front of it answers with an
HTML page. These modes reproduce that on public and private assessment routes while the mode is on.
The control endpoints, the web-side pairing code route and
`/public/ping` are not affected. The request is refused BEFORE the exchange logic runs, so a refused
exchange never spends the pairing code.

| Mode | Answer |
|---|---|
| `gateway-429` | `429 too-many-attempts` (problem+json) with `Retry-After` (`retryAfterSec`, default 5). |
| `gateway-503` | `503 service-unavailable` (problem+json) with `Retry-After` (`retryAfterSec`, default 5): circuit breaker open or timeout. |
| `gateway-404` | `404 route-not-found` (problem+json): the backend route is not deployed. |
| `gateway-timeout` | Holds the request for `holdMs` (default 30 s, longer than the app's 10 s timeout) so the client times out. If the client waits that long it gets `503 service-unavailable`, like the gateway timeout. |
| `nginx-413` | `413` with an nginx HTML body, NOT problem+json (body above the 2 MB limit). |
| `gateway-502-html` | `502 Bad Gateway` with an nginx HTML body, NOT problem+json. |

Add `times: N` to apply the mode to the next N requests only and then go back to `normal` by itself,
which lets a test show recovery, e.g. `{"mode": "gateway-503", "retryAfterSec": 3, "times": 2}`. Without
`times` the mode stays until `{"mode": "normal"}` (or `/__mock/reset`).

```
curl -X POST localhost:8089/__mock/mode -d '{"mode":"gateway-503","retryAfterSec":3,"times":2}'
```

## Lost answers (`drop-after-effect`)

The nastiest failure of a session API is not an error: it is a request that reaches the server, changes
its state, and whose answer never comes back. `drop-after-effect` reproduces it on the two routes with
side effects, exchange (`POST /public/assessment/sessions`) and renewal (`.../token/refresh`): the
request is applied first, then the answer is taken away.

| Option | Effect |
|---|---|
| `drop: "close"` (default) | The socket is destroyed after the side effect: the client sees a network error. |
| `drop: "delay"` | The answer is held for `holdMs` (default 30 s, longer than the app's 10 s timeout): the client times out. If the client is still waiting after `holdMs`, it gets the answer. |
| `times: N` | Only the next N exchange or renewal requests; then back to `normal` by itself. Without it the mode stays until `{"mode": "normal"}`. |

A dropped request appears in `requests()` with status `0` (nothing was delivered). What it does to the
client:

- **Renewal.** The server rotated the token, so the client still holds the previous one, which the
  backend accepts for 60 s more. The app retries quickly (three attempts after a jittered 1 to 5 s, with
  the old token and a later `signedAt`) and recovers. Two lost answers in a row cannot be recovered: the
  second rotation makes the server forget the token the client holds, and the session is lost
  (`lost-response.e2e.test.ts` shows both).
- **Exchange.** The single-use code is spent and the session it opened is `ACTIVE` on the server, but
  nobody holds its token. The student is told the code may have been used and to request a new one from
  the web; the new code is refused with `session-not-active` until the orphaned session ends
  (supersession, HU-04, or `POST /__mock/supersede` here).

The proper fix is on the server, see divergence 13 below.

## Tests and fixtures

`mock-server/test` runs over localhost with no Docker: `server.test.ts` exercises the routes and the
order of the checks, `gateway.test.ts` the gateway failure modes over raw HTTP, and `client.e2e.test.ts`,
`gateway.e2e.test.ts` and `lost-response.e2e.test.ts` drive the REAL client code (core use cases, the
`fetch` adapter and the Ed25519 device key) against the mock. `mock-server/fixtures/*.json` are the
valid and invalid wire bodies, a refresh signing vector and a launch-link list. They are read by the
mock server tests, the contracts tests (`pairing.test.ts`), the HTTP adapter tests
(`session-api-http.test.ts`), the device crypto tests (`node-device-crypto.test.ts`) and the fakes of
the core (`fakes.exchangeResponse()` is the valid exchange fixture, parsed with the contract schema),
so the unit tests of the core run on the same body as everything else (seed of the shared-fixtures
proposal F3d). The e2e tests compare what the client keeps with what the server put on the wire, not
with a constant the mock itself imports.

## Known divergences from shared-contracts

Found while following PR #77. They are reported to the owners; this repository does not edit
`shared-contracts`.

1. **Renewal and logout use signed request bodies.** Refresh takes `{signed_at, signature}` and returns
   `{session_token, expires_at}`; the old token lives 60 s more and the new token lifetime is capped by
   `deadline + flush grace`. Logout takes the same fields, uses its logout signing prefix, and answers
   204. Both signatures use the paired device key and share the strictly increasing time floor.
2. **`devicePublicKey` and `keyId` are under-specified.** CON-205 says SPKI-DER; the backend took only
   the raw 32 bytes of RFC 8032 and `keyId` is the lowercase hex SHA-256 of those bytes. Proposed for
   shared contracts 1.4-draft: the backend accepts both forms and normalizes to the SPKI-DER key (pending its
   merge). This app still sends the raw form; `feature/git-identity-spki` moves it to SPKI.
3. **`limits` has no shape.** PR #77 returns `{maxBatchBytes, maxEventsPerBatch, maxPayloadBytes,
   flushGraceSec}`; CON-204 only lists the values.
4. **Error slugs outside CON-600.** PR #77 emits `validation-error` (400), `malformed-request-body` (400),
   `assessment-not-configured` (503), `pairing-code-conflict` (409), `session-not-found` and
   `attempt-not-found` (404, dev helpers). `session-not-active` (409) is used when an attempt already has
   an active session, which CON-301/SES-003 describe as supersession.
5. **Scopes.** CON-300 and CON-208 require a `SUBMIT` scope; the PR #77 session has `INGEST`, `GIT`, `AI`.
6. **Order of the exchange checks.** The doc lists contract version, rate limit, body, consent. In the
   controller the body is deserialized before the service runs, so unreadable JSON, or a
   `consent.acceptedAt` that is not an instant, answers `malformed-request-body` before the contract
   check and the rate limit (inferred from `PublicSessionController`, not run against the backend). The
   the same holds for renewal: body deserialization, then contract header and signature checks. The
   mock follows the code.
7. **Refresh lifecycle behavior (backend PR #128).** Refresh requires an active session and a valid
   device signature. Revoked or ended sessions answer `session-token-invalid`; an expired JWT can be
   renewed while the session and attempt remain active because the device signature authenticates
   renewal. The private Bearer filter still returns `session-revoked` or `session-expired` as above.
8. **No cause on `session-revoked`.** Decision E (supersession message) needs the app to tell a
   supersession from an admin revoke or a logout. Resolved in the backend branch of shared contracts
   1.4-draft (pending its merge): `session-revoked` carries `revocation_reason` (`SUPERSEDED`, `LOGOUT`,
   `ADMIN`), and the mock answers it the same way (`/__mock/supersede` gives `SUPERSEDED`, the one-shot
   `session-revoked` mode gives `ADMIN`). The app shows a supersession in its own words and still
   handles an answer without the member as a plain revocation.
9. **Consent is only checked for shape.** The backend mock (M6) accepts any version and text hash and an
   acceptance up to 2 minutes in the future. Until HU-03 there is no check that `textHash` is a known
   text. The app stamps `acceptedAt` with its server time estimate so a wrong PC clock does not trip this.
10. **No server time in responses besides the HTTP `Date` header.** DSK-006 wants the offset from the
    `skewMs` of batch receipts (CON-203), which do not exist yet. The app uses the `Date` header as an
    interim measure; a `serverTime` field in the exchange and renewal responses would be more robust than
    relying on a header a gateway might rewrite.
11. **`SESSION_STARTED.sourceIp`** (CON-100) is not recorded by PR #77 (the source is only used for the
    rate limit).
12. **Docs.** `assessment-session.md` prints the signed text of a renewal with real line breaks inside
    the inline code; it should show `\n` explicitly, since the exact bytes matter.
13. **No idempotency for a lost answer (finding for the backend owners).** Exchange and renewal change
    the server state, and the app cannot tell "the server never got it" from "the server applied it and the
    answer was lost". Today: a lost exchange answer leaves the code spent and an `ACTIVE` session nobody
    holds, which blocks the next pairing with `session-not-active`; a lost renewal answer is only
    recoverable if a retry arrives within the 60 s overlap, and only once (the second rotation drops the
    token the client holds). The proper fix is server-side idempotency: a renewal repeated with the same
    `signedAt` (or the same request id) should answer the same new token instead of `signature-invalid`,
    and an exchange repeated with the same code, `installId` and public key should return the session it
    already opened. The client-side quick retry is a mitigation, not a substitute.

## SQL exercise mode (`MOCK_STACK=sql`)

Answers like Practical for an SQL attempt whose answer lives in Git: `exercise_kind: "SQL"`, `answer_path: "starter.sql"`, `attempt_id` and a stack without toolchains. It pairs the attempt `sql-1001` (the printed link already uses it) and serves `GET /assessment/attempts/{id}/sql` (exercise and a `students` table of five rows), `POST .../sql/run` (the server trial) and `POST .../sql/cancel`; the delivery is the usual `.../submit`. Running a script is NOT simulated: the app does it locally with the `sandbox-sql-h2` image.

In this mode the Git proxy is real: `git http-backend` serves a bare repository per attempt, seeded from `fixtures/repository/sql/` (`pom.xml`, `Main.java`, `README.md`, `starter.sql`), so the app can clone and push. The device challenge route answers, but the proof is not verified. Needs `git` on the PATH. Development only.
