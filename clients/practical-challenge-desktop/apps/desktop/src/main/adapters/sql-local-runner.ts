import { createHash, randomUUID } from 'node:crypto';
import { sqlRunSchema, type SqlRun } from '@tpi/contracts';
import { m } from '@tpi/core';

/**
 * Prueba de SQL en la máquina del alumno: la misma imagen del runner SQL de Sandbox (motor H2 en modo
 * SQL Server, política de sentencias, límites y dialecto viven en la imagen), aislada en Docker y sin red.
 * No hay segundo motor ni JDBC en Electron. La nota oficial sigue siendo siempre la remota: este módulo solo
 * contesta "¿qué devuelve mi consulta con los datos visibles?" y nunca recibe referencia, `verify_query` ni datasets
 * ocultos.
 */
export const SQL_LOCAL_ENGINE_VERSION = 'h2-2.4.240-mssql-v1';

/** Etiqueta de la imagen construida localmente desde Sandbox (no publicada). Producción fija un digest en el lock. */
export const SQL_LOCAL_IMAGE_DEV = 'sandbox-sql-h2:local';

/** Etiqueta con la que la imagen declara su motor (`sql.engine` en el Dockerfile de Sandbox). */
export const SQL_ENGINE_LABEL = 'sql.engine';

/** Marca de los contenedores de esta función: con ella se limpian los huérfanos. */
export const SQL_LOCAL_LABEL = 'tpi.component=sql-local';

export interface SqlLocalExercise {
  readonly kind: 'QUERY' | 'DML' | 'DDL';
  readonly schema: string;
  readonly visibleDataset: { readonly id: string; readonly seed: string };
}

export type SqlLocalUnavailableReason =
  | 'docker-missing'
  | 'image-missing'
  | 'engine-mismatch'
  | 'docker-error'
  | 'unsupported-kind'
  | 'cancelled';

export type SqlLocalOutcome =
  | { readonly kind: 'result'; readonly run: SqlRun }
  | {
      readonly kind: 'unavailable';
      readonly reason: SqlLocalUnavailableReason;
      /** Salida de Docker cuando la causa no es una imagen ausente; nunca se descarta en silencio. */
      readonly detail?: string;
    }
  | { readonly kind: 'failed' };

/** Lo que se inspeccionó y qué contestó Docker, para el log del proceso principal. */
export interface SqlLocalCheck {
  readonly image: string;
  readonly outcome: SqlLocalOutcome | undefined;
  readonly stderr: string;
}

export interface DockerResult {
  readonly code: number | null;
  readonly stdout: string;
  readonly stderr: string;
  /** El proceso no pudo ni lanzarse (no hay `docker` en el PATH). */
  readonly notFound?: boolean;
}

export interface SqlLocalRunnerDeps {
  /** Referencia de la imagen: por digest en producción; una etiqueta local solo en desarrollo. */
  readonly image: string;
  /** Ejecuta `docker <args>` sin shell. `stdin` se escribe y se cierra. */
  readonly docker: (
    args: readonly string[],
    stdin?: string,
    timeoutMs?: number,
  ) => Promise<DockerResult>;
  readonly newId?: () => string;
  /** Observa el resultado de cada `docker image inspect` (para el log, sin cambiar el comportamiento). */
  readonly onCheck?: (check: SqlLocalCheck) => void;
}

export interface SqlLocalRunner {
  /** ¿Se puede probar localmente? Docker accesible, imagen presente y motor de la versión esperada. */
  availability(): Promise<SqlLocalOutcome | undefined>;
  run(exercise: SqlLocalExercise, sql: string): Promise<SqlLocalOutcome>;
  /** Mata el contenedor de la prueba en curso. Idempotente. */
  cancel(): Promise<void>;
  /** Quita los contenedores de pruebas que quedaron de una ejecución anterior. */
  cleanOrphans(): Promise<number>;
}

const STATEMENT_TIMEOUT_MS = 3_000;
const DATASET_TIMEOUT_MS = 10_000;
const WORK_TIMEOUT_MS = 10_000;
const MAX_ROWS = 200;
const MAX_CELLS = 20_000;
const MAX_VALUE_CHARS = 1_000;
/** El contenedor tiene su propio plazo; este es el del proceso `docker` por si se cuelga. */
const HOST_TIMEOUT_MS = WORK_TIMEOUT_MS + 15_000;

