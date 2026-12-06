/**
 * Demo of the IDE hardening (IDE-009, IDE-016, RUN-005, CON-110) against the real Docker daemon:
 * `npm run demo:ide-egress` (needs Docker; builds the three dev images, which is cheap when cached).
 *
 * It starts a session the way the app does (the IDE on two `--internal` networks: one shared with
 * the toolchains and one dedicated to its proxy and gateway; the editor published only by the editor
 * gateway; one allowlist proxy to the backend) and then tries, from
 * INSIDE the IDE container as the student, to get out: the internet, DNS, the Docker host, other
 * networks and containers. Only the backend, through the proxy, gets through; everything else is
 * blocked, and the blocked attempts show up as `EGRESS_BLOCKED` events with `origin: IDE`. The same
 * checks run in `npm run test:integration` (ide-egress.integration.test.ts).
 *
 * The "backend" is a throwaway server on this machine's loopback, reached through the development
 * exception (`host.docker.internal`, allowed only because the app is unpackaged).
 */
import { randomBytes } from 'node:crypto';
import type { RunEvent } from '@tpi/contracts';
import { createDevIdeImageSource } from '../src/main/adapters/dev-ide-image';
import { ideResourceNames } from '../src/main/adapters/docker-ide-provider';
import { createDockerProbe } from '../src/main/adapters/docker-probe';
import { runCommand } from '../src/main/adapters/exec';
import { createIdeRuntime } from '../src/main/runtime';
import { docker } from './support/docker-cli';
import {
  decoyPrefix,
  leftoversOf,
  runIdeEgressChecks,
  startDecoys,
  startHostBackend,
  type CheckResult,
  type Decoys,
  type HostBackend,
} from './support/ide-egress-checks';

const sessionId = `demoi${randomBytes(3).toString('hex')}`;
const names = ideResourceNames(sessionId);
const events: RunEvent[] = [];

const line = (text = ''): void => {
  process.stdout.write(`${text}\n`);
};
const title = (text: string): void => {
  line();
  line(`== ${text}`);
};

const IMAGES: readonly (readonly [string, string])[] = [
  ['tpi-ide:dev', 'images/ide'],
  ['tpi-egress-proxy:dev', 'images/egress-proxy'],
  ['tpi-editor-gateway:dev', 'images/editor-gateway'],
];

function printTable(results: readonly CheckResult[]): void {
  const widths = { id: 7, status: 6, title: 96 };
  const clip = (text: string, width: number): string =>
    text.length > width ? `${text.slice(0, width - 1)}~` : text.padEnd(width);
  line(`${'CHECK'.padEnd(widths.id)}  ${'RESULT'.padEnd(widths.status)}  WHAT`);
  line('-'.repeat(widths.id + widths.status + widths.title + 4));
  let group = '';
  for (const result of results) {
    if (result.group !== group) {
      group = result.group;
      line(`[${group}]`);
    }
    line(
      `${result.id.padEnd(widths.id)}  ${(result.ok ? 'PASS' : 'FAIL').padEnd(widths.status)}  ${clip(result.title, widths.title)}`,
    );
    line(`${' '.repeat(widths.id + widths.status + 4)}${result.detail}`);
  }
  const failed = results.filter((r) => !r.ok).length;
  line('-'.repeat(widths.id + widths.status + widths.title + 4));
  line(`PASS ${String(results.length - failed)}   FAIL ${String(failed)}`);
}

