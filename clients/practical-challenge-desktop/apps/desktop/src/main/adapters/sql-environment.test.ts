import { describe, expect, it, vi } from 'vitest';
import {
  createSqlEnvironment,
  sqlImageReference,
  type DockerStream,
  type SqlEnvironmentDeps,
  type SqlImageSource,
  type StreamResult,
} from './sql-environment';
import {
  createSqlLocalRunner,
  SQL_ENGINE_LABEL,
  SQL_LOCAL_ENGINE_VERSION,
  type DockerResult,
  type SqlLocalOutcome,
} from './sql-local-runner';

const IMAGE = 'registry.example/sql@sha256:' + 'a'.repeat(64);
const registry: SqlImageSource = { kind: 'registry', reference: IMAGE };
const ok = (stdout = ''): DockerResult => ({ code: 0, stdout, stderr: '' });

interface Harness {
  readonly deps: SqlEnvironmentDeps;
  readonly availability: ReturnType<typeof vi.fn<() => Promise<SqlLocalOutcome | undefined>>>;
  readonly docker: ReturnType<typeof vi.fn<SqlEnvironmentDeps['docker']>>;
}

function harness(source: SqlImageSource, stream: DockerStream): Harness {
  const availability = vi.fn<() => Promise<SqlLocalOutcome | undefined>>(() =>
    Promise.resolve(undefined),
  );
  const docker = vi.fn<SqlEnvironmentDeps['docker']>(() => Promise.resolve(ok()));
  return {
    deps: { image: IMAGE, source, runner: { availability }, stream, docker },
    availability,
    docker,
  };
}

const unavailable = (
  reason: 'docker-missing' | 'image-missing' | 'engine-mismatch' | 'docker-error',
  detail?: string,
): SqlLocalOutcome => ({
  kind: 'unavailable',
  reason,
  ...(detail === undefined ? {} : { detail }),
});

const settled = (): Promise<void> => new Promise((done) => setTimeout(done, 0));
const finished = (code: number, stderrTail = ''): StreamResult => ({ code, stderrTail });

describe('SQL environment: states', () => {
  const never: DockerStream = () => new Promise(() => undefined);

  it('is ready when the image is there with the expected engine', async () => {
    const { deps } = harness(registry, never);
    expect(await createSqlEnvironment(deps).status()).toEqual({ kind: 'ready' });
  });

  it('tells Docker missing apart from the image missing', async () => {
    const h = harness(registry, never);
    h.availability.mockResolvedValueOnce(unavailable('docker-missing'));
    expect(await createSqlEnvironment(h.deps).status()).toEqual({ kind: 'docker-missing' });
    h.availability.mockResolvedValueOnce(unavailable('image-missing'));
    expect(await createSqlEnvironment(h.deps).status()).toEqual({
      kind: 'image-missing',
      canPrepare: true,
      source: 'registry',
    });
  });

  it('blocks on an engine version that is not the expected one', async () => {
    const h = harness(registry, never);
    h.availability.mockResolvedValueOnce(unavailable('engine-mismatch'));
    expect(await createSqlEnvironment(h.deps).status()).toEqual({ kind: 'engine-mismatch' });
  });

  it('shows a Docker inspect error with its detail instead of calling it image-missing', async () => {
    const h = harness(registry, never);
    h.availability.mockResolvedValueOnce(unavailable('docker-error', 'permission denied'));
    expect(await createSqlEnvironment(h.deps).status()).toEqual({
      kind: 'docker-error',
      detail: 'permission denied',
    });
  });

  it('uses the registry reference for the runner, or the development tag when there is no registry', () => {
    expect(sqlImageReference(registry, 'sandbox-sql-h2:local')).toBe(IMAGE);
    expect(
      sqlImageReference(
        { kind: 'local-build', contextDir: 'C:/sandbox', dockerfile: 'C:/sandbox/Dockerfile' },
        'sandbox-sql-h2:local',
      ),
    ).toBe('sandbox-sql-h2:local');
    expect(sqlImageReference({ kind: 'not-published', detail: 'x' }, 'sandbox-sql-h2:local')).toBe(
      'sandbox-sql-h2:local',
    );
  });

  it('says that a build with no published image cannot prepare it', async () => {
    const h = harness({ kind: 'not-published', detail: 'no lock entry' }, never);
    h.availability.mockResolvedValueOnce(unavailable('image-missing'));
    const environment = createSqlEnvironment(h.deps);
    expect(await environment.status()).toMatchObject({ kind: 'image-missing', canPrepare: false });
    expect(await environment.prepare()).toEqual({
      kind: 'failed',
      reason: 'not-published',
      detail: 'no lock entry',
    });
  });
});

