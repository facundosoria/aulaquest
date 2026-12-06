import { resolve } from 'node:path';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
const fake = vi.hoisted(() => {
  class Emitter {
    listeners = new Map<string, ((...args: unknown[]) => void)[]>();
    on(name: string, listener: (...args: unknown[]) => void) {
      this.listeners.set(name, [...(this.listeners.get(name) ?? []), listener]);
      return this;
    }
    emit(name: string, ...args: unknown[]) {
      for (const listener of this.listeners.get(name) ?? []) listener(...args);
    }
  }
  class Contents extends Emitter {
    mainFrame = {};
    destroyed = false;
    url = '';
    focused = false;
    loadURL = vi.fn((url: string) => {
      this.url = url;
      return Promise.resolve();
    });
    loadFile = vi.fn(async (path: string) => {
      const { pathToFileURL } = await import('node:url');
      this.url = pathToFileURL(path).href;
    });
    send = vi.fn();
    reload = vi.fn();
    setWindowOpenHandler = vi.fn();
    setDevToolsWebContents = vi.fn();
    insertCSS = vi.fn(() => Promise.resolve('css-key'));
    openDevTools = vi.fn();
    closeDevTools = vi.fn();
    focus() {
      this.focused = true;
    }
    isDestroyed() {
      return this.destroyed;
    }
    close() {
      this.destroyed = true;
    }
    getURL() {
      return this.url;
    }
  }
  const views: View[] = [];
  class View {
    webContents = new Contents();
    setBounds = vi.fn();
    setVisible = vi.fn();
    constructor(public options: { webPreferences: { preload?: string } }) {
      views.push(this);
    }
  }
  const windows: Window[] = [];
  class Window extends Emitter {
    contentView = { addChildView: vi.fn(), removeChildView: vi.fn() };
    destroyed = false;
    constructor() {
      super();
      windows.push(this);
    }
    bounds = { width: 1000, height: 700 };
    getContentBounds() {
      return { ...this.bounds };
    }
    show = vi.fn();
    focus = vi.fn();
    isDestroyed() {
      return this.destroyed;
    }
    destroy() {
      this.destroyed = true;
      this.emit('closed');
    }
  }
  const makeSession = () => ({
    setPermissionRequestHandler: vi.fn(),
    setPermissionCheckHandler: vi.fn(),
    webRequest: { onBeforeRequest: vi.fn() },
    cookies: { set: vi.fn() },
    clearStorageData: vi.fn(() => Promise.resolve()),
  });
  const sessions: ReturnType<typeof makeSession>[] = [];
  const handlers = new Map<
    string,
    (
      event: { sender: Contents | undefined; senderFrame?: object },
      action?: unknown,
      id?: unknown,
    ) => unknown
  >();
  return { View, Window, views, windows, sessions, handlers, makeSession };
});
vi.mock('electron', () => ({
  BaseWindow: fake.Window,
  WebContentsView: fake.View,
  ipcMain: {
    handle: (
      channel: string,
      listener: (
        event: {
          sender: InstanceType<typeof fake.View>['webContents'] | undefined;
          senderFrame?: object;
        },
        action?: unknown,
      ) => unknown,
    ) => fake.handlers.set(channel, listener),
    removeHandler: (channel: string) => fake.handlers.delete(channel),
  },
  session: {
    fromPartition: vi.fn(() => {
      const ses = fake.makeSession();
      fake.sessions.push(ses);
      return ses;
    }),
  },
}));
vi.mock('./adapters/code-server-login', () => ({
  loginToCodeServer: vi.fn(() => Promise.resolve({ name: 'cookie', value: 'private' })),
}));
import {
  createIntegratedEditorWindow,
  hasPreviewTab,
  resolveShellTarget,
} from './integrated-editor-window';
import type { DeadlineSubmissionView } from '../shared/ipc';
describe('resolveShellTarget', () => {
  it('uses the dev server entry when one is provided', () => {
    expect(resolveShellTarget('C:/out/editor-shell.html', 'http://localhost:5173')).toEqual({
      kind: 'url',
      url: 'http://localhost:5173/editor-shell.html',
    });
    expect(resolveShellTarget('C:/out/editor-shell.html', 'http://localhost:5173/').url).toBe(
      'http://localhost:5173/editor-shell.html',
    );
  });
  it('falls back to the packaged file URL without a dev server', () => {
    const target = resolveShellTarget('C:/out/editor-shell.html');
    expect(target.kind).toBe('file');
    expect(target.url).toMatch(/^file:\/\/\/.*editor-shell\.html$/);
  });
});
function at<T>(items: T[], index: number): T {
  const value = items[index];
  if (value === undefined) throw new Error('Missing mock');
  return value;
}
/** The tab of a frontend dev server named `web`, the id every single-frontend test uses. */
const WEB_TAB = {
  id: 'preview:web',
  alias: 'web',
  kind: 'frontend' as const,
  order: 0,
  swagger: false,
};
const handle = {
  url: 'http://localhost:8080',
  secret: 'secret',
  sessionId: 's',
  port: 8080,
  containerId: 'c',
};
const options = () => ({
  shellFile: resolve('shell.html'),
  shellPreload: '/preload.cjs',
  onClosePreview: vi.fn(),
});
describe('integrated editor composition', () => {
  beforeEach(() => {
    fake.views.length = 0;
    fake.windows.length = 0;
    fake.sessions.length = 0;
    fake.handlers.clear();
  });
  it('loads the route a declared preview path names, and the root when none is declared', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    await editor.showPreview({
      url: 'http://localhost:4200',
      sessionId: 's',
      port: 4200,
      tab: WEB_TAB,
    });
    const page = at(fake.views, 2).webContents;
    expect(page.loadURL).toHaveBeenCalledWith('http://localhost:4200/');
    await editor.showPreview({
      url: 'http://localhost:4200',
      sessionId: 's',
      port: 4200,
      path: '/swagger-ui/index.html',
      tab: WEB_TAB,
    });
    expect(page.loadURL).toHaveBeenCalledWith('http://localhost:4200/swagger-ui/index.html');
    editor.close();
  });
  it('refuses a preview path that could leave the preview origin', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    await expect(
      editor.showPreview({
        url: 'http://localhost:4200',
        sessionId: 's',
        port: 4200,
        path: 'https://evil.example/x',
        tab: WEB_TAB,
      }),
    ).rejects.toThrow('Invalid preview path');
    expect(fake.views).toHaveLength(2);
    editor.close();
  });
  it('reopening the live editor preserves the frontend page and selection', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    await editor.showPreview({
      url: 'http://localhost:4200',
      sessionId: 's',
      port: 4200,
      tab: WEB_TAB,
    });
    editor.select('ide');
    const page = at(fake.views, 2).webContents;
    await editor.open(handle);
    expect(page.destroyed).toBe(false);
    expect(fake.windows).toHaveLength(1);
    expect(editor.state()).toMatchObject({ selected: 'ide' });
    expect(hasPreviewTab(editor.state())).toBe(true);
    editor.close();
  });
  it('disposes pending first navigation on startup error and reserves visible recovery space', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    const pending = editor.showPreview({
      url: 'http://localhost:4200',
      sessionId: 's',
      port: 4200,
      tab: WEB_TAB,
    });
    editor.setStatus('error', 'Vuelve a iniciar el frontend desde la terminal.', 'preview:web');
    expect(at(fake.views, 2).webContents.destroyed).toBe(true);
    expect(at(fake.views, 1).setBounds).toHaveBeenLastCalledWith({
      x: 0,
      y: 144,
      width: 1000,
      height: 556,
    });
    await pending;
    expect(editor.state()).toMatchObject({ selected: 'ide', status: 'error' });
    expect(hasPreviewTab(editor.state())).toBe(false);
    editor.close();
  });
  it('creates one window, a trusted shell and isolated authenticated IDE without a privileged preload', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    expect(fake.windows).toHaveLength(1);
    expect(fake.views).toHaveLength(2);
    expect(at(fake.views, 0).options.webPreferences.preload).toBe('/preload.cjs');
    expect(at(fake.views, 1).options.webPreferences).toMatchObject({
      sandbox: true,
      nodeIntegration: false,
    });
    expect(at(fake.views, 1).options.webPreferences.preload).toBeUndefined();
    expect(at(fake.sessions, 1).cookies.set).toHaveBeenCalledWith(
      expect.objectContaining({ value: 'private', httpOnly: true }),
    );
    editor.close();
    expect(fake.views.every((v) => v.webContents.destroyed)).toBe(true);
  });
  it('opens the editor window in SQL mode with the shell alone, no code-server and a logged decision', async () => {
    const log = { info: vi.fn() };
    const editor = createIntegratedEditorWindow({
      ...options(),
      editorMode: () => Promise.resolve('sql'),
      log,
    });
    await editor.open(handle);
    expect(fake.windows).toHaveLength(1);
    expect(fake.views).toHaveLength(1);
    expect(at(fake.views, 0).options.webPreferences.preload).toBe('/preload.cjs');
    expect(at(fake.views, 0).webContents.loadFile).toHaveBeenCalledWith(resolve('shell.html'));
    expect(at(fake.views, 0).webContents.loadURL).not.toHaveBeenCalled();
    expect(fake.sessions.every((s) => s.cookies.set.mock.calls.length === 0)).toBe(true);
    expect(editor.state()).toMatchObject({ sqlMode: true });
    expect(log.info).toHaveBeenCalledWith(
      'editor window mode',
      expect.objectContaining({ mode: 'sql' }),
    );
    editor.close();
  });
  it('focuses the same SQL editor window when it is opened again', async () => {
    const editor = createIntegratedEditorWindow({
      ...options(),
      editorMode: () => Promise.resolve('sql'),
    });
    await editor.open(handle);
    await editor.open(handle);
    expect(fake.windows).toHaveLength(1);
    expect(at(fake.windows, 0).show).toHaveBeenCalled();
    expect(fake.views).toHaveLength(1);
    expect(editor.state().sqlMode).toBe(true);
    editor.close();
  });
  it('loads code-server for a workspace session, unchanged', async () => {
    const log = { info: vi.fn() };
    const editor = createIntegratedEditorWindow({
      ...options(),
      editorMode: () => Promise.resolve('code-server'),
      log,
    });
    await editor.open(handle);
    expect(fake.views).toHaveLength(2);
    expect(at(fake.views, 1).webContents.loadURL).toHaveBeenCalledWith('http://localhost:8080/');
    expect(editor.state().sqlMode).toBeUndefined();
    expect(log.info).toHaveBeenCalledWith(
      'editor window mode',
      expect.objectContaining({ mode: 'code-server' }),
    );
    editor.close();
  });
  it('shows startup without a tab and creates/reuses one preview only on explicit presentation', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    editor.setStatus('starting', undefined, 'preview:web');
    expect(editor.state()).toEqual({
      selected: 'ide',
      status: 'starting',
      error: null,
    });
    await editor.showPreview({
      url: 'http://localhost:4200',
      sessionId: 's',
      port: 4200,
      tab: WEB_TAB,
    });
    const page = at(fake.views, 2);
    editor.select('ide');
    editor.setStatus('error', undefined, 'preview:web');
    expect(editor.state().selected).toBe('ide');
    await editor.showPreview({
      url: 'http://localhost:4201',
      sessionId: 's',
      port: 4201,
      tab: WEB_TAB,
    });
    expect(fake.views).toHaveLength(3);
    expect(at(fake.views, 2)).toBe(page);
    expect(editor.state().selected).toBe('preview:web');
    editor.close();
  });
  it('hides the Extensions view of the IDE on every load and swallows its shortcut', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    const ide = at(fake.views, 1).webContents;
    ide.emit('dom-ready');
    expect(ide.insertCSS).toHaveBeenCalledWith(expect.stringContaining('.extensions-viewlet'), {
      cssOrigin: 'user',
    });
    ide.emit('dom-ready');
    expect(ide.insertCSS).toHaveBeenCalledTimes(2);
    const blocked = { preventDefault: vi.fn() };
    ide.emit('before-input-event', blocked, {
      type: 'keyDown',
      key: 'X',
      control: true,
      shift: true,
    });
    expect(blocked.preventDefault).toHaveBeenCalled();
    const allowed = { preventDefault: vi.fn() };
    ide.emit('before-input-event', allowed, {
      type: 'keyDown',
      key: 'E',
      control: true,
      shift: true,
    });
    expect(allowed.preventDefault).not.toHaveBeenCalled();
    editor.close();
  });
  it('preserves page/tools while hidden and routes F12 only for selected preview and its tools', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    await editor.showPreview({
      url: 'http://localhost:4200',
      sessionId: 's',
      port: 4200,
      tab: WEB_TAB,
    });
    const page = at(fake.views, 2).webContents;
    const event = { preventDefault: vi.fn() };
    page.emit('before-input-event', event, { type: 'keyDown', key: 'F12' });
    const tools = at(fake.views, 3).webContents;
    expect(tools.loadURL).not.toHaveBeenCalled();
    expect(page.setDevToolsWebContents).toHaveBeenCalledWith(tools);
    expect(page.openDevTools).toHaveBeenCalledWith({ mode: 'detach', activate: true });
    editor.select('ide');
    expect(page.destroyed).toBe(false);
    expect(tools.destroyed).toBe(false);
    event.preventDefault.mockClear();
    page.emit('before-input-event', event, { type: 'keyDown', key: 'F12' });
    expect(event.preventDefault).not.toHaveBeenCalled();
    editor.select('preview:web');
    tools.emit('before-input-event', event, { type: 'keyDown', key: 'F12' });
    expect(page.closeDevTools).toHaveBeenCalled();
    editor.removePreview('preview:web');
    expect(page.destroyed).toBe(true);
    expect(tools.destroyed).toBe(true);
    expect(editor.state().selected).toBe('ide');
    editor.close();
  });
  it('validates shell contents, frame, URL and closed action domain before invoking callbacks', async () => {
    const opts = options();
    const editor = createIntegratedEditorWindow(opts);
    await editor.open(handle);
    const shell = at(fake.views, 0).webContents;
    const command = fake.handlers.get('editor-shell:command');
    if (command === undefined) throw new Error('Missing command handler');
    await editor.showPreview({
      url: 'http://localhost:4200',
      sessionId: 's',
      port: 4200,
      tab: WEB_TAB,
    });
    expect(() => command({ sender: at(fake.views, 1).webContents }, 'close')).toThrow();
    expect(() => command({ sender: shell, senderFrame: {} }, 'close')).toThrow();
    expect(() => command({ sender: shell, senderFrame: shell.mainFrame }, 'http://evil')).toThrow();
    command({ sender: shell, senderFrame: shell.mainFrame }, 'close');
    expect(opts.onClosePreview).toHaveBeenCalledOnce();
    expect(opts.onClosePreview).toHaveBeenCalledWith('preview:web');
    editor.close();
    expect(fake.handlers.size).toBe(0);
  });
  it('loads the shell from the dev server and pins that same URL for IPC validation', async () => {
    const editor = createIntegratedEditorWindow({
      ...options(),
      devServerUrl: 'http://localhost:5173/',
    });
    await editor.open(handle);
    const shell = at(fake.views, 0).webContents;
    expect(shell.loadURL).toHaveBeenCalledWith('http://localhost:5173/editor-shell.html');
    expect(shell.loadFile).not.toHaveBeenCalled();
    const read = fake.handlers.get('editor-shell:read');
    if (read === undefined) throw new Error('Missing read handler');
    expect(() => read({ sender: shell, senderFrame: shell.mainFrame })).not.toThrow();
    editor.close();
  });
  it('rejects foreign-session preview and releases resources on parent close', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    await expect(
      editor.showPreview({
        url: 'http://localhost:4200',
        sessionId: 'other',
        port: 4200,
        tab: WEB_TAB,
      }),
    ).rejects.toThrow();
    at(fake.windows, 0).emit('closed');
    expect(fake.views.every((v) => v.webContents.destroyed)).toBe(true);
    expect(fake.handlers.size).toBe(0);
  });
  it('invalidates late navigation completion and clears preview storage without closing the IDE', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    await editor.showPreview({
      url: 'http://localhost:4200',
      sessionId: 's',
      port: 4200,
      tab: WEB_TAB,
    });
    const page = at(fake.views, 2).webContents;
    let finish = (): void => {};
    const loaded = new Promise<void>((resolve) => {
      finish = resolve;
    });
    page.loadURL.mockImplementationOnce(() => loaded);
    const pending = editor.showPreview({
      url: 'http://localhost:4200',
      sessionId: 's',
      port: 4200,
      tab: WEB_TAB,
    });
    editor.removePreview('preview:web');
    finish();
    await pending;
    expect(editor.state()).toEqual({
      selected: 'ide',
      status: 'idle',
      error: null,
    });
    expect(at(fake.views, 1).webContents.destroyed).toBe(false);
    expect(at(fake.sessions, 2).clearStorageData).toHaveBeenCalledOnce();
    editor.close();
  });
  it('keeps native body/tools below the strip and reloads only the live preview', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    await editor.showPreview({
      url: 'http://localhost:4200',
      sessionId: 's',
      port: 4200,
      tab: WEB_TAB,
    });
    const page = at(fake.views, 2).webContents;
    page.emit('before-input-event', { preventDefault: vi.fn() }, { type: 'keyDown', key: 'F12' });
    expect(at(fake.views, 2).setBounds).toHaveBeenLastCalledWith({
      x: 0,
      y: 48,
      width: 512,
      height: 652,
    });
    expect(at(fake.views, 3).setBounds).toHaveBeenLastCalledWith({
      x: 520,
      y: 48,
      width: 480,
      height: 652,
    });
    const command = fake.handlers.get('editor-shell:command');
    if (command === undefined) throw new Error('Missing handler');
    const shell = at(fake.views, 0).webContents;
    command({ sender: shell, senderFrame: shell.mainFrame }, 'reload');
    expect(page.reload).toHaveBeenCalledOnce();
    expect(at(fake.views, 1).webContents.reload).not.toHaveBeenCalled();
    editor.setStatus('error', undefined, 'preview:web');
    command({ sender: shell, senderFrame: shell.mainFrame }, 'reload');
    expect(page.reload).toHaveBeenCalledOnce();
    editor.close();
  });
  it('words the shell in the language of the student and follows a change', async () => {
    const editor = createIntegratedEditorWindow({ ...options(), locale: () => 'pt' });
    await editor.open(handle);
    const shell = at(fake.views, 0).webContents;
    const read = fake.handlers.get('editor-shell:read');
    if (read === undefined) throw new Error('Missing handler');
    expect(read({ sender: shell, senderFrame: shell.mainFrame })).toMatchObject({
      locale: 'pt',
      languagePending: false,
    });

    editor.setLocale('en');

    expect(shell.send).toHaveBeenLastCalledWith(
      'editor-shell:state',
      expect.objectContaining({ locale: 'en', languagePending: false }),
    );
    editor.close();
  });

  it('sends the time left on the attempt, measured against the server clock', async () => {
    const deadline = vi.fn(() => Promise.resolve('2026-10-03T14:00:00.000Z'));
    let serverNow = Date.parse('2026-10-03T13:00:00.000Z');
    const editor = createIntegratedEditorWindow({
      ...options(),
      attemptClock: { deadline, serverNowMs: () => serverNow },
    });
    await editor.open(handle);
    const shell = at(fake.views, 0).webContents;
    const read = fake.handlers.get('editor-shell:read');
    if (read === undefined) throw new Error('Missing handler');
    expect(read({ sender: shell, senderFrame: shell.mainFrame })).toMatchObject({
      remainingMs: 3_600_000,
    });

    serverNow += 60_000;
    editor.setLocale('en');
    expect(shell.send).toHaveBeenLastCalledWith(
      'editor-shell:state',
      expect.objectContaining({ remainingMs: 3_540_000 }),
    );

    // Reopening the live editor reads the deadline again (an activation may have moved it).
    deadline.mockResolvedValueOnce('2026-10-03T15:00:00.000Z');
    await editor.open(handle);
    expect(shell.send).toHaveBeenLastCalledWith(
      'editor-shell:state',
      expect.objectContaining({ remainingMs: 7_140_000 }),
    );
    editor.close();
  });

  it('snapshot carries lateDelivery when the clock accepts it', async () => {
    const editor = createIntegratedEditorWindow({
      ...options(),
      attemptClock: {
        deadline: () => Promise.resolve('2026-10-03T14:00:00.000Z'),
        serverNowMs: () => Date.parse('2026-10-03T15:00:00.000Z'),
        acceptsLateDelivery: () => Promise.resolve(true),
      },
    });
    await editor.open(handle);
    const shell = at(fake.views, 0).webContents;
    const read = fake.handlers.get('editor-shell:read');
    if (read === undefined) throw new Error('Missing handler');
    expect(read({ sender: shell, senderFrame: shell.mainFrame })).toMatchObject({
      remainingMs: -3_600_000,
      lateDelivery: true,
    });
    editor.close();
  });

  it('snapshot leaves lateDelivery out when the clock does not accept it', async () => {
    const editor = createIntegratedEditorWindow({
      ...options(),
      attemptClock: {
        deadline: () => Promise.resolve('2026-10-03T14:00:00.000Z'),
        serverNowMs: () => Date.parse('2026-10-03T15:00:00.000Z'),
        acceptsLateDelivery: () => Promise.reject(new Error('storage')),
      },
    });
    await editor.open(handle);
    const shell = at(fake.views, 0).webContents;
    const read = fake.handlers.get('editor-shell:read');
    if (read === undefined) throw new Error('Missing handler');
    expect(read({ sender: shell, senderFrame: shell.mainFrame })).not.toHaveProperty(
      'lateDelivery',
    );
    editor.close();
  });

  it('keeps the countdown hidden while the app runs, even across a reopened editor', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    const shell = at(fake.views, 0).webContents;
    const command = fake.handlers.get('editor-shell:command');
    const read = fake.handlers.get('editor-shell:read');
    if (command === undefined || read === undefined) throw new Error('Missing handler');
    expect(read({ sender: shell, senderFrame: shell.mainFrame })).toMatchObject({
      countdownHidden: false,
    });

    command({ sender: shell, senderFrame: shell.mainFrame }, 'hide-countdown');
    expect(shell.send).toHaveBeenLastCalledWith(
      'editor-shell:state',
      expect.objectContaining({ countdownHidden: true }),
    );

    editor.close();
    await editor.open({ ...handle, containerId: 'c2' });
    const reopened = at(fake.views, 2).webContents;
    const readAgain = fake.handlers.get('editor-shell:read');
    if (readAgain === undefined) throw new Error('Missing handler');
    expect(readAgain({ sender: reopened, senderFrame: reopened.mainFrame })).toMatchObject({
      countdownHidden: true,
    });
    editor.close();
  });

  it.each([
    ['no deadline', () => Promise.resolve(undefined)],
    ['an invalid deadline', () => Promise.resolve('not a date')],
    ['a deadline that cannot be read', () => Promise.reject(new Error('storage'))],
  ])('shows no countdown with %s', async (_name, deadline) => {
    const editor = createIntegratedEditorWindow({
      ...options(),
      attemptClock: { deadline, serverNowMs: () => 0 },
    });
    await editor.open(handle);
    const shell = at(fake.views, 0).webContents;
    const read = fake.handlers.get('editor-shell:read');
    if (read === undefined) throw new Error('Missing handler');
    expect(read({ sender: shell, senderFrame: shell.mainFrame })).not.toHaveProperty('remainingMs');
    editor.close();
  });

  it('offers a reload when the IDE language changed, and reloads only the IDE page on request', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    await editor.showPreview({
      url: 'http://localhost:4200',
      sessionId: 's',
      port: 4200,
      tab: WEB_TAB,
    });
    const shell = at(fake.views, 0).webContents;
    const ide = at(fake.views, 1).webContents;
    const page = at(fake.views, 2).webContents;
    const command = fake.handlers.get('editor-shell:command');
    if (command === undefined) throw new Error('Missing handler');

    editor.setLocale('en');
    editor.languageChanged('en');
    expect(shell.send).toHaveBeenLastCalledWith(
      'editor-shell:state',
      expect.objectContaining({ languagePending: true }),
    );
    expect(ide.reload).not.toHaveBeenCalled();

    command({ sender: shell, senderFrame: shell.mainFrame }, 'reload-ide');

    expect(ide.reload).toHaveBeenCalledOnce();
    expect(page.reload).not.toHaveBeenCalled();
    expect(shell.send).toHaveBeenLastCalledWith(
      'editor-shell:state',
      expect.objectContaining({ languagePending: false }),
    );
    editor.close();
  });

  it('takes the reload notice away when the language goes back to the one the page loaded in', async () => {
    const editor = createIntegratedEditorWindow({ ...options(), locale: () => 'es' });
    await editor.open(handle);
    const shell = at(fake.views, 0).webContents;
    const ide = at(fake.views, 1).webContents;
    const command = fake.handlers.get('editor-shell:command');
    if (command === undefined) throw new Error('Missing handler');

    editor.setLocale('en');
    editor.languageChanged('en');
    editor.setLocale('pt');
    editor.languageChanged('pt-br');
    expect(shell.send).toHaveBeenLastCalledWith(
      'editor-shell:state',
      expect.objectContaining({ languagePending: true }),
    );

    editor.setLocale('es');
    editor.languageChanged('es');
    expect(shell.send).toHaveBeenLastCalledWith(
      'editor-shell:state',
      expect.objectContaining({ locale: 'es', languagePending: false }),
    );

    // After a reload in English, English is the language of the page: Spanish asks for a reload.
    editor.setLocale('en');
    editor.languageChanged('en');
    command({ sender: shell, senderFrame: shell.mainFrame }, 'reload-ide');
    editor.setLocale('es');
    editor.languageChanged('es');
    expect(ide.reload).toHaveBeenCalledOnce();
    expect(shell.send).toHaveBeenLastCalledWith(
      'editor-shell:state',
      expect.objectContaining({ languagePending: true }),
    );
    editor.close();
  });

  it('loads a new IDE page in the language its container was created with', async () => {
    const editor = createIntegratedEditorWindow({ ...options(), locale: () => 'es' });
    await editor.open({ ...handle, language: 'en' });
    const shell = at(fake.views, 0).webContents;

    // The page is English: the app's Spanish needs the IDE set to Spanish and a reload.
    editor.languageChanged('es');
    expect(shell.send).toHaveBeenLastCalledWith(
      'editor-shell:state',
      expect.objectContaining({ locale: 'es', languagePending: true }),
    );
    editor.languageChanged('en');
    expect(shell.send).toHaveBeenLastCalledWith(
      'editor-shell:state',
      expect.objectContaining({ languagePending: false }),
    );
    editor.close();
  });

  it('keeps the reload notice when the preview is closed: the IDE page was not reloaded', async () => {
    const editor = createIntegratedEditorWindow({ ...options(), locale: () => 'es' });
    await editor.open(handle);
    await editor.showPreview({
      url: 'http://localhost:4200',
      sessionId: 's',
      port: 4200,
      tab: WEB_TAB,
    });
    const shell = at(fake.views, 0).webContents;

    editor.setLocale('en');
    editor.languageChanged('en');
    editor.removePreview('preview:web');

    expect(shell.send).toHaveBeenLastCalledWith(
      'editor-shell:state',
      expect.objectContaining({ previews: [], languagePending: true }),
    );
    editor.close();
  });

  it('clamps trusted resize requests without recreating preview or tools', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    await editor.showPreview({
      url: 'http://localhost:4200',
      sessionId: 's',
      port: 4200,
      tab: WEB_TAB,
    });
    const page = at(fake.views, 2);
    page.webContents.emit(
      'before-input-event',
      { preventDefault: vi.fn() },
      { type: 'keyDown', key: 'F12' },
    );
    const tools = at(fake.views, 3);
    const resize = fake.handlers.get('editor-shell:resize-tools');
    if (resize === undefined) throw new Error('Missing resize handler');
    const shell = at(fake.views, 0).webContents;
    expect(() =>
      resize({ sender: tools.webContents, senderFrame: tools.webContents.mainFrame }, 300),
    ).toThrow();
    expect(() => resize({ sender: shell, senderFrame: shell.mainFrame }, Number.NaN)).toThrow();
    resize({ sender: shell, senderFrame: shell.mainFrame }, -1);
    expect(page.setBounds).toHaveBeenLastCalledWith({ x: 0, y: 48, width: 752, height: 652 });
    expect(tools.setBounds).toHaveBeenLastCalledWith({ x: 760, y: 48, width: 240, height: 652 });
    resize({ sender: shell, senderFrame: shell.mainFrame }, 5_000);
    expect(page.setBounds).toHaveBeenLastCalledWith({ x: 0, y: 48, width: 240, height: 652 });
    expect(tools.setBounds).toHaveBeenLastCalledWith({ x: 248, y: 48, width: 752, height: 652 });
    resize({ sender: shell, senderFrame: shell.mainFrame }, 300);
    expect(page.setBounds).toHaveBeenLastCalledWith({ x: 0, y: 48, width: 692, height: 652 });
    expect(tools.setBounds).toHaveBeenLastCalledWith({ x: 700, y: 48, width: 300, height: 652 });
    expect(page.webContents.destroyed).toBe(false);
    expect(tools.webContents.destroyed).toBe(false);

    tools.webContents.emit(
      'before-input-event',
      { preventDefault: vi.fn() },
      { type: 'keyDown', key: 'F12' },
    );
    expect(page.setBounds).toHaveBeenLastCalledWith({ x: 0, y: 48, width: 1000, height: 652 });
    page.webContents.emit(
      'before-input-event',
      { preventDefault: vi.fn() },
      { type: 'keyDown', key: 'F12' },
    );
    expect(tools.setBounds).toHaveBeenLastCalledWith({ x: 700, y: 48, width: 300, height: 652 });
    editor.close();
  });

  it('registers narrow api channels with the same sender, frame and URL validation', async () => {
    const api = {
      status: vi.fn(() =>
        Promise.resolve({ state: 'ready' as const, available: true, targets: [] }),
      ),
      endpoints: vi.fn(() => Promise.resolve({ kind: 'none' as const })),
      send: vi.fn(() =>
        Promise.resolve({
          ok: true,
          status: 200,
          statusText: 'OK',
          elapsedMs: 1,
          headers: [],
          body: '',
          truncated: false,
        }),
      ),
      cancel: vi.fn(() => Promise.resolve()),
      choose: vi.fn(() => Promise.resolve()),
      select: vi.fn(() => Promise.resolve()),
    };
    const editor = createIntegratedEditorWindow({ ...options(), api });
    await editor.open(handle);
    const shell = at(fake.views, 0).webContents;
    const status = fake.handlers.get('api:status');
    const send = fake.handlers.get('api:send');
    const cancel = fake.handlers.get('api:cancel');
    expect(status).toBeDefined();
    expect(() => status?.({ sender: at(fake.views, 1).webContents })).toThrow();
    expect(() => status?.({ sender: shell, senderFrame: {} })).toThrow();
    await status?.({ sender: shell, senderFrame: shell.mainFrame });
    expect(api.status).toHaveBeenCalledOnce();
    const request = { method: 'GET', path: '/x' };
    await send?.({ sender: shell, senderFrame: shell.mainFrame }, request);
    expect(api.send).toHaveBeenCalledWith(request);
    await cancel?.({ sender: shell, senderFrame: shell.mainFrame });
    expect(api.cancel).toHaveBeenCalledOnce();
    // El renderer sólo devuelve un id opaco, y sólo desde el shell confiable.
    const choose = fake.handlers.get('api:choose');
    expect(() => choose?.({ sender: at(fake.views, 1).webContents }, 'c1:8080')).toThrow();
    await choose?.({ sender: shell, senderFrame: shell.mainFrame }, 'c1:8080');
    expect(api.choose).toHaveBeenCalledWith('c1:8080');
    // Igual para el backend elegido: sólo el alias de un componente, sólo desde el shell confiable.
    const selectBackend = fake.handlers.get('api:select');
    expect(() => selectBackend?.({ sender: at(fake.views, 1).webContents }, 'api-java')).toThrow();
    await selectBackend?.({ sender: shell, senderFrame: shell.mainFrame }, 'api-java');
    expect(api.select).toHaveBeenCalledWith('api-java');
    editor.close();
    // Cerrar la ventana libera también el canal nuevo.
    expect(fake.handlers.size).toBe(0);
  });

  it('gates the api tab behind availability and hides native views when selected', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    const shell = at(fake.views, 0).webContents;
    const ide = at(fake.views, 1);
    editor.select('api');
    expect(editor.state().selected).toBe('ide');
    editor.publishApiState({
      status: { state: 'ready', available: true, targets: [] },
      discovery: { kind: 'none' },
    });
    editor.select('api');
    expect(editor.state().selected).toBe('api');
    expect(shell.send).toHaveBeenCalledWith('api:state', {
      status: { state: 'ready', available: true, targets: [] },
      discovery: { kind: 'none' },
    });
    expect(ide.setVisible).toHaveBeenLastCalledWith(false);
    editor.publishApiState({
      status: { state: 'idle', available: false, targets: [] },
      discovery: { kind: 'none' },
    });
    expect(editor.state().selected).toBe('ide');
    editor.close();
  });

  it('answers api channels with idle defaults when no controller is wired', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    const shell = at(fake.views, 0).webContents;
    const status = fake.handlers.get('api:status');
    const endpoints = fake.handlers.get('api:endpoints');
    const send = fake.handlers.get('api:send');
    await expect(status?.({ sender: shell, senderFrame: shell.mainFrame })).resolves.toEqual({
      state: 'idle',
      available: false,
      targets: [],
    });
    await expect(endpoints?.({ sender: shell, senderFrame: shell.mainFrame })).resolves.toEqual({
      kind: 'none',
    });
    await expect(
      send?.({ sender: shell, senderFrame: shell.mainFrame }, {}),
    ).resolves.toMatchObject({ ok: false, error: 'unavailable' });
    editor.close();
  });
});

