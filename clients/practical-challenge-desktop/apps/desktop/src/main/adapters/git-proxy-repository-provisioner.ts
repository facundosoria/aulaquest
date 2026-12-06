import { randomBytes } from 'node:crypto';
import { ASSESSMENT_CONTRACT_HEADER, ASSESSMENT_CONTRACT_VERSION } from '@tpi/contracts';
import { GitControlChannel } from './git-control-channel';
import {
  startGitProofHttpProxy,
  newGitRelaySecret,
  type GitBackendResponse,
  type GitProofHttpProxy,
} from './git-proof-http-proxy';
import {
  PROVISION_MIN_TOKEN_VALIDITY_MS,
  PortError,
  STUDENT_USER,
  SessionTokenUnavailableError,
  provisionFailure,
  repositoryProvisionerLabels,
  type DeviceProofBridge,
  type ProvisionFailure,
  type ProvisionFailureReason,
  type ProvisionOptions,
  type ProvisionOutcome,
  type ProvisionRequest,
  type RepositoryProvisioner,
} from '@tpi/core';
import {
  GIT_ENV_RESETS,
  GIT_NEUTRAL,
  HEAD_SCRIPT,
  IDENTITY_SCRIPT,
  WRITE_FILE_SCRIPT,
  deliveredIdentity,
  isSafeBranch,
  type ScriptedFailure,
} from './fixture-repository-provisioner';

/** `RepositoryProvisioner.kind` of the real (Git proxy) adapter. */
export const GIT_PROXY_PROVISIONER_KIND = 'git-proxy';

/** Marker proving this adapter put the repository there; written inside `.git` before the move. */
export const PROVISION_MARKER = '.git/tpi-provision.json';

/**
 * Guest-loopback origin of the short-lived bootstrap relay: the provisioner container runs on
 * `network: none`, so its `git clone` reaches the app-owned stdio relay only through this loopback
 * port. It is used for the clone alone and is never persisted in the repository remote.
 */
const BOOTSTRAP_RELAY_ORIGIN = 'http://127.0.0.1:43125';

/**
 * Fixed Docker DNS alias of the persistent Git relay on the session's dedicated Git network. The
 * `origin` remote is reset to this address so the later IDE push uses the long-lived relay instead
 * of the provisioner's temporary one.
 */
const PERSISTENT_RELAY_ORIGIN = 'http://tpi-git-relay:43125';

/**
 * Corte C: the repository is cloned from the backend Git proxy of the attempt on one branch. The
 * session token and relay secret travel only through `secretEnv`, never argv. The host relay obtains
 * a fresh signed challenge per Smart HTTP request and forwards it to the fixed backend origin.
 * All git commands are neutralized (A11).
 * `$1` the working tree, `$2` the repository URL, `$3` the branch.
 */
export const GIT_CLONE_SCRIPT = [
  'set -eu',
  'cd "$1"',
  'export HOME=/tmp GIT_CONFIG_NOSYSTEM=1 GIT_CONFIG_GLOBAL=/dev/null',
  GIT_ENV_RESETS,
  'export GIT_CONFIG_COUNT=1',
  'export GIT_CONFIG_KEY_0=http.extraHeader',
  `export GIT_CONFIG_VALUE_0="${ASSESSMENT_CONTRACT_HEADER}: ${ASSESSMENT_CONTRACT_VERSION}"`,
  `GIT='${GIT_NEUTRAL}'`,
  '$GIT clone --quiet --branch "$3" --single-branch "$2" .',
  'if $GIT remote get-url origin >/dev/null 2>&1; then $GIT remote set-url origin "$2"; else $GIT remote add origin "$2"; fi',
  '$GIT rev-parse HEAD',
].join('\n');

export const GIT_REMOTE_SCRIPT = [
  'set -eu',
  'cd "$1"',
  'export HOME=/tmp GIT_CONFIG_NOSYSTEM=1 GIT_CONFIG_GLOBAL=/dev/null',
  GIT_ENV_RESETS,
  `GIT='${GIT_NEUTRAL}'`,
  '$GIT remote set-url origin "$2"',
].join('\n');

