import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  linkedSignal,
  output,
} from '@angular/core';
import { disabled, form, FormField, required } from '@angular/forms/signals';

import {
  GenericCallout,
  GenericInput,
  GenericSegmented,
  GenericSegmentedOption,
  GenericSelect,
  GenericSelectOption,
  GenericSpinner,
  GenericStatusLabel,
} from '@2026-p4-fe/ui';

import { I18nPort } from '../../../../../../core/i18n';
import { TPipe } from '../../../../../../core/i18n/t.pipe';
import { HelpHintBesideTitleDirective } from '../../../../../../core/ui/help-hint/help-hint-beside-title.directive';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import { GradingProfile } from '../../data-access/auto-grading.models';
import { AUTO_GRADING_HELP_TOPICS } from '../../help-topics';

/**
 * Internal form model for the execution limits form.
 */
export interface ExecutionLimitsFormModel {
  readonly profileId: string;
  readonly timeoutSec: string;
  readonly memoryMb: string;
}

/**
 * Presentational form component for selecting an execution profile and configuring limits.
 * Pure visual component; coordinates user inputs via outputs.
 * Uses Signal Forms while ensuring the store inputs remain the single source of truth.
 */
/**
 * Text of a custom limit input: empty while a preset is chosen. What the teacher typed stays while
 * it is the value in force, so typing "100" does not lose the "10" that matches a preset on the way.
 * @param current limit in force
 * @param options presets of the profile
 * @param typed text the input had
 * @returns the text the input shows
 */
function customText(
  current: number | null,
  options: readonly number[],
  typed: string | undefined,
): string {
  if (current === null) {
    return '';
  }
  if (typed !== undefined && typed.trim() !== '' && Number(typed.trim()) === current) {
    return typed;
  }
  return options.includes(current) ? '' : String(current);
}

/**
 * Space-separated ids for `aria-describedby`, keeping only the ones that are rendered.
 * @param hintId id of the min/max hint
 * @param hasHint whether the hint is rendered
 * @param errorId id of the error message
 * @param hasError whether the error is rendered
 * @returns the ids, or an empty string
 */
function describedBy(hintId: string, hasHint: boolean, errorId: string, hasError: boolean): string {
  return [hasHint ? hintId : '', hasError ? errorId : ''].filter(Boolean).join(' ');
}

/** Texts of one custom limit's validation errors, as i18n keys. */
interface CustomLimitKeys {
  readonly max: string;
  readonly min: string;
}

/**
 * Validates the text of a custom limit against the profile bounds.
 * @param raw text typed in the custom input
 * @param edited whether the teacher edited the custom input (an empty edited input is invalid)
 * @param bounds profile min and max, null when none
 * @param keys i18n keys of the min and max errors
 * @param i18n translation port
 * @returns the error text ('' when valid) and the value to emit when it is valid
 */
function validateCustomLimit(
  raw: string,
  edited: boolean,
  bounds: { readonly min: number | null; readonly max: number | null },
  keys: CustomLimitKeys,
  i18n: I18nPort,
): { error: string; value: number | null } {
  const trimmed = raw.trim();
  if (trimmed === '') {
    return { error: edited ? i18n.t('autoGrading.limitWholeNumber') : '', value: null };
  }
  const n = Number(trimmed);
  if (!/^-?\d+$/.test(trimmed) || n < 1) {
    return { error: i18n.t('autoGrading.limitWholeNumber'), value: null };
  }
  if (bounds.max !== null && n > bounds.max) {
    return { error: i18n.t(keys.max, { n: bounds.max }), value: null };
  }
  if (bounds.min !== null && n < bounds.min) {
    return { error: i18n.t(keys.min, { n: bounds.min }), value: null };
  }
  return { error: '', value: n };
}

