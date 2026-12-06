import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { GenericBadge } from '@2026-p4-fe/ui';

import { CountBubbleDirective } from './count-bubble.directive';

@Component({
  imports: [GenericBadge, CountBubbleDirective],
  template: `
    <generic-badge class="inline" tone="danger" size="sm" appCountBubble>3</generic-badge>
    <generic-badge class="pinned" tone="danger" size="sm" appCountBubble corner>9+</generic-badge>
    <generic-badge class="plain" tone="danger" size="sm">Error</generic-badge>
  `,
})
class Host {}

describe('CountBubbleDirective', () => {
  const setup = (): HTMLElement => {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  const style = (root: HTMLElement, selector: string): CSSStyleDeclaration =>
    root.querySelector<HTMLElement>(selector)!.style;

  it('fills the danger chip with the kit danger fill and its on-colour text', () => {
    const inline = style(setup(), '.inline');
    expect(inline.getPropertyValue('--badge-danger-bg').trim()).toBe('var(--accent-danger-fill)');
    expect(inline.getPropertyValue('--badge-danger-border').trim()).toBe(
      'var(--accent-danger-fill)',
    );
    expect(inline.getPropertyValue('--badge-danger-text').trim()).toBe('var(--on-accent-danger)');
  });

  it('keeps the count in the flow unless it is pinned to a corner', () => {
    const inline = style(setup(), '.inline');
    expect(inline.position).toBe('');
    expect(inline.top).toBe('');
  });

  it('pins the bubble on the top-right corner of the trigger', () => {
    const pinned = style(setup(), '.pinned');
    expect(pinned.position).toBe('absolute');
    expect(pinned.top).toBe('-0.375rem');
    expect(pinned.right).toBe('-0.375rem');
    expect(pinned.pointerEvents).toBe('none');
  });

  it('leaves a badge without the directive as the kit soft chip', () => {
    expect(style(setup(), '.plain').getPropertyValue('--badge-danger-bg')).toBe('');
  });
});
