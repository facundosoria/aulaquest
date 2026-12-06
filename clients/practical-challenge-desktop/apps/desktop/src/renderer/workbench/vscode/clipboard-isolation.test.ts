import { describe, it, expect, vi, beforeEach, afterEach } from 'vitest';
import type { Terminal } from '@xterm/xterm';
import type { TpiApi } from '../../../shared/ipc';
import { setupTestDom, MockElement } from '../panels/test-dom';
import type { CaptureTransport } from '../editor/clipboard-capture';
import {
  installWorkbenchClipboardGuard,
  getIsInternalDrag,
  setIsInternalDrag,
} from './clipboard-guard';
import { getSharedInMemoryClipboard } from './clipboard/in-memory-clipboard';
import { createTerminalView } from './panels/terminal-view';

// Helper validator matching agent/src/local-capture-socket.ts
function validateTelemetryPasteFrame(frame: unknown): boolean {
  if (typeof frame !== 'object' || frame === null || Array.isArray(frame)) return false;
  const f = frame as Record<string, unknown>;
  if (f['t'] !== 'editor-paste') return false;
  const file = f['file'];
  if (typeof file !== 'string' || file.length === 0 || file.length > 1024 || file.startsWith('/')) {
    return false;
  }
  const range = f['range'];
  if (typeof range !== 'object' || range === null || Array.isArray(range)) return false;
  const r = range as Record<string, unknown>;
  const keys = ['startLine', 'startColumn', 'endLine', 'endColumn'] as const;
  for (const k of keys) {
    if (!Number.isInteger(r[k]) || Number(r[k]) < 1) return false;
  }
  if (typeof f['text'] !== 'string') return false;
  if (typeof f['applied'] !== 'boolean') return false;
  const originalBytes = f['originalBytes'];
  if (
    typeof originalBytes !== 'number' ||
    !Number.isSafeInteger(originalBytes) ||
    originalBytes < 0
  ) {
    return false;
  }
  return true;
}

