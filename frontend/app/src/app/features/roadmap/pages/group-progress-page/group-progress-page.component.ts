import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  computed,
  effect,
  inject,
  linkedSignal,
  untracked,
  viewChild,
} from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { ActivatedRoute, RouterLink } from '@angular/router';

import {
  GenericButton,
  GenericCallout,
  GenericCellName,
  GenericEmptyState,
  GenericPageLoading,
  GenericProgress,
  GenericSelect,
  GenericSelectOption,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTableRow,
} from '@2026-p4-fe/ui';

import { I18nPort, TPipe } from '../../../../core/i18n';
import { CohortGroupsService } from '../../../courses/data-access/cohort-groups.service';
import { cohortRosterNames } from '../../data-access/group-progress/cohort-roster-names';
import { GroupProgressDataPort } from '../../data-access/group-progress/group-progress-data.port';
import {
  GroupComparisonRow,
  summarizeGroupProgress,
} from '../../data-access/group-progress/group-progress-summary';
import { GroupComparisonTableComponent } from '../../ui/group-comparison-table/group-comparison-table.component';

/** One row of the table, ready to render. */
/** Rows per page requested from the server (`page`/`size`, tpi-roadmap#340). */
const PROGRESS_PAGE_SIZE = 10;

interface ProgressLine {
  studentId: string;
  /** Name from Courses; null when the roster does not bring this student. */
  name: string | null;
  xp: number;
  completed: number;
  total: number;
}

/**
 * Progress of a group for the teacher (HU-45, T-45.3). The teacher picks one of the groups of the
 * cohort and sees how far each of its students got. The ranking is always the one of the whole
 * cohort: this selector only filters the progress.
 *
 * Groups and names come from Courses; the progress comes from Roadmap, which already resolves
 * which units each student sees in the group.
 */