describe('integrated editor preview telemetry', () => {
  beforeEach(() => {
    fake.views.length = 0;
    fake.windows.length = 0;
    fake.sessions.length = 0;
    fake.handlers.clear();
  });
  const telemetry = () => ({
    windowOpened: vi.fn(),
    windowClosed: vi.fn(),
    devtoolsOpened: vi.fn(),
    devtoolsClosed: vi.fn(),
    devtoolsConsoleCommand: vi.fn(),
    devtoolsHookUnavailable: vi.fn(),
    consoleMessage: vi.fn(),
    blocked: vi.fn(),
    flush: vi.fn(),
    settled: vi.fn(() => Promise.resolve()),
  });
  const withTelemetry = (reported: ReturnType<typeof telemetry>) => ({
    ...options(),
    telemetry: () => reported,
  });
  type RequestFilter = (
    details: { url: string },
    callback: (response: { cancel: boolean }) => void,
  ) => void;
  const requestFilter = (sessionIndex: number): RequestFilter => {
    const calls = at(fake.sessions, sessionIndex).webRequest.onBeforeRequest.mock
      .calls as unknown as [RequestFilter][];
    return at(calls, 0)[0];
  };
  const preview4200 = { url: 'http://localhost:4200', sessionId: 's', port: 4200, tab: WEB_TAB };

  it('reports the preview once when it is created, with the port the dev server listens on', async () => {
    const reported = telemetry();
    const editor = createIntegratedEditorWindow(withTelemetry(reported));
    await editor.open(handle);
    expect(reported.windowOpened).not.toHaveBeenCalled();
    await editor.showPreview({ ...preview4200, port: 51234, serverPort: 4200 });
    await editor.showPreview({ ...preview4200, port: 51235, serverPort: 4200 });
    expect(reported.windowOpened).toHaveBeenCalledTimes(1);
    expect(reported.windowOpened).toHaveBeenCalledWith(4200);
    editor.close();
  });

  it('falls back to the gateway port when the handle does not carry the server port', async () => {
    const reported = telemetry();
    const editor = createIntegratedEditorWindow(withTelemetry(reported));
    await editor.open(handle);
    await editor.showPreview(preview4200);
    expect(reported.windowOpened).toHaveBeenCalledWith(4200);
    editor.close();
  });

  it('forwards the docked developer tools and the console of the preview only', async () => {
    const reported = telemetry();
    const editor = createIntegratedEditorWindow(withTelemetry(reported));
    await editor.open(handle);
    await editor.showPreview(preview4200);
    const page = at(fake.views, 2).webContents;
    page.emit('devtools-opened');
    page.emit('console-message', {
      level: 'error',
      message: 'boom',
      sourceId: 'http://localhost:4200/main.js',
      lineNumber: 42,
    });
    page.emit('devtools-closed');
    expect(reported.devtoolsOpened).toHaveBeenCalledTimes(1);
    expect(reported.devtoolsClosed).toHaveBeenCalledTimes(1);
    expect(reported.consoleMessage).toHaveBeenCalledWith(
      'error',
      'boom',
      'http://localhost:4200/main.js',
      42,
    );
    at(fake.views, 1).webContents.emit('console-message', {
      level: 'error',
      message: 'ide noise',
      sourceId: 'x',
    });
    expect(reported.consoleMessage).toHaveBeenCalledTimes(1);
    editor.close();
  });

  it('reports a refused request of the preview but not an allowed one, and never the IDE', async () => {
    const reported = telemetry();
    const editor = createIntegratedEditorWindow(withTelemetry(reported));
    await editor.open(handle);
    await editor.showPreview(preview4200);
    const previewFilter = requestFilter(2);
    previewFilter({ url: 'http://localhost:4200/main.js' }, vi.fn());
    previewFilter({ url: 'https://evil.example/pixel.gif' }, vi.fn());
    expect(reported.blocked).toHaveBeenCalledTimes(1);
    expect(reported.blocked).toHaveBeenCalledWith('https://evil.example/pixel.gif');
    const answer = vi.fn();
    requestFilter(1)({ url: 'https://evil.example/ide' }, answer);
    expect(answer).toHaveBeenCalledWith({ cancel: true });
    expect(reported.blocked).toHaveBeenCalledTimes(1);
    editor.close();
  });

  it('reports a refused navigation and a popup of the preview, and still refuses them', async () => {
    const reported = telemetry();
    const editor = createIntegratedEditorWindow(withTelemetry(reported));
    await editor.open(handle);
    await editor.showPreview(preview4200);
    const page = at(fake.views, 2).webContents;
    const event = { preventDefault: vi.fn() };
    page.emit('will-navigate', event, 'http://localhost:4200/page');
    expect(event.preventDefault).not.toHaveBeenCalled();
    page.emit('will-navigate', event, 'https://evil.example/');
    expect(event.preventDefault).toHaveBeenCalledTimes(1);
    expect(reported.blocked).toHaveBeenCalledWith('https://evil.example/');
    const popup = at(
      page.setWindowOpenHandler.mock.calls as unknown as [
        (details: { url: string }) => { action: string },
      ][],
      0,
    )[0];
    expect(popup({ url: 'https://evil.example/popup' })).toEqual({ action: 'deny' });
    expect(reported.blocked).toHaveBeenCalledWith('https://evil.example/popup');
    editor.close();
  });

  it('reports the preview closed when it is removed, closed with the window or never presented', async () => {
    const removed = telemetry();
    const first = createIntegratedEditorWindow(withTelemetry(removed));
    await first.open(handle);
    await first.showPreview(preview4200);
    first.removePreview('preview:web');
    expect(removed.windowClosed).toHaveBeenCalledTimes(1);
    first.close();

    const closed = telemetry();
    const second = createIntegratedEditorWindow(withTelemetry(closed));
    await second.open(handle);
    await second.showPreview(preview4200);
    at(fake.windows, 1).emit('closed');
    expect(closed.windowClosed).toHaveBeenCalled();

    const idle = telemetry();
    const third = createIntegratedEditorWindow(withTelemetry(idle));
    await third.open(handle);
    third.removePreview('preview:web');
    expect(idle.windowOpened).not.toHaveBeenCalled();
    third.close();
  });

  it('reports the preview closed when a startup error discards it before it was presented', async () => {
    const failed = telemetry();
    const editor = createIntegratedEditorWindow(withTelemetry(failed));
    await editor.open(handle);
    const pending = editor.showPreview(preview4200);
    editor.setStatus('error', 'El frontend no inició.', 'preview:web');
    await pending;
    expect(failed.windowOpened).toHaveBeenCalledTimes(1);
    expect(failed.windowClosed).toHaveBeenCalledTimes(1);
    editor.close();
  });
});

