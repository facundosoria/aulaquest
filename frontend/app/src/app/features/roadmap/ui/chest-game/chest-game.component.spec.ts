import { HttpErrorResponse } from '@angular/common/http';
import { TestBed, type ComponentFixture } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { provideSpanishI18n } from '../../../../core/i18n/i18n-testing';
import { ApiError, type ErrorTypeSlug } from '../../../../core/models/problem-details.model';
import { CHEST_GAME } from '../../data-access/chest-game/chest-game.port';
import { CHEST_SYMBOLS, type ChestGame } from '../../domain/chest-game';
import { AssetCacheService } from '../../engine/asset-cache.service';
import { ChestGameComponent } from './chest-game.component';

function makeApiError(status: number, slug: ErrorTypeSlug | null = null): ApiError {
  return new ApiError(
    {
      type: 'about:blank',
      title: status === 404 ? 'Not Found' : 'Service Unavailable',
      status,
      detail: '',
      instance: '/api/roadmap/courses/course-a/chest-game',
      requestId: 'req-test',
    },
    slug,
  );
}

function createDefaultStub(): ChestGame {
  const previewCards = CHEST_SYMBOLS.flatMap(symbol =>
    [0, 1].map(copy => ({ id: `${symbol.id}-${copy}`, symbol: symbol.id })),
  );
  return {
    open: vi.fn().mockResolvedValue({ attemptId: 'att-default', cards: previewCards }),
    begin: vi.fn().mockResolvedValue({ cardCount: 28 }),
    pick: vi.fn().mockResolvedValue({
      state: 'FIRST',
      symbol: 'kotlin',
      reward: { status: 'NONE', amount: null },
    }),
    getAttempt: vi.fn(),
    getStatus: vi.fn(),
    close: vi.fn(),
  };
}

async function mountWithStub(stubGame: ChestGame): Promise<ComponentFixture<ChestGameComponent>> {
  TestBed.resetTestingModule();
  TestBed.configureTestingModule({
    providers: [
      provideSpanishI18n(),
      { provide: AssetCacheService, useValue: { load: vi.fn() } },
      { provide: CHEST_GAME, useValue: stubGame },
    ],
  });
  const fixture = TestBed.createComponent(ChestGameComponent);
  fixture.componentRef.setInput('courseId', 'course-a');
  await fixture.whenStable();
  fixture.detectChanges();
  return fixture;
}

