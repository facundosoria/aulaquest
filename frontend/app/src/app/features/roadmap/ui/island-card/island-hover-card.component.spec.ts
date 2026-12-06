import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { Section } from '../../domain/world-gen/world-types';
import { IslandHoverCardComponent } from './island-hover-card.component';

const SECTION = {
  id: 'z1',
  title: 'Base de Datos II',
  description: '',
  modules: [],
} as unknown as Section;

describe('IslandHoverCardComponent', () => {
  function mount(section: Section): HTMLElement {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(IslandHoverCardComponent);
    fixture.componentRef.setInput('section', section);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('is a pill with only the name of the island', () => {
    const root = mount(SECTION);

    expect(root.querySelector('.hover-title')?.textContent).toContain('Base de Datos II');
    expect(root.querySelector('.hover-stars')).toBeNull();
    expect(root.querySelector('.hover-stat')).toBeNull();
  });

  it('keeps the whole name in its title, to cut it inside the pill', () => {
    const long = 'Fundamentos de Bases de Datos Relacionales y No Relacionales de la Cursada';
    const root = mount({ ...SECTION, title: long });

    expect(root.querySelector('.hover-title')?.getAttribute('title')).toBe(long);
  });

  it('takes the material of the biome of the island', () => {
    const root = mount({ ...SECTION, biome: 'lava' });

    expect(root.querySelector('.hover-card')?.getAttribute('data-biome')).toBe('lava');
  });

  it('shows the place of the unit on the route, and nothing for a zone', () => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(IslandHoverCardComponent);
    fixture.componentRef.setInput('section', SECTION);
    fixture.componentRef.setInput('orderLabel', 'Unidad 3 de 6');
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelector('.hover-order')?.textContent).toContain('Unidad 3 de 6');

    fixture.componentRef.setInput('orderLabel', null);
    fixture.detectChanges();

    expect(root.querySelector('.hover-order')).toBeNull();
  });
  it('puts a lock in front of the name of a locked unit', () => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(IslandHoverCardComponent);
    fixture.componentRef.setInput('section', SECTION);
    fixture.componentRef.setInput('locked', true);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelector('.hover-lock')?.getAttribute('aria-label')).toBeTruthy();
    expect(root.querySelector('.hover-card')?.classList).toContain('locked');
    expect(root.querySelector('.hover-done')).toBeNull();
  });

  it('puts a tick after the name of a complete unit', () => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    const fixture = TestBed.createComponent(IslandHoverCardComponent);
    fixture.componentRef.setInput('section', SECTION);
    fixture.componentRef.setInput('complete', true);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;

    expect(root.querySelector('.hover-done')?.getAttribute('aria-label')).toBeTruthy();
    expect(root.querySelector('.hover-lock')).toBeNull();
  });

  it('shows no state for a unit that is open and unfinished', () => {
    const root = mount(SECTION);

    expect(root.querySelector('.hover-state')).toBeNull();
  });
});
