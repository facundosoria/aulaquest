import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  OnInit,
  computed,
  afterRenderEffect,
  inject,
  input,
  output,
  signal,
  viewChild,
} from '@angular/core';
import { GenericButton, GenericButtonStyle, GenericCallout, GenericModal } from '@2026-p4-fe/ui';
import { OverlayFocusDirective } from '../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../core/i18n';
import { httpStatusOf } from '../../../../core/models/problem-details.model';
import { CHEST_GAME } from '../../data-access/chest-game/chest-game.port';
import { CHEST_SYMBOLS, type ChestCard, type ChestReward } from '../../domain/chest-game';
import { ChestRevealComponent } from './chest-reveal.component';
import { chestCardHeight } from './chest-board-layout';

type Phase =
  | 'loading'
  | 'preview'
  | 'hiding'
  | 'gathering'
  | 'shuffling'
  | 'startRetry'
  | 'dealing'
  | 'playing'
  | 'revealing'
  | 'won'
  | 'lost'
  | 'error';

@Component({
  selector: 'app-chest-game',
  imports: [
    TPipe,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericModal,
    OverlayFocusDirective,
    ChestRevealComponent,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './chest-game.component.html',
  styleUrl: './chest-game.component.css',
})
export class ChestGameComponent implements OnInit {
  readonly courseId = input.required<string>();
  readonly rewardCoins = input<number>(2);
  readonly closed = output<void>();
  readonly won = output<void>();
  readonly started = output<void>();

  protected readonly phase = signal<Phase>('loading');
  protected readonly open = signal(true);
  protected readonly previewCards = signal<readonly ChestCard[]>([]);
  protected readonly cardCount = signal(0);
  protected readonly slots = computed(() => Array.from({ length: this.cardCount() }, (_, i) => i));
  protected readonly selected = signal<readonly number[]>([]);
  protected readonly revealedSymbols = signal<Map<number, string>>(new Map());
  protected readonly reward = signal<ChestReward | null>(null);
  protected readonly pollExhausted = signal(false);
  protected readonly pending = signal(false);
  protected readonly cardHeight = signal(96);
  protected readonly revealHeight = signal(176);
  private readonly layout = viewChild<ElementRef<HTMLElement>>('layout');
  protected readonly statusKey = signal('chestGame.loading');

  private readonly game = inject(CHEST_GAME);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);
  private readonly symbols = new Map<string, (typeof CHEST_SYMBOLS)[number]>(
    CHEST_SYMBOLS.map(s => [s.id, s]),
  );

  private attemptId: string | null = null;
  private readonly timers = new Set<ReturnType<typeof setTimeout>>();
  private readonly reducedMotion = !!window.matchMedia?.('(prefers-reduced-motion: reduce)')
    .matches;

  constructor() {
    // Projected content follows GenericModal's size limits without changing the kit's internals.
    // Recreate observers when a phase replaces the board with a result (or closes the modal).
    afterRenderEffect(onCleanup => {
      this.phase();
      const game = this.layout()?.nativeElement;
      const body = game?.parentElement;
      const panel = body?.parentElement;
      if (!game || !body || !panel || typeof ResizeObserver === 'undefined') return;

      let frame = 0;
      const measure = (): void => {
        const bodyStyle = getComputedStyle(body);
        const panelStyle = getComputedStyle(panel);
        const padding = parseFloat(bodyStyle.paddingTop) + parseFloat(bodyStyle.paddingBottom);
        const chrome = Array.from(panel.children)
          .filter(child => child !== body)
          .reduce((height, child) => height + (child as HTMLElement).offsetHeight, 0);
        // Use CSS limits rather than the body's content-dependent height: a small preview
        // must still be allowed to grow, and adding a result must not create a resize loop.
        const panelLimit = Math.min(
          parseFloat(panelStyle.maxHeight) || window.innerHeight - 48,
          window.visualViewport?.height ?? window.innerHeight,
        );
        const available =
          Math.min(parseFloat(bodyStyle.maxHeight) || panelLimit, panelLimit - chrome - 2) -
          padding;
        if (available <= 0 || game.clientWidth <= 0) return;

        const table = game.querySelector<HTMLElement>('.chest-table');
        if (table) {
          const style = getComputedStyle(table);
          const columns = style.gridTemplateColumns.split(' ').length;
          // offsetHeight excludes the gathering/shuffling transforms. Everything outside
          // the board (including a newly inserted callout) gets its space before the cards.
          this.cardHeight.set(
            chestCardHeight(
              available,
              game.offsetHeight - table.offsetHeight,
              columns,
              this.cardCount(),
              parseFloat(style.rowGap) || 0,
              game.clientWidth,
            ),
          );
        }
        const reveal = game.querySelector<HTMLElement>('app-chest-reveal');
        if (reveal) {
          const textHeight = game.offsetHeight - reveal.offsetHeight;
          this.revealHeight.set(Math.max(44, Math.min(176, available - textHeight)));
        }
      };
      const schedule = (): void => {
        // Coalesce font, viewport and content resizes; write signals outside the observer.
        cancelAnimationFrame(frame);
        frame = requestAnimationFrame(measure);
      };
      const observer = new ResizeObserver(schedule);
      for (const element of [game, body, panel, ...Array.from(panel.children)]) {
        observer.observe(element);
      }
      window.addEventListener('resize', schedule);
      window.visualViewport?.addEventListener('resize', schedule);
      schedule();
      onCleanup(() => {
        observer.disconnect();
        cancelAnimationFrame(frame);
        window.removeEventListener('resize', schedule);
        window.visualViewport?.removeEventListener('resize', schedule);
      });
    });
    this.destroyRef.onDestroy(() => {
      for (const timer of this.timers) clearTimeout(timer);
      if (this.attemptId) this.game.close(this.courseId(), this.attemptId);
    });
  }

  ngOnInit(): void {
    // Inspecting the public symbol catalogue never creates a server attempt or starts cooldown.
    const cards = CHEST_SYMBOLS.flatMap(symbol =>
      [0, 1].map(copy => ({
        id: symbol.id + '-' + copy,
        symbol: symbol.id,
      })),
    );
    this.previewCards.set(cards);
    this.cardCount.set(cards.length);
    this.setPhase('preview');
  }

  protected async begin(): Promise<void> {
    const currentPhase = this.phase();
    if (currentPhase !== 'preview' && currentPhase !== 'startRetry') return;
    try {
      if (currentPhase === 'preview') {
        this.setPhase('hiding');
        await this.wait(360);
        if (!this.alive()) return;
      }
      this.setPhase('gathering');
      await this.wait(450);
      if (!this.alive()) return;
      if (!this.attemptId) {
        const attempt = await this.game.open(this.courseId());
        if (!this.alive()) {
          this.game.close(this.courseId(), attempt.attemptId);
          return;
        }
        this.attemptId = attempt.attemptId;
        this.started.emit();
      }
      this.setPhase('shuffling');
      const start = await this.game.begin(this.courseId(), this.attemptId);
      await this.wait(750);
      if (!this.alive()) return;
      this.cardCount.set(start.cardCount);
      this.setPhase('dealing');
      await this.wait(650);
      if (this.alive()) this.setPhase('playing');
    } catch (error) {
      if (!this.alive()) return;
      // Keep cards covered and preserve attemptId on transient errors so the student can retry
      // the idempotent `start` endpoint without losing their cooldown.
      if (this.attemptId && this.isTransient(error)) this.setPhase('startRetry');
      else this.setPhase('error');
    }
  }

  protected async choose(index: number): Promise<void> {
    if (
      this.phase() !== 'playing' ||
      this.pending() ||
      this.selected().includes(index) ||
      !this.attemptId
    )
      return;
    this.pending.set(true);
    try {
      const result = await this.game.pick(this.courseId(), this.attemptId, index);
      if (!this.alive()) return;
      this.revealedSymbols.update(m => new Map(m).set(index, result.symbol));
      this.selected.update(selected => [...selected, index]);
      if (result.state === 'FIRST') {
        this.statusKey.set('chestGame.chooseSecond');
        return;
      }
      this.setPhase('revealing');
      await this.wait(650);
      if (!this.alive()) return;
      this.reward.set(result.reward);
      if (result.state === 'WON') {
        this.setPhase('won');
        this.won.emit();
        if (result.reward.status === 'PENDING') {
          void this.pollReward();
        }
      } else {
        this.setPhase('lost');
      }
    } catch (error) {
      if (!this.alive()) return;
      // A dropped request or a 5xx leaves the card unselected so the student can pick it again;
      // `error` (back to the island only) is for failures a retry cannot fix.
      if (this.isTransient(error)) this.statusKey.set('chestGame.pickRetry');
      else this.setPhase('error');
    } finally {
      if (this.alive()) this.pending.set(false);
    }
  }

  protected showFace(index: number): boolean {
    return this.phase() === 'preview' || this.selected().includes(index);
  }

  protected cardImage(index: number): string {
    const symbol =
      this.phase() === 'preview'
        ? this.previewCards()[index]?.symbol
        : this.revealedSymbols().get(index);
    return symbol ? (this.symbols.get(symbol)?.image ?? '') : '';
  }

  protected cardName(index: number): string {
    const symbol =
      this.phase() === 'preview'
        ? this.previewCards()[index]?.symbol
        : this.revealedSymbols().get(index);
    return symbol ? (this.symbols.get(symbol)?.name ?? '') : '';
  }

  protected cardLabel(index: number): string {
    return this.i18n.t(this.showFace(index) ? 'chestGame.cardFace' : 'chestGame.cardBack', {
      number: index + 1,
      name: this.cardName(index),
    });
  }

  protected finish(): void {
    this.open.set(false);
    this.closed.emit();
  }

  protected onOpenChange(open: boolean): void {
    if (!open) this.finish();
  }

  private async pollReward(): Promise<void> {
    this.pollExhausted.set(false);
    for (let attempt = 0; attempt < 8; attempt++) {
      await this.wait(1500, false);
      if (!this.alive() || !this.attemptId || this.reward()?.status !== 'PENDING') return;
      try {
        const details = await this.game.getAttempt(this.courseId(), this.attemptId);
        if (!this.alive()) return;
        this.reward.set(details.reward);
        if (details.reward.status !== 'PENDING') return;
      } catch {
        /* Transient polling error; retry in next iteration. */
      }
    }
    if (this.alive() && this.reward()?.status === 'PENDING') {
      this.pollExhausted.set(true);
    }
  }

  private isTransient(error: unknown): boolean {
    const status = httpStatusOf(error);
    return status === 0 || status === 408 || status === 429 || (status !== null && status >= 500);
  }

  private setPhase(phase: Phase): void {
    this.phase.set(phase);
    this.statusKey.set('chestGame.' + phase);
  }

  private alive(): boolean {
    return !this.destroyRef.destroyed && this.open();
  }

  /** Pauses `ms`; animation pauses collapse under reduced motion, network intervals (`animated = false`) do not. */
  private wait(ms: number, animated = true): Promise<void> {
    return new Promise(resolve => {
      const timer = setTimeout(
        () => {
          this.timers.delete(timer);
          resolve();
        },
        animated && this.reducedMotion ? 0 : ms,
      );
      this.timers.add(timer);
    });
  }
}
