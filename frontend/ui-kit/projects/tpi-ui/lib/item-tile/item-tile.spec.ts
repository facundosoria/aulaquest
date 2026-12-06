import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { GenericItemTile } from './item-tile';

describe('GenericItemTile', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericItemTile);
    fixture.componentRef.setInput('label', 'Escudo');
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const button: HTMLButtonElement = fixture.nativeElement.querySelector('button');
    return { fixture, button };
  }

  it('should build an accessible name from the label and the quantity', () => {
    expect(setup({ quantity: 4 }).button.getAttribute('aria-label')).toBe('Escudo, 4 disponibles');
  });

  it('should allow overriding the quantity noun', () => {
    expect(
      setup({ quantity: 2, quantityLabel: 'available' }).button.getAttribute('aria-label'),
    ).toBe('Escudo, 2 available');
  });

  it('should read the scope name between the label and the quantity when given', () => {
    expect(
      setup({ quantity: 2, scopeLabel: 'alcance práctica' }).button.getAttribute('aria-label'),
    ).toBe('Escudo, alcance práctica, 2 disponibles');
  });

  it('should mark the scope as a class and reflect the selected state', () => {
    const { button } = setup({ scope: 'theory', selected: true });
    expect(button.classList.contains('scope-theory')).toBe(true);
    expect(button.classList.contains('tpi-scope-theory')).toBe(true);
    expect(button.getAttribute('aria-pressed')).toBe('true');
  });

  it('should show the quantity badge only when it differs from one', () => {
    expect(setup().button.querySelector('.tpi-qty')).toBeNull();
    expect(setup({ quantity: 3 }).button.querySelector('.tpi-qty')?.textContent).toContain('3');
  });

  it('should not emit picked when the tile is out of stock', () => {
    const { fixture, button } = setup({ quantity: 0 });
    expect(button.getAttribute('aria-disabled')).toBe('true');
    let picks = 0;
    fixture.componentInstance.picked.subscribe(() => picks++);
    button.click();
    expect(picks).toBe(0);
  });

  it('should give every scope its own marker shape, not only a colour', () => {
    const kit = readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string;
    const shapes = ['general', 'practice', 'theory', 'llm'].map(scope => {
      const body = kit.match(new RegExp(`\\.tpi-scope-${scope} \\{([^}]*)\\}`))?.[1] ?? '';
      expect(body, scope).toMatch(/--scope-color:/);
      return body.match(/--scope-shape:\s*([^;]+);/)?.[1].trim();
    });
    expect(shapes.every(Boolean)).toBe(true);
    expect(new Set(shapes).size).toBe(4);
    for (const marker of ['.tpi-item-tile::before', '.tpi-scope-dot']) {
      const body = kit.match(new RegExp(`${marker.replace(/[.:]/g, '\\$&')} \\{([^}]*)\\}`))?.[1];
      expect(body, marker).toContain('clip-path: var(--scope-shape, none)');
    }
  });

  it('should keep the default size without the large class', () => {
    expect(setup().button.classList.contains('tpi-size-lg')).toBe(false);
    expect(setup({ size: 'md' }).button.classList.contains('tpi-size-lg')).toBe(false);
  });

  it('should put the large size on the button itself', () => {
    expect(setup({ size: 'lg' }).button.classList.contains('tpi-size-lg')).toBe(true);
  });

  it('should keep the large rules in the global kit.css, so a copy of the tile keeps the size', () => {
    // A cdkDrag preview hangs from <body>, outside the component: its size cannot depend on the
    // encapsulated CSS or on an ancestor selector.
    const kit = readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string;
    expect(kit).toContain('.tpi-item-tile.tpi-size-lg {');
    expect(kit).toContain('.tpi-slot.tpi-size-lg {');
    for (const file of ['item-tile/item-tile.css', 'item-slot/item-slot.css']) {
      const css = readFileSync(`projects/tpi-ui/lib/${file}`, 'utf8') as string;
      expect(css, file).not.toContain('tpi-size-lg');
      expect(css, file).not.toMatch(/--tpi-item-scale\s*:/);
    }
  });

  it('should not pass the scale of a large slot or tile on to the ones inside it', () => {
    const kit = readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string;
    const resetRule = /\.tpi-item-tile,\s*\.tpi-slot \{([^}]*)\}/.exec(kit);
    const largeRule = /\.tpi-item-tile\.tpi-size-lg \{/.exec(kit);
    expect(resetRule).not.toBeNull();
    expect(largeRule).not.toBeNull();
    expect(resetRule?.[1]).toContain('--tpi-item-scale: 1');
    // The reset is the default the large rules override, so it is declared before them.
    expect(resetRule?.index).toBeLessThan(largeRule?.index ?? -1);
  });

  it('should scale the large tile by a quarter, with everything inside', () => {
    const kit = readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string;
    expect(kit.match(/\.tpi-item-tile\.tpi-size-lg \{([^}]*)\}/)?.[1]).toContain(
      '--tpi-item-scale: 1.25',
    );
    const css = readFileSync('projects/tpi-ui/lib/item-tile/item-tile.css', 'utf8') as string;
    expect(css).toContain('calc(52px * var(--tpi-item-scale, 1))');
  });
});
