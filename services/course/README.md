# TPI

This project is part of the 2026 Integrative Practical Work (TPI) for the
Programming IV and Systems Methodology II courses of the University Technician
Degree in Programming at the Universidad Tecnológica Nacional - Facultad
Regional Córdoba.

## Local Setup

### Environment Variables

When running the microservice locally (either via IDE or command line) against the Docker Compose PostgreSQL database, configure the following environment variables:

| Variable | Local Value | Description |
| :--- | :--- | :--- |
| `SPRING_PROFILES_ACTIVE` | `dev` | Active Spring Boot profile (`application-dev.properties`). |
| `POSTGRES_PORT` | `5435` | Host port exposed by Docker Compose for PostgreSQL. |
| `POSTGRES_DB` | `tpi_course` | Database name. |
| `POSTGRES_USER` | `tpi_course` | Database username. |
| `POSTGRES_PASSWORD` | `cambiar-esto` | Database user password. |
| `SPRING_DATASOURCE_URL` | `jdbc:postgresql://localhost:5435/tpi_course` | JDBC connection URL targeting the exposed host port. |

#### IntelliJ IDEA Setup
In your Run/Debug configuration (`Run` > `Edit Configurations...` > `Spring Boot` > `Application`), paste the following into the **Environment variables** field:

```text
POSTGRES_DB=tpi_course;POSTGRES_USER=tpi_course;POSTGRES_PASSWORD=cambiar-esto;POSTGRES_PORT=5435;SPRING_PROFILES_ACTIVE=dev;SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5435/tpi_course
```

#### `.compose/.env` Setup (Docker Compose)
Create or edit `.compose/.env` to configure the database container:

```text
POSTGRES_DB=tpi_course
POSTGRES_USER=tpi_course
POSTGRES_PASSWORD=cambiar-esto
POSTGRES_PORT=5435
SPRING_PROFILES_ACTIVE=dev
SPRING_DATASOURCE_URL=jdbc:postgresql://localhost:5435/tpi_course
```

## Local database

Requirements: Docker with Docker Compose, JDK 21, and Apache Maven to run the backend.

Create the local configuration:

```bash
cp .compose/.env.example .compose/.env
```

Edit `.compose/.env` if different credentials or a port are required. If the
port changes, also update `SPRING_DATASOURCE_URL`. This file is ignored by Git.

Start PostgreSQL and apply pending migrations:

```bash
make db-up
make db-status
make db-logs
```

The `flyway` container exits with status `Exited (0)` after applying migrations.
PostgreSQL retains data in the named `postgres_data` volume.

Start the backend against PostgreSQL:

```bash
make app-up
```

Stop services without deleting data:

```bash
make db-down
```

Fully reset the local database:

```bash
make db-reset
```

`down -v` permanently deletes local data.

Flyway migrations are versioned in:

```text
src/main/resources/db/migration/
```

This folder is production-safe: it only creates and evolves the schema, with no
example data. Example/QA data (a sample course, cohort, professor, and sections
with known UUIDs) lives in a **development-only** Flyway location:

```text
src/main/resources/db/dev-seed/
```

The base `docker-compose.yml` mounts only `db/migration`, so production applies
schema migrations exclusively. The development stack adds the seed location via
`.compose/docker-compose-dev.yml`, and the `make` targets (`db-up`, `db-reset`)
already combine both files:

```bash
docker compose -f .compose/docker-compose.yml -f .compose/docker-compose-dev.yml up -d
```

The seed is a repeatable, idempotent migration (`R__seed_dev_data.sql`), so it
can be re-applied without duplicating rows.
Set `DEV_ORGANIZATION_ID` to the organization created by Users before starting
the development stack. The seed has no organization default, so Flyway fails if
the variable is missing. V71 was edited in place in this change; recreate every
existing Courses database from an empty volume before starting this revision.

## Production configuration

`SPRING_PROFILES_ACTIVE` is mandatory: set it explicitly to `dev` or `prod`.
The base compose file forwards that variable without a default; the development
override sets `dev`, while production must supply `prod` and all required
infrastructure variables. In production Flyway is the separate `flyway` container from
`.compose/docker-compose.yml`; it mounts only `db/migration`, never
`db/dev-seed`.

