import { fileURLToPath } from 'node:url';
import { describe, expect, it } from 'vitest';
import type { PinnedImage } from '@tpi/contracts';
import {
  PROVISION_FAILURE_REASONS,
  PortError,
  SessionTokenUnavailableError,
  createCancellationToken,
  type ProvisionOutcome,
  type ProvisionRequest,
  type ProvisionProgress,
  type WorkspaceRef,
} from '@tpi/core';
import { describeRepositoryProvisionerContract } from '../../../../../packages/core/src/testing/repository-provisioner.contract';
import {
  FIXTURE_PROVISIONER_KIND,
  IDENTITY_SCRIPT,
  createFixtureRepositoryProvisioner,
  parseFailureScript,
} from './fixture-repository-provisioner';
import { createFakeWorkspaceEngine } from './testing/fake-workspace-engine';

const FIXTURE_DIR = fileURLToPath(
  new URL('../../../../../mock-server/fixtures/repository/default', import.meta.url),
);
const IDE_IMAGE: PinnedImage = { repository: 'tpi-ide', digest: `sha256:${'a'.repeat(64)}` };

describeRepositoryProvisionerContract(
  'fixture mock on the fake engine',
  () => {
    const engine = createFakeWorkspaceEngine();
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    return {
      provisioner,
      engine,
      ideImage: IDE_IMAGE,
      createWorkspace: (identity) => engine.createWorkspace(identity),
      workspace: engine.probe,
      scriptFailure: (reason, extra) => {
        provisioner.scriptFailure(reason, extra);
      },
      dispose: () => Promise.resolve(),
    };
  },
  { crashPoints: 'all' },
);

const workspaceOf = (volume: string): WorkspaceRef => ({
  volume,
  mountPath: '/workspace',
  owner: { uid: 1000, gid: 1000 },
});

interface Rig {
  readonly engine: ReturnType<typeof createFakeWorkspaceEngine>;
  readonly workspace: WorkspaceRef;
  readonly request: (
    over?: Partial<ProvisionRequest> & { token?: () => Promise<string> },
  ) => ProvisionRequest;
}

async function rig(): Promise<Rig> {
  const engine = createFakeWorkspaceEngine();
  const sessionId = 'sess-1';
  const attemptKey = 'a-1';
  const workspace = await engine.createWorkspace({ sessionId, attemptKey });
  return {
    engine,
    workspace,
    request: (over = {}) => ({
      sessionId,
      attemptKey,
      repo: { url: 'http://127.0.0.1:18080/git/repo.git', branch: 'main' },
      workspace,
      credentials: { token: over.token ?? (() => Promise.resolve('secret-token')) },
      context: {
        engine,
        ideImage: IDE_IMAGE,
        backendOrigin: 'http://127.0.0.1:18080',
        packaged: false,
      },
      ...over,
    }),
  };
}

const options = (over: { signal?: ReturnType<typeof createCancellationToken> } = {}) => ({
  signal: over.signal ?? createCancellationToken(),
  onProgress: () => undefined,
});

