import type { TpiApi } from '../shared/ipc';

declare global {
  const __TPI_RUNTIME__: 'docker' | 'vm';
  interface Window {
    /** Injected by the preload script through `contextBridge`. */
    readonly tpi: TpiApi;
  }
}
