import { beforeEach, describe, expect, it, vi } from 'vitest';
import type { IdeStatus, SessionView } from '../shared/ipc';
import { createWorkbenchLifecycle } from './workbench-lifecycle';

describe('createWorkbenchLifecycle', () => {
  let rootElement: HTMLElement;
  let mountFn: ReturnType<typeof vi.fn<(root: HTMLElement) => () => void>>;
  let unmountSpy: ReturnType<typeof vi.fn<() => void>>;
  let showScreenSpy: ReturnType<typeof vi.fn<(screen: 'workbench') => void>>;

  const runningStatus: IdeStatus = {
    state: 'running',
    url: 'http://127.0.0.1:8443/',
    port: 8443,
  };

  beforeEach(() => {
    rootElement = { id: 'workbench-root' } as unknown as HTMLElement;
    unmountSpy = vi.fn<() => void>();
    mountFn = vi.fn<(root: HTMLElement) => () => void>().mockImplementation(() => unmountSpy);
    showScreenSpy = vi.fn<(screen: 'workbench') => void>();
  });

  it('mounts the workbench exactly once when openIde and an IDE running status both happen', async () => {
    const lifecycle = createWorkbenchLifecycle({
      isVmRuntime: true,
      getRoot: () => rootElement,
      mountWorkbench: mountFn,
      showScreen: showScreenSpy,
    });

    // Simulating openIde() action
    const openIde = async (mockApiOpen: () => Promise<IdeStatus>): Promise<IdeStatus> => {
      const status = await mockApiOpen();
      lifecycle.mount();
      return status;
    };

    // Simulating applyIde(status) listener callback
    const applyIde = (status: IdeStatus): void => {
      if (status.state === 'running') {
        lifecycle.mount();
      }
    };

    // User triggers openIde()
    const openPromise = openIde(async () => {
      await Promise.resolve();
      // While open is pending or completing, a running status notification arrives
      applyIde(runningStatus);
      return runningStatus;
    });

    await openPromise;

    // Both openIde and onStatus('running') happened:
    expect(mountFn).toHaveBeenCalledTimes(1);
    expect(mountFn).toHaveBeenCalledWith(rootElement);
    expect(showScreenSpy).toHaveBeenCalledWith('workbench');
    expect(lifecycle.isMounted()).toBe(true);
  });

  it('mounts only once if status arrives after openIde finishes', () => {
    const lifecycle = createWorkbenchLifecycle({
      isVmRuntime: true,
      getRoot: () => rootElement,
      mountWorkbench: mountFn,
      showScreen: showScreenSpy,
    });

    // 1. openIde runs
    lifecycle.mount();
    expect(mountFn).toHaveBeenCalledTimes(1);

    // 2. onStatus('running') arrives later
    lifecycle.mount();
    expect(mountFn).toHaveBeenCalledTimes(1);
    expect(lifecycle.isMounted()).toBe(true);
  });

  it('correctly unmounts on close or session end and is idempotent', () => {
    const lifecycle = createWorkbenchLifecycle({
      isVmRuntime: true,
      getRoot: () => rootElement,
      mountWorkbench: mountFn,
      showScreen: showScreenSpy,
    });

    lifecycle.mount();
    expect(lifecycle.isMounted()).toBe(true);
    expect(unmountSpy).not.toHaveBeenCalled();

    // Session ends (unpaired or lost)
    const applySession = (view: SessionView): void => {
      if (view.kind === 'unpaired' || view.kind === 'lost') {
        lifecycle.unmount();
      }
    };

    applySession({ kind: 'unpaired' });

    expect(unmountSpy).toHaveBeenCalledTimes(1);
    expect(lifecycle.isMounted()).toBe(false);

    // Another unmount call (e.g. from close or redundant event) is idempotent
    lifecycle.unmount();
    expect(unmountSpy).toHaveBeenCalledTimes(1);
  });

  it('allows mounting again after a clean unmount', () => {
    const secondUnmountSpy = vi.fn();
    mountFn.mockImplementationOnce(() => unmountSpy).mockImplementationOnce(() => secondUnmountSpy);

    const lifecycle = createWorkbenchLifecycle({
      isVmRuntime: true,
      getRoot: () => rootElement,
      mountWorkbench: mountFn,
      showScreen: showScreenSpy,
    });

    lifecycle.mount();
    expect(mountFn).toHaveBeenCalledTimes(1);
    expect(lifecycle.isMounted()).toBe(true);

    lifecycle.unmount();
    expect(unmountSpy).toHaveBeenCalledTimes(1);
    expect(lifecycle.isMounted()).toBe(false);

    // Later session or IDE restart
    lifecycle.mount();
    expect(mountFn).toHaveBeenCalledTimes(2);
    expect(lifecycle.isMounted()).toBe(true);

    lifecycle.unmount();
    expect(secondUnmountSpy).toHaveBeenCalledTimes(1);
    expect(lifecycle.isMounted()).toBe(false);
  });

  it('disposes the editor before showing stopped controls and mounts it again on resume', () => {
    const renderStopped = vi.fn<(root: HTMLElement) => void>();
    const lifecycle = createWorkbenchLifecycle({
      isVmRuntime: true,
      getRoot: () => rootElement,
      mountWorkbench: mountFn,
      showScreen: showScreenSpy,
      renderStopped,
    });
    lifecycle.mount();
    lifecycle.showStopped();
    expect(unmountSpy).toHaveBeenCalledTimes(1);
    expect(renderStopped).toHaveBeenCalledWith(rootElement);
    expect(unmountSpy.mock.invocationCallOrder[0]).toBeLessThan(
      renderStopped.mock.invocationCallOrder[0] ?? 0,
    );
    expect(lifecycle.isMounted()).toBe(false);
    lifecycle.mount();
    expect(mountFn).toHaveBeenCalledTimes(2);
    expect(lifecycle.isMounted()).toBe(true);
  });

  it('does not mount on non-VM runtime', () => {
    const lifecycle = createWorkbenchLifecycle({
      isVmRuntime: false,
      getRoot: () => rootElement,
      mountWorkbench: mountFn,
      showScreen: showScreenSpy,
    });

    lifecycle.mount();
    expect(mountFn).not.toHaveBeenCalled();
    expect(lifecycle.isMounted()).toBe(false);
  });
});
