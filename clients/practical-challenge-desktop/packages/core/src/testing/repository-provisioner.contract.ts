/**
 * Conformance suite of the `RepositoryProvisioner` port (design section 6.7, DSK-018).
 *
 * Every adapter of the port must pass it: the fixture mock of this repository (on a fake engine in
 * unit tests, and on a real Docker daemon in an integration test) and the Git owner's adapter. It
 * only speaks the port: the adapter is given a workspace volume and a request, and everything the
 * suite checks about the result is observed through
 *
 * - the outcome and the progress events of the call,
 * - the (recording) engine the adapter runs on: what it created, with which labels, argument
 *   vectors, environments and networks, and what is left once it settled, and
 * - a `WorkspaceProbe` the adapter's test provides, because "what is in the volume" is storage, not
 *   port. In unit tests the probe reads a fake volume; against Docker it uses a helper container.
 *
 * ## Using it from another adapter
 *
 * ```ts
 * // my-adapter.contract.test.ts
 * import { describeRepositoryProvisionerContract } from '<repo>/packages/core/src/testing/repository-provisioner.contract';
 *
 * describeRepositoryProvisionerContract('git-proxy adapter', async () => ({
 *   provisioner: createMyProvisioner(...),
 *   engine: realOrFakeEngine,            // the guarded ContainerEnginePort the adapter will run on
 *   ideImage,                            // a verified image with git, tar, base64 and uid 1000
 *   createWorkspace: async ({ sessionId, attemptKey }) => ({ ...create a labelled volume... }),
 *   workspace: myProbe,                  // list / write / read / filesContaining
 *   dispose: async () => { ...remove volumes and containers the scenario created... },
 * }));
 * ```
 *
 * The factory runs once per scenario, so scenarios never share a volume. Optional capabilities
 * (`scriptFailure`, `hostSpawns`, `ideEgress`) switch on the scenarios that need them; a scenario
 * that cannot apply to an adapter can be listed in `options.skip` with a reason in review.
 *
 * Existing modules import test support by relative path (`testing/fakes`), and so does this one: it
 * imports `vitest`, so it is not part of the `@tpi/core` build or its public index.
 */
import { parsePinnedImage, type PinnedImage } from '@tpi/contracts';
import { createCancellationToken, type CancellationToken } from '../cancellation';
import { SessionEndedError } from '../errors';
import { ATTEMPT_LABEL_KEY, SESSION_LABEL_KEY, sessionLabels } from '../labels';
import type { ContainerEnginePort } from '../ports/container-engine';
import type {
  ProvisionOutcome,
  ProvisionProgress,
  RepositoryProvisioner,
  SessionTokenAccessor,
  WorkspaceRef,
} from '../ports/repository-provisioner';
import {
  PROVISION_ABORT_DEADLINE_MS,
  PROVISION_FAILURE_INFO,
  PROVISION_FAILURE_REASONS,
  PROVISION_MIN_TOKEN_VALIDITY_MS,
  PROVISION_PROGRESS_MAX_PER_SECOND,
  REPOSITORY_PROVISIONER_ROLE,
  isProvisionFailureReason,
  type ProvisionFailureReason,
} from '../repository-provisioning';
import { ROLE_LABEL_KEY, isWorkspaceVolume } from '../session-resource-cleaner';
import { createRecordingEngine, type RecordingEngine } from './recording-engine';
import { describe, expect, it } from 'vitest';

/** One entry of the workspace volume, as the probe sees it. */
export interface WorkspaceEntry {
  /** Relative POSIX path from the volume root, no leading `./` (`.git/HEAD`, `src/Main.java`). */
  readonly path: string;
  readonly kind: 'file' | 'dir' | 'symlink';
  readonly uid: number;
  readonly gid: number;
  /** Any stable digest of the content (files only); equal content must give an equal digest. */
  readonly digest?: string;
}

/** Looks into (and, as the student would, writes to) a workspace volume. */
export interface WorkspaceProbe {
  /** Every entry of the volume, recursively, `.git` included, in any order. */
  list(workspace: WorkspaceRef): Promise<readonly WorkspaceEntry[]>;
  /** Creates or overwrites a file as the student (uid 1000), creating the parent directories. */
  write(workspace: WorkspaceRef, path: string, content: string): Promise<void>;
  /** The UTF-8 content of a file, or `undefined` when there is none. */
  read(workspace: WorkspaceRef, path: string): Promise<string | undefined>;
  /** Paths of the regular files whose content contains `needle` (a secret, here). */
  filesContaining(workspace: WorkspaceRef, needle: string): Promise<readonly string[]>;
}

export interface ContractEnvironment {
  readonly provisioner: RepositoryProvisioner;
  /**
   * The engine the provisioner runs on. The suite hands a recording wrapper of it to the adapter in
   * `ProvisioningContext.engine`, and uses this raw one to look at what exists and to clean up.
   */
  readonly engine: ContainerEnginePort;
  /** Image for `ProvisioningContext.ideImage`: git, tar, base64 and the student user (uid 1000). */
  readonly ideImage: PinnedImage;
  /** Default `http://127.0.0.1:18080`. */
  readonly backendOrigin?: string;
  /** Set when the adapter is expected to use the IDE egress path; containers may then join it. */
  readonly ideEgress?: { readonly network: string; readonly proxyUrl: string };
  /**
   * Creates the empty workspace volume of one scenario the way setup does before the call (P4):
   * labelled `tpi.session`, `tpi.attempt` and `tpi.role=workspace`, mounted by nothing. A scenario
   * calls it several times with the same identity: every call must create a DISTINCT volume.
   */
  createWorkspace(identity: {
    readonly sessionId: string;
    readonly attemptKey: string;
  }): Promise<WorkspaceRef>;
  readonly workspace: WorkspaceProbe;
  /**
   * Optional. Makes the next call fail with `reason` before it touches the workspace (the failure
   * script of the fixture mock). It enables the per-reason scenarios.
   */
  scriptFailure?(reason: ProvisionFailureReason, extra?: { readonly retryAfterSec?: number }): void;
  /** Optional. argv of every process the adapter spawned on the HOST (outside the engine). */
  hostSpawns?(): readonly (readonly string[])[];
  /** Removes everything the scenario created (workspace volumes, containers of its session). */
  dispose(): Promise<void>;
}

