import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';

import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';

import { GenericBadge } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../core/i18n';
import { DEFAULT_SYSTEM_SETTINGS } from '../../../../core/config/system-settings/system-settings.models';
import { provideSystemSettingsTesting } from '../../../../core/config/system-settings/system-settings.testing';
import { RegionalFormatService } from '../../../../core/format';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { AuctionListItem } from '../../data-access/auction-manage.models';
import { ItemIcon3dComponent } from '../item-icon-3d/item-icon-3d.component';
import { AuctionAction, toAuctionCardView } from '../../data-access/auction-manage-view';
import { AuctionRowComponent } from './auction-row.component';

/**
 * `dd/MM/yyyy HH:mm` a person reads for a tpi-market UTC date-time: in the zone the app writes
 * dates in (SYS-02), not in the one of the machine that runs the spec.
 */
function localText(utc: string): string {
  const parts = new Intl.DateTimeFormat('es-AR', {
    timeZone: DEFAULT_SYSTEM_SETTINGS.timeZone,
    day: '2-digit',
    month: '2-digit',
    year: 'numeric',
    hour: '2-digit',
    minute: '2-digit',
    hourCycle: 'h23',
  }).formatToParts(new Date(`${utc}Z`));
  const part = (type: string): string => parts.find(entry => entry.type === type)?.value ?? '';
  return `${part('day')}/${part('month')}/${part('year')} ${part('hour')}:${part('minute')}`;
}

const AUCTION: AuctionListItem = {
  id: 'a1',
  status: 'OPEN',
  mode: 'VISIBLE',
  version: 4,
  lot: {
    templateId: 'shield',
    itemType: 'SHIELD',
    name: 'Escudo del final',
    configuration: { charges: 2, applicableChallenges: 'THEORETICAL_ONLY', usableInExams: true },
  },
  baseAmount: 120,
  minIncrement: 10,
  endsAt: '2026-10-21T18:00:00',
  bestBid: 1260,
  inFinalPhase: false,
};

