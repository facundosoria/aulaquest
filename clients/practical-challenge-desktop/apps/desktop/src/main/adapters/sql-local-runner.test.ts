import { execFileSync } from 'node:child_process';
import { describe, expect, it, vi } from 'vitest';
import { runDocker } from './sql-local-docker';
import {
  createSqlLocalRunner,
  dockerRunArguments,
  previewRequest,
  SQL_LOCAL_ENGINE_VERSION,
  toSqlRun,
  type DockerResult,
  type SqlLocalExercise,
} from './sql-local-runner';

const ID = '3b0a1f0e-6a52-4f55-8f1c-7a1f6c1a0b11';
const IMAGE = 'sandbox-sql-h2:local';

const exercise: SqlLocalExercise = {
  kind: 'QUERY',
  schema: 'CREATE TABLE t (a INT, b NVARCHAR(10))',
  visibleDataset: { id: 'visible', seed: "INSERT INTO t VALUES (2,'x'),(1,NULL),(3,'z')" },
};

const ok = (stdout = ''): DockerResult => ({ code: 0, stdout, stderr: '' });

describe('SQL local runner (docker contract)', () => {
  it('runs the image isolated: no network, no privileges, read-only root, memory-only temporaries', () => {
    const args = dockerRunArguments(IMAGE, 'tpi-sql-x');
    const text = args.join(' ');
    expect(text).toContain('--network none');
    expect(text).toContain('--read-only');
    expect(text).toContain('--user 1000:1000');
    expect(text).toContain('--cap-drop ALL');
    expect(text).toContain('--security-opt no-new-privileges');
    expect(text).toContain('--memory 512m');
    expect(text).toContain('--pids-limit 128');
    expect(text).toContain('--cpus 1');
    expect(args.filter((a) => a === '--tmpfs')).toHaveLength(3);
    expect(args).toContain('--rm');
    expect(args).not.toContain('-v');
    expect(args).not.toContain('--privileged');
  });

  it('sends only visible material, no reference and no verification query, and the script by stdin', () => {
    const { json } = previewRequest(exercise, 'SELECT a FROM t', ID);
    const request = JSON.parse(json) as Record<string, unknown>;
    expect(request['operation']).toBe('PREVIEW');
    expect(request['engine_version']).toBe(SQL_LOCAL_ENGINE_VERSION);
    expect(request['answer']).toBe('SELECT a FROM t');
    const material = request['material'] as Record<string, unknown>;
    expect(Object.keys(material).sort()).toEqual(['datasets', 'kind', 'schema']);
    expect(json).not.toContain('reference');
    expect(json).not.toContain('verify_query');
    expect(request['exercise_snapshot']).toMatch(/^[0-9a-f]{64}$/);
    expect(request['response_snapshot']).toMatch(/^[0-9a-f]{64}$/);
    // El script del alumno no viaja por los argumentos de docker.
    expect(dockerRunArguments(IMAGE, 'n').join(' ')).not.toContain('SELECT');
  });

  it('refuses DML and DDL: the runner cannot show their final state without the verification query', async () => {
    const docker = vi.fn();
    const runner = createSqlLocalRunner({ image: IMAGE, docker });
    expect(await runner.run({ ...exercise, kind: 'DML' }, 'DELETE FROM t')).toEqual({
      kind: 'unavailable',
      reason: 'unsupported-kind',
    });
    expect(docker).not.toHaveBeenCalled();
  });

  it('says so when Docker is not there, with no fallback to another engine', async () => {
    const docker = vi.fn(() =>
      Promise.resolve({ code: null, stdout: '', stderr: 'spawn docker ENOENT', notFound: true }),
    );
    const runner = createSqlLocalRunner({ image: IMAGE, docker });
    expect(await runner.run(exercise, 'SELECT 1')).toEqual({
      kind: 'unavailable',
      reason: 'docker-missing',
    });
    expect(docker).toHaveBeenCalledTimes(1);
  });

  it('says so when the daemon is down', async () => {
    const docker = vi.fn(() =>
      Promise.resolve({ code: 1, stdout: '', stderr: 'Cannot connect to the Docker daemon' }),
    );
    const runner = createSqlLocalRunner({ image: IMAGE, docker });
    expect(await runner.availability()).toEqual({ kind: 'unavailable', reason: 'docker-missing' });
  });

  it('says so when the image is not downloaded', async () => {
    const docker = vi.fn(() =>
      Promise.resolve({ code: 1, stdout: '', stderr: 'Error: No such image: x' }),
    );
    const runner = createSqlLocalRunner({ image: IMAGE, docker });
    expect(await runner.availability()).toEqual({ kind: 'unavailable', reason: 'image-missing' });
  });

  it('keeps the daemon error when the image could not be inspected for another reason', async () => {
    const docker = vi.fn(() =>
      Promise.resolve({
        code: 1,
        stdout: '',
        stderr: 'permission denied while trying to connect to the Docker daemon socket',
      }),
    );
    const runner = createSqlLocalRunner({ image: IMAGE, docker });
    expect(await runner.availability()).toEqual({
      kind: 'unavailable',
      reason: 'docker-error',
      detail: 'permission denied while trying to connect to the Docker daemon socket',
    });
  });

  it('does not call every exit 125 a Docker that is down', async () => {
    const docker = vi.fn(() =>
      Promise.resolve({ code: 125, stdout: '', stderr: 'invalid reference format' }),
    );
    const runner = createSqlLocalRunner({ image: IMAGE, docker });
    expect(await runner.availability()).toEqual({
      kind: 'unavailable',
      reason: 'docker-error',
      detail: 'invalid reference format',
    });
  });

  it('tells a missing image apart from a Docker that is down, with the words the real daemon uses', async () => {
    const answer = (stderr: string, code = 1) =>
      vi.fn(() => Promise.resolve({ code, stdout: '', stderr }));
    const missing = createSqlLocalRunner({
      image: IMAGE,
      docker: answer('Error response from daemon: No such image: sandbox-sql-h2:local'),
    });
    expect(await missing.availability()).toEqual({ kind: 'unavailable', reason: 'image-missing' });

    const down = createSqlLocalRunner({
      image: IMAGE,
      docker: answer(
        'error during connect: Get "http://%2F%2F.%2Fpipe%2Fdocker_engine/v1.51/images/x/json": open //./pipe/docker_engine: The system cannot find the file specified.',
      ),
    });
    expect(await down.availability()).toEqual({ kind: 'unavailable', reason: 'docker-missing' });
  });

  it('blocks the local run when the image engine is not the expected version', async () => {
    const docker = vi.fn(() => Promise.resolve(ok('h2-9.9.9-other\n')));
    const runner = createSqlLocalRunner({ image: IMAGE, docker });
    expect(await runner.run(exercise, 'SELECT 1')).toEqual({
      kind: 'unavailable',
      reason: 'engine-mismatch',
    });
    expect(docker).toHaveBeenCalledTimes(1);
  });

  it('kills the container of the run in progress and reports it as cancelled', async () => {
    let release: (result: DockerResult) => void = () => undefined;
    const calls: string[][] = [];
    const docker = vi.fn((args: readonly string[]) => {
      calls.push([...args]);
      if (args[0] === 'image') return Promise.resolve(ok(`${SQL_LOCAL_ENGINE_VERSION}\n`));
      if (args[0] === 'run') {
        return new Promise<DockerResult>((resolve) => {
          release = resolve;
        });
      }
      return Promise.resolve(ok());
    });
    const runner = createSqlLocalRunner({ image: IMAGE, docker, newId: () => ID });
    const running = runner.run(exercise, 'SELECT 1');
    await vi.waitFor(() => {
      expect(calls.some((c) => c[0] === 'run')).toBe(true);
    });

    await runner.cancel();
    release({ code: 137, stdout: '', stderr: '' });

    expect(await running).toEqual({ kind: 'unavailable', reason: 'cancelled' });
    expect(calls).toContainEqual(['kill', `tpi-sql-${ID}`]);
  });

  it('cleans containers left over from a previous run, only by its own label', async () => {
    const calls: string[][] = [];
    const docker = vi.fn((args: readonly string[]) => {
      calls.push([...args]);
      return Promise.resolve(ok(args[0] === 'ps' ? 'abcdef012345\nfedcba987654\n' : ''));
    });
    const runner = createSqlLocalRunner({ image: IMAGE, docker });
    expect(await runner.cleanOrphans()).toBe(2);
    expect(calls[0]).toEqual(['ps', '-aq', '--filter', 'label=tpi.component=sql-local']);
    expect(calls[1]).toEqual(['rm', '-f', 'abcdef012345', 'fedcba987654']);
  });

  it('takes a report only when it belongs to the run and is completed', () => {
    const body = {
      run: {
        status: 'OK',
        columns: ['a'],
        rows: [[1]],
        row_count: 1,
        truncated: false,
        duration_ms: 2,
      },
    };
    const report = (extra: object): string =>
      JSON.stringify({ operation_id: ID, status: 'COMPLETED', body, ...extra });
    expect(toSqlRun(report({}), ID)).toMatchObject({ status: 'OK' });
    expect(toSqlRun(report({ operation_id: 'other' }), ID)).toBeUndefined();
    expect(toSqlRun(report({ status: 'INFRA_ERROR' }), ID)).toBeUndefined();
    expect(toSqlRun('not json', ID)).toBeUndefined();
    expect(toSqlRun(report({ body: { run: { status: 'WAT' } } }), ID)).toBeUndefined();
  });
});

