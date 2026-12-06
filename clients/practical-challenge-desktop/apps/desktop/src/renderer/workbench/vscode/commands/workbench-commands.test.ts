import { describe, it, expect, vi } from 'vitest';
import { WorkbenchCommandRegistry } from './workbench-commands';
import { ReadOnlyLockManager } from './readonly-lock';
import type { WorkbenchTransport } from '../workbench-transport';
import { WORKBENCH_COMMAND_ALLOWLIST } from '@tpi/contracts';

function createMockTransport(overrides: Partial<WorkbenchTransport> = {}): WorkbenchTransport {
  return {
    listFiles: vi.fn(() => Promise.resolve([])),
    readFile: vi.fn(() => Promise.resolve('')),
    writeFile: vi.fn(() => Promise.resolve()),
    renameFile: vi.fn(() => Promise.resolve()),
    deleteFile: vi.fn(() => Promise.resolve()),
    run: vi.fn(() => Promise.resolve({ ok: true })),
    terminalExec: vi.fn(() => Promise.resolve({ ok: true })),
    lsp: vi.fn(() => Promise.resolve({ result: null })),
    capture: vi.fn(() => Promise.resolve()),
    onRun: vi.fn(() => () => {}),
    onOutput: vi.fn(() => () => {}),
    state: vi.fn(() => Promise.resolve({ state: 'ready' as const })),
    onState: vi.fn(() => () => {}),
    ...overrides,
  };
}

