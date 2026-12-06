# Practical launch preview (P01)

This profile runs the actual frontend with the existing cookie-backed mock login.
It does not contact real microservices, create repositories, or launch Desktop.
Commands contain a fictional image and pairing code: do not execute them.

In PowerShell, start these commands in separate terminals at the repository root:

```powershell
$env:PRACTICAL_LAUNCH_MOCK = '1'
node mock-server/server.mjs
```

```powershell
npx ng serve --host 127.0.0.1 --port 4200 --proxy-config proxy.conf.practical-mock.cjs
```

Open http://localhost:4200/login and sign in as `usuario1@example.com`,
password `alumno123`, second-factor code `000000`. Then open
http://localhost:4200/challenges/practical/attempts/demo-launch.

Other attempt IDs exercise the existing UI states:

- `demo-connected`: connected Desktop session.
- `demo-closed`: submitted attempt.
- `demo-error`: code generation fails and offers recovery.
- `demo-expired`: generated code expires after five seconds.
- `demo-no-short`: the code response has no short launch command, so the screen shows only the long commands.

Every other attempt also gets a fictional short command per system (`https://preview.invalid/...`).
Those commands are placeholders: do not execute them.

## Instant launch and repository chip

To run beside another preview, set the mock port (default 8001) before starting the mock and the
dev server; the proxy profile reads it too, and `ng serve --port` picks the front-end port. Two
env names are accepted, so this recipe and the practical authoring preview keep working when the
branches meet: `MOCK_SERVER_PORT` (this preview) and `MOCK_AUTH_PORT` (the authoring preview);
`MOCK_SERVER_PORT` wins when both are set. A missing, empty or non-numeric value falls back to
8001 in both the mock and the proxy, so the two always target the same port.

```powershell
$env:PRACTICAL_LAUNCH_MOCK = '1'; $env:MOCK_SERVER_PORT = '8302'
node mock-server/server.mjs
npx ng serve --host 127.0.0.1 --port 4302 --proxy-config proxy.conf.practical-mock.cjs
```

The mock also answers the start flow (`/api/roadmap/.../eligibility` and
`POST /api/engine-challenge/challenges/{id}/intentos`, 2.5 s like a slow Motor). Challenge ids:

- `demo-slow`: opens `demo-provisioning`, whose `workspace_status` is PROVISIONING for 6 s and then READY.
- `demo-slow-failed`: opens `demo-failed` (FAILED chip and the start-again callout).
- `demo-slow-no-fields`: opens `demo-launch`, whose session status has no `workspace_status`: tolerance test for a backend that does not send the field (no chip).
- `demo-exhausted` (409) and `demo-unavailable` (503): the preparing screen shows the refusal with a retry.

Attempts `demo-failed` and `demo-null` can also be opened directly to see FAILED or an explicit `null`.
The preparing screen needs a start in flight, so it is reached from the roadmap or the course
resources, not by typing `/challenges/practical/launch/...`.

The profile supports the launch page, not the entire roadmap or other domains.
Restarting the mock clears its sessions. Without `PRACTICAL_LAUNCH_MOCK=1`,
the practical endpoints are not installed. Production configuration is unchanged.

Run the mock checks with `npm run test:mock`; it runs `node --test` on both spec files and is part
of `npm run verify` too. A new `mock-server/*.spec.mjs` has to be added to that script by hand
(`node --test` only expands globs from Node 21).

## Review notes

The P01 change preserves the existing Windows execution contract and the container's
pairing, expiry, polling, failure and focus handling. It does not include the OS
selector (#10338), background repository preparation (P02), or the unmerged #599
appearance transfer. Its edits avoid the command builder changed by #599.

Static Impeccable audit: instructions now introduce prerequisites before code
generation, explain terminal actions in order, and place manual pairing in the
kit disclosure. Layout and typography use the institutional tokens; code blocks
retain their copy controls. Existing countdown styling is tracked in
[UI Kit #144](https://github.com/2026-P4-FE/2026-PIV-TPI-UI-KIT/issues/144).
The UI review reports no new harness blockers or suggestions on changed lines.

Nielsen severity scores from code inspection (0 = no identified issue, 4 = critical):
status 1 (request action retains the existing disabled state), vocabulary 0,
control 0, consistency 1 (countdown workaround), prevention 0, recognition 0,
efficiency 1 (Windows-only contract), minimalism 1 (supplementary help retained),
recovery 0, help 0. These scores are not user-test results.

Native-browser screenshots and review notes are in
[`docs/review/practical-launch`](../docs/review/practical-launch/README.md).
HTTP checks of the actual dev server confirm the page, cookie-backed login,
attempt context and mock code response. NVDA, measured contrast and live Desktop
execution remain unverified; the mock does not prove real pairing.
