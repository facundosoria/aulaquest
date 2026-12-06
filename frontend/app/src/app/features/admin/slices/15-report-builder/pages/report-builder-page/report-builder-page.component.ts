import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  computed,
  effect,
  inject,
  linkedSignal,
  signal,
  untracked,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import {
  GenericButton,
  GenericCallout,
  GenericCard,
  GenericEmptyState,
  GenericSpinner,
  GenericSkeleton,
  GenericTabItem,
  GenericTabs,
  GenericTitle,
  GenericSubtitle,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../../../core/i18n';
import { SystemSettingsService } from '../../../../../../core/config/system-settings';
import { HelpHintComponent } from '../../../../../../core/ui/help-hint/help-hint.component';
import { PermissionsService } from '../../../../../../core/services/permissions.service';
import { PAGE_SIZE, persistedPageSize } from '../../../../../../core/pagination';
import { AdminCourseCatalogService } from '../../../../data-access/admin-course-catalog.service';
import { RISK_LEVEL_LABELS } from '../../../../data-access/risk-labels';

import { ChallengeLookupService } from '../../../../data-access/challenge-lookup.service';
import { CourseLookupService } from '../../../../data-access/course-lookup.service';
import { backofficeErrorStatus, backofficeErrorText } from '../../../08-resilience-error-api';
import {
  ReportConfig,
  ReportDimension,
  ReportRunRequest,
  ReportRunResponse,
  ReportTemplate,
} from '../../../../data-access/reports.models';
import {
  TemplateSaveRequest,
  configRunRequest,
  newTemplate,
  rowsLabel,
} from '../../data-access/report-builder.models';
import { ReportExportSectionComponent } from '../../../07-admin-dashboard-shell/pages/report-export-section/report-export-section.component';
import { ReportBuilderService } from '../../data-access/report-builder.service';
import { REPORT_BUILDER_HELP_TOPICS } from '../../help-topics';
import { ReportConfigFormComponent } from '../../ui/report-config-form/report-config-form.component';
import {
  ReportDimensionOptions,
  ReportOptionsState,
  ReportResultsComponent,
  ReportResultsQuery,
  dimensionCell,
} from '../../ui/report-results/report-results.component';
import { ReportDownloadSectionComponent } from '../report-download-section/report-download-section.component';

/**
 * Message of each status the page words itself when the answer carries no Backoffice `code` with a
 * text of its own; any other failure uses the operation's fallback. A 400 or 422 without a code is
 * read as the backend rejecting the period (e.g. longer than it allows).
 */
const SAFE_STATUS_MESSAGE_KEYS: Readonly<Record<number, string>> = {
  0: 'admin.reportBuilder.page.connectionFailed',
  400: 'admin.reportBuilder.page.rangeRejected',
  403: 'admin.reportBuilder.page.permissionDenied',
  404: 'admin.reportBuilder.page.notFound',
  422: 'admin.reportBuilder.page.rangeRejected',
};

/**
 * Smart page of the dynamic report builder (US-15 phase 2, 15-T8). It loads
 * the metrics catalog and the caller's templates, turns the form's definition
 * into a run request, pages the result through the backend, loads a template
 * into the form and saves definitions as templates.
 */
@Component({
  selector: 'app-report-builder-page',
  imports: [
    GenericSubtitle,
    GenericButton,
    GenericCallout,
    GenericCard,
    GenericTabs,
    GenericTitle,
    GenericEmptyState,
    GenericSpinner,
    GenericSkeleton,
    HelpHintComponent,
    ReportConfigFormComponent,
    ReportDownloadSectionComponent,
    ReportExportSectionComponent,
    ReportResultsComponent,
    TPipe,
  ],
  templateUrl: './report-builder-page.component.html',
  styleUrl: './report-builder-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
  providers: [ChallengeLookupService, CourseLookupService],
})
export class ReportBuilderPageComponent {
  private readonly systemSettings = inject(SystemSettingsService);
  readonly reportLimits = computed(() => this.systemSettings.settings().reportLimits);
  private readonly reportBuilder = inject(ReportBuilderService);
  private readonly i18n = inject(I18nPort);
  private readonly permissions = inject(PermissionsService);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly courses = inject(CourseLookupService);
  protected readonly challenges = inject(ChallengeLookupService);

  /** Only ADMIN may leave the course empty and read the whole platform. */
  readonly requiresCourse = !this.permissions.can('editGlobalConfig');

  /** Templates are written with `backoffice.reports.write`; the builder itself opens with the read. */
  readonly canSaveTemplates = this.permissions.can('saveReportTemplates');

  /** Report files are generated on the server for the whole platform, so only an ADMIN asks for them. */
  readonly canExportReports = !this.requiresCourse;

  /** Active sub-view tab: 'builder' for interactive report generation, 'export' for async exports. */
  readonly activeView = signal<'builder' | 'export'>('builder');

  protected readonly help = REPORT_BUILDER_HELP_TOPICS;

  readonly viewTabs = computed<GenericTabItem[]>(() => {
    this.i18n.lang();
    return [
      { id: 'builder', label: this.i18n.t('admin.reportBuilder.page.builderTab') },
      { id: 'export', label: this.i18n.t('admin.reportBuilder.page.exportTab') },
    ];
  });

  readonly metricsResource = this.reportBuilder.metricsResource();

  // value() throws while a resource is in error, so it is only read once hasValue() says so.
  readonly metrics = computed(() =>
    this.metricsResource.hasValue() ? this.metricsResource.value() : [],
  );

  private readonly catalog = inject(AdminCourseCatalogService);

  /** Current definition; undefined until the first run, so nothing is sent on load. */
  readonly runRequest = signal<ReportRunRequest | undefined>(undefined);

  /** Bumped by every run, so the table starts over with no filter and the first page. */
  readonly runId = signal(0);

  /** The page and the filters the table asks for; the same rows per page the table persists. */
  private readonly resultQuery = signal<ReportResultsQuery>(
    { page: 0, size: persistedPageSize(PAGE_SIZE.dense)() },
    { equal: (a, b) => JSON.stringify(a) === JSON.stringify(b) },
  );

  /**
   * One page of the report: the Backoffice filters and pages every row before it answers, so only
   * the rows on screen travel (the builder used to load up to 1000 rows and filter them here).
   */
  private readonly pageRequest = computed<ReportRunRequest | undefined>(() => {
    const definition = this.runRequest();
    return definition ? { ...definition, ...this.resultQuery() } : undefined;
  });

  readonly runResource = this.reportBuilder.runPageResource(() => this.pageRequest());

  readonly running = computed(() => this.runResource.isLoading());

  /**
   * Last successful page, kept while the next one loads so the table does not blink; undefined
   * while nothing ran or the last run failed.
   */
  readonly result = linkedSignal<ReportRunResponse | undefined, ReportRunResponse | undefined>({
    source: () => (this.runResource.hasValue() ? this.runResource.value() : undefined),
    computation: (next, previous) =>
      next ?? (this.runResource.error() ? undefined : previous?.value),
  });

  /**
   * The values the week and the challenge take in the report, read once per run: the selects and
   * the search of the table offer them. A course comes from the catalog, a risk level is fixed.
   */
  private readonly dimensionValues = this.reportBuilder.dimensionValuesResource(() => {
    const config = this.runRequest()?.config;
    if (!config) {
      return undefined;
    }
    const dimensions = config.groupBy.filter(
      (dimension): dimension is ReportDimension =>
        dimension === 'WEEK' || dimension === 'CHALLENGE',
    );
    return { config, dimensions };
  });

  /** What each select of the table offers, by dimension, named as the cells name them. */
  protected readonly dimensionOptions = computed<ReportDimensionOptions>(() => {
    this.i18n.lang();
    const groupBy = this.runRequest()?.config?.groupBy ?? [];
    const values = this.dimensionValues.hasValue() ? this.dimensionValues.value() : undefined;
    const catalogReady = this.catalog.state() === 'ready';
    const names = { courses: this.courses.names(), challenges: this.challenges.names() };
    const optionsOf = (
      dimension: ReportDimension,
      ids: readonly string[],
    ): { value: string; label: string }[] =>
      ids.map(id => ({ value: id, label: dimensionCell(dimension, id, names, this.i18n) }));
    const options: ReportDimensionOptions = {};
    for (const dimension of groupBy) {
      if (dimension === 'RISK_LEVEL') {
        options[dimension] = optionsOf(dimension, Object.keys(RISK_LEVEL_LABELS));
      } else if (dimension === 'COURSE') {
        // Left out until the catalog is in: an empty list would search nothing.
        if (catalogReady) {
          options[dimension] = this.catalog
            .entries()
            .map(entry => ({ value: entry.id, label: entry.name || entry.id }));
        }
      } else if (values !== undefined) {
        options[dimension] = optionsOf(dimension, values[dimension] ?? []);
      }
    }
    return options;
  });

  /** Whether the values the table searches with are known, on their way or failed. */
  protected readonly dimensionOptionsState = computed<ReportOptionsState>(() => {
    const groupBy = this.runRequest()?.config?.groupBy ?? [];
    const needsCourses = groupBy.includes('COURSE');
    const needsValues = groupBy.some(
      dimension => dimension === 'WEEK' || dimension === 'CHALLENGE',
    );
    const catalogState = this.catalog.state();
    if (
      (needsValues && this.dimensionValues.error() !== undefined) ||
      (needsCourses && catalogState === 'error')
    ) {
      return 'error';
    }
    if (
      (needsValues && !this.dimensionValues.hasValue()) ||
      (needsCourses && catalogState !== 'ready')
    ) {
      return 'loading';
    }
    return 'ready';
  });

  /** Asks again for the values of the table that could not be read. */
  protected retryDimensionOptions(): void {
    if (this.dimensionValues.error() !== undefined) {
      this.dimensionValues.reload();
    }
    if (this.catalog.state() === 'error') {
      this.catalog.reload();
    }
  }

  /**
   * Definition of the report on display: the one the last successful run was made with. Null while
   * nothing ran, while a run is going and after one failed, because then no report is on screen.
   * The export tab runs it again to build the file.
   */
  readonly displayedConfig = computed(() =>
    !this.running() && this.result() ? (this.runRequest()?.config ?? null) : null,
  );

  /**
   * Short status for screen readers (aria-live): the results appear below the
   * form without moving the focus, so the change is announced instead.
   */
  readonly runStatus = computed(() => {
    this.i18n.lang();
    if (this.running()) {
      return this.i18n.t('admin.reportBuilder.page.generatingStatus');
    }
    const result = this.result();
    if (result) {
      return this.i18n.t('admin.reportBuilder.page.generatedStatus', {
        rows: rowsLabel(result.totalElements, this.i18n),
      });
    }
    return '';
  });

  /** Safe localized message of the last failed run; never the server's own text. */
  readonly runError = computed(() => {
    const error = this.runResource.error();
    if (!error) {
      return null;
    }
    return this.failureMessage(error, 'admin.reportBuilder.page.runFailed');
  });

  readonly templatesResource = this.reportBuilder.templatesResource();

  readonly templates = computed(() =>
    this.templatesResource.hasValue() ? this.templatesResource.value() : [],
  );

  /** True when the templates could not be loaded; the form offers a retry. */
  readonly templatesUnavailable = computed(() => Boolean(this.templatesResource.error()));

  /** Definition loaded from a template into the form; a new object refills it. */
  readonly formPreset = signal<ReportConfig | null>(null);

  readonly saving = signal(false);
  private readonly savedTemplateName = signal<string | null>(null);
  readonly saveMessage = computed(() => {
    this.i18n.lang();
    const name = this.savedTemplateName();
    return name === null ? null : this.i18n.t('admin.reportBuilder.page.savedTemplate', { name });
  });
  /** What the last save failed with, kept so its message follows the language. */
  private readonly saveFailure = signal<{ error: unknown } | null>(null);
  readonly saveError = computed(() => {
    const failure = this.saveFailure();
    return failure
      ? this.failureMessage(failure.error, 'admin.reportBuilder.page.saveFailed')
      : null;
  });

  constructor() {
    // The rows only carry the ids of courses and challenges; their names are looked up apart.
    // A challenge title comes from the T03 preview, which asks `engine-challenge.challenge.read`:
    // without it every lookup would answer 403, so the cells keep their placeholder instead.
    // The selects offer every course of the catalog and the challenges of the report by title.
    effect(() => {
      if (this.runRequest()?.config?.groupBy.includes('COURSE')) {
        untracked(() => this.catalog.ensureLoaded());
      }
      const values = this.dimensionValues.hasValue() ? this.dimensionValues.value() : undefined;
      const ids = this.permissions.can('previewChallenges') ? (values?.CHALLENGE ?? []) : [];
      if (ids.length > 0) {
        untracked(() => this.challenges.request(new Set(ids)));
      }
    });
    effect(() => {
      const res = this.result();
      const courseIds = dimensionIds(res, 'COURSE');
      const challengeIds = this.permissions.can('previewChallenges')
        ? dimensionIds(res, 'CHALLENGE')
        : new Set<string>();
      untracked(() => {
        if (courseIds.size > 0) {
          this.courses.request(courseIds);
        }
        if (challengeIds.size > 0) {
          this.challenges.request(challengeIds);
        }
      });
    });
  }

  onConfigSubmitted(config: ReportConfig): void {
    this.resultQuery.update(current => ({ page: 0, size: current.size }));
    this.runId.update(id => id + 1);
    this.runRequest.set(configRunRequest(config));
  }

  /**
   * The table asked for another page or other filters: the Backoffice answers that page.
   *
   * @param query page, size and filters of the table
   */
  onResultsQueryChange(query: ReportResultsQuery): void {
    this.resultQuery.set(query);
  }

  onTemplateApplied(template: ReportTemplate): void {
    // A copy, so applying the same template twice still refills the form.
    this.formPreset.set({ ...template.config });
  }

  onTemplateSaveRequested(request: TemplateSaveRequest): void {
    if (!this.canSaveTemplates) {
      return;
    }
    this.saving.set(true);
    this.savedTemplateName.set(null);
    this.saveFailure.set(null);
    this.reportBuilder
      .saveTemplate(newTemplate(request))
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: saved => {
          this.saving.set(false);
          this.savedTemplateName.set(saved.name);
          this.templatesResource.reload();
        },
        error: (error: unknown) => {
          this.saving.set(false);
          this.saveFailure.set({ error });
        },
      });
  }

  /**
   * Why a run or a save failed, read after the callout's prefix ("No se pudo generar el reporte:").
   * The text of the Backoffice `code` wins (`errors.byCode`, e.g. a period longer than allowed or
   * a missing metric); without one, the page's own text for the status, then the operation's.
   */
  private failureMessage(error: unknown, fallbackKey: string): string {
    // Keep the computed message reactive because `t()` itself returns a one-time translation.
    this.i18n.lang();
    const codeText = backofficeCodeText(error, this.i18n);
    if (codeText !== null) {
      return codeText;
    }
    const status = backofficeErrorStatus(error);
    const messageKey = status === null ? undefined : SAFE_STATUS_MESSAGE_KEYS[status];
    return this.i18n.t(messageKey ?? fallbackKey);
  }
}

/**
 * The distinct, trimmed values of a dimension in the rows of a run; empty when there is no run or
 * the run is not grouped by that dimension.
 */
function dimensionIds(
  res: ReportRunResponse | undefined,
  dimension: ReportDimension,
): ReadonlySet<string> {
  const ids = new Set<string>();
  if (!res?.groupBy.includes(dimension)) {
    return ids;
  }
  for (const row of res.rows) {
    const id = row.dimensions?.[dimension]?.trim();
    if (id) {
      ids.add(id);
    }
  }
  return ids;
}

/**
 * The text of the Backoffice `code` of a failure (or of its first invalid field); null when the
 * answer carries no code with a text of its own. `backofficeErrorText` falls back to the text of
 * the status, so a message that differs from the one of the bare status came from the code.
 */
function backofficeCodeText(error: unknown, i18n: I18nPort): string | null {
  const status = backofficeErrorStatus(error);
  if (status === null) {
    return null;
  }
  const message = backofficeErrorText(error, i18n).message;
  return message === backofficeErrorText({ status }, i18n).message ? null : message;
}
