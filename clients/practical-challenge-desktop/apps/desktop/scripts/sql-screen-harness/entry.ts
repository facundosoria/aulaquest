// Arnés de desarrollo: monta la pantalla SQL REAL con una API falsa en cada estado, dentro del marco real de la ventana
// (el index.html de la app). Solo para ver y capturar; no forma parte del código de producción.
import * as monaco from 'monaco-editor/editor/editor.api.js';
import '../../src/renderer/styles/tokens.css';
import '../../src/renderer/styles/platform-theme.css';
import '../../src/renderer/styles/appearance.css';
import '@fontsource/inter/latin-400.css';
import '@fontsource/inter/latin-500.css';
import '@fontsource/inter/latin-600.css';
import '@fontsource/inter/latin-700.css';
import '@fontsource/chakra-petch/latin-400.css';
import '@fontsource/chakra-petch/latin-600.css';
import '@fontsource/chakra-petch/latin-700.css';
import '@fontsource/ibm-plex-sans/latin-400.css';
import '@fontsource/ibm-plex-sans/latin-500.css';
import '@fontsource/ibm-plex-sans/latin-600.css';
import '@fontsource/ibm-plex-sans/latin-700.css';
import '../../src/renderer/styles.css';
import '../../src/renderer/styles/flow.css';
import '../../src/renderer/styles/sql-exercise.css';
import {
  mountSqlExerciseScreen,
  type SqlExerciseApi,
} from '../../src/renderer/sql-exercise-screen';
import type { SqlEnvironmentState } from '../../src/main/adapters/sql-environment';
import {
  SAMPLE_QUERY,
  baseView,
  closedView,
  ddlView,
  dmlView,
  errors,
  local,
  results,
  server,
} from './fixtures';

type Step = (host: HTMLElement) => Promise<void>;
interface State {
  readonly id: string;
  readonly describe: string;
  readonly api: () => SqlExerciseApi;
  readonly after?: Step;
}

const REMOTE_TEXT = 'SELECT e.name\nFROM employee e\nWHERE e.salary > 1000;\n';
const never = <T>(): Promise<T> => new Promise<T>(() => undefined);
const wait = (ms: number): Promise<void> => new Promise((done) => setTimeout(done, ms));
/** Espera una condición (hasta 6 s): las capturas no dependen de pausas fijas. */
const until = async (condition: () => boolean, ms = 6000): Promise<void> => {
  const limit = Date.now() + ms;
  while (!condition() && Date.now() < limit) await wait(50);
};
const click = async (host: HTMLElement, label: string): Promise<void> => {
  const find = (): HTMLButtonElement | undefined =>
    [...host.querySelectorAll('button')].find((b) => b.textContent.includes(label));
  await until(() => find() !== undefined);
  const found = find();
  if (found === undefined) throw new Error(`no button ${label}`);
  found.click();
  await wait(250);
};
const typeInEditor = (text: string): void => {
  monaco.editor.getEditors()[0]?.setValue(text);
};

const environment = (state: SqlEnvironmentState): SqlExerciseApi['environment'] => ({
  status: () => Promise.resolve(state),
  prepare: () => Promise.resolve(state),
  cancel: () => Promise.resolve({ kind: 'ready' }),
});

function fakeApi(over: Partial<SqlExerciseApi> = {}): SqlExerciseApi {
  return {
    environment: environment({ kind: 'ready' }),
    view: () => Promise.resolve(baseView),
    run: () => Promise.resolve(local(results.ok)),
    verify: () => Promise.resolve(server(results.ok)),
    cancel: () => Promise.resolve(),
    open: () => Promise.resolve(SAMPLE_QUERY),
    edit: () => Promise.resolve(),
    save: () =>
      Promise.resolve({ kind: 'saved', commitSha: 'a1b2c3d4e5f60718293a4b5c6d7e8f9012345678' }),
    submit: () =>
      Promise.resolve({
        kind: 'submitted',
        commitSha: 'a1b2c3d4e5f60718293a4b5c6d7e8f9012345678',
        alreadyFrozen: false,
      }),
    resolveConflict: () =>
      Promise.resolve({
        text: SAMPLE_QUERY,
        saved: { kind: 'saved', commitSha: 'a1b2c3d4e5f60718293a4b5c6d7e8f9012345678' },
      }),
    ...over,
  };
}

