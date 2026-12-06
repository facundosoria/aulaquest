import { TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';

import { describe, expect, it } from 'vitest';

import { GenericTable } from '@2026-p4-fe/ui';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AuctionBidsTableComponent } from './auction-bids-table.component';

describe('AuctionBidsTableComponent pagination', () => {
  it('shows twenty bids per page and keeps the remaining eight available', () => {
    TestBed.configureTestingModule({
      imports: [AuctionBidsTableComponent],
      providers: [provideSpanishI18n()],
    });
    const fixture = TestBed.createComponent(AuctionBidsTableComponent);
    fixture.componentRef.setInput(
      'bids',
      Array.from({ length: 28 }, (_, index) => ({
        bidId: index + 1,
        studentId: `student-${index}`,
        displayName: `Student ${index}`,
        amount: 500 - index * 10,
        placedAt: '2026-11-05T12:00:00Z',
        status: 'REPLACED',
      })),
    );
    fixture.detectChanges();
    const table = fixture.debugElement.query(By.directive(GenericTable))
      .componentInstance as GenericTable;
    expect(table.pageSize()).toBe(20);
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelectorAll('tbody tr')).toHaveLength(20);
    table.page.set(1);
    fixture.detectChanges();
    expect(root.querySelectorAll('tbody tr')).toHaveLength(8);
    expect(root.textContent).toContain('Student 27');
  });
});

describe('AuctionBidsTableComponent bid time', () => {
  it('reads a time without offset as UTC, like the rest of the market', () => {
    TestBed.configureTestingModule({
      imports: [AuctionBidsTableComponent],
      providers: [provideSpanishI18n()],
    });
    const fixture = TestBed.createComponent(AuctionBidsTableComponent);
    // The auction closed at 22:59:55 UTC (19:59 in Córdoba): its winning bid cannot read 22:00.
    fixture.componentRef.setInput('bids', [
      {
        bidId: 1,
        studentId: 's-1',
        displayName: 'Ana P.',
        amount: 5,
        placedAt: '2026-11-22T22:00:21.03565',
        status: 'WINNING',
      },
    ]);
    fixture.detectChanges();

    const row = (fixture.nativeElement as HTMLElement).querySelector('tbody tr');
    expect(row?.textContent).toContain('22/11/2026 19:00');
    expect(row?.textContent).not.toContain('22:00');
  });
});

describe('AuctionBidsTableComponent new bids', () => {
  it('marks the rows of the bids that just arrived with the kit tone and a hidden "new bid"', () => {
    TestBed.configureTestingModule({
      imports: [AuctionBidsTableComponent],
      providers: [provideSpanishI18n()],
    });
    const fixture = TestBed.createComponent(AuctionBidsTableComponent);
    fixture.componentRef.setInput('bids', [
      {
        bidId: 2,
        studentId: 's-2',
        displayName: 'Lucía P.',
        amount: 135,
        placedAt: '2026-11-16T14:40:00Z',
        status: 'WINNING',
      },
      {
        bidId: 1,
        studentId: 's-1',
        displayName: 'Juan M.',
        amount: 120,
        placedAt: '2026-11-16T14:31:00Z',
        status: 'ACTIVE',
      },
    ]);
    fixture.componentRef.setInput('newBidIds', new Set(['2']));
    fixture.detectChanges();

    const rows = Array.from((fixture.nativeElement as HTMLElement).querySelectorAll('tbody tr'));
    expect(rows[0].getAttribute('data-row-tone')).toBe('primary');
    expect(rows[0].textContent).toContain('Puja nueva');
    expect(rows[1].getAttribute('data-row-tone')).toBeNull();

    fixture.componentRef.setInput('newBidIds', new Set());
    fixture.detectChanges();
    expect(rows[0].getAttribute('data-row-tone')).toBeNull();
  });
});
