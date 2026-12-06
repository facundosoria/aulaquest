// @vitest-environment jsdom
import { afterEach, describe, expect, it, vi } from 'vitest';
import { mountEditorShell, type SqlBridge } from './editor-shell';
import type { EditorShellSnapshot, PreviewTab } from '../main/integrated-editor-window';
import { setLocale } from './i18n';
// La vista SQL usa Monaco; el test del shell solo comprueba que se monte, no la pantalla completa.
const sqlMount = vi.hoisted(() => ({ createSqlMount: vi.fn() }));
vi.mock('./sql-mount', () => ({ createSqlMount: sqlMount.createSqlMount }));
/** A snapshot without the language or preview fields is a Spanish one with nothing pending. */
type Snapshot = Omit<EditorShellSnapshot, 'locale' | 'languagePending' | 'previews'> &
  Partial<Pick<EditorShellSnapshot, 'locale' | 'languagePending' | 'previews'>>;
const complete = (state: Snapshot): EditorShellSnapshot => ({
  locale: 'es',
  languagePending: false,
  previews: [],
  ...state,
});
const frontendTab = (
  status: PreviewTab['status'] = 'available',
  alias = 'web',
  order = 0,
): PreviewTab => ({
  id: `preview:${alias.toLowerCase()}`,
  alias,
  kind: 'frontend',
  order,
  swagger: false,
  status,
});
const backendTab = (
  alias: string,
  order: number,
  status: PreviewTab['status'] = 'available',
  swagger = true,
): PreviewTab => ({
  id: `preview:${alias.toLowerCase()}`,
  alias,
  kind: 'backend',
  order,
  swagger,
  status,
});
function fixture(sqlBridge?: SqlBridge) {
  const controls = new Map<string, ReturnType<typeof control>>();
  function control() {
    return Object.assign(new EventTarget(), {
      hidden: false,
      disabled: false,
      tabIndex: 0,
      textContent: '',
      dataset: {},
      style: {},
      focus: vi.fn(),
      setPointerCapture: vi.fn(),
      releasePointerCapture: vi.fn(),
      setAttribute: vi.fn(),
    });
  }
  for (const id of [
    'ide-tab',
    'api-tab',
    'api-panel',
    'reload',
    'close',
    'status',
    'error',
    'content-panel',
    'tools-divider',
    'view-tabs',
    // The container of the dynamic tabs is a real element: its tabs are created and focused for real.
    'language-notice',
    'language-notice-text',
    'language-reload',
    'deadline-submit-notice',
    'deadline-submit-notice-text',
    'deadline-submit-status',
    'deadline-submit-alert',
    'attempt-countdown',
    'attempt-countdown-label',
    'attempt-countdown-time',
    'deadline-warning',
    'deadline-warning-text',
    'deadline-warning-dismiss',
    'attempt-countdown-toggle',
    'attempt-countdown-show',
    'attempt-countdown-hide',
    'editor-chrome',
    'screen-sql',
  ])
    controls.set(id, control());
  const previewTabs = document.createElement('span');
  document.body.replaceChildren(previewTabs);
  let receive: (state: EditorShellSnapshot) => void = vi.fn();
  const unsubscribe = vi.fn();
  const command = vi.fn(async () => {});
  const resizeTools = vi.fn(async () => {});
  const dispose = mountEditorShell(
    {
      getElementById: (id: string) => (id === 'preview-tabs' ? previewTabs : controls.get(id)),
      createElement: (tag: string) => document.createElement(tag),
      get activeElement() {
        return document.activeElement;
      },
      documentElement: { lang: '' },
    } as unknown as Document,
    {
      command,
      resizeTools,
      read: () => Promise.resolve(complete({ selected: 'ide', status: 'idle', error: null })),
      subscribe: (listener) => {
        receive = listener;
        return unsubscribe;
      },
    },
    sqlBridge,
  );
  const get = (id: string) =>
    controls.get(id) ??
    (() => {
      throw new Error(id);
    })();
  return {
    get,
    tabs: () => [...previewTabs.querySelectorAll<HTMLButtonElement>('[role=tab]')],
    closes: () => [...previewTabs.querySelectorAll<HTMLButtonElement>('.tab-close')],
    previewTabs,
    command,
    resizeTools,
    dispose,
    unsubscribe,
    receive: (state: Snapshot) => {
      receive(complete(state));
    },
  };
}
const press = (target: EventTarget, key: string): Event => {
  const event = new Event('keydown', { cancelable: true, bubbles: true });
  Object.assign(event, { key });
  target.dispatchEvent(event);
  return event;
};
describe('editor shell controls', () => {
  it('exposes startup recovery detail without a preview tab or changing selection', () => {
    const f = fixture();
    f.receive({
      selected: 'ide',
      status: 'error',
      error: 'Vuelve a iniciar el frontend desde la terminal.',
    });
    expect(f.get('error').hidden).toBe(false);
    expect(f.tabs()).toHaveLength(0);
    expect(f.get('reload').hidden).toBe(true);
  });
  it('shows startup without a tab and renders selected error as text, not markup', () => {
    const f = fixture();
    f.receive({ selected: 'ide', status: 'starting', error: null });
    expect(f.get('status').textContent).toBe('Iniciando');
    expect(f.tabs()).toHaveLength(0);
    f.receive({
      selected: 'preview:web',
      previews: [frontendTab('error')],
      status: 'error',
      error: '<script>unsafe</script>',
    });
    expect(f.get('error').textContent).toBe('<script>unsafe</script>');
    expect(f.get('error').hidden).toBe(false);
    expect(f.get('reload').disabled).toBe(true);
    f.dispose();
    expect(f.unsubscribe).toHaveBeenCalledOnce();
  });
  it('uses narrow commands and accessible arrow navigation without allowing URL input', () => {
    const f = fixture();
    f.receive({ selected: 'ide', previews: [frontendTab()], status: 'available', error: null });
    const event = press(f.get('ide-tab'), 'ArrowRight');
    expect(event.defaultPrevented).toBe(true);
    expect(f.command).toHaveBeenCalledWith('preview', 'preview:web');
    expect(document.activeElement).toBe(f.tabs()[0]);
    f.closes()[0]?.dispatchEvent(new Event('click'));
    expect(f.command).toHaveBeenCalledWith('close', 'preview:web');
    f.dispose();
  });

  it('shows the api tab only when available and reaches it with the keyboard', () => {
    const f = fixture();
    f.receive({ selected: 'ide', status: 'available', error: null });
    expect(f.get('api-tab').hidden).toBe(true);
    f.receive({ selected: 'ide', apiAvailable: true, status: 'available', error: null });
    expect(f.get('api-tab').hidden).toBe(false);
    expect(f.get('api-tab').setAttribute).toHaveBeenCalledWith('aria-selected', 'false');
    f.get('api-tab').dispatchEvent(new Event('click'));
    expect(f.command).toHaveBeenCalledWith('api');
    f.receive({ selected: 'api', apiAvailable: true, status: 'available', error: null });
    expect(f.get('api-panel').hidden).toBe(false);
    expect(f.get('content-panel').setAttribute).toHaveBeenCalledWith('aria-labelledby', 'api-tab');
    press(f.get('ide-tab'), 'ArrowRight');
    expect(f.command).toHaveBeenLastCalledWith('api');
    expect(f.get('api-tab').focus).toHaveBeenCalled();
    f.dispose();
  });
  it('renders one tab per preview after IDE and API, in snapshot order', () => {
    const f = fixture();
    f.receive({
      selected: 'ide',
      apiAvailable: true,
      previews: [frontendTab(), backendTab('api', 0), backendTab('java-backend', 1)],
      status: 'available',
      error: null,
    });
    expect(f.tabs().map((tab) => tab.textContent)).toEqual([
      'Vista previa · web',
      'api · Swagger',
      'java-backend · Swagger',
    ]);
    expect(f.tabs().map((tab) => tab.id)).toEqual([
      'preview-tab-0',
      'preview-tab-1',
      'preview-tab-2',
    ]);
    expect([...f.previewTabs.children].map((item) => item.getAttribute('role'))).toEqual([
      'presentation',
      'presentation',
      'presentation',
    ]);
    expect(f.closes()).toHaveLength(3);
    expect(f.closes().every((close) => close.getAttribute('tabindex') === '-1')).toBe(true);
    expect(f.tabs().every((tab) => tab.getAttribute('aria-controls') === 'content-panel')).toBe(
      true,
    );
    f.dispose();
  });
  it.each([
    ['es', 'Vista previa'],
    ['en', 'Preview'],
    ['pt', 'Visualização'],
  ] as const)('labels a backend tab with its component and Swagger in %s', (locale, page) => {
    const f = fixture();
    f.receive({
      selected: 'ide',
      locale,
      previews: [backendTab('api', 0, 'available', true), backendTab('web', 1, 'available', false)],
      status: 'available',
      error: null,
    });
    expect(f.tabs().map((tab) => tab.textContent)).toEqual(['api · Swagger', `web · ${page}`]);
    f.dispose();
  });
  it.each([
    [
      'es',
      ['Vista previa · web', 'Vista previa · angular-frontend'],
      [
        'Cerrar la vista de web y detener su frontend',
        'Cerrar la vista de angular-frontend y detener su frontend',
      ],
    ],
    [
      'en',
      ['Preview · web', 'Preview · angular-frontend'],
      [
        'Close the preview of web and stop its frontend',
        'Close the preview of angular-frontend and stop its frontend',
      ],
    ],
    [
      'pt',
      ['Visualização · web', 'Visualização · angular-frontend'],
      [
        'Fechar a visualização de web e parar o frontend dele',
        'Fechar a visualização de angular-frontend e parar o frontend dele',
      ],
    ],
  ] as const)(
    'names the component on each frontend tab and its close control in %s',
    (locale, labels, closes) => {
      const f = fixture();
      f.receive({
        selected: 'ide',
        locale,
        previews: [
          frontendTab('available', 'web', 0),
          frontendTab('available', 'angular-frontend', 1),
        ],
        status: 'available',
        error: null,
      });
      expect(f.tabs().map((tab) => tab.textContent)).toEqual(labels);
      expect(f.closes().map((close) => close.getAttribute('aria-label'))).toEqual(closes);
      f.dispose();
    },
  );
  it('writes a frontend alias as text, never as markup', () => {
    const f = fixture();
    const alias = '<img src=x onerror=alert(1)>';
    f.receive({
      selected: 'ide',
      previews: [frontendTab('available', alias)],
      status: 'available',
      error: null,
    });
    expect(f.previewTabs.querySelector('img')).toBeNull();
    expect(f.tabs()[0]?.textContent).toBe(`Vista previa · ${alias}`);
    expect(f.closes()[0]?.getAttribute('aria-label')).toBe(
      `Cerrar la vista de ${alias} y detener su frontend`,
    );
    f.dispose();
  });
  it('writes an alias as text, never as markup', () => {
    const f = fixture();
    const alias = '<img src=x onerror=alert(1)>';
    f.receive({
      selected: 'ide',
      previews: [backendTab(alias, 0)],
      status: 'available',
      error: null,
    });
    expect(f.previewTabs.querySelector('img')).toBeNull();
    expect(f.tabs()[0]?.textContent).toBe(`${alias} · Swagger`);
    expect(f.tabs()[0]?.title).toBe(`${alias} · Swagger`);
    f.dispose();
  });
  it('keeps a single tabbable tab and wraps arrows, Home and End across every visible tab', () => {
    const f = fixture();
    f.receive({
      selected: 'api',
      apiAvailable: true,
      previews: [frontendTab(), backendTab('api', 0)],
      status: 'available',
      error: null,
    });
    const all = [f.get('ide-tab'), f.get('api-tab'), ...f.tabs()];
    expect(all.filter((tab) => tab.tabIndex === 0)).toEqual([f.get('api-tab')]);
    press(f.tabs()[1] as HTMLElement, 'ArrowRight');
    expect(f.command).toHaveBeenLastCalledWith('ide');
    expect(f.get('ide-tab').focus).toHaveBeenCalled();
    press(f.get('ide-tab'), 'ArrowLeft');
    expect(f.command).toHaveBeenLastCalledWith('preview', 'preview:api');
    expect(document.activeElement).toBe(f.tabs()[1]);
    press(f.tabs()[1] as HTMLElement, 'Home');
    expect(f.command).toHaveBeenLastCalledWith('ide');
    press(f.get('ide-tab'), 'End');
    expect(f.command).toHaveBeenLastCalledWith('preview', 'preview:api');
    f.dispose();
  });
  it('closes a tab from its close button and from Delete, sending its id', () => {
    const f = fixture();
    f.receive({
      selected: 'ide',
      previews: [frontendTab(), backendTab('java-backend', 0)],
      status: 'available',
      error: null,
    });
    f.closes()[1]?.dispatchEvent(new Event('click'));
    expect(f.command).toHaveBeenLastCalledWith('close', 'preview:java-backend');
    press(f.tabs()[0] as HTMLElement, 'Delete');
    expect(f.command).toHaveBeenLastCalledWith('close', 'preview:web');
    f.dispose();
  });
  it('reloads the selected preview by id and disables reload unless it is available', () => {
    const f = fixture();
    const base = { error: null, status: 'available' } as const;
    f.receive({ ...base, selected: 'ide' });
    expect(f.get('reload').hidden).toBe(true);
    f.receive({
      ...base,
      selected: 'preview:api',
      previews: [frontendTab(), backendTab('api', 0)],
    });
    expect(f.get('reload').hidden).toBe(false);
    expect(f.get('reload').disabled).toBe(false);
    f.get('reload').dispatchEvent(new Event('click'));
    expect(f.command).toHaveBeenLastCalledWith('reload', 'preview:api');
    f.receive({
      ...base,
      selected: 'preview:api',
      previews: [frontendTab(), backendTab('api', 0, 'starting')],
    });
    expect(f.get('reload').disabled).toBe(true);
    f.receive({ ...base, selected: 'ide', previews: [frontendTab(), backendTab('api', 0)] });
    expect(f.get('reload').disabled).toBe(true);
    f.dispose();
  });
  it('moves focus to the selected tab when the focused tab is removed', () => {
    const f = fixture();
    const base = { error: null, status: 'available' } as const;
    f.receive({
      ...base,
      selected: 'preview:api',
      previews: [frontendTab(), backendTab('api', 0), backendTab('java-backend', 1)],
    });
    f.tabs()[1]?.focus();
    expect(document.activeElement).toBe(f.tabs()[1]);
    f.receive({
      ...base,
      selected: 'preview:web',
      previews: [frontendTab(), backendTab('java-backend', 1)],
    });
    expect(f.tabs()).toHaveLength(2);
    expect(document.activeElement).toBe(f.tabs()[0]);
    f.dispose();
  });
  it('keeps the DOM node of a tab across snapshots', () => {
    const f = fixture();
    const base = { error: null, status: 'available', selected: 'ide' } as const;
    f.receive({ ...base, previews: [frontendTab(), backendTab('api', 0)] });
    const [first, second] = f.tabs();
    f.receive({
      ...base,
      previews: [frontendTab(), backendTab('api', 0, 'error'), backendTab('java-backend', 1)],
    });
    expect(f.tabs()[0]).toBe(first);
    expect(f.tabs()[1]).toBe(second);
    expect(f.tabs()).toHaveLength(3);
    f.dispose();
  });
  it('points the panel at the selected tab', () => {
    const f = fixture();
    const base = { error: null, status: 'available' } as const;
    const previews = [frontendTab(), backendTab('api', 0), backendTab('java-backend', 1)];
    f.receive({ ...base, selected: 'preview:java-backend', previews });
    expect(f.get('content-panel').setAttribute).toHaveBeenLastCalledWith(
      'aria-labelledby',
      'preview-tab-2',
    );
    expect(f.tabs().map((tab) => tab.getAttribute('aria-selected'))).toEqual([
      'false',
      'false',
      'true',
    ]);
    f.receive({ ...base, selected: 'ide', previews });
    expect(f.get('content-panel').setAttribute).toHaveBeenLastCalledWith(
      'aria-labelledby',
      'ide-tab',
    );
    f.dispose();
  });
  it('says a backend close keeps the server running and a frontend close stops the frontend', () => {
    const f = fixture();
    f.receive({
      selected: 'ide',
      previews: [frontendTab(), backendTab('api', 0)],
      status: 'available',
      error: null,
    });
    expect(f.closes().map((close) => close.getAttribute('aria-label'))).toEqual([
      'Cerrar la vista de web y detener su frontend',
      'Cerrar la vista de api. El servidor sigue en ejecución.',
    ]);
    f.dispose();
  });
  it('shows the state of a tab that is starting or failed in its accessible name', () => {
    const f = fixture();
    f.receive({
      selected: 'ide',
      previews: [
        backendTab('api', 0, 'starting'),
        backendTab('java-backend', 1, 'error'),
        backendTab('web', 2, 'available'),
      ],
      status: 'starting',
      error: null,
    });
    expect(f.tabs().map((tab) => tab.getAttribute('aria-label'))).toEqual([
      'api · Swagger, iniciando',
      'java-backend · Swagger, con error',
      null,
    ]);
    f.dispose();
  });
  it('resizes tools by pointer and keyboard while exposing separator geometry', () => {
    const originalRequest = globalThis.requestAnimationFrame;
    const originalCancel = globalThis.cancelAnimationFrame;
    globalThis.requestAnimationFrame = (callback) => {
      callback(0);
      return 1;
    };
    globalThis.cancelAnimationFrame = vi.fn();
    try {
      const f = fixture();
      f.receive({
        selected: 'preview:web',
        previews: [frontendTab()],
        status: 'available',
        error: null,
        tools: { visible: true, width: 480, min: 240, max: 752, dividerX: 712, top: 48 },
      });
      const divider = f.get('tools-divider');
      expect(divider.hidden).toBe(false);
      expect(divider.style).toMatchObject({ left: '712px', top: '48px' });
      expect(divider.setAttribute).toHaveBeenCalledWith('aria-valuenow', '480');

      const down = new Event('pointerdown', { cancelable: true });
      Object.assign(down, { pointerId: 7, clientX: 712, button: 0 });
      divider.dispatchEvent(down);
      const move = new Event('pointermove', { cancelable: true });
      Object.assign(move, { pointerId: 7, clientX: 612 });
      divider.dispatchEvent(move);
      expect(f.resizeTools).toHaveBeenCalledWith(580);
      const up = new Event('pointerup');
      Object.assign(up, { pointerId: 7, clientX: 612 });
      divider.dispatchEvent(up);
      expect(divider.releasePointerCapture).toHaveBeenCalledWith(7);

      const left = new Event('keydown', { cancelable: true });
      Object.assign(left, { key: 'ArrowLeft' });
      divider.dispatchEvent(left);
      expect(f.resizeTools).toHaveBeenCalledWith(496);
      const home = new Event('keydown', { cancelable: true });
      Object.assign(home, { key: 'Home' });
      divider.dispatchEvent(home);
      expect(f.resizeTools).toHaveBeenCalledWith(240);
      f.dispose();
    } finally {
      globalThis.requestAnimationFrame = originalRequest;
      globalThis.cancelAnimationFrame = originalCancel;
    }
  });
});

