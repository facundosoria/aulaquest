import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import {
  copyFile,
  mkdir,
  mkdtemp,
  readFile,
  readdir,
  rename,
  rm,
  writeFile,
  symlink,
} from 'node:fs/promises';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { test } from 'node:test';
import { createServer } from 'node:http';
import {
  appliedHashes,
  assertContext,
  assertRun,
  assertRunArtifact,
  CorpusInputError,
  createContext,
  digest,
  discoverTrackedCorpus,
  expectedOutput,
  hashFile,
  hashJson,
  initializeRun,
  loadRunReport,
  readJson,
  relative,
  validateSnapshot,
  verifyCorpus,
  verifyServedCorpus,
} from './corpus-contract.mjs';
import {
  analyzeCorpus,
  configurationSha256,
  correctiveSampleCandidates,
  scope,
} from './optimize-glb-corpus.mjs';
import { stageAssets } from './stage-quantized-assets.mjs';
import { compareWithHistoricalCorpus, measurementPreflight } from './measure-world-performance.mjs';
import { isolatedOutputRoutes } from './validate-frontend-glb.mjs';

const root = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');
const json = value => JSON.stringify(value) + '\n';
const save = async (file, value) => {
  await mkdir(path.dirname(file), { recursive: true });
  await writeFile(file, value);
};
const exists = file =>
  readFile(file).then(
    () => true,
    () => false,
  );

// Tests that read the repository's own models need them to be the committed ones.
// With GLB work in progress there is no corpus to check, so they are skipped, not failed.
const realCorpus = scope.snapshot
  ? {}
  : { skip: 'the working tree has uncommitted GLB changes, so there is no clean corpus to check' };

const actions = ['quantize', 'manual-review', 'skip-texture-dominated'];
// The size of the synthetic corpus is arbitrary on purpose: nothing may depend on it.
const syntheticModels = count =>
  Array.from({ length: count }, (_, index) => {
    const model = `src/assets/fixture/group-${index % 4}/model-${String(index).padStart(3, '0')}.glb`;
    return { model, bytes: Buffer.from('original: ' + model), action: actions[index % 3] };
  });

// Synthetic bytes deliberately test orchestration, NOT optimizer/visual validity.
// All mutation tests operate exclusively in a freshly created OS temporary directory.
async function fixture(t, { count = 15, models = syntheticModels(count) } = {}) {
  const directory = await mkdtemp(path.join(os.tmpdir(), 'ht08-corpus-test-'));
  t.after(() => rm(directory, { recursive: true, force: true }));
  for (const { model, bytes } of models) await save(path.join(directory, model), bytes);
  await save(
    path.join(directory, 'scripts/3d/gltf-transform.config.mjs'),
    '// fixture configuration\n',
  );
  const snapshot = {
    version: 1,
    commit: 'f'.repeat(40),
    count: models.length,
    bytes: models.reduce((total, { bytes }) => total + bytes.length, 0),
    models: models.map(({ model, bytes }) => [model, digest(bytes)]),
  };
  const context = await createContext(directory, configurationSha256, 'test-run', {
    discoverCorpus: async () => snapshot,
  });
  await initializeRun(context);
  const analysis = {
    configurationSha256,
    context: context.context,
    models: models.map(({ model, bytes, action }) => ({ model, sha256: digest(bytes), action })),
  };
  const report = {
    configurationSha256,
    context: context.context,
    analysisSha256: hashJson(analysis),
    models: analysis.models.map(model => ({
      model: model.model,
      action: model.action,
      originalSha256: model.sha256,
      output: null,
      outputSha256: null,
      status: 'skipped',
    })),
  };
  const quantized = report.models.filter(model => model.action === 'quantize');
  for (const model of quantized) {
    const bytes = Buffer.from('simulated output: ' + model.model);
    model.output = relative(directory, expectedOutput(context, model.model));
    model.outputSha256 = digest(bytes);
    model.status = 'generated';
    model.validator = { errors: 0 };
    model.loader = { original: { loaded: true }, output: { loaded: true } };
    model.structuralChecks = {
      boundsCenterPreserved: true,
      boundsSizePreserved: true,
      effectiveScalePreserved: true,
    };
    await save(path.join(directory, model.output), bytes);
  }
  await save(path.join(context.runRoot, 'corpus-analysis.json'), json(analysis));
  const reportPath = path.join(context.runRoot, 'run-report.json');
  await save(reportPath, json(report));
  // Reopening is what every later command of the same run does: it must reuse the
  // persisted snapshot and never look at the current files to decide what the corpus is.
  const reopen = () =>
    createContext(directory, configurationSha256, 'test-run', {
      discoverCorpus: async () => {
        throw new Error('An existing run must not rediscover its corpus');
      },
    });
  return { scope: context, report, reportPath, directory, quantized, reopen };
}

