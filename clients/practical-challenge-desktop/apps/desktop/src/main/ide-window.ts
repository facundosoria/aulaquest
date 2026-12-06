import { BrowserWindow, session as electronSession, type Session } from 'electron';
import { loginToCodeServer } from './adapters/code-server-login';
import {
  EDITOR_PERMISSIONS,
  isAllowedEditorNavigationUrl,
  isAllowedEditorUrl,
} from './editor-policy';
import type { IdeEditor } from './ide-controller';

/**
 * The editor window (DSK-005): code-server inside a locked-down Electron window. The main process
 * logs in on the student's behalf and plants the session cookie in a private in-memory session, so
 * the per-session secret is never typed, shown or sent to a renderer. The window has no preload and
 * no Node access, can only load the editor's own loopback origin and gets no permissions beyond
 * the clipboard.
 */
export function createElectronEditor(): IdeEditor {
  let window: BrowserWindow | null = null;
  let editorSession: Session | null = null;

  function close(): void {
    const w = window;
    const s = editorSession;
    window = null;
    editorSession = null;
    if (w !== null && !w.isDestroyed()) w.destroy();
    // Drops the login cookie together with everything the editor stored.
    if (s !== null) void s.clearStorageData().catch(() => undefined);
  }

  return {
    close,

    async open(handle) {
      const cookie = await loginToCodeServer(handle.url, handle.secret);
      close();

      const origin = new URL(handle.url).origin;
      // No `persist:` prefix: the session lives in memory and dies with the window.
      const ses = electronSession.fromPartition(
        `ide-${handle.sessionId}-${String(handle.port)}-${String(Date.now())}`,
      );
      ses.setPermissionRequestHandler((_contents, permission, callback) => {
        callback(EDITOR_PERMISSIONS.has(permission));
      });
      ses.setPermissionCheckHandler((_contents, permission) => EDITOR_PERMISSIONS.has(permission));
      ses.webRequest.onBeforeRequest((details, callback) => {
        callback({ cancel: !isAllowedEditorUrl(details.url, origin) });
      });
      await ses.cookies.set({
        url: origin,
        name: cookie.name,
        value: cookie.value,
        path: '/',
        httpOnly: true,
        sameSite: 'lax',
      });

      const w = new BrowserWindow({
        width: 1440,
        height: 900,
        title: 'TPI Assessment: editor',
        autoHideMenuBar: true,
        webPreferences: {
          session: ses,
          contextIsolation: true,
          nodeIntegration: false,
          sandbox: true,
          webSecurity: true,
          allowRunningInsecureContent: false,
          spellcheck: false,
        },
      });
      window = w;
      editorSession = ses;

      const guard = (event: { preventDefault(): void }, url: string): void => {
        if (!isAllowedEditorNavigationUrl(url, origin)) event.preventDefault();
      };
      w.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
      w.webContents.on('will-navigate', guard);
      w.webContents.on('will-redirect', guard);
      w.webContents.on('will-attach-webview', (event) => {
        event.preventDefault();
      });
      w.on('closed', () => {
        if (window === w) {
          window = null;
          editorSession = null;
          void ses.clearStorageData().catch(() => undefined);
        }
      });

      await w.loadURL(`${origin}/`);
    },
  };
}