describe('editor shell countdown', () => {
  const idle = { selected: 'ide', status: 'idle', error: null } as const;

  it('shows the time left the snapshot carries and hides it without a deadline', () => {
    const f = fixture();
    f.receive({ ...idle, remainingMs: 90 * 60_000 });
    expect(f.get('attempt-countdown').hidden).toBe(false);
    expect(f.get('attempt-countdown-label').textContent).toBe('Tiempo restante');
    expect(f.get('attempt-countdown-time').textContent).toBe('1:30:00');
    expect(f.get('deadline-warning').hidden).toBe(true);

    f.receive({ ...idle, remainingMs: 4 * 60_000 });
    expect(f.get('deadline-warning').hidden).toBe(false);
    expect(f.get('deadline-warning-text').textContent).toBe(
      'Quedan 5 minutos. Hacé commit de tus cambios.',
    );

    f.receive(idle);
    expect(f.get('attempt-countdown').hidden).toBe(true);
    expect(f.get('deadline-warning').hidden).toBe(true);
    f.dispose();
  });

  it('asks the main process to keep the countdown hidden or shown', () => {
    const f = fixture();
    f.receive({ ...idle, remainingMs: 90 * 60_000 });
    f.get('attempt-countdown-toggle').dispatchEvent(new Event('click'));
    expect(f.command).toHaveBeenLastCalledWith('hide-countdown');
    expect(f.get('attempt-countdown-time').hidden).toBe(true);

    f.receive({ ...idle, remainingMs: 90 * 60_000, countdownHidden: true });
    f.get('attempt-countdown-toggle').dispatchEvent(new Event('click'));
    expect(f.command).toHaveBeenLastCalledWith('show-countdown');
    expect(f.get('attempt-countdown-time').hidden).toBe(false);
    f.dispose();
  });
});

