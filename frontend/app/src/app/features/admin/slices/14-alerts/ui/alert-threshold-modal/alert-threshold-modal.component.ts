import {
  ChangeDetectionStrategy,
  Component,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import {
  GenericButton,
  GenericCallout,
  GenericDrawer,
  GenericInput,
  GenericSelect,
  GenericSelectOption,
  GenericSwitch,
} from '@2026-p4-fe/ui';

import {
  ALERT_INDICATORS,
  ALERT_INDICATOR_UNITS,
  AlertIndicator,
  AlertThreshold,
  AlertThresholdRequest,
  OPERATIONAL_ALERT_INDICATORS,
} from '../../data-access/alerts.models';
import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import { CoursePickerComponent } from '../../../../ui/course-picker/course-picker.component';
import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { indicatorName, unitText } from '../../data-access/alert-labels';

/**
 * Shortest valid duration and distance between two valid ones, in minutes (the backend accepts a
 * duration only when it is at least 15 and a multiple of 15).
 */
const DURATION_STEP_MINUTES = 15;

/**
 * Presentational form to create or edit an alert threshold, shown in a drawer over the page
 * (the thresholds table stays behind it).
 */
@Component({
  selector: 'app-alert-threshold-modal',
  standalone: true,
  imports: [
    CoursePickerComponent,
    OverlayFocusDirective,
    GenericButton,
    GenericCallout,
    GenericDrawer,
    GenericInput,
    GenericSelect,
    GenericSwitch,
    TPipe,
  ],
  templateUrl: './alert-threshold-modal.component.html',
  styleUrl: './alert-threshold-modal.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class AlertThresholdModalComponent {
  private readonly i18n = inject(I18nPort);

  /** Whether the modal is open. */
  readonly isOpen = input<boolean>(false);

  /** Whether a mutation is currently in progress. */
  readonly isSaving = input<boolean>(false);

  /** Why the last save failed, shown inside the drawer, which covers the page behind it. */
  readonly saveError = input<string | null>(null);

  /** Threshold being edited, or null if creating a new one. */
  readonly initialThreshold = input<AlertThreshold | null>(null);

  /**
   * Existing thresholds used to detect duplicate rules in creation mode.
   * Note: If this collection is filtered (e.g. by courseFilter), client detection
   * may be partial; the backend HTTP 409 conflict acts as the canonical source of truth.
   */
  readonly existingThresholds = input<AlertThreshold[]>([]);

  /** Names of the courses by id, to name the course of a duplicate threshold. */
  readonly courseNames = input<ReadonlyMap<string, string>>(new Map());

  /** Emitted with the payload when saving. */
  readonly save = output<AlertThresholdRequest>();

  /** Emitted when closing or canceling the modal. */
  readonly modalClosed = output<void>();

  readonly indicators = ALERT_INDICATORS;

  /**
   * Shortest duration and distance between two valid ones: the `min` and `step` of the field, so its
   * − and + move between multiples of 15.
   */
  readonly durationStep = DURATION_STEP_MINUTES;

  readonly isEditing = computed(() => this.initialThreshold() !== null);

  /**
   * Indicators as options of the indicator select.
   * In creation mode, indicators without operational telemetry (DROPOUT_RATE, CSAT)
   * are excluded. In edit mode, all indicators are kept so historical thresholds remain viewable.
   */
  readonly indicatorOptions = computed<GenericSelectOption[]>(() => {
    this.i18n.lang();
    const allowed = this.isEditing() ? this.indicators : OPERATIONAL_ALERT_INDICATORS;
    return allowed.map(item => ({
      value: item,
      label: indicatorName(this.i18n, item),
    }));
  });

  readonly indicator = signal<AlertIndicator>('FAILURE_RATE');
  readonly courseId = signal<string>('');
  readonly minValue = signal<number | null>(null);
  readonly maxValue = signal<number | null>(null);
  readonly minText = signal<string>('');
  readonly maxText = signal<string>('');
  readonly durationMinutes = signal<number | null>(null);
  readonly durationText = signal<string>('');
  readonly enabled = signal<boolean>(true);

  /** Set on the first edit of a limit, course, or on a save attempt: errors show only after that. */
  readonly showErrors = signal<boolean>(false);
  readonly hasSubmitted = signal<boolean>(false);

  constructor() {
    effect(() => {
      const open = this.isOpen();
      const threshold = this.initialThreshold();

      if (open) {
        if (threshold) {
          this.indicator.set(threshold.indicator);
          this.courseId.set(threshold.courseId ?? '');
          this.minValue.set(threshold.minValue);
          this.maxValue.set(threshold.maxValue);
          this.minText.set(threshold.minValue != null ? String(threshold.minValue) : '');
          this.maxText.set(threshold.maxValue != null ? String(threshold.maxValue) : '');
          this.durationMinutes.set(threshold.durationMinutes ?? null);
          this.durationText.set(
            threshold.durationMinutes != null ? String(threshold.durationMinutes) : '',
          );
          this.enabled.set(threshold.enabled);
          this.showErrors.set(false);
          this.hasSubmitted.set(false);
        } else {
          this.resetForm();
        }
      }
    });
  }

  resetForm(): void {
    this.indicator.set('FAILURE_RATE');
    this.courseId.set('');
    this.minValue.set(null);
    this.maxValue.set(null);
    this.minText.set('');
    this.maxText.set('');
    this.durationMinutes.set(null);
    this.durationText.set('');
    this.enabled.set(true);
    this.showErrors.set(false);
    this.hasSubmitted.set(false);
  }

  /**
   * Keeps the indicator when the select reports a known one.
   *
   * @param value value reported by the select.
   */
  onIndicatorChange(value: string): void {
    const known = this.indicators.find(item => item === value);
    if (known) {
      this.indicator.set(known);
      this.showErrors.set(true);
    }
  }

  /**
   * Keeps the course picked and marks the form as interacted.
   *
   * @param value id of the course picked; empty for the whole platform.
   */
  onCourseIdChange(value: string): void {
    this.courseId.set(value);
    this.showErrors.set(true);
  }

  /**
   * Reads the minimum limit from its field; an empty field means no limit.
   * Supports both comma and dot decimal separators.
   *
   * @param value text typed in the field.
   */
  onMinChange(value: string): void {
    this.showErrors.set(true);
    this.minText.set(value);
    const trimmed = value.trim();
    if (trimmed === '') {
      this.minValue.set(null);
      return;
    }
    const normalized = trimmed.replace(',', '.');
    this.minValue.set(Number(normalized));
  }

  /**
   * Reads the maximum limit from its field; an empty field means no limit.
   * Supports both comma and dot decimal separators.
   *
   * @param value text typed in the field.
   */
  onMaxChange(value: string): void {
    this.showErrors.set(true);
    this.maxText.set(value);
    const trimmed = value.trim();
    if (trimmed === '') {
      this.maxValue.set(null);
      return;
    }
    const normalized = trimmed.replace(',', '.');
    this.maxValue.set(Number(normalized));
  }

  /**
   * Reads evaluation duration in minutes from its field; an empty field means no duration limit.
   *
   * @param value text typed in the field.
   */
  onDurationChange(value: string): void {
    this.showErrors.set(true);
    this.durationText.set(value);
    const trimmed = value.trim();
    if (trimmed === '') {
      this.durationMinutes.set(null);
      return;
    }
    const parsed = Number(trimmed);
    this.durationMinutes.set(parsed);
  }

  readonly currentUnit = computed(() => ALERT_INDICATOR_UNITS[this.indicator()] ?? null);

  /** The unit of the indicator as the user reads it, for the labels of the limits. */
  readonly currentUnitText = computed(() => {
    this.i18n.lang();
    return unitText(this.i18n, this.currentUnit());
  });

  /** Error text when a duplicate threshold exists for the indicator and scope. */
  readonly duplicateError = computed<string>(() => {
    this.i18n.lang();
    if (this.isEditing()) {
      return '';
    }
    const rawTarget = this.courseId().trim();
    const targetCourseNormalized = rawTarget ? rawTarget.toLowerCase() : null;

    const duplicate = this.existingThresholds().find(th => {
      const existingCourseNormalized = th.courseId?.trim()
        ? th.courseId.trim().toLowerCase()
        : null;
      return (
        th.indicator === this.indicator() && existingCourseNormalized === targetCourseNormalized
      );
    });

    if (duplicate) {
      // The course is named, never shown by its identifier.
      const courseName = this.courseNames().get(duplicate.courseId ?? '');
      const indicator = indicatorName(this.i18n, this.indicator());
      if (!targetCourseNormalized) {
        return this.t('duplicateGlobal', { indicator });
      }
      return courseName
        ? this.t('duplicateCourse', { indicator, course: courseName })
        : this.t('duplicatePickedCourse', { indicator });
    }
    return '';
  });

  /** Error text for the minimum boundary input. */
  readonly minError = computed<string>(() => {
    this.i18n.lang();
    const min = this.minValue();
    if (min !== null && !Number.isFinite(min)) {
      return this.t('invalidNumber');
    }
    if (min !== null && min < 0) {
      return this.t('minNegative');
    }
    if (this.currentUnit() === 'percent' && min !== null && min > 100) {
      return this.t('minPercent');
    }
    const max = this.maxValue();
    if (
      min !== null &&
      max !== null &&
      Number.isFinite(min) &&
      Number.isFinite(max) &&
      min >= 0 &&
      max >= 0 &&
      min > max
    ) {
      return this.t('minAboveMax');
    }
    return '';
  });

  /** Error text for the maximum boundary input. */
  readonly maxError = computed<string>(() => {
    this.i18n.lang();
    const max = this.maxValue();
    if (max !== null && !Number.isFinite(max)) {
      return this.t('invalidNumber');
    }
    if (max !== null && max < 0) {
      return this.t('maxNegative');
    }
    if (this.currentUnit() === 'percent' && max !== null && max > 100) {
      return this.t('maxPercent');
    }
    return '';
  });

  /**
   * Error text for the duration minutes input (>= 15 and multiple of 15).
   *
   * An empty duration means "no limit": the alert triggers on the first evaluation outside the
   * range. The payload always carries the field, so on update an empty field sends an explicit
   * null and the backend clears a stored duration (tpi-backoffice#303).
   */
  readonly durationError = computed<string>(() => {
    this.i18n.lang();
    const duration = this.durationMinutes();
    if (duration === null) {
      return '';
    }
    if (!Number.isFinite(duration) || !Number.isInteger(duration)) {
      return this.t('invalidNumber');
    }
    if (duration < DURATION_STEP_MINUTES || duration % DURATION_STEP_MINUTES !== 0) {
      return this.t('durationMinMultiple');
    }
    return '';
  });

  /**
   * Form-level error for issues not bound to an individual input field:
   * duplicate rules across indicator/course, or neither boundary being specified.
   */
  readonly globalError = computed<string | null>(() => {
    if (this.duplicateError()) {
      return this.duplicateError();
    }
    if (this.hasSubmitted() && this.minValue() === null && this.maxValue() === null) {
      return this.t('noLimit');
    }
    return null;
  });

  /**
   * Combined validation error for gating form submission.
   * Evaluates field and form-level errors in deterministic order without duplicating rules.
   */
  readonly validationError = computed<string | null>(() => {
    const first = [
      this.duplicateError(),
      this.minError(),
      this.maxError(),
      this.durationError(),
    ].find(Boolean);
    if (first) {
      return first;
    }
    return this.minValue() === null && this.maxValue() === null ? this.t('noLimit') : null;
  });

  /** A validation message of the form, in the user's language. */
  private t(key: string, params?: Record<string, string>): string {
    return this.i18n.t(`admin.alerts.thresholdModal.errors.${key}`, params);
  }

  onSave(): void {
    // Enter in a field submits the form even while the save button is disabled.
    if (this.isSaving()) {
      return;
    }
    this.showErrors.set(true);
    this.hasSubmitted.set(true);
    if (this.validationError()) {
      return;
    }

    const payload: AlertThresholdRequest = {
      indicator: this.indicator(),
      courseId: this.courseId().trim() || null,
      minValue: this.minValue(),
      maxValue: this.maxValue(),
      durationMinutes: this.durationMinutes(),
      enabled: this.enabled(),
    };

    this.save.emit(payload);
  }
}
