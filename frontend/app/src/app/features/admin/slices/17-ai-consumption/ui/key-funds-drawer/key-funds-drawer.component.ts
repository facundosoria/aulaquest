import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  inject,
  model,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericDrawer,
  GenericInput,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { I18nPort } from '../../../../../../core/i18n/i18n.port';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { AutoGrowTextareaDirective } from '../../../../../../core/ui/auto-grow-textarea/auto-grow-textarea.directive';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import { ToastService } from '../../../../../../core/services/toast.service';
import { LlmScope } from '../../../09-llm-providers/data-access/llm-provider.models';
import {
  CredentialFunds,
  KeyFunds,
  KeyFundsMovementKind,
  ProviderFundsRequest,
} from '../../data-access/ai-consumption.models';
import { AiConsumptionService } from '../../data-access/ai-consumption.service';
import {
  ConsumptionProblem,
  describeConsumptionError,
  toConsumptionProblem,
} from '../../data-access/consumption-error';
import {
  compareUsd,
  formatUsd,
  isValidUsdAmount,
  subtractUsd,
  sumUsd,
} from '../../data-access/decimal-usd';
import { IdempotencyKeyTracker } from '../../data-access/idempotency-key';

/** The key whose balance is loaded, and where it lives (that picks the API). */
export interface KeyFundsTarget {
  readonly scope: LlmScope;
  readonly credentialId: string;
  readonly displayName: string;
  readonly funds: KeyFunds | null;
}

/** Longest reason llm-service accepts. */
const MAX_REASON_LENGTH = 500;

/**
 * Loads the approximate balance of one key. "Agregar saldo" (`TOP_UP`) adds the amount, as when
 * the account is topped up; "Corregir saldo" (`SET`) fixes the balance it has now and its usage
 * counts from then, for when the estimate drifted from what the provider shows. Same form, same
 * validations and the same idempotency as the provider funds; the key, the card and the
 * consumption screen all open it.
 */
