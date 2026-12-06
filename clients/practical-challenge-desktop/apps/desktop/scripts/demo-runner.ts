/**
 * Demo of the Toolchain Runner and the IDE-to-Runner bridge against the real Docker daemon:
 * `npm run demo:runner` (needs the IDE image: `npm run ide:build`, and Maven Central for the build).
 *
 * It starts an IDE session through the app's own wiring (the same runtime the Electron app uses),
 * copies a tiny Maven project into the workspace, then does what a student would do in the IDE
 * terminal: runs `tpi-run maven test` INSIDE the IDE container (which has no Docker CLI or
 * socket). A hardened Maven container runs it on the same workspace volume and its output streams
 * back live. It prints the RUN events and the run log, then tears the session down.
 */
import { randomBytes } from 'node:crypto';
import { readFileSync } from 'node:fs';
import { join } from 'node:path';
import type { RunEvent } from '@tpi/contracts';
import type { RunSummary } from '@tpi/core';
import { createDevIdeImageSource } from '../src/main/adapters/dev-ide-image';
import { createDockerProbe } from '../src/main/adapters/docker-probe';
import { ideResourceNames } from '../src/main/adapters/docker-ide-provider';
import { interactiveCommand, runCommand, streamCommand } from '../src/main/adapters/exec';
import { createIdeRuntime } from '../src/main/runtime';
import { docker } from './support/docker-cli';

const sessionId = `demo${randomBytes(3).toString('hex')}`;
const names = ideResourceNames(sessionId);
const events: RunEvent[] = [];
const updates: RunSummary[] = [];

const line = (text = ''): void => {
  process.stdout.write(`${text}\n`);
};
const title = (text: string): void => {
  line();
  line(`== ${text}`);
};

/** Writes a file into the workspace as the student, the way the IDE would. */
async function putFile(path: string, content: string): Promise<void> {
  const handle = interactiveCommand(
    'docker',
    [
      'exec',
      '--interactive',
      '--user',
      '1000:1000',
      names.container,
      'sh',
      '-c',
      'mkdir -p "$(dirname "$1")" && cat > "$1"',
      'sh',
      path,
    ],
    { onStdout: () => undefined, onStderr: () => undefined },
  );
  handle.write(content);
  handle.endInput();
  const result = await handle.done;
  if (result.failure !== undefined) throw new Error(`could not write ${path}`);
}

/** One-line summary of the toolchain container, taken while the run is in flight. */
async function describeToolchain(): Promise<string | undefined> {
  const name = (
    await docker(
      'ps',
      '--filter',
      `label=tpi.session=${sessionId}`,
      '--filter',
      'label=tpi.role=toolchain',
      '--format',
      '{{.Names}}',
    )
  ).split('\n')[0];
  if (name === undefined || name === '') return undefined;
  const [info] = JSON.parse(await docker('inspect', name)) as {
    Config: { User: string; Image: string };
    HostConfig: {
      CapDrop: string[] | null;
      SecurityOpt: string[] | null;
      Privileged: boolean;
      NetworkMode: string;
      ReadonlyRootfs: boolean;
      Memory: number;
      PidsLimit: number;
    };
    Mounts: { Type: string; Name?: string; Destination: string }[];
  }[];
  if (info === undefined) return undefined;
  const mounts = info.Mounts.map((m) => `${m.Type}:${m.Name ?? ''}${m.Destination}`).join(' ');
  return [
    `  container   ${name}`,
    `  image       ${info.Config.Image}`,
    `  user        ${info.Config.User}   cap-drop=${(info.HostConfig.CapDrop ?? []).join(',')}   security-opt=${(info.HostConfig.SecurityOpt ?? []).join(',')}`,
    `  privileged  ${String(info.HostConfig.Privileged)}   read-only rootfs=${String(info.HostConfig.ReadonlyRootfs)}   network=${info.HostConfig.NetworkMode}`,
    `  limits      memory=${String(Math.round(info.HostConfig.Memory / 2 ** 20))}MiB pids=${String(info.HostConfig.PidsLimit)}`,
    `  mounts      ${mounts}`,
  ].join('\n');
}

/** What the student types in the IDE terminal: a command run in the IDE container, streamed. */
function inIde(command: readonly string[], cwd: string): Promise<number | null> {
  const handle = streamCommand(
    'docker',
    ['exec', '--user', '1000:1000', '--workdir', cwd, names.container, ...command],
    {
      onStdout: (chunk) => process.stdout.write(chunk),
      onStderr: (chunk) => process.stdout.write(chunk),
    },
  );
  return handle.done.then((result) => result.exitCode);
}