@Component({
  selector: 'app-group-progress-page',
  imports: [
    GenericButton,
    GenericCallout,
    GenericCellName,
    GenericEmptyState,
    GenericPageLoading,
    GenericProgress,
    GenericSelect,
    GenericTable,
    GenericTableCell,
    GroupComparisonTableComponent,
    RouterLink,
    TPipe,
  ],
  template: `
    <section class="group-progress" aria-labelledby="group-progress-title">
      <header class="page-head">
        <h1 id="group-progress-title">{{ 'groupProgress.title' | t }}</h1>
        <p>{{ 'groupProgress.lead' | t }}</p>
      </header>

      @if (groups.isLoading()) {
        <generic-page-loading [title]="'groupProgress.loadingGroups' | t" [level]="2" />
      } @else if (groups.error()) {
        <generic-empty-state
          role="status"
          [title]="'groupProgress.groupsErrorTitle' | t"
          [description]="'groupProgress.retryHint' | t"
        >
          <generic-button action variant="ghost" size="sm" (click)="groups.reload()">
            {{ 'groupProgress.retry' | t }}
          </generic-button>
        </generic-empty-state>
      } @else if (groupOptions().length === 0) {
        <generic-empty-state
          [title]="'groupProgress.noGroupsTitle' | t"
          [description]="'groupProgress.noGroupsDescription' | t"
        />
      } @else {
        @if (comparisonRows().length >= 2) {
          <app-group-comparison-table
            [summaries]="comparisonRows()"
            [retrying]="cohortProgress.isLoading()"
            (retryRequested)="cohortProgress.reload()"
            (groupSelected)="selectGroupFromComparison($event)"
          />
        }

        <div class="picker">
          <generic-select
            [label]="'groupProgress.groupLabel' | t"
            [placeholder]="'groupProgress.groupPlaceholder' | t"
            [options]="groupOptions()"
            [value]="groupId()"
            (valueChange)="selectGroup($event)"
          />
        </div>

        <div #detailContainer tabindex="-1" class="detail-container">
          @if (!groupId()) {
            <p class="hint">{{ 'groupProgress.pickGroup' | t }}</p>
          } @else if (progress.isLoading()) {
            <generic-page-loading [title]="'groupProgress.loadingProgress' | t" [level]="2" />
          } @else if (progress.error()) {
            <generic-empty-state
              role="status"
              [title]="'groupProgress.progressErrorTitle' | t"
              [description]="'groupProgress.retryHint' | t"
            >
              <generic-button action variant="ghost" size="sm" (click)="progress.reload()">
                {{ 'groupProgress.retry' | t }}
              </generic-button>
            </generic-empty-state>
          } @else if (totalStudents() === 0) {
            <generic-empty-state
              [title]="'groupProgress.emptyTitle' | t"
              [description]="'groupProgress.emptyDescription' | t"
            />
          } @else {
            <p class="summary" aria-live="polite">
              {{ 'groupProgress.summary' | t: { count: totalStudents(), group: groupName() } }}
            </p>
            <!-- The kit table has no caption input yet: the region names it for assistive tech. -->
            <div
              class="table-region"
              role="region"
              [attr.aria-label]="'groupProgress.tableLabel' | t: { group: groupName() }"
            >
              <generic-table
                [columns]="columns()"
                [rows]="rows()"
                [searchable]="false"
                [pageSize]="pageSize"
                [total]="externalTotal()"
                [page]="page()"
                (pageChange)="page.set($event)"
              >
                <ng-template genericTableCell="name" let-row>
                  @let line = lineOf(row);
                  <generic-cell-name [name]="line.name ?? ('groupProgress.unknownStudent' | t)" />
                </ng-template>
                <ng-template genericTableCell="progress" let-row>
                  @let line = lineOf(row);
                  @if (line.total > 0) {
                    <!-- The kit bar shows its label, so the count is not repeated next to it. -->
                    <generic-progress
                      size="sm"
                      [value]="line.completed"
                      [max]="line.total"
                      [label]="
                        'groupProgress.nodes' | t: { completed: line.completed, total: line.total }
                      "
                    />
                  } @else {
                    <span class="nodes">{{ 'groupProgress.noNodes' | t }}</span>
                  }
                </ng-template>
              </generic-table>
            </div>
          }
        </div>

        <generic-callout tone="info" [title]="'groupProgress.rankingNoteTitle' | t">
          <p class="note">{{ 'groupProgress.rankingNote' | t }}</p>
          <!-- A text link inside the note, not a button: it keeps the primary color of the page. -->
          <a class="note-link" [routerLink]="['/ranking', courseId]">
            {{ 'groupProgress.rankingLink' | t }}
          </a>
        </generic-callout>
      }
    </section>
  `,
  styleUrl: './group-progress-page.component.css',
  changeDetection: ChangeDetectionStrategy.OnPush,
})
export class GroupProgressPageComponent {
  private readonly data = inject(GroupProgressDataPort);
  private readonly courses = inject(CohortGroupsService);
  private readonly i18n = inject(I18nPort);
  private readonly detailContainer = viewChild<ElementRef<HTMLElement>>('detailContainer');

  /** Cohort of the route (`/roadmap/teacher/progress/:id`). */
  private readonly route = inject(ActivatedRoute);
  private readonly params = toSignal(this.route.paramMap, {
    initialValue: this.route.snapshot.paramMap,
  });

  protected get courseId(): string {
    return this.params().get('id') ?? '';
  }

  /** Group chosen in the selector; empty until the teacher picks one. */
  protected readonly groupId = linkedSignal({ source: () => this.courseId, computation: () => '' });

  /** Rows per page requested from the server; it never downloads the whole roster. */
  protected readonly pageSize = PROGRESS_PAGE_SIZE;
  /** Zero-based page of the student table; a signal so the request follows it. */
  protected readonly page = linkedSignal({ source: () => this.courseId, computation: () => 0 });

  /** Groups of the cohort, from Courses. */
  protected readonly groups = this.courses.listGroups(() => this.courseId || undefined, {
    quiet: true,
  });

  /** Names of the whole cohort, only to label the rows: Roadmap answers with student ids. */
  private readonly namesByStudent = cohortRosterNames(
    this.courses,
    () => this.courseId || undefined,
  );

