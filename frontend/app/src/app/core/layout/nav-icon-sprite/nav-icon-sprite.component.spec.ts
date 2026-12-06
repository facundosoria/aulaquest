import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { NAVIGATION_BY_ROLE } from '../navigation/navigation';
import { NavIconSpriteComponent } from './nav-icon-sprite.component';

describe('NavIconSpriteComponent', () => {
  function render(): HTMLElement {
    const fixture = TestBed.createComponent(NavIconSpriteComponent);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('is hidden from assistive technology and takes no space', () => {
    const svg = render().querySelector('svg');

    expect(svg?.getAttribute('aria-hidden')).toBe('true');
    expect(svg?.getAttribute('width')).toBe('0');
    expect(svg?.getAttribute('height')).toBe('0');
  });

  it('defines a symbol for every icon the navigation of any role uses', () => {
    const host = render();
    const used = new Set(
      Object.values(NAVIGATION_BY_ROLE).flatMap(role =>
        [...role.primary, ...role.secondary].map(item => item.icon),
      ),
    );

    expect(used.size).toBeGreaterThan(0);
    for (const icon of used) {
      expect(host.querySelector(`symbol#nav-${icon}`), `missing symbol nav-${icon}`).not.toBeNull();
    }
  });

  it('gives every symbol a viewBox and at least one shape', () => {
    for (const symbol of Array.from(render().querySelectorAll('symbol'))) {
      expect(symbol.getAttribute('viewBox'), symbol.id).toBe('0 0 24 24');
      expect(symbol.children.length, symbol.id).toBeGreaterThan(0);
    }
  });
});
