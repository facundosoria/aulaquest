import { describe, expect, it } from 'vitest';
import { PortError, sessionLabels, workspaceVolumeLabels, type ContainerSpec } from '@tpi/core';
import { createDockerEngine } from './docker-engine';
import type {
  CommandResult,
  CommandRunner,
  InteractiveRunner,
  StreamHandlers,
  StreamRunner,
} from './exec';

const DIGEST = `sha256:${'a'.repeat(64)}`;
const OTHER = `sha256:${'b'.repeat(64)}`;
const IMAGE = `alpine@${DIGEST}`;
const ID = 'c'.repeat(64);

const ok = (stdout = '', stderr = ''): CommandResult => ({
  exitCode: 0,
  stdout: Buffer.from(stdout),
  stderr: Buffer.from(stderr),
});
const failed = (stderr: string): CommandResult => ({
  exitCode: 1,
  stdout: Buffer.alloc(0),
  stderr: Buffer.from(stderr),
  failure: 'failed',
});
const noProcess = (failure: 'not-found' | 'timeout'): CommandResult => ({
  exitCode: null,
  stdout: Buffer.alloc(0),
  stderr: Buffer.alloc(0),
  failure,
});

/** Answers each docker call with the first matching handler; records every call. */
function engineWith(
  handlers: readonly [match: string, reply: CommandResult | (() => CommandResult)][],
  stream?: StreamRunner,
) {
  const calls: string[][] = [];
  const run: CommandRunner = (file, args) => {
    calls.push([file, ...args]);
    const line = args.join(' ');
    const hit = handlers.find(([match]) => line.startsWith(match));
    const reply = hit?.[1];
    return Promise.resolve(
      typeof reply === 'function' ? reply() : (reply ?? failed('unexpected call: ' + line)),
    );
  };
  const engine = createDockerEngine({
    platform: 'linux',
    run,
    ...(stream === undefined ? {} : { stream }),
  });
  return { engine, calls };
}

const spec = (overrides: Record<string, unknown> = {}): ContainerSpec => ({
  name: 'tpi-s1-ide',
  image: IMAGE,
  labels: sessionLabels('s1', { 'tpi.role': 'ide' }),
  user: '10001:10001',
  readOnlyRootFs: true,
  dropAllCapabilities: true,
  noNewPrivileges: true,
  ...overrides,
});

describe('pullByDigest', () => {
  it('rejects leading flags in pull, inspect and presence checks before calling Docker', async () => {
    const { engine, calls } = engineWith([]);
    const bad = `--help@${DIGEST}`;
    await expect(engine.pullByDigest(bad, DIGEST as `sha256:${string}`)).rejects.toMatchObject({
      code: 'denied',
    });
    await expect(engine.hasImage(bad)).rejects.toMatchObject({ code: 'denied' });
    await expect(engine.inspectImage(bad)).rejects.toMatchObject({ code: 'denied' });
    expect(calls).toEqual([]);
  });

  it('pulls and verifies the pulled digest', async () => {
    const { engine, calls } = engineWith([
      ['pull', ok('docker.io/library/alpine@' + DIGEST)],
      ['image inspect', ok(JSON.stringify([`alpine@${DIGEST}`]))],
    ]);
    await engine.pullByDigest(IMAGE, DIGEST as `sha256:${string}`);
    expect(calls[0]).toEqual(['docker', 'pull', '--platform=linux/amd64', '--quiet', IMAGE]);
  });

  it('rejects an image pinned to another digest than expected, without pulling', async () => {
    const { engine, calls } = engineWith([]);
    await expect(engine.pullByDigest(IMAGE, OTHER as `sha256:${string}`)).rejects.toMatchObject({
      code: 'integrity',
    });
    expect(calls).toHaveLength(0);
  });

  it('rejects when the pulled image does not carry the expected digest', async () => {
    const { engine } = engineWith([
      ['pull', ok()],
      ['image inspect', ok(JSON.stringify([`alpine@${OTHER}`]))],
    ]);
    await expect(engine.pullByDigest(IMAGE, DIGEST as `sha256:${string}`)).rejects.toMatchObject({
      code: 'integrity',
    });
  });

  it('rejects tag-only references and surfaces pull failures', async () => {
    const tagged = engineWith([]);
    await expect(
      tagged.engine.pullByDigest('alpine:3.20', DIGEST as `sha256:${string}`),
    ).rejects.toMatchObject({ code: 'denied' });

    const denied = engineWith([['pull', failed('pull access denied for alpine')]]);
    await expect(
      denied.engine.pullByDigest(IMAGE, DIGEST as `sha256:${string}`),
    ).rejects.toMatchObject({ code: 'denied' });
  });

  it('reports an unreadable digest list', async () => {
    const { engine } = engineWith([
      ['pull', ok()],
      ['image inspect', ok('nope')],
    ]);
    await expect(engine.pullByDigest(IMAGE, DIGEST as `sha256:${string}`)).rejects.toMatchObject({
      code: 'invalid-response',
    });
  });

  it.each<[string, string]>([
    ['manifest for alpine@sha256:0123 not found: manifest unknown: manifest unknown', 'not-found'],
    [
      'Error response from daemon: Get "https://registry-1.docker.io/v2/": dial tcp: lookup registry-1.docker.io: no such host',
      'network',
    ],
    ['Error response from daemon: net/http: TLS handshake timeout', 'network'],
    ['read tcp 10.0.0.2:5000->1.2.3.4:443: read: connection reset by peer', 'network'],
    ['Get "https://ghcr.io/v2/": context deadline exceeded', 'network'],
    ['toomanyrequests: You have reached your pull rate limit', 'rate-limited'],
    ['received unexpected HTTP status: 503 Service Unavailable', 'rate-limited'],
    ['received unexpected HTTP status: 502 Bad Gateway', 'rate-limited'],
    ['write /var/lib/docker/tmp/GetImageBlob: no space left on device', 'disk-full'],
    ['Cannot connect to the Docker daemon at unix:///var/run/docker.sock', 'unavailable'],
    [
      'permission denied while trying to connect to the Docker daemon socket at unix:///var/run/docker.sock: Post "http://%2Fvar%2Frun%2Fdocker.sock/v1.47/images/create": dial unix /var/run/docker.sock: connect: permission denied',
      'permission',
    ],
    [
      'permission denied while trying to connect to the Docker daemon socket at npipe:////./pipe/dockerDesktopLinuxEngine: Post "http://%2F%2F.%2Fpipe%2FdockerDesktopLinuxEngine/v1.47/images/create": open //./pipe/dockerDesktopLinuxEngine: Access is denied.',
      'permission',
    ],
    ['something nobody planned for', 'unknown'],
  ])('classifies the pull failure "%s" as %s', async (stderr, code) => {
    const { engine } = engineWith([['pull', failed(stderr)]]);
    await expect(engine.pullByDigest(IMAGE, DIGEST as `sha256:${string}`)).rejects.toMatchObject({
      code,
    });
  });

  it('classifies a pull that outlived its time budget as a timeout', async () => {
    const { engine } = engineWith([['pull', noProcess('timeout')]]);
    await expect(engine.pullByDigest(IMAGE, DIGEST as `sha256:${string}`)).rejects.toMatchObject({
      code: 'timeout',
    });
  });
});

describe('inspectImage', () => {
  it('reads a locally built platform image by its exact image id on the classic store', async () => {
    const local = `tpi-ide@${DIGEST}`;
    const { engine } = engineWith([
      [`image inspect --format {{.Id}} ${DIGEST}`, ok(DIGEST)],
      [`image inspect ${DIGEST}`, ok(JSON.stringify([{ Id: DIGEST, RepoDigests: null }]))],
      ['image inspect', failed('Error: No such image: tpi-ide')],
    ]);
    expect(await engine.inspectImage(local)).toEqual({ id: DIGEST, repoDigests: [] });
  });
  it('reads the id, the recorded digests and the size back from the engine', async () => {
    const { engine, calls } = engineWith([
      [
        'image inspect',
        ok(JSON.stringify([{ Id: OTHER, RepoDigests: [`alpine@${DIGEST}`], Size: 7_800_000 }])),
      ],
    ]);
    expect(await engine.inspectImage(IMAGE)).toEqual({
      id: OTHER,
      repoDigests: [`alpine@${DIGEST}`],
      sizeBytes: 7_800_000,
    });
    expect(calls[0]).toEqual(['docker', 'image', 'inspect', IMAGE]);
  });

  it('answers undefined for an image that is not there and tolerates a missing size or digests', async () => {
    expect(
      await engineWith([
        ['image inspect', failed('Error response from daemon: No such image: alpine')],
      ]).engine.inspectImage(IMAGE),
    ).toBeUndefined();
    expect(
      await engineWith([
        ['image inspect', ok(JSON.stringify([{ Id: OTHER, RepoDigests: null }]))],
      ]).engine.inspectImage(IMAGE),
    ).toEqual({ id: OTHER, repoDigests: [] });
  });

  it('rethrows an engine that is down and refuses an unsafe reference', async () => {
    await expect(
      engineWith([
        ['image inspect', failed('Cannot connect to the Docker daemon')],
      ]).engine.inspectImage(IMAGE),
    ).rejects.toMatchObject({ code: 'unavailable' });
    await expect(engineWith([]).engine.inspectImage('--all')).rejects.toMatchObject({
      code: 'denied',
    });
  });

  it('reports an answer that is not an image', async () => {
    await expect(
      engineWith([['image inspect', ok('[{}]')]]).engine.inspectImage(IMAGE),
    ).rejects.toMatchObject({ code: 'invalid-response' });
  });
});

