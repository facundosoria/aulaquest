import { NgTemplateOutlet } from '@angular/common';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  model,
  output,
  untracked,
} from '@angular/core';

import {
  GenericButtonStyle,
  GenericCallout,
  GenericFilterChipOption,
  GenericFilterChips,
  GenericInput,
  GenericSegmented,
  type GenericSegmentedOption,
  GenericSelect,
  type GenericSelectOption,
  GenericSwitch,
} from '@2026-p4-fe/ui';

import { I18nParams, I18nPort, TPipe } from '../../../../core/i18n';
import { CourseAiPermission } from '../../utils/course-ai-permission';
import { FieldHelpComponent } from '../field-help/field-help.component';
import { NumberStepperComponent } from '../number-stepper/number-stepper.component';
import {
  AI_TUTOR_MODES,
  AiTutorMode,
  CHALLENGE_ITEM_EFFECTS,
  CHALLENGE_SETTINGS_DEFAULTS,
  ChallengeGradingMode,
  ChallengeScoreRounding,
  ChallengeSettings,
  ChallengeTimeLimitAction,
  DEFAULT_TUTOR_MODE,
  INHERIT_TUTOR,
  CHALLENGE_CORRECTION_RELEASE_OPTIONS,
  hidesResultsUntilClose,
  isAiTutorMode,
} from '../../types/challenge-settings';

type ChallengeType = 'PRACTICAL' | 'THEORETICAL';
type IntegerField = 'timeLimitMinutes';

const INTEGER_RANGES: Record<IntegerField, { min: number; max: number }> = {
  timeLimitMinutes: { min: 1, max: 10080 },
};
const isOneOf = <Value extends string>(value: string, options: readonly Value[]): value is Value =>
  options.some(option => option === value);
const GRADING_MODES: readonly ChallengeGradingMode[] = ['AUTOMATIC', 'MIXED', 'MANUAL'];
const SCORE_ROUNDING_MODES: readonly ChallengeScoreRounding[] = ['HALF_UP', 'DOWN', 'NONE'];
const TIME_LIMIT_ACTIONS: readonly ChallengeTimeLimitAction[] = ['SUBMIT', 'CLOSE', 'MARK_LATE'];

