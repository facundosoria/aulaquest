import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import type { Terminal, ITerminalOptions } from '@xterm/xterm';
import {
  TerminalViewController,
  resolveTerminalTheme,
  EXEC_RETRY_ATTEMPTS,
  EXEC_RETRY_DELAY_MS,
} from './terminal-view-controller';
import { runInTerminal } from './terminal-runner';
import { registerEditorSaver } from '../vscode/editor-saver';
import { WHITELISTED_COMMANDS } from './line-editor';
import type { TpiApi } from '../../../shared/ipc';
import { setupTestDom } from '../panels/test-dom';

interface TestCase {
  description: string;
  input: string;
  expected: {
    ok: boolean;
    command?: string;
    subcommand?: string;
    code?: string;
  };
}

describe('terminal-grammar cases vs line-editor whitelist guard', () => {
  it('consistently accepts or rejects whitelisted vs unknown commands from terminal-grammar.cases.json', () => {
    const casesPath = resolve(
      __dirname,
      '../../../../../../images/guest/protocol/terminal-grammar.cases.json',
    );
    const content = readFileSync(casesPath, 'utf8');
    const cases = JSON.parse(content) as TestCase[];

    const whitelistNames = new Set(WHITELISTED_COMMANDS.map((c) => c.name));

    for (const testCase of cases) {
      const tokens = testCase.input.trim().split(/\s+/).filter(Boolean);
      const topCommand = tokens[0]?.toLowerCase();

      if (testCase.expected.ok) {
        const expectedCommand = testCase.expected.command;
        expect(expectedCommand !== undefined && whitelistNames.has(expectedCommand)).toBe(true);
      } else if (testCase.expected.code === 'comando-no-permitido') {
        if (topCommand) {
          expect(whitelistNames.has(topCommand)).toBe(false);
        }
      }
    }
  });
});