describe('hasImage', () => {
  it('recognizes an exact local platform image id on the classic store', async () => {
    const { engine } = engineWith([
      [`image inspect --format {{.Id}} ${DIGEST}`, ok(DIGEST)],
      ['image inspect', failed('Error: No such image: tpi-ide')],
    ]);
    expect(await engine.hasImage(`tpi-ide@${DIGEST}`)).toBe(true);
  });
  it('requires the pinned digest to be present locally', async () => {
    const match = engineWith([['image inspect', ok(JSON.stringify([`alpine@${DIGEST}`]))]]);
    expect(await match.engine.hasImage(IMAGE)).toBe(true);
    const other = engineWith([['image inspect', ok(JSON.stringify([`alpine@${OTHER}`]))]]);
    expect(await other.engine.hasImage(IMAGE)).toBe(false);
    expect(await other.engine.hasImage('alpine:3.20')).toBe(true);
  });

  it('is false for a missing image and rethrows other failures', async () => {
    expect(
      await engineWith([['image inspect', failed('Error: No such image: alpine')]]).engine.hasImage(
        IMAGE,
      ),
    ).toBe(false);
    await expect(
      engineWith([
        ['image inspect', failed('Cannot connect to the Docker daemon')],
      ]).engine.hasImage(IMAGE),
    ).rejects.toMatchObject({ code: 'unavailable' });
  });
});

