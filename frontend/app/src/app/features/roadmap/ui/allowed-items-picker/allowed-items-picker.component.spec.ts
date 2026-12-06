import { ComponentFixture, TestBed } from '@angular/core/testing';
import es from '../../../../../assets/i18n/es.json';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import type {
  BaseTemplate,
  CourseCatalogManageOffer,
} from '../../../marketplace/data-access/catalog-manage.models';
import { ITEM_EFFECTS, type ItemEffect } from '../../data-access/roadmap/roadmap.models';
import { itemOffer } from '../../testing/item-offer.fixtures';
import { AllowedItemsPickerComponent } from './allowed-items-picker.component';

const LIST = es.entityEditor.itemList;
const SELECT_ALL = es.entityEditor.allowedItemsSelectAll;

/** Two shields, an XP potion, a coin boost and a life, which a challenge cannot restrict. */
const COURSE_OFFERS: readonly CourseCatalogManageOffer[] = [
  itemOffer(1, 'SHIELD', { customName: 'Escudo de plata', effectSummary: 'Absorbe 2 fallos' }),
  itemOffer(2, 'BOOST_XP', { customName: 'Poción de XP' }),
  itemOffer(3, 'LIFE', { customName: 'Vida extra' }),
  itemOffer(4, 'BOOST_COINS', { customName: 'Bolsa de monedas' }),
  itemOffer(5, 'SHIELD', { customName: 'Escudo de bronce' }),
];