  /** Progress of the chosen group; idle until the teacher picks one. */
  protected readonly progress = this.data.groupProgress(
    () => this.courseId || undefined,
    () => this.groupId() || undefined,
    () => this.page(),
    () => this.pageSize,
  );

  protected readonly groupOptions = computed<GenericSelectOption[]>(() =>
    (this.groups.hasValue() ? (this.groups.value() ?? []) : []).map(group => ({
      value: group.id,
      label: group.name,
    })),
  );

  protected readonly groupIds = computed(() => {
    const list = this.groups.value();
    return list && list.length >= 2 ? list.map(group => group.id) : undefined;
  });

  protected readonly cohortProgress = this.data.cohortGroupsProgress(
    () => this.courseId || undefined,
    this.groupIds,
  );

  protected readonly comparisonRows = computed<GroupComparisonRow[]>(() => {
    const results = this.cohortProgress.value();
    if (!results) return [];

    const groupList = this.groups.value() ?? [];
    const nameById = new Map(groupList.map(g => [g.id, g.name]));

    return results.map(result => {
      const groupName = nameById.get(result.group.id) ?? result.group.name;
      const group = { id: result.group.id, name: groupName };

      if (result.error) {
        return {
          group,
          error: true,
        };
      }

      const summary = summarizeGroupProgress(result);
      return {
        ...summary,
        group,
      };
    });
  });

  protected readonly groupName = computed(
    () => this.groupOptions().find(option => option.value === this.groupId())?.label ?? '',
  );

  /** Total students of the group, not of the page on screen. */
  protected readonly totalStudents = computed(() => {
    const progress = this.progress.value();
    return progress?.totalElements ?? progress?.totalStudents ?? 0;
  });

  /**
   * Total for the table's external pagination. An older backend ignores `page`/`size` and sends
   * no metadata: the table then pages the full roster on the client instead of showing all rows.
   */
  protected readonly externalTotal = computed(() =>
    this.progress.value()?.totalPages === undefined ? undefined : this.totalStudents(),
  );

  constructor() {
    // A group that shrinks (or a stale page after a reload) never leaves the table on an empty
    // page: when the server reports fewer pages, the last one is requested again.
    effect(() => {
      const totalPages = this.progress.value()?.totalPages ?? 0;
      if (totalPages > 0 && this.page() >= totalPages) {
        untracked(() => this.page.set(totalPages - 1));
      }
    });
  }

  protected selectGroupFromComparison(groupId: string): void {
    this.page.set(0);
    this.groupId.set(groupId);
    this.detailContainer()?.nativeElement.focus();
  }

  /** Changes the group and goes back to its first page. */
  protected selectGroup(groupId: string): void {
    this.page.set(0);
    this.groupId.set(groupId);
  }

  protected readonly lines = computed<ProgressLine[]>(() => {
    const names = this.namesByStudent();
    const students = this.progress.hasValue() ? (this.progress.value()?.students ?? []) : [];
    return students.map(student => ({
      studentId: student.studentId,
      name: names.get(student.studentId) ?? null,
      xp: student.xpTotal,
      completed: student.completedNodes,
      total: student.totalNodes,
    }));
  });

  protected readonly columns = computed<GenericTableColumn[]>(() => {
    this.i18n.lang();
    return [
      { key: 'name', header: this.i18n.t('groupProgress.columns.student') },
      { key: 'xp', header: this.i18n.t('groupProgress.columns.xp'), align: 'right' },
      { key: 'progress', header: this.i18n.t('groupProgress.columns.progress') },
    ];
  });

  /** Rows of the kit table; the cell templates read the full line through `lineOf`. */
  protected readonly rows = computed<GenericTableRow[]>(() =>
    this.lines().map(line => ({ id: line.studentId, xp: line.xp })),
  );

  private readonly lineById = computed(
    () => new Map(this.lines().map(line => [line.studentId, line])),
  );

  protected lineOf(row: GenericTableRow): ProgressLine {
    return this.lineById().get(String(row['id']))!;
  }
}