### Integration stack with Garage

The integration compose includes a local, single-node Garage instance for the
course-content file flow. It provisions the `course-materials` bucket, its
credential and CORS for the Angular development server automatically:

```bash
docker compose -f .compose/docker-compose-integration.yml up --build
```

The course service reaches Garage at `http://garage:3900`; signed upload and
download URLs point to `http://localhost:3900`, which is reachable from the
browser. Start the frontend at `http://localhost:4200` and use the normal file
content endpoints. To remove the stored test files and recreate Garage from
scratch, run `docker compose -f .compose/docker-compose-integration.yml down -v`.

Users runs from the published `registro.example.invalid/aulaquest/tpi-users:2.1.0` image, so
the integration stack does not need a sibling Users checkout.

## OpenAPI code generation

The project uses a contract-first approach. The source contract is located at:

```text
src/main/resources/swagger.yaml
```

OpenAPI Generator automatically creates API interfaces and DTOs in:

```text
ar.edu.utn.frc.tup.p4.controllers
ar.edu.utn.frc.tup.p4.dtos
```

Generate the code with:

```bash
make generate-code
```

Generated interfaces contain Spring MVC and OpenAPI annotations. Among other
things, those annotations define HTTP routes, methods, JSON formats, request
validations, documented responses, and the Bearer security scheme. Therefore,
implementation classes should only use `@Controller`, implement the generated
interface, and delegate business logic to services.

Do not manually modify generated `*Api.java` interfaces or DTOs. Contract
changes must be made in `swagger.yaml` and then regenerated.

### HTTP wire naming (snake_case)

Request and response bodies travel in **snake_case** (`course_base_id`,
`total_elements`, `is_active`). Declare every schema property in `swagger.yaml`
with its snake_case name; the generator keeps the Java fields in camelCase and
emits `@JsonProperty("snake_case")` on each one. `SnakeCaseContractTest` fails
when a multi-word DTO field lacks its snake_case wire name.

Never configure a global Jackson naming strategy or `@JsonNaming`: Kafka event
payloads (`events`) keep their camelCase contract. Also unchanged: enum values,
headers, and path and query parameters (including `sort` values such as
`createdAt`).

JSON documents persisted with camelCase keys keep them in the database, and
`WireKeys` translates them to and from the snake_case wire names at the
boundary, so existing rows need no migration:

- Section settings, through `SectionSettingsMapper`.
- The free-form `settings` of a Course Cohort. The frontend interceptor
  snake_cases its inner keys too (`max_students`, `enrollment_deadline`), so the
  cohort services convert them back before validating them, and
  `CourseCohortMapper` exposes them in snake_case. `CohortSettingsValidator`,
  `CohortEnrollmentRules` and cloning keep reading camelCase keys.
- Course cohort parameters: exposed as `course_cohort_id`, `global_version`,
  `based_on_global_version`, `updated_by`, `updated_at`, `value_type`, and
  `configuration_revision` in `CourseParameterConfigurationResponse` and
  `CourseParameterEffectiveValue`.

### JsonNullable Support (Jackson 3 / Spring Boot 4)

OpenAPI Generator marks optional or nullable update fields (such as `authoring_enabled`
in `UpdateCourseCohortRequest` and `completed_pct` / `condition` in `StudentCohortEnrollment`)
with `org.openapitools.jackson.nullable.JsonNullable`.

Under Spring Boot 4 / Jackson 3 (`tools.jackson.*`), `JsonNullableToolsJacksonModule`
registers standard serializers and deserializers for Jackson 3, ensuring:
- Strict boolean validation on cohort settings (e.g. `authoring_enabled` requires native
  boolean values, rejecting malformed representations).
- Proper unwrapping and null-handling without leaking internal `JsonNullable` metadata.

## Adding one student to the roster

`POST /course-cohorts/{courseCohortId}/student-roster/entries` adds a single
student by email, with the same permissions as the CSV upload. The address is
stored trimmed and lowercased. When the Course Cohort is already ACTIVE the
invitation is sent at once; in a draft it waits for the activation. An email
already in the roster is rejected with 400 and the same message the CSV upload
reports for a duplicate row, so the same mistake reads the same in both channels.

