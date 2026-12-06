import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericLinkCard } from './link-card';

@Component({
  imports: [GenericLinkCard],
  template: `<generic-link-card title="main.ts" disabled />`,
})
class DisabledAttrHost {}

describe('GenericLinkCard', () => {
  function setup(inputs: Record<string, unknown> = {}) {
    const fixture = TestBed.createComponent(GenericLinkCard);
    fixture.componentRef.setInput('title', 'main.ts');
    for (const [key, value] of Object.entries(inputs)) fixture.componentRef.setInput(key, value);
    fixture.detectChanges();
    const button: HTMLButtonElement = fixture.nativeElement.querySelector('button');
    return { fixture, button };
  }

  it('renders a native button with type=button, title, meta and hint', () => {
    const { button } = setup({ meta: 'Línea 12', hint: 'Abrir comentario' });
    expect(button.type).toBe('button');
    expect(button.querySelector('.title')?.textContent).toBe('main.ts');
    expect(button.querySelector('.meta')?.textContent).toBe('· Línea 12');
    expect(button.querySelector('.hint')?.textContent).toBe('Abrir comentario');
  });

  it('omits meta and hint when empty', () => {
    const { button } = setup();
    expect(button.querySelector('.meta')).toBeNull();
    expect(button.querySelector('.hint')).toBeNull();
  });

  it('renders the leading icon plus the default trailing icons', () => {
    const { button } = setup();
    expect(button.querySelectorAll('generic-icon').length).toBe(3);
    expect(button.querySelector('.trailing')?.getAttribute('aria-hidden')).toBe('true');
  });

  it('honours custom trailing icons', () => {
    const { button } = setup({ trailingIcons: [] });
    expect(button.querySelectorAll('generic-icon').length).toBe(1);
  });

  it('emits activate on click', () => {
    const { fixture, button } = setup();
    let count = 0;
    fixture.componentInstance.activate.subscribe(() => count++);
    button.click();
    expect(count).toBe(1);
  });

  it('does not emit activate when disabled', () => {
    const { fixture, button } = setup({ disabled: true });
    let count = 0;
    fixture.componentInstance.activate.subscribe(() => count++);
    button.click();
    expect(button.disabled).toBe(true);
    expect(count).toBe(0);
  });

  it('accepts the bare disabled attribute', () => {
    const fixture = TestBed.createComponent(DisabledAttrHost);
    fixture.detectChanges();
    const button = fixture.nativeElement.querySelector('button') as HTMLButtonElement;
    expect(button.disabled).toBe(true);
  });

  it('uses an existing kit radius token', () => {
    const { button } = setup();
    expect(getComputedStyle(button).borderRadius).toBe('var(--radius-control)');
  });

  it('uses ariaLabel as the accessible name', () => {
    const { button } = setup({ ariaLabel: 'Ir a main.ts línea 12' });
    expect(button.getAttribute('aria-label')).toBe('Ir a main.ts línea 12');
  });

  it('falls back to title, meta and hint for the accessible name', () => {
    const { button } = setup({ meta: 'Línea 12', hint: 'Abrir' });
    expect(button.getAttribute('aria-label')).toBe('main.ts, Línea 12, Abrir');
  });

  it('applies maxWidth', () => {
    const { button } = setup({ maxWidth: '320px' });
    expect(button.style.maxWidth).toBe('320px');
  });
});