describe('createContainer', () => {
  const volumeJson = (labels: Record<string, string> | null) =>
    JSON.stringify([{ Name: 'tpi-s1-ws', Labels: labels }]);

  it('asks Docker not to copy image content and ownership into a volume with noCopy', async () => {
    const { engine, calls } = engineWith([
      ['volume inspect', ok(volumeJson(workspaceVolumeLabels('s1')))],
      ['create', ok(ID + '\n')],
    ]);
    await engine.createContainer(
      spec({ mounts: [{ volume: 'tpi-s1-ws', target: '/workspace', noCopy: true }] }),
    );
    expect(calls[1]).toContain('type=volume,source=tpi-s1-ws,target=/workspace,volume-nocopy');
  });

  it('mounts an image folder read-only with image-subpath (the .NET SDK for the IDE)', async () => {
    const { engine, calls } = engineWith([['create', ok(ID + '\n')]]);
    await engine.createContainer(
      spec({
        imageMounts: [{ image: IMAGE, subpath: 'usr/share/dotnet', target: '/opt/tpi/dotnet' }],
      }),
    );
    expect(calls[0]).toContain(
      `type=image,source=${IMAGE},target=/opt/tpi/dotnet,image-subpath=usr/share/dotnet,readonly`,
    );
  });

  it('mounts a whole image read-only without image-subpath (the C# toolchain for the IDE)', async () => {
    const { engine, calls } = engineWith([['create', ok(ID + '\n')]]);
    await engine.createContainer(
      spec({ imageMounts: [{ image: IMAGE, target: '/opt/tpi/csharp-toolchain' }] }),
    );
    expect(calls[0]).toContain(
      `type=image,source=${IMAGE},target=/opt/tpi/csharp-toolchain,readonly`,
    );
  });

  it('only lets a tmpfs run executables when asked to', async () => {
    const { engine, calls } = engineWith([['create', ok(ID + '\n')]]);
    await engine.createContainer(
      spec({
        tmpfs: [{ target: '/tmp', exec: true }, { target: '/run' }],
      }),
    );
    expect(calls[0]).toContain('/tmp:rw,nosuid,nodev,exec');
    expect(calls[0]).toContain('/run:rw,nosuid,nodev');
  });

  it('joins the extra networks before the container can start', async () => {
    const { engine, calls } = engineWith([
      [
        'network inspect',
        ok(
          JSON.stringify([
            { Name: 'tpi-int', Labels: { 'tpi.session': 's1' } },
            { Name: 'tpi-out', Labels: { 'tpi.session': 's1' } },
          ]),
        ),
      ],
      ['create', ok(ID)],
      ['network connect', ok()],
    ]);
    await engine.createContainer(spec({ network: 'tpi-int', extraNetworks: ['tpi-out'] }));
    expect(calls[1]).toContain('tpi-int');
    expect(calls[2]).toEqual(['docker', 'network', 'connect', 'tpi-out', ID]);
  });

  it('removes the container when an extra network cannot be joined', async () => {
    const { engine, calls } = engineWith([
      [
        'network inspect',
        ok(
          JSON.stringify([
            { Name: 'tpi-int', Labels: { 'tpi.session': 's1' } },
            { Name: 'tpi-out', Labels: { 'tpi.session': 's1' } },
          ]),
        ),
      ],
      ['create', ok(ID)],
      ['network connect', failed('Error: No such network: tpi-out')],
      ['rm', ok()],
    ]);
    await expect(
      engine.createContainer(spec({ network: 'tpi-int', extraNetworks: ['tpi-out'] })),
    ).rejects.toMatchObject({ code: 'not-found' });
    expect(calls.at(-1)).toEqual(['docker', 'rm', '--force', ID]);
  });

  it('refuses an extra network that belongs to another session', async () => {
    const { engine, calls } = engineWith([
      [
        'network inspect',
        ok(
          JSON.stringify([
            { Name: 'tpi-int', Labels: { 'tpi.session': 's1' } },
            { Name: 'tpi-out', Labels: { 'tpi.session': 's2' } },
          ]),
        ),
      ],
    ]);
    await expect(
      engine.createContainer(spec({ network: 'tpi-int', extraNetworks: ['tpi-out'] })),
    ).rejects.toMatchObject({ code: 'denied' });
    expect(calls.some((c) => c[1] === 'create')).toBe(false);
  });

  it('accepts the none network without an ownership lookup', async () => {
    const { engine, calls } = engineWith([['create', ok(ID + '\n')]]);
    await engine.createContainer(spec({ network: 'none' }));
    expect(calls).toHaveLength(1);
    expect(calls[0]).toContain('none');
  });

  it('maps every hardening option to a docker flag, in an argument vector', async () => {
    const { engine, calls } = engineWith([
      ['volume inspect', ok(volumeJson(workspaceVolumeLabels('s1')))],
      [
        'network inspect',
        ok(JSON.stringify([{ Name: 'tpi-s1-net', Labels: { 'tpi.session': 's1' } }])),
      ],
      ['create', ok(ID + '\n')],
    ]);
    const id = await engine.createContainer(
      spec({
        workdir: '/workspace',
        command: ['sleep', '60'],
        env: { MODE: 'a b' },
        network: 'tpi-s1-net',
        mounts: [{ volume: 'tpi-s1-ws', target: '/workspace', readOnly: true }],
        tmpfs: [{ target: '/tmp', sizeMb: 32 }, { target: '/run' }],
        ports: [
          { containerPort: 8080, hostPort: 18080, protocol: 'tcp', hostIp: '127.0.0.1' },
          { containerPort: 9000, hostPort: 0, protocol: 'udp', hostIp: '127.0.0.1' },
        ],
        limits: { cpus: 1.5, memoryMb: 256, memoryReservationMb: 128, pids: 100 },
        readOnlyRootFs: true,
      }),
    );
    expect(id).toBe(ID);
    expect(calls[2]).toEqual([
      'docker',
      'create',
      '--platform=linux/amd64',
      '--name',
      'tpi-s1-ide',
      '--log-driver',
      'local',
      '--log-opt',
      'max-size=10m',
      '--log-opt',
      'max-file=3',
      '--label',
      'tpi.role=ide',
      '--label',
      'tpi.session=s1',
      '--user',
      '10001:10001',
      '--workdir',
      '/workspace',
      '--env',
      'MODE=a b',
      '--network',
      'tpi-s1-net',
      '--mount',
      'type=volume,source=tpi-s1-ws,target=/workspace,readonly',
      '--tmpfs',
      '/tmp:rw,nosuid,nodev,size=32m',
      '--tmpfs',
      '/run:rw,nosuid,nodev',
      '--publish',
      '127.0.0.1:18080:8080/tcp',
      '--publish',
      '127.0.0.1::9000/udp',
      '--cpus',
      '1.5',
      '--memory',
      '256m',
      '--memory-swap',
      '256m',
      '--memory-reservation=128m',
      '--pids-limit',
      '100',
      '--read-only',
      '--cap-drop',
      'ALL',
      '--security-opt',
      'no-new-privileges',
      IMAGE,
      'sleep',
      '60',
    ]);
  });

  it('caps the container log store on every create (local driver, size and file limits)', async () => {
    const { engine, calls } = engineWith([['create', ok(ID + '\n')]]);
    await engine.createContainer(spec());
    expect(calls[0]).toEqual([
      'docker',
      'create',
      '--platform=linux/amd64',
      '--name',
      'tpi-s1-ide',
      '--log-driver',
      'local',
      '--log-opt',
      'max-size=10m',
      '--log-opt',
      'max-file=3',
      '--label',
      'tpi.role=ide',
      '--label',
      'tpi.session=s1',
      '--user',
      '10001:10001',
      '--read-only',
      '--cap-drop',
      'ALL',
      '--security-opt',
      'no-new-privileges',
      IMAGE,
    ]);
  });

  it('refuses unsafe specs before talking to docker', async () => {
    const { engine, calls } = engineWith([]);
    for (const bad of [
      { privileged: true },
      { network: 'host' },
      { mounts: [{ volume: '/var/run/docker.sock', target: '/sock' }] },
      { image: 'alpine:3.20' },
      { labels: {} },
    ]) {
      await expect(engine.createContainer(spec(bad))).rejects.toMatchObject({ code: 'denied' });
    }
    expect(calls).toHaveLength(0);
  });

  it('refuses a volume that does not exist or belongs to another session', async () => {
    const mounts = [{ volume: 'tpi-s1-ws', target: '/workspace' }];
    const missing = engineWith([['volume inspect', failed('Error: No such volume')]]);
    await expect(missing.engine.createContainer(spec({ mounts }))).rejects.toMatchObject({
      code: 'not-found',
    });
    const empty = engineWith([['volume inspect', ok('[]')]]);
    await expect(empty.engine.createContainer(spec({ mounts }))).rejects.toMatchObject({
      code: 'not-found',
    });
    const foreign = engineWith([['volume inspect', ok(volumeJson(null))]]);
    await expect(foreign.engine.createContainer(spec({ mounts }))).rejects.toMatchObject({
      code: 'denied',
    });
    expect(foreign.calls.some((c) => c[1] === 'create')).toBe(false);
  });

  it('refuses attempt A mounting a workspace owned by attempt B before container creation', async () => {
    const foreign = engineWith([
      [
        'volume inspect',
        ok(JSON.stringify([{ Name: 'tpi-ws-a-b', Labels: workspaceVolumeLabels('s1', 'a-b') }])),
      ],
    ]);
    await expect(
      foreign.engine.createContainer(
        spec({
          labels: sessionLabels('s1', { 'tpi.role': 'ide', 'tpi.attempt': 'a-a' }),
          mounts: [{ volume: 'tpi-ws-a-b', target: '/workspace' }],
        }),
      ),
    ).rejects.toMatchObject({ code: 'denied' });
    expect(foreign.calls.some((call) => call[1] === 'create')).toBe(false);
  });

  it('refuses a network that does not exist or belongs to another session', async () => {
    const network = 'tpi-s1-net';
    const missing = engineWith([['network inspect', failed('Error: No such network')]]);
    await expect(missing.engine.createContainer(spec({ network }))).rejects.toMatchObject({
      code: 'not-found',
    });
    const empty = engineWith([['network inspect', ok('[]')]]);
    await expect(empty.engine.createContainer(spec({ network }))).rejects.toMatchObject({
      code: 'not-found',
    });
    const foreign = engineWith([
      ['network inspect', ok(JSON.stringify([{ Name: network, Labels: { 'tpi.session': 's2' } }]))],
    ]);
    await expect(foreign.engine.createContainer(spec({ network }))).rejects.toMatchObject({
      code: 'denied',
    });
    expect(foreign.calls.some((c) => c[1] === 'create')).toBe(false);
  });

  it('rejects an unexpected create answer', async () => {
    const { engine } = engineWith([['create', ok('not-an-id')]]);
    await expect(engine.createContainer(spec())).rejects.toMatchObject({
      code: 'invalid-response',
    });
  });

  it('classifies docker failures', async () => {
    const conflict = engineWith([
      ['create', failed('Conflict. The container name is already in use')],
    ]);
    await expect(conflict.engine.createContainer(spec())).rejects.toMatchObject({
      code: 'conflict',
    });
    const unknown = engineWith([['create', failed('boom')]]);
    await expect(unknown.engine.createContainer(spec())).rejects.toMatchObject({ code: 'unknown' });
    const full = engineWith([
      [
        'create',
        failed('Error response from daemon: write /var/lib/docker: no space left on device'),
      ],
    ]);
    await expect(full.engine.createContainer(spec())).rejects.toMatchObject({ code: 'disk-full' });
    const gone = engineWith([['create', noProcess('not-found')]]);
    await expect(gone.engine.createContainer(spec())).rejects.toMatchObject({
      code: 'unavailable',
    });
    const slow = engineWith([['create', noProcess('timeout')]]);
    await expect(slow.engine.createContainer(spec())).rejects.toMatchObject({ code: 'timeout' });
    const silent = engineWith([['create', failed('')]]);
    await expect(silent.engine.createContainer(spec())).rejects.toThrow('no error output');
  });

  it.each([
    'permission denied while trying to connect to the Docker daemon socket at unix:///var/run/docker.sock: Get "http://%2Fvar%2Frun%2Fdocker.sock/v1.47/containers/json": dial unix /var/run/docker.sock: connect: permission denied',
    'permission denied while trying to connect to the Docker daemon socket at unix:///var/run/docker.sock: Head "http://%2Fvar%2Frun%2Fdocker.sock/_ping": dial unix /var/run/docker.sock: connect: permission denied',
    'permission denied while trying to connect to the docker API at unix:///var/run/docker.sock',
    'dial unix /run/user/1000/docker.sock: connect: permission denied',
    // Docker Desktop on Windows, user outside the local docker-users group (named pipe).
    'permission denied while trying to connect to the Docker daemon socket at npipe:////./pipe/dockerDesktopLinuxEngine: Get "http://%2F%2F.%2Fpipe%2FdockerDesktopLinuxEngine/v1.47/containers/json": open //./pipe/dockerDesktopLinuxEngine: Access is denied.',
    'permission denied while trying to connect to the docker API at npipe:////./pipe/dockerDesktopLinuxEngine',
    'error during connect: in the default daemon configuration on Windows, the docker client must be run with elevated privileges to connect: Get "http://%2F%2F.%2Fpipe%2Fdocker_engine/v1.24/containers/json": open //./pipe/docker_engine: Access is denied.',
  ])(
    'classifies a denied daemon socket as permission, not denied, and not retryable (DSK-031): %s',
    async (stderr) => {
      const { engine } = engineWith([['create', failed(stderr)]]);
      await expect(engine.createContainer(spec())).rejects.toMatchObject({
        code: 'permission',
        retryable: false,
      });
    },
  );

  it('keeps a missing Windows pipe as a stopped daemon, not as permission (DSK-031)', async () => {
    const { engine } = engineWith([
      [
        'create',
        failed(
          'error during connect: in the default daemon configuration on Windows, the docker client must be run with elevated privileges to connect: Get "http://%2F%2F.%2Fpipe%2Fdocker_engine/v1.24/containers/json": open //./pipe/docker_engine: The system cannot find the file specified.',
        ),
      ],
    ]);
    await expect(engine.createContainer(spec())).rejects.toMatchObject({ code: 'unavailable' });
  });

  it('keeps a registry refusal as the generic denied code', async () => {
    const { engine } = engineWith([['create', failed('pull access denied for alpine')]]);
    await expect(engine.createContainer(spec())).rejects.toMatchObject({ code: 'denied' });
  });

  it.each([
    ['a mutable tag', 'tpi-ide:dev'],
    ['an unpinned bare id passed by a caller', `sha256:${'a'.repeat(64)}`],
    ['a short id', 'sha256:abc'],
  ])('still refuses %s at the port, before any Docker call (RUN-003)', async (_name, image) => {
    const { engine, calls } = engineWith([]);
    await expect(engine.createContainer(spec({ image }))).rejects.toMatchObject({
      code: 'denied',
    });
    expect(calls).toEqual([]);
  });

  it('creates from the bare image id when the classic store cannot resolve repository@sha256:<id> (RUN-003)', async () => {
    let creates = 0;
    const { engine, calls } = engineWith([
      [
        'create',
        () =>
          (creates += 1) === 1
            ? failed(
                `Unable to find image '${IMAGE}' locally\ndocker: Error response from daemon: pull access denied for alpine, repository does not exist`,
              )
            : ok(`${ID}\n`),
      ],
      // `image inspect sha256:<digest>` resolves the locally built image by its immutable id.
      ['image inspect', ok(`${DIGEST}\n`)],
    ]);
    await expect(engine.createContainer(spec())).resolves.toBe(ID);
    const created = calls.filter((c) => c[1] === 'create');
    expect(created).toHaveLength(2);
    expect(created[0]).toContain(IMAGE);
    // The retry uses the bare, immutable content address: same digest, no registry pull.
    expect(created[1]).toContain(DIGEST);
    expect(created[1]).not.toContain(`@${DIGEST}`);
  });

  it('does not fall back to the bare id for a create error that is not an image-resolution failure', async () => {
    const { engine, calls } = engineWith([
      ['create', failed('Conflict. The container name "/tpi-s1-ide" is already in use by abc.')],
      ['image inspect', ok(`${DIGEST}\n`)],
    ]);
    await expect(engine.createContainer(spec())).rejects.toMatchObject({ code: 'conflict' });
    // Exactly one create: no retry, and the local image was never inspected.
    expect(calls.filter((c) => c[1] === 'create')).toHaveLength(1);
    expect(calls.some((c) => c[1] === 'image')).toBe(false);
  });
});