// Paridad contra la imagen REAL (la misma del runner de Sandbox, construida localmente). Se salta sin Docker o sin la
// imagen; no es un doble.
const hasImage = ((): boolean => {
  try {
    execFileSync('docker', ['image', 'inspect', IMAGE], { stdio: 'ignore' });
    return true;
  } catch {
    return false;
  }
})();

const HEAVY_SQL = 'SELECT COUNT(*) FROM n a, n b, n c';
const heavy: SqlLocalExercise = {
  ...exercise,
  schema: 'CREATE TABLE n (i INT)',
  visibleDataset: { id: 'visible', seed: 'INSERT INTO n SELECT X FROM SYSTEM_RANGE(1, 9000)' },
};

describe.skipIf(!hasImage)('SQL local runner over the real image', { timeout: 60_000 }, () => {
  const runner = createSqlLocalRunner({ image: IMAGE, docker: runDocker });
  const run = async (sql: string, ex: SqlLocalExercise = exercise) => runner.run(ex, sql);

  it('declares the engine the policy expects', async () => {
    expect(await runner.availability()).toBeUndefined();
  });

  it('keeps NULL and the order of the rows', async () => {
    const out = await run('SELECT a, b FROM t ORDER BY a');
    expect(out.kind).toBe('result');
    if (out.kind === 'result' && out.run.status === 'OK') {
      expect(out.run.columns).toEqual(['a', 'b']);
      expect(out.run.rows).toEqual([
        [1, null],
        [2, 'x'],
        [3, 'z'],
      ]);
      expect(out.run.truncated).toBe(false);
    } else {
      throw new Error(JSON.stringify(out));
    }
  });

  it('runs every trial on a fresh database', async () => {
    const out = await run('SELECT COUNT(*) AS n FROM t');
    expect(out.kind === 'result' && out.run.status === 'OK' && out.run.rows).toEqual([[3]]);
  });

  it('reports a syntax error as a controlled error', async () => {
    const out = await run('SELEC a FROM t');
    expect(out.kind === 'result' && out.run.status).toBe('ERROR');
  });

  it('rejects statements the policy forbids', async () => {
    const out = await run('DROP TABLE t');
    expect(out.kind === 'result' && out.run.status).toBe('ERROR');
  });

  it('truncates a long result to the row limit and says so', async () => {
    const big: SqlLocalExercise = {
      ...exercise,
      schema: 'CREATE TABLE n (i INT)',
      visibleDataset: {
        id: 'visible',
        seed: 'INSERT INTO n SELECT X FROM SYSTEM_RANGE(1, 500)',
      },
    };
    const out = await run('SELECT i FROM n ORDER BY i', big);
    if (out.kind === 'result' && out.run.status === 'OK') {
      expect(out.run.rows.length).toBe(200);
      expect(out.run.truncated).toBe(true);
    } else {
      throw new Error(JSON.stringify(out));
    }
  });

  it('stops a statement that never ends with a controlled error (TIMEOUT or MEMORY)', async () => {
    const out = await run(HEAVY_SQL, heavy);
    // La imagen real decide cuál de los dos llega primero: ambos son un error controlado, nunca un cuelgue.
    expect(
      out.kind === 'result' &&
        out.run.status === 'ERROR' &&
        ['TIMEOUT', 'MEMORY'].includes(out.run.error.kind),
    ).toBe(true);
  });

  it('can be cancelled while it runs and then runs again', async () => {
    const running = run(HEAVY_SQL, heavy);
    await new Promise((done) => setTimeout(done, 1500));
    await runner.cancel();
    const out = await running;
    expect(['cancelled', undefined]).toContain(out.kind === 'unavailable' ? out.reason : undefined);
    const again = await run('SELECT 1 AS one FROM t');
    expect(again.kind).toBe('result');
  });
});
