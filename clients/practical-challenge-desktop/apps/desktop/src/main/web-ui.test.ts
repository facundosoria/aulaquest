import { describe, expect, it, vi } from 'vitest';
import type { WebIpcBus } from './web-ipc-bus';
import type { ListeningWebServer, WebServer, WebServerDeps } from './web-server';
import { startWebUi, type WebUiDeps } from './web-ui';

const TOKEN = 'secret-token-0123456789';

function fakeBus(): WebIpcBus {
  return {
    handle: vi.fn(),
    broadcast: vi.fn(),
    invoke: vi.fn(),
    hasChannel: vi.fn(),
    subscribe: vi.fn(),
  };
}

function setup(overrides: Partial<WebUiDeps> = {}) {
  const close = vi.fn(() => Promise.resolve());
  const listening: ListeningWebServer = {
    port: 8080,
    address: '0.0.0.0',
    token: TOKEN,
    accessUrl: (publicPort) => `http://127.0.0.1:${String(publicPort ?? 8080)}/?t=${TOKEN}`,
    close,
  };
  const listen = vi.fn<WebServer['listen']>(() => Promise.resolve(listening));
  const created: WebServerDeps[] = [];
  const createServer = vi.fn((serverDeps: WebServerDeps): WebServer => {
    created.push(serverDeps);
    return { listen };
  });
  const writeLine = vi.fn<(line: string) => void>();
  const onError = vi.fn<(message: string) => void>();
  const bus = fakeBus();
  const ideLogin = vi.fn(() => Promise.resolve(undefined));
  const allowedChannels = new Set(['app:info']);
  const deps: WebUiDeps = {
    config: { host: '0.0.0.0', port: 8080, publicPort: 18080 },
    bus,
    createServer,
    rendererRoot: '/app/out/renderer',
    allowedChannels,
    ideLogin,
    writeLine,
    onError,
    ...overrides,
  };
  return { deps, listen, created, writeLine, onError, close, bus, ideLogin, allowedChannels };
}

describe('startWebUi', () => {
  it('passes bus, root, channels, public port and the IDE login to the server', async () => {
    const { deps, created, bus, ideLogin, allowedChannels } = setup();
    await startWebUi(deps);
    expect(created).toHaveLength(1);
    expect(created[0]?.bus).toBe(bus);
    expect(created[0]?.rendererRoot).toBe('/app/out/renderer');
    expect(created[0]?.allowedChannels).toBe(allowedChannels);
    expect(created[0]?.publicPort).toBe(18080);
    expect(created[0]?.ideLogin).toBe(ideLogin);
  });

  it('passes the per-channel body limits through, and none when there are none', async () => {
    const limits = { 'authoring:pick-zip': 1234 };
    const withLimits = setup({ bodyLimits: limits });
    await startWebUi(withLimits.deps);
    expect(withLimits.created[0]?.bodyLimits).toBe(limits);

    const without = setup();
    await startWebUi(without.deps);
    expect(without.created[0]?.bodyLimits).toBeUndefined();
  });

  it('listens on the configured host and port', async () => {
    const { deps, listen } = setup();
    await startWebUi(deps);
    expect(listen).toHaveBeenCalledWith({ host: '0.0.0.0', port: 8080 });
  });

  it('writes the access line exactly once, with the token and the public port', async () => {
    const { deps, writeLine } = setup();
    await startWebUi(deps);
    expect(writeLine).toHaveBeenCalledTimes(1);
    expect(writeLine).toHaveBeenCalledWith(
      `Abrí este enlace en tu navegador para continuar: http://127.0.0.1:18080/?t=${TOKEN}`,
    );
  });

  it('writes no line when the listen fails and propagates the error', async () => {
    const failing = new Error('EADDRINUSE');
    const { deps, listen, writeLine } = setup();
    listen.mockRejectedValueOnce(failing);
    await expect(startWebUi(deps)).rejects.toBe(failing);
    expect(writeLine).not.toHaveBeenCalled();
  });

  it('closes the server on close', async () => {
    const { deps, close } = setup();
    const ui = await startWebUi(deps);
    await ui.close();
    expect(close).toHaveBeenCalledTimes(1);
  });

  it('exposes the listening server', async () => {
    const { deps } = setup();
    const ui = await startWebUi(deps);
    expect(ui.server.token).toBe(TOKEN);
  });

  it('never hands the token to the error callback', async () => {
    const { deps, onError, close } = setup();
    close.mockRejectedValueOnce(new Error('close failed'));
    const ui = await startWebUi(deps);
    await ui.close();
    expect(onError).toHaveBeenCalledTimes(1);
    for (const call of onError.mock.calls) expect(JSON.stringify(call)).not.toContain(TOKEN);
  });
});
