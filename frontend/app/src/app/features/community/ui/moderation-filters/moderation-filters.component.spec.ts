import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { ModerationFiltersComponent } from './moderation-filters.component';

@Component({
  imports: [ModerationFiltersComponent],
  template: `
    <app-community-moderation-filters
      [searchValue]="value"
      searchLabel="Buscar"
      clearLabel="Limpiar búsqueda"
      searchFeedback="Registros encontrados: 3."
      (searchChange)="changes.push($event)"
      (searchSubmit)="submits.push($event)"
      (searchClear)="clears = clears + 1"
    >
      <select class="projected"></select>
    </app-community-moderation-filters>
  `,
})
class HostComponent {
  value = 'sp';
  changes: string[] = [];
  submits: string[] = [];
  clears = 0;
}

describe('ModerationFiltersComponent', () => {
  let fixture: ComponentFixture<HostComponent>;
  let host: HTMLElement;

  beforeEach(async () => {
    await TestBed.configureTestingModule({ imports: [HostComponent] }).compileComponents();
    fixture = TestBed.createComponent(HostComponent);
    fixture.detectChanges();
    host = fixture.nativeElement as HTMLElement;
  });

  function input(): HTMLInputElement {
    const field = host.querySelector<HTMLInputElement>('generic-search-field input');
    if (!field) throw new Error('Search field not rendered');
    return field;
  }

  it('puts the search field first and the projected selects after it', () => {
    const bar = host.querySelector('.filters');

    expect(bar?.firstElementChild?.tagName).toBe('GENERIC-SEARCH-FIELD');
    expect(bar?.lastElementChild?.classList.contains('projected')).toBe(true);
  });

  it('shows the label of the field, so it lines up with the labels of the selects', () => {
    expect(host.querySelector('generic-search-field label')?.textContent?.trim()).toBe('Buscar');
  });

  it('emits each keystroke and Enter with the current term', () => {
    input().value = 'spa';
    input().dispatchEvent(new Event('input'));
    input().dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));

    expect(fixture.componentInstance.changes).toEqual(['spa']);
    expect(fixture.componentInstance.submits).toEqual(['sp']);
  });

  it('shows the × while there is text, and emits a clear when it is pressed', () => {
    const clear = host.querySelector<HTMLButtonElement>('generic-search-field button');
    expect(clear?.getAttribute('aria-label')).toBe('Limpiar búsqueda');

    clear?.click();

    expect(fixture.componentInstance.clears).toBe(1);
    expect(fixture.componentInstance.changes).toEqual([]);
  });

  it('emits a clear when the text is deleted by hand', () => {
    input().value = '';
    input().dispatchEvent(new Event('input'));

    expect(fixture.componentInstance.clears).toBe(1);
  });

  it('announces the search state only to screen readers', () => {
    const status = host.querySelector('[role="status"]');

    expect(status?.classList.contains('tpi-sr-only')).toBe(true);
    expect(status?.textContent).toContain('Registros encontrados: 3.');
  });
});
