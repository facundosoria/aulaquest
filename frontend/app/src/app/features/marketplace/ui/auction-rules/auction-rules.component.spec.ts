import { ComponentFixture, TestBed } from '@angular/core/testing';
import { expect } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { textOf } from '../../../../testing/dom.testing';
import { StudentAuctionItem } from '../../data-access/course-auctions-student.models';
import { AuctionRulesComponent } from './auction-rules.component';

const BLIND: StudentAuctionItem = {
  id: 'auc-1',
  status: 'OPEN',
  mode: 'BLIND',
  baseAmount: 20,
  endsAt: '2026-11-20T12:00:00',
};

describe('AuctionRulesComponent', () => {
  let fixture: ComponentFixture<AuctionRulesComponent>;

  async function render(auction: StudentAuctionItem): Promise<string> {
    fixture.componentRef.setInput('auction', auction);
    fixture.detectChanges();
    await fixture.whenStable();
    return textOf(fixture);
  }

  beforeEach(async () => {
    await TestBed.configureTestingModule({
      imports: [AuctionRulesComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents();
    fixture = TestBed.createComponent(AuctionRulesComponent);
  });

  afterEach(() => TestBed.resetTestingModule());

  it('says a blind auction lets the student bid again after withdrawing', async () => {
    const text = await render({ ...BLIND, allowRebidAfterWithdrawal: true });
    expect(text).toContain('Retiro de la oferta');
    expect(text).toContain('Podés volver a ofertar');
    expect(text).not.toContain('No podés volver a ofertar');
  });

  it('says a blind auction withdrawal is final when the flag is off or absent', async () => {
    const off = await render({ ...BLIND, allowRebidAfterWithdrawal: false });
    expect(off).toContain('Retiro de la oferta');
    expect(off).toContain('No podés volver a ofertar');

    const absent = await render(BLIND);
    expect(absent).toContain('No podés volver a ofertar');
  });

  it('shows no withdrawal row for a visible auction', async () => {
    const text = await render({
      ...BLIND,
      mode: 'VISIBLE',
      minIncrement: 5,
      allowRebidAfterWithdrawal: true,
    });
    expect(text).not.toContain('Retiro de la oferta');
    expect(text).not.toContain('Podés volver a ofertar');
  });

  it('shows "Sin base" when baseAmount is null or omitted (R19)', async () => {
    const text = await render({ ...BLIND, baseAmount: null });
    expect(text).toContain('Sin base');
    expect(text).not.toContain('0 monedas');
  });
});