describe('container lifecycle', () => {
  it('starts, stops, kills and removes with plain argument vectors', async () => {
    const { engine, calls } = engineWith([['', ok()]]);
    await engine.startContainer('abc');
    await engine.stopContainer('abc', 3);
    await engine.stopContainer('abc');
    await engine.killContainer('abc');
    await engine.killContainer('abc', 'SIGTERM');
    await engine.removeContainer('abc');
    await engine.removeContainer('abc', { force: true, removeVolumes: true });
    expect(calls).toEqual([
      ['docker', 'start', 'abc'],
      ['docker', 'stop', '--time', '3', 'abc'],
      ['docker', 'stop', '--time', '10', 'abc'],
      ['docker', 'kill', '--signal', 'SIGKILL', 'abc'],
      ['docker', 'kill', '--signal', 'SIGTERM', 'abc'],
      ['docker', 'rm', 'abc'],
      ['docker', 'rm', '--force', '--volumes', 'abc'],
    ]);
  });

  it('refuses ids that look like flags or paths and bad signals', async () => {
    const { engine, calls } = engineWith([]);
    await expect(engine.startContainer('--all')).rejects.toMatchObject({ code: 'denied' });
    await expect(engine.removeContainer('/etc')).rejects.toMatchObject({ code: 'denied' });
    await expect(engine.killContainer('abc', '-9')).rejects.toMatchObject({ code: 'denied' });
    expect(calls).toHaveLength(0);
  });

  it('maps a missing container to not-found', async () => {
    const { engine } = engineWith([
      ['start', failed('Error response from daemon: No such container: x')],
    ]);
    await expect(engine.startContainer('x')).rejects.toMatchObject({ code: 'not-found' });
  });

  it('maps a taken loopback port to a conflict naming the port (RUN-006)', async () => {
    for (const daemon of [
      'driver failed programming external connectivity on endpoint tpi-svcf-s1-15432 (abc): Bind for 127.0.0.1:15432 failed: port is already allocated',
      'listen tcp 127.0.0.1:15432: bind: address already in use',
      'ports are not available: exposing port TCP 127.0.0.1:15432',
    ]) {
      const { engine } = engineWith([['start', failed(daemon)]]);
      const error: unknown = await engine.startContainer('x').catch((caught: unknown) => caught);
      expect(error).toBeInstanceOf(PortError);
      expect((error as PortError).code).toBe('conflict');
      // The message keeps the daemon detail AND says what to do: no other port is picked.
      expect((error as PortError).message).toMatch(
        /already in use|already allocated|not available/,
      );
      expect((error as PortError).message).toContain('RUN-006');
    }
  });

  it('waits for the exit code', async () => {
    expect(await engineWith([['wait', ok('137\n')]]).engine.waitContainer('abc')).toBe(137);
    await expect(engineWith([['wait', ok('')]]).engine.waitContainer('abc')).rejects.toMatchObject({
      code: 'invalid-response',
    });
  });

  it('inspects a container', async () => {
    const raw = {
      Id: ID,
      Name: '/tpi-s1-ide',
      Config: { Image: IMAGE, Labels: { 'tpi.session': 's1', n: 1 } },
      State: { Status: 'exited', ExitCode: 3, Health: { Status: 'healthy' } },
    };
    const { engine } = engineWith([['container inspect', ok(JSON.stringify([raw]))]]);
    expect(await engine.inspectContainer('x')).toEqual({
      id: ID,
      name: 'tpi-s1-ide',
      image: IMAGE,
      state: 'exited',
      exitCode: 3,
      health: 'healthy',
      labels: { 'tpi.session': 's1' },
    });
  });

  it('reports that the kernel killed the container for running out of memory', async () => {
    const raw = {
      Id: ID,
      Name: '/tpi-run',
      Config: { Image: IMAGE, Labels: {} },
      State: { Status: 'exited', ExitCode: 137, OOMKilled: true },
    };
    const { engine } = engineWith([['container inspect', ok(JSON.stringify([raw]))]]);
    expect(await engine.inspectContainer('x')).toMatchObject({ exitCode: 137, oomKilled: true });
  });

  it('reports the IPv4 address of each attached network (forwarder upstream pinning, RUN-006)', async () => {
    const raw = {
      Id: ID,
      Name: '/tpi-svc-s1-db',
      Config: { Image: IMAGE, Labels: { 'tpi.session': 's1' } },
      State: { Status: 'running' },
      NetworkSettings: {
        Networks: {
          'tpi-egi-s1': { IPAddress: '172.20.0.5' },
          'tpi-svcp-s1': { IPAddress: '172.21.0.4' },
          'no-address': { IPAddress: '' },
        },
      },
    };
    const { engine } = engineWith([['container inspect', ok(JSON.stringify([raw]))]]);
    expect(await engine.inspectContainer('x')).toMatchObject({
      addresses: { 'tpi-egi-s1': '172.20.0.5', 'tpi-svcp-s1': '172.21.0.4' },
    });

    // No NetworkSettings at all: the field is simply absent, never an empty object.
    const sparse = engineWith([
      ['container inspect', ok(JSON.stringify([{ State: { Status: 'running' } }]))],
    ]);
    expect(await sparse.engine.inspectContainer('x')).not.toHaveProperty('addresses');
  });

  it('reads back the loopback ports the daemon published, and nothing else', async () => {
    const raw = {
      State: { Status: 'running' },
      NetworkSettings: {
        Ports: {
          '8080/tcp': [{ HostIp: '127.0.0.1', HostPort: '49153' }],
          '4200/tcp': [{ HostIp: '0.0.0.0', HostPort: '49154' }],
          '5000/udp': [{ HostIp: '127.0.0.1', HostPort: '49155' }],
          '9229/tcp': null,
          'weird/tcp': [{ HostIp: '127.0.0.1', HostPort: '1' }],
        },
      },
    };
    const { engine } = engineWith([['container inspect', ok(JSON.stringify([raw]))]]);
    expect((await engine.inspectContainer('x')).publishedPorts).toEqual([
      { containerPort: 8080, hostPort: 49153, protocol: 'tcp' },
      { containerPort: 5000, hostPort: 49155, protocol: 'udp' },
    ]);

    const none = engineWith([
      ['container inspect', ok(JSON.stringify([{ State: { Status: 'running' } }]))],
    ]);
    expect(await none.engine.inspectContainer('x')).not.toHaveProperty('publishedPorts');
  });

  it('maps unfamiliar states to unknown and tolerates sparse JSON', async () => {
    const sparse = engineWith([
      ['container inspect', ok(JSON.stringify([{ State: { Status: 'paused' } }]))],
    ]);
    expect(await sparse.engine.inspectContainer('x')).toEqual({
      id: '',
      name: '',
      image: '',
      state: 'unknown',
      labels: {},
    });
    const none = engineWith([['container inspect', failed('Error: No such container: x')]]);
    await expect(none.engine.inspectContainer('x')).rejects.toMatchObject({ code: 'not-found' });
    const empty = engineWith([['container inspect', ok('[]')]]);
    await expect(empty.engine.inspectContainer('x')).rejects.toMatchObject({ code: 'not-found' });
  });
});

