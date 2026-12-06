import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericBadge } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../core/i18n';
import { provideSystemSettingsTesting } from '../../../../core/config/system-settings/system-settings.testing';
import { RegionalFormatService } from '../../../../core/format';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AuctionListItem } from '../../data-access/auction-manage.models';
import { AuctionAction, toAuctionCardView } from '../../data-access/auction-manage-view';
import { AuctionCardComponent } from './auction-card.component';

const AUCTION: AuctionListItem = {
  id: 'a1',
  status: 'OPEN',
  mode: 'VISIBLE',
  lot: { itemType: 'SHIELD', name: 'Escudo del final' },
  endsAt: '2026-10-21T18:00:00',
  inFinalPhase: true,
};

describe('AuctionCardComponent', () => {
  let fixture: ComponentFixture<AuctionCardComponent>;

  // Before the open auction closes, so its countdown is still running.
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date(2026, 9, 19, 18, 0, 0));
  });
  afterEach(() => vi.useRealTimers());

  async function render(auction: Partial<AuctionListItem> = {}): Promise<HTMLElement> {
    await TestBed.configureTestingModule({
      imports: [AuctionCardComponent],
      providers: [provideRouter([]), provideSpanishI18n(), provideSystemSettingsTesting()],
    }).compileComponents();
    fixture = TestBed.createComponent(AuctionCardComponent);
    fixture.componentRef.setInput(
      'auction',
      toAuctionCardView(TestBed.inject(I18nPort), TestBed.inject(RegionalFormatService), {
        ...AUCTION,
        ...auction,
      }),
    );
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  it('renders lot description when present', async () => {
    const root = await render({
      lot: {
        itemType: 'SHIELD',
        name: 'Escudo del final',
        description: 'Absorbe fallos en el examen final',
      },
    });
    expect(root.querySelector('.lot-desc')?.textContent).toBe('Absorbe fallos en el examen final');
  });

  it('draws compact chips, like the other market cards', async () => {
    await render();

    const sizes = fixture.debugElement
      .queryAll(By.directive(GenericBadge))
      .map(badge => (badge.componentInstance as GenericBadge).size());
    expect(sizes).toEqual(['sm', 'sm', 'sm']);
  });

  it('reports its actions from the card', async () => {
    const root = await render();
    const actions: AuctionAction[] = [];
    fixture.componentInstance.action.subscribe(action => actions.push(action));

    Array.from(root.querySelectorAll<HTMLButtonElement>('.card-actions button'))
      .find(button => button.textContent?.trim() === 'Cancelar subasta')
      ?.click();

    expect(actions).toEqual(['cancel']);
  });

  it('dims the lot of an ended auction and keeps a live one in colour', async () => {
    const root = await render({ status: 'CLOSED' });
    expect(root.querySelector('.auction-card')?.classList).toContain('is-inactive');

    fixture.componentRef.setInput(
      'auction',
      toAuctionCardView(TestBed.inject(I18nPort), TestBed.inject(RegionalFormatService), AUCTION),
    );
    fixture.detectChanges();
    expect(root.querySelector('.auction-card')?.classList).not.toContain('is-inactive');
  });

  it('renders the rules figure with base amount formatted with coin icon and increment chip', async () => {
    const root = await render({ baseAmount: 250, minIncrement: 25 });
    const figures = root.querySelectorAll('.figures .figure');
    expect(figures.length).toBe(2);

    const rulesFigure = figures[1];
    expect(rulesFigure.querySelector('dt')?.textContent?.trim()).toBe('Reglas');
    expect(rulesFigure.querySelector('.rules-value .tpi-num')?.textContent?.trim()).toBe('250');
    expect(rulesFigure.querySelector('.rules-value generic-item-icon')).not.toBeNull();
    expect(rulesFigure.querySelector('.rules-increment')?.textContent?.trim()).toBe('+25 por puja');
  });

  it('renders muted text when auction has no base amount and omits increment when not applicable', async () => {
    const root = await render({ baseAmount: null, mode: 'BLIND' });
    const figures = root.querySelectorAll('.figures .figure');
    const rulesFigure = figures[1];

    expect(rulesFigure.querySelector('.muted')?.textContent?.trim()).toBe('Sin base');
    expect(rulesFigure.querySelector('.rules-increment')).toBeNull();
  });

  it('adds the re-bid after withdrawal rule to the rules figure of a blind auction', async () => {
    const root = await render({ mode: 'BLIND', allowRebidAfterWithdrawal: true });
    const rulesFigure = root.querySelectorAll('.figures .figure')[1];

    expect(rulesFigure.querySelector('.rules-rebid')?.textContent?.trim()).toBe(
      'Se puede volver a ofertar tras retirar',
    );
  });

  it('leaves the re-bid rule out of a visible auction', async () => {
    const root = await render({ mode: 'VISIBLE', allowRebidAfterWithdrawal: true });

    expect(root.querySelector('.rules-rebid')).toBeNull();
  });

  it('tints its best bid and its status only for changes of its own auction', async () => {
    const root = await render();
    fixture.componentRef.setInput('flash', new Set(['other:bid', 'a1:status']));
    fixture.detectChanges();

    expect(root.querySelector('.badges')?.getAttribute('data-flash')).toBe('true');
    expect(root.querySelector('.figure')?.getAttribute('data-flash')).toBeNull();

    fixture.componentRef.setInput('flash', new Set(['a1:bid']));
    fixture.detectChanges();
    expect(root.querySelector('.figure')?.getAttribute('data-flash')).toBe('true');
    expect(root.querySelector('.badges')?.getAttribute('data-flash')).toBeNull();
  });
});
