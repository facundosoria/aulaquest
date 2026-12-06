import { BackendAccountState } from '../../../accounting/data-access/accounting-http/backend-accounting.dto';
import { provideMarketHeaderTesting } from '../../../../testing/market-header.testing';
import { HttpErrorResponse } from '@angular/common/http';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';

import { Observable, Subject, TimeoutError, of, throwError } from 'rxjs';
import { MockInstance, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n, spanishI18n } from '../../../../core/i18n/i18n-testing';
import { MascotVisibilityService } from '../../../../core/mascot/mascot-visibility.service';
import type { MascotKind } from '../../../../core/mascot/mascot.models';
import { LoggerService } from '../../../../core/logger/logger.service';
import { Role } from '../../../../core/models/auth.model';
import {
  ApiError,
  ProblemDetails,
  problemTypeSlug,
} from '../../../../core/models/problem-details.model';
import { ToastService } from '../../../../core/services/toast.service';
import { WalletFlightService } from '../../../../core/layout/wallet-flight/wallet-flight.service';
import { TokenStoreService } from '../../../../core/services/token-store.service';
import { meWithRole } from '../../../../testing/me-with-role.testing';
import { elementOf } from '../../../../testing/dom.testing';

import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import { CourseWallet } from '../../data-access/market-header-data.service';
import { MarketplaceOffer } from '../../data-access/marketplace.models';
import { ManageMarketFrameComponent } from '../../ui/manage-market-frame/manage-market-frame.component';
import { MarketplaceService, StorefrontQuery } from '../../data-access/marketplace.service';
import { fakeStorefront } from '../../data-access/catalog-page.testing';
import { MARKET_LIST_POLL_MS } from '../../data-access/market-list-live-refresh';
import { SEARCH_DEBOUNCE_MS } from '../../data-access/catalog-paging';
import { PURCHASE_ERROR_KEYS } from '../../data-access/orders.errors';
import { normalizeCatalogSearch } from '../../data-access/catalog-search';
import { CreateOrderRequest, CreateOrderResponse } from '../../data-access/orders.models';
import { OrderTrackingService } from '../../data-access/order-tracking.service';
import { RobotSkinOwnershipService } from '../../data-access/robot-skin-ownership.service';

import { OrderStatus, OrderStatusEvent } from '../../data-access/order-status.models';
import { NotificationSoundEngineService } from '../../../../core/services/notification-sound-engine.service';
import { MechanicSound } from '../../../../core/services/mechanic-sound';
import { OrdersService } from '../../data-access/orders.service';
import { StudentOrderDetail } from '../../data-access/student-orders.models';
import {
  CatalogPageComponent,
  PURCHASE_SUCCESS_AUTO_CLOSE_MS,
  catalogErrorMessage,
} from './catalog-page.component';

const trackingStub = {
  event: signal<OrderStatusEvent | null>(null),
  interrupted: signal(false),
  start: vi.fn((event: OrderStatusEvent) => trackingStub.event.set(event)),
  retry: vi.fn(),
  reset: vi.fn(() => trackingStub.event.set(null)),
};
/** Builds the ApiError that authInterceptor throws for a problem+json response. */
function apiError(
  slug: string,
  status: number,
  detail = 'detail',
  extra?: { code?: string; params?: Record<string, unknown> },
): ApiError {
  const problem: ProblemDetails & { code?: string; params?: Record<string, unknown> } = {
    type: `https://tpi.utn.frc/errors/${slug}`,
    title: 'Error',
    status,
    detail,
    instance: '/api/market/courses/COURSE_PROG4_2026/catalog',
    requestId: 'request-1',
    ...extra,
  };
  return new ApiError(problem, problemTypeSlug(problem));
}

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

/** Cohort context double: the hub header shows this course name. */
const courseClosed = signal(false);
const courseMarketContextStub: Pick<
  CourseMarketContextService,
  'courseName' | 'courseClosed' | 'canSeeOwnInventory'
> = {
  courseName: () => signal<string | null>('Comisión 3K1'),
  courseClosed: () => courseClosed,
  canSeeOwnInventory: signal(true),
};

const reloadAccount = vi.fn();
const i18n = spanishI18n();
let walletFlightSpy: ReturnType<typeof vi.fn>;

describe('catalogErrorMessage', () => {
  it('explains a role that cannot open the student storefront', () => {
    expect(catalogErrorMessage(i18n, apiError('access-denied', 403))).toContain(
      'Tu rol no tiene acceso a la vitrina de alumnos',
    );
  });

  it('asks to try later when Tienda is unavailable', () => {
    expect(catalogErrorMessage(i18n, apiError('service-unavailable', 503))).toBe(
      'La tienda no está disponible en este momento. Probá más tarde.',
    );
  });

  it('uses a safe fallback for unknown failures', () => {
    expect(catalogErrorMessage(i18n, new Error('network'))).toBe(
      'No pudimos abrir la vitrina. Volvé a intentarlo.',
    );
  });
});

describe('normalizeCatalogSearch', () => {
  it('preserves the Spanish ñ while ignoring vowel accents', () => {
    expect(normalizeCatalogSearch('NIÑO ÉPICO')).toBe('niño epico');
    expect(normalizeCatalogSearch('niño')).not.toBe(normalizeCatalogSearch('nino'));
  });

  it('ignores case, surrounding whitespace and Spanish accents', () => {
    expect(normalizeCatalogSearch('  ÍTEM ÉPICO  ')).toBe('item epico');
  });
});

