import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  input,
  linkedSignal,
  output,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import {
  GenericBadge,
  GenericButton,
  GenericButtonStyle,
  GenericCallout,
  GenericSelect,
  GenericSelectOption,
  GenericSkeleton,
} from '@2026-p4-fe/ui';
import { RegionalFormatService } from '../../../../../core/format';
import { userErrorMessage } from '../../../../../core/http/user-error-message';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { PermissionsService } from '../../../../../core/services/permissions.service';
import { ToastService } from '../../../../../core/services/toast.service';
import {
  CalibrationErrorCode,
  calibrationErrorCode,
  isNotFound,
  MAX_FINAL_MAE,
  MAX_INDIVIDUAL_ERROR,
  MIN_CASES,
} from '../../../data-access/calibration.models';
import {
  CourseCalibrationRunsService,
  CourseGoldenSetsService,
  CourseRubricsService,
  IdempotencyKeys,
  QUIET_WIRE,
} from '../../../data-access/course-calibration-api';
import { CalibrationContextPanelComponent } from '../../../ui/calibration-context-panel/calibration-context-panel.component';
import { CalibrationTab } from '../course-calibration-page.component';

/** Codes the start form explains; anything else is a generic failure. */
const START_ERRORS: Partial<Record<CalibrationErrorCode, string>> = {
  CALIBRATION_VERSIONS_NOT_PUBLISHED: 'courses.calibration.errors.versionsNotPublished',
  CALIBRATION_MODEL_NOT_SELECTED: 'courses.calibration.errors.modelNotSelected',
  CALIBRATION_GOLDEN_SET_INCOMPLETE: 'courses.calibration.errors.goldenSetIncomplete',
  PROVIDER_LIMITS_UNAVAILABLE: 'courses.calibration.errors.providerLimitsUnavailable',
};

/**
 * Calibración tab: the active calibration (an approved run is activated on its own), whether the
 * course is ready, the start form, and a way to the history of the runs.
 * No cancel button (the backend does not support it) and no model selector (the server picks it).
 */