@Component({
  selector: 'app-execution-limits-form',
  standalone: true,
  imports: [
    GenericSpinner,
    FormField,
    GenericCallout,
    GenericInput,
    GenericSelect,
    GenericSegmented,
    GenericStatusLabel,
    HelpHintBesideTitleDirective,
    HelpHintComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  templateUrl: './execution-limits-form.component.html',
  styleUrl: './execution-limits-form.component.css',
})
export class ExecutionLimitsFormComponent {
  private readonly i18n = inject(I18nPort);
  protected readonly help = AUTO_GRADING_HELP_TOPICS;

  readonly profiles = input<readonly GradingProfile[]>([]);
  readonly selectedProfileId = input<string | null>(null);
  readonly timeoutSec = input<number | null>(null);
  readonly memoryMb = input<number | null>(null);
  readonly timeoutOptions = input<readonly number[]>([]);
  readonly memoryOptions = input<readonly number[]>([]);
  readonly timeoutMax = input<number | null>(null);
  readonly memoryMax = input<number | null>(null);
  /** Profile minimums; null when the Sandbox declares none. */
  readonly timeoutMin = input<number | null>(null);
  readonly memoryMin = input<number | null>(null);
  /** True when a saved limit was below the profile minimum and was raised to the default. */
  readonly limitsRaised = input(false);
  readonly disabled = input<boolean>(false);
  /** Sandbox error texts of `profile`, `limits.timeoutSec` and `limits.memoryMb` (HU-8.3-T9). */
  readonly profileServerError = input('');
  readonly timeoutServerError = input('');
  readonly memoryServerError = input('');
  /** True while the execution targets are being requested. */
  readonly targetsLoading = input(false);
  /** The CIs the challenge can run on (Jenkins, GitHub Actions); empty hides the field. */
  readonly targetOptions = input<GenericSegmentedOption[]>([]);
  /** Value of the chosen CI. */
  readonly selectedTarget = input('');
  /** Whether the target can no longer change, and why (real student submissions exist). */
  readonly targetLockedReason = input('');
  /** Why the assignment failed, as text. */
  readonly targetError = input('');

  readonly profileChange = output<string>();
  readonly timeoutChange = output<number>();
  readonly memoryChange = output<number>();
  /** The teacher chose another CI. */
  readonly targetChange = output<string>();
  /** True while a custom ("Otro") timeout or memory value is invalid, so the host blocks saving. */
  readonly customLimitInvalidChange = output<boolean>();

  /**
   * Value of the custom timeout input, empty when a preset is selected.
   */
  readonly timeoutCustomValue = linkedSignal<
    { current: number | null; options: readonly number[] },
    string
  >({
    source: () => ({ current: this.timeoutSec(), options: this.timeoutOptions() }),
    computation: (source, previous) => customText(source.current, source.options, previous?.value),
  });

  /**
   * Value of the custom memory input, empty when a preset is selected.
   */
  readonly memoryCustomValue = linkedSignal<
    { current: number | null; options: readonly number[] },
    string
  >({
    source: () => ({ current: this.memoryMb(), options: this.memoryOptions() }),
    computation: (source, previous) => customText(source.current, source.options, previous?.value),
  });

  /**
   * Whether the teacher edited the custom timeout input. It starts over when the limit in force or
   * the presets change from outside (another profile), and a preset choice clears it.
   */
  private readonly timeoutEdited = linkedSignal<
    { current: number | null; options: readonly number[] },
    boolean
  >({
    source: () => ({ current: this.timeoutSec(), options: this.timeoutOptions() }),
    computation: () => false,
  });

  private readonly memoryEdited = linkedSignal<
    { current: number | null; options: readonly number[] },
    boolean
  >({
    source: () => ({ current: this.memoryMb(), options: this.memoryOptions() }),
    computation: () => false,
  });

  private readonly timeoutValidation = computed(() => {
    this.i18n.lang();
    return validateCustomLimit(
      this.timeoutCustomValue(),
      this.timeoutEdited(),
      { min: this.timeoutMin(), max: this.timeoutMax() },
      { max: 'autoGrading.limitMaxTimeout', min: 'autoGrading.limitMinTimeout' },
      this.i18n,
    );
  });

  private readonly memoryValidation = computed(() => {
    this.i18n.lang();
    return validateCustomLimit(
      this.memoryCustomValue(),
      this.memoryEdited(),
      { min: this.memoryMin(), max: this.memoryMax() },
      { max: 'autoGrading.limitMaxMemory', min: 'autoGrading.limitMinMemory' },
      this.i18n,
    );
  });

  /** Error of the custom timeout against the current min/max; empty when it is valid. */
  readonly timeoutCustomError = computed(() => this.timeoutValidation().error);
  /** Error of the custom memory against the current min/max; empty when it is valid. */
  readonly memoryCustomError = computed(() => this.memoryValidation().error);
  /** Whether any custom limit is invalid: the single source of truth for the host. */
  readonly customLimitInvalid = computed(
    () => this.timeoutCustomError() !== '' || this.memoryCustomError() !== '',
  );

  /** Ids the "Otro" timeout input is described by: the min/max hint, plus the error when shown. */
  readonly timeoutDescribedBy = computed(() =>
    describedBy(
      'execution-limits-timeout-hint',
      this.timeoutMin() !== null || this.timeoutMax() !== null,
      'execution-limits-timeout-custom-error',
      this.timeoutCustomError() !== '',
    ),
  );

  /** Ids the "Otro" memory input is described by: the min/max hint, plus the error when shown. */
  readonly memoryDescribedBy = computed(() =>
    describedBy(
      'execution-limits-memory-hint',
      this.memoryMin() !== null || this.memoryMax() !== null,
      'execution-limits-memory-custom-error',
      this.memoryCustomError() !== '',
    ),
  );

  /**
   * Internal Signal Forms model kept in sync with external inputs via linkedSignal.
   */
  readonly formModel = linkedSignal<ExecutionLimitsFormModel>(() => ({
    profileId: this.selectedProfileId() ?? '',
    timeoutSec: this.timeoutSec() !== null ? String(this.timeoutSec()) : '',
    memoryMb: this.memoryMb() !== null ? String(this.memoryMb()) : '',
  }));

  /**
   * Signal Form schema with validation and disabled rules.
   */
  readonly executionForm = form(this.formModel, path => {
    disabled(path.profileId, () => this.disabled());
    disabled(path.timeoutSec, () => this.disabled());
    disabled(path.memoryMb, () => this.disabled());
    required(path.profileId);
  });

  constructor() {
    effect(() => this.customLimitInvalidChange.emit(this.customLimitInvalid()));
  }

  /**
   * Options formatted for `GenericSelect`.
   */
  readonly profileOptions = computed<GenericSelectOption[]>(() =>
    this.profiles().map(profile => ({
      value: profile.id,
      label: profile.displayName,
    })),
  );

  /**
   * Validation error message for `GenericSelect`.
   * Signal Forms outputs errors for required(path.profileId) when empty; without a local error the
   * Sandbox one is shown.
   */
  readonly profileError = computed(() => {
    const errors = this.executionForm.profileId().errors();
    if (errors.length === 0) {
      return this.profileServerError();
    }
    return this.i18n.t('autoGrading.validation.profileRequired');
  });

  /**
   * Time limit options formatted for `GenericSegmented` with translated units and bridged disabled state.
   */
  readonly timeoutSegmentOptions = computed<GenericSegmentedOption[]>(() =>
    this.timeoutOptions().map(sec => ({
      value: String(sec),
      label: this.i18n.t('autoGrading.timeoutUnit', { n: sec }),
      disabled: this.disabled(),
    })),
  );

  /**
   * Memory limit options formatted for `GenericSegmented` with translated units and bridged disabled state.
   */
  readonly memorySegmentOptions = computed<GenericSegmentedOption[]>(() =>
    this.memoryOptions().map(mb => ({
      value: String(mb),
      label: this.i18n.t('autoGrading.memoryUnit', { n: mb }),
      disabled: this.disabled(),
    })),
  );

  /**
   * Emits profile change when a new option is chosen.
   *
   * @param profileId selected profile id
   */
  onProfileChange(profileId: string): void {
    if (profileId) {
      this.profileChange.emit(profileId);
    }
  }

  /**
   * Emits numeric timeout change when a segmented button is chosen.
   *
   * @param value selected option string value
   */
  onTimeoutChange(value: string): void {
    this.timeoutEdited.set(false);
    this.timeoutCustomValue.set('');
    const numericValue = Number(value);
    if (!Number.isNaN(numericValue)) {
      this.timeoutChange.emit(numericValue);
    }
  }

  /**
   * Emits numeric memory change when a segmented button is chosen.
   *
   * @param value selected option string value
   */
  onMemoryChange(value: string): void {
    this.memoryEdited.set(false);
    this.memoryCustomValue.set('');
    const numericValue = Number(value);
    if (!Number.isNaN(numericValue)) {
      this.memoryChange.emit(numericValue);
    }
  }

  /**
   * Validates and emits numeric timeout change when custom input is edited.
   *
   * @param raw custom input string value
   */
  onTimeoutCustomChange(raw: string): void {
    this.timeoutCustomValue.set(raw);
    this.timeoutEdited.set(true);
    const { value } = this.timeoutValidation();
    if (value !== null) {
      this.timeoutChange.emit(value);
    }
  }

  /**
   * Validates and emits numeric memory change when custom input is edited.
   *
   * @param raw custom input string value
   */
  onMemoryCustomChange(raw: string): void {
    this.memoryCustomValue.set(raw);
    this.memoryEdited.set(true);
    const { value } = this.memoryValidation();
    if (value !== null) {
      this.memoryChange.emit(value);
    }
  }
}