describe('CatalogPageComponent with Enrollment Checks (US-1036 · Task #1041)', () => {
  let fixture: ComponentFixture<CatalogPageComponent>;
  let component: CatalogPageComponent;

  const mockValue = signal<MarketplaceOffer[] | undefined>(undefined);
  const mockIsLoading = signal(false);
  const mockError = signal<unknown>(undefined);
  const reloadSpy = vi.fn();
  const reloadTotalSpy = vi.fn();
  const wallet = signal<CourseWallet | null | undefined>(undefined);
  const accountState = signal<BackendAccountState | undefined>(undefined);

  /** A storefront that answers like the server over `mockValue`. */
  const fakeMarketplaceService = fakeStorefront(mockValue, {
    isLoading: mockIsLoading.asReadonly(),
    error: mockError.asReadonly(),
    reload: reloadSpy,
    reloadTotal: reloadTotalSpy,
  });

  function element(): HTMLElement {
    return elementOf(fixture);
  }

  /** Opens the store's filters popover and returns its panel (rendered in the overlay). */
  function filters(): HTMLElement {
    const frame = fixture.debugElement.query(By.directive(ManageMarketFrameComponent));
    (frame.componentInstance as ManageMarketFrameComponent).filtersOpen.set(true);
    fixture.detectChanges();
    const panel = document.body.querySelector<HTMLElement>('.filters-panel');
    if (!panel) throw new Error('Filters panel not found');
    return panel;
  }

  function text(selector: string): string {
    return element().querySelector(selector)?.textContent?.replace(/\s+/g, ' ').trim() ?? '';
  }

  function cards(): NodeListOf<HTMLElement> {
    return element().querySelectorAll<HTMLElement>('app-shop-card, app-shop-offer-card');
  }

  function names(): string[] {
    return Array.from(cards()).map(
      card => card.querySelector('.item-name, .tpi-offer-name, h3')?.textContent?.trim() ?? '',
    );
  }

  function buttonLabelled(label: string): HTMLButtonElement | undefined {
    return Array.from(element().querySelectorAll<HTMLButtonElement>('button')).find(
      candidate => candidate.getAttribute('aria-label') === label,
    );
  }

  function buttonText(label: string): HTMLButtonElement | undefined {
    return Array.from(element().querySelectorAll<HTMLButtonElement>('button')).find(candidate =>
      candidate.textContent?.trim().startsWith(label),
    );
  }

  function search(query: string): void {
    const input = element().querySelector<HTMLInputElement>('generic-search-field input');
    if (!input) throw new Error('Search input not found');
    input.value = query;
    input.dispatchEvent(new Event('input', { bubbles: true }));
    // The term reaches the server once the typing stops: let that moment pass.
    vi.useFakeTimers();
    try {
      fixture.detectChanges();
      vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS);
    } finally {
      vi.useRealTimers();
    }
    fixture.detectChanges();
  }

  function coins(amount: number): void {
    wallet.set({ available: amount, reserved: 0 });
    fixture.detectChanges();
  }

  function manyOffers(count: number): MarketplaceOffer[] {
    return Array.from({ length: count }, (_, index) => ({
      ...OFFER,
      id: index + 1,
      name: `Oferta ${index + 1}`,
      coinPrice: 10,
    }));
  }

  beforeEach(async () => {
    localStorage.clear();
    courseClosed.set(false);
    mockValue.set(undefined);
    mockIsLoading.set(false);
    mockError.set(undefined);
    wallet.set(undefined);
    accountState.set(undefined);
    reloadAccount.mockClear();
    walletFlightSpy = vi.fn();
    reloadSpy.mockReset();
    reloadTotalSpy.mockReset();

    await TestBed.configureTestingModule({
      imports: [CatalogPageComponent],
      providers: [
        provideMarketHeaderTesting(wallet, reloadAccount, {
          value: accountState,
          isLoading: signal(false),
          error: signal(undefined),
        }),
        provideSpanishI18n(),
        provideRouter([]),
        {
          provide: MarketplaceService,
          useValue: fakeMarketplaceService,
        },
        { provide: OrdersService, useValue: { createOrder: vi.fn(), cancelOrder: vi.fn() } },
        { provide: CourseMarketContextService, useValue: courseMarketContextStub },
      ],
    })
      .overrideComponent(CatalogPageComponent, {
        set: {
          providers: [
            provideMarketHeaderTesting(wallet, reloadAccount, {
              value: accountState,
              isLoading: signal(false),
              error: signal(undefined),
            }),
            provideSpanishI18n(),
            { provide: OrderTrackingService, useValue: trackingStub },
            RobotSkinOwnershipService,
          ],
        },
      })
      .compileComponents();

    fixture = TestBed.createComponent(CatalogPageComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('courseId', 'COURSE_PROG4_2026');
  });

  describe('head', () => {
    it('opens the same real purchase from the showcase without a duplicate market header', () => {
      mockValue.set(manyOffers(8));
      fixture.componentRef.setInput('showcase', true);
      fixture.detectChanges();
      expect(element().querySelector('app-course-market-header')).toBeNull();
      expect(element().querySelector('.showcase-heading a')).toBeNull();
      expect(cards().length).toBe(6);
      element().querySelector<HTMLButtonElement>('app-shop-card button')!.click();
      fixture.detectChanges();
      expect(component.selectedOffer()?.id).toBe(OFFER.id);
      expect(component.isConfirmOpen()).toBe(true);
    });

    it('shows at most six offers in the showcase, with no pager and no store controls', () => {
      mockValue.set(manyOffers(8));
      fixture.componentRef.setInput('showcase', true);
      fixture.detectChanges();

      expect(element().querySelector('.showcase-heading h2')?.textContent?.trim()).toBe(
        'Ofertas imperdibles',
      );
      expect(element().querySelector('.toolbar-card')).toBeNull();
      expect(element().querySelector('generic-view-toggle')).toBeNull();
      expect(element().querySelector('.filters')).toBeNull();
      expect(element().querySelector('generic-pagination')).toBeNull();
      expect(element().querySelector('.showcase-heading a')).toBeNull();
      expect(element().querySelector('.offers')?.getAttribute('data-view')).toBe('cards');
      expect(element().querySelectorAll('app-shop-card .shop-card').length).toBe(6);
      expect(names()).toEqual([
        'Oferta 1',
        'Oferta 2',
        'Oferta 3',
        'Oferta 4',
        'Oferta 5',
        'Oferta 6',
      ]);
    });

    it('shows every offer of the showcase when there are six or fewer, still without a pager', () => {
      mockValue.set(manyOffers(4));
      fixture.componentRef.setInput('showcase', true);
      fixture.detectChanges();

      expect(cards().length).toBe(4);
      expect(element().querySelector('generic-pagination')).toBeNull();
    });

    it('opens the purchase straight from a click on a showcase offer', () => {
      mockValue.set(manyOffers(2));
      fixture.componentRef.setInput('showcase', true);
      fixture.detectChanges();

      cards()[1].click();
      fixture.detectChanges();

      expect(fixture.componentInstance.isConfirmOpen()).toBe(true);
      expect(fixture.componentInstance.selectedOffer()?.id).toBe(2);
    });

    it('shows the course in the heading under the market', () => {
      mockValue.set([OFFER]);
      fixture.detectChanges();

      const header = element().querySelector('app-course-market-header');
      expect(header?.querySelector('h1')?.textContent).toContain('Comisión 3K1');
      // A student picks the course from the pill of the topbar: the market keeps no switcher of its own.
      expect(header?.querySelector('app-course-switcher')).toBeNull();
    });

    it('does not repeat the available coins, which the topbar course pill shows (A20)', () => {
      mockValue.set([OFFER]);
      fixture.detectChanges();
      coins(1240);

      expect(element().querySelector('a.wallet')).toBeNull();
    });

    it('hides the wallet chip when the account of the course failed', () => {
      mockValue.set([OFFER]);
      wallet.set(null);
      fixture.detectChanges();
      expect(element().querySelector('a.wallet')).toBeNull();
    });

    it('lists the market sections of the course', () => {
      mockValue.set([OFFER]);
      fixture.detectChanges();

      const links = Array.from(
        element().querySelectorAll<HTMLAnchorElement>('app-course-market-header nav.tpi-tabs a'),
      );
      expect(links.map(a => a.getAttribute('href'))).toEqual([
        '/courses/COURSE_PROG4_2026/market',
        '/courses/COURSE_PROG4_2026/market/catalog',
        '/courses/COURSE_PROG4_2026/market/auctions',
        '/courses/COURSE_PROG4_2026/market/goals',
        '/courses/COURSE_PROG4_2026/market/chests',
      ]);
    });
  });

  describe('hero and search', () => {
    it('puts the search and view controls in the new store toolbar', () => {
      mockValue.set([OFFER]);
      fixture.detectChanges();
      expect(element().querySelector('.toolbar-card generic-search-field')).not.toBeNull();
      expect(element().querySelector('.toolbar-card generic-view-toggle')).not.toBeNull();
      expect(filters().querySelector('generic-radio-group')).not.toBeNull();
      expect(element().querySelector('.hero-art')).toBeNull();
    });

    it('draws the store as shop cards', () => {
      mockValue.set([OFFER]);
      fixture.detectChanges();

      expect(element().querySelector('app-shop-card .shop-card')).not.toBeNull();
      expect(element().querySelector('app-shop-offer-card')).toBeNull();
      expect(element().querySelector('generic-offer-card')).toBeNull();
      expect(element().querySelector('.tpi-offer-art')).toBeNull();
      expect(element().querySelector('app-catalog-offer')).toBeNull();
    });

    it('labels the view toggle and the order with the store texts', () => {
      mockValue.set([OFFER]);
      fixture.detectChanges();

      const toggle = element().querySelector('generic-view-toggle')!;
      expect(toggle.textContent).toContain('Tarjetas');
      expect(toggle.textContent).toContain('Lista');
      expect(text('.toolbar-card generic-dropdown button')).toContain('Ordenar: Más vendidas');

      component.sort.set('priceDesc');
      fixture.detectChanges();
      expect(text('.toolbar-card generic-dropdown button')).toContain('Ordenar: Mayor precio');
    });

    it('keeps the old kicker and the flip card out of the page', () => {
      mockValue.set([OFFER]);
      fixture.detectChanges();

      expect(element().textContent).not.toContain('Vitrina del curso');
      expect(element().textContent).not.toContain('Ver detalle');
      expect(element().querySelector('app-offer-card')).toBeNull();
    });

    it('filters by name, ignoring accents and case', () => {
      mockValue.set([OFFER, { ...OFFER, id: 2, name: 'Vida épica', itemType: 'LIFE' }]);
      fixture.detectChanges();

      search('EPICA');

      expect(names()).toEqual(['Vida épica']);
    });

    it('also finds an offer by its description, not by its effect', () => {
      mockValue.set([
        { ...OFFER, id: 1, name: 'Uno', description: 'Protege tus prácticos' },
        {
          ...OFFER,
          id: 2,
          name: 'Dos',
          configuration: { effectSummary: 'Multiplica la XP ×1.50 durante 120 min' },
        },
        { ...OFFER, id: 3, name: 'Tres' },
      ]);
      fixture.detectChanges();

      search('practicos');
      expect(names()).toEqual(['Uno']);

      search('multiplica la xp');
      expect(names()).toEqual([]);
    });
  });

  describe('type filter', () => {
    const MIXED: MarketplaceOffer[] = [
      OFFER,
      { ...OFFER, id: 2, name: 'Vida épica', itemType: 'LIFE' },
      { ...OFFER, id: 3, name: 'Elixir', itemType: 'BOOST_XP' },
    ];

    it('offers Todo, Escudos, XP, Monedas and Vidas', () => {
      mockValue.set(MIXED);
      fixture.detectChanges();

      const labels = Array.from(filters().querySelectorAll('generic-radio-group label')).map(b =>
        b.textContent?.trim(),
      );
      expect(labels).toEqual(['Todo (3)', 'Escudos (1)', 'XP (1)', 'Monedas (0)', 'Vidas (1)']);
    });

    it('counts each type among the published offers, whatever the search says', () => {
      mockValue.set([...MIXED, { ...OFFER, id: 4, name: 'Oculto', active: false }]);
      fixture.detectChanges();
      search('elixir');

      const labels = Array.from(filters().querySelectorAll('generic-radio-group label')).map(b =>
        b.textContent?.trim(),
      );
      expect(labels[0]).toBe('Todo (3)');
      expect(labels[1]).toBe('Escudos (1)');
    });

    it('narrows the offers client-side to the chosen type', () => {
      mockValue.set(MIXED);
      fixture.detectChanges();
      expect(names().length).toBe(3);

      filters().querySelector<HTMLInputElement>('generic-radio-group input[value="LIFE"]')?.click();
      fixture.detectChanges();
      expect(names()).toEqual(['Vida épica']);

      filters().querySelector<HTMLInputElement>('generic-radio-group input[value="ALL"]')?.click();
      fixture.detectChanges();
      expect(names().length).toBe(3);
    });

    it('combines the type with the search', () => {
      mockValue.set(MIXED);
      fixture.detectChanges();

      filters()
        .querySelector<HTMLInputElement>('generic-radio-group input[value="SHIELD"]')
        ?.click();
      search('vida');

      expect(cards().length).toBe(0);
      expect(element().textContent).toContain('Nada coincide con esa búsqueda.');
    });
  });

  describe('sort and affordability', () => {
    it('orders the real catalog by price and combines it with the balance filter', () => {
      mockValue.set([
        { ...OFFER, id: 1, name: 'Caro', coinPrice: 500 },
        { ...OFFER, id: 2, name: 'Barato', coinPrice: 100 },
      ]);
      coins(300);
      component.sort.set('priceAsc');
      fixture.detectChanges();
      expect(names()).toEqual(['Barato', 'Caro']);
      filters().querySelector<HTMLInputElement>('generic-checkbox input')?.click();
      fixture.detectChanges();
      expect(names()).toEqual(['Barato']);
      component.clearFilters();
      fixture.detectChanges();
      expect(names()).toEqual(['Barato', 'Caro']);
    });

    it('does not count sold-out offers as affordable', () => {
      mockValue.set([
        { ...OFFER, id: 1, name: 'Disponible', coinPrice: 100, availableStock: 1 },
        { ...OFFER, id: 2, name: 'Agotada', coinPrice: 50, availableStock: 0 },
      ]);
      coins(200);
      fixture.detectChanges();
      filters().querySelector<HTMLInputElement>('generic-checkbox input')?.click();
      fixture.detectChanges();

      expect(names()).toEqual(['Disponible']);
    });
  });

  describe('filters', () => {
    it('explains "Me alcanza" with the balance and leaves "En oferta" out', () => {
      mockValue.set([OFFER]);
      fixture.detectChanges();
      coins(300);

      const panel = filters();
      expect(panel.textContent).toContain('Me alcanza');
      expect(panel.textContent).toContain('Solo lo que podés pagar con tus 300 monedas');
      // The backend has no discount field yet, so there is nothing to filter by.
      expect(panel.textContent).not.toContain('En oferta');
    });

    it('disables "Limpiar filtros" until a filter is on, then clears them all', () => {
      mockValue.set([OFFER]);
      fixture.detectChanges();
      // The search is not a filter: only the type and "Me alcanza" count.
      const clear = (): HTMLButtonElement =>
        Array.from(filters().querySelectorAll<HTMLButtonElement>('button')).find(candidate =>
          candidate.textContent?.trim().startsWith('Limpiar filtros'),
        )!;
      expect(clear().disabled).toBe(true);

      filters().querySelector<HTMLInputElement>('generic-radio-group input[value="LIFE"]')?.click();
      fixture.detectChanges();
      expect(clear().disabled).toBe(false);

      clear().click();
      fixture.detectChanges();
      expect(component.typeFilter()).toBe('ALL');
      expect(clear().disabled).toBe(true);
    });
  });

  describe('result count', () => {
    it('counts the offers shown, as a status region beside the order', () => {
      mockValue.set([OFFER, { ...OFFER, id: 2, name: 'Vida épica', itemType: 'LIFE' }]);
      fixture.detectChanges();

      expect(text('.count')).toBe('2 objetos');
      expect(element().querySelector('.count')?.getAttribute('role')).toBe('status');

      search('vida');
      expect(text('.count')).toBe('1 objetos');
    });

    it('says zero when nothing matches', () => {
      mockValue.set([OFFER]);
      fixture.detectChanges();

      search('zzz');

      expect(text('.count')).toBe('0 objetos');
    });

    it('stays empty while the vitrina opens or fails', () => {
      mockIsLoading.set(true);
      fixture.detectChanges();
      expect(text('.count')).toBe('');

      mockIsLoading.set(false);
      mockError.set(new Error('down'));
      fixture.detectChanges();
      expect(text('.count')).toBe('');
      expect(element().querySelector('.count')?.getAttribute('role')).toBe('status');
    });
  });

  describe('offer actions', () => {
    it('opens the purchase modal from "Comprar"', () => {
      mockValue.set([OFFER]);
      fixture.detectChanges();

      buttonLabelled('Comprar Escudo protector')?.click();
      fixture.detectChanges();

      expect(component.selectedOffer()).toBe(OFFER);
      expect(element().querySelector('[role="dialog"]')?.textContent).toContain('Escudo protector');
    });

    it('names every "Comprar" after its offer', () => {
      mockValue.set([OFFER, { ...OFFER, id: 2, name: 'Vida épica', itemType: 'LIFE' }]);
      fixture.detectChanges();

      const labels = Array.from(cards()).map(card =>
        card.querySelector('button[aria-label]')?.getAttribute('aria-label'),
      );
      expect(labels).toEqual(['Comprar Escudo protector', 'Comprar Vida épica']);
    });

    it('opens the purchase from a click anywhere on a buyable card and ignores a sold-out one', () => {
      mockValue.set([OFFER, { ...OFFER, id: 2, name: 'Vida épica', availableStock: 0 }]);
      fixture.detectChanges();

      const [buyable, soldOut] = Array.from(cards());
      soldOut.querySelector<HTMLElement>('.name')?.click();
      fixture.detectChanges();
      expect(component.selectedOffer()).toBeNull();

      buyable.querySelector<HTMLElement>('.name')?.click();
      fixture.detectChanges();
      expect(component.selectedOffer()).toBe(OFFER);
    });

    it('offers a disabled "Agotada" for a sold-out offer', () => {
      mockValue.set([{ ...OFFER, availableStock: 0 }]);
      fixture.detectChanges();

      expect(buttonText('Agotada')?.disabled).toBe(true);
      expect(buttonText('Comprar')).toBeUndefined();
    });

    it('excludes unpublished offers from the student storefront (US5236 CA1)', () => {
      mockValue.set([{ ...OFFER, coinPrice: 100, limitedStock: false, active: false }]);
      fixture.detectChanges();
      coins(300);

      expect(cards()).toHaveLength(0);
      expect(buttonText('Comprar')).toBeUndefined();
      expect(text('.count')).toBe('0 objetos');
    });

    it('says how many coins are missing, with "Comprar" disabled', () => {
      mockValue.set([OFFER]);
      fixture.detectChanges();
      coins(300);

      expect(element().textContent).toContain('Te faltan 50 monedas');
      expect(buttonText('Saldo insuficiente')?.disabled).toBe(true);
      expect(buttonText('Comprar')).toBeUndefined();
    });

    it('lets buy when the balance reaches the price', () => {
      mockValue.set([OFFER]);
      fixture.detectChanges();
      coins(350);

      expect(element().textContent).not.toContain('Te falta');
      expect(buttonText('Comprar')?.disabled).toBe(false);
    });

    it('lets buy while the balance is unknown: the purchase itself says no', () => {
      mockValue.set([OFFER]);
      fixture.detectChanges();

      expect(buttonText('Comprar')?.disabled).toBe(false);
    });

    it('shows the closed notice and a disabled "Curso cerrado" on every offer', () => {
      mockValue.set([OFFER, { ...OFFER, id: 2, name: 'Vida épica', itemType: 'LIFE' }]);
      courseClosed.set(true);
      fixture.detectChanges();

      expect(element().textContent).toContain('ya no se pueden hacer compras nuevas');
      const closed = Array.from(element().querySelectorAll<HTMLButtonElement>('button')).filter(
        b => b.textContent?.trim() === 'Curso cerrado',
      );
      expect(closed.length).toBe(2);
      closed.forEach(button => expect(button.disabled).toBe(true));
      expect(cards().length).toBe(2);
      expect(component.purchaseViewFor(OFFER).disabled).toBe(true);
    });

    it('always shows the stock line, saying so when the stock is unlimited', () => {
      mockValue.set([
        { ...OFFER, name: 'Limitada' },
        { ...OFFER, id: 2, name: 'Sin tope', limitedStock: false, availableStock: undefined },
      ]);
      fixture.detectChanges();

      const [limited, unlimited] = Array.from(cards());
      expect(limited.querySelector('.notes')?.textContent).toContain('4 disponibles');
      expect(unlimited.querySelector('.notes p')?.textContent).toContain('Stock ilimitado');
    });

    it('shows no closed notice while the course is open', () => {
      mockValue.set([OFFER]);
      fixture.detectChanges();

      expect(element().textContent).not.toContain('Curso cerrado');
      expect(component.purchaseViewFor(OFFER).disabled).toBe(false);
    });

    it('does not request an order for a closed course', () => {
      courseClosed.set(true);

      component.purchase(OFFER);

      expect(TestBed.inject(OrdersService).createOrder).not.toHaveBeenCalled();
    });
  });

  describe('view and pagination', () => {
    it('lays the offers out as cards, or as a list through the toggle', () => {
      mockValue.set([OFFER]);
      fixture.detectChanges();
      expect(element().querySelector('.offers')?.getAttribute('data-view')).toBe('cards');
      expect(element().querySelector('app-shop-card .shop-card')).not.toBeNull();
      expect(element().querySelector('app-shop-offer-card')).toBeNull();

      element().querySelectorAll<HTMLButtonElement>('generic-view-toggle button')[1]?.click();
      fixture.detectChanges();

      expect(element().querySelector('.offers')?.getAttribute('data-view')).toBe('list');
      expect(element().querySelector('app-shop-card')).toBeNull();
      expect(element().querySelector('app-shop-offer-card .is-row')).not.toBeNull();
    });

    it('shows twelve rewards per page, with a pager naming them', () => {
      mockValue.set(manyOffers(14));
      fixture.detectChanges();

      expect(cards().length).toBe(12);
      expect(element().querySelector('generic-pagination')?.textContent).toContain('recompensas');
    });

    it('keeps the pager for twelve rewards or fewer', () => {
      mockValue.set(manyOffers(12));
      fixture.detectChanges();

      expect(element().querySelector('generic-pagination')).not.toBeNull();
    });

    it('goes back to the first page when the view changes', () => {
      mockValue.set(manyOffers(14));
      fixture.detectChanges();
      component.requestedPage.set(1);

      component.view.set('list');
      fixture.detectChanges();

      expect(component.page()).toBe(0);
    });

    it('goes to the next page and back to the first when the search changes', () => {
      mockValue.set(manyOffers(14));
      fixture.detectChanges();

      component.requestedPage.set(1);
      fixture.detectChanges();
      expect(names()).toEqual(['Oferta 13', 'Oferta 14']);

      search('oferta');
      expect(component.page()).toBe(0);
      expect(cards().length).toBe(12);
    });

    it('goes back to the first page when the type changes', () => {
      mockValue.set(manyOffers(14));
      fixture.detectChanges();
      component.requestedPage.set(1);

      filters()
        .querySelector<HTMLInputElement>('generic-radio-group input[value="SHIELD"]')
        ?.click();
      fixture.detectChanges();

      expect(component.page()).toBe(0);
    });

    it('pulls the page back when the list shrinks below it', () => {
      mockValue.set(manyOffers(14));
      fixture.detectChanges();
      component.requestedPage.set(1);
      fixture.detectChanges();

      mockValue.set(manyOffers(3));
      fixture.detectChanges();

      expect(component.page()).toBe(0);
      expect(cards().length).toBe(3);
    });
  });

  describe('server query', () => {
    const queries = fakeMarketplaceService.queries;

    /** What the screen asks the server for right now (the component of this test is the last). */
    function asked(): Record<string, unknown> {
      const query = queries[queries.length - 1];
      return {
        itemType: query.itemType?.(),
        q: query.q?.(),
        sort: query.sort?.(),
        affordableUpTo: query.affordableUpTo?.(),
        page: query.page?.(),
        size: query.size?.(),
      };
    }

    it('asks for the first page with no filter, twelve offers long', () => {
      mockValue.set(manyOffers(3));
      fixture.detectChanges();

      expect(asked()).toEqual({
        itemType: undefined,
        q: '',
        sort: 'featured',
        affordableUpTo: undefined,
        page: 0,
        size: 12,
      });
    });

    it('asks for the size the student picks in each view, from the first page', () => {
      mockValue.set(manyOffers(30));
      fixture.detectChanges();
      component.requestedPage.set(1);
      fixture.detectChanges();

      expect(component.pageSizeOptions()).toEqual([12, 24, 48]);
      component.setPageSize(24);
      fixture.detectChanges();
      expect(asked()).toMatchObject({ page: 0, size: 24 });

      component.view.set('list');
      fixture.detectChanges();
      expect(component.pageSizeOptions()).toEqual([10, 20, 50]);
      expect(asked()['size']).toBe(10);
      component.setPageSize(20);
      fixture.detectChanges();
      expect(asked()['size']).toBe(20);

      component.view.set('cards');
      fixture.detectChanges();
      expect(asked()['size']).toBe(12);
    });

    it('sends the chosen type, order and price ceiling', () => {
      mockValue.set(manyOffers(3));
      coins(500);
      component.typeFilter.set('LIFE');
      component.sort.set('priceDesc');
      component.affordableOnly.set(true);
      fixture.detectChanges();

      expect(asked()).toMatchObject({ itemType: 'LIFE', sort: 'price_desc', affordableUpTo: 500 });
    });

    it('maps each order of the menu to the order of the server', () => {
      mockValue.set(manyOffers(3));
      fixture.detectChanges();
      const sortOf = (id: string): unknown => {
        component.sort.set(id);
        fixture.detectChanges();
        return asked()['sort'];
      };

      expect(sortOf('priceAsc')).toBe('price_asc');
      expect(sortOf('priceDesc')).toBe('price_desc');
      expect(sortOf('name')).toBe('name');
      // "Más vendidas" is sent as the server's `featured` order.
      expect(sortOf('sold')).toBe('featured');
      expect(sortOf('recent')).toBe('recent');
    });

    it('sends no ceiling while the balance is unknown, and a ceiling of zero coins', () => {
      mockValue.set(manyOffers(3));
      component.affordableOnly.set(true);
      fixture.detectChanges();
      expect(asked()['affordableUpTo']).toBeUndefined();

      coins(0);
      expect(asked()['affordableUpTo']).toBe(0);
    });

    it('sends the search only once the typing stops, trimmed', () => {
      mockValue.set(manyOffers(3));
      fixture.detectChanges();
      vi.useFakeTimers();
      try {
        component.searchQuery.set('es');
        fixture.detectChanges();
        vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS - 1);
        component.searchQuery.set(' esc ');
        fixture.detectChanges();
        vi.advanceTimersByTime(SEARCH_DEBOUNCE_MS - 1);
        expect(asked()['q']).toBe('');

        vi.advanceTimersByTime(1);
        expect(asked()['q']).toBe('esc');
      } finally {
        vi.useRealTimers();
      }
    });

    it('clears the search at once, with no wait', () => {
      mockValue.set(manyOffers(3));
      fixture.detectChanges();
      search('vida');
      expect(asked()['q']).toBe('vida');

      component.clearFilters();
      fixture.detectChanges();

      expect(asked()['q']).toBe('');
    });

    it('asks for the page the pager moves to', () => {
      mockValue.set(manyOffers(28));
      fixture.detectChanges();

      component.changePage(2);
      fixture.detectChanges();

      expect(asked()['page']).toBe(2);
      expect(names()).toEqual(['Oferta 25', 'Oferta 26', 'Oferta 27', 'Oferta 28']);
    });

    it('reads the pager and the count from the server total, not from the page', () => {
      mockValue.set(manyOffers(14));
      fixture.detectChanges();

      expect(cards().length).toBe(12);
      expect(text('.count')).toBe('14 objetos');
      expect(element().querySelector('generic-pagination')?.textContent).toContain('14');
    });

    it('keeps the cards in place while the next answer is on its way', () => {
      mockValue.set(manyOffers(3));
      fixture.detectChanges();

      mockValue.set(undefined);
      mockIsLoading.set(true);
      fixture.detectChanges();

      expect(cards().length).toBe(3);
      expect(element().querySelector('generic-skeleton')).toBeNull();
      expect(element().querySelector('generic-search-field')).not.toBeNull();
    });

    it('shows the skeletons again when the course changes while the next answer loads', () => {
      mockValue.set(manyOffers(3));
      fixture.detectChanges();

      mockValue.set(undefined);
      mockIsLoading.set(true);
      fixture.componentRef.setInput('courseId', 'OTHER_COURSE');
      fixture.detectChanges();

      expect(cards().length).toBe(0);
      expect(element().querySelector('generic-skeleton')).not.toBeNull();
    });

    it('keeps the last good cards when a later read fails, and shows the error on a new course', () => {
      mockValue.set(manyOffers(3));
      fixture.detectChanges();

      mockError.set(apiError('service-unavailable', 503));
      fixture.detectChanges();

      expect(cards().length).toBe(3);
      expect(element().textContent).not.toContain('No pudimos abrir la vitrina');

      // Switching to another course has no previous good data, so its failure surfaces.
      mockValue.set(undefined);
      fixture.componentRef.setInput('courseId', 'OTHER_COURSE');
      fixture.detectChanges();

      expect(cards().length).toBe(0);
      expect(element().textContent).toContain('No pudimos abrir la vitrina');
    });
  });

  describe('page size measured from the offers area', () => {
    afterEach(() => vi.unstubAllGlobals());

    /** Reports a new size of the offers area, as the browser does after layout. */
    let resizeArea: (area: { width: number; height: number }) => void;

    /** Renders the offers area; the shared media query matches fixed desktop viewports. */
    function renderIn(
      area: { width: number; height: number },
      narrow = false,
      showcase = false,
    ): void {
      vi.stubGlobal(
        'ResizeObserver',
        class {
          constructor(private readonly callback: (entries: unknown[]) => void) {
            resizeArea = (next): void => callback([{ contentRect: next }]);
          }
          observe(): void {
            this.callback([{ contentRect: area }]);
          }
          disconnect = vi.fn();
        },
      );
      vi.stubGlobal('matchMedia', () => ({
        matches: !narrow,
        addEventListener: vi.fn(),
        removeEventListener: vi.fn(),
      }));
      mockValue.set(manyOffers(30));
      fixture = TestBed.createComponent(CatalogPageComponent);
      fixture.componentRef.setInput('courseId', 'COURSE_PROG4_2026');
      fixture.componentRef.setInput('showcase', showcase);
      fixture.detectChanges();
      fixture.detectChanges();
    }

    it('pages the store cards twelve at a time whatever the area measures', () => {
      renderIn({ width: 640, height: 600 });

      expect(cards().length).toBe(12);
      const style = element().querySelector('.offers')?.getAttribute('style');
      expect(style).toContain('--cols: 5');
      expect(style).toContain('--rows: 2');

      resizeArea({ width: 1600, height: 900 });
      fixture.detectChanges();

      expect(cards().length).toBe(12);
    });

    it('pages the store list ten rows long whatever the area measures', () => {
      // The natural-height page measures one row's height, which must not shrink the page to it.
      renderIn({ width: 1200, height: 150 });
      component = fixture.componentInstance;
      component.view.set('list');
      fixture.detectChanges();
      expect(cards().length).toBe(10);

      resizeArea({ width: 1200, height: 900 });
      fixture.detectChanges();

      expect(cards().length).toBe(10);
    });

    it('shows twelve cards when the window is narrow', () => {
      renderIn({ width: 640, height: 600 }, true);

      expect(cards().length).toBe(12);
    });

    it('shows only the showcase offers that fit at full size, never zooming the cards out', () => {
      // A 1366x768 laptop: (760 + 12) / (256 + 12) = 2 columns and (400 + 12) / (224 + 12) = 1 row.
      renderIn({ width: 760, height: 400 }, false, true);

      expect(cards().length).toBe(2);
      const style = element().querySelector('.offers')?.getAttribute('style') ?? '';
      expect(style).toContain('--cols: 2');
      expect(style).toContain('--rows: 1');
      expect(style).not.toContain('--card-scale');
      expect(element().querySelector('generic-pagination')).toBeNull();
      expect(element().querySelector('.showcase-heading a')).toBeNull();
    });

    it('fits three columns by width from 800px, where the cards stack their footer', () => {
      // (800 + 12) / (256 + 12) = 3 columns; each card is 258px, under 20rem, so it stacks and the
      // two rows (2 x 272 + 12) fit the 900px area.
      renderIn({ width: 800, height: 900 }, false, true);

      expect(cards().length).toBe(6);
      const style = element().querySelector('.offers')?.getAttribute('style') ?? '';
      expect(style).toContain('--cols: 3');
      expect(style).toContain('--rows: 2');
    });

    it('keeps one row when two fit at the wide height but not with the stacked card', () => {
      // 520px: two rows of 224 fit ((520 + 12) / 236 = 2), two stacked rows of 272 do not (532 / 284 = 1).
      renderIn({ width: 800, height: 520 }, false, true);

      expect(cards().length).toBe(3);
      expect(element().querySelector('.offers')?.getAttribute('style') ?? '').toContain(
        '--rows: 1',
      );
    });

    it('keeps two rows at the same height when the cards are wide enough not to stack', () => {
      // 2 columns of 374px (over 20rem): the card keeps its short height.
      renderIn({ width: 760, height: 520 }, false, true);

      expect(cards().length).toBe(4);
    });

    it('sizes the showcase cards in rem, so a larger root font fits fewer columns', () => {
      const root = document.documentElement;
      const previous = root.style.fontSize;
      root.style.fontSize = '20px';
      try {
        // At 20px a rem is 20px: 800px is 40rem, and (40 + 0.75) / (16 + 0.75) = 2 columns. At 16px
        // the same area fits three.
        renderIn({ width: 800, height: 900 }, false, true);

        expect(element().querySelector('.offers')?.getAttribute('style') ?? '').toContain(
          '--cols: 2',
        );
      } finally {
        root.style.fontSize = previous;
      }
    });

    it('keeps at least one showcase offer when the area is shorter than a card', () => {
      renderIn({ width: 300, height: 150 }, false, true);

      expect(cards().length).toBe(1);
    });

    it('caps the showcase at six offers (3 x 2) on a large screen', () => {
      renderIn({ width: 1600, height: 900 }, false, true);

      expect(cards().length).toBe(6);
    });

    it('keeps the six showcase offers on phones, where the page scrolls', () => {
      renderIn({ width: 360, height: 300 }, true, true);

      expect(cards().length).toBe(6);
    });

    describe('showcase while an order runs', () => {
      afterEach(() => {
        trackingStub.event.set(null);
        trackingStub.interrupted.set(false);
      });

      function startProcessingOrder(): void {
        trackingStub.event.set({
          orderId: 'order-1',
          courseId: 'COURSE_PROG4_2026',
          offerId: 1,
          status: 'PROCESSING',
          createdAt: '2026-10-21T10:00:00Z',
        });
        fixture.detectChanges();
      }

      it('keeps the same offers as when idle and leaves the order to the owning page', () => {
        renderIn({ width: 1600, height: 900 }, false, true);
        const idleCards = cards().length;
        const idleGrid = element().querySelector('.offers')?.getAttribute('style');

        startProcessingOrder();

        expect(idleCards).toBe(6);
        expect(cards().length).toBe(idleCards);
        expect(element().querySelector('.offers')?.getAttribute('style')).toBe(idleGrid);
        // No band of its own above the offers: the owning page places the tracking template.
        expect(element().querySelector('.order-tracking-bar')).toBeNull();
        expect(component.purchaseTracking()).toBeDefined();
      });
    });
  });

  describe('empty states', () => {
    it('says nothing matches and clears the filters through the UI', () => {
      mockValue.set([OFFER]);
      fixture.detectChanges();
      filters().querySelector<HTMLInputElement>('generic-radio-group input[value="LIFE"]')?.click();
      search('missing');

      expect(element().textContent).toContain('Nada coincide con esa búsqueda.');
      expect(element().querySelector('generic-empty-state generic-icon')).not.toBeNull();
      buttonText('Limpiar filtros')?.click();
      fixture.detectChanges();

      expect(component.searchQuery()).toBe('');
      expect(component.typeFilter()).toBe('ALL');
      expect(cards().length).toBe(1);
    });

    it('invites to wait for the professor when the vitrina is empty, keeping the store controls available', () => {
      mockValue.set([]);
      fixture.detectChanges();

      const empty = element().querySelector('generic-empty-state');
      expect(empty?.textContent).toContain('La vitrina de Comisión 3K1 está vacía.');
      expect(empty?.textContent).toContain(
        'Cuando tu profesor publique recompensas, vas a verlas acá.',
      );
      expect(empty?.querySelector('generic-item-icon')).not.toBeNull();
      expect(text('.count')).toBe('0 objetos');
      expect(element().querySelector('app-manage-market-frame .filters-trigger')).not.toBeNull();
    });

    it('shows card skeletons while the vitrina opens', () => {
      mockIsLoading.set(true);
      fixture.detectChanges();

      expect(element().querySelector('generic-skeleton')).not.toBeNull();
      expect(element().querySelector('.offers-area [role="status"]')?.textContent?.trim()).toBe(
        'Abriendo la vitrina...',
      );
    });
  });

  it('resets the search and the type when changing course', () => {
    component.searchQuery.set('shield');
    component.typeFilter.set('LIFE');
    fixture.componentRef.setInput('courseId', 'course-2');
    fixture.detectChanges();
    expect(component.searchQuery()).toBe('');
    expect(component.typeFilter()).toBe('ALL');
  });

  it('should display offers when query succeeds and student is enrolled (CA1)', () => {
    mockValue.set([OFFER]);
    fixture.detectChanges();

    expect(cards().length).toBe(1);
    expect(element().textContent).toContain('Escudo protector');
    expect(element().querySelector('app-course-enrollment-notice')).toBeNull();
  });

  it('should display the "no estás cursando esta materia" notice when receiving 403 Forbidden (CA2)', () => {
    const error = new HttpErrorResponse({
      status: 403,
      statusText: 'Forbidden',
      error: {
        type: 'https://tpi.utn.frc/errors/student-not-enrolled',
        title: 'Forbidden',
        status: 403,
        detail: "El alumno con id 'usr-1' no está matriculado en el curso 'COURSE_PROG4'.",
      },
    });

    mockError.set(error);
    fixture.detectChanges();

    const noticeEl = element().querySelector('app-course-enrollment-notice');
    expect(noticeEl).not.toBeNull();
    expect(noticeEl?.textContent).toContain('No estás cursando esta materia');
    expect(noticeEl?.textContent).toContain(
      'La tienda está reservada exclusivamente para estudiantes matriculados en este curso',
    );
  });

  it('should display the not-enrolled notice for the ApiError thrown by authInterceptor (CA2)', () => {
    mockError.set(apiError('student-not-enrolled', 403));
    fixture.detectChanges();

    const noticeEl = element().querySelector('app-course-enrollment-notice');
    expect(noticeEl?.textContent).toContain('No estás cursando esta materia');
  });

  it('should display the "no se pudo verificar tu matrícula" notice with retry on 503 timeout (CA3)', () => {
    mockError.set(apiError('course-service-unavailable', 503));
    fixture.detectChanges();

    const noticeEl = element().querySelector('app-course-enrollment-notice');
    expect(noticeEl).not.toBeNull();
    expect(noticeEl?.textContent).toContain('No se pudo verificar tu matrícula');
    expect(noticeEl?.textContent).toContain('El servicio de Cursos no respondió a tiempo');

    const retryBtn = (noticeEl?.querySelector('.notice-actions generic-button button') ??
      noticeEl?.querySelector('.notice-actions generic-button')) as HTMLElement | null;
    expect(retryBtn).not.toBeNull();

    retryBtn?.click();
    expect(reloadSpy).toHaveBeenCalledTimes(1);
  });

  it('should not treat a role-based access-denied 403 as a missing enrollment', () => {
    mockError.set(apiError('access-denied', 403));
    fixture.detectChanges();

    expect(element().querySelector('app-course-enrollment-notice')).toBeNull();
    expect(element().textContent).toContain('Tu rol no tiene acceso a la vitrina de alumnos');
  });

  it('should display the error placeholder with retry for non-enrollment errors', () => {
    mockError.set(new HttpErrorResponse({ status: 500, statusText: 'Internal Server Error' }));
    fixture.detectChanges();

    expect(element().querySelector('app-course-enrollment-notice')).toBeNull();
    const placeholder = element().querySelector('generic-empty-state');
    expect(placeholder?.textContent).toContain('No pudimos abrir la vitrina. Volvé a intentarlo.');

    const retryBtn = (placeholder?.querySelector('generic-button button') ??
      placeholder?.querySelector('generic-button')) as HTMLElement | null;
    retryBtn?.click();
    expect(reloadSpy).toHaveBeenCalledTimes(1);
  });

  it('closes the purchase confirmation when the course changes', () => {
    mockValue.set([OFFER]);
    fixture.detectChanges();

    component.openPurchaseDialog(OFFER);
    fixture.detectChanges();
    expect(element().querySelector('[role="dialog"]')?.textContent).toContain('Escudo protector');

    fixture.componentRef.setInput('courseId', 'COURSE_OTHER_9999');
    fixture.detectChanges();
    expect(component.selectedOffer()).toBeNull();
    expect(element().querySelector('[role="dialog"]')).toBeNull();
  });

  it('points a user without a selected course back to the course picker', () => {
    fixture.componentRef.setInput('courseId', undefined);
    fixture.detectChanges();

    expect(element().textContent).toContain('Elegí un curso para abrir su vitrina');
    const cta = element().querySelector('a[routerLink="/marketplace"]');
    expect(cta?.textContent).toContain('Elegir curso');
  });
  describe('life purchase limits (issue #180)', () => {
    const LIFE_OFFER: MarketplaceOffer = {
      ...OFFER,
      id: 99,
      itemType: 'LIFE',
      coinPrice: 50,
      configuration: { charges: 1, applicableChallenges: 'ALL', livesGranted: 2 },
    };

    it('blocks purchase and reports max lives reached when currentLives >= maxLives', () => {
      mockValue.set([LIFE_OFFER]);
      accountState.set({
        availableBalance: 500,
        totalBalance: 500,
        reservedBalance: 0,
        currentLives: 5,
        maxLives: 5,
        reservedLives: 0,
        totalLivesLost: 0,
        isActive: true,
      });
      fixture.detectChanges();

      expect(component.isMaxLivesOffer(LIFE_OFFER)).toBe(true);
      expect(component.livesRoomOf(LIFE_OFFER)).toBeNull();
      expect(component.purchaseViewFor(LIFE_OFFER).disabled).toBe(true);

      component.openPurchaseDialog(LIFE_OFFER);
      expect(component.isConfirmOpen()).toBe(false);
    });

    it('blocks purchase when the offer grants more lives than are left to the maximum', () => {
      mockValue.set([LIFE_OFFER]);
      accountState.set({
        availableBalance: 500,
        totalBalance: 500,
        reservedBalance: 0,
        currentLives: 4,
        maxLives: 5,
        reservedLives: 0,
        totalLivesLost: 0,
        isActive: true,
      });
      fixture.detectChanges();

      expect(component.isMaxLivesOffer(LIFE_OFFER)).toBe(false);
      expect(component.livesRoomOf(LIFE_OFFER)).toBe(1);
      // Mercado rejects the whole purchase (422 MARKET_LIFE_CAP_REACHED): it never credits part.
      expect(component.purchaseViewFor(LIFE_OFFER).disabled).toBe(true);

      component.openPurchaseDialog(LIFE_OFFER);
      expect(component.isConfirmOpen()).toBe(false);
    });

    it('does not block purchase if account query is missing or failed', () => {
      mockValue.set([LIFE_OFFER]);
      accountState.set(undefined);
      fixture.detectChanges();

      expect(component.isMaxLivesOffer(LIFE_OFFER)).toBe(false);
      expect(component.livesRoomOf(LIFE_OFFER)).toBeNull();
      expect(component.purchaseViewFor(LIFE_OFFER).disabled).toBe(false);
    });

    it('does not affect non-life offers even when student has max lives', () => {
      mockValue.set([OFFER]);
      accountState.set({
        availableBalance: 500,
        totalBalance: 500,
        reservedBalance: 0,
        currentLives: 5,
        maxLives: 5,
        reservedLives: 0,
        totalLivesLost: 0,
        isActive: true,
      });
      fixture.detectChanges();

      expect(component.isMaxLivesOffer(OFFER)).toBe(false);
      expect(component.livesRoomOf(OFFER)).toBeNull();
    });
  });

  describe('background refresh', () => {
    function pollingPage(): ComponentFixture<CatalogPageComponent> {
      const page = TestBed.createComponent(CatalogPageComponent);
      page.componentRef.setInput('courseId', 'COURSE_PROG4_2026');
      page.detectChanges();
      return page;
    }

    afterEach(() => vi.useRealTimers());

    it('reads the catalog and totals on every tick, and skips a tick while a read is running', () => {
      vi.useFakeTimers();
      const page = pollingPage();
      reloadSpy.mockClear();
      reloadTotalSpy.mockClear();

      // One catalog page and one total per type filter (all, shield, XP, coins, life, AI credits).
      vi.advanceTimersByTime(MARKET_LIST_POLL_MS);
      expect(reloadSpy).toHaveBeenCalledTimes(1);
      expect(reloadTotalSpy).toHaveBeenCalledTimes(7);

      mockIsLoading.set(true);
      page.detectChanges();
      vi.advanceTimersByTime(MARKET_LIST_POLL_MS);
      expect(reloadSpy).toHaveBeenCalledTimes(1);
      expect(reloadTotalSpy).toHaveBeenCalledTimes(7);

      mockIsLoading.set(false);
      page.detectChanges();
      vi.advanceTimersByTime(MARKET_LIST_POLL_MS);
      expect(reloadSpy).toHaveBeenCalledTimes(2);
      expect(reloadTotalSpy).toHaveBeenCalledTimes(14);
    });

    it('keeps the offers on screen, without skeletons, while a background read runs', () => {
      mockValue.set([OFFER]);
      const page = pollingPage();
      const shown = (): number =>
        elementOf(page).querySelectorAll('app-shop-card, app-shop-offer-card').length;
      expect(shown()).toBeGreaterThan(0);

      mockIsLoading.set(true);
      page.detectChanges();

      expect(shown()).toBeGreaterThan(0);
      expect(elementOf(page).querySelector('.offers-area generic-skeleton')).toBeNull();
    });

    it('keeps the last good offers without error or skeletons when a background tick fails and retries', () => {
      vi.useFakeTimers();
      mockValue.set([OFFER]);
      const page = pollingPage();
      const root = elementOf(page);
      const shown = (): number =>
        root.querySelectorAll('app-shop-card, app-shop-offer-card').length;
      expect(shown()).toBe(1);
      expect(root.querySelector('.count')?.textContent?.trim()).toBe('1 objetos');

      // Background poll tick fails with 500.
      vi.advanceTimersByTime(MARKET_LIST_POLL_MS);
      mockValue.set(undefined);
      mockError.set(new HttpErrorResponse({ status: 500, statusText: 'Internal Server Error' }));
      page.detectChanges();

      expect(shown()).toBe(1);
      expect(root.querySelector('.offers-area generic-empty-state')).toBeNull();
      expect(root.querySelector('.count')?.textContent?.trim()).toBe('1 objetos');

      // Next background tick starts reloading from the errored state: still no skeletons.
      vi.advanceTimersByTime(MARKET_LIST_POLL_MS);
      mockError.set(undefined);
      mockIsLoading.set(true);
      page.detectChanges();

      expect(shown()).toBe(1);
      expect(root.querySelector('.offers-area generic-skeleton')).toBeNull();

      // Recovery updates the offers.
      mockValue.set([OFFER, { ...OFFER, id: 2, name: 'Oferta nueva' }]);
      mockIsLoading.set(false);
      page.detectChanges();

      expect(shown()).toBe(2);
      expect(root.textContent).toContain('Oferta nueva');
    });

    it('uses sharedCatalog without polling or issuing its own catalog query', () => {
      vi.useFakeTimers();
      const sharedReload = vi.fn();
      const sharedValue = signal({
        content: [OFFER],
        page: { number: 0, size: 3, totalElements: 1, totalPages: 1 },
      });
      const shared = {
        value: sharedValue.asReadonly(),
        hasValue: (): boolean => sharedValue() !== undefined,
        isLoading: signal(false).asReadonly(),
        error: signal<unknown>(undefined).asReadonly(),
        reload: sharedReload,
      };

      const page = TestBed.createComponent(CatalogPageComponent);
      page.componentRef.setInput('courseId', 'COURSE_PROG4_2026');
      page.componentRef.setInput('showcase', true);
      page.componentRef.setInput('showcaseLimit', 3);
      page.componentRef.setInput('sharedCatalog', shared);
      page.detectChanges();

      const lastQuery = fakeMarketplaceService.queries.at(-1);
      expect(lastQuery?.courseId()).toBeUndefined();
      expect(elementOf(page).querySelectorAll('app-shop-card')).toHaveLength(1);

      reloadSpy.mockClear();
      reloadTotalSpy.mockClear();
      sharedReload.mockClear();
      vi.advanceTimersByTime(MARKET_LIST_POLL_MS);

      expect(reloadSpy).not.toHaveBeenCalled();
      expect(reloadTotalSpy).not.toHaveBeenCalled();
      expect(sharedReload).not.toHaveBeenCalled();

      // Explicit reloads (e.g. after a purchase or retry) delegate to the shared resource.
      page.componentInstance.catalog.reload();
      expect(sharedReload).toHaveBeenCalledTimes(1);
      expect(reloadSpy).not.toHaveBeenCalled();
    });
  });
});

