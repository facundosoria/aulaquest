// Red de seguridad de la entrega: git REAL contra repos temporales y el shell real (el de Git para
// Windows), porque la preparación escribe .git/info/exclude y limpia el índice con `/bin/sh` dentro
// del contenedor. Nada de dobles para Git: lo único distinto de producción es que corre en el host.
import { execFileSync, spawn } from 'node:child_process';
import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import {
  GENERATED_OUTPUT_PATTERNS,
  SUBMISSION_MAX_BYTES,
  SUBMISSION_MAX_FILES,
  commitWorkingTree,
  ensureGeneratedOutputExcluded,
  type GitInvocation,
  type GitRun,
} from './workspace-commit';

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

describe.skipIf(!hasTools)(
  'generated output is never delivered (real git)',
  { timeout: 60_000 },
  () => {
    let root: string;
    let work: string;
    let indexDir: string;
    const run = localRun();

    const options = () => ({ workspace: work, tempDir: toPosix(indexDir) });
    const excludeFile = (): string => join(root, '.git', 'info', 'exclude');
    const treeFiles = (): string[] => git(root, 'ls-tree', '-r', '--name-only', 'HEAD').split('\n');

    beforeEach(() => {
      root = mkdtempSync(join(tmpdir(), 'tpi-exclusions-'));
      indexDir = mkdtempSync(join(tmpdir(), 'tpi-exclusions-index-'));
      work = toPosix(root);
      execFileSync('git', ['init', '-q', '-b', 'main'], { cwd: root });
      writeFileSync(join(root, 'kept.txt'), 'kept\n');
      git(root, 'add', '-A');
      git(root, 'commit', '-q', '-m', 'student commit');
    });

    afterEach(() => {
      rmSync(root, { recursive: true, force: true });
      rmSync(indexDir, { recursive: true, force: true });
    });

    it('excludes frontend/node_modules without a .gitignore and keeps the delivery under the limit', async () => {
      mkdirSync(join(root, 'frontend', 'node_modules'), { recursive: true });
      // Sin la red de seguridad, esta cantidad de archivos ya supera el tope de 500.
      for (let index = 0; index < SUBMISSION_MAX_FILES + 20; index += 1) {
        writeFileSync(join(root, 'frontend', 'node_modules', `f${String(index)}.txt`), 'x');
      }
      // Trabajo legítimo del alumno: hay algo que entregar y el resultado no es `clean`.
      writeFileSync(join(root, 'solution.ts'), 'export const answer = 42;\n');

      await expect(commitWorkingTree(run, options())).resolves.toEqual({ kind: 'committed' });

      expect(treeFiles()).toContain('kept.txt');
      expect(treeFiles()).toContain('solution.ts');
      expect(treeFiles().some((path) => path.startsWith('frontend/node_modules/'))).toBe(false);
      expect(readFileSync(join(root, 'frontend', 'node_modules', 'f0.txt'), 'utf8')).toBe('x');
      expect(readFileSync(excludeFile(), 'utf8')).toContain('node_modules/');
    });

    it('removes node_modules already in the index from the index only, leaving its files on disk', async () => {
      mkdirSync(join(root, 'node_modules'), { recursive: true });
      writeFileSync(join(root, 'node_modules', 'dep.js'), 'x\n');
      git(root, 'add', '-A');
      git(root, 'commit', '-q', '-m', 'generated output from an earlier sync');
      expect(git(root, 'ls-files')).toContain('node_modules/dep.js');

      await ensureGeneratedOutputExcluded(run, work);

      expect(git(root, 'ls-files')).toContain('kept.txt');
      expect(git(root, 'ls-files')).not.toContain('node_modules/dep.js');
      expect(readFileSync(join(root, 'node_modules', 'dep.js'), 'utf8')).toBe('x\n');

      // HEAD todavía la tenía: la entrega tampoco la incluye.
      await expect(commitWorkingTree(run, options())).resolves.toMatchObject({ kind: 'committed' });
      expect(treeFiles()).not.toContain('node_modules/dep.js');
      expect(readFileSync(join(root, 'node_modules', 'dep.js'), 'utf8')).toBe('x\n');
    });

    it('does not duplicate lines in info/exclude when the preparation is repeated', async () => {
      // El alumno ya tenía una regla propia y uno de los patrones por defecto.
      writeFileSync(excludeFile(), '# regla del alumno\nnode_modules/\n');

      await ensureGeneratedOutputExcluded(run, work);
      await ensureGeneratedOutputExcluded(run, work);
      await commitWorkingTree(run, options());

      const lines = readFileSync(excludeFile(), 'utf8').split('\n');
      for (const pattern of GENERATED_OUTPUT_PATTERNS) {
        expect(lines.filter((line) => line === pattern)).toHaveLength(1);
      }
      expect(lines).toContain('# regla del alumno');
    });

    it('does not exclude a legitimate student file such as src/dist-utils.ts', async () => {
      mkdirSync(join(root, 'src'), { recursive: true });
      mkdirSync(join(root, 'dist'), { recursive: true });
      writeFileSync(join(root, 'src', 'dist-utils.ts'), 'export const answer = 42;\n');
      writeFileSync(join(root, 'dist', 'out.js'), 'built\n');

      await expect(commitWorkingTree(run, options())).resolves.toMatchObject({ kind: 'committed' });

      expect(treeFiles()).toContain('src/dist-utils.ts');
      expect(treeFiles()).not.toContain('dist/out.js');
      expect(readFileSync(join(root, 'src', 'dist-utils.ts'), 'utf8')).toContain('42');
    });

    it('names the largest folders when the delivery is still over the size limit', async () => {
      mkdirSync(join(root, 'assets'), { recursive: true });
      mkdirSync(join(root, 'data'), { recursive: true });
      writeFileSync(join(root, 'assets', 'big.bin'), Buffer.alloc(SUBMISSION_MAX_BYTES, 1));
      writeFileSync(join(root, 'data', 'small.bin'), Buffer.alloc(1024, 1));

      await expect(commitWorkingTree(run, options())).resolves.toMatchObject({
        kind: 'failed',
        reason: 'too-large',
        largestFolders: ['assets/', 'data/'],
      });
    });
  },
);
