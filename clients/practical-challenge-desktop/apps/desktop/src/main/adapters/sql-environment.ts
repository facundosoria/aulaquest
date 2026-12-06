import type { DockerResult, SqlLocalRunner } from './sql-local-runner';
import { m } from '@tpi/core';

/**
 * El entorno SQL local del alumno: la imagen del runner SQL de Sandbox. Este módulo contesta en qué estado está
 * (Docker, imagen, versión del motor) y la prepara con progreso, cancelación y reintento. No ejecuta consultas
 * (eso es `sql-local-runner`) ni decide qué imagen es la oficial: la fuente la fija quien arma la app.
 */
export type SqlFailureReason = 'download' | 'no-space' | 'not-published' | 'no-build-context';

export type SqlEnvironmentState =
  | { readonly kind: 'ready' }
  | { readonly kind: 'docker-missing' }
  | { readonly kind: 'docker-error'; readonly detail: string }
  | { readonly kind: 'image-missing'; readonly canPrepare: boolean; readonly source: string }
  | {
      readonly kind: 'preparing';
      readonly step: string;
      /** 0..1; ausente cuando el motor no informa avance. */
      readonly progress?: number;
    }
  | { readonly kind: 'engine-mismatch' }
  | { readonly kind: 'failed'; readonly reason: SqlFailureReason; readonly detail: string };

/** De dónde sale la imagen: misma política que las demás (producción por digest, desarrollo build local). */
export type SqlImageSource =
  | { readonly kind: 'registry'; readonly reference: string }
  | { readonly kind: 'local-build'; readonly contextDir: string; readonly dockerfile: string }
  | { readonly kind: 'not-published'; readonly detail: string };

export interface StreamResult {
  readonly code: number | null;
  readonly stderrTail: string;
  readonly notFound?: boolean;
  readonly aborted?: boolean;
}

/** `docker <args>` que entrega cada línea de salida y se corta con la señal. */
export type DockerStream = (
  args: readonly string[],
  onLine: (line: string) => void,
  signal: AbortSignal,
) => Promise<StreamResult>;

export interface SqlEnvironmentDeps {
  /** La misma imagen que usa el runner. */
  readonly image: string;
  readonly source: SqlImageSource;
  readonly runner: Pick<SqlLocalRunner, 'availability'>;
  readonly stream: DockerStream;
  readonly docker: (
    args: readonly string[],
    stdin?: string,
    timeoutMs?: number,
  ) => Promise<DockerResult>;
}

export interface SqlEnvironment {
  readonly status: () => Promise<SqlEnvironmentState>;
  /** Empieza a preparar la imagen; devuelve enseguida el estado `preparing`. Sin efecto si ya está en curso. */
  readonly prepare: () => Promise<SqlEnvironmentState>;
  readonly cancel: () => Promise<SqlEnvironmentState>;
}

const NO_SPACE = /no space left on device|not enough space|disk is full/i;
/** BuildKit: `#7 [builder 3/6] RUN ...`. */
const BUILD_STEP = /^#\d+\s+\[(?:[\w.-]+\s+)?(\d+)\/(\d+)\]/;

function describeSource(source: SqlImageSource): string {
  if (source.kind === 'registry') return 'registry';
  return source.kind === 'local-build' ? 'local build (not published)' : 'not published';
}

/**
 * La referencia que el runner inspecciona. Con una imagen publicada es el `repository@sha256:...` que se
 * baja; en desarrollo es la etiqueta local. Usar una cosa para el pull y otra para la inspección deja el
 * entorno en `image-missing` después de una descarga correcta.
 */
export function sqlImageReference(source: SqlImageSource, devImage: string): string {
  return source.kind === 'registry' ? source.reference : devImage;
}

/** Avance de `docker pull`: capas terminadas sobre capas totales. */
function pullProgress(): (line: string) => { step: string; progress?: number } {
  const layers = new Set<string>();
  const done = new Set<string>();
  return (line) => {
    const match = /^([0-9a-f]{6,}):\s*(.+)$/.exec(line.trim());
    if (match === null)
      return {
        step: line.trim() === '' ? m('adaptersSqlEnvironment.descargando') : line.trim(),
      };
    const [, id = '', what = ''] = match;
    layers.add(id);
    if (/pull complete|already exists/i.test(what)) done.add(id);
    return {
      step: m('adaptersSqlEnvironment.descargando-capas', {
        done: String(done.size),
        total: String(layers.size),
      }),
      progress: done.size / layers.size,
    };
  };
}

function buildProgress(line: string): { step: string; progress?: number } | undefined {
  const match = BUILD_STEP.exec(line);
  if (match === null) return undefined;
  const current = Number(match[1]);
  const total = Number(match[2]);
  return {
    step: m('adaptersSqlEnvironment.construyendo-la-imagen', { current, total }),
    progress: current / total,
  };
}

