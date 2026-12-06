import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';

import { provideFakeI18n } from '../../../core/i18n/i18n-testing';
import { ListFilterBarComponent } from './list-filter-bar.component';

@Component({
  imports: [ListFilterBarComponent],
  template: `
    <app-list-filter-bar
      label="Filtros de desafíos"
      [activeCount]="active()"
      [total]="total()"
      [hasMore]="hasMore()"
      [moreCount]="moreCount()"
      [embedded]="embedded()"
      [hideCount]="hideCount()"
      (cleared)="clears = clears + 1"
    >
      <input search class="q" aria-label="Buscar" />
      <select filters class="status" aria-label="Estado"></select>
      <span end class="sort">Orden</span>
      <span more class="secondary">Secundario</span>
    </app-list-filter-bar>
  `,
})
class Host {
  readonly active = signal(0);
  readonly total = signal<number | null>(null);
  readonly hasMore = signal(false);
  readonly moreCount = signal(0);
  readonly embedded = signal(false);
  readonly hideCount = signal(false);
  clears = 0;
}

describe('ListFilterBarComponent', () => {
  const setup = () => {
    TestBed.configureTestingModule({
      providers: [
        provideFakeI18n({
          'common.actions.clearFiltersCount': 'Limpiar filtros ({{ count }})',
          'common.filters.results': '{{ count }} resultados',
          'common.filters.resultsOne': '1 resultado',
          'common.filters.more': 'Más filtros',
        }),
      ],
    });
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    return { fixture, host: fixture.componentInstance, root };
  };

  it('renders a labelled search region with the projected controls in order', () => {
    const { root } = setup();
    const bar = root.querySelector('.filter-bar');
    expect(bar?.getAttribute('role')).toBe('search');
    expect(bar?.getAttribute('aria-label')).toBe('Filtros de desafíos');
    const order = [...root.querySelectorAll('.q, .status, .sort')].map(el => el.className);
    expect(order).toEqual(['q', 'status', 'sort']);
  });

  it('drops the search role when embedded', () => {
    const { fixture, host, root } = setup();
    host.embedded.set(true);
    fixture.detectChanges();
    expect(root.querySelector('.filter-bar')?.hasAttribute('role')).toBe(false);
  });

  it('shows "clear filters (n)" only with active filters and emits cleared', () => {
    const { fixture, host, root } = setup();
    expect(root.querySelector('generic-button.clear')).toBeNull();

    host.active.set(2);
    fixture.detectChanges();
    const clear = root.querySelector<HTMLElement>('generic-button.clear');
    expect(clear?.textContent).toContain('Limpiar filtros (2)');

    clear?.querySelector('button')?.click();
    expect(host.clears).toBe(1);
  });

  it('keeps the status region mounted and fills it with the total', () => {
    const { fixture, host, root } = setup();
    const status = () => root.querySelector('.results-count');
    expect(status()?.getAttribute('role')).toBe('status');
    expect(status()?.textContent?.trim()).toBe('');

    host.total.set(12);
    fixture.detectChanges();
    expect(status()?.textContent).toContain('12 resultados');

    host.total.set(1);
    fixture.detectChanges();
    expect(status()?.textContent).toContain('1 resultado');
  });

  it('can keep the count for screen readers only', () => {
    const { fixture, host, root } = setup();
    const status = (): Element | null => root.querySelector('.results-count');
    host.total.set(12);
    fixture.detectChanges();
    expect(status()?.classList.contains('tpi-sr-only')).toBe(false);

    host.hideCount.set(true);
    fixture.detectChanges();
    expect(status()?.classList.contains('tpi-sr-only')).toBe(true);
    expect(status()?.getAttribute('role')).toBe('status');
    expect(status()?.textContent).toContain('12 resultados');
  });

  it('folds the secondary filters in a disclosure only when asked', () => {
    const { fixture, host, root } = setup();
    expect(root.querySelector('generic-disclosure')).toBeNull();

    host.hasMore.set(true);
    fixture.detectChanges();
    expect(root.querySelector('generic-disclosure')?.textContent).toContain('Más filtros');
  });
});
