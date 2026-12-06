export interface WorkbenchLifecycleDeps {
  readonly isVmRuntime: boolean;
  readonly getRoot: () => HTMLElement | null;
  readonly mountWorkbench: (root: HTMLElement) => () => void;
  readonly showScreen: (screen: 'workbench') => void;
  readonly renderStopped?: (root: HTMLElement) => void;
}

export interface WorkbenchLifecycle {
  readonly mount: () => void;
  readonly unmount: () => void;
  readonly showStopped: () => void;
  readonly isMounted: () => boolean;
}

/**
 * Manages the idempotent lifecycle of the VS Code workbench in the Electron renderer.
 * Ensures that openIde and an IDE 'running' status notification mount the workbench
 * at most once, and that close or session-end unmounts it cleanly.
 */
export function createWorkbenchLifecycle(deps: WorkbenchLifecycleDeps): WorkbenchLifecycle {
  let unmountFn: (() => void) | undefined;

  return {
    mount(): void {
      if (!deps.isVmRuntime) return;
      if (unmountFn !== undefined) return;
      const root = deps.getRoot();
      if (root !== null) {
        deps.showScreen('workbench');
        unmountFn = deps.mountWorkbench(root);
      }
    },
    unmount(): void {
      if (unmountFn !== undefined) {
        const cleanup = unmountFn;
        unmountFn = undefined;
        cleanup();
      }
    },
    showStopped(): void {
      if (!deps.isVmRuntime) return;
      this.unmount();
      const root = deps.getRoot();
      if (root === null) return;
      deps.renderStopped?.(root);
      deps.showScreen('workbench');
    },
    isMounted(): boolean {
      return unmountFn !== undefined;
    },
  };
}
