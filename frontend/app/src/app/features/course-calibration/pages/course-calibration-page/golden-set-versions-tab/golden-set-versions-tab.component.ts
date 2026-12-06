import {
  ChangeDetectionStrategy,
  Component,
  computed,
  DestroyRef,
  inject,
  input,
  signal,
} from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Observable } from 'rxjs';

import {
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericInput,
  GenericConfirmModal,
  GenericSelect,
  GenericSkeleton,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTablePaginationLabels,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { userErrorMessage } from '../../../../../core/http/user-error-message';
import { I18nPort, TPipe, translateOr } from '../../../../../core/i18n';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../../core/pagination';
import { ToastService } from '../../../../../core/services/toast.service';
import {
  failureAnswer,
  GoldenSetVersion,
  MAX_CASES,
  MIN_CASES,
  VersionState,
} from '../../../data-access/calibration.models';
import { isNameTaken } from '../../../data-access/authoring-criteria';
import {
  CourseGoldenSetsService,
  IdempotencyKeys,
  QUIET_WIRE,
} from '../../../data-access/course-calibration-api';
import { versionTone } from '../rubric-versions-tab/rubric-versions-tab.component';

/** A draft the teacher asked to remove, waiting for confirmation. */
interface PendingDelete {
  readonly id: string;
  readonly name: string;
  readonly version: number;
}

/**
 * Golden Set tab: the course Golden Set versions (3 to 12 cases to publish), and how to start
 * one: empty, or as the next version of a published one.
 */
// ui-review: a tab with a few versions or groups, not a collection screen; the table is enough
@Component({
  selector: 'app-golden-set-versions-tab',
  imports: [
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericInput,
    GenericConfirmModal,
    GenericSelect,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    TPipe,
  ],
  templateUrl: './golden-set-versions-tab.component.html',
  styleUrl: './golden-set-versions-tab.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GoldenSetVersionsTabComponent {
  protected readonly pageSize = persistedPageSize(PAGE_SIZE.list, 'courses.calibration.goldenSets');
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

  private readonly api = inject(CourseGoldenSetsService);
  private readonly i18n = inject(I18nPort);
  private readonly toast = inject(ToastService);
  private readonly destroyRef = inject(DestroyRef);

  readonly courseId = input.required<string>();
  readonly canWrite = input(false);

  readonly minCases = MIN_CASES;
  readonly maxCases = MAX_CASES;

  /** The tab shows a failed read itself, with a retry. */
  readonly goldenSets = this.api.goldenSetsResource(() => this.courseId(), QUIET_WIRE);
  readonly name = signal('');
  readonly busy = signal(false);
  /** The published version whose next draft is being created: its row shows the busy text. */
  readonly nextFrom = signal<string | null>(null);
  readonly error = signal<string | null>(null);
  readonly pendingDelete = signal<PendingDelete | null>(null);
  readonly deleteOpen = signal(false);
  /** Creating keeps its Idempotency-Key while a retry may repeat it. */
  private readonly createKeys = new IdempotencyKeys();

  readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    const header = (key: string): string =>
      this.i18n.t(`courses.calibration.goldenSet.columns.${key}`);
    return [
      { key: 'name', header: header('name') },
      { key: 'version', header: header('version'), align: 'right' },
      { key: 'state', header: header('state') },
      { key: 'cases', header: header('cases') },
      { key: 'actions', header: header('actions') },
    ];
  });

  readonly rows = computed<GenericTableRow[]>(() =>
    (this.goldenSets.value()?.items ?? []).map(set => ({
      id: set.id,
      name: set.name,
      version: set.version,
      state: set.state,
      stateText: translateOr(
        this.i18n,
        `courses.calibration.states.${set.state}`,
        'common.unknownValue',
      ),
      cases: this.casesText(set),
      unused: set.state === 'DRAFT',
    })),
  );

  /** @param set a version @returns its case count against the 3–5 rule, in words */
  casesText(set: GoldenSetVersion): string {
    const count = set.cases?.length ?? 0;
    const key =
      count < MIN_CASES
        ? 'courses.calibration.goldenSet.casesMissing'
        : 'courses.calibration.goldenSet.casesReady';
    return this.i18n.t(key, { count, min: MIN_CASES, max: MAX_CASES, missing: MIN_CASES - count });
  }

  /** @param row a table row @returns the tone of its state badge */
  tone(row: GenericTableRow): 'success' | 'neutral' | 'secondary' {
    return versionTone(row['state'] as VersionState);
  }

  /** @param id published version the next draft starts from */
  nextVersion(id: string): void {
    this.nextFrom.set(id);
    this.create(
      this.createKeys.send(`next|${this.courseId()}|${id}`, key =>
        this.api.nextVersion(this.courseId(), id, key),
      ),
      'courses.calibration.goldenSetEditor.errors.nextConflict',
    );
  }

  createEmpty(): void {
    const name = this.name().trim();
    if (!name) {
      this.error.set(this.i18n.t('courses.calibration.goldenSet.nameRequired'));
      return;
    }
    if (
      isNameTaken(
        name,
        (this.goldenSets.value()?.items ?? []).map(item => item.name),
      )
    ) {
      this.error.set(this.i18n.t('courses.calibration.goldenSet.nameTaken'));
      return;
    }
    const courseId = this.courseId();
    this.create(
      this.createKeys.send(`create|${courseId}|${name}`, key =>
        this.api.create(courseId, name, key),
      ),
    );
  }

  /** @param row the draft to remove, after the teacher confirms */
  askDelete(row: GenericTableRow): void {
    this.pendingDelete.set({
      id: String(row['id']),
      name: String(row['name']),
      version: Number(row['version']),
    });
    this.deleteOpen.set(true);
  }

  cancelDelete(): void {
    this.deleteOpen.set(false);
    this.pendingDelete.set(null);
  }

  confirmDelete(): void {
    const target = this.pendingDelete();
    if (!target || this.busy()) {
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    this.api
      .remove(this.courseId(), target.id)
      .pipe(takeUntilDestroyed(this.destroyRef))
      .subscribe({
        next: () => {
          this.busy.set(false);
          this.cancelDelete();
          this.toast.success(
            this.i18n.t('courses.calibration.goldenSet.deleted', { name: target.name }),
          );
          this.goldenSets.reload();
        },
        error: (failure: unknown) => {
          this.busy.set(false);
          this.cancelDelete();
          this.error.set(
            isConflict(failure)
              ? this.i18n.t('courses.calibration.goldenSet.deleteInUse')
              : this.failureText(failure),
          );
        },
      });
  }

  /**
   * @param request the write that creates a version
   * @param conflictKey what a 409 means for it: by default, a name the course already uses
   */
  private create(
    request: Observable<GoldenSetVersion>,
    conflictKey = 'courses.calibration.goldenSet.duplicate',
  ): void {
    if (this.busy()) {
      return;
    }
    this.busy.set(true);
    this.error.set(null);
    request.pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: () => {
        this.busy.set(false);
        this.name.set('');
        this.goldenSets.reload();
      },
      error: (failure: unknown) => {
        this.busy.set(false);
        this.error.set(isConflict(failure) ? this.i18n.t(conflictKey) : this.failureText(failure));
      },
    });
  }

  /** @param failure a failed write @returns its reason when the error has one, else the generic text */
  private failureText(failure: unknown): string {
    return userErrorMessage(failure, this.i18n, this.i18n.t('courses.calibration.errors.generic'));
  }
}

/** @param failure an HTTP failure @returns whether it is a 409 */
function isConflict(failure: unknown): boolean {
  return failureAnswer(failure)?.status === 409;
}