export type ContractScenarioId =
  | 'daemon-unavailable'
  | 'crash-recovery'
  | 'abort'
  | 'token'
  | 'progress'
  | 'labels'
  | 'git-config';

/** A process an adapter ran in a container, with the environment of that container. */
interface GitInvocation {
  /** The command (and the container environment) as one string, for matching. */
  readonly text: string;
  readonly command: readonly string[];
  readonly env: Readonly<Record<string, string>>;
}

/**
 * Every `attachProcess` that runs git. The environment is the union of the environments of the
 * containers the adapter created (the recorder does not map ids to specs): a `GIT_CONFIG_*`
 * override in any of them counts.
 */
function gitInvocations(engine: RecordingEngine): GitInvocation[] {
  const env: Record<string, string> = {};
  for (const spec of engine.created.containers) Object.assign(env, spec.env, spec.secretEnv);
  const runs: GitInvocation[] = [];
  for (const attach of engine.attached) {
    const text = attach.command.join(' ');
    if (!/(^|[\s;&|/'"(])git(\s|$)/.test(text)) continue;
    runs.push({ text, command: attach.command, env });
  }
  return runs;
}

/**
 * A11: git must not read repo-local configuration the student could have written. A command is
 * neutral when it overrides the four settings that execute programs (`core.hooksPath`,
 * `core.fsmonitor`, `credential.helper`, `core.sshCommand`) on its command line or through
 * `GIT_CONFIG_*`, or runs against a git directory outside the workspace.
 */
function neutralizesRepoConfig(run: GitInvocation): boolean {
  const text = `${run.text} ${Object.entries(run.env)
    .map(([key, value]) => `${key}=${value}`)
    .join(' ')}`;
  const overridden = ['core.hooksPath', 'core.fsmonitor', 'credential.helper', 'core.sshCommand'];
  if (overridden.every((key) => text.includes(key))) return true;
  const gitDir = /(?:--git-dir[= ]|GIT_DIR=)(\S+)/.exec(text)?.[1];
  return gitDir !== undefined && !gitDir.replace(/^['"]/, '').startsWith('/workspace');
}

export interface ContractOptions {
  /** Crash sweep of A3: every operation (`'all'`, default) or this many evenly spaced ones. */
  readonly crashPoints?: 'all' | number;
  /** Per-scenario timeout in ms (default 60 000). */
  readonly timeoutMs?: number;
  /**
   * Scenarios that cannot apply to the adapter, each with the REASON (a scenario cannot be skipped
   * without one). The skipped scenario is reported as skipped with that reason, never as passed.
   */
  readonly skip?: Partial<Record<ContractScenarioId, string>>;
  /**
   * Capabilities the adapter does not offer, each with the reason. Without `scriptFailure` in the
   * environment, the per-reason scenarios of A10 FAIL unless `unsupported.scriptFailure` says why.
   */
  readonly unsupported?: { readonly scriptFailure?: string };
  /**
   * The adapter authenticates against the backend (default: true), so it must ask the token accessor
   * for at least `PROVISION_MIN_TOKEN_VALIDITY_MS` of validity (P6). Set to false only for an adapter
   * that never talks to the backend, and say so in review.
   */
  readonly authenticates?: boolean;
  /** Prefix of the generated session ids (Docker-safe; default `tpicontract`). */
  readonly idPrefix?: string;
}

type Result = {
  readonly outcome: ProvisionOutcome;
  readonly progress: readonly { readonly event: ProvisionProgress; readonly at: number }[];
  readonly elapsedMs: number;
};

interface CallOptions {
  readonly attemptKey?: string;
  readonly branch?: string;
  readonly signal?: CancellationToken;
  readonly credentials?: SessionTokenAccessor;
  readonly onProgress?: (event: ProvisionProgress) => void;
  /** The optional author identity delivered at pairing (Corte C). Applied to the repo config. */
  readonly identity?: { readonly login: string; readonly email: string };
}

const REPO_BRANCH = 'main';

/** Which entries `already-present` must leave exactly as they were (A1). */
function protectedState(entries: readonly WorkspaceEntry[]): Map<string, string> {
  const state = new Map<string, string>();
  for (const entry of entries) {
    const inGit = entry.path === '.git' || entry.path.startsWith('.git/');
    const protectedGit =
      entry.path === '.git/HEAD' ||
      entry.path === '.git/index' ||
      entry.path === '.git/refs/stash' ||
      entry.path.startsWith('.git/refs/heads/');
    if (!inGit || protectedGit) {
      state.set(
        entry.path,
        `${entry.kind}:${entry.digest ?? ''}:${String(entry.uid)}:${String(entry.gid)}`,
      );
    }
  }
  return state;
}

function fullState(entries: readonly WorkspaceEntry[]): Map<string, string> {
  return new Map(
    entries.map((e) => [e.path, `${e.kind}:${e.digest ?? ''}:${String(e.uid)}:${String(e.gid)}`]),
  );
}

/**
 * The `[user]` name/email of a Git config text, or empty members. Tolerant of real git's formatting
 * (`[user]\n\tname = X`) and of the fixture model; reads only the `[user]` section so a `[core]`
 * section can never masquerade as an applied identity. Identity lives in the workspace `.git/config`
 * (LOCAL), so it persists with the volume across a restart of the ephemeral `HOME`.
 */
function identityInConfig(config: string | undefined): { name?: string; email?: string } {
  const out: { name?: string; email?: string } = {};
  if (config === undefined) return out;
  let section = '';
  for (const raw of config.split('\n')) {
    const line = raw.trim();
    if (line.startsWith('[')) {
      section = line.toLowerCase();
      continue;
    }
    if (section !== '[user]') continue;
    const match = /^(name|email)\s*=\s*(.*)$/.exec(line);
    const key = match?.[1];
    if ((key === 'name' || key === 'email') && match?.[2] !== undefined) out[key] = match[2];
  }
  return out;
}

const EXPECTED_ORDERED = (state: Map<string, string>): [string, string][] =>
  [...state.entries()].sort(([a], [b]) => a.localeCompare(b));

/** What a scenario may do to opt out: vitest's `ctx.skip`, or the one of `runContractScenarios`. */
export interface ScenarioContext {
  skip(note?: string): void;
}

/** One check of the suite: a name, a timeout and a body that throws when the adapter breaks it. */
export interface ContractScenario {
  readonly name: string;
  readonly timeoutMs: number;
  run(ctx: ScenarioContext): Promise<void>;
}

/** The scenarios of the suite, as plain data: the shared source of the vitest suite and the runner. */
export function buildContractScenarios(
  factory: () => ContractEnvironment | Promise<ContractEnvironment>,
  options: ContractOptions = {},
): ContractScenario[] {
  const timeout = options.timeoutMs ?? 60_000;
  const prefix = options.idPrefix ?? 'tpicontract';
  const skipped = options.skip ?? {};
  const scenarios: ContractScenario[] = [];
  const add = (
    name: string,
    run: (ctx: ScenarioContext) => Promise<void>,
    timeoutMs: number = timeout,
  ): void => {
    scenarios.push({ name, run, timeoutMs });
  };
  let counter = 0;

  interface Scenario {
    readonly env: ContractEnvironment;
    readonly engine: RecordingEngine;
    readonly sessionId: string;
    readonly attemptKey: string;
    readonly secret: string;
    readonly tokenCalls: number[];
    revokeSession(): void;
    newWorkspace(over?: { sessionId?: string; attemptKey?: string }): Promise<WorkspaceRef>;
    call(workspace: WorkspaceRef, over?: CallOptions): Promise<Result>;
    /** What `DSK-012` recovery does after a crash: remove whatever carries the session label. */
    recover(): Promise<void>;
    expectNothingLeftBehind(): Promise<void>;
  }

  async function withScenario(
    body: (scenario: Scenario) => Promise<void>,
    ctx: ScenarioContext,
    scenarioId?: ContractScenarioId,
  ): Promise<void> {
    const reason = scenarioId === undefined ? undefined : skipped[scenarioId];
    if (reason !== undefined) {
      ctx.skip(`skipped by the adapter: ${reason}`);
      return;
    }
    const env = await factory();
    const engine = createRecordingEngine(env.engine);
    counter += 1;
    const unique = `${Math.random().toString(36).slice(2, 8)}${String(counter)}`;
    const sessionId = `${prefix}-${unique}`;
    const attemptKey = `a-${unique}`;
    const secret = `tpi-secret-token-${unique}-${Math.random().toString(36).slice(2)}`;
    const tokenCalls: number[] = [];
    let revoked = false;

    const scenario: Scenario = {
      env,
      engine,
      sessionId,
      attemptKey,
      secret,
      tokenCalls,
      revokeSession() {
        revoked = true;
      },
      newWorkspace: (over = {}) =>
        env.createWorkspace({
          sessionId: over.sessionId ?? sessionId,
          attemptKey: over.attemptKey ?? attemptKey,
        }),
      async call(workspace, over = {}) {
        const progress: { event: ProvisionProgress; at: number }[] = [];
        const accessor: SessionTokenAccessor = over.credentials ?? {
          token: (minValidityMs) => {
            tokenCalls.push(minValidityMs);
            return revoked ? Promise.reject(new SessionEndedError()) : Promise.resolve(secret);
          },
        };
        const startedAt = Date.now();
        const outcome = await env.provisioner.provision(
          {
            sessionId,
            attemptKey: over.attemptKey ?? attemptKey,
            repo: {
              url: `${env.backendOrigin ?? 'http://127.0.0.1:18080'}/assessment/git/${sessionId}/repo.git`,
              branch: over.branch ?? REPO_BRANCH,
              ...(over.identity === undefined
                ? {}
                : { authorLogin: over.identity.login, authorEmail: over.identity.email }),
            },
            workspace,
            credentials: accessor,
            context: {
              engine,
              ideImage: env.ideImage,
              ...(env.ideEgress === undefined ? {} : { ideEgress: env.ideEgress }),
              backendOrigin: env.backendOrigin ?? 'http://127.0.0.1:18080',
              packaged: false,
            },
          },
          {
            signal: over.signal ?? createCancellationToken(),
            onProgress: (event) => {
              progress.push({ event, at: Date.now() });
              over.onProgress?.(event);
            },
          },
        );
        return { outcome, progress, elapsedMs: Date.now() - startedAt };
      },
      async recover() {
        const filter = { labels: sessionLabels(sessionId) };
        for (const c of await env.engine.listContainers(filter)) {
          await env.engine.removeContainer(c.id, { force: true }).catch(() => undefined);
        }
        for (const n of await env.engine.listNetworks(filter)) {
          await env.engine.removeNetwork(n.id).catch(() => undefined);
        }
        for (const v of await env.engine.listVolumes(filter)) {
          if (!isWorkspaceVolume(v.labels)) {
            await env.engine.removeVolume(v.name).catch(() => undefined);
          }
        }
      },
      async expectNothingLeftBehind() {
        const filter = { labels: sessionLabels(sessionId) };
        const containers = (await env.engine.listContainers(filter)).map((c) => c.name);
        const networks = (await env.engine.listNetworks(filter)).map((n) => n.name);
        const volumes = (await env.engine.listVolumes(filter))
          .filter((v) => !isWorkspaceVolume(v.labels))
          .map((v) => v.name);
        expect({ containers, networks, volumes }).toEqual({
          containers: [],
          networks: [],
          volumes: [],
        });
      },
    };

    try {
      await body(scenario);
    } finally {
      engine.revive();
      await env.dispose();
    }
  }

  /** The suite's own idea of a well-formed outcome (A10). */
  function expectWellFormed(outcome: ProvisionOutcome, secret: string): void {
    expect(['provisioned', 'already-present', 'failed']).toContain(outcome.kind);
    if (outcome.kind === 'failed') {
      expect(isProvisionFailureReason(outcome.reason)).toBe(true);
      expect(outcome.retryable).toBe(PROVISION_FAILURE_INFO[outcome.reason].retry !== 'no');
      if (outcome.detail !== undefined) {
        expect(outcome.detail.length).toBeLessThanOrEqual(300);
        expect(outcome.detail).not.toMatch(/[\r\n]/);
        expect(outcome.detail).not.toMatch(/https?:\/\//i);
        expect(outcome.detail).not.toContain(secret);
      }
      if (outcome.retryAfterSec !== undefined) {
        expect(Number.isInteger(outcome.retryAfterSec)).toBe(true);
        expect(outcome.retryAfterSec).toBeGreaterThanOrEqual(0);
      }
    } else if (outcome.headCommit !== undefined) {
      expect(outcome.headCommit).toMatch(/^[0-9a-f]{40,64}$/);
    }
  }

  function expectKind(result: Result, kind: 'provisioned' | 'already-present'): void {
    const o = result.outcome;
    expect(o.kind === 'failed' ? `failed:${o.reason}:${o.detail ?? ''}` : o.kind).toBe(kind);
  }

  add('declares its kind and the images it needs, pinned by digest', async (ctx) => {
    await withScenario(({ env }) => {
      expect(env.provisioner.kind.trim()).not.toBe('');
      for (const image of env.provisioner.requiredImages()) {
        expect(parsePinnedImage(`${image.repository}@${image.digest}`).ok).toBe(true);
      }
      return Promise.resolve();
    }, ctx);
  });

  add(
    'provisions an empty workspace on repo.branch, owned by the student (A7)',
    async (ctx) => {
      await withScenario(async (s) => {
        const ws = await s.newWorkspace();
        const result = await s.call(ws);
        expectKind(result, 'provisioned');
        expectWellFormed(result.outcome, s.secret);
        if (options.authenticates !== false) {
          expect(
            s.tokenCalls.length,
            'an adapter that authenticates must ask the token accessor (P6, A4)',
          ).toBeGreaterThan(0);
          for (const minValidityMs of s.tokenCalls) {
            expect(minValidityMs).toBeGreaterThanOrEqual(PROVISION_MIN_TOKEN_VALIDITY_MS);
          }
        }

        const entries = await s.env.workspace.list(ws);
        expect(entries.some((e) => e.path === '.git' && e.kind === 'dir')).toBe(true);
        expect(entries.filter((e) => !e.path.startsWith('.git')).length).toBeGreaterThan(0);
        for (const entry of entries) {
          expect({ path: entry.path, uid: entry.uid, gid: entry.gid }).toEqual({
            path: entry.path,
            uid: ws.owner.uid,
            gid: ws.owner.gid,
          });
        }
        expect((await s.env.workspace.read(ws, '.git/HEAD'))?.trim()).toBe(
          `ref: refs/heads/${REPO_BRANCH}`,
        );
        await s.expectNothingLeftBehind();
      }, ctx);
    },
    timeout,
  );

  add(
    'answers already-present on a second call and changes nothing (A1)',
    async (ctx) => {
      await withScenario(async (s) => {
        const ws = await s.newWorkspace();
        const first = await s.call(ws);
        expectKind(first, 'provisioned');
        const before = EXPECTED_ORDERED(protectedState(await s.env.workspace.list(ws)));

        const second = await s.call(ws);
        expectKind(second, 'already-present');
        expectWellFormed(second.outcome, s.secret);
        if (first.outcome.kind === 'provisioned' && second.outcome.kind === 'already-present') {
          expect(second.outcome.headCommit).toBe(first.outcome.headCommit);
        }
        expect(EXPECTED_ORDERED(protectedState(await s.env.workspace.list(ws)))).toEqual(before);
        await s.expectNothingLeftBehind();
      }, ctx);
    },
    timeout,
  );

  add(
    'leaves student changes and untracked files untouched (A1)',
    async (ctx) => {
      await withScenario(async (s) => {
        const ws = await s.newWorkspace();
        expectKind(await s.call(ws), 'provisioned');

        const tracked = (await s.env.workspace.list(ws)).find(
          (e) => e.kind === 'file' && !e.path.startsWith('.git/'),
        );
        expect(tracked).toBeDefined();
        const trackedPath = tracked?.path ?? '';
        const original = (await s.env.workspace.read(ws, trackedPath)) ?? '';
        await s.env.workspace.write(ws, trackedPath, `${original}\n// student edit\n`);
        await s.env.workspace.write(ws, 'notes/student-notes.txt', 'my own notes\n');
        const before = EXPECTED_ORDERED(protectedState(await s.env.workspace.list(ws)));

        expectKind(await s.call(ws), 'already-present');

        expect(EXPECTED_ORDERED(protectedState(await s.env.workspace.list(ws)))).toEqual(before);
        expect(await s.env.workspace.read(ws, trackedPath)).toBe(`${original}\n// student edit\n`);
        expect(await s.env.workspace.read(ws, 'notes/student-notes.txt')).toBe('my own notes\n');
      }, ctx);
    },
    timeout,
  );

  add(
    'applies the delivered author identity to the repository LOCAL config, after the repository exists (Corte C)',
    async (ctx) => {
      await withScenario(async (s) => {
        const ws = await s.newWorkspace();
        const identity = { login: 'octocat', email: 'octocat@users.noreply.github.example' };
        const result = await s.call(ws, { identity });
        expectKind(result, 'provisioned');
        // `git config --local` cannot run before `.git` exists, so a success here already proves the
        // identity was written after the repository was created.
        const applied = identityInConfig(await s.env.workspace.read(ws, '.git/config'));
        expect(applied).toEqual({ name: identity.login, email: identity.email });
        await s.expectNothingLeftBehind();
      }, ctx);
    },
    timeout,
  );

  add(
    're-applies a replaced identity and keeps it in the workspace, not the ephemeral HOME (Corte C)',
    async (ctx) => {
      await withScenario(async (s) => {
        const ws = await s.newWorkspace();
        const identity = { login: 'octocat', email: 'octocat@users.noreply.github.example' };
        expectKind(await s.call(ws, { identity }), 'provisioned');
        // The student (or a restart of the ephemeral HOME) replaces `.git/config`. Because the probe
        // only sees the volume, an adapter that stored the identity in `$HOME/.gitconfig` or in the
        // container's throw-away global config would lose it here.
        await s.env.workspace.write(ws, '.git/config', '[core]\n\tbare = false\n');
        expectKind(await s.call(ws, { identity }), 'already-present');
        expect(identityInConfig(await s.env.workspace.read(ws, '.git/config'))).toEqual({
          name: identity.login,
          email: identity.email,
        });
        await s.expectNothingLeftBehind();
      }, ctx);
    },
    timeout,
  );

  add(
    "keeps each attempt's identity separate, with no cross-contamination (Corte C)",
    async (ctx) => {
      await withScenario(async (s) => {
        const alice = { login: 'alice', email: 'alice@users.noreply.github.example' };
        const bob = { login: 'bob', email: 'bob@users.noreply.github.example' };
        const a = await s.newWorkspace({ attemptKey: `${s.attemptKey}-a` });
        const b = await s.newWorkspace({ attemptKey: `${s.attemptKey}-b` });
        expectKind(
          await s.call(a, { attemptKey: `${s.attemptKey}-a`, identity: alice }),
          'provisioned',
        );
        expectKind(
          await s.call(b, { attemptKey: `${s.attemptKey}-b`, identity: bob }),
          'provisioned',
        );
        expect(identityInConfig(await s.env.workspace.read(a, '.git/config'))).toEqual({
          name: alice.login,
          email: alice.email,
        });
        expect(identityInConfig(await s.env.workspace.read(b, '.git/config'))).toEqual({
          name: bob.login,
          email: bob.email,
        });
        await s.expectNothingLeftBehind();
      }, ctx);
    },
    timeout,
  );

  add(
    'treats the identity as data, never interpolated into a shell line (Corte C)',
    async (ctx) => {
      await withScenario(async (s) => {
        const ws = await s.newWorkspace();
        // A shell-metacharacter email the contract still accepts: if it were interpolated instead of
        // passed as an argument, a shell would try to run `id`.
        const identity = { login: 'octocat', email: 'oc`id`@users.noreply.github.example' };
        expectKind(await s.call(ws, { identity }), 'provisioned');
        const applied = identityInConfig(await s.env.workspace.read(ws, '.git/config'));
        expect(applied).toEqual({ name: identity.login, email: identity.email });
        // The value must be its own argv element, never embedded inside a shell script string.
        const commands = s.engine.attached.map((a) => a.command);
        const asArgument = commands.some((command) => command.includes(identity.email));
        const embedded = commands.some((command) =>
          command.some((part) => part !== identity.email && part.includes(identity.email)),
        );
        expect(asArgument, 'the identity email must be passed as one argument').toBe(true);
        expect(embedded, 'the identity email must never be interpolated into a shell line').toBe(
          false,
        );
        await s.expectNothingLeftBehind();
      }, ctx);
    },
    timeout,
  );

  add(
    'invents no identity when the pair is absent or partial (Corte C)',
    async (ctx) => {
      await withScenario(async (s) => {
        const absent = await s.newWorkspace({ attemptKey: `${s.attemptKey}-absent` });
        expectKind(await s.call(absent, { attemptKey: `${s.attemptKey}-absent` }), 'provisioned');
        expect(identityInConfig(await s.env.workspace.read(absent, '.git/config'))).toEqual({});

        const partial = await s.newWorkspace({ attemptKey: `${s.attemptKey}-partial` });
        expectKind(
          await s.call(partial, {
            attemptKey: `${s.attemptKey}-partial`,
            identity: { login: 'octocat', email: '' },
          }),
          'provisioned',
        );
        expect(identityInConfig(await s.env.workspace.read(partial, '.git/config'))).toEqual({});
        await s.expectNothingLeftBehind();
      }, ctx);
    },
    timeout,
  );

  add(
    'preserves student work when re-applying the identity on an already-present repository (Corte C)',
    async (ctx) => {
      await withScenario(async (s) => {
        const ws = await s.newWorkspace();
        const identity = { login: 'octocat', email: 'octocat@users.noreply.github.example' };
        expectKind(await s.call(ws, { identity }), 'provisioned');
        const tracked = (await s.env.workspace.list(ws)).find(
          (e) => e.kind === 'file' && !e.path.startsWith('.git/'),
        );
        expect(tracked).toBeDefined();
        const trackedPath = tracked?.path ?? '';
        const original = (await s.env.workspace.read(ws, trackedPath)) ?? '';
        await s.env.workspace.write(ws, trackedPath, `${original}\n// student edit\n`);
        await s.env.workspace.write(ws, 'notes/student-notes.txt', 'my own notes\n');
        const before = EXPECTED_ORDERED(protectedState(await s.env.workspace.list(ws)));

        expectKind(await s.call(ws, { identity }), 'already-present');

        expect(EXPECTED_ORDERED(protectedState(await s.env.workspace.list(ws)))).toEqual(before);
        expect(await s.env.workspace.read(ws, trackedPath)).toBe(`${original}\n// student edit\n`);
        expect(await s.env.workspace.read(ws, 'notes/student-notes.txt')).toBe('my own notes\n');
        expect(identityInConfig(await s.env.workspace.read(ws, '.git/config'))).toEqual({
          name: identity.login,
          email: identity.email,
        });
      }, ctx);
    },
    timeout,
  );

  add(
    'fails with workspace-conflict on unknown content and removes nothing (A2)',
    async (ctx) => {
      await withScenario(async (s) => {
        const ws = await s.newWorkspace();
        await s.env.workspace.write(ws, 'unknown/readme.txt', 'not created by the app\n');
        const before = EXPECTED_ORDERED(fullState(await s.env.workspace.list(ws)));

        const result = await s.call(ws);
        expect(result.outcome).toMatchObject({
          kind: 'failed',
          reason: 'workspace-conflict',
          retryable: false,
        });
        expectWellFormed(result.outcome, s.secret);
        expect(EXPECTED_ORDERED(fullState(await s.env.workspace.list(ws)))).toEqual(before);
        await s.expectNothingLeftBehind();
      }, ctx);
    },
    timeout,
  );

  add(
    'fails with workspace-conflict on the repository of another attempt (A2)',
    async (ctx) => {
      await withScenario(async (s) => {
        const ws = await s.newWorkspace();
        expectKind(await s.call(ws), 'provisioned');
        const before = EXPECTED_ORDERED(fullState(await s.env.workspace.list(ws)));

        const other = await s.call(ws, { attemptKey: `${s.attemptKey}-other` });
        expect(other.outcome).toMatchObject({ kind: 'failed', reason: 'workspace-conflict' });
        expect(EXPECTED_ORDERED(fullState(await s.env.workspace.list(ws)))).toEqual(before);
        await s.expectNothingLeftBehind();
      }, ctx);
    },
    timeout,
  );

  add(
    'fails with workspace-conflict when another branch is the checked-out one (A2)',
    async (ctx) => {
      await withScenario(async (s) => {
        const ws = await s.newWorkspace();
        expectKind(await s.call(ws), 'provisioned');
        const before = EXPECTED_ORDERED(fullState(await s.env.workspace.list(ws)));

        const other = await s.call(ws, { branch: 'some-other-branch' });
        expect(other.outcome).toMatchObject({ kind: 'failed', reason: 'workspace-conflict' });
        expect(EXPECTED_ORDERED(fullState(await s.env.workspace.list(ws)))).toEqual(before);
      }, ctx);
    },
    timeout,
  );

  add(
    'cancels within 10 s when aborted during the transfer, leaves nothing and converges later (A6, A3)',
    async (ctx) => {
      await withScenario(
        async (s) => {
          const ws = await s.newWorkspace();
          const signal = createCancellationToken();
          const aborted = await s.call(ws, {
            signal,
            onProgress: (event) => {
              if (event.phase === 'transferring') signal.abort();
            },
          });
          expect(
            aborted.progress.some((p) => p.event.phase === 'transferring'),
            'an adapter must report `transferring` before it moves data (the suite aborts there)',
          ).toBe(true);
          expect(aborted.outcome).toMatchObject({
            kind: 'failed',
            reason: 'cancelled',
            retryable: false,
          });
          expect(aborted.elapsedMs).toBeLessThan(PROVISION_ABORT_DEADLINE_MS);
          await s.expectNothingLeftBehind();

          const again = await s.call(ws);
          expect(['provisioned', 'already-present']).toContain(again.outcome.kind);
          expectKind(await s.call(ws), 'already-present');
        },
        ctx,
        'abort',
      );
    },
    timeout,
  );

  add(
    'settles as cancelled, untouched, when the signal is already aborted (A6)',
    async (ctx) => {
      await withScenario(
        async (s) => {
          const ws = await s.newWorkspace();
          const signal = createCancellationToken();
          signal.abort();
          const result = await s.call(ws, { signal });
          expect(result.outcome).toMatchObject({ kind: 'failed', reason: 'cancelled' });
          expect(result.elapsedMs).toBeLessThan(PROVISION_ABORT_DEADLINE_MS);
          expect(await s.env.workspace.list(ws)).toEqual([]);
          await s.expectNothingLeftBehind();
        },
        ctx,
        'abort',
      );
    },
    timeout,
  );

  add(
    'converges after being killed at any point of a provisioning (A3)',
    async (ctx) => {
      await withScenario(
        async (s) => {
          const dryWorkspace = await s.newWorkspace();
          const before = s.engine.operations();
          expectKind(await s.call(dryWorkspace), 'provisioned');
          const total = s.engine.operations() - before;
          expect(total).toBeGreaterThan(0);

          const wanted = options.crashPoints ?? 'all';
          const points =
            wanted === 'all' || wanted >= total
              ? Array.from({ length: total }, (_, i) => i)
              : [
                  ...new Set(
                    Array.from({ length: wanted }, (_, i) =>
                      Math.floor((i * (total - 1)) / Math.max(1, wanted - 1)),
                    ),
                  ),
                ];

          for (const point of points) {
            const ws = await s.newWorkspace();
            s.engine.killAfter(point);
            const killed = await s.call(ws);
            expectWellFormed(killed.outcome, s.secret);
            if (killed.outcome.kind === 'failed') {
              expect(
                killed.outcome.reason,
                `engine killed after ${String(point)} of ${String(total)} operations`,
              ).toBe('daemon-unavailable');
            }
            s.engine.revive();
            await s.recover();

            const second = await s.call(ws);
            expect(
              ['provisioned', 'already-present'],
              `second call after a kill at operation ${String(point)} of ${String(total)}: ${JSON.stringify(second.outcome)}`,
            ).toContain(second.outcome.kind);
            expectKind(await s.call(ws), 'already-present');
            const entries = await s.env.workspace.list(ws);
            expect(entries.some((e) => e.path === '.git')).toBe(true);
            await s.expectNothingLeftBehind();
          }
        },
        ctx,
        'crash-recovery',
      );
    },
    timeout * 4,
  );

  add(
    'neutralizes repo-local git configuration before running git on a workspace the student poisoned (A11)',
    async (ctx) => {
      await withScenario(
        async (s) => {
          const ws = await s.newWorkspace();
          expectKind(await s.call(ws), 'provisioned');
          // What a student can plant in the volume: every repo-local setting that makes git run a
          // program of the student's choosing (the marker of the adapter is valid: it is a real one).
          await s.env.workspace.write(
            ws,
            '.git/config',
            [
              '[core]',
              '\trepositoryformatversion = 0',
              '\thooksPath = /workspace/evil-hooks',
              '\tfsmonitor = /workspace/evil-fsmonitor.sh',
              '\tsshCommand = /workspace/evil-ssh.sh',
              '[credential]',
              '\thelper = !/workspace/evil-credential.sh',
              '',
            ].join('\n'),
          );
          s.engine.resetRecords();
          const result = await s.call(ws);
          expectWellFormed(result.outcome, s.secret);

          const gitRuns = gitInvocations(s.engine);
          const unneutralized = gitRuns.filter((run) => !neutralizesRepoConfig(run));
          expect(
            unneutralized.map((run) => run.text),
            'every git command run on a student-writable workspace must neutralize repo-local configuration (A11)',
          ).toEqual([]);
          await s.expectNothingLeftBehind();
        },
        ctx,
        'git-config',
      );
    },
    timeout,
  );

  add(
    'never puts the token in an argument vector, an environment, the workspace or a log (A4)',
    async (ctx) => {
      await withScenario(
        async (s) => {
          const ws = await s.newWorkspace();
          const first = await s.call(ws);
          const second = await s.call(ws);
          const unknown = await s.newWorkspace();
          await s.env.workspace.write(unknown, 'x.txt', 'x');
          const conflict = await s.call(unknown);
          const results = [first, second, conflict];

          const leaks: string[] = [];
          const scan = (where: string, value: unknown): void => {
            if (JSON.stringify(value).includes(s.secret)) leaks.push(where);
          };
          for (const spec of s.engine.created.containers) {
            // `secretEnv` is the one accepted channel, and only for a container that is gone (A5).
            const visible: Record<string, unknown> = { ...spec };
            delete visible['secretEnv'];
            scan(`container ${spec.name}`, visible);
          }
          for (const spec of s.engine.created.networks) scan(`network ${spec.name}`, spec);
          for (const spec of s.engine.created.volumes) scan(`volume ${spec.name}`, spec);
          for (const attach of s.engine.attached) scan(`exec in ${attach.containerId}`, attach);
          for (const argv of s.env.hostSpawns?.() ?? []) scan('host process', argv);
          for (const r of results) {
            scan('progress', r.progress);
            scan('outcome', r.outcome);
          }
          expect(leaks).toEqual([]);
          expect(await s.env.workspace.filesContaining(ws, s.secret)).toEqual([]);
          await s.expectNothingLeftBehind();
        },
        ctx,
        'token',
      );
    },
    timeout,
  );

  add(
    'fails with session-ended, not retryable, when the token accessor rejects (D6)',
    async (ctx) => {
      await withScenario(async (s) => {
        const ws = await s.newWorkspace();
        s.revokeSession();
        const result = await s.call(ws);
        expect(result.outcome).toMatchObject({
          kind: 'failed',
          reason: 'session-ended',
          retryable: false,
        });
        expectWellFormed(result.outcome, s.secret);
        expect(await s.env.workspace.list(ws)).toEqual([]);
        await s.expectNothingLeftBehind();
      }, ctx);
    },
    timeout,
  );

  add(
    'fails with daemon-unavailable, not retryable, when the engine does not answer',
    async (ctx) => {
      await withScenario(
        async (s) => {
          const ws = await s.newWorkspace();
          s.engine.killAfter(0);
          const result = await s.call(ws);
          expect(result.outcome).toMatchObject({
            kind: 'failed',
            reason: 'daemon-unavailable',
            retryable: false,
          });
          expectWellFormed(result.outcome, s.secret);
          s.engine.revive();
          await s.recover();
          expectKind(await s.call(ws), 'provisioned');
        },
        ctx,
        'daemon-unavailable',
      );
    },
    timeout,
  );

  add(
    'reports progress sparingly and without URLs, paths or secrets (A9)',
    async (ctx) => {
      await withScenario(
        async (s) => {
          const ws = await s.newWorkspace();
          const result = await s.call(ws);
          expectKind(result, 'provisioned');

          let lastPercent = -1;
          for (const { event } of result.progress) {
            expect(['connecting', 'transferring', 'finalizing']).toContain(event.phase);
            expect(Object.keys(event).every((k) => k === 'phase' || k === 'percent')).toBe(true);
            expect(JSON.stringify(event)).not.toMatch(/\/|:\/\/|token|\\/i);
            if (event.phase === 'transferring' && event.percent !== undefined) {
              expect(event.percent).toBeGreaterThanOrEqual(0);
              expect(event.percent).toBeLessThanOrEqual(100);
              expect(event.percent).toBeGreaterThanOrEqual(lastPercent);
              lastPercent = event.percent;
            }
          }
          const stamps = result.progress.map((p) => p.at);
          for (const [i, start] of stamps.entries()) {
            const inWindow = stamps.slice(i).filter((t) => t - start < 1000).length;
            expect(inWindow).toBeLessThanOrEqual(PROVISION_PROGRESS_MAX_PER_SECOND);
          }
        },
        ctx,
        'progress',
      );
    },
    timeout,
  );

  add(
    'labels what it creates, keeps it off the network and removes it before settling (A5, A8)',
    async (ctx) => {
      await withScenario(
        async (s) => {
          const ws = await s.newWorkspace();
          expectKind(await s.call(ws), 'provisioned');
          const conflicted = await s.newWorkspace();
          await s.env.workspace.write(conflicted, 'other.txt', 'x');
          await s.call(conflicted);
          await s.call(ws);

          const expected = {
            [SESSION_LABEL_KEY]: s.sessionId,
            [ATTEMPT_LABEL_KEY]: s.attemptKey,
            [ROLE_LABEL_KEY]: REPOSITORY_PROVISIONER_ROLE,
          };
          const resources = [
            ...s.engine.created.containers.map((c) => ({ name: c.name, labels: c.labels })),
            ...s.engine.created.networks.map((n) => ({ name: n.name, labels: n.labels })),
            ...s.engine.created.volumes.map((v) => ({ name: v.name, labels: v.labels })),
          ];
          for (const resource of resources) {
            expect(resource.labels, `labels of ${resource.name}`).toMatchObject(expected);
          }
          const egress = s.env.ideEgress?.network;
          const isolatedProvisionerNetworks = s.engine.created.networks
            .filter((network) => network.internal)
            .map((network) => network.name);
          for (const spec of s.engine.created.containers) {
            expect(spec.ports ?? []).toEqual([]);
            for (const network of [spec.network, ...(spec.extraNetworks ?? [])]) {
              if (network !== undefined) {
                expect(
                  ['none', egress, ...isolatedProvisionerNetworks],
                  `network of ${spec.name}`,
                ).toContain(network);
              }
            }
          }
          await s.expectNothingLeftBehind();
        },
        ctx,
        'labels',
      );
    },
    timeout,
  );

  {
    for (const reason of PROVISION_FAILURE_REASONS) {
      add(
        `failure reasons (A10): reports ${reason} as the table says, without touching the workspace`,
        async (ctx) => {
          await withScenario(async (s) => {
            if (s.env.scriptFailure === undefined) {
              // Not applicable only when the adapter says so, with a reason: silence is a failure.
              const why = options.unsupported?.scriptFailure;
              if (why === undefined || why.trim() === '') {
                throw new Error(
                  'The environment has no `scriptFailure`: provide it, or declare `options.unsupported.scriptFailure` with the reason the adapter cannot script failures (A10).',
                );
              }
              ctx.skip(`unsupported: ${why}`);
              return;
            }
            const ws = await s.newWorkspace();
            const retryAfterSec = reason === 'unavailable' ? 30 : undefined;
            s.env.scriptFailure(reason, retryAfterSec === undefined ? {} : { retryAfterSec });
            const result = await s.call(ws);
            expect(result.outcome).toMatchObject({
              kind: 'failed',
              reason,
              retryable: PROVISION_FAILURE_INFO[reason].retry !== 'no',
              ...(retryAfterSec === undefined ? {} : { retryAfterSec }),
            });
            expectWellFormed(result.outcome, s.secret);
            expect(await s.env.workspace.list(ws)).toEqual([]);
            await s.expectNothingLeftBehind();
          }, ctx);
        },
        timeout,
      );
    }
  }
  return scenarios;
}

/**
 * Registers the suite in vitest. A scenario the adapter declared not applicable (`options.skip`,
 * with its reason) is registered as skipped and carries the reason in its name, so it is reported.
 */
export function describeRepositoryProvisionerContract(
  name: string,
  factory: () => ContractEnvironment | Promise<ContractEnvironment>,
  options: ContractOptions = {},
): void {
  describe(`RepositoryProvisioner contract: ${name}`, () => {
    for (const scenario of buildContractScenarios(factory, options)) {
      it(
        scenario.name,
        async (ctx) => {
          await scenario.run({ skip: (note) => ctx.skip(note) });
        },
        scenario.timeoutMs,
      );
    }
  });
}

/** What running one scenario of the suite programmatically ended with. */
export interface ContractScenarioResult {
  readonly name: string;
  readonly status: 'passed' | 'failed' | 'skipped';
  /** Why it failed, or the note it was skipped with. */
  readonly message?: string;
}

class ScenarioSkipped extends Error {}

/**
 * Runs the suite without vitest's `it`, so a test can ask "does this adapter pass?" and look at
 * which scenarios fail: the self-test of the suite (a deliberately broken adapter must fail it).
 */
export async function runContractScenarios(
  factory: () => ContractEnvironment | Promise<ContractEnvironment>,
  options: ContractOptions = {},
): Promise<ContractScenarioResult[]> {
  const results: ContractScenarioResult[] = [];
  for (const scenario of buildContractScenarios(factory, options)) {
    try {
      await scenario.run({
        skip: (note) => {
          throw new ScenarioSkipped(note ?? 'skipped');
        },
      });
      results.push({ name: scenario.name, status: 'passed' });
    } catch (error) {
      if (error instanceof ScenarioSkipped) {
        results.push({ name: scenario.name, status: 'skipped', message: error.message });
      } else {
        results.push({
          name: scenario.name,
          status: 'failed',
          message: error instanceof Error ? error.message : String(error),
        });
      }
    }
  }
  return results;
}
