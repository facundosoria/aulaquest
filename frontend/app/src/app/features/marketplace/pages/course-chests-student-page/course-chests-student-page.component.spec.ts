import { WritableSignal, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { Subject, of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { WalletFlightService } from '../../../../core/layout/wallet-flight/wallet-flight.service';
import { ToastService } from '../../../../core/services/toast.service';
import {
  ChestOrderStatusEvent,
  ChestPurchaseOrderResponse,
  ChestPurchaseRequest,
  ChestStudentView,
  OrderChestReward,
} from '../../data-access/chest.models';
import { ChestStudentService } from '../../data-access/chest-student.service';
import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import {
  CourseWallet,
  MarketHeaderDataService,
} from '../../data-access/market-header-data.service';
import {
  CHEST_COINS_CREDIT_LATE_MS,
  CHEST_COINS_CREDIT_RELOADS_MS,
  CourseChestsStudentPageComponent,
} from './course-chests-student-page.component';
import { MARKET_LIST_POLL_MS } from '../../data-access/market-list-live-refresh';

describe('CourseChestsStudentPageComponent', () => {
  let fixture: ComponentFixture<CourseChestsStudentPageComponent>;
  let component: CourseChestsStudentPageComponent;

  let chestsSignal: WritableSignal<readonly ChestStudentView[] | undefined>;
  let isLoadingSignal: WritableSignal<boolean>;
  let errorSignal: WritableSignal<unknown>;

  let mockWallet: WritableSignal<CourseWallet | null>;
  let mockLives: { currentLives: number; maxLives: number } | undefined;
  let reloadAccountSpy: () => void;
  let reloadChestsSpy: () => void;

  let flySpy: ReturnType<typeof vi.fn>;
  let purchaseSubject: Subject<ChestPurchaseOrderResponse>;
  let trackOrderSubject: Subject<ChestOrderStatusEvent>;
  let toastSpy: {
    error: (title: string, message: string) => void;
    success: (title: string, message: string) => void;
    info: (title: string, message: string) => void;
  };

  const mockChests: readonly ChestStudentView[] = [
    {
      chestId: 10,
      courseId: 'course-1',
      name: 'Cofre Novato',
      coinPrice: 100,
      showProbabilities: true,
      purchaseLimit: {
        maxPerStudent: 3,
        period: 'WEEK',
        remainingInPeriod: 2,
      },
      prizes: [
        {
          prizeId: 1,
          rewardKind: 'ITEM',
          rarity: 'COMMON',
          probability: 80,
          itemType: 'SHIELD',
          name: 'Escudo Simple',
        },
        {
          prizeId: 2,
          rewardKind: 'ITEM',
          rarity: 'RARE',
          probability: 20,
          itemType: 'BOOST_XP',
          name: 'Poción Pequeña',
        },
      ],
    },
    {
      chestId: 20,
      courseId: 'course-1',
      name: 'Cofre Épico',
      coinPrice: 500,
      showProbabilities: false,
      prizes: [
        {
          prizeId: 3,
          rewardKind: 'ITEM',
          rarity: 'EPIC',
          itemType: 'LIFE',
          name: 'Corazón Adicional',
        },
      ],
    },
  ];

  const mockDrawnPrize: OrderChestReward = {
    rewardId: 501,
    chestId: 10,
    chestName: 'Cofre Novato',
    rewardName: 'Poción Pequeña',
    rarity: 'RARE',
    itemType: 'BOOST_XP',
    itemValue: 200,
    iconShape: 1,
    iconVariant: 'azure',
  };

  beforeEach(async () => {
    chestsSignal = signal<readonly ChestStudentView[] | undefined>(mockChests);
    isLoadingSignal = signal(false);
    errorSignal = signal(undefined);

    mockWallet = signal<CourseWallet | null>({ available: 300, reserved: 0 });
    mockLives = undefined;
    reloadAccountSpy = vi.fn();
    reloadChestsSpy = vi.fn();

    purchaseSubject = new Subject();
    trackOrderSubject = new Subject();
    toastSpy = { error: vi.fn(), success: vi.fn(), info: vi.fn() };
    flySpy = vi.fn();

    const mockChestService = {
      chests: vi.fn().mockReturnValue({
        value: chestsSignal.asReadonly(),
        hasValue: () => chestsSignal() !== undefined,
        isLoading: isLoadingSignal.asReadonly(),
        error: errorSignal.asReadonly(),
        reload: reloadChestsSpy,
      }),
      purchase: vi.fn().mockImplementation(() => purchaseSubject.asObservable()),
      trackOrder: vi.fn().mockImplementation(() => trackOrderSubject.asObservable()),
      getOrder: vi.fn().mockReturnValue(
        of({
          orderId: 'ord-pending',
          courseId: 'course-1',
          coinPrice: 100,
          status: 'CONFIRMED',
          createdAt: '2026-10-26T12:00:00Z',
          drawnPrize: mockDrawnPrize,
        }),
      ),
    };

    const mockHeaderData = {
      accountErrorOf: vi.fn().mockReturnValue(false),
      accountLoadingOf: vi.fn().mockReturnValue(false),
      walletOf: vi.fn().mockImplementation(() => mockWallet()),
      accountOf: vi.fn().mockImplementation(() => mockLives),
      reloadAccount: reloadAccountSpy,
      refreshOpenAccount: vi.fn(),
      openAccount: vi.fn(),
      assigned: { isLoading: signal(false) },
      courses: signal([]),
    };

    const mockContext = {
      courseName: vi.fn().mockReturnValue(signal('Testing Course')),
      canSeeOwnInventory: signal(true),
    };

    await TestBed.configureTestingModule({
      imports: [CourseChestsStudentPageComponent],
      providers: [
        provideRouter([]),
        { provide: ChestStudentService, useValue: mockChestService },
        { provide: MarketHeaderDataService, useValue: mockHeaderData },
        { provide: CourseMarketContextService, useValue: mockContext },
        { provide: ToastService, useValue: toastSpy },
        { provide: WalletFlightService, useValue: { fly: flySpy } },
        provideFakeI18n({
          'marketplace.chests.student.title': 'Cofres de recompensa',
          'marketplace.chests.student.subtitle': 'Abrí cofres del curso',
          'marketplace.chests.student.emptyTitle': 'No hay cofres disponibles',
          'marketplace.chests.student.emptyDescription': 'El docente todavía no publicó cofres.',
          'marketplace.chests.student.errorTitle': 'Error al cargar los cofres',
          'marketplace.chests.student.orderFailed': 'No se pudo completar la apertura.',
          'marketplace.chests.student.openFailedTitle': 'No se pudo abrir el cofre',
          'marketplace.chests.student.pick': 'Elegir',
          'marketplace.chests.student.pickAria': 'Elegir cofre {{ name }}',
          'marketplace.chests.student.back': 'Volver a los cofres',
          'common.actions.back': 'Volver',
          'common.actions.backTo': 'Volver a {{ name }}',
          'marketplace.chests.student.prizesTitle': 'Qué puede tocar',
          'marketplace.chests.student.remainingInPeriod': '{{ remaining }} restantes',
          'marketplace.chests.student.openFor': 'Abrir por {{ price }} monedas',
          'marketplace.chests.student.openAnother': 'Abrir otro por {{ price }} monedas',
          'marketplace.chests.student.insufficientBalance':
            'No tenés monedas suficientes (precio: {{ price }}, disponible: {{ balance }})',
          'marketplace.chests.student.limitReached': 'Alcanzaste el límite de compras permitido.',
          'marketplace.chests.student.youWon': '¡Obtuviste: {{ name }}!',
          'marketplace.chests.student.lifeNotCredited':
            'Te tocó {{ name }}, pero no se pudo acreditar: ya tenés el máximo de vidas.',
          'marketplace.chests.student.spinning': 'Sorteando recompensa...',
          'marketplace.chests.student.announcementWon':
            '¡Felicitaciones! ¡Obtuviste {{ name }}, de rareza {{ rarity }}!',
          'marketplace.shop.insufficientBalance': 'Saldo insuficiente',
          'marketplace.shop.blockedAria': '{{ name }}: {{ reason }}',
          'marketplace.chests.student.confirmedTitle': '¡Compra confirmada!',
          'marketplace.chests.student.confirmedPrizePending':
            '¡Compra realizada con éxito! Tu premio aparecerá en tu inventario o en tus órdenes de compra.',
          'marketplace.chests.student.retryLoadPrize': 'Reintentar cargar premio',
          'marketplace.chests.student.coinsCreditLate':
            'Las monedas todavía no se acreditaron. Revisá tu saldo en unos minutos.',
          'marketplace.chests.student.coinsCreditedSoon':
            'Las monedas se acreditan en tu saldo en unos segundos.',
          'marketplace.chests.coinsPrize.nameMany': '{{ amount }} monedas',
          'marketplace.chests.student.xpCreditedSoon':
            'El XP se suma a tu progreso en unos segundos.',
          'marketplace.chests.xpPrize.name': '{{ amount }} XP',
          'marketplace.chests.rarity.COMMON': 'Común',
          'marketplace.chests.rarity.RARE': 'Raro',
          'marketplace.chests.rarity.EPIC': 'Épico',
          'marketplace.chests.rarity.LEGENDARY': 'Legendario',
        }),
      ],
    }).compileComponents();

    fixture = TestBed.createComponent(CourseChestsStudentPageComponent);
    component = fixture.componentInstance;
    fixture.componentRef.setInput('courseId', 'course-1');
    fixture.detectChanges();
  });

  it('renders loading state when resource is loading on first load', () => {
    chestsSignal.set(undefined);
    isLoadingSignal.set(true);
    const fresh = TestBed.createComponent(CourseChestsStudentPageComponent);
    fresh.componentRef.setInput('courseId', 'course-1');
    fresh.detectChanges();

    const root = fresh.nativeElement as HTMLElement;
    expect(root.querySelector('.loading-grid')).toBeTruthy();
  });

  it('opens the chosen chest at the top of the page, not where the picker was scrolled to', () => {
    fixture.detectChanges();
    const scroller = document.createElement('div');
    scroller.style.overflowY = 'auto';
    document.body.appendChild(scroller);
    scroller.appendChild(fixture.nativeElement as HTMLElement);
    // jsdom does not lay out, so scrollTop only keeps a value if the property is redefined.
    let top = 400;
    Object.defineProperty(scroller, 'scrollTop', {
      get: () => top,
      set: (v: number) => (top = v),
      configurable: true,
    });

    component.selectChest(mockChests[0]);

    expect(top).toBe(0);
    scroller.remove();
  });

  it('keeps the open chest on screen while the catalog reloads', () => {
    component.selectChest(mockChests[0]);
    isLoadingSignal.set(true);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('.loading-grid')).toBeNull();
    expect(root.querySelector('.open-view')).toBeTruthy();
  });

  it('renders error state with retry on first-load failure', () => {
    chestsSignal.set(undefined);
    errorSignal.set(new Error('Network error'));
    const fresh = TestBed.createComponent(CourseChestsStudentPageComponent);
    fresh.componentRef.setInput('courseId', 'course-1');
    fresh.detectChanges();

    const root = fresh.nativeElement as HTMLElement;
    expect(root.querySelector('app-error-state')).toBeTruthy();
  });

  it('renders empty state when no chests exist', () => {
    chestsSignal.set([]);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('.empty')).toBeTruthy();
    expect(root.textContent).toContain('No hay cofres disponibles');
  });

  it('renders chest cards in the picker and navigates into open view', () => {
    const root = fixture.nativeElement as HTMLElement;
    const cards = root.querySelectorAll('app-chest-card');
    expect(cards.length).toBe(2);

    // Pick first chest
    component.selectChest(mockChests[0]);
    fixture.detectChanges();

    expect(root.querySelector('.open-view')).toBeTruthy();
    expect(root.textContent).toContain('Cofre Novato');
    expect(root.textContent).toContain('Qué puede tocar');

    // Click back button
    component.closeChest();
    fixture.detectChanges();

    expect(root.querySelector('.picker-view')).toBeTruthy();
  });

  describe('the open chest as a page of its own', () => {
    const root = (): HTMLElement => fixture.nativeElement as HTMLElement;

    it('links back to the chests saying so, with no visible title over the chest', () => {
      component.selectChest(mockChests[0]);
      fixture.detectChanges();

      // The back link of the professor market screens: "Volver a …", the chest names itself.
      const back = root().querySelector<HTMLAnchorElement>('app-back-link a');
      expect(back?.textContent).toContain('Volver a los cofres');
      expect(back?.getAttribute('href')).toContain('/chests');
      expect(back?.getAttribute('href')).not.toContain('chest=');
      expect(root().querySelector('.page-title')).toBeNull();
      expect(root().querySelector('generic-title.tpi-sr-only')?.textContent).toContain(
        'Cofre Novato',
      );
      expect(root().querySelector('.open-view .open-head')).toBeNull();
    });

    it('keeps the list header while no chest is open', () => {
      expect(root().querySelector('app-back-link')).toBeNull();
      expect(root().querySelector('.page-title')?.textContent).toContain('Cofres de recompensa');
    });

    it('names the open chest in the address, so going back closes it', async () => {
      const router = TestBed.inject(Router);
      component.selectChest(mockChests[1]);
      await fixture.whenStable();
      expect(router.url).toContain(`chest=${mockChests[1].chestId}`);

      // The back link (or the browser) drops the chest from the address.
      await router.navigateByUrl('/');
      fixture.detectChanges();
      await fixture.whenStable();

      expect(component.selected()).toBeNull();
      expect(root().querySelector('.picker-view')).toBeTruthy();
    });

    it('opens the chest the address names', async () => {
      await TestBed.inject(Router).navigateByUrl(`/?chest=${mockChests[1].chestId}`);
      fixture.detectChanges();
      await fixture.whenStable();

      expect(component.selected()?.chestId).toBe(mockChests[1].chestId);
    });

    it('hides the way back while the chest is being opened, keeping its place', () => {
      component.selectChest(mockChests[0]);
      component.purchasing.set(true);
      fixture.detectChanges();

      const back = root().querySelector('app-back-link');
      expect(back?.classList.contains('waiting')).toBe(true);
      expect(back?.hasAttribute('inert')).toBe(true);

      component.purchasing.set(false);
      fixture.detectChanges();
      expect(back?.classList.contains('waiting')).toBe(false);
      expect(back?.hasAttribute('inert')).toBe(false);
    });

    it('restores the chest parameter in the address if the browser navigates back while busy', async () => {
      const router = TestBed.inject(Router);
      component.selectChest(mockChests[0]);
      await fixture.whenStable();
      expect(router.url).toContain(`chest=${mockChests[0].chestId}`);

      // While the roulette spins / chest is busy
      component.purchasing.set(true);
      fixture.detectChanges();

      // Browser back is pressed, dropping ?chest=
      await router.navigateByUrl('/');
      fixture.detectChanges();
      await fixture.whenStable();

      // Chest stays open because it is busy
      expect(component.selected()?.chestId).toBe(mockChests[0].chestId);
      // And the address was restored with replaceUrl so ?chest= remains in the URL
      expect(router.url).toContain(`chest=${mockChests[0].chestId}`);

      // Once busy ends, navigating back closes the chest
      component.purchasing.set(false);
      fixture.detectChanges();

      await router.navigateByUrl('/');
      fixture.detectChanges();
      await fixture.whenStable();

      expect(component.selected()).toBeNull();
      expect(root().querySelector('.picker-view')).toBeTruthy();
    });
  });

  it('pages the picker by the size the student picks, from the first page', () => {
    const root = fixture.nativeElement as HTMLElement;
    const cards = (): number => root.querySelectorAll('app-chest-card').length;
    chestsSignal.set(
      Array.from({ length: 30 }, (_, i) => ({ ...mockChests[0], chestId: 100 + i })),
    );
    fixture.detectChanges();
    expect(cards()).toBe(12);
    component.onPageChange(2);

    component.setPageSize(24);
    fixture.detectChanges();

    expect((component as unknown as { page(): number }).page()).toBe(0);
    expect(cards()).toBe(24);
  });

  it('accepts a typed page size like 35 and keeps the size on 0, 101 or 2.5', () => {
    const paging = component as unknown as { pageSize(): number };
    component.setPageSize(35);
    expect(paging.pageSize()).toBe(35);

    for (const bad of [0, 101, 2.5]) component.setPageSize(bad);
    expect(paging.pageSize()).toBe(35);
  });

  it('disables purchase and warns if balance is insufficient', () => {
    // Chest 2 costs 500, wallet has 300
    component.selectChest(mockChests[1]);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('No tenés monedas suficientes');

    const button = root.querySelector<HTMLButtonElement>('.buttons-row button');
    expect(button?.disabled).toBe(true);
  });

  it('runs complete purchase flow: opens chest, tracks order, spins roulette and reveals prize', () => {
    component.selectChest(mockChests[0]);
    fixture.detectChanges();

    // Student clicks Open (costs 100, wallet has 300)
    component.openChest(mockChests[0]);
    fixture.detectChanges();

    expect(component.purchasing()).toBe(true);

    // Backend accepts purchase order
    purchaseSubject.next({
      orderId: 'ord-123',
      status: 'ACCEPTED',
      courseId: 'course-1',
      sseStreamUrl: '/stream',
      createdAt: new Date().toISOString(),
    });
    fixture.detectChanges();

    expect(component.tracking()).toBe(true);
    expect(component.spinning()).toBe(true);

    // SSE event delivers the drawn prize
    trackOrderSubject.next({
      orderId: 'ord-123',
      courseId: 'course-1',
      offerId: 0,
      status: 'CONFIRMED',
      createdAt: new Date().toISOString(),
      drawnPrize: mockDrawnPrize,
    });
    fixture.detectChanges();

    expect(component.tracking()).toBe(false);
    expect(component.round()?.winner).toEqual(mockDrawnPrize);

    // Roulette stops
    component.onRouletteStopped(mockDrawnPrize);
    fixture.detectChanges();

    expect(component.spinning()).toBe(false);
    expect(component.wonPrize()).toEqual(mockDrawnPrize);

    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('¡Obtuviste: Poción Pequeña!');
    expect(root.textContent).toContain('Abrir otro por 100 monedas');

    expect(reloadAccountSpy).toHaveBeenCalled();
    expect(reloadChestsSpy).toHaveBeenCalled();
    expect(flySpy).toHaveBeenCalledTimes(1);
    // The prize takes off from the art of the tile the roulette stopped on.
    const winnerArt = root.querySelector('[data-roulette-winner] app-item-art');
    expect(winnerArt).not.toBeNull();
    expect(flySpy).toHaveBeenCalledWith(
      expect.objectContaining({ tier: 1, variant: 'azure' }),
      winnerArt,
    );
  });

  it('says a drawn life was not credited when the student already had every life', () => {
    mockLives = { currentLives: 3, maxLives: 3 };
    const life = { ...mockDrawnPrize, itemType: 'LIFE' as const, rewardName: 'Vidilla' };
    component.selectChest(mockChests[0]);
    component.openChest(mockChests[0]);
    component.onRouletteStopped(life);
    fixture.detectChanges();

    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('ya tenés el máximo de vidas');
    expect(root.textContent).not.toContain('¡Obtuviste: Vidilla!');
    expect(component.announcement()).toContain('no se pudo acreditar');
    expect(flySpy).not.toHaveBeenCalled();
  });

  it('uses refreshed limits and prices for the selected chest after an opening', () => {
    component.selectChest(mockChests[0]);
    component.onRouletteStopped(mockDrawnPrize);
    chestsSignal.set([
      {
        ...mockChests[0],
        coinPrice: 150,
        purchaseLimit: { maxPerStudent: 3, period: 'WEEK', remainingInPeriod: 0 },
      },
    ]);
    fixture.detectChanges();

    expect(component.selected()?.coinPrice).toBe(150);
    expect(component.selected()?.purchaseLimit?.remainingInPeriod).toBe(0);
    const button = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '.buttons-row button',
    );
    expect(button?.disabled).toBe(true);
    component.openChest(component.selected()!);
    expect(TestBed.inject(ChestStudentService).purchase).not.toHaveBeenCalled();
  });

  it('prevents another purchase while the catalog refreshes', () => {
    component.selectChest(mockChests[0]);
    isLoadingSignal.set(true);
    component.openChest(mockChests[0]);
    expect(TestBed.inject(ChestStudentService).purchase).not.toHaveBeenCalled();
  });

  it('clears a selected chest removed from the refreshed catalog', () => {
    component.selectChest(mockChests[0]);
    chestsSignal.set([mockChests[1]]);
    expect(component.selected()).toBeNull();
    component.openChest(mockChests[0]);
    expect(TestBed.inject(ChestStudentService).purchase).not.toHaveBeenCalled();
  });

  it('handles order failure gracefully with toast message', () => {
    component.selectChest(mockChests[0]);
    fixture.detectChanges();

    component.openChest(mockChests[0]);

    purchaseSubject.next({
      orderId: 'ord-failed',
      status: 'ACCEPTED',
      courseId: 'course-1',
      sseStreamUrl: '/stream',
      createdAt: new Date().toISOString(),
    });
    fixture.detectChanges();

    // Order failed in settlement
    trackOrderSubject.next({
      orderId: 'ord-failed',
      courseId: 'course-1',
      offerId: 0,
      status: 'REJECTED',
      createdAt: new Date().toISOString(),
    });
    fixture.detectChanges();

    expect(component.spinning()).toBe(false);
    // The list loaded fine: the title names the failed opening, not a loading error.
    expect(toastSpy.error).toHaveBeenCalledWith(
      'No se pudo abrir el cofre',
      'No se pudo completar la apertura.',
    );
    expect(reloadAccountSpy).toHaveBeenCalled();
  });

  function getPurchaseKey(purchaseMock: ReturnType<typeof vi.fn>, callIndex: number): string {
    const call = purchaseMock.mock.calls[callIndex] as unknown as [
      string,
      number,
      ChestPurchaseRequest,
    ];
    return call[2].idempotencyKey;
  }

  it('reuses the same idempotency key when retrying after timeout or network error', () => {
    component.selectChest(mockChests[0]);
    fixture.detectChanges();

    component.openChest(mockChests[0]);
    const mockService = TestBed.inject(ChestStudentService);
    const purchaseMock = mockService.purchase as unknown as ReturnType<typeof vi.fn>;
    expect(purchaseMock).toHaveBeenCalledTimes(1);
    const firstKey = getPurchaseKey(purchaseMock, 0);
    expect(firstKey).toBeTruthy();

    // Simulate network error on purchase
    purchaseSubject.error(new Error('Network error'));
    fixture.detectChanges();

    expect(component.purchasing()).toBe(false);

    // Recreate purchaseSubject for retry
    purchaseSubject = new Subject();
    purchaseMock.mockImplementation(() => purchaseSubject.asObservable());

    // User retries
    component.openChest(mockChests[0]);
    expect(purchaseMock).toHaveBeenCalledTimes(2);
    const secondKey = getPurchaseKey(purchaseMock, 1);
    expect(secondKey).toBe(firstKey);
  });

  it('generates a new idempotency key for a new intention after a final result', () => {
    component.selectChest(mockChests[0]);
    fixture.detectChanges();

    component.openChest(mockChests[0]);
    const mockService = TestBed.inject(ChestStudentService);
    const purchaseMock = mockService.purchase as unknown as ReturnType<typeof vi.fn>;
    const firstKey = getPurchaseKey(purchaseMock, 0);

    purchaseSubject.next({
      orderId: 'ord-1',
      status: 'ACCEPTED',
      courseId: 'course-1',
      sseStreamUrl: '/stream',
      createdAt: new Date().toISOString(),
    });
    trackOrderSubject.next({
      orderId: 'ord-1',
      courseId: 'course-1',
      offerId: 0,
      status: 'CONFIRMED',
      createdAt: new Date().toISOString(),
      drawnPrize: mockDrawnPrize,
    });
    component.onRouletteStopped(mockDrawnPrize);
    fixture.detectChanges();

    // Reset purchaseSubject for next purchase
    purchaseSubject = new Subject();
    purchaseMock.mockImplementation(() => purchaseSubject.asObservable());

    // Student opens another chest
    component.openChest(mockChests[0]);
    expect(purchaseMock).toHaveBeenCalledTimes(2);
    const secondKey = getPurchaseKey(purchaseMock, 1);
    expect(secondKey).not.toBe(firstKey);
  });

  it('renders confirmed-without-prize state as success and provides retry action', () => {
    component.selectChest(mockChests[0]);
    fixture.detectChanges();

    component.openChest(mockChests[0]);
    purchaseSubject.next({
      orderId: 'ord-pending',
      status: 'ACCEPTED',
      courseId: 'course-1',
      sseStreamUrl: '/stream',
      createdAt: new Date().toISOString(),
    });
    fixture.detectChanges();

    // Server confirms order but prize read failed
    trackOrderSubject.next({
      orderId: 'ord-pending',
      courseId: 'course-1',
      offerId: 0,
      status: 'CONFIRMED',
      createdAt: new Date().toISOString(),
      prizePending: true,
    });
    fixture.detectChanges();

    expect(component.spinning()).toBe(false);
    expect(toastSpy.error).not.toHaveBeenCalled();
    expect(toastSpy.success).toHaveBeenCalledWith(
      '¡Compra confirmada!',
      '¡Compra realizada con éxito! Tu premio aparecerá en tu inventario o en tus órdenes de compra.',
    );

    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelector('.won-banner-pending')).toBeTruthy();
    expect(root.textContent).toContain('¡Compra realizada con éxito!');
    expect(root.textContent).toContain('Reintentar cargar premio');
    expect(root.textContent).toContain('Abrir otro por 100 monedas');

    // Click retry
    component.retryLoadPrize();
    const mockService = TestBed.inject(ChestStudentService);
    expect(mockService.getOrder).toHaveBeenCalledWith('ord-pending');
  });

  describe('a coins prize (DEC-034)', () => {
    const coins: OrderChestReward = {
      rewardId: 502,
      chestId: 10,
      chestName: 'Cofre Novato',
      rewardName: '150 monedas',
      rarity: 'EPIC',
      rewardKind: 'COINS',
      coinAmount: 150,
      itemValue: 150,
    };

    /** Opens the first chest (price 100, balance 300) and stops the roulette on the coins. */
    function winCoins(): void {
      component.selectChest(mockChests[0]);
      component.openChest(mockChests[0]);
      component.onRouletteStopped(coins);
      fixture.detectChanges();
    }

    afterEach(() => vi.useRealTimers());

    it('names the coins by their amount and says they reach the balance in a few seconds', () => {
      winCoins();

      const banner = (fixture.nativeElement as HTMLElement).querySelector('.won-banner')!;
      expect(banner.textContent).toContain('¡Obtuviste: 150 monedas!');
      expect(banner.querySelector('.won-note')?.textContent).toContain(
        'Las monedas se acreditan en tu saldo en unos segundos.',
      );
      expect(component.announcement()).toContain('se acreditan en tu saldo');
    });

    it('says nothing about a credit for an item prize', () => {
      component.selectChest(mockChests[0]);
      component.openChest(mockChests[0]);
      component.onRouletteStopped(mockDrawnPrize);
      fixture.detectChanges();

      expect((fixture.nativeElement as HTMLElement).querySelector('.won-note')).toBeNull();
      expect(component.announcement()).not.toContain('se acreditan');
    });

    it('reads the balance again after 2, 5 and 10 seconds while the coins are missing', () => {
      vi.useFakeTimers();
      winCoins();
      const reload = vi.mocked(reloadAccountSpy);
      reload.mockClear();

      vi.advanceTimersByTime(CHEST_COINS_CREDIT_RELOADS_MS[0]);
      expect(reload).toHaveBeenCalledTimes(1);
      vi.advanceTimersByTime(CHEST_COINS_CREDIT_RELOADS_MS[2]);
      expect(reload).toHaveBeenCalledTimes(3);
    });

    it('stops reading the balance once it shows the coins', () => {
      vi.useFakeTimers();
      winCoins();
      const reload = vi.mocked(reloadAccountSpy);
      reload.mockClear();

      // 300 before the opening, 100 charged, 150 credited.
      mockWallet.set({ available: 350, reserved: 0 });
      vi.advanceTimersByTime(CHEST_COINS_CREDIT_RELOADS_MS[2]);

      expect(reload).not.toHaveBeenCalled();
    });

    it('does not read the balance again for an item prize', () => {
      vi.useFakeTimers();
      component.selectChest(mockChests[0]);
      component.openChest(mockChests[0]);
      component.onRouletteStopped(mockDrawnPrize);
      const reload = vi.mocked(reloadAccountSpy);
      reload.mockClear();

      vi.advanceTimersByTime(CHEST_COINS_CREDIT_RELOADS_MS[2]);

      expect(reload).not.toHaveBeenCalled();
    });

    it('drops the pending reads when the page goes away', () => {
      vi.useFakeTimers();
      winCoins();
      const reload = vi.mocked(reloadAccountSpy);
      reload.mockClear();

      fixture.destroy();
      vi.advanceTimersByTime(CHEST_COINS_CREDIT_RELOADS_MS[2]);

      expect(reload).not.toHaveBeenCalled();
    });

    it('says the coins are late when the balance still lacks them after the last read', () => {
      vi.useFakeTimers();
      winCoins();

      vi.advanceTimersByTime(CHEST_COINS_CREDIT_LATE_MS);
      fixture.detectChanges();

      const note = (fixture.nativeElement as HTMLElement).querySelector('.won-note')!;
      expect(note.textContent).toContain('todavía no se acreditaron');
      expect(component.announcement()).toContain('todavía no se acreditaron');
    });

    it('drops the late notice once the coins reach the balance', () => {
      vi.useFakeTimers();
      winCoins();
      vi.advanceTimersByTime(CHEST_COINS_CREDIT_LATE_MS);

      mockWallet.set({ available: 350, reserved: 0 });
      fixture.detectChanges();

      expect(component.coinsCreditLate()).toBe(false);
      const note = (fixture.nativeElement as HTMLElement).querySelector('.won-note')!;
      expect(note.textContent).not.toContain('todavía no se acreditaron');
    });

    it('does not call the coins late when they arrive in time', () => {
      vi.useFakeTimers();
      winCoins();

      mockWallet.set({ available: 350, reserved: 0 });
      vi.advanceTimersByTime(CHEST_COINS_CREDIT_LATE_MS);

      expect(component.coinsCreditLate()).toBe(false);
      expect(component.announcement()).not.toContain('todavía no se acreditaron');
    });
  });

  describe('an XP prize (DEC-033)', () => {
    const xp: OrderChestReward = {
      rewardId: 503,
      chestId: 10,
      chestName: 'Cofre Novato',
      rewardName: '1.500 XP',
      rarity: 'RARE',
      rewardKind: 'XP',
      xpAmount: 1500,
    };

    /** Opens the first chest and stops the roulette on the XP. */
    function winXp(): void {
      component.selectChest(mockChests[0]);
      component.openChest(mockChests[0]);
      component.onRouletteStopped(xp);
      fixture.detectChanges();
    }

    afterEach(() => vi.useRealTimers());

    it('names the XP by its amount and says it reaches the progress in a few seconds', () => {
      winXp();

      const banner = (fixture.nativeElement as HTMLElement).querySelector('.won-banner')!;
      expect(banner.textContent).toContain('1.500 XP');
      expect(banner.querySelector('.won-note')?.textContent).toContain(
        'El XP se suma a tu progreso en unos segundos.',
      );
      expect(component.announcement()).toContain('se suma a tu progreso');
      expect(component.announcement()).not.toContain('se acreditan');
    });

    it('does not fly to the wallet, which shows no XP', () => {
      winXp();

      expect(flySpy).not.toHaveBeenCalled();
    });

    it('reads the account once for the chest price and does not wait for the XP', () => {
      vi.useFakeTimers();
      winXp();
      const reload = vi.mocked(reloadAccountSpy);
      const calls = reload.mock.calls.length;

      vi.advanceTimersByTime(CHEST_COINS_CREDIT_LATE_MS);

      expect(reload.mock.calls.length).toBe(calls);
      expect(component.coinsCreditLate()).toBe(false);
    });
  });

  describe('QA fixes (A25, R20, R21)', () => {
    it('announces the chest reward in Rioplatense voseo (R20)', () => {
      component.selectChest(mockChests[0]);
      component.openChest(mockChests[0]);
      component.onRouletteStopped(mockDrawnPrize);
      fixture.detectChanges();

      expect(component.announcement()).toContain('¡Obtuviste');
      expect(component.announcement()).not.toContain('Has obtenido');
    });

    it('renders the back link without duplicating "Volver a" in aria-label (A25)', () => {
      component.selectChest(mockChests[0]);
      fixture.detectChanges();

      const back = (fixture.nativeElement as HTMLElement).querySelector<HTMLAnchorElement>(
        'app-page app-back-link a',
      );
      expect(back?.textContent).toContain('Volver a los cofres');
      expect(back?.getAttribute('aria-label')).toBeNull();
    });

    it('disables the open button synchronously on the first click before detectChanges (R21)', () => {
      component.selectChest(mockChests[0]);
      fixture.detectChanges();

      const openButton = Array.from(
        (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button'),
      ).find(btn => btn.textContent?.includes('Abrir por 100'))!;
      expect(openButton.disabled).toBe(false);

      openButton.click();

      // Without calling fixture.detectChanges(), the button is already disabled on the DOM.
      expect(openButton.disabled).toBe(true);
    });
  });

  describe('background refresh', () => {
    function pollingPage(): ComponentFixture<CourseChestsStudentPageComponent> {
      const page = TestBed.createComponent(CourseChestsStudentPageComponent);
      page.componentRef.setInput('courseId', 'course-1');
      page.detectChanges();
      return page;
    }

    afterEach(() => vi.useRealTimers());

    it('reads the chests again on every tick, and skips a tick while a read is running', () => {
      vi.useFakeTimers();
      const page = pollingPage();
      const reloadChests = vi.mocked(reloadChestsSpy);
      reloadChests.mockClear();

      vi.advanceTimersByTime(MARKET_LIST_POLL_MS);
      expect(reloadChests).toHaveBeenCalledTimes(1);

      isLoadingSignal.set(true);
      page.detectChanges();
      vi.advanceTimersByTime(MARKET_LIST_POLL_MS);
      expect(reloadChests).toHaveBeenCalledTimes(1);

      isLoadingSignal.set(false);
      page.detectChanges();
      vi.advanceTimersByTime(MARKET_LIST_POLL_MS);
      expect(reloadChests).toHaveBeenCalledTimes(2);
    });

    it('never polls while a purchase, order tracking or roulette spin is in progress', () => {
      vi.useFakeTimers();
      const page = pollingPage();
      const comp = page.componentInstance;
      const reloadChests = vi.mocked(reloadChestsSpy);
      reloadChests.mockClear();

      // 1. While purchasing
      comp.selectChest(mockChests[0]);
      comp.openChest(mockChests[0]);
      page.detectChanges();
      expect(comp.purchasing()).toBe(true);

      vi.advanceTimersByTime(MARKET_LIST_POLL_MS);
      expect(reloadChests).not.toHaveBeenCalled();

      // 2. While tracking order & spinning
      purchaseSubject.next({
        orderId: 'ord-123',
        status: 'ACCEPTED',
        courseId: 'course-1',
        sseStreamUrl: '/stream',
        createdAt: new Date().toISOString(),
      });
      page.detectChanges();
      expect(comp.tracking()).toBe(true);
      expect(comp.spinning()).toBe(true);

      vi.advanceTimersByTime(MARKET_LIST_POLL_MS);
      expect(reloadChests).not.toHaveBeenCalled();

      // 3. Delivered prize, roulette still spinning
      trackOrderSubject.next({
        orderId: 'ord-123',
        courseId: 'course-1',
        offerId: 0,
        status: 'CONFIRMED',
        createdAt: new Date().toISOString(),
        drawnPrize: mockDrawnPrize,
      });
      page.detectChanges();
      expect(comp.tracking()).toBe(false);
      expect(comp.spinning()).toBe(true);

      vi.advanceTimersByTime(MARKET_LIST_POLL_MS);
      expect(reloadChests).not.toHaveBeenCalled();

      // 4. Roulette finishes
      comp.onRouletteStopped(mockDrawnPrize);
      page.detectChanges();
      expect(comp.spinning()).toBe(false);

      reloadChests.mockClear();
      vi.advanceTimersByTime(MARKET_LIST_POLL_MS);
      expect(reloadChests).toHaveBeenCalledTimes(1);
    });

    it('keeps the last good chests without error or skeletons when a background tick fails and retries', () => {
      vi.useFakeTimers();
      const page = pollingPage();
      const root = page.nativeElement as HTMLElement;
      expect(root.querySelectorAll('app-chest-card')).toHaveLength(2);

      // Background poll fails with 500.
      vi.advanceTimersByTime(MARKET_LIST_POLL_MS);
      chestsSignal.set(undefined);
      errorSignal.set(new Error('500'));
      page.detectChanges();

      expect(root.querySelectorAll('app-chest-card')).toHaveLength(2);
      expect(root.querySelector('app-error-state')).toBeNull();

      // Next background tick reloads from error: still keeps chests and shows no skeletons.
      vi.advanceTimersByTime(MARKET_LIST_POLL_MS);
      errorSignal.set(undefined);
      isLoadingSignal.set(true);
      page.detectChanges();

      expect(root.querySelectorAll('app-chest-card')).toHaveLength(2);
      expect(root.querySelector('.loading-grid')).toBeNull();
      expect(root.querySelector('generic-skeleton')).toBeNull();

      // Recovery updates the list.
      chestsSignal.set([{ ...mockChests[0], name: 'Cofre actualizado' }]);
      isLoadingSignal.set(false);
      page.detectChanges();

      expect(root.querySelectorAll('app-chest-card')).toHaveLength(1);
      expect(root.textContent).toContain('Cofre actualizado');
    });

    it('keeps an open chest on screen when a background tick fails', () => {
      vi.useFakeTimers();
      const page = pollingPage();
      const root = page.nativeElement as HTMLElement;
      page.componentInstance.selectChest(mockChests[0]);
      page.detectChanges();
      expect(root.querySelector('.open-view')).toBeTruthy();

      vi.advanceTimersByTime(MARKET_LIST_POLL_MS);
      chestsSignal.set(undefined);
      errorSignal.set(new Error('500'));
      page.detectChanges();

      expect(root.querySelector('.open-view')).toBeTruthy();
      expect(root.querySelector('app-error-state')).toBeNull();
    });
  });
});
