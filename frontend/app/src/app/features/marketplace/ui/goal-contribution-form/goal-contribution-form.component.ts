import {
  ChangeDetectionStrategy,
  Component,
  DOCUMENT,
  computed,
  inject,
  input,
  linkedSignal,
  output,
  untracked,
  viewChild,
} from '@angular/core';

import { GenericButton, GenericIcon, GenericInput, GenericItemIcon } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { formatCoinAmount } from '../../data-access/coin-amount.format';
import { GoalStudentView } from '../../data-access/course-goals-student.models';
import { goalProgressPercentLabel } from '../../data-access/goal-student-display';
import {
  clampContribution,
  contributionAmountError,
  contributionBlockReason,
  contributionCap,
  fixedContribution,
  minimumApplies,
} from '../../data-access/goal-contribution-rules';

const CONTRIBUTE = 'marketplace.goals.student.contribute';
/** Coins the stepper moves the amount by. */
const STEP = 50;
/** Quick amounts besides the minimum and what is missing, as the prototype offers them. */
const QUICK_AMOUNTS: readonly number[] = [100, 250, 500];

/** One quick amount: the minimum, a round figure, or everything that is missing. */
interface QuickChip {
  readonly kind: 'minimum' | 'amount' | 'rest';
  readonly value: number;
}

/**
 * Contribution panel of a collective goal (US-9481, Taiga #9568). In free mode it has a stepper
 * and quick amounts, clamps what the student types to `min(remaining allowance, missing)` (D6) and
 * checks the first-contribution minimum (D14); in fixed mode it shows the quota, or what is missing
 * (D8). Both modes preview where the goal and the balance would stand. It never sends anything: it
 * only asks to contribute, and the page opens the mandatory confirmation (D7).
 */
