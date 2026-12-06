/**
 * Demo of the fixture repository provisioner against the real Docker daemon:
 * `npm run demo:repository`.
 *
 * It creates a scratch workspace volume, asks the fixture provisioner for the repository twice
 * (`provisioned`, then `already-present`), lists what landed in the volume and removes everything it
 * created. With a failure script it shows the typed failures instead:
 *
 *   TPI_DEV_PROVISIONER_SCRIPT=unavailable:30 npm run demo:repository
 *
 * (`reason`, `reason:retryAfterSec`, `reason*N`, comma separated; see `parseFailureScript`.) Needs the
 * development IDE image (`npm run ide:build`).
 */
import { randomBytes } from 'node:crypto';
import { resolve } from 'node:path';
import { parsePinnedImage } from '@tpi/contracts';
import {
  attemptLabels,
  createCancellationToken,
  sessionLabels,
  workspaceVolumeLabels,
  type ProvisionOutcome,
  type ProvisionRequest,
} from '@tpi/core';
import { createDevIdeImageSource } from '../src/main/adapters/dev-ide-image';
import { createDockerEngine } from '../src/main/adapters/docker-engine';
import { createDockerProbe } from '../src/main/adapters/docker-probe';
import { runCommand } from '../src/main/adapters/exec';
import {
  createFixtureRepositoryProvisioner,
  parseFailureScript,
} from '../src/main/adapters/fixture-repository-provisioner';
import { docker } from './support/docker-cli';

/** Relative to the repository root, where `npm run` starts (like the image contexts of the other demos). */
const FIXTURE_DIR = resolve('mock-server/fixtures/repository/default');

const deps = { platform: process.platform, run: runCommand };
const engine = createDockerEngine(deps);

const suffix = randomBytes(3).toString('hex');
const sessionId = `tpiw8a-demo-${suffix}`;
const attemptKey = `a-demo-${suffix}`;
const volume = `${sessionId}-ws`;

const line = (text = ''): void => {
  process.stdout.write(`${text}\n`);
};

const describeOutcome = (outcome: ProvisionOutcome): string =>
  outcome.kind === 'failed'
    ? `failed: ${outcome.reason} (retryable=${String(outcome.retryable)}${outcome.retryAfterSec === undefined ? '' : `, retry after ${String(outcome.retryAfterSec)} s`})${outcome.detail === undefined ? '' : `, log detail: ${outcome.detail}`}`
    : `${outcome.kind}${outcome.headCommit === undefined ? '' : ` at ${outcome.headCommit.slice(0, 12)}`}`;

async function main(): Promise<void> {
  if (!(await createDockerProbe(deps).ping())) {
    line('No Docker daemon is reachable. Start Docker and run the demo again.');
    process.exitCode = 1;
    return;
  }
  const imageRef = await createDevIdeImageSource({
    run: runCommand,
    contextDir: 'images/ide',
    buildIfMissing: false,
  }).resolve();
  const parsed = parsePinnedImage(imageRef);
  if (!parsed.ok) throw new Error(parsed.error);

  const script = process.env['TPI_DEV_PROVISIONER_SCRIPT'] ?? '';
  const provisioner = createFixtureRepositoryProvisioner({
    fixtureDir: FIXTURE_DIR,
    failureScript: parseFailureScript(script),
  });
  line(`Provisioner "${provisioner.kind}", scratch volume "${volume}"`);
  line(script === '' ? '  no failure script' : `  failure script: ${script}`);

  try {
    await engine.createVolume({
      name: volume,
      labels: attemptLabels(sessionId, attemptKey, workspaceVolumeLabels(sessionId)),
    });
    const request: ProvisionRequest = {
      sessionId,
      attemptKey,
      repo: { url: 'http://127.0.0.1:18080/git/repo.git', branch: 'main' },
      workspace: { volume, mountPath: '/workspace', owner: { uid: 1000, gid: 1000 } },
      credentials: { token: () => Promise.resolve('demo-token-never-sent-anywhere') },
      context: {
        engine,
        ideImage: parsed.value,
        backendOrigin: 'http://127.0.0.1:18080',
        packaged: false,
      },
    };

    const calls = Math.max(2, parseFailureScript(script).length + 2);
    for (let i = 1; i <= calls; i += 1) {
      const outcome = await provisioner.provision(request, {
        signal: createCancellationToken(),
        onProgress: (progress) => {
          line(`    progress: ${JSON.stringify(progress)}`);
        },
      });
      line(`  call ${String(i)}: ${describeOutcome(outcome)}`);
    }

    line();
    line('== What is in the volume (a throw-away container lists it)');
    const listing = await docker(
      'run',
      '--rm',
      '--network',
      'none',
      '--user',
      '1000:1000',
      '--label',
      `tpi.session=${sessionId}`,
      '--mount',
      `type=volume,source=${volume},target=/workspace`,
      '--entrypoint',
      '/bin/sh',
      imageRef,
      '-c',
      'cd /workspace && ls -la && export HOME=/tmp && git log --oneline && git remote -v',
    );
    for (const text of listing.split('\n')) line(`  ${text}`);
  } finally {
    // Only what this demo created.
    const filter = { labels: sessionLabels(sessionId) };
    for (const c of await engine.listContainers(filter).catch(() => [])) {
      await engine.removeContainer(c.id, { force: true }).catch(() => undefined);
    }
    await engine.removeVolume(volume).catch(() => undefined);
    line();
    line('Removed the scratch volume; nothing else was touched.');
  }
}

main().catch((error: unknown) => {
  line(`Demo failed: ${error instanceof Error ? error.message : 'unknown error'}`);
  process.exitCode = 1;
});
