import { beforeEach, describe, expect, it, vi } from 'vitest';
import { CommandsRegistry } from '@codingame/monaco-vscode-api/vscode/vs/platform/commands/common/commands';
import {
  MenuRegistry,
  MenuId,
} from '@codingame/monaco-vscode-api/vscode/vs/platform/actions/common/actions';
import type { TpiApi } from '../../../shared/ipc';
import type { MockElement } from '../panels/test-dom';
import { setupTestDom } from '../panels/test-dom';
import { GIT_SYNC_COMMAND_ID, GIT_SYNC_COMMAND_LABEL } from './git/git-sync';
import { GIT_VIEW_CHANGES_COMMAND_ID } from './git/git-diff';

const { bootstrap, registerProvider } = vi.hoisted(() => ({
  bootstrap: vi.fn().mockResolvedValue({ dispose: vi.fn() }),
  registerProvider: vi.fn(),
}));

vi.mock('./bootstrap', () => ({ bootstrapVscodeWorkbench: bootstrap }));
vi.mock('@codingame/monaco-vscode-files-service-override', () => ({
  registerCustomProvider: registerProvider,
}));

import { mountVscodeWorkbench } from './mount-vscode-workbench';

function api(): TpiApi {
  return {
    workbench: {
      listFiles: vi.fn().mockResolvedValue(['src/Main.java']),
      readFile: vi.fn().mockResolvedValue('class Main {}'),
      writeFile: vi.fn().mockResolvedValue(undefined),
      renameFile: vi.fn().mockResolvedValue(undefined),
      deleteFile: vi.fn().mockResolvedValue(undefined),
      stat: vi.fn().mockResolvedValue(undefined),
      run: vi.fn().mockResolvedValue(undefined),
      lsp: vi.fn().mockResolvedValue(undefined),
      capture: vi.fn().mockResolvedValue(undefined),
      state: vi.fn().mockResolvedValue({ state: 'ready' }),
      onState: vi.fn().mockReturnValue(() => {}),
      onRun: vi.fn().mockReturnValue(() => {}),
      onOutput: vi.fn().mockReturnValue(() => {}),
      terminal: {
        exec: vi.fn().mockResolvedValue({ ok: true }),
        cancel: vi.fn().mockResolvedValue({ ok: true }),
        onOutput: vi.fn().mockReturnValue(() => {}),
      },
    },
    session: {
      state: vi.fn().mockResolvedValue({ kind: 'active', sessionId: 'session-1' }),
      onState: vi.fn().mockReturnValue(() => {}),
      logout: vi.fn(),
    },
    telemetry: {
      onStatus: vi.fn().mockReturnValue(() => {}),
    },
  } as unknown as TpiApi;
}

