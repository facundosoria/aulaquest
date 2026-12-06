import type { IdeEditor } from './ide-controller';

/**
 * VM editor seam: the workbench is rendered in the main renderer window.
 * The guest has no URL or port, so opening an IDE handle is intentionally a no-op.
 */
export function createVmEditor(): IdeEditor {
  return {
    open: () => Promise.resolve(),
    close: () => undefined,
  };
}
