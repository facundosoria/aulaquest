import { randomBytes } from 'node:crypto';
import {
  PortError,
  STUDENT_USER,
  provisionFailure,
  repositoryProvisionerLabels,
  type ContainerEnginePort,
  type ProvisionFailure,
  type ProvisionOptions,
  type ProvisionOutcome,
  type ProvisionRequest,
  type RepositoryProvisioner,
} from '@tpi/core';
import { EXTRACT_SCRIPT } from '../adapters/fixture-repository-provisioner';
import { buildTar, type TarEntry } from '../adapters/fixture-tar';
import {
  isTutorialAttemptKey,
  isTutorialSessionId,
  isTutorialWorkspaceVolume,
} from './tutorial-ids';
// Vite `?raw` imports: the exact bytes of the sample the tutorial's hello-world is built from.
import samplePom from '../../../../../images/ide/samples/hello-maven/pom.xml?raw';
import sampleGreeter from '../../../../../images/ide/samples/hello-maven/src/main/java/ar/edu/utn/tpi/sample/Greeter.java?raw';
import sampleSettings from '../../../../../images/ide/samples/hello-maven/.vscode/settings.json?raw';
import sampleGreeterTest from '../../../../../images/ide/samples/hello-maven/src/test/java/ar/edu/utn/tpi/sample/GreeterTest.java?raw';

/** `RepositoryProvisioner.kind` of this local provisioner. */
export const SAMPLE_PROVISIONER_KIND = 'tutorial-sample';

/** The marker the provisioner leaves at the root of the workspace: the evidence that the sample is ours. */
export const SAMPLE_MARKER = '.tpi-tutorial-sample';
const SAMPLE_MARKER_CONTENT = 'v1\n';

/** One file of the sample: a path relative to the workspace root and its exact content. */
export interface SampleFile {
  readonly path: string;
  readonly content: string;
}

export const SAMPLE_FILES: readonly SampleFile[] = [
  { path: 'pom.xml', content: samplePom },
  { path: 'src/main/java/ar/edu/utn/tpi/sample/Greeter.java', content: sampleGreeter },
  { path: 'src/test/java/ar/edu/utn/tpi/sample/GreeterTest.java', content: sampleGreeterTest },
  // Hides the internal marker from the explorer; the file stays on disk.
  { path: '.vscode/settings.json', content: sampleSettings },
];

const BASE64_CHUNK = 57_344; // a multiple of 4: every chunk decodes on its own
const NO_SPACE = /no space left on device|enospc|disk quota exceeded/i;
const encoder = new TextEncoder();

/**
 * The archive of the sample. The marker is the LAST entry: a seed cut short leaves files without the
 * marker, which the next call reports as `workspace-conflict` instead of taking them for a sample.
 */
function sampleEntries(): TarEntry[] {
  return [
    ...SAMPLE_FILES.map((file) => ({
      path: file.path,
      data: encoder.encode(file.content),
      mode: 0o644,
    })),
    { path: SAMPLE_MARKER, data: encoder.encode(SAMPLE_MARKER_CONTENT), mode: 0o644 },
  ];
}

/** Raised inside a call when the signal aborted; mapped to `cancelled`. */
class Cancelled extends Error {}

/** A command inside the container exited with a status the step did not accept. */
class StepFailed extends Error {
  constructor(
    readonly step: string,
    readonly exitCode: number | null,
    readonly stderr: string,
  ) {
    super(`step "${step}" failed`);
  }
}

/** The workspace holds content this provisioner did not create, or another attempt's sample. */
class Conflict extends Error {}

