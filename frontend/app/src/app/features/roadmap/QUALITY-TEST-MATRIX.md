# Roadmap selection and local preference regressions

Scope: the initial helper tests started on develop `20f3a8d3a`; the published audit batch was
integrated onto `85c4c482b1`. The batch includes production fixes, tests and documentation in
`features/roadmap` and the Roadmap-owned sibling `features/ranking`. Shared infrastructure
and other groups' modules were unchanged in the initial published head `03deccb8b`.

| Helper                    | Added regression cases                                                                                                                | Ownership/limits                                                                      |
| ------------------------- | ------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------- |
| `rankingRoadmapSelection` | Student retains an available selection; falls back to primary/first/none; staff retains an explicit selection or the course-wide view | Caller supplies authorized/visible choices; this helper is not an authorization check |
| `RoadmapSelection`        | Initial primary selection; selected roadmap belongs to its course; another course replaces it; selecting primary clears it            | Route-scoped state, independent of local browser storage                              |
| View preference           | Default list; switching cards/list; invalid saved value; failed read/write; absent storage                                            | Cosmetic preference only; no identity, permission, or credential persistence          |

There are 16 new regression cases across three spec files. Tests distinguish a missing local
spec from missing behavior coverage; these helpers were selected after reading their code
and searching existing specs, rather than by filename alone.

## Content reference discovery

The retained production change uses the existing activitiesOf traversal to include nested
subsection references in listed roadmaps. PATCH operations remain serial and the actual
case-converter interceptor verifies content_id on the wire.

Review of published head 03deccb8b identified a regression: propagating a list failure can
leave a newly published HTML version behind because the existing Courses consumer publishes
before discovery and does not compensate discovery errors. That behavior change is withdrawn.
The existing primary-route fallback on list errors is retained; it does not guarantee complete
cross-roadmap discovery. Individual roadmap-read errors can still leave a published version
behind in Courses. That pre-existing compensation problem is deferred; Courses is unchanged.

Nine service cases cover HTTP/transport fallback, failure of the fallback itself, nested
references across multiple maps, individual read failure, serial writes and empty writes.
A separate Roadmap-owned integration case uses the real HTML replacement consumer to check
that a failed list followed by a successful primary read retains its existing successful flow.
It does not claim to solve cleanup when the primary read also fails.

The earlier 24-case run on base 20f3a8d3a is historical evidence only. The revised discovery
and integration tests require a new run; prior publication results do not certify this revision.

## Session view isolation

`RoadmapRoleService` is root-scoped. Its test-only `enterAs` override previously took precedence
over the current session role, so a test preview could survive demoting/clearing that session.
No production caller currently selects this override: there is no browser control to exercise
it. The guard is defensive hardening of that API, not a demonstrated production authorization
or view-switching incident. Backend permission enforcement remains unchanged.

Eight additional cases cover existing teacher/admin/gestor mapping, student refusal, staff
preview switching, session demotion and clearing. They passed within the 32 tests in five suites
of run `roadmap-quality-13fbd17ca1294fb49a9440218e8dad5d`, with frontend controls also passing.

## Late layout conflict recovery

The layout store uses a generation to separate editors/maps. A save that receives a late 412
now checks that generation before its recovery GET. The old implementation already rejected
the stale save after that GET, so this guard removes an unnecessary late read; it does not
newly prevent a stale write. Current-editor merge/retry behavior is unchanged.

Two new cases exercise a late conflict after configure switches maps and after the editor is
destroyed. The expanded suite passed all 17 tests in run
`roadmap-quality-2c1938edf72040ffa205e13b2e89994a`, with frontend controls passing. Backend was
not rerun in that command; its 23 outbox/claim tests passed separately in
`roadmap-quality-6055a4b8d657452f919355289df06ce5`.

Request DTOs use camelCase inside the application. The existing shared case-converter
interceptor serializes HTTP bodies as snake_case and maps responses back. Internal field
names alone do not establish a wire-contract bug and must not be changed without checking
that interceptor. This block does not modify DTOs or shared interceptors.

Frontend `verify` currently runs lint/contract/commit controls; focused suites run separately.
The first five suites and the expanded layout suite passed in their recorded runs. Ranking
audio also passed within 68 tests in `roadmap-quality-8af5e7992ce849148574e93e2dfee19c`.
The frontend was subsequently fast-forwarded to develop `85c4c482b1`; earlier results do not
certify that integrated base. The publication script reruns the affected suites and controls. No local
production build is required or permitted.
The user runs the combined validation script with the agreed memory and worker limits.
