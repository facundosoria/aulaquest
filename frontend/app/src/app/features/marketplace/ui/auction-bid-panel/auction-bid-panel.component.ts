import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericCheckbox,
  GenericIcon,
  GenericInput,
  GenericItemIcon,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { CodeFieldDirective } from '../../../../core/ui/code-field/code-field.directive';
import {
  auctionView,
  bidStep,
  isFinalPhase,
  maxBid,
  minBid,
  myBidState,
} from '../../data-access/auction-bid-rules';
import { formatCoinAmount } from '../../data-access/coin-amount.format';
import { StudentAuctionItem } from '../../data-access/course-auctions-student.models';
import { parseMarketDateTime } from '../../data-access/offer-publication';
import { DIGIT_CHAR, MARKET_FIELD_LENGTH } from '../../data-access/market-input-limits';

const KEY = 'marketplace.studentAuctions.';

/** Quick amounts: this many steps over the minimum bid. */
const QUICK_STEPS: readonly number[] = [2, 5, 10];
/** A blind auction has no increment, so its quick amounts count in tens. */
const BLIND_QUICK_STEP = 10;

/**
 * The "Pujar" panel of an auction: what the student has and what leads, the amount (stepper and
 * quick amounts), what is left after the bid, the notices of the mode and the send button. It
 * validates the amount against the minimum and the balance and emits the bid; the page sends it.
 * A blind auction asks for an acknowledgement first and lets the student withdraw the bid.
 */
