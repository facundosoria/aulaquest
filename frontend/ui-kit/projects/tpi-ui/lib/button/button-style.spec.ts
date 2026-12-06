import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GenericButtonStyle } from './button-style';
import { ButtonVariant } from './button';

@Component({
  imports: [GenericButtonStyle],
  template: `
    <a genericButton variant="secondary" href="/mis-cursos">Ver mis cursos</a>
    <button genericButton type="button">Guardar</button>
    <a genericButton block href="/bare-attr">Bare attribute</a>
    <a
      genericButton
      [variant]="variant()"
      [size]="size()"
      [iconOnly]="iconOnly()"
      [block]="block()"
      [destructive]="destructive()"
      href="/x"
      id="dynamic"
      >X</a
    >
  `,
})
class Host {
  readonly variant = signal<ButtonVariant>('primary');
  readonly size = signal<'sm' | 'md' | 'lg'>('md');
  readonly iconOnly = signal(false);
  readonly block = signal(false);
  readonly destructive = signal(false);
}

describe('GenericButtonStyle', () => {
  function setup() {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    return {
      fixture,
      host: fixture.componentInstance,
      link: fixture.nativeElement.querySelector('a[href="/mis-cursos"]') as HTMLAnchorElement,
      button: fixture.nativeElement.querySelector('button') as HTMLButtonElement,
      dynamic: fixture.nativeElement.querySelector('#dynamic') as HTMLAnchorElement,
      bareAttr: fixture.nativeElement.querySelector('a[href="/bare-attr"]') as HTMLAnchorElement,
    };
  }

  it('should style a native anchor without taking over its href', () => {
    const { link } = setup();
    expect(link.tagName).toBe('A');
    expect(link.getAttribute('href')).toBe('/mis-cursos');
    expect(link.classList).toContain('tpi-btn');
    expect(link.classList).toContain('tpi-btn-secondary');
  });

  it('should style a native button with the default primary variant', () => {
    const { button } = setup();
    expect(button.tagName).toBe('BUTTON');
    expect(button.classList).toContain('tpi-btn');
    expect(button.classList).toContain('tpi-btn-primary');
  });

  it('should not apply size, block or icon classes by default', () => {
    const { button } = setup();
    expect(button.classList).not.toContain('tpi-btn-sm');
    expect(button.classList).not.toContain('tpi-btn-lg');
    expect(button.classList).not.toContain('tpi-btn-block');
    expect(button.classList).not.toContain('tpi-btn-icon');
    expect(button.classList).not.toContain('tpi-danger');
  });

  it('should map every current variant to its kit class', () => {
    const { fixture, host, dynamic } = setup();
    for (const variant of [
      'primary',
      'secondary',
      'gold',
      'success',
      'danger',
      'ghost',
      'quiet',
      'scene',
      'scene-success',
      'scene-danger',
    ] as const) {
      host.variant.set(variant);
      fixture.detectChanges();
      expect(dynamic.classList).toContain(`tpi-btn-${variant}`);
    }
  });

  it('should map legacy variant names to the current ones', () => {
    const { fixture, host, dynamic } = setup();
    for (const [legacy, current] of [
      ['cyan', 'primary'],
      ['magenta', 'secondary'],
      ['green', 'success'],
    ] as const) {
      host.variant.set(legacy);
      fixture.detectChanges();
      expect(dynamic.classList).toContain(`tpi-btn-${current}`);
      expect(dynamic.classList).not.toContain(`tpi-btn-${legacy}`);
    }
  });

  it('should use tpi-linkbtn instead of the tpi-btn family for the link variant', () => {
    const { fixture, host, dynamic } = setup();
    host.variant.set('link');
    fixture.detectChanges();
    expect(dynamic.classList).toContain('tpi-linkbtn');
    expect(dynamic.classList).not.toContain('tpi-btn');
    expect(dynamic.classList).not.toContain('tpi-btn-link');
  });

  it('should add tpi-danger to a destructive link variant', () => {
    const { fixture, host, dynamic } = setup();
    host.variant.set('link');
    host.destructive.set(true);
    fixture.detectChanges();
    expect(dynamic.classList).toContain('tpi-linkbtn');
    expect(dynamic.classList).toContain('tpi-danger');
  });

  it('should apply the size, icon-only, block and destructive modifiers', () => {
    const { fixture, host, dynamic } = setup();
    host.size.set('sm');
    fixture.detectChanges();
    expect(dynamic.classList).toContain('tpi-btn-sm');

    host.size.set('lg');
    fixture.detectChanges();
    expect(dynamic.classList).toContain('tpi-btn-lg');
    expect(dynamic.classList).not.toContain('tpi-btn-sm');

    host.iconOnly.set(true);
    host.block.set(true);
    host.destructive.set(true);
    fixture.detectChanges();
    expect(dynamic.classList).toContain('tpi-btn-icon');
    expect(dynamic.classList).toContain('tpi-btn-block');
    expect(dynamic.classList).toContain('tpi-danger');
  });

  it('should apply a boolean modifier passed as a bare attribute, with no binding', () => {
    const { bareAttr } = setup();
    expect(bareAttr.classList).toContain('tpi-btn-block');
  });

  it('should keep the consumer own attributes on the element', () => {
    const { dynamic } = setup();
    expect(dynamic.getAttribute('href')).toBe('/x');
    expect(dynamic.getAttribute('id')).toBe('dynamic');
  });
});
