import { TestBed } from '@angular/core/testing';
import { describe, expect, it, vi } from 'vitest';
import { GenericCommand, GenericCommandPalette } from './command-palette';
import { fuzzyScore, normalizeSearch } from './command-palette.utils';

const COMMANDS: GenericCommand[] = [
  { id: 'new', label: 'New file', group: 'File', shortcut: 'Ctrl+N' },
  { id: 'open', label: 'Open settings', group: 'App', keywords: ['preferences'] },
  { id: 'save', label: 'Save all', group: 'File', disabled: true },
  { id: 'theme', label: 'Toggle theme', group: 'App', description: 'Dark or light' },
];

function setup(open = true) {
  const fixture = TestBed.createComponent(GenericCommandPalette);
  fixture.componentRef.setInput('commands', COMMANDS);
  fixture.componentRef.setInput('open', open);
  fixture.detectChanges();
  const el: HTMLElement = fixture.nativeElement;
  const input = () => el.ownerDocument.querySelector('input[role="combobox"]') as HTMLInputElement;
  const options = () => [...el.ownerDocument.querySelectorAll<HTMLElement>('[role="option"]')];
  const type = (text: string) => {
    input().value = text;
    input().dispatchEvent(new Event('input'));
    fixture.detectChanges();
  };
  const key = (name: string) => {
    input().dispatchEvent(
      new KeyboardEvent('keydown', { key: name, bubbles: true, cancelable: true }),
    );
    fixture.detectChanges();
  };
  return { fixture, cmp: fixture.componentInstance, input, options, type, key };
}

describe('command palette utils', () => {
  it('normalizes accents and case', () => {
    expect(normalizeSearch('Configuración')).toBe('configuracion');
  });

  it('scores subsequences and rejects misses', () => {
    expect(fuzzyScore('nf', 'New file')).not.toBeNull();
    expect(fuzzyScore('xyz', 'New file')).toBeNull();
    expect(fuzzyScore('', 'anything')).toBe(0);
    expect(fuzzyScore('new', 'New file')!).toBeGreaterThan(fuzzyScore('nwf', 'New file')!);
  });
});

describe('GenericCommandPalette', () => {
  it('scrolls the active option into view when navigating with the arrows', () => {
    const scroll = vi.fn();
    const original = Element.prototype.scrollIntoView;
    Element.prototype.scrollIntoView = scroll;
    try {
      const { fixture, key } = setup();
      scroll.mockClear();
      key('ArrowDown');
      fixture.detectChanges();
      expect(scroll).toHaveBeenCalledWith({ block: 'nearest' });
    } finally {
      Element.prototype.scrollIntoView = original;
    }
  });

  it('renders nothing while closed', () => {
    const { options } = setup(false);
    expect(options().length).toBe(0);
  });

  it('lists grouped options with combobox and listbox semantics', () => {
    const { input, options } = setup();
    expect(input().getAttribute('aria-controls')).toBe(
      document.querySelector('[role="listbox"]')?.id,
    );
    expect(document.querySelectorAll('[role="group"]').length).toBe(2);
    expect(options().length).toBe(4);
    expect(input().getAttribute('aria-activedescendant')).toBe(options()[0].id);
    expect(options()[0].getAttribute('aria-selected')).toBe('true');
  });

  it('filters fuzzily, including keywords, and shows the empty message', () => {
    const { type, options } = setup();
    type('prefs');
    expect(options().map(o => o.textContent?.trim())).toEqual(['Open settings']);
    type('zzzz');
    expect(options().length).toBe(0);
    expect(document.querySelector('.empty')?.textContent).toBe('Sin resultados');
  });

  it('moves with arrows, skipping disabled options, and wraps', () => {
    const { input, options, key } = setup();
    // Flat order is grouped: New file, Save all (disabled), Open settings, Toggle theme.
    key('ArrowDown');
    expect(input().getAttribute('aria-activedescendant')).toBe(options()[2].id);
    key('End');
    expect(input().getAttribute('aria-activedescendant')).toBe(options()[3].id);
    key('ArrowDown');
    expect(input().getAttribute('aria-activedescendant')).toBe(options()[0].id);
    key('ArrowUp');
    expect(input().getAttribute('aria-activedescendant')).toBe(options()[3].id);
  });

  it('runs the highlighted command with Enter, emits select and closes', () => {
    const { cmp, key } = setup();
    const selected = vi.fn();
    cmp.commandSelected.subscribe(selected);
    key('Enter');
    expect(selected).toHaveBeenCalledWith(COMMANDS[0]);
    expect(cmp.open()).toBe(false);
  });

  it('runs a clicked command and keeps the palette open when closeOnSelect is off', () => {
    const { fixture, cmp, options } = setup();
    fixture.componentRef.setInput('closeOnSelect', false);
    const selected = vi.fn();
    cmp.commandSelected.subscribe(selected);
    options()[3].click();
    expect(selected).toHaveBeenCalledWith(COMMANDS[3]);
    expect(cmp.open()).toBe(true);
  });

  it('never runs a disabled command', () => {
    const { cmp, options } = setup();
    const selected = vi.fn();
    cmp.commandSelected.subscribe(selected);
    const disabled = options()[1];
    expect(disabled.getAttribute('aria-disabled')).toBe('true');
    disabled.click();
    expect(selected).not.toHaveBeenCalled();
  });

  it('clears the query when it closes and announces the result count', async () => {
    const { fixture, cmp, type } = setup();
    type('open');
    await new Promise(resolve => setTimeout(resolve, 70));
    expect(document.body.textContent).toContain('1 resultado');
    cmp.open.set(false);
    fixture.detectChanges();
    expect(cmp.query()).toBe('');
  });
});
