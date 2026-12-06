import { ChangeDetectionStrategy, Component, computed, inject, input, signal } from '@angular/core';

import {
  GenericAvatar,
  GenericBadge,
  GenericButton,
  GenericCallout,
  GenericEmptyState,
  GenericSearchField,
  GenericSkeleton,
  GenericTable,
  GenericTableCell,
  GenericTableColumn,
  GenericTitle,
} from '@2026-p4-fe/ui';

import { AuthService } from '../../../../../core/auth/auth.service';
import { I18nPort, TPipe } from '../../../../../core/i18n';
import { RegionalFormatService } from '../../../../../core/format';
import { HelpHintComponent } from '../../../../../core/ui/help-hint/help-hint.component';
import { AttendanceRankingEntry } from '../../../data-access/attendance/attendance.models';
import { AttendanceService } from '../../../data-access/attendance/attendance.service';
import { CohortContextFacade } from '../../../data-access/cohort-context.facade';
import { COURSES_POLL_SLOW_MS } from '../../../data-access/courses-poll';
import { pollEvery } from '../../../../../core/utils/poll-every';
import { COURSES_HELP_TOPICS } from '../../../help-topics';
import { foldText } from '../../../../../core/utils/fold-text';
import { PAGE_SIZE, PAGE_SIZE_OPTIONS, persistedPageSize } from '../../../../../core/pagination';

/**
 * Ranking of the attendance of a cohort, read only and the same for professors and students: the
 * students ordered by attendance percent.
 */
