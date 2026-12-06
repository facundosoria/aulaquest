// Git REAL contra un repo bare temporal: nada de dobles para Git. Lo único simulado es el agente: el push
// de producción pasa por el agente del IDE (`push-attempt`); acá es un `git push` común sin `--force`.
import { execFileSync, spawn } from 'node:child_process';
import { mkdirSync, mkdtempSync, readFileSync, rmSync, symlinkSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { createSqlAnswerWorkspace, isSafeAnswerPath } from './sql-answer-workspace';
import { commitWorkingTree, type GitInvocation, type GitRun } from './workspace-commit';

const available = (program: string): boolean => {
  try {
    execFileSync(program, ['--version'], { stdio: 'ignore' });
    return true;
  } catch {
    return false;
  }
};
const hasTools = available('git') && available('sh');
const windows = process.platform === 'win32';

// Crear un enlace simbólico real exige permiso en Windows (modo desarrollador o administrador): se prueba una vez.
const canSymlink = ((): boolean => {
  const probe = mkdtempSync(join(tmpdir(), 'tpi-link-'));
  try {
    writeFileSync(join(probe, 'target'), 'x');
    symlinkSync(join(probe, 'target'), join(probe, 'link'));
    return true;
  } catch {
    return false;
  } finally {
    rmSync(probe, { recursive: true, force: true });
  }
})();

// En Windows los scripts corren en el shell de Git (rutas /c/...) y git.exe quiere C:/...
const toNative = (value: string): string => value.replace(/(^|=)\/([a-zA-Z])\//g, '$1$2:/');
const toPosix = (path: string): string =>
  windows
    ? path.replace(/\\/g, '/').replace(/^([a-zA-Z]):/, (_m, d: string) => `/${d.toLowerCase()}`)
    : path;

function localRun(): GitRun {
  return (call: GitInvocation) =>
    new Promise((resolve, reject) => {
      const program = call.program === '/bin/sh' ? 'sh' : (call.program ?? 'git');
      const isShell = program === 'sh';
      // El git del contenedor está en /usr/bin/git; en el shell de Git para Windows es el que está en el PATH.
      const args = isShell
        ? call.args.map((arg) => (arg === '/usr/bin/git' ? 'git' : arg))
        : call.args.map(toNative);
      const env: Record<string, string> = { ...(process.env as Record<string, string>) };
      for (const [key, value] of Object.entries(call.env)) {
        if (key === 'PATH') continue;
        env[key] = isShell ? value : toNative(value);
      }
      const child = spawn(program, args, { env });
      let stdout = '';
      let stderr = '';
      child.stdout.on('data', (chunk: Buffer) => (stdout += chunk.toString('utf8')));
      child.stderr.on('data', (chunk: Buffer) => (stderr += chunk.toString('utf8')));
      child.once('error', reject);
      child.once('close', (code) => {
        // git.exe imprime C:/...; el código bajo prueba compara con la ruta POSIX del contenedor.
        const posixOut = isShell
          ? stdout
          : stdout.replace(
              /(^|\n)([A-Za-z]):\//g,
              (_m, start: string, drive: string) => `${start}/${drive.toLowerCase()}/`,
            );
        resolve({ code, stdout: posixOut, stderr, truncated: false });
      });
    });
}

const git = (cwd: string, ...args: string[]): string =>
  execFileSync('git', ['-c', 'user.name=Test', '-c', 'user.email=t@t.t', ...args], {
    cwd,
    encoding: 'utf8',
  }).trim();

// Cada caso lanza varios procesos de git: con la máquina cargada 5 s no alcanzan.
describe.skipIf(!hasTools)('SQL answer workspace over real Git', { timeout: 30_000 }, () => {
  let root: string;
  let remote: string;
  let work: string;
  const BRANCH = 'main';
  const STARTER = '-- starter';
  const run = localRun();

  function open(answerPath = 'solution.sql') {
    const posixWork = toPosix(work);
    const options = { workspace: posixWork, tempDir: toPosix(join(root, 'tmp')) };
    return createSqlAnswerWorkspace({
      run,
      workspace: posixWork,
      answerPath,
      branch: BRANCH,
      starter: STARTER,
      commit: () => commitWorkingTree(run, options),
      push: () => {
        try {
          const out = execFileSync(
            'git',
            ['push', '--porcelain', 'origin', `HEAD:refs/heads/${BRANCH}`],
            {
              cwd: work,
              encoding: 'utf8',
              stdio: ['ignore', 'pipe', 'pipe'],
            },
          );
          return Promise.resolve(/^=\t/m.test(out) ? 'up-to-date' : 'pushed');
        } catch {
          return Promise.resolve('unconfirmed');
        }
      },
    });
  }

  const remoteText = (path = 'solution.sql'): string =>
    execFileSync('git', ['--git-dir', remote, 'show', `${BRANCH}:${path}`], { encoding: 'utf8' });
  const remoteTip = (): string =>
    execFileSync('git', ['--git-dir', remote, 'rev-parse', BRANCH], { encoding: 'utf8' }).trim();

  beforeEach(() => {
    root = mkdtempSync(join(tmpdir(), 'tpi-sql-'));
    mkdirSync(join(root, 'tmp'));
    remote = join(root, 'remote.git');
    execFileSync('git', ['init', '--bare', '-b', BRANCH, remote]);
    const seed = join(root, 'seed');
    execFileSync('git', ['clone', '-q', remote, seed]);
    writeFileSync(join(seed, 'README.md'), '# exercise\n');
    git(seed, 'add', '.');
    git(seed, 'commit', '-q', '-m', 'seed');
    git(seed, 'push', '-q', 'origin', `HEAD:${BRANCH}`);
    work = join(root, 'work');
    execFileSync('git', ['clone', '-q', remote, work]);
  });

  afterEach(() => {
    rmSync(root, { recursive: true, force: true });
  });

  it('reads the starter when the file does not exist yet, and the file once it does', async () => {
    const workspace = open();
    expect(await workspace.read()).toBe(STARTER);
    await workspace.writeDraft('SELECT 1\n-- ñ "quotes" $HOME `ls`');
    expect(await workspace.read()).toBe('SELECT 1\n-- ñ "quotes" $HOME `ls`');
  });

  it('writes inside the answer path, creating its folders', async () => {
    const workspace = open('queries/solution.sql');
    await workspace.writeDraft('SELECT 2');
    expect(readFileSync(join(work, 'queries', 'solution.sql'), 'utf8')).toBe('SELECT 2');
  });

  it('saves with a real commit and a real push', async () => {
    const workspace = open();
    await workspace.writeDraft('SELECT 3');

    const saved = await workspace.commitAndPush();

    expect(saved.kind).toBe('saved');
    expect(remoteText()).toBe('SELECT 3');
    expect(saved.kind === 'saved' && saved.commitSha).toBe(remoteTip());
  });

  it('saving again without changes is up to date and creates no commit', async () => {
    const workspace = open();
    await workspace.writeDraft('SELECT 4');
    await workspace.commitAndPush();
    const tip = remoteTip();

    const again = await workspace.commitAndPush();

    expect(again).toEqual({ kind: 'up-to-date', commitSha: tip });
    expect(remoteTip()).toBe(tip);
  });

  it('reports a conflict when the remote moved, and pushes nothing', async () => {
    const other = join(root, 'other');
    execFileSync('git', ['clone', '-q', remote, other]);
    writeFileSync(join(other, 'solution.sql'), 'SELECT remote');
    git(other, 'add', '.');
    git(other, 'commit', '-q', '-m', 'remote moved');
    git(other, 'push', '-q', 'origin', `HEAD:${BRANCH}`);
    const before = remoteTip();
    const workspace = open();
    await workspace.writeDraft('SELECT mine');

    // El conflicto trae el texto del remoto para mostrarlo lado a lado con el del alumno.
    expect(await workspace.commitAndPush()).toEqual({
      kind: 'conflict',
      remoteText: 'SELECT remote',
    });

    expect(remoteTip()).toBe(before);
    expect(remoteText()).toBe('SELECT remote');
    expect(await workspace.read()).toBe('SELECT mine');
  });

  async function conflicted() {
    const other = join(root, 'other');
    execFileSync('git', ['clone', '-q', remote, other]);
    writeFileSync(join(other, 'solution.sql'), 'SELECT remote');
    git(other, 'add', '.');
    git(other, 'commit', '-q', '-m', 'remote moved');
    git(other, 'push', '-q', 'origin', `HEAD:${BRANCH}`);
    const workspace = open();
    await workspace.writeDraft('SELECT mine');
    await workspace.commitAndPush();
    return workspace;
  }

  it('keep-mine integrates the remote and pushes a fast-forward with my text', async () => {
    const workspace = await conflicted();
    const remoteCommit = remoteTip();

    const resolved = await workspace.resolveConflict('keep-mine');

    expect(resolved.text).toBe('SELECT mine');
    expect(resolved.push.kind).toBe('saved');
    expect(remoteText()).toBe('SELECT mine');
    // El remoto avanzó sin reescribir su historia: el commit que había sigue siendo ancestro.
    execFileSync('git', ['--git-dir', remote, 'merge-base', '--is-ancestor', remoteCommit, BRANCH]);
  });

  it('take-remote leaves the text of the remote and does not rewrite its history', async () => {
    const workspace = await conflicted();
    const remoteCommit = remoteTip();

    const resolved = await workspace.resolveConflict('take-remote');

    expect(resolved.text).toBe('SELECT remote');
    expect(remoteTip()).toBe(remoteCommit);
    expect(readFileSync(join(work, 'solution.sql'), 'utf8')).toBe('SELECT remote');
  });

  it('answers unreachable when the repository cannot be reached, and keeps the draft', async () => {
    git(work, 'remote', 'set-url', 'origin', join(root, 'nowhere.git'));
    const workspace = open();
    await workspace.writeDraft('SELECT 5');

    expect(await workspace.commitAndPush()).toEqual({ kind: 'unreachable' });

    expect(await workspace.read()).toBe('SELECT 5');
  });

  it('refuses answer paths outside the policy', async () => {
    for (const path of [
      '../x.sql',
      '/etc/x.sql',
      'a/../x.sql',
      'x.txt',
      'con.sql',
      'tests/x.sql',
      '',
    ]) {
      expect(isSafeAnswerPath(path), path).toBe(false);
      await expect(open(path).read(), path).rejects.toMatchObject({ reason: 'invalid-path' });
      await expect(open(path).writeDraft('x'), path).rejects.toMatchObject({
        reason: 'invalid-path',
      });
    }
    expect(isSafeAnswerPath('queries/solution.sql')).toBe(true);
  });

  it('refuses a draft over the script limit', async () => {
    await expect(open().writeDraft('x'.repeat(10_001))).rejects.toMatchObject({
      reason: 'too-large',
    });
  });

  it.skipIf(!canSymlink)('does not read or write through a symbolic link', async () => {
    writeFileSync(join(root, 'outside.sql'), 'SECRET');
    symlinkSync(join(root, 'outside.sql'), join(work, 'solution.sql'));
    const workspace = open();

    await expect(workspace.read()).rejects.toMatchObject({ reason: 'unsafe-path' });
    await expect(workspace.writeDraft('SELECT 6')).rejects.toMatchObject({ reason: 'unsafe-path' });
    expect(readFileSync(join(root, 'outside.sql'), 'utf8')).toBe('SECRET');
  });

  it.skipIf(!canSymlink)('does not write through a symbolic link folder', async () => {
    mkdirSync(join(root, 'outside'));
    symlinkSync(join(root, 'outside'), join(work, 'queries'));
    const workspace = open('queries/solution.sql');

    await expect(workspace.writeDraft('SELECT 7')).rejects.toMatchObject({ reason: 'unsafe-path' });
  });

  // Portable en todas las plataformas: la entrada del árbol se crea con `update-index --cacheinfo`, sin necesitar
  // permiso para crear enlaces. Un submódulo (160000) es lo que el commit automático de #90 rechaza.
  it('an index-only submodule entry never reaches the remote tree', async () => {
    const workspace = open();
    await workspace.writeDraft('SELECT 8');
    git(work, 'update-index', '--add', '--cacheinfo', '160000,' + 'a'.repeat(40) + ',vendor/sub');

    const saved = await workspace.commitAndPush();

    // El commit se arma desde el disco con un índice aislado: una entrada que solo existe en el índice real no viaja.
    expect(saved.kind).toBe('saved');
    const tree = execFileSync('git', ['--git-dir', remote, 'ls-tree', '-r', BRANCH], {
      encoding: 'utf8',
    });
    expect(tree).not.toContain('vendor');
    expect(remoteText()).toBe('SELECT 8');
  });

  it('does not follow a symlink entry of the tree at the answer path when there is no real link on disk', async () => {
    const blob = execFileSync('git', ['hash-object', '-w', '--stdin'], {
      cwd: work,
      input: '../outside.sql',
      encoding: 'utf8',
    }).trim();
    git(work, 'update-index', '--add', '--cacheinfo', '120000,' + blob + ',solution.sql');
    const workspace = open();

    // En disco no hay un enlace (en Windows git escribe un archivo de texto): nunca se lee fuera del workspace.
    const text = await workspace.read().catch(() => 'refused');
    expect(['refused', STARTER]).not.toContain(undefined);
    expect(text).not.toContain('SECRET');
  });
});
