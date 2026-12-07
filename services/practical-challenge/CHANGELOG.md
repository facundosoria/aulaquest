# Changelog

## Unreleased - cohort access and practical copy

- feat(challenges): `ADMIN` sees and edits every practical challenge of its organization, next to the creator of a
  challenge without a cohort and an assigned `PROFESSOR`/`GESTOR` of its cohort; `PROFESSOR_READ_ONLY` keeps read-only
  access. The statement, template files and sync, template validation, content status, reference solution and challenge
  detail share `ChallengeAccessPolicy`; template validation no longer loads a challenge by creator only. Courses
  unavailability stays a retryable `503 teaching-membership-unavailable`.
- feat(copy): `POST {private-path}/internal/challenge-copies` lets Motor copy a practical challenge into another
  challenge with a new Git repository, the public template, the private tests and the latest reference solution. It is
  service-only (`MS` plus `practical-challenge.challenge-copy.write`, source and token organization must match, optional `destination_course_cohort_id`), idempotent by `destination_challenge_id`, records
  `source_repo`/`source_commit`, never touches the source repository or attempts, and leaves a `cleanup_pending` marker
  instead of publishing an incomplete destination (`V230__practical_challenge_copies.sql`). `source_revision` is a 40-hex commit or a published revision number, resolved to its commit and refused (`409
  PRACTICAL_CHALLENGE_COPY_REVISION_CONFLICT`) when unknown or stale; an `IN_PROGRESS` copy older than 30 minutes is taken
  over by a retry; `ADMIN` is limited to the organization of the challenge. See
  `docs/app_doc/practical-challenge-copy.md`.

## Unreleased - server-side search and pages for the review tables

- feat(integrity): `GET /courses/{courseId}/attempts/integrity` accepts `search` (student or attempt id), applied in SQL with the cursor and the order by attempt id unchanged.
- feat(retest): `GET /assessment/challenges/{challengeId}/retest-candidates` accepts `page`, `size`, `sort`, `outdated` and `search`
  and then adds `page`, `size`, `total_elements` and `total_pages`. Without parameters the answer is the same whole list as before;
  `retest-plan` and the batch request still read the whole list. No `RESOURCE_CHANGED` event is emitted (push is suspended).

## Unreleased - practice deadline upload

- fix(assessment): opted-in Desktop sessions can reserve a commit at the same cutoff used by the deadline worker.
  Flyway V229 stores the claim and its fallback, and lifecycle status reports the frozen submission.

## Unreleased - robot skins bridge

- feat(robot-skin): `GET .../assessment/sessions/{sessionId}/robot-skins` and `PUT .../robot-skin` let the desktop read and
  equip its robot skin through Practical, which calls the Roadmap and the Market with service tokens. The refusals
  carry a stable `code` (`robot-skin-not-owned`, `unknown-robot-skin`, `robot-skin-unavailable`), the read is
  `Cache-Control: private, no-store`, and the Roadmap scopes are `roadmap.robot-skins.read` and `.write`.

## Unreleased - Linux launcher advice when xhost is missing