function git(directory, ...args) {
  return execFileSync(
    'git',
    [
      '-C',
      directory,
      '-c',
      'user.name=corpus-test',
      '-c',
      'user.email=corpus-test@example.invalid',
      '-c',
      'commit.gpgsign=false',
      '-c',
      'core.autocrlf=false',
      ...args,
    ],
    { encoding: 'utf8' },
  ).trim();
}

async function gitRepository(t, count) {
  const directory = await mkdtemp(path.join(os.tmpdir(), 'ht08-corpus-git-'));
  t.after(() => rm(directory, { recursive: true, force: true }));
  git(directory, 'init', '--quiet');
  for (const { model, bytes } of syntheticModels(count)) {
    await save(path.join(directory, model), bytes);
  }
  await save(path.join(directory, 'src/assets/fixture/texture.png'), 'not a model');
  await save(
    path.join(directory, 'scripts/3d/gltf-transform.config.mjs'),
    '// fixture configuration\n',
  );
  await save(path.join(directory, '.gitignore'), 'scripts/3d/generated/\n');
  const commit = message => {
    git(directory, 'add', '--all');
    git(directory, 'commit', '--quiet', '--message', message);
    return git(directory, 'rev-parse', 'HEAD');
  };
  return { directory, commit, head: commit('initial corpus') };
}

test('the corpus is discovered from Git at any size and follows additions and removals', async t => {
  for (const count of [1, 7, 23]) {
    const { directory, head } = await gitRepository(t, count);
    const snapshot = validateSnapshot(await discoverTrackedCorpus(directory));
    assert.equal(snapshot.count, count);
    assert.equal(snapshot.models.length, count);
    assert.equal(snapshot.commit, head);
    for (const [model, hash] of snapshot.models) {
      assert.equal(hash, await hashFile(path.join(directory, model)));
    }
  }
  const { directory, commit } = await gitRepository(t, 5);
  const before = await discoverTrackedCorpus(directory);
  await save(path.join(directory, 'src/assets/new-biome/moon.glb'), 'new model');
  const added = await discoverTrackedCorpus(directory).catch(error => error);
  assert.ok(added instanceof CorpusInputError, 'uncommitted additions cannot seed a run');
  const afterAddition = commit('add a biome');
  const grown = await discoverTrackedCorpus(directory);
  assert.equal(grown.count, before.count + 1);
  assert.equal(grown.commit, afterAddition);
  await rm(path.join(directory, before.models[0][0]));
  await rm(path.join(directory, before.models[1][0]));
  commit('remove unused models');
  const shrunk = await discoverTrackedCorpus(directory);
  assert.equal(shrunk.count, grown.count - 2);
  assert.ok(!shrunk.models.some(([model]) => model === before.models[0][0]));
});

test('modified, deleted, untracked, staged or ignored GLB inputs cannot start a run', async t => {
  const { directory } = await gitRepository(t, 4);
  const [first] = (await discoverTrackedCorpus(directory)).models[0];
  const original = await readFile(path.join(directory, first));
  const rejects = () => assert.rejects(discoverTrackedCorpus(directory), CorpusInputError);

  await writeFile(path.join(directory, first), 'edited');
  await rejects();
  await writeFile(path.join(directory, first), original);

  await rm(path.join(directory, first));
  await rejects();
  await writeFile(path.join(directory, first), original);

  const untracked = path.join(directory, 'src/assets/fixture/untracked.glb');
  await writeFile(untracked, 'untracked');
  await rejects();
  git(directory, 'add', '--all');
  await rejects();
  git(directory, 'reset', '--quiet');
  await rm(untracked);

  // A Git-ignored model is still a file the integrity check would find on disk.
  const ignored = path.join(directory, 'src/assets/fixture/ignored.glb');
  await writeFile(path.join(directory, '.git/info/exclude'), 'src/assets/fixture/ignored.glb\n');
  await writeFile(ignored, 'ignored');
  assert.equal(git(directory, 'status', '--porcelain', '--', 'src/assets'), '');
  await rejects();
  await rm(ignored);

  // Only models are inputs: other asset edits do not block the tooling.
  await writeFile(path.join(directory, 'src/assets/fixture/texture.png'), 'edited texture');
  assert.equal((await discoverTrackedCorpus(directory)).count, 4);

  await writeFile(path.join(directory, first), 'edited');
  const dirty = await createContext(directory, configurationSha256, 'dirty-run');
  assert.equal(dirty.snapshot, null);
  await assert.rejects(initializeRun(dirty), CorpusInputError);
  await assert.rejects(verifyCorpus(dirty), CorpusInputError);
  assert.equal(await exists(path.join(dirty.runRoot, 'context.json')), false);
});

