import { ComponentFixture, TestBed } from '@angular/core/testing';
import { it, vi } from 'vitest';

import { provideSpanishI18n } from '../../../../../core/i18n/i18n-testing';
import { ArcadeFinishSignComponent, COIN_COUNT_MS } from './arcade-finish-sign.component';

describe('ArcadeFinishSignComponent', () => {
  let fixture: ComponentFixture<ArcadeFinishSignComponent>;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideSpanishI18n()] });
    fixture = TestBed.createComponent(ArcadeFinishSignComponent);
    fixture.componentRef.setInput('score', 2);
    fixture.componentRef.setInput('total', 3);
  });

  it.each([false, true])('renders the score and detail action with desert=%s', desert => {
    fixture.componentRef.setInput('themedActions', desert);
    const detail = vi.fn();
    fixture.componentInstance.detail.subscribe(detail);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.finish-score')?.textContent).toContain('2 de 3 correctas');
    expect(host.querySelector('.finish-grade')).toBeNull();

    fixture.componentRef.setInput('grade', '80,00');
    fixture.detectChanges();
    expect(host.querySelector('.finish-grade')?.textContent).toContain('80,00');

    host.querySelector<HTMLButtonElement>('.finish-detail')!.click();
    expect(detail).toHaveBeenCalledTimes(1);
  });

  it('says what is left for the professor, and no score when nothing was graded yet', () => {
    fixture.componentRef.setInput('awaitingReview', true);
    fixture.componentRef.setInput('pendingCount', 2);
    fixture.detectChanges();

    const host = fixture.nativeElement as HTMLElement;
    expect(host.querySelector('.finish-title')?.textContent).toContain('¡Cuestionario entregado!');
    expect(host.querySelector('.finish-review')?.textContent).toContain(
      'Faltan corregir 2 respuestas abiertas',
    );

    fixture.componentRef.setInput('total', 0);
    fixture.detectChanges();
    expect(host.querySelector('.finish-score')).toBeNull();
  });

  it('still says the professor has to grade when the withheld result gives no count', () => {
    fixture.componentRef.setInput('awaitingReview', true);
    fixture.componentRef.setInput('pendingCount', 0);
    fixture.detectChanges();

    const review = (fixture.nativeElement as HTMLElement).querySelector('.finish-review');
    expect(review?.textContent).toContain('Falta que el profesor corrija tus respuestas abiertas.');
    expect(review?.textContent).not.toMatch(/\d/);
  });

  it.each([false, true])(
    'puts the secondary way out before the main detail action (desert=%s)',
    desert => {
      fixture.componentRef.setInput('themedActions', desert);
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      const buttons = Array.from(host.querySelectorAll('.finish-actions button'));

      expect(buttons.map(button => button.className.includes('finish-back'))).toEqual([
        true,
        false,
        false,
      ]);
      expect(buttons[1].classList.contains('finish-summary')).toBe(true);
      expect(buttons[2].classList.contains('finish-detail')).toBe(true);
    },
  );

  it.each([false, true])('offers the summary of the attempt (desert=%s)', desert => {
    fixture.componentRef.setInput('themedActions', desert);
    const summary = vi.fn();
    fixture.componentInstance.summary.subscribe(summary);
    fixture.detectChanges();

    const button = (fixture.nativeElement as HTMLElement).querySelector<HTMLButtonElement>(
      '.finish-summary',
    )!;
    expect(button.textContent).toContain('Ver resumen');
    button.click();
    expect(summary).toHaveBeenCalledTimes(1);
  });

  it.each([false, true])(
    'always offers the way out, the course when it is known, else the home, with desert=%s',
    desert => {
      fixture.componentRef.setInput('themedActions', desert);
      const back = vi.fn();
      fixture.componentInstance.back.subscribe(back);
      fixture.detectChanges();
      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('.finish-back')?.textContent).toContain('Ir al inicio');

      fixture.componentRef.setInput('hasCourse', true);
      fixture.detectChanges();
      expect(host.querySelector('.finish-back')?.textContent).toContain('Volver al curso');
      host.querySelector<HTMLButtonElement>('.finish-back')!.click();

      expect(back).toHaveBeenCalledTimes(1);
    },
  );

  it.each([false, true])(
    'shows the grade, the score and the detail action only when the correction is visible (desert=%s)',
    desert => {
      fixture.componentRef.setInput('themedActions', desert);
      fixture.componentRef.setInput('grade', '80,00');
      const detail = vi.fn();
      fixture.componentInstance.detail.subscribe(detail);
      fixture.componentRef.setInput('correctionVisible', false);
      fixture.detectChanges();

      const host = fixture.nativeElement as HTMLElement;
      expect(host.querySelector('.finish-score')).toBeNull();
      expect(host.querySelector('.finish-detail')).toBeNull();
      expect(host.querySelector('.finish-grade')).toBeNull();
      expect(host.querySelector('.finish-back')).not.toBeNull();

      fixture.componentRef.setInput('correctionVisible', true);
      fixture.detectChanges();
      expect(host.querySelector('.finish-grade')?.textContent).toContain('80,00');
      expect(host.querySelector('.finish-score')?.textContent).toContain('2 de 3 correctas');
      host.querySelector<HTMLButtonElement>('.finish-detail')!.click();
      expect(detail).toHaveBeenCalledTimes(1);
    },
  );

  describe('rewards', () => {
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;

    it('says the coins are being calculated while Accounting answers', () => {
      fixture.componentRef.setInput('reward', { kind: 'settling' });
      fixture.detectChanges();

      expect(host().querySelector('.finish-reward')?.textContent).toContain(
        'Calculando tus monedas',
      );
    });

    it('counts the coins up to the prize and then shows them, with the coin icon', () => {
      vi.useFakeTimers();
      try {
        fixture.componentRef.setInput('reward', {
          kind: 'settled',
          coins: 50,
          lives: 0,
          adjusted: false,
          passed: true,
        });
        fixture.detectChanges();
        TestBed.tick();
        vi.advanceTimersByTime(COIN_COUNT_MS + 200);
        fixture.detectChanges();

        const chip = host().querySelector('.reward-chip');
        expect(chip?.querySelector('strong')?.textContent?.trim()).toBe('+50');
        expect(chip?.querySelector('generic-icon')).not.toBeNull();
        expect(host().querySelector('.finish-reward')?.textContent).toContain('Recompensas');
      } finally {
        vi.useRealTimers();
      }
    });

    it('shows no coins to a failed or unknown verdict, even with coins in the account', () => {
      fixture.componentRef.setInput('reward', {
        kind: 'settled',
        coins: 50,
        lives: 0,
        adjusted: false,
        passed: false,
      });
      fixture.detectChanges();

      expect(host().querySelector('.reward-chip')).toBeNull();
      expect(host().querySelector('.finish-reward')).toBeNull();
    });

    it('keeps the rewards with the correction hidden: no grade, no score, the coins, the XP and the items', () => {
      fixture.componentRef.setInput('grade', '80,00');
      fixture.componentRef.setInput('correctionVisible', false);
      fixture.componentRef.setInput('reward', {
        kind: 'settled',
        coins: 50,
        xp: 10,
        lives: 0,
        adjusted: false,
        passed: true,
      });
      fixture.detectChanges();

      expect(host().querySelector('.finish-title')?.textContent).toContain(
        '¡Cuestionario completado!',
      );
      expect(host().querySelector('.finish-grade')).toBeNull();
      expect(host().querySelector('.finish-score')).toBeNull();
      expect(host().querySelector('.finish-reward')).not.toBeNull();
      expect(host().querySelectorAll('.reward-chip').length).toBe(2);
      expect(host().querySelector('.finish-items')).not.toBeNull();
    });

    it('keeps the life lost by a failed attempt without a coins chip', () => {
      fixture.componentRef.setInput('reward', {
        kind: 'settled',
        coins: 0,
        lives: -1,
        adjusted: false,
        passed: false,
      });
      fixture.detectChanges();

      const chips = host().querySelectorAll('.reward-chip');
      expect(chips.length).toBe(1);
      expect(chips[0]?.querySelector('generic-icon')).not.toBeNull();
      expect(chips[0]?.querySelector('strong')?.textContent?.trim()).toBe('-1');
    });

    it('shows nothing about rewards when there are none to tell', () => {
      fixture.componentRef.setInput('reward', { kind: 'nothing' });
      fixture.detectChanges();

      expect(host().querySelector('.finish-reward')).toBeNull();
    });

    it('shows the XP the attempt gave, beside the coins', () => {
      fixture.componentRef.setInput('reward', {
        kind: 'settled',
        coins: 0,
        lives: 0,
        xp: 100,
        adjusted: false,
        passed: true,
      });
      fixture.detectChanges();

      const chips = host().querySelectorAll('.reward-chip');
      expect(chips.length).toBe(1);
      expect(chips[0]?.querySelector('strong')?.textContent?.trim()).toBe('+100');
      expect(chips[0]?.textContent).toContain('XP');
    });

    it('shows unreadable coins and not-verifiable lives instead of 0 when they are UNKNOWN', () => {
      fixture.componentRef.setInput('reward', {
        kind: 'settled',
        coins: null,
        lives: null,
        coinsStatus: 'UNKNOWN',
        livesStatus: 'UNKNOWN',
        adjusted: false,
        passed: true,
      });
      fixture.detectChanges();

      const chips = Array.from(host().querySelectorAll('.reward-chip'));
      expect(chips.length).toBe(2);
      expect(chips[0]?.textContent).toContain('No pudimos leer tus monedas de este intento.');
      expect(chips[0]?.textContent).not.toContain('No verificable.');
      expect(chips[1]?.textContent).toContain('No verificable.');
      expect(chips[1]?.textContent).toContain('vidas');
    });

    it('shows not-confirmed wording when passed coins are null without a status', () => {
      fixture.componentRef.setInput('reward', {
        kind: 'settled',
        coins: null,
        lives: 0,
        adjusted: false,
        passed: true,
      });
      fixture.detectChanges();

      const chips = Array.from(host().querySelectorAll('.reward-chip'));
      expect(chips.length).toBe(1);
      expect(chips[0]?.textContent).toContain('Todavía sin confirmar.');
      expect(chips[0]?.textContent).toContain('monedas');
    });
  });

  describe('items', () => {
    const host = (): HTMLElement => fixture.nativeElement as HTMLElement;
    const shield = {
      id: 'i1',
      effect: 'ABSORB_FAILURE',
      name: 'Escudo',
      art: { kind: 'shield', tier: 1 },
      remainingUses: 0,
      maxCharges: 1,
    };

    it('says the items are unknown while the summary could not be read', () => {
      fixture.componentRef.setInput('reward', { kind: 'nothing' });
      fixture.detectChanges();

      expect(host().querySelector('.finish-items')?.textContent).toContain(
        'No pudimos leer los ítems usados',
      );
    });

    it('says the student entered without items, with no list title, when Motor lists none', () => {
      fixture.componentRef.setInput('items', { consumed: [], pending: false });
      fixture.detectChanges();

      const finishItems = host().querySelector('.finish-items')?.textContent ?? '';
      expect(finishItems).toContain('Entraste sin ítems en este intento.');
      expect(finishItems).not.toContain('Ítems consumidos');
      expect(finishItems).not.toContain('No pudimos leer');
    });

    it('says the items are not verifiable, not unavailable, when the settlement cannot tell them', () => {
      fixture.componentRef.setInput('reward', { kind: 'nothing', itemsStatus: 'UNKNOWN' });
      fixture.componentRef.setInput('items', null);
      fixture.detectChanges();

      const finishItems = host().querySelector('.finish-items')?.textContent ?? '';
      expect(finishItems).toContain('No verificable.');
      expect(finishItems).not.toContain('No pudimos leer');
    });

    it('keeps the list title while the items load', () => {
      fixture.componentRef.setInput('itemsLoading', true);
      fixture.detectChanges();

      const finishItems = host().querySelector('.finish-items')?.textContent ?? '';
      expect(finishItems).toContain('Ítems consumidos');
      expect(finishItems).not.toContain('Entraste sin ítems');
    });

    it('does not say it is still confirming once the prize is settled, it says there is no news', () => {
      fixture.componentRef.setInput('items', { consumed: [], pending: true });
      fixture.detectChanges();

      const text = host().querySelector('.finish-items')?.textContent ?? '';
      expect(text).toContain(
        'Todavía no hay novedades de tus ítems; la confirmación sigue en curso.',
      );
      expect(text).not.toContain('Todavía estamos confirmando');
    });

    it('lists each consumed item with its name and what it did', () => {
      fixture.componentRef.setInput('items', { consumed: [shield], pending: false });
      fixture.detectChanges();

      const text = host().querySelector('.finish-items')?.textContent ?? '';
      expect(text).toContain('Escudo');
      expect(text).toContain('Se consumió el ítem.');
      expect(host().querySelector('.finish-items generic-item-icon')).not.toBeNull();
    });

    it('says the shield kept the life of a failed attempt with nothing else to move', () => {
      fixture.componentRef.setInput('reward', {
        kind: 'nothing',
        verdict: 'failed',
        // Motor confirmed the life with SHIELD_APPLIED: the page passes it on as `shielded`.
        lifeOutcome: 'shielded',
        coinsUnavailable: false,
        livesNow: 3,
        maxLives: 3,
      });
      fixture.componentRef.setInput('items', {
        consumed: [{ ...shield, remainingUses: 1, maxCharges: 2 }],
        pending: false,
      });
      fixture.detectChanges();

      const text = host().querySelector('.finish-items')?.textContent ?? '';
      expect(text).toContain('No perdiste una vida: el escudo la protegió.');
      expect(text).not.toContain('Se consumió una carga');
    });

    it('says a boost had nothing to multiply, as the items recap does', () => {
      fixture.componentRef.setInput('reward', {
        kind: 'nothing',
        verdict: 'failed',
        xp: 0,
        lifeOutcome: 'lost',
        coinsUnavailable: false,
        livesNow: 2,
        maxLives: 3,
      });
      fixture.componentRef.setInput('items', {
        consumed: [
          {
            id: 'i2',
            effect: 'BOOST_COINS',
            name: 'moneditas',
            art: { kind: 'coin-boost', tier: 1 },
            remainingUses: 0,
            maxCharges: 3,
          },
        ],
        pending: false,
      });
      fixture.detectChanges();

      expect(host().querySelector('.finish-items')?.textContent).toContain(
        'No ganaste monedas en este intento, así que el boost no tuvo nada para multiplicar.',
      );
    });

    it('waits for the summary before saying anything about the items', () => {
      fixture.componentRef.setInput('itemsLoading', true);
      fixture.detectChanges();

      expect(host().querySelector('.finish-items')?.textContent).toContain('Leyendo los ítems');
    });
  });
});
