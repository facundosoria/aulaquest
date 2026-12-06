import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import {
  ChestRarity,
  ChestStudentPrize,
  ChestStudentView,
  OrderChestReward,
} from '../../data-access/chest.models';
import { PAGE_SIZE } from '../../../../core/pagination';
import { ChestsViewComponent } from './chests-view.component';

function prize(prizeId: number, rarity: ChestRarity, name: string): ChestStudentPrize {
  return { prizeId, rewardKind: 'ITEM', rarity, probability: 10, itemType: 'SHIELD', name };
}

const CHEST: ChestStudentView = {
  chestId: 10,
  courseId: 'course-1',
  name: 'Cofre Novato',
  description: 'Un cofre para empezar',
  coinPrice: 100,
  showProbabilities: true,
  purchaseLimit: { maxPerStudent: 3, period: 'WEEK', remainingInPeriod: 2 },
  prizes: [
    prize(1, 'COMMON', 'Escudo comun'),
    prize(2, 'LEGENDARY', 'Escudo legendario'),
    prize(3, 'RARE', 'Escudo raro'),
  ],
};

const OTHER: ChestStudentView = { ...CHEST, chestId: 20, name: 'Cofre Epico' };

const WON: OrderChestReward = {
  rewardId: 501,
  chestId: 10,
  chestName: 'Cofre Novato',
  rewardName: 'Escudo raro',
  rarity: 'RARE',
  itemType: 'SHIELD',
  itemValue: 1,
};

