import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { GenericSwitch } from './switch';

describe('GenericSwitch', () => {
  it('uses a labelled native switch and updates the model', () => {
    const fixture = TestBed.createComponent(GenericSwitch);
    fixture.componentRef.setInput('label', 'Notifications');
    fixture.detectChanges();
    const input = fixture.nativeElement.querySelector('input') as HTMLInputElement;
    expect(input.getAttribute('role')).toBe('switch');
    expect(input.closest('label')?.textContent).toContain('Notifications');
    input.checked = true;
    input.dispatchEvent(new Event('change'));
    expect(fixture.componentInstance.checked()).toBe(true);
  });

  it('disables the native control', () => {
    const fixture = TestBed.createComponent(GenericSwitch);
    fixture.componentRef.setInput('disabled', true);
    fixture.detectChanges();
    expect((fixture.nativeElement.querySelector('input') as HTMLInputElement).disabled).toBe(true);
  });
});

describe('switch row pointer', () => {
  const kit = (readFileSync('projects/tpi-ui/lib/styles/kit.css', 'utf8') as string).replace(
    /\/\*[\s\S]*?\*\//g,
    '',
  );
  // Anchored at a line start, so `.tpi-switch-row` never matches `.other .tpi-switch-row`; must be the only such rule.
  const rule = (selector: string): string => {
    const head = `\n${selector} {`;
    const start = kit.indexOf(head);
    expect(start, `${selector} in kit.css`).toBeGreaterThanOrEqual(0);
    expect(kit.indexOf(head, start + 1), `a single ${selector} rule in kit.css`).toBe(-1);
    return kit.slice(start, kit.indexOf('}', start));
  };

  it('shows the pointer over the whole clickable row, not only over the track', () => {
    expect(rule('.tpi-switch-row')).toContain('cursor: pointer;');
  });

  it('shows not-allowed and mutes the text over the row of a disabled switch', () => {
    const row = rule('.tpi-switch-row:has(.tpi-switch:disabled)');
    expect(row).toContain('cursor: not-allowed;');
    expect(row).toContain('color: var(--text-muted);');
  });

  it('dims the track of a disabled switch and shows not-allowed on it, also in raw markup', () => {
    // The kit.css classes work without the component, so the disabled track must live there too:
    // else the row says not-allowed while the track keeps `.tpi-switch`'s pointer.
    const track = rule('.tpi-switch:disabled');
    expect(track).toContain('cursor: not-allowed;');
    expect(track).toContain('opacity: 0.45;');
  });
});