describe('CatalogPageComponent · without a course (unreachable through routing)', () => {
  let fixture: ComponentFixture<CatalogPageComponent>;

  const mockValue = signal<MarketplaceOffer[] | undefined>(undefined);
  const mockIsLoading = signal(false);
  const mockError = signal<unknown>(undefined);
  const catalogSpy = vi.fn();

  const storefront = fakeStorefront(mockValue, {
    isLoading: mockIsLoading.asReadonly(),
    error: mockError.asReadonly(),
  });

  const fakeMarketplaceService = {
    catalog: (query: StorefrontQuery): ReturnType<typeof storefront.catalog> => {
      catalogSpy();
      return storefront.catalog(query);
    },
    catalogTotal: storefront.catalogTotal,
  };

  function element(): HTMLElement {
    return elementOf(fixture);
  }

  async function renderAs(role: Role): Promise<void> {
    mockValue.set(undefined);
    mockIsLoading.set(false);
    mockError.set(undefined);
    catalogSpy.mockReset();

    await TestBed.configureTestingModule({
      imports: [CatalogPageComponent],
      providers: [
        provideMarketHeaderTesting(),
        provideSpanishI18n(),
        provideRouter([]),
        { provide: MarketplaceService, useValue: fakeMarketplaceService },
        { provide: OrdersService, useValue: { createOrder: vi.fn(), cancelOrder: vi.fn() } },
        { provide: CourseMarketContextService, useValue: courseMarketContextStub },
      ],
    })
      .overrideComponent(CatalogPageComponent, {
        set: {
          providers: [
            provideMarketHeaderTesting(),
            provideSpanishI18n(),
            { provide: OrderTrackingService, useValue: trackingStub },
            RobotSkinOwnershipService,
          ],
        },
      })
      .compileComponents();

    TestBed.inject(TokenStoreService).setFromMe(meWithRole(role));

    fixture = TestBed.createComponent(CatalogPageComponent);
    fixture.componentRef.setInput('courseId', undefined);
    fixture.detectChanges();
  }

  afterEach(() => TestBed.resetTestingModule());

  it('without a course, only points back to the course picker and loads no catalog', async () => {
    await renderAs('STUDENT');

    const cta = element().querySelector('a[routerLink="/marketplace"]');
    expect(cta?.textContent).toContain('Elegir curso');
    expect(element().querySelector('app-course-market-header')).toBeNull();
    // The storefront resource stays idle without a course id.
    expect(catalogSpy).toHaveBeenCalledTimes(1);
  });
});

