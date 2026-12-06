import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { Router, provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericItemIcon, GenericModal } from '@2026-p4-fe/ui';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { StudentAuctionItem } from '../../data-access/course-auctions-student.models';
import { AuctionTimeComponent } from '../auction-time/auction-time.component';
import { StudentAuctionCardComponent } from './student-auction-card.component';

const HOUR = 3_600_000;

describe('StudentAuctionCardComponent', () => {
  let fixture: ComponentFixture<StudentAuctionCardComponent>;
  const now = Date.now();

  const visible: StudentAuctionItem = {
    id: 'auction-1',
    status: 'OPEN',
    mode: 'VISIBLE',
    startsAt: new Date(now - HOUR).toISOString(),
    endsAt: new Date(now + 24 * HOUR).toISOString(),
    bestBid: 50,
    inFinalPhase: false,
    baseAmount: 10,
    minIncrement: 5,
    lot: {
      templateId: 'shield-1',
      itemType: 'SHIELD',
      name: 'Escudo de Roble',
      description: 'Absorbe 2 fallos en desafíos.',
    },
  };

  const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
  const show = (auction: StudentAuctionItem, myBid?: number): void => {
    fixture.componentRef.setInput('auction', auction);
    fixture.componentRef.setInput('myBid', myBid);
    fixture.detectChanges();
  };

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [StudentAuctionCardComponent],
      providers: [provideRouter([]), provideFakeI18n()],
    }).compileComponents();

    fixture = TestBed.createComponent(StudentAuctionCardComponent);
    fixture.componentRef.setInput('courseId', 'course-1');
    fixture.componentRef.setInput('now', now);
    show(visible);
  });

  it('opens the detail when the card is clicked, but not from its own buttons', () => {
    const navigate = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);

    host().querySelector<HTMLElement>('.name')!.click();
    expect(navigate).toHaveBeenCalledTimes(1);
    expect(navigate.mock.calls[0][0].join('/')).toContain('auctions/auction-1');

    host().querySelector<HTMLButtonElement>('.actions button')!.click();
    expect(navigate).toHaveBeenCalledTimes(1);
  });

  it('names the auction, with its mode and stage badges', () => {
    expect(host().querySelector('.name')?.textContent).toContain('Escudo de Roble');
    expect(host().querySelector('.mode')?.textContent).toContain(
      'marketplace.studentAuctions.modes.VISIBLE',
    );
    expect(host().getAttribute('data-stage')).toBe('green');
    expect(host().querySelector('.badges')?.textContent).toContain(
      'marketplace.studentAuctions.stages.green',
    );
  });

  it('renders lot description and configured settings', () => {
    fixture.componentRef.setInput('auction', {
      ...visible,
      lot: {
        ...visible.lot!,
        configuration: { charges: 2, applicableChallenges: 'ALL' },
      },
    });
    fixture.detectChanges();

    expect(host().querySelector('.lot-desc')?.textContent).toBe('Absorbe 2 fallos en desafíos.');
    // The row grid places the text in the body next to the art, never inside the art column.
    expect(host().querySelector('.body > .lot-desc')).not.toBeNull();
    expect(host().querySelector('.art .lot-desc')).toBeNull();
    expect(host().querySelector('.lot-summary')?.textContent).toContain(
      'marketplace.professor.auctions.lot.charges',
    );
  });

  it('draws the icon frozen in the lot, or the shape of its strength without one', () => {
    const lotIcon = (): [string, number | undefined, string] => {
      const icon = fixture.debugElement.query(By.directive(GenericItemIcon))
        .componentInstance as GenericItemIcon;
      return [icon.kind(), icon.tier(), icon.variant()];
    };
    show({ ...visible, lot: { ...visible.lot, iconShape: 3, iconVariant: 'emerald' } });
    expect(lotIcon()).toEqual(['shield', 3, 'emerald']);

    show({ ...visible, lot: { ...visible.lot, configuration: { charges: 2 } } });
    expect(lotIcon()).toEqual(['shield', 2, 'default']);
  });

  it('has no bid panel: the bidding is in the detail', () => {
    expect(host().querySelector('input, generic-input, .bid-btn')).toBeNull();
  });

  it('counts down to the end of the auction', () => {
    const time = fixture.debugElement.query(By.directive(AuctionTimeComponent))
      .componentInstance as AuctionTimeComponent;
    expect(time.auction().endsAt).toBe(visible.endsAt);
    expect(host().querySelector('app-countdown')).toBeTruthy();
  });

  it('shows the leading amount of a visible auction, and no leader it does not know', () => {
    const facts = host().querySelector('.facts')?.textContent ?? '';
    expect(facts).toContain('marketplace.studentAuctions.leadOffer');
    expect(facts).toContain('50');
    expect(facts).not.toContain('marketplace.studentAuctions.leader');
  });

  it('says that the student leads, only when the own bid reaches the leading one', () => {
    show(visible, 50);
    expect(host().querySelector('.facts')?.textContent).toContain(
      'marketplace.studentAuctions.leaderYou',
    );

    show(visible, 40);
    expect(host().querySelector('.facts')?.textContent).not.toContain(
      'marketplace.studentAuctions.leaderYou',
    );
    expect(host().querySelector('.facts')?.textContent).toContain('40');
  });

  it('hides the offer and the leader of a blind auction, and of the final phase', () => {
    show({ ...visible, mode: 'BLIND', bestBid: null });
    const facts = host().querySelector('.facts');
    expect(facts?.textContent).toContain('marketplace.studentAuctions.hiddenShort');
    expect(facts?.textContent).toContain('marketplace.studentAuctions.hiddenLeader');
    expect(facts?.querySelectorAll('.hidden').length).toBe(2);

    show({ ...visible, inFinalPhase: true });
    expect(host().querySelector('.facts')?.textContent).toContain(
      'marketplace.studentAuctions.hiddenLeader',
    );
  });

  it('links "Ver subasta" to the detail of the auction in the course market', () => {
    const link = host().querySelector<HTMLAnchorElement>('a[genericButton]');
    expect(link?.getAttribute('href')).toBe('/courses/course-1/market/auctions/auction-1');
    expect(link?.textContent).toContain('marketplace.studentAuctions.viewAuction');
  });

  it('opens the rules of the auction in a modal from "Ver reglas"', () => {
    const rulesButton = host().querySelector<HTMLButtonElement>('button[genericButton]');
    expect(rulesButton?.textContent).toContain('marketplace.studentAuctions.viewRules');
    expect(host().querySelector('generic-modal')).toBeNull();

    rulesButton?.click();
    fixture.detectChanges();

    const modal = fixture.debugElement.query(By.directive(GenericModal))
      .componentInstance as GenericModal;
    expect(modal.title()).toBe('marketplace.studentAuctions.rules.title');
    expect(host().querySelector('.rules-modal')?.textContent).toContain(
      'Absorbe 2 fallos en desafíos.',
    );
    expect(host().querySelector('app-auction-rules')).toBeTruthy();
    expect(host().querySelector('.rules-modal')?.textContent).toContain(
      'marketplace.studentAuctions.explain.VISIBLE',
    );

    modal.closed.emit();
    fixture.detectChanges();
    expect(host().querySelector('generic-modal')).toBeNull();
  });

  it('turns grey and says it ended once the auction closed', () => {
    show({ ...visible, endsAt: new Date(now - HOUR).toISOString() });

    expect(host().getAttribute('data-stage')).toBe('closed');
    expect(host().querySelector('app-countdown')).toBeNull();
    expect(host().querySelector('.time')?.textContent).toContain(
      'marketplace.studentAuctions.ended',
    );
  });

  it('is a row of the list in row layout, without changing what it tells', () => {
    fixture.componentRef.setInput('layout', 'row');
    fixture.detectChanges();

    expect(host().querySelector('.auction.is-row')).toBeTruthy();
    expect(host().querySelector('.name')?.textContent).toContain('Escudo de Roble');
    expect(host().querySelectorAll('.actions > *').length).toBe(2);
  });

  it('tints its leading bid and its badges only for changes of its own auction', () => {
    show(visible, 400);
    const flashed = (): string[] =>
      Array.from(host().querySelectorAll('[data-flash="true"]')).map(el => el.className);

    fixture.componentRef.setInput('flash', new Set(['other-auction:leader']));
    fixture.detectChanges();
    expect(flashed()).toEqual([]);

    fixture.componentRef.setInput('flash', new Set(['auction-1:leader', 'auction-1:status']));
    fixture.detectChanges();
    expect(flashed()).toEqual(['badges', '']);
    expect(host().querySelector('.facts > div:first-child')?.getAttribute('data-flash')).toBe(
      'true',
    );
  });

  it('shows "noBidsYet" instead of 0 when a visible auction has no bids yet (R19)', () => {
    show({ ...visible, bestBid: null });
    const firstFact = host().querySelector('.facts > div:first-child');
    expect(firstFact?.textContent).toContain('marketplace.studentAuctions.noBidsYet');
    expect(firstFact?.querySelector('generic-item-icon')).toBeNull();
  });
});
