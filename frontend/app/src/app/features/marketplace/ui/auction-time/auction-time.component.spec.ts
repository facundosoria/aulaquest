import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { beforeEach, describe, expect, it } from 'vitest';

import { GenericProgress } from '@2026-p4-fe/ui';

import { provideFakeI18n } from '../../../../core/i18n/i18n-testing';
import { StudentAuctionItem } from '../../data-access/course-auctions-student.models';
import { CountdownComponent } from '../countdown/countdown.component';
import { AuctionTimeComponent } from './auction-time.component';

const NOW = Date.parse('2026-11-05T12:00:00Z');
const HOUR = 3_600_000;
const at = (ms: number): string => new Date(NOW + ms).toISOString();

function auction(overrides: Partial<StudentAuctionItem> = {}): StudentAuctionItem {
  return {
    id: 'a-1',
    status: 'OPEN',
    mode: 'VISIBLE',
    startsAt: at(-5 * HOUR),
    endsAt: at(5 * HOUR),
    ...overrides,
  };
}

describe('AuctionTimeComponent', () => {
  let fixture: ComponentFixture<AuctionTimeComponent>;

  const show = (a: StudentAuctionItem): HTMLElement => {
    fixture.componentRef.setInput('auction', a);
    fixture.componentRef.setInput('now', NOW);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [AuctionTimeComponent],
      providers: [provideFakeI18n()],
    });
    fixture = TestBed.createComponent(AuctionTimeComponent);
  });

  it('counts down to the end with a bar of the elapsed time, tinted by the stage', () => {
    const host = show(auction());
    const countdown = fixture.debugElement.query(By.directive(CountdownComponent))
      .componentInstance as CountdownComponent;
    const bar = fixture.debugElement.query(By.directive(GenericProgress))
      .componentInstance as GenericProgress;

    expect(host.getAttribute('data-stage')).toBe('yellow');
    expect(countdown.end()).toBe(at(5 * HOUR));
    expect(bar.value()).toBe(50);
  });

  it('keeps the countdown, the stage badge and the bar inside the one boxed element', () => {
    fixture.componentRef.setInput('showStage', true);
    const host = show(auction({ endsAt: at(30 * 24 * HOUR) }));
    const box = host.querySelector('.time');

    expect(box?.querySelector('app-countdown')).toBeTruthy();
    expect(box?.querySelector('.stage')).toBeTruthy();
    expect(box?.querySelector('generic-progress')).toBeTruthy();
    // The badge shares the row with the countdown, which wraps it instead of overflowing.
    expect(box?.querySelector('.row.has-stage > .stage')).toBeTruthy();
  });

  it('says the auction ended instead of counting down', () => {
    const host = show(auction({ endsAt: at(-HOUR) }));

    expect(host.getAttribute('data-stage')).toBe('closed');
    expect(host.querySelector('app-countdown')).toBeNull();
    expect(host.querySelector('generic-progress')).toBeNull();
    expect(host.textContent).toContain('marketplace.studentAuctions.ended');
  });
});