function classify(error: unknown): ProvisionFailure {
  if (error instanceof Cancelled) return provisionFailure('cancelled');
  if (error instanceof Conflict) {
    return provisionFailure('workspace-conflict', { detail: error.message });
  }
  if (error instanceof StepFailed) {
    return NO_SPACE.test(error.stderr)
      ? provisionFailure('disk-full', { detail: `step "${error.step}" ran out of space` })
      : provisionFailure('internal', {
          detail: `step "${error.step}" failed with exit ${String(error.exitCode)}`,
        });
  }
  if (error instanceof PortError) {
    if (NO_SPACE.test(error.message)) {
      return provisionFailure('disk-full', { detail: 'The container engine ran out of space.' });
    }
    if (error.code === 'timeout') {
      return provisionFailure('timeout', {
        detail: 'The container engine took too long to answer.',
      });
    }
    if (error.code === 'unavailable') {
      return provisionFailure('daemon-unavailable', {
        detail: 'The container engine did not answer.',
      });
    }
    if (error.code === 'permission') {
      return provisionFailure('docker-permission', {
        detail: 'The container engine refused this user.',
      });
    }
    return provisionFailure('internal', { detail: `Container engine error (${error.code}).` });
  }
  return provisionFailure('internal', { detail: 'Unexpected error in the sample provisioner.' });
}

async function removeQuietly(engine: ContainerEnginePort, id: string): Promise<void> {
  try {
    await engine.removeContainer(id, { force: true });
  } catch {
    // Gone already, or the engine is down: session cleanup finds it by its labels (A5).
  }
}

/**
 * Seeds the hello-world sample into the workspace volume of a TUTORIAL attempt. Local only: no
 * network, no Git, no remote, and the session token is never requested (`credentials` is not read).
 *
 * Mechanics. One one-shot container from `context.ideImage`, hardened like the fixture provisioner:
 * network `none`, user `1000:1000`, read-only root filesystem, tmpfs `/tmp`, the workspace volume at
 * `/workspace`, the labels of A5, kept alive by `sleep` and force-removed before the call settles.
 * Inside it the archive is streamed as base64 into `tar -x --no-same-owner` at `/workspace`; the
 * files are owned by the container user (1000:1000).
 *
 * Idempotence (A1 to A3). The root holds the marker with its exact content: `already-present`,
 * nothing modified. The root is empty: the sample is seeded. Anything else: `workspace-conflict`,
 * nothing removed. A volume labelled for another attempt is a conflict before any container starts.
 */
