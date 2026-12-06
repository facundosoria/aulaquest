import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  input,
  linkedSignal,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericDrawer,
  GenericEmptyState,
  GenericInput,
  GenericSelect,
  GenericSelectOption,
  GenericSkeleton,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTablePaginationLabels,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { OverlayFocusDirective } from '../../../../../core/a11y/overlay-focus.directive';
import { userErrorMessage } from '../../../../../core/http/user-error-message';
import { I18nPort, TPipe, translateOr } from '../../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../../core/pagination';
import { AUTHORING_LIMITS } from '../../../data-access/rubric-authoring.models';
import { failureAnswer, VersionState } from '../../../data-access/calibration.models';
import { isNameTaken } from '../../../data-access/authoring-criteria';
import {
  CourseRubricsService,
  IdempotencyKeys,
  QUIET_WIRE,
} from '../../../data-access/course-calibration-api';
import { RubricTemplatePreviewComponent } from '../../../ui/rubric-template-preview/rubric-template-preview.component';

/** @param state a version state @returns the badge tone that goes with its text */
export function versionTone(state: VersionState): 'success' | 'neutral' {
  return state === 'PUBLISHED' ? 'success' : 'neutral';
}

/**
 * Rúbrica tab: the course rubric versions and how to start one. A published version is never
 * edited: the teacher creates the next one.
 */
// ui-review: a tab with a few versions or groups, not a collection screen; the table is enough
@Component({
  selector: 'app-rubric-versions-tab',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericDrawer,
    GenericEmptyState,
    GenericInput,
    GenericSelect,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    OverlayFocusDirective,
    RubricTemplatePreviewComponent,
    TPipe,
  ],
  templateUrl: './rubric-versions-tab.component.html',
  styleUrl: './rubric-versions-tab.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class RubricVersionsTabComponent {
  protected readonly pageSize = persistedPageSize(PAGE_SIZE.list, 'courses.calibration.rubrics');
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.list;

  /** Texts of the built-in pager in the active language. */
  protected readonly paginationLabels = computed<GenericTablePaginationLabels>(() => {
    this.i18n.lang();
    const t = (key: string): string => this.i18n.t(`common.pagination.${key}`);
    return {
      showingLabel: t('showing'),
      ofLabel: t('of'),
      pageSizeLabel: t('pageSize'),
      navLabel: t('nav'),
      previousLabel: t('previous'),
      nextLabel: t('next'),
      pageLabel: t('page'),
    };
  });

  private readonly api = inject(CourseRubricsService);
  private readonly i18n = inject(I18nPort);
  private readonly destroyRef = inject(DestroyRef);

  readonly courseId = input.required<string>();
  readonly canWrite = input(false);

  /** The tab shows a failed read itself, with a retry. */
  readonly rubrics = this.api.rubricsResource(() => this.courseId(), QUIET_WIRE);
  readonly templates = this.api.templatesResource(() => this.canWrite());

  readonly templateOptions = computed<GenericSelectOption[]>(() =>
    (this.templates.value()?.items ?? []).map(template => ({
      value: template.id,
      label: template.name,
    })),
  );
  readonly templateId = linkedSignal(() => this.templates.value()?.items[0]?.id ?? '');
  /** The template the teacher picked, shown in the preview drawer before creating from it. */
  readonly selectedTemplate = computed(
    () => this.templates.value()?.items.find(template => template.id === this.templateId()) ?? null,
  );
  readonly previewOpen = signal(false);
  readonly name = signal('');
  /** Longest name for a new rubric; older, longer names stay valid. */
  readonly nameMax = AUTHORING_LIMITS.rubricNameMax;
  readonly busy = signal(false);
  /** The published version whose next draft is being created: its row shows the busy text. */
  readonly nextFrom = signal<string | null>(null);
  readonly error = signal<string | null>(null);
  /** Creating a rubric keeps its Idempotency-Key while a retry may repeat it. */
  private readonly createKeys = new IdempotencyKeys();

  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const header = (key: string): string =>
      this.i18n.t(`courses.calibration.rubric.columns.${key}`);
    return [
      { key: 'name', header: header('name') },
      { key: 'version', header: header('version'), align: 'right' },
      { key: 'state', header: header('state') },
      { key: 'actions', header: header('actions') },
    ];
  });

  readonly rows = computed<GenericTableRow[]>(() =>
    (this.rubrics.value()?.items ?? []).map(rubric => ({
      id: rubric.id,
      name: rubric.name,
      version: rubric.version,
      state: rubric.state,
      stateText: translateOr(
        this.i18n,
        `courses.calibration.states.${rubric.state}`,
        'common.unknownValue',
      ),
    })),
  );

  /** @param row a table row @returns the tone of its state badge */
  tone(row: GenericTableRow): 'success' | 'neutral' | 'secondary' {
    return versionTone(row['state'] as VersionState);
  }

  /** @param id published version the next draft starts from */
  nextVersion(id: string): void {
    this.nextFrom.set(id);
    this.run(
      this.createKeys.send(`next|${this.courseId()}|${id}`, key =>
        this.api.nextVersion(this.courseId(), id, key),
      ),
      'courses.calibration.rubricEditor.errors.nextConflict',
    );
  }

  create(): void {
    const name = this.name().trim();
    if (!this.templateId() || !name) {
      this.error.set(this.i18n.t('courses.calibration.rubric.required'));
      return;
    }
    if (
      isNameTaken(
        name,
        (this.rubrics.value()?.items ?? []).map(item => item.name),
      )
    ) {
      this.error.set(this.i18n.t('courses.calibration.rubric.nameTaken'));
      return;
    }
    const courseId = this.courseId();
    const templateId = this.templateId();
    this.run(
      this.createKeys.send(`${courseId}|${templateId}|${name}`, key =>
        this.api.createFromTemplate(courseId, templateId, name, key),
      ),
    );
  }

  /**
   * @param request the write that creates a version
   * @param conflictKey what a 409 means for it, when it has its own message
   */
  private run(
    request: ReturnType<CourseRubricsService['nextVersion']>,
    conflictKey?: string,
  ): void {
    if (this.busy()) {
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    request.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => {
        this.busy.set(false);
        this.rubrics.reload();
      },
      error: (failure: unknown) => {
        this.busy.set(false);
        const conflict = failureAnswer(failure)?.status === 409;
        this.error.set(
          conflict && conflictKey
            ? this.i18n.t(conflictKey)
            : userErrorMessage(
                failure,
                this.i18n,
                this.i18n.t('courses.calibration.errors.generic'),
              ),
        );
      },
    });
  }
}
