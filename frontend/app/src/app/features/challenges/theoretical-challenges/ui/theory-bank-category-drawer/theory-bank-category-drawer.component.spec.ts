import { By } from '@angular/platform-browser';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';

import { GenericComboboxOption, GenericDrawer, GenericSearchField } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';

import { BulkCategoryMode } from '../../data-access/bank-bulk-actions';

import { TheoryBankCategoryDrawerComponent } from './theory-bank-category-drawer.component';

describe('TheoryBankCategoryDrawerComponent', () => {
  let fixture: ComponentFixture<TheoryBankCategoryDrawerComponent>;

  const options: GenericComboboxOption[] = [
    { value: '5', label: 'Java' },
    { value: '6', label: 'Java › Teoría', badge: '2' },
    { value: '7', label: 'Programación' },
  ];

  const render = async (
    inputs: { mode?: BulkCategoryMode; count?: number; open?: boolean } = {},
  ): Promise<HTMLElement> => {
    fixture = TestBed.createComponent(TheoryBankCategoryDrawerComponent);
    fixture.componentRef.setInput('mode', inputs.mode ?? 'add');
    fixture.componentRef.setInput('count', inputs.count ?? 3);
    fixture.componentRef.setInput('options', options);
    fixture.componentRef.setInput('open', inputs.open ?? true);
    fixture.detectChanges();
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  };

  const drawer = (): GenericDrawer =>
    fixture.debugElement.query(By.directive(GenericDrawer)).componentInstance as GenericDrawer;
  const rows = (host: HTMLElement): HTMLElement[] =>
    Array.from(host.querySelectorAll<HTMLElement>('[role="radio"]'));
  const labels = (host: HTMLElement): string[] =>
    rows(host).map(row => row.textContent?.replace(/\s+/g, ' ').trim() ?? '');
  const button = (host: HTMLElement, text: string): HTMLButtonElement | undefined =>
    Array.from(host.querySelectorAll<HTMLButtonElement>('button')).find(candidate =>
      candidate.textContent?.trim().startsWith(text),
    );
  const search = (text: string): void => {
    const field = fixture.debugElement.query(By.directive(GenericSearchField));
    (field.componentInstance as GenericSearchField).value.set(text);
    fixture.detectChanges();
  };
  const choose = (host: HTMLElement, label: string): void => {
    rows(host)
      .find(row => row.textContent?.includes(label))
      ?.click();
    fixture.detectChanges();
  };

  beforeEach(() => TestBed.configureTestingModule({ providers: [provideSpanishI18n()] }));

  it('is a modal drawer on the right, named after what it does with how many questions', async () => {
    const host = await render({ mode: 'add', count: 3 });
    expect(drawer().side()).toBe('right');
    expect(drawer().size()).toBe('md');
    expect(drawer().modal()).toBe(true);
    expect(drawer().title()).toBe('Agregar a categoría');
    expect(host.textContent).toContain('3 seleccionadas');

    fixture.componentRef.setInput('mode', 'remove');
    fixture.componentRef.setInput('count', 1);
    fixture.detectChanges();
    expect(drawer().title()).toBe('Quitar de categoría');
    expect(host.textContent).toContain('1 seleccionada');
  });

  it('shows every category in a visible radio list, a subcategory saying its parent', async () => {
    const host = await render();

    expect(host.querySelector('[genericRadioList], [role="radiogroup"]')).not.toBeNull();
    expect(labels(host)).toEqual([
      expect.stringContaining('Java'),
      expect.stringContaining('Java › Teoría'),
      expect.stringContaining('Programación'),
    ]);
  });

  it('says how many of the selected questions have a category when the option carries a count', async () => {
    const host = await render({ mode: 'remove' });

    expect(labels(host)[1]).toContain('La tienen 2');
    expect(labels(host)[0]).not.toContain('La tienen');
  });

  it('filters the list while typing, ignoring case and accents', async () => {
    const host = await render();

    search('PROGRAMACION');
    expect(labels(host)).toEqual([expect.stringContaining('Programación')]);

    search('teo');
    expect(labels(host)).toEqual([expect.stringContaining('Java › Teoría')]);
  });

  it('says so when no category matches the search', async () => {
    const host = await render();

    search('zzz');

    expect(rows(host)).toHaveLength(0);
    expect(host.textContent).toContain('Ninguna categoría coincide');
  });

  it('puts the focus on the search field when it opens', async () => {
    const host = await render();
    await fixture.whenStable();

    expect(host.querySelector('generic-search-field')?.contains(document.activeElement)).toBe(true);
  });

  it('cannot confirm until a category is chosen, and names the button after the action', async () => {
    const host = await render({ mode: 'add' });
    expect(button(host, 'Agregar')?.disabled).toBe(true);

    choose(host, 'Java › Teoría');
    expect(button(host, 'Agregar')?.disabled).toBe(false);
    expect(
      rows(host)
        .find(row => row.textContent?.includes('Java › Teoría'))
        ?.getAttribute('aria-checked'),
    ).toBe('true');

    fixture.componentRef.setInput('mode', 'remove');
    fixture.detectChanges();
    expect(button(host, 'Quitar')).toBeDefined();
  });

  it('hands the chosen category and the mode to the bar and closes', async () => {
    const host = await render({ mode: 'remove' });
    const confirmed: number[] = [];
    fixture.componentInstance.confirmed.subscribe(id => confirmed.push(id));
    choose(host, 'Java › Teoría');

    button(host, 'Quitar')?.click();
    fixture.detectChanges();

    expect(confirmed).toEqual([6]);
    expect(fixture.componentInstance.open()).toBe(false);
  });

  it('closes with «Cancelar» without handing anything', async () => {
    const host = await render();
    const confirmed: number[] = [];
    fixture.componentInstance.confirmed.subscribe(id => confirmed.push(id));
    choose(host, 'Java');

    button(host, 'Cancelar')?.click();
    fixture.detectChanges();

    expect(confirmed).toEqual([]);
    expect(fixture.componentInstance.open()).toBe(false);
  });

  it('does not submit anything when Enter is pressed in the search field', async () => {
    const host = await render();
    const confirmed: number[] = [];
    fixture.componentInstance.confirmed.subscribe(id => confirmed.push(id));
    choose(host, 'Java');

    host
      .querySelector('generic-search-field input')
      ?.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    fixture.detectChanges();

    expect(confirmed).toEqual([]);
    expect(fixture.componentInstance.open()).toBe(true);
  });

  it('forgets the choice and the search when it opens again', async () => {
    const host = await render();
    search('java');
    choose(host, 'Java › Teoría');

    fixture.componentRef.setInput('open', false);
    fixture.detectChanges();
    fixture.componentRef.setInput('open', true);
    fixture.detectChanges();
    await fixture.whenStable();

    expect(button(host, 'Agregar')?.disabled).toBe(true);
    expect(rows(host)).toHaveLength(3);
    expect(rows(host).every(row => row.getAttribute('aria-checked') !== 'true')).toBe(true);
    expect(
      (
        fixture.debugElement.query(By.directive(GenericSearchField))
          .componentInstance as GenericSearchField
      ).value(),
    ).toBe('');
  });
});
