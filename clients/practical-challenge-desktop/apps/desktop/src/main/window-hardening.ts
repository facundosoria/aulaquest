import type {
  BrowserWindowConstructorOptions,
  Event as ElectronEvent,
  Input,
  Menu,
  MenuItemConstructorOptions,
  Session,
} from 'electron';

/**
 * Allowed menu roles for the minimal application menu.
 * Deliberately excludes:
 * - Direct clipboard manipulation roles: copy, cut, paste, pasteAndMatchStyle, delete
 * - DevTools and reload roles: toggleDevTools, reload, forceReload
 *
 * Includes:
 * - Basic text field editing roles needed for macOS input controls: undo, redo, selectAll
 * - App management and window control roles: about, hide, hideOthers, unhide, quit, minimize, zoom, close
 */
export const ALLOWED_MENU_ROLES: ReadonlySet<string> = new Set([
  'about',
  'hide',
  'hideOthers',
  'unhide',
  'quit',
  'undo',
  'redo',
  'selectAll',
  'minimize',
  'zoom',
  'close',
]);

/**
 * Builds the minimal application menu template.
 * On macOS, retains only indispensable app management (about, hide, quit),
 * basic text editing operations (undo, redo, selectAll for chat/inputs without clipboard leaks),
 * and window controls (minimize, zoom, close).
 * On other platforms, an empty menu is returned (removing standard defaults).
 */
export function getMinimalMenuTemplate(
  platform: NodeJS.Platform = process.platform,
  appName = 'TPI Assessment',
): MenuItemConstructorOptions[] {
  if (platform === 'darwin') {
    return [
      {
        label: appName,
        submenu: [
          { role: 'about' },
          { type: 'separator' },
          { role: 'hide' },
          { role: 'hideOthers' },
          { role: 'unhide' },
          { type: 'separator' },
          { role: 'quit' },
        ],
      },
      {
        label: 'Edit',
        submenu: [{ role: 'undo' }, { role: 'redo' }, { type: 'separator' }, { role: 'selectAll' }],
      },
      {
        label: 'Window',
        submenu: [{ role: 'minimize' }, { role: 'zoom' }, { role: 'close' }],
      },
    ];
  }

  return [];
}

/**
 * Evaluates whether a navigation URL is permitted in the workbench window.
 * Strictly blocks all navigation away from the workbench shell (file://, external URLs, scripts).
 * URL argument is parsed to ensure malformed or non-empty strings are checked and always rejected.
 */
export function isAllowedNavigationUrl(rawUrl: string): boolean {
  // Navigation away from the workbench shell is strictly forbidden in all cases.
  return typeof rawUrl === 'string' && false;
}

export interface InputEventDescriptor {
  readonly key: string;
  readonly control?: boolean;
  readonly meta?: boolean;
  readonly shift?: boolean;
  readonly alt?: boolean;
}

/**
 * Detects whether an input event is an unauthorized shortcut:
 * - F12 / DevTools
 * - Ctrl/Cmd + Shift + I (DevTools)
 * - Ctrl/Cmd + Shift + J (DevTools console)
 * - Ctrl/Cmd + Shift + C (DevTools inspector)
 * - Ctrl/Cmd + R, Ctrl/Cmd + Shift + R, F5 (Reload)
 */
export function isBlockedInputEvent(
  input: InputEventDescriptor,
  developmentAffordances = false,
): boolean {
  if (developmentAffordances) {
    return false;
  }

  const key = input.key.toLowerCase();
  const cmdOrCtrl = Boolean(input.control || input.meta);

  if (key === 'f12') {
    return true;
  }

  if (key === 'f5') {
    return true;
  }

  if (cmdOrCtrl) {
    if (input.shift && (key === 'i' || key === 'j' || key === 'c')) {
      return true;
    }
    if (key === 'r') {
      return true;
    }
  }

  return false;
}

export interface SessionPermissionHandlerTarget {
  setPermissionRequestHandler(
    handler: (
      webContents: unknown,
      permission: string,
      callback: (permissionGranted: boolean) => void,
    ) => void,
  ): void;
  setPermissionCheckHandler?(handler: (webContents: unknown, permission: string) => boolean): void;
}