describe('AllowedItemsPickerComponent', () => {
  let fixture: ComponentFixture<AllowedItemsPickerComponent>;
  let component: AllowedItemsPickerComponent;

  function render(
    options: {
      offers?: readonly CourseCatalogManageOffer[];
      selected?: ItemEffect[];
    } = {},
  ): void {
    fixture = TestBed.createComponent(AllowedItemsPickerComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('offers', options.offers ?? []);
    fixture.componentRef.setInput('selected', options.selected ?? []);
    fixture.detectChanges();
  }

  function host(): HTMLElement {
    return fixture.nativeElement as HTMLElement;
  }

  function options(): HTMLButtonElement[] {
    return Array.from(host().querySelectorAll<HTMLButtonElement>('[role="option"]'));
  }

  /** Visible names, in the order of the list. */
  function names(): string[] {
    return options().map(option => option.querySelector('.item-name')?.textContent?.trim() ?? '');
  }

  function option(name: string): HTMLButtonElement {
    const match = options().find(o => o.querySelector('.item-name')?.textContent?.trim() === name);
    if (!match) throw new Error(`No row named ${name}`);
    return match;
  }

  function selectAllInput(): HTMLInputElement {
    const input = host().querySelector<HTMLInputElement>('.select-all input[type="checkbox"]');
    if (!input) throw new Error('The "select all" checkbox is not rendered');
    return input;
  }

  function click(element: HTMLElement): void {
    element.click();
    fixture.detectChanges();
  }

  function searchFor(text: string): void {
    component.search.set(text);
    fixture.detectChanges();
  }

  function filterBy(type: string): void {
    component.setTypeFilter(type);
    fixture.detectChanges();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AllowedItemsPickerComponent],
      providers: [provideSpanishI18n()],
    });
  });

  describe('rows', () => {
    it('lists the course offers a challenge can restrict, leaving the life out', () => {
      render({ offers: COURSE_OFFERS });

      expect(names()).not.toContain('Vida extra');
      expect(names().length).toBe(4);
    });

    it('orders the rows by type, shields first, and then by name', () => {
      render({ offers: COURSE_OFFERS });

      expect(names()).toEqual([
        'Escudo de bronce',
        'Escudo de plata',
        'Poción de XP',
        'Bolsa de monedas',
      ]);
    });

    it('shows the columns check, icon, name, type and effect, in that order', () => {
      render({ offers: COURSE_OFFERS });

      const titles = Array.from(host().querySelectorAll('.item-columns span')).map(span =>
        span.textContent?.trim(),
      );
      // The check column has no title, like the box column of any selectable table.
      expect(titles).toEqual([
        '',
        LIST.columns.icon,
        LIST.columns.name,
        LIST.columns.type,
        LIST.columns.effect,
      ]);
    });

    it('fills every column of a row: icon, name, type badge and effect', () => {
      render({ offers: COURSE_OFFERS });

      const row = option('Escudo de plata');
      expect(row.querySelector('.item-icon generic-item-icon')).not.toBeNull();
      expect(row.querySelector('.item-badge')?.textContent?.trim()).toBe(LIST.types.SHIELD);
      expect(row.querySelector('.item-effect')?.textContent?.trim()).toBe('Absorbe 2 fallos');
    });

    it('describes the effect from the dictionary when the market sends no summary', () => {
      render({ offers: COURSE_OFFERS });

      expect(option('Poción de XP').querySelector('.item-effect')?.textContent?.trim()).toBe(
        es.entityEditor.itemEffects.XP_MULTIPLIER,
      );
    });

    it('falls back to one row per effect while the course has no offers', () => {
      render();

      expect(names()).toEqual([LIST.types.SHIELD, LIST.types.BOOST_XP, LIST.types.BOOST_COINS]);
      expect(component.rows().map(row => row.effect)).toEqual([...ITEM_EFFECTS]);
    });

    it('falls back to the effects when every offer of the course is a life', () => {
      render({ offers: [itemOffer(3, 'LIFE')] });

      expect(names().length).toBe(ITEM_EFFECTS.length);
    });
  });

  describe('search by name', () => {
    it('keeps only the rows whose name contains the text', () => {
      render({ offers: COURSE_OFFERS });

      searchFor('escudo');

      expect(names()).toEqual(['Escudo de bronce', 'Escudo de plata']);
    });

    it('ignores case and accents', () => {
      render({ offers: COURSE_OFFERS });

      searchFor('  POCION ');

      expect(names()).toEqual(['Poción de XP']);
    });

    it('does not search the effect or the type, only the name', () => {
      render({ offers: COURSE_OFFERS });

      searchFor('Absorbe');

      expect(names()).toEqual([]);
    });

    it('explains that nothing matches and hides the list and "select all"', () => {
      render({ offers: COURSE_OFFERS });

      searchFor('martillo');

      expect(host().querySelector('.list-empty')?.textContent?.trim()).toBe(LIST.emptyFilter);
      expect(host().querySelector('[role="listbox"]')).toBeNull();
      expect(host().querySelector('.select-all')).toBeNull();
    });
  });

  describe('filter by type', () => {
    it('offers every type plus "all", with the dictionary labels', () => {
      render({ offers: COURSE_OFFERS });

      expect(component.typeOptions().map(o => o.label)).toEqual([
        LIST.types.ALL,
        LIST.types.SHIELD,
        LIST.types.BOOST_XP,
        LIST.types.BOOST_COINS,
      ]);
    });

    it('says «Todos los tipos» for "all" in cards, where the select shows no label (Figma 2.4a)', () => {
      render({ offers: COURSE_OFFERS });
      fixture.componentRef.setInput('layout', 'cards');
      fixture.detectChanges();

      expect(component.typeOptions()[0].label).toBe(LIST.allTypes);
      expect(component.typeOptions()[1].label).toBe(LIST.types.SHIELD);
    });

    it('keeps only the rows of the chosen type', () => {
      render({ offers: COURSE_OFFERS });

      filterBy('BOOST_COINS');

      expect(names()).toEqual(['Bolsa de monedas']);
    });

    it('combines with the search', () => {
      render({ offers: COURSE_OFFERS });

      filterBy('SHIELD');
      searchFor('plata');

      expect(names()).toEqual(['Escudo de plata']);
    });

    it('shows every row again with "all"', () => {
      render({ offers: COURSE_OFFERS });
      filterBy('SHIELD');

      filterBy('ALL');

      expect(names().length).toBe(4);
    });

    it('ignores a value that is not a type the list knows', () => {
      render({ offers: COURSE_OFFERS });
      filterBy('SHIELD');

      filterBy('LIFE');

      expect(component.typeFilter()).toBe('SHIELD');
    });
  });

  describe('ticking rows', () => {
    it('marks the rows whose effect is allowed as selected options', () => {
      render({ offers: COURSE_OFFERS, selected: ['XP_MULTIPLIER'] });

      expect(option('Poción de XP').getAttribute('aria-selected')).toBe('true');
      expect(option('Poción de XP').classList).toContain('selected');
      expect(option('Bolsa de monedas').getAttribute('aria-selected')).toBe('false');
    });

    it('paints a tick in the first column of the ticked rows only', () => {
      render({ offers: COURSE_OFFERS, selected: ['XP_MULTIPLIER'] });

      const first = option('Poción de XP').firstElementChild;
      expect(first?.classList).toContain('item-check');
      expect(first?.querySelector('generic-icon')).not.toBeNull();
      expect(option('Bolsa de monedas').querySelector('.item-check generic-icon')).toBeNull();
    });

    it('moves the tick when the teacher clicks a row', () => {
      render({ offers: COURSE_OFFERS });

      click(option('Bolsa de monedas'));

      expect(option('Bolsa de monedas').querySelector('.item-check generic-icon')).not.toBeNull();

      click(option('Bolsa de monedas'));

      expect(option('Bolsa de monedas').querySelector('.item-check generic-icon')).toBeNull();
    });

    it('announces a list where several items can be chosen', () => {
      render({ offers: COURSE_OFFERS });

      const listbox = host().querySelector('[role="listbox"]');
      expect(listbox?.getAttribute('aria-multiselectable')).toBe('true');
      expect(listbox?.getAttribute('aria-label')).toBe(es.entityEditor.allowedItems);
    });

    it('adds the effect of a row when the teacher clicks it', () => {
      render({ offers: COURSE_OFFERS });

      click(option('Bolsa de monedas'));

      expect(component.selected()).toEqual(['COIN_MULTIPLIER']);
    });

    it('removes the effect of a ticked row when the teacher clicks it again', () => {
      render({ offers: COURSE_OFFERS, selected: ['COIN_MULTIPLIER', 'XP_MULTIPLIER'] });

      click(option('Bolsa de monedas'));

      expect(component.selected()).toEqual(['XP_MULTIPLIER']);
    });

    it('ticks every offer that shares the effect of the clicked row', () => {
      render({ offers: COURSE_OFFERS });

      click(option('Escudo de plata'));

      expect(option('Escudo de bronce').getAttribute('aria-selected')).toBe('true');
    });
  });

  describe('keyboard', () => {
    function press(key: string): KeyboardEvent {
      const event = new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true });
      (document.activeElement ?? host()).dispatchEvent(event);
      fixture.detectChanges();
      return event;
    }

    function focused(): string {
      return document.activeElement?.querySelector('.item-name')?.textContent?.trim() ?? '';
    }

    function focusRow(name: string): void {
      option(name).focus();
      fixture.detectChanges();
    }

    beforeEach(() => {
      render({ offers: COURSE_OFFERS });
      // Real focus needs the list in the document.
      document.body.appendChild(host());
    });

    afterEach(() => host().remove());

    it('makes the list a single tab stop on its first row', () => {
      expect(options().map(o => o.tabIndex)).toEqual([0, -1, -1, -1]);
    });

    it('moves to the next and the previous row with the arrows', () => {
      focusRow('Escudo de bronce');

      press('ArrowDown');
      expect(focused()).toBe('Escudo de plata');

      press('ArrowUp');
      expect(focused()).toBe('Escudo de bronce');
    });

    it('stays on the first and the last row instead of wrapping', () => {
      focusRow('Escudo de bronce');
      press('ArrowUp');
      expect(focused()).toBe('Escudo de bronce');

      focusRow('Bolsa de monedas');
      press('ArrowDown');
      expect(focused()).toBe('Bolsa de monedas');
    });

    it('jumps to the ends with Home and End', () => {
      focusRow('Poción de XP');

      press('End');
      expect(focused()).toBe('Bolsa de monedas');

      press('Home');
      expect(focused()).toBe('Escudo de bronce');
    });

    it('keeps the tab stop on the row the teacher focused last', () => {
      focusRow('Poción de XP');

      expect(option('Poción de XP').tabIndex).toBe(0);
      expect(option('Escudo de bronce').tabIndex).toBe(-1);
    });

    it('gives the tab stop back to the first row when the focused one is filtered out', () => {
      focusRow('Poción de XP');

      filterBy('SHIELD');

      expect(option('Escudo de bronce').tabIndex).toBe(0);
    });

    it('stops the page from scrolling on the keys it handles, and only on those', () => {
      focusRow('Escudo de bronce');

      expect(press('ArrowDown').defaultPrevented).toBe(true);
      expect(press('a').defaultPrevented).toBe(false);
      expect(focused()).toBe('Escudo de plata');
    });
  });

  describe('"select all"', () => {
    it('always reads "select all"', () => {
      render({ offers: COURSE_OFFERS, selected: [...ITEM_EFFECTS] });

      expect(host().querySelector('.select-all')?.textContent?.trim()).toBe(SELECT_ALL);
    });

    it('is ticked only while every row is', () => {
      render({ offers: COURSE_OFFERS, selected: [...ITEM_EFFECTS] });
      expect(selectAllInput().checked).toBe(true);

      click(option('Poción de XP'));

      expect(selectAllInput().checked).toBe(false);
    });

    it('ticks itself once the teacher ticks the last row by hand', () => {
      render({ offers: COURSE_OFFERS, selected: ['ABSORB_FAILURE', 'XP_MULTIPLIER'] });

      click(option('Bolsa de monedas'));

      expect(selectAllInput().checked).toBe(true);
    });

    it('ticks every row with only some ticked', () => {
      render({ offers: COURSE_OFFERS, selected: ['XP_MULTIPLIER'] });

      click(selectAllInput());

      expect([...component.selected()].sort()).toEqual([...ITEM_EFFECTS].sort());
      expect(options().every(o => o.getAttribute('aria-selected') === 'true')).toBe(true);
    });

    it('clears the whole selection when unticked without filters', () => {
      render({ offers: [itemOffer(1, 'SHIELD')], selected: [...ITEM_EFFECTS] });

      click(selectAllInput());

      // The XP and coin effects have no offer on screen and still leave the list.
      expect(component.selected()).toEqual([]);
    });

    it('acts only on the filtered rows when a filter is on', () => {
      render({ offers: COURSE_OFFERS, selected: ['COIN_MULTIPLIER'] });
      filterBy('SHIELD');

      click(selectAllInput());

      expect(component.selected()).toEqual(['COIN_MULTIPLIER', 'ABSORB_FAILURE']);
    });

    it('is measured against the filtered rows', () => {
      render({ offers: COURSE_OFFERS, selected: ['ABSORB_FAILURE'] });
      expect(selectAllInput().checked).toBe(false);

      filterBy('SHIELD');

      expect(selectAllInput().checked).toBe(true);
    });

    it('unticks only the filtered rows and keeps the others', () => {
      render({ offers: COURSE_OFFERS, selected: [...ITEM_EFFECTS] });
      searchFor('escudo');

      click(selectAllInput());

      expect(component.selected()).toEqual(['XP_MULTIPLIER', 'COIN_MULTIPLIER']);
    });
  });

  describe('market templates (course challenge page)', () => {
    const TEMPLATES = [
      {
        templateId: 'shield-base',
        itemType: 'SHIELD',
        name: 'Escudo Base',
        defaultCoinPrice: 10,
        parameters: [],
        defaultConfiguration: { charges: 2 },
      },
      {
        templateId: 'phoenix-life',
        itemType: 'LIFE',
        name: 'Pluma de Fénix',
        defaultCoinPrice: 10,
        parameters: [],
        defaultConfiguration: { livesGranted: 1 },
      },
      {
        templateId: 'xp-elixir',
        itemType: 'BOOST_XP',
        name: 'Elixir de Sabiduría',
        defaultCoinPrice: 10,
        parameters: [],
        defaultConfiguration: { multiplier: 1.5 },
      },
    ] as unknown as readonly BaseTemplate[];

    it('lists every item the market sells instead of the course offers, lives left out', () => {
      fixture = TestBed.createComponent(AllowedItemsPickerComponent);
      component = fixture.componentInstance;
      fixture.componentRef.setInput('offers', COURSE_OFFERS);
      fixture.componentRef.setInput('templates', TEMPLATES);
      fixture.detectChanges();

      expect(names()).toEqual(['Escudo Base', 'Elixir de Sabiduría']);
      option('Escudo Base').click();
      expect(component.selected()).toEqual(['ABSORB_FAILURE']);
    });

    it('leaves out the effect column when asked', () => {
      render({ offers: COURSE_OFFERS });
      expect(host().querySelector('.item-effect')).not.toBeNull();

      fixture.componentRef.setInput('showEffect', false);
      fixture.detectChanges();

      expect(host().querySelector('.item-effect')).toBeNull();
      expect(host().classList).toContain('no-effect');
    });
  });
});