describe('WorkbenchCommandRegistry', () => {
  it('allows only commands present in WORKBENCH_COMMAND_ALLOWLIST', () => {
    const transport = createMockTransport();
    const registry = new WorkbenchCommandRegistry({ transport });

    for (const cmd of WORKBENCH_COMMAND_ALLOWLIST) {
      expect(registry.isCommandAllowed(cmd)).toBe(true);
    }

    // Arbitrary terminal, tasks, debug, and remote commands are strictly prohibited
    expect(registry.isCommandAllowed('workbench.action.terminal.new')).toBe(false);
    expect(registry.isCommandAllowed('workbench.action.tasks.runTask')).toBe(false);
    expect(registry.isCommandAllowed('workbench.action.debug.start')).toBe(false);
    expect(registry.isCommandAllowed('workbench.action.remote.showMenu')).toBe(false);
  });

  it('rejects unauthorized arbitrary commands with an error', async () => {
    const transport = createMockTransport();
    const registry = new WorkbenchCommandRegistry({ transport });

    await expect(registry.execute('workbench.action.terminal.new')).rejects.toThrow(
      'Unauthorized workbench command rejected: workbench.action.terminal.new',
    );
  });

  it('executes fixed Compilar command over WorkbenchTransport.terminalExec', async () => {
    const terminalExec = vi.fn((line: string) => Promise.resolve({ exitCode: 0, line }));
    const transport = createMockTransport({ terminalExec });
    const registry = new WorkbenchCommandRegistry({ transport });

    const result = await registry.execute('tpi.run.build');

    expect(result.ok).toBe(true);
    expect(result.command).toBe('tpi.run.build');
    expect(terminalExec).toHaveBeenCalledWith('tpi-run build');
  });

  it('executes fixed Probar command over WorkbenchTransport.terminalExec', async () => {
    const terminalExec = vi.fn((line: string) => Promise.resolve({ exitCode: 0, line }));
    const transport = createMockTransport({ terminalExec });
    const registry = new WorkbenchCommandRegistry({ transport });

    const result = await registry.execute('tpi.run.test');

    expect(result.ok).toBe(true);
    expect(result.command).toBe('tpi.run.test');
    expect(terminalExec).toHaveBeenCalledWith('tpi-run test');
  });

  it('executes fixed Ejecutar command over WorkbenchTransport.terminalExec', async () => {
    const terminalExec = vi.fn((line: string) => Promise.resolve({ exitCode: 0, line }));
    const registry = new WorkbenchCommandRegistry({
      transport: createMockTransport({ terminalExec }),
    });
    expect((await registry.execute('tpi.run.run')).ok).toBe(true);
    expect(terminalExec).toHaveBeenCalledWith('tpi-run run');
  });

  it('runs Compilar and Probar in the terminal when one is mounted, so their output is shown', async () => {
    const terminalExec = vi.fn(() => Promise.resolve({ ok: true }));
    const runInTerminal = vi.fn(() => Promise.resolve(true));
    const registry = new WorkbenchCommandRegistry({
      transport: createMockTransport({ terminalExec }),
      runInTerminal,
    });

    expect((await registry.execute('tpi.run.build')).ok).toBe(true);
    expect((await registry.execute('tpi.run.test')).ok).toBe(true);

    expect(runInTerminal).toHaveBeenNthCalledWith(1, 'tpi-run build');
    expect(runInTerminal).toHaveBeenNthCalledWith(2, 'tpi-run test');
    expect(terminalExec).not.toHaveBeenCalled();
  });

  it('falls back to WorkbenchTransport.terminalExec when no terminal is mounted', async () => {
    const terminalExec = vi.fn(() => Promise.resolve({ ok: true }));
    const registry = new WorkbenchCommandRegistry({
      transport: createMockTransport({ terminalExec }),
      runInTerminal: () => Promise.resolve(false),
    });

    await registry.execute('tpi.run.build');

    expect(terminalExec).toHaveBeenCalledWith('tpi-run build');
  });

  it('executes Entregar command and triggers lock request', async () => {
    const submitAttempt = vi.fn(() => Promise.resolve({ kind: 'submitted', sha: 'abc1234' }));
    const onLockRequested = vi.fn();
    const transport = createMockTransport();
    const registry = new WorkbenchCommandRegistry({
      transport,
      submitAttempt,
      onLockRequested,
    });

    const result = await registry.execute('tpi.session.submit');

    expect(result.ok).toBe(true);
    expect(submitAttempt).toHaveBeenCalled();
    expect(onLockRequested).toHaveBeenCalled();
  });

  it('blocks commands when workbench is in read-only mode', async () => {
    const runMock = vi.fn();
    const transport = createMockTransport({ run: runMock });
    const registry = new WorkbenchCommandRegistry({
      transport,
      isReadOnly: () => true,
    });

    const result = await registry.execute('tpi.run.build');

    expect(result.ok).toBe(false);
    expect(result.error).toContain('read-only');
    expect(runMock).not.toHaveBeenCalled();
  });

  it('allows and executes tpi.tutor.focus without default keybinding', async () => {
    const focusTutor = vi.fn();
    const transport = createMockTransport();
    const registry = new WorkbenchCommandRegistry({ transport, focusTutor });

    expect(registry.isCommandAllowed('tpi.tutor.focus')).toBe(true);

    const result = await registry.execute('tpi.tutor.focus');
    expect(result.ok).toBe(true);
    expect(result.command).toBe('tpi.tutor.focus');
    expect(focusTutor).toHaveBeenCalled();

    // Verify no default keybinding is registered for tpi.tutor.focus
    const { KeybindingsRegistry } =
      await import('@codingame/monaco-vscode-api/vscode/vs/platform/keybinding/common/keybindingsRegistry');
    const tutorKeybinding = KeybindingsRegistry.getDefaultKeybindings().find(
      (item) => item.command === 'tpi.tutor.focus',
    );
    expect(tutorKeybinding).toBeUndefined();
  });
});

describe('ReadOnlyLockManager', () => {
  it('starts unlocked and allows modifications', () => {
    const lock = new ReadOnlyLockManager();
    expect(lock.isLocked()).toBe(false);
    expect(lock.checkCanModify()).toBe(true);
  });

  it('locks after submit and blocks modifications', () => {
    const onLockStateChange = vi.fn();
    const onModificationAttempt = vi.fn();
    const lock = new ReadOnlyLockManager({
      onLockStateChange,
      onModificationAttempt,
    });

    lock.lockAfterSubmit();

    expect(lock.isLocked()).toBe(true);
    expect(lock.getLockReason()).toBe('submitted');
    expect(onLockStateChange).toHaveBeenCalledWith(
      expect.objectContaining({
        isLocked: true,
        reason: 'submitted',
      }),
    );

    const canModify = lock.checkCanModify();
    expect(canModify).toBe(false);
    expect(onModificationAttempt).toHaveBeenCalled();
  });

  it('locks after deadline and blocks modifications', () => {
    const lock = new ReadOnlyLockManager();
    lock.lockAfterDeadline();

    expect(lock.isLocked()).toBe(true);
    expect(lock.getLockReason()).toBe('deadline');
    expect(lock.checkCanModify()).toBe(false);
  });
});
