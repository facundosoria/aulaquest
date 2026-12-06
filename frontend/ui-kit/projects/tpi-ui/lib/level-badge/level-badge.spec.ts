import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericLevelBadge } from './level-badge';

describe('GenericLevelBadge', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericLevelBadge);
    fixture.componentRef.setInput('level', 7);
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const host: HTMLElement = fixture.nativeElement;
    return { fixture, host };
  }

  it('should render the prefix and the level number', () => {
    const { host } = setup();
    expect(host.querySelector('.prefix')?.textContent).toContain('Nivel');
    expect(host.querySelector('.number')?.textContent).toContain('7');
  });

  it('should build the accessible name from the prefix and the level', () => {
    expect(setup().host.getAttribute('aria-label')).toBe('Nivel 7');
  });

  it('should use the same overridable label for the prefix and the accessible name', () => {
    const { host } = setup({ levelLabel: 'Level' });
    expect(host.getAttribute('aria-label')).toBe('Level 7');
    expect(host.querySelector('.prefix')?.textContent).toContain('Level');
  });

  it('should expose the tone and the size as host classes', () => {
    expect(setup({ tone: 'primary', size: 'lg' }).host.className).toContain('tone-primary');
    expect(setup({ tone: 'primary', size: 'lg' }).host.className).toContain('size-lg');
  });
});