describe('ChestsViewComponent', () => {
  let fixture: ComponentFixture<ChestsViewComponent>;
  let root: HTMLElement;

  function render(inputs: Record<string, unknown> = {}): void {
    fixture = TestBed.createComponent(ChestsViewComponent);
    fixture.componentRef.setInput('chests', [CHEST, OTHER]);
    fixture.componentRef.setInput('balance', 300);
    for (const [name, value] of Object.entries(inputs)) {
      fixture.componentRef.setInput(name, value);
    }
    fixture.detectChanges();
    root = fixture.nativeElement as HTMLElement;
  }

  function texts(selector: string): string[] {
    return Array.from(root.querySelectorAll(selector)).map(el => el.textContent?.trim() ?? '');
  }

  function buttonWith(label: string): HTMLButtonElement | undefined {
    return Array.from(root.querySelectorAll<HTMLButtonElement>('button')).find(button =>
      button.textContent?.includes(label),
    );
  }

  beforeEach(() =>
    TestBed.configureTestingModule({
      imports: [ChestsViewComponent],
      providers: [provideSpanishI18n()],
    }).compileComponents(),
  );

  it('keeps the same free-tinted artwork in the won banner', () => {
    render({
      selected: CHEST,
      canOpen: true,
      wonPrize: { ...WON, iconShape: 2, iconVariant: '#e03131' },
    });
    expect(root.querySelector('.won-banner rect[fill="#e03131"]')).not.toBeNull();
  });

  describe('picker', () => {
    it('shows a card per chest and no open view', () => {
      render();

      expect(root.querySelectorAll('app-chest-card').length).toBe(2);
      expect(root.querySelector('.open-view')).toBeNull();
    });

    it('emits the chest when its card is picked', () => {
      render();
      const picked = vi.fn();
      fixture.componentInstance.chestSelected.subscribe(picked);

      root.querySelector<HTMLButtonElement>('app-chest-card button')!.click();

      expect(picked).toHaveBeenCalledTimes(1);
      expect(picked).toHaveBeenCalledWith(CHEST);
    });

    it('emits when the card body is clicked, not only its button', () => {
      render();
      const picked = vi.fn();
      fixture.componentInstance.chestSelected.subscribe(picked);

      root.querySelector<HTMLElement>('app-chest-card .chest-name')!.click();

      expect(picked).toHaveBeenCalledWith(CHEST);
    });

    it('blocks picking a chest when the balance is below its price (A24)', () => {
      render({ balance: 0 });
      const picked = vi.fn();
      fixture.componentInstance.chestSelected.subscribe(picked);

      const button = root.querySelector<HTMLButtonElement>('app-chest-card button')!;
      expect(button.disabled).toBe(true);
      expect(button.textContent?.trim()).toBe('Saldo insuficiente');

      root.querySelector<HTMLElement>('app-chest-card .chest-name')!.click();
      expect(picked).not.toHaveBeenCalled();
    });
  });

  describe('open view', () => {
    it('shows the chest, its description and the balance', () => {
      render({ selected: CHEST });

      expect(root.querySelector('.picker-view')).toBeNull();
      expect(root.querySelector('.open-title')?.textContent).toContain('Cofre Novato');
      expect(root.querySelector('.open-desc')?.textContent).toContain('Un cofre para empezar');
      expect(root.querySelector('.balance-line')?.textContent).toContain('300');
      expect(root.querySelector('app-chest-roulette')).toBeTruthy();
    });

    it('frames the open panel and the prizes panel with the kit card and studs', () => {
      render({ selected: CHEST });

      for (const selector of ['.open-panel', '.prizes-panel']) {
        const panel = root.querySelector(selector)!;
        expect(panel.classList.contains('tpi-card')).toBe(true);
        expect(panel.classList.contains('tpi-studs')).toBe(true);
      }
    });

    it('lists the prizes with the rarest first', () => {
      render({ selected: CHEST });

      expect(texts('app-chest-prize-card .prize-name')).toEqual([
        'Escudo legendario',
        'Escudo raro',
        'Escudo comun',
      ]);
    });

    it('pages the prizes and goes back to the first page for another chest', () => {
      const many = Array.from({ length: PAGE_SIZE.list + 2 }, (_, i) =>
        prize(i + 1, 'COMMON', `Premio ${i + 1}`),
      );
      render({ selected: { ...CHEST, prizes: many } });
      expect(root.querySelectorAll('app-chest-prize-card').length).toBe(PAGE_SIZE.list);

      root.querySelector<HTMLButtonElement>('button[aria-label="Página siguiente"]')!.click();
      fixture.detectChanges();
      expect(root.querySelectorAll('app-chest-prize-card').length).toBe(2);

      fixture.componentRef.setInput('selected', { ...CHEST, chestId: 99, prizes: many });
      fixture.detectChanges();
      expect(root.querySelectorAll('app-chest-prize-card').length).toBe(PAGE_SIZE.list);
    });

    it('shows more prizes per page, from the first page, when the student picks a size', () => {
      const many = Array.from({ length: PAGE_SIZE.list * 2 + 2 }, (_, i) =>
        prize(i + 1, 'COMMON', `Premio ${i + 1}`),
      );
      render({ selected: { ...CHEST, prizes: many } });
      root.querySelector<HTMLButtonElement>('button[aria-label="Página siguiente"]')!.click();
      fixture.detectChanges();

      (
        fixture.componentInstance as unknown as { setPrizesPerPage(size: number): void }
      ).setPrizesPerPage(PAGE_SIZE.list * 2);
      fixture.detectChanges();

      expect(root.querySelectorAll('app-chest-prize-card').length).toBe(PAGE_SIZE.list * 2);
      expect(root.querySelector('app-chest-prize-card .prize-name')?.textContent).toContain(
        'Premio 1',
      );
    });

    it('accepts a typed prizes-per-page size like 35 and keeps it on 0, 101 or 2.5', () => {
      render({ selected: CHEST });
      const view = fixture.componentInstance as unknown as {
        setPrizesPerPage(size: number): void;
        prizesPerPage(): number;
      };

      view.setPrizesPerPage(35);
      expect(view.prizesPerPage()).toBe(35);

      for (const bad of [0, 101, 2.5]) view.setPrizesPerPage(bad);
      expect(view.prizesPerPage()).toBe(35);
    });

    it('emits opened with the chest when the student can open it', () => {
      render({ selected: CHEST, canOpen: true });
      const opened = vi.fn();
      fixture.componentInstance.opened.subscribe(opened);

      buttonWith('Abrir por 100')!.click();

      expect(opened).toHaveBeenCalledWith(CHEST);
    });

    it('prices a 1-coin chest in the singular', () => {
      render({ selected: { ...CHEST, coinPrice: 1 }, canOpen: true });

      expect(buttonWith('Abrir por 1 moneda')?.textContent?.trim()).toBe('Abrir por 1 moneda');
    });

    it('disables the open button while the page says it cannot be opened', () => {
      render({ selected: CHEST, canOpen: false });

      expect(buttonWith('Abrir por 100')!.disabled).toBe(true);
    });

    it('warns when the balance does not cover the price', () => {
      render({ selected: CHEST, balance: 40, canOpen: false });

      expect(root.querySelector('.error-text')?.textContent).toContain('precio: 100');
    });

    it('warns when the purchase limit is reached', () => {
      const exhausted = {
        ...CHEST,
        purchaseLimit: { maxPerStudent: 3, period: 'WEEK', remainingInPeriod: 0 },
      };
      render({ selected: exhausted });

      expect(root.querySelector('.error-text')?.textContent).toContain('límite de compras');
    });

    it('leaves the way back to the page header, with no back button of its own on top', () => {
      render({ selected: CHEST });

      expect(root.querySelector('.open-head')).toBeNull();
      expect(buttonWith('Volver a los cofres')).toBeFalsy();
    });

    it('emits closed from the way back offered after a prize', () => {
      render({ selected: CHEST, canOpen: true, wonPrize: WON });
      const closed = vi.fn();
      fixture.componentInstance.closed.subscribe(closed);

      buttonWith('Volver a los cofres')!.click();

      expect(closed).toHaveBeenCalledTimes(1);
    });

    it('offers another opening and a way back once a prize is won', () => {
      render({ selected: CHEST, canOpen: true, wonPrize: WON });

      expect(root.querySelector('.won-banner')?.textContent).toContain('Escudo raro');
      expect(buttonWith('Abrir otro por 100')).toBeTruthy();
      expect(root.querySelector('.buttons-row')?.textContent).toContain('Volver a los cofres');
    });

    it('says a drawn life was not credited', () => {
      render({
        selected: CHEST,
        wonPrize: { ...WON, itemType: 'LIFE', rewardName: 'Vidilla' },
        lifeNotCredited: true,
      });

      expect(root.querySelector('.won-text')?.textContent).toContain('máximo de vidas');
    });

    it('notes that coins arrive later, and when they are late', () => {
      const coins: OrderChestReward = {
        ...WON,
        rewardKind: 'COINS',
        coinAmount: 150,
        itemType: undefined,
        rewardName: '150 monedas',
      };
      render({ selected: CHEST, wonPrize: coins });
      expect(root.querySelector('.won-note')?.textContent).toContain('unos segundos');

      fixture.componentRef.setInput('coinsCreditLate', true);
      fixture.detectChanges();
      expect(root.querySelector('.won-note')?.textContent).toContain('todavía no se acreditaron');
    });

    it('notes that XP reaches the progress later, with no balance notice (DEC-033)', () => {
      const xp: OrderChestReward = {
        ...WON,
        rewardKind: 'XP',
        xpAmount: 1500,
        itemType: undefined,
        itemValue: undefined,
        rewardName: '1.500 XP',
      };
      render({ selected: CHEST, wonPrize: xp });

      expect(root.querySelector('.won-text')?.textContent).toContain('1.500 XP');
      expect(root.querySelector('.won-note')?.textContent).toContain(
        'El XP se suma a tu progreso en unos segundos.',
      );
    });

    it('offers to retry the prize of a confirmed order', () => {
      render({ selected: CHEST, confirmedPending: true });
      const retried = vi.fn();
      fixture.componentInstance.prizeRetried.subscribe(retried);

      expect(root.querySelector('.won-banner-pending')).toBeTruthy();
      buttonWith('Reintentar')!.click();

      expect(retried).toHaveBeenCalledTimes(1);
    });
  });

  describe('live region', () => {
    it('announces what the page says, politely', () => {
      render({ selected: CHEST, announcement: 'Sorteando recompensa...' });

      const region = root.querySelector('.sr-only[role="status"]')!;
      expect(region.getAttribute('aria-live')).toBe('polite');
      expect(region.textContent).toContain('Sorteando recompensa...');

      fixture.componentRef.setInput('announcement', 'Obtuviste un escudo');
      fixture.detectChanges();
      expect(region.textContent).toContain('Obtuviste un escudo');
    });

    it('is there in the picker too', () => {
      render();

      expect(root.querySelector('.sr-only[role="status"][aria-live="polite"]')).toBeTruthy();
    });
  });
});