The roster is loaded with the institutional email alone. The request carries no
other field, so the individual add and the CSV cannot end up describing the same
student differently.

The duplicate is checked twice on purpose. The query answers 400 for a caller
that repeats a visible email, while the unique index
`uq_student_roster_active_email` is the real arbiter: two concurrent requests
for the same address both pass the query, and the loser of that race is now
translated into the same 400 instead of surfacing as a constraint violation.

## Course content and file storage (Garage)

A cohort holds academic content: **files**, **links**, **external videos** and **GitHub
repositories**. It can
belong to the cohort itself or to one of its sections. Only teaching staff with write
access (a manager or a professor, not a read-only professor) can publish, confirm or
delete; whoever can see the cohort (its staff and its enrolled students) can read it,
and the content of a section follows the visibility and restrictions of that section.

A file lives in an S3-compatible object storage (Garage); the database keeps only its
metadata and its `object_key`. The browser uploads straight to Garage with a signed
URL, so the file never goes through this service. A link or an external video keeps its
`external_url` (an absolute `http` or `https` address) and uses no storage.

Allowed files, 20 MB at most: PDF, DOCX, XLSX, PPTX, CSV, TXT, PNG, JPEG and WEBP. The
MIME type and the extension of the file name must both match; a file over the limit is
rejected before anything is stored.

Publish a file in three steps (all under `/api/course`; bodies and answers are snake_case):

1. `POST /course-cohorts/{id}/contents` with `{type: "FILE", title, file_name,
   content_type, size}` (plus `course_section_id` to publish in a section) returns the
   content as `PENDING` and `upload: {upload_url, content_type, expires_at}`.
2. The browser `PUT`s the bytes to `upload_url` with exactly that `Content-Type`.
3. `POST /course-contents/{id}/confirm` verifies the object and makes it `READY`.

Publish a link or an external video in one step: `POST /course-cohorts/{id}/contents`
with `{type: "LINK" | "VIDEO_EXTERNAL", title, external_url}`; it is `READY` at once.

### GitHub repositories

Publish a public GitHub repository, usually in a section (a unit), with `{type:
"GITHUB_REPO", title, external_url}`, where `external_url` is
`https://github.com/{owner}/{repo}` or `https://github.com/{owner}/{repo}/tree/{ref}`.
Without a ref the default branch is used. The service makes three calls to the GitHub
REST API: it reads the repository, pins the ref to its current commit and saves that
commit's whole file tree (`course_content_repository_entry`). The content is `READY`
at once, its `external_url` becomes the permalink of the pinned commit and the answer
carries `repository: {owner, name, ref, commit_sha, description, tree_truncated}`.

Students therefore always see the version the teacher published, even if the repository
changes or disappears later, and browsing it never spends GitHub's quota: the tree is
read from this database. A tree over `APP_GITHUB_REPOSITORY_MAX_TREE_ENTRIES` entries,
or one GitHub itself cut, is saved partially with `tree_truncated: true`. Submodules are
left out. Republishing a repository with `source_content_id` copies its tree without
calling GitHub, and deleting the content deletes its tree.

Browse and read it with the same rules as the content itself:

- `GET /course-contents/{id}/repository/tree?path=` lists one folder (the root without
  `path`) from the saved tree: folders first, then files, plus the `readme_path` of that
  folder. It never calls GitHub.
- `GET /course-contents/{id}/repository/file?path=` returns the text of one file of the
  tree. It is read once from `raw.githubusercontent.com`, which does not spend the API
  quota, and cached in Garage under `repositories/{owner}/{repo}/{commit}/`, so later reads
  of that commit never reach GitHub. A file over `APP_GITHUB_REPOSITORY_MAX_FILE_BYTES`, or
  one that is not UTF-8 text, answers `previewable: false` with `reason: TOO_LARGE | BINARY`
  and the `html_url` to open it on GitHub. The content is plain text: the frontend must
  render it as text, or as Markdown through a sanitizer. With Garage down the file is read
  from GitHub directly. A path outside the tree answers `404
  COURSE_REPOSITORY_PATH_NOT_FOUND`; a file GitHub no longer has answers `404
  COURSE_REPOSITORY_SOURCE_GONE`.