test('runs keep their own snapshot: later corpus changes are valid for new runs, detected in old ones', async t => {
  const { directory, commit } = await gitRepository(t, 6);
  const first = await createContext(directory, configurationSha256, 'run-a');
  await initializeRun(first);
  assert.equal((await verifyCorpus(first)).count, 6);

  await save(path.join(directory, 'src/assets/new-biome/moon.glb'), 'new model');
  await rm(path.join(directory, first.snapshot.models[0][0]));
  commit('legitimate corpus change');

  const second = await createContext(directory, configurationSha256, 'run-b');
  await initializeRun(second);
  assert.equal(second.snapshot.count, 6);
  assert.notEqual(second.context.corpusSha256, first.context.corpusSha256);
  assert.notEqual(second.context.commit, first.context.commit);
  assert.equal((await verifyCorpus(second)).count, 6);

  const reopened = await createContext(directory, configurationSha256, 'run-a');
  assert.equal(reopened.snapshotSource, 'run');
  assert.deepEqual(reopened.snapshot, first.snapshot);
  assert.deepEqual(reopened.context, first.context);
  await assertRun(reopened);
  await assert.rejects(verifyCorpus(reopened), /paths mismatch/);

  await rm(path.join(first.runRoot, 'corpus-snapshot.json'));
  await assert.rejects(
    createContext(directory, configurationSha256, 'run-a'),
    /refusing to rediscover/,
  );
});

test(
  'current repository corpus: discovered from Git, verified and classified consistently',
  realCorpus,
  async () => {
    const tracked = execFileSync('git', ['ls-files', '-z', '--', 'src/assets'], {
      cwd: root,
      encoding: 'utf8',
    })
      .split('\0')
      .filter(file => /\.glb$/i.test(file));
    assert.equal(scope.snapshot.count, tracked.length);
    assert.equal((await verifyCorpus(scope)).count, tracked.length);
    const analysis = await analyzeCorpus();
    assert.equal(analysis.discoveredModels, tracked.length);
    assert.ok(analysis.models.every(model => model.action));
  },
);

test(
  'models unchanged since T-08.3.1 keep their historical classification',
  realCorpus,
  async t => {
    // Historical classifications stay valid only for the same bytes and configuration.
    // When there is nothing left to compare, say so instead of passing without checking.
    const historical = await readJson(
      path.join(root, 'docs/performance/evidence/t-08-3-1/run-report.json'),
    );
    if (configurationSha256 !== historical.configurationSha256) {
      return t.skip('the optimization configuration differs from the one used in T-08.3.1');
    }
    const previous = new Map(historical.models.map(model => [model.model, model]));
    const analysis = await analyzeCorpus();
    const unchanged = analysis.models.filter(
      model => previous.get(model.model)?.originalSha256 === model.sha256,
    );
    if (!unchanged.length) {
      return t.skip('no model of the T-08.3.1 corpus remains unchanged in the current corpus');
    }
    for (const model of unchanged) {
      assert.equal(model.action, previous.get(model.model).action, model.model);
    }
  },
);

test('missing, additional, modified and same-count replacement are rejected', async t => {
  const { scope: current, directory } = await fixture(t);
  const first = path.join(directory, current.snapshot.models[0][0]);
  const original = await readFile(first);
  await rm(first);
  await assert.rejects(verifyCorpus(current), /missing/);
  await writeFile(first, original);
  const extra = path.join(directory, 'src/assets/unexpected.glb');
  await writeFile(extra, 'unexpected');
  await assert.rejects(verifyCorpus(current), /additional/);
  await rm(extra);
  await writeFile(first, 'modified');
  await assert.rejects(verifyCorpus(current), /hash mismatch/);
  await writeFile(first, original);
  await rename(first, extra);
  await assert.rejects(verifyCorpus(current), /paths mismatch/);
});

test('swapping two files while keeping every path is rejected', async t => {
  const { scope: current, directory } = await fixture(t);
  const files = current.snapshot.models.slice(0, 2).map(([model]) => path.join(directory, model));
  const bytes = await Promise.all(files.map(file => readFile(file)));
  await writeFile(files[0], bytes[1]);
  await writeFile(files[1], bytes[0]);
  await assert.rejects(verifyCorpus(current), /hash mismatch/);
});