describe('integrated editor window: layout follows the window size', () => {
  beforeEach(() => {
    fake.views.length = 0;
    fake.windows.length = 0;
    fake.sessions.length = 0;
    fake.handlers.clear();
    vi.useFakeTimers();
  });
  afterEach(() => {
    vi.useRealTimers();
  });
  const resizeTo = (width: number, height: number) => {
    at(fake.windows, 0).bounds = { width, height };
  };

  it.each([
    'resize',
    'resized',
    'maximize',
    'unmaximize',
    'restore',
    'enter-full-screen',
    'leave-full-screen',
  ])(
    'the shell and the IDE cover the whole area after "%s", with the API tab selected',
    async (event) => {
      const editor = createIntegratedEditorWindow(options());
      await editor.open(handle);
      editor.publishApiState({
        status: { state: 'ready', available: true, targets: [] },
        discovery: { kind: 'none' },
      });
      editor.select('api');
      const shell = at(fake.views, 0);
      const ide = at(fake.views, 1);
      expect(shell.setBounds).toHaveBeenLastCalledWith({ x: 0, y: 0, width: 1000, height: 700 });

      resizeTo(1600, 900);
      at(fake.windows, 0).emit(event);
      expect(shell.setBounds).toHaveBeenLastCalledWith({ x: 0, y: 0, width: 1600, height: 900 });
      expect(ide.setBounds).toHaveBeenLastCalledWith({ x: 0, y: 48, width: 1600, height: 852 });
      // Con la API seleccionada el IDE no se ve: no queda nada por detrás del panel.
      expect(ide.setVisible).toHaveBeenLastCalledWith(false);
      editor.close();
    },
  );

  it('reads the final size again once the window settles, when the event came with the old one', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    const shell = at(fake.views, 0);
    // El evento llega antes de que las medidas del contenido estén al día.
    at(fake.windows, 0).emit('resize');
    expect(shell.setBounds).toHaveBeenLastCalledWith({ x: 0, y: 0, width: 1000, height: 700 });
    resizeTo(1280, 800);
    vi.advanceTimersByTime(150);
    expect(shell.setBounds).toHaveBeenLastCalledWith({ x: 0, y: 0, width: 1280, height: 800 });
    editor.close();
  });

  it('does not lay out again after the window closed', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    const shell = at(fake.views, 0);
    at(fake.windows, 0).emit('resized');
    editor.close();
    const calls = shell.setBounds.mock.calls.length;
    resizeTo(2000, 1000);
    vi.advanceTimersByTime(500);
    expect(shell.setBounds.mock.calls.length).toBe(calls);
  });
});