- `POST /course-contents/{id}/repository/refresh` (write access) moves the content to the
  commit its ref points to now, replacing the tree; nothing changes when the ref did not
  move. A public repository with a new commit is announced again to the AI tutor with the
  next material version, and so is a public repository whose selection changed. A private
  repository that becomes public also gets a new version so LLM never deduplicates it with
  the previous material. Detecting a public-to-private transition requires the teacher to
  provide a repository token during the refresh.
  A content is refreshed at most once per `APP_GITHUB_REPOSITORY_REFRESH_COOLDOWN`; a
  refresh inside it answers `429 COURSE_REPOSITORY_REFRESH_TOO_SOON` with
  `params.retry_after_seconds` and never reaches GitHub.

The cached files of a commit are removed when the last content that uses it is deleted
or refreshed to another commit.

The URL is only parsed: the owner, the name and the ref are validated and the addresses
this service calls are built from them. Errors: `400 COURSE_REPOSITORY_URL_INVALID` (not a
GitHub repository URL), `422 COURSE_REPOSITORY_NOT_FOUND` (missing or private repository),
`422 COURSE_REPOSITORY_REF_NOT_FOUND` (unknown ref or empty repository), `503
COURSE_GITHUB_RATE_LIMITED` (with `params.retry_after_seconds`) and `503
COURSE_GITHUB_UNAVAILABLE`.

A **private repository** is published with `repository_token`: a fine-grained personal
access token of the teacher, limited to that repository with *Contents: read-only*. The
token is used for that request only and is never saved, logged or returned. The API calls
carry it instead of `GITHUB_TOKEN`; the zip of the pinned commit is then downloaded once
(`/zipball/{sha}`, whose redirect to `codeload.github.com` is followed without the token)
and every file the page can show is stored in Garage under the same prefix as a public
one. The viewer reads them only from Garage, never from GitHub; a file that is missing
there answers `404 COURSE_REPOSITORY_PRIVATE_FILE_UNAVAILABLE`. A private repository is
not announced to the AI tutor, which cannot open it, and its `repository.visibility` is
`PRIVATE`. Refreshing it needs the token again in the body (`{"repository_token": ...}`);
without it the refresh answers `422 COURSE_REPOSITORY_TOKEN_REQUIRED` and never reaches
GitHub. With it the files of the commit are stored again even when the commit did not
move, which also restores files missing from Garage. Errors: `400 COURSE_REPOSITORY_TOKEN_INVALID` (not a GitHub token), `422
COURSE_REPOSITORY_TOKEN_REJECTED` (GitHub rejected it), `422 COURSE_REPOSITORY_NOT_FOUND`
(the token cannot see the repository) and `422 COURSE_REPOSITORY_TOO_LARGE` (over
`APP_GITHUB_REPOSITORY_ARCHIVE_MAX_BYTES`).

**Choosing what students see.** `POST /course-cohorts/{id}/contents/repository-preview`
(write access) resolves a repository like publishing does, with `repository_token` for a
private one, and answers the version and the whole tree without saving or storing
anything. The teacher then publishes with `include_paths` and `exclude_paths`: each names a
file or a folder with everything inside; without includes everything is in, and an exclude
wins inside an included folder. Only the selected files and the folders that hold them are
saved, so nothing else can be read through the viewer, and only those files of a private
repository are copied to Garage. The rules are kept in `course_content_repository_rule`
and a refresh applies them to the new commit. Errors: `400
COURSE_REPOSITORY_SELECTION_INVALID` (a rule that is not a path, or more than 500 of a
kind) and `422 COURSE_REPOSITORY_SELECTION_EMPTY` (no file left). A public repository is
announced to the AI tutor with the same selection, so it indexes only what the teacher
published; GitHub still shows the whole repository to anyone who opens it directly.

