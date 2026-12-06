// @vitest-environment jsdom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { SqlEnvironmentState } from '../main/adapters/sql-environment';
import {
  createEnvironmentBanner,
  presentEnvironment,
  type EnvironmentApi,
} from './sql-environment-banner';

function fakeApi(first: SqlEnvironmentState, ...next: SqlEnvironmentState[]) {
  const queue = [...next];
  const current = (): SqlEnvironmentState => queue.shift() ?? first;
  const api = {
    status: vi.fn(() => Promise.resolve(queue.length > 0 ? current() : first)),
    prepare: vi.fn(() => Promise.resolve(current())),
    cancel: vi.fn(() =>
      Promise.resolve<SqlEnvironmentState>({
        kind: 'image-missing',
        canPrepare: true,
        source: 'registry',
      }),
    ),
  } satisfies EnvironmentApi;
  return api;
}

const flush = async (): Promise<void> => {
  for (let i = 0; i < 6; i += 1) await Promise.resolve();
};
const buttons = (banner: { element: HTMLElement }): string[] =>
  [...banner.element.querySelectorAll('button')].map((b) => b.textContent);

beforeEach(() => {
  vi.useFakeTimers();
});
afterEach(() => {
  vi.useRealTimers();
});

describe('SQL environment banner', () => {
  it('says each state in its own words, with the action that fits', () => {
    const cases: [SqlEnvironmentState, string, string | undefined][] = [
      [{ kind: 'ready' }, 'Entorno SQL local listo', undefined],
      [{ kind: 'docker-missing' }, 'Docker no está disponible', 'Reintentar'],
      [
        { kind: 'image-missing', canPrepare: true, source: 'registry' },
        'Falta preparar',
        'Preparar entorno SQL',
      ],
      [
        { kind: 'image-missing', canPrepare: false, source: 'not published' },
        'no está incluida',
        undefined,
      ],
      [
        { kind: 'preparing', step: 'Descargando capas (1/2)', progress: 0.5 },
        'Preparando',
        undefined,
      ],
      [{ kind: 'engine-mismatch' }, 'otra versión del motor', 'Actualizar entorno SQL'],
      [{ kind: 'docker-error', detail: 'permission denied' }, 'No se pudo revisar', 'Reintentar'],
      [{ kind: 'failed', reason: 'no-space', detail: '' }, 'No se pudo preparar', 'Reintentar'],
      [{ kind: 'failed', reason: 'not-published', detail: 'x' }, 'No se pudo preparar', undefined],
    ];
    cases.forEach(([state, title, action]) => {
      const shown = presentEnvironment(state);
      expect(shown.title).toContain(title);
      expect(shown.action).toBe(action);
    });
  });

  it('tells a full disk apart from a failed download and never hides the way out', () => {
    expect(presentEnvironment({ kind: 'failed', reason: 'no-space', detail: '' }).text).toContain(
      'espacio en disco',
    );
    // Las consultas ya no tienen «Verificar en el servidor»: el aviso dice la causa y no nombra ese botón.
    expect(presentEnvironment({ kind: 'docker-missing' }).text).toContain('Docker Desktop');
    expect(presentEnvironment({ kind: 'engine-mismatch' }).text).not.toContain(
      'Verificar en el servidor',
    );
  });

  it('does not offer to prepare an image this build cannot prepare; it offers the server instead', async () => {
    const onVerify = vi.fn();
    const banner = createEnvironmentBanner(
      fakeApi({ kind: 'image-missing', canPrepare: false, source: 'not published' }),
      () => undefined,
      onVerify,
    );
    await banner.refresh();

    const labels = buttons(banner);
    expect(labels).toEqual(['Verificar en el servidor']);
    expect(labels).not.toContain('Preparar entorno SQL');
    expect(banner.element.textContent).toContain('no está incluida');
    banner.element.querySelector('button')?.click();
    expect(onVerify).toHaveBeenCalledTimes(1);
    banner.dispose();
  });

  it('shows the state once it has measured it, and is not a live region', async () => {
    const banner = createEnvironmentBanner(fakeApi({ kind: 'docker-missing' }), () => undefined);

    await banner.refresh();

    expect(banner.element.textContent).toContain('Docker no está disponible');
    expect(banner.element.querySelector('[role="status"], [aria-live]')).toBeNull();
    expect(banner.element.dataset['state']).toBe('docker-missing');
  });

  it('prepares on demand, follows the progress and announces when it is ready', async () => {
    const api = fakeApi(
      { kind: 'image-missing', canPrepare: true, source: 'registry' },
      { kind: 'preparing', step: 'Descargando capas (1/4)', progress: 0.25 },
    );
    api.status.mockResolvedValueOnce({
      kind: 'image-missing',
      canPrepare: true,
      source: 'registry',
    });
    const announce = vi.fn();
    const banner = createEnvironmentBanner(api, announce);
    await banner.refresh();

    banner.element.querySelector('button')?.click();
    await flush();
    expect(api.prepare).toHaveBeenCalledTimes(1);
    expect(banner.element.textContent).toContain('Descargando capas (1/4)');
    expect(banner.element.querySelector('progress')?.value).toBe(0.25);
    expect(buttons(banner)).toEqual(['Cancelar']);

    api.status.mockResolvedValue({ kind: 'ready' });
    await vi.advanceTimersByTimeAsync(1_100);
    expect(banner.element.dataset['state']).toBe('ready');
    const said = announce.mock.calls.map(([text]) => (text as () => string)());
    expect(said).toContain('Entorno SQL local listo.');
    banner.dispose();
  });

  it('cancels a download in progress and stops polling', async () => {
    const api = fakeApi({ kind: 'preparing', step: 'Descargando', progress: 0.1 });
    const banner = createEnvironmentBanner(api, () => undefined);
    await banner.refresh();

    banner.element.querySelector('button')?.click();
    await flush();

    expect(api.cancel).toHaveBeenCalledTimes(1);
    expect(banner.element.dataset['state']).toBe('image-missing');
    const calls = api.status.mock.calls.length;
    await vi.advanceTimersByTimeAsync(3_000);
    expect(api.status.mock.calls.length).toBe(calls);
  });

  it('retries after a failure by preparing again', async () => {
    const api = fakeApi({ kind: 'failed', reason: 'download', detail: 'dial tcp' });
    api.prepare.mockResolvedValueOnce({ kind: 'preparing', step: 'Empezando' });
    const banner = createEnvironmentBanner(api, () => undefined);
    await banner.refresh();
    expect(banner.element.textContent).toContain('dial tcp');

    banner.element.querySelector('button')?.click();
    await flush();

    expect(api.prepare).toHaveBeenCalledTimes(1);
    expect(banner.element.dataset['state']).toBe('preparing');
    banner.dispose();
  });

  it('with Docker down, retry only measures again: it does not start a download', async () => {
    const api = fakeApi({ kind: 'docker-missing' });
    const banner = createEnvironmentBanner(api, () => undefined);
    await banner.refresh();
    api.status.mockResolvedValueOnce({ kind: 'ready' });

    banner.element.querySelector('button')?.click();
    await flush();

    expect(api.prepare).not.toHaveBeenCalled();
    expect(banner.element.dataset['state']).toBe('ready');
  });
});
