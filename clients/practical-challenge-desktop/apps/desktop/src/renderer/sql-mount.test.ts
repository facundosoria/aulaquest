// @vitest-environment jsdom
// El workbench se reusa tal cual en la ventana del editor: el montaje no depende de IDs de la ventana
// de tarjetas. Monaco no corre en Node, así que se reemplaza la pantalla por un doble.
import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { TpiApi } from '../shared/ipc';

const screen = vi.hoisted(() => ({ mount: vi.fn(), addEventListener: vi.fn() }));
vi.mock('./sql-exercise-screen', () => ({
  mountSqlExerciseScreen: (...args: unknown[]) => {
    screen.mount(...args);
    return Promise.resolve({
      hasUnsavedChanges: () => false,
      dispose: () => undefined,
      relabel: () => undefined,
    });
  },
}));

const { createSqlMount, toExerciseApi } = await import('./sql-mount');

const bridgeOf = (kind: 'sql' | 'workspace'): TpiApi['sql'] =>
  ({
    target: vi.fn(() => Promise.resolve({ kind })),
    view: vi.fn(),
    run: vi.fn(),
    verify: vi.fn(),
    cancel: vi.fn(),
    open: vi.fn(),
    edit: vi.fn(),
    save: vi.fn(),
    submit: vi.fn(),
    resolveConflict: vi.fn(),
    environmentStatus: vi.fn(),
    environmentPrepare: vi.fn(),
    environmentCancel: vi.fn(),
  }) as unknown as TpiApi['sql'];

const noWindow = { addEventListener: screen.addEventListener } as unknown as Window;

beforeEach(() => {
  screen.mount.mockClear();
  screen.addEventListener.mockClear();
});

describe('createSqlMount', () => {
  it('hides the given flow, shows the given host and mounts once, wherever it lives', async () => {
    const flow = document.createElement('div');
    const host = document.createElement('main');
    document.body.replaceChildren(flow, host);
    const mount = createSqlMount(bridgeOf('sql'), { flow, host }, noWindow);

    expect(await mount()).toBe(true);
    expect(flow.hidden).toBe(true);
    expect(host.hidden).toBe(false);
    expect(host.tabIndex).toBe(-1);
    expect(screen.mount).toHaveBeenCalledOnce();
    expect(screen.addEventListener).toHaveBeenCalledWith('beforeunload', expect.any(Function));

    // Idempotente: un segundo estado listo no vuelve a montar la pantalla.
    expect(await mount()).toBe(true);
    expect(screen.mount).toHaveBeenCalledOnce();
  });

  it('does not touch the DOM when the target is not SQL', async () => {
    const flow = document.createElement('div');
    const host = document.createElement('main');
    host.hidden = true;
    const mount = createSqlMount(bridgeOf('workspace'), { flow, host }, noWindow);

    expect(await mount()).toBe(false);
    expect(flow.hidden).toBe(false);
    expect(host.hidden).toBe(true);
    expect(screen.mount).not.toHaveBeenCalled();
  });
});

describe('toExerciseApi', () => {
  it('unwraps a successful result and rejects a failed one', async () => {
    const bridge = {
      ...bridgeOf('sql'),
      open: vi.fn(() => Promise.resolve({ ok: true as const, value: 'SELECT 1' })),
      view: vi.fn(() => Promise.resolve({ ok: false as const, status: 503 })),
    } as unknown as TpiApi['sql'];
    const api = toExerciseApi(bridge);

    await expect(api.open()).resolves.toBe('SELECT 1');
    await expect(api.view('')).rejects.toThrow('SQL call failed with status 503');
  });
});