`GET /course-contents/{id}/repository/selection` (write access) returns the rules of a
published repository; students never see them, since they name what is hidden. `PUT` on
the same path replaces them, with `repository_token` for a private repository, staying
at the pinned commit: the tree of that commit is read again (one call to GitHub, sharing
the refresh cooldown) and only the new selection is saved and, for a private repository,
stored. To show the whole tree of the pinned commit while editing, ask
`repository-preview` for the content's `external_url`, which is the commit permalink.

| Variable | Default | Meaning |
|---|---|---|
| `GITHUB_TOKEN` | empty | Optional read-only token; raises GitHub's quota from 60 to 5000 calls per hour |
| `APP_GITHUB_REPOSITORY_TIMEOUT` | `PT3S` | Timeout of each call to GitHub |
| `APP_GITHUB_REPOSITORY_MAX_TREE_ENTRIES` | `5000` | Most files and folders saved per repository |
| `APP_GITHUB_REPOSITORY_MAX_FILE_BYTES` | `1048576` | Largest file shown in the page; larger ones open on GitHub |
| `APP_GITHUB_REPOSITORY_RAW_BASE_URL` | `https://raw.githubusercontent.com` | Host files are read from |
| `APP_GITHUB_REPOSITORY_REFRESH_COOLDOWN` | `PT1M` | Least time between two refreshes of a content; `PT0S` turns it off |
| `APP_GITHUB_REPOSITORY_ARCHIVE_MAX_BYTES` | `26214400` | Most bytes downloaded, and stored, per private repository |
| `APP_GITHUB_REPOSITORY_ARCHIVE_TIMEOUT` | `PT15S` | Timeout of the download of a private repository |
| `APP_GITHUB_REPOSITORY_ARCHIVE_UPLOADS` | `8` | Files of a private repository sent to Garage at the same time |
| `APP_CONTENT_REJECT_GITHUB_LINKS` | `true` | Rejects GitHub repository URLs sent as generic `LINK` content; disable only while the repository frontend is behind |
| `APP_REPAIR_GITHUB_LINKS_ENABLED` | `false` | Runs the one-time repair of historical GitHub content; keep it off until the dry-run report is reviewed |
| `APP_REPAIR_GITHUB_LINKS_DRY_RUN` | `true` | With the repair enabled, lists every candidate without calling GitHub or writing anything |
| `APP_REPAIR_GITHUB_LINKS_CREATED_BEFORE` | empty | Required cutoff in ISO local date-time, after the incident rows and before the deploy (for example `2026-10-25T18:00:00`); only older rows are repaired |
| `APP_REPAIR_GITHUB_LINKS_CRON` | `0 0 3 * * *` | When the repair job runs |
| `APP_SCHEDULER_POOL_SIZE` | `2` | Spring scheduler threads; the repair job can block one while it resolves GitHub |

The repair job processes at most ten links and ten stranded repositories per real run.
A dry run lists every candidate without calling GitHub, so the report covers the whole
backlog. It converts historical `LINK` rows to `GITHUB_REPO` with a new `material_version`,
retires the previous version before announcing the repository, and republishes a
repository that stayed `PENDING` or `FAILED` under the old event, also retiring its previous
version first. Links to a GitHub file (`/blob/`) or to an issue are retired if they had been
announced and marked as handled, never retried. A repository that no longer exists or whose
ref is gone is also retired and marked as handled at once; a transient failure is retried at
most three times and then left out of the batch, so one broken GitHub URL cannot block the
rest. A historical link to a private repository cannot be resolved without a token, so it is
marked as handled without being announced; a stranded private repository is retired instead
of republished, since llm-service cannot read it. A link to a GitHub folder
(`/tree/{ref}/{path}`) cannot be resolved as a ref, so it is left active and marked for
manual review instead of being retired. Start with
`APP_REPAIR_GITHUB_LINKS_DRY_RUN=true`, review the log, then run it once with the flag off.
Enable it on a single replica: the job has no distributed lock.

The token is a fine-grained personal access token with *Public repositories
(read-only)* access and no extra permission, created from a team account. It is kept
in Vault like the S3 keys: `vault kv patch -mount=secret tpi/grupo-01/env
GITHUB_TOKEN=...`, then restart the service. It can also come from a Config Tree file
named `github-token`. Without it the service works anonymously, which is enough for a
few publications per hour because only publishing calls GitHub.