- fix(launch): the `APP-E15` fix and the "window does not appear" hint of the Linux launcher no longer assume `xhost`
  is installed: they first name the package that brings it (`x11-xserver-utils` on Debian/Ubuntu, `xorg-xhost` on
  Arch, `xhost` on Fedora), in ES, EN and PT (#672).

## Unreleased - retest plan, cohort overview and finished notice

- feat(retest): `GET .../challenges/{id}/retest-plan` tells what a retest would run now (outdated, sandbox only, may
  need the AI, most AI calls, skipped by reason) and `GET .../cohorts/{id}/retest-overview` gives the retest state of
  every challenge of a cohort in one read.
- feat(retest): the reason of a retest is optional (the system writes `Revision N published`), and the professor no
  longer chooses the AI policy or the rubric mode: asking for a batch authorizes the AI spend.
- feat(retest): the worker queues `PRACTICAL_RETEST_FINISHED` once per batch when it finishes
  (`challenge_retest_batches.finished_notified_at`, V224), with the organization of the batch. See
  `docs/app_doc/challenge-retest.md`.
- fix(retest): the plan offers nothing when the challenge has no tests version to run against, the same case the
  request refuses.
- fix(retest): the worker backs off from an AI reinference it cannot start (30 s doubling to 1 h, V225
  `ai_authorization_attempts`/`ai_authorization_next_at`) and gives up after 6 tries with one warning; the manual
  `authorize-ai` still tries. Batches with a submission still queued or waiting for the sandbox are not rescanned for
  their announcement.
- docs: idempotency of `POST /retest-batches` against the decided policy and rubric, the rubric section, the
  camelCase exception of `PRACTICAL_RETEST_FINISHED`, and the error contract (`challenge-already-published` no longer
  answered; `TEMPLATE_NOT_CERTIFIED`, `OPERATION_REUSED`, `REVISION_RACE`).

## Unreleased - editing a published challenge (publication revisions)

- feat(publication): a published practical challenge can be edited. A freeze with other content appends the next
  revision (`practical_publications.revision_number`, V222) instead of answering `CHALLENGE_ALREADY_PUBLISHED`, and
  the authoring writes (web editor, legacy statement, teacher Git push) are no longer refused with
  `PRACTICAL_CHALLENGE_ALREADY_PUBLISHED`. Only a `main` certified free of private files is frozen
  (`TEMPLATE_NOT_CERTIFIED`).
- feat(attempts): an attempt is built from the revision the Motor named (`attempts.requested_publication_id`, V223):
  its commits and baseline, not the commits a professor may be editing, and it is graded with that revision's tests.
  See `docs/app_doc/practical-publication.md` (*Revisions*).

## Unreleased - retest by the teachers of the cohort

- fix(retest): the retest routes follow `ChallengeAccessPolicy` instead of a creator-only rule. A teacher of the cohort
  reads the candidates and batches; a professor or coordinator of the cohort asks for, authorizes, retries and confirms
  them; a read-only teacher gets `403` on those writes. Permission codes and legacy roles are unchanged.
- feat(retest): each attempt of a batch carries `stage` (`WAITING`, `RUNNING`, `AWAITING_AI`, `READY`, `FIRST_GRADED`,
  `FAILED`, `SKIPPED`, `SETTLED`), the classification the summary counts, so the screen can say where it stands.
  See `docs/app_doc/challenge-retest.md`.
## Unreleased - stack seed selects the frontend

- feat(composition): a new stack challenge with a JavaScript or TypeScript frontend is seeded with `["api","web"]` in its private evaluation and the web starter hidden test under `tests/components/web/tests/hidden/`. No web suite is added and `tests/grading.yml` is untouched: `web` scores 0 (warning `COMPONENT_NOT_SCORED`) until the professor adds a suite in the execution-and-limits screen. Angular keeps `["api"]`; already provisioned challenges are not changed. See `docs/app_doc/fullstack-provisioning.md`.

## Unreleased - IDE tutorial flag

- feat(challenge): a practical challenge can be the IDE tutorial (`practical_challenges.ide_tutorial`, V220, default false). The
  creation request accepts `ide_tutorial`; a hand-off takes it from the engine's authoring context and a variant inherits it
  from its base. The session exchange answers `ide_tutorial: true` only for the tutorial (omitted otherwise, `exercise_kind` is
  untouched) so the desktop opens its wizard. It is an interface signal only: the engine cuts the rewards. See
  `docs/app_doc/ai-assistant-endpoint.md`.
## Unreleased - launch script with the installer's format

- feat(launch): `run.sh`, `run.ps1`, `open.sh` and `open.ps1` print the AulaQuest banner and check whether Docker already has the exact pinned image; when it does not they run the installer first (the shared `install-core.*.tpl`, the same text `install.sh` / `install.ps1` now paste in) and then start the app. The whole run uses the installer's format: numbered steps, `[OK]` / `[!]` / `[X]` lines, `APP-Exx` blocks with how to fix them and a spinner while the app starts. An installed image is no longer pulled again.
- feat(launch): new codes `APP-E14`..`APP-E20` (app already open, no display, no browser sandbox, no user switch, early stop, WSL below 2 GiB, unusable pairing code) and warnings `APP-W05`..`APP-W08` (WSL settings), in `install-messages_{en,es,pt}.properties`.
- feat(launch): `lang=en|es|pt` on `run.*`, `open.*` and `POST .../pairing-codes`; the pairing and open one-liners carry it (`&lang=` / `?lang=`). Missing or unknown means English, as before.
- feat(launch)!: the Linux launcher is bash and its one-liners pipe to `bash` instead of `sh`. It no longer has a macOS branch (Docker Desktop and XQuartz): a Mac uses only the app that needs no Docker, and on a Mac the installer stops with `APP-E01` and points to the macOS tab.
- feat(launch): the macOS app installer (`install-vm*.sh`) prints the AulaQuest banner, the steps and the error blocks of the Docker installer, with new codes `APP-E21`..`APP-E25`, and takes `lang=en|es|pt`; `install-command` and the `vm` pairing answer carry it (`?lang=`). It is still POSIX `sh`.
- fix(launch): on Linux, when `docker info` fails on the current context the installer tries the system engine, the rootless socket and Docker Desktop, and uses the one that answers. When docker points at Docker Desktop, the error is explained with what the system engine said (`APP-E04` stopped, `APP-E05` no permission), or `APP-E26` when the computer has no engine of its own. `APP-E04` / `APP-E05` show docker's own message, and the `APP-E04` fix is `sudo systemctl enable --now docker`, so it also starts with the computer.
- fix(launch): on Linux the IDE cannot open its window from Docker Desktop (its engine runs in a virtual machine the X11 socket does not reach). When docker points at Docker Desktop and the system engine (or the rootless one) answers, the launcher uses it; when only Docker Desktop is up it stops with the new `APP-E26` and how to install Docker Engine next to it.
- fix(launch): on Linux, when the user running the launcher is uid 1000 (the user of the IDE) and `xhost` is present, `run.sh` allows that local user on the X server before it starts the IDE; an IDE that stops because the X server refused it or was not found (`Authorization required`, `Missing X server`, `cannot open display`) now ends in `APP-E15` with the `xhost` steps instead of the generic `APP-E18`, and blank docker lines are no longer printed.
- feat(launch): the error blocks no longer end with "More help: AulaQuest > IDE > Frequent errors" (that page is gone); `label.help` is removed from the bundles.
- fix(launch): `run.ps1` no longer prints a stray `True` when it puts the student's `.wslconfig` back after a failed launch.
- feat(review): the reviewer launcher (`/public/review/launch/run.*`) uses the same format, installer and `lang` as the student one; it asks for the review code and ticket after the install, so a long download cannot outlast the code, and its notes speak of the review code (`review.note.*`).

## Unreleased - desktop reviewer mode

- feat(review): `GET /attempts/{attemptId}/review-package` returns the frozen submission of the attempt (commit, stack, test summary) and `POST /attempts/{attemptId}/review-sessions` issues a one-time code for the assigned teacher, valid for `app.assessment.review.code-ttl` and replaced by the next one; only the HMAC is stored (`V215__assessment_review_sessions.sql`).
- feat(review): `POST /public/review/sessions/{code}/exchange` trades the code for an opaque review token and the `review_package` of the attempt (attempt, frozen commit, stack and the archive URL as a gateway path). The code is consumed once; the token is stored as a SHA-256 and lives for `app.assessment.review.token-ttl`.
- feat(review): `GET /public/review/sessions/{reviewId}/archive` serves the ZIP of the frozen submission with the review token, filtered by the archive policy (hidden tests, `.git`, `.env`, keys and hidden folders out, `.mvn` kept, binaries unpacked) and announced with its SHA-256 and size, which the desktop verifies before extracting.
- feat(review): authoring with the review token: line comments with an optional suggestion, publish of a code review round that the web review shows, correction cases and the template diff.
- feat(review): `run.ps1` and `run.sh` start the desktop in reviewer mode with `TPI_REVIEW_CODE`, next to the existing pairing launcher.
- docs(review): `docs/app_doc/attempt-review-desktop.md` documents the code, the exchange, the archive policy and the authoring routes; `docs/api_doc/swagger.json` is regenerated.
- fix(review): the archive keeps the build dotfiles (`.npmrc`, `.nvmrc`, `.babelrc`, `.editorconfig`, `.gitattributes`, `.dockerignore`) and sanitizes the `.npmrc`, so a submission builds the way it did for the student without sending registry credentials.
- fix(review): a second review code for the same frozen submission reuses the stored ZIP (`V216__reuse_review_archives.sql`) instead of reading Git again; the archive policy version invalidates the reuse when the policy changes.
- feat(review): `ReviewRetentionSweeper` deletes archives after 14 days and sessions after 90, configurable with `app.assessment.review.archive-retention` and `session-retention`.
- fix(review): the authoring state says whether the template diff was cut (`template_diff_truncated`) instead of returning a bounded diff the desktop cannot tell apart from a complete one.
- fix(review): the one-line launcher no longer carries the review code in its URL: the script asks for it on the terminal and forwards it with `docker run -e TPI_REVIEW_CODE`, so an access log or a proxy never sees it.
- fix(review): the review code lives 15 minutes by default (`app.assessment.review.code-ttl`), and every issue and exchange writes an audit line with the attempt and the teacher, never the code or the token.
- feat(review): `POST /review-sessions` answers a short signed `review_ticket` (attempt, teacher, code hash, three minutes) and the exchange requires it in `X-Review-Ticket`. A leaked code without its ticket starts nothing, and only an authenticated teacher session can mint one; the token now lives 30 minutes.
- fix(review): the desktop reviewer mode leaves the round as a **draft** instead of publishing it; the web, with the teacher session, publishes it, so a leaked code or ticket cannot publish a review in the teacher's name.


## Unreleased - published code comment revisions and summaries

- feat(review): allow the authoring professor to edit or logically retract their published code
  comments via `PATCH|DELETE /assessment/attempts/{attemptId}/code-reviews/published/comments/{commentId}`
  using optimistic concurrency (`expected_revision`, starting at `0`), backed by append-only
  `attempt_code_comment_revisions` (`V218__attempt_code_comment_revisions.sql`). Original sealed
  `attempt_code_comments` rows remain immutable; teacher reads keep retracted comments flagged with
  `retracted_at`, while student and shared `/published` reads omit them.
- feat(review): allow professors to group 1..50 published, non-retracted comments into ordered
  summaries via `POST /assessment/attempts/{attemptId}/code-reviews/summaries` and
  `PATCH|DELETE /assessment/attempts/{attemptId}/code-reviews/summaries/{summaryId}` guarded by
  `expected_version` (starting at `1`), backed by `attempt_code_review_summaries` and
  `attempt_code_review_summary_comments` (`V219__attempt_code_review_summaries.sql`). Student
  projections (`MyCodeReviewSummaryResponse`) omit `author_id` and `version`, filter retracted
  comments from `comment_ids`, and retain summaries with zero visible comments.
- fix(regrade): `AttemptRegradeService.request` rejects a new regrade (`409` `regrade-conflict`) of a review with
  post-publication comment revisions (`AttemptCodeReviewRepository.hasRevisions`); stored regrades still read the
  original comments.
- docs(review): document published comment revisions, summaries, and OpenAPI contract in
  `docs/app_doc/published-comment-revisions-and-summaries.md` and `docs/api_doc/swagger.json`.

## Unreleased - dynamic WSL memory for the launch script

- feat(launch): `run.ps1` no longer writes a fixed `memory=5GB`: it writes `memory=<n>MB`, the ceiling of this computer, min(6 GiB, RAM - 2 GiB) and never below 2 GiB, from `Win32_ComputerSystem.TotalPhysicalMemory` (`TPI_TEST_TOTAL_RAM_BYTES` replaces it in tests). `swap=2GB` and `[experimental] autoMemoryReclaim=dropCache` stay.
- feat(launch): the memory check uses the band [ceiling x 0.93, ceiling] of that ceiling instead of 4992899481..5368709120, and a smaller VM of at least 2 GiB (the student's own settings) counts as usable, with no restart offered.
- feat(launch): the restart of WSL is offered, never required: a declined restart, a missing `wsl`, a Docker Desktop without the `docker desktop` command, a settings file that does not set the limit (`WSL_STANDARD_MISSING`) or a restart after which WSL still lacks it are now warnings, and the app is launched anyway. Only a VM below 2 GiB (`WSL_TOO_SMALL`, outside the band of a 2 GiB ceiling) or a daemon that does not come back after the restart stop the launch with the code unused.
- feat(launch): the VM page cache goes back to Windows: right after a successful pull (or the use of the installed image) and every 60 s from the hidden watcher while the app is open (`TPI_RECLAIM_SECONDS`), `wsl -d docker-desktop --exec sh -c ...` runs `sync`, `drop_caches=1` and `compact_memory`, always, with no threshold on `Cached` (the app downloads its heavy toolchains after the launch, so a threshold left ~2 GB cached just below it; dropping every 60 s did not slow the builds down). The watcher reclaims one last time when the app closes, while Docker still answers (the VM of Docker Desktop keeps running, and its cache stayed). Errors of `wsl` are ignored and a hung call is killed after 30 s. The watcher now starts on every launch whose app is up, also when the launch did not write `.wslconfig`.
- feat(launch): the `tpi-desktop` container gets a guarantee and a high safety cap instead of a tight limit: `--memory-reservation=512m --memory=2g --memory-swap=2g` (was `--memory=1536m --memory-swap=1536m`), on Windows, Linux and macOS.
## Unreleased - assistant usage budget

- feat(assistant): a challenge can fix an optional per-attempt budget of assistant turns (`max_turns`,
  null for unlimited) and the teacher sees how many turns and steps each attempt used. The limit is
  copied into the attempt when it opens (V214), the enforcement runs before the idempotency key is
  reserved and before the model, serialized per attempt with a row lock, and a new turn over the limit
  is rejected with `403 ai-policy-denied` (`TURN_BUDGET`). Steps are a metric only and have no
  per-attempt cap. `ai_budget {turns_used, turns_max, steps_used}` travels in the exchange, the submit
  answer and the AI usage evidence, and every answered step carries `X-AI-Budget-Turns-Used`,
  `-Turns-Max` and `-Steps-Used`. New `GET|PUT /challenges/{challenge_id}/assistant-usage-budget`
  (`practical-challenge.rubric.read` / `.write`).
- docs(assistant): `docs/app_doc/ai-assistant-endpoint.md` describes the budget, the turn identity and
  the limits that do not apply to it.

## Unreleased - workspace context for the AI assistant

- feat(assistant): the ASSISTED and AGENT system prompts get a compact "Workspace context" block built from the stack of the attempt (the frozen composition for version 2): each component with its function, runner, `http://<id>:<port>` address, API preview and dependencies, plus fixed guidance that components run in their own containers (ports never collide, never stop one to start another), the `TPI_SERVICE_<ID>_URL` / `TPI_API_TARGET` variables and the desktop tools that exist for that stack (API tab, preview window with DevTools, `tpi-run`). It carries structure only, is capped at 2400 characters, is identical between the steps of a turn and is absent when the stack cannot be built; SOCRATIC_TUTOR and NONE never get it. No contract, schema or configuration change.
- docs(assistant): `docs/app_doc/ai-assistant-endpoint.md` describes the block, its source and its limits.

## Unreleased - criterion and dimension grade adjustments

- feat(grading): `POST /assessment/attempts/{attemptId}/grade-adjustments` supports partial `criteria` and
  `dimensions` score edits (mutually exclusive with each other and with `quality`, requiring `expected_revision` and
  a non-blank `reason`), alongside existing global `quality` adjustments.
- feat(grading): resolves the current baseline from the latest revision with a snapshot (even across intermediate
  global revisions) or from the frozen `ANNOUNCED` correction (`grading_plan_publications` with 12-decimal
  `AnnouncedPlanWeights`, standalone LLM `grade_details` / pinned rubric, or exact original
  `engine_corrections` / `correction_dimensions` / `evaluation_profiles`), computes `CriterionGradeMath` (exact
  `BigDecimal` + single `HALF_UP` rounding and `required_minimums_met`) and `DimensionGradeMath` (reusing
  `QualityAggregator` renormalization, largest-remainder apportionment, and strict `<` correctness threshold cap),
  and marks `edited = true` only on entries whose score actually changed.
- feat(grading): `V212__criterion_grade_adjustments.sql` adds `required_minimums_met` and `criteria_revision` to
  `attempt_grade_adjustments` and creates immutable `attempt_grade_adjustment_criteria` (no fixed numeric scale in
  PostgreSQL, `38/18` in JPA/H2, trigger `attempt_grade_adjustment_criteria_immutable`).
- feat(grading): `GET /assessment/attempts/{attemptId}/grade-adjustments` exposes `criteria_revision`,
  `required_minimums_met`, and full `criteria` snapshots (`kind`, `edited`, `capped`), inheriting the newest
  non-null `required_minimums_met` override across subsequent global revisions while keeping `minimums_waived`
  eligibility tied to the original announced fact (`attempt_published_grades.required_minimums_met = false`).
- feat(events): `CHALLENGE_GRADE_RECTIFIED` v1 (`GradeRectifiedPayload`) additively emits `criteria`
  (`RectifiedCriterion`) and `required_minimums_met` (`@JsonInclude(NON_NULL)`) for criterion/dimension revisions,
  leaving global adjustment events unchanged; guarded by `app.grade-adjustments.criteria.enabled`
  (`GRADE_ADJUSTMENTS_CRITERIA_ENABLED`, default `true`).

## Unreleased - AI evaluator that never gets stuck

- feat(grading): an AI criterion that does not answer is sent again with the same model up to 5 calls (30 s, 2 min, 5 min, 15 min), resent when an attempt stays uncertain, and after 30 min the grade is published as provisional without it. A worker retries it at absolute offsets of 1 h, 3 h, 6 h and 24 h from the submission; after the last one the item waits for the teacher.
- feat(grading): when the AI answers late the grade is rectified with a new revision with origin `AI_COMPLETION` (V211), only while the latest revision is absent or an `AI_COMPLETION`: a manual, integrity, retest or recalculation grade is never replaced. A late answer still applies while another AI item of the run waits for the teacher, the plan view shows the score of the criterion, and the retention of the late-accepted inference starts.
- feat(grading): `POST /attempts/{attemptId}/ai-grading/retry` sends an item in review again once, outside the automatic attempt cap; a teacher correction, an erased payload, a final correction and an oversized request still stop it.
- fix(grading): the grade stops being provisional once the teacher acts (teacher correction, or a manual or integrity revision), and so does the course counter `ai_review_required`.
- fix(grading): `NO_TEACHER_KEY` is not a teacher-key fallback: it is not counted and `graded_with.fallback_reason` is null for it.
- fix(grading): the tolerant v6 reader also reads an answer the peer marked schema-invalid, its normalizations are counted with the names of `GradingOutputNormalizer.Normalization`, and v6 keeps the no-solution rule in its platform text.
- docs(grading): `docs/app_doc/llm-grading-routing.md` describes the retry ladder, the provisional grade, the background offsets, the rectification, the forced retry and the meaning of `NO_TEACHER_KEY`.

## Unreleased - standard WSL VM for the launch script

- feat(launch): `run.ps1` puts the WSL VM on the course standard before it looks at Docker: `[wsl2] memory=5GB`, `[wsl2] swap=2GB` and `[experimental] autoMemoryReclaim=dropCache` in `%USERPROFILE%\.wslconfig`. It replaces every line of those three keys in every section of that kind, inserts a missing key after the last non-blank line of the first section of its kind, appends a missing section, keeps every other line, comment and section byte for byte, writes atomically (`.wslconfig.tpi-tmp` and a replace) and starts the file with the line `# Managed by TPI Assessment while the app runs; your own file is restored when it closes.`
- feat(launch): before the first write of a launch the student's own file, or its absence, is kept as `.wslconfig.tpi-original` and `.wslconfig.tpi-state` (`original=present|absent`, `launch=<guid>`, `written=<sha256>`), and a `.wslconfig.tpi-backup` of the previous version is migrated as the original. A file that carries the marker but has no state is never deleted: the surviving copy of the original is used, or the file comes back without the marker line.
- feat(launch): after the daemon answers, `run.ps1` reads `docker info --format '{{.MemTotal}}'` and counts the standard as applied only between 4992899481 and 5368709120 bytes (5 GiB x 0.93 to 5 GiB, the band of the desktop app); an unreadable value counts as not applied. Outside the band it explains why, names the running WSL distributions and every container that will close, and asks `[y/N]` before `docker desktop stop --timeout 120`, `wsl --shutdown`, `docker desktop start --timeout 180` and a second check. A declined or failed restart leaves the app unlaunched, the pairing code unused and the student's file back in place.
- feat(launch): when docker is installed but its daemon does not answer, `run.ps1` opens Docker Desktop (`docker desktop start`, or its executable when the plugin is missing) and waits for it, up to `TPI_DAEMON_WAIT_SECONDS` (default 180). It never installs Docker or WSL and never asks for administrator rights; with no docker and no `Docker Desktop.exe` it prints the existing remediation.
- feat(launch): a hidden watcher (`wsl-restore-<launch id>.ps1`, written into `%TEMP%\tpi-desktop-launch`) puts the student's own `.wslconfig` back when `tpi-desktop` ends, polling `docker ps -a` every 5 s; if it cannot start, `run.ps1` says so and the next launch recovers the file before writing again. An edit the student made to the managed file during the session is kept (the original copy stays as `.wslconfig.tpi-original.old`).
- feat(launch): the `tpi-desktop` container drops to `--memory=1536m --memory-swap=1536m`, `--shm-size=64m`, `--pids-limit=1024` and a 256m `/tmp`, on Windows, Linux and macOS.
- feat(launch): `TPI_RESTART_ANSWER=y` answers the restart prompt and `TPI_DAEMON_WAIT_SECONDS` shortens the daemon wait (tests and unattended labs); `TPI_SKIP_WSLCONFIG=1` now skips only the write, the verification still runs.

## Unreleased - component labels in the version 2 stack

- feat(stack): optional `display_name` per component in `.tpi/composition.json` (at most 60 characters, no control characters, stripped, empty means absent; `DISPLAY_NAME_INVALID`), and optional `display_name`, `technology_id`, `framework` and `api.openapi_path` members in each toolchain of the version 2 session stack. They are sent only when `app.assessment.stack.component-labels.enabled` (`APP_ASSESSMENT_STACK_COMPONENT_LABELS_ENABLED`) is true, off by default: a Desktop that validates the stack strictly rejects them, so enable it only after the Desktop that accepts them is released. Stored and frozen compositions keep their bytes and hashes.
- feat(composition): `GET /challenges/{id}/composition` returns the optional `display_name` of each component (absent when it has none), so an editor that lists components from that answer shows the name the teacher just saved; `docs/api_doc/swagger.json` is regenerated and also carries three differences that were already pending on `develop` (`ErrorApi.component`, `WebStack.unsupported_challenge_types` and a new error code).

## Unreleased - VPCR multi-language authoring

- feat(vpcr): support `JAVA`, `JAVASCRIPT`, `TYPESCRIPT`, `CSHARP` and `SQL` in VPCR challenge creation and authoring. The authoring language must match the challenge language, file extensions are validated per language, and language values are normalized. `V209__vpcr_language_values.sql` widens `ck_vpcr_version_language`; JavaScript stays off by default (`app.toolchain.javascript.enabled=false`), SQL follows `app.sql.enabled`, and C# follows its toolchain switch. No execution, grading, submission or pinning behavior changes.

## Unreleased - scaffold preview fixes

- fix(workspace): accept private component starter tests under `tests/components/` when a challenge has a frontend kind, while continuing to refuse misplaced public test sources.
- fix(scaffold): align `tests/grading.yml` with the dispatch profile when adding a same-language service stack, and warn when the profile changes.

## Unreleased - public IDE install script

- feat(assessment): `GET /assessment/launch/install.ps1` and `GET /assessment/launch/install.sh` serve the public, localized (EN/ES/PT, English by default) installer of the IDE image for Windows and Linux, with the same per-source rate limit as the launch scripts and no pairing code. The script shows a banner, checks the system, Docker, WSL 2 or the graphical session and the resources, and pulls the image only when no `APP-Exx` error was found. While no image is configured the answer is still 200, with a script that prints `APP-E13`; a local `sha256:` image id runs the checks and skips the download.
- feat(assessment): the public `GET /assessment/environment` answer adds `requirements` (`minimum` and `recommended` RAM, disk and cores, plus `docker_version` and `windows_build`) and the localized `install_commands` (`windows`, `linux`), which are null unless a public `launch-script-base-url` is configured and the image is downloadable. The optional `lang` parameter follows the same closed list as the scripts. No route, permission or migration changes.
- feat(config): eight `ASSESSMENT_DESKTOP_REQUIREMENTS_*` environment variables set the minimum and recommended requirements (defaults 8/4/2 GB and cores, 16/15/4 recommended, Docker 24.0, Windows build 19044), validated at startup.

## Unreleased - WSL memory settings from the launch script, lower toolchain memory defaults

- feat(launch): `run.ps1` adds `[wsl2] memory=8GB`, `swap=4GB` and `[experimental] autoMemoryReclaim=gradual` to `%USERPROFILE%\.wslconfig` when they are missing (an existing `memory` below 8 GB is raised; nothing else is changed), keeps `.wslconfig.tpi-backup`, never restarts WSL and tells the student when a restart is needed. `TPI_SKIP_WSLCONFIG=1` skips it.
- feat(assessment): the default toolchain memory limit depends on the alias when limits.memory-mb is not set: maven 1536 MB, node 1024 MB, dotnet 1280 MB (was 2048 for all). An explicit value still wins; the 16384 maximum is unchanged. A run that exceeds its limit is killed by Docker (137) and the desktop app reports it as ended by OOM.

## Unreleased - automatic 0.00 for a capture proven disabled

- feat(evidence): the grave signal `CAPTURE_DISABLED` (`EVIDENCE_INTEGRITY`) is raised for each `CAPTURE_INTERRUPTED` of `ide-capture-extension` with reason `extension-disabled`; `heartbeat-lost-while-editing` raises the review signal `CAPTURE_LOST_WHILE_FILES_CHANGED` (`REVIEW_SIGNAL`), because automatic writes can produce it; a plain `heartbeat-lost` raises nothing.
- feat(adjustment): `IntegritySanctionJob` appends a 0.00 revision with the new origin `INTEGRITY` (V207, `system:integrity-sanction`) to attempts with that signal, a final correction and a session that accepted consent 7 or later, once per attempt (never again after a professor reverts it), and never to `MANUAL`/`MIXED` attempts. It queues the existing `CHALLENGE_GRADE_RECTIFIED`. Configured with `app.integrity-sanction.*`. `GradeAdjustmentResponse` adds `origin`.

## Unreleased - C# console bug fixing and refactoring (both off by default)

- fix(bugfix): the two seeds that write main and then the tests branch (`SpringBootBugFixSeed`,
  `GradedFrontendBugFixSeed`) recover from a failure between their two commits. The retry found its marker on main and
  skipped the whole seed, which left the seeded exercise next to the private tests of the generic one, or a
  composition without its evaluation. Each seed now checks both branches and writes the tests commit alone when main
  is already seeded; a composition the graded-frontend seed did not write is still left as it is.
- fix(bugfix): the refusal of parameterized C# tests recognizes the attribute however it is written:
  `[DataRowAttribute(1)]`, a namespace or `global::`, a target (`[method: DataRow(1)]`), a later position in an
  attribute list (`[TestMethod, DataRow(1)]`), a `using` alias, a custom attribute derived from it and
  `ITestDataSource`; `[DataSource]` is refused too. Only `[DataRow`, `[DataTestMethod` and `[DynamicData` right after
  the bracket were refused.
- fix(bugfix): a Java bug-fixing challenge with a frontend gets the same seeded Java bug, public test and hidden test as
  one without a frontend. It used to start with no bug and no visible test, so its first baseline was `INVALID` and
  its first save was refused.
- fix(bugfix): the content of a bug-fixing challenge with a frontend needs a visible Java test, in the content status
  and in the save; the save also requires the files of the frontend. A frontend test does not stand in for the Java one.
- feat(bugfix): with `app.challenge.bug-fixing.graded-frontend.enabled=true` (off by default), a Java bug-fixing
  challenge with a JavaScript or TypeScript frontend is generated with both projects graded, so the bug can be planted
  in either: composition, evaluation, per-component hidden tests and grading suites. The draft recognizes the private
  suites of each selected component, and the baseline and previews of a console challenge travel with the stacks of
  its composition that run no service, failing closed when the deployment sends no component stacks. Creation and the
  catalog refuse the combination while the component stacks, the publication freeze or the frontend stack is off.
  Angular stays Java-only (no runner). The frontend stack travels only when the evaluation of the run declares its
  component, like every other dispatched component. Not verified against a deployed Sandbox.
- fix(bugfix): a Spring Boot bug-fixing challenge (`spring-boot`, `spring-boot-jpa-h2`) replaces the generic
  `StudentService` exercise of its stack, whose private test passed on its own code, with the shipping-cost exercise of
  the editor's sample after the stack layout: the private boundary tests fail on the starter and the rule tests pass,
  so its first preview is valid. The private tests go to `tests/components/api/`, the template's hidden tests and
  reference are removed and the grading suites are replaced, keeping the header of the stack's grading file. Checked
  with Maven on the pinned H2 template: 2 private failures on the starter, 10/10 once fixed, and the app still starts.
- fix(assessment-git): the probe Git posts before a push larger than `http.postBuffer` (a bare flush, no ref update)
  is relayed without being recorded. It was recorded as an indeterminate push with `REPORT_STATUS_INCOMPLETE`, answered
  503, and the session then refused every Git request, so a student could not deliver a large project (seen on a Java
  bug-fixing challenge with Angular).
- chore(practical): a refused challenge creation logs `CHALLENGE_CREATE_FAILED` with its cause; the answer carries
  no reason, so a 503 after a slow dependency left nothing to read.

- feat(refactoring): C# refactoring exists for the console project and stays off. `app.challenge.refactoring.csharp.enabled=true` turns it on, separately from the bug-fixing switch (neither opens the other), and it still needs the Sandbox in kafka mode and a profile that does not end in `-proposed`. `CSharpStaticAnalyzer` is now one of the refactoring analyzers; the other C# challenge types keep their rubric, because the general analyzer registry is untouched. A frontend or a web stack is refused, like in C# bug fixing.
- feat(refactoring): V206 seeds the default rubric `csharp-refactoring` (correctness 40, complexity 40, style 20, default style checks), and `EngineProfileSeeder` creates the same preset in H2. Without it a C# refactoring challenge with no rubric of its own had no profile to resolve, the failure V192 fixed for TypeScript.
- test(refactoring): the starter and the reference of the C# sample of the authoring editor are measured by the real analyzer (complexity 35 and 80), so the 25 % improvement of its policy is reachable and the unchanged starter does not meet it. Tests, the reference folder and build files do not change the metrics; a project with no C# source or with syntax errors has no metrics instead of a perfect score.
- Not verified: the .NET runner answering the regression run of a refactoring baseline or preview against a deployed Sandbox.

- feat(bugfix): C# bug fixing exists for the console project and stays off. `app.challenge.bug-fixing.csharp.enabled=true` turns it on, and it still needs the Sandbox in kafka mode and a profile that does not end in `-proposed`. A C# bug-fixing request with a frontend or a web stack is refused (`FRONTEND_KIND_NOT_SUPPORTED` / `STACK_UNAVAILABLE`), and the technology catalog publishes those pairs as unavailable and lists `BUG_FIXING` for C# only while the switch is on.
- feat(bugfix): `DraftLayout.forLanguage(CSHARP)` reads the C# layout: production in `src/Exercise/`, visible tests in `visible/`, private tests in `tests/hidden/`. The project descriptor, the test projects, the locks, `global.json` and `NuGet.Config` never count as a production source or a private test. The draft preview, which answered `PRACTICAL_BUG_FIX_PREVIEW_LANGUAGE_UNSUPPORTED` for C#, now judges it.
- feat(bugfix): the private suites of a C# draft are the qualified classes the sources declare (`Exercise.Hidden.AdditionTests`), because a .NET runner reports `Namespace.Class` and the namespace is not in the path. A draft with a parameterized MSTest method (`[DataRow]`, `[DataTestMethod]`, `[DynamicData]`) is refused until a real report shows how the runner identifies each row: they would share one `Class#Method` identifier.
- refactor(composition): the C# type discovery of `SuiteToComponentDerivation` moved to `CSharpSourceTypes`, shared with the draft layout. Same patterns, same results.
- Not verified: the .NET runner answering the baseline of a bug-fixing challenge against a deployed Sandbox. The verdict tests use the normalized shape of `csharp-toolchain-contract.md`, not a captured report.

## Unreleased - dispatch only the components the evaluation declares

- fix(assessment): opening the Desktop session of a challenge whose `CONSOLE` component names a console stack (`javascript-console`, `typescript-console`, `java-console`, `csharp-console`) no longer answers 503 with `the contract declares no port, run command or readiness`. A console is never started as a server, so the session ignores its stack and sends the same toolchain as for the console without `stack_id`; `HTTP_SERVICE` and `BROWSER_DEV_SERVER` stacks still fail closed as before.
- fix(assessment): pairing a desktop for a challenge that composes an HTTP service with a `BROWSER_DEV_SERVER` web component no longer answers 503. The web component is no longer required to declare a server port, run command or readiness, but it still fails closed (`AssessmentMisconfiguredException`, 503) when its `stack_id` is not a frontend stack of the contract or the deployment did not make it available; when its stack does declare a server, that declaration is used. `SessionExceptionHandler` now warns why the environment is not configured, once per distinct class and message every five minutes (repeats at debug, control characters removed, 300 characters at most).
- fix(dispatch): the Sandbox refuses a dispatched component that the private evaluation of the tests commit it grades with does not declare (`STACK_DISPATCH_MISMATCH`), so a support component without hidden tests broke the grade of an api + web composition. Every dispatch now sends only the stacks of the components that evaluation declares (`components[].component_id` plus `selected_components`): the ids the publication froze when the run uses the frozen tests commit, otherwise the ones read from the evaluation at the commit the run is sent with (retest, bug-fix and refactoring regrades, explicit pins, and the original-code/starter runs and previews of bug-fix and refactoring challenges; a draft preview reads the evaluation among its files). An evaluation that cannot be read at that commit falls back to every stack and is reported once per commit and hour. New port `DeclaredComponentsReader` with the Git adapter `GitDeclaredComponentsReader`.
- feat(publication): V204 adds `practical_publications.declared_components` (jsonb, nullable) with the component ids the evaluation declared when the publication was frozen, so a first grade does not read Git. It is not part of the publication revision. Publications stored before it have NULL and read the evaluation at the commit being sent; no backfill.

## Unreleased - slimmer AI agent evidence and the turn as a conversation

- feat(assessment): `PTY_COMMAND` accepts the optional `launchedBy` (`STUDENT`|`AGENT`), `turnId` and `toolCallId` (consent version 6 when `launchedBy` is present, as `RUN_STARTED.launchedBy`), and `FILE_CHANGED` accepts `diffOmitted: "GENERATED"` in place of `diff`. The timeline preview of a `PTY_COMMAND` carries `launched_by`. The back ships before the desktop: a client batch with a field the catalog does not know is not rejected, but a value it does not accept is.
- feat(assistant): the editor block the extension writes before the question (`[Active file in the editor: ...]` and the fenced file text) is no longer stored in `AI_REQUEST.message`; `EditorContextExtractor` keeps it as `editorContext` (`activePath`, `line`, `neighbourFiles`, `contentSha256`, `contentLines`), never the file content. A question that starts with the student's own brackets stays whole.
- refactor(assistant): the agent events carry no filler. A step after the first of a turn writes no `AI_REQUEST` (its `AI_RESPONSE` carries `stepId` and `continuation: true`); `AI_RESPONSE` omits an empty `message` and `codeFragments`; `AI_TOOL_CALL` is typed (`kind` `READ`/`LIST`/`EDIT`/`COMMAND`/`OTHER`, `toolCallId`) and each kind writes only its own fields; a response cut by the local guard says `handledBy: "LOCAL_GUARD"`; `AI_TURN_FINISHED` omits `cachedTokens: 0`.
- fix(evidence): every reader of the AI events (`ai-usage`, the usage profile, the timeline, the closing transcript) reads the events already stored and the slim ones through `AiEventReading`: a continuation or empty request is not a student question, the question is read without the editor block, the tool kind is deduced from the tool name when the event has none, and a response without a request still counts as a step and its tokens. The closing transcript no longer adds a `tutor` entry for a step that said nothing and did nothing.
- feat(evidence): `GET .../evidence/ai-turns/{turnId}` serves the turn as an ordered conversation: `question`, `initiator`, `intent`, `editor_context`, `answer`, `guard_action`, `model` and `duration_ms`; each step adds `text`, `guard_action` and `latency_ms`; each tool call adds `kind`, `command`, `resolution` and `output_event_id`. Members without data are omitted (including `finished_at`, `reason` and `intent_label`, which used to be `null`). `GET .../evidence/ai-usage` adds `question_preview` (at most 120 characters) and `initiator` to each turn. No route, permission or migration changes.

## Unreleased - e2e 2026-11-12 fixes

- fix(provisioning): creating a challenge of the `aspnet-core-efcore-sqlite` stack no longer fails. The stack layout already writes `tests/components/api/hidden/HiddenTests.csproj`, and the tests-branch relocation refused to move the classic `tests/hidden/HiddenTests.csproj` onto it because the bytes differed. The component copy is now kept and only the classic path is removed; a blank component copy is the only refused case. That refusal has its own code, `PRACTICAL_HIDDEN_TEST_RELOCATION_CONFLICT` (422, not retryable), instead of `PRACTICAL_WORKSPACE_NOT_CONFIGURED`. Challenges already FAILED with the old code need a provisioning retry after the deploy.

- feat(evidence): each pair of `GET /assessment/attempts/{id}/similarity` carries `other_attempt_ordinal` and `other_submitted_at`, and each row of `GET /courses/{courseId}/attempts/integrity` carries `attempt_ordinal`, `submitted_at`, `correction_status`, `quality`, `most_similar_attempt_id` and `most_similar_student_id`, so the review queue and the comparison can name the attempt, show a correction that failed and link the closest match. No migration.
- fix(similarity): `app.assessment.similarity.min-tokens` defaults to 48 (4 k-grams of 12) instead of 100, so small submissions are compared instead of `SKIPPED`. The setting is part of the algorithm version, so the worker re-queues every finished job and recomputes the pairs after the deploy. A stored snippet longer than `snippet-max-chars` is cut at the last whole line instead of in the middle of one.
- feat(llm): `GET /attempts/{id}/ai-evaluation` answers `200` with `status` (`DONE`, `NOT_EVALUATED`, `PENDING`) and `not_evaluated_reason` (for example `NO_CHAT`) instead of `404` when the attempt has an accepted result without a grade. Without `DONE`, `score`, `rubric_version_id`, `rubric_kind` and `evaluated_at` are `null` and `dimensions` is `[]`. A missing result, an `ERROR` result or another organization's attempt still answer the same `404`.
- fix(llm): the legacy `ATTEMPT_CLOSED` payload carries the Ask and Agent conversation (`AiAssistantTranscriptBuilder`) after the Socratic tutor turns, as `student` / `tutor` entries, so an attempt that only used the agent no longer reaches T07 with an empty transcript. The shape of the contract does not change. A continuation step of an agent turn (B3) adds no empty `student` entry, only its `tutor` answer.
- fix(assistant): the step sent to the llm service carries the language of the challenge (`java`, lowercase, contract 07 `attempt_context.language`), read with the new `ChallengeLanguage.of`. The challenge statement is not sent.
- fix(assistant): `AI_TURN_FINISHED.durationMs` and the turn duration cap are measured from the start of the first step of the turn, not from the end of it (`AssistantStepStore.addToTurn` takes the step start; `assistant_turns.started_at` is written with it).
- feat(assistant): `AI_TOOL_CALL` keeps the diff and the command of each agent tool call: `patch` (unified diff of `apply_patch`, or the content of `create_file`), `patchTruncated` and `command` (`run_in_terminal`). The text is redacted with the `ContextSanitizer` rules and cut to `app.assistant.max-evidence-patch-chars` (default 20000). `create_file` now records `patchSha256`, so the derived `AGENT_EDIT_APPLIED` is no longer empty. Erasing the event removes them with the rest of the payload.
- fix(assistant): the student question is recorded once per agent turn. `AI_REQUEST` of the assistant carries `turnId` and `continuation`; the steps after the first (last request message is not a user message) are `continuation: true` with `message ""` and `contextFiles []`, and `AI_RESPONSE` carries `turnId` (contract 08).

## Unreleased - every added component is graded by the Sandbox

- feat(composition): every gradable added component gets a starter hidden test the Sandbox builds. C# components (console and ASP.NET) now get `hidden/<Component>StarterTests.cs` with the `HiddenTests.csproj` and `packages.lock.json` the Sandbox image restores in locked mode (bundled byte for byte from Sandbox develop d9b4eea8, pinned by SHA-256; the web pair has no `ProjectReference`, the console pair needs `src/Exercise/Exercise.csproj` in the component); TypeScript console components get a Vitest starter. A component whose folder already holds its own C# project keeps it and gets no starter. Angular keeps none (no runner).
- feat(grading): the add-component preview (`scaffold-preview`) proposes, in `proposed_files`, the starter of the selected component it adds (with the C# project and lock), its declaration in `tests/composition-evaluation.json` and a suite in `tests/grading.yml` (`id: <component>-starter`, `points: 1`, `visibility: score`, `scoring: proportional`, the starter in `select.classes`) with its `suite_to_component` entry, read from the draft's grading file when the draft carries one. The professor sees and can edit them before saving, and undoing the add undoes them. Every other byte of the file (the professor's suites, points, profile, limits, comments and line endings, mixed ones included) is kept. Points are relative weights in the Sandbox, so the starter weighs 1 against the existing suites until the professor sets the weights; a component another suite already scores keeps its weights; a support component never gets a suite.
- fix(workspace): the template save commits the draft and no longer adds starters, evaluation entries or suites of its own (the implicit repair of #607 and the starter of an added component are gone from `prepareTemplateCommit`), so a save never writes to the tests branch something the draft did not hold; a public-only save of a challenge whose selected component has no suite writes nothing to the tests branch and the component keeps `COMPONENT_NOT_SCORED`. The stack seed still writes the starter when a stack challenge is created. The add-component preview now judges the draft with the proposal applied instead of the saved revision with the proposal, so a second add in the same draft builds on the first one's starter suite.
- feat(composition): new warning `COMPONENT_STARTER_ONLY` for a selected component whose only scoring suites select its unchanged starter, which always passes, so the component scores for any code. It never blocks saving or publishing: `scaffold-preview` returns it in `warnings` (`{code, component_id, message, repairable: true}`, no `field`) when it proposes a starter; `validate-draft` and the composition read return it in `warnings` (`{code, component_id, message}`) next to `COMPONENT_NOT_SCORED`; template validation reports it as `CMP-009` with `composition_code: COMPONENT_STARTER_ONLY`. It goes away when the professor edits the starter or another suite scores the component.
- fix(composition): two component ids that differ only by repeated hyphens (`my-api`, `my--api`) no longer share a starter class (`My_ApiStarterTest`); a starter suite dropped or skipped is logged at debug with the reason.
- fix(scaffold): when the root move relocates a Vitest component, the rewrite of its suite selectors acts on the Vitest file entries of `select.classes`, the key the Sandbox reads; `select.files`, which the Sandbox rejects, is no longer written or rewritten.

## Unreleased - components can be added to challenges without a stack

- fix(scaffold): adding a component to a challenge whose draft has `.tpi/composition.json` but no `tests/composition-evaluation.json` (every challenge without a web stack) was rejected with `EVALUATION_SELECTION_REQUIRED`, which the Add component dialog cannot repair. When the new component moves the root project to `components/<id>` (the composition is no longer expressible by version 1), the preview now proposes the evaluation version 1 graded implicitly (the root component selected, one entry with its `source_root` per component) with the new component added by the usual selection rules, plus `suite_to_component` in `tests/grading.yml` mapping every existing suite to the root component; the move puts the root's hidden tests under `tests/components/<id>/`, where the Sandbox looks for them once every selected component declares a `source_root`. When the result is still expressible by version 1 (for example a frontend added in `frontend/` next to a root backend), nothing moves and neither the evaluation nor `tests/grading.yml` is proposed: grading stays the version 1 implicit one, as before. A readable existing evaluation is written again with the new entry appended (its content is kept, its bytes are not); an unreadable one, or one that already has an entry for the component, is left byte for byte. The adoption of a challenge without a stack (`initial-preview` and the detected version 1 composition) is unchanged: it proposes only `.tpi/composition.json`, with no evaluation and no change to `tests/grading.yml`, because the hidden tests of an adopted challenge stay in `tests/src/**` / `tests/hidden/**`.
- fix(scaffold): a Java or C# console backend added without a stack to a challenge of another language receives `java-console` / `csharp-console` and is graded with its own profile (`java21-junit` / `dotnet10-mstest`) instead of being refused with `GRADING_COMPONENT_STACK_REQUIRED`. The composition stack check accepts the LEGACY console stacks of the contract for console components of the same technology, so a hand-written composition naming `java-console` / `csharp-console` is now accepted where it used to answer `STACK_ID_UNSUPPORTED`; other LEGACY stacks are still `STACK_ID_UNSUPPORTED`.
- fix(scaffold): a challenge whose only component is a JavaScript or TypeScript frontend at the root without a stack and without an evaluation also accepts new components. The proposal gives that frontend its frontend stack (`javascript-frontend` / `typescript-frontend`, `node22-vitest`) and its TEST task, as an added frontend already gets, and selects it, so it keeps running the same suites; its hidden tests move with it under `tests/components/<id>/tests/hidden/` and the Vitest file entries of `select.classes` of its suites (the only selector key the Sandbox reads besides `methods`) in `tests/grading.yml` are rewritten to the path the Sandbox bundles per component (`hidden/index.spec.js` becomes `tests/hidden/index.spec.js`), so the moved frontend keeps scoring. A stackless Angular root still answers `EVALUATION_SELECTION_REQUIRED` (it used to fail with a 500 on this branch). A root frontend that already carries its frontend stack and has no evaluation, which used to answer `REJECTED`, is now proposed the same way (intended: it is gradable with that stack).
- feat(scaffold): the add-component preview runs the save-time template checks (`WorkspaceService.saveRefusalsOf`, the same method `template/sync` runs) over the editor draft with the proposal applied, and answers `REJECTED` with `TEST_SOURCE_MISPLACED` or `WORKSPACE_PATH_INVALID` (`repairable: true`, no field) when the proposal would make the save fail. A refusal the draft already had does not block. The response shape is unchanged.

## Unreleased - hidden tests of a stack template reach the backend component

- fix(provisioning): a stack challenge moves the classic hidden tests its tests branch inherits from the stack template (`tests/src/**` for Java, `tests/hidden/**` for C#) under `tests/components/api/` before the grading contract maps the suites, so the class `tests/grading.yml` selects is copied into the component and the attempt no longer ends in `INFRA_ERROR` `results_invalid`. The move is one compare-and-swap commit on the tests branch, idempotent, and a different file already at the component path fails the provisioning naming it instead of overwriting it.
- fix(composition): the unpublished composition migration applies the same move to stack drafts provisioned before the fix, so they pass the `HIDDEN_TEST_OUTSIDE_COMPONENT` publication check; a clash reports `HIDDEN_TEST_PATH_CONFLICT`. Published challenges keep their frozen commits.

## Unreleased - similarity between submissions stops flagging independent solutions

- fix(similarity): two attempts of the same student are never paired, in the worker nor in the pair and board reads.
- fix(similarity): the starter subtracted from a submission is the one the attempt received (`challenge_sha_at_start`), not the current template, so a template edited after students started no longer leaves the old starter as shared code.
- feat(similarity): `winnow-v2`. Imports, packages, `using` and preprocessor lines are dropped; HTML, CSS and SCSS are compared verbatim; generator test skeletons, EF migrations and designer files are not compared. K-grams of 12 tokens in windows of 8, only shared stretches of at least 30 tokens count, fingerprints more students share than max(4, 30% of the class) are ignored, and the score is the coverage of the smaller submission. Every job rebuilds the pairs of its variant. Independent solutions that scored up to 0.60 now stay below about 0.26, and short submissions the old starter subtraction skipped are compared.
- feat(similarity): V195 records the algorithm each job ran with; the worker re-queues the finished jobs of an older algorithm, 50 per pass, so every frozen attempt is compared again after the deploy.
- fix(similarity): review of #601. The starter is read at the sanitized commit pinned in the attempt binding, never at an uncertified commit of main. Every write of a job checks the lease of its claim (`claimed_at`), so a job released after `claim-timeout` writes nothing. Pairs are built and stored in attempt id order. The common filter only applies to cohorts of at least 10 students and above half of them (`common-min-class`, `common-share` 0.50), so a copy ring is never hidden. Repeated hashes are chained along each alignment. Stored snippets are kept only when the fragments did not change. The rebuild is limited to the cohort and also runs when an attempt is skipped. The version carries a digest of the scoring settings. Only short generator test skeletons and Entity Framework migrations are excluded. Levels recalibrated: MEDIUM from 0.50, HIGH from 0.80.
- feat(similarity): every pair carries `level` and every integrity board row `similarity_level` (`NONE`, `LOW`, `MEDIUM` from 0.50, `HIGH` from 0.80, `app.assessment.similarity.level.*`), so the clients stop hard-coding thresholds. `SimilarityCorpusTest` locks the calibration.
## Unreleased - one grading profile per component

- feat(grading): `ComponentProfileResolver` is the single source of the job profile and of each component profile. The job profile is the web stack of the challenge, else the first composition service stack only when it runs the language of the challenge, else the toolchain of the language; a component with a stack is graded with that stack profile. A standalone JavaScript challenge with a Spring Boot component now dispatches `node22-vitest` and the Spring component runs `java21-spring`.
- feat(grading-contract): the save check validates each selected component profile (`GRADING_PROFILE_UNRESOLVED` names the component), requires `source_root` on every selected component when their profiles differ (`GRADING_COMPONENT_SOURCE_ROOT_MISSING`) and refuses more than 4 of them (`GRADING_COMPONENT_LIMIT_EXCEEDED`). `profile:` in `tests/grading.yml` stays the job profile.
- fix(grading-contract): a selected component without a stack that runs a language other than the challenge's is refused with `GRADING_COMPONENT_STACK_REQUIRED` (it would silently inherit the primary profile); when `app.fullstack.dispatch-component-stacks` is off, selected components that need different profiles fail with `GRADING_COMPONENT_STACKS_NOT_DISPATCHED`; `GRADING_COMPONENT_LIMIT_EXCEEDED` counts distinct component ids and applies whenever the Sandbox grades per component (every selected component declares `source_root`), not only with distinct profiles.
- fix(scaffold): a JavaScript or TypeScript console backend receives `javascript-console` / `typescript-console` only when its language differs from the challenge's, so single-language challenges keep dispatching without `component_stacks`.
- refactor(stacks): the script console triples and the `CONSOLE` mode of `WebStackContractReader` have their own constants.
- feat(stacks): `javascript-console` and `typescript-console` (CONSOLE, `node22-vitest`) in `web-stacks-v1.json`, byte-identical with the Sandbox; scaffolding a JavaScript console backend names `javascript-console`.

## Unreleased - template save answers fast and a retry after a gateway 503 is safe

- feat(workspace): `POST /challenges/{id}/template/sync` is idempotent on `operation_id`. Repeating the `operation_id` of a save that finished and answered a `200` with the same request answers the stored result (`commit_sha`, `branch`, `committed_at`) with the original `200` and writes nothing. While that save is still running the repeat answers `409` `template-operation-in-flight` / `PRACTICAL_TEMPLATE_OPERATION_IN_FLIGHT` with `Retry-After: 3` (repeat the same request). The same `operation_id` with a different request (message, files, deleted paths or expected refs) answers `409` `template-operation-payload-mismatch` / `PRACTICAL_TEMPLATE_OPERATION_PAYLOAD_MISMATCH`; use a new `operation_id`. Before, any repeat answered `409` `repository-conflict`. Migration V194 adds `payload_hash`, `result_commit_sha` and `result_committed_at` to `challenge_template_version` (additive, nullable; older rows replay from their stored refs and are not checked for the payload).
- perf(workspace): the post-commit certification and static validation of a saved template run on `templateCertificationExecutor` instead of the request thread (`app.template-certification.async`, default true). The verdict and the certification rules are unchanged; they are visible a moment after the save answers. The save writes only the files whose content changed against the observed commit, creates its blobs concurrently on the blob pool, and the blobs it created plus the validator reads (now concurrent and cached by blob sha) are not read back from the provider.
- fix(workspace): review of the template save. The provisioning guard that `develop` runs on every authoring write is back in `syncTemplate`, right after the replay check, so a save on a challenge whose repository is still being created answers the provisioning conflict again instead of failing late (a finished save still replays its stored result). A repeated `operation_id` whose first attempt answered an error after writing part of the save (`PARTIAL`, or a failure after both branches moved) no longer replays a `200`: it answers `409` `template-operation-not-completed` / `PRACTICAL_TEMPLATE_OPERATION_NOT_COMPLETED` and the editor reloads and saves under a new `operation_id`. Rows saved before V194 have no `payload_hash`, so a reused `operation_id` with different content still replays the old result (legacy only, documented). The migration header now says V194.
- fix(workspace): the post-save certification runs asynchronously, so an attempt that starts before it finished (or after it failed and only logged a warning) now certifies the current version on demand, with the same readback, instead of being refused as "not certified". The provider blob byte cache hands out and stores copies, so a caller that mutates a `byte[]` cannot corrupt the next validation.

## Unreleased - the scaffold preview agrees with the save and the publication

- fix(composition): `scaffold-preview` and `initial-preview` judge the draft that results from their proposal with the verdicts the save and the publication use (`CompositionValidationService`, which includes the publication blockers, and the grading contract in verify mode where it is enforced); only the problems the proposal introduces count, and an introduced one answers `REJECTED` with repairable diagnostics instead of a `PROPOSED` that the save or the publication would then refuse.
- feat(composition): when the new component would make the composition unexpressible by composition version 1 and a project sits in the repository root, the preview also proposes moving that project to `components/<id>`: `proposed_files` carries the composition and the evaluation with the new root and `source_root`, the visible test paths of the component and the project files at their new path, and `proposed_deleted_paths` (additive, always present, empty when nothing moves) lists the old paths to delete with `template/sync` `deleted_paths`. A single frontend in `frontend/` keeps the version 1 shape and moves nothing. The private tests of the moved project follow it (`tests/src/**` to `tests/components/<id>/src/**` for Java, `tests/hidden/**` to `tests/components/<id>/hidden/**` for C#) with the suite map of `tests/grading.yml`. The optional `draft.files[{path, content}]` of the request supplies the editor content of the moved files; a path with no content anywhere is refused with `ROOT_MOVE_UNSAVED_FILES`.
- fix(composition): a FRONTEND added with an explicit `stack_id` (`javascript-frontend`, `typescript-frontend`) takes the mode of the stack contract, `BROWSER_DEV_SERVER`, instead of `HTTP_SERVICE`.
- fix(workspace): a challenge without a stack whose project was moved out of the repository root (`components/<id>`) resolves its backend project from the composition of the resulting tree, so `template/sync` no longer reports `src/main/java/`, `pom.xml` or the hidden tests as missing. The README moves with the project. The preview also runs the save completeness rule on the resulting draft and rejects a proposal that introduces a missing piece (`TEMPLATE_CONTENT_INCOMPLETE`).
- fix(composition): moving the root project to `components/<id>` now rewrites `hidden_tests[].path` of the evaluation to the new path of each hidden test file (it kept the old `tests/src/**` paths, pointing at files that no longer exist), and the private tests of a JavaScript or TypeScript project follow it too (`tests/hidden/**` to `tests/components/<id>/hidden/**`, `tests/components/<id>/tests/hidden/**` for a frontend). Binary files (images, `.jar`, fonts, anything whose text is not valid UTF-8) cannot travel through the text editor pipeline: they stay where they are, are not deleted, and the preview answers a `ROOT_MOVE_BINARY_FILES_LEFT` warning naming them instead of blocking the move or corrupting them.
- fix(composition): the preview compares the problems of the draft before and after the proposal by `code` and component (and `code` and path for the grading contract), counting occurrences, not by full message, so a problem that already existed and only changed its path text because the project moved is no longer reported as introduced. The completeness check ignores a null file or path in the draft.
- fix(composition): `ComponentScaffoldService` and `InitialCompositionService` require the composition validator, the grading contract and the workspace service (`@Autowired` instead of `required = false`), so an application assembled without them fails at startup instead of approving every proposal.
- docs(provisioning): composite pool bases created before the tests-branch fix must be re-provisioned after deploying, and a server environment variable `GIT_GITHUB_CSHARP_FRONTEND_<KIND>_BASE_TEMPLATE_COMMIT_SHA` overrides the new pins; both are documented in `docs/app_doc/challenge-provisioning.md`.

## Unreleased - the visible tests of every component save, whatever its technology and root

- fix(workspace): `template/sync` judges a test source against the composition of the tree the save produces (the request's `.tpi/composition.json`, otherwise the one stored on main) with one helper, `ComponentVisibleTests`: a test is admitted under `<component root>/<visible tests folder of the component's own technology>` (Spring Boot `src/test/java`, ASP.NET Core `visible`, TypeScript/Angular/JavaScript frontend `visible`) plus the validated `tests[].path` of the component, so a component added from the editor at any root saves. The component technology decides which file names are tests. A test outside every component visible folder, a hidden class under a public root, a `tests/` or `..` path, and a `.`/blank root as the whole repository are still refused. `misplaced-test-source` now lists the visible folder of each component. The bug-fix draft (`DraftSnapshot`) uses the same helper, so a declared component no longer needs a stack to have visible tests.

## Unreleased - default rubric of a TypeScript refactoring challenge

- fix(refactoring): a TypeScript refactoring challenge without a rubric of its own was refused with `PRACTICAL_EVALUATION_RUBRIC_INVALID` ("The legacy evaluation profile is unavailable") on every draft preview and would have been on every attempt, because the default preset it reads, `typescript-refactoring`, did not exist (only `javascript-refactoring` did, V116). V192 seeds it with the same weights as the JavaScript one (correctness 40, complexity 40, style 20, style checks `NAMING,LONG_METHOD,DUPLICATE_LITERAL`), idempotently, and `EngineProfileSeeder` seeds it in H2. Found in the first real run of the TypeScript samples; `TypeScriptRefactoringPresetMigrationPostgresTest` pins it.

## Unreleased - the feedback explains why style or correctness lowered the grade

- feat(feedback): `STYLE_DEDUCTION` (INFO, source `CASE`, no location) tells the student how many points the style dimension took off the final grade, and `CORRECTNESS_GATE` (INFO, source `CASE`) tells them why style and the other dimensions add nothing while correctness is under the profile minimum. `FeedbackInput` gains `correctnessCapped` and `correctnessMinimum`, filled by `EvaluationCompletionService`.
- feat(feedback): both notes have stable codes `PRACTICAL_FEEDBACK_STYLE_DEDUCTION` (`score`, `weight`, `points`) and `PRACTICAL_FEEDBACK_CORRECTNESS_GATE` (`score`, `minimum`); `swagger.json` and `error-contract.md` list them.
- fix(summary): `CorrectionSummaryMapper.select` reserves a slot for these notes so they reach `summary_items` even when three higher-severity findings would fill the summary; size stays 3.
- docs(feedback): `student-feedback-contract.md` documents the two categories.

## Unreleased - publication refuses placeholder hidden tests

- fix(publication): a challenge whose only hidden tests are the placeholder of the starter template (`MainTest` with `assertEquals(4, 2 + 2)`) is refused at freeze with `TEMPLATE_HIDDEN_TESTS_UNCHANGED`, even when the code was changed. Until now only a template identical to its starter was refused, so editing any file let the placeholder through and every attempt, including a wrong one, was graded 100. Editing the placeholder, replacing it or adding another hidden test file lifts the refusal. Only real test sources are compared, by an allowlist of extensions (`.java`, `.cs`, `.ts`, `.js`, `.py`, `.sql`) under `tests/`: `tests/reference/**` (the private reference solution), `tests/grading.yml` and any other file such as `tests/pom.xml`, `HiddenTests.csproj`, `packages.lock.json`, `jest.config.js`, `pytest.ini` or `requirements.txt` are not tests, so editing only those still leaves the challenge refused. A starter whose hidden tests sit under a remapped (legacy) path logs a warning instead of silently skipping the check. Documented in `docs/app_doc/error-contract.md`.

## Unreleased - tutor token usage in the AI evidence

- fix(tutor): the tutor reads the optional `usage` object of the LLM response (`prompt_tokens`, `completion_tokens`) and records `promptTokens` / `completionTokens` in the `AI_RESPONSE` evidence payload, so the AI usage report no longer counts tutor turns as zero tokens. A partial `usage` (a member missing or `null`) never fails the call: the missing side counts as 0 and the student keeps the answer. Depends on `tpi-llm` branch `fix/tutor-usage-in-response`.
- docs(tutor): `llm-tutor-integration-contract.md` documents the optional `usage` object.

## Unreleased - a grading plan that the grading mode cannot honour has its own error

- fix(grading-plan): starting an attempt on a challenge that owns an active grading plan but is graded `MANUAL` or `MIXED` answered `409` with `type` `duplicate-resource` and `code` `CONFLICT`, as if the attempt already existed. It now answers `409` `grading-plan-mode-unsupported` / `PRACTICAL_GRADING_PLAN_MODE_UNSUPPORTED` with a message that says who has to act. Nothing changes for the rule itself: a plan is only pinned to an `AUTOMATIC` attempt.
- feat(grading-plan): `GET /challenges/{id}/content-exists` (Motor-facing) adds `grading_plan_active`, true when the challenge owns an active plan, so the Motor can refuse to publish a non-`AUTOMATIC` challenge that has one. The field is omitted when the plan reader is not wired.

## Unreleased - visible tests of every component are admitted on save

- fix(workspace): the template save admits the visible tests of any component of the composition (and of any `components/<id>/` folder in the save) under the public test root of that component's language, not only those of the backend that owns the editor layout. The Add component dialog scaffolds a second Spring component with its visible test and the save used to answer `misplaced-test-source`. A hidden class inside a component public root is still refused.

## Unreleased - C# stack templates seed their hidden tests in the backend component

- fix(workspace): the layout of a C# web stack template moves its private MSTest project (`tests/hidden/**`: the tests, `HiddenTests.csproj`, `packages.lock.json`) to `tests/components/api/hidden/`, as it already did for the Java `tests/src/**`, so the Sandbox gives it to the backend component.
- fix(workspace): the template completeness check accepts `HiddenTests.csproj` and `packages.lock.json` under a selected component's `hidden/` folder; before, a C# project moved there was reported as missing.
- fix(publication): the freeze refuses, in a composed C# template, a private test project left under `tests/hidden/` (`HIDDEN_TEST_OUTSIDE_COMPONENT`).

## Unreleased - publication checks the hidden tests can run

- fix(publication): the freeze refuses a hidden Java test that is not valid Java (`HIDDEN_TEST_SYNTAX_ERROR`, path and line) and, in a composed template, a hidden test under `tests/src/` that no component receives (`HIDDEN_TEST_OUTSIDE_COMPONENT`). Before, the first showed to the student as a 0 with `compilation: rejected` and no explanation, and the second as a grading infrastructure error (`results_invalid`).

## Unreleased - Spring Boot refactoring accepts component hidden tests

- fix(refactoring): a stack-backed draft preview and starter baseline now accept the private regression test under `tests/components/<component id>/`, the folder provisioning and the composition use, as well as the root-layout hidden root. A complete Spring Boot draft no longer fails with "The complete draft is incomplete or unsafe" when its only private test is the generated component starter.
- fix(refactoring): the baseline no longer treats `tests/grading.yml` or `tests/refactoring.yml` as a regression suite, and a draft requires a production source under its backend root before it is previewed.
- fix(authoring): the draft preflight reports a missing private test instead of sending an incomplete snapshot, and accepts the component hidden-test folder.
- fix(refactoring): a legacy stack row that predates `components_layout` still dispatches its preview and baseline as a component layout when its tree lives under `components/api`.
- fix(authoring): the preflight requires a production source under the backend component root instead of accepting a private test as the only source; null draft entries are ignored when the backend root is resolved.
- docs(refactoring): `refactoring.md` documents the component hidden-test path of a Spring Boot draft.

## Unreleased - consent version 6 discloses the AI assistant events

- feat(consent): `assessment/consent/6.es.md` is the current text. It keeps version 5 and names what the AI assistant records: requests, answers and returned code, the edits the agent proposes (path, patch hash, line fingerprints, resolution), the agent lines removed afterwards, who launched a run and the hashes of the IDE AI settings. Versions 2 to 5 stay accepted.
- fix(consent): `5.es.md` is restored byte for byte to the published text (SHA-256 `28cb0687�?�`), which only adds the preview console messages. It had been edited in place to add the AI assistant; sessions accepted between that deploy and this one saw the edited text.
- fix(assessment): the AI client events (`IDE_AI_SETTINGS_CHANGED`, `AGENT_EDIT_PROPOSED`, `AGENT_EDIT_RESOLVED`, `AGENT_EDIT_REVERTED`) and `RUN_STARTED.launchedBy` need consent version 6 (`AiEvidenceTypes.AI_CONSENT_VERSION`), the first text that discloses them.

## Unreleased - base templates keep private tests off main

- chore(templates): pin the base templates at the `main` commit that keeps private tests on the `tests` branch (csharp, java-angular, java-springboot, java-springboot-h2, java-static, java-javascript, java-typescript, typescript); `main` stays clean for the student.

## Unreleased - component matrix: mode, adoption, gradable selection and frontend proxy

- fix(composition): `scaffold-preview` chooses the mode from the request (BACKEND without `stack_id` is `CONSOLE`, with it `HTTP_SERVICE`, FRONTEND `BROWSER_DEV_SERVER`) instead of the first mode the enum lists. `initial-preview` adopts C# + a frontend and judges a stack template by the descriptor of its technology (`stackRequiredFiles`) instead of the console exercise files. A FRONTEND without a stack resolves the template of the language of the composition backend (java or csharp); languages without a frontend pin keep the Java pin.
- fix(composition): an added component is selected for evaluation only when a runner can grade it (`ComponentGradability`). JavaScript and TypeScript frontends get a `test` task and the stack `javascript-frontend` / `typescript-frontend` (Vitest, profile `node22-vitest`); an Angular frontend becomes a support entry with the warning `COMPONENT_NOT_SELECTED`. New publication blocker `COMPONENT_NOT_GRADABLE` for a selected component no runner can grade.
- feat(composition): a frontend added beside exactly one HTTP backend has the backend host of its proxy files rewritten to `http://<backend id>:<port>` and depends on it; `ComponentScaffoldService` and `InitialCompositionService` now supply the backend port from the deployment HTTP service ports (`CompositionCapabilityService.httpServicePort`), and the initial preview with a stack keeps the rewritten files.
- feat(config): `app.fullstack.stacks.javascript-frontend.*` and `typescript-frontend.*` ship enabled with the `node22-vitest` grading profile (environment-overridable); no template pin is needed.
- docs(composition): `composition-v2.md` documents the matrix rules, the frontend stacks and the proxy rewrite.

## Unreleased - the catalog resolves what creation accepts for persistence and stack

- fix(catalog): `POST /technology-catalog/composition` accepts an optional `stack_id` and applies the persistence and stack rule of creation through one shared function (`PracticalTechnologyCatalogService.persistenceProblem`, also used by `challenge_types`). `java` + a frontend + `h2` without a stack is UNSUPPORTED `persistence_unavailable` (it was RESOLVED although creation refused it); `java` + `h2` + `spring-boot` is UNSUPPORTED `stack_mismatch`; `java` + `angular` + `h2` + `spring-boot-jpa-h2` is RESOLVED. New `unsupported_reason` values: `persistence_unavailable`, `stack_mismatch`. A request without `stack_id` keeps its previous answers apart from that documented fix; creation sends its `stack_id` to the resolver and keeps its own checks as backstop.
- docs(catalog): `practical-technology-catalog.md` documents the field, the codes and the matrix with an H2 pin.
## Unreleased - retest contract after the end-to-end test of 2026-11-09 (back)

- fix(retest): an open batch always carries `confirmed_at` and `confirmed_by_user_id`, null included, instead of omitting them, so the front can tell an open batch from a confirmed one and resume it; `summary` and `items` stay absent in the list header.
- fix(retest): an item whose AI criteria wait for the authorization no longer proposes the plan grade the AI would replace: `proposed_quality` is null and `change` is `UNKNOWN`, and it does not count as a rise, a fall or an unchanged grade.
- fix(retest): the summary of a confirmed batch counts `applied`, `unchanged_confirmed`, `excluded`, `superseded` and `conflict`, and keeps `rising`/`falling`/`unchanged` over the grades that were applied or left unchanged, so a confirmed batch of three unchanged attempts reads `unchanged = 3` instead of `0/0/0`.
- fix(retest): `tests_sha_used` and `outdated` read the newest confirmed retest item that applied or kept its grade, and fall back to the first dispatch pin; an attempt is no longer reported outdated right after a confirmed retest that ran with the current tests. Query change only, no migration.
- feat(retest): candidates and batch items carry `attempt_ordinal` and `submitted_at`, so a professor can tell the attempts of the same student apart. Which attempt counts for the grade stays a Motor rule.
- feat(retest): the `assessment.retest` package logs at INFO — the root level is WARN — and the queued, claimed, dispatched, regrade-finished, AI-authorized and confirmed lines carry `batch_id`, `item_id`, `attempt_id` and `organization_id`, the confirmation with its `adjustment_id`.
- feat(adjustment): a grade revision appended by a retest stores `origin = RETEST` (V182 relaxes the origin check; `recalculation_id` stays null for it), so the audit tells it from an adjustment a professor set by hand. The `CHALLENGE_GRADE_RECTIFIED` event keeps its shape.
- docs: `challenge-retest.md` and `attempt-grade-adjustments.md` describe the new fields, the confirmed summary, the logs and the origin.

## Unreleased - teacher Git clone works on Linux without Git Credential Manager

- fix(teacher-git): the Bash clone command (`teacher-git-clone.sh.tpl`, served by `GET /public/teacher-git/clone.sh` and used by the short Linux/macOS command) no longer stops with "Git Credential Manager is required." on a Linux PC without GCM, before exchanging the bootstrap. When GCM is absent and the OS is not macOS it stores the bearer through `git credential-cache --timeout=28800` (in memory, no plaintext file) and clones and configures the repository with `credential.helper=cache --timeout=28800`. GCM is still preferred when present, the macOS keychain fallback is unchanged, and the command still fails before consuming the bootstrap when no helper exists.
- docs(teacher-git): `teacher-git-local.md` describes the Linux fallback and its 8 hour lifetime.

## Unreleased - a submission without changes is not a pass

- fix(engine): a completed evaluation whose frozen submission has the same root Git tree as the verified starting commit of the attempt (nothing changed, including an empty commit with a new id) is closed with quality 0.00, `NOT_PASSED`, `type_gate_met = false` and the feedback `feedback.noChanges` (`PRACTICAL_FEEDBACK_NO_CHANGES`). Every publication path already honours that gate (legacy Motor announcement, global plan, LLM feedback), so the grade is no longer announced as passing and earns no reward. The check is `AttemptSubmissionChangeService`; when the trees cannot be compared (no frozen submission, no verified base, provider failure) the evaluation is left untouched. Rubric weights are not changed.
- fix(engine): the global plan and the standalone LLM publication of a submission without changes also carry the `NO_CHANGES` item, so the student sees why the grade is 0; before, `publishedGateItems` kept only the bug-fixing and refactoring categories. The two Git reads of the comparison now run before the grading transaction of `SandboxResultProcessor.process` opens (the processor writes through a `TransactionTemplate`), so a slow provider no longer holds a database connection. `type_gate_met` and `mandatory-type-conditions.md` document that it is also false for an unchanged submission of any type.
## Unreleased - explain failed grading criteria to students

- fix(grading): correction detail and summary responses now include `failed_criteria` with each unmet criterion's `criterion_id`, measured `score`, and configured `minimum`. A failed mandatory bug-fix or refactoring condition is identified as `challenge_type_gate`; the overall evaluator grade remains unchanged.
- docs(grading): `mandatory-type-conditions.md` describes the student-facing failure explanation.

## Unreleased - generated Java templates satisfy type-specific saves

- fix(workspace): generated Java bug-fixing templates now include a seeded incorrect `Main.sum` implementation and a hidden regression test and a public one (`GeneratedBugFixPublicTest` under `src/test/java/ar/edu/utn/visible/`, so the template satisfies the public-test requirement of a bug-fixing save) that detect it; generated Java refactoring templates receive a valid default `tests/refactoring.yml`. Existing authored files are preserved, and provisioning retries safely complete partially applied seeds.
- docs(workspace): `bug-fixing.md` and `refactoring.md` describe the generated starter content.

## Unreleased - the SQL runner image travels in the pairing stack (back)

- feat(sql): a `GIT` SQL attempt whose deployment sets `app.assessment.stack.languages.sql.image` (`APP_STACK_SQL_IMAGE`) receives `stack.runner_images` with the image pinned by digest, and the same stack is stored in `assessment_sessions.stack_snapshot`. An empty setting omits the field, so old Desktops keep receiving a valid v1 stack; a value that is not `<repo>@sha256:<64 hex>` answers 503 naming the setting; non-SQL attempts are unchanged.
- docs(sql): `sql-git-contract.md`, `sql-desktop-contract.md` and `functional-checklist.md` document the field, the configuration variable and the requirement that the image be publicly pullable.

## Unreleased - bug fixing and refactoring in TypeScript

- feat(bugfix): TypeScript bug-fixing challenges can be created, baselined and previewed. `DraftLayout` reads the `ProjectLayout` of the challenge language (Java keeps exactly its paths and messages; TypeScript uses `src/`, `visible/` and `tests/hidden/`), and `DraftSnapshot`, `DraftPathClassifier`, `PreviewFileValidation`, the snapshot store and the local runners use it. The Java-only gate of the preview service is gone. A language without a layout (C#, SQL) still answers `PRACTICAL_BUG_FIX_PREVIEW_LANGUAGE_UNSUPPORTED`. TypeScript needs the Sandbox (kafka mode): there is no local TypeScript runner.
- fix(bugfix): creating a BUG_FIXING or REFACTORING challenge in TypeScript (or JavaScript without `app.engine.local-node-runner.enabled`) is refused unless `app.engine.sandbox.mode=kafka`, as C# already is, because the local runner cannot run it and every baseline and preview would end as failed. The technology catalog stops publishing those pairs in a local deployment, and `ChallengeLanguagePolicy.creatableTypes` now asks `allows` for BUG_FIXING and REFACTORING, so it agrees with the creation rule.
- fix(bugfix): the baseline and the preview of a console challenge no longer read the template composition from the repository (two tree listings and one blob read per file); only a web challenge, which is the one that consumes it, does.
- docs(bugfix): `DraftSnapshot` accepts `tests/reference/**` (the instructor reference of the Spring Boot template) for every language, so a Java draft with a file there is no longer `PRACTICAL_TEST_SOURCE_MISPLACED`. It was already in the branch (b339aca22) and is now documented.
- feat(bugfix): JavaScript bug fixing is ready and off. `app.challenge.bug-fixing.javascript.enabled=true` turns it on, even with its toolchain enabled.
- feat(refactoring): TypeScript refactoring. `JavaScriptStaticAnalyzer` takes a dialect and is registered for TypeScript in the refactoring capability only, so no other challenge type gets new dimensions. The technology catalog publishes BUG_FIXING and REFACTORING for TypeScript with `frontend_kind none` and no persistence.
- fix(refactoring): a project with no file of the analyzer language reports a parse failure instead of scoring 100.
- fix(refactoring): strings in type position and the paths of `import`/`export` are not duplicated literals, so a correct refactoring of a typed starter no longer looks worse than its original.
- fix(criteria): an exported top-level `const` (`export const MAX_ITEMS`) is a module-level constant, so the JavaScript and TypeScript naming criteria no longer penalize an exported UPPER_CASE constant. This one also applies to the rubric of ordinary JavaScript and TypeScript challenges; a retest of an old attempt can score its naming criterion higher.
- fix(bugfix): the composition a preview of a web challenge runs with is read at the template commit of the request, not at the commit the challenge has when the preview is dispatched. V181 adds `bug_fix_previews.template_commit_sha` (nullable, so earlier previews keep reading the commit of the challenge at dispatch). Before, a save between the request and the dispatch could run the retained files and tests with the stacks, component roots or grading profile of a newer composition.
- docs: `bug-fixing.md` (languages and layout table, the commit of a preview), `refactoring.md`, `typescript-activation.md`.

## Unreleased - stack and profile parity across grading runs

- fix(regrade): a teacher re-correction sends the `component_stacks`, profile and publication identity of the frozen publication of the attempt, as a first grade does, even when the `stack_id` of the challenge is not a web stack. Before, those stacks were dropped while the frozen tests stayed. A publication without stacks sends exactly what it sent before.
- fix(engine): a pinned dispatch never travels with a profile that contradicts its stacks (Sandbox #733). A pin taken before the stacks could travel, for example `java21-junit`, is repeated as it was, without stacks, so the Sandbox still recognizes its idempotency key. If the challenge declares a web stack, that pin would run the service as a console, so the dispatch is refused with `WebStackNotDispatchableException` and the correction closes as not dispatchable.
- fix(refactoring): a starter run or preview of a refactoring challenge with a web stack sends the `component_stacks` of its composition and the `grading_profile` those stacks declare, as a first grade does. These runs have no publication, so the stacks are read from `.tpi/composition.json` of the template at the commits the row already stores, outside the transaction, and a restart derives them again with no new column. Creation accepts a `stack_id` on this type, so such a challenge can exist. When the stacks cannot be determined (no composition, no component with a stack, the dispatch flag off, or no profile in the contract) the run is not sent and ends `INVALID` with its reason. Other challenges send exactly what they sent before: language profile and no stacks.
- fix(bugfix): the baseline and the preview of a bug-fixing challenge with a web stack send the `component_stacks` of its composition and the grading profile those stacks declare, instead of refusing the run. The composition is read at the commits the run stored (a preview takes the one in the submitted draft first), outside the claim transaction, so a redispatch sends the same stacks. A stack that cannot be determined, or would run the service as a console, fails closed with `STACKS_UNRESOLVED` without calling the Sandbox. Without it such a challenge never had a READY baseline, which its attempts need to be graded. Challenges without a web stack send what they sent before.
- fix(bugfix): a draft test path with a parent segment (`..`) is always misplaced. `DraftSnapshot.misplacedTests` only checked the prefix, so `components/api/src/test/java/../../../x/Y.java`, or the same under `src/test/java/` or `tests/src/test/java/`, was accepted as a test of the declared component and could climb out of the folder it appeared to be inside. Canonical and declared test paths without a parent segment are accepted as before.

## Unreleased - several HTTP backends (back)

- test(composition): `MultiServiceCompositionTest` pins that with `max-http-services` at 2 two selected HTTP backends with `source_root` validate and publish, the suite map gives one component per suite, and a third backend is still `STACK_MULTI_SERVICE_UNAVAILABLE`. The deployment default is now 2.
- feat(composition): `app.composition.max-http-services` now defaults to 2 in `application.yml` (env `COMPOSITION_MAX_HTTP_SERVICES`; set it to 1 to go back). It requires the Sandbox per-component grading (`sandbox.composition.per-component.enabled`); see `composition-activation-runbook.md` in tpi-sandbox. The code fallback `CompositionLimits.DEFAULT_MAX_HTTP_SERVICES` stays 1. `CompositionPropertiesTest` pins the shipped value.
- feat(composition): adding a component to a challenge with a private evaluation also proposes `tests/composition-evaluation.json` with its entry (`source_root` equal to its `root`, `hidden_tests` empty), selected when `selected_components` has room and a support component with the `COMPONENT_NOT_SELECTED` warning otherwise. Additive only: nothing is created, overwritten or removed. `scaffold-preview` answers a new `warnings` list and reads `draft.evaluation_json`, falling back to the saved evaluation.
- docs(composition): `composition-v2.md` no longer says a selected component without suites ends the run in an infrastructure error (Sandbox answers `no_hidden_tests`), and documents what must hold in Sandbox and Desktop before an operator raises `COMPOSITION_MAX_HTTP_SERVICES`.

## Unreleased - results by component

- feat(engine): the grading-job answer reads the root `components[]` of a multi-component run (Sandbox result schema version 3). The correctness evidence exposes `components` (`component_id`, `status`, `compilation_status`, `compilation_reason`, `earned`, `max`) and `suites[].component_id`, to student and teacher. One component that did not compile or has no hidden tests no longer voids the attempt, a null component score counts as 0, and no component compiled is a grade 0 (`NO_COMPILE`) instead of "not graded". `no_hidden_tests` is its own state and never a compilation failure. A component infrastructure failure withholds the whole grade; automatic retry does not exist yet. An answer with no `components` is stored and exposed byte for byte as before.
- docs(engine): `suite-visibility.md` describes the results by component and their wire.
## Unreleased - a stack is judged by the function its mode runs (back)

- fix(composition): `ComponentStackPolicy` reads a table per mode instead of requiring every stack to describe a BACKEND: an `HTTP_SERVICE` or `CONSOLE` stack describes a BACKEND component and a `BROWSER_DEV_SERVER` stack a FRONTEND one, so the policy accepts a frontend stack as soon as the contract publishes one (none is published yet). Every existing stack answers exactly as before, with the same codes and the same `components/<id>` root rule. Selecting a frontend for grading, the seed's frontend selection, `AngularProjectLayout` and the Angular `BuildConfigRule` wait for E4 and the Sandbox phase.

## Unreleased - the stack contract is read tolerantly and only what is resolvable is offered (back)

- fix(composition): `WebStackContractReader` no longer refuses a contract that publishes a stack this build does not support yet (a frontend stack such as Angular or Vitest, or a new framework, persistence or mode), so such a contract no longer breaks startup. `isResolvable` answers which combinations this build runs, `WebStackAvailabilityService.webStacks()` lists only those, and a stack that is not resolvable is never offered, found by `availabilityOf` or provisioned by `StackBaseTemplates.requireStack`. Structural rules are unchanged: unknown members, duplicated keys, ids or combinations, an `HTTP_SERVICE` stack without its runtime contract, a stack that does not run as a service declaring one, a readiness probe that is not `HTTP`, a missing member and the grading profile of a resolvable combination are still refused. `STACK_CAPABILITY_UNKNOWN` for an unknown framework, persistence or mode and `STACK_COMBINATION_UNSUPPORTED` are gone; every stack that was already published reads identically.

## Unreleased - a second stackless HTTP backend is refused when it is added (back)

- fix(composition): adding a component ran the stack policy only when the professor picked a `stack_id`, so a second backend without one was accepted by `scaffold-preview` and only caught at validation. The policy now runs with or without a stack and reports what the new component introduces under `stack_id`, or under `technology_id` when it names none, so the second stackless HTTP backend is `STACK_MULTI_SERVICE_UNAVAILABLE` when it is created and the console backend stays accepted. A problem the draft already had still never blocks an unrelated component, and `initial-preview` consults the same check without a `stack_id`.

## Unreleased - migration of the unpublished compositions

- feat(composition): `POST /api/practical-challenge/composition/migration` (ADMIN through `practical-challenge.challenge.write` plus `hasRole('ADMIN')`, so no new permission code and no catalogue change) completes the composition files of the challenges authored before they were written. For each unpublished challenge with a composition it commits, through the shared template compare-and-swap, the `source_root` of every component in `tests/composition-evaluation.json` and the `suite_to_component` map derived from `tests/components/<id>/` in `tests/grading.yml`, keeping the rest of the file byte for byte and writing each file where it already lives, so a template with a prefix keeps its layout. An empty body is a **dry run**: writing needs `"dry_run": false`. A second run creates no commit, and a challenge that fails never stops the batch. A published challenge stays frozen (`PUBLISHED`), one with no composition or no selected components is left alone, and one whose attempts or READY bug-fixing or refactoring baseline are bound to the current tests commit is skipped (`ATTEMPTS_PIN_TESTS`, `BASELINE_PINNED`) so retest never sees an outdated attempt. The commit records the `MIGRATION` template origin and the identity of `app.composition-migration`, not a professor. V172 widens the ledger check to admit that origin.
- docs(composition): `composition-migration.md` is the runbook: dry run first, how to read the per-challenge report, what each reason means and the recovery.
## Unreleased - a component is created with its starter hidden test

- feat(composition): a component added to a composition is created with one starter hidden test, so it is evaluable from creation and the professor does not have to write the first one. It is written under `tests/components/<component id>/`, the folder `suite_to_component` is derived from: `src/test/java/ar/edu/utn/hidden/<Component>StarterTest.java` (JUnit 5) for Java and `hidden/<id>-starter.test.js` (Vitest) for JavaScript. `tests/composition-evaluation.json` declares it with the id `starter` and the TEST task of the component, for a component the evaluation selects. The save that adds the component writes both, and the stack seed writes them with the composition of a challenge created with a web stack. A class or a visible test already at that path wins, a second save repeats nothing and creates no tests commit, and a challenge without a composition is byte-identical. A component created before this, a component with no TEST task (a frontend) and a C# component — whose hidden test needs a `HiddenTests.csproj` the platform does not pin — get none and keep the publication warning.
- docs(composition): `composition-v2.md` describes the starter hidden test, where it lives and for which technology it cannot be produced.

## Unreleased - suite_to_component derived from the hidden test folders

- feat(workspace): a template save of a challenge with `selected_components` derives `suite_to_component` in `tests/grading.yml` from where the classes of each suite live under `tests/components/<component id>/`, for Java, Vitest and .NET selectors. Only that block is spliced, and a correct map creates no tests commit. A suite in two folders (`PRACTICAL_GRADING_SUITE_SPANS_COMPONENTS`), a suite outside every folder when others resolve (`PRACTICAL_GRADING_SUITE_WITHOUT_COMPONENT`), a suite in an unselected component (`PRACTICAL_GRADING_SUITE_IN_SUPPORT_COMPONENT`) and a map that cannot be updated safely (`PRACTICAL_GRADING_SUITE_MAP_UNWRITABLE`) are refused with `422`. A Git push gets the same refusals, plus one for a missing or incorrect map. A challenge with no selection and one on the old layout are unchanged.
- fix(workspace): hidden tests only under the folder of a selected component now satisfy the requirement of a hidden test.
- fix(workspace): the folder derivation runs before the grading contract on an editor save and its block is what the contract validates, so the contract can no longer settle a block the folders disagree with. With two or more selected components and no block the save writes the derived one under `app.grading-contract.mode=on` instead of refusing it with `GRADING_SUITE_MAPPING_MISSING`; with exactly one selected component a suite whose classes live in the folder of another component is refused with `422 PRACTICAL_GRADING_SUITE_IN_SUPPORT_COMPONENT` and one split across two folders with `PRACTICAL_GRADING_SUITE_SPANS_COMPONENTS` in `off`, `shadow` and `on`, instead of being assigned to that component. A challenge whose hidden tests stay on the old layout still gets the block the contract derives, and an already correct map still creates no tests commit.
- docs(composition): `composition-v2.md` describes the derivation.
## Unreleased - configurable HTTP services and selection limits (back)

- fix(composition): `app.composition.max-http-services` (env `COMPOSITION_MAX_HTTP_SERVICES`, default 1) replaces the fixed limit of HTTP services, and a backend without a `stack_id` now counts when it runs as an HTTP service, so two stackless HTTP backends are `STACK_MULTI_SERVICE_UNAVAILABLE`. A console backend and a frontend do not count. `app.composition.max-selected-components` (env `COMPOSITION_MAX_SELECTED_COMPONENTS`, default 4, the Sandbox's `sandbox.composition.max-graded-components`) caps `selected_components` with `COMPONENT_SELECTION_LIMIT_EXCEEDED`; 6 declared components stay allowed by `app.composition.max-components`. A stored document over a limit is reported as not publishable on read and is not rewritten.

## Unreleased - publish a component that does not score, with a warning (back)

- fix(composition): a selected component without hidden tests no longer blocks publication and scores 0; `COMPONENT_NOT_EVALUABLE` is gone. The composition verdict (`validate`, `validate-draft` and the composition read) gains an additive `warnings` list next to `diagnostics`, `[{"code": "COMPONENT_NOT_SCORED", "component_id": "...", "message": "..."}]`, also for a component with visible tests only. A warning does not change `status`, `publishable` or any frozen hash, and a fully tested composition answers the same as before plus `"warnings": []`. `CMP-009` now counts hidden tests only, so visible-only components get it too. `StackCompositionSeed` still seeds nothing for a tree without a visible test. **Do not merge until Sandbox accepts a selected component with no suite.**
- fix(composition): a selected component without hidden tests no longer blocks publication and scores 0; `COMPONENT_NOT_EVALUABLE` is gone. The composition verdict (`validate`, `validate-draft` and the composition read) gains an additive `warnings` list next to `diagnostics`, `[{"code": "COMPONENT_NOT_SCORED", "component_id": "...", "message": "..."}]`. A warning does not change `status`, `publishable` or any frozen hash, and a fully graded composition answers the same as before plus `"warnings": []`.
- fix(composition): the warning keys on the suites that actually grade, not on `evaluation.components[].hidden_tests`. A component scores only through the suites of `tests/grading.yml` that resolve to it, through the teacher's `suite_to_component` or the single-selection derivation of the grading contract, so a declared hidden test no suite selects keeps `COMPONENT_NOT_SCORED` (the starter test #523 writes declares no suite) and a suite that scores the component removes it. The composition verdict and the composition read pass the descriptor, and `CMP-009` reports the same rule through the template validation.
- fix(workspace): with `app.grading-contract.mode=on`, a challenge whose selected component has no suite is published with that warning instead of being refused: neither `GRADING_SUITES_EMPTY` nor a selected component without a suite is reported, which is the product decision that publishing does not require a suite (Sandbox accepts that state since its #749). A block that names a suite the descriptor does not declare, that leaves a declared suite unmapped, or that points to an undeclared or unselected component is still refused. `StackCompositionSeed` seeds the starter hidden test of a Java component and nothing for a tree with nothing to evaluate.
## Unreleased - a published challenge keeps its frozen template

- fix(publication): a challenge with a publication refuses `POST .../template/sync`, a statement edit that rewrites the repository and a teacher Git push with `409` / `PRACTICAL_CHALLENGE_ALREADY_PUBLISHED`. Before, those writes moved `version_commit_sha` away from the frozen `main_sha`, and every new attempt failed with `PRACTICAL_TEMPLATE_NOT_READY` with no way out from the app.
- docs: `practical-publication.md` and `error-contract.md` describe the refusal.

## Unreleased - rubric coverage for every language and combination, plus richer student feedback

- test(criteria): golden safety net (`golden/coverage`) that pins the reports, applicability, evidence, plan, presets, compile feedback and the stored rubric and plan documents for every language and for backend plus frontend combinations.
- docs(feedback): `docs/feedback-relevamiento.md` surveys what the student reads per layer and language.
- feat(criteria): the applicability a rubric or plan was saved with is frozen (`criteria.applicability_revision`, plan `applicability_revision`); stored documents keep scoring the same when a language gains support.
- feat(criteria): TypeScript is read with tree-sitter for eight criteria, `inheritance_polymorphism` included.
- feat(criteria): five SQL quality criteria (`sql_no_select_star`, `sql_explicit_joins`, `sql_clear_aliases`, `sql_required_clauses`, `sql_forbidden_constructs`), not applicable in every other language.
- feat(criteria): a rubric item may name a component of the challenge composition (`component`); new `GET /challenges/{challenge_id}/evaluation-rubric/components`.
- feat(criteria): `required_endpoints` for Spring, the JDK `HttpServer` and ASP.NET (minimal APIs and controllers).
- feat(criteria): presets `api-basic`, `spring-web`, `aspnet-web` and `fullstack`; `GET /criteria-presets` accepts an optional `challenge_id`.
- feat(rubric): `correctness_minimum` next to `correctness_threshold`; `applicability_reason` in the rubric validation and view.
- feat(feedback): C# and TypeScript compile errors are located and worded in Spanish; criteria findings carry `message_key` and a why/how explanation from the properties; the student gets its own criteria summary, the findings ordered by weight and grouped by file; the plan feedback says what each criterion found (`V179` adds `grading_plan_run_items.student_evidence`).
- docs: `docs/app_doc/rubric-coverage.md`.

## Unreleased - code review published without comments

- fix(review): `POST .../code-reviews/draft/publish` no longer answers `409` when there are no comments. A draft without comments is published as is, and without a draft a new round is opened on the frozen submission (its SHA read from the submission metadata) and published at once, so a professor can publish only a summary, or an empty round to attach a grade to. A publication that lost a race, a changed submission or a closed course still answer `409`.
- docs: `attempt-code-reviews.md` describes the optional comments.

## Unreleased - criterion feedback may state its own score

- fix(grading): the guard no longer rejects the feedback of a criterion that states that same criterion's own score ("...so the criterion receives a score of 0" with the entry's score at 0) as `GRADE_CLAIM`, which sent the whole plan run to `REVIEW_REQUIRED`. Only a bare score wording equal to the entry's own score is accepted, and not when a global word ("overall", "across", "total", "challenge", "submission" and the like) sits right next to the number or opens the clause; final/overall/total grade wording, direct address, weights, the summary and the code comments are rejected as before.
## Unreleased - stack layer manifest upload

- fix(stack-layer): accept signed builder manifests while checking the layer digest and blob size, and preserve their exact bytes for desktop signature verification.

## Unreleased - desktop readiness before the activation

- feat(assessment): the desktop app tells Practical that it finished preparing (images and workspace) and is ready to clone with `POST /assessment/sessions/{id}/ready` (assessment session token, `INGEST` scope, 204, idempotent: the first moment is kept on the session as `desktop_ready_at`, and a new pairing starts without it). The signal also counts as a connection signal.
- feat(assessment): with `app.assessment.activation.require-desktop-ready` (`ASSESSMENT_ACTIVATION_REQUIRE_DESKTOP_READY`, on by default), `desktop_connected` of `GET /attempts/{id}/provisioning-status`, which the Motor activates on, is true only for a desktop that is connected and ready, and the activation of a connected desktop that is still preparing is refused with the retryable `PRACTICAL_DESKTOP_NOT_CONNECTED` (`params.desktop_ready = false`). With the Engine's asynchronous opening, the clock of a desktop attempt then starts right before the clone instead of during the image download, with no Engine change. The heartbeat, the session status and `desktop_last_signal_at` keep reporting the real connection. It only acts on attempts that asked for activation, so with the Engine flag off it changes nothing. With the Engine flag on, the desktop image the web launches (`ASSESSMENT_DESKTOP_IMAGE_REF`) must already send the signal, or the attempts of older apps wait until their technical lifetime; set it to false to activate on the connection alone again.
- chore(db): `V174` adds `assessment_sessions.desktop_ready_at`.

## Unreleased - Spring Boot refactoring authoring

- feat(refactoring): a Java `REFACTORING` challenge can be authored with the `spring-boot` stack. Draft completeness, preview and baseline resolve the project under `components/api`, keep the policy and private tests under `tests/`, and dispatch the `api -> spring-boot` component stack with the `java21-spring` profile. A deployment without component-stack dispatch fails closed instead of falling back to the console profile. Local mode does not run stack-backed refactoring previews or baselines.
- feat(refactoring): `spring-boot-jpa-h2` is disabled for refactoring in the authoring screen and refused by creation with `STACK_UNAVAILABLE`; other challenge types keep accepting it. Student attempts and publication dispatch are unchanged.
- docs(refactoring): the template layout documents the stack project root, the authoring profile and the H2 restriction.

## Unreleased - grading contract validated while authoring

- feat(workspace): one grading contract layer (`workspace/gradingcontract`) checks `tests/grading.yml` against what the Sandbox enforces when it grades, so a teacher finds out while authoring instead of after the students submit. It runs on the editor save (refuses with `incomplete-challenge-content`), on the publication readiness (`content-status`, also the pool draw and `content-exists`), on Git pushes and certification (new rule `SUP-008`) and in the provisioning. Rules: `tests/composition-evaluation.json` and `suite_to_component` come together; the block names every suite and only declared, selected components; every selected component owns a suite; `grading.yml` declares the profile Practical dispatches with (no change to the dispatched profile); a web stack challenge has a composition component that carries its stack.
- feat(workspace): the contract has an `app.grading-contract.mode` switch (`off`, `shadow`, `on`) like the template validation. It starts in `shadow`: it evaluates and logs `GRADING_CONTRACT_UNMET` in every flow without rejecting a save, blocking a publication or keeping the challenge out of the pool, and `SUP-008` is a `WARN`; `off` does not evaluate, and `on` rejects, blocks and turns `SUP-008` into an `ERROR`, after the audit of the document. Each problem now carries the file it is about, so a save answers `tests/composition-evaluation.json: ...` instead of always blaming the descriptor, a challenge without `grading.yml` is no longer blocked by an unreadable composition file it does not use, and `SUP-008` also reads the legacy `grading.yml`/`template/grading.yml` of the `tests` branch. A challenge created with a web stack is reported as `GRADING_WEB_STACK_NOT_DISPATCHED` when the deployment does not send component stacks, instead of accepting a profile that the dispatcher can never use.
- feat(workspace): with exactly one selected component the `suite_to_component` block is derived (every suite on that component) and written by the editor save and by a new provisioning step (`Map grading suites to the selected component` on `tests`). A block the teacher wrote is never overwritten; with two or more selected components the save asks for an explicit block. Existing challenges are not backfilled: `docs/app_doc/grading-contract.md` lists them read-only with `scripts/grading-contract/audit_grading_contract.py`.
- docs: `grading-contract.md` (flows, modes and rollout), `SUP-008` in `template-validation.md`.

## Unreleased - root gitignore of generated repositories

- fix(workspace): generated repositories now carry a complete root `.gitignore`. A repository composed from a web stack template merges the root ignore files of the stack and frontend templates (the stack copy is still kept under `components/api`), always adds `node_modules/`, `.angular/` and `dist/` when an npm frontend is present, and ignores `bin/`/`obj/` for C# or `target/` for Java. An existing root file is completed without dropping its order or comments and without duplicating lines, so a retried provisioning commits nothing. A safety net for every provisioning, with or without a stack, completes the root ignore file when any `package.json` at any depth has a `node_modules` folder that no ignore file at the root, at the package folder or at an ancestor covers; a repository without a package gets no npm rules. Without this, `npm ci` left more than 500 files / 5 MiB in the delivery and the Desktop rejected it. No template pin is repinned here.
- docs(provisioning): `challenge-provisioning.md` describes the merged root ignore file and the safety net.

## Unreleased - challenge catalog pagination (issue #474)

- feat(challenges): add opt-in server-side database pagination to `GET /challenges` (`GET /api/practical-challenge/challenges`) to limit query payload size while retaining badge calculation. Requests omitting `page` preserve the legacy JSON array response (`List<PracticalChallengeSummaryResponse>`) indefinitely for backwards compatibility during staged deployments. Providing `page` (0-based integer, `>= 0`) activates paginated envelope mode returning snake_case metadata: `content`, `page`, `size` (1..100, default 50), `total_elements`, `total_pages`, and `last`. Passing `size` without `page` or providing invalid ranges (`page < 0`, `size < 1` or `size > 100`) responds with `400 Bad Request`. Ordering is deterministic by `creation_datetime desc, id desc`. Both legacy and paged modes filter pool bases in SQL prior to pagination limits, compute variant counts and resolve technologies only for page elements, and preserve organization isolation and cohort permissions. Frontend catalog consumption paginates sequentially across cohorts, accumulating full cohort items to compute pool badges, gracefully ignoring failed cohorts without deceptive partial counts.

## Unreleased - technical abort accepts the echo of Practical's own abort (back)

- fix(assessment): the technical abort command confirms an abort Practical itself recorded for `DESKTOP_WAIT_LIFETIME_EXPIRED` instead of answering `400`. The sweeper aborts a READY attempt nobody paired a desktop to within the wait lifetime; with `APP_ATTEMPTS_ASYNC_PROVISIONING_ENABLED` the Motor read that abort and sent it back through `POST /attempts/{id}/abort` with the same reason, which `AttemptTechnicalAbortService` rejected as not a caller reason, so the Motor retried every three seconds forever. A Practical-owned reason is now accepted only when the attempt is already technically aborted with that same reason, and answers the existing idempotent replay (`already_aborted=true`, recorded abort key and cleanup state, nothing revoked again). It still never starts an abort: on a healthy attempt, an attempt aborted for another reason or an unknown attempt it stays `400` and no fence is written, and any other unknown reason is still `400`.

## Unreleased - e2e remediation, asynchronous activation identity (back)

- fix(assessment): the activation of an attempt compares the course with the `requested_course_id` the attempt was opened with, not with the course of the challenge. With `app.attempts.async-provisioning.enabled` on in the Motor, every activation answered `409 PRACTICAL_ALREADY_ACTIVATED` ("The activation identity does not match the attempt") in a loop every three seconds and no attempt of the last two days ever activated: `AttemptActivationService.requireIdentity` took the course from `challenge.course_id` (the catalog course the challenge was authored for), while the Motor activates with its own course of the attempt, which is exactly the `requested_course_id` Practical returned to it and which its client checks before continuing. The two are different ids (a challenge of course `9a6cd8df` was requested with `b1b54a05`). The course of the challenge is now only the reference for an attempt that kept no requested course. The existing tests used the same course for both, so they could not see it.

## Unreleased - re-correction with frozen tests

- fix(regrade): a teacher re-correction of an attempt whose publication froze a tests commit runs with that commit instead of the current tests of the challenge, as a first grade does. Bug-fix and refactoring references still win, and an attempt without a frozen commit keeps the current tests. Retest is unchanged: it runs against the current tests by design.

## Unreleased - e2e remediation, content event follow-up (back)

- fix(workspace): the content announcement at READY no longer fails outside a session, and a challenge that never got it is repaired by its next save. `announceGeneratedContent` loaded the challenge with `findById` from the provisioning job, which is not transactional, so reading its catalog failed with `Could not initialize proxy [ChallengeTypeEntity#...] - no session`; the failure was only a warning, Motor kept `content_reference = NULL` and the publication still answered `409 incomplete-challenge` (reproduced on a new ASP.NET challenge). It now uses `findByIdWithCatalog`. Motor dead-letters a second first-content event, so the announcement first asks the outbox whether one was ever enqueued for the challenge (`PlatformEventOutboxService.hasEvent`, `EventPublisher.practicalContentAnnounced`), and `publishTemplateCompletion` sends it on any save of a pool base that was never announced, not only on the save that completes the content. Challenges created while the failure existed are fixed by saving them once: edit any file and save.
## Unreleased - load and stress tests for the evidence ingestion

- test(load): add the opt-in Maven profile `load` and `AssessmentBatchIngestionPostgresLoadTest`, which drives the signed-batch ingestion service on a real PostgreSQL behind a 10-connection pool: a steady run and a stress ramp up to 100 concurrent sessions, asserting that nothing is lost, duplicated or chain-broken and reporting throughput and latency percentiles. Tests tagged `load` are excluded from the normal build and the CI (`surefire.excludedGroups`). Reference numbers and how to run it are in `docs/app_doc/testing-load.md`. No change under `src/main`.

## Unreleased - e2e remediation, third batch (back)

- fix(workspace): the statement of a web stack challenge is derived from the README of its backend component. `WorkspaceService.deriveStatementFromReadme` only read `<editor root>/README.md`, but a challenge generated with a stack keeps its project under `components/api`, so the README was never found and the statement of every such challenge stayed empty after the save that the editor itself asks for ("La consigna no esta publicada: guarda el contenido para generarla desde el README"). It now reads the README under the same backend root the completeness rule uses (`backendRootOf`), and judges whether it changed on that same path, so a statement edited through `PATCH` is still never overwritten by an untouched README. Challenges at the root layout are unaffected. An empty statement did not block publishing (see the previous entry); it left the LLM grader without a statement. Challenges already created get it on their next save.
- fix(workspace): a pool base generated complete tells Motor its content when it becomes READY. `PRACTICAL_CONTENT_PERSISTED` was only sent by the template save that takes the content from incomplete to complete (`WorkspaceService.publishTemplateCompletion`, `plan.wasIncomplete()`), and a template generated complete (a web stack, "Armar ahora") never goes through that save, so Motor kept `content_reference = NULL` and answered `409 incomplete-challenge` to `PATCH /challenges/{id}/estado`: the professor saw "No se pudo publicar el desafio" although the freeze had been confirmed. `ChallengeProvisioningJob` now calls `WorkspaceService.announceGeneratedContent` right after the run that moved the row to READY, which reads the tree with the same completeness rule as the save and enqueues the event once with the generated main commit. A variant, a still incomplete tree and a run that lost the row announce nothing; a failure is logged and never undoes READY. Challenges already stuck without the event are not repaired by this change.

## Unreleased - e2e remediation, second batch (back)

- fix(assessment): a re-correction or bug-fix run of a web-stack challenge is never sent to the Sandbox as a console. The Sandbox grades a service only when the dispatch declares its `component_stacks` (a `java21-spring` job without them is run with the plain JUnit launcher, which its image does not carry, and a `java21-junit` one is refused with `invalid_grading_config` because the `grading.yml` declares `java21-spring`). `SandboxRegradeRunner` now takes the stack decision of an ordinary dispatch for such a challenge: it sends the `component_stacks`, publication and stack profile of the frozen publication of the attempt, and when they cannot travel (no publication with stacks, the dispatch flag off, or only `CONSOLE` stacks) it ends the copy in `ERROR / WEB_STACK_NOT_DISPATCHABLE` before committing the snapshot. The bug-fix baseline and preview have no publication, so `SandboxBugFixBaselineRunner` and `SandboxBugFixPreviewRunner` fail closed with a stable reason for such a challenge without calling the Sandbox. Challenges without a web stack are not affected: same language profile, no stacks.
- fix(engine): a Spring Boot challenge is graded with the Sandbox profile its stack declares. `HttpSandboxDispatcher` chose the profile only from the language toolchain, so every Java dispatch carried `java21-junit` even when the `grading.yml` of the challenge asked for `java21-spring`, which the Sandbox rejected with `invalid_grading_config` (finding B-038). When component stacks travel (`app.fullstack.dispatch-component-stacks`), `ComponentStackDispatch.profileOf` takes the `grading_profile` the shared contract declares for the first component that runs as a service, skipping the `CONSOLE` stacks of the composition; without stacks the language profile applies as before (ASP.NET declares `dotnet10-mstest`, the same as its language).
- fix(engine): a challenge created with a web stack (`HTTP_SERVICE` in the contract) is never dispatched as a console run. When no component stack can travel (no publication with stacks, or the dispatch flag off) or the run would ask for a profile other than the one the contract declares for that stack, the dispatcher throws `WebStackNotDispatchableException` before calling the Sandbox; the sweeper closes the correction on its first pass as `ERROR / WEB_STACK_NOT_DISPATCHABLE` and the retrier clears the durable dispatch intent of the frozen attempt instead of evaluating it again on every sweep. A matching profile alone is not enough: the contract can declare for a web stack the same profile as its language (ASP.NET declares `dotnet10-mstest`), so a run without its stacks is still a console. No false zero is published (finding B-025) and no retry that cannot change the deployment burns the three-hour window. The reason is stable and a teacher `requeue` can retry it once the web chain is on. Challenges without a web stack are not affected.
- fix(assessment): a retest or first grade of a web-stack challenge takes the same stack decision as an ordinary dispatch instead of always sending the language profile: `RetestSandboxDispatcher` sends the `component_stacks` and profile of the frozen publication, and when they cannot travel it fails closed with `FAILED / WEB_STACK_NOT_DISPATCHABLE` instead of running the service as a console (finding B-038). The profile is also resolved from the challenge's `stack_id` when the composition does not provide it, but a matching profile is not enough for the same ASP.NET reason. The retest item carries its own stable reason so a teacher can tell this case from any other dispatch failure.
- fix(engine): a run the Sandbox failed (`INTERNAL_ERROR`) is closed as an environment failure when its notice arrives, instead of waiting for the next sweep to read it (finding B-035: about 2.5 minutes of "se completan solos" before the honest error). It is the same closure `SandboxRunReconciler` gave it ("given up at once"), through the same processor, so it needs nothing from the Sandbox team: the failed run is terminal there and a retry with the same key would only read it again. A teacher can still reopen it with the correction requeue.
- fix(assessment): the revocation of the Users assessment credential at the freeze (`AttemptFreezeService`) is tried up to three times, 250 ms apart, before the failure is reported, and the final failure is logged at `ERROR` as `ASSESSMENT_TOKEN_REVOKE_FAILED attemptId=...` so the attempts whose credential may still be valid can be found (findings B-016 and B-036: a single `503` of `users-service` was a silent `WARN`). `HttpUsersAssessmentAccessTokenRevoker` treats a `404` as revoked, so repeating the call is safe. The submit never fails because of the revocation.
- feat(grading): the published feedback of the correctness criterion of a global plan now says what was measured: "Passed X of Y tests." and "Tests that failed: ..." (at most five names, each at most 80 characters, then "and N more."). `CorrectnessFeedbackDetail` reads the stored correctness evidence of the correction of the run through the same student projection the correction view applies (`DimensionEvidence.forStudent`), so a test of a suite that asked to hide its tests is never named, and a suite that asked for the score alone also loses the counts. A correction without readable evidence leaves the sentence as it was. Completes the second half of finding B-023.
- feat(observability): the desktop submit (`AssessmentSubmitService`) times its phases with the existing `ProvisioningTimings`, flow `attempt_submit`: `resolve_head` and `read_files` (Git provider), `freeze` (database and token revocation, including the up to 500 ms of pauses between the three revocation attempts) and `dispatch` (hand-over to the Sandbox). Each emits a `provisioning.timing` log line and a `provisioning.phase` timer, so the 12 to 14 s of finding B-017 can be attributed to a phase before anything is changed. No behavior change.
- test(assessment): an ended session cannot renew its token and no credential is issued (`SessionTokenRefreshServiceTest`); the code already answered 401, the case was untested.
- fix(workspace): a pool variant is given the content of its base reading the base commit from the repository of the base. `PoolBaseContentCopier.copyBranch` asked the repository of the variant for the commit the base is READY with, which the provider answers with `422 No commit found for the provided SHA`, so every new variant ended `FAILED`. A base without a repository URL is a transient wait like a base that is not ready. `PoolBaseContentCopierTest` now rejects the base SHA when it is asked of the variant repository.
## Unreleased - regression matrix of the technology selection

- test(catalog): `TechnologySelectionResolverCombinationMatrixTest` pins the status and reason of every backend (`java`, `csharp`, `javascript`, `typescript`) x frontend (none, `angular`, `typescript`, `javascript`) x persistence (none, `h2`) combination through `TechnologySelectionResolver`. No resolver behavior changes.
- docs(catalog): `practical-technology-catalog.md` documents the matrix and drops the stale `csharp_standalone_only` row and the "C# keeps its stacks without any frontend" statement.

## Unreleased - initial composition of a challenge created with a web stack

- fix(composition): `POST /challenges/{id}/composition/initial-preview` without `stack_id` now plans with the stack persisted on the challenge when the row also has `components_layout`, instead of demanding the toolchain files at the repository root. A challenge created with a web stack (for example ASP.NET) answered `TEMPLATE_LAYOUT_INCOMPLETE` because its template lives under `components/api`; it now answers `PROPOSED` with only `.tpi/composition.json` (backend `components/api` with its `stack_id`, frontend untouched) and never re-places the template. An explicit `stack_id` and a challenge without a persisted stack or without `components_layout` behave as before.
- docs(composition): `composition-v2.md` describes that case beside the `stack_id` variant of `initial-preview`.

## Unreleased - network fault injection tests

- test(resilience): add 59 WireMock fault-injection tests (connection reset, empty or malformed response, stalled body, read timeout, transient statuses) for the sandbox result and execution REST clients, the Backoffice parameter reader and the Motor authoring context. They lock that every transport failure reaches the caller as the client's domain exception and that a slow peer is cut at the read timeout. `docs/app_doc/testing-resilience.md` records the guarantees and two findings (unbounded body read in the dispatch client, `408` classified as a permanent rejection). No change under `src/main` for these.
- test(resilience): add `LlmOutboxDispatcherBrokerFaultTest` (broker and database faults of the outbox publisher) and `SandboxResultErrorHandlerTest` (retry, dead-letter and never-block policy of the sandbox result listener).
- fix(llm): `LlmOutboxDispatcher.dispatch()` no longer skips the rest of the batch when one row cannot be locked or inspected; each row is reviewed in isolation and the failure is logged.

## Unreleased - operator-tunable attempt provisioning capacity

- fix(config): the platform compose template now forwards `APP_ATTEMPTS_PROVISIONING_CORE_THREADS`, `..._MAX_THREADS`, `..._QUEUE_CAPACITY` and `..._MAX_PREPARATION` to practical, and `.env.example` lists them. The variables were already bound by Spring Boot relaxed binding of `app.attempts.provisioning.*`; what was missing was the forwarding and the documentation. The defaults are unchanged (2 / 4 / 50 / `PT2M`). Only `core-threads` sets the effective concurrency (the executor adds threads above it once the queue is full), `max-preparation` counts from the creation of the attempt, queue wait included, and the engine async timeout must be longer than it.
- fix(config): `core-threads` below 1, `max-threads` below `core-threads` and a negative `queue-capacity` now fail the startup, like a non-positive `max-preparation`, instead of being silently clamped by the executor configuration.
- docs(provisioning): `attempt-provisioning.md` and `provisioning-runbook.md` list the operable keys, the invariants, the sizing for 30 and 60 students and the `QUEUE_CAPACITY=0` + `MAX_THREADS=N` alternative; the `lease` wording is aligned (renewed at every step).

## Unreleased - the reason of every 409 is logged

- fix(observability): every `409 Conflict` built by `ProblemResponses` (the single builder of the problem bodies) now logs a `WARN` `HTTP_409 instance=… code=… type=… detail=…`. `POST /attempts` answers 409 for several causes (the `publication_id` the caller echoes not matching the challenge snapshot, a challenge without a published snapshot, a fenced identity, a workspace not ready, …) and the Motor translates it to `503 PRACTICAL_ATTEMPT_UNAVAILABLE`, so until now the exact cause of the exam that does not open (finding B-041) was written nowhere. No behavior change in the answers.

## Unreleased - a web stack challenge is born with its composition

- feat(workspace): a challenge created with `stack_id` (`spring-boot`, `spring-boot-jpa-h2`, `aspnet-core`, `aspnet-core-efcore-sqlite`) now gets its version 2 composition when its repository is generated, instead of `COMPOSITION_ABSENT_LEGACY` at the first freeze. `StackCompositionSeed` runs the planner that already proposes the first composition of a draft over the tree the layout leaves behind and writes, in the same layout commit, `.tpi/composition.json` (backend component `api` at `components/api` with its `stack_id` and its visible test folder, plus the frontend component when there is one) and `tests/composition-evaluation.json`, which selects `api` as the evaluated component (a stack cannot be published without an explicit selection). The sanitizer then moves the evaluation to the `tests` branch like any other private file.
- The seed never blocks provisioning: when the planner refuses the stack, the deployment cannot run it, the tree has no visible test or the result would not be publishable, it writes nothing and logs `STACK_COMPOSITION_NOT_SEEDED` with the reasons, and the challenge stays as before. A tree that already has a composition is never rewritten. No migration, no wire change.
- Not included: the deployment flags (`app.publication.freeze-enabled`, the Motor `app.challenge.publication-revision.enabled`, `app.fullstack.dispatch-component-stacks`) stay off by default and are switched per environment. Challenges created before this change keep no composition; create them again or add it from the editor.

## Unreleased - the environment error message is in Spanish

- fix(engine): the feedback of a correction that could not be graded because of the environment (`ENVIRONMENT_UNEXPECTED_EXIT` and the other environment reasons) was the only student-facing text of the correction flow left in English ("Environment error: ... It is not your fault ..."), next to the Spanish pending message. `SandboxResultAdapter` now says "Error del entorno: no se pudo ejecutar la suite de pruebas del desafío. No es tu culpa: tu intento no se calificó y el profesor lo va a revisar.", and the detail of a run that reported no test results is Spanish too. The reasons, retries and sweeper behavior do not change.
## Unreleased - Java + H2 is offered with its verified base template

- fix(catalog): the `h2` technology was hardcoded as unavailable (`Availability.H2_COMPOSITION -> false`), so the wizard disabled "Generar desafío" for every H2 selection ("Una de las tecnologías elegidas no está disponible por ahora") even when a template existed. It now follows the deployment pin of the Java + H2 base template and the Java toolchain: a complete pin (repository and 40-character commit) offers it, an incomplete or empty one keeps it off.
- feat(config): `app.toolchain.java.h2.base-template-*` defaults to the verified template `Plataforma-Unificada-TPI/base-template-java-h2` at `49b40ef6ee641a53a8bfd46c50064c36fc8bd48a` (the content of `docs/integration/java-h2-template` without the teacher-only tests). A deployment can still override both variables. Existing H2 challenges and the `spring-boot-jpa-h2` web stack are not affected: the latter reads its own pin.
## Unreleased - a failed independent review goes to the teacher at once

- fix(grading): the independent publication safety review is a peer operation with a deterministic identity, so once the peer reports it `FAILED` every later lookup replays that failure. `LlmSemanticFeedbackReviewer` now raises `SemanticReviewFailedException` for a failed receipt that belongs to this review (bounded failure code, anything else stays a plain `IllegalStateException`), `GradingFeedbackPreparationService` maps it to `GradingReviewFailedException`, and both `GradingPlanExternalRecovery` and `DefaultGradingRecoveryHandler` send the item to teacher review with `INFERENCE_UNAVAILABLE` instead of polling a failure that cannot change until the 30-minute window ends. A pending or transiently unavailable review keeps the existing retry-until-window behavior, and a grade is still never published without a review.
- docs(grading): `llm-grading-routing.md` describes the terminal review failure next to the definitive safety verdict.

## Unreleased - the independent review gets room to reason

- fix(grading): `LlmSemanticFeedbackReviewer` asked the peer for at most 300 output tokens. The default model of the platform (`openai/gpt-oss-20b`) reasons before it answers and spends part of that cap on it; the LLM service had already raised the evaluator cap from 512 for that reason because the JSON came back truncated. The review now asks for 2048, which is the current cap of the LLM service (the LLM team confirmed on 2026-10-23 that it trims a request above the cap, while older builds rejected it with a 400, as the entry "LLM inference output cap" below records), so the value must follow the service cap if it changes. This is the leading explanation of the terminal `HTTP 400 INVALID_REQUEST` seen on the review of the 2026-11-04 e2e attempts; it is confirmed only by an evaluator attempt after the deploy.

## Unreleased - criterion feedback that matches its score

- fix(grading): the published feedback of every deterministic criterion of a global plan was the fixed sentence "Accepted deterministic measurement.", even for a criterion that scored 0. `GradingPlanPublicationService` now writes a sentence that matches the measured score ("is not met", "is partially met" or "is fully met", with the score out of 100), so the teacher review no longer shows "Accepted" next to a failed criterion. The detail of which cases failed is not part of this change.

## Unreleased - mutation testing profile

- test(mutation): add the opt-in Maven profile `mutation` (PIT) with a measured baseline on `assessment.contract` and `docs/app_doc/testing-mutation.md`. It is not part of `mvn verify`.
- test(assessment): kill the surviving mutants of `assessment.contract` (validator messages, millisecond timestamps, null guards, number formatting, catalog boundaries); mutation score 88% to 95%.
- test(workspace,services): add 131 unit tests for the validation, application, provisioning and services packages (descriptor parsing and anti-XXE, repository read-token URL matching, lifecycle sweeper, grading-plan normalisation, attempt template binding) and measure them with PIT; per-package baselines in `docs/app_doc/testing-mutation.md`.

## Unreleased - the declared web stack reaches the desktop

- feat(assessment): a challenge created with `stack_id` receives the stack its contract declares instead of the flat stack of its language: the backend toolchain runs in `/workspace/components/api` (plus the contract's `project_root`), publishes the contract's `internal_port` with its `toolchain`, and carries the contract's `run` command and `readiness`. A stack this deployment cannot run fails closed at pairing with the `stack_id` and the reason. A challenge without `stack_id` keeps its flat stack; the frontend of any composed challenge runs in `/workspace/frontend`.
- fix(workspace): the provisioning records in `practical_challenges.components_layout` (forward migration `V171__challenge_components_layout.sql`) whether it laid the project under its backend component, before the row moves to READY and fenced by the provisioning token, because the pairing reads no repository tree. A variant receives the layout of its pool base. Rows provisioned before the move keep the deployment's configured workdir; the cutover window is corrected once with `docs/app_doc/sql/components-layout-backfill.sql`.
- docs(assessment): `toolchains.md` and `fullstack-provisioning.md` describe the precedence of the declared stack, the two layouts and the one-off backfill.

## Unreleased - asynchronous practical activation and technical abort

- feat(workspace): add the read-only `GET /internal/students/{student_id}/git-workspace-eligibility` preflight so the Motor rejects a missing student Git account before any new attempt, workspace, repository, continuation or resource effect. It reuses the create mode predicate and the existing `422`/`503` problems, answers `204` for eligible workspace students and non-Git inline modes, and writes nothing; the create keeps its own guard.
- feat(attempts): `POST /attempts` accepts the additive `activation_required` and `absolute_deadline`, and the background workspace is now bounded by the existing two-minute preparation limit (`app.attempts.provisioning.max-preparation`). A preparation that exceeds it, a definitive provider failure and an absolute deadline that passes before activation become one durable, penalty-free technical abort that fences late READY, revokes the live pairing code and session and enqueues the safe repository cleanup.
- feat(assessment): the Motor applies the authoritative academic start and deadline with idempotent `POST /attempts/{id}/activation`; activation re-checks READY and a currently connected server-observed desktop under the attempt row lock, never moves an applied pair, and opens the data plane only after it commits. `GET /attempts/{id}/provisioning-status` now also exposes the activation, connection, preparation/technical/absolute deadline and cleanup truth in `snake_case`.
- feat(assessment): `POST /attempts/{id}/abort` is durable and idempotent on `abort_key`; an abort of an already activated attempt answers `409` with the applied pair so the caller reconciles instead of cancelling. A READY attempt waiting for its desktop is bounded by the existing session credential TTL, not by an unlimited wait.
- feat(assessment): a paired desktop keeps its session alive before the IDE/clone with authenticated `POST /assessment/sessions/{id}/heartbeat`, and reads the same lifecycle with the assessment token through `GET /assessment/sessions/{id}/status`, including after a terminal abort.
- feat(workspace): the attempt-owned repository is deleted only after re-proving organization, reserved name, ownership marker, provider identity and the absence of any ref/commit beyond the bound snapshot; any student work or unproven ownership preserves it terminally and is reported, while provider failures stay durably pending.
- fix(workspace): the generated-repository checkpoint and the READY transition now persist the provider full name (`owner/name`, up to 140 characters) instead of failing on a `varchar(64)` column. A long generated repository name was rejected with SQLState `22001` after the GitHub repository had already been created, so the attempt failed with `INTERNAL_ERROR` and its repository stayed preserved as unproven. Forward migration `V170__attempt_repository_identity_capacity.sql` widens `repository_provider_id` to `varchar(255)`; no applied migration is edited.
- build(db): forward migration `V168__attempt_activation_technical_abort.sql` adds nullable/defaulted activation, abort, provider-id and cleanup columns and the cleanup index; no applied migration is edited.

## Unreleased - console messages of the preview

- feat(assessment): new client event `BROWSER_CONSOLE_LOG` (source `APP`, group `EXECUTION`): a bounded batch (1 to 20 entries, `dropped` for the rest) of the messages the page of the preview wrote to its console, each with `level`, a one-line `message` of at most 300 characters, `count` and optional `sourcePath` and `line`. The catalog rejects a batch that breaks those limits; the timeline summary reads "Preview console log: N messages (E errors)".
- feat(assessment): consent text version 5 (`5.es.md`) discloses those messages and is pinned by hash. It is now the default current version (`application.yml` and `ConsentProperties`), and versions 2, 3 and 4 stay accepted; an environment that overrides `ASSESSMENT_CONSENT_CURRENT_VERSION` keeps its own value. The expression typed in the developer tools stays unrecorded.
- docs(assessment): `assessment-preview-events-contract.md` and `assessment-session.md` describe the event, the limits and the consent.

## Unreleased - an SQL attempt answered in Git reads its exercise in the desktop app

- fix(sql): a grading version is now identified by the template commit **and** the tests commit, the branch the answer key lives on. Saving only the key — an SQL key that starts declaring the file the student writes, for instance — moved `tests` and left `main` untouched, so the following attempts reused the old version with the old key and stayed in the browser. `V166__inline_grading_version_tests_commit.sql` adds `tests_commit_sha` and widens `uq_inline_grading_version` (as published on develop). The rows created before it keep a null commit, which never matches the lookup, so the first attempt after the deploy re-reads the key; a partial unique index keeps "one version per (challenge, main)" for them, since Postgres compares NULLs as distinct. Attempts already started keep their pinned version, as always. The change applies to every inline type: each tests-branch push now gets its own version and re-reads the key, so a key that is invalid there fails the attempt instead of being hidden by a cached version. A challenge with no recorded tests commit reads the branch name, not a commit, so its version still moves only with `main`.
- fix(sql): `GET /attempts/{id}/sql` serves an attempt whose answer is a file of the student repository (`answer_source = GIT`): the statement, the schema, the visible dataset and the trial runs come from its pinned key, with no stored answer (`sql: null`, `revision: 0`). The generic `GET /attempts/{id}/inline`, the autosave and the submit still answer `409 not-inline-attempt`, which is what keeps that attempt in the desktop app.
- docs(sql): `challenge-content.md`, `sql-challenges.md` and `sql-git-contract.md` say the version is pinned by both commits, that the exercise route of the browser serves a Git-answered attempt, and that the desktop routes refuse only an attempt without a pinned key.
- test(sql): `SqlFlowIntegrationTest` reads the exercise and tries a script of an attempt answered in Git with the real services, and `FlywayUpgradePostgresTest` locks the new column, the three-column constraint and the legacy index.

## Unreleased - grading routing recovery no longer retries a broken run forever

- fix(grading): `RepositoryGradingRoutingJob` remembered nothing between ticks, so a run whose preparation always failed was retried every 5 s and logged one WARN per attempt: since 2026-11-02T20:27Z the same `GradingPlanConflictException` repeated for sandbox run `645a42b9…` and for a second one (more than 6 600 lines the next morning). Each run is now remembered: a conflict is quarantined at once with a single WARN carrying the safe detail of the exception, because the plan pin is insert-only and the frozen delivery and the allocated run cannot change, so no later pass could commit it; any other failure is retried with a growing wait (10 s, 20 s, … up to 5 min) and abandoned after `app.engine.grading.recovery.retry-max-attempts` (8) with one final WARN. A restart reconsiders a quarantined run, which is when a data repair or a newer build can route it. No migration: the state belongs to the running process and the limits are `GRADING_ROUTING_RETRY_*`.
- test(grading): `RepositoryGradingRoutingJobTest` locks the single report with its detail, the growing wait, the abandonment and the page rotation.

## Unreleased - optional reason for a grade adjustment

- fix(grading): `POST /assessment/attempts/{attemptId}/grade-adjustments` no longer requires `reason`. An absent, empty or blank reason stores and sends to the Motor the fixed text `Ajuste del docente sin motivo indicado`, the same one Theoretical (el equipo del módulo) uses: the Motor contract still requires a non-blank `reason` and compares it on every redelivery, so the text is a constant. This also applies to a waiver of the required minimums, which replaces the "reason stays required" agreement of tpi-practical-challenge#327. A written reason is still trimmed and limited to 2000 characters. No migration (the stored text satisfies the `reason` check of V59) and no change for the Motor, the retest or the recalculation, which keep sending their own reasons.

## Unreleased - parameters listener parks in the administration DLT

- fix(parameters): the default dead-letter topic of the administration listener is now `administration.events.DLT`, the one contratos-kafka fixes and `event-bus/init-topics.sh` creates, instead of `administration.events.t05.DLT`, which no one provisions (audit finding PRA-003). With topic auto-creation off on the broker, enabling the listener would have dropped every failing record with an error log instead of parking it. The listener stays off by default; `PARAMETERS_KAFKA_DLT_TOPIC` still overrides the name.
- test(parameters): `ParameterKafkaDefaultsTest` locks the topic names and checks the class defaults against `application.yml`.
- docs(parameters): `dynamic-parameters.md` describes the listener, its topics and the check to make before enabling it.

## Unreleased - Kafka identities documented

- docs(kafka): new `kafka-identities.md` explains why this service uses two `producer` values (`tema-05-practical-challenge-service` on `challenges.events`, `tema-05-practice-service` on `llm.events`), who relies on each one, and lists the consumer groups. Each value was agreed with its consumer, so none is changed (audit finding PRA-005, closed as documentation).
## Unreleased - ATTEMPT_CLOSED carries challenge_id by default

- fix(llm): the default `ATTEMPT_CLOSED` payload (`LLM_EVALUATION_SNAPSHOT_ENABLED=false`) now includes `challenge_id`, the id of the attempt's practical challenge, which is the same one the tutor calls and the snapshot already send. Without it llm-service cannot apply its calibration gate (audit finding PRA-002). The member is left out when the challenge is unknown, as the contract makes it optional.
- fix(llm): `TutorEvaluationDeliveryPolicy` no longer treats `challenge_id` as the mark of the outcome-aware shape; otherwise the new default event would be held as `OUTCOME_CONTRACT_PENDING`. The shape is now recognised by `conversation_id` or a turn `outcome`, which only the snapshot writes. Events already stored keep their body; only attempts closed after this change get `challenge_id`.
- docs(llm): `llm-tutor-integration-contract.md` describes the default payload and the new detection.

## Unreleased - grading guard no longer rejects criterion-level scores

- fix(llm): `GradingFeedbackGuard.GRADE_CLAIM` matched the bare phrases `score of/is` and `puntaje de/es`, so a correct grader summary such as "resulting in a score of zero for this criterion" was a definitive `PUBLICATION_SAFETY_REJECTED`. Descriptions of the result of the criterion itself now pass ("receives 0 points", "this criterion scores 0", "a final score of 0 for this criterion", "the final score is 0 for this criterion", "la nota final del criterio es 0"). Still rejected: `final|overall|total|global` + `grade|score|mark` (hyphen allowed), `nota|puntaje|puntuación|calificación` + `final|total|global|general` unless followed by a criterion scope ("for this criterion", "de este criterio", "del criterio"), a bare `score|puntaje` followed by a number ("the score is 85", "puntaje de 8/10"), `your grade|mark|score is`, `tu nota|calificación|puntaje es`, and `weight is/of`, `peso es/de`. A test is not a rubric criterion, so "the final score of the tests" does not count as criterion scope. Matching runs on accent-stripped lowercase text with word boundaries. Known gap: prose like "grade: 85" is not matched; the schema score fields carry numbers and Practical recomputes the final grade. No API or schema change.

## Unreleased - AI evaluation read model exposes rubric_kind

- fix(llm): `GET /attempts/{attemptId}/ai-evaluation` now returns `rubric_kind` (`DEFAULT_INSTITUTIONAL` or `MODULAR_CUSTOM`), taken from the stored payload that `LlmScorePayloadValidator` already requires. Consumers could not tell a teacher-authored modular rubric from the institutional one, so a modular key named like an institutional one (for example `clarity`) would have shown the institutional label. Additive field; every existing field is unchanged and no migration is needed. The label fix for colliding keys takes effect only when BOTH this backend change and the frontend change (which reads `rubric_kind`) are deployed; until then the frontend keeps showing the institutional labels.

## Unreleased - retest steps no longer fail with LazyInitializationException

- fix(retest): the retest runs on threads that hold no persistence session, and three steps read the attempt with `findById` / `findByIdWithChallenge`, whose challenge (or the type of the challenge) is a lazy proxy. `AttemptRegradeService.requestRetest`, called by the retest queue's scheduler thread, threw `LazyInitializationException` on the first rule applied to the challenge (`BugFixGrading.isBugFixing`, through `RegradeInputs.references`), so every queued item ended `FAILED` with `DISPATCH_FAILED` and no re-correction row. `RegradeCopies`, which applies the sandbox result on the Kafka consumer thread, read the same way, so a result that did arrive could not be applied and the row stayed `PENDING` until it was declared lost after 30 minutes. `FirstGradeStarter` is hardened the same way. All three now read the attempt with `findByIdWithEvaluationContext`, which fetches the challenge, its type, profile and language in the same query. Dispatch stays claim-once (`claimed_at`) and a real failure still ends `DISPATCH_FAILED`.
- The teacher HTTP paths (`AttemptRegradeService.request`, `AttemptRegradeController`) keep `findById`: production does not set `spring.jpa.open-in-view`, so Spring Boot's default (`true`) keeps the session open for the whole web request.

## Unreleased - SQL attempts stay inline unless the key declares a source

- fix(sql): a new SQL attempt is inline unless `app.sql.git-answers.enabled` is on **and** its answer key declares a `source`. `SqlAnswerPath.isDeclared` now treats the parser's `starter.sql` default as no declaration (it is the path of the editor's starter text), so a key that names nothing stays inline, and grading versions written before this rule are repaired on read without a migration. The switch now ships off as its contract states. Before, that default plus the default-on switch created every SQL attempt as `GIT`, generated the student workspace from the Java template and sent the student to the Desktop. Historical `GIT` attempts keep their `answer_source`; new ones are `INLINE` and open the SQL editor with the starter text of the template.
- docs(sql): `functional-checklist.md` records the off default and the two conditions of the Desktop Git flow.

## Unreleased - plain TypeScript toolchain

- feat(toolchain): plain TypeScript challenges ship `Plataforma-Unificada-TPI/base-template-typescript` pinned to commit `c7fdbbc03d028cca5937a5be061113b54504512d` as the source default (`app.toolchain.typescript.base-template-repository` and `...-commit-sha`), so challenge creation no longer needs the template pair configured by the deployment; `APP_TOOLCHAIN_TYPESCRIPT_BASE_TEMPLATE_REPOSITORY` and `APP_TOOLCHAIN_TYPESCRIPT_BASE_TEMPLATE_COMMIT_SHA` remain the override. The template keeps the private `tests/` tree on `main`, and provisioning derives the `tests` branch and sanitizes `main` as it already does for C#. No migration and no endpoint or schema change, but the catalog values of the `typescript` entry change: `execution_roles` goes from `FRONTEND` to `BOTH`, `capabilities` gains `CODE`, and `available` now follows `app.toolchain.typescript.enabled` (on by default) and the template pin, so it can change per deployment; a disabled or unpinned TypeScript stays listed with `available=false` and its reason.
- docs(toolchain): the TypeScript contract, the activation runbook and the Angular spike record the published template, the `main`/`tests` split expected by Sandbox and the remaining owner deployment steps.

## Unreleased - abandoned attempt name reservations

- fix(workspace): `AttemptNameReservationSweeper` releases the `ATTEMPT` repository-name reservations older than `app.attempts.name-reservation.orphan-grace` (2m) whose attempt row never materialized. The name is reserved in one transaction and the attempt written later, so a failure between them left the name taken and every later attempt of the same student answered a conflict that never resolved. The age of the reservation is what protects an opening in flight - the delete only re-checks committed attempts - so the grace has a 30 s floor and a lower value stops the application at startup. Each pass reads `app.attempts.name-reservation.max-age` (24h) through a new `(reservation_kind, created_at)` index, and the first pass after a start looks the whole history back; `app.attempts.name-reservation.sweep-enabled=false` turns it off.

## Unreleased - teacher Git macOS keychain

- fix(teacher-git): prefer Git Credential Manager and fall back to macOS Keychain when GCM is unavailable or cannot store a credential. The selected helper is persisted for future Git operations.

## Unreleased - teacher Git credential profile

- feat(teacher-git): add the personal, organization-scoped credential profile API (list, summary, detail, metadata, access reduction, revocation by selection/group/all, private groups and history) with `snake_case` envelopes, `no-store` answers and the required `GIT_CREDENTIAL_GROUP_NAME_CONFLICT`, `GIT_CREDENTIAL_ACCESS_UPGRADE_FORBIDDEN` and `GIT_CREDENTIAL_INACTIVE` conflicts. Ownership and organization are always resolved from the persisted challenge; a foreign id is the same generic 404.
- feat(teacher-git): the existing challenge issuance accepts additive `group_id`, `access_mode` and the strict `expiration` union (`DAYS`, `DATE` resolved in its IANA zone, `NEVER`). Expiration is immutable after issuance; credential `expires_at` becomes nullable without recalculation of legacy rows; the bootstrap keeps its finite TTL and binding. Metadata PATCH rejects expiration members atomically.
- feat(teacher-git): credential access mode and full lifecycle operation history (`CREATED`, `RENAMED`, `GROUP_CHANGED`, `ACCESS_REDUCED`, `REVOKED`, group events and attributed Git operations), recorded in its own transaction for Git operations so a failed audit never reverts an accepted Git request.
- feat(teacher-git): a `READ_ONLY` credential is refused for `git-receive-pack` advertisement and POST before the request body is read, while clone/fetch/pull and the teacher-private tests remain readable; expired, revoked, lost-access and rebound-repository credentials keep their authentication refusals, and every new Smart HTTP request revalidates the persisted state.
- build(db): forward migration `V148__teacher_git_profile_management.sql` (renumbered from `V142`, never published) adds the group and activity tables, nullable authorization expiry, access mode, token prefix, history flag and bootstrap expiration binding. No backfill, default organization or change to existing rows; at the 2026-11-02 checkpoint `origin/develop` already occupied `V142`–`V147`, so this branch renumbers only its own unpublished migration to `V148` and updates the affected inventory test instead of editing an applied migration.
- docs(teacher-git): `app_doc/teacher-git-profile-api.md` now documents the implemented v1 profile in full: envelopes, pagination, every route and per-operation request/response example, filters and sorting, metadata and access rules, summary and group counts, the three bulk revocation selectors plus single revoke, activity semantics and the full event catalog, expiration (`DAYS`, `DATE` with worked DST/zone examples, `NEVER`), bootstrap binding, exchange behavior, error/status tables, migration and compatibility, front navigation and UI state mapping, security/privacy and practical limits. It explicitly separates branch test results from the uncompleted full `verify` gate, gateway/browser E2E and real GCM/GitHub runs, and documents `no-store` on profile and issuance answers rather than a client-side caching assumption.
- docs(teacher-git): new `app_doc/teacher-git-profile-operations.md` documents the feature-versus-environment matrix, rollout order, gateway route checklist, forward-only migration operations and collision handling, troubleshooting by symptom and the manual QA checklist for identity, filters, metadata, access reduction, revocation, groups, activity, issuance/exchange, Git enforcement, frontend, legacy data and secret handling. It is a runbook and QA plan, not executed evidence.
- docs(teacher-git): `app_doc/teacher-git-local.md` records that this branch implements the short and full commands and the public launcher, that older deployments return only six creation fields, the read-only Git enforcement and operation history, the profile/challenge gateway routes, the front profile and Clonar-drawer mapping, and the `V148` migration. It no longer presents short commands as an unimplemented target, links the profile API and operations pages, and records `no-store` on profile and creation/exchange answers.
- fix(teacher-git): the bootstrap exchange validates the optional `challenge_id` inside the exchange transaction before consumption, so a mismatch answers the generic invalid-bootstrap `401` without consuming the bootstrap or creating a credential; both the JSON and `text/plain` transports share the rule.
- fix(teacher-git): creation and exchange answers are `no-store` end to end, including validation, media-negotiation, authentication, rate-limit and advice errors, through a dedicated highest-precedence filter and the credential advice.
- fix(teacher-git): a `DATE` expiration accepts only `UTC` or an IANA region id, rejecting fixed offsets, `Z` and non-region aliases, and refuses at creation a resolved deadline outside the PostgreSQL `timestamptz` bounds instead of reaching persistence.
- fix(teacher-git): a refused ref name, namespace, object id, capability or duplicate ref is audited as `REF_POLICY`, separate from `INVALID_PROTOCOL` for a malformed protocol request.
- docs(teacher-git): the profile API, operations and local-Git pages describe those four changes and mark their focused tests and the `V148` migration/inventory as pending revalidation; this documentation change did not run tests, `verify` or integrate. The unpublished `V142` migration was later renamed to `V148` and its inventory assertion updated; no merge, commit or push was performed.

## Unreleased - definitive publication safety rejection goes to review

- fix(grading): when the independent safety review definitively refuses a completed LLM output (core not approved, or an approved comment index outside the output), the plan item goes to teacher review at once with the new run `review_reason` `PUBLICATION_SAFETY_REJECTED` instead of being retried every cycle until `app.grading-plan.external-recovery-window` expires; the inference recovery job stops scheduling it too. Transient review failures keep the existing retry behavior. No migration, no wire contract change (`GradingPublicationRejectedException` extends `CodeReviewConflictException`).

## Unreleased - Sandbox read-token service scope

- fix(authz): `POST /workspace/github/installation-tokens` is now gated by the MS role plus the dedicated service scope `practical-challenge.workspace.read-token` (offered in `tpi-integration.yml`) instead of `practical-challenge.git-authorization.read`, a person-permission text the registry refuses to grant to `sandbox-service`. `practical-challenge.ping.read` no longer opens the endpoint. The grant stays pending until the registry `needs` entry and the Users grant land.

## Unreleased - tutor selectable material

- feat(tutor): `GET /attempts/{attemptId}/tutor/materials` lists the course documents a learner can pick as tutor material, by calling `GET /api/llm/tutor/materials` with the service token delegated to the learner and the persisted organization of the attempt (`course_section_id` optional). The learner never reaches `llm-service` directly.
- feat(tutor): tutor messages (student route and desktop assessment route) accept an optional `document_ids` (1 to 100 ids of at most 128 characters) forwarded to `POST /api/llm/tutor/interactions`; it is never persisted. An empty, blank, over-long or oversized selection, or one with nothing in scope, answers a controlled `422` (`tutor-document-selection-invalid`). No migration: the new `SELECTION_INVALID` interaction outcome fits the existing `varchar(32)` column; `app.tutor.http.materials-path` is optional.

## Unreleased - mandatory conditions for bug fixing and refactoring

- feat(grading): `BUG_FIXING` and `REFACTORING` attempts have a mandatory condition that no weight, preset, library profile or AI criterion can disable: when it fails the effective grade is 0 and `required_minimums_met` is `false`, with the weighted calculation kept only as explanation. It applies to plan publication, recalculation, retests, the simulation (`mandatory_condition = UNVERIFIED`) and the standalone LLM grading route. Other challenge types are unchanged.
- feat(grading): bug-fixing attempts are pinned to the no-regression rule (`type_rule_version = 1`) when they start; earlier attempts keep the historical rule. `AttemptDetailResponse.mandatory_condition`, `type_gate_met` and flyway `V145` to `V147` are documented in `app_doc/mandatory-type-conditions.md`.

## Unreleased - Backoffice practical event context (#337)

- feat(events): add persisted course, cohort, student and challenge identifiers to finalized-attempt and correction events, through both the platform and ordered AI outboxes. Finalized attempts also carry their recorded deadline and a lateness verdict aligned with the course summary; automatic deadline freezes are never late. Existing correction, rubric and minimum facts remain intact, and legacy missing context stays null.

## Unreleased - Java default base template

- fix(workspace): a Java backend component no longer fails with `TEMPLATE_PIN_MISSING` when the deployment names the canonical `Plataforma-Unificada-TPI/base-template` without a commit, and a deployment that configures nothing now gets that verified pair (`BaseTemplateDefaults` `VERSION` 3). The shipped commit completes only the repository it belongs to, matched as a `RepositorySlug`, so an absolute URL, an `owner/name` slug, a `.git` suffix or another case names it; a custom repository, a branch name or a short SHA is never completed, and a per-language commit without a repository is refused instead of silently using the default. SQL follows Java through `ProgrammingLanguage.templateLanguage()`. No migration, no endpoint and no wire contract change.
- docs(workspace): the Java default, its precedence and the equivalent repository forms are documented in `github-setup.md`, `app_doc/toolchains.md`, `app_doc/git-workspace.md` and the practical technology catalog.

## Unreleased - plan run external recovery

- fix(grading): a plan-owned LLM criterion that the provider rejects (`REJECTED`) or cancels no longer leaves its run `RUNNING` forever. The item closes in `REVIEW_REQUIRED` with a durable `review_reason` (`INFERENCE_FAILED`, `INFERENCE_UNAVAILABLE`) and the recovery action is cleared; a legacy inference keeps its previous behaviour and only stops spending. No migration: the reason codes use the existing `varchar(32)` column.
- fix(grading): `GradingPlanExternalRecoveryWorker` reconciles every minute the runs whose only pending work is an external operation: it accepts a completed ledger row through the ordinary safety boundary, sends a failed, cancelled or missing one to teacher review, and gives up with `INFERENCE_TIMEOUT` after `external-recovery-window` (30m). Bounded batch (25), no network call, idempotent under concurrent replicas and self-healing for attempts already stuck in production.
- fix(grading): runs sent to review by a claim (`requireReview`) or by a refused reservation now persist their `review_reason`; before, the run changed state but the cause stayed null.
- fix(grading): the inference input drops dependency lockfiles, generated output, minified bundles and binaries, shortens one file above 24,000 characters and stops the snapshot at 120,000 characters in path order, so a 45 KB `package-lock.json` no longer consumes 83% of a 15-second model call. Build-output names (`target`, `build`, `dist`, `out`, `vendor`, `coverage`) are only dropped under a project or module root, so a source package called `build` is still graded.
- fix(grading): the external recovery pass excludes operations still inside their grace window from the page itself, so an in-flight call cannot occupy one of the 25 slots and hide an older run behind it.
## Unreleased - C# and SQL availability

- feat(catalog): keep C# and SQL visible independently of Sandbox and deployment prerequisites.
- fix(csharp): move defaults to the base profile, check missing setup when creating or opening, and keep local runner execution pending.
- fix(sql): preserve a submitted answer without a grade when Sandbox fails; expose pending correction and an owner retry route.
- fix(sql): retry a pending correction automatically with a bounded sweeper; keep a rate limit as a 429 refusal instead of a pending grade.
- fix(catalog): answer each combination with the same policy creation uses, so C# is not offered where creation refuses it.
- docs(sql): document pending correction, the sweeper and the retry route in the SQL, desktop and challenge-content contracts.

## Unreleased - web stack per component (`stack_id`)

- feat(composition): `.tpi/composition.json` v2 gains an optional `stack_id` per component, validated against the bundled stack contract (`fullstack/web-stacks-v1.json`, `app.fullstack.contract-location` now optional and limited to `classpath:`/`file:`) and the deployment availability. Documents without it hash and validate exactly as before; the version 1 projection refuses any document that has it. No migration, no new flag on by default.
- feat(composition): `initial-preview` accepts an optional snake_case `stack_id`; the composition read exposes `components[].stack_id`; a frozen component with a stack takes command, port and HTTP readiness from the contract in the Desktop stack v2 and fails closed when the stack is unavailable.
- fix(composition): template files named `tests`, `.tpi`, `.git` or `grading.yml` are dropped regardless of case and depth; a web stack also needs an HTTP service toolchain (`HTTP_SERVICE_TOOLCHAIN_MISSING`).
- feat(sandbox): the execution request gains an optional top-level `component_stacks` (`[{"component_id","stack_id"}]`, snake_case) taken from the frozen composition of the pinned publication, sent only when `app.fullstack.dispatch-component-stacks=true` (default `false`) and omitted otherwise, so the dispatch of every existing attempt is byte for byte unchanged. Deploy the Sandbox that accepts it first. No migration (the dispatch pin is not changed; the stacks are derived from the immutable publication).
- feat(composition): a component with a `stack_id` must live in `components/<id>` (`STACK_ROOT_MISMATCH`); `initial-preview` with `stack_id` writes it there and also proposes the pinned stack template under that folder. `fullstack/web-stacks-v1.json` is unchanged.
- feat(composition): run a Spring stack with the Spring grading profile. One profile per technology was too coarse, so `WebStackContractReader` now maps a technology **and framework** to its profile: the `spring-boot` and `spring-boot-jpa-h2` stacks of `fullstack/web-stacks-v1.json` move to `java21-spring`, while the plain Java console stack keeps `java21-junit` and every C# stack keeps `dotnet10-mstest`. A stack naming the profile of another framework is still refused with `STACK_PROFILE_MISMATCH`. The fixture digest is pinned to `a3df375f…` on both this and the Sandbox side; the pinned stack templates are unchanged.
- feat(composition): a challenge may combine a frontend with a backend web stack. The stack names the BACKEND component only, so `frontend_kind` is no longer compared with it: `language=JAVA` + `frontend_kind=ANGULAR` + `stack_id=spring-boot-jpa-h2` is accepted instead of answering `422 TECHNOLOGY_SELECTION_INCONSISTENT`. The initial composition of such a challenge describes two components (the stacked `HTTP_SERVICE` at `components/<id>` and the frontend `BROWSER_DEV_SERVER` at `frontend`), and the provisioned repository holds the stack template under `components/<id>` next to the `frontend/` subtree of the pinned frontend template. A stack challenge with no frontend keeps its single component and its current bytes, and Angular with an `aspnet-core*` stack stays refused (`FRONTEND_KIND_REQUIRES_JAVA`). No migration and no new flag; `STACK_ID_REQUIRES_SINGLE_COMPONENT` still refuses a challenge without exactly one backend component.

## Unreleased - PR399 authorization review

- fix(authz): an authenticated assessment principal on a private `/assessment/**` route no longer requires the gateway organization header, which Gateway does not propagate for assessment; user/service principals, other private paths and unvalidated attempts still require it. Assessment scopes, session policy and the persisted attempt organization remain enforced.
- fix(authz): attempt creation, finalized and provisioning-status restore the deployed `ROLE_MS` contract instead of requiring person permissions or scopes the Engine caller does not hold (`practical-challenge.ping.read` is its real grant). Person permissions are no longer declared as service scopes; `ServiceEndpointArchitectureTest` lists the service-only exceptions with their real gate and a regression test.
- fix(publication): the service-only freeze handler drops the person `@RequirePermission("practical-challenge.publication.freeze")` that is absent from the permission catalogue and blocked startup; it keeps `ROLE_MS` plus the `practical-challenge.publication.freeze` service authority, tenant checks and delegated-user check. A startup catalogue test proves the validator still rejects unknown person codes.
- docs(authz): document the assessment organization exemption, the real M2M gates, the absence of a static LLM inference authorization override and the token renewal behavior; refresh the permission matrix inventory.

## Unreleased - practical environment

- feat(assessment): public `GET /api/practical-challenge/public/assessment/environment` answers the
  general desktop image (`app.assessment.desktop.image-ref`) without an attempt or a pairing code, so
  the web can offer the download before an attempt exists. `image_ref` is `null` while no image is
  configured; the endpoint never issues a code and has no side effects.

## Unreleased - functional C#, SQL and Java + H2

- feat(config): SQL (`app.sql.enabled`, `app.sql.sandbox.enabled`, `app.sql.git-answers.enabled`) is on by default; C# (toolchain, Sandbox profile `dotnet10-mstest`, template pin `1c5a28ad...`, stack with an empty image placeholder) is on by default in the `prod` profile, because the C# toolchain refuses to start unless `app.engine.sandbox.mode=kafka`. Each is turned off with its `APP_*` variable; see `docs/app_doc/functional-checklist.md`.
- feat(catalog): `h2` becomes available when `app.toolchain.java.h2.base-template-repository` and `-commit-sha` name a complete pin (Java without a frontend); an H2 challenge is generated from that template. With the pin empty (the default) nothing changes. A pom that depends on `com.h2database:h2` no longer gets the `SUP-005` warning, because the Java runner image carries the jar.
- docs(integration): reference Java + H2 template in `docs/integration/java-h2-template` (a `students` table loaded from `schema.sql` and `data.sql` into `jdbc:h2:mem:`, visible tests, hidden tests, reference solution and `grading.yml`), validated by the static validation and the completeness rule of the certification.

## Unreleased - teacher Git short commands

- feat(workspace): the teacher Git authorization response adds `short_command` and
  `short_bash_command`, the short Windows PowerShell and macOS/Linux Bash forms generated from the
  same one-use bootstrap and five-minute expiry as the existing full commands; no new TTL, secret,
  migration, event or M2M contract/scope. The full `command`/`bash_command` fields are unchanged,
  and the short form is `irm '<script-url>' | iex` or `curl -fsS '<script-url>' | bash`.
- feat(workspace): two public routes, `GET /public/teacher-git/clone.ps1` and
  `GET /public/teacher-git/clone.sh`, serve those scripts from a non-consuming live-bootstrap
  lookup (hash, expiry, consumption, current edit access under the persisted challenge policy and
  repository binding). They answer plain UTF-8
  `text/plain` with `Cache-Control: no-store` and `X-Content-Type-Options: nosniff` on success and
  on error: `200` script, generic non-executable `404` for an unusable bootstrap, `429` with
  `Retry-After` for the separate launch limit, and `503` when the origin or renderer is unavailable.
  Looking at a script never spends the exchange budget, consumes the bootstrap or updates
  `last_used_at`. The lookup resolves the current edit access through the existing
  `ChallengeAccessPolicy`; for cohort-based policies that reuses the existing teaching-membership
  M2M read. It adds no new M2M contract, scope or event.
- docs(workspace): document the short/full equivalence, the public `GET` contract and the bootstrap
  logging boundary. The Compose edge keeps the bootstrap query out of the access and error logs for
  exactly those two routes; a TLS terminator or CDN in front is an external control still to be
  reviewed. This is the target contract of the branch and is not deployed by this change alone.

## Unreleased - code inline challenges in one language

- fix(catalog): `BUG_HUNTING` and `CODE_COMPLETION` are written in one standalone language. The resolver answers UNSUPPORTED `inline_single_technology_only` for any other selection; creation refuses a frontend (400 `FRONTEND_KIND_NOT_SUPPORTED`, before any side effect), a persistence (422 `PERSISTENCE_KIND_NOT_APPLICABLE`) or an execution function (422 `EXECUTION_FUNCTION_NOT_APPLICABLE`) for them; `challenge_types` publishes their frontend and `h2` entries as unavailable with the reason.
- fix(catalog): under those types `sql-query` keeps the type instead of becoming `SQL_QUERY`, and `javascript` resolves without the `execution_function` question.
- fix(catalog): the rule names its types (`ChallengeType.isCodeInline()` is `BUG_HUNTING` or `CODE_COMPLETION`), so a type that becomes inline later, such as a multi-file review, does not inherit it.
- docs(catalog): new "Code inline challenges" section in practical-technology-catalog.md, including the accepted replay risk of code inline challenges created before the rule with a function or with several technologies.

## Unreleased - organization Git integration

- feat(workspace): resolve the institutional template Git configuration per persisted organization with
  `OrganizationGitRepositoryConfigPort.resolve(UUID)`, send the mandatory `organization_id` to Backoffice and
  reject a response of another tenant; rename the former global symbols to organization and remove the singleton
  fallback.
- feat(config): point the M2M resolver at `/api/backoffice/git-integrations/organization-repository/resolved`
  with audience `backoffice-service` and scope `backoffice.git.organization-repository.read`
  (`BACKOFFICE_ORGANIZATION_REPOSITORY_*`); `tpi-integration.yml` declares the new scope.
- fix(workspace): derive the tenant from the persisted challenge or attempt in provisioning, jobs, teacher proxy,
  ref readers, read tokens and snapshots; concurrent A/B callers stay isolated on the same instance and a
  relink/disable never serves a cached value.
- test(workspace): cover adapter query and tenant validation, caller isolation A/B, two-source separation and
  read-token ambiguity across organizations.
- fix(snapshot): remove the startup template warm-up; each organization loads its base snapshot on first
  authorized use and keeps the tenant-isolated cache.
- docs(workspace): document the institutional resolver contract, the breaking config names and the rollout steps.

## Unreleased - score the AI criteria again in a retest

- feat(retest): `llm_policy: REINFER_CHANGED` now works for attempts graded by a global plan. The retest records the aggregate sandbox facts of its run and compares them with the ones the AI evaluator was shown for the original submission; only when they differ are the AI criteria scored again, and only after the professor authorizes the spend with `POST /retest-batches/{batch_id}/authorize-ai`. The summary reports `awaiting_ai` and `ai_calls`, each attempt `ai_state` and `ai_calls`, and the batch cannot be confirmed while an attempt waits.
- feat(grading-plan): a second run of the plan (`grading_plan_runs.kind = RETEST`, V133) scores the AI criteria again through the same ledger, tiers, budget, recovery and safety review as the original grading, without relaxing V93 or V95. It keeps the plan version, execution and frozen delivery of the run it corrects, is never published by itself (`findReadyToPublish` ignores it and `publish` refuses it), and proposes the grade that confirming the batch appends as a revision. `GradingPlanRunService.startRetest` and `retestProgress` are its entry points.
- fix(retest): `grade-review` reports a revised grade as soon as its revision was appended, even if the confirmation of the rest of the batch stopped half way.

## Unreleased - retest after a challenge edit

- feat(retest): a professor who corrects the tests of a challenge can run its submitted attempts again against the new tests and apply the new grades with one confirmation. `GET /assessment/challenges/{challenge_id}/retest-candidates` lists the attempts graded with older tests and why each one can or cannot run; `POST .../retest-batches` (with `Idempotency-Key`) queues a batch for the attempts named or for all the outdated ones; `GET .../retest-batches/{batch_id}` shows the summary (how many grades rise, fall or stay); `POST .../retest-batches/{batch_id}/confirm` appends each change as a grade revision (`CHALLENGE_GRADE_RECTIFIED`). Nothing changes a grade before the confirmation, an attempt whose grade a professor set by hand is skipped, and a copy that no longer compiles counts as 0.00. Only the creator of the challenge reaches the routes; they follow `app.regrade.enabled` and need no new permission.
- feat(retest): migration V132 makes `attempt_regrades.code_review_id` optional (a retest has no review) and adds `challenge_retest_batches` and `challenge_retest_items`, both with `organization_id NOT NULL`. A worker (`app.retest.batch-size`, `interval`, `claim-timeout-minutes`) hands the queued attempts to the existing re-correction runners and declares the runs lost that never answered.
- feat(retest): attempts graded by a global grading plan can be retested with the policy `llm_policy: KEEP` (the default): the deterministic criteria are measured again on the retest run, the criteria the AI evaluator scored keep the score of the original publication, and the grade is the weighted sum of the original plan, so it costs no tokens. `REINFER_CHANGED` is accepted as a value but a batch with plan attempts is refused with 409. Candidates, batches and attempts carry `grading_kind`; batches carry `llm_policy`. A new port `RegradeEvidenceRecorder` lets the runners keep what a run measured, and `PlanRegradeProfiles` gives such attempts the language and sandbox of their plan. The worker also declares the runs lost that never answered, so a lost result cannot keep a batch from finishing.
- feat(retest): `GET /assessment/attempts/{attempt_id}/grade-review` tells the student, and the professor who teaches the attempt, whether the grade was revised because the tests were corrected: `reviewed`, `reviewed_at`, `reason_kind` and `review_count`, never who revised it, the reason or the previous grade. It is a route of its own, so the correction that the Motor and the front read does not change.
- feat(retest): an attempt that was delivered but has no grade, or whose evaluation ended in `ERROR`, gets its first grade from the retest through the ordinary pipeline (`grading_kind: FIRST`): the delivered code goes to the sandbox under the label `retest:<item>` against the current tests, a partial correction is stored with the id of that execution, and the usual result processing completes it and announces `CHALLENGE_CORRECTED`. There is nothing to confirm; the summary counts it as `first_graded`. It needs `app.engine.sandbox.mode=kafka`; otherwise these attempts stay skipped with `NOT_GRADED`. An attempt whose correction is still in progress is skipped with `STILL_EVALUATING`.
- feat(retest): bug-fixing attempts can be retested. The run is graded with the template the attempt started from, the tests the challenge has now and the ready baseline of that pair, which the platform already requests when the professor saves the template; asking for a batch asks again, harmlessly. The references are stored with the run (`attempt_regrade_references`) so the sandbox answer, which arrives later, is graded with them and not with the ones pinned to the attempt. An attempt whose pair has no ready baseline is skipped with `BASELINE_NOT_READY` and the professor asks again when it is ready. Refactoring challenges stay skipped.
- feat(retest): refactoring attempts can be retested like bug-fixing ones: the run is graded with the template and source the attempt started from, the tests the challenge has now and the ready baseline that matches them (by the hash of the starter source when the baseline stores one, by the template commit otherwise). Their references are stored with the run, and a missing baseline is requested and the attempt skipped with `BASELINE_NOT_READY`. `UNSUPPORTED_CHALLENGE_TYPE` no longer exists.
- feat(retest): a professor can grade the attempts again with the rubric the challenge has now (`rubric_mode: CURRENT` in the batch, default `PINNED`). Candidates carry `rubric_outdated`, a request for all takes the attempts outdated by tests or by rubric, and the rubric is stored with the run (`attempt_regrade_profiles`) because the sandbox answer arrives later. Nothing is written to the attempt; `grade-review` answers `reason_kind: RUBRIC_CHANGED` when the latest revision used it. Attempts graded by a plan are not affected. The exception is recorded in the evaluator contract.
- docs(retest): `challenge-retest.md` documents the routes, the lifecycle, the configuration and what is not covered (reinference by the AI evaluator).

## Unreleased - waive the required minimums in a grade adjustment

- feat(adjustment): a professor can waive the failed required minimums of a global plan attempt with
  `minimums_waived: true` in `POST /assessment/attempts/{attempt_id}/grade-adjustments`. The Motor fails an
  attempt announced with `required_minimums_met = false` whatever its grade; with the waiver it takes the verdict
  of that revision from the grade alone, so the student can pass and the dependent challenges unlock. The reason
  stays required, the waiver is per revision (a later adjustment without it applies the minimums again) and a
  waiver of an attempt that did not fail its minimums answers `400` (`errors[].field` `minimums_waived`).
- feat(adjustment): `CHALLENGE_GRADE_RECTIFIED` carries `minimums_waived: true` only when the revision waives the
  minimums; the key is omitted otherwise. The adjustment responses carry `minimums_waived`, and
  `GET .../grade-adjustments` carries `required_minimums_met`, the fact announced to the Motor.
- feat(db): `V131__grade_adjustments_minimums_waived.sql` adds `attempt_published_grades.required_minimums_met`
  and `attempt_grade_adjustments.minimums_waived`.
- docs(adjustment): document the waiver in `docs/app_doc/attempt-grade-adjustments.md`.

## Unreleased - toolchain metadata in source

- feat(assessment): the client event catalog accepts the preview window events of the web-front stacks (`PREVIEW_WINDOW_OPENED`/`_CLOSED`, `DEVTOOLS_OPENED`/`_CLOSED`, `BROWSER_CONSOLE_SUMMARY`, all source `APP`) and `APP_QUIT`; `EGRESS_BLOCKED` accepts `APP` only with `origin=PREVIEW`, and the run events of a dev server may carry an optional `serverPort`. Ingestion metrics, telemetry groups and timeline summaries know the new types. No migration.
- feat(assessment): consent version 3 (`3.es.md`) discloses the preview window and becomes the current text; version 2 stays accepted (`app.assessment.consent.accepted-versions=2`). See `assessment-preview-events-contract.md`.
- feat(workspace): composition-aware validation. The static validation of a template compares the composition manifest with the repository through the rules `CMP-000` to `CMP-011` (a manifest that cannot be read, structural findings of the composition validator, a root without project, a declared technology that is not the detected one, a project without component, a capability this deployment cannot run, missing visible or hidden tests, a selected component without tests, a stack that differs from the challenge scalars, a root nested in another project). They apply only to a challenge created with compositions or whose template already has a manifest, follow `app.template-validation.mode`, and their default severities are configurable (`app.template-validation.composition-severity.<code>`). The report gains an additive `composition` block and findings may carry `params`; `validator_version` is `2`. No migration.
- feat(composition): `POST /challenges/{id}/composition/detected-preview` proposes `.tpi/composition.json` from the projects the repository holds (professor only, stateless, Git is only read): it asks the role of a JavaScript project when the combination does not settle it, validates the proposal like a saved manifest, never proposes the private evaluation or a hidden test, and for a version 1 repository returns exactly the manifest of `initial-preview`.
- refactor(composition): `ExpectedRefs`, `ComponentScaffoldPlanner.write` and `InitialCompositionPlanner.component` are public so the detected preview reuses them; no signature or behavior changed.

- fix(sql): a symbolic link or a submodule at the `answer_path` of an SQL attempt answered in Git is no longer read as the text of its target or as a missing file; the close lists the tree of the frozen commit and freezes with the outcome `SYMLINK` or `SUBMODULE`, graded as an empty answer (migration V126 widens the outcome check).
- feat(sql): `GET /assessment/attempts/{attempt_id}/sql` adds `engine_version`, the pinned engine and policy identity of the official grading.
- docs(sql): the contract states that the official grade is always remote and only at submit.

- feat(publication): the publication evidence source resolves runtime digests for `java`, `node` and `dotnet` from the already-pinned assessment stack images (`<name>@sha256:<64 hex>`, matching toolchain alias) as well as from `app.publication.runtime-digests`; a missing, malformed or conflicting digest leaves the runtime unverified (`RUNTIME_DIGEST_UNVERIFIED`). No digest is shipped as a default and the freeze stays disabled unless `app.publication.freeze-enabled=true`.

- feat(publication): service-only `POST /publications/freeze` lets Motor freeze a draft by `challenge_id`, `operation_id`, `draft_revision` and `requested_by`; Practical observes refs, hashes, template pins and runtime digests itself and returns the frozen identity (snake_case), with replay/conflict semantics. Disabled (503) unless `app.publication.freeze-enabled=true`, and refused until runtime digests are configured; v1 and legacy challenges are never frozen.

- feat(attempt): the immutable attempt template binding records the `publication_id` and `publication_revision` of the challenge's frozen publication (migration V121, two nullable columns, no existing row touched); attempts of never-published and legacy challenges keep both empty. `publication_id` is now derived once by `PublicationSnapshot.publicationId()`, the same value the freeze endpoint returns.

- feat(attempt): attempt provisioning consumes the frozen publication: a published challenge whose `main` moved after the freeze refuses new attempts (`ChallengeTemplateNotReadyException`), at preflight and again under the row lock. Challenges never published, and any deployment without the store, bind exactly as before.

- feat(composition): professor-only `POST /challenges/{id}/composition/initial-preview` proposes the first `.tpi/composition.json` of a new draft from its stack (expected_refs checked, nothing scaffolded or overwritten, legacy challenges refused), so components can be added to new drafts.
- feat(composition): professor-only per-challenge `GET /challenges/{id}/composition` (canonical refs, hidden tests only counted), `POST .../composition/validate-draft` (stateless verdict plus `baseline_current`) and `POST .../composition/scaffold-preview` (proposed draft files from a template pinned at a full SHA, never overwriting, never writing Git; saving stays `template/sync` with its `expected_refs`).
- feat(composition): professor-only `GET /technology-catalog/composition-capabilities` (verified technology x function x mode, the configured budget and the disabled publication state) and stateless `POST /technology-catalog/composition/validate` for the two draft files; neither stores anything nor advertises unverified HTTP services.
- fix(composition): the professor chooses what is graded (`selected_components`; support components are not graded, hidden tests on them are refused, no implicit weights); the component count is the configurable server budget `app.composition.max-components` instead of a fixed six; the v1 projection preserves runtime meaning (HTTP services and dependencies are not v1-compatible).
- feat(composition): internal foundation of composition v2, with no endpoint and no migration: a strict parser (UTF-8, no duplicate keys or unknown members, raw-byte and JCS hashes), a validator for repeated component instances, and a version 1 projection that refuses what version 1 cannot express. The runnable topology is public (`.tpi/composition.json`) and the hidden tests are a separate private file (`tests/composition-evaluation.json`); see composition-v2.md.

- fix(session): standalone JavaScript reads the persisted execution function: FRONTEND and legacy keep the Node preview, while BACKEND emits a console/test stack without a false frontend port; HTTP backend port/readiness remains a peer contract gap.

- feat(catalog): `h2` is a catalog entry for in-process H2 persistence of a Java challenge (not a framework), unavailable until a verified Java + H2 template exists; `challenge_types[]` carries `persistence_kind` (`none`/`h2`); challenges persist a nullable `persistence_kind` (migration `V119`) and creation refuses H2 with 422 `PERSISTENCE_KIND_UNAVAILABLE`.
- feat(challenge): `POST /challenges` accepts optional `technologies`; creation resolves them with the authoritative resolver and refuses language, frontend or function fields that disagree (422 `TECHNOLOGY_SELECTION_INCONSISTENT`) or a selection that does not resolve (422 `TECHNOLOGY_SELECTION_UNRESOLVED`).
- feat(catalog): `POST /technology-catalog/composition` is the read-only authoritative resolver of an unordered technology selection (RESOLVED / NEEDS_CLARIFICATION / UNSUPPORTED) over the catalog and the per-type availability; see practical-technology-catalog.md.
- feat(challenge): a challenge persists an explicit `composition_version` (1) and, for standalone JavaScript only, its `execution_function` (`BACKEND` or `FRONTEND`). Both are additive, nullable and optional on `POST /challenges`; they appear in the response only when stored, so a legacy challenge keeps its exact payload and meaning. A function without a version, an unknown version, a standalone JavaScript challenge that declares a version without a function, or a function on anything else are refused before any side effect (400/422). Replaying a published challenge with another composition answers 409 `COMPOSITION_CONFLICT`; nothing is overwritten. Migration `V118` adds two nullable columns.

- feat(catalog): each available language of `/technology-catalog` publishes `challenge_types`, the per-combination answer (challenge type x frontend) that creation gives, so a partial template binding or a non-composable frontend is no longer advertised.
- fix(creation): `POST /challenges` refuses a frontend the configured stack cannot compose, before any side effect, with 422 `FRONTEND_KIND_UNAVAILABLE`.
- fix(toolchain): the base-template pin is atomic. A language that ships a pair (JavaScript) uses it only when no override is supplied; a complete override replaces it; an incomplete override is reported as `... base template pin is incomplete` instead of mixing a repository with the shipped commit. Demo supplies a complete pair; documentation examples set both variables.
- fix(catalog): an enabled TypeScript or C# is published only when challenge creation can resolve its base template (language setting, shipped pin or a template bound to a creatable type); otherwise `available=false` with its own reason. Partially bound languages stay available (see practical-technology-catalog.md).
- refactor(toolchain): the shipped JavaScript base-template pin moves from an environment-defaulted property into the versioned `BaseTemplateDefaults`; `app.toolchain.javascript.base-template-*` and its environment variables still override it.
- refactor(toolchain): the C# activation checks (confirmed sandbox profile, pinned template, Kafka mode) are declared by the module as `ActivationRequirement`s instead of language-name branches; messages are unchanged.
- test(catalog): the real catalog is serialized through the HTTP stack and every key is asserted snake_case.

- feat(authoring-git): the proxy of the teacher Git push validates the template the push would produce before forwarding it. With `app.template-validation.mode=on` a push with any `ERROR` finding is refused with `remote:` messages (code, branch, path, fixed message and hint, at most 30 lines), nothing reaches GitHub and the lease is released; with `shadow` the findings are shown on a push that goes through; with `off` nothing changes. The pack is parsed with JGit in a temporary bare repository under hard bounds and nothing is executed. A failure of the machinery is "validator unavailable, retry" and `app.template-validation.pre-receive.on-infrastructure-error` (`reject` by default, or `allow`) decides what it does to the push; `pre-receive.max-concurrent`, `timeout`, `max-objects` and `max-metadata-bytes` bound the work. No migration, no new permission.
- build(deps): add `org.eclipse.jgit:org.eclipse.jgit` 7.7.1 (EDL, with JavaEWAH and commons-codec), used only to read pushed packs in memory.
- refactor(validation): `TemplateValidationService.validateTrees` validates trees already in hand; the provider path goes through it. `WorkspaceService.missingContentOf` applies the completeness rule to files in hand.

## Unreleased - retire `/languages`

- refactor(catalog)!: remove `GET /languages`; `/technology-catalog` is the sole authoring catalog and answers PROFESSOR and STUDENT (the `MS` role no longer has a language read). The authoring front already reads the catalog; deploy it before any deployment of this version.
- refactor(catalog): `LanguageCatalogService` is now an internal, non-bean describer of the catalog metadata; `LanguageCatalogResponse` is no longer serialized.
- docs(catalog): deployment order (backend catalog, front, then the old route gone) and the retirement evidence.

## Unreleased - technology catalog as authoring catalog

- feat(catalog): `/technology-catalog` entries now carry `language`, `display_name`, `extensions`, `default_file`, `available_frontend_kinds` and `evaluation` (rubric dimensions and style checks), so authoring clients can leave `/languages`.
- fix(catalog): `angular` is available only when its composite template also resolves, the same rule `/languages` uses for `available_frontend_kinds`.
- feat(access): `/technology-catalog` is readable by PROFESSOR and STUDENT, matching `supported_roles`; `/languages` was kept temporarily and is retired by the entry above.


## Unreleased - single technology definition

- refactor(catalog): serve `/languages` and `/technology-catalog` from one source-controlled `TechnologyDefinitions` inventory and one availability rule.
- fix(catalog): TypeScript and Angular report `node` as their runtime; TypeScript is a language, not a runtime.
- test(catalog): lock the snake_case wire keys of both views and their consistency.

## Unreleased - static validation of professor templates

- feat(workspace): validate statically the exact `main` and `tests` commits of a template version before it is certified: inventory, safe paths, symlink/submodule/LFS entries, limits, dependency folders, secrets heuristics, descriptors parsed without evaluating them (XML without DOCTYPE, bounded JSON, safe YAML) and build configuration the managed executors do not run. It executes nothing and calls no service.
- feat(workspace): `GET`/`POST /challenges/{id}/template/validation` for the owner professor, with a private, non-cached report and `has_newer_commits`; `GET /challenges/{id}/content/status` adds `validation_status` and `validation_errors`. No new permission code: the endpoints reuse `practical-challenge.challenge-authoring.read` and are person-only.
- feat(config): `app.template-validation.mode` (`off|shadow|on`, default `shadow`, env `TEMPLATE_VALIDATION_MODE`): `shadow` stores and exposes the verdict without changing the certification, `on` blocks the certification on any ERROR, `off` keeps today's behavior.
- feat(git): `GitProviderPort.listTree` and `readBlobs` (tree entries with mode, size and object id; a truncated listing is refused, never returned partial), implemented for GitHub and the demo provider.
- feat(db): Flyway V117 `challenge_template_validations`, a child of its challenge that inherits the organization through the foreign key; no backfill and no default.
- docs(workspace): `template-validation.md` with the rule catalog, the modes, the API and the extension point for composition rules.

## Unreleased - identity, permissions and organization scope

- fix(authz): preserve owner reads without a legacy student role, require teaching membership even for an owner's correction requeue and staff evaluation, authorize template snapshots through the permission gate, and retain teaching membership for permission-based evidence reads and writes. Keep the published-only owner/assigned-PROFESSOR exception in every mode and require the starter's authorization settings in runtime policies.
- feat(inline): `BUG_HUNTING` and `CODE_COMPLETION` can be created in every enabled language (Java, JavaScript, TypeScript, C# and SQL), since they are graded against the answer key and never run. SQL takes `SQL_QUERY` plus these two types and still needs `app.sql.enabled`; bug fixing and architecture modeling stay Java-only. The language catalog lists both types for every enabled language and for SQL. An inline template without an answer key now asks for the main source of the challenge language instead of `Main.java`. An answer key without `source` reads that same main source in readiness and in the grading version, and SQL-language inline attempts are refused while `app.sql.enabled` is off. No endpoint, entity, migration, event or configuration change. See `docs/app_doc/challenge-content.md`.

- feat(refactoring): support JavaScript refactoring with a refactoring-only tree-sitter analyzer, source-set and style-check parity, a baseline identity by starter source hash (statement-only commits reuse it), the server-driven challenge types and the `javascript-refactoring` preset; the web authoring flow and TypeScript/C# remain deferred.
- fix(authz): check persisted challenge organization before bug-fixing/refactoring baseline and preview reads or runs; add real-service HTTP regressions for all eight routes, generic missing/foreign responses and legacy rollout compatibility.

- fix(authz): enforce person-only boundaries independently of permission rollout, protect frozen submission diffs, restore student-only AI evaluations, and keep external membership checks outside aggregate transactions.

- fix(evidence): preserve ADMIN-only erasure at the endpoint and service, reject excluded service/assessment principals and check the attempt organization before erasing evidence.
- fix(authz): enforce persisted organization scope before published code-review reads and authoring operation, snapshot, proposal, pending and decision access; preserve ownership and `off`/`shadow` compatibility, with HTTP regressions for denied reads and mutations.
- fix(authz): guard authoring start before idempotent replay and after locked challenge refresh, including organization changes before replay or creation.
- fix(tutor): enforce persisted attempt organization before reserving, executing or replaying messages and recheck it before transcript writes, preserving ownership and staged rollout behavior.
- fix(git): enforce the persisted challenge organization before issuing teacher Git bootstraps, listing devices or revoking credentials; preserve bearer exchange and Git authentication bindings.
- fix(llm): enforce the persisted challenge organization before rubric/evaluator edits and private prompt preview or approval, including locked refresh and empty/replay paths; preserve creator ownership, trusted internal operations and staged rollout compatibility.
- fix(workspace): check the persisted challenge organization before student template reads reach Git; preserve same-organization student access, the public-only main projection and multi-org `off`/`shadow` behavior.
- fix(authz): conceal missing and foreign challenge roots consistently in reference, evaluation-rubric and grading-plan services; guard unsaved prompt previews before rendering while retaining creator checks and legacy rollout responses.
- fix(auth): request authoring service tokens with the persisted professor as signed `on_behalf_of` and cache and invalidate them per audience, scope and actor, instead of a raw `X-Delegated-User` header the Gateway strips; service-only callers keep their separate, unchanged tokens.
- fix(llm): send the persisted attempt/challenge organization as `?organization_id=` on the Tutor and authoring (submit, status, change-set) HTTP calls, resolved from the stored rows so scheduled dispatch and replays keep it; missing or inconsistent ownership fails closed before the network call.
- fix(llm): send the persisted cohort organization as `?organization_id=` on the LLM inference calls (submit, read, cancel) used by grading recovery, semantic feedback review and cancellation; a cohort without a single persisted owner fails closed before the network call.
- fix(events): reject a sandbox `EXECUTION_COMPLETED` notice stamped with an organization other than the one persisted with its run (retry, then DLT); notices without an organization keep working.
- fix(authz): with tenant filtering enforced, confirm with Courses that the cohort named in a challenge creation body belongs to the caller organization before storing it, and scope the attempt-start Courses Git read by the organization persisted on the challenge instead of looking the cohort up.
- fix(auth): evict expired entries from the service token cache when another token is stored, so per-actor tokens do not accumulate.
- fix(events): include the persisted organization in Engine event envelopes and matching Kafka headers on both delivery paths; upgrade pending six-field bodies without changing event identity or payload and send ordered corrections as plain JSON text.
- test(authz): exercise all 126 migrated permission handlers through the real HTTP security chain and starter, with allow/deny, rollout modes, excluded principals and deliberate service access; pin the handler inventory against silent coverage loss.
- feat(authz): adopt the vendored `authz-starter:0.1.0` with the closed `practical-challenge.*` permission catalog and `AUTHZ_MODE`.
- feat(org): add `MULTI_ORG_MODE` (`off|shadow|on`) and persist the organization on challenges, attempts and outboxes (Flyway V109: `organization_id NOT NULL` with no default and no backfill; the only row without organization is the global `PARAMETER_CATALOG_DECLARED` event, `aggregate_type = 'CATALOG'`, enforced by a CHECK). Challenge creation requires a valid gateway organization in every mode; existing resource reads enforce organization scope in `on`. Local databases must be recreated.
- feat(llm): add `organization_id` to `LlmEventEnvelope`; the platform-event, Motor and Git-evidence envelopes are unchanged.
- fix(attempts): keep the legacy full listing for professors and service callers when multi-org is `off` or `shadow`; only a student-only caller is filtered by their own id, and a caller with both student and professor roles keeps the professor result.
- fix(dashboards): require course-organization membership in multi-org `on`, preserve own-organization `ADMIN`/`GESTOR` access, the assigned-professor rule and `NO_DATA` for an empty own course, and hide foreign and missing courses behind the same `404`.
- docs(authz): align `GET /challenges` with its `practical-challenge.challenge.write` permission, document the attempt listing behavior and the dashboard tenant checks, and keep the Flyway order and external deployment gates as maintainer decisions.
- test(migration): repair historical/latest-schema upgrade fixtures and cover outbox preservation, orphan rollback/retry and permission-mode compatibility.
- docs(rollout): distinguish LLM wire organization metadata from local-only ownership, require a coordinated writer stop/restore, and document cross-service activation gates.

## Unreleased - SQL answers in Git (flag off)

- feat(sql): keep the official answer of a new SQL attempt in a file of the student repository (`answer_source` `INLINE|GIT`); inline attempts stay valid and no open attempt is migrated.
- feat(sql): freeze that answer as an immutable snapshot of the delivered or deadline commit (`attempt_sql_answer_snapshots`, a child of its attempt that inherits its organization) and grade and regrade from it, never from the head of the repository.
- feat(sql): add the desktop routes under `/assessment/attempts/{id}/sql` (view, run, cancel), authenticated with the assessment token and the `git` scope; they call Sandbox through the existing SQL client.
- fix(sql): revoke the desktop credential of an SQL attempt answered in Git only after the close has committed, so a grading failure that rolls the freeze back leaves the same credential able to submit again.
- feat(db): Flyway V124 (`attempts.answer_source`) and V125 (`attempt_sql_answer_snapshots`), additive with no backfill; both follow develop's V123 publication migration.
- test(sql): cover the migrations on PostgreSQL, the attempt organization, the freeze events of a Git SQL attempt and the snapshot-based regrade.

## Unreleased - isolated SQL execution

- feat(sql): migrate certification, visible trials/catalogs and official QUERY/DML/DDL grading to durable Sandbox operations.
- fix(sql): remove production exercise JDBC and comparison; retain the previous engine only as a test oracle.
- feat(sql): add bounded polling, immutable snapshots, filtered reports and visible-only cancellation without changing existing result JSON.
- test(sql): verify existing fixtures through real Sandbox HTTP, durable queue, worker and isolated H2 image; cover rollback on unavailable grading.
- docs(sql): document rollout, rollback, operation contracts and the next Desktop integration.
## Unreleased - readable repository names and teacher Git identity

- feat(workspace): new challenge templates are named
  `<title>-<professor-github-username>[-n]` (max 75 characters) and new attempt
  repositories `<template-slug>-<legajo>-<ordinal>` (max 100), reserved durably
  and case-insensitively before any provider effect. Historical UUID-named rows
  are never renamed or backfilled.
- feat(workspace): every attempt ordinal is allocated per student and challenge
  (`1..999`) under a challenge row lock and unique constraints; technical
  retries and replays keep their name and ordinal.
- feat(authoring): creating any practical challenge requires the authenticated
  professor to have an active GitHub link with a complete author email in Users.
  The new read-only preflight
  `GET /internal/professors/{id}/git-authoring-eligibility` exposes that check to
  trusted microservices without returning the identity.
- feat(authoring): a template file save requires a non-blank `commit_message` in
  the JSON body and uses it verbatim as the author message on the public and
  hidden-test commits; the query `message` is no longer accepted. The author is
  the professor's current GitHub identity, revalidated on every save.
- fix(authoring): editing only the statement (`PATCH /challenges/{id}`) does not
  require a message but still requires a fresh, complete professor Git identity
  for a repo-backed challenge, including DB-only, provisioning and no-op paths.
- fix(authoring): a `202` bug-fix save is bound to the exact files, deletions,
  professor message and observed refs; changing any of them under the same
  operation id is refused as stale, and the digest is persisted in
  `V108__bug_fix_save_request_digest.sql`.
- feat(db): `V107__readable_repository_names.sql` adds the nullable readable
  name columns and the shared `repository_name_reservations` table.
- docs: `docs/app_doc/repository-naming.md` and
  `docs/app_doc/professor-git-eligibility.md` describe the format and preflight;
  `docs/app_doc/git-workspace.md` and `docs/app_doc/attempt-provisioning.md` are
  updated for the new body and naming.

## Unreleased - standalone C# integration

- feat(toolchain): add opt-in CSHARP for algorithm exercises, with a dedicated .NET layout and correctness-only analysis.
- fix(regrade): resolve remote instructor tests through Git references instead of filtering C# suites as local Java tests.
- docs(openapi): regenerate the application contract with CSHARP language values.
- fix(workspace): preserve disabled-language layouts for historical reads and require complete C# test projects.
- feat(assessment): support an explicit dotnet stack alias without Maven or Node fallback.
- feat(rubric): seed csharp-correctness in development and V106 with correctness at 100 and no style checks.
- docs(csharp): deliver a locked MSTest template and a versioned Sandbox/Desktop/FE integration handoff; execution remains disabled by default.

## Unreleased - grade adjustments of inline attempts

- fix(adjustment): an inline attempt (SQL query, fill in the blanks, locate) can be adjusted. It is graded by rules and
  has no correction row, so `POST /assessment/attempts/{attempt_id}/grade-adjustments` answered `409` "The attempt has
  no final correction to adjust." on every one of them. Its adjustments now start from the grade announced to the
  Motor and keep `correction_id` `null`; `409` stays for an attempt with neither a final correction nor an announced
  grade.
- feat(db): `V105__grade_adjustments_without_correction_row.sql` lets `attempt_grade_adjustments.correction_id` be
  null.
- docs(adjustment): document the inline base in `docs/app_doc/attempt-grade-adjustments.md`.

## Unreleased - criteria with nothing to measure no longer block a grading plan run

- fix(grading-plan): a deterministic catalog criterion whose check answers `NOT_APPLICABLE` for the submitted code
  (nothing to measure, for example `no_dead_code` on a `Main.java` without private members) used to send the whole
  run to `REVIEW_REQUIRED`, leaving every later tier waiting, the AI criteria undispatched and nothing published. It
  is now stored as a `NOT_APPLICABLE` run item (`reason` `NOTHING_TO_MEASURE`, no score), its weight is redistributed
  proportionally over the evaluated items with the existing calculator, and the run continues through every tier and
  publishes. If every item ends not applicable the run goes to `REVIEW_REQUIRED` (`ALL_NOT_APPLICABLE`, logged) and no
  null grade is published.
- fix(grading-plan): `grading_plan_run_items.reason` and the logs now carry the real cause of every review instead of
  always `ADAPTER_UNAVAILABLE`: `PLAN_UNAVAILABLE`, `SOURCES_UNAVAILABLE`, `EVIDENCE_UNAVAILABLE`, `NO_COMPILE`,
  `LANGUAGE_NOT_APPLICABLE`, `TEACHER_CONFIRMATION_REQUIRED`, `TECHNICAL_FAILURE` (WARN with run id, item id and
  code, never source code or tool output).
- fix(motor): a plan publication with not applicable items announces only the applicable criteria, with their
  redistributed weights totalling exactly 100 whose Motor recalculation (`round_half_up_2(sum(score*weight/100))`) equals the published grade (a minimal `1e-12` weight shift between the extreme scores fixes half-cent ties), instead of a null score the consumer cannot recalculate. Plans without
  not applicable items publish the same payload as before.
- fix(grading-plan): the automatic grade is the exact weighted sum rounded once (`sum(score*weight)/sum(applicable weight)`), no longer the sum of 12 decimal rounded contributions; only grades within ~1e-11 of a half-cent tie can change (by one cent), e.g. three scores of 70.015 with weights 20/20/20 and a fourth item not applicable now give 70.02 instead of 70.01, so Motor's recalculation always matches. If no weights can still reproduce a grade, publication moves the run to `REVIEW_REQUIRED` (`GRADE_NOT_REPRESENTABLE`) instead of retrying forever.
- feat(db): `V104__grading_plan_run_item_not_applicable.sql` adds `NOT_APPLICABLE` to the `grading_plan_run_items.state`
  CHECK and the nullable `grading_plan_runs.review_reason` (`ALL_NOT_APPLICABLE`, `GRADE_NOT_REPRESENTABLE`).
- test(criteria): `MinimalSubmissionMatrixTest` locks the outcome of the 11 catalog checks on six minimal submissions,
  for Java and JavaScript.
- docs(grading-plan): Unit 6 of `hybrid-grading-implementation-log.md` with the matrix, `rubricas-configurables.md` and
  `hybrid-grading-motor-criteria.md`.

## Unreleased - professor grading plan templates

- feat(grading-plan): a professor can save the complete plan they built as their own named, private template and pick
  it later from the "Starting point" combo on any challenge of the same language. New
  `GET /grading-plan-templates?language=`, `POST /grading-plan-templates`, `PUT|DELETE
  /grading-plan-templates/{template_id}` (PROFESSOR only, raw array on list). The document is validated and
  normalized exactly like `PUT /challenges/{challenge_id}/grading-plan`; names are trimmed, 1 to 100 characters and
  unique per professor ignoring case (400 on duplicates, also on a concurrent insert); at most 50 templates per
  professor (400 on the 51st); another professor's or unknown id answers the same 404. Applying a template needs no
  endpoint (the frontend copies the document into the editor and saves it through the existing plan save), so
  nothing references a template and it can be edited or deleted freely.
- feat(grading-plan): a template document may have at most 100,000 serialized characters (`GradingPlanLimits.
  MAX_TEMPLATE_DOCUMENT_LENGTH`; plan instruction sections are otherwise unbounded, and the plan save is unchanged),
  otherwise 400. The list skips rows whose stored document cannot be read (WARN with template_id and owner, never the
  document) instead of failing with 500; such rows can still be deleted or overwritten. A concurrent delete during
  `PUT`/`DELETE` answers 404, and an integrity failure that is not the name index is a generic 500.
- feat(db): `V102__professor_grading_plan_templates.sql` adds `grading_plan_templates` with an owner index and the
  PostgreSQL unique index `uq_grading_plan_template_name` on `(owner_professor_id, lower(name))`.
- docs(grading-plan): document the endpoints, rules and data in `docs/app_doc/grading-plan-templates.md`.
- docs(api): regenerate `docs/api_doc/swagger.json` (`-Dapp.docs.export=true`), keeping only the template paths and
  schemas; the generator also wants to add `error_code` to `BugFixBaselineResponse`/`BugFixPreviewResponse` and change
  the `ErrorApi.code` enum, which is unrelated drift already on `develop` and was left out.
## Unreleased - authoring from the unsaved draft

- feat(authoring): `POST /challenges/{challenge_id}/authoring/operations` accepts an optional complete
  `draft_files` list of `{path, content}`. Omitted or `null` keeps the saved-template snapshot;
  `[]` is the complete empty draft. Draft snapshots reuse the canonical manifest/hash, never call
  Git, the template provisioner or the save action, and validate 100 files, 262144 aggregate UTF-8
  bytes, `max-file-bytes` per file, 1000-character paths, duplicate/case and file-directory rules
  before persisting or dispatching.
- feat(authoring): add the owner-protected
  `GET /challenges/{challenge_id}/authoring/operations/{operation_id}/snapshot` recovery read with
  the exact frozen files, `Cache-Control: no-store`, no ETag and `410 authoring_operation_expired`
  once neither the operation nor a linked pending proposal is reviewable.
- feat(authoring): draft idempotency uses a disjoint framed identity over the canonical snapshot
  hash; reordered equivalent drafts replay, while changed bytes, instruction or revision with the
  same key answer `422 idempotency_key_reused`.
- docs(authoring): document the draft contract, limits, recovery and backend-first compatibility in
  `docs/app_doc/authoring-draft-snapshot.md`.

## Unreleased - global templates and cohort attempts

- feat(workspace): create and author challenge templates in the global organization resolved from Backoffice,
  while student attempts are provisioned only in the authorized attempt cohort. Template and cohort
  authorizations stay separate; no properties or course fallback is used in production.
- feat(workspace): stable readable template repository names (`title + immutable UUID`, at most 100
  characters) persisted at creation, so editing the title never renames the repository.
- fix(courses): request the confirmed `course.cohorts.read` scope for the cohort Git configuration instead
  of an empty scope that the token issuer rejects.
- fix(config): default normal and production to the Courses cohort source; the properties adapter is an
  explicit dev/demo/test fixture, is disabled under the prod profile, and is no longer selected by omission.
- fix(engine): dispatch `course_id` as the authorized attempt cohort, failing closed when it is absent.
- feat(preview): register and commit the immutable preview snapshot repository and SHA (V103) before the
  sandbox handoff, so read-token authorization can resolve the exact preview resource.
- docs(workspace): document the global-template/cohort-attempt split, sanitization copy policy and the
  production configuration.
- test(workspace): cover slug normalization, split source/destination provisioning, cohort-only
  destination resolution, snapshot registration and existing inlining/regrade behavior.

## Unreleased - professor evaluation profile library

- feat(evaluation): a professor can save a custom evaluation profile once and reuse it on any of their challenges of
  the same language. New `GET|POST /evaluation-profiles/mine` and `DELETE /evaluation-profiles/mine/{evaluation_profile_id}`
  manage a private library (owner only, other professors get 404); `PUT /challenges/{challenge_id}/evaluation-rubric`
  accepts `mode: "library"` with `library_profile_id`. The immutable row is referenced, not copied, so attempts pin
  the exact profile; a retired profile keeps resolving for attempts that pinned it, and cannot be retired while a
  challenge selects it (409). Responses add an optional `library_name`. The preset catalog still never lists custom
  or library profiles.
- feat(db): `V101__professor_evaluation_profile_library.sql` adds `owner_professor_id` and `library_name` to
  `evaluation_profiles` with a CHECK that a profile is a preset, challenge-scoped or professor-library, never two at once,
  and a PostgreSQL partial unique index on the active display name per professor (case-insensitive); retiring and selecting
  a profile serialize on its row lock.
- docs(evaluation): document the library endpoints, `mode: library`, errors and data in `docs/app_doc/evaluation-rubric.md`.
- docs(api): regenerate `docs/api_doc/swagger.json` (`-Dapp.docs.export=true`).

## Unreleased - bug-fix authoring errors

- fix(bugfix): distinguish structural/path refusals from invalid execution verdicts and expose stable error codes for preview, baseline and save failures.
- fix(bugfix): map persisted baseline timeout and Sandbox unavailability reasons to their stable error codes, including historical records.
- docs(bugfix): document localized authoring recovery, bounded preview polling and unknown/partial save outcomes.

## Unreleased - content status while provisioning

- fix(workspace): `GET /challenges/{id}/content/status` answers `200` with `complete: false` and
  `missing: ["template-repository"]` to the professor while the repository is `PROVISIONING` (as it already
  did for the MS caller), instead of `409 challenge-provisioning`; `FAILED` still answers `409`. SQL challenges
  provision a real repository, so the 409 right after creation was this transient state.
- docs(workspace): document the behavior and that inline types keep `409` + `Retry-After` on `template/files`.

## Unreleased - grading plan simulation

- feat(grading): add `POST /challenges/{challenge_id}/grading-plan/simulations`, a side-effect-free preview for the
  "Probar" tab. It validates the unsaved plan document like `PUT /grading-plan`, runs the real
  `GradingPlanCalculator` over hypothetical per-item states and scores and returns per-item and per-case results
  with a stable `reason` code. It executes no code, calls no model, computes no XP and persists nothing.
- docs(grading): document the endpoint, errors, limits and open questions in `docs/app_doc/grading-plan-simulation.md`.
- docs(api): regenerate `docs/api_doc/swagger.json` (`-Dapp.docs.export=true`); the committed file was already behind
  `develop`, so the regeneration also picks up unrelated bug-fix preview, template sync and `TestOutcome` schemas.

## Unreleased - Java frontend composite challenge templates

- fix(workspace): offer the configured Java frontend kinds and seed professor authoring from the selected composite template.
- fix(assessment): inherit Node hosts only for Java composite frontends and keep closed TypeScript networks empty.

## Unreleased - JavaScript template grading

- docs(workspace): record the current Vitest grading contract, private test layout and creator recovery.
- fix(toolchain): prepare the JavaScript template pin with private grading metadata and portable imports;
  merge the template change into its default branch before deploying this pin.

## Unreleased - frontend authoring contract reconciliation

- fix(challenges): preserve the current frontend enum contract and composite template flow while
  returning stable errors for unknown frontend values and non-Java frontend combinations.
- test(challenges): cover HTTP enum values, persistence, replay and provisioning slice wiring.
- fix(demo): resolve immutable Git snapshots for template sanitization and retain optional baseline handling.

## Unreleased - bug-fix save review fixes

- fix(bugfix): simulate draft validation only in non-production local mode, retaining real Sandbox validation in Kafka mode.
- fix(bugfix): keep optional preview size limits out of template saves and share snapshot construction across validation and commit.
- docs(bugfix): document required web re-saves for existing/Git/legacy statement versions and correct the V99 migration reference.
## Unreleased - plan activation and not-applicable redistribution

- fix(grading): when no `CourseAiPermissionProvider` bean exists, the plan LLM reservation derives the
  master permission as enabled and lets the attempt's frozen switch be the authority (off goes to teacher
  review with the practical-switch reason) instead of waiting forever on an unavailable permission. A
  present provider keeps priority and stays fail closed. Tradeoff: a course that disables AI after an
  attempt started is not re-checked until a live provider exists.

- feat(grading): saving a plan on `PUT /grading-plan` activates the new immutable version in the same
  transaction when none of its AI criteria has an unapproved prompt (a plan with no AI criteria always
  qualifies). Otherwise it stays the candidate and approving its last pending prompt through
  `PUT /versions/{id}/items/{item_id}/prompt/approval` activates it, also in one transaction. Attempts
  already opened keep the version they were pinned to; only later attempts use the new one. No new
  endpoint and no migration.
- feat(grading): `GET`/`PUT /grading-plan` return the additive `pending_prompt_item_ids` list (AI criteria
  of the candidate whose prompt still awaits approval).
- feat(grading): add the `NOT_APPLICABLE` item state to the plan calculator. A not-applicable item leaves the
  calculation, its weight is redistributed proportionally among the applicable items, its minimum is not
  enforced and the cent reconciliation still makes contributions sum to the grade. All items not applicable
  yields no grade. Result items gain the additive `effective_weight` and `not_applicable`; the per-criterion
  breakdown keeps `weight` as the applied (renormalized) weight and adds `originalWeight`. `event_version`
  is unchanged. Nothing declares an item not applicable yet. `effective_weight` is null in results created
  before this change.
- fix(grading): creating an attempt on a challenge with an active plan now fails closed (409
  `PRACTICAL_GRADING_PROMPT_APPROVAL_REQUIRED`, nothing is inserted or pinned) when any AI criterion of the
  active version no longer has an approved prompt, for example after a prompt template change. Attempts
  already opened are unaffected. A version saved under a template this build no longer supports now reads
  as pending instead of failing the authoring read.
- fix(grading): a run whose criteria all resolve as not applicable moves to `REVIEW_REQUIRED` instead of
  `READY_TO_PUBLISH`, so it no longer waits for a publication that cannot happen.

## Unreleased - global grading-plan criteria for Motor

- feat(grading): include every original deterministic and AI criterion in the existing Motor
  correction payload, with global weights and unrounded scores, through both durable delivery paths.
- fix(grading): require an explicit AUTOMATIC mode when capturing or publishing a global plan;
  reject MANUAL, MIXED, and unknown modes without changing legacy attempts without a plan.
- test(grading): verify serialized hybrid criteria, decimal scores, stable replay and original
  recovery identity, criteria, and minimum facts after teacher rectification.

## Unreleased - challenge template provisioning

- fix(workspace): preserve generated private tests on the tests branch before sanitizing and
  certifying main; resume partial provisioning with CAS and record both branch commits atomically.
- docs(workspace): document creator recovery of failed JavaScript templates and the student
  generation history boundary.

## Unreleased - grading wire and migration reconciliation

- fix(grading): reconcile with `develop` keeping `required_minimums_met` (omitted when there is no
  plan) and the per-criterion `criteria` breakdown (explicit null otherwise) in the same
  `CHALLENGE_CORRECTED` payload, and renumber this branch's migrations to V90-V96 so they no longer
  collide with the already merged V88/V89.

## Unreleased - plan routing

- feat(grading): recover a lost plan capture. A bounded scan allocates the durable run of a frozen
  pinned delivery that has none, reusing the same idempotent allocation, and never claims work.
- feat(grading): route a plan-pinned attempt through its durable grading run instead of the legacy
  single-inference path. The capture happens on the committed submission evidence, is idempotent, and
  returns a dedicated `PLAN_RUN` action; an attempt without a plan pin keeps the previous route.

## Unreleased - original minimum fact toward the Motor

- feat(grading): publish `required_minimums_met` in `CHALLENGE_CORRECTED` and expose it in the
  correction read, taken from the immutable global plan result. A failed criterion minimum travels as
  a fact so the Motor can refuse the approval without rewriting the numeric grade; the key is omitted
  for a legacy correction without a plan, and a grade-only adjustment never changes it.

## Unreleased - global hybrid feedback ownership (inactive)

- feat(grading): add an immutable original global publication owner and reuse the existing stable
  feedback, private teacher drafts, revisions and retention boundaries for all actual item operations.
  V95 keeps legacy feedback ownership while supporting deterministic-only plans without fake inference rows.
- fix(grading): suppress legacy component announcements and component-grade reads for plan-pinned attempts;
  expose the original numeric breakdown separately from the effective teacher-amended grade.
  Global Motor handoff remains behind an explicit contract gate with no production provider.
- fix(grading): permit rectification of an actual global publication without requiring an internal
  component correction, and show confirmed adjusted grades to students without rewriting original totals.
- fix(grading): preserve exact feedback publication replay by storing initial and amended timestamps
  at the database's microsecond precision.

## Unreleased - private hybrid component acceptance

- feat(grading): atomically accept independently reviewed original LLM item results in private
  V94 storage, advancing persisted tiers without academic feedback, first-grade or retention finality.
  Bind opaque safety evidence to the exact original input/output and preserve teacher precedence.
- fix(grading): route completed plan-operation recovery to private acceptance, never legacy subtotal
  publication, and cancel all pending item operations locally before remote cancellation calls.

## Unreleased - independent hybrid inference ownership

- feat(grading): reserve original LLM item operations atomically in the existing inference ledger,
  preserving request bytes, fenced handoffs, same-operation replay and teacher precedence.
  V93 enforces complete plan/run/item/projection ownership while retaining legacy FK and generation
  constraints through a generated legacy reference. Plan dispatch, recovery and publication remain disabled.

## Unreleased - hybrid plan prompt projections

- feat(grading): derive immutable per-criterion LLM prompts from canonical plan candidates,
  reusing exact-version creator previews and acknowledgements from the existing approval store.
  Unchanged prompt content retains its identity across global-policy edits. V92 enforces original
  item/source/challenge ownership. No hybrid activation, inference or academic publication is enabled.
- refactor(grading): separate independently reviewed feedback preparation from academic publication,
  preserving the existing legacy publication transaction and plan-pin subtotal guard.
- fix(grading): refresh candidate state under its authoring lock and include the current LLM prompt
  template in the compilation fingerprint so stale managed state or templates cannot bypass review.
## Unreleased - validated bug-fixing authoring

- fix(authoring): execute a fresh validation for every bug-fixing save, return a resumable 202 while
  it runs, and commit only the exact valid snapshot. Optional draft previews never authorize saving;
  publication requires both the successful save execution and its accepted Git write.
- fix(migration): place bug-fix authoring schema changes at V98 and V99 after develop's V90-V97 range.

## Unreleased - V85 legacy grade backfill

- fix(migration): omit out-of-range historical first grades from the V85 published-grade backfill,
  preserving original correction data and first-announcement ordering. Invalid bases require explicit
  reconciliation instead of blocking startup, clamping grades or selecting a later correction.

## Unreleased - Sandbox regrade of failed runs

- feat(sandbox): the teacher requeue (`POST .../corrections/{correctionId}/requeue`) now reopens a correction that
  ended `ERROR` with a Sandbox run id (reason `ENVIRONMENT_UNEXPECTED_EXIT` after a run in `INTERNAL_ERROR`, or
  `RETRY_EXHAUSTED`): it calls `POST /api/sandbox/admin/executions/{id}/regrade` with an `Idempotency-Key`
  (`regrade-{correctionId}-{last requeue epoch ms}`, stable across retries of one requeue) and leaves the correction
  `PARTIAL` so the new `ExecutionCompleted` is accepted. It does not consume an attempt. A refused regrade, or any
  other state, keeps answering `409 correction-not-requeueable[-run-failed]`. Path configurable with
  `app.engine.sandbox-client.regrade-path`. Refs #272, #253.
- feat(sandbox): `GET /executions/{id}` parsing tolerates the optional `failure { code, cause, retryable }`; only
  `code` is logged, `cause` is never exposed to the student.
- chore(sandbox): remove the resolved `TODO(sandbox)` of `SandboxClientProperties` and the outdated `{repo, sha}`
  "pending" note in `assessment-external-asks.md`.

## Unreleased - course attempt dashboard

- feat(dashboards): add `GET /api/practical-challenge/courses/{courseId}/attempts/summary` (#256) with attempt
  counts (total, submitted, in progress, late, pending review), average and median minutes to submit, tutor usage
  (students, interactions, interactions per attempt) and per challenge figures, all computed by aggregate queries.
  Roles `PROFESSOR` (active teacher of the course), `ADMIN` and `GESTOR`; a course without attempts answers
  `NO_DATA`. `late` means submitted by the student after the attempt `deadline` recorded by Motor (a freeze by the
  deadline job is not late); this service had no earlier lateness rule. `title` is `null` because Motor owns it.

## Unreleased - dynamic parameter catalog

- feat(parameters): declare the `t05.*` dynamic parameters to the Backoffice with `PARAMETER_CATALOG_DECLARED`
  on `challenges.events` (Kafka key `T05_PRACTICES`, through the durable outbox, on every startup), and keep
  the values of `PARAMETER_DEFINITION_CREATED` / `GLOBAL_CONFIGURATION_CHANGED` from `administration.events`
  in an in-memory cache with a factory-default fallback. `t05.inline.max_written_answer` is `READY` and read by
  the inline answer validation; `t05.engine.performance_fast_ms` is declared `PLANNED`. The consumer is off
  by default (`PARAMETERS_KAFKA_ENABLED`). See `docs/app_doc/dynamic-parameters.md`.

## Unreleased - refactoring challenges

- feat(refactoring): add the `REFACTORING` modality with a pinned starter baseline (V89), professor
  baseline reruns and editor previews, and grading that requires every hidden regression test to pass
  while the deterministic complexity/style metrics stay within the frozen policy. The correction
  exposes a `refactoring` evidence block; unavailable baselines or metrics fail closed as conflicts.
  See `docs/app_doc/refactoring.md`.

## Unreleased - JavaScript Sandbox grading readiness

- fix(toolchain): require JavaScript grading configuration and recognize all Vitest JS/MJS/CJS test suffixes.
- test(grading): lock profile dispatch, Vitest grading-job outcomes and long test-name persistence.
- docs(toolchain): add the dated test deployment runbook, gated on Sandbox #643, the new agent and profile catalog.


## Unreleased - rubric breakdown for the Motor

- feat(grading): a `COMPLETED` LLM rubric grade is announced to the Motor as `CHALLENGE_CORRECTED`
  with a new `criteria` array (`criterion_id`, `label`, `weight`, `score`, one entry per pinned rubric
  criterion), so the Motor recalculates the grade and its rewards from the teacher's rubric. Every
  other announcement, and an empty breakdown, keeps `criteria` as an explicit `null`. Additive field,
  `event_version` 1, no migration. See `docs/app_doc/llm-grading-rubric.md` and
  `docs/app_doc/implementacion_artefacto.md`.

## Unreleased - teacher grading prompt approval

- feat(grading): expose a creator-only prompt preview and idempotent, version/hash-bound approval.
  New LLM activation and attempt insertion require approval of the current saved configuration.
  Rubric edits require a fresh approval; existing attempts retain their original configuration.
  Migration V87 stores acknowledgements without approving legacy versions (after V86). No model invocation,
  frontend change or deployment is included. See `docs/app_doc/llm-grading-rubric.md`.
- refactor(grading): review and guard an exact saved LLM projection independently of the
  legacy evaluator selector. Legacy HTTP selection rules are unchanged; hybrid plan
  confirmation, projection generation and coordination remain separate integration work.

## Unreleased - grade adjustment always queued

- feat(assessment): every confirmed grade adjustment queues `CHALLENGE_GRADE_RECTIFIED` for the Motor in
  the same transaction (Motor contract v0.3, P9). Removes `app.events.kafka.rectification-enabled`
  (`EVENTS_KAFKA_RECTIFICATION_ENABLED`), the `HELD` state and the hiding of held adjustments from the
  Motor on the correction read, and `delivery_status` from the adjustment API: the platform outbox row
  tells whether the event left. Migration V86 deletes the `HELD` rows, drops the column and its CHECK,
  and keeps every row immutable. See `docs/app_doc/attempt-grade-adjustments.md`.

## Unreleased - hybrid grading foundation (inactive)

- feat(grading): add creator-only, no-store canonical plan candidate GET/PUT with a strict candidate
  version precondition, complete normalized deterministic defaults and independently weighted LLM
  criteria. V88 stores immutable content, derived item identities and separate candidate/active pointers.
  Saving never selects a legacy evaluator, calls a model or activates a plan.
- feat(grading): add V89 original attempt pins, unique frozen-delivery runs, persisted tier barriers,
  stable operation identities, fenced local leases/retries, review-required and teacher-superseded
  transitions. The coordinator accepts deterministic measurements only; LLM results cannot bypass
  independent safety/ledger acceptance. No productive capture, worker scheduler or global publication
  is enabled yet.
- feat(grading): add isolated global-weight plan validation, per-criterion priorities/minima,
  ordered tiers without skipping and exact decimal aggregation with reconciled display contributions.
  A failed minimum prevents suggested approval but never removes another criterion's contribution;
  unfinished or review-required work cannot produce a final grade. No endpoints, migrations,
  attempt routing or automatic publication are enabled by this foundation.
- test(grading): characterize legacy component completion, unfinished inference rejection,
  rollback on failed Motor handoff and teacher takeover during safety review before changing publication.
  See `docs/app_doc/hybrid-grading-implementation-log.md` for confirmed policy and remaining gates.

## Unreleased - grade adjustment base

- fix(assessment): a grade adjustment's revision 2 starts from the first graded correction announced
  to the Motor as `CHALLENGE_CORRECTED` (`COMPLETED` with its quality, or `NO_COMPILE` as 0.00)
  instead of the newest final correction, so its `previous_quality` always matches the Motor's base.
  Migration V85 adds `attempt_published_grades`, filled by the announcement and backfilled for
  earlier attempts. The Motor's recovery read of `GET /attempts/{attemptId}/correction` answers with
  that same announced correction, status and grade, never a newer final correction.
  See `docs/app_doc/attempt-grade-adjustments.md`.

## Unreleased - short polling of accepted LLM inferences

- fix(grading): an inference the peer accepted (`202`, or a receipt `ACCEPTED`/`RUNNING`/`WAITING`/
  `DISPATCHED`) is now looked up (`GET`, read-only, never re-sent) 15 s after the reservation, with a wait
  growing to 60 s and only for 10 minutes, instead of being reconciled six hours later. `Unknown` carries
  `peerAccepted`; every other uncertain answer keeps the six-hour cadence and `NOT_DISPATCHED` keeps its
  retry delay. New `app.engine.grading.recovery.poll-delay`, `poll-max-delay` and `poll-window`
  (`GRADING_RECOVERY_POLL_*` in prod). No migration. A schedule already stored (for example +6 h) is not
  rewritten. Completing a claimed action now also releases its claim when it schedules the next one;
  before, the 15-minute claim window held a 15 s poll back until it was past the poll window. A lookup that
  fails or stays uncertain inside the window keeps polling (it only reads); a failed or uncertain dispatch
  keeps the six-hour cadence. See `docs/app_doc/llm-grading-routing.md`.

## Unreleased - LLM inference output cap

- fix(grading): request `execution.max_output_tokens` 2048 instead of 4000. llm-service rejects values
  above its current policy cap (2048) with a 400 `validation_error`, so the first dispatch of every
  repository LLM attempt ended as `NOT_DISPATCHED`. An inference already stored keeps its retained
  request bytes (4000) and is not rewritten; a new attempt is needed. Output reaching 2048 tokens is
  reported by llm-service as `OUTPUT_TRUNCATED`.

## Unreleased - statement from the template README (stopgap)

- fix(workspace): a certified template save of a non-legacy challenge copies the committed `README.md`
  into the challenge statement when the README changed (or the statement is blank), with the sections
  about `interruptor(es)`/`switch(es)` removed, so LLM grading has the requirements it needs. It never
  overwrites a `PATCH`ed statement on unrelated saves and the write is bound to the accepted `main`
  commit. Temporary until the editor gets an explicit statement field; existing challenges and attempts
  are not backfilled. See `docs/app_doc/challenge-provisioning.md`.

## Unreleased - production LLM grading activation

- fix(grading): enable the inference transport through the configured Gateway and durable recovery
  workers in production, with explicit endpoint, timeout and kill-switch overrides. Development
  remains opt-in. See `docs/app_doc/llm-grading-routing.md`.

## Unreleased - template certification

- fix(workspace): verify the generated template's full immutable main tree before atomically
  recording its sanitization certificate and READY state. Protected content fails closed and
  transient read failures use the existing fenced provisioning retries. Existing rows are not backfilled.

## Unreleased - template reads

- fix(workspace): `GET /challenges/{id}/template/files` honors an explicit branch or historical
  commit instead of returning current `main`; the default `main` view still reads private tests from
  the captured `tests` commit, falling back to legacy `test` only when `tests` is absent; explicit
  refs never merge current private tests and invalid refs never fall back. The authoring snapshot
  reads the challenge's pinned `versionCommitSha` again. See `docs/app_doc/git-workspace.md`.

## Unreleased - LLM grading routing

- fix(grading): route committed sandbox evidence to the pinned LLM evaluator without
  publishing its internal grade; recover missed handoffs and atomically schedule
  initial dispatch with one stable inference identity per attempt.
- fix(grading): retain exact UTF-8 inference requests, correlate the peer's nested
  output with its request SHA-256, reconcile uncertain operations without reposting,
  and recover required asynchronous semantic reviews under a stable review identity.
- fix(grading): publish Motor completion atomically with safe automatic feedback,
  preserve deterministic compilation zeros and stop new dispatch after a teacher
  correction. Use authenticated Gateway requests without forged identity headers.
  See `docs/app_doc/llm-grading-routing.md` for deployment prerequisites and recovery limits.

## Unreleased - bug-fixing challenges

- feat(bugfix): add `BUG_FIXING` with pinned template, tests and baseline versions (V76, V77, V79), author previews (V78), and grading that requires the originally failing tests to pass. V80 fences duplicate baseline dispatch and throttles lost-result recovery; unavailable pinned baselines fail as conflicts. The Java-only type fails closed when its baseline is missing or invalid. See `docs/app_doc/bug-fixing.md`.

## Unreleased - SQL challenges

- feat(sql): new challenge type `SQL_QUERY` (inline, T-SQL dialect) for queries, data changes and table definitions, run and graded on the server with H2 in `MODE=MSSQLServer` behind the `SqlEngine` interface: a fresh in-memory database per execution, the script runs with a user without admin rights, a token-based policy (statement white list by kind, dangerous H2 statements and functions refused), a bounded pool with timeout and real cancellation, a memory quota, trial-run rate limit (429) and metrics `sql.execution.duration|timeout|rejected`. Endpoints `GET /attempts/{id}/sql` and `POST /attempts/{id}/sql/run`; answer, submit and result reuse the inline ones (`sql` in the answer, `feedback` per dataset in the result). New language `SQL` (no toolchain), flag `app.sql.enabled` (off by default, 422 `unsupported-language` while off), migration V63 (`inline_item_verdicts.detail`, preset `sql-correctness`). See docs/app_doc/sql-challenges.md
- feat(sql): v2 of the SQL challenge contract. `language` can be left out for `SQL_QUERY` (inferred as `SQL`) and `GET /languages` lists `SQL` while `app.sql.enabled` is on; `GET /attempts/{id}/sql` adds `visible_tables` (columns with type as written, primary key, nullability and references, and the first 50 rows, read from the catalog of a fresh database built with the visible dataset only); the `error` of `POST /attempts/{id}/sql/run` adds `code`, `params` and, when it can be told, `position`; each `feedback` of `GET /attempts/{id}/inline/result` adds `reason` and `params` (hidden datasets only `MATCH`, `HIDDEN_DIFFERS` or `HIDDEN_ERROR`, without params); with the demo and `app.sql.enabled` on, the demo seeds one SQL challenge per kind with an open attempt. See docs/app_doc/sql-challenges.md

## Unreleased - Authoring copilot

- feat(authoring): `GET /challenges/{challenge_id}/authoring/proposals/pending` lets a professor
  recover the current review after a reload without a locally stored id. It returns the same safe
  proposal document, `204` when no actionable proposal remains, and only exposes the caller's own
  pending proposal for that challenge with a deterministic newest-first selection. It is read-only
  and never writes Git.
- feat(authoring): the production course policy adapter asks Courses through the Gateway
  (`GET /api/course/course-cohorts/{id}`, audience `course-service`, scope
  `course.cohorts.read`) and only allows a new operation when the persisted cohort has
  `ai_enabled` and `authoring_enabled` as literal `true`. The call runs before the durable
  transaction and challenge lock; the locked creation revalidates owner, cohort and
  idempotency. Redirects are not followed, positive answers are not cached and every block
  keeps `503 course_authoring_policy_unavailable`. Add `course.cohorts.read` to the local
  needs; the platform grant, the Courses deployment and the LLM authoring dependencies remain
  external.
- feat(authoring): professors request a durable LLM proposal for the files of a practical
  challenge; the service persists the intent, polls LLM Service and exposes a reviewable ChangeSet
  v1 proposal. Accepting a proposal only returns the selected contents for the local Monaco buffers
  and never writes Git; the existing template save remains the only Git write. The course gate is
  fail-closed until Courses publishes `ai_enabled` and `authoring_enabled`. See
  `docs/app_doc/authoring-copilot.md`, `docs/app_doc/authoring-llm-contract.md` and
  `docs/app_doc/authoring-changeset-v1.md`.

## Unreleased - JavaScript backend closure

- fix(toolchain): make JavaScript an explicit environment opt-in (off by default, including demo),
  pin the existing Node/Vitest base template, test shipped configuration and overrides, and document
  the runtime, GitHub App and stack prerequisites. TypeScript and the local Node runner stay off.

- feat(events): the platform event outbox retries a failed event without limit and with a growing wait (5 s doubling up to 5 min, `attempts` and `next_attempt_at`, migration V84) instead of every 2 s, logs a line without the stack trace per failure and, from the tenth failure, an error plus the counter `platform.events.outbox.stuck`; the event stays pending and the order per attempt is kept. Configurable with `app.events.kafka.outbox-initial-backoff|outbox-max-backoff|outbox-alert-attempts`. See docs/app_doc/engine.md
- feat(grading): `POST /attempts` accepts an optional `grading_mode` (`AUTOMATIC|MANUAL|MIXED`, migration V81, nullable) sent by the Motor; a grade adjustment on an attempt graded `MANUAL` or `MIXED` answers 409 `grade-adjustment-manual-grading` and stores nothing, while an unknown or absent mode stays adjustable. See docs/app_doc/attempt-grade-adjustments.md
- fix(grading): the correction read hides from the Motor the grade adjustments stored as `HELD` while `app.events.kafka.rectification-enabled` is off: a service caller reads the newest adjustment that is not held, or revision 1; professors still read the newest one. The Motor recovery read could otherwise apply a grade that was never meant to be delivered; see docs/app_doc/attempt-grade-adjustments.md
- feat(review): publishing a code review on a closed course (cohort ARCHIVED) answers 409 and the draft stays unpublished, 503 when the course service cannot say; same check and bandera as the grade adjustments; see docs/app_doc/attempt-code-reviews.md
- docs(api): regenerate `docs/api_doc/swagger.json` from the served spec (`-Dapp.docs.export=true`); adds the grading-feedback and LLM grading rubric routes that were missing from the committed file
- feat(grading): a grade adjustment on a closed course (cohort ARCHIVED in the course service) answers 409, and an unreachable course service answers 503; behind `app.assessment.course-cohort.enabled` (off) until the gateway grants `course.cohorts.read`; see docs/app_doc/attempt-grade-adjustments.md
- feat(grading): a confirmed grade adjustment is published to Motor as `CHALLENGE_GRADE_RECTIFIED` v1 through the platform outbox, in the same transaction as the adjustment, behind `app.events.kafka.rectification-enabled` (off by default; `PENDING` instead of `HELD`). `GET /attempts/{id}/correction` adds `audit_id`, `reason_for_adjustment`, `performed_by_user_id` and `rectified_at` for the Motor and the professors, never for a student; see docs/app_doc/attempt-grade-adjustments.md
- feat(assessment): make the M4 development mock deliver the composed Maven + Node stack used by Desktop HU23-C; remove the invalid service-less `app` port and allow both registries through the stack network
- feat(assessment): the stack of a challenge with a frontend declares its dev server in `ports`: one `frontend` entry (`container_port` = `host_port`, `tcp`) with the optional `toolchain` of CON-400 set to `node`; Angular 4200, TypeScript, JavaScript and static 5173 (provisional until HU25-B), none without a frontend. Additive, `schema_version` stays 1. The M4 mock and the shared fixture declare the same port (SHA-256 `c19028c0…`) and the Desktop copy changed together (S3-HU24-A)
- test(assessment): add the canonical HU23-C Java + Node exchange-response fixture for byte-identical Desktop duplication; verify its wire DTO, pinned images, resource limits, allowlist and unchanged HTTP/session snapshot without contract or migration changes

- fix(grading): a correction closed without quality (NO_COMPILE) counts as 0.00 for final_quality, previous_quality and current_quality; quality stays null; agreed with Motor (el equipo del módulo)
- fix(engine): `POST /engine/evaluate` with the asynchronous sandbox grades the delivered commit of the attempt read server side, not the files or code sent by the caller, so the static analysis and the stored `PARTIAL` correction cannot be forged; requires a delivered attempt (`409`), answers `503`/`502` when the Git provider fails or rejects the read and `413` when the delivered commit exceeds the review limits; see docs/app_doc/engine.md
- feat(grading): teachers adjust the grade of a corrected attempt with a reason; immutable revisions (V59), HELD until the Motor delivery exists; the Motor and the professors read `grade_revision` and `final_quality`, students do not; see docs/app_doc/attempt-grade-adjustments.md
- feat(regrade): teacher re-correction: applies the suggestions of a published review to a copy of the frozen submission and runs it again, without touching the correction, the grade or the Motor. In memory with `mode=local`; with `mode=kafka` the copy is committed to the platform repository `regrades` (private, no collaborators) and dispatched to the sandbox. Migration V60 `attempt_regrades`; flag `app.regrade.enabled` (off by default in prod). See docs/app_doc/attempt-regrades.md
- feat(review): students read the published code reviews of their own attempt (GET /attempts/{attemptId}/code-reviews), read only and without drafts; another student gets 404; see docs/app_doc/attempt-code-reviews.md
- feat(rubric): criterios configurables de rubrica (dimension CUSTOM_CRITERIA): catalogo cerrado, presets por nivel, dry-run JSON/YAML con errores por ruta (422), versiones inmutables, criterios de Java con PMD 7 y JavaParser, de JavaScript con tree-sitter, duplicacion con CPD y conteo de texto con proteccion ReDoS; ver docs/app_doc/rubricas-configurables.md
- fix(rubric): una entrega perfecta ya no saca 99.99 cuando un peso renormalizado no divide parejo
- fix(engine): the sandbox retry queue survives an outage of one or two hours. Retries now back off (`min-age` x `retry-backoff-multiplier`, capped by `max-retry-interval`), the defaults changed to `max-retries=11` (was 5) and `max-age=PT3H` (was PT1H), and the queue clock (`queued_at`, V61) restarts on a requeue. Set `retry-backoff-multiplier=1` and `max-retry-interval=PT2M` for the old even spacing
- fix(engine): follow what the Sandbox confirmed about idempotency (el equipo del módulo): the content of the first dispatch of an attempt is pinned before the first `POST` (`sandbox_dispatch_pins`, V62) and repeated in every retry, so a moved tests commit cannot cause a conflict; `409 SANDBOX_IDEMPOTENCY_CONFLICT` closes the correction at once with the new reason `SANDBOX_IDEMPOTENCY_CONFLICT` (counter `engine.correction.idempotency_conflict`) and is not retried; a failed Sandbox run is terminal and never sent again. Attempts dispatched before V62 have no pin
- feat(engine): `POST /attempts/{attemptId}/corrections/{correctionId}/requeue` lets a teacher return an `ERROR` correction with reason `RETRY_EXHAUSTED` and **no Sandbox run** to `PARTIAL`; idempotent, `409 correction-not-requeueable` for any other state and `409 correction-not-requeueable-run-failed` when the correction already has a Sandbox run (the Sandbox returns the same final run for the same content and never runs it again); counters `engine.correction.given_up` and `engine.correction.requeued`; see docs/app_doc/engine.md

- Resolve base templates by language while preserving the Java fallback.
- Deliver configured and mock Node stacks by language, pinned by digest, with fail-closed validation.
- Align JavaScript default sources with src/index.js; cover Vitest evidence and pairing stack snapshots.
- Publish the private JavaScript base template with Vitest 5.0.3 and document deployment settings.

## Unreleased

- feat(rubric): select the grading evaluator explicitly per challenge and pin it on each
  attempt (V69), so configuring a rubric never activates AI and later edits never reselect
  an existing attempt. Add the three-condition activation rule and a fail-closed course
  permission port; no model is invoked.

- feat(rubric): freeze requirement text and language with the delivery (V70) and build the
  grading input only from pinned evaluator/rubric, frozen commit, bounded source reader and
  trusted execution facts. Missing provenance fails closed instead of using current authoring.
- feat(workspace): add teacher local Git with per-device revocable, hash-only credentials,
  one shared one-use bootstrap and a configurable 180-day credential lifetime. The API returns
  two readable, fully inline commands generated from the same bootstrap: Windows PowerShell
  (`irm`) and POSIX `bash` (`curl`), with no Base64; the exchange also answers a bearer-only
  `text/plain` variant for the bash command. Git and Git Credential Manager stay explicit
  preinstalled prerequisites (GCM is not bundled on every OS). Teacher pushes and web template
  saves share a durable version journal and concurrency guard; Gateway/UI integration and real
  Windows/macOS/Linux + GCM validation remain external gates. See docs/app_doc/teacher-git-local.md.
- fix(workspace): certify repository-backed statement edits through immutable content readback and
  publish their text only while the accepted commit is still current, preventing a delayed edit
  from rewinding a newer template version.

- fix(workspace): preserve a student's missing Git account as a typed `422`
  `PRACTICAL_STUDENT_GIT_NOT_CONFIGURED` (`params.provider`, `errors: []`) and keep an
  unavailable Users identity as `503 SERVICE_UNAVAILABLE` (`dependency=identity`). The
  course Git configuration is resolved before the student identity, so `POST /attempts`
  no longer turns either case into an opaque 500 and still inserts no row and dispatches
  no provisioning.

- feat(rubric): expose published evaluator grades and feedback through authorized correction
  latest/detail/summary reads, including LLM-only publications and payload-erased attempts.
  Preserve historical internal technical results, draft privacy and separate grade scales;
  add bounded snake_case summary projections without activating inference or changing Motor events.

- fix(db): preserve TypeScript at V55, move review marks to V56 and JavaScript to V57,
  reject duplicate migration names early, and cover fresh, V55 and reconciled legacy PostgreSQL histories.

- feat(workspace): verify a GitHub App installation for Courses with this service's own
  App credentials, accepting only an organization installation and returning the canonical
  `installation_id`, `organization` and `target_type` without minting a token or persisting
  anything. The new internal endpoint requires `ROLE_MS` plus the offered
  `practical-challenge.github.installation.verify` scope and answers a dedicated lowercase
  problem schema; Gateway allowlisting, service-client provisioning, the Courses caller and
  an end-to-end round trip remain pending with their owners.

- feat(rubric): add configurable 30-day private inference payload retention after
  definitive correction, with review/appeal holds and daily bounded database-only
  cleanup. V67 preserves audit tombstones and leaves academic corrections and original
  repositories untouched; the new feedback publisher joins finality transactionally,
  while production routing and broader review/appeal lifecycle integration remain pending.

- feat(rubric): add the V66 private inference ledger after checking refreshed develop
  and all open PR migrations. Persist immutable inputs and exact prompts, bind completed
  submission executions, fence concurrent dispatch claims and retain uncertain or late
  outcomes without automatic reinvocation. Add conservative interrupted-dispatch recovery,
  cancellation and migration/concurrency tests; no real inference calls are activated.

- feat(rubric): render the pinned Practical grading prompt with fixed platform policy,
  escaped submission data and a local criterion-only response schema. Parse complete
  model output strictly, reject duplicate/extra fields and mismatched transport identity,
  and sanitize parse errors before backend arithmetic. Real model transport, semantic
  feedback safety and publication remain pending.

- feat(rubric): prepare immutable local inference inputs bound to original rubric,
  submission and sandbox identities. Add versioned content fingerprints, an inference-only
  port with distinct unknown/non-dispatched outcomes, and response correlation before
  backend score calculation. Preserve synthetic timeout facts without exposing protected
  test text. Durable coordination, real transport and safe publication remain pending.

- feat(rubric): add local immutable evaluator selection and dispatch policies, separating
  repository grading from environment mode. Distinguish unavailable AI permission from
  disabled AI, preserve teacher precedence and forbid internal fallback for existing
  LLM-mode attempts. Production mode persistence and permission integration remain pending.

- feat(rubric): add immutable custom LLM grading rubric content, exact percentage validation,
  separate private teacher instruction sections, version metadata and an editable default
  template, with focused tests. Model integration remains pending and existing grading
  behavior is unchanged; configuration persistence is documented separately below.

- feat(rubric): validate model criterion coverage and integer scores, compute grades
  from pinned rubric weights with final-only decimal rounding, and add pre-inference
  decisions that preserve teacher authority and distinguish student compilation failure
  from infrastructure errors. These components are not yet wired into submission handling.

- feat(rubric): persist immutable LLM rubric versions and capture selected content in
  the repository attempt insertion transaction, before asynchronous provisioning. Add
  compatible migration V64 with challenge-scoped version uniqueness and ownership foreign
  keys; preserve null selections on existing/unconfigured attempts and keep internal
  grading unchanged. Cover migration, authoring, snapshot reads and concurrent edits/starts.

- feat(rubric): expose creator-only LLM rubric authoring and editable default content,
  with separate authenticated criteria reads for current challenges and pinned attempts.
  Use explicit snake_case DTOs that cannot include private instructions in student
  responses; keep unconfigured reads side-effect free and preserve existing grading mode.

- fix(workspace): a JavaScript or TypeScript challenge still provisioning serves the snapshot of its own
  language to the professor instead of the Java one.

- fix(rubric): a challenge of a language without analyzer reads its own correctness-only preset
  (`javascript-correctness`, new `V56`) instead of failing against the Java default, and such languages
  weigh correctness alone; the Node runner now refuses a report that leaves an instructor suite out.

- feat(engine): add an opt-in non-production Node/Vitest local runner with bounded execution,
  sanitized environment, secure JUnit mapping and language routing; preserve the Java runner.

- fix(review): use English review-mark enums across persistence and HTTP; document V55,
  evidence previews and student visibility; add PostgreSQL transaction/concurrency tests
  and HTTP authorization coverage. Coordinate the frontend enum migration before deployment.

- feat(challenges): enable the `ARCHITECTURE_AND_MICROSERVICES_MODELING` challenge type on the workspace
  flow. It is Java-only (`ChallengeLanguagePolicy`) and graded from the JUnit XML of hidden ArchUnit rules run by
  Sandbox, whose `java21-junit` image already ships ArchUnit. Documented in
  `docs/app_doc/architecture-modeling.md`.

- fix(llm): serve student AI-use evaluations from accepted, persisted score events instead of
  an authenticated LLM HTTP request; preserve ownership, original scores and justifications,
  and leave unavailable rubric weights and teacher-adjusted totals unset.

- fix(db): move the TypeScript rubric preset to V55 after provisioning V53/V54 and
  cover PostgreSQL upgrades from V54; assert language and rubric fields in exported OpenAPI.

- fix(workspace): the manual provisioning retry spends its rate-limit budget only when its
  conditional `FAILED -> PROVISIONING` update wins. A concurrent retry that loses the race now
  answers `409 challenge-not-failed` without consuming the winner's budget: the limiter reserves
  the retry before the conditional update and gives it back when that update loses, so the winner
  stays charged. Scoped `docs/app_doc/challenge-provisioning.md` updated.

- feat(llm): expose a student-owned, read-only AI-use evaluation with original
  criterion scores and explanations; proxy LLM through the Gateway with a scoped
  service token, validate response identity, and exclude evaluator internals.

- fix(assessment): the exchange rate limit counts only FAILED exchanges, 30 a minute per source by
  default (was every exchange, 10 a minute). Every request is still counted on arrival, so parallel
  guesses cannot slip past it, and a successful exchange is given back (`SourceRateLimiter.release`,
  in memory and in `assessment_rate_limit_hits`). A lab behind NAT, where every student reaches the
  gateway from one public address, no longer runs out of exchanges at the start of an exam; the
  shared count of S3-HU16 made that case strict across replicas. `ASSESSMENT_EXCHANGE_MAX_REQUESTS`
  keeps its name and now means failed exchanges.
- fix(security): only the device of the attempt's current session may submit (S3-HU16, gap G1 of
  `docs/app_doc/assessment-session-guarantees.md`). The assessment JWT names only the attempt, so a
  device a new pairing replaced could still freeze the attempt while its token lived (up to 30 min).
  `POST /assessment/attempts/{id}/submit` now takes `{session_id, signed_at, signature}`, the paired
  device's Ed25519 signature over `"tpi-assessment-submit\n" + session_id + "\n" + signed_at`
  (±2 min), checked by `SubmitSignatureVerifier` before anything is resolved or frozen: another session
  answers `session-revoked` with its reason, a stale or foreign signature `signature-invalid`.
  Changing device stays possible and recorded. **Breaking for the desktop app**: deploy with the
  desktop build that signs the submit. Also documents the session guarantees matrix (T01).
- feat: share the hot-path session state across replicas (S3-HU16). The device proof challenges of
  assessment Git move to `assessment_signature_challenges` and the exchange rate limit per source to
  `assessment_rate_limit_hits` (V51), so a challenge issued by one instance is consumed by any other
  (consume-once is one `DELETE ... RETURNING`) and N replicas count the requests of a source together
  (advisory lock per bucket and key) instead of allowing 10×N. Selected by
  `app.assessment.shared-state.enabled`, which follows `spring.flyway.enabled`; the dev profile on H2
  keeps the in-memory adapters. The ingestion rate limit stays per instance on purpose. Sticky routing
  and the gateway ask for a shared exchange limit are no longer needed.
- test: use persisted retry timestamps in Motor outbox integration tests to avoid
  intermittent failures from database timestamp rounding; check the eligibility boundary.
- fix: accept T07 OpenAPI 3.20.0 tutor responses with `origin: rules`, preserving
  completed answers, teacher evidence metadata and durable replay.

- feat: forward the optional `Accept-Language` header from tutor messages to LLM
  Service unchanged. Omit absent or blank values so LLM keeps its Spanish default;
  preserve the JSON body and idempotency key.

- fix: accept evaluator-compatible Unicode, digit-leading and underscore-leading modular
  dimension keys; require the five institutional dimensions for `DEFAULT_INSTITUTIONAL`
  and reject justifications outside the received dimensions. Refresh the LLM AsyncAPI
  snapshot to v9.8.0 and document the producer compatibility rule.

- feat: treat an attempt without a deadline as unlimited (Motor HU39). `POST /attempts` already
  accepted an absent `deadline`; now the assessment session pairs and works without one: the
  deadline port answers empty instead of failing the pairing with `503`, `attempt_deadline`
  travels as `null`, the assessment token is capped by its TTL alone, the deadline freeze never
  selects it and the close reports it open until a submit. A renewed session with no fixed cap
  renews against the token lifetime (`assessment_sessions.total_deadline_at` becomes nullable,
  V50). `docs/app_doc/assessment-session.md` updated.

- fix: make every Motor event (`PRACTICAL_CONTENT_PERSISTED`, `ATTEMPT_FINALIZED` and `CHALLENGE_CORRECTED`)
  survive a broker outage or a crash after the commit. All three now join the business transaction as rows of
  one `platform_event_outbox` (V48 renames `correction_event_outbox`; corrections already worked this way) and a
  single dispatcher ships the stored body verbatim as plain JSON text with `StringSerializer` — no Java type
  headers, per `contratos-kafka` §2/§6. The in-memory `afterCommit` publish with bounded retries is gone: with
  the bus disabled the three events wait in the outbox until it is re-enabled. `docs/app_doc/engine.md` updated.

- fix: restrict `GET /attempts/{id}` to the student who owns the attempt, an assigned teacher of its
  course, or another microservice, and scope `GET /attempts` so a student-only caller lists only their
  own attempts. Both reads now go through one shared `AttemptReadAccessPolicy`, so the rule the
  correction read and the evaluation already applied lives in a single place instead of a copy per
  endpoint. A student who asks for a foreign attempt gets `403` (`access-denied`), the answer the
  issue asked for on this endpoint; an unknown id keeps answering `404`. A professor who is not an
  assigned teacher of the attempt's course gets the same `403`, and an unreachable course source stays
  a retryable `503` (`teaching-membership-unavailable`). The content references remain creator-only,
  and the detail is marked `Cache-Control: no-store` because its answer now depends on the caller.
  `docs/app_doc/access-control.md` updated.

- feat: support validated comma-separated evidence event types intersected with exact UTC/source
  predicates before keyset pagination; retain unfiltered reads and distinct registration envelopes.
  Regression sources and the read contract are updated; verification and local deployment remain pending.
- feat: add inline practical challenges solved in the browser: bug hunting (locate the exact bug
  ranges, all or nothing) and code completion, where the professor chooses per challenge whether the
  student picks options or writes each blank (graded ignoring extra whitespace, case sensitive, with
  optional accepted alternatives). Their template needs a README, the
  source and `tests/answer-key.yml` instead of Maven and hidden tests; attempts store the answer
  (autosave, submit, deadline closure with the last autosave), are graded by rules and announce the
  quality to Motor through `CHALLENGE_CORRECTED`. Types without a flow are rejected at creation before
  any repository is created. No AI correction in this version.

- feat: expose a stable `code` and `params` on `feedback_items` for the stage-1 feedback messages
  (`PRACTICAL_FEEDBACK_*`), derived on read from `message_key`/`message_args` (no migration, nothing new
  stored, old rows get a code too), and publish every `PracticalErrorCode` as the OpenAPI `enum` of the
  `code` fields. `docs/app_doc/error-contract.md` and `student-feedback-contract.md` updated.
- feat: extend the common error contract (`code`, `params`, `errors`) to the evidence, assessment session, Git
  proxy, ingestion, tutor and submission-read answers, add a global advice and a JSON `/error` controller, and stop
  echoing internal messages (tutor invalid argument, unexpected errors, route and method failures). Every `type`
  slug, HTTP status, header and legacy member (`retry_after_seconds`, `revocation_reason`, `last_accepted_*`,
  `last_receipt_hash`) is unchanged. `docs/app_doc/error-contract.md` updated.
- feat: add the common error contract (`code`, `params`, `errors`, `title`, `instance`) to the challenge, engine,
  Git workspace, reference-solution and security 401/403 answers, keeping `type` and every legacy member; the
  unexpected-error 500 no longer echoes the internal message. `docs/app_doc/error-contract.md` added.
- feat: add the isolated Sokoban "code gates" challenge type (`SOKOBAN_CODE_GATES`): level authoring for the creator
  professor and a server-authoritative game for students, with a heuristic pattern corrector, informative score and
  Flyway migration `V45`. It does not use Sandbox, Motor or any LLM. `docs/app_doc/sokoban-code-gates.md` added.
- feat: add authorized, audited and bounded attempt telemetry with additive V44 read-action support.
- feat: add bounded assessment ingestion and session population metrics without changing event payloads.
- chore: disable production SQL printing without changing pool or schema settings.

- fix: give up a sandbox run that failed inside the sandbox (`INTERNAL_ERROR` / `INFRA_ERROR`) at once, as an
  environment failure with `ENVIRONMENT_UNEXPECTED_EXIT` and its terminal event to Motor, instead of reading the
  dead run on every sweep until `max-age` and storing it as retry exhaustion. `docs/app_doc` updated.

- fix: bound the deadline dispatch retry with `app.assessment.deadline-freeze.max-dispatch-age` (`PT1H`) instead of
  retrying every 30 s for as long as the instance lives, and keep the intent of an attempt whose Git workspace is
  not configured so that configuring it later recovers the attempt; only a solution the engine rejects as invalid
  clears it. The dispatch log and the `deadline-dispatch-*` counters now name what each outcome was.
  `docs/app_doc` updated.
- feat: expose exact evaluation presets and idempotent challenge-owned custom rubrics,
  pin immutable rubric versions per attempt, and preserve zero-weight evidence and localized feedback.
  Document the Practical authoring contract for the subsequent frontend integration.

- fix: align feedback tests with the Sandbox result contract, preserve stored messages when
  localization arguments are incomplete, and document current-catalog rendering without regrading.
- fix: bound frozen-submission review to 4 MiB of cumulative UTF-8 content, distinguish permanent
  errors from provider outages, and prevent caching of private correction and submission reads.
- docs: hide internal query-parameter maps and document review operations and error responses in Swagger.

- feat: expose evidence-based student feedback in Spanish and English at read time,
  correction identity, deterministic summaries and authorized frozen-submission review.
  Weighted correctness is kept separate from observed case counts and Motor's academic score.
  Existing durable delivery is reused; per-correction Motor contract decisions remain external.

- fix: require explicit Sandbox compilation evidence, leave ambiguous results for teacher review,
  and exclude uncalibrated remote performance, including suite timeouts.
- fix: persist CHALLENGE_CORRECTED with the correction and retry delivery after broker failures or restarts,
  preserving event identity and the order of pending corrections per attempt.
- fix: resolve duplicate Git head failure handlers and separate signed Git push
  payload projection from journal persistence to satisfy PMD (issue #166).

- feat: queue AI evaluation announcements and accepted T07 results for durable
  delivery to Motor through Gateway; order final technical notifications after
  announcement acknowledgement, with stable identities and safe retry diagnostics.

- fix: accept extensible T07 incident reasons as a safe local unclassified value,
  preserving tutor answers and replay without retaining unknown diagnostics.

- feat: retain optional T07 response origin and incident reason for authorized
  teacher evidence and durable replay (task #6408), without exposing them to students.
- test: prepare tutor sprint acceptance for trusted reference privacy, controlled
  Gateway calls, concurrent replay and terminal failure/quota evidence.

- fix: tutor calls lock their interaction rather than the attempt while waiting for the
  provider (task #7670). Saves and submission can finish during the call; valid late
  answers cannot change a closed transcript. Recovery uses the same interaction-first
  lock order. No schema or wire contract changes.

- docs: reconcile tutor evidence authorization with the merged Courses contract
  and add a disposable real-service verification of task #6407, with explicit
  fixture and deployment limits.

- fix: round the requested assessment token expiry down to a whole second in the exchange and the
  renewal; Users signs it as the JWT `exp` and answered 400 to the sub-second instants of the system
  clock, so with the real Users every pairing and renewal failed (task #6534); `docs/app_doc` updated.

- fix: Motor authoring context and complete-payload verification now share an authenticated
  Gateway client instead of connecting directly to Motor with identity headers. Service tokens
  use the Motor audience and the registered `challenges.catalog.read` scope, preserve request ids,
  and refresh once after a rejected GET token. Production enables HTTP authoring by default;
  local/demo keeps noop. The Practical service client needs the Motor scope grant before deployment.

- fix: the installation token request sends the bare repository name (`repositories: ["repo"]`) instead of
  `owner/repo`, which GitHub rejects with 422 and made the Git proxy answer 502 on every real clone and push.
  `GitHubInstallationTokenProvider` is the single place that builds the field, so the Smart HTTP egress
  token, the push comparison adapter and `POST /workspace/github/installation-tokens` are all fixed.

- fix: `template/sync` ignores `deleted_paths` entries that do not exist in the repository instead of
  letting GitHub answer 422 (surfaced as 500). Each branch's deletions are validated against the tree
  they are removed from: a tests path that exists only on main (a template saved before the branch
  split) is removed from main, never from the tests branch.

- fix: the first attempt no longer fails right after generating the student repository: the head lookup uses
  the same bounded wait and retry (404 and 409) as the template repository, instead of a single read.

- fix: a manual submit now leaves the same durable dispatch intent as the deadline freeze. The freeze
  transaction sets `attempts.dispatch_pending` (only when there is a delivery sha) and
  `SubmitService.dispatchFrozen` clears it only once the engine acknowledged the hand-over (it stored
  the attempt's evaluation, the criterion `DeadlineEvaluationDispatcher` uses), so a submit whose
  dispatch threw is retried by the existing sweep, which does not need `ASSESSMENT_ENABLED`, without
  freezing again or republishing events. The legacy editor route benefits as well.

- fix: the durable dispatch intent is cleared only when the Sandbox acknowledged the hand-over, not when
  a `PARTIAL` correction merely exists. In asynchronous mode the engine stores that correction before
  reaching the Sandbox, so with the Sandbox down the flag used to be cleared and the only recovery was
  `PartialCorrectionSweeper` (max-retries, then give-up as `ERROR`). Now `dispatch_pending` stays set
  until the attempt has a final correction or a `PARTIAL` one with a Sandbox run id
  (`EngineCorrectionJpaRepository.existsAcknowledgedEvaluation`), in `SubmitService.dispatchFrozen` and
  `DeadlineEvaluationDispatcher` alike. The retry completes the stored correction in place
  (`PartialCorrectionRedispatcher`: same correction, run id recorded, attempt id as the idempotency
  key), never storing a second correction, freezing again or republishing events, and never sending an
  acknowledged attempt again. A solution the engine rejects as invalid (engine caps of 50 files and
  256 KiB) can never succeed, so its intent is cleared with a logged reason
  (`job=deadline-dispatch-invalid`) instead of being retried forever. `PartialCorrectionSweeper` keeps
  its own bounds (max-retries, then give-up; max-age) as a second safety net.

- fix: read the real Sandbox result. For executions created from repository references Sandbox
  answers `GET /api/sandbox/executions/{id}` with `{execution_id, status, score, suites[], tests[]}` and
  no `result`, so the `v1` reader (`result.exit_code`) rejected every completed run and parked it in the
  dead letter topic. A new `grading-job` result schema, now the default (`app.engine.sandbox-client.result-schema`,
  `v1` / `v2` stay available), maps the real answer: per-test states, timed-out / out-of-memory / errored
  suites, a code that did not compile (no suites and no tests) and `INTERNAL_ERROR` as not graded. The
  listener and the partial-correction sweeper share it. An unknown `result-schema` value is rejected
  while the properties bind, so a typo fails the startup instead of silently reading the grading-job
  shape. The `EXECUTION_COMPLETED` fields we read are
  confirmed against the Sandbox event schema, and the listener topic fallback is `sandbox.events`.
  Fixtures are copied from the Sandbox contract; see `docs/app_doc/engine.md`.

- feat: protect tutor evaluation publication with pilot limits (200 turns,
  4000 Unicode code points per turn, 512 KiB per complete UTF-8 event) and retain
  empty/unusable evidence until T07 no-evidence handling is verified (US #394,
  tasks #2013/#2015). Held outbox rows preserve evidence and event identity without
  blocking submission or spending Kafka retries. Bounded locked reviews also
  protect old pending events and release eligible held rows without replacement.
  `LLM_NOT_EVALUATED_READY` defaults off; private tests and teacher solutions remain
  outside evaluator evidence. No new table, migration or peer-repository changes.

- feat: consume the agreed terminal evaluator results without inventing grades
  (US #394, tasks #2014/#2015). `SCORE_NOT_EVALUATED` stores `NOT_EVALUATED`, and
  exhausted retries store `ERROR`, both with a null score. Validate institutional
  rubric kind, optional dimension justifications and retry counts. Migration V34
  adds audit dispositions to the existing corrections table; attempt locking and
  the effective projection prevent duplicates, pending regressions and silent
  terminal replacement. Unknown/corrected events remain outside scope; T07's
  unpublished no-chat event is verified with explicit fixtures, not a live service.

- feat: recover missing `ATTEMPT_CLOSED` requests in bounded startup/periodic scans
  (US #394, tasks #2013/#2015). Each recovery locks the original attempt and commits
  independently, preserving the stored closure cutoff without re-finalizing the delivery.
  Existing pending, published and exhausted events are never replaced. Migration V33
  enforces one closure event per attempt and indexes discovery; recovery defaults off
  (`LLM_OUTBOX_RECOVERY_ENABLED`). Legacy pairs crossing the cutoff are excluded together,
  and inconsistent transcripts remain pending reconciliation.

- feat: prepare an immutable, outcome-aware tutor evaluation snapshot at attempt closure
  (US #394, tasks #2013/#2015). The opt-in Kafka payload adds trusted challenge/conversation
  references and ordered interaction metadata, includes failed questions without synthetic tutor
  answers, and excludes evidence after the freeze cutoff. Existing wire behavior remains the
  default until T07 confirms outcome-aware evaluation; legacy projection mismatches require
  reconciliation before activation. No new table or LLM repository changes.

- fix: teacher-facing reads of the correction and the evaluation now require an active teaching assignment in the course cohort retained by the attempt (shared `TeachingCourseAccessPolicy`, the same course check the evidence read model uses). A professor who is not an assigned teacher of that course gets `403 access-denied` instead of reading or evaluating any attempt, and the professor Git pre-flight (`GET /workspace/git/status`) now only checks a course the caller teaches (the course id is its cohort; with no id it checks the configured workspace, and a legacy id that cannot identify a cohort is denied). Students, service callers and the request of a missing attempt are unchanged (story #6341, TML-021).
- fix: review follow-up of the course-scoped teacher reads (story #6341): the professor Git pre-flight without a course id only runs when the dev-only `app.git.allow-unscoped-preflight` enables the local setup verification (outside it, `403`), a UUID course id is normalized before confirming the membership, denials are logged with the caller and the attempt/course, and an unreachable course source (T02) answers a retryable `503 teaching-membership-unavailable` instead of `403`.
- feat: the desktop app can register a finished run it observed through `POST {private-path}/assessment/sessions/{sessionId}/runs` (gateway-validated session token, `INGEST` scope); the server stores its own `RUN_FINISHED` fact (source `RUN_OBSERVER`, idempotent per `runId`), and a new corroboration rule `RUN_OBSERVED_MATCH` labels the client's `RUN_STARTED`/`RUN_FINISHED` declarations as `CORROBORATED` when the server holds the registration of the same run of the session (TML-003, story #6417, task #7671). The server observes the registration, not the execution: the registration backs the match as a reference and is read out of the evidence panel, so a run is never listed twice. The desktop side still has to call the route and relay its run events.
- fix: the `IMAGE_DIGEST_MISMATCH` flag (TML-016) now also considers the toolchain digest declared by `RUN_STARTED`/`RUN_FINISHED` events and flags it once per run, anchored at the finished event; before, only `ENV_REPORTED` toolchain digests were compared (story #6421, task #7672).

- fix: the Sandbox dispatch no longer fails with `LazyInitializationException` when reading the course id of the attempt's challenge outside a transaction; the dispatcher loads the attempt with its challenge (`findByIdWithChallenge`) and an unexpected dispatch failure is now logged at error level, so a correction no longer stays `PARTIAL_PENDING` with Sandbox never called.
- fix: the Motor authoring context read and verification now send `X-Service-Id` (`app.client-id`, default `practical-challenge-service`), which Motor's gateway identity filter requires (it answered 401 and the hand-off creation returned 503); `MOTOR_BASE_URL` must include `/api/engine-challenge` (documented in `application.yml`, a startup warning flags a base URL without it).
- feat: durable Sandbox dispatch intent for the deadline freeze (SES-015, GIT-014). The freeze
  transaction sets `attempts.dispatch_pending` (migration V31) when there is a delivery to evaluate;
  it is cleared only once the evaluation is acknowledged (the engine stored its correction, or one
  already exists). `DeadlineFreezeSweeper` retries every frozen attempt that still has the flag, in
  the same bounded batches under the same lock, re-reading the tree at `submitted_sha` through
  `DeadlineEvaluationDispatcher`; a retry never freezes again nor republishes `ATTEMPT_FINALIZED` /
  `ATTEMPT_FROZEN`, and a failing one is counted (`job=deadline-dispatch-retry`) without blocking
  others. Still out of scope: the manual submit route of #122 dispatches directly, and there is no
  Kafka event outbox, backoff or dead-letter handling.

- feat: deadline freeze job (SES-015, SES-016). `DeadlineFreezeSweeper` freezes the attempts whose
  deadline passed without a submit: the head of `main` read from the provider is frozen as
  `submitted_sha` (no delivery only when the provider confirms there is no commit; an unreadable provider leaves the
  attempt open and retried, the cached `head_sha` is never used),
  `ATTEMPT_FINALIZED` is published exactly once through the shared freeze transition, and
  `ATTEMPT_FROZEN(AUTO_DEADLINE)` is appended to the session stream. It runs under a PostgreSQL advisory
  lock, catches up at startup in bounded batches and an attempt that fails never blocks the others; an
  attempt it froze closes as `EXPIRED` at the deadline instead of `SUBMIT`. New settings
  `app.assessment.deadline-freeze.*` (the job is on by default and independent of
  `app.assessment.enabled`, SES-012; only `deadline-freeze.enabled=false` disables it), migration V30; `docs/app_doc` updated. The Sandbox dispatch of the
  freeze is made durable by the entry above.
  A submit that arrives after the deadline freeze answers with `mode=AUTO_DEADLINE` (CON-208).

- feat: issue attempt-scoped assessment JWTs through Users and require gateway-validated attempt identity and scopes on private batch, Git, tutor, dev-ping and submit routes; public refresh/logout are device-signed and early freeze requests best-effort token revocation. The private transport must not be enabled until the assessment principal support is deployed in the gateway.
- feat: challenge authoring now uses real professor JUnit test sources (.java under tests/) instead of generated JSON cases; the engine compiles and runs them directly (local runner via the JUnit ConsoleLauncher; sandbox via the test files), dropping JSON case generation and tests/generated; test sources placed outside tests/ are rejected with 400 (MisplacedTestSourceException).
- fix: accept Motor's attempt-creation body without `course_cohort_id`; the attempt cohort is derived from `course_id` when `course_cohort_id` is absent, an explicit cohort still wins, a request with neither a cohort nor a UUID `course_id` is rejected with 400 before any side effect, and the provisioning status echoes the requested course when the challenge has none.
- fix: mock M4 delivers a real Maven toolchain image pinned by digest
  (`maven:3.9-eclipse-temurin-21`, the same as the desktop example stack) instead of an invented
  placeholder digest, so the desktop app can pull it and prepare the attempt in a local demo
  (task #6532); `docs/app_doc` updated.
- feat: expose a read-only GitHub App installation token for one repository of the configured
  organization (sandbox repo+sha alignment): `POST /workspace/github/installation-tokens` mints a
  `contents:read` token scoped to a single repository for service callers, without sharing the app
  private key; `docs/app_doc` updated.
- feat: add the desktop submit route `POST /assessment/attempts/{attemptId}/submit` (CON-208),
  authenticated by gateway-propagated attempt identity and the `assessment.submit` scope and no body. The server resolves the
  live head of `main` (never a client sha), freezes through the shared `AttemptFreezeService`
  (`ATTEMPT_FINALIZED` published once), appends `ATTEMPT_FROZEN` and hands the files of that sha to the
  Sandbox through the existing path (interim; `{repo, sha}` pending Sandbox support). Idempotent: a repeat
  returns the stored freeze with `already_frozen=true`. New slugs `submission-head-unavailable` and
  `submission-too-large`; `docs/app_doc` and Swagger updated.

- test: validate the authorized desktop tutor flow through the production HTTP client,
  including first question, conversation continuity, replay and attempt closure (task #6400).

- feat: provision an isolated <challenge>-<legajo>-<attempt> repository per attempt on `main`, with Users-sourced immutable legajo and verified Git-author snapshots; add forward migrations V26/V27.
- fix: keep pairing exchange anonymous at the gateway; the one-time code is its credential and device proof is checked against the registered public key. Explicit Git routes accept Bearer and reject Basic or ambiguous credentials.
- feat: add gateway-backed Courses cohort Git configuration with bounded fresh/stale cache policy; live activation remains pending owner confirmation.
- docs: align Git v2 routes, identity, migrations, single-instance challenge limits, snake_case policy, and regenerated Swagger security/headers.
- fix: JWKS refresh status and logs retain only a safe failure category, not remote exception details.

- feat: confirm the professor's teaching assignment against the course service before any evidence
  read (TML-021, issue #76): a service-token call to the agreed T02 operation, fail-closed on every
  answer that is not a validated active teaching membership, no caching, and the professor identity
  gate stays as the only reader role; `docs/app_doc` updated.

- feat: generate and commit the runnable JUnit suite when the challenge content is published, under
  `tests/generated/GeneratedChallengeTests.java`, so a pinned template commit fixes exactly the
  suite an attempt runs and the case files never reach the runner workspace (sandbox repo+sha
  alignment); `docs/app_doc` updated.

- feat: raise `PASTE_BURST_VS_AI` (TML-013) at read time when a large paste follows a completed
  AI response in the same session within the configured window and reaches the similarity
  threshold (P13); one response explains at most one paste and the flag only links facts for
  review. New configurable thresholds `paste-ai-window`, `paste-ai-similarity` and
  `paste-min-tokens`; `docs/app_doc` updated.

- feat: record every assessment tutor exchange as attested AI events in the session SERVER
  stream (CON-106): `AI_REQUEST` before the upstream call, fail-closed, and a single
  `AI_RESPONSE`/`AI_REJECTED` outcome after it, with source `AI_PROXY`; legacy requests
  without an assessment session record nothing (AIP-004, AIP-005, US #6405);
  `docs/app_doc` updated.

- feat: real batch ingestion feeds the gap module behind `app.assessment.gap.accept-sequence-gaps`
  (default `false`, behavior unchanged when off). A batch that jumps ahead of the stored `seq` is
  accepted and recorded as an `UNEXPLAINED` `SEQ_GAP`; a batch that falls entirely inside an open gap
  is stored append-only and reconciled against all the events stored in the gap, so a fill spread over
  several batches ends `RECOVERED` (`PARTIAL` / `REJECTED_ALTERED` otherwise), without moving the session
  head backward and with the receipt `next_expected_seq` set to the head + 1; `GAP_VERDICT` events are projected to the SERVER stream (ING-006,
  CON-108; Taiga #6326, #6327, #6328).
- feat: project accepted Git refs from the durable outbox into the append-only SERVER evidence
  stream after complete receive-pack command/report-status verification and GitHub Compare
  enrichment. Per-file deltas now corroborate edits without cross-file aggregate false matches;
  silent pushes, unexplained diff lines and unexplained tree-hash changes produce review-only
  evidence flags with independent configurable windows. Outbox recovery also retries `head_sha`
  reconciliation before delivery (tasks #6419, #6573).
- fix: allow `TUTOR_INTERACTIONS` in the immutable evidence access audit and cover both summary and
  tutor audit actions through the complete PostgreSQL migration chain.
- test: prove on PostgreSQL that a batch accepted by `AssessmentBatchIngestionService` brings an OFFLINE
  session back ONLINE and advances `last_signal_at`, and that a rejected batch leaves both untouched
  (US #6325, task #6326).
- test: add a Practical-owned Gateway/Identity laboratory with an LLM contract double covering all
  modalities, optional references, privacy, safe failures and replay without new LLM calls.

- fix: classify invalid bound tutor references as server-owned failures, retain safe
  durable replay and return generic typed 500 Problem Details without exposing private causes.

- feat: supply the attempt-bound private teacher reference as LLM `expected_solution`
  only in transit; preserve replay and optional references, and redact upstream error diagnostics (task #6568).

- feat: verify attempt provisioning and atomically bind its template facts and
  optional compatible private reference; preserve fixed versions and leave legacy attempts unverified (task #6568).

- feat: add creator-only private reference solution authoring with immutable revisions,
  challenge snapshot checks and bounded UTF-8 content; optional and not yet sent to LLM (task #6568).
- feat: resolve attempt closes from the stored attempt state (`AttemptCloseAdapter`). A submitted
  attempt closes as `SUBMIT` at its stored submission instant, cutting Git and AI at once; an
  attempt without a submission asks the T03 deadline port and closes as `EXPIRED` once the
  deadline passes, failing closed while T03 is missing. The dev mock M8 stays for the dev
  profile and the write side (freeze and deadline job) is HU-25/HU-26.
- feat: raise `IMAGE_DIGEST_MISMATCH` (TML-016) at read time from the CON-400 stack snapshot
  persisted when the session paired. A toolchain digest reported by an `ENV_REPORTED` event
  outside the session allowlist is flagged for review; the IDE image is never compared, a
  session without a snapshot raises nothing, and the CON-205 stack response is unchanged
  (Taiga #6575).
- feat: accepted assessment telemetry batches refresh the session connection state with the
  server clock, so an `OFFLINE` session returns `ONLINE`; a rejected batch never signals
  (SES-008, ING-010/ING-012, Taiga #6322).
- chore: the startup warning no longer lists M7, since accepted batches already refresh the
  connection; `dev/heartbeat` stays only as an H2 dev helper (el equipo del módulo-HU-05 T-014).
- feat: the pairing-codes answer carries `desktop_image_ref`, the pinned image of the desktop app
  (`app.assessment.desktop.image-ref`), so the web can build the `docker run` of container mode with
  the code; a tag or a malformed reference stops the service at startup (el equipo del módulo-HU-01, SWF-003);
  `docs/app_doc` updated.

- docs: shared contracts 1.4-draft (raw device key accepted transitionally, `revocation_reason`,
  `retry_after_seconds`, refresh and logout wire shapes), SES open points 3 and 4 closed, new
  `docs/app_doc/assessment-external-asks.md` with every pending ask to Motor, Identity, Platform
  and Course and the mock that stands in, and `swagger.json` now publishes the assessment routes
  with their required `X-Assessment-Contract` header and `X-Assessment-Token` scheme
  (el equipo del módulo-T-006, el equipo del módulo-T-013, P01, P02).

- feat: `POST /attempts` accepts an optional future `deadline` from Motor (T03), stored in
  `attempts.deadline` (V25) and read first by the new `RecordedAttemptDeadlineAdapter`; the mocked
  deadline (M2) only fills in when Motor sent none, and without mocks such an attempt still answers
  503 (el equipo del módulo-HU-01/02/05); `docs/app_doc` updated.

- feat: the session events go to the HU-11 event store: `JdbcSessionEventSink` appends them to the
  SERVER stream of their session through `JdbcServerEventAppender`, the writer they now share with
  `BATCH_REJECTED`; the in-memory mock (M3) stays only for the dev profile on
  H2 (`app.assessment.mock.in-memory-events`) (el equipo del módulo-HU-02/04/05, el equipo del módulo-HU-11); `docs/app_doc` updated.

- feat: every accepted assessment batch records the connection signal of its session, so the
  agent heartbeats keep it online and rejected batches never do; the connection signal is no
  longer mocked (M7) and `dev/heartbeat` stays only as an H2 dev helper (el equipo del módulo-HU-05 T-014,
  el equipo del módulo-HU-09); `docs/app_doc` updated.

- feat: `session-revoked` answers carry `revocation_reason` (`SUPERSEDED`, `LOGOUT`, `ADMIN`) and
  `rate-limited` answers of the pairing code and the exchange carry `retry_after_seconds` next to
  the `Retry-After` header (el equipo del módulo-HU-04 decision E, el equipo del módulo-HU-01); `docs/app_doc` updated.

- feat: the pairing exchange accepts the device key as the SPKI-DER envelope of CON-205 as well
  as the raw 32 bytes that current desktop apps send, normalizing both to the canonical SPKI-DER
  form that is stored, echoed and verified by the Git proxy (el equipo del módulo-HU-02, CON-205);
  `docs/app_doc` updated.

- feat: add internal GitHub attempt/template tree verification for task #6568;
  immutable commit facts are returned without changing attempt creation or binding yet.

- docs: align optional evidence access audit with TML-023, correct the shared-record
  versioning agreement to CON-900, and register timeline confidence explanation/reference
  fields with their consumers in CON-502 and the CON-901 contract changelog (PR #95 review).
- fix: distinguish exact audit-backed evidence erasure markers from client-supplied
  `erased:true` content in the command, PostgreSQL guard and related audit links (PR #97).

- feat: expose bounded tutor request evidence pages under the existing professor
  evidence policy and audit, separately from LLM conversation history (task #6407).
- feat: ADMIN-only single-event sensitive evidence erasure with controlled reasons,
  immutable audit-first SERVER records, exact CON-008 markers and preserved original
  hashes; PostgreSQL guards all other mutations and payload reads link to the audit (US #6345).

- feat: present the confidence of every evidence read without altering the stored event
  (CON-500, TML-002/003). Timeline items and summary counts now carry the read-time
  projection (`ATTESTED`, `CLIENT_REPORTED` or `CORROBORATED`), with explanation and server
  references; `CorroborationPort` ships with a no-op default, so the pending TML-003 rules
  are declared, never faked. US #6417, task #6572.

- feat: gate the append-only evidence access audit behind
  `app.assessment.evidence.audit-enabled` (default `true`). With the audit on, each read
  records actor, action, outcome and time without copying content; with it off, reads keep
  working and write no row (US #6425 CA3, task #6577).

- docs: assessment confidence agreement (origin/label/corroboration correspondence, US
  #6417, task #6418) and the shared-record agreement for `assessment_events` (CON-001/
  CON-003/CON-900/901, US #6329, task #6330).
- test: lock the assessment batch ingestion idempotency on real PostgreSQL: a lost response
  replayed through the ingestion service appends once and returns the same receipt, the
  repetition outcomes (`idempotency-conflict`, replay and `event-id-conflict`) reject without
  duplicating evidence, and concurrent deliveries of one session are serialized so duplicates
  append once and consecutive ranges never break the chain (HU #6317, tasks #6318, #6319,
  #6320, #6541).

- fix: provide scoped PostgreSQL operator recovery for orphaned pending tutor requests,
  retaining safe failure replay and guarding active executions and recent reservations.

- feat: commit tutor questions and trusted context before provider calls, retain every
  response/failure outcome and quota metadata, and replay logical desktop requests
  from the database without duplicate evaluator exchanges (US #6405, task #6411).

- fix: evict idle LRU tutor replay entries without losing in-flight requests, map request-id
  content collisions to 400 Problem Details and generate a key for null internal request keys.

- feat: authenticated desktop assessment tutor messages, bounded session/request replay protection,
  stable LLM idempotency keys, current snake_case LLM wire and quota Retry-After propagation.

- feat: Micrometer counters for the assessment sessions (`assessment.pairing.codes.issued`,
  `assessment.session.events` by type, `assessment.session.sweep.failures` by job), without ids,
  tokens or codes in the tags (el equipo del módulo-E01).

- feat: ingest and persist signed assessment telemetry batches on
  `POST /public/assessment/sessions/{sessionId}/batches`. The session filter authenticates the
  token, the `INGEST` scope and the contract major before the body is decoded; Ed25519
  signatures and the CON-202 hashes are verified; PostgreSQL stores append-only evidence with
  idempotent receipts and a `chain-break` answer that carries the last accepted client and
  receipt heads for resynchronization. The batch, event and receipt HTTP bodies use the
  snake_case wire while the signed JCS members stay camelCase. `docs/app_doc` updated.

- refactor: put the HTTP wire in snake_case (org convention `snake-case-wire-java`): every HTTP
  DTO field declares its wire name with `@JsonProperty`, hand-built Maps (the mocked stack, the
  diagnostics headers, the JWKS status) use snake_case keys, and a guard test pins the names.
  The code stays camelCase, persisted evidence keeps reading old camelCase rows through
  `@JsonAlias`, and the Kafka/Redis/JWT contracts are untouched. `docs/app_doc` updated.

- feat: a student reads the state of the session of their attempt (`GET
  /assessment/attempts/{attemptId}/session-status`): session, connection, deadline, close and the end
  of the grace for pending activity (el equipo del módulo-HU-05).

- feat: after the attempt closes (submit or deadline) Git and AI stop at once, pending activity is
  accepted for the 10-minute grace and then every operation is `session-expired`; a sweeper ends the
  sessions (`SESSION_ENDED`) and a closed attempt gets no pairing code. The close is the mocked port
  `AttemptClosePort` until HU-25 and HU-26 (el equipo del módulo-HU-05).

- feat: a session goes offline after three silent heartbeat intervals and online again with the next
  signal (`SESSION_STATE_CHANGED`), without any penalty and without touching the attempt or its
  deadline; the signal comes from `SessionLivenessService.recordSignal` (dev heartbeat route as mock
  M7 until HU-09) (el equipo del módulo-HU-05).

- feat: an administrator can revoke a session (`POST /assessment/sessions/{id}/revoke`, roles
  from `app.assessment.revoke-roles`, reason of 5 to 500 characters) and the student can log out
  (`POST /public/assessment/sessions/{id}/logout`); a closed session fails on the very next
  request on every scope (el equipo del módulo-HU-04).

- feat: a new pairing replaces the active session of the attempt (the old one is revoked as
  `SUPERSEDED` and linked both ways, its token fails at once), the device change is recorded and
  never blocked, and simultaneous pairings leave exactly one active session; replaces the
  temporary 409 of the exchange (el equipo del módulo-HU-04).

- feat: consent version 2 adds the copy/paste and focus disclosures the desktop app records
  (clipboard only inside the IDE, no keystrokes outside it, secrets redacted); it is the current
  version and version 1 is no longer accepted. The app must read
  `GET /public/assessment/consent/current` and send back the server's `version` and `text_hash`
  (el equipo del módulo-HU-03).

- feat: the consent is a versioned Spanish text with a SHA-256 hash that the app reads
  (`GET /public/assessment/consent/current`) and sends back with the exchange; a missing,
  unknown-version, wrong-hash or future-dated consent answers 422 `consent-required` in plain
  Spanish before the code is consumed, and the accepted version and hash are stored with the
  session (el equipo del módulo-HU-03).

- feat: the desktop app exchanges a pairing code for an assessment session
  (`POST /public/assessment/sessions`, per-source rate limit, device key and consent
  checked before the code is consumed), operates with a hash-only opaque token that a
  filter validates on every request (session, scope, attempt in progress) and renews it
  with a device signature (`token/refresh`, pending P02). Activity record, stack, Git
  remote and consent rules are mocked behind ports (el equipo del módulo-HU-02).

- feat: add the assessment session module: a student gets a one-time pairing code
  (`POST /assessment/attempts/{attemptId}/pairing-codes`) to open an attempt in the
  desktop app, stored only as a peppered HMAC, with a one-live-code-per-attempt rule
  and a conditional consume for the exchange. Eligibility and deadline are mocked
  behind ports until HU-24 and T03 (el equipo del módulo-HU-01).

- feat: make tutor requests explicitly ignore untrusted configuration and protect
  Servicio de LLM / Inteligencia Artificial's pedagogical ownership with HTTP contract tests (US #398, task #2006).

- feat: send modality-derived tutor risk to LLM Service on each interaction and
  remove the global risk configuration (US #398, task #2004).

- feat: derive tutor risk from the practical challenge modality and carry it in
  the tutor message command (US #398, task #2003).

- fix: apply the agreed medium tutor risk to timed hackathons and align the
  contract fixture with T07 pending conflicts, payload collisions and quota-key release.
- fix: keep uncertain tutor results pending for explicit same-key recovery, with
  safe 409 instructions, one logical request event and lifecycle checks (task #6569).

## Unreleased - virtual peer code review

- feat(vpcr): add professor authoring, versioned READY content, structured diff
  preview and immutable attempt pinning for `VIRTUAL_PEER_CODE_REVIEW`.
- feat(vpcr): add student content reads, one-shot submissions, canonical
  idempotency, anchored FILE/PR_MESSAGE comments and persisted comment positions.
- fix(vpcr): report every invalid comment with its index, return a uniform 404
  for unrelated student resources and a structured 400 for non-VPCR authoring.
- fix(vpcr): size D36 identities for the full prefixed hash/fingerprint and
  allow incomplete drafts with partial PR metadata.
- fix(vpcr): return 409 for stale authoring versions, reject blank PR states and
  preserve the original `files[]` index in validation errors.
- fix(vpcr): align canonical submission hashing and comment ranges with the
  contract, and skip the LLM outbox for review attempts.
- fix(vpcr): allow READY VPCR attempts with a pinned version under the
  provisioning constraint, accept incomplete drafts without `content_language`,
  deny authoring writes to read-only teachers and align the OpenAPI contract.
- fix(vpcr): scope optimistic-lock conflicts to the review controllers and keep
  the Java frontend-template check unchanged for other inline types.
- test(vpcr): cover authoring, diff generation, version pinning, replay,
  comment positions, D36 persistence and HTTP security.
- feat(vpcr): the pull-request `number` and `author` are optional. Publication
  assigns a number between 1 and 200 and the default author of the request
  language (`compañero`, `classmate`, `colega`) when the teacher leaves them
  empty. The language comes from the `Accept-Language` header of
  `POST .../review-content/ready` and falls back to `es`. The published values
  are the ones the content hash covers.
- chore(db): `V221` drops the `content_language` and `evaluation_config_ref`
  columns of `vpcr_content_version` and the `ck_vpcr_version_content_language`
  check, because the authoring contract no longer carries them.
- docs(vpcr): remove `content_language` and `evaluation_config_ref` from the authoring contract and the VPCR spec files.
- docs(vpcr): document the authoring, submission and security behavior.
