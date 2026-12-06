import { LiveAnnouncer } from '@angular/cdk/a11y';
import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { signal } from '@angular/core';
import { Observable, Subject, of, throwError } from 'rxjs';
import { MockInstance, afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { I18nPort } from '../../../../core/i18n';
import { FakeI18nPort } from '../../../../core/i18n/i18n-testing';
import { GenericConfirmModal } from '@2026-p4-fe/ui';
import { ToastService } from '../../../../core/services/toast.service';
import { fakeHttpResource } from '../../../admin/slices/09-llm-providers/data-access/fake-resource.testing';
import { CourseAuctionsStudentService } from '../../data-access/course-auctions-student.service';
import {
  AUCTION_DETAIL_POLL_MS,
  AUCTION_SETTLING_POLL_MS,
} from '../../data-access/auction-live-refresh';
import { CHANGE_FLASH_MS } from '../../data-access/market-change-flash';
import {
  AuctionBidResponse,
  AuctionBidWithdrawalResponse,
  AuctionOwnBidResponse,
  AuctionRanking,
  StudentAuctionDetail,
  StudentAuctionItem,
} from '../../data-access/course-auctions-student.models';
import { CourseMarketContextService } from '../../data-access/course-market-context.service';
import { MarketHeaderDataService } from '../../data-access/market-header-data.service';
import { AuctionBidPanelComponent } from '../../ui/auction-bid-panel/auction-bid-panel.component';
import { AuctionRankingComponent } from '../../ui/auction-ranking/auction-ranking.component';
import { AuctionDetailStudentPageComponent } from './auction-detail-student-page.component';

const HOUR = 3_600_000;

function ownBid(overrides: Partial<AuctionOwnBidResponse> = {}): AuctionOwnBidResponse {
  return {
    bidId: 1,
    auctionId: '11111111-1111-4111-8111-111111111111',
    amount: 45,
    status: 'ACTIVE',
    createdAt: '2026-10-24T12:00:00Z',
    ...overrides,
  };
}

describe('AuctionDetailStudentPageComponent', () => {
  let fixture: ComponentFixture<AuctionDetailStudentPageComponent>;

  const auctions: StudentAuctionItem[] = [
    {
      id: '11111111-1111-4111-8111-111111111111',
      status: 'OPEN',
      mode: 'VISIBLE',
      startsAt: new Date(Date.now() - HOUR).toISOString(),
      endsAt: new Date(Date.now() + 24 * HOUR).toISOString(),
      bestBid: 50,
      inFinalPhase: false,
      baseAmount: 10,
      minIncrement: 5,
      lot: {
        templateId: 'shield-epic',
        itemType: 'SHIELD',
        name: 'Escudo Dorado',
        description: 'Protege contra entregas tardías.',
        configuration: { charges: 2 },
      },
    },
    {
      id: '22222222-2222-4222-8222-222222222222',
      status: 'OPEN',
      mode: 'BLIND',
      startsAt: new Date(Date.now() - HOUR).toISOString(),
      endsAt: new Date(Date.now() + 48 * HOUR).toISOString(),
      bestBid: null,
      inFinalPhase: null,
      baseAmount: 20,
      minIncrement: null,
      lot: { templateId: 'boost-xp', itemType: 'BOOST_XP', name: 'Potenciador XP' },
    },
    {
      id: '33333333-3333-4333-8333-333333333333',
      status: 'OPEN',
      mode: 'BLIND',
      startsAt: new Date(Date.now() - HOUR).toISOString(),
      endsAt: new Date(Date.now() + 48 * HOUR).toISOString(),
      bestBid: null,
      inFinalPhase: null,
      baseAmount: 20,
      minIncrement: null,
      allowRebidAfterWithdrawal: true,
      lot: { templateId: 'boost-xp', itemType: 'BOOST_XP', name: 'Potenciador con reoferta' },
    },
  ];

  // Throws on value() while in error, like the real httpResource.
  const auctionResource = fakeHttpResource<StudentAuctionDetail | undefined>(auctions[0]);
  const rankingResource = fakeHttpResource<AuctionRanking | undefined>(undefined);

  const mockAuctionService = {
    detail: (): typeof auctionResource => auctionResource,
    ranking: (): typeof rankingResource => rankingResource,
    getOwnBid: (): Observable<AuctionOwnBidResponse | null> => of(ownBid()),
    placeBid: (): Observable<Pick<AuctionBidResponse, 'attemptId' | 'status'>> =>
      of({ attemptId: 10, status: 'PENDING' as const }),
    withdrawBid: (): Observable<AuctionBidWithdrawalResponse> =>
      of({
        bidId: 1,
        auctionId: '11111111-1111-4111-8111-111111111111',
        status: 'WITHDRAWN' as const,
        amount: 45,
        refundPending: false,
        withdrawnAt: '2026-10-24T12:00:00Z',
      }),
  };

  const mockContext = {
    courseName: (): ReturnType<typeof signal<string>> => signal('Programación IV'),
    canSeeOwnInventory: signal(true),
  };

  const wallet = signal<{ available: number; reserved: number } | undefined>(undefined);
  const mockHeaderData = {
    accountErrorOf: (): boolean => false,
    accountOf: (): undefined => undefined,
    accountLoadingOf: (): boolean => false,
    refreshOpenAccount: vi.fn(),
    openAccount: (): void => {
      /* noop */
    },
    walletOf: (): { available: number; reserved: number } | undefined => wallet(),
    reloadAccount: vi.fn(),
    courses: signal([]),
    assigned: { isLoading: signal(false) },
  };

  const mockToast = {
    show: vi.fn((): string => 'id-0'),
    success: vi.fn((): string => 'id-1'),
    info: vi.fn((): string => 'id-2'),
    error: vi.fn((): string => 'id-3'),
    warning: vi.fn((): string => 'id-4'),
  };

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const panel = (): AuctionBidPanelComponent =>
    fixture.debugElement.query(By.directive(AuctionBidPanelComponent))
      .componentInstance as AuctionBidPanelComponent;
  const open = async (auctionId: string): Promise<void> => {
    auctionResource.value.set(auctions.find(auction => auction.id === auctionId));
    fixture = TestBed.createComponent(AuctionDetailStudentPageComponent);
    fixture.componentRef.setInput('courseId', 'course-prog4');
    fixture.componentRef.setInput('auctionId', auctionId);
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  };
  /** Asks to withdraw from the bid panel and confirms it in the modal. */
  const withdrawNow = (): void => {
    fixture.debugElement
      .query(By.directive(AuctionBidPanelComponent))
      .triggerEventHandler('withdraw', undefined);
    fixture.detectChanges();
    fixture.debugElement
      .query(By.directive(GenericConfirmModal))
      .triggerEventHandler('confirmed', undefined);
    fixture.detectChanges();
  };

  beforeEach(async () => {
    mockToast.success.mockClear();
    mockToast.info.mockClear();
    mockToast.error.mockClear();
    mockToast.warning.mockClear();
    mockHeaderData.reloadAccount.mockClear();
    mockHeaderData.refreshOpenAccount.mockClear();
    auctionResource.reload.mockClear();
    rankingResource.reload.mockClear();
    wallet.set({ available: 200, reserved: 45 });
    auctionResource.value.set(auctions[0]);
    auctionResource.isLoading.set(false);
    auctionResource.error.set(undefined);
    rankingResource.value.set(undefined);
    rankingResource.error.set(undefined);
    vi.spyOn(mockAuctionService, 'getOwnBid').mockReturnValue(of(ownBid()));
    vi.spyOn(mockAuctionService, 'placeBid').mockReturnValue(
      of({ attemptId: 10, status: 'PENDING' as const }),
    );

    await TestBed.configureTestingModule({
      imports: [AuctionDetailStudentPageComponent],
      providers: [
        provideRouter([]),
        { provide: I18nPort, useValue: new FakeI18nPort() },
        { provide: CourseAuctionsStudentService, useValue: mockAuctionService },
        { provide: CourseMarketContextService, useValue: mockContext },
        { provide: MarketHeaderDataService, useValue: mockHeaderData },
        { provide: ToastService, useValue: mockToast },
      ],
    }).compileComponents();
  });

  it('renders the lot benefit with icon, name, description, and configured settings', async () => {
    await open('11111111-1111-4111-8111-111111111111');

    const benefit = host().querySelector('.info-card .benefit-header app-market-benefit');
    expect(benefit).toBeTruthy();
    expect(benefit?.querySelector('.name')?.textContent).toContain('Escudo Dorado');
    expect(benefit?.querySelector('.description')?.textContent).toContain(
      'Protege contra entregas tardías.',
    );
    expect(benefit?.querySelector('.config-list')?.textContent).toContain(
      'marketplace.effect.protections',
    );
  });

  it('links back to the auctions saying so, with no visible title over the lot card', async () => {
    await open('11111111-1111-4111-8111-111111111111');

    // The back link of the professor market screens: "Volver a …", the lot card names the lot.
    const back = host().querySelector<HTMLAnchorElement>('app-page app-back-link a');
    expect(back?.getAttribute('href')).toBe('/courses/course-prog4/market/auctions');
    expect(back?.textContent).toContain('marketplace.studentAuctions.detail.back');
    expect(host().querySelector('app-page')).not.toBeNull();
    expect(host().querySelector('generic-title.tpi-sr-only')?.textContent).toContain(
      'Escudo Dorado',
    );
  });

  it('shows the rules, the clock, the ranking and the bid panel of the auction in the URL', async () => {
    await open('11111111-1111-4111-8111-111111111111');

    expect(host().querySelector('generic-title')?.textContent).toContain('Escudo Dorado');
    expect(host().querySelector('.info-card app-auction-rules')).toBeTruthy();
    expect(host().querySelector('.clock-card app-countdown')).toBeTruthy();
    expect(host().querySelector('.clock-card .span')?.textContent).toContain(
      'marketplace.studentAuctions.detail.opensCloses',
    );
    expect(host().querySelector('.ranking-card app-auction-ranking')).toBeTruthy();
    expect(panel().auction().id).toBe('11111111-1111-4111-8111-111111111111');
    expect(panel().myBid()).toBe(45);
    expect(panel().balance()).toBe(200);
  });

  it('stacks the lot and the ranking in one column and the clock and the bid panel in the other', async () => {
    await open('11111111-1111-4111-8111-111111111111');

    // Each column stacks its own cards, so no card stretches to match the one beside it.
    const classesOf = (column: string): string[] =>
      Array.from(host().querySelectorAll(`.detail > .${column} > generic-card`)).map(
        card => card.className.split(' ').find(c => c.endsWith('-card')) ?? '',
      );
    expect(classesOf('main-col')).toEqual(['info-card', 'ranking-card']);
    expect(classesOf('side-col')).toEqual(['clock-card', 'bid-card']);
  });

  it('keeps the balance unknown, not 0, while the wallet loads', async () => {
    wallet.set(undefined);
    await open('11111111-1111-4111-8111-111111111111');
    expect(panel().balance()).toBeNull();
  });

  it('says so when the auction does not exist for the student', async () => {
    auctionResource.error.set(new HttpErrorResponse({ status: 404 }));
    await open('gone');

    expect(host().querySelector('generic-empty-state')).toBeTruthy();
    expect(host().querySelector('app-auction-bid-panel')).toBeNull();
  });

  it('shows the error state, with a retry, when the auction fails to load', async () => {
    auctionResource.error.set(new HttpErrorResponse({ status: 500 }));
    await open('11111111-1111-4111-8111-111111111111');

    expect(host().querySelector('app-error-state')).toBeTruthy();
    expect(host().querySelector('.detail-page > generic-empty-state')).toBeNull();
  });

  describe('a closed auction', () => {
    const closed = (): void => {
      auctionResource.value.set({
        ...auctions[0],
        status: 'CLOSED',
        endsAt: new Date(Date.now() - HOUR).toISOString(),
      });
    };
    const openClosed = async (): Promise<void> => {
      await open('11111111-1111-4111-8111-111111111111');
      closed();
      fixture.detectChanges();
    };

    it('is shown, with its clock stopped and no bid form', async () => {
      await openClosed();

      expect(host().querySelector('generic-empty-state')).toBeNull();
      expect(host().querySelector('.clock-card')?.textContent).toContain(
        'marketplace.studentAuctions.ended',
      );
      expect(host().querySelector('app-auction-bid-panel')?.textContent).toContain(
        'marketplace.studentAuctions.bidPanel.closedNotice',
      );
    });

    it('tells the winner they won', async () => {
      vi.spyOn(mockAuctionService, 'getOwnBid').mockReturnValue(
        of(ownBid({ amount: 80, status: 'WINNING' })),
      );
      await openClosed();

      expect(host().querySelector('.detail-page > generic-callout')?.textContent).toContain(
        'marketplace.studentAuctions.detail.result.WINNING',
      );
    });

    it('tells the one who did not win that their coins were released', async () => {
      vi.spyOn(mockAuctionService, 'getOwnBid').mockReturnValue(
        of(ownBid({ amount: 80, status: 'RELEASED' })),
      );
      await openClosed();

      expect(host().querySelector('.detail-page > generic-callout')?.textContent).toContain(
        'marketplace.studentAuctions.detail.result.RELEASED',
      );
    });

    it('gives the ranking card the result from the final status of the own bid', async () => {
      vi.spyOn(mockAuctionService, 'getOwnBid').mockReturnValue(
        of(ownBid({ amount: 80, status: 'RELEASED' })),
      );
      await openClosed();

      const ranking = fixture.debugElement.query(By.directive(AuctionRankingComponent))
        .componentInstance as AuctionRankingComponent;
      expect(ranking.result()).toBe('LOST');
    });

    it('dates an auction that ran to its end by that end', async () => {
      await openClosed();

      expect(host().querySelector('.clock-card .span')?.textContent).toContain(
        'marketplace.studentAuctions.detail.closedOn',
      );
    });

    it('says an auction closed before its planned end closed early', async () => {
      await open('11111111-1111-4111-8111-111111111111');
      auctionResource.value.set({ ...auctions[0], status: 'CLOSED' });
      fixture.detectChanges();

      expect(host().querySelector('.clock-card .span')?.textContent).toContain(
        'marketplace.studentAuctions.detail.closedEarly',
      );
    });

    it('says a cancelled auction was cancelled, not that it closed early', async () => {
      await open('11111111-1111-4111-8111-111111111111');
      auctionResource.value.set({ ...auctions[0], status: 'CANCELLED' });
      fixture.detectChanges();

      const span = host().querySelector('.clock-card .span')?.textContent ?? '';
      expect(span).toContain('marketplace.studentAuctions.detail.cancelled');
      expect(span).not.toContain('closedEarly');
    });

    it('tells nothing of a result while the auction is open', async () => {
      vi.spyOn(mockAuctionService, 'getOwnBid').mockReturnValue(
        of(ownBid({ amount: 80, status: 'WINNING' })),
      );
      await open('11111111-1111-4111-8111-111111111111');

      expect(host().querySelector('.detail-page > generic-callout')).toBeNull();
    });
  });

  describe('the ranking of bids', () => {
    const ranking: AuctionRanking = {
      mode: 'VISIBLE',
      totalBidders: 2,
      myPosition: 2,
      myAmount: 45,
      myPlacedAt: '2026-10-24T12:00:00',
      missingToLead: 6,
      entries: [
        {
          position: 1,
          displayName: 'Valentina C.',
          amount: 50,
          placedAt: '2026-10-24T12:10:00',
          isMe: false,
        },
        {
          position: 2,
          displayName: 'Ana P.',
          amount: 45,
          placedAt: '2026-10-24T12:00:00',
          isMe: true,
        },
      ],
    };
    const card = (): AuctionRankingComponent =>
      fixture.debugElement.query(By.directive(AuctionRankingComponent))
        .componentInstance as AuctionRankingComponent;

    it('hands the ranking of the server to the ranking card', async () => {
      rankingResource.value.set(ranking);
      await open('11111111-1111-4111-8111-111111111111');

      expect(card().ranking()).toEqual(ranking);
      expect(host().querySelectorAll('.ranking-card ol li').length).toBe(2);
    });

    it('falls back to the own bid, with no message, when the ranking cannot be read', async () => {
      rankingResource.error.set(new HttpErrorResponse({ status: 404 }));
      await open('11111111-1111-4111-8111-111111111111');

      expect(card().ranking()).toBeUndefined();
      expect(host().querySelector('.ranking-card .is-me')).toBeTruthy();
      expect(host().querySelector('app-error-state')).toBeNull();
      expect(mockToast.error).not.toHaveBeenCalled();
    });
  });

  it('keeps a blind auction bid behind its acknowledgement and sends it with the existing call', async () => {
    vi.spyOn(mockAuctionService, 'getOwnBid').mockReturnValue(of(null));
    const placeBid = vi
      .spyOn(mockAuctionService, 'placeBid')
      .mockReturnValue(of({ attemptId: 11, status: 'REJECTED' as const }));
    await open('22222222-2222-4222-8222-222222222222');

    const submit = host().querySelector<HTMLButtonElement>(
      'app-auction-bid-panel button[genericButton][block]:not([destructive])',
    );
    expect(submit?.disabled).toBe(true);

    fixture.debugElement
      .query(By.css('generic-checkbox'))
      .triggerEventHandler('checkedChange', true);
    fixture.detectChanges();
    expect(submit?.disabled).toBe(false);
    submit?.click();

    expect(placeBid).toHaveBeenCalledTimes(1);
    expect(placeBid).toHaveBeenCalledWith(
      'course-prog4',
      '22222222-2222-4222-8222-222222222222',
      expect.objectContaining({ amount: 20, idempotencyKey: expect.any(String) as string }),
    );
  });

  it('shows the own bid in the ranking of a blind auction, or that there is none', async () => {
    vi.spyOn(mockAuctionService, 'getOwnBid').mockReturnValue(of(null));
    await open('22222222-2222-4222-8222-222222222222');
    expect(host().querySelector('.ranking-card')?.textContent).toContain(
      'marketplace.studentAuctions.ranking.noBid',
    );

    vi.spyOn(mockAuctionService, 'getOwnBid').mockReturnValue(
      of(ownBid({ auctionId: '22222222-2222-4222-8222-222222222222' })),
    );
    await open('22222222-2222-4222-8222-222222222222');
    expect(host().querySelector('.ranking-card .is-me')).toBeTruthy();
    expect(host().querySelector('.ranking-card')?.textContent).not.toContain(
      'marketplace.studentAuctions.ranking.noBid',
    );
  });

  it('does not count a withdrawn bid as the student taking part', async () => {
    vi.spyOn(mockAuctionService, 'getOwnBid').mockReturnValue(of(ownBid({ status: 'WITHDRAWN' })));
    await open('11111111-1111-4111-8111-111111111111');
    expect(panel().myBid()).toBeUndefined();
  });

  it('reloads account and auctions when the first response has status REJECTED', async () => {
    vi.spyOn(mockAuctionService, 'placeBid').mockReturnValueOnce(
      of({ attemptId: 10, status: 'REJECTED' as const }),
    );
    await open('11111111-1111-4111-8111-111111111111');

    fixture.debugElement
      .query(By.directive(AuctionBidPanelComponent))
      .triggerEventHandler('bid', 55);

    expect(mockToast.error).toHaveBeenCalledWith(
      'marketplace.studentAuctions.bidErrorTitle',
      'marketplace.studentAuctions.bidErrorDetail',
    );
    expect(mockHeaderData.reloadAccount).toHaveBeenCalledTimes(1);
    expect(auctionResource.reload).toHaveBeenCalledTimes(1);
    expect(rankingResource.reload).toHaveBeenCalledTimes(1);
  });

  it('confirms an immediately confirmed bid and reads the own bid again', async () => {
    vi.spyOn(mockAuctionService, 'placeBid').mockReturnValueOnce(
      of({ attemptId: 10, status: 'CONFIRMED' as const }),
    );
    await open('11111111-1111-4111-8111-111111111111');
    const getOwnBid = vi.spyOn(mockAuctionService, 'getOwnBid');
    getOwnBid.mockClear();

    fixture.debugElement
      .query(By.directive(AuctionBidPanelComponent))
      .triggerEventHandler('bid', 55);

    expect(mockToast.success).toHaveBeenCalledWith(
      'marketplace.studentAuctions.bidSuccessTitle',
      'marketplace.studentAuctions.bidSuccessDetail',
    );
    expect(getOwnBid).toHaveBeenCalledTimes(1);
    expect(mockHeaderData.reloadAccount).toHaveBeenCalledTimes(1);
  });

  describe('withdrawing a bid and exclusion', () => {
    it('shows confirm modal before DELETE, cancels on cancel, and deletes on confirm', async () => {
      const withdraw = vi.spyOn(mockAuctionService, 'withdrawBid');
      await open('11111111-1111-4111-8111-111111111111');

      // Click withdraw in panel: modal opens, no DELETE call yet
      fixture.debugElement
        .query(By.directive(AuctionBidPanelComponent))
        .triggerEventHandler('withdraw', undefined);
      fixture.detectChanges();

      const modalDe = fixture.debugElement.query(By.directive(GenericConfirmModal));
      expect(modalDe).toBeTruthy();
      expect((modalDe.componentInstance as GenericConfirmModal).destructive()).toBe(true);
      expect(withdraw).not.toHaveBeenCalled();

      // Cancelling closes modal without calling DELETE
      modalDe.triggerEventHandler('cancelled', undefined);
      fixture.detectChanges();
      expect(fixture.debugElement.query(By.directive(GenericConfirmModal))).toBeNull();
      expect(withdraw).not.toHaveBeenCalled();

      // Opening again and confirming executes DELETE
      fixture.debugElement
        .query(By.directive(AuctionBidPanelComponent))
        .triggerEventHandler('withdraw', undefined);
      fixture.detectChanges();

      fixture.debugElement
        .query(By.directive(GenericConfirmModal))
        .triggerEventHandler('confirmed', undefined);
      fixture.detectChanges();

      expect(withdraw).toHaveBeenCalledTimes(1);
      expect(withdraw).toHaveBeenCalledWith('course-prog4', '11111111-1111-4111-8111-111111111111');
    });

    it('enters excluded-state after withdraw, disables bid button, and notifies refund pending when indicated', async () => {
      vi.spyOn(mockAuctionService, 'withdrawBid').mockReturnValue(
        of({
          bidId: 1,
          auctionId: '11111111-1111-4111-8111-111111111111',
          status: 'WITHDRAWN' as const,
          amount: 45,
          refundPending: true,
          withdrawnAt: '2026-10-24T12:00:00Z',
        }),
      );
      await open('11111111-1111-4111-8111-111111111111');

      fixture.debugElement
        .query(By.directive(AuctionBidPanelComponent))
        .triggerEventHandler('withdraw', undefined);
      fixture.detectChanges();

      fixture.debugElement
        .query(By.directive(GenericConfirmModal))
        .triggerEventHandler('confirmed', undefined);
      fixture.detectChanges();

      // Excluded state:
      expect(panel().isExcluded()).toBe(true);
      expect(panel().isRefundPending()).toBe(false);
      expect(panel().myBid()).toBeUndefined();

      // Bid button disabled
      const submit = host().querySelector<HTMLButtonElement>(
        'app-auction-bid-panel button[genericButton][block]:not([destructive])',
      );
      expect(submit?.disabled).toBe(true);

      // Callout visible with clear message
      expect(host().querySelector('app-auction-bid-panel generic-callout')?.textContent).toContain(
        'marketplace.studentAuctions.bidPanel.excludedNotice',
      );

      // Refund pending message
      expect(mockToast.success).toHaveBeenCalledWith(
        'marketplace.studentAuctions.withdrawSuccessTitle',
        'marketplace.studentAuctions.withdrawSuccessRefundPendingDetail',
      );

      // No error state or error toast
      expect(host().querySelector('app-error-state')).toBeNull();
      expect(mockToast.error).not.toHaveBeenCalled();
    });

    it('enters excluded-state from 403 on bids/mine without showing an error', async () => {
      vi.spyOn(mockAuctionService, 'getOwnBid').mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 403,
              error: {
                status: 403,
                code: 'MARKET_AUCTION_BID_STUDENT_EXCLUDED',
                params: { auctionId: '11111111-1111-4111-8111-111111111111' },
                detail: 'No podés ofertar en esta subasta.',
              },
            }),
        ),
      );
      await open('11111111-1111-4111-8111-111111111111');

      expect(panel().isExcluded()).toBe(true);
      expect(panel().myBid()).toBeUndefined();

      const submit = host().querySelector<HTMLButtonElement>(
        'app-auction-bid-panel button[genericButton][block]:not([destructive])',
      );
      expect(submit?.disabled).toBe(true);

      expect(host().querySelector('app-auction-bid-panel generic-callout')?.textContent).toContain(
        'marketplace.studentAuctions.bidPanel.excludedNotice',
      );

      // Must be a view state, NOT an error
      expect(mockToast.error).not.toHaveBeenCalled();
      expect(host().querySelector('app-error-state')).toBeNull();
    });

    it('enters excluded-state from 403 on bid POST without showing an error', async () => {
      vi.spyOn(mockAuctionService, 'placeBid').mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 403,
              error: {
                status: 403,
                code: 'MARKET_AUCTION_BID_STUDENT_EXCLUDED',
                params: { auctionId: '11111111-1111-4111-8111-111111111111' },
                detail: 'No podés ofertar en esta subasta.',
              },
            }),
        ),
      );
      await open('11111111-1111-4111-8111-111111111111');

      fixture.debugElement
        .query(By.directive(AuctionBidPanelComponent))
        .triggerEventHandler('bid', 55);
      fixture.detectChanges();

      expect(panel().isExcluded()).toBe(true);

      const submit = host().querySelector<HTMLButtonElement>(
        'app-auction-bid-panel button[genericButton][block]:not([destructive])',
      );
      expect(submit?.disabled).toBe(true);

      expect(host().querySelector('app-auction-bid-panel generic-callout')?.textContent).toContain(
        'marketplace.studentAuctions.bidPanel.excludedNotice',
      );

      expect(mockToast.error).not.toHaveBeenCalled();
      expect(host().querySelector('app-error-state')).toBeNull();
    });

    describe('when the auction allows a re-bid after withdrawing', () => {
      const withdrawn = (refundPending: boolean): AuctionBidWithdrawalResponse => ({
        bidId: 1,
        auctionId: '33333333-3333-4333-8333-333333333333',
        status: 'WITHDRAWN' as const,
        amount: 45,
        refundPending,
        withdrawnAt: '2026-10-24T12:00:00Z',
      });
      const modalMessage = (): string =>
        (
          fixture.debugElement.query(By.directive(GenericConfirmModal))
            .componentInstance as GenericConfirmModal
        ).message();

      it('keeps the student out of the excluded state and tells that they can bid again', async () => {
        vi.spyOn(mockAuctionService, 'withdrawBid').mockReturnValue(of(withdrawn(false)));
        await open('33333333-3333-4333-8333-333333333333');

        withdrawNow();

        expect(panel().isExcluded()).toBe(false);
        expect(panel().myBid()).toBeUndefined();
        expect(
          host().querySelector('app-auction-bid-panel generic-callout')?.textContent,
        ).not.toContain('marketplace.studentAuctions.bidPanel.excludedNotice');
        expect(mockToast.success).toHaveBeenCalledWith(
          'marketplace.studentAuctions.withdrawSuccessTitle',
          'marketplace.studentAuctions.withdrawSuccessRebidDetail',
        );
        expect(mockToast.error).not.toHaveBeenCalled();
      });

      it('keeps the refund-pending distinction in the toast', async () => {
        vi.spyOn(mockAuctionService, 'withdrawBid').mockReturnValue(of(withdrawn(true)));
        await open('33333333-3333-4333-8333-333333333333');

        withdrawNow();

        expect(panel().isExcluded()).toBe(false);
        expect(mockToast.success).toHaveBeenCalledWith(
          'marketplace.studentAuctions.withdrawSuccessTitle',
          'marketplace.studentAuctions.withdrawSuccessRebidRefundPendingDetail',
        );
      });

      it('lets the student place a new bid right after withdrawing', async () => {
        vi.spyOn(mockAuctionService, 'withdrawBid').mockReturnValue(of(withdrawn(false)));
        const placeBid = vi
          .spyOn(mockAuctionService, 'placeBid')
          .mockReturnValue(of({ attemptId: 12, status: 'REJECTED' as const }));
        await open('33333333-3333-4333-8333-333333333333');
        withdrawNow();

        fixture.debugElement
          .query(By.directive(AuctionBidPanelComponent))
          .triggerEventHandler('bid', 30);

        expect(placeBid).toHaveBeenCalledTimes(1);
      });

      describe('while the refund of the withdrawn bid is pending', () => {
        const submit = (): HTMLButtonElement | null =>
          host().querySelector<HTMLButtonElement>(
            'app-auction-bid-panel button[genericButton][block]:not([destructive])',
          );
        const callouts = (): string =>
          Array.from(host().querySelectorAll('app-auction-bid-panel generic-callout'))
            .map(callout => callout.textContent ?? '')
            .join(' ');

        it('holds the bid panel, with a hint, until the wallet shows the coins back', async () => {
          vi.spyOn(mockAuctionService, 'withdrawBid').mockReturnValue(of(withdrawn(true)));
          await open('33333333-3333-4333-8333-333333333333');
          vi.useFakeTimers();
          try {
            withdrawNow();

            expect(panel().isExcluded()).toBe(false);
            expect(panel().isRefundPending()).toBe(true);
            expect(submit()?.disabled).toBe(true);
            expect(callouts()).toContain(
              'marketplace.studentAuctions.bidPanel.refundPendingNotice',
            );

            // A wallet read that still holds the coins keeps the panel on hold.
            vi.advanceTimersByTime(800);
            wallet.set({ available: 200, reserved: 45 });
            fixture.detectChanges();
            expect(panel().isRefundPending()).toBe(true);

            // The 45 coins are back: the student can bid again.
            wallet.set({ available: 245, reserved: 0 });
            fixture.detectChanges();
            expect(panel().isRefundPending()).toBe(false);
            expect(callouts()).not.toContain(
              'marketplace.studentAuctions.bidPanel.refundPendingNotice',
            );
          } finally {
            vi.useRealTimers();
          }
        });

        it('reads the wallet again with a backoff and lets the student bid once it ends', async () => {
          vi.spyOn(mockAuctionService, 'withdrawBid').mockReturnValue(of(withdrawn(true)));
          await open('33333333-3333-4333-8333-333333333333');
          vi.useFakeTimers();
          try {
            withdrawNow();
            expect(mockHeaderData.refreshOpenAccount).not.toHaveBeenCalled();

            vi.advanceTimersByTime(800);
            expect(mockHeaderData.refreshOpenAccount).toHaveBeenCalledTimes(1);

            vi.advanceTimersByTime(30_000);
            fixture.detectChanges();
            // The initial read and the 9 retries, each only of the course account.
            expect(mockHeaderData.refreshOpenAccount).toHaveBeenCalledTimes(10);
            expect(panel().isRefundPending()).toBe(false);
            // The full reloads happen once, for the withdrawal itself, never per tick.
            expect(mockHeaderData.reloadAccount).toHaveBeenCalledTimes(1);
            expect(auctionResource.reload).toHaveBeenCalledTimes(1);
            expect(rankingResource.reload).toHaveBeenCalledTimes(1);

            vi.advanceTimersByTime(30_000);
            expect(mockHeaderData.refreshOpenAccount).toHaveBeenCalledTimes(10);
          } finally {
            vi.useRealTimers();
          }
        });

        it('ignores a bid sent while the panel is on hold', async () => {
          vi.spyOn(mockAuctionService, 'withdrawBid').mockReturnValue(of(withdrawn(true)));
          const placeBid = vi.spyOn(mockAuctionService, 'placeBid');
          await open('33333333-3333-4333-8333-333333333333');
          vi.useFakeTimers();
          try {
            withdrawNow();
            fixture.debugElement
              .query(By.directive(AuctionBidPanelComponent))
              .triggerEventHandler('bid', 30);

            expect(placeBid).not.toHaveBeenCalled();
          } finally {
            vi.useRealTimers();
          }
        });

        it('stops reading the wallet when the page is destroyed', async () => {
          vi.spyOn(mockAuctionService, 'withdrawBid').mockReturnValue(of(withdrawn(true)));
          await open('33333333-3333-4333-8333-333333333333');
          vi.useFakeTimers();
          try {
            withdrawNow();
            fixture.destroy();
            vi.advanceTimersByTime(30_000);

            expect(mockHeaderData.refreshOpenAccount).not.toHaveBeenCalled();
            expect(mockHeaderData.reloadAccount).toHaveBeenCalledTimes(1);
          } finally {
            vi.useRealTimers();
          }
        });

        it('releases the hold and stops reading the wallet when another auction opens', async () => {
          vi.spyOn(mockAuctionService, 'withdrawBid').mockReturnValue(of(withdrawn(true)));
          await open('33333333-3333-4333-8333-333333333333');
          vi.useFakeTimers();
          try {
            withdrawNow();
            auctionResource.value.set(auctions[1]);
            fixture.componentRef.setInput('auctionId', '22222222-2222-4222-8222-222222222222');
            fixture.detectChanges();
            vi.advanceTimersByTime(30_000);

            expect(panel().isRefundPending()).toBe(false);
            expect(mockHeaderData.refreshOpenAccount).not.toHaveBeenCalled();
          } finally {
            vi.useRealTimers();
          }
        });

        it('waits for a first wallet read when the wallet was unknown at the withdrawal', async () => {
          vi.spyOn(mockAuctionService, 'withdrawBid').mockReturnValue(of(withdrawn(true)));
          await open('33333333-3333-4333-8333-333333333333');
          vi.useFakeTimers();
          try {
            wallet.set(undefined);
            withdrawNow();
            expect(panel().isRefundPending()).toBe(true);

            // The first read still holds the coins: it only tells how many must come back.
            wallet.set({ available: 200, reserved: 45 });
            fixture.detectChanges();
            expect(panel().isRefundPending()).toBe(true);

            wallet.set({ available: 245, reserved: 0 });
            fixture.detectChanges();
            expect(panel().isRefundPending()).toBe(false);
          } finally {
            vi.useRealTimers();
          }
        });

        it('does not hold the panel when the coins were already released', async () => {
          vi.spyOn(mockAuctionService, 'withdrawBid').mockReturnValue(of(withdrawn(false)));
          await open('33333333-3333-4333-8333-333333333333');

          withdrawNow();

          expect(panel().isRefundPending()).toBe(false);
        });
      });

      it('asks for the withdrawal with the re-bid message, and the final one otherwise', async () => {
        await open('33333333-3333-4333-8333-333333333333');
        fixture.debugElement
          .query(By.directive(AuctionBidPanelComponent))
          .triggerEventHandler('withdraw', undefined);
        fixture.detectChanges();
        expect(modalMessage()).toBe('marketplace.studentAuctions.withdrawConfirm.messageRebid');

        await open('11111111-1111-4111-8111-111111111111');
        fixture.debugElement
          .query(By.directive(AuctionBidPanelComponent))
          .triggerEventHandler('withdraw', undefined);
        fixture.detectChanges();
        expect(modalMessage()).toBe('marketplace.studentAuctions.withdrawConfirm.message');
      });
    });

    describe('a bid refused while another operation is in progress (409)', () => {
      const inProgress = (): HttpErrorResponse =>
        new HttpErrorResponse({
          status: 409,
          error: { status: 409, code: 'MARKET_AUCTION_BID_ATTEMPT_IN_PROGRESS' },
        });

      it('tells it with its own message instead of the generic bid error', async () => {
        vi.spyOn(mockAuctionService, 'placeBid').mockReturnValue(throwError(inProgress));
        await open('11111111-1111-4111-8111-111111111111');

        fixture.debugElement
          .query(By.directive(AuctionBidPanelComponent))
          .triggerEventHandler('bid', 55);
        fixture.detectChanges();

        expect(mockToast.error).not.toHaveBeenCalled();
        expect(mockToast.warning).toHaveBeenCalledTimes(1);
        expect(mockToast.warning).toHaveBeenCalledWith(
          'marketplace.studentAuctions.bidInProgressTitle',
          'marketplace.studentAuctions.bidInProgressDetail',
        );
        expect(panel().isExcluded()).toBe(false);
      });

      it('sends a fresh idempotency key on the retry', async () => {
        const placeBid = vi
          .spyOn(mockAuctionService, 'placeBid')
          .mockReturnValueOnce(throwError(inProgress))
          .mockReturnValueOnce(of({ attemptId: 13, status: 'REJECTED' as const }));
        await open('11111111-1111-4111-8111-111111111111');
        const bid = (): void =>
          fixture.debugElement
            .query(By.directive(AuctionBidPanelComponent))
            .triggerEventHandler('bid', 55);

        bid();
        fixture.detectChanges();
        bid();

        expect(placeBid).toHaveBeenCalledTimes(2);
        const keys = placeBid.mock.calls.map(
          call => ((call as unknown[])[2] as { idempotencyKey: string }).idempotencyKey,
        );
        expect(keys[0]).not.toBe(keys[1]);
      });

      it('reads the own bid, the wallet and the ranking again', async () => {
        vi.spyOn(mockAuctionService, 'placeBid').mockReturnValue(throwError(inProgress));
        await open('11111111-1111-4111-8111-111111111111');
        const getOwnBid = vi.spyOn(mockAuctionService, 'getOwnBid');
        getOwnBid.mockClear();
        mockHeaderData.reloadAccount.mockClear();
        auctionResource.reload.mockClear();
        rankingResource.reload.mockClear();

        fixture.debugElement
          .query(By.directive(AuctionBidPanelComponent))
          .triggerEventHandler('bid', 55);

        expect(getOwnBid).toHaveBeenCalledTimes(1);
        expect(mockHeaderData.reloadAccount).toHaveBeenCalledTimes(1);
        expect(auctionResource.reload).toHaveBeenCalledTimes(1);
        expect(rankingResource.reload).toHaveBeenCalledTimes(1);
      });

      describe('on a withdrawal', () => {
        it('warns with the in-progress message and reads the bid state again', async () => {
          vi.spyOn(mockAuctionService, 'withdrawBid').mockReturnValue(throwError(inProgress));
          await open('33333333-3333-4333-8333-333333333333');
          const getOwnBid = vi.spyOn(mockAuctionService, 'getOwnBid');
          getOwnBid.mockClear();
          mockHeaderData.reloadAccount.mockClear();

          withdrawNow();

          expect(mockToast.error).not.toHaveBeenCalled();
          expect(mockToast.warning).toHaveBeenCalledWith(
            'marketplace.studentAuctions.bidInProgressTitle',
            'marketplace.studentAuctions.bidInProgressDetail',
          );
          expect(getOwnBid).toHaveBeenCalledTimes(1);
          expect(mockHeaderData.reloadAccount).toHaveBeenCalledTimes(1);
          expect(panel().isExcluded()).toBe(false);
          expect(panel().isSubmitting()).toBe(false);
        });

        it('keeps the generic error for any other failure', async () => {
          vi.spyOn(mockAuctionService, 'withdrawBid').mockReturnValue(
            throwError(() => new HttpErrorResponse({ status: 500 })),
          );
          await open('33333333-3333-4333-8333-333333333333');

          withdrawNow();

          expect(mockToast.warning).not.toHaveBeenCalled();
          expect(mockToast.error).toHaveBeenCalledWith(
            'marketplace.studentAuctions.withdrawErrorTitle',
            'marketplace.studentAuctions.withdrawErrorDetail',
          );
        });

        describe('answered after the page is gone', () => {
          let answer: Subject<AuctionBidWithdrawalResponse>;
          let getOwnBid: MockInstance<typeof mockAuctionService.getOwnBid>;

          beforeEach(async () => {
            answer = new Subject<AuctionBidWithdrawalResponse>();
            vi.spyOn(mockAuctionService, 'withdrawBid').mockReturnValue(answer);
            await open('33333333-3333-4333-8333-333333333333');
            withdrawNow();
            getOwnBid = vi.spyOn(mockAuctionService, 'getOwnBid');
            getOwnBid.mockClear();
            mockHeaderData.reloadAccount.mockClear();
            fixture.destroy();
          });

          it('neither tells the success nor reads anything again', () => {
            answer.next({
              bidId: 1,
              auctionId: '33333333-3333-4333-8333-333333333333',
              status: 'WITHDRAWN',
              amount: 45,
              refundPending: true,
              withdrawnAt: '2026-10-24T12:00:00Z',
            });

            expect(mockToast.success).not.toHaveBeenCalled();
            expect(mockHeaderData.reloadAccount).not.toHaveBeenCalled();
          });

          it('neither warns nor resyncs on a 409', () => {
            answer.error(inProgress());

            expect(mockToast.warning).not.toHaveBeenCalled();
            expect(mockToast.error).not.toHaveBeenCalled();
            expect(getOwnBid).not.toHaveBeenCalled();
            expect(mockHeaderData.reloadAccount).not.toHaveBeenCalled();
          });
        });
      });
    });

    it('still renders other 403 on bids/mine as an error', async () => {
      vi.spyOn(mockAuctionService, 'getOwnBid').mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 403,
              error: {
                status: 403,
                code: 'STUDENT_NOT_ENROLLED',
                detail: 'No estás inscripto.',
              },
            }),
        ),
      );
      await open('11111111-1111-4111-8111-111111111111');

      expect(panel().isExcluded()).toBe(false);
      expect(mockToast.error).toHaveBeenCalledWith(
        'marketplace.studentAuctions.loadBidsFailedTitle',
        'marketplace.studentAuctions.loadBidsFailedDescription',
      );
    });

    it('still renders other 403 on bid POST as an error', async () => {
      vi.spyOn(mockAuctionService, 'placeBid').mockReturnValue(
        throwError(
          () =>
            new HttpErrorResponse({
              status: 403,
              error: {
                status: 403,
                code: 'FORBIDDEN',
                detail: 'Acceso denegado.',
              },
            }),
        ),
      );
      await open('11111111-1111-4111-8111-111111111111');

      fixture.debugElement
        .query(By.directive(AuctionBidPanelComponent))
        .triggerEventHandler('bid', 55);
      fixture.detectChanges();

      expect(panel().isExcluded()).toBe(false);
      expect(mockToast.error).toHaveBeenCalledWith(
        'marketplace.studentAuctions.bidErrorTitle',
        'marketplace.studentAuctions.bidErrorDetail',
      );
    });
  });

  describe('background refresh', () => {
    /** Opens the auction under fake timers, so its poll ticks when the test moves the clock. */
    const openPolling = (auctionId: string): void => {
      vi.useFakeTimers();
      auctionResource.value.set(auctions.find(auction => auction.id === auctionId));
      fixture = TestBed.createComponent(AuctionDetailStudentPageComponent);
      fixture.componentRef.setInput('courseId', 'course-prog4');
      fixture.componentRef.setInput('auctionId', auctionId);
      fixture.detectChanges();
    };

    afterEach(() => {
      vi.useRealTimers();
      rankingResource.isLoading.set(false);
    });

    it('reads the auction, its ranking and the own bid again on every tick', () => {
      openPolling('11111111-1111-4111-8111-111111111111');
      const getOwnBid = vi.spyOn(mockAuctionService, 'getOwnBid');
      getOwnBid.mockClear();
      auctionResource.reload.mockClear();
      rankingResource.reload.mockClear();

      vi.advanceTimersByTime(AUCTION_DETAIL_POLL_MS);

      expect(auctionResource.reload).toHaveBeenCalledTimes(1);
      expect(rankingResource.reload).toHaveBeenCalledTimes(1);
      expect(getOwnBid).toHaveBeenCalledTimes(1);
      expect(getOwnBid).toHaveBeenLastCalledWith(
        'course-prog4',
        '11111111-1111-4111-8111-111111111111',
      );
    });

    it('skips a tick while the auction or the ranking is still being read', () => {
      openPolling('11111111-1111-4111-8111-111111111111');
      auctionResource.reload.mockClear();

      auctionResource.isLoading.set(true);
      vi.advanceTimersByTime(AUCTION_DETAIL_POLL_MS);
      auctionResource.isLoading.set(false);
      rankingResource.isLoading.set(true);
      vi.advanceTimersByTime(AUCTION_DETAIL_POLL_MS);

      expect(auctionResource.reload).not.toHaveBeenCalled();
    });

    describe('a change brought by a background read', () => {
      const flashed = (): string[] =>
        Array.from(host().querySelectorAll('[data-flash="true"]')).map(el => el.className);
      let announce: MockInstance<LiveAnnouncer['announce']>;

      beforeEach(() => {
        // The student leads with 60 over the 50 of the auction.
        vi.spyOn(mockAuctionService, 'getOwnBid').mockReturnValue(of(ownBid({ amount: 60 })));
        announce = vi.spyOn(TestBed.inject(LiveAnnouncer), 'announce').mockResolvedValue();
      });

      it('tints nothing and says nothing on the first load', () => {
        openPolling('11111111-1111-4111-8111-111111111111');
        fixture.detectChanges();

        expect(flashed()).toEqual([]);
        expect(announce).not.toHaveBeenCalled();
      });

      it('tints the leading bid and the banner, and tells the student they were outbid', () => {
        openPolling('11111111-1111-4111-8111-111111111111');
        fixture.detectChanges();

        vi.advanceTimersByTime(AUCTION_DETAIL_POLL_MS);
        auctionResource.value.set({ ...auctions[0], bestBid: 80 });
        fixture.detectChanges();

        expect(host().querySelector('.bid-card .tile')?.getAttribute('data-flash')).toBe('true');
        expect(host().querySelector('.ranking-card .banner')?.getAttribute('data-flash')).toBe(
          'true',
        );
        expect(announce).toHaveBeenCalledTimes(1);
        expect(announce).toHaveBeenCalledWith(
          'marketplace.studentAuctions.ranking.announce.outbid',
          'polite',
        );

        // The next read brings nothing new: nothing is said again.
        vi.advanceTimersByTime(AUCTION_DETAIL_POLL_MS);
        auctionResource.value.set({ ...auctions[0], bestBid: 80 });
        fixture.detectChanges();
        expect(announce).toHaveBeenCalledTimes(1);
      });

      const myEntry = {
        position: 1,
        displayName: 'Student',
        amount: 60,
        placedAt: '2026-10-24T12:00:00',
        isMe: true,
      };
      const leading: AuctionRanking = {
        mode: 'VISIBLE',
        totalBidders: 1,
        myPosition: 1,
        myAmount: 60,
        myPlacedAt: '2026-10-24T12:00:00',
        missingToLead: 0,
        entries: [myEntry],
      };
      function pollFromFirstPlace(): void {
        rankingResource.value.set(leading);
        openPolling('11111111-1111-4111-8111-111111111111');
        auctionResource.value.set({ ...auctions[0], bestBid: 60 });
        fixture.detectChanges();
        vi.advanceTimersByTime(AUCTION_DETAIL_POLL_MS);
      }

      it.each(['ranking', 'detail'])(
        'announces the new leader price when %s lands first',
        first => {
          const translate = vi.spyOn(TestBed.inject(I18nPort), 't');
          pollFromFirstPlace();
          const rank = (): void =>
            rankingResource.value.set({
              ...leading,
              totalBidders: 2,
              myPosition: 2,
              entries: [
                { ...myEntry, displayName: 'Competitor', amount: 135, isMe: false },
                { ...myEntry, position: 2 },
              ],
            });
          const detail = (): void => auctionResource.value.set({ ...auctions[0], bestBid: 135 });
          for (const update of first === 'ranking' ? [rank, detail] : [detail, rank]) {
            update();
            fixture.detectChanges();
          }
          expect(announce).toHaveBeenCalledTimes(1);
          expect(
            translate.mock.calls.filter(([key]) => key.endsWith('ranking.announce.outbid')),
          ).toEqual([['marketplace.studentAuctions.ranking.announce.outbid', { n: '135' }]]);
          expect(host().querySelector('.ranking-card li.row')?.getAttribute('data-flash')).toBe(
            'true',
          );
        },
      );

      it.each(['ranking', 'detail'])('keeps private rankings quiet when %s lands first', first => {
        pollFromFirstPlace();
        const rank = (): void =>
          rankingResource.value.set({
            ...leading,
            totalBidders: null,
            myPosition: null,
            missingToLead: null,
            entries: [{ ...myEntry, position: null }],
          });
        const detail = (): void =>
          auctionResource.value.set({
            ...auctions[0],
            bestBid: undefined,
            inFinalPhase: true,
            status: 'EVALUATING_WINNER',
          });
        for (const update of first === 'ranking' ? [rank, detail] : [detail, rank]) {
          update();
          fixture.detectChanges();
          expect(announce).not.toHaveBeenCalled();
        }
        expect(
          host().querySelector('.clock-card app-auction-time')?.getAttribute('data-flash'),
        ).toBe('true');
      });

      it('announces a confirmed rank change once detail recovers from a failed poll', () => {
        const translate = vi.spyOn(TestBed.inject(I18nPort), 't');
        pollFromFirstPlace();
        auctionResource.error.set(new HttpErrorResponse({ status: 500 }));
        fixture.detectChanges();
        rankingResource.value.set({
          ...leading,
          myPosition: 2,
          totalBidders: 2,
          entries: [
            { ...myEntry, displayName: 'Competitor', amount: 135, isMe: false },
            { ...myEntry, position: 2 },
          ],
        });
        fixture.detectChanges();
        expect(announce).not.toHaveBeenCalled();

        vi.advanceTimersByTime(AUCTION_DETAIL_POLL_MS);
        auctionResource.value.set({ ...auctions[0], bestBid: 135 });
        auctionResource.error.set(undefined);
        fixture.detectChanges();
        expect(announce).toHaveBeenCalledTimes(1);
        expect(translate).toHaveBeenCalledWith(
          'marketplace.studentAuctions.ranking.announce.outbid',
          { n: '135' },
        );
      });

      it('ends the tint after the fade', () => {
        openPolling('11111111-1111-4111-8111-111111111111');
        fixture.detectChanges();
        vi.advanceTimersByTime(AUCTION_DETAIL_POLL_MS);
        auctionResource.value.set({ ...auctions[0], bestBid: 55 });
        fixture.detectChanges();
        expect(flashed()).toContain('tile');

        vi.advanceTimersByTime(CHANGE_FLASH_MS);
        fixture.detectChanges();
        expect(flashed()).toEqual([]);
      });

      it('does not tint a change read by the student, outside the poll', () => {
        openPolling('11111111-1111-4111-8111-111111111111');
        fixture.detectChanges();

        // A read the page asked for itself (after the student's own bid), not a poll tick.
        auctionResource.value.set({ ...auctions[0], bestBid: 80 });
        fixture.detectChanges();

        expect(flashed()).toEqual([]);
        expect(announce).not.toHaveBeenCalled();
      });

      it('says nothing when a background read of the ranking fails and then recovers', () => {
        // The ranking reports first place; the visible fallback would say outbid.
        rankingResource.value.set({
          mode: 'VISIBLE',
          totalBidders: 3,
          myPosition: 1,
          myAmount: 60,
          myPlacedAt: '2026-10-24T12:00:00',
          missingToLead: 0,
          entries: [],
        });
        openPolling('11111111-1111-4111-8111-111111111111');
        auctionResource.value.set({ ...auctions[0], bestBid: 135 });
        fixture.detectChanges();

        vi.advanceTimersByTime(AUCTION_DETAIL_POLL_MS);
        rankingResource.error.set(new HttpErrorResponse({ status: 503 }));
        fixture.detectChanges();
        expect(flashed()).toEqual([]);
        expect(announce).not.toHaveBeenCalled();

        vi.advanceTimersByTime(AUCTION_DETAIL_POLL_MS);
        rankingResource.error.set(undefined);
        fixture.detectChanges();
        expect(flashed()).toEqual([]);
        expect(announce).not.toHaveBeenCalled();
      });
    });

    it('stops reading an auction that no longer changes, and keeps reading one being settled', () => {
      openPolling('11111111-1111-4111-8111-111111111111');
      const getOwnBid = vi.spyOn(mockAuctionService, 'getOwnBid');

      for (const status of [
        'CANCELLED',
        'MARKED_DESERTED',
        'CLOSED',
        'FAILED_SETTLEMENT',
      ] as const) {
        auctionResource.value.set({ ...auctions[0], status });
        auctionResource.reload.mockClear();
        rankingResource.reload.mockClear();
        getOwnBid.mockClear();
        vi.advanceTimersByTime(AUCTION_DETAIL_POLL_MS);
        expect(auctionResource.reload).not.toHaveBeenCalled();
        expect(rankingResource.reload).not.toHaveBeenCalled();
        expect(getOwnBid).not.toHaveBeenCalled();
      }

      auctionResource.value.set({ ...auctions[0], status: 'EVALUATING_WINNER' });
      vi.advanceTimersByTime(AUCTION_DETAIL_POLL_MS);
      expect(auctionResource.reload).toHaveBeenCalledTimes(1);
    });

    it('keeps quiet when the background read of the own bid fails', () => {
      openPolling('11111111-1111-4111-8111-111111111111');
      vi.spyOn(mockAuctionService, 'getOwnBid').mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 500 })),
      );
      mockToast.error.mockClear();

      vi.advanceTimersByTime(AUCTION_DETAIL_POLL_MS);

      expect(mockToast.error).not.toHaveBeenCalled();
    });

    it('refreshes every 1500 ms while in settlement status, and keeps 5000 ms when open', () => {
      openPolling('11111111-1111-4111-8111-111111111111');
      auctionResource.reload.mockClear();

      // In OPEN status, 1500 ms does not trigger reload; 5000 ms does.
      vi.advanceTimersByTime(AUCTION_SETTLING_POLL_MS);
      expect(auctionResource.reload).not.toHaveBeenCalled();

      vi.advanceTimersByTime(AUCTION_DETAIL_POLL_MS - AUCTION_SETTLING_POLL_MS);
      expect(auctionResource.reload).toHaveBeenCalledTimes(1);
      auctionResource.reload.mockClear();

      // In EVALUATING_WINNER, polls every 1500 ms
      auctionResource.value.set({ ...auctions[0], status: 'EVALUATING_WINNER' });
      fixture.detectChanges();

      vi.advanceTimersByTime(AUCTION_SETTLING_POLL_MS);
      expect(auctionResource.reload).toHaveBeenCalledTimes(1);
    });

    it('refreshes every 1500 ms when OPEN but end time has passed', () => {
      openPolling('11111111-1111-4111-8111-111111111111');
      auctionResource.reload.mockClear();

      auctionResource.value.set({
        ...auctions[0],
        status: 'OPEN',
        endsAt: new Date(Date.now() - 1000).toISOString(),
      });
      fixture.detectChanges();

      vi.advanceTimersByTime(AUCTION_SETTLING_POLL_MS);
      expect(auctionResource.reload).toHaveBeenCalledTimes(1);
    });

    it('triggers immediate balance refresh when an auction reaches a terminal state', () => {
      openPolling('11111111-1111-4111-8111-111111111111');
      fixture.detectChanges();
      mockHeaderData.reloadAccount.mockClear();

      auctionResource.value.set({ ...auctions[0], status: 'CLOSED' });
      fixture.detectChanges();

      expect(mockHeaderData.reloadAccount).toHaveBeenCalledTimes(1);
    });

    it('does not refresh the balance for an auction that is already settled when it loads', () => {
      vi.useFakeTimers();
      auctionResource.value.set({ ...auctions[0], status: 'CLOSED' });
      fixture = TestBed.createComponent(AuctionDetailStudentPageComponent);
      fixture.componentRef.setInput('courseId', 'course-prog4');
      fixture.componentRef.setInput('auctionId', '11111111-1111-4111-8111-111111111111');
      mockHeaderData.reloadAccount.mockClear();
      fixture.detectChanges();

      expect(mockHeaderData.reloadAccount).not.toHaveBeenCalled();
    });
  });

  describe('a bid that stays pending', () => {
    const pending = (amount = 50): AuctionOwnBidResponse =>
      ownBid({ amount, status: 'HOLD_REQUESTED' });

    it('follows it until Accounting confirms the hold', async () => {
      await open('11111111-1111-4111-8111-111111111111');
      vi.useFakeTimers();
      try {
        let calls = 0;
        const getOwnBid = vi.spyOn(mockAuctionService, 'getOwnBid').mockImplementation(() => {
          calls++;
          return of(calls < 6 ? pending() : ownBid({ amount: 50, status: 'ACTIVE' }));
        });
        getOwnBid.mockClear();
        calls = 0;

        fixture.debugElement
          .query(By.directive(AuctionBidPanelComponent))
          .triggerEventHandler('bid', 50);
        expect(mockToast.info).toHaveBeenCalledWith(
          'marketplace.studentAuctions.bidPendingTitle',
          'marketplace.studentAuctions.bidPendingDetail',
        );
        expect(mockHeaderData.reloadAccount).not.toHaveBeenCalled();

        // Polls at 800, 1800, 2800, 4800 and 6800 ms stay pending; the sixth, at 9800 ms, confirms.
        vi.advanceTimersByTime(6800);
        expect(calls).toBe(5);
        expect(mockHeaderData.reloadAccount).not.toHaveBeenCalled();

        vi.advanceTimersByTime(3000);
        expect(calls).toBe(6);
        expect(mockHeaderData.reloadAccount).toHaveBeenCalledTimes(1);
        expect(auctionResource.reload).toHaveBeenCalledTimes(1);
        expect(rankingResource.reload).toHaveBeenCalledTimes(1);
        expect(mockToast.success).toHaveBeenCalledWith(
          'marketplace.studentAuctions.bidSuccessTitle',
          'marketplace.studentAuctions.bidSuccessDetail',
        );
      } finally {
        vi.useRealTimers();
      }
    });

    it('gives up after the polling window (~30 s)', async () => {
      await open('11111111-1111-4111-8111-111111111111');
      vi.useFakeTimers();
      try {
        const getOwnBid = vi.spyOn(mockAuctionService, 'getOwnBid').mockReturnValue(of(pending()));
        getOwnBid.mockClear();

        fixture.debugElement
          .query(By.directive(AuctionBidPanelComponent))
          .triggerEventHandler('bid', 50);
        vi.advanceTimersByTime(30_000);

        expect(mockToast.info).toHaveBeenCalledWith(
          'marketplace.studentAuctions.bidPendingHoldTitle',
          'marketplace.studentAuctions.bidPendingHoldDetail',
        );
        expect(mockHeaderData.reloadAccount).toHaveBeenCalledTimes(1);
        const callsAfterWindow = getOwnBid.mock.calls.length;
        expect(callsAfterWindow).toBe(10); // initial 800 ms + 9 retries

        vi.advanceTimersByTime(30_000);
        expect(getOwnBid.mock.calls.length).toBe(callsAfterWindow);
      } finally {
        vi.useRealTimers();
      }
    });

    it('stops following it when the page is destroyed', async () => {
      await open('11111111-1111-4111-8111-111111111111');
      vi.useFakeTimers();
      try {
        const getOwnBid = vi.spyOn(mockAuctionService, 'getOwnBid').mockReturnValue(of(pending()));
        getOwnBid.mockClear();

        fixture.debugElement
          .query(By.directive(AuctionBidPanelComponent))
          .triggerEventHandler('bid', 50);
        vi.advanceTimersByTime(800);
        expect(getOwnBid).toHaveBeenCalledTimes(1);

        vi.advanceTimersByTime(400);
        fixture.destroy();
        vi.advanceTimersByTime(30_000);

        expect(getOwnBid).toHaveBeenCalledTimes(1);
        expect(mockHeaderData.reloadAccount).not.toHaveBeenCalled();
      } finally {
        vi.useRealTimers();
      }
    });
  });

  describe('QA fixes (R16, R18, R21)', () => {
    it('shows the friendly not-found state for a non-UUID auctionId like "abc" or "new" without querying own bid or toasting (R16, R18)', async () => {
      const getOwnBid = vi.spyOn(mockAuctionService, 'getOwnBid');
      getOwnBid.mockClear();

      await open('abc');

      expect(host().querySelector('generic-empty-state')).toBeTruthy();
      expect(host().querySelector('app-error-state')).toBeNull();
      expect(getOwnBid).not.toHaveBeenCalled();
      expect(mockToast.error).not.toHaveBeenCalled();
    });

    it('does not stack a second toast when own-bid lookup fails alongside a failed detail load (R16)', async () => {
      auctionResource.error.set(new HttpErrorResponse({ status: 500 }));
      vi.spyOn(mockAuctionService, 'getOwnBid').mockReturnValue(
        throwError(() => new HttpErrorResponse({ status: 500 })),
      );

      await open('11111111-1111-4111-8111-111111111111');

      expect(host().querySelector('app-error-state')).toBeTruthy();
      expect(mockToast.error).not.toHaveBeenCalled();
    });

    it('disables the bid button synchronously on the first click before detectChanges (R21)', async () => {
      const pendingBid = new Subject<Pick<AuctionBidResponse, 'attemptId' | 'status'>>();
      vi.spyOn(mockAuctionService, 'placeBid').mockReturnValue(pendingBid.asObservable());

      await open('11111111-1111-4111-8111-111111111111');

      const bidBtn = host().querySelector<HTMLButtonElement>(
        'app-auction-bid-panel button[genericButton][block]:not([destructive])',
      )!;
      expect(bidBtn).toBeTruthy();
      expect(bidBtn.disabled).toBe(false);

      bidBtn.click();

      // Without calling fixture.detectChanges(), the bid button is already disabled on the DOM.
      expect(bidBtn.disabled).toBe(true);
    });
  });
});
