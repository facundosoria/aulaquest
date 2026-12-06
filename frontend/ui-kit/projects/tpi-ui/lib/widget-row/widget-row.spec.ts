import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericWidgetRow } from './widget-row';

describe('GenericWidgetRow', () => {
  function render(inputs: Record<string, unknown> = { title: 'Parcial' }): HTMLElement {
    const fixture = TestBed.createComponent(GenericWidgetRow);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('should render the title and nothing else by default', () => {
    const el = render();
    expect(el.querySelector('.title')?.textContent?.trim()).toBe('Parcial');
    expect(el.querySelector('.subtitle')).toBeNull();
    expect(el.querySelector('.value')).toBeNull();
  });

  it('should put the value under the subtitle when asked', () => {
    const el = render({
      title: 'Cursada',
      subtitle: 'Anónima',
      value: 'Pendiente',
      valuePosition: 'below',
    });
    expect(el.querySelector('.texts .value')?.textContent?.trim()).toBe('Pendiente');
    expect(el.querySelectorAll('.value').length).toBe(1);
    const end = render({ title: 'Cursada', value: 'Pendiente' });
    expect(end.querySelector('.texts .value')).toBeNull();
    expect(end.querySelector('.row > .value')).not.toBeNull();
  });

  it('should render subtitle and value', () => {
    const el = render({ title: 'Parcial', subtitle: 'BASE DE DATOS I · 5 nov', value: '95 / 100' });
    expect(el.querySelector('.subtitle')?.textContent?.trim()).toBe('BASE DE DATOS I · 5 nov');
    expect(el.querySelector('.value')?.textContent?.trim()).toBe('95 / 100');
  });

  it('should keep the full texts as native tooltips for truncated text', () => {
    const el = render({ title: 'Un título muy largo', subtitle: 'Una materia muy larga' });
    expect(el.querySelector('.title')?.getAttribute('title')).toBe('Un título muy largo');
    expect(el.querySelector('.subtitle')?.getAttribute('title')).toBe('Una materia muy larga');
  });

  it('should default the value tone to neutral and reflect the given tone', () => {
    const neutral = render({ title: 'a', value: '1' });
    expect(neutral.querySelector('.value')?.getAttribute('data-tone')).toBe('neutral');
    const warning = render({ title: 'a', value: '1', tone: 'warning' });
    expect(warning.querySelector('.value')?.getAttribute('data-tone')).toBe('warning');
  });

  it('should draw a decorative marker only when a colour is given', () => {
    expect(render().querySelector('.marker')).toBeNull();
    const marker = render({ title: 'a', marker: 'var(--category-1)' }).querySelector(
      '.marker',
    ) as HTMLElement;
    expect(marker.getAttribute('aria-hidden')).toBe('true');
    expect(marker.style.background).toContain('var(--category-1)');
  });

  it('should never wrap the value and should reserve its own column', () => {
    const el = render({ title: 'a', value: '95 / 100' });
    expect(getComputedStyle(el.querySelector('.value') as HTMLElement).whiteSpace).toBe('nowrap');
    expect(getComputedStyle(el.querySelector('.row') as HTMLElement).display).toBe('grid');
  });

  it('should hide overflowing title text', () => {
    const el = render({ title: 'a' });
    expect(getComputedStyle(el.querySelector('.title') as HTMLElement).overflow).toBe('hidden');
  });

  it('should render the value inside a generic-badge when valueAppearance is badge', () => {
    const el = render({
      title: 'Parcial',
      value: '95 / 100',
      tone: 'warning',
      valueAppearance: 'badge',
    });
    expect(el.querySelector('.value')).toBeNull();
    const badge = el.querySelector('generic-badge');
    expect(badge?.textContent?.trim()).toBe('95 / 100');
  });

  it('should apply the interactive class only when enabled', () => {
    const plain = render({ title: 'Parcial' });
    expect(plain.classList.contains('is-interactive')).toBe(false);
    const active = render({ title: 'Parcial', interactive: true });
    expect(active.classList.contains('is-interactive')).toBe(true);
  });
});
