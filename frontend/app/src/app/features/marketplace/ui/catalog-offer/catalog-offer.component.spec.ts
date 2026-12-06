import { SystemSettingsService } from '../../../../core/config/system-settings/system-settings.service';
import {
  SystemSettingsStub,
  createSystemSettingsStub,
} from '../../../../core/config/system-settings/system-settings.testing';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { spanishI18n } from '../../../../core/i18n/i18n-testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';

import { CourseCatalogManageOffer } from '../../data-access/catalog-manage.models';
import { OfferPublicationState } from '../../data-access/offer-publication';
import { CatalogOfferComponent } from './catalog-offer.component';
import { toCatalogOfferView } from './catalog-offer-view';
import { ShopOffer, toShopOffer } from './shop-offer-view';

const OFFER: CourseCatalogManageOffer = {
  id: 7,
  courseId: 'C1',
  templateId: 'shield',
  itemType: 'SHIELD',
  customName: 'Escudo Arcano',
  coinPrice: 350,
  totalStock: 10,
  availableStock: 4,
  unitsSold: 6,
  icon: { shape: 1, variant: 'default' },
  active: true,
  configuration: {
    itemType: 'SHIELD',
    charges: 2,
    applicableChallenges: 'ALL',
    usableInExams: true,
  },
  effectSummary: 'Absorbe un fallo.',
};

const i18n = spanishI18n();
const format = { date: (): string => '30/11/2026' };

