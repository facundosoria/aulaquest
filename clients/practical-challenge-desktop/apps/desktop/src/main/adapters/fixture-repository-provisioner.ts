import { randomBytes } from 'node:crypto';
import { authorIdentityOf, type AuthorIdentity } from '@tpi/contracts';
import {
  PROVISION_MIN_TOKEN_VALIDITY_MS,
  PortError,
  STUDENT_USER,
  SessionTokenUnavailableError,
  isProvisionFailureReason,
  provisionFailure,
  repositoryProvisionerLabels,
  type ContainerEnginePort,
  type ProvisionFailure,
  type ProvisionFailureReason,
  type ProvisionOptions,
  type ProvisionOutcome,
  type ProvisionRequest,
  type RepositoryProvisioner,
} from '@tpi/core';
import { buildTar, readFixtureFiles } from './fixture-tar';

/** `RepositoryProvisioner.kind` of this adapter; the setup notice names it (DSK-018). */
export const FIXTURE_PROVISIONER_KIND = 'fixture-mock';

/**
 * The commands this adapter runs inside its one-shot container, as plain argument vectors plus these
 * four `sh -c` scripts (arguments are positional, never interpolated). They are exported because the
 * fake engine of the unit tests models exactly these, and because a reviewer should read them in
 * one place.
 */
export const WRITE_FILE_SCRIPT = 'cat > "$1"';
export const EXTRACT_SCRIPT = 'base64 -d | tar -x --no-same-owner -C "$1"';
/**
 * A11: every git command overrides, on its command line, the repo-local settings that make git run a
 * program (a student can write `.git/config` of the workspace). With the system and global
 * configuration off, this leaves git with no configuration that a student wrote.
 */
export const GIT_NEUTRAL =
  'git -c core.hooksPath=/dev/null -c core.fsmonitor=false -c credential.helper= -c core.sshCommand=/bin/false';
/**
 * A11: the container controls its own environment, but the scripts still drop every inherited `GIT_*`
 * value that could redirect a repository, an object store, a helper or an askpass program, so a
 * container started with a hostile environment cannot make git run a program. Includes are harmless
 * here: the four `-c` overrides above take precedence over anything an included file could set.
 */
export const GIT_ENV_RESETS =
  'unset GIT_DIR GIT_WORK_TREE GIT_INDEX_FILE GIT_OBJECT_DIRECTORY GIT_ALTERNATE_OBJECT_DIRECTORIES GIT_SSH GIT_SSH_COMMAND GIT_ASKPASS GIT_CONFIG_PARAMETERS GIT_CONFIG_COUNT';
/** `$1` the directory, `$2` the branch. A fixed author and date keep the commit reproducible. */
export const COMMIT_SCRIPT = [
  'set -eu',
  'cd "$1"',
  'export HOME=/tmp GIT_CONFIG_NOSYSTEM=1 GIT_CONFIG_GLOBAL=/dev/null',
  GIT_ENV_RESETS,
  "export GIT_AUTHOR_NAME='TPI Fixture' GIT_AUTHOR_EMAIL='fixture@tpi.invalid' GIT_AUTHOR_DATE='2026-01-01T00:00:00Z'",
  "export GIT_COMMITTER_NAME='TPI Fixture' GIT_COMMITTER_EMAIL='fixture@tpi.invalid' GIT_COMMITTER_DATE='2026-01-01T00:00:00Z'",
  `GIT='${GIT_NEUTRAL}'`,
  '$GIT init --quiet --initial-branch="$2"',
  '$GIT add --all',
  '$GIT commit --quiet --no-gpg-sign --no-verify --message "Seed the workspace from the fixture"',
  '$GIT rev-parse HEAD',
].join('\n');
/** Read-only: `rev-parse` takes no lock and writes nothing (A1). */
export const HEAD_SCRIPT = `cd /workspace && export HOME=/tmp GIT_CONFIG_NOSYSTEM=1 GIT_CONFIG_GLOBAL=/dev/null && ${GIT_ENV_RESETS} && GIT_OPTIONAL_LOCKS=0 ${GIT_NEUTRAL} rev-parse --verify HEAD`;
/**
 * Corte C: `$1` the repository directory, `$2` the login/name, `$3` the email. The identity travels
 * as positional arguments, never interpolated into the script text, and is written with `--local`
 * (never the ephemeral `HOME`, whose global configuration is off), so it persists with the volume
 * across an app restart and survives the A11 neutralization of every git command. All three
 * arguments are validated before the script is built (see `deliveredIdentity`).
 */
