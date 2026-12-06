import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { renderStoppedWorkbench, renderWorkbenchChrome } from './workbench-chrome';
import type { TpiApi } from '../../../shared/ipc';
import { setupTestDom } from '../panels/test-dom';
import type { MockElement } from '../panels/test-dom';
import { registerTerminalRunner } from '../terminal/terminal-runner';

let restoreDom: (() => void) | undefined;
beforeEach(() => {
  restoreDom = setupTestDom();
});
afterEach(() => {
  restoreDom?.();
});

function find(root: MockElement, action: string): MockElement | undefined {
  if (root.dataset['workbenchAction'] === action) return root;
  for (const child of root.children) {
    const match = find(child, action);
    if (match) return match;
  }
  return undefined;
}

function findStatus(root: MockElement, name: string): MockElement | undefined {
  if (root.dataset['workbenchStatus'] === name) return root;
  for (const child of root.children) {
    const match = findStatus(child, name);
    if (match) return match;
  }
  return undefined;
}

const flush = (): Promise<void> => new Promise((resolve) => setTimeout(resolve, 0));

function findButton(root: MockElement, label: string): MockElement | undefined {
  if (root.tagName === 'BUTTON' && root.textContent === label) return root;
  for (const child of root.children) {
    const match = findButton(child, label);
    if (match) return match;
  }
  return undefined;
}

function api(): TpiApi {
  return {
    ide: {
      stop: vi.fn().mockResolvedValue({ state: 'stopped' }),
      resume: vi.fn().mockResolvedValue({ state: 'running', url: '', port: 0 }),
      close: vi.fn().mockResolvedValue({ state: 'idle' }),
    },
    workbench: {
      listFiles: vi.fn().mockResolvedValue(['README.md']),
      readFile: vi.fn(),
      writeFile: vi.fn(),
      renameFile: vi.fn(),
      deleteFile: vi.fn(),
      stat: vi.fn(),
      run: vi.fn(),
      lsp: vi.fn(),
      capture: vi.fn(),
      state: vi.fn().mockResolvedValue({ state: 'ready' }),
      onState: vi.fn().mockReturnValue(() => {}),
      onRun: vi.fn().mockReturnValue(() => {}),
      onOutput: vi.fn().mockReturnValue(() => {}),
    },
    session: {
      submit: vi.fn().mockResolvedValue({ kind: 'submitted' }),
      logout: vi.fn(),
      state: vi.fn(),
      onState: vi.fn(),
    },
    telemetry: {
      status: vi.fn().mockResolvedValue({ state: 'online' }),
      onStatus: vi.fn().mockReturnValue(() => {}),
    },
  } as unknown as TpiApi;
}

