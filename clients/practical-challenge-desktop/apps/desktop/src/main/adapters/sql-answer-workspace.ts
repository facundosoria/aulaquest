import type { WorkingTreeCommitOutcome } from '@tpi/core';
import type { SqlAnswerWorkspace, SqlConflictChoice, SqlPushOutcome } from '../sql-answer-session';
import { FIXED_ENV, HARDENING, WORKSPACE_PATH, type GitRun } from './workspace-commit';

/**
 * El archivo de la respuesta SQL dentro del workspace de la sesión. No inventa un camino nuevo a Git:
 * - leer y escribir el archivo corre en el mismo contenedor y con el mismo usuario que el commit automático
 *   de #90 (`docker exec` como alumno, entorno limpio, sin shell interpretando la ruta);
 * - el commit es `commitWorkingTree` (índice aislado, rechazo de gitlinks, topes de tamaño);
 * - el push es el del agente de telemetría (`push-attempt`): misma serialización, misma evidencia, sin
 *   `--force`, con las credenciales en el relay del proceso principal. Nada de Git llega al renderer.
 */
export interface SqlAnswerWorkspaceDeps {
  /** Ejecuta un programa en el workspace (en producción, en el contenedor; en los tests, en una carpeta). */
  readonly run: GitRun;
  /** Commit del árbol de trabajo (`commitWorkingTree` real). */
  readonly commit: () => Promise<WorkingTreeCommitOutcome>;
  /** Push del agente. `unconfirmed` cubre tanto "sin red" como "el remoto rechazó". */
  readonly push: () => Promise<'pushed' | 'up-to-date' | 'unconfirmed'>;
  /** Ruta del archivo, fijada por la versión del desafío. */
  readonly answerPath: string;
  /** Rama de la entrega (`repo.branch`). */
  readonly branch: string;
  /** Texto del starter, para cuando el archivo todavía no existe. */
  readonly starter: string;
  readonly workspace?: string;
  /** Remoto desde el que se trae lo que avanzó (`origin`, el relay persistente). */
  readonly remote?: string;
  /** Tope del borrador, en caracteres. */
  readonly maxChars?: number;
}

const DEFAULT_MAX_CHARS = 10_000;
const MISSING = 3;
const UNSAFE = 65;
const REMOTE_REF = 'refs/tpi/remote-answer';

/** Misma regla que Practical (`SqlAnswerPath`): relativa, normalizada, `.sql`, sin reservados de Windows. */
const SEGMENT = /^[A-Za-z0-9][A-Za-z0-9._-]*$/;
const RESERVED = /^(con|prn|aux|nul|com[1-9]|lpt[1-9])$/i;

export function isSafeAnswerPath(path: string): boolean {
  if (path.length === 0 || path.length > 120 || !path.endsWith('.sql')) return false;
  const segments = path.split('/');
  if (segments.length > 5) return false;
  const [first = ''] = segments;
  if (['tests', '.git', '.github'].includes(first.toLowerCase())) return false;
  return segments.every(
    (segment) =>
      SEGMENT.test(segment) &&
      !segment.endsWith('.') &&
      !RESERVED.test(segment.split('.')[0] ?? ''),
  );
}

// Los scripts reciben todo por argumentos ($1 workspace, $2 ruta, $3 contenido): nada se interpola en el shell.
const CONFINE = `
w=$1; p=$2
full="$w/$p"
dir=$(dirname -- "$full")
# Si alguna carpeta o el archivo es un enlace simbólico, la ruta real no coincide con la pedida.
[ "$(realpath -m -- "$full")" = "$full" ] || exit ${String(UNSAFE)}
[ ! -L "$full" ] || exit ${String(UNSAFE)}
`;

const READ_SCRIPT = `${CONFINE}
[ -e "$full" ] || exit ${String(MISSING)}
[ -f "$full" ] || exit ${String(UNSAFE)}
cat -- "$full"
`;

const WRITE_SCRIPT = `${CONFINE}
mkdir -p -- "$dir"
tmp="$full.tpi-tmp"
printf '%s' "$3" > "$tmp"
mv -f -- "$tmp" "$full"
`;

export class SqlAnswerWorkspaceError extends Error {
  constructor(
    readonly reason: 'invalid-path' | 'unsafe-path' | 'too-large' | 'io',
    message: string,
  ) {
    super(message);
  }
}