export const IDENTITY_SCRIPT = [
  'set -eu',
  'cd "$1"',
  'export HOME=/tmp GIT_CONFIG_NOSYSTEM=1 GIT_CONFIG_GLOBAL=/dev/null',
  GIT_ENV_RESETS,
  `GIT='${GIT_NEUTRAL}'`,
  '$GIT config --local user.name "$2"',
  '$GIT config --local user.email "$3"',
  '$GIT config --local --get user.name',
  '$GIT config --local --get user.email',
].join('\n');

/** One step of the failure script: the next call answers `failed` with this reason. */
export interface ScriptedFailure {
  readonly reason: ProvisionFailureReason;
  /** Only meaningful for `unavailable`. */
  readonly retryAfterSec?: number;
}

/**
 * Parses the development failure script (`TPI_DEV_PROVISIONER_SCRIPT`): comma-separated steps, each
 * `reason`, `reason:retryAfterSec` or either followed by `*N` to repeat it N times. Example:
 * `network,unavailable:30,repo-not-ready*2` makes the next four calls fail with `network`,
 * `unavailable` (retry after 30 s), `repo-not-ready`, `repo-not-ready`; the fifth call works.
 * Throws `RangeError` on anything it does not understand, so a typo is not silently ignored.
 */
export function parseFailureScript(text: string): ScriptedFailure[] {
  const steps: ScriptedFailure[] = [];
  for (const raw of text.split(',')) {
    const step = raw.trim();
    if (step === '') continue;
    const match = /^([a-z-]+)(?::(\d{1,6}))?(?:\*(\d{1,3}))?$/.exec(step);
    const reason = match?.[1];
    if (match === null || reason === undefined || !isProvisionFailureReason(reason)) {
      throw new RangeError(`invalid provisioner script step "${step}"`);
    }
    const retryAfterSec = match[2] === undefined ? undefined : Number(match[2]);
    const repeat = match[3] === undefined ? 1 : Number(match[3]);
    for (let i = 0; i < repeat; i += 1) {
      steps.push({ reason, ...(retryAfterSec === undefined ? {} : { retryAfterSec }) });
    }
  }
  return steps;
}

export interface FixtureRepositoryProvisionerOptions {
  /** Directory seeded into the workspace (`mock-server/fixtures/repository/default/` by default). */
  readonly fixtureDir: string;
  /** Steps consumed by the next calls, one per call, before any work is done. */
  readonly failureScript?: readonly ScriptedFailure[];
  /**
   * The build this provisioner is selected in is packaged. Packaged builds MUST NOT use the fixture
   * unless they are explicitly a labelled demo build (`demoBuild`): construction throws otherwise,
   * and so does a failure script in a packaged build (DSK-018).
   */
  readonly packaged?: boolean;
  /** An explicitly labelled demo build: the only packaged build allowed to seed from a fixture. */
  readonly demoBuild?: boolean;
  /** Test seam: the 16-hex nonce of a staging directory. */
  readonly newNonce?: () => string;
}

export interface FixtureRepositoryProvisioner extends RepositoryProvisioner {
  /** Queues one more scripted failure (the conformance environment uses it). */
  scriptFailure(reason: ProvisionFailureReason, extra?: { readonly retryAfterSec?: number }): void;
  /** Scripted failures not consumed yet. */
  remainingScript(): number;
}

const STAGE_PREFIX = '.tpi-fixture-';
const READY_CONTENT = 'ready\n';
const STAGE_PATTERN = /^\.tpi-fixture-[0-9a-f]{16}$/;
const BASE64_CHUNK = 57_344; // a multiple of 4: every chunk decodes on its own
const NO_SPACE = /no space left on device|enospc|disk quota exceeded/i;