test('malformed snapshots are rejected: metadata, duplicates, hashes and traversal', async t => {
  const { scope: current } = await fixture(t);
  const copy = () => structuredClone(current.snapshot);
  assert.doesNotThrow(() => validateSnapshot(copy()));
  const miscounted = copy();
  miscounted.count += 1;
  assert.throws(() => validateSnapshot(miscounted), /metadata/);
  const uncommitted = copy();
  uncommitted.commit = 'HEAD';
  assert.throws(() => validateSnapshot(uncommitted), /metadata/);
  const duplicate = copy();
  duplicate.models[1] = duplicate.models[0];
  assert.throws(() => validateSnapshot(duplicate), /Duplicate/);
  const invalid = copy();
  invalid.models[0][1] = 'bad hash';
  assert.throws(() => validateSnapshot(invalid), /path\/hash/);
  invalid.models[0] = ['src/assets/../outside.glb', 'a'.repeat(64)];
  assert.throws(() => validateSnapshot(invalid), /path\/hash/);
});

test('a snapshot hash that does not match the bytes is rejected', async t => {
  const { scope: current } = await fixture(t);
  current.snapshot.models[0][1] = '0'.repeat(64);
  await assert.rejects(verifyCorpus(current), /hash mismatch/);
});

test('another corpus, commit, configuration, config file or run is rejected', async t => {
  const { scope: current, report, reportPath } = await fixture(t);
  for (const key of Object.keys(current.context)) {
    const altered = structuredClone(report);
    altered.context[key] = 'other';
    await writeFile(reportPath, json(altered));
    await assert.rejects(loadRunReport(current), /mismatch/);
  }
});

test('duplicate report models, tampered analysis, skipped outputs and foreign paths fail', async t => {
  const { scope: current, report, reportPath } = await fixture(t);
  const duplicate = structuredClone(report);
  duplicate.models[1] = duplicate.models[0];
  await writeFile(reportPath, json(duplicate));
  await assert.rejects(loadRunReport(current), /Duplicate/);
  const invalid = structuredClone(report);
  invalid.analysisSha256 = '0'.repeat(64);
  await writeFile(reportPath, json(invalid));
  await assert.rejects(loadRunReport(current), /analysis hash/);
  const foreign = structuredClone(report);
  foreign.models.find(model => model.action === 'quantize').output =
    'docs/performance/evidence/old.glb';
  await writeFile(reportPath, json(foreign));
  await assert.rejects(loadRunReport(current), /Invalid or unsuccessful/);
  const skipped = structuredClone(report);
  skipped.models.find(model => model.action !== 'quantize').output = 'unexpected.glb';
  await writeFile(reportPath, json(skipped));
  await assert.rejects(loadRunReport(current), /Unexpected skipped output/);
});

test('output corruption fails preflight before any original is touched', async t => {
  const { scope: current, quantized, directory } = await fixture(t);
  await writeFile(path.join(directory, quantized.at(-1).output), 'corruption');
  await assert.rejects(stageAssets('apply', current), /Output hash mismatch/);
  assert.equal((await verifyCorpus(current)).count, current.snapshot.count);
  await assert.rejects(readFile(path.join(current.runRoot, 'asset-swap-state.json')), /ENOENT/);
});

test('a corpus change during a run is detected before anything is replaced', async t => {
  const { scope: current, directory, reopen } = await fixture(t);
  const lock = path.join(directory, 'scripts/3d/generated/active-swap.json');
  const untouched = path.join(directory, current.snapshot.models[1][0]);
  const original = await readFile(untouched);

  const added = path.join(directory, 'src/assets/fixture/added-meanwhile.glb');
  await writeFile(added, 'added while the run was open');
  await assert.rejects(stageAssets('apply', await reopen()), /additional/);
  await rm(added);

  await writeFile(untouched, 'edited while the run was open');
  await assert.rejects(stageAssets('apply', await reopen()), /hash mismatch/);
  await writeFile(untouched, original);

  await rm(untouched);
  await assert.rejects(stageAssets('apply', await reopen()), /missing/);
  await writeFile(untouched, original);

  assert.equal(await exists(lock), false);
  assert.equal(await exists(path.join(current.runRoot, 'asset-swap-state.json')), false);
  assert.equal((await stageAssets('apply', await reopen())).status, 'applied');
});