describe('Workbench Clipboard Isolation and Guard', () => {
  let restoreDom: () => void;
  let container: MockElement;
  let mockTransport: CaptureTransport;
  let captureCalls: unknown[];
  let cleanupGuard: (() => void) | undefined;
  let winListeners: Map<string, ((ev?: unknown) => void)[]>;
  let docListeners: Map<string, ((ev?: unknown) => void)[]>;

  beforeEach(() => {
    restoreDom = setupTestDom();
    const doc = (globalThis as unknown as { document: MockElement }).document;
    docListeners = new Map();
    winListeners = new Map();

    (doc as unknown as { addEventListener: unknown }).addEventListener = (
      event: string,
      handler: (ev?: unknown) => void,
    ) => {
      const list = docListeners.get(event) ?? [];
      list.push(handler);
      docListeners.set(event, list);
    };
    (doc as unknown as { removeEventListener: unknown }).removeEventListener = (
      event: string,
      handler: (ev?: unknown) => void,
    ) => {
      const list = docListeners.get(event) ?? [];
      docListeners.set(
        event,
        list.filter((h) => h !== handler),
      );
    };
    (doc as unknown as { dispatchEvent: unknown }).dispatchEvent = (event: {
      type: string;
      preventDefault?: () => void;
    }) => {
      const list = docListeners.get(event.type) ?? [];
      for (const h of list) h(event);
    };

    const win = globalThis as unknown as {
      addEventListener: unknown;
      removeEventListener: unknown;
      dispatchEvent: unknown;
    };
    win.addEventListener = (event: string, handler: (ev?: unknown) => void) => {
      const list = winListeners.get(event) ?? [];
      list.push(handler);
      winListeners.set(event, list);
    };
    win.removeEventListener = (event: string, handler: (ev?: unknown) => void) => {
      const list = winListeners.get(event) ?? [];
      winListeners.set(
        event,
        list.filter((h) => h !== handler),
      );
    };
    win.dispatchEvent = (event: { type: string; preventDefault?: () => void }) => {
      const list = winListeners.get(event.type) ?? [];
      for (const h of list) h(event);
    };

    (doc as unknown as { defaultView: unknown }).defaultView = win;

    container = new MockElement('div');
    container.className = 'tpi-workbench-root';
    captureCalls = [];
    mockTransport = {
      capture: (event: unknown) => {
        captureCalls.push(event);
        return Promise.resolve();
      },
    };
    getSharedInMemoryClipboard().clearInternalState();
  });

  afterEach(() => {
    cleanupGuard?.();
    cleanupGuard = undefined;
    restoreDom();
    vi.restoreAllMocks();
  });

  it('rejects external paste even when in-memory clipboard has text, without pasting and emitting applied: false', async () => {
    const doc = (globalThis as unknown as { document: MockElement }).document;
    cleanupGuard = installWorkbenchClipboardGuard({
      container: container as unknown as HTMLElement,
      doc: doc as unknown as Document,
      transport: mockTransport,
    });

    const memClipboard = getSharedInMemoryClipboard();
    await memClipboard.writeText('internal text present');

    const textarea = new MockElement('textarea') as unknown as HTMLTextAreaElement & MockElement;
    textarea.value = 'initial ';
    textarea.selectionStart = 8;
    textarea.selectionEnd = 8;
    (doc as unknown as { activeElement: unknown }).activeElement = textarea;

    let prevented = false;
    let stopped = false;
    const pasteEvent = {
      type: 'paste',
      preventDefault: () => {
        prevented = true;
      },
      stopPropagation: () => {
        stopped = true;
      },
      clipboardData: {
        getData: (type: string) => (type === 'text/plain' ? 'external malicious snippet' : ''),
      },
    };

    doc.dispatchEvent(pasteEvent);
    expect(prevented).toBe(true);
    expect(stopped).toBe(true);

    await Promise.resolve();
    await Promise.resolve();

    // Must NOT have inserted anything
    expect(textarea.value).toBe('initial ');
    // Telemetry must record rejection
    expect(captureCalls).toHaveLength(1);
    expect(validateTelemetryPasteFrame(captureCalls[0])).toBe(true);
    expect(captureCalls[0]).toMatchObject({
      t: 'editor-paste',
      applied: false,
      text: 'external malicious snippet',
    });

    const warningEl = container.querySelector('[data-workbench-status="clipboard-warning"]');
    expect(warningEl).not.toBeNull();
  });

  it('copy in bubble phase when clipboardData is empty extracts selection from window or non-monaco inputs', async () => {
    const doc = (globalThis as unknown as { document: MockElement }).document;
    cleanupGuard = installWorkbenchClipboardGuard({
      container: container as unknown as HTMLElement,
      doc: doc as unknown as Document,
      transport: mockTransport,
    });

    const win = globalThis as unknown as {
      dispatchEvent: (ev: unknown) => void;
      getSelection?: () => { toString: () => string };
    };
    win.getSelection = () => ({
      toString: () => 'explorer copied filename.ts',
    });

    let cleared = false;
    let prevented = false;
    const copyEvent = {
      type: 'copy',
      preventDefault: () => {
        prevented = true;
      },
      stopPropagation: () => {},
      clipboardData: {
        getData: () => '',
        clearData: () => {
          cleared = true;
        },
        setData: () => {},
      },
    };

    win.dispatchEvent(copyEvent);

    expect(prevented).toBe(true);
    expect(cleared).toBe(true);

    const mem = getSharedInMemoryClipboard();
    expect(await mem.readText()).toBe('explorer copied filename.ts');
  });

  it('uses getActiveContext when provided for telemetric evidence', async () => {
    const doc = (globalThis as unknown as { document: MockElement }).document;
    cleanupGuard = installWorkbenchClipboardGuard({
      container: container as unknown as HTMLElement,
      doc: doc as unknown as Document,
      transport: mockTransport,
      getActiveContext: () => ({
        file: 'src/main/App.java',
        range: {
          startLine: 42,
          startColumn: 5,
          endLine: 42,
          endColumn: 20,
        },
      }),
    });

    const pasteEvent = {
      type: 'paste',
      preventDefault: () => {},
      stopPropagation: () => {},
      clipboardData: {
        getData: (type: string) => (type === 'text/plain' ? 'blocked outside code' : ''),
      },
    };

    doc.dispatchEvent(pasteEvent);
    await Promise.resolve();

    expect(captureCalls).toHaveLength(1);
    expect(captureCalls[0]).toEqual({
      t: 'editor-paste',
      file: 'src/main/App.java',
      range: {
        startLine: 42,
        startColumn: 5,
        endLine: 42,
        endColumn: 20,
      },
      text: 'blocked outside code',
      applied: false,
      originalBytes: Buffer.byteLength('blocked outside code', 'utf8'),
    });
  });

  it('rejects external paste, emits editor-paste with applied: false conforming to schema', async () => {
    const doc = (globalThis as unknown as { document: MockElement }).document;
    cleanupGuard = installWorkbenchClipboardGuard({
      container: container as unknown as HTMLElement,
      doc: doc as unknown as Document,
      transport: mockTransport,
    });

    // Create a mock active editor tab
    const tab = new MockElement('div');
    tab.className = 'tab active';
    const label = new MockElement('span');
    label.className = 'label-name';
    label.textContent = 'src/Solution.java';
    tab.appendChild(label);
    container.appendChild(tab);

    const pasteData: Record<string, string> = {
      'text/plain': 'external secret code',
    };

    let prevented = false;
    let stopped = false;
    const pasteEvent = {
      type: 'paste',
      target: tab,
      preventDefault: () => {
        prevented = true;
      },
      stopPropagation: () => {
        stopped = true;
      },
      clipboardData: {
        getData: (type: string) => pasteData[type] ?? '',
      },
    };

    // Paste event dispatched
    doc.dispatchEvent(pasteEvent);
    expect(prevented).toBe(true);
    expect(stopped).toBe(true);

    // Wait microtask for async clipboard check
    await Promise.resolve();
    await Promise.resolve();

    expect(captureCalls).toHaveLength(1);
    expect(validateTelemetryPasteFrame(captureCalls[0])).toBe(true);
    expect(captureCalls[0]).toEqual({
      t: 'editor-paste',
      file: 'src/Solution.java',
      range: {
        startLine: 1,
        startColumn: 1,
        endLine: 1,
        endColumn: 1,
      },
      text: 'external secret code',
      applied: false,
      originalBytes: Buffer.byteLength('external secret code', 'utf8'),
    });

    // Verify student warning in status / container
    const warningEl = container.querySelector('[data-workbench-status="clipboard-warning"]');
    expect(warningEl).not.toBeNull();
    expect(warningEl?.textContent).toBe('Pegar desde fuera del editor no está permitido.');
  });

  it('copy in bubble phase reads clipboardData, saves to in-memory, clears system clipboard', async () => {
    const doc = (globalThis as unknown as { document: MockElement }).document;
    cleanupGuard = installWorkbenchClipboardGuard({
      container: container as unknown as HTMLElement,
      doc: doc as unknown as Document,
      transport: mockTransport,
    });

    let cleared = false;
    let setDataVal = '';
    let prevented = false;
    const copyEvent = {
      type: 'copy',
      preventDefault: () => {
        prevented = true;
      },
      stopPropagation: () => {},
      clipboardData: {
        getData: (type: string) => (type === 'text/plain' ? 'monaco formatted text' : ''),
        clearData: () => {
          cleared = true;
        },
        setData: (type: string, val: string) => {
          if (type === 'text/plain') setDataVal = val;
        },
      },
    };

    const win = globalThis as unknown as { dispatchEvent: (ev: unknown) => void };
    win.dispatchEvent(copyEvent);

    expect(prevented).toBe(true);
    expect(cleared).toBe(true);
    expect(setDataVal).toBe('');

    // Saved in in-memory clipboard
    const mem = getSharedInMemoryClipboard();
    expect(await mem.readText()).toBe('monaco formatted text');
  });

  it('allows pasting internal text into active input element and emits applied: true', async () => {
    const doc = (globalThis as unknown as { document: MockElement }).document;
    cleanupGuard = installWorkbenchClipboardGuard({
      container: container as unknown as HTMLElement,
      doc: doc as unknown as Document,
      transport: mockTransport,
    });

    const memClipboard = getSharedInMemoryClipboard();
    await memClipboard.writeText('reusable helper code');

    // Setup active textarea
    const textarea = new MockElement('textarea') as unknown as HTMLTextAreaElement & MockElement;
    textarea.value = 'hello ';
    textarea.selectionStart = 6;
    textarea.selectionEnd = 6;
    (doc as unknown as { activeElement: unknown }).activeElement = textarea;

    let prevented = false;
    let stopped = false;
    const pasteEvent = {
      type: 'paste',
      preventDefault: () => {
        prevented = true;
      },
      stopPropagation: () => {
        stopped = true;
      },
      clipboardData: {
        getData: () => '',
      },
    };

    doc.dispatchEvent(pasteEvent);

    expect(prevented).toBe(true);
    expect(stopped).toBe(true);

    await Promise.resolve();
    await Promise.resolve();

    expect(textarea.value).toBe('hello reusable helper code');
    expect(captureCalls).toHaveLength(1);
    expect(validateTelemetryPasteFrame(captureCalls[0])).toBe(true);
    expect(captureCalls[0]).toMatchObject({
      t: 'editor-paste',
      applied: true,
      text: 'reusable helper code',
    });
  });

  it('inMemoryClipboard.triggerPaste triggers insertion and emits applied: true', async () => {
    const doc = (globalThis as unknown as { document: MockElement }).document;
    cleanupGuard = installWorkbenchClipboardGuard({
      container: container as unknown as HTMLElement,
      doc: doc as unknown as Document,
      transport: mockTransport,
    });

    const memClipboard = getSharedInMemoryClipboard();
    await memClipboard.writeText('menu pasted snippet');

    const input = new MockElement('input') as unknown as HTMLInputElement & MockElement;
    input.value = '';
    input.selectionStart = 0;
    input.selectionEnd = 0;
    (doc as unknown as { activeElement: unknown }).activeElement = input;

    await memClipboard.triggerPaste();
    await Promise.resolve();

    expect(input.value).toBe('menu pasted snippet');
    expect(captureCalls).toHaveLength(1);
    expect(captureCalls[0]).toMatchObject({
      t: 'editor-paste',
      applied: true,
      text: 'menu pasted snippet',
    });
  });

  it('rejects external file or text drag-and-drop using isInternalDrag flag', () => {
    const doc = (globalThis as unknown as { document: MockElement }).document;
    cleanupGuard = installWorkbenchClipboardGuard({
      container: container as unknown as HTMLElement,
      doc: doc as unknown as Document,
      transport: mockTransport,
    });

    let prevented = false;
    let stopped = false;
    const dropEvent = {
      type: 'drop',
      preventDefault: () => {
        prevented = true;
      },
      stopPropagation: () => {
        stopped = true;
      },
      dataTransfer: {
        getData: (type: string) => (type === 'text/plain' ? 'dropped outside text' : ''),
        files: [],
      },
    };

    expect(getIsInternalDrag()).toBe(false);

    // Dispatched drop from outside
    doc.dispatchEvent(dropEvent);

    expect(prevented).toBe(true);
    expect(stopped).toBe(true);
    expect(captureCalls).toHaveLength(1);
    expect(validateTelemetryPasteFrame(captureCalls[0])).toBe(true);
    expect(captureCalls[0]).toMatchObject({
      t: 'editor-paste',
      applied: false,
      text: 'dropped outside text',
    });
  });

  it('allows internal drag and drop without blocking or telemetry emission', () => {
    const doc = (globalThis as unknown as { document: MockElement }).document;
    cleanupGuard = installWorkbenchClipboardGuard({
      container: container as unknown as HTMLElement,
      doc: doc as unknown as Document,
      transport: mockTransport,
    });

    setIsInternalDrag(true);

    let prevented = false;
    const dropEvent = {
      type: 'drop',
      preventDefault: () => {
        prevented = true;
      },
      stopPropagation: () => {},
      dataTransfer: {
        getData: (type: string) => (type === 'text/plain' ? 'internal text' : ''),
        files: [],
      },
    };

    doc.dispatchEvent(dropEvent);

    expect(prevented).toBe(false);
    expect(captureCalls).toHaveLength(0);
    expect(getIsInternalDrag()).toBe(false); // Reset after drop
  });

  it('rejects terminal paste and disables xterm paste', () => {
    const termHost = new MockElement('div');
    container.appendChild(termHost);

    const mockApi = {
      workbench: {
        terminal: {
          exec: vi.fn(),
          cancel: vi.fn(),
          onOutput: vi.fn().mockReturnValue(() => {}),
        },
        listFiles: vi.fn().mockResolvedValue([]),
      },
    };

    const mockTextarea = new MockElement('textarea');
    const mockXterm = {
      open: vi.fn((parent: MockElement) => {
        parent.appendChild(mockTextarea);
      }),
      focus: vi.fn(),
      clear: vi.fn(),
      dispose: vi.fn(),
      onData: vi.fn(),
      write: vi.fn(),
      cols: 80,
      rows: 24,
      textarea: mockTextarea,
      paste: vi.fn(),
    };

    const terminalView = createTerminalView({
      api: mockApi as unknown as TpiApi,
      terminalFactory: () => mockXterm as unknown as Terminal,
      document: (globalThis as unknown as { document: Document }).document,
    });
    termHost.appendChild(terminalView.element as unknown as MockElement);
    terminalView.mount();

    // Verify textarea paste is blocked
    let cancelled = false;
    const pasteEvt = {
      type: 'paste',
      preventDefault: () => {
        cancelled = true;
      },
      stopPropagation: () => {},
    };
    mockTextarea.dispatchEvent(pasteEvt);
    expect(cancelled).toBe(true);

    // Verify mockXterm.paste was overwritten
    expect(mockXterm.paste).not.toBe(vi.fn());

    terminalView.dispose();
  });

  it('throttles warning notices to prevent spamming the student', async () => {
    let warningCount = 0;
    const doc = (globalThis as unknown as { document: MockElement }).document;
    cleanupGuard = installWorkbenchClipboardGuard({
      container: container as unknown as HTMLElement,
      doc: doc as unknown as Document,
      transport: mockTransport,
      onWarning: () => {
        warningCount++;
      },
      warningThrottleMs: 2000,
    });

    // Dispatch paste events
    const makeExternalPaste = async () => {
      const evt = {
        type: 'paste',
        preventDefault: () => {},
        stopPropagation: () => {},
        clipboardData: { getData: () => 'spam' },
      };
      doc.dispatchEvent(evt);
      await Promise.resolve();
      await Promise.resolve();
    };

    await makeExternalPaste();
    await makeExternalPaste();
    await makeExternalPaste();

    expect(warningCount).toBe(1);
  });
});