describe('listing', () => {
  it('lists containers by exact label and by label key, inspecting the ids', async () => {
    const raw = {
      Id: ID,
      Name: '/a',
      Config: { Image: 'i', Labels: { 'tpi.session': 's1' } },
      State: { Status: 'running' },
    };
    const { engine, calls } = engineWith([
      ['ps', ok(`${ID}\n`)],
      ['container inspect', ok(JSON.stringify([raw]))],
    ]);
    const found = await engine.listContainers({
      labels: { 'tpi.session': 's1' },
      hasLabelKeys: ['tpi.role'],
    });
    expect(found.map((c) => c.name)).toEqual(['a']);
    expect(calls[0]).toEqual([
      'docker',
      'ps',
      '--all',
      '--quiet',
      '--no-trunc',
      '--filter',
      'label=tpi.session=s1',
      '--filter',
      'label=tpi.role',
    ]);
  });

  it('skips inspect when nothing matches', async () => {
    const { engine, calls } = engineWith([
      ['ps', ok('')],
      ['network ls', ok('')],
      ['volume ls', ok('')],
    ]);
    expect(await engine.listContainers({})).toEqual([]);
    expect(await engine.listNetworks({})).toEqual([]);
    expect(await engine.listVolumes({})).toEqual([]);
    expect(calls).toHaveLength(3);
  });

  it('lists networks and volumes with their labels', async () => {
    const { engine } = engineWith([
      ['network ls', ok('n1\n')],
      [
        'network inspect',
        ok(JSON.stringify([{ Id: 'n1', Name: 'net', Labels: { 'tpi.session': 's1' } }])),
      ],
      ['volume ls', ok('vol\n')],
      ['volume inspect', ok(JSON.stringify([{ Name: 'vol', Labels: null }]))],
    ]);
    expect(await engine.listNetworks({ hasLabelKeys: ['tpi.session'] })).toEqual([
      { id: 'n1', name: 'net', labels: { 'tpi.session': 's1' } },
    ]);
    expect(await engine.listVolumes({})).toEqual([{ id: 'vol', name: 'vol', labels: {} }]);
  });

  it('reports a daemon that went away while listing', async () => {
    const { engine } = engineWith([['ps', failed('Cannot connect to the Docker daemon')]]);
    await expect(engine.listContainers({})).rejects.toMatchObject({ code: 'unavailable' });
  });
});

/** What `docker network inspect` prints for one network. */
const inspected = (
  internal: boolean,
  options: Record<string, string> = {},
  name = 'n',
): CommandResult =>
  ok(
    JSON.stringify([
      {
        Id: 'netid',
        Name: name,
        Internal: internal,
        Options: options,
        Labels: { 'tpi.session': 's1' },
      },
    ]),
  );
const ISOLATED = { 'com.docker.network.bridge.inhibit_ipv4': 'true' };