describe('SQL environment: prepare', () => {
  it('pulls the pinned reference, shows layer progress and ends ready', async () => {
    let release: (result: StreamResult) => void = () => undefined;
    const stream: DockerStream = (args, onLine) => {
      expect(args).toEqual(['pull', '--platform=linux/amd64', IMAGE]);
      onLine('abc123456789: Pulling fs layer');
      onLine('def123456789: Pulling fs layer');
      onLine('abc123456789: Pull complete');
      return new Promise((resolve) => {
        release = resolve;
      });
    };
    const h = harness(registry, stream);
    h.availability.mockResolvedValueOnce(unavailable('image-missing'));
    const environment = createSqlEnvironment(h.deps);

    expect(await environment.prepare()).toMatchObject({ kind: 'preparing' });
    expect(await environment.status()).toEqual({
      kind: 'preparing',
      step: 'Descargando capas (1/2)',
      progress: 0.5,
    });

    release(finished(0));
    await settled();
    expect(await environment.status()).toEqual({ kind: 'ready' });
  });

  it('ends ready after pulling when the runner inspects the same registry reference', async () => {
    let pulled = false;
    const docker = vi.fn<SqlEnvironmentDeps['docker']>((args) => {
      if (args[0] === 'pull') {
        pulled = true;
        return Promise.resolve(ok());
      }
      if (args[0] === 'image' && args[1] === 'inspect' && args.includes(IMAGE)) {
        if (!pulled) {
          return Promise.resolve({ code: 1, stdout: '', stderr: 'Error: No such image' });
        }
        return Promise.resolve(
          ok(
            args.some((arg) => arg.includes(SQL_ENGINE_LABEL))
              ? `${SQL_LOCAL_ENGINE_VERSION}\n`
              : 'sha256:image\n',
          ),
        );
      }
      return Promise.resolve(ok());
    });
    const stream: DockerStream = () => {
      pulled = true;
      return Promise.resolve(finished(0));
    };
    const runner = createSqlLocalRunner({ image: IMAGE, docker });
    const environment = createSqlEnvironment({
      image: IMAGE,
      source: registry,
      runner,
      stream,
      docker,
    });

    expect(await environment.status()).toMatchObject({ kind: 'image-missing' });
    await environment.prepare();
    await settled();
    expect(await environment.status()).toEqual({ kind: 'ready' });
  });

  it('does not declare ready when the runner inspects a different reference than the pulled one', async () => {
    const local = 'sandbox-sql-h2:local';
    const docker = vi.fn<SqlEnvironmentDeps['docker']>((args) => {
      if (args[0] === 'pull') return Promise.resolve(ok());
      if (args[0] === 'image' && args[1] === 'inspect' && args.includes(local)) {
        return Promise.resolve({ code: 1, stdout: '', stderr: 'Error: No such image' });
      }
      return Promise.resolve(ok());
    });
    const stream: DockerStream = () => Promise.resolve(finished(0));
    const runner = createSqlLocalRunner({ image: local, docker });
    const environment = createSqlEnvironment({
      image: local,
      source: registry,
      runner,
      stream,
      docker,
    });

    expect(await environment.status()).toMatchObject({ kind: 'image-missing' });
    await environment.prepare();
    await settled();
    expect(await environment.status()).toMatchObject({ kind: 'image-missing' });
  });

  it('builds the development image from the Sandbox checkout, with the step it is on', async () => {
    let release: (result: StreamResult) => void = () => undefined;
    const stream: DockerStream = (args, onLine) => {
      expect(args.slice(0, 3)).toEqual(['build', '--progress=plain', '-f']);
      expect(args.at(-1)).toBe('C:/sandbox');
      onLine('#7 [builder 3/6] RUN mvn package');
      return new Promise((resolve) => {
        release = resolve;
      });
    };
    const source: SqlImageSource = {
      kind: 'local-build',
      contextDir: 'C:/sandbox',
      dockerfile: 'C:/sandbox/images/sql-h2/Dockerfile',
    };
    const h = harness(source, stream);
    h.availability.mockResolvedValueOnce(unavailable('image-missing'));
    const environment = createSqlEnvironment(h.deps);
    await environment.prepare();
    expect(await environment.status()).toMatchObject({
      kind: 'preparing',
      step: 'Construyendo la imagen (paso 3 de 6)',
    });
    release(finished(0));
    await settled();
    expect(await environment.status()).toEqual({ kind: 'ready' });
  });

  it('can be cancelled halfway through a download and then tried again', async () => {
    const signals: AbortSignal[] = [];
    const stream: DockerStream = (_args, _onLine, signal) => {
      signals.push(signal);
      return new Promise((resolve) => {
        signal.addEventListener('abort', () => {
          resolve({ code: null, stderrTail: '', aborted: true });
        });
      });
    };
    const h = harness(registry, stream);
    h.availability.mockResolvedValue(unavailable('image-missing'));
    const environment = createSqlEnvironment(h.deps);

    await environment.prepare();
    const afterCancel = await environment.cancel();
    expect(signals[0]?.aborted).toBe(true);
    expect(afterCancel).toMatchObject({ kind: 'image-missing' });

    expect(await environment.prepare()).toMatchObject({ kind: 'preparing' });
    expect(signals).toHaveLength(2);
    expect(signals[1]?.aborted).toBe(false);
  });

  it('does not start a second download while one is running', async () => {
    const stream = vi.fn<DockerStream>(() => new Promise(() => undefined));
    const h = harness(registry, stream);
    h.availability.mockResolvedValue(unavailable('image-missing'));
    const environment = createSqlEnvironment(h.deps);
    await environment.prepare();
    await environment.prepare();
    expect(stream).toHaveBeenCalledTimes(1);
  });

  it('tells a full disk apart from a network failure, and retries from the failure', async () => {
    const results = [
      finished(1, 'write /var/lib/docker: no space left on device'),
      finished(1, 'Get "https://registry": dial tcp: lookup failed'),
      finished(0),
    ];
    const stream: DockerStream = () => Promise.resolve(results.shift() ?? finished(0));
    const h = harness(registry, stream);
    h.availability.mockResolvedValueOnce(unavailable('image-missing'));
    const environment = createSqlEnvironment(h.deps);

    await environment.prepare();
    await settled();
    expect(await environment.status()).toMatchObject({ kind: 'failed', reason: 'no-space' });

    await environment.prepare();
    await settled();
    expect(await environment.status()).toMatchObject({ kind: 'failed', reason: 'download' });

    await environment.prepare();
    await settled();
    expect(await environment.status()).toEqual({ kind: 'ready' });
  });

  it('reports Docker missing when the process cannot even start', async () => {
    const stream: DockerStream = () =>
      Promise.resolve({ code: null, stderrTail: 'spawn docker ENOENT', notFound: true });
    const h = harness(registry, stream);
    h.availability.mockResolvedValue(unavailable('docker-missing'));
    const environment = createSqlEnvironment(h.deps);
    await environment.prepare();
    await settled();
    expect(await environment.status()).toEqual({ kind: 'docker-missing' });
  });

  it('removes the old images of the repository after an update, never the current one', async () => {
    const h = harness(registry, () => Promise.resolve(finished(0)));
    h.availability.mockResolvedValueOnce(unavailable('image-missing'));
    h.docker.mockImplementation((args) => {
      if (args[0] === 'image' && args[1] === 'inspect') return Promise.resolve(ok('sha256:new\n'));
      if (args[0] === 'image' && args[1] === 'ls') {
        return Promise.resolve(ok('sha256:new\nsha256:old1\nsha256:old2\n'));
      }
      return Promise.resolve(ok());
    });
    const environment = createSqlEnvironment(h.deps);
    await environment.prepare();
    await settled();
    expect(h.docker).toHaveBeenCalledWith(
      ['image', 'rm', 'sha256:old1', 'sha256:old2'],
      undefined,
      60_000,
    );
  });
});

