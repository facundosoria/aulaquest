import { ComponentFixture, TestBed } from '@angular/core/testing';
import es from '../../../../../assets/i18n/es.json';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type { CourseCatalogManageOffer } from '../../../marketplace/data-access/catalog-manage.models';
import type { ItemEffect } from '../../data-access/roadmap/roadmap.models';
import { itemOffer } from '../../testing/item-offer.fixtures';
import { AllowedItemsPickerComponent } from './allowed-items-picker.component';

const LIST = es.entityEditor.itemList;

/** One offer of each effect a challenge can restrict. */
const OFFERS: readonly CourseCatalogManageOffer[] = [
  itemOffer(1, 'SHIELD', { customName: 'Escudo de plata' }),
  itemOffer(2, 'BOOST_XP', { customName: 'Poción de XP' }),
  itemOffer(3, 'BOOST_COINS', { customName: 'Bolsa de monedas' }),
];

/**
 * Issue #1954: the node can only narrow the effects its challenge allows, so the picker never
 * lets the teacher tick one the challenge leaves out, and never drops a saved one on open.
 */
describe('AllowedItemsPickerComponent with the challenge effects', () => {
  let fixture: ComponentFixture<AllowedItemsPickerComponent>;
  let component: AllowedItemsPickerComponent;

  function render(
    available: readonly ItemEffect[] | null,
    selected: ItemEffect[] = [],
    offers: readonly CourseCatalogManageOffer[] = OFFERS,
  ): void {
    fixture = TestBed.createComponent(AllowedItemsPickerComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('offers', offers);
    fixture.componentRef.setInput('availableEffects', available);
    fixture.componentRef.setInput('selected', selected);
    fixture.detectChanges();
  }

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function option(name: string): HTMLButtonElement {
    const match = Array.from(host().querySelectorAll<HTMLButtonElement>('[role="option"]')).find(
      o => o.querySelector('.item-name')?.textContent?.trim() === name,
    );
    if (!match) throw new Error(`No row named ${name}`);
    return match;
  }

  function click(element: HTMLElement): void {
    element.click();
    fixture.detectChanges();
  }

  function selectAllInput(): HTMLInputElement {
    const input = host().querySelector<HTMLInputElement>('.select-all input[type="checkbox"]');
    if (!input) throw new Error('The "select all" checkbox is not rendered');
    return input;
  }

  function note(testId: string): string | null {
    return host().querySelector(`[data-testid="${testId}"]`)?.textContent?.trim() ?? null;
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AllowedItemsPickerComponent],
      providers: [provideSpanishI18n()],
    });
  });

  describe('a challenge that does not restrict its effects', () => {
    it('offers every effect, without a note', () => {
      render(null);

      expect(option('Escudo de plata').getAttribute('aria-disabled')).toBeNull();
      expect(option('Poción de XP').getAttribute('aria-disabled')).toBeNull();
      expect(option('Bolsa de monedas').getAttribute('aria-disabled')).toBeNull();
      expect(note('items-some-unavailable')).toBeNull();
      expect(note('items-none-available')).toBeNull();
    });

    it('lets "select all" tick the three effects', () => {
      render(null);

      click(selectAllInput());

      expect([...component.selected()].sort()).toEqual([
        'ABSORB_FAILURE',
        'COIN_MULTIPLIER',
        'XP_MULTIPLIER',
      ]);
    });
  });

  describe('a challenge that allows only some effects', () => {
    it('marks the effects it leaves out as not available', () => {
      render(['ABSORB_FAILURE']);

      expect(option('Escudo de plata').getAttribute('aria-disabled')).toBeNull();
      expect(option('Poción de XP').getAttribute('aria-disabled')).toBe('true');
      expect(option('Bolsa de monedas').getAttribute('aria-disabled')).toBe('true');
      expect(option('Poción de XP').classList).toContain('unavailable');
      expect(option('Escudo de plata').classList).not.toContain('unavailable');
    });

    it('labels an unavailable row with its own badge', () => {
      render(['ABSORB_FAILURE']);

      expect(option('Poción de XP').querySelector('.item-badge')?.textContent).toContain(
        LIST.unavailable,
      );
      expect(option('Escudo de plata').querySelector('.item-badge')?.textContent).not.toContain(
        LIST.unavailable,
      );
    });

    it('explains why some rows are off', () => {
      render(['ABSORB_FAILURE', 'XP_MULTIPLIER']);

      expect(note('items-some-unavailable')).toBe(LIST.someUnavailable);
      expect(note('items-none-available')).toBeNull();
    });

    it('does not tick an effect the challenge leaves out', () => {
      render(['ABSORB_FAILURE']);

      click(option('Bolsa de monedas'));

      expect(component.selected()).toEqual([]);
      expect(option('Bolsa de monedas').getAttribute('aria-selected')).toBe('false');
    });

    it('still ticks and unticks an effect the challenge allows', () => {
      render(['ABSORB_FAILURE', 'XP_MULTIPLIER']);

      click(option('Poción de XP'));
      expect(component.selected()).toEqual(['XP_MULTIPLIER']);

      click(option('Poción de XP'));
      expect(component.selected()).toEqual([]);
    });

    it('makes "select all" tick only the allowed effects', () => {
      render(['ABSORB_FAILURE', 'XP_MULTIPLIER']);

      click(selectAllInput());

      expect([...component.selected()].sort()).toEqual(['ABSORB_FAILURE', 'XP_MULTIPLIER']);
    });

    it('shows "select all" ticked once every allowed effect is', () => {
      render(['XP_MULTIPLIER'], ['XP_MULTIPLIER']);

      expect(component.allSelected()).toBe(true);
      expect(selectAllInput().checked).toBe(true);
    });

    it('reads the aliases of the Motor as the same effect', () => {
      render(['COIN_MULTIPLIER']);

      expect(option('Bolsa de monedas').getAttribute('aria-disabled')).toBeNull();
      expect(option('Escudo de plata').getAttribute('aria-disabled')).toBe('true');
    });

    it('keeps the type filter working over the allowed rows only', () => {
      render(['ABSORB_FAILURE']);
      component.setTypeFilter('BOOST_XP');
      fixture.detectChanges();

      expect(component.visibleEffects()).toEqual([]);
      expect(component.allSelected()).toBe(false);
    });

    it('leaves the unavailable rows reachable with the keyboard, so their reason is read', () => {
      render(['ABSORB_FAILURE']);
      const xp = option('Poción de XP');

      xp.dispatchEvent(new FocusEvent('focus'));
      fixture.detectChanges();

      expect(option('Poción de XP').getAttribute('tabindex')).toBe('0');
    });
  });

  describe('a node saved with an effect the challenge no longer allows', () => {
    it('keeps the saved effect on open instead of dropping it', () => {
      render(['ABSORB_FAILURE'], ['ABSORB_FAILURE', 'COIN_MULTIPLIER']);

      expect(component.selected()).toEqual(['ABSORB_FAILURE', 'COIN_MULTIPLIER']);
      expect(option('Bolsa de monedas').getAttribute('aria-selected')).toBe('true');
    });

    it('shows that saved effect as not available', () => {
      render(['ABSORB_FAILURE'], ['COIN_MULTIPLIER']);

      expect(option('Bolsa de monedas').getAttribute('aria-disabled')).toBe('true');
      expect(option('Bolsa de monedas').classList).toContain('selected');
    });

    it('lets the teacher untick it, but not tick it again', () => {
      render(['ABSORB_FAILURE'], ['COIN_MULTIPLIER']);

      click(option('Bolsa de monedas'));
      expect(component.selected()).toEqual([]);

      click(option('Bolsa de monedas'));
      expect(component.selected()).toEqual([]);
    });

    it('does not count the saved unavailable effect for "select all"', () => {
      render(['ABSORB_FAILURE'], ['COIN_MULTIPLIER']);

      expect(component.allSelected()).toBe(false);
      click(selectAllInput());

      expect([...component.selected()].sort()).toEqual(['ABSORB_FAILURE', 'COIN_MULTIPLIER']);
    });
  });

  describe('a challenge that takes no item', () => {
    it('says the node cannot allow any item', () => {
      render([]);

      expect(note('items-none-available')).toBe(LIST.noneAvailable);
      expect(note('items-some-unavailable')).toBeNull();
    });

    it('marks every row as not available', () => {
      render([]);

      for (const name of ['Escudo de plata', 'Poción de XP', 'Bolsa de monedas']) {
        expect(option(name).getAttribute('aria-disabled')).toBe('true');
      }
    });

    it('disables "select all"', () => {
      render([]);

      expect(selectAllInput().disabled).toBe(true);
      expect(component.visibleEffects()).toEqual([]);
    });

    it('ignores a click on any row', () => {
      render([]);

      click(option('Escudo de plata'));
      click(option('Poción de XP'));

      expect(component.selected()).toEqual([]);
    });

    it('applies to the bare effect rows of a course without offers', () => {
      render([], [], []);

      expect(note('items-none-available')).toBe(LIST.noneAvailable);
      const rows = Array.from(host().querySelectorAll('[role="option"]'));
      expect(rows.length).toBe(3);
      expect(rows.every(row => row.getAttribute('aria-disabled') === 'true')).toBe(true);
    });
  });

  it('updates the rows when the challenge changes while the editor is open', () => {
    render(null);
    expect(option('Poción de XP').getAttribute('aria-disabled')).toBeNull();

    fixture.componentRef.setInput('availableEffects', ['ABSORB_FAILURE']);
    fixture.detectChanges();

    expect(option('Poción de XP').getAttribute('aria-disabled')).toBe('true');
    expect(note('items-some-unavailable')).toBe(LIST.someUnavailable);
  });

  it('has the new texts in every language', async () => {
    const en = (await import('../../../../../assets/i18n/en.json')).default;
    const pt = (await import('../../../../../assets/i18n/pt.json')).default;

    for (const dictionary of [es, en, pt]) {
      const list = dictionary.entityEditor.itemList;
      expect(list.unavailable).toBeTruthy();
      expect(list.noneAvailable).toBeTruthy();
      expect(list.someUnavailable).toBeTruthy();
    }
  });
});
