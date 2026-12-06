import { By } from '@angular/platform-browser';
import { Router, provideRouter } from '@angular/router';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericConfirmModal } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { EntryItem } from '../../data-access/challenge-attempt/challenge-entry-items.service';
import { ChallengeEntryConfirmComponent } from './challenge-entry-confirm.component';

const shield: EntryItem = {
  itemInstanceId: 'inst-1',
  itemName: 'Escudo',
  itemEffect: 'ABSORB_FAILURE',
  art: { kind: 'shield', tier: 2, variant: 'amber' },
};
const booster: EntryItem = {
  itemInstanceId: 'inst-2',
  itemName: 'Pergamino de XP',
  itemEffect: 'BOOST_XP',
  art: { kind: 'xp-boost', tier: 1 },
};

describe('ChallengeEntryConfirmComponent', () => {
  let fixture: ComponentFixture<ChallengeEntryConfirmComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [ChallengeEntryConfirmComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    });
    fixture = TestBed.createComponent(ChallengeEntryConfirmComponent);
  });

  function render(
    items: readonly EntryItem[] | null,
    blocked: readonly EntryItem[] = [],
    acceptsItems = true,
    exact = false,
  ): void {
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('exact', exact);
    fixture.componentRef.setInput('acceptsItems', acceptsItems);
    fixture.componentRef.setInput('courseId', 'c-1');
    fixture.componentRef.setInput('items', items);
    fixture.componentRef.setInput('blocked', blocked);
    fixture.detectChanges();
  }

  const dialog = (): HTMLElement | null =>
    document.querySelector<HTMLElement>('[role="alertdialog"]');
  const text = (): string => dialog()?.textContent?.replace(/\s+/g, ' ').trim() ?? '';

  it('names the items it enters with, drawn as the professor chose them', () => {
    render([shield]);

    expect(text()).toContain('¿Entrás con estos ítems?');
    expect(text()).toContain('Escudo');
    expect(dialog()?.querySelector('generic-item-icon')).not.toBeNull();
  });

  it('says the student enters without items only when there are none', () => {
    render([]);

    expect(text()).toContain('No tenés ítems equipados que sirvan en este desafío');
  });

  it('says the items could not be seen, with the way to the inventory, when they were not read', () => {
    render(null);

    expect(text()).toContain('No pudimos ver tus ítems equipados');
    expect(text()).not.toContain('entrás sin ítems');
    expect(dialog()?.querySelector('app-inventory-link')).not.toBeNull();
  });

  it.each([
    ['with items', [shield]],
    ['without items, to equip some first', []],
    ['when the items could not be read', null],
  ] as const)('offers the way to the inventory %s, and leaving for it declines', (_case, items) => {
    vi.spyOn(TestBed.inject(Router), 'navigateByUrl').mockResolvedValue(true);
    const cancelled = vi.fn();
    fixture.componentInstance.cancelled.subscribe(cancelled);
    render(items);

    const link = dialog()?.querySelector<HTMLAnchorElement>('a.inventory-link');
    expect(link?.getAttribute('href')).toContain('/accounting/inventory?course=c-1');
    link?.click();
    expect(cancelled).toHaveBeenCalledOnce();
  });

  function clickButton(label: string): void {
    const button = [...(dialog()?.querySelectorAll<HTMLButtonElement>('button') ?? [])].find(
      candidate => candidate.textContent?.trim() === label,
    );
    expect(button).toBeTruthy();
    button?.click();
  }

  it.each(['withItems', 'noItems', 'blocked', 'otherRow', 'unknown'])(
    'cancels without starting an entry for %s',
    variant => {
      const entered = vi.fn();
      const confirmed = vi.fn();
      const cancelled = vi.fn();
      fixture.componentInstance.enteredWithoutItems.subscribe(entered);
      fixture.componentInstance.confirmed.subscribe(confirmed);
      fixture.componentInstance.cancelled.subscribe(cancelled);
      if (variant === 'otherRow') {
        fixture.componentRef.setInput('row', 'THEORETICAL');
        fixture.componentRef.setInput('otherRow', [shield]);
      }
      render(
        variant === 'unknown' ? null : variant === 'withItems' ? [shield] : [],
        variant === 'blocked' ? [booster] : [],
      );

      clickButton('Ahora no');

      expect(cancelled).toHaveBeenCalledOnce();
      expect(confirmed).not.toHaveBeenCalled();
      expect(entered).not.toHaveBeenCalled();
    },
  );

  it('enters without items only through the explicit action', () => {
    const entered = vi.fn();
    const confirmed = vi.fn();
    const cancelled = vi.fn();
    fixture.componentInstance.enteredWithoutItems.subscribe(entered);
    fixture.componentInstance.confirmed.subscribe(confirmed);
    fixture.componentInstance.cancelled.subscribe(cancelled);
    render([shield]);

    clickButton('Entrar sin ítems');

    expect(entered).toHaveBeenCalledOnce();
    expect(confirmed).not.toHaveBeenCalled();
    expect(cancelled).not.toHaveBeenCalled();
  });

  it.each([{ items: [] }, { items: null }])(
    'does not offer entering without items when none are known: $items',
    ({ items }) => {
      render(items);
      expect(text()).not.toContain('Entrar sin ítems');
    },
  );

  it('declines entry with Esc', () => {
    const entered = vi.fn();
    const cancelled = vi.fn();
    fixture.componentInstance.enteredWithoutItems.subscribe(entered);
    fixture.componentInstance.cancelled.subscribe(cancelled);
    render([shield]);

    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));

    expect(cancelled).toHaveBeenCalledOnce();
    expect(entered).not.toHaveBeenCalled();
  });

  it('treats every modal cancellation as declining entry', () => {
    const entered = vi.fn();
    const cancelled = vi.fn();
    fixture.componentInstance.enteredWithoutItems.subscribe(entered);
    fixture.componentInstance.cancelled.subscribe(cancelled);
    render([shield]);
    const modal = fixture.debugElement.query(By.directive(GenericConfirmModal))
      .componentInstance as GenericConfirmModal;

    modal.cancel();

    expect(cancelled).toHaveBeenCalledOnce();
    expect(entered).not.toHaveBeenCalled();
  });

  it('keeps confirmation separate from entering without items', () => {
    const entered = vi.fn();
    const confirmed = vi.fn();
    fixture.componentInstance.enteredWithoutItems.subscribe(entered);
    fixture.componentInstance.confirmed.subscribe(confirmed);
    render([shield]);
    clickButton('Entrar con los ítems');

    expect(confirmed).toHaveBeenCalledOnce();
    expect(entered).not.toHaveBeenCalled();
  });

  it('says what the inventory is for when there are no items, and that it does not enter', () => {
    render([]);

    expect(text()).toContain('equipalos en tu inventario');
    expect(text()).toContain('no entrás todavía');
  });

  it('marks the equipped items the challenge leaves out, apart from the ones it enters with', () => {
    render([shield], [booster, { ...booster, itemInstanceId: 'inst-3' }]);

    const lists = [...(dialog()?.querySelectorAll('ul.items') ?? [])];
    expect(lists).toHaveLength(2);
    expect(lists[0].getAttribute('aria-label')).toBe('Ítems con los que entrás');
    expect(lists[0].textContent).toContain('Escudo');
    expect(lists[0].textContent).not.toContain('Pergamino de XP');
    expect(lists[1].getAttribute('aria-label')).toBe('Ítems bloqueados por el desafío');
    expect(lists[1].textContent).toContain('Pergamino de XP');
    expect(lists[1].textContent).toContain('×2');
    expect(lists[1].querySelector('generic-badge')?.textContent?.trim()).toBe(
      'Bloqueado por el desafío',
    );
    expect(text()).toContain('siguen equipados y no se gastan');
  });

  it('says the student enters without items when the challenge takes none of them', () => {
    render([], [booster], false);

    expect(text()).toContain('¿Entrás al desafío?');
    expect(text()).toContain('Tus ítems equipados no entran en este desafío');
    expect(text()).not.toContain('No tenés ítems equipados');
    expect(dialog()?.querySelector('generic-badge')).not.toBeNull();
    // Equipping is not the way in here: the hint would contradict the blocked list.
    expect(text()).not.toContain('equipalos en tu inventario');
  });

  it('still offers to equip items when the challenge takes other ones', () => {
    render([], [booster], true);

    expect(text()).toContain('Tus ítems equipados no entran en este desafío');
    expect(text()).toContain('equipalos en tu inventario');
  });

  it('warns that the challenge may still take fewer items than listed', () => {
    render([shield]);

    expect(text()).toContain('el desafío puede aceptar menos ítems');
  });

  it('drops the note that the challenge may take fewer items when the list is exact', () => {
    render([shield], [], true, true);

    expect(text()).not.toContain('el desafío puede aceptar menos ítems');
    expect(text()).toContain('Escudo');
  });

  it('keeps the hint to unequip items when the list is exact', () => {
    render([shield], [], true, true);

    expect(dialog()?.querySelectorAll('.notes p').length).toBeGreaterThan(0);
  });

  it('keeps the blocked note when the list is exact', () => {
    render([shield], [booster], true, true);

    expect(text()).toContain('El desafío no permite estos ítems');
    expect(text()).not.toContain('el desafío puede aceptar menos ítems');
  });

  it('shows the note by default, when nobody says the list is exact', () => {
    fixture.componentRef.setInput('open', true);
    fixture.componentRef.setInput('courseId', 'c-1');
    fixture.componentRef.setInput('items', [shield]);
    fixture.detectChanges();

    expect(text()).toContain('el desafío puede aceptar menos ítems');
  });

  it('marks a blocked item as idle, not as a failure', () => {
    render([shield], [booster]);

    const badge = dialog()?.querySelector('generic-badge');
    expect(badge?.getAttribute('tone')).toBe('neutral');
    expect(badge?.querySelector('generic-icon')).not.toBeNull();
  });

  it('shows no blocked list when the challenge leaves nothing out', () => {
    render([shield]);

    expect(dialog()?.querySelectorAll('ul.items')).toHaveLength(1);
    expect(dialog()?.querySelector('generic-badge')).toBeNull();
  });

  describe('items equipped in another row (issue #2436)', () => {
    function renderOtherRow(
      items: readonly EntryItem[],
      otherRow: readonly EntryItem[],
      row: 'PRACTICAL' | 'THEORETICAL' | null = 'THEORETICAL',
    ): void {
      fixture.componentRef.setInput('otherRow', otherRow);
      fixture.componentRef.setInput('row', row);
      render(items);
    }

    it('says why the student enters without items and the row to move them to', () => {
      renderOtherRow([], [shield]);

      expect(text()).toContain('Tus ítems equipados están en otra fila de la mochila');
      expect(text()).toContain('Escudo');
      expect(text()).toContain('En otra fila');
      expect(text()).toContain('movelo a la fila Teóricos en tu inventario');
      expect(text()).not.toContain('No tenés ítems equipados que sirvan');
      // The row note says what to do, so the generic hint to equip items is not repeated.
      expect(text()).not.toContain('Si querés usar ítems');
    });

    it('lists them apart when other items do go in', () => {
      renderOtherRow([booster], [shield], 'PRACTICAL');

      expect(text()).toContain('¿Entrás con estos ítems?');
      expect(dialog()?.querySelectorAll('ul.items')).toHaveLength(2);
      expect(text()).toContain('movelo a la fila Prácticos');
    });

    it('opens the inventory on the row of the challenge, so an item equipped there goes in', () => {
      renderOtherRow([], [shield]);

      const link = dialog()?.querySelector<HTMLAnchorElement>('app-inventory-link a');
      expect(link?.getAttribute('href')).toContain('row=THEORETICAL');
    });

    it('does not offer to move items when the challenge takes none', () => {
      fixture.componentRef.setInput('otherRow', [shield]);
      fixture.componentRef.setInput('row', 'THEORETICAL');
      render([], [], false);

      expect(text()).not.toContain('En otra fila');
      expect(text()).not.toContain('movelo a la fila');
    });

    it('keeps the usual message when the row of the challenge is not known', () => {
      renderOtherRow([], [shield], null);

      expect(text()).toContain('No tenés ítems equipados que sirvan en este desafío');
      expect(text()).not.toContain('En otra fila');
      const link = dialog()?.querySelector<HTMLAnchorElement>('app-inventory-link a');
      expect(link?.getAttribute('href')).not.toContain('row=');
    });
  });
});