List with `GET /course-cohorts/{id}/contents` (the cohort's own content) or add
`?course_section_id=` for a section. Read a file with
`GET /course-contents/{id}/download-url?disposition=inline|attachment`: a fresh URL each
time, valid 30 minutes. Delete with `DELETE /course-contents/{id}`. Uploads never
confirmed are removed after 24 hours.

### Material for the AI tutor (llm-service)

Material is announced on `courses.events` as `COURSE_MATERIAL_PUBLISHED` (key:
`course_cohort_id`; producer `tema-02-cursos-matricula`), with `source_type`:

- `FILE`: when a file is confirmed (PDF, Word, Excel, PowerPoint, CSV, plain text, PNG, JPEG
  or WebP) the service saves its SHA-256 and sends `object` (`bucket`, `key`, `uri` = a read
  URL valid 30 minutes), `content_hash` (`algorithm`, `value`), `size_bytes`, `media_type`
  and `file_name`.
- `LINK` / `VIDEO`: when a link or an external video is published, it sends its `url`. There
  is no file, so none of the file fields travel.
- `REPOSITORY`: when a public GitHub repository is published, it sends the permalink of its
  pinned commit in `url` and a `repository` object (`provider`, `owner`, `repo`, `ref`,
  `commit_sha`, and `selection` with `includes`/`excludes` when the teacher published only
  part of it). A private repository is never announced.

The payload is snake_case and also carries `material_id` (the content id), `version` (the
`material_version` of the content), `course_cohort_id`, `course_section_id`, `unit` (the
section title), `title` (the content title) and `topic` (a legacy alias kept with the same
value as `title` for consumers that already read it), `language`, `ownership`,
`available_from` and `available_until` (inherited from the section availability window when set),
and `published_at`; what does not apply is left out. `version` is 1 for the first publication
and increases when a refresh moves the commit, when a selection changes, when a historical
`LINK` becomes a `REPOSITORY`, and when a private repository becomes public. It goes out
after the save and is retried with the same envelope; if the broker is down the publication
is not undone. Material events share one sender so `RETIRED` keeps its order before the
replacement; a full queue waits up to `APP_KAFKA_MATERIAL_QUEUE_TIMEOUT_MS` (5000 ms) and
then fails with an `ERROR` instead of blocking the producer forever.

A higher `version` is a new document in llm-service. The previous version is retired first
(`COURSE_MATERIAL_RETIRED`) so llm-service activates the replacement instead of keeping the
old material while the new one waits for a manual activation. Deleting an announced content
publishes `COURSE_MATERIAL_RETIRED` (`material_id`, `version`, `course_cohort_id`,
`retired_by`, `retired_at`) before the object, if any, is removed. The answer from
llm-service must echo the payload `version` (not the envelope `event_version`); a different
value is discarded as stale.

The answer comes back on `llm.events`: `MATERIAL_INDEXED` or `MATERIAL_INDEXING_FAILED`
(`material_id`, `version`, `chunk_count` / `failure_reason`). It is kept in
`course_content.indexing_status` (`PENDING`, `INDEXED`, `FAILED`) and
`indexing_failure_reason`, and the content API returns both fields. Files confirmed before
this feature, and links published before it, are not announced.

| Variable | Default | Meaning |
|---|---|---|
| `S3_ENDPOINT` | `http://localhost:3900` | Endpoint this service calls |
| `S3_PUBLIC_ENDPOINT` | same as `S3_ENDPOINT` | Endpoint the browser reaches; URLs are signed against it |
| `S3_REGION` | `garage` | Signing region |
| `S3_BUCKET` | `course-materials` | Bucket |
| `S3_ACCESS_KEY` / `S3_SECRET_KEY` | empty | Credentials; without them the app starts and only the file endpoints answer 503 |

## AI usage and calibration

`ai_enabled` belongs to Cursos, but the truth about a cohort being calibrated is
LLM Evaluation's `GET /api/llm/courses/{courseId}/active-calibration`. Turning AI
on calls that endpoint through the gateway with a service token
(`llm.calibration.read`, audience `llm-service`, 1500 ms): `200` enables AI and
sets `calibration_status=APPROVED`; `404` records the teacher request in
`ai_requested_at`, moves `calibration_status` to `PENDING` and leaves AI off,
answering `202 next_step=calibrate` for both DRAFT and ACTIVE cohorts; a timeout,
401/403 or 5xx answers `503 CALIBRATION_UNVERIFIABLE` and never enables it.
Turning AI off is immediate and does not call LLM.

New cohorts are created with `ai_enabled=false`. Creating or cloning a cohort
with `ai_enabled=true` records `ai_requested_at` instead of turning AI on, so the
teacher still has to calibrate. Clones inherit the request when the origin used
AI or had one.

On `llm.events`, only `CALIBRATION_ACTIVATED` (`scope=COURSE`) sets `APPROVED`;
`CALIBRATION_SUSPENDED` returns to `PENDING`; the run results are informative.
When the activation arrives and there was a pending request, AI is enabled
without another click and the request is cleared. An active calibration always
leaves `calibration_status=APPROVED` and `ai_requested_at=null`.
`CalibrationReconcileJob` rechecks every cohort that uses
AI or waits for a calibration every 7 minutes, with a first pass 30 seconds after
startup, which also backfills cohorts calibrated before this feature.

The calibration consumer starts at `latest`; historical backfill is the
reconciliation job, not the topic replay.

| Variable | Default | Meaning |
|---|---|---|
| `APP_LLM_ACTIVE_CALIBRATION_CLIENT` | `gateway` | `gateway` consults LLM; `mock` reports no calibration (tests/local) |
| `APP_LLM_AUDIENCE` | `llm-service` | Token audience |
| `LLM_CALIBRATION_SCOPE` | `llm.calibration.read` | Scope granted to course-service |
| `APP_LLM_TIMEOUT_MS` | `1500` | Timeout of the active-calibration call |
| `APP_CALIBRATION_RECONCILE_ENABLED` | `true` | Enables the reconciliation job |
| `APP_CALIBRATION_RECONCILE_CRON` | `0 */7 * * * *` | Reconciliation schedule |
| `APP_CALIBRATION_RECONCILE_BATCH_SIZE` | `200` | Cohorts checked per pass |

The key and secret can also come from Config Tree files named `s3-access-key` and
`s3-secret-key` (for example rendered by a Vault Agent), as long as the deployment
sets `SPRING_CONFIG_IMPORT=optional:configtree:/run/secrets/config/`. An environment
variable wins over a file, so do not set `S3_ACCESS_KEY` where Vault is the source.

On the platform the Garage is shared and the bucket is `course-materials`. The Vault
Agent renders `S3_ACCESS_KEY` and `S3_SECRET_KEY` from `secret/tpi/grupo-01/env` into
`app.env`; the same secret also needs `S3_ENDPOINT` (the mesh address of Garage, with no
trailing path) and `S3_BUCKET=course-materials`. `S3_PUBLIC_ENDPOINT` can be omitted
because the browser reaches the same address. Restart the service after changing them.

## Tests and coverage

Run the test suite and regenerate the JaCoCo coverage report with:

```bash
make test-coverage
```

Open the generated HTML report at:

```text
target/site/jacoco/index.html
```

## Relationship between Course Base and Course Cohort

A Course Cohort represents a concrete execution of a Course Base during a
specific period. Therefore, `CreateCourseCohortRequest` requires `course_base_id`
as a mandatory reference.

The current flow requires the Course Base to exist before creating the Course
Cohort:

1. Create the Course Base.
2. Obtain its identifier.
3. Create the Course Cohort using that `course_base_id`.
4. The Course Cohort is initialized with `DRAFT` status, `is_active = true`,
   `invitation_code = null`, and `course_cohort_origin_id = null`.

Creating a Course Cohort that points to a nonexistent Course Base would break
relationship integrity. Supporting that would require a model and contract
change, for example by creating both resources in a single transaction or by
accepting complete Course Base data in the Course Cohort request. That is not
the currently defined semantics.