describe('assessment workbench chrome', () => {
  it('offers only applicable lifecycle actions while running', async () => {
    const root = document.createElement('main') as unknown as MockElement;
    const workbench = api();
    const ide = workbench.ide as unknown as {
      stop: ReturnType<typeof vi.fn>;
      resume: ReturnType<typeof vi.fn>;
      close: ReturnType<typeof vi.fn>;
    };
    const chrome = renderWorkbenchChrome(root as unknown as HTMLElement, workbench);
    expect(find(root, 'ide-stop')?.textContent).toBe('Detener');
    expect((find(root, 'ide-resume') as MockElement & { disabled: boolean }).disabled).toBe(true);
    find(root, 'ide-resume')?.click();
    expect(ide.resume).not.toHaveBeenCalled();
    find(root, 'ide-stop')?.click();
    await flush();
    expect(ide.stop).toHaveBeenCalledTimes(1);
    chrome.dispose();
  });

  it('offers resume and confirmed close after the editor is unmounted', async () => {
    const root = document.createElement('main') as unknown as MockElement;
    const workbench = api();
    const ide = workbench.ide as unknown as {
      stop: ReturnType<typeof vi.fn>;
      resume: ReturnType<typeof vi.fn>;
      close: ReturnType<typeof vi.fn>;
    };
    const oldWindow = globalThis.window;
    const confirm = vi.fn().mockReturnValueOnce(false).mockReturnValueOnce(true);
    Object.assign(globalThis, { window: { confirm } });
    try {
      renderStoppedWorkbench(root as unknown as HTMLElement, workbench);
      expect(root.getAllText()).toContain('Entorno detenido');
      expect(find(root, 'ide-stop')).toBeUndefined();
      find(root, 'ide-close')?.click();
      expect(ide.close).not.toHaveBeenCalled();
      find(root, 'ide-close')?.click();
      await flush();
      expect(ide.close).toHaveBeenCalledTimes(1);
      expect(confirm).toHaveBeenCalledWith(expect.stringContaining('disco de tu intento'));
      renderStoppedWorkbench(root as unknown as HTMLElement, workbench);
      find(root, 'ide-resume')?.click();
      await flush();
      expect(ide.resume).toHaveBeenCalledTimes(1);
    } finally {
      Object.assign(globalThis, { window: oldWindow });
    }
  });
  it('exposes only the student actions and status items around the real workbench', () => {
    const root = document.createElement('main') as unknown as MockElement;
    const chrome = renderWorkbenchChrome(root as unknown as HTMLElement, api());
    expect(find(root, 'tpi.run.build')).toBeDefined();
    expect(find(root, 'tpi.run.test')).toBeDefined();
    expect(find(root, 'tpi.session.submit')).toBeDefined();
    expect(find(root, 'session.logout')).toBeDefined();
    expect(root.getAllText()).not.toContain('Terminal');
    chrome.dispose();
  });

  it('keeps the assessment chrome in a column so the workbench receives the remaining space', () => {
    const root = document.createElement('main') as unknown as MockElement;
    const chrome = renderWorkbenchChrome(root as unknown as HTMLElement, api());

    expect(root.classList.contains('tpi-workbench-root')).toBe(true);
    expect(root.children.map((child) => child.className)).toEqual([
      'tpi-workbench-chrome',
      'tpi-workbench-vscode-host',
      'tpi-workbench-output',
      'tpi-workbench-statusbar',
      '',
    ]);
    expect(findStatus(root, 'branch')).toBeDefined();
    expect(findStatus(root, 'connection')).toBeDefined();
    expect(findStatus(root, 'evidence')).toBeDefined();
    expect(findStatus(root, 'tutor')).toBeDefined();
    expect(findStatus(root, 'submission')).toBeDefined();
    chrome.dispose();
  });

  it('uses a friendly session label instead of exposing the session identifier', async () => {
    const root = document.createElement('main') as unknown as MockElement;
    const workbench = api();
    (workbench.session as unknown as { state: ReturnType<typeof vi.fn> }).state = vi
      .fn()
      .mockResolvedValue({ kind: 'active', sessionId: 'secret-session-id' });
    const chrome = renderWorkbenchChrome(root as unknown as HTMLElement, workbench);

    await Promise.resolve();
    expect(root.getAllText()).toContain('Sesión activa');
    expect(root.getAllText()).not.toContain('secret-session-id');
    chrome.dispose();
  });

  it('shows the paired repository branch from the trusted session view', async () => {
    const root = document.createElement('main') as unknown as MockElement;
    const workbench = api();
    (workbench.session as unknown as { state: ReturnType<typeof vi.fn> }).state = vi
      .fn()
      .mockResolvedValue({ kind: 'active', sessionId: 'session-1', branch: 'attempt/42' });
    const chrome = renderWorkbenchChrome(root as unknown as HTMLElement, workbench);

    await Promise.resolve();
    expect(findStatus(root, 'branch')?.textContent).toBe('Rama: attempt/42');
    chrome.dispose();
  });

  it('routes compile through the terminal evidence path', async () => {
    const root = document.createElement('main') as unknown as MockElement;
    const workbench = api();
    const terminalExec = vi.fn().mockResolvedValue({ ok: true });
    (workbench.workbench as unknown as { terminal: { exec: typeof terminalExec } }).terminal = {
      exec: terminalExec,
    };
    renderWorkbenchChrome(root as unknown as HTMLElement, workbench);
    find(root, 'tpi.run.build')?.click();
    await Promise.resolve();
    expect(terminalExec).toHaveBeenCalledWith('tpi-run build');
  });

  it('places Ejecutar after Probar and routes it as tpi-run run', async () => {
    const root = document.createElement('main') as unknown as MockElement;
    const workbench = api();
    const terminalExec = vi.fn().mockResolvedValue({ ok: true });
    (workbench.workbench as unknown as { terminal: { exec: typeof terminalExec } }).terminal = {
      exec: terminalExec,
    };
    renderWorkbenchChrome(root as unknown as HTMLElement, workbench);
    expect(find(root, 'tpi.run.run')).toBeDefined();
    const actions = (root.children[0] as MockElement).children.find(
      (child) => child.className === 'tpi-workbench-actions',
    );
    expect(
      actions?.children.slice(0, 4).map((button) => button.dataset['workbenchAction']),
    ).toEqual(['tpi.run.build', 'tpi.run.test', 'tpi.run.run', 'tpi.git.sync']);
    find(root, 'tpi.run.run')?.click();
    await flush();
    expect(terminalExec).toHaveBeenCalledWith('tpi-run run');
  });

  it('writes a localized notice when a toolbar command fails to execute', async () => {
    const root = document.createElement('main') as unknown as MockElement;
    const notices: string[] = [];
    const unregister = registerTerminalRunner(
      () => Promise.reject(new Error('internal-code')),
      (text) => notices.push(text),
    );
    const chrome = renderWorkbenchChrome(root as unknown as HTMLElement, api());
    find(root, 'tpi.run.run')?.click();
    await flush();
    expect(notices.join(' ')).toContain('No se pudo iniciar el comando.');
    expect(notices.join(' ')).not.toContain('internal-code');
    unregister();
    chrome.dispose();
  });

  it('writes a localized notice for failed Git sync without exposing its error code', async () => {
    const root = document.createElement('main') as unknown as MockElement;
    const notices: string[] = [];
    const unregister = registerTerminalRunner(
      () => Promise.resolve(true),
      (text) => notices.push(text),
    );
    const chrome = renderWorkbenchChrome(root as unknown as HTMLElement, api(), {
      gitSyncController: {
        sync: vi.fn().mockResolvedValue({ ok: false, error: 'internal-error-code' }),
        statusController: { getModel: () => ({ state: 'synced' }), subscribe: () => () => {} },
      } as never,
    });
    find(root, 'tpi.git.sync')?.click();
    await flush();
    expect(notices.join(' ')).toContain('No se pudo hacer el commit y subir los cambios.');
    expect(notices.join(' ')).not.toContain('internal-error-code');
    unregister();
    chrome.dispose();
  });

  it.each([
    [{ ok: true, step: 'commit', commitOid: 'abcdef123456' }, 'Commit abcdef1 hecho y subido.'],
    [{ ok: true, step: 'idle' }, 'No hay cambios nuevos para subir.'],
  ])('writes a localized notice after Git sync', async (result, expected) => {
    const root = document.createElement('main') as unknown as MockElement;
    const notices: string[] = [];
    const unregister = registerTerminalRunner(
      () => Promise.resolve(true),
      (text) => notices.push(text),
    );
    const chrome = renderWorkbenchChrome(root as unknown as HTMLElement, api(), {
      gitSyncController: {
        sync: vi.fn().mockResolvedValue(result),
        statusController: { getModel: () => ({ state: 'synced' }), subscribe: () => () => {} },
      } as never,
    });
    find(root, 'tpi.git.sync')?.click();
    await flush();
    expect(notices.join(' ')).toContain(expected);
    unregister();
    chrome.dispose();
  });

  it('keeps the failed 409 submission dialog open, explains pending Git evidence, and allows retry', async () => {
    const root = document.createElement('main') as unknown as MockElement;
    const workbench = api();
    const submit = vi
      .fn()
      .mockRejectedValueOnce(new Error('HTTP 409: pending Git evidence'))
      .mockResolvedValueOnce({
        kind: 'submitted',
        submission: { submittedSha: 'abc123', alreadyFrozen: false },
      });
    (workbench.session as unknown as { submit: typeof submit }).submit = submit;
    const chrome = renderWorkbenchChrome(root as unknown as HTMLElement, workbench);

    find(root, 'tpi.session.submit')?.click();
    await flush();
    findButton(root, 'Sí, confirmar y entregar')?.click();
    await flush();
    await flush();

    expect(root.getAllText()).toContain('Todavía se está sincronizando la evidencia de Git');
    expect(findStatus(root, 'submission')?.textContent).toBe('Entrega abierta');

    findButton(root, 'Reintentar entrega')?.click();
    await flush();
    await flush();

    expect(submit).toHaveBeenCalledTimes(2);
    expect(findStatus(root, 'submission')?.textContent).toBe('Entrega: entregada');
    chrome.dispose();
  });

  it.each([
    ['HTTP 409: conflict', 'El servidor detectó un conflicto al entregar'],
    [
      'HTTP 409: attempt already submitted',
      'El servidor informa que este intento ya fue entregado',
    ],
    ['The submission service is unavailable', 'No pudimos entregar el intento'],
  ])('maps %s to a Spanish dialog reason', async (failure, expectedMessage) => {
    const root = document.createElement('main') as unknown as MockElement;
    const workbench = api();
    const submit = vi.fn().mockRejectedValue(new Error(failure));
    (workbench.session as unknown as { submit: typeof submit }).submit = submit;
    const chrome = renderWorkbenchChrome(root as unknown as HTMLElement, workbench);

    find(root, 'tpi.session.submit')?.click();
    await flush();
    findButton(root, 'Sí, confirmar y entregar')?.click();
    await flush();
    await flush();

    expect(root.getAllText()).toContain(expectedMessage);
    expect(findStatus(root, 'submission')?.textContent).toBe('Entrega abierta');
    chrome.dispose();
  });

  it('updates tutor status bar item when onTutor event fires', () => {
    const root = document.createElement('main') as unknown as MockElement;
    let tutorListener: ((view: unknown) => void) | undefined;
    const workbench = api();
    (workbench.workbench as unknown as { onTutor: ReturnType<typeof vi.fn> }).onTutor = vi
      .fn()
      .mockImplementation((listener: (view: unknown) => void) => {
        tutorListener = listener;
        return () => {};
      });

    const chrome = renderWorkbenchChrome(root as unknown as HTMLElement, workbench);
    expect(findStatus(root, 'tutor')?.textContent).toBe('Tutor listo');

    tutorListener?.({ status: 'closed', messages: [] });
    expect(findStatus(root, 'tutor')?.textContent).toBe('Tutor cerrado');

    tutorListener?.({ status: 'waiting', messages: [] });
    expect(findStatus(root, 'tutor')?.textContent).toBe('Tutor respondiendo');

    chrome.dispose();
  });
});