for (const count of [4, 15, 40]) {
  test(`partial failure, apply and restore work for a corpus of ${count} models`, async t => {
    const { scope: current, report, quantized, directory } = await fixture(t, { count });
    const result = await stageAssets('simulate-partial-failure', current);
    assert.equal(result.plannedReplacements, quantized.length);
    assert.equal(result.completedReplacements, Math.min(3, quantized.length));
    assert.equal(result.automaticRollback, 'succeeded');
    assert.equal((await verifyCorpus(current)).count, count);
    const applied = await stageAssets('apply', current);
    assert.equal(applied.replaced, quantized.length);
    assert.equal(applied.untouched, count - quantized.length);
    const status = await stageAssets('status', current);
    assert.equal(status.status, 'applied');
    assert.equal(status.corpusMatchesSnapshot, true);
    assert.equal((await verifyCorpus(current, { hashes: appliedHashes(report) })).count, count);
    await assert.rejects(stageAssets('apply', current));
    // Recovery must not depend on the report or generated outputs still existing.
    await rm(path.join(current.runRoot, 'run-report.json'));
    await rm(path.join(directory, quantized[0].output));
    const restored = await stageAssets('restore', current);
    assert.equal(restored.restoredFiles, quantized.length);
    assert.equal(restored.verifiedOriginals, count);
    assert.equal(restored.corpusMatchesSnapshot, true);
    assert.deepEqual(restored.externalChanges, { added: [], removed: [], modified: [] });
    const after = await stageAssets('status', current);
    assert.equal(after.status, 'originals-intact');
    assert.equal(after.verifiedOriginals, count);
    assert.equal((await verifyCorpus(current)).count, count);
  });
}

test('the real originals of the current corpus are restored byte for byte', realCorpus, async t => {
  const analysis = await analyzeCorpus();
  const models = [];
  for (const { model, action } of analysis.models) {
    models.push({ model, action, bytes: await readFile(path.join(root, model)) });
  }
  const { scope: current, quantized } = await fixture(t, { models });
  if (!quantized.length) return t.skip('The current corpus has no quantization candidates');
  assert.equal((await stageAssets('apply', current)).replaced, quantized.length);
  const restored = await stageAssets('restore', current);
  assert.equal(restored.restoredFiles, quantized.length);
  assert.equal(restored.verifiedOriginals, analysis.models.length);
  for (const [model, hash] of scope.snapshot.models) {
    assert.equal(await hashFile(path.join(current.root, model)), hash, model);
  }
});

test('restore succeeds and reports models added, removed or edited by others meanwhile', async t => {
  const { scope: current, quantized, directory, reopen } = await fixture(t);
  await stageAssets('apply', current);
  const controlled = new Set(quantized.map(model => model.model));
  const untouched = current.snapshot.models.map(([model]) => model).filter(m => !controlled.has(m));
  const added = 'src/assets/fixture/added-by-teammate.glb';
  await save(path.join(directory, added), 'new model');
  await rm(path.join(directory, untouched[0]));
  await writeFile(path.join(directory, untouched[1]), 'edited by a teammate');

  const restored = await stageAssets('restore', await reopen());
  assert.equal(restored.status, 'restored');
  assert.equal(restored.restoredFiles, quantized.length);
  assert.equal(restored.corpusMatchesSnapshot, false);
  assert.deepEqual(restored.externalChanges, {
    added: [added],
    removed: [untouched[0]],
    modified: [untouched[1]],
  });
  assert.equal(restored.verifiedOriginals, current.snapshot.count - 2);
  for (const model of quantized) {
    assert.equal(await hashFile(path.join(directory, model.model)), model.originalSha256);
  }
  // Other people's work is reported, never reverted.
  assert.equal(await readFile(path.join(directory, added), 'utf8'), 'new model');
  assert.equal(await exists(path.join(directory, untouched[0])), false);
  assert.equal(await readFile(path.join(directory, untouched[1]), 'utf8'), 'edited by a teammate');
  assert.equal(await exists(path.join(directory, 'scripts/3d/generated/active-swap.json')), false);
  const status = await stageAssets('status', await reopen());
  assert.equal(status.status, 'corpus-changed');
  assert.equal(status.corpusMatchesSnapshot, false);
  // The stale run still refuses to act on a corpus that is no longer its own.
  await assert.rejects(verifyCorpus(await reopen()), /paths mismatch/);
});

