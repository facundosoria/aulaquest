import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { PrerequisiteOption, PrerequisiteSection } from '../../domain/prerequisite-options';
import { PrerequisiteFinderComponent } from './prerequisite-finder.component';

const element = (id: string, kind: 'node' | 'section', name: string): PrerequisiteOption => ({
  id,
  kind,
  name,
  path: '',
  blocked: false,
});

const SECTIONS: readonly PrerequisiteSection[] = [
  {
    element: element('u1', 'section', 'Angular'),
    nodes: [element('n1', 'node', 'Introducción')],
    sections: [],
  },
  {
    element: element('u2', 'section', 'Docker'),
    nodes: [element('n2', 'node', 'Contenedores')],
    sections: [],
  },
];

describe('PrerequisiteFinderComponent', () => {
  let fixture: ComponentFixture<PrerequisiteFinderComponent>;
  let finder: {
    search: { set(value: string): void };
    unit: { set(value: string): void };
    unitOptions(): { value: string; label: string }[];
    filtered(): readonly PrerequisiteSection[];
    visibleCount(): number;
    clearFilters(): void;
    setKind(value: string): void;
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [PrerequisiteFinderComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(PrerequisiteFinderComponent);
    fixture.componentRef.setInput('sections', SECTIONS);
    fixture.detectChanges();
    finder = fixture.componentInstance as unknown as typeof finder;
  });

  it('offers every section to filter by, after «all»', () => {
    expect(finder.unitOptions().map(option => option.value)).toEqual(['all', 'u1', 'u2']);
  });

  it('narrows the tree by what is searched and says when nothing is left', () => {
    finder.search.set('contened');
    expect(finder.filtered().map(section => section.element.id)).toEqual(['u2']);

    finder.search.set('nada que ver');
    expect(finder.visibleCount()).toBe(0);

    finder.clearFilters();
    expect(finder.visibleCount()).toBe(4);
  });

  it('ignores a kind it does not know', () => {
    finder.setKind('node');
    finder.setKind('basura');

    expect(finder.visibleCount()).toBe(4);
  });

  it('shows what was searched and clears it from the empty state in cards', () => {
    fixture.componentRef.setInput('layout', 'cards');
    finder.search.set('xyz');
    fixture.detectChanges();
    const host = fixture.nativeElement as HTMLElement;

    expect(host.textContent).toContain('No hay secciones ni nodos que se llamen «xyz»');
    const clear = Array.from(host.querySelectorAll('button')).find(button =>
      button.textContent?.includes('Limpiar búsqueda'),
    );
    clear!.click();
    fixture.detectChanges();

    expect(finder.visibleCount()).toBe(4);
    expect(host.querySelector('app-prerequisite-picker')).not.toBeNull();
  });

  it('keeps a section the teacher opened through a search that matches nothing', () => {
    const host = fixture.nativeElement as HTMLElement;
    const foldOf = (name: string): HTMLElement =>
      Array.from(host.querySelectorAll<HTMLElement>('[data-prerequisite-fold]')).find(fold =>
        fold.closest('.row')?.textContent?.includes(name),
      )!;
    foldOf('Angular').click();
    fixture.detectChanges();
    expect(foldOf('Angular').getAttribute('aria-expanded')).toBe('true');

    finder.search.set('nada que ver');
    fixture.detectChanges();
    const tree = host.querySelector<HTMLElement>('.tree')!;
    expect(tree.hidden).toBe(true);
    expect(host.textContent).toContain('coincide con la búsqueda');

    finder.clearFilters();
    fixture.detectChanges();

    expect(tree.hidden).toBe(false);
    expect(foldOf('Angular').getAttribute('aria-expanded')).toBe('true');
    expect(foldOf('Docker').getAttribute('aria-expanded')).toBe('false');
  });
});
