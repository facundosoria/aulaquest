import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  linkedSignal,
} from '@angular/core';

import { GenericCallout, GenericFilterChips, GenericInput, GenericSegmented } from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../core/i18n';
import {
  ASSISTANT_USAGE_BUDGET_MIN,
  AssistantUsageBudget,
  AssistantUsageBudgetField,
  AssistantUsageBudgetIssue,
  AssistantUsageBudgetRequest,
  budgetFieldOf,
  budgetFieldsEqual,
  budgetIssueOf,
  budgetRequestOf,
} from '../../data-access/assistant-usage-budget.models';

const ISSUE_KEYS: Record<AssistantUsageBudgetIssue, string> = {
  required: 'assistantUsageBudget.errors.required',
  'not-integer': 'assistantUsageBudget.errors.notInteger',
  'too-small': 'assistantUsageBudget.errors.tooSmall',
  'too-large': 'assistantUsageBudget.errors.tooLarge',
};

/** Usual budgets, offered as one-click values next to the field. */
const PRESETS = [10, 20, 50] as const;

/**
 * The form of the turn budget of the AI assistant per attempt: unlimited turns or a custom whole
 * number; steps are only a metric and are not limited. Presentational: it lives in the assistant
 * card of the execution tab, which reads the budget, asks for its {@link request} and saves it.
 */
@Component({
  selector: 'app-assistant-usage-budget-section',
  imports: [GenericCallout, GenericFilterChips, GenericInput, GenericSegmented, TPipe],
  template: `
    <div class="fields" data-testid="usage-budget-maxTurns">
      <div class="mode">
        <p class="field-title">{{ 'assistantUsageBudget.turns.label' | t }}</p>
        <generic-segmented
          [label]="'assistantUsageBudget.turns.label' | t"
          [options]="modeOptions()"
          [value]="draft().mode"
          (valueChange)="changeMode($event)"
        />
      </div>
      <div class="amount" [class.is-off]="draft().mode === 'unlimited'">
        <generic-input
          type="number"
          inputmode="numeric"
          [label]="'assistantUsageBudget.customLabel' | t"
          [unit]="'assistantUsageBudget.turns.unit' | t"
          [value]="draft().value"
          [min]="min"
          [step]="1"
          [disabled]="locked() || draft().mode === 'unlimited'"
          [error]="message()"
          (valueChange)="changeValue($event)"
        />
        <generic-filter-chips
          appearance="pill"
          size="sm"
          [label]="'assistantUsageBudget.presets' | t"
          [options]="presetOptions"
          [value]="presetValue()"
          [disabled]="locked() || draft().mode === 'unlimited'"
          (valueChange)="pickPreset($event)"
        />
      </div>
    </div>
    @if (draft().mode === 'unlimited') {
      <!-- A sentence, not a heading: in the body it keeps the size of the rest of the card. -->
      <generic-callout class="cost-note" tone="warning" density="compact">
        {{ 'assistantUsageBudget.costNote' | t }}
      </generic-callout>
    }
  `,
  styleUrl: './assistant-usage-budget-section.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AssistantUsageBudgetSectionComponent {
  /** Stored budget, the value the form starts from. */
  readonly budget = input<AssistantUsageBudget | undefined>();
  /** A save is in flight: the controls stay as they are. */
  readonly saving = input(false);
  /** The viewer may read the budget but not change it. */
  readonly readOnly = input(false);

  protected readonly min = ASSISTANT_USAGE_BUDGET_MIN;
  protected readonly presetOptions = PRESETS.map(value => ({
    value: String(value),
    label: String(value),
  }));
  private readonly i18n = inject(I18nPort);

  /** The controls do not change: a save is in flight or the viewer cannot write. */
  protected readonly locked = computed(() => this.saving() || this.readOnly());

  protected readonly modeOptions = computed(() => {
    this.i18n.lang();
    const disabled = this.locked();
    return [
      { value: 'unlimited', label: this.i18n.t('assistantUsageBudget.mode.unlimited'), disabled },
      { value: 'custom', label: this.i18n.t('assistantUsageBudget.mode.custom'), disabled },
    ];
  });

  /** State of the field; it restarts from the stored budget whenever that changes. */
  protected readonly draft = linkedSignal<AssistantUsageBudgetField>(() =>
    budgetFieldOf(this.budget()?.maxTurns),
  );

  /** The preset that matches the field, if any. */
  protected readonly presetValue = computed(() => {
    const value = this.draft().value.trim();
    return PRESETS.some(preset => String(preset) === value) ? [value] : [];
  });

  private readonly issue = computed(() => budgetIssueOf(this.draft()));

  /** The teacher edited the budget and has not saved it yet. */
  readonly dirty = computed(
    () =>
      !this.readOnly() && !budgetFieldsEqual(budgetFieldOf(this.budget()?.maxTurns), this.draft()),
  );

  /** Saving needs write access, a valid field, a change and no save in flight. */
  readonly canSave = computed(() => !this.locked() && this.dirty() && this.issue() === null);

  /**
   * The turns the field asks for: a number, `null` for unlimited, or `undefined` while the value
   * is not valid.
   */
  readonly pendingTurns = computed(() =>
    this.issue() === null ? budgetRequestOf(this.draft()).maxTurns : undefined,
  );

  /**
   * The budget the teacher set, to be saved.
   * @returns the full replacement of the budget; `null` turns means unlimited
   */
  request(): AssistantUsageBudgetRequest {
    return budgetRequestOf(this.draft());
  }

  /** Puts the stored budget back in the field. */
  reset(): void {
    this.draft.set(budgetFieldOf(this.budget()?.maxTurns));
  }

  protected changeMode(mode: string): void {
    if (this.locked() || (mode !== 'unlimited' && mode !== 'custom')) return;
    this.draft.update(current => ({ ...current, mode }));
  }

  protected changeValue(value: string): void {
    if (this.locked()) return;
    this.draft.update(current => ({ ...current, value }));
  }

  protected pickPreset(values: readonly string[]): void {
    const value = values[0];
    if (value !== undefined) this.changeValue(value);
  }

  protected message(): string {
    const issue = this.issue();
    return issue && this.draft().mode === 'custom' ? this.i18n.t(ISSUE_KEYS[issue]) : '';
  }
}