describe('networks and volumes', () => {
  it('creates an internal labelled network and removes it', async () => {
    const { engine, calls } = engineWith([
      ['network create', ok('netid\n')],
      ['network inspect', inspected(true)],
      ['network rm', ok()],
    ]);
    const id = await engine.createNetwork({
      name: 'tpi-s1-net',
      internal: true,
      labels: sessionLabels('s1'),
    });
    await engine.removeNetwork(id);
    expect(id).toBe('netid');
    expect(calls[0]).toEqual([
      'docker',
      'network',
      'create',
      '--driver',
      'bridge',
      '--internal',
      '--label',
      'tpi.session=s1',
      'tpi-s1-net',
    ]);
    expect(calls.at(-1)).toEqual(['docker', 'network', 'rm', 'netid']);
  });

  it('creates a host-isolated network without an address of its own for the bridge', async () => {
    const { engine, calls } = engineWith([
      ['network create', ok('n')],
      ['network inspect', inspected(true, ISOLATED)],
    ]);
    await engine.createNetwork({
      name: 'n',
      internal: true,
      hostIsolated: true,
      labels: sessionLabels('s1'),
    });
    expect(calls[0]).toContain('--internal');
    const at = (calls[0] ?? []).indexOf('--opt');
    expect((calls[0] ?? [])[at + 1]).toBe('com.docker.network.bridge.inhibit_ipv4=true');
  });

  it('creates a non-internal network without the flag', async () => {
    const { engine, calls } = engineWith([
      ['network create', ok('n')],
      ['network inspect', inspected(false)],
    ]);
    await engine.createNetwork({ name: 'n', internal: false, labels: sessionLabels('s1') });
    expect(calls[0]).not.toContain('--internal');
  });

  it('removes a network the engine created without the isolation it was asked for and fails closed', async () => {
    // An engine that does not know inhibit_ipv4 may accept the create and ignore the option.
    const { engine, calls } = engineWith([
      ['network create', ok('netid\n')],
      ['network inspect', inspected(true, {})],
      ['network rm', ok()],
    ]);
    const error = await engine
      .createNetwork({
        name: 'n',
        internal: true,
        hostIsolated: true,
        labels: sessionLabels('s1'),
      })
      .catch((caught: unknown) => caught);
    expect(error).toMatchObject({ code: 'denied' });
    expect((error as Error).message).toMatch(/inhibit_ipv4/);
    expect(calls.at(-1)).toEqual(['docker', 'network', 'rm', 'netid']);
  });

  it('fails closed when the engine did not apply --internal', async () => {
    const { engine, calls } = engineWith([
      ['network create', ok('netid\n')],
      ['network inspect', inspected(false, ISOLATED)],
      ['network rm', ok()],
    ]);
    await expect(
      engine.createNetwork({
        name: 'n',
        internal: true,
        hostIsolated: true,
        labels: sessionLabels('s1'),
      }),
    ).rejects.toMatchObject({ code: 'denied' });
    expect(calls.at(-1)).toEqual(['docker', 'network', 'rm', 'netid']);
  });

  it('reads back what the engine reports about a network', async () => {
    const { engine } = engineWith([['network inspect', inspected(true, ISOLATED, 'tpi-egi-s1')]]);
    expect(await engine.inspectNetwork('tpi-egi-s1')).toEqual({
      id: 'netid',
      name: 'tpi-egi-s1',
      internal: true,
      hostIsolated: true,
      labels: { 'tpi.session': 's1' },
    });
  });

  it('reads a network without the option as not host-isolated, and refuses a bad reference', async () => {
    const { engine, calls } = engineWith([['network inspect', inspected(true, { other: 'x' })]]);
    expect(await engine.inspectNetwork('n')).toMatchObject({ internal: true, hostIsolated: false });
    await expect(engine.inspectNetwork('--all')).rejects.toBeInstanceOf(PortError);
    expect(calls).toHaveLength(1);
  });

  it('rejects unrelated containers and network modes for Git membership', async () => {
    const { engine, calls } = engineWith([
      [
        'container inspect',
        ok(
          JSON.stringify([
            {
              Id: 'abc',
              Name: '/x',
              Config: { Image: 'alpine', Labels: { 'tpi.session': 's1', 'tpi.role': 'toolchain' } },
              State: { Status: 'running' },
            },
          ]),
        ),
      ],
      ['network inspect', inspected(true, ISOLATED, 'tpi-git-s1')],
    ]);
    await expect(engine.connectGitNetwork?.('x', 'tpi-git-s1', 's1')).rejects.toMatchObject({
      code: 'denied',
    });
    expect(calls.some((args) => args.includes('connect'))).toBe(false);
  });

  describe('editor gateway network membership of the app container', () => {
    const EDG_LABELS = { 'tpi.session': 's1', 'tpi.role': 'editor-gateway-network' };
    const appContainer = (labels: Record<string, string> = {}, status = 'running') =>
      ok(
        JSON.stringify([
          {
            Id: 'app1',
            Name: '/app',
            Config: { Image: 'tpi', Labels: labels },
            State: { Status: status },
          },
        ]),
      );
    const edgNetwork = (labels: Record<string, string> = EDG_LABELS, internal = false) =>
      ok(
        JSON.stringify([
          { Id: 'netid', Name: 'tpi-edg-s1', Internal: internal, Options: {}, Labels: labels },
        ]),
      );
    const connectCalls = (calls: string[][]) =>
      calls.filter((args) => args[1] === 'network' && args[2] === 'connect');
    const disconnectCalls = (calls: string[][]) =>
      calls.filter((args) => args[1] === 'network' && args[2] === 'disconnect');

    it('joins the app container to the editor gateway network of its session', async () => {
      const { engine, calls } = engineWith([
        ['container inspect', appContainer()],
        ['network inspect', edgNetwork()],
        ['network connect', ok()],
      ]);
      await engine.connectContainerToEditorNetwork?.('app1', 'tpi-edg-s1', 's1');
      expect(connectCalls(calls)).toEqual([['docker', 'network', 'connect', 'tpi-edg-s1', 'app1']]);
    });

    const attachedApp = (networks: string[]) =>
      ok(
        JSON.stringify([
          {
            Id: 'app1',
            Name: '/app',
            Config: { Image: 'tpi', Labels: {} },
            State: { Status: 'running' },
            NetworkSettings: {
              Networks: Object.fromEntries(networks.map((n) => [n, { IPAddress: '172.20.0.5' }])),
            },
          },
        ]),
      );
    const ENDPOINT_EXISTS_ERROR =
      'Error response from daemon: endpoint with name tpi-desktop already exists in network tpi-edg-s1';

    it('does not connect again when the app container is already on the network', async () => {
      const { engine, calls } = engineWith([
        ['container inspect', attachedApp(['tpi-edg-s1'])],
        ['network inspect', edgNetwork()],
        ['network connect', failed(ENDPOINT_EXISTS_ERROR)],
      ]);
      await expect(
        engine.connectContainerToEditorNetwork?.('app1', 'tpi-edg-s1', 's1'),
      ).resolves.toBeUndefined();
      expect(connectCalls(calls)).toEqual([]);
    });

    it('treats "endpoint already exists" as joined when the container is on that network', async () => {
      // The first inspect (before connecting) sees no attachment; a concurrent join wins the race.
      let inspects = 0;
      const { engine, calls } = engineWith([
        [
          'container inspect',
          () => (++inspects <= 1 ? appContainer() : attachedApp(['tpi-edg-s1'])),
        ],
        ['network inspect', edgNetwork()],
        ['network connect', failed(ENDPOINT_EXISTS_ERROR)],
      ]);
      await expect(
        engine.connectContainerToEditorNetwork?.('app1', 'tpi-edg-s1', 's1'),
      ).resolves.toBeUndefined();
      expect(connectCalls(calls)).toHaveLength(1);
    });

    it('still fails on "endpoint already exists" when the container is not on that network', async () => {
      const { engine } = engineWith([
        ['container inspect', attachedApp(['bridge'])],
        ['network inspect', edgNetwork()],
        ['network connect', failed(ENDPOINT_EXISTS_ERROR)],
      ]);
      await expect(
        engine.connectContainerToEditorNetwork?.('app1', 'tpi-edg-s1', 's1'),
      ).rejects.toMatchObject({ code: 'conflict' });
    });

    it.each([
      ['preview', 'preview-gateway'],
      ['API', 'api-gateway'],
    ])('joins the app container to the %s gateway network of its session', async (_name, role) => {
      const { engine, calls } = engineWith([
        ['container inspect', appContainer()],
        [
          'network inspect',
          ok(
            JSON.stringify([
              {
                Id: 'netid',
                Name: `tpi-edg-${role}-s1`,
                Internal: false,
                Options: {},
                Labels: { 'tpi.session': 's1', 'tpi.role': `${role}-network` },
              },
            ]),
          ),
        ],
        ['network connect', ok()],
      ]);
      await engine.connectContainerToEditorNetwork?.('app1', `tpi-edg-${role}-s1`, 's1');
      expect(connectCalls(calls)).toEqual([
        ['docker', 'network', 'connect', `tpi-edg-${role}-s1`, 'app1'],
      ]);
    });

    it('lets the app container join an instanced preview gateway network of its session', async () => {
      const network = 'tpi-pvnw-s1-0a1b2c3d-java-backend';
      const { engine, calls } = engineWith([
        ['container inspect', appContainer()],
        [
          'network inspect',
          ok(
            JSON.stringify([
              {
                Id: 'netid',
                Name: network,
                Internal: false,
                Options: {},
                Labels: {
                  'tpi.session': 's1',
                  'tpi.role': 'preview-gateway-network',
                  'tpi.gateway-instance': 'java-backend',
                },
              },
            ]),
          ),
        ],
        ['network connect', ok()],
      ]);
      await engine.connectContainerToEditorNetwork?.('app1', network, 's1');
      expect(connectCalls(calls)).toEqual([['docker', 'network', 'connect', network, 'app1']]);
    });

    it.each([
      'tpi-pvnw-s2-0a1b2c3d-api',
      'tpi-pvnw-s1-',
      'tpi-pvnw-s1-0a1b2c3d_api',
      'tpi-pvnw-s1-0a1b2c3d api',
      'tpi-pvnw-s1-../x',
      'tpi-pvnw-s1--x',
      'tpi-pvgw-s1-0a1b2c3d-api',
    ])(
      'refuses an instanced network name of another session or with an unsafe suffix: "%s"',
      async (network) => {
        const { engine, calls } = engineWith([]);
        await expect(
          engine.connectContainerToEditorNetwork?.('app1', network, 's1'),
        ).rejects.toMatchObject({ code: 'denied' });
        await expect(
          engine.disconnectContainerFromEditorNetwork?.('app1', network, 's1'),
        ).rejects.toMatchObject({ code: 'denied' });
        expect(calls).toEqual([]);
      },
    );

    it.each([
      'tpi-edg-s2',
      'tpi-edg-api-gateway-s2',
      'tpi-edg-other-gateway-s1',
      'tpi-git-s1',
      'bridge',
      'host',
      'none',
      'tpi-egi-s1',
      '--all',
    ])('refuses to join the network "%s" without calling Docker', async (network) => {
      const { engine, calls } = engineWith([]);
      await expect(
        engine.connectContainerToEditorNetwork?.('app1', network, 's1'),
      ).rejects.toMatchObject({ code: 'denied' });
      await expect(
        engine.disconnectContainerFromEditorNetwork?.('app1', network, 's1'),
      ).rejects.toMatchObject({ code: 'denied' });
      expect(calls).toEqual([]);
    });

    it('refuses an invalid container reference or session id before calling Docker', async () => {
      const { engine, calls } = engineWith([]);
      await expect(
        engine.connectContainerToEditorNetwork?.('--all', 'tpi-edg-s1', 's1'),
      ).rejects.toMatchObject({ code: 'denied' });
      await expect(
        engine.connectContainerToEditorNetwork?.('app1', 'tpi-edg-../x', '../x'),
      ).rejects.toMatchObject({ code: 'denied' });
      expect(calls).toEqual([]);
    });

    it.each([
      [
        'a network of another session',
        { 'tpi.session': 's2', 'tpi.role': 'editor-gateway-network' },
      ],
      ['a network without the editor gateway role', { 'tpi.session': 's1' }],
      ['a network with another role', { 'tpi.session': 's1', 'tpi.role': 'git-network' }],
      ['an unlabelled network', {}],
    ])('does not join %s', async (_label, labels) => {
      const { engine, calls } = engineWith([
        ['container inspect', appContainer()],
        ['network inspect', edgNetwork(labels)],
        ['network connect', ok()],
      ]);
      await expect(
        engine.connectContainerToEditorNetwork?.('app1', 'tpi-edg-s1', 's1'),
      ).rejects.toMatchObject({ code: 'denied' });
      expect(connectCalls(calls)).toEqual([]);
    });

    it.each([
      ['an IDE container of the session', { 'tpi.session': 's1', 'tpi.role': 'ide' }, 'running'],
      ['a toolchain container of the session', { 'tpi.session': 's1' }, 'running'],
      ['a stopped container', {}, 'exited'],
    ])('does not join %s', async (_label, labels, status) => {
      const { engine, calls } = engineWith([
        ['container inspect', appContainer(labels, status)],
        ['network inspect', edgNetwork()],
        ['network connect', ok()],
      ]);
      await expect(
        engine.connectContainerToEditorNetwork?.('app1', 'tpi-edg-s1', 's1'),
      ).rejects.toMatchObject({ code: 'denied' });
      expect(connectCalls(calls)).toEqual([]);
    });

    it('surfaces an engine error from the join', async () => {
      const { engine } = engineWith([
        ['container inspect', appContainer()],
        ['network inspect', edgNetwork()],
        ['network connect', failed('Cannot connect to the Docker daemon')],
      ]);
      await expect(
        engine.connectContainerToEditorNetwork?.('app1', 'tpi-edg-s1', 's1'),
      ).rejects.toMatchObject({ code: 'unavailable' });
    });

    it('leaves the editor gateway network of its session', async () => {
      const { engine, calls } = engineWith([
        ['network inspect', edgNetwork()],
        ['network disconnect', ok()],
      ]);
      await engine.disconnectContainerFromEditorNetwork?.('app1', 'tpi-edg-s1', 's1');
      expect(disconnectCalls(calls)).toEqual([
        ['docker', 'network', 'disconnect', '--force', 'tpi-edg-s1', 'app1'],
      ]);
    });

    it('treats a network that is gone, or an endpoint that is not there, as left', async () => {
      const gone = engineWith([['network inspect', ok('[]')]]);
      await expect(
        gone.engine.disconnectContainerFromEditorNetwork?.('app1', 'tpi-edg-s1', 's1'),
      ).resolves.toBeUndefined();
      expect(disconnectCalls(gone.calls)).toEqual([]);

      const notConnected = engineWith([
        ['network inspect', edgNetwork()],
        ['network disconnect', failed('container app1 is not connected to network tpi-edg-s1')],
      ]);
      await expect(
        notConnected.engine.disconnectContainerFromEditorNetwork?.('app1', 'tpi-edg-s1', 's1'),
      ).resolves.toBeUndefined();

      const noContainer = engineWith([
        ['network inspect', edgNetwork()],
        ['network disconnect', failed('Error response from daemon: No such container: app1')],
      ]);
      await expect(
        noContainer.engine.disconnectContainerFromEditorNetwork?.('app1', 'tpi-edg-s1', 's1'),
      ).resolves.toBeUndefined();
    });

    it('does not leave a network that is not an editor gateway network of the session', async () => {
      const { engine, calls } = engineWith([
        [
          'network inspect',
          edgNetwork({ 'tpi.session': 's2', 'tpi.role': 'editor-gateway-network' }),
        ],
        ['network disconnect', ok()],
      ]);
      await expect(
        engine.disconnectContainerFromEditorNetwork?.('app1', 'tpi-edg-s1', 's1'),
      ).rejects.toMatchObject({ code: 'denied' });
      expect(disconnectCalls(calls)).toEqual([]);
    });

    it('surfaces an engine error from the disconnect', async () => {
      const { engine } = engineWith([
        ['network inspect', edgNetwork()],
        ['network disconnect', failed('Cannot connect to the Docker daemon')],
      ]);
      await expect(
        engine.disconnectContainerFromEditorNetwork?.('app1', 'tpi-edg-s1', 's1'),
      ).rejects.toMatchObject({ code: 'unavailable' });
    });

    it('detaches what a crashed session left on its editor network before removing it', async () => {
      let removals = 0;
      const { engine, calls } = engineWith([
        [
          'network inspect',
          ok(
            JSON.stringify([
              {
                Id: 'netid',
                Name: 'tpi-edg-s1',
                Labels: EDG_LABELS,
                Containers: { app1: { Name: 'app' } },
              },
            ]),
          ),
        ],
        ['network disconnect', ok()],
        [
          'network rm',
          () => {
            removals += 1;
            return removals === 1
              ? failed('error while removing network: network tpi-edg-s1 has active endpoints')
              : ok();
          },
        ],
      ]);
      await engine.removeNetwork('netid');
      expect(disconnectCalls(calls)).toEqual([
        ['docker', 'network', 'disconnect', '--force', 'netid', 'app1'],
      ]);
      expect(removals).toBe(2);
    });

    it('does not detach anything from a network that is not an editor gateway network', async () => {
      const { engine, calls } = engineWith([
        [
          'network inspect',
          ok(
            JSON.stringify([
              {
                Id: 'netid',
                Name: 'tpi-s1-net',
                Labels: { 'tpi.session': 's1' },
                Containers: { other: {} },
              },
            ]),
          ),
        ],
        ['network disconnect', ok()],
        ['network rm', failed('network tpi-s1-net has active endpoints')],
      ]);
      await expect(engine.removeNetwork('netid')).rejects.toMatchObject({ code: 'conflict' });
      expect(disconnectCalls(calls)).toEqual([]);
    });
  });

  it('reports an unknown network as not found', async () => {
    const { engine } = engineWith([['network inspect', ok('[]')]]);
    await expect(engine.inspectNetwork('n')).rejects.toMatchObject({ code: 'not-found' });
  });

  it('reads back the driver, options and mountpoint of a volume (H3)', async () => {
    const { engine, calls } = engineWith([
      [
        'volume inspect',
        ok(
          JSON.stringify([
            {
              Name: 'tpi-ws-a-1',
              Driver: 'local',
              Mountpoint: '/var/lib/docker/volumes/tpi-ws-a-1/_data',
              Labels: { 'tpi.role': 'workspace' },
              Options: { type: 'overlay', device: 'overlay', o: 'nosuid,nodev,lowerdir=/x' },
            },
          ]),
        ),
      ],
    ]);
    expect(await engine.inspectVolume('tpi-ws-a-1')).toEqual({
      name: 'tpi-ws-a-1',
      driver: 'local',
      mountpoint: '/var/lib/docker/volumes/tpi-ws-a-1/_data',
      labels: { 'tpi.role': 'workspace' },
      options: { type: 'overlay', device: 'overlay', o: 'nosuid,nodev,lowerdir=/x' },
    });
    expect(calls[0]).toEqual(['docker', 'volume', 'inspect', 'tpi-ws-a-1']);
  });

  it('reads a plain volume as having no options, and refuses a bad reference or a missing volume', async () => {
    const { engine } = engineWith([
      ['volume inspect', ok(JSON.stringify([{ Name: 'v', Driver: 'local', Options: null }]))],
    ]);
    expect(await engine.inspectVolume('v')).toMatchObject({ options: {}, driver: 'local' });
    await expect(engine.inspectVolume('--all')).rejects.toBeInstanceOf(PortError);
    const missing = engineWith([['volume inspect', ok('[]')]]);
    await expect(missing.engine.inspectVolume('v')).rejects.toMatchObject({ code: 'not-found' });
  });

  it('creates and removes a labelled volume', async () => {
    const { engine, calls } = engineWith([
      ['volume create', ok('tpi-s1-ws\n')],
      ['volume rm', ok()],
    ]);
    const name = await engine.createVolume({
      name: 'tpi-s1-ws',
      labels: workspaceVolumeLabels('s1'),
    });
    await engine.removeVolume(name);
    expect(calls[0]).toEqual([
      'docker',
      'volume',
      'create',
      '--label',
      'tpi.role=workspace',
      '--label',
      'tpi.session=s1',
      'tpi-s1-ws',
    ]);
    expect(calls[1]).toEqual(['docker', 'volume', 'rm', 'tpi-s1-ws']);
  });

  it('refuses unlabelled resources and unsafe names', async () => {
    const { engine, calls } = engineWith([]);
    await expect(
      engine.createNetwork({ name: 'n', internal: true, labels: {} }),
    ).rejects.toBeInstanceOf(PortError);
    await expect(engine.createVolume({ name: 'v', labels: {} })).rejects.toBeInstanceOf(PortError);
    await expect(
      engine.createVolume({ name: '/etc', labels: sessionLabels('s1') }),
    ).rejects.toBeInstanceOf(PortError);
    await expect(engine.removeVolume('--all')).rejects.toBeInstanceOf(PortError);
    expect(calls).toHaveLength(0);
  });

  it('maps an exhausted Docker address pool to an actionable error', async () => {
    const { engine } = engineWith([
      [
        'network create',
        failed(
          'Error response from daemon: all predefined address pools have been fully subnetted',
        ),
      ],
    ]);
    await expect(
      engine.createNetwork({ name: 'tpi-svcp-s1', internal: false, labels: sessionLabels('s1') }),
    ).rejects.toMatchObject({ code: 'address-pool-exhausted' });
  });

  it('maps running out of disk on every create to disk-full, not to a generic failure', async () => {
    const noSpace = 'Error response from daemon: no space left on device';
    const network = engineWith([['network create', failed(noSpace)]]);
    await expect(
      network.engine.createNetwork({
        name: 'tpi-svcp-s1',
        internal: true,
        labels: sessionLabels('s1'),
      }),
    ).rejects.toMatchObject({ code: 'disk-full' });

    const volume = engineWith([['volume create', failed(noSpace)]]);
    await expect(
      volume.engine.createVolume({ name: 'tpi-s1-ws', labels: workspaceVolumeLabels('s1') }),
    ).rejects.toMatchObject({ code: 'disk-full' });

    const started = engineWith([['start', failed(noSpace)]]);
    await expect(started.engine.startContainer(ID)).rejects.toMatchObject({ code: 'disk-full' });
  });

  it('maps in-use resources to conflict', async () => {
    const { engine } = engineWith([
      ['network rm', failed('error while removing network: network x has active endpoints')],
    ]);
    await expect(engine.removeNetwork('x')).rejects.toMatchObject({ code: 'conflict' });
  });
});