/** Corte C: the identity is external input; reject control characters and cap both parts. */
const MAX_AUTHOR_LOGIN = 100;
const MAX_AUTHOR_EMAIL = 254;

const hasControlChar = (value: string): boolean => {
  for (let i = 0; i < value.length; i += 1) {
    const code = value.charCodeAt(i);
    if (code <= 0x1f || code === 0x7f) return true;
  }
  return false;
};

/**
 * The identity delivered at pairing, only when the COMPLETE pair is present, shaped like a GitHub
 * login and an email, free of control characters and within bounds. Anything else is treated as
 * absent: the workspace keeps its default and nothing is invented (never a fallback). The values are
 * never interpolated into a shell line, only passed as positional arguments.
 */
export function deliveredIdentity(repo: ProvisionRequest['repo']): AuthorIdentity | undefined {
  const identity = authorIdentityOf(repo);
  if (identity === undefined) return undefined;
  if (identity.login.length > MAX_AUTHOR_LOGIN || identity.email.length > MAX_AUTHOR_EMAIL) {
    return undefined;
  }
  if (hasControlChar(identity.login) || hasControlChar(identity.email)) {
    return undefined;
  }
  return identity;
}

export const isSafeBranch = (branch: string): boolean =>
  /^[A-Za-z0-9][A-Za-z0-9._/-]{0,199}$/.test(branch) &&
  !branch.includes('..') &&
  !branch.includes('//') &&
  !branch.endsWith('/') &&
  !branch.endsWith('.') &&
  !branch.endsWith('.lock') &&
  !branch.split('/').some((segment) => segment.startsWith('.') || segment.endsWith('.lock'));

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

/** The fixture directory cannot be read or is not acceptable (deployment problem, not the student's). */
class FixtureUnusable extends Error {}

/** A requirement the fixture adapter itself checks: unknown content, another attempt's repository. */
class Conflict extends Error {}

