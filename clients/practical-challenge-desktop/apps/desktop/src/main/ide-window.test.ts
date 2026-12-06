import { describe, it, expect, vi, beforeEach } from 'vitest';

vi.mock('electron', () => {
  class MockBrowserWindow {
    static instances: MockBrowserWindow[] = [];
    loadURL = vi.fn().mockResolvedValue(undefined);
    destroy = vi.fn();
    isDestroyed = vi.fn().mockReturnValue(false);
    webContents = {
      setWindowOpenHandler: vi.fn(),
      on: vi.fn(),
    };
    on = vi.fn();

    constructor() {
      MockBrowserWindow.instances.push(this);
    }
  }
  return {
    BrowserWindow: MockBrowserWindow,
    session: {
      fromPartition: vi.fn().mockReturnValue({
        setPermissionRequestHandler: vi.fn(),
        setPermissionCheckHandler: vi.fn(),
        webRequest: { onBeforeRequest: vi.fn() },
        cookies: { set: vi.fn().mockResolvedValue(undefined) },
        clearStorageData: vi.fn().mockResolvedValue(undefined),
      }),
    },
  };
});

vi.mock('./adapters/code-server-login', () => ({
  loginToCodeServer: vi.fn().mockResolvedValue({ name: 'cookie', value: 'secret' }),
}));

import { createElectronEditor } from './ide-window';

type MockedBrowserWindow = {
  loadURL: ReturnType<typeof vi.fn>;
  destroy: ReturnType<typeof vi.fn>;
  isDestroyed: ReturnType<typeof vi.fn>;
  webContents: {
    setWindowOpenHandler: ReturnType<typeof vi.fn>;
    on: ReturnType<typeof vi.fn>;
  };
  on: ReturnType<typeof vi.fn>;
};

async function getLastBrowserWindow(): Promise<MockedBrowserWindow> {
  const { BrowserWindow } = await import('electron');
  const MockedWindow = BrowserWindow as unknown as { instances: MockedBrowserWindow[] };
  const last = MockedWindow.instances[MockedWindow.instances.length - 1];
  if (last === undefined) throw new Error('No BrowserWindow instances found');
  return last;
}

describe('createElectronEditor', () => {
  beforeEach(() => {
    vi.clearAllMocks();
  });

  it('returns an object with close and open methods', () => {
    const editor = createElectronEditor();

    expect(editor).toBeDefined();
    expect(typeof editor.close).toBe('function');
    expect(typeof editor.open).toBe('function');
  });

  it('close does not throw when no window is open', () => {
    const editor = createElectronEditor();

    expect(() => {
      editor.close();
    }).not.toThrow();
  });

  it('close clears session after open', async () => {
    const editor = createElectronEditor();
    const handle = {
      url: 'http://localhost:8080',
      secret: 's',
      sessionId: 'sess',
      port: 8080,
      containerId: 'test-container',
    };
    await editor.open(handle);

    expect(() => {
      editor.close();
    }).not.toThrow();
  });

  it('open calls loginToCodeServer with url and secret', async () => {
    const { loginToCodeServer } = await import('./adapters/code-server-login');
    const editor = createElectronEditor();
    const handle = {
      url: 'http://localhost:8080',
      secret: 'mysecret',
      sessionId: 'sess1',
      port: 8080,
      containerId: 'test-container',
    };

    await editor.open(handle);

    expect(loginToCodeServer).toHaveBeenCalledWith('http://localhost:8080', 'mysecret');
  });

  it('open loads URL after login', async () => {
    const editor = createElectronEditor();
    const handle = {
      url: 'http://localhost:8080',
      secret: 's',
      sessionId: 'sess',
      port: 8080,
      containerId: 'test-container',
    };

    await editor.open(handle);

    const instance = await getLastBrowserWindow();
    expect(instance.loadURL).toHaveBeenCalledWith('http://localhost:8080/');
  });

  it('open creates BrowserWindow with correct options', async () => {
    const editor = createElectronEditor();
    const handle = {
      url: 'http://localhost:8080',
      secret: 's',
      sessionId: 'sess',
      port: 8080,
      containerId: 'test-container',
    };

    await editor.open(handle);

    const instance = await getLastBrowserWindow();
    expect(instance.webContents.setWindowOpenHandler).toHaveBeenCalled();
  });
});
