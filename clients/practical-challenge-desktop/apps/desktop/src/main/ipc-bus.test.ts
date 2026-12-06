import { describe, expect, it, vi } from 'vitest';
import { assertTrustedSender } from './ipc-guard';
import { createElectronIpcBus, type BusWindow } from './ipc-bus';

type Listener = (event: { sender: unknown }, ...args: unknown[]) => unknown;

function setup(
  options: { window?: BusWindow | null; assertSender?: typeof assertTrustedSender } = {},
) {
  const listeners = new Map<string, Listener>();
  const ipcMain = {
    handle: vi.fn((channel: string, listener: Listener) => {
      listeners.set(channel, listener);
    }),
  };
  const send = vi.fn();
  const webContents = { send };
  const mainWindow: BusWindow | null =
    options.window === undefined ? { webContents, isDestroyed: () => false } : options.window;
  const onError = vi.fn();
  const bus = createElectronIpcBus({
    ipcMain,
    getMainWindow: () => mainWindow,
    assertTrustedSender: options.assertSender ?? assertTrustedSender,
    onError,
  });
  const invoke = (channel: string, sender: unknown, ...args: unknown[]): unknown => {
    const listener = listeners.get(channel);
    if (listener === undefined) throw new Error(`no listener for ${channel}`);
    return listener({ sender }, ...args);
  };
  return { bus, ipcMain, invoke, onError, send, webContents };
}

describe('createElectronIpcBus', () => {
  describe('handle', () => {
    it('registers the channel on ipcMain and calls the handler with the invoke arguments only', () => {
      const { bus, ipcMain, invoke, webContents } = setup();
      const fn = vi.fn(() => 'ok');

      bus.handle('some:channel', fn);
      invoke('some:channel', webContents, 'a', 2);

      expect(ipcMain.handle).toHaveBeenCalledWith('some:channel', expect.any(Function));
      expect(fn).toHaveBeenCalledExactlyOnceWith('a', 2);
    });

    it('rejects an untrusted sender with the guard error and does not call the handler', async () => {
      const { bus, invoke } = setup();
      const fn = vi.fn();
      bus.handle('some:channel', fn);

      await expect(invoke('some:channel', { other: true })).rejects.toThrow('Unauthorized sender');
      expect(fn).not.toHaveBeenCalled();
    });

    it('rejects an untrusted sender for an async handler too, without calling it', async () => {
      const { bus, invoke } = setup();
      const fn = vi.fn(() => Promise.resolve('secret'));
      bus.handle('async:channel', fn);

      await expect(invoke('async:channel', { other: true })).rejects.toThrow('Unauthorized sender');
      expect(fn).not.toHaveBeenCalled();
    });

    it('rejects every sender when there is no main window', async () => {
      const { bus, invoke, webContents } = setup({ window: null });
      const fn = vi.fn();
      bus.handle('some:channel', fn);

      await expect(invoke('some:channel', webContents)).rejects.toThrow('Unauthorized sender');
      expect(fn).not.toHaveBeenCalled();
    });

    it('skips the guard when the channel is registered as untrusted', async () => {
      const assertSender = vi.fn();
      const { bus, invoke } = setup({ assertSender });
      const fn = vi.fn(() => 'open');
      bus.handle('open:channel', fn, { trusted: false });

      await expect(invoke('open:channel', { other: true }, 1)).resolves.toBe('open');
      expect(fn).toHaveBeenCalledWith(1);
      expect(assertSender).not.toHaveBeenCalled();
    });

    it('resolves with the handler value, sync or async, unchanged', async () => {
      const { bus, invoke, webContents } = setup();
      const value = { n: 1 };
      bus.handle('sync', () => value);
      bus.handle('async', () => Promise.resolve(value));

      await expect(invoke('sync', webContents)).resolves.toBe(value);
      await expect(invoke('async', webContents)).resolves.toBe(value);
    });

    it('surfaces handler errors as rejections with the same identity, thrown or rejected', async () => {
      const { bus, invoke, webContents } = setup();
      const failure = new Error('boom');
      bus.handle('throws', () => {
        throw failure;
      });
      bus.handle('rejects', () => Promise.reject(failure));

      await expect(invoke('throws', webContents)).rejects.toBe(failure);
      await expect(invoke('rejects', webContents)).rejects.toBe(failure);
    });
  });

  describe('broadcast', () => {
    it('sends the channel and payload to the main window web contents', () => {
      const { bus, send } = setup();

      bus.broadcast('some:changed', { state: 'x' });

      expect(send).toHaveBeenCalledExactlyOnceWith('some:changed', { state: 'x' });
    });

    // An undefined payload is sent as `send(channel)` with no second argument; null, 0 and '' are
    // defined values and are sent as given.
    it('omits the payload argument when it is undefined', () => {
      const { bus, send } = setup();

      bus.broadcast('some:changed');
      bus.broadcast('some:changed', undefined);

      expect(send).toHaveBeenNthCalledWith(1, 'some:changed');
      expect(send).toHaveBeenNthCalledWith(2, 'some:changed');
      expect(send.mock.calls.every((call) => call.length === 1)).toBe(true);
    });

    it.each([null, 0, '', false])('sends the defined falsy payload %j', (payload) => {
      const { bus, send } = setup();

      bus.broadcast('some:changed', payload);

      expect(send).toHaveBeenCalledExactlyOnceWith('some:changed', payload);
    });

    it('swallows a send failure and reports it through onError', () => {
      const { bus, send, onError } = setup();
      const failure = new Error('Object has been destroyed');
      send.mockImplementation(() => {
        throw failure;
      });

      expect(() => {
        bus.broadcast('some:changed', 1);
      }).not.toThrow();
      expect(onError).toHaveBeenCalledExactlyOnceWith('some:changed', failure);
    });

    it('swallows a send failure silently when no onError is given', () => {
      const send = vi.fn(() => {
        throw new Error('destroyed');
      });
      const bus = createElectronIpcBus({
        ipcMain: { handle: vi.fn() },
        getMainWindow: () => ({ webContents: { send }, isDestroyed: () => false }),
        assertTrustedSender,
      });

      expect(() => {
        bus.broadcast('some:changed', 1);
      }).not.toThrow();
    });

    it('does nothing when there is no main window', () => {
      const { bus, send } = setup({ window: null });

      expect(() => {
        bus.broadcast('some:changed', 1);
      }).not.toThrow();
      expect(send).not.toHaveBeenCalled();
    });

    it('does nothing when the main window is destroyed', () => {
      const send = vi.fn();
      const { bus } = setup({ window: { webContents: { send }, isDestroyed: () => true } });

      bus.broadcast('some:changed', 1);

      expect(send).not.toHaveBeenCalled();
    });
  });
});