export interface GitProxyRepositoryProvisionerOptions {
  /**
   * The Corte D1 credential bridge: it issues the device-proof headers the proxy demands. When the
   * custody is absent it fails closed (the adapter never clones unauthenticated). Optional only so a
   * unit test can pass a deterministic fake; a runtime build always wires it.
   */
  readonly proof?: DeviceProofBridge;
  /** Steps consumed by the next calls, one per call, before any work is done. */
  readonly failureScript?: readonly ScriptedFailure[];
  /** The build is packaged: a failure script is then refused (development-only capability). */
  readonly packaged?: boolean;
  /** Test seam: the 16-hex nonce of a staging directory. */
  readonly newNonce?: () => string;
}

export interface GitProxyRepositoryProvisioner extends RepositoryProvisioner {
  scriptFailure(reason: ProvisionFailureReason, extra?: { readonly retryAfterSec?: number }): void;
  remainingScript(): number;
}

const STAGE_PREFIX = '.tpi-provision-';
const READY_CONTENT = 'ready\n';
const STAGE_PATTERN = /^\.tpi-provision-[0-9a-f]{16}$/;
const NO_SPACE = /no space left on device|enospc|disk quota exceeded/i;
const AUTH_REJECTED =
  /authentication failed|could not read username|403 forbidden|401 unauthorized|access denied|token.*(?:invalid|expired)/i;
const REPO_NOT_READY = /repository not found|not found|404|does not appear to be a git repository/i;
const EGRESS_BLOCKED = /egress|blocked by (?:the )?proxy|allowlist|not allowed/i;
const NETWORK =
  /could not resolve host|connection (?:refused|reset|timed out)|network is unreachable|no route to host|i\/o timeout|tls|ssl/i;

class Cancelled extends Error {}
class StepFailed extends Error {
  constructor(
    readonly step: string,
    readonly exitCode: number | null,
    readonly stderr: string,
  ) {
    super(`step "${step}" failed`);
  }
}
class Conflict extends Error {}

/** `type` suffixes of the backend's problem answers about a repository it is (or failed) creating. */
const WORKSPACE_PROVISIONING_TYPE = /\/workspace-provisioning$/;
const WORKSPACE_FAILED_TYPE = /\/workspace-failed$/;
/** `code` of the 409 problem answered for a session whose attempt is not in progress. */
const ATTEMPT_NOT_ACTIVE_CODE = 'PRACTICAL_ATTEMPT_NOT_ACTIVE';

/**
 * The problem `type` without ONE trailing slash, so `.../workspace-failed/` matches like
 * `.../workspace-failed`. Matching stays anchored and case-sensitive.
 */
const typeOf = (problemType: string): string =>
  problemType.endsWith('/') ? problemType.slice(0, -1) : problemType;

/**
 * The relay saw the backend's own answer; git's stderr only says "returned error: 503". 503
 * `workspace-provisioning` means the repository is still being created (retry after `Retry-After`),
 * 409 `workspace-failed` that it never will be. Any other answer is left to the stderr classification.
 */
function classifyBackendResponse(
  response: GitBackendResponse | undefined,
): ProvisionFailure | undefined {
  // The attempt was closed (submitted or timed out): the session can never clone this repository.
  if (response?.status === 409 && response.problemCode === ATTEMPT_NOT_ACTIVE_CODE) {
    return provisionFailure('session-ended', {
      detail: 'The backend says the attempt is no longer in progress.',
    });
  }
  if (response?.problemType === undefined) return undefined;
  if (response.status === 503 && WORKSPACE_PROVISIONING_TYPE.test(typeOf(response.problemType))) {
    return provisionFailure('workspace-provisioning', {
      ...(response.retryAfterSec === undefined ? {} : { retryAfterSec: response.retryAfterSec }),
      detail: 'The backend is still creating the repository.',
    });
  }
  if (response.status === 409 && WORKSPACE_FAILED_TYPE.test(typeOf(response.problemType))) {
    return provisionFailure('workspace-failed', {
      detail: 'The backend could not create the repository.',
    });
  }
  return undefined;
}