const runThen = (): Step => async (host) => {
  typeInEditor(SAMPLE_QUERY);
  await click(host, 'Probar');
  await wait(150);
};
const openTab =
  (label: string): Step =>
  async (host) => {
    await click(host, label);
  };

export const STATES: readonly State[] = [
  { id: '01-query-idle', describe: 'QUERY, guardado, sin resultado', api: () => fakeApi() },
  {
    id: '02-query-result-ok',
    describe: 'resultado OK con NULL',
    api: () => fakeApi(),
    after: runThen(),
  },
  {
    id: '03-query-result-empty',
    describe: 'resultado vacío',
    api: () => fakeApi({ run: () => Promise.resolve(local(results.empty)) }),
    after: runThen(),
  },
  {
    id: '04-query-result-truncated',
    describe: 'resultado truncado',
    api: () => fakeApi({ run: () => Promise.resolve(local(results.truncated)) }),
    after: runThen(),
  },
  {
    id: '05-error-syntax',
    describe: 'error de sintaxis con posición',
    api: () => fakeApi({ run: () => Promise.resolve(local(errors.syntax)) }),
    after: runThen(),
  },
  {
    id: '06-error-timeout',
    describe: 'timeout',
    api: () => fakeApi({ run: () => Promise.resolve(local(errors.timeout)) }),
    after: runThen(),
  },
  {
    id: '07-error-memory',
    describe: 'memoria',
    api: () => fakeApi({ run: () => Promise.resolve(local(errors.memory)) }),
    after: runThen(),
  },
  {
    id: '08-error-rejected',
    describe: 'sentencia rechazada',
    api: () => fakeApi({ run: () => Promise.resolve(local(errors.rejected)) }),
    after: runThen(),
  },
  {
    id: '09-error-429',
    describe: '429 con espera',
    api: () =>
      fakeApi({
        run: () =>
          Promise.reject(Object.assign(new Error('429'), { status: 429, retryAfterSeconds: 12 })),
      }),
    after: runThen(),
  },
  {
    id: '10-error-503',
    describe: '503',
    api: () =>
      fakeApi({
        run: () =>
          Promise.reject(Object.assign(new Error('503'), { status: 503, retryAfterSeconds: 5 })),
      }),
    after: runThen(),
  },
  {
    id: '11-docker-missing',
    describe: 'Docker no disponible',
    api: () =>
      fakeApi({
        environment: environment({ kind: 'docker-missing' }),
        run: () => Promise.resolve({ source: 'local', unavailable: 'docker-missing' }),
      }),
    after: runThen(),
  },
  {
    id: '12-image-missing',
    describe: 'imagen SQL ausente',
    api: () =>
      fakeApi({
        environment: environment({ kind: 'image-missing', canPrepare: true, source: 'registry' }),
        run: () => Promise.resolve({ source: 'local', unavailable: 'image-missing' }),
      }),
    after: runThen(),
  },
  {
    id: '12b-image-preparing',
    describe: 'preparando la imagen',
    api: () =>
      fakeApi({
        environment: environment({
          kind: 'preparing',
          step: 'Descargando capas (3/8)',
          progress: 0.4,
        }),
      }),
  },
  {
    id: '12c-image-failed',
    describe: 'sin espacio en disco',
    api: () =>
      fakeApi({ environment: environment({ kind: 'failed', reason: 'no-space', detail: '' }) }),
  },
  {
    id: '13-engine-mismatch',
    describe: 'versión del motor distinta',
    api: () =>
      fakeApi({
        environment: environment({ kind: 'engine-mismatch' }),
        run: () => Promise.resolve({ source: 'local', unavailable: 'engine-mismatch' }),
      }),
    after: runThen(),
  },
  {
    id: '14-dml-idle',
    describe: 'DML, sin prueba local',
    api: () => fakeApi({ view: () => Promise.resolve(dmlView) }),
  },
  {
    id: '15-dml-verify',
    describe: 'DML verificado en el servidor',
    api: () => fakeApi({ view: () => Promise.resolve(dmlView) }),
    after: async (host) => {
      await click(host, 'Verificar');
      await wait(150);
    },
  },
  {
    id: '16-ddl-idle',
    describe: 'DDL',
    api: () => fakeApi({ view: () => Promise.resolve(ddlView) }),
  },
  {
    id: '17-server-result',
    describe: 'resultado del servidor',
    api: () => fakeApi(),
    after: async (host) => {
      typeInEditor(SAMPLE_QUERY);
      await click(host, 'Verificar');
      await wait(150);
    },
  },
  {
    id: '18-conflict',
    describe: 'conflicto de guardado',
    api: () =>
      fakeApi({ save: () => Promise.resolve({ kind: 'conflict', remoteText: REMOTE_TEXT }) }),
    after: async (host) => {
      typeInEditor(SAMPLE_QUERY + '-- mi cambio\n');
      await click(host, 'Guardar');
    },
  },
  {
    id: '19-closed',
    describe: 'intento cerrado',
    api: () => fakeApi({ view: () => Promise.resolve(closedView) }),
  },
  { id: '20-loading', describe: 'cargando', api: () => fakeApi({ view: () => never() }) },
  {
    id: '21-open-error',
    describe: 'error de apertura',
    api: () =>
      fakeApi({
        view: () =>
          Promise.reject(Object.assign(new Error('503'), { status: 503, retryAfterSeconds: 5 })),
      }),
  },
  {
    id: '22-saving',
    describe: 'guardado en curso',
    api: () => fakeApi({ save: () => never() }),
    after: async (host) => {
      typeInEditor(SAMPLE_QUERY + '-- cambio\n');
      await click(host, 'Guardar');
    },
  },
  {
    id: '23-unsaved',
    describe: 'cambios sin guardar',
    api: () => fakeApi(),
    after: async () => {
      typeInEditor(SAMPLE_QUERY + '-- cambio\n');
      await wait(100);
    },
  },
  {
    id: '24-confirm-deliver',
    describe: 'confirmación de entrega',
    api: () => fakeApi(),
    after: async (host) => {
      await click(host, 'Guardar');
      await click(host, 'Entregar');
    },
  },
  {
    id: '26-tab-tables',
    describe: 'pestaña Tablas',
    api: () => fakeApi(),
    after: openTab('Tablas'),
  },
  {
    id: '27-tab-relations',
    describe: 'pestaña Relaciones',
    api: () => fakeApi(),
    after: openTab('Relaciones'),
  },
  {
    id: '28-tab-schema',
    describe: 'pestaña Esquema',
    api: () => fakeApi(),
    after: openTab('Esquema'),
  },
  {
    id: '25-delivered',
    describe: 'entregado',
    api: () => fakeApi(),
    after: async (host) => {
      await click(host, 'Guardar');
      await click(host, 'Entregar');
      await click(host, 'Confirmar entrega');
    },
  },
];

