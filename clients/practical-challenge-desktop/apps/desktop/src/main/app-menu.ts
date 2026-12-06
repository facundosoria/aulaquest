// The menu bar of the window (File, Edit, View, Window). It has the same items Electron's default
// menu has, but their names come from the catalog, so they follow the language of the app: the
// roles keep doing what they do, only the labels change.
import { m } from '@tpi/core';
import type { Menu, MenuItemConstructorOptions } from 'electron';

export function buildMenuTemplate(isMac: boolean): MenuItemConstructorOptions[] {
  const separator: MenuItemConstructorOptions = { type: 'separator' };
  const template: MenuItemConstructorOptions[] = [
    {
      label: m('appMenu.file'),
      submenu: [
        isMac
          ? { role: 'close', label: m('appMenu.close') }
          : { role: 'quit', label: m('appMenu.quit') },
      ],
    },
    {
      label: m('appMenu.edit'),
      submenu: [
        { role: 'undo', label: m('appMenu.undo') },
        { role: 'redo', label: m('appMenu.redo') },
        separator,
        { role: 'cut', label: m('appMenu.cut') },
        { role: 'copy', label: m('appMenu.copy') },
        { role: 'paste', label: m('appMenu.paste') },
        { role: 'delete', label: m('appMenu.delete') },
        { role: 'selectAll', label: m('appMenu.selectAll') },
      ],
    },
    {
      label: m('appMenu.view'),
      submenu: [
        { role: 'reload', label: m('appMenu.reload') },
        { role: 'forceReload', label: m('appMenu.forceReload') },
        { role: 'toggleDevTools', label: m('appMenu.devTools') },
        separator,
        { role: 'resetZoom', label: m('appMenu.actualSize') },
        { role: 'zoomIn', label: m('appMenu.zoomIn') },
        { role: 'zoomOut', label: m('appMenu.zoomOut') },
        separator,
        { role: 'togglefullscreen', label: m('appMenu.fullScreen') },
      ],
    },
    {
      label: m('appMenu.window'),
      submenu: [
        { role: 'minimize', label: m('appMenu.minimize') },
        { role: 'zoom', label: m('appMenu.zoom') },
        { role: 'close', label: m('appMenu.close') },
      ],
    },
  ];
  // macOS names the first menu after the app; its role already follows the system language.
  return isMac ? [{ role: 'appMenu' }, ...template] : template;
}

export interface MenuHost {
  buildFromTemplate(template: MenuItemConstructorOptions[]): Menu;
  setApplicationMenu(menu: Menu | null): void;
}

/** Puts the menu bar in the current language of the messages. Call it again when the language changes. */
export function installApplicationMenu(menu: MenuHost, isMac: boolean): void {
  menu.setApplicationMenu(menu.buildFromTemplate(buildMenuTemplate(isMac)));
}