/** Presentational controls for scoring, attempts and rewards. */
@Component({
  selector: 'app-challenge-rules-card',
  standalone: true,
  imports: [
    GenericButtonStyle,
    GenericCallout,
    GenericFilterChips,
    GenericInput,
    GenericSegmented,
    GenericSelect,
    GenericSwitch,
    NgTemplateOutlet,
    NumberStepperComponent,
    TPipe,
    FieldHelpComponent,
  ],
  templateUrl: './challenge-rules-card.component.html',
  styleUrl: './challenge-rules-card.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ChallengeRulesCardComponent {
  private readonly i18n = inject(I18nPort);

  readonly settings = model<ChallengeSettings>({ ...CHALLENGE_SETTINGS_DEFAULTS });
  /** Whether the loaded version still hides results until the due date; the next save changes that. */
  readonly resultsVisibilityRetired = computed(() => hidesResultsUntilClose(this.settings()));
  readonly approvalThreshold = model('60');
  /**
   * `retries` is stored by the page as a string: the number of attempts that do not consume a
   * life. The stepper and the select both show that number, never the paid attempts.
   */
  readonly retries = model('0');
  readonly type = input<ChallengeType>('PRACTICAL');
  readonly disabled = input(false);
  readonly validationErrors = input<Record<string, string>>({});
  readonly aiPermission = input<CourseAiPermission>('none');
  /** The challenge cannot use AI at all (its node or its course says no): the field is not offered. */
  readonly aiHidden = input(false);
  readonly aiLocked = input(false);
  readonly evaluatorAvailable = input(false);
  readonly evaluatorReason = input('');
  readonly aiEvaluator = model(false);
  readonly aiRetry = output<void>();
  /**
   * Retries to choose from («Reintentos») instead of typing the attempts. A page that fixes the
   * choices passes them; without them the attempts stepper stays.
   */
  readonly retryChoices = input<readonly number[] | null>(null);
  /**
   * Most minutes per attempt. A page that sets it shows the time as a switch (off: no limit) and,
   * on, hours and minutes typed up to this; without it the minutes stepper stays.
   */
  readonly timeLimitMax = input<number | null>(null);
  /** Minutes the switch gives back when it is turned on again. */
  private lastTimeLimit = 30;
  readonly timeHours = computed(() => Math.floor((this.timeLimit() ?? 0) / 60));
  readonly timeMinutes = computed(() => (this.timeLimit() ?? 0) % 60);
  /** Most hours the hours box takes: the whole hours of the maximum. */
  readonly timeHoursMax = computed(() => Math.floor((this.timeLimitMax() ?? 0) / 60));
  /** Shows the two AI uses as switches, each one on or off, instead of chips in a box. */
  readonly aiSwitches = input(false);
  /**
   * Which fields the card draws: all of them in its own card, or only the AI field, bare, for a
   * page that lays out the other rules itself. The validation and the settings effects run either way.
   */
  readonly fieldsShown = input<'all' | 'ai'>('all');
  /** Shows the store-items switch; a page that puts it on top of its item list hides it here. */
  readonly itemsField = input(true);
  /** False when no life is at stake (no lives, or an exam): there is no attempt without losing one. */
  readonly retriesShown = input(true);
  /**
   * Adds «inherit from the challenge» to the tutor type, for a page that edits a node: the node
   * either takes the tutor type of its challenge or sets its own.
   */
  readonly tutorInheritable = input(false);
  /** Whether the node takes the tutor type of its challenge; only read when it is inheritable. */
  readonly tutorInherited = model(false);
  /**
   * The tutor type of the challenge, so «inherit» can say which one the node takes. Null while the
   * page does not know it (or the challenge has no tutor): «inherit» then stays unnamed.
   */
  readonly challengeTutorMode = input<AiTutorMode | null>(null);
  /** Limits editing to selected rule groups; null preserves the card's usual behavior. */
  readonly editableFields = input<ReadonlySet<'retries' | 'timeLimit' | 'ai'> | null>(null);
  readonly fieldDisabled = (field: 'retries' | 'timeLimit' | 'ai') =>
    this.disabled() || (this.editableFields() !== null && !this.editableFields()!.has(field));
  readonly generalFieldDisabled = () => this.disabled() || this.editableFields() !== null;

  constructor() {
    // A theoretical challenge has no tutor: whatever the settings carried (a copy, a default)
    // must not leave the tutor on, or the AI would be enabled for a tutor that does not exist.
    effect(() => {
      if (this.tutorAvailable() || this.disabled() || !this.settings().llmAllowed) return;
      untracked(() => this.settings.update(current => ({ ...current, llmAllowed: false })));
    });
    let wasSingle: boolean | null = null;
    effect(() => {
      const single = Number(this.retries()) <= 0;
      const becameSingle = wasSingle === false && single;
      wasSingle = single;
      if (becameSingle && !this.disabled()) {
        untracked(() =>
          this.settings.update(current => ({
            ...current,
            cooldownMinutes: 0,
            retryPenaltyPercent: 0,
            countedAttempt: 'BEST',
          })),
        );
      }
    });
  }

  readonly gradingLocked = computed(() => this.type() === 'THEORETICAL');
  readonly approvalMax = computed(() => this.settings().maxScore);
  readonly retriesNumber = computed(() => {
    const retries = Number(this.retries());
    return Number.isFinite(retries) ? Math.max(0, Math.trunc(retries)) : 0;
  });
  readonly timeLimit = computed(() => this.settings().timeLimitMinutes);
  /**
   * How the threshold approves, worded like the grades breakdown (sheet row71). Empty while the
   * typed value is not a whole number inside the score scale: the field error says what is wrong
   * and the hint must not echo a value that would be refused ("Aprueba con más de -5").
   */
  readonly thresholdHint = computed(() => {
    this.i18n.lang();
    const value = this.approvalThreshold();
    const raw = value.trim();
    const number = Number(raw);
    if (raw === '' || !Number.isInteger(number) || number < 0 || number > this.approvalMax()) {
      return '';
    }
    return this.settings().thresholdInclusive
      ? this.i18n.t('challengeCreate.rules.thresholdAtLeast', { value })
      : this.i18n.t('challengeCreate.rules.thresholdOver', { value });
  });
  /** Id of the hint, unique per instance so two cards on one screen never collide. */
  readonly thresholdHintId = `threshold-hint-${crypto.randomUUID()}`;
  readonly options = computed(() => {
    this.i18n.lang();
    return {
      gradingMode: this.optionsFor(
        ['AUTOMATIC', 'MIXED', 'MANUAL'],
        'challengeCreate.rules.grading',
      ),
      scoreRounding: this.optionsFor(
        ['HALF_UP', 'DOWN', 'NONE'],
        'challengeCreate.rules.roundingOption',
      ),
      onTimeLimit: this.optionsFor(
        ['SUBMIT', 'CLOSE', 'MARK_LATE'],
        'challengeCreate.rules.timeLimitAction',
      ),
      correctionRelease: this.optionsFor(
        CHALLENGE_CORRECTION_RELEASE_OPTIONS,
        'challengeCreate.rules.correctionRelease',
      ),
    };
  });
  /** Mirrors the engine settings validation formerly owned by ChallengeSettingsFormComponent. */
  readonly errors = computed<Record<string, string>>(() => {
    this.i18n.lang();
    const settings = this.settings();
    const t = (key: string, params?: I18nParams): string => this.i18n.t(key, params);
    const errors: Record<string, string> = {};

    for (const field of Object.keys(INTEGER_RANGES) as IntegerField[]) {
      const value = settings[field];
      if (value === null) continue;
      const { min, max } = INTEGER_RANGES[field];
      if (!Number.isInteger(value) || value < min || value > max) {
        errors[field] = t('challengeSettings.validation.range', { min, max });
      }
    }

    // The engine refuses items without any allowed effect.
    if (settings.itemsAllowed && settings.allowedItemEffects.length === 0) {
      errors['allowedItemEffects'] = t('challengeSettings.validation.effectsRequired');
    }

    return errors;
  });
  /** Whether any setting would be rejected on save. */
  readonly hasErrors = computed(() => Object.keys(this.errors()).length > 0);

  /** Whether the tutor type has a place in the AI row: there is a Tutor and the course allows AI. */
  readonly levelOffered = computed(() => !this.aiHidden() && this.tutorAvailable());

  /**
   * Whether the tutor type is shown. With the Tutor off it keeps its room in the row, hidden, so
   * the Evaluator never moves when the Tutor is switched.
   */
  readonly levelShown = computed(() => this.levelOffered() && this.settings().llmAllowed);

  /** Whether the node takes the tutor type of its challenge, which the pill then shows as chosen. */
  readonly levelInherited = computed(() => this.tutorInheritable() && this.tutorInherited());

  /** The tutor type shown as chosen: the docent's, or the one the engine applies when none is sent. */
  readonly tutorValue = computed(() => {
    if (this.levelInherited()) return INHERIT_TUTOR;
    const chosen = this.settings().tutorMode;
    return isAiTutorMode(chosen) ? chosen : DEFAULT_TUTOR_MODE;
  });

  /**
   * The three tutor types, preceded by «inherit» on a node, which names the challenge's tutor when
   * it is known. No AI at all is the Tutor switched off, not a type.
   */
  readonly tutorOptions = computed<GenericSegmentedOption[]>(() => {
    this.i18n.lang();
    const locked = this.aiDisabled() || this.fieldDisabled('ai');
    const modes = AI_TUTOR_MODES.map(mode => ({
      value: mode,
      label: this.i18n.t(`challengeCreate.rules.tutorMode.${mode}`),
      disabled: locked,
    }));
    if (!this.tutorInheritable()) return modes;
    const inherited = this.challengeTutorMode();
    return [
      {
        value: INHERIT_TUTOR,
        label: inherited
          ? this.i18n.t('challengeCreate.rules.tutorInheritNamed', {
              tutor: this.i18n.t(`challengeCreate.rules.tutorMode.${inherited}`),
            })
          : this.i18n.t('challengeCreate.rules.tutorInherit'),
        disabled: locked,
      },
      ...modes,
    ];
  });

  /** Sets the tutor type; anything that is not «inherit» or one of the three types is ignored. */
  setTutorMode(value: string | undefined): void {
    if (!this.levelShown()) return;
    if (value === INHERIT_TUTOR) {
      if (this.tutorInheritable()) this.tutorInherited.set(true);
      return;
    }
    const tutorMode = AI_TUTOR_MODES.find(candidate => candidate === value);
    if (tutorMode === undefined) return;
    // Own type first, so a page that listens to both sees the node leave «inherit» before it
    // reads the type.
    if (this.tutorInheritable()) this.tutorInherited.set(false);
    this.updateSettings({ tutorMode });
  }

  updateGradingMode(value: string): void {
    if (this.gradingLocked() || !isOneOf(value, GRADING_MODES)) return;
    this.updateSettings({ gradingMode: value });
  }

  updateRounding(value: string): void {
    if (!isOneOf(value, SCORE_ROUNDING_MODES)) return;
    this.updateSettings({ scoreRounding: value });
  }

  updateCorrectionRelease(value: string): void {
    if (!isOneOf(value, CHALLENGE_CORRECTION_RELEASE_OPTIONS)) return;
    this.updateSettings({ correctionRelease: value });
  }

  updateThreshold(value: string): void {
    this.approvalThreshold.set(value);
  }

  updateRetries(value: number | null): void {
    if (value === null) return;
    this.retries.set(String(Math.max(0, Math.trunc(value))));
  }

  /** The retry choices, plus the value already held when it is not one of them (an edit). */
  readonly retryOptions = computed<GenericSelectOption[]>(() => {
    const current = Number(this.retries());
    const held = Number.isInteger(current) && current >= 0 ? [current] : [];
    return [...new Set([...(this.retryChoices() ?? []), ...held])]
      .sort((a, b) => a - b)
      .map(value => ({ value: String(value), label: String(value) }));
  });

  setRetries(value: string): void {
    if (/^\d+$/.test(value)) this.retries.set(value);
  }

  /** The time switch: off is no limit; on gives back the time last set, or half an hour. */
  setTimeLimitOn(on: boolean): void {
    if (!on) {
      // A zero is not worth giving back: the switch then returns to the time before it.
      const current = this.timeLimit();
      if (current) this.lastTimeLimit = current;
      this.updateTimeLimit(null);
      return;
    }
    this.updateTimeLimit(Math.min(this.lastTimeLimit, this.timeLimitMax() ?? Infinity));
  }

  /** Typed hours: an empty box is zero, and more than the maximum is the maximum. */
  setTimeHours(value: string): void {
    const hours = Number(value);
    if (!Number.isInteger(hours)) return;
    this.setTimeParts(Math.min(Math.max(hours, 0), this.timeHoursMax()), this.timeMinutes());
  }

  /** Typed minutes: an empty box is zero, and an hour or more is 59. */
  setTimeMinutes(value: string): void {
    const minutes = Number(value);
    if (!Number.isInteger(minutes)) return;
    this.setTimeParts(this.timeHours(), Math.min(Math.max(minutes, 0), 59));
  }

  /** Hours and minutes back into minutes, within the maximum. Zero stays, flagged as an error. */
  private setTimeParts(hours: number, minutes: number): void {
    this.updateTimeLimit(Math.min(hours * 60 + minutes, this.timeLimitMax() ?? Infinity));
  }

  /** One AI use switched on or off; the other keeps its state. */
  setAiUse(use: 'tutor' | 'evaluator', on: boolean): void {
    const uses = new Set(this.aiUses());
    if (on) uses.add(use);
    else uses.delete(use);
    this.setAiUses([...uses]);
  }

  updateTimeLimit(value: number | null): void {
    this.settings.update(current => ({
      ...current,
      timeLimitMinutes: value,
      onTimeLimit: value === null ? null : (current.onTimeLimit ?? this.defaultTimeLimitAction()),
    }));
  }

  updateTimeLimitAction(value: string): void {
    if (this.timeLimit() === null || !isOneOf(value, TIME_LIMIT_ACTIONS)) return;
    this.updateSettings({ onTimeLimit: value });
  }

  defaultAction(): ChallengeTimeLimitAction {
    return this.defaultTimeLimitAction();
  }

  updateItemsAllowed(allowed: boolean): void {
    this.settings.update(current =>
      allowed
        ? {
            ...current,
            itemsAllowed: true,
            // The engine refuses items without an allowed effect: switching them on allows all.
            allowedItemEffects: current.allowedItemEffects.length
              ? current.allowedItemEffects
              : CHALLENGE_ITEM_EFFECTS.map(effect => effect.alias),
          }
        : { ...current, itemsAllowed: false, allowedItemEffects: [], maxItemsPerAttempt: null },
    );
  }

  /**
   * Whether the challenge has a tutor to turn on. A theoretical challenge has none: the AI only
   * suggests the correction of its open answers, so only the evaluator is offered.
   */
  readonly tutorAvailable = computed(() => this.type() !== 'THEORETICAL');

  readonly aiDisabled = computed(
    () => this.disabled() || this.aiLocked() || this.aiPermission() !== 'allowed',
  );
  readonly evaluatorDisabled = computed(() => this.aiDisabled() || !this.evaluatorAvailable());

  /** Visible reason the Evaluator chip is unavailable; the locked/denied notice already explains the rest. */
  readonly evaluatorReasonText = computed(() => {
    this.i18n.lang();
    const reason = this.evaluatorReason();
    if (!reason || this.aiLocked() || this.aiPermission() !== 'allowed') return undefined;
    const key = reason.includes('.') ? reason : `challengeCreate.rules.aiEvaluatorReason.${reason}`;
    return this.i18n.t(key);
  });

  readonly aiHintKey = computed(() => {
    if (this.aiLocked()) {
      return 'challengeCreate.rules.aiEditLocked';
    }
    switch (this.aiPermission()) {
      case 'checking':
        return 'challengeCreate.rules.aiChecking';
      case 'allowed':
        return 'challengeCreate.rules.aiHelp';
      case 'denied':
        return 'challengeCreate.rules.aiDenied';
      case 'unknown':
        return 'challengeCreate.rules.aiUnknown';
      case 'none':
      default:
        return 'challengeCreate.rules.aiNoCourse';
    }
  });

  /** The AI block shows its reason on screen instead of in the field help while it cannot be used. */
  readonly aiNotice = computed(() => this.aiLocked() || this.aiPermission() !== 'allowed');
  readonly aiHintText = computed(() => {
    this.i18n.lang();
    return this.i18n.t(this.aiHintKey());
  });

  /** Where the AI is used: the Tutor follows `llm_allowed`, the Evaluator travels on its own. */
  readonly aiUses = computed(() => [
    ...(this.tutorAvailable() && this.settings().llmAllowed ? ['tutor'] : []),
    ...(this.aiEvaluator() ? ['evaluator'] : []),
  ]);
  readonly aiUseOptions = computed<GenericFilterChipOption[]>(() => {
    this.i18n.lang();
    return [
      ...(this.tutorAvailable()
        ? [
            {
              value: 'tutor',
              label: this.i18n.t('challengeCreate.rules.aiTutor'),
              disabled: this.aiDisabled(),
            },
          ]
        : []),
      {
        value: 'evaluator',
        label: this.i18n.t('challengeCreate.rules.aiEvaluator'),
        disabled: this.evaluatorDisabled(),
      },
    ];
  });

  setAiUses(uses: string[]): void {
    const tutor = this.tutorAvailable() && uses.includes('tutor');
    const evaluator = uses.includes('evaluator');
    if (!this.aiDisabled() && tutor !== this.settings().llmAllowed) {
      this.updateSettings({
        llmAllowed: tutor,
        // The tutor type travels with the Tutor: on starts at the engine's own default, off has none.
        // A node keeps its choice apart: the Tutor switch only says whether it is on.
        ...(!this.tutorInheritable() ? { tutorMode: tutor ? DEFAULT_TUTOR_MODE : null } : {}),
      });
    }
    if (!this.evaluatorDisabled() && evaluator !== this.aiEvaluator()) {
      this.aiEvaluator.set(evaluator);
    }
  }

  readonly canRetryAi = computed(() => this.aiPermission() === 'unknown' && !this.aiLocked());

  retryAiPermission(): void {
    if (this.canRetryAi()) {
      this.aiRetry.emit();
    }
  }

  private updateSettings(patch: Partial<ChallengeSettings>): void {
    this.settings.update(current => ({ ...current, ...patch }));
  }

  private defaultTimeLimitAction(): ChallengeTimeLimitAction {
    return this.type() === 'THEORETICAL' ? 'SUBMIT' : 'MARK_LATE';
  }

  private optionsFor(
    values: readonly string[],
    prefix: string,
  ): { value: string; label: string }[] {
    return values.map(value => ({ value, label: this.i18n.t(`${prefix}.${value}`) }));
  }
}
