import { afterEach, describe, expect, it, vi } from 'vitest';
import type { TpiApi } from '../shared/ipc';

const { expose, invoke, on, removeListener } = vi.hoisted(() => ({
  expose: vi.fn<(name: string, api: TpiApi) => void>(),
  invoke: vi.fn<(channel: string, ...args: unknown[]) => Promise<unknown>>(),
  on: vi.fn<(channel: string, listener: (_event: unknown, payload: unknown) => void) => void>(),
  removeListener:
    vi.fn<(channel: string, listener: (_event: unknown, payload: unknown) => void) => void>(),
}));
vi.mock('electron', () => ({
  contextBridge: { exposeInMainWorld: expose },
  ipcRenderer: { invoke, on, removeListener },
}));

describe('preload appearance bootstrap', () => {
  afterEach(() => {
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
    vi.clearAllMocks();
    vi.resetModules();
  });

  it('exposes working IPC before the document root exists and seeds the root when parsed', async () => {
    vi.spyOn(process, 'argv', 'get').mockReturnValue(['--tpi-appearance=light:arcade:neon:10b981']);
    const doc: { documentElement: { dataset: Record<string, string> } | null } = {
      documentElement: null,
    };
    let notify = (): void => {};
    const disconnect = vi.fn();
    const observe = vi.fn();
    vi.stubGlobal('document', doc);
    vi.stubGlobal(
      'MutationObserver',
      class {
        constructor(callback: () => void) {
          notify = callback;
        }
        observe = observe;
        disconnect = disconnect;
      },
    );
    await import('./index');
    expect(expose).toHaveBeenCalledWith('tpi', expect.any(Object));
    const api = expose.mock.calls[0]?.[1] as TpiApi;
    expect(api.app.initialAppearance).toBe('light:arcade:neon:10b981');
    invoke.mockResolvedValue({ appearance: 'light:arcade:neon:10b981' });
    await expect(api.app.info()).resolves.toEqual({ appearance: 'light:arcade:neon:10b981' });
    expect(invoke).toHaveBeenCalled();
    expect(observe).toHaveBeenCalledWith(doc, { childList: true });
    notify();
    expect(disconnect).not.toHaveBeenCalled();
    doc.documentElement = { dataset: {} };
    notify();
    expect(doc.documentElement.dataset).toEqual({
      theme: 'light',
      appearance: 'arcade',
      palette: 'neon',
    });
    expect(disconnect).toHaveBeenCalledOnce();
  }, 15_000);

  it('applies attributes immediately when the root already exists', async () => {
    vi.spyOn(process, 'argv', 'get').mockReturnValue([
      '--tpi-appearance=dark:sober:electric:default',
    ]);
    const root = { dataset: {} };
    vi.stubGlobal('document', { documentElement: root });
    await import('./index');
    expect(root.dataset).toEqual({ theme: 'dark', appearance: 'sober', palette: 'electric' });
    expect(expose).toHaveBeenCalledOnce();
  });

  it.each([{ argv: [] }, { argv: ['--tpi-appearance=invalid'] }])(
    'keeps IPC without a valid snapshot ($argv)',
    async ({ argv }) => {
      vi.spyOn(process, 'argv', 'get').mockReturnValue(argv);
      vi.stubGlobal('document', { documentElement: null });
      await import('./index');
      expect(expose).toHaveBeenCalledOnce();
      expect(expose.mock.calls[0]?.[1].app.initialAppearance).toBeUndefined();
    },
  );

  it('exposes workbench.tutor and onTutor over the dedicated channels and allows unsubscribing', async () => {
    vi.stubGlobal('document', { documentElement: null });
    await import('./index');
    const api = expose.mock.calls[0]?.[1];
    expect(api).toBeDefined();
    if (!api) return;

    invoke.mockResolvedValue({ status: 'completed', messages: [], retryOnly: false });
    const cmd = { action: 'send', message: 'Hello tutor' } as const;
    const result = await api.workbench.tutor(cmd);
    expect(invoke).toHaveBeenCalledWith('workbench:tutor', cmd);
    expect(result).toEqual({ status: 'completed', messages: [], retryOnly: false });

    const listener = vi.fn();
    const unsubscribe = api.workbench.onTutor(listener);
    expect(on).toHaveBeenCalledWith('workbench:tutor-changed', expect.any(Function));
    const registeredHandler = on.mock.calls.find(
      (call) => call[0] === 'workbench:tutor-changed',
    )?.[1];
    expect(registeredHandler).toBeDefined();

    const view = { status: 'waiting', messages: [], retryOnly: false } as const;
    registeredHandler?.({}, view);
    expect(listener).toHaveBeenCalledWith(view);

    unsubscribe();
    expect(removeListener).toHaveBeenCalledWith('workbench:tutor-changed', registeredHandler);
  });

  it('exposes workbench.terminal exec, cancel, and onOutput over dedicated channels and allows unsubscribing', async () => {
    vi.stubGlobal('document', { documentElement: null });
    await import('./index');
    const api = expose.mock.calls[0]?.[1];
    expect(api).toBeDefined();
    if (!api) return;

    invoke.mockResolvedValue({ ok: true });
    await api.workbench.terminal.exec('ls');
    expect(invoke).toHaveBeenCalledWith('workbench:terminal-exec', { line: 'ls' });

    invoke.mockResolvedValue({ ok: true });
    await api.workbench.terminal.cancel('exec-1');
    expect(invoke).toHaveBeenCalledWith('workbench:terminal-cancel', { execId: 'exec-1' });

    const listener = vi.fn();
    const unsubscribe = api.workbench.terminal.onOutput(listener);
    expect(on).toHaveBeenCalledWith('workbench:output', expect.any(Function));
    const registeredHandler = on.mock.calls.find((call) => call[0] === 'workbench:output')?.[1];
    expect(registeredHandler).toBeDefined();

    const outputPayload = { t: 'exec-output', execId: 'exec-1', stream: 'stdout', data: 'hello\n' };
    registeredHandler?.({}, outputPayload);
    expect(listener).toHaveBeenCalledWith(outputPayload);

    unsubscribe();
    expect(removeListener).toHaveBeenCalledWith('workbench:output', registeredHandler);
  });

  it('exposes workbench.push over the dedicated channel', async () => {
    vi.stubGlobal('document', { documentElement: null });
    await import('./index');
    const api = expose.mock.calls[0]?.[1];
    expect(api).toBeDefined();
    if (!api) return;

    invoke.mockResolvedValue(true);
    const res = await api.workbench.push();
    expect(res).toBe(true);
    expect(invoke).toHaveBeenCalledWith('workbench:push');
  });
});