/**
 * Configures permission handlers on a session to strictly deny all permissions,
 * specifically ensuring clipboard-read and clipboard-sanitized-write are denied.
 */
export function setupDefaultSessionPermissions(
  ses: Session | SessionPermissionHandlerTarget,
): void {
  ses.setPermissionRequestHandler((_webContents, permission, callback) => {
    callback(permission === '__never_allowed__');
  });
  if (typeof ses.setPermissionCheckHandler === 'function') {
    ses.setPermissionCheckHandler((_webContents, permission) => permission === '__never_allowed__');
  }
}

export interface WindowHardeningTarget {
  setContentProtection(enable: boolean): void;
  webContents: {
    setWindowOpenHandler(handler: (details: { url: string }) => { action: 'deny' | 'allow' }): void;
    on(event: 'context-menu', listener: (event: ElectronEvent) => void): void;
    on(
      event: 'will-navigate' | 'will-redirect',
      listener: (event: ElectronEvent, url: string) => void,
    ): void;
    on(event: 'before-input-event', listener: (event: ElectronEvent, input: Input) => void): void;
    session?: Session | SessionPermissionHandlerTarget;
  };
}

export interface WindowHardeningOptions {
  readonly developmentAffordances?: boolean;
}

/**
 * Hardens a BrowserWindow against unauthorized user interaction, external navigation,
 * inspection, screen capture, and system context menus.
 */
export function applyWindowHardening(
  window: WindowHardeningTarget,
  options: WindowHardeningOptions = {},
): void {
  const developmentAffordances = options.developmentAffordances ?? false;

  // Block screen captures / recording on supported platforms (macOS / Windows)
  try {
    window.setContentProtection(true);
  } catch {
    // In headless or non-supported platforms, best effort
  }

  // Disable system context menu
  window.webContents.on('context-menu', (event) => {
    event.preventDefault();
  });

  // Block opening auxiliary windows
  window.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));

  // Block navigation and redirects (including drops of external files or file:// URLs)
  window.webContents.on('will-navigate', (event, url) => {
    if (!isAllowedNavigationUrl(url)) {
      event.preventDefault();
    }
  });

  window.webContents.on('will-redirect', (event, url) => {
    if (!isAllowedNavigationUrl(url)) {
      event.preventDefault();
    }
  });

  // Intercept and prevent DevTools and reload shortcuts unless developmentAffordances is enabled
  window.webContents.on('before-input-event', (event, input) => {
    if (isBlockedInputEvent(input, developmentAffordances)) {
      event.preventDefault();
    }
  });

  // Ensure window-level session also denies clipboard and any other permissions
  if (window.webContents.session) {
    setupDefaultSessionPermissions(window.webContents.session);
  }
}

export interface WorkbenchWindowOptionsParams {
  readonly preload: string;
  readonly initialAppearance?: string | undefined;
  readonly developmentAffordances?: boolean;
}

/**
 * Returns BrowserWindowConstructorOptions enforcing devTools: false in production
 * (or devTools: true when developmentAffordances is active), strict webPreferences,
 * and preload configuration for the workbench window.
 */
export function getWorkbenchWindowOptions(
  params: WorkbenchWindowOptionsParams,
): BrowserWindowConstructorOptions {
  const devToolsEnabled = params.developmentAffordances ?? false;
  return {
    width: 1100,
    height: 760,
    show: false,
    webPreferences: {
      preload: params.preload,
      additionalArguments:
        params.initialAppearance !== undefined
          ? [`--tpi-appearance=${params.initialAppearance}`]
          : [],
      devTools: devToolsEnabled,
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
      webSecurity: true,
      allowRunningInsecureContent: false,
    },
  };
}

export interface MenuTarget {
  buildFromTemplate(template: MenuItemConstructorOptions[]): Menu;
  setApplicationMenu(menu: Menu | null): void;
}

/**
 * Installs the minimal application menu, discarding all default clipboard,
 * DevTools, and reload menu items.
 */
export function setupApplicationMenu(
  menuModule: MenuTarget,
  platform: NodeJS.Platform = process.platform,
  appName = 'TPI Assessment',
): void {
  const template = getMinimalMenuTemplate(platform, appName);
  const menu = menuModule.buildFromTemplate(template);
  menuModule.setApplicationMenu(menu);
}