test('restore never overwrites a replaced file that someone else changed or deleted', async t => {
  const { scope: current, quantized, directory, reopen } = await fixture(t);
  await stageAssets('apply', current);
  const lock = path.join(directory, 'scripts/3d/generated/active-swap.json');
  const statePath = path.join(current.runRoot, 'asset-swap-state.json');
  const [edited, deleted, ...others] = quantized;
  await writeFile(path.join(directory, edited.model), 'work by another process');
  await rm(path.join(directory, deleted.model));

  await assert.rejects(stageAssets('restore', await reopen()), /Restore incomplete: 2 file/);
  assert.equal(
    await readFile(path.join(directory, edited.model), 'utf8'),
    'work by another process',
  );
  assert.equal(await exists(path.join(directory, deleted.model)), false);
  for (const model of others) {
    assert.equal(await hashFile(path.join(directory, model.model)), model.originalSha256);
  }
  const state = await readJson(statePath);
  assert.equal(state.status, 'restore-incomplete');
  assert.deepEqual(
    state.conflicts.map(conflict => conflict.model).sort(),
    [deleted.model, edited.model].sort(),
  );
  assert.equal(await exists(lock), true);
  for (const entry of state.entries) {
    assert.equal(await hashFile(path.join(directory, entry.backup)), entry.originalSha256);
  }
  const status = await stageAssets('status', await reopen());
  assert.equal(status.status, 'restore-incomplete');
  assert.equal(status.conflicts.length, 2);
  await assert.rejects(stageAssets('restore', await reopen()), /Restore incomplete/);

  // Once a person decides what each file should be, the same run finishes the recovery.
  for (const model of [edited, deleted]) {
    const entry = state.entries.find(item => item.model === model.model);
    await copyFile(path.join(directory, entry.backup), path.join(directory, model.model));
  }
  const restored = await stageAssets('restore', await reopen());
  assert.equal(restored.status, 'restored');
  assert.equal(restored.corpusMatchesSnapshot, true);
  assert.equal(restored.verifiedOriginals, current.snapshot.count);
  assert.equal(await exists(lock), false);
});

test('an interrupted copy made by the tool itself is restored, not treated as foreign', async t => {
  const { scope: current, quantized, directory, reopen } = await fixture(t);
  await stageAssets('apply', current);
  const statePath = path.join(current.runRoot, 'asset-swap-state.json');
  const state = await readJson(statePath);
  // Simulates a process killed halfway through writing one replacement.
  state.status = 'applying';
  state.inProgress = quantized[1].model;
  await writeFile(statePath, json(state));
  await writeFile(path.join(directory, quantized[1].model), 'truncated cop');
  const restored = await stageAssets('restore', await reopen());
  assert.equal(restored.status, 'restored');
  assert.equal(restored.corpusMatchesSnapshot, true);
  assert.equal(
    await hashFile(path.join(directory, quantized[1].model)),
    quantized[1].originalSha256,
  );
});

test('corrupted backup fails restore before copying any backup', async t => {
  const { scope: current, quantized, directory } = await fixture(t);
  await stageAssets('apply', current);
  const state = await readJson(path.join(current.runRoot, 'asset-swap-state.json'));
  const first = path.join(directory, state.entries[0].model);
  const before = await hashFile(first);
  await writeFile(path.join(directory, state.entries.at(-1).backup), 'corrupted backup');
  await assert.rejects(stageAssets('restore', current), /Backup hash mismatch/);
  assert.equal(await hashFile(first), before);
  assert.equal(before, quantized[0].outputSha256);
});

test('run directory cannot be reused and cross-run staging lock is enforced', async t => {
  const { scope: current, directory } = await fixture(t);
  await assert.rejects(initializeRun(current), /EEXIST/);
  await writeFile(
    path.join(directory, 'scripts/3d/generated/active-swap.json'),
    json({ ...current.context, runId: 'other' }),
  );
  await assert.rejects(stageAssets('apply', current), /EEXIST/);
  assert.equal((await verifyCorpus(current)).count, current.snapshot.count);
  await assert.rejects(stageAssets('restore', current), /mismatch/);
});

test('measurement accepts exact built mix and rejects stale built bytes at equal count', async t => {
  const { scope: current, report, quantized, directory } = await fixture(t);
  for (const model of report.models) {
    const destination = path.join(directory, 'dist/app/browser', model.model.slice('src/'.length));
    await mkdir(path.dirname(destination), { recursive: true });
    await copyFile(path.join(directory, model.output ?? model.model), destination);
  }
  const result = await measurementPreflight(current);
  assert.equal(result.originalGlbs.count, current.snapshot.count);
  assert.equal(result.optimizedGlbs.count, current.snapshot.count);
  await copyFile(
    path.join(directory, quantized[0].model),
    path.join(directory, 'dist/app/browser', quantized[0].model.slice('src/'.length)),
  );
  await assert.rejects(measurementPreflight(current), /hash mismatch/);
});

