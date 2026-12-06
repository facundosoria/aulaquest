import { describe, expect, it } from 'vitest';
import { IDE_HIDDEN_EXTENSIONS_CSS, isBlockedIdeShortcut } from './ide-hardening';

describe('ide hardening', () => {
  it('hides the Extensions entry, its view and the editors that offer to disable an extension', () => {
    expect(IDE_HIDDEN_EXTENSIONS_CSS).toContain(
      '.activitybar .action-item:has(.codicon-extensions-view-icon)',
    );
    expect(IDE_HIDDEN_EXTENSIONS_CSS).toContain('.extensions-viewlet');
    expect(IDE_HIDDEN_EXTENSIONS_CSS).toContain('.extension-editor');
    expect(IDE_HIDDEN_EXTENSIONS_CSS).toContain('.runtime-extensions-editor');
    expect(IDE_HIDDEN_EXTENSIONS_CSS).toContain('display: none !important');
  });

  it('blocks Ctrl+Shift+X and Cmd+Shift+X, in either case', () => {
    expect(isBlockedIdeShortcut({ type: 'keyDown', key: 'X', control: true, shift: true })).toBe(
      true,
    );
    expect(isBlockedIdeShortcut({ type: 'keyDown', key: 'x', meta: true, shift: true })).toBe(true);
  });

  it('lets every other key through', () => {
    expect(isBlockedIdeShortcut({ type: 'keyDown', key: 'x', control: true })).toBe(false);
    expect(isBlockedIdeShortcut({ type: 'keyDown', key: 'x', shift: true })).toBe(false);
    expect(isBlockedIdeShortcut({ type: 'keyUp', key: 'X', control: true, shift: true })).toBe(
      false,
    );
    expect(isBlockedIdeShortcut({ type: 'keyDown', key: 'E', control: true, shift: true })).toBe(
      false,
    );
  });
});