// bash-nd es la copia de bash sin lectura que usa el supervisor de Sandbox; el entrypoint de la imagen es el
// supervisor, que habla otro protocolo (stdin enmarcado): acá se ejecuta el runner directo con los mismos
// directorios que el supervisor le arma.
const ENTRYPOINT = '/opt/sandbox/bash-nd';
const SCRIPT = [
  'set -uo pipefail',
  'cat > "$SANDBOX_IN/sql-request.json" || exit 70',
  `timeout --kill-after=1s ${String(Math.ceil(WORK_TIMEOUT_MS / 1000) + 2)}s java -Xms16m -Xmx256m -XX:+ExitOnOutOfMemoryError -Duser.timezone=UTC -Dfile.encoding=UTF-8 -Djava.io.tmpdir="$SANDBOX_TMP" -Duser.home="$SANDBOX_TMP" -cp '/libs/*' ar.edu.utn.frc.tup.p4.sql.run.SqlRunnerMain`,
  'rc=$?',
  // Los mismos códigos que traduce el supervisor de Sandbox: plazo vencido, memoria agotada, salida desbordada.
  '[ "$rc" -eq 124 ] && exit 45',
  '[ "$rc" -eq 137 ] && exit 43',
  '[ "$rc" -eq 3 ] && exit 43',
  '[ "$rc" -eq 152 ] && exit 44',
  '[ "$rc" -eq 0 ] || exit 71',
  '[ -s "$SANDBOX_REPORTS/sql-result.json" ] || exit 72',
  'cat "$SANDBOX_REPORTS/sql-result.json"',
].join('\n');

const sha256 = (text: string): string => createHash('sha256').update(text).digest('hex');

/** Los argumentos de `docker run`: sin red, sin privilegios, raíz de solo lectura y solo temporales en memoria. */
export function dockerRunArguments(image: string, name: string): readonly string[] {
  const tmpfs = (path: string, size: string): string[] => [
    '--tmpfs',
    `${path}:rw,noexec,nosuid,nodev,uid=1000,gid=1000,mode=0700,size=${size}`,
  ];
  return [
    'run',
    '--rm',
    '-i',
    '--name',
    name,
    '--label',
    SQL_LOCAL_LABEL,
    '--network',
    'none',
    '--read-only',
    '--user',
    '1000:1000',
    '--cap-drop',
    'ALL',
    '--security-opt',
    'no-new-privileges',
    '--cpus',
    '1',
    '--memory',
    '512m',
    '--memory-swap',
    '512m',
    '--pids-limit',
    '128',
    ...tmpfs('/in', '2m'),
    ...tmpfs('/out', '2m'),
    ...tmpfs('/tmp', '32m'),
    '-e',
    'SANDBOX_IN=/in',
    '-e',
    'SANDBOX_REPORTS=/out',
    '-e',
    'SANDBOX_TMP=/tmp',
    '--entrypoint',
    ENTRYPOINT,
    image,
    '-c',
    SCRIPT,
  ];
}

/** La petición PREVIEW: solo material visible, sin referencia, y la respuesta del alumno como única entrada. */
export function previewRequest(
  exercise: SqlLocalExercise,
  sql: string,
  operationId: string,
): { readonly json: string } {
  const material = {
    kind: exercise.kind,
    schema: exercise.schema,
    datasets: [{ id: exercise.visibleDataset.id, seed: exercise.visibleDataset.seed }],
  };
  return {
    json: JSON.stringify({
      schema_version: 1,
      operation_id: operationId,
      operation: 'PREVIEW',
      exercise_snapshot: sha256(JSON.stringify(material)),
      response_snapshot: sha256(sql),
      context_id: `local:${operationId}`,
      engine_version: SQL_LOCAL_ENGINE_VERSION,
      material,
      answer: sql,
      limits: {
        statement_timeout_ms: STATEMENT_TIMEOUT_MS,
        dataset_timeout_ms: DATASET_TIMEOUT_MS,
        work_timeout_ms: WORK_TIMEOUT_MS,
        max_rows: MAX_ROWS,
        max_cells: MAX_CELLS,
        max_value_chars: MAX_VALUE_CHARS,
      },
    }),
  };
}

/** El resultado del runner a lo que consume la pantalla; todo lo que no sea una prueba terminada es una falla. */
export function toSqlRun(stdout: string, operationId: string): SqlRun | undefined {
  let report: unknown;
  try {
    report = JSON.parse(stdout);
  } catch {
    return undefined;
  }
  if (typeof report !== 'object' || report === null) return undefined;
  const { operation_id: id, status, body } = report as Record<string, unknown>;
  if (id !== operationId || status !== 'COMPLETED') return undefined;
  // El runner devuelve el resultado de la prueba en `body.run` (junto a catálogo e ítems, nulos en un PREVIEW).
  const run =
    typeof body === 'object' && body !== null
      ? (body as Record<string, unknown>)['run']
      : undefined;
  const parsed = sqlRunSchema.safeParse(run);
  return parsed.success ? parsed.data : undefined;
}

