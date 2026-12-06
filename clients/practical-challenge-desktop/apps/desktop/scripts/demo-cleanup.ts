/**
 * Demo of session-scoped cleanup against the real Docker daemon: `npm run demo:cleanup`.
 *
 * It creates a fake session with labelled resources plus one unrelated container, prints what
 * exists, runs the cleanup and prints what remains. It removes only what it created.
 */
import { randomBytes } from 'node:crypto';
import {
  createSessionResourceCleaner,
  sessionLabels,
  workspaceVolumeLabels,
  type ContainerEnginePort,
} from '@tpi/core';
import { createDockerEngine } from '../src/main/adapters/docker-engine';
import { createDockerProbe } from '../src/main/adapters/docker-probe';
import { runCommand } from '../src/main/adapters/exec';
import { docker } from './support/docker-cli';

const ALPINE_DIGEST = 'sha256:d9e853e87e55526f6b2917df91a2115c36dd7c696a35be12163d44e6e2a4b6bc';
const ALPINE = `alpine@${ALPINE_DIGEST}` as const;

const deps = { platform: process.platform, run: runCommand };
const engine = createDockerEngine(deps);
const cleaner = createSessionResourceCleaner(engine);

const suffix = randomBytes(3).toString('hex');
const sessionId = `demo-${suffix}`;
const unrelated = `tpi-demo-unrelated-${suffix}`;
const unrelatedNet = `tpi-demo-unrelated-net-${suffix}`;
const names = {
  net: `tpi-${sessionId}-net`,
  ws: `tpi-${sessionId}-workspace`,
  tmp: `tpi-${sessionId}-scratch`,
  ide: `tpi-${sessionId}-ide`,
  toolchain: `tpi-${sessionId}-toolchain`,
};

const line = (text = ''): void => {
  process.stdout.write(`${text}\n`);
};
const title = (text: string): void => {
  line();
  line(`== ${text}`);
};

async function printSession(id: string): Promise<void> {
  const filter = { labels: sessionLabels(id) };
  const [containers, networks, volumes] = await Promise.all([
    engine.listContainers(filter),
    engine.listNetworks(filter),
    engine.listVolumes(filter),
  ]);
  if (containers.length + networks.length + volumes.length === 0) {
    line('  (nothing carries the label)');
  }
  for (const c of containers) line(`  container  ${c.name.padEnd(34)} ${c.state}`);
  for (const n of networks) line(`  network    ${n.name}`);
  for (const v of volumes) {
    const role = v.labels['tpi.role'];
    line(`  volume     ${v.name.padEnd(34)} ${role === undefined ? '' : `role=${role}`}`);
  }
}

async function printUnrelated(): Promise<void> {
  const state = await docker(
    'ps',
    '-a',
    '--filter',
    `name=^${unrelated}$`,
    '--format',
    '{{.Names}}\t{{.Status}}',
  );
  line(
    state === ''
      ? '  (the unrelated container is gone)'
      : `  container  ${state.replace('\t', '  ')}`,
  );
  const net = await docker(
    'network',
    'ls',
    '--filter',
    `name=^${unrelatedNet}$`,
    '--format',
    '{{.Name}}',
  );
  line(net === '' ? '  (the unrelated network is gone)' : `  network    ${net}`);
}

async function tidyUp(engineToUse: ContainerEnginePort): Promise<void> {
  // Only what this demo created: the kept workspace volume and the unrelated resources.
  for (const step of [
    () => cleaner.cleanup(sessionId),
    () => engineToUse.removeVolume(names.ws),
    () => docker('rm', '-f', unrelated),
    () => docker('network', 'rm', unrelatedNet),
  ]) {
    try {
      await step();
    } catch {
      // already gone
    }
  }
}

async function main(): Promise<void> {
  if (!(await createDockerProbe(deps).ping())) {
    line('No Docker daemon is reachable. Start Docker and run the demo again.');
    process.exitCode = 1;
    return;
  }
  const version = await engine.version();
  line(
    `Docker ${version.engineVersion} (${version.os}/${version.arch}), demo session "${sessionId}"`,
  );

  try {
    title('Preparing: pull alpine by digest and create resources');
    await engine.pullByDigest(ALPINE, ALPINE_DIGEST);
    line(`  pulled and verified ${ALPINE}`);

    await engine.createNetwork({
      name: names.net,
      internal: true,
      labels: sessionLabels(sessionId),
    });
    await engine.createVolume({ name: names.ws, labels: workspaceVolumeLabels(sessionId) });
    await engine.createVolume({ name: names.tmp, labels: sessionLabels(sessionId) });
    for (const name of [names.ide, names.toolchain]) {
      const id = await engine.createContainer({
        name,
        image: ALPINE,
        user: '10001:10001',
        command: ['sleep', '600'],
        network: names.net,
        labels: sessionLabels(sessionId),
        readOnlyRootFs: true,
        dropAllCapabilities: true,
        noNewPrivileges: true,
        limits: { cpus: 0.5, memoryMb: 64, pids: 64 },
      });
      await engine.startContainer(id);
    }
    // A student's own container: no tpi.session label, so cleanup must not touch it.
    await docker('run', '-d', '--name', unrelated, ALPINE, 'sleep', '600');
    await docker('network', 'create', unrelatedNet);

    title(`BEFORE cleanup: resources labelled tpi.session=${sessionId}`);
    await printSession(sessionId);
    title('BEFORE cleanup: unrelated resources (no label)');
    await printUnrelated();

    title('Crash recovery scan (any session)');
    const leftovers = await cleaner.scanLeftovers();
    for (const s of leftovers) {
      line(
        `  session ${s.sessionId}: ${String(s.containers.length)} container(s), ${String(s.networks.length)} network(s), ${String(s.volumes.length)} volume(s)${s.running ? ', running' : ''}`,
      );
    }

    title(`Running cleanup for session "${sessionId}"`);
    const report = await cleaner.cleanup(sessionId);
    line(`  removed containers: ${report.removed.containers.join(', ') || '-'}`);
    line(`  removed networks:   ${report.removed.networks.join(', ') || '-'}`);
    line(`  removed volumes:    ${report.removed.volumes.join(', ') || '-'}`);
    line(`  kept (workspace):   ${report.preservedVolumes.join(', ') || '-'}`);
    line(`  failures:           ${String(report.failures.length)}`);

    title(`AFTER cleanup: resources labelled tpi.session=${sessionId}`);
    await printSession(sessionId);
    title('AFTER cleanup: unrelated resources (no label)');
    await printUnrelated();
  } finally {
    title('Tidying up what the demo created (workspace volume and unrelated resources)');
    await tidyUp(engine);
    line('  done');
  }
}

main().catch((error: unknown) => {
  process.stderr.write(`${error instanceof Error ? error.message : String(error)}\n`);
  process.exitCode = 1;
});