async function main(): Promise<void> {
  const deps = { platform: process.platform, run: runCommand };
  if (!(await createDockerProbe(deps).ping())) {
    line('No Docker daemon is reachable. Start Docker and run the demo again.');
    process.exitCode = 1;
    return;
  }
  const image = createDevIdeImageSource({
    run: runCommand,
    contextDir: join('images', 'ide'),
    buildIfMissing: false,
  });
  try {
    await image.resolve();
  } catch {
    line('The IDE image tpi-ide:dev is missing. Build it with "npm run ide:build" and retry.');
    process.exitCode = 1;
    return;
  }

  const runtime = createIdeRuntime({
    image,
    onRunEvent: (event) => events.push(event),
    onRunUpdate: (summary) => updates.push(summary),
    onWarning: (message) => {
      line(`[bridge warning] ${message}`);
    },
  });
  const { provider } = runtime;

  try {
    title(`Starting the IDE session "${sessionId}" through the app wiring`);
    const ide = await provider.start({
      sessionId,
      onProgress: (step) => {
        line(`  step: ${step}`);
      },
    });
    line(`  IDE container ${names.container} is up at ${ide.url} (the Runner bridge is attached)`);

    title('In the IDE container: there is no Docker, only the Runner client');
    await inIde(['sh', '-c', 'command -v docker || echo "docker: not found (as required)"'], '/');
    await inIde(['sh', '-c', 'ls /var/run/docker.sock 2>&1 | head -1'], '/');
    await inIde(
      ['sh', '-c', 'echo "tpi-run -> $(command -v tpi-run); mvn shim -> $(command -v mvn)"'],
      '/',
    );

    title('Copying the sample project into the workspace (as the student)');
    const sample = join('images', 'ide', 'samples', 'hello-maven');
    for (const file of [
      'pom.xml',
      'src/main/java/ar/edu/utn/tpi/sample/Greeter.java',
      'src/test/java/ar/edu/utn/tpi/sample/GreeterTest.java',
    ]) {
      await putFile(`/workspace/hello-maven/${file}`, readFileSync(join(sample, file), 'utf8'));
      line(`  /workspace/hello-maven/${file}`);
    }

    title('student@ide:/workspace/hello-maven$ tpi-run maven test');
    const watcher = (async (): Promise<string | undefined> => {
      for (let i = 0; i < 600; i += 1) {
        const found = await describeToolchain().catch(() => undefined);
        if (found !== undefined) return found;
        await new Promise((resolve) => setTimeout(resolve, 250));
      }
      return undefined;
    })();
    const exitCode = await inIde(['tpi-run', 'maven', 'test'], '/workspace/hello-maven');
    line();
    line(`(tpi-run exited with status ${String(exitCode)})`);

    title('The toolchain container, as inspected while the build was running');
    line((await watcher) ?? '  (the run was too short to catch the container)');

    title('RUN events handed to onRunEvent (CON-104)');
    for (const event of events) line(`  ${JSON.stringify(event)}`);

    title('Run log (what the Runner panel shows)');
    for (const run of provider.runs()) {
      const exit = run.exitCode === undefined || run.exitCode === null ? '-' : String(run.exitCode);
      line(
        `  ${run.runId}  ${run.alias}  ${run.kind}  "${run.command}"  ${run.status}  exit=${exit}  ${String(Math.round(run.durationMs ?? 0))}ms  ${run.terminatedBy ?? ''}`,
      );
    }
    line(`  (${String(updates.length)} state updates published to the UI)`);

    title('Build results visible from the IDE container (shared workspace volume)');
    await inIde(['sh', '-c', 'ls /workspace/hello-maven/target/surefire-reports'], '/');
  } finally {
    title('Tearing the session down');
    const report = await provider.shutdown(sessionId).catch((error: unknown) => {
      line(`  shutdown failed: ${error instanceof Error ? error.message : String(error)}`);
      return undefined;
    });
    if (report !== undefined) {
      line(`  removed containers: ${report.removed.containers.join(', ') || '-'}`);
      line(`  removed networks:   ${report.removed.networks.join(', ') || '-'}`);
      line(`  kept (workspace):   ${report.preservedVolumes.join(', ') || '-'}`);
    }
    for (const volume of [names.workspace, names.backing]) {
      await runtime.engine.removeVolume(volume).catch(() => undefined);
    }
    const left = await docker('ps', '-a', '--filter', `label=tpi.session=${sessionId}`, '-q');
    line(`  containers still carrying the session label: ${left === '' ? 'none' : left}`);
  }
}

main().catch((error: unknown) => {
  process.stderr.write(`${error instanceof Error ? error.message : String(error)}\n`);
  process.exitCode = 1;
});