describe('logs', () => {
  it('collects stdout and stderr, optionally the tail only', async () => {
    const { engine, calls } = engineWith([['logs', ok('out\n', 'err\n')]]);
    expect(await engine.containerLogs('abc', { tail: 5 })).toEqual({
      stdout: 'out\n',
      stderr: 'err\n',
    });
    await engine.containerLogs('abc');
    expect(calls[0]).toEqual(['docker', 'logs', '--tail', '5', 'abc']);
    expect(calls[1]).toEqual(['docker', 'logs', 'abc']);
  });

  it('reads logs from a timestamp when asked (re-following a stream)', async () => {
    const { engine, calls } = engineWith([['logs', ok('out\n')]]);
    await engine.containerLogs('abc', { since: '2026-10-03T12:00:00.000Z' });
    expect(calls[0]).toEqual(['docker', 'logs', '--since', '2026-10-03T12:00:00.000Z', 'abc']);
  });

  it('fails for an unknown container', async () => {
    const { engine } = engineWith([['logs', failed('Error: No such container: abc')]]);
    await expect(engine.containerLogs('abc')).rejects.toMatchObject({ code: 'not-found' });
  });

  /** A stream runner the test drives by hand. */
  function manualStream() {
    let handlers: StreamHandlers | undefined;
    let finish: (r: { exitCode: number | null; failure?: 'not-found' | 'failed' }) => void = () =>
      undefined;
    let stopped = 0;
    const runner: StreamRunner = (_file, args, h) => {
      handlers = h;
      seen.push([...args]);
      return {
        stop: () => {
          stopped += 1;
          finish({ exitCode: null });
        },
        done: new Promise((resolve) => {
          finish = resolve;
        }),
      };
    };
    const seen: string[][] = [];
    return {
      runner,
      seen,
      emit: (stream: 'stdout' | 'stderr', data: Buffer) => {
        (stream === 'stdout' ? handlers?.onStdout : handlers?.onStderr)?.(data);
      },
      end: (r: { exitCode: number | null; failure?: 'not-found' | 'failed' }) => {
        finish(r);
      },
      stops: () => stopped,
    };
  }

  it('streams chunks without splitting multi-byte characters', async () => {
    const m = manualStream();
    const { engine } = engineWith([], m.runner);
    const chunks: string[] = [];
    const handle = engine.streamLogs('abc', (c) => chunks.push(`${c.stream}:${c.text}`), {
      tail: 2,
    });
    const euro = Buffer.from('€');
    m.emit('stdout', euro.subarray(0, 1));
    m.emit('stdout', euro.subarray(1));
    m.emit('stderr', Buffer.from('warn'));
    handle.stop();
    await handle.done;
    expect(chunks).toEqual(['stdout:€', 'stderr:warn']);
    expect(m.seen[0]).toEqual(['logs', '--follow', '--tail', '2', 'abc']);
    expect(m.stops()).toBe(1);
  });

  it('passes --since to the followed stream', () => {
    const m = manualStream();
    const { engine } = engineWith([], m.runner);
    engine.streamLogs('abc', () => undefined, { since: '2026-10-03T12:00:00.000Z' });
    expect(m.seen[0]).toEqual(['logs', '--follow', '--since', '2026-10-03T12:00:00.000Z', 'abc']);
  });

  it('rejects when following fails', async () => {
    const gone = manualStream();
    const a = engineWith([], gone.runner).engine.streamLogs('abc', () => undefined);
    gone.emit('stderr', Buffer.from('Error: No such container: abc'));
    gone.end({ exitCode: 1, failure: 'failed' });
    await expect(a.done).rejects.toMatchObject({ code: 'not-found' });

    const missing = manualStream();
    const b = engineWith([], missing.runner).engine.streamLogs('abc', () => undefined);
    missing.end({ exitCode: null, failure: 'not-found' });
    await expect(b.done).rejects.toMatchObject({ code: 'unavailable' });
  });

  it('resolves when the container ends cleanly', async () => {
    const m = manualStream();
    const handle = engineWith([], m.runner).engine.streamLogs('abc', () => undefined);
    m.end({ exitCode: 0 });
    await expect(handle.done).resolves.toBeUndefined();
  });

  it('refuses a flag-like id before spawning', () => {
    const m = manualStream();
    expect(() => engineWith([], m.runner).engine.streamLogs('--all', () => undefined)).toThrow(
      PortError,
    );
    expect(m.seen).toHaveLength(0);
  });
});