describe('editor shell deadline submission', () => {
  const idle = { selected: 'ide', status: 'idle', error: null } as const;

  it('shows the lock notice in place of the countdown and hides reload controls while sealing', () => {
    const f = fixture();
    f.receive({
      ...idle,
      previews: [frontendTab()],
      remainingMs: 0,
      languagePending: true,
      deadlineSubmit: { phase: 'sealing', locked: true },
    });
    const notice = f.get('deadline-submit-notice');
    expect(notice.hidden).toBe(false);
    expect((notice.dataset as Record<string, string>)['tone']).toBe('info');
    expect(f.get('deadline-submit-status').textContent).toContain('Se acabó el tiempo');
    expect(f.get('deadline-submit-notice-text').textContent).toContain(
      'Se acabó el tiempo. Estamos guardando y enviando tus cambios.',
    );
    // The ordinary clock and the automatic submission are different states: only one is shown.
    expect(f.get('attempt-countdown').hidden).toBe(true);
    expect(f.get('reload').hidden).toBe(true);
    expect(f.get('language-notice').hidden).toBe(true);
    f.dispose();
  });

  it('shows a confirmed receipt as such and lets the student exit', () => {
    const f = fixture();
    f.receive({
      ...idle,
      previews: [frontendTab()],
      deadlineSubmit: {
        phase: 'verified',
        locked: true,
        delivery: 'snapshot',
        submittedSha: 'abcdef1234567890',
      },
    });
    expect(f.get('deadline-submit-notice').hidden).toBe(false);
    expect((f.get('deadline-submit-notice').dataset as Record<string, string>)['tone']).toBe('ok');
    expect(f.get('deadline-submit-notice-text').textContent).toContain('Entrega confirmada');
    expect(f.get('deadline-submit-notice-text').textContent).toContain('abcdef1');
    expect(f.get('reload').hidden).toBe(false);
    f.dispose();
  });

  it('does not claim a delivery it cannot confirm, and retires the notice when idle', () => {
    const f = fixture();
    f.receive({ ...idle, deadlineSubmit: { phase: 'failed', locked: true } });
    const notice = f.get('deadline-submit-notice');
    expect((notice.dataset as Record<string, string>)['tone']).toBe('bad');
    expect(f.get('deadline-submit-alert').textContent).toContain('No pudimos confirmar');
    expect(f.get('deadline-submit-notice-text').textContent).not.toContain('Recibimos tu entrega');

    f.receive({ ...idle, deadlineSubmit: { phase: 'idle', locked: false } });
    expect(notice.hidden).toBe(true);
    expect(f.get('deadline-submit-notice-text').textContent).toBe('');
    f.dispose();
  });
});

