import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { GenericItemSlot } from './item-slot';

describe('GenericItemSlot', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericItemSlot);
    fixture.componentRef.setInput('label', 'Ranura de Prácticos');
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    return fixture;
  }

  it('should render an actionable button while not filled', () => {
    const button: HTMLButtonElement = setup().nativeElement.querySelector('button');
    expect(button.getAttribute('aria-label')).toBe('Ranura de Prácticos');
    expect(button.disabled).toBe(false);
  });

  it('should disable the slot when it is off', () => {
    const button: HTMLButtonElement = setup({ state: 'off' }).nativeElement.querySelector('button');
    expect(button.disabled).toBe(true);
  });

  it('should emit placed only from the ready state', () => {
    const ready = setup({ state: 'ready' });
    let placed = 0;
    ready.componentInstance.placed.subscribe(() => placed++);
    ready.nativeElement.querySelector('button').click();
    expect(placed).toBe(1);

    const empty = setup();
    let ignored = 0;
    empty.componentInstance.placed.subscribe(() => ignored++);
    empty.nativeElement.querySelector('button').click();
    expect(ignored).toBe(0);
  });

  it('should expose a remove button that emits removed when filled', () => {
    const fixture = setup({ state: 'filled' });
    const remove: HTMLButtonElement = fixture.nativeElement.querySelector('.tpi-slot-x');
    expect(remove.getAttribute('aria-label')).toBe('Sacar: Ranura de Prácticos');

    let removed = 0;
    fixture.componentInstance.removed.subscribe(() => removed++);
    remove.click();
    expect(removed).toBe(1);
  });

  it('should allow overriding the remove label', () => {
    const fixture = setup({ state: 'filled', removeLabel: 'Remove:' });
    expect(fixture.nativeElement.querySelector('.tpi-slot-x').getAttribute('aria-label')).toBe(
      'Remove: Ranura de Prácticos',
    );
  });

  describe('readonly', () => {
    it('should render a non-interactive image with the label when empty', () => {
      const el: HTMLElement = setup({ readonly: true }).nativeElement;
      const slot = el.querySelector('.tpi-slot')!;
      expect(el.querySelector('button')).toBeNull();
      expect(el.querySelector('.plus')).toBeNull();
      expect(slot.getAttribute('role')).toBe('img');
      expect(slot.getAttribute('aria-label')).toBe('Ranura de Prácticos');
    });

    it('should show the filled look without a remove button', () => {
      const el: HTMLElement = setup({ readonly: true, state: 'filled' }).nativeElement;
      expect(el.querySelector('.tpi-slot')!.classList).toContain('tpi-filled');
      expect(el.querySelector('button')).toBeNull();
      expect(el.querySelector('.tpi-slot')!.getAttribute('role')).toBe('img');
    });

    it('should ignore the ready and off states', () => {
      const el: HTMLElement = setup({ readonly: true, state: 'ready' }).nativeElement;
      expect(el.querySelector('button')).toBeNull();
    });
  });

  describe('removable', () => {
    it('should hide the remove button but keep the labelled group when false', () => {
      const el: HTMLElement = setup({ state: 'filled', removable: false }).nativeElement;
      const slot = el.querySelector('.tpi-slot')!;
      expect(el.querySelector('.tpi-slot-x')).toBeNull();
      expect(slot.getAttribute('role')).toBe('group');
      expect(slot.getAttribute('aria-label')).toBe('Ranura de Prácticos');
    });

    it('should keep the remove button by default', () => {
      expect(setup({ state: 'filled' }).nativeElement.querySelector('.tpi-slot-x')).not.toBeNull();
    });
  });

  it('should keep the default size without the large class', () => {
    expect(setup().nativeElement.querySelector('.tpi-slot').classList).not.toContain('tpi-size-lg');
  });

  it('should add the large class to every kind of slot', () => {
    for (const inputs of [{}, { state: 'filled' }, { readonly: true }]) {
      const slot = setup({ ...inputs, size: 'lg' }).nativeElement.querySelector('.tpi-slot');
      expect(slot.classList, JSON.stringify(inputs)).toContain('tpi-size-lg');
    }
  });

  it('should draw the large slot at 72px with a 2px border', () => {
    const kit = readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string;
    const body = kit.match(/\.tpi-slot\.tpi-size-lg \{([^}]*)\}/)?.[1] ?? '';
    expect(body).toContain('--tpi-item-scale: 1.2');
    expect(body).toContain('--tpi-slot-bw: 2px');
    const css = readFileSync('projects/tpi-ui/lib/item-slot/item-slot.css', 'utf8') as string;
    expect(css).toContain('calc(60px * var(--tpi-item-scale, 1))');
  });

  describe('dashed outline', () => {
    const outline = (inputs: Record<string, unknown>) =>
      setup(inputs).nativeElement.querySelector('.outline') as SVGElement | null;

    it('draws the outline of a slot that holds nothing, hidden from assistive tech', () => {
      for (const state of ['empty', 'ready', 'off']) {
        const svg = outline({ state });
        expect(svg, state).toBeTruthy();
        expect(svg!.getAttribute('aria-hidden'), state).toBe('true');
        expect(svg!.querySelector('rect')!.getAttribute('pathLength'), state).toBe('264');
      }
    });

    it('draws it on a read-only empty slot too, so it matches the free one', () => {
      const svg = outline({ readonly: true });
      expect(svg).toBeTruthy();
      const slot = svg!.closest('.tpi-slot') as HTMLElement;
      expect(slot.getAttribute('role')).toBe('img');
    });

    it('draws no outline on a filled slot, which keeps its solid border', () => {
      expect(outline({ state: 'filled' })).toBeNull();
      expect(outline({ state: 'filled', readonly: true })).toBeNull();
    });

    it('does not change the accessible name or the plus of the free slot', () => {
      const button: HTMLButtonElement = setup().nativeElement.querySelector('button');
      expect(button.getAttribute('aria-label')).toBe('Ranura de Prácticos');
      expect(button.querySelector('.plus')).toBeTruthy();
      expect(button.querySelectorAll('svg').length).toBe(2);
    });

    it('draws dashes of 6px with gaps of 6px, in the colour of the state', () => {
      const css = readFileSync('projects/tpi-ui/lib/item-slot/item-slot.css', 'utf8') as string;
      expect(css).toContain('stroke-dasharray: 6 6');
      expect(css).toContain('stroke-dashoffset: 3');
      expect(css).toContain('stroke: var(--tpi-slot-stroke)');
      expect(css).toMatch(/\.tpi-slot:not\(\.tpi-filled\) \{\s*border-color: transparent;/);
      const kit = readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string;
      expect(kit.match(/button\.tpi-slot\.tpi-ready \{([^}]*)\}/)?.[1]).toContain(
        '--tpi-slot-stroke: var(--border-highlight)',
      );
    });

    it('keeps the stroke in high contrast, where the page colours are replaced', () => {
      const css = readFileSync('projects/tpi-ui/lib/item-slot/item-slot.css', 'utf8') as string;
      const block = css.slice(css.indexOf('@media (forced-colors: active)'));
      expect(block).toContain('forced-color-adjust: none');
      expect(block).toContain('stroke: CanvasText');
      expect(block).toContain('stroke: Highlight');
    });

    it('follows the width and the radius of the frame, at both sizes', () => {
      const kit = readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string;
      expect(kit.match(/\.tpi-slot\.tpi-size-lg \{([^}]*)\}/)?.[1]).toContain('--tpi-slot-bw: 2px');
      expect(kit).toMatch(
        /\[data-appearance='sober'\] \.tpi-slot\.tpi-size-lg \{\s*--tpi-slot-radius: 12px;/,
      );
    });
  });

  describe('cursor', () => {
    const kit = () => readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string;

    it('shows the hand on a slot button that is not disabled, and the arrow on a disabled one', () => {
      expect(kit().match(/\nbutton\.tpi-slot \{([^}]*)\}/)?.[1]).toContain('cursor: pointer');
      expect(kit().match(/\nbutton\.tpi-slot:disabled \{([^}]*)\}/)?.[1]).toContain(
        'cursor: default',
      );
    });

    it('disables only the slot that does not accept the item', () => {
      const off: HTMLButtonElement = setup({ state: 'off' }).nativeElement.querySelector('button');
      const ready: HTMLButtonElement = setup({ state: 'ready' }).nativeElement.querySelector(
        'button',
      );
      const empty: HTMLButtonElement = setup().nativeElement.querySelector('button');
      expect([off.disabled, ready.disabled, empty.disabled]).toEqual([true, false, false]);
    });
  });
});
