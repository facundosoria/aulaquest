import { LiveAnnouncer } from '@angular/cdk/a11y';
import { ChangeDetectionStrategy, Component, signal } from '@angular/core';
import { type ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { describe, expect, it, vi } from 'vitest';

import {
  GenericButton,
  GenericCallout,
  GenericDrawer,
  GenericEmptyState,
  GenericInput,
  GenericListItem,
  GenericPagination,
  GenericSegmented,
  GenericSpinner,
} from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type {
  ChallengePoolChoices,
  ChallengePoolItem,
} from '../../data-access/challenge-pool/challenge-pool.models';
import { ExistingChallengeDrawerComponent } from './existing-challenge-drawer.component';

const SAMPLE_ITEMS: ChallengePoolItem[] = [
  {
    challengeId: 'ch-1',
    type: 'THEORETICAL',
    title: 'Árboles binarios de búsqueda',
    difficulty: 'BASIC',
    authorId: 'author-1',
  },
  {
    challengeId: 'ch-2',
    type: 'PRACTICAL',
    title: 'Consultas con JOIN',
    difficulty: 'MEDIUM',
    authorId: 'author-1',
  },
  {
    challengeId: 'ch-3',
    type: 'PRACTICAL',
    title: 'Recursión y memorización',
    difficulty: 'ADVANCED',
    authorId: 'author-2',
  },
];

@Component({
  selector: 'app-existing-challenge-drawer-host',
  imports: [ExistingChallengeDrawerComponent],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <app-existing-challenge-drawer
      [(open)]="open"
      [items]="items()"
      [status]="status()"
      [value]="value()"
      [xpFor]="xpFor()"
      (chosen)="onChosen($event)"
      (retry)="onRetry()"
    />
  `,
})
class DrawerHostComponent {
  readonly open = signal(false);
  readonly items = signal<readonly ChallengePoolItem[]>(SAMPLE_ITEMS);
  readonly status = signal<ChallengePoolChoices['status']>('ready');
  readonly value = signal<string | null>(null);
  readonly xpFor = signal<(difficulty: string) => number | null>(() => null);
  readonly onChosen = vi.fn<(challengeId: string) => void>();
  readonly onRetry = vi.fn<() => void>();
}

describe('ExistingChallengeDrawerComponent', () => {
  async function createHost(initial?: {
    open?: boolean;
    items?: ChallengePoolItem[];
    status?: ChallengePoolChoices['status'];
    value?: string | null;
    xpFor?: (difficulty: string) => number | null;
  }): Promise<ComponentFixture<DrawerHostComponent>> {
    await TestBed.configureTestingModule({
      imports: [DrawerHostComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();

    const fixture = TestBed.createComponent(DrawerHostComponent);
    if (initial?.items !== undefined) fixture.componentInstance.items.set(initial.items);
    if (initial?.status !== undefined) fixture.componentInstance.status.set(initial.status);
    if (initial?.value !== undefined) fixture.componentInstance.value.set(initial.value);
    if (initial?.xpFor !== undefined) fixture.componentInstance.xpFor.set(initial.xpFor);
    fixture.componentInstance.open.set(initial?.open ?? true);
    fixture.detectChanges();
    return fixture;
  }

  function rootOf(fixture: ComponentFixture<DrawerHostComponent>): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function searchInput(fixture: ComponentFixture<DrawerHostComponent>): HTMLInputElement {
    return rootOf(fixture).querySelector<HTMLInputElement>('generic-input input')!;
  }

  function typeSearch(fixture: ComponentFixture<DrawerHostComponent>, query: string): void {
    const input = searchInput(fixture);
    input.value = query;
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
  }

  function filterButtons(fixture: ComponentFixture<DrawerHostComponent>): HTMLButtonElement[] {
    return Array.from(
      rootOf(fixture).querySelectorAll<HTMLButtonElement>('generic-segmented button'),
    );
  }

  function listItems(fixture: ComponentFixture<DrawerHostComponent>): HTMLElement[] {
    return Array.from(
      rootOf(fixture).querySelectorAll<HTMLElement>('[role="radiogroup"] generic-list-item'),
    );
  }

  function listItemIds(fixture: ComponentFixture<DrawerHostComponent>): string[] {
    return listItems(fixture).map(item => item.dataset['challengeId'] ?? '');
  }

  function radios(fixture: ComponentFixture<DrawerHostComponent>): HTMLButtonElement[] {
    return Array.from(
      rootOf(fixture).querySelectorAll<HTMLButtonElement>('[role="radiogroup"] [role="radio"]'),
    );
  }

  function selectedChallengeId(fixture: ComponentFixture<DrawerHostComponent>): string | null {
    const selectedItem = listItems(fixture).find(
      item => item.querySelector('[role="radio"]')?.getAttribute('aria-checked') === 'true',
    );
    return selectedItem?.dataset['challengeId'] ?? null;
  }

  function footerButtons(fixture: ComponentFixture<DrawerHostComponent>): GenericButton[] {
    return fixture.debugElement
      .queryAll(By.css('.drawer-footer generic-button'))
      .map(debugEl => debugEl.componentInstance as GenericButton);
  }

  function footerNativeButtons(
    fixture: ComponentFixture<DrawerHostComponent>,
  ): HTMLButtonElement[] {
    return Array.from(
      rootOf(fixture).querySelectorAll<HTMLButtonElement>('.drawer-footer generic-button button'),
    );
  }

  it('renders drawer title, subtitle, search, type filter, and radio list without usage-count text', async () => {
    const fixture = await createHost();
    const drawer = fixture.debugElement.query(By.directive(GenericDrawer))
      .componentInstance as GenericDrawer;
    const input = fixture.debugElement.query(By.directive(GenericInput))
      .componentInstance as GenericInput;
    const segmented = fixture.debugElement.query(By.directive(GenericSegmented))
      .componentInstance as GenericSegmented;

    expect(drawer.side()).toBe('right');
    expect(drawer.size()).toBe('lg');
    expect(drawer.modal()).toBe(true);
    expect(drawer.title()).toBe('Usar un desafío existente');
    expect(drawer.subtitle()).toBe(
      'Sus reglas ya están definidas: el curso las usa tal como están.',
    );
    expect(drawer.closeLabel()).toBe('Cerrar');
    expect(input.labelHidden()).toBe(true);
    expect(segmented.fullWidth()).toBe(true);
    expect(segmented.label()).toBe('Filtrar por tipo');

    const text = rootOf(fixture).textContent ?? '';
    expect(text).toContain('Buscar desafío');
    expect(text).toContain('Desafíos existentes');
    expect(text).not.toMatch(/Usado en \d+ cursos?/i);

    const radioGroup = rootOf(fixture).querySelector<HTMLElement>('[role="radiogroup"]');
    expect(radioGroup).not.toBeNull();
    const labelId = radioGroup?.getAttribute('aria-labelledby');
    expect(labelId).toBeTruthy();
    expect(rootOf(fixture).querySelector(`#${labelId}`)?.textContent?.trim()).toBe(
      'Desafíos existentes',
    );
    expect(listItems(fixture)).toHaveLength(3);
    expect(radios(fixture)).toHaveLength(3);
  });

  it('filters by title case- and accent-insensitively', async () => {
    const fixture = await createHost();

    typeSearch(fixture, 'arboles');
    expect(listItemIds(fixture)).toEqual(['ch-1']);

    typeSearch(fixture, 'JOIN');
    expect(listItemIds(fixture)).toEqual(['ch-2']);

    typeSearch(fixture, 'MEMORIZACION');
    expect(listItemIds(fixture)).toEqual(['ch-3']);
  });

  it('narrows the list by type filter and combines with search', async () => {
    const fixture = await createHost();
    const [allBtn, theoreticalBtn, practicalBtn] = filterButtons(fixture);

    expect(allBtn.textContent?.trim()).toBe('Todos');
    expect(theoreticalBtn.textContent?.trim()).toBe('Teóricos');
    expect(practicalBtn.textContent?.trim()).toBe('Prácticos');

    practicalBtn.click();
    fixture.detectChanges();
    expect(listItemIds(fixture)).toEqual(['ch-2', 'ch-3']);

    typeSearch(fixture, 'join');
    expect(listItemIds(fixture)).toEqual(['ch-2']);

    theoreticalBtn.click();
    fixture.detectChanges();
    expect(radios(fixture)).toHaveLength(0);
    expect(rootOf(fixture).textContent).toContain('No hay desafíos con ese nombre.');

    typeSearch(fixture, '');
    expect(listItemIds(fixture)).toEqual(['ch-1']);

    allBtn.click();
    fixture.detectChanges();
    expect(listItems(fixture)).toHaveLength(3);
  });

  it('renders type icon, type meta, plain difficulty and XP columns, and accessible radio names', async () => {
    const xpMap: Record<string, number | null> = {
      BASIC: 100,
      MEDIUM: 0,
      ADVANCED: null,
    };
    const fixture = await createHost({ xpFor: difficulty => xpMap[difficulty] ?? null });

    const listItemInstances = fixture.debugElement
      .queryAll(By.directive(GenericListItem))
      .map(de => de.componentInstance as GenericListItem);
    expect(listItemInstances.map(item => item.icon())).toEqual(['quiz', 'edit', 'edit']);
    expect(listItemInstances.map(item => item.title())).toEqual([
      'Árboles binarios de búsqueda',
      'Consultas con JOIN',
      'Recursión y memorización',
    ]);
    expect(listItemInstances.map(item => item.meta())).toEqual(['Teórico', 'Práctico', 'Práctico']);

    const difficultyCells = listItems(fixture).map(item => item.querySelector('.row-difficulty')!);
    expect(difficultyCells.map(cell => cell.textContent?.trim())).toEqual([
      'Fácil',
      'Medio',
      'Difícil',
    ]);
    const xpCells = listItems(fixture).map(item => item.querySelector('.row-xp')!);
    expect(xpCells.map(cell => cell.textContent?.trim())).toEqual(['100 XP', '0 XP', '']);
    // No glyphs in the trailing columns: difficulty and XP are plain text.
    expect(rootOf(fixture).querySelector('.row-trailing generic-icon')).toBeNull();
    expect(rootOf(fixture).querySelector('.row-trailing generic-status-label')).toBeNull();
    expect(
      listItems(fixture).every(
        item => item.querySelector('.row-trailing')?.getAttribute('aria-hidden') === 'true',
      ),
    ).toBe(true);

    expect(radios(fixture).map(radio => radio.getAttribute('aria-label'))).toEqual([
      'Árboles binarios de búsqueda, Teórico, Fácil, 100 XP',
      'Consultas con JOIN, Práctico, Medio, 0 XP',
      'Recursión y memorización, Práctico, Difícil',
    ]);
    expect(rootOf(fixture).textContent).not.toContain('Tuyo');

    // An unknown difficulty still shows a readable label.
    fixture.componentInstance.items.set([
      {
        challengeId: 'ch-custom',
        type: 'THEORETICAL',
        title: 'Desafío especial',
        difficulty: 'CUSTOM',
        authorId: 'author-2',
      },
    ]);
    fixture.detectChanges();
    expect(rootOf(fixture).querySelector('.row-difficulty')?.textContent?.trim()).toBe('CUSTOM');
  });

  it('keeps confirm disabled until a row is picked, updates pending without emitting, then emits and closes on confirm', async () => {
    const fixture = await createHost({ value: null });
    const host = fixture.componentInstance;

    const [, confirmBtn] = footerButtons(fixture);
    expect(confirmBtn.disabled()).toBe(true);

    radios(fixture)[1].click();
    fixture.detectChanges();

    expect(host.onChosen).not.toHaveBeenCalled();
    expect(selectedChallengeId(fixture)).toBe('ch-2');
    expect(listItems(fixture)[1].classList.contains('is-selected')).toBe(true);
    expect(confirmBtn.disabled()).toBe(false);
    expect(host.open()).toBe(true);

    footerNativeButtons(fixture)[1].click();
    fixture.detectChanges();

    expect(host.onChosen).toHaveBeenCalledExactlyOnceWith('ch-2');
    expect(host.open()).toBe(false);
  });

  it('closes without emitting on cancel, close button, and Escape', async () => {
    const fixture = await createHost({ value: 'ch-1' });
    const host = fixture.componentInstance;

    radios(fixture)[2].click();
    fixture.detectChanges();

    footerNativeButtons(fixture)[0].click();
    fixture.detectChanges();
    expect(host.open()).toBe(false);
    expect(host.onChosen).not.toHaveBeenCalled();

    host.open.set(true);
    fixture.detectChanges();
    rootOf(fixture)
      .querySelector<HTMLButtonElement>(
        'generic-drawer .tpi-drawer-head button[aria-label="Cerrar"]',
      )!
      .click();
    fixture.detectChanges();
    expect(host.open()).toBe(false);
    expect(host.onChosen).not.toHaveBeenCalled();

    host.open.set(true);
    fixture.detectChanges();
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    fixture.detectChanges();
    expect(host.open()).toBe(false);
    expect(host.onChosen).not.toHaveBeenCalled();
  });

  it('resets pending to value(), clears query, and sets filter to ALL each time it opens', async () => {
    const fixture = await createHost({ open: false, value: 'ch-1' });
    const host = fixture.componentInstance;

    host.open.set(true);
    fixture.detectChanges();
    expect(selectedChallengeId(fixture)).toBe('ch-1');
    expect(searchInput(fixture).value).toBe('');

    typeSearch(fixture, 'join');
    filterButtons(fixture)[2].click();
    fixture.detectChanges();
    radios(fixture)[0].click();
    fixture.detectChanges();
    expect(selectedChallengeId(fixture)).toBe('ch-2');

    // Cancel discards pending, query, and filter.
    footerNativeButtons(fixture)[0].click();
    fixture.detectChanges();

    host.value.set('ch-3');
    host.open.set(true);
    fixture.detectChanges();

    expect(searchInput(fixture).value).toBe('');
    expect(filterButtons(fixture)[0].getAttribute('aria-pressed')).toBe('true');
    expect(listItemIds(fixture)).toEqual(['ch-1', 'ch-2', 'ch-3']);
    expect(selectedChallengeId(fixture)).toBe('ch-3');
  });

  it('renders loading, error (+retry), empty, and no-results states', async () => {
    const fixture = await createHost({ status: 'loading', items: [] });
    const host = fixture.componentInstance;

    const spinner = fixture.debugElement.query(By.directive(GenericSpinner));
    expect(spinner).not.toBeNull();
    expect((spinner.componentInstance as GenericSpinner).label()).toBe('Cargando tus desafíos…');
    expect(rootOf(fixture).textContent).toContain('Cargando tus desafíos…');
    expect(
      (
        fixture.debugElement.query(By.directive(GenericInput)).componentInstance as GenericInput
      ).disabled(),
    ).toBe(true);
    expect(
      (
        fixture.debugElement.query(By.directive(GenericSegmented))
          .componentInstance as GenericSegmented
      ).disabled(),
    ).toBe(true);

    host.status.set('error');
    fixture.detectChanges();
    const callout = fixture.debugElement.query(By.directive(GenericCallout));
    expect(callout).not.toBeNull();
    expect((callout.componentInstance as GenericCallout).tone()).toBe('danger');
    expect((callout.nativeElement as HTMLElement).textContent).toContain(
      'No pudimos traer tus desafíos. Probá de nuevo.',
    );
    const retryButton = (callout.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      'generic-button button',
    )!;
    expect(retryButton.textContent?.trim()).toBe('Reintentar');
    retryButton.click();
    expect(host.onRetry).toHaveBeenCalledOnce();

    host.status.set('empty');
    fixture.detectChanges();
    const emptyState = fixture.debugElement.query(By.directive(GenericEmptyState));
    expect(emptyState).not.toBeNull();
    expect((emptyState.nativeElement as HTMLElement).textContent).toContain(
      'Todavía no tenés desafíos para reutilizar.',
    );

    host.items.set(SAMPLE_ITEMS);
    host.status.set('ready');
    fixture.detectChanges();
    typeSearch(fixture, 'inexistente');
    expect(rootOf(fixture).querySelector('[role="radiogroup"]')).toBeNull();
    expect(rootOf(fixture).textContent).toContain('No hay desafíos con ese nombre.');
  });

  function buildPool(count: number): ChallengePoolItem[] {
    return Array.from({ length: count }, (_, index) => {
      const number = index + 1;
      const padded = String(number).padStart(2, '0');
      return {
        challengeId: `ch-${number}`,
        type: index < Math.ceil(count / 2) ? 'THEORETICAL' : 'PRACTICAL',
        title: `Desafío ${padded}`,
        difficulty: 'MEDIUM',
        authorId: 'author-1',
      };
    });
  }

  function pagerOf(fixture: ComponentFixture<DrawerHostComponent>): GenericPagination | null {
    const debugEl = fixture.debugElement.query(By.directive(GenericPagination));
    return debugEl ? (debugEl.componentInstance as GenericPagination) : null;
  }

  function clickPageButton(
    fixture: ComponentFixture<DrawerHostComponent>,
    pageNumber: number,
  ): void {
    const button = rootOf(fixture).querySelector<HTMLButtonElement>(
      `generic-pagination button[aria-label="Página ${pageNumber}"]`,
    )!;
    button.click();
    fixture.detectChanges();
  }

  it('paginates 20 items into 3 pages of 8, 8, and 4 with translated labels and page-size options [8, 16, 32]', async () => {
    const fixture = await createHost({ items: buildPool(20) });

    const pagerRow = rootOf(fixture).querySelector('.drawer-body .pager-row');
    expect(pagerRow).not.toBeNull();
    const listEl = rootOf(fixture).querySelector('.drawer-body [role="radiogroup"]');
    expect(listEl?.nextElementSibling).toBe(pagerRow);

    const pager = pagerOf(fixture)!;
    expect(pager).not.toBeNull();
    expect(pager.pageSize()).toBe(8);
    expect(pager.pageSizeOptions()).toEqual([8, 16, 32]);
    expect(pager.total()).toBe(20);
    expect(pager.pages()).toBe(3);
    expect(pager.current()).toBe(0);

    const pagerText = pagerRow!.textContent ?? '';
    expect(pagerText).toContain('Mostrando');
    expect(pagerText).toContain('1–8');
    expect(pagerText).toContain('de');
    expect(pagerText).toContain('20');
    expect(pagerText).toContain('desafíos');
    const navAriaLabel = rootOf(fixture)
      .querySelector('generic-pagination nav')
      ?.getAttribute('aria-label');
    expect(navAriaLabel).toBe('Paginación de desafíos');
    expect(navAriaLabel?.match(/desafíos/gi)).toHaveLength(1);

    expect(listItemIds(fixture)).toEqual([
      'ch-1',
      'ch-2',
      'ch-3',
      'ch-4',
      'ch-5',
      'ch-6',
      'ch-7',
      'ch-8',
    ]);

    clickPageButton(fixture, 2);
    expect(pager.current()).toBe(1);
    expect(listItemIds(fixture)).toEqual([
      'ch-9',
      'ch-10',
      'ch-11',
      'ch-12',
      'ch-13',
      'ch-14',
      'ch-15',
      'ch-16',
    ]);

    clickPageButton(fixture, 3);
    expect(pager.current()).toBe(2);
    expect(listItemIds(fixture)).toEqual(['ch-17', 'ch-18', 'ch-19', 'ch-20']);
  });

  it('supports changing page size and resets to page 1', async () => {
    const fixture = await createHost({ items: buildPool(20) });

    clickPageButton(fixture, 2);
    expect(pagerOf(fixture)!.current()).toBe(1);

    pagerOf(fixture)!.pickPageSize('16');
    fixture.detectChanges();

    expect(pagerOf(fixture)!.pageSize()).toBe(16);
    expect(pagerOf(fixture)!.current()).toBe(0);
    expect(pagerOf(fixture)!.pages()).toBe(2);
    expect(listItems(fixture)).toHaveLength(16);

    clickPageButton(fixture, 2);
    expect(listItemIds(fixture)).toEqual(['ch-17', 'ch-18', 'ch-19', 'ch-20']);

    pagerOf(fixture)!.pickPageSize('32');
    fixture.detectChanges();
    expect(pagerOf(fixture)).not.toBeNull();
    expect(listItems(fixture)).toHaveLength(20);
  });

  it('resets to page 1 when the search query or type filter changes', async () => {
    const fixture = await createHost({ items: buildPool(20) });

    clickPageButton(fixture, 2);
    expect(pagerOf(fixture)!.current()).toBe(1);

    typeSearch(fixture, 'Desafío 1');
    expect(pagerOf(fixture)!.current()).toBe(0);
    expect(pagerOf(fixture)!.total()).toBe(10);
    expect(listItemIds(fixture)).toEqual([
      'ch-10',
      'ch-11',
      'ch-12',
      'ch-13',
      'ch-14',
      'ch-15',
      'ch-16',
      'ch-17',
    ]);

    clickPageButton(fixture, 2);
    expect(listItemIds(fixture)).toEqual(['ch-18', 'ch-19']);

    typeSearch(fixture, '');
    expect(pagerOf(fixture)!.current()).toBe(0);
    expect(listItemIds(fixture)).toEqual([
      'ch-1',
      'ch-2',
      'ch-3',
      'ch-4',
      'ch-5',
      'ch-6',
      'ch-7',
      'ch-8',
    ]);

    clickPageButton(fixture, 3);
    expect(pagerOf(fixture)!.current()).toBe(2);

    const [allBtn, theoreticalBtn, practicalBtn] = filterButtons(fixture);
    theoreticalBtn.click();
    fixture.detectChanges();
    expect(pagerOf(fixture)!.current()).toBe(0);
    expect(pagerOf(fixture)!.total()).toBe(10);
    expect(listItemIds(fixture)).toEqual([
      'ch-1',
      'ch-2',
      'ch-3',
      'ch-4',
      'ch-5',
      'ch-6',
      'ch-7',
      'ch-8',
    ]);

    clickPageButton(fixture, 2);
    expect(listItemIds(fixture)).toEqual(['ch-9', 'ch-10']);

    practicalBtn.click();
    fixture.detectChanges();
    expect(pagerOf(fixture)!.current()).toBe(0);
    expect(listItemIds(fixture)).toEqual([
      'ch-11',
      'ch-12',
      'ch-13',
      'ch-14',
      'ch-15',
      'ch-16',
      'ch-17',
      'ch-18',
    ]);

    clickPageButton(fixture, 2);
    allBtn.click();
    fixture.detectChanges();
    expect(pagerOf(fixture)!.current()).toBe(0);
  });

  it('keeps pending selection across page changes and still confirms it', async () => {
    const fixture = await createHost({ items: buildPool(20), value: null });
    const host = fixture.componentInstance;

    const [, confirmBtn] = footerButtons(fixture);
    expect(confirmBtn.disabled()).toBe(true);

    radios(fixture)[2].click();
    fixture.detectChanges();
    expect(confirmBtn.disabled()).toBe(false);

    clickPageButton(fixture, 2);
    expect(selectedChallengeId(fixture)).toBeNull();
    expect(confirmBtn.disabled()).toBe(false);

    clickPageButton(fixture, 1);
    expect(selectedChallengeId(fixture)).toBe('ch-3');

    clickPageButton(fixture, 3);
    expect(confirmBtn.disabled()).toBe(false);
    footerNativeButtons(fixture)[1].click();
    fixture.detectChanges();

    expect(host.onChosen).toHaveBeenCalledExactlyOnceWith('ch-3');
    expect(host.open()).toBe(false);
  });

  it('opens on the page containing the already-chosen value and resets when reopened without one', async () => {
    const fixture = await createHost({ open: false, items: buildPool(20), value: 'ch-18' });
    const host = fixture.componentInstance;

    host.open.set(true);
    fixture.detectChanges();

    expect(pagerOf(fixture)!.current()).toBe(2);
    expect(listItemIds(fixture)).toEqual(['ch-17', 'ch-18', 'ch-19', 'ch-20']);
    expect(selectedChallengeId(fixture)).toBe('ch-18');

    // Searching while opened on a deep page still resets to page 1.
    typeSearch(fixture, 'Desafío 1');
    expect(pagerOf(fixture)!.current()).toBe(0);

    footerNativeButtons(fixture)[0].click();
    fixture.detectChanges();

    host.value.set('ch-10');
    host.open.set(true);
    fixture.detectChanges();
    expect(pagerOf(fixture)!.current()).toBe(1);
    expect(selectedChallengeId(fixture)).toBe('ch-10');

    footerNativeButtons(fixture)[0].click();
    fixture.detectChanges();

    host.value.set(null);
    host.open.set(true);
    fixture.detectChanges();
    expect(pagerOf(fixture)!.current()).toBe(0);
    expect(selectedChallengeId(fixture)).toBeNull();
  });

  it('keeps arrow-key radio navigation scoped to the visible page', async () => {
    const fixture = await createHost({ items: buildPool(20) });
    const hostEl = rootOf(fixture);
    document.body.appendChild(hostEl);
    try {
      const page1Radios = radios(fixture);
      expect(page1Radios).toHaveLength(8);

      page1Radios[7].focus();
      page1Radios[7].dispatchEvent(
        new KeyboardEvent('keydown', { key: 'ArrowDown', bubbles: true }),
      );
      fixture.detectChanges();

      expect(selectedChallengeId(fixture)).toBe('ch-1');
      expect(document.activeElement).toBe(radios(fixture)[0]);
      expect(pagerOf(fixture)!.current()).toBe(0);

      radios(fixture)[0].dispatchEvent(
        new KeyboardEvent('keydown', { key: 'ArrowUp', bubbles: true }),
      );
      fixture.detectChanges();

      expect(selectedChallengeId(fixture)).toBe('ch-8');
      expect(document.activeElement).toBe(radios(fixture)[7]);
      expect(pagerOf(fixture)!.current()).toBe(0);
    } finally {
      hostEl.remove();
    }
  });

  it('hides the pager in loading, error, empty, single-page, and no-results states', async () => {
    const fixture = await createHost({ status: 'loading', items: buildPool(20) });
    const host = fixture.componentInstance;
    expect(pagerOf(fixture)).toBeNull();

    host.status.set('error');
    fixture.detectChanges();
    expect(pagerOf(fixture)).toBeNull();

    host.status.set('empty');
    host.items.set([]);
    fixture.detectChanges();
    expect(pagerOf(fixture)).toBeNull();

    host.status.set('ready');
    host.items.set(buildPool(8));
    fixture.detectChanges();
    expect(pagerOf(fixture)).toBeNull();

    host.items.set(buildPool(20));
    fixture.detectChanges();
    expect(pagerOf(fixture)).not.toBeNull();

    typeSearch(fixture, 'inexistente');
    expect(pagerOf(fixture)).toBeNull();

    typeSearch(fixture, '');
    expect(pagerOf(fixture)).not.toBeNull();
  });

  it('announces page changes politely via AnnouncePaginationDirective', async () => {
    vi.useFakeTimers();
    try {
      const announce = vi.fn().mockResolvedValue(undefined);
      await TestBed.configureTestingModule({
        imports: [DrawerHostComponent],
        providers: [provideSpanishI18n(), { provide: LiveAnnouncer, useValue: { announce } }],
      }).compileComponents();

      const fixture = TestBed.createComponent(DrawerHostComponent);
      fixture.componentInstance.items.set(buildPool(20));
      fixture.componentInstance.open.set(true);
      fixture.detectChanges();

      await vi.advanceTimersByTimeAsync(300);
      expect(announce).not.toHaveBeenCalled();

      clickPageButton(fixture, 2);
      await vi.advanceTimersByTimeAsync(300);
      expect(announce).toHaveBeenCalledExactlyOnceWith('Mostrando 9–16 de 20 desafíos', 'polite');
    } finally {
      vi.useRealTimers();
    }
  });
});