function classify(error: unknown, backend?: GitBackendResponse): ProvisionFailure {
  if (error instanceof Cancelled) return provisionFailure('cancelled');
  if (error instanceof Conflict) {
    return provisionFailure('workspace-conflict', { detail: error.message });
  }
  if (error instanceof StepFailed) {
    const stderr = error.stderr;
    const fromBackend = classifyBackendResponse(backend);
    if (fromBackend !== undefined) return fromBackend;
    if (NO_SPACE.test(stderr))
      return provisionFailure('disk-full', { detail: `step "${error.step}" ran out of space` });
    if (AUTH_REJECTED.test(stderr))
      return provisionFailure('auth-rejected', { detail: `step "${error.step}" was rejected` });
    if (EGRESS_BLOCKED.test(stderr))
      return provisionFailure('egress-blocked', { detail: `step "${error.step}" was blocked` });
    if (REPO_NOT_READY.test(stderr))
      return provisionFailure('repo-not-ready', { detail: `step "${error.step}" found no repo` });
    if (NETWORK.test(stderr))
      return provisionFailure('network', {
        detail: `step "${error.step}" could not reach the host`,
      });
    return provisionFailure('internal', {
      detail: `step "${error.step}" failed with exit ${String(error.exitCode)}`,
    });
  }
  if (error instanceof PortError) {
    if (NO_SPACE.test(error.message))
      return provisionFailure('disk-full', { detail: 'The container engine ran out of space.' });
    if (error.code === 'timeout')
      return provisionFailure('timeout', { detail: 'The container engine took too long.' });
    if (error.code === 'unavailable')
      return provisionFailure('daemon-unavailable', {
        detail: 'The container engine did not answer.',
      });
    if (error.code === 'permission')
      return provisionFailure('docker-permission', {
        detail: 'The container engine refused this user.',
      });
    return provisionFailure('internal', { detail: `Container engine error (${error.code}).` });
  }
  return provisionFailure('internal', { detail: 'Unexpected error in the Git proxy provisioner.' });
}

interface Marker {
  readonly nonce: string;
  readonly attemptKey: string;
  readonly branch: string;
}
function parseMarker(text: string | undefined): Marker | undefined {
  if (text === undefined) return undefined;
  try {
    const value = JSON.parse(text) as Record<string, unknown>;
    return value['version'] === 1 &&
      typeof value['nonce'] === 'string' &&
      /^[0-9a-f]{16}$/.test(value['nonce']) &&
      typeof value['attemptKey'] === 'string' &&
      typeof value['branch'] === 'string'
      ? { attemptKey: value['attemptKey'], branch: value['branch'], nonce: value['nonce'] }
      : undefined;
  } catch {
    return undefined;
  }
}

const stageState = (name: string): string =>
  `tpi-provision-stage 1 ${name.slice(STAGE_PREFIX.length)}\n`;

interface Stage {
  readonly name: string;
  readonly path: string;
  readonly manifest: readonly string[] | undefined;
}

/**
 * The relay is bound to `ProvisioningContext.backendOrigin` and the persisted remote derives from
 * it, so the adapter requires a pure `scheme://host:port`. A path, query, fragment or userinfo is
 * refused: it would make the relay's fixed origin and the rewritten remote ambiguous.
 */
function isPureBackendOrigin(origin: string): boolean {
  let url: URL;
  try {
    url = new URL(origin);
  } catch {
    return false;
  }
  return (
    (url.protocol === 'http:' || url.protocol === 'https:') &&
    url.username === '' &&
    url.password === '' &&
    (url.pathname === '' || url.pathname === '/') &&
    url.search === '' &&
    url.hash === ''
  );
}

/**
 * Real repository provisioner behind the `RepositoryProvisioner` port (design 6, DSK-018). It has
 * the minimum scope Corte C requires: it CLONES the attempt's repository from the backend Git proxy
 * on `repo.branch`, sets the `origin` remote, writes the delivered author identity into the
 * repository LOCAL config, resumes after an interruption, cancels within the deadline and removes
 * everything it created (A5). It is the same staging state machine as the fixture mock, with the
 * seed step replaced by a real `git clone`; all git commands are neutralized (A11) and the token and
 * device proof travel only through `secretEnv` (A4).
 */