describe('fixture provisioner (adapter specifics)', () => {
  it('identifies itself for the setup notice and needs no extra images', () => {
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    expect(provisioner.kind).toBe(FIXTURE_PROVISIONER_KIND);
    expect(provisioner.requiredImages()).toEqual([]);
  });

  it('seeds the whole fixture, one commit, no remote, marker inside .git', async () => {
    const { engine, workspace, request } = await rig();
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    const outcome = await provisioner.provision(request(), options());
    expect(outcome.kind).toBe('provisioned');
    const files = engine.files(workspace.volume);
    expect([...files.keys()]).toEqual(
      expect.arrayContaining([
        '/workspace/pom.xml',
        '/workspace/README.md',
        '/workspace/src/main/java/com/example/Calculator.java',
        '/workspace/.git/HEAD',
        '/workspace/.git/tpi-fixture.json',
      ]),
    );
    expect(files.get('/workspace/.git/config')).not.toMatch(/remote/);
    expect(JSON.parse(files.get('/workspace/.git/tpi-fixture.json') ?? '{}')).toMatchObject({
      version: 1,
      attemptKey: 'a-1',
      branch: 'main',
    });
    expect([...files.keys()].some((p) => p.includes('.tpi-fixture-'))).toBe(false);
  });

  it('runs one hardened, network-less container of the session and removes it', async () => {
    const { engine, workspace, request } = await rig();
    const created: unknown[] = [];
    const original = engine.createContainer.bind(engine);
    engine.createContainer = (spec) => {
      created.push(spec);
      return original(spec);
    };
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    await provisioner.provision(request(), options());
    expect(created).toHaveLength(1);
    expect(created[0]).toMatchObject({
      image: `tpi-ide@${IDE_IMAGE.digest}`,
      user: '1000:1000',
      network: 'none',
      readOnlyRootFs: true,
      dropAllCapabilities: true,
      noNewPrivileges: true,
      mounts: [{ volume: workspace.volume, target: '/workspace' }],
      labels: {
        'tpi.session': 'sess-1',
        'tpi.attempt': 'a-1',
        'tpi.role': 'repository-provisioner',
      },
    });
    expect(engine.containerNames()).toEqual([]);
  });

  it('resumes an interrupted move after READY instead of conflicting (A3)', async () => {
    const { engine, workspace, request } = await rig();
    const provisioner = createFixtureRepositoryProvisioner({
      fixtureDir: FIXTURE_DIR,
      newNonce: () => '0123456789abcdef',
    });
    // Kill the engine right after the first move out of the staging directory.
    const attach = engine.attachProcess.bind(engine);
    let moves = 0;
    engine.attachProcess = (r) => {
      if (r.command[0] === '/bin/mv' && (moves += 1) === 2) {
        return Promise.reject(new Error('power loss'));
      }
      return attach(r);
    };
    const first = await provisioner.provision(request(), options());
    expect(first).toMatchObject({ kind: 'failed', reason: 'internal' });
    expect(engine.files(workspace.volume).has('/workspace/.git/HEAD')).toBe(false);

    engine.attachProcess = attach;
    const second = await provisioner.provision(request(), options());
    expect(second.kind).toBe('provisioned');
    expect(engine.files(workspace.volume).has('/workspace/.git/tpi-fixture.json')).toBe(true);
    expect(
      [...engine.files(workspace.volume).keys()].some((p) => p.includes('.tpi-fixture-')),
    ).toBe(false);
  });

  it.each([
    '../escape',
    '/absolute',
    '.',
    '..',
    '.git',
    'README.md\nREADME.md',
    '.tpi-fixture-0123456789abcdef',
  ])('refuses unsafe recovered MANIFEST name %s without moves or deletion', async (name) => {
    const { engine, workspace, request } = await rig();
    const nonce = '0123456789abcdef';
    const stage = `/workspace/.tpi-fixture-${nonce}`;
    engine.plant(workspace.volume, `${stage}/STATE`, `tpi-fixture-stage 1 ${nonce}\n`);
    engine.plant(workspace.volume, `${stage}/READY`, 'ready\n');
    engine.plant(workspace.volume, `${stage}/MANIFEST`, `${name}\n`);
    engine.plant(
      workspace.volume,
      `${stage}/tree/.git/tpi-fixture.json`,
      JSON.stringify({ version: 1, attemptKey: 'a-1', branch: 'main', nonce }),
    );
    const before = new Map(engine.files(workspace.volume));
    const moves: unknown[] = [];
    engine.intercept((argv) => {
      if (argv[0] === '/bin/mv') moves.push(argv);
      return undefined;
    });
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    expect(await provisioner.provision(request(), options())).toMatchObject({
      kind: 'failed',
      reason: 'workspace-conflict',
    });
    expect(moves).toEqual([]);
    expect(engine.files(workspace.volume)).toEqual(before);
  });

  it('refuses a recovered stage whose marker nonce belongs to another stage', async () => {
    const { engine, workspace, request } = await rig();
    const nonce = '0123456789abcdef';
    const stage = `/workspace/.tpi-fixture-${nonce}`;
    engine.plant(workspace.volume, `${stage}/STATE`, `tpi-fixture-stage 1 ${nonce}\n`);
    engine.plant(workspace.volume, `${stage}/READY`, 'ready\n');
    engine.plant(workspace.volume, `${stage}/MANIFEST`, 'README.md\n');
    engine.plant(workspace.volume, `${stage}/tree/README.md`, 'work');
    engine.plant(
      workspace.volume,
      `${stage}/tree/.git/tpi-fixture.json`,
      JSON.stringify({ version: 1, attemptKey: 'a-1', branch: 'main', nonce: 'fedcba9876543210' }),
    );
    const before = new Map(engine.files(workspace.volume));
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    expect(await provisioner.provision(request(), options())).toMatchObject({
      kind: 'failed',
      reason: 'workspace-conflict',
    });
    expect(engine.files(workspace.volume)).toEqual(before);
  });

  it.each([
    { version: 2, nonce: '0123456789abcdef' },
    { version: 1, nonce: '../escape' },
    { version: 1 },
  ])('refuses malformed root marker %j without touching work', async (fields) => {
    const { engine, workspace, request } = await rig();
    engine.plant(
      workspace.volume,
      '/workspace/.git/tpi-fixture.json',
      JSON.stringify({
        attemptKey: 'a-1',
        branch: 'main',
        ...fields,
      }),
    );
    engine.plant(workspace.volume, '/workspace/student.txt', 'work');
    const before = new Map(engine.files(workspace.volume));
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    expect(await provisioner.provision(request(), options())).toMatchObject({
      kind: 'failed',
      reason: 'workspace-conflict',
    });
    expect(engine.files(workspace.volume)).toEqual(before);
  });

  it('refuses a staging directory it cannot prove it created (A2)', async () => {
    const { engine, workspace, request } = await rig();
    engine.plant(workspace.volume, '/workspace/.tpi-fixture-0123456789abcdef/mine.txt', 'student');
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    expect(await provisioner.provision(request(), options())).toMatchObject({
      kind: 'failed',
      reason: 'workspace-conflict',
    });
    expect(
      engine.files(workspace.volume).has('/workspace/.tpi-fixture-0123456789abcdef/mine.txt'),
    ).toBe(true);
  });

  it('removes an empty staging directory (nothing of value in it)', async () => {
    const { engine, workspace, request } = await rig();
    engine.plantDir(workspace.volume, '/workspace/.tpi-fixture-0123456789abcdef');
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    expect((await provisioner.provision(request(), options())).kind).toBe('provisioned');
    expect(
      [...engine.files(workspace.volume).keys()].some((p) => p.includes('.tpi-fixture-')),
    ).toBe(false);
  });

  it('treats a staging directory whose evidence write was cut short as its own', async () => {
    const { engine, workspace, request } = await rig();
    const stage = '/workspace/.tpi-fixture-0123456789abcdef';
    engine.plant(workspace.volume, `${stage}/STATE`, 'tpi-fixture-st'); // a prefix of the evidence
    engine.plant(workspace.volume, `${stage}/READY`, 'rea'); // READY cut short is not READY
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    expect((await provisioner.provision(request(), options())).kind).toBe('provisioned');
    expect(engine.files(workspace.volume).has(`${stage}/STATE`)).toBe(false);
  });

  it('maps a full disk inside the container to disk-full', async () => {
    const { engine, request } = await rig();
    engine.intercept((argv) =>
      argv.includes('base64 -d | tar -x --no-same-owner -C "$1"')
        ? { exitCode: 2, stderr: 'tar: x: Cannot write: No space left on device' }
        : undefined,
    );
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    expect(await provisioner.provision(request(), options())).toMatchObject({
      kind: 'failed',
      reason: 'disk-full',
      retryable: false,
    });
  });

  it('maps an unexpected exit status to internal with a sanitized detail', async () => {
    const { engine, request } = await rig();
    engine.intercept((argv) =>
      argv[0] === '/bin/mkdir' ? { exitCode: 7, stderr: 'secret path /home/x' } : undefined,
    );
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    const outcome = await provisioner.provision(request(), options());
    expect(outcome).toMatchObject({ kind: 'failed', reason: 'internal' });
    expect(JSON.stringify(outcome)).not.toContain('secret path');
  });

  it('distinguishes an unavailable daemon from a slow daemon', async () => {
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    for (const [code, reason] of [
      ['unavailable', 'daemon-unavailable'],
      ['permission', 'docker-permission'],
      ['timeout', 'timeout'],
      ['denied', 'internal'],
      ['unknown', 'internal'],
    ] as const) {
      const { engine, request } = await rig();
      engine.createContainer = () => Promise.reject(new PortError(code, 'engine said no'));
      expect(await provisioner.provision(request(), options())).toMatchObject({
        kind: 'failed',
        reason,
      });
    }
  });

  it('maps an engine message about a full disk to disk-full', async () => {
    const { engine, request } = await rig();
    engine.createContainer = () =>
      Promise.reject(new PortError('unknown', 'Docker failed: no space left on device'));
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    expect(await provisioner.provision(request(), options())).toMatchObject({
      kind: 'failed',
      reason: 'disk-full',
    });
  });

  it('stops the running command when cancelled in the middle of it (A6)', async () => {
    const { engine, workspace, request } = await rig();
    engine.intercept((argv) => (argv[0] === '/bin/mkdir' ? 'hang' : undefined));
    const signal = createCancellationToken();
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    const pending = provisioner.provision(request(), options({ signal }));
    await new Promise((resolve) => setTimeout(resolve, 10));
    signal.abort();
    expect(await pending).toMatchObject({ kind: 'failed', reason: 'cancelled' });
    expect(engine.containerNames()).toEqual([]);
    expect(await engine.probe.list(workspace)).toEqual([]);
  });

  it('maps an unusable fixture directory to internal', async () => {
    const { request } = await rig();
    const provisioner = createFixtureRepositoryProvisioner({
      fixtureDir: fileURLToPath(new URL('./does-not-exist', import.meta.url)),
    });
    expect(await provisioner.provision(request(), options())).toMatchObject({
      kind: 'failed',
      reason: 'internal',
      detail: 'The fixture directory is not usable.',
    });
  });

  it.each(['-rf', 'a..b', 'x//y', 'bad.lock', '.hidden', 'trail/', ''])(
    'refuses the branch %j without running anything',
    async (branch) => {
      const { engine, request } = await rig();
      const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
      const base = request();
      const outcome = await provisioner.provision(
        { ...base, repo: { ...base.repo, branch } },
        options(),
      );
      expect(outcome).toMatchObject({ kind: 'failed', reason: 'internal' });
      expect(engine.execLog).toEqual([]);
    },
  );

  it('accepts a branch with a slash and keeps it in the repository', async () => {
    const { engine, workspace, request } = await rig();
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    const base = request();
    const outcome = await provisioner.provision(
      { ...base, repo: { ...base.repo, branch: 'attempt/42' } },
      options(),
    );
    expect(outcome.kind).toBe('provisioned');
    expect(engine.files(workspace.volume).get('/workspace/.git/HEAD')).toBe(
      'ref: refs/heads/attempt/42\n',
    );
  });

  describe('packaged builds', () => {
    it('refuses to be created in a packaged build unless it is a labelled demo build', () => {
      expect(() =>
        createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR, packaged: true }),
      ).toThrow(RangeError);
      expect(() =>
        createFixtureRepositoryProvisioner({
          fixtureDir: FIXTURE_DIR,
          packaged: true,
          demoBuild: true,
        }),
      ).not.toThrow();
    });

    it('refuses a failure script in a packaged build, even a demo one', () => {
      expect(() =>
        createFixtureRepositoryProvisioner({
          fixtureDir: FIXTURE_DIR,
          packaged: true,
          demoBuild: true,
          failureScript: [{ reason: 'network' }],
        }),
      ).toThrow(RangeError);
    });

    it('refuses a call whose context says the app is packaged, and does nothing', async () => {
      const { engine, request } = await rig();
      const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
      const base = request();
      const outcome = await provisioner.provision(
        { ...base, context: { ...base.context, packaged: true } },
        options(),
      );
      expect(outcome).toMatchObject({ kind: 'failed', reason: 'internal', retryable: false });
      expect(engine.execLog).toEqual([]);
      expect(engine.containerNames()).toEqual([]);
    });

    it('works in a packaged demo build', async () => {
      const { request } = await rig();
      const provisioner = createFixtureRepositoryProvisioner({
        fixtureDir: FIXTURE_DIR,
        packaged: true,
        demoBuild: true,
      });
      const base = request();
      const outcome = await provisioner.provision(
        { ...base, context: { ...base.context, packaged: true } },
        options(),
      );
      expect(outcome.kind).toBe('provisioned');
    });
  });

  describe('failure script', () => {
    it('answers the scripted reasons in order, one per call, then works', async () => {
      const { request } = await rig();
      const provisioner = createFixtureRepositoryProvisioner({
        fixtureDir: FIXTURE_DIR,
        failureScript: parseFailureScript('network,unavailable:30,repo-not-ready*2'),
      });
      expect(provisioner.remainingScript()).toBe(4);
      const outcomes: ProvisionOutcome[] = [];
      for (let i = 0; i < 6; i += 1) {
        outcomes.push(await provisioner.provision(request(), options()));
      }
      expect(outcomes.map((o) => (o.kind === 'failed' ? o.reason : o.kind))).toEqual([
        'network',
        'unavailable',
        'repo-not-ready',
        'repo-not-ready',
        'provisioned',
        'already-present',
      ]);
      expect(outcomes[1]).toMatchObject({ retryAfterSec: 30, retryable: true });
      expect(provisioner.remainingScript()).toBe(0);
    });

    it('can express every reason of the taxonomy', () => {
      const script = parseFailureScript(PROVISION_FAILURE_REASONS.join(','));
      expect(script.map((s) => s.reason)).toEqual([...PROVISION_FAILURE_REASONS]);
    });

    it('fails before touching the engine', async () => {
      const { engine, request } = await rig();
      const provisioner = createFixtureRepositoryProvisioner({
        fixtureDir: FIXTURE_DIR,
        failureScript: [{ reason: 'disk-full' }],
      });
      await provisioner.provision(request(), options());
      expect(engine.execLog).toEqual([]);
      expect(engine.containerNames()).toEqual([]);
    });

    it.each(['', 'network,,disk-full'])('parses %j', (text) => {
      expect(() => parseFailureScript(text)).not.toThrow();
    });

    it.each(['exploded', 'network:x', 'network*', 'unavailable:30*abc', 'Network'])(
      'rejects the typo %j',
      (text) => {
        expect(() => parseFailureScript(text)).toThrow(RangeError);
      },
    );

    it('reports unavailable, retryable, when the session is active but the token cannot be renewed yet', async () => {
      const { engine, request } = await rig();
      const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
      const outcome = await provisioner.provision(
        request({ token: () => Promise.reject(new SessionTokenUnavailableError()) }),
        options(),
      );
      expect(outcome).toMatchObject({ kind: 'failed', reason: 'unavailable', retryable: true });
      expect(engine.execLog).toEqual([]);
    });

    it('still reports session-ended first when the token accessor rejects', async () => {
      const { request } = await rig();
      const provisioner = createFixtureRepositoryProvisioner({
        fixtureDir: FIXTURE_DIR,
        failureScript: [{ reason: 'network' }],
      });
      const outcome = await provisioner.provision(
        request({ token: () => Promise.reject(new Error('revoked')) }),
        options(),
      );
      expect(outcome).toMatchObject({ kind: 'failed', reason: 'session-ended' });
      expect(provisioner.remainingScript()).toBe(1);
    });
  });

  it('emits at most four progress events, in order', async () => {
    const { request } = await rig();
    const events: ProvisionProgress[] = [];
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    await provisioner.provision(request(), {
      signal: createCancellationToken(),
      onProgress: (e) => events.push(e),
    });
    expect(events).toEqual([
      { phase: 'connecting' },
      { phase: 'transferring', percent: 0 },
      { phase: 'transferring', percent: 100 },
      { phase: 'finalizing' },
    ]);
  });

  it('reads the head commit from the repository without writing (already-present)', async () => {
    const { engine, workspace, request } = await rig();
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    const first = await provisioner.provision(request(), options());
    const before = JSON.stringify([...engine.files(workspace.volume)]);
    const second = await provisioner.provision(request(), options());
    expect(second).toEqual({
      kind: 'already-present',
      ...(first.kind === 'provisioned' && first.headCommit !== undefined
        ? { headCommit: first.headCommit }
        : {}),
    });
    expect(JSON.stringify([...engine.files(workspace.volume)])).toBe(before);
    expect(workspaceOf(workspace.volume).volume).toBe(workspace.volume);
  });
});