describe('integrated editor window: tells when the API tab is shown', () => {
  beforeEach(() => {
    fake.views.length = 0;
    fake.windows.length = 0;
    fake.sessions.length = 0;
    fake.handlers.clear();
  });
  const available = {
    status: { state: 'ready' as const, available: true, targets: [] },
    discovery: { kind: 'none' as const },
  };

  it('reports it once when the tab is selected and once when another one is', async () => {
    const onApiTab = vi.fn();
    const editor = createIntegratedEditorWindow({ ...options(), onApiTab });
    await editor.open(handle);
    expect(onApiTab).not.toHaveBeenCalled();
    editor.publishApiState(available);
    editor.select('api');
    editor.select('api');
    expect(onApiTab.mock.calls).toEqual([[true]]);
    editor.select('ide');
    expect(onApiTab.mock.calls).toEqual([[true], [false]]);
    editor.close();
  });

  it('reports it hidden when the tab stops being available and when the window closes', async () => {
    const onApiTab = vi.fn();
    const editor = createIntegratedEditorWindow({ ...options(), onApiTab });
    await editor.open(handle);
    editor.publishApiState(available);
    editor.select('api');
    editor.publishApiState({
      status: { state: 'idle', available: false, targets: [] },
      discovery: { kind: 'none' },
    });
    expect(onApiTab).toHaveBeenLastCalledWith(false);

    editor.publishApiState(available);
    editor.select('api');
    expect(onApiTab).toHaveBeenLastCalledWith(true);
    editor.close();
    expect(onApiTab).toHaveBeenLastCalledWith(false);
  });

  it('works without a listener', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    editor.publishApiState(available);
    expect(() => {
      editor.select('api');
      editor.close();
    }).not.toThrow();
  });
});

