import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { describe, expect, it, vi } from 'vitest';
import { GenericDropdown } from '../dropdown/dropdown';
import { GenericContentCard } from './content-card';

@Component({
  imports: [GenericContentCard],
  template: `<generic-content-card title="Programación III">
    <span detail>40%</span>
    <button footer>Entrar</button>
  </generic-content-card>`,
})
class Host {}

@Component({
  imports: [GenericContentCard],
  template: `<generic-content-card title="Bases de Datos" [muted]="true">
    <span detail>Borrador</span>
    <span detail>Solo lectura</span>
  </generic-content-card>`,
})
class BadgesHost {}

describe('GenericContentCard', () => {
  const render = (inputs: Record<string, unknown>) => {
    const fixture = TestBed.createComponent(GenericContentCard);
    for (const [name, value] of Object.entries({ title: 'Programación III', ...inputs }))
      fixture.componentRef.setInput(name, value);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  it('shows title and subtitle, and no link without href', () => {
    const root = render({ subtitle: 'Comisión A' });
    expect(root.querySelector('[role="heading"]')?.textContent?.trim()).toBe('Programación III');
    expect(root.querySelector('.subtitle')?.textContent).toContain('Comisión A');
    expect(root.querySelector('a')).toBeNull();
  });

  it('makes the title the whole-card link when href is set', () => {
    const link = render({ href: '/courses/12' }).querySelector('a');
    expect(link?.getAttribute('href')).toBe('/courses/12');
    expect(link?.textContent?.trim()).toBe('Programación III');
  });

  it('uses the colour for the band and falls back to the border token', () => {
    const band = (root: HTMLElement) => root.querySelector<HTMLElement>('.band')!.style.background;
    expect(band(render({ color: 'rgb(37, 99, 235)' }))).toBe('rgb(37, 99, 235)');
    expect(band(render({}))).toContain('--border-subtle');
  });

  it('hides the menu without actions and names it after the item with them', () => {
    expect(render({}).querySelector('generic-dropdown')).toBeNull();
    const root = render({ actions: [{ id: 'edit', label: 'Editar' }] });
    expect(root.querySelector('button')?.getAttribute('aria-label')).toBe(
      'Acciones de Programación III',
    );
  });

  it('projects the detail and footer slots', () => {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const el = fixture.nativeElement as HTMLElement;
    expect(el.querySelector('.detail')?.textContent).toContain('40%');
    expect(el.querySelector('.footer button')?.textContent).toContain('Entrar');
  });

  it('projects several badges side by side in the detail slot', () => {
    const fixture = TestBed.createComponent(BadgesHost);
    fixture.detectChanges();
    const detail = (fixture.nativeElement as HTMLElement).querySelector('.detail')!;
    expect([...detail.querySelectorAll('[detail]')].map(e => e.textContent)).toEqual([
      'Borrador',
      'Solo lectura',
    ]);
  });

  it('dims the title only when muted', () => {
    const create = (muted: boolean) => {
      const fixture = TestBed.createComponent(GenericContentCard);
      fixture.componentRef.setInput('title', 'Álgebra');
      fixture.componentRef.setInput('muted', muted);
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    };
    expect(create(false).classList.contains('is-muted')).toBe(false);
    expect(create(true).classList.contains('is-muted')).toBe(true);
  });

  it('wraps the band, body and footer so the card keeps its minimum height', () => {
    const inner = render({}).querySelector('.inner')!;
    expect(inner.querySelector('.band')).toBeTruthy();
    expect(inner.querySelector('.body')).toBeTruthy();
    expect(inner.querySelector('.footer')).toBeTruthy();
  });

  it('switches to the row layout', () => {
    const fixture = TestBed.createComponent(GenericContentCard);
    fixture.componentRef.setInput('title', 'x');
    fixture.componentRef.setInput('layout', 'row');
    fixture.detectChanges();
    expect(fixture.nativeElement.classList.contains('is-row')).toBe(true);
  });

  it('sets the heading level, 3 by default', () => {
    const level = (root: HTMLElement) =>
      root.querySelector('[role="heading"]')?.getAttribute('aria-level');
    expect(level(render({}))).toBe('3');
    expect(level(render({ headingLevel: 2 }))).toBe('2');
  });

  it('emits opened with the click on the link', () => {
    const fixture = TestBed.createComponent(GenericContentCard);
    fixture.componentRef.setInput('title', 'x');
    fixture.componentRef.setInput('href', '/courses/12');
    fixture.detectChanges();
    const spy = vi.fn((e: MouseEvent) => e.preventDefault());
    fixture.componentInstance.opened.subscribe(spy);
    (fixture.nativeElement as HTMLElement).querySelector('a')!.click();
    expect(spy).toHaveBeenCalledOnce();
    expect(spy.mock.calls[0][0]).toBeInstanceOf(MouseEvent);
  });

  it('re-emits the picked menu entry as actionSelect', () => {
    const item = { id: 'edit', label: 'Editar' };
    const fixture = TestBed.createComponent(GenericContentCard);
    fixture.componentRef.setInput('title', 'x');
    fixture.componentRef.setInput('actions', [item]);
    fixture.detectChanges();
    const spy = vi.fn();
    fixture.componentInstance.actionSelect.subscribe(spy);
    fixture.debugElement
      .query(By.directive(GenericDropdown))
      .componentInstance.itemSelect.emit(item);
    expect(spy).toHaveBeenCalledWith(item);
  });

  it('draws a cover tinted with the colour, hidden from assistive technology', () => {
    const root = render({ cover: true, color: '#2563eb' });
    expect(root.classList.contains('has-cover')).toBe(true);
    const cover = root.querySelector<HTMLElement>('.cover');
    expect(cover?.getAttribute('aria-hidden')).toBe('true');
    expect(cover?.style.getPropertyValue('--cover-color')).toBe('#2563eb');
  });

  it('draws no cover by default, in row layout or without a colour', () => {
    for (const inputs of [
      { color: '#2563eb' },
      { cover: true, color: '#2563eb', layout: 'row' },
      { cover: true },
    ]) {
      const root = render(inputs);
      expect(root.querySelector('.cover')).toBeNull();
      expect(root.classList.contains('has-cover')).toBe(false);
    }
  });

  it('leaves the footer and detail empty (hidden by :empty) when nothing is projected', () => {
    const root = render({});
    expect(root.querySelector('.footer')?.childNodes.length).toBe(0);
    expect(root.querySelector('.detail')?.childNodes.length).toBe(0);
  });
});