export function createSqlEnvironment(deps: SqlEnvironmentDeps): SqlEnvironment {
  let current: SqlEnvironmentState | undefined;
  let controller: AbortController | undefined;
  // Cada preparación, cancelación y medición toma un número nuevo: lo que termina tarde y ya no es la última
  // operación no escribe el estado (una corrida cancelada no pisa a la que la reemplazó).
  let generation = 0;

  async function measure(): Promise<SqlEnvironmentState> {
    const blocked = await deps.runner.availability();
    if (blocked === undefined) return { kind: 'ready' };
    if (blocked.kind !== 'unavailable') return { kind: 'ready' };
    if (blocked.reason === 'docker-missing') return { kind: 'docker-missing' };
    if (blocked.reason === 'docker-error') {
      return { kind: 'docker-error', detail: blocked.detail ?? '' };
    }
    if (blocked.reason === 'engine-mismatch') return { kind: 'engine-mismatch' };
    return {
      kind: 'image-missing',
      canPrepare: deps.source.kind !== 'not-published',
      source: describeSource(deps.source),
    };
  }

  /** Mide y guarda el resultado solo si nadie empezó otra operación mientras tanto; si no, devuelve el estado vigente. */
  async function measureFor(mine: number): Promise<SqlEnvironmentState> {
    const measured = await measure();
    if (mine !== generation) return current ?? measured;
    current = measured;
    return measured;
  }

  function arguments_(): readonly string[] | undefined {
    const { source } = deps;
    if (source.kind === 'registry') return ['pull', '--platform=linux/amd64', source.reference];
    if (source.kind === 'local-build') {
      return [
        'build',
        '--progress=plain',
        '-f',
        source.dockerfile,
        '-t',
        deps.image,
        source.contextDir,
      ];
    }
    return undefined;
  }

  function onLine(mine: number): (line: string) => void {
    const pull = pullProgress();
    return (line) => {
      const next = deps.source.kind === 'registry' ? pull(line) : buildProgress(line);
      if (mine === generation && next !== undefined && current?.kind === 'preparing') {
        current = {
          kind: 'preparing',
          step: next.step,
          ...(next.progress === undefined ? {} : { progress: next.progress }),
        };
      }
    };
  }

  /** Quita las imágenes viejas del mismo repositorio al actualizar; si alguna está en uso, Docker se niega y sigue. */
  async function removeStale(): Promise<void> {
    if (deps.source.kind !== 'registry') return;
    const repository = deps.source.reference.split('@')[0] ?? '';
    const keep = await deps.docker(
      ['image', 'inspect', '--format', '{{.Id}}', deps.image],
      undefined,
      15_000,
    );
    const list = await deps.docker(
      ['image', 'ls', '--no-trunc', '--format', '{{.ID}}', repository],
      undefined,
      15_000,
    );
    if (keep.code !== 0 || list.code !== 0) return;
    const stale = list.stdout
      .split(/\r?\n/)
      .map((id) => id.trim())
      .filter((id) => id !== '' && id !== keep.stdout.trim());
    if (stale.length > 0)
      await deps
        .docker(['image', 'rm', ...new Set(stale)], undefined, 60_000)
        .catch(() => undefined);
  }

  function failed(result: StreamResult): SqlEnvironmentState {
    if (NO_SPACE.test(result.stderrTail)) {
      return {
        kind: 'failed',
        reason: 'no-space',
        detail: m('adaptersSqlEnvironment.no-hay-espacio-en-disco'),
      };
    }
    return { kind: 'failed', reason: 'download', detail: result.stderrTail.trim().slice(-300) };
  }

  async function run(args: readonly string[], signal: AbortSignal, mine: number): Promise<void> {
    const result = await deps.stream(args, onLine(mine), signal);
    // Una corrida cancelada o reemplazada no toca el estado ni sigue limpiando: ya no es la vigente.
    if (mine !== generation || result.aborted === true) return;
    if (result.notFound === true) {
      current = { kind: 'docker-missing' };
    } else if (result.code !== 0) {
      current = failed(result);
    } else {
      await removeStale();
      await measureFor(mine);
    }
  }

  return {
    async status() {
      if (current?.kind === 'preparing' || current?.kind === 'failed') return current;
      generation += 1;
      return measureFor(generation);
    },

    prepare() {
      if (current?.kind === 'preparing') return Promise.resolve(current);
      const args = arguments_();
      generation += 1;
      const mine = generation;
      if (args === undefined || deps.source.kind === 'not-published') {
        const detail =
          deps.source.kind === 'not-published'
            ? deps.source.detail
            : m('adaptersSqlEnvironment.no-hay-fuente-de-imagen');
        current = { kind: 'failed', reason: 'not-published', detail };
        return Promise.resolve(current);
      }
      controller = new AbortController();
      current = { kind: 'preparing', step: m('adaptersSqlEnvironment.empezando') };
      void run(args, controller.signal, mine).catch((error: unknown) => {
        if (mine !== generation) return;
        current = {
          kind: 'failed',
          reason: 'download',
          detail: error instanceof Error ? error.message : 'unknown error',
        };
      });
      return Promise.resolve(current);
    },

    async cancel() {
      // Invalida la corrida en curso antes de medir: desde acá nadie de la corrida vieja escribe el estado, y un
      // `prepare()` que llegue mientras se mide puede empezar la siguiente.
      generation += 1;
      const mine = generation;
      controller?.abort();
      controller = undefined;
      current = undefined;
      return measureFor(mine);
    },
  };
}