describe('integrated editor window: one view per preview', () => {
  beforeEach(() => {
    fake.views.length = 0;
    fake.windows.length = 0;
    fake.sessions.length = 0;
    fake.handlers.clear();
  });
  const frontend = { url: 'http://localhost:4200', sessionId: 's', port: 4200, tab: WEB_TAB };
  const backend = (alias: string, port: number, order: number, path?: string) => ({
    url: `http://localhost:${String(port)}`,
    sessionId: 's',
    port,
    ...(path === undefined ? {} : { path }),
    tab: {
      id: `preview:${alias.toLowerCase()}`,
      alias,
      kind: 'backend' as const,
      order,
      swagger: path?.toLowerCase().includes('swagger') === true,
    },
  });
  const api = backend('api', 8081, 0, '/swagger-ui/index.html');
  const java = backend('java-backend', 8082, 1);
  const telemetryInstance = () => ({
    windowOpened: vi.fn(),
    windowClosed: vi.fn(),
    devtoolsOpened: vi.fn(),
    devtoolsClosed: vi.fn(),
    consoleMessage: vi.fn(),
    devtoolsConsoleCommand: vi.fn(),
    devtoolsHookUnavailable: vi.fn(),
    blocked: vi.fn(),
    flush: vi.fn(),
    settled: vi.fn(() => Promise.resolve()),
  });
  const command = (action: string, id?: unknown) => {
    const handler = fake.handlers.get('editor-shell:command');
    if (handler === undefined) throw new Error('Missing command handler');
    const shell = at(fake.views, 0).webContents;
    return handler({ sender: shell, senderFrame: shell.mainFrame }, action, id);
  };
  type RequestFilter = (
    details: { url: string },
    callback: (response: { cancel: boolean }) => void,
  ) => void;
  const requestFilter = (sessionIndex: number): RequestFilter => {
    const calls = at(fake.sessions, sessionIndex).webRequest.onBeforeRequest.mock
      .calls as unknown as [RequestFilter][];
    return at(calls, 0)[0];
  };
  const f12 = (contents: InstanceType<typeof fake.View>['webContents']) => {
    contents.emit(
      'before-input-event',
      { preventDefault: vi.fn() },
      { type: 'keyDown', key: 'F12' },
    );
  };

  it('reports each preview through its own telemetry window', async () => {
    const instances: ReturnType<typeof telemetryInstance>[] = [];
    const editor = createIntegratedEditorWindow({
      ...options(),
      telemetry: () => {
        const created = telemetryInstance();
        instances.push(created);
        return created;
      },
    });
    await editor.open(handle);
    await editor.showPreview(frontend);
    await editor.showPreview(api);
    await editor.showPreview(java);
    expect(instances).toHaveLength(3);
    const [front, apiWindow, javaWindow] = instances as [
      ReturnType<typeof telemetryInstance>,
      ReturnType<typeof telemetryInstance>,
      ReturnType<typeof telemetryInstance>,
    ];
    for (const instance of instances) expect(instance.windowOpened).toHaveBeenCalledTimes(1);
    expect(apiWindow.windowOpened).toHaveBeenCalledWith(8081);
    expect(javaWindow.windowOpened).toHaveBeenCalledWith(8082);
    // The java preview is the last session created.
    const javaFilter = requestFilter(fake.sessions.length - 1);
    javaFilter({ url: 'https://evil.example/pixel.gif' }, vi.fn());
    expect(javaWindow.blocked).toHaveBeenCalledWith('https://evil.example/pixel.gif');
    expect(front.blocked).not.toHaveBeenCalled();
    expect(apiWindow.blocked).not.toHaveBeenCalled();
    editor.removePreview('preview:java-backend');
    expect(javaWindow.windowClosed).toHaveBeenCalledTimes(1);
    expect(front.windowClosed).not.toHaveBeenCalled();
    expect(apiWindow.windowClosed).not.toHaveBeenCalled();
    editor.close();
  });

  it('shows two backend previews next to the frontend one, each in its own partition and view', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    await editor.showPreview(frontend);
    await editor.showPreview(api);
    await editor.showPreview(java);
    expect(fake.views).toHaveLength(5);
    expect(fake.sessions).toHaveLength(5);
    expect(new Set(fake.sessions).size).toBe(5);
    expect(at(fake.views, 2).webContents.loadURL).toHaveBeenCalledWith('http://localhost:4200/');
    expect(at(fake.views, 3).webContents.loadURL).toHaveBeenCalledWith(
      'http://localhost:8081/swagger-ui/index.html',
    );
    expect(at(fake.views, 4).webContents.loadURL).toHaveBeenCalledWith('http://localhost:8082/');
    expect(editor.state().previews?.map((p) => p.id)).toEqual([
      'preview:web',
      'preview:api',
      'preview:java-backend',
    ]);
    expect(editor.state()).toMatchObject({ selected: 'preview:java-backend' });
    expect(hasPreviewTab(editor.state())).toBe(true);
    editor.close();
  });
  it('orders preview tabs by declared order, not by arrival', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    await editor.showPreview(java, false);
    await editor.showPreview(api, false);
    await editor.showPreview(frontend, false);
    expect(editor.state().previews?.map((p) => [p.id, p.kind, p.swagger])).toEqual([
      ['preview:web', 'frontend', false],
      ['preview:api', 'backend', true],
      ['preview:java-backend', 'backend', false],
    ]);
    editor.close();
  });
  it('applies each view its own origin: a request to another preview origin is cancelled', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    await editor.showPreview(api);
    await editor.showPreview(java);
    const answers: boolean[] = [];
    const ask = (filter: RequestFilter, url: string) => {
      filter({ url }, (response) => answers.push(response.cancel));
    };
    ask(requestFilter(2), 'http://localhost:8081/x');
    ask(requestFilter(2), 'http://localhost:8082/x');
    ask(requestFilter(3), 'http://localhost:8082/x');
    ask(requestFilter(3), 'http://localhost:8081/x');
    expect(answers).toEqual([false, true, false, true]);
    editor.close();
  });
  it('shows only the view of the selected preview', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    await editor.showPreview(frontend);
    await editor.showPreview(api);
    await editor.showPreview(java);
    const visible = () =>
      fake.views.slice(1).map((v) => v.setVisible.mock.lastCall?.[0] as boolean | undefined);
    expect(visible()).toEqual([false, false, false, true]);
    editor.select('preview:api');
    expect(visible()).toEqual([false, false, true, false]);
    editor.select('preview:web');
    expect(visible()).toEqual([false, true, false, false]);
    editor.select('ide');
    expect(visible()).toEqual([true, false, false, false]);
    editor.close();
  });
  it('removing a backend preview keeps the others and returns to the IDE only when it was selected', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    await editor.showPreview(frontend);
    await editor.showPreview(api);
    await editor.showPreview(java);
    editor.removePreview('preview:api');
    expect(at(fake.views, 3).webContents.destroyed).toBe(true);
    expect(at(fake.views, 2).webContents.destroyed).toBe(false);
    expect(at(fake.views, 4).webContents.destroyed).toBe(false);
    expect(editor.state().selected).toBe('preview:java-backend');
    expect(editor.state().previews?.map((p) => p.id)).toEqual([
      'preview:web',
      'preview:java-backend',
    ]);
    editor.removePreview('preview:java-backend');
    expect(editor.state().selected).toBe('ide');
    expect(editor.state().previews?.map((p) => p.id)).toEqual(['preview:web']);
    expect(at(fake.sessions, 3).clearStorageData).toHaveBeenCalledOnce();
    editor.close();
  });
  it('reuses the view of an id on a new showPreview', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    await editor.showPreview(api);
    await editor.showPreview(backend('API', 8085, 0, '/docs'));
    expect(fake.views).toHaveLength(3);
    const page = at(fake.views, 2).webContents;
    expect(page.loadURL).toHaveBeenLastCalledWith('http://localhost:8085/docs');
    expect(editor.state().previews).toHaveLength(1);
    const answers: boolean[] = [];
    requestFilter(2)({ url: 'http://localhost:8085/a' }, (r) => answers.push(r.cancel));
    requestFilter(2)({ url: 'http://localhost:8081/a' }, (r) => answers.push(r.cancel));
    expect(answers).toEqual([false, true]);
    editor.close();
  });
  it('routes reload and close to the given id and refuses an unknown id', async () => {
    const closed = vi.fn();
    const editor = createIntegratedEditorWindow({ ...options(), onClosePreview: closed });
    await editor.open(handle);
    await editor.showPreview(frontend);
    await editor.showPreview(api);
    await editor.showPreview(java);
    command('reload', 'preview:api');
    expect(at(fake.views, 3).webContents.reload).toHaveBeenCalledOnce();
    expect(at(fake.views, 2).webContents.reload).not.toHaveBeenCalled();
    expect(at(fake.views, 4).webContents.reload).not.toHaveBeenCalled();
    command('reload');
    expect(at(fake.views, 4).webContents.reload).toHaveBeenCalledOnce();
    command('close', 'preview:api');
    expect(closed).toHaveBeenCalledWith('preview:api');
    command('preview', 'preview:api');
    expect(editor.state().selected).toBe('preview:api');
    expect(() => command('close', 'preview:ghost')).toThrow();
    expect(() => command('reload', 'preview:ghost')).toThrow();
    expect(() => command('preview', 'preview:ghost')).toThrow();
    expect(() => command('close', 42)).toThrow();
    editor.close();
  });
  const dev = (alias: string, port: number, order: number) => ({
    url: `http://localhost:${String(port)}`,
    sessionId: 's',
    port,
    tab: {
      id: `preview:${alias.toLowerCase()}`,
      alias,
      kind: 'frontend' as const,
      order,
      swagger: false,
    },
  });
  it('keeps two frontend previews side by side, each in its own view and partition', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    await editor.showPreview(dev('web', 4200, 0));
    await editor.showPreview(dev('Angular-Frontend', 4201, 1));
    expect(fake.views).toHaveLength(4);
    expect(new Set(fake.sessions).size).toBe(4);
    expect(at(fake.views, 2).webContents.loadURL).toHaveBeenCalledWith('http://localhost:4200/');
    expect(at(fake.views, 3).webContents.loadURL).toHaveBeenCalledWith('http://localhost:4201/');
    expect(editor.state().previews?.map((p) => [p.id, p.kind])).toEqual([
      ['preview:web', 'frontend'],
      ['preview:angular-frontend', 'frontend'],
    ]);
    expect(editor.state().selected).toBe('preview:angular-frontend');
    editor.select('preview:web');
    expect(at(fake.views, 2).setVisible).toHaveBeenLastCalledWith(true);
    expect(at(fake.views, 3).setVisible).toHaveBeenLastCalledWith(false);
    editor.removePreview('preview:web');
    expect(at(fake.views, 2).webContents.destroyed).toBe(true);
    expect(at(fake.views, 3).webContents.destroyed).toBe(false);
    expect(editor.state().previews?.map((p) => p.id)).toEqual(['preview:angular-frontend']);
    editor.close();
  });
  it('lists the frontends before the backends, each by composition order', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    await editor.showPreview(java, false);
    await editor.showPreview(dev('angular-frontend', 4201, 3), false);
    await editor.showPreview(api, false);
    await editor.showPreview(dev('web', 4200, 2), false);
    expect(editor.state().previews?.map((p) => p.id)).toEqual([
      'preview:web',
      'preview:angular-frontend',
      'preview:api',
      'preview:java-backend',
    ]);
    editor.close();
  });
  it('acts on the selected preview when a command names no id', async () => {
    const closed = vi.fn();
    const editor = createIntegratedEditorWindow({ ...options(), onClosePreview: closed });
    await editor.open(handle);
    await editor.showPreview(dev('web', 4200, 0));
    await editor.showPreview(dev('angular-frontend', 4201, 1));
    command('reload');
    expect(at(fake.views, 3).webContents.reload).toHaveBeenCalledOnce();
    expect(at(fake.views, 2).webContents.reload).not.toHaveBeenCalled();
    command('close');
    expect(closed).toHaveBeenLastCalledWith('preview:angular-frontend');
    editor.select('preview:web');
    command('close');
    expect(closed).toHaveBeenLastCalledWith('preview:web');
    closed.mockClear();
    editor.select('ide');
    command('close');
    command('reload');
    expect(closed).not.toHaveBeenCalled();
    expect(at(fake.views, 2).webContents.reload).not.toHaveBeenCalled();
    editor.close();
  });
  it('F12 toggles the tools of the selected preview only, and each preview keeps its own tools view', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    await editor.showPreview(api);
    await editor.showPreview(java);
    const apiPage = at(fake.views, 2).webContents;
    const javaPage = at(fake.views, 3).webContents;
    f12(javaPage);
    expect(javaPage.openDevTools).toHaveBeenCalledOnce();
    expect(apiPage.openDevTools).not.toHaveBeenCalled();
    const javaTools = at(fake.views, 4);
    expect(javaPage.setDevToolsWebContents).toHaveBeenCalledWith(javaTools.webContents);
    editor.select('preview:api');
    expect(javaTools.setVisible).toHaveBeenLastCalledWith(false);
    f12(apiPage);
    expect(apiPage.openDevTools).toHaveBeenCalledOnce();
    const apiTools = at(fake.views, 5);
    expect(apiTools).not.toBe(javaTools);
    expect(apiPage.setDevToolsWebContents).toHaveBeenCalledWith(apiTools.webContents);
    expect(apiTools.setVisible).toHaveBeenLastCalledWith(true);
    expect(javaTools.setVisible).toHaveBeenLastCalledWith(false);
    editor.removePreview('preview:java-backend');
    expect(javaTools.webContents.destroyed).toBe(true);
    expect(apiTools.webContents.destroyed).toBe(false);
    editor.close();
  });
  it('an error of one preview leaves the others available', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    await editor.showPreview(api);
    await editor.showPreview(java);
    editor.setStatus('error', 'api failed', 'preview:api');
    expect(editor.state()).toMatchObject({ selected: 'preview:java-backend', status: 'available' });
    editor.select('preview:api');
    expect(editor.state()).toMatchObject({ status: 'error', error: 'api failed' });
    expect(at(fake.views, 2).setVisible).toHaveBeenLastCalledWith(false);
    editor.select('ide');
    expect(editor.state()).toMatchObject({ status: 'error', error: 'api failed' });
    editor.setStatus('starting', undefined, 'preview:java-backend');
    expect(editor.state().status).toBe('error');
    editor.setStatus('available', undefined, 'preview:api');
    expect(editor.state()).toMatchObject({ status: 'starting', error: null });
    editor.close();
  });
  it('a status without a tab never creates one', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    editor.setStatus('starting', undefined, 'preview:ghost');
    expect(editor.state().previews).toBeUndefined();
    expect(editor.state()).toMatchObject({ status: 'starting' });
    expect(hasPreviewTab(editor.state())).toBe(false);
    expect(fake.views).toHaveLength(2);
    editor.removePreview('preview:ghost');
    expect(editor.state().status).toBe('idle');
    editor.close();
  });
  it('close() destroys every preview view and clears every session', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    await editor.showPreview(frontend);
    await editor.showPreview(api);
    f12(at(fake.views, 3).webContents);
    editor.close();
    expect(fake.views.every((v) => v.webContents.destroyed)).toBe(true);
    expect(fake.sessions.every((s) => s.clearStorageData.mock.calls.length > 0)).toBe(true);
  });
  it('removeAllPreviews drops every preview and returns to the IDE', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    await editor.showPreview(frontend);
    await editor.showPreview(api);
    editor.removeAllPreviews();
    expect(editor.state()).toMatchObject({ selected: 'ide', status: 'idle' });
    expect(hasPreviewTab(editor.state())).toBe(false);
    expect(editor.state().previews).toBeUndefined();
    expect(at(fake.views, 2).webContents.destroyed).toBe(true);
    expect(at(fake.views, 3).webContents.destroyed).toBe(true);
    editor.close();
  });
  it('refuses a tab whose id does not match its alias', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    await expect(
      editor.showPreview({ ...api, tab: { ...api.tab, id: 'preview:other' } }),
    ).rejects.toThrow('Invalid preview id');
    expect(fake.views).toHaveLength(2);
    editor.close();
  });
  it('shows no preview of any id in SQL mode', async () => {
    const editor = createIntegratedEditorWindow({
      ...options(),
      editorMode: () => Promise.resolve('sql'),
    });
    await editor.open(handle);
    await editor.showPreview(frontend);
    await editor.showPreview(api);
    expect(fake.views).toHaveLength(1);
    expect(editor.state().previews).toBeUndefined();
    editor.close();
  });

  it('pushes the deadline submission state to the shell with the snapshot', async () => {
    let view: DeadlineSubmissionView | undefined = { phase: 'sealing', locked: true };
    const editor = createIntegratedEditorWindow({ ...options(), deadlineSubmit: () => view });
    await editor.open(handle);
    const shell = at(fake.views, 0).webContents;
    shell.send.mockClear();
    editor.publishDeadlineSubmit();
    expect(shell.send).toHaveBeenCalledWith(
      'editor-shell:state',
      expect.objectContaining({ deadlineSubmit: view }),
    );
    view = { phase: 'verified', locked: true, delivery: 'no-commit' };
    editor.publishDeadlineSubmit();
    const last = shell.send.mock.calls.at(-1) as [string, { deadlineSubmit?: unknown }];
    expect(last[1].deadlineSubmit).toEqual(view);
    editor.close();
  });

  it('does not invent a deadline state the caller does not know', async () => {
    const editor = createIntegratedEditorWindow(options());
    await editor.open(handle);
    const shell = at(fake.views, 0).webContents;
    const snapshot = shell.send.mock.calls.at(-1)?.[1] as { deadlineSubmit?: unknown };
    expect(snapshot.deadlineSubmit).toBeUndefined();
    editor.close();
  });
});
