import { By } from '@angular/platform-browser';
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
// @ts-expect-error Node types are not part of the spec tsconfig; the specs run in Node.
import { readFileSync } from 'node:fs';
import { GenericBadge } from '../badge/badge';
import { GenericTooltip } from './tooltip';
import { GenericTooltipContent } from './tooltip-content';

@Component({
  imports: [GenericTooltip, GenericTooltipContent, GenericBadge],
  template: `
    <generic-tooltip appearance="surface" position="bottom">
      <ng-template genericTooltipContent>
        <generic-badge tone="success">Active</generic-badge>
        <generic-badge tone="gold">Shared</generic-badge>
      </ng-template>
      <generic-badge interactive ariaLabel="More tags" size="sm">…</generic-badge>
    </generic-tooltip>
    <generic-tooltip text="Plain text"><button type="button">Plain</button></generic-tooltip>
    <generic-tooltip><button type="button">Empty</button></generic-tooltip>
  `,
})
class RichHost {}

describe('GenericTooltip rich content', () => {
  let fixture: ComponentFixture<RichHost>;
  const tooltip = (index: number) =>
    fixture.nativeElement.querySelectorAll('generic-tooltip')[index] as HTMLElement;
  const bubble = (index: number) =>
    document.getElementById(
      fixture.debugElement.queryAll(By.directive(GenericTooltip))[index].componentInstance
        .tooltipId,
    );
  const focus = (target: HTMLElement) => {
    target.dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
    fixture.detectChanges();
  };

  const setup = () => {
    fixture = TestBed.createComponent(RichHost);
    fixture.detectChanges();
  };

  it('renders the projected template instead of text, on the surface appearance', () => {
    setup();
    const trigger = tooltip(0).querySelector('button') as HTMLElement;
    expect(bubble(0)).toBeNull();
    focus(trigger);
    const rich = bubble(0) as HTMLElement;
    expect(rich.classList).toContain('surface');
    expect(rich.classList).toContain('pos-bottom');
    expect(rich.querySelectorAll('generic-badge')).toHaveLength(2);
    expect(rich.textContent).toContain('Active');
  });

  it('describes the focused trigger by the bubble, which has role tooltip', () => {
    setup();
    const trigger = tooltip(0).querySelector('button') as HTMLElement;
    focus(trigger);
    const rich = bubble(0) as HTMLElement;
    expect(trigger.getAttribute('aria-describedby')).toContain(rich.id);
    trigger.dispatchEvent(new FocusEvent('focusout', { bubbles: true }));
    fixture.detectChanges();
    expect(bubble(0)).toBeNull();
    expect(trigger.hasAttribute('aria-describedby')).toBe(false);
  });

  it('opens on hover, stays hoverable and closes with Escape without moving focus', () => {
    setup();
    const trigger = tooltip(0).querySelector('button') as HTMLButtonElement;
    trigger.focus();
    tooltip(0).dispatchEvent(new MouseEvent('mouseenter'));
    fixture.detectChanges();
    expect(bubble(0)?.classList).toContain('hoverable');
    trigger.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(bubble(0)).toBeNull();
    expect(document.activeElement).toBe(trigger);
  });

  it('keeps plain text working and never shows an empty bubble', () => {
    setup();
    focus(tooltip(1).querySelector('button') as HTMLElement);
    expect(bubble(1)?.textContent?.trim()).toBe('Plain text');
    expect(bubble(1)?.classList).not.toContain('surface');
    focus(tooltip(2).querySelector('button') as HTMLElement);
    expect(bubble(2)).toBeNull();
  });

  it('breaks long unspaced words inside the bubble and styles the surface from tokens', () => {
    const css = readFileSync('projects/tpi-ui/lib/tooltip/tooltip.css', 'utf8') as string;
    expect(css).toMatch(/\.bubble\s*{[^}]*overflow-wrap: anywhere/);
    expect(css).toMatch(/\.bubble\.surface\s*{[^}]*var\(--bg-surface\)[^}]*var\(--shadow-card\)/);
  });

  it('renders an interactive badge as a named native button without its own tooltip', () => {
    setup();
    const badge = tooltip(0).querySelector('generic-badge') as HTMLElement;
    const button = badge.querySelector('button.tpi-badge') as HTMLButtonElement;
    expect(button.type).toBe('button');
    expect(button.getAttribute('aria-label')).toBe('More tags');
    expect(button.classList).toContain('tpi-sm');
    expect(badge.querySelector('generic-tooltip')).toBeNull();
  });
});