function classify(error: unknown): ProvisionFailure {
  if (error instanceof Cancelled) return provisionFailure('cancelled');
  if (error instanceof FixtureUnusable) {
    return provisionFailure('internal', { detail: 'The fixture directory is not usable.' });
  }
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
  return provisionFailure('internal', { detail: 'Unexpected error in the fixture provisioner.' });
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
  `tpi-fixture-stage 1 ${name.slice(STAGE_PREFIX.length)}\n`;

interface Stage {
  readonly name: string;
  readonly path: string;
  /** READY and MANIFEST were written: everything needed to finish the moves is there. */
  readonly manifest: readonly string[] | undefined;
}

/**
 * Fixture mock of the repository provisioning port (design 6.8, DSK-018): seeds the attempt's
 * workspace volume from a local directory. No network, no Git protocol, no remote; the token
 * accessor is only called to honour P6 and the `session-ended` semantics, never sent anywhere.
 *
 * Mechanics. One one-shot container from `context.ideImage`: network `none`, user `1000:1000`,
 * read-only root filesystem, tmpfs `/tmp`, the workspace volume at `/workspace`, the labels of A5,
 * kept alive by `sleep` and force-removed before the call settles. Inside it:
 *
 * 1. `/workspace/.tpi-fixture-<nonce>/` is the staging directory. Its `STATE` file (written first)
 *    is the evidence that it is ours; only such directories (or empty ones) are ever removed.
 * 2. The fixture is streamed as a base64 ustar archive into `tar -x` in `STAGING/tree`.
 * 3. A local repository is initialised there on `repo.branch` with one commit (fixed author and
 *    date), and the marker `.git/tpi-fixture.json {version, attemptKey, branch, nonce}` is written
 *    INSIDE `STAGING/tree/.git` before it is moved, so the marker exists the moment `.git` does.
 * 4. `MANIFEST` (top-level names) and `READY` are written, then the entries move to `/workspace` by
 *    `mv` (same file system, atomic renames), `.git` last: that rename is the commit point.
 * 5. The staging directory is removed.
 *
 * Idempotence and recovery (A1 to A3). Root holds `.git` with a marker of this attempt and branch:
 * `already-present`, nothing modified (only `git rev-parse HEAD` is read). `.git` without such a
 * marker, other attempt or other branch, or other entries without `.git`: `workspace-conflict`.
 * Interrupted before `READY`: nothing but the staging directory exists, it is removed and the seed
 * restarts. Interrupted after `READY`: the moves are finished from the staging `tree`, but only when
 * every entry already at the root is named in `MANIFEST`.
 *
 * Failure script. `failureScript` (and `scriptFailure`) makes the next calls answer a scripted
 * sequence of reasons before any work, so every row of the failure matrix can be exercised end to
 * end without a Git server (see `parseFailureScript`).
 */
export function createFixtureRepositoryProvisioner(
  options: FixtureRepositoryProvisionerOptions,
): FixtureRepositoryProvisioner {
  const packaged = options.packaged === true;
  const demoBuild = options.demoBuild === true;
  if (packaged && !demoBuild) {
    throw new RangeError(
      'The fixture repository provisioner must not be selected in a packaged build (only in a labelled demo build).',
    );
  }
  if (packaged && (options.failureScript?.length ?? 0) > 0) {
    throw new RangeError('A provisioner failure script is not allowed in a packaged build.');
  }
  const script: ScriptedFailure[] = [...(options.failureScript ?? [])];
  const newNonce = options.newNonce ?? ((): string => randomBytes(8).toString('hex'));

  async function run(request: ProvisionRequest, call: ProvisionOptions): Promise<ProvisionOutcome> {
    const { signal, onProgress } = call;
    const { engine } = request.context;
    const { sessionId, attemptKey } = request;
    const branch = request.repo.branch;
    // Corte C: validated once, applied with positional arguments, or `undefined` when absent/invalid.
    const identity = deliveredIdentity(request.repo);
    const nonce = newNonce();

    // At most four events per call (A9): each of connecting and finalizing once, and the two
    // transferring marks the seed emits.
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

    const sh = (script: string, ...args: string[]): string[] => [
      '/bin/sh',
      '-c',
      script,
      'sh',
      ...args,
    ];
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

    /**
     * Corte C: writes the delivered identity into the repository's LOCAL config (never the ephemeral
     * `HOME`), so it persists with the volume and applies to the student's later commits. It is
     * idempotent and re-applied on every call, so replacing `.git/config` does not lose it. The
     * login and the email are positional arguments of `IDENTITY_SCRIPT`, never interpolated.
     */
    async function applyIdentity(repositoryDir: string): Promise<void> {
      if (identity === undefined) return;
      await exec('identity', sh(IDENTITY_SCRIPT, repositoryDir, identity.login, identity.email));
    }

    /** Our staging directories: with the `STATE` evidence, or empty (removing nothing of value). */
    async function findStages(rootNames: readonly string[]): Promise<Stage[]> {
      const stages: Stage[] = [];
      for (const name of rootNames.filter((n) => STAGE_PATTERN.test(n))) {
        const path = `/workspace/${name}`;
        const inside = await list(path);
        // A write cut short leaves a prefix of the evidence (even an empty file): still ours.
        const state = await readOptional(`${path}/STATE`);
        const proven =
          inside.length === 0 || (state !== undefined && stageState(name).startsWith(state));
        if (!proven) continue;
        // Exact content: a READY cut short by a crash is not READY.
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
        stages.push({
          name,
          path,
          manifest: names,
        });
      }
      return stages;
    }

    async function finishMoves(
      stage: Stage,
      manifest: readonly string[],
      atRoot: readonly string[],
    ) {
      for (const name of [...manifest].sort()) {
        if (!atRoot.includes(name)) await move(`${stage.path}/tree/${name}`, `/workspace/${name}`);
      }
      // The commit point: from here on the workspace is a repository of this attempt.
      if (!atRoot.includes('.git')) await move(`${stage.path}/tree/.git`, '/workspace/.git');
    }

    async function seed(): Promise<ProvisionOutcome> {
      const files = await readFixtureFiles(options.fixtureDir).catch((cause: unknown) => {
        throw new FixtureUnusable('fixture', { cause });
      });
      const archive = Buffer.from(buildTar(files)).toString('base64');
      const chunks: string[] = [];
      for (let i = 0; i < archive.length; i += BASE64_CHUNK) {
        chunks.push(`${archive.slice(i, i + BASE64_CHUNK)}\n`);
      }
      const stage = `/workspace/${STAGE_PREFIX}${nonce}`;
      emit('transferring', 0);
      checkAborted();
      // One level at a time: a crash between two steps always leaves a directory that is either
      // empty or carries its `STATE` evidence, never one that is neither (A3).
      await exec('create-staging', ['/bin/mkdir', stage]);
      await writeFile(`${stage}/STATE`, stageState(`${STAGE_PREFIX}${nonce}`));
      await exec('create-tree', ['/bin/mkdir', `${stage}/tree`]);
      await exec('extract', sh(EXTRACT_SCRIPT, `${stage}/tree`), chunks);
      emit('transferring', 100);
      emit('finalizing');
      const commit = (
        await exec('commit', sh(COMMIT_SCRIPT, `${stage}/tree`, branch))
      ).stdout.trim();
      await writeFile(
        `${stage}/tree/.git/tpi-fixture.json`,
        `${JSON.stringify({ version: 1, attemptKey, branch, nonce })}\n`,
      );
      await applyIdentity(`${stage}/tree`);
      const manifest = (await list(`${stage}/tree`)).filter((n) => n !== '.git');
      await writeFile(`${stage}/MANIFEST`, manifest.map((n) => `${n}\n`).join(''));
      await writeFile(`${stage}/READY`, READY_CONTENT);
      await finishMoves({ name: '', path: stage, manifest }, manifest, []);
      await removeStage({ path: stage });
      return {
        kind: 'provisioned',
        ...(/^[0-9a-f]{40,64}$/.test(commit) ? { headCommit: commit } : {}),
      };
    }

    async function work(): Promise<ProvisionOutcome> {
      const names = await list('/workspace');
      const stages = await findStages(names);
      const others = names.filter((n) => !stages.some((s) => s.name === n));

      if (others.includes('.git')) {
        const marker = parseMarker(await readOptional('/workspace/.git/tpi-fixture.json'));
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
        // Re-applied on every call, so the identity is not lost if the student replaced `.git/config`.
        await applyIdentity('/workspace');
        const head = await headCommit();
        return { kind: 'already-present', ...(head === undefined ? {} : { headCommit: head }) };
      }

      const ready = stages.filter((s) => s.manifest !== undefined);
      const [resumable] = ready;
      if (resumable?.manifest !== undefined && ready.length === 1) {
        const marker = parseMarker(
          await readOptional(`${resumable.path}/tree/.git/tpi-fixture.json`),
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
      const volume = await engine.inspectVolume(request.workspace.volume);
      const volumeAttempt = volume.labels['tpi.attempt'];
      if (volumeAttempt !== undefined && volumeAttempt !== attemptKey) {
        throw new Conflict('The workspace belongs to another attempt.');
      }
      checkAborted();
      containerId = await engine.createContainer({
        name: `tpi-repoprov-${nonce}`,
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

  return {
    kind: FIXTURE_PROVISIONER_KIND,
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
      if (request.context.packaged && !demoBuild) {
        return provisionFailure('internal', {
          detail: 'The fixture repository provisioner is not available in a packaged build.',
        });
      }
      try {
        // Honours P6: the session must still be active. The token itself is dropped, never used.
        await request.credentials.token(PROVISION_MIN_TOKEN_VALIDITY_MS);
      } catch (error) {
        // Active but no token that valid for now: retryable. Anything else means no session.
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
          detail: 'Scripted failure of the fixture provisioner.',
        });
      }
      if (!isSafeBranch(request.repo.branch)) {
        return provisionFailure('internal', { detail: 'The branch name is not acceptable.' });
      }
      return run(request, call);
    },
  };
}

async function removeQuietly(engine: ContainerEnginePort, id: string): Promise<void> {
  try {
    await engine.removeContainer(id, { force: true });
  } catch {
    // Gone already, or the engine is down: session cleanup finds it by its labels (A5).
  }
}