/** Un contenedor que terminó mal, traducido como lo haría el servidor: plazo (45), memoria (43) o salida (44). */
function failureOf(code: number | null): SqlLocalOutcome {
  const known: Readonly<Record<number, { kind: 'TIMEOUT' | 'MEMORY'; message: string }>> = {
    45: { kind: 'TIMEOUT', message: m('adaptersSqlLocalRunner.la-consulta-tardo-mas-que') },
    43: { kind: 'MEMORY', message: m('adaptersSqlLocalRunner.la-consulta-agoto-la-memoria') },
    44: { kind: 'MEMORY', message: m('adaptersSqlLocalRunner.la-consulta-produjo-mas-salida') },
  };
  const error = code === null ? undefined : known[code];
  if (error === undefined) return { kind: 'failed' };
  return {
    kind: 'result',
    run: {
      status: 'ERROR',
      duration_ms: 0,
      error: { kind: error.kind, code: error.kind, message: error.message, params: {} },
    },
  };
}

export function createSqlLocalRunner(deps: SqlLocalRunnerDeps): SqlLocalRunner {
  const newId = deps.newId ?? randomUUID;
  let running: { readonly name: string } | undefined;
  const state = { cancelled: false };
  // Una función, para que el análisis de flujo no asuma que sigue en `false` tras el `await`.
  const wasCancelled = (): boolean => state.cancelled;

  // Docker real contesta "Error response from daemon: No such image" cuando el daemon SÍ responde: eso es una imagen
  // ausente, no un Docker caído (lo encontró el recorrido E2E contra Docker real).
  const DAEMON_DOWN =
    /Cannot connect to the Docker daemon|error during connect|Is the docker daemon running|pipe\/docker/i;
  const dockerMissing = (result: DockerResult): boolean =>
    result.notFound === true ||
    (!/No such (image|object)/i.test(result.stderr) && DAEMON_DOWN.test(result.stderr));

  async function availability(): Promise<SqlLocalOutcome | undefined> {
    const inspect = await deps.docker(
      [
        'image',
        'inspect',
        '--format',
        `{{index .Config.Labels "${SQL_ENGINE_LABEL}"}}`,
        deps.image,
      ],
      undefined,
      15_000,
    );
    const outcome = ((): SqlLocalOutcome | undefined => {
      if (dockerMissing(inspect)) return { kind: 'unavailable', reason: 'docker-missing' };
      if (inspect.code !== 0) {
        // Solo el "No such image" del daemon es una imagen ausente. Cualquier otro fallo de
        // inspección (permisos, contexto, WSL) se conserva para que el alumno vea la causa real.
        if (/No such (image|object)/i.test(inspect.stderr)) {
          return { kind: 'unavailable', reason: 'image-missing' };
        }
        const detail = inspect.stderr.trim().slice(-300);
        return {
          kind: 'unavailable',
          reason: 'docker-error',
          ...(detail === '' ? {} : { detail }),
        };
      }
      // La imagen declara su motor: si no es el que espera la política vigente, la prueba local se bloquea.
      if (inspect.stdout.trim() !== SQL_LOCAL_ENGINE_VERSION) {
        return { kind: 'unavailable', reason: 'engine-mismatch' };
      }
      return undefined;
    })();
    try {
      deps.onCheck?.({ image: deps.image, outcome, stderr: inspect.stderr });
    } catch {
      // La observación es best effort: nunca cambia el resultado de la comprobación.
    }
    return outcome;
  }

  async function cancel(): Promise<void> {
    const current = running;
    if (current === undefined) return;
    state.cancelled = true;
    await deps.docker(['kill', current.name], undefined, 10_000).catch(() => undefined);
  }

  return {
    availability,
    cancel,

    async run(exercise, sql) {
      // Sin verify_query el runner no puede decir el estado final de DML/DDL: no se simula.
      if (exercise.kind !== 'QUERY') return { kind: 'unavailable', reason: 'unsupported-kind' };
      const blocked = await availability();
      if (blocked !== undefined) return blocked;
      const operationId = newId();
      const name = `tpi-sql-${operationId}`;
      running = { name };
      state.cancelled = false;
      try {
        const result = await deps.docker(
          dockerRunArguments(deps.image, name),
          previewRequest(exercise, sql, operationId).json,
          HOST_TIMEOUT_MS,
        );
        if (wasCancelled()) return { kind: 'unavailable', reason: 'cancelled' };
        if (dockerMissing(result)) return { kind: 'unavailable', reason: 'docker-missing' };
        if (result.code !== 0) return failureOf(result.code);
        const run = toSqlRun(result.stdout, operationId);
        return run === undefined ? { kind: 'failed' } : { kind: 'result', run };
      } finally {
        running = undefined;
      }
    },

    async cleanOrphans() {
      const listed = await deps.docker(
        ['ps', '-aq', '--filter', `label=${SQL_LOCAL_LABEL}`],
        undefined,
        15_000,
      );
      const ids = listed.stdout.split(/\s+/).filter((id) => /^[0-9a-f]{12,64}$/.test(id));
      if (ids.length === 0) return 0;
      await deps.docker(['rm', '-f', ...ids], undefined, 30_000).catch(() => undefined);
      return ids.length;
    },
  };
}