async function main(): Promise<void> {
  const deps = { platform: process.platform, run: runCommand };
  if (!(await createDockerProbe(deps).ping())) {
    line('No Docker daemon is reachable. Start Docker and run the demo again.');
    process.exitCode = 1;
    return;
  }

  title('Building the dev images (cached layers make this quick)');
  for (const [tag, context] of IMAGES) {
    await docker('build', '--quiet', '--tag', tag, context);
    line(
      `  ${tag}  ${(await docker('image', 'inspect', '--format', '{{.Id}}', tag)).slice(0, 19)}`,
    );
  }

  let backend: HostBackend | undefined;
  let decoys: Decoys | undefined;
  let runtime: ReturnType<typeof createIdeRuntime> | undefined;
  try {
    title('Setting the scene');
    backend = await startHostBackend();
    decoys = await startDecoys(decoyPrefix());
    line(`  "backend": throwaway HTTP server on this machine, 127.0.0.1:${String(backend.port)}`);
    line(
      `  decoys   : a container on another network (${decoys.otherNetworkIp}) and one on the default bridge (${decoys.defaultBridgeIp})`,
    );

    title(`Starting the IDE session "${sessionId}" the way the app does`);
    runtime = createIdeRuntime({
      image: createDevIdeImageSource({
        run: runCommand,
        contextDir: 'images/ide',
        buildIfMissing: true,
      }),
      apiGatewayUrl: `http://localhost:${String(backend.port)}`,
      // The app is "unpackaged" in this demo: only then may a loopback backend be reached.
      developmentEgressException: true,
      egressWindowMs: 1_000,
      onRunEvent: (event) => events.push(event),
    });
    line(`  IDE egress policy : ${JSON.stringify(runtime.ideEgressPolicy)}`);
    const ide = await runtime.provider.start({ sessionId });
    line(`  editor            : ${ide.url}   (published by the editor gateway, not by the IDE)`);
    const rows = await docker(
      'ps',
      '--filter',
      `label=tpi.session=${sessionId}`,
      '--format',
      '  {{.Names}}\t{{.Ports}}',
    );
    line('  containers and published ports:');
    line(rows);
    const networks = await docker(
      'network',
      'ls',
      '--filter',
      `label=tpi.session=${sessionId}`,
      '--format',
      '{{.Name}}',
    );
    for (const network of networks.split('\n')) {
      const internal = await docker('network', 'inspect', '--format', '{{.Internal}}', network);
      const members = await docker(
        'network',
        'inspect',
        '--format',
        '{{range .Containers}}{{.Name}} {{end}}',
        network,
      );
      line(`  network ${network}  Internal=${internal}  members: ${members || '-'}`);
    }

    title('Trying to get out from inside the IDE, as the student (docker exec -u 1000)');
    const results = await runIdeEgressChecks({
      sessionId,
      ide,
      backend,
      decoys,
      events,
      toolchainEgress: runtime.egress,
    });
    printTable(results);

    title('EGRESS_BLOCKED events the app received (what the log/panel shows, origin IDE)');
    for (const event of events) {
      if (event.type === 'EGRESS_BLOCKED') line(`  ${JSON.stringify(event)}`);
    }
    process.exitCode = results.some((r) => !r.ok) ? 1 : 0;
  } finally {
    title('Tearing the session down');
    if (runtime !== undefined) {
      const report = await runtime.provider.shutdown(sessionId).catch((error: unknown) => {
        line(`  shutdown failed: ${error instanceof Error ? error.message : String(error)}`);
        return undefined;
      });
      if (report !== undefined) {
        line(`  removed containers: ${report.removed.containers.join(', ') || '-'}`);
        line(`  removed networks  : ${report.removed.networks.join(', ') || '-'}`);
        line(`  removed volumes   : ${report.removed.volumes.join(', ') || '-'}`);
        line(`  kept (workspace)  : ${report.preservedVolumes.join(', ') || '-'}`);
      }
      const left = await leftoversOf(sessionId);
      line(
        `  still carrying the session label: containers [${left.containers.join(', ') || '-'}], networks [${left.networks.join(', ') || '-'}], volumes [${left.volumes.join(', ') || '-'}]`,
      );
      // The workspace is kept by design; the demo removes its own.
      await runtime.engine.removeVolume(names.workspace).catch(() => undefined);
      await runtime.engine.removeVolume(names.backing).catch(() => undefined);
      line(`  demo workspace volumes removed: ${names.workspace}, ${names.backing}`);
    }
    await decoys?.remove().catch(() => undefined);
    await backend?.close().catch(() => undefined);
  }
}

main().catch((error: unknown) => {
  process.stderr.write(`${error instanceof Error ? error.message : String(error)}\n`);
  process.exitCode = 1;
});
