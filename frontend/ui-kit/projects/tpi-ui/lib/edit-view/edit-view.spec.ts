import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, describe, expect, it } from 'vitest';
import { GenericEditView } from './edit-view';

@Component({
  imports: [GenericEditView],
  template: `
    <generic-edit-view
      [title]="title()"
      [recordKey]="key()"
      summary="Entregó el 14/10 18:32 · Intento 2"
      [dirty]="dirty()"
      [saveDisabled]="saveDisabled()"
      [saveDescribedBy]="saveDescribedBy()"
      (cancelled)="log.push('cancelled')"
      (save)="log.push('save')"
    >
      <span badge>Por corregir</span>
      <input aria-label="Nota" />
      <dl aside>
        <dt>Intento</dt>
        <dd>2</dd>
      </dl>
    </generic-edit-view>
  `,
})
class Host {
  readonly title = signal('Ana Torres');
  readonly key = signal(1);
  readonly dirty = signal(false);
  readonly saveDisabled = signal(false);
  readonly saveDescribedBy = signal<string | null>(null);
  readonly log: string[] = [];
}

const mounted: HTMLElement[] = [];

function setup(dirty = false) {
  const fixture = TestBed.createComponent(Host);
  fixture.componentInstance.dirty.set(dirty);
  document.body.appendChild(fixture.nativeElement);
  mounted.push(fixture.nativeElement);
  fixture.detectChanges();
  const el: HTMLElement = fixture.nativeElement;
  const button = (text: string) =>
    [...el.querySelectorAll('button')].find(
      b => b.textContent?.replace(/[‹›]/g, '').trim() === text,
    ) as HTMLButtonElement | undefined;
  return { fixture, el, button, log: fixture.componentInstance.log };
}

describe('GenericEditView', () => {
  // Runs even when an assertion fails, so a leftover host cannot affect the focus tests.
  afterEach(() => {
    mounted.splice(0).forEach(host => host.remove());
  });

  it('renders the header, the form, the aside and focuses the title', () => {
    const { el } = setup();
    const title = el.querySelector('h2')!;
    expect(title.textContent).toContain('Ana Torres');
    expect(el.textContent).toContain('Entregó el 14/10 18:32 · Intento 2');
    expect(el.querySelector('.title-row [badge]')).not.toBeNull();
    expect(el.querySelector('.aside dl')).not.toBeNull();
    expect(document.activeElement).toBe(title);
  });

  it('moves focus to the title when the record changes, not when the title changes', () => {
    const { fixture, el } = setup();
    const input = el.querySelector('input')!;
    input.focus();
    fixture.componentInstance.title.set('Ana Torres (editado)');
    fixture.detectChanges();
    expect(document.activeElement).toBe(input);

    fixture.componentInstance.key.set(2);
    fixture.detectChanges();
    expect(document.activeElement).toBe(el.querySelector('h2'));
  });

  it('disables Save without changes and enables it with changes', () => {
    const clean = setup();
    expect(clean.button('Guardar')!.disabled).toBe(true);
    expect(clean.el.textContent).not.toContain('Cambios sin guardar');

    const dirty = setup(true);
    expect(dirty.button('Guardar')!.disabled).toBe(false);
    expect(dirty.el.querySelector('[role="status"]')!.textContent).toContain('Cambios sin guardar');
  });

  it('keeps Save disabled with saveDisabled even with changes and emits no save', () => {
    const { fixture, button, log } = setup(true);
    fixture.componentInstance.saveDisabled.set(true);
    fixture.detectChanges();
    expect(button('Guardar')!.disabled).toBe(true);
    button('Guardar')!.click();
    expect(log).toEqual([]);
  });

  it('keeps the unsaved-changes notice while saveDisabled is on', () => {
    const { fixture, el } = setup(true);
    fixture.componentInstance.saveDisabled.set(true);
    fixture.detectChanges();
    expect(el.querySelector('[role="status"]')!.textContent).toContain('Cambios sin guardar');
  });

  it('still asks before discarding when saveDisabled is on', () => {
    const { fixture, button, log, el } = setup(true);
    fixture.componentInstance.saveDisabled.set(true);
    fixture.detectChanges();
    button('Cancelar')!.click();
    fixture.detectChanges();
    expect(log).toEqual([]);
    expect(el.querySelector('[role="dialog"]')?.textContent).toContain('¿Descartar los cambios?');
  });

  it('enables Save again when saveDisabled turns off', () => {
    const { fixture, button } = setup(true);
    fixture.componentInstance.saveDisabled.set(true);
    fixture.detectChanges();
    fixture.componentInstance.saveDisabled.set(false);
    fixture.detectChanges();
    expect(button('Guardar')!.disabled).toBe(false);
  });

  it('keeps Save disabled when saveDisabled is on and there are no changes', () => {
    const { fixture, button } = setup(false);
    fixture.componentInstance.saveDisabled.set(true);
    fixture.detectChanges();
    expect(button('Guardar')!.disabled).toBe(true);
  });

  it('points Save to the element explaining why it is disabled', () => {
    const { fixture, button } = setup(true);
    expect(button('Guardar')!.hasAttribute('aria-describedby')).toBe(false);
    fixture.componentInstance.saveDisabled.set(true);
    fixture.componentInstance.saveDescribedBy.set('nota-error');
    fixture.detectChanges();
    expect(button('Guardar')!.getAttribute('aria-describedby')).toBe('nota-error');

    fixture.componentInstance.saveDescribedBy.set(null);
    fixture.detectChanges();
    expect(button('Guardar')!.hasAttribute('aria-describedby')).toBe(false);
  });

  it('leaves aria-describedby off while Save is enabled, even if saveDescribedBy is set', () => {
    const { fixture, button } = setup(true);
    fixture.componentInstance.saveDescribedBy.set('nota-error');
    fixture.detectChanges();
    expect(button('Guardar')!.disabled).toBe(false);
    expect(button('Guardar')!.hasAttribute('aria-describedby')).toBe(false);

    fixture.componentInstance.saveDisabled.set(true);
    fixture.detectChanges();
    expect(button('Guardar')!.getAttribute('aria-describedby')).toBe('nota-error');

    fixture.componentInstance.saveDisabled.set(false);
    fixture.detectChanges();
    expect(button('Guardar')!.hasAttribute('aria-describedby')).toBe(false);
  });

  it('has no back link nor previous/next buttons', () => {
    const { el } = setup();
    expect(el.textContent).not.toContain('Volver');
    expect(el.textContent).not.toContain('Anterior');
  });

  it('cancels at once without changes', () => {
    const { button, log } = setup();
    button('Cancelar')!.click();
    expect(log).toEqual(['cancelled']);
  });

  it('asks before cancelling with unsaved changes', () => {
    const { fixture, button, log, el } = setup(true);
    button('Cancelar')!.click();
    fixture.detectChanges();
    expect(log).toEqual([]);
    expect(el.querySelector('[role="dialog"]')?.textContent).toContain('¿Descartar los cambios?');

    button('Seguir editando')!.click();
    fixture.detectChanges();
    expect(el.querySelector('[role="dialog"]')).toBeNull();
    expect(log).toEqual([]);

    button('Cancelar')!.click();
    fixture.detectChanges();
    button('Descartar cambios')!.click();
    fixture.detectChanges();
    expect(log).toEqual(['cancelled']);
  });

  it('emits save and has no save-and-next button', () => {
    const { button, log, el } = setup(true);
    button('Guardar')!.click();
    expect(log).toEqual(['save']);
    expect(el.textContent).not.toContain('Guardar y siguiente');
  });
});
