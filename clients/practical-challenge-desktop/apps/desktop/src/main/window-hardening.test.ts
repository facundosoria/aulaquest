import { describe, expect, it, vi } from 'vitest';
import type { Event as ElectronEvent, Input, Menu, MenuItemConstructorOptions } from 'electron';
import {
  ALLOWED_MENU_ROLES,
  getMinimalMenuTemplate,
  isAllowedNavigationUrl,
  isBlockedInputEvent,
  applyWindowHardening,
  setupDefaultSessionPermissions,
  setupApplicationMenu,
  type WindowHardeningTarget,
  type SessionPermissionHandlerTarget,
  type MenuTarget,
} from './window-hardening';

describe('window-hardening', () => {
  describe('ALLOWED_MENU_ROLES and getMinimalMenuTemplate', () => {
    it('defines allowed menu roles containing no direct clipboard manipulation roles', () => {
      const forbiddenRoles: readonly string[] = [
        'copy',
        'cut',
        'paste',
        'pasteAndMatchStyle',
        'delete',
        'toggleDevTools',
        'toggledevtools',
        'reload',
        'forcereload',
        'resetZoom',
        'zoomIn',
        'zoomOut',
        'togglefullscreen',
      ];
      for (const role of forbiddenRoles) {
        expect(ALLOWED_MENU_ROLES.has(role)).toBe(false);
      }
    });

    it('allows text input roles undo, redo, and selectAll without clipboard roles', () => {
      expect(ALLOWED_MENU_ROLES.has('undo')).toBe(true);
      expect(ALLOWED_MENU_ROLES.has('redo')).toBe(true);
      expect(ALLOWED_MENU_ROLES.has('selectAll')).toBe(true);
      expect(ALLOWED_MENU_ROLES.has('copy')).toBe(false);
      expect(ALLOWED_MENU_ROLES.has('paste')).toBe(false);
    });

    it('creates macOS menu template with app, edit, and window items', () => {
      const template = getMinimalMenuTemplate('darwin', 'TPI Assessment');
      expect(template.length).toBe(3);

      // App menu
      expect(template[0]?.label).toBe('TPI Assessment');
      const appItems = template[0]?.submenu;
      expect(Array.isArray(appItems)).toBe(true);
      const appSubmenu = Array.isArray(appItems) ? appItems : [];
      const appRoles = appSubmenu
        .map((i) => i.role)
        .filter((role): role is NonNullable<typeof role> => role !== undefined);
      expect(appRoles).toEqual(['about', 'hide', 'hideOthers', 'unhide', 'quit']);

      // Edit menu (strictly undo, redo, selectAll - no copy/cut/paste)
      expect(template[1]?.label).toBe('Edit');
      const editItems = template[1]?.submenu;
      expect(Array.isArray(editItems)).toBe(true);
      const editSubmenu = Array.isArray(editItems) ? editItems : [];
      const editRoles = editSubmenu
        .map((i) => i.role)
        .filter((role): role is NonNullable<typeof role> => role !== undefined);
      expect(editRoles).toEqual(['undo', 'redo', 'selectAll']);

      // Window menu
      expect(template[2]?.label).toBe('Window');
      const winItems = template[2]?.submenu;
      expect(Array.isArray(winItems)).toBe(true);
      const winSubmenu = Array.isArray(winItems) ? winItems : [];
      const winRoles = winSubmenu
        .map((i) => i.role)
        .filter((role): role is NonNullable<typeof role> => role !== undefined);
      expect(winRoles).toEqual(['minimize', 'zoom', 'close']);

      // Ensure every role in template is in ALLOWED_MENU_ROLES
      for (const menu of template) {
        const sub = Array.isArray(menu.submenu) ? menu.submenu : [];
        for (const item of sub) {
          if (typeof item.role === 'string') {
            expect(ALLOWED_MENU_ROLES.has(item.role)).toBe(true);
          }
        }
      }
    });

    it('creates non-macOS menu template as empty array', () => {
      expect(getMinimalMenuTemplate('win32', 'TPI Assessment')).toEqual([]);
      expect(getMinimalMenuTemplate('linux', 'TPI Assessment')).toEqual([]);
    });
  });

  describe('isAllowedNavigationUrl', () => {
    it('blocks file:// protocol navigation', () => {
      expect(isAllowedNavigationUrl('file:///etc/passwd')).toBe(false);
      expect(isAllowedNavigationUrl('file:///C:/Users/student/code.txt')).toBe(false);
    });

    it('blocks external web URLs', () => {
      expect(isAllowedNavigationUrl('https://google.com')).toBe(false);
      expect(isAllowedNavigationUrl('http://example.com')).toBe(false);
      expect(isAllowedNavigationUrl('ftp://example.com')).toBe(false);
    });

    it('blocks javascript:, data:, and about: navigation', () => {
      expect(isAllowedNavigationUrl('javascript:alert(1)')).toBe(false);
      expect(isAllowedNavigationUrl('data:text/html,<b>hi</b>')).toBe(false);
      expect(isAllowedNavigationUrl('about:blank')).toBe(false);
    });

    it('blocks invalid or empty URLs', () => {
      expect(isAllowedNavigationUrl('')).toBe(false);
      expect(isAllowedNavigationUrl('not-a-valid-url')).toBe(false);
    });
  });

  describe('isBlockedInputEvent', () => {
    it('blocks F12 in production', () => {
      expect(
        isBlockedInputEvent({ key: 'F12', control: false, meta: false, shift: false, alt: false }),
      ).toBe(true);
      expect(
        isBlockedInputEvent({ key: 'f12', control: false, meta: false, shift: false, alt: false }),
      ).toBe(true);
    });

    it('blocks Ctrl+Shift+I and Cmd+Shift+I (DevTools) in production', () => {
      expect(
        isBlockedInputEvent({ key: 'I', control: true, meta: false, shift: true, alt: false }),
      ).toBe(true);
      expect(
        isBlockedInputEvent({ key: 'i', control: true, meta: false, shift: true, alt: false }),
      ).toBe(true);
      expect(
        isBlockedInputEvent({ key: 'I', control: false, meta: true, shift: true, alt: false }),
      ).toBe(true);
      expect(
        isBlockedInputEvent({ key: 'i', control: false, meta: true, shift: true, alt: false }),
      ).toBe(true);
    });

    it('blocks Ctrl+Shift+J and Cmd+Shift+J (DevTools Console) in production', () => {
      expect(
        isBlockedInputEvent({ key: 'J', control: true, meta: false, shift: true, alt: false }),
      ).toBe(true);
      expect(
        isBlockedInputEvent({ key: 'j', control: false, meta: true, shift: true, alt: false }),
      ).toBe(true);
    });

    it('blocks Ctrl+Shift+C and Cmd+Shift+C (DevTools Inspect) in production', () => {
      expect(
        isBlockedInputEvent({ key: 'C', control: true, meta: false, shift: true, alt: false }),
      ).toBe(true);
      expect(
        isBlockedInputEvent({ key: 'c', control: false, meta: true, shift: true, alt: false }),
      ).toBe(true);
    });

    it('blocks Ctrl+R and Cmd+R (Reload) in production', () => {
      expect(
        isBlockedInputEvent({ key: 'r', control: true, meta: false, shift: false, alt: false }),
      ).toBe(true);
      expect(
        isBlockedInputEvent({ key: 'R', control: true, meta: false, shift: false, alt: false }),
      ).toBe(true);
      expect(
        isBlockedInputEvent({ key: 'r', control: false, meta: true, shift: false, alt: false }),
      ).toBe(true);
      expect(
        isBlockedInputEvent({ key: 'R', control: false, meta: true, shift: false, alt: false }),
      ).toBe(true);
      // Ctrl+Shift+R or Cmd+Shift+R (Hard Reload)
      expect(
        isBlockedInputEvent({ key: 'R', control: true, meta: false, shift: true, alt: false }),
      ).toBe(true);
      expect(
        isBlockedInputEvent({ key: 'r', control: false, meta: true, shift: true, alt: false }),
      ).toBe(true);
    });

    it('blocks F5 and Ctrl+F5 in production', () => {
      expect(
        isBlockedInputEvent({ key: 'F5', control: false, meta: false, shift: false, alt: false }),
      ).toBe(true);
      expect(
        isBlockedInputEvent({ key: 'f5', control: true, meta: false, shift: false, alt: false }),
      ).toBe(true);
    });

    it('allows DevTools and reload shortcuts when developmentAffordances is true', () => {
      expect(
        isBlockedInputEvent(
          { key: 'F12', control: false, meta: false, shift: false, alt: false },
          true,
        ),
      ).toBe(false);
      expect(
        isBlockedInputEvent(
          { key: 'I', control: true, meta: false, shift: true, alt: false },
          true,
        ),
      ).toBe(false);
      expect(
        isBlockedInputEvent(
          { key: 'r', control: true, meta: false, shift: false, alt: false },
          true,
        ),
      ).toBe(false);
      expect(
        isBlockedInputEvent(
          { key: 'F5', control: false, meta: false, shift: false, alt: false },
          true,
        ),
      ).toBe(false);
    });

    it('does not block normal typing or allowed shortcuts', () => {
      expect(
        isBlockedInputEvent({ key: 'a', control: false, meta: false, shift: false, alt: false }),
      ).toBe(false);
      expect(
        isBlockedInputEvent({ key: 's', control: true, meta: false, shift: false, alt: false }),
      ).toBe(false); // Ctrl+S (save)
      expect(
        isBlockedInputEvent({ key: 'f', control: true, meta: false, shift: false, alt: false }),
      ).toBe(false); // Ctrl+F (find)
      expect(
        isBlockedInputEvent({ key: 'z', control: false, meta: true, shift: false, alt: false }),
      ).toBe(false); // Cmd+Z (undo)
    });
  });

  describe('applyWindowHardening', () => {
    it('applies contentProtection, blocks context-menu, navigation, redirects, window open, and restricted keys in production', () => {
      let contextMenuListener: ((event: ElectronEvent) => void) | undefined;
      let navListener: ((event: ElectronEvent, url: string) => void) | undefined;
      let redListener: ((event: ElectronEvent, url: string) => void) | undefined;
      let inputListener: ((event: ElectronEvent, input: Input) => void) | undefined;
      let openHandler: ((details: { url: string }) => { action: 'deny' | 'allow' }) | undefined;

      let permReqHandler:
        | ((
            webContents: unknown,
            permission: string,
            callback: (permissionGranted: boolean) => void,
          ) => void)
        | undefined;
      let permCheckHandler: ((webContents: unknown, permission: string) => boolean) | undefined;

      const setReqMock = vi.fn(
        (
          handler: (
            webContents: unknown,
            permission: string,
            callback: (permissionGranted: boolean) => void,
          ) => void,
        ) => {
          permReqHandler = handler;
        },
      );
      const setCheckMock = vi.fn(
        (handler: (webContents: unknown, permission: string) => boolean) => {
          permCheckHandler = handler;
        },
      );

      const mockSession: SessionPermissionHandlerTarget = {
        setPermissionRequestHandler: setReqMock,
        setPermissionCheckHandler: setCheckMock,
      };

      const setContentProtectionMock = vi.fn();

      const mockTarget: WindowHardeningTarget = {
        setContentProtection: setContentProtectionMock,
        webContents: {
          setWindowOpenHandler: vi.fn(
            (handler: (details: { url: string }) => { action: 'deny' | 'allow' }) => {
              openHandler = handler;
            },
          ),
          on: vi.fn((event: string, listener: unknown) => {
            if (event === 'context-menu') {
              contextMenuListener = listener as (event: ElectronEvent) => void;
            } else if (event === 'will-navigate') {
              navListener = listener as (event: ElectronEvent, url: string) => void;
            } else if (event === 'will-redirect') {
              redListener = listener as (event: ElectronEvent, url: string) => void;
            } else if (event === 'before-input-event') {
              inputListener = listener as (event: ElectronEvent, input: Input) => void;
            }
          }),
          session: mockSession,
        },
      };

      applyWindowHardening(mockTarget, { developmentAffordances: false });

      expect(setContentProtectionMock).toHaveBeenCalledWith(true);

      // Verify setWindowOpenHandler denies
      expect(openHandler).toBeDefined();
      if (openHandler !== undefined) {
        expect(openHandler({ url: 'https://evil.com' })).toEqual({ action: 'deny' });
        expect(openHandler({ url: 'file:///secret.txt' })).toEqual({ action: 'deny' });
      }

      // Verify context-menu event is prevented
      expect(contextMenuListener).toBeDefined();
      const preventDefaultContextMenu = vi.fn();
      const cmEvent: ElectronEvent = {
        defaultPrevented: false,
        preventDefault: preventDefaultContextMenu,
      };
      if (contextMenuListener !== undefined) {
        contextMenuListener(cmEvent);
        expect(preventDefaultContextMenu).toHaveBeenCalled();
      }

      // Verify will-navigate blocks external and file URLs
      expect(navListener).toBeDefined();
      const preventDefaultNav = vi.fn();
      const navEvent: ElectronEvent = {
        defaultPrevented: false,
        preventDefault: preventDefaultNav,
      };
      if (navListener !== undefined) {
        navListener(navEvent, 'file:///etc/passwd');
        expect(preventDefaultNav).toHaveBeenCalled();
      }

      // Verify will-redirect blocks
      expect(redListener).toBeDefined();
      const preventDefaultRed = vi.fn();
      const redEvent: ElectronEvent = {
        defaultPrevented: false,
        preventDefault: preventDefaultRed,
      };
      if (redListener !== undefined) {
        redListener(redEvent, 'file:///drop/malicious.js');
        expect(preventDefaultRed).toHaveBeenCalled();
      }

      // Verify before-input-event blocks F12
      expect(inputListener).toBeDefined();
      const preventDefaultInput = vi.fn();
      const f12Event: ElectronEvent = {
        defaultPrevented: false,
        preventDefault: preventDefaultInput,
      };
      if (inputListener !== undefined) {
        inputListener(f12Event, {
          type: 'keyDown',
          key: 'F12',
          code: 'F12',
          isAutoRepeat: false,
          isComposing: false,
          shift: false,
          control: false,
          alt: false,
          meta: false,
          location: 0,
          modifiers: [],
        });
        expect(preventDefaultInput).toHaveBeenCalled();
      }

      // Verify window session permission handler denies clipboard
      expect(setReqMock).toHaveBeenCalled();
      expect(permReqHandler).toBeDefined();
      const callback = vi.fn();
      if (permReqHandler !== undefined) {
        permReqHandler({}, 'clipboard-read', callback);
        expect(callback).toHaveBeenCalledWith(false);
      }

      expect(setCheckMock).toHaveBeenCalled();
      expect(permCheckHandler).toBeDefined();
      if (permCheckHandler !== undefined) {
        expect(permCheckHandler({}, 'clipboard-read')).toBe(false);
        expect(permCheckHandler({}, 'clipboard-sanitized-write')).toBe(false);
      }
    });

    it('allows DevTools and reload shortcuts when developmentAffordances is enabled', () => {
      let inputListener: ((event: ElectronEvent, input: Input) => void) | undefined;

      const mockTarget: WindowHardeningTarget = {
        setContentProtection: vi.fn(),
        webContents: {
          setWindowOpenHandler: vi.fn(),
          on: vi.fn((event: string, listener: unknown) => {
            if (event === 'before-input-event') {
              inputListener = listener as (event: ElectronEvent, input: Input) => void;
            }
          }),
        },
      };

      applyWindowHardening(mockTarget, { developmentAffordances: true });

      expect(inputListener).toBeDefined();
      const preventDefaultInput = vi.fn();
      const f12Event: ElectronEvent = {
        defaultPrevented: false,
        preventDefault: preventDefaultInput,
      };
      if (inputListener !== undefined) {
        inputListener(f12Event, {
          type: 'keyDown',
          key: 'F12',
          code: 'F12',
          isAutoRepeat: false,
          isComposing: false,
          shift: false,
          control: false,
          alt: false,
          meta: false,
          location: 0,
          modifiers: [],
        });
        expect(preventDefaultInput).not.toHaveBeenCalled();
      }
    });
  });

  describe('setupDefaultSessionPermissions', () => {
    it('configures permission handlers to deny all including clipboard', () => {
      let reqHandler:
        | ((
            webContents: unknown,
            permission: string,
            callback: (permissionGranted: boolean) => void,
          ) => void)
        | undefined;
      let checkHandler: ((webContents: unknown, permission: string) => boolean) | undefined;

      const setReqMock = vi.fn(
        (
          handler: (
            webContents: unknown,
            permission: string,
            callback: (permissionGranted: boolean) => void,
          ) => void,
        ) => {
          reqHandler = handler;
        },
      );
      const setCheckMock = vi.fn(
        (handler: (webContents: unknown, permission: string) => boolean) => {
          checkHandler = handler;
        },
      );

      const mockSession: SessionPermissionHandlerTarget = {
        setPermissionRequestHandler: setReqMock,
        setPermissionCheckHandler: setCheckMock,
      };

      setupDefaultSessionPermissions(mockSession);

      expect(setReqMock).toHaveBeenCalled();
      expect(reqHandler).toBeDefined();
      const cb = vi.fn();
      if (reqHandler !== undefined) {
        reqHandler({}, 'clipboard-read', cb);
        expect(cb).toHaveBeenCalledWith(false);
      }

      expect(setCheckMock).toHaveBeenCalled();
      expect(checkHandler).toBeDefined();
      if (checkHandler !== undefined) {
        expect(checkHandler({}, 'clipboard-read')).toBe(false);
        expect(checkHandler({}, 'clipboard-sanitized-write')).toBe(false);
      }
    });
  });

  describe('setupApplicationMenu', () => {
    it('builds and installs minimal menu via Menu module', () => {
      const mockBuiltMenu = {} as Menu;
      let passedTemplate: MenuItemConstructorOptions[] | undefined;
      const setAppMenuMock = vi.fn();

      const buildFromTemplateMock = vi.fn((template: MenuItemConstructorOptions[]) => {
        passedTemplate = template;
        return mockBuiltMenu;
      });

      const mockMenuModule: MenuTarget = {
        buildFromTemplate: buildFromTemplateMock,
        setApplicationMenu: setAppMenuMock,
      };

      setupApplicationMenu(mockMenuModule, 'darwin', 'TestApp');

      expect(buildFromTemplateMock).toHaveBeenCalled();
      expect(passedTemplate).toBeDefined();
      if (passedTemplate !== undefined) {
        expect(passedTemplate[0]?.label).toBe('TestApp');
      }
      expect(setAppMenuMock).toHaveBeenCalledWith(mockBuiltMenu);
    });
  });
});
