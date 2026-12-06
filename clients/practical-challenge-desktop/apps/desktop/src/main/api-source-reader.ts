import { ROLE_LABEL_KEY, sessionLabels, type ContainerEnginePort } from '@tpi/core';
import { isScannable } from './api-scanner/scanner';
import type { SourceFile } from './api-scanner/route-types';

/** De qué sesión se leen los archivos fuente. */
export interface ApiSourceScope {
  readonly sessionId: string;
}

/** Lo único que el controller necesita para ver el código del alumno: una huella y los archivos. */
export interface ApiSourceReader {
  /** Huella de los archivos fuente (ruta, tamaño y fecha): cambia cuando el alumno guarda. */
  signature(scope: ApiSourceScope): Promise<string>;
  read(scope: ApiSourceScope): Promise<readonly SourceFile[]>;
}

const WORKSPACE = '/workspace';
const IDE_ROLE = 'ide';
const LIST_TIMEOUT_MS = 8_000;
const FILE_TIMEOUT_MS = 5_000;
const MAX_LIST_BYTES = 262_144;
const MAX_FILE_BYTES = 262_144;
const MAX_FILES = 400;
const READ_CONCURRENCY = 6;
// Carpetas que `find` ni siquiera recorre: el filtro fino del escáner se aplica después.
const PRUNED = ['node_modules', 'target', 'obj', 'bin', '.git'];

interface Entry {
  readonly path: string;
  readonly size: number;
  readonly mtime: string;
}

const safeRelative = (path: string): boolean =>
  path !== '' && !path.startsWith('/') && !path.split('/').includes('..') && !/[\0\r\n]/.test(path);

/**
 * Lee el código del alumno del contenedor del IDE (el workspace es de ese contenedor) con `find` y
 * `cat`, ejecutables fijos y sin shell, y sólo lee: nunca escribe ni arranca nada. Cualquier falla
 * devuelve vacío y el caller vuelve a preguntar en el próximo ciclo.
 */
export function createEngineSourceReader(engine: ContainerEnginePort): ApiSourceReader {
  async function ideContainer(sessionId: string): Promise<string | undefined> {
    const found = await engine.listContainers({
      labels: sessionLabels(sessionId, { [ROLE_LABEL_KEY]: IDE_ROLE }),
    });
    return found.find((info) => info.state === 'running')?.id;
  }

  async function run(
    sessionId: string,
    containerId: string,
    command: readonly string[],
    limits: { readonly bytes: number; readonly timeoutMs: number },
  ): Promise<string | undefined> {
    let output = '';
    const state = { overflow: false };
    const attached = await engine.attachProcess({
      containerId,
      sessionId,
      command,
      onStdout: (chunk) => {
        if (Buffer.byteLength(output) + Buffer.byteLength(chunk) > limits.bytes)
          state.overflow = true;
        else output += chunk;
      },
      onStderr: () => undefined,
    });
    const timer = setTimeout(() => {
      attached.stop();
    }, limits.timeoutMs);
    try {
      const result = await attached.done;
      return result.exitCode === 0 && !state.overflow ? output : undefined;
    } finally {
      clearTimeout(timer);
      attached.stop();
    }
  }

  async function list(
    scope: ApiSourceScope,
  ): Promise<{ id: string; entries: Entry[] } | undefined> {
    const id = await ideContainer(scope.sessionId);
    if (id === undefined) return undefined;
    const prune = PRUNED.flatMap((name) => ['-not', '-path', `*/${name}/*`]);
    const output = await run(
      scope.sessionId,
      id,
      [
        '/usr/bin/find',
        WORKSPACE,
        '-maxdepth',
        '12',
        '-type',
        'f',
        ...prune,
        '(',
        '-name',
        '*.java',
        '-o',
        '-name',
        '*.cs',
        ')',
        '-printf',
        '%P\\t%s\\t%T@\\n',
      ],
      { bytes: MAX_LIST_BYTES, timeoutMs: LIST_TIMEOUT_MS },
    );
    if (output === undefined) return undefined;
    const entries: Entry[] = [];
    for (const line of output.split('\n')) {
      const [path, size, mtime] = line.split('\t');
      if (path === undefined || size === undefined || mtime === undefined) continue;
      if (!safeRelative(path) || !isScannable(path) || Number(size) > MAX_FILE_BYTES) continue;
      entries.push({ path, size: Number(size), mtime });
    }
    entries.sort((a, b) => a.path.localeCompare(b.path));
    return { id, entries: entries.slice(0, MAX_FILES) };
  }

  async function readOne(
    scope: ApiSourceScope,
    id: string,
    path: string,
  ): Promise<SourceFile | undefined> {
    const content = await run(scope.sessionId, id, ['/bin/cat', '--', `${WORKSPACE}/${path}`], {
      bytes: MAX_FILE_BYTES,
      timeoutMs: FILE_TIMEOUT_MS,
    }).catch(() => undefined);
    return content === undefined ? undefined : { path, content };
  }

  return {
    async signature(scope) {
      try {
        const listing = await list(scope);
        return (listing?.entries ?? [])
          .map((e) => `${e.path}:${String(e.size)}:${e.mtime}`)
          .join('|');
      } catch {
        return '';
      }
    },
    async read(scope) {
      try {
        const listing = await list(scope);
        if (listing === undefined) return [];
        const files: SourceFile[] = [];
        for (let at = 0; at < listing.entries.length; at += READ_CONCURRENCY) {
          const batch = listing.entries.slice(at, at + READ_CONCURRENCY);
          const read = await Promise.all(
            batch.map((entry) => readOne(scope, listing.id, entry.path)),
          );
          for (const file of read) if (file !== undefined) files.push(file);
        }
        return files;
      } catch {
        return [];
      }
    },
  };
}