@Component({
  selector: 'app-attendance-ranking-page',
  standalone: true,
  imports: [
    GenericAvatar,
    GenericBadge,
    GenericButton,
    GenericCallout,
    GenericEmptyState,
    GenericSearchField,
    GenericSkeleton,
    GenericTable,
    GenericTableCell,
    GenericTitle,
    HelpHintComponent,
    TPipe,
  ],
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="ranking" [attr.aria-label]="'courses.attendance.ranking.aria' | t">
      @let loadingRanking = ranking.isLoading() && !ranking.value();
      <p class="tpi-sr-only" role="status">
        {{ loadingRanking ? ('courses.attendance.loading' | t) : '' }}
      </p>
      @if (ranking.isLoading() && !ranking.value()) {
        <div class="loading">
          <generic-skeleton variant="card" aria-hidden="true" />
        </div>
      } @else if (ranking.error()) {
        <generic-callout tone="danger" [title]="'courses.attendance.ranking.loadError' | t">
          <generic-button variant="secondary" size="sm" (click)="ranking.reload()">
            {{ 'common.actions.retry' | t }}
          </generic-button>
        </generic-callout>
      } @else if (ranking.value(); as data) {
        @if (data.entries.length === 0) {
          <generic-empty-state
            [title]="'courses.attendance.ranking.emptyTitle' | t"
            [description]="'courses.attendance.ranking.emptyBody' | t"
          />
        } @else {
          @if (data.classesGiven === 0) {
            <generic-callout tone="info">
              <p>{{ 'courses.attendance.ranking.noData' | t }}</p>
            </generic-callout>
          }
          <div class="head">
            <div class="head-left">
              <div class="title-row">
                <generic-title [level]="2">
                  {{ 'courses.attendance.ranking.title' | t }}
                </generic-title>
                <app-help-hint [topic]="help.attendanceRanking" />
              </div>
              <generic-search-field
                [clearLabel]="'kit.search.clear' | t"
                class="search"
                [placeholder]="'courses.attendance.ranking.search' | t"
                [label]="'courses.attendance.ranking.search' | t"
                [(value)]="query"
              />
            </div>
            @if (mine(); as own) {
              <generic-callout
                class="mine-callout"
                tone="info"
                [title]="'courses.attendance.ranking.mine' | t"
              >
                <div class="mine">
                  <span class="mine-position">
                    {{ own.position }}
                    <small>/ {{ data.entries.length }}</small>
                  </span>
                  <strong>{{ percentText(own) }}</strong>
                </div>
              </generic-callout>
            }
          </div>

          <generic-table
            [caption]="'courses.attendance.ranking.title' | t"
            [columns]="columns()"
            [rows]="rows()"
            [searchable]="false"
            [emptyMessage]="'courses.attendance.ranking.noResults' | t"
            [(pageSize)]="pageSize"
            [pageSizeOptions]="pageSizeOptions"
            allowCustomPageSize
          >
            <ng-template genericTableCell="name" let-row>
              <span class="who">
                <generic-avatar size="sm" [name]="'' + row['name']" />
                <span class="name">{{ row['name'] }}</span>
                @if (row['mine']) {
                  <generic-badge class="me-mark" tone="primary" size="sm">
                    {{ 'courses.attendance.ranking.you' | t }}
                  </generic-badge>
                }
              </span>
            </ng-template>
          </generic-table>
        }
      }
    </section>
  `,
  styles: `
    .loading {
      display: grid;
    }

    .ranking {
      display: grid;
      gap: var(--page-gap);
    }

    .head {
      display: flex;
      flex-wrap: wrap;
      align-items: stretch;
      justify-content: space-between;
      gap: 1rem;
    }

    .title-row {
      display: flex;
      flex-shrink: 0;
      align-items: center;
      gap: var(--space-1);
      min-width: 0;
    }

    /* The title stays at the top and the search at the bottom of the height of the position card. */
    .head-left {
      display: flex;
      flex-direction: column;
      justify-content: space-between;
      gap: 0.75rem;
      width: min(100%, 24rem);
    }

    .mine {
      display: flex;
      flex-wrap: wrap;
      align-items: baseline;
      gap: var(--space-4);
    }

    .mine-position {
      font-size: var(--fs-h1);
      font-weight: 700;
      font-variant-numeric: tabular-nums;
    }

    .mine-position small {
      font-size: var(--fs-ui);
      color: var(--tpi-text-secondary);
    }

    .who {
      display: inline-flex;
      align-items: center;
      gap: var(--space-2);
    }

    .name {
      max-width: 20rem;
      overflow-wrap: anywhere;
    }

    /* TODO(ui-kit): use selectedRowKey of GenericTable once the installed version has it. */
    :host ::ng-deep tr:has(.me-mark) td {
      background: color-mix(in srgb, var(--tpi-primary) 12%, var(--tpi-surface));
      font-weight: 700;
    }
  `,
})
export class AttendanceRankingPageComponent {
  /** Help of the ranking, the same for the teaching staff and the students. */
  protected readonly help = COURSES_HELP_TOPICS;
  private readonly service = inject(AttendanceService);
  private readonly facade = inject(CohortContextFacade);
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18nPort);
  private readonly regionalFormat = inject(RegionalFormatService);

  readonly cohortId = input<string>();

  protected readonly ranking = this.service.ranking(
    () => this.cohortId() ?? this.facade.cohort()?.id,
  );

  /** Each class taken changes the ranking: it is read again in the background, keeping the rows. */
  private readonly keepFresh = pollEvery(() => this.ranking.reload(), {
    intervalMs: COURSES_POLL_SLOW_MS,
    isBusy: () => this.ranking.isLoading(),
  });

  protected readonly pageSize = persistedPageSize(PAGE_SIZE.dense);
  protected readonly pageSizeOptions = PAGE_SIZE_OPTIONS.dense;

  protected readonly columns = computed<GenericTableColumn[]>(() => [
    {
      key: 'position',
      header: this.i18n.t('courses.attendance.ranking.columns.position'),
      align: 'center',
      width: '4rem',
    },
    { key: 'name', header: this.i18n.t('courses.attendance.ranking.columns.student') },
    {
      key: 'percent',
      header: this.i18n.t('courses.attendance.ranking.columns.percent'),
      align: 'right',
      width: '8rem',
    },
  ]);

  /** Text typed in the search field. */
  protected readonly query = signal('');

  protected readonly rows = computed(() => {
    const wanted = foldText(this.query());
    return (this.ranking.value()?.entries ?? [])
      .filter(entry => !wanted || foldText(this.nameOf(entry)).includes(wanted))
      .map(entry => ({
        id: entry.studentId,
        position: entry.position,
        name: this.nameOf(entry),
        mine: this.isMe(entry),
        percent: this.percentText(entry),
      }));
  });

  /** The signed-in student's own row, when the ranking has one. */
  protected readonly mine = computed(() => {
    const id = this.auth.currentUser()?.id;
    return id ? this.ranking.value()?.entries.find(entry => entry.studentId === id) : undefined;
  });

  protected isMe(row: AttendanceRankingEntry): boolean {
    return row.studentId === this.auth.currentUser()?.id;
  }

  protected nameOf(row: AttendanceRankingEntry): string {
    return row.fullName?.trim() ? row.fullName.trim() : '—';
  }

  protected percentText(row: AttendanceRankingEntry): string {
    const percent = row.attendancePercent;
    if (percent === null || percent === undefined) return '—';
    return `${this.regionalFormat.number(percent, '1.0-2')} %`;
  }
}
