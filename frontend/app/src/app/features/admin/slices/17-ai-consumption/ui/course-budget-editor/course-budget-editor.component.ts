import {
  ChangeDetectionStrategy,
  afterNextRender,
  Component,
  ElementRef,
  Injector,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  output,
} from '@angular/core';
import {
  disabled,
  form,
  FormField,
  maxLength,
  required,
  submit,
  validate,
} from '@angular/forms/signals';

import { GenericButton, GenericInput } from '@2026-p4-fe/ui';

import { errorOf, focusFirstInvalid, requiredText } from '../../../../../../core/forms';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { formatCreditDecimal } from '../../../../../../shared/ai-credits/data-access/ai-credit-format';

import {
  courseCreditsTotalError,
  creditsToUsd,
  parseCreditsTotal,
} from '../../data-access/course-budget-credits';
import { formatUsd } from '../../data-access/decimal-usd';

/**
 * Inline, presentational editor of the course credits (Servicio de LLM / Inteligencia Artificial LF2). The ADMIN types the total in
 * credits and sees "≈ US$" beside it; the owner converts it to the exact USD total llm-service
 * stores, reviews the current version and sends the command. The total is checked live against
 * what the course already committed (given out plus in Market); review stays enabled and, with an
 * error, focuses the field to fix.
 */
@Component({
  selector: 'app-course-budget-editor',
  imports: [FormField, GenericButton, GenericInput, TPipe],
  template: `
    <form class="budget-form" (submit)="review($event)" novalidate>
      <h3>
        {{
          (configured()
            ? 'admin.aiConsumption.credits.budget.modify'
            : 'admin.aiConsumption.credits.budget.configure'
          ) | t
        }}
      </h3>
      <div class="fields">
        <generic-input
          data-budget-credits
          inputmode="numeric"
          [label]="'admin.aiConsumption.credits.budget.newTotal' | t"
          [unit]="'admin.aiConsumption.credits.budget.unit' | t"
          [placeholder]="'admin.aiConsumption.credits.budget.amountPlaceholder' | t"
          [hint]="amountError() ? '' : amountHint()"
          [formField]="fields.totalCredits"
          [error]="amountError()"
        />
        <generic-input
          [label]="'admin.aiConsumption.credits.budget.reason' | t"
          [formField]="fields.reason"
          [error]="fieldError('reason')"
        />
      </div>
      <div class="actions">
        <generic-button
          type="button"
          variant="ghost"
          [disabled]="locked()"
          (click)="cancelled.emit()"
        >
          {{ 'common.actions.cancel' | t }}
        </generic-button>
        <generic-button type="submit" variant="primary" [disabled]="locked()">
          {{ 'admin.aiConsumption.credits.budget.review' | t }}
        </generic-button>
      </div>
    </form>
  `,
  styleUrl: './course-budget-editor.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CourseBudgetEditorComponent {
  private readonly i18n = inject(I18nPort);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  /** The current total in credits; `0` for a course without credits yet. */
  readonly initialCredits = input.required<string>();
  readonly configured = input(false);
  readonly locked = input(false);
  /** Credits given out to students, as llm-service sends them; null while unknown. */
  readonly allocated = input<string | null>(null);
  /** Credits committed in Market pools; null when the pools could not be read. */
  readonly market = input<string | null>(null);
  /** The least total accepted (given out plus Market); null never blocks. */
  readonly minimum = input<string | null>(null);
  readonly cancelled = output<void>();
  readonly reviewed = output<{ totalCredits: string; reason: string }>();
  readonly dirtyChange = output<boolean>();

  readonly draft = linkedSignal<string, { totalCredits: string; reason: string }>({
    source: this.initialCredits,
    computation: (totalCredits, previous) =>
      previous && (previous.value.totalCredits !== previous.source || previous.value.reason !== '')
        ? previous.value
        : { totalCredits, reason: '' },
  });
  readonly dirty = computed(
    () => this.draft().totalCredits !== this.initialCredits() || this.draft().reason !== '',
  );
  readonly fields = form(this.draft, path => {
    required(path.totalCredits);
    validate(path.totalCredits, ({ value }) => {
      const kind = courseCreditsTotalError(value(), this.minimum());
      return kind === null ? null : { kind };
    });
    requiredText(path.reason);
    maxLength(path.reason, 500);
    disabled(path, () => this.locked());
  });

  /**
   * Error of the total, said as soon as it is typed (or on review when empty): a total below what
   * the course already committed names both parts and the minimum.
   */
  readonly amountError = computed(() => {
    this.i18n.lang();
    const field = this.fields.totalCredits();
    if (!field.touched() && !field.dirty()) return '';
    const kind = field.errors()[0]?.kind;
    if (!kind) return '';
    if (kind !== 'belowMinimum')
      return this.i18n.t('admin.aiConsumption.credits.budget.validation.' + kind);
    const locale = this.i18n.locale();
    const credits = (value: string | null): string => formatCreditDecimal(value ?? '0', locale);
    return this.market() === null
      ? this.i18n.t('admin.aiConsumption.credits.budget.validation.belowAllocated', {
          allocated: credits(this.allocated()),
          minimum: credits(this.minimum()),
        })
      : this.i18n.t('admin.aiConsumption.credits.budget.validation.belowMinimum', {
          allocated: credits(this.allocated()),
          market: credits(this.market()),
          minimum: credits(this.minimum()),
        });
  });
  /** "≈ US$ 2,00" beside a valid total, with the fixed conversion. */
  readonly amountHint = computed(() => {
    this.i18n.lang();
    const credits = parseCreditsTotal(this.draft().totalCredits);
    const usd = credits === null ? null : creditsToUsd(credits);
    return usd === null
      ? this.i18n.t('admin.aiConsumption.credits.budget.totalHint')
      : this.i18n.t('admin.aiConsumption.credits.budget.usdHint', {
          usd: formatUsd(usd, this.i18n.locale()),
        });
  });

  constructor() {
    effect(() => this.dirtyChange.emit(this.dirty()));
    afterNextRender(() => this.host.nativeElement.querySelector<HTMLElement>('input')?.focus());
  }

  fieldError(field: 'reason'): string {
    return errorOf(this.fields[field](), 'admin.aiConsumption.credits.budget.validation', key =>
      this.i18n.t(key),
    );
  }

  review(event: Event): void {
    event.preventDefault();
    if (this.locked()) return;
    void submit(this.fields, {
      action: () => {
        const totalCredits = parseCreditsTotal(this.draft().totalCredits);
        if (totalCredits !== null)
          this.reviewed.emit({ totalCredits, reason: this.draft().reason.trim() });
        return Promise.resolve();
      },
      onInvalid: () => focusFirstInvalid(this.host.nativeElement, this.injector),
    });
  }
}