@Component({
  selector: 'app-auction-bid-panel',
  imports: [
    CodeFieldDirective,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericCheckbox,
    GenericIcon,
    GenericInput,
    GenericItemIcon,
    TPipe,
  ],
  template: `
    <section class="panel" aria-labelledby="bid-panel-title">
      <h3 id="bid-panel-title" class="eyebrow">
        {{ 'marketplace.studentAuctions.bidPanel.title' | t }}
      </h3>

      @if (isClosed()) {
        <p class="note">{{ 'marketplace.studentAuctions.bidPanel.closedNotice' | t }}</p>
      } @else {
        @if (isExcluded()) {
          <generic-callout tone="warning" density="compact" [live]="false">
            {{ 'marketplace.studentAuctions.bidPanel.excludedNotice' | t }}
          </generic-callout>
        } @else if (isRefundPending()) {
          <generic-callout tone="info" density="compact" [live]="false">
            {{ 'marketplace.studentAuctions.bidPanel.refundPendingNotice' | t }}
          </generic-callout>
        } @else if (blind()) {
          <generic-callout tone="warning" density="compact" [live]="false">
            {{ 'marketplace.studentAuctions.bidPanel.blindWarning' | t }}
          </generic-callout>
        } @else {
          <p class="note">{{ 'marketplace.studentAuctions.reservedNote' | t }}</p>
        }

        <dl class="tiles">
          <div class="tile" [attr.data-flash]="flash().has('leader') ? 'true' : null">
            <dt>{{ 'marketplace.studentAuctions.bidPanel.leaderBid' | t }}</dt>
            @if (
              view() === 'VISIBLE' && auction().bestBid !== null && auction().bestBid !== undefined
            ) {
              <dd class="tpi-num">
                <generic-item-icon kind="coin" [size]="14" aria-hidden="true" />
                {{ leaderText() }}
              </dd>
            } @else {
              <dd class="hidden">{{ leaderText() }}</dd>
            }
          </div>
          <div class="tile">
            <dt>{{ 'marketplace.studentAuctions.bidPanel.available' | t }}</dt>
            <dd class="tpi-num">
              <generic-item-icon kind="coin" [size]="14" aria-hidden="true" />
              {{ availableText() }}
            </dd>
          </div>
        </dl>

        @if (isLocked()) {
          <p class="note">{{ 'marketplace.studentAuctions.lockedFinal' | t }}</p>
        } @else {
          <div class="form">
            <span id="bid-how-much" class="how-much">
              {{ 'marketplace.studentAuctions.bidPanel.howMuch' | t }}
            </span>
            <div class="stepper" role="group" aria-labelledby="bid-how-much">
              <button
                genericButton
                type="button"
                variant="secondary"
                iconOnly
                [attr.aria-label]="'marketplace.studentAuctions.decreaseBid' | t"
                [disabled]="!canDecrease()"
                (click)="adjustAmount(-1)"
              >
                <generic-icon name="minus" [size]="16" />
              </button>
              <generic-input
                name="bid-amount"
                type="text"
                inputmode="numeric"
                class="tpi-num amount-input"
                [appCodeField]="digitChar"
                [maxlength]="bidLength"
                align="center"
                [unit]="'marketplace.studentAuctions.bidPanel.unit' | t"
                [label]="'marketplace.studentAuctions.amountLabel' | t"
                [labelHidden]="true"
                [ariaLabel]="'marketplace.studentAuctions.amountLabel' | t"
                [value]="amount()"
                [placeholder]="String(minimum())"
                [disabled]="isSubmitting() || isBlocked()"
                (valueChange)="amount.set($event)"
              />
              <button
                genericButton
                type="button"
                variant="secondary"
                iconOnly
                [attr.aria-label]="'marketplace.studentAuctions.increaseBid' | t"
                [disabled]="!canIncrease()"
                (click)="adjustAmount(1)"
              >
                <generic-icon name="plus" [size]="16" />
              </button>
            </div>

            <div
              class="quick"
              role="group"
              [attr.aria-label]="'marketplace.studentAuctions.bidPanel.quickLabel' | t"
            >
              <generic-button
                size="sm"
                [variant]="amountValue() === minimum() ? 'primary' : 'ghost'"
                [disabled]="isSubmitting() || isBlocked()"
                (click)="amount.set(String(minimum()))"
              >
                {{ 'marketplace.studentAuctions.bidPanel.minimum' | t: { n: format(minimum()) } }}
              </generic-button>
              @for (chip of quickAmounts(); track chip.extra) {
                <generic-button
                  size="sm"
                  [variant]="amountValue() === chip.total ? 'primary' : 'ghost'"
                  [disabled]="isSubmitting() || isBlocked() || chip.total > (max() ?? chip.total)"
                  (click)="amount.set(String(chip.total))"
                >
                  {{ 'marketplace.studentAuctions.bidPanel.plus' | t: { n: format(chip.extra) } }}
                </generic-button>
              }
            </div>

            <p class="after" [class.is-short]="!!error()" role="status">
              <generic-icon name="coin" [size]="14" aria-hidden="true" />
              {{ error() || afterText() }}
            </p>

            @if (blind()) {
              <generic-checkbox
                [label]="'marketplace.studentAuctions.bidPanel.accept' | t"
                [checked]="accepted()"
                [disabled]="isSubmitting()"
                (checkedChange)="accepted.set($event)"
              />
            }

            <button
              genericButton
              type="button"
              variant="primary"
              size="lg"
              block
              [disabled]="!canSend()"
              (click)="send()"
            >
              {{ submitLabel() }}
            </button>

            @if (canShowWithdraw()) {
              <button
                genericButton
                type="button"
                variant="ghost"
                destructive
                block
                [disabled]="isSubmitting()"
                (click)="withdraw.emit()"
              >
                {{ 'marketplace.studentAuctions.withdraw' | t }}
              </button>
            }
          </div>
        }

        @if (state() === 'OUTBID' && !isExcluded()) {
          <generic-callout tone="warning" density="compact" [live]="false">
            {{ 'marketplace.studentAuctions.bidPanel.outbid' | t }}
          </generic-callout>
        }
        @if (finalPhase()) {
          <p class="note final">{{ 'marketplace.studentAuctions.finalRule' | t }}</p>
        }
      }
    </section>
  `,
  styleUrl: './auction-bid-panel.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AuctionBidPanelComponent {
  private readonly i18n = inject(I18nPort);

  readonly auction = input.required<StudentAuctionItem>();
  /** Current instant in epoch milliseconds. */
  readonly now = input.required<number>();
  /** The student's own bid, when there is one. */
  readonly myBid = input<number | undefined>(undefined);
  /** Coins the student has available, or `null` while unknown (loading or unavailable). */
  readonly balance = input.required<number | null>();
  readonly isSubmitting = input(false);
  readonly isExcluded = input(false);
  /** The withdrawn bid's coins are still on their way back: no new bid until they are. */
  readonly isRefundPending = input(false);
  /** Values that just changed in a background read: `leader` tints the leading bid. */
  readonly flash = input<ReadonlySet<string>>(new Set());

  readonly bid = output<number>();
  readonly withdraw = output<void>();

  protected readonly String = String;
  protected readonly digitChar = DIGIT_CHAR;
  protected readonly bidLength = MARKET_FIELD_LENGTH.bid;

  protected readonly accepted = signal(false);

  protected readonly blind = computed(() => this.auction().mode === 'BLIND');
  protected readonly view = computed(() => auctionView(this.auction(), this.now()));
  protected readonly finalPhase = computed(() => isFinalPhase(this.auction(), this.now()));
  protected readonly state = computed(() => myBidState(this.auction(), this.myBid(), this.now()));
  protected readonly minimum = computed(() => minBid(this.auction(), this.myBid()));
  protected readonly max = computed(() => maxBid(this.balance(), this.myBid()));
  private readonly step = computed(() => bidStep(this.auction()));

  protected readonly isClosed = computed(() => {
    const a = this.auction();
    const endsAt = parseMarketDateTime(a.endsAt)?.getTime();
    return a.status !== 'OPEN' || endsAt === undefined || endsAt <= this.now();
  });

  /** In the final blind phase only who already bid may raise. */
  protected readonly isLocked = computed(() => this.finalPhase() && !this.myBid());

  private readonly notEnough = computed(() => {
    const max = this.max();
    return max !== null && max < this.minimum();
  });

  /**
   * The amount in the field: the minimum by default. When the minimum moves (someone else bid, read
   * in the background), an amount the student typed or picked stays if it still clears the new
   * minimum; only the default, or an amount now too low, follows the minimum.
   */
  protected readonly amount = linkedSignal<{ blocked: boolean; minimum: number }, string>({
    source: () => ({ blocked: this.isLocked() || this.notEnough(), minimum: this.minimum() }),
    computation: (source, previous) => {
      if (source.blocked) return '';
      const fallback = String(source.minimum);
      if (!previous || previous.source.blocked) return fallback;
      const typed = previous.value.trim();
      const value = Number(typed);
      const chosen = typed !== '' && typed !== String(previous.source.minimum);
      return chosen && Number.isInteger(value) && value >= source.minimum ? typed : fallback;
    },
  });
  protected readonly amountValue = computed(() => {
    const raw = this.amount().trim();
    return raw === '' ? NaN : Number(raw);
  });

  protected readonly leaderText = computed(() => {
    this.i18n.lang();
    const a = this.auction();
    if (this.view() !== 'VISIBLE') {
      return this.i18n.t(KEY + 'hiddenShort');
    }
    return a.bestBid != null ? this.format(a.bestBid) : this.i18n.t(KEY + 'noBidsYet');
  });

  protected readonly availableText = computed(() => {
    const balance = this.balance();
    return balance === null ? '—' : this.format(balance);
  });

  /** Why the amount cannot be sent: under the minimum, or over what the balance covers. */
  protected readonly error = computed(() => {
    this.i18n.lang();
    if (this.notEnough()) {
      return this.i18n.t(KEY + 'notEnough', { n: this.balance() ?? 0 });
    }
    const raw = this.amount().trim();
    if (raw === '' || this.isLocked()) return '';
    const value = Number(raw);
    if (!Number.isInteger(value) || value < this.minimum()) {
      return this.i18n.t(KEY + 'errorMin', { n: this.minimum() });
    }
    const max = this.max();
    if (max !== null && value > max) return this.i18n.t(KEY + 'errorMax', { n: max });
    return '';
  });

  /** What is left of the balance once the bid is held; only a bid over the minimum tells. */
  protected readonly afterText = computed(() => {
    this.i18n.lang();
    const max = this.max();
    const value = this.amountValue();
    if (max === null || Number.isNaN(value)) return '';
    const left = max - value;
    return this.i18n.t(KEY + (left === 1 ? 'bidPanel.afterOne' : 'bidPanel.after'), {
      n: this.format(left),
    });
  });

  protected readonly quickAmounts = computed(() => {
    const quickStep = this.blind() ? BLIND_QUICK_STEP : this.step();
    return QUICK_STEPS.map(steps => ({
      extra: quickStep * steps,
      total: this.minimum() + quickStep * steps,
    }));
  });

  protected readonly submitLabel = computed(() => {
    this.i18n.lang();
    if (this.isSubmitting()) return this.i18n.t(KEY + 'bidPanel.sending');
    const value = this.amountValue();
    const raise = !!this.myBid();
    const max = this.max();
    const isValidAmount =
      Number.isInteger(value) &&
      value >= this.minimum() &&
      (max === null || value <= max) &&
      this.error() === '';
    if (!isValidAmount) {
      return this.i18n.t(KEY + 'bidPanel.' + (raise ? 'raiseGeneric' : 'submitGeneric'));
    }
    const one = value === 1;
    const key = raise ? (one ? 'raiseOne' : 'raiseTo') : one ? 'submitOne' : 'submit';
    return this.i18n.t(KEY + 'bidPanel.' + key, {
      n: this.format(value),
    });
  });

  /** The student cannot bid now: excluded for good, or waiting for a refund. */
  protected readonly isBlocked = computed(() => this.isExcluded() || this.isRefundPending());

  protected readonly canShowWithdraw = computed(
    () => this.blind() && !!this.myBid() && !this.isClosed() && !this.isExcluded(),
  );

  protected readonly canSend = computed(
    () =>
      !this.isClosed() &&
      !this.isLocked() &&
      !this.isSubmitting() &&
      !this.isBlocked() &&
      !Number.isNaN(this.amountValue()) &&
      this.error() === '' &&
      (!this.blind() || this.accepted()),
  );

  private readonly stepperEnabled = computed(
    () => !this.isSubmitting() && !this.notEnough() && !this.isBlocked(),
  );

  protected readonly canDecrease = computed(
    () =>
      this.stepperEnabled() &&
      !Number.isNaN(this.amountValue()) &&
      this.amountValue() > this.minimum(),
  );

  protected readonly canIncrease = computed(() => {
    const max = this.max();
    const value = this.amountValue();
    return this.stepperEnabled() && (Number.isNaN(value) || max === null || value < max);
  });

  protected format(amount: number): string {
    return formatCoinAmount(this.i18n, amount);
  }

  protected adjustAmount(direction: 1 | -1): void {
    const min = this.minimum();
    const max = this.max() ?? Number.MAX_SAFE_INTEGER;
    const value = this.amountValue();
    const next = Number.isNaN(value) ? min : value + direction * this.step();
    this.amount.set(String(Math.min(max, Math.max(min, next))));
  }

  protected send(): void {
    if (this.canSend()) this.bid.emit(this.amountValue());
  }
}