describe('editor shell language', () => {
  afterEach(() => {
    setLocale('es');
  });
  const idle: Snapshot = {
    selected: 'ide',
    previews: [frontendTab()],
    status: 'available',
    error: null,
  };

  it.each([
    ['es', 'Vista previa', 'Disponible', 'Vistas del editor'],
    ['en', 'Preview', 'Available', 'Editor views'],
    ['pt', 'Visualização', 'Disponível', 'Visualizações do editor'],
  ] as const)('words its labels in %s', (locale, preview, status, views) => {
    const f = fixture();
    f.receive({ ...idle, locale });
    expect(f.tabs()[0]?.textContent).toBe(`${preview} · web`);
    expect(f.get('status').textContent).toBe(status);
    expect(f.get('view-tabs').setAttribute).toHaveBeenCalledWith('aria-label', views);
  });

  it('offers a reload only while the IDE language change is pending', () => {
    const f = fixture();
    f.receive({ ...idle, locale: 'en' });
    expect(f.get('language-notice').hidden).toBe(true);

    f.receive({ ...idle, locale: 'en', languagePending: true });
    expect(f.get('language-notice').hidden).toBe(false);
    expect(f.get('language-notice-text').textContent).toBe(
      'The editor language changed. Reload the editor to see it.',
    );
    expect(f.get('language-reload').textContent).toBe('Reload the editor');
  });

  it('asks the main process to reload the editor page when the notice button is pressed', () => {
    const f = fixture();
    f.receive({ ...idle, languagePending: true });
    f.get('language-reload').dispatchEvent(new Event('click'));
    expect(f.command).toHaveBeenCalledWith('reload-ide');
  });
});

