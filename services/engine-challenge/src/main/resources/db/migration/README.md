# Challenge migrations

Never edit a merged migration. Add a new migration for every correction, such as
`V4__...` or `V5__...`. No migration defines physical cascade deletion. Domain
records use logical deletion: `challenge` uses `archived_at` because `ARCHIVED`
is part of its lifecycle, and the other tables use `deleted_at`.

## Renaming or renumbering a migration

Unapplied branch migrations must use versions above the highest migration in the
target branch, not just unused numbers in earlier gaps. Flyway's default ordering
rejects lower unapplied versions when upgrading an existing target-branch database.
Never renumber a migration already applied in a shared environment.

A migration gets renamed when another branch takes its version first. After
moving a file under `src/main/resources/db/migration`, run `mvn clean` before
the next verification: the build copies resources into `target/classes` and
never deletes the file you removed from `src/main/resources`, so Flyway loads
both and refuses to start with:

```
Found more than one migration with version 45
```

The gate itself stays `mvn -B verify --file pom.xml`; `mvn clean` is only needed
for this case, and a fresh checkout or CI never hits it.

## Rollback for the initial migrations, V1 to V3

Flyway Community does not provide an automatic rollback script because undo
migrations are a paid feature. If the full Sprint 1 schema must be reset in a
development environment, run:

```sql
DROP TABLE IF EXISTS outbox_event;
DROP TABLE IF EXISTS challenge_progress;
DROP TABLE IF EXISTS attempt_result;
DROP TABLE IF EXISTS attempt;
DROP TABLE IF EXISTS challenge_version;
DROP TABLE IF EXISTS challenge_course_assignment;
DROP TABLE IF EXISTS challenge;
DELETE FROM flyway_schema_history;
```

This is a manual reference, not a versioned migration. Run it against the
database, then start the service again so Flyway reapplies V1 to V3.
