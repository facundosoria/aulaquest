import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';

import { ItemKind } from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../core/i18n';
import { ChestRarity, ChestStudentPrize, OrderChestReward } from '../../data-access/chest.models';
import { chestPrizeKind, chestPrizeLabel } from '../../data-access/chest-prize-display';
import { itemIconColorOf } from '../../data-access/item-icon';
import { ItemArtComponent } from '../item-art/item-art.component';
import { chestRarityClass } from '../chest-rarity/chest-rarity';

export interface ChestSpinRound {
  readonly winner: OrderChestReward | ChestStudentPrize;
  readonly nonce: number;
}

export interface RouletteTile {
  readonly name: string;
  readonly rarity: ChestRarity;
  /** Sprite of the prize: its item type's, `coin` for a coins prize or `xp` for an XP prize. */
  readonly kind: ItemKind;
  readonly iconShape?: number | null;
  readonly iconVariant?: string | null;
}

export const ROULETTE_TILES = 60;
export const ROULETTE_WINNER_INDEX = 50;
/**
 * Art of the tile the strip stops on, under the marker: the won prize takes off from it on its
 * flight to the wallet, so the flight follows the roulette wherever the layout places it.
 */
export const ROULETTE_WINNER_ART = '[data-roulette-winner] app-item-art';
export const ROULETTE_TILE_WIDTH = 160;
export const ROULETTE_TILE_GAP = 8;
export const ROULETTE_SPIN_DURATION_MS = 3000;
/** Speed of the endless spin shown while the draw is still pending. */
export const ROULETTE_WAIT_SPEED_PX_S = 900;

function prefersReducedMotion(): boolean {
  return (
    typeof window !== 'undefined' &&
    typeof window.matchMedia === 'function' &&
    window.matchMedia('(prefers-reduced-motion: reduce)').matches
  );
}

function sameTiles(a: readonly RouletteTile[], b: readonly RouletteTile[]): boolean {
  return (
    a.length === b.length &&
    a.every(
      (tile, i) =>
        tile.name === b[i].name &&
        tile.rarity === b[i].rarity &&
        tile.kind === b[i].kind &&
        tile.iconShape === b[i].iconShape &&
        tile.iconVariant === b[i].iconVariant,
    )
  );
}

function toRouletteTile(prize: ChestStudentPrize | OrderChestReward, i18n: I18nPort): RouletteTile {
  return {
    name: chestPrizeLabel(prize, 'rewardName' in prize ? prize.rewardName : prize.name, i18n),
    rarity: prize.rarity,
    kind: chestPrizeKind(prize),
    iconShape: prize.iconShape,
    iconVariant: prize.iconVariant,
  };
}

/**
 * Keydrop-style horizontal prize roulette for chest openings.
 * Displays a strip of potential prizes and slides to decelerate exactly on the winning prize.
 * While `waiting` (the draw is pending) the strip loops endlessly; when the `round` arrives it
 * decelerates from wherever it is. Respects `prefers-reduced-motion`: no loop, and it skips the
 * animation directly to the result.
 */