describe('editor shell SQL mode', () => {
  const idle = { selected: 'ide', status: 'idle', error: null } as const;

  it('hides the IDE/preview tabs, shows the SQL host and mounts the workbench once', () => {
    const mount = vi.fn(() => Promise.resolve(true));
    sqlMount.createSqlMount.mockReturnValue(mount);
    const bridge = {} as SqlBridge;
    const f = fixture(bridge);
    f.receive({ ...idle, sqlMode: true });
    expect(f.get('editor-chrome').hidden).toBe(true);
    expect(f.get('screen-sql').hidden).toBe(false);
    expect(sqlMount.createSqlMount).toHaveBeenCalledWith(
      bridge,
      { flow: f.get('editor-chrome'), host: f.get('screen-sql') },
      expect.anything(),
    );
    expect(mount).toHaveBeenCalledOnce();
    // Un nuevo estado no vuelve a montar: la pantalla SQL no parpadea ni se reemplaza.
    f.receive({ ...idle, status: 'starting', sqlMode: true });
    expect(sqlMount.createSqlMount).toHaveBeenCalledTimes(1);
    expect(mount).toHaveBeenCalledOnce();
    expect(f.get('editor-chrome').hidden).toBe(true);
    f.dispose();
  });

  it.each([
    ['the mount does not take the screen', () => vi.fn(() => Promise.resolve(false))],
    ['the mount fails', () => vi.fn(() => Promise.reject(new Error('boom')))],
  ])('shows the chrome and an error when %s, never an empty window', async (_name, make) => {
    sqlMount.createSqlMount.mockReturnValue(make());
    const f = fixture({} as SqlBridge);
    f.receive({ ...idle, sqlMode: true });
    await Promise.resolve();
    await Promise.resolve();
    expect(f.get('editor-chrome').hidden).toBe(false);
    expect(f.get('screen-sql').hidden).toBe(true);
    expect(f.get('error').hidden).toBe(false);
    expect(f.get('error').textContent).toContain('vista SQL');
    f.dispose();
  });

  it('shows the chrome and an error when the preload gave no SQL bridge', () => {
    const f = fixture(undefined);
    f.receive({ ...idle, sqlMode: true });
    expect(sqlMount.createSqlMount).not.toHaveBeenCalled();
    expect(f.get('editor-chrome').hidden).toBe(false);
    expect(f.get('screen-sql').hidden).toBe(true);
    expect(f.get('error').hidden).toBe(false);
    f.dispose();
  });

  it('keeps the IDE tabs and never mounts SQL in a workspace session', () => {
    const mount = vi.fn(() => Promise.resolve(true));
    sqlMount.createSqlMount.mockReturnValue(mount);
    const f = fixture({} as SqlBridge);
    f.receive(idle);
    expect(f.get('editor-chrome').hidden).toBe(false);
    expect(f.get('screen-sql').hidden).toBe(true);
    expect(sqlMount.createSqlMount).not.toHaveBeenCalled();
    expect(mount).not.toHaveBeenCalled();
    f.dispose();
  });
});