describe('CatalogOfferComponent', () => {
  let fixture: ComponentFixture<CatalogOfferComponent>;

  function render(
    state: OfferPublicationState = 'ACTIVE',
    inputs: Record<string, unknown> = {},
  ): HTMLElement {
    fixture = TestBed.createComponent(CatalogOfferComponent);
    fixture.componentRef.setInput('offer', toCatalogOfferView(i18n, OFFER, state));
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function button(root: HTMLElement, label: string): HTMLButtonElement | undefined {
    return Array.from(root.querySelectorAll<HTMLButtonElement>('button')).find(candidate =>
      candidate.textContent?.trim().startsWith(label),
    );
  }

  /** The ⋮ button of the professor's card. */
  function menuTrigger(root: HTMLElement): HTMLButtonElement | null {
    return root.querySelector<HTMLButtonElement>('generic-dropdown button');
  }

  /** Opens the ⋮ menu (an overlay) and returns its entry that starts with `label`. */
  function menuEntry(root: HTMLElement, label: string): HTMLElement | undefined {
    menuTrigger(root)?.click();
    fixture.detectChanges();
    return Array.from(document.body.querySelectorAll<HTMLElement>('[role="menuitem"]')).find(
      entry => entry.textContent?.trim().startsWith(label),
    );
  }

  /** Renders the offer with another price, as the professor's catalog draws it. */
  function renderPriced(coinPrice: number, view: 'cards' | 'list'): HTMLElement {
    fixture = TestBed.createComponent(CatalogOfferComponent);
    fixture.componentRef.setInput(
      'offer',
      toCatalogOfferView(i18n, { ...OFFER, coinPrice }, 'ACTIVE'),
    );
    fixture.componentRef.setInput('view', view);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  let settings: SystemSettingsStub;

  beforeEach(() => {
    settings = createSystemSettingsStub();
    return TestBed.configureTestingModule({
      imports: [CatalogOfferComponent],
      providers: [provideSpanishI18n(), { provide: SystemSettingsService, useValue: settings }],
    }).compileComponents();
  });

  describe('price', () => {
    // TODO(ui-kit): GenericOfferCard prints the price as a bare number, so the professor's list
    // row loses the thousands grouping the shop card keeps. It needs a formatted-price input.
    it('shows the price in the cards and the list view', () => {
      expect(renderPriced(350, 'cards').querySelector('.price .tpi-num')?.textContent).toContain(
        '350',
      );
      expect(renderPriced(350, 'list').querySelector('.tpi-offer-price')?.textContent).toContain(
        '350',
      );
    });

    it('groups the cards price by thousands, like the student card', () => {
      expect(renderPriced(2000000, 'cards').querySelector('.price .tpi-num')?.textContent).toBe(
        '2.000.000',
      );
    });
  });

  describe('cards view (professor)', () => {
    it('draws the student shop card in manage mode with the offer facts', () => {
      const root = render();

      expect(root.querySelector('app-shop-card')).not.toBeNull();
      expect(root.querySelector('generic-offer-card')).toBeNull();
      const text = root.textContent ?? '';
      expect(text).toContain('Escudo Arcano');
      expect(text).toContain('Escudo');
      expect(text).toContain('Absorbe un fallo.');
      expect(text).toContain('350');
      expect(text).toContain('4 de 10 disponibles');
      expect(text).toContain('6 vendidas');
      expect(text).toContain('Activa');
    });

    it('sells nothing: no buy button and a click on the card does nothing', () => {
      const root = render();
      const bought: number[] = [];
      fixture.componentInstance.buy.subscribe(id => bought.push(id));

      root.querySelector<HTMLElement>('app-shop-card')?.click();

      expect(button(root, 'Comprar')).toBeUndefined();
      expect(bought).toEqual([]);
    });

    it('projects the actions into the card footer: edit and the ⋮ menu', () => {
      const cta = render().querySelector('app-shop-card .cta');

      expect(cta?.textContent).toContain('Editar');
      expect(cta?.querySelector('generic-dropdown')).not.toBeNull();
    });

    it('shows a long name whole, in the heading', () => {
      const name = 'W'.repeat(150);
      fixture = TestBed.createComponent(CatalogOfferComponent);
      fixture.componentRef.setInput('offer', {
        ...toCatalogOfferView(i18n, OFFER, 'ACTIVE'),
        name,
      });

      fixture.detectChanges();

      const title = (fixture.nativeElement as HTMLElement).querySelector('.name');
      expect(title?.tagName).toBe('H3');
      expect(title?.textContent?.trim()).toBe(name);
    });

    it('tells the status in text, never by colour alone', () => {
      for (const [state, label] of [
        ['ACTIVE', 'Activa'],
        ['INACTIVE', 'Pausada'],
        ['EXPIRED', 'Vencida'],
      ] as const) {
        const status = render(state).querySelector('.state');

        expect(status?.textContent?.trim()).toBe(label);
      }
    });

    it('greys the card of an offer that is not on sale', () => {
      expect(render('ACTIVE').querySelector('app-shop-card.is-off')).toBeNull();
      expect(render('INACTIVE').querySelector('app-shop-card.is-off')).not.toBeNull();
    });
  });

  describe('list view', () => {
    it('draws one compact row with the same content', () => {
      const root = render('ACTIVE', { view: 'list' });

      expect(root.querySelector('app-market-item-card')).toBeNull();
      expect(root.querySelector('app-shop-card')).toBeNull();
      expect(root.querySelector('generic-offer-card')).not.toBeNull();
      expect(root.querySelector('.tpi-offer-list')).not.toBeNull();
      const text = root.textContent ?? '';
      expect(text).toContain('Escudo Arcano');
      expect(text).toContain('Absorbe un fallo.');
      expect(text).toContain('350');
      expect(text).toContain('4 de 10 disponibles');
      expect(text).toContain('6 vendidas');
      expect(menuTrigger(root)).not.toBeNull();
    });

    it('introduces the price, and stock with sales, for screen readers', () => {
      const root = render('ACTIVE', { view: 'list' });
      const terms = Array.from(root.querySelectorAll('dt')).map(dt => dt.textContent?.trim());

      expect(terms).toEqual(['Precio', 'Stock y ventas']);
    });
  });

  describe('shop mode', () => {
    const SHOP = toShopOffer(
      i18n,
      {
        id: 7,
        courseId: 'C1',
        templateId: 'shield',
        itemType: 'SHIELD',
        name: 'Escudo Arcano',
        coinPrice: 350,
        limitedStock: true,
        totalStock: 10,
        availableStock: 4,
        configuration: { charges: 2, effectSummary: 'Absorbe un fallo.' },
      },
      1000,
    );

    function renderShop(
      view: 'cards' | 'list',
      overrides: Partial<ShopOffer> = {},
      inputs: Record<string, unknown> = {},
    ): HTMLElement {
      const shop = { ...SHOP, ...overrides };
      fixture = TestBed.createComponent(CatalogOfferComponent);
      fixture.componentRef.setInput('offer', shop.view);
      fixture.componentRef.setInput('mode', 'shop');
      fixture.componentRef.setInput('view', view);
      fixture.componentRef.setInput('soldOut', shop.soldOut);
      fixture.componentRef.setInput('unavailable', shop.unavailable);
      fixture.componentRef.setInput('lack', shop.lack);
      for (const [name, value] of Object.entries(inputs)) {
        fixture.componentRef.setInput(name, value);
      }
      fixture.detectChanges();
      return fixture.nativeElement as HTMLElement;
    }

    it('shows the publication expiry in the shop row when the offer has one', () => {
      const expiring = toShopOffer(
        i18n,
        {
          id: 8,
          courseId: 'C1',
          templateId: 'shield',
          itemType: 'SHIELD',
          name: 'Escudo Arcano',
          coinPrice: 350,
          limitedStock: false,
          configuration: { charges: 2, effectSummary: 'Absorbe un fallo.' },
          publicationExpiresAt: '2026-11-30T23:59:59Z',
        },
        1000,
        format,
      );

      const text = renderShop('list', expiring).textContent ?? '';

      expect(text).toContain('Disponible hasta 30/11/2026');
    });

    for (const view of ['cards', 'list'] as const) {
      describe(`in the ${view} view`, () => {
        it('shows the type, name, effect, price and stock, and no professor facts', () => {
          const root = renderShop(view);
          const text = root.textContent ?? '';

          expect(text).toContain('Escudo Arcano');
          expect(text).toContain('Escudo');
          expect(text).toContain('Absorbe un fallo.');
          expect(text).toContain('350');
          expect(text).toContain('4 de 10 disponibles');
          expect(text).not.toContain('vendidas');
          expect(text).not.toContain('Activa');
          expect(text).not.toContain('Pausada');
        });

        it('buys through "Comprar", named after its offer, and emits the offer id', () => {
          const root = renderShop(view);
          const bought: number[] = [];
          fixture.componentInstance.buy.subscribe(id => bought.push(id));

          const buy = button(root, 'Comprar');
          expect(buy?.getAttribute('aria-label')).toBe('Comprar Escudo Arcano');
          expect(buy?.disabled).toBe(false);
          buy?.click();

          expect(bought).toEqual([7]);
          expect(root.querySelectorAll('button').length).toBe(1);
        });

        it('offers a disabled "Agotada" instead of buying when it is sold out', () => {
          const root = renderShop(view, { soldOut: true });
          const bought: number[] = [];
          fixture.componentInstance.buy.subscribe(id => bought.push(id));

          const sold = button(root, 'Agotada');
          expect(sold?.disabled).toBe(true);
          expect(button(root, 'Comprar')).toBeUndefined();
          sold?.click();
          expect(bought).toEqual([]);
        });

        it('says how many coins are missing and disables "Comprar"', () => {
          const root = renderShop(view, { lack: 250 });

          expect(root.textContent).toContain('Te faltan 250 monedas');
          expect(button(root, 'Comprar')?.disabled).toBe(true);
        });

        it('offers a disabled "No disponible" for an unavailable offer, never buying', () => {
          const root = renderShop(view, { unavailable: true });
          const bought: number[] = [];
          fixture.componentInstance.buy.subscribe(id => bought.push(id));

          const disabled = button(root, 'No disponible');
          expect(disabled?.disabled).toBe(true);
          expect(button(root, 'Comprar')).toBeUndefined();
          expect(root.textContent).not.toContain('Te falta');
          disabled?.click();
          expect(bought).toEqual([]);
        });

        it('explains in the name of the disabled "Comprar" why it is disabled', () => {
          const root = renderShop(view, { lack: 250 });

          expect(button(root, 'Comprar')?.getAttribute('aria-label')).toBe(
            'Comprar Escudo Arcano, te faltan 250 monedas',
          );
        });

        it('says "moneda" when one coin is missing', () => {
          expect(renderShop(view, { lack: 1 }).textContent).toContain('Te falta 1 moneda');
        });

        it('shows "Curso cerrado" disabled when the course is closed', () => {
          const root = renderShop(view, {}, { courseClosed: true });

          expect(button(root, 'Curso cerrado')?.disabled).toBe(true);
          expect(button(root, 'Comprar')).toBeUndefined();
        });
      });
    }

    it('introduces its only fact as "Stock" for screen readers, not "Dato"', () => {
      const terms = Array.from(renderShop('cards').querySelectorAll('dt')).map(dt =>
        dt.textContent?.trim(),
      );

      expect(terms).toEqual(['Precio', 'Stock']);
    });

    it('lays the list row out with fixed tracks and no sold column', () => {
      const root = renderShop('list');

      expect(root.querySelector('.row.is-shop')).not.toBeNull();
      expect(root.querySelectorAll('.row .facts dd').length).toBe(2);
    });
  });

  for (const view of ['cards', 'list'] as const) {
    describe(`actions in the ${view} view`, () => {
      it('pauses an active offer and activates a paused one, from the ⋮ menu', () => {
        expect(menuEntry(render('ACTIVE', { view }), 'Pausar')).toBeDefined();
        expect(menuEntry(render('INACTIVE', { view }), 'Activar')).toBeDefined();
      });

      it('emits the offer id on toggle and edit', () => {
        const root = render('ACTIVE', { view });
        const toggled: number[] = [];
        const edited: number[] = [];
        fixture.componentInstance.toggleActive.subscribe(id => toggled.push(id));
        fixture.componentInstance.edit.subscribe(id => edited.push(id));

        menuEntry(root, 'Pausar')?.click();
        button(root, 'Editar')?.click();

        expect(toggled).toEqual([7]);
        expect(edited).toEqual([7]);
      });

      it('offers no activation for an expired offer, only editing', () => {
        const root = render('EXPIRED', { view });

        expect(menuTrigger(root)).toBeNull();
        expect(button(root, 'Editar')).toBeDefined();
        expect(root.textContent).toContain('Vencida');
      });

      it('names every action after its offer, so identical labels stay tellable apart', () => {
        for (const state of ['ACTIVE', 'INACTIVE'] as const) {
          const names = Array.from(render(state, { view }).querySelectorAll('button')).map(
            candidate => candidate.getAttribute('aria-label'),
          );

          expect(names).toEqual(['Editar Escudo Arcano', 'Más acciones de Escudo Arcano']);
        }
      });

      it('disables both actions while a change is in flight', () => {
        const root = render('ACTIVE', { view, busy: true });

        expect(menuTrigger(root)?.getAttribute('aria-disabled')).toBe('true');
        expect(button(root, 'Editar')?.disabled).toBe(true);
      });

      it('shows no actions at all when read-only', () => {
        const root = render('ACTIVE', { view, readOnly: true });

        expect(root.querySelectorAll('button').length).toBe(0);
        expect(root.textContent).toContain('Escudo Arcano');
      });
    });
  }
});