const win = window as unknown as {
  __harness: {
    states: readonly { id: string; describe: string }[];
    show: (id: string, appearance: 'arcade' | 'sober') => Promise<void>;
  };
};

win.__harness = {
  states: STATES.map(({ id, describe }) => ({ id, describe })),
  async show(id, appearance) {
    const state = STATES.find((s) => s.id === id);
    if (state === undefined) throw new Error(`unknown state ${id}`);
    const root = document.documentElement;
    root.dataset['theme'] = 'dark';
    root.dataset['appearance'] = appearance;
    root.dataset['palette'] = 'electric';
    const flow = document.getElementById('screen-flow');
    const host = document.getElementById('screen-sql');
    if (flow === null || host === null) throw new Error('missing frame');
    flow.hidden = true;
    host.hidden = false;
    host.className = '';
    for (const editor of monaco.editor.getEditors()) editor.dispose();
    for (const model of monaco.editor.getModels()) model.dispose();
    // Algunos estados (cargando) no terminan nunca por diseño: no se espera el montaje más de 600 ms.
    await Promise.race([mountSqlExerciseScreen(host, state.api(), ''), wait(600)]);
    await wait(250);
    if (state.after !== undefined) {
      await until(() => host.querySelector('.sql-actions') !== null);
      await state.after(host);
    }
    await wait(250);
  },
};