@Component({
  selector: 'app-goal-contribution-form',
  imports: [GenericIcon, GenericItemIcon, GenericButton, GenericInput, TPipe],
  template: `
    @if (blockReason(); as reason) {
      <p class="blocked">
        <generic-icon name="lock" [size]="16" />
        {{
          'marketplace.goals.student.contribute.blocked.' + reason
            | t: { available: availableText() }
        }}
      </p>
    } @else {
      <form class="contribution" novalidate (submit)="onSubmit($event)">
        @if (goal().contributionMode === 'FREE') {
          <span id="goal-how-much" class="how-much">
            {{ 'marketplace.goals.student.contribute.howMuch' | t }}
          </span>
          <div class="stepper" role="group" aria-labelledby="goal-how-much">
            <generic-button
              variant="secondary"
              iconOnly
              [ariaLabel]="'marketplace.goals.student.contribute.decrease' | t"
              [disabled]="busy() || !canDecrease()"
              (click)="adjust(-1)"
            >
              <generic-icon name="minus" [size]="16" />
            </generic-button>
            <generic-input
              class="amount tpi-num"
              type="number"
              [stepper]="false"
              inputmode="numeric"
              align="center"
              [unit]="'marketplace.goals.student.contribute.unit' | t"
              [label]="'marketplace.goals.student.contribute.amountLabel' | t"
              [labelHidden]="true"
              [required]="true"
              [min]="1"
              [max]="cap()"
              [step]="1"
              [value]="raw()"
              [hint]="hint()"
              [error]="errorText()"
              [disabled]="busy()"
              (valueChange)="onTyped($event)"
            />
            <generic-button
              variant="secondary"
              iconOnly
              [ariaLabel]="'marketplace.goals.student.contribute.increase' | t"
              [disabled]="busy() || !canIncrease()"
              (click)="adjust(1)"
            >
              <generic-icon name="plus" [size]="16" />
            </generic-button>
          </div>

          <div
            class="quick"
            role="group"
            [attr.aria-label]="'marketplace.goals.student.contribute.quickLabel' | t"
          >
            @for (chip of quickAmounts(); track chip.kind + chip.value) {
              <generic-button
                size="sm"
                [variant]="amount() === chip.value ? 'primary' : 'ghost'"
                [disabled]="busy()"
                (click)="pick(chip.value)"
              >
                {{
                  chip.kind === 'amount'
                    ? coins(chip.value)
                    : ('marketplace.goals.student.contribute.' + chip.kind
                      | t: { n: coins(chip.value) })
                }}
              </generic-button>
            }
          </div>
        } @else if (fixed(); as quota) {
          <p class="fixed-amount">
            <span>
              {{
                (quota.isRemainder
                  ? 'marketplace.goals.student.contribute.fixedRemainderLabel'
                  : 'marketplace.goals.student.contribute.fixedLabel'
                ) | t
              }}
            </span>
            <strong class="tpi-num">
              <generic-item-icon kind="coin" [size]="16" aria-hidden="true" />
              {{ coins(quota.amount) }}
            </strong>
          </p>
        }

        @if (previewText(); as preview) {
          <p class="preview" role="status">
            <generic-icon name="trending-up" [size]="14" aria-hidden="true" />
            {{ preview }}
          </p>
        }

        <generic-button type="submit" variant="primary" size="lg" block [disabled]="busy()">
          {{ submitLabel() }}
        </generic-button>
        <p class="note">
          {{
            (goal().onFailure === 'FORFEIT'
              ? 'marketplace.goals.student.contribute.forfeitNote'
              : 'marketplace.goals.student.contribute.refundNote'
            ) | t
          }}
        </p>
      </form>
    }
  `,
  styleUrl: './goal-contribution-form.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GoalContributionFormComponent {
  private readonly i18n = inject(I18nPort);
  private readonly document = inject(DOCUMENT);

  readonly goal = input.required<GoalStudentView>();
  /** True while a contribution is being sent: the action stays disabled (no double contribution). */
  readonly busy = input(false);
  /** Coins the student has available; `null` or `undefined` while unknown, which adds no cap. */
  readonly available = input<number | null | undefined>();
  /** Amount the student asked to contribute; the page must confirm it before sending (D7). */
  readonly contributeRequested = output<number>();

  private readonly amountInput = viewChild(GenericInput);

  /**
   * The goal on screen, as a value that only changes with another goal. A `linkedSignal` runs its
   * computation whenever its source function is notified, without comparing the result: reading
   * `goal()` directly would reset the draft on every reload of the same goal (a new object).
   */
  private readonly goalId = computed(() => this.goal().goalId);
  /** What bounds the amount: when it changes, a previous "lowered to" notice no longer applies. */
  private readonly limits = computed(
    () => `${this.goalId()}:${this.goal().myContribution.remainingAllowance}:${this.available()}`,
  );

  /** Text of the free-mode field; it starts at a usual amount for every goal. */
  readonly raw = linkedSignal<number, string>({
    source: this.goalId,
    computation: () => this.defaultAmount(),
  });
  /** The amount the last value was lowered to, to tell the student why it changed. */
  private readonly clampedTo = linkedSignal<string, number | null>({
    source: this.limits,
    computation: () => null,
  });
  /** Errors show up after the first submit, not while the student is still typing. */
  private readonly submitted = linkedSignal<number, boolean>({
    source: this.goalId,
    computation: () => false,
  });

  readonly cap = computed(() => contributionCap(this.goal(), this.available()));
  /** The least a free-mode amount can be: the first-contribution minimum, otherwise one coin. */
  readonly minimum = computed(() =>
    minimumApplies(this.goal()) ? (this.goal().minContribution ?? 1) : 1,
  );
  /** Coins the goal still lacks. */
  private readonly missing = computed(() =>
    Math.max(0, this.goal().targetAmount - this.goal().confirmedAmount),
  );
  /** The quota is never cut down to the balance: a balance that falls short blocks instead. */
  readonly fixed = computed(() => fixedContribution(this.goal()));
  /** The balance for the blocking message, in whole coins. */
  readonly availableText = computed(() =>
    this.coins(Math.max(0, Math.floor(this.available() ?? 0))),
  );
  readonly blockReason = computed(() => {
    const reason = contributionBlockReason(this.goal(), this.available());
    // A closed goal already explains itself in the page callout.
    return reason === 'notOpen' ? null : reason;
  });

  /** Whole coins that would be contributed, or `null` while there is no valid amount. */
  readonly amount = computed<number | null>(() =>
    this.goal().contributionMode === 'FIXED'
      ? (this.fixed()?.amount ?? null)
      : clampContribution(this.raw(), this.goal(), this.available()).amount,
  );

  private readonly error = computed(() =>
    this.goal().contributionMode === 'FREE'
      ? contributionAmountError(this.amount(), this.goal())
      : null,
  );

  readonly errorText = computed(() => {
    this.i18n.lang();
    const error = this.error();
    if (!this.submitted() || !error) return '';
    return this.i18n.t(`${CONTRIBUTE}.errors.${error}`, {
      min: this.coins(this.goal().minContribution ?? 0),
    });
  });

  /** A coin amount grouped by thousands in the active language ("10.000"). */
  coins(amount: number): string {
    return formatCoinAmount(this.i18n, amount);
  }

  /** The amount a goal starts at: 100 coins, or the minimum, or the most that can be put in. */
  private defaultAmount(): string {
    const goal = untracked(() => this.goal());
    if (goal.contributionMode !== 'FREE') return '';
    const cap = contributionCap(
      goal,
      untracked(() => this.available()),
    );
    const minimum = minimumApplies(goal) ? (goal.minContribution ?? 1) : 1;
    return cap > 0 ? String(Math.min(cap, Math.max(minimum, 100))) : '';
  }

  /** Quick amounts the student can still pick, as the prototype offers them. */
  readonly quickAmounts = computed((): QuickChip[] => {
    const minimum = this.minimum();
    const cap = this.cap();
    const missing = this.missing();
    const chips: QuickChip[] = cap >= minimum ? [{ kind: 'minimum', value: minimum }] : [];
    for (const value of QUICK_AMOUNTS) {
      if (value > minimum && value < missing && value <= cap) chips.push({ kind: 'amount', value });
    }
    if (missing > minimum && missing <= cap) chips.push({ kind: 'rest', value: missing });
    return chips;
  });

  readonly canDecrease = computed(() => (this.amount() ?? this.minimum()) > this.minimum());
  readonly canIncrease = computed(() => (this.amount() ?? 0) < this.cap());

  /** Where the goal and the balance would stand after contributing the amount of the panel. */
  readonly previewText = computed(() => {
    this.i18n.lang();
    const amount = this.error() ? null : this.amount();
    const goal = this.goal();
    if (amount === null || goal.targetAmount <= 0) return '';
    const after = goal.confirmedAmount + amount;
    const rawPercent = Math.min(100, Math.floor((after * 100) / goal.targetAmount));
    const percent = goalProgressPercentLabel(after, goal.targetAmount, rawPercent);
    const available = this.available();
    return available == null
      ? this.i18n.t(`${CONTRIBUTE}.previewGoal`, { percent })
      : this.i18n.t(`${CONTRIBUTE}.preview`, {
          percent,
          left: this.coins(Math.max(0, Math.floor(available) - amount)),
        });
  });

  readonly hint = computed(() => {
    this.i18n.lang();
    const clamped = this.clampedTo();
    if (clamped !== null)
      return this.i18n.t(`${CONTRIBUTE}.clamped`, { amount: this.coins(clamped) });
    const cap = this.coins(this.cap());
    return minimumApplies(this.goal())
      ? this.i18n.t(`${CONTRIBUTE}.amountHintMinimum`, {
          min: this.coins(this.goal().minContribution ?? 0),
          cap,
        })
      : this.i18n.t(`${CONTRIBUTE}.amountHint`, { cap });
  });

  readonly submitLabel = computed(() => {
    this.i18n.lang();
    if (this.busy()) return this.i18n.t(`${CONTRIBUTE}.submitting`);
    const amount = this.error() ? null : this.amount();
    return amount
      ? this.i18n.t(`${CONTRIBUTE}.submitAmount`, { amount: this.coins(amount) })
      : this.i18n.t(`${CONTRIBUTE}.submit`);
  });

  /** Moves the amount a step up or down, between the minimum and what can be put in. */
  adjust(direction: 1 | -1): void {
    const next = Math.min(
      this.cap(),
      Math.max(this.minimum(), (this.amount() ?? this.minimum()) + direction * STEP),
    );
    this.pick(next);
  }

  /** Puts a quick amount in the field. */
  pick(value: number): void {
    const text = String(value);
    this.writeAmount(text);
    this.clampedTo.set(null);
  }

  /** Keeps the visible kit field in sync when the amount is clamped during its input event. */
  private writeAmount(value: string): void {
    this.raw.set(value);
    const amountInput = this.amountInput();
    if (!amountInput) return;
    amountInput.value.set(value);
    const nativeInput = this.document.getElementById(
      amountInput.inputId,
    ) as HTMLInputElement | null;
    if (nativeInput) nativeInput.value = value;
  }

  /** Clamps what the student typed and writes the clamped value back into the field. */
  onTyped(value: string): void {
    const result = clampContribution(value, this.goal(), this.available());
    if (result.clamped && result.amount !== null) {
      const text = String(result.amount);
      // The field keeps its own value while its input event is in flight: rewrite it so the
      // student sees the real amount.
      this.writeAmount(text);
      this.clampedTo.set(result.amount);
      return;
    }
    this.raw.set(value);
    this.clampedTo.set(null);
  }

  onSubmit(event: Event): void {
    event.preventDefault();
    if (this.busy() || this.blockReason()) return;
    this.submitted.set(true);
    const amount = this.amount();
    if (this.error() || amount === null) {
      this.focusAmount();
      return;
    }
    this.contributeRequested.emit(amount);
  }

  /** Moves the focus to the amount field, e.g. when the form comes back after a status. */
  focusAmount(): void {
    const id = this.amountInput()?.inputId;
    if (id) this.document.getElementById(id)?.focus();
  }

  /** Clears the draft after a contribution status that is not an error. */
  clearAmount(): void {
    const text = this.defaultAmount();
    this.writeAmount(text);
    this.submitted.set(false);
    this.clampedTo.set(null);
  }
}