describe('CatalogPageComponent purchase flow (US-138 · T09)', () => {
  const SHIELD: MarketplaceOffer = {
    id: 7,
    courseId: 'course-1',
    templateId: 'tpl-shield',
    itemType: 'SHIELD',
    name: 'Escudo Rúnico',
    coinPrice: 350,
    limitedStock: true,
    availableStock: 3,
  };

  const LIFE: MarketplaceOffer = {
    id: 8,
    courseId: 'course-1',
    templateId: 'tpl-life',
    itemType: 'LIFE',
    name: 'Vida Extra',
    coinPrice: 200,
    limitedStock: false,
  };

  const SOLD_OUT: MarketplaceOffer = {
    id: 9,
    courseId: 'course-1',
    templateId: 'tpl-xp',
    itemType: 'BOOST_XP',
    name: 'Impulso Agotado',
    coinPrice: 100,
    limitedStock: true,
    availableStock: 0,
  };

  const ACCEPTED_ORDER: CreateOrderResponse = {
    orderId: 'order-1',
    status: 'PROCESSING',
    courseId: 'course-1',
    offerId: 7,
    sseStreamUrl: '/api/market/orders/order-1/stream',
    createdAt: '2026-09-27T10:00:00Z',
  };

  type Uuid = ReturnType<typeof crypto.randomUUID>;

  /** Deterministic stand-in for the n-th key generated by `crypto.randomUUID()`. */
  function uuid(n: number): Uuid {
    return `00000000-0000-4000-8000-${String(n).padStart(12, '0')}`;
  }

  const KEY_1 = uuid(1);
  const KEY_2 = uuid(2);

  class MarketplaceServiceStub {
    readonly offers = signal<MarketplaceOffer[] | undefined>([SHIELD, LIFE, SOLD_OUT]);
    private readonly storefront = fakeStorefront(this.offers, { reload: vi.fn() });

    catalog = vi.fn((query: StorefrontQuery) => this.storefront.catalog(query));
    catalogTotal = this.storefront.catalogTotal;
  }

  class OrdersServiceStub {
    createOrder = vi.fn<(request: CreateOrderRequest) => Observable<CreateOrderResponse>>(() =>
      of(ACCEPTED_ORDER),
    );
    cancelOrder = vi.fn<(orderId: string | number) => Observable<StudentOrderDetail>>(() =>
      of({
        orderId: 'order-1',
        courseId: 'course-1',
        offerId: 1,
        customName: 'Escudo Rúnico',
        coinPrice: 100,
        status: 'CANCELLED',
        cancellationReason: 'CANCELLED_BY_STUDENT',
        createdAt: '2026-09-27T10:00:00Z',
        updatedAt: '2026-09-27T10:00:00Z',
      }),
    );
  }

  class LoggerServiceStub {
    error = vi.fn<(message: string, error?: unknown) => void>();
    warn = vi.fn<(message: string, error?: unknown) => void>();
  }

  let fixture: ComponentFixture<CatalogPageComponent>;
  let host: HTMLElement;
  let orders: OrdersServiceStub;
  let logger: LoggerServiceStub;
  let generatedKeys: number;
  let toasts: Record<'success' | 'warning' | 'error', MockInstance<ToastService['success']>>;

  beforeEach(async () => {
    localStorage.clear();
    orders = new OrdersServiceStub();
    logger = new LoggerServiceStub();
    generatedKeys = 0;
    trackingStub.event.set(null);
    trackingStub.interrupted.set(false);
    reloadAccount.mockClear();
    vi.spyOn(crypto, 'randomUUID').mockImplementation(() => uuid(++generatedKeys));

    await TestBed.configureTestingModule({
      imports: [CatalogPageComponent],
      providers: [
        provideMarketHeaderTesting(undefined, reloadAccount),
        provideSpanishI18n(),
        provideRouter([]),
        {
          provide: MascotVisibilityService,
          useValue: { appMascot: signal<MascotKind>('ROBOT') },
        },
        { provide: MarketplaceService, useClass: MarketplaceServiceStub },
        { provide: OrdersService, useValue: orders },
        { provide: CourseMarketContextService, useValue: courseMarketContextStub },
        { provide: LoggerService, useValue: logger },
        { provide: WalletFlightService, useValue: { fly: walletFlightSpy } },
      ],
    })
      .overrideComponent(CatalogPageComponent, {
        set: {
          providers: [
            provideMarketHeaderTesting(undefined, reloadAccount),
            provideSpanishI18n(),
            { provide: OrderTrackingService, useValue: trackingStub },
            RobotSkinOwnershipService,
          ],
        },
      })
      .compileComponents();

    const toastService = TestBed.inject(ToastService);
    toasts = {
      success: vi.spyOn(toastService, 'success'),
      warning: vi.spyOn(toastService, 'warning'),
      error: vi.spyOn(toastService, 'error'),
    };

    fixture = TestBed.createComponent(CatalogPageComponent);
    fixture.componentRef.setInput('courseId', 'course-1');
    host = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
  });

  afterEach(() => {
    vi.restoreAllMocks();
  });

  function card(name: string): HTMLElement {
    const match = Array.from(
      host.querySelectorAll<HTMLElement>('app-shop-card, app-shop-offer-card'),
    ).find(element => element.textContent?.includes(name));
    if (!match) {
      throw new Error(`Offer card "${name}" not found`);
    }
    return match;
  }

  function clickCardPurchase(name: string): void {
    card(name).querySelector<HTMLButtonElement>(`button[aria-label="Comprar ${name}"]`)?.click();
    fixture.detectChanges();
  }

  function dialog(): HTMLElement | null {
    return host.querySelector<HTMLElement>('[role="dialog"]');
  }

  function confirmButton(): HTMLButtonElement | null {
    return host.querySelector<HTMLButtonElement>(
      '[role="dialog"] app-offer-purchase app-purchase-button button',
    );
  }

  function confirm(): void {
    confirmButton()?.click();
    fixture.detectChanges();
  }

  /** A request that got no response at all (it never became an ApiError). */
  function networkFailure(): HttpErrorResponse {
    return new HttpErrorResponse({ status: 0, statusText: 'Unknown Error' });
  }

  function failWith(error: unknown): void {
    orders.createOrder.mockImplementationOnce(() => {
      const failed = new Subject<CreateOrderResponse>();
      failed.error(error);
      return failed;
    });
  }

  it('opens the purchase confirmation when the card "Comprar" is clicked', () => {
    clickCardPurchase('Escudo Rúnico');

    expect(dialog()?.textContent).toContain('Escudo Rúnico');
    expect(confirmButton()?.textContent).toContain('Comprar por 350 monedas');
    expect(confirmButton()?.closest('footer')).not.toBeNull();
    expect(orders.createOrder).not.toHaveBeenCalled();
  });

  it('no longer shows the "purchase not available yet" placeholder', () => {
    clickCardPurchase('Escudo Rúnico');

    expect(host.textContent).not.toContain('Compra todavía no disponible');
  });

  it('requests the order once with the offer, course and a fresh idempotency key', () => {
    clickCardPurchase('Escudo Rúnico');
    confirm();

    expect(orders.createOrder).toHaveBeenCalledTimes(1);
    expect(orders.createOrder).toHaveBeenCalledWith({
      offerId: 7,
      courseId: 'course-1',
      idempotencyKey: KEY_1,
    });
  });

  it('sends a single request when the student double-clicks the confirmation', () => {
    orders.createOrder.mockReturnValue(new Subject<CreateOrderResponse>());
    clickCardPurchase('Escudo Rúnico');

    // Both clicks land before change detection disables the button.
    const button = confirmButton();
    button?.click();
    button?.click();
    fixture.detectChanges();

    expect(orders.createOrder).toHaveBeenCalledTimes(1);
    expect(confirmButton()?.disabled).toBe(true);
  });

  it('sends a single request when the student confirms again while the first is in flight', () => {
    orders.createOrder.mockReturnValue(new Subject<CreateOrderResponse>());
    clickCardPurchase('Escudo Rúnico');

    confirm();
    confirm();

    expect(orders.createOrder).toHaveBeenCalledTimes(1);
    expect(confirmButton()?.disabled).toBe(true);
  });

  it('releases the purchase lock after every terminal event without reloading the browser', () => {
    for (const status of [
      'CONFIRMED',
      'SETTLED_UNCREDITED',
      'REJECTED_INSUFFICIENT_FUNDS',
      'CANCELLED',
      'EXPIRED',
    ] as const) {
      clickCardPurchase('Escudo Rúnico');
      confirm();
      const component = fixture.componentInstance;
      reloadAccount.mockClear();
      trackingStub.event.set({
        orderId: 'order-1',
        offerId: 7,
        courseId: 'course-1',
        status,
        createdAt: '2026-10-06',
      });
      fixture.detectChanges();
      expect(component.purchaseState().status).toBe('idle');
      expect(component.purchaseViewFor(fixture.componentInstance.offers()[0]).processing).toBe(
        false,
      );
      // Processing stays in the dialog; success replaces it and other endings close it.
      if (status === 'CONFIRMED') {
        expect(dialog()?.textContent).toContain('¡Compra exitosa!');
      } else {
        expect(dialog()).toBeNull();
      }
      // Every final status refreshes the shared balances the shop and the header both read:
      // a rejected or expired order releases the coins it had reserved.
      expect(reloadAccount).toHaveBeenCalledTimes(1);
      fixture.detectChanges();
      expect(reloadAccount).toHaveBeenCalledTimes(1);
    }
    // No ending is toasted: a success has its own step in the confirmation.
    expect(toasts.success).not.toHaveBeenCalled();
    expect(toasts.warning).not.toHaveBeenCalled();
    expect(toasts.error).not.toHaveBeenCalled();
  });

  function finishOrder(status: OrderStatus): void {
    trackingStub.event.set({
      orderId: 'order-1',
      offerId: 7,
      courseId: 'course-1',
      status,
      createdAt: '2026-10-06',
    });
    fixture.detectChanges();
  }

  function trackingBar(): HTMLElement | null {
    return host.querySelector<HTMLElement>('.order-tracking-bar');
  }

  function statusRegion(): HTMLElement | null {
    return host.querySelector<HTMLElement>(
      '.order-tracking-bar app-order-status [aria-live="polite"]',
    );
  }

  it('keeps the confirmation open while processing and shows "¡Compra exitosa!" in it when it is confirmed', () => {
    vi.useFakeTimers();
    try {
      clickCardPurchase('Escudo Rúnico');
      confirm();

      expect(dialog()?.querySelector('generic-mascot')).not.toBeNull();
      expect(dialog()?.textContent).toContain('Procesando la compra');
      expect(fixture.componentInstance.isConfirmOpen()).toBe(true);

      finishOrder('CONFIRMED');

      expect(dialog()?.querySelector('h2')?.textContent).toContain('¡Compra exitosa!');
      expect(dialog()?.querySelector('[role="status"]')?.textContent).toContain(
        'Escudo Rúnico ya está en tu inventario.',
      );
      // No footer: the step has no "Listo" action, it closes by itself.
      expect(dialog()?.querySelector('footer button')).toBeNull();
      expect(
        Array.from(document.querySelectorAll('button, a')).some(action =>
          action.textContent?.includes('Listo'),
        ),
      ).toBe(false);
      expect(toasts.success).not.toHaveBeenCalled();
      expect(toasts.warning).not.toHaveBeenCalled();
      expect(toasts.error).not.toHaveBeenCalled();

      // Without animations (reduced motion, test env) the fallback timer closes it.
      vi.advanceTimersByTime(PURCHASE_SUCCESS_AUTO_CLOSE_MS - 1);
      fixture.detectChanges();
      expect(dialog()).not.toBeNull();

      vi.advanceTimersByTime(1);
      fixture.detectChanges();
      expect(dialog()).toBeNull();
      expect(fixture.componentInstance.isConfirmOpen()).toBe(false);
      expect(fixture.componentInstance.purchaseSuccess()).toBeNull();
    } finally {
      vi.useRealTimers();
    }
  });

  it('plays the stamp and the coins when the stamp lands, unless sound is off', () => {
    const sound = TestBed.inject(MechanicSound);
    const stamp = vi.spyOn(sound, 'stamp').mockImplementation(() => undefined);
    const coins = vi.spyOn(sound, 'coinSpill').mockImplementation(() => undefined);
    clickCardPurchase('Escudo Rúnico');
    confirm();
    finishOrder('CONFIRMED');
    const wave = (): Element | null | undefined => dialog()?.querySelector('.result .wave');

    wave()?.dispatchEvent(new Event('animationstart'));
    expect(stamp).toHaveBeenCalledTimes(1);
    expect(coins).toHaveBeenCalledTimes(1);

    TestBed.inject(NotificationSoundEngineService).setUserSoundEnabled(false);
    wave()?.dispatchEvent(new Event('animationstart'));
    expect(stamp).toHaveBeenCalledTimes(1);
  });

  it('closes the success step as soon as its stamp animation ends, and the fallback then does nothing', () => {
    vi.useFakeTimers();
    try {
      clickCardPurchase('Escudo Rúnico');
      confirm();
      finishOrder('CONFIRMED');

      dialog()
        ?.querySelector('.result .stamp')
        ?.dispatchEvent(new Event('animationend', { bubbles: true }));
      fixture.detectChanges();
      expect(dialog()).toBeNull();
      expect(fixture.componentInstance.isConfirmOpen()).toBe(false);
      expect(fixture.componentInstance.purchaseSuccess()).toBeNull();
      expect(walletFlightSpy).toHaveBeenCalledTimes(1);
      expect(walletFlightSpy.mock.calls[0]?.[0]).toEqual(
        expect.objectContaining({ kind: 'shield' }),
      );
      // It takes off from the card the item was bought on.
      expect(
        (walletFlightSpy.mock.calls[0]?.[1] as Element | null)?.closest('[data-offer-id]'),
      ).not.toBeNull();

      // Opening another offer before the fallback would have fired is not closed by it.
      clickCardPurchase('Escudo Rúnico');
      vi.advanceTimersByTime(PURCHASE_SUCCESS_AUTO_CLOSE_MS);
      fixture.detectChanges();
      expect(dialog()?.querySelector('h2')?.textContent).toContain('Confirmar compra');
    } finally {
      vi.useRealTimers();
    }
  });

  it('lets the student close the success step early, and then does not reopen it', () => {
    vi.useFakeTimers();
    try {
      clickCardPurchase('Escudo Rúnico');
      confirm();
      finishOrder('CONFIRMED');

      dialog()?.querySelector<HTMLButtonElement>('header button')?.click();
      fixture.detectChanges();
      expect(dialog()).toBeNull();
      expect(fixture.componentInstance.purchaseSuccess()).toBeNull();

      // Opening another offer before the timer would have fired is not closed by it.
      clickCardPurchase('Escudo Rúnico');
      vi.advanceTimersByTime(PURCHASE_SUCCESS_AUTO_CLOSE_MS);
      fixture.detectChanges();
      expect(dialog()?.querySelector('h2')?.textContent).toContain('Confirmar compra');
    } finally {
      vi.useRealTimers();
    }
  });

  it('shows the order in the tracking bar while it runs, and empties the bar once confirmed', () => {
    clickCardPurchase('Escudo Rúnico');
    confirm();

    expect(trackingBar()?.classList).not.toContain('tpi-sr-only');
    expect(statusRegion()?.textContent).toContain('Compra en proceso');
    expect(trackingBar()?.querySelector('app-cancel-order')).not.toBeNull();

    finishOrder('CONFIRMED');

    expect(statusRegion()?.textContent?.trim()).toBe('');
    expect(trackingBar()?.querySelector('app-cancel-order')).toBeNull();
    expect(trackingBar()?.classList).toContain('tpi-sr-only');
  });

  it('keeps the status live region in place before the order exists, so every change is announced', () => {
    const region = statusRegion();
    expect(region).not.toBeNull();
    expect(region?.textContent?.trim()).toBe('');
    expect(trackingBar()?.classList).toContain('tpi-sr-only');

    clickCardPurchase('Escudo Rúnico');
    expect(statusRegion()).toBe(region);

    confirm();
    expect(statusRegion()).toBe(region);
    expect(region?.textContent).toContain('Compra en proceso');

    finishOrder('REJECTED_INSUFFICIENT_FUNDS');
    expect(statusRegion()).toBe(region);
    expect(region?.textContent).toContain('La compra fue rechazada');
  });

  it('reloads catalog and account when an accepted order is tracked as PROCESSING, again on a new status, not twice for the same status, and when tracking is interrupted', () => {
    const component = fixture.componentInstance;
    const catalogReloadSpy = vi.spyOn(component.catalog, 'reload');
    reloadAccount.mockClear();

    clickCardPurchase('Escudo Rúnico');
    confirm();

    expect(trackingStub.event()?.status).toBe('PROCESSING');
    expect(reloadAccount).toHaveBeenCalledTimes(1);
    expect(catalogReloadSpy).toHaveBeenCalledTimes(1);

    fixture.detectChanges();
    expect(reloadAccount).toHaveBeenCalledTimes(1);
    expect(catalogReloadSpy).toHaveBeenCalledTimes(1);

    finishOrder('CONFIRMED');
    expect(reloadAccount).toHaveBeenCalledTimes(2);
    expect(catalogReloadSpy).toHaveBeenCalledTimes(2);

    fixture.detectChanges();
    expect(reloadAccount).toHaveBeenCalledTimes(2);
    expect(catalogReloadSpy).toHaveBeenCalledTimes(2);

    trackingStub.interrupted.set(true);
    fixture.detectChanges();
    expect(reloadAccount).toHaveBeenCalledTimes(3);
    expect(catalogReloadSpy).toHaveBeenCalledTimes(3);

    fixture.detectChanges();
    expect(reloadAccount).toHaveBeenCalledTimes(3);
    expect(catalogReloadSpy).toHaveBeenCalledTimes(3);
  });

  it('leaves a rejected order to the tracking bar, with no toast and no dialog', () => {
    clickCardPurchase('Escudo Rúnico');
    confirm();
    finishOrder('REJECTED_INSUFFICIENT_FUNDS');

    expect(dialog()).toBeNull();
    expect(toasts.error).not.toHaveBeenCalled();
    expect(toasts.success).not.toHaveBeenCalled();
    expect(toasts.warning).not.toHaveBeenCalled();
    expect(trackingBar()?.classList).not.toContain('tpi-sr-only');
    expect(statusRegion()?.textContent).toContain('La compra fue rechazada');
    expect(statusRegion()?.textContent).toContain(
      'No pudimos completar la compra. No se te cobró nada.',
    );
    // Both statuses refresh the balances: PROCESSING on reserve, and final status on release.
    expect(reloadAccount).toHaveBeenCalledTimes(2);
  });

  it('shows a cancellation by the student in the tracking bar without an error toast', () => {
    clickCardPurchase('Escudo Rúnico');
    confirm();

    fixture.componentInstance.onCancelOrder('order-1');
    fixture.detectChanges();

    expect(trackingStub.event()?.status).toBe('CANCELLED');
    expect(toasts.error).not.toHaveBeenCalled();
    expect(toasts.success).not.toHaveBeenCalled();
    expect(toasts.warning).not.toHaveBeenCalled();
    expect(statusRegion()?.textContent).toContain('Cancelaste la compra');
  });

  it('gives the focus back to the card "Comprar" when the student closes the processing confirmation', () => {
    const buy = card('Escudo Rúnico').querySelector<HTMLButtonElement>(
      'button[aria-label="Comprar Escudo Rúnico"]',
    );
    buy?.focus();
    expect(document.activeElement).toBe(buy);
    buy?.click();
    fixture.detectChanges();

    confirm();

    expect(dialog()?.textContent).toContain('Procesando la compra');
    cancelButton()?.click();
    fixture.detectChanges();
    expect(dialog()).toBeNull();
    expect(document.activeElement).toBe(buy);
  });

  it('resets the tracked order and its bar when the course changes while the order runs', () => {
    clickCardPurchase('Escudo Rúnico');
    confirm();
    expect(fixture.componentInstance.purchaseState().status).toBe('accepted');
    expect(statusRegion()?.textContent).toContain('Compra en proceso');

    fixture.componentRef.setInput('courseId', 'course-2');
    fixture.detectChanges();

    expect(trackingStub.reset).toHaveBeenCalled();
    expect(fixture.componentInstance.purchaseState().status).toBe('idle');
    expect(statusRegion()?.textContent?.trim()).toBe('');
    expect(trackingBar()?.querySelector('app-cancel-order')).toBeNull();
    expect(trackingBar()?.classList).toContain('tpi-sr-only');
  });

  it('warns in the tracking bar, not by toast, when the coins were charged but the item was not credited', () => {
    clickCardPurchase('Escudo Rúnico');
    confirm();
    finishOrder('SETTLED_UNCREDITED');

    expect(dialog()).toBeNull();
    expect(toasts.warning).not.toHaveBeenCalled();
    expect(toasts.error).not.toHaveBeenCalled();
    expect(toasts.success).not.toHaveBeenCalled();
    expect(trackingBar()?.classList).not.toContain('tpi-sr-only');
    expect(statusRegion()?.textContent).toContain('No pudimos entregarte el ítem');
    expect(statusRegion()?.textContent).toContain(
      'Se descontaron las monedas pero el ítem no se pudo acreditar. Contactá a un docente. No vuelvas a comprar el mismo ítem.',
    );
  });

  it('starts over with a fresh confirmation when the offer is opened again after its order ends', () => {
    clickCardPurchase('Escudo Rúnico');
    confirm();
    finishOrder('CONFIRMED');

    clickCardPurchase('Escudo Rúnico');

    expect(fixture.componentInstance.purchaseState().status).toBe('idle');
    expect(dialog()?.querySelector('h2')?.textContent).toContain('Confirmar compra');
    expect(confirmButton()?.disabled).toBe(false);
    expect(
      Array.from(dialog()?.querySelectorAll('button') ?? []).some(button =>
        button.textContent?.includes('Listo'),
      ),
    ).toBe(false);
  });

  it('buys with Enter while the dialog is open, and never while it is closed', () => {
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter' }));
    expect(orders.createOrder).not.toHaveBeenCalled();

    clickCardPurchase('Escudo Rúnico');
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter' }));
    fixture.detectChanges();

    expect(orders.createOrder).toHaveBeenCalledTimes(1);
  });

  it('keeps the dialog open and shows one translated inline error without raw problem details', () => {
    const error = apiError(
      'catalog-offer-out-of-stock',
      409,
      'Stock changed; choose another offer.',
    );
    Object.assign(error.problem, {
      errors: [{ field: 'offerId', message: 'Offer unavailable' }, null],
    });
    failWith(error);
    clickCardPurchase('Escudo Rúnico');
    confirm();
    expect(dialog()).not.toBeNull();
    expect(dialog()?.querySelector('generic-callout')?.textContent).toContain(
      i18n.t(PURCHASE_ERROR_KEYS.OUT_OF_STOCK),
    );
    expect(dialog()?.querySelector('.purchase-problem')).toBeNull();
    expect(dialog()?.textContent).not.toContain('Stock changed; choose another offer.');
    expect(dialog()?.textContent).not.toContain('offerId: Offer unavailable');
  });

  it('ignores the old request when navigating A to B to A during another purchase', () => {
    const oldRequest = new Subject<CreateOrderResponse>();
    const newRequest = new Subject<CreateOrderResponse>();
    orders.createOrder.mockReturnValueOnce(oldRequest).mockReturnValueOnce(newRequest);
    clickCardPurchase('Escudo Rúnico');
    confirm();
    fixture.componentRef.setInput('courseId', 'course-2');
    fixture.detectChanges();
    fixture.componentRef.setInput('courseId', 'course-1');
    fixture.detectChanges();
    clickCardPurchase('Escudo Rúnico');
    confirm();
    const starts = trackingStub.start.mock.calls.length;
    oldRequest.next({ ...ACCEPTED_ORDER, orderId: 'old-order' });
    fixture.detectChanges();
    expect(fixture.componentInstance.purchaseState().status).toBe('processing');
    expect(trackingStub.start.mock.calls.length).toBe(starts);
    newRequest.next({ ...ACCEPTED_ORDER, orderId: 'new-order' });
    fixture.detectChanges();
    expect(trackingStub.event()?.orderId).toBe('new-order');
  });

  it('keeps the confirmation processing when the order is accepted (202)', () => {
    clickCardPurchase('Escudo Rúnico');
    confirm();

    expect(dialog()?.textContent).toContain('Procesando la compra');
    expect(fixture.componentInstance.purchaseState().status).toBe('accepted');

    clickCardPurchase('Escudo Rúnico');

    expect(confirmButton()?.disabled).toBe(true);
    expect(dialog()?.querySelector('generic-spinner')).not.toBeNull();
  });

  it('leaves the confirmation of another offer open when the running order is accepted', () => {
    const pendingShield = new Subject<CreateOrderResponse>();
    orders.createOrder.mockReturnValueOnce(pendingShield);
    clickCardPurchase('Escudo Rúnico');
    confirm();
    cancelButton()?.click();
    fixture.detectChanges();
    clickCardPurchase('Vida Extra');

    pendingShield.next(ACCEPTED_ORDER);
    fixture.detectChanges();

    expect(dialog()?.textContent).toContain('Vida Extra');
    expect(confirmButton()?.disabled).toBe(true);
  });

  it('re-enables the confirmation, shows the reason and logs it when the request fails', () => {
    failWith(apiError('catalog-offer-not-found', 404));
    clickCardPurchase('Escudo Rúnico');
    confirm();

    expect(confirmButton()?.disabled).toBe(false);
    const callout = dialog()?.querySelector('generic-callout');
    expect(callout?.textContent).toContain('Esta oferta ya no está disponible.');
    expect(logger.warn).toHaveBeenCalledTimes(1);
    expect(logger.error).not.toHaveBeenCalled();
  });

  it('logs a failed purchase with the ids needed to trace it', () => {
    const failure = apiError('catalog-offer-out-of-stock', 409, 'Sin stock.');
    failWith(failure);
    clickCardPurchase('Escudo Rúnico');
    confirm();

    expect(logger.warn).toHaveBeenCalledWith('Marketplace purchase request failed', {
      offerId: 7,
      courseId: 'course-1',
      idempotencyKey: KEY_1,
      status: 409,
      slug: 'catalog-offer-out-of-stock',
      requestId: 'request-1',
      message: 'Sin stock.',
      error: failure,
    });
  });

  it('reuses the same idempotency key when retrying after a connection failure', () => {
    failWith(networkFailure());
    clickCardPurchase('Escudo Rúnico');
    confirm();
    confirm();

    expect(orders.createOrder).toHaveBeenCalledTimes(2);
    expect(orders.createOrder.mock.calls[0]?.[0].idempotencyKey).toBe(KEY_1);
    expect(orders.createOrder.mock.calls[1]?.[0].idempotencyKey).toBe(KEY_1);
  });

  it('treats a timed out request as a connection failure and retries with the same key', () => {
    failWith(new TimeoutError());
    clickCardPurchase('Escudo Rúnico');
    confirm();

    expect(confirmButton()?.disabled).toBe(false);
    expect(dialog()?.querySelector('generic-callout')?.textContent).toContain(
      i18n.t(PURCHASE_ERROR_KEYS.CONNECTION),
    );

    confirm();

    expect(orders.createOrder).toHaveBeenCalledTimes(2);
    expect(orders.createOrder.mock.calls[1]?.[0].idempotencyKey).toBe(KEY_1);
  });

  it('uses a new idempotency key when retrying after a conflict (409)', () => {
    failWith(
      apiError(
        'catalog-offer-out-of-stock',
        409,
        "La oferta con id '7' no tiene stock disponible.",
      ),
    );
    clickCardPurchase('Escudo Rúnico');
    confirm();

    expect(dialog()?.querySelector('generic-callout')?.textContent).toContain(
      i18n.t(PURCHASE_ERROR_KEYS.OUT_OF_STOCK),
    );
    expect(dialog()?.textContent).not.toContain("id '7'");

    confirm();

    expect(orders.createOrder.mock.calls[0]?.[0].idempotencyKey).toBe(KEY_1);
    expect(orders.createOrder.mock.calls[1]?.[0].idempotencyKey).toBe(KEY_2);
  });

  it('explains an unpublished offer (409) without leaking RFC problem detail', () => {
    failWith(
      apiError(
        'catalog-offer-inactive',
        409,
        "La oferta con id '7' no está publicada actualmente.",
      ),
    );
    clickCardPurchase('Escudo Rúnico');
    confirm();

    expect(dialog()?.querySelector('generic-callout')?.textContent).toContain(
      i18n.t(PURCHASE_ERROR_KEYS.OFFER_INACTIVE),
    );
    expect(dialog()?.querySelector('.purchase-problem')).toBeNull();
    expect(dialog()?.textContent).not.toContain("id '7'");
  });

  it('shows a specific translated message in the single callout when life cap is reached', () => {
    failWith(
      apiError(
        'life-cap-reached',
        422,
        'Ya alcanzaste el máximo de vidas permitido en este curso.',
        {
          code: 'MARKET_LIFE_CAP_REACHED',
          params: { maxLives: 5, requestedLives: 1, purchasableLives: 0 },
        },
      ),
    );
    clickCardPurchase('Vida Extra');
    confirm();

    const callouts = dialog()?.querySelectorAll('generic-callout') ?? [];
    expect(callouts.length).toBe(1);
    expect(callouts[0]?.textContent).toContain(
      i18n.t(PURCHASE_ERROR_KEYS.LIFE_CAP_REACHED_MAX, { maxLives: 5 }),
    );
    expect(dialog()?.querySelector('.purchase-problem')).toBeNull();
    expect(dialog()?.textContent).not.toContain(
      'Ya alcanzaste el máximo de vidas permitido en este curso.',
    );
  });

  it('shows a specific translated message in the callout when life cap is reached without maxLives param', () => {
    failWith(
      apiError(
        'life-cap-reached',
        422,
        'Ya alcanzaste el máximo de vidas permitido en este curso.',
        {
          code: 'MARKET_LIFE_CAP_REACHED',
        },
      ),
    );
    clickCardPurchase('Vida Extra');
    confirm();

    const callouts = dialog()?.querySelectorAll('generic-callout') ?? [];
    expect(callouts.length).toBe(1);
    expect(callouts[0]?.textContent).toContain(i18n.t(PURCHASE_ERROR_KEYS.LIFE_CAP_REACHED));
    expect(dialog()?.querySelector('.purchase-problem')).toBeNull();
  });

  it('shows the generic message, logs it and uses a new key after an unexpected error', () => {
    failWith(new Error('boom'));
    clickCardPurchase('Escudo Rúnico');
    confirm();

    expect(dialog()?.querySelector('generic-callout')?.textContent).toContain(
      i18n.t(PURCHASE_ERROR_KEYS.GENERIC),
    );
    expect(logger.warn).toHaveBeenCalledTimes(1);

    confirm();

    expect(orders.createOrder.mock.calls[1]?.[0].idempotencyKey).toBe(KEY_2);
  });

  it('keeps a late failure on its own offer while another offer is open', () => {
    const pendingShield = new Subject<CreateOrderResponse>();
    orders.createOrder.mockReturnValueOnce(pendingShield);
    clickCardPurchase('Escudo Rúnico');
    confirm();

    clickCardPurchase('Vida Extra');
    expect(confirmButton()?.disabled).toBe(true);

    pendingShield.error(
      apiError(
        'catalog-offer-out-of-stock',
        409,
        "La oferta con id '7' no tiene stock disponible.",
      ),
    );
    fixture.detectChanges();

    expect(dialog()?.textContent).toContain('Vida Extra');
    expect(dialog()?.querySelector('generic-callout')).toBeNull();
    expect(confirmButton()?.disabled).toBe(false);

    clickCardPurchase('Escudo Rúnico');

    expect(dialog()?.querySelector('generic-callout')?.textContent).toContain(
      i18n.t(PURCHASE_ERROR_KEYS.OUT_OF_STOCK),
    );
  });

  it('keeps the failure when the student reopens the same offer', () => {
    failWith(apiError('catalog-offer-not-found', 404));
    clickCardPurchase('Escudo Rúnico');
    confirm();

    clickCardPurchase('Escudo Rúnico');

    expect(dialog()?.querySelector('generic-callout')?.textContent).toContain(
      i18n.t(PURCHASE_ERROR_KEYS.OFFER_GONE),
    );
  });

  it('forgets a failed purchase when the course changes', () => {
    failWith(apiError('catalog-offer-not-found', 404));
    clickCardPurchase('Escudo Rúnico');
    confirm();

    fixture.componentRef.setInput('courseId', 'course-2');
    fixture.detectChanges();
    clickCardPurchase('Escudo Rúnico');

    expect(dialog()?.querySelector('generic-callout')).toBeNull();
    expect(confirmButton()?.disabled).toBe(false);
  });

  it('ignores the late answer of a purchase started in the previous course', () => {
    const pendingShield = new Subject<CreateOrderResponse>();
    orders.createOrder.mockReturnValueOnce(pendingShield);
    clickCardPurchase('Escudo Rúnico');
    confirm();

    fixture.componentRef.setInput('courseId', 'course-2');
    fixture.detectChanges();
    clickCardPurchase('Escudo Rúnico');
    expect(confirmButton()?.disabled).toBe(false);

    pendingShield.error(apiError('catalog-offer-not-found', 404));
    fixture.detectChanges();

    expect(dialog()?.querySelector('generic-callout')).toBeNull();
    expect(confirmButton()?.disabled).toBe(false);
  });

  it('keeps the key of the current purchase when a request from the previous course answers', () => {
    const pendingShield = new Subject<CreateOrderResponse>();
    orders.createOrder.mockReturnValueOnce(pendingShield);
    clickCardPurchase('Escudo Rúnico');
    confirm();

    (TestBed.inject(MarketplaceService) as unknown as MarketplaceServiceStub).offers.update(
      offers => offers?.map(offer => ({ ...offer, courseId: 'course-2' })),
    );
    fixture.componentRef.setInput('courseId', 'course-2');
    fixture.detectChanges();
    failWith(networkFailure());
    clickCardPurchase('Vida Extra');
    confirm();

    pendingShield.next(ACCEPTED_ORDER);
    pendingShield.complete();
    confirm();

    expect(orders.createOrder.mock.calls[1]?.[0].idempotencyKey).toBe(KEY_2);
    expect(orders.createOrder.mock.calls[2]?.[0].idempotencyKey).toBe(KEY_2);
  });

  it('uses a new idempotency key when buying a different offer after a connection failure', () => {
    failWith(networkFailure());
    clickCardPurchase('Escudo Rúnico');
    confirm();

    clickCardPurchase('Vida Extra');
    confirm();

    expect(orders.createOrder.mock.calls[1]?.[0]).toEqual({
      offerId: 8,
      courseId: 'course-1',
      idempotencyKey: KEY_2,
    });
  });

  it('keeps the retry key of an offer while another offer fails', () => {
    failWith(new TimeoutError());
    clickCardPurchase('Escudo Rúnico');
    confirm();

    failWith(apiError('catalog-offer-not-found', 404));
    clickCardPurchase('Vida Extra');
    confirm();

    clickCardPurchase('Escudo Rúnico');
    confirm();

    expect(orders.createOrder.mock.calls[1]?.[0].idempotencyKey).toBe(KEY_2);
    expect(orders.createOrder.mock.calls[2]?.[0]).toEqual({
      offerId: 7,
      courseId: 'course-1',
      idempotencyKey: KEY_1,
    });
  });

  it('uses a new idempotency key for the same offer in another course', () => {
    failWith(networkFailure());
    clickCardPurchase('Escudo Rúnico');
    confirm();

    const marketplace = TestBed.inject(MarketplaceService) as unknown as MarketplaceServiceStub;
    marketplace.offers.set([{ ...SHIELD, courseId: 'course-2' }]);
    fixture.componentRef.setInput('courseId', 'course-2');
    fixture.detectChanges();
    clickCardPurchase('Escudo Rúnico');
    confirm();

    expect(orders.createOrder.mock.calls[1]?.[0]).toEqual({
      offerId: 7,
      courseId: 'course-2',
      idempotencyKey: KEY_2,
    });
  });

  it('clears the previous error when opening a different offer', () => {
    failWith(apiError('catalog-offer-not-found', 404));
    clickCardPurchase('Escudo Rúnico');
    confirm();

    clickCardPurchase('Vida Extra');

    expect(dialog()?.textContent).toContain('Vida Extra');
    expect(dialog()?.querySelector('generic-callout')).toBeNull();
  });

  it('shows a sold-out offer without allowing a purchase dialog', () => {
    const soldOutCard = card('Impulso Agotado');
    const button = Array.from(soldOutCard.querySelectorAll<HTMLButtonElement>('button')).find(
      candidate => candidate.textContent?.trim() === 'Agotada',
    );

    expect(button?.disabled).toBe(true);
    button?.click();
    fixture.detectChanges();
    expect(dialog()).toBeNull();
    expect(orders.createOrder).not.toHaveBeenCalled();
  });

  it('blocks confirming another offer while a purchase is in flight', () => {
    orders.createOrder.mockReturnValue(new Subject<CreateOrderResponse>());
    clickCardPurchase('Escudo Rúnico');
    confirm();

    clickCardPurchase('Vida Extra');

    expect(confirmButton()?.disabled).toBe(true);
    expect(dialog()?.querySelector('generic-spinner')).toBeNull();
  });

  function cancelButton(): HTMLButtonElement | undefined {
    return Array.from(dialog()?.querySelectorAll('button') ?? []).find(b =>
      b.textContent?.includes('Cancelar'),
    );
  }

  it('closes the modal from "Cancelar" without ordering anything', () => {
    clickCardPurchase('Escudo Rúnico');

    cancelButton()?.click();
    fixture.detectChanges();

    expect(dialog()).toBeNull();
    expect(orders.createOrder).not.toHaveBeenCalled();
  });

  it('keeps the purchase processing when "Cancelar" closes the modal', () => {
    orders.createOrder.mockReturnValue(new Subject<CreateOrderResponse>());
    clickCardPurchase('Escudo Rúnico');
    confirm();

    cancelButton()?.click();
    fixture.detectChanges();
    expect(dialog()).toBeNull();

    clickCardPurchase('Escudo Rúnico');
    expect(confirmButton()?.disabled).toBe(true);
    expect(dialog()?.querySelector('generic-spinner')).not.toBeNull();
    expect(orders.createOrder).toHaveBeenCalledTimes(1);
  });

  it('shows cancel button when tracking an in-progress cancellable order', () => {
    trackingStub.start({
      orderId: 'order-1',
      courseId: 'course-1',
      offerId: 1,
      status: 'PROCESSING',
      createdAt: '2026-09-27T10:00:00Z',
    });
    fixture.detectChanges();

    const cancelComponent = host.querySelector('app-cancel-order');
    expect(cancelComponent).not.toBeNull();
    expect(cancelComponent?.textContent).toContain('Cancelar compra');
  });

  it('cancels the order, updates tracking to CANCELLED and reloads catalog and balance on success', () => {
    trackingStub.start({
      orderId: 'order-1',
      courseId: 'course-1',
      offerId: 1,
      status: 'PROCESSING',
      createdAt: '2026-09-27T10:00:00Z',
    });
    fixture.detectChanges();

    fixture.componentInstance.onCancelOrder('order-1');
    fixture.detectChanges();

    expect(orders.cancelOrder).toHaveBeenCalledWith('order-1');
    expect(reloadAccount).toHaveBeenCalled();
    expect(trackingStub.event()?.status).toBe('CANCELLED');
    expect(trackingStub.event()?.reason).toBe('CANCELLED_BY_STUDENT');
  });

  it('displays cancel notice on 409 ORDER_NOT_CANCELLABLE while continuing tracking', () => {
    trackingStub.start({
      orderId: 'order-1',
      courseId: 'course-1',
      offerId: 1,
      status: 'PROCESSING',
      createdAt: '2026-09-27T10:00:00Z',
    });
    fixture.detectChanges();

    orders.cancelOrder.mockReturnValueOnce(
      throwError(
        () =>
          new HttpErrorResponse({
            status: 409,
            error: { error: 'ORDER_NOT_CANCELLABLE' },
          }),
      ),
    );

    fixture.componentInstance.onCancelOrder('order-1');
    fixture.detectChanges();

    expect(fixture.componentInstance.cancelNotice()).toContain('Ya no se puede cancelar');
    expect(trackingStub.event()?.status).toBe('PROCESSING');
  });

  it('disables the purchase confirmation button synchronously on the first click before detectChanges (R21)', () => {
    const pendingOrder = new Subject<CreateOrderResponse>();
    orders.createOrder.mockReturnValueOnce(pendingOrder.asObservable());

    clickCardPurchase('Escudo Rúnico');

    const confirmBtn = confirmButton()!;
    expect(confirmBtn.disabled).toBe(false);

    confirmBtn.click();

    // Without calling fixture.detectChanges(), the confirm button is already disabled on the DOM.
    expect(orders.createOrder).toHaveBeenCalledTimes(1);
    expect(confirmBtn.disabled).toBe(true);
  });
});
