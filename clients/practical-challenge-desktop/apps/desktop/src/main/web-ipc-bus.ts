import type { IpcBus } from './ipc-bus';

/**
 * The web flavour of the IPC bus: handlers live in a registry that the web server invokes per HTTP
 * request, and broadcasts fan out to the open event streams through `subscribe`.
 */
export interface WebIpcBus extends IpcBus {
  /** Runs a registered handler; rejects with `Unknown channel` when none is registered. */
  invoke(channel: string, args: unknown[]): Promise<unknown>;
  hasChannel(channel: string): boolean;
  /** Receives every broadcast; returns the function that stops the delivery. */
  subscribe(listener: (channel: string, payload?: unknown) => void): () => void;
}

export interface WebIpcBusDeps {
  /** Receives a listener that threw; absent means failures stay silent. */
  readonly onError?: (channel: string, error: unknown) => void;
}

export function createWebIpcBus(deps: WebIpcBusDeps = {}): WebIpcBus {
  const handlers = new Map<string, (...args: unknown[]) => unknown>();
  const listeners = new Set<(channel: string, payload?: unknown) => void>();
  return {
    // The `trusted` option of `IpcBus.handle` is ignored on purpose (hence not a parameter here): in the web transport the server
    // authenticates every single request (cookie, Host and Origin), so there is no per-handler
    // sender guard to skip.
    handle(channel: string, fn: (...args: unknown[]) => unknown) {
      if (handlers.has(channel)) {
        throw new Error(`Attempted to register a second handler for '${channel}'`);
      }
      handlers.set(channel, fn);
    },
    async invoke(channel, args) {
      const fn = handlers.get(channel);
      if (fn === undefined) throw new Error('Unknown channel');
      // `async` so a synchronous throw from the handler rejects like an async failure.
      return await fn(...args);
    },
    hasChannel(channel) {
      return handlers.has(channel);
    },
    broadcast(channel, payload) {
      // Iterate a copy: a listener may unsubscribe while the broadcast is running.
      for (const listener of [...listeners]) {
        try {
          listener(channel, payload);
        } catch (error) {
          deps.onError?.(channel, error);
        }
      }
    },
    subscribe(listener) {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
      };
    },
  };
}
