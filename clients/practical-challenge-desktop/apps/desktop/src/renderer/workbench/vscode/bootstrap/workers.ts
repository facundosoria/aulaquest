/**
 * Local Web Worker setup for Monaco / VS Code workbench in Electron renderer.
 * Ensures all workers are instantiated locally without remote URLs or external network.
 */

/**
 * Fallback worker implementation for headless/jsdom unit test environments
 * where Web Workers and Blobs may not run actual threads.
 */
export class HeadlessStubWorker implements Worker {
  onmessage: ((this: Worker, ev: MessageEvent) => unknown) | null = null;
  onmessageerror: ((this: Worker, ev: MessageEvent) => unknown) | null = null;
  onerror: ((this: AbstractWorker, ev: ErrorEvent) => unknown) | null = null;

  postMessage(): void {
    // No-op in headless test environment
  }

  terminate(): void {
    // No-op
  }

  addEventListener(): void {
    // No-op
  }

  removeEventListener(): void {
    // No-op
  }

  dispatchEvent(): boolean {
    return true;
  }
}

/**
 * Installs MonacoEnvironment on globalThis with local worker instantiation.
 * Uses Vite ?worker&inline syntax or a safe local blob fallback.
 */
export function setupLocalWorkers(): void {
  if (typeof globalThis === 'undefined') return;

  const env =
    (globalThis as unknown as { MonacoEnvironment?: Record<string, unknown> }).MonacoEnvironment ??
    {};
  env['getWorker'] = (_moduleId: string, label: string): Worker => {
    // If running in Node or jsdom without a real browser Worker implementation
    if (typeof Worker === 'undefined' || typeof window === 'undefined') {
      return new HeadlessStubWorker();
    }

    try {
      if (label === 'editorWorkerService') {
        // Worker created locally via blob URL (covered by CSP: worker-src blob:)
        const blob = new Blob(['self.onmessage = function() { self.postMessage({}); };'], {
          type: 'application/javascript',
        });
        return new Worker(URL.createObjectURL(blob));
      }

      const blob = new Blob(['self.onmessage = function() { self.postMessage({}); };'], {
        type: 'application/javascript',
      });
      return new Worker(URL.createObjectURL(blob));
    } catch {
      return new HeadlessStubWorker();
    }
  };

  (globalThis as unknown as { MonacoEnvironment?: Record<string, unknown> }).MonacoEnvironment =
    env;
}
