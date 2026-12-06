# 3D corpus tooling

The frontend is under active development: biomes and models are added and removed
all the time. The tooling therefore never assumes a fixed number or list of models.

Two different things are kept apart:

- **Current corpus** — dynamic. The GLB files tracked by Git under `src/assets`
  at the moment a run starts.
- **Historical snapshots** — immutable. The paths, hashes and model counts that
  each past HT-08 measurement used, stored in `docs/performance/evidence/`.
  Their counts (for example 115 models) describe their own runs and stay valid
  for them; they are never rewritten to match the current corpus.

## Corpus contract

There is no manifest to maintain. `corpus-contract.mjs` is shared by all four
entry points and works like this:

1. **Discovery.** A new run lists the GLB files tracked by Git (`git ls-files`)
   and requires them to be exactly the committed ones: a modified, deleted,
   staged, untracked or Git-ignored `.glb` under `src/assets` stops the run.
   Ignored files count too because the integrity check reads every `.glb` on
   disk, so an ignored one would otherwise be reported later as an unexpected
   addition. Other asset edits do not matter. Detecting models that the
   application no longer uses is out of scope.
2. **Snapshot.** The run stores `corpus-snapshot.json` in its own directory:
   commit, model count, total bytes, and every path with its SHA-256.
3. **Integrity within a run.** Every later command of that run (`apply`,
   `capture`, `measure`, …) reloads that snapshot and never rediscovers the
   corpus. A model added, removed or changed since the run started is rejected,
   including same-count substitutions. Symlinks in controlled paths are rejected.
4. **Between runs** anything committed is legitimate: the next run simply takes a
   new snapshot.

Classification comes from the existing classifier applied to the discovered
models; thresholds, optimization configuration, CLI version and the conservative
quantization parameters are unchanged.

## Read-only analysis

From the repository root:

```sh
node scripts/3d/optimize-glb-corpus.mjs dry-run --run-id review-01
```

This discovers the current corpus, validates every hash and prints the commit,
each action, its reason and the exact output command without writing anything.
Without a run ID, paths use a DRY-RUN placeholder.

## New executions

Every writing command needs an explicit run ID. Optimizer commands create a new
run directory exclusively; an existing ID fails rather than overwriting/resuming it.
Use different IDs for analysis-only, sample and complete runs.

```sh
node scripts/3d/optimize-glb-corpus.mjs analyze --run-id analysis-01
node scripts/3d/optimize-glb-corpus.mjs sample --confirm-run --run-id sample-01
node scripts/3d/optimize-glb-corpus.mjs run --confirm-run --run-id validation-01
```

All new artifacts go under `scripts/3d/generated/<run-id>/`, which is Git-ignored.
No entry point writes into `docs/performance/evidence/`.
Context records bind the corpus commit, snapshot digest, configuration digest,
normalized configuration-file digest and run ID. Reports also bind the analysis
digest. Output paths must belong to that exact run and output bytes must match
their hashes. An analysis-only or partial/sample run cannot be used as a completed
corpus report.

`sample` reproduces the T-08.3.1 corrective check on three specific reference
models. If any of them has been removed from the frontend, the command says which
one and stops before creating a run; use `run` for the current corpus.

Generated artifacts are temporary and must not be staged automatically. Review
their size and relevance before proposing any new versioned evidence.
JSON writes have a 1 MiB safety ceiling: oversized reports fail without truncating
data or overwriting a previous report. This is a temporary-output safety limit,
not permission to version large evidence; the 500-line/100-KB review rule still applies.

## Temporary staging and recovery

The following commands deliberately replace originals temporarily and must only
be used in an authorized validation worktree after a complete optimizer run:

```sh
node scripts/3d/stage-quantized-assets.mjs apply --run-id validation-01
node scripts/3d/validate-frontend-glb.mjs capture optimized --run-id validation-01
node scripts/3d/stage-quantized-assets.mjs restore --run-id validation-01
node scripts/3d/stage-quantized-assets.mjs status --run-id validation-01
```

Apply requires the corpus to still match the run snapshot exactly, preflights all
original/output hashes before copying, verifies the backups and persists an atomic
recovery state before the first replacement. A shared exclusive lock prevents
concurrent staging across run IDs. Apply errors attempt automatic rollback;
recovery failures retain state and lock.

Restore only ever touches the files this tool replaced, using the run snapshot
and its verified backups. It does not rediscover the corpus:

- A replaced file is put back and its original hash is verified. A file that is
  already original is left as is.
- **Changes made by others meanwhile** (models added, removed or edited that the
  tool did not replace) do not block the restore. They are listed under
  `externalChanges` and `corpusMatchesSnapshot` is `false`; the tool does not
  claim the whole corpus matches when it does not, and it never reverts them.
- **A replaced file with unexpected content** — neither the original nor the
  output this tool wrote, or deleted — may be someone else's work, so it is not
  overwritten. The other files are restored, the state becomes
  `restore-incomplete`, and backups, recovery state and lock are retained.
  Decide what that file should be (its backup is listed in
  `asset-swap-state.json`), then run `restore` again with the same run ID.
- The lock is released only when every replaced file is verified as original.

Recovery copies do not depend on writing an intermediate status update, on the
generated outputs or on the run report still existing. A process kill, lost
backups or disk/permission failures during recovery cannot guarantee automatic
restoration: retain the run directory, resolve the failure and run restore.
Do not delete the generated directory or backups while a swap is active.
Git is never used automatically in place of the backups. As a last resort, the
snapshot records the commit whose models were the originals.
`plannedReplacements` is the plan size; `completedReplacements` counts actual copies.

Capture the original variant before apply, then the optimized variant with the
same run ID. Captures validate both local and HTTP-served GLB hashes before Chrome
starts. `compare --run-id validation-01` requires results from the same run/report;
gallery count derives from the candidate list.
The isolated comparison command reuses the historical harness read-only and
redirects its generated-model fetches to outputs from the selected run.

## Measurement

Measurement uses the existing workload and cold/warm methodology:

```sh
node scripts/3d/measure-world-performance.mjs --confirm-run --run-id validation-01
```

Before measurement, restore source originals after building the temporary optimized
mix. The command verifies source originals, the exact built mix under
`dist/app/browser/assets`, and all served model hashes. Counts alone are insufficient.

Every report identifies its corpus (commit, digest, model count, bytes) and compares
it with the corpus of the historical baseline, read from the immutable T-08.3
analysis. When models were added, removed or modified since then, the report lists
them and states that timing differences are **not attributable solely to the
optimization**. Historical T-08.1 timings remain valid as a reference for the
corpus they measured.

## Regression checks

```sh
node --test scripts/3d/corpus-contract.test.mjs
npm run verify
npm run build:prod
git diff --check
```

The contract tests are run directly with Node: they are not part of `npm run verify`
or of the pull-request workflow, so run them whenever this tooling changes.
The tests use no fixed model counts: synthetic
corpora of several sizes and throwaway Git repositories cover discovery, changes
between and during runs, restoration and external changes during restoration.
Mutation tests run only in OS-temporary directories, never on repository files.
Synthetic outputs test orchestration; they do not establish new optimizer,
validator, loader or visual results.

The tests that read the repository's own models (classification consistency,
dry-run, byte-for-byte restoration of copies of the real originals) are skipped
when the working tree has uncommitted GLB changes, because there is then no clean
corpus to check. Dry-run tests snapshot assets, historical evidence and tooling
to detect writes.
