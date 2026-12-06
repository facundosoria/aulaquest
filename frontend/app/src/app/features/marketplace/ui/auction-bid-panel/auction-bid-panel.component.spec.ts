import { WritableSignal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it } from 'vitest';

import { GenericButton, GenericButtonStyle } from '@2026-p4-fe/ui';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { StudentAuctionItem } from '../../data-access/course-auctions-student.models';
import { AuctionBidPanelComponent } from './auction-bid-panel.component';

const NOW = Date.parse('2026-11-05T12:00:00Z');
const HOUR = 3_600_000;

const visible: StudentAuctionItem = {
  id: 'a-1',
  status: 'OPEN',
  mode: 'VISIBLE',
  startsAt: new Date(NOW - HOUR).toISOString(),
  endsAt: new Date(NOW + 24 * HOUR).toISOString(),
  bestBid: 1000,
  inFinalPhase: false,
  baseAmount: 500,
  minIncrement: 50,
};

const blind: StudentAuctionItem = {
  ...visible,
  mode: 'BLIND',
  bestBid: null,
  baseAmount: 300,
  minIncrement: null,
};

describe('AuctionBidPanelComponent', () => {
  let fixture: ComponentFixture<AuctionBidPanelComponent>;
  let bids: number[];
  let withdrawals: number;

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const submit = (): HTMLButtonElement =>
    host().querySelector<HTMLButtonElement>('button[genericButton][block]:not([destructive])')!;
  const amountInput = (): HTMLInputElement => host().querySelector('input')!;
  const chips = (): string[] =>
    Array.from(host().querySelectorAll('.quick generic-button')).map(
      chip => chip.textContent?.trim() ?? '',
    );
  const show = (
    auction: StudentAuctionItem,
    inputs: {
      myBid?: number;
      balance?: number | null;
      isExcluded?: boolean;
      isRefundPending?: boolean;
    } = {},
  ): void => {
    fixture.componentRef.setInput('auction', auction);
    fixture.componentRef.setInput('myBid', inputs.myBid);
    fixture.componentRef.setInput('balance', inputs.balance === undefined ? 4200 : inputs.balance);
    fixture.componentRef.setInput('isExcluded', inputs.isExcluded ?? false);
    fixture.componentRef.setInput('isRefundPending', inputs.isRefundPending ?? false);
    fixture.detectChanges();
  };

  beforeEach(async () => {
    bids = [];
    withdrawals = 0;
    await TestBed.configureTestingModule({
      imports: [AuctionBidPanelComponent],
      providers: [provideFakeI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(AuctionBidPanelComponent);
    fixture.componentRef.setInput('now', NOW);
    fixture.componentInstance.bid.subscribe(amount => bids.push(amount));
    fixture.componentInstance.withdraw.subscribe(() => withdrawals++);
  });

  it('starts at the minimum bid: the leader plus the increment', () => {
    show(visible);
    expect(amountInput().value).toBe('1050');
    expect(host().textContent).toContain('marketplace.studentAuctions.bidPanel.leaderBid');
    expect(host().textContent).toMatch(/4[.,]?200/);
  });

  it('sends the amount of the field', () => {
    show(visible);
    submit().click();
    expect(bids).toEqual([1050]);
  });

  it('offers the minimum and three steps over it, and a chip sets the amount', () => {
    show(visible);
    const quick = host().querySelectorAll('.quick generic-button');
    expect(quick.length).toBe(4);

    fixture.debugElement
      .queryAll(By.css('.quick generic-button'))[1]
      .triggerEventHandler('click', null);
    fixture.detectChanges();
    // 1050 (minimum) + 2 increments of 50.
    expect(amountInput().value).toBe('1150');
    expect(chips()[1]).toContain('marketplace.studentAuctions.bidPanel.plus');

    fixture.debugElement
      .queryAll(By.css('.quick generic-button'))[0]
      .triggerEventHandler('click', null);
    fixture.detectChanges();
    expect(amountInput().value).toBe('1050');
  });

  describe('when someone else raises the leading bid while the student looks', () => {
    const quickChip = (index: number): void => {
      fixture.debugElement
        .queryAll(By.css('.quick generic-button'))
        [index].triggerEventHandler('click', null);
      fixture.detectChanges();
    };

    it('moves the default amount to the new minimum', () => {
      show(visible);

      show({ ...visible, bestBid: 1100 });

      expect(amountInput().value).toBe('1150');
    });

    it('keeps an amount the student picked when it still clears the new minimum', () => {
      show(visible);
      quickChip(3); // 1050 + 10 increments of 50

      show({ ...visible, bestBid: 1100 });

      expect(amountInput().value).toBe('1550');
    });

    it('moves a picked amount that is now too low up to the new minimum', () => {
      show(visible);
      quickChip(1); // 1150

      show({ ...visible, bestBid: 1200 });

      expect(amountInput().value).toBe('1250');
    });
  });

  it('tints the leading bid only while the page says it just changed', () => {
    show(visible);
    const leader = (): Element | null => host().querySelector('.tiles .tile');
    expect(leader()?.getAttribute('data-flash')).toBeNull();

    fixture.componentRef.setInput('flash', new Set(['leader']));
    fixture.detectChanges();
    expect(leader()?.getAttribute('data-flash')).toBe('true');

    fixture.componentRef.setInput('flash', new Set(['status']));
    fixture.detectChanges();
    expect(leader()?.getAttribute('data-flash')).toBeNull();
  });

  it('counts the quick amounts of a blind auction in tens', () => {
    show(blind);
    expect(amountInput().value).toBe('300');

    fixture.debugElement
      .queryAll(By.css('.quick generic-button'))[3]
      .triggerEventHandler('click', null);
    fixture.detectChanges();
    // 300 + 10 steps of 10 coins.
    expect(amountInput().value).toBe('400');
  });

  it('does not offer a quick amount that the balance cannot cover', () => {
    show(visible, { balance: 1100 });
    const disabled = fixture.debugElement
      .queryAll(By.css('.quick generic-button'))
      .map(chip => (chip.componentInstance as GenericButton).disabled());

    // The minimum (1050) fits; 1150, 1300 and 1550 do not.
    expect(disabled).toEqual([false, true, true, true]);
  });

  it('moves the amount by the increment with the stepper and never under the minimum', () => {
    show(visible);
    const [down, up] = Array.from(
      host().querySelectorAll<HTMLButtonElement>('.stepper button[genericButton]'),
    );
    expect(down.disabled).toBe(true);

    up.click();
    fixture.detectChanges();
    expect(amountInput().value).toBe('1100');

    down.click();
    fixture.detectChanges();
    expect(amountInput().value).toBe('1050');
  });

  it('refuses an amount over what the balance covers, and tells the most that it does', () => {
    show(visible, { balance: 2000 });
    (fixture.componentInstance as unknown as { amount: WritableSignal<string> }).amount.set('2500');
    fixture.detectChanges();

    expect(submit().disabled).toBe(true);
    expect(host().querySelector('.after')?.textContent).toContain(
      'marketplace.studentAuctions.errorMax',
    );
  });

  it('never reads an unknown balance as 0: the minimum stays offered', () => {
    show(visible, { balance: null });
    expect(amountInput().value).toBe('1050');
    expect(host().textContent).not.toContain('marketplace.studentAuctions.notEnough');
    expect(submit().disabled).toBe(false);
  });

  it('keeps the blind bid behind the acknowledgement of the notice', () => {
    show(blind);
    expect(host().querySelector('generic-callout')?.textContent).toContain(
      'marketplace.studentAuctions.bidPanel.blindWarning',
    );
    expect(submit().disabled).toBe(true);

    fixture.debugElement
      .query(By.css('generic-checkbox'))
      .triggerEventHandler('checkedChange', true);
    fixture.detectChanges();
    expect(submit().disabled).toBe(false);

    submit().click();
    expect(bids).toEqual([300]);
  });

  it('asks for no acknowledgement in a visible auction', () => {
    show(visible);
    expect(host().querySelector('generic-checkbox')).toBeNull();
  });

  it('lets the student withdraw the bid of a blind auction only', () => {
    show(blind, { myBid: 300 });
    const withdraw = host().querySelector<HTMLButtonElement>('button[destructive]');
    expect(withdraw?.textContent).toContain('marketplace.studentAuctions.withdraw');
    withdraw?.click();
    expect(withdrawals).toBe(1);

    show(visible, { myBid: 700 });
    expect(host().querySelector('button[destructive]')).toBeNull();
  });

  it('warns the student who was outbid', () => {
    show(visible, { myBid: 700 });
    expect(host().textContent).toContain('marketplace.studentAuctions.bidPanel.outbid');

    show(visible, { myBid: 1000 });
    expect(host().textContent).not.toContain('marketplace.studentAuctions.bidPanel.outbid');
  });

  it('only tells that the auction closed, without a form', () => {
    show({ ...visible, endsAt: new Date(NOW - HOUR).toISOString() });
    expect(host().textContent).toContain('marketplace.studentAuctions.bidPanel.closedNotice');
    expect(host().querySelector('input')).toBeNull();
  });

  it('keeps the bid button of the panel a styled native button', () => {
    show(visible);
    const style = fixture.debugElement
      .queryAll(By.directive(GenericButtonStyle))
      .map(button => button.injector.get(GenericButtonStyle));
    expect(style.some(button => button.variant() === 'primary')).toBe(true);
  });

  it('closes the form when the end, sent as UTC without offset, has passed', () => {
    // 11:00Z is before the 12:00Z NOW. Read as local time (UTC-3) it would still be open.
    show({ ...visible, endsAt: '2026-11-05T11:00:00' });
    expect(host().textContent).toContain('marketplace.studentAuctions.bidPanel.closedNotice');
  });
  it('shows excluded notice, disables the bid button and hides withdraw when excluded', () => {
    show(blind, { myBid: 300, isExcluded: true });
    expect(host().querySelector('generic-callout')?.textContent).toContain(
      'marketplace.studentAuctions.bidPanel.excludedNotice',
    );
    expect(submit().disabled).toBe(true);
    expect(host().querySelector('button[destructive]')).toBeNull();
    expect(amountInput().disabled).toBe(true);
  });

  it('holds the form with a hint while the refund of a withdrawn bid is pending', () => {
    show(blind, { isRefundPending: true });
    const callout = host().querySelector('generic-callout')?.textContent ?? '';
    expect(callout).toContain('marketplace.studentAuctions.bidPanel.refundPendingNotice');
    expect(callout).not.toContain('marketplace.studentAuctions.bidPanel.excludedNotice');
    expect(submit().disabled).toBe(true);
    expect(amountInput().disabled).toBe(true);
    const quickChips = Array.from(host().querySelectorAll<HTMLButtonElement>('.quick button'));
    expect(quickChips.length).toBeGreaterThan(0);
    expect(quickChips.every(chip => chip.disabled)).toBe(true);
  });

  it('shows "noBidsYet" instead of 0 when a visible auction has no bids yet (R19)', () => {
    show({ ...visible, bestBid: null, baseAmount: 100 });
    const leaderTile = host().querySelector('.tiles .tile');
    expect(leaderTile?.textContent).toContain('marketplace.studentAuctions.noBidsYet');
    expect(leaderTile?.querySelector('generic-item-icon')).toBeNull();
  });

  it('uses a generic submit label when the entered amount is invalid or empty (R19)', () => {
    show(visible, { balance: 2000 });
    const amountSig = (fixture.componentInstance as unknown as { amount: WritableSignal<string> })
      .amount;

    for (const invalid of ['', '-1', '1.5', '1,5', '99999']) {
      amountSig.set(invalid);
      fixture.detectChanges();
      expect(submit().disabled).toBe(true);
      expect(submit().textContent?.trim()).toBe(
        'marketplace.studentAuctions.bidPanel.submitGeneric',
      );
    }

    // With an existing bid, invalid amounts use the generic raise label.
    show(visible, { myBid: 1000, balance: 2000 });
    amountSig.set('-5');
    fixture.detectChanges();
    expect(submit().disabled).toBe(true);
    expect(submit().textContent?.trim()).toBe('marketplace.studentAuctions.bidPanel.raiseGeneric');
  });
});
