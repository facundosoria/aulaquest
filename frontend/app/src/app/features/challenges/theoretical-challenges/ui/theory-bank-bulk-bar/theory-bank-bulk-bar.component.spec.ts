import { By } from '@angular/platform-browser';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import {
  GenericButton,
  GenericComboboxOption,
  GenericDropdown,
  GenericMenuItem,
} from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { TheoryBankCategoryDrawerComponent } from '../theory-bank-category-drawer/theory-bank-category-drawer.component';

import {
  BulkCap,
  BulkProgress,
  TheoryBankBulkBarComponent,
} from './theory-bank-bulk-bar.component';

describe('TheoryBankBulkBarComponent', () => {
  let fixture: ComponentFixture<TheoryBankBulkBarComponent>;

  const render = (
    inputs: {
      count?: number;
      matching?: number;
      filtered?: boolean;
      busy?: boolean;
      progress?: BulkProgress | null;
      capped?: BulkCap | null;
      withCategories?: boolean;
      removable?: GenericComboboxOption[];
    } = {},
  ): HTMLElement => {
    fixture = TestBed.createComponent(TheoryBankBulkBarComponent);
    fixture.componentRef.setInput('count', inputs.count ?? 2);
    fixture.componentRef.setInput('matching', inputs.matching ?? 0);
    fixture.componentRef.setInput('filtered', inputs.filtered ?? false);
    fixture.componentRef.setInput('busy', inputs.busy ?? false);
    fixture.componentRef.setInput('progress', inputs.progress ?? null);
    fixture.componentRef.setInput('capped', inputs.capped ?? null);
    fixture.componentRef.setInput(
      'categories',
      inputs.withCategories === false
        ? []
        : [
            { value: '5', label: 'Java' },
            { value: '6', label: 'Java › Teoría' },
          ],
    );
    fixture.componentRef.setInput(
      'removable',
      inputs.removable ?? [{ value: '5', label: 'Java', badge: '2' }],
    );
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  const button = (host: HTMLElement, text: string): HTMLButtonElement | undefined =>
    Array.from(host.querySelectorAll<HTMLButtonElement>('button')).find(candidate =>
      candidate.textContent?.includes(text),
    );

  const dropdown = (): GenericDropdown =>
    fixture.debugElement.query(By.directive(GenericDropdown)).componentInstance as GenericDropdown;
  const menuEntry = (label: string): GenericMenuItem => {
    const entry = dropdown()
      .items()
      .find(item => item.label === label);
    if (!entry) throw new Error(`no menu entry «${label}»`);
    return entry;
  };
  const drawer = (): TheoryBankCategoryDrawerComponent =>
    fixture.debugElement.query(By.directive(TheoryBankCategoryDrawerComponent))
      .componentInstance as TheoryBankCategoryDrawerComponent;
  /** Picks an entry of the menu, as the kit does when it is chosen. */
  const choose = (label: string): void => {
    dropdown().pick(menuEntry(label));
    fixture.detectChanges();
  };

  beforeEach(() => TestBed.configureTestingModule({ providers: [provideSpanishI18n()] }));

  it('is a labelled region that says how many questions are selected', () => {
    const host = render({ count: 3 });
    const region = host.querySelector('[role="region"]');

    expect(region?.getAttribute('aria-label')).toBe('Acciones sobre las preguntas seleccionadas');
    expect(host.textContent).toContain('3 seleccionadas');
    fixture.componentRef.setInput('count', 1);
    fixture.detectChanges();
    expect(host.textContent).toContain('1 seleccionada');
    expect(host.textContent).not.toContain('1 seleccionadas');
  });

  it('clears the selection', () => {
    const host = render();
    let cleared = 0;
    fixture.componentInstance.clear.subscribe(() => cleared++);

    button(host, 'Limpiar selección')?.click();

    expect(cleared).toBe(1);
  });

  it('offers the rest of the filter only when the list finds more than what is selected', () => {
    const host = render({ count: 2, matching: 2, filtered: true });
    expect(button(host, 'Seleccionar las')).toBeUndefined();

    fixture.componentRef.setInput('matching', 14);
    fixture.detectChanges();
    expect(button(host, 'Seleccionar las 14 que coinciden con el filtro')).toBeDefined();

    fixture.componentRef.setInput('filtered', false);
    fixture.detectChanges();
    expect(button(host, 'Seleccionar las 14 del banco')).toBeDefined();
  });

  it('draws «Seleccionar las N…» as a small transparent button on the same line', () => {
    const host = render({ matching: 14, filtered: true });
    const select = fixture.debugElement
      .queryAll(By.directive(GenericButton))
      .find(debug => (debug.nativeElement as HTMLElement).textContent?.includes('Seleccionar las'));
    const link = select?.componentInstance as GenericButton | undefined;

    expect(link?.variant()).toBe('ghost');
    expect(link?.size()).toBe('sm');
    expect(host.querySelectorAll('.line')).toHaveLength(0);
    expect(host.querySelector('.bar')?.children.length).toBeGreaterThan(0);
  });

  it('asks the page to take every question of the filter', () => {
    const host = render({ matching: 14, filtered: true });
    let asked = 0;
    fixture.componentInstance.selectMatching.subscribe(() => asked++);

    button(host, 'Seleccionar las 14')?.click();

    expect(asked).toBe(1);
  });

  it('says when the selection was cut to the most a bulk action takes', () => {
    const host = render({ capped: { max: 200, total: 340 } });
    const notice = host.querySelector('.cap');

    expect(notice?.textContent).toContain('Se seleccionaron las primeras 200 de 340');
    expect(notice?.getAttribute('role')).toBe('status');
  });

  it('puts every action in one «Acciones» menu with a name of its own', () => {
    const host = render();

    expect(host.querySelectorAll('generic-dropdown')).toHaveLength(1);
    expect(button(host, 'Acciones')).toBeDefined();
    expect(dropdown().label()).toBe('Acciones');
    expect(dropdown().menuLabel()).toBe('Acciones sobre las preguntas seleccionadas');
    expect(
      dropdown()
        .items()
        .map(item => item.label),
    ).toEqual(['Agregar a categoría', 'Quitar de categoría', 'Borrar']);
    // None of them is drawn as a loose button in the bar any more.
    expect(button(host, 'Agregar a categoría')).toBeUndefined();
    expect(button(host, 'Borrar')).toBeUndefined();
  });

  it('keeps the category entries flat: the category is asked for in a drawer', () => {
    render();

    expect(menuEntry('Agregar a categoría').children).toBeUndefined();
    expect(menuEntry('Quitar de categoría').children).toBeUndefined();
  });

  it('opens the drawer to add with every category of the course', () => {
    render({ count: 3 });

    choose('Agregar a categoría');

    expect(drawer().open()).toBe(true);
    expect(drawer().mode()).toBe('add');
    expect(drawer().count()).toBe(3);
    expect(drawer().options()).toEqual([
      { value: '5', label: 'Java' },
      { value: '6', label: 'Java › Teoría' },
    ]);
  });

  it('opens the drawer to remove with only the categories the selection has', () => {
    render();

    choose('Quitar de categoría');

    expect(drawer().open()).toBe(true);
    expect(drawer().mode()).toBe('remove');
    expect(drawer().options()).toEqual([{ value: '5', label: 'Java', badge: '2' }]);
  });

  it('cannot remove when no selected question has a category', () => {
    render({ removable: [] });

    expect(menuEntry('Quitar de categoría').disabled).toBe(true);
    expect(menuEntry('Agregar a categoría').disabled).toBeFalsy();
  });

  it('adds to or removes from the category confirmed in the drawer, and closes it', () => {
    render();
    const added: number[] = [];
    const removed: number[] = [];
    fixture.componentInstance.addToCategory.subscribe(id => added.push(id));
    fixture.componentInstance.removeFromCategory.subscribe(id => removed.push(id));

    choose('Agregar a categoría');
    drawer().confirmed.emit(6);
    drawer().open.set(false);
    fixture.detectChanges();
    choose('Quitar de categoría');
    drawer().confirmed.emit(5);
    drawer().open.set(false);
    fixture.detectChanges();

    expect(added).toEqual([6]);
    expect(removed).toEqual([5]);
    expect(drawer().open()).toBe(false);
  });

  it('gives the focus back to «Acciones» when the drawer closes', async () => {
    const host = render();
    choose('Agregar a categoría');

    drawer().open.set(false);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(document.activeElement).toBe(button(host, 'Acciones'));
  });

  it('deletes from the menu, with «Borrar» marked as the dangerous one', () => {
    render();
    let removed = 0;
    fixture.componentInstance.remove.subscribe(() => removed++);

    expect(menuEntry('Borrar').danger).toBe(true);
    dropdown().pick(menuEntry('Borrar'));

    expect(removed).toBe(1);
  });

  it('has no category entries without categories, but can still delete', () => {
    render({ withCategories: false });
    let removed = 0;
    fixture.componentInstance.remove.subscribe(() => removed++);

    expect(
      dropdown()
        .items()
        .map(item => item.label),
    ).toEqual(['Borrar']);
    dropdown().pick(menuEntry('Borrar'));

    expect(removed).toBe(1);
  });

  it('is disabled while an action runs and says how far it got on the same line', () => {
    const host = render({ busy: true, progress: { done: 3, total: 12 } });

    expect(button(host, 'Limpiar selección')?.disabled).toBe(true);
    expect(dropdown().disabled()).toBe(true);
    const status = host.querySelector('.progress');
    expect(status?.getAttribute('role')).toBe('status');
    expect(status?.textContent?.trim()).toBe('3 de 12');
  });

  it('keeps the progress region in place so the change is announced', () => {
    const host = render();

    expect(host.querySelector('.progress')?.textContent?.trim()).toBe('');
  });
});