export function createSqlAnswerWorkspace(deps: SqlAnswerWorkspaceDeps): SqlAnswerWorkspace {
  const workspace = deps.workspace ?? WORKSPACE_PATH;
  const remote = deps.remote ?? 'origin';
  const maxChars = deps.maxChars ?? DEFAULT_MAX_CHARS;

  const git = (...args: string[]): ReturnType<GitRun> =>
    deps.run({
      env: FIXED_ENV,
      args: [`--git-dir=${workspace}/.git`, `--work-tree=${workspace}`, ...HARDENING, ...args],
    });
  const script = (body: string, ...rest: string[]): ReturnType<GitRun> =>
    deps.run({
      env: FIXED_ENV,
      program: '/bin/sh',
      args: ['-c', body, 'sh', workspace, deps.answerPath, ...rest],
    });
  const requirePath = (): void => {
    if (!isSafeAnswerPath(deps.answerPath)) {
      throw new SqlAnswerWorkspaceError('invalid-path', 'The answer path is not valid');
    }
  };

  async function readFile(): Promise<string> {
    requirePath();
    const result = await script(READ_SCRIPT);
    if (result.code === MISSING) return deps.starter;
    if (result.code === UNSAFE)
      throw new SqlAnswerWorkspaceError('unsafe-path', 'Unsafe answer file');
    if (result.code !== 0 || result.truncated)
      throw new SqlAnswerWorkspaceError('io', 'Cannot read');
    return result.stdout;
  }

  async function head(): Promise<string | undefined> {
    const result = await git('rev-parse', '--verify', '-q', 'HEAD^{commit}');
    const sha = result.stdout.trim();
    return result.code === 0 && /^[0-9a-f]{40}$/.test(sha) ? sha : undefined;
  }

  // Trae lo que avanzó en el remoto y dice si HEAD ya lo contiene (si no, el push no sería fast-forward).
  async function remoteState(): Promise<'ahead' | 'diverged' | 'unreachable'> {
    const fetched = await git(
      'fetch',
      '--no-tags',
      '--quiet',
      remote,
      `+refs/heads/${deps.branch}:${REMOTE_REF}`,
    );
    if (fetched.code !== 0) {
      // Rama inexistente en el remoto: no hay nada que choque.
      return /couldn't find remote ref/i.test(fetched.stderr) ? 'ahead' : 'unreachable';
    }
    const contains = await git('merge-base', '--is-ancestor', REMOTE_REF, 'HEAD');
    if (contains.code === 0) return 'ahead';
    return contains.code === 1 ? 'diverged' : 'unreachable';
  }

  /** El texto del archivo en lo que trajo el fetch, para mostrarlo en el conflicto; vacío si no se puede leer. */
  async function remoteAnswer(): Promise<string | undefined> {
    const shown = await git('show', `${REMOTE_REF}:${deps.answerPath}`);
    if (shown.code !== 0 || shown.truncated || shown.stdout.length > maxChars) return undefined;
    return shown.stdout;
  }

  async function pushHead(): Promise<SqlPushOutcome> {
    const outcome = await deps.push();
    const sha = await head();
    if (outcome === 'unconfirmed' || sha === undefined) return { kind: 'unreachable' };
    return outcome === 'pushed'
      ? { kind: 'saved', commitSha: sha }
      : { kind: 'up-to-date', commitSha: sha };
  }

  return {
    read: readFile,

    async writeDraft(text) {
      requirePath();
      if (text.length > maxChars) {
        throw new SqlAnswerWorkspaceError('too-large', 'The draft is longer than the script limit');
      }
      const result = await script(WRITE_SCRIPT, text);
      if (result.code === UNSAFE)
        throw new SqlAnswerWorkspaceError('unsafe-path', 'Unsafe answer file');
      if (result.code !== 0) throw new SqlAnswerWorkspaceError('io', 'Cannot write');
    },

    async commitAndPush() {
      requirePath();
      const committed = await deps.commit();
      if (committed.kind === 'failed') return { kind: 'unreachable' };
      const state = await remoteState();
      if (state === 'diverged') {
        const remoteText = await remoteAnswer();
        return remoteText === undefined ? { kind: 'conflict' } : { kind: 'conflict', remoteText };
      }
      if (state === 'unreachable') return { kind: 'unreachable' };
      return pushHead();
    },

    async resolveConflict(choice: SqlConflictChoice) {
      requirePath();
      if (choice === 'take-remote') {
        // Descarta el commit local y deja el texto del remoto; el borrador del alumno queda en el editor.
        const reset = await git('reset', '--hard', '-q', REMOTE_REF);
        if (reset.code !== 0) return { text: await readFile(), push: { kind: 'unreachable' } };
        return { text: await readFile(), push: await pushHead() };
      }
      // keep-mine: integra lo del remoto conservando el árbol del alumno y empuja sin forzar.
      const merged = await git(
        'merge',
        '--no-edit',
        '-q',
        '-s',
        'ours',
        '-m',
        'chore: keep my SQL answer',
        REMOTE_REF,
      );
      const text = await readFile();
      if (merged.code !== 0) return { text, push: { kind: 'unreachable' } };
      return { text, push: await pushHead() };
    },
  };
}
