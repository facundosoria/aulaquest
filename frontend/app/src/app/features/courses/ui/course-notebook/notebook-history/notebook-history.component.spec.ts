import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { describe, expect, it } from 'vitest';

import { GenericDropdown, GenericMenuItem } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { NotebookConversation } from '../../../data-access/notebook.models';
import {
  NotebookHistoryComponent,
  NotebookHistoryRequest,
  groupConversations,
  pinnedConversations,
} from './notebook-history.component';

const NOW = new Date(2026, 10, 16, 15, 0);

function conversation(
  id: string,
  title: string,
  daysAgo: number,
  pinnedDaysAgo?: number,
): NotebookConversation {
  const ago = (days: number): string =>
    new Date(NOW.getTime() - days * 24 * 60 * 60 * 1000).toISOString();
  return {
    id,
    title,
    createdAt: ago(daysAgo),
    updatedAt: ago(daysAgo),
    ...(pinnedDaysAgo === undefined ? {} : { pinnedAt: ago(pinnedDaysAgo) }),
  };
}

describe('groupConversations', () => {
  const list = [
    conversation('old', 'Dudas de patrones', 20),
    conversation('today', 'Repaso para el parcial', 0),
    conversation('week', 'TP 3 · Signals', 3),
    conversation('today-2', 'Exámen final', 0.1),
  ];

  it('groups by when they were last used, most recent first, leaving empty periods out', () => {
    const groups = groupConversations(list, '', NOW);
    expect(groups.map(group => [group.period, group.items.map(item => item.id)])).toEqual([
      ['today', ['today', 'today-2']],
      ['week', ['week']],
      ['older', ['old']],
    ]);
    expect(groupConversations([list[0]], '', NOW).map(group => group.period)).toEqual(['older']);
  });

  it('finds by title ignoring case and accents', () => {
    const groups = groupConversations(list, '  EXAMEN ', NOW);
    expect(groups.flatMap(group => group.items.map(item => item.id))).toEqual(['today-2']);
    expect(groupConversations(list, 'nada', NOW)).toEqual([]);
  });

  it('leaves the pinned ones out of the periods, so none shows twice', () => {
    const withPinned = [...list, conversation('pinned', 'Parcial 1', 0, 2)];
    const ids = groupConversations(withPinned, '', NOW).flatMap(group =>
      group.items.map(item => item.id),
    );
    expect(ids).not.toContain('pinned');
  });
});

describe('pinnedConversations', () => {
  it('lists the pinned ones, the last one pinned first, and the search filters them too', () => {
    const list = [
      conversation('a', 'Recursión', 0, 5),
      conversation('b', 'Pilas y colas', 10, 1),
      conversation('c', 'Sin fijar', 0),
      { ...conversation('d', 'Viejo back', 0), pinnedAt: null },
    ];
    expect(pinnedConversations(list, '').map(item => item.id)).toEqual(['b', 'a']);
    expect(pinnedConversations(list, 'recursion').map(item => item.id)).toEqual(['a']);
  });
});

describe('NotebookHistoryComponent', () => {
  let fixture: ComponentFixture<NotebookHistoryComponent>;
  const text = (): string => (fixture.nativeElement as HTMLElement).textContent ?? '';

  function render(conversations: readonly NotebookConversation[], pinFailed = false): void {
    TestBed.configureTestingModule({
      imports: [NotebookHistoryComponent],
      providers: [provideSpanishI18n()],
    });
    fixture = TestBed.createComponent(NotebookHistoryComponent);
    fixture.componentRef.setInput('conversations', conversations);
    fixture.componentRef.setInput('pinFailed', pinFailed);
    fixture.detectChanges();
  }

  function menus(): readonly (readonly GenericMenuItem[])[] {
    return fixture.debugElement
      .queryAll(By.directive(GenericDropdown))
      .map(dropdown => (dropdown.componentInstance as GenericDropdown).items());
  }

  it('shows the pinned ones first and no default conversation apart', () => {
    render([conversation('a', 'Repaso', 0), conversation('b', 'Parcial 1', 30, 1)]);
    const shown = text();
    expect(shown).toContain('Fijados');
    expect(shown.indexOf('Parcial 1')).toBeLessThan(shown.indexOf('Repaso'));
    expect(shown).not.toContain('Conversación por defecto');
    expect(shown).not.toContain('la de siempre');
  });

  it('offers to pin or unpin each one and says which one it asks for', () => {
    render([conversation('b', 'Parcial 1', 30, 1), conversation('a', 'Repaso', 0)]);
    expect(menus().map(items => items.map(item => item.label))).toEqual([
      ['Quitar de fijados', 'Renombrar', 'Borrar'],
      ['Fijar', 'Renombrar', 'Borrar'],
    ]);
    const asked: NotebookHistoryRequest[] = [];
    fixture.componentInstance.request.subscribe(request => asked.push(request));
    const second = fixture.debugElement.queryAll(By.directive(GenericDropdown))[1];
    second.triggerEventHandler('itemSelect', menus()[1][0]);
    expect(asked.map(({ conversation: item, action }) => [item.id, action])).toEqual([
      ['a', 'pin'],
    ]);
  });

  it('without pinned ones there is no Fijados heading, and a failed pin is told', () => {
    render([conversation('a', 'Repaso', 0)], true);
    expect(text()).not.toContain('Fijados');
    expect(text()).toContain('No pudimos cambiar los fijados');
  });
});