@Component({
  selector: 'app-chest-roulette',
  imports: [ItemArtComponent],
  template: `
    <div
      #track
      class="roulette tpi-card tpi-studs"
      [class.spinning]="spinning()"
      [class.looping]="looping()"
    >
      <span class="marker" aria-hidden="true"></span>
      <ol
        #strip
        class="strip"
        aria-hidden="true"
        [style.--cycle]="cycleWidth() + 'px'"
        [style.--wait-duration]="cycleWidth() / waitSpeed + 's'"
        [style.transform]="'translateX(' + offset() + 'px)'"
        [style.transition]="animate() ? transition : 'none'"
        (transitionend)="finish()"
      >
        @for (tile of tiles(); track $index) {
          <li
            [class]="'tile ' + rarityClass(tile.rarity)"
            [attr.data-roulette-winner]="$index === winnerIndex ? '' : null"
          >
            <app-item-art
              [kind]="tile.kind"
              [tier]="tile.iconShape ?? 1"
              [color]="iconVariant(tile.iconVariant)"
              [size]="64"
            />
            <span class="tile-name" [title]="tile.name">{{ tile.name }}</span>
          </li>
        }
      </ol>
    </div>
  `,
  styleUrl: './chest-roulette.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChestRouletteComponent {
  private readonly track = viewChild.required<ElementRef<HTMLElement>>('track');
  private readonly i18n = inject(I18nPort);

  readonly prizes = input.required<readonly ChestStudentPrize[]>();
  readonly round = input<ChestSpinRound | null>(null);
  /** The draw is still pending: keep the strip looping until the `round` arrives. */
  readonly waiting = input(false);
  readonly stopped = output<OrderChestReward | ChestStudentPrize>();

  protected readonly transition = `transform ${ROULETTE_SPIN_DURATION_MS}ms cubic-bezier(0.08, 0.6, 0.12, 1)`;
  protected readonly waitSpeed = ROULETTE_WAIT_SPEED_PX_S;
  protected readonly winnerIndex = ROULETTE_WINNER_INDEX;
  protected readonly tiles = signal<readonly RouletteTile[]>([]);
  protected readonly offset = signal(0);
  protected readonly animate = signal(false);
  protected readonly spinning = signal(false);
  protected readonly looping = signal(false);
  /** One full pass of the prizes: the strip repeats them, so looping by this much is seamless. */
  protected readonly cycleWidth = computed(
    () => this.prizes().length * (ROULETTE_TILE_WIDTH + ROULETTE_TILE_GAP),
  );

  private readonly strip = viewChild.required<ElementRef<HTMLElement>>('strip');
  private readonly activeWinner = computed(() => this.round()?.winner ?? null);
  private spunRound: ChestSpinRound | null = null;
  /**
   * Tiles of the possible prizes. A reload that brings the same prizes keeps the same value, so
   * the strip is not rebuilt: rebuilding after the spin sent it back to the start and left the
   * marker over a tile that was not the winner.
   */
  private readonly prizeTiles = computed(
    () => this.prizes().map(p => toRouletteTile(p, this.i18n)),
    {
      equal: sameTiles,
    },
  );

  constructor() {
    effect(() => {
      const prizeTiles = this.prizeTiles();
      untracked(() => {
        this.animate.set(false);
        this.offset.set(0);
        this.tiles.set(this.buildStrip(prizeTiles));
      });
    });

    // One effect for both inputs: the round must be handled before `looping` is switched off, so
    // the spin can read where the loop currently is.
    effect(() => {
      const round = this.round();
      const waiting = this.waiting();
      untracked(() => {
        if (round) {
          if (round === this.spunRound) return;
          this.spunRound = round;
          this.spin(round.winner);
          return;
        }
        this.spunRound = null;
        this.looping.set(waiting && this.cycleWidth() > 0 && !prefersReducedMotion());
      });
    });
  }

  protected finish(): void {
    if (!this.spinning()) return;
    this.spinning.set(false);
    this.animate.set(false);
    const winner = this.activeWinner();
    if (winner) {
      this.stopped.emit(winner);
    }
  }

  protected rarityClass(rarity: ChestRarity): string {
    return chestRarityClass(rarity);
  }

  protected readonly iconVariant = itemIconColorOf;

  private spin(winner: OrderChestReward | ChestStudentPrize): void {
    const strip = this.buildStrip(this.prizeTiles());
    const winningTile = toRouletteTile(winner, this.i18n);

    const fullStrip = strip.map((tile, index) =>
      index === ROULETTE_WINNER_INDEX ? winningTile : tile,
    );
    this.tiles.set(fullStrip);
    this.animate.set(false);
    // Take over from the loop where it is, so the strip decelerates without a jump.
    this.offset.set(this.looping() ? this.currentOffset() : 0);
    this.looping.set(false);
    this.spinning.set(true);

    const width = this.track().nativeElement.clientWidth || 800;
    const target = -(
      ROULETTE_WINNER_INDEX * (ROULETTE_TILE_WIDTH + ROULETTE_TILE_GAP) +
      ROULETTE_TILE_WIDTH / 2 -
      width / 2
    );

    if (prefersReducedMotion()) {
      this.offset.set(target);
      this.finish();
      return;
    }

    requestAnimationFrame(() => {
      requestAnimationFrame(() => {
        this.animate.set(true);
        this.offset.set(target);
      });
    });
  }

  /** The strip's on-screen X while the CSS loop runs (0 where the engine cannot report it). */
  private currentOffset(): number {
    if (typeof DOMMatrixReadOnly === 'undefined') return 0;
    return new DOMMatrixReadOnly(getComputedStyle(this.strip().nativeElement).transform).m41;
  }

  private buildStrip(prizeTiles: readonly RouletteTile[]): RouletteTile[] {
    if (prizeTiles.length === 0) return [];
    return Array.from(
      { length: ROULETTE_TILES },
      (_, index) => prizeTiles[index % prizeTiles.length],
    );
  }
}