export function createGitProxyRepositoryProvisioner(
  options: GitProxyRepositoryProvisionerOptions = {},
): GitProxyRepositoryProvisioner {
  if (options.packaged === true && (options.failureScript?.length ?? 0) > 0) {
    throw new RangeError('A provisioner failure script is not allowed in a packaged build.');
  }
  const script: ScriptedFailure[] = [...(options.failureScript ?? [])];
  const newNonce = options.newNonce ?? ((): string => randomBytes(8).toString('hex'));

  async function run(request: ProvisionRequest, call: ProvisionOptions): Promise<ProvisionOutcome> {
    if (!isPureBackendOrigin(request.context.backendOrigin)) {
      return provisionFailure('internal', {
        detail: 'The backend origin is not a pure http(s) origin.',
      });
    }
    const { signal, onProgress } = call;
    const { engine } = request.context;
    const { sessionId, attemptKey } = request;
    const branch = request.repo.branch;
    const identity = deliveredIdentity(request.repo);
    const originalRepoUrl = request.repo.url;
    const cloneUrl = originalRepoUrl.replace(/^https?:\/\/[^/]+/, BOOTSTRAP_RELAY_ORIGIN);
    const originUrl = originalRepoUrl.replace(/^https?:\/\/[^/]+/, PERSISTENT_RELAY_ORIGIN);
    const nonce = newNonce();

    const emitted = new Set<'connecting' | 'finalizing'>();
    const emit = (phase: 'connecting' | 'transferring' | 'finalizing', percent = 0): void => {
      if (phase === 'transferring') {
        onProgress({ phase, percent });
      } else if (!emitted.has(phase)) {
        emitted.add(phase);
        onProgress({ phase });
      }
    };

    // Fail closed if key custody is not wired; each outgoing request is signed on-demand by host relay.
    if (options.proof === undefined) {
      return provisionFailure('access-denied', {
        detail: 'No device-proof bridge is wired for the Git proxy provisioner.',
      });
    }
    const signerReady = await options.proof.signerReady(sessionId).catch(() => false);
    if (!signerReady) {
      return provisionFailure('access-denied', {
        detail: 'Device signer custody is not ready for the Git proxy provisioner.',
      });
    }
    let containerId: string | undefined;
    let relay: GitProofHttpProxy;
    // The last answer the backend gave through the relay: what the failing git call just saw.
    let lastBackendResponse: GitBackendResponse | undefined;
    const relayBridgeSecret = newGitRelaySecret();
    let control: GitControlChannel | undefined;
    let current: { stop(): void } | undefined;
    signal.onAbort(() => {
      current?.stop();
    });
    const checkAborted = (): void => {
      if (signal.aborted) throw new Cancelled();
    };

    try {
      relay = await startGitProofHttpProxy({
        origin: request.context.backendOrigin,
        sessionId,
        bridgeSecret: relayBridgeSecret,
        credentials: request.credentials,
        listenPort: 0,
        proof: options.proof,
        signal,
        onBackendResponse: (response) => {
          lastBackendResponse = response;
        },
      });
    } catch {
      return provisionFailure('internal', { detail: 'Could not start the temporary Git relay.' });
    }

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

    const sh = (s: string, ...args: string[]): string[] => ['/bin/sh', '-c', s, 'sh', ...args];
    const list = async (dir: string): Promise<string[]> =>
      (await exec('list', ['/bin/ls', '-A', '-1', dir])).stdout.split('\n').filter((n) => n !== '');
    const readOptional = async (path: string): Promise<string | undefined> => {
      const result = await exec('read', ['/bin/cat', path], [], [0, 1]);
      return result.exitCode === 0 ? result.stdout : undefined;
    };
    const writeFile = (path: string, content: string): Promise<unknown> =>
      exec('write', sh(WRITE_FILE_SCRIPT, path), [content]);
    const move = (from: string, to: string): Promise<unknown> =>
      exec('move', ['/bin/mv', '--', from, to]);
    const removeStage = (stage: { path: string }): Promise<unknown> =>
      exec('remove-staging', ['/bin/rm', '-rf', '--', stage.path]);

    async function headCommit(): Promise<string | undefined> {
      const head = (await exec('head', sh(HEAD_SCRIPT), [], [0, 128])).stdout.trim();
      return /^[0-9a-f]{40,64}$/.test(head) ? head : undefined;
    }

    async function applyIdentity(repositoryDir: string): Promise<void> {
      if (identity === undefined) return;
      await exec('identity', sh(IDENTITY_SCRIPT, repositoryDir, identity.login, identity.email));
    }

    async function setOrigin(repositoryDir: string): Promise<void> {
      await exec('set-origin', sh(GIT_REMOTE_SCRIPT, repositoryDir, originUrl));
    }

    async function findStages(rootNames: readonly string[]): Promise<Stage[]> {
      const stages: Stage[] = [];
      for (const name of rootNames.filter((n) => STAGE_PATTERN.test(n))) {
        const path = `/workspace/${name}`;
        const inside = await list(path);
        const state = await readOptional(`${path}/STATE`);
        const proven =
          inside.length === 0 || (state !== undefined && stageState(name).startsWith(state));
        if (!proven) continue;
        const ready = (await readOptional(`${path}/READY`)) === READY_CONTENT;
        const manifest = ready ? await readOptional(`${path}/MANIFEST`) : undefined;
        const names = manifest?.split('\n').filter((n) => n !== '');
        if (
          names !== undefined &&
          (names.some(
            (n) =>
              !/^[^/]+$/.test(n) ||
              n === '.' ||
              n === '..' ||
              n === '.git' ||
              STAGE_PATTERN.test(n),
          ) ||
            new Set(names).size !== names.length)
        ) {
          throw new Conflict('An unfinished staging directory has an unsafe manifest.');
        }
        stages.push({ name, path, manifest: names });
      }
      return stages;
    }

    async function finishMoves(
      stage: Stage,
      manifest: readonly string[],
      atRoot: readonly string[],
    ): Promise<void> {
      for (const name of [...manifest].sort()) {
        if (!atRoot.includes(name)) await move(`${stage.path}/tree/${name}`, `/workspace/${name}`);
      }
      if (!atRoot.includes('.git')) await move(`${stage.path}/tree/.git`, '/workspace/.git');
    }

    async function seed(): Promise<ProvisionOutcome> {
      const stage = `/workspace/${STAGE_PREFIX}${nonce}`;
      emit('transferring', 0);
      checkAborted();
      request = { ...request, repo: { ...request.repo, url: cloneUrl } };
      await exec('create-staging', ['/bin/mkdir', stage]);
      checkAborted();
      await writeFile(`${stage}/STATE`, stageState(`${STAGE_PREFIX}${nonce}`));
      await exec('create-tree', ['/bin/mkdir', `${stage}/tree`]);
      await exec('clone', sh(GIT_CLONE_SCRIPT, `${stage}/tree`, request.repo.url, branch));
      // The clone went through the temporary bootstrap relay; the persisted remote must point at the
      // persistent relay instead, so the later IDE push reaches the dedicated Git network.
      await setOrigin(`${stage}/tree`);
      emit('transferring', 100);
      emit('finalizing');
      await writeFile(
        `${stage}/tree/${PROVISION_MARKER}`,
        `${JSON.stringify({ version: 1, attemptKey, branch, nonce })}\n`,
      );
      await applyIdentity(`${stage}/tree`);
      const manifest = (await list(`${stage}/tree`)).filter((n) => n !== '.git');
      await writeFile(`${stage}/MANIFEST`, manifest.map((n) => `${n}\n`).join(''));
      await writeFile(`${stage}/READY`, READY_CONTENT);
      await finishMoves({ name: '', path: stage, manifest }, manifest, []);
      await removeStage({ path: stage });
      const head = await headCommit();
      return { kind: 'provisioned', ...(head === undefined ? {} : { headCommit: head }) };
    }

    async function work(): Promise<ProvisionOutcome> {
      const names = await list('/workspace');
      const stages = await findStages(names);
      const others = names.filter((n) => !stages.some((s) => s.name === n));

      if (others.includes('.git')) {
        const marker = parseMarker(await readOptional(`/workspace/${PROVISION_MARKER}`));
        if (marker === undefined) {
          throw new Conflict('The workspace holds a repository this provisioner did not create.');
        }
        if (marker.attemptKey !== attemptKey) {
          throw new Conflict('The workspace holds the repository of another attempt.');
        }
        if (marker.branch !== branch) {
          throw new Conflict('The workspace has another branch checked out.');
        }
        for (const stage of stages) await removeStage(stage);
        await setOrigin('/workspace');
        await applyIdentity('/workspace');
        const head = await headCommit();
        return { kind: 'already-present', ...(head === undefined ? {} : { headCommit: head }) };
      }

      const ready = stages.filter((s) => s.manifest !== undefined);
      const [resumable] = ready;
      if (resumable?.manifest !== undefined && ready.length === 1) {
        const marker = parseMarker(
          await readOptional(`${resumable.path}/tree/${PROVISION_MARKER}`),
        );
        if (
          marker?.attemptKey !== attemptKey ||
          marker.branch !== branch ||
          marker.nonce !== resumable.name.slice(STAGE_PREFIX.length)
        ) {
          throw new Conflict('An unfinished staging directory belongs to another attempt.');
        }
        if (others.some((n) => !(resumable.manifest ?? []).includes(n))) {
          throw new Conflict('The workspace holds content this provisioner did not create.');
        }
        emit('finalizing');
        await finishMoves(resumable, resumable.manifest, names);
        for (const stage of stages) await removeStage(stage);
        await setOrigin('/workspace');
        await applyIdentity('/workspace');
        const head = await headCommit();
        return { kind: 'provisioned', ...(head === undefined ? {} : { headCommit: head }) };
      }

      if (others.length > 0 || ready.length > 0) {
        throw new Conflict('The workspace holds content this provisioner did not create.');
      }
      for (const stage of stages) await removeStage(stage);
      return seed();
    }

    try {
      emit('connecting');
      checkAborted();
      await request.credentials.token(PROVISION_MIN_TOKEN_VALIDITY_MS);
      checkAborted();
      const volume = await engine.inspectVolume(request.workspace.volume);
      const volumeAttempt = volume.labels['tpi.attempt'];
      if (volumeAttempt !== undefined && volumeAttempt !== attemptKey) {
        throw new Conflict('The workspace belongs to another attempt.');
      }
      checkAborted();
      checkAborted();
      containerId = await engine.createContainer({
        name: `tpi-repoprov-${nonce}`,
        image: `${request.context.ideImage.repository}@${request.context.ideImage.digest}`,
        user: STUDENT_USER,
        entrypoint: '/bin/sleep',
        command: ['900'],
        network: 'none',
        mounts: [{ volume: request.workspace.volume, target: '/workspace' }],
        tmpfs: [{ target: '/tmp', sizeMb: 128, mode: '1777' }],
        limits: { cpus: 1, memoryMb: 512, pids: 128 },
        labels: repositoryProvisionerLabels(sessionId, attemptKey),
        readOnlyRootFs: true,
        dropAllCapabilities: true,
        noNewPrivileges: true,
      });
      checkAborted();
      await engine.startContainer(containerId);
      checkAborted();
      if (engine.attachGitControl === undefined)
        throw new Error('Binary Git control channel is unavailable.');
      const earlyFrames: Uint8Array[] = [];
      control = new GitControlChannel(
        await engine.attachGitControl({
          containerId,
          sessionId,
          user: STUDENT_USER,
          command: ['/opt/code-server/lib/node', '/opt/tpi/runner/git-control.mjs'],
          onStdout: (chunk) => {
            if (control === undefined) earlyFrames.push(Buffer.from(chunk));
            else control.onBytes(chunk);
          },
          onStderr: () => undefined,
        }),
        relay.port,
        relayBridgeSecret,
      );
      for (const frame of earlyFrames) control.onBytes(frame);
      current = control;
      let startupTimer: ReturnType<typeof setTimeout> | undefined;
      try {
        await Promise.race([
          control.ready,
          new Promise<never>((_, reject) => {
            startupTimer = setTimeout(() => {
              reject(new Error('Git control helper startup timeout'));
            }, 10_000);
          }),
        ]);
      } finally {
        if (startupTimer !== undefined) clearTimeout(startupTimer);
      }
      return await work();
    } catch (error) {
      return classify(error, lastBackendResponse);
    } finally {
      if (containerId !== undefined) {
        try {
          await engine.removeContainer(containerId, { force: true });
        } catch {
          // Gone already, or the engine is down: session cleanup finds it by its labels (A5).
        }
      }
      await relay.close().catch(() => undefined);
      control?.close();
    }
  }

  return {
    kind: GIT_PROXY_PROVISIONER_KIND,
    requiredImages: () => [],
    scriptFailure(reason, extra = {}) {
      script.push({
        reason,
        ...(extra.retryAfterSec === undefined ? {} : { retryAfterSec: extra.retryAfterSec }),
      });
    },
    remainingScript: () => script.length,
    async provision(request, call) {
      if (call.signal.aborted) return provisionFailure('cancelled');
      try {
        await request.credentials.token(PROVISION_MIN_TOKEN_VALIDITY_MS);
      } catch (error) {
        return error instanceof SessionTokenUnavailableError
          ? provisionFailure('unavailable', { detail: 'No token with enough validity right now.' })
          : provisionFailure('session-ended');
      }
      const scripted = script.shift();
      if (scripted !== undefined) {
        return provisionFailure(scripted.reason, {
          ...(scripted.retryAfterSec === undefined
            ? {}
            : { retryAfterSec: scripted.retryAfterSec }),
          detail: 'Scripted failure of the Git proxy provisioner.',
        });
      }
      if (!isSafeBranch(request.repo.branch)) {
        return provisionFailure('internal', { detail: 'The branch name is not acceptable.' });
      }
      return run(request, call);
    },
  };
}
