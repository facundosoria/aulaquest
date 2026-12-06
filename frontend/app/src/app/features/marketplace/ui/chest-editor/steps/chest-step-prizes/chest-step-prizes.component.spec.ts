import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';

import { provideSpanishI18n } from '../../../../../../core/i18n/i18n-testing';
import { ItemType } from '../../../../data-access/catalog-manage.models';
import {
  ChestEditorFormValue,
  ChestEditorPrize,
  MAX_CHEST_PRIZES,
  emptyChestEditorForm,
} from '../../../../data-access/chest-editor-form';
import { ChestOfferOption } from '../../../../data-access/chest-prize-offers';
import { FakeOfferPicker, fakeOfferPicker } from '../../../../data-access/offer-picker.testing';
import { ChestPickerOffer, ChestStepPrizesComponent } from './chest-step-prizes.component';

/** A course offer of the grid; the view repeats what the catalog card would show. */
function pickerOffer(id: number, overrides: Partial<ChestOfferOption> = {}): ChestPickerOffer {
  const option: ChestOfferOption = {
    id,
    name: `Oferta ${id}`,
    coinPrice: 50,
    itemType: 'SHIELD',
    state: 'ACTIVE',
    soldOut: false,
    ...overrides,
  };
  return {
    option,
    view: {
      id,
      name: option.name,
      typeLabel: option.itemType,
      effect: '',
      price: option.coinPrice,
      tone: 'primary',
      kind: 'shield',
      tier: 1,
      variant: 'default',
      state: option.state,
      statusLabel: option.state,
      paused: option.state !== 'ACTIVE',
      stock: { text: 'Stock ilimitado', urgent: false },
      sold: '0 vendidas',
      publicationExpiry: null,
    },
  };
}

function prize(id: number, sourceOfferId: number): ChestEditorPrize {
  return { id, sourceOfferId, rarity: 'COMMON', suggestedRarity: 'COMMON', isCustomRarity: false };
}

