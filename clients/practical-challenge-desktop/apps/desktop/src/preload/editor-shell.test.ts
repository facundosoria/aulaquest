import { describe, expect, it, vi } from 'vitest';
import type { EditorShellApi, EditorShellApiClient } from './editor-shell';
const mocks = vi.hoisted(() => ({
  expose: vi.fn(),
  invoke: vi.fn(),
  on: vi.fn(),
  remove: vi.fn(),
}));
vi.mock('electron', () => ({
  contextBridge: { exposeInMainWorld: mocks.expose },
  ipcRenderer: { invoke: mocks.invoke, on: mocks.on, removeListener: mocks.remove },
}));
describe('editor shell preload', () => {
  it('exposes commands, snapshot, subscription and a SQL bridge, with removable listeners', async () => {
    await import('./editor-shell');
    const api = mocks.expose.mock.calls[0]?.[1] as EditorShellApi;
    expect(Object.keys(api).sort()).toEqual(['command', 'read', 'resizeTools', 'subscribe']);
    await api.command('reload');
    expect(mocks.invoke).toHaveBeenCalledWith('editor-shell:command', 'reload');
    await api.read();
    expect(mocks.invoke).toHaveBeenCalledWith('editor-shell:read');
    await api.resizeTools(640);
    expect(mocks.invoke).toHaveBeenCalledWith('editor-shell:resize-tools', 640);
    const listener = vi.fn();
    const unsubscribe = api.subscribe(listener);
    const receive = mocks.on.mock.calls[0]?.[1] as (event: unknown, state: unknown) => void;
    receive({ privileged: true }, { status: 'starting' });
    expect(listener).toHaveBeenCalledWith({ status: 'starting' });
    unsubscribe();
    expect(mocks.remove).toHaveBeenCalledWith('editor-shell:state', receive);

    // La vista SQL corre en esta ventana: el preload expone solo el puente SQL, no todo `tpi`.
    const exposed = mocks.expose.mock.calls.find((call) => call[0] === 'sql');
    expect(exposed).toBeDefined();
    const sql = exposed?.[1] as {
      target(): Promise<unknown>;
      run(text: string): Promise<unknown>;
      environmentStatus(): Promise<unknown>;
    };
    await sql.target();
    expect(mocks.invoke).toHaveBeenCalledWith('sql:target');
    await sql.run('SELECT 1');
    expect(mocks.invoke).toHaveBeenCalledWith('sql:run', 'SELECT 1');
    await sql.environmentStatus();
    expect(mocks.invoke).toHaveBeenCalledWith('sql:env-status');
  });

  it('forwards the command id only when it is given', async () => {
    vi.resetModules();
    mocks.invoke.mockClear();
    await import('./editor-shell');
    const api = mocks.expose.mock.calls.find((call) => call[0] === 'editorShell')?.[1] as
      EditorShellApi | undefined;
    expect(api).toBeDefined();
    if (api === undefined) return;
    await api.command('reload', 'backend-1');
    expect(mocks.invoke).toHaveBeenCalledWith('editor-shell:command', 'reload', 'backend-1');
  });

  it('exposes the narrow API client channels without leaking a privileged transport', async () => {
    // El módulo puede estar cacheado (y los mocks limpiados entre tests): se reejecuta a propósito.
    vi.resetModules();
    await import('./editor-shell');
    const client = mocks.expose.mock.calls.find((call) => call[0] === 'editorShellApi')?.[1] as
      EditorShellApiClient | undefined;
    expect(client).toBeDefined();
    if (client === undefined) return;
    const request = { method: 'GET' as const, path: '/x', query: [], headers: [], body: '' };
    await client.apiStatus();
    expect(mocks.invoke).toHaveBeenCalledWith('api:status');
    await client.apiEndpoints();
    expect(mocks.invoke).toHaveBeenCalledWith('api:endpoints');
    await client.apiSend(request);
    expect(mocks.invoke).toHaveBeenCalledWith('api:send', request);
    await client.apiCancel();
    expect(mocks.invoke).toHaveBeenCalledWith('api:cancel');
    const listener = vi.fn();
    const unsubscribe = client.onApiState(listener);
    const receive = mocks.on.mock.calls.find((call) => call[0] === 'api:state')?.[1] as
      ((event: unknown, state: unknown) => void) | undefined;
    expect(receive).toBeDefined();
    receive?.({}, { status: { state: 'ready' } });
    expect(listener).toHaveBeenCalledWith({ status: { state: 'ready' } });
    unsubscribe();
    expect(mocks.remove).toHaveBeenCalledWith('api:state', receive);
  });
});
