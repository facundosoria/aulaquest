import {
  ChangeDetectionStrategy,
  Component,
  computed,
  input,
  linkedSignal,
  inject,
  output,
  signal,
} from '@angular/core';

import {
  GenericButton,
  GenericCallout,
  GenericCheckbox,
  GenericInput,
  GenericDrawer,
  GenericSelect,
  GenericSelectOption,
  GenericTabs,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../../core/a11y/overlay-focus.directive';
import {
  DEFAULT_SYSTEM_SETTINGS,
  ReportLimits,
} from '../../../../../../core/config/system-settings';
import { I18nPort, TPipe } from '../../../../../../core/i18n';

import {
  ReportConfig,
  ReportDimension,
  ReportMetric,
  MetricAvailability,
  ReportMetricInfo,
  ReportTemplate,
  RiskLevel,
} from '../../../../data-access/reports.models';
import {
  dimensionLabel,
  metricLabel,
  reportSourceLabel,
  NOT_PROVIDED_REASONS,
  RETIRED_METRICS,
  TemplateSaveRequest,
  sortTemplates,
} from '../../data-access/report-builder.models';
import { riskLevelLabel, translatedOr } from '../../../../data-access/risk-labels';
import {
  REPORT_CONFIG_ERROR_KEYS,
  ReportConfigError,
  validateReportConfig,
} from '../../data-access/report-config.validation';
import {
  COHORT_GROUP_BY,
  hasAssignmentMetric,
  hasCohortMetric,
  hasOutcomeMetric,
  hasSurveyMetric,
} from '../../data-access/cohort-metrics';
import { CoursePickerComponent } from '../../../../ui/course-picker/course-picker.component';
import { defaultPeriodStartIsoDate, todayIsoDate } from '../../../../utils/date-range.util';

/** Message shown when a non-ADMIN leaves the course empty (only ADMIN reads the whole platform). */
// i18n-exempt: Spanish fallback; the dictionaries hold the translation
export const COURSE_REQUIRED_MESSAGE = 'Indicá el curso del reporte.';

/** Message shown on a date field when the picked day is in the future. */
// i18n-exempt: Spanish fallback; the dictionaries hold the translation
export const FUTURE_DATE_MESSAGE = 'No podés elegir una fecha futura.';

/** Message shown on the start field when it is later than the end date. */
export const START_AFTER_END_MESSAGE = 'La fecha de inicio no puede ser posterior a la de fin.';

/** Sections of the definition; only the active one is shown, to keep the form short. */
export type FilterTab = 'metrics' | 'groupBy' | 'risk';

const DIMENSIONS: ReportDimension[] = ['WEEK', 'CHALLENGE', 'RISK_LEVEL', 'COURSE'];
const RISK_LEVELS: RiskLevel[] = ['RED', 'YELLOW', 'GREEN'];

/** One checkbox of a closed list, with its label already resolved. */
interface Choice<T extends string> {
  value: T;
  label: string;
  /** True when the option cannot be picked today. */
  disabled?: boolean;
  /** Why it cannot be picked; unavailable metrics are grouped under it. */
  description?: string;
  /** Catalog availability; it orders the groups of unavailable metrics. */
  availability?: MetricAvailability;
}

/** Unavailable metrics that share one reason. */
interface UnavailableGroup {
  reason: string;
  choices: Choice<ReportMetric>[];
}

/** Order of the groups of unavailable metrics: the ones that are coming first. */
const UNAVAILABLE_ORDER: readonly MetricAvailability[] = ['AWAITING_CONTRACT', 'NOT_PROVIDED'];

/** Reason of a metric whose availability this screen does not know yet. */
// i18n-exempt: Spanish fallback; the dictionaries hold the translation
export const UNKNOWN_AVAILABILITY_REASON = 'Todavía no está disponible.';

/**
 * Why a metric of the catalog cannot be used yet, in the words of the screen. The backend
 * note is not shown: it is an English caveat that names internal theme codes, so the reason
 * is built from the availability and the source of the metric.
 *
 * @param info catalog entry
 * @returns the reason, or an empty string for an available metric
 */
export function metricUnavailableReason(info: ReportMetricInfo, i18n?: I18nPort): string {
  // An own key only: a code like "toString" must not resolve to a prototype member.
  const source = reportSourceLabel(info.sourceTeam, i18n);
  switch (info.availability) {
    case 'AVAILABLE':
      return '';
    case 'AWAITING_CONTRACT':
      return translatedOr(
        i18n,
        `admin.reportBuilder.availability.${source ? 'awaitingSource' : 'awaitingUnknown'}`,
        source
          ? // i18n-exempt: Spanish fallback; the dictionaries hold the translation
            `Se habilita cuando se complete la integración con el módulo de ${source}.`
          : // i18n-exempt: Spanish fallback; the dictionaries hold the translation
            'Se habilita cuando se complete la integración con su fuente de datos.',
        { source: source ?? '' },
      );
    case 'NOT_PROVIDED':
      if (Object.hasOwn(NOT_PROVIDED_REASONS, info.metric)) {
        return translatedOr(
          i18n,
          'admin.reportBuilder.availability.aiTutorUsage',
          NOT_PROVIDED_REASONS[info.metric] ?? '',
        );
      }
      return translatedOr(
        i18n,
        `admin.reportBuilder.availability.${source ? 'notProvidedSource' : 'notProvidedUnknown'}`,
        source
          ? // i18n-exempt: Spanish fallback; the dictionaries hold the translation
            `El módulo de ${source} no informa este dato.`
          : 'Su fuente de datos no informa este dato.',
        { source: source ?? '' },
      );
    default: {
      // A new availability fails the build here; at runtime it still gets a neutral reason.
      const _unexpected: never = info.availability;
      return translatedOr(
        i18n,
        'admin.reportBuilder.availability.unknown',
        UNKNOWN_AVAILABILITY_REASON,
      );
    }
  }
}

/** Shape of GenericTabs items; the UI kit does not export its type. */
interface FilterTabItem {
  id: FilterTab;
  label: string;
}

/**
 * Presentational form of the report builder (15-T8). The scope (template,
 * course and period) sits in one row and the long lists (metrics, grouping,
 * risk filter) share a tab strip, so the form stays short; a summary line
 * shows every choice at once. It emits a validated ReportConfig to run, a save
 * request from the "save as template" dialog and the template picked to load;
 * it never calls the backend. Each field follows `preset`, so loading a
 * template refills the form.
 * Text and date fields are `GenericInput`s: the kit ties each label to its input and its
 * error message (WCAG 1.3.1 / 4.1.2).
 */
@Component({
  selector: 'app-report-config-form',
  imports: [
    CoursePickerComponent,
    OverlayFocusDirective,
    GenericButton,
    GenericCallout,
    GenericCheckbox,
    GenericInput,
    GenericDrawer,
    GenericSelect,
    GenericTabs,
    TPipe,
  ],
  templateUrl: './report-config-form.component.html',
  styleUrl: './report-config-form.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class ReportConfigFormComponent {
  /** Active report limits supplied by the smart page; the seed covers an unavailable settings read. */
  readonly reportLimits = input<ReportLimits>(DEFAULT_SYSTEM_SETTINGS.reportLimits);
  /** Metric catalog the backend offers (GET /reports/metrics), with each metric availability. */
  readonly metrics = input.required<ReportMetricInfo[]>();

  /** True for a non-ADMIN: the platform scope (no course) is ADMIN only. */
  readonly requiresCourse = input(false);

  /** Names of the courses by id: the summary says the course by its name, never by its id. */
  readonly courseNames = input<ReadonlyMap<string, string>>(new Map());

  /** True while a report is running, to block a second submit. */
  readonly running = input(false);

  /** True while a template is being saved, to block a second save. */
  readonly saving = input(false);

  /** False hides "save as template": saving needs `backoffice.reports.write`, not only the read. */
  readonly canSaveTemplates = input(true);

  /** Definition to load into the form (a template); a new object refills every field. */
  readonly preset = input<ReportConfig | null>(null);

  /** Templates owned by the caller, offered in the template picker. */
  readonly templates = input<ReportTemplate[]>([]);

  /** True when the templates could not be loaded. */
  readonly templatesUnavailable = input(false);

  /** Emitted with a valid definition when the user runs the report. */
  readonly configSubmitted = output<ReportConfig>();

  /** Emitted with a valid definition and a name when the user saves it as a template. */
  readonly templateSaveRequested = output<TemplateSaveRequest>();

  /** Emitted with the template the user picked, to load it into the form. */
  readonly templateSelected = output<ReportTemplate>();

  /** Emitted when the user retries loading the templates. */
  readonly templatesReloadRequested = output<void>();

  private readonly i18n = inject(I18nPort);

  readonly courseId = linkedSignal(() => this.preset()?.courseId ?? '');
  readonly selectedMetrics = linkedSignal<ReportMetric[]>(() =>
    (this.preset()?.metrics ?? []).filter(metric => !RETIRED_METRICS.includes(metric)),
  );
  readonly groupBy = linkedSignal<ReportDimension[]>(() => [...(this.preset()?.groupBy ?? [])]);
  readonly riskLevels = linkedSignal<RiskLevel[]>(() => [...(this.preset()?.riskLevels ?? [])]);
  /** Settings may arrive later; refresh only an untouched default and preserve user/template dates. */
  readonly from = linkedSignal<{ preset: ReportConfig | null; defaultFrom: string }, string>({
    source: () => ({
      preset: this.preset(),
      defaultFrom: defaultPeriodStartIsoDate(new Date(), this.reportLimits().defaultDays),
    }),
    computation: (source, previous) => {
      if (
        previous?.source.preset === source.preset &&
        previous.value !== previous.source.defaultFrom
      ) {
        return previous.value;
      }
      const value = source.preset?.from;
      return value && value.trim() !== '' ? value : source.defaultFrom;
    },
  });
  readonly to = linkedSignal(() => {
    const value = this.preset()?.to;
    return value && value.trim() !== '' ? value : todayIsoDate();
  });

  /** Local today (`yyyy-MM-dd`): caps the pickers; refreshed when a date field takes focus. */
  readonly today = signal(todayIsoDate());

  /** Errors are shown only after the first attempt; loading a template starts over. */
  readonly attempted = linkedSignal(() => {
    this.preset();
    return false;
  });

  readonly activeTab = signal<FilterTab>('metrics');

  readonly saveDialogOpen = signal(false);
  readonly templateName = signal('');
  readonly templateFavorite = signal(false);
  readonly saveAttempted = signal(false);

  readonly templateNameError = computed(() => {
    this.i18n.lang();
    return this.saveAttempted() && this.templateName().trim() === ''
      ? this.i18n.t('admin.reportBuilder.form.templateNameRequired')
      : '';
  });

  readonly sortedTemplates = computed(() => sortTemplates(this.templates()));

  /** Templates as options of the picker; favorites carry a star. */
  readonly templateOptions = computed<GenericSelectOption[]>(() =>
    this.sortedTemplates().map(template => ({
      value: String(template.id),
      label: `${template.favorite ? '★ ' : ''}${template.name}`,
    })),
  );

  /** Changes after every pick, so the picker is recreated and shows its prompt again. */
  readonly pickerKey = signal(0);

  readonly metricChoices = computed<Choice<ReportMetric>[]>(() => {
    this.i18n.lang();
    return this.metrics()
      .filter(info => !RETIRED_METRICS.includes(info.metric))
      .map(info => ({
        value: info.metric,
        label: metricLabel(info.metric, this.i18n),
        disabled: info.availability !== 'AVAILABLE',
        description: metricUnavailableReason(info, this.i18n),
        availability: info.availability,
      }));
  });

  /** Metrics currently supported and selectable in the builder. */
  readonly availableMetricChoices = computed<Choice<ReportMetric>[]>(() =>
    this.metricChoices().filter(choice => !choice.disabled),
  );

  /** Metrics pending integration or contract agreement, displayed grouped and disabled. */
  readonly unavailableMetricChoices = computed<Choice<ReportMetric>[]>(() =>
    this.metricChoices().filter(choice => choice.disabled),
  );

  /**
   * Unavailable metrics grouped by their reason, so each reason shows once as the heading
   * of its metrics: the ones awaiting an integration first, each group in catalog order.
   */
  readonly unavailableMetricGroups = computed<UnavailableGroup[]>(() => {
    const rank = (choice: Choice<ReportMetric>): number => {
      const position = UNAVAILABLE_ORDER.indexOf(choice.availability ?? 'AVAILABLE');
      return position === -1 ? UNAVAILABLE_ORDER.length : position;
    };
    const groups = new Map<string, UnavailableGroup>();
    for (const choice of [...this.unavailableMetricChoices()].sort((a, b) => rank(a) - rank(b))) {
      const reason = choice.description ?? '';
      const group = groups.get(reason);
      if (group) {
        group.choices.push(choice);
      } else {
        groups.set(reason, { reason, choices: [choice] });
      }
    }
    return [...groups.values()];
  });

  /**
   * True while a cohort metric (survey, promotion, dropout or late submissions) is chosen: it
   * restricts the grouping and the risk filter.
   */
  readonly cohortSelected = computed(() => hasCohortMetric(this.selectedMetrics()));

  /** True while a survey metric is chosen: the metrics tab explains how it is calculated. */
  readonly surveySelected = computed(() => hasSurveyMetric(this.selectedMetrics()));

  /** True while the promotion or the dropout rate is chosen. */
  readonly outcomeSelected = computed(() => hasOutcomeMetric(this.selectedMetrics()));

  /** True while the late submissions count is chosen. */
  readonly assignmentSelected = computed(() => hasAssignmentMetric(this.selectedMetrics()));

  /**
   * With a cohort metric only the course can be added; a choice already made stays enabled,
   * so it can be undone (a template may carry it) and its error explained.
   */
  readonly dimensionChoices = computed<Choice<ReportDimension>[]>(() => {
    this.i18n.lang();
    return DIMENSIONS.map(dimension => ({
      value: dimension,
      label: dimensionLabel(dimension, this.i18n),
      disabled:
        this.cohortSelected() &&
        dimension !== COHORT_GROUP_BY &&
        !this.groupBy().includes(dimension),
    }));
  });

  /** With a cohort metric no risk level can be added; one already chosen can still be undone. */
  readonly riskLevelChoices = computed<Choice<RiskLevel>[]>(() => {
    this.i18n.lang();
    return RISK_LEVELS.map(level => ({
      value: level,
      label: riskLevelLabel(level, this.i18n),
      disabled: this.cohortSelected() && !this.riskLevels().includes(level),
    }));
  });

  /** Tab labels carry how much is chosen in each section, so nothing is hidden by surprise. */
  readonly tabs = computed<FilterTabItem[]>(() => {
    this.i18n.lang();
    const key = 'admin.reportBuilder.form.tabs';
    return [
      {
        id: 'metrics',
        label: this.i18n.t(`${key}.metrics`, { count: this.selectedMetrics().length }),
      },
      {
        id: 'groupBy',
        label: this.i18n.t(`${key}.groupBy`, {
          count: this.groupBy().length || this.i18n.t(`${key}.none`),
        }),
      },
      {
        id: 'risk',
        label: this.i18n.t(`${key}.risk`, {
          count: this.riskLevels().length || this.i18n.t(`${key}.all`),
        }),
      },
    ];
  });

  /** Accessible name of the visible tab panel: the label of the active tab. */
  readonly activeTabLabel = computed(
    () => this.tabs().find(tab => tab.id === this.activeTab())?.label ?? '',
  );

  /** The course of the definition as the summary says it: its name, or the whole platform. */
  private courseSummary(): string {
    const courseId = this.config().courseId;
    return courseId === null
      ? this.i18n.t('admin.reportBuilder.form.summaryPlatform')
      : (this.courseNames().get(courseId) ??
          this.i18n.t('admin.reportBuilder.form.summaryUnnamedCourse'));
  }

  /** Every choice in one line, also read by screen readers (aria-live). */
  readonly summary = computed(() => {
    this.i18n.lang();
    const key = 'admin.reportBuilder.form';
    const metrics = this.selectedMetrics().length;
    const parts = [
      this.i18n.t(`${key}.${metrics === 1 ? 'summaryOneMetric' : 'summaryManyMetrics'}`, {
        count: metrics,
      }),
      this.groupBy().length
        ? this.i18n.t(`${key}.summaryGrouped`, {
            dimensions: this.groupBy()
              .map(dimension => dimensionLabel(dimension, this.i18n).toLowerCase())
              .join(this.i18n.t(`${key}.joinAnd`)),
          })
        : this.i18n.t(`${key}.summaryUngrouped`),
      this.riskLevels().length
        ? this.riskLevels()
            .map(level => riskLevelLabel(level, this.i18n).toLowerCase())
            .join(', ')
        : this.i18n.t(`${key}.summaryAllRisk`),
      this.courseSummary(),
    ];
    return parts.join(' · ');
  });

  /** Definition as the backend receives it; an empty course means the whole platform. */
  readonly config = computed<ReportConfig>(() => ({
    courseId: this.courseId().trim() === '' ? null : this.courseId().trim(),
    metrics: this.selectedMetrics(),
    groupBy: this.groupBy(),
    riskLevels: this.riskLevels(),
    from: this.from(),
    to: this.to(),
  }));

  /** Every rule of the report definition the current choices break. */
  readonly configErrors = computed<ReportConfigError[]>(() =>
    validateReportConfig(this.config(), this.today(), this.reportLimits()),
  );

  /** Every rule the current definition breaks, as messages for the user. */
  readonly errors = computed<string[]>(() => {
    this.i18n.lang();
    const messages = this.configErrors().map(error => {
      if (error === 'PERIOD_TOO_SHORT') {
        return this.i18n.t(REPORT_CONFIG_ERROR_KEYS[error], { min: this.reportLimits().minDays });
      }
      if (error === 'PERIOD_TOO_LONG') {
        return this.i18n.t(REPORT_CONFIG_ERROR_KEYS[error], { max: this.reportLimits().maxDays });
      }
      return this.i18n.t(REPORT_CONFIG_ERROR_KEYS[error]);
    });
    if (this.requiresCourse() && this.config().courseId === null) {
      messages.unshift(this.i18n.t('admin.reportBuilder.validation.courseRequired'));
    }
    return messages;
  });

  readonly visibleErrors = computed(() => (this.attempted() ? this.errors() : []));

  /** True once the period error is on screen, to mark the end date as invalid. */
  readonly periodTooLong = computed(
    () => this.attempted() && this.configErrors().includes('PERIOD_TOO_LONG'),
  );

  /** True once the shorter-than-minimum error is on screen, to mark the end date as invalid. */
  readonly periodTooShort = computed(
    () => this.attempted() && this.configErrors().includes('PERIOD_TOO_SHORT'),
  );

  /** Message of the end field for the length of the period; empty when it is fine. */
  readonly periodLengthError = computed(() => {
    this.i18n.lang();
    if (this.periodTooShort()) {
      return this.i18n.t(REPORT_CONFIG_ERROR_KEYS.PERIOD_TOO_SHORT, {
        min: this.reportLimits().minDays,
      });
    }
    return this.periodTooLong()
      ? this.i18n.t(REPORT_CONFIG_ERROR_KEYS.PERIOD_TOO_LONG, { max: this.reportLimits().maxDays })
      : '';
  });

  /** Live error of the start field: a future day, or a start later than the end. */
  readonly fromError = computed(() => {
    this.i18n.lang();
    return this.fieldError(
      this.from(),
      this.to(),
      this.i18n.t('admin.reportBuilder.validation.startAfterEnd'),
      false,
    );
  });

  /** Live error of the end field: a future day, or an end earlier than the start. */
  readonly toError = computed(() => {
    this.i18n.lang();
    return this.fieldError(
      this.to(),
      this.from(),
      this.i18n.t(REPORT_CONFIG_ERROR_KEYS.PERIOD_REVERSED),
      true,
    );
  });

  /** True once a grouping error is on screen, to tie it to the "group by" choices. */
  readonly groupingErrorShown = computed(
    () =>
      this.attempted() &&
      this.configErrors().some(
        error => error === 'RISK_LEVEL_REQUIRED' || error === 'COHORT_GROUPING_NOT_ALLOWED',
      ),
  );

  /** True once the risk filter error is on screen, to tie it to the risk choices. */
  readonly riskFilterErrorShown = computed(
    () => this.attempted() && this.configErrors().includes('COHORT_RISK_FILTER_NOT_ALLOWED'),
  );

  /** Ids that describe the "group by" choices: the cohort hint and the error on screen. */
  readonly groupByDescribedBy = computed(() =>
    describedBy(
      this.cohortSelected() ? 'report-cohort-group-hint' : null,
      this.groupingErrorShown() ? 'report-config-errors' : null,
    ),
  );

  /** Ids that describe the risk choices: the cohort hint and the error on screen. */
  readonly riskDescribedBy = computed(() =>
    describedBy(
      this.cohortSelected() ? 'report-risk-hint' : null,
      this.riskFilterErrorShown() ? 'report-config-errors' : null,
    ),
  );

  /** Value of the control that fired the event. */
  selectTab(tab: { id: string }): void {
    if (tab.id === 'metrics' || tab.id === 'groupBy' || tab.id === 'risk') {
      this.activeTab.set(tab.id);
    }
  }

  /** Refreshes the today cap, so a form left open across midnight keeps working. */
  refreshToday(): void {
    this.today.set(todayIsoDate());
  }

  /** Live error of a period field: a future day wins over an inverted pair. */
  private fieldError(
    value: string,
    other: string,
    reversedMessage: string,
    isEnd: boolean,
  ): string {
    if (value === '') {
      return '';
    }
    if (value > this.today()) {
      return this.i18n.t('admin.reportBuilder.validation.futureDate');
    }
    if (other === '') {
      return '';
    }
    const inverted = isEnd ? value < other : value > other;
    return inverted ? reversedMessage : '';
  }

  toggleMetric(metric: ReportMetric, checked: boolean): void {
    const info = this.metrics().find(entry => entry.metric === metric);
    if (checked && info?.availability !== 'AVAILABLE') {
      return;
    }
    this.selectedMetrics.update(current => toggle(current, metric, checked));
  }

  toggleDimension(dimension: ReportDimension, checked: boolean): void {
    this.groupBy.update(current => toggle(current, dimension, checked));
  }

  toggleRiskLevel(level: RiskLevel, checked: boolean): void {
    this.riskLevels.update(current => toggle(current, level, checked));
  }

  /**
   * Loads the picked template and puts the picker back on its prompt, so it
   * never claims the form still matches a template after the user edits it.
   */
  pickTemplate(id: string): void {
    const template = this.sortedTemplates().find(candidate => String(candidate.id) === id);
    this.pickerKey.update(key => key + 1);
    if (template) {
      this.templateSelected.emit(template);
    }
  }

  submit(): void {
    this.attempted.set(true);
    if (this.running() || this.showErrors()) {
      return;
    }
    this.configSubmitted.emit(this.config());
  }

  /** Opens the save dialog only for a definition that could also be run. */
  openSaveDialog(): void {
    this.attempted.set(true);
    if (this.showErrors()) {
      return;
    }
    this.templateName.set('');
    this.templateFavorite.set(false);
    this.saveAttempted.set(false);
    this.saveDialogOpen.set(true);
  }

  closeSaveDialog(): void {
    this.saveDialogOpen.set(false);
  }

  /** Saves the current definition: it must be runnable and have a name. */
  saveAsTemplate(): void {
    this.attempted.set(true);
    this.saveAttempted.set(true);
    const name = this.templateName().trim();
    if (this.saving() || this.errors().length > 0 || name === '') {
      return;
    }
    this.templateSaveRequested.emit({
      name,
      favorite: this.templateFavorite(),
      config: this.config(),
    });
    this.templateName.set('');
    this.templateFavorite.set(false);
    this.saveAttempted.set(false);
    this.saveDialogOpen.set(false);
  }

  /** True when the definition breaks a rule; jumps to the tab the first broken rule is about. */
  private showErrors(): boolean {
    const broken = this.configErrors();
    if (
      this.selectedMetrics().length === 0 ||
      broken.includes('COHORT_RISK_DISTRIBUTION_CONFLICT')
    ) {
      this.activeTab.set('metrics');
    } else if (
      broken.includes('RISK_LEVEL_REQUIRED') ||
      broken.includes('COHORT_GROUPING_NOT_ALLOWED')
    ) {
      this.activeTab.set('groupBy');
    } else if (broken.includes('COHORT_RISK_FILTER_NOT_ALLOWED')) {
      this.activeTab.set('risk');
    }
    return this.errors().length > 0;
  }
}

/** Value of `aria-describedby` for the ids that apply, or null when none does. */
function describedBy(...ids: (string | null)[]): string | null {
  const present = ids.filter((id): id is string => id !== null);
  return present.length > 0 ? present.join(' ') : null;
}

/** Adds or removes a value keeping the list free of duplicates. */
function toggle<T>(current: T[], value: T, checked: boolean): T[] {
  const without = current.filter(item => item !== value);
  return checked ? [...without, value] : without;
}
