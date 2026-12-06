import { afterEach, describe, expect, it, vi } from 'vitest';
import { setMessageLocale } from '@tpi/core';
import type { MenuItemConstructorOptions } from 'electron';
import { buildMenuTemplate, installApplicationMenu } from './app-menu';

afterEach(() => {
  setMessageLocale('es');
});

const topLabels = (isMac = false): (string | undefined)[] =>
  buildMenuTemplate(isMac).map((item) => item.label);

describe('the menu bar', () => {
  it('is worded in the current language of the app', () => {
    expect(topLabels()).toEqual(['Archivo', 'Edición', 'Ver', 'Ventana']);
    setMessageLocale('en');
    expect(topLabels()).toEqual(['File', 'Edit', 'View', 'Window']);
    setMessageLocale('pt');
    expect(topLabels()).toEqual(['Arquivo', 'Editar', 'Exibir', 'Janela']);
  });

  it('keeps the role of every item, so only the names change', () => {
    const roles = (): unknown[] =>
      buildMenuTemplate(false).flatMap((item) =>
        (item.submenu as { role?: string }[]).map((entry) => entry.role),
      );
    const spanish = roles();
    setMessageLocale('pt');
    expect(roles()).toEqual(spanish);
    expect(spanish).toContain('copy');
    expect(spanish).toContain('quit');
  });

  it('gives every item with a role a name', () => {
    for (const locale of ['es', 'en', 'pt'] as const) {
      setMessageLocale(locale);
      for (const top of buildMenuTemplate(false)) {
        for (const entry of top.submenu as { type?: string; label?: string }[]) {
          if (entry.type !== 'separator') expect(entry.label).toBeTruthy();
        }
      }
    }
  });

  it('starts with the application menu on macOS', () => {
    expect(buildMenuTemplate(true)[0]).toEqual({ role: 'appMenu' });
    expect(topLabels(true)).toHaveLength(5);
  });

  it('is built again from the current language each time it is installed', () => {
    const built = {};
    const templates: MenuItemConstructorOptions[][] = [];
    const host = {
      buildFromTemplate: vi.fn((template: MenuItemConstructorOptions[]) => {
        templates.push(template);
        return built as never;
      }),
      setApplicationMenu: vi.fn(),
    };
    setMessageLocale('en');
    installApplicationMenu(host, false);
    expect(templates[0]?.[0]?.label).toBe('File');
    expect(host.setApplicationMenu).toHaveBeenCalledWith(built);
  });
});