@Component({
  selector: 'app-key-funds-drawer',
  imports: [
    AutoGrowTextareaDirective,
    GenericDrawer,
    GenericInput,
    GenericTextarea,
    GenericButton,
    GenericCallout,
    HelpHintComponent,
    TPipe,
    OverlayFocusDirective,
  ],
  template: `
    <generic-drawer
      [open]="open()"
      (openChange)="onOpenChange($event)"
      side="right"
      size="md"
      [title]="drawerTitle()"
      [subtitle]="subtitleText()"
      [closeLabel]="'admin.aiConsumption.keyFunds.close' | t"
    >
      @if (target(); as key) {
        @if (key.funds; as funds) {
          <div
            class="current-summary"
            role="region"
            [attr.aria-label]="'admin.aiConsumption.keyFunds.currentSummaryTitle' | t"
          >
            <!--
              One figure: the balance the action changes. What the action does, and how the
              balance adds up (loaded and consumed), live in the (i).
            -->
            <p class="summary-line">
              {{
                'admin.aiConsumption.keyFunds.currentRemaining'
                  | t: { amount: usd(funds.remainingUsd) }
              }}
            </p>
            <app-help-hint [title]="drawerTitle()" [steps]="hintSteps()" placement="bottom" />
          </div>
        }

        <form class="funds-form" (submit)="$event.preventDefault(); submit()">
          @if (generalError()) {
            <generic-callout tone="danger" [title]="errorTitle()">
              <p>{{ generalError() }}</p>
              @if (retryAfterSeconds(); as seconds) {
                <p class="retry-hint">
                  {{ 'admin.aiConsumption.state.retryAfter' | t: { seconds } }}
                </p>
              }
              <div class="callout-actions">
                <generic-button
                  variant="ghost"
                  size="sm"
                  [disabled]="isSubmitting() || retryLocked()"
                  (click)="submit()"
                >
                  {{ 'admin.aiConsumption.keyFunds.retry' | t }}
                </generic-button>
              </div>
            </generic-callout>
          }

          <div class="form-field">
            <generic-input
              [label]="amountLabelKey() | t"
              [hint]="amountHintKey() | t"
              [placeholder]="'admin.aiConsumption.keyFunds.amountPlaceholder' | t"
              [required]="true"
              inputmode="decimal"
              [(value)]="amount"
              [error]="amountError()"
              [disabled]="isSubmitting()"
            />
            <!-- What the balance will be (or how far it moves) before confirming. -->
            @if (preview(); as text) {
              <p class="preview" role="status">{{ text }}</p>
            }
          </div>

          <div class="form-field">
            <!-- Grows with the text and stops where the 500-character limit stops it. -->
            <generic-textarea
              appAutoGrow
              [label]="'admin.aiConsumption.keyFunds.reasonLabel' | t"
              [hint]="'admin.aiConsumption.keyFunds.reasonHint' | t"
              [placeholder]="'admin.aiConsumption.keyFunds.reasonPlaceholder' | t"
              [required]="true"
              [showCount]="true"
              [maxLength]="maxReasonLength"
              [rows]="3"
              resize="none"
              [(value)]="reason"
              [error]="reasonError()"
              [disabled]="isSubmitting()"
            />
          </div>
        </form>

        <div footer class="drawer-actions">
          <generic-button variant="ghost" [disabled]="isSubmitting()" (click)="close()">
            {{ 'admin.aiConsumption.keyFunds.cancel' | t }}
          </generic-button>
          <generic-button
            variant="primary"
            [disabled]="isSubmitting() || retryLocked()"
            (click)="submit()"
          >
            {{
              isSubmitting() ? ('admin.aiConsumption.keyFunds.submitting' | t) : (submitKey() | t)
            }}
          </generic-button>
        </div>
      }
    </generic-drawer>
  `,
  styleUrl: './key-funds-drawer.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class KeyFundsDrawerComponent {
  private readonly aiService = inject(AiConsumptionService);
  private readonly toastService = inject(ToastService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);

  readonly open = model<boolean>(false);
  readonly target = signal<KeyFundsTarget | null>(null);
  readonly kind = signal<KeyFundsMovementKind>('TOP_UP');

  readonly fundsUpdated = output<CredentialFunds>();
  readonly closed = output<void>();

  readonly amount = signal('');
  readonly reason = signal('');
  readonly isSubmitting = signal(false);

  readonly amountError = signal('');
  readonly reasonError = signal('');
  readonly errorTitle = signal('');
  readonly generalError = signal('');
  readonly retryAfterSeconds = signal<number | null>(null);
  readonly retryLocked = signal(false);

  protected readonly maxReasonLength = MAX_REASON_LENGTH;

  private readonly idempotencyTracker = new IdempotencyKeyTracker();
  /** Key and kind the tracker was last used for: another one is another operation. */
  private lastOperation: string | null = null;
  private retryTimer: ReturnType<typeof setTimeout> | null = null;

  protected readonly subtitleKey = computed(() =>
    this.kind() === 'TOP_UP'
      ? 'admin.aiConsumption.keyFunds.topUpSubtitle'
      : 'admin.aiConsumption.keyFunds.correctSubtitle',
  );
  /** The explanation sits in the (i) of the balance block; without a balance it stays as subtitle. */
  protected readonly subtitleText = computed(() => {
    this.i18n.lang();
    return this.target()?.funds ? '' : this.i18n.t(this.subtitleKey());
  });
  /** Steps of the (i): what the action does, then how the balance adds up. */
  protected readonly hintSteps = computed<string[]>(() => {
    this.i18n.lang();
    const funds = this.target()?.funds;
    const steps = [this.i18n.t(this.subtitleKey())];
    if (funds) {
      steps.push(
        `${this.i18n.t('admin.aiConsumption.keyFunds.currentFunded', { amount: this.usd(funds.fundedUsd) })} · ${this.i18n.t('admin.aiConsumption.keyFunds.currentConsumed', { amount: this.usd(funds.consumedUsd) })}`,
      );
    }
    return steps;
  });

  /**
   * What the typed amount does to the balance: "Quedará en US$ 38,75" when adding, or how far it
   * is from the estimate when correcting. Empty until the amount is a valid one.
   */
  protected readonly preview = computed(() => {
    this.i18n.lang();
    const funds = this.target()?.funds;
    const amount = this.amount().trim();
    if (!funds || !amount || !isValidUsdAmount(amount)) {
      return '';
    }
    if (this.kind() === 'TOP_UP') {
      const total = sumUsd([funds.remainingUsd, amount]);
      return total
        ? this.i18n.t('admin.aiConsumption.keyFunds.previewTopUp', { amount: this.usd(total) })
        : '';
    }
    const difference = subtractUsd(amount, funds.remainingUsd);
    if (difference === null) {
      return '';
    }
    const shown =
      compareUsd(difference, '0') > 0 ? `+${this.usd(difference)}` : this.usd(difference);
    return this.i18n.t('admin.aiConsumption.keyFunds.previewCorrect', { amount: shown });
  });

  protected readonly amountLabelKey = computed(() =>
    this.kind() === 'TOP_UP'
      ? 'admin.aiConsumption.keyFunds.topUpAmountLabel'
      : 'admin.aiConsumption.keyFunds.correctAmountLabel',
  );
  protected readonly amountHintKey = computed(() =>
    this.kind() === 'TOP_UP'
      ? 'admin.aiConsumption.keyFunds.topUpAmountHint'
      : 'admin.aiConsumption.keyFunds.correctAmountHint',
  );
  protected readonly submitKey = computed(() =>
    this.kind() === 'TOP_UP'
      ? 'admin.aiConsumption.keyFunds.topUpSubmit'
      : 'admin.aiConsumption.keyFunds.correctSubmit',
  );

  protected readonly drawerTitle = computed(() => {
    this.i18n.lang();
    const name = this.target()?.displayName ?? '';
    return this.i18n.t(
      this.kind() === 'TOP_UP'
        ? 'admin.aiConsumption.keyFunds.topUpTitle'
        : 'admin.aiConsumption.keyFunds.correctTitle',
      { key: name },
    );
  });

  constructor() {
    this.destroyRef.onDestroy(() => this.clearRetryTimer());
  }

  /**
   * Opens the form for one key with a clean state.
   *
   * @param target the key and where it lives
   * @param kind `TOP_UP` adds, `SET` corrects
   */
  openFor(target: KeyFundsTarget, kind: KeyFundsMovementKind): void {
    const operation = `${target.credentialId}|${kind}`;
    if (this.lastOperation !== operation) {
      this.lastOperation = operation;
      this.idempotencyTracker.reset();
    }
    this.target.set(target);
    this.kind.set(kind);
    this.amount.set('');
    this.reason.set('');
    this.clearErrors();
    this.open.set(true);
  }

  protected usd(amount: string): string {
    return formatUsd(amount, this.i18n.locale());
  }

  onOpenChange(isOpen: boolean): void {
    if (isOpen) {
      this.open.set(true);
      return;
    }
    this.close();
  }

  close(): void {
    this.open.set(false);
    this.clearRetryTimer();
    this.closed.emit();
  }

  submit(): void {
    const key = this.target();
    if (!key || this.isSubmitting() || this.retryLocked()) {
      return;
    }
    this.clearErrors();
    const payload = this.validPayload();
    if (!payload) {
      return;
    }
    const kind = this.kind();
    const idempotencyKey = this.idempotencyTracker.keyFor(payload);
    this.isSubmitting.set(true);
    this.aiService
      .changeKeyFunds(key.scope, key.credentialId, kind, payload, idempotencyKey)
      .subscribe({
        next: updated => {
          this.isSubmitting.set(false);
          this.idempotencyTracker.reset();
          this.toastService.success(
            this.i18n.t(
              kind === 'TOP_UP'
                ? 'admin.aiConsumption.keyFunds.topUpToast'
                : 'admin.aiConsumption.keyFunds.correctToast',
              { key: key.displayName },
            ),
          );
          this.fundsUpdated.emit(updated);
          this.close();
        },
        error: (err: unknown) => {
          this.isSubmitting.set(false);
          this.handleError(err);
        },
      });
  }

  /** The body to send, or null after marking the fields that are wrong. */
  private validPayload(): ProviderFundsRequest | null {
    const amount = this.amount().trim();
    const reason = this.reason().trim();
    let valid = true;
    if (!amount) {
      this.amountError.set(this.i18n.t('admin.aiConsumption.keyFunds.errors.amountRequired'));
      valid = false;
    } else if (!isValidUsdAmount(amount)) {
      this.amountError.set(this.i18n.t('admin.aiConsumption.keyFunds.errors.amountInvalid'));
      valid = false;
    } else if (this.kind() === 'TOP_UP' && Number(amount) === 0) {
      this.amountError.set(this.i18n.t('admin.aiConsumption.keyFunds.errors.topUpZero'));
      valid = false;
    }
    if (!reason) {
      this.reasonError.set(this.i18n.t('admin.aiConsumption.keyFunds.errors.reasonRequired'));
      valid = false;
    } else if (reason.length > MAX_REASON_LENGTH) {
      this.reasonError.set(this.i18n.t('admin.aiConsumption.keyFunds.errors.reasonTooLong'));
      valid = false;
    }
    return valid ? { amountUsd: amount, reason } : null;
  }

  private handleError(err: unknown): void {
    const problem: ConsumptionProblem = toConsumptionProblem(err);
    const locale = this.i18n.locale();
    const described = describeConsumptionError(problem, amount => formatUsd(amount, locale));
    const message = this.i18n.t(described.messageKey, described.params);
    this.errorTitle.set(this.i18n.t(described.titleKey));
    // A refused amount belongs under its field, whichever code says so.
    if (
      problem.code === 'invalid_amount' ||
      (problem.code === 'invalid_parameter' && problem.parameter === 'amount_usd')
    ) {
      this.amountError.set(message);
    } else {
      this.generalError.set(message);
    }
    const seconds = problem.retryAfterSeconds;
    this.retryAfterSeconds.set(seconds);
    if (seconds && seconds > 0) {
      this.retryLocked.set(true);
      this.clearRetryTimer();
      this.retryTimer = setTimeout(() => {
        this.retryLocked.set(false);
        this.retryAfterSeconds.set(null);
      }, seconds * 1000);
    }
  }

  private clearErrors(): void {
    this.amountError.set('');
    this.reasonError.set('');
    this.errorTitle.set('');
    this.generalError.set('');
    this.retryAfterSeconds.set(null);
    this.retryLocked.set(false);
    this.clearRetryTimer();
  }

  private clearRetryTimer(): void {
    if (this.retryTimer) {
      clearTimeout(this.retryTimer);
      this.retryTimer = null;
    }
  }
}
