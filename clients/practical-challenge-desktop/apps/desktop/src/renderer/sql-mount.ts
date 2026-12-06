import type { SqlIpcResult, TpiApi } from '../shared/ipc';
import { mountSqlExerciseScreen, type SqlExerciseApi } from './sql-exercise-screen';

type SqlBridge = TpiApi['sql'];

/** El puente devuelve datos (`ok` o el estado HTTP); la pantalla trabaja con promesas que rechazan. */
class SqlCallFailed extends Error {
  constructor(
    readonly status: number,
    readonly retryAfterSeconds?: number,
  ) {
    super(`SQL call failed with status ${String(status)}`);
  }
}

async function unwrap<T>(call: Promise<SqlIpcResult<T>>): Promise<T> {
  const result = await call;
  if (result.ok) return result.value;
  throw new SqlCallFailed(result.status, result.retryAfterSeconds);
}

/**
 * Adapta el puente tipado a lo que usa la pantalla. El intento no viaja: lo fija el proceso principal con el
 * de la sesión, así que el `attemptId` que pide la pantalla se ignora.
 */
export function toExerciseApi(bridge: SqlBridge): SqlExerciseApi {
  return {
    view: () => unwrap(bridge.view()),
    run: (_attemptId, sql) => unwrap(bridge.run(sql)),
    verify: (_attemptId, sql) => unwrap(bridge.verify(sql)),
    cancel: () => unwrap(bridge.cancel()).then(() => undefined),
    open: () => unwrap(bridge.open()),
    edit: (text) => unwrap(bridge.edit(text)).then(() => undefined),
    save: () => unwrap(bridge.save()),
    submit: () => unwrap(bridge.submit()),
    resolveConflict: (choice) => unwrap(bridge.resolveConflict(choice)),
    environment: {
      status: () => bridge.environmentStatus(),
      prepare: () => bridge.environmentPrepare(),
      cancel: () => bridge.environmentCancel(),
    },
  };
}

export interface SqlMountElements {
  /** Lo que se oculta en SQL: el flujo de tarjetas o el chrome (tabs) de la ventana del editor. */
  readonly flow: HTMLElement;
  /** Donde vive la pantalla SQL (un `#screen-sql` hijo directo del `body`). */
  readonly host: HTMLElement;
}

/**
 * Si la sesión apareada es SQL, monta la pantalla SQL en lugar de lo que se le pase como `flow`. Se usa
 * tanto en la ventana del editor como, históricamente, en la de tarjetas. Para cualquier otro tipo no toca
 * nada y es idempotente.
 * @returns true si montó la pantalla SQL
 */
export function createSqlMount(
  bridge: SqlBridge,
  elements: SqlMountElements,
  win: Pick<Window, 'addEventListener'> = window,
): () => Promise<boolean> {
  let mounting: Promise<boolean> | undefined;
  return () => {
    mounting ??= (async () => {
      const target = await bridge.target().catch(() => ({ kind: 'workspace' }) as const);
      if (target.kind !== 'sql') return false;
      elements.flow.hidden = true;
      elements.host.hidden = false;
      // Sin editor aparte, la pantalla SQL es lo único que ve el alumno: queda enfocada para teclado y lector de pantalla.
      elements.host.tabIndex = -1;
      elements.host.focus();
      const screen = await mountSqlExerciseScreen(elements.host, toExerciseApi(bridge), '');
      // Cerrar la ventana con texto sin guardar pide confirmar; el borrador ya está en el workspace.
      win.addEventListener('beforeunload', (event) => {
        if (screen.hasUnsavedChanges()) event.preventDefault();
      });
      return true;
    })();
    return mounting;
  };
}
