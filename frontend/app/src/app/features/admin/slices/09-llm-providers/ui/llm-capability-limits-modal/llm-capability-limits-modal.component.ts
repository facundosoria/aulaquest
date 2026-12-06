import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericConfirmModal,
  GenericInput,
  GenericModal,
  GenericSelect,
  GenericSelectOption,
  GenericTextarea,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import {
  CapabilityLimitsInput,
  CONTEXT_WINDOW_MAX,
  CONTEXT_WINDOW_MIN,
  REASON_MAX,
  TOKENIZER_OPTIONS,
  validateLimits,
  limitsValid,
} from '../../data-access/capability-limits.models';

/**
 * Manual load of a model's limits (context window, tokenizer and reason), or the confirmation to
 * remove limits loaded by hand. The host saves and reports the answer through `error` and `busy`;
 * fields are validated live with the backend's ranges, and shown once touched or after a submit.
 */
@Component({
  selector: 'app-llm-capability-limits-modal',
  imports: [
    GenericButton,
    GenericCallout,
    GenericConfirmModal,
    GenericInput,
    GenericModal,
    GenericSelect,
    GenericTextarea,
    OverlayFocusDirective,
    TPipe,
  ],
  templateUrl: './llm-capability-limits-modal.component.html',
  styleUrl: './llm-capability-limits-modal.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class LlmCapabilityLimitsModalComponent {
  private readonly i18n = inject(I18nPort);

  /** `load` shows the form, `clear` the confirmation to remove manual limits. */
  readonly mode = input.required<'load' | 'clear'>();
  readonly modelId = input.required<string>();
  readonly busy = input(false);
  /** Already translated reason of the last failure, shown inside the modal. */
  readonly error = input<string | null>(null);

  readonly closed = output<void>();
  readonly saved = output<CapabilityLimitsInput>();
  readonly cleared = output<void>();

  protected readonly min = CONTEXT_WINDOW_MIN;
  protected readonly max = CONTEXT_WINDOW_MAX;
  protected readonly reasonMax = REASON_MAX;

  protected readonly window = signal('');
  protected readonly tokenizer = signal('');
  protected readonly reason = signal('');
  private readonly touched = signal<ReadonlySet<string>>(new Set());
  private readonly submitted = signal(false);

  protected readonly tokenizerOptions = computed<GenericSelectOption[]>(() =>
    TOKENIZER_OPTIONS.map(option => ({ value: option.id, label: this.i18n.t(option.labelKey) })),
  );

  private readonly errors = computed(() =>
    validateLimits(this.window(), this.tokenizer(), this.reason()),
  );

  /** @param field form field @returns its translated error once touched or submitted */
  protected fieldError(field: 'contextWindow' | 'tokenizer' | 'reason'): string {
    const key = this.errors()[field];
    if (!key || !(this.submitted() || this.touched().has(field))) {
      return '';
    }
    return this.i18n.t(key, {
      min: this.min,
      max: this.max,
      reasonMin: 10,
      reasonMax: this.reasonMax,
    });
  }

  protected touch(field: string): void {
    this.touched.update(current => new Set(current).add(field));
  }

  protected setWindow(value: string): void {
    this.window.set(value);
    this.touch('contextWindow');
  }

  protected setTokenizer(value: string): void {
    this.tokenizer.set(value);
    this.touch('tokenizer');
  }

  protected setReason(value: string): void {
    this.reason.set(value);
    this.touch('reason');
  }

  protected submit(): void {
    this.submitted.set(true);
    if (this.busy() || !limitsValid(this.errors())) {
      return;
    }
    this.saved.emit({
      contextWindowTokens: Number(this.window().trim()),
      tokenizerId: this.tokenizer(),
      reason: this.reason().trim(),
    });
  }
}