// ui-review: a tab with a few versions, not a collection screen; the table is enough
@Component({
  selector: 'app-calibration-runs-tab',
  imports: [
    CalibrationContextPanelComponent,
    GenericBadge,
    GenericButton,
    GenericButtonStyle,
    GenericCallout,
    GenericSelect,
    GenericSkeleton,
    RouterLink,
    TPipe,
  ],
  templateUrl: './calibration-runs-tab.component.html',
  styleUrl: './calibration-runs-tab.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class CalibrationRunsTabComponent {
  private readonly runs = inject(CourseCalibrationRunsService);
  private readonly rubricsApi = inject(CourseRubricsService);
  private readonly goldenSetsApi = inject(CourseGoldenSetsService);
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);
  private readonly toast = inject(ToastService);
  private readonly permissions = inject(PermissionsService);
  private readonly destroyRef = inject(DestroyRef);

  readonly courseId = input.required<string>();
  readonly canWrite = input(false);
  /** A readiness link asks the page to open another tab. */
  readonly goToTab = output<CalibrationTab>();

  readonly maxMae = MAX_FINAL_MAE;
  readonly maxError = MAX_INDIVIDUAL_ERROR;

  // The tab explains every failed read where its data goes, so none of these reads is toasted.
  readonly active = this.runs.activeResource(() => this.courseId(), QUIET_WIRE);
  readonly rubrics = this.rubricsApi.rubricsResource(() => this.courseId(), QUIET_WIRE);
  readonly goldenSets = this.goldenSetsApi.goldenSetsResource(() => this.courseId(), QUIET_WIRE);

  /** 404 means "no active calibration": it is a state, not an error. */
  readonly limitsMissing = signal(false);
  readonly canLoadLimits = computed(() => this.permissions.can('manageAiProviders'));
  readonly activeMissing = computed(() => isNotFound(this.active.error()));
  readonly activeFailed = computed(() => !!this.active.error() && !this.activeMissing());

  /** Oldest first, whatever order the list came in, so `.at(-1)` is the newest. */
  readonly publishedRubrics = computed(() =>
    (this.rubrics.value()?.items ?? [])
      .filter(rubric => rubric.state === 'PUBLISHED')
      .sort((a, b) => a.version - b.version),
  );
  readonly publishedGoldenSets = computed(() =>
    (this.goldenSets.value()?.items ?? [])
      .filter(set => set.state === 'PUBLISHED' && (set.cases?.length ?? 0) >= MIN_CASES)
      // Versions are numbered per family: the creation date decides first, the version only
      // between sets created at the same time.
      .sort(
        (a, b) => (a.created_at ?? '').localeCompare(b.created_at ?? '') || a.version - b.version,
      ),
  );
  readonly rubricReady = computed(() => this.publishedRubrics().length > 0);
  readonly goldenSetReady = computed(() => this.publishedGoldenSets().length > 0);

  readonly rubricOptions = computed<GenericSelectOption[]>(() =>
    this.publishedRubrics().map(rubric => ({
      value: rubric.id,
      label: this.i18n.t('courses.calibration.start.versionOption', {
        name: rubric.name,
        version: rubric.version,
      }),
    })),
  );
  readonly goldenSetOptions = computed<GenericSelectOption[]>(() =>
    this.publishedGoldenSets().map(set => ({
      value: set.id,
      label: this.i18n.t('courses.calibration.start.goldenSetOption', {
        name: set.name,
        version: set.version,
        count: set.cases?.length ?? 0,
      }),
    })),
  );
  /** The newest published version is picked by default; the teacher can change it. */
  readonly rubricId = linkedSignal(() => this.publishedRubrics().at(-1)?.id ?? '');
  readonly goldenSetId = linkedSignal(() => this.publishedGoldenSets().at(-1)?.id ?? '');

  readonly starting = signal(false);
  readonly startError = signal<string | null>(null);
  private readonly startKeys = new IdempotencyKeys();

  /** @param tab tab a readiness link opens */
  open(tab: CalibrationTab): void {
    this.goToTab.emit(tab);
  }

  start(): void {
    const rubricId = this.rubricId();
    const goldenSetId = this.goldenSetId();
    if (!rubricId || !goldenSetId || this.starting()) {
      return;
    }
    this.starting.set(true);
    this.startError.set(null);
    this.limitsMissing.set(false);
    const courseId = this.courseId();
    this.startKeys
      .send(`${rubricId}|${goldenSetId}`, key =>
        this.runs.start(courseId, rubricId, goldenSetId, key),
      )
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.starting.set(false);
          this.toast.success(
            this.i18n.t('courses.calibration.start.started'),
            this.i18n.t('courses.calibration.start.startedBody'),
          );
        },
        error: (failure: unknown) => {
          this.starting.set(false);
          this.limitsMissing.set(calibrationErrorCode(failure) === 'PROVIDER_LIMITS_UNAVAILABLE');
          this.startError.set(
            this.rejectionText(failure, START_ERRORS, 'courses.calibration.errors.startFailed'),
          );
        },
      });
  }

  /** Reads again the versions the readiness checklist depends on. */
  retryReadiness(): void {
    this.rubrics.reload();
    this.goldenSets.reload();
  }

  /** @param iso instant @returns the instant with the configured regional format */
  date(iso: string): string {
    return this.regionalFormat.dateTime(iso);
  }

  /**
   * The text of a rejected request: the calibration code this action explains, else the shared
   * text of the backend code or agreed type, else what failed. Never the backend `detail`.
   *
   * @param failure the failed request
   * @param codes the texts this action has per calibration code
   * @param fallbackKey what failed, for any other failure
   */
  private rejectionText(
    failure: unknown,
    codes: Partial<Record<CalibrationErrorCode, string>>,
    fallbackKey: string,
  ): string {
    const code = calibrationErrorCode(failure);
    const key = code ? codes[code] : undefined;
    return key ? this.i18n.t(key) : userErrorMessage(failure, this.i18n, this.i18n.t(fallbackKey));
  }
}