async function provisionSample(
  request: ProvisionRequest,
  call: ProvisionOptions,
): Promise<ProvisionOutcome> {
  const { signal, onProgress } = call;
  const { engine } = request.context;
  const { sessionId, attemptKey } = request;

  // At most four events per call (A9): connecting, two transferring marks and finalizing.
  const emitted = new Set<'connecting' | 'finalizing'>();
  const emit = (phase: 'connecting' | 'transferring' | 'finalizing', percent = 0): void => {
    if (phase === 'transferring') {
      onProgress({ phase, percent });
    } else if (!emitted.has(phase)) {
      emitted.add(phase);
      onProgress({ phase });
    }
  };

  let containerId: string | undefined;
  let current: { stop(): void } | undefined;
  signal.onAbort(() => {
    current?.stop();
  });
  const checkAborted = (): void => {
    if (signal.aborted) throw new Cancelled();
  };

  async function exec(
    step: string,
    command: readonly string[],
    input: readonly string[] = [],
    accept: readonly number[] = [0],
  ): Promise<{ exitCode: number; stdout: string }> {
    checkAborted();
    if (containerId === undefined) throw new Error('the container is not running');
    const out: string[] = [];
    const err: string[] = [];
    const process = await engine.attachProcess({
      containerId,
      sessionId,
      user: STUDENT_USER,
      command,
      onStdout: (text) => out.push(text),
      onStderr: (text) => err.push(text),
    });
    current = process;
    if (signal.aborted) process.stop();
    for (const chunk of input) process.write(chunk);
    process.endInput();
    const { exitCode } = await process.done;
    current = undefined;
    checkAborted();
    if (exitCode === null || !accept.includes(exitCode)) {
      throw new StepFailed(step, exitCode, err.join(''));
    }
    return { exitCode, stdout: out.join('') };
  }

  const list = async (dir: string): Promise<string[]> =>
    (await exec('list', ['/bin/ls', '-A', '-1', dir])).stdout.split('\n').filter((n) => n !== '');
  const readOptional = async (path: string): Promise<string | undefined> => {
    const result = await exec('read', ['/bin/cat', path], [], [0, 1]);
    return result.exitCode === 0 ? result.stdout : undefined;
  };

  async function seed(): Promise<ProvisionOutcome> {
    const archive = Buffer.from(buildTar(sampleEntries())).toString('base64');
    const chunks: string[] = [];
    for (let i = 0; i < archive.length; i += BASE64_CHUNK) {
      chunks.push(`${archive.slice(i, i + BASE64_CHUNK)}\n`);
    }
    emit('transferring', 0);
    await exec('extract', ['/bin/sh', '-c', EXTRACT_SCRIPT, 'sh', '/workspace'], chunks);
    emit('transferring', 100);
    emit('finalizing');
    return { kind: 'provisioned' };
  }

  async function work(): Promise<ProvisionOutcome> {
    const names = await list('/workspace');
    if (names.includes(SAMPLE_MARKER)) {
      const marker = await readOptional(`/workspace/${SAMPLE_MARKER}`);
      if (marker !== SAMPLE_MARKER_CONTENT) {
        throw new Conflict('The workspace holds a sample marker this provisioner did not write.');
      }
      return { kind: 'already-present' };
    }
    if (names.length > 0) {
      throw new Conflict('The workspace holds content this provisioner did not create.');
    }
    return seed();
  }

  try {
    emit('connecting');
    checkAborted();
    const volume = await engine.inspectVolume(request.workspace.volume);
    const volumeAttempt = volume.labels['tpi.attempt'];
    if (volumeAttempt !== undefined && volumeAttempt !== attemptKey) {
      throw new Conflict('The workspace belongs to another attempt.');
    }
    checkAborted();
    const nonce = randomBytes(8).toString('hex');
    containerId = await engine.createContainer({
      name: `tpi-tutorial-sample-${nonce}`,
      image: `${request.context.ideImage.repository}@${request.context.ideImage.digest}`,
      user: STUDENT_USER,
      // Keeps the container alive for `docker exec`; bounded, so a crashed app leaves no daemon.
      entrypoint: '/bin/sleep',
      command: ['900'],
      network: 'none',
      mounts: [{ volume: request.workspace.volume, target: '/workspace' }],
      tmpfs: [{ target: '/tmp', sizeMb: 64, mode: '1777' }],
      limits: { cpus: 1, memoryMb: 256, pids: 64 },
      labels: repositoryProvisionerLabels(sessionId, attemptKey),
      readOnlyRootFs: true,
      dropAllCapabilities: true,
      noNewPrivileges: true,
    });
    checkAborted();
    await engine.startContainer(containerId);
    return await work();
  } catch (error) {
    return classify(error);
  } finally {
    if (containerId !== undefined) {
      await removeQuietly(engine, containerId);
    }
  }
}

/**
 * The tutorial's local sample provisioner. It refuses, before anything runs, any id that is not the
 * tutorial's (session, attempt, workspace volume): it never operates on a real session's volume.
 */
export function createSampleRepositoryProvisioner(): RepositoryProvisioner {
  return {
    kind: SAMPLE_PROVISIONER_KIND,
    requiredImages: () => [],
    async provision(request, call) {
      if (!isTutorialSessionId(request.sessionId)) {
        return provisionFailure('internal', { detail: 'The session is not a tutorial session.' });
      }
      if (!isTutorialAttemptKey(request.attemptKey)) {
        return provisionFailure('internal', { detail: 'The attempt is not a tutorial attempt.' });
      }
      if (!isTutorialWorkspaceVolume(request.workspace.volume)) {
        return provisionFailure('internal', { detail: 'The volume is not a tutorial workspace.' });
      }
      if (call.signal.aborted) return provisionFailure('cancelled');
      return provisionSample(request, call);
    },
  };
}