describe('TerminalViewController', () => {
  let restoreDom: (() => void) | undefined;
  let mockApi: TpiApi;
  let mockExec: ReturnType<typeof vi.fn>;
  let mockCancel: ReturnType<typeof vi.fn>;
  let mockListFiles: ReturnType<typeof vi.fn>;
  let mockOnOutput: ReturnType<typeof vi.fn>;
  let capturedOutputListener: ((event: unknown) => void) | undefined;
  let unsubscribeMock: ReturnType<typeof vi.fn>;

  let mockXtermInstance: {
    options: Record<string, unknown>;
    open: ReturnType<typeof vi.fn>;
    write: ReturnType<typeof vi.fn>;
    clear: ReturnType<typeof vi.fn>;
    dispose: ReturnType<typeof vi.fn>;
    onData: ReturnType<typeof vi.fn>;
    focus: ReturnType<typeof vi.fn>;
    resize?: ReturnType<typeof vi.fn>;
  };
  let capturedOnDataListener: ((data: string) => void) | undefined;

  beforeEach(() => {
    restoreDom = setupTestDom();
    unsubscribeMock = vi.fn();
    mockExec = vi.fn().mockResolvedValue({ ok: true });
    mockCancel = vi.fn().mockResolvedValue({ ok: true });
    mockListFiles = vi.fn().mockResolvedValue(['src/Main.java', 'pom.xml', 'README.md']);
    mockOnOutput = vi.fn((listener: (output: unknown) => void) => {
      capturedOutputListener = listener;
      return unsubscribeMock;
    });

    mockApi = {
      workbench: {
        terminal: {
          exec: mockExec,
          cancel: mockCancel,
          onOutput: mockOnOutput,
        },
        listFiles: mockListFiles,
      },
    } as unknown as TpiApi;

    capturedOnDataListener = undefined;
    mockXtermInstance = {
      options: {},
      open: vi.fn(),
      write: vi.fn(),
      clear: vi.fn(),
      dispose: vi.fn(),
      onData: vi.fn((listener: (data: string) => void) => {
        capturedOnDataListener = listener;
        return { dispose: vi.fn() };
      }),
      focus: vi.fn(),
    };
  });

  afterEach(() => {
    restoreDom?.();
    vi.restoreAllMocks();
  });

  function createMockTerminal(): Terminal {
    return mockXtermInstance as unknown as Terminal;
  }

  function getOnDataListener(): (data: string) => void {
    if (!capturedOnDataListener) {
      throw new Error('capturedOnDataListener was not initialized');
    }
    return capturedOnDataListener;
  }

  function getOutputListener(): (event: unknown) => void {
    if (!capturedOutputListener) {
      throw new Error('capturedOutputListener was not initialized');
    }
    return capturedOutputListener;
  }

  describe('fit', () => {
    function mountedController(cols: number, rows: number, screenSize: [number, number]) {
      const container = document.createElement('div');
      const screen = document.createElement('div');
      screen.className = 'xterm-screen';
      container.appendChild(screen);
      Object.defineProperty(screen, 'offsetWidth', { value: screenSize[0] });
      Object.defineProperty(screen, 'offsetHeight', { value: screenSize[1] });
      Object.defineProperty(container, 'clientWidth', { value: 814 });
      Object.defineProperty(container, 'clientHeight', { value: 200 });
      Object.assign(mockXtermInstance, { cols, rows, resize: vi.fn() });
      const controller = new TerminalViewController({
        api: mockApi,
        container,
        terminalFactory: () => createMockTerminal(),
      });
      controller.mount();
      return controller;
    }

    it('resizes to the room of the container using the rendered cell size', () => {
      // 80x24 cells of 10x20 px are 800x480; the container has 814-14 px by 200 px: 80 cols, 10 rows.
      const controller = mountedController(80, 24, [800, 480]);

      controller.fit();

      expect(mockXtermInstance.resize).toHaveBeenCalledWith(80, 10);
      controller.dispose();
    });

    it('discounts the padding of the container from the room it fits into', () => {
      const controller = mountedController(80, 24, [800, 480]);
      vi.stubGlobal('getComputedStyle', () => ({
        paddingLeft: '100px',
        paddingRight: '0px',
        paddingTop: '0px',
        paddingBottom: '0px',
      }));

      controller.fit();

      // (814 - 100 - 14) px / 10 px per cell = 70 columns.
      expect(mockXtermInstance.resize).toHaveBeenCalledWith(70, 10);
      vi.unstubAllGlobals();
      controller.dispose();
    });

    it('does nothing while the screen has no size yet', () => {
      const controller = mountedController(80, 24, [0, 0]);

      controller.fit();

      expect(mockXtermInstance.resize).not.toHaveBeenCalled();
      controller.dispose();
    });
  });

  it('mounts xterm with exact security and accessibility options (allowProposedApi:false, no linkHandler, no windowOptions, scrollback 5000)', () => {
    let capturedOptions: ITerminalOptions | undefined;
    const factory = vi.fn((opts: ITerminalOptions): Terminal => {
      capturedOptions = opts;
      return createMockTerminal();
    });
    const container = document.createElement('div');

    const controller = new TerminalViewController({
      api: mockApi,
      container: container,
      terminalFactory: factory,
      screenReaderMode: true,
    });

    controller.mount();

    expect(factory).toHaveBeenCalledTimes(1);
    expect(capturedOptions).toBeDefined();
    if (capturedOptions) {
      expect(capturedOptions.allowProposedApi).toBe(false);
      expect(capturedOptions.linkHandler).toBeNull();
      expect(capturedOptions.windowOptions).toBeUndefined();
      expect(capturedOptions.scrollback).toBe(5000);
      expect(capturedOptions.convertEol).toBe(true);
      expect(capturedOptions.screenReaderMode).toBe(true);

      // Tokens derived theme
      expect(capturedOptions.theme).toBeDefined();
      expect(JSON.stringify(capturedOptions.theme)).not.toContain('var(');
    }

    controller.dispose();
  });

  it('routes local commands help, clear, and history locally without calling terminal.exec', () => {
    const container = document.createElement('div');
    const controller = new TerminalViewController({
      api: mockApi,
      container: container,
      terminalFactory: () => createMockTerminal(),
    });

    controller.mount();
    const onData = getOnDataListener();

    // Type "help\r"
    onData('help\r');
    expect(mockExec).not.toHaveBeenCalled();
    expect(mockXtermInstance.write).toHaveBeenCalledWith(
      expect.stringContaining('Comandos disponibles'),
    );

    // Type "clear\r"
    onData('clear\r');
    expect(mockExec).not.toHaveBeenCalled();
    expect(mockXtermInstance.clear).toHaveBeenCalled();

    // Type "history\r"
    onData('history\r');
    expect(mockExec).not.toHaveBeenCalled();
    expect(mockXtermInstance.write).toHaveBeenCalledWith(expect.stringContaining('help'));

    controller.dispose();
  });

  it('routes remote commands to terminal.exec and updates execution state', () => {
    const container = document.createElement('div');
    const controller = new TerminalViewController({
      api: mockApi,
      container: container,
      terminalFactory: () => createMockTerminal(),
    });

    controller.mount();
    expect(controller.getState()).toBe('ready');

    const onData = getOnDataListener();
    onData('ls src\r');
    expect(mockExec).toHaveBeenCalledWith('ls src');
    expect(controller.getState()).toBe('running');

    // Simulate exec-output arriving
    const onOutput = getOutputListener();
    onOutput({
      s: 'runner',
      t: 'exec-output',
      execId: 'exec-123',
      stream: 'stdout',
      data: 'Main.java\r\n',
    });

    expect(mockXtermInstance.write).toHaveBeenCalledWith('Main.java\r\n');

    // Simulate exec-done
    onOutput({
      s: 'runner',
      t: 'exec-done',
      execId: 'exec-123',
      exitCode: 0,
      terminatedBy: 'EXIT',
      truncated: false,
    });

    expect(controller.getState()).toBe('ready');
    controller.dispose();
  });

  it('saves the unsaved editors before the command reads the files', async () => {
    let finishSave: () => void = () => {};
    const unregister = registerEditorSaver(
      () =>
        new Promise<void>((resolve) => {
          finishSave = resolve;
        }),
    );
    const controller = new TerminalViewController({
      api: mockApi,
      container: document.createElement('div'),
      terminalFactory: () => createMockTerminal(),
    });
    controller.mount();

    const run = controller.runCommand('tpi-run run');
    await Promise.resolve();
    expect(mockExec).not.toHaveBeenCalled();
    finishSave();
    await run;

    expect(mockExec).toHaveBeenCalledWith('tpi-run run');
    unregister();
    controller.dispose();
  });

  it('notifies the student and rejects toolbar commands while the terminal is busy', async () => {
    const controller = new TerminalViewController({
      api: mockApi,
      container: document.createElement('div'),
      terminalFactory: () => createMockTerminal(),
    });
    controller.mount();
    getOnDataListener()('ls\r');
    const result = await controller.runCommand('tpi-run build');
    expect(result).toBe(true);
    expect(mockXtermInstance.write).toHaveBeenCalledWith(
      expect.stringContaining(
        'Hay un comando en curso. Esperá a que termine o cancelalo con Ctrl+C.',
      ),
    );
    expect(mockExec).toHaveBeenCalledTimes(1);
    controller.dispose();
  });

  describe('prompt after the output of a command', () => {
    function runCommand(output: string | undefined): string[] {
      const controller = new TerminalViewController({
        api: mockApi,
        container: document.createElement('div'),
        terminalFactory: () => createMockTerminal(),
      });
      controller.mount();
      getOnDataListener()('ls\r');
      mockXtermInstance.write.mockClear();
      if (output !== undefined) {
        getOutputListener()({ s: 'runner', t: 'exec-output', execId: 'e1', data: output });
      }
      getOutputListener()({ s: 'runner', t: 'exec-done', execId: 'e1', exitCode: 0 });
      controller.dispose();
      return mockXtermInstance.write.mock.calls.map((call) => String(call[0]));
    }

    it('breaks the line first when the output did not end with one', () => {
      expect(runCommand('comando-no-permitido')).toEqual([
        'Ese comando no está permitido.',
        '\r\n',
        expect.stringContaining('tpi $'),
      ]);
    });

    it('does not add a blank line when the output already ended with one', () => {
      expect(runCommand('Main.java\r\n')).toEqual([
        'Main.java\r\n',
        expect.stringContaining('tpi $'),
      ]);
    });

    it('does not add a line break when the command printed nothing', () => {
      expect(runCommand(undefined)).toEqual([expect.stringContaining('tpi $')]);
    });
  });

  describe('commands it did not send', () => {
    it('does not draw the output or the end of a command of the workbench (Git status)', () => {
      const controller = new TerminalViewController({
        api: mockApi,
        container: document.createElement('div'),
        terminalFactory: () => createMockTerminal(),
      });
      controller.mount();
      mockXtermInstance.write.mockClear();

      getOutputListener()({
        s: 'runner',
        t: 'exec-output',
        execId: 'git',
        data: ' M src/A.java\n',
      });
      getOutputListener()({ s: 'runner', t: 'exec-done', execId: 'git', exitCode: 0 });

      expect(mockXtermInstance.write).not.toHaveBeenCalled();
      expect(controller.getState()).toBe('ready');
      controller.dispose();
    });
  });

  describe('a command that collides with another one', () => {
    beforeEach(() => {
      vi.useFakeTimers();
    });
    afterEach(() => {
      vi.useRealTimers();
    });

    it('is tried again while the main process is busy or over its rate', async () => {
      mockExec
        .mockRejectedValueOnce(new Error('Terminal is busy: comando ocupado.'))
        .mockRejectedValueOnce(new Error('Rate limit exceeded: maximum 2 commands per second.'))
        .mockResolvedValueOnce({ ok: true });
      const controller = new TerminalViewController({
        api: mockApi,
        container: document.createElement('div'),
        terminalFactory: () => createMockTerminal(),
      });
      controller.mount();

      getOnDataListener()('tpi-run test\r');
      await vi.advanceTimersByTimeAsync(EXEC_RETRY_DELAY_MS * 3);

      expect(mockExec).toHaveBeenCalledTimes(3);
      expect(controller.getState()).toBe('running');
      getOutputListener()({ s: 'runner', t: 'exec-output', execId: 't', data: 'BUILD SUCCESS\n' });
      expect(mockXtermInstance.write).toHaveBeenCalledWith('BUILD SUCCESS\n');
      controller.dispose();
    });

    it('fails after the last attempt, and at once for any other error', async () => {
      mockExec.mockRejectedValue(new Error('Terminal is busy: comando ocupado.'));
      const controller = new TerminalViewController({
        api: mockApi,
        container: document.createElement('div'),
        terminalFactory: () => createMockTerminal(),
      });
      controller.mount();

      getOnDataListener()('ls\r');
      await vi.advanceTimersByTimeAsync(EXEC_RETRY_DELAY_MS * EXEC_RETRY_ATTEMPTS);
      expect(mockExec).toHaveBeenCalledTimes(EXEC_RETRY_ATTEMPTS);
      expect(controller.getState()).toBe('ready');

      mockExec.mockClear();
      mockExec.mockRejectedValueOnce(new Error('No active assessment session.'));
      getOnDataListener()('ls\r');
      await vi.advanceTimersByTimeAsync(EXEC_RETRY_DELAY_MS * 2);
      expect(mockExec).toHaveBeenCalledTimes(1);
      controller.dispose();
    });
  });

  describe('toolbar commands (Compilar, Probar)', () => {
    it('includes tpi-run run in terminal help', () => {
      const controller = new TerminalViewController({
        api: mockApi,
        container: document.createElement('div'),
        terminalFactory: () => createMockTerminal(),
      });
      controller.mount();
      getOnDataListener()('help tpi-run\r');
      expect(mockXtermInstance.write.mock.calls.flat().join('')).toContain('tpi-run run');
      controller.dispose();
    });

    it('runs them as typed commands: echoes the line and draws their output', async () => {
      const controller = new TerminalViewController({
        api: mockApi,
        container: document.createElement('div'),
        terminalFactory: () => createMockTerminal(),
      });
      controller.mount();
      mockXtermInstance.write.mockClear();

      expect(await runInTerminal('tpi-run build')).toBe(true);

      expect(mockExec).toHaveBeenCalledWith('tpi-run build');
      expect(String(mockXtermInstance.write.mock.calls[0]?.[0])).toContain('tpi $ tpi-run build');
      getOutputListener()({ s: 'runner', t: 'exec-output', execId: 'b', data: '[ERROR] x\n' });
      expect(mockXtermInstance.write).toHaveBeenCalledWith('[ERROR] x\n');
      controller.dispose();
    });

    it.each([
      ['tpi-run build', 0, 'EXIT', 'Compilación correcta'],
      ['tpi-run build', 1, 'EXIT', 'La compilación falló'],
      ['tpi-run build', null, 'SIGNAL', 'se canceló o superó el tiempo límite'],
      ['tpi-run test', 0, 'EXIT', 'Pasaron todas las pruebas'],
      ['tpi-run test', 1, 'EXIT', 'Fallaron las pruebas'],
      ['tpi-run run', 0, 'EXIT', 'El programa terminó.'],
      ['tpi-run run', 9, 'EXIT', 'código 9'],
    ])(
      'shows the localized summary for %s (%s, %s)',
      (command, exitCode, terminatedBy, expected) => {
        const controller = new TerminalViewController({
          api: mockApi,
          container: document.createElement('div'),
          terminalFactory: () => createMockTerminal(),
        });
        controller.mount();
        getOnDataListener()(`${command}\r`);
        getOutputListener()({ s: 'runner', t: 'exec-done', exitCode, terminatedBy });
        expect(mockXtermInstance.write.mock.calls.flat().join('')).toContain(expected);
        controller.dispose();
      },
    );

    it('does not print a failure summary for a rejected command', () => {
      const controller = new TerminalViewController({
        api: mockApi,
        container: document.createElement('div'),
        terminalFactory: () => createMockTerminal(),
      });
      controller.mount();
      getOnDataListener()('tpi-run build\r');
      getOutputListener()({
        s: 'runner',
        t: 'exec-done',
        exitCode: null,
        terminatedBy: 'REJECTED',
      });
      expect(mockXtermInstance.write.mock.calls.flat().join('')).not.toContain('falló');
      controller.dispose();
    });

    it('is not available once the terminal is gone', async () => {
      const controller = new TerminalViewController({
        api: mockApi,
        container: document.createElement('div'),
        terminalFactory: () => createMockTerminal(),
      });
      controller.mount();
      controller.dispose();

      expect(await runInTerminal('tpi-run build')).toBe(false);
    });
  });

  it('sends terminal.cancel(execId) when Ctrl+C is pressed while running', () => {
    const container = document.createElement('div');
    const controller = new TerminalViewController({
      api: mockApi,
      container: container,
      terminalFactory: () => createMockTerminal(),
    });

    controller.mount();

    const onData = getOnDataListener();
    onData('tpi-run build\r');
    expect(controller.getState()).toBe('running');

    // exec-output gives the execId
    const onOutput = getOutputListener();
    onOutput({
      s: 'runner',
      t: 'exec-output',
      execId: 'exec-456',
      stream: 'stdout',
      data: 'Compiling...\r\n',
    });

    // Press Ctrl+C (\x03)
    onData('\x03');
    expect(mockCancel).toHaveBeenCalledWith('exec-456');

    controller.dispose();
  });

  it('enforces view limit of 2 MiB per command and displays [salida truncada]', () => {
    const container = document.createElement('div');
    const controller = new TerminalViewController({
      api: mockApi,
      container: container,
      terminalFactory: () => createMockTerminal(),
    });

    controller.mount();
    const onData = getOnDataListener();
    onData('cat bigfile.txt\r');

    const onOutput = getOutputListener();
    const bigChunk = 'A'.repeat(1024 * 1024); // 1 MiB
    onOutput({
      s: 'runner',
      t: 'exec-output',
      execId: 'exec-789',
      stream: 'stdout',
      data: bigChunk,
    });
    expect(mockXtermInstance.write).toHaveBeenCalledWith(bigChunk);

    // Second chunk reaches 2 MiB exactly
    onOutput({
      s: 'runner',
      t: 'exec-output',
      execId: 'exec-789',
      stream: 'stdout',
      data: bigChunk,
    });

    // Third chunk exceeds 2 MiB
    onOutput({
      s: 'runner',
      t: 'exec-output',
      execId: 'exec-789',
      stream: 'stdout',
      data: 'extra overflow data',
    });

    expect(mockXtermInstance.write).toHaveBeenCalledWith(
      expect.stringContaining('[salida truncada]'),
    );

    // Subsequent data for this exec is dropped
    const writeCallsBefore = mockXtermInstance.write.mock.calls.length;
    onOutput({
      s: 'runner',
      t: 'exec-output',
      execId: 'exec-789',
      stream: 'stdout',
      data: 'more overflow',
    });
    expect(mockXtermInstance.write.mock.calls.length).toBe(writeCallsBefore);

    controller.dispose();
  });

  it('handles WBK-005 states: loading, empty, ready, running, recoverable-error, blocking-error, offline, read-only', () => {
    const container = document.createElement('div');
    const controller = new TerminalViewController({
      api: mockApi,
      container: container,
      terminalFactory: () => createMockTerminal(),
    });

    expect(controller.getState()).toBe('loading');

    controller.mount();
    expect(controller.getState()).toBe('ready');

    controller.setState('empty');
    expect(controller.getState()).toBe('empty');

    controller.setState('recoverable-error');
    expect(controller.getState()).toBe('recoverable-error');

    controller.setState('blocking-error');
    expect(controller.getState()).toBe('blocking-error');

    controller.setState('offline');
    expect(controller.getState()).toBe('offline');

    controller.setState('read-only');
    expect(controller.getState()).toBe('read-only');

    // In read-only state, inputs are rejected or ignored
    const onData = getOnDataListener();
    onData('ls\r');
    expect(mockExec).not.toHaveBeenCalled();

    controller.dispose();
  });

  it('autocompletes file paths using api.workbench.listFiles', async () => {
    const container = document.createElement('div');
    const controller = new TerminalViewController({
      api: mockApi,
      container: container,
      terminalFactory: () => createMockTerminal(),
    });

    controller.mount();

    // Allow the listFiles promise in mount to resolve
    await Promise.resolve();
    await Promise.resolve();

    // Type "cat p" + Tab (\t)
    const onData = getOnDataListener();
    onData('cat p');
    onData('\t');

    // line-editor should have autocompleted "pom.xml "
    expect(mockXtermInstance.write).toHaveBeenCalledWith(expect.stringContaining('pom.xml'));

    controller.dispose();
  });
});

describe('resolveTerminalTheme', () => {
  it('reads UI Kit tokens from the computed style and never emits var() or literal colors', () => {
    const getPropertyValue = vi.fn((name: string) => (name === '--bg' ? ' #101010 ' : ''));
    vi.stubGlobal('document', { documentElement: {} });
    vi.stubGlobal('getComputedStyle', () => ({ getPropertyValue }));
    try {
      const theme = resolveTerminalTheme();
      expect(theme.background).toBe('#101010');
      expect(theme.foreground).toBeUndefined();
      expect(Object.values(theme).some((v) => String(v).includes('var('))).toBe(false);
    } finally {
      vi.unstubAllGlobals();
    }
  });
});
