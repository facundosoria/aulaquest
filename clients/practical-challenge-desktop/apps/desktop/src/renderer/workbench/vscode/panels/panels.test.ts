import { describe, it, expect, vi } from 'vitest';
import {
  VscodeOutputController,
  type RunOutputEvent,
  type RunDoneEvent,
} from './output-controller';
import { VscodeStatusBarController } from './status-bar-controller';
import type { WorkbenchTransport } from '../workbench-transport';

function createMockTransport(overrides: Partial<WorkbenchTransport> = {}): WorkbenchTransport {
  return {
    listFiles: vi.fn(() => Promise.resolve([])),
    readFile: vi.fn(() => Promise.resolve('')),
    writeFile: vi.fn(() => Promise.resolve()),
    renameFile: vi.fn(() => Promise.resolve()),
    deleteFile: vi.fn(() => Promise.resolve()),
    run: vi.fn(() => Promise.resolve({ ok: true })),
    lsp: vi.fn(() => Promise.resolve({ result: null })),
    capture: vi.fn(() => Promise.resolve()),
    onRun: vi.fn(() => () => {}),
    onOutput: vi.fn(() => () => {}),
    state: vi.fn(() => Promise.resolve({ state: 'ready' as const })),
    onState: vi.fn(() => () => {}),
    ...overrides,
  };
}

describe('VscodeOutputController', () => {
  it('subscribes to onOutput and collects chunks from run-output and run-done', () => {
    let capturedListener: ((event: unknown) => void) | undefined;
    const transport = createMockTransport({
      onOutput: vi.fn((listener: (output: unknown) => void) => {
        capturedListener = listener;
        return () => {};
      }),
    });

    const onUpdate = vi.fn();
    const onRunCompleted = vi.fn();
    const controller = new VscodeOutputController({
      transport,
      onUpdate,
      onRunCompleted,
    });

    controller.start();
    expect(capturedListener).toBeDefined();
    if (!capturedListener) throw new Error('capturedListener not set');

    const output1: RunOutputEvent = {
      s: 'runner',
      t: 'run-output',
      runId: 'run-1',
      stream: 'stdout',
      data: 'Compiling project...\n',
    };
    capturedListener(output1);

    expect(controller.getOutput()).toBe('Compiling project...\n');
    expect(onUpdate).toHaveBeenCalledWith('Compiling project...\n');

    const output2: RunOutputEvent = {
      s: 'runner',
      t: 'run-output',
      runId: 'run-1',
      stream: 'stdout',
      data: 'Build successful.\n',
    };
    capturedListener(output2);

    expect(controller.getOutput()).toBe('Compiling project...\nBuild successful.\n');

    const done: RunDoneEvent = {
      s: 'runner',
      t: 'run-done',
      runId: 'run-1',
      kind: 'BUILD',
      exitCode: 0,
      terminatedBy: 'EXIT',
      durationMs: 450,
    };
    capturedListener(done);

    expect(controller.getOutput()).toContain('Process completed with exit code 0');
    expect(onRunCompleted).toHaveBeenCalledWith(done);

    controller.stop();
  });

  it('clears buffer and produces safe output for rendering', () => {
    const transport = createMockTransport();
    const controller = new VscodeOutputController({ transport });

    controller.append('Some dangerous \x1b[31mcolor\x1b[0m output\n');
    const safe = controller.getSafeOutput();
    expect(safe.text).toBeDefined();

    controller.clear();
    expect(controller.getOutput()).toBe('');
  });

  it('strips ANSI control sequences before updating the visible output buffer', () => {
    const transport = createMockTransport();
    const onUpdate = vi.fn();
    const controller = new VscodeOutputController({ transport, onUpdate });

    controller.append('\x1b[0m\x1b[31m[ERROR]\x1b[0m compilation failed\n');

    expect(controller.getOutput()).toBe('[ERROR] compilation failed\n');
    expect(onUpdate).toHaveBeenLastCalledWith('[ERROR] compilation failed\n');
  });
});

describe('VscodeStatusBarController', () => {
  it('maintains language and read-only status in state model', () => {
    const transport = createMockTransport();
    const onStatusChange = vi.fn();
    const controller = new VscodeStatusBarController({
      transport,
      onStatusChange,
    });

    expect(controller.getModel().currentLanguage).toBe('Java');
    expect(controller.getModel().isReadOnly).toBe(false);
    expect(controller.getModel().tutorStatusKey).toBe('workbench.tutor.status.ready');

    controller.setLanguage('TypeScript');
    expect(controller.getModel().currentLanguage).toBe('TypeScript');
    expect(onStatusChange).toHaveBeenCalled();

    controller.setTutorStatusKey('workbench.tutor.status.waiting');
    expect(controller.getModel().tutorStatusKey).toBe('workbench.tutor.status.waiting');

    controller.setReadOnly(true, 'submitted');
    expect(controller.getModel().isReadOnly).toBe(true);
    expect(controller.getModel().readOnlyReason).toBe('submitted');
  });

  it('pipes LSP messages over transport and handles empty/null responses gracefully', async () => {
    const lspMock = vi.fn().mockResolvedValue({ result: null });
    const transport = createMockTransport({ lsp: lspMock });
    const controller = new VscodeStatusBarController({ transport });

    const response = await controller.sendLspMessage({
      method: 'textDocument/hover',
      params: { uri: 'tpi-workspace:///App.java' },
    });

    expect(lspMock).toHaveBeenCalledWith({
      method: 'textDocument/hover',
      params: { uri: 'tpi-workspace:///App.java' },
    });
    expect(response).toEqual({ result: null });
    expect(controller.getModel().lspStatus).toBe('connected');
  });

  it('handles LSP errors gracefully updating status', async () => {
    const lspMock = vi.fn().mockRejectedValue(new Error('LSP stream failure'));
    const transport = createMockTransport({ lsp: lspMock });
    const controller = new VscodeStatusBarController({ transport });

    await expect(controller.sendLspMessage({ method: 'test' })).rejects.toThrow(
      'LSP stream failure',
    );
    expect(controller.getModel().lspStatus).toBe('error');
  });

  it('updates run status from onOutput notifications', () => {
    let capturedListener: ((event: unknown) => void) | undefined;
    const transport = createMockTransport({
      onOutput: vi.fn((listener: (output: unknown) => void) => {
        capturedListener = listener;
        return () => {};
      }),
    });

    const onStatusChange = vi.fn();
    const controller = new VscodeStatusBarController({
      transport,
      onStatusChange,
    });
    controller.start();

    if (!capturedListener) throw new Error('capturedListener not set');

    capturedListener({ t: 'run-output', data: 'running...' });
    expect(controller.getModel().lastRunStatus).toBe('running');

    capturedListener({ t: 'run-done', exitCode: 0 });
    expect(controller.getModel().lastRunStatus).toBe('success');

    capturedListener({ t: 'run-done', exitCode: 1 });
    expect(controller.getModel().lastRunStatus).toBe('failed');

    controller.stop();
  });
});