/**
 * Corte C: the delivered author identity is written into the repository's LOCAL config (never the
 * ephemeral `HOME`), with the login and the email as positional arguments, so it persists with the
 * volume, survives the A11 neutralization and is never lost when the local config is replaced.
 */
describe('fixture provisioner author identity (Corte C)', () => {
  const IDENTITY = { authorLogin: 'student-gh', authorEmail: 'student@example.com' } as const;

  const withIdentity = (
    base: ProvisionRequest,
    identity: { authorLogin?: string; authorEmail?: string } = IDENTITY,
  ): ProvisionRequest => ({ ...base, repo: { ...base.repo, ...identity } });

  const configOf = (engine: ReturnType<typeof createFakeWorkspaceEngine>, volume: string): string =>
    engine.files(volume).get('/workspace/.git/config') ?? '';

  it('writes the identity into the local config with neutralized, positional git commands', async () => {
    const { engine, workspace, request } = await rig();
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    expect(await provisioner.provision(withIdentity(request()), options())).toMatchObject({
      kind: 'provisioned',
    });

    const config = configOf(engine, workspace.volume);
    expect(config).toContain('[user]');
    expect(config).toContain('name = student-gh');
    expect(config).toContain('email = student@example.com');

    const identityRuns = engine.execLog.filter((argv) => argv[2] === IDENTITY_SCRIPT);
    expect(identityRuns.length).toBeGreaterThan(0);
    for (const argv of identityRuns) {
      const text = argv.join(' ');
      for (const key of [
        'core.hooksPath',
        'core.fsmonitor',
        'credential.helper',
        'core.sshCommand',
      ]) {
        expect(text).toContain(key);
      }
      expect(text).toContain('--local');
      expect(text).not.toContain('--global');
      expect(text).toContain('GIT_CONFIG_GLOBAL=/dev/null');
      // The received text travels as positional arguments, never inside the script.
      expect(argv[2]).not.toContain('student-gh');
      expect(argv[2]).not.toContain('student@example.com');
      expect(argv).toContain('student-gh');
      expect(argv).toContain('student@example.com');
    }
  });

  it('survives a restart with the same volume and re-applies after the local config is replaced', async () => {
    const { engine, workspace, request } = await rig();
    const first = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    expect(await first.provision(withIdentity(request()), options())).toMatchObject({
      kind: 'provisioned',
    });
    await engine.probe.write(withIdentity(request()).workspace, 'notes/student.txt', 'my notes\n');

    // A restart: a brand-new provisioner instance over the same volume, config wiped by the student.
    engine.plant(workspace.volume, '/workspace/.git/config', '[core]\n\tbare = false\n');
    const restarted = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    expect(await restarted.provision(withIdentity(request()), options())).toMatchObject({
      kind: 'already-present',
    });

    expect(configOf(engine, workspace.volume)).toContain('name = student-gh');
    expect(configOf(engine, workspace.volume)).toContain('email = student@example.com');
    expect(await engine.probe.read(workspace, 'notes/student.txt')).toBe('my notes\n');
  });

  it('keeps the identity after the student poisons the local config (A11)', async () => {
    const { engine, workspace, request } = await rig();
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    expect(await provisioner.provision(withIdentity(request()), options())).toMatchObject({
      kind: 'provisioned',
    });
    engine.plant(
      workspace.volume,
      '/workspace/.git/config',
      [
        '[core]',
        '\thooksPath = /workspace/evil-hooks',
        '\tfsmonitor = /workspace/evil-fsmonitor.sh',
        '\tsshCommand = /workspace/evil-ssh.sh',
        '[credential]',
        '\thelper = !/workspace/evil-credential.sh',
        '',
      ].join('\n'),
    );
    engine.execLog.length = 0;
    expect(await provisioner.provision(withIdentity(request()), options())).toMatchObject({
      kind: 'already-present',
    });
    expect(configOf(engine, workspace.volume)).toContain('name = student-gh');
    // Every git run over the poisoned workspace still carries the A11 neutralization.
    for (const argv of engine.execLog) {
      const text = argv.join(' ');
      if (!/(^|[\s;&|/'"(])git(\s|$)/.test(text)) continue;
      for (const key of [
        'core.hooksPath',
        'core.fsmonitor',
        'credential.helper',
        'core.sshCommand',
      ]) {
        expect(text).toContain(key);
      }
    }
  });

  it('does not cross-contaminate the identities of two attempts', async () => {
    const { engine, request } = await rig();
    const other = await engine.createWorkspace({ sessionId: 'sess-1', attemptKey: 'a-2' });
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    const base = request();
    expect(
      await provisioner.provision(
        { ...base, repo: { ...base.repo, authorLogin: 'first-gh', authorEmail: 'first@e.com' } },
        options(),
      ),
    ).toMatchObject({ kind: 'provisioned' });
    expect(
      await provisioner.provision(
        {
          ...base,
          attemptKey: 'a-2',
          workspace: other,
          repo: { ...base.repo, authorLogin: 'second-gh', authorEmail: 'second@e.com' },
        },
        options(),
      ),
    ).toMatchObject({ kind: 'provisioned' });

    const first = configOf(engine, base.workspace.volume);
    const second = configOf(engine, other.volume);
    expect(first).toContain('name = first-gh');
    expect(first).not.toContain('second-gh');
    expect(second).toContain('name = second-gh');
    expect(second).not.toContain('first-gh');
  });

  it('leaves student work untouched while applying the identity on already-present', async () => {
    const { engine, workspace, request } = await rig();
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    expect(await provisioner.provision(withIdentity(request()), options())).toMatchObject({
      kind: 'provisioned',
    });
    await engine.probe.write(workspace, 'README.md', '# My own work\n');
    await engine.probe.write(workspace, 'notes/todo.txt', 'todo\n');
    const before = new Map(
      [...engine.files(workspace.volume).entries()].filter(
        ([path]) => path !== '/workspace/.git/config',
      ),
    );

    expect(await provisioner.provision(withIdentity(request()), options())).toMatchObject({
      kind: 'already-present',
    });

    expect(await engine.probe.read(workspace, 'README.md')).toBe('# My own work\n');
    expect(await engine.probe.read(workspace, 'notes/todo.txt')).toBe('todo\n');
    for (const [path, content] of before) {
      expect(engine.files(workspace.volume).get(path)).toBe(content);
    }
  });

  it('applies the identity on the resume path after a crash', async () => {
    const { engine, workspace, request } = await rig();
    const provisioner = createFixtureRepositoryProvisioner({
      fixtureDir: FIXTURE_DIR,
      newNonce: () => '0123456789abcdef',
    });
    const attach = engine.attachProcess.bind(engine);
    let moves = 0;
    engine.attachProcess = (r) => {
      if (r.command[0] === '/bin/mv' && (moves += 1) === 2) {
        return Promise.reject(new Error('power loss'));
      }
      return attach(r);
    };
    const requestWithIdentity = withIdentity(request());
    expect(await provisioner.provision(requestWithIdentity, options())).toMatchObject({
      kind: 'failed',
      reason: 'internal',
    });
    engine.attachProcess = attach;
    expect(await provisioner.provision(requestWithIdentity, options())).toMatchObject({
      kind: 'provisioned',
    });
    expect(configOf(engine, workspace.volume)).toContain('name = student-gh');
    expect(configOf(engine, workspace.volume)).toContain('email = student@example.com');
  });

  it('runs the full lifecycle without losing identity or work, and cancel leaves nothing', async () => {
    const { engine, workspace, request } = await rig();
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    const withId = withIdentity(request());

    expect(await provisioner.provision(withId, options())).toMatchObject({ kind: 'provisioned' });
    await engine.probe.write(workspace, 'src/own.txt', 'work\n');
    expect(await provisioner.provision(withId, options())).toMatchObject({
      kind: 'already-present',
    });
    expect(await engine.probe.read(workspace, 'src/own.txt')).toBe('work\n');
    expect(configOf(engine, workspace.volume)).toContain('name = student-gh');

    // A fresh attempt cancelled mid-transfer leaves an empty workspace, then provisions cleanly.
    const fresh = await engine.createWorkspace({ sessionId: 'sess-1', attemptKey: 'a-2' });
    const signal = createCancellationToken();
    expect(
      await provisioner.provision(
        { ...withId, attemptKey: 'a-2', workspace: fresh },
        {
          signal,
          onProgress: (event) => {
            if (event.phase === 'transferring') signal.abort();
          },
        },
      ),
    ).toMatchObject({ kind: 'failed', reason: 'cancelled' });
    expect(await engine.probe.list(fresh)).toEqual([]);
    expect(
      await provisioner.provision({ ...withId, attemptKey: 'a-2', workspace: fresh }, options()),
    ).toMatchObject({ kind: 'provisioned' });
    expect(engine.files(fresh.volume).get('/workspace/.git/config') ?? '').toContain(
      'name = student-gh',
    );
  });

  it.each([
    ['control character in the login', { authorLogin: 'a\nb', authorEmail: 'a@e.com' }],
    ['login beyond the bound', { authorLogin: 'a'.repeat(101), authorEmail: 'a@e.com' }],
    ['email beyond the bound', { authorLogin: 'abc', authorEmail: `${'a'.repeat(300)}@e.com` }],
    ['control character in the email', { authorLogin: 'abc', authorEmail: 'a\tb@e.com' }],
    ['a partial pair', { authorLogin: 'abc' }],
    ['a malformed email', { authorLogin: 'abc', authorEmail: 'not-an-email' }],
  ])('treats %s as absent, never interpolating it', async (_label, identity) => {
    const { engine, workspace, request } = await rig();
    const provisioner = createFixtureRepositoryProvisioner({ fixtureDir: FIXTURE_DIR });
    const outcome = await provisioner.provision(withIdentity(request(), identity), options());
    expect(outcome).toMatchObject({ kind: 'provisioned' });
    expect(configOf(engine, workspace.volume)).not.toContain('[user]');
    for (const argv of engine.execLog) expect(argv.join(' ')).not.toContain('a@e.com');
  });
});