test('measurements identify a corpus that differs from the historical baseline', async t => {
  const { scope: current, directory } = await fixture(t);
  const historicalPath = path.join(
    directory,
    'docs/performance/evidence/t-08-3/corpus-analysis.json',
  );
  const sameModels = current.snapshot.models.map(([model, sha256]) => ({ model, sha256 }));
  await save(historicalPath, json({ models: sameModels }));
  const same = await compareWithHistoricalCorpus(current);
  assert.equal(same.sameCorpus, true);
  assert.equal(same.caveat, null);

  const historical = structuredClone(sameModels);
  const [removedNow] = historical.splice(0, 1, {
    model: 'src/assets/fixture/retired.glb',
    sha256: 'a'.repeat(64),
  });
  historical[1].sha256 = 'b'.repeat(64);
  await save(historicalPath, json({ models: historical }));
  const different = await compareWithHistoricalCorpus(current);
  assert.equal(different.sameCorpus, false);
  assert.deepEqual(different.added, [removedNow.model]);
  assert.deepEqual(different.removed, ['src/assets/fixture/retired.glb']);
  assert.deepEqual(different.modified, [historical[1].model]);
  assert.equal(different.historicalModels, historical.length);
  assert.equal(different.currentModels, current.snapshot.count);
  assert.match(different.caveat, /not attributable solely to the optimization/);
});

test(
  'the repository corpus is compared with the historical T-08.3 record without altering it',
  realCorpus,
  async () => {
    const comparison = await compareWithHistoricalCorpus(scope);
    assert.equal(comparison.currentModels, scope.snapshot.count);
    assert.equal(comparison.sameCorpus, comparison.caveat === null);
    assert.equal(
      comparison.currentModels,
      comparison.historicalModels + comparison.added.length - comparison.removed.length,
    );
  },
);

test('sample mode explains which reference models left the corpus', () => {
  const reference = [
    'src/assets/roadmap/world-3d/Assets/House/Desert/desert_voxel_low_poly.glb',
    'src/assets/roadmap/world-3d/Assets/Space/Nodes/earth-dec.glb',
    'src/assets/roadmap/world/Hexagon/Assets/gltf/decoration/nature/snowman.glb',
  ];
  const models = reference.map(model => ({ model, action: 'quantize' }));
  assert.deepEqual(
    correctiveSampleCandidates(models).map(model => model.model),
    reference,
  );
  assert.throws(
    () => correctiveSampleCandidates(models.slice(1)),
    error =>
      /no longer in the current corpus/.test(error.message) && error.message.includes(reference[0]),
  );
  const reclassified = structuredClone(models);
  reclassified[2].action = 'manual-review';
  assert.throws(() => correctiveSampleCandidates(reclassified), /no longer classified/);
});

async function snapshot(directory) {
  const files = {};
  for (const entry of await readdir(directory, { withFileTypes: true })) {
    const file = path.join(directory, entry.name);
    if (entry.isDirectory()) Object.assign(files, await snapshot(file));
    else files[relative(root, file)] = await hashFile(file);
  }
  return files;
}

test(
  'dry-run writes nothing; historical evidence and configuration remain byte-identical',
  realCorpus,
  async () => {
    const directories = ['src/assets', 'docs/performance/evidence', 'scripts/3d'];
    const before = await Promise.all(
      directories.map(directory => snapshot(path.join(root, directory))),
    );
    const output = execFileSync(
      process.execPath,
      ['scripts/3d/optimize-glb-corpus.mjs', 'dry-run', '--run-id', 'read-only-test'],
      { cwd: root, encoding: 'utf8', maxBuffer: 16 * 1024 * 1024 },
    );
    assert.ok(output.includes(`${scope.snapshot.count} GLB`));
    assert.ok(output.includes(scope.snapshot.commit));
    const planned = output.split(/\r?\n/).filter(line => line.includes('src/assets/')).length;
    assert.equal(planned, scope.snapshot.count);
    const after = await Promise.all(
      directories.map(directory => snapshot(path.join(root, directory))),
    );
    assert.deepEqual(after, before);
    const historicalFiles = execFileSync(
      'git',
      ['ls-files', 'docs/performance/evidence', 'scripts/3d/gltf-transform.config.mjs'],
      { cwd: root, encoding: 'utf8' },
    )
      .trim()
      .split(/\r?\n/);
    for (const file of historicalFiles) {
      const baseline = execFileSync('git', ['show', 'HEAD:' + file], {
        cwd: root,
        maxBuffer: 16 * 1024 * 1024,
      });
      const actual = await readFile(path.join(root, file));
      // Git checkout may use CRLF for text; binary assets must be byte-identical.
      if (/\.(json|md|mjs|html)$/.test(file) || file.endsWith('.gitignore')) {
        assert.equal(
          actual.toString().replaceAll('\r\n', '\n'),
          baseline.toString().replaceAll('\r\n', '\n'),
          file,
        );
      } else assert.deepEqual(actual, baseline, file);
    }
  },
);

test('gallery attribution simulation remains read-only and separates Space', () => {
  const output = execFileSync(
    process.execPath,
    ['scripts/3d/validate-frontend-glb.mjs', 'simulate-gallery-attribution'],
    { cwd: root, encoding: 'utf8' },
  );
  assert.match(output, /gallery events remain separate from Space/);
});

