import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n, spanishI18n } from '../../../../core/i18n/i18n-testing';
import { MarketplaceOffer } from '../../data-access/marketplace.models';
import { CatalogOfferView } from '../catalog-offer/catalog-offer-view';
import { toShopOffer } from '../catalog-offer/shop-offer-view';
import { MarketItemCardComponent } from '../market-item-card/market-item-card.component';
import { ShopOfferCardComponent } from './shop-offer-card.component';

const OFFER: MarketplaceOffer = {
  id: 1,
  courseId: 'COURSE_PROG4_2026',
  templateId: 'tpl-shield-base',
  itemType: 'SHIELD',
  name: 'Escudo protector',
  coinPrice: 350,
  limitedStock: true,
  availableStock: 4,
  active: true,
  status: 'ACTIVE',
};

const i18n = spanishI18n();
const VIEW: CatalogOfferView = toShopOffer(i18n, OFFER, undefined).view;
const SOLD_OUT: CatalogOfferView = toShopOffer(
  i18n,
  { ...OFFER, availableStock: 0 },
  undefined,
).view;
const UNLIMITED: CatalogOfferView = toShopOffer(
  i18n,
  { ...OFFER, limitedStock: false, availableStock: undefined },
  undefined,
).view;
const AI_CREDITS_UNKNOWN: CatalogOfferView = toShopOffer(
  i18n,
  {
    ...OFFER,
    itemType: 'AI_CREDITS',
    configuration: { creditsQuantity: 50, packagesAvailable: null },
  },
  undefined,
).view;

