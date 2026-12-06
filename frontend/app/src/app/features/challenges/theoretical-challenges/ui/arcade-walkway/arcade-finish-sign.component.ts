import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  input,
  output,
  signal,
} from '@angular/core';

import { GenericButtonStyle, GenericIcon, GenericItemIcon } from '@2026-p4-fe/ui';

import { TPipe } from '../../../../../core/i18n';
import { EconomicBlockStatus } from '../../../data-access/attempt-economic-breakdown.models';
import { ArcadeSpaceFrameComponent } from './arcade-space-frame.component';
import { ArcadeMeadowFrameComponent } from './arcade-meadow-frame.component';
import { ArcadePirateFrameComponent } from './arcade-pirate-frame.component';
import { ArcadeSignButtonComponent } from './arcade-sign-button.component';
import { isPlaqueScene } from './arcade-sign-scene';
import { ArcadeSignTitleComponent } from './arcade-sign-title.component';
import { AttemptSettlementStep } from '../../data-access/attempt-settlement.service';
import {
  AttemptItemsView,
  itemsNoteKey,
  itemsWaitExpired,
  lifeOutcomeWithItems,
} from '../../data-access/attempt-summary';
import { itemRowsOf, noGainOf } from '../../data-access/item-rows';

/** How long the amount of coins takes to count up from 0 to the prize. */
export const COIN_COUNT_MS = 1600;

/** Tick of the count; coarse on purpose, the digits of a pixel sign do not need more. */
const COUNT_TICK_MS = 50;

@Component({
  selector: 'section[arcadeFinishSign]',
  imports: [
    GenericButtonStyle,
    GenericIcon,
    GenericItemIcon,
    TPipe,
    ArcadePirateFrameComponent,
    ArcadeMeadowFrameComponent,
    ArcadeSpaceFrameComponent,
    ArcadeSignButtonComponent,
    ArcadeSignTitleComponent,
  ],
  templateUrl: './arcade-finish-sign.component.html',
  styleUrl: './arcade-finish-sign.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    '[attr.data-scene]': 'scene()',
    '[class.plaque]': 'plaque()',
  },
})
export class ArcadeFinishSignComponent {
  /** Art-backed panels share institutional button sizes and their scene's palette. */
  readonly themedActions = input(false);
  /** The key of the scene, which the skins of the board, its title and its buttons follow. */
  readonly scene = input<string | null>(null);
  readonly pirate = input(false);
  readonly meadow = input(false);
  readonly space = input(false);
  readonly emptySubmission = input(false);
  readonly score = input.required<number>();
  readonly total = input.required<number>();
  readonly grade = input<string | null>(null);
  /** The attempt waits for the professor to grade some answers: no grade yet, only what was corrected. */
  readonly awaitingReview = input(false);
  /** How many answers the professor still has to grade; only said while the attempt is under review. */
  readonly pendingCount = input(0);
  /** Whether the attempt's course is known, which the way out then leads back to; else it leads home. */
  readonly hasCourse = input(false);
  /**
   * What the delivery changed in the account: while it is calculated the sign says so, and once it
   * came in the coins count up to the prize, with the rain of coins over the scene.
   */
  readonly reward = input<AttemptSettlementStep | null>(null);
  /**
   * The items the attempt consumed, the same read the classic summary draws; null when the summary
   * could not be read, so the sign says the items are unknown instead of "none".
   */
  readonly items = input<AttemptItemsView | null>(null);
  /** The summary of the items is still being read. */
  readonly itemsLoading = input(false);
  /**
   * Whether the professor shows the correction: when not, the sign gives the reward only, with no
   * grade, no score and no way to the answers.
   */
  readonly correctionVisible = input(true);
  /**
   * The submitted answers can be read even with the correction withheld (an attempt that did not
   * pass): the sign then shows the grade and the way to the answers, without the score.
   */
  readonly answersVisible = input(false);
  readonly detail = output<void>();
  /** "Ver resumen": the summary of the attempt under the scene, its items first. */
  readonly summary = output<void>();
  readonly back = output<void>();

  /** The coins shown now: they climb from 0 to the prize while the rain falls. */
  /** The desert, the city, the cemetery and the snow hang a plaque instead of a board. */
  protected readonly plaque = computed(() => isPlaqueScene(this.scene()));
  protected readonly shownCoins = signal(0);

  /** Whether the prize is still being calculated (correction or movements pending). */
  protected readonly calculating = computed(() => {
    const kind = this.reward()?.kind;
    return kind === 'correcting' || kind === 'settling';
  });

  /** The wait for the items ran out: the note stops saying they are being confirmed. */
  private readonly waitExpired = itemsWaitExpired(this.calculating);

  /** The note under the items: "still confirming" only while the attempt has no final result. */
  protected readonly pendingNote = computed(() =>
    itemsNoteKey(this.items(), this.calculating(), this.waitExpired()),
  );