describe('ChestGameComponent', () => {
  let fixture: ComponentFixture<ChestGameComponent>;

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [
        provideSpanishI18n(),
        { provide: AssetCacheService, useValue: { load: vi.fn() } },
        { provide: CHEST_GAME, useValue: createDefaultStub() },
      ],
    });
    fixture = TestBed.createComponent(ChestGameComponent);
    fixture.componentRef.setInput('courseId', 'course-a');
    await fixture.whenStable();
    fixture.detectChanges();
  });

  it('shows 28 cards for inspection with rule and begin button', () => {
    const root = fixture.nativeElement as HTMLElement;
    expect(root.querySelectorAll('.chest-card')).toHaveLength(28);
    expect(root.textContent).toContain('+2 monedas');
    expect(root.querySelector('[data-action="begin"]')).not.toBeNull();
  });

  it('resizes for result space and viewport changes, and releases its observer on close', async () => {
    let resize: (() => void) | undefined;
    let frame: FrameRequestCallback | undefined;
    const observe = vi.fn();
    const disconnect = vi.fn();
    vi.stubGlobal(
      'ResizeObserver',
      class {
        constructor(callback: () => void) {
          resize = callback;
        }
        observe = observe;
        disconnect = disconnect;
      },
    );
    const requestFrame = vi.spyOn(window, 'requestAnimationFrame').mockImplementation(callback => {
      frame = callback;
      return 1;
    });
    const cancelFrame = vi
      .spyOn(window, 'cancelAnimationFrame')
      .mockImplementation(() => undefined);
    let mounted: ComponentFixture<ChestGameComponent> | undefined;
    try {
      mounted = await mountWithStub(createDefaultStub());
      const root = mounted.nativeElement as HTMLElement;
      const game = root.querySelector<HTMLElement>('.chest-game')!;
      const table = root.querySelector<HTMLElement>('.chest-table')!;
      const body = game.parentElement!;
      body.style.cssText = 'max-height:500px;padding:0px';
      body.parentElement!.style.maxHeight = '700px';
      table.style.gridTemplateColumns = Array(7).fill('96px').join(' ');
      table.style.rowGap = '4px';
      let messageHeight = 100;
      Object.defineProperty(game, 'clientWidth', { value: 700 });
      Object.defineProperty(table, 'offsetHeight', { value: 404 });
      Object.defineProperty(game, 'offsetHeight', { get: () => 404 + messageHeight });

      expect(frame).toBeDefined();
      expect(observe).toHaveBeenCalledWith(game);
      expect(observe).toHaveBeenCalledWith(body);
      frame!(0);
      mounted.detectChanges();
      expect(game.style.getPropertyValue('--card-height')).toBe('95px');

      messageHeight = 180;
      resize!();
      frame!(0);
      mounted.detectChanges();
      expect(game.style.getPropertyValue('--card-height')).toBe('75px');

      body.style.maxHeight = '300px';
      window.dispatchEvent(new Event('resize'));
      frame!(0);
      mounted.detectChanges();
      expect(game.style.getPropertyValue('--card-height')).toBe('44px');

      mounted.destroy();
      mounted = undefined;
      expect(disconnect).toHaveBeenCalled();
      const scheduled = requestFrame.mock.calls.length;
      window.dispatchEvent(new Event('resize'));
      expect(requestFrame).toHaveBeenCalledTimes(scheduled);
      expect(cancelFrame).toHaveBeenCalled();
    } finally {
      mounted?.destroy();
      requestFrame.mockRestore();
      cancelFrame.mockRestore();
      vi.unstubAllGlobals();
    }
  });

  it('does not create or consume an attempt when the preview is closed', async () => {
    const game = createDefaultStub();
    const preview = await mountWithStub(game);
    expect((preview.nativeElement as HTMLElement).querySelectorAll('.chest-card')).toHaveLength(28);
    expect(game.open).not.toHaveBeenCalled();
    const component = preview.componentInstance as unknown as { finish(): void };
    const started = vi.fn();
    preview.componentInstance.started.subscribe(started);
    component.finish();
    preview.destroy();
    expect(game.open).not.toHaveBeenCalled();
    expect(game.begin).not.toHaveBeenCalled();
    expect(game.close).not.toHaveBeenCalled();
    expect(started).not.toHaveBeenCalled();
  });

  it('creates exactly one attempt and announces consumption only after Begin', async () => {
    const game = createDefaultStub();
    const preview = await mountWithStub(game);
    const started = vi.fn();
    preview.componentInstance.started.subscribe(started);
    vi.useFakeTimers();
    try {
      (preview.nativeElement as HTMLElement)
        .querySelector<HTMLButtonElement>('[data-action="begin"]')!
        .click();
      expect(started).not.toHaveBeenCalled();
      await vi.runAllTimersAsync();
      expect(game.open).toHaveBeenCalledTimes(1);
      expect(game.begin).toHaveBeenCalledTimes(1);
      expect(started).toHaveBeenCalledOnce();
    } finally {
      vi.useRealTimers();
    }
  });

  it('does not create an attempt if closed during the pre-start animation', async () => {
    const game = createDefaultStub();
    const preview = await mountWithStub(game);
    vi.useFakeTimers();
    try {
      (preview.nativeElement as HTMLElement)
        .querySelector<HTMLButtonElement>('[data-action="begin"]')!
        .click();
      (preview.componentInstance as unknown as { finish(): void }).finish();
      await vi.runAllTimersAsync();
      expect(game.open).not.toHaveBeenCalled();
      expect(game.begin).not.toHaveBeenCalled();
    } finally {
      vi.useRealTimers();
    }
  });

  it('renders the configured rewardCoins value in the modal summary', () => {
    fixture.componentRef.setInput('rewardCoins', 5);
    fixture.detectChanges();
    const root = fixture.nativeElement as HTMLElement;
    expect(root.textContent).toContain('+5 monedas');
  });

  it('covers every symbol after shuffling and dealing, without announcing hidden cards', async () => {
    vi.useFakeTimers();
    try {
      (fixture.nativeElement as HTMLElement)
        .querySelector<HTMLButtonElement>('[data-action="begin"]')!
        .click();
      await vi.runAllTimersAsync();
      fixture.detectChanges();

      const cards = [
        ...(fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
          '.chest-card',
        ),
      ];
      expect(cards).toHaveLength(28);
      expect(cards.every(card => !card.disabled)).toBe(true);
      expect(cards[0].getAttribute('aria-label')).toBe('Carta 1, boca abajo');
      expect(cards[0].querySelector('.chest-card-front')?.getAttribute('aria-hidden')).toBe('true');
    } finally {
      vi.useRealTimers();
    }
  });

  it('reveals symbol on first pick and waits for second pick', async () => {
    vi.useFakeTimers();
    try {
      (fixture.nativeElement as HTMLElement)
        .querySelector<HTMLButtonElement>('[data-action="begin"]')!
        .click();
      await vi.runAllTimersAsync();
      fixture.detectChanges();

      const cards = (fixture.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>(
        '.chest-card',
      );
      cards[0].click();
      await vi.advanceTimersByTimeAsync(0);
      fixture.detectChanges();

      expect(cards[0].getAttribute('aria-label')).not.toBe('Carta 1, boca abajo');
      expect(cards[0].disabled).toBe(true);
    } finally {
      vi.useRealTimers();
    }
  });

  it('renders confirmed reward banner when game is won', async () => {
    const stubGame: ChestGame = {
      open: vi.fn().mockResolvedValue({
        attemptId: 'att-1',
        cards: Array.from({ length: 28 }, (_, i) => ({ id: `c-${i}`, symbol: 'kotlin' })),
      }),
      begin: vi.fn().mockResolvedValue({ cardCount: 28 }),
      pick: vi
        .fn()
        .mockResolvedValueOnce({
          state: 'FIRST',
          symbol: 'kotlin',
          reward: { status: 'NONE', amount: null },
        })
        .mockResolvedValueOnce({
          state: 'WON',
          symbol: 'kotlin',
          reward: { status: 'CONFIRMED', amount: 2, balanceAfter: 10 },
        }),
      getAttempt: vi.fn(),
      getStatus: vi.fn(),
      close: vi.fn(),
    };

    const wonFixture = await mountWithStub(stubGame);
    let wonEmitted = false;
    wonFixture.componentInstance.won.subscribe(() => {
      wonEmitted = true;
    });

    vi.useFakeTimers();
    try {
      const root = wonFixture.nativeElement as HTMLElement;
      root.querySelector<HTMLButtonElement>('[data-action="begin"]')!.click();
      await vi.runAllTimersAsync();
      wonFixture.detectChanges();

      const cards = root.querySelectorAll<HTMLButtonElement>('.chest-card');
      cards[0].click();
      await vi.advanceTimersByTimeAsync(0);
      wonFixture.detectChanges();

      cards[1].click();
      await vi.runAllTimersAsync();
      wonFixture.detectChanges();

      expect(wonEmitted).toBe(true);
      expect(root.textContent).toContain('¡Encontraste una pareja!');
      expect(root.textContent).toContain('Se acreditaron 2 monedas a tu cuenta. Saldo actual: 10.');
    } finally {
      vi.useRealTimers();
    }
  });

  it('renders defeat callout without emitting won when second pick returns LOST', async () => {
    const stubGame: ChestGame = {
      open: vi.fn().mockResolvedValue({
        attemptId: 'att-lost',
        cards: Array.from({ length: 28 }, (_, i) => ({ id: `c-${i}`, symbol: 'kotlin' })),
      }),
      begin: vi.fn().mockResolvedValue({ cardCount: 28 }),
      pick: vi
        .fn()
        .mockResolvedValueOnce({
          state: 'FIRST',
          symbol: 'kotlin',
          reward: { status: 'NONE', amount: null },
        })
        .mockResolvedValueOnce({
          state: 'LOST',
          symbol: 'rust',
          reward: { status: 'NONE', amount: null },
        }),
      getAttempt: vi.fn(),
      getStatus: vi.fn(),
      close: vi.fn(),
    };

    const lostFixture = await mountWithStub(stubGame);
    let wonEmitted = false;
    lostFixture.componentInstance.won.subscribe(() => {
      wonEmitted = true;
    });

    vi.useFakeTimers();
    try {
      const root = lostFixture.nativeElement as HTMLElement;
      root.querySelector<HTMLButtonElement>('[data-action="begin"]')!.click();
      await vi.runAllTimersAsync();
      lostFixture.detectChanges();

      const cards = root.querySelectorAll<HTMLButtonElement>('.chest-card');
      cards[0].click();
      await vi.advanceTimersByTimeAsync(0);
      lostFixture.detectChanges();

      cards[1].click();
      await vi.runAllTimersAsync();
      lostFixture.detectChanges();

      expect(wonEmitted).toBe(false);
      expect(root.textContent).toContain('Esta vez no salió');
      expect(root.textContent).toContain('Volver a la isla');
      expect(stubGame.getAttempt).not.toHaveBeenCalled();
    } finally {
      vi.useRealTimers();
    }
  });

  it('transitions to error state with retry hint when begin() fails with a non-transient 4xx error', async () => {
    const stubGame: ChestGame = {
      open: vi.fn().mockResolvedValue({
        attemptId: 'att-begin-err',
        cards: Array.from({ length: 28 }, (_, i) => ({ id: `c-${i}`, symbol: 'kotlin' })),
      }),
      begin: vi.fn().mockRejectedValue(makeApiError(404, 'attempt-not-found')),
      pick: vi.fn(),
      getAttempt: vi.fn(),
      getStatus: vi.fn(),
      close: vi.fn(),
    };

    const errFixture = await mountWithStub(stubGame);

    vi.useFakeTimers();
    try {
      const root = errFixture.nativeElement as HTMLElement;
      root.querySelector<HTMLButtonElement>('[data-action="begin"]')!.click();
      await vi.runAllTimersAsync();
      errFixture.detectChanges();

      expect(root.textContent).toContain(
        'Volvé a la isla y abrí el cofre para intentarlo de nuevo.',
      );
      expect(root.textContent).toContain('Volver a la isla');
    } finally {
      vi.useRealTimers();
    }
  });

  it('keeps cards covered and retries begin() on the same attemptId when start fails transiently', async () => {
    const open = vi.fn().mockResolvedValue({
      attemptId: 'att-same-1',
      cards: Array.from({ length: 28 }, (_, i) => ({ id: `c-${i}`, symbol: 'kotlin' })),
    });
    const begin = vi
      .fn()
      .mockRejectedValueOnce(makeApiError(503))
      .mockResolvedValueOnce({ cardCount: 28 });
    const stubGame: ChestGame = {
      ...createDefaultStub(),
      open,
      begin,
    };

    const retryFixture = await mountWithStub(stubGame);

    vi.useFakeTimers();
    try {
      const root = retryFixture.nativeElement as HTMLElement;
      root.querySelector<HTMLButtonElement>('[data-action="begin"]')!.click();
      await vi.runAllTimersAsync();
      retryFixture.detectChanges();

      const coveredCards = [...root.querySelectorAll<HTMLButtonElement>('.chest-card')];
      expect(coveredCards).toHaveLength(28);
      expect(coveredCards.every(card => !card.classList.contains('face-up'))).toBe(true);
      expect(coveredCards.every(card => card.disabled)).toBe(true);
      expect(coveredCards[0].getAttribute('aria-label')).toBe('Carta 1, boca abajo');
      expect(coveredCards[0].querySelector('.chest-card-front')?.getAttribute('aria-hidden')).toBe(
        'true',
      );
      expect(root.textContent).toContain('No pudimos barajar las cartas.');
      expect(root.textContent).toContain('Tu intento sigue abierto.');
      expect(open).toHaveBeenCalledTimes(1);
      expect(begin).toHaveBeenCalledTimes(1);
      expect(begin).toHaveBeenNthCalledWith(1, 'course-a', 'att-same-1');

      root.querySelector<HTMLButtonElement>('[data-action="begin"]')!.click();
      await vi.runAllTimersAsync();
      retryFixture.detectChanges();

      expect(open).toHaveBeenCalledTimes(1);
      expect(begin).toHaveBeenCalledTimes(2);
      expect(begin).toHaveBeenNthCalledWith(2, 'course-a', 'att-same-1');

      const dealtCards = [...root.querySelectorAll<HTMLButtonElement>('.chest-card')];
      expect(dealtCards.every(card => !card.disabled)).toBe(true);
      expect(dealtCards.every(card => !card.classList.contains('face-up'))).toBe(true);
    } finally {
      vi.useRealTimers();
    }
  });

  it('transitions to error state with retry hint when pick() fails', async () => {
    const stubGame: ChestGame = {
      open: vi.fn().mockResolvedValue({
        attemptId: 'att-pick-err',
        cards: Array.from({ length: 28 }, (_, i) => ({ id: `c-${i}`, symbol: 'kotlin' })),
      }),
      begin: vi.fn().mockResolvedValue({ cardCount: 28 }),
      pick: vi.fn().mockRejectedValue(new HttpErrorResponse({ status: 400 })),
      getAttempt: vi.fn(),
      getStatus: vi.fn(),
      close: vi.fn(),
    };

    const errFixture = await mountWithStub(stubGame);

    vi.useFakeTimers();
    try {
      const root = errFixture.nativeElement as HTMLElement;
      root.querySelector<HTMLButtonElement>('[data-action="begin"]')!.click();
      await vi.runAllTimersAsync();
      errFixture.detectChanges();

      const cards = root.querySelectorAll<HTMLButtonElement>('.chest-card');
      cards[0].click();
      await vi.runAllTimersAsync();
      errFixture.detectChanges();

      expect(root.textContent).toContain(
        'Volvé a la isla y abrí el cofre para intentarlo de nuevo.',
      );
      expect(root.textContent).toContain('Volver a la isla');
    } finally {
      vi.useRealTimers();
    }
  });

  it('keeps the card pickable after a transient pick() failure', async () => {
    const pick = vi
      .fn()
      .mockRejectedValueOnce(new HttpErrorResponse({ status: 503 }))
      .mockResolvedValueOnce({
        state: 'FIRST',
        symbol: 'kotlin',
        reward: { status: 'NONE', amount: null },
      });
    const stubGame: ChestGame = {
      ...createDefaultStub(),
      open: vi.fn().mockResolvedValue({
        attemptId: 'att-retry',
        cards: Array.from({ length: 28 }, (_, i) => ({ id: `c-${i}`, symbol: 'kotlin' })),
      }),
      pick,
    };
    const retryFixture = await mountWithStub(stubGame);

    vi.useFakeTimers();
    try {
      const root = retryFixture.nativeElement as HTMLElement;
      root.querySelector<HTMLButtonElement>('[data-action="begin"]')!.click();
      await vi.runAllTimersAsync();
      retryFixture.detectChanges();

      root.querySelectorAll<HTMLButtonElement>('.chest-card')[0].click();
      await vi.runAllTimersAsync();
      retryFixture.detectChanges();
      expect(root.textContent).toContain('No pudimos registrar tu carta');
      expect(root.textContent).not.toContain('Volver a la isla');

      root.querySelectorAll<HTMLButtonElement>('.chest-card')[0].click();
      await vi.runAllTimersAsync();
      retryFixture.detectChanges();
      expect(pick).toHaveBeenCalledTimes(2);
    } finally {
      vi.useRealTimers();
    }
  });

  it('keeps the card pickable when pick() fails with a 503 ApiError from Problem Details', async () => {
    const pick = vi
      .fn()
      .mockRejectedValueOnce(makeApiError(503))
      .mockResolvedValueOnce({
        state: 'FIRST',
        symbol: 'kotlin',
        reward: { status: 'NONE', amount: null },
      });
    const stubGame: ChestGame = {
      ...createDefaultStub(),
      open: vi.fn().mockResolvedValue({
        attemptId: 'att-api-err-retry',
        cards: Array.from({ length: 28 }, (_, i) => ({ id: `c-${i}`, symbol: 'kotlin' })),
      }),
      pick,
    };
    const retryFixture = await mountWithStub(stubGame);

    vi.useFakeTimers();
    try {
      const root = retryFixture.nativeElement as HTMLElement;
      root.querySelector<HTMLButtonElement>('[data-action="begin"]')!.click();
      await vi.runAllTimersAsync();
      retryFixture.detectChanges();

      root.querySelectorAll<HTMLButtonElement>('.chest-card')[0].click();
      await vi.runAllTimersAsync();
      retryFixture.detectChanges();
      expect(root.textContent).toContain('No pudimos registrar tu carta');
      expect(root.textContent).not.toContain('Volver a la isla');

      root.querySelectorAll<HTMLButtonElement>('.chest-card')[0].click();
      await vi.runAllTimersAsync();
      retryFixture.detectChanges();
      expect(pick).toHaveBeenCalledTimes(2);
    } finally {
      vi.useRealTimers();
    }
  });

  it('handles pending reward and polls until confirmed', async () => {
    const stubGame: ChestGame = {
      open: vi.fn().mockResolvedValue({
        attemptId: 'att-pending',
        cards: Array.from({ length: 28 }, (_, i) => ({ id: `c-${i}`, symbol: 'kotlin' })),
      }),
      begin: vi.fn().mockResolvedValue({ cardCount: 28 }),
      pick: vi
        .fn()
        .mockResolvedValueOnce({
          state: 'FIRST',
          symbol: 'kotlin',
          reward: { status: 'NONE', amount: null },
        })
        .mockResolvedValueOnce({
          state: 'WON',
          symbol: 'kotlin',
          reward: { status: 'PENDING', amount: 2 },
        }),
      getAttempt: vi.fn().mockResolvedValue({
        state: 'WON',
        reward: { status: 'CONFIRMED', amount: 2, balanceAfter: 12 },
      }),
      getStatus: vi.fn(),
      close: vi.fn(),
    };

    const pendingFixture = await mountWithStub(stubGame);

    vi.useFakeTimers();
    try {
      const root = pendingFixture.nativeElement as HTMLElement;
      root.querySelector<HTMLButtonElement>('[data-action="begin"]')!.click();
      await vi.runAllTimersAsync();
      pendingFixture.detectChanges();

      const cards = root.querySelectorAll<HTMLButtonElement>('.chest-card');
      cards[0].click();
      await vi.advanceTimersByTimeAsync(0);
      pendingFixture.detectChanges();

      cards[1].click();
      await vi.advanceTimersByTimeAsync(700);
      pendingFixture.detectChanges();

      expect(root.textContent).toContain('Acreditando tus monedas en tu cuenta…');

      await vi.advanceTimersByTimeAsync(1600);
      pendingFixture.detectChanges();

      expect(stubGame.getAttempt).toHaveBeenCalledWith('course-a', 'att-pending');
      expect(root.textContent).toContain('Se acreditaron 2 monedas a tu cuenta. Saldo actual: 12.');
    } finally {
      vi.useRealTimers();
    }
  });

  it('keeps PENDING status with delayed settlement notice after exhausting all 8 poll attempts', async () => {
    const stubGame: ChestGame = {
      open: vi.fn().mockResolvedValue({
        attemptId: 'att-still-pending',
        cards: Array.from({ length: 28 }, (_, i) => ({ id: `c-${i}`, symbol: 'kotlin' })),
      }),
      begin: vi.fn().mockResolvedValue({ cardCount: 28 }),
      pick: vi
        .fn()
        .mockResolvedValueOnce({
          state: 'FIRST',
          symbol: 'kotlin',
          reward: { status: 'NONE', amount: null },
        })
        .mockResolvedValueOnce({
          state: 'WON',
          symbol: 'kotlin',
          reward: { status: 'PENDING', amount: 2 },
        }),
      getAttempt: vi.fn().mockResolvedValue({
        state: 'WON',
        reward: { status: 'PENDING', amount: 2 },
      }),
      getStatus: vi.fn(),
      close: vi.fn(),
    };

    const stillPendingFixture = await mountWithStub(stubGame);

    vi.useFakeTimers();
    try {
      const root = stillPendingFixture.nativeElement as HTMLElement;
      root.querySelector<HTMLButtonElement>('[data-action="begin"]')!.click();
      await vi.runAllTimersAsync();
      stillPendingFixture.detectChanges();

      const cards = root.querySelectorAll<HTMLButtonElement>('.chest-card');
      cards[0].click();
      await vi.advanceTimersByTimeAsync(0);
      stillPendingFixture.detectChanges();

      cards[1].click();
      await vi.runAllTimersAsync();
      stillPendingFixture.detectChanges();

      expect(stubGame.getAttempt).toHaveBeenCalledTimes(8);
      expect(root.textContent).toContain('Tu premio quedó registrado y se acreditará en breve.');
      expect(root.textContent).not.toContain(
        'No se pudieron acreditar las monedas en este momento.',
      );
    } finally {
      vi.useRealTimers();
    }
  });

  it('does not render credited coins when backend returns FAILED or null amount', async () => {
    const stubGame: ChestGame = {
      open: vi.fn().mockResolvedValue({
        attemptId: 'att-failed',
        cards: Array.from({ length: 28 }, (_, i) => ({ id: `c-${i}`, symbol: 'kotlin' })),
      }),
      begin: vi.fn().mockResolvedValue({ cardCount: 28 }),
      pick: vi
        .fn()
        .mockResolvedValueOnce({
          state: 'FIRST',
          symbol: 'kotlin',
          reward: { status: 'NONE', amount: null },
        })
        .mockResolvedValueOnce({
          state: 'WON',
          symbol: 'kotlin',
          reward: { status: 'PENDING', amount: null },
        }),
      getAttempt: vi.fn().mockResolvedValue({
        state: 'WON',
        reward: { status: 'FAILED', amount: null },
      }),
      getStatus: vi.fn(),
      close: vi.fn(),
    };

    const failedFixture = await mountWithStub(stubGame);

    vi.useFakeTimers();
    try {
      const root = failedFixture.nativeElement as HTMLElement;
      root.querySelector<HTMLButtonElement>('[data-action="begin"]')!.click();
      await vi.runAllTimersAsync();
      failedFixture.detectChanges();

      const cards = root.querySelectorAll<HTMLButtonElement>('.chest-card');
      cards[0].click();
      await vi.advanceTimersByTimeAsync(0);
      failedFixture.detectChanges();

      cards[1].click();
      await vi.advanceTimersByTimeAsync(700);
      failedFixture.detectChanges();

      expect(root.textContent).toContain('Acreditando tus monedas en tu cuenta…');
      expect(root.textContent).not.toContain('Se acreditaron');

      await vi.advanceTimersByTimeAsync(1600);
      failedFixture.detectChanges();

      expect(root.textContent).toContain('No se pudieron acreditar las monedas en este momento.');
      expect(root.textContent).not.toContain('Se acreditaron');
    } finally {
      vi.useRealTimers();
    }
  });
});