describe('ShopOfferCardComponent', () => {
  let fixture: ComponentFixture<ShopOfferCardComponent>;

  function render(inputs: Record<string, unknown> = {}, offer = VIEW): HTMLElement {
    fixture = TestBed.createComponent(ShopOfferCardComponent);
    fixture.componentRef.setInput('offer', offer);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function buyButton(root: HTMLElement): HTMLButtonElement {
    return root.querySelector<HTMLButtonElement>('.cta button, .tpi-offer-cta button')!;
  }

  function notes(root: HTMLElement): string {
    return Array.from(root.querySelectorAll('.card-notes .info'))
      .map(note => note.textContent?.replace(/\s+/g, ' ').trim())
      .join(' ');
  }

  beforeEach(() =>
    TestBed.configureTestingModule({
      imports: [ShopOfferCardComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents(),
  );

  describe('offer name', () => {
    function nameLink(root: HTMLElement): HTMLAnchorElement | null {
      return root.querySelector<HTMLAnchorElement>('.item-name a, .tpi-offer-name a');
    }

    function openBuy(root: HTMLElement): HTMLButtonElement | null {
      return root.querySelector<HTMLButtonElement>('button.open-buy');
    }

    function nameText(root: HTMLElement): string | undefined {
      return root.querySelector('.item-name, .tpi-offer-name')?.textContent?.trim();
    }

    it('opens the purchase from an overlay button outside the name of an offer that can be bought', () => {
      const root = render();
      const bought = vi.fn();
      fixture.componentInstance.buy.subscribe(bought);

      const overlay = openBuy(root);
      // The overlay has no visible text and sits outside the heading.
      expect(overlay?.textContent?.trim()).toBe('');
      expect(overlay?.closest('.item-name, .tpi-offer-name')).toBeNull();
      // The name of the control starts with what it does and keeps the offer name.
      expect(overlay?.getAttribute('aria-label')).toBe('Comprar Escudo protector');
      expect(nameLink(root)).toBeNull();
      overlay?.click();
      expect(bought).toHaveBeenCalledTimes(1);
    });

    for (const view of ['cards', 'list'] as const) {
      it(`opens the purchase once from the overlay in the ${view} view`, () => {
        const root = render({ view });
        const bought = vi.fn();
        fixture.componentInstance.buy.subscribe(bought);

        expect(root.querySelectorAll('.open-buy')).toHaveLength(1);
        expect(openBuy(root)?.closest('.item-name, .tpi-offer-name')).toBeNull();
        expect(openBuy(root)?.getAttribute('aria-label')).toBe('Comprar Escudo protector');
        openBuy(root)?.click();

        expect(bought).toHaveBeenCalledTimes(1);
      });

      it(`keeps the clamped effect readable on hover over the overlay in the ${view} view`, () => {
        const root = render({ view }, { ...VIEW, effect: 'Absorbs two hits' });

        expect(openBuy(root)?.getAttribute('title')).toBe('Escudo protector\nAbsorbs two hits');
      });

      it(`titles the overlay with the name alone when the offer has no effect in the ${view} view`, () => {
        const root = render({ view }, { ...VIEW, effect: '' });

        expect(openBuy(root)?.getAttribute('title')).toBe('Escudo protector');
      });

      it(`draws the overlay before the buy button in the ${view} view`, () => {
        const root = render({ view });
        const follows = openBuy(root)!.compareDocumentPosition(buyButton(root));

        expect(follows & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
      });
    }

    const VIEWS: readonly (readonly [string, Record<string, unknown>])[] = [
      ['cards', {}],
      ['list', { view: 'list' }],
    ];

    for (const [label, inputs] of VIEWS) {
      it(`renders the name with the same markup, buyable or not (${label})`, () => {
        const nameOf = (extra: Record<string, unknown>): Element | null => {
          const root = render({ ...inputs, ...extra });
          return root.querySelector('.item-name, .tpi-offer-name');
        };

        const buyable = nameOf({});
        const buyableHtml = buyable?.innerHTML.replace(/<!--.*?-->/g, '').trim();
        const buyableText = buyable?.textContent?.trim();
        const buyableTag = buyable?.tagName;
        const blocked = nameOf({ soldOut: true });
        const blockedHtml = blocked?.innerHTML.replace(/<!--.*?-->/g, '').trim();

        expect(buyableText).toBe('Escudo protector');
        expect(blockedHtml).toBe(buyableHtml);
        expect(blocked?.tagName).toBe(buyableTag);
        expect(buyable?.querySelector('button, a')).toBeNull();
      });
    }

    const BLOCKED: readonly (readonly [string, Record<string, unknown>])[] = [
      ['the course is closed', { courseClosed: true }],
      ['it is sold out', { soldOut: true }],
      ['the lives are at the maximum', { maxLivesReached: true }],
      ['the lives would exceed the maximum', { livesRoom: 1 }],
      ['it is not on sale', { unavailable: true }],
      ['the coins do not reach', { lack: 50 }],
    ];

    for (const view of ['cards', 'list'] as const) {
      for (const [reason, blocked] of BLOCKED) {
        it(`shows the name as plain text, with no link or click, when ${reason} (${view})`, () => {
          const root = render({ view, ...blocked });
          const bought = vi.fn();
          fixture.componentInstance.buy.subscribe(bought);

          expect(nameLink(root)).toBeNull();
          expect(openBuy(root)).toBeNull();
          expect(root.querySelector('.item-name button, .tpi-offer-name button')).toBeNull();
          expect(nameText(root)).toBe('Escudo protector');
          root.querySelector<HTMLElement>('.item-name, .tpi-offer-name')?.click();
          expect(bought).not.toHaveBeenCalled();
        });
      }
    }

    it('marks only a buyable card as interactive, so the others do not lift on hover', () => {
      const interactive = (inputs: Record<string, unknown>): boolean => {
        render(inputs);
        const shell = fixture.debugElement.query(By.directive(MarketItemCardComponent))
          .componentInstance as MarketItemCardComponent;
        return shell.interactive();
      };

      expect(interactive({})).toBe(true);
      expect(interactive({ soldOut: true })).toBe(false);
      expect(interactive({ lack: 50 })).toBe(false);
    });
  });

  describe('buy button', () => {
    it('is enabled and named after the offer when the coins reach', () => {
      const button = buyButton(render());

      expect(button.textContent?.trim()).toBe('Comprar');
      expect(button.disabled).toBe(false);
      expect(button.getAttribute('aria-label')).toBe('Comprar Escudo protector');
    });

    it('tells the parent to buy', () => {
      const bought = vi.fn();
      const root = render();
      fixture.componentInstance.buy.subscribe(bought);

      buyButton(root).click();

      expect(bought).toHaveBeenCalledTimes(1);
    });

    it.each(['cards', 'list'] as const)(
      'emits exactly one buy when Comprar is clicked (%s)',
      view => {
        const bought = vi.fn();
        const root = render({ view });
        fixture.componentInstance.buy.subscribe(bought);

        buyButton(root).click();

        expect(bought).toHaveBeenCalledTimes(1);
      },
    );

    it('stays in place, disabled, with the coins missing as the reason', () => {
      const root = render({ lack: 50 });

      expect(buyButton(root).disabled).toBe(true);
      expect(buyButton(root).getAttribute('aria-label')).toBe(
        'Comprar Escudo protector, te faltan 50 monedas',
      );
      expect(notes(root)).toContain('Te faltan 50 monedas');
    });

    it('says "Te falta 1 moneda" in singular', () => {
      expect(notes(render({ lack: 1 }))).toContain('Te falta 1 moneda');
    });

    it('does not buy while disabled', () => {
      const bought = vi.fn();
      const root = render({ lack: 50 });
      fixture.componentInstance.buy.subscribe(bought);

      buyButton(root).click();

      expect(bought).not.toHaveBeenCalled();
    });

    it.each([
      ['soldOut', 'Agotada', true],
      ['unavailable', 'No disponible', true],
      ['courseClosed', 'Curso cerrado', true],
      ['maxLivesReached', 'Máximo de vidas', true],
      ['livesRoom', 'Supera el máximo', 2],
    ])(
      'is a disabled "%s" label that never buys, whatever the coins say',
      (input, label, value) => {
        const bought = vi.fn();
        const root = render({ lack: 50, [input]: value });
        fixture.componentInstance.buy.subscribe(bought);

        buyButton(root).click();

        expect(buyButton(root).textContent?.trim()).toBe(label);
        expect(buyButton(root).disabled).toBe(true);
        expect(notes(root)).not.toContain('Te faltan');
        expect(bought).not.toHaveBeenCalled();
      },
    );
  });

  describe('notes', () => {
    it('shows the max lives notice instead of the stock when maxLivesReached is true', () => {
      const root = render({ maxLivesReached: true });
      expect(notes(root)).toBe('Ya tenés el máximo de vidas de este curso');
    });

    it('says how many lives are left to the maximum instead of the stock', () => {
      expect(notes(render({ livesRoom: 1 }))).toBe('Solo te falta 1 vida para el máximo');
      expect(notes(render({ livesRoom: 2 }))).toBe('Solo te faltan 2 vidas para el máximo');
    });

    it('shows the stock when it is limited', () => {
      expect(notes(render())).toBe('4 disponibles');
    });

    it('says the stock is unlimited', () => {
      expect(notes(render({}, UNLIMITED))).toBe('Stock ilimitado');
    });

    it.each(['cards', 'list'] as const)(
      'shows the lives notice, not "Stock ilimitado", when the lives cap applies (%s)',
      view => {
        const status = (inputs: Record<string, unknown>): string => {
          const root = render({ view, ...inputs }, UNLIMITED);
          return (root.querySelector('.card-notes, .row-status')?.textContent ?? '')
            .replace(/\s+/g, ' ')
            .trim();
        };

        expect(status({ maxLivesReached: true })).toContain('Ya tenés el máximo de vidas');
        expect(status({ maxLivesReached: true })).not.toContain('Stock ilimitado');
        expect(status({ livesRoom: 2 })).toContain('Solo te faltan 2 vidas para el máximo');
        expect(status({ livesRoom: 2 })).not.toContain('Stock ilimitado');
        expect(status({})).toContain('Stock ilimitado');
      },
    );

    it('says "Agotado" on the button of a sold-out AI credits package, like its stock line', () => {
      const offer = toShopOffer(
        i18n,
        {
          ...OFFER,
          itemType: 'AI_CREDITS',
          limitedStock: false,
          availableStock: undefined,
          configuration: { packagesAvailable: 0 },
        },
        undefined,
      );
      const root = render({ soldOut: true }, offer.view);

      expect(notes(root)).toBe('Agotado');
      expect(buyButton(root).textContent?.trim()).toBe('Agotado');
    });

    it('says "Agotada" in the notes and on the disabled button when it is sold out', () => {
      const root = render({ soldOut: true }, SOLD_OUT);

      expect(notes(root)).toBe('Agotada');
      expect(buyButton(root).textContent?.trim()).toBe('Agotada');
      expect(buyButton(root).disabled).toBe(true);
    });

    it.each(['cards', 'list'] as const)(
      'tells only the blocking reason, "Agotada", for a sold-out offer at max lives (A19, %s)',
      view => {
        const root = render({ view, soldOut: true, maxLivesReached: true }, SOLD_OUT);
        const status = root.querySelector('.card-notes, .row-status')?.textContent;

        expect(status).not.toContain('Ya tenés el máximo de vidas');
        expect(buyButton(root).textContent?.trim()).toBe('Agotada');
        expect(buyButton(root).disabled).toBe(true);
      },
    );

    it('keeps the publication expiry in the footer, never in the notes', () => {
      for (const offer of [VIEW, UNLIMITED]) {
        const root = render({}, { ...offer, publicationExpiry: 'Disponible hasta 30/11/2026' });

        expect(notes(root)).not.toContain('Disponible hasta');
        expect(root.querySelector('.item-foot .expiry')?.textContent?.trim()).toBe(
          'Disponible hasta 30/11/2026',
        );
      }
    });

    it('shows the deal deadline alongside stock only within 24 hours', () => {
      const soon = render({ discount: { was: 500, endsInHours: 24 } });
      expect(notes(soon)).toBe('4 disponibles Termina en 24 h');

      const later = render({ discount: { was: 500, endsInHours: 25 } });
      expect(notes(later)).toBe('4 disponibles');
    });

    it('shows the deadline and the coins missing together', () => {
      const root = render({ lack: 50, discount: { was: 500, endsInHours: 3 } });

      expect(notes(root)).toBe('4 disponibles Termina en 3 h Te faltan 50 monedas');
    });
  });

  describe('discount', () => {
    it('is absent by default: no badge, no old price', () => {
      const root = render();

      expect(root.querySelector('.card-deal')).toBeNull();
      expect(root.querySelector('del')).toBeNull();
    });

    it('labels the optional information and strikes the old price', () => {
      const root = render({ discount: { was: 700, endsInHours: 48 } });

      expect(root.querySelector('.card-deal')?.textContent?.trim()).toBe('-50%');
      expect(root.querySelector('del')?.textContent?.trim()).toBe('700');
    });
  });

  describe('list states', () => {
    it('does not call AI credits available when the LLM quota is unknown', () => {
      const root = render({ view: 'list' }, AI_CREDITS_UNKNOWN);
      const state = root.querySelector('.row-status')?.textContent?.replace(/\s+/g, ' ').trim();

      expect(state).toContain('Cupo de paquetes sin informar');
      expect(root.querySelector('.row-status generic-badge')).toBeNull();
      expect(buyButton(root).disabled).toBe(false);
    });

    it.each([
      [{}, 'Disponible', false],
      [{ discount: { was: 700, endsInHours: 48 } }, '50% OFF', false],
      [{ lack: 913240 }, 'Te faltan 913.240 monedas', true],
      [{ lack: 26, discount: { was: 700, endsInHours: 3 } }, 'Te faltan 26 monedas', true],
    ])(
      'groups optional states and preserves purchase restrictions: %j',
      (inputs, text, disabled) => {
        const root = render({ view: 'list', ...inputs });
        const state = root.querySelector('.row-status')?.textContent?.replace(/\s+/g, ' ').trim();
        expect(root.textContent?.replace(/\s+/g, ' ')).toContain(text);
        expect(state).toContain(text);
        expect(state).toContain('4 disponibles');
        expect(buyButton(root).disabled).toBe(disabled);
        expect(root.querySelector('.bottom .lack')).toBeNull();
        if ('discount' in inputs) {
          expect(state).toContain('50% OFF');
          expect(root.querySelector('del')?.textContent?.trim()).toBe('700');
        }
      },
    );

    it('says "Agotada" in the row status and disables the button when it is sold out', () => {
      const root = render({ view: 'list', soldOut: true, lack: 50 }, SOLD_OUT);
      const state = root.querySelector('.row-status')?.textContent?.replace(/\s+/g, ' ').trim();

      expect(state).toContain('Agotada');
      expect(state).not.toContain('Disponible');
      expect(state).not.toContain('Te faltan');
      expect(buyButton(root).textContent?.trim()).toBe('Agotada');
      expect(buyButton(root).disabled).toBe(true);
    });

    it.each([
      [{ maxLivesReached: true }, 'Ya tenés el máximo de vidas de este curso', 'Máximo de vidas'],
      [{ livesRoom: 1 }, 'Solo te falta 1 vida para el máximo', 'Supera el máximo'],
    ])('says why the lives cap blocks the row: %j', (inputs, reason, label) => {
      const root = render({ view: 'list', ...inputs });
      const state = root.querySelector('.row-status')?.textContent?.replace(/\s+/g, ' ').trim();

      expect(state).toContain(reason);
      expect(state).not.toContain('Disponible');
      expect(state).not.toContain('4 disponibles');
      expect(buyButton(root).textContent?.trim()).toBe(label);
      expect(buyButton(root).disabled).toBe(true);
    });

    it('keeps the full long name accessible and the expiry beside the price', () => {
      const name = 'Escudo protector con un nombre extraordinariamente largo '.repeat(2);
      const root = render(
        { view: 'list' },
        { ...VIEW, name, publicationExpiry: 'Disponible hasta 30/11/2026' },
      );
      expect(root.querySelector('.tpi-offer-name')?.getAttribute('title')).toBe(name);
      expect(root.querySelector('.bottom .expiry')?.textContent).toContain('30/11/2026');
      expect(root.querySelector('.expiry generic-icon')).not.toBeNull();
    });
  });

  describe('views', () => {
    it('shows the type as a small chip above the name in the card', () => {
      const root = render();

      expect(root.querySelector('.item-badges generic-badge')?.textContent?.trim()).toBe('Escudo');
      expect(root.querySelector('.tpi-offer-meta')).toBeNull();
      expect(root.querySelector('.density-compact')).not.toBeNull();
    });

    it('draws a row in the list view', () => {
      const root = render({ view: 'list' });

      expect(root.querySelector('.is-row')).not.toBeNull();
      expect(root.querySelector('app-market-item-card')).toBeNull();
      expect(root.querySelector('.tpi-offer-meta')).not.toBeNull();
    });
  });
});
