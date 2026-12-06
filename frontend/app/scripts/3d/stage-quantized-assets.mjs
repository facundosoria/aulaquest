import { copyFile, mkdir, rm, writeFile } from 'node:fs/promises';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import {
  assertContext,
  assertRun,
  assertRunArtifact,
  appliedHashes,
  hashFile,
  hashJson,
  inside,
  inspectCorpus,
  loadRunReport,
  noSymlinks,
  readJson,
  relative,
  verifyCorpus,
  writeStateAtomic,
} from './corpus-contract.mjs';
import { scope as defaultScope } from './optimize-glb-corpus.mjs';

export async function stageAssets(
  command,
  scope = defaultScope,
  { failAfterReplacements = null } = {},
) {
  await assertRun(scope);
  const statePath = path.join(scope.runRoot, 'asset-swap-state.json');
  const backupRoot = path.join(scope.runRoot, 'originals');
  const lockPath = path.join(scope.root, 'scripts/3d/generated/active-swap.json');
  // Always the snapshot persisted with the run: staging never rediscovers the corpus.
  const originals = new Map(scope.snapshot.models);
  const readState = async () => readJson(statePath);
  const persist = async state => {
    await assertRunArtifact(scope, statePath, JSON.stringify(state));
    await noSymlinks(scope.root, statePath + '.tmp');
    await writeStateAtomic(statePath, state);
  };
  async function ownsLock() {
    assertContext(await readJson(lockPath), scope);
  }
  async function releaseLock() {
    await ownsLock();
    await rm(lockPath);
  }
  async function currentHash(file) {
    try {
      return await hashFile(file);
    } catch (error) {
      if (error.code === 'ENOENT') return null;
      throw error;
    }
  }
  // Differences outside the files this tool replaced. They belong to someone else
  // (models added, removed or edited meanwhile): reported, never reverted.
  async function externalChanges(controlled, hashes) {
    const drift = await inspectCorpus(scope, { hashes });
    const withPrefix = files => files.map(file => 'src/assets/' + file);
    const changes = {
      added: withPrefix(drift.additional),
      removed: withPrefix(drift.missing).filter(model => !controlled.has(model)),
      modified: withPrefix(drift.modified).filter(model => !controlled.has(model)),
    };
    const matches = !changes.added.length && !changes.removed.length && !changes.modified.length;
    return { changes, matches, matching: drift.matching };
  }
  async function restoreState(state) {
    assertContext(state.context, scope);
    if (!Array.isArray(state.entries) || state.entries.length !== state.plannedReplacements) {
      throw new Error('Invalid recovery plan');
    }
    const seen = new Set();
    // Preflight ALL backup hashes/paths before attempting recovery.
    for (const entry of state.entries) {
      if (seen.has(entry.model) || originals.get(entry.model) !== entry.originalSha256) {
        throw new Error(`Invalid recovery model: ${entry.model}`);
      }
      seen.add(entry.model);
      const expectedBackup = path.join(backupRoot, entry.model.slice('src/assets/'.length));
      if (entry.backup !== relative(scope.root, expectedBackup))
        throw new Error('Invalid backup path');
      await noSymlinks(scope.root, expectedBackup);
      await noSymlinks(scope.root, inside(scope.root, entry.model));
      if ((await hashFile(expectedBackup)) !== entry.originalSha256) {
        throw new Error(`Backup hash mismatch: ${entry.model}`);
      }
    }
    state.status = 'restoring';
    // The original recovery plan is already durable. A failed progress update must
    // not prevent copying the verified backups (e.g. a full generated-artifact disk).
    await persist(state).catch(() => undefined);
    const conflicts = [];
    for (const entry of state.entries) {
      const target = inside(scope.root, entry.model);
      const found = await currentHash(target);
      if (found === entry.originalSha256) continue;
      // A copy interrupted halfway leaves bytes that match neither hash but are still ours.
      const interruptedCopy = state.inProgress === entry.model;
      if (found !== entry.outputSha256 && !interruptedCopy) {
        // Neither the original nor what this tool wrote: it may be someone else's work.
        // Leave it alone; the backup and the recovery plan stay available.
        conflicts.push({ model: entry.model, found: found ?? 'missing' });
        continue;
      }
      await copyFile(inside(scope.root, entry.backup), target);
      if ((await hashFile(target)) !== entry.originalSha256) {
        throw new Error(`Restore verification failed: ${entry.model}`);
      }
    }
    if (conflicts.length) {
      state.status = 'restore-incomplete';
      state.conflicts = conflicts;
      await persist(state);
      throw new Error(
        `Restore incomplete: ${conflicts.length} file(s) replaced by this tool now have unexpected content and were not overwritten: ${conflicts.map(conflict => conflict.model).join(', ')}. Backups, recovery state and lock are retained. Resolve each file, then run restore with the same --run-id.`,
      );
    }
    const external = await externalChanges(seen);
    state.status = 'restored';
    state.inProgress = null;
    delete state.conflicts;
    state.restoredFiles = state.entries.length;
    state.verifiedOriginals = external.matching;
    state.corpusMatchesSnapshot = external.matches;
    state.externalChanges = external.changes;
    await persist(state);
    await releaseLock();
    return state;
  }

  if (command === 'status') {
    const state = await readState().catch(error => {
      if (error.code === 'ENOENT') return null;
      throw error;
    });
    if (state) assertContext(state.context, scope);
    const active = ['applying', 'applied', 'restoring', 'restore-incomplete', 'rollback-failed'];
    if (state && active.includes(state.status)) {
      await ownsLock();
      const hashes = new Map(originals);
      for (const entry of state.entries) hashes.set(entry.model, entry.outputSha256);
      const controlled = new Set(state.entries.map(entry => entry.model));
      const external = await externalChanges(controlled, hashes);
      let replaced = 0;
      for (const entry of state.entries) {
        if ((await currentHash(inside(scope.root, entry.model))) === entry.outputSha256)
          replaced += 1;
      }
      return {
        status: state.status,
        replaced,
        plannedReplacements: state.plannedReplacements,
        conflicts: state.conflicts ?? [],
        corpusMatchesSnapshot: external.matches && replaced === state.plannedReplacements,
        externalChanges: external.changes,
      };
    }
    const external = await externalChanges(new Set());
    return {
      status: external.matches ? 'originals-intact' : 'corpus-changed',
      verifiedOriginals: external.matching,
      corpusMatchesSnapshot: external.matches,
      externalChanges: external.changes,
    };
  }
  if (command === 'restore') {
    await ownsLock();
    let state;
    try {
      state = await readState();
    } catch (error) {
      if (error.code !== 'ENOENT') throw error;
      // A crash before the recovery state was written cannot have mutated assets.
      const external = await externalChanges(new Set());
      await releaseLock();
      return {
        status: 'restored',
        restoredFiles: 0,
        verifiedOriginals: external.matching,
        corpusMatchesSnapshot: external.matches,
        externalChanges: external.changes,
      };
    }
    return restoreState(state);
  }
  if (!['apply', 'simulate-partial-failure'].includes(command))
    throw new Error('Invalid stage command');

  const report = await loadRunReport(scope);
  // Within a run the corpus must still be exactly its snapshot before anything is replaced.
  await verifyCorpus(scope);
  const quantized = report.models.filter(model => model.action === 'quantize');
  if (!quantized.length) throw new Error('No quantization candidates in report');
  const plan = quantized.map(model => ({
    model: model.model,
    originalSha256: model.originalSha256,
    outputSha256: model.outputSha256,
    output: model.output,
    backup: relative(scope.root, path.join(backupRoot, model.model.slice('src/assets/'.length))),
  }));
  for (const entry of plan) {
    await noSymlinks(scope.root, inside(scope.root, entry.backup));
    await noSymlinks(scope.root, inside(scope.root, entry.model));
  }
  // Global, exclusive lock: different run IDs cannot stage over one another.
  await noSymlinks(scope.root, lockPath);
  await writeFile(lockPath, JSON.stringify(scope.context) + '\n', { flag: 'wx' });
  const state = {
    context: scope.context,
    reportSha256: hashJson(report),
    status: 'preflight',
    plannedReplacements: plan.length,
    completedReplacements: 0,
    untouched: originals.size - plan.length,
    entries: plan,
  };
  let recoveryPersisted = false;
  try {
    await mkdir(backupRoot, { recursive: true });
    for (const entry of plan) {
      const backup = inside(scope.root, entry.backup);
      await mkdir(path.dirname(backup), { recursive: true });
      await copyFile(inside(scope.root, entry.model), backup);
      if ((await hashFile(backup)) !== entry.originalSha256)
        throw new Error(`Backup verification failed: ${entry.model}`);
    }
    // Recheck all sources/outputs immediately before persisting the recovery plan.
    await verifyCorpus(scope);
    await loadRunReport(scope);
    state.status = 'applying';
    await persist(state);
    recoveryPersisted = true;
    const failurePoint =
      command === 'simulate-partial-failure' ? Math.min(3, plan.length) : failAfterReplacements;
    for (const entry of plan) {
      // Durable before the copy starts, so an interrupted copy is recognised as ours.
      state.inProgress = entry.model;
      await persist(state);
      await copyFile(inside(scope.root, entry.output), inside(scope.root, entry.model));
      if ((await hashFile(inside(scope.root, entry.model))) !== entry.outputSha256) {
        throw new Error(`Replacement hash mismatch: ${entry.model}`);
      }
      state.completedReplacements += 1;
      state.inProgress = null;
      await persist(state);
      if (state.completedReplacements === failurePoint) {
        throw new Error(`Injected apply failure after ${failurePoint} replacements`);
      }
    }
    await verifyCorpus(scope, { hashes: appliedHashes(report) });
    state.status = 'applied';
    await persist(state);
    return {
      status: state.status,
      replaced: state.completedReplacements,
      untouched: state.untouched,
    };
  } catch (error) {
    if (!recoveryPersisted) {
      await releaseLock();
      throw error;
    }
    try {
      await restoreState(state);
    } catch (rollbackError) {
      state.status = 'rollback-failed';
      await persist(state).catch(() => undefined);
      throw new Error(
        `Apply failed: ${error.message}. Rollback failed: ${rollbackError.message}. Run restore with the same --run-id.`,
      );
    }
    if (
      command === 'simulate-partial-failure' &&
      error.message.startsWith('Injected apply failure')
    ) {
      return { ...state, automaticRollback: 'succeeded' };
    }
    throw new Error(`Apply failed: ${error.message}. Automatic rollback succeeded.`);
  }
}

if (process.argv[1] && path.resolve(process.argv[1]) === fileURLToPath(import.meta.url)) {
  const result = await stageAssets(process.argv[2]);
  console.log(JSON.stringify(result, null, 2));
}