describe('ChestStepPrizesComponent (#14154)', () => {
  let fixture: ComponentFixture<ChestStepPrizesComponent>;
  let component: ChestStepPrizesComponent;
  let toggled: number[];
  let picker: FakeOfferPicker;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const text = (): string => (host().textContent ?? '').replace(/\s+/g, ' ');
  const cards = (): HTMLElement[] => Array.from(host().querySelectorAll<HTMLElement>('.offer'));
  const cardButton = (card: HTMLElement): HTMLButtonElement =>
    card.querySelector<HTMLButtonElement>('button[data-offer]')!;
  const form = (overrides: Partial<ChestEditorFormValue> = {}): ChestEditorFormValue => ({
    ...emptyChestEditorForm(),
    name: 'Cofre',
    coinPrice: '100',
    ...overrides,
  });

  /** Shows `offers` as the page the server answered, out of `total` matches. */
  const render = (
    offers: readonly ChestPickerOffer[],
    value: ChestEditorFormValue = form(),
    total = offers.length,
  ): void => {
    picker.total.set(total);
    fixture.componentRef.setInput('picker', picker);
    fixture.componentRef.setInput('offers', offers);
    fixture.componentRef.setInput('form', value);
    fixture.detectChanges();
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [ChestStepPrizesComponent],
      providers: [provideSpanishI18n(), provideRouter([])],
    }).compileComponents();

    fixture = TestBed.createComponent(ChestStepPrizesComponent);
    component = fixture.componentInstance;
    toggled = [];
    component.offerToggled.subscribe(id => toggled.push(id));
    picker = fakeOfferPicker();
  });

  it('shows the page the server sent and asks it for the next one', () => {
    render(
      Array.from({ length: 6 }, (_, i) => pickerOffer(i + 1)),
      form(),
      8,
    );

    expect(cards()).toHaveLength(6);
    expect(host().querySelector('generic-pagination')).not.toBeNull();

    component.onPage(1);

    expect(picker.page()).toBe(1);
  });

  it('hides the pager when every match fits on one page', () => {
    render([pickerOffer(1), pickerOffer(2)]);

    expect(host().querySelector('generic-pagination')).toBeNull();
  });

  it('says that offers which cannot be prizes are not listed, and disables none', () => {
    render([pickerOffer(1), pickerOffer(2, { itemType: 'BOOST_XP' })]);

    expect(text()).toContain('Solo aparecen las ofertas que el cofre puede entregar.');
    expect(cards().every(card => !cardButton(card).disabled)).toBe(true);
  });

  it('shows placeholder cards, not an empty grid, while the first page loads', () => {
    render([]);
    picker.loading.set(true);
    picker.total.set(undefined);
    fixture.detectChanges();

    expect(host().querySelectorAll('.offer-placeholder')).toHaveLength(6);
    expect(text()).toContain('Cargando las ofertas del curso');
    expect(text()).not.toContain('El curso no tiene ofertas');
  });

  it('keeps the cards it has while the next page loads', () => {
    render([pickerOffer(1)], form(), 8);
    picker.loading.set(true);
    fixture.detectChanges();

    expect(cards()).toHaveLength(1);
    expect(host().querySelector('.offer-placeholder')).toBeNull();
  });

  it('explains a failure to read the offers and asks again on retry', () => {
    render([]);
    picker.error.set(new Error('boom'));
    picker.total.set(undefined);
    fixture.detectChanges();

    expect(text()).toContain('No se pudieron cargar las ofertas del curso');
    expect(text()).not.toContain('El curso no tiene ofertas');
    const retry = Array.from(host().querySelectorAll<HTMLButtonElement>('button')).find(b =>
      b.textContent?.includes('Reintentar'),
    )!;
    retry.click();

    expect(picker.reloads()).toBe(1);
  });

  it('adds an offer on click', () => {
    render([pickerOffer(1)]);

    const button = cardButton(cards()[0]);
    expect(button.textContent).toContain('Agregar');
    expect(button.getAttribute('aria-label')).toBe('Agregar Oferta 1 a los premios');

    button.click();

    expect(toggled).toEqual([1]);
  });

  it('offers "Quitar" on an offer that already is a prize, and marks the card', () => {
    render([pickerOffer(1)], form({ prizes: [prize(1, 1)] }));

    const [card] = cards();
    expect(card.classList).toContain('is-selected');
    expect(cardButton(card).textContent).toContain('Quitar');
    expect(cardButton(card).getAttribute('aria-label')).toBe('Quitar Oferta 1 de los premios');
  });

  it('says what the step is for, with its help beside the text and not inside it', () => {
    render([pickerOffer(1)]);

    const intro = host().querySelector('.step-intro')!;
    const help = host().querySelector<HTMLButtonElement>('.title-row app-help-hint button')!;
    expect(intro.textContent).toContain('Elegí los premios');
    expect(help.getAttribute('aria-label')).toBe('Ayuda: Premios del cofre');
    expect(intro.contains(help)).toBe(false);
  });

  it('does not show on the card the rarity the offer would get (US-14145 #14228)', () => {
    render([pickerOffer(1, { coinPrice: 300 })]);

    expect(text()).not.toContain('Rareza sugerida');
  });

  describe('keyboard in the grid (#14228)', () => {
    const press = (target: HTMLElement, key: string): void => {
      target.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));
    };
    const buttons = (): HTMLButtonElement[] => cards().map(cardButton);
    const tabStops = (): HTMLButtonElement[] =>
      buttons().filter(button => button.tabIndex === 0 && !button.disabled);

    it('puts one Tab stop in the grid, and the arrows go from offer to offer', () => {
      render([pickerOffer(1), pickerOffer(2), pickerOffer(3)]);
      // One offer per row, so ↓ goes to the next one.
      component.viewMode.set('list');
      fixture.detectChanges();

      expect(tabStops()).toEqual([buttons()[0]]);
      expect(buttons()[0].getAttribute('aria-describedby')).toBeTruthy();

      buttons()[0].focus();
      press(buttons()[0], 'ArrowDown');
      expect(document.activeElement).toBe(buttons()[1]);
      press(buttons()[1], 'ArrowRight');
      expect(document.activeElement).toBe(buttons()[2]);
      // The last offer: the focus stays.
      press(buttons()[2], 'ArrowDown');
      expect(document.activeElement).toBe(buttons()[2]);
      press(buttons()[2], 'Home');
      expect(document.activeElement).toBe(buttons()[0]);
      press(buttons()[0], 'End');
      expect(document.activeElement).toBe(buttons()[2]);

      // Tab comes back to the offer the keyboard was last on.
      fixture.detectChanges();
      expect(tabStops()).toEqual([buttons()[2]]);
    });

    it('skips an offer that cannot be added to a full chest', () => {
      const others = Array.from({ length: MAX_CHEST_PRIZES - 2 }, (_, i) => prize(i + 10, i + 10));
      render(
        [pickerOffer(1), pickerOffer(2), pickerOffer(3)],
        form({ prizes: [prize(1, 1), prize(3, 3), ...others] }),
      );
      component.viewMode.set('list');
      fixture.detectChanges();

      buttons()[0].focus();
      press(buttons()[0], 'ArrowDown');
      expect(document.activeElement).toBe(buttons()[2]);
    });

    it('adds the offer in focus with its button, as Enter does', () => {
      render([pickerOffer(1), pickerOffer(2)]);

      cardButton(cards()[1]).click();

      expect(toggled).toEqual([2]);
    });

    it('picks the cards with ← and the list with → on the view toggle, with one Tab stop', () => {
      localStorage.removeItem('tpi.view.marketplace');
      render([pickerOffer(1)]);
      const options = (): HTMLButtonElement[] =>
        Array.from(host().querySelectorAll<HTMLButtonElement>('generic-view-toggle button'));
      fixture.detectChanges();
      expect(options().map(option => option.tabIndex)).toEqual([0, -1]);

      options()[0].focus();
      press(options()[0], 'ArrowRight');
      fixture.detectChanges();
      expect(component.viewMode()).toBe('list');
      expect(document.activeElement).toBe(options()[1]);
      expect(options().map(option => option.tabIndex)).toEqual([-1, 0]);

      press(options()[1], 'ArrowLeft');
      fixture.detectChanges();
      expect(component.viewMode()).toBe('cards');
      expect(document.activeElement).toBe(options()[0]);
      localStorage.removeItem('tpi.view.marketplace');
    });
  });

  describe('cards or list (US-14145 #14228)', () => {
    const storageKey = 'tpi.view.marketplace';
    const toggle = (index: 0 | 1): void => {
      host().querySelectorAll<HTMLButtonElement>('generic-view-toggle button')[index].click();
      fixture.detectChanges();
    };
    const offerCards = (): HTMLElement[] =>
      Array.from(host().querySelectorAll<HTMLElement>('.offer .tpi-offer-card'));

    beforeEach(() => localStorage.removeItem(storageKey));
    afterEach(() => localStorage.removeItem(storageKey));

    it('starts with the cards and switches to one offer per row', () => {
      render([pickerOffer(1), pickerOffer(2)]);
      expect(host().querySelector('.offer-grid')!.classList).not.toContain('is-list');
      expect(offerCards().every(card => !card.classList.contains('tpi-offer-list'))).toBe(true);

      toggle(1);

      expect(host().querySelector('.offer-grid')!.classList).toContain('is-list');
      expect(offerCards().every(card => card.classList.contains('tpi-offer-list'))).toBe(true);
      expect(localStorage.getItem(storageKey)).toBe('list');
    });

    it('opens with the view the professor chose last time', () => {
      localStorage.setItem(storageKey, 'list');
      // The view is read when the step is created: a new step, without the one of `beforeEach`.
      fixture.destroy();
      fixture = TestBed.createComponent(ChestStepPrizesComponent);

      render([pickerOffer(1)]);

      expect(host().querySelector('.offer-grid')!.classList).toContain('is-list');
    });
  });

  it('disables paused offers with a reason while keeping expired and sold-out offers pickable (R11)', () => {
    render([
      pickerOffer(1, { state: 'INACTIVE' }),
      pickerOffer(2, { state: 'EXPIRED' }),
      pickerOffer(3, { soldOut: true }),
    ]);

    expect(cards().map(card => cardButton(card).disabled)).toEqual([true, false, false]);
    expect(cards()[0].textContent).toContain(
      'Oferta pausada: activala para agregarla como premio.',
    );
  });

  it('still allows removing a paused offer that was already saved in the chest (R11)', () => {
    render([pickerOffer(1, { state: 'INACTIVE' })], form({ prizes: [prize(1, 1)] }));

    expect(cardButton(cards()[0]).disabled).toBe(false);
    expect(cardButton(cards()[0]).textContent).toContain('Quitar');
  });

  it(`stops adding at ${MAX_CHEST_PRIZES} prizes but still takes them out`, () => {
    const prizes = Array.from({ length: MAX_CHEST_PRIZES }, (_, i) => prize(i + 1, i + 1));
    render([pickerOffer(1), pickerOffer(500)], form({ prizes }));

    const [picked, other] = cards();
    expect(cardButton(other).disabled).toBe(true);
    expect(cardButton(picked).disabled).toBe(false);
    expect(text()).toContain('Llegaste al máximo de 100 premios.');
  });

  it('says how many times a repeated offer is in a saved draft', () => {
    render([pickerOffer(1)], form({ prizes: [prize(1, 1), prize(2, 1)] }));

    expect(text()).toContain('Está 2 veces en el cofre.');
  });

  describe('filters', () => {
    it('hands the type to the server, and "Todos" clears it', () => {
      render([pickerOffer(1)]);

      component.onTypeFilter('SHIELD');
      expect(picker.itemType()).toBe<ItemType>('SHIELD');

      component.onTypeFilter('');
      expect(picker.itemType()).toBeUndefined();
    });

    it('hands the search to the server and shows what was typed', () => {
      render([pickerOffer(1)]);

      component.onSearch('Escudo básico');
      fixture.detectChanges();

      expect(picker.term()).toBe('Escudo básico');
      expect(component.search()).toBe('Escudo básico');
    });

    it('shows the filtered empty state and clears the filters from it', async () => {
      render([pickerOffer(1)]);
      component.onSearch('nada');
      component.onTypeFilter('LIFE');
      picker.total.set(0);
      fixture.componentRef.setInput('offers', []);
      fixture.detectChanges();

      expect(cards()).toHaveLength(0);
      expect(text()).toContain('No hay resultados con estos filtros');
      expect(text()).not.toContain('El curso no tiene ofertas');

      host().querySelector<HTMLButtonElement>('generic-empty-state generic-button button')!.click();
      // The server is asked again: until it answers, the total is still the filtered one.
      picker.loading.set(true);
      fixture.detectChanges();

      expect(text()).not.toContain('El curso no tiene ofertas');
      expect(picker.term()).toBe('');
      expect(picker.itemType()).toBeUndefined();
      // The button leaves with the empty state: the keyboard goes on from the search.
      await fixture.whenStable();
      expect(document.activeElement).toBe(host().querySelector('generic-search-field input'));
    });
  });

  it('shows the empty state with a way to create an offer when the course has none', () => {
    fixture.componentRef.setInput('createOfferLink', ['/courses', 'c-1', 'market', 'publish']);
    render([]);

    expect(text()).toContain('El curso no tiene ofertas para dar como premio');
    expect(host().querySelector('a[href="/courses/c-1/market/publish"]')).not.toBeNull();
  });

  it('shows the error only once the step is touched', () => {
    render([pickerOffer(1)]);
    expect(host().querySelector('[data-step-error]')).toBeNull();

    fixture.componentRef.setInput('touched', true);
    fixture.detectChanges();

    expect(host().querySelector('[data-step-error]')?.textContent).toContain(
      'Elegí al menos un premio para el cofre.',
    );
  });

  it('shows no grid in a published or deactivated chest, only the line that explains it', () => {
    fixture.componentRef.setInput('isFrozen', true);
    render([pickerOffer(1)], form({ prizes: [prize(1, 1)] }));

    expect(cards()).toHaveLength(0);
    expect(host().querySelector('[role="search"]')).toBeNull();
    expect(text()).toContain(
      'Los premios y pesos de rareza quedan fijos porque este cofre ya fue publicado.',
    );
  });
});
