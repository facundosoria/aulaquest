import type { IdeHandle } from '@tpi/core';
import { loginToCodeServer, type EditorSessionCookie } from './adapters/code-server-login';
import type { IdeEditor } from './ide-controller';

export interface BrowserEditorDeps {
  /** Defaults to the real code-server login; injected in tests. */
  readonly login?: (editorUrl: string, secret: string) => Promise<EditorSessionCookie>;
}

export interface PreparedEditorLogin {
  /** Loopback URL of the editor, where the browser is sent. */
  readonly url: string;
  /** A ready `Set-Cookie` header value; it must only travel in that header, never in a body. */
  readonly setCookie: string;
}

export interface BrowserEditor extends IdeEditor {
  /** The open editor without its secret, or `undefined` when none is open. */
  current(): { readonly url: string } | undefined;
  /** Logs in server-side and returns the editor URL with the cookie to plant; `undefined` if not possible. */
  prepareLogin(): Promise<PreparedEditorLogin | undefined>;
}

/** A cookie value must not be able to add attributes or a second cookie to the header. */
const SAFE_COOKIE_VALUE = /^[A-Za-z0-9._~%+/=-]+$/;

/**
 * The editor for the web mode: there is no window to open, the student's browser goes to the editor
 * through `/ide/open`. `open` only records the handle; the secret stays in this closure and the
 * login happens on demand, so the cookie value reaches the browser only as an HttpOnly header.
 */
export function createBrowserEditor(deps: BrowserEditorDeps = {}): BrowserEditor {
  const login = deps.login ?? loginToCodeServer;
  let opened: IdeHandle | undefined;

  return {
    open(handle) {
      opened = handle;
      return Promise.resolve();
    },

    close() {
      opened = undefined;
    },

    current() {
      return opened === undefined ? undefined : { url: opened.url };
    },

    async prepareLogin() {
      const handle = opened;
      if (handle === undefined) return undefined;
      let cookie: EditorSessionCookie;
      try {
        cookie = await login(handle.url, handle.secret);
      } catch {
        return undefined;
      }
      // The editor may have been closed or replaced while the login was in flight.
      if (opened !== handle || !SAFE_COOKIE_VALUE.test(cookie.value)) return undefined;
      return {
        url: handle.url,
        setCookie: `${cookie.name}=${cookie.value}; Path=/; SameSite=Lax; HttpOnly`,
      };
    },
  };
}