describe('probe methods are kept', () => {
  it('still answers ping', async () => {
    const { engine } = engineWith([['version', ok(JSON.stringify({ Version: '29.8.0' }))]]);
    expect(await engine.ping()).toBe(true);
  });
});

describe('attachProcess', () => {
  const running = (sessionId: string, state = 'running') =>
    ok(
      JSON.stringify([
        {
          Id: ID,
          Name: '/tpi-ide-s1',
          Config: { Image: IMAGE, Labels: { 'tpi.session': sessionId } },
          State: { Status: state },
        },
      ]),
    );

  function fakeInteractive() {
    const calls: string[][] = [];
    const written: string[] = [];
    let handlers: StreamHandlers | undefined;
    const events = { ended: false, stopped: false };
    let finish!: (value: { exitCode: number | null }) => void;
    const runner: InteractiveRunner = (file, args, h) => {
      calls.push([file, ...args]);
      handlers = h;
      return {
        write: (text) => written.push(text),
        endInput: () => {
          events.ended = true;
        },
        stop: () => {
          events.stopped = true;
        },
        done: new Promise((resolve) => {
          finish = resolve;
        }),
      };
    };
    return {
      runner,
      calls,
      written,
      events,
      stdout: (text: string) => handlers?.onStdout(Buffer.from(text)),
      stderr: (text: string) => handlers?.onStderr(Buffer.from(text)),
      exit: (exitCode: number | null) => {
        finish({ exitCode });
      },
    };
  }

  const request = (over: Record<string, unknown> = {}) => ({
    containerId: 'tpi-ide-s1',
    sessionId: 's1',
    user: '1001:1001',
    command: ['/opt/code-server/lib/node', '/opt/tpi/bridge/tpi-bridge.mjs'],
    onStdout: () => undefined,
    onStderr: () => undefined,
    ...over,
  });

  function engineFor(reply: CommandResult, interactive: InteractiveRunner) {
    const run: CommandRunner = () => Promise.resolve(reply);
    return createDockerEngine({ platform: 'linux', run, interactive });
  }

  it('execs interactively as the given user and relays stdin, stdout and stderr', async () => {
    const fake = fakeInteractive();
    const engine = engineFor(running('s1'), fake.runner);
    const out: string[] = [];
    const errs: string[] = [];
    const attached = await engine.attachProcess(
      request({ onStdout: (t: string) => out.push(t), onStderr: (t: string) => errs.push(t) }),
    );
    expect(fake.calls[0]).toEqual([
      'docker',
      'exec',
      '--interactive',
      '--user',
      '1001:1001',
      'tpi-ide-s1',
      '/opt/code-server/lib/node',
      '/opt/tpi/bridge/tpi-bridge.mjs',
    ]);

    attached.write('hi\n');
    attached.endInput();
    fake.stdout('a');
    fake.stderr('b');
    attached.stop();
    fake.exit(0);
    expect(fake.written).toEqual(['hi\n']);
    expect(fake.events).toEqual({ ended: true, stopped: true });
    expect(out).toEqual(['a']);
    expect(errs).toEqual(['b']);
    expect(await attached.done).toEqual({ exitCode: 0 });
  });

  it('execs as the container own user when no user is given (service health check)', async () => {
    const fake = fakeInteractive();
    const engine = engineFor(running('s1'), fake.runner);
    const attached = await engine.attachProcess(request({ user: undefined }));
    expect(fake.calls[0]).toEqual([
      'docker',
      'exec',
      '--interactive',
      'tpi-ide-s1',
      '/opt/code-server/lib/node',
      '/opt/tpi/bridge/tpi-bridge.mjs',
    ]);
    fake.exit(0);
    await attached.done;
  });

  it('refuses a container of another session, a stopped one and unsafe requests', async () => {
    const fake = fakeInteractive();
    await expect(
      engineFor(running('other'), fake.runner).attachProcess(request()),
    ).rejects.toMatchObject({ code: 'denied' });
    await expect(
      engineFor(running('s1', 'exited'), fake.runner).attachProcess(request()),
    ).rejects.toMatchObject({ code: 'conflict' });
    await expect(
      engineFor(running('s1'), fake.runner).attachProcess(request({ command: ['sh', '-c', 'id'] })),
    ).rejects.toMatchObject({ code: 'denied' });
    expect(fake.calls).toEqual([]);
  });
});