test('context equality checks every identity field', async t => {
  const { scope: current } = await fixture(t);
  assert.doesNotThrow(() => assertContext(current.context, current));
  for (const key of Object.keys(current.context)) {
    assert.throws(
      () => assertContext({ ...current.context, [key]: 'other' }, current),
      new RegExp(key),
    );
  }
});

test('isolated harness mappings redirect historical paths only into the selected run', async t => {
  const { scope: current, report, quantized } = await fixture(t);
  const routes = isolatedOutputRoutes(report);
  assert.equal(Object.keys(routes).length, quantized.length);
  for (const model of quantized) {
    const historical =
      '/docs/performance/evidence/t-08-3/generated/' +
      model.model.slice('src/assets/'.length).replace(/\.glb$/, '.quantized.glb');
    assert.equal(
      routes[historical],
      '/' + relative(current.root, expectedOutput(current, model.model)),
    );
  }
});

test('top-level report configuration and failed structural checks are rejected', async t => {
  const { scope: current, report, reportPath } = await fixture(t);
  const other = structuredClone(report);
  other.configurationSha256 = 'another-configuration';
  await writeFile(reportPath, json(other));
  await assert.rejects(loadRunReport(current), /configuration mismatch/);
  const failed = structuredClone(report);
  failed.models.find(model => model.action === 'quantize').structuralChecks.trianglesEqual = false;
  await writeFile(reportPath, json(failed));
  await assert.rejects(loadRunReport(current), /Invalid or unsuccessful/);
});

test('HTTP corpus preflight rejects missing or changed served assets', async t => {
  const { scope: current, directory } = await fixture(t);
  let mode = 'valid';
  const server = createServer(async (request, response) => {
    if (mode === 'missing') {
      response.writeHead(404);
      response.end();
      return;
    }
    const file = path.join(
      directory,
      'src',
      decodeURIComponent(new URL(request.url, 'http://localhost').pathname),
    );
    response.end(mode === 'changed' ? 'wrong model' : await readFile(file));
  });
  await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
  t.after(
    () =>
      new Promise(resolve => {
        server.closeAllConnections();
        server.close(resolve);
      }),
  );
  const url = 'http://127.0.0.1:' + server.address().port;
  await verifyServedCorpus(current, undefined, url);
  mode = 'changed';
  await assert.rejects(verifyServedCorpus(current, undefined, url), /hash mismatch/);
  mode = 'missing';
  await assert.rejects(verifyServedCorpus(current, undefined, url), /HTTP 404/);
});

test('failed recovery-state progress writes do not prevent restoring originals', async t => {
  const { scope: current, directory } = await fixture(t);
  await stageAssets('apply', current);
  const temporaryState = path.join(current.runRoot, 'asset-swap-state.json.tmp');
  await mkdir(temporaryState);
  // Both progress and final state writes fail. The actual recovery must still run.
  await assert.rejects(stageAssets('restore', current), /EISDIR|EPERM|EACCES/);
  assert.equal((await verifyCorpus(current)).count, current.snapshot.count);
  assertContext(
    await readJson(path.join(directory, 'scripts/3d/generated/active-swap.json')),
    current,
  );
  // Once the write obstruction is removed, the retained plan can finish normally.
  await rm(temporaryState, { recursive: true });
  const result = await stageAssets('restore', current);
  assert.equal(result.verifiedOriginals, current.snapshot.count);
});

test('artifact writes reject historical destinations, symlinks and oversized JSON', async t => {
  const { scope: current, directory } = await fixture(t);
  const historicalRoot = path.join(directory, 'docs/performance/evidence');
  const historicalFile = path.join(historicalRoot, 'preserved.json');
  await save(historicalFile, '{"historical":true}\n');
  const before = await hashFile(historicalFile);
  await assert.rejects(assertRunArtifact(current, historicalFile, '{}'), /escapes/);
  const linked = path.join(current.runRoot, 'linked');
  await symlink(historicalRoot, linked, process.platform === 'win32' ? 'junction' : 'dir');
  await assert.rejects(
    assertRunArtifact(current, path.join(linked, 'preserved.json'), '{}'),
    /Symbolic link/,
  );
  const output = path.join(current.runRoot, 'new-report.json');
  await assert.rejects(
    assertRunArtifact(current, output, json({ data: 'x'.repeat(1024 * 1024) })),
    /over 1 MiB/,
  );
  await assertRunArtifact(current, output, '{"compact":true}\n');
  assert.equal(await hashFile(historicalFile), before);
  await assert.rejects(readFile(output), /ENOENT/);
});
