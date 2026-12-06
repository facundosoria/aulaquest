import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { Terminal } from '@xterm/xterm';
import type { TpiApi } from '../../../../shared/ipc';
import { setupTestDom } from '../../panels/test-dom';
import { createTerminalView } from './terminal-view';

vi.mock('@xterm/xterm/css/xterm.css', () => ({}));

describe('createTerminalView', () => {
  let restoreDom: (() => void) | undefined;
  const xterm = {
    open: vi.fn(),
    write: vi.fn(),
    clear: vi.fn(),
    dispose: vi.fn(),
    focus: vi.fn(),
    onData: vi.fn(() => ({ dispose: vi.fn() })),
  };
  const api = {
    workbench: {
      terminal: { exec: vi.fn(), cancel: vi.fn(), onOutput: vi.fn(() => vi.fn()) },
      listFiles: vi.fn().mockResolvedValue([]),
    },
  } as unknown as TpiApi;

  beforeEach(() => {
    restoreDom = setupTestDom();
    vi.clearAllMocks();
  });

  afterEach(() => {
    restoreDom?.();
  });

  const create = () =>
    createTerminalView({ api, terminalFactory: () => xterm as unknown as Terminal });

  it('gives a sized element and does not open xterm until it is mounted', () => {
    const view = create();

    expect(view.element.className).toBe('tpi-terminal-view');
    expect(view.element.style.height).toBe('100%');
    expect(xterm.open).not.toHaveBeenCalled();
  });

  it('opens xterm inside its own element on mount and forwards focus and dispose', () => {
    const view = create();

    view.mount();
    view.focus();
    view.dispose();

    expect(xterm.open).toHaveBeenCalledWith(view.element);
    expect(xterm.focus).toHaveBeenCalledTimes(1);
    expect(xterm.dispose).toHaveBeenCalledTimes(1);
  });
});
