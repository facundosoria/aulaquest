// El estado del entorno SQL local (Docker + imagen del runner) con la acción que corresponde. No bloquea la pantalla: el
// alumno puede leer el enunciado y escribir mientras se prepara. No es una región aria-live: los cambios se anuncian por
// la línea de estado de la pantalla (`announce`).
import type { SqlEnvironmentState } from '../main/adapters/sql-environment';
import { t } from './i18n';
import { dom } from './sql-data-table';

export interface EnvironmentApi {
  status(): Promise<SqlEnvironmentState>;
  prepare(): Promise<SqlEnvironmentState>;
  cancel(): Promise<SqlEnvironmentState>;
}

export interface EnvironmentBanner {
  readonly element: HTMLElement;
  /** Vuelve a medir el estado (por ejemplo, después de una prueba que dijo "no disponible"). */
  readonly refresh: () => Promise<void>;
  readonly dispose: () => void;
  /** Vuelve a dibujar el último estado en el idioma actual. */
  readonly relabel: () => void;
}

const POLL_MS = 1_000;

interface Presentation {
  readonly tone: 'ok' | 'warn' | 'bad' | 'info';
  readonly title: string;
  readonly text: string;
  /** Texto del botón principal, si hay acción. */
  readonly action?: string;
  /** Salida cuando la imagen no se puede preparar en este build: verificar en el servidor. */
  readonly serverAction?: string;
}

const FAILURE_KEYS = {
  'no-space': 'sql.env.failure.no-space',
  download: 'sql.env.failure.download',
  'not-published': 'sql.env.failure.not-published',
  'no-build-context': 'sql.env.failure.no-build-context',
} as const;

const failureText = (reason: string, detail: string): string =>
  reason in FAILURE_KEYS ? t(FAILURE_KEYS[reason as keyof typeof FAILURE_KEYS]) : detail;

export function presentEnvironment(state: SqlEnvironmentState): Presentation {
  switch (state.kind) {
    case 'ready':
      return { tone: 'ok', title: t('sql.env.ready'), text: '' };
    case 'docker-missing':
      return {
        tone: 'warn',
        title: t('sql.env.docker.title'),
        text: t('sql.env.docker.text'),
        action: t('action.retry'),
      };
    case 'docker-error':
      return {
        tone: 'bad',
        title: t('sql.env.docker-error.title'),
        text: state.detail.trim() === '' ? t('sql.env.docker-error.text') : state.detail,
        action: t('action.retry'),
      };
    case 'image-missing':
      return {
        tone: 'warn',
        title: state.canPrepare ? t('sql.env.image.title') : t('sql.env.image.notIncludedTitle'),
        text: state.canPrepare ? t('sql.env.image.canPrepare') : t('sql.env.image.notIncluded'),
        ...(state.canPrepare
          ? { action: t('sql.env.action.prepare') }
          : { serverAction: t('sql.verify') }),
      };
    case 'preparing':
      return { tone: 'info', title: t('sql.env.preparing'), text: state.step };
    case 'engine-mismatch':
      return {
        tone: 'bad',
        title: t('sql.env.mismatch.title'),
        text: t('sql.env.mismatch.text'),
        action: t('sql.env.action.update'),
      };
    case 'failed':
      return {
        tone: 'bad',
        title: t('sql.env.failed.title'),
        text: `${failureText(state.reason, state.detail)}${
          state.reason === 'download' && state.detail !== '' ? ` (${state.detail})` : ''
        }`,
        ...(state.reason === 'not-published' ? {} : { action: t('action.retry') }),
      };
  }
}

export function createEnvironmentBanner(
  api: EnvironmentApi,
  announce: (text: () => string) => void,
  onVerify?: () => void,
): EnvironmentBanner {
  const element = dom('section', undefined, 'sql-env');
  element.setAttribute('aria-label', t('sql.env.label'));
  let timer: ReturnType<typeof setInterval> | undefined;
  let last: SqlEnvironmentState['kind'] | undefined;
  let latest: SqlEnvironmentState | undefined;

  const stopPolling = (): void => {
    if (timer !== undefined) clearInterval(timer);
    timer = undefined;
  };

  function draw(state: SqlEnvironmentState): void {
    latest = state;
    const shown = presentEnvironment(state);
    element.dataset['tone'] = shown.tone;
    element.dataset['state'] = state.kind;
    element.replaceChildren(dom('strong', shown.title, 'sql-env-title'));
    if (shown.text !== '') element.append(dom('span', shown.text, 'sql-env-text'));
    if (state.kind === 'preparing') {
      const bar = dom('progress', undefined, 'sql-env-progress');
      bar.max = 1;
      if (state.progress !== undefined) bar.value = state.progress;
      bar.setAttribute('aria-label', t('sql.env.progress'));
      element.append(bar, button(t('sql.confirm.cancel'), 'btn btn--ghost btn--small', cancel));
    } else if (shown.action !== undefined) {
      const primary = state.kind === 'image-missing';
      element.append(
        button(
          shown.action,
          `btn btn--small ${primary ? 'btn--primary' : 'btn--ghost'}`,
          act(state),
        ),
      );
    } else if (shown.serverAction !== undefined && onVerify !== undefined) {
      element.append(button(shown.serverAction, 'btn btn--small btn--ghost', onVerify));
    }
    if (last !== state.kind) {
      if (state.kind === 'ready' && last !== undefined) announce(() => t('sql.env.readyAnnounce'));
      if (state.kind === 'failed' || state.kind === 'docker-error') {
        announce(() => presentEnvironment(state).title);
      }
      last = state.kind;
    }
  }

  const button = (label: string, className: string, onClick: () => void): HTMLButtonElement => {
    const node = dom('button', label, className);
    node.type = 'button';
    node.addEventListener('click', onClick);
    return node;
  };

  function poll(): void {
    if (timer !== undefined) return;
    timer = setInterval(() => {
      void api.status().then((state) => {
        draw(state);
        if (state.kind !== 'preparing') stopPolling();
      });
    }, POLL_MS);
  }

  function act(state: SqlEnvironmentState): () => void {
    // Con Docker caído o un error de inspección, «Reintentar» mide de nuevo; en los demás casos empieza a preparar.
    const prepare = state.kind !== 'docker-missing' && state.kind !== 'docker-error';
    return () => {
      void (prepare ? api.prepare() : api.status()).then((next) => {
        draw(next);
        if (next.kind === 'preparing') poll();
      });
    };
  }

  function cancel(): void {
    stopPolling();
    void api.cancel().then(draw);
  }

  async function refresh(): Promise<void> {
    const state = await api.status().catch(() => undefined);
    if (state === undefined) return;
    draw(state);
    if (state.kind === 'preparing') poll();
  }

  function relabel(): void {
    element.setAttribute('aria-label', t('sql.env.label'));
    if (latest !== undefined) draw(latest);
  }

  return { element, refresh, dispose: stopPolling, relabel };
}