describe('SQL environment: out-of-order operations', () => {
  interface Gate<T> {
    readonly promise: Promise<T>;
    readonly open: (value: T) => void;
  }
  const gate = <T>(): Gate<T> => {
    let open: (value: T) => void = () => undefined;
    const promise = new Promise<T>((resolve) => {
      open = resolve;
    });
    return { promise, open };
  };

  it('a cancelled preparation does not overwrite its replacement, and no extra stream starts', async () => {
    const signals: AbortSignal[] = [];
    const stream: DockerStream = (_args, _onLine, signal) => {
      signals.push(signal);
      return new Promise((resolve) => {
        signal.addEventListener('abort', () => {
          resolve({ code: null, stderrTail: '', aborted: true });
        });
      });
    };
    const h = harness(registry, stream);
    const slow = gate<SqlLocalOutcome | undefined>();
    h.availability.mockReturnValueOnce(slow.promise);
    const environment = createSqlEnvironment(h.deps);

    await environment.prepare();
    const cancelling = environment.cancel();
    // La cancelación todavía está midiendo: ya se puede empezar otra preparación.
    const second = await environment.prepare();
    expect(second).toMatchObject({ kind: 'preparing' });
    expect(signals).toHaveLength(2);
    expect(signals[0]?.aborted).toBe(true);
    expect(signals[1]?.aborted).toBe(false);

    // La medición vieja termina tarde y la corrida vieja también: ninguna pisa a la nueva.
    slow.open(unavailable('image-missing'));
    await cancelling;
    await settled();

    expect(await environment.status()).toMatchObject({ kind: 'preparing' });
    await environment.prepare();
    expect(signals).toHaveLength(2);
    expect(signals[1]?.aborted).toBe(false);
  });

  it('a status measurement that ends after a preparation started does not replace it', async () => {
    const stream: DockerStream = () => new Promise(() => undefined);
    const h = harness(registry, stream);
    const slow = gate<SqlLocalOutcome | undefined>();
    h.availability.mockReturnValueOnce(slow.promise);
    const environment = createSqlEnvironment(h.deps);

    const measuring = environment.status();
    await environment.prepare();
    slow.open(unavailable('image-missing'));
    await measuring;

    expect(await environment.status()).toMatchObject({ kind: 'preparing' });
  });

  it('a cancelled run that ends with a failure or success does not touch the state either', async () => {
    const first = gate<StreamResult>();
    let calls = 0;
    const stream: DockerStream = () => {
      calls += 1;
      return calls === 1 ? first.promise : new Promise(() => undefined);
    };
    const h = harness(registry, stream);
    h.availability.mockResolvedValue(unavailable('image-missing'));
    const environment = createSqlEnvironment(h.deps);

    await environment.prepare();
    await environment.cancel();
    await environment.prepare();
    first.open(finished(1, 'no space left on device'));
    await settled();

    expect(await environment.status()).toMatchObject({ kind: 'preparing' });
    expect(h.docker).not.toHaveBeenCalled();
  });
});