  /** The coins won; null when unknown/unconfirmed, 0 when failed or confirmed 0. */
  protected readonly coinsWon = computed<number | null>(() => {
    const step = this.reward();
    if (!step) return 0;
    if (step.kind === 'settled') {
      if (!step.passed) return 0;
      if (step.coinsStatus === 'UNKNOWN' || step.coinsStatus === 'PENDING' || step.coins == null) {
        return null;
      }
      return step.coins;
    }
    if (step.kind === 'timeout') {
      if (step.coinsStatus === 'CONFIRMED' && step.coins != null) {
        return step.verdict === 'passed' ? step.coins : 0;
      }
      if (step.coinsStatus === 'UNKNOWN' || step.coinsStatus === 'PENDING') {
        return null;
      }
    }
    return 0;
  });

  /** The lives lost or won; null when unknown/unconfirmed, 0 when confirmed 0. */
  protected readonly livesChange = computed<number | null>(() => {
    const step = this.reward();
    if (!step) return 0;
    if (step.kind === 'settled') {
      if (step.livesStatus === 'UNKNOWN' || step.livesStatus === 'PENDING' || step.lives == null) {
        return null;
      }
      return step.lives;
    }
    if (step.kind === 'timeout') {
      if (step.livesStatus === 'CONFIRMED' && step.livesDelta != null) {
        return step.livesDelta;
      }
      if (step.livesStatus === 'UNKNOWN' || step.livesStatus === 'PENDING') {
        return null;
      }
    }
    return 0;
  });

  /** The experience Motor awarded; null when absent so no chip says "+0". */
  protected readonly xpWon = computed<number | null>(() => {
    const step = this.reward();
    if (step?.kind === 'settled' || step?.kind === 'timeout') {
      return step.xp ?? null;
    }
    return 0;
  });

  /** Wording key for an unknown/unconfirmed coins block, matching the reward card. */
  protected readonly coinsUnknownKey = computed(() => {
    const step = this.reward();
    const status =
      step?.kind === 'settled' || step?.kind === 'timeout' || step?.kind === 'nothing'
        ? step.coinsStatus
        : undefined;
    // Coins that cannot be determined (a historical reversal) will not arrive later.
    if (status === 'UNKNOWN') return 'attemptResult.reward.coins.unavailable';
    return this.statusTextKey(status);
  });

  /** Wording key for an unknown/unconfirmed lives block, matching the reward card. */
  protected readonly livesUnknownKey = computed(() => {
    const step = this.reward();
    const status =
      step?.kind === 'settled' || step?.kind === 'timeout' || step?.kind === 'nothing'
        ? step.livesStatus
        : undefined;
    return this.statusTextKey(status);
  });

  /** The consumed items, with the sentence of what each did, as the classic summary words them. */
  protected readonly itemRows = computed(() => {
    const step = this.reward();
    const consumed = this.items()?.consumed ?? [];
    // Any final answer says what the shield did: an attempt with nothing else to move ends `nothing`.
    const final =
      step?.kind === 'settled' || step?.kind === 'nothing' || step?.kind === 'timeout'
        ? step
        : null;
    const shielded =
      !!final?.lifeOutcome &&
      !!final.verdict &&
      lifeOutcomeWithItems(final.lifeOutcome, final.verdict, consumed) === 'shielded';
    return itemRowsOf(consumed, shielded, final ? noGainOf(final) : undefined);
  });

  /** Motor's settlement could not tell which items were used: the sign says so, not "unavailable". */
  protected readonly itemsUnverifiable = computed(() => {
    const step = this.reward();
    return (
      (step?.kind === 'settled' || step?.kind === 'nothing' || step?.kind === 'timeout') &&
      step.itemsStatus === 'UNKNOWN'
    );
  });

  /**
   * The items are known to be none: the sign says only that the student entered without items, with
   * no list title above it. Anything unknown, loading or pending keeps the title and its note.
   */
  protected readonly itemsKnownEmpty = computed(() => {
    const items = this.items();
    return (
      items !== null &&
      !items.pending &&
      !this.itemsLoading() &&
      !this.itemsUnverifiable() &&
      this.itemRows().length === 0
    );
  });

  constructor() {
    effect(onCleanup => {
      const target = this.coinsWon();
      const reduced =
        typeof window.matchMedia === 'function' &&
        window.matchMedia('(prefers-reduced-motion: reduce)').matches;
      if (target === null || target <= 0 || reduced) {
        this.shownCoins.set(target ?? 0);
        return;
      }
      const startedAt = Date.now();
      this.shownCoins.set(0);
      const timer = setInterval(() => {
        const progress = Math.min(1, (Date.now() - startedAt) / COIN_COUNT_MS);
        this.shownCoins.set(Math.round(target * progress));
        if (progress >= 1) clearInterval(timer);
      }, COUNT_TICK_MS);
      onCleanup(() => clearInterval(timer));
    });
  }

  /**
   * Formats a change with its sign, e.g. "+50" or "-1".
   * @param value the signed amount
   * @returns the amount with an explicit sign for gains
   */
  protected signed(value: number): string {
    return value > 0 ? `+${value}` : `${value}`;
  }

  private statusTextKey(status: EconomicBlockStatus | undefined): string {
    if (status === 'UNKNOWN') return 'attemptResult.reward.notVerifiable';
    if (status === 'PENDING') return 'attemptResult.reward.confirming';
    return 'attemptResult.reward.notConfirmed';
  }
}