describe('AuctionRowComponent', () => {
  let fixture: ComponentFixture<AuctionRowComponent>;

  // Two days before the open auction closes (tpi-market sends UTC), so its countdown still runs.
  beforeEach(() => {
    vi.useFakeTimers({ toFake: ['Date'] });
    vi.setSystemTime(new Date(Date.UTC(2026, 9, 19, 18, 0, 0)));
  });
  afterEach(() => vi.useRealTimers());

  async function render(auction: Partial<AuctionListItem> = {}): Promise<HTMLElement> {
    await TestBed.configureTestingModule({
      imports: [AuctionRowComponent],
      providers: [provideRouter([]), provideSpanishI18n(), provideSystemSettingsTesting()],
    }).compileComponents();
    const view = toAuctionCardView(
      TestBed.inject(I18nPort),
      TestBed.inject(RegionalFormatService),
      { ...AUCTION, ...auction },
    );
    fixture = TestBed.createComponent(AuctionRowComponent);
    fixture.componentRef.setInput('auction', view);
    fixture.componentRef.setInput('detailLink', ['/marketplace/manage/C1/auctions', view.id]);
    fixture.detectChanges();
    return fixture.nativeElement as HTMLElement;
  }

  function squash(text: string | null | undefined): string {
    return (text ?? '').replace(/\s+/g, ' ').trim();
  }

  function badges(): { text: string; appearance: string; size: string }[] {
    return fixture.debugElement.queryAll(By.directive(GenericBadge)).map(badge => {
      const chip = badge.componentInstance as GenericBadge;
      return {
        text: squash((badge.nativeElement as HTMLElement).textContent),
        appearance: chip.appearance(),
        size: chip.size(),
      };
    });
  }

  it('shows the state as the only solid chip, the bidding mode and the final phase, all compact', async () => {
    await render({ inFinalPhase: true });

    expect(badges()).toEqual([
      { text: 'En curso', appearance: 'solid', size: 'sm' },
      { text: 'Puja visible', appearance: 'outline', size: 'sm' },
      { text: 'Fase final ciega', appearance: 'soft', size: 'sm' },
    ]);
  });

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

  it('names the lot on one line, shows it whole on hover and links its detail', async () => {
    const root = await render();

    const heading = root.querySelector('h2');
    expect(squash(heading?.textContent)).toBe('Escudo del final');
    expect(heading?.getAttribute('title')).toBe('Escudo del final');
    expect(heading?.querySelector('a')?.getAttribute('href')).toBe(
      '/marketplace/manage/C1/auctions/a1',
    );
    expect(squash(root.querySelector('.lot-meta')?.textContent)).toBe(
      'Escudo · Cargas: 2 · Solo teóricos · También se permite en exámenes',
    );
    expect(root.querySelector('.art app-item-icon-3d')).not.toBeNull();
  });

  it('draws the icon frozen in the lot, turning like its card', async () => {
    await render({ lot: { ...AUCTION.lot, iconShape: 4, iconVariant: 'amber' } });

    const icon = fixture.debugElement.query(By.css('.art app-item-icon-3d'))
      .componentInstance as ItemIcon3dComponent;
    expect(icon.tier()).toBe(4);
    expect(icon.variant()).toBe('amber');
    expect(icon.animated()).toBe(true);
  });

  it('shows the best bid, the base and raise, and the countdown of an open auction', async () => {
    const root = await render();

    expect(squash(root.querySelector('.bid')?.textContent)).toBe('Mejor oferta 1.260');
    expect(squash(root.querySelector('.rules')?.textContent)).toBe('Base: 120 · +10 por puja');
    expect(squash(root.querySelector('.when generic-countdown-timer')?.textContent)).toBe(
      '2 d 0 h',
    );
  });

  it('keeps the bid of a blind auction hidden behind a lock', async () => {
    const root = await render({ mode: 'BLIND', minIncrement: undefined });

    expect(squash(root.querySelector('.bid')?.textContent)).toBe(
      'Mejor oferta Oculta hasta el cierre',
    );
    expect(root.querySelector('.bid generic-icon[name="lock"]')).not.toBeNull();
    expect(badges()[1]?.text).toBe('Puja ciega');
  });

  it('adds the re-bid after withdrawal rule to the rules of a blind auction', async () => {
    const root = await render({
      mode: 'BLIND',
      minIncrement: undefined,
      allowRebidAfterWithdrawal: true,
    });

    expect(squash(root.querySelector('.rules')?.textContent)).toBe(
      'Base: 120 · Se puede volver a ofertar tras retirar',
    );
  });

  it.each([
    [
      'SCHEDULED',
      { scheduledStartAt: '2026-10-28T09:00:00' },
      `Abre el ${localText('2026-10-28T09:00:00')}`,
    ],
    ['DRAFT', {}, 'Sin programar'],
    ['CANCELLED', {}, 'Cancelada'],
    ['CLOSED', { endsAt: '2026-10-18T18:00:00' }, `Cerró el ${localText('2026-10-18T18:00:00')}`],
    // Closed while its planned end is still ahead: tpi-market sends no real closing moment.
    ['CLOSED', {}, 'Cerrada antes de tiempo'],
  ] as const)('says when a %s auction opens or ended', async (status, extra, when) => {
    const root = await render({ status, ...extra });

    expect(squash(root.querySelector('.when')?.textContent)).toBe(when);
    expect(root.querySelector('generic-countdown-timer')).toBeNull();
  });

  it('names its actions after the lot and reports them from the row', async () => {
    const root = await render();
    const actions: AuctionAction[] = [];
    fixture.componentInstance.action.subscribe(action => actions.push(action));

    const cancel = root.querySelector<HTMLElement>(
      '.actions button[aria-label="Cancelar subasta: Escudo del final"]',
    );
    expect(root.querySelector('.actions a')?.getAttribute('aria-label')).toBe(
      'Ver detalle: Escudo del final',
    );
    cancel?.click();

    expect(actions).toEqual(['cancel']);
  });

  it('dims the art of an ended auction and keeps a live one in colour', async () => {
    const ended = await render({ status: 'CLOSED' });
    expect(ended.querySelector('article')?.classList).toContain('is-inactive');

    fixture.componentRef.setInput(
      'auction',
      toAuctionCardView(TestBed.inject(I18nPort), TestBed.inject(RegionalFormatService), AUCTION),
    );
    fixture.detectChanges();
    expect(ended.querySelector('article')?.classList).not.toContain('is-inactive');
  });

  it('tints its best bid and its status only for changes of its own auction', async () => {
    const root = await render();
    fixture.componentRef.setInput('flash', new Set(['a1:bid', 'a1:status', 'other:bid']));
    fixture.detectChanges();

    expect(root.querySelector('.bid')?.getAttribute('data-flash')).toBe('true');
    expect(root.querySelector('.meta')?.getAttribute('data-flash')).toBe('true');
  });
});