describe('mountVscodeWorkbench', () => {
  beforeEach(() => {
    bootstrap.mockClear();
    registerProvider.mockClear();
  });

  it('mounts a full-height local workbench rooted at the guest workspace', async () => {
    class FakeElement {
      readonly style: Record<string, string> = {};
      className = '';
      children: FakeElement[] = [];
      replaceChildren(...children: FakeElement[]): void {
        this.children = children;
      }
      querySelector(selector: string): FakeElement | null {
        return selector === '.vscode-workbench-container' ? (this.children[0] ?? null) : null;
      }
      get firstElementChild(): FakeElement | null {
        return this.children[0] ?? null;
      }
      get childElementCount(): number {
        return this.children.length;
      }
      getAttribute(name: string): string | null {
        return name === 'style'
          ? Object.entries(this.style)
              .map(([k, v]) => `${k}: ${v}`)
              .join('; ')
          : null;
      }
    }
    vi.stubGlobal('document', { createElement: () => new FakeElement() });
    const root = new FakeElement() as unknown as HTMLElement;
    const unmount = mountVscodeWorkbench(root, api());

    expect(root.querySelector('.vscode-workbench-container')).not.toBeNull();
    expect(root.firstElementChild?.getAttribute('style')).toContain('height: 100%');
    expect(registerProvider).toHaveBeenCalledOnce();
    await Promise.resolve();
    const options = bootstrap.mock.calls[0]?.[0] as
      { readonly workspaceUri?: { readonly scheme?: string; readonly path?: string } } | undefined;
    expect(options?.workspaceUri?.scheme).toBe('vscode-vfs');
    expect(options?.workspaceUri?.path).toBe('/workspace');

    unmount();
    expect(root.childElementCount).toBe(0);
  });

  it('keeps the DOM mount free of initialization errors and exposes the workbench parts', async () => {
    const consoleError = vi.spyOn(console, 'error').mockImplementation(() => undefined);
    class FakeElement {
      readonly style: Record<string, string> = {};
      className = '';
      children: FakeElement[] = [];
      replaceChildren(...children: FakeElement[]): void {
        this.children = children;
      }
      querySelector(selector: string): FakeElement | null {
        if (selector.startsWith('.') && this.className.split(' ').includes(selector.slice(1))) {
          return this;
        }
        for (const child of this.children) {
          const match = child.querySelector(selector);
          if (match !== null) return match;
        }
        return null;
      }
    }
    bootstrap.mockImplementation(({ container }: { container: unknown }) => {
      (container as FakeElement).replaceChildren(
        ...['activitybar', 'sidebar', 'editor', 'statusbar'].map((part) => {
          const element = document.createElement('div') as unknown as FakeElement;
          element.className = `part ${part}`;
          return element;
        }),
      );
      return Promise.resolve({ dispose: vi.fn() });
    });
    vi.stubGlobal('document', { createElement: () => new FakeElement() });
    const root = new FakeElement() as unknown as HTMLElement;

    try {
      mountVscodeWorkbench(root, api());
      await Promise.resolve();
      const container = root.children[0];
      expect(container).toBeDefined();
      if (container === undefined) return;
      expect(container.querySelector('.activitybar')).not.toBeNull();
      expect(container.querySelector('.sidebar')).not.toBeNull();
      expect(container.querySelector('.editor')).not.toBeNull();
      expect(container.querySelector('.statusbar')).not.toBeNull();
      expect(consoleError).not.toHaveBeenCalledWith(expect.stringContaining('Unsupported'));
    } finally {
      consoleError.mockRestore();
    }
  });

  it('mounts the student chrome through the browser DOM path used by the app', () => {
    class FakeElement {
      readonly style: Record<string, string> = {};
      readonly ownerDocument = {};
      className = '';
      textContent = '';
      dataset: Record<string, string> = {};
      children: FakeElement[] = [];
      parent: FakeElement | undefined;
      attributes = new Map<string, string>();
      listeners = new Map<string, ((event?: unknown) => void)[]>();
      replaceChildren(...children: FakeElement[]): void {
        this.children = children;
        for (const child of children) child.parent = this;
      }
      append(...children: FakeElement[]): void {
        this.children.push(...children);
        for (const child of children) child.parent = this;
      }
      setAttribute(name: string, value: string): void {
        this.attributes.set(name, value);
      }
      addEventListener(name: string, listener: (event?: unknown) => void): void {
        this.listeners.set(name, [...(this.listeners.get(name) ?? []), listener]);
      }
      removeEventListener(): void {}
      remove(): void {
        if (this.parent)
          this.parent.children = this.parent.children.filter((item) => item !== this);
      }
      querySelector(selector: string): FakeElement | null {
        if (selector.startsWith('.') && this.className.split(' ').includes(selector.slice(1)))
          return this;
        if (selector.startsWith('[data-workbench-status="')) {
          const name = selector.slice('[data-workbench-status="'.length, -2);
          if (this.dataset['workbenchStatus'] === name) return this;
        }
        for (const child of this.children) {
          const match = child.querySelector(selector);
          if (match) return match;
        }
        return null;
      }
    }
    vi.stubGlobal('document', { createElement: () => new FakeElement() });
    const root = new FakeElement() as unknown as HTMLElement;
    const unmount = mountVscodeWorkbench(root, api());

    expect(root.querySelector('.tpi-workbench-chrome')).not.toBeNull();
    expect(root.querySelector('[data-workbench-status="branch"]')).not.toBeNull();
    expect(root.querySelector('[data-workbench-status="evidence"]')).not.toBeNull();
    expect(root.querySelector('[data-workbench-status="submission"]')).not.toBeNull();
    expect(root.querySelector('[data-workbench-status="git-sync"]')).not.toBeNull();
    expect(root.querySelector('.vscode-workbench-container')).not.toBeNull();
    unmount();
  });

  it('submits from the mounted confirmation modal and locks the workbench afterwards', async () => {
    const restoreDom = setupTestDom();
    const root = document.createElement('main') as unknown as MockElement;
    Object.assign(root, { ownerDocument: {} });
    const workbench = api();
    const listFiles = vi.fn().mockResolvedValue(['README.md', 'main.py']);
    const submit = vi.fn().mockResolvedValue({
      kind: 'submitted',
      submission: { submittedSha: 'abcdef1234567890', alreadyFrozen: false },
    });
    (workbench.workbench as unknown as { listFiles: typeof listFiles }).listFiles = listFiles;
    (workbench.session as unknown as { submit: typeof submit }).submit = submit;

    try {
      const unmount = mountVscodeWorkbench(root as unknown as HTMLElement, workbench);
      action(root, 'tpi.session.submit')?.click();
      await Promise.resolve();
      await Promise.resolve();

      const overlay = root.querySelector('.workbench-dialog-overlay');
      expect(overlay).not.toBeNull();
      expect(overlay?.hidden).toBe(false);
      expect(overlay?.querySelector('.workbench-dialog')?.getAttribute('aria-modal')).toBe('true');
      expect(root.getAllText()).toContain('Archivos en el proyecto: 2');

      buttonWithText(root, 'Sí, confirmar y entregar')?.click();
      // The submission first saves the open editors.
      await vi.waitFor(
        () => {
          expect(submit).toHaveBeenCalledOnce();
        },
        { timeout: 10_000 },
      );
      expect(root.getAllText()).toContain('Entrega: entregada');
      unmount();
    } finally {
      restoreDom();
    }
  }, 15_000);

  it('shows a failed submit outcome in the mounted confirmation modal without locking the editor', async () => {
    const restoreDom = setupTestDom();
    const root = document.createElement('main') as unknown as MockElement;
    Object.assign(root, { ownerDocument: {} });
    const workbench = api();
    const submit = vi.fn().mockResolvedValue({
      kind: 'failed',
      reason: 'unavailable',
      message: 'The assessment service is unavailable',
    });
    (workbench.session as unknown as { submit: typeof submit }).submit = submit;

    try {
      mountVscodeWorkbench(root as unknown as HTMLElement, workbench);
      action(root, 'tpi.session.submit')?.click();
      await Promise.resolve();
      await Promise.resolve();
      buttonWithText(root, 'Sí, confirmar y entregar')?.click();
      // The submission first saves the open editors.
      await vi.waitFor(() => {
        expect(submit).toHaveBeenCalledOnce();
      });
      expect(root.getAllText()).toContain('No pudimos entregar el intento');
      expect(root.getAllText()).toContain('Entrega abierta');
    } finally {
      restoreDom();
    }
  });

  it('registers git commands and explorer context menu on mount', () => {
    const restoreDom = setupTestDom();
    const root = document.createElement('main') as unknown as MockElement;
    Object.assign(root, { ownerDocument: {} });
    const workbench = api();

    try {
      const unmount = mountVscodeWorkbench(root as unknown as HTMLElement, workbench);
      expect(CommandsRegistry.getCommand(GIT_SYNC_COMMAND_ID)).toBeDefined();
      expect(CommandsRegistry.getCommand(GIT_VIEW_CHANGES_COMMAND_ID)).toBeDefined();

      const explorerMenuItems = MenuRegistry.getMenuItems(MenuId.ExplorerContext);
      const viewChangesItem = explorerMenuItems.find(
        (item) => 'command' in item && item.command.id === GIT_VIEW_CHANGES_COMMAND_ID,
      );
      expect(viewChangesItem).toBeDefined();

      const syncBtn = action(root, GIT_SYNC_COMMAND_ID);
      expect(syncBtn).toBeDefined();
      expect(syncBtn?.textContent).toBe(GIT_SYNC_COMMAND_LABEL);

      unmount();
    } finally {
      restoreDom();
    }
  });

  it('updates git sync status item and clicking pending_push retries push only', async () => {
    const restoreDom = setupTestDom();
    const root = document.createElement('main') as unknown as MockElement;
    Object.assign(root, { ownerDocument: {} });
    const workbench = api();

    let outputCb: ((event: unknown) => void) | undefined;
    (
      workbench.workbench as unknown as { onOutput: (cb: (ev: unknown) => void) => () => void }
    ).onOutput = (cb) => {
      outputCb = cb;
      return () => {};
    };

    const pushMock = vi.fn().mockResolvedValue(true);
    (workbench.workbench as unknown as { push: typeof pushMock }).push = pushMock;

    try {
      const unmount = mountVscodeWorkbench(root as unknown as HTMLElement, workbench);

      const statusItem = root.querySelector('[data-workbench-status="git-sync"]');
      expect(statusItem).toBeDefined();
      expect(statusItem?.textContent).toBe('Sincronizado');

      // Click "Commit y subir cambios" action button
      const syncBtn = action(root, GIT_SYNC_COMMAND_ID);
      expect(syncBtn).toBeDefined();

      // Trigger sync which calls terminal.exec('git commit ...')
      // Let pushRelay fail first to enter pending_push
      pushMock.mockResolvedValueOnce(false);

      syncBtn?.click();

      // Simulate git commit output from terminal, once the open editors are saved and it was sent.
      await new Promise((resolve) => setTimeout(resolve, 0));
      outputCb?.({ s: 'runner', t: 'exec-output', stream: 'stdout', data: 'abc1234\n', execId: 1 });
      outputCb?.({ s: 'runner', t: 'exec-done', exitCode: 0, execId: 1 });

      await vi.waitFor(() => {
        expect(statusItem?.textContent).toBe('Pendiente de push');
      });
      expect(pushMock).toHaveBeenCalledOnce();

      // Now click on the status item while in pending_push -> it should retry push only
      pushMock.mockResolvedValueOnce(true);
      statusItem?.click();

      await vi.waitFor(() => {
        expect(pushMock).toHaveBeenCalledTimes(2);
        expect(statusItem?.textContent).toBe('Sincronizado');
      });

      unmount();
    } finally {
      restoreDom();
    }
  });
});

function action(root: MockElement, name: string): MockElement | undefined {
  if (root.dataset['workbenchAction'] === name) return root;
  for (const child of root.children) {
    const match = action(child, name);
    if (match !== undefined) return match;
  }
  return undefined;
}

function buttonWithText(root: MockElement, text: string): MockElement | undefined {
  if (root.tagName === 'BUTTON' && root.textContent === text) return root;
  for (const child of root.children) {
    const match = buttonWithText(child, text);
    if (match !== undefined) return match;
  }
  return undefined;
}
