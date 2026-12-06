import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { TheoryItemSummary } from '../../data-access/theory-bank.models';
import { BankRowAction } from '../theory-bank-table/theory-bank-table.component';
import { TheoryBankCardsComponent } from './theory-bank-cards.component';

const item = (overrides: Partial<TheoryItemSummary> = {}): TheoryItemSummary => ({
  itemId: 7,
  itemVersionId: 12,
  versionNumber: 2,
  statement: '¿Capital de Francia?',
  type: 'MULTIPLE_CHOICE',
  authorId: 'dev-professor-1',
  totalVersions: 2,
  createdAt: '2026-09-24T15:30:00Z',
  usedInContents: 2,
  categories: [{ id: 3, name: 'Geografía' }],
  ...overrides,
});

describe('TheoryBankCardsComponent', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
  });

  const render = (items: TheoryItemSummary[]): ComponentFixture<TheoryBankCardsComponent> => {
    const fixture = TestBed.createComponent(TheoryBankCardsComponent);
    fixture.componentRef.setInput('items', items);
    fixture.componentRef.setInput('actions', [
      { id: 'view', label: 'Ver' },
      { id: 'duplicate', label: 'Duplicar', hidden: true },
      { id: 'discard', label: 'Dar de baja', danger: true },
    ]);
    fixture.detectChanges();
    return fixture;
  };

  it('shows one card per question, as a list, with the same data as the table', () => {
    const fixture = render([item(), item({ itemId: 8, usedInContents: 0, categories: [] })]);
    const host = fixture.nativeElement as HTMLElement;
    const cards = host.querySelectorAll('ul > li');

    expect(cards.length).toBe(2);
    expect(cards[0].textContent).toContain('¿Capital de Francia?');
    expect(cards[0].textContent).toContain('Opción múltiple');
    expect(cards[0].textContent).toContain('Geografía');
    expect(cards[0].textContent).toContain('Usada en 2 cuestionarios');
    expect(cards[1].textContent).toContain('Sin usar');
    expect(cards[1].textContent).toContain('Sin categoría');
  });

  it('opens the question from the title of its card', () => {
    const question = item();
    const fixture = render([question]);
    let opened: TheoryItemSummary | undefined;
    fixture.componentInstance.open.subscribe(value => (opened = value));

    (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('.card-open')?.click();

    expect(opened).toBe(question);
  });

  it('offers the visible actions in the menu of each card and forwards them with the question', () => {
    const question = item();
    const fixture = render([question]);
    let chosen: BankRowAction | undefined;
    fixture.componentInstance.action.subscribe(value => (chosen = value));

    expect(fixture.componentInstance.menuItems().map(entry => entry.id)).toEqual([
      'view',
      'discard',
    ]);
    fixture.componentInstance.onAction({ id: 'discard', label: 'Dar de baja' }, question);

    expect(chosen).toEqual({ id: 'discard', item: question });
  });

  it('marks the selected question', () => {
    const fixture = render([item(), item({ itemId: 8 })]);
    fixture.componentRef.setInput('selectedId', 8);
    fixture.detectChanges();

    const marked = (fixture.nativeElement as HTMLElement).querySelectorAll('li.is-marked');
    expect(marked.length).toBe(1);
  });
});
