/**
 * The main-side IPC bus: handlers register on it once and push events through it, so the same
 * handlers can be served over another transport later (the browser UI of a container build). The
 * Electron implementation below keeps today's behaviour exactly: `ipcMain.handle` with the sender
 * guard, and `webContents.send` to the live main window.
 */
export interface HandleOptions {
  /**
   * Whether the sender must be the main window (default `true`). Only an explicit `false` skips the
   * guard.
   */
  readonly trusted?: boolean;
}

export interface IpcBus {
  /** Registers an invoke handler. `fn` gets only the invoke arguments, never the Electron event. */
  handle(channel: string, fn: (...args: unknown[]) => unknown, options?: HandleOptions): void;
  /** Pushes an event to the renderer; a no-op when there is no live window. */
  broadcast(channel: string, payload?: unknown): void;
}

/** The part of `ipcMain` the bus needs, so it is tested without Electron. */
export interface BusIpcMain {
  handle(
    channel: string,
    listener: (event: { sender: unknown }, ...args: unknown[]) => unknown,
  ): void;
}

/** The part of `BrowserWindow` the bus needs. */
export interface BusWindow {
  readonly webContents: { send(channel: string, ...args: unknown[]): void };
  isDestroyed(): boolean;
}

export interface ElectronIpcBusDeps {
  readonly ipcMain: BusIpcMain;
  readonly getMainWindow: () => BusWindow | null;
  readonly assertTrustedSender: (sender: unknown, trusted: unknown) => void;
  /** Receives a failed push (e.g. the window died mid-send); absent means failures stay silent. */
  readonly onError?: (channel: string, error: unknown) => void;
}

export function createElectronIpcBus(deps: ElectronIpcBusDeps): IpcBus {
  return {
    handle(channel, fn, options) {
      const guarded = options?.trusted !== false;
      // `async` so a synchronous throw (guard or handler) rejects like an async handler failure.
      deps.ipcMain.handle(channel, async (event, ...args) => {
        if (guarded) {
          deps.assertTrustedSender(event.sender, deps.getMainWindow()?.webContents ?? null);
        }
        return await fn(...args);
      });
    },
    broadcast(channel, payload) {
      const window = deps.getMainWindow();
      if (window !== null && !window.isDestroyed()) {
        try {
          // `send(channel)` with no argument for an undefined payload; null and falsy values are sent.
          if (payload === undefined) window.webContents.send(channel);
          else window.webContents.send(channel, payload);
        } catch (error) {
          // The window can be destroyed between the check above and the send.
          deps.onError?.(channel, error);
        }
      }
    },
  };
}
